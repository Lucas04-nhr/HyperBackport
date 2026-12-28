// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import androidx.annotation.StringRes
import kotlin.math.roundToInt

private const val EDGE_FEATHER = "edge_feather"

/** One value of the glass recipe that can be adjusted, in percent of the value of the system. */
internal data class SoftGlassParameter(
    val key: String,
    @StringRes val title: Int,
    val slot: Int,
    val bounds: ClosedFloatingPointRange<Float>,
    val adjustmentRange: IntRange = -100..200,
    val default: Int = 0,
)

internal val softGlassParameters = listOf(
    SoftGlassParameter("luminance", R.string.glass_luminance, 4, 0f..2f),
    SoftGlassParameter("saturation", R.string.glass_saturation, 5, 0f..3f),
    SoftGlassParameter("brightness", R.string.glass_brightness, 6, -1f..1f),
    SoftGlassParameter("alpha", R.string.glass_alpha, 14, 0f..2f),
    SoftGlassParameter("refraction", R.string.glass_refraction, 32, 1f..5f),
    SoftGlassParameter("thickness", R.string.glass_thickness, 21, 0f..120f),
    SoftGlassParameter("background_saturation", R.string.glass_background_saturation, 33, 0f..3f),
    SoftGlassParameter("background_brightness", R.string.glass_background_brightness, 34, -1f..1f),
    SoftGlassParameter("burn", R.string.glass_burn, 35, 0f..1f),
    SoftGlassParameter("edge", R.string.glass_edge, 19, 0f..100f),
    // A higher value lowers the reflection strength in the recipe
    SoftGlassParameter(EDGE_FEATHER, R.string.glass_edge_feather, 24, 0f..2f, -200..100),
    SoftGlassParameter("reflection_offset", R.string.glass_reflection_offset, 22, 0f..1000f),
    SoftGlassParameter("light", R.string.glass_light, 28, 0f..2f),
    SoftGlassParameter("darker", R.string.glass_darker, 7, 0f..1f, default = -100),
)

/** The background values are not used by the sidebar, but kept because presets contain them. */
internal data class SoftGlassSettings(
    val enabled: Boolean = false,
    val refractionBlur: Int = 100,
    val backgroundBlur: Int = 100,
    val backgroundScale: Int = 100,
    val backgroundOpacity: Int = 100,
    val adjustments: Map<String, Int> = emptyMap(),
) {
    fun normalized() = copy(
        refractionBlur = refractionBlur.coerceIn(0, 200),
        backgroundBlur = backgroundBlur.coerceIn(0, 200),
        backgroundScale = backgroundScale.coerceIn(0, 200),
        backgroundOpacity = backgroundOpacity.coerceIn(0, 200),
        adjustments = softGlassParameters.associate { it.key to (adjustments[it.key] ?: 0).coerceIn(it.adjustmentRange) },
    )

    fun resetParameters() = SoftGlassSettings(enabled, adjustments = softGlassParameters.associate { it.key to it.default })

    /** Takes over the values that the sidebar uses and keeps the background ones. */
    fun withSidebarValues(other: SoftGlassSettings) =
        copy(refractionBlur = other.refractionBlur, adjustments = other.adjustments).normalized()

    fun matchesSidebar(other: SoftGlassSettings) =
        refractionBlur == other.refractionBlur && adjustments == other.adjustments
}

internal fun hasSoftGlassRecipe(params: FloatArray): Boolean =
    params.size >= 42 && params.all { it.isFinite() } && params.any { it != 0f }

internal fun tuneSoftGlass(original: FloatArray, settings: SoftGlassSettings): FloatArray {
    if (!settings.enabled || !hasSoftGlassRecipe(original)) return original
    val tuned = original.copyOf()
    for (parameter in softGlassParameters) {
        val selected = (settings.adjustments[parameter.key] ?: 0).coerceIn(parameter.adjustmentRange)
        if (selected == 0) continue
        val delta = (if (parameter.key == EDGE_FEATHER) -selected else selected) / 100f
        val base = original[parameter.slot]
        // A share of zero is always zero, so add the adjustment there
        tuned[parameter.slot] = (if (base == 0f) delta else base * (1f + delta)).coerceIn(parameter.bounds)
    }
    return tuned
}

/** Keeps the last result, because the system sets the same recipe again on every frame of an animation. */
internal class SoftGlassRecipeCache {
    private var input: FloatArray? = null
    private var settings: SoftGlassSettings? = null
    private var output = FloatArray(0)

    fun tune(recipe: FloatArray, current: SoftGlassSettings): FloatArray {
        if (settings !== current || input?.contentEquals(recipe) != true) {
            input = recipe.copyOf()
            settings = current
            output = tuneSoftGlass(recipe, current)
        }
        return output
    }
}

internal fun softGlassBlur(radius: Int, percent: Int): Int =
    if (percent == 100 || radius == 0) radius
    else (radius * percent.coerceIn(0, 200) / 100f).roundToInt().coerceIn(0, 500)

/** Old presets had two values, reflection strength and feather, where there is now one. */
internal fun migrateSoftGlassFeather(reflection: Int, oldFeather: Int = 0): Int {
    val reflectionScale = 1f + reflection.coerceIn(-100, 200) / 100f
    val feather = oldFeather.coerceIn(-100, 200) / 100f
    val featherScale = if (feather > 0) 1f / (1f + feather) else 1f - feather
    return ((1f - reflectionScale * featherScale) * 100f).roundToInt().coerceIn(-200, 100)
}

/** The position of a value on its slider, from 0 to 1. Puts the default in the middle, unless it is at an end. */
internal class SliderScale(private val range: IntRange, default: Int) {
    private val center = if (default == range.first || default == range.last) range.last else default
    private val centerPosition = if (center == range.last) 1f else 0.5f

    fun position(value: Int): Float =
        if (value <= center) centerPosition * (value - range.first) / (center - range.first)
        else centerPosition + (1f - centerPosition) * (value - center) / (range.last - center)

    fun value(position: Float): Int = when {
        position <= centerPosition -> range.first + position / centerPosition * (center - range.first)
        else -> center + (position - centerPosition) / (1f - centerPosition) * (range.last - center)
    }.roundToInt().coerceIn(range)
}
