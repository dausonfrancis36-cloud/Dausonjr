package com.example.domain.video

import java.util.UUID

data class VideoDuplicateResult(
    val segments: List<VideoTimelineSegment>,
    val duplicatedSegment: VideoTimelineSegment,
    val insertedIndex: Int,
)

data class VideoCloneResult(
    val segments: List<VideoTimelineSegment>,
    val clonedSegment: VideoTimelineSegment,
    val insertedIndex: Int,
)

data class VideoReplaceResult(
    val segments: List<VideoTimelineSegment>,
    val replacedSegment: VideoTimelineSegment,
    val replacedIndex: Int,
    val trimWindowPreservedExact: Boolean,
    val durationPreserved: Boolean,
    val note: String?,
)

sealed interface VideoMergeValidationResult {
    data class Ready(
        val orderedSegments: List<VideoTimelineSegment>,
        val totalDurationMs: Long,
        val losslessMp4Compatible: Boolean,
        val compatibilityNote: String?,
    ) : VideoMergeValidationResult

    data class Invalid(val reason: String) : VideoMergeValidationResult
}

data class ReplacementVideoInfo(
    val sourceUri: String,
    val displayName: String,
    val mimeType: String,
    val videoMimeType: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val fileSizeBytes: Long,
    val hasAudioTrack: Boolean,
)

/**
 * Pure Kotlin non-destructive operations for Video Merging, Duplicating,
 * Replacing, Cloning, and independent clip repositioning on the timeline.
 * None of these operations duplicate or modify physical source video files.
 */
object VideoClipOperationsMath {

    /**
     * Creates an identical independent copy of [segmentId] placed immediately
     * after the original clip on the timeline (zero physical file duplication).
     */
    fun duplicateSegment(
        segments: List<VideoTimelineSegment>,
        segmentId: String,
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): VideoDuplicateResult? {
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index == -1) return null

        val original = segments[index]
        val copy = original.copy(
            id = idGenerator(),
            instanceLabel = original.instanceLabel,
        )
        val insertIndex = index + 1
        val updated = segments.toMutableList().apply {
            add(insertIndex, copy)
        }.toList()

