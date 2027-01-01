package com.example.data.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoWatermarkCorner
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders a clip's text overlays and watermark onto a single transparent Bitmap matched to
 * the exported frame resolution using the same normalized positioning, opacity, color, font scale,
 * and rounded dark label pill math as `VideoLivePreviewCard`.
 *
 * Caching one Bitmap per clip avoids per-frame allocations and keeps RAM usage low on mid-range
 * devices such as Google Pixel 6a.
 */
object VideoOverlayBitmapRenderer {

    /**
     * Renders text overlays and watermark onto a new [Bitmap.Config.ARGB_8888] bitmap sized
     * [widthPx] × [heightPx]. Caller owns the returned bitmap and should recycle it after export.
     */
    fun renderOverlayBitmap(
        edits: VideoClipEdits,
        widthPx: Int,
        heightPx: Int,
    ): Bitmap {
        val safeW = widthPx.coerceAtLeast(16)
        val safeH = heightPx.coerceAtLeast(16)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Scale typography relative to a compact 360dp-wide preview frame so font proportions match visually
        val shortSide = minOf(safeW, safeH).toFloat()
        val fontScaleFactor = (shortSide / 240f).coerceIn(0.6f, 8f)
        val padScale = (shortSide / 280f).coerceIn(0.6f, 6f)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        // 1. Text Overlays (synced with VideoLivePreviewCard's centered offset fractions)
        edits.textOverlays.forEach { overlay ->
            if (overlay.text.isBlank()) return@forEach
            val alpha = overlay.opacity.coerceIn(0.1f, 1f)
            val textPx = (overlay.sizeSp.coerceIn(10f, 44f) * fontScaleFactor).coerceAtLeast(12f)
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = applyAlpha(overlay.colorArgb.toInt(), alpha)
                textSize = textPx
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.LEFT
            }

            val padH = 8f * padScale
            val padV = 3f * padScale
            val maxTextW = max(24f, safeW * 0.88f - padH * 2f).roundToInt()

            val desiredW = StaticLayout.getDesiredWidth(overlay.text, textPaint)
                .roundToInt()
                .coerceIn(1, maxTextW)
            val layout = StaticLayout.Builder
                .obtain(overlay.text, 0, overlay.text.length, textPaint, desiredW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()

            val boxW = layout.width + padH * 2f
            val boxH = layout.height + padV * 2f

            // Match VideoLivePreviewCard offset math:
            // px = (offsetXFraction - 0.5) * canvasW * 0.72
            // py = (offsetYFraction - 0.5) * canvasH * 0.78
            val centerX = safeW * 0.5f + (overlay.offsetXFraction - 0.5f) * safeW * 0.72f
            val centerY = safeH * 0.5f + (overlay.offsetYFraction - 0.5f) * safeH * 0.78f
            val left = (centerX - boxW * 0.5f).coerceIn(4f, (safeW - boxW - 4f).coerceAtLeast(4f))
            val top = (centerY - boxH * 0.5f).coerceIn(4f, (safeH - boxH - 4f).coerceAtLeast(4f))

            if (overlay.hasBackground) {
                val bgAlpha = (0.58f * alpha * 255f).roundToInt().coerceIn(0, 255)
                bgPaint.color = Color.argb(bgAlpha, 0, 0, 0)
                val radius = 6f * padScale
                canvas.drawRoundRect(RectF(left, top, left + boxW, top + boxH), radius, radius, bgPaint)
            }

            canvas.save()
            canvas.translate(left + padH, top + padV)
            layout.draw(canvas)
            canvas.restore()
        }

        // 2. Watermark Overlay (synced with VideoLivePreviewCard corner placement)
        val wm = edits.watermark
        if (wm.enabled && wm.text.isNotBlank()) {
            val alpha = wm.opacity.coerceIn(0.15f, 1f)
            val textPx = (wm.sizeSp.coerceIn(9f, 24f) * fontScaleFactor).coerceAtLeast(10f)
            val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = applyAlpha(Color.WHITE, alpha)
                textSize = textPx
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val bounds = Rect()
            wmPaint.getTextBounds(wm.text, 0, wm.text.length, bounds)

            val outerMargin = 8f * padScale
            val padH = 6f * padScale
            val padV = 3f * padScale
            val boxW = bounds.width() + padH * 2f
            val boxH = (wmPaint.fontMetrics.descent - wmPaint.fontMetrics.ascent) + padV * 2f

            val left = when (wm.corner) {
                VideoWatermarkCorner.TOP_START, VideoWatermarkCorner.BOTTOM_START -> outerMargin
                VideoWatermarkCorner.TOP_END, VideoWatermarkCorner.BOTTOM_END ->
                    (safeW - outerMargin - boxW).coerceAtLeast(outerMargin)
            }
            val top = when (wm.corner) {
                VideoWatermarkCorner.TOP_START, VideoWatermarkCorner.TOP_END -> outerMargin
                VideoWatermarkCorner.BOTTOM_START, VideoWatermarkCorner.BOTTOM_END ->
                    (safeH - outerMargin - boxH).coerceAtLeast(outerMargin)
            }

            val wmBgAlpha = (0.28f * 255f).roundToInt()
            bgPaint.color = Color.argb(wmBgAlpha, 0, 0, 0)
            val radius = 4f * padScale
            canvas.drawRoundRect(RectF(left, top, left + boxW, top + boxH), radius, radius, bgPaint)

            val baselineY = top + padV - wmPaint.fontMetrics.ascent
            canvas.drawText(wm.text, left + padH - bounds.left, baselineY, wmPaint)
        }

        return bitmap
    }

    private fun applyAlpha(argb: Int, alphaMultiplier: Float): Int {
        val baseA = Color.alpha(argb)
        val outA = (baseA * alphaMultiplier.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return Color.argb(outA, Color.red(argb), Color.green(argb), Color.blue(argb))
    }

    /**
     * Wraps a pre-rendered overlay [Bitmap] in a Media3 [BitmapOverlay].
     * Using one static bitmap per clip guarantees low overhead during re-encoding.
     */
    @UnstableApi
    fun createStaticBitmapOverlay(bitmap: Bitmap): BitmapOverlay {
        return BitmapOverlay.createStaticBitmapOverlay(bitmap)
    }
}
