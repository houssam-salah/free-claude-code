package com.presetcam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.presetcam.domain.CameraCapabilities
import com.presetcam.domain.CameraPreset
import com.presetcam.domain.CaptureMode
import com.presetcam.domain.DefaultPresets
import com.presetcam.domain.ExposureFormat
import com.presetcam.domain.ExtensionKind
import com.presetcam.domain.FocusSetting
import com.presetcam.domain.PhotoFormat
import com.presetcam.domain.SubjectHint
import com.presetcam.domain.VideoQuality
import com.presetcam.domain.WbIlluminant
import com.presetcam.domain.WhiteBalance
import com.presetcam.ui.components.formatZoom
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetEditorSheet(state: CameraUiState, viewModel: CameraViewModel, isRecording: Boolean) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val preset = state.working
    val caps = state.capabilities
    val update: ((CameraPreset) -> CameraPreset) -> Unit = viewModel::updateWorking
    var askName by rememberSaveable { mutableStateOf(false) }
    val isBuiltIn = DefaultPresets.ALL.any { it.id == state.selectedPresetId }

    ModalBottomSheet(onDismissRequest = viewModel::closeEditor, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = preset.name,
                onValueChange = { name -> update { it.copy(name = name) } },
                label = { Text("Preset name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            state.plan?.warnings?.takeIf { it.isNotEmpty() }?.let { warnings ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("What the camera will actually do", style = MaterialTheme.typography.labelLarge)
                    warnings.forEach {
                        Text("• ${it.describe()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Section("Mode") {
                ChoiceRow(
                    options = CaptureMode.entries.toList(),
                    selected = preset.mode,
                    label = { if (it == CaptureMode.PHOTO) "Photo" else "Video" },
                    enabled = !isRecording,
                ) { mode -> update { it.copy(mode = mode) } }
            }

            if (preset.mode == CaptureMode.PHOTO) {
                PhotoSection(preset, caps, update)
            } else {
                VideoSection(preset, caps, update, enabled = !isRecording)
            }

            ExposureSection(preset, caps, update)
            WhiteBalanceSection(preset, update)
            FocusSection(preset, caps, update)

            Section("Zoom ${formatZoom(preset.zoomRatio)}") {
                val min = caps?.minZoom ?: 1f
                val max = (caps?.maxZoom ?: 10f).coerceAtMost(MAX_SLIDER_ZOOM)
                Slider(
                    value = preset.zoomRatio.coerceIn(min, max),
                    onValueChange = { z -> update { it.copy(zoomRatio = (z * 10f).roundToInt() / 10f) } },
                    valueRange = min..max,
                    modifier = Modifier.semantics { contentDescription = "Zoom" },
                )
            }

            Section("Shooting") {
                ChoiceRow(
                    options = SubjectHint.entries.toList(),
                    selected = preset.subject,
                    label = { it.name.lowercase(Locale.ROOT).replaceFirstChar { c -> c.titlecase(Locale.ROOT) } },
                ) { subject -> update { it.copy(subject = subject) } }
                LabeledSwitch("On a tripod (allow slow shutter)", preset.onTripod) { on -> update { it.copy(onTripod = on) } }
            }

            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = viewModel::saveWorking, enabled = state.isModified, modifier = Modifier.weight(1f)) {
                    Text("Save")
                }
                OutlinedButton(onClick = { askName = true }, modifier = Modifier.weight(1f)) { Text("Save as new") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = viewModel::resetWorking, enabled = state.isModified, modifier = Modifier.weight(1f)) {
                    Text("Revert changes")
                }
                OutlinedButton(onClick = viewModel::deleteSelected, modifier = Modifier.weight(1f)) {
                    Text(if (isBuiltIn) "Reset to default" else "Delete")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (askName) {
        NameDialog(
            initial = "${preset.name} copy",
            onDismiss = { askName = false },
            onConfirm = { name ->
                askName = false
                viewModel.saveWorkingAsNew(name)
            },
        )
    }
}

@Composable
private fun PhotoSection(preset: CameraPreset, caps: CameraCapabilities?, update: ((CameraPreset) -> CameraPreset) -> Unit) {
    Section("Format") {
        ChoiceRow(
            options = PhotoFormat.entries.toList(),
            selected = preset.photoFormat,
            label = {
                when (it) {
                    PhotoFormat.JPEG -> "JPEG"
                    PhotoFormat.RAW -> "RAW (DNG)"
                    PhotoFormat.RAW_JPEG -> "RAW + JPEG"
                }
            },
            isAvailable = {
                when (it) {
                    PhotoFormat.JPEG -> true
                    PhotoFormat.RAW -> caps?.supportsRaw ?: false
                    PhotoFormat.RAW_JPEG -> caps?.supportsRawPlusJpeg ?: false
                }
            },
        ) { format -> update { it.copy(photoFormat = format) } }
    }
    Section("Samsung processing (CameraX extension)") {
        ChoiceRow(
            options = ExtensionKind.entries.toList(),
            selected = preset.extension,
            label = { it.label() },
            isAvailable = { it == ExtensionKind.NONE || caps?.extensions?.contains(it) == true },
        ) { kind -> update { it.copy(extension = kind) } }
        if (caps != null && caps.extensions.isEmpty()) {
            Text(
                "No vendor extensions are exposed to apps on this lens.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VideoSection(
    preset: CameraPreset,
    caps: CameraCapabilities?,
    update: ((CameraPreset) -> CameraPreset) -> Unit,
    enabled: Boolean,
) {
    Section("Resolution") {
        ChoiceRow(
            options = VideoQuality.entries.toList(),
            selected = preset.video.quality,
            label = { it.label() },
            enabled = enabled,
            isAvailable = { caps?.videoFps?.containsKey(it) ?: true },
        ) { q -> update { it.copy(video = it.video.copy(quality = q)) } }
    }
    Section("Frame rate") {
        ChoiceRow(
            options = listOf(24, 30, 60),
            selected = preset.video.fps,
            label = { "$it fps" },
            enabled = enabled,
            isAvailable = { fps -> caps?.videoFps?.get(preset.video.quality)?.contains(fps) ?: true },
        ) { fps -> update { it.copy(video = it.video.copy(fps = fps)) } }
    }
    LabeledSwitch("Record audio", preset.video.audio, enabled) { on -> update { it.copy(video = it.video.copy(audio = on)) } }
}

@Composable
private fun ExposureSection(preset: CameraPreset, caps: CameraCapabilities?, update: ((CameraPreset) -> CameraPreset) -> Unit) {
    val manualAllowed = (caps?.supportsManualSensor ?: false) && preset.extension == ExtensionKind.NONE
    val isoRange = caps?.isoRange
    val shutterRange = caps?.exposureTimeRangeNs
    val isoStops = ExposureFormat.ISO_STOPS.filter { isoRange == null || it in isoRange }
    val shutterStops = ExposureFormat.SHUTTER_STOPS_NANOS.filter { shutterRange == null || it in shutterRange }

    Section("ISO ${preset.exposure.iso?.toString() ?: "Auto"}") {
        LabeledSwitch("Manual ISO", preset.exposure.iso != null, manualAllowed) { on ->
            update { it.copy(exposure = it.exposure.copy(iso = if (on) ExposureFormatDefaults.ISO else null)) }
        }
        val iso = preset.exposure.iso
        if (iso != null && isoStops.isNotEmpty()) {
            StopSlider(isoStops, iso, "ISO") { v -> update { it.copy(exposure = it.exposure.copy(iso = v)) } }
        }
    }
    val shutterLabel = preset.exposure.shutterNanos?.let { ExposureFormat.shutter(it) } ?: "Auto"
    Section("Shutter $shutterLabel") {
        LabeledSwitch("Manual shutter", preset.exposure.shutterNanos != null, manualAllowed) { on ->
            update { it.copy(exposure = it.exposure.copy(shutterNanos = if (on) ExposureFormatDefaults.SHUTTER_NANOS else null)) }
        }
        val shutter = preset.exposure.shutterNanos
        if (shutter != null && shutterStops.isNotEmpty()) {
            StopSlider(shutterStops, shutter, "Shutter") { v -> update { it.copy(exposure = it.exposure.copy(shutterNanos = v)) } }
        }
    }
    if (!manualAllowed && caps != null) {
        Text(
            if (preset.extension != ExtensionKind.NONE) {
                "Extensions control exposure; manual ISO/shutter is off."
            } else {
                "This camera does not expose manual sensor control."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Section("Exposure compensation ${ExposureFormat.ev(preset.exposure.evThirds)} EV") {
        Slider(
            value = preset.exposure.evThirds.toFloat(),
            onValueChange = { v -> update { it.copy(exposure = it.exposure.copy(evThirds = v.roundToInt())) } },
            valueRange = -EV_LIMIT_THIRDS.toFloat()..EV_LIMIT_THIRDS.toFloat(),
            steps = EV_LIMIT_THIRDS * 2 - 1,
            modifier = Modifier.semantics {
                contentDescription = "Exposure compensation"
                stateDescription = "${ExposureFormat.ev(preset.exposure.evThirds)} EV"
            },
        )
    }
}

@Composable
private fun WhiteBalanceSection(preset: CameraPreset, update: ((CameraPreset) -> CameraPreset) -> Unit) {
    val options: List<WhiteBalance> = listOf(WhiteBalance.Auto, WhiteBalance.Locked) + WbIlluminant.entries.map { WhiteBalance.Preset(it) }
    Section("White balance") {
        ChoiceRow(
            options = options,
            selected = preset.whiteBalance,
            label = {
                when (it) {
                    WhiteBalance.Auto -> "Auto"
                    WhiteBalance.Locked -> "Auto, then lock"
                    is WhiteBalance.Preset -> it.illuminant.name.lowercase(Locale.ROOT).replace('_', ' ')
                        .replaceFirstChar { c -> c.titlecase(Locale.ROOT) }
                }
            },
        ) { wb -> update { it.copy(whiteBalance = wb) } }
        Text(
            "Kelvin + tint arrives with the capability probe (COLOR_CORRECTION_MODE_CCT on Android 16, " +
                "or gains + colour matrix from sensor calibration).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FocusSection(preset: CameraPreset, caps: CameraCapabilities?, update: ((CameraPreset) -> CameraPreset) -> Unit) {
    val manualFocus = caps?.supportsManualFocus ?: false
    val minFocus = caps?.minFocusDistanceDiopters ?: 0f
    Section("Focus") {
        ChoiceRow(
            options = listOf("Auto", "Infinity", "Manual"),
            selected = when (preset.focus) {
                FocusSetting.Auto -> "Auto"
                FocusSetting.Infinity -> "Infinity"
                is FocusSetting.Manual -> "Manual"
            },
            label = { it },
            isAvailable = { it == "Auto" || manualFocus },
        ) { choice ->
            update {
                it.copy(
                    focus = when (choice) {
                        "Infinity" -> FocusSetting.Infinity
                        "Manual" -> FocusSetting.Manual(minFocus / 2f)
                        else -> FocusSetting.Auto
                    },
                )
            }
        }
        val focus = preset.focus
        if (focus is FocusSetting.Manual && minFocus > 0f) {
            val distance = if (focus.diopters <= 0f) "∞" else String.format(Locale.US, "%.2f m", 1f / focus.diopters)
            Text("Distance $distance", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = focus.diopters.coerceIn(0f, minFocus),
                onValueChange = { d -> update { it.copy(focus = FocusSetting.Manual(d)) } },
                valueRange = 0f..minFocus,
                modifier = Modifier.semantics {
                    contentDescription = "Manual focus distance"
                    stateDescription = distance
                },
            )
        }
    }
}

@Composable
private fun <T : Comparable<T>> StopSlider(stops: List<T>, value: T, name: String, onChange: (T) -> Unit) {
    val index = stops.indexOfFirst { it >= value }.let { if (it < 0) stops.lastIndex else it }
    Slider(
        value = index.toFloat(),
        onValueChange = { onChange(stops[it.roundToInt().coerceIn(0, stops.lastIndex)]) },
        valueRange = 0f..stops.lastIndex.coerceAtLeast(1).toFloat(),
        steps = (stops.size - 2).coerceAtLeast(0),
        modifier = Modifier.semantics { contentDescription = name },
    )
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    enabled: Boolean = true,
    isAvailable: (T) -> Boolean = { true },
    onSelect: (T) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val available = isAvailable(option)
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                enabled = enabled && available,
                label = { Text(if (available) label(option) else "${label(option)} (n/a)") },
            )
        }
    }
}

@Composable
private fun LabeledSwitch(text: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun NameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New preset") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private object ExposureFormatDefaults {
    const val ISO: Int = 100
    const val SHUTTER_NANOS: Long = 8_000_000L // 1/125 s
}

private const val EV_LIMIT_THIRDS: Int = 9
private const val MAX_SLIDER_ZOOM: Float = 30f
