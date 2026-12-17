package com.example.data.photo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.photo.PhotoColorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt

sealed interface PhotoDecodeResult {
    data class Success(
        val previewBitmap: Bitmap,
        val rawWidth: Int,
        val rawHeight: Int,
        val orientedSourceWidth: Int,
        val orientedSourceHeight: Int,
        val mimeType: String,
    ) : PhotoDecodeResult

    data class UnsupportedFormat(val mimeType: String) : PhotoDecodeResult
    data class InvalidImage(val reason: String) : PhotoDecodeResult
}

sealed interface PhotoExportResult {
    data class Success(
        val outputUri: String,
        val outputDisplayName: String,
        val outputWidth: Int,
        val outputHeight: Int,
        val bytesWritten: Long,
        val format: PhotoExportFormat,
    ) : PhotoExportResult

    data class InsufficientStorage(
        val availableMb: Long,
        val requiredMb: Long,
    ) : PhotoExportResult

    data class Failure(val reason: String) : PhotoExportResult
}

/**
 * Memory-safe Android bitmap decoder, non-destructive preview/export renderer,
 * and verified MediaStore / SAF exporter optimized for 6GB Pixel-class devices.
 */
class PhotoProcessingEngine(
    private val context: Context,
) {
    private val supportedDecodeMimes = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/heic",
        "image/heif",
    )

    suspend fun loadPreviewBitmap(
        uriString: String,
        maxPreviewDimension: Int = 1440,
    ): PhotoDecodeResult = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            val resolvedMime = context.contentResolver.getType(uri)?.lowercase()
            if (resolvedMime != null && resolvedMime != "image/*" && resolvedMime !in supportedDecodeMimes) {
                return@withContext PhotoDecodeResult.UnsupportedFormat(resolvedMime)
            }

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openUriStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return@withContext PhotoDecodeResult.InvalidImage("Unable to open image stream.")

            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            val detectedMime = boundsOpts.outMimeType?.lowercase() ?: resolvedMime ?: "unknown"
            if (rawW <= 0 || rawH <= 0) {
                return@withContext PhotoDecodeResult.InvalidImage("File does not contain valid image dimensions.")
            }
            if (detectedMime != "unknown" && detectedMime !in supportedDecodeMimes) {
                return@withContext PhotoDecodeResult.UnsupportedFormat(detectedMime)
            }

            val exifOrientation = readExifOrientation(uri)
            val swapsAxes = exifSwapsAxes(exifOrientation)
            val orientedW = if (swapsAxes) rawH else rawW
            val orientedH = if (swapsAxes) rawW else rawH

            val inSampleSize = PhotoColorMath.calculateInSampleSize(
                srcWidth = rawW,
                srcHeight = rawH,
                reqMaxDimension = maxPreviewDimension,
            )

            val decodeOpts = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val decoded = openUriStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext PhotoDecodeResult.InvalidImage("Image decoding returned no bitmap.")

            val upright = applyExifOrientation(decoded, exifOrientation)
            if (upright !== decoded) {
                decoded.recycle()
            }

            PhotoDecodeResult.Success(
                previewBitmap = upright,
                rawWidth = rawW,
                rawHeight = rawH,
                orientedSourceWidth = orientedW,
                orientedSourceHeight = orientedH,
                mimeType = detectedMime,
            )
        }.getOrElse { error ->
            if (error is OutOfMemoryError) {
                PhotoDecodeResult.InvalidImage("Image exceeds available memory even after downsampling.")
            } else {
                PhotoDecodeResult.InvalidImage(error.localizedMessage ?: "Failed to decode photo.")
            }
        }
    }

    /**
     * Renders a preview bitmap sized proportionally from [basePreviewBitmap] so UI scrubbing
     * stays responsive and never allocates full-resolution copies per edit operation.
     */
    suspend fun renderPreviewBitmap(
        basePreviewBitmap: Bitmap,
        state: PhotoEditState,
        applyCrop: Boolean,
        maxRenderDimension: Int = 1440,
    ): Bitmap = withContext(Dispatchers.Default) {
        val effectiveState = if (applyCrop) {
            state
        } else {
            state.copy(
                cropRect = com.example.domain.model.NormalizedCropRect(),
                resizeWidth = null,
                resizeHeight = null,
            )
        }

        val (targetBaseW, targetBaseH) = PhotoColorMath.computeTargetOutputDimensions(
            sourceWidth = basePreviewBitmap.width,
            sourceHeight = basePreviewBitmap.height,
            state = effectiveState.copy(resizeWidth = null, resizeHeight = null),
        )

        // When user sets a resize target, preserve resize aspect ratio if it differs cleanly from crop
        val resizeAspectAdjusted = if (applyCrop && (effectiveState.resizeWidth != null || effectiveState.resizeHeight != null)) {
            val (finalW, finalH) = PhotoColorMath.computeTargetOutputDimensions(
                sourceWidth = effectiveState.sourceWidth.takeIf { it > 0 } ?: basePreviewBitmap.width,
                sourceHeight = effectiveState.sourceHeight.takeIf { it > 0 } ?: basePreviewBitmap.height,
                state = effectiveState,
            )
            fitWithinMax(finalW, finalH, maxRenderDimension)
        } else {
            fitWithinMax(targetBaseW, targetBaseH, maxRenderDimension)
        }

        renderBitmapSinglePass(
            sourceBitmap = basePreviewBitmap,
            state = effectiveState,
            outputWidth = resizeAspectAdjusted.first,
            outputHeight = resizeAspectAdjusted.second,
        )
    }

    suspend fun exportToMediaStore(
        state: PhotoEditState,
        format: PhotoExportFormat,
        quality: Int,
        outputFileName: String,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        val sourceUri = state.sourceUri
            ?: return@withContext PhotoExportResult.Failure("No source photo selected.")

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext PhotoExportResult.Failure("Direct gallery save requires Android 10+. Use Save As to pick a folder.")
        }

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 24L)
        if (storageCheck != null) return@withContext storageCheck

        val (renderedBitmap, outW, outH) = prepareExportBitmap(
            sourceUri = sourceUri,
            state = state,
            onProgress = onProgress,
        ) ?: return@withContext PhotoExportResult.Failure("Could not decode or render source photo for export.")

        val resolver = context.contentResolver
        val cleanBaseName = outputFileName.trim()
            .ifBlank { "dauson_photo_${System.currentTimeMillis()}" }
            .removeSuffix(".${format.extension}")
        val displayName = "$cleanBaseName.${format.extension}"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Dauson Studio")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val insertedUri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: run {
            renderedBitmap.recycle()
            return@withContext PhotoExportResult.Failure("MediaStore refused creation of exported image entry.")
        }

        return@withContext try {
            onProgress(0.75f, "Encoding ${format.label} image...")
            val writtenBytes = resolver.openOutputStream(insertedUri)?.use { out ->
                compressBitmapAndCount(renderedBitmap, format, quality, out)
            } ?: -1L

            if (writtenBytes <= 0L) {
                resolver.delete(insertedUri, null, null)
                PhotoExportResult.Failure("Exported file was empty.")
            } else {
                onProgress(0.95f, "Finalizing gallery entry...")
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(insertedUri, finalizeValues, null, null)
                onProgress(1.0f, "Export verified")
                PhotoExportResult.Success(
                    outputUri = insertedUri.toString(),
                    outputDisplayName = displayName,
                    outputWidth = outW,
                    outputHeight = outH,
                    bytesWritten = writtenBytes,
                    format = format,
                )
            }
        } catch (oom: OutOfMemoryError) {
            runCatching { resolver.delete(insertedUri, null, null) }
            PhotoExportResult.Failure("Insufficient RAM during ${format.label} compression. Try a smaller resize dimension.")
        } catch (e: Exception) {
            runCatching { resolver.delete(insertedUri, null, null) }
            PhotoExportResult.Failure(e.localizedMessage ?: "Export failed while writing to gallery.")
        } finally {
            renderedBitmap.recycle()
        }
    }

    suspend fun exportToDocumentUri(
        state: PhotoEditState,
        targetUri: Uri,
        displayName: String,
        format: PhotoExportFormat,
        quality: Int,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        val sourceUri = state.sourceUri
            ?: return@withContext PhotoExportResult.Failure("No source photo selected.")

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 24L)
        if (storageCheck != null) return@withContext storageCheck

        val (renderedBitmap, outW, outH) = prepareExportBitmap(
            sourceUri = sourceUri,
            state = state,
            onProgress = onProgress,
        ) ?: return@withContext PhotoExportResult.Failure("Could not decode or render source photo for export.")

        return@withContext try {
            onProgress(0.75f, "Encoding ${format.label} image...")
            val writtenBytes = context.contentResolver.openOutputStream(targetUri, "w")?.use { out ->
                compressBitmapAndCount(renderedBitmap, format, quality, out)
            } ?: -1L

            if (writtenBytes <= 0L) {
                PhotoExportResult.Failure("Written output file contained 0 bytes.")
            } else {
                onProgress(0.95f, "Verifying saved file...")
                val readable = context.contentResolver.openInputStream(targetUri)?.use { input ->
                    input.read() != -1
                } ?: false
                if (!readable) {
                    PhotoExportResult.Failure("Could not verify saved file readability.")
                } else {
                    onProgress(1.0f, "Export verified")
                    PhotoExportResult.Success(
                        outputUri = targetUri.toString(),
                        outputDisplayName = displayName,
                        outputWidth = outW,
                        outputHeight = outH,
                        bytesWritten = writtenBytes,
                        format = format,
                    )
                }
            }
        } catch (oom: OutOfMemoryError) {
            PhotoExportResult.Failure("Insufficient memory during export. Try lowering resize dimensions.")
        } catch (e: Exception) {
            PhotoExportResult.Failure(e.localizedMessage ?: "Export failed while saving file.")
        } finally {
            renderedBitmap.recycle()
        }
    }

    /**
     * Also exposed for local/internal file export & unit verification cleanly.
     */
    suspend fun exportToLocalFile(
        state: PhotoEditState,
        outputFile: File,
        format: PhotoExportFormat,
        quality: Int,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        val sourceUri = state.sourceUri
            ?: return@withContext PhotoExportResult.Failure("No source photo selected.")

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 16L)
        if (storageCheck != null) return@withContext storageCheck

        val (renderedBitmap, outW, outH) = prepareExportBitmap(
            sourceUri = sourceUri,
            state = state,
            onProgress = onProgress,
        ) ?: return@withContext PhotoExportResult.Failure("Could not decode source image.")

        return@withContext try {
            outputFile.parentFile?.mkdirs()
            onProgress(0.75f, "Encoding ${format.label} file...")
            val bytes = outputFile.outputStream().use { out ->
                compressBitmapAndCount(renderedBitmap, format, quality, out)
            }
            if (bytes <= 0L || !outputFile.exists() || outputFile.length() <= 0L) {
                outputFile.delete()
                PhotoExportResult.Failure("Output file was empty after compression.")
            } else {
                onProgress(1.0f, "Export verified")
                PhotoExportResult.Success(
                    outputUri = Uri.fromFile(outputFile).toString(),
                    outputDisplayName = outputFile.name,
                    outputWidth = outW,
                    outputHeight = outH,
                    bytesWritten = outputFile.length(),
                    format = format,
                )
            }
        } catch (e: Exception) {
            outputFile.delete()
            PhotoExportResult.Failure(e.localizedMessage ?: "Export failed.")
        } finally {
            renderedBitmap.recycle()
        }
    }

    private fun prepareExportBitmap(
        sourceUri: String,
        state: PhotoEditState,
        onProgress: (Float, String) -> Unit,
    ): Triple<Bitmap, Int, Int>? {
        onProgress(0.15f, "Decoding source photo...")
        val uri = Uri.parse(sourceUri)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: return null

        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        val exifOrientation = readExifOrientation(uri)
        val swapsAxes = exifSwapsAxes(exifOrientation)
        val orientedW = if (swapsAxes) rawH else rawW
        val orientedH = if (swapsAxes) rawW else rawH

        val (targetOutW, targetOutH) = PhotoColorMath.computeTargetOutputDimensions(
            sourceWidth = orientedW,
            sourceHeight = orientedH,
            state = state,
        )
        // Guard against extreme 48MP/108MP allocations on 6GB RAM devices
        val cappedOut = fitWithinMax(targetOutW, targetOutH, MAX_EXPORT_DIMENSION)
        val sampleTarget = maxOf(cappedOut.first, cappedOut.second, 2048).coerceAtMost(MAX_EXPORT_DIMENSION)
        val inSampleSize = PhotoColorMath.calculateInSampleSize(rawW, rawH, sampleTarget)

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openUriStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val upright = applyExifOrientation(decoded, exifOrientation)
        if (upright !== decoded) decoded.recycle()

        onProgress(0.45f, "Applying crop, transform & color adjustments...")
        val rendered = try {
            renderBitmapSinglePass(
                sourceBitmap = upright,
                state = state,
                outputWidth = cappedOut.first,
                outputHeight = cappedOut.second,
            )
        } finally {
            upright.recycle()
        }
        return Triple(rendered, cappedOut.first, cappedOut.second)
    }

    internal fun renderBitmapSinglePass(
        sourceBitmap: Bitmap,
        state: PhotoEditState,
        outputWidth: Int,
        outputHeight: Int,
    ): Bitmap {
        val safeW = outputWidth.coerceIn(1, MAX_EXPORT_DIMENSION)
        val safeH = outputHeight.coerceIn(1, MAX_EXPORT_DIMENSION)
        val output = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val srcW = sourceBitmap.width.toFloat()
        val srcH = sourceBitmap.height.toFloat()
        val (orientedWInt, orientedHInt) = PhotoColorMath.computeOrientedDimensions(
            sourceWidth = sourceBitmap.width,
            sourceHeight = sourceBitmap.height,
            rotationQuarterTurns = state.rotationQuarterTurns,
        )
        val orientedW = orientedWInt.toFloat()
        val orientedH = orientedHInt.toFloat()

        val matrix = Matrix().apply {
            postTranslate(-srcW / 2f, -srcH / 2f)
            val normalizedTurns = ((state.rotationQuarterTurns % 4) + 4) % 4
            if (normalizedTurns != 0) {
                postRotate(normalizedTurns * 90f)
            }
            if (state.flipHorizontal) {
                postScale(-1f, 1f)
            }
            if (kotlin.math.abs(state.straightenDegrees) > 0.05f) {
                postRotate(state.straightenDegrees)
                val coverScale = PhotoColorMath.straightenCoverScale(orientedW, orientedH, state.straightenDegrees)
                postScale(coverScale, coverScale)
            }
            postTranslate(orientedW / 2f, orientedH / 2f)

            val cropLeftPx = state.cropRect.left * orientedW
            val cropTopPx = state.cropRect.top * orientedH
            val cropW = (state.cropRect.widthFraction * orientedW).coerceAtLeast(1f)
            val cropH = (state.cropRect.heightFraction * orientedH).coerceAtLeast(1f)
            postTranslate(-cropLeftPx, -cropTopPx)
            postScale(safeW / cropW, safeH / cropH)
        }

        val colorMatrix = ColorMatrix(PhotoColorMath.buildColorMatrix(state))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(colorMatrix)
        }

        canvas.drawBitmap(sourceBitmap, matrix, paint)
        return output
    }

    private fun compressBitmapAndCount(
        bitmap: Bitmap,
        format: PhotoExportFormat,
        quality: Int,
        outputStream: OutputStream,
    ): Long {
        val clampedQuality = quality.coerceIn(10, 100)
        val compressFormat = when (format) {
            PhotoExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
            PhotoExportFormat.PNG -> Bitmap.CompressFormat.PNG
            PhotoExportFormat.WEBP -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }
        }
        val counter = CountingOutputStream(outputStream)
        val ok = bitmap.compress(compressFormat, clampedQuality, counter)
        counter.flush()
        return if (ok) counter.bytesWritten else -1L
    }

    private fun checkStorageHeadroom(estimatedRequiredMb: Long): PhotoExportResult.InsufficientStorage? {
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull() ?: return null
        val availMb = stat.availableBytes / (1024L * 1024L)
        return if (availMb < estimatedRequiredMb) {
            PhotoExportResult.InsufficientStorage(availableMb = availMb, requiredMb = estimatedRequiredMb)
        } else {
            null
        }
    }

    private fun openUriStream(uri: Uri): InputStream? =
        if (uri.scheme == "file") {
            uri.path?.let { path -> File(path).takeIf { it.exists() }?.inputStream() }
        } else {
            context.contentResolver.openInputStream(uri)
        }

    private fun readExifOrientation(uri: Uri): Int = runCatching {
        openUriStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun exifSwapsAxes(orientation: Int): Boolean = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE -> true
        else -> false
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun fitWithinMax(w: Int, h: Int, maxDim: Int): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 1 to 1
        val largest = maxOf(w, h)
        if (largest <= maxDim) return w to h
        val scale = maxDim.toFloat() / largest.toFloat()
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    private class CountingOutputStream(
        private val delegate: OutputStream,
    ) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten += 1
        }

        override fun write(b: ByteArray) {
            delegate.write(b)
            bytesWritten += b.size
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() {
            delegate.flush()
        }
    }

    companion object {
        const val MAX_EXPORT_DIMENSION = 4096
    }
}
