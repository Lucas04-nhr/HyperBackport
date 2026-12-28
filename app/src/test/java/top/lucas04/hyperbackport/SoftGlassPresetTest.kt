// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftGlassPresetTest {
    private fun json(preset: SoftGlassPreset) = JSONObject(SoftGlassPresetCodec.encode(preset))

    private fun assertRejected(json: JSONObject) {
        assertThrows(Exception::class.java) { SoftGlassPresetCodec.decode(json.toString()) }
    }

    @Test
    fun builtInPresetsKeepTheirValues() {
        assertEquals(listOf("澄光", "薄纱", "浮影", "朦光", "凝雾", "云隐"), builtInSoftGlassPresets.map { it.name })
        assertEquals(listOf(13, 22, 44, 55, 115, 117), builtInSoftGlassPresets.map { it.settings.refractionBlur })
        assertTrue(builtInSoftGlassPresets.all { it.builtIn })
    }

    @Test
    fun presetsSurviveJsonAndQrCodes() {
        for (preset in builtInSoftGlassPresets) {
            val payload = SoftGlassPresetCodec.encode(preset)
            // The format of HyperChanger
            val root = JSONObject(payload)
            assertEquals("HyperChangerSoftGlassPreset", root.getString("type"))
            assertEquals(5, root.getInt("version"))
            assertEquals(15, root.getJSONObject("glass").length())

            val size = 768
            val matrix = QrPresetCodec.encode(payload, size)
            val pixels = IntArray(size * size) { if (matrix[it % size, it / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
            assertEquals(payload, QrPresetCodec.decode(size, size, pixels))

            val copy = SoftGlassPresetCodec.decode(payload)
            assertEquals(preset.name, copy.name)
            assertEquals(preset.settings, copy.settings)
            assertFalse(copy.builtIn)
        }
    }

    @Test
    fun applyingAPresetKeepsTheRest() {
        val preset = builtInSoftGlassPresets[1].settings
        val applied = SoftGlassSettings(enabled = true, backgroundBlur = 99).withSidebarValues(preset)
        assertTrue(applied.enabled)
        assertEquals(99, applied.backgroundBlur)
        assertTrue(applied.matchesSidebar(preset))
    }

    @Test
    fun readsOldVersions() {
        for (version in 1..4) {
            val root = json(builtInSoftGlassPresets[1]).put("version", version)
            val glass = root.getJSONObject("glass").put("reflection", -30)
            if (version < 4) {
                root.put("scope", "all").getJSONObject("background").put("darkening", 100)
            }
            if (version < 3) glass.remove("edge_feather")
            if (version < 2) glass.remove("refraction_blur")
            val settings = SoftGlassPresetCodec.decode(root.toString()).settings
            assertEquals(if (version == 1) 29 else 22, settings.refractionBlur)
            assertEquals(if (version == 4) 60 else 30, settings.adjustments["edge_feather"])
        }
    }

    @Test
    fun rejectsInvalidPresets() {
        val preset = builtInSoftGlassPresets[0]
        assertRejected(json(preset).put("version", 6))
        assertRejected(json(preset).put("type", "wrong"))
        assertRejected(json(preset).put("name", "  "))
        assertRejected(json(preset).put("extra", 1))
        assertRejected(json(preset).apply { getJSONObject("glass").put("refraction_blur", 201) })
        assertThrows(Exception::class.java) { SoftGlassPresetCodec.decode("x".repeat(16385)) }
    }

    @Test
    fun theLibraryIsStored() {
        val prefs = FakePreferences()
        val preset = SoftGlassPreset("自定义 ☁", builtInSoftGlassPresets[2].settings)
        val library = GlassPresetLibrary.read(prefs).save(preset).copy(appliedId = preset.id)
        library.write(prefs)
        assertEquals(library, GlassPresetLibrary.read(prefs))
        assertEquals(preset, library.applied)

        val renamed = library.save(preset.copy(name = "New"))
        assertEquals(listOf("New"), renamed.users.map { it.name })
        val deleted = renamed.delete(preset.id)
        assertTrue(deleted.users.isEmpty())
        assertNull(deleted.appliedId)
        assertThrows(IllegalArgumentException::class.java) { deleted.save(builtInSoftGlassPresets[0]) }
    }

    @Test
    fun theLibraryIsLimited() {
        val full = (1..GlassPresetLibrary.MAX_USERS).fold(GlassPresetLibrary(emptyList(), null)) { library, number ->
            library.save(SoftGlassPreset("$number", SoftGlassSettings()))
        }
        assertThrows(IllegalArgumentException::class.java) { full.save(SoftGlassPreset("more", SoftGlassSettings())) }
    }
}
