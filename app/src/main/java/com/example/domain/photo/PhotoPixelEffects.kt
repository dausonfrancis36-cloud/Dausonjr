package com.example.domain.photo

import com.example.domain.model.PhotoEditState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure Kotlin, allocation-light image effects used identically by preview and export:
 * - Highlights & Shadows (256-entry luminance recovery LUT)
 * - Sharpness (3x3 luminance unsharp mask)
 * - Clarity (fast half-resolution separable box-blur midtone local contrast)
 * - Vignette radial gradient geometry parameters
 *
 * Framework-free so every effect is directly unit-testable on JVM.
 */
object PhotoPixelEffects {

    data class VignetteParams(
        val centerX: Float,
        val centerY: Float,
        val radius: Float,
        val innerStop: Float,
        val outerStop: Float,
        val alpha: Float,
        val isDark: Boolean,
    )

    /**
     * Computes radial gradient vignette geometry shared between GPU preview and Canvas export.
     * Returns null when intensity is effectively neutral.
     */
    fun computeVignetteParams(
        width: Float,
        height: Float,
        intensity: Float,
        size: Float,
        softness: Float,
    ): VignetteParams? {
        val clampedIntensity = intensity.coerceIn(-1f, 1f)
        if (width <= 0f || height <= 0f || abs(clampedIntensity) <= 0.005f) return null

        val clampedSize = size.coerceIn(0f, 1f)
        val clampedSoftness = softness.coerceIn(0.05f, 1f)
        val centerX = width / 2f
        val centerY = height / 2f
        val radius = hypot(centerX, centerY).coerceAtLeast(1f)
        val innerStop = (clampedSize * 0.85f).coerceIn(0f, 0.90f)
        val outerStop = (innerStop + clampedSoftness * (1f - innerStop).coerceAtLeast(0.15f))
            .coerceIn(innerStop + 0.05f, 1f)

        return VignetteParams(
            centerX = centerX,
            centerY = centerY,
            radius = radius,
            innerStop = innerStop,
            outerStop = outerStop,
            alpha = abs(clampedIntensity) * 0.88f,
            isDark = clampedIntensity > 0f,
        )
    }

    /**
     * Builds a 256-entry luminance adjustment LUT (pixel delta in [-255, +255]).
     * Negative [highlights] recovers bright details; positive [shadows] lifts dark details.
     */
    fun buildToneDeltaLut(highlights: Float, shadows: Float): FloatArray {
        val h = highlights.coerceIn(-1f, 1f)
        val s = shadows.coerceIn(-1f, 1f)
        return FloatArray(256) { i ->
            val l = i / 255f
            val shadowMask = (1f - l) * (1f - l)
            val highlightMask = l * l
            val shadowDelta = s * 0.42f * shadowMask * (1f - highlightMask)
            val highlightDelta = h * 0.42f * highlightMask * (1f - shadowMask)
            (shadowDelta + highlightDelta) * 255f
        }
    }

