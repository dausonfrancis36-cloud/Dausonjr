package com.example

import com.example.domain.model.CodecSupport
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.PerformanceTier
import com.example.domain.model.ProjectManifest
import com.example.domain.model.StudioType
import com.example.domain.video.VideoPerformanceProfile
import com.example.domain.video.VideoPlaybackMode
import com.example.domain.video.VideoSplitResult
import com.example.domain.video.VideoTimelineMath
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTimelineState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTimelineMathTest {

    private fun segment(
        id: String,
        uri: String = "content://media/video/1",
        name: String = "sample.mp4",
        sourceDurationMs: Long = 10_000L,
        trimStartMs: Long = 0L,
        trimEndMs: Long = sourceDurationMs,
    ) = VideoTimelineSegment(
        id = id,
        sourceUri = uri,
        displayName = name,
        sourceDurationMs = sourceDurationMs,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        width = 1920,
        height = 1080,
    )

    private fun deviceCaps(tier: PerformanceTier) = DeviceCapabilities(
        deviceModel = "Test ${tier.name}",
        manufacturer = "Test",
        hardwareBoard = "board",
        androidVersionLabel = "Android 15 (API 35)",
        apiLevel = 35,
        totalRamMb = when (tier) {
            PerformanceTier.ENTRY -> 3000L
            PerformanceTier.BALANCED -> 5800L
            PerformanceTier.HIGH -> 12000L
        },
        availableRamMb = 2000L,
        isLowRamDevice = tier == PerformanceTier.ENTRY,
        cpuCores = 8,
        supportedAbis = listOf("arm64-v8a"),
        openGlEsVersion = "3.2",
        availableStorageMb = 32_000L,
        totalStorageMb = 128_000L,
        codecSupportList = listOf(CodecSupport("video/avc", "H.264", true, true, 1920, 1080, 60)),
        performanceTier = tier,
        recommendedPreviewScale = 0.75f,
        recommendedMaxExportWidth = 1920,
        recommendedMaxExportHeight = 1080,
        recommendedMaxFps = 30,
        supports1080pHardwareEncode = tier != PerformanceTier.ENTRY,
        warnings = emptyList(),
        inspectedAtMillis = 1L,
    )

    @Test
    fun `computePlacements and locateAtTimelinePosition map multi-segment timeline accurately`() {
        val seg1 = segment("s1", uri = "content://v/1", sourceDurationMs = 10_000L, trimStartMs = 2_000L, trimEndMs = 6_000L) // 4s
        val seg2 = segment("s2", uri = "content://v/2", sourceDurationMs = 8_000L, trimStartMs = 1_000L, trimEndMs = 6_000L) // 5s
        val timeline = listOf(seg1, seg2)

        assertEquals(9_000L, VideoTimelineMath.totalDurationMs(timeline))

        val placements = VideoTimelineMath.computePlacements(timeline)
        assertEquals(0L, placements[0].timelineStartMs)
        assertEquals(4_000L, placements[0].timelineEndMs)
        assertEquals(4_000L, placements[1].timelineStartMs)
        assertEquals(9_000L, placements[1].timelineEndMs)

        // Inside first trimmed clip
        val m1 = VideoTimelineMath.locateAtTimelinePosition(timeline, 1_500L)!!
        assertEquals("s1", m1.segment.id)
        assertEquals(3_500L, m1.sourcePositionMs)

        // Boundary at start of second clip
        val m2 = VideoTimelineMath.locateAtTimelinePosition(timeline, 4_000L)!!
        assertEquals("s2", m2.segment.id)
        assertEquals(1_000L, m2.sourcePositionMs)

        // Near end of second clip
        val m3 = VideoTimelineMath.locateAtTimelinePosition(timeline, 8_500L)!!
        assertEquals("s2", m3.segment.id)
        assertEquals(5_500L, m3.sourcePositionMs)
    }

    @Test
    fun `trimming segment preserves source duration and does not affect sibling segment`() {
        val s1 = segment("s1", uri = "content://v/1", sourceDurationMs = 12_000L, trimStartMs = 0L, trimEndMs = 6_000L)
        val s2 = segment("s2", uri = "content://v/1", sourceDurationMs = 12_000L, trimStartMs = 6_000L, trimEndMs = 12_000L)

        val trimmedS1 = VideoTimelineMath.clampSegmentTrim(s1, newStartMs = 1_000L, newEndMs = 4_500L)
        assertEquals(12_000L, trimmedS1.sourceDurationMs)
        assertEquals(1_000L, trimmedS1.trimStartMs)
        assertEquals(4_500L, trimmedS1.trimEndMs)
        assertEquals(3_500L, trimmedS1.durationMs)
        assertTrue(trimmedS1.isTrimmed)

        // Sibling stays untouched
        assertEquals(6_000L, s2.trimStartMs)
        assertEquals(12_000L, s2.trimEndMs)
        assertEquals(6_000L, s2.durationMs)
    }

    @Test
    fun `splitSegment creates two independent segments preserving order and total duration`() {
        var nextId = 0
        val idGen = { "seg_${++nextId}" }
        val original = segment("orig", uri = "content://v/1", sourceDurationMs = 10_000L, trimStartMs = 1_000L, trimEndMs = 9_000L)

        val result = VideoTimelineMath.splitSegment(
            segments = listOf(original),
            segmentId = "orig",
            sourceSplitMs = 4_000L,
            idGenerator = idGen,
        )
        assertTrue(result is VideoSplitResult.Success)
        val success = result as VideoSplitResult.Success

        assertEquals(2, success.segments.size)
        assertNotEquals(success.leftSegment.id, success.rightSegment.id)
        assertEquals(original.sourceUri, success.leftSegment.sourceUri)
        assertEquals(original.sourceUri, success.rightSegment.sourceUri)
        assertEquals(1_000L, success.leftSegment.trimStartMs)
        assertEquals(4_000L, success.leftSegment.trimEndMs)
        assertEquals(4_000L, success.rightSegment.trimStartMs)
        assertEquals(9_000L, success.rightSegment.trimEndMs)
        assertEquals(original.durationMs, VideoTimelineMath.totalDurationMs(success.segments))

        // Second split on right segment produces 3 independent segments
        val splitAgain = VideoTimelineMath.splitSegment(
            segments = success.segments,
            segmentId = success.rightSegment.id,
            sourceSplitMs = 7_000L,
            idGenerator = idGen,
        ) as VideoSplitResult.Success
        assertEquals(3, splitAgain.segments.size)
        assertEquals(original.durationMs, VideoTimelineMath.totalDurationMs(splitAgain.segments))
    }

    @Test
    fun `splitSegment rejects playhead outside clip or too close to edges`() {
        val original = segment("orig", sourceDurationMs = 5_000L, trimStartMs = 0L, trimEndMs = 5_000L)

        val atStart = VideoTimelineMath.splitSegment(listOf(original), "orig", sourceSplitMs = 0L)
        assertTrue(atStart is VideoSplitResult.CannotSplit)

        val tooCloseToStart = VideoTimelineMath.splitSegment(listOf(original), "orig", sourceSplitMs = 200L)
        assertTrue(tooCloseToStart is VideoSplitResult.CannotSplit)

        val tooCloseToEnd = VideoTimelineMath.splitSegment(listOf(original), "orig", sourceSplitMs = 4_800L)
        assertTrue(tooCloseToEnd is VideoSplitResult.CannotSplit)

        val tooShort = segment("tiny", sourceDurationMs = 800L)
        val cannotSplitShort = VideoTimelineMath.splitSegment(listOf(tooShort), "tiny", sourceSplitMs = 400L)
        assertTrue(cannotSplitShort is VideoSplitResult.CannotSplit)
    }

    @Test
    fun `deleteSegment removes only target segment even when siblings share source URI`() {
        val s1 = segment("s1", uri = "content://v/same", sourceDurationMs = 12_000L, trimStartMs = 0L, trimEndMs = 4_000L)
        val s2 = segment("s2", uri = "content://v/same", sourceDurationMs = 12_000L, trimStartMs = 4_000L, trimEndMs = 8_000L)
        val s3 = segment("s3", uri = "content://v/same", sourceDurationMs = 12_000L, trimStartMs = 8_000L, trimEndMs = 12_000L)

        // Delete middle segment
        val afterMidDelete = VideoTimelineMath.deleteSegment(listOf(s1, s2, s3), "s2", currentPlayheadMs = 6_000L)
        assertEquals(listOf("s1", "s3"), afterMidDelete.segments.map { it.id })
        assertEquals(8_000L, VideoTimelineMath.totalDurationMs(afterMidDelete.segments))
        assertEquals(4_000L, afterMidDelete.nextPlayheadPositionMs)
        assertEquals("s3", afterMidDelete.nextSelectedSegmentId)

        // Delete final remaining segment
        val afterFirst = VideoTimelineMath.deleteSegment(afterMidDelete.segments, "s1", currentPlayheadMs = 1_000L)
        val afterAll = VideoTimelineMath.deleteSegment(afterFirst.segments, "s3", currentPlayheadMs = 0L)
        assertTrue(afterAll.segments.isEmpty())
        assertNull(afterAll.nextSelectedSegmentId)
        assertEquals(0L, afterAll.nextPlayheadPositionMs)
    }

    @Test
    fun `computePlaybackAdvance handles seamless split crossing deleted gap seek clip preview and end rewind`() {
        val left = segment("left", uri = "content://v/1", sourceDurationMs = 10_000L, trimStartMs = 0L, trimEndMs = 3_000L)
        val right = segment("right", uri = "content://v/1", sourceDurationMs = 10_000L, trimStartMs = 3_000L, trimEndMs = 6_000L)
        val other = segment("other", uri = "content://v/2", sourceDurationMs = 5_000L, trimStartMs = 1_000L, trimEndMs = 4_000L)

        // Seamless continuous split crossing (same URI, contiguous boundary)
        val crossSplit = VideoTimelineMath.computePlaybackAdvance(
            segments = listOf(left, right, other),
            activeSegmentId = "left",
            reportedSourceMs = 2_990L,
            playbackMode = VideoPlaybackMode.TIMELINE,
        )
        assertEquals("right", crossSplit.targetSegmentId)
        assertEquals(3_000L, crossSplit.targetSourcePositionMs)
        assertEquals(3_000L, crossSplit.timelinePositionMs)
        assertFalse(crossSplit.shouldSeekPlayer)
        assertFalse(crossSplit.shouldStopPlayback)

        // Non-contiguous transition (middle trimmed/deleted) requires seek
        val rightWithGap = right.copy(trimStartMs = 5_000L, trimEndMs = 8_000L)
        val crossGap = VideoTimelineMath.computePlaybackAdvance(
            segments = listOf(left, rightWithGap),
            activeSegmentId = "left",
            reportedSourceMs = 3_000L,
            playbackMode = VideoPlaybackMode.TIMELINE,
        )
        assertEquals("right", crossGap.targetSegmentId)
        assertEquals(5_000L, crossGap.targetSourcePositionMs)
        assertTrue(crossGap.shouldSeekPlayer)

        // Single-clip preview stops & resets to clip start instead of advancing to next clip
        val previewStop = VideoTimelineMath.computePlaybackAdvance(
            segments = listOf(left, right),
            activeSegmentId = "left",
            reportedSourceMs = 3_000L,
            playbackMode = VideoPlaybackMode.SELECTED_CLIP,
        )
        assertEquals("left", previewStop.targetSegmentId)
        assertEquals(0L, previewStop.targetSourcePositionMs)
        assertTrue(previewStop.shouldStopPlayback)
        assertTrue(previewStop.reachedEndOfClipOrTimeline)

        // Final clip end stops & rewinds timeline to 0
        val timelineEnd = VideoTimelineMath.computePlaybackAdvance(
            segments = listOf(left, other),
            activeSegmentId = "other",
            reportedSourceMs = 4_000L,
            playbackMode = VideoPlaybackMode.TIMELINE,
        )
        assertEquals("left", timelineEnd.targetSegmentId)
        assertEquals(0L, timelineEnd.timelinePositionMs)
        assertTrue(timelineEnd.shouldStopPlayback)
        assertTrue(timelineEnd.shouldSeekPlayer)
    }

    @Test
    fun `VideoPerformanceProfile scales thumbnails poll interval and mux buffers by device tier`() {
        val entry = VideoPerformanceProfile.forCapabilities(deviceCaps(PerformanceTier.ENTRY))
        val balanced = VideoPerformanceProfile.forCapabilities(deviceCaps(PerformanceTier.BALANCED))
        val high = VideoPerformanceProfile.forCapabilities(deviceCaps(PerformanceTier.HIGH))

        assertTrue(entry.maxThumbnailsPerClip < balanced.maxThumbnailsPerClip)
        assertTrue(balanced.maxThumbnailsPerClip < high.maxThumbnailsPerClip)
        assertTrue(entry.muxBufferCapBytes < balanced.muxBufferCapBytes)
        assertTrue(balanced.muxBufferCapBytes < high.muxBufferCapBytes)
        assertTrue(entry.playbackPollIntervalMs > balanced.playbackPollIntervalMs)
        assertTrue(balanced.playbackPollIntervalMs > high.playbackPollIntervalMs)
    }

    @Test
    fun `ProjectManifest serializes and restores VideoTimelineState safely`() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val timelineState = VideoTimelineState(
            segments = listOf(
                segment("a", uri = "content://v/1", sourceDurationMs = 10_000L, trimStartMs = 1_000L, trimEndMs = 4_000L),
                segment("b", uri = "content://v/1", sourceDurationMs = 10_000L, trimStartMs = 4_000L, trimEndMs = 9_000L),
            ),
            selectedSegmentId = "b",
            playheadPositionMs = 3_500L,
        )
        val manifest = ProjectManifest(
            projectId = "vid-proj-1",
            studioType = StudioType.VIDEO,
            createdInMode = EditingMode.STANDARD,
            videoTimelineState = timelineState,
        )
        val encoded = json.encodeToString(manifest)
        val decoded = json.decodeFromString<ProjectManifest>(encoded)

        val decodedTimeline = decoded.videoTimelineState
        assertEquals(timelineState, decodedTimeline)
        assertEquals(2, decodedTimeline!!.segments.size)
        assertEquals("b", decodedTimeline.selectedSegmentId)
    }
}
