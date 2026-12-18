package com.presetcam.domain

/** Capabilities resembling the S25 Ultra rear logical camera, for planner tests. */
fun s25UltraRear(
    extensions: Set<ExtensionKind> = setOf(ExtensionKind.NIGHT, ExtensionKind.BOKEH, ExtensionKind.HDR, ExtensionKind.AUTO),
    supportsRaw: Boolean = true,
    supportsRawPlusJpeg: Boolean = true,
    manualSensor: Boolean = true,
    videoFps: Map<VideoQuality, Set<Int>> = mapOf(
        VideoQuality.UHD to setOf(30, 60),
        VideoQuality.FHD to setOf(30, 60),
        VideoQuality.HD to setOf(30),
    ),
): CameraCapabilities = CameraCapabilities(
    isoRange = if (manualSensor) 50..3200 else null,
    exposureTimeRangeNs = if (manualSensor) 10_000L..30_000_000_000L else null,
    minFocusDistanceDiopters = 10f,
    supportsRaw = supportsRaw,
    supportsRawPlusJpeg = supportsRawPlusJpeg,
    minZoom = 0.6f,
    maxZoom = 100f,
    equivalentFocalMmAt1x = 24f,
    nativeZoomStops = CameraCapabilities.GALAXY_S25_ULTRA_REAR_STOPS,
    mainSensorZoomStart = 1f,
    mainSensorZoomEnd = 3f,
    extensions = extensions,
    videoFps = videoFps,
)
