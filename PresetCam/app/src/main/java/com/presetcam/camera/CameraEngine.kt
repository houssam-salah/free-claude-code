package com.presetcam.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.presetcam.domain.CameraCapabilities
import com.presetcam.domain.CaptureMode
import com.presetcam.domain.ExposurePlan
import com.presetcam.domain.ExtensionKind
import com.presetcam.domain.FocusSetting
import com.presetcam.domain.PhotoFormat
import com.presetcam.domain.SceneMetering
import com.presetcam.domain.SessionKey
import com.presetcam.domain.VideoQuality
import com.presetcam.domain.WbIlluminant
import com.presetcam.domain.WhiteBalance
import com.presetcam.domain.sessionKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class LensFacing { BACK, FRONT }

/** Live 3A / sensor state read from Camera2 capture results (the "3A overlay"). */
data class Live3AState(
    val iso: Int? = null,
    val exposureNanos: Long? = null,
    val focusDistanceDiopters: Float? = null,
    val focalLengthMm: Float? = null,
    val aeState: Int? = null,
    val afState: Int? = null,
    val awbState: Int? = null,
)

sealed interface RecordingState {
    data object Idle : RecordingState
    data class Recording(val elapsedNanos: Long) : RecordingState
}

sealed interface CaptureOutcome {
    data class Saved(val uris: List<android.net.Uri>) : CaptureOutcome
    data class Failed(val message: String) : CaptureOutcome
}

/**
 * Owns the CameraX session. CameraX handles session building, logical-camera zoom switching,
 * extensions and recording; per-frame manual sensor values, AWB illuminant presets, AWB lock,
 * manual focus and capture-result readout are not in CameraX's public API, so they go through
 * Camera2 interop (Camera2CameraControl / Camera2Interop) on top of the CameraX session.
 *
 * Rules carried over from v1:
 *  - rebind only when [SessionKey] (mode / extension / format / quality / fps) changes;
 *  - clear Camera2 overrides whenever a new session is bound;
 *  - 60 -> 30 fps fallback when a 60 fps video session cannot be configured;
 *  - extensions are photo-only.
 */
@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
class CameraEngine(private val appContext: Context) {

    private val mainExecutor: Executor = ContextCompat.getMainExecutor(appContext)
    private var provider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null

    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var boundKey: SessionKey? = null
    private var boundFacing: LensFacing? = null
    private var boundSurfaceProvider: Preview.SurfaceProvider? = null
    private var lastAppliedWb: WhiteBalance? = null

    private val _live3A = MutableStateFlow(Live3AState())
    val live3A: StateFlow<Live3AState> = _live3A.asStateFlow()

    private val _recording = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val recording: StateFlow<RecordingState> = _recording.asStateFlow()

    @Volatile
    private var lastAutoMetering: SceneMetering? = null
    @Volatile
    private var aeIsAuto: Boolean = true
    private var frameCounter: Int = 0

    val autoMetering: SceneMetering? get() = lastAutoMetering

    suspend fun initialize() {
        if (provider != null) return
        val cameraProvider = ProcessCameraProvider.getInstance(appContext).await()
        provider = cameraProvider
        extensionsManager = try {
            ExtensionsManager.getInstanceAsync(appContext, cameraProvider).await()
        } catch (e: Exception) {
            Log.w(TAG, "Extensions unavailable", e)
            null
        }
    }

    fun hasCamera(facing: LensFacing): Boolean {
        val cameraProvider = provider ?: return false
        return try {
            cameraProvider.hasCamera(selectorFor(facing))
        } catch (e: Exception) {
            false
        }
    }

