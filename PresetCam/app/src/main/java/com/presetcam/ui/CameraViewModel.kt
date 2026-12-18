package com.presetcam.ui

import android.net.Uri
import androidx.camera.core.Preview
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.presetcam.AppContainer
import com.presetcam.camera.CameraEngine
import com.presetcam.camera.CaptureOutcome
import com.presetcam.camera.LensFacing
import com.presetcam.camera.Live3AState
import com.presetcam.camera.RecordingState
import com.presetcam.data.PresetRepository
import com.presetcam.data.SavedSession
import com.presetcam.data.SessionStateRepository
import com.presetcam.domain.CameraCapabilities
import com.presetcam.domain.CameraPreset
import com.presetcam.domain.CaptureMode
import com.presetcam.domain.DefaultPresets
import com.presetcam.domain.ExposurePlan
import com.presetcam.domain.ExposurePlanner
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Editable state owned by the ViewModel; everything else in [CameraUiState] is derived. */
private data class EditState(
    val selectedPresetId: String,
    val working: CameraPreset,
    val facing: LensFacing = LensFacing.BACK,
    val busy: Boolean = false,
    val lastCapture: Uri? = null,
    val message: String? = null,
    val editorOpen: Boolean = false,
)

data class CameraUiState(
    val presets: List<CameraPreset>,
    val selectedPresetId: String,
    val working: CameraPreset,
    val isModified: Boolean,
    val plan: ExposurePlan?,
    val capabilities: CameraCapabilities?,
    val facing: LensFacing,
    val hasFrontCamera: Boolean,
    val busy: Boolean,
    val lastCapture: Uri?,
    val message: String?,
    val editorOpen: Boolean,
    val cameraReady: Boolean,
)

