package com.presetcam.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A complete, serialisable description of how to configure the camera for one kind of shot.
 *
 * The domain layer is pure Kotlin (kotlinx.serialization is a multiplatform library, not an
 * Android one). Every field maps to a real Camera2/CameraX control; nothing here is cosmetic.
 */
@Serializable
data class CameraPreset(
    val id: String,
    val name: String,
    val category: PresetCategory = PresetCategory.CUSTOM,
    val mode: CaptureMode = CaptureMode.PHOTO,
    val zoomRatio: Float = 1.0f,
    val photoFormat: PhotoFormat = PhotoFormat.JPEG,
    val extension: ExtensionKind = ExtensionKind.NONE,
    val exposure: ExposureSettings = ExposureSettings(),
    val whiteBalance: WhiteBalance = WhiteBalance.Auto,
    val focus: FocusSetting = FocusSetting.Auto,
    val video: VideoSettings = VideoSettings(),
    val subject: SubjectHint = SubjectHint.GENERAL,
    val onTripod: Boolean = false,
    val builtIn: Boolean = false,
)

@Serializable
enum class PresetCategory { NATURAL, IPHONE_STYLE, CINEMATIC, PORTRAIT, HDR, FILM, NIGHT, CUSTOM }

@Serializable
enum class CaptureMode { PHOTO, VIDEO }

@Serializable
enum class PhotoFormat(val includesRaw: Boolean, val includesProcessed: Boolean) {
    JPEG(includesRaw = false, includesProcessed = true),
    RAW(includesRaw = true, includesProcessed = false),
    RAW_JPEG(includesRaw = true, includesProcessed = true),
}

/** Vendor (OEM) processing exposed to third-party apps through CameraX Extensions. Photo-only. */
@Serializable
enum class ExtensionKind { NONE, AUTO, HDR, NIGHT, BOKEH, FACE_RETOUCH }

/** What the shot is of; drives the shutter-speed safety rules in [ExposurePlanner]. */
@Serializable
enum class SubjectHint { GENERAL, PEOPLE, MOTION, STATIC }

/**
 * Manual exposure. `null` means "let auto-exposure decide". When only one of ISO/shutter is
 * set, [ExposurePlanner] derives the other, because Camera2 manual sensor control requires
 * auto-exposure to be off entirely.
 */
@Serializable
data class ExposureSettings(
    val iso: Int? = null,
    val shutterNanos: Long? = null,
    /** Exposure compensation in thirds of a stop (3 = +1 EV). Converted to the camera's own step at apply time. */
    val evThirds: Int = 0,
) {
    val isManual: Boolean get() = iso != null || shutterNanos != null
}

@Serializable
sealed interface WhiteBalance {
    @Serializable
    @SerialName("auto")
    data object Auto : WhiteBalance

    /** One of the Camera2 AWB illuminant presets. */
    @Serializable
    @SerialName("preset")
    data class Preset(val illuminant: WbIlluminant) : WhiteBalance

    /** Converge with AWB, then lock (CONTROL_AWB_LOCK) so colour cannot drift mid-clip. */
    @Serializable
    @SerialName("locked")
    data object Locked : WhiteBalance
}

@Serializable
enum class WbIlluminant { INCANDESCENT, FLUORESCENT, WARM_FLUORESCENT, DAYLIGHT, CLOUDY_DAYLIGHT, TWILIGHT, SHADE }

@Serializable
sealed interface FocusSetting {
    @Serializable
    @SerialName("auto")
    data object Auto : FocusSetting

    @Serializable
    @SerialName("infinity")
    data object Infinity : FocusSetting

    /** Lens focus distance in dioptres (1 / metres), as Camera2 LENS_FOCUS_DISTANCE expects. */
    @Serializable
    @SerialName("manual")
    data class Manual(val diopters: Float) : FocusSetting
}

@Serializable
data class VideoSettings(
    val quality: VideoQuality = VideoQuality.UHD,
    val fps: Int = 30,
    val audio: Boolean = true,
)

@Serializable
enum class VideoQuality { SD, HD, FHD, UHD }

/**
 * The parts of a preset that require a full CameraX rebind when they change. Everything else
 * (zoom, ISO, shutter, WB, focus, EV) is applied live to the running session.
 */
data class SessionKey(
    val mode: CaptureMode,
    val extension: ExtensionKind,
    val photoFormat: PhotoFormat,
    val videoQuality: VideoQuality,
    val fps: Int,
)

fun CameraPreset.sessionKey(): SessionKey = when (mode) {
    CaptureMode.PHOTO -> SessionKey(mode, extension, photoFormat, VideoQuality.UHD, 0)
    // Extensions are photo-only, so video sessions never carry one.
    CaptureMode.VIDEO -> SessionKey(mode, ExtensionKind.NONE, PhotoFormat.JPEG, video.quality, video.fps)
}
