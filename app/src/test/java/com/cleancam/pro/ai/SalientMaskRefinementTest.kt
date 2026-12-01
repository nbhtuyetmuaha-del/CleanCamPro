package com.cleancam.pro.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class SalientMaskRefinementTest {

    @Test
    fun connectedHandSkinIsPromotedWhileDisconnectedBackgroundStaysBlurred() {
        val w = 20
        val h = 20
        val saliency = FloatArray(w * h) { 0.01f }
        val skinColor = (0xFF shl 24) or (205 shl 16) or (155 shl 8) or 125
        val wallColor = (0xFF shl 24) or (240 shl 16) or (240 shl 8) or 240
        val pixels = IntArray(w * h) { wallColor }

        // Phone core in center-right (high saliency 0.90)
        for (y in 4..12) {
            for (x in 10..15) {
                saliency[y * w + x] = 0.90f
            }
        }
        // Attached hand holding bottom-left of phone (low-moderate saliency 0.08 + skin color)
        for (y in 11..17) {
            for (x in 5..10) {
                saliency[y * w + x] = 0.08f
                pixels[y * w + x] = skinColor
            }
        }
        // Disconnected warm/skin-like box at top-left (not touching phone/hand)
        for (y in 1..3) {
            for (x in 1..3) {
                saliency[y * w + x] = 0.08f
                pixels[y * w + x] = skinColor
            }
        }

        val refined = SalientBokehEngine.refineMaskWithConnectedHandContinuity(saliency, pixels, w, h)

        val phoneCenter = refined[8 * w + 12]
        val handCenter = refined[14 * w + 7]
        val disconnectedBox = refined[2 * w + 2]
        val wallPixel = refined[2 * w + 18]

        assertTrue("Phone core should stay sharp: $phoneCenter", phoneCenter > 0.85f)
        assertTrue("Attached hand should be promoted sharp: $handCenter", handCenter > 0.75f)
        assertTrue("Disconnected background object should stay blurred: $disconnectedBox", disconnectedBox < 0.10f)
        assertTrue("Wall pixel should stay blurred: $wallPixel", wallPixel < 0.05f)
    }

    @Test
    fun depthFusion_keepsHandAtProductDepthSharpEvenWhenSaliencyIsZero() {
        val w = 24
        val h = 24
        val saliency = FloatArray(w * h) { 0.0f }
        val depth = FloatArray(w * h) { 0.22f } // Far background
        val skinColor = (0xFF shl 24) or (210 shl 16) or (165 shl 8) or 140
        val phoneColor = (0xFF shl 24) or (25 shl 16) or (25 shl 8) or 30
        val bgColor = (0xFF shl 24) or (235 shl 16) or (235 shl 8) or 235
        val pixels = IntArray(w * h) { bgColor }

        // Black phone in center-right (high saliency 0.92, near depth 0.86)
        for (y in 4..16) {
            for (x in 11..18) {
                saliency[y * w + x] = 0.92f
                depth[y * w + x] = 0.86f
                pixels[y * w + x] = phoneColor
            }
        }
        // Hand holding bottom-left of phone: U2-Net completely missed it (saliency = 0.0),
        // but MiDaS puts it on the same focal plane (depth = 0.83)
        for (y in 12..22) {
            for (x in 2..10) {
                saliency[y * w + x] = 0.0f
                depth[y * w + x] = 0.83f
                pixels[y * w + x] = skinColor
            }
        }

        val fused = SalientBokehEngine.fuseDepthAndSaliencyStockStyle(
            saliency = saliency,
            inverseDepth = depth,
            argbPixels = pixels,
            w = w,
            h = h,
            focusPointNormalized = 0.6f to 0.45f
        )

        val phoneCenter = fused[10 * w + 14]
        val handCenter = fused[17 * w + 6]
        val bgCorner = fused[2 * w + 2]

        assertTrue("Phone should be sharp: $phoneCenter", phoneCenter > 0.90f)
        assertTrue("Hand at focal plane must stay sharp even with 0 saliency: $handCenter", handCenter > 0.90f)
        assertTrue("Distant background must stay blurred: $bgCorner", bgCorner < 0.05f)
    }
}
