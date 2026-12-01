package com.cleancam.pro.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.util.LruCache
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cleancam.pro.ai.SalientBokehEngine
import com.cleancam.pro.ai.SalientMaskResult
import com.cleancam.pro.camera.Camera2Controller
import com.cleancam.pro.camera.CameraHardwareProbe
import com.cleancam.pro.camera.PixelHdrPlusProcessor
import com.cleancam.pro.camera.StillBurstFrame
import com.cleancam.pro.camera.StillCaptureFrame
import com.cleancam.pro.camera.YuvFrameData
import com.cleancam.pro.data.CaptureMetadata
import com.cleancam.pro.data.MediaSaver
import com.cleancam.pro.data.SettingsRepository
import com.cleancam.pro.gl.CubeLutParser
import com.cleancam.pro.gl.GlCameraRenderer
import com.cleancam.pro.gl.GlVideoRecorder
import com.cleancam.pro.gl.LensBokehRenderer
import com.cleancam.pro.gl.StillGpuProcessor
import com.cleancam.pro.model.AspectRatioOption
import com.cleancam.pro.model.BokehStrength
import com.cleancam.pro.model.CameraMode
import com.cleancam.pro.model.CameraUiState
import com.cleancam.pro.model.CapturedMediaItem
import com.cleancam.pro.model.ColorFilterPreset
import com.cleancam.pro.model.ColorGradingParams
import com.cleancam.pro.model.ColorProfile
import com.cleancam.pro.model.FlashMode
import com.cleancam.pro.model.HardwareProbeReport
import com.cleancam.pro.model.LensMapping
import com.cleancam.pro.model.LensSlot
import com.cleancam.pro.model.TimerOption
import com.cleancam.pro.model.VideoBitrateQuality
import com.cleancam.pro.model.VideoCodecOption
import com.cleancam.pro.model.VideoQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.atan2

class CameraViewModel(application: Application) : AndroidViewModel(application), SensorEventListener {

    private val settingsRepo = SettingsRepository(application)
    private val mediaSaver = MediaSaver(application)
    private val stillGpuProcessor = StillGpuProcessor()
    private val bokehEngine = SalientBokehEngine(application)
    private val lensBokehRenderer = LensBokehRenderer()
    private val maskCache = LruCache<String, SalientMaskResult>(6)
    private val stillExecutor = Executors.newSingleThreadExecutor()
    private val stillDispatcher = stillExecutor.asCoroutineDispatcher()
    private var modelWarmedUp = false

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val _probeReport = MutableStateFlow<HardwareProbeReport?>(null)
    val probeReport: StateFlow<HardwareProbeReport?> = _probeReport.asStateFlow()

    private var lensMappings: Map<LensSlot, LensMapping> = emptyMap()
    private var openedCameraId: String? = null
    private var lastBackLens: LensSlot = LensSlot.MAIN_1X
    private var cameraSurface: Surface? = null
    private var isResumed: Boolean = false
    private var recordingTimerJob: Job? = null
    private var shutterCountdownJob: Job? = null

    private val videoRecorder = GlVideoRecorder(
        context = application,
        mediaSaver = mediaSaver,
        onError = { msg -> showBanner(msg) }
    )

    private val sensorManager = application.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    val glRenderer = GlCameraRenderer { surface ->
        cameraSurface = surface
        if (isResumed && _uiState.value.permissionGranted) {
            openActiveCamera()
        }
    }

    private val cameraController = Camera2Controller(
        context = application,
        onCameraOpened = { mapping ->
            val supportedQualities = mapping.supportedVideoQualities.ifEmpty { listOf(VideoQuality.FHD_30) }
            val safeQuality = if (supportedQualities.contains(_uiState.value.videoQuality)) {
                _uiState.value.videoQuality
            } else {
                supportedQualities.last()
            }
            val mainMapping = lensMappings[LensSlot.MAIN_1X]
            val minZ = minOf(mapping.minZoomRatio, mainMapping?.minZoomRatio ?: 1f)
            val maxZ = maxOf(mapping.maxZoomRatio, mainMapping?.maxZoomRatio ?: 8f)

            _uiState.update { state ->
                state.copy(
                    cameraReady = true,
                    currentLensMapping = mapping,
                    minHardwareZoom = minZ,
                    maxHardwareZoom = maxZ,
                    supportedVideoQualities = supportedQualities,
                    videoQuality = safeQuality,
                    evMin = mapping.aeRangeMin,
                    evMax = mapping.aeRangeMax,
                    evStep = mapping.aeStep,
                    evIndex = state.evIndex.coerceIn(mapping.aeRangeMin, mapping.aeRangeMax)
                )
            }
            pushCameraParams()
            if (!modelWarmedUp) {
                modelWarmedUp = true
                stillExecutor.execute { bokehEngine.warmUp() }
            }
        },
        onStillCaptured = { frame -> handleStillCapturedAsync(frame) },
        onBurstCaptured = { burst -> handleBurstCapturedAsync(burst) },
        onRawCaptured = { bytes ->
            stillExecutor.execute { mediaSaver.saveRawDng(bytes) }
        },
        onFocusAutoReleased = {
            _uiState.update { it.copy(focusPointNormalized = null, focusLockedLabel = null) }
        },
        onError = { msg -> showBanner(msg) }
    )

