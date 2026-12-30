// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * The signal icons in the status bar: draws the signal of two SIM cards as one stacked icon, and hides
 * the arrows for mobile data activity and the VoWiFi icons.
 *
 * The stacked icon goes into the icon of the card used for data, so that the network type and the arrows
 * next to it belong to that card. The icon of the other card is hidden.
 */
internal class StatusBarHooks(private val module: XposedModule) {
    /** [isData] is what the controller last reported. It can be outdated, or true for both cards. */
    private class Subscription(val slot: Int, val isData: Boolean?, val level: Int)

    /** The mobile icon of one SIM card. The status bar and the lock screen have their own ones. */
    private class MobileIcon(val root: ViewGroup, var signal: ImageView, var subscriptionId: Int) {
        var signalContainer: ViewGroup? = null
        /** The network type in front of the signal, and as separate text. */
        var type: ImageView? = null
        var typeText: TextView? = null
        var colorFlow: Any? = null
        var stackedContainer: FrameLayout? = null
        var stackedSignal: ImageView? = null
        var originalTypeAnchor: TypeAnchor? = null
        var refreshPending = false
        /** Visibility of the root before it was hidden, or null when it is not hidden. */
        var hiddenVisibility: Int? = null
    }

    private class TypeAnchor(val endToStart: Int?, val topToTop: Int?, val marginEnd: Int, val marginTop: Int)

