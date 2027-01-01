package com.example.domain.video

import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.PerformanceTier
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Practical export resolution presets shared across Standard, Professional, and Advanced modes.
 * Dimensions are computed with even-pixel alignment for broad H.264/HEVC encoder compatibility.
 */
@Serializable
enum class VideoExportResolution(
    val label: String,
    val shortSideTargetPx: Int?, // null = match first clip source resolution (clamped to encoder-safe bounds)
) {
    SOURCE("Source", null),
    RES_1080P("1080p", 1080),
    RES_720P("720p", 720),
    RES_480P("480p", 480);

    companion object {
        fun recommendedFor(tier: PerformanceTier): VideoExportResolution = when (tier) {
            PerformanceTier.ENTRY -> RES_720P
            PerformanceTier.BALANCED -> RES_1080P
            PerformanceTier.HIGH -> SOURCE
        }
    }
}

@Serializable
enum class VideoExportFrameRate(
    val label: String,
    val fps: Int?, // null = preserve input frame rate
) {
    SOURCE("Auto", null),
    FPS_24("24 fps", 24),
    FPS_30("30 fps", 30),
    FPS_60("60 fps", 60),
}

@Serializable
data class VideoExportOptions(
    val resolution: VideoExportResolution = VideoExportResolution.SOURCE,
    val frameRate: VideoExportFrameRate = VideoExportFrameRate.SOURCE,
    val useFastLosslessWhenUnedited: Boolean = true,
)

data class NormalizedCropRect(
    val left: Float,
    val right: Float,
    val bottom: Float,
    val top: Float,
) {
    val isFullFrame: Boolean
        get() = left <= -0.999f && right >= 0.999f && bottom <= -0.999f && top >= 0.999f
}

data class VideoTargetDimensions(
    val width: Int,
    val height: Int,
) {
    val label: String get() = "${width}×${height}"
}

/**
 * Explicit, honest export plan derived directly from timeline segments and user edits.
 * Prevents silently ignoring any edit during export and allows UI + tests to verify parity.
 */
data class VideoExportPlan(
    val segments: List<VideoTimelineSegment>,
    val options: VideoExportOptions,
    val requiresReencoding: Boolean,
    val targetDimensions: VideoTargetDimensions,
    val outputAspectRatio: VideoAspectRatioPreset,
    val estimatedOutputDurationMs: Long,
    val includedOperations: List<String>,
    val unsupportedOperations: List<String>,
    val warnings: List<String>,
    val isExportable: Boolean,
) {
    val engineLabel: String
        get() = if (requiresReencoding) {
            "Media3 Render & Re-encode (H.264/AAC MP4)"
        } else {
            "Fast Lossless Stream Copy (MP4)"
        }
}

/**
 * Pure Kotlin math ensuring Live Preview and Media3 Transformer Export compute identical
 * geometry, rotation signs, color matrices, speed durations, and audio gain envelopes.
 */
object VideoExportMath {

    private const val MIN_EVEN_DIM = 160
    private const val MAX_DIM_HIGH = 3840
    private const val MAX_DIM_BALANCED = 1920
    private const val MAX_DIM_ENTRY = 1280

    val SUPPORTED_EXPORT_INPUT_VIDEO_MIMES = setOf(
        "video/avc",
        "video/hevc",
        "video/mp4v-es",
        "video/3gpp",
        "video/x-vnd.on2.vp8",
        "video/x-vnd.on2.vp9",
        "video/av01",
    )

    /**
     * Compose `graphicsLayer { rotationZ = +cwDegrees }` rotates clockwise, whereas
     * Media3 `ScaleAndRotateTransformation.setRotationDegrees` rotates counter-clockwise.
     *
     * IMPORTANT: Pass ONLY the user's [editRotationDegrees] (never source + user rotation),
     * because Media3 Transformer automatically applies the source MP4 orientation metadata once.
     */
    fun media3RotationDegrees(editRotationDegrees: Int): Float {
        val cw = VideoClipEdits.normalizedRotation(editRotationDegrees)
        return when (cw) {
            0 -> 0f
            90 -> 270f
            180 -> 180f
            270 -> 90f
            else -> ((360 - cw) % 360).toFloat()
        }
    }

