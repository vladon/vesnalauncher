package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.workspace.FolderAction
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconSwipePickerTest {
    @Test
    fun searchAndScrollExposeProfileAwareSelectableApps() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            val apps = (0 until 30).map { index ->
                val key = AppKey("example.app$index", "example.app$index.Main", if (index == 29) 10 else 0)
                LauncherApp(key, "App $index", badgedLabel = if (index == 29) "App 29 (work)" else null)
            }
            val rejected = listOf(
                LauncherApp(AppKey("rejected.invalid", "rejected.invalid.Main", -1), "Rejected profile"),
                LauncherApp(AppKey("rejected.shortcut", "rejected.shortcut.Main", shortcutId = "shortcut"), "Rejected shortcut"),
                LauncherApp(AppKey("rejected.legacy", "rejected.legacy.Main", legacyId = "legacy"), "Rejected legacy"),
            )
            val selected = AtomicReference<AppKey>()
            val lastQuery = AtomicReference("")
            val labels = (0 until 30).map { if (it == 29) "App 29 (work)" else "App $it" }.toSet()
            val pickerTitle = instrumentation.targetContext.getString(R.string.icon_swipe_up)
            fun pickerRoot(): AccessibilityNodeInfo? {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                return automation.windows.firstOrNull {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.title?.toString() == pickerTitle
                }?.root
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
                pickerRoot()?.findVisible(predicate)
            fun visibleAppRows(): List<String> {
                val rows = mutableListOf<String>()
                fun visit(node: AccessibilityNodeInfo) {
                    val label = node.contentDescription?.toString()
                    if (node.isVisibleToUser && node.isClickable && label in labels) {
                        val bounds = Rect()
                        node.getBoundsInScreen(bounds)
                        rows.add("$label:$bounds")
                    }
                    for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it) }
                }
                pickerRoot()?.let { visit(it) }
                return rows.sorted()
            }
            fun scrollAppList(action: Int) {
                val before = visibleAppRows()
                val list = generateSequence(find {
                    it.isClickable && it.contentDescription?.toString() in labels
                }) { it.parent }.drop(1).firstOrNull { it.isScrollable && !it.isEditable }
                fun diagnostics(): String {
                    val bounds = Rect()
                    list?.getBoundsInScreen(bounds)
                    return "action=$action, query=${lastQuery.get()}, visibleRows=${visibleAppRows()}, " +
                        "listBounds=$bounds, actionIds=${list?.actionList?.map { it.id }}, " +
                        "windows=${automation.windows.map { "type=${it.type}, title=${it.title}" }}"
                }
                try {
                    val target = list ?: throw AssertionError("No app list ancestor")
                    assertTrue("Requested action unavailable", target.actionList.any { it.id == action })
                    assertTrue("Scroll action failed", target.performAction(action))
                    await { if (visibleAppRows() != before) true else null }
                    automation.waitForIdle(100, 2_000)
                } catch (failure: Throwable) {
                    throw AssertionError("App list scroll failed: ${diagnostics()}", failure)
                }
            }
            fun search(value: String) {
                val field = await { find { it.isEditable } }
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                }))
                val hint = instrumentation.targetContext.getString(R.string.search_bar_hint)
                try {
                    await { if (lastQuery.get() == value) true else null }
                    await {
                        find {
                            it.isEditable && if (value.isEmpty()) {
                                it.text.isNullOrEmpty() || it.isShowingHintText || it.text?.toString() == hint
                            } else {
                                it.text?.toString() == value
                            }
                        }
                    }
                } catch (failure: AssertionError) {
                    val current = find { it.isEditable }
                    throw AssertionError(
                        "Search state not reached: requested=$value, lastQuery=${lastQuery.get()}, " +
                            "text=${current?.text}, hintText=${current?.hintText}, " +
                            "contentDescription=${current?.contentDescription}, " +
                            "isShowingHintText=${current?.isShowingHintText}, isFocused=${current?.isFocused}",
                        failure
                    )
                }
            }
            fun selectWorkApp() {
                val row = await { find { it.contentDescription?.toString() == "App 29 (work)" && it.isClickable } }
                assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals(apps.last().key, selected.get())
            }

            val pickerShown = mutableStateOf(true)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                var originalFailure: Throwable? = null
                try {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            var query by remember { mutableStateOf("") }
                            var showApps by remember { mutableStateOf(false) }
                            VesnaTheme(dark = false) {
                                if (pickerShown.value) {
                                    IconSwipePickerDialog(apps + rejected, query, { lastQuery.set(it); query = it }, { selected.set(it) }, {}, showApps = showApps, onShowAppsChange = { showApps = it })
                                }
                            }
                        }
                    }
                    val appsTabLabel = instrumentation.targetContext.getString(R.string.drawer_tab_apps)
                    val appsTab = await {
                        find { it.text?.toString()?.equals(appsTabLabel, ignoreCase = true) == true ||
                            it.contentDescription?.toString()?.equals(appsTabLabel, ignoreCase = true) == true }
                    }
                    val appsTabTarget = generateSequence(appsTab) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                    assertTrue("Cannot click Apps tab", appsTabTarget?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
                    search("Rejected")
                    val noResults = instrumentation.targetContext.getString(R.string.drawer_no_results)
                    await { find { it.text?.toString() == noResults || it.contentDescription?.toString() == noResults } }
                    rejected.forEach { app ->
                        assertTrue("Rejected app is selectable: ${app.label}", find {
                            it.isClickable && (it.text?.toString() == app.label || it.contentDescription?.toString() == app.label)
                        } == null)
                    }
                    search("App 29")
                    selectWorkApp()
                    selected.set(null)
                    search("")
                    repeat(20) {
                        if (find { it.contentDescription?.toString() == "App 0" && it.isClickable } == null) {
                            scrollAppList(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                        }
                    }
                    await { find { it.contentDescription?.toString() == "App 0" && it.isClickable } }
                    var forwardScrolls = 0
                    repeat(20) {
                        if (find { it.contentDescription?.toString() == "App 29 (work)" && it.isClickable } == null) {
                            scrollAppList(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                            forwardScrolls++
                        }
                    }
                    assertTrue(forwardScrolls > 0)
                    selectWorkApp()
                    val searchField = await { find { it.isEditable } }
                    assertTrue("Search field ACTION_CLICK failed", searchField.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        if (find { it.isEditable && it.isFocused } != null &&
                            automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                        ) true else null
                    }
                    search("App 29")
                    val clearDescription = instrumentation.targetContext.getString(R.string.drawer_clear_search)
                    val clear = await { find { it.contentDescription?.toString() == clearDescription && it.isClickable } }
                    assertTrue("Clear search ACTION_CLICK failed", clear.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    try {
                        await { if (lastQuery.get().isEmpty()) true else null }
                    } catch (failure: AssertionError) {
                        throw AssertionError("Clear search ACTION_CLICK did not clear the query", failure)
                    }
                    await { find { it.isEditable && it.isFocused } }
                    repeat(20) {
                        if (find { it.contentDescription?.toString() == "App 0" && it.isClickable } == null) {
                            scrollAppList(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                        }
                    }
                    await { find { it.contentDescription?.toString() == "App 0" && it.isClickable } }
                    var imeForwardScrolls = 0
                    repeat(20) {
                        if (find { it.contentDescription?.toString() == "App 29 (work)" && it.isClickable } == null) {
                            scrollAppList(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                            imeForwardScrolls++
                        }
                    }
                    assertTrue(imeForwardScrolls > 0)
                    selected.set(null)
                    selectWorkApp()
                } catch (failure: Throwable) {
                    originalFailure = failure
                    throw failure
                } finally {
                    try {
                        scenario.onActivity { pickerShown.value = false }
                        automation.waitForIdle(100, 2_000)
                        await {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            if (automation.windows.none {
                                    (it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.title?.toString() == pickerTitle) ||
                                        it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
                                }) true else null
                        }
                    } catch (cleanup: Throwable) {
                        originalFailure?.addSuppressed(cleanup) ?: throw cleanup
                    }
                }
            }
        } finally {
            val restoredInfo = automation.serviceInfo
            restoredInfo.flags = originalFlags
            automation.serviceInfo = restoredInfo
        }
    }

    @Test
    fun folderActionsStartVisibleAndAppsRemainSelectable() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        val key = AppKey("example.target", "example.target.Main")
        val app = LauncherApp(key, "Example target")
        val firstItemLabel = context.getString(R.string.folder_first_item)
        val actionLabel = context.getString(R.string.icon_swipe_action_drawer)
        val dismissCount = java.util.concurrent.atomic.AtomicInteger()
        val noneCount = java.util.concurrent.atomic.AtomicInteger()
        val pickerTitle = context.getString(R.string.icon_swipe_up)
        val selectedApp = AtomicReference<AppKey>()
        val selectedAction = AtomicReference<String>()
        val selectedSystemAction = AtomicReference<GestureAction>()
        val systemChoices = listOf(
            GestureAction.EXPAND_QUICK_SETTINGS to R.string.settings_gesture_action_quick_settings,
            GestureAction.RECENT_APPS to R.string.settings_gesture_action_recents,
            GestureAction.SCREEN_LOCK to R.string.settings_gesture_action_screen_lock,
            GestureAction.TOGGLE_NOTIFICATION_BAR to R.string.settings_gesture_action_toggle_notification_bar,
            GestureAction.OPEN_FEED to R.string.settings_gesture_action_feed,
            GestureAction.DESKTOP_PREVIEWS to R.string.settings_gesture_action_desktop_previews,
            GestureAction.TOGGLE_DOCK to R.string.settings_gesture_action_toggle_dock,
        )
        val pickerShown = mutableStateOf(true)
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                return automation.windows.firstOrNull {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        it.title?.toString() == pickerTitle && it.isFocused
                }?.root?.findVisible(predicate)
            }
            fun click(label: String) {
                val node = await { find {
                    it.text?.toString()?.equals(label, ignoreCase = true) == true ||
                        it.contentDescription?.toString()?.equals(label, ignoreCase = true) == true
                } }
                val target = generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                assertTrue("Cannot click $label", target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            }
            fun actionsReady(): Boolean =
                find { it.text?.toString() == actionLabel } != null &&
                    find { it.isEditable } == null &&
                    automation.windows.none { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                var originalFailure: Throwable? = null
                try {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            var query by remember { mutableStateOf("") }
                            var showApps by remember { mutableStateOf(false) }
                            VesnaTheme(dark = false) {
                                if (pickerShown.value) {
                                    IconSwipePickerDialog(
                                        apps = listOf(app),
                                        query = query,
                                        onQueryChange = { query = it },
                                        onSelect = {
                                            selectedApp.set(it)
                                            if (it == null) noneCount.incrementAndGet()
                                        },
                                        onDismiss = { dismissCount.incrementAndGet() },
                                        showApps = showApps,
                                        onShowAppsChange = { showApps = it },
                                        extraChoices = listOf(
                                            FolderAction.FirstItem to { selectedAction.set(firstItemLabel) },
                                            FolderAction.Global(GestureAction.OPEN_DRAWER) to { selectedAction.set(actionLabel) },
                                        ) + systemChoices.map { (action, _) ->
                                            FolderAction.Global(action) to { selectedSystemAction.set(action) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    await { if (actionsReady()) true else null }
                    val heading = context.getString(R.string.icon_swipe_choose_action)
                    await { find { it.text?.toString()?.equals(heading, ignoreCase = true) == true ||
                        it.contentDescription?.toString()?.equals(heading, ignoreCase = true) == true } }
                    fun awaitSelectedTab(label: String) {
                        await {
                            val node = find { it.text?.toString()?.equals(label, ignoreCase = true) == true ||
                                it.contentDescription?.toString()?.equals(label, ignoreCase = true) == true }
                            if (node != null && generateSequence(node) { it.parent }.any { it.isSelected }) true else null
                        }
                    }
                    awaitSelectedTab(context.getString(R.string.icon_swipe_tab_actions))
                    click(context.getString(R.string.icon_swipe_none))
                    assertEquals(1, noneCount.get())
                    click(firstItemLabel)
                    assertEquals(firstItemLabel, selectedAction.get())
                    fun revealSystemChoice(label: String) {
                        repeat(10) {
                            if (find {
                                    it.text?.toString()?.equals(label, ignoreCase = true) == true ||
                                        it.contentDescription?.toString()?.equals(label, ignoreCase = true) == true
                                } != null) return
                            val list = find { it.isScrollable } ?: return
                            if (!list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return
                            automation.waitForIdle(100, 2_000)
                        }
                    }
                    systemChoices.forEach { (action, labelRes) ->
                        revealSystemChoice(context.getString(labelRes))
                        click(context.getString(labelRes))
                        await { if (selectedSystemAction.get() == action) Unit else null }
                    }
                    for (scroll in 0 until 10) {
                        val list = find { it.isScrollable } ?: break
                        if (!list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) break
                        automation.waitForIdle(100, 2_000)
                    }
                    val appsTabLabel = context.getString(R.string.drawer_tab_apps)
                    click(appsTabLabel)
                    awaitSelectedTab(appsTabLabel)
                    val field = await { find { it.isEditable } }
                    assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await {
                        if (find { it.isEditable && it.isFocused } != null &&
                            automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                        ) true else null
                    }
                    val focusedField = await { find { it.isEditable } }
                    assertTrue(focusedField.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, app.label)
                    }))
                    val appRow = await { find { it.isClickable && it.contentDescription?.toString() == app.accessibilityLabel } }
                    assertTrue(appRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(key, selectedApp.get())
                    click(context.getString(R.string.icon_swipe_tab_actions))
                    await { if (actionsReady()) true else null }
                    click(actionLabel)
                    assertEquals(actionLabel, selectedAction.get())
                    click(context.getString(R.string.icon_swipe_close))
                    assertEquals(1, dismissCount.get())
                    assertEquals(key, selectedApp.get())
                    assertEquals(actionLabel, selectedAction.get())
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                    await { if (dismissCount.get() == 2) true else null }
                    assertEquals(key, selectedApp.get())
                    assertEquals(actionLabel, selectedAction.get())
                } catch (failure: Throwable) {
                    originalFailure = failure
                    throw failure
                } finally {
                    try {
                        scenario.onActivity { pickerShown.value = false }
                        automation.waitForIdle(100, 2_000)
                        await {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            if (automation.windows.none {
                                    (it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.title?.toString() == pickerTitle) ||
                                        it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
                                }) true else null
                        }
                    } catch (cleanup: Throwable) {
                        originalFailure?.addSuppressed(cleanup) ?: throw cleanup
                    }
                }
            }
        } finally {
            val restoredInfo = automation.serviceInfo
            restoredInfo.flags = originalFlags
            automation.serviceInfo = restoredInfo
        }
    }

    @Test
    fun shortcutTabGroupsProfilesAndSelectsTheExpandedRealShortcut() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val info = automation.serviceInfo
        val originalFlags = info.flags
        val pickerTitle = context.getString(R.string.icon_swipe_up)
        val personal = LauncherApp(AppKey("qa.calendar", "qa.calendar.Main", 0), "Calendar")
        val work = LauncherApp(AppKey("qa.calendar", "qa.calendar.Main", 10), "Calendar", badgedLabel = "Calendar (work)")
        val personalShortcut = LauncherApp(personal.key.copy(shortcutId = "event"), "Personal event")
        val workShortcut = LauncherApp(work.key.copy(shortcutId = "event"), "Work event", badgedLabel = "Work event (work)")
        val parent = LauncherApp(AppKey("qa.background", "", 0), "Background publisher")
        val backgroundShortcut = LauncherApp(parent.key.copy(shortcutId = "background"), "Background shortcut")
        val invalid = LauncherApp(personal.key.copy(shortcutId = ""), "Invalid entry")
        val selected = AtomicReference<AppKey>()
        val pickerShown = mutableStateOf(true)
        try {
            info.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                return automation.windows.firstOrNull {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        it.title?.toString() == pickerTitle && it.isFocused
                }?.root?.findVisible(predicate)
            }
            fun clickText(label: String) {
                val node = await { find {
                    it.text?.toString()?.equals(label, ignoreCase = true) == true ||
                        it.contentDescription?.toString()?.equals(label, ignoreCase = true) == true
                } }
                val target = generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                assertTrue(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            }
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                try {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            var query by remember { mutableStateOf("") }
                            var showApps by remember { mutableStateOf(false) }
                            var showShortcuts by remember { mutableStateOf(false) }
                            VesnaTheme(dark = false) {
                                if (pickerShown.value) {
                                    IconSwipePickerDialog(
                                        apps = listOf(personal, work),
                                        query = query,
                                        onQueryChange = { query = it },
                                        onSelect = { selected.set(it) },
                                        onDismiss = {},
                                        showApps = showApps,
                                        onShowAppsChange = { showApps = it },
                                        shortcutParents = listOf(personal, work, parent),
                                        shortcuts = listOf(personalShortcut, workShortcut, backgroundShortcut, invalid),
                                        showShortcuts = showShortcuts,
                                        onShowShortcutsChange = { showShortcuts = it },
                                    )
                                }
                            }
                        }
                    }
                    clickText(context.getString(R.string.icon_swipe_tab_shortcuts))
                    val workGroup = await { find { it.isClickable && it.contentDescription?.toString() == "Calendar (work)" } }
                    if (Build.VERSION.SDK_INT >= 30) {
                        assertEquals(
                            context.getString(
                                R.string.icon_swipe_group_state,
                                context.getString(R.string.icon_swipe_group_collapsed),
                                context.resources.getQuantityString(R.plurals.icon_swipe_group_shortcut_count, 1, 1),
                            ),
                            workGroup.stateDescription?.toString(),
                        )
                    }
                    assertTrue(find { it.contentDescription?.toString() == "Work event (work)" } == null)
                    assertTrue(find { it.contentDescription?.toString() == "Invalid entry" } == null)
                    assertTrue(workGroup.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val row = await { find { it.isClickable && it.contentDescription?.toString() == "Work event (work)" } }
                    if (Build.VERSION.SDK_INT >= 30) {
                        val expandedState = context.getString(
                            R.string.icon_swipe_group_state,
                            context.getString(R.string.icon_swipe_group_expanded),
                            context.resources.getQuantityString(R.plurals.icon_swipe_group_shortcut_count, 1, 1),
                        )
                        await { find {
                            it.isClickable && it.contentDescription?.toString() == "Calendar (work)" &&
                                it.stateDescription?.toString() == expandedState
                        } }
                    }
                    assertTrue(find { it.contentDescription?.toString() == "Personal event" } == null)
                    assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(workShortcut.key, selected.get())
                    val backgroundGroup = await { find { it.isClickable && it.contentDescription?.toString() == "Background publisher" } }
                    assertTrue(backgroundGroup.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val backgroundRow = await { find { it.isClickable && it.contentDescription?.toString() == "Background shortcut" } }
                    assertTrue(backgroundRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(backgroundShortcut.key, selected.get())
                } finally {
                    scenario.onActivity { pickerShown.value = false }
                    automation.waitForIdle(100, 2_000)
                }
            }
        } finally {
            val restoredInfo = automation.serviceInfo
            restoredInfo.flags = originalFlags
            automation.serviceInfo = restoredInfo
        }
    }

    @Test
    fun statelessWorkProfileArtworkRemainsVisibleInBothThemes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val info = automation.serviceInfo
        val originalFlags = info.flags
        val pickerTitle = context.getString(R.string.icon_swipe_up)
        try {
            info.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            for (dark in listOf(false, true)) {
                val drawable = object : Drawable() {
                    private val paint = android.graphics.Paint().apply { color = Color.MAGENTA }
                    override fun draw(canvas: Canvas) { canvas.drawRect(bounds, paint) }
                    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
                    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
                    @Deprecated("Deprecated in Android")
                    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
                    override fun getIntrinsicWidth(): Int = 48
                    override fun getIntrinsicHeight(): Int = 48
                }
                val key = AppKey("qa.calendar", "qa.calendar.Main", 10)
                val app = LauncherApp(key, "Calendar", icon = drawable, badgedLabel = "Calendar (work)")
                val selected = AtomicReference<AppKey>()
                ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                    scenario.onActivity { activity ->
                        activity.setContent {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                VesnaTheme(dark = dark) {
                                    IconSwipePickerDialog(
                                        apps = listOf(app),
                                        query = "",
                                        onQueryChange = {},
                                        onSelect = { selected.set(it) },
                                        onDismiss = {},
                                        showApps = true,
                                        onShowAppsChange = {},
                                    )
                                }
                            }
                        }
                    }
                    val row = await {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        automation.windows.firstOrNull {
                            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.title?.toString() == pickerTitle
                        }?.root?.findVisible {
                            it.isClickable && it.contentDescription?.toString() == app.accessibilityLabel
                        }
                    }
                    automation.waitForIdle(100, 2_000)
                    val bounds = Rect()
                    row.getBoundsInScreen(bounds)
                    val screenshot = requireNotNull(automation.takeScreenshot())
                    try {
                        val x = bounds.left + (33 * context.resources.displayMetrics.density).toInt()
                        assertEquals("Artwork color in dark=$dark", Color.MAGENTA, screenshot.getPixel(x, bounds.centerY()))
                    } finally {
                        screenshot.recycle()
                    }
                    assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await { if (selected.get() == key) true else null }
                    assertEquals(key, selected.get())
                }
            }
        } finally {
            val restoredInfo = automation.serviceInfo
            restoredInfo.flags = originalFlags
            automation.serviceInfo = restoredInfo
        }
    }

    @Test
    fun folderEditorRecreationKeepsShortcutIdentityAndSelectedTab() {
        val folder = dev.vladon.vesna.launcher.workspace.Folder(1, "Tools", 2, 1)
        val key = AppKey("qa.work", "qa.work.Main", 10, shortcutId = "task")
        val edit = FolderEditState(folder, restoreFocus = false, generation = 0).apply {
            down = FolderAction.App(key)
            picker = 1
            pickerShowShortcuts = true
        }
        val restored = requireNotNull(FolderEditState.fromBundle(edit.toBundle(), 0))
        assertEquals(FolderAction.App(key), restored.down)
        assertEquals(1, restored.picker)
        assertTrue(restored.pickerShowShortcuts)
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun <T : Any> await(find: () -> T?): T {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            find()?.let { return it }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Picker state not reached")
    }
}
