package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.DockView
import dev.vladon.vesna.launcher.ui.DrawerView
import dev.vladon.vesna.launcher.ui.HomeActivity
import dev.vladon.vesna.launcher.ui.HomeDateView
import dev.vladon.vesna.launcher.ui.WorkspaceView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

// API 26 can lose the active root after a dialog closes, even when Settings regains focus.
internal fun android.app.UiAutomation.withFocusedSettingsWindow(block: () -> Unit) {
    if (android.os.Build.VERSION.SDK_INT != 26) return block()
    val original = serviceInfo
    try {
        serviceInfo = serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        block()
    } finally {
        serviceInfo = original
    }
}

internal fun android.app.UiAutomation.settingsRoot(packageName: String): AccessibilityNodeInfo? =
    rootInActiveWindow ?: if (android.os.Build.VERSION.SDK_INT == 26) {
        windows.firstOrNull { it.isFocused }?.root?.takeIf { it.packageName == packageName }
    } else null

@RunWith(AndroidJUnit4::class)
class SettingsSearchIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private lateinit var previous: Map<String, *>

    @Before
    fun setUp() {
        previous = raw.all.filterKeys { it in KEYS }
        LauncherSearchPreferences(context).microresultsEnabled = true
        LauncherSearchPreferences(context).shortcutsEnabled = true
        LauncherSearchPreferences(context).foldersEnabled = false
        WorkspacePreferences(context).searchBarAssistantEnabled = true
    }

    @After
    fun tearDown() {
        if (!::previous.isInitialized) return
        raw.edit().apply {
            KEYS.forEach { remove(it) }
            for ((key, value) in previous) when (value) {
                is String -> putString(key, value)
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
            }
        }.commit()
    }

    @Test
    fun directoryOpensSearchAndBackReturnsToDirectory() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val title = context.getString(R.string.settings_tab_search)
            assertTrue(until { find { it.isEditable } != null })
            assertTrue("Search directory row must be reachable", scrollUntil {
                namedClickable(title) != null
            })
            assertTrue(requireNotNull(namedClickable(title))
                .performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Search should open the real mode control", until { modeControl() != null })
            scenario.recreate()
            assertTrue("Search page should survive recreation", until { modeControl() != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue("Back should return to the Settings directory", until { find { it.isEditable } != null })
        }
    }

    @Test
    fun backupDirectoryOpensExistingLayoutControlsAndHomeRouteStillWorks() {
        val workspacePreferences = WorkspacePreferences(context)
        val originalSearchPlacement = workspacePreferences.searchBarPlacement
        workspacePreferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
        val shareIntent = java.util.concurrent.atomic.AtomicReference<Intent?>()
        var generatedShare: java.io.File? = null
        val chooserMonitor = object : android.app.Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): android.app.Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                shareIntent.set(intent)
                return android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(chooserMonitor)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use {
                val backup = context.getString(R.string.settings_backup_restore)
                assertTrue(scrollUntil { namedClickable(backup) != null })
                assertTrue(requireNotNull(namedClickable(backup)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val export = context.getString(R.string.settings_layout_export)
                val restore = context.getString(R.string.settings_layout_restore)
                val share = context.getString(R.string.settings_layout_share)
                val replay = context.getString(R.string.settings_setup_replay)
                assertTrue(revealDrawer { namedClickable(export) != null })
                assertTrue(requireNotNull(namedClickable(export)).isClickable)
                assertTrue(requireNotNull(namedClickable(restore)).isClickable)
                val repository = dev.vladon.vesna.launcher.VesnaApplication.graph(context).workspaceRepository
                val original = kotlinx.coroutines.runBlocking { repository.exportLayout() }
                assertTrue(requireNotNull(namedClickable(share)).isClickable)
                assertTrue(requireNotNull(namedClickable(restore)).isClickable)
                val shareDir = context.cacheDir.resolve("layout_share")
                val filesBeforeCancel = shareDir.listFiles()?.map { it.name }?.toSet().orEmpty()
                assertTrue(revealDrawer { namedClickable(share) != null })
                assertTrue(requireNotNull(namedClickable(share)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val cancel = context.getString(R.string.settings_workspace_grid_cancel)
                assertTrue(until { namedClickable(cancel) != null })
                assertTrue(requireNotNull(namedClickable(cancel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals(null, shareIntent.get())
                assertEquals(filesBeforeCancel, shareDir.listFiles()?.map { it.name }?.toSet().orEmpty())
                assertTrue(revealDrawer { namedClickable(share) != null })
                assertTrue(requireNotNull(namedClickable(share)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val proceed = context.getString(R.string.pin_icon_photo_backup_continue)
                assertTrue(until { namedClickable(proceed) != null })
                assertTrue(requireNotNull(namedClickable(proceed)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { shareIntent.get() != null })
                val chooser = requireNotNull(shareIntent.get())
                val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
                val uri = requireNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                assertEquals("content", uri.scheme)
                assertEquals("${context.packageName}.backup-share", uri.authority)
                assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val sharedSnapshot = context.contentResolver.openInputStream(uri)!!.use {
                    dev.vladon.vesna.launcher.data.LayoutSnapshot.fromJson(it.bufferedReader().readText())
                }
                assertEquals(original, sharedSnapshot)
                val generated = java.io.File(shareDir, requireNotNull(uri.lastPathSegment))
                generatedShare = generated
                assertTrue(generated.isFile && generated.length() > 0)
                assertEquals(original, kotlinx.coroutines.runBlocking { repository.exportLayout() })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { find { it.isEditable } != null })
                assertTrue(scrollUntil { namedClickable(backup) != null })
                assertTrue(requireNotNull(namedClickable(backup)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(revealDrawer { namedClickable(replay) != null })
                assertTrue(requireNotNull(namedClickable(replay)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val replayTitle = context.getString(R.string.setup_replay_title)
                val saveReplay = context.getString(R.string.setup_replay_save)
                val skipReplay = context.getString(R.string.setup_skip)
                assertTrue(until { find { it.text?.toString() == replayTitle } != null && namedClickable(saveReplay) != null })
                assertTrue(requireNotNull(namedClickable(skipReplay)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { namedClickable(replay) != null })
                assertEquals(HomeSearchBarPlacement.BELOW_DOCK, workspacePreferences.searchBarPlacement)
                assertEquals(original, kotlinx.coroutines.runBlocking { repository.exportLayout() })
                assertTrue(requireNotNull(namedClickable(replay)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val searchBar = context.getString(R.string.settings_search_bar)
                assertTrue(until { namedClickable(searchBar) != null })
                assertTrue(requireNotNull(namedClickable(searchBar)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val off = context.getString(R.string.settings_search_bar_off)
                assertTrue(until { namedClickable(off) != null })
                assertTrue(requireNotNull(namedClickable(off)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(scrollUntil { namedClickable(saveReplay) != null })
                assertTrue(requireNotNull(namedClickable(saveReplay)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { namedClickable(replay) != null })
                assertEquals(HomeSearchBarPlacement.OFF, workspacePreferences.searchBarPlacement)
                assertEquals(original, kotlinx.coroutines.runBlocking { repository.exportLayout() })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { find { it.isEditable } != null })
                val home = context.getString(R.string.settings_home_screen)
                assertTrue(scrollUntil { namedClickable(home) != null })
                assertTrue(requireNotNull(namedClickable(home)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val dock = context.getString(R.string.settings_section_dock)
                assertTrue(revealDrawer { namedClickable(dock) != null })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { find { it.isEditable } != null })
            }
        } finally {
            generatedShare?.delete()
            instrumentation.removeMonitor(chooserMonitor)
            workspacePreferences.searchBarPlacement = originalSearchPlacement
        }
    }

    @Test
    fun rootQueryKeepsContextAcrossImeAndTabSelection() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            fun imeVisible(): Boolean {
                var visible = false
                scenario.onActivity { activity ->
                    visible = ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                }
                return visible
            }
            val settings = context.getString(R.string.settings_tab_settings)
            val style = context.getString(R.string.settings_tab_style)
            val query = context.getString(R.string.settings_home_orientation)
            assertTrue(until { find { it.isEditable } != null })
            val warning = context.getString(R.string.settings_default_home_warning)
            val hadWarning = namedClickable(warning) != null
            val bounds = Rect().also(requireNotNull(find { it.isEditable })::getBoundsInScreen)
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            val up = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            try {
                instrumentation.sendPointerSync(down)
                instrumentation.sendPointerSync(up)
            } finally {
                down.recycle()
                up.recycle()
            }
            assertTrue(until { imeVisible() && find { it.isEditable && it.isFocused } != null })
            assertTrue(requireNotNull(find { it.isEditable }).setQuery(query))
            assertTrue(until {
                imeVisible() && find { it.isEditable && it.text?.toString() == query } != null &&
                    namedSelected(settings) == null && namedClickable(style) == null
            })
            var frameHeightDp = 0f
            var frameWidthDp = 0f
            scenario.onActivity { activity ->
                val frame = Rect()
                activity.window.decorView.getWindowVisibleDisplayFrame(frame)
                frameHeightDp = frame.height() / activity.resources.displayMetrics.density
                frameWidthDp = frame.width() / activity.resources.displayMetrics.density
            }
            if (frameHeightDp >= 520f && frameWidthDp >= 280f && context.resources.configuration.fontScale <= 1.1f) {
                val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
                assertTrue(until { imeVisible() && find { it.text?.toString() == appName } != null })
                if (hadWarning) {
                    assertTrue(until {
                        imeVisible() && find { it.isEditable && it.text?.toString() == query } != null &&
                            namedClickable(warning) != null
                    })
                }
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until {
                !imeVisible() && find { it.isEditable && it.text?.toString() == query } != null &&
                    namedSelected(settings) != null && namedClickable(style) != null
            })
            if (hadWarning) {
                assertTrue(until { namedClickable(warning) != null })
            }
            assertTrue(requireNotNull(namedClickable(style)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(style) != null && find { it.isEditable && it.text.isNullOrEmpty() } != null })
            assertTrue(until { namedClickable(settings) != null })
            assertTrue(requireNotNull(namedClickable(settings)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(settings) != null })
        }
    }

    @Test
    fun pinnedSearchStillAcceptsAndClearsQueriesAfterScrolling() {
        ActivityScenario.launch(SettingsActivity::class.java).use {
            val backup = context.getString(R.string.settings_backup_restore)
            assertTrue(scrollUntil { namedClickable(backup) != null })
            assertTrue(until { find { it.isEditable } != null })
            assertTrue(requireNotNull(find { it.isEditable }).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            val cards = context.getString(R.string.settings_cards)
            assertTrue(until { find { it.isEditable }?.setQuery(cards) == true })
            assertTrue(until { find { it.isEditable && it.isFocused } != null })
            assertTrue(scrollUntil { namedClickable(cards) != null })
            val clear = context.getString(R.string.drawer_clear_search)
            assertTrue(until { find { it.contentDescription?.toString() == clear && it.clickableAncestor() != null } != null })
            assertTrue(requireNotNull(find { it.contentDescription?.toString() == clear }?.clickableAncestor())
                .performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.isEditable && it.isFocused && it.text.isNullOrEmpty() } != null })
            val home = context.getString(R.string.settings_home_screen)
            assertTrue(scrollUntil { namedClickable(home) != null })
            assertTrue(until { find { it.isEditable }?.setQuery(backup) == true })
            assertTrue(scrollUntil { namedClickable(backup) != null })
            assertTrue(requireNotNull(namedClickable(backup)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val export = context.getString(R.string.settings_layout_export)
            assertTrue(revealDrawer { namedClickable(export) != null })
        }
    }

    @Test
    fun popupActionSearchRevealsHighlightedMatrixCheckbox() {
        val targets = listOf(
            R.string.menu_uninstall to R.string.settings_popup_home,
            R.string.menu_play_store to R.string.settings_popup_home,
            R.string.menu_hide_drawer to R.string.settings_popup_drawer,
        )
        for ((action, column) in targets) {
            ActivityScenario.launch(SettingsActivity::class.java).use {
                val label = context.getString(action)
                val description = context.getString(R.string.settings_popup_action_description, label, context.getString(column))
                assertTrue(until { find { it.isEditable }?.setQuery(label) == true })
                assertTrue(scrollUntil { namedClickable(label) != null })
                assertTrue(requireNotNull(namedClickable(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
                assertTrue(until { find { it.contentDescription?.toString() == description && it.isCheckable } != null })
            }
        }
    }

    @Test
    fun smartFoldersSearchOpensHighlightedControl() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val title = context.getString(R.string.settings_smart_folders)
            val highlight = context.getString(R.string.settings_search_match)
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                searchControl(R.string.settings_smart_folders) != null &&
                    find { it.text?.toString() == highlight } != null
            })
            scenario.recreate()
            assertTrue(until {
                searchControl(R.string.settings_smart_folders) != null &&
                    find { it.text?.toString() == highlight } != null
            })
        }
    }

    @Test
    fun everyIndexedSearchControlOpensAndRemainsHighlighted() {
        val targets = listOf(
            R.string.search_settings_mode,
            R.string.search_settings_limit_apps,
            R.string.search_settings_microresults,
            R.string.search_settings_folders,
            R.string.search_settings_shortcuts,
            R.string.search_settings_private_keyboard,
            R.string.settings_search_bar_assistant,
        )
        for (target in targets) {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                val title = context.getString(target)
                val highlight = context.getString(R.string.settings_search_match)
                assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
                assertTrue("No directory search result for $title", scrollUntil {
                    namedClickable(title) != null
                })
                assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                fun control() = searchControl(target)
                fun highlighted(): Boolean {
                    val marker = find { it.text?.toString() == highlight } ?: return false
                    val chosen = control() ?: return false
                    val markerBounds = Rect().also(marker::getBoundsInScreen)
                    val chosenBounds = Rect().also(chosen::getBoundsInScreen)
                    if (markerBounds.isEmpty || chosenBounds.isEmpty || markerBounds.bottom > chosenBounds.top) return false
                    return targets.asSequence().filter { it != target }.mapNotNull { searchControl(it) }.none { other ->
                        val bounds = Rect().also(other::getBoundsInScreen)
                        !bounds.isEmpty && bounds.top >= markerBounds.bottom && bounds.top < chosenBounds.top
                    }
                }
                assertTrue("Opening $title must reveal and highlight its control", until { highlighted() })
                if (target == R.string.search_settings_microresults) {
                    assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { !LauncherSearchPreferences(context).microresultsEnabled })
                }
                if (target == R.string.search_settings_shortcuts) {
                    assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { !LauncherSearchPreferences(context).shortcutsEnabled })
                }
                if (target == R.string.search_settings_folders) {
                    assertTrue(control()?.isChecked == false)
                    assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until {
                        LauncherSearchPreferences(context).foldersEnabled && control()?.isChecked == true
                    })
                }
                if (target == R.string.settings_search_bar_assistant) {
                    assertTrue(control()?.isChecked == true)
                    assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until {
                        !WorkspacePreferences(context).searchBarAssistantEnabled && control()?.isChecked == false
                    })
                }
                scenario.recreate()
                assertTrue("Recreation lost the $title target", until { highlighted() })
                if (target == R.string.search_settings_microresults) {
                    assertTrue(until { control()?.isChecked == false })
                }
                if (target == R.string.search_settings_shortcuts) {
                    assertTrue(until { control()?.isChecked == false })
                }
                if (target == R.string.search_settings_folders) {
                    assertTrue(until { control()?.isChecked == true })
                }
                if (target == R.string.settings_search_bar_assistant) {
                    assertTrue(until { control()?.isChecked == false })
                    WorkspacePreferences(context).searchBarAssistantEnabled = true
                    assertTrue(until { control()?.isChecked == true })
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { find { it.isEditable } != null })
            }
        }
    }

    @Test
    fun assistantSearchSettingUpdatesRealHomeAndSurvivesRecreation() {
        val preferences = WorkspacePreferences(context)
        assertTrue(raw.edit().remove(WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED).putString(WorkspacePreferences.SEARCH_BAR_PLACEMENT, HomeSearchBarPlacement.BELOW_DOCK.preferenceValue).putBoolean("gesture_hint_shown", true).commit())
        val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                fun barMatches(enabled: Boolean): Boolean {
                    var matches = false
                    home.onActivity { activity ->
                        val search = activity.findViewById<View>(R.id.home_search_action)
                        val assistant = activity.findViewById<View>(R.id.home_assistant)
                        val bar = search.parent as LinearLayout
                        val searchExtent = if (bar.orientation == LinearLayout.HORIZONTAL) search.width else search.height
                        val barExtent = if (bar.orientation == LinearLayout.HORIZONTAL) {
                            bar.width - bar.paddingLeft - bar.paddingRight
                        } else {
                            bar.height - bar.paddingTop - bar.paddingBottom
                        }
                        val assistantExtent = if (bar.orientation == LinearLayout.HORIZONTAL) assistant.width else assistant.height
                        matches = bar.isShown && search.isShown && barExtent > 0 &&
                            if (enabled) assistant.isShown && assistantExtent > 0 && searchExtent + assistantExtent == barExtent
                            else assistant.visibility == View.GONE && searchExtent == barExtent
                    }
                    return matches
                }
                val assistantLabel = context.getString(R.string.home_assistant)
                assertTrue(until { barMatches(true) })
                assertTrue(until { find { it.contentDescription?.toString() == assistantLabel && it.isClickable } != null })
                assertFalse(raw.contains(WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED))
                home.onActivity { it.startActivity(Intent(it, SettingsActivity::class.java)) }
                val settings = requireNotNull(monitor.waitForActivityWithTimeout(5_000))
                try {
                    val title = context.getString(R.string.settings_search_bar_assistant)
                    assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
                    assertTrue(scrollUntil { namedClickable(title) != null })
                    assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { searchControl(R.string.settings_search_bar_assistant)?.isChecked == true })
                    assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
                    val checkbox = requireNotNull(searchControl(R.string.settings_search_bar_assistant))
                    assertEquals("android.widget.CheckBox", checkbox.className?.toString())
                    val bounds = Rect().also(checkbox::getBoundsInScreen)
                    assertTrue(bounds.height() >= (48 * context.resources.displayMetrics.density).toInt() - 1)
                    assertFalse(raw.contains(WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED))
                    assertTrue(checkbox.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { !preferences.searchBarAssistantEnabled && searchControl(R.string.settings_search_bar_assistant)?.isChecked == false })
                } finally {
                    instrumentation.runOnMainSync { settings.finish() }
                }
                assertTrue(until { home.state == Lifecycle.State.RESUMED })
                assertTrue(until { barMatches(false) })
                assertTrue(until { find { it.contentDescription?.toString() == assistantLabel } == null })
                home.onActivity { activity ->
                    val search = activity.findViewById<View>(R.id.home_search_action)
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    assertTrue(search.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    assertTrue(drawer.isSearchOpen)
                    drawer.close()
                }
                home.recreate()
                assertTrue(until { barMatches(false) })
                assertFalse(preferences.searchBarAssistantEnabled)
                preferences.searchBarPlacement = HomeSearchBarPlacement.OFF
                preferences.searchBarAssistantEnabled = true
                assertTrue(until {
                    var hidden = false
                    home.onActivity { activity ->
                        val assistant = activity.findViewById<View>(R.id.home_assistant)
                        hidden = assistant.visibility == View.VISIBLE && !assistant.isShown
                    }
                    hidden
                })
                assertTrue(until { find { it.contentDescription?.toString() == assistantLabel } == null })
                preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                assertTrue(until { barMatches(true) })
                assertTrue(until { find { it.contentDescription?.toString() == assistantLabel && it.isClickable } != null })
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun widgetRadiusSearchAdjustsEveryControlAndSurvivesRecreation() {
        val preferences = WorkspacePreferences(context)
        preferences.widgetCornerRadiusDp = 16
        val title = context.getString(R.string.settings_widget_corner_radius)
        val decrease = context.getString(R.string.settings_widget_corner_radius_decrease)
        val increase = context.getString(R.string.settings_widget_corner_radius_increase)
        fun slider() = find { it.rangeInfo != null && it.contentDescription?.toString() == title }
        fun button(label: String) = find { it.contentDescription?.toString() == label }
        fun setSlider(value: Int) {
            val node = requireNotNull(slider())
            val range = requireNotNull(node.rangeInfo)
            assertEquals(0f, range.min, 0f)
            assertEquals(28f, range.max, 0f)
            assertTrue(node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value.toFloat())
            }))
            assertTrue(until { slider()?.rangeInfo?.current == value.toFloat() && preferences.widgetCornerRadiusDp == value })
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { slider() != null })
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
            fun viewport() = find { it.isScrollable }
            fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
            val match = context.getString(R.string.settings_search_match)
            assertTrue("Match and slider must be within the scroll viewport", until {
                val scroll = viewport() ?: return@until false
                val marker = find { it.text?.toString() == match } ?: return@until false
                val control = slider() ?: return@until false
                val visible = bounds(scroll)
                val markerBounds = bounds(marker)
                val sliderBounds = bounds(control)
                !visible.isEmpty && !markerBounds.isEmpty && !sliderBounds.isEmpty &&
                    markerBounds.top >= visible.top && sliderBounds.bottom <= visible.bottom
            })
            val upLabel = context.getString(R.string.settings_back_to_root)
            assertTrue("Scroll viewport must begin below Home Up, leaving room for the pinned preview", until {
                val scroll = viewport() ?: return@until false
                val up = find { it.contentDescription?.toString() == upLabel } ?: return@until false
                bounds(scroll).top - bounds(up).bottom >= (48 * context.resources.displayMetrics.density).toInt()
            })
            val touchBounds = Rect().also(requireNotNull(slider())::getBoundsInScreen)
            val minTouch = (48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue(touchBounds.width() >= minTouch && touchBounds.height() >= minTouch)
            for (radius in 0..28) setSlider(radius)
            assertTrue(until { button(increase)?.isEnabled == false })
            assertTrue(requireNotNull(button(decrease)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.widgetCornerRadiusDp == 27 })
            setSlider(0)
            assertTrue(until { button(decrease)?.isEnabled == false })
            assertTrue(requireNotNull(button(increase)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.widgetCornerRadiusDp == 1 })
            setSlider(16)
            val novaTitle = context.getString(R.string.settings_layout_nova)
            fun nova() = find { it.text?.lineSequence()?.any { line -> line == novaTitle } == true }
            assertTrue("Final layout title must be reachable", scrollUntil { nova() != null })
            automation.waitForIdle(250, 4_000)
            assertTrue("Final layout title must remain visible", nova() != null)
            val beforeViewport = bounds(requireNotNull(viewport()))
            val beforeTitle = bounds(requireNotNull(nova()))
            val relativeTop = beforeTitle.top - beforeViewport.top
            val relativeBottom = beforeTitle.bottom - beforeViewport.top
            scenario.recreate()
            assertTrue("Scroll position must survive recreation", until {
                val scroll = viewport() ?: return@until false
                val titleNode = nova() ?: return@until false
                val viewportBounds = bounds(scroll)
                val titleBounds = bounds(titleNode)
                !viewportBounds.isEmpty && !titleBounds.isEmpty &&
                    titleBounds.top - viewportBounds.top == relativeTop &&
                    titleBounds.bottom - viewportBounds.top == relativeBottom
            })
            repeat(12) {
                if (slider() != null) return@repeat
                viewport()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                SystemClock.sleep(80)
            }
            assertTrue(until { slider()?.rangeInfo?.current == 16f })
            assertEquals(16, WorkspacePreferences(context).widgetCornerRadiusDp)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { find { it.isEditable } != null })
        }
    }

    @Test
    fun paddingSearchDraftCancelApplyAndRecreation() {
        val preferences = WorkspacePreferences(context)
        preferences.homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE
        val title = context.getString(R.string.settings_home_padding)
        val horizontalLabel = context.getString(R.string.settings_padding_horizontal)
        val verticalLabel = context.getString(R.string.settings_padding_vertical)
        fun slider(label: String) = find {
            it.rangeInfo != null && it.contentDescription?.toString()?.contains(label) == true
        }
        fun setSlider(label: String, value: WorkspacePadding) {
            assertTrue(until { slider(label) != null })
            val node = requireNotNull(slider(label))
            val bounds = Rect().also(node::getBoundsInScreen)
            val minTouch = (48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue("The $label track must have a real 48dp touch target", bounds.width() >= minTouch && bounds.height() >= minTouch)
            assertTrue(node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value.dp.toFloat())
            }))
            assertTrue(until { slider(label)?.rangeInfo?.current == value.dp.toFloat() })
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
            assertTrue(until { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { slider(horizontalLabel) != null && slider(verticalLabel) != null })
            val verticalBounds = Rect().also(requireNotNull(slider(verticalLabel))::getBoundsInScreen)
            val now = SystemClock.uptimeMillis()
            val x = verticalBounds.exactCenterX()
            val y = verticalBounds.top + verticalBounds.height() * 0.1f
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, x, y, 0)
            try {
                instrumentation.sendPointerSync(down)
                instrumentation.sendPointerSync(up)
            } finally {
                down.recycle()
                up.recycle()
            }
            assertTrue("The vertical track must respond to real touch", until {
                (slider(verticalLabel)?.rangeInfo?.current ?: 0f) > 0f
            })
            setSlider(verticalLabel, WorkspacePadding.NONE)
            for (choice in WorkspacePadding.entries) {
                setSlider(horizontalLabel, choice)
                assertEquals(WorkspacePadding.NONE to WorkspacePadding.NONE, preferences.homePadding)
            }
            setSlider(verticalLabel, WorkspacePadding.MEDIUM_12)
            scenario.recreate()
            assertTrue(until { slider(horizontalLabel)?.rangeInfo?.current == WorkspacePadding.LARGE.dp.toFloat() })
            assertTrue(until { slider(verticalLabel)?.rangeInfo?.current == WorkspacePadding.MEDIUM_12.dp.toFloat() })
            val cancel = context.getString(R.string.settings_workspace_grid_cancel)
            assertTrue(until { namedClickable(cancel) != null })
            assertTrue(requireNotNull(namedClickable(cancel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { slider(horizontalLabel) == null })
            assertEquals(WorkspacePadding.NONE to WorkspacePadding.NONE, preferences.homePadding)
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { slider(horizontalLabel)?.rangeInfo?.current == 0f && slider(verticalLabel)?.rangeInfo?.current == 0f })
            setSlider(horizontalLabel, WorkspacePadding.MEDIUM_12)
            setSlider(verticalLabel, WorkspacePadding.LARGE_16)
            val ok = context.getString(R.string.drawer_groups_ok)
            assertTrue(requireNotNull(namedClickable(ok)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.homePadding == (WorkspacePadding.MEDIUM_12 to WorkspacePadding.LARGE_16) })
            val summary = context.getString(R.string.settings_padding_summary,
                context.getString(R.string.settings_padding_medium), context.getString(R.string.settings_padding_large))
            assertTrue(until { find { it.text?.toString()?.contains(summary) == true } != null })
            scenario.recreate()
            assertTrue(until { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                slider(horizontalLabel)?.rangeInfo?.current == WorkspacePadding.MEDIUM_12.dp.toFloat() &&
                    slider(verticalLabel)?.rangeInfo?.current == WorkspacePadding.LARGE_16.dp.toFloat()
            })
        }
    }

    @Test
    fun wallpaperSearchDropdownAppliesImmediatelyAndDismissesWithoutChanges() {
        val preferences = WorkspacePreferences(context)
        preferences.wallpaperScroll = WallpaperScroll.ON
        val title = context.getString(R.string.settings_wallpaper_scroll)
        val on = context.getString(R.string.settings_wallpaper_scroll_on)
        val off = context.getString(R.string.settings_wallpaper_scroll_off)
        val reverse = context.getString(R.string.settings_wallpaper_scroll_reverse)
        val labels = listOf(on, off, reverse)
        fun row() = find {
            it.contentDescription?.toString() == title && it.clickableAncestor() != null
        }?.clickableAncestor()
        fun choice(label: String) = find {
            it.contentDescription?.toString() == label
        }
        fun popupGone() = labels.all { choice(it) == null }
        fun selected(label: String) = choice(label)?.let { it.isSelected || (it.isCheckable && it.isChecked) } == true
        fun open() {
            assertTrue(until { row() != null })
            assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { labels.all { choice(it) != null } })
        }
        fun rowState(label: String) = row()?.let {
            AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == label
        } == true
        fun choose(label: String, mode: WallpaperScroll) {
            open()
            val option = requireNotNull(choice(label))
            assertTrue(option.isClickable)
            assertTrue(option.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.wallpaperScroll == mode && popupGone() && rowState(label) })
        }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
            assertTrue(until { rowState(on) })
            open()
            val bounds = labels.map { Rect().also(requireNotNull(choice(it))::getBoundsInScreen) }
            val minTouch = (48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue(bounds.all { it.width() >= minTouch && it.height() >= minTouch })
            assertTrue(bounds.zipWithNext().all { (first, second) -> first.bottom <= second.top })
            assertTrue(selected(on))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { popupGone() && rowState(on) })
            assertEquals(WallpaperScroll.ON, preferences.wallpaperScroll)

            open()
            val popupBounds = Rect().also(requireNotNull(choice(on))::getBoundsInScreen)
            val displayWidth = context.resources.displayMetrics.widthPixels
            val x = if (popupBounds.centerX() < displayWidth / 2) displayWidth - 1f else 0f
            val y = popupBounds.exactCenterY()
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, x, y, 0)
            try {
                assertTrue(automation.injectInputEvent(down, true))
                assertTrue(automation.injectInputEvent(up, true))
            } finally {
                down.recycle()
                up.recycle()
            }
            assertTrue(until { popupGone() && rowState(on) })
            assertEquals(WallpaperScroll.ON, preferences.wallpaperScroll)

            choose(off, WallpaperScroll.OFF)
            choose(on, WallpaperScroll.ON)
            choose(reverse, WallpaperScroll.REVERSE)
            scenario.recreate()
            assertTrue(until { preferences.wallpaperScroll == WallpaperScroll.REVERSE && rowState(reverse) })
            open()
            assertTrue(until { selected(reverse) })
        }
    }

    @Test
    fun transitionSearchRestoresDraftAndCancelBackAndOkHaveDistinctEffects() = automation.withFocusedSettingsWindow {
        val preferences = WorkspacePreferences(context)
        preferences.pageTransition = PageTransition.SIMPLE
        val title = context.getString(R.string.settings_page_transition)
        val cancel = context.getString(R.string.settings_workspace_grid_cancel)
        val ok = context.getString(R.string.drawer_groups_ok)
        fun choice(label: Int): AccessibilityNodeInfo? {
            val text = context.getString(label)
            if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
            var node = find {
                it.text?.toString()?.lineSequence()?.any { line -> line == text } == true
            }
            while (node != null) {
                if (!node.refresh()) return null
                if (node.isCheckable) return node
                node = node.parent
            }
            return null
        }
        fun reveal(label: Int): AccessibilityNodeInfo? {
            repeat(30) {
                choice(label)?.let { return it }
                find { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(80)
            }
            return null
        }
        fun choose(label: Int) {
            val row = requireNotNull(reveal(label))
            assertFalse(row.isChecked)
            assertTrue(row.isClickable)
            assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("${context.getString(label)} must be checked", until { choice(label)?.isChecked == true })
        }
        fun open() {
            assertTrue(until { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedClickable(cancel) != null })
        }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
            open()
            assertTrue(requireNotNull(reveal(R.string.page_effect_simple)).isChecked)
            choose(R.string.page_effect_cube)
            assertEquals(PageTransition.SIMPLE, preferences.pageTransition)

            scenario.recreate()
            assertTrue("Recreation must retain the open dialog and its draft", until {
                choice(R.string.page_effect_cube)?.isChecked == true && namedClickable(cancel) != null
            })
            assertEquals(PageTransition.SIMPLE, preferences.pageTransition)
            assertTrue(requireNotNull(namedClickable(cancel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedClickable(cancel) == null })
            assertEquals(PageTransition.SIMPLE, preferences.pageTransition)

            open()
            assertTrue(requireNotNull(reveal(R.string.page_effect_simple)).isChecked)
            choose(R.string.page_effect_cube)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { namedClickable(cancel) == null })
            assertEquals(PageTransition.SIMPLE, preferences.pageTransition)

            open()
            assertTrue(requireNotNull(reveal(R.string.page_effect_simple)).isChecked)
            choose(R.string.page_effect_cube)
            assertTrue(requireNotNull(namedClickable(ok)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.pageTransition == PageTransition.CUBE && namedClickable(ok) == null })
            scenario.recreate()
            open()
            assertTrue(requireNotNull(reveal(R.string.page_effect_cube)).isChecked)
        }
    }

    @Test
    fun frequentAppsSearchUpdatesAndRestoresTheRealDrawerSwitch() {
        val preferences = DrawerPreferences(context)
        preferences.showFrequentApps = true
        val title = context.getString(R.string.settings_drawer_frequent_apps)
        val summary = context.getString(R.string.settings_drawer_frequent_apps_detail)
        val highlight = context.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(summary) != null })
            assertTrue(requireNotNull(namedClickable(summary)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                searchControl(R.string.settings_drawer_frequent_apps)?.isChecked == true &&
                    find { it.text?.toString() == highlight } != null
            })
            assertTrue(requireNotNull(searchControl(R.string.settings_drawer_frequent_apps)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !preferences.showFrequentApps && searchControl(R.string.settings_drawer_frequent_apps)?.isChecked == false })
            scenario.recreate()
            assertTrue(until {
                searchControl(R.string.settings_drawer_frequent_apps)?.isChecked == false &&
                    find { it.text?.toString() == highlight } != null
            })
            preferences.showFrequentApps = true
            assertTrue(until { searchControl(R.string.settings_drawer_frequent_apps)?.isChecked == true })
        }
    }

    @Test
    fun frequentShortcutsSearchPersistsIndependentlyOfDrawerAppsAndFeed() {
        val drawer = DrawerPreferences(context)
        val feed = FeedPreferences(context)
        drawer.showFrequentApps = true
        feed.showFrequentShortcuts = true
        assertTrue(raw.edit().remove(DrawerPreferences.SHOW_FREQUENT_SHORTCUTS).commit())
        val target = R.string.settings_drawer_frequent_shortcuts
        val title = context.getString(target)
        val summary = context.getString(R.string.settings_drawer_frequent_shortcuts_detail)
        val highlight = context.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(summary) != null })
            assertTrue(requireNotNull(namedClickable(summary)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(target)?.isChecked == true && find { it.text?.toString() == highlight } != null })
            assertTrue(requireNotNull(searchControl(target)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !drawer.showFrequentShortcuts && searchControl(target)?.isChecked == false })
            assertTrue(drawer.showFrequentApps)
            assertTrue(feed.showFrequentShortcuts)
            scenario.recreate()
            assertTrue(until { searchControl(target)?.isChecked == false && find { it.text?.toString() == highlight } != null })
            assertFalse(DrawerPreferences(context).showFrequentShortcuts)
            drawer.showFrequentApps = false
            feed.showFrequentShortcuts = false
            drawer.showFrequentShortcuts = true
            assertTrue(until { searchControl(target)?.isChecked == true })
            assertFalse(drawer.showFrequentApps)
            assertFalse(feed.showFrequentShortcuts)
        }
    }

    @Test
    fun fastScrollbarSearchAndDeepLinkOperateThePersistedSwitch() {
        val preferences = DrawerPreferences(context)
        preferences.fastScrollbar = true
        val title = context.getString(R.string.settings_drawer_fast_scrollbar)
        val highlight = context.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                searchControl(R.string.settings_drawer_fast_scrollbar)?.isChecked == true &&
                    find { it.text?.toString() == highlight } != null
            })
            assertTrue(requireNotNull(searchControl(R.string.settings_drawer_fast_scrollbar)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !preferences.fastScrollbar && searchControl(R.string.settings_drawer_fast_scrollbar)?.isChecked == false })
            scenario.recreate()
            assertTrue(until {
                searchControl(R.string.settings_drawer_fast_scrollbar)?.isChecked == false &&
                    find { it.text?.toString() == highlight } != null
            })
            preferences.fastScrollbar = true
            assertTrue(until { searchControl(R.string.settings_drawer_fast_scrollbar)?.isChecked == true })
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use {
            assertTrue(revealDrawer { searchControl(R.string.settings_drawer_fast_scrollbar) != null })
            val control = requireNotNull(searchControl(R.string.settings_drawer_fast_scrollbar))
            assertTrue(control.isChecked)
            assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !preferences.fastScrollbar })
        }
    }

    @Test
    fun foldersFirstSearchUpdatesAndRestoresTheRealDrawerSwitch() {
        val preferences = DrawerPreferences(context)
        preferences.foldersFirst = false
        val title = context.getString(R.string.settings_drawer_folders_first)
        val highlight = context.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                searchControl(R.string.settings_drawer_folders_first)?.isChecked == false &&
                    find { it.text?.toString() == highlight } != null
            })
            assertTrue(requireNotNull(searchControl(R.string.settings_drawer_folders_first)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.foldersFirst && searchControl(R.string.settings_drawer_folders_first)?.isChecked == true })
            scenario.recreate()
            assertTrue(until {
                searchControl(R.string.settings_drawer_folders_first)?.isChecked == true &&
                    find { it.text?.toString() == highlight } != null
            })
            preferences.foldersFirst = false
            assertTrue(until { searchControl(R.string.settings_drawer_folders_first)?.isChecked == false })
        }
    }

    @Test
    fun workTabCheckboxSearchAndDeepLinkChangeThePersistedChoice() {
        val preferences = DrawerPreferences(context)
        preferences.workAppsInOwnTab = true
        val title = context.getString(R.string.settings_drawer_work_apps_in_own_tab)
        val highlight = context.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                searchControl(R.string.settings_drawer_work_apps_in_own_tab)?.isChecked == true &&
                    find { it.text?.toString() == highlight } != null
            })
            assertTrue(requireNotNull(searchControl(R.string.settings_drawer_work_apps_in_own_tab)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !preferences.workAppsInOwnTab && searchControl(R.string.settings_drawer_work_apps_in_own_tab)?.isChecked == false })
            scenario.recreate()
            assertTrue(until {
                searchControl(R.string.settings_drawer_work_apps_in_own_tab)?.isChecked == false &&
                    find { it.text?.toString() == highlight } != null
            })
            preferences.workAppsInOwnTab = true
            assertTrue(until { searchControl(R.string.settings_drawer_work_apps_in_own_tab)?.isChecked == true })
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use {
            assertTrue(revealDrawer { searchControl(R.string.settings_drawer_work_apps_in_own_tab) != null })
            val control = requireNotNull(searchControl(R.string.settings_drawer_work_apps_in_own_tab))
            assertTrue(control.isCheckable)
            assertTrue(control.isChecked)
            assertTrue(control.isClickable)
            assertEquals("android.widget.CheckBox", control.className?.toString())
            val bounds = Rect().also(control::getBoundsInScreen)
            val minimumSize = (48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue(bounds.width() >= minimumSize)
            assertTrue(bounds.height() >= minimumSize)
            assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !preferences.workAppsInOwnTab })
        }
    }

    @Test
    fun smartFoldersSearchOpensAndRestoresTheRealDrawerSwitch() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val title = context.getString(R.string.settings_smart_folders)
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.settings_smart_folders) != null })
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
            scenario.recreate()
            assertTrue(until { searchControl(R.string.settings_smart_folders) != null })
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
        }
    }

    @Test
    fun drawerIconSizeSearchRevealsTheControlAndSurvivesRecreation() {
        val title = context.getString(R.string.settings_drawer_icon_size)
        val highlight = context.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            fun revealed(): Boolean {
                val slider = find { it.rangeInfo != null && it.contentDescription?.toString() == title } ?: return false
                val scroll = find { it.isScrollable } ?: return false
                val area = Rect().also(scroll::getBoundsInScreen)
                val target = Rect().also(slider::getBoundsInScreen)
                return !target.isEmpty && target.top >= area.top && target.bottom <= area.bottom &&
                    find { it.text?.toString() == highlight } != null
            }
            assertTrue("Search must reveal the highlighted drawer slider", until { revealed() })
            scenario.recreate()
            assertTrue("The drawer search target must survive recreation", until { revealed() })
        }
    }

    @Test
    fun drawerMatchAndHideSearchTargetsSurviveRecreation() {
        val cases = listOf(R.string.settings_drawer_follow_home, R.string.settings_hide_drawer_apps)
        val highlight = context.getString(R.string.settings_search_match)
        for (target in cases) {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                val searchTitle = context.getString(target)
                assertTrue(until { find { it.isEditable }?.setQuery(searchTitle) == true })
                assertTrue(scrollUntil { namedClickable(searchTitle) != null })
                assertTrue(requireNotNull(namedClickable(searchTitle)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                fun targetControl(): AccessibilityNodeInfo? {
                    val visibleTitle = context.getString(
                        if (target == R.string.settings_drawer_follow_home) R.string.settings_drawer_match_desktop
                        else R.string.settings_hide_drawer_apps,
                    )
                    return if (target == R.string.settings_drawer_follow_home) {
                        find {
                            (it.text?.toString()?.contains(visibleTitle) == true || it.contentDescription?.toString()?.contains(visibleTitle) == true) && it.checkableAncestor() != null
                        }?.checkableAncestor()
                    } else namedClickable(visibleTitle)
                }
                assertTrue(until { targetControl() != null && find { it.text?.toString() == highlight } != null })
                if (target == R.string.settings_hide_drawer_apps) {
                    assertEquals(
                        context.getString(R.string.settings_group_expanded),
                        AccessibilityNodeInfoCompat.wrap(requireNotNull(targetControl())).stateDescription?.toString(),
                    )
                }
                scenario.recreate()
                assertTrue(until { targetControl() != null && find { it.text?.toString() == highlight } != null })
            }
        }
    }

    @Test
    fun drawerLabelsAreIndependentAndSurviveRecreation() {
        val drawerPreferences = DrawerPreferences(context)
        val appearance = AppearancePreferences(context)
        appearance.showAppNames = true
        drawerPreferences.labelStyle = drawerPreferences.labelStyle.copy(visible = true)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val label = context.getString(R.string.settings_section_label)
            fun control(): AccessibilityNodeInfo? = find {
                (it.text?.toString()?.contains(label) == true || it.contentDescription?.toString()?.contains(label) == true) && it.checkableAncestor() != null
            }?.checkableAncestor()
            assertTrue(scrollUntil { control() != null })
            assertTrue(requireNotNull(control()).isChecked)
            assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !drawerPreferences.labelStyle.visible })
            assertTrue(appearance.showAppNames)
            scenario.recreate()
            assertTrue(scrollUntil { control() != null })
            assertFalse(requireNotNull(control()).isChecked)
            assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { drawerPreferences.labelStyle.visible })
            appearance.showAppNames = false
            assertTrue(drawerPreferences.labelStyle.visible)
        }
    }

    @Test
    fun drawerLabelSearchOpensTheIndependentExpandedControl() {
        DrawerPreferences(context).let { it.labelStyle = it.labelStyle.copy(visible = true) }
        val targets = listOf(
            R.string.settings_label_font_size,
            R.string.settings_label_font,
            R.string.settings_label_shadow,
            R.string.settings_label_single_line,
        )
        val detail = context.getString(R.string.settings_drawer_labels_detail)
        val highlight = context.getString(R.string.settings_search_match)
        for (target in targets) {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                val title = context.getString(target)
                assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
                fun result() = find { it.text?.toString()?.lineSequence()?.any { line -> line == detail } == true && it.clickableAncestor() != null }?.clickableAncestor()
                assertTrue(scrollUntil { result() != null })
                assertTrue(requireNotNull(result()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                fun control() = find {
                    it.isEnabled && (it.text?.toString() == title || it.contentDescription?.toString() == title)
                }
                fun highlighted() = find { it.text?.toString() == highlight } != null
                assertTrue(until { control() != null && highlighted() })
                scenario.recreate()
                assertTrue(until { control() != null && highlighted() })
            }
        }
        ActivityScenario.launch(SettingsActivity::class.java).use {
            val title = context.getString(R.string.settings_drawer_labels)
            val label = context.getString(R.string.settings_section_label)
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                find { node ->
                    (node.text?.toString()?.contains(label) == true || node.contentDescription?.toString()?.contains(label) == true) &&
                        node.checkableAncestor() != null
                } != null && find { node -> node.text?.toString() == highlight } != null
            })
        }
    }

    @Test
    fun drawerColorsOpenRealEditorAndReturnToDrawer() = automation.withFocusedSettingsWindow {
        val preferences = SurfaceStylePreferences(context)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val colors = context.getString(R.string.settings_style_colors)
            assertTrue(scrollUntil { namedClickable(colors) != null })
            assertTrue(requireNotNull(namedClickable(colors)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val custom = context.getString(R.string.settings_style_custom_color)
            assertTrue(scrollUntil { namedClickable(custom) != null })
            assertTrue(requireNotNull(namedClickable(custom)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            enterAndSaveColor(scenario, "336699")
            assertTrue(until { preferences.get(StyleSurface.DRAWER).surface == 0xFF336699.toInt() })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            val style = context.getString(R.string.settings_drawer_style)
            val returnedToDrawer = revealDrawer {
                find { node -> node.contentDescription?.toString() == style && node.clickableAncestor() != null } != null
            }
            assertTrue(if (returnedToDrawer) "" else "Drawer style control was not reachable:\n${visibleTree()}", returnedToDrawer)
            scenario.recreate()
            assertEquals(0xFF336699.toInt(), preferences.get(StyleSurface.DRAWER).surface)
        }
    }

    @Test
    fun preciseDesktopChangesPropagateToHomeDockAndDrawerLive() {
        val workspace = WorkspacePreferences(context)
        val dock = DockPreferences(raw) { false }
        val drawer = DrawerPreferences(context)
        workspace.iconScalePercent = 125
        dock.iconScalePercent = 117
        dock.followsHomeIconScale = true
        drawer.iconScalePercent = 119
        drawer.followsHomeIconScale = true
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { activity ->
                val homeView = activity.findViewById<WorkspaceView>(R.id.workspace)
                val dockView = activity.findViewById<DockView>(R.id.dock)
                val drawerView = activity.findViewById<DrawerView>(R.id.drawer)
                assertEquals(1.25f, homeView.iconScale, .001f)
                assertEquals(1.25f, dockView.iconScale, .001f)
                assertEquals(1.25f, drawerView.iconScale, .001f)
                workspace.iconScalePercent = 126
                assertEquals(1.26f, homeView.iconScale, .001f)
                assertEquals(1.26f, dockView.iconScale, .001f)
                assertEquals(1.26f, drawerView.iconScale, .001f)
                workspace.iconScalePercent = 214
                assertEquals(2.14f, homeView.iconScale, .001f)
                assertEquals(2.14f, dockView.iconScale, .001f)
                assertEquals(2.14f, drawerView.iconScale, .001f)
                dock.followsHomeIconScale = false
                drawer.followsHomeIconScale = false
                assertEquals(1.17f, dockView.iconScale, .001f)
                assertEquals(1.19f, drawerView.iconScale, .001f)
                dock.iconScalePercent = 155
                drawer.iconScalePercent = 156
                assertEquals(1.55f, dockView.iconScale, .001f)
                assertEquals(1.56f, drawerView.iconScale, .001f)
            }
        }
    }

    @Test
    fun drawerScaleCheckboxPersistsLinkedAndIndependentValues() {
        val workspace = WorkspacePreferences(context)
        val drawer = DrawerPreferences(context)
        workspace.iconScalePercent = 120
        drawer.iconScalePercent = 80
        drawer.followsHomeIconScale = true
        assertTrue(raw.edit().putBoolean("gesture_hint_shown", true).commit())
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        val match = context.getString(R.string.settings_drawer_match_desktop)
        val size = context.getString(R.string.settings_drawer_icon_size)
        val plus = context.getString(R.string.settings_icon_size_increase)
        fun checkbox(): AccessibilityNodeInfo? = find {
            (it.text?.toString()?.contains(match) == true || it.contentDescription?.toString()?.contains(match) == true) &&
                it.checkableAncestor() != null
        }?.checkableAncestor()
        fun slider(): AccessibilityNodeInfo? = find {
            it.rangeInfo != null && it.contentDescription?.toString() == size
        }
        fun increase(): AccessibilityNodeInfo? = find {
            it.contentDescription?.toString() == plus && it.clickableAncestor() != null
        }?.clickableAncestor()
        fun assertHomeScale(expected: Float) {
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                assertTrue("Home drawer did not use icon scale $expected", until {
                    var matches = false
                    home.onActivity { matches = it.findViewById<DrawerView>(R.id.drawer).iconScale == expected }
                    matches
                })
            }
        }

        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            assertTrue(revealDrawer { checkbox() != null })
            assertTrue(requireNotNull(checkbox()).isChecked)
            assertTrue(revealDrawer { slider() != null })
            assertFalse(requireNotNull(slider()).isEnabled)
            assertEquals(120f, requireNotNull(slider()).rangeInfo.current, .001f)
            assertTrue(revealDrawer { checkbox() != null })
            assertTrue(requireNotNull(checkbox()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !drawer.followsHomeIconScale })
            var lastSliderObservation = "not visible"
            val unlinkedSliderVisible = revealDrawer {
                slider()?.let {
                    val bounds = Rect().also(it::getBoundsInScreen)
                    lastSliderObservation = "enabled=${it.isEnabled}, current=${it.rangeInfo.current}, bounds=$bounds"
                    it.isEnabled && it.rangeInfo.current == 80f
                } == true
            }
            assertTrue(
                if (unlinkedSliderVisible) "" else "Unlinked slider was not enabled at 80%; saved=${drawer.iconScalePercent}, followsHome=${drawer.followsHomeIconScale}, lastSliderObservation=$lastSliderObservation\n${visibleTree()}",
                unlinkedSliderVisible,
            )
            assertTrue(revealDrawer { increase() != null })
            assertTrue(requireNotNull(increase()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { drawer.iconScalePercent == 81 })
            assertTrue(revealDrawer { checkbox() != null })
            assertTrue(requireNotNull(checkbox()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { drawer.followsHomeIconScale && drawer.iconScalePercent == 81 })
            assertTrue(revealDrawer { slider()?.let { !it.isEnabled && it.rangeInfo.current == 120f } == true })
            scenario.recreate()
            assertTrue(revealDrawer { checkbox() != null })
            assertTrue(requireNotNull(checkbox()).isChecked)
        }
        assertHomeScale(1.2f)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val matchVisible = revealDrawer { checkbox() != null }
            assertTrue(if (matchVisible) "" else "Match desktop checkbox was not reachable:\n${visibleTree()}", matchVisible)
            assertTrue(requireNotNull(checkbox()).isChecked)
            assertTrue(requireNotNull(checkbox()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !drawer.followsHomeIconScale && drawer.iconScalePercent == 81 })
            assertTrue(revealDrawer { slider()?.let { it.isEnabled && it.rangeInfo.current == 81f } == true })
            scenario.recreate()
            assertTrue(revealDrawer { slider()?.let { it.isEnabled && it.rangeInfo.current == 81f } == true })
        }
        assertHomeScale(.81f)
    }

    @Test
    fun drawerGridSearchDraftCancellationAndRecreationAreAtomic() {
        val preferences = DrawerPreferences(context)
        val original = DrawerGrid(6, 5, 5, 6)
        preferences.grid = original
        val title = context.getString(R.string.settings_drawer_grid)
        val orientation = context.getString(R.string.settings_drawer_grid_orientation) + ":"
        fun choose(landscape: Boolean) {
            fun control() = find {
                it.contentDescription?.toString()?.startsWith(orientation) == true && it.clickableAncestor() != null
            }?.clickableAncestor()
            assertTrue(revealDrawer { control() != null })
            assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val label = context.getString(if (landscape) R.string.settings_drawer_grid_landscape else R.string.settings_drawer_grid_portrait)
            fun option(): AccessibilityNodeInfo? {
                if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                return find {
                    it.contentDescription?.toString() == label && it.clickableAncestor() != null
                }?.clickableAncestor()
            }
            val optionVisible = until { option() != null }
            assertTrue(if (optionVisible) "" else "Orientation option was not visible:\n${visibleTree()}", optionVisible)
            assertTrue(requireNotNull(option()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val selectionVisible = until {
                if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                find {
                    it.contentDescription?.toString() == "$orientation $label" && it.clickableAncestor() != null
                } != null
            }
            assertTrue(if (selectionVisible) "" else "Selected orientation was not visible:\n${visibleTree()}", selectionVisible)
        }
        fun diagram(rows: Int, columns: Int): Boolean = revealDrawer {
            find {
                it.contentDescription?.toString() == context.getString(R.string.settings_drawer_grid_description, rows, columns)
            } != null
        }
        fun node(id: Int) = find { it.contentDescription?.toString() == context.getString(id) }
        fun step(id: Int) {
            val visible = revealDrawer { node(id) != null }
            assertTrue(if (visible) "" else "Grid control was not reachable:\n${visibleTree()}", visible)
            assertTrue(requireNotNull(node(id)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            instrumentation.waitForIdleSync()
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
            assertTrue(until { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))

            choose(false)
            step(R.string.settings_drawer_grid_more_columns)
            assertTrue(diagram(6, 6))
            assertEquals(original, preferences.grid)
            scenario.recreate()
            assertTrue(diagram(6, 6))
            choose(true)
            step(R.string.settings_drawer_grid_less_rows)
            assertTrue(diagram(4, 6))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertEquals(original, preferences.grid)

            assertTrue(until { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            choose(false)
            step(R.string.settings_drawer_grid_more_rows)
            assertTrue(diagram(7, 5))
            assertEquals(original, preferences.grid)
            val cancel = context.getString(android.R.string.cancel)
            assertTrue(revealDrawer { namedClickable(cancel) != null })
            assertTrue(requireNotNull(namedClickable(cancel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(original, preferences.grid)

            assertTrue(until { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            choose(false)
            repeat(4) { step(R.string.settings_drawer_grid_less_columns) }
            assertTrue(diagram(6, 1))
            assertTrue(revealDrawer {
                find {
                    it.contentDescription == context.getString(R.string.settings_drawer_grid_less_columns) && !it.isEnabled
                } != null
            })
            choose(true)
            repeat(7) { step(R.string.settings_drawer_grid_more_rows) }
            assertTrue(diagram(12, 6))
            assertTrue(revealDrawer {
                find {
                    it.contentDescription == context.getString(R.string.settings_drawer_grid_more_rows) && !it.isEnabled
                } != null
            })
            assertTrue(revealDrawer { node(R.string.settings_drawer_grid_less_rows) != null })
            val bounds = Rect().also(requireNotNull(node(R.string.settings_drawer_grid_less_rows))::getBoundsInScreen)
            val minTouch = (48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue(bounds.width() >= minTouch && bounds.height() >= minTouch)
            val ok = context.getString(android.R.string.ok)
            assertTrue(revealDrawer { namedClickable(ok) != null })
            assertTrue(requireNotNull(namedClickable(ok)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.grid == DrawerGrid(6, 1, 12, 6) })
            scenario.recreate()
            assertEquals(DrawerGrid(6, 1, 12, 6), preferences.grid)
        }
    }

    @Test
    fun drawerStyleSearchDropdownPersistsEveryLayoutAndUpdatesHome() = automation.withFocusedSettingsWindow {
        val preferences = DrawerPreferences(context)
        preferences.layoutMode = DrawerLayoutMode.GRID
        assertTrue(raw.edit().putBoolean("gesture_hint_shown", true).commit())
        val searchTitle = context.getString(R.string.settings_drawer_layout)
        val styleTitle = context.getString(R.string.settings_drawer_style)
        val highlight = context.getString(R.string.settings_search_match)
        val choices = listOf(
            DrawerLayoutMode.GRID to R.string.settings_drawer_layout_grid,
            DrawerLayoutMode.LIST to R.string.settings_drawer_layout_list,
            DrawerLayoutMode.PAGED to R.string.settings_drawer_layout_paged,
        )
        for ((mode, labelId) in choices) {
            val label = context.getString(labelId)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                assertTrue(until { find { it.isEditable }?.setQuery(searchTitle) == true })
                assertTrue(scrollUntil { namedClickable(searchTitle) != null })
                assertTrue(requireNotNull(namedClickable(searchTitle)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                fun control(): AccessibilityNodeInfo? = find {
                    it.contentDescription?.toString() == styleTitle && it.clickableAncestor() != null
                }?.clickableAncestor()
                val targetVisible = until { control() != null && find { it.text?.toString() == highlight } != null }
                assertTrue(
                    if (targetVisible) "" else "Drawer style search did not reveal its highlighted dropdown:\n${visibleTree()}",
                    targetVisible,
                )
                val selector = requireNotNull(control())
                assertTrue(selector.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                fun option(): AccessibilityNodeInfo? = find { node ->
                    node.windowId != selector.windowId && node.text?.toString() == label && node.clickableAncestor() != null
                }?.clickableAncestor()
                val popupVisible = until { option() != null }
                assertTrue(if (popupVisible) "" else "Drawer style popup did not expose $label:\n${visibleTree()}", popupVisible)
                assertTrue(requireNotNull(option()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                // The first option may already be selected. Wait for the popup window to close.
                val selected = until {
                    preferences.layoutMode == mode && option() == null &&
                        drawerChoiceShows(R.string.settings_drawer_style, labelId)
                }
                assertTrue(if (selected) "" else "Drawer style did not return to $mode:\n${visibleTree()}", selected)
                scenario.recreate()
                val selectionRestored = until { drawerChoiceShows(R.string.settings_drawer_style, labelId) }
                assertTrue(
                    if (selectionRestored) "" else "Drawer style selection $mode did not survive recreation:\n${visibleTree()}",
                    selectionRestored,
                )
            }
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                assertTrue("Home drawer did not use $mode", until {
                    var matches = false
                    home.onActivity { matches = it.findViewById<DrawerView>(R.id.drawer).layoutMode == mode }
                    matches
                })
            }
        }
    }

    @Test
    fun drawerTransitionSearchDiscardsCancelledChoiceAndPersistsConfirmedChoice() = automation.withFocusedSettingsWindow {
        assertTrue(raw.edit().remove(DrawerPreferences.TRANSITION).commit())
        val preferences = DrawerPreferences(context)
        val target = R.string.settings_drawer_transition
        val cancel = context.getString(R.string.settings_workspace_grid_cancel)
        val ok = context.getString(R.string.drawer_groups_ok)
        fun open(expected: DrawerTransition) {
            assertTrue(until { drawerChoiceShows(target, expected.title) })
            assertTrue(requireNotNull(describedClickable(target)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedClickable(cancel) != null })
            assertTrue(scrollUntil { namedSelected(context.getString(expected.title)) != null })
        }
        fun choose(effect: DrawerTransition) {
            val label = context.getString(effect.title)
            assertTrue(scrollUntil { namedClickable(label) != null })
            assertTrue(requireNotNull(namedClickable(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(label) != null })
            assertTrue(namedSelected(context.getString(DrawerTransition.SLIDE_UP.title)) == null)
            assertEquals(DrawerTransition.SLIDE_UP, preferences.transition)
        }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            revealDrawerChoiceFromSearch(target)
            open(DrawerTransition.SLIDE_UP)
            choose(DrawerTransition.ZOOM)
            assertTrue(requireNotNull(namedClickable(cancel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedClickable(cancel) == null })
            assertEquals(DrawerTransition.SLIDE_UP, preferences.transition)

            open(DrawerTransition.SLIDE_UP)
            choose(DrawerTransition.FADE)
            assertTrue(requireNotNull(namedClickable(ok)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.transition == DrawerTransition.FADE && namedClickable(ok) == null })
            scenario.recreate()
            open(DrawerTransition.FADE)
            assertEquals(DrawerTransition.FADE, DrawerPreferences(context).transition)
        }
    }

    @Test
    fun malformedDrawerSearchAppearanceFallsBackWithoutChangingPlacement() {
        val preferences = DrawerPreferences(context)
        preferences.searchBarPlacement = DrawerTabBarPlacement.BOTTOM
        for (invalid in listOf("70,true", "40,false,true,23", "101,false,false,9", "0,false,yes,0", "-1,true,true,0")) {
            raw.edit().putString(DrawerPreferences.SEARCH_APPEARANCE, invalid).apply()
            assertEquals(invalid, DrawerSearchAppearance.Default, preferences.searchAppearance)
        }
        val transparent = DrawerSearchAppearance(100, radiusDp = 0)
        preferences.searchAppearance = transparent
        assertEquals(transparent, DrawerPreferences(context).searchAppearance)
        preferences.searchAppearance = DrawerSearchAppearance.Default
        assertEquals(DrawerSearchAppearance.Default, DrawerPreferences(context).searchAppearance)
        assertEquals(DrawerTabBarPlacement.BOTTOM, preferences.searchBarPlacement)
    }

    @Test
    fun drawerSearchGearEditsAppearanceAndReturnsToPlacement() = automation.withFocusedSettingsWindow {
        val preferences = DrawerPreferences(context)
        preferences.searchBarPlacement = DrawerTabBarPlacement.TOP
        preferences.searchAppearance = DrawerSearchAppearance(shadow = false)
        val placement = R.string.settings_drawer_search_placement
        val gear = R.string.settings_drawer_search_customize
        fun adjust(id: Int, value: Int) {
            val title = context.getString(id)
            fun slider() = find { it.rangeInfo != null && it.contentDescription?.toString() == title }
            assertTrue("Missing $title slider", scrollUntil { slider() != null })
            assertTrue(requireNotNull(slider()).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value.toFloat()) }))
            assertTrue("$title not updated", until { slider()?.rangeInfo?.current == value.toFloat() })
        }
        fun enable(id: Int) {
            assertTrue(context.getString(id), scrollUntil { searchControl(id) != null })
            assertTrue(requireNotNull(searchControl(id)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(id)?.isChecked == true })
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            revealDrawerChoiceFromSearch(placement)
            assertTrue(until { describedClickable(gear) != null })
            assertTrue(requireNotNull(describedClickable(gear)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { describedClickable(gear) == null && drawerChoiceShows(placement, DrawerTabBarPlacement.TOP.title) })
            assertTrue(requireNotNull(describedClickable(placement)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val bottom = context.getString(DrawerTabBarPlacement.BOTTOM.title)
            assertTrue(until { namedClickable(bottom) != null })
            assertTrue(requireNotNull(namedClickable(bottom)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { drawerChoiceShows(placement, DrawerTabBarPlacement.BOTTOM.title) })
            val colors = context.getString(R.string.settings_style_colors)
            val text = context.getString(R.string.settings_style_text)
            assertTrue(scrollUntil { namedClickable(colors) != null })
            assertTrue(requireNotNull(namedClickable(colors)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedClickable(text) != null })
            assertTrue(requireNotNull(namedClickable(text)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(text) != null })
            assertTrue(requireNotNull(namedClickable(colors)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(text) == null })
            adjust(R.string.settings_drawer_search_transparency, 40)
            enable(R.string.settings_label_shadow)
            adjust(R.string.settings_popup_corner_radius, 8)
            assertTrue(revealDrawer { searchControl(R.string.settings_drawer_search_wireframe) != null })
            enable(R.string.settings_drawer_search_wireframe)
            scenario.recreate()
            assertTrue(until { searchControl(R.string.settings_drawer_search_wireframe)?.isChecked == true })
            assertEquals(DrawerSearchAppearance(40, wireframe = true, shadow = true, radiusDp = 8),
                DrawerPreferences(context).searchAppearance)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue("Back must return to the drawer", scrollUntil {
                describedClickable(gear) != null && drawerChoiceShows(placement, DrawerTabBarPlacement.BOTTOM.title)
            })
        }
    }

    @Test
    fun drawerSearchBarPlacementSearchPersistsIndependentlyOfTabs() = automation.withFocusedSettingsWindow {
        val preferences = DrawerPreferences(context)
        preferences.tabBarPlacement = DrawerTabBarPlacement.NONE
        assertTrue(raw.edit().remove(DrawerPreferences.SEARCH_BAR_PLACEMENT).commit())
        val target = R.string.settings_drawer_search_placement
        val bottom = DrawerTabBarPlacement.BOTTOM
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            revealDrawerChoiceFromSearch(target)
            assertTrue(until { drawerChoiceShows(target, DrawerTabBarPlacement.TOP.title) })
            for (placement in listOf(DrawerTabBarPlacement.NONE, DrawerTabBarPlacement.TOP, bottom)) {
                val current = context.getString(preferences.searchBarPlacement.title)
                val label = context.getString(placement.title)
                assertTrue(requireNotNull(describedClickable(target)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Cannot select $label from $current", until {
                    namedSelected(current) != null && namedClickable(label)?.let {
                        it.refresh() && it.isEnabled && it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } == true
                })
                assertTrue(until { preferences.searchBarPlacement == placement && drawerChoiceShows(target, placement.title) })
                assertEquals(DrawerTabBarPlacement.NONE, preferences.tabBarPlacement)
            }
            scenario.recreate()
            assertTrue(until { drawerChoiceShows(target, bottom.title) })
            assertEquals(bottom, DrawerPreferences(context).searchBarPlacement)
            assertEquals(DrawerTabBarPlacement.NONE, preferences.tabBarPlacement)
        }
    }

    @Test
    fun drawerTabPlacementFromSettingsUpdatesHomeAndSurvivesRecreation() {
        DrawerPreferences(context).tabBarPlacement = DrawerTabBarPlacement.TOP
        assertTrue(raw.edit().putBoolean("gesture_hint_shown", true).commit())
        val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                fun tabsAfterResults(after: Boolean): Boolean {
                    var matches = false
                    home.onActivity { activity ->
                        val content = activity.findViewById<ViewGroup>(R.id.drawer_content)
                        val scroller = content.findViewById<View>(R.id.drawer_tabs_scroller)
                        val results = content.findViewById<View>(R.id.drawer_grid_scroll).parent as View
                        val parent = scroller.parent as? LinearLayout
                        if (parent != null && results.parent === parent && scroller.isShown) {
                            matches = (parent.indexOfChild(scroller) > parent.indexOfChild(results)) == after
                        }
                    }
                    return matches
                }
                home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(false) }
                assertTrue(until { tabsAfterResults(false) })
                home.onActivity {
                    it.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
                        .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName))
                }
                val settings = requireNotNull(monitor.waitForActivityWithTimeout(5_000))
                try {
                    val title = context.getString(R.string.settings_drawer_tab_bar_placement)
                    fun placementControl() = find {
                        it.contentDescription?.toString() == title && it.clickableAncestor() != null
                    }?.clickableAncestor()
                    assertTrue(scrollUntil { placementControl() != null })
                    assertTrue(requireNotNull(placementControl()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val bottom = context.getString(R.string.settings_drawer_tab_bar_bottom)
                    assertTrue(until { find { it.text?.toString() == bottom && it.clickableAncestor() != null } != null })
                    val option = requireNotNull(find { it.text?.toString() == bottom && it.clickableAncestor() != null }?.clickableAncestor())
                    assertTrue(option.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { DrawerPreferences(context).tabBarPlacement == DrawerTabBarPlacement.BOTTOM })
                } finally {
                    instrumentation.runOnMainSync { settings.finish() }
                }
                assertTrue(until { home.state == Lifecycle.State.RESUMED })
                assertTrue(until { tabsAfterResults(true) })
                home.recreate()
                home.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    if (!drawer.isShown) drawer.open(false)
                }
                assertTrue(until { tabsAfterResults(true) })
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun homeBarActionControlsReorderPersistAndMatchPreview() = automation.withFocusedSettingsWindow {
        val home = WorkspacePreferences(context)
        val drawer = DrawerPreferences(context)
        val drawerOptions = DrawerBarOptions(DrawerBarLogo.APPS, true, listOf(DrawerBarAction.DATE))
        drawer.barOptions = drawerOptions
        home.homeSearchBarActions = listOf(HomeBarAction.ASSISTANT)
        home.homeSearchGoogleInterface = false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen"))
            .setClass(context, SettingsActivity::class.java)
        fun click(label: String, node: () -> AccessibilityNodeInfo?) {
            assertTrue("Missing $label: ${visibleTree()}", scrollUntil { node() != null } || revealDrawer { node() != null })
            assertTrue(label, requireNotNull(node()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun control(id: Int): AccessibilityNodeInfo? {
            val label = context.getString(id)
            return find { it.text?.toString() == label && it.checkableAncestor() != null }?.checkableAncestor()
        }
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            click("Home appearance") { describedClickable(R.string.settings_home_search_appearance) }
            click("Weather") { control(R.string.drawer_bar_weather) }
            click("Voice") { control(R.string.drawer_bar_voice) }
            click("Date") { control(R.string.drawer_bar_date) }
            val voiceUp = context.getString(R.string.drawer_bar_move_up, context.getString(R.string.drawer_bar_voice))
            click(voiceUp) { find { it.contentDescription?.toString() == voiceUp }?.clickableAncestor() }
            val expected = listOf(HomeBarAction.ASSISTANT, HomeBarAction.VOICE, HomeBarAction.WEATHER, HomeBarAction.DATE)
            assertTrue(until { home.homeSearchBarActions == expected })
            click("Google search") { control(R.string.home_search_google_interface) }
            assertTrue(until { home.homeSearchGoogleInterface })
            assertEquals(drawerOptions, drawer.barOptions)
            fun previewMatches(): Boolean {
                var matches = false
                scenario.onActivity { activity ->
                    val preview = activity.window.decorView.findViewWithTag<LinearLayout>("home-search-style-preview")
                    val strip = preview?.findViewWithTag<ViewGroup>("home:bar-actions")
                    val row = strip?.getChildAt(0) as? LinearLayout
                    val date = preview?.findViewWithTag<View>("home:bar-action:DATE") as? HomeDateView
                    val prefix = date?.context?.getString(R.string.home_search_date_description, "")?.trim()
                    matches = row != null && (0 until row.childCount).map { row.getChildAt(it).tag } ==
                        expected.map { "home:bar-action:${it.name}" } && date != null && !date.isClickable && prefix != null &&
                        date.contentDescription?.toString()?.let { it.startsWith(prefix) && it.length > prefix.length } == true
                }
                return matches
            }
            assertTrue(until { previewMatches() })
            scenario.recreate()
            assertTrue(until { previewMatches() })
            assertEquals(expected, WorkspacePreferences(context).homeSearchBarActions)
            assertTrue(WorkspacePreferences(context).homeSearchGoogleInterface)
            click("Assistant") { control(R.string.settings_search_bar_assistant) }
            assertTrue(until { !home.searchBarAssistantEnabled && HomeBarAction.ASSISTANT !in home.homeSearchBarActions })
            assertEquals(drawerOptions, drawer.barOptions)
        }
    }

    @Test
    fun drawerBarOptionsRecoverUnknownActionsAndRemoveDefaults() {
        val preferences = DrawerPreferences(context)
        raw.edit().putString(DrawerPreferences.BAR_OPTIONS, "VESNA,true,VOICE,UNKNOWN,DATE,VOICE").apply()
        assertEquals(DrawerBarOptions(DrawerBarLogo.VESNA, true, listOf(DrawerBarAction.VOICE, DrawerBarAction.DATE)),
            preferences.barOptions)
        for (invalid in listOf("APP,true,STORE", "VESNA", "SEARCH,wrong,VOICE")) {
            raw.edit().putString(DrawerPreferences.BAR_OPTIONS, invalid).apply()
            assertEquals(invalid, DrawerBarOptions.Default, preferences.barOptions)
        }
        preferences.barOptions = DrawerBarOptions.Default
        assertFalse(raw.contains(DrawerPreferences.BAR_OPTIONS))
    }

    @Test
    fun drawerBarOptionsReorderAndReturnFromSearchSettings() = automation.withFocusedSettingsWindow {
        val preferences = DrawerPreferences(context)
        preferences.barOptions = DrawerBarOptions.Default
        preferences.searchBarPlacement = DrawerTabBarPlacement.NONE
        val gear = R.string.settings_drawer_search_customize
        val placement = R.string.settings_drawer_search_placement
        fun click(label: String, node: () -> AccessibilityNodeInfo?) {
            val found = scrollUntil { node() != null } || revealDrawer { node() != null }
            assertTrue(if (found) "" else "Missing $label: ${visibleTree()}", found)
            assertTrue(label, requireNotNull(node()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun enable(id: Int) = click(context.getString(id)) { searchControl(id) }
        val rootIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(rootIntent).use { scenario ->
            revealDrawerChoiceFromSearch(placement)
            click("Gear") { describedClickable(gear) }
            assertTrue(until { searchControl(R.string.settings_drawer_search_wireframe) != null })
            click("Logo") { describedClickable(R.string.drawer_bar_grid) }
            assertTrue(until { preferences.barOptions.logo == DrawerBarLogo.APPS })
            enable(R.string.drawer_bar_monochrome)
            assertTrue(until { preferences.barOptions.monochrome })
            enable(R.string.drawer_bar_weather)
            assertTrue(until { DrawerBarAction.WEATHER in preferences.barOptions.actions })
            enable(R.string.drawer_bar_voice)
            assertTrue(until { DrawerBarAction.VOICE in preferences.barOptions.actions })
            val up = context.getString(R.string.drawer_bar_move_up, context.getString(R.string.drawer_bar_voice))
            click(up) { find { it.contentDescription?.toString() == up }?.clickableAncestor() }
            val expected = DrawerBarOptions(DrawerBarLogo.APPS, true, listOf(DrawerBarAction.VOICE, DrawerBarAction.WEATHER))
            assertTrue("Reorder failed", until { preferences.barOptions == expected })
            click("Search settings") { namedClickable(context.getString(R.string.drawer_bar_search_settings)) }
            assertTrue("Search mode missing", until { modeControl() != null })
            scenario.recreate()
            assertTrue(until { modeControl() != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue("Did not return to editor", until { searchControl(R.string.settings_drawer_search_wireframe) != null })
            assertEquals(expected, DrawerPreferences(context).barOptions)
            assertEquals(DrawerTabBarPlacement.NONE, DrawerPreferences(context).searchBarPlacement)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue("Did not return to drawer", scrollUntil { describedClickable(gear) != null })
            for (nested in listOf(false, true)) {
                if (nested) revealDrawerChoiceFromSearch(placement)
                click("Gear") { describedClickable(gear) }
                assertTrue(until { searchControl(R.string.settings_drawer_search_wireframe) != null })
                if (nested) {
                    click("Search settings") { namedClickable(context.getString(R.string.drawer_bar_search_settings)) }
                    assertTrue(until { modeControl() != null })
                }
                scenario.onActivity { instrumentation.callActivityOnNewIntent(it, rootIntent) }
                assertTrue("A new root link must leave the editor", until { find { it.isEditable } != null && describedClickable(R.string.settings_back_to_root) == null && describedClickable(R.string.settings_style_back) == null })
            }
        }
    }

    @Test
    fun drawerTabPlacementSearchAndDeepLinkPersistTheChoice() = automation.withFocusedSettingsWindow {
        val preferences = DrawerPreferences(context)
        preferences.tabBarPlacement = DrawerTabBarPlacement.NONE
        val title = context.getString(R.string.settings_drawer_tab_bar_placement)
        fun placementControl() = find {
            it.contentDescription?.toString() == title && it.clickableAncestor() != null
        }?.clickableAncestor()

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
            assertTrue(scrollUntil { namedClickable(title) != null })
            assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { placementControl() != null })
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
            assertTrue(requireNotNull(placementControl()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val bottom = context.getString(R.string.settings_drawer_tab_bar_bottom)
            assertTrue(until { find { it.text?.toString() == bottom && it.clickableAncestor() != null } != null })
            val option = requireNotNull(find { it.text?.toString() == bottom && it.clickableAncestor() != null }?.clickableAncestor())
            assertTrue(option.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                preferences.tabBarPlacement == DrawerTabBarPlacement.BOTTOM &&
                    drawerChoiceShows(R.string.settings_drawer_tab_bar_placement, R.string.settings_drawer_tab_bar_bottom)
            })
            scenario.recreate()
            assertTrue(until { placementControl() != null })
            assertEquals(DrawerTabBarPlacement.BOTTOM, preferences.tabBarPlacement)
        }

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use {
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_drawer_icon_size_label) } != null })
            val initialTree = visibleTree()
            val scrollTrace = mutableListOf<String>()
            val reachable = scrollUntil(scrollTrace) { placementControl() != null }
            assertTrue(
                if (reachable) "" else "Expected $title; saved preference=${preferences.tabBarPlacement}\nInitial tree:\n$initialTree\nScroll trace:\n${scrollTrace.joinToString("\n")}\nFinal tree:\n${visibleTree()}",
                reachable,
            )
            assertEquals(
                context.getString(R.string.settings_drawer_tab_bar_bottom),
                AccessibilityNodeInfoCompat.wrap(requireNotNull(placementControl())).stateDescription?.toString(),
            )
        }
    }

    @Test
    fun implicitSearchDeepLinkOpensRealPage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/search"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
        assertEquals(context.packageName, context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use {
            assertTrue(until { modeControl() != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { find { it.isEditable } != null })
        }
    }

    @Test
    fun searchingForFeedOpensItsDirectoryPage() {
        ActivityScenario.launch(SettingsActivity::class.java).use {
            val feed = context.getString(R.string.feed_settings_title)
            assertTrue(until { find { it.isEditable }?.setQuery(feed) == true })
            assertTrue(scrollUntil { namedClickable(feed) != null })
            assertTrue(requireNotNull(namedClickable(feed)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
            assertTrue(find { it.text?.toString() == context.getString(R.string.settings_search_match) } == null)
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.feed_settings_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.isEditable } != null })
        }
    }

    @Test
    fun feedDirectoryOpensRealPreferencesAndEditorReturnsAcrossRecreation() {
        val preferences = FeedPreferences(context)
        val advancedId = R.string.feed_settings_advanced
        val edgeId = R.string.feed_settings_edge_swipe
        preferences.edgeSwipe = false
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val feed = context.getString(R.string.feed_settings_title)
            assertTrue(scrollUntil { namedClickable(feed) != null })
            val feedEntry = requireNotNull(namedClickable(feed))
            assertTrue(feedEntry.isEnabled)
            assertTrue(feedEntry.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(revealDrawer { describedClickable(advancedId) != null })
            val advanced = requireNotNull(describedClickable(advancedId))
            assertTrue(advanced.isEnabled)
            assertEquals(
                context.getString(R.string.settings_group_collapsed),
                AccessibilityNodeInfoCompat.wrap(advanced).stateDescription?.toString(),
            )
            assertTrue(advanced.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(revealDrawer { searchControl(edgeId) != null })
            val edge = requireNotNull(searchControl(edgeId))
            assertTrue(edge.isEnabled)
            assertFalse(edge.isChecked)
            assertTrue(edge.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.edgeSwipe && searchControl(edgeId)?.isChecked == true })

            scenario.recreate()
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(revealDrawer { describedClickable(advancedId) != null })
            assertEquals(
                context.getString(R.string.settings_group_expanded),
                AccessibilityNodeInfoCompat.wrap(requireNotNull(describedClickable(advancedId))).stateDescription?.toString(),
            )
            assertTrue(revealDrawer { searchControl(edgeId)?.isChecked == true })
            assertTrue(FeedPreferences(context).edgeSwipe)
            preferences.edgeSwipe = false
            assertTrue(until { searchControl(edgeId)?.isChecked == false })
            openFeedSearchStyle()
            val editor = context.getString(R.string.settings_style_feed_search)
            assertTrue(until { find { it.text?.toString() == editor } != null })
            scenario.recreate()
            assertTrue(until { describedClickable(R.string.settings_style_back)?.isEnabled == true })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(revealDrawer { searchControl(R.string.feed_settings_before_first) != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { find { it.isEditable } != null })
        }
    }

    @Test
    fun feedDeepLinkResolvesAndBackReturnsThroughFeed() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        assertEquals(SettingsPage.FEED, SettingsPage.fromIntent(intent))
        assertEquals(context.packageName, context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val advancedId = R.string.feed_settings_advanced
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(revealDrawer { describedClickable(advancedId) != null })
            val advanced = requireNotNull(describedClickable(advancedId))
            assertTrue(advanced.isEnabled)
            assertEquals(
                context.getString(R.string.settings_group_collapsed),
                AccessibilityNodeInfoCompat.wrap(advanced).stateDescription?.toString(),
            )
            assertTrue(advanced.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(revealDrawer { searchControl(R.string.feed_settings_edge_swipe)?.isEnabled == true })
            openFeedSearchStyle()
            val editor = context.getString(R.string.settings_style_feed_search)
            assertTrue(until { find { it.text?.toString() == editor } != null })
            scenario.recreate()
            assertTrue(until { find { it.text?.toString() == editor } != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { describedClickable(R.string.feed_settings_back)?.isEnabled == true })
            assertTrue(revealDrawer { searchControl(R.string.feed_settings_before_first) != null })
            assertTrue(requireNotNull(describedClickable(R.string.feed_settings_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.isEditable } != null })
        }
    }

    @Test
    fun feedColorsRestoreTheirParentFromDirectoryAndDeepLinks() {
        val feedIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        val colorsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed/colors"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        assertEquals(SettingsPage.STYLE_FEED, SettingsPage.fromIntent(colorsIntent))
        assertEquals(context.packageName, context.packageManager.resolveActivity(colorsIntent, 0)?.activityInfo?.packageName)
        val intents = listOf(Intent(context, SettingsActivity::class.java), feedIntent, colorsIntent)
        for ((index, intent) in intents.withIndex()) {
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                if (index == 0) {
                    val feed = context.getString(R.string.feed_settings_title)
                    assertTrue(scrollUntil { namedClickable(feed) != null })
                    assertTrue(requireNotNull(namedClickable(feed)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                if (index != 2) openFeedColors()
                selectStyleRole(R.string.settings_style_text, "Before recreation, entry $index")
                scenario.onActivity { it.viewModelStore.clear() }
                scenario.recreate()
                assertStyleRole(R.string.settings_style_text, "After recreation, entry $index")
                if (index == 1) {
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                } else {
                    assertTrue(until { describedClickable(R.string.settings_style_back) != null })
                    assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
                assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
                assertTrue(requireNotNull(describedClickable(R.string.feed_settings_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { find { it.isEditable } != null })
            }
        }
    }

    @Test
    fun newFeedColorsDeepLinkReturnsToFeed() {
        val rootIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        val colorsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed/colors"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(rootIntent).use { scenario ->
            try {
                scenario.onActivity { instrumentation.callActivityOnNewIntent(it, colorsIntent) }
                selectStyleRole(R.string.settings_style_accent, "New Feed Colors deep link")
                assertTrue(until { describedClickable(R.string.settings_style_back) != null })
                assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
                scenario.onActivity { instrumentation.callActivityOnNewIntent(it, rootIntent) }
                assertTrue(until { find { it.isEditable } != null && describedClickable(R.string.feed_settings_back) == null })
            } finally {
                scenario.onActivity { it.intent = rootIntent }
            }
        }
    }

    @Test
    fun indexedFeedColorsAndGenericStyleSearchKeepTheirOwnParents() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val feed = context.getString(R.string.feed_settings_title)
            val colors = context.getString(R.string.settings_style_colors)
            val qualified = context.getString(R.string.settings_style_search_title, feed)
            assertTrue(until { find { it.isEditable }?.setQuery(qualified) == true })
            assertTrue(scrollUntil { namedClickable(colors) != null })
            assertTrue(requireNotNull(namedClickable(colors)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            selectStyleRole(R.string.settings_style_text, "Indexed Feed Colors")
            scenario.onActivity { it.viewModelStore.clear() }
            scenario.recreate()
            assertStyleRole(R.string.settings_style_text, "Indexed Feed Colors after recreation")
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.feed_settings_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))

            val styleTab = context.getString(R.string.settings_tab_style)
            assertTrue(scrollUntil { namedClickable(styleTab) != null })
            assertTrue(requireNotNull(namedClickable(styleTab)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.isEditable }?.setQuery(qualified) == true })
            assertTrue(scrollUntil { namedClickable(qualified) != null })
            assertTrue(requireNotNull(namedClickable(qualified)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            scenario.onActivity { it.viewModelStore.clear() }
            scenario.recreate()
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(styleTab) != null })

            assertTrue(until { find { it.isEditable }?.setQuery(qualified) == true })
            assertTrue(scrollUntil { namedClickable(colors) != null })
            assertTrue(requireNotNull(namedClickable(colors)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
        }
    }

    @Test
    fun feedSearchAppearanceControlsPersistAndKeepPreviewWhenDisabled() = automation.withFocusedSettingsWindow {
        val preferences = SurfaceStylePreferences(context)
        preferences.feedSearchEnabled = true
        preferences.feedSearchShadow = false
        preferences.feedSearchRadiusPercent = 25
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            openFeedSearchStyle()
            val colorsLabel = context.getString(R.string.settings_style_colors)
            assertTrue(revealDrawer { namedClickable(colorsLabel) != null })
            assertEquals(
                context.getString(R.string.settings_group_collapsed),
                AccessibilityNodeInfoCompat.wrap(requireNotNull(namedClickable(colorsLabel))).stateDescription?.toString(),
            )
            assertTrue(namedSelected(context.getString(R.string.settings_style_surface)) == null)
            val enable = R.string.settings_dock_enable
            val shadow = R.string.settings_label_shadow
            assertTrue(revealDrawer { searchControl(enable)?.isChecked == true })
            assertTrue(revealDrawer { searchControl(shadow)?.isChecked == false })
            assertTrue(requireNotNull(searchControl(shadow)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.feedSearchShadow })

            val radiusLabel = context.getString(R.string.settings_popup_corner_radius)
            fun radius() = find { it.contentDescription?.toString() == radiusLabel && it.rangeInfo != null }
            assertTrue(revealDrawer { radius() != null })
            assertEquals(25f, requireNotNull(radius()).rangeInfo.current, .01f)
            for (value in listOf(0, 50)) {
                assertTrue(requireNotNull(radius()).performAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                    Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value.toFloat()) },
                ))
                assertTrue(until { preferences.feedSearchRadiusPercent == value && radius()?.rangeInfo?.current == value.toFloat() })
            }
            assertTrue(revealDrawer { searchControl(enable) != null })
            assertTrue(requireNotNull(searchControl(enable)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !preferences.feedSearchEnabled })
            val preview = context.getString(R.string.settings_style_preview, context.getString(R.string.settings_style_feed_search))
            assertTrue(until { find { it.contentDescription?.toString() == preview } != null })
            val previewBounds = Rect().also { requireNotNull(find { node -> node.contentDescription?.toString() == preview }).getBoundsInScreen(it) }
            var expectedPreviewWidth = 0
            scenario.onActivity { activity ->
                expectedPreviewWidth = minOf(activity.window.decorView.width, (560 * context.resources.displayMetrics.density + .5f).toInt())
            }
            assertTrue("The search preview backdrop must fill its available width",
                kotlin.math.abs(previewBounds.width() - expectedPreviewWidth) <= 2)

            scenario.recreate()
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(revealDrawer { searchControl(enable)?.isChecked == false })
            assertTrue(revealDrawer { searchControl(shadow)?.isChecked == true })
            assertTrue(revealDrawer { radius()?.rangeInfo?.current == 50f })
            assertTrue(until { find { it.contentDescription?.toString() == preview } != null })
            expandFeedSearchColors()
            setCustomStyleColor(scenario, R.string.settings_style_accent, "E22853")
            assertTrue(until { preferences.get(StyleSurface.FEED_SEARCH).accent == 0xffe22853.toInt() })
            assertFalse(preferences.feedSearchEnabled)
            assertTrue(preferences.feedSearchShadow)
            assertEquals(50, preferences.feedSearchRadiusPercent)
        }
    }

    @Test
    fun feedColorsAndContrastPersistIndependentlyOfFeedSearchStyle() = automation.withFocusedSettingsWindow {
        val preferences = SurfaceStylePreferences(context)
        preferences.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, 0xFF224466.toInt())
        preferences.setMinimumTextToneDifference(StyleSurface.FEED_SEARCH, 27)
        preferences.setMinimumTextContrast(StyleSurface.FEED_SEARCH, 56)
        preferences.setMinimumTextToneDifference(StyleSurface.FEED, MIN_STYLE_TEXT_TONE_DIFFERENCE)
        preferences.setMinimumTextContrast(StyleSurface.FEED, MIN_STYLE_TEXT_CONTRAST)
        preferences.setMinimumAccentContrast(StyleSurface.FEED, MIN_STYLE_ACCENT_CONTRAST)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            openFeedColors()
            setCustomStyleColor(scenario, R.string.settings_style_surface, "FE4E7F")
            assertTrue(until { preferences.get(StyleSurface.FEED).surface == 0xFFFE4E7F.toInt() })
            setCustomStyleColor(scenario, R.string.settings_style_text, "E0DEDF")
            assertTrue(until { preferences.get(StyleSurface.FEED).text == 0xFFE0DEDF.toInt() })
            assertTrue(revealDrawer { describedClickable(R.string.settings_style_contrast_increase) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_contrast_increase)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.get(StyleSurface.FEED).minimumTextToneDifference == MIN_STYLE_TEXT_TONE_DIFFERENCE + 1 })
            val accessibility = context.getString(R.string.settings_style_accessibility_contrast)
            assertTrue(revealDrawer { namedClickable(accessibility) != null })
            assertTrue(requireNotNull(namedClickable(accessibility)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(revealDrawer { describedClickable(R.string.settings_style_accessibility_increase) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_accessibility_increase)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.get(StyleSurface.FEED).minimumTextContrast == MIN_STYLE_TEXT_CONTRAST + 1 })

            setCustomStyleColor(scenario, R.string.settings_style_accent, "E22853")
            assertTrue(until { preferences.get(StyleSurface.FEED).accent == 0xFFE22853.toInt() })
            assertTrue(revealDrawer { describedClickable(R.string.settings_style_contrast_increase) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_contrast_increase)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.get(StyleSurface.FEED).minimumAccentContrast == MIN_STYLE_ACCENT_CONTRAST + 1 })
            val feedStyle = preferences.get(StyleSurface.FEED)
            val searchStyle = preferences.get(StyleSurface.FEED_SEARCH)
            assertEquals(0xFF224466.toInt(), searchStyle.surface)
            assertEquals(27, searchStyle.minimumTextToneDifference)
            assertEquals(56, searchStyle.minimumTextContrast)

            scenario.onActivity { it.viewModelStore.clear() }
            scenario.recreate()
            assertStyleRole(R.string.settings_style_accent, "Feed Colors after recreation")
            assertEquals(feedStyle, preferences.get(StyleSurface.FEED))
            assertEquals(searchStyle, preferences.get(StyleSurface.FEED_SEARCH))
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
            openFeedSearchStyle()
            expandFeedSearchColors()
            setCustomStyleColor(scenario, R.string.settings_style_surface, "335577")
            assertTrue(until { preferences.get(StyleSurface.FEED_SEARCH).surface == 0xFF335577.toInt() })
            assertEquals(feedStyle, preferences.get(StyleSurface.FEED))
            assertEquals(27, preferences.get(StyleSurface.FEED_SEARCH).minimumTextToneDifference)
            assertEquals(56, preferences.get(StyleSurface.FEED_SEARCH).minimumTextContrast)
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
        }
    }

    @Test
    fun indexedFeedTogglesRevealAndPersistTheirRealControls() {
        val targets = listOf(
            R.string.feed_settings_before_first to FeedPreferences.SHOW_BEFORE_FIRST_PAGE,
            R.string.feed_settings_edge_swipe to FeedPreferences.EDGE_SWIPE,
            R.string.feed_settings_frequent_apps to FeedPreferences.SHOW_FREQUENT_APPS,
            R.string.feed_settings_frequent_shortcuts to FeedPreferences.SHOW_FREQUENT_SHORTCUTS,
            R.string.feed_settings_keyboard to FeedPreferences.SHOW_KEYBOARD_ON_OPEN,
        )
        val match = context.getString(R.string.settings_search_match)
        for ((target, key) in targets) {
            assertTrue(raw.edit().putBoolean(key, false).commit())
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                val title = context.getString(target)
                val resultLabel = when (target) {
                    R.string.feed_settings_frequent_apps -> context.getString(R.string.feed_settings_frequent_apps_detail)
                    R.string.feed_settings_frequent_shortcuts -> context.getString(R.string.feed_settings_frequent_shortcuts_detail)
                    else -> title
                }
                assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
                assertTrue(scrollUntil { namedClickable(resultLabel) != null })
                val result = requireNotNull(namedClickable(resultLabel))
                assertTrue(result.isEnabled)
                assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { searchControl(target) != null && find { it.text?.toString() == match } != null })
                if (target == R.string.feed_settings_edge_swipe) {
                    assertTrue(revealDrawer { describedClickable(R.string.feed_settings_advanced) != null })
                    assertEquals(
                        context.getString(R.string.settings_group_expanded),
                        AccessibilityNodeInfoCompat.wrap(requireNotNull(describedClickable(R.string.feed_settings_advanced))).stateDescription?.toString(),
                    )
                    assertTrue(revealDrawer { searchControl(target) != null && find { it.text?.toString() == match } != null })
                }
                val control = requireNotNull(searchControl(target))
                val marker = requireNotNull(find { it.text?.toString() == match })
                val controlBounds = Rect().also(control::getBoundsInScreen)
                val markerBounds = Rect().also(marker::getBoundsInScreen)
                assertTrue(!controlBounds.isEmpty && !markerBounds.isEmpty && markerBounds.bottom <= controlBounds.top)
                assertTrue(control.isEnabled)
                assertFalse(control.isChecked)
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { raw.getBoolean(key, false) && searchControl(target)?.isChecked == true })

                if (target == R.string.feed_settings_frequent_apps) {
                    val options = requireNotNull(describedClickable(R.string.feed_settings_frequent_apps_options))
                    assertTrue(options.isEnabled)
                    assertFalse(options.isCheckable)
                    assertTrue(options.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val rows = context.getString(R.string.feed_settings_frequent_app_rows)
                    assertTrue(until { find { it.text?.toString() == rows } != null })
                    assertTrue(until { describedClickable(R.string.drawer_groups_cancel)?.isEnabled == true })
                    assertTrue(requireNotNull(describedClickable(R.string.drawer_groups_cancel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    automation.withFocusedSettingsWindow {
                        assertTrue("Cancel must return to the checked Feed switch", until {
                            find { it.isCheckable && it.isChecked && it.contentDescription?.contains(title) == true } != null
                        })
                    }
                    assertTrue(raw.getBoolean(key, false))
                }

                scenario.onActivity { it.viewModelStore.clear() }
                scenario.recreate()
                assertTrue(until { searchControl(target)?.isChecked == true && find { it.text?.toString() == match } != null })
                assertTrue(raw.getBoolean(key, false))
                assertTrue(until { describedClickable(R.string.feed_settings_back)?.isEnabled == true })
                assertTrue(requireNotNull(describedClickable(R.string.feed_settings_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { find { it.isEditable } != null })
            }
        }
    }

    @Test
    fun indexedFeedRowsOpenTheirRealControls() {
        val preferences = FeedPreferences(context)
        for (target in listOf(R.string.feed_settings_frequent_app_rows, R.string.feed_settings_suggested_rows)) {
            if (target == R.string.feed_settings_frequent_app_rows) preferences.frequentAppRows = 1
            else preferences.suggestedShortcutRows = 1
            ActivityScenario.launch(SettingsActivity::class.java).use {
                val title = context.getString(target)
                assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
                assertTrue(scrollUntil { namedClickable(title) != null })
                assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { find { it.text?.toString() == title } != null &&
                    find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
                if (target == R.string.feed_settings_suggested_rows) {
                    fun slider() = find { it.rangeInfo != null && it.contentDescription?.toString() == title }
                    assertTrue(until { slider() != null })
                    val node = requireNotNull(slider())
                    val range = requireNotNull(node.rangeInfo)
                    assertEquals(1f, range.min, 0f)
                    assertEquals(3f, range.max, 0f)
                    assertTrue(node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 3f)
                    }))
                    assertTrue(until { slider()?.rangeInfo?.current == 3f && preferences.suggestedShortcutRows == 3 })
                    preferences.suggestedShortcutRows = 1
                    assertTrue(until { slider()?.rangeInfo?.current == 1f })
                }
                val increase = if (target == R.string.feed_settings_frequent_app_rows)
                    R.string.feed_settings_increase_app_rows else R.string.feed_settings_increase_shortcut_rows
                assertTrue(until { describedClickable(increase) != null })
                assertTrue(requireNotNull(describedClickable(increase)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                if (target == R.string.feed_settings_frequent_app_rows) {
                    assertTrue(until { describedClickable(R.string.drawer_groups_ok) != null })
                    assertTrue(requireNotNull(describedClickable(R.string.drawer_groups_ok)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { preferences.frequentAppRows == 2 })
                } else {
                    assertTrue(until { preferences.suggestedShortcutRows == 2 })
                }
            }
        }
    }

    @Test
    fun indexedFeedStyleReturnsToFeedButGenericStyleSearchKeepsItsParentTab() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val feedStyle = context.getString(R.string.feed_settings_search_style)
            val editor = context.getString(R.string.settings_style_feed_search)
            assertTrue(until { find { it.isEditable }?.setQuery(feedStyle) == true })
            assertTrue(scrollUntil { namedClickable(feedStyle) != null })
            assertTrue(requireNotNull(namedClickable(feedStyle)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == editor } != null })
            scenario.onActivity { it.viewModelStore.clear() }
            scenario.recreate()
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.feed_settings_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.isEditable } != null })
            val styleTab = context.getString(R.string.settings_tab_style)
            assertTrue(scrollUntil { namedClickable(styleTab) != null })
            assertTrue(requireNotNull(namedClickable(styleTab)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.isEditable }?.setQuery(editor) == true })
            val result = context.getString(R.string.settings_style_search_title, editor)
            assertTrue(scrollUntil { namedClickable(result) != null })
            assertTrue(requireNotNull(namedClickable(result)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(styleTab) != null })
            assertTrue(until { find { it.isEditable }?.setQuery(feedStyle) == true })
            assertTrue(scrollUntil { namedClickable(feedStyle) != null })
            assertTrue(requireNotNull(namedClickable(feedStyle)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == editor } != null })
            scenario.onActivity { it.viewModelStore.clear() }
            scenario.recreate()
            assertTrue(until { find { it.text?.toString() == editor } != null })
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
            assertTrue(until { describedClickable(R.string.feed_settings_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.feed_settings_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val settingsTab = context.getString(R.string.settings_tab_settings)
            assertTrue(until { namedSelected(settingsTab) != null })
        }
    }

    @Test
    fun feedEditorRestoresWithFreshViewModelForRootAndDeepLinkEntries() {
        val intents = listOf(
            Intent(context, SettingsActivity::class.java),
            Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed"))
                .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName),
        )
        for ((index, intent) in intents.withIndex()) {
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                if (index == 0) {
                    val feed = context.getString(R.string.feed_settings_title)
                    assertTrue(scrollUntil { namedClickable(feed) != null })
                    assertTrue(requireNotNull(namedClickable(feed)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                openFeedSearchStyle()
                val editor = context.getString(R.string.settings_style_feed_search)
                assertTrue(until { find { it.text?.toString() == editor } != null })
                expandFeedSearchColors()
                selectStyleRole(R.string.settings_style_text, "Feed search style before recreation, entry $index")
                scenario.onActivity { it.viewModelStore.clear() }
                scenario.recreate()
                assertTrue(until { find { it.text?.toString() == editor } != null })
                assertStyleRole(R.string.settings_style_text, "Feed search style after recreation, entry $index")
                assertTrue(until { describedClickable(R.string.settings_style_back) != null })
                assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { find { it.isEditable } != null })
            }
        }
    }

    @Test
    fun genericStyleReturnAndRootQueryRestoreWithFreshViewModel() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val styleTab = context.getString(R.string.settings_tab_style)
            assertTrue(scrollUntil { namedClickable(styleTab) != null })
            assertTrue(requireNotNull(namedClickable(styleTab)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val editor = context.getString(R.string.settings_style_feed_search)
            assertTrue(until { find { it.isEditable }?.setQuery(editor) == true })
            val result = context.getString(R.string.settings_style_search_title, editor)
            assertTrue(scrollUntil { namedClickable(result) != null })
            assertTrue(requireNotNull(namedClickable(result)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == editor } != null })
            scenario.onActivity { it.viewModelStore.clear() }
            scenario.recreate()
            assertTrue(until { find { it.text?.toString() == editor } != null })
            assertTrue(until { describedClickable(R.string.settings_style_back) != null })
            assertTrue(requireNotNull(describedClickable(R.string.settings_style_back)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { namedSelected(styleTab) != null })
            val query = "feed"
            assertTrue(until { find { it.isEditable }?.setQuery(query) == true })
            scenario.onActivity { it.viewModelStore.clear() }
            scenario.recreate()
            assertTrue(until { find { it.isEditable && it.text?.toString() == query } != null })
            assertTrue(until { find { it.isEditable }?.setQuery("") == true })
            scenario.onActivity { activity ->
                ViewCompat.getWindowInsetsController(activity.window.decorView)?.hide(WindowInsetsCompat.Type.ime())
            }
            assertTrue(until { namedSelected(styleTab) != null })
        }
    }

    @Test
    fun newDeepLinkClearsTheFeedEditorReturnPath() {
        val rootIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        val feedIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        // ActivityScenario matches lifecycle events against its launch intent, so the final root
        // deep link must match it after setIntent changes the activity's intent.
        ActivityScenario.launch<SettingsActivity>(rootIntent).use { scenario ->
            try {
                scenario.onActivity { instrumentation.callActivityOnNewIntent(it, feedIntent) }
                assertTrue(until { searchControl(R.string.feed_settings_before_first) != null })
                openFeedSearchStyle()
                val editor = context.getString(R.string.settings_style_feed_search)
                assertTrue(until { find { it.text?.toString() == editor } != null })
                scenario.onActivity { instrumentation.callActivityOnNewIntent(it, rootIntent) }
                fun assertRoot() {
                    val rootVisible = until {
                        find { it.isEditable } != null &&
                            searchControl(R.string.feed_settings_before_first) == null &&
                            describedClickable(R.string.feed_settings_back) == null
                    }
                    assertTrue(if (rootVisible) "" else "Root did not settle; state=${scenario.state}\n${visibleTree()}", rootVisible)
                }
                fun focusedSearch(): AccessibilityNodeInfo? {
                    if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    return find { it.isEditable && it.isFocused }
                }
                fun imeVisible(): Boolean {
                    var visible = false
                    scenario.onActivity { activity ->
                        visible = ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    }
                    return visible
                }
                assertRoot()
                if (imeVisible()) {
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    val imeDismissed = until { scenario.state != Lifecycle.State.DESTROYED && !imeVisible() }
                    assertTrue(if (imeDismissed) "" else "IME did not dismiss; state=${scenario.state}\n${visibleTree()}", imeDismissed)
                    assertRoot()
                }
                if (focusedSearch() != null) {
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    val focusCleared = until {
                        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        find { it.isEditable && !it.isFocused } != null
                    }
                    assertTrue(if (focusCleared) "" else "Search focus did not clear; state=${scenario.state}\n${visibleTree()}", focusCleared)
                    assertRoot()
                }
                val settingsSelected = until { namedSelected(context.getString(R.string.settings_tab_settings)) != null }
                assertTrue(if (settingsSelected) "" else "Settings tab not selected; state=${scenario.state}\n${visibleTree()}", settingsSelected)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                val destroyed = until { scenario.state == Lifecycle.State.DESTROYED }
                assertTrue(if (destroyed) "" else "Back did not close Settings; state=${scenario.state}\n${visibleTree()}", destroyed)
            } finally {
                if (scenario.state != Lifecycle.State.DESTROYED) {
                    scenario.onActivity { activity ->
                        if (activity.intent?.data == feedIntent.data) activity.intent = rootIntent
                    }
                }
            }
        }
    }

    private fun revealDrawerChoiceFromSearch(target: Int) {
        val title = context.getString(target)
        val highlight = context.getString(R.string.settings_search_match)
        assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
        assertTrue(scrollUntil { namedClickable(title) != null })
        assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue("Search did not reveal the highlighted $title control", until {
            describedClickable(target) != null && find { it.text?.toString() == highlight } != null
        })
    }

    private fun drawerChoiceShows(target: Int, label: Int): Boolean =
        describedClickable(target)?.let {
            AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == context.getString(label)
        } == true

    private fun modeControl(): AccessibilityNodeInfo? {
        val label = context.getString(R.string.search_settings_mode)
        return find {
            it.contentDescription?.toString() == label && it.clickableAncestor() != null
        }?.clickableAncestor()
    }

    private fun searchControl(target: Int): AccessibilityNodeInfo? {
        if (target == R.string.search_settings_mode) return modeControl()
        val label = context.getString(target)
        return find {
            (it.text?.toString()?.contains(label) == true || it.contentDescription?.toString()?.contains(label) == true) &&
                it.checkableAncestor() != null
        }?.checkableAncestor()
    }

    private fun namedClickable(title: String): AccessibilityNodeInfo? =
        find {
            it.text?.toString()?.lineSequence()?.any { line -> line == title } == true &&
                generateSequence(it) { node -> node.parent }.none { node -> node.isEditable } &&
                it.clickableAncestor() != null
        }?.clickableAncestor()

    private fun namedSelected(title: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return find { node ->
            (node.text?.toString()?.lineSequence()?.any { it == title } == true ||
                node.contentDescription?.toString()?.lineSequence()?.any { it == title } == true) &&
                generateSequence(node) { it.parent }.any { it.refresh() && it.isVisibleToUser && (it.isSelected || (it.isCheckable && it.isChecked)) }
        }?.let { node ->
            generateSequence(node) { it.parent }.firstOrNull { it.refresh() && it.isVisibleToUser && (it.isSelected || (it.isCheckable && it.isChecked)) }
        }
    }

    private fun describedClickable(id: Int): AccessibilityNodeInfo? =
        find { it.contentDescription?.toString() == context.getString(id) && it.clickableAncestor() != null }
            ?.clickableAncestor()

    private fun awaitFeedScreen() {
        assertTrue("Feed screen not visible", until {
            searchControl(R.string.feed_settings_before_first) != null ||
                describedClickable(R.string.settings_style_colors) != null || feedSearchStyleControl() != null
        })
    }

    private fun openFeedColors() {
        awaitFeedScreen()
        val reachable = revealDrawer { describedClickable(R.string.settings_style_colors) != null }
        assertTrue(if (reachable) "" else "Feed Colors control was not reachable:\n${visibleTree()}", reachable)
        assertTrue(requireNotNull(describedClickable(R.string.settings_style_colors)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun styleRoleClickable(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return find { node ->
            listOf(node.text, node.contentDescription).any { value ->
                value?.toString()?.lineSequence()?.any { it == label } == true
            } && generateSequence(node) { it.parent }.none { it.isEditable } && node.clickableAncestor() != null
        }?.clickableAncestor()
    }

    private fun assertStyleRole(role: Int, stage: String) {
        val label = context.getString(role)
        val selected = until { namedSelected(label) != null } || revealDrawer { namedSelected(label) != null }
        assertTrue(if (selected) "" else "$stage: $label tab not selected:\n${visibleTree()}", selected)
        val marker = context.getString(when (role) {
            R.string.settings_style_surface -> R.string.settings_style_system_palette
            R.string.settings_style_text -> R.string.settings_style_text_color
            R.string.settings_style_accent -> R.string.settings_style_palette
            else -> error("Unknown style role: $role")
        })
        val controlsVisible = revealDrawer {
            find { node ->
                listOf(node.text, node.contentDescription).any { value ->
                    value?.toString()?.lineSequence()?.any { it == marker } == true
                }
            } != null
        }
        assertTrue(if (controlsVisible) "" else "$stage: $label controls missing ($marker):\n${visibleTree()}", controlsVisible)
    }

    private fun selectStyleRole(role: Int, stage: String) {
        val label = context.getString(role)
        val reachable = until { namedSelected(label) != null || styleRoleClickable(label) != null } ||
            revealDrawer { namedSelected(label) != null || styleRoleClickable(label) != null }
        assertTrue(if (reachable) "" else "$stage: $label tab not reachable:\n${visibleTree()}", reachable)
        if (namedSelected(label) == null) {
            val clicked = styleRoleClickable(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            if (!clicked && !until { namedSelected(label) != null }) {
                val refreshed = revealDrawer { namedSelected(label) != null || styleRoleClickable(label) != null }
                assertTrue(if (refreshed) "" else "$stage: $label tab disappeared:\n${visibleTree()}", refreshed)
                if (namedSelected(label) == null) {
                    val retry = styleRoleClickable(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    if (!retry) {
                        val selected = until { namedSelected(label) != null }
                        assertTrue(if (selected) "" else "$stage: could not select $label:\n${visibleTree()}", selected)
                    }
                }
            }
        }
        assertStyleRole(role, stage)
    }

    private fun enterAndSaveColor(scenario: ActivityScenario<SettingsActivity>, hex: String) {
        val entered = until { find { it.isEditable && it.refresh() && it.isEnabled }?.setQuery(hex) == true }
        assertTrue(if (entered) "" else "Choosing custom $hex: could not enter color:\n${visibleTree()}", entered)
        val save = context.getString(R.string.rename_save)
        // The IME transition can replace the button between text entry and validation.
        val saved = until {
            find { it.isEditable && it.refresh() && it.text?.toString()?.contains(hex, ignoreCase = true) == true } != null &&
                namedClickable(save)?.let { it.refresh() && it.isEnabled && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true
        }
        assertTrue(if (saved) "" else "Choosing custom $hex: could not click save:\n${visibleTree()}", saved)
        val dialogDismissed = until { find { it.isEditable } == null }
        assertTrue(if (dialogDismissed) "" else "Color dialog did not dismiss:\n${visibleTree()}", dialogDismissed)
        fun imeVisible(): Boolean {
            var visible = false
            scenario.onActivity { activity ->
                visible = ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
            return visible
        }
        assertTrue("Wait for the editor to regain focus", until {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused && describedClickable(R.string.settings_style_back) != null
        })
        scenario.onActivity { activity ->
            androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                .hide(WindowInsetsCompat.Type.ime())
        }
        assertTrue("Keyboard still covers the editor", until { !imeVisible() })
        automation.waitForIdle(150, 4_000)
    }

    private fun setCustomStyleColor(scenario: ActivityScenario<SettingsActivity>, role: Int, hex: String) {
        selectStyleRole(role, "Choosing custom $hex")
        val custom = context.getString(R.string.settings_style_custom_color)
        val customReachable = revealDrawer { namedClickable(custom) != null }
        assertTrue(if (customReachable) "" else "Choosing custom $hex: custom color not reachable:\n${visibleTree()}", customReachable)
        val customClicked = namedClickable(custom)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        assertTrue(if (customClicked) "" else "Choosing custom $hex: could not open custom color:\n${visibleTree()}", customClicked)
        enterAndSaveColor(scenario, hex)
    }

    private fun feedSearchStyleControl(): AccessibilityNodeInfo? {
        val description = "${context.getString(R.string.feed_settings_search_style)}. ${context.getString(R.string.feed_settings_search_style_detail)}"
        return find { it.contentDescription?.toString() == description && it.clickableAncestor() != null }
            ?.clickableAncestor()
    }

    private fun expandFeedSearchColors() {
        val label = context.getString(R.string.settings_style_colors)
        assertTrue(revealDrawer { namedClickable(label) != null })
        assertTrue(requireNotNull(namedClickable(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun openFeedSearchStyle() {
        awaitFeedScreen()
        val reachable = revealDrawer { feedSearchStyleControl() != null }
        assertTrue(if (reachable) "" else "Feed search style control was not reachable:\n${visibleTree()}", reachable)
        val control = requireNotNull(feedSearchStyleControl())
        assertTrue(control.isEnabled)
        assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun AccessibilityNodeInfo.clickableAncestor(): AccessibilityNodeInfo? =
        generateSequence(this) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable }

    private fun AccessibilityNodeInfo.checkableAncestor(): AccessibilityNodeInfo? =
        generateSequence(this) { it.parent }.firstOrNull { it.isVisibleToUser && it.isCheckable && it.isClickable }

    private fun AccessibilityNodeInfo.setQuery(text: String): Boolean =
        performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        })

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        automation.settingsRoot(context.packageName)?.findVisible(predicate)

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT == 26 && !refresh()) return null
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun revealDrawer(condition: () -> Boolean): Boolean {
        fun matches(): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return condition()
        }
        for (attempt in 0 until 40) {
            if (matches()) return true
            if (find { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) != true) break
            SystemClock.sleep(80)
        }
        repeat(24) {
            if (matches()) return true
            val scroll = find { it.isScrollable } ?: return false
            val area = Rect().also(scroll::getBoundsInScreen)
            if (area.isEmpty) return false
            val x = area.left + area.width() / 12
            val start = area.centerY() + area.height() / 8
            val end = area.centerY() - area.height() / 8
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input swipe $x $start $x $end 300")
            ).use { it.readBytes() }
            automation.waitForIdle(250, 4_000)
        }
        return matches()
    }

    private fun visibleTree(): String {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val result = StringBuilder()
        var count = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (++count > 300) return
            val rect = Rect().also(node::getBoundsInScreen)
            result.append("  ".repeat(depth)).append(node.className)
                .append(" text=").append(node.text)
                .append(" description=").append(node.contentDescription)
                .append(" visible=").append(node.isVisibleToUser)
                .append(" clickable=").append(node.isClickable)
                .append(" enabled=").append(node.isEnabled)
                .append(" range=").append(node.rangeInfo?.let { "min=${it.min}, max=${it.max}, current=${it.current}" } ?: "-")
                .append(" scrollable=").append(node.isScrollable)
                .append(" selected=").append(node.isSelected)
                .append(" focused=").append(node.isFocused)
                .append(" accessibilityFocused=").append(node.isAccessibilityFocused)
                .append(" checkable=").append(node.isCheckable)
                .append(" checked=").append(if (node.isCheckable) node.isChecked else "-")
                .append(" stateDescription=").append(AccessibilityNodeInfoCompat.wrap(node).stateDescription)
                .append(" actions=").append(node.actionList.map { it.id })
                .append(" bounds=").append(rect).append('\n')
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it, depth + 1) }
        }
        automation.settingsRoot(context.packageName)?.let { visit(it, 0) } ?: result.append("No active accessibility root")
        return result.toString()
    }

    private fun scrollUntil(trace: MutableList<String>? = null, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var scrolls = 0
        while (SystemClock.uptimeMillis() < deadline && scrolls < 12) {
            if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
            if (condition()) return true
            val summary = if (trace != null && trace.size < 16) {
                visibleTree().lineSequence().filter {
                    it.contains(" visible=true") && (it.contains(" clickable=true") || it.contains(" scrollable=true"))
                }.joinToString("\n")
            } else null
            val scroll = find { it.isScrollable }
            val bounds = if (summary != null) scroll?.let { Rect().also(it::getBoundsInScreen) } else null
            val scrollClass = if (summary != null) scroll?.className else null
            val description = if (summary != null) scroll?.contentDescription else null
            val succeeded = scroll?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
            if (succeeded) scrolls++
            if (summary != null) {
                trace?.add("scrollable class=$scrollClass description=$description bounds=$bounds success=$succeeded\n$summary")
            }
            SystemClock.sleep(80)
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return condition()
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
            FeedPreferences.SHOW_BEFORE_FIRST_PAGE,
            FeedPreferences.EDGE_SWIPE,
            FeedPreferences.SHOW_FREQUENT_APPS,
            FeedPreferences.FREQUENT_APP_ROWS,
            FeedPreferences.SHOW_FREQUENT_SHORTCUTS,
            FeedPreferences.SUGGESTED_SHORTCUT_ROWS,
            FeedPreferences.SHOW_KEYBOARD_ON_OPEN,
            "launcher_search_microresults_enabled",
            "launcher_search_shortcuts_enabled",
            "launcher_search_folders_enabled",
            WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED,
            WorkspacePreferences.HOME_SEARCH_BAR_ACTIONS,
            WorkspacePreferences.HOME_SEARCH_GOOGLE_INTERFACE,
            WorkspacePreferences.SEARCH_BAR_PLACEMENT,
            WorkspacePreferences.HOME_PADDING_HORIZONTAL,
            WorkspacePreferences.HOME_PADDING_VERTICAL,
            WorkspacePreferences.WIDGET_CORNER_RADIUS,
            WorkspacePreferences.PAGE_TRANSITION,
            WorkspacePreferences.WALLPAPER_SCROLL,
            WorkspacePreferences.WALLPAPER_SCROLL_MODE,
            "gesture_hint_shown",
            DrawerPreferences.TAB_BAR_PLACEMENT,
            DrawerPreferences.SEARCH_BAR_PLACEMENT,
            DrawerPreferences.SEARCH_APPEARANCE,
            DrawerPreferences.BAR_OPTIONS,
            DrawerPreferences.TRANSITION,
            "drawer_layout_mode",
            DrawerPreferences.GRID,
            DrawerPreferences.FOLDERS_FIRST,
            DrawerPreferences.WORK_APPS_IN_OWN_TAB,
            "drawer_work_tab",
            DrawerPreferences.SHOW_FREQUENT_APPS,
            DrawerPreferences.SHOW_FREQUENT_SHORTCUTS,
            DrawerPreferences.FAST_SCROLLBAR,
            "drawer_icon_follows_home_icon_scale",
            "drawer_icon_scale_percent",
            DrawerPreferences.LABELS_INITIALIZED,
            DrawerPreferences.LABEL_VISIBLE,
            DrawerPreferences.LABEL_FONT_SCALE_PERCENT,
            DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW,
            DrawerPreferences.LABEL_SINGLE_LINE,
            DockPreferences.FOLLOWS_HOME_ICON_SCALE,
            DockPreferences.ICON_SCALE_PERCENT,
            "workspace_icon_scale_percent",
            AppearancePreferences.SHOW_APP_NAMES,
            "style_drawer_surface",
            "style_feed_surface",
            "style_feed_text",
            "style_feed_accent",
            "style_feed_minimum_text_tone_difference",
            "style_feed_minimum_text_contrast",
            "style_feed_minimum_accent_contrast",
            SurfaceStylePreferences.FEED_SEARCH_ENABLED,
            SurfaceStylePreferences.FEED_SEARCH_SHADOW,
            SurfaceStylePreferences.FEED_SEARCH_RADIUS_PERCENT,
            "style_feed_search_surface",
            "style_feed_search_accent",
            "style_feed_search_minimum_text_tone_difference",
            "style_feed_search_minimum_text_contrast",
            "style_swatch_surface_FEED_SURFACE",
            "style_swatch_surface_FEED_TEXT",
            "style_swatch_surface_FEED_ACCENT",
            "style_swatch_surface_FEED_SEARCH_SURFACE",
            "style_swatch_surface_FEED_SEARCH_ACCENT",
        )
    }
}
