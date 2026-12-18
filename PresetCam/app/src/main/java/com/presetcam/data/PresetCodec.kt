package com.presetcam.data

import com.presetcam.domain.CameraPreset
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Versioned envelope for the PresetCam JSON preset format (export, import and storage). */
@Serializable
data class PresetBundle(
    val format: String = FORMAT_ID,
    val version: Int = CURRENT_VERSION,
    val presets: List<CameraPreset>,
) {
    companion object {
        const val FORMAT_ID: String = "presetcam.presets"
        const val CURRENT_VERSION: Int = 1
    }
}

sealed interface PresetDecodeResult {
    data class Success(val presets: List<CameraPreset>) : PresetDecodeResult
    data class Failure(val message: String) : PresetDecodeResult
}

/** Pure-Kotlin JSON codec, shared by DataStore persistence and file import/export. */
object PresetCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
        classDiscriminator = "type"
    }

    fun encode(presets: List<CameraPreset>): String = json.encodeToString(PresetBundle.serializer(), PresetBundle(presets = presets))

    fun encodePreset(preset: CameraPreset): String = json.encodeToString(CameraPreset.serializer(), preset)

    fun decodePreset(text: String): CameraPreset? = try {
        json.decodeFromString(CameraPreset.serializer(), text)
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    fun decode(text: String): PresetDecodeResult {
        val bundle = try {
            json.decodeFromString(PresetBundle.serializer(), text)
        } catch (e: SerializationException) {
            return PresetDecodeResult.Failure("Not a PresetCam preset file: ${e.message.orEmpty()}")
        } catch (e: IllegalArgumentException) {
            return PresetDecodeResult.Failure("Invalid preset data: ${e.message.orEmpty()}")
        }
        if (bundle.format != PresetBundle.FORMAT_ID) {
            return PresetDecodeResult.Failure("Unknown format '${bundle.format}'")
        }
        if (bundle.version > PresetBundle.CURRENT_VERSION) {
            return PresetDecodeResult.Failure(
                "Preset file version ${bundle.version} is newer than this app supports (${PresetBundle.CURRENT_VERSION})",
            )
        }
        val invalid = bundle.presets.firstOrNull { it.id.isBlank() || it.name.isBlank() }
        if (invalid != null) return PresetDecodeResult.Failure("Every preset needs a non-empty id and name")
        return PresetDecodeResult.Success(bundle.presets)
    }
}
