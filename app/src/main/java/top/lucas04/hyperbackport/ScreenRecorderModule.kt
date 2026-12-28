// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Entry point for the screen recorder: makes it use the island that the system UI hooks add. */
class ScreenRecorderModule : XposedModule() {
    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (!isHyperOs() || !RequiredVersion.RECORDER.supportsApk(param.applicationInfo)) return
        val prefs = getRemotePreferences(REMOTE_PREFERENCE_GROUP)
        installHooks("recorder island") {
            // The class names are obfuscated, so newer recorders may need the second way
            if (!hookIslandCheck(param.defaultClassLoader, prefs)) hookSystemUiMetadata(prefs)
        }
    }

    /**
     * In 4.16.3.9.1, c0.a.b combines the checks of the ROM, the system UI and the notifications.
     * Only d looks for the island support that the older system UI does not declare.
     */
    private fun hookIslandCheck(loader: ClassLoader, prefs: SharedPreferences): Boolean = runCatching {
        val compat = loader.loadClass("c0.a")
        val ready = compat.getDeclaredMethod("b", Context::class.java)
        val support = compat.getDeclaredMethod("d", Context::class.java)
        val boolean = Boolean::class.javaPrimitiveType
        if (ready.returnType != boolean || support.returnType != boolean ||
            !Modifier.isStatic(support.modifiers) || !Modifier.isPrivate(support.modifiers)
        ) return false
        intercept(support, "recorder-island-support") { chain ->
            if (chain.getArg(0) != null && prefs.getBoolean(KEY_OS4100_SCREEN_RECORDER_ISLAND, false)) true
            else chain.proceed()
        }
        runCatching { deoptimize(ready) }
        true
    }.getOrDefault(false)

    /** Adds the declaration of island support to what the package manager returns for the system UI. */
    private fun hookSystemUiMetadata(prefs: SharedPreferences) {
        val methods = Class.forName("android.app.ApplicationPackageManager").declaredMethods.filter {
            (it.name == "getApplicationInfo" || it.name == "getApplicationInfoAsUser") &&
                it.parameterTypes.firstOrNull() == String::class.java && flagsAreSecond(it)
        }
        check(methods.isNotEmpty()) { "getApplicationInfo not found" }
        methods.forEachIndexed { index, method ->
            intercept(method, "recorder-island-metadata-$index") { chain ->
                val info = chain.proceed()
                val flags = when (val value = chain.getArg(1)) {
                    is PackageManager.ApplicationInfoFlags -> value.value
                    is Int -> value.toLong()
                    else -> 0L
                }
                if (info is ApplicationInfo && chain.getArg(0) == ScopeApplication.SYSTEM_UI.packageName &&
                    flags and PackageManager.GET_META_DATA.toLong() != 0L &&
                    prefs.getBoolean(KEY_OS4100_SCREEN_RECORDER_ISLAND, false)
                ) {
                    info.metaData = Bundle(info.metaData ?: Bundle.EMPTY).apply { putInt(META_ISLAND_SUPPORT, 1) }
                }
                info
            }
        }
    }

    private fun flagsAreSecond(method: Method): Boolean {
        val type = method.parameterTypes.getOrNull(1)
        return type == Int::class.javaPrimitiveType || type == PackageManager.ApplicationInfoFlags::class.java
    }

    private companion object {
        const val META_ISLAND_SUPPORT = "miui.systemui.support_screen_recorder_island"
    }
}
