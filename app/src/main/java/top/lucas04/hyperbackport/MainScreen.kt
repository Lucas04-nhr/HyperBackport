// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr
// Adapted from MainScreen.kt of Hyper eSIM.

package top.lucas04.hyperbackport

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.local.esimh4ui.BannerTag
import io.github.local.esimh4ui.BarItem
import io.github.local.esimh4ui.MiuixBottomBar
import io.github.local.esimh4ui.MiuixCard
import io.github.local.esimh4ui.MiuixPage
import io.github.local.esimh4ui.MiuixRowIcon
import io.github.local.esimh4ui.MiuixStatusCard
import io.github.local.esimh4ui.PageBackground
import io.github.local.esimh4ui.SettingsNavigation
import io.github.local.esimh4ui.SettingsRoute
import io.github.local.esimh4ui.StatusMode
import io.github.local.esimh4ui.ThemeConfig
import io.github.local.esimh4ui.ThemePage
import io.github.local.esimh4ui.VersionedDropdownPreference
import io.github.local.esimh4ui.installerx.navigation.LocalNavigator
import io.github.local.esimh4ui.rememberSettingsBackStack
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.local.esimh4ui.R as UiR

/**
 * The main screen: home and settings in a pager, with the Miuix bottom bar and, on each page, a
 * large-title top bar. [MainActivity] calls this and keeps the logic.
 */
internal fun setMainContent(activity: MainActivity) = activity.setThemedContent {
    MainContent(activity)
    VersionDialog(activity.app)
    RestartErrorDialog(activity)
}

private enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME(R.string.tab_home, R.drawable.ic_home_24),
    SETTINGS(R.string.tab_settings, R.drawable.ic_settings_24),
}

@Composable
private fun MainContent(activity: MainActivity) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    val tabs = Tab.entries
    val pagerState = rememberPagerState(initialPage = activity.currentTab) { tabs.size }
    val current = tabs[pagerState.currentPage]
    SideEffect { activity.currentTab = pagerState.currentPage }
    // What the status shows depends on both
    LaunchedEffect(activity.app.settings, activity.app.connected) { activity.refresh() }

    val haptic = LocalHapticFeedback.current
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(pagerState, haptic) {
        var swipeStartPage: Int? = null
        snapshotFlow { Triple(isDragged, pagerState.isScrollInProgress, pagerState.settledPage) }
            .collect { (dragging, scrolling, settledPage) ->
                if (dragging && swipeStartPage == null) {
                    swipeStartPage = settledPage
                }
                // Wait for the fling to settle; canceled swipes and programmatic navigation stay silent.
                if (!dragging && !scrolling) {
                    if (swipeStartPage != null && swipeStartPage != settledPage) {
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    }
                    swipeStartPage = null
                }
            }
    }

    val settingsStack = rememberSettingsBackStack()
    val settingsDetail = settingsStack.size > 1
    // Nested destinations own back until their stack returns to the settings index.
    BackHandler(enabled = current != Tab.HOME && !settingsDetail) {
        scope.launch { pagerState.animateScrollToPage(tabs.indexOf(Tab.HOME)) }
    }

    // What the liquid glass bottom bar samples: the pages and the background.
    val backdrop = rememberLayerBackdrop()
    Scaffold(
        containerColor = colors.surface,
        bottomBar = {
            if (!settingsDetail) MiuixBottomBar(
                items = tabs.map { BarItem(stringResource(it.label), it.icon) },
                selected = pagerState.currentPage,
                onSelect = { index ->
                    // Both indicator drags and label taps use this callback.
                    if (index != pagerState.targetPage) {
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                        scope.launch { pagerState.animateScrollToPage(index) }
                    }
                },
                backdrop = backdrop,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(colors.surface),
        ) {
            // One background behind all pages, so it stays put while the pages are swiped.
            PageBackground()
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = tabs.size - 1,
                userScrollEnabled = !settingsDetail,
                key = { tabs[it] },
            ) { index ->
                // The pages run under the bottom bar and keep its height free at the end.
                val bottom = innerPadding.calculateBottomPadding()
                when (tabs[index]) {
                    Tab.HOME -> HomePage(activity, bottom)
                    Tab.SETTINGS -> SettingsPage(activity, bottom, backdrop, settingsStack)
                }
            }
        }
    }
}

