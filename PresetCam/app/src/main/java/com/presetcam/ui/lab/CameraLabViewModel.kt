package com.presetcam.ui.lab

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.presetcam.camera.DeviceProbe
import com.presetcam.domain.probe.DeviceProfile
import com.presetcam.domain.probe.FeatureMatrix
import com.presetcam.domain.probe.FeatureRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

sealed interface LabState {
    data object Idle : LabState
    data object Running : LabState
    data class Done(
        val profile: DeviceProfile,
        val rows: List<FeatureRow>,
        val jsonFile: File,
        val matrixFile: File,
    ) : LabState
    data class Failed(val message: String) : LabState
}

class CameraLabViewModel(private val appContext: Context) : ViewModel() {

    private val _state = MutableStateFlow<LabState>(LabState.Idle)
    val state: StateFlow<LabState> = _state.asStateFlow()

    fun runProbe() {
        if (_state.value == LabState.Running) return
        _state.value = LabState.Running
        viewModelScope.launch {
            _state.value = try {
                // CameraX/extension queries start on the main thread; file I/O moves to IO.
                val profile = DeviceProbe(appContext).run()
                val rows = FeatureMatrix.build(profile)
                val (json, matrix) = withContext(Dispatchers.IO) { write(profile, rows) }
                LabState.Done(profile, rows, json, matrix)
            } catch (e: IOException) {
                LabState.Failed("Could not save the probe files: ${e.message.orEmpty()}")
            } catch (e: SecurityException) {
                LabState.Failed("Camera permission is required: ${e.message.orEmpty()}")
            } catch (e: IllegalStateException) {
                LabState.Failed("Probe failed: ${e.message.orEmpty()}")
            }
        }
    }

    private fun write(profile: DeviceProfile, rows: List<FeatureRow>): Pair<File, File> {
        val dir = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, PROBE_DIR).apply { mkdirs() }
        val json = File(dir, "device_profile.json")
        json.writeText(JSON.encodeToString(DeviceProfile.serializer(), profile))
        val matrix = File(dir, "FEATURE_MATRIX.md")
        matrix.writeText(FeatureMatrix.toMarkdown(profile, rows))
        return json to matrix
    }

    companion object {
        const val PROBE_DIR: String = "probe"
        private val JSON: Json = Json {
            prettyPrint = true
            encodeDefaults = true
        }

        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer { CameraLabViewModel(context.applicationContext) }
        }
    }
}
