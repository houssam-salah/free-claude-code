package com.presetcam.domain.probe

import kotlinx.serialization.Serializable

/**
 * Everything the Camera Lab probe reads from the phone. Serialised as the JSON export and
 * turned into FEATURE_MATRIX.md by [FeatureMatrix]. Values are copied verbatim from Camera2 /
 * CameraX; names use the Camera2 constant suffixes (e.g. "MANUAL_SENSOR", "HLG10").
 */
@Serializable
data class DeviceProfile(
    val schemaVersion: Int = SCHEMA_VERSION,
    val manufacturer: String,
    val model: String,
    val device: String,
    val socModel: String?,
    val androidRelease: String,
    val sdkInt: Int,
    val sdkIntFull: Int?,
    val securityPatch: String,
    val probedAtEpochMs: Long,
    val cameras: List<CameraProfile>,
    /** Sets of camera ids that may stream at the same time (CameraManager.getConcurrentCameraIds). */
    val concurrentCameraIdSets: List<List<String>>,
    val cameraX: List<CameraXProfile>,
    val errors: List<String> = emptyList(),
) {
    companion object {
        const val SCHEMA_VERSION: Int = 1
    }
}

@Serializable
data class PxSize(val width: Int, val height: Int) {
    val megapixels: Double get() = width.toDouble() * height / 1_000_000.0
    override fun toString(): String = "${width}x$height"
}

@Serializable
data class CameraProfile(
    val id: String,
    /** Non-null when this entry is a physical sensor reached through a logical camera. */
    val logicalParentId: String? = null,
    val facing: String,
    val hardwareLevel: String,
    val capabilities: List<String>,
    val physicalIds: List<String> = emptyList(),
    val focalLengthsMm: List<Float> = emptyList(),
    val apertures: List<Float> = emptyList(),
    val sensorWidthMm: Float? = null,
    val sensorHeightMm: Float? = null,
    val equivalentFocalMm: Float? = null,
    val pixelArray: PxSize? = null,
    /** SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION (ultra-high-resolution sensor mode). */
    val maxResolutionPixelArray: PxSize? = null,
    val maxJpegSize: PxSize? = null,
    val maxResolutionJpegSize: PxSize? = null,
    val rawSizes: List<PxSize> = emptyList(),
    val maxResolutionRawSizes: List<PxSize> = emptyList(),
    val isoMin: Int? = null,
    val isoMax: Int? = null,
    val exposureMinNs: Long? = null,
    val exposureMaxNs: Long? = null,
    val minFocusDistanceDiopters: Float? = null,
    val zoomRatioMin: Float? = null,
    val zoomRatioMax: Float? = null,
    val opticalStabilization: List<String> = emptyList(),
    val videoStabilization: List<String> = emptyList(),
    val tonemapModes: List<String> = emptyList(),
    val colorCorrectionModes: List<String> = emptyList(),
    val colorTemperatureMin: Int? = null,
    val colorTemperatureMax: Int? = null,
    val aeFpsRanges: List<String> = emptyList(),
    val outputFormats: List<String> = emptyList(),
    /** Max fps per MediaRecorder-compatible size, from getOutputMinFrameDuration. */
    val videoMaxFps: List<SizeFps> = emptyList(),
    val highSpeedVideo: List<HighSpeedConfig> = emptyList(),
    val dynamicRangeProfiles: List<String> = emptyList(),
    val recommendedTenBitProfile: String? = null,
    val colorSpaces: List<String> = emptyList(),
    val streamUseCases: List<String> = emptyList(),
    val flashAvailable: Boolean = false,
    val camera2Extensions: List<Camera2ExtensionProfile> = emptyList(),
)

@Serializable
data class SizeFps(val size: PxSize, val maxFps: Int)

@Serializable
data class HighSpeedConfig(val size: PxSize, val fpsRanges: List<String>) {
    val maxFps: Int get() = fpsRanges.mapNotNull { it.substringAfter('-', "").toIntOrNull() }.maxOrNull() ?: 0
}

@Serializable
data class Camera2ExtensionProfile(
    val name: String,
    val maxJpegSize: PxSize? = null,
    val postviewAvailable: Boolean? = null,
    val captureProgressAvailable: Boolean? = null,
    val requestKeys: List<String> = emptyList(),
)

/** What CameraX itself sees for each camera it enumerates. */
@Serializable
data class CameraXProfile(
    val cameraId: String,
    val facing: String,
    val extensions: List<String>,
    val supportedQualities: List<String>,
    val hlg10Qualities: List<String>,
    val supportedDynamicRanges: List<String>,
    val featureGroups: List<FeatureGroupResult>,
)

@Serializable
data class FeatureGroupResult(val features: List<String>, val supported: Boolean?, val note: String? = null)
