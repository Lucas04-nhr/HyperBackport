// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.local.esimh4ui.MiuixCard
import io.github.local.esimh4ui.ThemedActivity
import io.github.local.esimh4ui.UiKit
import io.github.local.esimh4ui.VersionedDropdownPreference
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The glass of the toolbox sidebar: where its parameters come from, and the custom ones. */
class GlassActivity : ThemedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiKit.applyEdgeToEdge(this, palette)
        val app = application as App
        setThemedContent { GlassPage(this, app) }
    }
}

/** One adjustable value of the glass, as the page shows it. */
private class GlassValue(
    val title: Int,
    val range: IntRange,
    val default: Int,
    val read: (SoftGlassSettings) -> Int,
    val changed: (SoftGlassSettings, Int) -> SoftGlassSettings,
)

private val glassValues = listOf(
    GlassValue(R.string.glass_refraction_blur, 0..200, 100, { it.refractionBlur }, { glass, value -> glass.copy(refractionBlur = value) }),
) + softGlassParameters.map { parameter ->
    GlassValue(
        parameter.title, parameter.adjustmentRange, parameter.default,
        { it.adjustments[parameter.key] ?: parameter.default },
        { glass, value -> glass.copy(adjustments = glass.adjustments + (parameter.key to value)) },
    )
}

@Composable
private fun GlassPage(activity: GlassActivity, app: App) {
    var editedIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val settings = app.settings
    val custom = settings.glassSource == SidebarGlassSource.CUSTOM
    fun change(value: GlassValue, number: Int) {
        app.update(app.settings.copy(glass = value.changed(app.settings.glass, number)))
    }

    val backdrop = rememberLayerBackdrop()
    ActivityPage(activity, stringResource(R.string.glass_title), backdrop) {
        item(key = "source") {
            val hint = when (settings.glassSource) {
                SidebarGlassSource.CUSTOM -> R.string.glass_source_custom_hint
                SidebarGlassSource.HYPERLIGHT -> R.string.glass_source_hyperlight_hint
                SidebarGlassSource.SYSTEM -> R.string.glass_source_system_hint
            }
            MiuixCard(modifier = Modifier.padding(top = 8.dp)) {
                VersionedDropdownPreference(
                    title = stringResource(R.string.glass_source),
                    items = listOf(
                        stringResource(R.string.glass_source_custom),
                        stringResource(R.string.glass_source_hyperlight),
                        stringResource(R.string.glass_source_system),
                    ),
                    selectedIndex = settings.glassSource.ordinal,
                    backdrop = backdrop,
                    onSelectedIndexChange = { app.update(app.settings.copy(glassSource = SidebarGlassSource.entries[it])) },
                )
            }
            // Below the card, in line with the text inside it
            Text(
                text = stringResource(hint),
                modifier = Modifier.padding(start = 28.dp, end = 28.dp, bottom = 12.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
            )
        }
        if (custom) {
            item(key = "presets") {
                MiuixCard {
                    ArrowPreference(
                        title = stringResource(R.string.presets_title),
                        summary = stringResource(R.string.presets_summary),
                        onClick = { activity.startActivity(Intent(activity, PresetsActivity::class.java)) },
                    )
                    ArrowPreference(title = stringResource(R.string.glass_reset), onClick = { confirmReset = true })
                }
            }
            item(key = "parametersTitle") { SmallTitle(text = stringResource(R.string.glass_parameters)) }
            item(key = "parameters") {
                MiuixCard {
                    glassValues.forEachIndexed { index, value ->
                        GlassSlider(value, value.read(settings.glass), onEdit = { editedIndex = index }) { change(value, it) }
                    }
                }
            }
        }
    }

    ValueDialog(
        value = editedIndex?.let(glassValues::get),
        current = { it.read(app.settings.glass) },
        onDismiss = { editedIndex = null },
        onChange = { value, number ->
            change(value, number)
            editedIndex = null
        },
    )
    AppDialog(
        show = confirmReset,
        title = stringResource(R.string.glass_reset),
        summary = stringResource(R.string.glass_reset_text),
        onDismiss = { confirmReset = false },
        onConfirm = {
            confirmReset = false
            app.update(app.settings.copy(glass = app.settings.glass.withSidebarValues(app.settings.glass.resetParameters())))
        },
    )
}

/** Stores the value when the finger leaves the slider. A tap on the title opens the dialog to type it. */
@Composable
private fun GlassSlider(value: GlassValue, stored: Int, onEdit: () -> Unit, onChange: (Int) -> Unit) {
    val scale = remember(value) { SliderScale(value.range, value.default) }
    var position by remember(stored) { mutableFloatStateOf(scale.position(stored)) }
    SliderPreference(
        title = stringResource(value.title),
        value = position,
        onValueChange = { position = it },
        onValueChangeFinished = { onChange(scale.value(position)) },
        valueText = "${scale.value(position)}%",
        onClick = onEdit,
    )
}

@Composable
private fun ValueDialog(value: GlassValue?, current: (GlassValue) -> Int, onDismiss: () -> Unit, onChange: (GlassValue, Int) -> Unit) {
    val shown = rememberLast(value) ?: return
    var text by rememberSaveable(value != null, shown.title) { mutableStateOf(current(shown).toString()) }
    val number = text.trim().toIntOrNull()?.takeIf { it in shown.range }
    AppDialog(
        show = value != null,
        title = stringResource(shown.title),
        summary = stringResource(R.string.glass_value_range, shown.range.first, shown.range.last),
        onDismiss = onDismiss,
        onConfirm = { if (number != null) onChange(shown, number) },
        confirmEnabled = number != null,
        dismissText = stringResource(R.string.glass_value_default),
        onDismissButton = { onChange(shown, shown.default) },
    ) {
        TextField(
            value = text,
            onValueChange = { text = it.take(5) },
            singleLine = true,
            // Number keyboards may have no minus sign
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (number != null) onChange(shown, number) }),
        )
    }
}
