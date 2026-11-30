package com.cleancam.pro.gl

import com.cleancam.pro.gl.ColorScienceMath.Rgb
import com.cleancam.pro.model.ColorFilterPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorScienceMathTest {

    @Test
    fun shadowLiftCurve_pinsBlackPointAndLiftsMidShadows() {
        val black = ColorScienceMath.applyShadowLiftCurve(Rgb(0f, 0f, 0f), lift = 0.25f)
        assertEquals(0f, black.r, 1e-6f)
        assertEquals(0f, black.g, 1e-6f)
        assertEquals(0f, black.b, 1e-6f)

        val shadow = Rgb(0.18f, 0.18f, 0.18f)
        val liftedShadow = ColorScienceMath.applyShadowLiftCurve(shadow, lift = 0.25f)
        assertTrue("Shadow should lift cleanly", liftedShadow.r > shadow.r + 0.01f)

        val highlight = Rgb(0.92f, 0.92f, 0.92f)
        val liftedHighlight = ColorScienceMath.applyShadowLiftCurve(highlight, lift = 0.25f)
        assertEquals(highlight.r, liftedHighlight.r, 1e-4f)
    }

    @Test
    fun rgbHslRoundtrip_matchesOriginalColors() {
        val samples = listOf(
            Rgb(0.85f, 0.42f, 0.30f),
            Rgb(0.20f, 0.65f, 0.85f),
            Rgb(0.50f, 0.50f, 0.50f),
            Rgb(0.95f, 0.78f, 0.68f)
        )
        for (c in samples) {
            val back = ColorScienceMath.hslToRgb(ColorScienceMath.rgbToHsl(c))
            assertEquals(c.r, back.r, 1e-4f)
            assertEquals(c.g, back.g, 1e-4f)
            assertEquals(c.b, back.b, 1e-4f)
        }
    }

    @Test
    fun redOrangeTrim_cleansWarmSkinAndKeepsNeutralGrayNeutral() {
        val gray = Rgb(0.75f, 0.75f, 0.75f)
        val grayOut = ColorScienceMath.applyRedOrangeSaturationTrim(gray, 0.94f, 0.92f)
        assertEquals(gray.r, grayOut.r, 1e-4f)
        assertEquals(gray.g, grayOut.g, 1e-4f)
        assertEquals(gray.b, grayOut.b, 1e-4f)

        val warmOrange = Rgb(0.90f, 0.55f, 0.35f)
        val trimmedOrange = ColorScienceMath.applyRedOrangeSaturationTrim(warmOrange, 0.94f, 0.92f)
        val inSat = ColorScienceMath.rgbToHsl(warmOrange).s
        val outSat = ColorScienceMath.rgbToHsl(trimmedOrange).s
        assertEquals(inSat * 0.94f * 0.92f, outSat, 0.02f)

        // Cool blue is outside Red/Orange band -> only gets global 0.94f saturation
        val coolBlue = Rgb(0.25f, 0.55f, 0.90f)
        val trimmedBlue = ColorScienceMath.applyRedOrangeSaturationTrim(coolBlue, 0.94f, 0.92f)
        val inBlueSat = ColorScienceMath.rgbToHsl(coolBlue).s
        val outBlueSat = ColorScienceMath.rgbToHsl(trimmedBlue).s
        assertEquals(inBlueSat * 0.94f, outBlueSat, 0.01f)
    }

    @Test
    fun filterPresets_haveUniqueSequentialShaderIds() {
        val ids = ColorFilterPreset.entries.map { it.shaderId }
        assertEquals(9, ids.size)
        assertEquals((0..8).toList(), ids)
    }
}
