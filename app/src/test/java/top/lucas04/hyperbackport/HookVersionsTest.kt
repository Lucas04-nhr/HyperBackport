// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HookVersionsTest {
    private val versions = HookVersions(FakePreferences())

    @Test
    fun comparesTheHooksOfTwoVersions() {
        versions.record(1003, "a")
        versions.record(1004, "a")
        versions.record(1005, "b")
        assertTrue(versions.hasSameHooks(1003, "a"))
        assertFalse(versions.hasSameHooks(1003, "b"))
        assertTrue(versions.hasSameHooks(1005, "b"))
    }

    @Test
    fun unknownVersionsCountAsDifferent() = assertFalse(versions.hasSameHooks(1002, "a"))

    @Test
    fun buildsThatShareANumberCountAsDifferent() {
        versions.record(1003, "a")
        versions.record(1003, "a")
        assertTrue(versions.hasSameHooks(1003, "a"))
        versions.record(1003, "b")
        assertFalse(versions.hasSameHooks(1003, "a"))
        assertFalse(versions.hasSameHooks(1003, "b"))
    }
}