        return VideoDuplicateResult(
            segments = updated,
            duplicatedSegment = copy,
            insertedIndex = insertIndex,
        )
    }

    /**
     * Creates a new independent clone instance of [segmentId] tagged with a shared
     * [VideoTimelineSegment.sourceGroupId] and incremental [VideoTimelineSegment.instanceLabel].
     * Defaults to appending at the end of the timeline so cloned instances remain clearly
     * distinct from adjacent duplicates and can be repositioned/trimmed independently.
     */
    fun cloneSegment(
        segments: List<VideoTimelineSegment>,
        segmentId: String,
        insertAtIndex: Int = segments.size,
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): VideoCloneResult? {
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index == -1) return null

        val target = segments[index]
        val groupId = target.sourceGroupId ?: target.id
        val existingInGroup = segments.count { (it.sourceGroupId ?: it.id) == groupId }
        val nextCloneNumber = existingInGroup

        val updated = segments.toMutableList()
        if (target.sourceGroupId == null) {
            updated[index] = target.copy(sourceGroupId = groupId)
        }

        val clone = target.copy(
            id = idGenerator(),
            sourceGroupId = groupId,
            instanceLabel = "Clone $nextCloneNumber",
        )
        val safeInsertIndex = insertAtIndex.coerceIn(0, updated.size)
        updated.add(safeInsertIndex, clone)

        return VideoCloneResult(
            segments = updated.toList(),
            clonedSegment = clone,
            insertedIndex = safeInsertIndex,
        )
    }

    /**
     * Replaces strictly the segment matching [segmentId] at its exact timeline index
     * while preserving segment identity, clone lineage, and editing context (trim window
     * or clip duration) whenever technically possible.
     */
    fun replaceSegment(
        segments: List<VideoTimelineSegment>,
        segmentId: String,
        replacement: ReplacementVideoInfo,
        minDurationMs: Long = VideoTrimMath.MIN_TRIM_DURATION_MS,
    ): VideoReplaceResult? {
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index == -1) return null
        if (replacement.durationMs <= 0L) return null

        val previous = segments[index]
        val prevDurationMs = previous.durationMs
        val newTotal = replacement.durationMs
        val effectiveMin = minDurationMs.coerceIn(1L, newTotal)

        val trimWindowPreservedExact: Boolean
        val durationPreserved: Boolean
        val nextStart: Long
        val nextEnd: Long
        val note: String?

        when {
            previous.trimStartMs in 0L..newTotal &&
                previous.trimEndMs <= newTotal &&
                (previous.trimEndMs - previous.trimStartMs) >= effectiveMin -> {
                nextStart = previous.trimStartMs
                nextEnd = previous.trimEndMs
                trimWindowPreservedExact = true
                durationPreserved = true
                note = if (previous.isTrimmed) {
                    "Preserved exact trim range (${VideoTrimMath.formatTrimTimestamp(nextStart)}–${VideoTrimMath.formatTrimTimestamp(nextEnd)})."
                } else {
                    null
                }
            }
            prevDurationMs in effectiveMin..newTotal -> {
                nextStart = 0L
                nextEnd = prevDurationMs
                trimWindowPreservedExact = false
                durationPreserved = true
                note = "Kept clip duration (${VideoTrimMath.formatTrimTimestamp(prevDurationMs)}) starting at 00:00.0."
            }
            else -> {
                nextStart = 0L
                nextEnd = newTotal
                trimWindowPreservedExact = false
                durationPreserved = prevDurationMs == newTotal
                note = "Trim adjusted to match replacement video length (${VideoTrimMath.formatTrimTimestamp(newTotal)})."
            }
        }

        val replaced = previous.copy(
            sourceUri = replacement.sourceUri,
            displayName = replacement.displayName,
            mimeType = replacement.mimeType,
            videoMimeType = replacement.videoMimeType,
            sourceDurationMs = newTotal,
            trimStartMs = nextStart,
            trimEndMs = nextEnd,
            width = replacement.width,
            height = replacement.height,
            rotationDegrees = replacement.rotationDegrees,
            fileSizeBytes = replacement.fileSizeBytes,
            hasAudioTrack = replacement.hasAudioTrack,
        )

        val updated = segments.toMutableList().apply {
            this[index] = replaced
        }.toList()

        return VideoReplaceResult(
            segments = updated,
            replacedSegment = replaced,
            replacedIndex = index,
            trimWindowPreservedExact = trimWindowPreservedExact,
            durationPreserved = durationPreserved,
            note = note,
        )
    }

    /**
     * Moves a segment by [delta] slots (-1 = earlier, +1 = later) on the timeline.
     */
    fun moveSegment(
        segments: List<VideoTimelineSegment>,
        segmentId: String,
        delta: Int,
    ): List<VideoTimelineSegment> {
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index == -1 || delta == 0) return segments
        val targetIndex = (index + delta).coerceIn(0, segments.lastIndex)
        if (targetIndex == index) return segments

        val updated = segments.toMutableList()
        val moved = updated.removeAt(index)
        updated.add(targetIndex, moved)
        return updated.toList()
    }

    /**
     * Validates an ordered selection of timeline segments for merging (preview & lossless MP4 export).
     */
    fun validateMergeSelection(
        orderedSegments: List<VideoTimelineSegment>,
    ): VideoMergeValidationResult {
        if (orderedSegments.size < 2) {
            return VideoMergeValidationResult.Invalid("Select at least 2 clips to merge.")
        }

        val totalMs = VideoTimelineMath.totalDurationMs(orderedSegments)
        val first = orderedSegments.first()

        val unsupportedCodec = orderedSegments.firstOrNull {
            val mime = it.videoMimeType.lowercase()
            mime.isNotBlank() && mime !in MP4_MERGEABLE_VIDEO_MIMES
        }
        if (unsupportedCodec != null) {
            return VideoMergeValidationResult.Ready(
                orderedSegments = orderedSegments,
                totalDurationMs = totalMs,
                losslessMp4Compatible = false,
                compatibilityNote = "Sequence preview works offline. Lossless MP4 export requires H.264/HEVC clips ('${unsupportedCodec.displayName}' uses ${unsupportedCodec.videoMimeType}).",
            )
        }

        val codecMismatch = orderedSegments.firstOrNull {
            it.videoMimeType.lowercase() != first.videoMimeType.lowercase()
        }
        if (codecMismatch != null) {
            return VideoMergeValidationResult.Ready(
                orderedSegments = orderedSegments,
                totalDurationMs = totalMs,
                losslessMp4Compatible = false,
                compatibilityNote = "Sequence preview plays all clips continuously. Lossless MP4 file merge requires matching codecs (${first.videoMimeType} vs ${codecMismatch.videoMimeType}).",
            )
        }

        val resolutionMismatch = orderedSegments.firstOrNull {
            it.width > 0 && it.height > 0 &&
                first.width > 0 && first.height > 0 &&
                (it.width != first.width || it.height != first.height)
        }
        if (resolutionMismatch != null) {
            return VideoMergeValidationResult.Ready(
                orderedSegments = orderedSegments,
                totalDurationMs = totalMs,
                losslessMp4Compatible = false,
                compatibilityNote = "Sequence preview plays all clips continuously. Lossless MP4 file merge requires matching resolutions (${first.resolutionLabel} vs ${resolutionMismatch.resolutionLabel}).",
            )
        }

        return VideoMergeValidationResult.Ready(
            orderedSegments = orderedSegments,
            totalDurationMs = totalMs,
            losslessMp4Compatible = true,
            compatibilityNote = null,
        )
    }

    /**
     * Computes a cumulative timeline offset when shifting a segment across the list so callers
     * can keep the playhead anchored to the moved segment.
     */
    fun reorderIds(ids: List<String>, fromIndex: Int, toIndex: Int): List<String> {
        if (fromIndex !in ids.indices || toIndex !in ids.indices || fromIndex == toIndex) return ids
        val mutable = ids.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return mutable.toList()
    }

    private val MP4_MERGEABLE_VIDEO_MIMES = setOf(
        "video/avc",
        "video/hevc",
        "video/mp4v-es",
        "video/3gpp",
    )
}
