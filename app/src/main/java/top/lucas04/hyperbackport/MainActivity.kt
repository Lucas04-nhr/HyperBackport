// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.local.esimh4ui.ThemedActivity
import io.github.local.esimh4ui.UiKit
import java.util.concurrent.Executors

/** Logic of the main screen; its Compose pages are in MainScreen.kt. */
class MainActivity : ThemedActivity() {
    internal val app get() = application as App
    internal val colors: UiKit.Palette get() = palette

    /** The index of the selected tab, for onSaveInstanceState (not observed). */
    internal var currentTab = 0

    /** Null until it has been read for the first time. */
    internal var status by mutableStateOf<ModuleStatus?>(null)
        private set
    internal var busy by mutableStateOf(false)
        private set
    internal var restarting by mutableStateOf(false)
        private set

    /** Why an app could not be restarted. */
    internal var restartError by mutableStateOf<String?>(null)

    private val worker = Executors.newSingleThreadExecutor()
    /** Run on the UI thread after the next status has been read. */
    private val refreshDone = ArrayList<() -> Unit>()
    /** Only the newest read may write its result. */
    private var refreshId = 0
    private val statusTaps = HiddenEntryGesture()
    private var toast: Toast? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Onboarding.isAccepted(this)) {
            // Finishing here skips onResume, so nothing connects to the network before the user agreed
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        val launch = LaunchAnimation.install(this)
        refreshDone += launch::markReady
        // Do not keep the splash screen if the framework is slow to answer
        window.decorView.postDelayed(launch::markReady, 1000)
        currentTab = savedInstanceState?.getInt(STATE_TAB) ?: 0
        UiKit.applyEdgeToEdge(this, palette)
        setMainContent(this)
        Onboarding.restoreFeatures(app)
    }

    override fun onResume() {
        super.onResume()
        UpdateChecker.checkOnLaunch(this)
        if (isThemeRecreating) return
        // An app may have been updated in the meantime
        app.recheckVersions()
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, currentTab)
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    /** Reads the status again; [done] runs on the UI thread afterwards. */
    internal fun refresh(done: (() -> Unit)? = null) {
        if (done != null) refreshDone += done
        val id = ++refreshId
        busy = true
        worker.execute {
            val read = ModuleStatus.read(app)
            runOnUiThread {
                // A newer read is on its way and will run the callbacks
                if (id != refreshId || isDestroyed) return@runOnUiThread
                status = read
                busy = false
                val callbacks = refreshDone.toList()
                refreshDone.clear()
                callbacks.forEach { it() }
            }
        }
    }

    internal fun restart(apps: Collection<ScopeApplication>) {
        if (restarting) return
        restarting = true
        showToast(R.string.restart_running)
        worker.execute {
            val error = AppRestarter.restart(this, apps)
            // The system UI starts again on its own, but the framework reports it only after that
            if (error == null) SystemClock.sleep(RESTART_TIME_MS)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                restarting = false
                restartError = error
                if (error == null) showToast(R.string.restart_done)
                refresh()
            }
        }
    }

    /** Seven taps on the status card open the troubleshooting page. */
    internal fun onStatusTap() {
        if (statusTaps.tap(this, R.string.troubleshoot_taps_remaining, R.string.troubleshoot_opened)) {
            startActivity(Intent(this, TroubleshootActivity::class.java))
        }
    }

    internal fun openSystemStatus() = startActivity(Intent(this, SystemStatusActivity::class.java))

    internal fun openGlass() = startActivity(Intent(this, GlassActivity::class.java))

    internal fun showToast(@StringRes text: Int) {
        toast?.cancel()
        toast = Toast.makeText(this, text, Toast.LENGTH_SHORT).also { it.show() }
    }

    private companion object {
        const val STATE_TAB = "tab"
        const val RESTART_TIME_MS = 3000L
    }
}
