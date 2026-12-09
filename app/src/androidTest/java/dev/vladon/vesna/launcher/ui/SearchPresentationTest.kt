package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Application
import android.app.SearchManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.platform.SearchPackageTimeReader
import dev.vladon.vesna.launcher.platform.SearchPackageTimes
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.EXTRA_DRAWER_FOLDER_ID
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.withFolderApp
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchPresentationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixturePrefix = "search-presentation-${UUID.randomUUID()}"
    private val fixtureNames = ConcurrentHashMap.newKeySet<String>()
    private val fixtureContext = isolated(context)
    private val rawPrefs = fixtureContext.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val preferences = LauncherSearchPreferences(fixtureContext) { false }
    private lateinit var directory: File
    private var scenario: ActivityScenario<SettingsActivity>? = null
    private lateinit var drawer: DrawerView
    private lateinit var root: FrameLayout
    private lateinit var backdrop: View
    private val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
    private val launches = mutableListOf<AppKey>()
    private var backdropClicks = 0
    private val interceptFolderPicker = AtomicBoolean(false)
    private val folderPickerIntent = AtomicReference<Intent?>(null)

    private fun isolated(base: Context): Context = object : ContextWrapper(base) {
        private var inflater: LayoutInflater? = null
        override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
            inflater ?: LayoutInflater.from(base).cloneInContext(this).also { inflater = it }
        } else base.getSystemService(name)

        override fun startActivity(intent: Intent) {
            if (interceptFolderPicker.get() && intent.hasExtra(EXTRA_DRAWER_FOLDER_ID)) {
                folderPickerIntent.set(Intent(intent))
            } else {
                super.startActivity(intent)
            }
        }

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val fixture = "$fixturePrefix-$name"
            fixtureNames.add(fixture)
            return base.getSharedPreferences(fixture, mode)
        }
    }

    @Before
    fun setUp() {
        directory = File(context.cacheDir, "search-presentation-${UUID.randomUUID()}")
        check(directory.mkdirs())
    }

    @After
    fun tearDown() {
        try {
            scenario?.onActivity { if (::drawer.isInitialized) drawer.close() }
        } finally {
            try {
                scenario?.close()
            } finally {
                scenario = null
                fixtureNames.forEach { context.deleteSharedPreferences(it) }
                directory.deleteRecursively()
            }
        }
    }

    @Test
    fun preferencesPersistWithNovaDefaultsWithoutChangingDrawerSettings() {
        rawPrefs.edit().putBoolean("drawer_keyboard_on_open", true).commit()
        val other = rawPrefs.getBoolean("drawer_keyboard_on_open", false)
        assertEquals(LauncherSearchMode.IMMERSIVE, preferences.mode)
        assertTrue(preferences.limitAppsToOneRow)
        assertTrue(preferences.microresultsEnabled)
        assertTrue(preferences.shortcutsEnabled)
        assertTrue(preferences.privateKeyboard)
        assertFalse(preferences.foldersEnabled)
        preferences.mode = LauncherSearchMode.WINDOW
        preferences.limitAppsToOneRow = false
        preferences.microresultsEnabled = false
        preferences.shortcutsEnabled = false
        preferences.privateKeyboard = false
        preferences.foldersEnabled = true
        val reopened = LauncherSearchPreferences(fixtureContext)
        assertEquals(LauncherSearchMode.WINDOW, reopened.mode)
        assertFalse(reopened.limitAppsToOneRow)
        assertFalse(reopened.microresultsEnabled)
        assertFalse(reopened.shortcutsEnabled)
        assertFalse(reopened.privateKeyboard)
        assertTrue(reopened.foldersEnabled)
        assertEquals(other, rawPrefs.getBoolean("drawer_keyboard_on_open", false))
    }

    @Test
    fun folderSearchMigrationPreservesExistingInstallsAndNeverOverridesAChoice() {
        rawPrefs.edit().remove("launcher_search_folders_enabled").commit()
        assertFalse(LauncherSearchPreferences(fixtureContext) { false }.foldersEnabled)
        assertFalse(LauncherSearchPreferences(fixtureContext) { true }.foldersEnabled)

        rawPrefs.edit().remove("launcher_search_folders_enabled").commit()
        val migrated = LauncherSearchPreferences(fixtureContext) { true }
        assertTrue(migrated.foldersEnabled)
        assertTrue(LauncherSearchPreferences(fixtureContext) { false }.foldersEnabled)
        migrated.foldersEnabled = false
        assertFalse(LauncherSearchPreferences(fixtureContext) { true }.foldersEnabled)
    }

    @Test
    fun tabPlacementRemainsVisibleAboveImeInBothSearchPresentations() {
        preferences.shortcutsEnabled = false
        preferences.microresultsEnabled = false
        createDrawer(listOf(app("tool", "Tool")))
        onDrawer { view ->
            view.layoutDirection = View.LAYOUT_DIRECTION_RTL
            view.layoutParams = view.layoutParams.apply { height = dp(340) }
        }
        for (mode in LauncherSearchMode.entries) {
            preferences.mode = mode
            onDrawer { view ->
                view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).apply {
                    setText("Tool")
                    clearFocus()
                }
                view.applyContentInsets(Insets.of(dp(4), dp(12), dp(4), dp(100)))
            }
            for (placement in listOf(DrawerTabBarPlacement.TOP, DrawerTabBarPlacement.BOTTOM)) {
                onDrawer { it.tabBarPlacement = placement }
                assertTrue("Tabs overlap search or the IME in $mode / $placement", until {
                    var valid = false
                    onDrawer { view ->
                        val content = view.findViewById<View>(R.id.drawer_content)
                        val tabs = view.findViewById<View>(R.id.drawer_tabs_scroller)
                        val apps = view.findViewById<View>(R.id.drawer_tab_apps)
                        val search = view.findViewById<View>(R.id.drawer_search)
                        val results = view.findViewById<View>(R.id.drawer_grid_scroll).parent as View
                        valid = tabs.isShown && apps.isShown && search.isShown &&
                            tabs.layoutDirection == View.LAYOUT_DIRECTION_RTL &&
                            apps.height >= dp(48) && search.height >= dp(48) &&
                            content.top + tabs.bottom <= view.height - dp(100) &&
                            (if (placement == DrawerTabBarPlacement.TOP) tabs.bottom <= results.top else tabs.top >= results.bottom)
                    }
                    valid
                })
            }
        }
    }

    @Test
    fun windowIsInsetAboveLiveBackdropAndOutsideTapDoesNotReachHome() {
        preferences.mode = LauncherSearchMode.WINDOW
        createDrawer(listOf(app("tool", "Tool")))
        onDrawer { view ->
            var openedAsWindow = false
            view.onOpenedChanged = { if (it) openedAsWindow = view.isSearchOpen && view.isWindowSearchOpen }
            view.applyContentInsets(Insets.of(dp(4), dp(24), dp(4), 0))
            view.openSearch()
            assertTrue(openedAsWindow)
            assertTrue(view.findViewById<EditText>(R.id.drawer_search).hasFocus())
        }
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                val panel = view.findViewById<View>(R.id.drawer_content)
                ready = panel.width > 0 && panel.left > 0 && panel.top >= dp(24) && panel.right < view.width && panel.bottom < view.height
            }
            ready
        })
        val frameDrawn = CountDownLatch(1)
        var screenX = 0f
        var screenY = 0f
        onDrawer { view ->
            val panel = view.findViewById<View>(R.id.drawer_content)
            assertNull(view.background)
            assertTrue(panel.background is GradientDrawable)
            assertTrue(backdrop.isShown)
            val panelBounds = Rect().apply { panel.getDrawingRect(this); root.offsetDescendantRectToMyCoords(panel, this) }
            val backdropBounds = visibleBackdropBounds()
            val point = pointOutsidePanel(backdropBounds, panelBounds)
            assertTrue(backdropBounds.contains(point.x.toInt(), point.y.toInt()))
            assertFalse(panelBounds.contains(point.x.toInt(), point.y.toInt()))
            val location = IntArray(2)
            root.getLocationOnScreen(location)
            screenX = location[0] + point.x
            screenY = location[1] + point.y
            assertTrue("The outside gesture must be consumed", tap(root, point.x, point.y))
            assertFalse(view.isOpen)
            assertFalse(view.isSearchOpen)
            assertEquals(View.GONE, view.visibility)
            assertEquals(0, backdropClicks)
            val observer = root.viewTreeObserver
            observer.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                private var posted = false
                override fun onDraw() {
                    if (!posted && view.visibility == View.GONE) {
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
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        onDrawer { view ->
            assertEquals(View.GONE, view.visibility)
            assertEquals("The dismiss gesture must not post a backdrop click", 0, backdropClicks)
            assertTrue(backdrop.isShown)
            val location = IntArray(2)
            root.getLocationOnScreen(location)
            val x = screenX - location[0]
            val y = screenY - location[1]
            assertTrue("The same screen point must still be inside the visible backdrop", visibleBackdropBounds().contains(x.toInt(), y.toInt()))
            assertTrue("The next gesture must reach the backdrop", tap(root, x, y))
        }
        assertTrue("The backdrop click must be delivered", until {
            var count = 0
            onDrawer { count = backdropClicks }
            count > 0
        })
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        onDrawer { assertEquals(1, backdropClicks) }
    }

    @Test
    fun wrappedActivitySearchShowsAndDismissesTheRealIme() {
        preferences.mode = LauncherSearchMode.WINDOW
        createDrawer(emptyList())
        onDrawer { view ->
            view.openSearch()
            assertTrue(view.findViewById<EditText>(R.id.drawer_search).hasFocus())
        }
        fun imeVisible(): Boolean {
            var visible = false
            onDrawer { view -> visible = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
            return visible
        }
        assertTrue("Search in the wrapped activity must show the real IME", until(::imeVisible))
        onDrawer { it.close() }
        assertTrue("Closing search must dismiss the IME", until { !imeVisible() })
    }

    @Test
    fun cyclicContextDoesNotBlockSearchInputOrTheUiThread() {
        preferences.mode = LauncherSearchMode.WINDOW
        createDrawer(emptyList())
        val progressed = AtomicBoolean(false)
        requireNotNull(scenario).onActivity { activity ->
            root.removeView(drawer)
            val cyclic = object : ContextWrapper(isolated(activity)) {
                override fun getBaseContext(): Context = this
            }
            drawer = DrawerView(cyclic).apply {
                id = R.id.drawer
                groupsStore = DrawerGroupsStore(File(directory, "groups.json"))
                profileAccessProvider = { access.get() }
            }
            root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
            drawer.submitApps(emptyList())
            drawer.openSearch()
            drawer.post { progressed.set(true) }
        }
        assertTrue("A cyclic wrapper must not block the UI thread", until { progressed.get() })
        onDrawer { view ->
            typeKey(view, KeyEvent.KEYCODE_A)
            assertEquals("a", view.findViewById<EditText>(R.id.drawer_search).text.toString())
        }
    }

    @Test
    fun immersiveAndKeyboardDrawerRemainFullSurfaceAndWindowReflowsAboveIme() {
        createDrawer(listOf(app("tool", "Tool")))
        val presentations = mutableListOf<Pair<Boolean, Boolean>>()
        onDrawer { view ->
            view.onSearchPresentationChanged = { presentations.add(it to view.isSearchOpen) }
            view.openSearch()
            assertTrue(view.isSearchOpen)
            assertFalse(view.isWindowSearchOpen)
            assertTrue(view.background is ColorDrawable)
            view.close()
            view.keyboardOnOpen = true
            view.open()
            assertFalse(view.isSearchOpen)
            assertTrue(view.findViewById<EditText>(R.id.drawer_search).hasFocus())
            assertTrue(view.background is ColorDrawable)
            view.close()
            preferences.mode = LauncherSearchMode.WINDOW
            view.layoutDirection = View.LAYOUT_DIRECTION_RTL
            view.openSearch()
            view.layoutParams = view.layoutParams.apply { width = dp(320); height = dp(220) }
            view.applyContentInsets(Insets.of(dp(8), dp(12), dp(8), dp(80)))
        }
        assertTrue(until {
            var fits = false
            onDrawer { view ->
                val panel = view.findViewById<View>(R.id.drawer_content)
                val search = view.findViewById<EditText>(R.id.drawer_search)
                fits = panel.width > 0 && panel.bottom <= view.height - dp(80) && search.height >= dp(48)
            }
            fits
        })
        onDrawer { view ->
            val search = view.findViewById<View>(R.id.drawer_search)
            val close = view.findViewById<View>(R.id.drawer_close)
            val searchBounds = Rect().also { search.getDrawingRect(it); view.offsetDescendantRectToMyCoords(search, it) }
            val closeBounds = Rect().also { close.getDrawingRect(it); view.offsetDescendantRectToMyCoords(close, it) }
            assertTrue(close.width >= dp(48) && close.height >= dp(48))
            assertFalse(Rect.intersects(searchBounds, closeBounds))
            view.open(showKeyboard = false)
            assertFalse(view.isSearchOpen)
            assertFalse(view.isWindowSearchOpen)
            assertTrue(view.background is ColorDrawable)
            assertEquals(listOf(false to true, false to false, true to true, false to false), presentations)
        }
    }

    @Test
    fun realFolderSearchTracksToggleProfilesAndRecreationInBothModes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            val personal = app("folder-personal", "Personal member")
            val work = LauncherApp(AppKey("fixture.folder-work", "Main", 11L), "Work member")
            val hidden = app("folder-hidden", "Hidden member")
            val apps = listOf(personal, work, hidden)
            val query = "  CAFE notes  "
            val title = "Café   Notes"
            val description = context.getString(R.string.drawer_folder_accessibility, title)

            fun member(label: String): AccessibilityNodeInfo? {
                if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                    if (node.isVisibleToUser && node.contentDescription?.toString() == label) return node
                    for (i in 0 until node.childCount) node.getChild(i)?.let { find(it)?.let { found -> return found } }
                    return null
                }
                return automation.rootInActiveWindow?.let(::find)
            }
            fun action(label: String): AccessibilityNodeInfo? {
                if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                    if (node.isVisibleToUser && node.isEnabled && node.isClickable && node.text?.toString() == label) return node
                    for (i in 0 until node.childCount) node.getChild(i)?.let { find(it)?.let { found -> return found } }
                    return null
                }
                return automation.rootInActiveWindow?.let(::find)
            }
            fun openActions() {
                assertTrue(until {
                    member(context.getString(R.string.folder_options))?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertTrue(until {
                    action(context.getString(R.string.folder_action_select_apps)) != null &&
                        action(context.getString(R.string.folder_action_sort)) != null
                })
            }
            fun folderVisible(): Boolean {
                var found = false
                onDrawer { found = it.findVisible(description) != null }
                return found
            }
            fun clickFolder() {
                onDrawer { assertTrue(requireNotNull(it.findVisible(description)).performClick()) }
                assertTrue("The real personal member did not open", until { member(personal.accessibilityLabel) != null })
            }

            fun popupBounds(): Rect? {
                val node = member(personal.accessibilityLabel) ?: return null
                val window = node.window ?: automation.windows.firstOrNull { it.id == node.windowId } ?: return null
                return Rect().also { window.getBoundsInScreen(it) }.takeUnless { it.isEmpty }
            }
            fun displayFrame(): Rect {
                val frame = Rect()
                onDrawer { it.getWindowVisibleDisplayFrame(frame) }
                return frame
            }
            fun assertAnchored() {
                assertTrue("IME did not hide", until {
                    var hidden = false
                    onDrawer { view ->
                        hidden = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == false
                    }
                    hidden
                })
                assertTrue("Folder popup is not anchored to its artwork", until {
                    val popup = popupBounds() ?: return@until false
                    val frame = displayFrame()
                    val artwork = Rect()
                    onDrawer { view ->
                        val tile = view.findVisible(description) ?: return@onDrawer
                        val icon = tile.findViewById<View>(R.id.app_icon) ?: return@onDrawer
                        if (!icon.isShown || icon.width <= 0 || icon.height <= 0) return@onDrawer
                        val location = IntArray(2)
                        icon.getLocationOnScreen(location)
                        artwork.set(location[0], location[1], location[0] + icon.width, location[1] + icon.height)
                    }
                    !popup.isEmpty && !artwork.isEmpty && frame.contains(popup) && Rect.intersects(popup, artwork)
                })
            }

            for (mode in LauncherSearchMode.entries) {
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
                preferences.mode = mode
                preferences.shortcutsEnabled = false
                preferences.microresultsEnabled = false
                preferences.foldersEnabled = false
                val folder = DrawerFolder(id = "folder:search-${mode.name}", title = title,
                    includedApps = listOf(work.key, hidden.key, personal.key))
                val tab = DrawerTab(id = "tab:search-${mode.name}", title = "Folder results", keepAppsInMain = true, folderIds = listOf(folder.id))
                createDrawer(apps)
                onDrawer { view ->
                    view.layoutDirection = if (mode == LauncherSearchMode.WINDOW) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    view.submitApps(apps, setOf(hidden.key))
                    view.workProfileUserSerial = work.key.userSerial
                    view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    view.groupsStore.update { it.addingFolder(folder).addingTab(tab) }
                    view.open(showKeyboard = false)
                }
                assertTrue("Custom tab did not appear", until {
                    var found = false
                    onDrawer { view ->
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        found = (0 until bar.childCount).any { bar.getChildAt(it).let { child -> child.tag == tab.id && child.isShown } }
                    }
                    found
                })
                onDrawer { view ->
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    val customTab = (0 until bar.childCount).map { bar.getChildAt(it) }.first { it.tag == tab.id && it.isShown }
                    assertTrue(customTab.performClick())
                    assertTrue(customTab.isSelected)
                }
                assertTrue("Blank drawer browsing lost the folder", until { folderVisible() })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText(query) }
                assertTrue("Disabled folder search still returned a folder", until { !folderVisible() })
                onDrawer { view ->
                    preferences.foldersEnabled = true
                    view.refreshSurfaceStyle()
                }
                assertTrue("Normalized drawer query missed the folder", until { folderVisible() })
                onDrawer { view ->
                    val stale = requireNotNull(view.findVisible(description))
                    preferences.foldersEnabled = false
                    stale.performClick()
                }
                assertNull("A stale result opened after disabling folder search", member(personal.accessibilityLabel))
                onDrawer { view ->
                    view.refreshSurfaceStyle()
                    view.findViewById<EditText>(R.id.drawer_search).setText("")
                }
                assertTrue("Disabling search must not hide folders while browsing", until { folderVisible() })
                onDrawer { view ->
                    view.openSearch()
                    view.findViewById<EditText>(R.id.drawer_search).setText(query)
                    preferences.foldersEnabled = true
                    view.refreshSurfaceStyle()
                }
                assertTrue("Missing result in $mode", until {
                    var ready = false
                    onDrawer { ready = setOf(0L, 11L).all { serial -> serial in it.eligibleProfileSerials } }
                    ready && folderVisible()
                })
                clickFolder()
                assertAnchored()
                openActions()
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("Back should close only the actions menu", until {
                    action(context.getString(R.string.folder_action_sort)) == null && member(personal.accessibilityLabel) != null
                })
                val folderBounds = requireNotNull(popupBounds())
                openActions()
                val sortNode = requireNotNull(action(context.getString(R.string.folder_action_sort)))
                val menuWindow = sortNode.window ?: automation.windows.first { it.id == sortNode.windowId }
                val menuBounds = Rect().also { menuWindow.getBoundsInScreen(it) }
                val outsideX = if (mode == LauncherSearchMode.WINDOW) folderBounds.right - dp(12) else folderBounds.left + dp(12)
                val outsideY = folderBounds.bottom - dp(24)
                assertFalse(menuBounds.contains(outsideX, outsideY))
                val outsideDown = SystemClock.uptimeMillis()
                for (eventAction in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(outsideDown, SystemClock.uptimeMillis(), eventAction, outsideX.toFloat(), outsideY.toFloat(), 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
                }
                assertTrue("Outside tap should close only the actions menu", until {
                    action(context.getString(R.string.folder_action_sort)) == null && member(personal.accessibilityLabel) != null
                })
                openActions()
                interceptFolderPicker.set(true)
                assertTrue(requireNotNull(action(context.getString(R.string.folder_action_select_apps)))
                    .performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { folderPickerIntent.get() != null })
                val picker = requireNotNull(folderPickerIntent.getAndSet(null))
                interceptFolderPicker.set(false)
                assertEquals(SettingsActivity::class.java.name, picker.component?.className)
                assertEquals("vesna://settings/app-drawer/groups", picker.dataString)
                assertEquals(folder.id, picker.getStringExtra(EXTRA_DRAWER_FOLDER_ID))
                assertTrue(until { member(personal.accessibilityLabel) != null })
                onDrawer { view ->
                    view.groupsStore.update { it.withFolderApp(folder.id, personal.key, false) }
                }
                assertTrue("Picker removal did not update the open folder", until {
                    member(personal.accessibilityLabel) == null && member(work.accessibilityLabel) != null
                })
                onDrawer { view ->
                    view.groupsStore.update { it.withFolderApp(folder.id, personal.key, true) }
                }
                assertTrue("Picker restoration did not update the open folder", until {
                    member(personal.accessibilityLabel) != null
                })
                openActions()
                assertTrue(requireNotNull(action(context.getString(R.string.folder_action_sort)))
                    .performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Sort did not persist while keeping the folder open", until {
                    var order: List<AppKey>? = null
                    onDrawer { order = it.groupsStore.state.value.folders.firstOrNull { saved -> saved.id == folder.id }?.memberOrder }
                    order == listOf(personal.key, hidden.key, work.key) && member(personal.accessibilityLabel) != null
                })
                onDrawer {
                    assertEquals(listOf(work.key, hidden.key, personal.key),
                        it.groupsStore.state.value.folders.single { saved -> saved.id == folder.id }.includedApps)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("Back did not dismiss only the folder", until {
                    member(personal.accessibilityLabel) == null && folderVisible()
                })
                clickFolder()
                assertAnchored()
                var popup: Rect? = null
                assertTrue("Folder popup bounds did not become available", until {
                    popup = popupBounds()
                    popup != null
                })
                val point = pointOutsidePanel(displayFrame(), requireNotNull(popup))
                val downTime = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
                }
                assertTrue("Outside tap did not dismiss only the folder", until {
                    member(personal.accessibilityLabel) == null && folderVisible()
                })
                clickFolder()
                assertTrue(until { member(work.accessibilityLabel) != null })
                assertNull("Hidden members must not appear", member(hidden.accessibilityLabel))
                assertTrue(requireNotNull(member(personal.accessibilityLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    var launched = false
                    onDrawer { launched = launches == listOf(personal.key) }
                    launched
                })
                onDrawer { launches.clear() }
                assertTrue(until { folderVisible() })
                clickFolder()
                val stalePersonal = requireNotNull(member(personal.accessibilityLabel))
                onDrawer { view ->
                    view.groupsStore.update { groups -> groups.copy(folders = groups.folders.map { existing -> if (existing.id == folder.id) existing.copy(includedApps = apps.map { app -> app.key }.filterNot { key -> key == personal.key }) else existing }) }
                }
                stalePersonal.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertTrue("Removed member remained visible", until {
                    member(personal.accessibilityLabel) == null && member(work.accessibilityLabel) != null
                })
                onDrawer { assertTrue("A removed member launched", launches.isEmpty()) }
                onDrawer { view ->
                    view.groupsStore.update { groups -> groups.copy(folders = groups.folders.map { existing -> if (existing.id == folder.id) existing.copy(includedApps = apps.map { app -> app.key }) else existing }) }
                }
                assertTrue("Restored member did not return", until { member(personal.accessibilityLabel) != null })

                openActions()
                val staleLockedSort = requireNotNull(action(context.getString(R.string.folder_action_sort)))
                var beforeLock: List<AppKey>? = null
                onDrawer { beforeLock = it.groupsStore.state.value.folders.firstOrNull { saved -> saved.id == folder.id }?.memberOrder }
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), emptySet(), 0L))
                onDrawer { it.profileAccessProvider = { access.get() } }
                staleLockedSort.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertTrue("Locked work member remained visible", until {
                    member(personal.accessibilityLabel) != null && member(work.accessibilityLabel) == null &&
                        action(context.getString(R.string.folder_action_sort)) == null
                })
                onDrawer {
                    assertEquals(beforeLock, it.groupsStore.state.value.folders.firstOrNull { saved -> saved.id == folder.id }?.memberOrder)
                }
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
                onDrawer { it.profileAccessProvider = { access.get() } }
                assertTrue("Paused work member remained visible", until {
                    member(personal.accessibilityLabel) != null && member(work.accessibilityLabel) == null
                })
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
                onDrawer { it.profileAccessProvider = { access.get() } }
                assertTrue("Resumed work member did not return", until { member(work.accessibilityLabel) != null })
                assertAnchored()
                openActions()

                val saved = Bundle()
                onDrawer { it.saveResultViewport(saved) }
                val application = context.applicationContext as Application
                var recreated: SettingsActivity? = null
                val callbacks = object : Application.ActivityLifecycleCallbacks {
                    override fun onActivityCreated(activity: Activity, state: Bundle?) {
                        if (activity is SettingsActivity && state != null && activity.intent.getStringExtra(FIXTURE_TOKEN) == fixturePrefix) {
                            recreated = activity
                        }
                    }
                    override fun onActivityStarted(activity: Activity) {
                        val target = recreated
                        if (target != null && activity === target) {
                            attachDrawer(target, apps)
                            drawer.layoutDirection = if (mode == LauncherSearchMode.WINDOW) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                            drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                            drawer.submitApps(apps, setOf(hidden.key))
                            drawer.workProfileUserSerial = work.key.userSerial
                            drawer.open(showKeyboard = false)
                            recreated = null
                        }
                    }
                    override fun onActivityResumed(activity: Activity) = Unit
                    override fun onActivityPaused(activity: Activity) = Unit
                    override fun onActivityStopped(activity: Activity) = Unit
                    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                    override fun onActivityDestroyed(activity: Activity) = Unit
                }
                application.registerActivityLifecycleCallbacks(callbacks)
                try {
                    requireNotNull(scenario).recreate()
            } finally {
                application.unregisterActivityLifecycleCallbacks(callbacks)
            }
            assertTrue("Query was not restored", until {
                var restored = false
                onDrawer { restored = it.findViewById<EditText>(R.id.drawer_search).text.toString() == query }
                restored
            })
            onDrawer { view ->
                view.restoreResults(saved, focusedApp = null)
                assertTrue(view.isSearchOpen)
                assertEquals(mode == LauncherSearchMode.WINDOW, view.isWindowSearchOpen)
                val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                assertTrue((0 until bar.childCount).any { bar.getChildAt(it).let { child -> child.tag == tab.id && child.isSelected } })
            }
            assertTrue("Folder members did not survive recreation in $mode", until {
                member(personal.accessibilityLabel) != null && member(work.accessibilityLabel) != null &&
                    action(context.getString(R.string.folder_action_sort)) == null
            })
            assertAnchored()
            onDrawer { view ->
                preferences.foldersEnabled = false
                view.refreshSurfaceStyle()
            }
            assertTrue("Disabling the setting did not close the search folder", until {
                member(personal.accessibilityLabel) == null && !folderVisible()
            })
            onDrawer { view ->
                preferences.foldersEnabled = true
                view.refreshSurfaceStyle()
            }
            assertTrue(until { folderVisible() })
            clickFolder()
            val staleMember = requireNotNull(member(personal.accessibilityLabel))
            openActions()
            val staleSort = requireNotNull(action(context.getString(R.string.folder_action_sort)))
            onDrawer { it.groupsStore.removeFolder(folder.id) }
            staleSort.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            staleMember.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            assertTrue("Removed folder stayed open", until {
                member(personal.accessibilityLabel) == null && !folderVisible() &&
                    action(context.getString(R.string.folder_action_sort)) == null
            })
            onDrawer { assertTrue("A removed folder launched a stale member", launches.isEmpty()) }
            requireNotNull(scenario).close()
            scenario = null
        }
        } finally {
            interceptFolderPicker.set(false)
            serviceInfo.flags = originalFlags
            automation.serviceInfo = serviceInfo
        }
    }

    @Test
    fun oneRowReflowsAndEnterNeverLaunchesAnUndisplayedSecondMatch() {
        preferences.foldersEnabled = true
        preferences.shortcutsEnabled = false
        preferences.mode = LauncherSearchMode.WINDOW
        val apps = listOf(app("one", "Tool one"), app("two", "Tool two"), app("three", "Tool three"))
        createDrawer(apps)
        onDrawer { view ->
            view.layoutParams = view.layoutParams.apply { width = dp(120) }
            view.openSearch()
        }
        assertTrue("The search field must be laid out before receiving key events", until {
            var ready = false
            onDrawer { view ->
                val search = view.findViewById<EditText>(R.id.drawer_search)
                ready = view.isAttachedToWindow && view.width == dp(120) &&
                    search.isShown && search.width > 0 && search.height > 0
            }
            ready
        })
        onDrawer { view ->
            val search = view.findViewById<EditText>(R.id.drawer_search)
            assertTrue(search.hasFocus())
            listOf(KeyEvent.KEYCODE_T, KeyEvent.KEYCODE_O, KeyEvent.KEYCODE_O, KeyEvent.KEYCODE_L).forEach { typeKey(view, it) }
            assertEquals("tool", search.text.toString())
            assertEquals(4, search.selectionStart)
            assertEquals(4, search.selectionEnd)
            search.setSelection(2)
            typeKey(view, KeyEvent.KEYCODE_O)
            assertEquals("toool", search.text.toString())
            typeKey(view, KeyEvent.KEYCODE_DEL)
            assertEquals("tool", search.text.toString())
            assertEquals(2, search.selectionStart)
            assertEquals(2, search.selectionEnd)
            assertTrue(search.hasFocus())
        }
        assertVisibleKeys(listOf(apps[0].key))
        onDrawer { view ->
            assertTrue(view.findViewById<EditText>(R.id.drawer_search).hasFocus())
            typeEnter(view)
            assertTrue("A second matching app is hidden by the row limit", launches.isEmpty())
        }
        onDrawer { view ->
            view.groupsStore.update { it.addingFolder(DrawerFolder(id = "folder:toolbox", title = "Toolbox", includedApps = apps.map { app -> app.key })) }
        }
        assertTrue(until {
            var folder: View? = null
            onDrawer { view -> folder = view.findVisible(context.getString(R.string.drawer_folder_accessibility, "Toolbox")) }
            folder != null
        })
        onDrawer { view ->
            preferences.limitAppsToOneRow = false
            view.refreshSurfaceStyle()
        }
        assertVisibleKeys(listOf(apps[0].key, apps[2].key, apps[1].key))
        onDrawer { view ->
            view.findViewById<EditText>(R.id.drawer_search).setText("tool two")
            typeEnter(view)
            assertEquals(listOf(apps[1].key), launches)
            val close = view.findViewById<View>(R.id.drawer_close)
            assertEquals(context.getString(R.string.drawer_clear_search), close.contentDescription.toString())
            assertFalse(view.findViewById<View>(R.id.drawer_clear_search).isShown)
            assertTrue(close.performClick())
            assertTrue(view.isOpen)
            assertEquals("", view.findViewById<EditText>(R.id.drawer_search).text.toString())
            assertEquals(context.getString(R.string.drawer_close), close.contentDescription.toString())
            assertTrue(close.performClick())
            assertFalse(view.isOpen)
            view.open(showKeyboard = false)
            view.findViewById<EditText>(R.id.drawer_search).setText("tool")
        }
        assertVisibleKeys(listOf(apps[0].key, apps[2].key, apps[1].key))
    }

    @Test
    fun searchHistoryTabsUseRealRanksAndRespectProfileAndHiddenApps() {
        preferences.mode = LauncherSearchMode.WINDOW
        preferences.limitAppsToOneRow = false
        val personal = app("shared", "Personal shared")
        val work = LauncherApp(personal.key.copy(userSerial = 11L), "Work shared")
        val other = app("other", "Other")
        val hidden = app("hidden", "Hidden")
        val workOnly = LauncherApp(AppKey("fixture.workonly", "Main", 11L), "Work only")
        val apps = listOf(personal, work, other, hidden, workOnly)
        val lookups = ConcurrentLinkedQueue<String>()
        val usage = AtomicReference(mapOf(
            personal.key to SearchUsage(5, 1), work.key to SearchUsage(4, 4),
            other.key to SearchUsage(3, 3), workOnly.key to SearchUsage(2, 2), hidden.key to SearchUsage(99, 99),
        ))
        createDrawer(apps)
        onDrawer { view ->
            view.historyUsageProvider = { usage.get() }
            view.searchTimeReader = SearchPackageTimeReader({ 0L }, { name ->
                lookups.add(name)
                if (name == other.packageName) SearchPackageTimes(100, 100) else SearchPackageTimes(20, 20)
            })
            view.submitApps(apps, setOf(hidden.key))
            view.showFrequentApps = false
            view.openSearch()
        }
        assertVisibleKeys(listOf(personal.key, work.key, other.key, workOnly.key))
        onDrawer { view ->
            for (id in intArrayOf(R.id.drawer_search_frequent, R.id.drawer_search_recent, R.id.drawer_search_new_updated)) {
                val tab = view.findViewById<View>(id)
                assertTrue(tab.width >= dp(48) && tab.height >= dp(48))
            }
        }
        assertFalse(lookups.contains(hidden.packageName))
        assertFalse(lookups.contains(workOnly.packageName))
        onDrawer { it.findViewById<View>(R.id.drawer_search_recent).performClick() }
        assertVisibleKeys(listOf(work.key, other.key, workOnly.key, personal.key))
        onDrawer { view ->
            val tab = view.findViewById<View>(R.id.drawer_search_new_updated)
            tab.performClick()
            val node = tab.createAccessibilityNodeInfo()
            assertEquals("android.app.ActionBar\$Tab", node.className.toString())
            assertTrue(node.isSelected)
            assertTrue(node.isClickable)
            node.recycle()
        }
        assertVisibleKeys(listOf(other.key, personal.key, work.key))
        access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
        onDrawer { it.profileAccessProvider = { access.get() } }
        assertVisibleKeys(listOf(other.key, personal.key))
        access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
        onDrawer { it.profileAccessProvider = { access.get() } }
        assertVisibleKeys(listOf(other.key, personal.key, work.key))
        usage.set(mapOf(personal.key to SearchUsage(1, 1), other.key to SearchUsage(9, 2)))
        onDrawer { view ->
            view.findViewById<View>(R.id.drawer_search_frequent).performClick()
            view.close()
            view.openSearch()
        }
        assertVisibleKeys(listOf(other.key, personal.key))
    }

    @Test
    fun searchHistoryIncludesOnlyEligibleNestedDescendants() {
        preferences.mode = LauncherSearchMode.WINDOW
        preferences.limitAppsToOneRow = false
        val personal = app("nested-history", "Nested history")
        val work = LauncherApp(personal.key.copy(userSerial = 11L), "Nested history work")
        val hidden = app("nested-history-hidden", "Hidden nested history")
        val outside = app("nested-history-outside", "Outside history")
        val child = DrawerFolder(id = "history:child", title = "Child", includedApps = listOf(personal.key, work.key, hidden.key))
        val parent = DrawerFolder(id = "history:parent", title = "Parent", folderIds = listOf(child.id))
        val tab = DrawerTab(id = "history:tab", title = "Nested history tab", folderIds = listOf(parent.id))
        createDrawer(listOf(personal, work, hidden, outside))
        onDrawer { view ->
            view.historyUsageProvider = { mapOf(personal.key to SearchUsage(5, 5), work.key to SearchUsage(4, 4), hidden.key to SearchUsage(99, 99), outside.key to SearchUsage(3, 3)) }
            view.searchTimeReader = SearchPackageTimeReader({ 0L }, { SearchPackageTimes(20, 20) })
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.groupsStore.update { it.addingFolder(child).addingFolder(parent).addingTab(tab) }
            view.submitApps(listOf(personal, work, hidden, outside), setOf(hidden.key))
            view.open(showKeyboard = false)
        }
        assertTrue(until {
            var found = false
            onDrawer { view ->
                val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                found = (0 until bar.childCount).any { bar.getChildAt(it).tag == tab.id && bar.getChildAt(it).isShown }
            }
            found
        })
        onDrawer { view ->
            val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
            assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == tab.id }.performClick())
            view.openSearch()
        }
        assertVisibleKeys(listOf(personal.key, work.key))
        access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
        onDrawer { it.profileAccessProvider = { access.get() } }
        assertVisibleKeys(listOf(personal.key))
        onDrawer { view ->
            view.groupsStore.update { groups ->
                groups.copy(folders = groups.folders.map { if (it.id == parent.id) it.copy(folderIds = emptyList()) else it })
            }
        }
        assertVisibleKeys(emptyList())
    }

    @Test
    fun staleHistoryMetadataCannotRestoreAQuietProfile() {
        preferences.mode = LauncherSearchMode.WINDOW
        preferences.limitAppsToOneRow = false
        val personal = app("shared", "Personal shared")
        val work = LauncherApp(personal.key.copy(userSerial = 11L), "Work shared")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        createDrawer(listOf(personal, work))
        try {
            onDrawer { view ->
                view.historyUsageProvider = { mapOf(personal.key to SearchUsage(1, 1), work.key to SearchUsage(2, 2)) }
                view.searchTimeReader = SearchPackageTimeReader({ 0L }, {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    SearchPackageTimes(10, 10)
                })
                view.openSearch()
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
            onDrawer { it.profileAccessProvider = { access.get() } }
        } finally {
            release.countDown()
        }
        assertVisibleKeys(listOf(personal.key))
        onDrawer { view ->
            assertFalse(view.visibleApps.any { it.key.userSerial == 11L })
            assertTrue(launches.isEmpty())
        }
    }

    @Test
    fun drawerSearchBarOverrideKeepsWindowAndImmersiveSearchDistinct() {
        createDrawer(emptyList())
        onDrawer { view ->
            val styles = SurfaceStylePreferences(view.context)
            val darkBlue = Color.rgb(0, 0, 64)
            styles.set(StyleSurface.DRAWER, StyleColorRole.SURFACE, Color.WHITE)
            styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, darkBlue)
            styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, darkBlue)
            styles.setMinimumTextContrast(StyleSurface.DRAWER_SEARCH, 70)
        }
        for (mode in LauncherSearchMode.entries) {
            preferences.mode = mode
            onDrawer { view ->
                view.openSearch()
                val search = view.findViewById<EditText>(R.id.drawer_search)
                search.setText("search query")
                view.refreshSurfaceStyle()
                val bar = view.findViewById<View>(R.id.drawer_search_bar)
                val fill = (bar.background.current as GradientDrawable).color!!.defaultColor
                assertEquals(Color.rgb(0, 0, 64), fill)
                assertTrue(ColorUtils.calculateContrast(search.currentTextColor, fill) >= 7.0)
                assertTrue(ColorUtils.calculateContrast(search.currentHintTextColor, fill) >= 7.0)
                assertEquals("search query", search.text.toString())
                assertTrue(search.hasFocus())
                assertTrue(view.isSearchOpen)
                assertEquals(mode == LauncherSearchMode.WINDOW, view.isWindowSearchOpen)
                if (mode == LauncherSearchMode.WINDOW) {
                    val content = view.findViewById<View>(R.id.drawer_content)
                    assertEquals(Color.WHITE, (content.background as GradientDrawable).color!!.defaultColor)
                }
                view.open(showKeyboard = false)
                assertFalse(view.isSearchOpen)
                assertFalse(view.isWindowSearchOpen)
                assertEquals(Color.rgb(0, 0, 64), (bar.background.current as GradientDrawable).color!!.defaultColor)
                view.close()
            }
        }
    }

    @Test
    fun windowStyleRefreshKeepsQueryAndMeetsRequestedContrast() {
        preferences.mode = LauncherSearchMode.WINDOW
        createDrawer(emptyList())
        onDrawer { view ->
            val styles = SurfaceStylePreferences(view.context)
            val surface = StyleSurface.DRAWER
            val previous = styles.get(surface)
            try {
                styles.set(surface, StyleColorRole.SURFACE, Color.WHITE)
                styles.set(surface, StyleColorRole.TEXT, 0xffeeeeee.toInt())
                styles.setMinimumTextContrast(surface, 70)
                view.openSearch()
                val search = view.findViewById<EditText>(R.id.drawer_search)
                search.setText("contrast")
                view.refreshSurfaceStyle()
                val background = (view.findViewById<View>(R.id.drawer_content).background as GradientDrawable).color!!.defaultColor
                assertTrue(ColorUtils.calculateContrast(search.currentTextColor, background) >= 7.0)
                assertEquals("contrast", search.text.toString())
                assertTrue(search.hasFocus())
            } finally {
                styles.setMinimumTextContrast(surface, previous.minimumTextContrast)
                styles.set(surface, StyleColorRole.SURFACE, previous.surface)
                styles.set(surface, StyleColorRole.TEXT, previous.text)
                styles.set(surface, StyleColorRole.ACCENT, previous.accent)
                view.refreshSurfaceStyle()
            }
        }
    }

    @Test
    fun lockedWorkResultDisappearsAndAStaleTileCannotLaunchIt() {
        preferences.mode = LauncherSearchMode.WINDOW
        preferences.limitAppsToOneRow = false
        val personal = app("calendar", "Calendar")
        val work = personal.copy(key = personal.key.copy(userSerial = 11L), badgedLabel = "Calendar (Work)")
        createDrawer(listOf(personal, work))
        onDrawer { view ->
            view.workProfileUserSerial = 11L
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("calendar")
        }
        assertVisibleKeys(listOf(personal.key, work.key))
        var workTile: View? = null
        assertTrue(until {
            onDrawer { workTile = it.findVisible(work.accessibilityLabel) }
            workTile != null
        })
        access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
        onDrawer { view ->
            view.profileAccessProvider = { access.get() }
            assertNull(view.findVisible(work.accessibilityLabel))
            workTile?.performClick()
            assertTrue(launches.isEmpty())
        }
        assertVisibleKeys(listOf(personal.key))
        var personalTile: View? = null
        assertTrue(until { onDrawer { personalTile = it.findVisible(personal.accessibilityLabel) }; personalTile != null })
        onDrawer { view ->
            view.submitApps(emptyList())
            personalTile?.performClick()
            assertTrue(launches.isEmpty())
        }
    }

    @Test
    fun calculatorAndKeyboardPrivacyCanBeDisabledWithoutDisablingProviderActions() {
        preferences.mode = LauncherSearchMode.WINDOW
        preferences.shortcutsEnabled = false
        createDrawer(emptyList())
        val handed = mutableListOf<Intent>()
        onDrawer { view ->
            view.externalSearchActions = true
            view.onSearchAction = { handed.add(it) }
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("2+2")
        }
        assertTrue(until {
            var visible = false
            onDrawer { view ->
                visible = view.findVisibleText("= 4") != null &&
                    view.findVisible(context.getString(R.string.drawer_search_action_web)) != null
            }
            visible
        })
        onDrawer { view ->
            val search = view.findViewById<EditText>(R.id.drawer_search)
            assertTrue(search.editorFlags() and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
            assertTrue(handed.isEmpty())
            preferences.microresultsEnabled = false
            preferences.privateKeyboard = false
            view.refreshSurfaceStyle()
            assertEquals("2+2", search.text.toString())
            assertTrue(search.hasFocus())
            assertEquals(0, search.editorFlags() and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
            assertNull(view.findVisibleText("= 4"))
            val provider = view.findVisible(context.getString(R.string.drawer_search_action_web))
            assertNotNull(provider)
            assertTrue(handed.isEmpty())
            provider!!.performClick()
            assertEquals(1, handed.size)
            assertEquals("2+2", handed[0].getStringExtra(SearchManager.QUERY) ?: handed[0].data?.getQueryParameter("q"))
            preferences.microresultsEnabled = true
            preferences.privateKeyboard = true
            view.refreshSurfaceStyle()
            assertNotNull(view.findVisibleText("= 4"))
            assertTrue(search.editorFlags() and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        }
    }

    @Test
    fun drawerStateSurvivesActivityRecreationInBothSearchModes() {
        for (mode in LauncherSearchMode.entries) {
            preferences.mode = mode
            createDrawer(emptyList())
            onDrawer { it.openSearch() }
            assertTrue("The original search must be visible before saving", until {
                var ready = false
                onDrawer { view ->
                    val search = view.findViewById<EditText>(R.id.drawer_search)
                    ready = view.isAttachedToWindow && search.isShown && search.width > 0 && search.height > 0
                }
                ready
            })
            val saved = Bundle()
            onDrawer { view ->
                view.findViewById<View>(R.id.drawer_search_new_updated).performClick()
                view.findViewById<EditText>(R.id.drawer_search).apply {
                    assertTrue(hasFocus())
                    setText("search state 314159")
                    setSelection(6, 12)
                    assertEquals(6, selectionStart)
                    assertEquals(12, selectionEnd)
                }
                view.saveResultViewport(saved)
            }
            preferences.mode = if (mode == LauncherSearchMode.WINDOW) LauncherSearchMode.IMMERSIVE else LauncherSearchMode.WINDOW
            val application = context.applicationContext as Application
            var recreatedActivity: SettingsActivity? = null
            val callbacks = object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, state: Bundle?) {
                    if (activity is SettingsActivity && state != null && activity.intent.getStringExtra(FIXTURE_TOKEN) == fixturePrefix) {
                        recreatedActivity = activity
                    }
                }
                override fun onActivityStarted(activity: Activity) {
                    val recreated = recreatedActivity
                    if (recreated != null && activity === recreated) {
                        // Settings has installed its content, but Android has not restored the hierarchy yet.
                        attachDrawer(recreated, emptyList())
                        drawer.open(showKeyboard = false)
                        recreatedActivity = null
                    }
                }
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            }
            application.registerActivityLifecycleCallbacks(callbacks)
            try {
                requireNotNull(scenario).recreate()
            } finally {
                application.unregisterActivityLifecycleCallbacks(callbacks)
            }
            assertTrue("The recreated search must be attached and visible", until {
                var ready = false
                onDrawer { view ->
                    val search = view.findViewById<EditText>(R.id.drawer_search)
                    ready = view.isAttachedToWindow && view.parent === root &&
                        search.isShown && search.width > 0 && search.height > 0
                }
                ready
            })
            onDrawer { view ->
                view.restoreResults(saved, focusedApp = null)
                val search = view.findViewById<EditText>(R.id.drawer_search)
                assertTrue(view.isSearchOpen)
                assertEquals(mode == LauncherSearchMode.WINDOW, view.isWindowSearchOpen)
                assertTrue(view.findViewById<View>(R.id.drawer_search_new_updated).isSelected)
                assertEquals("search state 314159", search.text.toString())
                assertEquals(6, search.selectionStart)
                assertEquals(12, search.selectionEnd)
                assertTrue(search.editorFlags() and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
                assertTrue(search.hasFocus())
                typeKey(view, KeyEvent.KEYCODE_X)
                assertEquals("searchx 314159", search.text.toString())
                assertEquals(7, search.selectionStart)
                assertEquals(7, search.selectionEnd)
                assertTrue(search.hasFocus())
                view.close()
                assertFalse(view.isOpen)
                view.open(showKeyboard = false)
                assertFalse(view.isSearchOpen)
                assertFalse(view.isWindowSearchOpen)
                assertEquals("", search.text.toString())
                assertTrue(view.background is ColorDrawable)
            }
            requireNotNull(scenario).close()
            scenario = null
        }
    }

    private fun createDrawer(apps: List<LauncherApp>) {
        val intent = Intent(context, SettingsActivity::class.java)
            .putExtra(FIXTURE_TOKEN, fixturePrefix).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        scenario = ActivityScenario.launch<SettingsActivity>(intent).also { launched ->
            launched.onActivity { activity -> attachDrawer(activity, apps) }
        }
    }

    private fun attachDrawer(activity: SettingsActivity, apps: List<LauncherApp>) {
        root = activity.findViewById(android.R.id.content)
        backdrop = View(activity).apply {
            setBackgroundColor(Color.MAGENTA)
            setOnClickListener { backdropClicks++ }
        }
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        drawer = DrawerView(ContextWrapper(isolated(activity))).apply {
            id = R.id.drawer
            groupsStore = DrawerGroupsStore(File(directory, "groups.json"))
            profileAccessProvider = { access.get() }
            onAppClick = { launches.add(it.key); true }
        }
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
        drawer.submitApps(apps)
    }

    private fun onDrawer(block: (DrawerView) -> Unit) = scenario!!.onActivity { block(drawer) }
    private fun app(id: String, label: String) = LauncherApp(AppKey("fixture.$id", "Main", 0L), label)
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density + 0.5f).toInt()
    private fun EditText.editorFlags(): Int = EditorInfo().also { onCreateInputConnection(it) }.imeOptions

    private fun assertVisibleKeys(expected: List<AppKey>) {
        assertTrue("Expected visible apps $expected", until {
            var actual = emptyList<AppKey>()
            onDrawer { actual = it.visibleApps.map { app -> app.key } }
            actual == expected
        })
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun visibleBackdropBounds(): Rect {
        val bounds = Rect()
        assertTrue("The backdrop must have a visible rectangle", backdrop.getLocalVisibleRect(bounds))
        root.offsetDescendantRectToMyCoords(backdrop, bounds)
        val window = Rect()
        root.getWindowVisibleDisplayFrame(window)
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        window.offset(-location[0], -location[1])
        assertTrue("The backdrop must intersect the visible window", bounds.intersect(window))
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
            .maxByOrNull { it.width().toLong() * it.height() }) { "No visible backdrop outside the search panel" }
        return PointF(area.exactCenterX(), area.exactCenterY())
    }

    private fun tap(view: View, x: Float, y: Float): Boolean {
        val time = SystemClock.uptimeMillis()
        fun dispatch(action: Int): Boolean {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            return try { view.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        val down = dispatch(MotionEvent.ACTION_DOWN)
        val up = dispatch(MotionEvent.ACTION_UP)
        return down && up
    }

    private fun typeEnter(view: View) = typeKey(view, KeyEvent.KEYCODE_ENTER)

    private fun typeKey(view: View, key: Int) {
        val time = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, key, 0))
        view.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, key, 0))
    }

    private fun View.findVisible(description: String): View? {
        if (isShown && contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) {
            getChildAt(index).findVisible(description)?.let { return it }
        }
        return null
    }

    private fun View.findVisibleText(text: String): View? {
        if (isShown && this is TextView && this.text.toString() == text) return this
        if (this is ViewGroup) for (index in 0 until childCount) {
            getChildAt(index).findVisibleText(text)?.let { return it }
        }
        return null
    }

    private companion object {
        const val FIXTURE_TOKEN = "test_search_presentation_fixture"
    }
}
