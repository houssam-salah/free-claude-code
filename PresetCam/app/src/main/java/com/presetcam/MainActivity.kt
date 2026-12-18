package com.presetcam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.presetcam.ui.CameraScreen
import com.presetcam.ui.CameraViewModel
import com.presetcam.ui.PermissionScreen
import com.presetcam.ui.theme.PresetCamTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CameraViewModel by viewModels {
        CameraViewModel.factory((application as PresetCamApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            PresetCamTheme {
                PermissionGate { audioGranted -> CameraScreen(viewModel = viewModel, audioGranted = audioGranted) }
            }
        }
    }
}

/**
 * CAMERA is required. RECORD_AUDIO is optional: without it video records silently and the UI
 * says so, rather than failing.
 */
@Composable
private fun PermissionGate(content: @Composable (audioGranted: Boolean) -> Unit) {
    val context = LocalContext.current
    fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    var cameraGranted by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    var audioGranted by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
    var asked by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        cameraGranted = result[Manifest.permission.CAMERA] ?: granted(Manifest.permission.CAMERA)
        audioGranted = result[Manifest.permission.RECORD_AUDIO] ?: granted(Manifest.permission.RECORD_AUDIO)
        asked = true
    }

    LaunchedEffect(Unit) {
        if (!cameraGranted || !audioGranted) {
            launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    if (cameraGranted) {
        content(audioGranted)
    } else {
        PermissionScreen(
            askedBefore = asked,
            onRequest = { launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
        )
    }
}
