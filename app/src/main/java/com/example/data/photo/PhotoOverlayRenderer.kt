package com.example.data.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.domain.model.PhotoBorderState
import com.example.domain.model.PhotoBrushStroke
import com.example.domain.model.PhotoCreativeDefaults
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoFontFamily
import com.example.domain.model.PhotoFramePreset
import com.example.domain.model.PhotoGraphicKind
import com.example.domain.model.PhotoGraphicOverlay
import com.example.domain.model.PhotoOverlayDefaults
import com.example.domain.model.PhotoShapeType
import com.example.domain.model.PhotoStickerPreset
import com.example.domain.model.PhotoTextAlign
import com.example.domain.model.PhotoTextOverlay
import com.example.domain.model.PhotoWatermarkState
import com.example.domain.model.PhotoWatermarkType
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared native Android Canvas renderer for Photo Studio overlays (text, stickers, shapes,
 * borders, and frames). Used identically by the GPU-accelerated live preview Canvas and the
 * full-resolution export pipeline so preview and exported pixels match at any resolution.
 */
object PhotoOverlayRenderer {

    fun drawAllOverlays(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: PhotoEditState,
        watermarkBitmap: Bitmap? = null,
        activeBrushStroke: PhotoBrushStroke? = null,
    ) {
        if (width <= 0f || height <= 0f) return
        if (state.drawingStrokes.isNotEmpty() || activeBrushStroke != null) {
            val allStrokes = if (activeBrushStroke != null) {
                state.drawingStrokes + activeBrushStroke
            } else {
                state.drawingStrokes
            }
            drawBrushStrokes(canvas, width, height, allStrokes)
        }
        state.graphicOverlays.forEach { overlay ->
            drawGraphicOverlay(canvas, width, height, overlay)
        }
        state.textOverlays.forEach { overlay ->
            drawTextOverlay(canvas, width, height, overlay)
        }
        if (state.watermark.isActive) {
            drawWatermark(canvas, width, height, state.watermark, watermarkBitmap)
        }
        if (state.border.isActive) {
            drawBorderAndFrame(canvas, width, height, state.border)
        }
    }

