package com.cleancam.pro.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Google Pixel-style Multi-Frame HDR+ Alignment & Merge processor in YUV420 space.
 *
 * 1. Keeps Frame 0 (base exposure) as sharp spatial anchor so moving hands never double-ghost.
 * 2. Estimates coarse global translation (hand-shake compensation) via subsampled SAD search.
 * 3. Estimates exposure gain ratio per frame relative to Frame 0 using median luma.
 * 4. Fuses highlights from underexposed frames, shadows from overexposed frames, and performs
 *    temporal denoising with strict motion/ghost rejection.
 */
object PixelHdrPlusProcessor {

    fun mergeBurst(frames: List<YuvFrameData>): YuvFrameData {
        if (frames.isEmpty()) error("Cannot merge empty burst")
        if (frames.size == 1) return frames[0]

        val ref = frames[0]
        val w = ref.width
        val h = ref.height
        val ySize = w * h
        val chromaW = w / 2
        val chromaH = h / 2
        val uvSize = chromaW * chromaH

        // Filter to frames matching reference dimensions
        val validFrames = frames.filter { it.width == w && it.height == h }
        if (validFrames.size <= 1) return ref

        val refMedianY = estimateSampledMedianLuma(ref.yBytes, w, h).coerceAtLeast(8f)

        val shifts = Array(validFrames.size) { 0 to 0 }
        val gains = FloatArray(validFrames.size) { 1f }

        for (k in 1 until validFrames.size) {
            val f = validFrames[k]
            val medY = estimateSampledMedianLuma(f.yBytes, w, h).coerceAtLeast(8f)
            val gain = (refMedianY / medY).coerceIn(0.45f, 2.25f)
            gains[k] = gain
            shifts[k] = estimateCoarseShift(ref.yBytes, f.yBytes, w, h, gain)
        }

        val outY = ByteArray(ySize)
        val outU = ByteArray(uvSize)
        val outV = ByteArray(uvSize)

        // Merge Luma (Y) with highlight recovery + shadow rescue + motion ghost rejection
        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                val y0 = ref.yBytes[idx].toInt() and 0xFF
                val y0f = y0.toFloat()

                // Base weight for reference frame: slightly lower in extreme shadows/highlights if bracket frames exist
                var accY = y0f * 1.25f
                var accW = 1.25f

                for (k in 1 until validFrames.size) {
                    val f = validFrames[k]
                    val (dx, dy) = shifts[k]
                    val sx = (x + dx).coerceIn(0, w - 1)
                    val sy = (y + dy).coerceIn(0, h - 1)
                    val sIdx = sy * w + sx

                    val rawYk = (f.yBytes[sIdx].toInt() and 0xFF).toFloat()
                    val gain = gains[k]
                    val normYk = (rawYk * gain).coerceIn(0f, 340f)

                    // Ghost / motion rejection: reject frames whose aligned brightness diverges sharply
                    val diff = abs(normYk - y0f)
                    val ghostThreshold = if (y0 > 225 || y0 < 45) 42f else 26f
                    if (diff > ghostThreshold) continue

                    val motionWeight = 1f - (diff / ghostThreshold)

                    // Exposure-aware weighting:
                    // - Underexposed frames (gain > 1.1) get strong weight when ref is near highlight clipping
                    // - Overexposed frames (gain < 0.9) get strong weight in shadows for clean texture
                    var exposureWeight = 1.0f
                    if (gain > 1.12f && y0 >= 205 && rawYk < 245f) {
                        exposureWeight = 2.6f
                    } else if (gain < 0.88f && y0 <= 85 && rawYk > 12f) {
                        exposureWeight = 2.2f
                    } else if (rawYk >= 252f && y0 < 245) {
                        exposureWeight = 0.05f // avoid clipped highlights from overexposed frame
                    }

                    val wgt = motionWeight * exposureWeight
                    accY += normYk * wgt
                    accW += wgt
                }

                // Soft highlight roll-off compression when merged luma exceeds 255
                val merged = accY / accW
                val compressed = if (merged > 235f) {
                    val over = merged - 235f
                    235f + (over / (1f + over / 24f)).coerceAtMost(20f)
                } else {
                    merged
                }
                outY[idx] = compressed.roundToInt().coerceIn(0, 255).toByte()
            }
        }

        // Merge Chroma (U, V) temporally with motion rejection to clean color noise without smearing
        for (cy in 0 until chromaH) {
            val cRow = cy * chromaW
            val lumaRow = (cy shl 1) * w
            for (cx in 0 until chromaW) {
                val cIdx = cRow + cx
                val u0 = (ref.uBytes[cIdx].toInt() and 0xFF).toFloat()
                val v0 = (ref.vBytes[cIdx].toInt() and 0xFF).toFloat()
                val y0 = (ref.yBytes[lumaRow + (cx shl 1)].toInt() and 0xFF).toFloat()

                var accU = u0 * 1.25f
                var accV = v0 * 1.25f
                var accW = 1.25f

                for (k in 1 until validFrames.size) {
                    val f = validFrames[k]
                    val (dx, dy) = shifts[k]
                    val scx = (cx + (dx / 2)).coerceIn(0, chromaW - 1)
                    val scy = (cy + (dy / 2)).coerceIn(0, chromaH - 1)
                    val scIdx = scy * chromaW + scx

                    val uk = (f.uBytes[scIdx].toInt() and 0xFF).toFloat()
                    val vk = (f.vBytes[scIdx].toInt() and 0xFF).toFloat()
                    val sx = (cx shl 1) + dx
                    val sy = (cy shl 1) + dy
                    val lumaK = if (sx in 0 until w && sy in 0 until h) {
                        ((f.yBytes[sy * w + sx].toInt() and 0xFF) * gains[k])
                    } else y0

                    val diffY = abs(lumaK - y0)
                    val diffC = max(abs(uk - u0), abs(vk - v0))
                    if (diffY > 28f || diffC > 18f) continue

                    val wgt = (1f - diffY / 28f) * (1f - diffC / 18f)
                    accU += uk * wgt
                    accV += vk * wgt
                    accW += wgt
                }

                outU[cIdx] = (accU / accW).roundToInt().coerceIn(0, 255).toByte()
                outV[cIdx] = (accV / accW).roundToInt().coerceIn(0, 255).toByte()
            }
        }

        return YuvFrameData(w, h, outY, outU, outV)
    }

    private fun estimateSampledMedianLuma(yBytes: ByteArray, w: Int, h: Int): Float {
        val hist = IntArray(256)
        var count = 0
        val stepY = max(1, h / 48)
        val stepX = max(1, w / 48)
        var y = 0
        while (y < h) {
            val row = y * w
            var x = 0
            while (x < w) {
                hist[yBytes[row + x].toInt() and 0xFF]++
                count++
                x += stepX
            }
            y += stepY
        }
        val target = count / 2
        var accum = 0
        for (i in 0..255) {
            accum += hist[i]
            if (accum >= target) return i.toFloat()
        }
        return 128f
    }

    private fun estimateCoarseShift(
        refY: ByteArray,
        srcY: ByteArray,
        w: Int,
        h: Int,
        gain: Float
    ): Pair<Int, Int> {
        val xStart = w / 4
        val xEnd = (3 * w) / 4
        val yStart = h / 4
        val yEnd = (3 * h) / 4
        val step = max(4, min(w, h) / 64)

        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE

        for (dy in -8..8 step 2) {
            for (dx in -8..8 step 2) {
                var sad = 0L
                var samples = 0
                var y = yStart
                while (y < yEnd) {
                    val sy = (y + dy).coerceIn(0, h - 1)
                    val refRow = y * w
                    val srcRow = sy * w
                    var x = xStart
                    while (x < xEnd) {
                        val sx = (x + dx).coerceIn(0, w - 1)
                        val r = refY[refRow + x].toInt() and 0xFF
                        val s = ((srcY[srcRow + sx].toInt() and 0xFF) * gain).toInt().coerceIn(0, 255)
                        sad += abs(r - s)
                        samples++
                        x += step
                    }
                    y += step
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }
}
