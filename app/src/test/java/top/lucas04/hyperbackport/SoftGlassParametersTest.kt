// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class SoftGlassParametersTest {
    private val recipe = FloatArray(42) { 0.4f }.also { it[32] = 2f }

    @Test
    fun everyParameterChangesOnlyItsOwnSlot() {
        assertEquals(14, softGlassParameters.map { it.slot }.toSet().size)
        for (parameter in softGlassParameters) {
            for (adjustment in listOf(-1000, -20, 0, 30, 1000)) {
                val settings = SoftGlassSettings(enabled = true, adjustments = mapOf(parameter.key to adjustment)).normalized()
                val value = adjustment.coerceIn(parameter.adjustmentRange)
                assertEquals(value, settings.adjustments[parameter.key])
                val delta = if (parameter.key == "edge_feather") -value else value
                val expected = recipe.copyOf()
                expected[parameter.slot] = (recipe[parameter.slot] * (1f + delta / 100f)).coerceIn(parameter.bounds)
                assertArrayEquals(parameter.key, expected, tuneSoftGlass(recipe, settings), 0.0001f)
            }
        }
    }

    @Test
    fun leavesOtherRecipesAlone() {
        val changed = SoftGlassSettings(enabled = true, adjustments = mapOf("light" to 50)).normalized()
        assertSame(recipe, tuneSoftGlass(recipe, changed.copy(enabled = false)))
        assertFalse(hasSoftGlassRecipe(FloatArray(42)))
        assertFalse(hasSoftGlassRecipe(FloatArray(41) { 1f }))
        assertFalse(hasSoftGlassRecipe(recipe.copyOf().also { it[4] = Float.NaN }))
    }

    @Test
    fun theCacheNoticesChanges() {
        val cache = SoftGlassRecipeCache()
        val settings = SoftGlassSettings(enabled = true, adjustments = mapOf("light" to 50)).normalized()
        val first = cache.tune(recipe, settings)
        assertSame(first, cache.tune(recipe.copyOf(), settings))
        assertNotSame(first, cache.tune(recipe.copyOf().also { it[4] = 1f }, settings))
        assertEquals(0.4f, cache.tune(recipe, settings.resetParameters())[28], 0.0001f)
    }

    @Test
    fun scalesTheBlur() {
        assertEquals(0, softGlassBlur(80, 0))
        assertEquals(80, softGlassBlur(80, 100))
        assertEquals(160, softGlassBlur(80, 200))
        assertEquals(160, softGlassBlur(80, 350))
        assertEquals(0, softGlassBlur(0, 200))
    }

    @Test
    fun slidersReachEveryValue() {
        for (parameter in softGlassParameters) {
            val range = parameter.adjustmentRange
            val scale = SliderScale(range, parameter.default)
            assertEquals(0f, scale.position(range.first), 0f)
            assertEquals(1f, scale.position(range.last), 0f)
            for (value in range) assertEquals(value, scale.value(scale.position(value)))
        }
        assertEquals(0.5f, SliderScale(0..200, 100).position(100), 0f)
        assertEquals(0.5f, SliderScale(-200..100, 0).position(0), 0f)
    }
}
