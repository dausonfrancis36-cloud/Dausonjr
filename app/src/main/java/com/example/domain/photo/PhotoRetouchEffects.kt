package com.example.domain.photo

import com.example.domain.model.RedEyeCorrection
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin, lightweight pixel algorithms for Red-Eye Removal and Blur Effect.
 * Framework-free so every algorithm can be directly unit-tested on JVM and shared
 * identically by live preview and full-resolution export.
 */
object PhotoRetouchEffects {

    /**
     * Corrects red-eye pixels in-place inside each [RedEyeCorrection] circle while preserving
     * bright specular catchlights, neutral sclera/skin colors, and natural iris/pupil detail.
     */
    fun applyRedEyeToPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        corrections: List<RedEyeCorrection>,
    ) {
        if (width <= 0 || height <= 0 || pixels.size < width * height || corrections.isEmpty()) return
        val shortSide = min(width, height).toFloat()

        for (corr in corrections) {
            val cx = corr.x.coerceIn(0f, 1f) * (width - 1).coerceAtLeast(1)
            val cy = corr.y.coerceIn(0f, 1f) * (height - 1).coerceAtLeast(1)
            val radiusPx = (corr.radiusFraction.coerceIn(0.005f, 0.25f) * shortSide).coerceAtLeast(2f)
            val strength = corr.strength.coerceIn(0f, 1f)
            if (strength <= 0.005f) continue

            val minX = (cx - radiusPx).toInt().coerceIn(0, width - 1)
            val maxX = (cx + radiusPx).toInt().coerceIn(0, width - 1)
            val minY = (cy - radiusPx).toInt().coerceIn(0, height - 1)
            val maxY = (cy + radiusPx).toInt().coerceIn(0, height - 1)
            val rSq = radiusPx * radiusPx

            for (y in minY..maxY) {
                val dy = y - cy
                val rowOff = y * width
                for (x in minX..maxX) {
                    val dx = x - cx
                    val dSq = dx * dx + dy * dy
                    if (dSq > rSq) continue

                    val c = pixels[rowOff + x]
                    val a = (c ushr 24) and 0xFF
                    val r = ((c ushr 16) and 0xFF).toFloat()
                    val g = ((c ushr 8) and 0xFF).toFloat()
                    val b = (c and 0xFF).toFloat()

                    val gbMax = max(g, b)
                    val gbAvg = (g + b) * 0.5f
                    val redExcess = r - gbMax
                    val redRatio = r / max(gbAvg, 1f)

                    // Only touch genuine flash red-eye pixels; preserve neutral grays, blues, greens, and skin.
                    if (r < 35f || redExcess < 12f || redRatio < 1.25f) continue

                    // Preserve bright white specular catchlights inside the pupil.
                    val minCh = min(r, gbMax)
                    val catchlightKeep = if (minCh > 200f && g > 195f && b > 195f) {
                        ((minCh - 200f) / 55f).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    if (catchlightKeep >= 0.99f) continue

                    val distNorm = sqrt(dSq) / radiusPx
                    val radialMask = if (distNorm <= 0.55f) {
                        1f
                    } else {
                        val t = ((distNorm - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        1f - t * t * (3f - 2f * t)
                    }
                    val redMask = ((redRatio - 1.25f) / 0.85f).coerceIn(0f, 1f)
                    val excessMask = ((redExcess - 12f) / 48f).coerceIn(0f, 1f)
                    val w = (radialMask * max(redMask, excessMask * 0.9f) * strength * (1f - catchlightKeep))
                        .coerceIn(0f, 1f)
                    if (w <= 0.005f) continue

                    // Pull red down toward natural dark pupil tone derived from green/blue luminance.
                    val targetRed = gbAvg * 0.78f
                    val newR = (r + (targetRed - r) * w).roundToInt().coerceIn(0, 255)
                    val newG = (g * (1f - w * 0.14f)).roundToInt().coerceIn(0, 255)
                    val newB = (b * (1f - w * 0.14f)).roundToInt().coerceIn(0, 255)

                    pixels[rowOff + x] = (a shl 24) or (newR shl 16) or (newG shl 8) or newB
                }
            }
        }
    }

    /**
     * Corrects a single red-eye bounding box extracted from an Android Bitmap using a small
     * local IntArray so peak memory stays tiny even on 4096x4096 exports.
     */
    fun computeRedEyeBoundingBox(
        width: Int,
        height: Int,
        correction: RedEyeCorrection,
    ): IntArray? {
        if (width <= 0 || height <= 0) return null
        val shortSide = min(width, height).toFloat()
        val cx = correction.x.coerceIn(0f, 1f) * (width - 1).coerceAtLeast(1)
        val cy = correction.y.coerceIn(0f, 1f) * (height - 1).coerceAtLeast(1)
        val radiusPx = (correction.radiusFraction.coerceIn(0.005f, 0.25f) * shortSide).coerceAtLeast(2f)
        val left = (cx - radiusPx).toInt().coerceIn(0, width - 1)
        val top = (cy - radiusPx).toInt().coerceIn(0, height - 1)
        val right = (cx + radiusPx).toInt().coerceIn(left, width - 1)
        val bottom = (cy + radiusPx).toInt().coerceIn(top, height - 1)
        return intArrayOf(left, top, right - left + 1, bottom - top + 1)
    }

    /**
     * Runs a fast 2-pass separable ARGB box blur (near-Gaussian) in-place on [pixels].
     * O(W*H) independent of [radius].
     */
    fun boxBlurArgbInPlace(
        pixels: IntArray,
        width: Int,
        height: Int,
        radius: Int,
        iterations: Int = 2,
    ) {
        val r = radius.coerceIn(1, 24)
        if (width <= 1 || height <= 1 || pixels.size < width * height) return
        val temp = IntArray(width * height)
        val window = r * 2 + 1

        repeat(iterations.coerceIn(1, 3)) {
            // Horizontal sliding sum
            for (y in 0 until height) {
                val rowOff = y * width
                var sumA = 0
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (k in -r..r) {
                    val c = pixels[rowOff + k.coerceIn(0, width - 1)]
                    sumA += (c ushr 24) and 0xFF
                    sumR += (c ushr 16) and 0xFF
                    sumG += (c ushr 8) and 0xFF
                    sumB += c and 0xFF
                }
                for (x in 0 until width) {
                    temp[rowOff + x] =
                        ((sumA / window) shl 24) or
                            ((sumR / window) shl 16) or
                            ((sumG / window) shl 8) or
                            (sumB / window)
                    val rem = pixels[rowOff + (x - r).coerceIn(0, width - 1)]
                    val add = pixels[rowOff + (x + r + 1).coerceIn(0, width - 1)]
                    sumA += ((add ushr 24) and 0xFF) - ((rem ushr 24) and 0xFF)
                    sumR += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    sumG += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    sumB += (add and 0xFF) - (rem and 0xFF)
                }
            }

            // Vertical sliding sum
            for (x in 0 until width) {
                var sumA = 0
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (k in -r..r) {
                    val c = temp[k.coerceIn(0, height - 1) * width + x]
                    sumA += (c ushr 24) and 0xFF
                    sumR += (c ushr 16) and 0xFF
                    sumG += (c ushr 8) and 0xFF
                    sumB += c and 0xFF
                }
                for (y in 0 until height) {
                    pixels[y * width + x] =
                        ((sumA / window) shl 24) or
                            ((sumR / window) shl 16) or
                            ((sumG / window) shl 8) or
                            (sumB / window)
                    val rem = temp[(y - r).coerceIn(0, height - 1) * width + x]
                    val add = temp[(y + r + 1).coerceIn(0, height - 1) * width + x]
                    sumA += ((add ushr 24) and 0xFF) - ((rem ushr 24) and 0xFF)
                    sumR += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    sumG += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    sumB += (add and 0xFF) - (rem and 0xFF)
                }
            }
        }
    }

    /**
     * Computes a suitable blur radius inside a downscaled working buffer so preview and export
     * keep visually consistent blur strength across different resolutions.
     */
    fun computeBlurRadius(intensity: Float, workMaxEdge: Int): Int {
        val clamped = intensity.coerceIn(0f, 1f)
        if (clamped <= 0.005f) return 0
        val maxRadius = (workMaxEdge / 18f).coerceIn(3f, 20f)
        return (1f + clamped * (maxRadius - 1f)).roundToInt().coerceIn(1, 24)
    }

    /**
     * Computes the outer fade radius for background blur radial gradient masks.
     */
    fun computeBackgroundBlurGradientStops(
        width: Float,
        height: Float,
        focusRadius: Float,
    ): Triple<Float, Float, Float> {
        val shortSide = min(width, height).coerceAtLeast(1f)
        val innerR = (focusRadius.coerceIn(0.08f, 0.85f) * shortSide).coerceAtLeast(1f)
        val feather = (shortSide * 0.22f).coerceAtLeast(4f)
        val outerR = innerR + feather
        val innerStop = (innerR / outerR).coerceIn(0.05f, 0.92f)
        return Triple(innerR, outerR, innerStop)
    }

    fun isInsideCircle(nx: Float, ny: Float, cx: Float, cy: Float, radius: Float): Boolean =
        hypot(nx - cx, ny - cy) <= radius
}
