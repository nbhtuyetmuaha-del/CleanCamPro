package com.cleancam.pro.gl

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class CubeLutData(
    val title: String,
    val size: Int,
    val rgbaBytes: ByteBuffer
)

object CubeLutParser {

    fun parse(inputStream: InputStream, fallbackTitle: String = "Custom LUT"): CubeLutData {
        var title = fallbackTitle
        var lutSize = -1
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)
        val values = ArrayList<Float>(33 * 33 * 33 * 3)

        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
            var line = reader.readLine()
            while (line != null) {
                val trimmed = line.trim()
                if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                    when {
                        trimmed.startsWith("TITLE", ignoreCase = true) -> {
                            title = trimmed.substringAfter("TITLE", "")
                                .trim()
                                .trim('"')
                                .ifEmpty { fallbackTitle }
                        }
                        trimmed.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                            val parts = trimmed.split(Regex("\\s+"))
                            require(parts.size >= 2) { "Invalid LUT_3D_SIZE line: $trimmed" }
                            lutSize = parts[1].toInt()
                            require(lutSize in 2..65) { "Unsupported LUT_3D_SIZE: $lutSize" }
                        }
                        trimmed.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
                            throw IllegalArgumentException("Chỉ hỗ trợ 3D LUT (.cube với LUT_3D_SIZE)")
                        }
                        trimmed.startsWith("DOMAIN_MIN", ignoreCase = true) -> {
                            val parts = trimmed.split(Regex("\\s+"))
                            if (parts.size >= 4) {
                                domainMin[0] = parts[1].toFloat()
                                domainMin[1] = parts[2].toFloat()
                                domainMin[2] = parts[3].toFloat()
                            }
                        }
                        trimmed.startsWith("DOMAIN_MAX", ignoreCase = true) -> {
                            val parts = trimmed.split(Regex("\\s+"))
                            if (parts.size >= 4) {
                                domainMax[0] = parts[1].toFloat()
                                domainMax[1] = parts[2].toFloat()
                                domainMax[2] = parts[3].toFloat()
                            }
                        }
                        else -> {
                            val parts = trimmed.split(Regex("\\s+"))
                            if (parts.size >= 3) {
                                val r = parts[0].toFloatOrNull()
                                val g = parts[1].toFloatOrNull()
                                val b = parts[2].toFloatOrNull()
                                if (r != null && g != null && b != null) {
                                    values.add(r)
                                    values.add(g)
                                    values.add(b)
                                }
                            }
                        }
                    }
                }
                line = reader.readLine()
            }
        }

        require(lutSize > 0) { "File .cube thiếu LUT_3D_SIZE" }
        val expectedEntries = lutSize * lutSize * lutSize
        require(values.size == expectedEntries * 3) {
            "Số dòng RGB không khớp LUT_3D_SIZE=$lutSize (cần $expectedEntries, có ${values.size / 3})"
        }

        val spanR = (domainMax[0] - domainMin[0]).let { if (it <= 1e-5f) 1f else it }
        val spanG = (domainMax[1] - domainMin[1]).let { if (it <= 1e-5f) 1f else it }
        val spanB = (domainMax[2] - domainMin[2]).let { if (it <= 1e-5f) 1f else it }

        // Pack into RGBA8 ByteBuffer for universal OpenGL ES 3.0 GL_TEXTURE_3D trilinear filtering
        val buf = ByteBuffer.allocateDirect(expectedEntries * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until expectedEntries) {
            val base = i * 3
            val nr = ((values[base] - domainMin[0]) / spanR).coerceIn(0f, 1f)
            val ng = ((values[base + 1] - domainMin[1]) / spanG).coerceIn(0f, 1f)
            val nb = ((values[base + 2] - domainMin[2]) / spanB).coerceIn(0f, 1f)

            buf.put((nr * 255f).roundToInt().coerceIn(0, 255).toByte())
            buf.put((ng * 255f).roundToInt().coerceIn(0, 255).toByte())
            buf.put((nb * 255f).roundToInt().coerceIn(0, 255).toByte())
            buf.put(255.toByte())
        }
        buf.rewind()
        return CubeLutData(title = title, size = lutSize, rgbaBytes = buf)
    }
}
