package com.example.data.video

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.domain.video.VideoTrimMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer

data class VideoMetadata(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val fileSizeBytes: Long,
    val hasVideoTrack: Boolean,
    val hasAudioTrack: Boolean,
    val videoMimeType: String,
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}×${height}" else "Unknown"
}

sealed interface VideoLoadResult {
    data class Success(val metadata: VideoMetadata) : VideoLoadResult
    data class Failure(val reason: String) : VideoLoadResult
}

sealed interface VideoTrimExportResult {
    data class Success(
        val outputUri: String,
        val outputDisplayName: String,
        val outputDurationMs: Long,
        val bytesWritten: Long,
        val keyframeAlignedStartMs: Long,
    ) : VideoTrimExportResult

    data class InsufficientStorage(
        val availableMb: Long,
        val requiredMb: Long,
    ) : VideoTrimExportResult

    data class Failure(val reason: String) : VideoTrimExportResult
}

/**
 * Lightweight, zero-dependency video inspection and fast keyframe-aligned MP4 trimming engine
 * built on Android's native MediaMetadataRetriever, MediaExtractor, and MediaMuxer APIs.
 * Designed for low RAM and CPU overhead on mid-range devices such as Google Pixel 6a.
 */
class VideoTrimEngine(
    private val context: Context,
) {
    suspend fun inspectVideo(uri: Uri): VideoLoadResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val declaredMime = runCatching { resolver.getType(uri)?.lowercase() }.getOrNull()
        val hasSupportedExtension = uri.lastPathSegment?.lowercase()?.let { path ->
            COMMON_VIDEO_EXTENSIONS.any { ext -> path.endsWith(ext) }
        } == true
        if (declaredMime != null &&
            !declaredMime.startsWith("video/") &&
            declaredMime != "application/octet-stream" &&
            !hasSupportedExtension
        ) {
            return@withContext VideoLoadResult.Failure(
                "Selected file is not a video ($declaredMime). Please choose an MP4, MOV, MKV, WebM, or 3GP video."
            )
        }

        val displayName = resolveDisplayName(uri)
        val fileSize = resolveFileSize(uri)
        val retriever = MediaMetadataRetriever()

        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull()?.let { ((it % 360) + 360) % 360 } ?: 0
            val retrievedMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.lowercase()

            if (durationMs <= 0L) {
                return@withContext VideoLoadResult.Failure(
                    "Unable to determine video duration. The file may be corrupted or unsupported."
                )
            }

            var hasVideo = false
            var hasAudio = false
            var videoMime = ""
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
                    if (!hasVideo && mime.startsWith("video/")) {
                        hasVideo = true
                        videoMime = mime
                    } else if (!hasAudio && mime.startsWith("audio/")) {
                        hasAudio = true
                    }
                }
            } finally {
                runCatching { extractor.release() }
            }

            if (!hasVideo) {
                return@withContext VideoLoadResult.Failure(
                    "Selected file does not contain a readable video track."
                )
            }

            val swapsAxes = rotation == 90 || rotation == 270
            VideoLoadResult.Success(
                VideoMetadata(
                    uriString = uri.toString(),
                    displayName = displayName,
                    mimeType = retrievedMime ?: declaredMime ?: "video/mp4",
                    durationMs = durationMs,
                    width = if (swapsAxes) rawH else rawW,
                    height = if (swapsAxes) rawW else rawH,
                    rotationDegrees = rotation,
                    fileSizeBytes = fileSize,
                    hasVideoTrack = true,
                    hasAudioTrack = hasAudio,
                    videoMimeType = videoMime,
                )
            )
        } catch (sec: SecurityException) {
            VideoLoadResult.Failure("Permission denied while opening this video. Please select it again.")
        } catch (fnf: FileNotFoundException) {
            VideoLoadResult.Failure("Selected video file could not be found.")
        } catch (e: IllegalArgumentException) {
            VideoLoadResult.Failure("Unsupported or unreadable video format.")
        } catch (e: Exception) {
            VideoLoadResult.Failure(e.localizedMessage ?: "Failed to inspect selected video.")
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun trimAndExportToMediaStore(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        rotationDegrees: Int,
        outputBaseName: String,
        maxBufferBytes: Int = MAX_BUFFER_SIZE_BYTES,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): VideoTrimExportResult = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext VideoTrimExportResult.Failure(
                "Direct gallery save requires Android 10+. Use Save As to choose a folder."
            )
        }

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 40L)
        if (storageCheck != null) return@withContext storageCheck

        val displayName = "${VideoTrimMath.sanitizeExportBaseName(outputBaseName)}.mp4"
        val resolver = context.contentResolver
        val tempFile = File(context.cacheDir, "dauson_trim_${System.currentTimeMillis()}.mp4")
        var insertedUri: Uri? = null

        try {
            onProgress(0.05f, "Preparing trimmed video...")
            val muxOutcome = muxTrimmedToFile(
                sourceUri = sourceUri,
                outputFile = tempFile,
                startMs = startMs,
                endMs = endMs,
                rotationDegrees = rotationDegrees,
                maxBufferBytes = maxBufferBytes,
                onProgress = { p, label -> onProgress(0.05f + (p * 0.75f), label) },
            )

            currentCoroutineContext().ensureActive()

            onProgress(0.84f, "Saving to Movies/Dauson Studio...")
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Dauson Studio")
                put(MediaStore.Video.Media.DATE_TAKEN, System.currentTimeMillis())
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext VideoTrimExportResult.Failure(
                    "Device gallery refused creation of the exported video file."
                )

            val bytesWritten = resolver.openOutputStream(insertedUri)?.use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = COPY_BUFFER_BYTES)
                }
            } ?: -1L

            if (bytesWritten <= 0L) {
                runCatching { resolver.delete(insertedUri, null, null) }
                return@withContext VideoTrimExportResult.Failure("Exported video file was empty.")
            }

            currentCoroutineContext().ensureActive()

            val finalizeValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
                put(MediaStore.Video.Media.SIZE, bytesWritten)
            }
            resolver.update(insertedUri, finalizeValues, null, null)

            onProgress(1.0f, "Export complete")
            VideoTrimExportResult.Success(
                outputUri = insertedUri.toString(),
                outputDisplayName = displayName,
                outputDurationMs = muxOutcome.outputDurationMs,
                bytesWritten = bytesWritten,
                keyframeAlignedStartMs = muxOutcome.keyframeAlignedStartMs,
            )
        } catch (cancel: CancellationException) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            throw cancel
        } catch (_: OutOfMemoryError) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            VideoTrimExportResult.Failure("Insufficient memory while trimming this video.")
        } catch (e: Exception) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            VideoTrimExportResult.Failure(mapTrimError(e))
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    suspend fun trimAndExportToDocumentUri(
        sourceUri: Uri,
        targetUri: Uri,
        displayName: String,
        startMs: Long,
        endMs: Long,
        rotationDegrees: Int,
        maxBufferBytes: Int = MAX_BUFFER_SIZE_BYTES,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): VideoTrimExportResult = withContext(Dispatchers.IO) {
        if (targetUri == sourceUri) {
            return@withContext VideoTrimExportResult.Failure(
                "Cannot overwrite the original video file. Please choose a new destination name."
            )
        }

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 40L)
        if (storageCheck != null) return@withContext storageCheck

        val tempFile = File(context.cacheDir, "dauson_trim_${System.currentTimeMillis()}.mp4")
        try {
            onProgress(0.05f, "Preparing trimmed video...")
            val muxOutcome = muxTrimmedToFile(
                sourceUri = sourceUri,
                outputFile = tempFile,
                startMs = startMs,
                endMs = endMs,
                rotationDegrees = rotationDegrees,
                maxBufferBytes = maxBufferBytes,
                onProgress = { p, label -> onProgress(0.05f + (p * 0.75f), label) },
            )

            currentCoroutineContext().ensureActive()

            onProgress(0.84f, "Writing file to selected folder...")
            val resolver = context.contentResolver
            val bytesWritten = (resolver.openOutputStream(targetUri, "wt")
                ?: resolver.openOutputStream(targetUri, "w"))?.use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = COPY_BUFFER_BYTES)
                }
            } ?: -1L

            if (bytesWritten <= 0L) {
                return@withContext VideoTrimExportResult.Failure("Written video file contained 0 bytes.")
            }

            onProgress(1.0f, "Export complete")
            VideoTrimExportResult.Success(
                outputUri = targetUri.toString(),
                outputDisplayName = displayName,
                outputDurationMs = muxOutcome.outputDurationMs,
                bytesWritten = bytesWritten,
                keyframeAlignedStartMs = muxOutcome.keyframeAlignedStartMs,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: OutOfMemoryError) {
            VideoTrimExportResult.Failure("Insufficient memory while trimming this video.")
        } catch (e: Exception) {
            VideoTrimExportResult.Failure(mapTrimError(e))
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    private data class MuxOutcome(
        val outputDurationMs: Long,
        val keyframeAlignedStartMs: Long,
    )

    private suspend fun muxTrimmedToFile(
        sourceUri: Uri,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        rotationDegrees: Int,
        maxBufferBytes: Int = MAX_BUFFER_SIZE_BYTES,
        onProgress: (Float, String) -> Unit,
    ): MuxOutcome {
        val safeStartUs = startMs.coerceAtLeast(0L) * 1000L
        val safeEndUs = endMs.coerceAtLeast(startMs + 100L) * 1000L
        val ctx = currentCoroutineContext()

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(context, sourceUri, null)

            var srcVideoTrack = -1
            var srcAudioTrack = -1
            var maxBufferSize = DEFAULT_BUFFER_SIZE_BYTES

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
                if (srcVideoTrack == -1 && mime.startsWith("video/")) {
                    srcVideoTrack = i
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                } else if (srcAudioTrack == -1 && mime.startsWith("audio/")) {
                    srcAudioTrack = i
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            if (srcVideoTrack == -1) {
                throw IllegalStateException("No readable video track found in source file.")
            }

            val videoMime = extractor.getTrackFormat(srcVideoTrack)
                .getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
            if (videoMime !in MP4_VIDEO_MIMES) {
                throw IllegalArgumentException(
                    "Unsupported video codec ($videoMime) for fast MP4 trim. Please use an H.264/HEVC MP4 video."
                )
            }

            val includeAudio = srcAudioTrack != -1 && run {
                val audioMime = extractor.getTrackFormat(srcAudioTrack)
                    .getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
                audioMime in MP4_AUDIO_MIMES
            }

            // Align start to the nearest previous sync frame (keyframe) for clean playback without decoding freezes.
            extractor.selectTrack(srcVideoTrack)
            extractor.seekTo(safeStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val alignedStartUs = extractor.sampleTime.takeIf { it >= 0L } ?: safeStartUs
            if (alignedStartUs > safeEndUs) {
                throw IllegalStateException("Trim range does not contain any video frames.")
            }
            extractor.unselectTrack(srcVideoTrack)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotationDegrees != 0) {
                muxer.setOrientationHint(rotationDegrees)
            }

            val dstVideoTrack = muxer.addTrack(extractor.getTrackFormat(srcVideoTrack))
            val dstAudioTrack = if (includeAudio) {
                muxer.addTrack(extractor.getTrackFormat(srcAudioTrack))
            } else {
                -1
            }

            muxer.start()
            muxerStarted = true

            val effectiveCap = maxBufferBytes.coerceIn(DEFAULT_BUFFER_SIZE_BYTES, MAX_BUFFER_SIZE_BYTES)
            val bufferSize = maxBufferSize.coerceIn(DEFAULT_BUFFER_SIZE_BYTES, effectiveCap)
            val buffer = ByteBuffer.allocate(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            val spanUs = (safeEndUs - alignedStartUs).coerceAtLeast(1L)

            // Copy video track samples
            onProgress(0.1f, "Trimming video track...")
            extractor.selectTrack(srcVideoTrack)
            extractor.seekTo(alignedStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            var videoSamples = 0
            var lastVideoPtsUs = 0L
            var lastProgressEmit = 0f

            while (true) {
                ctx.ensureActive()
                buffer.clear()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs < 0L) break
                if (sampleTimeUs > safeEndUs) break

                if (sampleTimeUs >= alignedStartUs) {
                    val outPtsUs = (sampleTimeUs - alignedStartUs).coerceAtLeast(lastVideoPtsUs)
                    val isSyncFrame = (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                    bufferInfo.offset = 0
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = outPtsUs
                    bufferInfo.flags = if (isSyncFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(dstVideoTrack, buffer, bufferInfo)
                    lastVideoPtsUs = outPtsUs
                    videoSamples++

                    val p = ((sampleTimeUs - alignedStartUs).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f)
                    if (p - lastProgressEmit >= 0.05f) {
                        lastProgressEmit = p
                        onProgress(0.1f + p * (if (includeAudio) 0.55f else 0.85f), "Trimming video track...")
                    }
                }
                if (!extractor.advance()) break
            }
            extractor.unselectTrack(srcVideoTrack)

            if (videoSamples == 0) {
                throw IllegalStateException("Selected trim range did not contain any video frames to export.")
            }

            // Copy audio track samples (aligned to the exact same start timestamp for A/V sync)
            var lastAudioPtsUs = 0L
            if (includeAudio && dstAudioTrack != -1) {
                onProgress(0.68f, "Trimming audio track...")
                extractor.selectTrack(srcAudioTrack)
                extractor.seekTo(alignedStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                while (true) {
                    ctx.ensureActive()
                    buffer.clear()
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break

                    val sampleTimeUs = extractor.sampleTime
                    if (sampleTimeUs < 0L) break
                    if (sampleTimeUs > safeEndUs) break

                    if (sampleTimeUs >= alignedStartUs) {
                        val outPtsUs = (sampleTimeUs - alignedStartUs).coerceAtLeast(lastAudioPtsUs)
                        bufferInfo.offset = 0
                        bufferInfo.size = sampleSize
                        bufferInfo.presentationTimeUs = outPtsUs
                        bufferInfo.flags = 0
                        muxer.writeSampleData(dstAudioTrack, buffer, bufferInfo)
                        lastAudioPtsUs = outPtsUs
                    }
                    if (!extractor.advance()) break
                }
                extractor.unselectTrack(srcAudioTrack)
            }

            muxer.stop()
            muxerStarted = false

            val outDurationMs = maxOf(lastVideoPtsUs, lastAudioPtsUs) / 1000L
            onProgress(1.0f, "Finalizing MP4...")
            return MuxOutcome(
                outputDurationMs = outDurationMs.coerceAtLeast(1L),
                keyframeAlignedStartMs = alignedStartUs / 1000L,
            )
        } finally {
            if (muxer != null) {
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
            }
            runCatching { extractor.release() }
        }
    }

    private fun checkStorageHeadroom(estimatedRequiredMb: Long): VideoTrimExportResult.InsufficientStorage? {
        val stat = runCatching { StatFs(context.cacheDir.absolutePath) }.getOrNull() ?: return null
        val availMb = stat.availableBytes / (1024L * 1024L)
        return if (availMb < estimatedRequiredMb) {
            VideoTrimExportResult.InsufficientStorage(availableMb = availMb, requiredMb = estimatedRequiredMb)
        } else {
            null
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file" || scheme.isNullOrBlank()) {
            uri.path?.let { File(it).name }?.takeIf { it.isNotBlank() }?.let { return it }
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "selected_video.mp4"
    }

    private fun resolveFileSize(uri: Uri): Long {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file" || scheme.isNullOrBlank()) {
            return uri.path?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else 0L
                    } else 0L
                } ?: 0L
        }.getOrDefault(0L)
    }

    private fun mapTrimError(e: Exception): String = when (e) {
        is SecurityException -> "Permission denied while reading or saving the video."
        is FileNotFoundException -> "Source video file could not be accessed."
        else -> e.localizedMessage ?: "Failed to trim and export video."
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val DEFAULT_BUFFER_SIZE_BYTES = 1024 * 1024 // 1 MB
        const val MAX_BUFFER_SIZE_BYTES = 4 * 1024 * 1024 // 4 MB cap for Pixel 6a safety

        val MP4_VIDEO_MIMES = setOf(
            "video/avc",
            "video/hevc",
            "video/mp4v-es",
            "video/3gpp",
        )

        val MP4_AUDIO_MIMES = setOf(
            "audio/mp4a-latm",
            "audio/3gpp",
            "audio/amr-wb",
        )

        val COMMON_VIDEO_EXTENSIONS = setOf(
            ".mp4", ".m4v", ".mov", ".mkv", ".webm", ".3gp", ".avi",
        )
    }
}