    private lateinit var preferences: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    private val stackedEnabled get() = preferences.getBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, false)

    // The controllers call from a background thread
    private val lock = Any()
    private val subscriptions = LinkedHashMap<Int, Subscription>()
    private val icons = WeakHashMap<ViewGroup, MobileIcon>()
    private var networkController: Any? = null
    private var observingSystem = false

    // The telephony service holds its callbacks weakly
    private val dataCallback = object : TelephonyCallback(), TelephonyCallback.ActiveDataSubscriptionIdListener {
        override fun onActiveDataSubscriptionIdChanged(subId: Int) = refreshAll()
    }

    // Only used on the main thread. The value is the visibility that the system UI asked for.
    private val arrows = WeakHashMap<ImageView, Int>()
    private var arrowId = View.NO_ID
    private var hideArrows = false
    private var changingArrow = false

    // Only used on the main thread. The value is whether the system UI wants to show the icon.
    private val vowifiIcons = WeakHashMap<View, Boolean>()
    private var vowifiId = 0
    private var hideVowifi = false
    private var setChildVisible: Method? = null

    // The preferences hold their listeners weakly
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == KEY_HIDE_MOBILE_ACTIVITY) main.post(::updateArrows)
        if (key == null || key == KEY_HIDE_VOWIFI) main.post(::updateVowifi)
        if (key == null || key == KEY_STACKED_MOBILE_SIGNAL_ENABLED) refreshAll()
    }

    fun install(loader: ClassLoader, preferences: SharedPreferences) {
        if (this::preferences.isInitialized) return
        this.preferences = preferences
        hideArrows = preferences.getBoolean(KEY_HIDE_MOBILE_ACTIVITY, false)
        hideVowifi = preferences.getBoolean(KEY_HIDE_VOWIFI, false)
        preferences.registerOnSharedPreferenceChangeListener(listener)
        module.installHooks("signal visibility") { hookVisibility() }
        module.installHooks("VoWiFi icons") { hookVowifi(loader) }
        module.installHooks("signal subscriptions") { hookSubscriptions(loader) }
        module.installHooks("signal icons") { hookIcons(loader) }
        module.installHooks("signal type position") { hookTypePosition(loader) }
        module.installHooks("signal images") { hookImages() }
        module.installHooks("signal colors") { hookColors(loader) }
    }

    private fun hookVisibility() {
        val setVisibility = View::class.java.getMethod("setVisibility", Int::class.javaPrimitiveType)
        module.intercept(setVisibility, "signal-visibility") { chain ->
            val view = chain.thisObject
            val hide = when {
                view is ImageView && view.id == arrowId && isMainThread() && !changingArrow && view in arrows -> {
                    arrows[view] = chain.getArg(0) as Int
                    hideArrows
                }
                view is ViewGroup && chain.getArg(0) != View.GONE -> synchronized(lock) { icons[view]?.hiddenVisibility != null }
                else -> false
            }
            if (hide) chain.proceedWith(view!!, arrayOf(View.GONE)) else chain.proceed()
        }
    }

    private fun isMainThread() = Looper.myLooper() == Looper.getMainLooper()

    private fun addArrow(root: ViewGroup) {
        val arrow = findView(root, "mobile_left_mobile_inout") as? ImageView ?: return
        arrowId = arrow.id
        if (arrows.putIfAbsent(arrow, arrow.visibility) == null && hideArrows) showArrow(arrow, View.GONE)
    }

    private fun updateArrows() {
        hideArrows = preferences.getBoolean(KEY_HIDE_MOBILE_ACTIVITY, false)
        arrows.toMap().forEach { (arrow, requested) -> showArrow(arrow, if (hideArrows) View.GONE else requested) }
    }

    private fun showArrow(arrow: ImageView, visibility: Int) {
        changingArrow = true
        try {
            arrow.visibility = visibility
        } finally {
            changingArrow = false
        }
    }

    /**
     * The system UI shows and hides the icons next to the signal with this method. It does nothing for an
     * icon that is already gone, so hooking setVisibility would miss some of the changes.
     */
    private fun hookVowifi(loader: ClassLoader) {
        val container = loader.loadClass("com.android.systemui.statusbar.views.MobileSignalAnimatorContainer")
        val method = requireMethod(container, "setChildVisible", 2)
        module.intercept(method, "signal-vowifi") { chain ->
            val view = chain.getArg(0) as? View
            if (view == null || !isVowifi(view)) return@intercept chain.proceed()
            val requested = chain.getArg(1) as Boolean
            vowifiIcons[view] = requested
            chain.proceed(arrayOf(view, requested && !hideVowifi))
        }
        setChildVisible = method
    }

    private fun isVowifi(view: View): Boolean {
        if (vowifiId == 0) {
            vowifiId = view.resources.getIdentifier("mobile_vowifi", "id", ScopeApplication.SYSTEM_UI.packageName)
        }
        return vowifiId != 0 && view.id == vowifiId
    }

    private fun updateVowifi() {
        hideVowifi = preferences.getBoolean(KEY_HIDE_VOWIFI, false)
        val method = setChildVisible ?: return
        // This goes through the hook, which applies the setting
        vowifiIcons.toMap().forEach { (view, requested) ->
            val container = view.parent?.takeIf(method.declaringClass::isInstance) ?: return@forEach
            runCatching { method.invoke(container, view, requested) }
                .onFailure { module.warn("could not update a VoWiFi icon", it) }
        }
    }

    private fun hookSubscriptions(loader: ClassLoader) {
        val controller = loader.loadClass("com.android.systemui.statusbar.connectivity.MobileSignalController")
        listOf(requireMethod(controller, "notifyListeners", 1), requireMethod(controller, "updateConnectivity", 2)).forEach {
            module.intercept(it, "signal-${it.name}") { chain ->
                val result = chain.proceed()
                updateSubscription(chain.thisObject)
                refreshAll()
                result
            }
        }
        val network = loader.loadClass("com.android.systemui.statusbar.connectivity.NetworkControllerImpl")
        module.intercept(requireMethod(network, "setCurrentSubscriptionsLocked", 1), "signal-subscriptions") { chain ->
            val result = chain.proceed()
            synchronized(lock) { networkController = chain.thisObject }
            (chain.getArg(0) as? List<*>)?.let(::replaceSubscriptions)
            refreshAll()
            result
        }
    }

    private fun updateSubscription(controller: Any?) {
        val network = readField(controller, "mNetworkController")
        val info = readField(controller, "mSubscriptionInfo")
        val id = readInt(info, "getSubscriptionId")
        val slot = id?.let { slotOf(info, it) } ?: -1
        val state = readField(controller, "mCurrentState")
        val isData = readField(state, "dataSim") as? Boolean
        val level = (readField(state, "level") as? Number)?.toInt()?.coerceIn(0, 4) ?: 0
        synchronized(lock) {
            if (network != null) networkController = network
            if (id != null && slot >= 0) subscriptions[id] = Subscription(slot, isData, level)
        }
    }

    private fun replaceSubscriptions(infos: List<*>) = synchronized(lock) {
        val previous = subscriptions.toMap()
        subscriptions.clear()
        for (info in infos) {
            val id = readInt(info, "getSubscriptionId") ?: continue
            val slot = slotOf(info, id)
            if (slot >= 0) {
                subscriptions[id] = Subscription(slot, previous[id]?.isData, previous[id]?.level ?: 0)
            }
        }
    }

    private fun slotOf(info: Any?, id: Int) = readInt(info, "getSimSlotIndex") ?: SubscriptionManager.getSlotIndex(id)

    private fun readInt(target: Any?, method: String) = (invokeIfPresent(target, method) as? Number)?.toInt()

    /** The card used for data now, or null when there is none. */
    private fun dataSubscriptionId(): Int? =
        listOf(SubscriptionManager.getActiveDataSubscriptionId(), SubscriptionManager.getDefaultDataSubscriptionId())
            .firstOrNull(SubscriptionManager::isValidSubscriptionId)

    private fun hookIcons(loader: ClassLoader) {
        val binder = loader.loadClass(MOBILE_BINDER)
        val bind = binder.methods.firstOrNull {
            it.name == "bind" && it.parameterCount > 0 && ViewGroup::class.java.isAssignableFrom(it.parameterTypes[0])
        } ?: throw NoSuchMethodException("${binder.name}.bind")
        module.intercept(bind, "signal-bind") { chain ->
            val binding = chain.proceed()
            (chain.getArg(0) as? ViewGroup)?.let { root ->
                addIcon(root)
                synchronized(lock) { icons[root]?.colorFlow = readField(binding, "\$tintLightColorFlow") }
            }
            binding
        }

        val view = loader.loadClass(MOBILE_VIEW)
        val construct = view.methods.firstOrNull { it.name == "constructAndBind" }
            ?: throw NoSuchMethodException("$MOBILE_VIEW.constructAndBind")
        module.intercept(construct, "signal-construct") { chain ->
            chain.proceed().also { if (it is ViewGroup) addIcon(it) }
        }
        module.intercept(requireMethod(view, "setSubId", 1), "signal-subscription-id") { chain ->
            chain.proceed().also { addIcon(chain.thisObject as ViewGroup) }
        }
        // The status bar reserves space for each icon that says it is visible, whatever its view visibility is
        module.intercept(requireMethod(view, "isIconVisible", 0), "signal-icon-visible") { chain ->
            if (isReplaced(chain.thisObject as ViewGroup)) false else chain.proceed()
        }
    }

    /**
     * The system UI sets the margins of the network type for its own icon, and does so again whenever the
     * type, the font or the display size changes. Keep its values for later and move the type back.
     */
    private fun hookTypePosition(loader: ClassLoader) {
        val method = requireMethod(loader.loadClass(MOBILE_BINDER), "updateMobileTypeLayoutParams", 3)
        module.interceptInlined(method, "signal-type-position") { chain ->
            val result = chain.proceed()
            // Without a name, the method leaves the margins as they are
            if (chain.getArg(1) != null) findIcon { it.type === chain.getArg(2) }?.let(::keepTypePosition)
            result
        }
    }

    private fun keepTypePosition(icon: MobileIcon) {
        val original = icon.originalTypeAnchor ?: return
        val params = icon.type?.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        icon.originalTypeAnchor = TypeAnchor(original.endToStart, original.topToTop, params.marginEnd, params.topMargin)
        moveType(icon)
    }

    private fun addIcon(root: ViewGroup) {
        addArrow(root)
        if (!stackedEnabled) return
        val signal = findView(root, "mobile_signal") as? ImageView ?: return
        val id = readInt(root, "getSubId") ?: (readField(root, "subId") as? Number)?.toInt() ?: return
        if (id < 0) return
        val icon = synchronized(lock) {
            icons[root]?.also {
                it.signal = signal
                it.subscriptionId = id
            }
        } ?: MobileIcon(root, signal, id).also { icon ->
            synchronized(lock) { icons[root] = icon }
            // Views that are not attached yet can lose posted callbacks, so draw the icon then
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = refresh(icon)
                override fun onViewDetachedFromWindow(view: View) = Unit
            })
        }
        findViews(icon)
        observeSystem(root.context)
        (root.parent as? View)?.requestLayout()
        refreshAll()
    }

    private fun findViews(icon: MobileIcon) {
        icon.signalContainer = findView(icon.root, "mobile_signal_container") as? ViewGroup
        icon.type = findView(icon.root, "mobile_type") as? ImageView
        icon.typeText = findView(icon.root, "mobile_type_single") as? TextView
    }

    private fun findView(root: ViewGroup, name: String): View? {
        val id = root.resources.getIdentifier(name, "id", ScopeApplication.SYSTEM_UI.packageName)
        return if (id == 0) null else root.findViewById(id)
    }

    private fun hookImages() {
        val image = ImageView::class.java
        listOf(
            image.getMethod("setImageDrawable", Drawable::class.java),
            image.getMethod("setImageResource", Int::class.javaPrimitiveType),
        ).forEach { method ->
            module.intercept(method, "signal-${method.name}") { chain ->
                chain.proceed().also { if (findIcon { it.signal === chain.thisObject } != null) refreshAll() }
            }
        }
        // The color can change in all of these ways, depending on the version of the system
        val refreshSignal = { view: Any? -> findIcon { it.signal === view }?.let(::refresh) }
        listOf(
            image.getMethod("setImageTintList", ColorStateList::class.java),
            View::class.java.getMethod("refreshDrawableState"),
        ).forEach { method ->
            module.intercept(method, "signal-${method.name}") { chain -> chain.proceed().also { refreshSignal(chain.thisObject) } }
        }
        image.methods.filter { it.name == "setColorFilter" || it.name == "clearColorFilter" }.forEachIndexed { index, method ->
            module.interceptInlined(method, "signal-color-filter-$index") { chain ->
                chain.proceed().also { refreshSignal(chain.thisObject) }
            }
        }
    }

    private fun hookColors(loader: ClassLoader) {
        // Some icons have no tint. The text for the network type then still gets the right color.
        TextView::class.java.methods.filter { it.name == "setTextColor" }.forEachIndexed { index, method ->
            module.interceptInlined(method, "signal-text-color-$index") { chain ->
                chain.proceed().also { findIcon { it.typeText === chain.thisObject }?.let(::refresh) }
            }
        }
        val callbacks = loader.loadClass(MOBILE_VIEW).methods.filter {
            when (it.name) {
                "onDarkChangedWithContrast", "onLightDarkTintChanged" -> it.parameterCount == 3
                "setStaticDrawableColor" -> it.parameterCount == 2
                else -> false
            }
        }
        check(callbacks.isNotEmpty()) { "no color callbacks found" }
        callbacks.forEachIndexed { index, method ->
            module.interceptInlined(method, "signal-dark-color-$index") { chain ->
                chain.proceed().also { synchronized(lock) { icons[chain.thisObject as ViewGroup] }?.let(::refresh) }
            }
        }
    }

    private fun findIcon(matches: (MobileIcon) -> Boolean) = synchronized(lock) { icons.values.firstOrNull(matches) }

    /** Follows the network and the settings that decide which style to show. */
    private fun observeSystem(context: Context) {
        synchronized(lock) {
            if (observingSystem) return
            observingSystem = true
        }
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)
                .registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = refreshAll()
                    override fun onLost(network: Network) = refreshAll()
                    override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refreshAll()
                })
            val observer = object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) = refreshAll()
            }
            (SATELLITE_SETTINGS + STACKED_STYLE_SETTING).forEach {
                context.contentResolver.registerContentObserver(Settings.System.getUriFor(it), false, observer)
            }
        }.onFailure { module.warn("could not observe the network and settings", it) }
        runCatching {
            context.getSystemService(TelephonyManager::class.java).registerTelephonyCallback(context.mainExecutor, dataCallback)
        }.onFailure { module.warn("could not observe the card used for data", it) }
    }

    private fun showsStackedStyle(context: Context): Boolean = stackedEnabled && isDualSim() && isStackedStyleSelected(context) &&
        SATELLITE_SETTINGS.none { Settings.System.getInt(context.contentResolver, it, 0) == 1 }

    private fun isDualSim(): Boolean = synchronized(lock) {
        subscriptions.size >= 2 ||
            (readField(networkController, "mMobileSignalControllers") as? SparseArray<*>)?.let { it.size() >= 2 } == true
    }

    /** Whether the stacked icon of the card used for data replaces this one. */
    private fun isReplaced(root: ViewGroup): Boolean {
        val icon = synchronized(lock) { icons[root] } ?: return false
        return showsStackedStyle(root.context) && isSecondary(icon)
    }

    private fun isSecondary(icon: MobileIcon): Boolean {
        val (dataId) = orderedSubscriptions().firstOrNull() ?: return false
        return icon.subscriptionId != dataId
    }

    private fun refreshAll() = synchronized(lock) { icons.values.toList() }.forEach(::refresh)

    /** Draws the icon again soon, once for all changes that come together. */
    private fun refresh(icon: MobileIcon) {
        if (!icon.root.isAttachedToWindow) return
        synchronized(lock) {
            if (icon.refreshPending) return
            icon.refreshPending = true
        }
        icon.root.post {
            try {
                if (icon.root.isAttachedToWindow) draw(icon)
            } finally {
                synchronized(lock) { icon.refreshPending = false }
            }
        }
    }

    private fun draw(icon: MobileIcon) {
        val stacked = showsStackedStyle(icon.root.context)
        if (stacked && isSecondary(icon)) {
            hideRoot(icon)
            return
        }
        showRoot(icon)
        val levels: List<Int> = if (stacked) orderedSubscriptions().map { it.second } else emptyList()
        if (levels.size < 2 || !addStackedSignal(icon)) {
            removeStackedSignal(icon)
            return
        }
        val color = flowColor(icon)
        val signal = icon.signal
        icon.stackedSignal?.setImageDrawable(StackedSignalDrawable(levels[0], levels[1]).apply {
            alpha = signal.imageAlpha
            state = signal.drawableState
            setTintList(
                color?.let(ColorStateList::valueOf) ?: signal.imageTintList ?: tintOf(signal.drawable)
                    ?: ColorStateList.valueOf(fallbackColor(icon)),
            )
            if (color == null) colorFilter = signal.colorFilter ?: signal.drawable?.colorFilter
        })
        moveType(icon)
        showStackedSignal(icon)
    }

    /** The id and signal of each card, starting with the one used for data. */
    private fun orderedSubscriptions(): List<Pair<Int, Int>> {
        val dataId = dataSubscriptionId()
        return synchronized(lock) {
            val known = dataId in subscriptions
            subscriptions.entries
                .sortedWith(compareBy({ if (known) it.key != dataId else it.value.isData != true }, { it.value.slot }, { it.key }))
                .map { it.key to it.value.level }
        }
    }

    /** Adds the view for the stacked icon next to the original signal. Returns false when that is not possible. */
    private fun addStackedSignal(icon: MobileIcon): Boolean {
        findViews(icon)
        val parent = icon.signalContainer ?: return false
        val width = signalWidth(icon.signal)
        val container = parent.findViewById<FrameLayout>(STACKED_CONTAINER_ID) ?: FrameLayout(parent.context).also { created ->
            created.id = STACKED_CONTAINER_ID
            created.addView(ImageView(parent.context), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            // Copying the ConstraintLayout parameters of the signal would share their internal state with it
            val source = icon.signal.layoutParams
            parent.addView(
                created,
                if (source is ViewGroup.MarginLayoutParams) ViewGroup.MarginLayoutParams(source)
                else ViewGroup.LayoutParams(width, MATCH_PARENT),
            )
            created.layoutParams = created.layoutParams.apply {
                setConstraint(this, "endToEnd", 0)
                setConstraint(this, "startToStart", -1)
                setConstraint(this, "topToTop", 0)
                setConstraint(this, "bottomToBottom", 0)
            }
            // The original signal stays visible until the new one has a size
            created.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    view: View, left: Int, top: Int, right: Int, bottom: Int,
                    oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
                ) {
                    if (right <= left || bottom <= top) return
                    view.removeOnLayoutChangeListener(this)
                    refresh(icon)
                }
            })
        }
        if (container.layoutParams.width != width) {
            container.layoutParams = container.layoutParams.also { it.width = width }
        }
        icon.stackedContainer = container
        icon.stackedSignal = container.getChildAt(0) as ImageView
        return true
    }

    private fun signalWidth(signal: ImageView): Int =
        listOf(signal.width, signal.layoutParams?.width ?: 0, signal.minimumWidth).firstOrNull { it > 0 } ?: dp(signal.context, 18f)

    private fun showStackedSignal(icon: MobileIcon) {
        val container = icon.stackedContainer ?: return
        val ready = container.isAttachedToWindow && container.width > 0 && container.height > 0
        // The arrows are placed relative to the original signal, so it must keep its size
        icon.signal.visibility = if (ready) View.INVISIBLE else View.VISIBLE
        (icon.root.parent as? View)?.requestLayout()
    }

    private fun removeStackedSignal(icon: MobileIcon) {
        val container = icon.stackedContainer ?: return
        restoreType(icon)
        (container.parent as? ViewGroup)?.removeView(container)
        icon.stackedContainer = null
        icon.stackedSignal = null
        showSignal(icon)
    }

    private fun showSignal(icon: MobileIcon) {
        icon.signal.visibility = View.VISIBLE
        icon.signalContainer?.visibility = View.VISIBLE
        icon.signal.requestLayout()
        (icon.root.parent as? View)?.requestLayout()
    }

    /**
     * Moves the network type closer, because the stacked icon is empty at the top left. The margins do not
     * build on those of the system UI, which fit its own icon and may not be set yet.
     */
    private fun moveType(icon: MobileIcon) {
        val type = icon.type ?: return
        val container = icon.stackedContainer ?: return
        val params = type.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (icon.originalTypeAnchor == null) {
            icon.originalTypeAnchor = TypeAnchor(
                constraint(params, "endToStart"), constraint(params, "topToTop"), params.marginEnd, params.topMargin,
            )
        }
        val gap = dp(type.context, 0.5f)
        val width = container.width.takeIf { it > 0 } ?: signalWidth(icon.signal)
        setConstraint(params, "endToStart", container.id)
        setConstraint(params, "topToTop", container.id)
        params.marginEnd = gap - (width * 0.4f).roundToInt()
        params.topMargin = -gap
        type.layoutParams = params
    }

    private fun restoreType(icon: MobileIcon) {
        val original = icon.originalTypeAnchor ?: return
        icon.originalTypeAnchor = null
        val type = icon.type ?: return
        val params = type.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        original.endToStart?.let { setConstraint(params, "endToStart", it) }
        original.topToTop?.let { setConstraint(params, "topToTop", it) }
        params.marginEnd = original.marginEnd
        params.topMargin = original.marginTop
        type.layoutParams = params
    }

    // ConstraintLayout belongs to the class loader of the system UI
    private fun constraint(params: ViewGroup.LayoutParams, name: String) = readField(params, name) as? Int

    private fun setConstraint(params: ViewGroup.LayoutParams, name: String, value: Int) {
        runCatching { findField(params.javaClass, name)?.setInt(params, value) }
    }

    private fun hideRoot(icon: MobileIcon) {
        synchronized(lock) { if (icon.hiddenVisibility == null) icon.hiddenVisibility = icon.root.visibility }
        icon.root.visibility = View.GONE
        (icon.root.parent as? View)?.requestLayout()
    }

    private fun showRoot(icon: MobileIcon) {
        // Clear it first, because the visibility hook reads it
        val previous = synchronized(lock) { icon.hiddenVisibility.also { icon.hiddenVisibility = null } } ?: return
        val root = icon.root
        root.visibility = when (invokeIfPresent(root, "isIconVisible")) {
            true -> View.VISIBLE
            false -> View.GONE
            else -> previous
        }
        if (root.visibility == View.VISIBLE) invokeIfPresent(root, "setVisibleState", 0 /* STATE_ICON */, false)
        showSignal(icon)
    }

    /** The color that the system calculated for the area behind the icon. */
    private fun flowColor(icon: MobileIcon): Int? {
        val colors = invokeIfPresent(icon.colorFlow, "getValue") ?: readField(icon.colorFlow, "value")
        return (readField(colors, "third") as? Number)?.toInt()
    }

    private fun tintOf(drawable: Drawable?) = invokeIfPresent(drawable, "getTintList") as? ColorStateList

    private fun fallbackColor(icon: MobileIcon): Int =
        invokeIfPresent(icon.signal.colorFilter ?: icon.signal.drawable?.colorFilter, "getColor") as? Int
            ?: icon.typeText?.currentTextColor ?: Color.WHITE

    private companion object {
        const val MOBILE_BINDER = "com.android.systemui.statusbar.pipeline.mobile.ui.binder.MiuiMobileIconBinder"
        const val MOBILE_VIEW = "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView"
        const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
        /** Satellite connections have their own icon. */
        val SATELLITE_SETTINGS = listOf("beidou_satellite_state", "satellite_state")
        val STACKED_CONTAINER_ID = View.generateViewId()
    }
}
