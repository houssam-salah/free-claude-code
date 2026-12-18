package com.presetcam.domain

import com.presetcam.domain.probe.CameraProfile
import com.presetcam.domain.probe.CameraXProfile
import com.presetcam.domain.probe.DeviceProfile
import com.presetcam.domain.probe.FeatureGroupResult
import com.presetcam.domain.probe.FeatureMatrix
import com.presetcam.domain.probe.FeatureStatus
import com.presetcam.domain.probe.HighSpeedConfig
import com.presetcam.domain.probe.PxSize
import com.presetcam.domain.probe.SizeFps
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureMatrixTest {

    private val back = CameraProfile(
        id = "0",
        facing = "BACK",
        hardwareLevel = "LEVEL_3",
        capabilities = listOf("BACKWARD_COMPATIBLE", "MANUAL_SENSOR", "RAW", "BURST_CAPTURE", "LOGICAL_MULTI_CAMERA", "DYNAMIC_RANGE_TEN_BIT"),
        physicalIds = listOf("2", "3"),
        maxJpegSize = PxSize(4000, 3000),
        rawSizes = listOf(PxSize(4000, 3000)),
        isoMin = 50,
        isoMax = 3200,
        exposureMinNs = 10_000,
        exposureMaxNs = 30_000_000_000,
        minFocusDistanceDiopters = 10f,
        zoomRatioMin = 0.6f,
        zoomRatioMax = 100f,
        opticalStabilization = listOf("OFF", "ON"),
        videoStabilization = listOf("OFF", "ON"),
        tonemapModes = listOf("FAST", "HIGH_QUALITY", "CONTRAST_CURVE"),
        colorCorrectionModes = listOf("FAST", "HIGH_QUALITY", "CCT"),
        colorTemperatureMin = 2000,
        colorTemperatureMax = 10000,
        outputFormats = listOf("JPEG", "YUV_420_888", "RAW_SENSOR", "JPEG_R"),
        videoMaxFps = listOf(SizeFps(PxSize(3840, 2160), 60), SizeFps(PxSize(1920, 1080), 60)),
        highSpeedVideo = listOf(HighSpeedConfig(PxSize(1920, 1080), listOf("30-120", "120-120", "30-240", "240-240"))),
        dynamicRangeProfiles = listOf("HLG10", "STANDARD"),
    )
    private val tele = CameraProfile(id = "2", logicalParentId = "0", facing = "BACK", hardwareLevel = "FULL", capabilities = listOf("RAW"))
    private val wide = CameraProfile(id = "3", logicalParentId = "0", facing = "BACK", hardwareLevel = "FULL", capabilities = emptyList())
    private val front = CameraProfile(id = "1", facing = "FRONT", hardwareLevel = "FULL", capabilities = listOf("MANUAL_SENSOR"))

    private val profile = DeviceProfile(
        manufacturer = "samsung",
        model = "SM-S938B",
        device = "pa3q",
        socModel = "SM8750",
        androidRelease = "16",
        sdkInt = 36,
        sdkIntFull = 3_600_001,
        securityPatch = "2026-11-01",
        probedAtEpochMs = 0L,
        cameras = listOf(back, tele, wide, front),
        concurrentCameraIdSets = listOf(listOf("0", "1")),
        cameraX = listOf(
            CameraXProfile("0", "BACK", listOf("NIGHT", "HDR"), listOf("UHD", "FHD"), listOf("UHD"), listOf("HLG_10_BIT"),
                listOf(FeatureGroupResult(listOf("HDR_HLG10", "FPS_60"), true))),
            CameraXProfile("1", "FRONT", listOf("NIGHT"), listOf("FHD"), emptyList(), emptyList(), emptyList()),
        ),
    )

    private fun status(feature: String): FeatureStatus =
        FeatureMatrix.build(profile).first { it.feature == feature }.status

    @Test
    fun `grades sensor features from capabilities`() {
        assertEquals(FeatureStatus.SUPPORTED, status("RAW (DNG) on main camera"))
        assertEquals(FeatureStatus.SUPPORTED, status("Manual ISO / shutter (Pro)"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("Max-resolution capture (50 / 200 MP)"))
        assertEquals(FeatureStatus.PARTIAL, status("RAW on each physical lens"))
        assertEquals(FeatureStatus.SUPPORTED, status("Physical lens streams (lens choice)"))
    }

    @Test
    fun `grades video features from stream configuration`() {
        assertEquals(FeatureStatus.SUPPORTED, status("4K 60 fps"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("4K 120 fps"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("8K video"))
        assertEquals(FeatureStatus.SUPPORTED, status("Slow motion 240 fps"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("Super slow-mo 960 fps"))
        assertEquals(FeatureStatus.SUPPORTED, status("10-bit HLG"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("10-bit HDR10"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("Preview stabilization (Super Steady base)"))
    }

    @Test
    fun `grades colour, extension and concurrency features`() {
        assertEquals(FeatureStatus.SUPPORTED, status("Kelvin + tint white balance"))
        assertEquals(FeatureStatus.SUPPORTED, status("Ultra HDR JPEG (gain map)"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("HEIF"))
        assertEquals(FeatureStatus.SUPPORTED, status("CameraX NIGHT extension"))
        assertEquals(FeatureStatus.PARTIAL, status("CameraX HDR extension"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("CameraX BOKEH extension"))
        assertEquals(FeatureStatus.SUPPORTED, status("Concurrent front + back (Dual recording)"))
        assertEquals(FeatureStatus.NOT_EXPOSED, status("Samsung 100x Space Zoom AI upscaling"))
    }

    @Test
    fun `kelvin falls back to partial with manual post-processing`() {
        val noCct = profile.copy(
            cameras = listOf(back.copy(colorCorrectionModes = listOf("FAST"), capabilities = back.capabilities + "MANUAL_POST_PROCESSING")),
        )
        assertEquals(FeatureStatus.PARTIAL, FeatureMatrix.build(noCct).first { it.feature == "Kelvin + tint white balance" }.status)
    }

    @Test
    fun `markdown has a header, totals and one table row per feature`() {
        val rows = FeatureMatrix.build(profile)
        val md = FeatureMatrix.toMarkdown(profile, rows)
        assertTrue(md.startsWith("# PresetCam feature matrix"))
        assertTrue(md.contains("samsung SM-S938B"))
        assertEquals(rows.size, md.lines().count { it.startsWith("| ") && !it.startsWith("| Feature") && !it.startsWith("| ---") })
    }

    @Test
    fun `device profile round-trips through JSON`() {
        val json = Json { encodeDefaults = true }
        val text = json.encodeToString(DeviceProfile.serializer(), profile)
        assertEquals(profile, json.decodeFromString(DeviceProfile.serializer(), text))
    }
}