    /**
     * Draws freehand brush strokes using normalized coordinates. Uses an isolated layer only
     * when at least one stroke is an eraser so erasing never punches holes through the photo.
     */
    fun drawBrushStrokes(
        canvas: Canvas,
        width: Float,
        height: Float,
        strokes: List<PhotoBrushStroke>,
    ) {
        if (strokes.isEmpty() || width <= 0f || height <= 0f) return
        val hasEraser = strokes.any { it.isEraser }
        val saveCount = if (hasEraser) {
            canvas.saveLayer(0f, 0f, width, height, null)
        } else {
            canvas.save()
        }
        val shortSide = min(width, height)
        val eraserMode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path()

        strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val strokePx = (shortSide * stroke.sizeFraction.coerceIn(
                PhotoCreativeDefaults.MIN_BRUSH_SIZE,
                PhotoCreativeDefaults.MAX_BRUSH_SIZE,
            )).coerceAtLeast(2f)
            paint.strokeWidth = strokePx
            if (stroke.isEraser) {
                paint.xfermode = eraserMode
                paint.color = Color.TRANSPARENT
                paint.alpha = 255
            } else {
                paint.xfermode = null
                paint.color = stroke.colorArgb.toInt()
                paint.alpha = (stroke.opacity.coerceIn(0.05f, 1f) * 255f).roundToInt().coerceIn(1, 255)
            }

            if (stroke.points.size == 1) {
                val pt = stroke.points.first()
                canvas.drawPoint(pt.x * width, pt.y * height, paint)
            } else {
                path.reset()
                val first = stroke.points.first()
                path.moveTo(first.x * width, first.y * height)
                for (i in 1 until stroke.points.size) {
                    val prev = stroke.points[i - 1]
                    val curr = stroke.points[i]
                    val midX = ((prev.x + curr.x) * 0.5f) * width
                    val midY = ((prev.y + curr.y) * 0.5f) * height
                    path.quadTo(prev.x * width, prev.y * height, midX, midY)
                }
                val last = stroke.points.last()
                path.lineTo(last.x * width, last.y * height)
                canvas.drawPath(path, paint)
            }
        }
        paint.xfermode = null
        canvas.restoreToCount(saveCount)
    }

    /**
     * Draws a text or image watermark onto any target Canvas (individual photos and collages).
     */
    fun drawWatermark(
        canvas: Canvas,
        width: Float,
        height: Float,
        watermark: PhotoWatermarkState,
        watermarkBitmap: Bitmap? = null,
    ) {
        if (!watermark.isActive || width <= 0f || height <= 0f) return
        val alphaInt = (watermark.opacity.coerceIn(0.05f, 1f) * 255f).roundToInt().coerceIn(1, 255)

        when (watermark.type) {
            PhotoWatermarkType.NONE -> Unit
            PhotoWatermarkType.TEXT -> {
                val content = watermark.text.ifBlank { return }
                val textSizePx = (min(width, height) * watermark.sizeFraction.coerceIn(
                    PhotoCreativeDefaults.MIN_WATERMARK_SIZE,
                    PhotoCreativeDefaults.MAX_WATERMARK_SIZE,
                ) * 0.34f).coerceAtLeast(10f)
                val baseColor = watermark.colorArgb.toInt()
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    textSize = textSizePx
                    typeface = resolveTypeface(watermark.fontFamily, bold = true, italic = false)
                    color = Color.argb(
                        alphaInt,
                        Color.red(baseColor),
                        Color.green(baseColor),
                        Color.blue(baseColor),
                    )
                    setShadowLayer(
                        (textSizePx * 0.14f).coerceAtLeast(1f),
                        1f,
                        1f,
                        Color.argb((alphaInt * 0.55f).roundToInt(), 0, 0, 0),
                    )
                }
                val maxWrapW = (width * 0.85f).toInt().coerceAtLeast(24)
                val align = when (watermark.alignment) {
                    PhotoTextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
                    PhotoTextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
                    PhotoTextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                }
                val measure = StaticLayout.Builder
                    .obtain(content, 0, content.length, paint, maxWrapW)
                    .setAlignment(align)
                    .setIncludePad(false)
                    .build()
                var maxLineW = 0f
                for (i in 0 until measure.lineCount) maxLineW = maxOf(maxLineW, measure.getLineWidth(i))
                val boxW = (maxLineW + textSizePx * 0.2f).toInt().coerceIn(8, maxWrapW)
                val layout = StaticLayout.Builder
                    .obtain(content, 0, content.length, paint, boxW)
                    .setAlignment(align)
                    .setIncludePad(false)
                    .build()
                val boxH = layout.height.toFloat().coerceAtLeast(textSizePx)
                val (cx, cy) = PhotoCreativeDefaults.computeWatermarkCenter(
                    width = width,
                    height = height,
                    boxW = boxW.toFloat(),
                    boxH = boxH,
                    watermark = watermark,
                )
                canvas.save()
                canvas.translate(cx, cy)
                if (kotlin.math.abs(watermark.rotationDegrees) > 0.1f) {
                    canvas.rotate(watermark.rotationDegrees)
                }
                canvas.translate(-boxW / 2f, -boxH / 2f)
                layout.draw(canvas)
                canvas.restore()
            }
            PhotoWatermarkType.IMAGE -> {
                val bmp = watermarkBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 } ?: return
                val targetW = (min(width, height) * watermark.sizeFraction.coerceIn(
                    PhotoCreativeDefaults.MIN_WATERMARK_SIZE,
                    PhotoCreativeDefaults.MAX_WATERMARK_SIZE,
                )).coerceAtLeast(12f)
                val aspect = bmp.height.toFloat() / bmp.width.toFloat()
                val targetH = (targetW * aspect).coerceAtLeast(12f)
                val (cx, cy) = PhotoCreativeDefaults.computeWatermarkCenter(
                    width = width,
                    height = height,
                    boxW = targetW,
                    boxH = targetH,
                    watermark = watermark,
                )
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = alphaInt
                }
                canvas.save()
                canvas.translate(cx, cy)
                if (kotlin.math.abs(watermark.rotationDegrees) > 0.1f) {
                    canvas.rotate(watermark.rotationDegrees)
                }
                val dst = RectF(-targetW / 2f, -targetH / 2f, targetW / 2f, targetH / 2f)
                canvas.drawBitmap(bmp, null, dst, paint)
                canvas.restore()
            }
        }
    }

    fun drawBorderAndFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        border: PhotoBorderState,
    ) {
        if (!border.isActive) return
        val shortSide = min(width, height)
        val thickness = PhotoOverlayDefaults.computeBorderStrokePx(shortSide, border)
        val bottomExtra = if (border.preset == PhotoFramePreset.POLAROID) thickness * 2.1f else 0f
        val cornerRadius = PhotoOverlayDefaults.computeCornerRadiusPx(shortSide, border)

        val borderColor = border.colorArgb.toInt()
        val innerLeft = thickness
        val innerTop = thickness
        val innerRight = (width - thickness).coerceAtLeast(innerLeft + 1f)
        val innerBottom = (height - thickness - bottomExtra).coerceAtLeast(innerTop + 1f)
        val innerRect = RectF(innerLeft, innerTop, innerRight, innerBottom)

        val framePath = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width, height, Path.Direction.CW)
            if (cornerRadius > 0.5f) {
                addRoundRect(innerRect, cornerRadius, cornerRadius, Path.Direction.CW)
            } else {
                addRect(innerRect, Path.Direction.CW)
            }
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = borderColor
        }
        canvas.drawPath(framePath, fillPaint)

        // Subtle inner pinstripe accent for Gallery Mat, Gold, and Polaroid frames
        if (border.preset == PhotoFramePreset.GALLERY_MAT ||
            border.preset == PhotoFramePreset.GOLD_ACCENT ||
            border.preset == PhotoFramePreset.POLAROID
        ) {
            val accentColor = when (border.preset) {
                PhotoFramePreset.GOLD_ACCENT -> Color.argb(180, 255, 245, 200)
                else -> Color.argb(90, 30, 41, 59)
            }
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (shortSide * 0.004f).coerceAtLeast(1f)
                color = accentColor
            }
            if (cornerRadius > 0.5f) {
                canvas.drawRoundRect(innerRect, cornerRadius, cornerRadius, linePaint)
            } else {
                canvas.drawRect(innerRect, linePaint)
            }
        }
    }

    fun drawTextOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        overlay: PhotoTextOverlay,
    ) {
        val content = overlay.text.ifBlank { return }
        val textSizePx = PhotoOverlayDefaults.computeTextSizePx(width, overlay.fontSizeSp)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = overlay.colorArgb.toInt()
            textSize = textSizePx
            typeface = resolveTypeface(overlay.fontFamily, overlay.bold, overlay.italic)
            if (overlay.hasShadow) {
                val shadowRadius = (textSizePx * 0.16f).coerceAtLeast(1.5f)
                val shadowOffset = (textSizePx * 0.06f).coerceAtLeast(1f)
                setShadowLayer(shadowRadius, shadowOffset, shadowOffset, Color.argb(175, 0, 0, 0))
            }
        }

        val maxWrapWidth = (width * 0.86f).toInt().coerceAtLeast(24)
        val alignment = when (overlay.alignment) {
            PhotoTextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
            PhotoTextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            PhotoTextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }

        val measureLayout = StaticLayout.Builder
            .obtain(content, 0, content.length, textPaint, maxWrapWidth)
            .setAlignment(alignment)
            .setIncludePad(false)
            .build()

        var maxLineW = 0f
        for (i in 0 until measureLayout.lineCount) {
            maxLineW = maxOf(maxLineW, measureLayout.getLineWidth(i))
        }
        val boxW = (maxLineW + textSizePx * 0.2f).toInt().coerceIn(8, maxWrapWidth)
        val layout = StaticLayout.Builder
            .obtain(content, 0, content.length, textPaint, boxW)
            .setAlignment(alignment)
            .setIncludePad(false)
            .build()
        val boxH = layout.height.toFloat().coerceAtLeast(textSizePx)

        val cx = overlay.x * width
        val cy = overlay.y * height

        canvas.save()
        canvas.translate(cx, cy)
        if (kotlin.math.abs(overlay.rotationDegrees) > 0.1f) {
            canvas.rotate(overlay.rotationDegrees)
        }
        if (overlay.hasBackground) {
            val padX = textSizePx * 0.42f
            val padY = textSizePx * 0.24f
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = overlay.backgroundColorArgb.toInt()
            }
            val bgRect = RectF(
                -boxW / 2f - padX,
                -boxH / 2f - padY,
                boxW / 2f + padX,
                boxH / 2f + padY,
            )
            val radius = (textSizePx * 0.26f).coerceAtLeast(3f)
            canvas.drawRoundRect(bgRect, radius, radius, bgPaint)
        }

        canvas.translate(-boxW / 2f, -boxH / 2f)
        layout.draw(canvas)
        canvas.restore()
    }

    fun drawGraphicOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        overlay: PhotoGraphicOverlay,
    ) {
        val shortSide = min(width, height)
        val sizePx = (shortSide * overlay.sizeFraction.coerceIn(
            PhotoOverlayDefaults.MIN_GRAPHIC_SIZE,
            PhotoOverlayDefaults.MAX_GRAPHIC_SIZE,
        )).coerceAtLeast(8f)
        val half = sizePx / 2f
        val strokePx = (shortSide * overlay.strokeWidthFraction).coerceAtLeast(2f)

        canvas.save()
        canvas.translate(overlay.x * width, overlay.y * height)
        if (kotlin.math.abs(overlay.rotationDegrees) > 0.1f) {
            canvas.rotate(overlay.rotationDegrees)
        }

        when (overlay.kind) {
            PhotoGraphicKind.STICKER -> drawSticker(
                canvas = canvas,
                preset = overlay.stickerPreset ?: PhotoStickerPreset.STAR,
                half = half,
            )
            PhotoGraphicKind.SHAPE -> drawShape(
                canvas = canvas,
                shapeType = overlay.shapeType ?: PhotoShapeType.CIRCLE,
                half = half,
                color = overlay.colorArgb.toInt(),
                filled = overlay.filled,
                strokePx = strokePx,
            )
        }

        canvas.restore()
    }

    private fun drawShape(
        canvas: Canvas,
        shapeType: PhotoShapeType,
        half: Float,
        color: Int,
        filled: Boolean,
        strokePx: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = if (filled && shapeType != PhotoShapeType.ARROW && shapeType != PhotoShapeType.LINE) {
                Paint.Style.FILL
            } else {
                Paint.Style.STROKE
            }
        }

        when (shapeType) {
            PhotoShapeType.CIRCLE -> canvas.drawCircle(0f, 0f, half * 0.92f, paint)
            PhotoShapeType.SQUARE -> canvas.drawRect(-half * 0.88f, -half * 0.88f, half * 0.88f, half * 0.88f, paint)
            PhotoShapeType.RECTANGLE -> canvas.drawRect(-half, -half * 0.62f, half, half * 0.62f, paint)
            PhotoShapeType.LINE -> canvas.drawLine(-half, 0f, half, 0f, paint)
            PhotoShapeType.ARROW -> {
                val tipX = half
                val shaftEnd = half * 0.45f
                val headHalf = half * 0.42f
                canvas.drawLine(-half, 0f, shaftEnd, 0f, paint)
                val headPath = Path().apply {
                    moveTo(tipX, 0f)
                    lineTo(half * 0.3f, -headHalf)
                    lineTo(half * 0.3f, headHalf)
                    close()
                }
                val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    style = Paint.Style.FILL
                }
                canvas.drawPath(headPath, headPaint)
            }
        }
    }

    private fun drawSticker(
        canvas: Canvas,
        preset: PhotoStickerPreset,
        half: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (preset) {
            PhotoStickerPreset.STAR -> {
                val path = Path()
                val outerR = half * 0.95f
                val innerR = half * 0.44f
                for (i in 0 until 10) {
                    val angle = Math.toRadians((-90 + i * 36).toDouble())
                    val r = if (i % 2 == 0) outerR else innerR
                    val px = (cos(angle) * r).toFloat()
                    val py = (sin(angle) * r).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                paint.color = Color.rgb(250, 204, 21)
                paint.style = Paint.Style.FILL
                canvas.drawPath(path, paint)
                paint.color = Color.rgb(180, 120, 10)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (half * 0.08f).coerceAtLeast(1.5f)
                canvas.drawPath(path, paint)
            }
            PhotoStickerPreset.HEART -> {
                val path = Path().apply {
                    moveTo(0f, half * 0.85f)
                    cubicTo(-half * 1.15f, half * 0.15f, -half * 0.95f, -half * 0.95f, 0f, -half * 0.32f)
                    cubicTo(half * 0.95f, -half * 0.95f, half * 1.15f, half * 0.15f, 0f, half * 0.85f)
                    close()
                }
                paint.color = Color.rgb(244, 63, 94)
                paint.style = Paint.Style.FILL
                canvas.drawPath(path, paint)
            }
            PhotoStickerPreset.SMILE -> {
                paint.color = Color.rgb(250, 204, 21)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(0f, 0f, half * 0.9f, paint)
                paint.color = Color.rgb(30, 41, 59)
                canvas.drawCircle(-half * 0.32f, -half * 0.22f, half * 0.11f, paint)
                canvas.drawCircle(half * 0.32f, -half * 0.22f, half * 0.11f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (half * 0.11f).coerceAtLeast(2f)
                paint.strokeCap = Paint.Cap.ROUND
                val smileRect = RectF(-half * 0.45f, -half * 0.3f, half * 0.45f, half * 0.46f)
                canvas.drawArc(smileRect, 20f, 140f, false, paint)
            }
            PhotoStickerPreset.SPARKLE -> {
                val main = sparklePath(0f, 0f, half * 0.92f)
                paint.color = Color.rgb(56, 189, 248)
                paint.style = Paint.Style.FILL
                canvas.drawPath(main, paint)
                val accent = sparklePath(half * 0.52f, -half * 0.5f, half * 0.36f)
                paint.color = Color.rgb(253, 224, 71)
                canvas.drawPath(accent, paint)
            }
            PhotoStickerPreset.CROWN -> {
                val path = Path().apply {
                    moveTo(-half * 0.85f, half * 0.55f)
                    lineTo(-half * 0.92f, -half * 0.35f)
                    lineTo(-half * 0.35f, half * 0.05f)
                    lineTo(0f, -half * 0.65f)
                    lineTo(half * 0.35f, half * 0.05f)
                    lineTo(half * 0.92f, -half * 0.35f)
                    lineTo(half * 0.85f, half * 0.55f)
                    close()
                }
                paint.color = Color.rgb(245, 158, 11)
                paint.style = Paint.Style.FILL
                canvas.drawPath(path, paint)
                paint.color = Color.rgb(254, 243, 199)
                canvas.drawCircle(0f, -half * 0.65f, half * 0.12f, paint)
                canvas.drawCircle(-half * 0.9f, -half * 0.36f, half * 0.1f, paint)
                canvas.drawCircle(half * 0.9f, -half * 0.36f, half * 0.1f, paint)
            }
            PhotoStickerPreset.FIRE -> {
                val outer = Path().apply {
                    moveTo(0f, -half * 0.95f)
                    cubicTo(half * 0.72f, -half * 0.32f, half * 0.92f, half * 0.55f, 0f, half * 0.92f)
                    cubicTo(-half * 0.92f, half * 0.55f, -half * 0.72f, -half * 0.32f, 0f, -half * 0.95f)
                    close()
                }
                paint.color = Color.rgb(249, 115, 22)
                paint.style = Paint.Style.FILL
                canvas.drawPath(outer, paint)
                val inner = Path().apply {
                    moveTo(0f, -half * 0.25f)
                    cubicTo(half * 0.38f, half * 0.1f, half * 0.44f, half * 0.68f, 0f, half * 0.85f)
                    cubicTo(-half * 0.44f, half * 0.68f, -half * 0.38f, half * 0.1f, 0f, -half * 0.25f)
                    close()
                }
                paint.color = Color.rgb(253, 224, 71)
                canvas.drawPath(inner, paint)
            }
            PhotoStickerPreset.LOCATION -> {
                val pin = Path().apply {
                    moveTo(0f, half * 0.95f)
                    cubicTo(-half * 0.85f, half * 0.12f, -half * 0.72f, -half * 0.95f, 0f, -half * 0.92f)
                    cubicTo(half * 0.72f, -half * 0.95f, half * 0.85f, half * 0.12f, 0f, half * 0.95f)
                    close()
                }
                paint.color = Color.rgb(239, 68, 68)
                paint.style = Paint.Style.FILL
                canvas.drawPath(pin, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(0f, -half * 0.28f, half * 0.28f, paint)
            }
            PhotoStickerPreset.CHECK_BADGE -> {
                paint.color = Color.rgb(14, 165, 233)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(0f, 0f, half * 0.9f, paint)
                val check = Path().apply {
                    moveTo(-half * 0.38f, half * 0.02f)
                    lineTo(-half * 0.08f, half * 0.34f)
                    lineTo(half * 0.42f, -half * 0.26f)
                }
                paint.color = Color.WHITE
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (half * 0.18f).coerceAtLeast(2f)
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                canvas.drawPath(check, paint)
            }
        }
    }

    private fun sparklePath(cx: Float, cy: Float, r: Float): Path {
        val inner = r * 0.26f
        return Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + inner, cy - inner)
            lineTo(cx + r, cy)
            lineTo(cx + inner, cy + inner)
            lineTo(cx, cy + r)
            lineTo(cx - inner, cy + inner)
            lineTo(cx - r, cy)
            lineTo(cx - inner, cy - inner)
            close()
        }
    }

    private fun resolveTypeface(
        family: PhotoFontFamily,
        bold: Boolean,
        italic: Boolean,
    ): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val base = when (family) {
            PhotoFontFamily.SANS -> Typeface.SANS_SERIF
            PhotoFontFamily.SERIF -> Typeface.SERIF
            PhotoFontFamily.MONO -> Typeface.MONOSPACE
            PhotoFontFamily.CURSIVE -> Typeface.create("cursive", Typeface.NORMAL)
            PhotoFontFamily.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        }
        return Typeface.create(base, style)
    }
}
