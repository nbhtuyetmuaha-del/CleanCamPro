package com.cleancam.pro.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class SalientMaskResult(
    val width: Int,
    val height: Int,
    val alphaBytes: ByteArray
)

/**
 * 100% Offline Stock-Camera-Style Portrait & Product Bokeh Engine.
 *
 * Combines:
 * 1. `u2netp.tflite` (Salient object segmentation for razor-sharp product/subject boundaries).
 * 2. `midas_small_256_fp16.tflite` (GPU-accelerated relative inverse depth map so hands/fingers
 *    holding the product at the same focal plane stay 100% sharp while background blurs by depth).
 * 3. RGB-guided Joint Bilateral Refinement to snap depth boundaries tightly to fingers and edges.
 */
class SalientBokehEngine(private val context: Context) {

    private var u2Interpreter: Interpreter? = null
    private var u2Delegate: Delegate? = null
    private var u2IsNchw = false
    private var u2InW = 320
    private var u2InH = 320
    private var u2OutW = 320
    private var u2OutH = 320
    private var u2OutCount = 1
    private var u2InBuf: ByteBuffer? = null
    private var u2OutBufs: MutableMap<Int, Any>? = null

    private var depthInterpreter: Interpreter? = null
    private var depthDelegate: Delegate? = null
    private var depthInW = 256
    private var depthInH = 256
    private var depthOutW = 256
    private var depthOutH = 256
    private var depthInBuf: ByteBuffer? = null
    private var depthOutBuf: ByteBuffer? = null

    @Synchronized
    fun warmUp() {
        runCatching { ensureU2NetInitialized() }
        runCatching { ensureDepthInitialized() }
    }

    @Synchronized
    private fun ensureU2NetInitialized() {
        if (u2Interpreter != null) return
        val modelBuffer = loadModelFile("u2netp.tflite")
        val (interp, del) = createBestInterpreter(modelBuffer, preferGpu = true)
        u2Interpreter = interp
        u2Delegate = del

        val inTensor = interp.getInputTensor(0)
        val inShape = inTensor.shape()
        if (inShape.size == 4 && inShape[1] == 3) {
            u2IsNchw = true
            u2InH = inShape[2]
            u2InW = inShape[3]
        } else if (inShape.size == 4) {
            u2IsNchw = false
            u2InH = inShape[1]
            u2InW = inShape[2]
        }

        u2OutCount = interp.outputTensorCount
        val outShape = interp.getOutputTensor(0).shape()
        if (outShape.size == 4 && outShape[1] == 1) {
            u2OutH = outShape[2]
            u2OutW = outShape[3]
        } else if (outShape.size == 4) {
            u2OutH = outShape[1]
            u2OutW = outShape[2]
        } else {
            u2OutH = u2InH
            u2OutW = u2InW
        }

        val byteCount = if (inTensor.dataType() == DataType.FLOAT32) 4 * 3 * u2InW * u2InH else 3 * u2InW * u2InH
        u2InBuf = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())

