package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class NormalizedStrokePoint(
    val x: Float,
    val y: Float,
)

@Serializable
data class PhotoBrushStroke(
    val id: String,
    val points: List<NormalizedStrokePoint>,
    val colorArgb: Long = 0xFFEF4444L,
    val sizeFraction: Float = 0.015f,
    val opacity: Float = 1f,
    val isEraser: Boolean = false,
)

@Serializable
enum class PhotoWatermarkType(val label: String) {
    NONE("Off"),
    TEXT("Text"),
    IMAGE("Logo"),
}

@Serializable
enum class PhotoWatermarkPosition(
    val label: String,
    val anchorX: Float,
    val anchorY: Float,
) {
    TOP_LEFT("Top L", 0f, 0f),
    TOP_CENTER("Top C", 0.5f, 0f),
    TOP_RIGHT("Top R", 1f, 0f),
    CENTER("Center", 0.5f, 0.5f),
    BOTTOM_LEFT("Bot L", 0f, 1f),
    BOTTOM_CENTER("Bot C", 0.5f, 1f),
    BOTTOM_RIGHT("Bot R", 1f, 1f),
    CUSTOM("Custom", 0.5f, 0.5f),
}

@Serializable
data class PhotoWatermarkState(
    val type: PhotoWatermarkType = PhotoWatermarkType.NONE,
    val text: String = "© Dauson Studio",
    val imageUri: String? = null,
    val position: PhotoWatermarkPosition = PhotoWatermarkPosition.BOTTOM_RIGHT,
    val x: Float = 0.85f,
    val y: Float = 0.90f,
    val sizeFraction: Float = 0.22f,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 0.65f,
    val colorArgb: Long = 0xFFFFFFFFL,
    val fontFamily: PhotoFontFamily = PhotoFontFamily.SANS,
    val alignment: PhotoTextAlign = PhotoTextAlign.RIGHT,
    val marginFraction: Float = 0.04f,
) {
    val isActive: Boolean
        get() = (type == PhotoWatermarkType.TEXT && text.isNotBlank()) ||
            (type == PhotoWatermarkType.IMAGE && !imageUri.isNullOrBlank())
}

@Serializable
enum class CollageLayout(
    val label: String,
    val maxSlots: Int,
) {
    SPLIT_2_HORIZONTAL("2 Side", 2),
    SPLIT_2_VERTICAL("2 Stack", 2),
    TRIO_HERO_LEFT("3 Hero", 3),
    GRID_2X2("4 Grid", 4),
    GRID_2X3("6 Grid", 6),
    MOSAIC_6("6 Mosaic", 6),
}

data class CollageCellRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

@Serializable
data class CollageSlot(
    val id: String,
    val uriString: String,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val zoom: Float = 1f,
)

@Serializable
data class PhotoCollageState(
    val layout: CollageLayout = CollageLayout.GRID_2X2,
    val slots: List<CollageSlot> = emptyList(),
    val spacingFraction: Float = 0.02f,
    val cornerRadiusFraction: Float = 0.03f,
    val backgroundColorArgb: Long = 0xFF0F172AL,
    val applyWatermark: Boolean = true,
) {
    val hasEnoughPhotos: Boolean get() = slots.size >= 2
}

/**
 * Pure Kotlin defaults, bounds, palettes, and layout cell geometry for Drawing Brush,
 * Watermarks, and Photo Collages.
 */
object PhotoCreativeDefaults {
    const val MIN_BRUSH_SIZE = 0.004f
    const val MAX_BRUSH_SIZE = 0.08f
    const val MIN_WATERMARK_SIZE = 0.08f
    const val MAX_WATERMARK_SIZE = 0.70f
    const val MAX_COLLAGE_SPACING = 0.08f
    const val MAX_COLLAGE_CORNER_RADIUS = 0.16f
    const val MAX_COLLAGE_PHOTOS = 6
    const val MIN_COLLAGE_PHOTOS = 2

    val brushColorPalette: List<Long> = listOf(
        0xFFEF4444L,
        0xFFF59E0BL,
        0xFFEAB308L,
        0xFF22C55EL,
        0xFF06B6D4L,
        0xFF3B82F6L,
        0xFFA855F7L,
        0xFFEC4899L,
        0xFFFFFFFFL,
        0xFF111827L,
    )

    val collageBackgroundPalette: List<Long> = listOf(
        0xFF0F172AL,
        0xFFFFFFFFL,
        0xFFF5F0E6L,
        0xFF1E293BL,
        0xFF000000L,
        0xFF334155L,
        0xFFFEF3C7L,
        0xFFDBEAFEL,
    )

