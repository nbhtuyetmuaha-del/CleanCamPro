package com.cleancam.pro.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream

class CubeLutParserTest {

    @Test
    fun parseValid2x2x2Cube_preservesTitleSizeAndRgbBytes() {
        val cube = """
            # Sample 2x2x2 identity LUT
            TITLE "Clean Test LUT"
            LUT_3D_SIZE 2
            DOMAIN_MIN 0.0 0.0 0.0
            DOMAIN_MAX 1.0 1.0 1.0

            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 1.0
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()

        val result = CubeLutParser.parse(ByteArrayInputStream(cube.toByteArray()))
        assertEquals("Clean Test LUT", result.title)
        assertEquals(2, result.size)
        assertEquals(2 * 2 * 2 * 4, result.rgbaBytes.remaining())

        // First entry: (0, 0, 0, 255)
        assertEquals(0, result.rgbaBytes.get(0).toInt() and 0xFF)
        assertEquals(0, result.rgbaBytes.get(1).toInt() and 0xFF)
        assertEquals(0, result.rgbaBytes.get(2).toInt() and 0xFF)
        assertEquals(255, result.rgbaBytes.get(3).toInt() and 0xFF)

        // Second entry: (255, 0, 0, 255)
        assertEquals(255, result.rgbaBytes.get(4).toInt() and 0xFF)
        assertEquals(0, result.rgbaBytes.get(5).toInt() and 0xFF)
        assertEquals(0, result.rgbaBytes.get(6).toInt() and 0xFF)

        // Last entry: (255, 255, 255, 255)
        val lastBase = 7 * 4
        assertEquals(255, result.rgbaBytes.get(lastBase).toInt() and 0xFF)
        assertEquals(255, result.rgbaBytes.get(lastBase + 1).toInt() and 0xFF)
        assertEquals(255, result.rgbaBytes.get(lastBase + 2).toInt() and 0xFF)
    }

    @Test
    fun parseCustomDomain_normalizesIntoZeroTo255() {
        val cube = """
            LUT_3D_SIZE 2
            DOMAIN_MIN 0.0 0.0 0.0
            DOMAIN_MAX 2.0 2.0 2.0
            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            2.0 2.0 0.0
            0.0 0.0 2.0
            1.0 0.0 2.0
            0.0 2.0 2.0
            2.0 2.0 2.0
        """.trimIndent()

        val result = CubeLutParser.parse(ByteArrayInputStream(cube.toByteArray()))
        // Second entry (1.0 / 2.0 = 0.5 -> ~128)
        assertEquals(128, result.rgbaBytes.get(4).toInt() and 0xFF)
    }

    @Test
    fun parse1DLut_throwsIllegalArgument() {
        val cube1D = """
            LUT_1D_SIZE 4
            0.0 0.0 0.0
            0.3 0.3 0.3
            0.6 0.6 0.6
            1.0 1.0 1.0
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            CubeLutParser.parse(ByteArrayInputStream(cube1D.toByteArray()))
        }
    }

    @Test
    fun parseMismatchedCount_throwsIllegalArgument() {
        val badCube = """
            LUT_3D_SIZE 2
            0.0 0.0 0.0
            1.0 1.0 1.0
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            CubeLutParser.parse(ByteArrayInputStream(badCube.toByteArray()))
        }
    }
}
