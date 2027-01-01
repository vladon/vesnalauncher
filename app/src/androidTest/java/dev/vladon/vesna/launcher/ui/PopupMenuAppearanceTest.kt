package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.notifications.BadgePopup
import dev.vladon.vesna.launcher.notifications.BadgePopupScope
import dev.vladon.vesna.launcher.notifications.BadgePopupSource
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.PopupMenuAppearance
import dev.vladon.vesna.launcher.settings.PopupMenuPreferences
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PopupMenuAppearanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val keys = setOf(PopupMenuPreferences.CARD_BACKGROUND, PopupMenuPreferences.GROUP_SHORTCUTS,
        PopupMenuPreferences.CORNER_RADIUS, PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
        PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER,
        "style_popup_surface", "style_popup_text", "workspace_layout_locked", "badge_popup_content",
        SurfaceStylePreferences.POPUP_ICON_PALETTE_INDEX)
    private lateinit var previous: Map<String, *>
    private var previousTouchMode: Boolean? = null
    private val surface = 0xFFDA72C3.toInt()
    private val iconColor = 0xFF19D644.toInt()

    @Before
    fun setUp() {
        previous = raw.all.filterKeys { it in keys }
        raw.edit().apply {
            keys.forEach { remove(it) }
            putInt("style_popup_surface", surface)
            putInt("style_popup_text", Color.BLACK)
        }.commit()
    }

    @After
    fun tearDown() {
        try {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
        } finally {
            previousTouchMode?.let { instrumentation.setInTouchMode(it) }
        }
    }

    @Test
    fun feedPopupUsesFeedPaletteWithoutChangingOtherPopupCallers() {
        raw.edit().remove("style_popup_surface").remove("style_popup_text").commit()
        var activated = false
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            enterPopupTouchMode(home) { previousTouchMode = it }
            assertTrue(until { var shown = false; home.onActivity { shown = it.findViewById<View>(R.id.menu_anchor).isShown }; shown })
            var popup: VesnaPopupMenu? = null
            var defaultPopupSurface = 0
            home.onActivity { activity ->
                val colors = FeedColors(activity, SurfaceStyle())
                defaultPopupSurface = ColorUtils.blendARGB(colors.canvas, colors.card, 0.5f)
                popup = VesnaPopupMenu(activity.findViewById(R.id.menu_anchor), feedColors = colors).apply {
                    add("Feed default palette action") {}
                    show {}
                }
            }
            assertTrue(until { row("Feed default palette action") != null })
            assertPopupPixel(home, popup, "Feed default palette action", 8, 32, defaultPopupSurface)
            assertTrue(ColorUtils.calculateLuminance(defaultPopupSurface) < 0.2)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Feed default palette action") == null })

            var popupSurface = 0
            var popupBorder = 0
            home.onActivity { activity ->
                val colors = FeedColors(activity, SurfaceStyle(surface = 0xfffe4e7f.toInt(), text = Color.BLACK, accent = 0xff363b93.toInt()))
                popupSurface = ColorUtils.blendARGB(colors.canvas, colors.card, 0.5f)
                popupBorder = colors.accent(popupSurface)
                popup = VesnaPopupMenu(activity.findViewById(R.id.menu_anchor), feedColors = colors).apply {
                    add("Feed palette fixture action") { activated = true }
                    show {}
                }
            }
            assertTrue(until { row("Feed palette fixture action") != null })
            assertPopupPixel(home, popup, "Feed palette fixture action", 8, 32, popupSurface)
            assertPopupPixel(home, popup, "Feed palette fixture action", 1, 32, popupBorder)
            assertTrue("The feed border must meet WCAG contrast", ColorUtils.calculateContrast(popupBorder, popupSurface) >= 4.5)
            assertTrue("The feed action must use its readable foreground", rowContainsColor("Feed palette fixture action", Color.BLACK))
            assertTrue("The feed foreground must meet WCAG contrast", ColorUtils.calculateContrast(Color.BLACK, popupSurface) >= 4.5)
            assertTrue(requireNotNull(row("Feed palette fixture action")).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { activated && row("Feed palette fixture action") == null })

            raw.edit().putInt("style_popup_surface", surface).putInt("style_popup_text", Color.BLACK).commit()
            home.onActivity { activity ->
                popup = VesnaPopupMenu(activity.findViewById(R.id.menu_anchor)).apply {
                    add("Ordinary palette fixture action") {}
                    show {}
                }
            }
            assertTrue(until { row("Ordinary palette fixture action") != null })
            assertPopupPixel(home, popup, "Ordinary palette fixture action", 8, 32, surface)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Ordinary palette fixture action") == null })

            home.onActivity { activity ->
                val colors = FeedColors(activity, SurfaceStyle())
                popup = VesnaPopupMenu(activity.findViewById(R.id.menu_anchor), feedColors = colors).apply {
                    add("Feed explicit palette action") {}
                    show {}
                }
            }
            assertTrue(until { row("Feed explicit palette action") != null })
            assertPopupPixel(home, popup, "Feed explicit palette action", 8, 32, surface)
        }
    }

    @Test
    fun feedDividerOptOutLeavesOrdinaryPopupDividersIntact() {
        var activated = false
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            requireTouchMode(home, true)
            assertTrue(until { var shown = false; home.onActivity { shown = it.findViewById<View>(R.id.menu_anchor).isShown }; shown })
            fun boundary(label: String): Pair<Int, Int> {
                val bounds = Rect().also { requireNotNull(row(label)).getBoundsInScreen(it) }
                val image = requireNotNull(automation.takeScreenshot())
                return try {
                    val x = bounds.left + dp(40)
                    image.getPixel(x, bounds.bottom - 1) to image.getPixel(x, bounds.bottom - dp(3))
                } finally {
                    image.recycle()
                }
            }
            home.onActivity { activity ->
                VesnaPopupMenu(activity.findViewById(R.id.menu_anchor)).apply {
                    add("Ordinary first") {}
                    add("Ordinary second") {}
                    show {}
                }
            }
            assertTrue(until { row("Ordinary first") != null && row("Ordinary second") != null })
            assertPopupPixel(home, null, "Ordinary first", 8, 32, surface)
            val ordinary = boundary("Ordinary first")
            assertNotEquals("Ordinary menus keep their divider", ordinary.first, ordinary.second)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Ordinary first") == null })

            home.onActivity { activity ->
                VesnaPopupMenu(
                    activity.findViewById(R.id.menu_anchor),
                    feedColors = FeedColors(activity, SurfaceStyle()),
                    showDividers = false,
                ).apply {
                    add("Feed first") {}
                    add("Feed second") { activated = true }
                    show {}
                }
            }
            assertTrue(until { row("Feed first") != null && row("Feed second") != null })
            val feed = boundary("Feed first")
            assertEquals("The Feed menu has no divider", feed.second, feed.first)
            assertTrue(requireNotNull(row("Feed second")).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { activated && row("Feed second") == null })
        }
    }

    @Test
    fun realPopupGroupsOnlyPublishedShortcutsAndKeepsNotificationsAndActions() {
        val key = AppKey("fixture.popup", "Main", 7L)
        var revision = 0L
        var opened = 0
        var stripActions = 0
        val source = object : BadgePopupSource {
            override val generation: Long get() = revision
            override fun notifications(key: AppKey) = listOf(BadgePopup("Fixture notification", "Visible content"))
        }
        val scope = BadgePopupScope(source)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            assertTrue(until { var shown = false; home.onActivity { shown = it.findViewById<View>(R.id.menu_anchor).isShown }; shown })
            fun open(grouped: Boolean) {
                requireTouchMode(home, true)
                PopupMenuPreferences(context).set(PopupMenuAppearance(false, grouped, 8))
                home.onActivity { activity ->
                    VesnaPopupMenu(activity.findViewById(R.id.menu_anchor), appMenu = true).apply {
                        addIconAction(R.string.menu_app_info, R.drawable.ic_popup_info) { stripActions++ }
                        scope.addNotifications(this, key) { opened++ }
                        add("Fixture shortcut A", icon = ColorDrawable(iconColor), shortcut = true) {}
                        add("Fixture shortcut B", icon = ColorDrawable(iconColor), shortcut = true) {}
                        add("Fixture ordinary action") {}
                        show {}
                    }
                }
                assertTrue(until { row("Fixture shortcut A") != null && row("Fixture shortcut B") != null })
                assertTrue(row("Fixture notification\nVisible content") != null)
                assertTrue(named(context.getString(R.string.menu_app_info)) != null)
            }
            open(grouped = false)
            assertTrue("Publisher artwork must retain its colors", until { rowContainsColor("Fixture shortcut A", iconColor) })
            assertNotEquals("Each shortcut has its own separated card", surface, pixelAtRowTop("Fixture shortcut B"))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Fixture shortcut B") == null })
            open(grouped = true)
            assertTrue("Adjacent shortcuts share a bounded group", until { pixelAtRowTop("Fixture shortcut B") == surface })
            assertNotEquals("Notifications must stay outside the shortcut group", surface, pixelAtRowTop("Fixture shortcut A"))
            assertTrue(requireNotNull(row("Fixture notification\nVisible content")).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { opened == 1 && row("Fixture shortcut A") == null })
            open(grouped = true)
            assertTrue(requireNotNull(named(context.getString(R.string.menu_app_info))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { stripActions == 1 && row("Fixture shortcut A") == null })
            open(grouped = true)
            val captured = revision
            revision++
            home.onActivity { scope.dismiss() }
            assertTrue(until { row("Fixture shortcut A") == null })
            scope.activate(key, 0, captured) { opened++ }
            assertEquals("A stale profile notification must not launch", 1, opened)
        }
    }

    @Test
    fun radiusClipsRealMenusWithoutChangingOtherPopupSurfaces() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            assertTrue(until { var shown = false; home.onActivity { shown = it.findViewById<View>(R.id.menu_anchor).isShown }; shown })
            fun open(appMenu: Boolean, radius: Int) {
                requireTouchMode(home, true)
                PopupMenuPreferences(context).set(PopupMenuAppearance(true, false, radius))
                home.onActivity { activity ->
                    VesnaPopupMenu(activity.findViewById(R.id.menu_anchor), appMenu = appMenu).apply {
                        add("Fixture first row") {}
                        add("Fixture second row") {}
                        show {}
                    }
                }
                assertTrue(until { row("Fixture first row") != null && row("Fixture second row") != null })
                assertPopupPixel(home, null, "Fixture first row", 8, 32, surface)
            }
            open(appMenu = true, radius = 0)
            assertEquals(surface, cornerPixel("Fixture first row", 8, 3))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Fixture first row") == null })
            open(appMenu = true, radius = 28)

            assertNotEquals(surface, cornerPixel("Fixture first row", 8, 3))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Fixture first row") == null })
            open(appMenu = false, radius = 28)
            assertEquals("Selectors and folder/widget menus retain the old radius", surface, cornerPixel("Fixture first row", 8, 3))
        }
    }

    @Test
    fun keyboardCanFocusAndActivateAStyledPopupAction() {
        PopupMenuPreferences(context).set(PopupMenuAppearance(false, true, 28))
        var activated = 0
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            assertTrue(until { var shown = false; home.onActivity { shown = it.findViewById<View>(R.id.menu_anchor).isShown }; shown })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            requireTouchMode(home, false)
            home.onActivity { activity ->
                VesnaPopupMenu(activity.findViewById(R.id.menu_anchor), appMenu = true).apply {
                    add("Keyboard action one", shortcut = true) { activated = 1 }
                    add("Keyboard action two", shortcut = true) { activated = 2 }
                    show {}
                }
            }
            assertTrue(until { row("Keyboard action one") != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue("Keyboard focus or selection must be exposed in the popup", until {
                find { it.isFocused && it.className?.toString() == "android.widget.ListView" } != null ||
                    listOf("Keyboard action one", "Keyboard action two").any { label ->
                        row(label)?.let { it.isFocused || it.isSelected } == true
                    }
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            assertTrue("Keyboard selection must activate and dismiss a real action", until {
                activated in 1..2 && row("Keyboard action one") == null
            })
        }
    }

    @Test
    fun actualDrawerPopupUsesAppearanceAndStillHonorsWorkspaceLock() {
        val hiddenApps = raw.getStringSet(DrawerPreferences.HIDDEN_APPS, null)?.toSet()
        try {
            raw.edit().putBoolean("workspace_layout_locked", true).putBoolean("badge_popup_content", false)
                .remove(DrawerPreferences.HIDDEN_APPS).commit()
            PopupMenuPreferences(context).set(PopupMenuAppearance(true, false, 28))
            val graph = VesnaApplication.graph(context)
            val controller = graph.controller
            assertTrue("The initial catalogue did not load", until { controller.drawerApps.value.isNotEmpty() })
            // This shares the refresh mutex, so the initial two-phase load is complete.
            runBlocking { withTimeout(10_000) { controller.catalogueForDrawerGroupConversion() } }
            val applicationJob = requireNotNull(graph.applicationScope.coroutineContext[Job])
            val existingJobs = applicationJob.children.toSet()
            val packageRevision = graph.packageChangeMonitor.revision.value
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                rememberTouchMode(home)
                requireTouchMode(home, true)
                // onResume launches its refresh as a child of the application scope.
                val resumeJobs = applicationJob.children.filterNot { it in existingJobs }.toList()
                runBlocking { withTimeout(10_000) { resumeJobs.joinAll() } }
                assertTrue("The resumed catalogue must be fully decoded",
                    controller.drawerApps.value.let { apps -> apps.isNotEmpty() && apps.all { it.icon != null } })
                assertEquals("Packages changed while preparing the drawer", packageRevision, graph.packageChangeMonitor.revision.value)
                home.onActivity {
                    it.findViewById<DrawerView>(R.id.drawer).apply {
                        layoutMode = DrawerLayoutMode.GRID
                        tabBarPlacement = DrawerTabBarPlacement.NONE
                        open(showKeyboard = false)
                    }
                }
                runBlocking { withTimeout(10_000) { graph.drawerGroups.withDiscoveryLock {} } }
                var attempted = false
                var accepted = false
                assertTrue("The drawer never reached a settled app tile", until {
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                        val adapter = list.adapter as? DrawerAppsAdapter
                        if (!activity.hasWindowFocus() || !drawer.hasWindowFocus() || !drawer.isOpen ||
                            !drawer.isLaidOut || drawer.isLayoutRequested || drawer.translationY != 0f ||
                            !list.isShown || !list.isLaidOut || list.isLayoutRequested ||
                            list.hasPendingAdapterUpdates() || list.itemAnimator?.isRunning == true || adapter == null
                        ) return@onActivity
                        val catalogue = controller.drawerApps.value
                        if (adapter.currentList.any { entry ->
                                entry is DrawerEntry.App && catalogue.none { it == entry.app }
                            }
                        ) return@onActivity
                        val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App }
                        if (position < 0) return@onActivity
                        val app = (adapter.currentList[position] as DrawerEntry.App).app
                        val tile = list.findViewHolderForAdapterPosition(position)?.itemView as? AppIconView
                        if (tile == null) {
                            list.scrollToPosition(position)
                        } else if (tile.isShown && tile.isAttachedToWindow && tile.popupBoundAppKey == app.key &&
                            drawer.isDrawerActionCurrent(app, drawer.drawerActionEpoch)
                        ) {
                            attempted = true
                            accepted = tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
                        }
                    }
                    attempted
                })
                assertTrue("The drawer app did not accept its accessibility long click", accepted)
                val appInfo = context.getString(R.string.menu_app_info)
                assertTrue("The drawer popup did not take focus and show App info", until {
                    var drawerHasFocus = true
                    home.onActivity { drawerHasFocus = it.findViewById<DrawerView>(R.id.drawer).hasWindowFocus() }
                    !drawerHasFocus && row(appInfo) != null
                })
                val infoRow = requireNotNull(row(appInfo))
                assertPopupPixel(home, null, appInfo, 8, 32, surface)
                val popupWindowId = infoRow.windowId
                assertNotEquals("Drawer app popup must use the configured radius", surface, cornerPixel(appInfo, 8, 3))
                val root = requireNotNull(automation.rootInActiveWindow)
                assertEquals("The drawer popup must remain active through the capture", popupWindowId, root.windowId)
                fun hasRow(label: String) = find(root) { it.isClickable && it.text?.toString() == label } != null
                assertTrue("App info must remain visible after the capture", hasRow(appInfo))
                assertFalse("Locked layout must not offer add-to-workspace", hasRow(context.getString(R.string.menu_add_to_workspace)))
                assertFalse("Locked layout must not offer add-to-dock", hasRow(context.getString(R.string.menu_add_to_dock)))
            }
        } finally {
            raw.edit().apply {
                if (hiddenApps == null) remove(DrawerPreferences.HIDDEN_APPS)
                else putStringSet(DrawerPreferences.HIDDEN_APPS, hiddenApps)
            }.commit()
        }
    }

    @Test
    fun largeRtlPopupScrollsAndActivatesTheLastAction() {
        PopupMenuPreferences(context).set(PopupMenuAppearance(false, true, 28))
        var activated = false
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            requireTouchMode(home, true)
            assertTrue(until { var shown = false; home.onActivity { shown = it.findViewById<View>(R.id.menu_anchor).isShown }; shown })
            home.onActivity { activity ->
                val configuration = Configuration(activity.resources.configuration).apply { fontScale = 1.6f }
                val scaled = activity.createConfigurationContext(configuration)
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                val anchor = View(scaled).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
                root.addView(anchor, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
                anchor.post {
                    VesnaPopupMenu(anchor, appMenu = true).apply {
                        add("Fixture long notification with a particularly long localized description that wraps across multiple lines") {}
                        repeat(12) { index -> add("Fixture shortcut $index", shortcut = true) { if (index == 11) activated = true } }
                        show {}
                    }
                }
            }
            val longLabel = "Fixture long notification with a particularly long localized description that wraps across multiple lines"
            assertTrue(until { row(longLabel) != null })
            val bounds = Rect().apply { requireNotNull(row(longLabel)).getBoundsInScreen(this) }
            assertTrue("Large text must expand rather than clip", bounds.height() > dp(56))
            assertTrue(bounds.left >= 0 && bounds.right <= context.resources.displayMetrics.widthPixels)
            repeat(20) {
                if (row("Fixture shortcut 11") != null) return@repeat
                val scroller = find { it.isScrollable }
                assertTrue("Popup must expose accessible scrolling", scroller?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true)
                SystemClock.sleep(50)
            }
            assertTrue(until { row("Fixture shortcut 11") != null })
            assertTrue(requireNotNull(row("Fixture shortcut 11")).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { activated })
        }
    }

    @Test
    fun appPopupTemporarilyHidesOnlyItsAnchorLabelAndRestoresIt() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            requireTouchMode(home, true)
            lateinit var root: FrameLayout
            lateinit var anchor: AppIconView
            lateinit var adjacent: AppIconView
            home.onActivity { activity ->
                root = activity.findViewById(android.R.id.content)
                anchor = AppIconView(activity).apply {
                    useWallpaperStyle()
                    bind(LauncherApp(AppKey("fixture.popup.anchor", "Main"), "Fixture app", badgedLabel = "Accessible fixture app"))
                }
                adjacent = AppIconView(activity).apply {
                    bind(LauncherApp(AppKey("fixture.popup.adjacent", "Main"), "Adjacent app"))
                }
                root.addView(anchor, FrameLayout.LayoutParams(dp(120), dp(140), Gravity.TOP or Gravity.LEFT))
                root.addView(adjacent, FrameLayout.LayoutParams(dp(120), dp(140), Gravity.TOP or Gravity.LEFT).apply { leftMargin = dp(140) })
            }
            assertTrue(until {
                var ready = false
                home.onActivity { ready = anchor.isLaidOut && adjacent.isLaidOut && anchor.width > 0 && adjacent.width > 0 }
                ready
            })
            var actions = 0
            var dismissals = 0
            lateinit var label: View
            lateinit var artwork: View
            val artworkBounds = Rect()
            val labelBounds = Rect()
            home.onActivity {
                label = anchor.findViewById(R.id.app_label)
                artwork = anchor.findViewById(R.id.app_icon)
                label.alpha = 0.6f
                label.translationY = dp(8).toFloat()
                artwork.getGlobalVisibleRect(artworkBounds)
                label.getGlobalVisibleRect(labelBounds)
            }
            fun show() {
                assertTrue(until {
                    var ready = false
                    home.onActivity { ready = anchor.isLaidOut && !anchor.isLayoutRequested }
                    ready
                })
                home.onActivity {
                    VesnaPopupMenu(anchor, appMenu = true).apply {
                        add("Fixture popup action") { actions++ }
                        show { dismissals++ }
                    }
                }
                assertTrue(until { row("Fixture popup action") != null })
            }
            fun dismissMenu() {
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { row("Fixture popup action") == null })
            }
            show()
            val firstRowBounds = Rect().also { requireNotNull(row("Fixture popup action")).getBoundsInScreen(it) }
            home.onActivity {
                val location = IntArray(2)
                artwork.getLocationOnScreen(location)
                assertTrue("The real menu must be below its artwork", firstRowBounds.top > location[1] + artwork.height)
                assertEquals(0f, label.alpha, 0.001f)
                assertEquals(1f, adjacent.findViewById<View>(R.id.app_label).alpha, 0.001f)
                assertEquals("Accessible fixture app", anchor.createAccessibilityNodeInfo().contentDescription?.toString())
                assertEquals(artworkBounds, Rect().also { artwork.getGlobalVisibleRect(it) })
                assertEquals(labelBounds, Rect().also { label.getGlobalVisibleRect(it) })
            }
            home.onActivity {
                anchor.bind(LauncherApp(AppKey("fixture.popup.anchor", "Main"), "Fixture app", badgedLabel = "Refreshed accessible app"))
                assertEquals("The same app must stay hidden during a refresh", 0f, label.alpha, 0.001f)
                assertEquals("Refreshed accessible app", anchor.createAccessibilityNodeInfo().contentDescription?.toString())
            }
            assertTrue("The same-app refresh must not dismiss the popup", row("Fixture popup action") != null)
            dismissMenu()
            home.onActivity { assertEquals(0.6f, label.alpha, 0.001f) }
            assertEquals(1, dismissals)
            home.onActivity {
                val iconLocation = IntArray(2)
                val labelLocation = IntArray(2)
                artwork.getLocationOnScreen(iconLocation)
                label.getLocationOnScreen(labelLocation)
                label.translationY += (iconLocation[1] + artwork.height + 2 * dp(8) - labelLocation[1] - label.height).toFloat()
            }
            show()
            val arrowOnlyRowBounds = Rect().also { requireNotNull(row("Fixture popup action")).getBoundsInScreen(it) }
            home.onActivity {
                val labelLocation = IntArray(2)
                label.getLocationOnScreen(labelLocation)
                assertTrue("The label must end before the menu card", labelLocation[1] + label.height <= arrowOnlyRowBounds.top)
                assertTrue("The label must reach the displayed arrow",
                    labelLocation[1] < arrowOnlyRowBounds.top &&
                        labelLocation[1] + label.height > arrowOnlyRowBounds.top - dp(8))
                assertEquals(0f, label.alpha, 0.001f)
            }
            dismissMenu()
            home.onActivity { label.translationY = dp(8).toFloat() }
            assertEquals(2, dismissals)
            show()
            home.onActivity {
                anchor.bind(LauncherApp(AppKey("fixture.popup.rebound", "Main"), "Rebound app", badgedLabel = "Rebound identity"))
                assertEquals(0.6f, label.alpha, 0.001f)
                label.alpha = 0.35f
                assertEquals("Rebound identity", anchor.createAccessibilityNodeInfo().contentDescription?.toString())
            }
            dismissMenu()
            home.onActivity { assertEquals("An old popup must not restore over a rebound tile", 0.35f, label.alpha, 0.001f) }
            show()
            assertTrue(requireNotNull(row("Fixture popup action")).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { actions == 1 && row("Fixture popup action") == null })
            home.onActivity { assertEquals(0.35f, label.alpha, 0.001f) }
            show()
            home.onActivity {
                root.removeView(anchor)
                assertEquals(0.35f, label.alpha, 0.001f)
            }
            assertEquals(5, dismissals)
            var failedDismissals = 0
            home.onActivity {
                VesnaPopupMenu(anchor, appMenu = true).apply {
                    add("Never shown") {}
                    show { failedDismissals++ }
                    this.dismiss()
                }
                assertEquals(0.35f, label.alpha, 0.001f)
            }
            assertEquals("A failed show cleans up once", 1, failedDismissals)
            home.onActivity {
                root.addView(anchor, FrameLayout.LayoutParams(dp(120), dp(140), Gravity.TOP or Gravity.LEFT))
                VesnaPopupMenu(anchor, appMenu = true).show { failedDismissals++ }
            }
            assertEquals("An empty menu also cleans up once", 2, failedDismissals)
            show()
            home.onActivity { assertEquals(0f, label.alpha, 0.001f) }
            home.onActivity {
                anchor.bindContent(null, "Folder", "Folder identity")
                assertEquals("A tile rebound to a folder must restore its label", 0.35f, label.alpha, 0.001f)
                assertEquals("Folder identity", anchor.createAccessibilityNodeInfo().contentDescription?.toString())
            }
            dismissMenu()
            home.onActivity { assertEquals(0.35f, label.alpha, 0.001f) }
            assertEquals(6, dismissals)
        }
    }

    @Test
    fun popupLeavesLabelVisibleWhenNotOverlappingOrNotAnAppMenu() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            requireTouchMode(home, true)
            lateinit var anchor: AppIconView
            lateinit var label: View
            home.onActivity { activity ->
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                anchor = AppIconView(activity).apply {
                    useWallpaperStyle()
                    bind(LauncherApp(AppKey("fixture.popup.position", "Main"), "Fixture app"))
                }
                root.addView(anchor, FrameLayout.LayoutParams(dp(120), dp(140), Gravity.BOTTOM or Gravity.LEFT))
                label = anchor.findViewById(R.id.app_label)
            }
            assertTrue(until {
                var ready = false
                home.onActivity { ready = anchor.isLaidOut && anchor.height > 0 }
                ready
            })
            home.onActivity {
                anchor.clipChildren = false
                val artwork = anchor.findViewById<View>(R.id.app_icon)
                val iconLocation = IntArray(2)
                val labelLocation = IntArray(2)
                artwork.getLocationOnScreen(iconLocation)
                label.getLocationOnScreen(labelLocation)
                label.translationY = (iconLocation[1] - dp(20) - label.height - labelLocation[1]).toFloat()
            }
            fun show(appMenu: Boolean) {
                home.onActivity {
                    VesnaPopupMenu(anchor, appMenu = appMenu).apply {
                        add("Fixture popup action") {}
                        show {}
                    }
                }
                assertTrue(until { row("Fixture popup action") != null })
            }
            fun dismiss() {
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { row("Fixture popup action") == null })
            }
            show(true)
            val aboveRowBounds = Rect().also { requireNotNull(row("Fixture popup action")).getBoundsInScreen(it) }
            home.onActivity {
                val artwork = anchor.findViewById<View>(R.id.app_icon)
                val location = IntArray(2)
                artwork.getLocationOnScreen(location)
                assertTrue("The real menu must be above its artwork", aboveRowBounds.bottom <= location[1])
                label.getLocationOnScreen(location)
                val labelBounds = Rect(location[0], location[1], location[0] + label.width, location[1] + label.height)
                assertTrue("An above-menu overlap must not hide the label", Rect.intersects(labelBounds, aboveRowBounds))
                assertEquals(1f, label.alpha, 0.001f)
            }
            dismiss()
            home.onActivity {
                anchor.layoutParams = (anchor.layoutParams as FrameLayout.LayoutParams).apply { gravity = Gravity.TOP or Gravity.LEFT }
            }
            assertTrue(until {
                var ready = false
                home.onActivity { ready = !anchor.isLayoutRequested && anchor.top == 0 }
                ready
            })
            home.onActivity { label.translationY = -dp(40).toFloat() }
            show(true)
            val belowRowBounds = Rect().also { requireNotNull(row("Fixture popup action")).getBoundsInScreen(it) }
            home.onActivity {
                val artwork = anchor.findViewById<View>(R.id.app_icon)
                val location = IntArray(2)
                artwork.getLocationOnScreen(location)
                assertTrue("The non-overlap case must still show below", belowRowBounds.top > location[1] + artwork.height)
                assertEquals(1f, label.alpha, 0.001f)
            }
            dismiss()
            home.onActivity { label.translationY = dp(8).toFloat() }
            show(false)
            home.onActivity { assertEquals(1f, label.alpha, 0.001f) }
            dismiss()
            home.onActivity { label.visibility = View.INVISIBLE }
            show(true)
            home.onActivity {
                assertEquals(View.INVISIBLE, label.visibility)
                assertEquals(1f, label.alpha, 0.001f)
            }
            dismiss()
            home.onActivity { assertEquals(View.INVISIBLE, label.visibility) }
        }
    }

    @Test
    fun popupDoesNotHideLabelWhenOnlyEmptyTextViewSpaceIntersects() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            requireTouchMode(home, true)
            lateinit var anchor: AppIconView
            lateinit var label: TextView
            home.onActivity { activity ->
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                anchor = AppIconView(activity).apply {
                    useWallpaperStyle()
                    useDrawerListRow()
                    bind(LauncherApp(AppKey("fixture.popup.whitespace", "Main"), "I"))
                }
                label = anchor.findViewById<TextView>(R.id.app_label).apply {
                    setTextSize(8f)
                    setPadding(0, 0, 0, 0)
                    setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                }
                root.addView(anchor, FrameLayout.LayoutParams(dp(300), dp(140), Gravity.TOP or Gravity.LEFT))
            }
            assertTrue(until {
                var ready = false
                home.onActivity { ready = anchor.isLaidOut && !anchor.isLayoutRequested }
                ready
            })
            home.onActivity {
                val frame = Rect()
                val artwork = anchor.findViewById<View>(R.id.app_icon)
                val iconLocation = IntArray(2)
                val labelLocation = IntArray(2)
                anchor.getWindowVisibleDisplayFrame(frame)
                artwork.getLocationOnScreen(iconLocation)
                label.getLocationOnScreen(labelLocation)
                label.translationX = (frame.left - labelLocation[0]).toFloat()
                label.translationY = (iconLocation[1] + artwork.height + dp(20) - labelLocation[1]).toFloat()
                VesnaPopupMenu(anchor, appMenu = true).apply {
                    add("Whitespace fixture action") {}
                    show {}
                }
            }
            assertTrue(until { row("Whitespace fixture action") != null })
            val rowBounds = Rect().also { requireNotNull(row("Whitespace fixture action")).getBoundsInScreen(it) }
            home.onActivity {
                val location = IntArray(2)
                label.getLocationOnScreen(location)
                val labelBounds = Rect(location[0], location[1], location[0] + label.width, location[1] + label.height)
                assertTrue("The menu overlaps the empty portion of the label view", Rect.intersects(labelBounds, rowBounds))
                assertTrue("The visible text is left of the menu", location[0] + label.totalPaddingLeft + label.layout.getLineRight(0) <= rowBounds.left)
                assertEquals(1f, label.alpha, 0.001f)
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Whitespace fixture action") == null })
            home.onActivity { label.setBackgroundColor(Color.BLACK) }
            assertTrue(until {
                var ready = false
                home.onActivity { ready = !anchor.isLayoutRequested }
                ready
            })
            home.onActivity {
                VesnaPopupMenu(anchor, appMenu = true).apply {
                    add("Backdrop fixture action") {}
                    show {}
                }
            }
            assertTrue(until { row("Backdrop fixture action") != null })
            home.onActivity { assertEquals("The same area now contains visible backing", 0f, label.alpha, 0.001f) }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row("Backdrop fixture action") == null })
            home.onActivity { assertEquals(1f, label.alpha, 0.001f) }
        }
    }

    @Test
    fun shortcutDragDismissalRestoresTheAnchorLabel() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            rememberTouchMode(home)
            requireTouchMode(home, true)
            lateinit var anchor: AppIconView
            lateinit var label: View
            lateinit var menu: VesnaPopupMenu
            var drags = 0
            var clicks = 0
            var dismissals = 0
            home.onActivity { activity ->
                val root = activity.findViewById<FrameLayout>(android.R.id.content)
                anchor = AppIconView(activity).apply {
                    useWallpaperStyle()
                    bind(LauncherApp(AppKey("fixture.popup.drag", "Main"), "Drag fixture"))
                }
                label = anchor.findViewById(R.id.app_label)
                root.addView(anchor, FrameLayout.LayoutParams(dp(120), dp(140), Gravity.TOP or Gravity.LEFT))
            }
            assertTrue(until {
                var ready = false
                home.onActivity { ready = anchor.isLaidOut && !anchor.isLayoutRequested }
                ready
            })
            home.onActivity {
                label.alpha = 0.4f
                label.translationY = dp(8).toFloat()
                menu = VesnaPopupMenu(anchor, appMenu = true)
                menu.add("Draggable shortcut", shortcut = true, onDrag = {
                    drags++
                    menu.dismiss()
                    true
                }) { clicks++ }
                menu.show { dismissals++ }
            }
            assertTrue(until { row("Draggable shortcut") != null })
            home.onActivity { assertEquals(0f, label.alpha, 0.001f) }
            val bounds = Rect().also { requireNotNull(row("Draggable shortcut")).getBoundsInScreen(it) }
            val downTime = SystemClock.uptimeMillis()
            fun touch(action: Int) {
                val event = MotionEvent.obtain(
                    downTime, SystemClock.uptimeMillis(), action,
                    bounds.centerX().toFloat(), bounds.centerY().toFloat(), 0,
                )
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try {
                    // Dismissal already cancels the popup touch target on Android 8.
                    val sent = automation.injectInputEvent(event, true)
                    if (action == MotionEvent.ACTION_DOWN || drags == 0) assertTrue(sent)
                } finally { event.recycle() }
            }
            touch(MotionEvent.ACTION_DOWN)
            try {
                assertTrue("A long press must invoke the real shortcut drag callback", until {
                    var started = false
                    home.onActivity { started = drags == 1 }
                    started
                })
            } finally {
                touch(MotionEvent.ACTION_CANCEL)
            }
            assertTrue(until { row("Draggable shortcut") == null })
            home.onActivity {
                assertEquals(0.4f, label.alpha, 0.001f)
                assertEquals(1, dismissals)
                assertEquals(0, clicks)
            }
        }
    }

    private fun rememberTouchMode(home: ActivityScenario<HomeActivity>) {
        home.onActivity { previousTouchMode = it.window.decorView.isInTouchMode }
    }

    private fun requireTouchMode(home: ActivityScenario<HomeActivity>, expected: Boolean) {
        instrumentation.setInTouchMode(expected)
        assertTrue("Window did not enter the requested input mode", until {
            var actual = !expected
            home.onActivity { actual = it.window.decorView.isInTouchMode }
            actual == expected
        })
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density + .5f).toInt()

    private fun pixelAtRowTop(label: String): Int {
        val bounds = Rect().apply { requireNotNull(row(label)).getBoundsInScreen(this) }
        val image = requireNotNull(automation.takeScreenshot())
        return try { image.getPixel(bounds.centerX(), bounds.top + dp(1)) } finally { image.recycle() }
    }

    private fun assertPopupPixel(
        home: ActivityScenario<HomeActivity>,
        menu: VesnaPopupMenu?,
        label: String,
        xDp: Int,
        yDp: Int,
        expected: Int,
    ) {
        fun hex(color: Int?) = color?.let { "#%08X".format(it) } ?: "null"
        var observation = "not sampled"
        val matches = until {
            val node = row(label)
            if (node == null) {
                observation = "row not found in active accessibility window"
                false
            } else {
                val bounds = Rect().also(node::getBoundsInScreen)
                val image = automation.takeScreenshot()
                if (image == null) {
                    observation = "rowWindow=${node.windowId} bounds=$bounds screenshot=null"
                    false
                } else {
                    try {
                        val x = bounds.left + dp(xDp)
                        val y = bounds.top + dp(yDp)
                        val pixel = if (x in 0 until image.width && y in 0 until image.height) image.getPixel(x, y) else null
                        observation = "rowWindow=${node.windowId} bounds=$bounds sample=($x,$y) screenshot=${image.width}x${image.height} pixel=${hex(pixel)}"
                        pixel == expected
                    } finally { image.recycle() }
                }
            }
        }
        if (matches) return
        var native = ""
        home.onActivity { activity ->
            val window = menu?.popupForTesting
            val content = window?.contentView
            val card = (content as? ViewGroup)?.getChildAt(0)
            fun details(view: View?): String {
                if (view == null) return "null"
                val position = IntArray(2)
                val visible = Rect()
                view.getLocationOnScreen(position)
                val visibleBounds = if (view.getGlobalVisibleRect(visible)) visible.toString() else "none"
                return "${view.javaClass.simpleName}(attached=${view.isAttachedToWindow}, shown=${view.isShown}, size=${view.width}x${view.height}, location=${position.toList()}, visible=$visibleBounds, focused=${view.hasFocus()})"
            }
            val background = card?.background
            var backgroundPixel: Int? = null
            if (card != null && background != null && card.width > 0 && card.height > 0) {
                val image = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(image)
                    canvas.translate(-card.width / 2f, -card.height / 2f)
                    background.draw(canvas)
                    backgroundPixel = image.getPixel(0, 0)
                } finally { image.recycle() }
            }
            native = "popupShowing=${window?.isShowing} popupSize=${window?.width}x${window?.height} " +
                "touchMode=${activity.window.decorView.isInTouchMode} content=${details(content)} card=${details(card)} " +
                "style=${card?.context?.let { SurfaceStylePreferences(it).get(StyleSurface.POPUP) }} " +
                "tint=${hex(card?.backgroundTintList?.defaultColor)} backgroundBounds=${background?.bounds} " +
                "backgroundColor=${hex((background as? GradientDrawable)?.color?.defaultColor)} backgroundPixel=${hex(backgroundPixel)}"
        }
        val service = automation.serviceInfo
        val previousFlags = service.flags
        val windows = try {
            service.flags = previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = service
            if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
            automation.windows.joinToString("\n") { window ->
                val bounds = Rect().also(window::getBoundsInScreen)
                val root = window.root
                val matchesInWindow = root?.findAccessibilityNodeInfosByText(label).orEmpty().joinToString { node ->
                    val rowBounds = Rect().also(node::getBoundsInScreen)
                    "window=${node.windowId},bounds=$rowBounds,visible=${node.isVisibleToUser},text=${node.text}"
                }
                "window id=${window.id} type=${window.type} active=${window.isActive} focused=${window.isFocused} bounds=$bounds rootPackage=${root?.packageName} rows=[$matchesInWindow]"
            }
        } finally {
            service.flags = previousFlags
            automation.serviceInfo = service
        }
        throw AssertionError("Popup pixel for '$label' expected=${hex(expected)}\n$observation\n$native\n$windows")
    }

    private fun cornerPixel(label: String, x: Int, y: Int): Int {
        val bounds = Rect().apply { requireNotNull(row(label)).getBoundsInScreen(this) }
        val image = requireNotNull(automation.takeScreenshot())
        return try { image.getPixel(bounds.left + dp(x), bounds.top + dp(y)) } finally { image.recycle() }
    }

    private fun rowContainsColor(label: String, expected: Int): Boolean {
        val bounds = Rect().apply { requireNotNull(row(label)).getBoundsInScreen(this) }
        val image = requireNotNull(automation.takeScreenshot())
        try {
            for (y in bounds.top.coerceAtLeast(0) until bounds.bottom.coerceAtMost(image.height)) {
                for (x in bounds.left.coerceAtLeast(0) until bounds.right.coerceAtMost(image.width)) {
                    if (image.getPixel(x, y) == expected) return true
                }
            }
            return false
        } finally { image.recycle() }
    }

    private fun row(label: String) = find { it.isClickable && it.text?.toString() == label }
    private fun named(label: String) = find { it.isClickable && it.contentDescription?.toString() == label }
    private fun find(root: AccessibilityNodeInfo, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (root.isVisibleToUser && predicate(root)) return root
        for (index in 0 until root.childCount) {
            root.getChild(index)?.let { find(it, predicate)?.let { found -> return found } }
        }
        return null
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.rootInActiveWindow?.let { find(it, predicate) }
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
