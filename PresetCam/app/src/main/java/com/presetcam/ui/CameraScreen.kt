package com.presetcam.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.presetcam.camera.RecordingState
import com.presetcam.domain.CaptureMode
import com.presetcam.domain.CameraCapabilities
import com.presetcam.ui.components.GalleryThumbnail
import com.presetcam.ui.components.Live3AOverlay
import com.presetcam.ui.components.ModeSelector
import com.presetcam.ui.components.ShutterButton
import com.presetcam.ui.components.ZoomPills
import java.util.Locale

@Composable
fun CameraScreen(viewModel: CameraViewModel, audioGranted: Boolean, onOpenLab: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val live3A by viewModel.live3A.collectAsStateWithLifecycle()
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    var showOverlay by rememberSaveable { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    LaunchedEffect(previewView, lifecycleOwner) {
        viewModel.runSession(lifecycleOwner, previewView.surfaceProvider)
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        viewModel.dismissMessage()
    }

    val plan = state.plan
    val preset = plan?.preset ?: state.working
    val isVideo = preset.mode == CaptureMode.VIDEO
    val isRecording = recording is RecordingState.Recording

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar(
                showOverlay = showOverlay,
                onToggleOverlay = { showOverlay = !showOverlay },
                onOpenEditor = viewModel::openEditor,
                onOpenLab = onOpenLab,
                presetName = state.working.name + if (state.isModified) " •" else "",
                editEnabled = !isRecording,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (isVideo) 9f / 16f else 3f / 4f, matchHeightConstraintsFirst = isVideo)
                    .align(Alignment.CenterHorizontally),
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize().semantics { contentDescription = "Camera viewfinder" },
                )
                if (showOverlay) {
                    Live3AOverlay(live3A, Modifier.align(Alignment.TopStart).padding(8.dp))
                }
                plan?.warnings?.firstOrNull()?.let { warning ->
                    WarningChip(
                        text = warning.describe() + if (plan.warnings.size > 1) "  (+${plan.warnings.size - 1})" else "",
                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                        onClick = viewModel::openEditor,
                    )
                }
                if (recording is RecordingState.Recording) {
                    RecordingTimer(
                        (recording as RecordingState.Recording).elapsedNanos,
                        Modifier.align(Alignment.TopCenter).padding(8.dp),
                    )
                }
                if (isVideo && !audioGranted) {
                    Text(
                        "Microphone off — video records without sound",
                        color = Color.White,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.5f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            val caps: CameraCapabilities? = state.capabilities
            if (caps != null && caps.nativeZoomStops.size > 1) {
                ZoomPills(
                    stops = caps.nativeZoomStops,
                    current = preset.zoomRatio,
                    onSelect = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.setZoom(it)
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Spacer(Modifier.height(10.dp))
            }

            PresetRow(
                state = state,
                enabled = !isRecording,
                onSelect = viewModel::selectPreset,
            )
            Spacer(Modifier.height(8.dp))

            Box(Modifier.align(Alignment.CenterHorizontally)) {
                ModeSelector(
                    modes = CaptureMode.entries.toList(),
                    current = state.working.mode,
                    label = { if (it == CaptureMode.PHOTO) "Photo" else "Video" },
                    onSelect = viewModel::setMode,
                    enabled = !isRecording,
                )
            }
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GalleryThumbnail(state.lastCapture) {
                    val uri = state.lastCapture ?: return@GalleryThumbnail
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        )
                    } catch (e: ActivityNotFoundException) {
                        viewModel.showMessage("No app can open this file")
                    }
                }
                ShutterButton(
                    isVideo = isVideo,
                    isRecording = isRecording,
                    enabled = state.cameraReady && !state.busy && plan != null,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.shutter(withAudio = audioGranted)
                    },
                )
                IconButton(
                    onClick = viewModel::switchFacing,
                    enabled = state.hasFrontCamera && !isRecording,
                    modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)),
                ) {
                    Icon(Icons.Outlined.Cameraswitch, contentDescription = "Switch front or back camera", tint = Color.White)
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp))
    }

    if (state.editorOpen) {
        PresetEditorSheet(state = state, viewModel = viewModel, isRecording = isRecording)
    }
}

@Composable
private fun TopBar(
    showOverlay: Boolean,
    onToggleOverlay: () -> Unit,
    onOpenEditor: () -> Unit,
    onOpenLab: () -> Unit,
    presetName: String,
    editEnabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onToggleOverlay) {
            Icon(
                Icons.Outlined.Info,
                contentDescription = if (showOverlay) "Hide live sensor info" else "Show live sensor info",
                tint = if (showOverlay) MaterialTheme.colorScheme.primary else Color.White,
            )
        }
        Text(
            presetName,
            color = Color.White,
            fontSize = 15.sp,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        IconButton(onClick = onOpenLab, enabled = editEnabled) {
            Icon(Icons.Outlined.Science, contentDescription = "Open Camera Lab", tint = Color.White)
        }
        IconButton(onClick = onOpenEditor, enabled = editEnabled) {
            Icon(Icons.Outlined.Tune, contentDescription = "Edit preset", tint = Color.White)
        }
    }
}

@Composable
private fun PresetRow(state: CameraUiState, enabled: Boolean, onSelect: (String) -> Unit) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        items(state.presets, key = { it.id }) { preset ->
            val selected = preset.id == state.selectedPresetId
            FilterChip(
                selected = selected,
                onClick = { onSelect(preset.id) },
                enabled = enabled,
                label = { Text(preset.name) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.White.copy(alpha = 0.08f),
                    labelColor = Color.White,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

@Composable
private fun WarningChip(text: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(onClickLabel = "Open preset editor", onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text(text, color = Color.White, fontSize = 12.sp)
        }
}

@Composable
private fun RecordingTimer(elapsedNanos: Long, modifier: Modifier) {
    val totalSeconds = elapsedNanos / 1_000_000_000L
    val text = String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
    Text(
        text,
        color = Color.White,
        fontSize = 14.sp,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFFE53935))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = "Recording $text" },
    )
}
