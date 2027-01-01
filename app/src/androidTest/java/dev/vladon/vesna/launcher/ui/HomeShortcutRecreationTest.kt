package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.DrawerOpening
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.Container
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeShortcutRecreationTest {
    @Test
    fun keyboardFocusReturnsToTheSameWorkspaceCopy() = verifyShortcutFocus(Container.WORKSPACE, R.id.workspace)

    @Test
    fun keyboardFocusReturnsToTheSameDockCopy() = verifyShortcutFocus(Container.DOCK, R.id.dock)

    @Test
    fun accessibleDrawerPinSurvivesRecreationAndOpensTheDrawerNotSearch(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = VesnaApplication.graph(context)
        val pages = graph.database.workspacePageDao()
        val items = graph.database.workspaceItemDao()
        val controller = graph.controller
        val initial = withTimeout(10_000) { controller.state.first { it.pageIds.isNotEmpty() && it.catalogueReady } }
        val app = context.drawerShortcut()
        assertTrue(initial.apps.none { it.key == app.key })
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val prefs = WorkspacePreferences(raw)
        val keys = listOf(WorkspacePreferences.LAYOUT_LOCKED, WorkspacePreferences.DRAWER_OPENS_BY_SWIPE,
            WorkspacePreferences.DRAWER_OPENS_BY_ICON)
        val saved = raw.all.filterKeys { it in keys }
        val previousMain = graph.workspaceRepository.mainPageId()
        val pageId = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        try {
            // A fresh Home launch selects the main page, even when Settings was on another page.
            assertTrue(graph.workspaceRepository.setMainPage(pageId))
            controller.selectWorkspacePage(pageId)
            withTimeout(10_000) { controller.state.first { it.activePageId == pageId } }
            prefs.drawerOpening = DrawerOpening.SWIPE
            prefs.layoutLocked = true
            assertFalse(graph.workspaceRepository.addToWorkspace(app, pageId))
            assertTrue(items.getAll().none { it.pageId == pageId })
            assertEquals(DrawerOpening.SWIPE, prefs.drawerOpening)
            prefs.layoutLocked = false
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { addDrawerShortcut(it) }
                fun rendered(group: ViewGroup) = group.childCount == 1 &&
                    group.getChildAt(0).contentDescription?.toString() == app.label
                withTimeout(10_000) {
                    graph.workspaceRepository.savedLayout.first { layout ->
                        layout.items.any { it.pageId == pageId && it.key == app.key }
                    }
                }
                awaitGroup(scenario, R.id.workspace, "Drawer shortcut is present", ::rendered)
                assertEquals(DrawerOpening.ICON, prefs.drawerOpening)
                scenario.recreate()
                awaitGroup(scenario, R.id.workspace, "The saved alias still resolves", ::rendered)
                scenario.onActivity { activity ->
                    assertTrue(activity.findViewById<WorkspaceView>(R.id.workspace).getChildAt(0).performClick())
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    assertTrue(drawer.isOpen)
                    assertFalse(drawer.isSearchOpen)
                }
            }
        } finally {
            assertTrue(graph.workspaceRepository.setMainPage(previousMain))
            controller.selectWorkspacePage(initial.activePageId)
            graph.database.withTransaction {
                items.getAll().filter { it.pageId == pageId && it.className == DRAWER_SHORTCUT }.forEach { items.deleteById(it.id) }
                pages.deleteIfEmpty(pageId)
            }
            raw.edit().apply {
                keys.forEach { key ->
                    val previous = saved[key] as? Boolean
                    if (previous == null) remove(key) else putBoolean(key, previous)
                }
            }.commit()
            withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && pageId !in it.pageIds } }
        }
    }

    private fun verifyShortcutFocus(container: Container, groupId: Int) = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val db = graph.database
        val items = db.workspaceItemDao()
        val pages = db.workspacePageDao()
        val initial = withTimeout(10_000) {
            controller.state.first {
                it.activePageId in it.pageIds && it.catalogueReady && it.apps.isNotEmpty() && !it.isDragPagePreview
            }
        }
        val app = initial.apps.first()
        val previousMain = graph.workspaceRepository.mainPageId()
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = if (container == Container.DOCK) listOf("gesture_hint_shown", "dock_visible") else listOf("gesture_hint_shown")
        val saved = raw.all.filterKeys { it in keys }
        val (pageId, pinIds, savedDock) = db.withTransaction {
            val pageId = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
            val savedDock = if (container == Container.DOCK) {
                items.getAll().filter { it.container == Container.DOCK.name && it.folderId == null }
            } else {
                emptyList()
            }
            // Move existing dock rows out of the way without replacing their pin identities.
            savedDock.forEachIndexed { index, item ->
                items.updatePlacement(item.id, Container.WORKSPACE.name, index + 8, pageId)
            }
            val pinPage = if (container == Container.WORKSPACE) pageId else null
            val pins = List(2) { index -> items.insert(pin(app.key, container, index, pinPage)) }
            Triple(pageId, pins, savedDock)
        }
        try {
            assertTrue(graph.workspaceRepository.setMainPage(pageId))
            controller.selectWorkspacePage(pageId)
            withTimeout(10_000) {
                controller.state.first { state ->
                    state.mainPageId == pageId && state.activePageId == pageId &&
                        (container != Container.DOCK || state.dock.pins.map { it.id } == pinIds)
                }
            }
            raw.edit().apply { keys.forEach { putBoolean(it, true) } }.commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                fun fixtureRendered(group: ViewGroup) = group.hasWindowFocus() && group.childCount == 2 && (0..1).all {
                    group.getChildAt(it).contentDescription?.toString() == app.accessibilityLabel
                }
                awaitGroup(scenario, groupId, "Both copies must render (pageId=$pageId, pinIds=$pinIds)", ::fixtureRendered)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                scenario.onActivity { activity ->
                    val group = activity.findViewById<ViewGroup>(groupId)
                    assertTrue("The second copy must accept keyboard focus", group.getChildAt(1).requestFocus())
                }
                scenario.recreate()
                awaitGroup(scenario, groupId, "Keyboard focus should return to the same $container copy (pageId=$pageId, pinIds=$pinIds)") { group ->
                    fixtureRendered(group) && group.getChildAt(1).isFocused
                }
            }
        } finally {
            try {
                assertTrue(graph.workspaceRepository.setMainPage(previousMain))
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) {
                    controller.state.first { it.activePageId == initial.activePageId && it.mainPageId == previousMain }
                }
            } finally {
                raw.edit().apply {
                    keys.forEach { key ->
                        val previous = saved[key] as? Boolean
                        if (previous == null) remove(key) else putBoolean(key, previous)
                    }
                }.commit()
                val deleted = db.withTransaction {
                    pinIds.forEach { items.deleteById(it) }
                    savedDock.forEach { items.updatePlacement(it.id, it.container, it.cellIndex, it.pageId, it.exactX, it.exactY) }
                    pages.deleteIfEmpty(pageId)
                }
                assertEquals("Only remove the empty test page", 1, deleted)
            }
            withTimeout(10_000) {
                controller.state.first { it.activePageId == initial.activePageId && it.mainPageId == previousMain && pageId !in it.pageIds }
            }
        }
    }

    private fun pin(key: AppKey, container: Container, cell: Int, pageId: Long?) = WorkspaceItemEntity(
        packageName = key.packageName,
        className = key.className,
        userSerial = key.userSerial,
        container = container.name,
        cellIndex = cell,
        pageId = pageId,
    )

    private fun awaitGroup(
        scenario: ActivityScenario<HomeActivity>,
        groupId: Int,
        message: String,
        condition: (ViewGroup) -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var matches = false
            scenario.onActivity { matches = condition(it.findViewById(groupId)) }
            if (matches) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        var details = ""
        scenario.onActivity { activity ->
            val group = activity.findViewById<ViewGroup>(groupId)
            val state = VesnaApplication.graph(activity).controller.state.value
            val children = (0 until group.childCount).joinToString { index ->
                val child = group.getChildAt(index)
                "$index:${child.javaClass.simpleName}(focused=${child.isFocused}, shown=${child.isShown})"
            }
            details = "activePageId=${state.activePageId}, mainPageId=${state.mainPageId}, " +
                "dockPage=${activity.findViewById<DockView>(R.id.dock).currentPage}, " +
                "profileAccessPending=${activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending}, " +
                "windowFocus=${group.hasWindowFocus()}, currentFocus=${activity.currentFocus}, children=[$children]"
        }
        throw AssertionError("$message; $details")
    }
}
