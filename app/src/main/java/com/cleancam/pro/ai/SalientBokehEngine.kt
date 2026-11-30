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

data class SalientMaskResult(
    val width: Int,
    val height: Int,
    val alphaBytes: ByteArray
)

/**
 * 100% Offline Salient Object & Portrait Segmentation powered by bundled assets/u2netp.tflite.
 * Zero dependency on Google Play Dynamic Modules.
 *
 * Includes aspect-preserving letterboxing + connected hysteresis foreground promotion so hands
 * holding a product (e.g. a phone) stay sharp together with the product while distant background
 * remains cleanly separated.
 */
class SalientBokehEngine(private val context: Context) {

    private var interpreter: Interpreter? = null
    private var activeDelegate: Delegate? = null
    private var isNchw: Boolean = false
    private var inputW: Int = 320
    private var inputH: Int = 320
    private var outW: Int = 320
    private var outH: Int = 320
    private var outputCount: Int = 1

    private var inputBuffer: ByteBuffer? = null
    private var outputBuffers: MutableMap<Int, Any>? = null

    @Synchronized
    fun warmUp() {
        runCatching { ensureInitialized() }
    }

    @Synchronized
    private fun ensureInitialized() {
        if (interpreter != null) return

        val modelBuffer = loadModelFile("u2netp.tflite")
        val options = Interpreter.Options().apply {
            setNumThreads(4)
            setUseXNNPACK(true)
        }

        var chosenDelegate: Delegate? = null
        try {
            val compat = CompatibilityList()
            if (compat.isDelegateSupportedOnThisDevice) {
                chosenDelegate = GpuDelegate()
                options.addDelegate(chosenDelegate)
            }
        } catch (_: Throwable) {
            chosenDelegate = null
        }

        val interp = try {
            Interpreter(modelBuffer, options)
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
                Interpreter(modelBuffer, fallbackOpts)
            } catch (_: Throwable) {
                runCatching { chosenDelegate?.close() }
                chosenDelegate = null
                Interpreter(modelBuffer, Interpreter.Options().setNumThreads(4).setUseXNNPACK(true))
            }
        }

        activeDelegate = chosenDelegate
        interpreter = interp

        val inTensor = interp.getInputTensor(0)
        val inShape = inTensor.shape()
        if (inShape.size == 4 && inShape[1] == 3) {
            isNchw = true
            inputH = inShape[2]
            inputW = inShape[3]
        } else if (inShape.size == 4) {
            isNchw = false
            inputH = inShape[1]
            inputW = inShape[2]
        }

        outputCount = interp.outputTensorCount
        val outTensor = interp.getOutputTensor(0)
        val outShape = outTensor.shape()
        if (outShape.size == 4 && outShape[1] == 1) {
            outH = outShape[2]
            outW = outShape[3]
        } else if (outShape.size == 4) {
            outH = outShape[1]
            outW = outShape[2]
        } else {
            outH = inputH
            outW = inputW
        }

