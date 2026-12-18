package com.presetcam.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.ExperimentalSessionConfig
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.featuregroup.GroupableFeature
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.concurrent.futures.await
import com.presetcam.domain.probe.Camera2ExtensionProfile
import com.presetcam.domain.probe.CameraProfile
import com.presetcam.domain.probe.CameraXProfile
import com.presetcam.domain.probe.DeviceProfile
import com.presetcam.domain.probe.FeatureGroupResult
import com.presetcam.domain.probe.HighSpeedConfig
import com.presetcam.domain.probe.PxSize
import com.presetcam.domain.probe.SizeFps
import kotlin.math.sqrt

/**
 * Reads every camera capability that matters for PresetCam. This uses raw Camera2
 * (CameraManager) because CameraX does not expose physical sensors, maximum-resolution sensor
 * mode, high-speed configurations, dynamic-range profiles or Camera2 extension
 * characteristics. CameraX is queried separately for what *it* can do (extensions,
 * qualities, feature groups), since that is the path our capture code uses.
 */
@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
class DeviceProbe(private val context: Context) {

    private val manager: CameraManager = context.getSystemService(CameraManager::class.java)
    private val errors = mutableListOf<String>()

    suspend fun run(): DeviceProfile {
        errors.clear()
        val cameras = mutableListOf<CameraProfile>()
        val ids = manager.cameraIdList.toList()
        ids.forEach { id ->
            val chars = manager.getCameraCharacteristics(id)
            cameras += safely("camera $id") { profile(id, chars, null) } ?: return@forEach
            physicalIds(chars).filter { it !in ids }.forEach { physicalId ->
                safely("physical $physicalId") {
                    profile(physicalId, manager.getCameraCharacteristics(physicalId), id)
                }?.let { cameras += it }
            }
        }
        val concurrent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            safely("concurrent ids") { manager.concurrentCameraIds.map { set -> set.sorted() } }.orEmpty()
        } else {
            emptyList()
        }
        val cameraX = safely("CameraX") { probeCameraX() }.orEmpty()

