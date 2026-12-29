package com.example.domain.photo

import com.example.domain.model.HslChannelAdjustment
import com.example.domain.model.HslColorChannel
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
     * Compact 8-channel shift arrays prepared once per image/frame to avoid Map lookups per pixel.
     */
    class HslShiftTables(
        val hueShifts: FloatArray,
        val satShifts: FloatArray,
        val lumShifts: FloatArray,
        val active: Boolean,
    )

    fun buildHslShiftTables(
        adjustments: Map<HslColorChannel, HslChannelAdjustment>,
    ): HslShiftTables {
        val channels = HslColorChannel.entries
        val hue = FloatArray(channels.size)
        val sat = FloatArray(channels.size)
        val lum = FloatArray(channels.size)
        var anyActive = false
        for (i in channels.indices) {
            val adj = adjustments[channels[i]] ?: continue
            if (!adj.isNeutral) {
                hue[i] = adj.hue.coerceIn(-1f, 1f)
                sat[i] = adj.saturation.coerceIn(-1f, 1f)
                lum[i] = adj.luminance.coerceIn(-1f, 1f)
                anyActive = true
            }
        }
        return HslShiftTables(hue, sat, lum, anyActive)
    }

    /**
     * Deterministic pseudo-random noise in [-1f, +1f] derived from pixel coordinates so film grain
     * stays identical across preview drags and final exports with zero Random allocations.
     */
    fun deterministicGrainNoise(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return ((n and 0x7FFF) / 16383.5f) - 1f
    }

    /**
     * Applies Highlights/Shadows, Clarity, Sharpness, HSL Color Mixer, Film Grain/Texture,
     * and an optional 4x5 [colorMatrix] directly to a flat ARGB [pixels] array.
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
        val hslTables = if (state.hasHslAdjustments) buildHslShiftTables(state.hslAdjustments) else null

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
            hslTables = hslTables,
            filmGrain = state.filmGrain.coerceIn(0f, 1f),
            filmTexture = state.filmTexture.coerceIn(0f, 1f),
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
        hslTables: HslShiftTables? = null,
        filmGrain: Float = 0f,
        filmTexture: Float = 0f,
        colorMatrix: FloatArray?,
    ) {
        val useHalfBlur = blurLuma != null && maxOf(width, height) >= 256
        val bw = if (useHalfBlur) ((width + 1) / 2).coerceAtLeast(1) else width
        val bh = if (useHalfBlur) ((height + 1) / 2).coerceAtLeast(1) else height
        val activeHslTables = hslTables?.takeIf { it.active }
        val applyGrain = filmGrain > 0.005f
        val applyTexture = filmTexture > 0.005f
        val channelCenters = if (activeHslTables != null) {
            FloatArray(HslColorChannel.entries.size) { HslColorChannel.entries[it].centerHueDeg }
        } else {
            null
        }
        val rgbScratch = if (activeHslTables != null) FloatArray(3) else null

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

                // 4. 8-channel HSL Color Mixer (skips neutral grays cleanly with zero allocation)
                if (activeHslTables != null && channelCenters != null && rgbScratch != null) {
                    applyHslToRgb(r, g, b, activeHslTables, channelCenters, rgbScratch)
                    r = rgbScratch[0]
                    g = rgbScratch[1]
                    b = rgbScratch[2]
                }

                // 5. Film Grain & subtle analog Film Texture (deterministic dual-octave luminance grain)
                if (applyGrain || applyTexture) {
                    val curLNorm = ((r * 0.299f + g * 0.587f + b * 0.114f) / 255f).coerceIn(0f, 1f)
                    val grainMask = 0.35f + 0.65f * (4f * curLNorm * (1f - curLNorm))
                    var grainDelta = 0f
                    if (applyGrain) {
                        val fine = deterministicGrainNoise(x, y)
                        grainDelta += fine * filmGrain * 34f * grainMask
                    }
                    if (applyTexture) {
                        val coarse = deterministicGrainNoise(x ushr 1, y ushr 1)
                        val shadowLift = (1f - curLNorm) * (1f - curLNorm) * filmTexture * 12f
                        grainDelta += coarse * filmTexture * 18f * grainMask + shadowLift
                        // Subtle warm organic film undertone
                        r = (r + grainDelta + filmTexture * 2.5f).coerceIn(0f, 255f)
                        g = (g + grainDelta + filmTexture * 0.8f).coerceIn(0f, 255f)
                        b = (b + grainDelta - filmTexture * 1.8f).coerceIn(0f, 255f)
                    } else if (grainDelta != 0f) {
                        r = (r + grainDelta).coerceIn(0f, 255f)
                        g = (g + grainDelta).coerceIn(0f, 255f)
                        b = (b + grainDelta).coerceIn(0f, 255f)
                    }
                }

                // 6. Optional inline 4x5 ColorMatrix (applied last to match GPU preview ColorFilter order)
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

    private fun applyHslToRgb(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        tables: HslShiftTables,
        centers: FloatArray,
        out: FloatArray,
    ) {
        val rn = rIn / 255f
        val gn = gIn / 255f
        val bn = bIn / 255f

        val maxC = maxOf(rn, gn, bn)
        val minC = minOf(rn, gn, bn)
        val delta = maxC - minC

        // Neutral gray pixels carry no meaningful hue; skip to keep grays clean and fast.
        if (delta < 0.01f) {
            out[0] = rIn
            out[1] = gIn
            out[2] = bIn
            return
        }

        val l = (maxC + minC) * 0.5f
        val s = if (l > 0.5f) {
            delta / (2f - maxC - minC).coerceAtLeast(0.0001f)
        } else {
            delta / (maxC + minC).coerceAtLeast(0.0001f)
        }

        var h = when (maxC) {
            rn -> ((gn - bn) / delta) % 6f
            gn -> ((bn - rn) / delta) + 2f
            else -> ((rn - gn) / delta) + 4f
        } * 60f
        if (h < 0f) h += 360f

        var hueDelta = 0f
        var satDelta = 0f
        var lumDelta = 0f
        var weightSum = 0f

        for (i in centers.indices) {
            val hShift = tables.hueShifts[i]
            val sShift = tables.satShifts[i]
            val lShift = tables.lumShifts[i]
            if (hShift == 0f && sShift == 0f && lShift == 0f) continue

            var dist = abs(h - centers[i])
            if (dist > 180f) dist = 360f - dist
            // Smooth 48-degree falloff radius creates seamless transitions across neighboring channels.
            val w = (1f - dist / 48f).coerceIn(0f, 1f)
            if (w > 0f) {
                val smoothW = w * w * (3f - 2f * w)
                hueDelta += hShift * smoothW
                satDelta += sShift * smoothW
                lumDelta += lShift * smoothW
                weightSum += smoothW
            }
        }

        if (weightSum <= 0.0001f) {
            out[0] = rIn
            out[1] = gIn
            out[2] = bIn
            return
        }

        val normFactor = if (weightSum > 1f) 1f / weightSum else 1f
        val newH = ((h + hueDelta * normFactor * 40f) % 360f + 360f) % 360f
        val newS = (s * (1f + satDelta * normFactor)).coerceIn(0f, 1f)
        val midWeight = 4f * l * (1f - l)
        val newL = (l + lumDelta * normFactor * 0.28f * midWeight).coerceIn(0f, 1f)

        val c = (1f - abs(2f * newL - 1f)) * newS
        val hPrime = newH / 60f
        val xVal = c * (1f - abs(hPrime % 2f - 1f))
        val m = newL - c * 0.5f

        val (rr, gg, bb) = when {
            hPrime < 1f -> Triple(c, xVal, 0f)
            hPrime < 2f -> Triple(xVal, c, 0f)
            hPrime < 3f -> Triple(0f, c, xVal)
            hPrime < 4f -> Triple(0f, xVal, c)
            hPrime < 5f -> Triple(xVal, 0f, c)
            else -> Triple(c, 0f, xVal)
        }

        out[0] = ((rr + m) * 255f).coerceIn(0f, 255f)
        out[1] = ((gg + m) * 255f).coerceIn(0f, 255f)
        out[2] = ((bb + m) * 255f).coerceIn(0f, 255f)
    }
}
