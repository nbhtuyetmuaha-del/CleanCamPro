package com.cleancam.pro.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Range
import android.util.Size
import com.cleancam.pro.model.HardwareProbeReport
import com.cleancam.pro.model.LensMapping
import com.cleancam.pro.model.LensSlot
import com.cleancam.pro.model.ProbedCameraInfo
import com.cleancam.pro.model.VideoQuality
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object CameraHardwareProbe {

    fun probe(context: Context): HardwareProbeReport {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val probedList = mutableListOf<ProbedCameraInfo>()
        val charMap = mutableMapOf<String, CameraCharacteristics>()

        val idList = runCatching { manager.cameraIdList.toList() }.getOrDefault(emptyList())
        val allIdsToInspect = LinkedHashSet<String>(idList)

        for (id in idList) {
            runCatching {
                val chars = manager.getCameraCharacteristics(id)
                charMap[id] = chars
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    chars.physicalCameraIds.forEach { physId ->
                        allIdsToInspect.add(physId)
                    }
                }
            }
        }

        for (id in allIdsToInspect) {
            probedList.add(probeSingleCamera(manager, id, charMap))
        }

        val resolved = resolveLensMappings(idList, charMap)
        val isoTime = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date())

        return HardwareProbeReport(
            deviceManufacturer = Build.MANUFACTURER,
            deviceModel = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            timestampIso = isoTime,
            cameras = probedList,
            resolvedLensMappings = resolved
        )
    }

    private fun probeSingleCamera(
        manager: CameraManager,
        id: String,
        charMap: MutableMap<String, CameraCharacteristics>
    ): ProbedCameraInfo {
        return try {
            val c = charMap[id] ?: manager.getCameraCharacteristics(id).also { charMap[id] = it }

            val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> "BACK"
                CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
                else -> "UNKNOWN"
            }

            val hwLevel = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                else -> "UNKNOWN"
            }

            val physIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                c.physicalCameraIds.toList().sorted()
            } else emptyList()

            val focalLengths = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList() ?: emptyList()
            val apertures = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList() ?: emptyList()
            val sensorSize = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val pixelArray = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val orientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

            val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.let { "${it.lower}..${it.upper}" } ?: "N/A"
            } else "N/A"

            val aeRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.let { "${it.lower}..${it.upper}" } ?: "0..0"
            val aeStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f

            val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.map { capName(it) } ?: emptyList()
            val nrModes = c.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.map { nrName(it) } ?: emptyList()
            val edgeModes = c.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)?.map { edgeName(it) } ?: emptyList()
            val oisModes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.map {
                if (it == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) "ON" else "OFF"
            } ?: emptyList()
            val videoStab = c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.map {
                when (it) {
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF -> "OFF"
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON -> "ON"
                    2 -> "PREVIEW_STABILIZATION"
                    else -> "MODE_$it"
                }
            } ?: emptyList()
            val awbModes = c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.map { awbName(it) } ?: emptyList()

            val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.take(10)?.map { "${it.width}x${it.height}" } ?: emptyList()
            val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.take(10)?.map { "${it.width}x${it.height}" } ?: emptyList()
            val rawSizes = map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.take(6)?.map { "${it.width}x${it.height}" } ?: emptyList()

            val requestKeys = c.availableCaptureRequestKeys.map { it.name }.sorted()
            val sessionKeys = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                c.availableSessionKeys.map { it.name }.sorted()
            } else emptyList()

            ProbedCameraInfo(
                cameraId = id,
                facing = facing,
                hardwareLevel = hwLevel,
                physicalCameraIds = physIds,
                focalLengthsMm = focalLengths,
                apertures = apertures,
                sensorSizeMm = sensorSize?.let { "${it.width}x${it.height}mm" } ?: "N/A",
                pixelArraySize = pixelArray?.let { "${it.width}x${it.height}" } ?: "N/A",
                sensorOrientation = orientation,
                zoomRange = zoomRange,
                aeCompensationRange = aeRange,
                aeCompensationStep = aeStep,
                capabilities = caps,
                noiseReductionModes = nrModes,
                edgeModes = edgeModes,
                oisModes = oisModes,
                videoStabilizationModes = videoStab,
                awbModes = awbModes,
                jpegSizes = jpegSizes,
                yuvSizes = yuvSizes,
                rawSizes = rawSizes,
                availableCaptureRequestKeys = requestKeys,
                availableSessionKeys = sessionKeys
            )
        } catch (t: Throwable) {
            ProbedCameraInfo(
                cameraId = id,
                facing = "RESTRICTED",
                hardwareLevel = "N/A",
                physicalCameraIds = emptyList(),
                focalLengthsMm = emptyList(),
                apertures = emptyList(),
                sensorSizeMm = "N/A",
                pixelArraySize = "N/A",
                sensorOrientation = 90,
                zoomRange = "N/A",
                aeCompensationRange = "0..0",
                aeCompensationStep = 0.333f,
                capabilities = emptyList(),
                noiseReductionModes = emptyList(),
                edgeModes = emptyList(),
                oisModes = emptyList(),
                videoStabilizationModes = emptyList(),
                awbModes = emptyList(),
                jpegSizes = emptyList(),
                yuvSizes = emptyList(),
                rawSizes = emptyList(),
                availableCaptureRequestKeys = emptyList(),
                availableSessionKeys = emptyList(),
                probeError = t.message ?: t.javaClass.simpleName
            )
        }
    }

    private fun resolveLensMappings(
        openableIds: List<String>,
        charMap: Map<String, CameraCharacteristics>
    ): Map<LensSlot, LensMapping> {
        val result = LinkedHashMap<LensSlot, LensMapping>()

        val backCandidates = openableIds.mapNotNull { id ->
            val c = charMap[id] ?: return@mapNotNull null
            val facing = c.get(CameraCharacteristics.LENS_FACING)
            val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
            val backwardCompat = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
            if (facing == CameraCharacteristics.LENS_FACING_BACK && backwardCompat) id to c else null
        }

        val frontCandidates = openableIds.mapNotNull { id ->
            val c = charMap[id] ?: return@mapNotNull null
            val facing = c.get(CameraCharacteristics.LENS_FACING)
            val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
            val backwardCompat = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
            if (facing == CameraCharacteristics.LENS_FACING_FRONT && backwardCompat) id to c else null
        }

        // 1x Main: prefer logical multi-camera or focal length around 5.0..9.0mm with widest aperture
        val mainPair = backCandidates.maxByOrNull { (_, c) ->
            val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
            val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
            val isLogical = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
            } else false
            var score = 0
            if (fl in 4.5f..9.5f) score += 100
            if (isLogical) score += 40
            if (caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)) score += 20
            score
        }

        if (mainPair != null) {
            result[LensSlot.MAIN_1X] = buildLensMapping(LensSlot.MAIN_1X, mainPair.first, mainPair.second, 1.0f, false)
        }

        // 0.5x Ultrawide: look for standalone back camera with focalLength < 3.5mm
        val uwPair = backCandidates.firstOrNull { (id, c) ->
            val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 99f
            id != mainPair?.first && fl < 3.5f
        }
        if (uwPair != null) {
            result[LensSlot.ULTRAWIDE_0_5X] = buildLensMapping(LensSlot.ULTRAWIDE_0_5X, uwPair.first, uwPair.second, 1.0f, false)
        } else if (mainPair != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zoomRange: Range<Float>? = mainPair.second.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zoomRange != null && zoomRange.lower <= 0.7f) {
                val target = zoomRange.lower.coerceAtLeast(0.5f)
                result[LensSlot.ULTRAWIDE_0_5X] = buildLensMapping(
                    LensSlot.ULTRAWIDE_0_5X, mainPair.first, mainPair.second, target, true
                )
            }
        }

        // 2.5x Telephoto: standalone ~11..14mm lens if present, else smooth 2.5x on Main camera
        val tele25Pair = backCandidates.firstOrNull { (id, c) ->
            val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
            id != mainPair?.first && fl in 10.5f..14.0f
        }
        if (tele25Pair != null) {
            result[LensSlot.TELE_2_5X] = buildLensMapping(LensSlot.TELE_2_5X, tele25Pair.first, tele25Pair.second, 1.0f, false)
        } else if (mainPair != null) {
            val maxZ = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                mainPair.second.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper ?: 8.0f
            } else 8.0f
            if (maxZ >= 2.5f) {
                result[LensSlot.TELE_2_5X] = buildLensMapping(
                    LensSlot.TELE_2_5X, mainPair.first, mainPair.second, 2.5f, true
                )
            }
        }

        // 3x Telephoto: look for standalone back camera with focalLength >= 14.0mm (or >= 11mm if no 2.5x standalone)
        val telePair = backCandidates.firstOrNull { (id, c) ->
            val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
            id != mainPair?.first && id != tele25Pair?.first && fl >= 11.0f
        }
        if (telePair != null) {
            result[LensSlot.TELE_3X] = buildLensMapping(LensSlot.TELE_3X, telePair.first, telePair.second, 1.0f, false)
        } else if (mainPair != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zoomRange: Range<Float>? = mainPair.second.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zoomRange != null && zoomRange.upper >= 3.0f) {
                result[LensSlot.TELE_3X] = buildLensMapping(
                    LensSlot.TELE_3X, mainPair.first, mainPair.second, 3.0f, true
                )
            }
        }

        // Front camera: pick first openable front camera with widest aperture / standard focal length
        val frontPair = frontCandidates.firstOrNull()
        if (frontPair != null) {
            result[LensSlot.FRONT] = buildLensMapping(LensSlot.FRONT, frontPair.first, frontPair.second, 1.0f, false)
        }

        return result
    }

    private fun buildLensMapping(
        slot: LensSlot,
        cameraId: String,
        c: CameraCharacteristics,
        zoomRatio: Float,
        isZoomFallback: Boolean
    ): LensMapping {
        val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 5.0f
        val apertures = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList() ?: emptyList()
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        val oisModes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: intArrayOf()
        val eisModes = c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: intArrayOf()
        val aeRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(-12, 12)
        val aeStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f
        val reqKeys = c.availableCaptureRequestKeys
        val orientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList() ?: emptyList()

        // Choose fast, sharp 4:3 still size (<= 16 MP, e.g. 4096x3072 or 4000x3000) for ZSL & low latency
        val bestStill = selectBestStillSize(yuvSizes)
        val bestPreview = selectBestPreviewSize(yuvSizes)
        val bestVideoPreview = selectBestVideoPreviewSize(yuvSizes)

        val zoomRangeObj = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else null
        val minZoom = zoomRangeObj?.lower ?: 1.0f
        val maxZoom = zoomRangeObj?.upper ?: 8.0f

        val fpsRanges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
        val supports60Fps = fpsRanges.any { it.upper >= 60 } ||
            caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)
        val maxYuvWidth = yuvSizes.maxOfOrNull { it.width } ?: 1920
        val supports4K = maxYuvWidth >= 3840 || (c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)?.width ?: 0) >= 3840

        val supportedVideos = buildList {
            add(VideoQuality.FHD_30)
            if (supports60Fps) add(VideoQuality.FHD_60)
            if (supports4K) add(VideoQuality.UHD_30)
            if (supports4K && supports60Fps) add(VideoQuality.UHD_60)
        }

        val supportsZsl = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING) ||
            caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING)
        val supportsRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        val supportsEis = eisModes.any { it != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF }
        val supportsManualAperture = apertures.size > 1 &&
            reqKeys.any { it.name == android.hardware.camera2.CaptureRequest.LENS_APERTURE.name }

        return LensMapping(
            slot = slot,
            cameraId = cameraId,
            focalLengthMm = fl,
            apertures = apertures,
            zoomRatio = zoomRatio,
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
            isZoomFallback = isZoomFallback,
            supportsZsl = supportsZsl,
            supportsRaw = supportsRaw,
            supportsOis = supportsOis,
            supportsEis = supportsEis,
            supportsManualAperture = supportsManualAperture,
            aeRangeMin = aeRange.lower,
            aeRangeMax = aeRange.upper,
            aeStep = aeStep,
            maxStillSize = bestStill,
            previewSize = bestPreview,
            videoPreviewSize = bestVideoPreview,
            sensorOrientation = orientation,
            supportedVideoQualities = supportedVideos
        )
    }

    private fun selectBestStillSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(4000, 3000)
        // Prefer 4:3 sizes between 8MP and 16MP (fast ZSL + crisp detail without 50MP OOM/lag)
        val fourByThree = sizes.filter { size ->
            val ratio = size.width.toFloat() / size.height.toFloat()
            val pixels = size.width.toLong() * size.height.toLong()
            abs(ratio - (4f / 3f)) < 0.06f && pixels in 4_000_000L..16_500_000L
        }
        return fourByThree.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: sizes.filter { it.width.toLong() * it.height.toLong() <= 16_500_000L }
                .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: sizes.first()
    }

    private fun selectBestPreviewSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(1440, 1080)
        val candidates = sizes.filter { size ->
            val ratio = size.width.toFloat() / size.height.toFloat()
            abs(ratio - (4f / 3f)) < 0.06f && size.width in 960..1920 && size.height in 720..1440
        }
        return candidates.maxByOrNull { it.width * it.height }
            ?: sizes.firstOrNull { it.width in 960..1920 }
            ?: Size(1440, 1080)
    }

    private fun selectBestVideoPreviewSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(1920, 1080)
        val sixteenNine = sizes.filter { size ->
            val ratio = size.width.toFloat() / size.height.toFloat()
            abs(ratio - (16f / 9f)) < 0.06f && size.width in 1280..3840
        }
        return sixteenNine.firstOrNull { it.width == 1920 && it.height == 1080 }
            ?: sixteenNine.maxByOrNull { it.width * it.height }
            ?: Size(1920, 1080)
    }

    fun toJsonString(report: HardwareProbeReport): String {
        val root = JSONObject()
        root.put("manufacturer", report.deviceManufacturer)
        root.put("model", report.deviceModel)
        root.put("androidVersion", report.androidVersion)
        root.put("sdkInt", report.sdkInt)
        root.put("timestamp", report.timestampIso)

        val resolvedObj = JSONObject()
        report.resolvedLensMappings.forEach { (slot, m) ->
            resolvedObj.put(slot.name, JSONObject().apply {
                put("label", slot.label)
                put("cameraId", m.cameraId)
                put("focalLengthMm", m.focalLengthMm.toDouble())
                put("apertures", JSONArray(m.apertures.map { it.toDouble() }))
                put("zoomRatio", m.zoomRatio.toDouble())
                put("isZoomFallback", m.isZoomFallback)
                put("supportsZsl", m.supportsZsl)
                put("supportsRaw", m.supportsRaw)
                put("supportsOis", m.supportsOis)
                put("supportsEis", m.supportsEis)
                put("supportsManualAperture", m.supportsManualAperture)
                put("stillSize", "${m.maxStillSize.width}x${m.maxStillSize.height}")
                put("previewSize", "${m.previewSize.width}x${m.previewSize.height}")
                put("sensorOrientation", m.sensorOrientation)
            })
        }
        root.put("resolvedLensMappings", resolvedObj)

        val camArray = JSONArray()
        report.cameras.forEach { cam ->
            camArray.put(JSONObject().apply {
                put("cameraId", cam.cameraId)
                put("facing", cam.facing)
                put("hardwareLevel", cam.hardwareLevel)
                put("physicalCameraIds", JSONArray(cam.physicalCameraIds))
                put("focalLengthsMm", JSONArray(cam.focalLengthsMm.map { it.toDouble() }))
                put("apertures", JSONArray(cam.apertures.map { it.toDouble() }))
                put("sensorSizeMm", cam.sensorSizeMm)
                put("pixelArraySize", cam.pixelArraySize)
                put("sensorOrientation", cam.sensorOrientation)
                put("zoomRange", cam.zoomRange)
                put("aeCompensationRange", cam.aeCompensationRange)
                put("aeCompensationStep", cam.aeCompensationStep.toDouble())
                put("capabilities", JSONArray(cam.capabilities))
                put("noiseReductionModes", JSONArray(cam.noiseReductionModes))
                put("edgeModes", JSONArray(cam.edgeModes))
                put("oisModes", JSONArray(cam.oisModes))
                put("videoStabilizationModes", JSONArray(cam.videoStabilizationModes))
                put("awbModes", JSONArray(cam.awbModes))
                put("jpegSizes", JSONArray(cam.jpegSizes))
                put("yuvSizes", JSONArray(cam.yuvSizes))
                put("rawSizes", JSONArray(cam.rawSizes))
                put("availableCaptureRequestKeys", JSONArray(cam.availableCaptureRequestKeys))
                put("availableSessionKeys", JSONArray(cam.availableSessionKeys))
                if (cam.probeError != null) put("probeError", cam.probeError)
            })
        }
        root.put("cameras", camArray)
        return root.toString(2)
    }

    private fun capName(code: Int): String = when (code) {
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> "BACKWARD_COMPATIBLE"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> "MANUAL_SENSOR"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> "MANUAL_POST_PROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING -> "PRIVATE_REPROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS -> "READ_SENSOR_SETTINGS"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE -> "BURST_CAPTURE"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING -> "YUV_REPROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH_OUTPUT"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO -> "CONSTRAINED_HIGH_SPEED_VIDEO"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
        else -> "CAP_$code"
    }

    private fun nrName(code: Int): String = when (code) {
        CameraMetadata.NOISE_REDUCTION_MODE_OFF -> "OFF"
        CameraMetadata.NOISE_REDUCTION_MODE_FAST -> "FAST"
        CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL -> "MINIMAL"
        CameraMetadata.NOISE_REDUCTION_MODE_ZERO_SHUTTER_LAG -> "ZSL"
        else -> "NR_$code"
    }

    private fun edgeName(code: Int): String = when (code) {
        CameraMetadata.EDGE_MODE_OFF -> "OFF"
        CameraMetadata.EDGE_MODE_FAST -> "FAST"
        CameraMetadata.EDGE_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
        CameraMetadata.EDGE_MODE_ZERO_SHUTTER_LAG -> "ZSL"
        else -> "EDGE_$code"
    }

    private fun awbName(code: Int): String = when (code) {
        CameraMetadata.CONTROL_AWB_MODE_OFF -> "OFF"
        CameraMetadata.CONTROL_AWB_MODE_AUTO -> "AUTO"
        CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "INCANDESCENT"
        CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "FLUORESCENT"
        CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "DAYLIGHT"
        CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "CLOUDY"
        CameraMetadata.CONTROL_AWB_MODE_SHADE -> "SHADE"
        else -> "AWB_$code"
    }
}
