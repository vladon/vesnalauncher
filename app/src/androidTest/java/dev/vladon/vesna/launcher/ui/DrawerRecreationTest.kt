package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DockPreferences
import dev.vladon.vesna.launcher.settings.DrawerGrid
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerRecreationTest {
    @Test
    fun recreationKeepsActiveSearchButNotADismissedDrawer() {
        val query = "Несуществующее приложение 314159"
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<DrawerView>(R.id.drawer).open()
                val search = activity.findViewById<EditText>(R.id.drawer_search)
                assertTrue(search.requestFocus())
                search.setText(query)
                search.setSelection(3)
            }

            scenario.recreate()
            scenario.onActivity { activity ->
                val search = activity.findViewById<EditText>(R.id.drawer_search)
                assertTrue("An open drawer must survive activity recreation", search.isShown)
                assertEquals(query, search.text.toString())
                assertEquals(3, search.selectionStart)
                assertTrue(search.hasFocus())
                assertTrue(activity.findViewById<View>(R.id.drawer_no_results).isShown)
                activity.onBackPressedDispatcher.onBackPressed()
            }

            scenario.recreate()
            scenario.onActivity { activity ->
                val search = activity.findViewById<EditText>(R.id.drawer_search)
                assertFalse("A dismissed drawer must stay closed", search.isShown)
                activity.findViewById<DrawerView>(R.id.drawer).open()
                assertTrue(search.text.isEmpty())
            }
        }
    }

    @Test
    fun backDismissesImeBeforeClosingDrawer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                drawer.keyboardOnOpen = true
                drawer.open()
            }
            assertTrue(await(scenario) { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                drawer.isOpen &&
                    ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            })

            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(await(scenario) { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                drawer.isOpen &&
                    ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.isVisible(WindowInsetsCompat.Type.ime()) == false
            })

            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(await(scenario) { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                !drawer.isOpen
            })
        }
    }

    @Test
    fun drawerGridSurvivesHomeRecreationAndLiveChangesKeepSearch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED, DrawerPreferences.LABEL_VISIBLE,
            DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE,
            "drawer_layout_mode", "gesture_hint_shown",
        )
        val previous = raw.all.filterKeys { it in keys }
        try {
            val drawer = DrawerPreferences(context)
            val grid = DrawerGrid(6, 2, 5, 3)
            drawer.grid = grid
            drawer.layoutMode = DrawerLayoutMode.GRID
            raw.edit().putBoolean("gesture_hint_shown", true).commit()
            val query = "Несуществующее приложение 314159 grid"
            fun matches(activity: HomeActivity, portrait: Int, landscape: Int): Boolean {
                val expected = if (activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    landscape
                } else {
                    portrait
                }
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                return activity.findViewById<EditText>(R.id.drawer_search).text.toString() == query &&
                    (list.layoutManager as? GridLayoutManager)?.spanCount == expected
            }
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).open()
                    activity.findViewById<EditText>(R.id.drawer_search).setText(query)
                }
                assertTrue(await(scenario) { matches(it, 2, 3) })
                scenario.recreate()
                assertEquals(grid, drawer.grid)
                assertTrue(await(scenario) { matches(it, 2, 3) })
                drawer.grid = DrawerGrid(1, 12, 12, 1)
                assertTrue(await(scenario) { matches(it, 12, 1) })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun homeAppliesFastScrollbarPreferenceAcrossResumeAndRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            DrawerPreferences.FAST_SCROLLBAR, DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED,
            DrawerPreferences.LABEL_VISIBLE, DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE, "drawer_layout_mode", "gesture_hint_shown",
            DrawerPreferences.FOLDERS_FIRST, "drawer_tab_bar_placement",
        )
        val previous = raw.all.filterKeys { it in keys }
        val directory = File(context.cacheDir, "drawer-home-rail-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val apps = List(100) { LauncherApp(AppKey("fixture.home.rail", "A$it", serial), "Alpha $it") } +
            LauncherApp(AppKey("fixture.home.rail", "Z", serial), "Zulu")
        try {
            val preferences = DrawerPreferences(context)
            preferences.fastScrollbar = false
            preferences.layoutMode = DrawerLayoutMode.LIST
            preferences.tabBarPlacement = DrawerTabBarPlacement.NONE
            raw.edit().putBoolean("gesture_hint_shown", true).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                fun installFixture(activity: HomeActivity) {
                    val view = activity.findViewById<DrawerView>(R.id.drawer)
                    val parent = view.parent as ViewGroup
                    val index = parent.indexOfChild(view)
                    val params = view.layoutParams
                    parent.removeView(view)
                    view.groupsStore = store
                    view.profileAccessProvider = { DrawerProfileAccess(setOf(serial), true, personalSerial = serial) }
                    parent.addView(view, index, params)
                    view.submitApps(apps)
                    view.open(showKeyboard = false)
                }
                fun hidden(activity: HomeActivity): Boolean {
                    val rail = activity.findViewById<DrawerFastScroller>(R.id.drawer_fast_scroller)
                    return !rail.isEnabled && !rail.isShown
                }
                fun visible(activity: HomeActivity): Boolean {
                    val rail = activity.findViewById<DrawerFastScroller>(R.id.drawer_fast_scroller)
                    return rail.isEnabled && rail.isShown
                }
                scenario.onActivity(::installFixture)
                assertTrue(await(scenario, ::hidden))
                scenario.onActivity { preferences.fastScrollbar = true }
                assertTrue(await(scenario, ::visible))
                scenario.moveToState(Lifecycle.State.CREATED)
                preferences.fastScrollbar = false
                scenario.moveToState(Lifecycle.State.RESUMED)
                assertTrue(await(scenario, ::hidden))
                scenario.recreate()
                scenario.onActivity(::installFixture)
                assertTrue(await(scenario, ::hidden))
                scenario.onActivity { preferences.fastScrollbar = true }
                assertTrue(await(scenario, ::visible))
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
            directory.deleteRecursively()
        }
    }

    @Test
    fun homeAppliesWorkTabPreferenceImmediatelyAndAfterRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(DrawerPreferences.WORK_APPS_IN_OWN_TAB, "drawer_work_tab", "gesture_hint_shown")
        val previous = raw.all.filterKeys { it in keys }
        try {
            val preferences = DrawerPreferences(context)
            preferences.workAppsInOwnTab = true
            raw.edit().putBoolean("gesture_hint_shown", true).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                assertTrue(await(scenario) { it.findViewById<DrawerView>(R.id.drawer).workAppsInOwnTab })
                scenario.onActivity { preferences.workAppsInOwnTab = false }
                assertTrue(await(scenario) { !it.findViewById<DrawerView>(R.id.drawer).workAppsInOwnTab })
                scenario.recreate()
                assertTrue(await(scenario) { !it.findViewById<DrawerView>(R.id.drawer).workAppsInOwnTab })
                scenario.onActivity { preferences.workAppsInOwnTab = true }
                assertTrue(await(scenario) { it.findViewById<DrawerView>(R.id.drawer).workAppsInOwnTab })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) -> if (value is Boolean) putBoolean(key, value) }
            }.commit()
        }
    }

    @Test
    fun homeAppliesFolderOrderPreferenceImmediatelyAndAfterRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            DrawerPreferences.FOLDERS_FIRST, "drawer_tab_bar_placement", "drawer_layout_mode",
            DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED, DrawerPreferences.LABEL_VISIBLE,
            DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE, "gesture_hint_shown",
        )
        val previous = raw.all.filterKeys { it in keys }
        val directory = File(context.cacheDir, "drawer-home-order-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val folder = DrawerFolder(id = "fixture:order", title = "Zulu")
        store.addFolder(folder)
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val app = LauncherApp(AppKey("fixture.home.order", "Main", serial), "Alpha")
        val off = listOf(DrawerIdentity.App(app.key), DrawerIdentity.Folder(folder.id))
        val on = listOf(DrawerIdentity.Folder(folder.id), DrawerIdentity.App(app.key))
        try {
            val preferences = DrawerPreferences(context)
            preferences.foldersFirst = false
            preferences.tabBarPlacement = DrawerTabBarPlacement.NONE
            preferences.layoutMode = DrawerLayoutMode.GRID
            raw.edit().putBoolean("gesture_hint_shown", true).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                fun installFixture(activity: HomeActivity) {
                    val view = activity.findViewById<DrawerView>(R.id.drawer)
                    val parent = view.parent as ViewGroup
                    val index = parent.indexOfChild(view)
                    val params = view.layoutParams
                    parent.removeView(view)
                    view.groupsStore = store
                    view.profileAccessProvider = { DrawerProfileAccess(setOf(serial), true, personalSerial = serial) }
                    parent.addView(view, index, params)
                    view.submitApps(listOf(app))
                    view.open(showKeyboard = false)
                }
                fun order(activity: HomeActivity): List<DrawerIdentity?> {
                    val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                    return (list.adapter as DrawerAppsAdapter).currentList.map { it.identity }
                }
                scenario.onActivity(::installFixture)
                assertTrue(await(scenario) { order(it) == off })
                scenario.onActivity { preferences.foldersFirst = true }
                assertTrue(await(scenario) { order(it) == on })
                scenario.recreate()
                scenario.onActivity(::installFixture)
                assertTrue(await(scenario) { order(it) == on })
                scenario.onActivity { preferences.foldersFirst = false }
                assertTrue(await(scenario) { order(it) == off })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
            directory.deleteRecursively()
        }
    }

    @Test
    fun drawerLabelStyleSurvivesRecreationWithoutChangingHomeOrDock() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            DrawerPreferences.LABELS_INITIALIZED, DrawerPreferences.LABEL_VISIBLE,
            DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE,
            AppearancePreferences.SHOW_APP_NAMES, "workspace_hide_app_names", "dock_show_labels",
            "drawer_layout_mode", "gesture_hint_shown", DrawerPreferences.GRID,
        )
        val previous = raw.all.filterKeys { it in keys }
        try {
            val drawer = DrawerPreferences(context)
            AppearancePreferences(context).showAppNames = true
            WorkspacePreferences(context).hideHomeAppNames = false
            DockPreferences(context).showLabels = true
            drawer.layoutMode = DrawerLayoutMode.GRID
            drawer.labelStyle = DrawerLabelStyle(false, 130, LabelFont.LIGHT, true, false)
            raw.edit().putBoolean("gesture_hint_shown", true).commit()
            val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
            val hidden = drawer.hiddenApps
            val controller = VesnaApplication.graph(context).controller
            val apps = withTimeout(10_000) {
                controller.state.first { state -> state.apps.any { it.key.userSerial == serial && it.key !in hidden } }
            }.apps
            val app = apps.filter { it.key.userSerial == serial && it.key !in hidden }.maxBy { it.label.length }
            fun matches(activity: HomeActivity, visibility: Int): Boolean {
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                val tile = (0 until list.childCount).asSequence().map(list::getChildAt)
                    .firstOrNull { it.contentDescription?.toString() == app.accessibilityLabel }
                    as? AppIconView ?: return false
                val label = tile.findViewById<TextView>(R.id.app_label)
                return activity.findViewById<EditText>(R.id.drawer_search).text.toString() == app.label &&
                    label.visibility == visibility && label.maxLines == 2 && label.shadowRadius > 0f &&
                    activity.findViewById<WorkspaceView>(R.id.workspace).showAppNames &&
                    activity.findViewById<DockView>(R.id.dock).showAppNames
            }
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).open()
                    activity.findViewById<EditText>(R.id.drawer_search).setText(app.label)
                }
                assertTrue(await(scenario) { matches(it, View.INVISIBLE) })
                scenario.recreate()
                assertTrue(await(scenario) { matches(it, View.INVISIBLE) })
                drawer.labelStyle = drawer.labelStyle.copy(visible = true)
                assertTrue(await(scenario) { matches(it, View.VISIBLE) })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is String -> putString(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun recreationKeepsKeyboardFocusOnTheFilteredApp() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val controller = VesnaApplication.graph(instrumentation.targetContext).controller
        val app = withTimeout(10_000) { controller.state.first { it.apps.isNotEmpty() } }.apps.last()
        val query = app.label
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<DrawerView>(R.id.drawer).open()
                activity.findViewById<EditText>(R.id.drawer_search).setText(query)
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            assertTrue("The filtered app must accept keyboard focus before recreation", await(scenario) { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                (0 until list.childCount).asSequence().map(list::getChildAt)
                    .firstOrNull { it.contentDescription?.toString() == app.accessibilityLabel }
                    ?.requestFocus() == true
            })

            scenario.recreate()
            assertTrue("Keyboard focus should return to the same filtered app", await(scenario) { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                list.focusedChild?.contentDescription?.toString() == app.accessibilityLabel &&
                    activity.findViewById<EditText>(R.id.drawer_search).text.toString() == query
            })
        }
    }

    @Test
    fun drawerMediaAttachesOnlyWhileVisibleAndKeepsSearch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val options = context.getSharedPreferences("feed_media_options", Context.MODE_PRIVATE)
        val consent = context.getSharedPreferences("feed_media_consent", Context.MODE_PRIVATE)
        val hadDrawer = options.contains(FeedMediaPreferences.DRAWER)
        val drawerEnabled = options.getBoolean(FeedMediaPreferences.DRAWER, false)
        val hadAllowed = consent.contains("allowed")
        val allowed = consent.getBoolean("allowed", false)
        try {
            options.edit().putBoolean(FeedMediaPreferences.DRAWER, true).commit()
            consent.edit().putBoolean("allowed", false).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val host = activity.findViewById<LinearLayout>(R.id.drawer_media_host)
                    val search = activity.findViewById<EditText>(R.id.drawer_search)
                    assertEquals(0, host.childCount)
                    drawer.open(showKeyboard = false)
                    assertEquals(1, host.childCount)
                    val card = host.getChildAt(0)
                    assertTrue(card is FeedMediaCard)
                    assertTrue(card.isAttachedToWindow)
                    assertEquals(View.VISIBLE, card.visibility)
                    search.setText("media query")
                    drawer.visibility = View.INVISIBLE
                    assertEquals(0, host.childCount)
                    drawer.visibility = View.VISIBLE
                    assertEquals(1, host.childCount)
                    assertEquals("media query", search.text.toString())
                    val visibleCard = host.getChildAt(0)
                    options.edit().putBoolean(FeedMediaPreferences.DRAWER, false).commit()
                    assertEquals(View.GONE, visibleCard.visibility)
                    options.edit().putBoolean(FeedMediaPreferences.DRAWER, true).commit()
                    assertEquals(View.VISIBLE, visibleCard.visibility)
                    consent.edit().putBoolean("allowed", true).commit()
                    drawer.onWindowFocusChanged(true)
                    fun firstTextView(view: View): TextView? {
                        if (view is TextView) return view
                        if (view is ViewGroup) {
                            for (index in 0 until view.childCount) {
                                firstTextView(view.getChildAt(index))?.let { return it }
                            }
                        }
                        return null
                    }
                    assertTrue(
                        visibleCard.visibility == View.GONE ||
                            firstTextView(visibleCard)?.text?.toString() !=
                            activity.getString(R.string.feed_media_consent)
                    )
                    consent.edit().putBoolean("allowed", false).commit()
                    drawer.onWindowFocusChanged(true)
                    drawer.close()
                    assertEquals(0, host.childCount)
                    drawer.open(showKeyboard = false)
                    assertEquals(1, host.childCount)
                    assertTrue(search.text.isEmpty())
                    drawer.close()
                    assertEquals(0, host.childCount)
                }
            }
        } finally {
            val optionsEditor = options.edit()
            if (hadDrawer) optionsEditor.putBoolean(FeedMediaPreferences.DRAWER, drawerEnabled) else optionsEditor.remove(FeedMediaPreferences.DRAWER)
            optionsEditor.commit()
            val consentEditor = consent.edit()
            if (hadAllowed) consentEditor.putBoolean("allowed", allowed) else consentEditor.remove("allowed")
            consentEditor.commit()
        }
    }

    private fun await(scenario: ActivityScenario<HomeActivity>, condition: (HomeActivity) -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var matched = false
            scenario.onActivity { matched = condition(it) }
            if (matched) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
