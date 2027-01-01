package com.example

import com.example.domain.model.EditingMode
import com.example.domain.model.ProjectManifest
import com.example.domain.model.StudioType
import com.example.domain.video.VideoAspectRatioPreset
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoEditMath
import com.example.domain.video.VideoFilterPreset
import com.example.domain.video.VideoTextOverlay
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTimelineState
import com.example.domain.video.VideoWatermarkConfig
import com.example.domain.video.VideoWatermarkCorner
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEditMathTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `buildColorMatrixValues returns identity for default edits and applies noir and brightness accurately`() {
        val identity = VideoEditMath.buildColorMatrixValues(VideoClipEdits())
        assertEquals(20, identity.size)
        assertEquals(1f, identity[0], 0.001f)
        assertEquals(1f, identity[6], 0.001f)
        assertEquals(1f, identity[12], 0.001f)
        assertEquals(0f, identity[4], 0.001f)

        val brightened = VideoEditMath.buildColorMatrixValues(VideoClipEdits(brightness = 40f))
        assertEquals(40f, brightened[4], 0.01f)
        assertEquals(40f, brightened[9], 0.01f)
        assertEquals(40f, brightened[14], 0.01f)

        val noir = VideoEditMath.buildColorMatrixValues(VideoClipEdits(filterPreset = VideoFilterPreset.NOIR))
        // Monochrome rows share identical RGB coefficients
        assertEquals(noir[0], noir[5], 0.001f)
        assertEquals(noir[1], noir[6], 0.001f)
        assertEquals(noir[2], noir[12], 0.001f)
        assertTrue(noir.all { it.isFinite() })
    }

    @Test
    fun `effectiveAudioVolume respects mute clip volume fade in and fade out ramps`() {
        val edits = VideoClipEdits(
            volume = 0.8f,
            fadeInMs = 1_000L,
            fadeOutMs = 2_000L,
        )
        assertEquals(0f, VideoEditMath.effectiveAudioVolume(edits, 0L, 10_000L), 0.001f)
        assertEquals(0.4f, VideoEditMath.effectiveAudioVolume(edits, 500L, 10_000L), 0.001f)
        assertEquals(0.8f, VideoEditMath.effectiveAudioVolume(edits, 5_000L, 10_000L), 0.001f)
        assertEquals(0.4f, VideoEditMath.effectiveAudioVolume(edits, 9_000L, 10_000L), 0.001f)
        assertEquals(0f, VideoEditMath.effectiveAudioVolume(edits, 10_000L, 10_000L), 0.001f)

        val muted = edits.copy(isMuted = true)
        assertEquals(0f, VideoEditMath.effectiveAudioVolume(muted, 5_000L, 10_000L), 0.001f)
    }

    @Test
    fun `effectiveRotationDegrees normalizes angles cleanly for lossless export parity`() {
        assertEquals(90, VideoEditMath.effectiveRotationDegrees(0, 90))
        assertEquals(0, VideoEditMath.effectiveRotationDegrees(270, 90))
        assertEquals(180, VideoEditMath.effectiveRotationDegrees(90, 90))
        assertEquals(270, VideoEditMath.effectiveRotationDegrees(0, -90))
    }

    @Test
    fun `previewOnlyEditLabels stays empty for rotation only and flags non-lossless edits honestly`() {
        val rotationOnly = VideoClipEdits(rotationDegrees = 90)
        assertFalse(rotationOnly.hasPreviewOnlyEdits)
        assertTrue(VideoEditMath.previewOnlyEditLabels(rotationOnly).isEmpty())

        val richEdits = VideoClipEdits(
            aspectRatio = VideoAspectRatioPreset.RATIO_9_16,
            filterPreset = VideoFilterPreset.VIVID,
            speed = 1.5f,
            volume = 0.5f,
            textOverlays = listOf(VideoTextOverlay(text = "Hello")),
        )
        assertTrue(richEdits.hasPreviewOnlyEdits)
        val labels = VideoEditMath.previewOnlyEditLabels(richEdits)
        assertEquals(5, labels.size)
        assertTrue(labels.any { it.contains("Crop") })
        assertTrue(labels.any { it.contains("Filters") })
        assertTrue(labels.any { it.contains("1.5×") })
        assertTrue(labels.any { it.contains("Volume") })
        assertTrue(labels.any { it.contains("Text") })
    }

    @Test
    fun `VideoClipEdits serializes cleanly and stays backward compatible with legacy manifests`() {
        val legacyJson = """
            {
              "projectId": "legacy-v",
              "studioType": "VIDEO",
              "createdInMode": "STANDARD",
              "videoTimelineState": {
                "segments": [
                  {
                    "id": "s1",
                    "sourceUri": "content://v/legacy",
                    "displayName": "legacy.mp4",
                    "sourceDurationMs": 8000,
                    "trimStartMs": 0,
                    "trimEndMs": 8000
                  }
                ],
                "selectedSegmentId": "s1",
                "playheadPositionMs": 0
              }
            }
        """.trimIndent()
        val decoded = json.decodeFromString<ProjectManifest>(legacyJson)
        val legacyTimeline = requireNotNull(decoded.videoTimelineState)
        assertFalse(legacyTimeline.segments[0].edits.hasAnyEdits)
        assertEquals(1f, legacyTimeline.segments[0].edits.speed, 0.001f)

        val edited = ProjectManifest(
            projectId = "edited-v",
            studioType = StudioType.VIDEO,
            createdInMode = EditingMode.PROFESSIONAL,
            videoTimelineState = VideoTimelineState(
                segments = listOf(
                    VideoTimelineSegment(
                        id = "s2",
                        sourceUri = "content://v/2",
                        displayName = "clip.mp4",
                        sourceDurationMs = 10_000L,
                        edits = VideoClipEdits(
                            aspectRatio = VideoAspectRatioPreset.RATIO_1_1,
                            rotationDegrees = 180,
                            flipHorizontal = true,
                            filterPreset = VideoFilterPreset.WARM,
                            brightness = 15f,
                            speed = 1.25f,
                            watermark = VideoWatermarkConfig(
                                enabled = true,
                                text = "Dauson",
                                corner = VideoWatermarkCorner.TOP_END,
                            ),
                        ),
                    ),
                ),
                selectedSegmentId = "s2",
            ),
        )
        val roundTripped = json.decodeFromString<ProjectManifest>(json.encodeToString(edited))
        val seg = requireNotNull(roundTripped.videoTimelineState).segments[0]
        assertEquals(VideoAspectRatioPreset.RATIO_1_1, seg.edits.aspectRatio)
        assertEquals(180, seg.edits.rotationDegrees)
        assertTrue(seg.edits.flipHorizontal)
        assertEquals(VideoFilterPreset.WARM, seg.edits.filterPreset)
        assertEquals(1.25f, seg.edits.speed, 0.001f)
        assertTrue(seg.edits.watermark.enabled)
        assertEquals("Dauson", seg.edits.watermark.text)
    }
}
