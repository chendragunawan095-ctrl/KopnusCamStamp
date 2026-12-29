package com.example.engine

import android.graphics.Bitmap
import com.example.data.model.BeautySettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * On-device clean-face beauty engine using YCbCr skin-tone segmentation,
 * edge-preserving separable surface blur, radiant luminance lift, and rosy warmth balance.
 * Preserves sharp eyes, eyebrows, hair, glasses, and Kopnuspos uniform details while
 * smoothing uneven skin texture and blemishes.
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

        // Precompute brightening gamma LUT (gentle lift without blowing highlights)
        val gamma = 1f - (brighten * 0.28f)
        val brightenLut = IntArray(256) { v ->
            val norm = v / 255f
            val lifted = norm.pow(gamma)
            // Subtle shadow lift & highlight roll-off for porcelain clean look
            val sCurve = lifted + (brighten * 0.08f * norm * (1f - norm) * 4f)
            (sCurve * 255f).toInt().coerceIn(0, 255)
        }

        // Precompute rosy warmth skin offsets
        val warmR = (warmth * 9.5f).toInt()
        val warmG = (warmth * 3.5f).toInt()
        val warmB = -(warmth * 4.5f).toInt()

        // Precompute cool-to-warm white balance shift (-1 cool / bluish, +1 warm / golden)
        val tempR = (temperature * 14f).toInt()
        val tempG = (temperature * 3f).toInt()
        val tempB = -(temperature * 15f).toInt()
        val needSkinMask = smooth > 0.01f || warmth > 0.01f || deShine > 0.01f || clarity > 0.01f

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
                skinMask[i] = computeSkinProbability(y, cb, cr)
            }
        }

        val blurPixels = if (smooth > 0.01f) {
            val minDim = min(width, height)
            val radius = (minDim * (0.0055f + smooth * 0.0095f)).toInt().coerceIn(2, 12)
            boxBlurSeparable(srcPixels, width, height, radius)
        } else {
            null
        }

        // Edge threshold protects eyebrows, eyelashes, nostrils, lips, glasses, and clothing edges
        val edgeThreshold = (18f + smooth * 26f)
        val invEdgeThreshold = 1f / edgeThreshold
        val outPixels = IntArray(count)
        val applyTemp = abs(temperature) > 0.01f
        val applyClarity = clarity > 0.01f
        val clarityGain = clarity * 0.85f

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

                var outR = r
                var outG = g
                var outB = b

                if (smooth > 0.01f && mask > 0.02f && blurPixels != null) {
                    val bp = blurPixels[i]
                    val br = (bp ushr 16) and 0xFF
                    val bg = (bp ushr 8) and 0xFF
                    val bb = bp and 0xFF
                    val by = (77 * br + 150 * bg + 29 * bb) ushr 8

                    val diff = abs(luma[i] - by).toFloat()
                    if (diff < edgeThreshold) {
                        val edgeWeight = 1f - (diff * invEdgeThreshold)
                        val blend = (mask * edgeWeight * smooth * 0.90f).coerceIn(0f, 0.88f)
                        val invBlend = 1f - blend
                        outR = (r * invBlend + br * blend).toInt()
                        outG = (g * invBlend + bg * blend).toInt()
                        outB = (b * invBlend + bb * blend).toInt()
                    }
                }

                // Micro-contrast clarity boost on eyes, eyebrows, hair, glasses, and uniform edges
                if (applyClarity && mask < 0.72f) {
                    val xLt = if (xCoord > 0) xCoord - 1 else 0
                    val xRt = if (xCoord < width - 1) xCoord + 1 else width - 1
                    val avgY = (luma[upRow + xCoord] + luma[dnRow + xCoord] + luma[rowOffset + xLt] + luma[rowOffset + xRt]) ushr 2
                    val detail = (luma[i] - avgY)
                    if (abs(detail) in 3..42) {
                        val nonSkinWeight = 1f - (mask * 0.85f)
                        val boost = (detail * clarityGain * nonSkinWeight).toInt()
                        outR += boost
                        outG += boost
                        outB += boost
                    }
                }

                // Apply radiant brightening curve (stronger on skin, subtle on entire scene for harmony)
                if (brighten > 0.01f) {
                    val brightBlend = (0.35f + mask * 0.65f)
                    val invBright = 1f - brightBlend
                    outR = (outR * invBright + brightenLut[outR.coerceIn(0, 255)] * brightBlend).toInt()
                    outG = (outG * invBright + brightenLut[outG.coerceIn(0, 255)] * brightBlend).toInt()
                    outB = (outB * invBright + brightenLut[outB.coerceIn(0, 255)] * brightBlend).toInt()
                }

                // Apply fresh rosy warmth predominantly on skin
                if (warmth > 0.01f && mask > 0.02f) {
                    outR += (warmR * mask).toInt()
                    outG += (warmG * mask).toInt()
                    outB += (warmB * mask).toInt()
                }

                // Targeted oil / highlight glare reduction on shiny skin (forehead, nose, cheeks)
                if (deShine > 0.01f && mask > 0.2f && luma[i] > 172) {
                    val excess = luma[i] - 172
                    val shineReduce = (excess * deShine * 0.34f * mask).toInt()
                    outR -= shineReduce
                    outG -= shineReduce
                    outB -= shineReduce
                }

                // Subtle cool-to-warm white balance temperature adjustment
                if (applyTemp) {
                    val tempWeight = if (mask > 0.25f) 0.72f else 1f
                    outR += (tempR * tempWeight).toInt()
                    outG += (tempG * tempWeight).toInt()
                    outB += (tempB * tempWeight).toInt()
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
     * Soft YCbCr skin detector tuned for Southeast Asian / Indonesian skin tones
     * across indoor neon and outdoor daylight lighting conditions.
     */
    private fun computeSkinProbability(y: Int, cb: Int, cr: Int): Int {
        if (y < 36 || y > 250) return 0
        val cbWeight = softRange(cb, 77, 94, 120, 134)
        if (cbWeight <= 0f) return 0
        val crWeight = softRange(cr, 128, 140, 166, 178)
        if (crWeight <= 0f) return 0
        val lumaWeight = if (y < 60) (y - 36) / 24f else 1f
        return (cbWeight * crWeight * lumaWeight * 255f).toInt().coerceIn(0, 255)
    }

    private fun softRange(value: Int, lowOut: Int, lowIn: Int, highIn: Int, highOut: Int): Float {
        return when {
            value <= lowOut || value >= highOut -> 0f
            value in lowIn..highIn -> 1f
            value < lowIn -> (value - lowOut).toFloat() / (lowIn - lowOut)
            else -> (highOut - value).toFloat() / (highOut - highIn)
        }
    }

    private fun boxBlurSeparable(src: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val temp = IntArray(src.size)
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
