package com.cleancam.pro.gl

import android.graphics.Bitmap
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import com.cleancam.pro.ai.SalientMaskResult
import com.cleancam.pro.model.BokehStrength
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Offscreen OpenGL ES 3.0 3-Pass Optical Disc Bokeh renderer:
 *  1) Downsample 4x pre-multiplied by inverse foreground mask (prevents foreground color haloing).
 *  2) 64-tap Vogel-spiral disc bokeh with linear-light highlight bloom at W/4 x H/4 (zero dotted ghosting).
 *  3) Full-res anti-aliased composite using smooth foreground mask.
 */
class LensBokehRenderer {

    private var eglCore: EglCore? = null
    private var pbufferSurface: EGLSurface? = null
    private var surfaceW = 0
    private var surfaceH = 0

    private var downsampleProg = 0
    private var bokehProg = 0
    private var compositeProg = 0

    private var vaoId = 0
    private var vboId = 0
    private var imageTexId = 0
    private var maskTexId = 0

    private var fboA = 0
    private var texA = 0
    private var fboB = 0
    private var texB = 0
    private var fboW = 0
    private var fboH = 0

    private var cachedMaskBuf: ByteBuffer? = null
    private var cachedOutBuf: ByteBuffer? = null

    @Synchronized
    fun applyLensBokeh(
        sourceBitmap: Bitmap,
        mask: SalientMaskResult,
        strength: BokehStrength
    ): Bitmap {
        if (strength == BokehStrength.OFF) {
            return sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val w = sourceBitmap.width
        val h = sourceBitmap.height
        val dsW = (w / 4).coerceAtLeast(64)
        val dsH = (h / 4).coerceAtLeast(64)

        ensureGl(w, h, dsW, dsH)
        val core = eglCore!!
        core.makeCurrent(pbufferSurface!!)

        // Upload source RGBA bitmap
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, imageTexId)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, sourceBitmap, 0)

