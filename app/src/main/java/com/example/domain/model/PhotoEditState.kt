package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class CropAspectPreset(
    val label: String,
    val ratio: Float?,
) {
    FREE("Free", null),
    ORIGINAL("Original", null),
    SQUARE_1_1("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_9_16("9:16", 9f / 16f),
}

@Serializable
enum class PhotoFilterPreset(
    val label: String,
) {
    NONE("Original"),
    NATURAL("Natural"),
    WARM("Warm"),
    COOL("Cool"),
    VINTAGE("Vintage"),
    BLACK_AND_WHITE("B&W"),
    CINEMATIC("Cinematic"),
    PORTRAIT("Portrait"),
    VIVID("Vivid"),
    WARM_FILM("Warm Film"),
    COOL_MIST("Cool Mist"),
    MONO("Mono"),
    SEPIA("Sepia"),
    CRISP_CONTRAST("Crisp"),
}

@Serializable
enum class HslColorChannel(
    val label: String,
    val centerHueDeg: Float,
) {
    RED("Red", 0f),
    ORANGE("Orange", 30f),
    YELLOW("Yellow", 60f),
    GREEN("Green", 120f),
    AQUA("Aqua", 180f),
    BLUE("Blue", 240f),
    PURPLE("Purple", 275f),
    MAGENTA("Magenta", 315f),
}

@Serializable
data class HslChannelAdjustment(
    val hue: Float = 0f,
    val saturation: Float = 0f,
    val luminance: Float = 0f,
) {
    val isNeutral: Boolean
        get() = kotlin.math.abs(hue) <= 0.005f &&
            kotlin.math.abs(saturation) <= 0.005f &&
            kotlin.math.abs(luminance) <= 0.005f
}

@Serializable
enum class PhotoExportFormat(
    val label: String,
    val mimeType: String,
    val extension: String,
    val supportsQuality: Boolean,
) {
    JPEG("JPEG", "image/jpeg", "jpg", true),
    PNG("PNG", "image/png", "png", false),
    WEBP("WebP", "image/webp", "webp", true),
}

@Serializable
data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
    val aspectPreset: CropAspectPreset = CropAspectPreset.FREE,
) {
    val widthFraction: Float get() = (right - left).coerceIn(0.05f, 1f)
    val heightFraction: Float get() = (bottom - top).coerceIn(0.05f, 1f)
    val isFullFrame: Boolean
        get() = left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f
}

/**
 * Pure non-destructive parameter snapshot for a Photo Studio edit session.
 * Never mutates or copies pixel buffers in the history stack.
 */
@Serializable
data class PhotoEditState(
    val sourceAssetId: String? = null,
    val sourceUri: String? = null,
    val sourceDisplayName: String = "",
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val cropRect: NormalizedCropRect = NormalizedCropRect(),
    val rotationQuarterTurns: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val resizeWidth: Int? = null,
    val resizeHeight: Int? = null,
    val resizeLockAspect: Boolean = true,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val vibrance: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val sharpness: Float = 0f,
    val clarity: Float = 0f,
    val vignetteIntensity: Float = 0f,
    val vignetteSize: Float = 0.5f,
    val vignetteSoftness: Float = 0.6f,
    val filmGrain: Float = 0f,
    val filmTexture: Float = 0f,
    val hslAdjustments: Map<HslColorChannel, HslChannelAdjustment> = emptyMap(),
    val filter: PhotoFilterPreset = PhotoFilterPreset.NONE,
    val filterStrength: Float = 1f,
    val border: PhotoBorderState = PhotoBorderState(),
    val textOverlays: List<PhotoTextOverlay> = emptyList(),
    val graphicOverlays: List<PhotoGraphicOverlay> = emptyList(),
    val drawingStrokes: List<PhotoBrushStroke> = emptyList(),
    val watermark: PhotoWatermarkState = PhotoWatermarkState(),
    val redEyeCorrections: List<RedEyeCorrection> = emptyList(),
    val blur: PhotoBlurState = PhotoBlurState(),
) {
    val hasColorMatrixAdjustments: Boolean
        get() = kotlin.math.abs(brightness) > 0.001f ||
            kotlin.math.abs(contrast - 1f) > 0.001f ||
            kotlin.math.abs(saturation - 1f) > 0.001f ||
            kotlin.math.abs(vibrance) > 0.001f ||
            kotlin.math.abs(warmth) > 0.001f ||
            kotlin.math.abs(tint) > 0.001f ||
            (filter != PhotoFilterPreset.NONE && filterStrength > 0.001f)

    val hasColorGradingAdjustments: Boolean
        get() = kotlin.math.abs(warmth) > 0.005f ||
            kotlin.math.abs(tint) > 0.005f ||
            kotlin.math.abs(saturation - 1f) > 0.005f ||
            kotlin.math.abs(vibrance) > 0.005f

    val hasToneRecoveryAdjustments: Boolean
        get() = kotlin.math.abs(highlights) > 0.005f ||
            kotlin.math.abs(shadows) > 0.005f

    val hasDetailAdjustments: Boolean
        get() = kotlin.math.abs(sharpness) > 0.005f ||
            kotlin.math.abs(clarity) > 0.005f

    val hasFilmEffects: Boolean
        get() = filmGrain > 0.005f || filmTexture > 0.005f

    val hasHslAdjustments: Boolean
        get() = hslAdjustments.values.any { !it.isNeutral }

    val hasRedEye: Boolean
        get() = redEyeCorrections.isNotEmpty()

    val hasBlur: Boolean
        get() = blur.isActive

    val hasPixelEffects: Boolean
        get() = hasToneRecoveryAdjustments ||
            hasDetailAdjustments ||
            hasFilmEffects ||
            hasHslAdjustments ||
            hasRedEye ||
            hasBlur

    val hasActiveVignette: Boolean
        get() = kotlin.math.abs(vignetteIntensity) > 0.005f

    val hasVignetteAdjustments: Boolean
        get() = hasActiveVignette ||
            kotlin.math.abs(vignetteSize - 0.5f) > 0.005f ||
            kotlin.math.abs(vignetteSoftness - 0.6f) > 0.005f

    val hasDrawingStrokes: Boolean
        get() = drawingStrokes.isNotEmpty()

    val hasWatermark: Boolean
        get() = watermark.isActive

    val hasOverlays: Boolean
        get() = border.isActive ||
            textOverlays.isNotEmpty() ||
            graphicOverlays.isNotEmpty() ||
            drawingStrokes.isNotEmpty() ||
            watermark.isActive

    val hasVisualAdjustments: Boolean
        get() = !cropRect.isFullFrame ||
            (rotationQuarterTurns % 4) != 0 ||
            kotlin.math.abs(straightenDegrees) > 0.05f ||
            flipHorizontal ||
            flipVertical ||
            resizeWidth != null ||
            resizeHeight != null ||
            kotlin.math.abs(brightness) > 0.005f ||
            kotlin.math.abs(contrast - 1f) > 0.005f ||
            hasColorGradingAdjustments ||
            hasPixelEffects ||
            hasActiveVignette ||
            hasOverlays ||
            (filter != PhotoFilterPreset.NONE && filterStrength > 0.005f)

    fun resetEditsPreservingSource(): PhotoEditState = PhotoEditState(
        sourceAssetId = sourceAssetId,
        sourceUri = sourceUri,
        sourceDisplayName = sourceDisplayName,
        sourceWidth = sourceWidth,
        sourceHeight = sourceHeight,
    )
}
