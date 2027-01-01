package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_EXPAND
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeCatalogPlacementTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation
    private val context = instrumentation.targetContext
    private val graph = VesnaApplication.graph(context)
    private val controller = graph.controller
    private val items = graph.database.workspaceItemDao()
    private val folders = graph.database.folderDao()
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())

    private fun WorkspaceItemEntity.pinKey() = AppKey(packageName, className, userSerial, shortcutId, legacyId)

    @Test
    fun dragCancelsCleanlyThenPinsSearchAtDropCellAcrossRecreation() = verifyPlacement(drag = true)

    @Test
    fun accessibleSetupDismissesOnLockThenPinsSearchAcrossRecreation() = verifyPlacement(drag = false)

    private fun withEmptyPage(block: suspend (ActivityScenario<HomeActivity>, Long, WorkspacePreferences) -> Unit): Unit = runBlocking {
        val repository = graph.workspaceRepository
        val pages = graph.database.workspacePageDao()
        val initial = withTimeout(10_000) {
            controller.state.first { it.catalogueReady && it.activePageId in it.pageIds && it.mainPageId != null && !it.isDragPagePreview }
        }
        assertTrue("Need one spare workspace page", initial.pageIds.size < MAX_WORKSPACE_PAGES)
        val previousMain = repository.mainPageId()
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(raw)
        val keys = listOf(WorkspacePreferences.LAYOUT_LOCKED, "gesture_hint_shown")
        val saved = raw.all.filterKeys { it in keys }
        val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        try {
            assertTrue(repository.setMainPage(page))
            controller.selectWorkspacePage(page)
            withTimeout(10_000) { controller.state.first { it.activePageId == page && it.mainPageId == page } }
            raw.edit().putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false).putBoolean("gesture_hint_shown", true).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                block(home, page, preferences)
            }
        } finally {
            try {
                assertTrue(repository.setMainPage(previousMain))
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && it.mainPageId == previousMain } }
                graph.database.withTransaction {
                    for (folder in folders.getAll().filter { it.pageId == page }) {
                        items.deleteFolderMembers(folder.id)
                        folders.deleteById(folder.id)
                    }
                    items.getAll().filter { it.pageId == page }.forEach { items.deleteById(it.id) }
                    assertEquals("Only remove the empty test page", 1, pages.deleteIfEmpty(page))
                }
                withTimeout(10_000) { controller.state.first { page !in it.pageIds } }
            } finally {
                raw.edit().apply {
                    for (key in keys) {
                        val value = saved[key] as? Boolean
                        if (value == null) remove(key) else putBoolean(key, value)
                    }
                }.commit()
            }
        }
    }

    private fun changeUnrelatedPackage(home: ActivityScenario<HomeActivity>) {
        home.onActivity { graph.packageChangeMonitor.callback.onPackageChanged("fixture.unrelated", Process.myUserHandle()) }
    }

    private fun verifyPlacement(drag: Boolean) = withEmptyPage { home, page, preferences ->
        val expected = AppKey(context.packageName, "@vesna:search", serial)
        fun emptyHome(locked: Boolean) {
            val hint = context.getString(if (locked) R.string.workspace_layout_locked else R.string.workspace_empty_hint)
            awaitActivity(home, "focused empty Home, locked=$locked") { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val message = activity.findViewById<TextView>(R.id.workspace_empty_hint)
                activity.hasWindowFocus() && workspace.scaleX == 1f && workspace.isLayoutLocked() == locked &&
                    controller.state.value.activePageId == page && message.isShown && message.text.toString() == hint &&
                    !activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending
            }
        }
        fun openPicker(): Int {
            emptyHome(locked = false)
            val tile = shortcutTile(LocalShortcut.ACTION)
            val anchor = if (drag) dragToWorkspace(home, tile) else {
                assertTrue(tile.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                0
            }
            button(R.string.shortcut_picker_close)
            return anchor
        }

        openPicker()
        if (drag) {
            assertTrue(button(R.string.shortcut_picker_close).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            emptyHome(locked = false)
        } else {
            preferences.layoutLocked = true
            emptyHome(locked = true)
            preferences.layoutLocked = false
        }
        assertTrue(controller.state.value.workspaceCells.isEmpty())
        assertTrue(items.getAll().none { it.pageId == page })

        val anchor = openPicker()
        if (!drag) changeUnrelatedPackage(home)
        val search = context.getString(R.string.settings_gesture_action_search)
        assertTrue(button(R.string.settings_gesture_action_search, scroll = true).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        withTimeout(10_000) { controller.state.first { it.activePageId == page && it.workspaceCells.isNotEmpty() } }
        val row = items.getAll().single { it.pageId == page }
        assertEquals(expected, row.pinKey())
        assertEquals(Container.WORKSPACE.name, row.container)
        assertEquals(anchor, row.cellIndex)
        fun rendered() = awaitActivity(home, "search pin at cell $anchor") { activity ->
            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
            val pin = workspace.contentAt(anchor) as? CellContent.App
            val tile = workspace.findChildForCell(anchor)
            activity.hasWindowFocus() && pin?.pinId == row.id && pin.app.key == expected &&
                tile?.isShown == true && tile.isLaidOut && tile.contentDescription?.toString() == search &&
                !activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending
        }
        rendered()
        home.recreate()
        rendered()
        if (!drag) {
            home.onActivity { activity ->
                val tile = requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(anchor))
                assertTrue(tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            }
            button(R.string.menu_remove)
            val info = context.getString(R.string.menu_app_info)
            assertFalse(requireNotNull(automation.rootInActiveWindow).containsLabel(info))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            rendered()
        }
        home.onActivity { activity ->
            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
            assertFalse(drawer.isOpen)
            val tile = requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(anchor))
            assertTrue(tile.performClick())
        }
        awaitActivity(home, "Home shortcut opens search") { activity ->
            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
            drawer.isShown && drawer.isOpen && drawer.isSearchOpen
        }
    }

    private fun chooseTile(home: ActivityScenario<HomeActivity>, kind: LocalShortcut) {
        awaitActivity(home, "Home ready for $kind") {
            it.hasWindowFocus() && !it.findViewById<DrawerView>(R.id.drawer).profileAccessPending
        }
        assertTrue(shortcutTile(kind).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        button(R.string.shortcut_picker_close)
    }

    private fun filterChoices(text: String) {
        val search = awaitNode("picker search") { it.isEditable }
        val query = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        assertTrue(search.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, query))
    }

    @Test
    fun appSelectionAddsStandalonePinsAndAOneMemberFolder() = withEmptyPage { home, page, _ ->
        val apps = controller.drawerApps.value.filter { it.key.userSerial == serial }
            .groupBy { it.label }.values.mapNotNull { it.singleOrNull() }.take(2)
        assertEquals(2, apps.size)
        for (folder in listOf(false, true)) {
            chooseTile(home, LocalShortcut.APPS)
            if (!folder) changeUnrelatedPackage(home)
            val chosen = if (folder) apps.take(1) else apps.reversed()
            for (app in chosen) {
                filterChoices(app.label)
                val row = awaitNode(app.label) { it.isCheckable && it.containsLabel(app.accessibilityLabel) }
                assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                awaitNode("checked ${app.label}") { it.isChecked && it.containsLabel(app.accessibilityLabel) }
            }
            val confirm = if (folder) R.string.shortcut_picker_folder else R.string.shortcut_picker_individual
            assertTrue(button(confirm).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val count = if (folder) 3 else 2
            withTimeout(10_000) { controller.state.first { it.activePageId == page && it.workspaceCells.size == count } }
            val pins = items.getAll().filter { it.pageId == page }.sortedBy { it.cellIndex }
            assertEquals(apps.reversed().map { it.key }, pins.map { it.pinKey() })
            if (folder) {
                val added = folders.getAll().single { it.pageId == page }
                assertEquals(2, added.cellIndex)
                assertEquals(chosen.single().key, items.folderMembersInOrder(added.id).single().pinKey())
            }
        }
    }

    @Test
    fun refreshingHomeIconsKeepsTheFilteredSelectionOnAnOccupiedPage() = withEmptyPage { home, page, _ ->
        val app = controller.drawerApps.value.first { it.key.userSerial == serial && it.icon != null }
        items.insert(WorkspaceItemEntity(
            packageName = app.packageName, className = app.key.className, userSerial = serial,
            container = Container.WORKSPACE.name, cellIndex = 1, pageId = page,
        ))
        val before = withTimeout(10_000) {
            controller.state.first { it.activePageId == page && it.workspaceCells[1] is CellContent.App }
        }
        chooseTile(home, LocalShortcut.APPS)
        filterChoices(app.label)
        val row = awaitNode(app.label) { it.isCheckable && it.containsLabel(app.accessibilityLabel) }
        assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val query = "no-match-43729"
        filterChoices(query)
        val selected = context.getString(R.string.shortcut_picker_selected, 1)
        awaitNode(selected) { it.text?.toString() == selected }
        controller.refreshAppArtwork()
        withTimeout(10_000) { controller.state.first { it.workspaceCells != before.workspaceCells } }
        awaitActivity(home, "refreshed pin") {
            val pin = it.findViewById<WorkspaceView>(R.id.workspace).contentAt(1) as? CellContent.App
            pin?.app?.key == app.key && pin != before.workspaceCells[1]
        }
        awaitNode("retained query") { it.isEditable && it.text?.toString() == query }
        awaitNode(selected) { it.text?.toString() == selected }
        filterChoices(app.label)
        awaitNode("preserved selection") { it.isChecked && it.containsLabel(app.accessibilityLabel) }
        assertTrue(button(R.string.shortcut_picker_close).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertEquals(listOf(1), items.getAll().filter { it.pageId == page }.map { it.cellIndex })
    }

    @Test
    fun explicitAppScreenIsSavedOnlyAfterChoosingItsActivity() = withEmptyPage { home, page, _ ->
        chooseTile(home, LocalShortcut.ACTIVITY)
        changeUnrelatedPackage(home)
        val name = SettingsActivity::class.java.name
        filterChoices(name)
        val screen = awaitNode("exported settings screen") { it.isClickable && !it.isEditable && it.containsLabel(name) }
        assertTrue(items.getAll().none { it.pageId == page })
        assertTrue(screen.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        withTimeout(10_000) { controller.state.first { it.activePageId == page && it.workspaceCells.isNotEmpty() } }
        assertEquals(AppKey(context.packageName, name, serial), items.getAll().single { it.pageId == page }.pinKey())
    }

    private fun shortcutTile(kind: LocalShortcut): AccessibilityNodeInfo {
        val options = context.getString(R.string.a11y_home_options)
        val workspace = awaitNode(options) { node ->
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK && it.label?.toString() == options }
        }
        assertTrue(workspace.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        val widgets = context.getString(R.string.home_edit_widgets)
        val handle = awaitNode(widgets) { node ->
            node.contentDescription?.toString() == widgets && node.actionList.any { it.id == ACTION_EXPAND.id }
        }
        assertTrue(handle.performAction(ACTION_EXPAND.id))
        val search = awaitNode("widget search") { node ->
            node.isEditable && node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
        }
        val title = context.getString(kind.titleRes)
        val query = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, title) }
        assertTrue(search.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, query))
        val pm = context.packageManager
        val provider = pm.getUserBadgedLabel(context.applicationInfo.loadLabel(pm), Process.myUserHandle()).toString()
        val group = awaitNode("personal $provider") { node ->
            node.actionList.any { it.id == ACTION_EXPAND.id } && node.containsLabel(provider) && node.containsLabel(title)
        }
        assertTrue(group.performAction(ACTION_EXPAND.id))
        val setup = context.getString(R.string.widget_local_setup)
        return awaitNode(title) { node ->
            node.isEnabled && node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK && it.label?.toString() == setup } &&
                node.containsLabel(title)
        }
    }

    private fun dragToWorkspace(home: ActivityScenario<HomeActivity>, tile: AccessibilityNodeInfo): Int {
        val bounds = Rect().also(tile::getBoundsInScreen)
        val startX = bounds.exactCenterX()
        val startY = bounds.exactCenterY()
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue("Touch injection failed: $action", automation.injectInputEvent(event, true)) }
            finally { event.recycle() }
        }
        var x = startX
        var y = startY
        var anchor = -1
        var released = false
        touch(MotionEvent.ACTION_DOWN, x, y)
        try {
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 100)
            awaitActivity(home, "system drag over unscaled Home") { activity ->
                activity.hasWindowFocus() &&
                    activity.findViewById<LauncherDragLayer>(R.id.launcher_root).isDragActive?.invoke() == true &&
                    activity.findViewById<WorkspaceView>(R.id.workspace).scaleX == 1f
            }
            home.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val localX = workspace.paddingLeft + (workspace.width - workspace.paddingLeft - workspace.paddingRight) * .63f
                val localY = workspace.paddingTop + (workspace.height - workspace.paddingTop - workspace.paddingBottom) * .43f
                anchor = requireNotNull(workspace.cellAtLocal(localX, localY))
                assertTrue("Drop must differ from automatic placement", anchor > 0 && workspace.contentAt(anchor) == null && !workspace.isCellReserved(anchor))
                val origin = IntArray(2).also(workspace::getLocationOnScreen)
                x = origin[0] + localX
                y = origin[1] + localY
            }
            for (step in 1..10) {
                SystemClock.sleep(24)
                touch(MotionEvent.ACTION_MOVE, startX + (x - startX) * step / 10f, startY + (y - startY) * step / 10f)
            }
            SystemClock.sleep(32)
            touch(MotionEvent.ACTION_UP, x, y)
            released = true
            return anchor
        } finally {
            if (!released) touch(MotionEvent.ACTION_CANCEL, x, y)
        }
    }

    private fun awaitActivity(home: ActivityScenario<HomeActivity>, label: String, predicate: (HomeActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            var ready = false
            home.onActivity { ready = predicate(it) }
            if (ready) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Timed out waiting for $label")
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (i in 0 until childCount) getChild(i)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.containsLabel(label: String) = findVisible {
        it.text?.toString()?.contains(label) == true || it.contentDescription?.toString() == label
    } != null

    private fun button(resource: Int, scroll: Boolean = false): AccessibilityNodeInfo {
        val label = context.getString(resource)
        return awaitNode(label, scroll) { it.isClickable && it.isEnabled && it.containsLabel(label) }
    }

    private fun awaitNode(label: String, scroll: Boolean = false, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val root = automation.rootInActiveWindow
            root?.findVisible(predicate)?.let { return it }
            if (scroll) root?.findVisible { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            SystemClock.sleep(if (scroll) 300 else 50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Missing visible control: $label")
    }
}
