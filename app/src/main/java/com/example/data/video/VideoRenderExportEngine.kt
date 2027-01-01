package com.example.data.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.domain.model.DeviceCapabilities
import com.example.domain.video.VideoExportMath
import com.example.domain.video.VideoExportOptions
import com.example.domain.video.VideoExportPlan
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTrimMath
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Result returned by the unified Video Studio export pipeline.
 */
sealed interface VideoRenderExportResult {
    data class Success(
        val outputUri: String,
        val outputDisplayName: String,
        val outputDurationMs: Long,
        val exportedClipCount: Int,
        val bytesWritten: Long,
        val usedReencoding: Boolean,
        val outputResolution: String,
        val appliedOperations: List<String>,
        val note: String? = null,
    ) : VideoRenderExportResult

    data class UnsupportedOperation(val reasons: List<String>) : VideoRenderExportResult

    data class InsufficientStorage(
        val availableMb: Long,
        val requiredMb: Long,
    ) : VideoRenderExportResult

    data class Failure(val reason: String) : VideoRenderExportResult
}

/**
 * Unified Video Studio export engine built on Jetpack Media3 Transformer + OpenGL ES + MediaCodec.
 *
 * Permanently renders all Live Preview edits into exported MP4 files:
 * - Trim ranges and multi-clip merge order (including mixed codecs/resolutions/orientations)
 * - 90°/180°/270° rotation (without double-rotating source orientation metadata)
 * - Horizontal & vertical flip, crop, zoom, pan, aspect ratio framing, resize & frame rate
 * - Filter presets + brightness, contrast, saturation & temperature via single-pass GLSL 4×5 matrix
 * - Slow motion & fast motion playback speed (0.25×–2.5×) with A/V sync
 * - Audio mute, volume gain, and speed-aware fade-in/fade-out PCM processing
 * - Text overlays & corner watermark composited inside the final framed output canvas
 *
 * Uses fast lossless stream-copy (`VideoTrimEngine` / `VideoMergeEngine`) only when no visual,
 * audio, speed, overlay, resize, or format-mismatch re-encoding is needed, and automatically falls
 * back to Media3 re-encoding if lossless copy cannot preserve the clip cleanly.
 */