    /**
     * Computes Media3 NDC crop coordinates `[-1, 1]` matching Compose preview's
     * `scaleX/Y = zoom`, `translationX = panX * width * (zoom - 1) * 0.5`,
     * and `translationY = panY * height * (zoom - 1) * 0.5` inside `clipToBounds()`.
     */
    fun computeCropRectForZoomAndPan(
        cropZoom: Float,
        panX: Float,
        panY: Float,
    ): NormalizedCropRect {
        val zoom = cropZoom.coerceIn(1f, 2.5f)
        if (zoom <= 1.001f) {
            return NormalizedCropRect(left = -1f, right = 1f, bottom = -1f, top = 1f)
        }
        val halfSpan = (1f / zoom).coerceIn(0.1f, 1f)
        val maxCenterShift = (1f - halfSpan).coerceAtLeast(0f)

        // Positive Compose translationX shifts content right, revealing the LEFT portion of the frame (-X NDC).
        val centerX = (-panX.coerceIn(-1f, 1f)) * maxCenterShift
        // Positive Compose translationY shifts content down, revealing the TOP portion of the frame (+Y NDC).
        val centerY = panY.coerceIn(-1f, 1f) * maxCenterShift

        val left = (centerX - halfSpan).coerceIn(-1f, 1f)
        val right = (centerX + halfSpan).coerceIn(left + 0.05f, 1f)
        val bottom = (centerY - halfSpan).coerceIn(-1f, 1f)
        val top = (centerY + halfSpan).coerceIn(bottom + 0.05f, 1f)
        return NormalizedCropRect(left = left, right = right, bottom = bottom, top = top)
    }

    /**
     * Computes the post-rotation upright display dimensions of a single clip.
     * Note: [VideoTimelineSegment.width] and [height] already store source-oriented upright dimensions
     * as returned by `VideoTrimEngine.inspectVideo`.
     */
    fun uprightDimensionsForSegment(segment: VideoTimelineSegment): VideoTargetDimensions {
        val baseW = if (segment.width > 0) segment.width else 1280
        val baseH = if (segment.height > 0) segment.height else 720
        val userRot = VideoClipEdits.normalizedRotation(segment.edits.rotationDegrees)
        val swap = userRot == 90 || userRot == 270
        return if (swap) {
            VideoTargetDimensions(width = baseH, height = baseW)
        } else {
            VideoTargetDimensions(width = baseW, height = baseH)
        }
    }

    /**
     * Computes even-pixel output dimensions matching the active aspect ratio preset,
     * selected resolution quality, and device encoder headroom.
     */
    fun computeTargetDimensions(
        referenceSegment: VideoTimelineSegment,
        aspectPreset: VideoAspectRatioPreset,
        resolution: VideoExportResolution,
        capabilities: DeviceCapabilities? = null,
    ): VideoTargetDimensions {
        val upright = uprightDimensionsForSegment(referenceSegment)
        val srcAspect = (upright.width.toFloat() / upright.height.toFloat()).coerceIn(0.35f, 2.85f)
        val targetAspect = (aspectPreset.ratio ?: srcAspect).coerceIn(0.35f, 2.85f)

        val maxDimAllowed = when (capabilities?.performanceTier ?: PerformanceTier.BALANCED) {
            PerformanceTier.ENTRY -> MAX_DIM_ENTRY
            PerformanceTier.BALANCED -> MAX_DIM_BALANCED
            PerformanceTier.HIGH -> MAX_DIM_HIGH
        }

        val sourceShortSide = minOf(upright.width, upright.height).coerceAtLeast(MIN_EVEN_DIM)
        val desiredShortSide = (resolution.shortSideTargetPx ?: sourceShortSide)
            .coerceAtLeast(MIN_EVEN_DIM)

        var outW: Float
        var outH: Float
        if (targetAspect >= 1f) {
            outH = desiredShortSide.toFloat()
            outW = outH * targetAspect
        } else {
            outW = desiredShortSide.toFloat()
            outH = outW / targetAspect
        }

        // Clamp down safely if exceeding tier encoder ceiling (e.g., 4K on Entry/Balanced devices)
        val longSide = max(outW, outH)
        if (longSide > maxDimAllowed.toFloat()) {
            val scale = maxDimAllowed.toFloat() / longSide
            outW *= scale
            outH *= scale
        }

        return VideoTargetDimensions(
            width = makeEvenDimension(outW.roundToInt(), maxDimAllowed),
            height = makeEvenDimension(outH.roundToInt(), maxDimAllowed),
        )
    }

    fun makeEvenDimension(value: Int, maxDim: Int = MAX_DIM_HIGH): Int {
        val clamped = value.coerceIn(MIN_EVEN_DIM, maxDim)
        return (clamped / 2) * 2
    }

    fun computeClipOutputDurationMs(clipDurationMs: Long, speed: Float): Long {
        if (clipDurationMs <= 0L) return 0L
        val safeSpeed = speed.coerceIn(0.25f, 2.5f)
        return (clipDurationMs.toDouble() / safeSpeed.toDouble()).roundToInt().toLong().coerceAtLeast(1L)
    }