class CameraViewModel(
    private val presetRepository: PresetRepository,
    private val sessionRepository: SessionStateRepository,
    private val engine: CameraEngine,
) : ViewModel() {

    private val edit = MutableStateFlow(EditState(DefaultPresets.DAILY.id, DefaultPresets.DAILY))
    private val capabilities = MutableStateFlow<CameraCapabilities?>(null)
    private val cameraReady = MutableStateFlow(false)
    private val hasFront = MutableStateFlow(false)

    private val presets: StateFlow<List<CameraPreset>> = presetRepository.presets
        .stateIn(viewModelScope, SharingStarted.Eagerly, DefaultPresets.ALL)

    val live3A: StateFlow<Live3AState> = engine.live3A
    val recording: StateFlow<RecordingState> = engine.recording

    val uiState: StateFlow<CameraUiState> = combine(edit, presets, capabilities, cameraReady, hasFront) { e, list, caps, ready, front ->
        val stored = list.firstOrNull { it.id == e.selectedPresetId }
        CameraUiState(
            presets = list,
            selectedPresetId = e.selectedPresetId,
            working = e.working,
            isModified = stored != null && stored != e.working,
            plan = caps?.let { ExposurePlanner.plan(e.working, it, engine.autoMetering) },
            capabilities = caps,
            facing = e.facing,
            hasFrontCamera = front,
            busy = e.busy,
            lastCapture = e.lastCapture,
            message = e.message,
            editorOpen = e.editorOpen,
            cameraReady = ready,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        CameraUiState(
            presets = DefaultPresets.ALL,
            selectedPresetId = DefaultPresets.DAILY.id,
            working = DefaultPresets.DAILY,
            isModified = false,
            plan = null,
            capabilities = null,
            facing = LensFacing.BACK,
            hasFrontCamera = false,
            busy = false,
            lastCapture = null,
            message = null,
            editorOpen = false,
            cameraReady = false,
        ),
    )

    init {
        viewModelScope.launch {
            val saved = sessionRepository.load()
            if (saved != null) {
                edit.update { it.copy(selectedPresetId = saved.selectedPresetId, working = saved.working) }
            }
            persistSession()
        }
        viewModelScope.launch {
            try {
                engine.initialize()
                hasFront.value = engine.hasCamera(LensFacing.FRONT)
                capabilities.value = engine.capabilities(edit.value.facing)
                cameraReady.value = true
            } catch (e: Exception) {
                edit.update { it.copy(message = "Camera unavailable: ${e.message.orEmpty()}") }
            }
        }
    }

    @OptIn(FlowPreview::class)
    private suspend fun persistSession() {
        edit.map { SavedSession(it.selectedPresetId, it.working) }
            .distinctUntilChanged()
            .drop(1)
            .debounce(PERSIST_DEBOUNCE_MS)
            .collect { sessionRepository.save(it) }
    }

    /**
     * Keeps the camera session in sync with the resolved plan while the viewfinder is on
     * screen. Launched from the UI's composition scope so the LifecycleOwner is never retained.
     */
    suspend fun runSession(owner: LifecycleOwner, surfaceProvider: Preview.SurfaceProvider) {
        cameraReady.first { it }
        uiState
            .map { state -> state.plan?.let { Pair(it, state.facing) } }
            .filterNotNull()
            .distinctUntilChanged()
            .collectLatest { (plan, facing) ->
                val ok = engine.apply(owner, surfaceProvider, facing, plan)
                if (!ok && recording.value == RecordingState.Idle) {
                    edit.update { it.copy(message = "This camera cannot run that configuration") }
                }
            }
    }

    fun selectPreset(id: String) {
        if (recording.value != RecordingState.Idle) return
        val preset = presets.value.firstOrNull { it.id == id } ?: return
        edit.update { it.copy(selectedPresetId = id, working = preset) }
    }

    fun updateWorking(transform: (CameraPreset) -> CameraPreset) {
        if (recording.value != RecordingState.Idle) {
            // Mode/format changes would need a rebind mid-recording; only live values may change.
            edit.update { state ->
                val next = transform(state.working)
                if (next.mode != state.working.mode || next.video != state.working.video) state else state.copy(working = next)
            }
            return
        }
        edit.update { it.copy(working = transform(it.working)) }
    }

    fun setMode(mode: CaptureMode) = updateWorking { it.copy(mode = mode) }

    fun setZoom(zoom: Float) = updateWorking { it.copy(zoomRatio = zoom) }

    fun resetWorking() {
        val stored = presets.value.firstOrNull { it.id == edit.value.selectedPresetId } ?: return
        edit.update { it.copy(working = stored) }
    }

    fun switchFacing() {
        if (recording.value != RecordingState.Idle) return
        val next = if (edit.value.facing == LensFacing.BACK) LensFacing.FRONT else LensFacing.BACK
        if (next == LensFacing.FRONT && !hasFront.value) return
        edit.update { it.copy(facing = next) }
        capabilities.value = engine.capabilities(next)
    }

    fun openEditor() = edit.update { it.copy(editorOpen = true) }

    fun closeEditor() = edit.update { it.copy(editorOpen = false) }

    fun showMessage(text: String) = edit.update { it.copy(message = text) }

    fun dismissMessage() = edit.update { it.copy(message = null) }

    fun saveWorking() {
        viewModelScope.launch {
            presetRepository.save(edit.value.working)
            edit.update { it.copy(message = "Saved “${it.working.name}”") }
        }
    }

    fun saveWorkingAsNew(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val created = presetRepository.saveAsNew(edit.value.working, trimmed)
            edit.update { it.copy(selectedPresetId = created.id, working = created, message = "Created “$trimmed”") }
        }
    }

    fun deleteSelected() {
        val current = edit.value
        viewModelScope.launch {
            presetRepository.delete(current.selectedPresetId)
            val builtIn = DefaultPresets.ALL.firstOrNull { it.id == current.selectedPresetId }
            if (builtIn != null) {
                edit.update { it.copy(working = builtIn, message = "Reset “${builtIn.name}” to default") }
            } else {
                edit.update {
                    it.copy(
                        selectedPresetId = DefaultPresets.DAILY.id,
                        working = DefaultPresets.DAILY,
                        message = "Deleted “${current.working.name}”",
                        editorOpen = false,
                    )
                }
            }
        }
    }

    fun shutter(withAudio: Boolean) {
        val state = uiState.value
        val plan = state.plan ?: return
        if (state.busy) return
        when (plan.preset.mode) {
            CaptureMode.PHOTO -> viewModelScope.launch {
                edit.update { it.copy(busy = true) }
                when (val outcome = engine.takePhoto(plan.preset.photoFormat)) {
                    is CaptureOutcome.Saved -> edit.update { it.copy(busy = false, lastCapture = outcome.uris.lastOrNull()) }
                    is CaptureOutcome.Failed -> edit.update { it.copy(busy = false, message = outcome.message) }
                }
            }
            CaptureMode.VIDEO -> {
                if (recording.value is RecordingState.Recording) {
                    engine.stopRecording()
                } else if (!engine.startRecording(withAudio && plan.preset.video.audio)) {
                    edit.update { it.copy(message = "Recorder is not ready") }
                }
            }
        }
    }

    override fun onCleared() {
        engine.release()
        super.onCleared()
    }

    companion object {
        private const val PERSIST_DEBOUNCE_MS = 500L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CameraViewModel(container.presetRepository, container.sessionStateRepository, container.cameraEngine)
            }
        }
    }
}
