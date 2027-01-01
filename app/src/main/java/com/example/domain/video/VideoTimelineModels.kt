package com.example.domain.video

import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.PerformanceTier
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Non-destructive reference to a segment on the Video Studio timeline.
 * Multiple segments produced by splitting share the same [sourceUri] while
 * maintaining independent [id], [trimStartMs], and [trimEndMs] values.
 */
@Serializable
data class VideoTimelineSegment(
    val id: String = UUID.randomUUID().toString(),
    val sourceUri: String,
    val displayName: String,
    val mimeType: String = "video/mp4",
    val videoMimeType: String = "video/avc",
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val width: Int = 0,
    val height: Int = 0,
    val rotationDegrees: Int = 0,
    val fileSizeBytes: Long = 0L,
    val hasAudioTrack: Boolean = false,
    val sourceGroupId: String? = null,
    val instanceLabel: String? = null,
    val edits: VideoClipEdits = VideoClipEdits(),
) {
    val durationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)

    val isTrimmed: Boolean
        get() = trimStartMs > 0L || trimEndMs < sourceDurationMs

    val isCloneInstance: Boolean
        get() = instanceLabel != null

    val effectiveRotationDegrees: Int
        get() = VideoEditMath.effectiveRotationDegrees(rotationDegrees, edits.rotationDegrees)

    val hasAnyEdits: Boolean
        get() = isTrimmed || edits.hasAnyEdits

    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}×${height}" else "Unknown"
}

/**
 * Serializable timeline state persisted inside [com.example.domain.model.ProjectManifest]
 * so Video Studio projects remember imported clips, trims, splits, and deletions offline.
 */
@Serializable
data class VideoTimelineState(
    val segments: List<VideoTimelineSegment> = emptyList(),
    val selectedSegmentId: String? = null,
    val playheadPositionMs: Long = 0L,
)

enum class VideoPlaybackMode {
    TIMELINE,
    SELECTED_CLIP,
}

/**
 * Adapts Video Studio preview memory, thumbnail extraction, polling cadence,
 * and muxing buffer caps according to the device's detected hardware tier.
 */
data class VideoPerformanceProfile(
    val tier: PerformanceTier,
    val label: String,
    val maxThumbnailsPerClip: Int,
    val thumbnailWidthPx: Int,
    val thumbnailHeightPx: Int,
    val playbackPollIntervalMs: Long,
    val muxBufferCapBytes: Int,
) {
    companion object {
        fun forCapabilities(capabilities: DeviceCapabilities?): VideoPerformanceProfile {
            val tier = capabilities?.performanceTier ?: PerformanceTier.BALANCED
            return when (tier) {
                PerformanceTier.ENTRY -> VideoPerformanceProfile(
                    tier = PerformanceTier.ENTRY,
                    label = "Low-RAM Profile",
                    maxThumbnailsPerClip = 4,
                    thumbnailWidthPx = 96,
                    thumbnailHeightPx = 54,
                    playbackPollIntervalMs = 150L,
                    muxBufferCapBytes = 1 * 1024 * 1024,
                )
                PerformanceTier.BALANCED -> VideoPerformanceProfile(
                    tier = PerformanceTier.BALANCED,
                    label = "Balanced 1080p",
                    maxThumbnailsPerClip = 6,
                    thumbnailWidthPx = 128,
                    thumbnailHeightPx = 72,
                    playbackPollIntervalMs = 100L,
                    muxBufferCapBytes = 2 * 1024 * 1024,
                )
                PerformanceTier.HIGH -> VideoPerformanceProfile(
                    tier = PerformanceTier.HIGH,
                    label = "High Headroom",
                    maxThumbnailsPerClip = 8,
                    thumbnailWidthPx = 160,
                    thumbnailHeightPx = 90,
                    playbackPollIntervalMs = 66L,
                    muxBufferCapBytes = 4 * 1024 * 1024,
                )
            }
        }
    }
}

