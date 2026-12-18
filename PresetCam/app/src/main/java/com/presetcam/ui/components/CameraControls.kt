package com.presetcam.ui.components

import android.graphics.Bitmap
import android.hardware.camera2.CaptureResult
import android.net.Uri
import android.util.Size
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presetcam.camera.Live3AState
import com.presetcam.domain.ExposureFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

@Composable
fun ShutterButton(isVideo: Boolean, isRecording: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val inner by animateColorAsState(
        when {
            isRecording -> Color(0xFFE53935)
            isVideo -> Color(0xFFE53935)
            else -> Color.White
        },
        label = "shutterColor",
    )
    val innerSize by animateDpAsState(if (isRecording) 30.dp else 62.dp, label = "shutterSize")
    val corner by animateDpAsState(if (isRecording) 8.dp else 31.dp, label = "shutterCorner")
    val label = when {
        isRecording -> "Stop recording"
        isVideo -> "Start recording"
        else -> "Take photo"
    }
    Box(
        modifier = Modifier
            .size(78.dp)
            .border(4.dp, Color.White, CircleShape)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(corner))
                .background(if (enabled) inner else inner.copy(alpha = 0.4f)),
        )
    }
}

@Composable
fun ZoomPills(stops: List<Float>, current: Float, onSelect: (Float) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        stops.forEach { stop ->
            val active = abs(stop - current) <= stop * 0.02f
            val text = formatZoom(if (active) current else stop)
            Box(
                modifier = Modifier
                    .size(if (active) 44.dp else 38.dp)
                    .clip(CircleShape)
                    .background(if (active) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable(role = Role.Button, onClickLabel = "Zoom $text") { onSelect(stop) }
                    .semantics {
                        contentDescription = "Zoom ${formatZoom(stop)}"
                        selected = active
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = text,
                    color = if (active) MaterialTheme.colorScheme.primary else Color.White,
                    fontSize = if (active) 13.sp else 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

fun formatZoom(zoom: Float): String = if (zoom == zoom.toInt().toFloat()) {
    "${zoom.toInt()}x"
} else {
    String.format(Locale.US, "%.1fx", zoom)
}

@Composable
fun <T> ModeSelector(modes: List<T>, current: T, label: (T) -> String, onSelect: (T) -> Unit, enabled: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        modes.forEach { mode ->
            val active = mode == current
            Text(
                text = label(mode).uppercase(Locale.ROOT),
                color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = if (enabled) 0.8f else 0.35f),
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled && !active, role = Role.Tab) { onSelect(mode) }
                    .semantics { selected = active }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun GalleryThumbnail(uri: Uri?, onClick: () -> Unit) {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        bitmap = uri?.let {
            withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.loadThumbnail(it, Size(160, 160), null)
                } catch (e: IOException) {
                    null
                }
            }
        }
    }
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape)
            .clickable(enabled = uri != null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (uri != null) "Open last capture" else "No captures yet" },
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(52.dp))
        }
    }
}

/** Live sensor values from capture results — what the camera is actually doing, not what we asked. */
@Composable
fun Live3AOverlay(state: Live3AState, modifier: Modifier = Modifier) {
    val iso = state.iso?.let { "ISO $it" } ?: "ISO –"
    val shutter = state.exposureNanos?.takeIf { it > 0 }?.let { ExposureFormat.shutter(it) } ?: "–"
    val focus = state.focusDistanceDiopters?.let {
        if (it <= 0f) "∞" else String.format(Locale.US, "%.2fm", 1f / it)
    } ?: "–"
    val focal = state.focalLengthMm?.let { String.format(Locale.US, "%.1fmm", it) } ?: "–"
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Text("$iso  $shutter  F $focus  $focal", color = Color.White, fontSize = 11.sp)
        Text(
            "AE ${aeName(state.aeState)}  AF ${afName(state.afState)}  AWB ${awbName(state.awbState)}",
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 10.sp,
        )
    }
}

private fun aeName(state: Int?): String = when (state) {
    null -> "–"
    CaptureResult.CONTROL_AE_STATE_INACTIVE -> "inactive"
    CaptureResult.CONTROL_AE_STATE_SEARCHING -> "search"
    CaptureResult.CONTROL_AE_STATE_CONVERGED -> "converged"
    CaptureResult.CONTROL_AE_STATE_LOCKED -> "locked"
    CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED -> "flash"
    CaptureResult.CONTROL_AE_STATE_PRECAPTURE -> "precapture"
    else -> state.toString()
}

private fun afName(state: Int?): String = when (state) {
    null -> "–"
    CaptureResult.CONTROL_AF_STATE_INACTIVE -> "inactive"
    CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN, CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN -> "scan"
    CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED -> "focused"
    CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED -> "locked"
    CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED -> "miss"
    CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED -> "unfocused"
    else -> state.toString()
}

private fun awbName(state: Int?): String = when (state) {
    null -> "–"
    CaptureResult.CONTROL_AWB_STATE_INACTIVE -> "inactive"
    CaptureResult.CONTROL_AWB_STATE_SEARCHING -> "search"
    CaptureResult.CONTROL_AWB_STATE_CONVERGED -> "converged"
    CaptureResult.CONTROL_AWB_STATE_LOCKED -> "locked"
    else -> state.toString()
}
