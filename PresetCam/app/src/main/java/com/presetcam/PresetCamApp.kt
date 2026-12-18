package com.presetcam

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.presetcam.camera.CameraEngine
import com.presetcam.data.PresetRepository
import com.presetcam.data.SessionStateRepository

private val Context.presetStore: DataStore<Preferences> by preferencesDataStore(name = "presets")
private val Context.sessionStore: DataStore<Preferences> by preferencesDataStore(name = "session")

/** Manual dependency container. Replace with Hilt once there are several feature screens. */
class AppContainer(context: Context) {
    val presetRepository: PresetRepository = PresetRepository(context.presetStore)
    val sessionStateRepository: SessionStateRepository = SessionStateRepository(context.sessionStore)
    val cameraEngine: CameraEngine = CameraEngine(context)
}

class PresetCamApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
