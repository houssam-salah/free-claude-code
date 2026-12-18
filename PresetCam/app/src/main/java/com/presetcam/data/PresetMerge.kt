package com.presetcam.data

import com.presetcam.domain.CameraPreset

/**
 * Stored presets hold user presets plus edited copies of built-ins (same id). Built-ins keep
 * their position; an edited built-in replaces the default, and "delete" on one resets it.
 */
object PresetMerge {
    fun merge(builtIns: List<CameraPreset>, stored: List<CameraPreset>): List<CameraPreset> {
        val storedById = stored.associateBy { it.id }
        val builtInIds = builtIns.map { it.id }.toSet()
        val mergedBuiltIns = builtIns.map { default -> storedById[default.id]?.copy(builtIn = true) ?: default }
        val custom = stored.filter { it.id !in builtInIds }.map { it.copy(builtIn = false) }
        return mergedBuiltIns + custom
    }
}
