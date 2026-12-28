// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.util.UUID

/** Has its own class because the log export uses a FileProvider as well. */
class PresetFileProvider : FileProvider()

internal enum class PresetFormat(val extension: String, val mimeType: String) {
    JSON("json", "application/json"),
    QR_CODE("png", "image/png");

    fun write(payload: String, stream: OutputStream) = when (this) {
        JSON -> stream.write(payload.toByteArray())
        QR_CODE -> check(QrPresetCodec.createBitmap(payload).compress(Bitmap.CompressFormat.PNG, 100, stream))
    }
}

internal fun presetShareIntent(context: Context, payload: String, format: PresetFormat): Intent {
    val dir = File(context.cacheDir, "shared-presets")
    check(dir.isDirectory || dir.mkdirs())
    // The receiving app may still read the files that were shared just before
    val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
    dir.listFiles { file -> file.lastModified() < cutoff }?.forEach { it.delete() }
    val file = File(dir, "HyperBackport-glass-${UUID.randomUUID()}.${format.extension}")
    file.outputStream().use { format.write(payload, it) }
    val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.presets", file)
    return Intent(Intent.ACTION_SEND)
        .setType(format.mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newUri(context.contentResolver, file.name, uri) }
}
