package com.presetcam.domain

/**
 * What the currently selected camera actually supports, read from CameraCharacteristics /
 * CameraX at runtime. The planner never assumes a capability that is not listed here.
 */
data class CameraCapabilities(
    /** `null` when the camera lacks REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR. */
    val isoRange: IntRange?,
    /** Sensor exposure-time range in nanoseconds; `null` without MANUAL_SENSOR. */
    val exposureTimeRangeNs: LongRange?,
    /** LENS_INFO_MINIMUM_FOCUS_DISTANCE in dioptres; 0 means fixed focus (no manual focus). */
    val minFocusDistanceDiopters: Float,
    val supportsRaw: Boolean,
    val supportsRawPlusJpeg: Boolean,
    val minZoom: Float,
    val maxZoom: Float,
    /** 35 mm-equivalent focal length at zoom ratio 1.0. */
    val equivalentFocalMmAt1x: Float,
    /** Zoom ratios served by a physical lens or a sensor-native crop (no upscaling). */
    val nativeZoomStops: List<Float>,
    /** Zoom ratios (inclusive start, exclusive end) served by the main wide sensor. */
    val mainSensorZoomStart: Float,
    val mainSensorZoomEnd: Float,
    val extensions: Set<ExtensionKind>,
    /** For each supported recording quality, the fixed frame rates (e.g. 30, 60) available. */
    val videoFps: Map<VideoQuality, Set<Int>>,
) {
    val supportsManualSensor: Boolean get() = isoRange != null && exposureTimeRangeNs != null
    val supportsManualFocus: Boolean get() = minFocusDistanceDiopters > 0f

    fun isMainSensor(zoom: Float): Boolean = zoom >= mainSensorZoomStart && zoom < mainSensorZoomEnd

    companion object {
        /**
         * Galaxy S25 Ultra rear stops: 0.6x ultra-wide, 1x main (200 MP), 2x in-sensor crop of
         * the main sensor, 3x telephoto, 5x periscope (50 MP), 10x in-sensor crop of the 5x.
         * The engine intersects this list with the zoom range the camera really reports; the
         * Camera Lab probe (Step 1) replaces it with measured physical-lens switch points.
         */
        val GALAXY_S25_ULTRA_REAR_STOPS: List<Float> = listOf(0.6f, 1f, 2f, 3f, 5f, 10f)
    }
}
