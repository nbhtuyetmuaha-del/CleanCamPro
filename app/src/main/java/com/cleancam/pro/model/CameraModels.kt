package com.cleancam.pro.model

import android.net.Uri
import android.util.Size

enum class CameraMode(val label: String) {
    PRODUCT("Khẩu độ"),
    PORTRAIT("Chân dung"),
    PHOTO("Ảnh"),
    VIDEO("Video")
}

enum class LensSlot(val label: String, val targetZoomFallback: Float) {
    ULTRAWIDE_0_5X("0.5x", 0.5f),
    MAIN_1X("1x", 1.0f),
    TELE_2_5X("2.5x", 2.5f),
    TELE_3X("3x", 3.0f),
    FRONT("Trước", 1.0f)
}

enum class AspectRatioOption(val label: String, val widthRatio: Int, val heightRatio: Int) {
    RATIO_4_3("4:3", 3, 4),
    RATIO_1_1("1:1", 1, 1),
    RATIO_16_9("16:9", 9, 16)
}

enum class TimerOption(val label: String, val seconds: Int) {
    OFF("Tắt", 0),
    THREE_SEC("3s", 3),
    TEN_SEC("10s", 10)
}

enum class ColorProfile(val label: String) {
    CLEAN_NATURAL("Clean Natural"),
    PORTRAIT_SKIN("Portrait Skin"),
    NEUTRAL_FLAT("Neutral Flat"),
    CUSTOM_LUT("3D LUT")
}

enum class FilterGroup(val label: String) {
    BASE("Gốc"),
    LEICA("Leica"),
    IPHONE("iPhone")
}

enum class ColorFilterPreset(
    val shaderId: Int,
    val label: String,
    val group: FilterGroup
) {
    ORIGINAL(0, "Original", FilterGroup.BASE),
    LEICA_AUTHENTIC(1, "Authentic", FilterGroup.LEICA),
    LEICA_VIBRANT(2, "Vibrant", FilterGroup.LEICA),
    LEICA_BW(3, "B&W Mono", FilterGroup.LEICA),
    IPHONE_VIVID(4, "Vivid", FilterGroup.IPHONE),
    IPHONE_RICH_CONTRAST(5, "Rich Contrast", FilterGroup.IPHONE),
    IPHONE_WARM(6, "Warm", FilterGroup.IPHONE),
    IPHONE_COOL(7, "Cool", FilterGroup.IPHONE),
    IPHONE_DRAMATIC(8, "Dramatic", FilterGroup.IPHONE)
}

enum class BokehStrength(val label: String, val fStopLabel: String, val blurRadiusPx: Float) {
    OFF("Tắt", "Tắt", 0f),
    LIGHT("Nhẹ", "f/2.8", 8f),
    MEDIUM("Vừa", "f/2.0", 16f),
    STRONG("Mạnh", "f/1.4", 26f)
}

enum class FlashMode(val label: String) {
    OFF("Tắt"),
    AUTO("Tự động"),
    ON("Bật"),
    TORCH("Đèn pin")
}

enum class VideoQuality(val label: String, val resBadge: String, val fpsBadge: String, val width: Int, val height: Int, val fps: Int) {
    FHD_30("1080p 30fps", "HD", "30", 1920, 1080, 30),
    FHD_60("1080p 60fps", "HD", "60", 1920, 1080, 60),
    UHD_30("4K 30fps", "4K", "30", 3840, 2160, 30),
    UHD_60("4K 60fps", "4K", "60", 3840, 2160, 60)
}

enum class VideoCodecOption(val label: String) {
    H264("H.264"),
    HEVC("HEVC (H.265)")
}

enum class VideoBitrateQuality(val label: String, val multiplier: Float) {
    STANDARD("Tiêu chuẩn", 0.72f),
    HIGH("Cao", 1.0f)
}

data class ColorGradingParams(
    val profile: ColorProfile = ColorProfile.CLEAN_NATURAL,
    val filterPreset: ColorFilterPreset = ColorFilterPreset.ORIGINAL,
    val googleHdrPlusEnabled: Boolean = false,
    val exposureOffset: Float = 0.0f,
    val shadowLift: Float = 0.22f,
    val saturation: Float = 0.94f,
    val redOrangeSaturation: Float = 0.92f,
    val warmth: Float = 0.0f,
    val lutIntensity: Float = 0.85f,
    val lutName: String? = null
)

