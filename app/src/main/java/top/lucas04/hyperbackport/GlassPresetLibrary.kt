// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.SharedPreferences

private const val KEY_PRESETS = "soft_glass_custom_presets_v1"
private const val KEY_APPLIED = "soft_glass_applied_preset_v1"

/** The presets of the user, and the id of the preset that was applied last. */
internal data class GlassPresetLibrary(val users: List<SoftGlassPreset>, val appliedId: String?) {
    /** The preset that was applied last, if it still exists. */
    val applied get() = (builtInSoftGlassPresets + users).firstOrNull { it.id == appliedId }

    /** Adds [preset], or replaces the one with the same id. */
    fun save(preset: SoftGlassPreset): GlassPresetLibrary {
        require(!preset.builtIn && preset.name.isNotBlank() && preset.name.length <= SoftGlassPresetCodec.MAX_NAME_LENGTH)
        val next = if (users.any { it.id == preset.id }) users.map { if (it.id == preset.id) preset else it } else users + preset
        require(next.size <= MAX_USERS)
        return copy(users = next)
    }

    fun delete(id: String) = GlassPresetLibrary(users.filterNot { it.id == id }, appliedId.takeUnless { it == id })

    fun write(prefs: SharedPreferences) = prefs.edit()
        .putString(KEY_PRESETS, SoftGlassPresetCodec.encodeLibrary(users))
        .putString(KEY_APPLIED, appliedId)
        .apply()

    companion object {
        const val MAX_USERS = 100

        fun read(prefs: SharedPreferences) = GlassPresetLibrary(
            SoftGlassPresetCodec.decodeLibrary(prefs.getString(KEY_PRESETS, null) ?: "[]"),
            prefs.getString(KEY_APPLIED, null),
        )
    }
}