        val outs = HashMap<Int, Any>()
        for (i in 0 until u2OutCount) {
            val elems = interp.getOutputTensor(i).numElements()
            outs[i] = ByteBuffer.allocateDirect(elems * 4).order(ByteOrder.nativeOrder())
        }
        u2OutBufs = outs
    }

    @Synchronized
    private fun ensureDepthInitialized() {
        if (depthInterpreter != null) return
        val modelBuffer = loadModelFile("midas_small_256_fp16.tflite")
        val (interp, del) = createBestInterpreter(modelBuffer, preferGpu = true)
        depthInterpreter = interp
        depthDelegate = del

        val inShape = interp.getInputTensor(0).shape() // [1, 256, 256, 3]
        if (inShape.size == 4) {
            depthInH = inShape[1]
            depthInW = inShape[2]
        }
        val outTensor = interp.getOutputTensor(0)
        val outShape = outTensor.shape() // [1, 256, 256] or [1, 256, 256, 1]
        if (outShape.size >= 3) {
            depthOutH = outShape[1]
            depthOutW = outShape[2]
        }
        depthInBuf = ByteBuffer.allocateDirect(4 * 3 * depthInW * depthInH).order(ByteOrder.nativeOrder())
        depthOutBuf = ByteBuffer.allocateDirect(outTensor.numElements() * 4).order(ByteOrder.nativeOrder())
    }

    private fun createBestInterpreter(modelBuffer: MappedByteBuffer, preferGpu: Boolean): Pair<Interpreter, Delegate?> {
        val options = Interpreter.Options().apply {
            setNumThreads(4)
            setUseXNNPACK(true)
        }
        var chosenDelegate: Delegate? = null
        if (preferGpu) {
            try {
                val compat = CompatibilityList()
                if (compat.isDelegateSupportedOnThisDevice) {
                    chosenDelegate = GpuDelegate()
                    options.addDelegate(chosenDelegate)
                }
            } catch (_: Throwable) {
                chosenDelegate = null
            }
        }
        return try {
            Interpreter(modelBuffer, options) to chosenDelegate
        } catch (_: Throwable) {
            runCatching { chosenDelegate?.close() }
            chosenDelegate = null
            val fallbackOpts = Interpreter.Options().apply {
                setNumThreads(4)
                setUseXNNPACK(true)
                try {
                    val nnapi = NnApiDelegate()
                    chosenDelegate = nnapi
                    addDelegate(nnapi)
                } catch (_: Throwable) {
                }
            }
            try {
                Interpreter(modelBuffer, fallbackOpts) to chosenDelegate
            } catch (_: Throwable) {
                runCatching { chosenDelegate?.close() }
                Interpreter(modelBuffer, Interpreter.Options().setNumThreads(4).setUseXNNPACK(true)) to null
            }
        }
    }

    @Synchronized
    fun segmentForeground(
        sourceBitmap: Bitmap,
        focusPointNormalized: Pair<Float, Float>? = null
    ): SalientMaskResult {
        ensureU2NetInitialized()
        val u2Res = runU2NetSaliency(sourceBitmap)
        val depthRes = runCatching {
            ensureDepthInitialized()
            runMidasDepth(sourceBitmap, u2Res.cropW, u2Res.cropH)
        }.getOrNull()

        val w = u2Res.cropW
        val h = u2Res.cropH
        val finalMask = if (depthRes != null) {
            fuseDepthAndSaliencyStockStyle(
                saliency = u2Res.saliency,
                inverseDepth = depthRes,
                argbPixels = u2Res.pixels,
                w = w,
                h = h,
                focusPointNormalized = focusPointNormalized
            )
        } else {
            refineMaskWithConnectedHandContinuity(u2Res.saliency, u2Res.pixels, w, h)
        }

        val alphaBytes = ByteArray(finalMask.size)
        for (i in finalMask.indices) {
            alphaBytes[i] = (finalMask[i] * 255f).toInt().coerceIn(0, 255).toByte()
        }
        return SalientMaskResult(w, h, alphaBytes)
    }

    private data class U2NetCropOutput(
        val cropW: Int,
        val cropH: Int,
        val saliency: FloatArray,
        val pixels: IntArray
    )

    private fun runU2NetSaliency(sourceBitmap: Bitmap): U2NetCropOutput {
        val interp = u2Interpreter!!
        val inBuf = u2InBuf!!
        val outs = u2OutBufs!!

        val srcW = sourceBitmap.width.toFloat()
        val srcH = sourceBitmap.height.toFloat()
        val scale = min(u2InW / srcW, u2InH / srcH)
        val drawW = srcW * scale
        val drawH = srcH * scale
        val padX = (u2InW - drawW) * 0.5f
        val padY = (u2InH - drawH) * 0.5f

        val letterboxed = Bitmap.createBitmap(u2InW, u2InH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(letterboxed)
        canvas.drawColor(Color.rgb(123, 116, 104))
        canvas.drawBitmap(sourceBitmap, null, RectF(padX, padY, padX + drawW, padY + drawH), Paint(Paint.FILTER_BITMAP_FLAG))

        val pixels = IntArray(u2InW * u2InH)
        letterboxed.getPixels(pixels, 0, u2InW, 0, 0, u2InW, u2InH)
        letterboxed.recycle()

        fillImageNetFloatBuffer(pixels, inBuf, u2InW, u2InH, u2IsNchw)
        outs.values.forEach { (it as ByteBuffer).rewind() }
        interp.runForMultipleInputsOutputs(arrayOf(inBuf), outs)

        val d0Buf = outs[0] as ByteBuffer
        d0Buf.rewind()
        val rawFloats = FloatArray(u2OutW * u2OutH)
        d0Buf.asFloatBuffer().get(rawFloats)

        var minV = Float.MAX_VALUE
        var maxV = -Float.MAX_VALUE
        for (v in rawFloats) {
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        val needsSigmoid = (minV < -0.05f || maxV > 1.05f)

        val normFloats = FloatArray(rawFloats.size)
        var nMin = Float.MAX_VALUE
        var nMax = -Float.MAX_VALUE
        for (i in rawFloats.indices) {
            val v = if (needsSigmoid) (1f / (1f + exp(-rawFloats[i]))) else rawFloats[i]
            normFloats[i] = v
            if (v < nMin) nMin = v
            if (v > nMax) nMax = v
        }
        val span = (nMax - nMin).let { if (it < 1e-5f) 1f else it }
        for (i in normFloats.indices) {
            normFloats[i] = ((normFloats[i] - nMin) / span).coerceIn(0f, 1f)
        }

        val cropX = (padX * u2OutW / u2InW).toInt().coerceIn(0, u2OutW - 2)
        val cropY = (padY * u2OutH / u2InH).toInt().coerceIn(0, u2OutH - 2)
        val cropW = (drawW * u2OutW / u2InW).toInt().coerceIn(2, u2OutW - cropX)
        val cropH = (drawH * u2OutH / u2InH).toInt().coerceIn(2, u2OutH - cropY)

        val croppedMask = FloatArray(cropW * cropH)
        val croppedPixels = IntArray(cropW * cropH)
        for (y in 0 until cropH) {
            val srcY = cropY + y
            val srcRow = srcY * u2OutW
            val dstRow = y * cropW
            for (x in 0 until cropW) {
                val srcX = cropX + x
                croppedMask[dstRow + x] = normFloats[srcRow + srcX]
                croppedPixels[dstRow + x] = pixels[srcY * u2InW + srcX]
            }
        }
        return U2NetCropOutput(cropW, cropH, croppedMask, croppedPixels)
    }

    private fun runMidasDepth(sourceBitmap: Bitmap, targetW: Int, targetH: Int): FloatArray {
        val interp = depthInterpreter!!
        val inBuf = depthInBuf!!
        val outBuf = depthOutBuf!!

        val srcW = sourceBitmap.width.toFloat()
        val srcH = sourceBitmap.height.toFloat()
        val scale = min(depthInW / srcW, depthInH / srcH)
        val drawW = srcW * scale
        val drawH = srcH * scale
        val padX = (depthInW - drawW) * 0.5f
        val padY = (depthInH - drawH) * 0.5f

        val letterboxed = Bitmap.createBitmap(depthInW, depthInH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(letterboxed)
        canvas.drawColor(Color.rgb(123, 116, 104))
        canvas.drawBitmap(sourceBitmap, null, RectF(padX, padY, padX + drawW, padY + drawH), Paint(Paint.FILTER_BITMAP_FLAG))

        val pixels = IntArray(depthInW * depthInH)
        letterboxed.getPixels(pixels, 0, depthInW, 0, 0, depthInW, depthInH)
        letterboxed.recycle()

        fillImageNetFloatBuffer(pixels, inBuf, depthInW, depthInH, isNchw = false)
        outBuf.rewind()
        interp.run(inBuf, outBuf)

        outBuf.rewind()
        val rawDepth = FloatArray(depthOutW * depthOutH)
        outBuf.asFloatBuffer().get(rawDepth)

        // Extract valid cropped region first so padding never biases percentile normalization
        val cropX = (padX * depthOutW / depthInW).toInt().coerceIn(0, depthOutW - 2)
        val cropY = (padY * depthOutH / depthInH).toInt().coerceIn(0, depthOutH - 2)
        val cropW = (drawW * depthOutW / depthInW).toInt().coerceIn(2, depthOutW - cropX)
        val cropH = (drawH * depthOutH / depthInH).toInt().coerceIn(2, depthOutH - cropY)

        val cropped = FloatArray(cropW * cropH)
        for (y in 0 until cropH) {
            val srcRow = (cropY + y) * depthOutW + cropX
            System.arraycopy(rawDepth, srcRow, cropped, y * cropW, cropW)
        }

        // Robust 2nd-98th percentile normalization -> [0..1] (near = 1.0, far = 0.0)
        val sorted = cropped.copyOf().apply { sort() }
        val pLow = sorted[(sorted.size * 0.02f).toInt().coerceIn(0, sorted.lastIndex)]
        val pHigh = sorted[(sorted.size * 0.98f).toInt().coerceIn(0, sorted.lastIndex)]
        val span = (pHigh - pLow).let { if (it < 1e-5f) 1f else it }

        for (i in cropped.indices) {
            cropped[i] = ((cropped[i] - pLow) / span).coerceIn(0f, 1f)
        }

        // Bilinearly resample depth map to match targetW x targetH (U2-Net crop size)
        if (cropW == targetW && cropH == targetH) return cropped
        val resampled = FloatArray(targetW * targetH)
        val xScale = (cropW - 1f) / (targetW - 1f).coerceAtLeast(1f)
        val yScale = (cropH - 1f) / (targetH - 1f).coerceAtLeast(1f)
        for (y in 0 until targetH) {
            val sy = y * yScale
            val y0 = sy.toInt().coerceIn(0, cropH - 1)
            val y1 = min(cropH - 1, y0 + 1)
            val fy = sy - y0
            for (x in 0 until targetW) {
                val sx = x * xScale
                val x0 = sx.toInt().coerceIn(0, cropW - 1)
                val x1 = min(cropW - 1, x0 + 1)
                val fx = sx - x0
                val d00 = cropped[y0 * cropW + x0]
                val d10 = cropped[y0 * cropW + x1]
                val d01 = cropped[y1 * cropW + x0]
                val d11 = cropped[y1 * cropW + x1]
                val top = d00 + (d10 - d00) * fx
                val bot = d01 + (d11 - d01) * fx
                resampled[y * targetW + x] = top + (bot - top) * fy
            }
        }
        return resampled
    }

    private fun fillImageNetFloatBuffer(
        pixels: IntArray,
        inBuf: ByteBuffer,
        w: Int,
        h: Int,
        isNchw: Boolean
    ) {
        inBuf.rewind()
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val floatBuf = inBuf.asFloatBuffer()
        if (isNchw) {
            val planeSize = w * h
            for (i in 0 until planeSize) {
                val p = pixels[i]
                floatBuf.put(i, (((p shr 16) and 0xFF) / 255f - mean[0]) / std[0])
                floatBuf.put(planeSize + i, (((p shr 8) and 0xFF) / 255f - mean[1]) / std[1])
                floatBuf.put(2 * planeSize + i, ((p and 0xFF) / 255f - mean[2]) / std[2])
            }
        } else {
            var idx = 0
            for (i in pixels.indices) {
                val p = pixels[i]
                floatBuf.put(idx++, (((p shr 16) and 0xFF) / 255f - mean[0]) / std[0])
                floatBuf.put(idx++, (((p shr 8) and 0xFF) / 255f - mean[1]) / std[1])
                floatBuf.put(idx++, ((p and 0xFF) / 255f - mean[2]) / std[2])
            }
        }
        inBuf.rewind()
    }

    private fun loadModelFile(assetName: String): MappedByteBuffer {
        val afd = context.assets.openFd(assetName)
        FileInputStream(afd.fileDescriptor).use { fis ->
            val channel = fis.channel
            return channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
        }
    }

    @Synchronized
    fun release() {
        runCatching { u2Interpreter?.close() }
        u2Interpreter = null
        runCatching { u2Delegate?.close() }
        u2Delegate = null
        u2InBuf = null
        u2OutBufs = null

        runCatching { depthInterpreter?.close() }
        depthInterpreter = null
        runCatching { depthDelegate?.close() }
        depthDelegate = null
        depthInBuf = null
        depthOutBuf = null
    }

    companion object {
        /**
         * Stock-camera-style Depth-of-Field + Saliency fusion:
         * 1. Estimates focal-plane inverse depth `dFocus` from tap-to-focus point and/or U2-Net subject core.
         * 2. Keeps everything at `dFocus` or closer (within DOF slab — including the user's hand & fingers
         *    holding the product!) 100% sharp, while smoothly blurring background proportional to depth distance.
         * 3. Refines depth boundaries using RGB-guided Joint Bilateral Filtering so blur transitions snap cleanly
         *    to real finger & object edges with zero halo.
         * 4. Fuses with sharp U2-Net subject mask (`max`) so thin product edges stay razor crisp.
         */
        fun fuseDepthAndSaliencyStockStyle(
            saliency: FloatArray,
            inverseDepth: FloatArray,
            argbPixels: IntArray,
            w: Int,
            h: Int,
            focusPointNormalized: Pair<Float, Float>? = null
        ): FloatArray {
            val total = w * h

            // 1. Collect focal-plane depth samples from tapped region + core salient subject
            val focusSamples = ArrayList<Float>(total / 8)
            if (focusPointNormalized != null) {
                val fx = (focusPointNormalized.first * w).coerceIn(0f, (w - 1).toFloat())
                val fy = (focusPointNormalized.second * h).coerceIn(0f, (h - 1).toFloat())
                val rad = min(w, h) * 0.12f
                val rad2 = rad * rad
                for (y in 0 until h) {
                    val dy = y - fy
                    for (x in 0 until w) {
                        val dx = x - fx
                        if (dx * dx + dy * dy <= rad2) {
                            focusSamples.add(inverseDepth[y * w + x])
                        }
                    }
                }
            }
            for (i in 0 until total) {
                if (saliency[i] >= 0.55f) {
                    focusSamples.add(inverseDepth[i])
                }
            }

            // Fallback to center-weighted top depth if neither tap nor high-saliency core was found
            if (focusSamples.size < 30) {
                val cx0 = w / 4
                val cx1 = (3 * w) / 4
                val cy0 = h / 4
                val cy1 = (3 * h) / 4
                for (y in cy0 until cy1) {
                    for (x in cx0 until cx1) {
                        focusSamples.add(inverseDepth[y * w + x])
                    }
                }
            }

            focusSamples.sort()
            // 32nd percentile covers the full thickness of the product AND the fingers gripping its sides
            val dFocus = if (focusSamples.isNotEmpty()) {
                focusSamples[(focusSamples.size * 0.32f).toInt().coerceIn(0, focusSamples.lastIndex)]
            } else 0.7f

            // 2. Progressive Depth-of-Field keep map: >= (dFocus - slab) stays 1.0 (sharp)
            val dofSlab = 0.14f
            val falloffEnd = (dFocus - dofSlab - 0.26f).coerceAtLeast(0.0f)
            val sharpThreshold = (dFocus - dofSlab).coerceAtLeast(falloffEnd + 0.05f)

            val depthKeep = FloatArray(total)
            for (i in 0 until total) {
                val d = inverseDepth[i]
                depthKeep[i] = smoothstep(falloffEnd, sharpThreshold, d)
            }

            // 3. RGB-guided Joint Bilateral Filter so depth mask snaps onto real finger & edge contours
            val refinedDepthKeep = jointBilateralRefine(depthKeep, argbPixels, w, h, radius = 3, sigmaColor = 26f)

            // 4. Fuse with U2-Net sharp subject edges + connected hand continuity
            val fused = FloatArray(total)
            for (i in 0 until total) {
                val salSharp = smoothstep(0.32f, 0.72f, saliency[i])
                fused[i] = max(refinedDepthKeep[i], salSharp)
            }

            return boxBlur3x3(fused, w, h)
        }

        private fun jointBilateralRefine(
            src: FloatArray,
            argb: IntArray,
            w: Int,
            h: Int,
            radius: Int,
            sigmaColor: Float
        ): FloatArray {
            val dst = FloatArray(src.size)
            val invTwoSigmaColor2 = 1f / (2f * sigmaColor * sigmaColor)
            val invTwoSigmaSpace2 = 1f / (2f * (radius * 0.75f) * (radius * 0.75f))

            for (y in 0 until h) {
                val y0 = max(0, y - radius)
                val y2 = min(h - 1, y + radius)
                for (x in 0 until w) {
                    val centerIdx = y * w + x
                    val cRgb = argb[centerIdx]
                    val cr = (cRgb shr 16) and 0xFF
                    val cg = (cRgb shr 8) and 0xFF
                    val cb = cRgb and 0xFF

                    val x0 = max(0, x - radius)
                    val x2 = min(w - 1, x + radius)

                    var sumVal = 0f
                    var sumWeight = 0f

                    for (yy in y0..y2) {
                        val dy = (yy - y).toFloat()
                        val row = yy * w
                        for (xx in x0..x2) {
                            val dx = (xx - x).toFloat()
                            val nIdx = row + xx
                            val nRgb = argb[nIdx]
                            val dr = ((nRgb shr 16) and 0xFF) - cr
                            val dg = ((nRgb shr 8) and 0xFF) - cg
                            val db = (nRgb and 0xFF) - cb
                            val colorDist2 = (dr * dr + dg * dg + db * db) * 0.333f
                            val spaceDist2 = dx * dx + dy * dy
                            val weight = exp(-(colorDist2 * invTwoSigmaColor2 + spaceDist2 * invTwoSigmaSpace2))
                            sumVal += src[nIdx] * weight
                            sumWeight += weight
                        }
                    }
                    dst[centerIdx] = if (sumWeight > 1e-5f) (sumVal / sumWeight) else src[centerIdx]
                }
            }
            return dst
        }

        /**
         * Fallback segmentation refinement if MiDaS depth is unavailable.
         */
        fun refineMaskWithConnectedHandContinuity(
            saliency: FloatArray,
            argbPixels: IntArray,
            w: Int,
            h: Int
        ): FloatArray {
            val total = w * h
            val fgCore = BooleanArray(total)
            val visited = BooleanArray(total)
            val queue = IntArray(total)
            var head = 0
            var tail = 0

            for (i in 0 until total) {
                if (saliency[i] >= 0.48f) {
                    fgCore[i] = true
                    visited[i] = true
                    queue[tail++] = i
                }
            }

            while (head < tail) {
                val idx = queue[head++]
                val x = idx % w
                val y = idx / w
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val nIdx = ny * w + nx
                        if (visited[nIdx]) continue

                        val s = saliency[nIdx]
                        if (s >= 0.12f || isNaturalSkinPixel(argbPixels[nIdx])) {
                            visited[nIdx] = true
                            fgCore[nIdx] = true
                            queue[tail++] = nIdx
                        }
                    }
                }
            }

            val merged = FloatArray(total)
            for (i in 0 until total) {
                val base = saliency[i]
                merged[i] = if (fgCore[i]) max(base, 0.88f) else smoothstep(0.28f, 0.72f, base)
            }
            val closed = morphClose3x3(merged, w, h)
            return boxBlur3x3(closed, w, h)
        }

        private fun isNaturalSkinPixel(argb: Int): Boolean {
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            val cb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
            val cr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
            return y > 40f && cb in 76f..128f && cr in 131f..176f
        }

        private fun morphClose3x3(src: FloatArray, w: Int, h: Int): FloatArray {
            val dilated = FloatArray(src.size)
            for (y in 0 until h) {
                val y0 = max(0, y - 1)
                val y2 = min(h - 1, y + 1)
                for (x in 0 until w) {
                    val x0 = max(0, x - 1)
                    val x2 = min(w - 1, x + 1)
                    var mx = 0f
                    for (yy in y0..y2) {
                        val row = yy * w
                        for (xx in x0..x2) {
                            val v = src[row + xx]
                            if (v > mx) mx = v
                        }
                    }
                    dilated[y * w + x] = mx
                }
            }
            val eroded = FloatArray(src.size)
            for (y in 0 until h) {
                val y0 = max(0, y - 1)
                val y2 = min(h - 1, y + 1)
                for (x in 0 until w) {
                    val x0 = max(0, x - 1)
                    val x2 = min(w - 1, x + 1)
                    var mn = 1f
                    for (yy in y0..y2) {
                        val row = yy * w
                        for (xx in x0..x2) {
                            val v = dilated[row + xx]
                            if (v < mn) mn = v
                        }
                    }
                    eroded[y * w + x] = mn
                }
            }
            return eroded
        }

        private fun boxBlur3x3(src: FloatArray, w: Int, h: Int): FloatArray {
            val dst = FloatArray(src.size)
            for (y in 0 until h) {
                val y0 = max(0, y - 1)
                val y2 = min(h - 1, y + 1)
                for (x in 0 until w) {
                    val x0 = max(0, x - 1)
                    val x2 = min(w - 1, x + 1)
                    var sum = 0f
                    for (yy in y0..y2) {
                        val row = yy * w
                        for (xx in x0..x2) {
                            sum += src[row + xx]
                        }
                    }
                    dst[y * w + x] = sum / 9f
                }
            }
            return dst
        }

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
