package com.example.data.photo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.model.PhotoCollageState
import com.example.domain.model.PhotoCreativeDefaults
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoWatermarkState
import com.example.domain.model.PhotoWatermarkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Memory-safe photo collage composer and exporter using native Android Canvas drawing.
 * Loads slots incrementally and recycles temporary full-export bitmaps immediately after drawing
 * to stay comfortably within Google Pixel 6a / mid-range RAM budgets.
 */
class PhotoCollageRenderer(
    private val context: Context,
    private val photoEngine: PhotoProcessingEngine,
) {
    /**
     * Draws a collage synchronously from pre-decoded preview slot bitmaps.
     */
    fun drawCollageToCanvas(
        canvas: Canvas,
        width: Float,
        height: Float,
        collage: PhotoCollageState,
        slotBitmaps: Map<String, Bitmap>,
        watermark: PhotoWatermarkState? = null,
        watermarkBitmap: Bitmap? = null,
    ) {
        if (width <= 0f || height <= 0f) return
        canvas.drawColor(collage.backgroundColorArgb.toInt())

        val shortSide = min(width, height)
        val spacingPx = shortSide * collage.spacingFraction.coerceIn(0f, PhotoCreativeDefaults.MAX_COLLAGE_SPACING)
        val cornerPx = shortSide * collage.cornerRadiusFraction.coerceIn(0f, PhotoCreativeDefaults.MAX_COLLAGE_CORNER_RADIUS)
        val cells = PhotoCreativeDefaults.layoutCells(collage.layout)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            style = Paint.Style.FILL
        }

        cells.forEachIndexed { index, cell ->
            val pxRect = PhotoCreativeDefaults.computeCellPixelRect(width, height, cell, spacingPx)
            val destRect = RectF(pxRect.left, pxRect.top, pxRect.right, pxRect.bottom)
            val slot = collage.slots.getOrNull(index)
            val bmp = slot?.let { slotBitmaps[it.id] }?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }

            canvas.save()
            if (cornerPx > 0.5f) {
                val clipPath = Path().apply {
                    addRoundRect(destRect, cornerPx, cornerPx, Path.Direction.CW)
                }
                canvas.clipPath(clipPath)
            } else {
                canvas.clipRect(destRect)
            }

            if (bmp != null && slot != null) {
                val dstW = destRect.width()
                val dstH = destRect.height()
                val scale = max(dstW / bmp.width.toFloat(), dstH / bmp.height.toFloat()) * slot.zoom.coerceIn(1f, 3f)
                val drawW = bmp.width * scale
                val drawH = bmp.height * scale
                val maxPanX = ((drawW - dstW) / 2f).coerceAtLeast(0f)
                val maxPanY = ((drawH - dstH) / 2f).coerceAtLeast(0f)
                val cx = destRect.centerX() + slot.panX.coerceIn(-1f, 1f) * maxPanX
                val cy = destRect.centerY() + slot.panY.coerceIn(-1f, 1f) * maxPanY
                val drawRect = RectF(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f)
                canvas.drawBitmap(bmp, null, drawRect, paint)
            } else {
                canvas.drawRect(destRect, placeholderPaint)
            }
            canvas.restore()
        }

        if (collage.applyWatermark && watermark != null && watermark.isActive) {
            PhotoOverlayRenderer.drawWatermark(canvas, width, height, watermark, watermarkBitmap)
        }
    }

    suspend fun decodePreviewSlotBitmap(uriString: String, maxDimension: Int = 512): Bitmap? =
        withContext(Dispatchers.IO) {
            when (val res = photoEngine.loadPreviewBitmap(uriString, maxDimension)) {
                is PhotoDecodeResult.Success -> res.previewBitmap
                else -> null
            }
        }

    suspend fun exportCollageToLocalFile(
        collage: PhotoCollageState,
        watermark: PhotoWatermarkState,
        outputFile: File,
        format: PhotoExportFormat,
        quality: Int,
        outputEdgePx: Int = 1800,
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        if (!collage.hasEnoughPhotos) {
            return@withContext PhotoExportResult.Failure("Select at least 2 photos to export a collage.")
        }
        val rendered = renderCollageForExport(collage, watermark, outputEdgePx)
            ?: return@withContext PhotoExportResult.Failure("Could not compose collage bitmap.")
        return@withContext try {
            outputFile.parentFile?.mkdirs()
            val compressFormat = compressFormatFor(format, quality)
            val ok = outputFile.outputStream().use { out ->
                rendered.compress(compressFormat, quality.coerceIn(10, 100), out)
            }
            if (!ok || !outputFile.exists() || outputFile.length() <= 0L) {
                outputFile.delete()
                PhotoExportResult.Failure("Collage output file was empty.")
            } else {
                PhotoExportResult.Success(
                    outputUri = Uri.fromFile(outputFile).toString(),
                    outputDisplayName = outputFile.name,
                    outputWidth = rendered.width,
                    outputHeight = rendered.height,
                    bytesWritten = outputFile.length(),
                    format = format,
                )
            }
        } catch (e: Exception) {
            outputFile.delete()
            PhotoExportResult.Failure(e.localizedMessage ?: "Collage export failed.")
        } finally {
            rendered.recycle()
        }
    }

    suspend fun exportCollageToMediaStore(
        collage: PhotoCollageState,
        watermark: PhotoWatermarkState,
        fileName: String,
        format: PhotoExportFormat,
        quality: Int,
        outputEdgePx: Int = 1800,
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        if (!collage.hasEnoughPhotos) {
            return@withContext PhotoExportResult.Failure("Select at least 2 photos to export a collage.")
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext PhotoExportResult.Failure("Direct gallery save requires Android 10+.")
        }
        val rendered = renderCollageForExport(collage, watermark, outputEdgePx)
            ?: return@withContext PhotoExportResult.Failure("Could not compose collage bitmap.")

        val resolver = context.contentResolver
        val displayName = "${PhotoProcessingEngine.sanitizeExportBaseName(fileName)}.${format.extension}"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Dauson Studio")
            put(MediaStore.Images.Media.WIDTH, rendered.width)
            put(MediaStore.Images.Media.HEIGHT, rendered.height)
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val insertedUri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: run {
            rendered.recycle()
            return@withContext PhotoExportResult.Failure("MediaStore refused creation of collage entry.")
        }
        return@withContext try {
            val ok = resolver.openOutputStream(insertedUri)?.use { out ->
                rendered.compress(compressFormatFor(format, quality), quality.coerceIn(10, 100), out)
            } ?: false
            if (!ok) {
                resolver.delete(insertedUri, null, null)
                PhotoExportResult.Failure("Failed to compress collage image.")
            } else {
                resolver.update(
                    insertedUri,
                    ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                    null,
                    null,
                )
                PhotoExportResult.Success(
                    outputUri = insertedUri.toString(),
                    outputDisplayName = displayName,
                    outputWidth = rendered.width,
                    outputHeight = rendered.height,
                    bytesWritten = 1L,
                    format = format,
                )
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(insertedUri, null, null) }
            PhotoExportResult.Failure(e.localizedMessage ?: "Collage export failed.")
        } finally {
            rendered.recycle()
        }
    }

    private suspend fun renderCollageForExport(
        collage: PhotoCollageState,
        watermark: PhotoWatermarkState,
        outputEdgePx: Int,
    ): Bitmap? {
        val safeEdge = outputEdgePx.coerceIn(512, 2400)
        val outBitmap = runCatching {
            Bitmap.createBitmap(safeEdge, safeEdge, Bitmap.Config.ARGB_8888)
        }.getOrNull() ?: return null
        val canvas = Canvas(outBitmap)
        canvas.drawColor(collage.backgroundColorArgb.toInt())

        val spacingPx = safeEdge * collage.spacingFraction.coerceIn(0f, PhotoCreativeDefaults.MAX_COLLAGE_SPACING)
        val cornerPx = safeEdge * collage.cornerRadiusFraction.coerceIn(0f, PhotoCreativeDefaults.MAX_COLLAGE_CORNER_RADIUS)
        val cells = PhotoCreativeDefaults.layoutCells(collage.layout)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val slotDecodeMax = (safeEdge * 0.65f).toInt().coerceIn(512, 1280)

        // Decode & draw one slot at a time, recycling immediately so peak RAM stays minimal.
        cells.forEachIndexed { index, cell ->
            val slot = collage.slots.getOrNull(index) ?: return@forEachIndexed
            val decoded = when (val res = photoEngine.loadPreviewBitmap(slot.uriString, slotDecodeMax)) {
                is PhotoDecodeResult.Success -> res.previewBitmap
                else -> null
            } ?: return@forEachIndexed

            try {
                val pxRect = PhotoCreativeDefaults.computeCellPixelRect(
                    safeEdge.toFloat(),
                    safeEdge.toFloat(),
                    cell,
                    spacingPx,
                )
                val destRect = RectF(pxRect.left, pxRect.top, pxRect.right, pxRect.bottom)
                canvas.save()
                if (cornerPx > 0.5f) {
                    val clipPath = Path().apply { addRoundRect(destRect, cornerPx, cornerPx, Path.Direction.CW) }
                    canvas.clipPath(clipPath)
                } else {
                    canvas.clipRect(destRect)
                }
                val dstW = destRect.width()
                val dstH = destRect.height()
                val scale = max(dstW / decoded.width.toFloat(), dstH / decoded.height.toFloat()) * slot.zoom.coerceIn(1f, 3f)
                val drawW = decoded.width * scale
                val drawH = decoded.height * scale
                val maxPanX = ((drawW - dstW) / 2f).coerceAtLeast(0f)
                val maxPanY = ((drawH - dstH) / 2f).coerceAtLeast(0f)
                val cx = destRect.centerX() + slot.panX.coerceIn(-1f, 1f) * maxPanX
                val cy = destRect.centerY() + slot.panY.coerceIn(-1f, 1f) * maxPanY
                canvas.drawBitmap(decoded, null, RectF(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f), paint)
                canvas.restore()
            } finally {
                decoded.recycle()
            }
        }

        if (collage.applyWatermark && watermark.isActive) {
            val wmBmp = if (watermark.type == PhotoWatermarkType.IMAGE && !watermark.imageUri.isNullOrBlank()) {
                when (val res = photoEngine.loadPreviewBitmap(watermark.imageUri, 1024)) {
                    is PhotoDecodeResult.Success -> res.previewBitmap
                    else -> null
                }
            } else {
                null
            }
            try {
                PhotoOverlayRenderer.drawWatermark(canvas, safeEdge.toFloat(), safeEdge.toFloat(), watermark, wmBmp)
            } finally {
                wmBmp?.recycle()
            }
        }

        return outBitmap
    }

    private fun compressFormatFor(format: PhotoExportFormat, quality: Int): Bitmap.CompressFormat = when (format) {
        PhotoExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
        PhotoExportFormat.PNG -> Bitmap.CompressFormat.PNG
        PhotoExportFormat.WEBP -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (quality >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
        }
    }
}
