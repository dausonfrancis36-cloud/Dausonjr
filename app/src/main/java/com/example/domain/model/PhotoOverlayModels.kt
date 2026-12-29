package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class PhotoFontFamily(val label: String) {
    SANS("Sans"),
    SERIF("Serif"),
    MONO("Mono"),
    CURSIVE("Script"),
    CONDENSED("Condensed"),
}

@Serializable
enum class PhotoTextAlign(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right"),
}

@Serializable
data class PhotoTextOverlay(
    val id: String,
    val text: String = "Text",
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val fontFamily: PhotoFontFamily = PhotoFontFamily.SANS,
    val fontSizeSp: Float = 28f,
    val colorArgb: Long = 0xFFFFFFFFL,
    val alignment: PhotoTextAlign = PhotoTextAlign.CENTER,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val rotationDegrees: Float = 0f,
    val hasBackground: Boolean = false,
    val backgroundColorArgb: Long = 0x99000000L,
    val hasShadow: Boolean = true,
)

@Serializable
enum class PhotoFramePreset(val label: String) {
    NONE("None"),
    CLASSIC_WHITE("Classic"),
    GALLERY_MAT("Gallery"),
    POLAROID("Polaroid"),
    DARK_FRAME("Dark"),
    GOLD_ACCENT("Gold"),
    ROUNDED_SOFT("Rounded"),
}

@Serializable
data class PhotoBorderState(
    val preset: PhotoFramePreset = PhotoFramePreset.NONE,
    val thickness: Float = 0f,
    val colorArgb: Long = 0xFFFFFFFFL,
    val cornerRadius: Float = 0f,
) {
    val isActive: Boolean
        get() = thickness > 0.001f || cornerRadius > 0.001f || preset != PhotoFramePreset.NONE
}

@Serializable
enum class PhotoGraphicKind {
    STICKER,
    SHAPE,
}

@Serializable
enum class PhotoStickerPreset(val label: String) {
    STAR("Star"),
    HEART("Heart"),
    SMILE("Smile"),
    SPARKLE("Sparkle"),
    CROWN("Crown"),
    FIRE("Flame"),
    LOCATION("Pin"),
    CHECK_BADGE("Badge"),
}

@Serializable
enum class PhotoShapeType(val label: String) {
    CIRCLE("Circle"),
    SQUARE("Square"),
    RECTANGLE("Rect"),
    ARROW("Arrow"),
    LINE("Line"),
}

@Serializable
data class PhotoGraphicOverlay(
    val id: String,
    val kind: PhotoGraphicKind,
    val stickerPreset: PhotoStickerPreset? = null,
    val shapeType: PhotoShapeType? = null,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val sizeFraction: Float = 0.22f,
    val rotationDegrees: Float = 0f,
    val colorArgb: Long = 0xFFEF4444L,
    val filled: Boolean = true,
    val strokeWidthFraction: Float = 0.012f,
)

/**
 * Pure Kotlin defaults, bounds, and color palettes for text, borders/frames, and stickers/shapes.
 */
object PhotoOverlayDefaults {
    const val MIN_FONT_SIZE_SP = 10f
    const val MAX_FONT_SIZE_SP = 96f
    const val MAX_BORDER_THICKNESS = 0.16f
    const val MAX_CORNER_RADIUS = 0.28f
    const val MIN_GRAPHIC_SIZE = 0.06f
    const val MAX_GRAPHIC_SIZE = 0.85f
    const val REFERENCE_CANVAS_WIDTH = 360f

    val textColorPalette: List<Long> = listOf(
        0xFFFFFFFFL,
        0xFF111827L,
        0xFFEF4444L,
        0xFFF59E0BL,
        0xFF22C55EL,
        0xFF38BDF8L,
        0xFFA855F7L,
        0xFFEC4899L,
    )

    val textBackgroundPalette: List<Long> = listOf(
        0x99000000L,
        0xCCFFFFFFL,
        0xCC1E293BL,
        0xCCDC2626L,
        0xCCD97706L,
        0xCC0284C7L,
    )

    val borderColorPalette: List<Long> = listOf(
        0xFFFFFFFFL,
        0xFF0F172AL,
        0xFFF5F0E6L,
        0xFFD4AF37L,
        0xFF334155L,
        0xFFEF4444L,
        0xFF38BDF8L,
        0xFF10B981L,
    )

    val shapeColorPalette: List<Long> = listOf(
        0xFFEF4444L,
        0xFFF59E0BL,
        0xFFEAB308L,
        0xFF22C55EL,
        0xFF06B6D4L,
        0xFF3B82F6L,
        0xFFA855F7L,
        0xFFFFFFFFL,
        0xFF111827L,
    )

    fun framePresetState(preset: PhotoFramePreset): PhotoBorderState = when (preset) {
        PhotoFramePreset.NONE -> PhotoBorderState()
        PhotoFramePreset.CLASSIC_WHITE -> PhotoBorderState(
            preset = preset,
            thickness = 0.045f,
            colorArgb = 0xFFFFFFFFL,
            cornerRadius = 0f,
        )
        PhotoFramePreset.GALLERY_MAT -> PhotoBorderState(
            preset = preset,
            thickness = 0.085f,
            colorArgb = 0xFFF5F0E6L,
            cornerRadius = 0f,
        )
        PhotoFramePreset.POLAROID -> PhotoBorderState(
            preset = preset,
            thickness = 0.05f,
            colorArgb = 0xFFFAF9F6L,
            cornerRadius = 0f,
        )
        PhotoFramePreset.DARK_FRAME -> PhotoBorderState(
            preset = preset,
            thickness = 0.06f,
            colorArgb = 0xFF0F172AL,
            cornerRadius = 0.02f,
        )
        PhotoFramePreset.GOLD_ACCENT -> PhotoBorderState(
            preset = preset,
            thickness = 0.04f,
            colorArgb = 0xFFD4AF37L,
            cornerRadius = 0f,
        )
        PhotoFramePreset.ROUNDED_SOFT -> PhotoBorderState(
            preset = preset,
            thickness = 0.03f,
            colorArgb = 0xFFFFFFFFL,
            cornerRadius = 0.12f,
        )
    }

    fun clampNormalizedCoord(value: Float): Float = value.coerceIn(0.02f, 0.98f)
    fun clampRotation(degrees: Float): Float {
        var d = degrees % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    fun computeBorderStrokePx(shortSidePx: Float, border: PhotoBorderState): Float {
        return (shortSidePx * border.thickness.coerceIn(0f, MAX_BORDER_THICKNESS)).coerceAtLeast(0f)
    }

    fun computeCornerRadiusPx(shortSidePx: Float, border: PhotoBorderState): Float {
        return (shortSidePx * border.cornerRadius.coerceIn(0f, MAX_CORNER_RADIUS)).coerceAtLeast(0f)
    }

    fun computeTextSizePx(canvasWidthPx: Float, fontSizeSp: Float): Float {
        val scale = (canvasWidthPx / REFERENCE_CANVAS_WIDTH).coerceAtLeast(0.25f)
        return fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP) * scale
    }
}
