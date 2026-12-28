// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedModule
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Adds the volume of each playing app to the expanded volume panel, like OS 4.100. The apps get real
 * columns of the panel, so they look and animate like the ones of the system.
 */
internal class MultiAppVolumeHooks(private val module: XposedModule) {
    /** The additional columns of one panel. */
    private class Panel(context: Context) {
        val pager = VolumePager(context)
        val columns = ArrayList<Any>()
        var active = false
    }

    private val hooked = ConcurrentHashMap.newKeySet<Class<*>>()
    private val panels = Collections.synchronizedMap(WeakHashMap<Any, Panel>())
    private val appColumns = Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()))
    private lateinit var preferences: SharedPreferences
    private val enabled get() = preferences.getBoolean(KEY_OS4100_MULTI_APP_VOLUME_OPT, false)

    // How the expanded panel is laid out. The size functions of the panel are static, so these are, too.
    @Volatile
    private var fullPage = false

    @Volatile
    private var hasIndicator = false

    /** The value that the system had, while it is changed. */
    private var originalNotificationSingle: Boolean? = null

    fun install(loader: ClassLoader, preferences: SharedPreferences) {
        listOf(CONTROLLER, COLUMN, DIALOG_SIZES).forEach { name ->
            runCatching { loader.loadClass(name) }.onSuccess { onPluginClassLoaded(it, preferences) }
        }
    }

    fun onPluginClassLoaded(type: Class<*>, preferences: SharedPreferences) {
        val install: (Class<*>) -> Unit = when (type.name) {
            CONTROLLER -> ::hookController
            COLUMN -> ::hookColumn
            DIALOG_SIZES -> ::hookSizes
            else -> return
        }
        if (!hooked.add(type)) return
        this.preferences = preferences
        module.installHooks("volume ${type.simpleName}") { install(type) }
    }

    private fun hookEach(type: Class<*>, parameterCount: Int, vararg names: String, hooker: (Chain) -> Any?) {
        val methods = type.declaredMethods.filter { it.name in names && it.parameterCount == parameterCount }
        check(methods.isNotEmpty()) { "${type.simpleName}.${names.joinToString()} not found" }
        methods.forEachIndexed { index, method -> module.intercept(method, "volume-${method.name}-$index", hooker) }
    }

    private fun hookController(type: Class<*>) {
        // OS 4.100 already has this feature
        if (type.declaredFields.any { it.name == "mAppVolumeColumnManager" }) return

        hookEach(type, 3, "updateExpandedH") { chain ->
            val controller = chain.thisObject
            val expand = enabled && chain.getArg(0) == true
            // The panel must know its size before it expands, or the first frame is wrong
            val apps: List<PlayingApp> = if (expand) prepareLayout(controller) else emptyList()
            if (!expand) {
                // The system moves the columns out of the expanded panel only if the state changes or it is forced to
                val systemMovesColumns = isExpanded(controller) || chain.getArg(2) == true
                removeApps(controller, intoExpanded = systemMovesColumns)
            }
            val result = chain.proceed()
            if (expand) {
                if (apps.isEmpty()) removeApps(controller, intoExpanded = true)
                else runCatching { showApps(controller, apps) }
                    .onFailure {
                        module.warn("could not show the volume of apps", it)
                        removeApps(controller, intoExpanded = true)
                    }
            }
            result
        }
        hookEach(type, 2, "shouldBeVisibleH") { chain ->
            if (enabled && chain.getArg(0) in appColumns) isExpanded(chain.thisObject) else chain.proceed()
        }
        // dismissH can delay or refuse the request. This method starts the animation, after which
        // the system calls updateExpandedH(false).
        runCatching { module.deoptimize(type.getDeclaredMethod("dismissH", Integer.TYPE)) }
        hookEach(type, 1, "dismissVolumePanel") { chain ->
            activePanel(chain.thisObject)?.pager?.fadeOut(animated = chain.getArg(0) != REASON_WITHOUT_ANIMATION)
            chain.proceed()
        }
        hookEach(type, 1, "showVolumePanelH") { chain ->
            val controller = chain.thisObject
            if (isExpanded(controller)) activePanel(controller)?.pager?.show() else removeApps(controller, intoExpanded = false)
            chain.proceed()
        }
        hookEach(type, 1, "updateColumnH") { chain ->
            val result = chain.proceed()
            if (enabled && isExpanded(chain.thisObject)) {
                panels[chain.thisObject]?.columns?.forEach { viewOf(it)?.visibility = View.VISIBLE }
            }
            result
        }
    }

    /** Keeps the system from giving the columns of apps the icon of an audio stream. */
    private fun hookColumn(type: Class<*>) {
        if (type.declaredMethods.any { it.name == "isAppVolume" }) return
        val names = setOf("updateIconColor", "updateIcon", "sharedSliderRatio")
        type.declaredMethods.filter { it.name in names }.forEachIndexed { index, method ->
            module.intercept(method, "volume-column-${method.name}-$index") { chain ->
                if (enabled && chain.thisObject in appColumns) null else chain.proceed()
            }
        }
    }

    /** Makes room for four columns and the page indicator. The arguments are context, dialog, expanded or full page. */
    private fun hookSizes(type: Class<*>) {
        hookEach(type, 3, "getVolumeViewWidth", "getWidth", "getRingerModeLayoutWidth") { chain ->
            if (enabled && fullPage && chain.getArg(1) == true) chain.proceed(arrayOf(chain.getArg(0), true, true))
            else chain.proceed()
        }
        hookEach(type, 3, "getHeight") { chain ->
            val height = chain.proceed()
            val context = chain.getArg(0) as? Context
            if (enabled && hasIndicator && chain.getArg(1) == true && chain.getArg(2) == true && context != null) {
                height as Int + dp(context, 11f)
            } else {
                height
            }
        }
        hookEach(type, 2, "getRingerModeLayoutMarginTop") { chain ->
            val context = chain.getArg(0) as? Context
            if (enabled && hasIndicator && chain.getArg(1) == true && context != null) dp(context, 4f) else chain.proceed()
        }
    }

    private fun isExpanded(controller: Any?) = readField(controller, "mExpanded") == true

    private fun activePanel(controller: Any?) = panels[controller]?.takeIf { it.active }

    /** Returns the apps to show and sets the size for them. */
    private fun prepareLayout(controller: Any): List<PlayingApp> {
        val context = readField(controller, "mContext") as? Context
        val apps: List<PlayingApp> = if (context == null || readField(controller, "mNeedShowDialog") == false) emptyList()
        else AppVolumes(context).playingApps()
        // Media, ringtone and alarm are always visible in the expanded panel, notifications sometimes
        val systemColumns = (readField(controller, "mColumns") as? List<*>).orEmpty()
            .count { it !in appColumns && invokeIfPresent(it, "getImportant") == true }
            .coerceAtLeast(3)
        setLayout(if (apps.isEmpty()) 0 else systemColumns + apps.size)
        if (apps.isNotEmpty()) overrideNotificationSingle(controller, fullPage)
        return apps
    }

    private fun setLayout(columns: Int) {
        fullPage = columns >= COLUMNS_PER_PAGE
        hasIndicator = pageCount(columns) > 1
    }

    /** The panel uses its own layout for four columns when notifications have a separate one. */
    private fun overrideNotificationSingle(controller: Any, value: Boolean?) {
        runCatching {
            val field = pluginClass(controller, "Util").getDeclaredField("sIsNotificationSingle").apply { isAccessible = true }
            if (value != null) {
                if (originalNotificationSingle == null) originalNotificationSingle = field.getBoolean(null)
                field.setBoolean(null, value)
            } else {
                originalNotificationSingle?.let { field.setBoolean(null, it) }
                originalNotificationSingle = null
            }
        }
    }

    private fun showApps(controller: Any, apps: List<PlayingApp>) {
        val context = readField(controller, "mContext") as Context
        @Suppress("UNCHECKED_CAST")
        val columns = readField(controller, "mColumns") as MutableList<Any>
        val expanded = readField(readField(controller, "mVolumeColumns"), "mColumnsExpanded") as ViewGroup
        val volumeView = readField(controller, "mVolumeView") as ViewGroup
        val parent = expanded.parent as ViewGroup

        val panel = panels.getOrPut(controller) { Panel(context) }
        panel.active = true
        removeColumns(panel, columns)
        apps.forEachIndexed { index, app -> panel.columns += createColumn(controller, expanded, index, app) }
        columns.addAll(columns.size.coerceAtMost(1), panel.columns)

        val visible = columns.mapNotNull { column ->
            viewOf(column)?.takeIf { column in appColumns || it.visibility == View.VISIBLE }?.let { column to it }
        }
        setLayout(visible.size)
        val pageWidth = size(controller, "getVolumeViewWidth", fullPage).takeIf { it > 0 } ?: dp(context, 312f)
        resizeColumns(controller, visible, pageWidth)
        resizePanel(controller, volumeView, pageWidth)

        val pager = panel.pager
        if (pager.parent !== parent) {
            (pager.parent as? ViewGroup)?.removeView(pager)
            parent.addView(pager, FrameLayout.LayoutParams(pageWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
        resize(pager, pageWidth)
        addIndicator(volumeView, pager.indicator)
        expanded.visibility = View.GONE
        pager.show(visible.map { it.second }, pageWidth)

        // The animation places the columns relative to the first page, so it cannot handle the others
        setAnimatedColumns(volumeView, if (hasIndicator) visible.take(COLUMNS_PER_PAGE).map { it.first } else columns)
        invokeIfPresent(volumeView, "updateVolumePanelSize")
        volumeView.requestLayout()
    }

    private fun createColumn(controller: Any, container: ViewGroup, index: Int, app: PlayingApp): Any {
        val type = pluginClass(controller, "VolumeColumn")
        val column = type.getDeclaredConstructor().newInstance()
        appColumns += column
        // Start as collapsed: the change to expanded below is what clips the corners
        requireMethod(type, "initColumn", 6).invoke(column, container.context, container, FIRST_STREAM_ID + index, true, true, false)
        // Without this listener, touching the slider crashes the panel
        requireMethod(controller.javaClass, "initAnimListener", 1).invoke(controller, column)

        val view = viewOf(column)
        if (invokeIfPresent(view, "isBackdropBlurSupported") == true) invokeIfPresent(view, "setBlurEnabled", false)
        invokeIfPresent(column, "setSliderResource", true)
        runCatching {
            type.getDeclaredMethod("setRadius", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(column, true)
        }
        invokeIfPresent(column, "setSliderTintColorList", true)
        invokeIfPresent(column, "setSliderBlendColor", true)
        listOf("setSliderSize", "setProgressViewBgSize", "setProgressViewSize").forEach { invokeIfPresent(column, it, true, true) }
        view?.background = null

        (invokeIfPresent(column, "getIcon") as? ImageView)?.apply {
            setImageDrawable(app.icon)
            imageTintList = null
            foreground = app.badge
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val progress = invokeIfPresent(column, "getProgressView")
        (invokeIfPresent(column, "getSlider") as? SeekBar)?.let { slider ->
            slider.contentDescription = app.name
            slider.max = 100
            slider.progress = (app.volume * 100).roundToInt()
            invokeIfPresent(progress, "setMaxLevel", 100)
            invokeIfPresent(progress, "toProgressWithAnim", false, slider)
        }
        val worker = readField(controller, "mWorkerHandler") as? Handler ?: Handler(Looper.getMainLooper())
        requireMethod(type, "setOnSeekBarChangeListener", 1)
            .invoke(column, SliderListener(column, progress, app, AppVolumes(container.context), worker))
        return column
    }

    private class SliderListener(
        private val column: Any,
        private val progressView: Any?,
        private val app: PlayingApp,
        private val volumes: AppVolumes,
        private val worker: Handler,
    ) : SeekBar.OnSeekBarChangeListener {
        private var lastVolume = Float.NaN
        private var lastWrite = 0L

        private fun volume(slider: SeekBar) = slider.progress.toFloat() / slider.max.coerceAtLeast(1)

        override fun onProgressChanged(slider: SeekBar, progress: Int, fromUser: Boolean) {
            invokeIfPresent(progressView, "toProgressWithAnim", fromUser, slider)
            if (!fromUser) return
            val volume = volume(slider)
            val atEnd = progress <= slider.min || progress >= slider.max
            val now = SystemClock.uptimeMillis()
            if (volume == lastVolume || !atEnd && now - lastWrite < WRITE_INTERVAL_MS) return
            lastVolume = volume
            lastWrite = now
            worker.post { volumes.setVolume(app, volume) }
            if (atEnd) slider.performHapticFeedback(HAPTIC_SLIDER_END)
        }

        override fun onStartTrackingTouch(slider: SeekBar) {
            invokeIfPresent(column, "setTracking", true)
        }

        override fun onStopTrackingTouch(slider: SeekBar) {
            invokeIfPresent(column, "setTracking", false)
            invokeIfPresent(column, "setUserAttempt", SystemClock.uptimeMillis())
            lastVolume = Float.NaN
            lastWrite = 0L
            val volume = volume(slider)
            worker.post {
                volumes.setVolume(app, volume)
                volumes.saveVolume(app, volume)
            }
        }
    }

    private fun resizeColumns(controller: Any, columns: List<Pair<Any, View>>, pageWidth: Int) {
        val context = readField(controller, "mContext") as Context
        val perPage = if (fullPage) COLUMNS_PER_PAGE else 3
        val gaps = perPage - 1
        val space = (pageWidth - perPage * columnWidth(controller, context)).coerceAtLeast(0)
        columns.forEachIndexed { index, (column, view) ->
            // The first gaps share the pixels that are left over
            val position = index % perPage
            val margin = if (position < gaps) space / gaps + (if (position < space % gaps) 1 else 0) else 0
            if (findMethod(column.javaClass, "setSize", 3) != null) invokeIfPresent(column, "setSize", true, fullPage, margin)
            else invokeIfPresent(column, "setSize", true, fullPage)
            view.visibility = View.VISIBLE
            view.alpha = 1f
            view.translationX = 0f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
                it.marginStart = 0
                it.leftMargin = 0
                it.marginEnd = margin
                it.rightMargin = margin
                view.layoutParams = it
            }
        }
    }

    private fun resizePanel(controller: Any, volumeView: ViewGroup, width: Int) {
        resize(volumeView, width)
        (readField(controller, "mExpandBgView") as? View)
            ?.let { resize(it, size(controller, "getWidth", fullPage), size(controller, "getHeight", true)) }
        (readField(controller, "mRingerModeLayout") as? View)?.let {
            resize(it, size(controller, "getRingerModeLayoutWidth", fullPage))
            invokeIfPresent(it, "updateResources")
        }
    }

    /** Sizes that are 0 stay as they are. */
    private fun resize(view: View, width: Int, height: Int = 0) {
        val params = view.layoutParams ?: return
        val newWidth = if (width == 0) params.width else width
        val newHeight = if (height == 0) params.height else height
        if (params.width == newWidth && params.height == newHeight) return
        params.width = newWidth
        params.height = newHeight
        view.layoutParams = params
    }

    /** A size from the resources of the expanded panel, or 0. */
    private fun size(controller: Any, name: String, flag: Boolean): Int = runCatching {
        requireMethod(pluginClass(controller, "MiuiVolumeDialogRes"), name, 3)
            .invoke(null, readField(controller, "mContext"), true, flag) as Int
    }.getOrDefault(0)

    private fun columnWidth(controller: Any, context: Context): Int {
        val width = runCatching {
            requireMethod(pluginClass(controller, "VolumeColumnRes"), "getWidth", 4).invoke(null, context, true, true, fullPage) as Int
        }.getOrDefault(0)
        if (width > 0) return width
        val id = context.resources.getIdentifier("miui_volume_column_width", "dimen", "miui.systemui.plugin")
        return if (id != 0) context.resources.getDimensionPixelSize(id) else dp(context, 56f)
    }

    /** Between the columns and the ringer buttons. */
    private fun addIndicator(volumeView: ViewGroup, indicator: View) {
        if (indicator.parent === volumeView) return
        (indicator.parent as? ViewGroup)?.removeView(indicator)
        val index = (0 until volumeView.childCount).firstOrNull {
            runCatching { volumeView.resources.getResourceEntryName(volumeView.getChildAt(it).id) }.getOrNull() == "miui_volume_ringer_layout"
        } ?: -1
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(volumeView.context, 21f))
        params.gravity = Gravity.CENTER_HORIZONTAL
        volumeView.addView(indicator, index, params)
    }

    private fun setAnimatedColumns(volumeView: View, columns: List<Any>) {
        runCatching { volumeView.javaClass.getMethod("setVolumeColumns", List::class.java).invoke(volumeView, columns) }
            .onFailure { module.warn("could not set the animated volume columns", it) }
    }

    /** Removes the columns of apps and puts the ones of the system back into the expanded or collapsed panel. */
    private fun removeApps(controller: Any, intoExpanded: Boolean) {
        val panel = activePanel(controller) ?: return
        panel.active = false
        setLayout(0)
        overrideNotificationSingle(controller, null)
        panel.pager.hide()
        @Suppress("UNCHECKED_CAST")
        val columns = readField(controller, "mColumns") as? MutableList<Any> ?: return
        val containers = readField(controller, "mVolumeColumns")
        val expanded = readField(containers, "mColumnsExpanded") as? ViewGroup
        val collapsed = readField(containers, "mColumnsCollapsed") as? ViewGroup
        val volumeView = readField(controller, "mVolumeView") as? ViewGroup
        removeColumns(panel, columns)
        val target = if (intoExpanded) expanded else collapsed
        if (target != null) columns.mapNotNull(::viewOf).filter { it.parent !== target }.forEach {
            (it.parent as? ViewGroup)?.removeView(it)
            target.addView(it)
        }
        if (volumeView != null) {
            setAnimatedColumns(volumeView, columns)
            resize(volumeView, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        expanded?.visibility = View.VISIBLE
        collapsed?.visibility = View.VISIBLE
    }

    private fun removeColumns(panel: Panel, columns: MutableList<Any>) {
        for (column in panel.columns) {
            columns.remove(column)
            viewOf(column)?.let { (it.parent as? ViewGroup)?.removeView(it) }
            invokeIfPresent(column, "release")
            appColumns.remove(column)
        }
        panel.columns.clear()
    }

    private fun viewOf(column: Any): View? = invokeIfPresent(column, "getView") as? View ?: readField(column, "view") as? View

    private fun pluginClass(controller: Any, name: String) = controller.javaClass.classLoader!!.loadClass("$PACKAGE.$name")

    private companion object {
        const val PACKAGE = "com.android.systemui.miui.volume"
        const val CONTROLLER = "$PACKAGE.VolumePanelViewController"
        const val COLUMN = "$PACKAGE.VolumeColumn"
        const val DIALOG_SIZES = "$PACKAGE.MiuiVolumeDialogRes"
        /** Higher than the ids of all audio streams. */
        const val FIRST_STREAM_ID = 1000
        const val REASON_WITHOUT_ANIMATION = 8
        const val WRITE_INTERVAL_MS = 40L
        const val HAPTIC_SLIDER_END = 268435460
    }
}
