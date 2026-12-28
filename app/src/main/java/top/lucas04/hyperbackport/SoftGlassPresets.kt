// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** [label] is the translated name of a built-in preset. Exported files contain [name]. */
internal data class SoftGlassPreset(
    val name: String,
    val settings: SoftGlassSettings,
    val id: String = UUID.randomUUID().toString(),
    @StringRes val label: Int? = null,
) {
    val builtIn get() = label != null
}

/** Reads and writes presets in the format of HyperChanger, so that both apps can exchange them. */
internal object SoftGlassPresetCodec {
    const val MAX_PAYLOAD_LENGTH = 16384
    const val MAX_NAME_LENGTH = 40
    private const val TYPE = "HyperChangerSoftGlassPreset"
    private const val VERSION = 5
    private val PERCENT = 0..200
    private val OLD_RANGE = -100..200

    fun encode(preset: SoftGlassPreset): String = toJson(preset).toString()

    private fun toJson(preset: SoftGlassPreset): JSONObject {
        val settings = preset.settings.normalized()
        val glass = JSONObject(settings.adjustments).put("refraction_blur", settings.refractionBlur)
        val background = JSONObject()
            .put("blur", settings.backgroundBlur)
            .put("scale", settings.backgroundScale)
            .put("opacity", settings.backgroundOpacity)
        return JSONObject()
            .put("type", TYPE)
            .put("version", VERSION)
            .put("name", preset.name.trim().take(MAX_NAME_LENGTH))
            .put("glass", glass)
            .put("background", background)
    }

    /** Throws when [payload] is not a valid preset. */
    fun decode(payload: String): SoftGlassPreset {
        require(payload.length <= MAX_PAYLOAD_LENGTH)
        val root = JSONObject(payload)
        require(root.get("type") == TYPE)
        val version = root.integer("version", 1..VERSION)
        root.requireKeys(setOf("type", "version", "name", "glass", "background") + if (version < 4) setOf("scope") else emptySet())
        val name = (root.get("name") as? String)?.trim().orEmpty()
        require(name.length in 1..MAX_NAME_LENGTH)
        // Older presets may contain only one half. The other half gets the values of the system.
        val scope = if (version < 4) root.getString("scope") else "all"
        require(scope in setOf("all", "glass", "background"))
        val glass = if (scope != "background") root.getJSONObject("glass") else null
        val background = if (scope != "glass") root.getJSONObject("background") else null
        require(root.has("glass") == (glass != null) && root.has("background") == (background != null))
        if (background != null) {
            background.requireKeys(setOf("blur", "scale", "opacity") + if (version < 4) setOf("darkening") else emptySet())
            if (version < 4) background.integer("darkening", PERCENT)
        }
        val blur = background?.integer("blur", PERCENT) ?: 100
        val settings = SoftGlassSettings(
            adjustments = glass?.let { readAdjustments(it, version) }.orEmpty(),
            refractionBlur = when {
                glass == null -> 100
                version >= 2 -> glass.integer("refraction_blur", PERCENT)
                else -> blur
            },
            backgroundBlur = blur,
            backgroundScale = background?.integer("scale", PERCENT) ?: 100,
            backgroundOpacity = background?.integer("opacity", PERCENT) ?: 100,
        )
        return SoftGlassPreset(name, settings.normalized())
    }

    private fun readAdjustments(glass: JSONObject, version: Int): Map<String, Int> {
        glass.requireKeys(buildSet {
            softGlassParameters.mapTo(this) { it.key }
            if (version < 3) remove("edge_feather")
            if (version < 5) add("reflection")
            if (version >= 2) add("refraction_blur")
        })
        return softGlassParameters.associate {
            it.key to if (it.key == "edge_feather" && version < 5) {
                val feather = if (version >= 3) glass.integer(it.key, OLD_RANGE) else 0
                // Version 3 stored the feather, but did not use it
                migrateSoftGlassFeather(glass.integer("reflection", OLD_RANGE), if (version == 4) feather else 0)
            } else {
                glass.integer(it.key, it.adjustmentRange)
            }
        }
    }

    private fun JSONObject.requireKeys(allowed: Set<String>) = require(keys().asSequence().all { it in allowed })

    private fun JSONObject.integer(key: String, range: IntRange): Int {
        val value = (get(key) as? Number)?.toDouble()
        require(value != null && value == value.toInt().toDouble() && value.toInt() in range)
        return value.toInt()
    }

    fun encodeLibrary(presets: List<SoftGlassPreset>): String =
        JSONArray(presets.map { JSONObject().put("id", it.id).put("preset", toJson(it)) }).toString()

    /** Skips entries that cannot be read. */
    fun decodeLibrary(payload: String): List<SoftGlassPreset> {
        val entries = runCatching { JSONArray(payload) }.getOrNull() ?: return emptyList()
        return (0 until entries.length().coerceAtMost(GlassPresetLibrary.MAX_USERS)).mapNotNull { index ->
            runCatching {
                val entry = entries.getJSONObject(index)
                decode(entry.getJSONObject("preset").toString()).copy(id = entry.getString("id"))
            }.getOrNull()
        }
    }
}

/** From clear to blurred. */
internal val builtInSoftGlassPresets: List<SoftGlassPreset> = run {
    fun preset(
        id: String, name: String, @StringRes label: Int,
        blur: Int, backgroundBlur: Int, backgroundScale: Int, backgroundOpacity: Int,
        vararg adjustments: Pair<String, Int>,
    ) = SoftGlassPreset(
        name = name,
        settings = SoftGlassSettings(
            refractionBlur = blur,
            backgroundBlur = backgroundBlur,
            backgroundScale = backgroundScale,
            backgroundOpacity = backgroundOpacity,
            adjustments = mapOf("darker" to -100, *adjustments),
        ).normalized(),
        id = "builtin-custom-$id",
        label = label,
    )

    val clear = arrayOf("background_brightness" to -38, "edge" to 200, "edge_feather" to 75)
    val deep = arrayOf(
        "luminance" to -79, "saturation" to -20, "brightness" to 5, "thickness" to -16,
        "background_saturation" to 107, "background_brightness" to -59,
        "edge_feather" to 100, "reflection_offset" to 200, "light" to 31,
    )
    val misty = arrayOf(*deep, "alpha" to 4, "refraction" to 132, "burn" to 62, "edge" to 126)
    listOf(
        preset("a", "澄光", R.string.preset_a, 13, 12, 32, 53, *clear),
        preset("b", "薄纱", R.string.preset_b, 22, 29, 32, 53, *clear),
        preset("c", "浮影", R.string.preset_c, 44, 36, 0, 73, *deep, "alpha" to 110, "refraction" to 200, "burn" to 80, "edge" to 200),
        preset("d", "朦光", R.string.preset_d, 55, 28, 0, 73, *misty),
        preset("e", "凝雾", R.string.preset_e, 115, 81, 0, 73, *misty),
        preset("f", "云隐", R.string.preset_f, 117, 74, 32, 59, "background_brightness" to -51, "edge" to 48, "edge_feather" to 75),
    )
}
