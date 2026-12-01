package com.cleancam.pro.gl

import android.graphics.Bitmap
import android.opengl.EGLSurface
import android.opengl.GLES30
import com.cleancam.pro.camera.YuvFrameData
import com.cleancam.pro.model.AspectRatioOption
import com.cleancam.pro.model.ColorGradingParams
import com.cleancam.pro.model.ColorProfile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

/**
 * Offscreen OpenGL ES 3.0 processor that executes the exact same GLSL color pipeline + 3D LUT
 * on captured YUV_420_888 still images without interfering with the 120Hz viewfinder thread.
 */
class StillGpuProcessor {

    private var eglCore: EglCore? = null
    private var pbufferSurface: EGLSurface? = null
    private var currentSurfaceW = 0
    private var currentSurfaceH = 0
    private var programId = 0
    private var vaoId = 0
    private var vboId = 0
    private val yuvTexIds = IntArray(3)
    private var lutTextureId = 0
    private var lutSize = 0
    private var hasLut = false
    private val pendingLut = AtomicReference<CubeLutData?>(null)
    private val clearLutFlag = AtomicBoolean(false)

    private var uTexYLoc = -1
    private var uTexULoc = -1
    private var uTexVLoc = -1
    private var uCropScaleLoc = -1
    private var uOrientationLoc = -1
    private var uMirrorLoc = -1
    private var uExposureOffsetLoc = -1
    private var uShadowLiftLoc = -1
    private var uSaturationLoc = -1
    private var uRedOrangeSatLoc = -1
    private var uWarmthLoc = -1
    private var uProfileModeLoc = -1
    private var uFilterPresetLoc = -1
    private var uPixelHdrPlusLoc = -1
    private var uLut3DLoc = -1
    private var uHasLutLoc = -1
    private var uLutSizeLoc = -1
    private var uLutIntensityLoc = -1

    // Reusable direct buffers to avoid 48MB GC/native churn during burst shots
    private val planeBufs = arrayOfNulls<ByteBuffer>(3)
    private var readbackBuf: ByteBuffer? = null

    fun setCubeLut(lut: CubeLutData?) {
        if (lut == null) {
            clearLutFlag.set(true)
            pendingLut.set(null)
        } else {
            clearLutFlag.set(false)
            pendingLut.set(lut)
        }
    }

    @Synchronized
    fun processYuvToBitmap(
        yuv: YuvFrameData,
        sensorOrientation: Int,
        isFront: Boolean,
        aspectRatio: AspectRatioOption,
        colorParams: ColorGradingParams
    ): Bitmap {
        val portraitBaseW = if (sensorOrientation == 90 || sensorOrientation == 270) yuv.height else yuv.width
        val portraitBaseH = if (sensorOrientation == 90 || sensorOrientation == 270) yuv.width else yuv.height

        val targetRatio = aspectRatio.widthRatio.toFloat() / aspectRatio.heightRatio.toFloat()
        val baseRatio = portraitBaseW.toFloat() / portraitBaseH.toFloat()

        val outW: Int
        val outH: Int
        val cropX: Float
        val cropY: Float
        if (baseRatio > targetRatio) {
            outH = portraitBaseH
            outW = (portraitBaseH * targetRatio).toInt().coerceAtLeast(2)
            cropX = outW.toFloat() / portraitBaseW.toFloat()
            cropY = 1f
        } else {
            outW = portraitBaseW
            outH = (portraitBaseW / targetRatio).toInt().coerceAtLeast(2)
            cropX = 1f
            cropY = outH.toFloat() / portraitBaseH.toFloat()
        }

        ensureGlContext(outW, outH)
        val core = eglCore!!
        val surf = pbufferSurface!!
        core.makeCurrent(surf)

        if (clearLutFlag.compareAndSet(true, false)) {
            hasLut = false
            lutSize = 0
        }
        pendingLut.getAndSet(null)?.let { lut ->
            GlShaders.uploadLut3DTexture(lutTextureId, lut)
            lutSize = lut.size
            hasLut = true
        }

        GLES30.glViewport(0, 0, outW, outH)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)