        // Upload foreground alpha mask
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        val maskBuf = cachedMaskBuf?.takeIf { it.capacity() >= mask.alphaBytes.size }
            ?: ByteBuffer.allocateDirect(mask.alphaBytes.size).order(ByteOrder.nativeOrder()).also {
                cachedMaskBuf = it
            }
        maskBuf.clear()
        maskBuf.put(mask.alphaBytes)
        maskBuf.flip()
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, mask.width, mask.height, 0,
            GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, maskBuf
        )

        GLES30.glBindVertexArray(vaoId)

        // PASS 1: Downsample 4x into FBO_A weighted by background mask (eliminates foreground halo!)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboA)
        GLES30.glViewport(0, 0, dsW, dsH)
        GLES30.glUseProgram(downsampleProg)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(downsampleProg, "uImage"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(downsampleProg, "uMask"), 1)
        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(downsampleProg, "uSrcTexel"),
            1f / w.toFloat(),
            1f / h.toFloat()
        )
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // PASS 2: 64-tap Vogel-spiral disc bokeh on W/4 x H/4 FBO_A -> FBO_B
        val scaleFactor = minOf(w, h) / 1080f
        val radiusDs = (strength.blurRadiusPx * scaleFactor) / 4f
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboB)
        GLES30.glViewport(0, 0, dsW, dsH)
        GLES30.glUseProgram(bokehProg)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texA)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(bokehProg, "uBgDownsampled"), 2)
        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(bokehProg, "uTexelSize"),
            1f / dsW.toFloat(),
            1f / dsH.toFloat()
        )
        GLES30.glUniform1f(GLES30.glGetUniformLocation(bokehProg, "uBlurRadius"), radiusDs)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // PASS 3: Full-res composite onto default PBuffer surface
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glUseProgram(compositeProg)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texB)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(compositeProg, "uImage"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(compositeProg, "uMask"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(compositeProg, "uBokehTex"), 2)
        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(compositeProg, "uTexelSize"),
            1f / w.toFloat(),
            1f / h.toFloat()
        )
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glBindVertexArray(0)
        GLES30.glFinish()

        val outSize = w * h * 4
        val outBuf = cachedOutBuf?.takeIf { it.capacity() >= outSize }
            ?: ByteBuffer.allocateDirect(outSize).order(ByteOrder.nativeOrder()).also {
                cachedOutBuf = it
            }
        outBuf.clear()
        outBuf.limit(outSize)
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, outBuf)
        outBuf.rewind()

        val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBmp.copyPixelsFromBuffer(outBuf)
        return outBmp
    }

    private fun ensureGl(w: Int, h: Int, dsW: Int, dsH: Int) {
        if (eglCore == null) eglCore = EglCore()
        val core = eglCore!!
        if (pbufferSurface == null || surfaceW != w || surfaceH != h) {
            core.releaseSurface(pbufferSurface)
            pbufferSurface = core.createOffscreenSurface(w, h)
            surfaceW = w
            surfaceH = h
        }
        core.makeCurrent(pbufferSurface!!)

        if (downsampleProg == 0) {
            downsampleProg = GlShaders.compileProgram(FULLSCREEN_VERTEX, DOWNSAMPLE_FRAGMENT)
            bokehProg = GlShaders.compileProgram(FULLSCREEN_VERTEX, DISC_BOKEH_FRAGMENT)
            compositeProg = GlShaders.compileProgram(FULLSCREEN_VERTEX, COMPOSITE_FRAGMENT)

            val texs = IntArray(2)
            GLES30.glGenTextures(2, texs, 0)
            imageTexId = texs[0]
            maskTexId = texs[1]
            texs.forEach { configureLinearClampTex(it) }

            val vertices = floatArrayOf(
                -1f, -1f, 0f, 0f,
                 1f, -1f, 1f, 0f,
                -1f,  1f, 0f, 1f,
                 1f,  1f, 1f, 1f
            )
            val buf: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().put(vertices)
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

        if (fboA == 0 || fboW != dsW || fboH != dsH) {
            deleteFbos()
            fboW = dsW
            fboH = dsH
            val pairA = createFboTexture(dsW, dsH)
            fboA = pairA.first
            texA = pairA.second
            val pairB = createFboTexture(dsW, dsH)
            fboB = pairB.first
            texB = pairB.second
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }
    }

    private fun createFboTexture(w: Int, h: Int): Pair<Int, Int> {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        configureLinearClampTex(texs[0])
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texs[0], 0
        )
        return fbos[0] to texs[0]
    }

    private fun configureLinearClampTex(texId: Int) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun deleteFbos() {
        if (fboA != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(fboA), 0)
            fboA = 0
        }
        if (fboB != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(fboB), 0)
            fboB = 0
        }
        if (texA != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(texA), 0)
            texA = 0
        }
        if (texB != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(texB), 0)
            texB = 0
        }
    }

    @Synchronized
    fun release() {
        val core = eglCore ?: return
        pbufferSurface?.let {
            core.makeCurrent(it)
            deleteFbos()
            if (imageTexId != 0 || maskTexId != 0) {
                GLES30.glDeleteTextures(2, intArrayOf(imageTexId, maskTexId), 0)
            }
            if (vboId != 0) GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            if (vaoId != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            if (downsampleProg != 0) GLES30.glDeleteProgram(downsampleProg)
            if (bokehProg != 0) GLES30.glDeleteProgram(bokehProg)
            if (compositeProg != 0) GLES30.glDeleteProgram(compositeProg)
        }
        core.releaseSurface(pbufferSurface)
        core.release()
        pbufferSurface = null
        eglCore = null
        downsampleProg = 0
        bokehProg = 0
        compositeProg = 0
        cachedMaskBuf = null
        cachedOutBuf = null
    }

    companion object {
        private const val FULLSCREEN_VERTEX = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
out vec2 vTexCoord;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vTexCoord = aTexCoord;
}
"""

        // Pass 1: Pre-multiply background colors by (1 - fg) so foreground never bleeds into bokeh
        private const val DOWNSAMPLE_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vTexCoord;
uniform sampler2D uImage;
uniform sampler2D uMask;
uniform vec2 uSrcTexel;
out vec4 fragColor;

void main() {
    vec3 sumRgb = vec3(0.0);
    float sumBg = 0.0;
    for (int dy = -1; dy <= 1; dy += 2) {
        for (int dx = -1; dx <= 1; dx += 2) {
            vec2 uv = clamp(vTexCoord + vec2(float(dx), float(dy)) * uSrcTexel, 0.0, 1.0);
            vec3 c = texture(uImage, uv).rgb;
            float fg = texture(uMask, uv).r;
            float bg = 1.0 - smoothstep(0.25, 0.72, fg);
            sumRgb += c * bg;
            sumBg += bg;
        }
    }
    vec3 outRgb = (sumBg > 1e-4) ? (sumRgb / sumBg) : vec3(0.0);
    float outAlpha = clamp(sumBg * 0.25, 0.0, 1.0);
    fragColor = vec4(outRgb, outAlpha);
}
"""

        // Pass 2: 64-tap Vogel-spiral disc bokeh at 1/4 resolution (dense coverage, zero dotted ghosting)
        private const val DISC_BOKEH_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vTexCoord;
uniform sampler2D uBgDownsampled;
uniform vec2 uTexelSize;
uniform float uBlurRadius;
out vec4 fragColor;

const float GOLDEN_ANGLE = 2.39996323;
const int SAMPLES = 64;

void main() {
    vec4 center = texture(uBgDownsampled, vTexCoord);
    vec3 accColor = vec3(0.0);
    float accWeight = 0.0;

    for (int i = 0; i < SAMPLES; i++) {
        float fi = float(i) + 0.5;
        float r = sqrt(fi / float(SAMPLES)) * uBlurRadius;
        float theta = fi * GOLDEN_ANGLE;
        vec2 offset = vec2(cos(theta), sin(theta)) * r * uTexelSize;
        vec2 sampleUv = clamp(vTexCoord + offset, 0.0, 1.0);

        vec4 s = texture(uBgDownsampled, sampleUv);
        float bgPresence = s.a;
        if (bgPresence <= 1e-4) continue;
        float luma = dot(s.rgb, vec3(0.2126, 0.7152, 0.0722));
        float bloom = 1.0 + pow(luma, 3.0) * 2.4;
        float w = bgPresence * bloom;

        accColor += pow(s.rgb, vec3(2.2)) * w;
        accWeight += w;
    }

    vec3 bokehRgb = (accWeight > 1e-5)
        ? pow(clamp(accColor / accWeight, 0.0, 1.0), vec3(1.0 / 2.2))
        : center.rgb;
    fragColor = vec4(bokehRgb, max(center.a, 0.01));
}
"""

        // Pass 3: Clean full-res composite with anti-aliased foreground mask
        private const val COMPOSITE_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vTexCoord;
uniform sampler2D uImage;
uniform sampler2D uMask;
uniform sampler2D uBokehTex;
uniform vec2 uTexelSize;
out vec4 fragColor;

void main() {
    vec3 sharpColor = texture(uImage, vTexCoord).rgb;
    vec3 bokehColor = texture(uBokehTex, vTexCoord).rgb;

    float fgCenter = texture(uMask, vTexCoord).r;
    float fgUp = texture(uMask, vTexCoord + vec2(0.0, uTexelSize.y * 2.5)).r;
    float fgDn = texture(uMask, vTexCoord - vec2(0.0, uTexelSize.y * 2.5)).r;
    float fgLf = texture(uMask, vTexCoord - vec2(uTexelSize.x * 2.5, 0.0)).r;
    float fgRt = texture(uMask, vTexCoord + vec2(uTexelSize.x * 2.5, 0.0)).r;
    float smoothFg = clamp((fgCenter * 2.0 + fgUp + fgDn + fgLf + fgRt) / 6.0, 0.0, 1.0);

    float alpha = smoothstep(0.08, 0.92, smoothFg);
    fragColor = vec4(mix(bokehColor, sharpColor, alpha), 1.0);
}
"""
    }
}
