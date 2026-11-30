package com.cleancam.pro.gl

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure JVM reference implementation of CleanCam Pro's GLSL Color Science math.
 * Used for deterministic unit testing and verification against GlShaders.kt.
 */
object ColorScienceMath {

    data class Rgb(val r: Float, val g: Float, val b: Float)
    data class Hsl(val h: Float, val s: Float, val l: Float)

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun applyShadowLiftCurve(rgb: Rgb, lift: Float): Rgb {
        if (lift <= 0.001f) return rgb
        val luma = rgb.r * 0.2126f + rgb.g * 0.7152f + rgb.b * 0.0722f
        val shadowWeight = (1f - smoothstep(0f, 0.65f, luma)).pow(1.6f)
        val toePin = smoothstep(0f, 0.04f, luma)
        val boost = 1f + lift * 0.58f * shadowWeight * toePin
        return Rgb(
            r = (rgb.r * boost).coerceIn(0f, 1f),
            g = (rgb.g * boost).coerceIn(0f, 1f),
            b = (rgb.b * boost).coerceIn(0f, 1f)
        )
    }

    fun rgbToHsl(rgb: Rgb): Hsl {
        val maxC = max(rgb.r, max(rgb.g, rgb.b))
        val minC = min(rgb.r, min(rgb.g, rgb.b))
        val l = (maxC + minC) * 0.5f
        val d = maxC - minC
        if (d <= 1e-5f) return Hsl(0f, 0f, l)

        val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
        var h = when (maxC) {
            rgb.r -> (rgb.g - rgb.b) / d + (if (rgb.g < rgb.b) 6f else 0f)
            rgb.g -> (rgb.b - rgb.r) / d + 2f
            else -> (rgb.r - rgb.g) / d + 4f
        }
        h /= 6f
        return Hsl(h, s, l)
    }

    private fun hue2rgb(p: Float, q: Float, tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    fun hslToRgb(hsl: Hsl): Rgb {
        if (hsl.s <= 1e-5f) return Rgb(hsl.l, hsl.l, hsl.l)
        val q = if (hsl.l < 0.5f) hsl.l * (1f + hsl.s) else hsl.l + hsl.s - hsl.l * hsl.s
        val p = 2f * hsl.l - q
        return Rgb(
            r = hue2rgb(p, q, hsl.h + 1f / 3f).coerceIn(0f, 1f),
            g = hue2rgb(p, q, hsl.h).coerceIn(0f, 1f),
            b = hue2rgb(p, q, hsl.h - 1f / 3f).coerceIn(0f, 1f)
        )
    }

    fun applyRedOrangeSaturationTrim(
        rgb: Rgb,
        globalSaturation: Float = 0.94f,
        redOrangeSaturation: Float = 0.92f
    ): Rgb {
        val hsl = rgbToHsl(rgb)
        val distRed = min(abs(hsl.h - 0.03f), 1f - abs(hsl.h - 0.03f))
        val roMask = 1f - smoothstep(0.04f, 0.12f, distRed)
        val targetSat = globalSaturation * (1f + (redOrangeSaturation - 1f) * roMask)
        val newSat = (hsl.s * targetSat).coerceIn(0f, 1f)
        return hslToRgb(hsl.copy(s = newSat))
    }
}
