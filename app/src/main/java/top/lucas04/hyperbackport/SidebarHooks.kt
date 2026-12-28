// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import java.util.WeakHashMap
import top.lucas04.hyperbackport.HyperLightClient.Scene

/**
 * Changes the glass of the toolbox sidebar in the ":ui" process of the security app. The obfuscated
 * names are those of 14.2.1. A newer version that renames them is reported as failed in the log.
 */
internal class SidebarHooks(private val module: XposedModule) {
    /** A view with sidebar glass, with the values that the app itself set. */
    private class Surface(var scene: Scene) {
        var recipe: FloatArray? = null
        var glassBlur: Pair<Int, Int>? = null
        var backgroundBlur: Int? = null
        val cache = SoftGlassRecipeCache()
        val output = FloatArray(HyperLightClient.GLASS_PARAMS_SIZE)
    }

    private val main = Handler(Looper.getMainLooper())
    private val surfaces = WeakHashMap<View, Surface>()
    private val setGlass = View::class.java.getMethod("setMiGlass", FloatArray::class.java)
    private val setGlassBlur = View::class.java.getMethod("setMiGlassBlurRadius", Integer.TYPE, Integer.TYPE)
    private val setBackgroundBlur = View::class.java.getMethod("setMiBackgroundBlurRadius", Integer.TYPE)
    private lateinit var preferences: SharedPreferences
    private lateinit var dockType: Class<*>

    @Volatile
    private var settings = BackportSettings()
    private var hyperLight: HyperLightClient? = null
    private var hyperLightStarted = false

    private val reload = Runnable {
        settings = readSettings(preferences)
        syncHyperLight()
        refresh()
    }

