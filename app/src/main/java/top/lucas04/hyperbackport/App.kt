// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.app.Application
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Holds the settings and the connection to the Xposed framework, which exists only while the module is
 * enabled. Settings are stored in the app and copied to the preferences that the hooks read.
 */
internal class App : Application(), XposedServiceHelper.OnServiceListener {
    private enum class Change { EDIT, RESTORE, RECHECK }

    private val created = SystemClock.uptimeMillis()
    private val local: SharedPreferences by lazy { getSharedPreferences(REMOTE_PREFERENCE_GROUP, MODE_PRIVATE) }
    /** All writes to the remote preferences, in order. */
    private val publisher = Executors.newSingleThreadExecutor()
    private val hyperLight by lazy { HyperLightClient(this) }
    private val hookVersions by lazy { HookVersions(getSharedPreferences("hook_versions", MODE_PRIVATE)) }

    @Volatile
    private var service: XposedService? = null

    var settings by mutableStateOf(BackportSettings())
        private set

    /** Whether the hooks can see the settings. */
    var connected by mutableStateOf(false)
        private set

    /** Features that were just turned off because the version of an app is too old. */
    var versionIssues by mutableStateOf(emptyList<VersionIssue>())
        private set

    override fun onCreate() {
        super.onCreate()
        settings = readSettings(local)
        hookVersions.record(BuildConfig.VERSION_CODE.toLong(), BuildConfig.HOOK_FINGERPRINT)
        XposedServiceHelper.registerListener(this)
    }

    /** Whether the hooks of an earlier version are the same as those of this one. */
    fun hasSameHooks(versionCode: Long) = hookVersions.hasSameHooks(versionCode, BuildConfig.HOOK_FINGERPRINT)

    /** Null while the framework is not connected. */
    fun service(): XposedService? = service

    /** The same, but gives the framework time to connect after the process has started. Blocks. */
    fun awaitService(): XposedService? {
        val deadline = created + CONNECT_TIMEOUT_MS
        while (service == null && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
        return service
    }

    override fun onServiceBind(service: XposedService) {
        this.service = service
        publisher.execute {
            runCatching { service.getRemotePreferences(REMOTE_PREFERENCE_GROUP) }
                .onSuccess { remote ->
                    mainExecutor.execute {
                        if (this.service === service) applySettings(readSettings(local, remote), Change.RESTORE)
                    }
                }
                .onFailure { Log.w(TAG, "remote preferences unavailable", it) }
        }
    }

    override fun onServiceDied(service: XposedService) {
        mainExecutor.execute {
            if (this.service === service) {
                this.service = null
                connected = false
            }
        }
    }

    fun update(requested: BackportSettings) = applySettings(requested, Change.EDIT)

    /** Checks again whether the installed apps support the enabled features. */
    fun recheckVersions() = applySettings(settings, Change.RECHECK)

    fun dismissVersionIssues() {
        versionIssues = emptyList()
    }

    private fun applySettings(requested: BackportSettings, change: Change) {
        val issues = mutableListOf<VersionIssue>()
        val value = requested.withSupportedFeatures(
            previous = if (change == Change.EDIT) settings else null,
            installed = { it.installed(packageManager) },
            onUnsupported = issues::add,
        )
        if (issues.isNotEmpty()) versionIssues = issues
        if (value.usesHyperLight && (!settings.usesHyperLight || change == Change.RECHECK)) hyperLight.probe()
        if (!value.usesHyperLight && settings.usesHyperLight) hyperLight.stop()
        // Before the framework connects, missing local values must stay missing: they come from there
        if (value == settings && change != Change.RESTORE) return
        settings = value
        value.writeTo(local).apply()
        val bound = service ?: return
        publisher.execute {
            val published = publish(value, bound)
            mainExecutor.execute { if (service === bound) connected = published }
        }
    }

    private fun publish(value: BackportSettings, service: XposedService): Boolean =
        runCatching { value.writeTo(service.getRemotePreferences(REMOTE_PREFERENCE_GROUP)).commit() }
            .onFailure { Log.w(TAG, "could not write the remote preferences", it) }
            .getOrDefault(false)

    /** The keys of the features that are on, for [turnOnFeatures]. */
    fun enabledFeatures(): Set<String> = Feature.entries.filter { it.isOn(settings) }.map { it.key }.toSet()

    /** Blocks. Returns false when hooks may still be active. Call it off the main thread. */
    fun turnOffFeatures(): Boolean {
        val bound = awaitService()
        val wereOn = enabledFeatures().isNotEmpty()
        val off = Feature.entries.fold(settings) { value, feature -> feature.switched(value, false) }
        off.writeTo(local).commit()
        mainExecutor.execute { settings = off }
        if (bound == null) return !wereOn
        return publisher.submit(Callable { publish(off, bound) }).get()
    }

    fun turnOnFeatures(keys: Set<String>) {
        update(Feature.entries.filter { it.key in keys }.fold(settings) { value, feature -> feature.switched(value, true) })
    }

    companion object {
        const val TAG = LOG_TAG
        /** The framework connects shortly after the process starts. Wait before calling the module inactive. */
        private const val CONNECT_TIMEOUT_MS = 800L
    }
}
