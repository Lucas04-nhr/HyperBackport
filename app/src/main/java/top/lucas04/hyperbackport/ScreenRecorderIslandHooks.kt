// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.SharedPreferences
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.view.SurfaceControl
import android.view.View
import io.github.libxposed.api.XposedModule
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * Brings the island of the OS 4.100 screen recorder to older system UIs: allows its focus
 * notifications, keeps its island from turning into the app, and leaves the island out of the
 * recording when the recorder asks for that.
 */
internal class ScreenRecorderIslandHooks(private val module: XposedModule) {
    private val hooked = ConcurrentHashMap.newKeySet<Class<*>>()

    @Volatile
    private var windowController = WeakReference<Any>(null)

    /** Whether the island should appear in recordings, and what its window was last set to. */
    @Volatile
    private var recordVisible = true

    @Volatile
    private var appliedRecordVisible: Boolean? = null

    private val setSkipScreenshot by lazy {
        SurfaceControl.Transaction::class.java
            .getMethod("setSkipScreenshot", SurfaceControl::class.java, Boolean::class.javaPrimitiveType)
    }

    private fun SharedPreferences.isOn() = getBoolean(KEY_OS4100_SCREEN_RECORDER_ISLAND, false)

    fun installSystemUi(loader: ClassLoader, preferences: SharedPreferences) {
        module.installHooks("recorder island permission") {
            val settings = loader.loadClass("com.miui.systemui.notification.NotificationSettingsManager")
            if (!hooked.add(settings)) return
            allowRecorder(settings, setOf("canShowFocusState", "canShowFocusStateApp"), 2, 1, 1, preferences)
            settings.declaredConstructors.forEachIndexed { index, constructor ->
                module.intercept(constructor, "recorder-island-list-$index") { chain ->
                    chain.proceed().also { if (preferences.isOn()) addToAllowedList(chain.thisObject) }
                }
            }
        }
        module.installHooks("recorder island provider") {
            val provider = loader.loadClass("com.android.systemui.statusbar.notification.NotificationProviderPublic")
            val call = provider.getMethod("call", String::class.java, String::class.java, Bundle::class.java)
            module.intercept(call, "recorder-island-provider") { chain ->
                val result = chain.proceed() as? Bundle
                if (preferences.isOn() && chain.getArg(0) == "canShowFocus" &&
                    requestedPackage(chain.getArg(1) as? String, chain.getArg(2) as? Bundle) == RECORDER
                ) {
                    (result ?: Bundle()).apply { putBoolean("canShowFocus", true) }
                } else {
                    result
                }
            }
        }
    }

    private fun requestedPackage(arg: String?, extras: Bundle?): String? =
        arg?.takeIf { it.isNotBlank() } ?: listOf("package", "pkg", "packageName").firstNotNullOfOrNull { extras?.getString(it) }

    fun installPlugin(loader: ClassLoader, preferences: SharedPreferences) {
        listOf(VIEW_CONTROLLER, WINDOW_CONTROLLER, PLUGIN_SETTINGS, FOCUS_UTILS).forEach { name ->
            runCatching { loader.loadClass(name) }.onSuccess { onPluginClassLoaded(it, preferences) }
        }
    }

    fun onPluginClassLoaded(type: Class<*>, preferences: SharedPreferences) {
        when (type.name) {
            VIEW_CONTROLLER -> hookOnce(type, "recorder island state") { hookViewController(type, preferences) }
            WINDOW_CONTROLLER -> hookOnce(type, "recorder island window") { hookWindowController(type, preferences) }
            PLUGIN_SETTINGS -> hookOnce(type, "recorder island plugin permission") {
                allowRecorder(type, setOf("canShowFocus"), 2, 1, true, preferences)
                allowRecorder(type, setOf("canCustomFocus", "canPassXMSPermission"), 1, 0, true, preferences)
            }
            FOCUS_UTILS -> hookOnce(type, "recorder island focus") {
                allowRecorder(type, setOf("canShowFocus"), 3, 1, true, preferences)
            }
        }
    }

    private inline fun hookOnce(type: Class<*>, name: String, install: () -> Unit) {
        if (hooked.add(type)) module.installHooks(name, install)
    }

    /** Makes checks return [answer] for the screen recorder, whose package name is argument [packageIndex]. */
    private fun allowRecorder(
        type: Class<*>, names: Set<String>, parameterCount: Int, packageIndex: Int, answer: Any, preferences: SharedPreferences,
    ) {
        val methods = (type.methods + type.declaredMethods).distinct()
            .filter { it.name in names && it.parameterCount == parameterCount }
        check(methods.isNotEmpty()) { "${type.name}: none of $names found" }
        methods.forEachIndexed { index, method ->
            module.intercept(method, "recorder-island-${type.name}-${method.name}-$index") { chain ->
                if (preferences.isOn() && chain.getArg(packageIndex) == RECORDER) answer else chain.proceed()
            }
        }
    }

