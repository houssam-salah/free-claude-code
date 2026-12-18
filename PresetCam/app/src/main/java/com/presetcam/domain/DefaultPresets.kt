package com.presetcam.domain

/** The agreed v1 built-in presets. Values are starting points to re-tune on the S25 Ultra. */
object DefaultPresets {
    private const val NANOS_PER_SECOND: Long = 1_000_000_000L

    val DAILY: CameraPreset = CameraPreset(
        id = "builtin.daily",
        name = "Daily",
        category = PresetCategory.NATURAL,
        builtIn = true,
    )

    val DAYLIGHT_RAW: CameraPreset = CameraPreset(
        id = "builtin.daylight_raw",
        name = "Daylight RAW",
        category = PresetCategory.NATURAL,
        photoFormat = PhotoFormat.RAW_JPEG,
        whiteBalance = WhiteBalance.Preset(WbIlluminant.DAYLIGHT),
        builtIn = true,
    )

    val PORTRAIT_3X: CameraPreset = CameraPreset(
        id = "builtin.portrait_3x",
        name = "Portrait 3x",
        category = PresetCategory.PORTRAIT,
        zoomRatio = 3f,
        extension = ExtensionKind.BOKEH,
        subject = SubjectHint.PEOPLE,
        builtIn = true,
    )

    val NIGHT: CameraPreset = CameraPreset(
        id = "builtin.night",
        name = "Night",
        category = PresetCategory.NIGHT,
        extension = ExtensionKind.NIGHT,
        builtIn = true,
    )

    val TRIPOD_NIGHT_RAW: CameraPreset = CameraPreset(
        id = "builtin.tripod_night_raw",
        name = "Tripod night RAW",
        category = PresetCategory.NIGHT,
        photoFormat = PhotoFormat.RAW_JPEG,
        exposure = ExposureSettings(iso = 100, shutterNanos = 2 * NANOS_PER_SECOND),
        focus = FocusSetting.Infinity,
        subject = SubjectHint.STATIC,
        onTripod = true,
        builtIn = true,
    )

    val ACTION: CameraPreset = CameraPreset(
        id = "builtin.action",
        name = "Action",
        category = PresetCategory.NATURAL,
        exposure = ExposureSettings(iso = 400, shutterNanos = NANOS_PER_SECOND / 1000),
        subject = SubjectHint.MOTION,
        builtIn = true,
    )

    val ZOOM_5X: CameraPreset = CameraPreset(
        id = "builtin.zoom_5x",
        name = "Zoom 5x",
        category = PresetCategory.NATURAL,
        zoomRatio = 5f,
        builtIn = true,
    )

    val VIDEO_4K60: CameraPreset = CameraPreset(
        id = "builtin.video_4k60",
        name = "Video 4K60",
        category = PresetCategory.CINEMATIC,
        mode = CaptureMode.VIDEO,
        whiteBalance = WhiteBalance.Locked,
        video = VideoSettings(quality = VideoQuality.UHD, fps = 60, audio = true),
        builtIn = true,
    )

    val ALL: List<CameraPreset> = listOf(
        DAILY, DAYLIGHT_RAW, PORTRAIT_3X, NIGHT, TRIPOD_NIGHT_RAW, ACTION, ZOOM_5X, VIDEO_4K60,
    )
}