    init {
        viewModelScope.launch {
            val saved = settingsRepo.settingsFlow.first()
            val color = ColorGradingParams(
                profile = saved.colorProfile,
                filterPreset = saved.filterPreset,
                googleHdrPlusEnabled = saved.googleHdrPlusEnabled,
                exposureOffset = saved.exposureOffset,
                shadowLift = saved.shadowLift,
                saturation = saved.saturation,
                redOrangeSaturation = saved.redOrangeSaturation,
                warmth = saved.warmth,
                lutIntensity = saved.lutIntensity,
                lutName = saved.lutName
            )
            glRenderer.setAspectRatio(saved.aspectRatio)
            glRenderer.updateColorParams(color)

            _uiState.update {
                it.copy(
                    mode = saved.mode,
                    activeLens = saved.lens,
                    continuousZoomRatio = saved.lens.targetZoomFallback,
                    aspectRatio = saved.aspectRatio,
                    timerOption = saved.timerOption,
                    flashMode = saved.flashMode,
                    bokehStrength = saved.bokehStrength,
                    colorParams = color,
                    googleHdrPlusEnabled = saved.googleHdrPlusEnabled,
                    wideApertureLock = saved.wideApertureLock,
                    selectedPhysicalAperture = saved.selectedPhysicalAperture.takeIf { it > 0f },
                    autoBoostScreenBrightness = saved.autoBoostBrightness,
                    showGrid = saved.showGrid,
                    showLeveler = saved.showLeveler,
                    saveRawDng = saved.saveRawDng,
                    saveOriginalWithBokeh = saved.saveOriginalWithBokeh,
                    videoQuality = saved.videoQuality,
                    videoStabilizationEnabled = saved.videoStabilizationEnabled,
                    videoCodec = saved.videoCodec,
                    videoBitrateQuality = saved.videoBitrateQuality,
                    videoAudioEnabled = saved.videoAudioEnabled,
                    kelvinManualEnabled = saved.kelvinManualEnabled,
                    kelvinValue = saved.kelvinValue
                )
            }
            if (saved.lens != LensSlot.FRONT) {
                lastBackLens = saved.lens
            }

            saved.lutUri?.let { uriStr ->
                loadCubeLutFromUri(Uri.parse(uriStr), saved.lutName ?: "Custom LUT", persist = false)
            }

            runHardwareProbe()
        }
    }

    fun runHardwareProbe() {
        viewModelScope.launch(Dispatchers.IO) {
            val report = CameraHardwareProbe.probe(getApplication())
            _probeReport.value = report
            lensMappings = report.resolvedLensMappings
            val backSlots = listOf(
                LensSlot.ULTRAWIDE_0_5X,
                LensSlot.MAIN_1X,
                LensSlot.TELE_2_5X,
                LensSlot.TELE_3X
            ).filter { lensMappings.containsKey(it) }

            val currentSlot = _uiState.value.activeLens
            val resolvedSlot = if (lensMappings.containsKey(currentSlot)) currentSlot
            else backSlots.firstOrNull { it == LensSlot.MAIN_1X } ?: lensMappings.keys.firstOrNull() ?: LensSlot.MAIN_1X

            val mainMapping = lensMappings[LensSlot.MAIN_1X]
            _uiState.update {
                it.copy(
                    availableLenses = backSlots,
                    activeLens = resolvedSlot,
                    currentLensMapping = lensMappings[resolvedSlot],
                    minHardwareZoom = minOf(lensMappings[resolvedSlot]?.minZoomRatio ?: 1f, mainMapping?.minZoomRatio ?: 0.5f),
                    maxHardwareZoom = maxOf(lensMappings[resolvedSlot]?.maxZoomRatio ?: 8f, mainMapping?.maxZoomRatio ?: 10f)
                )
            }
            if (isResumed && _uiState.value.permissionGranted && cameraSurface != null) {
                withContext(Dispatchers.Main) { openActiveCamera() }
            }
        }
    }

