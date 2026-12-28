// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.annotation.StringRes

internal data class AppVersion(val name: String, val code: Long) {
    override fun toString() = "$name ($code)"
}

/** A feature needs a newer version of an app; [installed] is null when the app is missing. */
internal data class VersionIssue(val required: RequiredVersion, val installed: AppVersion?)

private fun PackageInfo.version() = AppVersion(versionName.orEmpty(), longVersionCode)

/** The lowest versions with which a feature works. Newer versions are accepted. */
internal enum class RequiredVersion(
    val feature: Feature,
    @StringRes val featureName: Int,
    val app: ScopeApplication,
    val minimum: AppVersion,
) {
    RECORDER(
        Feature.RECORDER_ISLAND, R.string.sw_recorder,
        ScopeApplication.SCREEN_RECORDER, AppVersion("4.16.3.9.1", 41603091L),
    ),
    SIDEBAR(
        Feature.SIDEBAR_GLASS, R.string.sw_sidebar_glass,
        ScopeApplication.SECURITY_CENTER, AppVersion("14.2.1-261211.0.1", 40001421L),
    );

    fun isSupported(version: AppVersion?) = version != null && version.code >= minimum.code

    fun installed(pm: PackageManager): AppVersion? =
        runCatching { pm.getPackageInfo(app.packageName, 0).version() }.getOrNull()

    /**
     * The same check for the hooks, which run before the app has a context: reads the version from the
     * APK that is being loaded, so it also holds when the stored switch is out of date.
     */
    fun supportsApk(info: ApplicationInfo): Boolean {
        if (info.packageName != app.packageName) return false
        return runCatching {
            val type = Class.forName("android.app.ActivityThread")
            val thread = type.getMethod("currentActivityThread").invoke(null)
            val context = type.getMethod("getSystemContext").invoke(thread) as Context
            isSupported(context.packageManager.getPackageArchiveInfo(info.sourceDir, 0)?.version())
        }.getOrDefault(false)
    }
}

/**
 * Turns off the features whose app is too old. With [previous], only features that were off there are
 * checked, so that moving a slider does not query the package manager.
 */
internal fun BackportSettings.withSupportedFeatures(
    previous: BackportSettings?,
    installed: (RequiredVersion) -> AppVersion?,
    onUnsupported: (VersionIssue) -> Unit,
): BackportSettings = RequiredVersion.entries.fold(this) { value, required ->
    val feature = required.feature
    if (!feature.isOn(value) || previous != null && feature.isOn(previous)) return@fold value
    val version = installed(required)
    if (required.isSupported(version)) return@fold value
    onUnsupported(VersionIssue(required, version))
    feature.switched(value, false)
}
