// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr
// Adapted from the reference client of the HyperLight SFG API (version 1).

package top.lucas04.hyperbackport

import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Reads the glass parameters that HyperLight shares with other modules. */
internal class HyperLightClient(context: Context, private val onChanged: () -> Unit = {}) {
    /** The surfaces of the toolbox sidebar, for which HyperLight has separate brightness values. */
    enum class Scene(val brightnessKey: String, val defaultBrightness: Float) {
        SIDEBAR("sidebar", 0f),
        VIDEO("sidebar_video", 0f),
        GAME("sidebar_game", -0.5f),
    }

    private class Snapshot(reply: Bundle) {
        val revision = reply.getLong("revision", 0L)
        val unified = reply.getBoolean("unify_enabled", false)
        val materialActive = reply.getBoolean("material_active", false)
        val slotMask = reply.getLong("slot_mask", DEFAULT_SLOT_MASK)
        val offsets = reply.getFloatArray("slot_offsets")?.takeIf { it.size >= GLASS_PARAMS_SIZE }
            ?: FloatArray(GLASS_PARAMS_SIZE)
        val unifiedBase = reply.getFloatArray("unified_base_params")?.takeIf { it.size >= GLASS_PARAMS_SIZE }
            ?: DEFAULT_UNIFIED_BASE
        val glassBlurPercent = reply.getInt("glass_blur_percent", 100)
        val backgroundBlurPercent = reply.getInt("background_blur_percent", 100)
        private val scenes = reply.getBundle("scene_brightness") ?: Bundle.EMPTY
        private val unifiedOffset = if (unified) scenes.getFloat("offset_side_panel", 0.6f) else 0f

        fun brightness(scene: Scene) = scenes.getFloat(scene.brightnessKey, scene.defaultBrightness) + unifiedOffset
    }

    private val resolver = context.applicationContext.contentResolver
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "HyperBackport-HyperLight").apply { isDaemon = true }
    }
    private val identity = Bundle().apply {
        putString("client_package", BuildConfig.APPLICATION_ID)
        putString("client_name", "HyperBackport")
        putString("client_version", BuildConfig.VERSION_NAME)
        putString("client_process", Application.getProcessName())
    }
    private var observer: ContentObserver? = null

    @Volatile
    private var snapshot: Snapshot? = null

    /** Whether HyperLight has sent its parameters. */
    val available get() = snapshot != null

    /** Reads the parameters now and again whenever they change. */
    fun start() {
        if (observer != null) return
        observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = refresh()
        }.also { runCatching { resolver.registerContentObserver(NOTIFY_URI, false, it) } }
        refresh()
    }

    fun stop() {
        observer?.let { runCatching { resolver.unregisterContentObserver(it) } }
        observer = null
        executor.execute { runCatching { call("unregister_client") } }
    }

    /** Makes this module known to HyperLight without subscribing to its parameters. */
    fun probe() {
        executor.execute {
            runCatching { checkNotNull(call("get_revision")) { "no reply" } }
                .onFailure { Log.w(LOG_TAG, "HyperLight is not available", it) }
        }
    }

    private fun refresh() {
        executor.execute {
            val next = runCatching { call("get_snapshot") }.getOrNull()?.let(::Snapshot) ?: return@execute
            val changed = snapshot?.revision != next.revision
            snapshot = next
            if (changed) main.post(onChanged)
        }
    }

    private fun call(method: String): Bundle? = resolver.call(PROVIDER_URI, method, null, identity)

    /** Writes the parameters for [scene], based on the ones of the system, to [out]. Needs [available]. */
    fun tune(original: FloatArray, out: FloatArray, scene: Scene) {
        val current = snapshot ?: return
        val base = if (current.unified) current.unifiedBase else original
        for (slot in 0 until GLASS_PARAMS_SIZE) {
            val tuned = current.materialActive && current.slotMask ushr slot and 1L != 0L
            out[slot] = if (tuned) adjust(base[slot], current.offsets[slot]) else base[slot]
        }
        out[SLOT_BACKGROUND_BRIGHTNESS] = current.brightness(scene)
    }

    fun glassBlurRadius(radius: Int): Int {
        val percent = snapshot?.glassBlurPercent ?: 100
        return when {
            percent == 100 || radius == 0 -> radius
            percent == 0 -> 0
            else -> (radius * percent / 100f).roundToInt().coerceAtLeast(1)
        }
    }

    fun backgroundBlurRadius(radius: Int): Int = (radius * ((snapshot?.backgroundBlurPercent ?: 100) / 100f)).toInt()

    private fun adjust(original: Float, offset: Float) = if (original == 0f) offset else original * (1f + offset / 10f)

    companion object {
        const val PACKAGE = "com.kiminonawa.HyperLight"
        const val GLASS_PARAMS_SIZE = 42
        /** Tells HyperLight to leave a view alone. */
        private const val TAG_EXTERNAL_MANAGED = 0x484C5347
        private const val SLOT_BACKGROUND_BRIGHTNESS = 34
        private const val DEFAULT_SLOT_MASK = 0x0000001FFFFFC4FFL
        private val PROVIDER_URI = Uri.parse("content://$PACKAGE.provider.softglass")
        private val NOTIFY_URI = Uri.parse("content://$PACKAGE.provider.softglass/snapshot")
        private val DEFAULT_UNIFIED_BASE = floatArrayOf(
            0.67f, 0.16f, 0.09f, 0.0f, 0.24f, 1.4f, -0.02f, 0.30f, 0.6f, 1.0f,
            0.03f, 1.0f, 1.0f, 1.0f, 0.10f, 0.2f, 0.3f, 1.0f, 1.0f, 72.0f,
            3.8f, 80.0f, 800.0f, 1.2f, 1.0f, -0.4f, 0.6f, -0.8f, 1.4f, 0.7f,
            0.8f, 1.15f, 4.0f, 2.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
            0.0f, 0.0f,
        )

        fun setExternalManaged(view: View, managed: Boolean) =
            view.setTag(TAG_EXTERNAL_MANAGED, if (managed) true else null)
    }
}