    fun capabilities(facing: LensFacing): CameraCapabilities? {
        val cameraProvider = provider ?: return null
        val selector = selectorFor(facing)
        val info: CameraInfo = cameraProvider.availableCameraInfos.firstOrNull { selector.filter(listOf(it)).isNotEmpty() }
            ?: return null
        val c2 = Camera2CameraInfo.from(info)

        val capabilities = c2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val manualSensor = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val isoRange = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocus = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val focal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val sensorSize = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val equivalent = if (focal != null && sensorSize != null) {
            val diagonal = sqrt(sensorSize.width * sensorSize.width + sensorSize.height * sensorSize.height)
            focal * FULL_FRAME_DIAGONAL_MM / diagonal
        } else {
            DEFAULT_EQUIVALENT_FOCAL_MM
        }

        val imageCaps = ImageCapture.getImageCaptureCapabilities(info)
        val formats = imageCaps.supportedOutputFormats
        val zoomState = info.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1f
        val maxZoom = zoomState?.maxZoomRatio ?: 1f

        val stops = when (facing) {
            LensFacing.BACK -> CameraCapabilities.GALAXY_S25_ULTRA_REAR_STOPS
            LensFacing.FRONT -> listOf(1f)
        }.filter { it in minZoom..maxZoom }.ifEmpty { listOf(1f) }

        val extensions = extensionsManager?.let { manager ->
            ExtensionKind.entries
                .filter { it != ExtensionKind.NONE }
                .filter { manager.isExtensionAvailable(selector, it.toExtensionMode()) }
                .toSet()
        }.orEmpty()

        // CameraX reports supported frame-rate ranges per camera, not per quality. Fixed rates
        // are offered for every quality; the 60 -> 30 fallback in bind() covers combinations
        // the HAL rejects. The Step 1 probe replaces this with per-size stream-config data.
        val fixedRates = info.supportedFrameRateRanges
            .filter { it.lower == it.upper && it.upper in SUPPORTED_FIXED_FPS }
            .map { it.upper }
            .toSet()
            .ifEmpty { setOf(30) }
        val qualities = Recorder.getVideoCapabilities(info).getSupportedQualities(androidx.camera.core.DynamicRange.SDR)
        val videoFps = qualities.mapNotNull { it.toDomain() }.associateWith { fixedRates }

        return CameraCapabilities(
            isoRange = if (manualSensor && isoRange != null) isoRange.lower..isoRange.upper else null,
            exposureTimeRangeNs = if (manualSensor && expRange != null) expRange.lower..expRange.upper else null,
            minFocusDistanceDiopters = minFocus,
            supportsRaw = formats.contains(ImageCapture.OUTPUT_FORMAT_RAW),
            supportsRawPlusJpeg = formats.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG),
            minZoom = minZoom,
            maxZoom = maxZoom,
            equivalentFocalMmAt1x = equivalent,
            nativeZoomStops = stops,
            mainSensorZoomStart = 1f,
            mainSensorZoomEnd = if (facing == LensFacing.BACK) MAIN_SENSOR_ZOOM_END else Float.MAX_VALUE,
            extensions = extensions,
            videoFps = videoFps,
        )
    }

    /**
     * Applies [plan] to the session, rebinding only when the session key or lens changed.
     * Must be called on the main thread.
     */
    suspend fun apply(
        lifecycleOwner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider,
        facing: LensFacing,
        plan: ExposurePlan,
    ): Boolean {
        val key = plan.preset.sessionKey()
        val needsRebind = camera == null || key != boundKey || facing != boundFacing ||
            surfaceProvider !== boundSurfaceProvider
        if (needsRebind) {
            if (activeRecording != null) return false
            val bound = bind(lifecycleOwner, surfaceProvider, facing, plan, key)
            if (!bound) return false
        }
        applyLive(plan)
        return true
    }

    private suspend fun bind(
        lifecycleOwner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider,
        facing: LensFacing,
        plan: ExposurePlan,
        key: SessionKey,
    ): Boolean {
        val cameraProvider = provider ?: return false
        camera?.let { clearOverrides(it) }
        cameraProvider.unbindAll()
        camera = null
        imageCapture = null
        videoCapture = null
        lastAppliedWb = null

        val baseSelector = selectorFor(facing)
        val selector = if (key.extension != ExtensionKind.NONE) {
            extensionsManager?.getExtensionEnabledCameraSelector(baseSelector, key.extension.toExtensionMode())
                ?: baseSelector
        } else {
            baseSelector
        }

        val ratio = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
        val previewBuilder = Preview.Builder().setResolutionSelector(
            if (key.mode == CaptureMode.VIDEO) {
                ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY).build()
            } else {
                ratio
            },
        )
        if (key.extension == ExtensionKind.NONE) {
            Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(captureCallback)
        }
        val preview = previewBuilder.build().also { it.surfaceProvider = surfaceProvider }

        val boundCamera: Camera? = when (key.mode) {
            CaptureMode.PHOTO -> {
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setResolutionSelector(ratio)
                    .setOutputFormat(key.photoFormat.toOutputFormat())
                    .build()
                val result = tryBind(cameraProvider, lifecycleOwner, selector, preview, capture)
                if (result != null) imageCapture = capture
                result
            }
            CaptureMode.VIDEO -> bindVideo(cameraProvider, lifecycleOwner, selector, preview, key)
        }
        if (boundCamera == null) {
            boundKey = null
            return false
        }
        camera = boundCamera
        boundKey = key
        boundFacing = facing
        boundSurfaceProvider = surfaceProvider
        clearOverrides(boundCamera)
        return true
    }

    private fun bindVideo(
        cameraProvider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        selector: CameraSelector,
        preview: Preview,
        key: SessionKey,
    ): Camera? {
        val quality = key.videoQuality.toCameraXQuality()
        val candidates = if (key.fps > FALLBACK_FPS) listOf(key.fps, FALLBACK_FPS) else listOf(key.fps)
        for (fps in candidates) {
            cameraProvider.unbindAll()
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality)))
                .build()
            val capture = VideoCapture.Builder(recorder)
                .setTargetFrameRate(Range(fps, fps))
                .build()
            val result = tryBind(cameraProvider, lifecycleOwner, selector, preview, capture)
            if (result != null) {
                if (fps != key.fps) Log.i(TAG, "Video fell back from ${key.fps} to $fps fps")
                videoCapture = capture
                return result
            }
        }
        return null
    }

    private fun tryBind(
        cameraProvider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        selector: CameraSelector,
        vararg useCases: UseCase,
    ): Camera? = try {
        cameraProvider.bindToLifecycle(lifecycleOwner, selector, *useCases)
    } catch (e: IllegalArgumentException) {
        Log.e(TAG, "Use case combination rejected", e)
        null
    } catch (e: IllegalStateException) {
        Log.e(TAG, "Bind failed", e)
        null
    }

    private suspend fun applyLive(plan: ExposurePlan) {
        val boundCamera = camera ?: return
        val preset = plan.preset
        try {
            boundCamera.cameraControl.setZoomRatio(preset.zoomRatio).await()
        } catch (e: Exception) {
            Log.w(TAG, "Zoom not applied", e)
        }

        val exposureState = boundCamera.cameraInfo.exposureState
        if (exposureState.isExposureCompensationSupported && plan.manual == null) {
            val step = exposureState.exposureCompensationStep.toFloat()
            val index = ((preset.exposure.evThirds / 3f) / step).roundToInt()
                .coerceIn(exposureState.exposureCompensationRange.lower, exposureState.exposureCompensationRange.upper)
            try {
                boundCamera.cameraControl.setExposureCompensationIndex(index).await()
            } catch (e: Exception) {
                Log.w(TAG, "EV not applied", e)
            }
        }

        // Extension sessions run vendor processing and ignore Camera2 overrides.
        if (preset.extension != ExtensionKind.NONE) return

        val builder = CaptureRequestOptions.Builder()
        val manual = plan.manual
        if (manual != null) {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, manual.iso)
            builder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, manual.shutterNanos)
            builder.setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(manual.shutterNanos, MIN_FRAME_DURATION_NANOS))
        }
        aeIsAuto = manual == null

        val wb = preset.whiteBalance
        when (wb) {
            WhiteBalance.Auto -> builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
            is WhiteBalance.Preset -> builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, wb.illuminant.toAwbMode())
            WhiteBalance.Locked -> builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }

        when (val focus = preset.focus) {
            FocusSetting.Auto -> Unit
            FocusSetting.Infinity -> {
                builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                builder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, 0f)
            }
            is FocusSetting.Manual -> {
                builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                builder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus.diopters)
            }
        }

        val control = Camera2CameraControl.from(boundCamera.cameraControl)
        try {
            control.setCaptureRequestOptions(builder.build()).await()
            if (wb == WhiteBalance.Locked && lastAppliedWb != WhiteBalance.Locked) {
                // Let AWB converge on the scene before freezing it.
                delay(AWB_CONVERGE_MS)
                builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
                control.setCaptureRequestOptions(builder.build()).await()
            } else if (wb == WhiteBalance.Locked) {
                builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
                control.setCaptureRequestOptions(builder.build()).await()
            }
            lastAppliedWb = wb
        } catch (e: Exception) {
            Log.w(TAG, "Camera2 options not applied", e)
        }
    }

    private fun clearOverrides(target: Camera) {
        try {
            Camera2CameraControl.from(target.cameraControl).clearCaptureRequestOptions()
        } catch (e: Exception) {
            Log.w(TAG, "Could not clear Camera2 overrides", e)
        }
    }

    suspend fun takePhoto(format: PhotoFormat): CaptureOutcome {
        val capture = imageCapture ?: return CaptureOutcome.Failed("Camera is not ready")
        val stamp = timestamp()
        return when (format) {
            PhotoFormat.JPEG -> saveSingle(capture, photoOptions("PC_$stamp", MIME_JPEG))
            PhotoFormat.RAW -> saveSingle(capture, photoOptions("PC_$stamp", MIME_DNG))
            PhotoFormat.RAW_JPEG -> saveRawPlusJpeg(
                capture,
                photoOptions("PC_$stamp", MIME_DNG),
                photoOptions("PC_$stamp", MIME_JPEG),
            )
        }
    }

    private suspend fun saveSingle(capture: ImageCapture, options: ImageCapture.OutputFileOptions): CaptureOutcome =
        suspendCancellableCoroutine { cont ->
            capture.takePicture(
                options,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        val uri = outputFileResults.savedUri
                        if (cont.isActive) cont.resume(CaptureOutcome.Saved(listOfNotNull(uri)))
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(CaptureOutcome.Failed(exception.message ?: "Capture failed"))
                    }
                },
            )
        }

    private suspend fun saveRawPlusJpeg(
        capture: ImageCapture,
        raw: ImageCapture.OutputFileOptions,
        jpeg: ImageCapture.OutputFileOptions,
    ): CaptureOutcome = suspendCancellableCoroutine { cont ->
        val saved = mutableListOf<android.net.Uri>()
        capture.takePicture(
            raw,
            jpeg,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    outputFileResults.savedUri?.let { saved += it }
                    // RAW + JPEG delivers one callback per file.
                    if (saved.size >= 2 && cont.isActive) cont.resume(CaptureOutcome.Saved(saved.toList()))
                }

                override fun onError(exception: ImageCaptureException) {
                    if (cont.isActive) cont.resume(CaptureOutcome.Failed(exception.message ?: "Capture failed"))
                }
            },
        )
    }

    @SuppressLint("MissingPermission") // RECORD_AUDIO is checked right before withAudioEnabled().
    fun startRecording(withAudio: Boolean): Boolean {
        val capture = videoCapture ?: return false
        if (activeRecording != null) return false
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "PC_${timestamp()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/PresetCam")
        }
        val output = MediaStoreOutputOptions.Builder(appContext.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()
        var pending = capture.output.prepareRecording(appContext, output)
        val audioGranted = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (withAudio && audioGranted) pending = pending.withAudioEnabled()
        activeRecording = pending.start(mainExecutor) { event ->
            when (event) {
                is VideoRecordEvent.Status ->
                    _recording.value = RecordingState.Recording(event.recordingStats.recordedDurationNanos)
                is VideoRecordEvent.Finalize -> {
                    if (event.hasError()) Log.e(TAG, "Recording finalized with error ${event.error}", event.cause)
                    activeRecording = null
                    _recording.value = RecordingState.Idle
                }
                else -> Unit
            }
        }
        _recording.value = RecordingState.Recording(0L)
        return true
    }

    fun stopRecording() {
        activeRecording?.stop()
    }

    fun release() {
        activeRecording?.stop()
        activeRecording = null
        camera?.let { clearOverrides(it) }
        provider?.unbindAll()
        camera = null
        boundKey = null
        boundSurfaceProvider = null
    }

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
            val exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
            if (aeIsAuto && iso != null && exposure != null && exposure > 0) {
                lastAutoMetering = SceneMetering(iso, exposure)
            }
            frameCounter = (frameCounter + 1) % LIVE_STATE_EVERY_N_FRAMES
            if (frameCounter != 0) return
            _live3A.value = Live3AState(
                iso = iso,
                exposureNanos = exposure,
                focusDistanceDiopters = result.get(CaptureResult.LENS_FOCUS_DISTANCE),
                focalLengthMm = result.get(CaptureResult.LENS_FOCAL_LENGTH),
                aeState = result.get(CaptureResult.CONTROL_AE_STATE),
                afState = result.get(CaptureResult.CONTROL_AF_STATE),
                awbState = result.get(CaptureResult.CONTROL_AWB_STATE),
            )
        }
    }

    private fun photoOptions(name: String, mime: String): ImageCapture.OutputFileOptions {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/PresetCam")
        }
        return ImageCapture.OutputFileOptions.Builder(
            appContext.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ).build()
    }

    private fun selectorFor(facing: LensFacing): CameraSelector = when (facing) {
        LensFacing.BACK -> CameraSelector.DEFAULT_BACK_CAMERA
        LensFacing.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
    }

    private fun timestamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    companion object {
        private const val TAG = "CameraEngine"
        private const val MIME_JPEG = "image/jpeg"
        private const val MIME_DNG = "image/x-adobe-dng"
        private const val FULL_FRAME_DIAGONAL_MM = 43.27f
        private const val DEFAULT_EQUIVALENT_FOCAL_MM = 24f
        private const val MAIN_SENSOR_ZOOM_END = 3f
        private const val FALLBACK_FPS = 30
        private const val AWB_CONVERGE_MS = 600L
        private const val LIVE_STATE_EVERY_N_FRAMES = 6
        private const val MIN_FRAME_DURATION_NANOS = 33_333_333L
        private val SUPPORTED_FIXED_FPS = setOf(24, 30, 60)
    }
}

