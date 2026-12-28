// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackportSettingsTest {
    private val everything = BackportSettings(
        volume = true, hideEntry = false, stacked = true, recorder = true, hideMobileActivity = true,
        hideVowifi = true,
        glass = SoftGlassSettings(
            enabled = true, refractionBlur = 137,
            adjustments = softGlassParameters.withIndex().associate { (index, parameter) -> parameter.key to 10 + index },
        ),
    )

    @Test
    fun emptyPreferencesGiveTheDefaults() {
        assertEquals(BackportSettings(), readSettings(FakePreferences()))
    }

    @Test
    fun everySourceSurvivesARoundTrip() {
        val prefs = FakePreferences()
        for (source in SidebarGlassSource.entries) {
            val settings = everything.copy(glassSource = source)
            settings.writeTo(prefs)
            assertEquals(settings, readSettings(prefs))
            // The hooks read the same keys
            assertEquals(24, prefs.values.size)
        }
    }

    @Test
    fun localValuesWinOverTheFallback() {
        val local = FakePreferences(mutableMapOf(KEY_STACKED_MOBILE_SIGNAL_ENABLED to false, SIDEBAR_PREFIX + "hyperlight" to true))
        val remote = FakePreferences()
        everything.copy(glassSource = SidebarGlassSource.SYSTEM).writeTo(remote)
        val expected = everything.copy(stacked = false, glassSource = SidebarGlassSource.HYPERLIGHT)
        assertEquals(expected, readSettings(local, remote))
    }

    @Test
    fun valuesOutOfRangeAreLimited() {
        val prefs = FakePreferences(mutableMapOf(SIDEBAR_PREFIX + "refraction_blur" to 500, SIDEBAR_PREFIX + "edge" to -900))
        val glass = readSettings(prefs).glass
        assertEquals(200, glass.refractionBlur)
        assertEquals(-100, glass.adjustments["edge"])
    }

    @Test
    fun knowsWhichAppsTheFeaturesNeed() {
        assertTrue(BackportSettings().requiredApps.isEmpty())
        assertEquals(
            setOf(ScopeApplication.SYSTEM_UI, ScopeApplication.SOUND_EFFECT),
            BackportSettings(volume = true, hideEntry = true).requiredApps,
        )
        assertEquals(setOf(ScopeApplication.SYSTEM_UI), BackportSettings(volume = true, hideEntry = false).requiredApps)
    }

    @Test
    fun hyperLightIsUsedOnlyWhileTheGlassIsOn() {
        val settings = everything.copy(glassSource = SidebarGlassSource.HYPERLIGHT)
        assertTrue(settings.usesHyperLight)
        assertFalse(Feature.SIDEBAR_GLASS.switched(settings, false).usesHyperLight)
    }
}
