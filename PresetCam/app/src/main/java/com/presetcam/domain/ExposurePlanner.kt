package com.presetcam.domain

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/** Auto-exposure values from the latest capture result; used to derive missing manual values. */
data class SceneMetering(val iso: Int, val shutterNanos: Long)

/** Fully resolved sensor values for a manual-exposure request (AE off). */
data class ManualExposure(val iso: Int, val shutterNanos: Long)

data class ExposurePlan(
    /** The preset after every conflict with the hardware or with session rules was resolved. */
    val preset: CameraPreset,
    /** Non-null when the session must run with AE off and these exact sensor values. */
    val manual: ManualExposure?,
    val equivalentFocalMm: Float,
    val warnings: List<PlanWarning>,
)

/** Every adjustment or caution the planner reports. The UI renders each one; none is silent. */
sealed interface PlanWarning {
    data class ExtensionUnavailable(val kind: ExtensionKind) : PlanWarning
    data object ExtensionIgnoredForVideo : PlanWarning
    data object RawDroppedForExtension : PlanWarning
    data object ManualIgnoredWithExtension : PlanWarning
    data object RawUnsupported : PlanWarning
    data object RawPlusJpegUnsupported : PlanWarning
    data object ManualSensorUnsupported : PlanWarning
    data object ManualFocusUnsupported : PlanWarning
    data class ZoomClamped(val requested: Float, val applied: Float) : PlanWarning
    data class NonNativeZoom(val zoom: Float, val nearestNative: Float) : PlanWarning
    data class ZoomMostlyDigital(val zoom: Float) : PlanWarning
    data class IsoAboveMainSensorLimit(val iso: Int, val limit: Int) : PlanWarning
    data class ShutterTooSlowHandheld(val shutterNanos: Long, val minimumNanos: Long) : PlanWarning
    data class ShutterTooSlowForPeople(val shutterNanos: Long, val minimumNanos: Long) : PlanWarning
    data class ManualValueClamped(val parameter: ManualParameter) : PlanWarning
    data class VideoQualityFallback(val requested: VideoQuality, val applied: VideoQuality) : PlanWarning
    data class FpsFallback(val requested: Int, val applied: Int) : PlanWarning
}

enum class ManualParameter { ISO, SHUTTER }

/**
 * Turns a [CameraPreset] into something the hardware can actually do, applying the agreed
 * S25 Ultra shooting rules:
 *  - keep ISO <= 400 on the main sensor when possible;
 *  - handheld shutter >= 1 / (2 x 35 mm-equivalent focal length);
 *  - 1/125 s or faster for people;
 *  - prefer native optical stops, warn past ~30x (mostly upscaling on stock);
 *  - extensions are photo-only and cannot be combined with RAW or manual sensor control;
 *  - 60 fps falls back to 30 fps when the quality cannot do 60.
 */
object ExposurePlanner {
    const val MAIN_SENSOR_ISO_LIMIT: Int = 400
    const val PEOPLE_MIN_SHUTTER_NANOS: Long = 8_000_000L // 1/125 s
    const val MOTION_MIN_SHUTTER_NANOS: Long = 2_000_000L // 1/500 s
    const val DIGITAL_ZOOM_WARNING: Float = 30f
    const val NATIVE_STOP_TOLERANCE: Float = 0.02f
    private const val NANOS_PER_SECOND: Double = 1_000_000_000.0
    private const val FALLBACK_ISO: Int = MAIN_SENSOR_ISO_LIMIT

    fun plan(preset: CameraPreset, caps: CameraCapabilities, metering: SceneMetering? = null): ExposurePlan {
        val warnings = mutableListOf<PlanWarning>()
        var resolved = resolveExtension(preset, caps, warnings)
        resolved = resolveFormat(resolved, caps, warnings)
        resolved = resolveZoom(resolved, caps, warnings)
        resolved = resolveFocus(resolved, caps, warnings)
        resolved = resolveVideo(resolved, caps, warnings)

        val focalMm = caps.equivalentFocalMmAt1x * resolved.zoomRatio
        val manual = resolveManual(resolved, caps, metering, focalMm, warnings)
        if (manual == null && resolved.exposure.isManual) {
            resolved = resolved.copy(exposure = resolved.exposure.copy(iso = null, shutterNanos = null))
        }
        if (manual != null) {
            checkShutterRules(manual.shutterNanos, resolved, focalMm, warnings)
            if (caps.isMainSensor(resolved.zoomRatio) && manual.iso > MAIN_SENSOR_ISO_LIMIT) {
                warnings += PlanWarning.IsoAboveMainSensorLimit(manual.iso, MAIN_SENSOR_ISO_LIMIT)
            }
        }
        return ExposurePlan(resolved, manual, focalMm, warnings)
    }