        return DeviceProfile(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            device = Build.DEVICE,
            socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else null,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            sdkIntFull = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) Build.VERSION.SDK_INT_FULL else null,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            probedAtEpochMs = System.currentTimeMillis(),
            cameras = cameras,
            concurrentCameraIdSets = concurrent,
            cameraX = cameraX,
            errors = errors.toList(),
        )
    }

    private fun physicalIds(chars: CameraCharacteristics): List<String> = chars.physicalCameraIds.sorted()

    private fun profile(id: String, chars: CameraCharacteristics, parent: String?): CameraProfile {
        val map: StreamConfigurationMap? = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val maxResMap: StreamConfigurationMap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
        } else {
            null
        }
        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.map(::capabilityName).orEmpty()
        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
        val physical = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val equivalent = if (physical != null && focal.isNotEmpty()) {
            focal.first() * FULL_FRAME_DIAGONAL_MM / sqrt(physical.width * physical.width + physical.height * physical.height)
        } else {
            null
        }
        val iso = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exposure = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val zoom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null

        return CameraProfile(
            id = id,
            logicalParentId = parent,
            facing = facingName(chars.get(CameraCharacteristics.LENS_FACING)),
            hardwareLevel = hardwareLevelName(chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)),
            capabilities = capabilities,
            physicalIds = physicalIds(chars),
            focalLengthsMm = focal,
            apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList().orEmpty(),
            sensorWidthMm = physical?.width,
            sensorHeightMm = physical?.height,
            equivalentFocalMm = equivalent,
            pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)?.toPx(),
            maxResolutionPixelArray = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION)?.toPx()
            } else {
                null
            },
            maxJpegSize = map?.getOutputSizes(ImageFormat.JPEG)?.largest(),
            maxResolutionJpegSize = maxResMap?.getOutputSizes(ImageFormat.JPEG)?.largest(),
            rawSizes = map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.map { it.toPx() }.orEmpty(),
            maxResolutionRawSizes = maxResMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.map { it.toPx() }.orEmpty(),
            isoMin = iso?.lower,
            isoMax = iso?.upper,
            exposureMinNs = exposure?.lower,
            exposureMaxNs = exposure?.upper,
            minFocusDistanceDiopters = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE),
            zoomRatioMin = zoom?.lower,
            zoomRatioMax = zoom?.upper,
            opticalStabilization = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                ?.map { if (it == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) "ON" else "OFF" }.orEmpty(),
            videoStabilization = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                ?.map(::videoStabilizationName).orEmpty(),
            tonemapModes = chars.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)?.map(::tonemapName).orEmpty(),
            colorCorrectionModes = colorCorrectionModes(chars),
            colorTemperatureMin = cctRange(chars)?.first,
            colorTemperatureMax = cctRange(chars)?.second,
            aeFpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.map { "${it.lower}-${it.upper}" }.orEmpty(),
            outputFormats = map?.outputFormats?.map(::formatName).orEmpty().distinct(),
            videoMaxFps = map?.let(::videoFps).orEmpty(),
            highSpeedVideo = map?.highSpeedVideoSizes?.map { size ->
                HighSpeedConfig(size.toPx(), map.getHighSpeedVideoFpsRangesFor(size).map { "${it.lower}-${it.upper}" })
            }.orEmpty(),
            dynamicRangeProfiles = dynamicRangeProfiles(chars),
            recommendedTenBitProfile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                chars.get(CameraCharacteristics.REQUEST_RECOMMENDED_TEN_BIT_DYNAMIC_RANGE_PROFILE)?.let(::dynamicRangeName)
            } else {
                null
            },
            colorSpaces = colorSpaces(chars),
            streamUseCases = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                chars.get(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES)?.map(::streamUseCaseName).orEmpty()
            } else {
                emptyList()
            },
            flashAvailable = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            camera2Extensions = if (parent == null) camera2Extensions(id) else emptyList(),
        )
    }

    private fun videoFps(map: StreamConfigurationMap): List<SizeFps> =
        map.getOutputSizes(MediaRecorder::class.java).orEmpty()
            .filter { it.width >= MIN_VIDEO_WIDTH }
            .map { size ->
                val minFrame = map.getOutputMinFrameDuration(MediaRecorder::class.java, size)
                SizeFps(size.toPx(), if (minFrame > 0) (NANOS_PER_SECOND / minFrame).toInt() else 0)
            }
            .sortedByDescending { it.size.megapixels }

    private fun colorCorrectionModes(chars: CameraCharacteristics): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return emptyList()
        return chars.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES)?.map {
            when (it) {
                CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX -> "TRANSFORM_MATRIX"
                CameraMetadata.COLOR_CORRECTION_MODE_FAST -> "FAST"
                CameraMetadata.COLOR_CORRECTION_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
                CameraMetadata.COLOR_CORRECTION_MODE_CCT -> "CCT"
                else -> "MODE_$it"
            }
        }.orEmpty()
    }

    private fun cctRange(chars: CameraCharacteristics): Pair<Int, Int>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return null
        val range = chars.get(CameraCharacteristics.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE) ?: return null
        return range.lower to range.upper
    }

    private fun dynamicRangeProfiles(chars: CameraCharacteristics): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return emptyList()
        val profiles: DynamicRangeProfiles = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
            ?: return emptyList()
        return profiles.supportedProfiles.map(::dynamicRangeName).sorted()
    }

    private fun colorSpaces(chars: CameraCharacteristics): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return emptyList()
        val profiles = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_COLOR_SPACE_PROFILES) ?: return emptyList()
        return profiles.getSupportedColorSpaces(ImageFormat.UNKNOWN).map { it.name }.sorted()
    }

    private fun camera2Extensions(id: String): List<Camera2ExtensionProfile> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return emptyList()
        val extChars: CameraExtensionCharacteristics = safely("camera2 extensions $id") {
            manager.getCameraExtensionCharacteristics(id)
        } ?: return emptyList()
        return extChars.supportedExtensions.map { ext ->
            Camera2ExtensionProfile(
                name = camera2ExtensionName(ext),
                maxJpegSize = safely("ext sizes") { extChars.getExtensionSupportedSizes(ext, ImageFormat.JPEG).largest() },
                postviewAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    safely("postview") { extChars.isPostviewAvailable(ext) }
                } else {
                    null
                },
                captureProgressAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    safely("progress") { extChars.isCaptureProcessProgressAvailable(ext) }
                } else {
                    null
                },
                requestKeys = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    safely("request keys") { extChars.getAvailableCaptureRequestKeys(ext).map { it.name } }.orEmpty()
                } else {
                    emptyList()
                },
            )
        }
    }

    private suspend fun probeCameraX(): List<CameraXProfile> {
        val provider = ProcessCameraProvider.getInstance(context).await()
        val extensions = safely("ExtensionsManager") { ExtensionsManager.getInstanceAsync(context, provider).await() }
        return provider.availableCameraInfos.map { info ->
            val id = Camera2CameraInfo.from(info).cameraId
            val selector = CameraSelector.Builder()
                .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == id } }
                .build()
            val videoCaps = Recorder.getVideoCapabilities(info)
            CameraXProfile(
                cameraId = id,
                facing = when (info.lensFacing) {
                    CameraSelector.LENS_FACING_BACK -> "BACK"
                    CameraSelector.LENS_FACING_FRONT -> "FRONT"
                    else -> "EXTERNAL"
                },
                extensions = extensions?.let { manager ->
                    EXTENSION_MODES.filter { (_, mode) ->
                        safely("extension check") { manager.isExtensionAvailable(selector, mode) } == true
                    }.map { it.first }
                }.orEmpty(),
                supportedQualities = videoCaps.getSupportedQualities(DynamicRange.SDR).map(::qualityName),
                hlg10Qualities = safely("HLG qualities") {
                    videoCaps.getSupportedQualities(DynamicRange.HLG_10_BIT).map(::qualityName)
                }.orEmpty(),
                supportedDynamicRanges = safely("dynamic ranges") {
                    info.querySupportedDynamicRanges(setOf(DynamicRange.UNSPECIFIED)).map { it.toString() }
                }.orEmpty(),
                featureGroups = featureGroups(info),
            )
        }
    }

    /** CameraX 1.5 feature-group queries (the Android 15+ feature-combination query underneath). */
    @OptIn(ExperimentalSessionConfig::class)
    private fun featureGroups(info: CameraInfo): List<FeatureGroupResult> {
        val groups: List<Pair<List<String>, List<GroupableFeature>>> = listOf(
            listOf("HDR_HLG10") to listOf(GroupableFeature.HDR_HLG10),
            listOf("FPS_60") to listOf(GroupableFeature.FPS_60),
            listOf("PREVIEW_STABILIZATION") to listOf(GroupableFeature.PREVIEW_STABILIZATION),
            listOf("HDR_HLG10", "FPS_60") to listOf(GroupableFeature.HDR_HLG10, GroupableFeature.FPS_60),
            listOf("HDR_HLG10", "FPS_60", "PREVIEW_STABILIZATION") to
                listOf(GroupableFeature.HDR_HLG10, GroupableFeature.FPS_60, GroupableFeature.PREVIEW_STABILIZATION),
        )
        val video = groups.map { (names, features) ->
            query(info, names, features) {
                SessionConfig.Builder(Preview.Builder().build(), VideoCapture.withOutput(Recorder.Builder().build()))
            }
        }
        val ultraHdr = query(info, listOf("IMAGE_ULTRA_HDR"), listOf(GroupableFeature.IMAGE_ULTRA_HDR)) {
            SessionConfig.Builder(Preview.Builder().build(), ImageCapture.Builder().build())
        }
        return video + ultraHdr
    }

    @OptIn(ExperimentalSessionConfig::class)
    private fun query(
        info: CameraInfo,
        names: List<String>,
        features: List<GroupableFeature>,
        builder: () -> SessionConfig.Builder,
    ): FeatureGroupResult = try {
        val config = builder().setRequiredFeatureGroup(*features.toTypedArray()).build()
        FeatureGroupResult(names, info.isFeatureGroupSupported(config))
    } catch (e: Exception) {
        FeatureGroupResult(names, null, e.javaClass.simpleName + ": " + e.message.orEmpty())
    }

    private inline fun <T> safely(what: String, block: () -> T): T? = try {
        block()
    } catch (e: Exception) {
        Log.w(TAG, "Probe step failed: $what", e)
        errors += "$what: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
        null
    }

    private fun Size.toPx(): PxSize = PxSize(width, height)

    private fun Array<Size>.largest(): PxSize? = asList().largest()

    private fun List<Size>.largest(): PxSize? = maxByOrNull { it.width.toLong() * it.height }?.toPx()

    private companion object {
        const val TAG = "DeviceProbe"
        const val FULL_FRAME_DIAGONAL_MM = 43.27f
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val MIN_VIDEO_WIDTH = 1280

        val EXTENSION_MODES: List<Pair<String, Int>> = listOf(
            "NIGHT" to ExtensionMode.NIGHT,
            "HDR" to ExtensionMode.HDR,
            "BOKEH" to ExtensionMode.BOKEH,
            "AUTO" to ExtensionMode.AUTO,
            "FACE_RETOUCH" to ExtensionMode.FACE_RETOUCH,
        )

        fun qualityName(quality: Quality): String = when (quality) {
            Quality.UHD -> "UHD"
            Quality.FHD -> "FHD"
            Quality.HD -> "HD"
            Quality.SD -> "SD"
            else -> quality.toString()
        }

        fun facingName(facing: Int?): String = when (facing) {
            CameraMetadata.LENS_FACING_BACK -> "BACK"
            CameraMetadata.LENS_FACING_FRONT -> "FRONT"
            CameraMetadata.LENS_FACING_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }

        fun hardwareLevelName(level: Int?): String = when (level) {
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN($level)"
        }

        fun capabilityName(cap: Int): String = when (cap) {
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
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MOTION_TRACKING -> "MOTION_TRACKING"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME -> "MONOCHROME"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SECURE_IMAGE_DATA -> "SECURE_IMAGE_DATA"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA -> "SYSTEM_CAMERA"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_OFFLINE_PROCESSING -> "OFFLINE_PROCESSING"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR -> "ULTRA_HIGH_RESOLUTION_SENSOR"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_REMOSAIC_REPROCESSING -> "REMOSAIC_REPROCESSING"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT -> "DYNAMIC_RANGE_TEN_BIT"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_STREAM_USE_CASE -> "STREAM_USE_CASE"
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES -> "COLOR_SPACE_PROFILES"
            else -> "CAPABILITY_$cap"
        }

        fun videoStabilizationName(mode: Int): String = when (mode) {
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF -> "OFF"
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON -> "ON"
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION -> "PREVIEW_STABILIZATION"
            else -> "MODE_$mode"
        }

        fun tonemapName(mode: Int): String = when (mode) {
            CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE -> "CONTRAST_CURVE"
            CameraMetadata.TONEMAP_MODE_FAST -> "FAST"
            CameraMetadata.TONEMAP_MODE_HIGH_QUALITY -> "HIGH_QUALITY"
            CameraMetadata.TONEMAP_MODE_GAMMA_VALUE -> "GAMMA_VALUE"
            CameraMetadata.TONEMAP_MODE_PRESET_CURVE -> "PRESET_CURVE"
            else -> "MODE_$mode"
        }

        fun formatName(format: Int): String = when (format) {
            ImageFormat.JPEG -> "JPEG"
            ImageFormat.YUV_420_888 -> "YUV_420_888"
            ImageFormat.RAW_SENSOR -> "RAW_SENSOR"
            ImageFormat.RAW10 -> "RAW10"
            ImageFormat.RAW12 -> "RAW12"
            ImageFormat.RAW_PRIVATE -> "RAW_PRIVATE"
            ImageFormat.PRIVATE -> "PRIVATE"
            ImageFormat.HEIC -> "HEIC"
            ImageFormat.HEIC_ULTRAHDR -> "HEIC_ULTRAHDR"
            ImageFormat.JPEG_R -> "JPEG_R"
            ImageFormat.YCBCR_P010 -> "YCBCR_P010"
            ImageFormat.DEPTH16 -> "DEPTH16"
            ImageFormat.DEPTH_JPEG -> "DEPTH_JPEG"
            ImageFormat.Y8 -> "Y8"
            else -> "0x" + Integer.toHexString(format)
        }

        fun dynamicRangeName(profile: Long): String = when (profile) {
            DynamicRangeProfiles.STANDARD -> "STANDARD"
            DynamicRangeProfiles.HLG10 -> "HLG10"
            DynamicRangeProfiles.HDR10 -> "HDR10"
            DynamicRangeProfiles.HDR10_PLUS -> "HDR10_PLUS"
            DynamicRangeProfiles.DOLBY_VISION_10B_HDR_REF -> "DOLBY_VISION_10B_REF"
            DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM -> "DOLBY_VISION_10B_OEM"
            DynamicRangeProfiles.DOLBY_VISION_8B_HDR_REF -> "DOLBY_VISION_8B_REF"
            DynamicRangeProfiles.DOLBY_VISION_8B_HDR_OEM -> "DOLBY_VISION_8B_OEM"
            else -> "PROFILE_$profile"
        }

        fun streamUseCaseName(useCase: Long): String = when (useCase) {
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong() -> "DEFAULT"
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong() -> "PREVIEW"
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong() -> "STILL_CAPTURE"
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong() -> "VIDEO_RECORD"
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW_VIDEO_STILL.toLong() -> "PREVIEW_VIDEO_STILL"
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong() -> "VIDEO_CALL"
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_CROPPED_RAW.toLong() -> "CROPPED_RAW"
            else -> "USE_CASE_$useCase"
        }

        fun camera2ExtensionName(ext: Int): String = when (ext) {
            CameraExtensionCharacteristics.EXTENSION_AUTOMATIC -> "AUTOMATIC"
            CameraExtensionCharacteristics.EXTENSION_BOKEH -> "BOKEH"
            CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH -> "FACE_RETOUCH"
            CameraExtensionCharacteristics.EXTENSION_HDR -> "HDR"
            CameraExtensionCharacteristics.EXTENSION_NIGHT -> "NIGHT"
            else -> "EXTENSION_$ext"
        }
    }
}