    fun computeTotalOutputDurationMs(segments: List<VideoTimelineSegment>): Long =
        segments.sumOf { computeClipOutputDurationMs(it.durationMs, it.edits.speed) }

    /**
     * Converts Android's 4×5 row-major RGBA color matrix (20 floats, offsets in 0..255)
     * into a GLSL-ready column-major 4×4 matrix (16 floats) plus normalized offset vec4 (0..1).
     */
    fun colorMatrixToGlUniforms(matrix4x5: FloatArray): Pair<FloatArray, FloatArray> {
        require(matrix4x5.size >= 20) { "ColorMatrix must contain 20 floats" }
        // GLSL mat4 is column-major: col0=(m0,m5,m10,m15), col1=(m1,m6,m11,m16), ...
        val mat4 = floatArrayOf(
            matrix4x5[0], matrix4x5[5], matrix4x5[10], matrix4x5[15],
            matrix4x5[1], matrix4x5[6], matrix4x5[11], matrix4x5[16],
            matrix4x5[2], matrix4x5[7], matrix4x5[12], matrix4x5[17],
            matrix4x5[3], matrix4x5[8], matrix4x5[13], matrix4x5[18],
        )
        val offset = floatArrayOf(
            matrix4x5[4] / 255f,
            matrix4x5[9] / 255f,
            matrix4x5[14] / 255f,
            matrix4x5[19] / 255f,
        )
        return mat4 to offset
    }

    /**
     * Computes exact audio gain for a PCM sample written at [outputOffsetMs] of the speed-adjusted
     * clip duration [outputDurationMs], keeping fade-in/fade-out parity with live preview.
     */
    fun audioGainForOutputSample(
        edits: VideoClipEdits,
        sourceClipDurationMs: Long,
        outputOffsetMs: Long,
        outputDurationMs: Long,
    ): Float {
        if (edits.isMuted) return 0f
        if (outputDurationMs <= 0L || sourceClipDurationMs <= 0L) {
            return edits.volume.coerceIn(0f, 1f)
        }
        val fraction = (outputOffsetMs.toFloat() / outputDurationMs.toFloat()).coerceIn(0f, 1f)
        val sourceEquivalentOffsetMs = (fraction * sourceClipDurationMs.toFloat()).toLong()
        return VideoEditMath.effectiveAudioVolume(
            edits = edits,
            offsetWithinClipMs = sourceEquivalentOffsetMs,
            clipDurationMs = sourceClipDurationMs,
        )
    }

    /**
     * Returns whether a single or multi-clip export requires Media3 rendering & re-encoding
     * to faithfully preserve all visual, audio, speed, overlay, resize, or multi-clip differences.
     */
    fun requiresReencoding(
        segments: List<VideoTimelineSegment>,
        options: VideoExportOptions,
    ): Boolean {
        if (segments.isEmpty()) return false
        if (!options.useFastLosslessWhenUnedited) return true
        if (options.resolution != VideoExportResolution.SOURCE) return true
        if (options.frameRate != VideoExportFrameRate.SOURCE) return true

        if (segments.any { it.edits.hasPreviewOnlyEdits }) return true

        if (segments.size > 1) {
            val first = segments.first()
            val firstMime = first.videoMimeType.lowercase()
            val compatLossless = segments.all { seg ->
                val mime = seg.videoMimeType.lowercase()
                mime in LOSSLESS_MP4_MIMES &&
                    mime == firstMime &&
                    seg.width == first.width &&
                    seg.height == first.height &&
                    seg.effectiveRotationDegrees == first.effectiveRotationDegrees &&
                    seg.hasAudioTrack == first.hasAudioTrack
            }
            if (!compatLossless) return true
        } else {
            val mime = segments.first().videoMimeType.lowercase()
            if (mime.isNotBlank() && mime !in LOSSLESS_MP4_MIMES) return true
        }

        return false
    }

