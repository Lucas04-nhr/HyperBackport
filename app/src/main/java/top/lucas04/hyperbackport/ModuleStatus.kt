// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService

/** What the home page shows about the module, read off the main thread. */
internal class ModuleStatus private constructor(private val app: App, service: XposedService?) {
    enum class State {
        /** The framework is not connected: the module is not enabled. */
        INACTIVE,
        /** An enabled feature needs an app that is not in the module scope. */
        NOT_IN_SCOPE,
        /** An app still runs without the hooks of this version, or with different ones. */
        RESTART,
        ACTIVE,
    }

    /** Name and version of the Xposed framework, or null. */
    @JvmField
    val framework: String? = service?.let {
        runCatching { "${it.frameworkName} ${it.frameworkVersion}" }.getOrNull()
    }

    /** Installed apps that an enabled feature needs, but which are not in the scope. */
    @JvmField
    val missing: List<ScopeApplication>

    /** Apps to restart. */
    @JvmField
    val outdated: List<ScopeApplication>

    init {
        val needed = app.settings.requiredApps.filter { it.isInstalled(app) }
        // Both queries fail when the framework went away; then nothing is known to be wrong
        val scope = service?.let { runCatching { it.scope }.getOrNull() }
        val targets = service?.let { runCatching { it.runningTargets }.getOrNull() }
        missing = if (scope == null) emptyList() else needed.filter { it.packageName !in scope }
        outdated = if (targets == null) emptyList() else needed.filter { it !in missing && isOutdated(it, targets) }
    }

    @JvmField
    val state: State = when {
        service == null -> State.INACTIVE
        missing.isNotEmpty() -> State.NOT_IN_SCOPE
        outdated.isNotEmpty() -> State.RESTART
        else -> State.ACTIVE
    }

    private fun isOutdated(target: ScopeApplication, targets: List<HookedTarget>): Boolean {
        val processes = targets.filter { it.processName.substringBefore(':') == target.packageName }
        // The system UI always runs, so it was not hooked when it started. Other apps may just be closed.
        if (processes.isEmpty()) return target == ScopeApplication.SYSTEM_UI
        return processes.any {
            when (it.state) {
                // The framework calls every process stale that loaded another version of the module
                HookedTarget.State.STALE -> !app.hasSameHooks(it.loadedVersionCode)
                HookedTarget.State.FAILED -> true
                else -> false
            }
        }
    }

    companion object {
        /** Waits shortly for the framework, so call it off the main thread. */
        @JvmStatic
        fun read(app: App) = ModuleStatus(app, app.awaitService())
    }
}
