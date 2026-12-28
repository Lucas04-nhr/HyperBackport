// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RequiredVersionTest {
    private val both = BackportSettings(recorder = true, glass = SoftGlassSettings(enabled = true, refractionBlur = 147).normalized())

    @Test
    fun acceptsTheMinimumAndEverythingAbove() {
        for (required in RequiredVersion.entries) {
            val minimum = required.minimum
            assertTrue(required.isSupported(minimum))
            assertTrue(required.isSupported(AppVersion("99.0", minimum.code + 1)))
            assertTrue(required.isSupported(AppVersion(minimum.name + ".1", minimum.code)))
            assertFalse(required.isSupported(AppVersion(minimum.name, minimum.code - 1)))
            assertFalse(required.isSupported(null))
        }
    }

    @Test
    fun turnsOffOnlyTheFeatureWithTheOldApp() {
        for (target in RequiredVersion.entries) {
            for (old in listOf(null, target.minimum.copy(code = target.minimum.code - 1))) {
                val issues = mutableListOf<VersionIssue>()
                val value = both.withSupportedFeatures(null, { if (it == target) old else it.minimum }, issues::add)
                assertEquals(listOf(VersionIssue(target, old)), issues)
                assertEquals(target.feature.switched(both, false), value)
            }
        }
    }

    @Test
    fun newerAppsKeepTheFeaturesOnWithoutAnIssue() {
        val value = both.withSupportedFeatures(null, { it.minimum.copy(code = it.minimum.code + 1000) }) { throw AssertionError(it) }
        assertEquals(both, value)
    }

    @Test
    fun checksOnlyFeaturesThatAreBeingTurnedOn() {
        for (next in listOf(both, BackportSettings())) {
            assertSame(next, next.withSupportedFeatures(both, { throw AssertionError(it) }) { throw AssertionError(it) })
        }
    }
}