    /** Slowest handheld shutter for a 35 mm-equivalent focal length: 1 / (2 x f) seconds. */
    fun handheldMinShutterNanos(equivalentFocalMm: Float): Long {
        require(equivalentFocalMm > 0f) { "Focal length must be positive" }
        return (NANOS_PER_SECOND / (2.0 * equivalentFocalMm)).roundToLong()
    }

    fun nearestNativeStop(zoom: Float, stops: List<Float>): Float? =
        stops.minByOrNull { abs(it - zoom) }

    fun isNativeStop(zoom: Float, stops: List<Float>): Boolean =
        stops.any { abs(it - zoom) <= it * NATIVE_STOP_TOLERANCE }

    /** Highest fps not above [requested] that the quality supports; 60 -> 30 being the common case. */
    fun resolveFps(requested: Int, available: Set<Int>): Int? =
        available.filter { it <= requested }.maxOrNull() ?: available.minOrNull()

    private fun resolveExtension(
        preset: CameraPreset,
        caps: CameraCapabilities,
        warnings: MutableList<PlanWarning>,
    ): CameraPreset {
        if (preset.extension == ExtensionKind.NONE) return preset
        if (preset.mode == CaptureMode.VIDEO) {
            warnings += PlanWarning.ExtensionIgnoredForVideo
            return preset.copy(extension = ExtensionKind.NONE)
        }
        if (preset.extension !in caps.extensions) {
            warnings += PlanWarning.ExtensionUnavailable(preset.extension)
            return preset.copy(extension = ExtensionKind.NONE)
        }
        var result = preset
        if (result.photoFormat.includesRaw) {
            warnings += PlanWarning.RawDroppedForExtension
            result = result.copy(photoFormat = PhotoFormat.JPEG)
        }
        if (result.exposure.isManual) {
            warnings += PlanWarning.ManualIgnoredWithExtension
            result = result.copy(exposure = result.exposure.copy(iso = null, shutterNanos = null))
        }
        return result
    }

    private fun resolveFormat(
        preset: CameraPreset,
        caps: CameraCapabilities,
        warnings: MutableList<PlanWarning>,
    ): CameraPreset = when {
        preset.mode != CaptureMode.PHOTO || !preset.photoFormat.includesRaw -> preset
        !caps.supportsRaw -> {
            warnings += PlanWarning.RawUnsupported
            preset.copy(photoFormat = PhotoFormat.JPEG)
        }
        preset.photoFormat == PhotoFormat.RAW_JPEG && !caps.supportsRawPlusJpeg -> {
            warnings += PlanWarning.RawPlusJpegUnsupported
            preset.copy(photoFormat = PhotoFormat.RAW)
        }
        else -> preset
    }

    private fun resolveZoom(
        preset: CameraPreset,
        caps: CameraCapabilities,
        warnings: MutableList<PlanWarning>,
    ): CameraPreset {
        val applied = preset.zoomRatio.coerceIn(caps.minZoom, caps.maxZoom)
        if (applied != preset.zoomRatio) {
            warnings += PlanWarning.ZoomClamped(preset.zoomRatio, applied)
        }
        if (!isNativeStop(applied, caps.nativeZoomStops)) {
            val nearest = nearestNativeStop(applied, caps.nativeZoomStops)
            if (nearest != null) warnings += PlanWarning.NonNativeZoom(applied, nearest)
        }
        if (applied > DIGITAL_ZOOM_WARNING) {
            warnings += PlanWarning.ZoomMostlyDigital(applied)
        }
        return if (applied == preset.zoomRatio) preset else preset.copy(zoomRatio = applied)
    }

    private fun resolveFocus(
        preset: CameraPreset,
        caps: CameraCapabilities,
        warnings: MutableList<PlanWarning>,
    ): CameraPreset {
        val focus = preset.focus
        if (focus is FocusSetting.Auto) return preset
        if (!caps.supportsManualFocus) {
            warnings += PlanWarning.ManualFocusUnsupported
            return preset.copy(focus = FocusSetting.Auto)
        }
        return if (focus is FocusSetting.Manual) {
            val clamped = focus.diopters.coerceIn(0f, caps.minFocusDistanceDiopters)
            if (clamped == focus.diopters) preset else preset.copy(focus = FocusSetting.Manual(clamped))
        } else {
            preset
        }
    }