    fun onPermissionsChanged(granted: Boolean) {
        _uiState.update { it.copy(permissionGranted = granted) }
        if (granted && isResumed && cameraSurface != null && lensMappings.isNotEmpty()) {
            openActiveCamera()
        }
    }

    fun onResume() {
        isResumed = true
        cameraController.startBackgroundThreads()
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        if (_uiState.value.permissionGranted && cameraSurface != null && lensMappings.isNotEmpty()) {
            openActiveCamera()
        }
    }

    fun onPause() {
        shutterCountdownJob?.cancel()
        shutterCountdownJob = null
        if (_uiState.value.isRecording) {
            stopVideoRecording()
        }
        isResumed = false
        sensorManager.unregisterListener(this)
        cameraController.closeCamera()
        openedCameraId = null
        _uiState.update { it.copy(cameraReady = false, countdownRemainingSec = 0) }
    }

    private fun openActiveCamera() {
        val surface = cameraSurface ?: return
        val state = _uiState.value
        val mapping = lensMappings[state.activeLens]
            ?: lensMappings[LensSlot.MAIN_1X]
            ?: return

        val previewTarget = if (state.mode == CameraMode.VIDEO) mapping.videoPreviewSize else mapping.previewSize
        glRenderer.setCameraBufferSize(previewTarget)
        openedCameraId = mapping.cameraId
        cameraController.openCamera(
            lens = mapping,
            surface = surface,
            mode = state.mode,
            videoFps = state.videoQuality.fps,
            enableRaw = state.saveRawDng
        )
    }

    fun selectMode(mode: CameraMode) {
        if (_uiState.value.isRecording) {
            showBanner("Hãy dừng quay video trước khi chuyển chế độ")
            return
        }
        if (mode == _uiState.value.mode) return
        val wasVideo = _uiState.value.mode == CameraMode.VIDEO
        val isNowVideo = mode == CameraMode.VIDEO

        val updatedColor = when {
            mode == CameraMode.PORTRAIT && _uiState.value.colorParams.profile == ColorProfile.CLEAN_NATURAL ->
                _uiState.value.colorParams.copy(profile = ColorProfile.PORTRAIT_SKIN)
            mode != CameraMode.PORTRAIT && _uiState.value.colorParams.profile == ColorProfile.PORTRAIT_SKIN ->
                _uiState.value.colorParams.copy(profile = ColorProfile.CLEAN_NATURAL)
            else -> _uiState.value.colorParams
        }
        glRenderer.updateColorParams(updatedColor)

        _uiState.update {
            it.copy(
                mode = mode,
                colorParams = updatedColor,
                focusPointNormalized = null,
                focusLockedLabel = null
            )
        }
        viewModelScope.launch {
            settingsRepo.updateMode(mode)
            settingsRepo.updateColorParams(updatedColor)
        }
        if (wasVideo != isNowVideo) {
            openActiveCamera()
        } else {
            pushCameraParams()
        }
    }

    fun selectLens(slot: LensSlot) {
        if (_uiState.value.isRecording) {
            showBanner("Không đổi ống kính vật lý khi đang quay")
            return
        }
        val mapping = lensMappings[slot] ?: run {
            showBanner("Thiết bị không có ống kính ${slot.label}")
            return
        }
        if (slot != LensSlot.FRONT) {
            lastBackLens = slot
        }

        val targetZoom = mapping.zoomRatio
        val samePhysicalCamera = (openedCameraId == mapping.cameraId)

        _uiState.update {
            it.copy(
                activeLens = slot,
                continuousZoomRatio = targetZoom,
                currentLensMapping = mapping,
                cameraReady = samePhysicalCamera,
                focusPointNormalized = null,
                focusLockedLabel = null
            )
        }
        viewModelScope.launch { settingsRepo.updateLens(slot) }

        if (samePhysicalCamera) {
            cameraController.setZoomRatio(targetZoom)
        } else {
            openActiveCamera()
        }
    }