        uploadPlaneTexture(0, yuvTexIds[0], yuv.width, yuv.height, yuv.yBytes)
        uploadPlaneTexture(1, yuvTexIds[1], yuv.width / 2, yuv.height / 2, yuv.uBytes)
        uploadPlaneTexture(2, yuvTexIds[2], yuv.width / 2, yuv.height / 2, yuv.vBytes)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)

        GLES30.glUseProgram(programId)
        GLES30.glUniform1i(uTexYLoc, 0)
        GLES30.glUniform1i(uTexULoc, 1)
        GLES30.glUniform1i(uTexVLoc, 2)
        GLES30.glUniform1i(uLut3DLoc, 3)
        GLES30.glUniform2f(uCropScaleLoc, cropX, cropY)
        GLES30.glUniform1i(uOrientationLoc, sensorOrientation)
        GLES30.glUniform1i(uMirrorLoc, if (isFront) 1 else 0)

        GLES30.glUniform1f(uExposureOffsetLoc, colorParams.exposureOffset)
        GLES30.glUniform1f(uShadowLiftLoc, colorParams.shadowLift)
        GLES30.glUniform1f(uSaturationLoc, colorParams.saturation)
        GLES30.glUniform1f(uRedOrangeSatLoc, colorParams.redOrangeSaturation)
        GLES30.glUniform1f(uWarmthLoc, colorParams.warmth)
        val profileIdx = when (colorParams.profile) {
            ColorProfile.CLEAN_NATURAL -> 0
            ColorProfile.PORTRAIT_SKIN -> 1
            ColorProfile.NEUTRAL_FLAT -> 2
            ColorProfile.CUSTOM_LUT -> 3
        }
        GLES30.glUniform1i(uProfileModeLoc, profileIdx)
        GLES30.glUniform1i(uFilterPresetLoc, colorParams.filterPreset.shaderId)
        GLES30.glUniform1i(uPixelHdrPlusLoc, if (colorParams.googleHdrPlusEnabled) 1 else 0)
        GLES30.glUniform1i(uHasLutLoc, if (hasLut) 1 else 0)
        GLES30.glUniform1f(uLutSizeLoc, lutSize.toFloat().coerceAtLeast(2f))
        GLES30.glUniform1f(uLutIntensityLoc, colorParams.lutIntensity)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        GLES30.glFinish()

        val neededReadBytes = outW * outH * 4
        val pixelBuf = readbackBuf?.takeIf { it.capacity() >= neededReadBytes }
            ?: ByteBuffer.allocateDirect(neededReadBytes).order(ByteOrder.nativeOrder()).also {
                readbackBuf = it
            }
        pixelBuf.clear()
        pixelBuf.limit(neededReadBytes)
        GLES30.glReadPixels(0, 0, outW, outH, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixelBuf)
        pixelBuf.rewind()

        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(pixelBuf)
        return bitmap
    }

    private fun uploadPlaneTexture(unit: Int, texId: Int, w: Int, h: Int, data: ByteArray) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        val count = min(data.size, w * h)
        val bb = planeBufs[unit]?.takeIf { it.capacity() >= count }
            ?: ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder()).also {
                planeBufs[unit] = it
            }
        bb.clear()
        bb.put(data, 0, count)
        bb.flip()
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, w, h, 0,
            GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, bb
        )
    }

    private fun ensureGlContext(width: Int, height: Int) {
        if (eglCore == null) {
            eglCore = EglCore()
        }
        val core = eglCore!!
        if (pbufferSurface == null || currentSurfaceW != width || currentSurfaceH != height) {
            core.releaseSurface(pbufferSurface)
            pbufferSurface = core.createOffscreenSurface(width, height)
            currentSurfaceW = width
            currentSurfaceH = height
            core.makeCurrent(pbufferSurface!!)
        } else {
            core.makeCurrent(pbufferSurface!!)
        }

        if (programId == 0) {
            programId = GlShaders.compileProgram(
                GlShaders.STILL_VERTEX_SHADER,
                GlShaders.STILL_YUV_FRAGMENT_SHADER
            )
            uTexYLoc = GLES30.glGetUniformLocation(programId, "uTexY")
            uTexULoc = GLES30.glGetUniformLocation(programId, "uTexU")
            uTexVLoc = GLES30.glGetUniformLocation(programId, "uTexV")
            uCropScaleLoc = GLES30.glGetUniformLocation(programId, "uCropScale")
            uOrientationLoc = GLES30.glGetUniformLocation(programId, "uOrientation")
            uMirrorLoc = GLES30.glGetUniformLocation(programId, "uMirror")
            uExposureOffsetLoc = GLES30.glGetUniformLocation(programId, "uExposureOffset")
            uShadowLiftLoc = GLES30.glGetUniformLocation(programId, "uShadowLift")
            uSaturationLoc = GLES30.glGetUniformLocation(programId, "uSaturation")
            uRedOrangeSatLoc = GLES30.glGetUniformLocation(programId, "uRedOrangeSat")
            uWarmthLoc = GLES30.glGetUniformLocation(programId, "uWarmth")
            uProfileModeLoc = GLES30.glGetUniformLocation(programId, "uProfileMode")
            uFilterPresetLoc = GLES30.glGetUniformLocation(programId, "uFilterPreset")
            uPixelHdrPlusLoc = GLES30.glGetUniformLocation(programId, "uPixelHdrPlus")
            uLut3DLoc = GLES30.glGetUniformLocation(programId, "uLut3D")
            uHasLutLoc = GLES30.glGetUniformLocation(programId, "uHasLut")
            uLutSizeLoc = GLES30.glGetUniformLocation(programId, "uLutSize")
            uLutIntensityLoc = GLES30.glGetUniformLocation(programId, "uLutIntensity")

            GLES30.glGenTextures(3, yuvTexIds, 0)
            yuvTexIds.forEach { id ->
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            }

            val lutIds = IntArray(1)
            GLES30.glGenTextures(1, lutIds, 0)
            lutTextureId = lutIds[0]

            setupQuad()
        }
    }

    private fun setupQuad() {
        val vertices = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        val buf: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
        buf.position(0)

        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vaoId = vaos[0]
        vboId = vbos[0]

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, buf, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    @Synchronized
    fun release() {
        val core = eglCore ?: return
        pbufferSurface?.let {
            core.makeCurrent(it)
            GLES30.glDeleteTextures(3, yuvTexIds, 0)
            if (lutTextureId != 0) GLES30.glDeleteTextures(1, intArrayOf(lutTextureId), 0)
            if (vboId != 0) GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            if (vaoId != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            if (programId != 0) GLES30.glDeleteProgram(programId)
        }
        core.releaseSurface(pbufferSurface)
        core.release()
        pbufferSurface = null
        eglCore = null
        programId = 0
        lutTextureId = 0
        vaoId = 0
        vboId = 0
        readbackBuf = null
        planeBufs.fill(null)
    }
}