    /**
     * Computes an honest, comprehensive export plan for a list of ordered timeline segments.
     */
    fun buildExportPlan(
        segments: List<VideoTimelineSegment>,
        options: VideoExportOptions = VideoExportOptions(),
        capabilities: DeviceCapabilities? = null,
    ): VideoExportPlan {
        if (segments.isEmpty()) {
            return VideoExportPlan(
                segments = emptyList(),
                options = options,
                requiresReencoding = false,
                targetDimensions = VideoTargetDimensions(1280, 720),
                outputAspectRatio = VideoAspectRatioPreset.ORIGINAL,
                estimatedOutputDurationMs = 0L,
                includedOperations = emptyList(),
                unsupportedOperations = emptyList(),
                warnings = listOf("No video clips available to export."),
                isExportable = false,
            )
        }

        val first = segments.first()
        val chosenAspect = first.edits.aspectRatio
        val targetDims = computeTargetDimensions(
            referenceSegment = first,
            aspectPreset = chosenAspect,
            resolution = options.resolution,
            capabilities = capabilities,
        )

        val reencode = requiresReencoding(segments, options)
        val unsupported = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        segments.forEachIndexed { idx, seg ->
            if (seg.sourceDurationMs <= 0L || seg.durationMs <= 0L) {
                unsupported.add("Clip ${idx + 1} ('${seg.displayName}') has zero duration.")
            }
            val mime = seg.videoMimeType.lowercase()
            if (mime.isNotBlank() && mime !in SUPPORTED_EXPORT_INPUT_VIDEO_MIMES) {
                unsupported.add("Clip ${idx + 1} codec '$mime' is not supported for MP4 export.")
            }
        }

        val included = buildList {
            if (segments.any { it.isTrimmed }) add("Trim")
            if (segments.size > 1) add("Clip Merge Order (${segments.size} clips)")
            if (segments.any { VideoClipEdits.normalizedRotation(it.edits.rotationDegrees) != 0 }) add("Rotation")
            if (segments.any { it.edits.flipHorizontal || it.edits.flipVertical }) add("Flip")
            if (segments.any { it.edits.cropZoom > 1.001f || abs(it.edits.panX) > 0.001f || abs(it.edits.panY) > 0.001f }) {
                add("Crop / Zoom / Pan")
            }
            if (segments.any { it.edits.aspectRatio != VideoAspectRatioPreset.ORIGINAL }) {
                add("Aspect Ratio (${chosenAspect.label})")
            }
            if (options.resolution != VideoExportResolution.SOURCE) add("Resize (${targetDims.label})")
            if (options.frameRate != VideoExportFrameRate.SOURCE) add("Frame Rate (${options.frameRate.label})")
            if (segments.any { it.edits.filterPreset != VideoFilterPreset.ORIGINAL }) add("Color Filter")
            if (segments.any {
                    abs(it.edits.brightness) > 0.01f ||
                        abs(it.edits.contrast) > 0.01f ||
                        abs(it.edits.saturation) > 0.01f ||
                        abs(it.edits.temperature) > 0.01f
                }
            ) {
                add("Brightness / Contrast / Saturation / Temp")
            }
            if (segments.any { it.edits.hasSpeedEdits }) add("Speed Adjustment")
            if (segments.any { it.edits.isMuted }) add("Mute")
            if (segments.any { !it.edits.isMuted && it.edits.volume < 0.99f }) add("Audio Volume")
            if (segments.any { !it.edits.isMuted && (it.edits.fadeInMs > 0L || it.edits.fadeOutMs > 0L) }) {
                add("Audio Fade In/Out")
            }
            if (segments.any { it.edits.textOverlays.isNotEmpty() }) add("Text Overlays")
            if (segments.any { it.edits.watermark.enabled && it.edits.watermark.text.isNotBlank() }) {
                add("Watermark")
            }
        }

        if (segments.size > 1 && segments.any { it.edits.aspectRatio != chosenAspect }) {
            warnings.add(
                "Output framing uses Clip 1's aspect ratio (${chosenAspect.label}); clips with different ratios are scaled to fit cleanly without stretching."
            )
        }
        val estimatedDur = computeTotalOutputDurationMs(segments)
        if (reencode && options.resolution == VideoExportResolution.SOURCE &&
            max(targetDims.width, targetDims.height) >= 3840 &&
            (capabilities?.performanceTier ?: PerformanceTier.BALANCED) != PerformanceTier.HIGH
        ) {
            warnings.add("Source resolution was safely capped to ${targetDims.label} for device encoder stability.")
        }

        return VideoExportPlan(
            segments = segments,
            options = options,
            requiresReencoding = reencode,
            targetDimensions = targetDims,
            outputAspectRatio = chosenAspect,
            estimatedOutputDurationMs = estimatedDur,
            includedOperations = included,
            unsupportedOperations = unsupported,
            warnings = warnings,
            isExportable = unsupported.isEmpty(),
        )
    }

    private val LOSSLESS_MP4_MIMES = setOf(
        "video/avc",
        "video/hevc",
        "video/mp4v-es",
        "video/3gpp",
    )
}
