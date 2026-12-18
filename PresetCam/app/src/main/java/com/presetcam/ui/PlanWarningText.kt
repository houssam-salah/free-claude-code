package com.presetcam.ui

import com.presetcam.domain.ExposureFormat
import com.presetcam.domain.ExtensionKind
import com.presetcam.domain.ManualParameter
import com.presetcam.domain.PlanWarning
import com.presetcam.domain.VideoQuality
import java.util.Locale

fun PlanWarning.describe(): String = when (this) {
    is PlanWarning.ExtensionUnavailable -> "${kind.label()} processing isn't exposed on this lens — using standard capture"
    PlanWarning.ExtensionIgnoredForVideo -> "Samsung extensions are photo-only — ignored for video"
    PlanWarning.RawDroppedForExtension -> "Extensions output JPEG only — RAW disabled"
    PlanWarning.ManualIgnoredWithExtension -> "Extensions control exposure themselves — manual ISO/shutter ignored"
    PlanWarning.RawUnsupported -> "This camera doesn't expose RAW to apps — saving JPEG"
    PlanWarning.RawPlusJpegUnsupported -> "RAW+JPEG not supported here — saving RAW only"
    PlanWarning.ManualSensorUnsupported -> "Manual ISO/shutter not exposed on this camera — auto exposure"
    PlanWarning.ManualFocusUnsupported -> "Fixed-focus lens — manual focus unavailable"
    is PlanWarning.ZoomClamped -> "Zoom ${zoom(requested)} out of range — using ${zoom(applied)}"
    is PlanWarning.NonNativeZoom -> "${zoom(this.zoom)} is a crop — ${zoom(nearestNative)} is a native stop"
    is PlanWarning.ZoomMostlyDigital -> "${zoom(this.zoom)}: past ~30x the image is mostly upscaled"
    is PlanWarning.IsoAboveMainSensorLimit -> "ISO $iso on the main sensor — keep ≤ $limit when you can"
    is PlanWarning.ShutterTooSlowHandheld ->
        "${ExposureFormat.shutter(shutterNanos)} is slow handheld — use ${ExposureFormat.shutter(minimumNanos)} or faster, or a tripod"
    is PlanWarning.ShutterTooSlowForPeople ->
        "${ExposureFormat.shutter(shutterNanos)} may blur people — use ${ExposureFormat.shutter(minimumNanos)} or faster"
    is PlanWarning.ManualValueClamped -> when (parameter) {
        ManualParameter.ISO -> "ISO clamped to the sensor's range"
        ManualParameter.SHUTTER -> "Shutter clamped to the sensor's range"
    }
    is PlanWarning.VideoQualityFallback -> "${requested.label()} unavailable — recording ${applied.label()}"
    is PlanWarning.FpsFallback -> "$requested fps unavailable — recording $applied fps"
}

private fun zoom(value: Float): String = String.format(Locale.US, "%.1fx", value)

fun ExtensionKind.label(): String = when (this) {
    ExtensionKind.NONE -> "Standard"
    ExtensionKind.AUTO -> "Auto"
    ExtensionKind.HDR -> "HDR"
    ExtensionKind.NIGHT -> "Night"
    ExtensionKind.BOKEH -> "Bokeh"
    ExtensionKind.FACE_RETOUCH -> "Face retouch"
}

fun VideoQuality.label(): String = when (this) {
    VideoQuality.SD -> "480p"
    VideoQuality.HD -> "720p"
    VideoQuality.FHD -> "1080p"
    VideoQuality.UHD -> "4K"
}