data class TimelineSegmentPlacement(
    val segment: VideoTimelineSegment,
    val index: Int,
    val timelineStartMs: Long,
    val timelineEndMs: Long,
) {
    val durationMs: Long get() = (timelineEndMs - timelineStartMs).coerceAtLeast(0L)
}

data class TimelinePositionMapping(
    val segment: VideoTimelineSegment,
    val segmentIndex: Int,
    val segmentOffsetMs: Long,
    val sourcePositionMs: Long,
    val timelinePositionMs: Long,
    val timelineStartMs: Long,
    val timelineEndMs: Long,
)

sealed interface VideoSplitResult {
    data class Success(
        val segments: List<VideoTimelineSegment>,
        val leftSegment: VideoTimelineSegment,
        val rightSegment: VideoTimelineSegment,
        val splitSourceMs: Long,
    ) : VideoSplitResult

    data class CannotSplit(val reason: String) : VideoSplitResult
}

data class VideoDeleteResult(
    val segments: List<VideoTimelineSegment>,
    val removedSegment: VideoTimelineSegment?,
    val nextSelectedSegmentId: String?,
    val nextPlayheadPositionMs: Long,
)

data class PlaybackAdvanceResult(
    val timelinePositionMs: Long,
    val targetSegmentId: String?,
    val targetSourcePositionMs: Long,
    val shouldSeekPlayer: Boolean,
    val shouldStopPlayback: Boolean,
    val reachedEndOfClipOrTimeline: Boolean,
)

/**
 * Pure Kotlin timeline math for non-destructive trimming, splitting, deleting,
 * and playhead synchronization across independent video segments.
 */
object VideoTimelineMath {

    fun totalDurationMs(segments: List<VideoTimelineSegment>): Long =
        segments.sumOf { it.durationMs }

    fun computePlacements(segments: List<VideoTimelineSegment>): List<TimelineSegmentPlacement> {
        var cursor = 0L
        return segments.mapIndexed { index, segment ->
            val start = cursor
            val end = start + segment.durationMs
            cursor = end
            TimelineSegmentPlacement(
                segment = segment,
                index = index,
                timelineStartMs = start,
                timelineEndMs = end,
            )
        }
    }

    fun placementForSegment(
        segments: List<VideoTimelineSegment>,
        segmentId: String?,
    ): TimelineSegmentPlacement? {
        if (segmentId == null) return null
        return computePlacements(segments).firstOrNull { it.segment.id == segmentId }
    }

    fun locateAtTimelinePosition(
        segments: List<VideoTimelineSegment>,
        timelinePositionMs: Long,
    ): TimelinePositionMapping? {
        if (segments.isEmpty()) return null
        val placements = computePlacements(segments)
        val total = placements.last().timelineEndMs
        val clampedPos = timelinePositionMs.coerceIn(0L, total)

        val chosen = placements.firstOrNull { clampedPos < it.timelineEndMs }
            ?: placements.last()
        val offset = (clampedPos - chosen.timelineStartMs).coerceIn(0L, chosen.durationMs)
        val sourcePos = (chosen.segment.trimStartMs + offset)
            .coerceIn(chosen.segment.trimStartMs, chosen.segment.trimEndMs)

        return TimelinePositionMapping(
            segment = chosen.segment,
            segmentIndex = chosen.index,
            segmentOffsetMs = offset,
            sourcePositionMs = sourcePos,
            timelinePositionMs = clampedPos,
            timelineStartMs = chosen.timelineStartMs,
            timelineEndMs = chosen.timelineEndMs,
        )
    }

    fun timelinePositionForSource(
        segments: List<VideoTimelineSegment>,
        segmentId: String,
        sourcePositionMs: Long,
    ): Long {
        val placement = placementForSegment(segments, segmentId) ?: return 0L
        val clampedSource = sourcePositionMs.coerceIn(
            placement.segment.trimStartMs,
            placement.segment.trimEndMs,
        )
        return placement.timelineStartMs + (clampedSource - placement.segment.trimStartMs)
    }

