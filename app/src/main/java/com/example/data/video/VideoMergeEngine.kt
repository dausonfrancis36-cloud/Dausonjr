package com.example.data.video

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTrimMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer

sealed interface VideoMergeExportResult {
    data class Success(
        val outputUri: String,
        val outputDisplayName: String,
        val outputDurationMs: Long,
        val mergedClipCount: Int,
        val bytesWritten: Long,
        val audioIncluded: Boolean,
        val note: String? = null,
    ) : VideoMergeExportResult

    data class IncompatibleFormats(val reason: String) : VideoMergeExportResult

    data class InsufficientStorage(
        val availableMb: Long,
        val requiredMb: Long,
    ) : VideoMergeExportResult

    data class Failure(val reason: String) : VideoMergeExportResult
}

/**
 * Lightweight, zero-dependency multi-clip MP4 merge engine using Android's native
 * MediaExtractor and MediaMuxer APIs. Concatenates trimmed sample ranges sequentially
 * while preserving original source files and adapting buffer memory to device tier.
 */
class VideoMergeEngine(
    private val context: Context,
) {
    suspend fun mergeAndExportToMediaStore(
        segments: List<VideoTimelineSegment>,
        outputBaseName: String,
        maxBufferBytes: Int = MAX_BUFFER_SIZE_BYTES,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): VideoMergeExportResult = withContext(Dispatchers.IO) {
        if (segments.size < 2) {
            return@withContext VideoMergeExportResult.Failure("Select at least 2 clips to merge.")
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext VideoMergeExportResult.Failure(
                "Direct gallery save requires Android 10+. Use Save As to choose a folder."
            )
        }
        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 50L)
        if (storageCheck != null) return@withContext storageCheck

        val displayName = "${VideoTrimMath.sanitizeExportBaseName(outputBaseName)}.mp4"
        val resolver = context.contentResolver
        val tempFile = File(context.cacheDir, "dauson_merge_${System.currentTimeMillis()}.mp4")
        var insertedUri: Uri? = null

        try {
            onProgress(0.04f, "Checking clip compatibility...")
            val outcome = muxMergedClipsToFile(
                segments = segments,
                outputFile = tempFile,
                maxBufferBytes = maxBufferBytes,
                onProgress = { p, label -> onProgress(0.04f + (p * 0.78f), label) },
            )

            currentCoroutineContext().ensureActive()

            onProgress(0.86f, "Saving merged video to Movies/Dauson Studio...")
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Dauson Studio")
                put(MediaStore.Video.Media.DATE_TAKEN, System.currentTimeMillis())
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext VideoMergeExportResult.Failure(
                    "Device gallery refused creation of the merged video file."
                )

            val bytesWritten = resolver.openOutputStream(insertedUri)?.use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = COPY_BUFFER_BYTES)
                }
            } ?: -1L

            if (bytesWritten <= 0L) {
                runCatching { resolver.delete(insertedUri, null, null) }
                return@withContext VideoMergeExportResult.Failure("Merged video file was empty.")
            }

            currentCoroutineContext().ensureActive()

            val finalizeValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
                put(MediaStore.Video.Media.SIZE, bytesWritten)
            }
            resolver.update(insertedUri, finalizeValues, null, null)

            onProgress(1.0f, "Merge complete")
            VideoMergeExportResult.Success(
                outputUri = insertedUri.toString(),
                outputDisplayName = displayName,
                outputDurationMs = outcome.outputDurationMs,
                mergedClipCount = segments.size,
                bytesWritten = bytesWritten,
                audioIncluded = outcome.audioIncluded,
                note = outcome.note,
            )
        } catch (cancel: CancellationException) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            throw cancel
        } catch (incompat: IncompatibleMergeException) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            VideoMergeExportResult.IncompatibleFormats(incompat.message ?: "Selected clips are not compatible for lossless MP4 merge.")
        } catch (_: OutOfMemoryError) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            VideoMergeExportResult.Failure("Insufficient memory while merging these videos.")
        } catch (e: Exception) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            VideoMergeExportResult.Failure(mapMergeError(e))
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    suspend fun mergeAndExportToDocumentUri(
        segments: List<VideoTimelineSegment>,
        targetUri: Uri,
        displayName: String,
        maxBufferBytes: Int = MAX_BUFFER_SIZE_BYTES,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): VideoMergeExportResult = withContext(Dispatchers.IO) {
        if (segments.size < 2) {
            return@withContext VideoMergeExportResult.Failure("Select at least 2 clips to merge.")
        }
        val targetStr = targetUri.toString()
        if (segments.any { it.sourceUri == targetStr }) {
            return@withContext VideoMergeExportResult.Failure(
                "Cannot overwrite any original source video file. Please choose a new destination name."
            )
        }
        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 50L)
        if (storageCheck != null) return@withContext storageCheck

        val tempFile = File(context.cacheDir, "dauson_merge_${System.currentTimeMillis()}.mp4")
        try {
            onProgress(0.04f, "Checking clip compatibility...")
            val outcome = muxMergedClipsToFile(
                segments = segments,
                outputFile = tempFile,
                maxBufferBytes = maxBufferBytes,
                onProgress = { p, label -> onProgress(0.04f + (p * 0.78f), label) },
            )

            currentCoroutineContext().ensureActive()

            onProgress(0.86f, "Writing merged file to selected folder...")
            val resolver = context.contentResolver
            val bytesWritten = (resolver.openOutputStream(targetUri, "wt")
                ?: resolver.openOutputStream(targetUri, "w"))?.use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = COPY_BUFFER_BYTES)
                }
            } ?: -1L

            if (bytesWritten <= 0L) {
                return@withContext VideoMergeExportResult.Failure("Merged video file contained 0 bytes.")
            }

            onProgress(1.0f, "Merge complete")
            VideoMergeExportResult.Success(
                outputUri = targetUri.toString(),
                outputDisplayName = displayName,
                outputDurationMs = outcome.outputDurationMs,
                mergedClipCount = segments.size,
                bytesWritten = bytesWritten,
                audioIncluded = outcome.audioIncluded,
                note = outcome.note,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (incompat: IncompatibleMergeException) {
            VideoMergeExportResult.IncompatibleFormats(incompat.message ?: "Selected clips are not compatible for lossless MP4 merge.")
        } catch (_: OutOfMemoryError) {
            VideoMergeExportResult.Failure("Insufficient memory while merging these videos.")
        } catch (e: Exception) {
            VideoMergeExportResult.Failure(mapMergeError(e))
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    private class IncompatibleMergeException(message: String) : Exception(message)

    private data class TrackSignature(
        val videoTrackIndex: Int,
        val videoFormat: MediaFormat,
        val videoMime: String,
        val width: Int,
        val height: Int,
        val audioTrackIndex: Int,
        val audioFormat: MediaFormat?,
        val audioMime: String?,
        val audioSampleRate: Int,
        val audioChannels: Int,
        val maxBufferSize: Int,
    )

    private data class MergeMuxOutcome(
        val outputDurationMs: Long,
        val audioIncluded: Boolean,
        val note: String?,
    )

    private suspend fun muxMergedClipsToFile(
        segments: List<VideoTimelineSegment>,
        outputFile: File,
        maxBufferBytes: Int,
        onProgress: (Float, String) -> Unit,
    ): MergeMuxOutcome {
        val ctx = currentCoroutineContext()
        val signatures = segments.mapIndexed { idx, seg ->
            ctx.ensureActive()
            inspectSegmentTracks(seg, idx)
        }

        val first = signatures.first()
        for (i in 1 until signatures.size) {
            val cur = signatures[i]
            if (cur.videoMime != first.videoMime) {
                throw IncompatibleMergeException(
                    "Clip ${i + 1} uses ${cur.videoMime}, which differs from Clip 1 (${first.videoMime}). Lossless MP4 merge requires matching codecs."
                )
            }
            if (cur.width != first.width || cur.height != first.height) {
                throw IncompatibleMergeException(
                    "Clip ${i + 1} resolution (${cur.width}×${cur.height}) differs from Clip 1 (${first.width}×${first.height}). Lossless MP4 merge requires matching resolutions."
                )
            }
        }

        val allHaveCompatibleAudio = signatures.all { sig ->
            sig.audioTrackIndex != -1 &&
                sig.audioMime in MP4_AUDIO_MIMES &&
                sig.audioMime == first.audioMime &&
                sig.audioSampleRate == first.audioSampleRate &&
                sig.audioChannels == first.audioChannels
        }
        val audioNote = if (!allHaveCompatibleAudio && signatures.any { it.audioTrackIndex != -1 }) {
            "Audio tracks differed across clips; merged as video-only to preserve MP4 playback stability."
        } else {
            null
        }

        val requestedBuf = signatures.maxOf { it.maxBufferSize }
        val effectiveCap = maxBufferBytes.coerceIn(DEFAULT_BUFFER_SIZE_BYTES, MAX_BUFFER_SIZE_BYTES)
        val buffer = ByteBuffer.allocate(requestedBuf.coerceIn(DEFAULT_BUFFER_SIZE_BYTES, effectiveCap))
        val bufferInfo = MediaCodec.BufferInfo()

        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val rotation = segments.first().rotationDegrees
            if (rotation != 0) {
                muxer.setOrientationHint(rotation)
            }

            val dstVideoTrack = muxer.addTrack(first.videoFormat)
            val dstAudioTrack = if (allHaveCompatibleAudio && first.audioFormat != null) {
                muxer.addTrack(first.audioFormat)
            } else {
                -1
            }
            muxer.start()
            muxerStarted = true

            var timelineOffsetUs = 0L
            var totalVideoSamples = 0
            var overallLastPtsUs = 0L

            segments.forEachIndexed { idx, seg ->
                ctx.ensureActive()
                val sig = signatures[idx]
                val clipLabel = "Merging clip ${idx + 1} of ${segments.size}..."
                val baseProgress = idx.toFloat() / segments.size.toFloat()
                val progressSlice = 1f / segments.size.toFloat()
                onProgress(baseProgress, clipLabel)

                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, Uri.parse(seg.sourceUri), null)
                    val safeStartUs = seg.trimStartMs.coerceAtLeast(0L) * 1000L
                    val safeEndUs = seg.trimEndMs.coerceAtLeast(seg.trimStartMs + 100L) * 1000L

                    // Align start to previous keyframe for clean decoding
                    extractor.selectTrack(sig.videoTrackIndex)
                    extractor.seekTo(safeStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    val alignedStartUs = extractor.sampleTime.takeIf { it >= 0L } ?: safeStartUs
                    if (alignedStartUs > safeEndUs) {
                        throw IllegalStateException("Clip ${idx + 1} contains no video frames in its trimmed range.")
                    }

                    val clipStartOffsetUs = timelineOffsetUs
                    var lastVideoPtsUs = clipStartOffsetUs
                    var clipVideoSamples = 0

                    while (true) {
                        ctx.ensureActive()
                        buffer.clear()
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break

                        val sampleTimeUs = extractor.sampleTime
                        if (sampleTimeUs < 0L || sampleTimeUs > safeEndUs) break

                        if (sampleTimeUs >= alignedStartUs) {
                            val rawOutPts = clipStartOffsetUs + (sampleTimeUs - alignedStartUs)
                            val outPtsUs = if (clipVideoSamples == 0 && idx > 0) {
                                maxOf(rawOutPts, overallLastPtsUs + CLIP_BOUNDARY_GAP_US)
                            } else {
                                maxOf(rawOutPts, lastVideoPtsUs)
                            }
                            val isSync = (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                            bufferInfo.offset = 0
                            bufferInfo.size = sampleSize
                            bufferInfo.presentationTimeUs = outPtsUs
                            bufferInfo.flags = if (isSync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                            muxer.writeSampleData(dstVideoTrack, buffer, bufferInfo)
                            lastVideoPtsUs = outPtsUs
                            clipVideoSamples++
                            totalVideoSamples++
                        }
                        if (!extractor.advance()) break
                    }
                    extractor.unselectTrack(sig.videoTrackIndex)

                    if (clipVideoSamples == 0) {
                        throw IllegalStateException("Clip ${idx + 1} produced 0 video frames in its trimmed range.")
                    }

                    var lastAudioPtsUs = clipStartOffsetUs
                    if (dstAudioTrack != -1 && sig.audioTrackIndex != -1) {
                        extractor.selectTrack(sig.audioTrackIndex)
                        extractor.seekTo(alignedStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                        var clipAudioSamples = 0

                        while (true) {
                            ctx.ensureActive()
                            buffer.clear()
                            val sampleSize = extractor.readSampleData(buffer, 0)
                            if (sampleSize < 0) break

                            val sampleTimeUs = extractor.sampleTime
                            if (sampleTimeUs < 0L || sampleTimeUs > safeEndUs) break

                            if (sampleTimeUs >= alignedStartUs) {
                                val rawOutPts = clipStartOffsetUs + (sampleTimeUs - alignedStartUs)
                                val outPtsUs = if (clipAudioSamples == 0 && idx > 0) {
                                    maxOf(rawOutPts, overallLastPtsUs + CLIP_BOUNDARY_GAP_US)
                                } else {
                                    maxOf(rawOutPts, lastAudioPtsUs)
                                }
                                bufferInfo.offset = 0
                                bufferInfo.size = sampleSize
                                bufferInfo.presentationTimeUs = outPtsUs
                                bufferInfo.flags = 0
                                muxer.writeSampleData(dstAudioTrack, buffer, bufferInfo)
                                lastAudioPtsUs = outPtsUs
                                clipAudioSamples++
                            }
                            if (!extractor.advance()) break
                        }
                        extractor.unselectTrack(sig.audioTrackIndex)
                    }

                    overallLastPtsUs = maxOf(lastVideoPtsUs, lastAudioPtsUs)
                    timelineOffsetUs = overallLastPtsUs + CLIP_BOUNDARY_GAP_US
                    onProgress(baseProgress + progressSlice, clipLabel)
                } finally {
                    runCatching { extractor.release() }
                }
            }

            if (totalVideoSamples == 0) {
                throw IllegalStateException("No video frames were written to the merged file.")
            }

            muxer.stop()
            muxerStarted = false

            return MergeMuxOutcome(
                outputDurationMs = (overallLastPtsUs / 1000L).coerceAtLeast(1L),
                audioIncluded = dstAudioTrack != -1,
                note = audioNote,
            )
        } finally {
            if (muxer != null) {
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
            }
        }
    }

    private fun inspectSegmentTracks(segment: VideoTimelineSegment, index: Int): TrackSignature {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, Uri.parse(segment.sourceUri), null)
            var videoTrack = -1
            var audioTrack = -1
            var maxBuf = DEFAULT_BUFFER_SIZE_BYTES

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
                if (videoTrack == -1 && mime.startsWith("video/")) {
                    videoTrack = i
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                } else if (audioTrack == -1 && mime.startsWith("audio/")) {
                    audioTrack = i
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            if (videoTrack == -1) {
                throw IllegalStateException("Clip ${index + 1} ('${segment.displayName}') has no readable video track.")
            }
            val vFmt = extractor.getTrackFormat(videoTrack)
            val vMime = vFmt.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
            if (vMime !in MP4_VIDEO_MIMES) {
                throw IncompatibleMergeException(
                    "Clip ${index + 1} ('${segment.displayName}') uses unsupported codec ($vMime) for lossless MP4 merge."
                )
            }
            val width = if (vFmt.containsKey(MediaFormat.KEY_WIDTH)) vFmt.getInteger(MediaFormat.KEY_WIDTH) else segment.width
            val height = if (vFmt.containsKey(MediaFormat.KEY_HEIGHT)) vFmt.getInteger(MediaFormat.KEY_HEIGHT) else segment.height

            val aFmt = if (audioTrack != -1) extractor.getTrackFormat(audioTrack) else null
            val aMime = aFmt?.getString(MediaFormat.KEY_MIME)?.lowercase()
            val sampleRate = if (aFmt != null && aFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                aFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                0
            }
            val channels = if (aFmt != null && aFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                aFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                0
            }

            return TrackSignature(
                videoTrackIndex = videoTrack,
                videoFormat = vFmt,
                videoMime = vMime,
                width = width,
                height = height,
                audioTrackIndex = audioTrack,
                audioFormat = aFmt,
                audioMime = aMime,
                audioSampleRate = sampleRate,
                audioChannels = channels,
                maxBufferSize = maxBuf,
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun checkStorageHeadroom(estimatedRequiredMb: Long): VideoMergeExportResult.InsufficientStorage? {
        val stat = runCatching { StatFs(context.cacheDir.absolutePath) }.getOrNull() ?: return null
        val availMb = stat.availableBytes / (1024L * 1024L)
        return if (availMb < estimatedRequiredMb) {
            VideoMergeExportResult.InsufficientStorage(availableMb = availMb, requiredMb = estimatedRequiredMb)
        } else {
            null
        }
    }

    private fun mapMergeError(e: Exception): String = when (e) {
        is SecurityException -> "Permission denied while reading or saving a video clip."
        is FileNotFoundException -> "One of the selected source videos could not be accessed."
        else -> e.localizedMessage ?: "Failed to merge selected videos."
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val DEFAULT_BUFFER_SIZE_BYTES = 1024 * 1024
        const val MAX_BUFFER_SIZE_BYTES = 4 * 1024 * 1024
        const val CLIP_BOUNDARY_GAP_US = 33_333L // ~1 frame at 30fps for clean monotonic PTS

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
    }
}