    fun layoutCells(layout: CollageLayout): List<CollageCellRect> = when (layout) {
        CollageLayout.SPLIT_2_HORIZONTAL -> listOf(
            CollageCellRect(0f, 0f, 0.5f, 1f),
            CollageCellRect(0.5f, 0f, 1f, 1f),
        )
        CollageLayout.SPLIT_2_VERTICAL -> listOf(
            CollageCellRect(0f, 0f, 1f, 0.5f),
            CollageCellRect(0f, 0.5f, 1f, 1f),
        )
        CollageLayout.TRIO_HERO_LEFT -> listOf(
            CollageCellRect(0f, 0f, 0.55f, 1f),
            CollageCellRect(0.55f, 0f, 1f, 0.5f),
            CollageCellRect(0.55f, 0.5f, 1f, 1f),
        )
        CollageLayout.GRID_2X2 -> listOf(
            CollageCellRect(0f, 0f, 0.5f, 0.5f),
            CollageCellRect(0.5f, 0f, 1f, 0.5f),
            CollageCellRect(0f, 0.5f, 0.5f, 1f),
            CollageCellRect(0.5f, 0.5f, 1f, 1f),
        )
        CollageLayout.GRID_2X3 -> listOf(
            CollageCellRect(0f, 0f, 1f / 3f, 0.5f),
            CollageCellRect(1f / 3f, 0f, 2f / 3f, 0.5f),
            CollageCellRect(2f / 3f, 0f, 1f, 0.5f),
            CollageCellRect(0f, 0.5f, 1f / 3f, 1f),
            CollageCellRect(1f / 3f, 0.5f, 2f / 3f, 1f),
            CollageCellRect(2f / 3f, 0.5f, 1f, 1f),
        )
        CollageLayout.MOSAIC_6 -> listOf(
            CollageCellRect(0f, 0f, 0.5f, 0.5f),
            CollageCellRect(0.5f, 0f, 1f, 0.25f),
            CollageCellRect(0.5f, 0.25f, 1f, 0.5f),
            CollageCellRect(0f, 0.5f, 1f / 3f, 1f),
            CollageCellRect(1f / 3f, 0.5f, 2f / 3f, 1f),
            CollageCellRect(2f / 3f, 0.5f, 1f, 1f),
        )
    }

    fun recommendedLayoutForCount(count: Int): CollageLayout = when {
        count <= 2 -> CollageLayout.SPLIT_2_HORIZONTAL
        count == 3 -> CollageLayout.TRIO_HERO_LEFT
        count == 4 -> CollageLayout.GRID_2X2
        else -> CollageLayout.GRID_2X3
    }

    fun computeCellPixelRect(
        canvasWidth: Float,
        canvasHeight: Float,
        cell: CollageCellRect,
        spacingPx: Float,
    ): CollageCellRect {
        val halfGap = (spacingPx / 2f).coerceAtLeast(0f)
        val leftPad = if (cell.left <= 0.001f) spacingPx else halfGap
        val topPad = if (cell.top <= 0.001f) spacingPx else halfGap
        val rightPad = if (cell.right >= 0.999f) spacingPx else halfGap
        val bottomPad = if (cell.bottom >= 0.999f) spacingPx else halfGap
        val l = (cell.left * canvasWidth + leftPad).coerceIn(0f, canvasWidth)
        val t = (cell.top * canvasHeight + topPad).coerceIn(0f, canvasHeight)
        val r = (cell.right * canvasWidth - rightPad).coerceAtLeast(l + 1f)
        val b = (cell.bottom * canvasHeight - bottomPad).coerceAtLeast(t + 1f)
        return CollageCellRect(l, t, r, b)
    }

    /**
     * Resolves center (cx, cy) inside [width] x [height] for a watermark of size (boxW, boxH),
     * honoring preset anchor positions, margin fraction, and custom drag coordinates.
     */
    fun computeWatermarkCenter(
        width: Float,
        height: Float,
        boxW: Float,
        boxH: Float,
        watermark: PhotoWatermarkState,
    ): Pair<Float, Float> {
        val marginPx = (kotlin.math.min(width, height) * watermark.marginFraction.coerceIn(0f, 0.25f))
        val minX = (boxW / 2f + marginPx).coerceAtMost(width / 2f)
        val maxX = (width - boxW / 2f - marginPx).coerceAtLeast(width / 2f)
        val minY = (boxH / 2f + marginPx).coerceAtMost(height / 2f)
        val maxY = (height - boxH / 2f - marginPx).coerceAtLeast(height / 2f)

        return if (watermark.position == PhotoWatermarkPosition.CUSTOM) {
            val cx = (watermark.x * width).coerceIn(minX, maxX)
            val cy = (watermark.y * height).coerceIn(minY, maxY)
            cx to cy
        } else {
            val cx = minX + (maxX - minX) * watermark.position.anchorX
            val cy = minY + (maxY - minY) * watermark.position.anchorY
            cx to cy
        }
    }
}