    fun setContinuousZoomRatio(zoom: Float) {
        val state = _uiState.value
        if (state.activeLens == LensSlot.FRONT) {
            val frontMax = state.currentLensMapping?.maxZoomRatio ?: 2.0f
            val clamped = zoom.coerceIn(1.0f, frontMax)
            _uiState.update { it.copy(continuousZoomRatio = clamped) }
            cameraController.setZoomRatio(clamped)
            return
        }

        val mainMapping = lensMappings[LensSlot.MAIN_1X] ?: state.currentLensMapping ?: return
        val clamped = zoom.coerceIn(state.minHardwareZoom, state.maxHardwareZoom)

        // Determine display slot matching zoom level
        val displaySlot = when {
            clamped < 0.85f && lensMappings.containsKey(LensSlot.ULTRAWIDE_0_5X) -> LensSlot.ULTRAWIDE_0_5X
            clamped >= 2.85f && lensMappings.containsKey(LensSlot.TELE_3X) -> LensSlot.TELE_3X
            clamped >= 2.25f && lensMappings.containsKey(LensSlot.TELE_2_5X) -> LensSlot.TELE_2_5X
            else -> LensSlot.MAIN_1X
        }

        // If currently on a standalone camera whose zoomRange cannot cover `clamped`, seamlessly move to logical MAIN_1X
        val currentMap = state.currentLensMapping
        if (currentMap != null && (clamped < currentMap.minZoomRatio || clamped > currentMap.maxZoomRatio)) {
            if (openedCameraId != mainMapping.cameraId) {
                _uiState.update {
                    it.copy(
                        activeLens = displaySlot,
                        continuousZoomRatio = clamped,
                        currentLensMapping = mainMapping
                    )
                }
                val surface = cameraSurface ?: return
                val previewTarget = if (state.mode == CameraMode.VIDEO) mainMapping.videoPreviewSize else mainMapping.previewSize
                glRenderer.setCameraBufferSize(previewTarget)
                openedCameraId = mainMapping.cameraId
                cameraController.openCamera(
                    lens = mainMapping.copy(zoomRatio = clamped),
                    surface = surface,
                    mode = state.mode,
                    videoFps = state.videoQuality.fps,
                    enableRaw = state.saveRawDng
                )
                return
            }
        }

        _uiState.update {
            it.copy(
                activeLens = displaySlot,
                continuousZoomRatio = clamped
            )
        }
        cameraController.setZoomRatio(clamped)
    }

    fun toggleFrontBack() {
        val current = _uiState.value.activeLens
        val target = if (current == LensSlot.FRONT) {
            if (lensMappings.containsKey(lastBackLens)) lastBackLens else LensSlot.MAIN_1X
        } else {
            if (lensMappings.containsKey(LensSlot.FRONT)) LensSlot.FRONT else {
                showBanner("Không tìm thấy camera trước")
                return
            }
        }
        selectLens(target)
    }

    fun cycleAspectRatio() {
        if (_uiState.value.mode == CameraMode.VIDEO) return
        val values = AspectRatioOption.entries
        val next = values[(values.indexOf(_uiState.value.aspectRatio) + 1) % values.size]
        glRenderer.setAspectRatio(next)
        _uiState.update { it.copy(aspectRatio = next) }
        viewModelScope.launch { settingsRepo.updateAspectRatio(next) }
    }

    fun cycleTimerOption() {
        val values = TimerOption.entries
        val next = values[(values.indexOf(_uiState.value.timerOption) + 1) % values.size]
        _uiState.update { it.copy(timerOption = next) }
        viewModelScope.launch { settingsRepo.updateTimerOption(next) }
    }

    fun toggleVideoResolution() {
        if (_uiState.value.isRecording) return
        val supported = _uiState.value.supportedVideoQualities
        val cur = _uiState.value.videoQuality
        val want4K = cur.width < 3840
        val candidate = if (want4K) {
            supported.firstOrNull { it.width >= 3840 && it.fps == cur.fps }
                ?: supported.firstOrNull { it.width >= 3840 }
        } else {
            supported.firstOrNull { it.width < 3840 && it.fps == cur.fps }
                ?: supported.firstOrNull { it.width < 3840 }
        }
        if (candidate != null && candidate != cur) {
            setVideoQuality(candidate)
        } else {
            showBanner("Ống kính hiện tại không hỗ trợ độ phân giải này")
        }
    }

    fun toggleVideoFps() {
        if (_uiState.value.isRecording) return
        val supported = _uiState.value.supportedVideoQualities
        val cur = _uiState.value.videoQuality
        val want60 = cur.fps < 60
        val candidate = if (want60) {
            supported.firstOrNull { it.width == cur.width && it.fps >= 60 }
                ?: supported.firstOrNull { it.fps >= 60 }
        } else {
            supported.firstOrNull { it.width == cur.width && it.fps == 30 }
                ?: supported.firstOrNull { it.fps == 30 }
        }
        if (candidate != null && candidate != cur) {
            setVideoQuality(candidate)
        } else {
            showBanner("Ống kính hiện tại không hỗ trợ 60fps")
        }
    }

    fun setVideoQuality(quality: VideoQuality) {
        if (_uiState.value.isRecording) return
        if (!_uiState.value.supportedVideoQualities.contains(quality)) {
            showBanner("${quality.label} không được phần cứng hỗ trợ")
            return
        }
        _uiState.update { it.copy(videoQuality = quality) }
        viewModelScope.launch { settingsRepo.updateVideoQuality(quality) }
        if (_uiState.value.mode == CameraMode.VIDEO) {
            openActiveCamera()
        }
    }

