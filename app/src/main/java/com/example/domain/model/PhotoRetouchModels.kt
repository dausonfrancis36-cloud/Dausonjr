package com.example.domain.model

import kotlinx.serialization.Serializable

/**
 * A single touch-placed red-eye correction circle in normalized [0, 1] image coordinates.
 */
@Serializable
data class RedEyeCorrection(
    val id: String,
    val x: Float,
    val y: Float,
    val radiusFraction: Float = 0.045f,
    val strength: Float = 0.85f,
)

@Serializable
enum class PhotoBlurMode(val label: String) {
    BACKGROUND("Background"),
    SELECTIVE("Brush"),
}

/**
 * A single normalized freehand blur or blur-eraser stroke.
 */
@Serializable
data class PhotoBlurStroke(
    val id: String,
    val points: List<NormalizedStrokePoint>,
    val sizeFraction: Float = 0.09f,
    val isEraser: Boolean = false,
)

/**
 * Non-destructive configuration for Background Blur (focus-center radial falloff)
 * and Selective Brush Blur (with eraser support in both modes).
 */
@Serializable
data class PhotoBlurState(
    val intensity: Float = 0f,
    val mode: PhotoBlurMode = PhotoBlurMode.BACKGROUND,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.45f,
    val focusRadius: Float = 0.30f,
    val strokes: List<PhotoBlurStroke> = emptyList(),
) {
    val isActive: Boolean
        get() = intensity > 0.005f && (mode == PhotoBlurMode.BACKGROUND || strokes.any { !it.isEraser })
}

/**
 * Bounds and defaults for Red-Eye Removal and Blur Effect tools.
 */
object PhotoRetouchDefaults {
    const val MIN_RED_EYE_RADIUS = 0.015f
    const val MAX_RED_EYE_RADIUS = 0.14f
    const val DEFAULT_RED_EYE_RADIUS = 0.045f
    const val MIN_RED_EYE_STRENGTH = 0.2f
    const val MAX_RED_EYE_STRENGTH = 1.0f
    const val DEFAULT_RED_EYE_STRENGTH = 0.85f

    const val MIN_BLUR_FOCUS_RADIUS = 0.10f
    const val MAX_BLUR_FOCUS_RADIUS = 0.72f
    const val MIN_BLUR_BRUSH_SIZE = 0.025f
    const val MAX_BLUR_BRUSH_SIZE = 0.24f
    const val DEFAULT_BLUR_BRUSH_SIZE = 0.09f
}
