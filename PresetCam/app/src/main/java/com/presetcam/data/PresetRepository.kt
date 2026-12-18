package com.presetcam.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.presetcam.domain.CameraPreset
import com.presetcam.domain.DefaultPresets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class PresetRepository(private val dataStore: DataStore<Preferences>) {

    val presets: Flow<List<CameraPreset>> = dataStore.data.map { prefs ->
        PresetMerge.merge(DefaultPresets.ALL, readStored(prefs))
    }

    suspend fun save(preset: CameraPreset) {
        dataStore.edit { prefs ->
            val stored = readStored(prefs).filterNot { it.id == preset.id } + preset
            prefs[KEY_PRESETS] = PresetCodec.encode(stored)
        }
    }

    suspend fun saveAsNew(preset: CameraPreset, name: String): CameraPreset {
        val created = preset.copy(id = "user.${UUID.randomUUID()}", name = name, builtIn = false)
        save(created)
        return created
    }

    /** Deletes a user preset, or resets an edited built-in to its default. */
    suspend fun delete(id: String) {
        dataStore.edit { prefs ->
            prefs[KEY_PRESETS] = PresetCodec.encode(readStored(prefs).filterNot { it.id == id })
        }
    }

    suspend fun importJson(text: String): PresetDecodeResult {
        val result = PresetCodec.decode(text)
        if (result is PresetDecodeResult.Success) {
            result.presets.forEach { save(it) }
        }
        return result
    }

    private fun readStored(prefs: Preferences): List<CameraPreset> {
        val text = prefs[KEY_PRESETS] ?: return emptyList()
        return when (val decoded = PresetCodec.decode(text)) {
            is PresetDecodeResult.Success -> decoded.presets
            is PresetDecodeResult.Failure -> emptyList()
        }
    }

    private companion object {
        val KEY_PRESETS: Preferences.Key<String> = stringPreferencesKey("presets_json")
    }
}