data class LensMapping(
    val slot: LensSlot,
    val cameraId: String,
    val physicalId: String? = null,
    val focalLengthMm: Float,
    val apertures: List<Float>,
    val zoomRatio: Float = 1.0f,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 10.0f,
    val isZoomFallback: Boolean = false,
    val supportsZsl: Boolean = false,
    val supportsRaw: Boolean = false,
    val supportsOis: Boolean = false,
    val supportsEis: Boolean = false,
    val supportsManualAperture: Boolean = false,
    val aeRangeMin: Int = -12,
    val aeRangeMax: Int = 12,
    val aeStep: Float = 0.333f,
    val maxStillSize: Size = Size(4000, 3000),
    val previewSize: Size = Size(1440, 1080),
    val videoPreviewSize: Size = Size(1920, 1080),
    val sensorOrientation: Int = 90,
    val supportedVideoQualities: List<VideoQuality> = VideoQuality.entries
)

data class ProbedCameraInfo(
    val cameraId: String,
    val facing: String,
    val hardwareLevel: String,
    val physicalCameraIds: List<String>,
    val focalLengthsMm: List<Float>,
    val apertures: List<Float>,
    val sensorSizeMm: String,
    val pixelArraySize: String,
    val sensorOrientation: Int,
    val zoomRange: String,
    val aeCompensationRange: String,
    val aeCompensationStep: Float,
    val capabilities: List<String>,
    val noiseReductionModes: List<String>,
    val edgeModes: List<String>,
    val oisModes: List<String>,
    val videoStabilizationModes: List<String>,
    val awbModes: List<String>,
    val jpegSizes: List<String>,
    val yuvSizes: List<String>,
    val rawSizes: List<String>,
    val availableCaptureRequestKeys: List<String>,
    val availableSessionKeys: List<String>,
    val probeError: String? = null
)

data class HardwareProbeReport(
    val deviceManufacturer: String,
    val deviceModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val timestampIso: String,
    val cameras: List<ProbedCameraInfo>,
    val resolvedLensMappings: Map<LensSlot, LensMapping>
)

data class CapturedMediaItem(
    val uri: Uri,
    val displayName: String,
    val isVideo: Boolean = false,
    val originalUri: Uri? = null,
    val bokehApplied: Boolean = false,
    val bokehStrength: BokehStrength = BokehStrength.OFF,
    val timestampMs: Long = System.currentTimeMillis()
)

data class CameraUiState(
    val mode: CameraMode = CameraMode.PRODUCT,
    val activeLens: LensSlot = LensSlot.MAIN_1X,
    val availableLenses: List<LensSlot> = listOf(LensSlot.MAIN_1X),
    val currentLensMapping: LensMapping? = null,
    val continuousZoomRatio: Float = 1.0f,
    val minHardwareZoom: Float = 0.5f,
    val maxHardwareZoom: Float = 10.0f,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val timerOption: TimerOption = TimerOption.OFF,
    val countdownRemainingSec: Int = 0,
    val flashMode: FlashMode = FlashMode.OFF,
    val bokehStrength: BokehStrength = BokehStrength.MEDIUM,
    val colorParams: ColorGradingParams = ColorGradingParams(),
    val googleHdrPlusEnabled: Boolean = false,
    val aeLocked: Boolean = false,
    val awbLocked: Boolean = false,
    val evIndex: Int = 0,
    val evMin: Int = -12,
    val evMax: Int = 12,
    val evStep: Float = 0.333f,
    val kelvinManualEnabled: Boolean = false,
    val kelvinValue: Int = 5200,
    val wideApertureLock: Boolean = true,
    val selectedPhysicalAperture: Float? = null,
    val autoBoostScreenBrightness: Boolean = true,
    val showGrid: Boolean = true,
    val showLeveler: Boolean = true,
    val saveRawDng: Boolean = false,
    val saveOriginalWithBokeh: Boolean = true,
    val videoQuality: VideoQuality = VideoQuality.UHD_30,
    val supportedVideoQualities: List<VideoQuality> = VideoQuality.entries,
    val videoStabilizationEnabled: Boolean = true,
    val videoCodec: VideoCodecOption = VideoCodecOption.H264,
    val videoBitrateQuality: VideoBitrateQuality = VideoBitrateQuality.HIGH,
    val videoAudioEnabled: Boolean = true,
    val isRecording: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val recordingDurationSec: Long = 0L,
    val processingCount: Int = 0,
    val lastCaptured: CapturedMediaItem? = null,
    val focusPointNormalized: Pair<Float, Float>? = null,
    val focusLockedLabel: String? = null,
    val horizonRollDeg: Float = 0f,
    val statusBanner: String? = null,
    val cameraReady: Boolean = false,
    val permissionGranted: Boolean = false
)