private fun ExtensionKind.toExtensionMode(): Int = when (this) {
    ExtensionKind.NONE -> ExtensionMode.NONE
    ExtensionKind.AUTO -> ExtensionMode.AUTO
    ExtensionKind.HDR -> ExtensionMode.HDR
    ExtensionKind.NIGHT -> ExtensionMode.NIGHT
    ExtensionKind.BOKEH -> ExtensionMode.BOKEH
    ExtensionKind.FACE_RETOUCH -> ExtensionMode.FACE_RETOUCH
}

private fun PhotoFormat.toOutputFormat(): Int = when (this) {
    PhotoFormat.JPEG -> ImageCapture.OUTPUT_FORMAT_JPEG
    PhotoFormat.RAW -> ImageCapture.OUTPUT_FORMAT_RAW
    PhotoFormat.RAW_JPEG -> ImageCapture.OUTPUT_FORMAT_RAW_JPEG
}

private fun VideoQuality.toCameraXQuality(): Quality = when (this) {
    VideoQuality.SD -> Quality.SD
    VideoQuality.HD -> Quality.HD
    VideoQuality.FHD -> Quality.FHD
    VideoQuality.UHD -> Quality.UHD
}

private fun Quality.toDomain(): VideoQuality? = when (this) {
    Quality.SD -> VideoQuality.SD
    Quality.HD -> VideoQuality.HD
    Quality.FHD -> VideoQuality.FHD
    Quality.UHD -> VideoQuality.UHD
    else -> null
}

private fun WbIlluminant.toAwbMode(): Int = when (this) {
    WbIlluminant.INCANDESCENT -> CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT
    WbIlluminant.FLUORESCENT -> CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
    WbIlluminant.WARM_FLUORESCENT -> CaptureRequest.CONTROL_AWB_MODE_WARM_FLUORESCENT
    WbIlluminant.DAYLIGHT -> CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT
    WbIlluminant.CLOUDY_DAYLIGHT -> CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
    WbIlluminant.TWILIGHT -> CaptureRequest.CONTROL_AWB_MODE_TWILIGHT
    WbIlluminant.SHADE -> CaptureRequest.CONTROL_AWB_MODE_SHADE
}
