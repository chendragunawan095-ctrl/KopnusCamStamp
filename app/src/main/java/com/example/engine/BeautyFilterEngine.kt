package com.example.engine

import android.graphics.Bitmap
import com.example.data.model.BeautySettings
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * On-device high-resolution clean-face beauty engine matching the real-time GPU shader
 * (`BeautyGlShader`) modeled after the classic BeautyPlus / Meitu rendering pipeline:
 *
 * 1. Widened YCbCr + chroma-safe skin detection tuned for Indonesian skin tones
 * 2. Two-pass separable surface blur (fast low-frequency green-channel base proxy)
 * 3. Green-channel high-pass extraction + 5× iterative Hard-Light LUT (edge-preserving mask)
 * 4. Frequency-separated skin smoothing with subtle natural micro-pore texture retention
 * 5. Blended gamma + log radiance whitening LUT (porcelain glow without chalky highlights)
 * 6. Healthy rosy/peach warmth, T-zone oil/glare roll-off, non-skin clarity, & white balance
 */
object BeautyFilterEngine {

    // Precomputed 5× iterative Hard-Light curve (O(1) lookup per pixel)
    private val hardLight5Lut = FloatArray(256) { idx ->
        var v = idx / 255f
        repeat(5) {
            v = if (v <= 0.5f) {
                v * v * 2f
            } else {
                1f - ((1f - v) * (1f - v) * 2f)
            }
            v = v.coerceIn(0f, 1f)
        }
        v
    }

