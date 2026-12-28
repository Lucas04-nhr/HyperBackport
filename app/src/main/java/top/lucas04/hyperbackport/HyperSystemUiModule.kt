// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.app.Application
import android.content.SharedPreferences
import android.widget.ImageView
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/** Entry point for every app except the screen recorder. */
class HyperSystemUiModule : XposedModule() {
    private val signals by lazy { StatusBarHooks(this) }
    private val recorderIsland by lazy { ScreenRecorderIslandHooks(this) }
    private val multiAppVolume by lazy { MultiAppVolumeHooks(this) }
    private val discovering = ThreadLocal<Boolean>()
    private var discoveryInstalled = false

    override fun onPackageLoaded(param: PackageLoadedParam) {
        val name = param.packageName
        if (!isHyperOs() || name == ScopeApplication.SCREEN_RECORDER.packageName) return
        val loader = param.defaultClassLoader
        runCatching {
            val prefs = getRemotePreferences(REMOTE_PREFERENCE_GROUP)
            when (name) {
                ScopeApplication.SETTINGS.packageName -> StackedSignalSettingsHooks(this).install(loader, prefs)
                ScopeApplication.SOUND_EFFECT.packageName -> installVolumeEntryHook(loader, prefs)
                ScopeApplication.SECURITY_CENTER.packageName ->
                    if (Application.getProcessName() == "$name:ui" &&
                        RequiredVersion.SIDEBAR.supportsApk(param.applicationInfo)
                    ) {
                        SidebarHooks(this).install(loader, prefs)
                    }
                ScopeApplication.SYSTEM_UI.packageName -> {
                    installPluginHooks(loader, prefs)
                    recorderIsland.installSystemUi(loader, prefs)
                    signals.install(loader, prefs)
                }
                SYSTEM_UI_PLUGIN -> installPluginHooks(loader, prefs)
            }
        }.onFailure { warn("could not install the hooks in $name", it) }
    }

    private fun installPluginHooks(loader: ClassLoader, prefs: SharedPreferences) {
        installDiscovery(prefs)
        recorderIsland.installPlugin(loader, prefs)
        multiAppVolume.install(loader, prefs)
    }

    /** The system UI loads its plugin with class loaders of its own, so watch for the classes to hook. */
    @Synchronized
    private fun installDiscovery(prefs: SharedPreferences) {
        if (discoveryInstalled) return
        discoveryInstalled = true
        // Create both before loadClass is hooked: creating them loads classes
        val recorder = recorderIsland
        val volume = multiAppVolume
        installHooks("plugin discovery") {
            ClassLoader::class.java.declaredMethods.filter {
                it.name == "loadClass" && it.parameterTypes.firstOrNull() == String::class.java
            }.forEach { method ->
                method.isAccessible = true
                intercept(method, "plugin-discovery-${method.parameterCount}") { chain ->
                    val loaded = chain.proceed() as? Class<*> ?: return@intercept null
                    if (discovering.get() != true) {
                        discovering.set(true)
                        try {
                            recorder.onPluginClassLoaded(loaded, prefs)
                            volume.onPluginClassLoaded(loaded, prefs)
                        } finally {
                            discovering.remove()
                        }
                    }
                    loaded
                }
            }
        }
    }

    /** Hides the button with which the sound app adds its own multi-app volume panel. */
    private fun installVolumeEntryHook(loader: ClassLoader, prefs: SharedPreferences) = installHooks("volume entry") {
        val controller = loader.loadClass("com.miui.misound.playervolume.a")
        check(controller.declaredFields.any { it.type.name == "com.miui.misound.playervolume.MediaVolumePageView" }) {
            "unknown version of the sound app"
        }
        fun hasImageMethod(name: String) = controller.declaredMethods.any {
            it.name == name && it.parameterTypes.contentEquals(arrayOf(ImageView::class.java))
        }
        // showFloatButtonView has another name in each build. The neighboring helper tells them apart,
        // because z() opens the full panel in the newer one.
        val (showName, callerName) = when {
            hasImageMethod("B") -> "A" to "C" // 261013
            hasImageMethod("A") -> "z" to "B" // 260903
            else -> error("unknown version of the sound app")
        }
        val show = controller.getDeclaredMethod(showName)
        val caller = controller.getDeclaredMethod(callerName)
        check(show.returnType == Void.TYPE && caller.returnType == Void.TYPE) { "unknown version of the sound app" }
        interceptInlined(show, "misound-volume-entry") { chain ->
            val hide = prefs.getBoolean(KEY_OS4100_MULTI_APP_VOLUME_OPT, false) &&
                prefs.getBoolean(KEY_OS4100_HIDE_VOLUME_ENTRY, true)
            if (hide) null else chain.proceed()
        }
        deoptimize(caller)
    }

    private companion object {
        const val SYSTEM_UI_PLUGIN = "miui.systemui.plugin"
    }
}
