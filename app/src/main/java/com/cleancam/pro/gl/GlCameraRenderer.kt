package com.cleancam.pro.gl

import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import com.cleancam.pro.model.AspectRatioOption
import com.cleancam.pro.model.ColorGradingParams
import com.cleancam.pro.model.ColorProfile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class GlCameraRenderer(
    private val onCameraSurfaceReady: (Surface) -> Unit
) {
    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglCore: EglCore? = null
    private var windowSurface: EGLSurface? = null
    private var displaySurfaceRef: Surface? = null

    // Video encoder EGLSurface (shares exact GLSL shader & 3D LUT with preview!)
    private var videoEglSurface: EGLSurface? = null
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0
    private var videoRecorderRef: GlVideoRecorder? = null

    private var programId: Int = 0
    private var oesTextureId: Int = 0
    private var lutTextureId: Int = 0
    private var lutSize: Int = 0
    private var hasLut: Boolean = false
    private val pendingLut = AtomicReference<CubeLutData?>(null)
    private val clearLutFlag = AtomicBoolean(false)

    private var surfaceTexture: SurfaceTexture? = null
    private var cameraInputSurface: Surface? = null

    private var vboId: Int = 0
    private var vaoId: Int = 0

    private var viewportW: Int = 0
    private var viewportH: Int = 0
    private var cameraBufferSize: Size = Size(1440, 1080)
    private var aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3

    private val colorParamsRef = AtomicReference(ColorGradingParams())
    private val texMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val frameAvailable = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    // Uniform locations
    private var uTexMatrixLoc = -1
    private var uCropScaleLoc = -1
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
    private var uTextureLoc = -1

    fun attachPreviewSurface(surface: Surface, width: Int, height: Int) {
        startThreadIfNeeded()
        released.set(false)
        glHandler?.post {
            viewportW = width
            viewportH = height
            if (eglCore == null) {
                initGl()
            }
            if (displaySurfaceRef !== surface) {
                eglCore?.releaseSurface(windowSurface)
                windowSurface = eglCore?.createWindowSurface(surface)
                displaySurfaceRef = surface
            }
            windowSurface?.let { eglCore?.makeCurrent(it) }
            GLES30.glViewport(0, 0, width, height)
            cameraInputSurface?.let { onCameraSurfaceReady(it) }
        }
    }

    fun resizePreview(width: Int, height: Int) {
        glHandler?.post {
            viewportW = width
            viewportH = height
            windowSurface?.let {
                eglCore?.makeCurrent(it)
                GLES30.glViewport(0, 0, width, height)
            }
        }
    }

    fun setCameraBufferSize(size: Size) {
        cameraBufferSize = size
        glHandler?.post {
            surfaceTexture?.setDefaultBufferSize(size.width, size.height)
        }
    }

    fun setAspectRatio(ratio: AspectRatioOption) {
        aspectRatio = ratio
    }

    fun updateColorParams(params: ColorGradingParams) {
        colorParamsRef.set(params)
    }

    fun setCubeLut(lut: CubeLutData?) {
        if (lut == null) {
            clearLutFlag.set(true)
            pendingLut.set(null)
        } else {
            clearLutFlag.set(false)
            pendingLut.set(lut)
        }
    }

    fun attachVideoSurface(recorder: GlVideoRecorder, surface: Surface, width: Int, height: Int) {
        glHandler?.post {
            val core = eglCore ?: return@post
            core.releaseSurface(videoEglSurface)
            videoEglSurface = core.createWindowSurface(surface)
            videoWidth = width
            videoHeight = height
            videoRecorderRef = recorder
        }
    }

    fun detachVideoSurface(onDetached: (() -> Unit)? = null) {
        glHandler?.post {
            videoRecorderRef = null
            eglCore?.releaseSurface(videoEglSurface)
            videoEglSurface = null
            onDetached?.invoke()
        }
    }

    fun detachPreviewSurface() {
        glHandler?.post {
            eglCore?.releaseSurface(windowSurface)
            windowSurface = null
            displaySurfaceRef = null
        }
    }

    fun release() {
        released.set(true)
        val thread = glThread
        val handler = glHandler
        if (handler != null) {
            handler.post {
                releaseGlInternal()
                thread?.quitSafely()
            }
            runCatching { thread?.join(600) }
        }
        glThread = null
        glHandler = null
    }

    private fun startThreadIfNeeded() {
        if (glThread == null) {
            glThread = HandlerThread("CleanCamGlThread").apply { start() }
            glHandler = Handler(glThread!!.looper)
        }
    }

    private fun initGl() {
        val core = EglCore()
        eglCore = core

        val tempOffscreen = core.createOffscreenSurface(1, 1)
        core.makeCurrent(tempOffscreen)

        programId = GlShaders.compileProgram(
            GlShaders.PREVIEW_VERTEX_SHADER,
            GlShaders.PREVIEW_FRAGMENT_SHADER
        )
        uTextureLoc = GLES30.glGetUniformLocation(programId, "uTexture")
        uTexMatrixLoc = GLES30.glGetUniformLocation(programId, "uTexMatrix")
        uCropScaleLoc = GLES30.glGetUniformLocation(programId, "uCropScale")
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

        val texIds = IntArray(2)
        GLES30.glGenTextures(2, texIds, 0)
        oesTextureId = texIds[0]
        lutTextureId = texIds[1]

        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        setupQuadVao()

        val st = SurfaceTexture(oesTextureId).apply {
            setDefaultBufferSize(cameraBufferSize.width, cameraBufferSize.height)
            setOnFrameAvailableListener({
                frameAvailable.set(true)
                if (!released.get()) {
                    glHandler?.post { drawFrame() }
                }
            }, glHandler)
        }
        surfaceTexture = st
        cameraInputSurface = Surface(st)

        core.releaseSurface(tempOffscreen)
    }

    private fun setupQuadVao() {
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

    private fun drawFrame() {
        val core = eglCore ?: return
        val surface = windowSurface ?: return
        val st = surfaceTexture ?: return
        if (released.get()) return

        core.makeCurrent(surface)
        if (frameAvailable.compareAndSet(true, false)) {
            runCatching {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
            }
        }

        // Upload pending 3D LUT if changed
        if (clearLutFlag.compareAndSet(true, false)) {
            hasLut = false
            lutSize = 0
        }
        pendingLut.getAndSet(null)?.let { lut ->
            GlShaders.uploadLut3DTexture(lutTextureId, lut)
            lutSize = lut.size
            hasLut = true
        }

        // 1. Render to 120Hz Preview Surface
        renderSceneToCurrentTarget(viewportW, viewportH)
        core.swapBuffers(surface)

        // 2. Render identical Color Pipeline + LUT directly into Video MediaCodec EGLSurface
        val vSurf = videoEglSurface
        val recorder = videoRecorderRef
        if (vSurf != null && recorder != null && !recorder.isCurrentlyPaused()) {
            core.makeCurrent(vSurf)
            renderSceneToCurrentTarget(videoWidth, videoHeight)
            core.setPresentationTime(vSurf, recorder.computeAdjustedPtsNs(System.nanoTime()))
            core.swapBuffers(vSurf)
        }
    }

    private fun renderSceneToCurrentTarget(targetW: Int, targetH: Int) {
        GLES30.glViewport(0, 0, targetW, targetH)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        GLES30.glUseProgram(programId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES30.glUniform1i(uTextureLoc, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
        GLES30.glUniform1i(uLut3DLoc, 1)

        GLES30.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)

        val (scaleX, scaleY) = computeCropScale(targetW, targetH)
        GLES30.glUniform2f(uCropScaleLoc, scaleX, scaleY)

        val p = colorParamsRef.get()
        GLES30.glUniform1f(uExposureOffsetLoc, p.exposureOffset)
        GLES30.glUniform1f(uShadowLiftLoc, p.shadowLift)
        GLES30.glUniform1f(uSaturationLoc, p.saturation)
        GLES30.glUniform1f(uRedOrangeSatLoc, p.redOrangeSaturation)
        GLES30.glUniform1f(uWarmthLoc, p.warmth)
        val profileIdx = when (p.profile) {
            ColorProfile.CLEAN_NATURAL -> 0
            ColorProfile.PORTRAIT_SKIN -> 1
            ColorProfile.NEUTRAL_FLAT -> 2
            ColorProfile.CUSTOM_LUT -> 3
        }
        GLES30.glUniform1i(uProfileModeLoc, profileIdx)
        GLES30.glUniform1i(uFilterPresetLoc, p.filterPreset.shaderId)
        GLES30.glUniform1i(uPixelHdrPlusLoc, if (p.googleHdrPlusEnabled) 1 else 0)
        GLES30.glUniform1i(uHasLutLoc, if (hasLut) 1 else 0)
        GLES30.glUniform1f(uLutSizeLoc, lutSize.toFloat().coerceAtLeast(2f))
        GLES30.glUniform1f(uLutIntensityLoc, p.lutIntensity)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    private fun computeCropScale(targetW: Int, targetH: Int): Pair<Float, Float> {
        if (targetW <= 0 || targetH <= 0) return 1f to 1f
        val cameraPortraitAspect = cameraBufferSize.height.toFloat() / cameraBufferSize.width.toFloat()
        val viewAspect = targetW.toFloat() / targetH.toFloat()
        return if (viewAspect > cameraPortraitAspect) {
            1f to (cameraPortraitAspect / viewAspect)
        } else {
            (viewAspect / cameraPortraitAspect) to 1f
        }
    }

    private fun releaseGlInternal() {
        eglCore?.releaseSurface(videoEglSurface)
        videoEglSurface = null
        eglCore?.releaseSurface(windowSurface)
        windowSurface = null
        displaySurfaceRef = null

        cameraInputSurface?.release()
        cameraInputSurface = null
        surfaceTexture?.release()
        surfaceTexture = null

        if (oesTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
            oesTextureId = 0
        }
        if (lutTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(lutTextureId), 0)
            lutTextureId = 0
        }
        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
        if (programId != 0) {
            GLES30.glDeleteProgram(programId)
            programId = 0
        }
        eglCore?.release()
        eglCore = null
    }
}
