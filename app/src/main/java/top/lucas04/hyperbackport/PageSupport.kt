// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.local.esimh4ui.AppMiuixTheme
import io.github.local.esimh4ui.MiuixPage
import io.github.local.esimh4ui.ThemeConfig
import io.github.local.esimh4ui.ThemedActivity
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.window.WindowDialog

internal fun ThemedActivity.setThemedContent(content: @Composable () -> Unit) = setContent {
    val controller = remember {
        ThemeController(if (ThemeConfig.dynamicColor) ColorSchemeMode.MonetSystem else ColorSchemeMode.System)
    }
    AppMiuixTheme(controller = controller) { content() }
}

/** A page that fills an activity of its own. */
@Composable
internal fun ActivityPage(
    activity: ThemedActivity,
    title: String,
    backdrop: LayerBackdrop = rememberLayerBackdrop(),
    content: LazyListScope.() -> Unit,
) = MiuixPage(
    title = title,
    onBack = { activity.finish() },
    bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    backdrop = backdrop,
    content = content,
)

/** A dialog with one or two buttons. Without [dismissText] there is only the one to confirm. */
@Composable
internal fun AppDialog(
    show: Boolean,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    summary: String? = null,
    confirmText: String = stringResource(android.R.string.ok),
    confirmEnabled: Boolean = true,
    dismissText: String? = stringResource(android.R.string.cancel),
    onDismissButton: () -> Unit = onDismiss,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    WindowDialog(show = show, title = title, summary = summary, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            content()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (dismissText != null) {
                    TextButton(text = dismissText, onClick = onDismissButton, modifier = Modifier.weight(1f))
                }
                TextButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    enabled = confirmEnabled,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

/** The last value that was not null, so that a dialog keeps its text while it disappears. */
@Composable
internal fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}