@UnstableApi
class VideoRenderExportEngine(
    private val context: Context,
    private val losslessTrimEngine: VideoTrimEngine,
    private val losslessMergeEngine: VideoMergeEngine,
) {

    suspend fun exportToMediaStore(
        segments: List<VideoTimelineSegment>,
        outputBaseName: String,
        options: VideoExportOptions = VideoExportOptions(),
        capabilities: DeviceCapabilities? = null,
        maxBufferBytes: Int = DEFAULT_BUFFER_CAP_BYTES,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): VideoRenderExportResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return VideoRenderExportResult.Failure(
                "Direct gallery save requires Android 10+. Use Save As to choose a folder."
            )
        }
        val plan = VideoExportMath.buildExportPlan(segments, options, capabilities)
        if (!plan.isExportable) {
            return VideoRenderExportResult.UnsupportedOperation(plan.unsupportedOperations)
        }

        val requiredMb = estimateRequiredStorageMb(segments, plan.requiresReencoding)
        checkStorageHeadroom(requiredMb)?.let { return it }

        val displayName = "${VideoTrimMath.sanitizeExportBaseName(outputBaseName)}.mp4"

        // Fast lossless stream-copy path strictly when edits require zero re-encoding
        if (!plan.requiresReencoding) {
            val fastResult = runLosslessFastPathToMediaStore(
                segments = segments,
                outputBaseName = outputBaseName,
                displayName = displayName,
                maxBufferBytes = maxBufferBytes,
                plan = plan,
                onProgress = onProgress,
            )
            if (fastResult is VideoRenderExportResult.Success ||
                fastResult is VideoRenderExportResult.InsufficientStorage
            ) {
                return fastResult
            }
            // Lossless copy refused format/mismatch -> fall through to real Media3 render
            onProgress(0.08f, "Switching to full render export...")
        }

        val tempFile = File(context.cacheDir, "dauson_render_${System.currentTimeMillis()}.mp4")
        val overlayBitmaps = mutableListOf<Bitmap>()
        var insertedUri: Uri? = null

        return try {
            val outcome = renderCompositionToFile(
                plan = plan,
                outputFile = tempFile,
                overlayBitmapsToRecycle = overlayBitmaps,
                onProgress = { p, label -> onProgress(0.04f + p * 0.78f, label) },
            )

            val bytesWritten = withContext(Dispatchers.IO) {
                onProgress(0.86f, "Saving exported video to Movies/Dauson Studio...")
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Dauson Studio")
                    put(MediaStore.Video.Media.DATE_TAKEN, System.currentTimeMillis())
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Device gallery refused creation of the exported video file.")

                val written = resolver.openOutputStream(insertedUri!!)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out, COPY_BUFFER_BYTES) }
                } ?: -1L

                if (written <= 0L) {
                    runCatching { resolver.delete(insertedUri!!, null, null) }
                    insertedUri = null
                    throw IllegalStateException("Rendered video file was empty.")
                }

                val finalize = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                    put(MediaStore.Video.Media.SIZE, written)
                }
                resolver.update(insertedUri!!, finalize, null, null)
                written
            }

            onProgress(1.0f, "Export complete")
            VideoRenderExportResult.Success(
                outputUri = insertedUri.toString(),
                outputDisplayName = displayName,
                outputDurationMs = outcome.durationMs,
                exportedClipCount = segments.size,
                bytesWritten = bytesWritten,
                usedReencoding = true,
                outputResolution = plan.targetDimensions.label,
                appliedOperations = plan.includedOperations,
                note = plan.warnings.joinToString(" ").ifBlank { null },
            )
        } catch (cancel: CancellationException) {
            insertedUri?.let { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
            throw cancel
        } catch (_: OutOfMemoryError) {
            insertedUri?.let { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
            VideoRenderExportResult.Failure(
                "Insufficient memory while rendering video. Try exporting at 720p or 480p."
            )
        } catch (e: Exception) {
            insertedUri?.let { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
            VideoRenderExportResult.Failure(mapExportError(e))
        } finally {
            overlayBitmaps.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    suspend fun exportToDocumentUri(
        segments: List<VideoTimelineSegment>,
        targetUri: Uri,
        displayName: String,
        options: VideoExportOptions = VideoExportOptions(),
        capabilities: DeviceCapabilities? = null,
        maxBufferBytes: Int = DEFAULT_BUFFER_CAP_BYTES,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): VideoRenderExportResult {
        val targetStr = targetUri.toString()
        if (segments.any { it.sourceUri == targetStr }) {
            return VideoRenderExportResult.Failure(
                "Cannot overwrite any original source video file. Please choose a new destination name."
            )
        }

        val plan = VideoExportMath.buildExportPlan(segments, options, capabilities)
        if (!plan.isExportable) {
            return VideoRenderExportResult.UnsupportedOperation(plan.unsupportedOperations)
        }

        val requiredMb = estimateRequiredStorageMb(segments, plan.requiresReencoding)
        checkStorageHeadroom(requiredMb)?.let { return it }

        if (!plan.requiresReencoding) {
            val fastResult = runLosslessFastPathToDocumentUri(
                segments = segments,
                targetUri = targetUri,
                displayName = displayName,
                maxBufferBytes = maxBufferBytes,
                plan = plan,
                onProgress = onProgress,
            )
            if (fastResult is VideoRenderExportResult.Success ||
                fastResult is VideoRenderExportResult.InsufficientStorage
            ) {
                return fastResult
            }
            onProgress(0.08f, "Switching to full render export...")
        }

        val tempFile = File(context.cacheDir, "dauson_render_${System.currentTimeMillis()}.mp4")
        val overlayBitmaps = mutableListOf<Bitmap>()

        return try {
            val outcome = renderCompositionToFile(
                plan = plan,
                outputFile = tempFile,
                overlayBitmapsToRecycle = overlayBitmaps,
                onProgress = { p, label -> onProgress(0.04f + p * 0.78f, label) },
            )

            val bytesWritten = withContext(Dispatchers.IO) {
                onProgress(0.86f, "Writing exported video to selected folder...")
                val resolver = context.contentResolver
                val written = (resolver.openOutputStream(targetUri, "wt")
                    ?: resolver.openOutputStream(targetUri, "w"))?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out, COPY_BUFFER_BYTES) }
                } ?: -1L
                if (written <= 0L) {
                    throw IllegalStateException("Rendered video file contained 0 bytes.")
                }
                written
            }

            onProgress(1.0f, "Export complete")
            VideoRenderExportResult.Success(
                outputUri = targetUri.toString(),
                outputDisplayName = displayName,
                outputDurationMs = outcome.durationMs,
                exportedClipCount = segments.size,
                bytesWritten = bytesWritten,
                usedReencoding = true,
                outputResolution = plan.targetDimensions.label,
                appliedOperations = plan.includedOperations,
                note = plan.warnings.joinToString(" ").ifBlank { null },
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: OutOfMemoryError) {
            VideoRenderExportResult.Failure(
                "Insufficient memory while rendering video. Try exporting at 720p or 480p."
            )
        } catch (e: Exception) {
            VideoRenderExportResult.Failure(mapExportError(e))
        } finally {
            overlayBitmaps.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    private data class RenderOutcome(
        val durationMs: Long,
    )

    private suspend fun renderCompositionToFile(
        plan: VideoExportPlan,
        outputFile: File,
        overlayBitmapsToRecycle: MutableList<Bitmap>,
        onProgress: (Float, String) -> Unit,
    ): RenderOutcome {
        val composition = buildComposition(plan, overlayBitmapsToRecycle)

        // Transformer MUST be created, started, queried, and cancelled on a single Looper thread.
        return withContext(Dispatchers.Main.immediate) {
            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setEnableFallback(true)
                .build()

            val progressHolder = ProgressHolder()

            suspendCancellableCoroutine { continuation ->
                var completed = false
                var progressJob: kotlinx.coroutines.Job? = null

                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (completed) return
                        completed = true
                        progressJob?.cancel()
                        val reportedMs = exportResult.durationMs
                            .takeIf { it != C.TIME_UNSET && it > 0L }
                            ?: plan.estimatedOutputDurationMs.coerceAtLeast(1L)
                        if (continuation.isActive) {
                            continuation.resume(RenderOutcome(durationMs = reportedMs))
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (completed) return
                        completed = true
                        progressJob?.cancel()
                        if (continuation.isActive) {
                            continuation.resumeWith(
                                Result.failure(
                                    IllegalStateException(
                                        friendlyTransformerError(exportException),
                                        exportException,
                                    )
                                )
                            )
                        }
                    }
                }

                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                    .build()

                continuation.invokeOnCancellation {
                    progressJob?.cancel()
                    if (!completed) {
                        completed = true
                        runCatching { transformer.cancel() }
                    }
                }

                onProgress(0.02f, "Rendering video (${plan.targetDimensions.label})...")
                try {
                    transformer.start(composition, outputFile.absolutePath)
                } catch (e: Exception) {
                    completed = true
                    if (continuation.isActive) {
                        continuation.resumeWith(Result.failure(e))
                    }
                    return@suspendCancellableCoroutine
                }

                progressJob = launch {
                    while (!completed) {
                        val state = runCatching { transformer.getProgress(progressHolder) }
                            .getOrDefault(Transformer.PROGRESS_STATE_UNAVAILABLE)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            val pct = (progressHolder.progress / 100f).coerceIn(0f, 1f)
                            onProgress(pct, "Rendering ${(pct * 100).toInt()}% (${plan.targetDimensions.label})...")
                        }
                        delay(PROGRESS_POLL_INTERVAL_MS)
                    }
                }
            }
        }
    }

    /**
     * Builds the Media3 [Composition] applying every segment edit in the exact same order
     * as `VideoLivePreviewCard` so exported pixels and audio match the live preview.
     */
    private fun buildComposition(
        plan: VideoExportPlan,
        overlayBitmapsToRecycle: MutableList<Bitmap>,
    ): Composition {
        val targetW = plan.targetDimensions.width
        val targetH = plan.targetDimensions.height
        val targetFps = plan.options.frameRate.fps

        val editedItems = plan.segments.map { segment ->
            val edits = segment.edits

            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(segment.sourceUri))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(segment.trimStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(segment.trimEndMs.coerceAtLeast(segment.trimStartMs + 100L))
                        .build()
                )
                .build()

            val videoEffects = mutableListOf<Effect>()

            // 1. User Flip & Rotation (ONLY user's edit rotation; Media3 auto-rotates source metadata once)
            val rotDeg = VideoExportMath.media3RotationDegrees(edits.rotationDegrees)
            val scaleX = if (edits.flipHorizontal) -1f else 1f
            val scaleY = if (edits.flipVertical) -1f else 1f
            if (rotDeg != 0f || scaleX != 1f || scaleY != 1f) {
                videoEffects.add(
                    ScaleAndRotateTransformation.Builder()
                        .setScale(scaleX, scaleY)
                        .setRotationDegrees(rotDeg)
                        .build()
                )
            }

            // 2. Crop / Zoom / Pan (exact NDC inverse of preview graphicsLayer scale & translation)
            val cropRect = VideoExportMath.computeCropRectForZoomAndPan(
                cropZoom = edits.cropZoom,
                panX = edits.panX,
                panY = edits.panY,
            )
            if (!cropRect.isFullFrame) {
                videoEffects.add(Crop(cropRect.left, cropRect.right, cropRect.bottom, cropRect.top))
            }

            // 3. Aspect Ratio Framing & Target Resolution (scales mixed clips cleanly without stretching)
            videoEffects.add(
                Presentation.createForWidthAndHeight(
                    targetW,
                    targetH,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
                )
            )

            // 4. Optional Target Frame Rate
            if (targetFps != null && targetFps > 0) {
                videoEffects.add(FrameDropEffect.createDefaultFrameDropEffect(targetFps.toFloat()))
            }

            // 5. Filter Preset & Color Adjustments (exact 4×5 affine RGBA matrix in single GLSL pass)
            if (edits.hasColorEdits) {
                videoEffects.add(AffineColorMatrixGlEffect(edits))
            }

            // 6. Text Overlays & Watermark (drawn upright, unflipped, uncropped, uncolored on final canvas)
            if (edits.hasOverlayEdits) {
                val bmp = VideoOverlayBitmapRenderer.renderOverlayBitmap(
                    edits = edits,
                    widthPx = targetW,
                    heightPx = targetH,
                )
                overlayBitmapsToRecycle.add(bmp)
                val overlay = VideoOverlayBitmapRenderer.createStaticBitmapOverlay(bmp)
                videoEffects.add(OverlayEffect(ImmutableList.of<TextureOverlay>(overlay)))
            }

            // 7. Audio Gain & Fade Envelope (skipped when muted since removeAudio drops the track cleanly)
            val audioProcessors = mutableListOf<AudioProcessor>()
            if (segment.hasAudioTrack && !edits.isMuted && edits.hasAudioEdits) {
                val outClipMs = VideoExportMath.computeClipOutputDurationMs(segment.durationMs, edits.speed)
                audioProcessors.add(
                    GainFadeAudioProcessor(
                        edits = edits,
                        sourceClipDurationMs = segment.durationMs,
                        outputClipDurationMs = outClipMs,
                    )
                )
            }

            val builder = EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(edits.isMuted || !segment.hasAudioTrack)
                .setEffects(Effects(audioProcessors, videoEffects))

            // 8. Playback Speed (Slow Motion / Fast Motion with A/V sync via Media3 1.9+ API)
            if (edits.hasSpeedEdits) {
                val safeSpeed = edits.speed.coerceIn(0.25f, 2.5f)
                builder.setSpeed(constantSpeedProvider(safeSpeed))
            }

            builder.build()
        }

        val sequence = EditedMediaItemSequence.Builder(editedItems).build()
        return Composition.Builder(listOf(sequence))
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
    }

    private fun constantSpeedProvider(speed: Float): SpeedProvider = object : SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
    }

    private suspend fun runLosslessFastPathToMediaStore(
        segments: List<VideoTimelineSegment>,
        outputBaseName: String,
        displayName: String,
        maxBufferBytes: Int,
        plan: VideoExportPlan,
        onProgress: (Float, String) -> Unit,
    ): VideoRenderExportResult {
        return if (segments.size == 1) {
            val seg = segments.first()
            when (
                val res = losslessTrimEngine.trimAndExportToMediaStore(
                    sourceUri = Uri.parse(seg.sourceUri),
                    startMs = seg.trimStartMs,
                    endMs = seg.trimEndMs,
                    rotationDegrees = seg.effectiveRotationDegrees,
                    outputBaseName = outputBaseName,
                    maxBufferBytes = maxBufferBytes,
                    onProgress = onProgress,
                )
            ) {
                is VideoTrimExportResult.Success -> VideoRenderExportResult.Success(
                    outputUri = res.outputUri,
                    outputDisplayName = res.outputDisplayName,
                    outputDurationMs = res.outputDurationMs,
                    exportedClipCount = 1,
                    bytesWritten = res.bytesWritten,
                    usedReencoding = false,
                    outputResolution = plan.targetDimensions.label,
                    appliedOperations = plan.includedOperations.ifEmpty { listOf("Lossless Copy") },
                )
                is VideoTrimExportResult.InsufficientStorage ->
                    VideoRenderExportResult.InsufficientStorage(res.availableMb, res.requiredMb)
                is VideoTrimExportResult.Failure ->
                    VideoRenderExportResult.Failure(res.reason)
            }
        } else {
            when (
                val res = losslessMergeEngine.mergeAndExportToMediaStore(
                    segments = segments,
                    outputBaseName = outputBaseName,
                    maxBufferBytes = maxBufferBytes,
                    onProgress = onProgress,
                )
            ) {
                is VideoMergeExportResult.Success -> VideoRenderExportResult.Success(
                    outputUri = res.outputUri,
                    outputDisplayName = displayName,
                    outputDurationMs = res.outputDurationMs,
                    exportedClipCount = res.mergedClipCount,
                    bytesWritten = res.bytesWritten,
                    usedReencoding = false,
                    outputResolution = plan.targetDimensions.label,
                    appliedOperations = plan.includedOperations.ifEmpty { listOf("Lossless Merge") },
                    note = res.note,
                )
                is VideoMergeExportResult.InsufficientStorage ->
                    VideoRenderExportResult.InsufficientStorage(res.availableMb, res.requiredMb)
                is VideoMergeExportResult.IncompatibleFormats ->
                    VideoRenderExportResult.Failure(res.reason)
                is VideoMergeExportResult.Failure ->
                    VideoRenderExportResult.Failure(res.reason)
            }
        }
    }

    private suspend fun runLosslessFastPathToDocumentUri(
        segments: List<VideoTimelineSegment>,
        targetUri: Uri,
        displayName: String,
        maxBufferBytes: Int,
        plan: VideoExportPlan,
        onProgress: (Float, String) -> Unit,
    ): VideoRenderExportResult {
        return if (segments.size == 1) {
            val seg = segments.first()
            when (
                val res = losslessTrimEngine.trimAndExportToDocumentUri(
                    sourceUri = Uri.parse(seg.sourceUri),
                    targetUri = targetUri,
                    displayName = displayName,
                    startMs = seg.trimStartMs,
                    endMs = seg.trimEndMs,
                    rotationDegrees = seg.effectiveRotationDegrees,
                    maxBufferBytes = maxBufferBytes,
                    onProgress = onProgress,
                )
            ) {
                is VideoTrimExportResult.Success -> VideoRenderExportResult.Success(
                    outputUri = res.outputUri,
                    outputDisplayName = res.outputDisplayName,
                    outputDurationMs = res.outputDurationMs,
                    exportedClipCount = 1,
                    bytesWritten = res.bytesWritten,
                    usedReencoding = false,
                    outputResolution = plan.targetDimensions.label,
                    appliedOperations = plan.includedOperations.ifEmpty { listOf("Lossless Copy") },
                )
                is VideoTrimExportResult.InsufficientStorage ->
                    VideoRenderExportResult.InsufficientStorage(res.availableMb, res.requiredMb)
                is VideoTrimExportResult.Failure ->
                    VideoRenderExportResult.Failure(res.reason)
            }
        } else {
            when (
                val res = losslessMergeEngine.mergeAndExportToDocumentUri(
                    segments = segments,
                    targetUri = targetUri,
                    displayName = displayName,
                    maxBufferBytes = maxBufferBytes,
                    onProgress = onProgress,
                )
            ) {
                is VideoMergeExportResult.Success -> VideoRenderExportResult.Success(
                    outputUri = res.outputUri,
                    outputDisplayName = displayName,
                    outputDurationMs = res.outputDurationMs,
                    exportedClipCount = res.mergedClipCount,
                    bytesWritten = res.bytesWritten,
                    usedReencoding = false,
                    outputResolution = plan.targetDimensions.label,
                    appliedOperations = plan.includedOperations.ifEmpty { listOf("Lossless Merge") },
                    note = res.note,
                )
                is VideoMergeExportResult.InsufficientStorage ->
                    VideoRenderExportResult.InsufficientStorage(res.availableMb, res.requiredMb)
                is VideoMergeExportResult.IncompatibleFormats ->
                    VideoRenderExportResult.Failure(res.reason)
                is VideoMergeExportResult.Failure ->
                    VideoRenderExportResult.Failure(res.reason)
            }
        }
    }

    private fun estimateRequiredStorageMb(segments: List<VideoTimelineSegment>, reencode: Boolean): Long {
        val totalSourceMb = segments.sumOf { it.fileSizeBytes }.coerceAtLeast(0L) / (1024L * 1024L)
        return if (reencode) {
            maxOf(60L, totalSourceMb)
        } else {
            maxOf(40L, totalSourceMb / 2L)
        }
    }

    private fun checkStorageHeadroom(estimatedRequiredMb: Long): VideoRenderExportResult.InsufficientStorage? {
        val stat = runCatching { StatFs(context.cacheDir.absolutePath) }.getOrNull() ?: return null
        val availMb = stat.availableBytes / (1024L * 1024L)
        return if (availMb < estimatedRequiredMb) {
            VideoRenderExportResult.InsufficientStorage(availableMb = availMb, requiredMb = estimatedRequiredMb)
        } else {
            null
        }
    }

    private fun friendlyTransformerError(e: ExportException): String = when (e.errorCode) {
        ExportException.ERROR_CODE_DECODING_FAILED,
        ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        -> "This video format or codec could not be decoded on your device."
        ExportException.ERROR_CODE_ENCODING_FAILED,
        ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
        -> "Device encoder rejected this output format. Try exporting at 720p or 480p."
        ExportException.ERROR_CODE_MUXING_FAILED ->
            "Failed to finalize the exported MP4 file. Check free storage and try again."
        ExportException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            "One of the source video files could not be found."
        ExportException.ERROR_CODE_IO_NO_PERMISSION ->
            "Permission denied while reading a source video."
        else -> e.localizedMessage ?: "Video render export failed (${e.errorCodeName})."
    }

    private fun mapExportError(e: Exception): String = when (e) {
        is SecurityException -> "Permission denied while reading or saving the video."
        is FileNotFoundException -> "Source video file could not be accessed."
        else -> e.localizedMessage ?: "Failed to render and export video."
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val DEFAULT_BUFFER_CAP_BYTES = 2 * 1024 * 1024
        const val PROGRESS_POLL_INTERVAL_MS = 120L
    }
}