    /**
     * Applies Highlights/Shadows, Clarity, Sharpness, and an optional 4x5 [colorMatrix] directly
     * to a flat ARGB [pixels] array. Used directly by unit tests and small preview buffers.
     */
    fun applyEffectsToPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        state: PhotoEditState,
        colorMatrix: FloatArray? = null,
    ) {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return

        val applyTone = state.hasToneRecoveryAdjustments
        val applySharp = state.sharpness > 0.005f
        val applyClarity = abs(state.clarity) > 0.005f

        val luma = if (applySharp || applyClarity) {
            ByteArray(width * height) { idx ->
                val c = pixels[idx]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                ((r * 77 + g * 150 + b * 29) shr 8).toByte()
            }
        } else {
            null
        }

        val blurLuma = if (applyClarity && luma != null) {
            buildClarityBlurredLuma(luma, width, height)
        } else {
            null
        }

        val toneLut = if (applyTone) buildToneDeltaLut(state.highlights, state.shadows) else null
        val sharpAmt = state.sharpness.coerceIn(0f, 1f) * 1.4f
        val clarityAmt = state.clarity.coerceIn(-1f, 1f) * 0.9f

        applyStripRows(
            stripPixels = pixels,
            width = width,
            height = height,
            startY = 0,
            rowCount = height,
            luma = luma,
            blurLuma = blurLuma,
            toneLut = toneLut,
            sharpAmt = if (applySharp) sharpAmt else 0f,
            clarityAmt = if (applyClarity) clarityAmt else 0f,
            colorMatrix = colorMatrix,
        )
    }

    /**
     * Computes a lightweight half-resolution separable box blur on unsigned luminance bytes.
     * Running time is O(W*H) independent of radius and memory use is 1/4 of a full-res luma plane.
     */
    fun buildClarityBlurredLuma(
        luma: ByteArray,
        width: Int,
        height: Int,
    ): ByteArray {
        val useHalfRes = maxOf(width, height) >= 256
        val bw = if (useHalfRes) ((width + 1) / 2).coerceAtLeast(1) else width
        val bh = if (useHalfRes) ((height + 1) / 2).coerceAtLeast(1) else height
        val src = if (useHalfRes) {
            ByteArray(bw * bh) { idx ->
                val bx = idx % bw
                val by = idx / bw
                val sx = (bx * 2).coerceAtMost(width - 1)
                val sy = (by * 2).coerceAtMost(height - 1)
                luma[sy * width + sx]
            }
        } else {
            luma
        }

        val radius = (maxOf(bw, bh) / 48).coerceIn(2, 10)
        val horiz = ByteArray(bw * bh)
        val window = radius * 2 + 1

        // Horizontal sliding-sum pass
        for (y in 0 until bh) {
            val rowOff = y * bw
            var sum = 0
            for (k in -radius..radius) {
                val x = k.coerceIn(0, bw - 1)
                sum += src[rowOff + x].toInt() and 0xFF
            }
            for (x in 0 until bw) {
                horiz[rowOff + x] = (sum / window).toByte()
                val removeX = (x - radius).coerceIn(0, bw - 1)
                val addX = (x + radius + 1).coerceIn(0, bw - 1)
                sum += (src[rowOff + addX].toInt() and 0xFF) - (src[rowOff + removeX].toInt() and 0xFF)
            }
        }

        // Vertical sliding-sum pass
        val out = ByteArray(bw * bh)
        for (x in 0 until bw) {
            var sum = 0
            for (k in -radius..radius) {
                val y = k.coerceIn(0, bh - 1)
                sum += horiz[y * bw + x].toInt() and 0xFF
            }
            for (y in 0 until bh) {
                out[y * bw + x] = (sum / window).toByte()
                val removeY = (y - radius).coerceIn(0, bh - 1)
                val addY = (y + radius + 1).coerceIn(0, bh - 1)
                sum += (horiz[addY * bw + x].toInt() and 0xFF) - (horiz[removeY * bw + x].toInt() and 0xFF)
            }
        }

        return out
    }

    /**
     * Applies precomputed tone LUT, Clarity, Sharpness, and optional 4x5 [colorMatrix] to a
     * contiguous horizontal strip of rows inside [stripPixels]. This lets Android bitmap callers
     * process large exports (up to 4096x4096) using a small strip buffer instead of duplicating
     * the entire image in RAM.
     */
    fun applyStripRows(
        stripPixels: IntArray,
        width: Int,
        height: Int,
        startY: Int,
        rowCount: Int,
        luma: ByteArray?,
        blurLuma: ByteArray?,
        toneLut: FloatArray?,
        sharpAmt: Float,
        clarityAmt: Float,
        colorMatrix: FloatArray?,
    ) {
        val useHalfBlur = blurLuma != null && maxOf(width, height) >= 256
        val bw = if (useHalfBlur) ((width + 1) / 2).coerceAtLeast(1) else width
        val bh = if (useHalfBlur) ((height + 1) / 2).coerceAtLeast(1) else height

        for (localY in 0 until rowCount) {
            val y = startY + localY
            val stripRowOff = localY * width
            val fullRowOff = y * width
            val upRowOff = (y - 1).coerceAtLeast(0) * width
            val downRowOff = (y + 1).coerceAtMost(height - 1) * width
            val by = if (useHalfBlur) (y / 2).coerceAtMost(bh - 1) else y
            val blurRowOff = by * bw

            for (x in 0 until width) {
                val stripIdx = stripRowOff + x
                val c = stripPixels[stripIdx]
                val a = (c ushr 24) and 0xFF
                var r = ((c ushr 16) and 0xFF).toFloat()
                var g = ((c ushr 8) and 0xFF).toFloat()
                var b = (c and 0xFF).toFloat()

                val lVal = if (luma != null) {
                    luma[fullRowOff + x].toInt() and 0xFF
                } else {
                    ((r.toInt() * 77 + g.toInt() * 150 + b.toInt() * 29) shr 8).coerceIn(0, 255)
                }

                var delta = 0f

                // 1. Highlights & Shadows (luminance-keyed LUT preserving hue balance)
                if (toneLut != null) {
                    delta += toneLut[lVal]
                }

                // 2. Clarity (wide local contrast weighted by midtone bell curve)
                if (clarityAmt != 0f && blurLuma != null) {
                    val bx = if (useHalfBlur) (x / 2).coerceAtMost(bw - 1) else x
                    val blurVal = blurLuma[blurRowOff + bx].toInt() and 0xFF
                    val lNorm = lVal / 255f
                    val midWeight = 4f * lNorm * (1f - lNorm)
                    delta += (lVal - blurVal) * clarityAmt * midWeight
                }

                // 3. Sharpness (crisp 3x3 luminance unsharp mask with subtle noise threshold)
                if (sharpAmt > 0f && luma != null) {
                    val leftX = (x - 1).coerceAtLeast(0)
                    val rightX = (x + 1).coerceAtMost(width - 1)
                    val neighborAvg = (
                        (luma[upRowOff + x].toInt() and 0xFF) +
                            (luma[downRowOff + x].toInt() and 0xFF) +
                            (luma[fullRowOff + leftX].toInt() and 0xFF) +
                            (luma[fullRowOff + rightX].toInt() and 0xFF)
                        ) shr 2
                    val detail = lVal - neighborAvg
                    if (abs(detail) > 2) {
                        delta += detail * sharpAmt
                    }
                }

                if (delta != 0f) {
                    r = (r + delta).coerceIn(0f, 255f)
                    g = (g + delta).coerceIn(0f, 255f)
                    b = (b + delta).coerceIn(0f, 255f)
                }

                // 4. Optional inline 4x5 ColorMatrix (export single-pass parity with GPU preview)
                if (colorMatrix != null) {
                    val nr = colorMatrix[0] * r + colorMatrix[1] * g + colorMatrix[2] * b + colorMatrix[4]
                    val ng = colorMatrix[5] * r + colorMatrix[6] * g + colorMatrix[7] * b + colorMatrix[9]
                    val nb = colorMatrix[10] * r + colorMatrix[11] * g + colorMatrix[12] * b + colorMatrix[14]
                    r = nr.coerceIn(0f, 255f)
                    g = ng.coerceIn(0f, 255f)
                    b = nb.coerceIn(0f, 255f)
                }

                stripPixels[stripIdx] =
                    (a shl 24) or (r.roundToInt().coerceIn(0, 255) shl 16) or (g.roundToInt().coerceIn(0, 255) shl 8) or b.roundToInt().coerceIn(0, 255)
            }
        }
    }
}
