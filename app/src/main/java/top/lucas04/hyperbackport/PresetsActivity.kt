// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.local.esimh4ui.MiuixCard
import io.github.local.esimh4ui.ThemedActivity
import io.github.local.esimh4ui.UiKit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet

/** Saves, applies and exchanges sets of glass parameters. */
class PresetsActivity : ThemedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiKit.applyEdgeToEdge(this, palette)
        val app = application as App
        setThemedContent { PresetsPage(this, app) }
    }
}

private enum class PresetDialog { SAVE_CURRENT, CONFIRM_NEW, SAVE_NEW, IMPORT, ACTIONS, RENAME, SAVE_COPY, EXPORT, QR_CODE, DELETE }

private const val EXPORT_NAME = "HyperBackport-glass-preset"
private const val MAX_IMAGE_SIZE = 2048

@Composable
private fun SoftGlassPreset.displayName() = label?.let { stringResource(it) } ?: name

@Composable
private fun PresetsPage(activity: PresetsActivity, app: App) {
    val scope = rememberCoroutineScope()
    val prefs = remember { app.getSharedPreferences("glass_presets", Context.MODE_PRIVATE) }
    var library by remember { mutableStateOf(GlassPresetLibrary.read(prefs)) }
    var dialog by rememberSaveable { mutableStateOf<PresetDialog?>(null) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = (builtInSoftGlassPresets + library.users).firstOrNull { it.id == selectedId }
    val applied = library.applied
    val current = app.settings.glass
    val close = { dialog = null }

    fun toast(@StringRes text: Int) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
    fun store(next: GlassPresetLibrary) {
        next.write(prefs)
        library = next
    }
    fun apply(preset: SoftGlassPreset, @StringRes message: Int) {
        store(library.copy(appliedId = preset.id))
        app.update(app.settings.copy(glass = app.settings.glass.withSidebarValues(preset.settings)))
        toast(message)
    }
    fun add(name: String, glass: SoftGlassSettings, @StringRes message: Int) {
        val preset = SoftGlassPreset(name.trim(), glass)
        store(library.save(preset))
        apply(preset, message)
    }
    /** Opens [next] if there is space for one more preset. */
    fun openToAdd(next: PresetDialog) {
        if (library.users.size < GlassPresetLibrary.MAX_USERS) dialog = next else toast(R.string.presets_full)
    }
    /** Runs [work], and shows [failure] when it throws. */
    fun attempt(@StringRes failure: Int, work: suspend () -> Unit) {
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(LOG_TAG, "preset action failed", e)
                toast(failure)
            }
        }
    }
    fun importFrom(uri: Uri?, read: (Uri) -> String) {
        if (uri != null) attempt(R.string.preset_import_failed) {
            val preset = withContext(Dispatchers.IO) { SoftGlassPresetCodec.decode(read(uri)) }
            add(preset.name, preset.settings, R.string.preset_imported)
        }
    }
    fun exportTo(uri: Uri?, format: PresetFormat) {
        if (uri != null && selected != null) attempt(R.string.preset_export_failed) {
            withContext(Dispatchers.IO) {
                checkNotNull(app.contentResolver.openOutputStream(uri)).use { format.write(SoftGlassPresetCodec.encode(selected), it) }
            }
            toast(R.string.preset_exported)
        }
    }
    fun share(preset: SoftGlassPreset, format: PresetFormat) = attempt(R.string.preset_share_failed) {
        val intent = withContext(Dispatchers.IO) { presetShareIntent(app, SoftGlassPresetCodec.encode(preset), format) }
        activity.startActivity(Intent.createChooser(intent, app.getString(R.string.preset_share)))
    }

    val importJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importFrom(it) { uri -> readText(app, uri) } }
    val importImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { importFrom(it) { uri -> readQrCode(app, uri) } }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PresetFormat.JSON.mimeType)) {
        exportTo(it, PresetFormat.JSON)
    }
    val exportImage = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PresetFormat.QR_CODE.mimeType)) {
        exportTo(it, PresetFormat.QR_CODE)
    }

    ActivityPage(activity, stringResource(R.string.presets_title)) {
        item(key = "actions") {
            MiuixCard(modifier = Modifier.padding(top = 8.dp)) {
                ArrowPreference(
                    title = stringResource(R.string.preset_save_current),
                    onClick = { openToAdd(PresetDialog.SAVE_CURRENT) },
                )
                ArrowPreference(
                    title = stringResource(R.string.preset_new),
                    onClick = {
                        val saved = applied?.settings ?: SoftGlassSettings().resetParameters()
                        openToAdd(if (current.matchesSidebar(saved)) PresetDialog.SAVE_NEW else PresetDialog.CONFIRM_NEW)
                    },
                )
                ArrowPreference(
                    title = stringResource(R.string.preset_import),
                    summary = stringResource(R.string.preset_import_summary),
                    onClick = { openToAdd(PresetDialog.IMPORT) },
                )
            }
        }
        listOf(R.string.presets_built_in to builtInSoftGlassPresets, R.string.presets_own to library.users).forEach { (title, presets) ->
            item(key = "title$title") { SmallTitle(text = stringResource(title)) }
            item(key = "presets$title") {
                MiuixCard {
                    if (presets.isEmpty()) Text(
                        text = stringResource(R.string.presets_empty),
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    presets.forEach { preset ->
                        ArrowPreference(
                            title = preset.displayName(),
                            summary = when {
                                preset.id != applied?.id -> null
                                current.matchesSidebar(preset.settings) -> stringResource(R.string.preset_in_use)
                                else -> stringResource(R.string.preset_modified)
                            },
                            onClick = {
                                selectedId = preset.id
                                dialog = PresetDialog.ACTIONS
                            },
                        )
                    }
                }
            }
        }
    }

    NameDialog(dialog == PresetDialog.SAVE_CURRENT, R.string.preset_save_current, "", close) {
        close()
        // Keep the background values of the preset that the current values are based on
        add(it, (applied?.settings ?: SoftGlassSettings()).withSidebarValues(current), R.string.preset_saved)
    }
    NameDialog(dialog == PresetDialog.SAVE_NEW, R.string.preset_new, "", close) {
        close()
        add(it, SoftGlassSettings().resetParameters(), R.string.preset_saved)
    }
    AppDialog(
        show = dialog == PresetDialog.CONFIRM_NEW,
        title = stringResource(R.string.preset_new),
        summary = stringResource(R.string.preset_new_unsaved),
        onDismiss = close,
        onConfirm = { dialog = PresetDialog.SAVE_NEW },
    )
    ActionSheet(dialog == PresetDialog.IMPORT, stringResource(R.string.preset_import), close) {
        ArrowPreference(title = stringResource(R.string.preset_format_json), onClick = {
            close()
            importJson.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        })
        ArrowPreference(title = stringResource(R.string.preset_format_qr), onClick = {
            close()
            importImage.launch("image/*")
        })
    }

    val preset = rememberLast(selected) ?: return
    val name = preset.displayName()
    val modified = preset.id == applied?.id && !current.matchesSidebar(preset.settings)
    ActionSheet(dialog == PresetDialog.ACTIONS, name, close) {
        ArrowPreference(title = stringResource(R.string.preset_use), onClick = {
            close()
            apply(preset, R.string.preset_applied)
        })
        if (!preset.builtIn) {
            ArrowPreference(
                title = stringResource(R.string.preset_overwrite),
                summary = stringResource(R.string.preset_overwrite_summary),
                enabled = !current.matchesSidebar(preset.settings),
                onClick = {
                    close()
                    val changed = preset.copy(settings = preset.settings.withSidebarValues(current))
                    store(library.save(changed))
                    apply(changed, R.string.preset_saved)
                },
            )
            ArrowPreference(title = stringResource(R.string.preset_rename), onClick = { dialog = PresetDialog.RENAME })
        }
        ArrowPreference(title = stringResource(R.string.preset_save_as), onClick = { openToAdd(PresetDialog.SAVE_COPY) })
        ArrowPreference(title = stringResource(R.string.preset_share), onClick = {
            close()
            share(preset, PresetFormat.JSON)
        })
        ArrowPreference(title = stringResource(R.string.preset_export), onClick = { dialog = PresetDialog.EXPORT })
        if (!preset.builtIn) {
            ArrowPreference(title = stringResource(R.string.preset_delete), onClick = { dialog = PresetDialog.DELETE })
        }
    }
    NameDialog(dialog == PresetDialog.RENAME, R.string.preset_rename, preset.name, close) {
        close()
        store(library.save(preset.copy(name = it)))
    }
    NameDialog(dialog == PresetDialog.SAVE_COPY, R.string.preset_save_as, "", close) {
        close()
        add(it, if (modified) preset.settings.withSidebarValues(current) else preset.settings, R.string.preset_saved)
    }
    ActionSheet(dialog == PresetDialog.EXPORT, stringResource(R.string.preset_export), close) {
        ArrowPreference(title = stringResource(R.string.preset_format_json), onClick = {
            close()
            exportJson.launch("$EXPORT_NAME.json")
        })
        ArrowPreference(title = stringResource(R.string.preset_format_qr), onClick = { dialog = PresetDialog.QR_CODE })
    }
    AppDialog(
        show = dialog == PresetDialog.QR_CODE,
        title = name,
        onDismiss = close,
        confirmText = stringResource(R.string.preset_save_image),
        onConfirm = {
            close()
            exportImage.launch("$EXPORT_NAME.png")
        },
        dismissText = stringResource(R.string.preset_share),
        onDismissButton = {
            close()
            share(preset, PresetFormat.QR_CODE)
        },
    ) {
        val image = remember(preset) { QrPresetCodec.createBitmap(SoftGlassPresetCodec.encode(preset)).asImageBitmap() }
        Image(
            bitmap = image,
            contentDescription = stringResource(R.string.preset_format_qr),
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .background(Color.White, RoundedCornerShape(16.dp))
                .padding(12.dp)
                .size(240.dp),
        )
    }
    AppDialog(
        show = dialog == PresetDialog.DELETE,
        title = stringResource(R.string.preset_delete),
        summary = stringResource(R.string.preset_delete_text, name),
        onDismiss = close,
        confirmText = stringResource(R.string.preset_delete),
        onConfirm = {
            close()
            store(library.delete(preset.id))
        },
    )
}

