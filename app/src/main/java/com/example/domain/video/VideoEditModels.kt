package com.example.domain.video

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Categories shown in the Video Studio bottom editing tools panel.
 * Only categories backed by real, functional controls are exposed.
 */
enum class VideoToolCategory(val label: String) {
    EDIT("Edit"),
    TRANSFORM("Transform"),
    COLOR("Color"),
    SPEED("Speed"),
    AUDIO("Audio"),
    TEXT("Text"),
    EXPORT("Export"),
}

@Serializable
enum class VideoAspectRatioPreset(
    val label: String,
    val ratio: Float?, // null means match source video aspect ratio
) {
    ORIGINAL("Original", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_1("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
}

@Serializable
enum class VideoFilterPreset(val label: String) {
    ORIGINAL("Original"),
    VIVID("Vivid"),
    WARM("Warm"),
    COOL("Cool"),
    NOIR("Noir"),
    VINTAGE("Vintage"),
    FADE("Fade"),
}

@Serializable
enum class VideoWatermarkCorner(val label: String) {
    TOP_START("Top Left"),
    TOP_END("Top Right"),
    BOTTOM_START("Bottom Left"),
    BOTTOM_END("Bottom Right"),
}

@Serializable
data class VideoTextOverlay(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val colorArgb: Long = 0xFFFFFFFFL,
    val sizeSp: Float = 20f,
    val offsetXFraction: Float = 0.5f, // 0f..1f across preview width
    val offsetYFraction: Float = 0.8f, // 0f..1f across preview height
    val hasBackground: Boolean = true,
    val opacity: Float = 1f,
)

@Serializable
data class VideoWatermarkConfig(
    val enabled: Boolean = false,
    val text: String = "Dauson Studio",
    val corner: VideoWatermarkCorner = VideoWatermarkCorner.BOTTOM_END,
    val opacity: Float = 0.72f,
    val sizeSp: Float = 12f,
)

/**
 * Serializable, non-destructive per-clip live preview and export edits.
 * All defaults represent an unmodified clip so legacy ProjectManifest JSONs load cleanly.
 */
@Serializable
data class VideoClipEdits(
    // Transform
    val aspectRatio: VideoAspectRatioPreset = VideoAspectRatioPreset.ORIGINAL,
    val rotationDegrees: Int = 0, // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropZoom: Float = 1f, // 1.0..2.5
    val panX: Float = 0f, // -1.0..1.0 normalized
    val panY: Float = 0f, // -1.0..1.0 normalized
    // Color & Filter
    val filterPreset: VideoFilterPreset = VideoFilterPreset.ORIGINAL,
    val brightness: Float = 0f, // -100..100
    val contrast: Float = 0f, // -100..100
    val saturation: Float = 0f, // -100..100
    val temperature: Float = 0f, // -100..100 (cool..warm)
    // Speed
    val speed: Float = 1f, // 0.25..2.5
    // Audio
    val volume: Float = 1f, // 0.0..1.0
    val isMuted: Boolean = false,
    val fadeInMs: Long = 0L, // 0..3000
    val fadeOutMs: Long = 0L, // 0..3000
    // Text & Watermark overlays
    val textOverlays: List<VideoTextOverlay> = emptyList(),
    val watermark: VideoWatermarkConfig = VideoWatermarkConfig(),
) {
    val hasTransformEdits: Boolean
        get() = aspectRatio != VideoAspectRatioPreset.ORIGINAL ||
            normalizedRotation(rotationDegrees) != 0 ||
            flipHorizontal ||
            flipVertical ||
            cropZoom > 1.001f ||
            kotlin.math.abs(panX) > 0.001f ||
            kotlin.math.abs(panY) > 0.001f

    val hasColorEdits: Boolean
        get() = filterPreset != VideoFilterPreset.ORIGINAL ||
            kotlin.math.abs(brightness) > 0.01f ||
            kotlin.math.abs(contrast) > 0.01f ||
            kotlin.math.abs(saturation) > 0.01f ||
            kotlin.math.abs(temperature) > 0.01f

    val hasSpeedEdits: Boolean
        get() = kotlin.math.abs(speed - 1f) > 0.01f

    val hasAudioEdits: Boolean
        get() = isMuted || volume < 0.99f || fadeInMs > 0L || fadeOutMs > 0L

    val hasOverlayEdits: Boolean
        get() = textOverlays.isNotEmpty() || (watermark.enabled && watermark.text.isNotBlank())

    /**
     * Edits that cannot be baked into a lossless stream-copy MP4 without re-encoding.
     * Note: 90°/180°/270° rotation IS preserved via MediaMuxer orientation metadata.
     */
    val hasPreviewOnlyEdits: Boolean
        get() = aspectRatio != VideoAspectRatioPreset.ORIGINAL ||
            flipHorizontal ||
            flipVertical ||
            cropZoom > 1.001f ||
            kotlin.math.abs(panX) > 0.001f ||
            kotlin.math.abs(panY) > 0.001f ||
            hasColorEdits ||
            hasSpeedEdits ||
            hasAudioEdits ||
            hasOverlayEdits

    val hasAnyEdits: Boolean
        get() = hasTransformEdits || hasColorEdits || hasSpeedEdits || hasAudioEdits || hasOverlayEdits

    companion object {
        fun normalizedRotation(degrees: Int): Int {
            val mod = degrees % 360
            val positive = if (mod < 0) mod + 360 else mod
            return ((positive + 45) / 90 * 90) % 360
        }
    }
}

/**
 * Pure Kotlin math helpers for Video Studio live preview color matrices,
 * transforms, speed scaling, audio fade envelopes, and export parity reporting.
 */
object VideoEditMath {

    fun effectiveRotationDegrees(sourceRotationDegrees: Int, editRotationDegrees: Int): Int =
        VideoClipEdits.normalizedRotation(sourceRotationDegrees + editRotationDegrees)

    fun resetTransform(edits: VideoClipEdits): VideoClipEdits = edits.copy(
        aspectRatio = VideoAspectRatioPreset.ORIGINAL,
        rotationDegrees = 0,
        flipHorizontal = false,
        flipVertical = false,
        cropZoom = 1f,
        panX = 0f,
        panY = 0f,
    )

    fun resetColor(edits: VideoClipEdits): VideoClipEdits = edits.copy(
        filterPreset = VideoFilterPreset.ORIGINAL,
        brightness = 0f,
        contrast = 0f,
        saturation = 0f,
        temperature = 0f,
    )

    fun resetAudio(edits: VideoClipEdits): VideoClipEdits = edits.copy(
        volume = 1f,
        isMuted = false,
        fadeInMs = 0L,
        fadeOutMs = 0L,
    )

    /**
     * Computes the real-time left/right audio gain taking clip volume, mute state,
     * fade-in duration, and fade-out duration into account.
     */
    fun effectiveAudioVolume(
        edits: VideoClipEdits,
        offsetWithinClipMs: Long,
        clipDurationMs: Long,
    ): Float {
        if (edits.isMuted) return 0f
        val base = edits.volume.coerceIn(0f, 1f)
        if (clipDurationMs <= 0L) return base
        val pos = offsetWithinClipMs.coerceIn(0L, clipDurationMs)

        val fadeInFactor = if (edits.fadeInMs > 0L) {
            (pos.toFloat() / edits.fadeInMs.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        val remainingMs = (clipDurationMs - pos).coerceAtLeast(0L)
        val fadeOutFactor = if (edits.fadeOutMs > 0L) {
            (remainingMs.toFloat() / edits.fadeOutMs.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        return (base * fadeInFactor * fadeOutFactor).coerceIn(0f, 1f)
    }

    /**
     * Returns an honest list of active edit categories that are live-previewed immediately
     * but cannot be burned into a lossless stream-copy MP4 export without re-encoding.
     */
    fun previewOnlyEditLabels(edits: VideoClipEdits): List<String> = buildList {
        if (edits.aspectRatio != VideoAspectRatioPreset.ORIGINAL ||
            edits.flipHorizontal ||
            edits.flipVertical ||
            edits.cropZoom > 1.001f ||
            kotlin.math.abs(edits.panX) > 0.001f ||
            kotlin.math.abs(edits.panY) > 0.001f
        ) {
            add("Crop / Flip / Aspect Ratio")
        }
        if (edits.hasColorEdits) add("Filters & Color Adjustments")
        if (edits.hasSpeedEdits) add("Playback Speed (${formatSpeed(edits.speed)})")
        if (edits.hasAudioEdits) add("Volume / Mute / Fade")
        if (edits.hasOverlayEdits) add("Text & Watermark Overlays")
    }

    fun formatSpeed(speed: Float): String {
        val rounded = (speed * 100f).toInt() / 100f
        return if (rounded % 1f == 0f) {
            "${rounded.toInt()}.0×"
        } else if ((rounded * 10f) % 1f == 0f) {
            String.format(java.util.Locale.US, "%.1f×", rounded)
        } else {
            String.format(java.util.Locale.US, "%.2f×", rounded)
        }
    }

    /**
     * Builds a 4×5 RGBA color matrix (20 floats) combining the active filter preset
     * with brightness, contrast, saturation, and temperature adjustments.
     */
    fun buildColorMatrixValues(edits: VideoClipEdits): FloatArray {
        var matrix = identityMatrix()

        // 1. Filter Preset
        matrix = multiplyMatrices(matrix, filterPresetMatrix(edits.filterPreset))

        // 2. Temperature (-100 cool blue .. +100 warm amber)
        val temp = (edits.temperature / 100f).coerceIn(-1f, 1f)
        if (kotlin.math.abs(temp) > 0.001f) {
            val rScale = (1f + temp * 0.22f).coerceIn(0.6f, 1.4f)
            val bScale = (1f - temp * 0.22f).coerceIn(0.6f, 1.4f)
            val gScale = (1f + temp * 0.04f).coerceIn(0.85f, 1.15f)
            val tempMatrix = floatArrayOf(
                rScale, 0f, 0f, 0f, temp * 10f,
                0f, gScale, 0f, 0f, temp * 2f,
                0f, 0f, bScale, 0f, -temp * 10f,
                0f, 0f, 0f, 1f, 0f,
            )
            matrix = multiplyMatrices(matrix, tempMatrix)
        }

        // 3. Saturation (-100 grayscale .. +100 vivid)
        val satScale = (1f + edits.saturation / 100f).coerceIn(0f, 2f)
        if (kotlin.math.abs(satScale - 1f) > 0.001f) {
            matrix = multiplyMatrices(matrix, saturationMatrix(satScale))
        }

        // 4. Contrast (-100 flat .. +100 punchy)
        val contrastScale = (1f + edits.contrast / 100f).coerceIn(0.25f, 2.0f)
        if (kotlin.math.abs(contrastScale - 1f) > 0.001f) {
            val offset = 128f * (1f - contrastScale)
            val contrastMatrix = floatArrayOf(
                contrastScale, 0f, 0f, 0f, offset,
                0f, contrastScale, 0f, 0f, offset,
                0f, 0f, contrastScale, 0f, offset,
                0f, 0f, 0f, 1f, 0f,
            )
            matrix = multiplyMatrices(matrix, contrastMatrix)
        }

        // 5. Brightness (-100 .. +100 -> -100..+100 offset)
        val brightOffset = edits.brightness.coerceIn(-100f, 100f)
        if (kotlin.math.abs(brightOffset) > 0.001f) {
            val brightMatrix = floatArrayOf(
                1f, 0f, 0f, 0f, brightOffset,
                0f, 1f, 0f, 0f, brightOffset,
                0f, 0f, 1f, 0f, brightOffset,
                0f, 0f, 0f, 1f, 0f,
            )
            matrix = multiplyMatrices(matrix, brightMatrix)
        }

        return matrix
    }

    private fun filterPresetMatrix(preset: VideoFilterPreset): FloatArray = when (preset) {
        VideoFilterPreset.ORIGINAL -> identityMatrix()
        VideoFilterPreset.VIVID -> multiplyMatrices(
            floatArrayOf(
                1.08f, 0f, 0f, 0f, -6f,
                0f, 1.08f, 0f, 0f, -6f,
                0f, 0f, 1.08f, 0f, -6f,
                0f, 0f, 0f, 1f, 0f,
            ),
            saturationMatrix(1.32f),
        )
        VideoFilterPreset.WARM -> floatArrayOf(
            1.12f, 0f, 0f, 0f, 8f,
            0f, 1.02f, 0f, 0f, 2f,
            0f, 0f, 0.88f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f,
        )
        VideoFilterPreset.COOL -> floatArrayOf(
            0.90f, 0f, 0f, 0f, -4f,
            0f, 1.01f, 0f, 0f, 0f,
            0f, 0f, 1.14f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f,
        )
        VideoFilterPreset.NOIR -> multiplyMatrices(
            floatArrayOf(
                1.22f, 0f, 0f, 0f, -18f,
                0f, 1.22f, 0f, 0f, -18f,
                0f, 0f, 1.22f, 0f, -18f,
                0f, 0f, 0f, 1f, 0f,
            ),
            saturationMatrix(0f),
        )
        VideoFilterPreset.VINTAGE -> floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 12f,
            0.349f, 0.686f, 0.168f, 0f, 6f,
            0.272f, 0.534f, 0.131f, 0f, -2f,
            0f, 0f, 0f, 1f, 0f,
        )
        VideoFilterPreset.FADE -> multiplyMatrices(
            floatArrayOf(
                0.86f, 0f, 0f, 0f, 24f,
                0f, 0.86f, 0f, 0f, 24f,
                0f, 0f, 0.86f, 0f, 28f,
                0f, 0f, 0f, 1f, 0f,
            ),
            saturationMatrix(0.78f),
        )
    }

    private fun saturationMatrix(sat: Float): FloatArray {
        val inv = 1f - sat
        val r = 0.213f * inv
        val g = 0.715f * inv
        val b = 0.072f * inv
        return floatArrayOf(
            r + sat, g, b, 0f, 0f,
            r, g + sat, b, 0f, 0f,
            r, g, b + sat, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private fun identityMatrix(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /**
     * Multiplies two 4×5 RGBA color matrices (left * right) in pure Kotlin
     * so unit tests can run on the JVM without Android ColorMatrix stubs.
     */
    private fun multiplyMatrices(left: FloatArray, right: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            val rOff = row * 5
            for (col in 0 until 4) {
                out[rOff + col] =
                    left[rOff] * right[col] +
                    left[rOff + 1] * right[5 + col] +
                    left[rOff + 2] * right[10 + col] +
                    left[rOff + 3] * right[15 + col]
            }
            out[rOff + 4] =
                left[rOff] * right[4] +
                left[rOff + 1] * right[9] +
                left[rOff + 2] * right[14] +
                left[rOff + 3] * right[19] +
                left[rOff + 4]
        }
        return out
    }
}
