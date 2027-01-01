package com.example

import com.example.domain.model.EditingMode
import com.example.domain.model.ProjectManifest
import com.example.domain.model.StudioType
import com.example.domain.video.ReplacementVideoInfo
import com.example.domain.video.VideoClipOperationsMath
import com.example.domain.video.VideoMergeValidationResult
import com.example.domain.video.VideoTimelineMath
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTimelineState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoClipOperationsMathTest {

    private fun segment(
        id: String,
        uri: String = "content://media/video/1",
        name: String = "clip.mp4",
        mime: String = "video/avc",
        sourceDurationMs: Long = 10_000L,
        trimStartMs: Long = 0L,
        trimEndMs: Long = sourceDurationMs,
        width: Int = 1920,
        height: Int = 1080,
    ) = VideoTimelineSegment(
        id = id,
        sourceUri = uri,
        displayName = name,
        videoMimeType = mime,
        sourceDurationMs = sourceDurationMs,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        width = width,
        height = height,
        hasAudioTrack = true,
    )

    @Test
    fun `duplicateSegment inserts identical independent copy right after original without copying URI`() {
        var nextId = 0
        val s1 = segment("orig_1", uri = "content://v/1", sourceDurationMs = 12_000L, trimStartMs = 2_000L, trimEndMs = 8_000L)
        val s2 = segment("orig_2", uri = "content://v/2", sourceDurationMs = 5_000L)

        val result = VideoClipOperationsMath.duplicateSegment(listOf(s1, s2), "orig_1") { "dup_${++nextId}" }!!
        assertEquals(3, result.segments.size)
        assertEquals(1, result.insertedIndex)
        assertEquals(listOf("orig_1", "dup_1", "orig_2"), result.segments.map { it.id })

        val dup = result.duplicatedSegment
        assertNotEquals(s1.id, dup.id)
        assertEquals(s1.sourceUri, dup.sourceUri) // zero physical media duplication
        assertEquals(s1.trimStartMs, dup.trimStartMs)
        assertEquals(s1.trimEndMs, dup.trimEndMs)
        assertEquals(17_000L, VideoTimelineMath.totalDurationMs(result.segments))

        // Trimming duplicate leaves original untouched
        val editedDup = VideoTimelineMath.clampSegmentTrim(dup, 3_000L, 6_000L)
        assertEquals(6_000L, s1.durationMs)
        assertEquals(3_000L, editedDup.durationMs)
    }

    @Test
    fun `cloneSegment creates independent lineage instances with distinct labels and supports repositioning`() {
        var nextId = 0
        val s1 = segment("orig_1", uri = "content://v/1", sourceDurationMs = 10_000L, trimStartMs = 1_000L, trimEndMs = 6_000L)
        val s2 = segment("orig_2", uri = "content://v/2", sourceDurationMs = 4_000L)

        val clone1Result = VideoClipOperationsMath.cloneSegment(listOf(s1, s2), "orig_1") { "clone_${++nextId}" }!!
        assertEquals(3, clone1Result.segments.size)
        assertEquals(2, clone1Result.insertedIndex) // appended to end
        assertEquals("Clone 1", clone1Result.clonedSegment.instanceLabel)
        assertEquals("orig_1", clone1Result.clonedSegment.sourceGroupId)
        assertEquals("orig_1", clone1Result.segments[0].sourceGroupId)
        assertNull(clone1Result.segments[0].instanceLabel) // original stays unlabeled
        assertEquals(s1.sourceUri, clone1Result.clonedSegment.sourceUri) // no file duplication

        val clone2Result = VideoClipOperationsMath.cloneSegment(clone1Result.segments, "clone_1") { "clone_${++nextId}" }!!
        assertEquals(4, clone2Result.segments.size)
        assertEquals("Clone 2", clone2Result.clonedSegment.instanceLabel)
        assertEquals("orig_1", clone2Result.clonedSegment.sourceGroupId)

        // Independent repositioning of Clone 1 earlier in timeline
        val moved = VideoClipOperationsMath.moveSegment(clone2Result.segments, "clone_1", delta = -2)
        assertEquals(listOf("clone_1", "orig_1", "orig_2", "clone_2"), moved.map { it.id })

        // Independent trimming of Clone 1 does not alter original or Clone 2
        val trimmedClone1 = VideoTimelineMath.clampSegmentTrim(moved[0], 2_000L, 4_000L)
        assertEquals(2_000L, trimmedClone1.durationMs)
        assertEquals(5_000L, moved[1].durationMs)
        assertEquals(5_000L, moved[3].durationMs)
    }

    @Test
    fun `replaceSegment preserves exact slot position and adapts editing context safely`() {
        val s1 = segment("s1", uri = "content://v/old1", name = "old1.mp4", sourceDurationMs = 10_000L, trimStartMs = 2_000L, trimEndMs = 7_000L)
        val s2 = segment("s2", uri = "content://v/keep", name = "keep.mp4", sourceDurationMs = 8_000L)
        val s3 = segment("s3", uri = "content://v/old1", name = "old1.mp4", sourceDurationMs = 10_000L) // shares old URI

        // Case 1: Longer replacement preserves exact [2s, 7s] trim window
        val exactRes = VideoClipOperationsMath.replaceSegment(
            segments = listOf(s1, s2, s3),
            segmentId = "s1",
            replacement = ReplacementVideoInfo(
                sourceUri = "content://v/new_long",
                displayName = "new_long.mp4",
                mimeType = "video/mp4",
                videoMimeType = "video/avc",
                durationMs = 15_000L,
                width = 1920,
                height = 1080,
                rotationDegrees = 0,
                fileSizeBytes = 20_000_000L,
                hasAudioTrack = true,
            ),
        )!!
        assertEquals(0, exactRes.replacedIndex)
        assertEquals(listOf("s1", "s2", "s3"), exactRes.segments.map { it.id })
        assertTrue(exactRes.trimWindowPreservedExact)
        assertEquals("content://v/new_long", exactRes.segments[0].sourceUri)
        assertEquals(2_000L, exactRes.segments[0].trimStartMs)
        assertEquals(7_000L, exactRes.segments[0].trimEndMs)
        // Sibling s3 sharing the old URI is unaffected!
        assertEquals("content://v/old1", exactRes.segments[2].sourceUri)

        // Case 2: Shorter-than-end but >= clip duration (6s >= 5s) preserves 5s duration from 0s
        val durationRes = VideoClipOperationsMath.replaceSegment(
            segments = listOf(s1, s2),
            segmentId = "s1",
            replacement = ReplacementVideoInfo(
                sourceUri = "content://v/new_mid",
                displayName = "new_mid.mp4",
                mimeType = "video/mp4",
                videoMimeType = "video/avc",
                durationMs = 6_000L,
                width = 1920,
                height = 1080,
                rotationDegrees = 0,
                fileSizeBytes = 8_000_000L,
                hasAudioTrack = true,
            ),
        )!!
        assertFalse(durationRes.trimWindowPreservedExact)
        assertTrue(durationRes.durationPreserved)
        assertEquals(0L, durationRes.replacedSegment.trimStartMs)
        assertEquals(5_000L, durationRes.replacedSegment.trimEndMs)

        // Case 3: Shorter-than-duration (3s < 5s) clamps safely to [0s, 3s]
        val clampedRes = VideoClipOperationsMath.replaceSegment(
            segments = listOf(s1, s2),
            segmentId = "s1",
            replacement = ReplacementVideoInfo(
                sourceUri = "content://v/new_short",
                displayName = "new_short.mp4",
                mimeType = "video/mp4",
                videoMimeType = "video/avc",
                durationMs = 3_000L,
                width = 1280,
                height = 720,
                rotationDegrees = 0,
                fileSizeBytes = 4_000_000L,
                hasAudioTrack = false,
            ),
        )!!
        assertFalse(clampedRes.durationPreserved)
        assertEquals(0L, clampedRes.replacedSegment.trimStartMs)
        assertEquals(3_000L, clampedRes.replacedSegment.trimEndMs)
        assertNotNull(clampedRes.note)
    }

    @Test
    fun `validateMergeSelection checks clip count order duration and codec resolution compatibility`() {
        val a = segment("a", uri = "content://v/1", sourceDurationMs = 4_000L, width = 1920, height = 1080, mime = "video/avc")
        val b = segment("b", uri = "content://v/2", sourceDurationMs = 7_500L, width = 1920, height = 1080, mime = "video/avc")
        val cDiffRes = segment("c", uri = "content://v/3", sourceDurationMs = 3_000L, width = 1280, height = 720, mime = "video/avc")
        val dDiffCodec = segment("d", uri = "content://v/4", sourceDurationMs = 5_000L, width = 1920, height = 1080, mime = "video/x-vnd.on2.vp9")

        assertTrue(VideoClipOperationsMath.validateMergeSelection(listOf(a)) is VideoMergeValidationResult.Invalid)

        val compat = VideoClipOperationsMath.validateMergeSelection(listOf(a, b)) as VideoMergeValidationResult.Ready
        assertTrue(compat.losslessMp4Compatible)
        assertEquals(11_500L, compat.totalDurationMs)
        assertNull(compat.compatibilityNote)

        val mismatchRes = VideoClipOperationsMath.validateMergeSelection(listOf(a, cDiffRes)) as VideoMergeValidationResult.Ready
        assertFalse(mismatchRes.losslessMp4Compatible)
        assertNotNull(mismatchRes.compatibilityNote)

        val mismatchCodec = VideoClipOperationsMath.validateMergeSelection(listOf(a, dDiffCodec)) as VideoMergeValidationResult.Ready
        assertFalse(mismatchCodec.losslessMp4Compatible)
        assertNotNull(mismatchCodec.compatibilityNote)
    }

    @Test
    fun `clone lineage fields serialize cleanly and remain backward compatible with older manifests`() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val legacyJson = """
            {
              "projectId": "legacy-1",
              "studioType": "VIDEO",
              "createdInMode": "STANDARD",
              "videoTimelineState": {
                "segments": [
                  {
                    "id": "old-seg",
                    "sourceUri": "content://v/1",
                    "displayName": "old.mp4",
                    "sourceDurationMs": 5000,
                    "trimStartMs": 0,
                    "trimEndMs": 5000
                  }
                ],
                "selectedSegmentId": "old-seg",
                "playheadPositionMs": 0
              }
            }
        """.trimIndent()
        val decodedLegacy = json.decodeFromString<ProjectManifest>(legacyJson)
        val legacyTimeline = requireNotNull(decodedLegacy.videoTimelineState)
        assertNull(legacyTimeline.segments[0].sourceGroupId)
        assertNull(legacyTimeline.segments[0].instanceLabel)

        val withClone = ProjectManifest(
            projectId = "new-1",
            studioType = StudioType.VIDEO,
            createdInMode = EditingMode.STANDARD,
            videoTimelineState = VideoTimelineState(
                segments = listOf(
                    segment("orig").copy(sourceGroupId = "orig"),
                    segment("c1").copy(sourceGroupId = "orig", instanceLabel = "Clone 1"),
                ),
                selectedSegmentId = "c1",
            ),
        )
        val roundTripped = json.decodeFromString<ProjectManifest>(json.encodeToString(withClone))
        val roundTrippedTimeline = requireNotNull(roundTripped.videoTimelineState)
        assertEquals("Clone 1", roundTrippedTimeline.segments[1].instanceLabel)
        assertEquals("orig", roundTrippedTimeline.segments[1].sourceGroupId)
    }
}
