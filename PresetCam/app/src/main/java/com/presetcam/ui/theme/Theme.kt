package com.presetcam.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** PresetCam is dark-only: a black viewfinder with a single warm accent. */
private val PresetCamColors = darkColorScheme(
    primary = Color(0xFFFFC94A),
    onPrimary = Color(0xFF241A00),
    secondary = Color(0xFFBFC6DC),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF151517),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF26262A),
    onSurfaceVariant = Color(0xFFC8C8CC),
    error = Color(0xFFFF6B5E),
)

@Composable
fun PresetCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PresetCamColors, content = content)
}
