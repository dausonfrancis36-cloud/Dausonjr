package com.example.domain.photo

import com.example.domain.model.CropAspectPreset
import com.example.domain.model.NormalizedCropRect
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoFilterPreset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure Kotlin image processing math (4x5 RGBA color matrix, crop normalization, resize sizing,
 * and subsampling calculation). Framework-free so every calculation is directly unit-testable on JVM.
 */
object PhotoColorMath {

    private const val MIN_CROP_SIZE = 0.0625f
    const val MIN_EXPORT_DIMENSION = 16
    const val MAX_EXPORT_DIMENSION = 4096

    fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        reqMaxDimension: Int,
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || reqMaxDimension <= 0) return 1
        var inSampleSize = 1
        val maxSide = maxOf(srcWidth, srcHeight)
        while ((maxSide / inSampleSize) > reqMaxDimension * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun clampCropRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        aspectPreset: CropAspectPreset = CropAspectPreset.FREE,
    ): NormalizedCropRect {
        val safeLeft = left.coerceIn(0f, 1f - MIN_CROP_SIZE)
        val safeTop = top.coerceIn(0f, 1f - MIN_CROP_SIZE)
        val safeRight = right.coerceIn(safeLeft + MIN_CROP_SIZE, 1f)
        val safeBottom = bottom.coerceIn(safeTop + MIN_CROP_SIZE, 1f)
        return NormalizedCropRect(
            left = safeLeft,
            top = safeTop,
            right = safeRight,
            bottom = safeBottom,
            aspectPreset = aspectPreset,
        )
    }

    fun applyAspectPresetCrop(
        preset: CropAspectPreset,
        orientedWidth: Int,
        orientedHeight: Int,
    ): NormalizedCropRect {
        val targetRatio = preset.ratio ?: return NormalizedCropRect(aspectPreset = preset)
        if (orientedWidth <= 0 || orientedHeight <= 0) {
            return NormalizedCropRect(aspectPreset = preset)
        }
        val imageRatio = orientedWidth.toFloat() / orientedHeight.toFloat()
        return if (imageRatio > targetRatio) {
            // Image is wider than target aspect: shrink width
            val normW = (targetRatio / imageRatio).coerceIn(MIN_CROP_SIZE, 1f)
            val margin = (1f - normW) / 2f
            NormalizedCropRect(
                left = margin,
                top = 0f,
                right = 1f - margin,
                bottom = 1f,
                aspectPreset = preset,
            )
        } else {
            // Image is taller than target aspect: shrink height
            val normH = (imageRatio / targetRatio).coerceIn(MIN_CROP_SIZE, 1f)
            val margin = (1f - normH) / 2f
            NormalizedCropRect(
                left = 0f,
                top = margin,
                right = 1f,
                bottom = 1f - margin,
                aspectPreset = preset,
            )
        }
    }

    /**
     * Resizes [rect] from a corner anchor while respecting [NormalizedCropRect.aspectPreset].
     * [CropAspectPreset.FREE] resizes freely; [CropAspectPreset.ORIGINAL] locks to the oriented
     * image ratio; all other presets lock to their explicit aspect ratio.
     */
    fun resizeCropRectForCornerDrag(
        rect: NormalizedCropRect,
        dx: Float,
        dy: Float,
        dragLeft: Boolean,
        dragTop: Boolean,
        orientedWidth: Int,
        orientedHeight: Int,
    ): NormalizedCropRect {
        val rawLeft = if (dragLeft) rect.left + dx else rect.left
        val rawTop = if (dragTop) rect.top + dy else rect.top
        val rawRight = if (!dragLeft) rect.right + dx else rect.right
        val rawBottom = if (!dragTop) rect.bottom + dy else rect.bottom

        val imageRatio = if (orientedWidth > 0 && orientedHeight > 0) {
            orientedWidth.toFloat() / orientedHeight.toFloat()
        } else {
            1f
        }
        val targetRatio = when (rect.aspectPreset) {
            CropAspectPreset.FREE -> return clampCropRect(rawLeft, rawTop, rawRight, rawBottom, rect.aspectPreset)
            CropAspectPreset.ORIGINAL -> imageRatio
            else -> rect.aspectPreset.ratio ?: return clampCropRect(rawLeft, rawTop, rawRight, rawBottom, rect.aspectPreset)
        }

        // Convert target pixel aspect ratio into normalized (normW / normH) space.
        val normAspect = (targetRatio / imageRatio).coerceAtLeast(0.05f)
        val anchorX = if (dragLeft) rect.right else rect.left
        val anchorY = if (dragTop) rect.bottom else rect.top
        val maxW = (if (dragLeft) anchorX else 1f - anchorX).coerceAtLeast(MIN_CROP_SIZE)
        val maxH = (if (dragTop) anchorY else 1f - anchorY).coerceAtLeast(MIN_CROP_SIZE)

        val candidateW = (if (dragLeft) anchorX - rawLeft else rawRight - anchorX).coerceAtLeast(MIN_CROP_SIZE)
        val candidateH = (if (dragTop) anchorY - rawTop else rawBottom - anchorY).coerceAtLeast(MIN_CROP_SIZE)

        val useWidth = abs(dx) >= abs(dy)
        var newW = if (useWidth) candidateW else candidateH * normAspect
        var newH = newW / normAspect

        // Clamp within available bounds while preserving aspect ratio.
        val minW = maxOf(MIN_CROP_SIZE, MIN_CROP_SIZE * normAspect)
        val minH = maxOf(MIN_CROP_SIZE, MIN_CROP_SIZE / normAspect)
        if (newW < minW) {
            newW = minW
            newH = newW / normAspect
        }
        if (newH < minH) {
            newH = minH
            newW = newH * normAspect
        }
        if (newW > maxW) {
            newW = maxW
            newH = newW / normAspect
        }
        if (newH > maxH) {
            newH = maxH
            newW = newH * normAspect
        }

        val finalLeft = if (dragLeft) anchorX - newW else anchorX
        val finalRight = if (dragLeft) anchorX else anchorX + newW
        val finalTop = if (dragTop) anchorY - newH else anchorY
        val finalBottom = if (dragTop) anchorY else anchorY + newH

        return NormalizedCropRect(
            left = finalLeft.coerceIn(0f, 1f),
            top = finalTop.coerceIn(0f, 1f),
            right = finalRight.coerceIn(0f, 1f),
            bottom = finalBottom.coerceIn(0f, 1f),
            aspectPreset = rect.aspectPreset,
        )
    }

    fun computeOrientedDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        rotationQuarterTurns: Int,
    ): Pair<Int, Int> {
        val normalizedTurns = ((rotationQuarterTurns % 4) + 4) % 4
        return if (normalizedTurns % 2 == 1) {
            sourceHeight to sourceWidth
        } else {
            sourceWidth to sourceHeight
        }
    }

    fun computeCroppedDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        state: PhotoEditState,
    ): Pair<Int, Int> {
        if (sourceWidth <= 0 || sourceHeight <= 0) return 0 to 0
        val (orientedW, orientedH) = computeOrientedDimensions(
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            rotationQuarterTurns = state.rotationQuarterTurns,
        )
        val croppedW = (orientedW * state.cropRect.widthFraction).roundToInt().coerceAtLeast(1)
        val croppedH = (orientedH * state.cropRect.heightFraction).roundToInt().coerceAtLeast(1)
        return croppedW to croppedH
    }

    fun computeTargetOutputDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        state: PhotoEditState,
    ): Pair<Int, Int> {
        val (croppedW, croppedH) = computeCroppedDimensions(sourceWidth, sourceHeight, state)
        if (croppedW <= 0 || croppedH <= 0) return 0 to 0

        val reqW = state.resizeWidth?.takeIf { it > 0 }
        val reqH = state.resizeHeight?.takeIf { it > 0 }
        return when {
            reqW != null && reqH != null -> reqW.coerceIn(16, 8192) to reqH.coerceIn(16, 8192)
            reqW != null -> {
                val aspect = croppedH.toFloat() / croppedW.toFloat()
                val clampedW = reqW.coerceIn(16, 8192)
                clampedW to (clampedW * aspect).roundToInt().coerceAtLeast(16)
            }
            reqH != null -> {
                val aspect = croppedW.toFloat() / croppedH.toFloat()
                val clampedH = reqH.coerceIn(16, 8192)
                (clampedH * aspect).roundToInt().coerceAtLeast(16) to clampedH
            }
            else -> croppedW to croppedH
        }
    }

    fun fitWithinMaxDimensions(
        width: Int,
        height: Int,
        maxEdgePx: Int?,
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val cap = maxEdgePx?.takeIf { it > 0 } ?: return width to height
        val largest = maxOf(width, height)
        if (largest <= cap) return width to height
        val scale = cap.toFloat() / largest.toFloat()
        return (width * scale).roundToInt().coerceAtLeast(16) to (height * scale).roundToInt().coerceAtLeast(16)
    }

    /**
     * Estimates uncompressed ARGB_8888 bitmap allocation footprint in megabytes.
     */
    fun estimateArgbMemoryMb(width: Int, height: Int): Float {
        if (width <= 0 || height <= 0) return 0f
        return (width.toLong() * height.toLong() * 4L) / (1024f * 1024f)
    }

    /**
     * Validates user-entered resize dimensions to prevent invalid sizes or excessive memory usage.
     * Returns an error message string when invalid, or null when safe to apply.
     */
    fun validateResizeDimensions(
        width: Int?,
        height: Int?,
        minDimension: Int = MIN_EXPORT_DIMENSION,
        maxDimension: Int = MAX_EXPORT_DIMENSION,
    ): String? {
        if (width == null && height == null) return "Enter a valid width or height."
        if (width != null) {
            if (width < minDimension) return "Width must be at least ${minDimension}px."
            if (width > maxDimension) return "Width cannot exceed ${maxDimension}px to keep memory safe."
        }
        if (height != null) {
            if (height < minDimension) return "Height must be at least ${minDimension}px."
            if (height > maxDimension) return "Height cannot exceed ${maxDimension}px to keep memory safe."
        }
        return null
    }

    /**
     * Computes a 4x5 row-major RGBA ColorMatrix array combining:
     * 1. Contrast & Brightness
     * 2. Saturation
     * 3. Warmth & Tint color balance
     * 4. Filter Preset blended by [PhotoEditState.filterStrength]
     */
    fun buildColorMatrix(state: PhotoEditState): FloatArray {
        var matrix = identityMatrix()

        // 1. Saturation (standard luminance coefficients matching Android ColorMatrix)
        val sat = state.saturation.coerceIn(0f, 2.5f)
        if (abs(sat - 1f) > 0.001f) {
            matrix = multiplyMatrices(saturationMatrix(sat), matrix)
        }

        // 1b. Vibrance (neutral-preserving chroma boost weighted toward blues/greens to protect skin tones)
        val vib = state.vibrance.coerceIn(-1f, 1f)
        if (abs(vib) > 0.001f) {
            matrix = multiplyMatrices(vibranceMatrix(vib), matrix)
        }

        // 2. Contrast & Brightness
        val c = state.contrast.coerceIn(0.2f, 2.5f)
        val bOffset = state.brightness.coerceIn(-1f, 1f) * 160f
        val translate = 128f * (1f - c) + bOffset
        if (abs(c - 1f) > 0.001f || abs(bOffset) > 0.05f) {
            val bcMatrix = floatArrayOf(
                c, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            )
            matrix = multiplyMatrices(bcMatrix, matrix)
        }

        // 3. Basic Color Balance (Warmth & Tint)
        val warmth = state.warmth.coerceIn(-1f, 1f)
        val tint = state.tint.coerceIn(-1f, 1f)
        if (abs(warmth) > 0.001f || abs(tint) > 0.001f) {
            val rScale = (1f + warmth * 0.16f + tint * 0.06f).coerceIn(0.5f, 1.5f)
            val gScale = (1f - tint * 0.16f).coerceIn(0.5f, 1.5f)
            val bScale = (1f - warmth * 0.16f + tint * 0.06f).coerceIn(0.5f, 1.5f)
            val colorBalanceMatrix = floatArrayOf(
                rScale, 0f, 0f, 0f, warmth * 12f,
                0f, gScale, 0f, 0f, -tint * 10f,
                0f, 0f, bScale, 0f, -warmth * 12f,
                0f, 0f, 0f, 1f, 0f,
            )
            matrix = multiplyMatrices(colorBalanceMatrix, matrix)
        }

        // 4. Creative Filter Preset blended by filterStrength
        val strength = state.filterStrength.coerceIn(0f, 1f)
        if (state.filter != PhotoFilterPreset.NONE && strength > 0.001f) {
            val presetMatrix = presetMatrix(state.filter)
            val blendedPreset = lerpMatrices(identityMatrix(), presetMatrix, strength)
            matrix = multiplyMatrices(blendedPreset, matrix)
        }

        return matrix
    }

    fun presetMatrix(preset: PhotoFilterPreset): FloatArray = when (preset) {
        PhotoFilterPreset.NONE -> identityMatrix()
        PhotoFilterPreset.NATURAL -> {
            val s = saturationMatrix(1.08f)
            val c = floatArrayOf(
                1.05f, 0f, 0f, 0f, -4f,
                0f, 1.04f, 0f, 0f, -3f,
                0f, 0f, 1.02f, 0f, -2f,
                0f, 0f, 0f, 1f, 0f,
            )
            multiplyMatrices(c, s)
        }
        PhotoFilterPreset.WARM -> floatArrayOf(
            1.12f, 0.04f, 0f, 0f, 10f,
            0.02f, 1.04f, 0f, 0f, 4f,
            0f, 0f, 0.88f, 0f, -8f,
            0f, 0f, 0f, 1f, 0f,
        )
        PhotoFilterPreset.COOL -> floatArrayOf(
            0.90f, 0f, 0.03f, 0f, -6f,
            0f, 1.01f, 0.04f, 0f, 2f,
            0.02f, 0.05f, 1.14f, 0f, 10f,
            0f, 0f, 0f, 1f, 0f,
        )
        PhotoFilterPreset.VINTAGE -> {
            val s = saturationMatrix(0.72f)
            val matte = floatArrayOf(
                1.02f, 0.05f, 0.02f, 0f, 16f,
                0.02f, 0.98f, 0.02f, 0f, 14f,
                0.02f, 0.04f, 0.86f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f,
            )
            multiplyMatrices(matte, s)
        }
        PhotoFilterPreset.BLACK_AND_WHITE -> {
            val bw = saturationMatrix(0f)
            val contrast = floatArrayOf(
                1.22f, 0f, 0f, 0f, -24f,
                0f, 1.22f, 0f, 0f, -24f,
                0f, 0f, 1.22f, 0f, -24f,
                0f, 0f, 0f, 1f, 0f,
            )
            multiplyMatrices(contrast, bw)
        }
        PhotoFilterPreset.CINEMATIC -> {
            val s = saturationMatrix(0.88f)
            val tealAmber = floatArrayOf(
                1.10f, 0.02f, -0.02f, 0f, 2f,
                0f, 1.02f, 0.04f, 0f, -2f,
                -0.04f, 0.04f, 1.12f, 0f, 4f,
                0f, 0f, 0f, 1f, 0f,
            )
            val contrast = floatArrayOf(
                1.14f, 0f, 0f, 0f, -14f,
                0f, 1.14f, 0f, 0f, -14f,
                0f, 0f, 1.14f, 0f, -14f,
                0f, 0f, 0f, 1f, 0f,
            )
            multiplyMatrices(contrast, multiplyMatrices(tealAmber, s))
        }
        PhotoFilterPreset.PORTRAIT -> {
            val s = saturationMatrix(0.95f)
            val softWarm = floatArrayOf(
                1.05f, 0.03f, 0f, 0f, 6f,
                0.01f, 1.02f, 0.01f, 0f, 4f,
                0f, 0.01f, 0.96f, 0f, 2f,
                0f, 0f, 0f, 1f, 0f,
            )
            multiplyMatrices(softWarm, s)
        }
        PhotoFilterPreset.VIVID -> {
            val sat = saturationMatrix(1.38f)
            val contrast = floatArrayOf(
                1.12f, 0f, 0f, 0f, -15f,
                0f, 1.12f, 0f, 0f, -15f,
                0f, 0f, 1.12f, 0f, -15f,
                0f, 0f, 0f, 1f, 0f,
            )
            multiplyMatrices(contrast, sat)
        }
        PhotoFilterPreset.WARM_FILM -> floatArrayOf(
            1.14f, 0.05f, 0f, 0f, 12f,
            0.02f, 1.04f, 0.02f, 0f, 4f,
            0f, 0f, 0.86f, 0f, -8f,
            0f, 0f, 0f, 1f, 0f,
        )
        PhotoFilterPreset.COOL_MIST -> floatArrayOf(
            0.90f, 0f, 0.04f, 0f, -4f,
            0f, 1.02f, 0.06f, 0f, 4f,
            0.03f, 0.06f, 1.16f, 0f, 12f,
            0f, 0f, 0f, 1f, 0f,
        )
        PhotoFilterPreset.MONO -> saturationMatrix(0f)
        PhotoFilterPreset.SEPIA -> floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        PhotoFilterPreset.CRISP_CONTRAST -> {
            val s = saturationMatrix(1.10f)
            val c = floatArrayOf(
                1.28f, 0f, 0f, 0f, -34f,
                0f, 1.28f, 0f, 0f, -34f,
                0f, 0f, 1.28f, 0f, -34f,
                0f, 0f, 0f, 1f, 0f,
            )
            multiplyMatrices(c, s)
        }
    }

    fun identityMatrix(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun saturationMatrix(sat: Float): FloatArray {
        val invSat = 1f - sat
        val r = 0.213f * invSat
        val g = 0.715f * invSat
        val b = 0.072f * invSat
        return floatArrayOf(
            r + sat, g, b, 0f, 0f,
            r, g + sat, b, 0f, 0f,
            r, g, b + sat, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /**
     * Neutral-preserving vibrance matrix (every RGB row sums to 1.0f so grays/whites stay neutral)
     * that applies stronger chroma gain to blue/green than red to reduce skin-tone oversaturation.
     */
    fun vibranceMatrix(vibrance: Float): FloatArray {
        val v = vibrance.coerceIn(-1f, 1f)
        val sR = (1f + v * 0.28f).coerceIn(0.2f, 1.8f)
        val sG = (1f + v * 0.48f).coerceIn(0.2f, 1.8f)
        val sB = (1f + v * 0.52f).coerceIn(0.2f, 1.8f)
        val invR = 1f - sR
        val invG = 1f - sG
        val invB = 1f - sB
        return floatArrayOf(
            0.213f * invR + sR, 0.715f * invR, 0.072f * invR, 0f, 0f,
            0.213f * invG, 0.715f * invG + sG, 0.072f * invG, 0f, 0f,
            0.213f * invB, 0.715f * invB, 0.072f * invB + sB, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    fun multiplyMatrices(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            val r5 = row * 5
            for (col in 0 until 4) {
                out[r5 + col] =
                    a[r5 + 0] * b[0 + col] +
                    a[r5 + 1] * b[5 + col] +
                    a[r5 + 2] * b[10 + col] +
                    a[r5 + 3] * b[15 + col]
            }
            out[r5 + 4] =
                a[r5 + 0] * b[4] +
                a[r5 + 1] * b[9] +
                a[r5 + 2] * b[14] +
                a[r5 + 3] * b[19] +
                a[r5 + 4]
        }
        return out
    }

    fun lerpMatrices(start: FloatArray, end: FloatArray, fraction: Float): FloatArray {
        val t = fraction.coerceIn(0f, 1f)
        return FloatArray(20) { i ->
            start[i] + (end[i] - start[i]) * t
        }
    }

    /**
     * Computes the scale factor required so a rotated rectangle still covers the original bounds
     * cleanly without exposing blank corner triangles when straightening.
     */
    fun straightenCoverScale(width: Float, height: Float, degrees: Float): Float {
        if (width <= 0f || height <= 0f || abs(degrees) < 0.05f) return 1f
        val rad = Math.toRadians(abs(degrees.toDouble()))
        val sinA = sin(rad).toFloat()
        val cosA = cos(rad).toFloat()
        val boundW = width * cosA + height * sinA
        val boundH = width * sinA + height * cosA
        return maxOf(boundW / width, boundH / height).coerceAtLeast(1f)
    }
}