    /**
     * Trims a single segment non-destructively within its original [VideoTimelineSegment.sourceDurationMs].
     */
    fun clampSegmentTrim(
        segment: VideoTimelineSegment,
        newStartMs: Long,
        newEndMs: Long,
        minDurationMs: Long = VideoTrimMath.MIN_TRIM_DURATION_MS,
    ): VideoTimelineSegment {
        val clamped = VideoTrimMath.clampTrimRange(
            startMs = newStartMs,
            endMs = newEndMs,
            totalDurationMs = segment.sourceDurationMs,
            minDurationMs = minDurationMs,
        )
        return segment.copy(
            trimStartMs = clamped.startMs,
            trimEndMs = clamped.endMs,
        )
    }

    fun canSplitAt(
        segment: VideoTimelineSegment,
        sourceSplitMs: Long,
        minSegmentDurationMs: Long = VideoTrimMath.MIN_TRIM_DURATION_MS,
    ): Boolean {
        val minRequired = minSegmentDurationMs.coerceAtLeast(1L)
        if (segment.durationMs < minRequired * 2L) return false
        return sourceSplitMs - segment.trimStartMs >= minRequired &&
            segment.trimEndMs - sourceSplitMs >= minRequired
    }

    /**
     * Splits the segment matching [segmentId] at [sourceSplitMs] into two independent segments
     * preserving playback order and total duration. Neither segment mutates the source URI.
     */
    fun splitSegment(
        segments: List<VideoTimelineSegment>,
        segmentId: String,
        sourceSplitMs: Long,
        minSegmentDurationMs: Long = VideoTrimMath.MIN_TRIM_DURATION_MS,
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): VideoSplitResult {
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index == -1) {
            return VideoSplitResult.CannotSplit("Select a clip on the timeline to split.")
        }
        val target = segments[index]
        val minRequired = minSegmentDurationMs.coerceAtLeast(1L)
        if (target.durationMs < minRequired * 2L) {
            return VideoSplitResult.CannotSplit(
                "Clip is too short to split (minimum ${VideoTrimMath.formatTrimTimestamp(minRequired * 2L)})."
            )
        }
        if (sourceSplitMs <= target.trimStartMs || sourceSplitMs >= target.trimEndMs) {
            return VideoSplitResult.CannotSplit("Move the playhead inside the selected clip to split it.")
        }
        if (!canSplitAt(target, sourceSplitMs, minRequired)) {
            return VideoSplitResult.CannotSplit(
                "Move the playhead at least ${VideoTrimMath.formatTrimTimestamp(minRequired)} away from the clip edge."
            )
        }

        val left = target.copy(
            id = idGenerator(),
            trimEndMs = sourceSplitMs,
        )
        val right = target.copy(
            id = idGenerator(),
            trimStartMs = sourceSplitMs,
        )

        val updated = segments.toMutableList().apply {
            removeAt(index)
            add(index, left)
            add(index + 1, right)
        }