    fun setVideoStabilization(enabled: Boolean) {
        _uiState.update { it.copy(videoStabilizationEnabled = enabled) }
        viewModelScope.launch { settingsRepo.updateVideoStabilization(enabled) }
        pushCameraParams()
    }

    fun setVideoCodec(codec: VideoCodecOption) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(videoCodec = codec) }
        viewModelScope.launch { settingsRepo.updateVideoCodec(codec) }
    }

    fun setVideoBitrate(bitrate: VideoBitrateQuality) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(videoBitrateQuality = bitrate) }
        viewModelScope.launch { settingsRepo.updateVideoBitrate(bitrate) }
    }

    fun setVideoAudioEnabled(enabled: Boolean) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(videoAudioEnabled = enabled) }
        viewModelScope.launch { settingsRepo.updateVideoAudio(enabled) }
    }

    fun setTorchEnabled(enabled: Boolean) {
        val next = if (enabled) FlashMode.TORCH else FlashMode.OFF
        _uiState.update { it.copy(flashMode = next) }
        viewModelScope.launch { settingsRepo.updateFlashMode(next) }
        pushCameraParams()
    }

    fun cycleFlashMode() {
        val values = FlashMode.entries
        val next = values[(values.indexOf(_uiState.value.flashMode) + 1) % values.size]
        _uiState.update { it.copy(flashMode = next) }
        viewModelScope.launch { settingsRepo.updateFlashMode(next) }
        pushCameraParams()
    }

    fun toggleAeWbLock() {
        val nextLocked = !(_uiState.value.aeLocked && _uiState.value.awbLocked)
        _uiState.update {
            it.copy(
                aeLocked = nextLocked,
                awbLocked = nextLocked
            )
        }
        pushCameraParams()
        showBanner(if (nextLocked) "Đã khóa AE / WB" else "Đã mở khóa AE / WB")
    }

    fun setEvIndex(ev: Int) {
        val clamped = ev.coerceIn(_uiState.value.evMin, _uiState.value.evMax)
        _uiState.update { it.copy(evIndex = clamped) }
        pushCameraParams()
    }

    fun setKelvin(manual: Boolean, kelvin: Int = _uiState.value.kelvinValue) {
        val clampedK = kelvin.coerceIn(2600, 7800)
        _uiState.update {
            it.copy(
                kelvinManualEnabled = manual,
                kelvinValue = clampedK
            )
        }
        viewModelScope.launch { settingsRepo.updateKelvin(manual, clampedK) }
        pushCameraParams()
    }

    fun onTapToFocus(normX: Float, normY: Float) {
        val mode = _uiState.value.mode
        val autoReleaseMs = if (mode == CameraMode.PRODUCT) 2000L else 4000L
        _uiState.update {
            it.copy(
                focusPointNormalized = normX to normY,
                focusLockedLabel = if (mode == CameraMode.PRODUCT) "AF 2s" else "AF"
            )
        }
        cameraController.triggerTouchFocus(normX, normY, autoReleaseAfterMs = autoReleaseMs)
    }

    fun onLongPressFocusLock(normX: Float, normY: Float) {
        _uiState.update {
            it.copy(
                aeLocked = true,
                awbLocked = true,
                focusPointNormalized = normX to normY,
                focusLockedLabel = "AE/AF LOCK"
            )
        }
        cameraController.triggerTouchFocus(normX, normY, autoReleaseAfterMs = 0L)
        pushCameraParams()
        showBanner("Đã khóa AE/AF")
    }

    fun setBokehStrength(strength: BokehStrength) {
        _uiState.update { it.copy(bokehStrength = strength) }
        viewModelScope.launch { settingsRepo.updateBokehStrength(strength) }
    }

    fun selectFilterPreset(preset: ColorFilterPreset) {
        val updated = _uiState.value.colorParams.copy(filterPreset = preset)
        updateColorParams(updated)
    }

    fun setGoogleHdrPlusEnabled(enabled: Boolean) {
        val updatedColor = _uiState.value.colorParams.copy(googleHdrPlusEnabled = enabled)
        glRenderer.updateColorParams(updatedColor)
        _uiState.update {
            it.copy(
                googleHdrPlusEnabled = enabled,
                colorParams = updatedColor
            )
        }
        viewModelScope.launch {
            settingsRepo.updateGoogleHdrPlus(enabled)
            settingsRepo.updateColorParams(updatedColor)
        }
        showBanner(if (enabled) "Đã bật Google HDR+ (đa khung 4x)" else "Đã tắt Google HDR+")
    }

    fun updateColorParams(params: ColorGradingParams) {
        glRenderer.updateColorParams(params)
        _uiState.update { it.copy(colorParams = params) }
        viewModelScope.launch { settingsRepo.updateColorParams(params) }
    }

    fun loadCubeLutFromUri(uri: Uri, displayName: String, persist: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val input = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?: error("Không thể đọc file .cube")
                val lutData = input.use { CubeLutParser.parse(it, displayName) }
                glRenderer.setCubeLut(lutData)
                stillGpuProcessor.setCubeLut(lutData)

                val updated = _uiState.value.colorParams.copy(
                    profile = ColorProfile.CUSTOM_LUT,
                    lutName = lutData.title
                )
                glRenderer.updateColorParams(updated)
                _uiState.update { it.copy(colorParams = updated) }
                if (persist) {
                    settingsRepo.updateLutSelection(uri.toString(), lutData.title)
                    settingsRepo.updateColorParams(updated)
                }
                showBanner("Đã nạp 3D LUT: ${lutData.title} (${lutData.size}³)")
            } catch (t: Throwable) {
                showBanner("Lỗi đọc file .cube: ${t.message}")
            }
        }
    }

    fun clearCubeLut() {
        glRenderer.setCubeLut(null)
        stillGpuProcessor.setCubeLut(null)
        val updated = _uiState.value.colorParams.copy(
            profile = ColorProfile.CLEAN_NATURAL,
            lutName = null
        )
        glRenderer.updateColorParams(updated)
        _uiState.update { it.copy(colorParams = updated) }
        viewModelScope.launch {
            settingsRepo.updateLutSelection(null, null)
            settingsRepo.updateColorParams(updated)
        }
        showBanner("Đã gỡ 3D LUT")
    }

    fun setWideApertureLock(enabled: Boolean) {
        _uiState.update { it.copy(wideApertureLock = enabled) }
        viewModelScope.launch { settingsRepo.updateWideApertureLock(enabled) }
        pushCameraParams()
    }

    fun selectPhysicalAperture(aperture: Float) {
        _uiState.update { it.copy(selectedPhysicalAperture = aperture, wideApertureLock = true) }
        viewModelScope.launch {
            settingsRepo.updateSelectedPhysicalAperture(aperture)
            settingsRepo.updateWideApertureLock(true)
        }
        pushCameraParams()
        showBanner("Khẩu độ ống kính: f/$aperture")
    }

    fun setAutoBoostBrightness(enabled: Boolean) {
        _uiState.update { it.copy(autoBoostScreenBrightness = enabled) }
        viewModelScope.launch { settingsRepo.updateAutoBoostBrightness(enabled) }
    }

    fun setShowGrid(enabled: Boolean) {
        _uiState.update { it.copy(showGrid = enabled) }
        viewModelScope.launch { settingsRepo.updateShowGrid(enabled) }
    }

    fun setShowLeveler(enabled: Boolean) {
        _uiState.update { it.copy(showLeveler = enabled) }
        viewModelScope.launch { settingsRepo.updateShowLeveler(enabled) }
    }

    fun setSaveRawDng(enabled: Boolean) {
        _uiState.update { it.copy(saveRawDng = enabled) }
        viewModelScope.launch { settingsRepo.updateSaveRawDng(enabled) }
        openActiveCamera()
    }

    fun setSaveOriginalWithBokeh(enabled: Boolean) {
        _uiState.update { it.copy(saveOriginalWithBokeh = enabled) }
        viewModelScope.launch { settingsRepo.updateSaveOriginalWithBokeh(enabled) }
    }

    fun onShutterClicked() {
        val state = _uiState.value
        if (!state.cameraReady) return

        // Cancel pending timer if tapped again during countdown
        if (state.countdownRemainingSec > 0) {
            shutterCountdownJob?.cancel()
            shutterCountdownJob = null
            _uiState.update { it.copy(countdownRemainingSec = 0) }
            return
        }

        if (state.mode == CameraMode.VIDEO) {
            if (state.isRecording) stopVideoRecording() else startVideoRecording()
            return
        }

        val timerSec = state.timerOption.seconds
        if (timerSec > 0) {
            shutterCountdownJob = viewModelScope.launch {
                for (sec in timerSec downTo 1) {
                    _uiState.update { it.copy(countdownRemainingSec = sec) }
                    delay(1000)
                }
                _uiState.update { it.copy(countdownRemainingSec = 0, processingCount = it.processingCount + 1) }
                triggerPhotoCapture()
            }
        } else {
            _uiState.update { it.copy(processingCount = it.processingCount + 1) }
            triggerPhotoCapture()
        }
    }

    private fun triggerPhotoCapture() {
        if (_uiState.value.googleHdrPlusEnabled) {
            cameraController.captureHdrPlusBurst(4)
        } else {
            cameraController.captureStill()
        }
    }

    fun toggleVideoPauseResume() {
        val state = _uiState.value
        if (!state.isRecording) return
        if (state.isRecordingPaused) {
            videoRecorder.resume()
            _uiState.update { it.copy(isRecordingPaused = false) }
        } else {
            videoRecorder.pause()
            _uiState.update { it.copy(isRecordingPaused = true) }
        }
    }

    private fun startVideoRecording() {
        val s = _uiState.value
        val encSurface = videoRecorder.start(
            quality = s.videoQuality,
            codecOption = s.videoCodec,
            bitrateQuality = s.videoBitrateQuality,
            audioEnabled = s.videoAudioEnabled
        ) ?: return
        glRenderer.attachVideoSurface(
            recorder = videoRecorder,
            surface = encSurface,
            width = videoRecorder.videoWidth,
            height = videoRecorder.videoHeight
        )
        _uiState.update {
            it.copy(
                isRecording = true,
                isRecordingPaused = false,
                recordingDurationSec = 0L
            )
        }
        recordingTimerJob?.cancel()
        recordingTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                if (_uiState.value.isRecording && !_uiState.value.isRecordingPaused) {
                    _uiState.update { it.copy(recordingDurationSec = it.recordingDurationSec + 1L) }
                }
            }
        }
    }

    private fun stopVideoRecording() {
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        _uiState.update { it.copy(isRecording = false, isRecordingPaused = false) }
        glRenderer.detachVideoSurface {
            viewModelScope.launch(Dispatchers.IO) {
                val saved = videoRecorder.stop()
                if (saved != null) {
                    _uiState.update {
                        it.copy(
                            lastCaptured = CapturedMediaItem(
                                uri = saved.first,
                                displayName = saved.second,
                                isVideo = true
                            )
                        )
                    }
                    showBanner("Đã lưu video: ${saved.second}")
                }
            }
        }
    }

    private fun handleStillCapturedAsync(frame: StillCaptureFrame) {
        val snapshot = _uiState.value
        stillExecutor.execute {
            processYuvAndSave(
                yuv = frame.yuvData,
                metadata = frame.metadata,
                sensorOrientation = frame.sensorOrientation,
                isFront = frame.isFront,
                snapshot = snapshot
            )
        }
    }

    private fun handleBurstCapturedAsync(burst: StillBurstFrame) {
        val snapshot = _uiState.value
        stillExecutor.execute {
            val merged = PixelHdrPlusProcessor.mergeBurst(burst.frames)
            processYuvAndSave(
                yuv = merged,
                metadata = burst.metadata,
                sensorOrientation = burst.sensorOrientation,
                isFront = burst.isFront,
                snapshot = snapshot
            )
        }
    }

    private fun processYuvAndSave(
        yuv: YuvFrameData,
        metadata: CaptureMetadata,
        sensorOrientation: Int,
        isFront: Boolean,
        snapshot: CameraUiState
    ) {
        var baseBitmap: Bitmap? = null
        var bokehBitmap: Bitmap? = null
        try {
            baseBitmap = stillGpuProcessor.processYuvToBitmap(
                yuv = yuv,
                sensorOrientation = sensorOrientation,
                isFront = isFront,
                aspectRatio = snapshot.aspectRatio,
                colorParams = snapshot.colorParams
            )

            val shouldRunBokeh = (snapshot.mode == CameraMode.PRODUCT || snapshot.mode == CameraMode.PORTRAIT) &&
                snapshot.bokehStrength != BokehStrength.OFF

            if (shouldRunBokeh) {
                val originalSaved = if (snapshot.saveOriginalWithBokeh) {
                    mediaSaver.saveBitmapAsJpeg(baseBitmap, metadata, suffix = "_ORIG")
                } else null

                val mask = bokehEngine.segmentForeground(baseBitmap, snapshot.focusPointNormalized)
                originalSaved?.first?.let { maskCache.put(it.toString(), mask) }

                bokehBitmap = lensBokehRenderer.applyLensBokeh(baseBitmap, mask, snapshot.bokehStrength)
                val bokehSaved = mediaSaver.saveBitmapAsJpeg(bokehBitmap, metadata, suffix = "_BOKEH")

                if (bokehSaved != null) {
                    _uiState.update {
                        it.copy(
                            lastCaptured = CapturedMediaItem(
                                uri = bokehSaved.first,
                                displayName = bokehSaved.second,
                                originalUri = originalSaved?.first,
                                bokehApplied = true,
                                bokehStrength = snapshot.bokehStrength
                            )
                        )
                    }
                }
            } else {
                val saved = mediaSaver.saveBitmapAsJpeg(baseBitmap, metadata)
                if (saved != null) {
                    _uiState.update {
                        it.copy(
                            lastCaptured = CapturedMediaItem(
                                uri = saved.first,
                                displayName = saved.second
                            )
                        )
                    }
                } else {
                    showBanner("Lỗi lưu ảnh vào DCIM/CleanCam")
                }
            }
        } catch (t: Throwable) {
            showBanner("Lỗi xử lý ảnh: ${t.message}")
        } finally {
            baseBitmap?.recycle()
            bokehBitmap?.recycle()
            _uiState.update {
                it.copy(processingCount = (it.processingCount - 1).coerceAtLeast(0))
            }
        }
    }

    suspend fun reapplyBokehInPreview(item: CapturedMediaItem, newStrength: BokehStrength): CapturedMediaItem? {
        val origUri = item.originalUri ?: return null
        return withContext(stillDispatcher) {
            try {
                val src = ImageDecoder.createSource(getApplication<Application>().contentResolver, origUri)
                val origBitmap = ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val resultBitmap = if (newStrength == BokehStrength.OFF) {
                    origBitmap
                } else {
                    val key = origUri.toString()
                    val mask = maskCache.get(key) ?: bokehEngine.segmentForeground(origBitmap, _uiState.value.focusPointNormalized).also {
                        maskCache.put(key, it)
                    }
                    lensBokehRenderer.applyLensBokeh(origBitmap, mask, newStrength)
                }

                val saved = mediaSaver.saveBitmapAsJpeg(
                    resultBitmap,
                    CaptureMetadata(modeLabel = "Re-Bokeh ${newStrength.fStopLabel}"),
                    suffix = "_${newStrength.name}"
                )
                if (resultBitmap !== origBitmap) resultBitmap.recycle()
                origBitmap.recycle()

                if (saved != null) {
                    val updated = item.copy(
                        uri = saved.first,
                        displayName = saved.second,
                        bokehApplied = newStrength != BokehStrength.OFF,
                        bokehStrength = newStrength
                    )
                    _uiState.update { it.copy(lastCaptured = updated) }
                    showBanner("Đã lưu bản mờ ${newStrength.fStopLabel}")
                    updated
                } else null
            } catch (t: Throwable) {
                showBanner("Lỗi chỉnh lại độ mờ: ${t.message}")
                null
            }
        }
    }

    fun exportProbeJson(): String? {
        val report = _probeReport.value ?: return null
        val json = CameraHardwareProbe.toJsonString(report)
        val saved = mediaSaver.saveProbeJsonToDownloads(json)
        return if (saved != null) {
            showBanner("Đã xuất JSON: Downloads/CleanCam/${saved.second}")
            json
        } else {
            showBanner("Không thể ghi file JSON vào Downloads")
            json
        }
    }

    fun getProbeJsonText(): String {
        val report = _probeReport.value ?: return "{}"
        return CameraHardwareProbe.toJsonString(report)
    }

    fun deleteCapturedItem(item: CapturedMediaItem) {
        viewModelScope.launch(Dispatchers.IO) {
            mediaSaver.deleteMediaUri(item.uri)
            _uiState.update { state ->
                if (state.lastCaptured?.uri == item.uri) state.copy(lastCaptured = null) else state
            }
            showBanner("Đã xóa file")
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    private fun showBanner(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
    }

    private fun pushCameraParams() {
        val s = _uiState.value
        cameraController.updateParams(
            mode = s.mode,
            flash = s.flashMode,
            aeLock = s.aeLocked,
            awbLock = s.awbLocked,
            ev = s.evIndex,
            wideAperture = s.wideApertureLock,
            physicalAperture = s.selectedPhysicalAperture,
            kelvinManual = s.kelvinManualEnabled,
            kelvin = s.kelvinValue,
            zoomRatio = s.continuousZoomRatio,
            videoStabilization = s.videoStabilizationEnabled
        )
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !_uiState.value.showLeveler) return
        val x = event.values[0]
        val y = event.values[1]
        val roll = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
        _uiState.update { it.copy(horizonRollDeg = roll) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onCleared() {
        super.onCleared()
        shutterCountdownJob?.cancel()
        sensorManager.unregisterListener(this)
        if (_uiState.value.isRecording) {
            videoRecorder.stop()
        }
        cameraController.closeCamera()
        cameraController.stopBackgroundThreads()
        glRenderer.release()
        stillExecutor.execute {
            stillGpuProcessor.release()
            lensBokehRenderer.release()
            bokehEngine.release()
        }
        stillExecutor.shutdown()
    }
}