    private fun resolveVideo(
        preset: CameraPreset,
        caps: CameraCapabilities,
        warnings: MutableList<PlanWarning>,
    ): CameraPreset {
        if (preset.mode != CaptureMode.VIDEO) return preset
        val requested = preset.video.quality
        val quality = if (requested in caps.videoFps.keys) {
            requested
        } else {
            VideoQuality.entries
                .filter { it.ordinal < requested.ordinal && it in caps.videoFps.keys }
                .maxByOrNull { it.ordinal }
                ?: caps.videoFps.keys.maxByOrNull { it.ordinal }
                ?: requested
        }
        if (quality != requested) warnings += PlanWarning.VideoQualityFallback(requested, quality)

        val fpsAvailable = caps.videoFps[quality].orEmpty()
        val fps = resolveFps(preset.video.fps, fpsAvailable) ?: preset.video.fps
        if (fps != preset.video.fps) warnings += PlanWarning.FpsFallback(preset.video.fps, fps)
        return preset.copy(video = preset.video.copy(quality = quality, fps = fps))
    }

    private fun resolveManual(
        preset: CameraPreset,
        caps: CameraCapabilities,
        metering: SceneMetering?,
        focalMm: Float,
        warnings: MutableList<PlanWarning>,
    ): ManualExposure? {
        val exposure = preset.exposure
        if (!exposure.isManual) return null
        val isoRange = caps.isoRange
        val shutterRange = caps.exposureTimeRangeNs
        if (isoRange == null || shutterRange == null) {
            warnings += PlanWarning.ManualSensorUnsupported
            return null
        }
        // With AE off, EV compensation is ignored by the HAL, so apply it to the derived value.
        val evFactor = 2.0.pow(exposure.evThirds / 3.0)
        val targetProduct: Double? = metering?.let { it.iso.toDouble() * it.shutterNanos * evFactor }

        val requestedIso = exposure.iso
        val requestedShutter = exposure.shutterNanos
        val rawIso: Int
        val rawShutter: Long
        when {
            requestedIso != null && requestedShutter != null -> {
                rawIso = requestedIso
                rawShutter = requestedShutter
            }
            requestedIso != null -> {
                rawIso = requestedIso
                rawShutter = targetProduct?.let { (it / requestedIso).roundToLong() }
                    ?: defaultShutter(preset, focalMm)
            }
            requestedShutter != null -> {
                rawShutter = requestedShutter
                rawIso = targetProduct?.let { (it / requestedShutter).roundToLong().toInt() } ?: FALLBACK_ISO
            }
            else -> return null
        }

        val iso = rawIso.coerceIn(isoRange)
        val shutter = rawShutter.coerceIn(shutterRange)
        if (iso != rawIso && requestedIso != null) warnings += PlanWarning.ManualValueClamped(ManualParameter.ISO)
        if (shutter != rawShutter && requestedShutter != null) {
            warnings += PlanWarning.ManualValueClamped(ManualParameter.SHUTTER)
        }
        return ManualExposure(iso, shutter)
    }

    private fun defaultShutter(preset: CameraPreset, focalMm: Float): Long {
        val handheld = handheldMinShutterNanos(focalMm)
        return when (preset.subject) {
            SubjectHint.PEOPLE -> minOf(handheld, PEOPLE_MIN_SHUTTER_NANOS)
            SubjectHint.MOTION -> minOf(handheld, MOTION_MIN_SHUTTER_NANOS)
            SubjectHint.GENERAL, SubjectHint.STATIC -> handheld
        }
    }

    private fun checkShutterRules(
        shutterNanos: Long,
        preset: CameraPreset,
        focalMm: Float,
        warnings: MutableList<PlanWarning>,
    ) {
        if (!preset.onTripod) {
            val handheld = handheldMinShutterNanos(focalMm)
            if (shutterNanos > handheld) warnings += PlanWarning.ShutterTooSlowHandheld(shutterNanos, handheld)
        }
        if (preset.subject == SubjectHint.PEOPLE && shutterNanos > PEOPLE_MIN_SHUTTER_NANOS) {
            warnings += PlanWarning.ShutterTooSlowForPeople(shutterNanos, PEOPLE_MIN_SHUTTER_NANOS)
        }
    }
}
