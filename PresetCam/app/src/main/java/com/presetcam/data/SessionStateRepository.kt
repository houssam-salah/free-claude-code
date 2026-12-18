package com.presetcam.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.presetcam.domain.CameraPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** "Settings to keep": the last selected preset and its live-edited values (mode, zoom, Pro). */
data class SavedSession(val selectedPresetId: String, val working: CameraPreset)

class SessionStateRepository(private val dataStore: DataStore<Preferences>) {

    val session: Flow<SavedSession?> = dataStore.data.map { prefs ->
        val id = prefs[KEY_SELECTED] ?: return@map null
        val working = prefs[KEY_WORKING]?.let { PresetCodec.decodePreset(it) } ?: return@map null
        SavedSession(id, working)
    }

    suspend fun load(): SavedSession? = session.first()

    suspend fun save(session: SavedSession) {
        dataStore.edit { prefs ->
            prefs[KEY_SELECTED] = session.selectedPresetId
            prefs[KEY_WORKING] = PresetCodec.encodePreset(session.working)
        }
    }

    private companion object {
        val KEY_SELECTED: Preferences.Key<String> = stringPreferencesKey("selected_preset_id")
        val KEY_WORKING: Preferences.Key<String> = stringPreferencesKey("working_preset_json")
    }
}