    // The preferences hold their listeners weakly
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith(SIDEBAR_PREFIX) || key == KEY_SIDEBAR_TOOLBOX_GLASS) {
            main.removeCallbacks(reload)
            main.post(reload)
        }
    }

    fun install(loader: ClassLoader, preferences: SharedPreferences) {
        if (this::preferences.isInitialized) return
        settings = readSettings(preferences)
        if (!settings.glass.enabled) return
        this.preferences = preferences
        preferences.registerOnSharedPreferenceChangeListener(listener)

        val turbo = runCatching { loader.loadClass(TURBO_LAYOUT) }.getOrElse {
            module.installHooks("sidebar") { throw it }
            return
        }
        module.installHooks("sidebar parameters") {
            dockType = turbo.getDeclaredMethod("getDockLayout").returnType
            hookGlass()
            hookGlassBlur()
            hookBackgroundBlur()
        }
        // The application object does not exist yet
        main.post(::syncHyperLight)

        hookCard(loader, "sidebar video card", "fb.p", "v", "b", Scene.VIDEO)
        hookCard(loader, "sidebar conversation card", "r8.i", "H", "d", Scene.SIDEBAR)
        hookCard(loader, "sidebar game card", "com.miui.gamebooster.windowmanager.newbox.a2", "o", null, Scene.GAME)
        hookAllApps(loader)
        hookDock(loader, turbo)
    }

    /** [method] sets the material of the view in [field], or of the class itself without a field. */
    private fun hookCard(loader: ClassLoader, name: String, className: String, method: String, field: String?, scene: Scene) =
        module.installHooks(name) {
            val type = loader.loadClass(className)
            val card = field?.let { type.getDeclaredField(it).apply { isAccessible = true } }
            check(card != null || ViewGroup::class.java.isAssignableFrom(type)) { "$className is not a view" }
            module.interceptInlined(type.getDeclaredMethod(method), "sidebar-card-$className") { chain ->
                fun trackCard() {
                    val view = if (card == null) chain.thisObject else card.get(chain.thisObject)
                    if (view is View) track(view, scene)
                }
                trackCard()
                // The method can create the view
                chain.proceed().also { trackCard() }
            }
        }

    private fun hookAllApps(loader: ClassLoader) = module.installHooks("sidebar all apps") {
        val glassEnabled = glassCheck(loader)
        val applyMaterial = loader.loadClass("com.miui.dock.allapps.h0")
            .getDeclaredMethod("c", ViewGroup::class.java, Context::class.java, Boolean::class.javaPrimitiveType)
        module.interceptInlined(applyMaterial, "sidebar-all-apps") { chain ->
            val view = chain.getArg(0)
            val context = chain.getArg(1)
            if (view is View) track(view, Scene.SIDEBAR)
            // The panel only gets glass in dock mode
            val useGlass = settings.glass.enabled && chain.getArg(2) == false && context != null &&
                glassEnabled.invoke(null, context) == true
            if (useGlass) chain.proceed(arrayOf(view, context, true)) else chain.proceed()
        }
    }

    /** The app replaces the glass of the toolbox dock with a plain background at the end. Apply it again. */
    private fun hookDock(loader: ClassLoader, turbo: Class<*>) = module.installHooks("sidebar dock") {
        val getDock = turbo.getDeclaredMethod("getDockLayout")
        val getWindowType = turbo.getDeclaredMethod("getDockWindowType")
        val isGeneralDock = getWindowType.returnType.getDeclaredMethod("f")
        val applyGlass = turbo.getDeclaredMethod("q0").apply { isAccessible = true }
        val applyShadow = turbo.getDeclaredMethod("r0").apply { isAccessible = true }
        val glassEnabled = glassCheck(loader)
        val clearBlend = View::class.java.getMethod("clearMiBackgroundBlendColor")
        module.interceptInlined(turbo.getDeclaredMethod("s0"), "sidebar-dock") { chain ->
            val result = chain.proceed()
            val owner = chain.thisObject
            if (settings.glass.enabled) runCatching {
                val dock = getDock.invoke(owner) as? View
                val windowType = getWindowType.invoke(owner)
                if (dock != null && windowType != null && isGeneralDock.invoke(windowType) == false &&
                    glassEnabled.invoke(null, dock.context) == true
                ) {
                    track(dock, Scene.SIDEBAR)
                    runCatching { clearBlend.invoke(dock) }
                    applyGlass.invoke(owner)
                    applyShadow.invoke(owner)
                }
            }.onFailure { module.warn("could not apply the glass of the sidebar dock", it) }
            result
        }
    }

    private fun glassCheck(loader: ClassLoader) = loader.loadClass("oq.g").getDeclaredMethod("x", Context::class.java)

    private fun hookGlass() = module.interceptInlined(setGlass, "sidebar-glass") { chain ->
        val view = chain.thisObject as View
        val surface = surface(view) ?: return@interceptInlined chain.proceed()
        val input = chain.getArg(0) as? FloatArray
        if (input == null || !hasSoftGlassRecipe(input)) {
            surface.recipe = null
            return@interceptInlined chain.proceed()
        }
        // Also remember it for the system source, which can be changed while the view is visible
        if (surface.recipe?.contentEquals(input) != true) surface.recipe = input.copyOf()
        val tuned = when (settings.glassSource) {
            SidebarGlassSource.SYSTEM -> null
            SidebarGlassSource.CUSTOM -> surface.cache.tune(input, settings.glass)
            SidebarGlassSource.HYPERLIGHT -> hyperLight
                ?.takeIf { it.available && input.size == HyperLightClient.GLASS_PARAMS_SIZE }
                ?.let { surface.output.apply { it.tune(input, this, surface.scene) } }
        }
        if (tuned == null) chain.proceed() else chain.proceedWith(view, arrayOf(tuned))
    }

    private fun hookGlassBlur() = module.interceptInlined(setGlassBlur, "sidebar-glass-blur") { chain ->
        val view = chain.thisObject as View
        val surface = surface(view) ?: return@interceptInlined chain.proceed()
        val small = chain.getArg(0) as Int
        val big = chain.getArg(1) as Int
        surface.glassBlur = small to big
        fun tune(radius: Int) = when (settings.glassSource) {
            SidebarGlassSource.SYSTEM -> radius
            SidebarGlassSource.CUSTOM -> softGlassBlur(radius, settings.glass.refractionBlur)
            SidebarGlassSource.HYPERLIGHT -> hyperLight?.glassBlurRadius(radius) ?: radius
        }
        chain.proceedWith(view, arrayOf(tune(small), tune(big)))
    }

    private fun hookBackgroundBlur() = module.interceptInlined(setBackgroundBlur, "sidebar-background-blur") { chain ->
        val view = chain.thisObject as View
        val surface = surface(view) ?: return@interceptInlined chain.proceed()
        val radius = chain.getArg(0) as Int
        surface.backgroundBlur = radius
        val client = hyperLight?.takeIf { settings.usesHyperLight } ?: return@interceptInlined chain.proceed()
        chain.proceedWith(view, arrayOf(client.backgroundBlurRadius(radius)))
    }

    private fun syncHyperLight() {
        val needed = settings.usesHyperLight
        if (needed == hyperLightStarted) return
        val client = hyperLight ?: currentApplication()?.let { app -> HyperLightClient(app, ::refresh) } ?: return
        hyperLight = client
        hyperLightStarted = needed
        if (needed) client.start() else client.stop()
    }

    private fun currentApplication() = runCatching {
        Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
    }.getOrNull()

    private fun track(view: View, scene: Scene): Surface {
        val surface = surfaces.getOrPut(view) { Surface(scene) }
        surface.scene = scene
        if (settings.glass.enabled) {
            HyperLightClient.setExternalManaged(view, true)
            syncHyperLight()
        }
        return surface
    }

    /** Null for views without sidebar glass. The hooked methods exist on every view, so most calls end here. */
    private fun surface(view: View): Surface? {
        if (Looper.myLooper() != Looper.getMainLooper() || !settings.glass.enabled) return null
        val scene = surfaces[view]?.scene ?: if (dockType.isInstance(view)) Scene.SIDEBAR else return null
        return track(view, scene)
    }

    /** Sets the original values again, which the hooks then change according to the current settings. */
    private fun refresh() {
        surfaces.entries.map { it.key to it.value }.forEach { (view, surface) ->
            if (!settings.glass.enabled) HyperLightClient.setExternalManaged(view, false)
            if (!view.isAttachedToWindow) return@forEach
            runCatching {
                surface.backgroundBlur?.let { setBackgroundBlur.invoke(view, it) }
                surface.glassBlur?.let { (small, big) -> setGlassBlur.invoke(view, small, big) }
                surface.recipe?.let { setGlass.invoke(view, it) }
            }.onFailure { module.warn("could not refresh the sidebar glass", it) }
        }
    }

    private companion object {
        const val TURBO_LAYOUT = "com.miui.gamebooster.windowmanager.newbox.TurboLayout"
    }
}