    fun applyBeauty(
        source: Bitmap,
        settings: BeautySettings,
        maxDimension: Int = 1920,
    ): Bitmap {
        if (!settings.isEnabled) return source

        val working = scaleDownIfNeeded(source, maxDimension)
        val width = working.width
        val height = working.height
        val count = width * height
        if (count == 0) return working

        val srcPixels = IntArray(count)
        working.getPixels(srcPixels, 0, width, 0, 0, width, height)

        val smooth = settings.smoothLevel.coerceIn(0f, 1f)
        val brighten = settings.brightenLevel.coerceIn(0f, 1f)
        val warmth = settings.warmthLevel.coerceIn(0f, 1f)
        val deShine = settings.deShineLevel.coerceIn(0f, 1f)
        val clarity = settings.clarityLevel.coerceIn(0f, 1f)
        val temperature = settings.temperature.coerceIn(-1f, 1f)

        // Exact BeautyGlShader porcelain whitening LUT: mix(pow(x, gamma), logGlow(x), 0.42)
        val gamma = 1f - (brighten * 0.42f)
        val logK = 1f + brighten * 2.1f
        val logDenom = ln(2f + brighten * 2.1f)
        val brightenLut = IntArray(256) { v ->
            val norm = (v / 255f).coerceAtLeast(0.0001f)
            val lifted = norm.pow(gamma)
            val logGlow = ln(norm * logK + 1f) / logDenom
            val radiant = lifted * 0.58f + logGlow * 0.42f
            (radiant * 255f).toInt().coerceIn(0, 255)
        }

        // Precompute alpha exponent curve for luminance-gated smoothing
        val alphaPow = 0.30f + (1f - smooth) * 0.48f
        val alphaLut = FloatArray(256) { v ->
            ((v / 255f).coerceAtLeast(0.001f)).pow(alphaPow)
        }

        // Healthy rosy / peach skin tint (matches BeautyGlShader vec3(0.085, 0.026, -0.028))
        val warmR = warmth * 21.7f
        val warmG = warmth * 6.6f
        val warmB = -(warmth * 7.1f)

        // Cool-to-warm white balance shift (matches BeautyGlShader)
        val tempR = temperature * 25.5f
        val tempG = temperature * 5.1f
        val tempB = -(temperature * 28.0f)
        val needSkinMask = smooth > 0.01f || brighten > 0.01f || warmth > 0.01f ||
            deShine > 0.01f || clarity > 0.01f

        val luma = IntArray(count)
        val skinMask = IntArray(count) // 0..255

        for (i in 0 until count) {
            val px = srcPixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val y = (77 * r + 150 * g + 29 * b) ushr 8
            luma[i] = y

            if (needSkinMask) {
                val cb = 128 + ((-43 * r - 85 * g + 128 * b) ushr 8)
                val cr = 128 + ((128 * r - 107 * g - 21 * b) ushr 8)
                skinMask[i] = computeSkinProbability(r, g, b, y, cb, cr)
            }
        }

        // Two-pass separable box blur produces a silky Gaussian-like low-frequency surface base
        val blurPixels = if (smooth > 0.01f) {
            val minDim = min(width, height)
            val radius = (minDim * (0.008f + smooth * 0.016f)).toInt().coerceIn(3, 22)
            val temp = IntArray(count)
            val pass1 = boxBlurSeparable(srcPixels, temp, width, height, radius)
            boxBlurSeparable(pass1, temp, width, height, (radius * 0.7f).toInt().coerceAtLeast(2))
        } else {
            null
        }

        val edgeThreshold = 26f + smooth * 42f
        val invEdgeThreshold = 1f / edgeThreshold
        val hpWeightScale = 0.28f + smooth * 0.24f
        val poreRetention = 0.14f * (1f - smooth * 0.55f)
        val outPixels = IntArray(count)
        val applyTemp = abs(temperature) > 0.01f
        val applyClarity = clarity > 0.01f
        val clarityGain = clarity * 0.95f
        val applyContrast = brighten > 0.12f || smooth > 0.30f
        val contrastFactor = 1f + brighten * 0.07f

        for (yCoord in 0 until height) {
            val rowOffset = yCoord * width
            val yUp = if (yCoord > 0) yCoord - 1 else 0
            val yDn = if (yCoord < height - 1) yCoord + 1 else height - 1
            val upRow = yUp * width
            val dnRow = yDn * width

            for (xCoord in 0 until width) {
                val i = rowOffset + xCoord
                val px = srcPixels[i]
                val a = px and 0xFF000000.toInt()
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                val mask = skinMask[i] / 255f
                val lumIdx = luma[i].coerceIn(0, 255)

                var outR = r
                var outG = g
                var outB = b

                if (smooth > 0.01f && mask > 0.02f && blurPixels != null) {
                    val bp = blurPixels[i]
                    val br = (bp ushr 16) and 0xFF
                    val bg = (bp ushr 8) and 0xFF
                    val bb = bp and 0xFF

                    // Green-channel high-pass + 5x Hard-Light variance gate (Meitu / BeautyPlus core)
                    val gDiff = abs(g - bg).toFloat()
                    if (gDiff < edgeThreshold) {
                        val hpIdx = (g - bg + 128).coerceIn(0, 255)
                        val highPass = hardLight5Lut[hpIdx] * 255f
                        val alpha = alphaLut[lumIdx]
                        val edgeWeight = 1f - (gDiff * invEdgeThreshold)

                        // Frequency-separated smooth skin base + subtle natural micro-pore texture
                        val smoothBaseR = br + (r - highPass) * alpha * hpWeightScale
                        val smoothBaseG = bg + (g - highPass) * alpha * hpWeightScale
                        val smoothBaseB = bb + (b - highPass) * alpha * hpWeightScale

                        val cleanR = br * 0.45f + smoothBaseR * 0.55f + (r - br) * poreRetention
                        val cleanG = bg * 0.45f + smoothBaseG * 0.55f + (g - bg) * poreRetention
                        val cleanB = bb * 0.45f + smoothBaseB * 0.55f + (b - bb) * poreRetention

                        val blend = (mask * (0.45f + 0.55f * alpha) * (0.35f + 0.65f * edgeWeight) * smooth * 1.15f)
                            .coerceIn(0f, 0.96f)
                        val invBlend = 1f - blend
                        outR = (r * invBlend + cleanR * blend).toInt()
                        outG = (g * invBlend + cleanG * blend).toInt()
                        outB = (b * invBlend + cleanB * blend).toInt()
                    }
                }

                // Crisp non-skin detail clarity (eyes, eyelashes, eyebrows, hair, glasses, uniform)
                if (applyClarity && mask < 0.72f) {
                    val xLt = if (xCoord > 0) xCoord - 1 else 0
                    val xRt = if (xCoord < width - 1) xCoord + 1 else width - 1
                    val avgY = (luma[upRow + xCoord] + luma[dnRow + xCoord] + luma[rowOffset + xLt] + luma[rowOffset + xRt]) ushr 2
                    val detail = lumIdx - avgY
                    if (abs(detail) in 3..46) {
                        val nonSkinWeight = 1f - (mask * 0.85f)
                        val boost = (detail * clarityGain * nonSkinWeight).toInt()
                        outR += boost
                        outG += boost
                        outB += boost
                    }
                }

                // Porcelain brightening (stronger on face/skin, gentler on background/uniform)
                if (brighten > 0.01f) {
                    val brightBlend = 0.28f + mask * 0.72f
                    val invBright = 1f - brightBlend
                    outR = (outR * invBright + brightenLut[outR.coerceIn(0, 255)] * brightBlend).toInt()
                    outG = (outG * invBright + brightenLut[outG.coerceIn(0, 255)] * brightBlend).toInt()
                    outB = (outB * invBright + brightenLut[outB.coerceIn(0, 255)] * brightBlend).toInt()
                }

                // Healthy rosy / peach complexion lift on skin
                if (warmth > 0.01f && mask > 0.02f) {
                    outR += (warmR * mask).toInt()
                    outG += (warmG * mask).toInt()
                    outB += (warmB * mask).toInt()
                }

                // Targeted T-zone oil / glare highlight roll-off (matches shader threshold 0.62 * 255 = 158)
                if (deShine > 0.01f && mask > 0.12f && lumIdx > 158) {
                    val excess = lumIdx - 158
                    val shineReduce = (excess * deShine * 0.48f * mask).toInt()
                    outR -= shineReduce
                    outG -= shineReduce
                    outB -= shineReduce
                }

                // Cool-to-warm white balance temperature shift
                if (applyTemp) {
                    val tempWeight = if (mask > 0.25f) 0.78f else 1f
                    outR += (tempR * tempWeight).toInt()
                    outG += (tempG * tempWeight).toInt()
                    outB += (tempB * tempWeight).toInt()
                }

                // Subtle contrast anchor keeps porcelain skin crisp & dimensional
                if (applyContrast) {
                    outR = (((outR - 128) * contrastFactor) + 128f).toInt()
                    outG = (((outG - 128) * contrastFactor) + 128f).toInt()
                    outB = (((outB - 128) * contrastFactor) + 128f).toInt()
                }

                outPixels[i] = a or
                    (outR.coerceIn(0, 255) shl 16) or
                    (outG.coerceIn(0, 255) shl 8) or
                    outB.coerceIn(0, 255)
            }
        }

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(outPixels, 0, width, 0, 0, width, height)
        if (working !== source) {
            working.recycle()
        }
        return result
    }

