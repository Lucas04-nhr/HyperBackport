// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes

/** The apps in the module scope that can be restarted. The system UI plugin runs inside the system UI. */
internal enum class ScopeApplication(@StringRes val title: Int, val packageName: String) {
    SYSTEM_UI(R.string.app_system_ui, "com.android.systemui"),
    SETTINGS(R.string.app_settings, "com.android.settings"),
    SCREEN_RECORDER(R.string.app_screen_recorder, "com.miui.screenrecorder"),
    SECURITY_CENTER(R.string.app_security_center, "com.miui.securitycenter"),
    SOUND_EFFECT(R.string.app_sound_effect, "com.miui.misound");

    fun isInstalled(context: Context) = isInstalled(context, packageName)

    /** Whether [process] has to run the current hooks. Those of the system UI only matter in its main process. */
    fun usesHooksIn(process: String) =
        process == packageName || this != SYSTEM_UI && process.startsWith("$packageName:")

    companion object {
        @JvmStatic
        fun isInstalled(context: Context, packageName: String): Boolean = try {
            context.packageManager.getApplicationInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }
}

internal object AppRestarter {
    /**
     * Ends the processes of [apps] with root, so that they load the current hooks when they start again.
     * Blocks. Returns null when all of them ended, otherwise a message with what failed.
     */
    fun restart(context: Context, apps: Collection<ScopeApplication>): String? {
        val root = RootShell.run("id")
        if (root.status != RootShell.Status.OK || "uid=0" !in root.output) return context.getString(R.string.restart_no_root)
        return apps.mapNotNull { app ->
            failure(context, app)?.let { context.getString(R.string.restart_app_failed, context.getString(app.title), it) }
        }.joinToString("\n").ifEmpty { null }
    }

    private fun failure(context: Context, app: ScopeApplication): String? {
        if (!app.isInstalled(context)) return context.getString(R.string.not_installed)
        val name = app.packageName
        val result = RootShell.run(
            when (app) {
                // The sidebar runs in its own process, which a force stop also ends
                ScopeApplication.SECURITY_CENTER -> "am force-stop --user current $name"
                // Leave its other processes alone, see usesHooksIn
                ScopeApplication.SYSTEM_UI -> "pid=\$(pidof $name); [ -z \"\$pid\" ] || kill -15 \$pid"
                else -> endProcesses(name)
            },
        )
        return when (result.status) {
            RootShell.Status.OK -> null
            RootShell.Status.TIMEOUT -> context.getString(R.string.ts_root_timeout)
            else -> result.output.trim().take(200).ifEmpty { context.getString(R.string.restart_unknown_error) }
        }
    }

    /**
     * Ends the main process and those named "package:name". The module status looks at all of them, so one
     * that stays alive would keep asking for a restart. A process that is already gone is not a failure.
     */
    private fun endProcesses(name: String) = """
        ps -A -o PID=,NAME= | {
            failed=0
            while read -r pid process; do
                case "${'$'}process" in
                    $name|$name:*) kill -15 "${'$'}pid" || [ ! -d "/proc/${'$'}pid" ] || failed=1 ;;
                esac
            done
            exit "${'$'}failed"
        }
    """.trimIndent()
}
