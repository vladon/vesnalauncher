package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeSearchIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val search = LauncherSearchPreferences(context)
    private lateinit var previous: Map<String, *>

    @Before
    fun setUp() {
        previous = raw.all.filterKeys { it in KEYS }
        raw.edit().remove("launcher_search_mode").putBoolean("gesture_hint_shown", true).commit()
        WorkspacePreferences(context).apply {
            searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
            drawerOpensBySwipe = true
            setGestureBinding(GestureId.SWIPE_DOWN, GestureAction.OPEN_SEARCH)
            homeButtonBinding = GestureAction.OPEN_SEARCH
            homeButtonMainPageOnly = false
        }
        DrawerPreferences(context).keyboardOnOpen = true
    }

    @After
    fun tearDown() {
        if (!::previous.isInitialized) return
        raw.edit().apply {
            KEYS.forEach { remove(it) }
            for ((key, value) in previous) when (value) {
                is String -> putString(key, value)
                is Boolean -> putBoolean(key, value)
            }
        }.commit()
    }

    @Test
    fun searchBarGestureAndHomeButtonUseSearchButDrawerEntriesDoNot() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            assertTrue(until {
                var laidOut = false
                scenario.onActivity { laidOut = it.findViewById<View>(R.id.workspace).height > 0 }
                laidOut
            })
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val bar = activity.findViewById<View>(R.id.home_search_action)
                val controls = activity.findViewById<View>(R.id.home_controls)

                assertTrue(bar.performClick())
                assertTrue(drawer.isSearchOpen)
                assertFalse("Immersive is the default", drawer.isWindowSearchOpen)
                assertEquals(View.INVISIBLE, controls.visibility)
                drawer.close()

                search.mode = LauncherSearchMode.WINDOW
                assertTrue(bar.performClick())
                assertTrue(drawer.isSearchOpen && drawer.isWindowSearchOpen)
                assertEquals(View.VISIBLE, controls.visibility)
                drawer.close()

                swipe(workspace, up = false)
                assertTrue(drawer.isSearchOpen && drawer.isWindowSearchOpen)
                drawer.close()

                swipe(workspace, up = true)
                assertTrue(drawer.isOpen)
                assertFalse("Keyboard-on-open does not make the drawer a global search", drawer.isSearchOpen)
                assertTrue(drawer.findViewById<EditText>(R.id.drawer_search).hasFocus())
                assertEquals(View.INVISIBLE, controls.visibility)
                drawer.close()

                assertTrue(workspace.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                assertTrue(drawer.isOpen)
                assertFalse(drawer.isSearchOpen)
                drawer.close()

                instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                assertTrue(drawer.isSearchOpen && drawer.isWindowSearchOpen)
            }
        }
    }

    @Test
    fun realHomeBarUsesItsOwnPersistedColorsAndStillOpensSearch() {
        val prefix = "style_home_search_"
        val saved = raw.all.filterKeys { it.startsWith(prefix) }
        val styles = SurfaceStylePreferences(context)
        try {
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, Color.BLACK)
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.TEXT, Color.BLACK)
            styles.setMinimumTextContrast(StyleSurface.HOME_SEARCH, 70)
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                assertTrue(until {
                    var ready = false
                    scenario.onActivity { activity ->
                        val action = activity.findViewById<View>(R.id.home_search_action)
                        ready = action.isShown && action.width > 0 && action.height > 0
                    }
                    ready
                })
                fun checkBar() {
                    scenario.onActivity { activity ->
                        val action = activity.findViewById<View>(R.id.home_search_action)
                        val bar = action.parent as View
                        assertEquals(Color.BLACK, bar.backgroundTintList!!.defaultColor)
                        assertEquals(context.getString(R.string.search_bar_hint), action.contentDescription.toString())
                        val icon = activity.findViewById<ImageView>(R.id.home_search_icon)
                        val bitmap = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
                        icon.draw(Canvas(bitmap))
                        assertTrue((0 until bitmap.width).any { x ->
                            (0 until bitmap.height).any { y -> bitmap.getPixel(x, y) == Color.WHITE }
                        })
                        assertTrue(action.performClick())
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        assertTrue(drawer.isSearchOpen)
                        drawer.close()
                    }
                }
                checkBar()
                scenario.recreate()
                assertTrue(until {
                    var ready = false
                    scenario.onActivity { activity ->
                        val action = activity.findViewById<View>(R.id.home_search_action)
                        ready = action.isShown && action.width > 0 && action.height > 0
                    }
                    ready
                })
                checkBar()
                styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, null)
                styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.TEXT, null)
                styles.resetMinimumTextContrast(StyleSurface.HOME_SEARCH)
                scenario.moveToState(Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                scenario.onActivity { activity ->
                    val expected = styles.get(StyleSurface.HOME).surface ?: activity.vesnaPaletteColor(R.attr.home_control_surface)
                    val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                    assertEquals(expected, bar.backgroundTintList!!.defaultColor)
                }
            }
        } finally {
            raw.edit().apply {
                raw.all.keys.filter { it.startsWith(prefix) }.forEach { remove(it) }
                saved.forEach { (key, value) -> putInt(key, value as Int) }
            }.commit()
        }
    }

    @Test
    fun windowKeepsLiveHomeModalAcrossSwitchesCloseAndRecreation() {
        search.mode = LauncherSearchMode.WINDOW
        var homeStatusLight = false
        var homeNavigationLight = false
        var wallpaperFlag = 0
        var clicks = 0
        lateinit var probe: View
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val home = activity.findViewById<FrameLayout>(R.id.home_content)
                probe = View(activity).apply {
                    isFocusableInTouchMode = true
                    setOnClickListener { clicks++ }
                }
                home.addView(probe, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                assertTrue(probe.requestFocus())
                val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                homeStatusLight = bars.isAppearanceLightStatusBars
                homeNavigationLight = bars.isAppearanceLightNavigationBars
                wallpaperFlag = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
            }
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val home = activity.findViewById<FrameLayout>(R.id.home_content)
                val controls = activity.findViewById<View>(R.id.home_controls)
                activity.findViewById<View>(R.id.home_search_action).performClick()
                assertTrue(home.isShown && controls.isShown)
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, home.importantForAccessibility)
                assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, home.descendantFocusability)
                assertFalse(probe.requestFocus())
                assertEquals(null, drawer.background)
                val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                assertEquals(homeStatusLight, bars.isAppearanceLightStatusBars)
                assertEquals(homeNavigationLight, bars.isAppearanceLightNavigationBars)
                assertEquals(wallpaperFlag, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)

                drawer.open(showKeyboard = false)
                assertFalse(drawer.isSearchOpen)
                assertEquals(View.INVISIBLE, controls.visibility)
                drawer.openSearch()
                assertTrue(drawer.isWindowSearchOpen)
                assertEquals(View.VISIBLE, controls.visibility)
            }
            assertTrue(until {
                var ready = false
                scenario.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val panel = drawer.findViewById<View>(R.id.drawer_content)
                    ready = panel.width > 0 && panel.left > 1 && panel.top > 1
                }
                ready
            })
            val frameDrawn = CountDownLatch(1)
            var screenX = 0f
            var screenY = 0f
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val panel = drawer.findViewById<View>(R.id.drawer_content)
                val panelBounds = Rect().apply {
                    panel.getDrawingRect(this)
                    root.offsetDescendantRectToMyCoords(panel, this)
                }
                val probeBounds = visibleProbeBounds(root, probe)
                val point = pointOutsidePanel(probeBounds, panelBounds)
                assertTrue(probeBounds.contains(point.x.toInt(), point.y.toInt()))
                assertFalse(panelBounds.contains(point.x.toInt(), point.y.toInt()))
                val location = IntArray(2)
                root.getLocationOnScreen(location)
                screenX = location[0] + point.x
                screenY = location[1] + point.y
                assertTrue("The outside gesture must be consumed", tap(root, point.x, point.y))
                assertEquals("The outside tap must not reach Home", 0, clicks)
                assertFalse(drawer.isOpen)
                val observer = root.viewTreeObserver
                observer.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                    private var posted = false
                    override fun onDraw() {
                        if (!posted && !drawer.isOpen) {
                            posted = true
                            root.post {
                                if (observer.isAlive) observer.removeOnDrawListener(this)
                                frameDrawn.countDown()
                            }
                        }
                    }
                })
                root.invalidate()
            }
            assertTrue("The closed drawer must be followed by a drawn frame", frameDrawn.await(5, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
            assertTrue("The same screen point must return to visible Home", until {
                var visible = false
                scenario.onActivity { activity ->
                    val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                    val location = IntArray(2)
                    root.getLocationOnScreen(location)
                    visible = visibleProbeBounds(root, probe).contains(
                        (screenX - location[0]).toInt(), (screenY - location[1]).toInt(),
                    )
                }
                visible
            })
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                assertEquals("The dismiss gesture must not post a Home click", 0, clicks)
                val home = activity.findViewById<FrameLayout>(R.id.home_content)
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, home.importantForAccessibility)
                assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, home.descendantFocusability)
                val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                assertEquals(homeStatusLight, bars.isAppearanceLightStatusBars)
                assertEquals(homeNavigationLight, bars.isAppearanceLightNavigationBars)
                assertTrue(probe.hasFocus())
                val location = IntArray(2)
                root.getLocationOnScreen(location)
                val x = screenX - location[0]
                val y = screenY - location[1]
                assertTrue("The same screen point must still be inside visible Home", visibleProbeBounds(root, probe).contains(x.toInt(), y.toInt()))
                assertTrue("The next gesture must reach Home", tap(root, x, y))
            }
            assertTrue("The Home click must be delivered", until {
                var count = 0
                scenario.onActivity { count = clicks }
                count > 0
            })
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertEquals("Only the second gesture may click Home", 1, clicks)
                activity.findViewById<View>(R.id.home_search_action).performClick()
                activity.findViewById<EditText>(R.id.drawer_search).setText("restore 314159")
            }
            search.mode = LauncherSearchMode.IMMERSIVE
            scenario.recreate()
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val home = activity.findViewById<FrameLayout>(R.id.home_content)
                assertTrue(drawer.isSearchOpen && drawer.isWindowSearchOpen)
                assertEquals("restore 314159", activity.findViewById<EditText>(R.id.drawer_search).text.toString())
                assertTrue(home.isShown && activity.findViewById<View>(R.id.home_controls).isShown)
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, home.importantForAccessibility)
                assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, home.descendantFocusability)
                val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                assertEquals(homeStatusLight, bars.isAppearanceLightStatusBars)
                assertEquals(homeNavigationLight, bars.isAppearanceLightNavigationBars)
                activity.onBackPressedDispatcher.onBackPressed()
                assertFalse(drawer.isOpen)
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, home.importantForAccessibility)
                assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, home.descendantFocusability)
                assertTrue(activity.findViewById<View>(R.id.home_controls).isShown)
            }
            scenario.recreate()
            scenario.onActivity { assertFalse(it.findViewById<DrawerView>(R.id.drawer).isOpen) }
        }
    }

    @Test
    fun ownLauncherSearchTileUsesTheRealHomeComponent() {
        search.mode = LauncherSearchMode.IMMERSIVE
        search.shortcutsEnabled = true
        val label = context.packageManager.getActivityInfo(
            android.content.ComponentName(context, HomeActivity::class.java), 0,
        ).loadLabel(context.packageManager).toString()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<DrawerView>(R.id.drawer).openSearch()
                activity.findViewById<EditText>(R.id.drawer_search).setText(label)
            }
            var tile: View? = null
            assertTrue(until {
                scenario.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                    val items = (list.adapter as DrawerAppsAdapter).currentList
                    val position = items.indexOfFirst {
                        it is DrawerEntry.App && it.app.key.packageName == context.packageName &&
                            it.app.key.className == HomeActivity::class.java.name && it.app.icon != null
                    }
                    if (position >= 0) list.scrollToPosition(position)
                    tile = if (position < 0) null else list.findViewHolderForAdapterPosition(position)?.itemView?.takeIf { it.isShown }
                }
                tile != null
            })
            scenario.onActivity { assertTrue(requireNotNull(tile).performClick()) }
            assertTrue("Launching the real Home activity should dismiss search", until {
                var closed = false
                scenario.onActivity { closed = !it.findViewById<DrawerView>(R.id.drawer).isOpen }
                closed
            })
        }
    }

    @Test
    fun realLocalSettingsResultOpensSettingsWithoutChangingHomeRole() {
        search.mode = LauncherSearchMode.WINDOW
        search.shortcutsEnabled = true
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val previousHome = context.packageManager.resolveActivity(homeIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.let { it.packageName to it.name }
        val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).openSearch()
                    activity.findViewById<EditText>(R.id.drawer_search)
                        .setText(context.getString(R.string.settings_tab_settings))
                }
                var result: View? = null
                assertTrue("The local Settings action must be available without acquiring HOME", until {
                    scenario.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                        val position = (list.adapter as DrawerAppsAdapter).currentList.indexOfFirst {
                            it is DrawerEntry.Shortcut && it.entry is ShortcutSearchEntry.LocalSettings
                        }
                        if (position >= 0) list.scrollToPosition(position)
                        result = if (position < 0) null else list.findViewHolderForAdapterPosition(position)?.itemView?.takeIf { it.isShown }
                    }
                    result != null
                })
                scenario.onActivity { assertTrue(requireNotNull(result).performClick()) }
                val opened = instrumentation.waitForMonitorWithTimeout(monitor, 5_000)
                assertNotNull("Explicitly tapping the real local action must open SettingsActivity", opened)
                val openedActivity = requireNotNull(opened)
                assertEquals(SettingsActivity::class.java.name, openedActivity.componentName.className)
                instrumentation.runOnMainSync { openedActivity.finish() }
                val currentHome = context.packageManager.resolveActivity(homeIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.let { it.packageName to it.name }
                assertEquals(previousHome, currentHome)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun feedUsesCurrentProfileSnapshotOnCreationChangeAndResume() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val catalogue = VesnaApplication.graph(context).controller.drawerApps
            assertTrue(until { catalogue.value.isNotEmpty() })
            val app: LauncherApp = catalogue.value.first()
            val serial = app.key.userSerial
            val access = AtomicReference(DrawerProfileAccess(setOf(serial), true, personalSerial = serial))
            val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
            scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = provider }
            assertTrue(until {
                var eligible = false
                scenario.onActivity { eligible = serial in it.findViewById<DrawerView>(R.id.drawer).eligibleProfileSerials }
                eligible
            })
            scenario.onActivity { activity ->
                instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
                val feed = activity.feed()
                assertTrue(feed.handleBack())
                feed.walk().filterIsInstance<EditText>().first().setText(app.label)
            }
            fun resultVisible(): Boolean {
                var found = false
                scenario.onActivity { activity ->
                    found = activity.feed().walk().filterIsInstance<TextView>().any {
                        it.isShown && it.text.toString() == app.label &&
                            it.contentDescription?.toString() == app.accessibilityLabel
                    }
                }
                return found
            }
            assertTrue("Eligible catalogue content must reach the new feed", until { resultVisible() })
            access.set(DrawerProfileAccess(emptySet(), false, reportedSerials = setOf(serial), personalSerial = serial))
            scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = provider }
            assertFalse("Invalidation must immediately mask feed results", resultVisible())
            scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
                instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
                val feed = activity.feed()
                assertTrue(feed.handleBack())
                feed.walk().filterIsInstance<EditText>().first().setText(app.label)
            }
            assertFalse("An unavailable profile must stay hidden when the feed is created", resultVisible())
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertTrue("Resume must not reveal an unavailable profile", until { !resultVisible() })
            access.set(DrawerProfileAccess(setOf(serial), true, personalSerial = serial))
            scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = provider }
            assertTrue("The current eligible snapshot must repopulate the feed", until { resultVisible() })
        }
    }

    private fun HomeActivity.feed(): FeedView =
        findViewById<ViewGroup>(R.id.launcher_root).walk().filterIsInstance<FeedView>().single()

    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        val group = this@walk as? ViewGroup ?: return@sequence
        for (index in 0 until group.childCount) yieldAll(group.getChildAt(index).walk())
    }

    private fun swipe(view: View, up: Boolean) {
        val x = view.width / 2f
        val startY = view.height * if (up) 0.8f else 0.2f
        val endY = view.height * if (up) 0.2f else 0.8f
        val downTime = SystemClock.uptimeMillis()
        val events = listOf(
            Triple(MotionEvent.ACTION_DOWN, startY, 0L),
            Triple(MotionEvent.ACTION_MOVE, (startY + endY) / 2f, 50L),
            Triple(MotionEvent.ACTION_UP, endY, 100L),
        )
        for ((action, y, offset) in events) {
            val event = MotionEvent.obtain(downTime, downTime + offset, action, x, y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun tap(view: View, x: Float, y: Float): Boolean {
        val time = SystemClock.uptimeMillis()
        var consumed = true
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            val handled = view.dispatchTouchEvent(event)
            event.recycle()
            consumed = consumed && handled
        }
        return consumed
    }

    private fun visibleProbeBounds(root: ViewGroup, probe: View): Rect {
        val bounds = Rect()
        assertTrue("Home must have a visible rectangle", probe.getLocalVisibleRect(bounds))
        root.offsetDescendantRectToMyCoords(probe, bounds)
        val window = Rect()
        root.getWindowVisibleDisplayFrame(window)
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        window.offset(-location[0], -location[1])
        assertTrue("Home must intersect the visible window", bounds.intersect(window))
        return bounds
    }

    private fun pointOutsidePanel(bounds: Rect, panel: Rect): PointF {
        val candidates = listOf(
            Rect(bounds.left, bounds.top, bounds.right, minOf(bounds.bottom, panel.top)),
            Rect(bounds.left, maxOf(bounds.top, panel.bottom), bounds.right, bounds.bottom),
            Rect(bounds.left, maxOf(bounds.top, panel.top), minOf(bounds.right, panel.left), minOf(bounds.bottom, panel.bottom)),
            Rect(maxOf(bounds.left, panel.right), maxOf(bounds.top, panel.top), bounds.right, minOf(bounds.bottom, panel.bottom)),
        )
        val area = requireNotNull(candidates.filter { it.width() > 0 && it.height() > 0 }
            .maxByOrNull { it.width().toLong() * it.height() }) { "No visible Home outside the search panel" }
        return PointF(area.exactCenterX(), area.exactCenterY())
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private companion object {
        val KEYS = setOf(
            "launcher_search_mode", "home_search_bar_placement", "drawer_opens_by_swipe",
            "gesture_swipe_down", "gesture_home_button", "gesture_home_button_main_page_only",
            "drawer_keyboard_on_open", "gesture_hint_shown", "launcher_search_shortcuts_enabled",
        )
    }
}