    private fun addToAllowedList(manager: Any?) {
        for (name in listOf("mNotSupportBlockFocusListLocal", "mNotSupportBlockFocusList")) runCatching {
            val current = readField(manager, name) as? List<*> ?: return@runCatching
            if (RECORDER !in current) findField(manager!!.javaClass, name)?.set(manager, ArrayList(current + RECORDER))
        }
    }

    private fun hookViewController(type: Class<*>, preferences: SharedPreferences) {
        val methods = type.declaredMethods
        methods.filter { it.name == "canEnterAppState" && it.parameterCount == 1 }.forEachIndexed { index, method ->
            module.intercept(method, "recorder-island-app-state-$index") { chain ->
                if (preferences.isOn() && packageName(chain.getArg(0)) == RECORDER) false else chain.proceed()
            }
        }
        val changes = setOf("addDynamicIslandView", "updateDynamicIslandView", "updateIsland", "removeDynamicIslandView")
        methods.filter { it.name in changes }.forEachIndexed { index, method ->
            module.intercept(method, "recorder-island-change-$index") { chain ->
                val result = chain.proceed()
                // Without the map of islands, keep the last state
                val visible = if (preferences.isOn()) isRecordVisible(chain.thisObject) else true
                if (visible != null) {
                    recordVisible = visible
                    if (!visible || appliedRecordVisible == false) applyRecordVisibility()
                }
                result
            }
        }
    }

    private fun packageName(island: Any?): String? =
        invokeIfPresent(island, "getPkgName") as? String ?: readField(island, "pkgName") as? String

    private fun isRecordVisible(viewController: Any?): Boolean? {
        val islands = readField(viewController, "islandData") as? Map<*, *> ?: return null
        return islands.values.none { it != null && hidesFromRecording(it) }
    }

    private fun hidesFromRecording(island: Any): Boolean = runCatching {
        val extras = invokeIfPresent(island, "getExtras") as? Bundle ?: return false
        val notification = extras.getParcelable("miui.sbn", StatusBarNotification::class.java) ?: return false
        if (extras.getString("miui.source.pkg") != RECORDER || notification.packageName != RECORDER) return false
        val focus = JSONObject(notification.notification.extras.getString("miui.focus.param") ?: return false)
        focus.optJSONObject("param_v2")?.optJSONObject("param_island")?.optInt("islandRecordVisibility", 1) == 0
    }.getOrDefault(false)

    private fun hookWindowController(type: Class<*>, preferences: SharedPreferences) {
        type.declaredConstructors.forEachIndexed { index, constructor ->
            module.intercept(constructor, "recorder-island-window-$index") { chain ->
                val result = chain.proceed()
                windowController = WeakReference(chain.thisObject)
                appliedRecordVisible = null
                (readField(chain.thisObject, "windowView") as? View)?.addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(view: View) {
                            // The surface is not ready yet
                            view.post { if (preferences.isOn() && view.isAttachedToWindow && !recordVisible) applyRecordVisibility(force = true) }
                        }

                        override fun onViewDetachedFromWindow(view: View) {
                            appliedRecordVisible = null
                        }
                    },
                )
                result
            }
        }
        type.declaredMethods.filter { it.name in setOf("attach", "updateWindowVisibility", "show") }.forEachIndexed { index, method ->
            module.intercept(method, "recorder-island-window-update-$index") { chain ->
                windowController = WeakReference(chain.thisObject)
                chain.proceed().also { if (preferences.isOn()) applyRecordVisibility(force = true) }
            }
        }
    }

    private fun applyRecordVisibility(force: Boolean = false) {
        val visible = recordVisible
        if (!force && appliedRecordVisible == visible) return
        val controller = windowController.get() ?: return
        val root = readField(controller, "viewRoot") ?: invokeIfPresent(readField(controller, "windowView"), "getViewRootImpl")
        val surface = invokeIfPresent(root, "getSurfaceControl") as? SurfaceControl ?: return
        if (!surface.isValid) return
        runCatching {
            SurfaceControl.Transaction().use {
                setSkipScreenshot.invoke(it, surface, !visible)
                it.apply()
            }
            appliedRecordVisible = visible
        }
    }

    private companion object {
        const val VIEW_CONTROLLER = "miui.systemui.dynamicisland.window.DynamicIslandWindowViewController"
        const val WINDOW_CONTROLLER = "miui.systemui.dynamicisland.window.DynamicIslandWindowController"
        const val PLUGIN_SETTINGS = "miui.systemui.notification.NotificationSettingsManager"
        const val FOCUS_UTILS = "miui.systemui.notification.focus.FocusNotifUtils"
        val RECORDER = ScopeApplication.SCREEN_RECORDER.packageName
    }
}
