// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/** The setting of OS 4.100 for the signal of two SIM cards: 0 for side by side, 1 for stacked. */
internal const val STACKED_STYLE_SETTING = "status_bar_mobile_stacked_style"

/** Stacked unless the user chose otherwise, so that the feature works as soon as it is turned on. */
internal fun isStackedStyleSelected(context: Context): Boolean =
    runCatching { Settings.System.getInt(context.contentResolver, STACKED_STYLE_SETTING, 1) }.getOrDefault(1) == 1

/** Adds the "Dual-SIM signal style" setting of OS 4.100 to the status icon page of the system settings. */
internal class StackedSignalSettingsHooks(private val module: XposedModule) {
    /** Our preference by settings fragment. */
    private val added = WeakHashMap<Any, Any>()

    fun install(loader: ClassLoader, preferences: SharedPreferences) = module.installHooks("signal style setting") {
        val fragment = loader.loadClass("com.android.settings.IconDisplayCustomizationSettings")
        listOf(
            fragment.getDeclaredMethod("onCreate", Bundle::class.java),
            fragment.getDeclaredMethod("onResume"),
        ).forEach { method ->
            module.intercept(method, "signal-style-${method.name}") { chain ->
                val result = chain.proceed()
                runCatching { update(chain.thisObject, loader, preferences.getBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, false)) }
                    .onFailure { module.warn("could not update the signal style setting", it) }
                result
            }
        }
    }

    private fun update(fragment: Any, loader: ClassLoader, enabled: Boolean) {
        val context = invokeIfPresent(fragment, "getContext") as? Context ?: return
        val screen = invokeIfPresent(fragment, "getPreferenceScreen") ?: return
        val find = screen.javaClass.getMethod("findPreference", CharSequence::class.java)
        val category = find.invoke(screen, "settings_system_state") ?: return
        val base = loader.loadClass("androidx.preference.Preference")
        val own = added[fragment]
        if (!enabled) {
            if (own != null) category.javaClass.getMethod("removePreference", base).invoke(category, own)
            added.remove(fragment)
            return
        }
        // OS 4.100 already has this setting
        val existing = find.invoke(screen, PREFERENCE_KEY)
        if (existing != null && existing !== own) return
        val preference = own ?: create(context, loader).also {
            invokeIfPresent(it, "setOrder", -1)
            category.javaClass.getMethod("addPreference", base).invoke(category, it)
            added[fragment] = it
        }
        showStyle(preference, context, isStackedStyleSelected(context))
    }

    private fun create(context: Context, loader: ClassLoader): Any {
        val type = loader.loadClass("miuix.preference.DropDownPreference")
        val preference = type.getConstructor(Context::class.java).newInstance(context)
        fun set(name: String, parameter: Class<*>, value: Any?) = type.getMethod(name, parameter).invoke(preference, value)

        set("setKey", String::class.java, PREFERENCE_KEY)
        set("setPersistent", Boolean::class.java, false)
        set("setTitle", CharSequence::class.java, text(context, "Dual-SIM signal style", "双卡信号塔样式", "雙卡訊號圖示樣式", "デュアルSIM信号アイコンのスタイル"))
        set(
            "setEntries", Array<CharSequence>::class.java,
            arrayOf<CharSequence>(
                text(context, "Side by side", "并排", "並排", "並列"),
                text(context, "Stacked", "堆叠", "堆疊", "スタック"),
            ),
        )
        set("setEntryValues", Array<CharSequence>::class.java, arrayOf<CharSequence>("0", "1"))
        runCatching {
            set("setEntryIcons", Array<Drawable>::class.java, arrayOf<Drawable>(EntryIcon(context, false), EntryIcon(context, true)))
            set("setIconOnlyEnabled", Boolean::class.java, true)
        }

        val listener = loader.loadClass("androidx.preference.Preference\$OnPreferenceChangeListener")
        set("setOnPreferenceChangeListener", listener, Proxy.newProxyInstance(loader, arrayOf(listener)) { proxy, method, args ->
            when (method.name) {
                "onPreferenceChange" -> {
                    val stacked = args[1].toString() == "1"
                    runCatching { Settings.System.putInt(context.contentResolver, STACKED_STYLE_SETTING, if (stacked) 1 else 0) }
                        .onFailure { module.warn("could not save the signal style", it) }
                    showStyle(preference, context, stacked)
                    true
                }
                "equals" -> proxy === args[0]
                "hashCode" -> System.identityHashCode(proxy)
                else -> method.name
            }
        })
        return preference
    }

    private fun showStyle(preference: Any, context: Context, stacked: Boolean) {
        invokeIfPresent(preference, "setValueIndex", if (stacked) 1 else 0)
        runCatching {
            preference.javaClass.getMethod("setIcon", Drawable::class.java).invoke(preference, TileIcon(context, stacked))
        }
    }

    /** The settings app cannot load the resources of the module. */
    private fun text(context: Context, en: String, zh: String, zhHant: String, ja: String): String {
        val locale = context.resources.configuration.locales[0]
        return when (locale.language) {
            "zh" -> if (locale.script == "Hant" || locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO")) zhHant else zh
            "ja" -> ja
            else -> en
        }
    }

    private abstract class Icon(context: Context, width: Float, height: Float) : Drawable() {
        private val widthPx = dp(context, width)
        private val heightPx = dp(context, height)
        protected val night = context.resources.configuration.isNightModeActive
        protected val foreground = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun getIntrinsicWidth() = widthPx
        override fun getIntrinsicHeight() = heightPx

        override fun setAlpha(alpha: Int) {
            foreground.alpha = alpha
        }

        override fun setColorFilter(filter: ColorFilter?) {
            foreground.colorFilter = filter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** The icon at the start of the setting. */
    private class TileIcon(context: Context, private val stacked: Boolean) : Icon(context, 28f, 28f) {
        private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (night) Color.argb(26, 255, 255, 255) else Color.argb(13, 0, 0, 0)
        }

        init {
            foreground.color = if (night) Color.argb(217, 255, 255, 255) else Color.argb(204, 0, 0, 0)
        }

        override fun draw(canvas: Canvas) {
            val side = minOf(bounds.width(), bounds.height())
            canvas.save()
            canvas.translate(bounds.left + (bounds.width() - side) / 2f, bounds.top + (bounds.height() - side) / 2f)
            canvas.scale(side / 28f, side / 28f)
            canvas.drawRoundRect(0f, 0f, 28f, 28f, 8f, 8f, background)
            (if (stacked) TILE_STACKED else TILE_SINGLE).forEach { row -> row.draw(canvas) { foreground } }
            canvas.restore()
        }
    }

    /** The preview in the dropdown. */
    private class EntryIcon(context: Context, private val stacked: Boolean) : Icon(context, 48f, 24f) {
        init {
            foreground.color = if (night) Color.argb(230, 255, 255, 255) else Color.argb(204, 0, 0, 0)
        }

        override fun draw(canvas: Canvas) {
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.height() / 20f, bounds.height() / 20f)
            if (stacked) {
                SignalBars.STACKED_UPPER.draw(canvas, 1f) { foreground }
                SignalBars.STACKED_LOWER.draw(canvas, 1f) { foreground }
            } else {
                ENTRY_SINGLE.draw(canvas, 1f) { foreground }
                ENTRY_SINGLE.draw(canvas, 21f) { foreground }
            }
            canvas.restore()
        }
    }

    private companion object {
        const val PREFERENCE_KEY = "mobile_signal_style"

        val TILE_SINGLE = listOf(
            SignalBars(
                2.729f, 0.9f, 20.628f,
                floatArrayOf(5.376f, 10.054f, 14.731f, 19.409f), floatArrayOf(16.235f, 13.741f, 10.331f, 7.371f),
            ),
        )
        val TILE_STACKED = listOf(
            SignalBars(
                2.729f, 0.9f, 16.551f,
                floatArrayOf(5.38f, 10.038f, 14.737f, 19.42f), floatArrayOf(13.907f, 12.323f, 9.794f, 7.263f),
            ),
            SignalBars(2.729f, 0.9f, 20.731f, floatArrayOf(5.377f, 9.997f, 14.617f, 19.41f), FloatArray(4) { 18.096f }),
        )
        val ENTRY_SINGLE = SignalBars(
            2.48f, 0.8f, 16f,
            floatArrayOf(2.164f, 6.398f, 10.67f, 14.927f), floatArrayOf(11.6f, 9.2f, 6.6f, 4f),
        )
    }
}
