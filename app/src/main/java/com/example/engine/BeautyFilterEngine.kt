package com.example.engine

import android.graphics.Bitmap
import com.example.data.model.BeautySettings
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * On-device high-resolution clean-face beauty engine matching the artifact-free real-time
 * GPU shader (`BeautyGlShader`).
 *
 * Pipeline:
 * 1. Smooth saturation-aware YCbCr skin probability mask tuned for Indonesian skin tones
 *    (cleanly rejects dark hair, glasses frames, night backgrounds, & bright white lamps).
 * 2. Two-pass separable surface blur (silky low-frequency base).
 * 3. True continuous **Gaussian bilateral range weight** `exp(-(d^2)/(2*sigma^2))` —
 *    zero hard threshold cutoffs, zero inverted high-pass blotches!
 * 4. Skin-only natural gamma radiance lift (keeps background & shadows deep and rich).
 * 5. Subtle rosy/peach tint, gentle T-zone oil roll-off, & clamped non-skin detail clarity.
 */
object BeautyFilterEngine {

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

        // Matches BeautyGlShader: subtle natural skin-only gamma lift (no milky log washout)
        val gamma = 1f - brighten * 0.24f
        val brightenLut = IntArray(256) { v ->
            val norm = (v / 255f).coerceAtLeast(0.0001f)
            (norm.pow(gamma) * 255f).toInt().coerceIn(0, 255)
        }

        // Precompute Gaussian bilateral range lookup indexed by squared RGB distance (0..195075 -> bucketed)
        val sigma = (0.075f + smooth * 0.095f) * 255f
        val twoSigmaSq = 2f * sigma * sigma
        val rangeWeightLut = FloatArray(443) { dist ->
            exp(-(dist * dist) / twoSigmaSq)
        }

        // Subtle healthy rosy/peach warmth (matches BeautyGlShader vec3(0.048, 0.015, -0.016))
        val warmR = warmth * 12.2f
        val warmG = warmth * 3.8f
        val warmB = -(warmth * 4.1f)

        // Subtle cool-to-warm white balance shift (matches BeautyGlShader)
        val tempR = temperature * 16.6f
        val tempG = temperature * 3.1f
        val tempB = -(temperature * 18.4f)

        val luma = IntArray(count)
        val skinMask = FloatArray(count) // 0f..1f

        for (i in 0 until count) {
            val px = srcPixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val y = (77 * r + 150 * g + 29 * b) ushr 8
            luma[i] = y
            skinMask[i] = computeSkinMask(r, g, b, y)
        }

        // Two-pass separable box blur produces a silky wide-radius Gaussian proxy base
        val blurPixels = if (smooth > 0.01f || clarity > 0.01f) {
            val minDim = min(width, height)
            val radius = (minDim * (0.007f + smooth * 0.015f)).toInt().coerceIn(3, 22)
            val temp = IntArray(count)
            val pass1 = boxBlurSeparable(srcPixels, temp, width, height, radius)
            boxBlurSeparable(pass1, temp, width, height, (radius * 0.7f).toInt().coerceAtLeast(2))
        } else {
            null
        }

        val outPixels = IntArray(count)
        val applyTemp = abs(temperature) > 0.01f
        val applyClarity = clarity > 0.01f
        val clarityGain = clarity * 0.65f
        val applyContrast = brighten > 0.12f || smooth > 0.35f
        val contrastFactor = 1f + brighten * 0.06f + smooth * 0.03f
        val maxSmoothGain = smooth * 0.88f

