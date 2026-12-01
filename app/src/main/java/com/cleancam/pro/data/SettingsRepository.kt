package com.cleancam.pro.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cleancam.pro.model.AspectRatioOption
import com.cleancam.pro.model.BokehStrength
import com.cleancam.pro.model.CameraMode
import com.cleancam.pro.model.ColorFilterPreset
import com.cleancam.pro.model.ColorGradingParams
import com.cleancam.pro.model.ColorProfile
import com.cleancam.pro.model.FlashMode
import com.cleancam.pro.model.LensSlot
import com.cleancam.pro.model.TimerOption
import com.cleancam.pro.model.VideoBitrateQuality
import com.cleancam.pro.model.VideoCodecOption
import com.cleancam.pro.model.VideoQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "cleancam_settings")

data class PersistedSettings(
    val mode: CameraMode = CameraMode.PRODUCT,
    val lens: LensSlot = LensSlot.MAIN_1X,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val timerOption: TimerOption = TimerOption.OFF,
    val flashMode: FlashMode = FlashMode.OFF,
    val bokehStrength: BokehStrength = BokehStrength.MEDIUM,
    val colorProfile: ColorProfile = ColorProfile.CLEAN_NATURAL,
    val filterPreset: ColorFilterPreset = ColorFilterPreset.ORIGINAL,
    val googleHdrPlusEnabled: Boolean = false,
    val exposureOffset: Float = 0.0f,
    val shadowLift: Float = 0.22f,
    val saturation: Float = 0.94f,
    val redOrangeSaturation: Float = 0.92f,
    val warmth: Float = 0.0f,
    val lutIntensity: Float = 0.85f,
    val lutUri: String? = null,
    val lutName: String? = null,
    val wideApertureLock: Boolean = true,
    val selectedPhysicalAperture: Float = 0f, // 0f means auto-widest
    val autoBoostBrightness: Boolean = true,
    val showGrid: Boolean = true,
    val showLeveler: Boolean = true,
    val saveRawDng: Boolean = false,
    val saveOriginalWithBokeh: Boolean = true,
    val videoQuality: VideoQuality = VideoQuality.UHD_30,
    val videoStabilizationEnabled: Boolean = true,
    val videoCodec: VideoCodecOption = VideoCodecOption.H264,
    val videoBitrateQuality: VideoBitrateQuality = VideoBitrateQuality.HIGH,
    val videoAudioEnabled: Boolean = true,
    val kelvinManualEnabled: Boolean = false,
    val kelvinValue: Int = 5200
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val MODE = stringPreferencesKey("mode")
        val LENS = stringPreferencesKey("lens")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val TIMER_OPTION = stringPreferencesKey("timer_option")
        val FLASH_MODE = stringPreferencesKey("flash_mode")
        val BOKEH_STRENGTH = stringPreferencesKey("bokeh_strength")
        val COLOR_PROFILE = stringPreferencesKey("color_profile")
        val FILTER_PRESET = stringPreferencesKey("filter_preset")
        val GOOGLE_HDR_PLUS = booleanPreferencesKey("google_hdr_plus")
        val EXPOSURE_OFFSET = floatPreferencesKey("exposure_offset")
        val SHADOW_LIFT = floatPreferencesKey("shadow_lift")
        val SATURATION = floatPreferencesKey("saturation")
        val RED_ORANGE_SATURATION = floatPreferencesKey("red_orange_saturation")
        val WARMTH = floatPreferencesKey("warmth")
        val LUT_INTENSITY = floatPreferencesKey("lut_intensity")
        val LUT_URI = stringPreferencesKey("lut_uri")
        val LUT_NAME = stringPreferencesKey("lut_name")
        val WIDE_APERTURE_LOCK = booleanPreferencesKey("wide_aperture_lock")
        val SELECTED_APERTURE = floatPreferencesKey("selected_physical_aperture")
        val AUTO_BOOST_BRIGHTNESS = booleanPreferencesKey("auto_boost_brightness")
        val SHOW_GRID = booleanPreferencesKey("show_grid")
        val SHOW_LEVELER = booleanPreferencesKey("show_leveler")
        val SAVE_RAW_DNG = booleanPreferencesKey("save_raw_dng")
        val SAVE_ORIGINAL_BOKEH = booleanPreferencesKey("save_original_bokeh")
        val VIDEO_QUALITY = stringPreferencesKey("video_quality")
        val VIDEO_STAB = booleanPreferencesKey("video_stab")
        val VIDEO_CODEC = stringPreferencesKey("video_codec")
        val VIDEO_BITRATE = stringPreferencesKey("video_bitrate")
        val VIDEO_AUDIO = booleanPreferencesKey("video_audio")
        val KELVIN_MANUAL = booleanPreferencesKey("kelvin_manual")
        val KELVIN_VALUE = intPreferencesKey("kelvin_value")
    }

    val settingsFlow: Flow<PersistedSettings> = context.dataStore.data.map { prefs ->
        PersistedSettings(
            mode = enumValueOrDefault(prefs[Keys.MODE], CameraMode.PRODUCT),
            lens = enumValueOrDefault(prefs[Keys.LENS], LensSlot.MAIN_1X),
            aspectRatio = enumValueOrDefault(prefs[Keys.ASPECT_RATIO], AspectRatioOption.RATIO_4_3),
            timerOption = enumValueOrDefault(prefs[Keys.TIMER_OPTION], TimerOption.OFF),
            flashMode = enumValueOrDefault(prefs[Keys.FLASH_MODE], FlashMode.OFF),
            bokehStrength = enumValueOrDefault(prefs[Keys.BOKEH_STRENGTH], BokehStrength.MEDIUM),
            colorProfile = enumValueOrDefault(prefs[Keys.COLOR_PROFILE], ColorProfile.CLEAN_NATURAL),
            filterPreset = enumValueOrDefault(prefs[Keys.FILTER_PRESET], ColorFilterPreset.ORIGINAL),
            googleHdrPlusEnabled = prefs[Keys.GOOGLE_HDR_PLUS] ?: false,
            exposureOffset = prefs[Keys.EXPOSURE_OFFSET] ?: 0.0f,
            shadowLift = prefs[Keys.SHADOW_LIFT] ?: 0.22f,
            saturation = prefs[Keys.SATURATION] ?: 0.94f,
            redOrangeSaturation = prefs[Keys.RED_ORANGE_SATURATION] ?: 0.92f,
            warmth = prefs[Keys.WARMTH] ?: 0.0f,
            lutIntensity = prefs[Keys.LUT_INTENSITY] ?: 0.85f,
            lutUri = prefs[Keys.LUT_URI],
            lutName = prefs[Keys.LUT_NAME],
            wideApertureLock = prefs[Keys.WIDE_APERTURE_LOCK] ?: true,
            selectedPhysicalAperture = prefs[Keys.SELECTED_APERTURE] ?: 0f,
            autoBoostBrightness = prefs[Keys.AUTO_BOOST_BRIGHTNESS] ?: true,
            showGrid = prefs[Keys.SHOW_GRID] ?: true,
            showLeveler = prefs[Keys.SHOW_LEVELER] ?: true,
            saveRawDng = prefs[Keys.SAVE_RAW_DNG] ?: false,
            saveOriginalWithBokeh = prefs[Keys.SAVE_ORIGINAL_BOKEH] ?: true,
            videoQuality = enumValueOrDefault(prefs[Keys.VIDEO_QUALITY], VideoQuality.UHD_30),
            videoStabilizationEnabled = prefs[Keys.VIDEO_STAB] ?: true,
            videoCodec = enumValueOrDefault(prefs[Keys.VIDEO_CODEC], VideoCodecOption.H264),
            videoBitrateQuality = enumValueOrDefault(prefs[Keys.VIDEO_BITRATE], VideoBitrateQuality.HIGH),
            videoAudioEnabled = prefs[Keys.VIDEO_AUDIO] ?: true,
            kelvinManualEnabled = prefs[Keys.KELVIN_MANUAL] ?: false,
            kelvinValue = prefs[Keys.KELVIN_VALUE] ?: 5200
        )
    }

    suspend fun updateMode(mode: CameraMode) = edit { it[Keys.MODE] = mode.name }
    suspend fun updateLens(lens: LensSlot) = edit { it[Keys.LENS] = lens.name }
    suspend fun updateAspectRatio(ratio: AspectRatioOption) = edit { it[Keys.ASPECT_RATIO] = ratio.name }
    suspend fun updateTimerOption(timer: TimerOption) = edit { it[Keys.TIMER_OPTION] = timer.name }
    suspend fun updateFlashMode(flash: FlashMode) = edit { it[Keys.FLASH_MODE] = flash.name }
    suspend fun updateBokehStrength(strength: BokehStrength) = edit { it[Keys.BOKEH_STRENGTH] = strength.name }
    suspend fun updateWideApertureLock(enabled: Boolean) = edit { it[Keys.WIDE_APERTURE_LOCK] = enabled }
    suspend fun updateSelectedPhysicalAperture(aperture: Float) = edit { it[Keys.SELECTED_APERTURE] = aperture }
    suspend fun updateAutoBoostBrightness(enabled: Boolean) = edit { it[Keys.AUTO_BOOST_BRIGHTNESS] = enabled }
    suspend fun updateShowGrid(enabled: Boolean) = edit { it[Keys.SHOW_GRID] = enabled }
    suspend fun updateShowLeveler(enabled: Boolean) = edit { it[Keys.SHOW_LEVELER] = enabled }
    suspend fun updateSaveRawDng(enabled: Boolean) = edit { it[Keys.SAVE_RAW_DNG] = enabled }
    suspend fun updateSaveOriginalWithBokeh(enabled: Boolean) = edit { it[Keys.SAVE_ORIGINAL_BOKEH] = enabled }
    suspend fun updateVideoQuality(quality: VideoQuality) = edit { it[Keys.VIDEO_QUALITY] = quality.name }
    suspend fun updateVideoStabilization(enabled: Boolean) = edit { it[Keys.VIDEO_STAB] = enabled }
    suspend fun updateVideoCodec(codec: VideoCodecOption) = edit { it[Keys.VIDEO_CODEC] = codec.name }
    suspend fun updateVideoBitrate(bitrate: VideoBitrateQuality) = edit { it[Keys.VIDEO_BITRATE] = bitrate.name }
    suspend fun updateVideoAudio(enabled: Boolean) = edit { it[Keys.VIDEO_AUDIO] = enabled }
    suspend fun updateGoogleHdrPlus(enabled: Boolean) = edit { it[Keys.GOOGLE_HDR_PLUS] = enabled }
    suspend fun updateKelvin(manual: Boolean, kelvin: Int) = edit {
        it[Keys.KELVIN_MANUAL] = manual
        it[Keys.KELVIN_VALUE] = kelvin
    }

    suspend fun updateColorParams(params: ColorGradingParams) = edit {
        it[Keys.COLOR_PROFILE] = params.profile.name
        it[Keys.FILTER_PRESET] = params.filterPreset.name
        it[Keys.EXPOSURE_OFFSET] = params.exposureOffset
        it[Keys.SHADOW_LIFT] = params.shadowLift
        it[Keys.SATURATION] = params.saturation
        it[Keys.RED_ORANGE_SATURATION] = params.redOrangeSaturation
        it[Keys.WARMTH] = params.warmth
        it[Keys.LUT_INTENSITY] = params.lutIntensity
        if (params.lutName != null) it[Keys.LUT_NAME] = params.lutName
    }

    suspend fun updateLutSelection(uri: String?, name: String?) = edit {
        if (uri != null) it[Keys.LUT_URI] = uri else it.remove(Keys.LUT_URI)
        if (name != null) it[Keys.LUT_NAME] = name else it.remove(Keys.LUT_NAME)
    }

    private suspend inline fun edit(crossinline block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