    /**
     * Widened soft YCbCr + RGB sanity skin detector tuned for Southeast Asian / Indonesian
     * skin tones across cool office LED, dim indoor, and bright outdoor daylight conditions.
     */
    private fun computeSkinProbability(r: Int, g: Int, b: Int, y: Int, cb: Int, cr: Int): Int {
        if (y < 24 || y > 252) return 0
        // Reject distinctly blue/green backgrounds quickly
        if (r < g - 12 || r < b - 6) return 0

        val cbWeight = softRange(cb, 72, 90, 126, 142)
        if (cbWeight <= 0f) return 0
        val crWeight = softRange(cr, 122, 136, 174, 190)
        if (crWeight <= 0f) return 0

        val lumaWeight = if (y < 52) (y - 24) / 28f else 1f
        val chromaWarmth = if (r > b + 6) 1f else (r - b + 6).coerceIn(0, 12) / 12f
        return (cbWeight * crWeight * lumaWeight * (0.45f + 0.55f * chromaWarmth) * 255f)
            .toInt()
            .coerceIn(0, 255)
    }

    private fun softRange(value: Int, lowOut: Int, lowIn: Int, highIn: Int, highOut: Int): Float {
        return when {
            value <= lowOut || value >= highOut -> 0f
            value in lowIn..highIn -> 1f
            value < lowIn -> (value - lowOut).toFloat() / (lowIn - lowOut)
            else -> (highOut - value).toFloat() / (highOut - highIn)
        }
    }

    private fun boxBlurSeparable(
        src: IntArray,
        temp: IntArray,
        width: Int,
        height: Int,
        radius: Int,
    ): IntArray {
        val dst = IntArray(src.size)
        val window = radius * 2 + 1

        // Horizontal pass with sliding window sum
        for (y in 0 until height) {
            val rowOffset = y * width
            var rSum = 0
            var gSum = 0
            var bSum = 0

            for (dx in -radius..radius) {
                val px = src[rowOffset + dx.coerceIn(0, width - 1)]
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }

            for (x in 0 until width) {
                temp[rowOffset + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)

                val outX = (x - radius).coerceIn(0, width - 1)
                val inX = (x + radius + 1).coerceIn(0, width - 1)
                val pOut = src[rowOffset + outX]
                val pIn = src[rowOffset + inX]

                rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }

        // Vertical pass with sliding window sum
        for (x in 0 until width) {
            var rSum = 0
            var gSum = 0
            var bSum = 0

            for (dy in -radius..radius) {
                val px = temp[dy.coerceIn(0, height - 1) * width + x]
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }

            for (y in 0 until height) {
                dst[y * width + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)

                val outY = (y - radius).coerceIn(0, height - 1)
                val inY = (y + radius + 1).coerceIn(0, height - 1)
                val pOut = temp[outY * width + x]
                val pIn = temp[inY * width + x]

                rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }

        return dst
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDimension: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxDimension) return source
        val ratio = maxDimension.toFloat() / largest.toFloat()
        val newW = (source.width * ratio).toInt().coerceAtLeast(1)
        val newH = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }
}
