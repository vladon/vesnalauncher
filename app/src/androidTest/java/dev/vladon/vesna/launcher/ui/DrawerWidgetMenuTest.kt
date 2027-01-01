package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.PopupActionVisibility
import dev.vladon.vesna.launcher.settings.PopupMenuPreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.paletteColors
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerWidgetMenuTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val graph = VesnaApplication.graph(context)
    private val host = graph.widgetHostManager
    private val manager = AppWidgetManager.getInstance(context)
    private val user = Process.myUserHandle()
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
    private val key = AppKey(context.packageName, HomeActivity::class.java.name, serial)
    private val app = LauncherApp(key, context.getString(R.string.app_name))
    private val provider = ComponentName(context, WidgetFixtureProvider::class.java)
    private val keys = setOf(
        "workspace_layout_locked", "badge_popup_content", "gesture_hint_shown",
        "drawer_layout_mode", "drawer_tab_bar_placement", "drawer_remember_position",
        DrawerPreferences.HIDDEN_APPS, AppearancePreferences.THEME_MODE, AppearancePreferences.PALETTE,
        PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
        PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER,
    )
    private lateinit var saved: Map<String, *>
    private var previousTouchMode: Boolean? = null

    @Before fun setUp() {
        saved = preferences.all.filterKeys { it in keys }
        preferences.edit().putBoolean("workspace_layout_locked", false)
            .putBoolean("badge_popup_content", false).putBoolean("gesture_hint_shown", true)
            .remove(DrawerPreferences.HIDDEN_APPS).commit()
        DrawerPreferences(context).apply {
            layoutMode = DrawerLayoutMode.GRID
            tabBarPlacement = DrawerTabBarPlacement.NONE
            rememberPosition = false
        }
        PopupMenuPreferences(context).setActions(PopupActionVisibility(
            uninstallHome = false, uninstallDrawer = false, storeHome = false, storeDrawer = false, hideDrawer = false,
        ))
        AppearancePreferences(context).palette = LauncherPalette.VESNA
    }

    @After fun tearDown() {
        try {
            preferences.edit().apply {
                keys.forEach(::remove)
                saved.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is String -> putString(key, value)
                        is Int -> putInt(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
            }.commit()
        } finally {
            previousTouchMode?.let(instrumentation::setInTouchMode)
        }
    }

    @Test fun widgetMenuWithoutPinOrPublishedActionsCanBeCancelledInBothThemes() = runBlocking {
        val existingItems = graph.database.workspaceItemDao().getAll()
        assumeTrue("The launcher fixture must not already be pinned", existingItems.none {
            it.packageName == key.packageName && it.className == key.className && it.userSerial == serial &&
                it.shortcutId == null && it.legacyId == null
        })
        assertTrue("The fixture publishes no app actions", graph.controller.appActions(app).isEmpty())
        val content = requireNotNull(loadAppWidgetPicker(context, key))
        val entry = content.widgets.first { it.info.provider == provider }
        assertTrue(content.widgets.all { it.info.provider.packageName == key.packageName && it.info.profile == user })

        for ((theme, direction) in listOf(ThemeMode.LIGHT to View.LAYOUT_DIRECTION_LTR, ThemeMode.DARK to View.LAYOUT_DIRECTION_RTL)) {
            AppearancePreferences(context).themeMode = theme
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                home.onActivity { if (previousTouchMode == null) previousTouchMode = it.window.decorView.isInTouchMode }
                instrumentation.setInTouchMode(false)
                prepareSettledDrawer(home, app)
                val beforeIds = host.host().appWidgetIds.toSet()
                val beforeWidgets = graph.widgetDao.all()
                val beforeItems = graph.database.workspaceItemDao().getAll()
                openFixtureMenu(home, app, direction)
                assertTrue("The widget menu must own window focus", until {
                    var hasWindowFocus = true
                    home.onActivity { hasWindowFocus = it.findViewById<DrawerView>(R.id.drawer).hasWindowFocus() }
                    !hasWindowFocus && node(context.getString(R.string.home_edit_widgets)) != null
                })
                val widgetAction = requireNotNull(node(context.getString(R.string.home_edit_widgets)))
                val bounds = Rect().also(widgetAction::getBoundsInScreen)
                assertTrue(bounds.width() >= dp(48) && bounds.height() >= dp(48))
                if (!widgetAction.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    val refreshed = widgetAction.refresh()
                    val current = node(context.getString(R.string.home_edit_widgets))
                    throw AssertionError("Widgets accessibility click rejected for $theme, direction=$direction; " +
                        "originalNodeRefresh=$refreshed, originalWindow=${widgetAction.windowId}, " +
                        "currentWidgetVisible=${current != null}, currentWindow=${current?.windowId}")
                }
                val description = widgetDescription(home, entry)
                assertTrue(until { node(description) != null })
                assertEquals(beforeIds, host.host().appWidgetIds.toSet())
                assertEquals(beforeWidgets, graph.widgetDao.all())
                assertEquals(beforeItems, graph.database.workspaceItemDao().getAll())
                home.onActivity { activity ->
                    val dialog = picker(activity)
                    dialog.window!!.decorView.layoutDirection = direction
                    val target = requireNotNull(findView(dialog.window!!.decorView, description)) as ViewGroup
                    assertTrue(target.isFocusable && target.requestFocus())
                    assertTrue(target.width >= dp(48) && target.height >= dp(48))
                    val scroll = (target.parent as ViewGroup).parent as ScrollView
                    val homeRoot = activity.window.decorView
                    val safe = requireNotNull(ViewCompat.getRootWindowInsets(homeRoot))
                        .getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                    val (x, y) = IntArray(2).also(homeRoot::getLocationOnScreen)
                    val frame = Rect(x + safe.left, y + safe.top, x + homeRoot.width - safe.right, y + homeRoot.height - safe.bottom)
                    val (left, top) = IntArray(2).also(scroll::getLocationOnScreen)
                    val viewport = Rect(left, top, left + scroll.width, top + scroll.height)
                    assertTrue("$theme widget viewport $viewport outside $frame", frame.contains(viewport))
                    val sheet = scroll.parent as ViewGroup
                    val surface = requireNotNull((sheet.background as GradientDrawable).color).defaultColor
                    for (i in 1..2) {
                        val ink = (target.getChildAt(i) as TextView).currentTextColor
                        assertTrue(ColorUtils.calculateContrast(ink, surface) >= 4.5)
                    }
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { node(description) == null })
                assertTrue(until {
                    var focused = false
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        focused = drawer.isOpen && drawer.hasWindowFocus() && drawer.findFocus() != null
                    }
                    focused
                })
                assertEquals(beforeIds, host.host().appWidgetIds.toSet())
                assertEquals(beforeWidgets, graph.widgetDao.all())
                assertEquals(beforeItems, graph.database.workspaceItemDao().getAll())
            }
        }
    }

    @Test fun systemPaletteAppWidgetPickerFollowsLightAndDarkThemes() {
        val content = requireNotNull(loadAppWidgetPicker(context, key))
        val entry = content.widgets.first { it.info.provider == provider }.copy(description = null)
        val appearance = AppearancePreferences(context)
        appearance.palette = LauncherPalette.SYSTEM
        for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            appearance.themeMode = theme
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                home.onActivity { activity ->
                    val expected = activity.paletteColors(LauncherPalette.SYSTEM).scheme(theme == ThemeMode.DARK)
                    val dialog = AppWidgetPickerDialog(activity, app.label, content.copy(widgets = listOf(entry)), {}, {})
                    val target = requireNotNull(findView(dialog.window!!.decorView, "${entry.widgetLabel}, ${entry.spanText}")) as ViewGroup
                    val sheet = ((target.parent as ViewGroup).parent as ViewGroup).parent as ViewGroup
                    val surface = requireNotNull((sheet.background as GradientDrawable).color).defaultColor
                    val label = (target.getChildAt(1) as TextView).currentTextColor
                    val detail = (target.getChildAt(2) as TextView).currentTextColor
                    assertEquals("$theme sheet", expected.surfaceContainerHigh.toArgb(), surface)
                    assertEquals("$theme label", expected.onSurface.toArgb(), label)
                    assertEquals("$theme detail", expected.onSurfaceVariant.toArgb(), detail)
                    assertTrue("$theme label contrast", ColorUtils.calculateContrast(label, surface) >= 4.5)
                    assertTrue("$theme detail contrast", ColorUtils.calculateContrast(detail, surface) >= 4.5)
                }
            }
        }
    }

    @Test fun actualDrawerLongPressOffersWidgetsOnlyForAProvider() {
        preferences.edit().putBoolean(PopupMenuPreferences.HIDE_DRAWER, true).commit()
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            enterPopupTouchMode(home) { previousTouchMode = it }
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
            var apps = emptyList<LauncherApp>()
            assertTrue(until {
                home.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    apps = drawer.visibleApps.filter { it.key.userSerial == serial && it.key != key }
                }
                apps.isNotEmpty()
            })
            val widgetApp = apps.firstOrNull { candidate ->
                manager.getInstalledProvidersForPackage(candidate.key.packageName, user).orEmpty().isNotEmpty() &&
                    loadAppWidgetPicker(context, candidate.key)?.widgets?.isNotEmpty() == true
            }
            assumeTrue("A non-launcher app with widgets is required for the real long-press fixture", widgetApp != null)
            val beforeIds = host.host().appWidgetIds.toSet()
            val candidate = requireNotNull(widgetApp)
            var anchorY = 0
            openRealMenu(home, candidate.key, context.getString(R.string.home_edit_widgets)) { item ->
                val artwork = item.popupArtworkAnchor()
                anchorY = IntArray(2).also(artwork::getLocationOnScreen)[1] + artwork.height / 2
                val down = SystemClock.uptimeMillis()
                fun send(action: Int) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, item.width / 2f, item.height / 2f, 0)
                    try { item.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                send(MotionEvent.ACTION_DOWN)
                assertTrue(item.performLongClick())
                send(MotionEvent.ACTION_UP)
            }
            val rows = listOf(R.string.icon_swipe_edit, R.string.menu_hide_drawer, R.string.menu_app_info, R.string.home_edit_widgets)
            val centers = rows.map { id ->
                val row = requireNotNull(node(context.getString(id))) { "Missing ${context.getString(id)}" }
                Rect().also(row::getBoundsInScreen).centerY()
            }
            val fromAnchor = listOf(anchorY) + centers
            assertTrue("Rows must run from Edit to Widgets away from the icon: $fromAnchor",
                fromAnchor.zipWithNext().all { (a, b) -> a < b } || fromAnchor.zipWithNext().all { (a, b) -> a > b })
            assertNull(node(context.getString(R.string.menu_add_to_workspace)))
            assertNull(node(context.getString(R.string.menu_add_to_dock)))
            assertEquals(beforeIds, host.host().appWidgetIds.toSet())
        }
    }

    @Test fun shortcutOnlyDrawerAppOffersAnAccessiblePickerWithoutAllocatingWidgets() = runBlocking {
        val publisher = instrumentation.context.packageName
        val fixture = LauncherApp(AppKey(publisher, DrawerEditFixtureActivity::class.java.name, serial), "Shortcut publisher")
        val content = requireNotNull(loadAppWidgetPicker(context, fixture.key))
        assertTrue(content.widgets.isEmpty())
        val shortcut = content.shortcuts.single { it.componentName.className == ShortcutCatalogFixtureActivity::class.java.name }
        val description = "${shortcut.label}, ${context.getString(R.string.widget_picker_shortcut)}"
        val before = graph.database.workspaceItemDao().getAll()
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            val ids = host.host().appWidgetIds.toSet()
            prepareSettledDrawer(home, fixture)
            openFixtureMenu(home, fixture)
            assertTrue(requireNotNull(node(context.getString(R.string.home_edit_widgets))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Shortcut is visible", until { node(description) != null })
            val bounds = Rect().also(requireNotNull(node(description))::getBoundsInScreen)
            assertTrue(bounds.width() >= dp(48) && bounds.height() >= dp(48))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { node(description) == null })
            home.onActivity { assertTrue(it.findViewById<DrawerView>(R.id.drawer).isOpen) }
            assertEquals(ids, host.host().appWidgetIds.toSet())
            assertEquals(before, graph.database.workspaceItemDao().getAll())
        }
    }

    @Test fun realAppWithoutProvidersDoesNotOfferWidgets() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity {
                previousTouchMode = it.window.decorView.isInTouchMode
                it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false)
            }
            instrumentation.setInTouchMode(true)
            var apps = emptyList<LauncherApp>()
            assertTrue(until {
                home.onActivity { activity ->
                    apps = activity.findViewById<DrawerView>(R.id.drawer).visibleApps
                        .filter { it.key.userSerial == serial && it.key != key }
                }
                apps.isNotEmpty()
            })
            val ordinary = apps.firstOrNull { candidate ->
                manager.getInstalledProvidersForPackage(candidate.key.packageName, user).orEmpty().isEmpty() &&
                    loadAppWidgetPicker(context, candidate.key)?.isEmpty == true
            }
            assumeTrue("An installed launchable app without widgets is required", ordinary != null)
            openRealMenu(home, requireNotNull(ordinary).key, context.getString(R.string.menu_app_info)) { item ->
                assertTrue(item.isInTouchMode)
                assertTrue(item.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            }
            assertNotNull(node(context.getString(R.string.menu_add_to_workspace)))
            var dockVisible = false
            home.onActivity { dockVisible = it.findViewById<View>(R.id.dock).visibility == View.VISIBLE }
            if (dockVisible) assertNotNull(node(context.getString(R.string.menu_add_to_dock)))
            assertNull(node(context.getString(R.string.home_edit_widgets)))
        }
    }

    @Test fun unavailableProfileAndStaleEntriesCannotOpenOrPlaceWidgets() = runBlocking {
        val entry = requireNotNull(loadAppWidgetPicker(context, key)).widgets.first { it.info.provider == provider }
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            prepareDrawer(home, app)
            val beforeIds = host.host().appWidgetIds.toSet()
            val beforeWidgets = graph.widgetDao.all()
            val beforeItems = graph.database.workspaceItemDao().getAll()
            openFixtureMenu(home, app)
            val staleAction = requireNotNull(node(context.getString(R.string.home_edit_widgets)))
            home.onActivity { activity ->
                activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = {
                    DrawerProfileAccess(emptySet(), false, reportedSerials = setOf(serial), personalSerial = serial)
                }
            }
            assertTrue(until { node(context.getString(R.string.home_edit_widgets)) == null })
            staleAction.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                assertFalse(drawer.isProfileCurrent(serial))
                drawer.onItemOptions?.invoke(app, activity.findViewById(R.id.drawer_list))
            }
            assertNull(node(context.getString(R.string.home_edit_widgets)))
            home.onActivity { activity ->
                activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required ->
                    drawerProfileAccess(context, required)
                }
            }
            assertTrue(until { var available = false; home.onActivity { available = it.findViewById<DrawerView>(R.id.drawer).isProfileCurrent(serial) }; available })
            prepareDrawer(home, app)
            openFixtureMenu(home, app)
            assertTrue(requireNotNull(node(context.getString(R.string.home_edit_widgets))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val description = widgetDescription(home, entry)
            assertTrue(until { node(description) != null })
            val staleWidget = requireNotNull(node(description))
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                drawer.submitApps(drawer.visibleApps.filterNot { it.key == key })
            }
            assertTrue(until { node(description) == null })
            staleWidget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            instrumentation.waitForIdleSync()
            assertEquals(beforeIds, host.host().appWidgetIds.toSet())
            assertEquals(beforeWidgets, graph.widgetDao.all())
            assertEquals(beforeItems, graph.database.workspaceItemDao().getAll())

            val missing = app.copy(key = key.copy(className = "${context.packageName}.RemovedActivity"))
            prepareDrawer(home, missing)
            openFixtureMenu(home, missing, expectWidgets = false)
            assertNotNull(node(context.getString(R.string.menu_add_to_workspace)))
            assertNull(node(context.getString(R.string.home_edit_widgets)))
            assertNull(loadAppWidgetPicker(context, key.copy(userSerial = Long.MAX_VALUE)))
            assertEquals(beforeIds, host.host().appWidgetIds.toSet())
        }
    }

    @Test fun selectingFixtureWidgetReachesTheSystemBindOrPlacementFlow() = runBlocking {
        assumeTrue("Binding a fixture requires explicit user consent", InstrumentationRegistry.getArguments().getString("widgetFixtureBindingConsent") == "confirmed")
        val controller = graph.controller
        val initial = withTimeout(10_000) { controller.state.first { it.pageIds.isNotEmpty() } }
        val pages = graph.database.workspacePageDao()
        val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        var selectedId: Int? = null
        var beforeIds = emptySet<Int>()
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                controller.selectWorkspacePage(page)
                withTimeout(10_000) { controller.state.first { it.activePageId == page && !it.isDragPagePreview } }
                prepareDrawer(home, app)
                beforeIds = host.host().appWidgetIds.toSet()
                val beforeItems = graph.database.workspaceItemDao().getAll()
                val beforeWidgets = graph.widgetDao.all()
                val entry = requireNotNull(loadAppWidgetPicker(context, key)).widgets.first { it.info.provider == provider }
                openFixtureMenu(home, app)
                assertTrue(requireNotNull(node(context.getString(R.string.home_edit_widgets))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val description = widgetDescription(home, entry)
                assertTrue(until { node(description) != null })
                assertEquals(beforeIds, host.host().appWidgetIds.toSet())
                val staleWidget = requireNotNull(node(description))
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && !it.isDragPagePreview } }
                assertTrue(until { node(description) == null })
                staleWidget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                instrumentation.waitForIdleSync()
                assertEquals(beforeIds, host.host().appWidgetIds.toSet())
                assertEquals(beforeWidgets, graph.widgetDao.all())
                controller.selectWorkspacePage(page)
                withTimeout(10_000) { controller.state.first { it.activePageId == page && !it.isDragPagePreview } }
                prepareDrawer(home, app)
                openFixtureMenu(home, app)
                assertTrue(requireNotNull(node(context.getString(R.string.home_edit_widgets))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { node(description) != null })
                assertTrue(requireNotNull(node(description)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("A deliberate widget selection starts the existing binding flow", until {
                    val pending = host.pending()?.takeIf {
                        it.provider == provider && it.userSerial == serial && it.pageId == page
                    }?.appWidgetId
                    val committed = runBlocking {
                        graph.widgetDao.forPage(page).firstOrNull {
                            it.providerPackage == provider.packageName && it.providerClass == provider.className && it.userSerial == serial
                        }?.appWidgetId
                    }
                    val id = pending ?: committed
                    if (id != null && id !in beforeIds && id in host.host().appWidgetIds) selectedId = id
                    selectedId != null
                })
                val id = requireNotNull(selectedId)
                var bound = false
                assertTrue(until {
                    bound = manager.getAppWidgetInfo(id) != null
                    bound || home.state != Lifecycle.State.RESUMED
                })
                if (!bound) {
                    assertTrue("The system bind screen must be shown when permission is needed", until { home.state != Lifecycle.State.RESUMED })
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    assertTrue(until { id !in host.host().appWidgetIds.toSet() })
                    assertTrue(graph.widgetDao.forPage(page).isEmpty())
                } else {
                    val widget = withTimeout(10_000) {
                        graph.widgetDao.observeAll().first { rows -> rows.any { it.appWidgetId == id } }
                            .first { it.appWidgetId == id }
                    }
                    assertEquals(page, widget.pageId)
                    assertEquals(provider.packageName, widget.providerPackage)
                    assertEquals(provider.className, widget.providerClass)
                    assertEquals(serial, widget.userSerial)
                    assertEquals(provider, manager.getAppWidgetInfo(id).provider)
                }
                assertEquals("Selecting a widget must not pin the source app", beforeItems, graph.database.workspaceItemDao().getAll())
            }
        } finally {
            selectedId?.let { id ->
                host.pending()?.takeIf { it.appWidgetId == id }?.let { host.cancel(it.token) }
                graph.widgetDao.forPage(page).filter { it.appWidgetId == id }.forEach {
                    graph.widgetDao.deleteById(it.id)
                    host.release(it)
                }
            }
            controller.selectWorkspacePage(initial.activePageId)
            withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && !it.isDragPagePreview } }
            assertEquals(1, pages.deleteIfEmpty(page))
        }
    }

    private fun scrollMenuForward(appInfo: AccessibilityNodeInfo) {
        var ancestor = appInfo.parent
        while (ancestor != null && !ancestor.isScrollable) ancestor = ancestor.parent
        ancestor?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    }

    private fun openRealMenu(
        home: ActivityScenario<HomeActivity>, key: AppKey, required: String,
        open: (View) -> Unit,
    ) {
        var lastAttempt = -1500L
        assertTrue(until {
            if (node(required) != null) {
                true
            } else {
                val appInfo = node(context.getString(R.string.menu_app_info))
                if (appInfo != null) {
                    scrollMenuForward(appInfo)
                } else {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastAttempt >= 1500) {
                        lastAttempt = now
                        home.onActivity { activity ->
                            val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                            val adapter = list.adapter as? DrawerAppsAdapter ?: return@onActivity
                            val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App && it.app.key == key }
                            if (position < 0) return@onActivity
                            val item = list.findViewHolderForAdapterPosition(position)?.itemView
                            if (item == null || !item.isShown) list.scrollToPosition(position)
                            else if (activity.findViewById<DrawerView>(R.id.drawer).translationY == 0f) open(item)
                        }
                    }
                }
                false
            }
        })
    }

    private fun prepareSettledDrawer(home: ActivityScenario<HomeActivity>, fixture: LauncherApp) {
        val catalogue = DrawerView::class.java.getDeclaredField("catalogue").apply { isAccessible = true }
        val discovery = DrawerView::class.java.getDeclaredField("discoveryJob").apply { isAccessible = true }
        home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
        assertTrue("The fully decoded catalogue must reach the drawer before injecting the fixture", until {
            var ready = false
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val apps = graph.controller.drawerApps.value
                ready = drawer.isOpen && drawer.isProfileCurrent(serial) && apps.isNotEmpty() &&
                    apps.all { it.icon != null } && catalogue.get(drawer) === apps
            }
            ready
        })
        prepareDrawer(home, fixture)
        assertTrue("The fixture discovery and drawer projection must settle before opening its menu", until {
            var ready = false
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val job = discovery.get(drawer) as? Job
                ready = job != null && !job.isActive && drawer.isDrawerActionCurrent(fixture, drawer.drawerActionEpoch) &&
                    drawer.visibleApps.any { it.key == fixture.key }
            }
            ready
        })
    }

    private fun prepareDrawer(home: ActivityScenario<HomeActivity>, fixture: LauncherApp) {
        home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
        assertTrue(until {
            var available = false
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                available = drawer.isOpen && drawer.isProfileCurrent(serial)
            }
            available
        })
        home.onActivity { activity ->
            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
            drawer.submitApps(drawer.visibleApps.filterNot { it.key == fixture.key } + fixture)
        }
        assertTrue(until { var visible = false; home.onActivity { visible = it.findViewById<DrawerView>(R.id.drawer).visibleApps.any { app -> app.key == fixture.key } }; visible })
    }

    private fun openFixtureMenu(home: ActivityScenario<HomeActivity>, fixture: LauncherApp, direction: Int = View.LAYOUT_DIRECTION_LTR, expectWidgets: Boolean = true) {
        assertTrue(until {
            var ready = false
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                val adapter = list.adapter as? DrawerAppsAdapter ?: return@onActivity
                val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App && it.app.key == fixture.key }
                if (position < 0) return@onActivity
                val item = list.findViewHolderForAdapterPosition(position)?.itemView
                if (item == null) list.scrollToPosition(position)
                else ready = item.isShown && drawer.isDrawerActionCurrent(fixture, drawer.drawerActionEpoch)
            }
            ready
        })
        var lastAttempt = -1500L
        assertTrue(until {
            if (node(context.getString(R.string.menu_app_info)) != null) {
                true
            } else {
                val now = SystemClock.uptimeMillis()
                if (now - lastAttempt >= 1500) {
                    lastAttempt = now
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                        val adapter = list.adapter as? DrawerAppsAdapter ?: return@onActivity
                        val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App && it.app.key == fixture.key }
                        if (position < 0) return@onActivity
                        val item = list.findViewHolderForAdapterPosition(position)?.itemView ?: return@onActivity
                        if (item.isShown && drawer.isDrawerActionCurrent(fixture, drawer.drawerActionEpoch)) {
                            item.layoutDirection = direction
                            item.requestFocus()
                            // The launcher excludes its own icon from long-press; use its real provider through the drawer callback.
                            drawer.onItemOptions?.invoke(fixture, item)
                        }
                    }
                }
                false
            }
        })
        if (!expectWidgets) return
        assertNotNull(node(context.getString(R.string.menu_add_to_workspace)))
        var dockVisible = false
        home.onActivity { dockVisible = it.findViewById<View>(R.id.dock).visibility == View.VISIBLE }
        if (dockVisible) assertNotNull(node(context.getString(R.string.menu_add_to_dock)))

        // Accessibility menus put Widgets below App info. Check the pin rows before scrolling.
        val widgets = context.getString(R.string.home_edit_widgets)
        val appInfo = context.getString(R.string.menu_app_info)
        val bounds = Rect()
        assertTrue("Widgets must be reachable in the fixture menu", until {
            val row = node(widgets)
            if (row != null && bounds.also(row::getBoundsInScreen).height() >= dp(48)) return@until true
            node(appInfo)?.let(::scrollMenuForward)
            false
        })
    }

    private fun widgetDescription(home: ActivityScenario<HomeActivity>, entry: WidgetPickerEntry): String {
        var spans = 0 to 0
        home.onActivity { spans = it.findViewById<WorkspaceView>(R.id.workspace).defaultWidgetSpans(entry.info) }
        return "${entry.widgetLabel}, ${spans.first} × ${spans.second}"
    }

    private fun picker(activity: HomeActivity): AppWidgetPickerDialog =
        HomeActivity::class.java.getDeclaredField("appWidgetPicker").let {
            it.isAccessible = true
            requireNotNull(it.get(activity) as? AppWidgetPickerDialog)
        }

    private fun findView(view: View, description: String): View? {
        if (view.isClickable && view.contentDescription?.toString() == description) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            findView(view.getChildAt(index), description)?.let { return it }
        }
        return null
    }

    private fun node(label: String): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && node.isClickable &&
                (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it)?.let { found -> return found } }
            return null
        }
        return automation.rootInActiveWindow?.let(::visit)
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