        val byteCount = if (inTensor.dataType() == DataType.FLOAT32) 4 * 3 * inputW * inputH else 3 * inputW * inputH
        inputBuffer = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())

        val outs = HashMap<Int, Any>()
        for (i in 0 until outputCount) {
            val t = interp.getOutputTensor(i)
            val totalElems = t.numElements()
            val bb = ByteBuffer.allocateDirect(totalElems * 4).order(ByteOrder.nativeOrder())
            outs[i] = bb
        }
        outputBuffers = outs
    }

    @Synchronized
    fun segmentForeground(sourceBitmap: Bitmap): SalientMaskResult {
        ensureInitialized()
        val interp = interpreter!!
        val inBuf = inputBuffer!!
        val outs = outputBuffers!!

        // Aspect-preserving letterbox into 320x320 so tall phones / hands aren't squashed
        val srcW = sourceBitmap.width.toFloat()
        val srcH = sourceBitmap.height.toFloat()
        val scale = min(inputW / srcW, inputH / srcH)
        val drawW = srcW * scale
        val drawH = srcH * scale
        val padX = (inputW - drawW) * 0.5f
        val padY = (inputH - drawH) * 0.5f

        val letterboxed = Bitmap.createBitmap(inputW, inputH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(letterboxed)
        canvas.drawColor(Color.rgb(123, 116, 104)) // Neutral ImageNet mean gray
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(sourceBitmap, null, RectF(padX, padY, padX + drawW, padY + drawH), paint)

        val pixels = IntArray(inputW * inputH)
        letterboxed.getPixels(pixels, 0, inputW, 0, 0, inputW, inputH)
        letterboxed.recycle()

        inBuf.rewind()
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)

        if (isNchw) {
            val planeSize = inputW * inputH
            val floatBuf = inBuf.asFloatBuffer()
            for (i in 0 until planeSize) {
                val p = pixels[i]
                val r = ((p shr 16) and 0xFF) / 255f
                val g = ((p shr 8) and 0xFF) / 255f
                val b = (p and 0xFF) / 255f
                floatBuf.put(i, (r - mean[0]) / std[0])
                floatBuf.put(planeSize + i, (g - mean[1]) / std[1])
                floatBuf.put(2 * planeSize + i, (b - mean[2]) / std[2])
            }
        } else {
            val floatBuf = inBuf.asFloatBuffer()
            var idx = 0
            for (i in pixels.indices) {
                val p = pixels[i]
                val r = ((p shr 16) and 0xFF) / 255f
                val g = ((p shr 8) and 0xFF) / 255f
                val b = (p and 0xFF) / 255f
                floatBuf.put(idx++, (r - mean[0]) / std[0])
                floatBuf.put(idx++, (g - mean[1]) / std[1])
                floatBuf.put(idx++, (b - mean[2]) / std[2])
            }
        }

        inBuf.rewind()
        outs.values.forEach { (it as ByteBuffer).rewind() }
        interp.runForMultipleInputsOutputs(arrayOf(inBuf), outs)

        val d0Buf = outs[0] as ByteBuffer
        d0Buf.rewind()
        val rawFloats = FloatArray(outW * outH)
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

        // Crop out letterbox padding back to exact source aspect ratio
        val cropX = (padX * outW / inputW).toInt().coerceIn(0, outW - 2)
        val cropY = (padY * outH / inputH).toInt().coerceIn(0, outH - 2)
        val cropW = (drawW * outW / inputW).toInt().coerceIn(2, outW - cropX)
        val cropH = (drawH * outH / inputH).toInt().coerceIn(2, outH - cropY)

        val croppedMask = FloatArray(cropW * cropH)
        val croppedPixels = IntArray(cropW * cropH)
        for (y in 0 until cropH) {
            val srcY = cropY + y
            val srcRow = srcY * outW
            val dstRow = y * cropW
            for (x in 0 until cropW) {
                val srcX = cropX + x
                croppedMask[dstRow + x] = normFloats[srcRow + srcX]
                croppedPixels[dstRow + x] = pixels[srcY * inputW + srcX]
            }
        }

        // Connected Hysteresis + Hand/Skin Continuity Promotion:
        // Keeps hands/fingers holding the phone sharp while keeping disconnected background blurred!
        val refined = refineMaskWithConnectedHandContinuity(croppedMask, croppedPixels, cropW, cropH)
        val alphaBytes = ByteArray(refined.size)
        for (i in refined.indices) {
            alphaBytes[i] = (refined[i] * 255f).toInt().coerceIn(0, 255).toByte()
        }

        return SalientMaskResult(cropW, cropH, alphaBytes)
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
        runCatching { interpreter?.close() }
        interpreter = null
        runCatching { activeDelegate?.close() }
        activeDelegate = null
        inputBuffer = null
        outputBuffers = null
    }

    companion object {
        /**
         * Promotes moderate-saliency or skin-colored regions physically attached to the core
         * salient object (such as fingers and hand holding a smartphone) via bounded BFS,
         * then applies a clean morphological close + edge feathering.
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

            // Seed from confident salient pixels (>= 0.48)
            for (i in 0 until total) {
                if (saliency[i] >= 0.48f) {
                    fgCore[i] = true
                    visited[i] = true
                    queue[tail++] = i
                }
            }

            // Expand along connected moderate-saliency edges (>= 0.12) OR connected hand/skin pixels
            // whose saliency is >= 0.04 (so attached hand stays sharp while disconnected background stays blurred)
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
                        val isAttachedSalient = s >= 0.12f
                        val isAttachedHandSkin = s >= 0.035f && isNaturalSkinPixel(argbPixels[nIdx])
                        if (isAttachedSalient || isAttachedHandSkin) {
                            visited[nIdx] = true
                            fgCore[nIdx] = true
                            queue[tail++] = nIdx
                        }
                    }
                }
            }

            // Merge promoted binary/soft mask with raw saliency and apply morphological close (3x3)
            val merged = FloatArray(total)
            for (i in 0 until total) {
                val base = saliency[i]
                merged[i] = if (fgCore[i]) max(base, 0.88f) else smoothstep(0.28f, 0.72f, base)
            }

            // Light 3x3 close (dilate then erode) to seal small reflection pinholes on glossy screens
            val closed = morphClose3x3(merged, w, h)
            return boxBlur3x3(closed, w, h)
        }

        private fun isNaturalSkinPixel(argb: Int): Boolean {
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            // YCbCr skin chrominance bounds (robust across indoor lighting)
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