        for (i in 0 until count) {
            val px = srcPixels[i]
            val a = px and 0xFF000000.toInt()
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val mask = skinMask[i]
            val y = luma[i]

            var outR = r
            var outG = g
            var outB = b

            if (blurPixels != null) {
                val bp = blurPixels[i]
                val br = (bp ushr 16) and 0xFF
                val bg = (bp ushr 8) and 0xFF
                val bb = bp and 0xFF
                val dr = r - br
                val dg = g - bg
                val db = b - bb

                // 1. Continuous Gaussian bilateral skin smoothing — zero hard cutoffs / blotches
                if (smooth > 0.01f && mask > 0.01f) {
                    val dist = sqrt((dr * dr + dg * dg + db * db).toFloat()).toInt().coerceIn(0, 442)
                    val rangeWeight = rangeWeightLut[dist]
                    val contourGuard = smoothstep(36f, 77f, y.toFloat())
                    val blend = (mask * rangeWeight * (0.42f + 0.58f * contourGuard) * maxSmoothGain)
                        .coerceIn(0f, 0.86f)
                    val invBlend = 1f - blend
                    outR = (outR * invBlend + br * blend).toInt()
                    outG = (outG * invBlend + bg * blend).toInt()
                    outB = (outB * invBlend + bb * blend).toInt()
                }

                // 2. Clamped gentle high-frequency clarity on non-skin features (no edge halos)
                if (applyClarity && mask < 0.65f) {
                    val nonSkinW = 1f - mask * 0.90f
                    val dLuma = abs((77 * dr + 150 * dg + 29 * db) ushr 8).toFloat()
                    val edgeFade = 1f - smoothstep(20f, 61f, dLuma)
                    val mult = clarityGain * nonSkinW * edgeFade
                    if (mult > 0.001f) {
                        outR += (dr.coerceIn(-14, 14) * mult).toInt()
                        outG += (dg.coerceIn(-14, 14) * mult).toInt()
                        outB += (db.coerceIn(-14, 14) * mult).toInt()
                    }
                }
            }

            // 3. Natural skin-only radiance lift (preserves dark hair & rich night backgrounds)
            if (brighten > 0.01f && mask > 0.01f) {
                val glowW = (mask * (0.72f + 0.28f * smoothstep(51f, 179f, y.toFloat()))).coerceIn(0f, 0.92f)
                val invGlow = 1f - glowW
                outR = (outR * invGlow + brightenLut[outR.coerceIn(0, 255)] * glowW).toInt()
                outG = (outG * invGlow + brightenLut[outG.coerceIn(0, 255)] * glowW).toInt()
                outB = (outB * invGlow + brightenLut[outB.coerceIn(0, 255)] * glowW).toInt()
            }

            // 4. Healthy subtle rosy/peach warmth on skin only
            if (warmth > 0.01f && mask > 0.01f) {
                outR += (warmR * mask).toInt()
                outG += (warmG * mask).toInt()
                outB += (warmB * mask).toInt()
            }

            // 5. Gentle T-zone glare / oil reduction on shiny forehead, nose, & cheeks
            if (deShine > 0.01f && mask > 0.15f && y > 168) {
                val excess = y - 168
                val shineReduce = (excess * deShine * 0.34f * mask).toInt()
                outR -= shineReduce
                outG -= shineReduce
                outB -= shineReduce
            }

            // 6. Subtle cool-to-warm white balance temperature shift
            if (applyTemp) {
                outR += tempR.toInt()
                outG += tempG.toInt()
                outB += tempB.toInt()
            }

            // 7. Gentle photographic contrast anchor for natural facial depth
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

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(outPixels, 0, width, 0, 0, width, height)
        if (working !== source) {
            working.recycle()
        }
        return result
    }

    /**
     * Smooth saturation-aware YCbCr skin detector tuned for Indonesian / Southeast Asian
     * skin tones; cleanly rejects neutral dark shadows, hair, glasses, & bright white lamps.
     */
    private fun computeSkinMask(r: Int, g: Int, b: Int, y: Int): Float {
        if (y < 26 || y > 245) return 0f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val sat = maxC - minC
        if (sat < 14) return 0f
        if (r <= (g * 0.98f) || r <= (b * 1.02f)) return 0f

        val cb = 128f + (-0.168736f * r - 0.331264f * g + 0.5f * b)
        val cr = 128f + (0.5f * r - 0.418688f * g - 0.081312f * b)

        val wCb = smoothstep(71f, 92f, cb) * (1f - smoothstep(125f, 139f, cb))
        if (wCb <= 0f) return 0f
        val wCr = smoothstep(124f, 138f, cr) * (1f - smoothstep(173f, 189f, cr))
        if (wCr <= 0f) return 0f
        val wLuma = smoothstep(26f, 61f, y.toFloat()) * (1f - smoothstep(230f, 250f, y.toFloat()))
        val wSat = smoothstep(14f, 33f, sat.toFloat())
        return (wCb * wCr * wLuma * wSat).coerceIn(0f, 1f)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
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