/** The small spinner in the top bar while the status is being read. */
@Composable
private fun RowScope.BusyIndicator(show: Boolean) {
    AnimatedVisibility(visible = show) {
        InfiniteProgressIndicator(
            modifier = Modifier.padding(end = 16.dp),
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Home
// -------------------------------------------------------------------------------------------------

@Composable
private fun HomePage(activity: MainActivity, bottom: Dp) {
    val app = activity.app
    val status = activity.status
    var refreshing by remember { mutableStateOf(false) }
    var choosingApps by rememberSaveable { mutableStateOf(false) }
    MiuixPage(
        title = stringResource(R.string.app_name),
        bottomPadding = bottom,
        drawBackground = false,
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            activity.refresh {
                refreshing = false
                activity.showToast(R.string.snack_refreshed)
            }
        },
        actions = { BusyIndicator(activity.busy && !refreshing || activity.restarting) },
    ) {
        item(key = "status") {
            AnimatedContent(targetState = status, contentKey = { it?.state }, label = "homeStatus") {
                StatusCard(activity, it)
            }
        }
        item(key = "volumeTitle") { SmallTitle(text = stringResource(R.string.section_volume)) }
        item(key = "volume") {
            MiuixCard {
                FeatureSwitch(app, Feature.VOLUME, R.string.sw_volume, R.string.sw_volume_summary, R.drawable.ic_volume_up_24)
                SwitchPreference(
                    checked = app.settings.hideEntry,
                    onCheckedChange = { app.update(app.settings.copy(hideEntry = it)) },
                    title = stringResource(R.string.sw_hide_volume_entry),
                    summary = stringResource(R.string.sw_hide_volume_entry_summary),
                    startAction = { MiuixRowIcon(R.drawable.ic_visibility_off_24) },
                    enabled = app.settings.volume,
                )
            }
        }
        item(key = "statusBarTitle") { SmallTitle(text = stringResource(R.string.section_status_bar)) }
        item(key = "statusBar") {
            MiuixCard {
                FeatureSwitch(app, Feature.STACKED_SIGNAL, R.string.sw_stacked_signal, R.string.sw_stacked_signal_summary, R.drawable.ic_signal_24)
                FeatureSwitch(app, Feature.HIDE_MOBILE_ACTIVITY, R.string.sw_hide_activity, R.string.sw_hide_activity_summary, R.drawable.ic_swap_vert_24)
                FeatureSwitch(app, Feature.HIDE_VOWIFI, R.string.sw_hide_vowifi, R.string.sw_hide_vowifi_summary, R.drawable.ic_visibility_off_24)
                FeatureSwitch(app, Feature.RECORDER_ISLAND, R.string.sw_recorder, R.string.sw_recorder_summary, R.drawable.ic_screen_record_24)
            }
        }
        item(key = "sidebarTitle") { SmallTitle(text = stringResource(R.string.section_sidebar)) }
        item(key = "sidebar") {
            MiuixCard {
                FeatureSwitch(app, Feature.SIDEBAR_GLASS, R.string.sw_sidebar_glass, R.string.sw_sidebar_glass_summary, UiR.drawable.ic_layers_24)
                ArrowPreference(
                    title = stringResource(R.string.glass_title),
                    summary = stringResource(R.string.glass_summary),
                    startAction = { MiuixRowIcon(R.drawable.ic_tune_24) },
                    onClick = { activity.openGlass() },
                )
            }
        }
        item(key = "applyTitle") { SmallTitle(text = stringResource(R.string.section_apply)) }
        item(key = "apply") {
            MiuixCard {
                ArrowPreference(
                    title = stringResource(R.string.restart_apps),
                    summary = stringResource(R.string.restart_apps_summary),
                    startAction = { MiuixRowIcon(R.drawable.ic_sync_alt_24) },
                    enabled = !activity.restarting,
                    onClick = { choosingApps = true },
                )
            }
        }
    }
    RestartDialog(activity, choosingApps) { choosingApps = false }
}

/** Also works without the framework: the setting is then stored and applied once it is connected. */
@Composable
private fun FeatureSwitch(app: App, feature: Feature, @StringRes title: Int, @StringRes summary: Int, @DrawableRes icon: Int) {
    SwitchPreference(
        checked = feature.isOn(app.settings),
        onCheckedChange = { app.update(feature.switched(app.settings, it)) },
        title = stringResource(title),
        summary = stringResource(summary),
        startAction = { MiuixRowIcon(icon) },
    )
}

/** Seven taps on it open the troubleshooting page. */
@Composable
private fun StatusCard(activity: MainActivity, status: ModuleStatus?) {
    val palette = activity.colors
    val onClick = { activity.onStatusTap() }
    val names: @Composable (List<ScopeApplication>) -> String = { apps ->
        apps.map { stringResource(it.title) }.joinToString(stringResource(R.string.list_separator))
    }
    when (status?.state) {
        null -> MiuixStatusCard(palette, StatusMode.LOADING, stringResource(R.string.status_loading), onClick = onClick)
        ModuleStatus.State.ACTIVE -> MiuixStatusCard(
            palette = palette,
            onClick = onClick,
            mode = StatusMode.OK,
            title = stringResource(R.string.status_active),
            text = "v" + AboutInfo.versionName(activity),
            tags = listOfNotNull(status.framework?.let { BannerTag(it, true) }),
        )
        ModuleStatus.State.INACTIVE -> MiuixStatusCard(
            palette = palette,
            onClick = onClick,
            mode = StatusMode.ERROR,
            title = stringResource(R.string.status_inactive),
            text = stringResource(R.string.status_inactive_text),
        )
        // Restarting would not help here
        ModuleStatus.State.NOT_IN_SCOPE -> MiuixStatusCard(
            palette = palette,
            onClick = onClick,
            mode = StatusMode.ERROR,
            title = stringResource(R.string.status_not_in_scope),
            text = stringResource(R.string.status_not_in_scope_text, names(status.missing)),
        )
        ModuleStatus.State.RESTART -> MiuixStatusCard(
            palette = palette,
            onClick = onClick,
            mode = StatusMode.ERROR,
            title = stringResource(R.string.status_restart),
            text = stringResource(R.string.status_restart_text, names(status.outdated)),
            actionText = stringResource(R.string.restart_now),
            onAction = { activity.restart(status.outdated) },
        )
    }
}

/** Lets the user choose which apps to restart, starting with those that need it. */
@Composable
private fun RestartDialog(activity: MainActivity, show: Boolean, onDismiss: () -> Unit) {
    var selected by remember(show) {
        val needed = activity.app.settings.requiredApps
        mutableStateOf(needed.ifEmpty { setOf(ScopeApplication.SYSTEM_UI) }.filter { it.isInstalled(activity) }.toSet())
    }
    AppDialog(
        show = show,
        title = stringResource(R.string.restart_apps),
        summary = stringResource(R.string.restart_apps_text),
        onDismiss = onDismiss,
        confirmText = stringResource(R.string.restart_now),
        confirmEnabled = selected.isNotEmpty(),
        onConfirm = {
            onDismiss()
            activity.restart(selected)
        },
    ) {
        Column {
            ScopeApplication.entries.forEach { target ->
                CheckboxPreference(
                    title = stringResource(target.title),
                    checked = target in selected,
                    onCheckedChange = { selected = if (it) selected + target else selected - target },
                    enabled = target.isInstalled(activity),
                )
            }
        }
    }
}

@Composable
private fun RestartErrorDialog(activity: MainActivity) {
    val error = activity.restartError
    AppDialog(
        show = error != null,
        title = stringResource(R.string.restart_failed),
        summary = rememberLast(error),
        onDismiss = { activity.restartError = null },
        onConfirm = { activity.restartError = null },
        dismissText = null,
    )
}

/** Says which features were turned off because an app is older than they need. */
@Composable
private fun VersionDialog(app: App) {
    val issues = rememberLast(app.versionIssues.ifEmpty { null }).orEmpty()
    val lines = issues.map { issue ->
        val required = issue.required
        stringResource(
            R.string.version_issue,
            stringResource(required.featureName),
            stringResource(required.app.title),
            required.minimum.toString(),
            issue.installed?.toString() ?: stringResource(R.string.not_installed),
        )
    }
    AppDialog(
        show = app.versionIssues.isNotEmpty(),
        title = stringResource(R.string.version_issue_title),
        summary = lines.joinToString("\n\n"),
        onDismiss = { app.dismissVersionIssues() },
        onConfirm = { app.dismissVersionIssues() },
        dismissText = null,
    )
}

// -------------------------------------------------------------------------------------------------
// Settings
// -------------------------------------------------------------------------------------------------

@Composable
private fun SettingsPage(
    activity: MainActivity,
    bottom: Dp,
    backdrop: LayerBackdrop,
    backStack: NavBackStack,
) {
    SettingsNavigation(backStack) { page ->
        val navigator = LocalNavigator.current
        when (page) {
            "personalize" -> ThemePage(
                activity = activity,
                showLanguage = true,
                dynamicColor = ThemeConfig.dynamicColor,
                onDynamicColorChange = {
                    ThemeConfig.setDynamicColor(activity, it)
                    activity.recreate()
                },
                navigateBack = { navigator.pop() },
            )
            "about" -> AboutPage(
                activity = activity,
                isDark = isSystemInDarkTheme(),
                onBack = { navigator.pop() },
                onOpenLicenses = { navigator.push(SettingsRoute("licenses")) },
            )
            "licenses", PROJECT_LICENSE -> LicensesPage(
                activity = activity,
                page = page,
                onBack = { navigator.pop() },
                onOpenText = { navigator.push(SettingsRoute(it)) },
            )
            "updates" -> MiuixPage(
                title = stringResource(R.string.section_updates),
                bottomPadding = bottom,
                onBack = { navigator.pop() },
            ) {
                item(key = "updates") { UpdateSettings(activity, backdrop) }
            }
            else -> MiuixPage(
                title = stringResource(R.string.tab_settings),
                bottomPadding = bottom,
            ) {
                item(key = "categories") {
                    MiuixCard(modifier = Modifier.padding(top = 8.dp)) {
                        CategoryRow(R.string.section_personalize, UiR.drawable.ic_palette_24) { navigator.push(SettingsRoute("personalize")) }
                        CategoryRow(R.string.section_updates, R.drawable.ic_sync_alt_24) { navigator.push(SettingsRoute("updates")) }
                        CategoryRow(R.string.row_status, R.drawable.ic_monitor_heart_24) { activity.openSystemStatus() }
                    }
                }
                item(key = "about") {
                    MiuixCard {
                        ArrowPreference(
                            title = stringResource(R.string.section_about),
                            startAction = { MiuixRowIcon(R.drawable.ic_info_24) },
                            endActions = {
                                Text(
                                    text = AboutInfo.versionName(activity).orEmpty(),
                                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                            onClick = { navigator.push(SettingsRoute("about")) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryRow(@StringRes title: Int, @DrawableRes icon: Int, onClick: () -> Unit) {
    ArrowPreference(
        title = stringResource(title),
        startAction = { MiuixRowIcon(icon) },
        onClick = onClick,
    )
}

@Composable
private fun UpdateSettings(activity: MainActivity, backdrop: LayerBackdrop) {
    var nightly by remember { mutableStateOf(UpdateChecker.isNightly(activity)) }
    var startup by remember { mutableStateOf(UpdateChecker.checkAtStartup(activity)) }
    var autoInstall by remember { mutableStateOf(UpdateChecker.autoInstall(activity)) }
    MiuixCard(modifier = Modifier.padding(top = 8.dp)) {
        SwitchPreference(
            title = stringResource(R.string.update_startup),
            checked = startup,
            onCheckedChange = {
                startup = it
                UpdateChecker.setCheckAtStartup(activity, it)
            },
        )
        VersionedDropdownPreference(
            title = stringResource(R.string.update_channel),
            backdrop = backdrop,
            items = listOf("Stable", "Nightly"),
            selectedIndex = if (nightly) 1 else 0,
            onSelectedIndexChange = {
                nightly = it == 1
                UpdateChecker.setNightly(activity, nightly)
            },
        )
        SwitchPreference(
            title = stringResource(R.string.update_auto_install),
            summary = stringResource(R.string.update_auto_install_summary),
            checked = autoInstall,
            onCheckedChange = {
                autoInstall = it
                UpdateChecker.setAutoInstall(activity, it)
            },
        )
        ArrowPreference(
            title = stringResource(R.string.update_check),
            onClick = { UpdateChecker.check(activity) },
        )
    }
}