@Composable
private fun ActionSheet(show: Boolean, title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    WindowBottomSheet(show = show, title = title, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 24.dp), content = content)
    }
}

@Composable
private fun NameDialog(show: Boolean, @StringRes title: Int, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable(show) { mutableStateOf(initial) }
    val confirm = { if (name.isNotBlank()) onConfirm(name.trim()) }
    AppDialog(
        show = show,
        title = stringResource(title),
        onDismiss = onDismiss,
        onConfirm = confirm,
        confirmEnabled = name.isNotBlank(),
    ) {
        TextField(
            value = name,
            onValueChange = { name = it.take(SoftGlassPresetCodec.MAX_NAME_LENGTH) },
            label = stringResource(R.string.preset_name),
            useLabelAsPlaceholder = true,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { confirm() }),
        )
    }
}

/** Reads at most what a preset can contain, plus a bit, so that longer files are refused. */
private fun readText(context: Context, uri: Uri): String =
    checkNotNull(context.contentResolver.openInputStream(uri)).use {
        String(it.readNBytes(SoftGlassPresetCodec.MAX_PAYLOAD_LENGTH * 4), Charsets.UTF_8)
    }

private fun readQrCode(context: Context, uri: Uri): String {
    fun decode(options: BitmapFactory.Options) =
        checkNotNull(context.contentResolver.openInputStream(uri)).use { BitmapFactory.decodeStream(it, null, options) }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    decode(bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "not an image" }
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > MAX_IMAGE_SIZE) inSampleSize *= 2
    }
    return QrPresetCodec.read(checkNotNull(decode(options)))
}
