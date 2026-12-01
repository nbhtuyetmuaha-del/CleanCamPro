package com.cleancam.pro.camera

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PixelHdrPlusProcessorTest {

    private fun makeFrame(
        width: Int,
        height: Int,
        lumaFill: (x: Int, y: Int) -> Int,
        uVal: Int = 128,
        vVal: Int = 128
    ): YuvFrameData {
        val yBytes = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                yBytes[y * width + x] = lumaFill(x, y).coerceIn(0, 255).toByte()
            }
        }
        val uvSize = (width / 2) * (height / 2)
        val uBytes = ByteArray(uvSize) { uVal.toByte() }
        val vBytes = ByteArray(uvSize) { vVal.toByte() }
        return YuvFrameData(width, height, yBytes, uBytes, vBytes)
    }

    @Test
    fun mergeBurst_recoversClippedHighlightsFromUnderexposedFrame() {
        val w = 64
        val h = 64

        // Frame 0: base exposure with midtone surround (110) and saturated highlight block (254)
        val ref = makeFrame(w, h, { x, y ->
            if (x in 20 until 44 && y in 20 until 44) 254 else 110 + ((x + y) and 3)
        })

        // Frame 1: ~1.3 EV underexposed (midtone ~49 => gain ~2.25) retaining recoverable highlight gradient (102 vs 110)
        val under = makeFrame(w, h, { x, y ->
            when {
                x in 20 until 32 && y in 20 until 44 -> 100
                x in 32 until 44 && y in 20 until 44 -> 112
                else -> (110 + ((x + y) and 3)) * 100 / 225
            }
        })

        val merged = PixelHdrPlusProcessor.mergeBurst(listOf(ref, under))

        val leftHighlight = merged.yBytes[30 * w + 25].toInt() and 0xFF
        val rightHighlight = merged.yBytes[30 * w + 38].toInt() and 0xFF

        assertTrue(
            "Clipped left highlight ($leftHighlight) should be pulled below 254",
            leftHighlight < 250
        )
        assertTrue(
            "Highlight gradient should be recovered (right=$rightHighlight > left=$leftHighlight)",
            rightHighlight > leftHighlight
        )
    }

    @Test
    fun mergeBurst_reducesShadowNoiseAcrossBurstFrames() {
        val w = 64
        val h = 64
        val trueShadow = 36

        val noises = listOf(10, -10, 8, -8)
        val frames = noises.mapIndexed { frameIdx, _ ->
            makeFrame(w, h, { x, y ->
                // Anchor grid structure outside center + alternating zero-mean noise in shadows
                val sign = if ((x + y + frameIdx) % 2 == 0) 1 else -1
                trueShadow + sign * abs(noises[frameIdx])
            })
        }

        val merged = PixelHdrPlusProcessor.mergeBurst(frames)

        var refErrorSum = 0
        var mergedErrorSum = 0
        for (y in 8 until h - 8) {
            for (x in 8 until w - 8) {
                val idx = y * w + x
                val yRef = frames[0].yBytes[idx].toInt() and 0xFF
                val yMerged = merged.yBytes[idx].toInt() and 0xFF
                refErrorSum += abs(yRef - trueShadow)
                mergedErrorSum += abs(yMerged - trueShadow)
            }
        }

        assertTrue(
            "Merged shadow error ($mergedErrorSum) must be much lower than single-frame error ($refErrorSum)",
            mergedErrorSum * 2 < refErrorSum
        )
    }

    @Test
    fun mergeBurst_rejectsMovingGhostObjectInSecondaryFrame() {
        val w = 64
        val h = 64

        // Static scene with textured border and uniform 120 center
        fun baseScene(x: Int, y: Int): Int {
            return if (x < 12 || x >= 52 || y < 12 || y >= 52) {
                60 + ((x * 5 + y * 3) % 80)
            } else {
                120
            }
        }

        val ref = makeFrame(w, h, ::baseScene)
        val same = makeFrame(w, h, ::baseScene)
        // Moving bright ghost patch inside center only in frame 2
        val movedGhost = makeFrame(w, h, { x, y ->
            if (x in 24 until 40 && y in 24 until 40) 235 else baseScene(x, y)
        })

        val merged = PixelHdrPlusProcessor.mergeBurst(listOf(ref, same, movedGhost))

        val ghostPixel = merged.yBytes[32 * w + 32].toInt() and 0xFF
        assertTrue(
            "Motion rejection should prevent ghosting toward 235 (actual=$ghostPixel)",
            abs(ghostPixel - 120) <= 3
        )
    }
}
