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
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.example.domain.model.PhotoBlurMode
import com.example.domain.model.PhotoBlurState
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoWatermarkType
import com.example.domain.model.RedEyeCorrection
import com.example.domain.photo.PhotoColorMath
import com.example.domain.photo.PhotoPixelEffects
import com.example.domain.photo.PhotoRetouchEffects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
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
        val resolvedUriString: String,
    ) : PhotoDecodeResult

    data class UnsupportedFormat(val mimeType: String) : PhotoDecodeResult
    data class InvalidImage(
        val reason: String,
        val isMissingOrRevoked: Boolean = false,
    ) : PhotoDecodeResult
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
        fallbackUriString: String? = null,
    ): PhotoDecodeResult = withContext(Dispatchers.IO) {
        val candidates = listOfNotNull(uriString, fallbackUriString).distinct()
        var lastFailure: PhotoDecodeResult = PhotoDecodeResult.InvalidImage(
            reason = "No image source specified.",
            isMissingOrRevoked = true,
        )
        for (candidate in candidates) {
            val result = loadSingleSourcePreview(candidate, maxPreviewDimension)
            if (result is PhotoDecodeResult.Success) return@withContext result
            lastFailure = result
        }
        lastFailure
    }

    private fun loadSingleSourcePreview(
        uriString: String,
        maxPreviewDimension: Int,
    ): PhotoDecodeResult {
        return try {
            val uri = parseFlexibleUri(uriString)
            val resolvedMime = runCatching { context.contentResolver.getType(uri)?.lowercase() }.getOrNull()
            if (resolvedMime != null &&
                resolvedMime != "image/*" &&
                resolvedMime != "application/octet-stream" &&
                resolvedMime !in supportedDecodeMimes
            ) {
                return PhotoDecodeResult.UnsupportedFormat(resolvedMime)
            }

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val openedBounds = openReadableStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
                true
            } ?: false

            if (!openedBounds) {
                return PhotoDecodeResult.InvalidImage(
                    reason = "Unable to open image stream. The file may have been moved or permission expired.",
                    isMissingOrRevoked = true,
                )
            }

            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            val detectedMime = boundsOpts.outMimeType?.lowercase() ?: resolvedMime ?: "unknown"
            if (rawW <= 0 || rawH <= 0) {
                return PhotoDecodeResult.InvalidImage(
                    reason = "File is empty or does not contain valid image dimensions.",
                    isMissingOrRevoked = false,
                )
            }
            if (detectedMime != "unknown" && detectedMime !in supportedDecodeMimes) {
                return PhotoDecodeResult.UnsupportedFormat(detectedMime)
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

            val decoded = openReadableStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return PhotoDecodeResult.InvalidImage(
                reason = "Image decoding returned no bitmap.",
                isMissingOrRevoked = false,
            )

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
                resolvedUriString = uriString,
            )
        } catch (sec: SecurityException) {
            PhotoDecodeResult.InvalidImage(
                reason = "Read permission for this photo expired or was denied. Relink the photo to continue.",
                isMissingOrRevoked = true,
            )
        } catch (fnf: FileNotFoundException) {
            PhotoDecodeResult.InvalidImage(
                reason = "Source photo file was not found. Relink or import another photo.",
                isMissingOrRevoked = true,
            )
        } catch (oom: OutOfMemoryError) {
            PhotoDecodeResult.InvalidImage(
                reason = "Image exceeds available memory even after downsampling.",
                isMissingOrRevoked = false,
            )
        } catch (error: Exception) {
            PhotoDecodeResult.InvalidImage(
                reason = error.localizedMessage ?: "Failed to decode photo.",
                isMissingOrRevoked = false,
            )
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
        applyColorFilter: Boolean = true,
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
            applyColorFilter = applyColorFilter,
        )
    }

    suspend fun exportToMediaStore(
        state: PhotoEditState,
        format: PhotoExportFormat,
        quality: Int,
        outputFileName: String,
        maxEdgePx: Int? = null,
        fallbackUriString: String? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        val sourceUri = state.sourceUri ?: fallbackUriString
            ?: return@withContext PhotoExportResult.Failure("No source photo selected.")

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext PhotoExportResult.Failure("Direct gallery save requires Android 10+. Use Save As to pick a folder.")
        }

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 24L)
        if (storageCheck != null) return@withContext storageCheck

        val (renderedBitmap, outW, outH) = prepareExportBitmap(
            sourceUri = sourceUri,
            fallbackUriString = fallbackUriString,
            state = state,
            maxEdgePx = maxEdgePx,
            onProgress = onProgress,
        ) ?: return@withContext PhotoExportResult.Failure("Could not decode or render source photo for export.")

        val resolver = context.contentResolver
        val displayName = "${sanitizeExportBaseName(outputFileName)}.${format.extension}"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Dauson Studio")
            put(MediaStore.Images.Media.WIDTH, outW)
            put(MediaStore.Images.Media.HEIGHT, outH)
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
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
                    put(MediaStore.Images.Media.SIZE, writtenBytes)
                }
                resolver.update(insertedUri, finalizeValues, null, null)

                val verified = openReadableStream(insertedUri)?.use { it.read() != -1 } ?: false
                if (!verified) {
                    runCatching { resolver.delete(insertedUri, null, null) }
                    PhotoExportResult.Failure("Exported gallery entry could not be verified.")
                } else {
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
            }
        } catch (oom: OutOfMemoryError) {
            runCatching { resolver.delete(insertedUri, null, null) }
            PhotoExportResult.Failure("Insufficient RAM during ${format.label} compression. Try a smaller export resolution.")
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
        maxEdgePx: Int? = null,
        fallbackUriString: String? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        val sourceUri = state.sourceUri ?: fallbackUriString
            ?: return@withContext PhotoExportResult.Failure("No source photo selected.")

        if (targetUri.toString() == sourceUri || targetUri.toString() == fallbackUriString) {
            return@withContext PhotoExportResult.Failure("Cannot overwrite the original imported photo. Choose a new destination file.")
        }

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 24L)
        if (storageCheck != null) return@withContext storageCheck

        val (renderedBitmap, outW, outH) = prepareExportBitmap(
            sourceUri = sourceUri,
            fallbackUriString = fallbackUriString,
            state = state,
            maxEdgePx = maxEdgePx,
            onProgress = onProgress,
        ) ?: return@withContext PhotoExportResult.Failure("Could not decode or render source photo for export.")

        return@withContext try {
            onProgress(0.75f, "Encoding ${format.label} image...")
            val writtenBytes = context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                compressBitmapAndCount(renderedBitmap, format, quality, out)
            } ?: context.contentResolver.openOutputStream(targetUri, "w")?.use { out ->
                compressBitmapAndCount(renderedBitmap, format, quality, out)
            } ?: -1L

            if (writtenBytes <= 0L) {
                PhotoExportResult.Failure("Written output file contained 0 bytes.")
            } else {
                onProgress(0.95f, "Verifying saved file...")
                val readable = openReadableStream(targetUri)?.use { input ->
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
            PhotoExportResult.Failure("Insufficient memory during export. Try lowering export resolution.")
        } catch (e: Exception) {
            PhotoExportResult.Failure(e.localizedMessage ?: "Export failed while saving file.")
        } finally {
            renderedBitmap.recycle()
        }
    }

    /**
     * Local/internal file export & unit verification cleanly.
     */
    suspend fun exportToLocalFile(
        state: PhotoEditState,
        outputFile: File,
        format: PhotoExportFormat,
        quality: Int,
        maxEdgePx: Int? = null,
        fallbackUriString: String? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): PhotoExportResult = withContext(Dispatchers.IO) {
        val sourceUri = state.sourceUri ?: fallbackUriString
            ?: return@withContext PhotoExportResult.Failure("No source photo selected.")

        val storageCheck = checkStorageHeadroom(estimatedRequiredMb = 16L)
        if (storageCheck != null) return@withContext storageCheck

        val (renderedBitmap, outW, outH) = prepareExportBitmap(
            sourceUri = sourceUri,
            fallbackUriString = fallbackUriString,
            state = state,
            maxEdgePx = maxEdgePx,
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
        fallbackUriString: String?,
        state: PhotoEditState,
        maxEdgePx: Int?,
        onProgress: (Float, String) -> Unit,
    ): Triple<Bitmap, Int, Int>? {
        onProgress(0.15f, "Decoding source photo...")
        val candidates = listOfNotNull(sourceUri, fallbackUriString).distinct()

        for (candidate in candidates) {
            val uri = parseFlexibleUri(candidate)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsRead = runCatching {
                openReadableStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                    true
                } ?: false
            }.getOrDefault(false)

            if (!boundsRead) continue
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) continue

            val exifOrientation = readExifOrientation(uri)
            val swapsAxes = exifSwapsAxes(exifOrientation)
            val orientedW = if (swapsAxes) rawH else rawW
            val orientedH = if (swapsAxes) rawW else rawH

            val (baseTargetW, baseTargetH) = PhotoColorMath.computeTargetOutputDimensions(
                sourceWidth = orientedW,
                sourceHeight = orientedH,
                state = state,
            )
            val (cappedExportW, cappedExportH) = PhotoColorMath.fitWithinMaxDimensions(
                width = baseTargetW,
                height = baseTargetH,
                maxEdgePx = maxEdgePx ?: MAX_EXPORT_DIMENSION,
            )
            val cappedOut = fitWithinMax(cappedExportW, cappedExportH, MAX_EXPORT_DIMENSION)
            val sampleTarget = maxOf(cappedOut.first, cappedOut.second, 2048).coerceAtMost(MAX_EXPORT_DIMENSION)
            val inSampleSize = PhotoColorMath.calculateInSampleSize(rawW, rawH, sampleTarget)

            val decodeOpts = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = runCatching {
                openReadableStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
            }.getOrNull() ?: continue

            val upright = applyExifOrientation(decoded, exifOrientation)
            if (upright !== decoded) decoded.recycle()

            val watermarkLogo = if (state.watermark.type == PhotoWatermarkType.IMAGE && !state.watermark.imageUri.isNullOrBlank()) {
                when (val wmRes = loadSingleSourcePreview(state.watermark.imageUri, 1024)) {
                    is PhotoDecodeResult.Success -> wmRes.previewBitmap
                    else -> null
                }
            } else {
                null
            }

            onProgress(0.45f, "Applying crop, transform & color adjustments...")
            val rendered = try {
                renderBitmapSinglePass(
                    sourceBitmap = upright,
                    state = state,
                    outputWidth = cappedOut.first,
                    outputHeight = cappedOut.second,
                    watermarkBitmap = watermarkLogo,
                )
            } finally {
                watermarkLogo?.recycle()
                upright.recycle()
            }
            return Triple(rendered, cappedOut.first, cappedOut.second)
        }
        return null
    }

    internal fun renderBitmapSinglePass(
        sourceBitmap: Bitmap,
        state: PhotoEditState,
        outputWidth: Int,
        outputHeight: Int,
        applyColorFilter: Boolean = true,
        watermarkBitmap: Bitmap? = null,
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
            if (state.flipVertical) {
                postScale(1f, -1f)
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

        val needsPixelEffects = state.hasPixelEffects
        val hasColorMatrix = applyColorFilter && state.hasColorMatrixAdjustments

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            if (hasColorMatrix && !needsPixelEffects) {
                colorFilter = ColorMatrixColorFilter(ColorMatrix(PhotoColorMath.buildColorMatrix(state)))
            }
        }

        canvas.drawBitmap(sourceBitmap, matrix, paint)

        if (needsPixelEffects) {
            if (state.hasRedEye) {
                applyRedEyeToBitmap(output, state.redEyeCorrections)
            }
            applyPixelEffectsWithStrips(
                sourceBitmap = output,
                targetBitmap = output,
                state = state,
                colorMatrix = if (hasColorMatrix) PhotoColorMath.buildColorMatrix(state) else null,
            )
            if (state.hasBlur) {
                applyBlurToBitmap(output, state.blur)
            }
        }

        if (applyColorFilter && state.hasActiveVignette) {
            applyVignetteToCanvas(canvas, safeW.toFloat(), safeH.toFloat(), state)
        }

        if (applyColorFilter && state.hasOverlays) {
            PhotoOverlayRenderer.drawAllOverlays(
                canvas = canvas,
                width = safeW.toFloat(),
                height = safeH.toFloat(),
                state = state,
                watermarkBitmap = watermarkBitmap,
            )
        }
        return output
    }

    /**
     * Renders Red-Eye Removal, Highlights/Shadows, Clarity, Sharpness, HSL, Grain, and Blur
     * from [sourceBitmap] into [targetBitmap] using minimal temporary buffers.
     */
    suspend fun renderPixelEffectsInto(
        sourceBitmap: Bitmap,
        targetBitmap: Bitmap,
        state: PhotoEditState,
    ) = withContext(Dispatchers.Default) {
        if (sourceBitmap !== targetBitmap) {
            Canvas(targetBitmap).drawBitmap(sourceBitmap, 0f, 0f, null)
        }
        if (state.hasRedEye) {
            applyRedEyeToBitmap(targetBitmap, state.redEyeCorrections)
        }
        applyPixelEffectsWithStrips(
            sourceBitmap = targetBitmap,
            targetBitmap = targetBitmap,
            state = state,
            colorMatrix = null,
        )
        if (state.hasBlur) {
            applyBlurToBitmap(targetBitmap, state.blur)
        }
    }

    private fun applyRedEyeToBitmap(
        bitmap: Bitmap,
        corrections: List<RedEyeCorrection>,
    ) {
        if (corrections.isEmpty() || bitmap.isRecycled) return
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return
        for (corr in corrections) {
            val box = PhotoRetouchEffects.computeRedEyeBoundingBox(w, h, corr) ?: continue
            val left = box[0]
            val top = box[1]
            val boxW = box[2]
            val boxH = box[3]
            if (boxW <= 0 || boxH <= 0) continue
            val localPixels = IntArray(boxW * boxH)
            bitmap.getPixels(localPixels, 0, boxW, left, top, boxW, boxH)
            val localCorr = corr.copy(
                x = ((corr.x.coerceIn(0f, 1f) * (w - 1).coerceAtLeast(1)) - left) / (boxW - 1).coerceAtLeast(1).toFloat(),
                y = ((corr.y.coerceIn(0f, 1f) * (h - 1).coerceAtLeast(1)) - top) / (boxH - 1).coerceAtLeast(1).toFloat(),
                radiusFraction = (corr.radiusFraction * kotlin.math.min(w, h).toFloat()) / kotlin.math.min(boxW, boxH).coerceAtLeast(1).toFloat(),
            )
            PhotoRetouchEffects.applyRedEyeToPixels(localPixels, boxW, boxH, listOf(localCorr))
            bitmap.setPixels(localPixels, 0, boxW, left, top, boxW, boxH)
        }
    }

    private fun applyBlurToBitmap(
        targetBitmap: Bitmap,
        blur: PhotoBlurState,
    ) {
        if (!blur.isActive || targetBitmap.isRecycled) return
        val width = targetBitmap.width
        val height = targetBitmap.height
        if (width <= 1 || height <= 1) return

        val maxEdge = maxOf(width, height)
        val targetWorkMax = maxEdge.coerceAtMost(420)
        val scale = targetWorkMax.toFloat() / maxEdge.toFloat()
        val workW = (width * scale).roundToInt().coerceIn(2, width)
        val workH = (height * scale).roundToInt().coerceIn(2, height)

        val workBitmap = Bitmap.createScaledBitmap(targetBitmap, workW, workH, true)
        val maskBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888)
        try {
            val workPixels = IntArray(workW * workH)
            workBitmap.getPixels(workPixels, 0, workW, 0, 0, workW, workH)
            val radius = PhotoRetouchEffects.computeBlurRadius(blur.intensity, maxOf(workW, workH))
            PhotoRetouchEffects.boxBlurArgbInPlace(workPixels, workW, workH, radius, iterations = 2)
            workBitmap.setPixels(workPixels, 0, workW, 0, 0, workW, workH)

            val maskCanvas = Canvas(maskBitmap)
            if (blur.mode == PhotoBlurMode.BACKGROUND) {
                maskCanvas.drawColor(android.graphics.Color.WHITE)
                val ( _, outerR, innerStop) = PhotoRetouchEffects.computeBackgroundBlurGradientStops(
                    workW.toFloat(),
                    workH.toFloat(),
                    blur.focusRadius,
                )
                val fx = blur.focusX.coerceIn(0f, 1f) * workW
                val fy = blur.focusY.coerceIn(0f, 1f) * workH
                val dstOutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    shader = RadialGradient(
                        fx,
                        fy,
                        outerR,
                        intArrayOf(
                            android.graphics.Color.WHITE,
                            android.graphics.Color.WHITE,
                            android.graphics.Color.TRANSPARENT,
                        ),
                        floatArrayOf(0f, innerStop, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                maskCanvas.drawCircle(fx, fy, outerR, dstOutPaint)
            }

            if (blur.strokes.isNotEmpty()) {
                val shortSide = kotlin.math.min(workW, workH).toFloat()
                val eraserMode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val path = Path()
                blur.strokes.forEach { stroke ->
                    if (stroke.points.isEmpty()) return@forEach
                    val diameter = (stroke.sizeFraction.coerceIn(0.01f, 0.35f) * shortSide).coerceAtLeast(2f)
                    strokePaint.strokeWidth = diameter
                    strokePaint.xfermode = if (stroke.isEraser) eraserMode else null
                    strokePaint.color = android.graphics.Color.WHITE
                    if (stroke.points.size == 1) {
                        val pt = stroke.points.first()
                        strokePaint.style = Paint.Style.FILL
                        maskCanvas.drawCircle(pt.x * workW, pt.y * workH, diameter * 0.5f, strokePaint)
                        strokePaint.style = Paint.Style.STROKE
                    } else {
                        path.reset()
                        val first = stroke.points.first()
                        path.moveTo(first.x * workW, first.y * workH)
                        for (i in 1 until stroke.points.size) {
                            val pt = stroke.points[i]
                            path.lineTo(pt.x * workW, pt.y * workH)
                        }
                        maskCanvas.drawPath(path, strokePaint)
                    }
                }
            }

            val dstRect = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val targetCanvas = Canvas(targetBitmap)
            val saveCount = targetCanvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            val filterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            targetCanvas.drawBitmap(workBitmap, null, dstRect, filterPaint)
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            targetCanvas.drawBitmap(maskBitmap, null, dstRect, maskPaint)
            targetCanvas.restoreToCount(saveCount)
        } finally {
            if (workBitmap !== targetBitmap && !workBitmap.isRecycled) workBitmap.recycle()
            if (!maskBitmap.isRecycled) maskBitmap.recycle()
        }
    }

    private fun applyPixelEffectsWithStrips(
        sourceBitmap: Bitmap,
        targetBitmap: Bitmap,
        state: PhotoEditState,
        colorMatrix: FloatArray?,
    ) {
        val width = sourceBitmap.width
        val height = sourceBitmap.height
        if (width <= 0 || height <= 0) return

        val applyTone = state.hasToneRecoveryAdjustments
        val applySharp = state.sharpness > 0.005f
        val applyClarity = kotlin.math.abs(state.clarity) > 0.005f
        val applyFilm = state.hasFilmEffects
        val applyHsl = state.hasHslAdjustments
        if (!applyTone && !applySharp && !applyClarity && !applyFilm && !applyHsl && colorMatrix == null) return

        val stripHeight = 64.coerceAtMost(height)
        val stripPixels = IntArray(width * stripHeight)

        // Extract compact 1-byte/pixel luminance plane only when Sharpness or Clarity needs neighbors.
        val luma = if (applySharp || applyClarity) {
            ByteArray(width * height).also { plane ->
                var y = 0
                while (y < height) {
                    val rows = (height - y).coerceAtMost(stripHeight)
                    sourceBitmap.getPixels(stripPixels, 0, width, 0, y, width, rows)
                    val baseIdx = y * width
                    val count = rows * width
                    for (i in 0 until count) {
                        val c = stripPixels[i]
                        val r = (c ushr 16) and 0xFF
                        val g = (c ushr 8) and 0xFF
                        val b = c and 0xFF
                        plane[baseIdx + i] = ((r * 77 + g * 150 + b * 29) shr 8).toByte()
                    }
                    y += rows
                }
            }
        } else {
            null
        }

        val blurLuma = if (applyClarity && luma != null) {
            PhotoPixelEffects.buildClarityBlurredLuma(luma, width, height)
        } else {
            null
        }

        val toneLut = if (applyTone) {
            PhotoPixelEffects.buildToneDeltaLut(state.highlights, state.shadows)
        } else {
            null
        }
        val sharpAmt = if (applySharp) state.sharpness.coerceIn(0f, 1f) * 1.4f else 0f
        val clarityAmt = if (applyClarity) state.clarity.coerceIn(-1f, 1f) * 0.9f else 0f
        val hslTables = if (applyHsl) PhotoPixelEffects.buildHslShiftTables(state.hslAdjustments) else null
        val grain = state.filmGrain.coerceIn(0f, 1f)
        val texture = state.filmTexture.coerceIn(0f, 1f)

        var y = 0
        while (y < height) {
            val rows = (height - y).coerceAtMost(stripHeight)
            sourceBitmap.getPixels(stripPixels, 0, width, 0, y, width, rows)
            PhotoPixelEffects.applyStripRows(
                stripPixels = stripPixels,
                width = width,
                height = height,
                startY = y,
                rowCount = rows,
                luma = luma,
                blurLuma = blurLuma,
                toneLut = toneLut,
                sharpAmt = sharpAmt,
                clarityAmt = clarityAmt,
                hslTables = hslTables,
                filmGrain = grain,
                filmTexture = texture,
                colorMatrix = colorMatrix,
            )
            targetBitmap.setPixels(stripPixels, 0, width, 0, y, width, rows)
            y += rows
        }
    }

    private fun applyVignetteToCanvas(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: PhotoEditState,
    ) {
        val params = PhotoPixelEffects.computeVignetteParams(
            width = width,
            height = height,
            intensity = state.vignetteIntensity,
            size = state.vignetteSize,
            softness = state.vignetteSoftness,
        ) ?: return

        val rgb = if (params.isDark) 0x000000 else 0xFFFFFF
        val edgeColor = ((params.alpha * 255f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        val shader = RadialGradient(
            params.centerX,
            params.centerY,
            params.radius,
            intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, edgeColor),
            floatArrayOf(0f, params.innerStop, params.outerStop),
            Shader.TileMode.CLAMP,
        )
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            this.shader = shader
        }
        canvas.drawRect(0f, 0f, width, height, vignettePaint)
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
                    if (clampedQuality >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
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

    private fun parseFlexibleUri(uriString: String): Uri {
        val trimmed = uriString.trim()
        return if (trimmed.startsWith("/")) {
            Uri.fromFile(File(trimmed))
        } else {
            Uri.parse(trimmed)
        }
    }

    private fun openReadableStream(uri: Uri): InputStream? {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file" || scheme.isNullOrBlank()) {
            val file = uri.path?.let { File(it) } ?: return null
            return if (file.exists() && file.canRead()) file.inputStream() else null
        }

        val resolver = context.contentResolver
        return resolver.openInputStream(uri)
            ?: runCatching { resolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()
    }

    private fun readExifOrientation(uri: Uri): Int = runCatching {
        val scheme = uri.scheme?.lowercase()
        if ((scheme == "file" || scheme.isNullOrBlank()) && !uri.path.isNullOrBlank()) {
            ExifInterface(uri.path!!).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } else {
            openReadableStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }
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

        fun sanitizeExportBaseName(rawName: String): String {
            val trimmed = rawName.trim()
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
            val withoutKnownExtension = trimmed.replace(
                Regex("""\.(jpe?g|png|webp|heic|heif)$""", RegexOption.IGNORE_CASE),
                "",
            )
            return withoutKnownExtension.ifBlank { "dauson_photo_${System.currentTimeMillis()}" }
        }
    }
}
