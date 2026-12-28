// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.SharedPreferences

internal const val REMOTE_PREFERENCE_GROUP = "hyper_system_ui_hook"
internal const val KEY_STACKED_MOBILE_SIGNAL_ENABLED = "stacked_mobile_signal_enabled"
internal const val KEY_HIDE_MOBILE_ACTIVITY = "hide_mobile_activity"
internal const val KEY_HIDE_VOWIFI = "hide_vowifi"
internal const val KEY_OS4100_SCREEN_RECORDER_ISLAND = "os4100_screen_recorder_island_v1"
internal const val KEY_OS4100_MULTI_APP_VOLUME_OPT = "os4100_multi_app_volume_opt_v1"
internal const val KEY_OS4100_HIDE_VOLUME_ENTRY = "os4100_hide_volume_entry_v1"
internal const val KEY_SIDEBAR_TOOLBOX_GLASS = "sidebar_toolbox_glass_v1_enabled"

internal const val SIDEBAR_PREFIX = "sidebar_glass_v1_"
private const val KEY_REFRACTION_BLUR = SIDEBAR_PREFIX + "refraction_blur"
private const val KEY_SOURCE_HYPERLIGHT = SIDEBAR_PREFIX + "hyperlight"
private const val KEY_SOURCE_SYSTEM = SIDEBAR_PREFIX + "system_default"

/** Where the glass parameters of the toolbox sidebar come from. */
internal enum class SidebarGlassSource { CUSTOM, HYPERLIGHT, SYSTEM }

internal data class BackportSettings(
    val volume: Boolean = false,
    val hideEntry: Boolean = true,
    val stacked: Boolean = false,
    val recorder: Boolean = false,
    val glassSource: SidebarGlassSource = SidebarGlassSource.CUSTOM,
    val glass: SoftGlassSettings = SoftGlassSettings().resetParameters(),
    val hideMobileActivity: Boolean = false,
    val hideVowifi: Boolean = false,
) {
    val usesHyperLight get() = glass.enabled && glassSource == SidebarGlassSource.HYPERLIGHT

    /** The apps that the enabled features hook. */
    val requiredApps: Set<ScopeApplication>
        get() = buildSet {
            Feature.entries.filter { it.isOn(this@BackportSettings) }.forEach { addAll(it.apps) }
            if (volume && hideEntry) add(ScopeApplication.SOUND_EFFECT)
        }
}

/** A feature that can be turned on, and the apps it hooks. */
internal enum class Feature(
    val key: String,
    val apps: Set<ScopeApplication>,
    val isOn: (BackportSettings) -> Boolean,
    val switched: (BackportSettings, Boolean) -> BackportSettings,
) {
    VOLUME(
        KEY_OS4100_MULTI_APP_VOLUME_OPT, setOf(ScopeApplication.SYSTEM_UI),
        { it.volume }, { settings, on -> settings.copy(volume = on) },
    ),
    STACKED_SIGNAL(
        KEY_STACKED_MOBILE_SIGNAL_ENABLED, setOf(ScopeApplication.SYSTEM_UI, ScopeApplication.SETTINGS),
        { it.stacked }, { settings, on -> settings.copy(stacked = on) },
    ),
    HIDE_MOBILE_ACTIVITY(
        KEY_HIDE_MOBILE_ACTIVITY, setOf(ScopeApplication.SYSTEM_UI),
        { it.hideMobileActivity }, { settings, on -> settings.copy(hideMobileActivity = on) },
    ),
    HIDE_VOWIFI(
        KEY_HIDE_VOWIFI, setOf(ScopeApplication.SYSTEM_UI),
        { it.hideVowifi }, { settings, on -> settings.copy(hideVowifi = on) },
    ),
    RECORDER_ISLAND(
        KEY_OS4100_SCREEN_RECORDER_ISLAND, setOf(ScopeApplication.SCREEN_RECORDER, ScopeApplication.SYSTEM_UI),
        { it.recorder }, { settings, on -> settings.copy(recorder = on) },
    ),
    SIDEBAR_GLASS(
        KEY_SIDEBAR_TOOLBOX_GLASS, setOf(ScopeApplication.SECURITY_CENTER),
        { it.glass.enabled }, { settings, on -> settings.copy(glass = settings.glass.copy(enabled = on)) },
    ),
}

// The edge feather was stored with the opposite sign before, so it has a new key
private val SoftGlassParameter.storageKey
    get() = SIDEBAR_PREFIX + if (key == "edge_feather") "edge_feather_inverse" else key

/** Reads each value from [prefs], or from [fallback] when it is missing there. */
internal fun readSettings(prefs: SharedPreferences, fallback: SharedPreferences = prefs): BackportSettings {
    fun source(key: String) = if (prefs.contains(key)) prefs else fallback
    fun flag(key: String, default: Boolean = false) = source(key).getBoolean(key, default)
    return BackportSettings(
        volume = flag(KEY_OS4100_MULTI_APP_VOLUME_OPT),
        hideEntry = flag(KEY_OS4100_HIDE_VOLUME_ENTRY, true),
        stacked = flag(KEY_STACKED_MOBILE_SIGNAL_ENABLED),
        recorder = flag(KEY_OS4100_SCREEN_RECORDER_ISLAND),
        glassSource = readGlassSource(prefs, fallback),
        glass = SoftGlassSettings(
            enabled = flag(KEY_SIDEBAR_TOOLBOX_GLASS),
            refractionBlur = source(KEY_REFRACTION_BLUR).getInt(KEY_REFRACTION_BLUR, 100),
            adjustments = softGlassParameters.associate {
                it.key to source(it.storageKey).getInt(it.storageKey, it.default)
            },
        ).normalized(),
        hideMobileActivity = flag(KEY_HIDE_MOBILE_ACTIVITY),
        hideVowifi = flag(KEY_HIDE_VOWIFI),
    )
}

private fun readGlassSource(local: SharedPreferences, fallback: SharedPreferences): SidebarGlassSource {
    // The two flags belong together, so read both from the same store
    val prefs = if (local.contains(KEY_SOURCE_SYSTEM) || local.contains(KEY_SOURCE_HYPERLIGHT)) local else fallback
    return when {
        prefs.getBoolean(KEY_SOURCE_SYSTEM, false) -> SidebarGlassSource.SYSTEM
        prefs.getBoolean(KEY_SOURCE_HYPERLIGHT, false) -> SidebarGlassSource.HYPERLIGHT
        else -> SidebarGlassSource.CUSTOM
    }
}

internal fun BackportSettings.writeTo(prefs: SharedPreferences): SharedPreferences.Editor = prefs.edit().apply {
    putBoolean(KEY_OS4100_MULTI_APP_VOLUME_OPT, volume)
    putBoolean(KEY_OS4100_HIDE_VOLUME_ENTRY, hideEntry)
    putBoolean(KEY_HIDE_MOBILE_ACTIVITY, hideMobileActivity)
    putBoolean(KEY_HIDE_VOWIFI, hideVowifi)
    putBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, stacked)
    putBoolean(KEY_OS4100_SCREEN_RECORDER_ISLAND, recorder)
    putBoolean(KEY_SIDEBAR_TOOLBOX_GLASS, glass.enabled)
    putBoolean(KEY_SOURCE_HYPERLIGHT, glassSource == SidebarGlassSource.HYPERLIGHT)
    putBoolean(KEY_SOURCE_SYSTEM, glassSource == SidebarGlassSource.SYSTEM)
    putInt(KEY_REFRACTION_BLUR, glass.refractionBlur)
    softGlassParameters.forEach { putInt(it.storageKey, glass.adjustments.getValue(it.key)) }
}
