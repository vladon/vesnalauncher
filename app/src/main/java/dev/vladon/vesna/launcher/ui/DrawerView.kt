package dev.vladon.vesna.launcher.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DRAWER_WORK_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.drawerProfileIntentFilter
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.data.discoverDrawerGroups
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.AppSearch
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.platform.SearchPackageTimeReader
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry
import dev.vladon.vesna.launcher.platform.ShortcutSearchSnapshot
import dev.vladon.vesna.launcher.platform.ShortcutSearchSource
import dev.vladon.vesna.launcher.platform.ShortcutHostAccess
import dev.vladon.vesna.launcher.settings.DrawerGrid
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.EXTRA_DRAWER_FOLDER_ID
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun openWorkProfileSettings(context: Context, security: Boolean = false) {
    val actions = if (security) listOf(Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS) else listOf(Settings.ACTION_SETTINGS)
    for (action in actions) {
        try {
            context.startActivity(Intent(action))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    Toast.makeText(context, R.string.drawer_work_settings_unavailable, Toast.LENGTH_SHORT).show()
}

/**
 * Full-height app drawer above Home. Opens by button or swipe-up, and closes
 * by button, downward fling, or Android Back.
 */
class DrawerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    var isLayoutLocked: () -> Boolean = { false }

    var onAppClick: ((LauncherApp) -> Boolean)? = null

    /** Launched when the user taps a search action; the drawer stays out of network decisions. */
    var onSearchAction: ((Intent) -> Unit)? = null

    /** Opt-in actions hand the query to another app only on tap. */
    internal var externalSearchActions = false
        set(value) {
            if (field == value) return
            field = value
            if (isOpen) applyFilter(resetScroll = false)
        }

    private val surfaceStyling: DrawerSurfaceStyling
    private val searchPreferences = LauncherSearchPreferences(context)
    private var renderedMicroresults: Boolean? = null
    private var renderedOneRow: Boolean? = null
    private var renderedFolders: Boolean? = null
    private var renderedShortcuts: Boolean? = null

    internal fun refreshSurfaceStyle() {
        surfaceStyling.refresh()
        styleTabs()
        adapter.labelColors?.let { colors ->
            for (index in 0 until predictions.childCount) {
                (predictions.getChildAt(index) as AppIconView).setDrawerLabelColors(colors)
            }
        }
        searchField.applySearchKeyboardPrivacy(searchPreferences.privateKeyboard)
        if (renderedShortcuts != searchPreferences.shortcutsEnabled) invalidateShortcutSearch()
        if (isOpen && (renderedMicroresults != searchPreferences.microresultsEnabled || renderedOneRow != searchPreferences.limitAppsToOneRow || renderedFolders != searchPreferences.foldersEnabled || renderedShortcuts != searchPreferences.shortcutsEnabled)) applyFilter(resetScroll = false)
    }

    internal var closeOnLaunch: () -> Boolean = { false }
    internal var rememberPosition = false
        set(value) {
            field = value
            if (!value) {
                homeReturnViewport = null
                autoCloseViewport = null
            }
        }

    internal var showFrequentApps = true
        set(value) {
            if (field == value) return
            field = value
            if (value) refreshPredictions() else updatePredictions(emptyList())
        }

    internal var fastScrollbar = true
        set(value) {
            if (field == value) return
            field = value
            syncFastScrollViewport()
            fastScroller.isEnabled = value
        }

    /** With the opt-in setting, opening the drawer focuses search and raises the keyboard. */
    internal var keyboardOnOpen = false
    internal var onItemOptions: ((LauncherApp, View) -> Unit)? = null

    /** Long-press on a drawer item arms a drag from the drawer (drag layer drives). */
    var onItemDragStarted: ((LauncherApp, View) -> Unit)? = null

    /** Released without moving: the app menu should open for this item. */
    var onItemDragReleased: ((LauncherApp, View) -> Unit)? = null
    var onItemDragCancelled: (() -> Unit)? = null
    var onItemDragMoved: ((LauncherApp, View) -> Unit)? = null
    var onOpenedChanged: ((Boolean) -> Unit)? = null
    internal var onDrawerActionsInvalidated: (() -> Unit)? = null
    internal var onSearchPresentationChanged: ((Boolean) -> Unit)? = null
    internal var obscuredByFeed = false
        set(value) {
            if (field == value) return
            field = value
            updateDrawerFocusability()
        }
    internal var isSearchOpen = false
        private set
    internal var isWindowSearchOpen = false
        private set

    internal var labelStyle: DrawerLabelStyle
        get() = adapter.labelStyle
        set(value) {
            if (adapter.labelStyle == value) return
            adapter.labelStyle = value
            appNames.visible = value.visible
            pager.labelStyle = value
            pager.showAppNames = value.visible
            folderDialog?.labelStyle = value
            requestLayout()
            post { updateGridCellHeight() }
            for (index in 0 until list.childCount) {
                (list.getChildAt(index) as? AppIconView)?.setDrawerLabelStyle(value)
            }
            for (index in 0 until predictions.childCount) {
                (predictions.getChildAt(index) as AppIconView).setDrawerLabelStyle(value)
            }
        }

    internal var showAppNames: Boolean
        get() = labelStyle.visible
        set(value) { labelStyle = labelStyle.copy(visible = value) }

    internal var gridConfiguration: DrawerGrid? = null
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            post { updateGridCellHeight() }
        }

    internal var foldersFirst = false
        set(value) {
            if (field == value) return
            field = value
            applyFilter(resetScroll = false)
        }

    internal var layoutMode = DrawerLayoutMode.GRID
        set(value) {
            if (field == value) return
            field = value
            adapter.singleColumn = value == DrawerLayoutMode.LIST && !isSearchOpen
            pendingPageViewport = null
            homeReturnViewport = null
            autoCloseViewport = null
            if (value != DrawerLayoutMode.PAGED) pager.submitEntries(emptyList())
            pager.scrollToApp(0)
            applyFilter(resetScroll = true)
            requestLayout()
            post { updateGridCellHeight() }
        }

    internal var workAppsInOwnTab = true
        set(value) {
            if (field == value) return
            field = value
            drawerActionEpoch++
            if (!value && tabBarPlacement != DrawerTabBarPlacement.NONE && restoredTabId == DRAWER_WORK_TAB_ID) restoredTabId = null
            if (!value && tabBarPlacement != DrawerTabBarPlacement.NONE && tabWork.hasFocus()) searchField.requestFocus()
            rebuildTabs()
            if (!value && tabBarPlacement != DrawerTabBarPlacement.NONE && workTabActive) selectTab(DRAWER_APPS_TAB_ID)
            else {
                updateWorkState()
                applyFilter(resetScroll = false)
            }
        }

    internal var tabBarPlacement = DrawerTabBarPlacement.NONE
        set(value) {
            if (field == value) return
            val wasNone = field == DrawerTabBarPlacement.NONE
            val focusedTab = tabsScroller.findFocus()
            field = value
            drawerActionEpoch++
            if (value == DrawerTabBarPlacement.NONE) {
                if (tabsScroller.hasFocus()) searchField.requestFocus()
                restoredTabId = null
                selectTab(DRAWER_APPS_TAB_ID)
            } else if (!workAppsInOwnTab && workTabActive) selectTab(DRAWER_APPS_TAB_ID)
            val parent = tabsScroller.parent as LinearLayout
            val params = tabsScroller.layoutParams as LinearLayout.LayoutParams
            params.bottomMargin = if (value == DrawerTabBarPlacement.BOTTOM) 0 else tabsTopBottomMargin
            parent.removeView(tabsDivider)
            parent.removeView(tabsScroller)
            val index = if (value == DrawerTabBarPlacement.BOTTOM) parent.childCount else parent.indexOfChild(workPausedBanner)
            parent.addView(tabsDivider, index)
            parent.addView(tabsScroller, index + 1, params)
            tabsDivider.isVisible = value == DrawerTabBarPlacement.BOTTOM
            rebuildTabs()
            if (value != DrawerTabBarPlacement.NONE) focusedTab?.requestFocus()
            updateWorkState()
            applyFilter(resetScroll = wasNone || value == DrawerTabBarPlacement.NONE)
            requestLayout()
        }

    /** Scales artwork; grid cells expand when needed to keep it visible. */
    internal var iconScale = 1f
        set(value) {
            if (field == value) return
            field = value
            adapter.iconScale = value
            pager.iconScale = value
            folderDialog?.iconScale = value
            requestLayout()
            post { updateGridCellHeight() }
            for (index in 0 until predictions.childCount) {
                (predictions.getChildAt(index) as AppIconView).artworkScale = value
            }
        }

    /** Shows the paused-work banner with a resume action (work profile in quiet mode). */
    internal var workAppsPaused = false
        set(value) {
            if (field == value) return
            field = value
            updateWorkState()
            if (value) onProfileAccessChanged?.invoke(eligibleProfileSerials)
            if (!updatingProfileSnapshot) refreshWorkLock()
            applyFilter(resetScroll = false)
        }

    internal var onProfileVisibilityInvalidated: (() -> Unit)? = null
    internal var onProfileAccessChanged: ((Set<Long>) -> Unit)? = null
    @Volatile internal var profileAccessPending = true
        private set
    @Volatile private var profileAccessEpoch = 0L
    internal var isHomeOwnedWindow: (() -> Boolean)? = null
    private var focusLostToHomeOwnedWindow = false
    internal var onWorkProfileSerialChanged: ((Long?) -> Unit)? = null
    internal val eligibleProfileSerials: Set<Long>
        get() = if (workAppsPaused && workProfileUserSerial == null) emptySet() else
            availableProfileSerials.filterTo(mutableSetOf()) { serial ->
                serial != workProfileUserSerial || (!workAppsPaused && !workProfileLocked)
            }

    private fun visibleProfileSerials(): Set<Long> {
        val eligible = eligibleProfileSerials
        if (tabBarPlacement != DrawerTabBarPlacement.NONE) return eligible
        if (workTabActive) return workProfileUserSerial?.takeIf { it in eligible }?.let { setOf(it) } ?: emptySet()
        return eligible.filterTo(mutableSetOf()) { it == personalProfileSerial || it in legacyOtherSerials }
    }

    /** Invoked by the banner's resume action; the caller toggles the profile's quiet mode off. */
    internal var onResumeWorkApps: (() -> Unit)? = null
        set(value) {
            field = value
            updateWorkState()
        }

    /** Invoked by the Work tab's Turn off action; the caller pauses the profile. */
    internal var onTurnOffWorkApps: (() -> Unit)? = null
        set(value) {
            field = value
            updateWorkState()
        }

    /**
     * The managed-profile serial backing the Work tab (#197); null when the device
     * has no managed profile; custom tabs remain available without one.
     */
    internal var workProfileUserSerial: Long? = null
        set(value) {
            val changed = field != value
            field = value
            if (changed) {
                onResumeWorkApps = null
                onTurnOffWorkApps = null
                onWorkProfileSerialChanged?.invoke(value)
                if (value == null && tabWork.hasFocus()) searchField.requestFocus()
                if (value == null && workTabActive) selectedTabId = DRAWER_APPS_TAB_ID
                if (value != null && restoredTabId == DRAWER_WORK_TAB_ID && (workAppsInOwnTab || tabBarPlacement == DrawerTabBarPlacement.NONE)) {
                    selectedTabId = DRAWER_WORK_TAB_ID
                    restoredTabId = null
                }
            }
            refreshWorkLock()
            if (changed) {
                rebuildTabs()
                updateWorkState()
                applyFilter(resetScroll = false)
            }
        }

    /** True while the Work tab is selected (only managed-profile apps are listed). */
    val workTabActive: Boolean get() = selectedTabId == DRAWER_WORK_TAB_ID

    internal var drawerActionEpoch: Long = 0
        private set(value) {
            field = value
            onDrawerActionsInvalidated?.invoke()
        }

    internal fun refreshProfileAccess() = refreshWorkLock()

    internal fun readProfileAccess(required: Set<Long>): DrawerProfileAccess =
        profileLifecycle.mask(profileAccessProvider?.invoke(required) ?: drawerProfileAccess(context.applicationContext, required))

    internal fun isProfileCurrent(serial: Long): Boolean {
        val epoch = profileAccessEpoch
        if (profileAccessPending || serial !in eligibleProfileSerials) return false
        val access = readProfileAccess(setOf(serial))
        return epoch == profileAccessEpoch && !profileAccessPending &&
            serial in eligibleProfileSerials && serial in access.availableSerials
    }

    internal fun isDrawerActionCurrent(app: LauncherApp, epoch: Long): Boolean =
        isOpen && epoch == drawerActionEpoch && drawerGroups === groupsStore.state.value &&
            app.key.userSerial in visibleProfileSerials() && isProfileCurrent(app.key.userSerial) && catalogue.any { it.key == app.key }

    /** The apps the drawer currently shows (already tab- and search-filtered). */
    internal val visibleApps: List<LauncherApp>
        get() = adapter.currentList.mapNotNull { (it as? DrawerEntry.App)?.app }

    /** Rebinds visible tiles so notification dots follow the badge state (#200). */
    internal fun refreshNotificationDots() {
        adapter.notifyDataSetChanged()
        pager.refreshNotificationDots()
        folderDialog?.refreshNotificationDots()
        for (index in 0 until predictions.childCount) {
            (predictions.getChildAt(index) as AppIconView).refreshNotificationBadge(predictionApps[index].key)
        }
    }

    /** Selects the tab the way the click handlers do (tests and focus restoration). */
    internal fun selectWorkTab(active: Boolean) {
        selectTab(if (active) DRAWER_WORK_TAB_ID else DRAWER_APPS_TAB_ID)
    }

    internal fun transferHeldDrawerAppToRoot() { heldDrawerApp = null }

    private val list: RecyclerView
    private val gridScroller: HorizontalScrollView
    private val pager: DrawerPager
    private val fastScroller: DrawerFastScroller
    private var hasFastScrollGutter = false
    private var compactHeader = false
    // HorizontalScrollView measures with unspecified width, but the drawer calculates the exact
    // viewport/overflow width; measuring child labels would expand the grid.
    private val grid = object : GridLayoutManager(context, MAX_APP_GRID_COLUMNS) {
        override fun isAutoMeasureEnabled() = false
    }
    private val appNames: GridAppNames
    private val header: LinearLayout
    private lateinit var mediaHost: LinearLayout
    private lateinit var predictions: LinearLayout
    private val frequentApps = FeedCards(context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
    internal var searchTimeReader = SearchPackageTimeReader(context)
    internal var historyUsageProvider: () -> Map<AppKey, SearchUsage> = frequentApps::usageSnapshot
    private var history = SearchHistoryRankings(emptyList(), emptyList(), emptyList())
    private var historyGeneration = 0L
    private var historyJob: Job? = null
    private var searchHiddenApps: Set<AppKey> = emptySet()
    private var historyTab = 0
    private lateinit var historyScroller: HorizontalScrollView
    private lateinit var historyTabs: List<TextView>
    private var predictionApps = emptyList<LauncherApp>()
    private var predictionColumns = MAX_APP_GRID_COLUMNS
    private var mediaCard: FeedMediaCard? = null
    private val mediaLifecycleObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
            refreshWorkLock()
            syncMediaCard()
            mediaCard?.refresh()
            refreshPredictions()
        } else if (event == Lifecycle.Event.ON_PAUSE) {
            focusLostToHomeOwnedWindow = false
            drawerActionEpoch++
            invalidateShortcutSearch()
        }
    }
    private val closeButton: View
    private val searchBar: View
    private val searchField: EditText
    private val searchIcon: Drawable?
    private val searchVerticalPadding: Int
    private val headerGap: Int
    private var showsSearchIcon = true
    private val clearSearchButton: View
    private val noResultsView: TextView
    private val workPausedBanner: View
    private val workResumeButton: Button
    private val workTabBar: LinearLayout
    private val tabsScroller: HorizontalScrollView
    private val tabsDivider: View
    private val tabsTopBottomMargin: Int
    private val tabApps: TextView
    private val tabWork: TextView
    private val profileSwitch: Button
    private val turnOffRow: View
    private val searchActionsView: LinearLayout
    private val adapter: DrawerAppsAdapter
    private val density = resources.displayMetrics.density
    private var contentInsets = Insets.NONE
    private var panelLeft = 0
    private var panelTop = 0
    private var searchColumns = MAX_APP_GRID_COLUMNS
    private var outsideTouch = false
    internal var groupsStore: DrawerGroupsStore = VesnaApplication.graph(context).drawerGroups
        set(value) {
            check(!isAttachedToWindow)
            field = value
            drawerGroups = value.state.value
            discoveredGroups = drawerGroups.cachedAutoMembers()
        }
    private var drawerGroups = groupsStore.state.value
    private var discoveredGroups: Map<DrawerSmartCategory, Collection<AppKey>> = drawerGroups.cachedAutoMembers()
    private var availableProfileSerials: Set<Long> = emptySet()
    internal var legacyOtherSerials: Set<Long> = emptySet()
        private set
    private var personalProfileSerial: Long? = null
    private var privacyRefreshPending = false
    private var profileRefreshJob: Job? = null
    internal var profileLifecycle = DrawerProfileLifecycle()
        set(value) {
            check(!isAttachedToWindow)
            field = value
        }
    internal val profileReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            profileLifecycle.onReceive(context, intent)
            refreshWorkLock()
            refreshDiscovery()
        }
    }
    private var profileReceiverRegistered = false
    private var updatingProfileSnapshot = false
    private var discoverySaveFailed = false
    internal var profileAccessProvider: ((Set<Long>) -> DrawerProfileAccess)? = null
        set(value) {
            field = value
            if (isAttachedToWindow) {
                refreshWorkLock()
                applyFilter(resetScroll = false)
            }
        }
    private var catalogue = emptyList<LauncherApp>()
    private var ownLauncher: LauncherApp? = null
    private var displayedAppKeys: Set<AppKey> = emptySet()
    private var heldDrawerApp: AppKey? = null
    internal var shortcutSource = ShortcutSearchSource(context)
        set(value) {
            check(!isAttachedToWindow)
            field = value
        }
    internal var shortcutHistory = FeedShortcutHistory(context)
        set(value) {
            check(!isAttachedToWindow)
            field = value
        }
    internal var providerCache = SearchProviderCache(context.applicationContext)
        set(value) {
            check(!isAttachedToWindow)
            field = value
        }
    private var shortcutSnapshot: ShortcutSearchSnapshot? = null
    private var shortcutEligible: Set<Long> = emptySet()
    private var shortcutPackageRevision = -1L
    private var shortcutRevision = -1L
    private var shortcutJob: Job? = null
    private val shortcutIcons = IdentityHashMap<ShortcutSearchEntry, Deferred<Drawable?>>()
    private var shortcutIconDensity = 0
    private var shortcutEpoch = 0L
    private var filterEpoch = 0L
    private var renderedQuery: String? = null
    private var renderedScope: String? = null
    private var renderedSearch: Boolean? = null
    private var renderedWindow: Boolean? = null
    private var drawerScope: CoroutineScope? = null
    private var discoveryJob: Job? = null
    private var selectedTabId = DRAWER_APPS_TAB_ID
    private var restoredTabId: String? = null
    private val tabViews = linkedMapOf<String, TextView>()
    private var workProfileLocked = false
    private var folderDialog: DrawerFolderDialog? = null
    private var folderSortJob: Job? = null

    /** A decisive downward drag travels at least this far (3x touch slop). */
    private val minFlingDistancePx =
        3 * ViewConfiguration.get(context).scaledTouchSlop

    private var appSearch: AppSearch? = null
    private var pendingFocus: DrawerIdentity? = null
    private var focusSubmission = 0
    private var quickLaunchResult: DrawerEntry? = null
    private data class EnterTarget(val entry: DrawerEntry, val epoch: Long)
    private var enterTarget: EnterTarget? = null
    private var searchEnterKey = KeyEvent.KEYCODE_UNKNOWN
    private var resetScrollOnCommit = false
    private var horizontalResetPending = true
    private var horizontalViewportInitialized = false
    private var horizontalResetScheduled = false
    private var pendingHorizontalOffset: Int? = null
    private val commitScrollReset = Runnable(::resetScrollAfterFilter)
    private var refreshAnchor: DrawerIdentity? = null

    private data class Viewport(val identity: DrawerIdentity?, val position: Int, val offset: Int)

    private var pendingViewport: Viewport? = null
    private var pendingFolderState: Bundle? = null
    private var folderRestoreScheduled = false
    private var pendingPageViewport: Viewport? = null
    private var homeReturnViewport: Viewport? = null
    private var autoCloseViewport: Viewport? = null

    internal var isOpen = false
        private set

    init {
        inflate(context, R.layout.view_drawer, this)
        elevation = 8 * density

        adapter = DrawerAppsAdapter(
            onItemClick = ::launchDisplayedApp,
            onItemOptions = options@{ app, anchor ->
                if (!isOpen || drawerGroups !== groupsStore.state.value || !canUseApp(app) || app.key !in displayedAppKeys || catalogue.none { it.key == app.key }) return@options
                hideKeyboard()
                onItemOptions?.invoke(app, anchor)
            },
            onItemTouchHold = hold@{ app, anchor ->
                if (!isOpen || drawerGroups !== groupsStore.state.value || !canUseApp(app) || app.key !in displayedAppKeys || catalogue.none { it.key == app.key }) return@hold
                hideKeyboard()
                if (isLayoutLocked()) {
                    onItemOptions?.invoke(app, anchor)
                    return@hold
                }
                onItemDragStarted?.invoke(app, anchor)
                heldDrawerApp = app.key
                // While armed, the drag layer owns subsequent MOVE events; the UP
                // (no movement) arrives here and opens the app menu. The listener
                // removes itself in both terminal branches, so a recycled holder
                // never fires it with a stale app.
                anchor.setOnTouchListener { v, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_UP -> {
                            v.setOnTouchListener(null)
                            if (heldDrawerApp != app.key) return@setOnTouchListener true
                            heldDrawerApp = null
                            if (isOpen && drawerGroups === groupsStore.state.value && canUseApp(app) && app.key in displayedAppKeys && catalogue.any { it.key == app.key }) {
                                onItemDragReleased?.invoke(app, v)
                            } else {
                                onItemDragCancelled?.invoke()
                            }
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            v.setOnTouchListener(null)
                            if (heldDrawerApp == app.key &&
                                rootView.findViewById<LauncherDragLayer>(R.id.launcher_root)?.dispatchingTouchStream != true
                            ) {
                                heldDrawerApp = null
                                onItemDragCancelled?.invoke()
                            }
                            true
                        }
                        else -> false
                    }
                }
            },
            onAppsCommitted = {
                keepVisibleRowAfterRefresh()
                syncFastScroller()
                scheduleHorizontalReset()
                scheduleFolderRestore()
            },
        )
        adapter.onFolderClick = ::openFolder
        adapter.canShowOptions = { app -> app.key != ownLauncher?.key }
        adapter.onShortcutClick = ::launchShortcut
        adapter.isShortcutVisible = ::shortcutStillCurrent
        adapter.onShortcutIcon = ::loadShortcutIcon
        list = findViewById(R.id.drawer_list)
        list.setHasFixedSize(true)
        gridScroller = findViewById(R.id.drawer_grid_scroll)
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { updateGridCellHeight() } }
        pager = findViewById(R.id.drawer_pager)
        pager.bindEntry = adapter::bindEntry
        list.layoutManager = grid
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = when (adapter.currentList.getOrNull(position)) {
                is DrawerEntry.Shortcut, is DrawerEntry.Status, is DrawerEntry.Actions -> grid.spanCount
                else -> 1
            }
        }
        appNames = GridAppNames(list) { it.setDrawerLabelStyle(adapter.labelStyle) }
        list.adapter = adapter
        fastScroller = findViewById(R.id.drawer_fast_scroller)
        fastScroller.bindIndicator(findViewById(R.id.drawer_section_indicator))
        fastScroller.onSectionSelected = { position ->
            cancelPendingRestoreOnInput()
            if (list.scrollState != RecyclerView.SCROLL_STATE_IDLE) list.stopScroll()
            grid.scrollToPositionWithOffset(position, 0)
        }
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = syncFastScrollViewport(dy != 0)
        })
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncFastScrollViewport() }
        installDrawerFlingToClose(list)
        installDrawerFlingToClose(pager)

        noResultsView = findViewById(R.id.drawer_no_results)
        workPausedBanner = findViewById(R.id.drawer_work_paused)
        workResumeButton = findViewById(R.id.drawer_work_resume)
        workResumeButton.setOnClickListener {
            if (workProfileLocked && !workAppsPaused) {
                val serial = workProfileUserSerial ?: return@setOnClickListener
                val epoch = profileAccessEpoch
                drawerScope?.launch {
                    val access = withContext(Dispatchers.IO) { readProfileAccess(setOf(serial)) }
                    if (epoch == profileAccessEpoch && !profileAccessPending && serial == workProfileUserSerial &&
                        serial !in access.availableSerials && serial !in access.quietSerials &&
                        serial !in access.nonWorkSerials && (access.workSerial == null || access.workSerial == serial) &&
                        (!access.inventoryComplete || serial in access.reportedSerials || serial in access.unidentifiedSerials)
                    ) openWorkProfileSettings(context, security = true) else refreshWorkLock()
                }
                return@setOnClickListener
            }
            val resume = onResumeWorkApps
            if (resume != null) {
                resume.invoke()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val serial = workProfileUserSerial
                drawerScope?.launch {
                    val openSettings = withContext(Dispatchers.IO) {
                        try {
                            val userManager = context.getSystemService(UserManager::class.java)
                            val profile = serial?.let { userManager?.getUserForSerialNumber(it) }
                            if (profile == null || userManager == null || serial != workProfileUserSerial ||
                                profile == Process.myUserHandle() || profile !in userManager.userProfiles ||
                                !userManager.isQuietModeEnabled(profile)) false else {
                                userManager.requestQuietModeEnabled(false, profile)
                                false
                            }
                        } catch (_: SecurityException) {
                            true
                        } catch (_: IllegalStateException) {
                            true
                        } catch (_: IllegalArgumentException) {
                            true
                        }
                    }
                    if (openSettings && serial == workProfileUserSerial) openWorkProfileSettings(context)
                    refreshWorkLock()
                }
            }
        }
        workTabBar = findViewById(R.id.drawer_work_tab_bar)
        tabsDivider = findViewById(R.id.drawer_tabs_divider)
        tabsScroller = findViewById(R.id.drawer_tabs_scroller)
        tabsTopBottomMargin = (tabsScroller.layoutParams as MarginLayoutParams).bottomMargin
        tabApps = findViewById(R.id.drawer_tab_apps)
        tabWork = findViewById(R.id.drawer_tab_work)
        turnOffRow = findViewById(R.id.drawer_turn_off_row)
        tabViews[DRAWER_APPS_TAB_ID] = tabApps
        tabViews[DRAWER_WORK_TAB_ID] = tabWork
        tabApps.tag = DRAWER_APPS_TAB_ID
        tabWork.tag = DRAWER_WORK_TAB_ID
        tabApps.setOnClickListener { selectTab(DRAWER_APPS_TAB_ID) }
        tabWork.setOnClickListener { selectTab(DRAWER_WORK_TAB_ID) }
        findViewById<Button>(R.id.drawer_turn_off_work).setOnClickListener { onTurnOffWorkApps?.invoke() }
        searchActionsView = findViewById(R.id.drawer_search_actions)
        (searchActionsView.parent as ViewGroup).removeView(searchActionsView)
        adapter.actionsView = searchActionsView
        historyScroller = findViewById(R.id.drawer_search_history_scroller)
        historyTabs = listOf(findViewById(R.id.drawer_search_frequent), findViewById(R.id.drawer_search_recent), findViewById(R.id.drawer_search_new_updated))
        historyTabs.forEachIndexed { index, tab ->
            tab.isSelected = index == historyTab
            tab.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.app.ActionBar\$Tab"
                }
            }
            tab.setOnClickListener {
                if (historyTab != index) {
                    historyTab = index
                    historyTabs.forEachIndexed { position, item -> item.isSelected = position == index }
                    applyFilter(resetScroll = true)
                }
            }
        }
        searchField = findViewById(R.id.drawer_search)
        searchBar = findViewById(R.id.drawer_search_bar)
        header = findViewById(R.id.drawer_header)
        profileSwitch = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            visibility = GONE
            tag = "drawer:profile-switch"
            minimumHeight = (48 * density).toInt()
            textSize = 14f
            setAllCaps(false)
            minWidth = (48 * density).toInt()
            maxWidth = (120 * density).toInt()
            setPaddingRelative((8 * density).toInt(), paddingTop, (8 * density).toInt(), paddingBottom)
            setOnClickListener { selectTab(if (workTabActive) DRAWER_APPS_TAB_ID else DRAWER_WORK_TAB_ID) }
        }
        (searchBar as LinearLayout).addView(profileSwitch, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        mediaHost = findViewById(R.id.drawer_media_host)
        predictions = findViewById(R.id.drawer_predictions)
        headerGap = (header.layoutParams as MarginLayoutParams).bottomMargin
        searchIcon = searchField.compoundDrawablesRelative[0]
        searchVerticalPadding = searchField.paddingTop
        searchField.setOnFocusChangeListener { _, focused ->
            searchBar.isActivated = focused
            if (!focused) {
                searchEnterKey = KeyEvent.KEYCODE_UNKNOWN
                enterTarget = null
            }
        }
        searchField.setOnKeyListener { _, keyCode, event ->
            if ((keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) ||
                event.flags and (KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_EDITOR_ACTION) != 0
            ) return@setOnKeyListener false

            val canHandle = event.hasNoModifiers() &&
                BaseInputConnection.getComposingSpanStart(searchField.text) < 0
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) {
                        // Keep Enter in search even without a unique match: TextView can
                        // otherwise move focus to a result that the adapter is replacing.
                        searchEnterKey = if (canHandle) keyCode else KeyEvent.KEYCODE_UNKNOWN
                        enterTarget = if (canHandle) quickLaunchResult?.let { EnterTarget(it, filterEpoch) } else null
                    }
                    searchEnterKey == keyCode
                }
                KeyEvent.ACTION_UP -> {
                    if (searchEnterKey != keyCode) return@setOnKeyListener false
                    val target = enterTarget
                    val result = quickLaunchResult
                    searchEnterKey = KeyEvent.KEYCODE_UNKNOWN
                    enterTarget = null
                    if (!event.isCanceled && canHandle && result != null && target != null && target.epoch == filterEpoch && result == target.entry) launchSearchResult(result)
                    true
                }
                else -> false
            }
        }
        clearSearchButton = findViewById(R.id.drawer_clear_search)
        clearSearchButton.setOnClickListener {
            // Restore focus before the cleared query hides the button.
            searchField.requestFocus()
            searchField.text.clear()
        }
        searchField.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    pendingFolderState = null
                    applyFilter(resetScroll = true)
                    if (isOpen && isSearchOpen && s.isNullOrBlank() && historyJob == null) refreshSearchHistory()
                }
            },
        )
        searchField.setOnEditorActionListener { field, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                field.clearFocus()
                hideKeyboard()
                true
            } else {
                false
            }
        }

        closeButton = findViewById(R.id.drawer_close)
        closeButton.setOnClickListener {
            if (isWindowSearchOpen && !searchField.text.isNullOrEmpty()) {
                searchField.requestFocus()
                searchField.text.clear()
            } else close()
        }
        surfaceStyling = DrawerSurfaceStyling(this, searchIcon, adapter, pager, searchActionsView)
        refreshSurfaceStyle()
        rebuildTabs()
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.drawer_title))
        updateDrawerFocusability()
        visibility = GONE
        animate().setDuration(ANIMATION_MS).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val content = getChildAt(0)
            outsideTouch = isOpen && isWindowSearchOpen &&
                (event.x < content.left || event.x >= content.right || event.y < content.top || event.y >= content.bottom)
        }
        if (outsideTouch) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                outsideTouch = false
                if (event.actionMasked == MotionEvent.ACTION_UP) close()
            }
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isOpen && !searchField.hasFocus() && event.action == KeyEvent.ACTION_DOWN &&
            !event.isCtrlPressed && !event.isMetaPressed && event.isPrintingKey && event.unicodeChar != 0 &&
            searchField.requestFocus()
        ) {
            // Append to the existing query and let EditText handle the original key,
            // including modifiers and composing accents.
            searchField.setSelection(searchField.length())
        }
        return super.dispatchKeyEvent(event)
    }

    private fun styleTabs() {
        val selectedColor = drawerGroups.tabs.firstOrNull { it.id == selectedTabId }?.color
        for ((id, view) in tabViews) {
            view.isSelected = id == selectedTabId
            if (id != DRAWER_APPS_TAB_ID && id != DRAWER_WORK_TAB_ID) {
                tabApps.background?.constantState?.newDrawable(resources)?.mutate()?.let { view.background = it }
                view.setTextColor(tabApps.textColors)
                if (id == selectedTabId && selectedColor != null) {
                    surfaceStyling.applyCustomTabColor(view, selectedColor)
                }
            }
        }
        profileSwitch.setTextColor(searchField.textColors)
        profileSwitch.text = if (workTabActive) tabApps.text else tabWork.text
        profileSwitch.contentDescription = profileSwitch.text
    }

    private fun rebuildTabs() {
        val focusedId = tabViews.entries.firstOrNull { it.value.hasFocus() }?.key
        val customIds = drawerGroups.tabs.map { it.id }.toSet()
        tabViews.keys.removeAll { it != DRAWER_APPS_TAB_ID && it != DRAWER_WORK_TAB_ID && it !in customIds }
        for (tab in drawerGroups.tabs) {
            val view = tabViews.getOrPut(tab.id) {
                TextView(context).apply {
                    tag = tab.id
                    typeface = tabApps.typeface
                    gravity = tabApps.gravity
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, tabApps.textSize)
                    setPaddingRelative(tabApps.paddingStart, tabApps.paddingTop, tabApps.paddingEnd, tabApps.paddingBottom)
                    minimumWidth = (96 * density + 0.5f).toInt()
                    minimumHeight = (48 * density + 0.5f).toInt()
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener { selectTab(tab.id) }
                }
            }
            view.text = tab.title
            view.contentDescription = if (tab.title.isBlank()) context.getString(R.string.drawer_tab_unnamed) else tab.title
        }
        val order = drawerGroups.orderedTabIds
        if ((0 until workTabBar.childCount).map { workTabBar.getChildAt(it).tag } != order) {
            workTabBar.removeAllViews()
            for (id in order) workTabBar.addView(tabViews.getValue(id))
        }
        tabWork.visibility = when {
            !workAppsInOwnTab -> GONE
            workProfileUserSerial != null -> VISIBLE
            customIds.isEmpty() -> INVISIBLE
            else -> GONE
        }
        val showTabs = tabBarPlacement != DrawerTabBarPlacement.NONE
        workTabBar.isVisible = showTabs
        tabsScroller.isVisible = showTabs
        val showProfileSwitch = !showTabs && workProfileUserSerial != null
        if (!showProfileSwitch && profileSwitch.hasFocus()) searchField.requestFocus()
        profileSwitch.isVisible = showProfileSwitch
        styleTabs()
        focusedId?.let { id -> tabViews[id]?.takeIf { it.isShown }?.requestFocus() }
    }

    private fun selectTab(id: String) {
        if (tabBarPlacement == DrawerTabBarPlacement.NONE && id != DRAWER_APPS_TAB_ID && id != DRAWER_WORK_TAB_ID) return
        if (id == DRAWER_WORK_TAB_ID && (workProfileUserSerial == null || (!workAppsInOwnTab && tabBarPlacement != DrawerTabBarPlacement.NONE))) return
        if (id != DRAWER_APPS_TAB_ID && id != DRAWER_WORK_TAB_ID && drawerGroups.tabs.none { it.id == id }) return
        if (id == selectedTabId) {
            if (restoredTabId != null) {
                restoredTabId = null
                applyFilter(resetScroll = false)
            }
            return
        }
        restoredTabId = null
        selectedTabId = id
        pendingViewport = null
        pendingPageViewport = null
        pendingFolderState = null
        homeReturnViewport = null
        autoCloseViewport = null
        pager.scrollToApp(0)
        styleTabs()
        updateWorkState()
        applyFilter(resetScroll = true)
    }

    private fun updateWorkState() {
        val unavailable = workAppsPaused || workProfileLocked
        workPausedBanner.isVisible = unavailable && (workTabActive || (selectedTabId == DRAWER_APPS_TAB_ID && workProfileUserSerial != null && !workAppsInOwnTab && tabBarPlacement != DrawerTabBarPlacement.NONE))
        findViewById<TextView>(R.id.drawer_work_paused_text).setText(
            if (workAppsPaused) R.string.drawer_work_paused else R.string.drawer_work_locked,
        )
        workResumeButton.setText(if (workProfileLocked && !workAppsPaused) R.string.drawer_work_open_security_settings else R.string.drawer_work_resume)
        workResumeButton.contentDescription = workResumeButton.text
        workResumeButton.isVisible = (workProfileLocked && !workAppsPaused && workProfileUserSerial != null) ||
            (workAppsPaused && !workProfileLocked &&
                (onResumeWorkApps != null || (workProfileUserSerial != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)))
        turnOffRow.isVisible = workTabActive && !unavailable && workProfileUserSerial?.let { it in eligibleProfileSerials } == true && onTurnOffWorkApps != null
    }

    private fun refreshWorkLock() {
        profileAccessEpoch++
        profileAccessPending = true
        drawerActionEpoch++
        discoveryJob?.cancel()
        discoveryJob = null
        folderSortJob?.cancel()
        folderSortJob = null
        profileRefreshJob?.cancel()
        invalidateShortcutSearch()
        ownLauncher = null
        displayedAppKeys = emptySet()
        val hadVisibleProfiles = availableProfileSerials.isNotEmpty()
        if (hadVisibleProfiles && isOpen) {
            if (layoutMode == DrawerLayoutMode.PAGED && pendingPageViewport == null) {
                val position = pager.viewportAppPosition()
                pendingPageViewport = Viewport(pager.identityAt(position), position, 0)
            }
            if (!pager.isVisible && pendingViewport == null && !resetScrollOnCommit) {
                pendingViewport = currentListViewport()
            }
            if (pendingFocus == null) pendingFocus = focusedIdentity()
        }
        availableProfileSerials = personalProfileSerial?.takeIf { it in availableProfileSerials }?.let(::setOf) ?: emptySet()
        legacyOtherSerials = emptySet()
        workProfileLocked = workProfileUserSerial != null
        updateWorkState()
        invalidateSearchHistory()
        onProfileAccessChanged?.invoke(availableProfileSerials)
        if (hadVisibleProfiles) {
            onProfileVisibilityInvalidated?.invoke()
            privacyRefreshPending = true
            quickLaunchResult = null
            enterTarget = null
            folderDialog?.maskProfileContent()
            updatePredictions(emptyList())
            list.isVisible = false
            gridScroller.isVisible = false
            pager.isVisible = false
            list.swapAdapter(null, true)
            list.recycledViewPool.clear()
            adapter.submitList(null)
            list.swapAdapter(adapter, true)
            pager.clearForProfilePrivacy()
        }
        val required = drawerGroups.requiredProfileSerials()
        val serial = workProfileUserSerial
        val provider = profileAccessProvider
        val store = groupsStore
        profileRefreshJob = drawerScope?.launch {
            val access = try {
                withContext(Dispatchers.IO) {
                    store.withDiscoveryLock {
                        val snapshot = profileLifecycle.mask(provider?.invoke(required)
                            ?: drawerProfileAccess(context.applicationContext, required))
                        if (provider == null) store.rememberProfileSerials(snapshot.reportedSerials, snapshot.verifiedWorkProfileSerials())
                        snapshot
                    }
                }
            } catch (_: IOException) {
                if (!discoverySaveFailed) {
                    discoverySaveFailed = true
                    Toast.makeText(context, R.string.drawer_groups_save_failed, Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            discoverySaveFailed = false
            if (serial != workProfileUserSerial || required != drawerGroups.requiredProfileSerials()) {
                refreshWorkLock()
                return@launch
            }
            val discovered = access.workSerial
            val selected = when {
                serial == null -> discovered
                serial in access.nonWorkSerials -> discovered
                discovered != null && discovered != serial -> discovered
                access.personalSerial != null && access.inventoryComplete &&
                    serial !in access.reportedSerials && serial !in access.unidentifiedSerials -> discovered
                else -> serial
            }
            if (selected != serial) {
                updatingProfileSnapshot = true
                try {
                    workAppsPaused = false
                    workProfileLocked = false
                } finally {
                    updatingProfileSnapshot = false
                }
                workProfileUserSerial = selected
                return@launch
            }
            val self = withContext(Dispatchers.IO) { ownLauncherFor(access.availableSerials) }
            if (serial != workProfileUserSerial || required != drawerGroups.requiredProfileSerials()) {
                refreshWorkLock()
                return@launch
            }
            ownLauncher = self
            personalProfileSerial = access.personalSerial ?: self?.key?.userSerial
            availableProfileSerials = access.availableSerials
            legacyOtherSerials = access.legacyOtherSerials
            updatingProfileSnapshot = true
            try {
                if (serial != null && (serial in access.reportedSerials || serial in access.quietSerials)) {
                    workAppsPaused = serial in access.quietSerials
                }
                workProfileLocked = serial != null && serial !in access.availableSerials && serial !in access.quietSerials
            } finally {
                updatingProfileSnapshot = false
            }
            if (restoredTabId == DRAWER_WORK_TAB_ID && serial == null && access.reportedSerials.size <= 1) {
                restoredTabId = null
            }
            updateWorkState()
            if (access.availableSerials.isEmpty()) folderDialog?.dismiss()
            profileAccessPending = false
            onProfileAccessChanged?.invoke(eligibleProfileSerials)
            applyFilter(resetScroll = false)
            if (isOpen && isSearchOpen) refreshSearchHistory()
            if (access.complete) refreshDiscovery()
        }
    }

    private fun folderTitle(folder: DrawerFolder): String = folder.title ?: context.getString(
        when (requireNotNull(folder.smartCategory)) {
            DrawerSmartCategory.ENTERTAINMENT -> R.string.drawer_group_entertainment
            DrawerSmartCategory.FINANCE -> R.string.drawer_group_finance
            DrawerSmartCategory.FOOD -> R.string.drawer_group_food
            DrawerSmartCategory.GAMES -> R.string.drawer_group_games
            DrawerSmartCategory.SHOPPING -> R.string.drawer_group_shopping
            DrawerSmartCategory.SOCIAL -> R.string.drawer_group_social
            DrawerSmartCategory.TRAVEL -> R.string.drawer_group_travel
        },
    )

    private fun invalidateSearchHistory() {
        historyGeneration++
        historyJob?.cancel()
        historyJob = null
        history = SearchHistoryRankings(emptyList(), emptyList(), emptyList())
        if (isOpen && isSearchOpen && searchField.text.isNullOrBlank()) {
            list.isVisible = false
            gridScroller.isVisible = false
            list.swapAdapter(null, true)
            adapter.submitList(null)
            list.swapAdapter(adapter, true)
        }
    }

    private fun refreshSearchHistory() {
        invalidateSearchHistory()
        if (!isOpen || !isSearchOpen || !searchField.text.isNullOrBlank()) return
        val scope = drawerScope ?: return
        val eligible = eligibleProfileSerials
        if (eligible.isEmpty()) return
        val hidden = searchHiddenApps
        val candidates = catalogue.filter { it.key.userSerial in eligible && it.key !in hidden && it.key.shortcutId == null }
        val generation = historyGeneration
        val reader = searchTimeReader
        val usageProvider = historyUsageProvider
        historyJob = scope.launch {
            try {
                val times = reader.read(candidates.map { it.key }, eligible)
                val usage = withContext(Dispatchers.IO) { usageProvider() }
                val ranked = withContext(Dispatchers.Default) { rankSearchHistory(candidates, hidden, eligible, usage, times) }
                if (generation != historyGeneration || !isOpen || !isSearchOpen ||
                    eligible != eligibleProfileSerials || hidden != searchHiddenApps) return@launch
                history = ranked
                applyFilter(resetScroll = false)
            } finally {
                if (generation == historyGeneration) historyJob = null
            }
        }
    }

    private fun searchHistoryEntries(): List<DrawerEntry> {
        val ranked = when (historyTab) {
            1 -> history.recent
            2 -> history.newUpdated
            else -> history.frequent
        }
        val eligible = visibleProfileSerials()
        val groupKeys = if (selectedTabId != DRAWER_APPS_TAB_ID && selectedTabId != DRAWER_WORK_TAB_ID) {
            drawerGroups.tabApps(selectedTabId, discoveredGroups).toHashSet()
        } else null
        return ranked.asSequence().filter { app ->
            app.key.userSerial in eligible && app.key !in searchHiddenApps &&
                (selectedTabId != DRAWER_WORK_TAB_ID || app.key.userSerial == workProfileUserSerial) &&
                (groupKeys == null || app.key in groupKeys)
        }.map { DrawerEntry.App(it) }.toList()
    }

    private fun projectEntries(query: String): List<DrawerEntry> {
        val search = appSearch ?: return emptyList()
        val visibleProfiles = visibleProfileSerials()
        val entries = drawerEntries(
            drawerGroups, selectedTabId, search.filter(null), search.filter(query), query, discoveredGroups,
            workProfileUserSerial, workAppsPaused || workProfileLocked, visibleProfiles,
            searchPreferences.foldersEnabled, foldersFirst,
            separateWorkApps = workAppsInOwnTab && tabBarPlacement != DrawerTabBarPlacement.NONE,
            customTabsVisible = tabBarPlacement != DrawerTabBarPlacement.NONE,
            folderTitle = ::folderTitle,
        )
        return addOwnLauncherSearchResult(entries, ownLauncher, query, selectedTabId, visibleProfiles)
    }

    private fun applyFilter(resetScroll: Boolean) {
        if (restoredTabId == DRAWER_WORK_TAB_ID && workProfileUserSerial == null) return
        filterEpoch++
        val query = searchField.text?.toString().orEmpty()
        val queryChanged = renderedQuery != query || renderedScope != selectedTabId ||
            renderedSearch != isSearchOpen || renderedWindow != isWindowSearchOpen
        if (queryChanged) {
            drawerActionEpoch++
            if (adapter.maskShortcutRows(list) && isOpen) searchField.requestFocus()
            renderedQuery = query
            renderedScope = selectedTabId
            renderedSearch = isSearchOpen
            renderedWindow = isWindowSearchOpen
        }
        // A package refresh can supersede a pending search diff. Carry the reset
        // forward to the result list that actually commits.
        if (resetScroll) {
            pendingViewport = null
            pendingHorizontalOffset = null
            resetScrollOnCommit = true
        }
        val microresults = searchPreferences.microresultsEnabled
        val oneRow = searchPreferences.limitAppsToOneRow
        val shortcutsEnabled = searchPreferences.shortcutsEnabled
        renderedMicroresults = microresults
        renderedOneRow = oneRow
        renderedFolders = searchPreferences.foldersEnabled
        renderedShortcuts = shortcutsEnabled
        val search = appSearch
        val filtered = if (isSearchOpen && query.isBlank()) searchHistoryEntries() else projectEntries(query)
        if (shortcutsEnabled && query.isNotBlank()) ensureShortcutSnapshot()
        if (!shortcutsEnabled && (shortcutSnapshot != null || shortcutJob != null)) invalidateShortcutSearch()
        val snapshot = if (query.isNotBlank()) shortcutSnapshot?.takeIf(::shortcutSnapshotValid) else null
        val shortcuts = if (snapshot != null) {
            val shortcutProfiles = visibleProfileSerials()
            val shortcutGroupKeys = if (selectedTabId != DRAWER_APPS_TAB_ID && selectedTabId != DRAWER_WORK_TAB_ID) {
                drawerGroups.tabApps(selectedTabId, discoveredGroups)
            } else null
            snapshot.filter(query).asSequence()
                .filter { shortcutInScope(it, shortcutProfiles, shortcutGroupKeys) }
                .map { DrawerEntry.Shortcut(it, query, selectedTabId, snapshot.generation, isSearchOpen, isWindowSearchOpen) }
                .toList()
        } else emptyList()
        val unavailable = query.isNotBlank() && shortcutsEnabled &&
            snapshot != null &&
            (snapshot.hostAccess != ShortcutHostAccess.AVAILABLE || selectedTabId == DRAWER_WORK_TAB_ID)
        val actionsEpoch = filterEpoch
        val calculated = populateSearchExtras(
            searchActionsView, query, externalSearchActions, microresults, surfaceStyling.supportingTextColor,
            providerCache, ::searchProviderProfiles, { searchField.text?.toString().orEmpty() },
            { if (isOpen) applyFilter(resetScroll = false) },
        ) { intent ->
            if (actionsEpoch == filterEpoch && isOpen && drawerGroups === groupsStore.state.value) {
                onSearchAction?.invoke(intent)
                if (closeOnLaunch()) close()
            }
        }
        searchActionsView.isVisible = searchActionsView.childCount > 0
        historyScroller.isVisible = isSearchOpen && query.isBlank()
        if (!isSearchOpen && query.isEmpty()) refreshPredictions(filtered) else updatePredictions(emptyList())
        val showPages = layoutMode == DrawerLayoutMode.PAGED && query.isEmpty() && !isSearchOpen
        if (layoutMode == DrawerLayoutMode.PAGED && !showPages && pager.isVisible && pendingPageViewport == null) {
            val position = pager.viewportAppPosition()
            pendingPageViewport = Viewport(pager.identityAt(position), position, 0)
        }
        pager.isVisible = showPages && !privacyRefreshPending
        list.isVisible = !showPages && !privacyRefreshPending
        gridScroller.isVisible = list.isVisible
        // ListAdapter may still be applying its diff when Enter is pressed.
        val unique = when {
            filtered.size + shortcuts.size != 1 -> null
            filtered.isNotEmpty() -> filtered[0]
            else -> shortcuts[0]
        }
        quickLaunchResult = if (query.isNotBlank() && searchActionsView.childCount == 0 && (!shortcutsEnabled || shortcutJob == null && snapshot != null)) {
            unique?.takeIf { it is DrawerEntry.App || it is DrawerEntry.Shortcut }
        } else null
        val displayedApps = if (isSearchOpen && oneRow && filtered.size > searchColumns && filtered.any { it is DrawerEntry.App }) {
            buildList<DrawerEntry> {
                var apps = 0
                for (entry in filtered) if (entry is DrawerEntry.App && apps < searchColumns) {
                    add(entry)
                    apps++
                }
                for (entry in filtered) if (entry is DrawerEntry.Folder) add(entry)
            }
        } else filtered
        val newDisplayedAppKeys = displayedApps.asSequence().mapNotNull { (it as? DrawerEntry.App)?.app?.key }.toSet()
        val heldApp = heldDrawerApp
        if (heldApp != null && heldApp !in newDisplayedAppKeys) {
            heldDrawerApp = null
            onItemDragCancelled?.invoke()
        }
        if (newDisplayedAppKeys != displayedAppKeys) drawerActionEpoch++
        displayedAppKeys = newDisplayedAppKeys
        val displayed = if (shortcuts.isNotEmpty() || unavailable || searchActionsView.childCount > 0) {
            buildList {
                addAll(displayedApps)
                addAll(shortcuts)
                if (unavailable) add(DrawerEntry.Status(context.getString(R.string.search_shortcuts_unavailable)))
                if (searchActionsView.childCount > 0) add(DrawerEntry.Actions)
            }
        } else displayedApps
        if (showPages) {
            // Preserve the browsing page across temporary search results.
            ++focusSubmission
            resetScrollOnCommit = false
            horizontalResetPending = false
            pendingHorizontalOffset = null
            refreshAnchor = null
            syncPagedEntries(filtered)
            if (privacyRefreshPending) {
                privacyRefreshPending = false
                pager.isVisible = true
                if (filtered.isNotEmpty()) {
                    pendingFocus?.let { if (!isInTouchMode) pager.restoreFocus(it) }
                    pendingFocus = null
                }
            }
        } else if (privacyRefreshPending || (search != null && (pendingFocus != null || (pendingViewport != null && filtered.isNotEmpty())))) {
            val submission = ++focusSubmission
            adapter.submitList(displayed) {
                if (privacyRefreshPending) {
                    privacyRefreshPending = false
                    list.isVisible = true
                    gridScroller.isVisible = true
                    syncFastScrollViewport()
                }
                resetScrollAfterFilter()
                restoreCommittedViewport()
                scheduleHorizontalReset()
                scheduleFolderRestore()
                if (pendingFocus != null) {
                    // A newer filter can supersede this commit before its holders are laid out.
                    list.doOnPreDraw {
                        if (focusSubmission == submission) restoreCommittedFocus(submission)
                    }
                }
            }
        } else {
            adapter.submitList(displayed, if (resetScrollOnCommit) commitScrollReset else null)
        }
        if (queryChanged) {
            adapter.currentList.forEachIndexed { index, entry ->
                if (entry is DrawerEntry.Shortcut) adapter.notifyItemChanged(index)
            }
        }
        updateWorkState()
        val closeClearsSearch = isWindowSearchOpen && query.isNotEmpty()
        clearSearchButton.isVisible = query.isNotEmpty() && !isWindowSearchOpen
        val closeLabel = context.getString(if (closeClearsSearch) R.string.drawer_clear_search else R.string.drawer_close)
        closeButton.contentDescription = closeLabel
        closeButton.tooltipText = closeLabel
        noResultsView.isVisible = query.isNotBlank() && filtered.isEmpty() && shortcuts.isEmpty() && !calculated
        val resultContainer = gridScroller.parent as View
        resultContainer.isVisible = !isWindowSearchOpen || query.isBlank() || filtered.isNotEmpty() ||
            shortcuts.isNotEmpty() || unavailable || searchActionsView.childCount > 0
        if (availableProfileSerials.isNotEmpty() && drawerGroups === groupsStore.state.value) folderDialog?.refresh()
        if (pendingFolderState != null) scheduleFolderRestore()
        syncFastScrollViewport()
        if (!showPages) scheduleHorizontalReset()
        if (hasFastScrollGutter != query.isEmpty()) requestLayout()
    }

    private fun refreshPredictions(entries: List<DrawerEntry>? = null) {
        if (!showFrequentApps || !isOpen || isSearchOpen || !searchField.text.isNullOrEmpty()) return
        val apps = (entries ?: projectEntries("")).mapNotNull { (it as? DrawerEntry.App)?.app }
        updatePredictions(frequentApps.frequentApps(apps.associateBy { it.key }, emptySet()))
    }

    private fun updatePredictions(apps: List<LauncherApp>, force: Boolean = false) {
        if (predictionApps == apps && !force) return
        val focusedKey = (0 until predictions.childCount).firstOrNull { predictions.getChildAt(it).hasFocus() }?.let { predictionApps.getOrNull(it)?.key }
        predictionApps = apps
        predictions.removeAllViews()
        predictions.weightSum = predictionColumns.toFloat()
        for (app in apps.take(predictionColumns)) {
            val tile = AppIconView(context)
            tile.useSurfaceLabel()
            tile.keepDefaultTileHeight()
            adapter.bindTile(tile, app)
            tile.setAppNameVisible(showAppNames)
            predictions.addView(tile, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        predictions.isVisible = apps.isNotEmpty()
        if (focusedKey != null) {
            val index = apps.take(predictionColumns).indexOfFirst { it.key == focusedKey }
            if (index >= 0) predictions.getChildAt(index).requestFocus() else searchField.requestFocus()
        }
    }

    private fun focusedIdentity(): DrawerIdentity? {
        if (!isOpen) return null
        if (pager.isVisible) return pager.focusedIdentity()
        val tile = list.focusedChild ?: return null
        return adapter.currentList.getOrNull(list.getChildAdapterPosition(tile))?.identity
    }

    internal fun focusedAppKey(): AppKey? = (focusedIdentity() as? DrawerIdentity.App)?.key

    internal fun saveResultViewport(state: Bundle) {
        if (!isOpen) return
        state.putString(SEARCH_PRESENTATION, if (isWindowSearchOpen) "window" else if (isSearchOpen) "immersive" else "drawer")
        state.putInt(SEARCH_HISTORY_TAB, historyTab)
        state.putString(SELECTED_TAB, selectedTabId)
        (focusedIdentity() as? DrawerIdentity.Folder)?.let { state.putString(FOCUSED_FOLDER, it.id) }
        (folderDialog?.saveState() ?: pendingFolderState)?.let { state.putBundle(FOLDER_STATE, it) }
        if (layoutMode == DrawerLayoutMode.PAGED) {
            val position = pager.viewportAppPosition()
            val viewport = pendingPageViewport ?: Viewport(pager.identityAt(position), position, 0)
            state.putBundle(PAGE_VIEWPORT, Bundle().apply { saveViewport(viewport) })
        }
        if (!pager.isVisible) {
            val offset = if (horizontalResetPending) pendingHorizontalOffset else if (gridScroller.isShown) gridScroller.scrollX else null
            offset?.let { state.putInt(SCROLL_HORIZONTAL, it) }
        }
        if (pager.isVisible || resetScrollOnCommit) return
        val viewport = currentListViewport() ?: return
        state.saveViewport(viewport)
    }

    private fun currentListViewport(): Viewport? {
        val position = grid.findFirstVisibleItemPosition()
        val tile = grid.findViewByPosition(position)
        return if (tile != null) {
            val identity = adapter.currentList.getOrNull(list.getChildAdapterPosition(tile))?.identity
            Viewport(identity, position, grid.getDecoratedTop(tile) - list.paddingTop)
        } else {
            pendingViewport
        }
    }

    private fun Bundle.saveViewport(viewport: Viewport) {
        putInt(SCROLL_POSITION, viewport.position)
        putInt(SCROLL_OFFSET, viewport.offset)
        when (val identity = viewport.identity) {
            is DrawerIdentity.App -> {
                val key = identity.key
                putString(SCROLL_PACKAGE, key.packageName)
                putString(SCROLL_CLASS, key.className)
                putLong(SCROLL_USER, key.userSerial)
                putString(SCROLL_SHORTCUT, key.shortcutId)
            }
            is DrawerIdentity.Folder -> putString(SCROLL_FOLDER, identity.id)
            null -> Unit
        }
    }

    internal fun restoreResults(state: Bundle, focusedApp: AppKey?) {
        if (!isOpen) return
        historyTab = state.getInt(SEARCH_HISTORY_TAB, 0).coerceIn(0, historyTabs.lastIndex)
        historyTabs.forEachIndexed { index, tab -> tab.isSelected = index == historyTab }
        state.getString(SEARCH_PRESENTATION)?.let { presentation ->
            if (setSearchPresentation(presentation != "drawer", presentation == "window")) {
                syncMediaCard()
                applyFilter(resetScroll = false)
            }
        }
        state.getString(SELECTED_TAB)?.takeIf { tabBarPlacement != DrawerTabBarPlacement.NONE || it == DRAWER_APPS_TAB_ID || it == DRAWER_WORK_TAB_ID }?.let { tabId ->
            if (tabId == DRAWER_WORK_TAB_ID && !workAppsInOwnTab && tabBarPlacement != DrawerTabBarPlacement.NONE) {
                selectTab(DRAWER_APPS_TAB_ID)
            } else if (tabId == DRAWER_WORK_TAB_ID && workProfileUserSerial == null) {
                restoredTabId = tabId
            } else {
                selectTab(tabId)
            }
        }
        if (restoredTabId != null) refreshWorkLock()
        pendingFolderState = state.getBundle(FOLDER_STATE)
        if (!pager.isVisible) {
            horizontalResetPending = true
            pendingHorizontalOffset = if (state.containsKey(SCROLL_HORIZONTAL)) state.getInt(SCROLL_HORIZONTAL) else null
        }
        pendingPageViewport = if (layoutMode == DrawerLayoutMode.PAGED) {
            state.getBundle(PAGE_VIEWPORT)?.readViewport()
        } else null
        pendingViewport = state.readViewport()
        // The saved query arrives through the text watcher, but it isn't a user edit.
        if (pendingViewport != null) resetScrollOnCommit = false
        pendingFocus = focusedApp?.let { DrawerIdentity.App(it) } ?: state.getString(FOCUSED_FOLDER)?.let { DrawerIdentity.Folder(it) }
        if (isSearchOpen) refreshSearchHistory()
        if (appSearch == null) return
        if (pendingPageViewport != null && !pager.isVisible) syncPagedEntries(projectEntries(""))
        if (pendingViewport != null || pendingPageViewport != null || pendingFocus != null || pendingFolderState != null) applyFilter(resetScroll = false)
    }

    private fun Bundle.readViewport(): Viewport? {
        if (!containsKey(SCROLL_POSITION)) return null
        val folder = getString(SCROLL_FOLDER)
        val identity = if (folder != null) {
            DrawerIdentity.Folder(folder)
        } else {
            val pkg = getString(SCROLL_PACKAGE)
            val cls = getString(SCROLL_CLASS)
            if (pkg != null && cls != null) {
                DrawerIdentity.App(AppKey(pkg, cls, getLong(SCROLL_USER), getString(SCROLL_SHORTCUT)))
            } else null
        }
        return Viewport(identity, getInt(SCROLL_POSITION), getInt(SCROLL_OFFSET))
    }

    private fun syncPagedEntries(entries: List<DrawerEntry>) {
        pager.submitEntries(entries)
        if (entries.isEmpty()) return
        pendingPageViewport?.let { viewport ->
            val anchor = viewport.identity?.let(pager::positionOf) ?: RecyclerView.NO_POSITION
            pager.scrollToApp(if (anchor >= 0) anchor else viewport.position.coerceIn(entries.indices))
            pendingPageViewport = null
        }
        if (pager.isVisible) {
            pendingFocus?.let { if (!isInTouchMode) pager.restoreFocus(it) }
            pendingFocus = null
        }
    }

    private fun restoreCommittedViewport() {
        val viewport = pendingViewport ?: return
        val apps = adapter.currentList
        if (apps.isEmpty()) return
        pendingViewport = null
        val anchor = viewport.identity?.let { identity -> apps.indexOfFirst { it.identity == identity } } ?: RecyclerView.NO_POSITION
        // An uninstalled or no-longer-matching app leaves the nearest saved position.
        val position = if (anchor >= 0) anchor else viewport.position.coerceAtMost(apps.lastIndex)
        refreshAnchor = apps[position].identity
        grid.scrollToPositionWithOffset(position, viewport.offset)
    }

    private fun restoreCommittedFocus(submission: Int) {
        val identity = pendingFocus ?: return
        if (adapter.currentList.isEmpty()) return
        val position = adapter.currentList.indexOfFirst { it.identity == identity }
        val tile = list.findViewHolderForAdapterPosition(position)?.itemView
        if (position < 0 || tile != null || isInTouchMode) {
            pendingFocus = null
            tile?.requestFocus()
            return
        }
        // The previous viewport may no longer contain the result after a reflow.
        list.scrollToPosition(position)
        list.doOnPreDraw {
            if (focusSubmission == submission && pendingFocus == identity) {
                pendingFocus = null
                list.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }

    private fun resetScrollAfterFilter() {
        if (!resetScrollOnCommit) return
        resetScrollOnCommit = false
        refreshAnchor = null
        list.scrollToPosition(0)
        // The grid can change width after the adapter commits.
        horizontalResetPending = true
        scheduleHorizontalReset()
        syncFastScroller()
    }

    private fun scheduleHorizontalReset() {
        if (!horizontalResetPending || horizontalResetScheduled) return
        horizontalResetScheduled = true
        gridScroller.doOnPreDraw {
            horizontalResetScheduled = false
            if (!horizontalResetPending || !isOpen || !gridScroller.isShown || !list.isShown || pager.isVisible ||
                eligibleProfileSerials.isEmpty() || privacyRefreshPending || resetScrollOnCommit ||
                drawerGroups !== groupsStore.state.value || adapter.currentList.isEmpty()) return@doOnPreDraw
            val x = pendingHorizontalOffset ?: if (gridScroller.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                (list.width + gridScroller.paddingLeft + gridScroller.paddingRight - gridScroller.width).coerceAtLeast(0)
            } else 0
            horizontalResetPending = false
            pendingHorizontalOffset = null
            horizontalViewportInitialized = true
            gridScroller.scrollTo(x, 0)
            if (pendingFolderState != null) {
                scheduleFolderRestore()
                list.invalidate()
            }
        }
    }

    private fun keepVisibleRowAfterRefresh() {
        if (!isOpen || pager.isVisible || resetScrollOnCommit || !list.canScrollVertically(-1)) {
            refreshAnchor = null
            return
        }
        val top = list.paddingTop
        val bottom = list.height - list.paddingBottom
        // The diff has updated adapter positions, but the attached children still
        // describe the viewport the user is looking at, even if they scrolled
        // while the diff was running. Prefer the previous anchor only if it is
        // still on the first visible row; a refresh can move it sideways.
        val apps = adapter.currentList
        var anchorPosition = RecyclerView.NO_POSITION
        var anchorTop = 0
        for (i in 0 until grid.childCount) {
            val tile = grid.getChildAt(i) ?: continue
            val tileTop = grid.getDecoratedTop(tile)
            if (grid.getDecoratedBottom(tile) <= top || tileTop >= bottom) continue
            if (anchorPosition != RecyclerView.NO_POSITION && tileTop != anchorTop) break
            val position = list.getChildAdapterPosition(tile)
            if (position == RecyclerView.NO_POSITION) continue
            if (anchorPosition == RecyclerView.NO_POSITION) {
                anchorPosition = position
                anchorTop = tileTop
            }
            if (apps.getOrNull(position)?.identity == refreshAnchor) {
                anchorPosition = position
                break
            }
        }
        refreshAnchor = apps.getOrNull(anchorPosition)?.identity
        if (anchorPosition != RecyclerView.NO_POSITION) {
            grid.scrollToPositionWithOffset(anchorPosition, anchorTop - top)
        }
    }

    private fun syncFastScroller() {
        if (!pager.isVisible && !resetScrollOnCommit && searchField.text.isNullOrEmpty()) {
            fastScroller.index(adapter.currentList)
        }
        syncFastScrollViewport()
    }

    private fun syncFastScrollViewport(scrolled: Boolean = false) {
        val browsing = fastScrollbar && !isSearchOpen && isOpen && !pager.isVisible && hasFastScrollGutter && fastScroller.hasSections &&
            !resetScrollOnCommit && searchField.text.isNullOrEmpty()
        val canScrollDown = browsing && list.canScrollVertically(1)
        val canScrollUp = browsing && list.canScrollVertically(-1)
        val available = (canScrollDown || canScrollUp) && list.height >= 2 * fastScroller.width
        if (isOpen && !available && fastScroller.hasFocus()) searchField.requestFocus()
        fastScroller.syncViewport(available, if (available) grid.findFirstVisibleItemPosition() else 0, !canScrollDown, scrolled)
        list.isVerticalScrollBarEnabled = !fastScroller.isVisible
    }

    private fun ownLauncherFor(eligible: Set<Long>): LauncherApp? = try {
        val serial = context.getSystemService(UserManager::class.java)
            .getSerialNumberForUser(Process.myUserHandle())
        if (serial !in eligible) null else {
            val component = ComponentName(context, HomeActivity::class.java)
            val info = context.packageManager.getActivityInfo(component, 0)
            if (!info.enabled || !info.applicationInfo.enabled) null else LauncherApp(
                AppKey(component.packageName, component.className, serial),
                info.loadLabel(context.packageManager).toString(),
                info.loadIcon(context.packageManager),
                isSavedActivity = true,
            )
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    internal fun invalidateShortcutSearch() {
        filterEpoch++
        providerCache.invalidate()
        searchActionsView.removeAllViews()
        searchActionsView.isVisible = false
        shortcutEpoch++
        shortcutSource.invalidate()
        shortcutJob?.cancel()
        shortcutJob = null
        shortcutIcons.values.forEach { it.cancel() }
        shortcutIcons.clear()
        shortcutIconDensity = 0
        shortcutSnapshot = null
        shortcutEligible = emptySet()
        quickLaunchResult = null
        enterTarget = null
        if (adapter.maskShortcutRows(list) && isOpen) searchField.requestFocus()
    }

    private fun shortcutSnapshotValid(snapshot: ShortcutSearchSnapshot): Boolean {
        val monitor = VesnaApplication.graph(context).packageChangeMonitor
        return snapshot === shortcutSnapshot && hasWindowFocus() && searchPreferences.shortcutsEnabled &&
            shortcutEligible == eligibleProfileSerials &&
            shortcutPackageRevision == monitor.revision.value &&
            shortcutRevision == monitor.shortcutRevision.value &&
            (shortcutSource.isCurrent(snapshot) || (snapshot.hostAccess == ShortcutHostAccess.UNAVAILABLE && snapshot.entries.isEmpty()))
    }

    private fun ensureShortcutSnapshot() {
        if (!isOpen || !hasWindowFocus() || searchField.text.isNullOrBlank() || !searchPreferences.shortcutsEnabled) return
        val existing = shortcutSnapshot
        if (existing != null) {
            if (shortcutSnapshotValid(existing)) return
            invalidateShortcutSearch()
        }
        if (shortcutJob != null) return
        val scope = drawerScope ?: return
        val eligible = eligibleProfileSerials
        if (eligible.isEmpty()) return
        val monitor = VesnaApplication.graph(context).packageChangeMonitor
        val packageRevision = monitor.revision.value
        val revision = monitor.shortcutRevision.value
        val ticket = ++shortcutEpoch
        shortcutJob = scope.launch {
            try {
                val snapshot = shortcutSource.load(eligible)
                if (ticket != shortcutEpoch || !isOpen || !hasWindowFocus() || !searchPreferences.shortcutsEnabled ||
                    eligible != eligibleProfileSerials || packageRevision != monitor.revision.value ||
                    revision != monitor.shortcutRevision.value || (!shortcutSource.isCurrent(snapshot) && !(snapshot.hostAccess == ShortcutHostAccess.UNAVAILABLE && snapshot.entries.isEmpty()))
                ) return@launch
                shortcutEligible = eligible
                shortcutPackageRevision = packageRevision
                shortcutRevision = revision
                shortcutSnapshot = snapshot
                shortcutJob = null
                applyFilter(resetScroll = false)
            } finally {
                if (ticket == shortcutEpoch) shortcutJob = null
            }
        }
    }

    private fun searchProviderProfiles(): Set<Long> {
        if (!hasWindowFocus() || !externalSearchActions || selectedTabId == DRAWER_WORK_TAB_ID) return emptySet()
        val eligible = visibleProfileSerials()
        if (selectedTabId == DRAWER_APPS_TAB_ID) return eligible
        val serial = ownLauncher?.key?.userSerial ?: return emptySet()
        return if (drawerGroups.tabApps(selectedTabId, discoveredGroups).any { it.userSerial == serial }) eligible
        else emptySet()
    }

    private fun shortcutInScope(
        entry: ShortcutSearchEntry,
        eligible: Set<Long> = visibleProfileSerials(),
        groupKeys: Collection<AppKey>? = null,
    ): Boolean {
        if (entry.userSerial !in eligible) return false
        return when (selectedTabId) {
            DRAWER_APPS_TAB_ID -> true
            DRAWER_WORK_TAB_ID -> entry.userSerial == workProfileUserSerial
            else -> {
                val pkg = when (entry) {
                    is ShortcutSearchEntry.AndroidShortcut -> entry.key.packageName
                    is ShortcutSearchEntry.LocalSettings -> entry.packageName
                }
                (groupKeys ?: drawerGroups.tabApps(selectedTabId, discoveredGroups))
                    .any { it.userSerial == entry.userSerial && it.packageName == pkg }
            }
        }
    }

    private fun shortcutStillCurrent(row: DrawerEntry.Shortcut): Boolean {
        val snapshot = shortcutSnapshot ?: return false
        val query = searchField.text?.toString().orEmpty()
        return drawerGroups === groupsStore.state.value && isOpen && row.query == query && row.scope == selectedTabId &&
            row.search == isSearchOpen && row.window == isWindowSearchOpen &&
            row.generation == snapshot.generation && shortcutSnapshotValid(snapshot) &&
            shortcutInScope(row.entry) && snapshot.filter(query).any { it === row.entry }
    }

    private fun loadShortcutIcon(row: DrawerEntry.Shortcut, image: ImageView): Job? {
        val scope = drawerScope ?: return null
        val density = resources.displayMetrics.densityDpi
        if (density != shortcutIconDensity) {
            shortcutIcons.values.forEach { it.cancel() }
            shortcutIcons.clear()
            shortcutIconDensity = density
        }
        val icon = shortcutIcons.getOrPut(row.entry) {
            scope.async { shortcutSource.icon(row.entry, density) }
        }
        return scope.launch {
            val drawable = icon.await()
            if (image.tag === row && shortcutStillCurrent(row)) {
                image.setImageDrawable(drawable?.constantState?.newDrawable(resources)?.mutate() ?: drawable)
            }
        }
    }

    private fun launchShortcut(row: DrawerEntry.Shortcut) {
        if (!shortcutStillCurrent(row) || !shortcutSource.launch(row.entry)) {
            invalidateShortcutSearch()
            applyFilter(resetScroll = false)
            return
        }
        (row.entry as? ShortcutSearchEntry.AndroidShortcut)?.let { shortcutHistory.recordSuccessfulLaunch(it.key) }
        folderDialog?.dismiss()
        if (closeOnLaunch()) close() else hideKeyboard()
    }

    private fun launchSearchResult(entry: DrawerEntry) {
        when (entry) {
            is DrawerEntry.App -> launchDisplayedApp(entry.app)
            is DrawerEntry.Shortcut -> launchShortcut(entry)
            else -> Unit
        }
    }

    private fun launchDisplayedApp(app: LauncherApp) {
        if (!isOpen) return
        if (drawerGroups !== groupsStore.state.value) return
        if (app.key !in displayedAppKeys) return
        launchApp(app)
    }

    private fun canUseApp(app: LauncherApp): Boolean {
        if (app.key.userSerial !in visibleProfileSerials()) return false
        if (!isProfileCurrent(app.key.userSerial)) {
            refreshWorkLock()
            return false
        }
        return catalogue.any { it.key == app.key } ||
            (isOpen && selectedTabId == DRAWER_APPS_TAB_ID && !searchField.text.isNullOrBlank() &&
                ownLauncher?.key == app.key && projectEntries(searchField.text.toString())
                    .any { it is DrawerEntry.App && it.app.key == app.key })
    }

    private fun launchApp(app: LauncherApp) {
        if (!canUseApp(app)) return
        if (isSearchOpen && searchField.text.isNullOrBlank() && app.key in searchHiddenApps) return
        if (onAppClick?.invoke(app) != true) return
        folderDialog?.dismiss()
        if (closeOnLaunch()) {
            val viewport = rememberableListViewport()
            close()
            autoCloseViewport = viewport
        } else {
            hideKeyboard()
        }
    }

    private fun resolveFolder(path: List<String>, anchorId: String): Pair<DrawerEntry.Folder, List<DrawerEntry>>? {
        val eligible = visibleProfileSerials()
        if (!isOpen || drawerGroups !== groupsStore.state.value || eligible.isEmpty() || path.isEmpty() || path.size != path.toSet().size) return null
        val query = searchField.text?.toString().orEmpty()
        if (isSearchOpen && query.isBlank()) return null
        val projected = projectEntries(query)
        if (projected.none { it is DrawerEntry.Folder && it.id == anchorId }) return null
        var folder = (if (query.isBlank()) projected else projectEntries("")).filterIsInstance<DrawerEntry.Folder>().firstOrNull { it.id == path.first() } ?: return null
        val browsing = appSearch?.filter(null) ?: return null
        fun contents(id: String) = drawerFolderContents(drawerGroups, id, browsing, discoveredGroups, eligible, ::folderTitle)
        if (path.size > 1) {
            val enabledById = drawerGroups.enabledFolders().associateBy { it.id }
            for (index in 1 until path.size) {
                val previous = enabledById[path[index - 1]] ?: return null
                if (path[index] !in previous.folderIds || path[index] !in enabledById) return null
            }
            folder = contents(path[path.lastIndex - 1]).firstOrNull { it is DrawerEntry.Folder && it.id == path.last() } as? DrawerEntry.Folder ?: return null
        }
        return folder to contents(folder.id).filterNot { it is DrawerEntry.Folder && it.id in path }
    }

    private fun scheduleFolderRestore(scrollToFolder: Boolean = true) {
        if (pendingFolderState == null || folderDialog != null || !isOpen || appSearch == null ||
            eligibleProfileSerials.isEmpty() || privacyRefreshPending || drawerGroups !== groupsStore.state.value || folderRestoreScheduled) return
        val surface = if (pager.isVisible) pager else if (list.isVisible) list else return
        if (surface === list && horizontalResetPending) {
            scheduleHorizontalReset()
            return
        }
        folderRestoreScheduled = true
        surface.doOnPreDraw {
            folderRestoreScheduled = false
            val state = pendingFolderState ?: return@doOnPreDraw
            if (!isOpen || appSearch == null || eligibleProfileSerials.isEmpty() || privacyRefreshPending ||
                drawerGroups !== groupsStore.state.value || folderDialog != null) return@doOnPreDraw
            if (!surface.isVisible) {
                scheduleFolderRestore(scrollToFolder)
                return@doOnPreDraw
            }
            if (surface === list && horizontalResetPending) {
                scheduleHorizontalReset()
                return@doOnPreDraw
            }
            val id = state.getString(DrawerFolderDialog.FOLDER_ID)
            val folder = projectEntries(searchField.text?.toString().orEmpty())
                .filterIsInstance<DrawerEntry.Folder>().firstOrNull { it.id == id }
            if (folder == null) {
                pendingFolderState = null
                return@doOnPreDraw
            }
            val identity = DrawerIdentity.Folder(folder.id)
            fun findTile(view: View): View? {
                if (!view.isVisible) return null
                if (view.getTag(R.id.drawer_folder_identity) == folder.id &&
                    view.getLocalVisibleRect(android.graphics.Rect()) &&
                    view.popupArtworkAnchor().getLocalVisibleRect(android.graphics.Rect())) return view
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) {
                        findTile(view.getChildAt(i))?.let { return it }
                    }
                }
                return null
            }
            val tile = findTile(surface)
            if (tile != null) {
                pendingFolderState = null
                openFolder(folder, tile)
                val dialog = folderDialog
                if (dialog != null) dialog.restoreState(state) else pendingFolderState = state
            } else {
                val position = if (surface === pager) pager.positionOf(identity)
                    else adapter.currentList.indexOfFirst { it.identity == identity }
                if (position >= 0) {
                    if (surface === pager) {
                        if (scrollToFolder) {
                            pager.scrollToApp(position)
                            scheduleFolderRestore(scrollToFolder = false)
                        }
                    } else {
                        val target = list.findViewHolderForAdapterPosition(position)?.itemView?.takeIf {
                            it.getTag(R.id.drawer_folder_identity) == folder.id && it.isAttachedToWindow && it.width > 0 && it.height > 0
                        }
                        val rect = target?.let { android.graphics.Rect(0, 0, it.width, it.height).also { rect -> list.offsetDescendantRectToMyCoords(it, rect) } }
                        if (target == null || rect == null || rect.bottom <= list.paddingTop || rect.top >= list.height - list.paddingBottom) {
                            if (scrollToFolder) {
                                list.scrollToPosition(position)
                                scheduleFolderRestore(scrollToFolder = false)
                            }
                        } else if (gridScroller.requestChildRectangleOnScreen(list, rect, true)) {
                            scheduleFolderRestore(scrollToFolder = false)
                        }
                    }
                }
            }
        }
    }

    private fun openFolder(folder: DrawerEntry.Folder, anchor: View) {
        if (!isOpen || drawerGroups !== groupsStore.state.value) return
        val current = projectEntries(searchField.text?.toString().orEmpty()).filterIsInstance<DrawerEntry.Folder>().firstOrNull { it.id == folder.id } ?: return
        val opening = resolveFolder(folder.path, current.id) ?: return
        lateinit var dialog: DrawerFolderDialog
        pendingFolderState = null
        fun page(): Pair<DrawerEntry.Folder, List<DrawerEntry>>? = if (folderDialog === dialog) resolveFolder(dialog.path.toList(), current.id) else null
        fun currentMember(app: LauncherApp): LauncherApp? = (page()?.second?.firstOrNull { it is DrawerEntry.App && it.app.key == app.key } as? DrawerEntry.App)?.app
        fun editableFolder() = if (isLayoutLocked()) null else page()
        hideKeyboard()
        folderDialog?.dismiss()
        dialog = DrawerFolderDialog(
            context = context,
            host = this,
            anchor = anchor,
            folder = opening.first.copy(path = folder.path),
            contents = opening.second,
            resolve = { path -> resolveFolder(path, current.id) },
            initialLabelStyle = labelStyle,
            scale = iconScale,
            onLaunch = { app -> currentMember(app)?.let { launchApp(it) } },
            onOptions = { app, anchor ->
                currentMember(app)?.let { member ->
                    if (canUseApp(member)) onItemOptions?.invoke(member, anchor)
                }
            },
            canEdit = { editableFolder() != null },
            onSelectApps = select@{
                val target = editableFolder()?.first ?: return@select
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer/groups"), context, SettingsActivity::class.java).putExtra(EXTRA_DRAWER_FOLDER_ID, target.id))
            },
            onSort = sort@{
                val displayed = editableFolder() ?: return@sort
                val snapshot = drawerGroups
                val saved = snapshot.folders.firstOrNull { it.id == displayed.first.id } ?: return@sort
                val labels = displayed.second.filterIsInstance<DrawerEntry.App>().associate { it.app.key to it.app.label }
                val folderLabels = displayed.second.filterIsInstance<DrawerEntry.Folder>().associate { it.id to it.label }
                val locale = resources.configuration.locales[0]
                folderSortJob?.cancel()
                folderSortJob = drawerScope?.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            groupsStore.update { latest ->
                                if (isActive && latest === snapshot && latest.folders.firstOrNull { it.id == saved.id } == saved) latest.sortingFolder(saved.id, labels, locale, folderLabels) else latest
                            }
                        }
                    } catch (_: IOException) {
                        Toast.makeText(context, R.string.drawer_groups_save_failed, Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { dismissed -> if (folderDialog === dismissed) folderDialog = null },
        )
        folderDialog = dialog
        if (!dialog.show() && folderDialog === dialog) folderDialog = null
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchField.windowToken, 0)
    }

    private fun raiseKeyboard() {
        // The drawer is still sliding in; wait for the field to own the window's focus.
        searchField.post {
            var owner: Context? = context
            if (owner !is Activity) {
                val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Context, Boolean>())
                while (owner is ContextWrapper && owner !is Activity && seen.add(owner)) {
                    owner = owner.baseContext
                }
            }
            val window = (owner as? Activity)?.window ?: return@post
            // The drawer may have closed, or the field lost focus, while this was queued.
            if (isOpen && !obscuredByFeed && folderDialog == null && searchField.hasFocus()) {
                WindowCompat.getInsetsController(window, searchField).show(WindowInsetsCompat.Type.ime())
            }
        }
    }

    internal fun submitApps(apps: List<LauncherApp>, hiddenApps: Set<AppKey> = emptySet()) {
        if (apps != catalogue || hiddenApps != searchHiddenApps) {
            drawerActionEpoch++
            invalidateShortcutSearch()
            folderDialog?.maskProfileContent()
        }
        catalogue = apps
        searchHiddenApps = hiddenApps.toSet()
        invalidateSearchHistory()
        val search = AppSearch(apps, hiddenApps)
        appSearch = search
        refreshDiscovery()
        if (layoutMode == DrawerLayoutMode.PAGED && !searchField.text.isNullOrEmpty()) {
            syncPagedEntries(projectEntries(""))
        }
        applyFilter(resetScroll = false)
        if (isOpen && isSearchOpen) refreshSearchHistory()
    }

    private fun refreshDiscovery() {
        discoveryJob?.cancel()
        val apps = catalogue
        val store = groupsStore
        val profileRevision = profileLifecycle.revision
        discoveryJob = drawerScope?.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    store.withDiscoveryLock {
                        val found = discoverDrawerGroups(
                            context.applicationContext, apps, store.state.value.requiredProfileSerials(),
                        )
                        if (!found.complete) {
                            false
                        } else {
                            val required = store.state.value.requiredProfileSerials() + found.profileSerials
                            val access = drawerProfileAccess(context.applicationContext, required)
                            synchronized(profileLifecycle) {
                                if (profileRevision == profileLifecycle.revision &&
                                    profileLifecycle.mask(access).complete && access.availableSerials == found.profileSerials
                                ) {
                                    store.recordAutoDiscovery(found)
                                    true
                                } else {
                                    false
                                }
                            }
                        }
                    }
                }
                if (saved) discoverySaveFailed = false
            } catch (_: IOException) {
                if (!discoverySaveFailed) {
                    discoverySaveFailed = true
                    Toast.makeText(context, R.string.drawer_groups_save_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** Keeps drawer controls and results within the visible area, including above the IME. */
    internal fun applyContentInsets(insets: Insets) {
        contentInsets = insets
        updateContentPadding()
        requestLayout()
    }

    private fun updateContentPadding() {
        val insets = if (isWindowSearchOpen) Insets.NONE else contentInsets
        getChildAt(0).setPadding(insets.left, insets.top, insets.right, insets.bottom)
    }

    private fun setSearchPresentation(search: Boolean, window: Boolean): Boolean {
        if (isSearchOpen == search && isWindowSearchOpen == window) return false
        isSearchOpen = search
        isWindowSearchOpen = window
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(if (search) R.string.drawer_search_hint else R.string.drawer_title))
        if (!search) {
            invalidateSearchHistory()
            invalidateShortcutSearch()
        }
        if (window) { animate().cancel(); translationY = 0f }
        adapter.singleColumn = layoutMode == DrawerLayoutMode.LIST && !search
        post { updateGridCellHeight() }
        header.removeView(closeButton)
        header.addView(closeButton, if (window) header.childCount else 0)
        searchField.setHint(if (compactHeader && !search) R.string.drawer_search_hint_compact else R.string.drawer_search_hint)
        updateContentPadding()
        surfaceStyling.refresh()
        styleTabs()
        requestLayout()
        onSearchPresentationChanged?.invoke(window)
        return true
    }

    fun openSearch() = openPresentation(search = true, window = searchPreferences.mode == LauncherSearchMode.WINDOW, showKeyboard = true)

    /** A restored drawer is already open, so only a user opening raises the keyboard. */
    fun open(showKeyboard: Boolean = keyboardOnOpen) = openPresentation(search = false, window = false, showKeyboard = showKeyboard)

    private fun openPresentation(search: Boolean, window: Boolean, showKeyboard: Boolean) {
        if (isOpen) {
            if (setSearchPresentation(search, window)) {
                syncMediaCard()
                applyFilter(resetScroll = false)
                if (search) refreshSearchHistory()
            }
            if (showKeyboard && searchField.requestFocus()) raiseKeyboard()
            return
        }
        discardUnconfirmedAutoCloseViewport()
        animate().cancel()
        isOpen = true
        setSearchPresentation(search, window)
        refreshSurfaceStyle()
        if (visibility != VISIBLE && !window) translationY = height.toFloat() else translationY = 0f
        visibility = VISIBLE
        syncMediaCard()
        applyFilter(resetScroll = false)
        if (search) refreshSearchHistory()
        updateDrawerFocusability()
        homeReturnViewport?.let { viewport ->
            homeReturnViewport = null
            pendingViewport = viewport
            resetScrollOnCommit = false
            applyFilter(resetScroll = false)
        }
        syncFastScrollViewport()
        if (height > 0 && !window) animate().translationY(0f).start()
        onOpenedChanged?.invoke(true)
        if (showKeyboard && searchField.requestFocus()) raiseKeyboard() else closeButton.requestFocus()
    }

    internal fun closeForHome() {
        if (!isOpen) {
            autoCloseViewport?.let { homeReturnViewport = it }
            discardUnconfirmedAutoCloseViewport()
            return
        }
        homeReturnViewport = rememberableListViewport()
        close()
    }

    internal fun discardUnconfirmedAutoCloseViewport() {
        autoCloseViewport = null
    }

    private fun rememberableListViewport(): Viewport? = if (
        isOpen && rememberPosition && layoutMode == DrawerLayoutMode.LIST &&
        searchField.text.isNullOrEmpty() && !resetScrollOnCommit
    ) currentListViewport() else null

    fun close() {
        discardUnconfirmedAutoCloseViewport()
        if (!isOpen) return
        if (heldDrawerApp != null) {
            heldDrawerApp = null
            onItemDragCancelled?.invoke()
        }
        drawerActionEpoch++
        folderDialog?.dismiss()
        animate().cancel()
        val wasWindow = isWindowSearchOpen
        isOpen = false
        setSearchPresentation(search = false, window = false)
        syncMediaCard()
        updatePredictions(emptyList())
        pendingFocus = null
        pendingFolderState = null
        folderRestoreScheduled = false
        pendingPageViewport = null
        if (layoutMode == DrawerLayoutMode.PAGED) {
            pager.stopScroll()
            pager.scrollToApp(0)
        }
        updateDrawerFocusability()
        syncFastScrollViewport()
        searchField.setText("")
        searchField.clearFocus()
        horizontalResetPending = !horizontalViewportInitialized
        pendingHorizontalOffset = null
        hideKeyboard()
        if (wasWindow || height == 0) {
            visibility = GONE
        } else {
            animate().translationY(height.toFloat())
                .withEndAction { if (!isOpen) visibility = GONE }
                .start()
        }
        onOpenedChanged?.invoke(false)
    }

    private fun updateDrawerFocusability() {
        val accessible = isOpen && !obscuredByFeed
        descendantFocusability = if (accessible) FOCUS_BEFORE_DESCENDANTS else FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility =
            if (accessible) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    internal fun restoreFocusAfterFeed(previous: View?) {
        if (!isOpen || obscuredByFeed) return
        if (previous?.isShown == true && previous.requestFocus()) return
        if (isSearchOpen && searchField.isShown) searchField.requestFocus() else closeButton.requestFocus()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        drawerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val profileFilter = drawerProfileIntentFilter().apply { addAction(Intent.ACTION_LOCALE_CHANGED) }
        ContextCompat.registerReceiver(context, profileReceiver, profileFilter, ContextCompat.RECEIVER_EXPORTED)
        profileReceiverRegistered = true
        refreshWorkLock()
        drawerScope?.launch {
            val monitor = VesnaApplication.graph(context).packageChangeMonitor
            var lastPackageRevision = monitor.revision.value
            combine(monitor.revision, monitor.shortcutRevision) { packageRevision, shortcutRevision -> packageRevision to shortcutRevision }.collect { (packageRevision, _) ->
                if (packageRevision != lastPackageRevision && Build.VERSION.SDK_INT < 31 && legacyOtherSerials.isNotEmpty()) {
                    refreshWorkLock()
                }
                lastPackageRevision = packageRevision
                invalidateShortcutSearch()
                if (isOpen) {
                    applyFilter(resetScroll = false)
                    if (isSearchOpen) refreshSearchHistory()
                }
            }
        }
        drawerScope?.launch {
            groupsStore.state.collect { groups ->
                if (groups !== drawerGroups) drawerActionEpoch++
                val previousRequired = drawerGroups.requiredProfileSerials()
                drawerGroups = groups
                discoveredGroups = groups.cachedAutoMembers()
                if (previousRequired != groups.requiredProfileSerials()) refreshWorkLock()
                if (selectedTabId != DRAWER_APPS_TAB_ID && selectedTabId != DRAWER_WORK_TAB_ID &&
                    groups.tabs.none { it.id == selectedTabId }
                ) {
                    selectTab(DRAWER_APPS_TAB_ID)
                }
                rebuildTabs()
                applyFilter(resetScroll = false)
            }
        }
        refreshDiscovery()
        findViewTreeLifecycleOwner()?.lifecycle?.addObserver(mediaLifecycleObserver)
        syncMediaCard()
    }

    override fun onDetachedFromWindow() {
        profileAccessEpoch++
        profileAccessPending = true
        if (heldDrawerApp != null) {
            heldDrawerApp = null
            onItemDragCancelled?.invoke()
        }
        horizontalResetScheduled = false
        folderRestoreScheduled = false
        pendingFolderState = null
        pendingHorizontalOffset = null
        horizontalResetPending = !horizontalViewportInitialized
        invalidateShortcutSearch()
        ownLauncher = null
        displayedAppKeys = emptySet()
        availableProfileSerials = emptySet()
        legacyOtherSerials = emptySet()
        invalidateSearchHistory()
        onProfileAccessChanged?.invoke(emptySet())
        folderDialog?.dismiss()
        if (profileReceiverRegistered) {
            context.unregisterReceiver(profileReceiver)
            profileReceiverRegistered = false
        }
        profileLifecycle.clear()
        folderSortJob?.cancel()
        folderSortJob = null
        drawerScope?.cancel()
        drawerScope = null
        profileRefreshJob = null
        availableProfileSerials = emptySet()
        discoveryJob = null
        findViewTreeLifecycleOwner()?.lifecycle?.removeObserver(mediaLifecycleObserver)
        mediaCard?.let { mediaHost.removeView(it) }
        mediaCard = null
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncMediaCard()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncMediaCard()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            if (!focusLostToHomeOwnedWindow) refreshWorkLock()
            focusLostToHomeOwnedWindow = false
            mediaCard?.refresh()
            refreshPredictions()
        } else {
            focusLostToHomeOwnedWindow = isHomeOwnedWindow?.invoke() == true
            invalidateShortcutSearch()
        }
    }

    private fun syncMediaCard() {
        if (!::mediaHost.isInitialized) return
        if (!isSearchOpen && isOpen && isAttachedToWindow && isShown && windowVisibility == VISIBLE) {
            if (mediaCard == null) {
                val card = FeedMediaCard(context, inDrawer = true)
                mediaHost.addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    val margin = (16 * density + 0.5f).toInt()
                    marginStart = margin
                    marginEnd = margin
                    bottomMargin = (8 * density + 0.5f).toInt()
                })
                mediaCard = card
            }
        } else {
            mediaCard?.let { mediaHost.removeView(it) }
            mediaCard = null
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (isOpen && oldh == 0 && !isWindowSearchOpen) {
            translationY = h.toFloat()
            animate().translationY(0f).start()
        }
    }

    private fun cancelPendingRestoreOnInput() {
        val restoring = pendingFolderState != null || pendingHorizontalOffset != null
        pendingFolderState = null
        if (restoring) {
            pendingHorizontalOffset = null
            horizontalResetPending = false
            horizontalViewportInitialized = true
        }
    }

    /**
     * Closes the drawer on a fast downward drag from the top of the list. Uses wall
     * time and raw distance instead of VelocityTracker: injected events (and some
     * RV-dispatched streams) carry identical event times, which makes tracker-based
     * velocities collapse to zero.
     */
    private fun installDrawerFlingToClose(results: RecyclerView) {
        results.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            private var startedAtTop = false
            private var downX = 0f
            private var downY = 0f
            private var downElapsedMs = 0L

            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        cancelPendingRestoreOnInput()
                        startedAtTop = !rv.canScrollVertically(-1)
                        downX = e.x
                        downY = e.y
                        downElapsedMs = SystemClock.uptimeMillis()
                    }
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> startedAtTop = false
                    MotionEvent.ACTION_UP -> {
                        // A swipe that scrolls back to the top is still a scroll.
                        val dismiss = startedAtTop &&
                            SystemClock.uptimeMillis() - downElapsedMs in 1..MAX_FLING_DURATION_MS &&
                            e.y - downY > minFlingDistancePx &&
                            (rv != pager || e.y - downY > abs(e.x - downX)) &&
                            !rv.canScrollVertically(-1)
                        startedAtTop = false
                        if (dismiss) close()
                    }
                }
                // Observe without taking the scroll away from RecyclerView.
                return false
            }
        })
    }

    private fun updateGridCellHeight() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val rows = gridConfiguration?.rows(landscape)
        adapter.gridCellHeight = if (rows == null || adapter.singleColumn || list.height == 0) 0 else maxOf(
            drawerGridAccessibleRowHeight(context, labelStyle, iconScale),
            (list.height - list.paddingTop - list.paddingBottom).coerceAtLeast(1) / rows,
        )
    }

    // The drawer fills its parent; the inflated content uses the same bounds.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val height = getDefaultSize(suggestedMinimumHeight, heightMeasureSpec)
        setMeasuredDimension(width, height)
        val content = getChildAt(0)
        val margin = (8 * density + 0.5f).toInt()
        val availableWidth = (width - contentInsets.left - contentInsets.right - 2 * margin).coerceAtLeast(0)
        val contentWidth = if (isWindowSearchOpen) minOf(availableWidth, (600 * density + 0.5f).toInt()) else width
        panelLeft = if (isWindowSearchOpen) (contentInsets.left + margin + (availableWidth - contentWidth) / 2).coerceAtMost(width) else 0
        panelTop = if (isWindowSearchOpen) (contentInsets.top + margin).coerceAtMost(height) else 0
        val availableHeight = if (isWindowSearchOpen) (height - panelTop - contentInsets.bottom - margin).coerceAtLeast(0) else height
        var contentHeight = if (isWindowSearchOpen) minOf((280 * density + 0.5f).toInt(), availableHeight) else height
        val resultsWidth = (contentWidth - content.paddingLeft - content.paddingRight - list.paddingLeft - list.paddingRight).coerceAtLeast(0)
        val automaticColumns = appGridColumnCount(resultsWidth, density)
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val columns = gridConfiguration?.columns(landscape) ?: drawerGridColumnCount(resultsWidth, context, labelStyle, iconScale)
        if (searchColumns != columns) {
            searchColumns = columns
            if (isOpen && isSearchOpen && searchPreferences.limitAppsToOneRow) {
                post { if (isOpen && isSearchOpen) applyFilter(resetScroll = false) }
            }
        }
        if (predictionColumns != automaticColumns) {
            predictionColumns = automaticColumns
            updatePredictions(predictionApps, force = true)
        }
        val gutter = fastScroller.layoutParams.width
        // Keep the same grid and search header when the rail appears or disappears.
        val gridColumns = if (adapter.singleColumn) 1 else columns
        val minimumGridWidth = if (adapter.singleColumn) 0 else gridColumns * drawerGridCellWidth(context, labelStyle, iconScale)
        val hadFastScrollGutter = hasFastScrollGutter
        hasFastScrollGutter = !isSearchOpen && layoutMode != DrawerLayoutMode.PAGED && searchField.text.isNullOrEmpty() &&
            resultsWidth - gutter >= (64 * density).toInt() &&
            (gridColumns == 1 || if (gridConfiguration == null) drawerGridColumnCount(resultsWidth - gutter, context, labelStyle, iconScale) == gridColumns else (resultsWidth - gutter >= minimumGridWidth || resultsWidth < minimumGridWidth))
        if (hadFastScrollGutter != hasFastScrollGutter) post { syncFastScrollViewport() }
        val endMargin = if (hasFastScrollGutter) gutter else 0
        if ((gridScroller.layoutParams as MarginLayoutParams).marginEnd != endMargin) {
            gridScroller.updateLayoutParams<MarginLayoutParams> { marginEnd = endMargin }
        }
        val viewportWidth = (resultsWidth - endMargin).coerceAtLeast(1) + list.paddingLeft + list.paddingRight
        val listWidth = if (adapter.singleColumn) viewportWidth else maxOf(viewportWidth, minimumGridWidth + list.paddingLeft + list.paddingRight)
        if (list.minimumWidth != listWidth) {
            list.minimumWidth = listWidth
        }
        if (list.layoutParams.width != listWidth) {
            list.layoutParams = list.layoutParams.apply { this.width = listWidth }
        }
        val compact = automaticColumns < MAX_APP_GRID_COLUMNS
        if (compact != compactHeader) {
            compactHeader = compact
            searchField.setHint(if (compact && !isSearchOpen) R.string.drawer_search_hint_compact else R.string.drawer_search_hint)
        }
        val preferredMargin = ((if (isWindowSearchOpen) 4 else if (compact) 8 else 16) * density + 0.5f).toInt()
        val sideMargin = if (isWindowSearchOpen) minOf(preferredMargin, ((contentWidth - (96 * density + 0.5f).toInt()) / 2).coerceAtLeast(0)) else preferredMargin
        val searchMargins = searchBar.layoutParams as MarginLayoutParams
        if (searchMargins.leftMargin != sideMargin || searchMargins.rightMargin != sideMargin) {
            searchBar.updateLayoutParams<MarginLayoutParams> { leftMargin = sideMargin; rightMargin = sideMargin }
        }
        grid.spanCount = gridColumns
        pager.setGrid(columns, gridConfiguration?.rows(landscape))
        updateHeader(contentHeight - content.paddingTop - content.paddingBottom, compact)
        if (isWindowSearchOpen && availableHeight > contentHeight) {
            contentHeight = maxOf(contentHeight, minimumSearchPanelHeight(content as LinearLayout, contentWidth, availableHeight))
        }
        fitPredictions(content, contentWidth, contentHeight)
        fitMediaCard(content, contentWidth, contentHeight)
        content.measure(
            MeasureSpec.makeMeasureSpec(contentWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(contentHeight, MeasureSpec.EXACTLY),
        )
    }

    private fun minimumSearchPanelHeight(content: LinearLayout, width: Int, available: Int): Int {
        val innerWidth = (width - content.paddingLeft - content.paddingRight).coerceAtLeast(0)
        val resultContainer = gridScroller.parent as View
        var required = content.paddingTop + content.paddingBottom
        for (index in 0 until content.childCount) {
            val child = content.getChildAt(index)
            if (child.visibility == GONE) continue
            val params = child.layoutParams as MarginLayoutParams
            val childHeight = if (child === resultContainer) {
                (48 * density + 0.5f).toInt()
            } else {
                child.measure(getChildMeasureSpec(MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.EXACTLY),
                    params.leftMargin + params.rightMargin, params.width), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                child.measuredHeight
            }
            required += childHeight + params.topMargin + params.bottomMargin
        }
        return required.coerceAtMost(available)
    }

    private fun fitPredictions(content: View, width: Int, height: Int) {
        if (predictionApps.isEmpty()) {
            predictions.isVisible = false
            return
        }
        val layout = content as LinearLayout
        val availableWidth = (width - content.paddingLeft - content.paddingRight).coerceAtLeast(0)
        var requiredHeight = content.paddingTop + content.paddingBottom + (48 * density + 0.5f).toInt()
        for (index in 0 until layout.childCount) {
            val child = layout.getChildAt(index)
            if (child === mediaHost || child === predictions || child === gridScroller.parent || child.visibility == GONE) continue
            val params = child.layoutParams as MarginLayoutParams
            val childWidthSpec = getChildMeasureSpec(
                MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.EXACTLY),
                params.leftMargin + params.rightMargin,
                params.width,
            )
            child.measure(childWidthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            requiredHeight += child.measuredHeight + params.topMargin + params.bottomMargin
        }
        predictions.measure(
            MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        predictions.isVisible = requiredHeight + predictions.measuredHeight <= height
    }

    private fun fitMediaCard(content: View, width: Int, height: Int) {
        val layout = content as LinearLayout
        val card = mediaCard
        if (card == null || card.visibility == GONE) {
            mediaHost.isVisible = true
            return
        }
        val availableWidth = width - content.paddingLeft - content.paddingRight
        var requiredHeight = content.paddingTop + content.paddingBottom + (48 * density + 0.5f).toInt()
        for (index in 0 until layout.childCount) {
            val child = layout.getChildAt(index)
            if (child === mediaHost || child === gridScroller.parent || child.visibility == GONE) continue
            val params = child.layoutParams as MarginLayoutParams
            val childWidthSpec = getChildMeasureSpec(
                MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.EXACTLY),
                params.leftMargin + params.rightMargin,
                params.width,
            )
            child.measure(childWidthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            requiredHeight += child.measuredHeight + params.topMargin + params.bottomMargin
        }
        val cardWidth = (availableWidth - (32 * density + 0.5f).toInt()).coerceAtLeast(0)
        card.measure(
            MeasureSpec.makeMeasureSpec(cardWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        requiredHeight += card.measuredHeight + (8 * density + 0.5f).toInt()
        mediaHost.isVisible = requiredHeight <= height
    }

    private fun updateHeader(availableHeight: Int, narrow: Boolean) {
        val searchHeight = maxOf(searchBar.minimumHeight, searchField.lineHeight + 2 * searchVerticalPadding)
        val minResultHeight = (48 * density + 0.5f).toInt()
        val tabsHeight = if (tabsScroller.isVisible) {
            val params = tabsScroller.layoutParams as MarginLayoutParams
            (48 * density + 0.5f).toInt() + params.topMargin + params.bottomMargin +
                if (tabsDivider.isVisible) (density + 0.5f).toInt() else 0
        } else 0
        val oneRow = isWindowSearchOpen || availableHeight < closeButton.layoutParams.height + searchHeight + headerGap + minResultHeight + tabsHeight
        val orientation = if (oneRow) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (header.orientation != orientation) {
            header.orientation = orientation
            closeButton.updateLayoutParams<LinearLayout.LayoutParams> {
                gravity = if (oneRow) Gravity.CENTER_VERTICAL else Gravity.END
            }
            searchBar.updateLayoutParams<LinearLayout.LayoutParams> {
                width = if (oneRow) 0 else LayoutParams.MATCH_PARENT
                weight = if (oneRow) 1f else 0f
            }
        }
        val gap = if (oneRow) (availableHeight - searchHeight).coerceIn(0, headerGap) else headerGap
        if ((header.layoutParams as MarginLayoutParams).bottomMargin != gap) {
            header.updateLayoutParams<MarginLayoutParams> { bottomMargin = gap }
        }
        // On the shortest IME viewport, cut padding before clipping the query.
        val padding = ((availableHeight - searchField.lineHeight) / 2).coerceIn(0, searchVerticalPadding)
        if (searchField.paddingTop != padding) {
            searchField.setPaddingRelative(searchField.paddingStart, padding, searchField.paddingEnd, padding)
        }
        val showIcon = !(oneRow && narrow)
        if (showIcon != showsSearchIcon) {
            showsSearchIcon = showIcon
            searchField.setCompoundDrawablesRelative(if (showIcon) searchIcon else null, null, null, null)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val content = getChildAt(0) ?: return
        content.layout(panelLeft, panelTop, panelLeft + content.measuredWidth, panelTop + content.measuredHeight)
    }

    override fun generateDefaultLayoutParams(): LayoutParams =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    private companion object {
        const val SEARCH_PRESENTATION = "drawer_search_presentation"
        const val SEARCH_HISTORY_TAB = "drawer_search_history_tab"
        const val SELECTED_TAB = "drawer_selected_tab"
        const val FOCUSED_FOLDER = "drawer_focused_folder"
        const val FOLDER_STATE = "drawer_open_folder_state"
        const val SCROLL_FOLDER = "drawer_scroll_folder"
        const val SCROLL_SHORTCUT = "drawer_scroll_shortcut"
        const val SCROLL_HORIZONTAL = "drawer_scroll_horizontal"
        const val SCROLL_POSITION = "drawer_scroll_position"
        const val SCROLL_OFFSET = "drawer_scroll_offset"
        const val SCROLL_PACKAGE = "drawer_scroll_package"
        const val SCROLL_CLASS = "drawer_scroll_class"
        const val SCROLL_USER = "drawer_scroll_user"
        const val PAGE_VIEWPORT = "drawer_page_viewport"
        const val ANIMATION_MS = 250L
        const val MAX_FLING_DURATION_MS = 400L
    }
}
