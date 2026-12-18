package com.presetcam.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExposurePlannerTest {

    private val caps = s25UltraRear()

    private inline fun <reified T : PlanWarning> ExposurePlan.has(): Boolean = warnings.any { it is T }

    @Test
    fun `daily preset plans cleanly with no warnings`() {
        val plan = ExposurePlanner.plan(DefaultPresets.DAILY, caps)
        assertTrue(plan.warnings.isEmpty())
        assertNull(plan.manual)
        assertEquals(DefaultPresets.DAILY, plan.preset)
    }

    @Test
    fun `every built-in preset resolves without changing its intent on S25 Ultra caps`() {
        DefaultPresets.ALL.forEach { preset ->
            val plan = ExposurePlanner.plan(preset, caps)
            assertEquals("${preset.name} mode", preset.mode, plan.preset.mode)
            assertEquals("${preset.name} extension", preset.sessionKey().extension, plan.preset.extension)
            assertEquals("${preset.name} format", preset.photoFormat, plan.preset.photoFormat)
        }
    }

    @Test
    fun `handheld minimum shutter is one over twice the focal length`() {
        assertEquals(20_833_333L, ExposurePlanner.handheldMinShutterNanos(24f)) // 1/48 s
        assertEquals(4_166_667L, ExposurePlanner.handheldMinShutterNanos(120f)) // 1/240 s
    }

    @Test(expected = IllegalArgumentException::class)
    fun `handheld rule rejects non-positive focal length`() {
        ExposurePlanner.handheldMinShutterNanos(0f)
    }

    @Test
    fun `tripod night RAW keeps 2s exposure without handheld warning`() {
        val plan = ExposurePlanner.plan(DefaultPresets.TRIPOD_NIGHT_RAW, caps)
        assertEquals(ManualExposure(iso = 100, shutterNanos = 2_000_000_000L), plan.manual)
        assertFalse(plan.has<PlanWarning.ShutterTooSlowHandheld>())
        assertEquals(FocusSetting.Infinity, plan.preset.focus)
    }

    @Test
    fun `slow shutter handheld is warned`() {
        val preset = DefaultPresets.TRIPOD_NIGHT_RAW.copy(onTripod = false)
        val plan = ExposurePlanner.plan(preset, caps)
        assertTrue(plan.has<PlanWarning.ShutterTooSlowHandheld>())
    }

    @Test
    fun `people need 1 over 125 or faster`() {
        val preset = DefaultPresets.DAILY.copy(
            subject = SubjectHint.PEOPLE,
            onTripod = true,
            exposure = ExposureSettings(iso = 100, shutterNanos = 1_000_000_000L / 30),
        )
        val plan = ExposurePlanner.plan(preset, caps)
        assertTrue(plan.has<PlanWarning.ShutterTooSlowForPeople>())
    }

    @Test
    fun `iso above 400 on the main sensor is warned but not on telephoto`() {
        val main = DefaultPresets.DAILY.copy(exposure = ExposureSettings(iso = 800, shutterNanos = 1_000_000_000L / 250))
        assertTrue(ExposurePlanner.plan(main, caps).has<PlanWarning.IsoAboveMainSensorLimit>())
        val tele = main.copy(zoomRatio = 5f)
        assertFalse(ExposurePlanner.plan(tele, caps).has<PlanWarning.IsoAboveMainSensorLimit>())
    }

    @Test
    fun `action preset at 1 over 1000 and ISO 400 is clean`() {
        val plan = ExposurePlanner.plan(DefaultPresets.ACTION, caps)
        assertEquals(ManualExposure(400, 1_000_000L), plan.manual)
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun `iso-only manual derives shutter from metering keeping exposure constant`() {
        val preset = DefaultPresets.DAILY.copy(exposure = ExposureSettings(iso = 100))
        val metering = SceneMetering(iso = 400, shutterNanos = 10_000_000L)
        val plan = ExposurePlanner.plan(preset, caps, metering)
        assertEquals(ManualExposure(100, 40_000_000L), plan.manual)
    }

    @Test
    fun `ev compensation is applied to the derived value when AE is off`() {
        val preset = DefaultPresets.DAILY.copy(exposure = ExposureSettings(iso = 100, evThirds = 3))
        val metering = SceneMetering(iso = 100, shutterNanos = 10_000_000L)
        assertEquals(20_000_000L, ExposurePlanner.plan(preset, caps, metering).manual?.shutterNanos)
    }

    @Test
    fun `iso-only manual without metering uses the handheld minimum shutter`() {
        val preset = DefaultPresets.DAILY.copy(exposure = ExposureSettings(iso = 200))
        val plan = ExposurePlanner.plan(preset, caps, metering = null)
        assertEquals(ExposurePlanner.handheldMinShutterNanos(24f), plan.manual?.shutterNanos)
    }

    @Test
    fun `shutter-only manual derives iso from metering and clamps to sensor range`() {
        val preset = DefaultPresets.DAILY.copy(exposure = ExposureSettings(shutterNanos = 1_000_000L))
        val plan = ExposurePlanner.plan(preset, caps, SceneMetering(iso = 1600, shutterNanos = 33_000_000L))
        assertEquals(3200, plan.manual?.iso)
    }

    @Test
    fun `manual values outside the sensor range are clamped and reported`() {
        val preset = DefaultPresets.DAILY.copy(exposure = ExposureSettings(iso = 25, shutterNanos = 1_000_000L))
        val plan = ExposurePlanner.plan(preset, caps)
        assertEquals(50, plan.manual?.iso)
        assertTrue(plan.warnings.contains(PlanWarning.ManualValueClamped(ManualParameter.ISO)))
    }

    @Test
    fun `manual sensor is dropped with a warning when the camera lacks it`() {
        val plan = ExposurePlanner.plan(DefaultPresets.ACTION, s25UltraRear(manualSensor = false))
        assertNull(plan.manual)
        assertFalse(plan.preset.exposure.isManual)
        assertTrue(plan.has<PlanWarning.ManualSensorUnsupported>())
    }

    @Test
    fun `extensions are photo-only`() {
        val preset = DefaultPresets.VIDEO_4K60.copy(extension = ExtensionKind.NIGHT)
        val plan = ExposurePlanner.plan(preset, caps)
        assertEquals(ExtensionKind.NONE, plan.preset.extension)
        assertTrue(plan.has<PlanWarning.ExtensionIgnoredForVideo>())
    }

    @Test
    fun `unavailable extension falls back to standard capture`() {
        val plan = ExposurePlanner.plan(DefaultPresets.NIGHT, s25UltraRear(extensions = emptySet()))
        assertEquals(ExtensionKind.NONE, plan.preset.extension)
        assertTrue(plan.warnings.contains(PlanWarning.ExtensionUnavailable(ExtensionKind.NIGHT)))
    }

    @Test
    fun `extension drops RAW and manual exposure`() {
        val preset = DefaultPresets.NIGHT.copy(photoFormat = PhotoFormat.RAW_JPEG, exposure = ExposureSettings(iso = 100))
        val plan = ExposurePlanner.plan(preset, caps)
        assertEquals(PhotoFormat.JPEG, plan.preset.photoFormat)
        assertNull(plan.manual)
        assertTrue(plan.has<PlanWarning.RawDroppedForExtension>())
        assertTrue(plan.has<PlanWarning.ManualIgnoredWithExtension>())
    }

    @Test
    fun `raw falls back when not exposed`() {
        assertEquals(PhotoFormat.JPEG, ExposurePlanner.plan(DefaultPresets.DAYLIGHT_RAW, s25UltraRear(supportsRaw = false)).preset.photoFormat)
        val rawOnly = ExposurePlanner.plan(DefaultPresets.DAYLIGHT_RAW, s25UltraRear(supportsRawPlusJpeg = false))
        assertEquals(PhotoFormat.RAW, rawOnly.preset.photoFormat)
        assertTrue(rawOnly.has<PlanWarning.RawPlusJpegUnsupported>())
    }

    @Test
    fun `native stops pass and crops are flagged`() {
        listOf(0.6f, 1f, 2f, 3f, 5f, 10f).forEach { z ->
            assertFalse("$z", ExposurePlanner.plan(DefaultPresets.DAILY.copy(zoomRatio = z), caps).has<PlanWarning.NonNativeZoom>())
        }
        val crop = ExposurePlanner.plan(DefaultPresets.DAILY.copy(zoomRatio = 4f), caps)
        assertTrue(crop.warnings.contains(PlanWarning.NonNativeZoom(4f, 3f)))
    }

    @Test
    fun `zoom past 30x warns and out of range is clamped`() {
        assertTrue(ExposurePlanner.plan(DefaultPresets.DAILY.copy(zoomRatio = 50f), caps).has<PlanWarning.ZoomMostlyDigital>())
        val clamped = ExposurePlanner.plan(DefaultPresets.DAILY.copy(zoomRatio = 0.3f), caps)
        assertEquals(0.6f, clamped.preset.zoomRatio)
        assertTrue(clamped.has<PlanWarning.ZoomClamped>())
    }

    @Test
    fun `equivalent focal length follows zoom`() {
        assertEquals(120f, ExposurePlanner.plan(DefaultPresets.ZOOM_5X, caps).equivalentFocalMm, 0.01f)
    }

    @Test
    fun `60 fps falls back to 30 when the quality cannot do 60`() {
        val preset = DefaultPresets.VIDEO_4K60.copy(video = VideoSettings(VideoQuality.HD, 60))
        val plan = ExposurePlanner.plan(preset, caps)
        assertEquals(30, plan.preset.video.fps)
        assertTrue(plan.warnings.contains(PlanWarning.FpsFallback(60, 30)))
    }

    @Test
    fun `unsupported quality falls back to the next lower one`() {
        val limited = s25UltraRear(videoFps = mapOf(VideoQuality.FHD to setOf(30, 60)))
        val plan = ExposurePlanner.plan(DefaultPresets.VIDEO_4K60, limited)
        assertEquals(VideoQuality.FHD, plan.preset.video.quality)
        assertEquals(60, plan.preset.video.fps)
        assertTrue(plan.warnings.contains(PlanWarning.VideoQualityFallback(VideoQuality.UHD, VideoQuality.FHD)))
    }

    @Test
    fun `resolveFps picks highest not above request`() {
        assertEquals(30, ExposurePlanner.resolveFps(60, setOf(24, 30)))
        assertEquals(60, ExposurePlanner.resolveFps(60, setOf(30, 60)))
        assertEquals(24, ExposurePlanner.resolveFps(20, setOf(24, 30)))
        assertNull(ExposurePlanner.resolveFps(30, emptySet()))
    }

    @Test
    fun `manual focus is clamped to the lens range and dropped on fixed focus`() {
        val near = DefaultPresets.DAILY.copy(focus = FocusSetting.Manual(50f))
        assertEquals(FocusSetting.Manual(10f), ExposurePlanner.plan(near, caps).preset.focus)
        val fixed = caps.copy(minFocusDistanceDiopters = 0f)
        val plan = ExposurePlanner.plan(DefaultPresets.TRIPOD_NIGHT_RAW, fixed)
        assertEquals(FocusSetting.Auto, plan.preset.focus)
        assertTrue(plan.has<PlanWarning.ManualFocusUnsupported>())
    }

    @Test
    fun `session key ignores live values and video ignores extension`() {
        val base = DefaultPresets.DAILY
        assertEquals(base.sessionKey(), base.copy(zoomRatio = 5f, exposure = ExposureSettings(iso = 400)).sessionKey())
        assertTrue(base.sessionKey() != base.copy(photoFormat = PhotoFormat.RAW).sessionKey())
        val video = DefaultPresets.VIDEO_4K60
        assertEquals(video.sessionKey(), video.copy(extension = ExtensionKind.NIGHT, photoFormat = PhotoFormat.RAW).sessionKey())
        assertTrue(video.sessionKey() != video.copy(video = video.video.copy(fps = 30)).sessionKey())
    }
}
