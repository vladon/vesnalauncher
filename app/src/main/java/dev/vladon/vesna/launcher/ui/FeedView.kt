package dev.vladon.vesna.launcher.ui

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.net.Uri
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.AppSearch
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.platform.ShortcutHostAccess
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry
import dev.vladon.vesna.launcher.platform.ShortcutSearchKey
import dev.vladon.vesna.launcher.platform.ShortcutSearchSnapshot
import dev.vladon.vesna.launcher.platform.ShortcutSearchSource
import dev.vladon.vesna.launcher.search.searchKey
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderHistory
import dev.vladon.vesna.launcher.settings.currentSearchProfileSerial
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import java.time.DayOfWeek
import java.time.ZonedDateTime
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_TONE_DIFFERENCE
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.settings.paletteScheme
import dev.vladon.vesna.launcher.settings.defaultFeedSurface
import dev.vladon.vesna.launcher.settings.defaultFeedCard
import dev.vladon.vesna.launcher.settings.defaultFeedText
import dev.vladon.vesna.launcher.settings.defaultFeedAccent
import dev.vladon.vesna.launcher.settings.feedSearchMutedColor
import java.util.WeakHashMap
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class FeedColors(context: Context, private val style: SurfaceStyle) {
    val canvas = style.surface ?: defaultFeedSurface(context, true)
    val card = style.surface?.let { shade(it, 0.175f) } ?: defaultFeedCard(context, true)
    private val defaultInk = defaultFeedText(canvas)
    private val requestedAccent = style.accent ?: defaultFeedAccent(context, true)
    val hasCustomAccent: Boolean get() = style.accent != null

    private fun shade(color: Int, amount: Float): Int =
        ColorUtils.blendARGB(color, defaultFeedText(color), amount)

    fun pill(default: Int, base: Int = canvas): Int = when {
        style.accent != null -> ColorUtils.blendARGB(base, style.accent, 0.18f)
        style.surface != null || defaultInk == Color.BLACK -> shade(base, 0.11f)
        else -> default
    }

    fun text(default: Int, background: Int): Int {
        val requested = style.text ?: if (defaultInk == Color.BLACK) Color.BLACK else default
        if (style.text == null && style.minimumTextContrast == MIN_STYLE_TEXT_CONTRAST &&
            style.minimumTextToneDifference == MIN_STYLE_TEXT_TONE_DIFFERENCE &&
            ColorUtils.calculateContrast(requested, background) >= 4.5
        ) return requested
        return style.readableText(requested, background)
    }

    fun accent(background: Int): Int {
        return style.readableText(style.effectiveAccent(requestedAccent, background), background)
    }
}

private enum class FeedPaint {
    CANVAS_TEXT, CANVAS_MUTED, CARD, CARD_TEXT, CARD_MUTED,
    CHIP, CARD_CHIP, ADD, CARD_ACTION, OVERFLOW, SUGGESTION,
}

internal fun feedSuggestionColumns(viewportWidthPx: Int, density: Float, scaledDensity: Float): Int {
    val screenPadding = (18 * density + 0.5f).toInt()
    val availableWidth = viewportWidthPx - 2 * screenPadding
    val cellWidth = maxOf((64 * density + 0.5f).toInt(), (54f * scaledDensity).toInt())
    return (availableWidth / cellWidth).coerceIn(1, 5)
}

