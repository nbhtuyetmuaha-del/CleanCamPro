package com.cleancam.pro.model

import android.net.Uri
import android.util.Size

enum class CameraMode(val label: String) {
    PRODUCT("Sản phẩm"),
    PORTRAIT("Chân dung"),
    PHOTO("Ảnh"),
    VIDEO("Video")
}

enum class LensSlot(val label: String, val targetZoomFallback: Float) {
    ULTRAWIDE_0_5X("0.5x", 0.5f),
    MAIN_1X("1x", 1.0f),
    TELE_3X("3x", 3.0f),
    FRONT("Trước", 1.0f)
}

enum class AspectRatioOption(val label: String, val widthRatio: Int, val heightRatio: Int) {
    RATIO_4_3("4:3", 3, 4),   // Portrait sensor orientation 3:4
    RATIO_1_1("1:1", 1, 1),
    RATIO_16_9("16:9", 9, 16) // Portrait sensor orientation 9:16
}

enum class ColorProfile(val label: String) {
    CLEAN_NATURAL("Clean Natural"),
    PORTRAIT_SKIN("Portrait Skin"),
    NEUTRAL_FLAT("Neutral Flat"),
    CUSTOM_LUT("3D LUT")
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

enum class VideoQuality(val label: String, val width: Int, val height: Int, val fps: Int) {
    FHD_30("1080p 30", 1920, 1080, 30),
    FHD_60("1080p 60", 1920, 1080, 60),
    UHD_30("4K 30", 3840, 2160, 30),
    UHD_60("4K 60", 3840, 2160, 60)
}

data class ColorGradingParams(
    val profile: ColorProfile = ColorProfile.CLEAN_NATURAL,
    val exposureOffset: Float = 0.0f,        // -1.0 .. +1.0 (shader lift/EV fine)
    val shadowLift: Float = 0.22f,           // 0.0 .. 1.0 (Clean Natural lifts crushed shadows cleanly)
    val saturation: Float = 0.94f,           // 0.5 .. 1.3 (0.94 avoids stock oversaturation)
    val redOrangeSaturation: Float = 0.92f,  // 0.5 .. 1.2 (0.92 cleans skin & white product tint)
    val warmth: Float = 0.0f,                // -0.3 .. +0.3
    val lutIntensity: Float = 0.85f,         // 0.0 .. 1.0
    val lutName: String? = null
)

data class LensMapping(
    val slot: LensSlot,
    val cameraId: String,
    val physicalId: String? = null,
    val focalLengthMm: Float,
    val apertures: List<Float>,
    val zoomRatio: Float = 1.0f,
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
    val sensorOrientation: Int = 90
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
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val flashMode: FlashMode = FlashMode.OFF,
    val bokehStrength: BokehStrength = BokehStrength.MEDIUM,
    val colorParams: ColorGradingParams = ColorGradingParams(),
    val aeLocked: Boolean = false,
    val awbLocked: Boolean = false,
    val evIndex: Int = 0,
    val evMin: Int = -12,
    val evMax: Int = 12,
    val evStep: Float = 0.333f,
    val kelvinManualEnabled: Boolean = false,
    val kelvinValue: Int = 5200,
    val wideApertureLock: Boolean = true,
    val autoBoostScreenBrightness: Boolean = true,
    val showGrid: Boolean = true,
    val showLeveler: Boolean = true,
    val saveRawDng: Boolean = false,
    val saveOriginalWithBokeh: Boolean = true,
    val videoQuality: VideoQuality = VideoQuality.UHD_30,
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
