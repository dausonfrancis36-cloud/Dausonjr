package com.example

import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.PerformanceTier
import com.example.domain.video.VideoAspectRatioPreset
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoEditMath
import com.example.domain.video.VideoExportFrameRate
import com.example.domain.video.VideoExportMath
import com.example.domain.video.VideoExportOptions
import com.example.domain.video.VideoExportResolution
import com.example.domain.video.VideoFilterPreset
import com.example.domain.video.VideoTextOverlay
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoWatermarkConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExportMathTest {

    private fun segment(
        id: String = "seg-1",
        uri: String = "content://media/$id",
        name: String = "$id.mp4",
        sourceDurationMs: Long = 10_000L,
        trimStartMs: Long = 0L,
        trimEndMs: Long = sourceDurationMs,
        width: Int = 1920,
        height: Int = 1080,
        rotationDegrees: Int = 0,
        videoMimeType: String = "video/avc",
        hasAudioTrack: Boolean = true,
        edits: VideoClipEdits = VideoClipEdits(),
    ) = VideoTimelineSegment(
        id = id,
        sourceUri = uri,
        displayName = name,
        mimeType = "video/mp4",
        sourceDurationMs = sourceDurationMs,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        width = width,
        height = height,
        rotationDegrees = rotationDegrees,
        fileSizeBytes = 5_000_000L,
        hasAudioTrack = hasAudioTrack,
        videoMimeType = videoMimeType,
        edits = edits,
    )

    private fun capabilitiesFor(tier: PerformanceTier) = DeviceCapabilities(
        deviceModel = "Test Device",
        manufacturer = "Test",
        hardwareBoard = "board",
        androidVersionLabel = "14",
        apiLevel = 34,
        totalRamMb = when (tier) {
            PerformanceTier.ENTRY -> 3072L
            PerformanceTier.BALANCED -> 6144L
            PerformanceTier.HIGH -> 12288L
        },
        availableRamMb = 2048L,
        isLowRamDevice = tier == PerformanceTier.ENTRY,
        cpuCores = 8,
        supportedAbis = listOf("arm64-v8a"),
        openGlEsVersion = "3.2",
        availableStorageMb = 16384L,
        totalStorageMb = 65536L,
        codecSupportList = emptyList(),
        performanceTier = tier,
        recommendedPreviewScale = when (tier) {
            PerformanceTier.ENTRY -> 0.5f
            PerformanceTier.BALANCED -> 0.75f
            PerformanceTier.HIGH -> 1f
        },
        recommendedMaxExportWidth = when (tier) {
            PerformanceTier.ENTRY -> 1280
            PerformanceTier.BALANCED -> 1920
            PerformanceTier.HIGH -> 3840
        },
        recommendedMaxExportHeight = when (tier) {
            PerformanceTier.ENTRY -> 720
            PerformanceTier.BALANCED -> 1080
            PerformanceTier.HIGH -> 2160
        },
        recommendedMaxFps = 30,
        supports1080pHardwareEncode = tier != PerformanceTier.ENTRY,
        warnings = emptyList(),
        inspectedAtMillis = 0L,
    )

    @Test
    fun `rotation converts clockwise Compose degrees to counter-clockwise Media3 degrees without double rotation`() {
        assertEquals(0f, VideoExportMath.media3RotationDegrees(0), 0.001f)
        assertEquals(270f, VideoExportMath.media3RotationDegrees(90), 0.001f)
        assertEquals(180f, VideoExportMath.media3RotationDegrees(180), 0.001f)
        assertEquals(90f, VideoExportMath.media3RotationDegrees(270), 0.001f)
        assertEquals(270f, VideoExportMath.media3RotationDegrees(-270), 0.001f)
        assertEquals(0f, VideoExportMath.media3RotationDegrees(360), 0.001f)
    }

    @Test
    fun `crop rect zoom and pan invert Compose translation directions accurately`() {
        val full = VideoExportMath.computeCropRectForZoomAndPan(cropZoom = 1f, panX = 0.5f, panY = -0.5f)
        assertTrue(full.isFullFrame)

        // Centered 2x zoom spans [-0.5, 0.5] in both axes
        val centered = VideoExportMath.computeCropRectForZoomAndPan(cropZoom = 2f, panX = 0f, panY = 0f)
        assertFalse(centered.isFullFrame)
        assertEquals(-0.5f, centered.left, 0.001f)
        assertEquals(0.5f, centered.right, 0.001f)
        assertEquals(-0.5f, centered.bottom, 0.001f)
        assertEquals(0.5f, centered.top, 0.001f)

        // Positive Compose translationX reveals LEFT side (-X NDC)
        val pannedRight = VideoExportMath.computeCropRectForZoomAndPan(cropZoom = 2f, panX = 1f, panY = 0f)
        assertEquals(-1f, pannedRight.left, 0.001f)
        assertEquals(0f, pannedRight.right, 0.001f)

        // Positive Compose translationY reveals TOP side (+Y NDC)
        val pannedDown = VideoExportMath.computeCropRectForZoomAndPan(cropZoom = 2f, panX = 0f, panY = 1f)
        assertEquals(0f, pannedDown.bottom, 0.001f)
        assertEquals(1f, pannedDown.top, 0.001f)
    }

    @Test
    fun `target dimensions are always even pixels across aspect presets resolutions and device tiers`() {
        val landscape = segment(width = 1920, height = 1080)
        val presets = listOf(
            VideoAspectRatioPreset.ORIGINAL,
            VideoAspectRatioPreset.RATIO_16_9,
            VideoAspectRatioPreset.RATIO_9_16,
            VideoAspectRatioPreset.RATIO_1_1,
            VideoAspectRatioPreset.RATIO_4_5,
        )
        val resolutions = VideoExportResolution.entries
        val tiers = PerformanceTier.entries

        for (preset in presets) {
            for (res in resolutions) {
                for (tier in tiers) {
                    val dims = VideoExportMath.computeTargetDimensions(
                        referenceSegment = landscape,
                        aspectPreset = preset,
                        resolution = res,
                        capabilities = capabilitiesFor(tier),
                    )
                    assertEquals("Width must be even ($preset/$res/$tier)", 0, dims.width % 2)
                    assertEquals("Height must be even ($preset/$res/$tier)", 0, dims.height % 2)
                    assertTrue("Width must be >= 160", dims.width >= 160)
                    assertTrue("Height must be >= 160", dims.height >= 160)
                }
            }
        }

        // Verify 9:16 at 1080p caps down nicely for BALANCED (max 1920)
        val portrait1080 = VideoExportMath.computeTargetDimensions(
            referenceSegment = landscape,
            aspectPreset = VideoAspectRatioPreset.RATIO_9_16,
            resolution = VideoExportResolution.RES_1080P,
            capabilities = capabilitiesFor(PerformanceTier.BALANCED),
        )
        assertEquals(1080, portrait1080.width)
        assertEquals(1920, portrait1080.height)

        // ENTRY tier caps long side to 1280
        val entry1080 = VideoExportMath.computeTargetDimensions(
            referenceSegment = landscape,
            aspectPreset = VideoAspectRatioPreset.RATIO_16_9,
            resolution = VideoExportResolution.RES_1080P,
            capabilities = capabilitiesFor(PerformanceTier.ENTRY),
        )
        assertEquals(1280, entry1080.width)
        assertEquals(720, entry1080.height)

        // User 90° rotation swaps upright dimensions for ORIGINAL aspect ratio
        val rotated = segment(width = 1920, height = 1080, edits = VideoClipEdits(rotationDegrees = 90))
        val rotatedDims = VideoExportMath.computeTargetDimensions(
            referenceSegment = rotated,
            aspectPreset = VideoAspectRatioPreset.ORIGINAL,
            resolution = VideoExportResolution.RES_720P,
            capabilities = capabilitiesFor(PerformanceTier.BALANCED),
        )
        assertEquals(720, rotatedDims.width)
        assertEquals(1280, rotatedDims.height)
    }

    @Test
    fun `colorMatrixToGlUniforms converts row-major 4x5 matrix to GLSL column-major mat4 and normalized offset`() {
        val brightEdits = VideoClipEdits(brightness = 50f)
        val brightRowMajor = VideoEditMath.buildColorMatrixValues(brightEdits)
        val (mat4, offset) = VideoExportMath.colorMatrixToGlUniforms(brightRowMajor)
        assertEquals(16, mat4.size)
        assertEquals(4, offset.size)
        assertEquals(brightRowMajor[4] / 255f, offset[0], 0.0001f)
        assertEquals(brightRowMajor[9] / 255f, offset[1], 0.0001f)
        assertEquals(brightRowMajor[14] / 255f, offset[2], 0.0001f)
        assertTrue("Positive brightness must produce positive RGB offset", offset[0] > 0.1f)

        // Check column-major transposition for Noir & Warm & Cool & Fade presets
        for (preset in listOf(
            VideoFilterPreset.NOIR,
            VideoFilterPreset.WARM,
            VideoFilterPreset.COOL,
            VideoFilterPreset.FADE,
            VideoFilterPreset.VINTAGE,
        )) {
            val edits = VideoClipEdits(filterPreset = preset, contrast = 25f)
            val m = VideoEditMath.buildColorMatrixValues(edits)
            val (glMat, glOffset) = VideoExportMath.colorMatrixToGlUniforms(m)
            // col0 row1 in GLSL is glMat[1], which corresponds to row1 col0 (m[5])
            assertEquals("Preset $preset m[5]", m[5], glMat[1], 0.0001f)
            // col1 row0 in GLSL is glMat[4], which corresponds to row0 col1 (m[1])
            assertEquals("Preset $preset m[1]", m[1], glMat[4], 0.0001f)
            assertEquals("Preset $preset offset R", m[4] / 255f, glOffset[0], 0.0001f)
            assertEquals("Preset $preset offset A", m[19] / 255f, glOffset[3], 0.0001f)
        }
    }

    @Test
    fun `speed scaling adjusts clip and total timeline durations accurately`() {
        assertEquals(20_000L, VideoExportMath.computeClipOutputDurationMs(10_000L, 0.5f))
        assertEquals(5_000L, VideoExportMath.computeClipOutputDurationMs(10_000L, 2.0f))
        assertEquals(10_000L, VideoExportMath.computeClipOutputDurationMs(10_000L, 1.0f))
        assertEquals(0L, VideoExportMath.computeClipOutputDurationMs(0L, 1.5f))

        val s1 = segment(id = "a", sourceDurationMs = 8_000L, edits = VideoClipEdits(speed = 2.0f)) // 4000ms
        val s2 = segment(id = "b", sourceDurationMs = 3_000L, edits = VideoClipEdits(speed = 0.5f)) // 6000ms
        assertEquals(10_000L, VideoExportMath.computeTotalOutputDurationMs(listOf(s1, s2)))
    }

    @Test
    fun `audioGainForOutputSample handles mute volume and speed-scaled fades`() {
        val muted = VideoClipEdits(isMuted = true, volume = 0.8f)
        assertEquals(0f, VideoExportMath.audioGainForOutputSample(muted, 10_000L, 5_000L, 5_000L), 0.001f)

        // 10s source clip played at 2x speed -> 5s output clip. 2s fade-in in source space => 1s in output space.
        val faded = VideoClipEdits(volume = 0.8f, fadeInMs = 2_000L, fadeOutMs = 2_000L)
        assertEquals(0f, VideoExportMath.audioGainForOutputSample(faded, 10_000L, 0L, 5_000L), 0.01f)
        assertEquals(0.4f, VideoExportMath.audioGainForOutputSample(faded, 10_000L, 500L, 5_000L), 0.02f)
        assertEquals(0.8f, VideoExportMath.audioGainForOutputSample(faded, 10_000L, 2_500L, 5_000L), 0.01f)
        assertEquals(0.4f, VideoExportMath.audioGainForOutputSample(faded, 10_000L, 4_500L, 5_000L), 0.02f)
        assertEquals(0f, VideoExportMath.audioGainForOutputSample(faded, 10_000L, 5_000L, 5_000L), 0.01f)
    }

    @Test
    fun `buildExportPlan detects lossless vs reencode order unsupported codecs and zero duration`() {
        val clean = segment(id = "c1", sourceDurationMs = 5_000L, trimStartMs = 1_000L, trimEndMs = 4_000L)
        val losslessPlan = VideoExportMath.buildExportPlan(listOf(clean), VideoExportOptions())
        assertTrue(losslessPlan.isExportable)
        assertFalse(losslessPlan.requiresReencoding)
        assertTrue(losslessPlan.includedOperations.contains("Trim"))

        // Disabling fast lossless forces re-encoding
        val forcedPlan = VideoExportMath.buildExportPlan(
            listOf(clean),
            VideoExportOptions(useFastLosslessWhenUnedited = false),
        )
        assertTrue(forcedPlan.requiresReencoding)

        // Mixed resolutions trigger re-encoding and preserve merge order
        val s1 = segment(id = "first", width = 1920, height = 1080)
        val s2 = segment(id = "second", width = 1280, height = 720, videoMimeType = "video/x-vnd.on2.vp9")
        val mergePlan = VideoExportMath.buildExportPlan(listOf(s1, s2))
        assertTrue(mergePlan.isExportable)
        assertTrue(mergePlan.requiresReencoding)
        assertEquals(listOf("first", "second"), mergePlan.segments.map { it.id })
        assertTrue(mergePlan.includedOperations.any { it.contains("Clip Merge Order (2 clips)") })

        // Rich edited clip lists every included operation accurately
        val edited = segment(
            edits = VideoClipEdits(
                rotationDegrees = 90,
                flipHorizontal = true,
                cropZoom = 1.4f,
                aspectRatio = VideoAspectRatioPreset.RATIO_4_5,
                filterPreset = VideoFilterPreset.WARM,
                brightness = 15f,
                speed = 1.25f,
                volume = 0.7f,
                fadeInMs = 500L,
                textOverlays = listOf(VideoTextOverlay(text = "Title")),
                watermark = VideoWatermarkConfig(enabled = true, text = "Dauson"),
            ),
        )
        val richPlan = VideoExportMath.buildExportPlan(
            listOf(edited),
            VideoExportOptions(resolution = VideoExportResolution.RES_720P, frameRate = VideoExportFrameRate.FPS_30),
        )
        assertTrue(richPlan.isExportable)
        assertTrue(richPlan.requiresReencoding)
        assertTrue(richPlan.includedOperations.contains("Rotation"))
        assertTrue(richPlan.includedOperations.contains("Flip"))
        assertTrue(richPlan.includedOperations.contains("Crop / Zoom / Pan"))
        assertTrue(richPlan.includedOperations.contains("Color Filter"))
        assertTrue(richPlan.includedOperations.contains("Speed Adjustment"))
        assertTrue(richPlan.includedOperations.contains("Audio Volume"))
        assertTrue(richPlan.includedOperations.contains("Audio Fade In/Out"))
        assertTrue(richPlan.includedOperations.contains("Text Overlays"))
        assertTrue(richPlan.includedOperations.contains("Watermark"))
        assertTrue(richPlan.includedOperations.any { it.startsWith("Resize") })
        assertTrue(richPlan.includedOperations.any { it.startsWith("Frame Rate") })

        // Unsupported codec and zero duration are honestly blocked
        val badCodec = segment(videoMimeType = "video/x-unknown-codec")
        val badPlan = VideoExportMath.buildExportPlan(listOf(badCodec))
        assertFalse(badPlan.isExportable)
        assertTrue(badPlan.unsupportedOperations.any { it.contains("not supported") })

        val zeroDur = segment(sourceDurationMs = 0L, trimEndMs = 0L)
        val zeroPlan = VideoExportMath.buildExportPlan(listOf(zeroDur))
        assertFalse(zeroPlan.isExportable)
        assertTrue(zeroPlan.unsupportedOperations.any { it.contains("zero duration") })
    }

    @Test
    fun `VideoExportOptions serializes cleanly with defaults`() {
        val opts = VideoExportOptions(
            resolution = VideoExportResolution.RES_1080P,
            frameRate = VideoExportFrameRate.FPS_60,
            useFastLosslessWhenUnedited = false,
        )
        val encoded = Json.encodeToString(opts)
        val decoded = Json.decodeFromString<VideoExportOptions>(encoded)
        assertEquals(opts, decoded)
    }
}
