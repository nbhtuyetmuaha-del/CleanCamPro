package com.cleancam.pro.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.view.Surface
import com.cleancam.pro.data.CaptureMetadata
import com.cleancam.pro.model.CameraMode
import com.cleancam.pro.model.FlashMode
import com.cleancam.pro.model.LensMapping
import com.cleancam.pro.model.LensSlot
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class YuvFrameData(
    val width: Int,
    val height: Int,
    val yBytes: ByteArray,
    val uBytes: ByteArray,
    val vBytes: ByteArray
)

data class StillCaptureFrame(
    val yuvData: YuvFrameData,
    val metadata: CaptureMetadata,
    val sensorOrientation: Int,
    val isFront: Boolean
)

data class StillBurstFrame(
    val frames: List<YuvFrameData>,
    val metadata: CaptureMetadata,
    val sensorOrientation: Int,
    val isFront: Boolean
)

class Camera2Controller(
    private val context: Context,
    private val onCameraOpened: (LensMapping) -> Unit,
    private val onStillCaptured: (StillCaptureFrame) -> Unit,
    private val onBurstCaptured: ((StillBurstFrame) -> Unit)? = null,
    private val onRawCaptured: ((ByteArray) -> Unit)? = null,
    private val onFocusAutoReleased: () -> Unit,
    private val onError: (String) -> Unit
) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var imageReaderThread: HandlerThread? = null
    private var imageReaderHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var currentLens: LensMapping? = null
    private var previewSurface: Surface? = null
    private var stillImageReader: ImageReader? = null
    private var rawImageReader: ImageReader? = null

    private var isVideoMode: Boolean = false
    private var targetFps: Int = 30
    private var currentMode: CameraMode = CameraMode.PRODUCT
    private var flashMode: FlashMode = FlashMode.OFF
    private var aeLocked: Boolean = false
    private var awbLocked: Boolean = false
    private var evIndex: Int = 0
    private var wideApertureLock: Boolean = true
    private var selectedPhysicalAperture: Float? = null
    private var saveRawDng: Boolean = false
    private var kelvinManualEnabled: Boolean = false
    private var kelvinValue: Int = 5200
    private var activeZoomRatio: Float = 1.0f
    private var videoStabilizationEnabled: Boolean = true

    private val isClosing = AtomicBoolean(false)
    private val pendingCaptureMeta = ConcurrentLinkedDeque<TotalCaptureResult>()
    private var lastCaptureResult: TotalCaptureResult? = null
    private var autoFocusResetRunnable: Runnable? = null

    private val burstLock = Any()
    private var burstTargetCount = 0
    private val burstFrames = mutableListOf<YuvFrameData>()
    private var burstLensSnapshot: LensMapping? = null
    private var burstTimeoutRunnable: Runnable? = null

    fun startBackgroundThreads() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("CleanCam2Thread").apply { start() }
            cameraHandler = Handler(cameraThread!!.looper)
        }
        if (imageReaderThread == null) {
            imageReaderThread = HandlerThread("CleanCamStillThread").apply { start() }
            imageReaderHandler = Handler(imageReaderThread!!.looper)
        }
    }

    fun stopBackgroundThreads() {
        cameraThread?.quitSafely()
        runCatching { cameraThread?.join(500) }
        cameraThread = null
        cameraHandler = null

        imageReaderThread?.quitSafely()
        runCatching { imageReaderThread?.join(500) }
        imageReaderThread = null
        imageReaderHandler = null
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        lens: LensMapping,
        surface: Surface,
        mode: CameraMode,
        videoFps: Int = 30,
        enableRaw: Boolean = false
    ) {
        startBackgroundThreads()
        closeCameraInternal()

        isClosing.set(false)
        currentLens = lens
        activeZoomRatio = lens.zoomRatio
        previewSurface = surface
        currentMode = mode
        isVideoMode = (mode == CameraMode.VIDEO)
        targetFps = videoFps
        saveRawDng = enableRaw && lens.supportsRaw && !isVideoMode

        val handler = cameraHandler ?: return
        try {
            currentCharacteristics = manager.getCameraCharacteristics(lens.cameraId)
            manager.openCamera(lens.cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (isClosing.get()) {
                        camera.close()
                        return
                    }
                    cameraDevice = camera
                    createCaptureSession()
                    onCameraOpened(lens)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    onError("Camera2 lỗi mở ống kính (${lens.slot.label}): code=$error")
                }
            }, handler)
        } catch (t: Throwable) {
            onError("Không thể mở Camera ${lens.cameraId}: ${t.message}")
        }
    }

    fun closeCamera() {
        isClosing.set(true)
        autoFocusResetRunnable?.let { cameraHandler?.removeCallbacks(it) }
        closeCameraInternal()
    }

    private fun closeCameraInternal() {
        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.close() }
        captureSession = null

        runCatching { cameraDevice?.close() }
        cameraDevice = null

        runCatching { stillImageReader?.close() }
        stillImageReader = null

        runCatching { rawImageReader?.close() }
        rawImageReader = null

        pendingCaptureMeta.clear()
    }

    private fun createCaptureSession() {
        val camera = cameraDevice ?: return
        val preview = previewSurface ?: return
        val lens = currentLens ?: return
        val handler = cameraHandler ?: return
        val readerHandler = imageReaderHandler ?: handler

        stillImageReader?.close()
        stillImageReader = ImageReader.newInstance(
            lens.maxStillSize.width,
            lens.maxStillSize.height,
            ImageFormat.YUV_420_888,
            6
        ).apply {
            setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                processYuvImageToBitmap(image, lens)
            }, readerHandler)
        }

        val surfaces = mutableListOf(preview, stillImageReader!!.surface)

        if (saveRawDng) {
            val map = currentCharacteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val rawSize = map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width * it.height }
            if (rawSize != null) {
                rawImageReader?.close()
                rawImageReader = ImageReader.newInstance(
                    rawSize.width,
                    rawSize.height,
                    ImageFormat.RAW_SENSOR,
                    2
                ).apply {
                    setOnImageAvailableListener({ reader ->
                        val rawImg = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                        handleRawCapture(rawImg)
                    }, readerHandler)
                }
                surfaces.add(rawImageReader!!.surface)
            }
        }

        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (isClosing.get() || cameraDevice == null) {
                    session.close()
                    return
                }
                captureSession = session
                updateRepeatingPreview()
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                onError("Không thể cấu hình CameraCaptureSession cho ${lens.slot.label}")
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val configs = surfaces.map { OutputConfiguration(it) }
                val executor = Executor { cmd -> handler.post(cmd) }
                camera.createCaptureSession(
                    SessionConfiguration(SessionConfiguration.SESSION_REGULAR, configs, executor, callback)
                )
            } else {
                @Suppress("DEPRECATION")
                camera.createCaptureSession(surfaces, callback, handler)
            }
        } catch (t: Throwable) {
            onError("Lỗi tạo CaptureSession: ${t.message}")
        }
    }

    fun updateParams(
        mode: CameraMode,
        flash: FlashMode,
        aeLock: Boolean,
        awbLock: Boolean,
        ev: Int,
        wideAperture: Boolean,
        physicalAperture: Float?,
        kelvinManual: Boolean,
        kelvin: Int,
        zoomRatio: Float = activeZoomRatio,
        videoStabilization: Boolean = videoStabilizationEnabled
    ) {
        currentMode = mode
        flashMode = flash
        aeLocked = aeLock
        awbLocked = awbLock
        evIndex = ev
        wideApertureLock = wideAperture
        selectedPhysicalAperture = physicalAperture
        kelvinManualEnabled = kelvinManual
        kelvinValue = kelvin
        activeZoomRatio = zoomRatio
        videoStabilizationEnabled = videoStabilization
        updateRepeatingPreview()
    }

    fun setZoomRatio(zoomRatio: Float) {
        activeZoomRatio = zoomRatio
        updateRepeatingPreview()
    }

    private fun updateRepeatingPreview() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val preview = previewSurface ?: return
        val handler = cameraHandler ?: return

        try {
            val template = if (isVideoMode) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            val builder = camera.createCaptureRequest(template)
            builder.addTarget(preview)
            applyCommonControls(builder, isStillCapture = false)
            session.setRepeatingRequest(builder.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    lastCaptureResult = result
                }
            }, handler)
        } catch (t: Throwable) {
            // Ignore transient session closed during camera switch
        }
    }

    fun captureStill() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val stillSurface = stillImageReader?.surface ?: return
        val handler = cameraHandler ?: return
        val lens = currentLens ?: return

        try {
            // Prefer TEMPLATE_ZERO_SHUTTER_LAG when HAL supports reprocessing for instant response
            val builder = if (lens.supportsZsl) {
                runCatching { camera.createCaptureRequest(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG) }
                    .getOrElse { camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE) }
            } else {
                camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            }

            builder.addTarget(stillSurface)
            rawImageReader?.surface?.let { if (saveRawDng) builder.addTarget(it) }

            applyCommonControls(builder, isStillCapture = true)

            session.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    lastCaptureResult = result
                    pendingCaptureMeta.addLast(result)
                    while (pendingCaptureMeta.size > 8) {
                        pendingCaptureMeta.pollFirst()
                    }
                }
            }, handler)
        } catch (t: Throwable) {
            onError("Lỗi chụp ảnh: ${t.message}")
        }
    }

    /**
     * Captures a 4-frame ZSL/bracketed burst for Google Pixel-style Multi-Frame HDR+ merging.
     */
    fun captureHdrPlusBurst(frameCount: Int = 4) {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val stillSurface = stillImageReader?.surface ?: return
        val handler = cameraHandler ?: return
        val lens = currentLens ?: return

        synchronized(burstLock) {
            burstTimeoutRunnable?.let { handler.removeCallbacks(it) }
            burstFrames.clear()
            burstTargetCount = frameCount.coerceIn(2, 5)
            burstLensSnapshot = lens
        }

        val timeoutTask = Runnable { flushBurstIfPending() }
        synchronized(burstLock) { burstTimeoutRunnable = timeoutTask }
        handler.postDelayed(timeoutTask, 1500L)

        try {
            // Base frame first (anchor), then underexposed (-2 EV steps) for highlights, then normal, then +2 EV steps for shadows
            val evOffsets = if (aeLocked) intArrayOf(0, 0, 0, 0) else intArrayOf(0, -2, 0, 2)
            val requests = ArrayList<CaptureRequest>(burstTargetCount)
            for (i in 0 until burstTargetCount) {
                val builder = if (lens.supportsZsl && evOffsets[i] == 0) {
                    runCatching { camera.createCaptureRequest(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG) }
                        .getOrElse { camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE) }
                } else {
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                }
                builder.addTarget(stillSurface)
                if (i == 0) {
                    rawImageReader?.surface?.let { if (saveRawDng) builder.addTarget(it) }
                }
                applyCommonControls(builder, isStillCapture = true)
                val evTarget = (evIndex + evOffsets[i]).coerceIn(lens.aeRangeMin, lens.aeRangeMax)
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evTarget)
                requests.add(builder.build())
            }

            session.captureBurst(requests, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    lastCaptureResult = result
                    pendingCaptureMeta.addLast(result)
                    while (pendingCaptureMeta.size > 8) {
                        pendingCaptureMeta.pollFirst()
                    }
                }
            }, handler)
        } catch (t: Throwable) {
            synchronized(burstLock) {
                burstTimeoutRunnable?.let { handler.removeCallbacks(it) }
                burstTargetCount = 0
                burstFrames.clear()
            }
            onError("Lỗi chụp đa khung HDR+: ${t.message}")
        }
    }

    private fun flushBurstIfPending() {
        val framesCopy: List<YuvFrameData>
        val lensSnap: LensMapping?
        synchronized(burstLock) {
            if (burstTargetCount <= 0 || burstFrames.isEmpty()) {
                burstTargetCount = 0
                burstFrames.clear()
                return
            }
            framesCopy = burstFrames.toList()
            lensSnap = burstLensSnapshot
            burstTargetCount = 0
            burstFrames.clear()
            burstTimeoutRunnable = null
        }
        val lens = lensSnap ?: currentLens ?: return
        val result = pendingCaptureMeta.pollLast() ?: lastCaptureResult
        val meta = CaptureMetadata(
            focalLengthMm = result?.get(CaptureResult.LENS_FOCAL_LENGTH) ?: lens.focalLengthMm,
            aperture = result?.get(CaptureResult.LENS_APERTURE) ?: lens.apertures.minOrNull(),
            exposureTimeNs = result?.get(CaptureResult.SENSOR_EXPOSURE_TIME),
            iso = result?.get(CaptureResult.SENSOR_SENSITIVITY),
            modeLabel = "${currentMode.label} HDR+",
            lensLabel = lens.slot.label
        )
        onBurstCaptured?.invoke(
            StillBurstFrame(
                frames = framesCopy,
                metadata = meta,
                sensorOrientation = lens.sensorOrientation,
                isFront = (lens.slot == LensSlot.FRONT)
            )
        )
    }

    fun triggerTouchFocus(normX: Float, normY: Float, autoReleaseAfterMs: Long = 0L) {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val preview = previewSurface ?: return
        val chars = currentCharacteristics ?: return
        val handler = cameraHandler ?: return

        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val maxAfRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val maxAeRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0

        val rect = computeMeteringRect(activeArray, normX, normY, currentLens?.sensorOrientation ?: 90)
        val meteringArray = arrayOf(MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX - 1))

        try {
            val builder = camera.createCaptureRequest(
                if (isVideoMode) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            )
            builder.addTarget(preview)
            applyCommonControls(builder, isStillCapture = false)

            if (maxAfRegions > 0) builder.set(CaptureRequest.CONTROL_AF_REGIONS, meteringArray)
            if (maxAeRegions > 0 && !aeLocked) builder.set(CaptureRequest.CONTROL_AE_REGIONS, meteringArray)

            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)

            session.capture(builder.build(), null, handler)

            // Keep metering regions on repeating request
            val repeatBuilder = camera.createCaptureRequest(
                if (isVideoMode) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            )
            repeatBuilder.addTarget(preview)
            applyCommonControls(repeatBuilder, isStillCapture = false)
            if (maxAfRegions > 0) repeatBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, meteringArray)
            if (maxAeRegions > 0 && !aeLocked) repeatBuilder.set(CaptureRequest.CONTROL_AE_REGIONS, meteringArray)
            session.setRepeatingRequest(repeatBuilder.build(), null, handler)

            autoFocusResetRunnable?.let { handler.removeCallbacks(it) }
            if (autoReleaseAfterMs > 0L) {
                val resetTask = Runnable {
                    cancelTouchFocus()
                    onFocusAutoReleased()
                }
                autoFocusResetRunnable = resetTask
                handler.postDelayed(resetTask, autoReleaseAfterMs)
            }
        } catch (_: Throwable) {
        }
    }

    fun cancelTouchFocus() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val preview = previewSurface ?: return
        val handler = cameraHandler ?: return

        try {
            val cancelBuilder = camera.createCaptureRequest(
                if (isVideoMode) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            )
            cancelBuilder.addTarget(preview)
            applyCommonControls(cancelBuilder, isStillCapture = false)
            cancelBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
            session.capture(cancelBuilder.build(), null, handler)
            updateRepeatingPreview()
        } catch (_: Throwable) {
        }
    }

    private fun applyCommonControls(builder: CaptureRequest.Builder, isStillCapture: Boolean) {
        val chars = currentCharacteristics ?: return
        val lens = currentLens ?: return
        val reqKeys = chars.availableCaptureRequestKeys.map { it.name }.toSet()

        // AF mode
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        val preferredAf = if (isVideoMode) {
            CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
        } else {
            CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
        }
        if (afModes.contains(preferredAf)) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, preferredAf)
        } else if (afModes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO)) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
        }

        // AE mode & Flash
        val aeMode = when (flashMode) {
            FlashMode.OFF -> CameraMetadata.CONTROL_AE_MODE_ON
            FlashMode.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
            FlashMode.ON -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
            FlashMode.TORCH -> CameraMetadata.CONTROL_AE_MODE_ON
        }
        val availAe = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES) ?: intArrayOf()
        builder.set(
            CaptureRequest.CONTROL_AE_MODE,
            if (availAe.contains(aeMode)) aeMode else CameraMetadata.CONTROL_AE_MODE_ON
        )
        if (flashMode == FlashMode.TORCH) {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
        } else if (flashMode == FlashMode.ON && isStillCapture) {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_SINGLE)
        } else {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
        }

        // Exposure compensation & locks
        val clampedEv = evIndex.coerceIn(lens.aeRangeMin, lens.aeRangeMax)
        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
        if (reqKeys.contains(CaptureRequest.CONTROL_AE_LOCK.name)) {
            builder.set(CaptureRequest.CONTROL_AE_LOCK, aeLocked)
        }

        // AWB / Manual Kelvin
        if (kelvinManualEnabled &&
            reqKeys.contains(CaptureRequest.COLOR_CORRECTION_GAINS.name) &&
            reqKeys.contains(CaptureRequest.COLOR_CORRECTION_MODE.name)
        ) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, kelvinToRggbGains(kelvinValue))
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            if (reqKeys.contains(CaptureRequest.CONTROL_AWB_LOCK.name)) {
                builder.set(CaptureRequest.CONTROL_AWB_LOCK, awbLocked)
            }
        }

        // Anti-AI smear: FAST noise reduction & edge mode (avoids stock plastic mush)
        val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: intArrayOf()
        if (nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_FAST)) {
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
        }
        val edgeModes = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: intArrayOf()
        if (edgeModes.contains(CameraMetadata.EDGE_MODE_FAST)) {
            builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)
        }

        // Optical stabilization (OIS) & Video EIS
        if (lens.supportsOis && (!isVideoMode || videoStabilizationEnabled)) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        } else if (isVideoMode && !videoStabilizationEnabled &&
            reqKeys.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE.name)
        ) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        }
        if (isVideoMode && lens.supportsEis) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (videoStabilizationEnabled) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        // Variable physical aperture control (e.g. f/1.4 or f/2.0 on Honor Magic 7 Pro)
        if (lens.supportsManualAperture && lens.apertures.isNotEmpty()) {
            val chosen = selectedPhysicalAperture?.takeIf { ap ->
                lens.apertures.any { kotlin.math.abs(it - ap) < 0.05f }
            } ?: if (wideApertureLock) lens.apertures.minOrNull() else null
            if (chosen != null) {
                builder.set(CaptureRequest.LENS_APERTURE, chosen)
            }
        }

        // Continuous / logical multi-camera zoom ratio
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            reqKeys.contains(CaptureRequest.CONTROL_ZOOM_RATIO.name)
        ) {
            val clampedZoom = activeZoomRatio.coerceIn(lens.minZoomRatio, lens.maxZoomRatio)
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampedZoom)
        }

        // Target FPS range for video
        if (isVideoMode) {
            val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
            val match = fpsRanges.firstOrNull { it.lower == targetFps && it.upper == targetFps }
                ?: fpsRanges.firstOrNull { it.upper == targetFps }
            if (match != null) {
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, match)
            }
        }
    }

    private fun processYuvImageToBitmap(image: Image, lens: LensMapping) {
        try {
            val yuvData = extractCompactYuv420(image)

            var shouldDispatchBurst = false
            var isBurstMode = false
            synchronized(burstLock) {
                if (burstTargetCount > 0) {
                    isBurstMode = true
                    burstFrames.add(yuvData)
                    if (burstFrames.size >= burstTargetCount) {
                        burstTimeoutRunnable?.let { cameraHandler?.removeCallbacks(it) }
                        shouldDispatchBurst = true
                    }
                }
            }
            if (shouldDispatchBurst) {
                flushBurstIfPending()
                return
            }
            if (isBurstMode) {
                return
            }

            val result = pendingCaptureMeta.pollLast() ?: lastCaptureResult
            val meta = CaptureMetadata(
                focalLengthMm = result?.get(CaptureResult.LENS_FOCAL_LENGTH) ?: lens.focalLengthMm,
                aperture = result?.get(CaptureResult.LENS_APERTURE) ?: lens.apertures.minOrNull(),
                exposureTimeNs = result?.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                iso = result?.get(CaptureResult.SENSOR_SENSITIVITY),
                modeLabel = currentMode.label,
                lensLabel = lens.slot.label
            )
            onStillCaptured(
                StillCaptureFrame(
                    yuvData = yuvData,
                    metadata = meta,
                    sensorOrientation = lens.sensorOrientation,
                    isFront = (lens.slot == LensSlot.FRONT)
                )
            )
        } catch (t: Throwable) {
            onError("Lỗi giải mã ảnh YUV: ${t.message}")
        } finally {
            image.close()
        }
    }

    private fun handleRawCapture(rawImg: Image) {
        try {
            val chars = currentCharacteristics ?: return
            val result = lastCaptureResult ?: return
            val dngCreator = DngCreator(chars, result)
            val baos = java.io.ByteArrayOutputStream()
            dngCreator.writeImage(baos, rawImg)
            dngCreator.close()
            onRawCaptured?.invoke(baos.toByteArray())
        } catch (_: Throwable) {
        } finally {
            rawImg.close()
        }
    }

    private fun extractCompactYuv420(image: Image): YuvFrameData {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yOut = ByteArray(width * height)
        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        if (yPixelStride == 1 && yRowStride == width) {
            yBuf.get(yOut, 0, yOut.size)
        } else if (yPixelStride == 1) {
            val rowTmp = ByteArray(yRowStride)
            for (row in 0 until height) {
                val len = min(width, yBuf.remaining())
                if (row < height - 1) {
                    yBuf.get(rowTmp, 0, yRowStride)
                    System.arraycopy(rowTmp, 0, yOut, row * width, width)
                } else {
                    yBuf.get(yOut, row * width, len)
                }
            }
        } else {
            val allY = ByteArray(yBuf.remaining()).also { yBuf.get(it) }
            for (row in 0 until height) {
                val srcRow = row * yRowStride
                val dstRow = row * width
                for (col in 0 until width) {
                    yOut[dstRow + col] = allY[srcRow + col * yPixelStride]
                }
            }
        }

        val chromaW = width / 2
        val chromaH = height / 2
        val uOut = extractChromaPlane(uPlane.buffer, uPlane.rowStride, uPlane.pixelStride, chromaW, chromaH)
        val vOut = extractChromaPlane(vPlane.buffer, vPlane.rowStride, vPlane.pixelStride, chromaW, chromaH)

        return YuvFrameData(width, height, yOut, uOut, vOut)
    }

    private fun extractChromaPlane(
        buf: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        chromaW: Int,
        chromaH: Int
    ): ByteArray {
        val out = ByteArray(chromaW * chromaH)
        if (pixelStride == 1 && rowStride == chromaW) {
            buf.get(out, 0, min(out.size, buf.remaining()))
            return out
        }
        val raw = ByteArray(buf.remaining()).also { buf.get(it) }
        var dst = 0
        for (row in 0 until chromaH) {
            var src = row * rowStride
            for (col in 0 until chromaW) {
                if (src < raw.size) {
                    out[dst] = raw[src]
                }
                dst++
                src += pixelStride
            }
        }
        return out
    }

    private fun computeMeteringRect(
        activeArray: Rect,
        normX: Float,
        normY: Float,
        sensorOrientation: Int
    ): Rect {
        // Map portrait screen normalized (x,y) to sensor active array coordinates
        val sx: Float
        val sy: Float
        when (sensorOrientation) {
            90 -> {
                sx = normY
                sy = 1f - normX
            }
            270 -> {
                sx = 1f - normY
                sy = normX
            }
            180 -> {
                sx = 1f - normX
                sy = 1f - normY
            }
            else -> {
                sx = normX
                sy = normY
            }
        }

        val cx = (activeArray.left + sx * activeArray.width()).toInt()
        val cy = (activeArray.top + sy * activeArray.height()).toInt()
        val halfW = (activeArray.width() * 0.08f).toInt().coerceAtLeast(60)
        val halfH = (activeArray.height() * 0.08f).toInt().coerceAtLeast(60)

        return Rect(
            max(activeArray.left, cx - halfW),
            max(activeArray.top, cy - halfH),
            min(activeArray.right, cx + halfW),
            min(activeArray.bottom, cy + halfH)
        )
    }

    private fun kelvinToRggbGains(kelvin: Int): RggbChannelVector {
        // Smooth approximation mapping 2500K..8000K to sensor R/G/B gains
        val t = (kelvin.coerceIn(2500, 8000) / 100.0)
        val r = if (t <= 66.0) 1.0 else (329.698727446 * (t - 60.0).pow(-0.1332047592) / 255.0)
        val g = if (t <= 66.0) {
            (99.4708025861 * kotlin.math.ln(t) - 161.1195681661) / 255.0
        } else {
            (288.1221695283 * (t - 60.0).pow(-0.0755148492) / 255.0)
        }
        val b = when {
            t >= 66.0 -> 1.0
            t <= 19.0 -> 0.1
            else -> (138.5177312231 * kotlin.math.ln(t - 10.0) - 305.0447927307) / 255.0
        }
        val invR = (1.0 / r.coerceIn(0.35, 1.5)).toFloat() * 1.45f
        val invG = (1.0 / g.coerceIn(0.35, 1.5)).toFloat()
        val invB = (1.0 / b.coerceIn(0.35, 1.5)).toFloat() * 1.35f
        return RggbChannelVector(invR, invG, invG, invB)
    }
}