/** Search and personal actions in the launcher feed. */
internal class FeedView(
    context: Context,
    private val store: FeedCards,
    private val onLaunch: (LauncherApp) -> Unit,
    private val onSettings: (fromOverflow: Boolean) -> Unit,
    private val onLightSystemBars: (Boolean) -> Unit,
    private val onChooseActions: (LauncherApp, (List<LauncherApp>) -> Unit) -> Unit = { _, result -> result(emptyList()) },
    private val onResolveActions: (List<AppKey>, (List<LauncherApp>) -> Unit) -> Unit = { _, result -> result(emptyList()) },
    private val onSaveCards: (List<FeedCard>, (Boolean) -> Unit) -> Unit = { cards, result -> result(store.save(cards)) },
    private val onConnectCalendar: () -> Unit = {},
    private val onShortcutLaunched: () -> Unit = {},
    private val onPickImages: (FeedImageCollection) -> Unit = {},
    private val feedWidgetHost: FeedWidgetHost? = null,
    private val onPickFeedWidget: (Int) -> Unit = {},
    private val onReleaseFeedWidget: (FeedCardWidget) -> Unit = {},
    private val onReleaseFeedWidgetId: (Int) -> Unit = {},
) : FrameLayout(context) {
    private val screen = column().apply { setPaddingRelative(dp(18), 0, dp(18), dp(16)) }
    private val results = column()
    internal var providerCache = SearchProviderCache(context.applicationContext)
        set(value) {
            require(!isAttachedToWindow)
            field = value
        }
    private val searchDrawerPreferences = DrawerPreferences(context)
    private val feedPreferences = FeedPreferences(context)
    internal var shortcutSource = ShortcutSearchSource(context)
        set(value) {
            require(!isAttachedToWindow)
            field = value
        }
    internal var shortcutHistory = FeedShortcutHistory(context)
        set(value) {
            require(!isAttachedToWindow)
            field = value
        }
    private var shortcutSnapshot: ShortcutSearchSnapshot? = null
    private var shortcutUsage: Map<ShortcutSearchKey, SearchUsage> = emptyMap()
    private var shortcutEligibleSerials: Set<Long> = emptySet()
    private var shortcutPackageRevision: Long = 0
    private var shortcutCatalogueRevision = -1L
    private var shortcutRevision: Long = 0
    private var shortcutJob: Job? = null
    private val shortcutIconJobs = mutableListOf<Job>()
    private var shortcutGeneration = 0
    private var shortcutsLoaded = false
    private var shortcutGrid: LinearLayout? = null
    private var shortcutHost: LinearLayout? = null
    private var displayedShortcuts = emptyList<ShortcutSearchEntry.AndroidShortcut>()
    private var shortcutAccessJob: Job? = null
    private val shortcutVisibleRect = Rect()
    internal var shortcutAccessCheckIntervalMillis = 10_000L
        set(value) {
            require(value > 0 && !isAttachedToWindow)
            field = value
        }
    private var feedResumed = true
    private var shortcutScreenOn = context.getSystemService(PowerManager::class.java)?.isInteractive == true
    private var feedLifecycle: Lifecycle? = null
    private var displayedColumns = 0
    private var initialKeyboardPending = false
    private val stylePreferences = SurfaceStylePreferences(context)
    private val styleValues = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private var feedColors = FeedColors(context, stylePreferences.get(StyleSurface.FEED))
    private val feedPaints = WeakHashMap<View, FeedPaint>()
    private val styleListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || (key.startsWith("style_feed_") && !key.startsWith(SurfaceStylePreferences.FEED_SEARCH_PREFIX))) {
            if (Looper.myLooper() == Looper.getMainLooper()) refreshFeedColors()
            else post { if (isAttachedToWindow) refreshFeedColors() }
        }
        if (key == null || key.startsWith(SurfaceStylePreferences.FEED_SEARCH_PREFIX)) {
            if (Looper.myLooper() == Looper.getMainLooper()) refreshSearchStyle()
            else post { if (isAttachedToWindow) refreshSearchStyle() }
        }
    }
    private var searchExtras: LinearLayout? = null
    private var providerScope: CoroutineScope? = null
    private val mediaCard = FeedMediaCard(context)
    private val calendarCard = FeedCalendarCard(context, onConnect = onConnectCalendar)
    private val destinations = FeedDestinations(context)
    private val imageSelections = FeedImageSelections(context)
    private val query = input(R.string.drawer_search_hint, Color.WHITE, MUTED)
    private val defaultSearchCursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        query.textCursorDrawable?.constantState
    } else null
    private val defaultSearchHandleLeft = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) query.textSelectHandleLeft?.constantState else null
    private val defaultSearchHandleRight = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) query.textSelectHandleRight?.constantState else null
    private val defaultSearchHandle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) query.textSelectHandle?.constantState else null
    private var searchHeader: LinearLayout? = null
    private val activeQuery: String get() = if (stylePreferences.feedSearchEnabled) query.text.toString() else ""
    private val hasSearchQuery: Boolean get() = stylePreferences.feedSearchEnabled && query.text.isNotBlank()
    private var cards = store.load()
    private var cardTime = currentCardTime()
    private var connectionState by mutableStateOf(FeedCardConnectionState())
    private var appsByKey = emptyMap<AppKey, LauncherApp>()
    private var hiddenApps = emptySet<AppKey>()
    private var appSearch = AppSearch(emptyList())
    private var eligibleProfileSerials: Set<Long> = emptySet()
    private var submissionGeneration = 0
    private var chooserGeneration = 0
    private var chooser: AlertDialog? = null
    private var refreshEditor: (() -> Unit)? = null
    private var refreshSaveControls: (() -> Unit)? = null
    private class EditorDraft(
        var index: Int?,
        val fromManager: Boolean,
        var original: FeedCard?,
        var name: String,
        val actions: MutableList<AppKey>,
        var featured: AppKey?,
        val fromAppSearch: Boolean,
        val sourceApp: AppKey?,
        hours: FeedCardHours? = original?.hours,
        conditions: FeedCardConditions = original?.conditions ?: FeedCardConditions(),
        widget: FeedCardWidget? = original?.widget,
    ) {
        var pendingNew: FeedCard? = null
        var pendingWidgetId: Int? = null
        var hours by mutableStateOf(hours)
        var conditions by mutableStateOf(conditions)
        var widget by mutableStateOf(widget)
        fun card() = FeedCard(name, actions.toList(), featured, hours, conditions, widget)
    }
    private var editorDraft: EditorDraft? = null
    private var restoredResultFocus: Pair<AppKey, Boolean>? = null
    private var screenGeneration = 0
    private var cardResolutionGeneration = 0
    private var cardSavePending = false
    private var externalSaveInProgress = false
    private var detached = false
    private var deferredCardRefresh = false
    private var editing = false
    private var managing = false
    private var mediaSettings = false
    private var mediaSettingsView: FeedMediaSettings? = null
    private var pendingImageCollection: FeedImageCollection? = null
    private val weatherSource = OpenMeteoWeatherSource()
    private val weatherStore = FeedWeatherStore(context)
    private var weatherRefreshJob: Job? = null
    private var weatherRefreshFailed = false
    private var weatherSearchJob: Job? = null
    private var weatherRequestGeneration = 0
    private var weatherSearchGeneration = 0
    private var weatherDialog: AlertDialog? = null
    internal var onAppCardEditorClosed: (() -> Unit)? = null
    internal var onCardsManagerClosed: (() -> Unit)? = null
    private val darkEditor = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val editorColors by lazy { context.paletteScheme() }
    private val editorText get() = editorColors.onSurface.toArgb()
    private val editorBackground get() = editorColors.surface.toArgb()
    private val editorSurface get() = editorColors.surfaceContainer.toArgb()

    private val feedLifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_PAUSE -> {
                feedResumed = false
                screenGeneration++
                invalidateShortcutSuggestions()
            }
            Lifecycle.Event.ON_RESUME -> {
                feedResumed = true
                refreshSearchStyle()
                refreshDeferredCards()
                refreshCardHours()
                invalidateShortcutSuggestions()
                ensureShortcutSuggestions()
            }
            else -> Unit
        }
    }

    private val shortcutAccessReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> shortcutScreenOn = false
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> shortcutScreenOn = true
            }
            invalidateShortcutSuggestions()
            if (intent.action != Intent.ACTION_SCREEN_OFF &&
                intent.action != Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE &&
                intent.action != Intent.ACTION_MANAGED_PROFILE_REMOVED
            ) ensureShortcutSuggestions()
        }
    }

    private val feedPreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == FeedPreferences.SHOW_FREQUENT_APPS || key == FeedPreferences.FREQUENT_APP_ROWS ||
            key == FeedPreferences.SHOW_FREQUENT_SHORTCUTS || key == FeedPreferences.SUGGESTED_SHORTCUT_ROWS
        ) {
            if (key == FeedPreferences.SHOW_FREQUENT_SHORTCUTS || key == FeedPreferences.SUGGESTED_SHORTCUT_ROWS) {
                invalidateShortcutSuggestions()
            }
            if (!editing && !managing && !mediaSettings) renderResults()
        }
    }

    init {
        isClickable = true
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.feed_title))
        addView(screen, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        query.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        query.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) false else {
                hideKeyboard()
                true
            }
        }
        query.doAfterTextChanged {
            if (!editing && !managing) {
                if (hasSearchQuery) invalidateShortcutSuggestions()
                (results.parent as? ScrollView)?.scrollTo(0, 0)
                renderResults()
            }
        }
        showFeed()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val wasDetached = detached
        detached = false
        refreshSavedCards()
        if (wasDetached) {
            when {
                editing -> refreshEditor?.invoke()
                managing -> showCardsManager()
                !mediaSettings -> renderResults()
            }
        }
        feedPreferences.values.registerOnSharedPreferenceChangeListener(feedPreferenceListener)
        styleValues.registerOnSharedPreferenceChangeListener(styleListener)
        refreshFeedColors()
        refreshSearchStyle()
        val monitor = VesnaApplication.graph(context).packageChangeMonitor
        var observed = monitor.revision.value to monitor.shortcutRevision.value
        providerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope ->
            scope.launch {
                combine(monitor.revision, monitor.shortcutRevision) { revision, shortcutRevision ->
                    revision to shortcutRevision
                }.collect { revisions ->
                    if (revisions != observed) {
                        observed = revisions
                        providerCache.invalidate()
                        searchExtras?.removeAllViews()
                        invalidateShortcutSuggestions()
                        if (hasWindowFocus() && !editing && !managing && !mediaSettings) {
                            if (!hasSearchQuery) ensureShortcutSuggestions() else renderResults()
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_USER_UNLOCKED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        shortcutScreenOn = context.getSystemService(PowerManager::class.java)?.isInteractive == true
        ContextCompat.registerReceiver(context, shortcutAccessReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        feedLifecycle = findViewTreeLifecycleOwner()?.lifecycle
        feedResumed = feedLifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true
        feedLifecycle?.addObserver(feedLifecycleObserver)
        if (feedResumed) refreshDeferredCards()
        if (hasWindowFocus() && !editing && !managing && !mediaSettings) renderResults()
        restoreResultFocus()
        refreshWeatherIfStale()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) refreshSearchStyle()
        providerCache.invalidate()
        searchExtras?.removeAllViews()
        if (hasWindowFocus) maybeShowInitialKeyboard() else invalidateShortcutSuggestions()
        if (hasWindowFocus && isAttachedToWindow && !editing && !managing && !mediaSettings) {
            renderResultsPreservingFocus()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshFeedColors()
        refreshSearchStyle()
        providerCache.invalidate()
        searchExtras?.removeAllViews()
        invalidateShortcutSuggestions()
        if (isAttachedToWindow && hasWindowFocus() && !editing && !managing && !mediaSettings) {
            renderResultsPreservingFocus()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!editing && !managing && !mediaSettings && feedColumns() != displayedColumns) renderResultsPreservingFocus()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) invalidateShortcutSuggestions() else ensureShortcutSuggestions()
    }

    override fun onDetachedFromWindow() {
        detached = true
        screenGeneration++
        feedLifecycle?.removeObserver(feedLifecycleObserver)
        feedLifecycle = null
        context.unregisterReceiver(shortcutAccessReceiver)
        feedResumed = true
        feedPreferences.values.unregisterOnSharedPreferenceChangeListener(feedPreferenceListener)
        styleValues.unregisterOnSharedPreferenceChangeListener(styleListener)
        initialKeyboardPending = false
        invalidateShortcutSuggestions()
        providerScope?.cancel()
        providerScope = null
        providerCache.invalidate()
        searchExtras?.removeAllViews()
        searchExtras = null
        submissionGeneration++
        invalidateChooser()
        weatherRequestGeneration++
        weatherSearchGeneration++
        weatherRefreshJob?.cancel()
        weatherRefreshJob = null
        weatherSearchJob?.cancel()
        weatherSearchJob = null
        weatherDialog?.dismiss()
        eligibleProfileSerials = emptySet()
        shortcutCatalogueRevision = -1L
        mediaSettingsView?.updateApps(emptyList(), invalidate = true)
        appsByKey = emptyMap()
        appSearch = AppSearch(emptyList())
        screen.visibility = INVISIBLE
        super.onDetachedFromWindow()
    }

    private fun invalidateChooser() {
        chooserGeneration++
        chooser?.dismiss()
        chooser = null
    }

    private fun keyState(key: AppKey) = Bundle().apply {
        putString("package", key.packageName)
        putString("class", key.className)
        putLong("user", key.userSerial)
        putString("shortcut", key.shortcutId)
        putString("legacy", key.legacyId)
    }

    private fun keyFromState(state: Bundle) = AppKey(
        requireNotNull(state.getString("package")), requireNotNull(state.getString("class")),
        state.getLong("user"), state.getString("shortcut"), state.getString("legacy"),
    )

    private fun cardState(card: FeedCard) = Bundle().apply {
        putString("name", card.name)
        putParcelableArrayList("actions", ArrayList(card.actions.map(::keyState)))
        card.featured?.let { putBundle("featured", keyState(it)) }
        card.hours?.let {
            putInt("startMinute", it.start)
            putInt("endMinute", it.end)
            putIntArray("scheduledDays", it.days.map(DayOfWeek::getValue).toIntArray())
        }
        putBoolean("wifiConnected", card.conditions.wifiConnected)
        putBoolean("bluetoothConnected", card.conditions.bluetoothConnected)
        card.widget?.let { widget ->
            putBundle("widget", Bundle().apply {
                putInt("id", widget.appWidgetId)
                putString("package", widget.providerPackage)
                putString("class", widget.providerClass)
                putLong("user", widget.userSerial)
            })
        }
    }

    @Suppress("DEPRECATION")
    private fun cardFromState(state: Bundle) = FeedCard(
        state.getString("name").orEmpty(),
        state.getParcelableArrayList<Bundle>("actions").orEmpty().map(::keyFromState),
        state.getBundle("featured")?.let(::keyFromState),
        FeedCardHours.fromMinutes(
            state.getInt("startMinute", -1),
            state.getInt("endMinute", -1),
            state.getIntArray("scheduledDays")?.asSequence()?.mapNotNull { runCatching { DayOfWeek.of(it) }.getOrNull() }?.toSet()
                ?: DayOfWeek.entries.toSet(),
        ),
        FeedCardConditions(
            wifiConnected = state.getBoolean("wifiConnected"),
            bluetoothConnected = state.getBoolean("bluetoothConnected"),
        ),
        state.getBundle("widget")?.let { widget ->
            val id = widget.getInt("id", -1)
            val packageName = widget.getString("package").orEmpty()
            val className = widget.getString("class").orEmpty()
            val userSerial = widget.getLong("user", -1)
            if (id > 0 && packageName.isNotBlank() && className.isNotBlank() && userSerial >= 0) {
                FeedCardWidget(id, packageName, className, userSerial)
            } else null
        },
    )

    internal fun saveFeedState(): Bundle = Bundle().apply {
        putString("screen", when {
            editing -> "editor"
            managing -> "manager"
            mediaSettings -> "media"
            else -> "feed"
        })
        putString("query", query.text.toString())
        putInt("selectionStart", query.selectionStart)
        putInt("selectionEnd", query.selectionEnd)
        pendingImageCollection?.name?.let { putString("pendingImageCollection", it) }
        if (!editing && !managing && !mediaSettings) {
            val focused = results.findFocus()
            (focused?.tag as? AppKey)?.let { key ->
                putBundle("focusedResult", keyState(key))
                putBoolean("focusedResultDirect", focused?.parent === results)
            }
        }
        editorDraft?.takeIf { editing }?.let { draft ->
            putInt("index", draft.index ?: -1)
            putBoolean("fromManager", draft.fromManager)
            putBoolean("fromAppSearch", draft.fromAppSearch)
            draft.sourceApp?.let { putBundle("sourceApp", keyState(it)) }
            putBundle("draft", cardState(draft.card()))
            draft.original?.let { putBundle("original", cardState(it)) }
            draft.pendingNew?.let { putBundle("pendingNew", cardState(it)) }
            draft.pendingWidgetId?.let { putInt("pendingWidgetId", it) }
            if (cardSavePending || externalSaveInProgress) {
                putParcelableArrayList("cards", ArrayList(cards.map(::cardState)))
            }
        }
    }

    @Suppress("DEPRECATION")
    internal fun restoreFeedState(state: Bundle) {
        hideKeyboard()
        submissionGeneration++
        screenGeneration++
        invalidateChooser()
        mediaSettingsView?.updateApps(emptyList(), invalidate = true)
        editorDraft = null
        refreshEditor = null
        refreshSaveControls = null
        cards = store.load()
        pendingImageCollection = state.getString("pendingImageCollection")?.let { name ->
            FeedImageCollection.entries.firstOrNull { it.name == name }
        }
        query.setText(state.getString("query").orEmpty())
        val length = query.length()
        query.setSelection(
            state.getInt("selectionStart", length).coerceIn(0, length),
            state.getInt("selectionEnd", length).coerceIn(0, length),
        )
        restoredResultFocus = if (state.getString("screen") == "feed") {
            state.getBundle("focusedResult")?.let { keyFromState(it) to state.getBoolean("focusedResultDirect") }
        } else null
        when (state.getString("screen")) {
            "manager" -> showCardsManager()
            "media" -> showMediaSettings()
            "editor" -> {
                val saved = state.getBundle("draft")?.let(::cardFromState)
                if (saved == null) {
                    showFeed()
                } else {
                    val draft = EditorDraft(
                        state.getInt("index", -1).takeIf { it >= 0 },
                        state.getBoolean("fromManager"),
                        state.getBundle("original")?.let(::cardFromState),
                        saved.name, saved.actions.toMutableList(), saved.featured,
                        state.getBoolean("fromAppSearch"), state.getBundle("sourceApp")?.let(::keyFromState),
                        hours = saved.hours,
                        conditions = saved.conditions,
                        widget = saved.widget,
                    )
                    draft.pendingNew = state.getBundle("pendingNew")?.let(::cardFromState)
                    draft.pendingWidgetId = state.getInt("pendingWidgetId", -1).takeIf { it > 0 }
                    editorDraft = draft
                    val previous = state.getParcelableArrayList<Bundle>("cards").orEmpty().map(::cardFromState)
                    rebaseDraft(previous, cards)
                    showCardEditor(draft)
                }
            }
            else -> showFeed()
        }
        resolveSavedActions()
    }

    private fun rebaseDraft(oldCards: List<FeedCard>, newCards: List<FeedCard>) {
        val draft = editorDraft ?: return
        if (draft.index == null) {
            val pending = draft.pendingNew
            if (pending != null && newCards.size == oldCards.size + 1 &&
                newCards.last() == pending && oldCards.indices.all { oldCards[it] == newCards[it] }
            ) {
                draft.index = oldCards.size
                draft.original = pending
                draft.pendingNew = null
            }
            return
        }
        val index = draft.index ?: return
        val original = draft.original ?: return
        val match = if (newCards.getOrNull(index) == original) index else newCards.indexOf(original).takeIf { it >= 0 }
        when {
            match != null -> draft.index = match
            oldCards.getOrNull(index) == original && oldCards.size == newCards.size &&
                oldCards.indices.all { it == index || oldCards[it] == newCards[it] } -> {
                draft.index = index
                draft.original = newCards[index]
            }
            else -> {
                draft.index = null
                draft.original = null
            }
        }
    }

    private fun focusResult(view: View): Boolean = view.requestFocus() || view.requestFocusFromTouch()

    private fun restoreResultFocus() {
        val (key, direct) = restoredResultFocus ?: return
        if (!isAttachedToWindow) return
        val focused = findFocus()
        if (focused != null && focused !== this) {
            restoredResultFocus = null
            return
        }
        val result = if (direct) {
            (0 until results.childCount).firstNotNullOfOrNull { results.getChildAt(it).takeIf { view -> view.tag == key } }
        } else results.findViewWithTag<View>(key)
        if (result != null && focusResult(result)) restoredResultFocus = null
    }

    private fun renderResultsPreservingFocus() {
        val focused = results.findFocus()
        val key = focused?.tag as? AppKey
        val direct = focused?.parent === results
        renderResults()
        if (key != null) {
            val replacement = if (direct) {
                (0 until results.childCount).firstNotNullOfOrNull { results.getChildAt(it).takeIf { view -> view.tag == key } }
            } else results.findViewWithTag<View>(key)
            replacement?.let(::focusResult)
        }
    }

    private fun refreshManagerPreservingFocus() {
        val focused = findFocus()
        val description = focused?.contentDescription?.toString()
        val label = (focused as? TextView)?.text?.toString()
        val scrollY = (screen.getChildAt(1) as? ScrollView)?.scrollY ?: 0
        showCardsManager()
        val scroll = screen.getChildAt(1) as? ScrollView
        val text = description ?: label
        if (text == null) {
            scroll?.let { target -> target.post { target.scrollTo(0, scrollY) } }
            return
        }
        fun findControl(root: View): View? {
            if (root.isFocusable && (if (description != null) root.contentDescription?.toString() == description
                else (root as? TextView)?.text?.toString() == label)) return root
            if (root is ViewGroup) {
                for (i in 0 until root.childCount) {
                    findControl(root.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        val candidate = findControl(screen)
        if (candidate == null || !focusResult(candidate)) scroll?.let { target -> target.post { target.scrollTo(0, scrollY) } }
    }

    private fun refreshDeferredCards() {
        if (!deferredCardRefresh || detached || !feedResumed) return
        deferredCardRefresh = false
        when {
            editing -> refreshEditor?.invoke()
            managing -> refreshManagerPreservingFocus()
            !mediaSettings -> renderResultsPreservingFocus()
        }
        resolveSavedActions()
    }

    internal fun setSaveInProgress(inProgress: Boolean) {
        externalSaveInProgress = inProgress
        if (!inProgress) {
            refreshSavedCards()
            editorDraft?.pendingNew = null
        }
        if (detached || !feedResumed) deferredCardRefresh = true
        else if (editing) refreshSaveControls?.invoke()
    }

    internal fun refreshCardHours() {
        val previousTime = cardTime
        val previousState = connectionState
        cardTime = currentCardTime()
        refreshCardConnectionState()
        if (detached || !feedResumed || editing || managing || mediaSettings) return
        if (previousTime == cardTime && previousState == connectionState) return
        if (searchKey(activeQuery).isEmpty() && cards.any {
                it.visibleAt(previousTime, previousState) != it.visibleAt(cardTime, connectionState)
            }) {
            renderResultsPreservingFocus()
        }
    }

    private fun refreshCardConnectionState() {
        val needed = FeedCardConditions(
            wifiConnected = cards.any { it.conditions.wifiConnected } || editorDraft?.conditions?.wifiConnected == true,
            bluetoothConnected = cards.any { it.conditions.bluetoothConnected } || editorDraft?.conditions?.bluetoothConnected == true
        )
        connectionState = currentFeedCardConnectionState(context, needed)
    }

    internal fun refreshSavedCards() {
        val previous = cards
        val saved = store.load()
        if (previous == saved) return
        rebaseDraft(previous, saved)
        cards = saved
        refreshCardConnectionState()
        if (detached || !feedResumed) { deferredCardRefresh = true; return }
        when {
            editing -> refreshSaveControls?.invoke()
            managing -> refreshManagerPreservingFocus()
            !mediaSettings -> {
                val needle = searchKey(activeQuery)
                fun visibleCards(items: List<FeedCard>) = items.withIndex().filter { cardVisibleForQuery(it.value, needle, cardTime) }
                if (visibleCards(previous) != visibleCards(saved)) {
                    renderResultsPreservingFocus()
                }
            }
        }
        resolveSavedActions()
    }

    fun refreshMedia() { mediaCard.refresh(); mediaSettingsView?.refresh() }
    fun refreshCalendar() { calendarCard.refresh() }

    fun applyInsets(insets: Insets) {
        setPadding(insets.left, insets.top, insets.right, insets.bottom)
    }

    fun submitApps(apps: List<LauncherApp>, hidden: Set<AppKey>, eligibleSerials: Set<Long>) {
        val savedCards = store.load()
        val cardsChanged = savedCards != cards
        if (cardsChanged) {
            rebaseDraft(cards, savedCards)
            cards = savedCards
        }
        val nextEligible = eligibleSerials.toSet()
        val nextHidden = hidden.toSet()
        val visible = apps.filter { it.key.userSerial in nextEligible }
        shortcutCatalogueRevision = VesnaApplication.graph(context).packageChangeMonitor.revision.value
        val changed = nextEligible != eligibleProfileSerials || nextHidden != hiddenApps ||
            visible.size != appsByKey.values.count { it.key.shortcutId == null } ||
            visible.any { app -> appsByKey[app.key]?.let { old ->
                old.label != app.label || old.accessibilityLabel != app.accessibilityLabel
            } != false }
        submissionGeneration++
        if (changed) {
            invalidateShortcutSuggestions()
            providerCache.invalidate()
            searchExtras?.removeAllViews()
            invalidateChooser()
        }
        eligibleProfileSerials = nextEligible
        appsByKey = visible.associateBy { it.key }
        hiddenApps = nextHidden
        appSearch = AppSearch(visible, hiddenApps)
        mediaSettingsView?.updateApps(visible.filter { it.key !in hiddenApps }, invalidate = changed)
        when {
            editing -> refreshEditor?.invoke()
            managing -> if (cardsChanged || changed) refreshManagerPreservingFocus()
            !mediaSettings -> renderResultsPreservingFocus()
        }
        screen.visibility = VISIBLE
        resolveSavedActions()
    }

    private fun resolveSavedActions() {
        val generation = submissionGeneration
        val resolution = ++cardResolutionGeneration
        val shortcutKeys = cards.flatMap { it.actions + listOfNotNull(it.featured) }
            .filter { key ->
                key.shortcutId != null && key.userSerial in eligibleProfileSerials && key !in hiddenApps && key !in appsByKey &&
                    appsByKey.values.any { parent -> parent.key.shortcutId == null && parent.key.packageName == key.packageName &&
                        parent.key.userSerial == key.userSerial && parent.key !in hiddenApps }
            }.distinct()
        if (shortcutKeys.isEmpty()) return
        onResolveActions(shortcutKeys) callback@{ resolved ->
            if (detached || generation != submissionGeneration || resolution != cardResolutionGeneration) return@callback
            val requested = shortcutKeys.toSet()
            val currentKeys = cards.flatMap { it.actions + listOfNotNull(it.featured) }.toSet()
            val accepted = resolved.filter {
                it.key in requested && it.key in currentKeys && it.key.userSerial in eligibleProfileSerials
            }
            appsByKey = appsByKey + accepted.associateBy { it.key }
            if (managing && accepted.isNotEmpty()) refreshManagerPreservingFocus()
            if (editing) {
                val draft = editorDraft
                if (draft != null && accepted.any { it.key in draft.actions || it.key == draft.featured }) {
                    refreshEditor?.invoke()
                }
            } else if (!managing && !mediaSettings) {
                val needle = searchKey(activeQuery)
                if (cards.any { cardVisibleForQuery(it, needle, cardTime) }) renderResultsPreservingFocus()
            }
        }
    }

    fun handleBack(): Boolean {
        if (mediaSettings) { showCardsManager(); return true }
        if (editing) {
            editorDraft?.let { closeCardEditor(it) }
            return true
        }
        if (managing) {
            onCardsManagerClosed?.invoke() ?: showFeed()
            return true
        }
        return false
    }

    private fun closeCardEditor(draft: EditorDraft) {
        if (editorDraft !== draft) return
        discardUncommittedWidget(draft)
        when {
            draft.fromAppSearch -> {
                invalidateChooser()
                hideKeyboard()
                editorDraft = null
                refreshEditor = null
                refreshSaveControls = null
                editing = false
                screen.removeAllViews()
                onAppCardEditorClosed?.invoke()
            }
            draft.fromManager -> showCardsManager()
            else -> showFeed()
        }
    }

    fun hideKeyboard() {
        initialKeyboardPending = false
        val token = windowToken ?: return
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(token, 0)
    }

    fun showKeyboardOnInitialOpen() {
        initialKeyboardPending = stylePreferences.feedSearchEnabled && feedPreferences.showKeyboardOnOpen && !editing && !managing && !mediaSettings
        maybeShowInitialKeyboard()
    }

    private fun maybeShowInitialKeyboard() {
        if (!initialKeyboardPending || !isAttachedToWindow || !hasWindowFocus()) return
        initialKeyboardPending = false
        if (stylePreferences.feedSearchEnabled && feedPreferences.showKeyboardOnOpen && !editing && !managing && !mediaSettings) {
            query.requestFocus()
            context.getSystemService(InputMethodManager::class.java)?.showSoftInput(query, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun showFeed() {
        screenGeneration++
        invalidateChooser()
        mediaSettingsView?.updateApps(emptyList(), invalidate = true)
        editorDraft = null
        refreshSaveControls = null
        refreshEditor = null
        if (editing) hideKeyboard()
        editing = false
        managing = false
        mediaSettings = false
        mediaSettingsView = null
        query.applySearchKeyboardPrivacy(LauncherSearchPreferences(context).privateKeyboard)
        screen.removeAllViews()
        refreshFeedColors()
        val searchHeight = maxOf(dp(52), query.paint.fontMetricsInt.run { bottom - top } + dp(16))
        screen.clipChildren = false
        screen.clipToPadding = false
        val header = row().apply {
            setPaddingRelative(0, dp(12), 0, 0)
            clipChildren = false
            clipToPadding = false
        }
        searchHeader = header
        val search = row().apply {
            background = rounded(SURFACE, 14)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                (background as? GradientDrawable)?.cornerRadius = height * stylePreferences.feedSearchRadiusPercent / 100f
            }
        }
        search.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(MUTED)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPaddingRelative(dp(10), dp(12), dp(4), dp(12))
            setOnClickListener {
                query.requestFocus()
                context.getSystemService(InputMethodManager::class.java)?.showSoftInput(query, InputMethodManager.SHOW_IMPLICIT)
            }
        }, LinearLayout.LayoutParams(dp(52), searchHeight))
        (query.parent as? LinearLayout)?.removeView(query)
        search.addView(query, LinearLayout.LayoutParams(0, searchHeight, 1f))
        header.addView(search, LinearLayout.LayoutParams(0, searchHeight, 1f))
        val overflow = button("⋮", Color.TRANSPARENT, Color.WHITE) {}.feedPaint(FeedPaint.OVERFLOW).apply {
            textSize = 24f
            contentDescription = context.getString(R.string.feed_more)
            setOnClickListener { anchor ->
                VesnaPopupMenu(anchor, feedColors = feedColors, showDividers = false).apply {
                    add(R.string.feed_add_card) { editCard(null) }
                    add(R.string.feed_cards_manager) { showCardsManager() }
                    add(R.string.settings_tab_settings) { onSettings(true) }
                    show {}
                }
            }
        }
        header.addView(overflow, LinearLayout.LayoutParams(dp(48), searchHeight))
        screen.addView(header, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = -dp(10) })
        refreshSearchStyle()
        (results.parent as? ScrollView)?.removeView(results)
        addScroll(results)
        requestFocus()
        renderResults()
    }

    internal fun refreshFeedColors() {
        feedColors = FeedColors(context, stylePreferences.get(StyleSurface.FEED))
        if (!editing && !managing && !mediaSettings) {
            setBackgroundColor(feedColors.canvas)
            onLightSystemBars(
                Color.alpha(feedColors.canvas) == 255 &&
                    ColorUtils.calculateLuminance(feedColors.canvas) > 0.3,
            )
        }
        feedPaints.forEach { (view, paint) -> applyFeedPaint(view, paint) }
        mediaCard.applyFeedColors(feedColors)
        if (managing) screen.findViewWithTag<FeedMediaCard>(FeedMediaCard::class.java)?.applyFeedColors(feedColors)
        calendarCard.applyFeedColors(feedColors)
        screen.findViewWithTag<FeedWeatherCard>(FeedWeatherCard::class.java)?.applyFeedColors(feedColors)
        results.findViewWithTag<FeedWeatherCard>(FeedWeatherCard::class.java)?.applyFeedColors(feedColors)
        screen.findViewWithTag<FeedDestinationsCard>(FeedDestinationsCard::class.java)?.applyFeedColors(feedColors)
        results.findViewWithTag<FeedDestinationsCard>(FeedDestinationsCard::class.java)?.applyFeedColors(feedColors)
        FeedImageCollection.entries.forEach { collection ->
            screen.findViewWithTag<FeedImageCollectionCard>(collection)?.applyFeedColors(feedColors)
            results.findViewWithTag<FeedImageCollectionCard>(collection)?.applyFeedColors(feedColors)
        }
        mediaSettingsView?.applyFeedColors(feedColors)
    }

    private fun <T : View> T.feedPaint(paint: FeedPaint): T {
        feedPaints[this] = paint
        applyFeedPaint(this, paint)
        return this
    }

    private fun applyFeedPaint(view: View, paint: FeedPaint) {
        val colors = feedColors
        val canvas = colors.canvas
        val card = colors.card
        fun text(color: Int, background: Int) = colors.text(color, background)
        fun fill(color: Int) {
            val drawable = (view.background as? RippleDrawable)?.getDrawable(0) as? GradientDrawable
                ?: view.background as? GradientDrawable
            drawable?.setColor(color)
        }
        when (paint) {
            FeedPaint.CARD -> fill(card)
            FeedPaint.CANVAS_TEXT -> {
                val ink = text(Color.WHITE, canvas)
                (view as TextView).setTextColor(ink)
                if (view.compoundDrawableTintList != null) view.compoundDrawableTintList = ColorStateList.valueOf(ink)
            }
            FeedPaint.CANVAS_MUTED -> (view as TextView).setTextColor(text(MUTED, canvas))
            FeedPaint.CARD_TEXT -> (view as TextView).setTextColor(text(Color.WHITE, card))
            FeedPaint.CARD_MUTED -> (view as TextView).setTextColor(text(MUTED, card))
            FeedPaint.CHIP, FeedPaint.CARD_CHIP -> {
                val background = if (paint == FeedPaint.CHIP) colors.pill(SURFACE)
                    else colors.pill(0xff31394d.toInt(), card)
                fill(background)
                (view as TextView).setTextColor(text(Color.WHITE, background))
            }
            FeedPaint.ADD -> {
                val pill = colors.pill(SURFACE)
                fill(pill)
                (view as TextView).setTextColor(colors.accent(pill))
            }
            FeedPaint.CARD_ACTION -> (view as ImageView).imageTintList = ColorStateList.valueOf(colors.accent(card))
            FeedPaint.OVERFLOW -> (view as TextView).setTextColor(text(Color.WHITE, canvas))
            FeedPaint.SUGGESTION -> {
                val ink = text(Color.WHITE, canvas)
                (view as TextView).setTextColor(ink)
                (view.background as RippleDrawable).setColor(ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 0x33)))
            }
        }
    }

    private fun paintSearchExtras(view: View) {
        if (view is TextView) view.feedPaint(FeedPaint.CANVAS_TEXT)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) paintSearchExtras(view.getChildAt(index))
        }
    }

    fun refreshSearchStyle() {
        val parent = query.parent as? LinearLayout ?: return
        val header = searchHeader ?: return
        val enabled = stylePreferences.feedSearchEnabled
        val visibility = if (enabled) View.VISIBLE else View.GONE
        val changed = header.visibility != visibility
        if (!enabled && changed) {
            initialKeyboardPending = false
            if (!editing && !managing && !mediaSettings) {
                hideKeyboard()
                if (query.hasFocus()) requestFocus()
            }
        }
        header.visibility = visibility
        val style = stylePreferences.get(StyleSurface.FEED_SEARCH)
        val dynamic = !AppearancePreferences(context).palette.isLegacy
        val fill = style.surface ?: if (dynamic) context.vesnaPaletteColor(R.attr.home_control_surface) else SURFACE
        val searchHeight = maxOf(dp(52), query.paint.fontMetricsInt.run { bottom - top } + dp(16))
        fun updateHeight(view: View?) {
            val params = view?.layoutParams ?: return
            if (params.height != searchHeight) {
                params.height = searchHeight
                view.layoutParams = params
            }
        }
        updateHeight(parent)
        updateHeight(query)
        updateHeight(parent.getChildAt(0))
        updateHeight(header.getChildAt(1))
        parent.background = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = (parent.height.takeIf { it > 0 } ?: searchHeight) * stylePreferences.feedSearchRadiusPercent / 100f
        }
        parent.elevation = if (stylePreferences.feedSearchShadow) dp(4).toFloat() else 0f
        val text = style.readableText(style.text ?: if (dynamic) context.vesnaPaletteColor(R.attr.home_control_on_surface) else Color.WHITE, fill)
        val hint = style.feedSearchMutedColor(text, fill, .5f)
        val icon = style.feedSearchMutedColor(text, fill, .7f)
        query.setTextColor(text)
        query.setHintTextColor(hint)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val caret = style.accent?.let { style.effectiveAccent(it, fill) }
            val cursor = defaultSearchCursor?.newDrawable(resources)?.mutate()
                ?: GradientDrawable().apply { setSize(dp(2), dp(20)) }
            if (caret != null || dynamic || style.surface != null || style.text != null ||
                style.minimumTextContrast > MIN_STYLE_TEXT_CONTRAST ||
                style.minimumTextToneDifference > MIN_STYLE_TEXT_TONE_DIFFERENCE || defaultSearchCursor == null
            ) cursor.setTint(caret ?: text)
            query.textCursorDrawable = cursor
            fun handle(state: android.graphics.drawable.Drawable.ConstantState): android.graphics.drawable.Drawable =
                state.newDrawable(resources).mutate().apply { if (caret != null) setTint(caret) }
            defaultSearchHandleLeft?.let { query.setTextSelectHandleLeft(handle(it)) }
            defaultSearchHandleRight?.let { query.setTextSelectHandleRight(handle(it)) }
            defaultSearchHandle?.let { query.setTextSelectHandle(handle(it)) }
        }
        (parent.getChildAt(0) as? ImageView)?.imageTintList = ColorStateList.valueOf(icon)
        if (changed && header.parent === screen && !editing && !managing && !mediaSettings) {
            invalidateShortcutSuggestions()
            renderResultsPreservingFocus()
        }
    }

    fun showCardsManager() {
        restoredResultFocus = null
        screenGeneration++
        invalidateChooser()
        mediaSettingsView?.updateApps(emptyList(), invalidate = true)
        editorDraft = null
        refreshSaveControls = null
        invalidateShortcutSuggestions()
        refreshEditor = null
        hideKeyboard()
        editing = false
        managing = true
        mediaSettings = false
        mediaSettingsView = null
        screen.removeAllViews()
        setBackgroundColor(editorBackground)
        onLightSystemBars(!darkEditor)
        addCardHeader(R.string.feed_cards_manager, R.string.settings_style_back)
        val list = column()
        fun editRow(title: String, description: String, open: () -> Unit) {
            list.addView(button(title, Color.TRANSPARENT, editorText, open).apply {
                contentDescription = description
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                typeface = resources.getFont(R.font.inter_medium)
                maxLines = Int.MAX_VALUE
                setPaddingRelative(dp(4), dp(8), dp(12), dp(8))
                val gear = requireNotNull(context.getDrawable(R.drawable.ic_home_edit_settings)).mutate()
                gear.setTint(editorText)
                gear.setBounds(0, 0, dp(24), dp(24))
                setCompoundDrawablesRelative(null, null, gear, null)
                compoundDrawablePadding = dp(12)
            }, margins(before = 8))
        }
        val media = context.getString(R.string.feed_media_settings)
        editRow(media, media) { showMediaSettings() }
        list.addView(FeedMediaCard(context, preview = true).apply {
            tag = FeedMediaCard::class.java
            applyFeedColors(feedColors)
        }, margins(after = 16))
        list.addView(button(context.getString(R.string.feed_calendar_title), editorSurface, editorText) {
            query.setText(context.getString(R.string.feed_calendar_title))
            showFeed()
        }, margins(after = 8))
        list.addView(weatherCard(managing = true), margins(after = 16))
        list.addView(destinationCard(managing = true), margins(after = 16))
        FeedImageCollection.entries.forEach { collection ->
            list.addView(imageCollectionCard(collection), margins(after = 16))
        }
        cards.forEachIndexed { index, card ->
            val title = card.hours?.let { "${card.name}\n${it.summary(context)}" } ?: card.name
            editRow(title, context.getString(R.string.feed_edit_card, title)) {
                if (managing && cards.getOrNull(index) == card) editCard(index)
            }
            val panel = cardPanel()
            addCardContent(panel, card)
            if (panel.childCount > 0) list.addView(panel, margins(after = 8))
        }
        addScroll(list)
        screen.addView(button(context.getString(R.string.feed_add_card), editorSurface, editorText) {
            editCard(null)
        }.apply {
            maxLines = Int.MAX_VALUE
            minimumHeight = dp(56)
            setPaddingRelative(dp(20), dp(8), dp(20), dp(8))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.END
            topMargin = dp(8)
        })
        requestFocus()
    }

    private fun showMediaSettings() {
        restoredResultFocus = null
        screenGeneration++
        invalidateChooser()
        mediaSettingsView?.updateApps(emptyList(), invalidate = true)
        editorDraft = null
        refreshSaveControls = null
        hideKeyboard()
        invalidateShortcutSuggestions()
        refreshEditor = null
        managing = false
        editing = false
        mediaSettings = true
        screen.removeAllViews()
        setBackgroundColor(editorBackground)
        onLightSystemBars(!darkEditor)
        addCardHeader(R.string.feed_media_settings, R.string.feed_back_to_cards)
        val settings = FeedMediaSettings(context, appsByKey.values.filter { it.key !in hiddenApps })
        mediaSettingsView = settings
        settings.applyFeedColors(feedColors)
        addScroll(settings)
        requestFocus()
    }

    private fun destinationCard(managing: Boolean, query: String? = null) = FeedDestinationsCard(
        context = context,
        store = destinations,
        managing = managing,
        query = query,
        onNavigate = ::openDestination
    ) { if (managing) refreshManagerPreservingFocus() }.apply { tag = FeedDestinationsCard::class.java; applyFeedColors(feedColors) }

    private fun imageCollectionCard(collection: FeedImageCollection) = FeedImageCollectionCard(
        context = context,
        collection = collection,
        selections = imageSelections,
        onPick = { pendingImageCollection = it; onPickImages(it) },
        onOpen = ::openFeedImage,
        onShare = ::shareFeedImage,
        onRemove = { uri -> providerScope?.launch {
            if (withContext(Dispatchers.IO) { imageSelections.remove(collection, uri) }) refreshImageCollections()
        } }
    ).apply { tag = collection; applyFeedColors(feedColors) }

    private fun weatherCard(managing: Boolean) = FeedWeatherCard(
        context,
        weatherStore.city,
        weatherStore.snapshot,
        managing,
        weatherRefreshJob?.isActive == true,
        weatherRefreshFailed,
        ::showWeatherCityPicker,
        { refreshWeather(force = true) },
        ::removeWeatherCity,
        ::openWeatherSource,
    ).apply {
        tag = FeedWeatherCard::class.java
        applyFeedColors(feedColors)
    }

    private fun showWeatherCityPicker() {
        if (weatherDialog?.isShowing == true) return
        val field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(true)
            hint = context.getString(R.string.feed_weather_search_hint)
            setText(weatherStore.city?.name.orEmpty())
            setSelection(text.length)
        }
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(context)
            .setTitle(R.string.feed_weather_choose_city)
            .setMessage(R.string.feed_weather_search_notice)
            .setView(field)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.feed_weather_search, null)
            .create()
        weatherDialog = dialog
        dialog.setOnDismissListener {
            if (weatherDialog === dialog) weatherDialog = null
            weatherSearchGeneration++
            weatherSearchJob?.cancel()
            weatherSearchJob = null
        }
        dialog.setOnShowListener {
            val searchButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            searchButton.setOnClickListener {
                val cityName = field.text.toString().trim()
                if (cityName.length < 2) {
                    field.error = context.getString(R.string.feed_weather_city_required)
                    return@setOnClickListener
                }
                field.error = null
                val scope = providerScope ?: return@setOnClickListener
                weatherSearchJob?.cancel()
                val generation = ++weatherSearchGeneration
                searchButton.isEnabled = false
                searchButton.text = context.getString(R.string.feed_weather_searching)
                weatherSearchJob = scope.launch {
                    val found = try {
                        withContext(Dispatchers.IO) {
                            weatherSource.searchCities(cityName, resources.configuration.locales[0].language)
                        }
                    } catch (_: IOException) {
                        if (weatherDialog === dialog && dialog.isShowing && generation == weatherSearchGeneration) {
                            searchButton.isEnabled = true
                            searchButton.text = context.getString(R.string.feed_weather_search)
                            Toast.makeText(context, R.string.feed_weather_search_error, Toast.LENGTH_SHORT).show()
                        }
                        weatherSearchJob = null
                        return@launch
                    } catch (_: SecurityException) {
                        if (weatherDialog === dialog && dialog.isShowing && generation == weatherSearchGeneration) {
                            searchButton.isEnabled = true
                            searchButton.text = context.getString(R.string.feed_weather_search)
                            Toast.makeText(context, R.string.feed_weather_search_error, Toast.LENGTH_SHORT).show()
                        }
                        weatherSearchJob = null
                        return@launch
                    }
                    if (weatherDialog !== dialog || !dialog.isShowing || generation != weatherSearchGeneration) return@launch
                    weatherSearchJob = null
                    if (found.isEmpty()) {
                        searchButton.isEnabled = true
                        searchButton.text = context.getString(R.string.feed_weather_search)
                        Toast.makeText(context, R.string.feed_weather_no_results, Toast.LENGTH_SHORT).show()
                    } else {
                        dialog.dismiss()
                        showWeatherCityChoices(found)
                    }
                }
            }
        }
        dialog.show()
        field.requestFocus()
    }

    private fun showWeatherCityChoices(cities: List<FeedWeatherCity>) {
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(context)
            .setTitle(R.string.feed_weather_choose_city)
            .setItems(cities.map { it.displayName }.toTypedArray()) { _, index ->
                selectWeatherCity(cities[index], dialog)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        weatherDialog = dialog
        dialog.setOnDismissListener { if (weatherDialog === dialog) weatherDialog = null }
        dialog.show()
    }

    private fun selectWeatherCity(city: FeedWeatherCity, dialog: AlertDialog) {
        if (!weatherStore.selectCity(city)) {
            Toast.makeText(context, R.string.feed_weather_save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        weatherRequestGeneration++
        weatherRefreshJob?.cancel()
        weatherRefreshJob = null
        weatherRefreshFailed = false
        dialog.dismiss()
        refreshWeather(force = true)
    }

    private fun removeWeatherCity() {
        if (!weatherStore.removeCity()) {
            Toast.makeText(context, R.string.feed_weather_save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        weatherRequestGeneration++
        weatherRefreshJob?.cancel()
        weatherRefreshJob = null
        weatherRefreshFailed = false
        refreshWeatherCard()
    }

    private fun refreshWeatherIfStale() {
        if (weatherStore.city != null) refreshWeather(force = false)
    }

    private fun refreshWeather(force: Boolean) {
        val city = weatherStore.city ?: return
        val cached = weatherStore.snapshot?.takeIf { it.city == city }
        if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAt.toEpochMilli() < 15 * 60 * 1000L) return
        if (!force && weatherRefreshJob?.isActive == true) return
        val scope = providerScope ?: return
        weatherRefreshJob?.cancel()
        val generation = ++weatherRequestGeneration
        weatherRefreshFailed = false
        weatherRefreshJob = scope.launch {
            val latest = try {
                withContext(Dispatchers.IO) { weatherSource.currentWeather(city) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
            if (generation != weatherRequestGeneration || weatherStore.city != city) return@launch
            weatherRefreshFailed = latest == null
            if (latest != null) weatherStore.saveSnapshot(latest)
            weatherRefreshJob = null
            refreshWeatherCard()
        }
        refreshWeatherCard()
    }

    private fun refreshWeatherCard() {
        if (!isAttachedToWindow) return
        when {
            managing -> refreshManagerPreservingFocus()
            !editing && !mediaSettings -> renderResultsPreservingFocus()
        }
    }

    private fun openWeatherSource(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.feed_weather_source_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.feed_weather_source_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshImageCollections() {
        when {
            managing -> refreshManagerPreservingFocus()
            !editing && !mediaSettings -> renderResultsPreservingFocus()
        }
    }

    internal fun acceptPickedImages(selected: List<Uri>) {
        val collection = pendingImageCollection ?: return
        pendingImageCollection = null
        if (selected.isEmpty()) return
        providerScope?.launch {
            val result = withContext(Dispatchers.IO) { imageSelections.add(collection, selected) }
            val message = when {
                !result.saved -> R.string.feed_image_save_failed
                result.rejected > 0 && result.added == 0 -> R.string.feed_image_access_unavailable
                result.rejected > 0 -> R.string.feed_image_some_unavailable
                else -> null
            }
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            refreshImageCollections()
        }
    }

    private fun openDestination(destination: FeedDestination) {
        try {
            context.startActivity(savedDestinationIntent(destination.name))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.feed_destination_action_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.feed_destination_action_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openFeedImage(uri: Uri, label: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                putExtra(Intent.EXTRA_TITLE, label)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.feed_image_action_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.feed_image_action_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, R.string.feed_image_action_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareFeedImage(uri: android.net.Uri, label: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(label, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, label))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.feed_image_action_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.feed_image_action_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, R.string.feed_image_action_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderResults() {
        shortcutAccessJob?.cancel()
        shortcutAccessJob = null
        displayedShortcuts = emptyList()
        shortcutHost = null
        shortcutIconJobs.forEach { it.cancel() }
        shortcutIconJobs.clear()
        shortcutGrid = null
        results.removeAllViews()
        searchExtras = null
        (mediaCard.parent as? android.view.ViewGroup)?.removeView(mediaCard)
        (calendarCard.parent as? android.view.ViewGroup)?.removeView(calendarCard)
        cardTime = currentCardTime()
        refreshCardConnectionState()
        val rawQuery = activeQuery
        val needle = searchKey(rawQuery)
        if (needle.isEmpty()) {
            val columns = feedColumns()
            displayedColumns = columns
            if (feedPreferences.showFrequentApps) {
                val top = if (stylePreferences.feedSearchEnabled) 17 else 9
                val frequent = store.frequentFeedApps(appsByKey, hiddenApps, columns * feedPreferences.frequentAppRows)
                if (frequent.isEmpty()) {
                    results.addView(label(context.getString(R.string.feed_no_frequent_apps), 18f, MUTED).feedPaint(FeedPaint.CANVAS_MUTED).apply {
                        gravity = Gravity.CENTER
                    }, margins(72, before = top, after = 22))
                } else {
                    results.addView(suggestionGrid(frequent.map(::feedAppButton), columns), margins(before = top, after = 22))
                }
            }
            if (feedPreferences.showFrequentShortcuts) {
                val host = column()
                shortcutHost = host
                results.addView(host, margins())
                renderShortcutGrid()
                ensureShortcutSuggestions()
            }
            results.addView(row().apply {
                addView(button(context.getString(R.string.feed_settings), SURFACE, Color.WHITE, { onSettings(false) }).feedPaint(FeedPaint.CHIP).apply {
                    val icon = context.applicationInfo.loadIcon(context.packageManager)
                    icon.setBounds(0, 0, dp(24), dp(24))
                    setCompoundDrawablesRelative(icon, null, null, null)
                    compoundDrawablePadding = dp(10)
                })
            }, margins(before = 6, after = 12))
            results.addView(mediaCard, margins(before = 8))
            results.addView(calendarCard, margins(before = 8))
            if (weatherStore.city != null) results.addView(weatherCard(managing = false), margins(before = 8))
            if (destinations.load().isNotEmpty()) results.addView(destinationCard(managing = false), margins(before = 8))
            FeedImageCollection.entries.forEach { collection ->
                if (imageSelections.load(collection).isNotEmpty()) {
                    results.addView(imageCollectionCard(collection), margins(before = 8))
                }
            }
            cards.forEachIndexed { index, card -> if (card.visibleAt(cardTime, connectionState)) addResultCard(index, card) }
            results.addView(button(context.getString(R.string.feed_add_card), SURFACE, ACCENT) { editCard(null) }.feedPaint(FeedPaint.ADD),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(12)
                })
            restoreResultFocus()
            return
        }
        val extras = column()
        searchExtras = extras
        val microresults = LauncherSearchPreferences(context).microresultsEnabled
        val localResult = populateSearchExtras(
            extras, rawQuery, searchDrawerPreferences.externalSearchActions && hasWindowFocus(),
            microresults, Color.WHITE,
            providerCache, { if (searchDrawerPreferences.externalSearchActions && hasWindowFocus()) eligibleProfileSerials else emptySet() },
            { activeQuery },
            { if (isAttachedToWindow && !editing && !managing && !mediaSettings) renderResults() },
            onProviderDispatch = { providerId, submittedQuery ->
                val profileSerial = currentSearchProfileSerial(context)
                if (LauncherSearchPreferences(context).providerHistoryEnabled &&
                    profileSerial in eligibleProfileSerials && hasWindowFocus()
                ) {
                    SearchProviderHistory(context).record(profileSerial, providerId, submittedQuery)
                }
            },
            showProviderNotice = isAttachedToWindow && hasWindowFocus() && !editing && !managing && !mediaSettings,
        ) {
            context.startActivity(it)
        }
        paintSearchExtras(extras)
        if (extras.childCount > 0) results.addView(extras)
        var matched = false
        if (searchKey(context.getString(R.string.feed_media_title)).contains(needle) || "media".contains(needle)) {
            results.addView(mediaCard, margins(before = 8))
            matched = true
        }
        if (calendarSearchMatches(rawQuery, context.getString(R.string.feed_calendar_title))) {
            results.addView(calendarCard, margins(before = 8))
            matched = true
        }
        val weatherCityMatches = weatherStore.city?.let { searchKey(it.displayName).contains(needle) } == true
        if (searchKey(context.getString(R.string.feed_weather_title)).contains(needle) ||
            "weather".contains(needle) || weatherCityMatches
        ) {
            results.addView(weatherCard(managing = false), margins(before = 8))
            matched = true
        }
        if (destinations.load().any { searchKey(it.name).contains(needle) }) {
            results.addView(destinationCard(managing = false, query = rawQuery), margins(before = 8))
            matched = true
        }
        FeedImageCollection.entries.forEach { collection ->
            if (searchKey(context.getString(collection.titleRes)).contains(needle)) {
                results.addView(imageCollectionCard(collection), margins(before = 8))
                matched = true
            }
        }
        cards.forEachIndexed { index, card ->
            if (cardVisibleForQuery(card, needle, cardTime)) {
                addResultCard(index, card)
                matched = true
            }
        }
        val apps = appSearch.filter(rawQuery)
        // This overlay shares the drawer's searchable catalogue, not its browsing grid.
        for (app in apps) {
            results.addView(appButton(app, SURFACE, Color.WHITE) { onLaunch(app) }.feedPaint(FeedPaint.CHIP), margins(after = 4))
        }
        if (!matched && apps.isEmpty() && localResult == null) {
            results.addView(label(context.getString(R.string.feed_no_results), 16f, MUTED).feedPaint(FeedPaint.CANVAS_MUTED).apply {
                gravity = Gravity.CENTER
            }, margins(64, before = 12))
        }
        restoreResultFocus()
    }

    private fun cardVisibleForQuery(card: FeedCard, needle: String, time: ZonedDateTime) =
        if (needle.isNotEmpty()) card.visibleForQuery(needle, time, connectionState)
        else card.visibleAt(time, currentFeedCardConnectionState(context, card.conditions))

    private fun cardPanel() = column().apply {
        background = rounded(SURFACE, 16)
        setPaddingRelative(dp(12), dp(4), dp(12), dp(8))
    }.feedPaint(FeedPaint.CARD)

    private fun activeResult(panel: LinearLayout, card: FeedCard) =
        !detached && feedResumed && !editing && !managing && !mediaSettings &&
            panel.parent === results && cardVisibleForQuery(card, searchKey(activeQuery), currentCardTime())

    private fun addResultCard(index: Int, card: FeedCard) {
        val panel = cardPanel()
        val heading = row()
        heading.addView(label(card.name, 18f, Color.WHITE).feedPaint(FeedPaint.CARD_TEXT).apply { setTypeface(typeface, Typeface.BOLD) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        heading.addView(iconButton(R.drawable.ic_home_edit_settings, context.getString(R.string.feed_edit_card, card.name)) {
            if (activeResult(panel, card)) editCard(index)
        }.feedPaint(FeedPaint.CARD_ACTION), LinearLayout.LayoutParams(dp(48), dp(48)))
        panel.addView(heading)
        addCardContent(panel, card)
        results.addView(panel, margins(before = 8))
    }

    private fun addCardContent(panel: LinearLayout, card: FeedCard) {
        val generation = screenGeneration
        fun add(key: AppKey) {
            if (key.userSerial !in eligibleProfileSerials) return
            val app = appsByKey[key]
            if (managing && (key in hiddenApps || (key.shortcutId != null && app == null))) return
            if (app != null) panel.addView(appButton(app, 0xff31394d.toInt(), Color.WHITE) {
                if (generation != screenGeneration || card !in cards) return@appButton
                val active = if (managing) key !in hiddenApps else activeResult(panel, card)
                if (active) onLaunch(app)
            }.feedPaint(FeedPaint.CARD_CHIP), margins(after = 4))
            else panel.addView(label(unavailable(key), 14f, MUTED).feedPaint(FeedPaint.CARD_MUTED), margins(after = 4))
        }
        card.widget?.let { widget ->
            val view = feedWidgetHost?.createView(widget)
            if (view != null) {
                panel.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            } else {
                panel.addView(label(context.getString(R.string.feed_widget_unavailable), 14f, MUTED).feedPaint(FeedPaint.CARD_MUTED), margins(after = 4))
            }
        }
        card.featured?.let(::add)
        card.actions.forEach(::add)
    }

    private fun cardApp(key: AppKey): LauncherApp? = appsByKey[key]?.takeIf {
        key.shortcutId == null && key.legacyId == null && key !in hiddenApps && key.userSerial in eligibleProfileSerials
    }

    internal fun editAppCard(app: LauncherApp): Boolean {
        if (editing || mediaSettings) return false
        val current = cardApp(app.key) ?: return false
        refreshSavedCards()
        val index = cards.indexOfFirst { it.featured == current.key }.takeIf { it >= 0 }
        editCard(index, current)
        return true
    }

    private fun editCard(index: Int?, app: LauncherApp? = null) {
        val existing = index?.let(cards::getOrNull)
        showCardEditor(EditorDraft(
            index, managing && app == null, existing, existing?.name ?: app?.label.orEmpty(),
            existing?.actions?.toMutableList() ?: mutableListOf(), existing?.featured ?: app?.key,
            fromAppSearch = app != null, sourceApp = app?.key,
        ))
    }

    private fun pickFeedWidget(draft: EditorDraft) {
        if (editorDraft !== draft || !editing || draft.pendingWidgetId != null) return
        val host = feedWidgetHost ?: return
        val id = host.allocate()
        draft.pendingWidgetId = id
        refreshEditor?.invoke()
        onPickFeedWidget(id)
    }

    internal fun acceptFeedWidget(widget: FeedCardWidget): Boolean {
        val draft = editorDraft ?: return false
        if (!editing || draft.pendingWidgetId != widget.appWidgetId) return false
        if (draft.widget != draft.original?.widget) draft.widget?.let(onReleaseFeedWidget)
        draft.pendingWidgetId = null
        draft.widget = widget
        draft.featured = null
        refreshEditor?.invoke()
        return true
    }

    internal fun cancelFeedWidgetPick(id: Int): Boolean {
        val draft = editorDraft ?: return false
        if (draft.pendingWidgetId != id) return false
        draft.pendingWidgetId = null
        refreshEditor?.invoke()
        return true
    }

    private fun discardUncommittedWidget(draft: EditorDraft) {
        if (draft.widget != draft.original?.widget) draft.widget?.let(onReleaseFeedWidget)
        draft.pendingWidgetId?.let(onReleaseFeedWidgetId)
        draft.pendingWidgetId = null
    }

    internal fun retainedWidgetIds(): Set<Int> = buildSet {
        cards.mapNotNullTo(this) { it.widget?.appWidgetId }
        editorDraft?.let { draft ->
            draft.widget?.appWidgetId?.let(::add)
            draft.original?.widget?.appWidgetId?.let(::add)
            draft.pendingWidgetId?.let(::add)
        }
    }

    private fun canEditCard(draft: EditorDraft): Boolean =
        !draft.fromAppSearch || draft.sourceApp?.let(::cardApp) != null

    private fun showCardEditor(draft: EditorDraft) {
        restoredResultFocus = null
        screenGeneration++
        invalidateChooser()
        invalidateShortcutSuggestions()
        editorDraft = draft
        refreshCardConnectionState()
        hideKeyboard()
        managing = false
        editing = true
        screen.removeAllViews()
        setBackgroundColor(editorBackground)
        onLightSystemBars(!darkEditor)
        val save = button(context.getString(R.string.feed_save), editorSurface, editorText) { saveCard(draft, delete = false) }
        val back = when {
            draft.fromAppSearch -> R.string.settings_style_back
            draft.fromManager -> R.string.feed_back_to_cards
            else -> R.string.feed_back
        }
        addCardHeader(R.string.feed_card_details, back, save)
        // The draft name can contain the original app label even after replacing its featured item.
        if (!canEditCard(draft)) {
            save.isEnabled = false
            save.alpha = 0.48f
            screen.addView(label(context.getString(R.string.menu_action_unavailable), 16f, editorText))
            refreshSaveControls = null
            refreshEditor = { if (canEditCard(draft)) showCardEditor(draft) }
            requestFocus()
            return
        }
        val actions = draft.actions
        var featured = draft.featured
        var featuredWidget = draft.widget
        val name = input(R.string.feed_card_name, editorText, editorText).apply {
            typeface = resources.getFont(R.font.inter_regular)
            setPaddingRelative(dp(16), 0, dp(16), 0)
            background = rounded(editorBackground, 5).apply { setStroke(dp(1), editorText) }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(draft.name)
        }
        val editor = column()
        val preview = column().apply {
            background = rounded(editorSurface, 16)
            setPaddingRelative(dp(14), dp(8), dp(14), dp(8))
            minimumHeight = dp(112)
        }
        val actionRows = column()
        var deleteButton: TextView? = null
        lateinit var redraw: () -> Unit
        lateinit var refresh: () -> Unit
        fun chooseCardItem(title: String, excluded: List<AppKey>, selected: (LauncherApp) -> Unit) {
            chooseApp(title, appsByKey.values.filter {
                it.key.shortcutId == null && it.key !in hiddenApps
            }) { app ->
                val generation = submissionGeneration
                fun select(chosen: LauncherApp) {
                    if (!editing || refreshEditor !== refresh || generation != submissionGeneration || !canChoose(chosen)) return
                    appsByKey = appsByKey + (chosen.key to chosen)
                    selected(chosen)
                }
                onChooseActions(app) callback@{ shortcuts ->
                    if (!editing || refreshEditor !== refresh || generation != submissionGeneration || !canChoose(app)) return@callback
                    val available = shortcuts.filter {
                        it.key.userSerial == app.key.userSerial && it.key.packageName == app.key.packageName &&
                            it.key.className == app.key.className && it.key.shortcutId != null
                    }
                    if (available.isEmpty()) {
                        if (app.key !in excluded) select(app)
                    } else {
                        chooseApp(title, (listOf(app) + available).filterNot { it.key in excluded }) { chosen ->
                            select(chosen)
                        }
                    }
                }
            }
        }
        val addAction = button(context.getString(R.string.feed_add_action), editorSurface, editorText) {
            if (actions.size < FeedCard.MAX_ACTIONS) {
                chooseCardItem(context.getString(R.string.feed_add_action), actions) { chosen ->
                    if (actions.size < FeedCard.MAX_ACTIONS && chosen.key !in actions) {
                        actions.add(chosen.key)
                        redraw()
                    }
                }
            }
        }
        val featuredRows = column()
        lateinit var addFeatured: android.widget.Button
        addFeatured = button(context.getString(R.string.feed_add_featured), editorSurface, editorText) {
            VesnaPopupMenu(addFeatured, feedColors = feedColors).apply {
                add(R.string.feed_featured_app) {
                    val title = context.getString(if (featured == null) R.string.feed_add_featured else R.string.feed_replace_featured)
                    chooseCardItem(title, emptyList()) { chosen ->
                        featured = chosen.key
                        draft.featured = featured
                        if (featuredWidget != draft.original?.widget) featuredWidget?.let(onReleaseFeedWidget)
                        featuredWidget = null
                        draft.widget = null
                        redraw()
                    }
                }
                if (feedWidgetHost != null) add(R.string.feed_featured_widget) { pickFeedWidget(draft) }
                show {}
            }
        }
        refreshSaveControls = {
            save.isEnabled = !cardSavePending && !externalSaveInProgress && draft.pendingWidgetId == null && name.text.isNotBlank() && (actions.isNotEmpty() || featured != null || featuredWidget != null)
            save.alpha = if (save.isEnabled) 1f else 0.48f
            deleteButton?.apply {
                visibility = if (draft.index == null) View.GONE else View.VISIBLE
                isEnabled = !cardSavePending && !externalSaveInProgress
            }
        }
        fun refreshPreview() {
            preview.removeAllViews()
            if (name.text.isNotBlank() && name.text.toString() != appsByKey[featured]?.label) {
                preview.addView(label(name.text.toString(), 18f, editorText))
            }
            featuredWidget?.let { widget ->
                val providerLabel = feedWidgetHost?.label(widget)?.toString()
                    ?: context.getString(R.string.feed_widget_unavailable)
                preview.addView(label(providerLabel, 14f, editorText), margins(before = 4))
            }
            (listOfNotNull(featured) + actions).filter { it.userSerial in eligibleProfileSerials }.forEach { key ->
                val app = appsByKey[key]
                if (app != null) preview.addView(appButton(app, editorSurface, editorText) { onLaunch(app) }, margins(before = 4))
                else preview.addView(label(unavailable(key), 14f, editorText), margins(before = 4))
            }
            refreshSaveControls?.invoke()
        }
        redraw = {
            featuredRows.removeAllViews()
            featured?.takeIf { it.userSerial in eligibleProfileSerials }?.let { key ->
                val title = appsByKey[key]?.accessibilityLabel ?: unavailable(key)
                featuredRows.addView(row().apply {
                    addView(label(title, 16f, editorText), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(iconButton(R.drawable.ic_clear_search, context.getString(R.string.feed_remove_action, title)) {
                        featured = null
                        draft.featured = featured
                        redraw()
                    },
                        LinearLayout.LayoutParams(dp(48), dp(48)))
                })
            }
            featuredWidget?.let { widget ->
                val title = feedWidgetHost?.label(widget)?.toString()
                    ?: context.getString(R.string.feed_widget_unavailable)
                featuredRows.addView(row().apply {
                    addView(label(title, 16f, editorText), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(iconButton(R.drawable.ic_clear_search, context.getString(R.string.feed_remove_action, title)) {
                        if (featuredWidget != draft.original?.widget) featuredWidget?.let(onReleaseFeedWidget)
                        featuredWidget = null
                        draft.widget = null
                        redraw()
                    },
                        LinearLayout.LayoutParams(dp(48), dp(48)))
                })
            }
            addFeatured.setText(if (featured == null && featuredWidget == null) R.string.feed_add_featured else R.string.feed_replace_featured)
            addFeatured.visibility = if (featuredWidget != null || featured == null || featured?.let { it.userSerial in eligibleProfileSerials } == true) {
                View.VISIBLE
            } else View.GONE
            addFeatured.isEnabled = draft.pendingWidgetId == null
            addFeatured.alpha = if (addFeatured.isEnabled) 1f else 0.48f
            actionRows.removeAllViews()
            actions.filter { it.userSerial in eligibleProfileSerials }.forEach { key ->
                val title = appsByKey[key]?.accessibilityLabel ?: unavailable(key)
                actionRows.addView(row().apply {
                    addView(label(title, 16f, editorText), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(iconButton(R.drawable.ic_clear_search, context.getString(R.string.feed_remove_action, title)) {
                        actions.remove(key)
                        redraw()
                    },
                        LinearLayout.LayoutParams(dp(48), dp(48)))
                })
            }
            addAction.visibility = if (actions.size < FeedCard.MAX_ACTIONS) View.VISIBLE else View.GONE
            refreshPreview()
        }
        editor.addView(preview, margins(before = 18, after = 28))
        name.minimumHeight = dp(56)
        editor.addView(name, margins(after = 12))
        editor.addView(ComposeView(context).apply {
            setContent {
                VesnaTheme(dark = darkEditor, colorScheme = editorColors) {
                    FeedCardConditionsEditor(
                        draft.conditions,
                        connectionState,
                        onChange = {
                            draft.conditions = it
                            refreshCardConnectionState()
                            refreshSaveControls?.invoke()
                        },
                    )
                }
            }
        }, margins(after = 20))
        editor.addView(ComposeView(context).apply {
            id = R.id.feed_card_hours
            setContent {
                VesnaTheme(dark = darkEditor, colorScheme = editorColors) {
                    FeedCardHoursEditor(draft.hours) { draft.hours = it }
                }
            }
        }, margins(after = 20))
        editor.addView(label(context.getString(R.string.feed_featured), 16f, editorText).apply {
            setTypeface(typeface, Typeface.BOLD)
        })
        editor.addView(label(context.getString(R.string.feed_featured_detail), 14f, editorText), margins(before = 4, after = 12))
        editor.addView(featuredRows)
        editor.addView(addFeatured, margins(after = 28))
        editor.addView(label(context.getString(R.string.feed_actions), 16f, editorText).apply {
            setTypeface(typeface, Typeface.BOLD)
        })
        editor.addView(label(context.getString(R.string.feed_actions_detail), 14f, editorText), margins(before = 4, after = 12))
        editor.addView(actionRows)
        editor.addView(addAction, margins(after = 12))
        deleteButton = button(context.getString(R.string.feed_delete_card), editorSurface, editorText) {
            val generation = screenGeneration
            val dialog = AlertDialog.Builder(context)
                .setMessage(context.getString(R.string.feed_confirm_delete, draft.original?.name ?: draft.name))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.feed_delete_card) { _, _ ->
                    if (editing && editorDraft === draft && generation == screenGeneration) {
                        saveCard(draft, delete = true)
                    }
                }.create()
            chooser = dialog
            dialog.setOnDismissListener { if (chooser === dialog) chooser = null }
            dialog.show()
        }
        editor.addView(deleteButton, margins(before = 8))
        addScroll(editor)
        name.doAfterTextChanged { draft.name = it?.toString().orEmpty(); refreshPreview() }
        requestFocus()
        var editorResolutionGeneration = -1
        refresh = refresh@{
            if (!canEditCard(draft)) {
                showCardEditor(draft)
                return@refresh
            }
            redraw()
            val generation = submissionGeneration
            if (editorResolutionGeneration != generation) {
                editorResolutionGeneration = generation
                val draftKeys = (actions + listOfNotNull(featured)).filter { key ->
                    key.shortcutId != null && key.userSerial in eligibleProfileSerials &&
                        cards.none { it.featured == key || key in it.actions }
                }
                draftKeys.groupBy { it.copy(shortcutId = null) }.forEach { (key, keys) ->
                    val parent = appsByKey[key]?.takeIf { it.key !in hiddenApps }
                    if (parent != null) {
                        onChooseActions(parent) callback@{ shortcuts ->
                            if (!editing || refreshEditor !== refresh || generation != submissionGeneration ||
                                !canChoose(parent) || parent.key in hiddenApps
                            ) return@callback
                            val resolved = shortcuts.filter {
                                it.key in keys && (it.key == featured || it.key in actions)
                            }
                            if (resolved.isNotEmpty()) {
                                appsByKey = appsByKey + resolved.associateBy { it.key }
                                redraw()
                            }
                        }
                    }
                }
            }
        }
        refreshEditor = refresh
        refresh()
    }

    private fun saveCard(draft: EditorDraft, delete: Boolean) {
        if (cardSavePending || externalSaveInProgress || !editing || editorDraft !== draft || !canEditCard(draft)) return
        val index = draft.index
        if (delete && index == null) return
        val generation = screenGeneration
        val submitted = draft.card()
        val committed = submitted.copy(name = submitted.name.trim())
        val updated = cards.toMutableList().apply {
            if (delete) removeAt(requireNotNull(index))
            else if (index == null) add(committed)
            else set(index, committed)
        }
        if (index == null && !delete) draft.pendingNew = committed
        cardSavePending = true
        refreshSaveControls?.invoke()
        onSaveCards(updated) { success ->
            cardSavePending = false
            val current = editing && editorDraft === draft && generation == screenGeneration && !detached && feedResumed
            if (success) {
                val retainedWidget = if (delete) null else committed.widget
                draft.original?.widget?.takeIf { it != retainedWidget }?.let(onReleaseFeedWidget)
                draft.pendingWidgetId?.let(onReleaseFeedWidgetId)
                draft.pendingWidgetId = null
                refreshSavedCards()
                if (current) {
                    if (!delete) {
                        val savedIndex = index ?: updated.lastIndex
                        if (cards.getOrNull(savedIndex) == committed) {
                            draft.index = savedIndex
                            draft.original = committed
                        }
                    }
                    if (draft.card() == submitted) closeCardEditor(draft)
                }
            } else {
                draft.pendingNew = null
                if (current) {
                    Toast.makeText(context, R.string.app_launch_failed, Toast.LENGTH_SHORT).show()
                }
            }
            if (editing) {
                if (detached || !feedResumed) deferredCardRefresh = true
                else refreshSaveControls?.invoke()
            }
        }
    }

    private fun chooseApp(title: String, choices: List<LauncherApp>, selected: (LauncherApp) -> Unit) {
        hideKeyboard()
        val generation = chooserGeneration
        if (choices.isEmpty()) {
            val dialog = AlertDialog.Builder(context).setMessage(R.string.feed_no_available_apps)
                .setPositiveButton(android.R.string.ok, null).create()
            chooser = dialog
            dialog.setOnDismissListener { if (chooser === dialog) chooser = null }
            dialog.show()
            return
        }
        val search = EditText(context).apply { setHint(R.string.drawer_search_hint) }
        val list = ListView(context)
        val adapter = ArrayAdapter<String>(context, android.R.layout.simple_list_item_1)
        list.adapter = adapter
        var filtered = choices
        fun updateChoices() {
            val needle = searchKey(search.text.toString())
            filtered = choices.filter { searchKey(it.accessibilityLabel).contains(needle) }
            adapter.clear()
            adapter.addAll(filtered.map { it.accessibilityLabel })
        }
        val content = column().apply {
            addView(search)
            addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360)))
        }
        val dialog = AlertDialog.Builder(context).setTitle(title).setView(content)
            .setNegativeButton(android.R.string.cancel, null).create()
        search.doAfterTextChanged { updateChoices() }
        list.setOnItemClickListener { _, _, position, _ ->
            val app = filtered[position]
            dialog.dismiss()
            if (generation == chooserGeneration && canChoose(app)) selected(app)
        }
        chooser = dialog
        dialog.setOnDismissListener { if (chooser === dialog) chooser = null }
        updateChoices()
        dialog.show()
    }

    private fun feedColumns(): Int = feedSuggestionColumns(
        if (width > 0) width - paddingLeft - paddingRight else resources.displayMetrics.widthPixels,
        resources.displayMetrics.density,
        resources.displayMetrics.scaledDensity,
    )

    private fun invalidateShortcutSuggestions() {
        shortcutGeneration++
        shortcutAccessJob?.cancel()
        shortcutAccessJob = null
        shortcutJob?.cancel()
        shortcutJob = null
        shortcutIconJobs.forEach { it.cancel() }
        shortcutIconJobs.clear()
        shortcutSource.invalidate()
        shortcutSnapshot = null
        shortcutUsage = emptyMap()
        shortcutEligibleSerials = emptySet()
        displayedShortcuts = emptyList()
        shortcutsLoaded = false
        shortcutGrid?.let { grid ->
            grid.removeAllViews()
            (grid.parent as? ViewGroup)?.removeView(grid)
        }
        shortcutGrid = null
    }

    private fun shortcutInScope(entry: ShortcutSearchEntry.AndroidShortcut): Boolean =
        entry.key.userSerial in eligibleProfileSerials &&
            appsByKey.values.any { app ->
                app.key.userSerial == entry.key.userSerial && app.key.packageName == entry.key.packageName &&
                    app.key.shortcutId == null && app.key.legacyId == null && app.key !in hiddenApps
            } &&
            hiddenApps.none { key ->
                key.userSerial == entry.key.userSerial && key.packageName == entry.key.packageName &&
                    key.shortcutId == entry.key.shortcutId
            } &&
            (entry.activity == null || AppKey(entry.activity.packageName, entry.activity.className, entry.key.userSerial) !in hiddenApps)

    private fun shortcutSnapshotValid(snapshot: ShortcutSearchSnapshot): Boolean {
        val monitor = VesnaApplication.graph(context).packageChangeMonitor
        return snapshot === shortcutSnapshot && isAttachedToWindow && hasWindowFocus() && feedResumed && shortcutScreenOn && isShown && !hasSearchQuery &&
            !editing && !managing && !mediaSettings && feedPreferences.showFrequentShortcuts &&
            shortcutEligibleSerials == eligibleProfileSerials && shortcutPackageRevision == monitor.revision.value &&
            shortcutRevision == monitor.shortcutRevision.value && snapshot.hostAccess == ShortcutHostAccess.AVAILABLE &&
            shortcutSource.isCurrent(snapshot)
    }

    private fun ensureShortcutSuggestions() {
        if (!isAttachedToWindow || !hasWindowFocus() || !feedResumed || !shortcutScreenOn || !isShown || hasSearchQuery ||
            !feedPreferences.showFrequentShortcuts || editing || managing || mediaSettings ||
            eligibleProfileSerials.isEmpty() || shortcutJob != null || shortcutsLoaded
        ) return
        val scope = providerScope ?: return
        val generation = shortcutGeneration
        val eligible = eligibleProfileSerials.toSet()
        val monitor = VesnaApplication.graph(context).packageChangeMonitor
        if (shortcutCatalogueRevision != monitor.revision.value) return
        val packageRevision = monitor.revision.value
        val revision = monitor.shortcutRevision.value
        shortcutJob = scope.launch {
            try {
                val usage = shortcutHistory.usageSnapshot()
                if (usage.values.all { it.count <= 0 }) {
                    if (generation == shortcutGeneration) shortcutsLoaded = true
                    return@launch
                }
                val snapshot = shortcutSource.load(eligible)
                if (generation != shortcutGeneration || !isAttachedToWindow || !hasWindowFocus() ||
                    !feedResumed || !shortcutScreenOn || !isShown || !feedPreferences.showFrequentShortcuts || hasSearchQuery || editing || managing ||
                    mediaSettings || eligible != eligibleProfileSerials || packageRevision != monitor.revision.value ||
                    shortcutCatalogueRevision != packageRevision || revision != monitor.shortcutRevision.value
                ) return@launch
                if (snapshot.hostAccess == ShortcutHostAccess.UNAVAILABLE) return@launch
                shortcutsLoaded = true
                shortcutUsage = usage
                shortcutEligibleSerials = eligible
                shortcutPackageRevision = packageRevision
                shortcutRevision = revision
                shortcutSnapshot = snapshot
                shortcutJob = null
                renderShortcutGrid()
            } finally {
                if (generation == shortcutGeneration) shortcutJob = null
            }
        }
    }

    private fun shortcutGridVisible(): Boolean {
        val grid = shortcutGrid ?: return false
        return grid.childCount > 0 && isAttachedToWindow && hasWindowFocus() && isShown && feedResumed && shortcutScreenOn &&
            windowVisibility == View.VISIBLE && grid.isShown && grid.getGlobalVisibleRect(shortcutVisibleRect)
    }

    private fun updateShortcutAccessWatcher() {
        if (!shortcutGridVisible()) {
            shortcutAccessJob?.cancel()
            shortcutAccessJob = null
            return
        }
        if (shortcutAccessJob?.isActive == true) return
        val snapshot = shortcutSnapshot
        if (snapshot == null || !shortcutSnapshotValid(snapshot) || displayedShortcuts.any { !shortcutInScope(it) }) {
            invalidateShortcutSuggestions()
            return
        }
        shortcutAccessJob = providerScope?.launch {
            while (true) {
                delay(shortcutAccessCheckIntervalMillis)
                if (!shortcutGridVisible() || shortcutSnapshot !== snapshot) {
                    shortcutAccessJob = null
                    return@launch
                }
                if (!shortcutSnapshotValid(snapshot) || displayedShortcuts.any { !shortcutInScope(it) }) {
                    invalidateShortcutSuggestions()
                    return@launch
                }
            }
        }
    }

    private fun renderShortcutGrid() {
        val host = shortcutHost ?: return
        shortcutAccessJob?.cancel()
        shortcutAccessJob = null
        shortcutIconJobs.forEach { it.cancel() }
        shortcutIconJobs.clear()
        displayedShortcuts = emptyList()
        shortcutGrid = null
        host.removeAllViews()
        val snapshot = shortcutSnapshot ?: return
        if (snapshot.hostAccess != ShortcutHostAccess.AVAILABLE) return
        if (!shortcutSnapshotValid(snapshot)) {
            invalidateShortcutSuggestions()
            return
        }
        val shortcuts = snapshot.frequentShortcuts(shortcutUsage, feedColumns() * feedPreferences.suggestedShortcutRows, ::shortcutInScope)
        if (shortcuts.isEmpty()) return
        displayedShortcuts = shortcuts
        val grid = suggestionGrid(shortcuts.map { feedShortcutButton(it, snapshot) }, feedColumns())
        shortcutGrid = grid
        host.addView(grid)
        grid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateShortcutAccessWatcher() }
        updateShortcutAccessWatcher()
    }

    private fun suggestionGrid(items: List<TextView>, columns: Int): LinearLayout = column().apply {
        items.chunked(columns).forEach { group ->
            addView(row().apply {
                group.forEach { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
                repeat(columns - group.size) {
                    addView(Space(context), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                }
            })
        }
    }

    private fun suggestionButton(text: String, description: String, click: () -> Unit): TextView =
        object : TextView(context) {
            override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
        }.apply {
            this.text = text
            contentDescription = description
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = dp(48)
            setPaddingRelative(dp(4), dp(8), dp(4), dp(8))
            compoundDrawablePadding = dp(4)
            background = RippleDrawable(ColorStateList.valueOf(0x338590ae), null, rounded(Color.WHITE, 28))
            isFocusable = true
            isClickable = true
            setOnClickListener { click() }
        }.feedPaint(FeedPaint.SUGGESTION)

    private fun setSuggestionIcon(view: TextView, drawable: android.graphics.drawable.Drawable?) {
        val icon = (drawable?.constantState?.newDrawable(resources) ?: drawable)?.mutate()
        icon?.setBounds(0, 0, dp(48), dp(48))
        view.setCompoundDrawablesRelative(null, icon, null, null)
    }

    private fun feedAppButton(app: LauncherApp): TextView =
        suggestionButton(app.label, app.accessibilityLabel) {
            if (feedPreferences.showFrequentApps && !hasSearchQuery &&
                app.key.userSerial in eligibleProfileSerials && app.key !in hiddenApps
            ) appsByKey[app.key]?.let(onLaunch)
        }.also { setSuggestionIcon(it, app.icon) }

    private fun feedShortcutButton(entry: ShortcutSearchEntry.AndroidShortcut, snapshot: ShortcutSearchSnapshot): TextView {
        val button = suggestionButton(entry.label, context.getString(R.string.search_shortcut_label, entry.publisherLabel, entry.label)) {
            if (shortcutSnapshotValid(snapshot) && shortcutInScope(entry) &&
                snapshot.entries.any { it === entry } && shortcutSource.launch(entry)
            ) {
                shortcutHistory.recordSuccessfulLaunch(entry.key)
                onShortcutLaunched()
            } else if (snapshot === shortcutSnapshot) {
                invalidateShortcutSuggestions()
            }
        }
        providerScope?.launch {
            val icon = shortcutSource.icon(entry, resources.displayMetrics.densityDpi)
            val parent = button.parent as? ViewGroup
            if (shortcutSnapshotValid(snapshot) && shortcutInScope(entry) && parent != null && parent.parent === shortcutGrid) {
                setSuggestionIcon(button, icon)
            }
        }?.let { shortcutIconJobs.add(it) }
        return button
    }

    private fun canChoose(app: LauncherApp): Boolean = app.key.userSerial in eligibleProfileSerials &&
        (app.key in appsByKey || (app.key.shortcutId != null && appsByKey.values.any { parent ->
            parent.key.shortcutId == null && parent.key.packageName == app.key.packageName &&
                parent.key.userSerial == app.key.userSerial && parent.key !in hiddenApps
        }))

    private fun unavailable(key: AppKey) = context.getString(R.string.feed_unavailable_app, key.packageName)

    private fun appButton(app: LauncherApp, background: Int, foreground: Int, click: () -> Unit): TextView =
        button(app.label, background, foreground) { if (app.key.userSerial in eligibleProfileSerials && app.key in appsByKey) click() }.apply {
            tag = app.key
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            contentDescription = app.accessibilityLabel
            val icon = app.icon?.constantState?.newDrawable(resources)?.mutate()
            icon?.setBounds(0, 0, dp(24), dp(24))
            setCompoundDrawablesRelative(icon, null, null, null)
            compoundDrawablePadding = dp(10)
        }

    private fun iconButton(icon: Int, description: String, click: () -> Unit) =
        android.widget.ImageButton(context, null, android.R.attr.borderlessButtonStyle).apply {
            setImageResource(icon)
            if (editing || managing || mediaSettings) imageTintList = ColorStateList.valueOf(editorText)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = description
            setOnClickListener { click() }
        }

    private fun addCardHeader(titleId: Int, back: Int, save: TextView? = null) {
        // The Feed lets the search shadow escape its bounds. Scrolled cards must stay below the toolbar.
        screen.clipChildren = true
        screen.clipToPadding = true
        val title = label(context.getString(titleId), 22f, editorText).apply {
            minimumHeight = dp(56)
            typeface = resources.getFont(R.font.nunito_regular)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        val available = if (width > 0) width - paddingLeft - paddingRight else dp(resources.configuration.screenWidthDp)
        val stacked = save != null && title.paint.measureText(title.text.toString()) +
            save.paint.measureText(save.text.toString()) + dp(48 + 24 + 12) + screen.paddingLeft + screen.paddingRight > available
        screen.addView(row().apply {
            setPaddingRelative(0, dp(12), 0, dp(8))
            addView(iconButton(R.drawable.ic_settings_back, context.getString(back)) {
                handleBack()
            }, LinearLayout.LayoutParams(dp(48), dp(56)))
            addView(if (stacked) Space(context) else title,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (save != null) addView(save)
        })
        if (stacked) screen.addView(title, margins())
    }

    private fun addScroll(content: LinearLayout) {
        screen.addView(ScrollView(context).apply {
            isFillViewport = true
            setOnScrollChangeListener { _, _, _, _, _ -> updateShortcutAccessWatcher() }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateShortcutAccessWatcher() }
            addView(content)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun input(hintId: Int, color: Int, hintColor: Int) = EditText(context).apply {
        setSingleLine(true)
        setHint(hintId)
        setHintTextColor(hintColor)
        setTextColor(color)
        setTextSize(17f)
        inputType = InputType.TYPE_CLASS_TEXT
        background = null
        setPaddingRelative(dp(8), 0, dp(12), 0)
    }

    private fun button(text: String, fill: Int, foreground: Int, click: () -> Unit) =
        android.widget.Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            this.text = text
            setAllCaps(false)
            setTextColor(foreground)
            textSize = 16f
            minimumWidth = 0
            minimumHeight = dp(48)
            minWidth = 0
            minHeight = dp(48)
            setPaddingRelative(dp(12), 0, dp(12), 0)
            maxLines = if (editing || managing) Int.MAX_VALUE else 1
            if (editing || managing) typeface = resources.getFont(R.font.inter_medium)
            ellipsize = TextUtils.TruncateAt.END
            background = RippleDrawable(ColorStateList.valueOf(0x338590ae), rounded(fill, 28), rounded(Color.WHITE, 28))
            setOnClickListener { click() }
        }

    private fun label(text: String, size: Float, color: Int) = TextView(context).apply {
        this.text = text
        textSize = size
        if (editing || managing) typeface = resources.getFont(R.font.inter_regular)
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun row() = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }

    private fun column() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    private fun margins(height: Int = -2, before: Int = 0, after: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, if (height < 0) height else dp(height)).apply {
            topMargin = dp(before)
            bottomMargin = dp(after)
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        val SURFACE = 0xff242b3c.toInt()
        val MUTED = 0xffb6becf.toInt()
        val ACCENT = 0xffbbcaff.toInt()
    }
}