        return VideoSplitResult.Success(
            segments = updated,
            leftSegment = left,
            rightSegment = right,
            splitSourceMs = sourceSplitMs,
        )
    }

    /**
     * Deletes strictly the segment matching [segmentId] without affecting sibling segments
     * (even when they share the same source video URI).
     */
    fun deleteSegment(
        segments: List<VideoTimelineSegment>,
        segmentId: String,
        currentPlayheadMs: Long,
    ): VideoDeleteResult {
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index == -1) {
            return VideoDeleteResult(
                segments = segments,
                removedSegment = null,
                nextSelectedSegmentId = segments.firstOrNull()?.id,
                nextPlayheadPositionMs = currentPlayheadMs.coerceIn(0L, totalDurationMs(segments)),
            )
        }

        val placementsBefore = computePlacements(segments)
        val removedPlacement = placementsBefore[index]
        val remaining = segments.toMutableList().apply { removeAt(index) }.toList()

        if (remaining.isEmpty()) {
            return VideoDeleteResult(
                segments = emptyList(),
                removedSegment = removedPlacement.segment,
                nextSelectedSegmentId = null,
                nextPlayheadPositionMs = 0L,
            )
        }

        val nextTotal = totalDurationMs(remaining)
        val nextPlayhead = when {
            currentPlayheadMs < removedPlacement.timelineStartMs -> currentPlayheadMs
            currentPlayheadMs > removedPlacement.timelineEndMs ->
                (currentPlayheadMs - removedPlacement.durationMs)
            else -> removedPlacement.timelineStartMs
        }.coerceIn(0L, nextTotal)

        val nextIndex = index.coerceAtMost(remaining.lastIndex)
        val nextSelectedId = remaining[nextIndex].id

        return VideoDeleteResult(
            segments = remaining,
            removedSegment = removedPlacement.segment,
            nextSelectedSegmentId = nextSelectedId,
            nextPlayheadPositionMs = nextPlayhead,
        )
    }

    /**
     * Computes how playback should advance when the underlying player reports [reportedSourceMs]
     * for [activeSegmentId]. Handles both full timeline sequencing and single-clip trim preview.
     */
    fun computePlaybackAdvance(
        segments: List<VideoTimelineSegment>,
        activeSegmentId: String,
        reportedSourceMs: Long,
        playbackMode: VideoPlaybackMode,
        endToleranceMs: Long = 35L,
    ): PlaybackAdvanceResult {
        val placements = computePlacements(segments)
        val activeIndex = placements.indexOfFirst { it.segment.id == activeSegmentId }
        if (activeIndex == -1) {
            return PlaybackAdvanceResult(
                timelinePositionMs = 0L,
                targetSegmentId = segments.firstOrNull()?.id,
                targetSourcePositionMs = segments.firstOrNull()?.trimStartMs ?: 0L,
                shouldSeekPlayer = true,
                shouldStopPlayback = true,
                reachedEndOfClipOrTimeline = true,
            )
        }

        val active = placements[activeIndex]
        val segment = active.segment
        val clampedSource = reportedSourceMs.coerceIn(segment.trimStartMs, segment.trimEndMs)

        if (reportedSourceMs < segment.trimEndMs - endToleranceMs) {
            return PlaybackAdvanceResult(
                timelinePositionMs = active.timelineStartMs + (clampedSource - segment.trimStartMs),
                targetSegmentId = segment.id,
                targetSourcePositionMs = clampedSource,
                shouldSeekPlayer = false,
                shouldStopPlayback = false,
                reachedEndOfClipOrTimeline = false,
            )
        }

        // Reached end of active segment
        if (playbackMode == VideoPlaybackMode.SELECTED_CLIP) {
            return PlaybackAdvanceResult(
                timelinePositionMs = active.timelineStartMs,
                targetSegmentId = segment.id,
                targetSourcePositionMs = segment.trimStartMs,
                shouldSeekPlayer = true,
                shouldStopPlayback = true,
                reachedEndOfClipOrTimeline = true,
            )
        }

        // In TIMELINE mode, advance seamlessly to next segment if one exists
        if (activeIndex < placements.lastIndex) {
            val next = placements[activeIndex + 1]
            val continuousSameSource =
                next.segment.sourceUri == segment.sourceUri &&
                    kotlin.math.abs(next.segment.trimStartMs - segment.trimEndMs) <= 120L
            return PlaybackAdvanceResult(
                timelinePositionMs = next.timelineStartMs,
                targetSegmentId = next.segment.id,
                targetSourcePositionMs = next.segment.trimStartMs,
                shouldSeekPlayer = !continuousSameSource,
                shouldStopPlayback = false,
                reachedEndOfClipOrTimeline = false,
            )
        }

        // End of final segment in timeline
        return PlaybackAdvanceResult(
            timelinePositionMs = 0L,
            targetSegmentId = placements.first().segment.id,
            targetSourcePositionMs = placements.first().segment.trimStartMs,
            shouldSeekPlayer = true,
            shouldStopPlayback = true,
            reachedEndOfClipOrTimeline = true,
        )
    }

    /**
     * Generates a readable segment label such as "Clip 1" or "Clip 2".
     */
    fun segmentLabel(index: Int): String = "Clip ${index + 1}"
}
