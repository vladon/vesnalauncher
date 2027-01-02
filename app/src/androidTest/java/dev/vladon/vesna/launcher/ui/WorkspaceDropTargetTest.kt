package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.DockPreferences
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceDropTargetTest {
    @Test
    fun tilesAndHitTestingFollowTheStartEdgeInBothDirections() = withWorkspace { grid, rtl ->
        val columns = GridCanvas.DEFAULT.columns
        val cells = listOf(0, columns - 1, columns)
        grid.bind(GridCanvas.DEFAULT, cells.associateWith { CellContent.App(LauncherApp(AppKey("qa.cell$it", "Main"), "Tile $it")) })
        layOut(grid)
        val start = requireNotNull(grid.findChildForCell(cells[0]))
        val end = requireNotNull(grid.findChildForCell(cells[1]))
        val nextRow = requireNotNull(grid.findChildForCell(cells[2]))
        assertTrue("Cell zero should be on the right in RTL and on the left in LTR", if (rtl) start.left > end.left else start.left < end.left)
        assertEquals(start.left, nextRow.left)
        assertTrue(nextRow.top > start.top)
        for (cell in cells) {
            val tile = requireNotNull(grid.findChildForCell(cell))
            val y = (tile.top + tile.bottom) / 2f
            assertEquals(cell, grid.cellAtLocal(tile.left + 0.25f, y))
            assertEquals(cell, grid.cellAtLocal(tile.right - 0.25f, y))
        }
        assertNull(grid.cellAtLocal(0f, (start.top + start.bottom) / 2f))
        assertNull(grid.cellAtLocal(grid.width - 1f, (start.top + start.bottom) / 2f))
    }

    @Test
    fun emptyDropHighlightUsesTheSameStartEdgeAsTheGrid() = withWorkspace { grid, rtl ->
        layOut(grid)
        val left = grid.width / 8
        val right = grid.width * 7 / 8
        val x = if (rtl) right else left
        val otherX = if (rtl) left else right
        val y = grid.height / 10
        val before = grid.pixels(x, otherX, y)
        grid.showDropHighlight(0)
        val after = grid.pixels(x, otherX, y)
        assertNotEquals("The first logical cell should be highlighted at the start edge", before.first, after.first)
        assertEquals("The opposite cell must not be highlighted", before.second, after.second)
        assertEquals(0, grid.cellAtLocal(x.toFloat(), y.toFloat()))
    }

    @Test
    fun drawerDragDistinguishesProfilesAndCancelsWhenItsSourceDisappears() = runBlocking<Unit> {
        val personal = LauncherApp(AppKey("qa.dual", "Main"), "Tile")
        val work = personal.copy(key = personal.key.copy(userSerial = 10))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val controller = VesnaApplication.graph(context).controller
        val originalPage = withTimeout(10_000) { controller.state.first { it.pageIds.isNotEmpty() }.activePageId }
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val oldHint = prefs.all["gesture_hint_shown"] as? Boolean
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    activity.updateAppCatalogue(listOf(personal, work))
                    workspace.bind(
                        GridCanvas.DEFAULT,
                        mapOf(0 to CellContent.App(personal), 1 to CellContent.App(work)),
                    )
                    workspace.reservedCellsMask = 0
                    workspace.measure(
                        View.MeasureSpec.makeMeasureSpec(workspace.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(workspace.height, View.MeasureSpec.EXACTLY),
                    )
                    workspace.layout(workspace.left, workspace.top, workspace.right, workspace.bottom)
                    val target = requireNotNull(workspace.findChildForCell(0))
                    val other = requireNotNull(workspace.findChildForCell(1))
                    target.visibility = View.INVISIBLE
                    other.visibility = View.INVISIBLE
                    val y = (target.top + target.bottom) / 2
                    val x = (target.left + target.right) / 2
                    val otherX = (other.left + other.right) / 2
                    assertEquals(0, workspace.cellAtLocal(x.toFloat(), y.toFloat()))
                    assertEquals(1, workspace.cellAtLocal(otherX.toFloat(), y.toFloat()))
                    val before = workspace.pixels(x, otherX, y)
                    val down = SystemClock.uptimeMillis()
                    val workspaceBounds = root.boundsOf(workspace)

                    fun send(action: Int, localX: Int) {
                        val event = MotionEvent.obtain(
                            down, SystemClock.uptimeMillis(), action,
                            (workspaceBounds.left + localX).toFloat(), (workspaceBounds.top + y).toFloat(), 0,
                        )
                        try {
                            if (action == MotionEvent.ACTION_CANCEL) root.dispatchTouchEvent(event) else root.onTouchEvent(event)
                        } finally {
                            event.recycle()
                        }
                    }

                    requireNotNull(drawer.onItemDragStarted)(personal, drawer)
                    try {
                        send(MotionEvent.ACTION_MOVE, x)
                        assertEquals("The app already pinned here must not show a drop preview", before, workspace.pixels(x, otherX, y))
                        send(MotionEvent.ACTION_MOVE, otherX)
                        val after = workspace.pixels(x, otherX, y)
                        assertEquals(before.first, after.first)
                        assertNotEquals("A copy in the other profile is a valid drop target", before.second, after.second)

                        activity.updateAppCatalogue(listOf(personal.copy(label = "Renamed"), work))
                        assertEquals("A catalogue refresh that retains the app keeps the preview", after, workspace.pixels(x, otherX, y))
                        activity.updateAppCatalogue(listOf(work))
                        assertEquals("The other profile cannot keep a disappearing app's drag alive", before, workspace.pixels(x, otherX, y))
                        activity.updateAppCatalogue(listOf(personal, work))
                        send(MotionEvent.ACTION_MOVE, otherX)
                        assertEquals("Returning to the catalogue does not revive the cancelled gesture", before, workspace.pixels(x, otherX, y))
                    } finally {
                        send(MotionEvent.ACTION_CANCEL, x)
                    }
                }
            }
        } finally {
            try {
                controller.selectWorkspacePage(originalPage)
                withTimeout(10_000) {
                    controller.state.first { it.activePageId == originalPage }
                }
            } finally {
                val editor = prefs.edit()
                if (oldHint == null) editor.remove("gesture_hint_shown")
                else editor.putBoolean("gesture_hint_shown", oldHint)
                check(editor.commit())
            }
        }
    }

    @Test
    fun dragPreviewsFollowNestedDockAcrossPlacementsInsetsAndDirections(): Unit = withDragFixture { fixture ->
        fixture.scenario.onActivity { activity ->
            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
            val dock = activity.findViewById<DockView>(R.id.dock)
            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
            val preferences = WorkspacePreferences(activity)
            val previousInsets = requireNotNull(ViewCompat.getRootWindowInsets(root))
            val density = root.resources.displayMetrics.density
            val navigation = (32 * density).toInt()
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(
                    (24 * density).toInt(), 0, (37 * density).toInt(), navigation,
                ))
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()

            fun relayout() {
                repeat(3) {
                    root.forceLayout()
                    root.measure(
                        View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
                    )
                    root.layout(root.left, root.top, root.right, root.bottom)
                }
                // Dock-area layout can update workspace padding after its previous measurement.
                workspace.forceLayout()
                workspace.measure(
                    View.MeasureSpec.makeMeasureSpec(workspace.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(workspace.height, View.MeasureSpec.EXACTLY),
                )
                workspace.layout(workspace.left, workspace.top, workspace.right, workspace.bottom)
            }

            fun sendRoot(action: Int, x: Int, y: Int) {
                val now = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(now, now, action, x.toFloat(), y.toFloat(), 0)
                try {
                    if (action == MotionEvent.ACTION_CANCEL) root.dispatchTouchEvent(event)
                    else root.onTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }

            activity.updateSystemBarInsets(insets)
            try {
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    workspace.layoutDirection = direction
                    dock.layoutDirection = direction
                    for (placement in HomeSearchBarPlacement.entries) {
                        preferences.searchBarPlacement = placement
                        relayout()
                        val label = "$placement direction=$direction"
                        val workspaceBounds = root.boundsOf(workspace)
                        val dockBounds = root.boundsOf(dock)
                        val dockAreaBounds = root.boundsOf(activity.findViewById(R.id.home_dock_area))
                        val navigationY = dockAreaBounds.bottom - navigation / 2f
                        assertTrue("Navigation inset must be below the dock: $label", navigationY >= dockBounds.bottom)
                        val (workspaceX, workspaceY) = workspace.cellPoint(fixture.grid, 1)
                        val workspaceRootX = workspaceBounds.left + workspaceX
                        val workspaceRootY = workspaceBounds.top + workspaceY
                        assertTrue("Workspace must be above the dock: $label", workspaceRootY < dockBounds.top)
                        val contentWidth = dock.width - dock.paddingLeft - dock.paddingRight
                        val fromStart = contentWidth * 3 / (2 * dock.capacity)
                        val dockX = if (direction == View.LAYOUT_DIRECTION_RTL) {
                            dock.width - dock.paddingRight - fromStart
                        } else {
                            dock.paddingLeft + fromStart
                        }
                        val dockY = (dock.paddingTop + dock.height - dock.paddingBottom) / 2
                        assertEquals("The empty second dock slot: $label", 1, dock.slotAtLocalX(dockX.toFloat()))
                        val dockRootX = dockBounds.left + dockX
                        val dockRootY = dockBounds.top + dockY
                        val beforeWorkspace = workspace.pixel(workspaceX, workspaceY)
                        val beforeDock = dock.pixel(dockX, dockY)
                        val source = requireNotNull(workspace.findChildForCell(0))

                        requireNotNull(workspace.onDragStarted)(0, fixture.app, source)
                        try {
                            requireNotNull(workspace.onDragProgress)(
                                (dockRootX - workspaceBounds.left).toFloat(),
                                (dockRootY - workspaceBounds.top).toFloat(),
                            )
                            assertNotEquals("Workspace-to-dock preview: $label", beforeDock, dock.pixel(dockX, dockY))
                            assertEquals(beforeWorkspace, workspace.pixel(workspaceX, workspaceY))

                            requireNotNull(workspace.onDragProgress)(workspaceX.toFloat(), workspaceY.toFloat())
                            assertEquals(beforeDock, dock.pixel(dockX, dockY))
                            assertNotEquals("Workspace preview: $label", beforeWorkspace, workspace.pixel(workspaceX, workspaceY))

                            requireNotNull(workspace.onDragProgress)(
                                (dockRootX - workspaceBounds.left).toFloat(),
                                (navigationY - workspaceBounds.top),
                            )
                            assertEquals("Navigation inset is not a dock target: $label", beforeDock, dock.pixel(dockX, dockY))
                            assertEquals(beforeWorkspace, workspace.pixel(workspaceX, workspaceY))
                            requireNotNull(workspace.onDragProgress)(
                                (dockBounds.left - 1 - workspaceBounds.left).toFloat(),
                                (dockRootY - workspaceBounds.top).toFloat(),
                            )
                            assertEquals("Outside the side inset is not a dock target: $label", beforeDock, dock.pixel(dockX, dockY))
                        } finally {
                            requireNotNull(workspace.onDragReleased)(0f, 0f, true, true, fixture.app, source)
                        }

                        val dockAnchor = dock.getChildAt(0)
                        val dockEntry = DockEntry.App(DockPin(fixture.dockPinId, fixture.app))
                        requireNotNull(dock.onDragStarted)(dockEntry, dockAnchor)
                        try {
                            requireNotNull(dock.onDragProgress)(
                                (workspaceRootX - dockBounds.left).toFloat(),
                                (workspaceRootY - dockBounds.top).toFloat(),
                            )
                            assertNotEquals("Dock-to-workspace preview: $label", beforeWorkspace, workspace.pixel(workspaceX, workspaceY))
                        } finally {
                            requireNotNull(dock.onDragReleased)(0f, 0f, true, true, dockEntry, dockAnchor)
                        }

                        requireNotNull(drawer.onItemDragStarted)(fixture.app, drawer)
                        try {
                            sendRoot(MotionEvent.ACTION_MOVE, workspaceRootX, workspaceRootY)
                            assertNotEquals("Drawer-to-workspace preview: $label", beforeWorkspace, workspace.pixel(workspaceX, workspaceY))
                            sendRoot(MotionEvent.ACTION_MOVE, dockRootX, dockRootY)
                            assertEquals(beforeWorkspace, workspace.pixel(workspaceX, workspaceY))
                            assertNotEquals("Drawer-to-dock preview: $label", beforeDock, dock.pixel(dockX, dockY))
                        } finally {
                            sendRoot(MotionEvent.ACTION_CANCEL, dockRootX, dockRootY)
                        }
                    }
                }

                preferences.searchBarPlacement = HomeSearchBarPlacement.OFF
                relayout()
                val visibleDockTop = root.boundsOf(dock).top
                dock.visibility = View.GONE
                relayout()
                assertEquals("The hidden dock leaves only the navigation inset", navigation, activity.findViewById<View>(R.id.home_dock_area).height)
                assertEquals("The workspace avoids the navigation inset", navigation, workspace.paddingBottom)
                assertEquals("The controls avoid the navigation inset", navigation, (activity.findViewById<View>(R.id.home_controls).layoutParams as ViewGroup.MarginLayoutParams).bottomMargin)
                val bounds = root.boundsOf(workspace)
                val lastCell = fixture.grid.capacity - 1
                val (sampleX, sampleY) = workspace.cellPoint(fixture.grid, lastCell)
                val (x, y) = workspace.cellPoint(fixture.grid, lastCell, nearBottom = true)
                assertTrue("The hidden dock must release workspace below its former top", bounds.top + y >= visibleDockTop)
                val before = workspace.pixel(sampleX, sampleY)
                val source = requireNotNull(workspace.findChildForCell(0))
                requireNotNull(workspace.onDragStarted)(0, fixture.app, source)
                try {
                    requireNotNull(workspace.onDragProgress)(x.toFloat(), y.toFloat())
                    assertNotEquals("A hidden dock cannot swallow workspace drops", before, workspace.pixel(sampleX, sampleY))
                } finally {
                    requireNotNull(workspace.onDragReleased)(0f, 0f, true, true, fixture.app, source)
                }
            } finally {
                dock.visibility = View.VISIBLE
                activity.updateSystemBarInsets(previousInsets)
            }
        }
    }

    @Test
    fun secondDockPageHighlightsItsLocalSlotRatherThanTheGlobalColumn(): Unit =
        withDragFixture(secondDockPage = true) { fixture ->
            fixture.scenario.onActivity { activity ->
                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val dock = activity.findViewById<DockView>(R.id.dock)
                dock.showPage(1)
                assertEquals(1, dock.currentPage)
                dock.getChildAt(0).visibility = View.INVISIBLE
                val width = dock.width - dock.paddingLeft - dock.paddingRight
                val startDistance = width / (2 * dock.capacity)
                val endDistance = width * (2 * dock.capacity - 1) / (2 * dock.capacity)
                val rtl = dock.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val startX = if (rtl) dock.width - dock.paddingRight - startDistance else dock.paddingLeft + startDistance
                val endX = if (rtl) dock.width - dock.paddingRight - endDistance else dock.paddingLeft + endDistance
                val y = (dock.paddingTop + dock.height - dock.paddingBottom) / 2
                assertEquals(0, dock.slotAtLocalX(startX.toFloat()))
                assertEquals(dock.capacity - 1, dock.slotAtLocalX(endX.toFloat()))
                val beforeStart = dock.pixel(startX, y)
                val beforeEnd = dock.pixel(endX, y)
                val workspaceBounds = root.boundsOf(workspace)
                val dockBounds = root.boundsOf(dock)
                val source = requireNotNull(workspace.findChildForCell(0))
                requireNotNull(workspace.onDragStarted)(0, fixture.app, source)
                try {
                    requireNotNull(workspace.onDragProgress)(
                        (dockBounds.left + startX - workspaceBounds.left).toFloat(),
                        (dockBounds.top + y - workspaceBounds.top).toFloat(),
                    )
                    assertNotEquals("The first slot on page two must be highlighted", beforeStart, dock.pixel(startX, y))
                    assertEquals("The last slot must not be highlighted", beforeEnd, dock.pixel(endX, y))
                } finally {
                    requireNotNull(workspace.onDragReleased)(0f, 0f, true, true, fixture.app, source)
                }
            }
        }

    @Test
    fun workspaceAndDockDropsCommitToThePreviewedTargets(): Unit = withDragFixture { fixture ->
        val graph = VesnaApplication.graph(InstrumentationRegistry.getInstrumentation().targetContext)
        val controller = graph.controller
        fixture.scenario.onActivity { activity ->
            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
            val dock = activity.findViewById<DockView>(R.id.dock)
            WorkspacePreferences(activity).searchBarPlacement = HomeSearchBarPlacement.ABOVE_DOCK
            workspace.layoutDirection = View.LAYOUT_DIRECTION_RTL
            dock.layoutDirection = View.LAYOUT_DIRECTION_RTL
            val density = root.resources.displayMetrics.density
            activity.updateSystemBarInsets(WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(
                    (24 * density).toInt(), 0, (37 * density).toInt(), (32 * density).toInt(),
                ))
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build())
            repeat(3) {
                root.forceLayout()
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
                )
                root.layout(root.left, root.top, root.right, root.bottom)
            }

            val workspaceBounds = root.boundsOf(workspace)
            val dockBounds = root.boundsOf(dock)
            val contentWidth = dock.width - dock.paddingLeft - dock.paddingRight
            val dockX = dock.width - dock.paddingRight - contentWidth * 3 / (2 * dock.capacity)
            val dockY = (dock.paddingTop + dock.height - dock.paddingBottom) / 2
            assertEquals(1, dock.slotAtLocalX(dockX.toFloat()))
            val x = (dockBounds.left + dockX - workspaceBounds.left).toFloat()
            val y = (dockBounds.top + dockY - workspaceBounds.top).toFloat()
            val source = requireNotNull(workspace.findChildForCell(0))
            val before = dock.pixel(dockX, dockY)
            requireNotNull(workspace.onDragStarted)(0, fixture.app, source)
            var released = false
            try {
                requireNotNull(workspace.onDragProgress)(x, y)
                assertNotEquals(before, dock.pixel(dockX, dockY))
                released = true
                requireNotNull(workspace.onDragReleased)(x, y, true, false, fixture.app, source)
            } finally {
                if (!released) requireNotNull(workspace.onDragReleased)(0f, 0f, true, true, fixture.app, source)
            }
        }
        withTimeout(10_000) {
            controller.state.first { state ->
                state.activePageId == fixture.pageId &&
                    state.workspaceCells[0] == null &&
                    state.dock.pins.map { it.id } == listOf(fixture.dockPinId, fixture.workspacePinId)
            }
        }
        val inDock = graph.database.workspaceItemDao().getAll().single { it.id == fixture.workspacePinId }
        assertEquals(Container.DOCK.name, inDock.container)
        assertEquals(1, inDock.cellIndex)
        assertNull(inDock.pageId)

        awaitHome(fixture.scenario, "The moved workspace pin must appear in the dock") { activity ->
            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
            val dock = activity.findViewById<DockView>(R.id.dock)
            activity.renderedPageId() == fixture.pageId && workspace.contentAt(0) == null && dock.childCount == 2
        }
        val dockPin = controller.state.value.dock.pins.single { it.id == fixture.workspacePinId }
        fixture.scenario.onActivity { activity ->
            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
            val dock = activity.findViewById<DockView>(R.id.dock)
            val workspaceBounds = root.boundsOf(workspace)
            val dockBounds = root.boundsOf(dock)
            val (workspaceX, workspaceY) = workspace.cellPoint(fixture.grid, 0)
            val x = (workspaceBounds.left + workspaceX - dockBounds.left).toFloat()
            val y = (workspaceBounds.top + workspaceY - dockBounds.top).toFloat()
            val source = requireNotNull(dock.childAtPin(1))
            val before = workspace.pixel(workspaceX, workspaceY)
            val dockEntry = DockEntry.App(dockPin)
            requireNotNull(dock.onDragStarted)(dockEntry, source)
            var released = false
            try {
                requireNotNull(dock.onDragProgress)(x, y)
                assertNotEquals(before, workspace.pixel(workspaceX, workspaceY))
                released = true
                requireNotNull(dock.onDragReleased)(x, y, true, false, dockEntry, source)
            } finally {
                if (!released) requireNotNull(dock.onDragReleased)(0f, 0f, true, true, dockEntry, source)
            }
        }
        withTimeout(10_000) {
            controller.state.first { state ->
                state.activePageId == fixture.pageId &&
                    (state.workspaceCells[0] as? CellContent.App)?.app?.key == fixture.app.key &&
                    state.dock.pins.map { it.id } == listOf(fixture.dockPinId)
            }
        }
        val backOnWorkspace = graph.database.workspaceItemDao().getAll().single { it.id == fixture.workspacePinId }
        assertEquals(Container.WORKSPACE.name, backOnWorkspace.container)
        assertEquals(fixture.pageId, backOnWorkspace.pageId)
        assertEquals(0, backOnWorkspace.cellIndex)
    }

    @Test
    fun quarantinedPageRejectsSubgridGroupingPreview(): Unit = withDragFixture { fixture ->
        fixture.scenario.onActivity { activity ->
            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
            val dock = activity.findViewById<DockView>(R.id.dock)
            val stateField = HomeActivity::class.java.getDeclaredField("renderedState").apply { isAccessible = true }
            val render = HomeActivity::class.java.getDeclaredMethod("render", LauncherUiState::class.java).apply { isAccessible = true }
            val original = stateField.get(activity) as LauncherUiState
            val pin = original.dock.pins.single { it.id == fixture.dockPinId }
            val subgrid = original.grid.copy(subgrid = true)
            try {
                for ((mask, shouldPreview) in listOf((1L shl 1) to true, -1L to false, (1L shl 1) to true)) {
                    render.invoke(activity, original.copy(grid = subgrid, reservedWorkspaceCellsMask = mask))
                    workspace.forceLayout()
                    workspace.measure(
                        View.MeasureSpec.makeMeasureSpec(workspace.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(workspace.height, View.MeasureSpec.EXACTLY),
                    )
                    workspace.layout(workspace.left, workspace.top, workspace.right, workspace.bottom)
                    assertEquals(mask, workspace.reservedCellsMask)
                    val target = requireNotNull(workspace.findChildForCell(0))
                    val previousVisibility = target.visibility
                    target.visibility = View.INVISIBLE
                    try {
                        val workspaceBounds = root.boundsOf(workspace)
                        val dockBounds = root.boundsOf(dock)
                        val (targetX, targetY) = workspace.cellPoint(subgrid, 0)
                        val x = (workspaceBounds.left + targetX - dockBounds.left).toFloat()
                        val y = (workspaceBounds.top + targetY - dockBounds.top).toFloat()
                        val before = workspace.pixel(targetX, targetY)
                        val anchor = requireNotNull(dock.childAtPin(0))
                        val entry = DockEntry.App(pin)
                        requireNotNull(dock.onDragStarted)(entry, anchor)
                        var released = false
                        try {
                            requireNotNull(dock.onDragProgress)(x, y)
                            if (shouldPreview) assertNotEquals("A partially reserved page permits grouping", before, workspace.pixel(targetX, targetY))
                            else assertEquals("A quarantined page must not preview grouping", before, workspace.pixel(targetX, targetY))
                            released = true
                            requireNotNull(dock.onDragReleased)(x, y, true, shouldPreview, entry, anchor)
                        } finally {
                            if (!released) requireNotNull(dock.onDragReleased)(0f, 0f, true, true, entry, anchor)
                        }
                    } finally {
                        target.visibility = previousVisibility
                    }
                }
            } finally {
                render.invoke(activity, original)
            }
        }
    }

    @Test
    fun folderDragSkipsTheHiddenPinAndStillDropsInAnEmptyCell() = withWorkspace { grid, rtl ->
        val folder = Folder(1L, "Fixture folder", 0)
        grid.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.FolderCell(folder, memberCount = 2)))
        grid.reservedCellsMask = 1L shl 1
        layOut(grid)

        val tile = requireNotNull(grid.findChildForCell(0))
        val x = (tile.left + tile.right) / 2
        val y = (tile.top + tile.bottom) / 2
        val gutter = if (grid.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            (8 * grid.resources.displayMetrics.density).toInt() else 0
        val cellWidth = (grid.width - grid.paddingLeft - grid.paddingRight - 2 * gutter) / GridCanvas.DEFAULT.columns
        val step = if (rtl) -cellWidth else cellWidth
        val reservedX = x + step
        val emptyX = x + 2 * step
        assertEquals(1, grid.cellAtLocal(reservedX.toFloat(), y.toFloat()))
        assertEquals(2, grid.cellAtLocal(emptyX.toFloat(), y.toFloat()))
        assertNull(grid.findChildForCell(1))
        val before = grid.pixels(reservedX, emptyX, y)
        val drops = mutableListOf<Int>()
        grid.onFolderDragReleased = { _, cell, _, _, _ -> if (cell != null) drops += cell }

        fun drag(to: Int, preview: () -> Unit) {
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, at: Int) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.toFloat(), y.toFloat(), 0)
                try {
                    grid.dispatchTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }
            send(MotionEvent.ACTION_DOWN, x)
            try {
                assertTrue(tile.performLongClick())
                send(MotionEvent.ACTION_MOVE, to)
                preview()
                send(MotionEvent.ACTION_UP, to)
            } finally {
                if (grid.isDragging) send(MotionEvent.ACTION_CANCEL, to)
            }
        }

        drag(reservedX) { assertEquals(before, grid.pixels(reservedX, emptyX, y)) }
        assertTrue(drops.isEmpty())
        drag(emptyX) {
            val after = grid.pixels(reservedX, emptyX, y)
            assertEquals(before.first, after.first)
            assertNotEquals(before.second, after.second)
        }
        assertEquals(listOf(2), drops)
    }

    @Test
    fun folderDragAcceptsVisibleAppsButKeepsOtherTargetsReserved() = withWorkspace { grid, rtl ->
        val folder = Folder(1L, "Dragged folder", 0)
        val otherFolder = Folder(2L, "Other folder", 2)
        val app = CellContent.App(LauncherApp(AppKey("qa.visible", "Main"), "Visible"))
        val widget = WidgetEntity(
            appWidgetId = 42, providerPackage = "qa", providerClass = "qa.Widget",
            pageId = 1, cellIndex = 4, spanX = 2, spanY = 1,
        )
        grid.bind(GridCanvas.DEFAULT, mapOf(
            0 to CellContent.FolderCell(folder, memberCount = 2),
            1 to app,
            2 to CellContent.FolderCell(otherFolder, memberCount = 2),
            4 to CellContent.WidgetCell(widget),
        ))
        val reserved = (1L shl 3) or (1L shl 4) or (1L shl 5)
        grid.reservedCellsMask = reserved
        layOut(grid)

        val tile = requireNotNull(grid.findChildForCell(0))
        val appTile = requireNotNull(grid.findChildForCell(1))
        val x = (tile.left + tile.right) / 2
        val y = (tile.top + tile.bottom) / 2
        val density = grid.resources.displayMetrics.density
        val gutter = if (grid.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) (8 * density).toInt() else 0
        val cellWidth = (grid.width - grid.paddingLeft - grid.paddingRight - 2 * gutter) /
            GridCanvas.DEFAULT.columns
        val cellHeight = (grid.height - grid.paddingTop - grid.paddingBottom - 2 * gutter) /
            GridCanvas.DEFAULT.rows
        val step = if (rtl) -cellWidth else cellWidth
        fun point(cell: Int): Pair<Int, Int> =
            (x + step * (cell % GridCanvas.DEFAULT.columns)) to (y + cellHeight * (cell / GridCanvas.DEFAULT.columns))
        val sampleX = appTile.left + (8 * density).toInt().coerceAtLeast(1)
        val before = grid.pixel(sampleX, y)
        val drops = mutableListOf<Pair<Folder, Int?>>()
        grid.onFolderDragReleased = { dropped, cell, _, _, _ -> drops += dropped to cell }

        // Folder-member drags still require an empty cell.
        val (appX, appY) = point(1)
        val (emptyX, emptyY) = point(6)
        assertNull(grid.folderDropTarget(appX.toFloat(), appY.toFloat()))
        assertEquals(6, grid.folderDropTarget(emptyX.toFloat(), emptyY.toFloat()))

        fun drag(cell: Int, preview: () -> Unit = {}) {
            val (targetX, targetY) = point(cell)
            assertEquals(cell, grid.cellAtLocal(targetX.toFloat(), targetY.toFloat()))
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, atX: Int, atY: Int) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, atX.toFloat(), atY.toFloat(), 0)
                try {
                    grid.dispatchTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }
            send(MotionEvent.ACTION_DOWN, x, y)
            try {
                assertTrue(tile.performLongClick())
                send(MotionEvent.ACTION_MOVE, targetX, targetY)
                preview()
                send(MotionEvent.ACTION_UP, targetX, targetY)
            } finally {
                if (grid.isDragging) send(MotionEvent.ACTION_CANCEL, targetX, targetY)
            }
        }

        drag(1) { assertNotEquals(before, grid.pixel(sampleX, y)) }
        for (cell in listOf(2, 3, 4, 5)) drag(cell)
        grid.reservedCellsMask = reserved or (1L shl 1)
        drag(1) { assertEquals(before, grid.pixel(sampleX, y)) }
        assertEquals(listOf<Int?>(1, null, null, null, null, null), drops.map { it.second })
        assertTrue(drops.all { it.first == folder })

        // A page-preview rebind may remove the source tile while the drag stays active.
        grid.reservedCellsMask = 0
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, atX: Int, atY: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, atX.toFloat(), atY.toFloat(), 0)
            try {
                grid.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        send(MotionEvent.ACTION_DOWN, x, y)
        try {
            assertTrue(tile.performLongClick())
            assertTrue("The held folder must start a drag", grid.isDragging)
            send(MotionEvent.ACTION_MOVE, emptyX, emptyY)
            assertTrue("Moving to the preview page must keep the drag", grid.isDragging)
            grid.bind(GridCanvas.DEFAULT, mapOf(1 to app), isDragPagePreview = true)
            assertTrue("Replacing preview-page children must keep the drag", grid.isDragging)
            layOut(grid)
            assertTrue("Laying out unchanged preview geometry must keep the drag", grid.isDragging)
            val previewBefore = grid.pixel(sampleX, y)
            send(MotionEvent.ACTION_MOVE, appX, appY)
            assertNotEquals(previewBefore, grid.pixel(sampleX, y))
            send(MotionEvent.ACTION_UP, appX, appY)
            assertEquals(folder to 1, drops.last())
        } finally {
            if (grid.isDragging) send(MotionEvent.ACTION_CANCEL, appX, appY)
        }
    }

    @Test
    fun nonDefaultGeometryMirrorsTilesAndHitTargetsAcrossAResize() = withWorkspace { grid, rtl ->
        fun tile(cell: Int) = CellContent.App(LauncherApp(AppKey("qa.resize.cell$cell", "Main"), "Tile $cell"))
        val narrow = GridCanvas(columns = 3, rows = 4)
        val grown = GridCanvas(columns = 4, rows = 6)
        val cells = mapOf(
            0 to tile(0),
            narrow.columns - 1 to tile(narrow.columns - 1),
            narrow.columns to tile(narrow.columns),
            narrow.capacity - 1 to tile(narrow.capacity - 1),
        )
        grid.bind(narrow, cells)
        layOut(grid)
        assertFalse("Laying out consumes the scheduled resize", grid.isLayoutRequested)

        val first = requireNotNull(grid.findChildForCell(0))
        val rowEnd = requireNotNull(grid.findChildForCell(narrow.columns - 1))
        val nextRow = requireNotNull(grid.findChildForCell(narrow.columns))
        val last = requireNotNull(grid.findChildForCell(narrow.capacity - 1))
        assertTrue(
            "Cell zero belongs at the reading start edge",
            if (rtl) first.left > rowEnd.left else first.left < rowEnd.left,
        )
        assertEquals("A new row starts in the same column", first.left, nextRow.left)
        assertTrue(nextRow.top > first.top)
        assertTrue("The final cell sits on the final row", last.top > nextRow.top)
        for (cell in cells.keys) {
            val tileView = requireNotNull(grid.findChildForCell(cell))
            val y = (tileView.top + tileView.bottom) / 2f
            assertEquals(cell, grid.cellAtLocal(tileView.left + 0.25f, y))
            assertEquals(cell, grid.cellAtLocal(tileView.right - 0.25f, y))
        }
        assertNull(grid.cellAtLocal(0f, (first.top + first.bottom) / 2f))

        // Hit testing resolves the second row's first cell from its center.
        val previousLeft = nextRow.left
        val previousTop = nextRow.top
        val probeX = (nextRow.left + nextRow.right) / 2f
        val probeY = (nextRow.top + nextRow.bottom) / 2f
        assertEquals(narrow.columns, grid.cellAtLocal(probeX, probeY))

        // The same cells with only different geometry must still resize.
        grid.bind(grown, cells)
        assertTrue("A geometry-only change reschedules layout", grid.isLayoutRequested)
        layOut(grid)
        val moved = requireNotNull(grid.findChildForCell(narrow.columns))
        assertTrue(
            "The second row's first cell reflows into the wider grid",
            moved.top != previousTop || moved.left != previousLeft,
        )
        assertTrue(
            "Cell zero keeps the reading start edge after the resize",
            if (rtl) first.left > moved.left else first.left < moved.left,
        )
        assertEquals("Hit testing mirrors the new geometry", narrow.columns, grid.cellAtLocal((moved.left + moved.right) / 2f, (moved.top + moved.bottom) / 2f))
        assertEquals("Old coordinates resolve against the new grid", 2 * grown.columns, grid.cellAtLocal(probeX, probeY))
        assertTrue("The final cell stays on the final row", last.top > moved.top)
    }

    @Test
    fun gridChangeCancelsDockHoldsAndDragsWithoutCommitting(): Unit = withDragFixture { fixture ->
        fixture.scenario.onActivity { activity ->
            val dock = activity.findViewById<DockView>(R.id.dock)
            val tile = dock.getChildAt(0)
            val stateField = HomeActivity::class.java.getDeclaredField("renderedState").apply { isAccessible = true }
            val render = HomeActivity::class.java.getDeclaredMethod("render", LauncherUiState::class.java).apply { isAccessible = true }
            val originalState = stateField.get(activity) as LauncherUiState
            val releases = mutableListOf<Pair<Boolean, Boolean>>()
            val originalRelease = requireNotNull(dock.onDragReleased)
            var menus = 0
            var launches = 0
            dock.onDragReleased = { x, y, moved, cancelled, app, source ->
                releases += moved to cancelled
                originalRelease(x, y, moved, cancelled, app, source)
            }
            dock.onAppOptions = { _, _ -> menus++ }
            dock.onAppClick = { _ -> launches++ }

            try {
                for (moved in listOf(false, true)) {
                    releases.clear()
                    val down = SystemClock.uptimeMillis()
                    val x = (tile.left + tile.right) / 2f
                    val y = (tile.top + tile.bottom) / 2f
                    fun send(action: Int, atX: Float) {
                        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, atX, y, 0)
                        try {
                            dock.dispatchTouchEvent(event)
                        } finally {
                            event.recycle()
                        }
                    }
                    val endX = x + if (moved) 2 * ViewConfiguration.get(activity).scaledTouchSlop else 0
                    send(MotionEvent.ACTION_DOWN, x)
                    assertTrue(tile.performLongClick())
                    if (moved) send(MotionEvent.ACTION_MOVE, endX)
                    assertTrue(tile.alpha < 1f)
                    render.invoke(activity, originalState)
                    assertTrue("Rendering unchanged geometry keeps the hold", tile.alpha < 1f)
                    assertTrue(releases.isEmpty())
                    val grid = originalState.grid
                    val changedGrid = if (grid.columns == 3 && grid.rows == 4) {
                        GridCanvas(columns = 4, rows = 6)
                    } else {
                        GridCanvas(columns = 3, rows = 4)
                    }
                    render.invoke(activity, originalState.copy(grid = changedGrid))
                    assertEquals(1f, tile.alpha, 0f)
                    assertEquals(listOf(moved to true), releases)
                    send(MotionEvent.ACTION_UP, endX)
                    assertEquals(listOf(moved to true), releases)
                    assertEquals(0, menus)
                    assertEquals(0, launches)
                    render.invoke(activity, originalState)
                }
            } finally {
                render.invoke(activity, originalState)
            }
        }
    }

    @Test
    fun paddedDropTargetsKeepWorkProfilesAndHiddenCellsSeparate() = withWorkspace { grid, _ ->
        val personal = LauncherApp(AppKey("qa.padded.profile", "Main"), "Tile")
        val work = personal.copy(key = personal.key.copy(userSerial = 10))
        val cells = mapOf(0 to CellContent.App(personal), 1 to CellContent.App(work))
        grid.bind(GridCanvas.DEFAULT, cells)
        grid.reservedCellsMask = 1L shl 2
        grid.setWorkspacePadding(12, 8)
        layOut(grid)
        val first = requireNotNull(grid.findChildForCell(0))
        val second = requireNotNull(grid.findChildForCell(1))
        for ((cell, tile) in listOf(0 to first, 1 to second)) {
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            assertEquals(cell to cells.getValue(cell), grid.contentAtLocal(x, y))
        }
        val step = (second.left - first.left).toFloat()
        val hiddenX = (second.left + second.right) / 2f + step
        val hiddenY = (second.top + second.bottom) / 2f
        assertEquals(2, grid.cellAtLocal(hiddenX, hiddenY))
        assertNull(grid.findChildForCell(2))
        assertNull(grid.contentAtLocal(hiddenX, hiddenY))
        assertNull(grid.folderDropTarget(hiddenX, hiddenY))
    }

    @Test
    fun paddingOrOriginChangesCancelStaleDrags() = withWorkspace { grid, _ ->
        val app = CellContent.App(LauncherApp(AppKey("qa.padding.drag", "Main"), "Tile"))
        grid.bind(GridCanvas.DEFAULT, mapOf(0 to app))
        layOut(grid)
        val released = mutableListOf<Boolean>()
        grid.onDragReleased = { _, _, _, cancelled, _, _ -> released += cancelled }
        fun startDrag() {
            val tile = requireNotNull(grid.findChildForCell(0))
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN,
                (tile.left + tile.right) / 2f, (tile.top + tile.bottom) / 2f, 0)
            try { grid.dispatchTouchEvent(down) } finally { down.recycle() }
            assertTrue(tile.performLongClick())
            assertTrue(grid.isDragging)
        }
        startDrag()
        grid.setWorkspacePadding(8, 0)
        assertFalse(grid.isDragging)
        assertEquals(listOf(true), released)
        layOut(grid)
        startDrag()
        grid.setPadding(grid.paddingLeft + 1, grid.paddingTop, grid.paddingRight - 1, grid.paddingBottom)
        layOut(grid)
        assertFalse("An origin shift cancels a drag even when cell sizes do not change", grid.isDragging)
        assertEquals(listOf(true, true), released)
        assertEquals(app, grid.contentAt(0))
    }

    @Test
    fun repeatedRtlResolutionKeepsDragsButDirectionChangesCancelThem() = withWorkspace { grid, rtl ->
        val app = CellContent.App(LauncherApp(AppKey("qa.direction.drag", "Main"), "Tile"))
        grid.bind(GridCanvas.DEFAULT, mapOf(0 to app))
        layOut(grid)
        val released = mutableListOf<Boolean>()
        grid.onDragReleased = { _, _, _, cancelled, _, _ -> released += cancelled }
        val tile = requireNotNull(grid.findChildForCell(0))
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN,
            (tile.left + tile.right) / 2f, (tile.top + tile.bottom) / 2f, 0)
        try { grid.dispatchTouchEvent(down) } finally { down.recycle() }
        try {
            assertTrue(tile.performLongClick())
            assertTrue(grid.isDragging)
            grid.onRtlPropertiesChanged(grid.layoutDirection)
            assertTrue("Resolving the same direction keeps the drag", grid.isDragging)
            assertTrue(released.isEmpty())
            grid.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
            assertFalse("A real direction change cancels the drag", grid.isDragging)
            assertEquals(listOf(true), released)
        } finally {
            if (grid.isDragging) grid.cancelDrag()
        }
    }

    @Test
    fun unchangedGeometryKeepsDragsAndHighlightsWhileAResizeEndsThem() = withWorkspace { grid, rtl ->
        val cells = mapOf(0 to CellContent.App(LauncherApp(AppKey("qa.hold.cell", "Main"), "Tile")))
        grid.bind(GridCanvas.DEFAULT, cells)
        layOut(grid)
        val columns = GridCanvas.DEFAULT.columns
        val rows = GridCanvas.DEFAULT.rows
        val gutter = if (grid.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            (8 * grid.resources.displayMetrics.density).toInt() else 0
        val cellWidth = (grid.width - grid.paddingLeft - grid.paddingRight - 2 * gutter) / columns
        val cellHeight = (grid.height - grid.paddingTop - grid.paddingBottom - 2 * gutter) / rows
        // The far end of the bottom row is empty under both geometries below.
        val farColumn = if (rtl) 0 else columns - 1
        val farX = grid.paddingLeft + gutter + farColumn * cellWidth + cellWidth / 2
        val farY = grid.paddingTop + gutter + (rows - 1) * cellHeight + cellHeight / 2
        assertEquals(GridCanvas.DEFAULT.capacity - 1, grid.cellAtLocal(farX.toFloat(), farY.toFloat()))

        grid.showDropHighlight(GridCanvas.DEFAULT.capacity - 1)
        val highlighted = grid.pixel(farX, farY)
        grid.bind(GridCanvas.DEFAULT, cells)
        assertEquals("An unchanged grid keeps the current highlight", highlighted, grid.pixel(farX, farY))
        val resized = GridCanvas(columns = 2, rows = 2)
        grid.bind(resized, cells)
        assertTrue("A geometry-only change reschedules layout", grid.isLayoutRequested)
        layOut(grid)
        assertNotEquals("Stale highlights do not survive the resize", highlighted, grid.pixel(farX, farY))

        val released = mutableListOf<Boolean>()
        grid.onDragReleased = { _, _, _, cancelled, _, _ -> released += cancelled }
        val tile = requireNotNull(grid.findChildForCell(0))
        val x = (tile.left + tile.right) / 2
        val y = (tile.top + tile.bottom) / 2
        val down = SystemClock.uptimeMillis()

        fun send(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
            try {
                grid.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }

        send(MotionEvent.ACTION_DOWN)
        try {
            assertTrue(tile.performLongClick())
            assertTrue(grid.isDragging)
            grid.bind(resized, cells)
            assertTrue("An unchanged grid does not end an eligible drag", grid.isDragging)
            assertTrue(released.isEmpty())
            grid.bind(GridCanvas.DEFAULT, cells)
            assertFalse("A geometry change ends the active drag", grid.isDragging)
            assertEquals(listOf(true), released)
        } finally {
            if (grid.isDragging) send(MotionEvent.ACTION_CANCEL)
        }
    }

    private data class DragFixture(
        val scenario: ActivityScenario<HomeActivity>,
        val app: LauncherApp,
        val pageId: Long,
        val workspacePinId: Long,
        val dockPinId: Long,
        val grid: GridCanvas,
    )

    private fun withDragFixture(secondDockPage: Boolean = false, exercise: suspend (DragFixture) -> Unit) = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val db = graph.database
        val items = db.workspaceItemDao()
        val pages = db.workspacePageDao()
        val initial = withTimeout(10_000) {
            controller.state.first { it.pageIds.isNotEmpty() && it.apps.any { app -> app.key.shortcutId == null } }
        }
        val app = initial.apps.first { it.key.shortcutId == null }
        val dockCount = if (secondDockPage) initial.dockCapacity + 1 else 1
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val oldLock = prefs.all[WorkspacePreferences.LAYOUT_LOCKED] as? Boolean
        val oldPlacement = prefs.all[WorkspacePreferences.SEARCH_BAR_PLACEMENT] as? String
        val oldDockVisible = prefs.all["dock_visible"] as? Boolean
        val oldHint = prefs.all["gesture_hint_shown"] as? Boolean
        val (fixturePages, pinIds, savedDock) = db.withTransaction {
            val lastRank = pages.getAll().last().rank
            val pageId = pages.insert(WorkspacePageEntity(rank = lastRank + 1))
            val fixturePages = mutableListOf(pageId)
            val savedDock = items.getAll().filter { it.container == Container.DOCK.name && it.folderId == null }
            savedDock.chunked(initial.grid.capacity).forEachIndexed { index, chunk ->
                val stashPage = pages.insert(WorkspacePageEntity(rank = lastRank + index + 2))
                fixturePages += stashPage
                chunk.forEachIndexed { cell, item ->
                    items.updatePlacement(item.id, Container.WORKSPACE.name, cell, stashPage)
                }
            }
            fun pin(container: Container, cell: Int, page: Long?) = WorkspaceItemEntity(
                packageName = app.key.packageName,
                className = app.key.className,
                userSerial = app.key.userSerial,
                shortcutId = app.key.shortcutId,
                container = container.name,
                cellIndex = cell,
                pageId = page,
            )
            val workspacePin = items.insert(pin(Container.WORKSPACE, 0, pageId))
            val dockPins = List(dockCount) { index -> items.insert(pin(Container.DOCK, if (index < initial.dockCapacity) index else DockPages.globalSlot(1, 0, initial.dockCapacity), null)) }
            Triple(fixturePages, listOf(workspacePin) + dockPins, savedDock)
        }
        val pageId = fixturePages.first()
        try {
            WorkspacePreferences(context).apply {
                layoutLocked = false
                searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
            }
            DockPreferences(context).visible = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                controller.selectWorkspacePage(pageId)
                withTimeout(10_000) {
                    controller.state.first { state ->
                        state.activePageId == pageId &&
                            (state.workspaceCells[0] as? CellContent.App)?.app?.key == app.key &&
                            state.dock.pins.map { it.id } == pinIds.drop(1)
                    }
                }
                awaitHome(scenario, "The isolated pins must render") { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    activity.renderedPageId() == pageId &&
                        workspace.width > 0 && workspace.height > 0 &&
                        (workspace.contentAt(0) as? CellContent.App)?.app?.key == app.key &&
                        dock.childCount == minOf(dockCount, dock.capacity) && dock.getChildAt(0).contentDescription == app.accessibilityLabel
                }
                exercise(DragFixture(scenario, app, pageId, pinIds[0], pinIds[1], initial.grid))
            }
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                db.withTransaction {
                    pinIds.forEach { items.deleteById(it) }
                    savedDock.forEach { items.updatePlacement(it.id, it.container, it.cellIndex, it.pageId, it.exactX, it.exactY) }
                    fixturePages.forEach { pages.deleteIfEmpty(it) }
                }
                withTimeout(10_000) {
                    controller.state.first { state -> state.activePageId == initial.activePageId && fixturePages.none { it in state.pageIds } }
                }
            } finally {
                val editor = prefs.edit()
                if (oldLock == null) editor.remove(WorkspacePreferences.LAYOUT_LOCKED)
                else editor.putBoolean(WorkspacePreferences.LAYOUT_LOCKED, oldLock)
                if (oldPlacement == null) editor.remove(WorkspacePreferences.SEARCH_BAR_PLACEMENT)
                else editor.putString(WorkspacePreferences.SEARCH_BAR_PLACEMENT, oldPlacement)
                if (oldDockVisible == null) editor.remove("dock_visible")
                else editor.putBoolean("dock_visible", oldDockVisible)
                if (oldHint == null) editor.remove("gesture_hint_shown")
                else editor.putBoolean("gesture_hint_shown", oldHint)
                check(editor.commit())
            }
        }
    }

    private fun awaitHome(
        scenario: ActivityScenario<HomeActivity>,
        message: String,
        condition: (HomeActivity) -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            var ready = false
            scenario.onActivity { ready = condition(it) }
            if (ready) return
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }

    private fun HomeActivity.renderedPageId(): Long {
        val field = HomeActivity::class.java.getDeclaredField("renderedState").apply { isAccessible = true }
        return (field.get(this) as LauncherUiState).activePageId
    }

    private fun LauncherDragLayer.boundsOf(view: View): Rect =
        Rect(0, 0, view.width, view.height).also { offsetDescendantRectToMyCoords(view, it) }

    private fun WorkspaceView.cellPoint(grid: GridCanvas, cell: Int, nearBottom: Boolean = false): Pair<Int, Int> {
        val density = resources.displayMetrics.density
        val gutter = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) (8 * density).toInt() else 0
        val insetX = (gutter + (workspacePaddingHorizontalDp * density).roundToInt()).coerceAtMost((width - paddingLeft - paddingRight - grid.columns).coerceAtLeast(0) / 2)
        val insetY = (gutter + (workspacePaddingVerticalDp * density).roundToInt()).coerceAtMost((height - paddingTop - paddingBottom - grid.rows).coerceAtLeast(0) / 2)
        val cellWidth = (width - paddingLeft - paddingRight - 2 * insetX) / grid.columns
        val cellHeight = (height - paddingTop - paddingBottom - 2 * insetY) / grid.rows
        val column = grid.columnOf(cell).let {
            if (layoutDirection == View.LAYOUT_DIRECTION_RTL) grid.columns - 1 - it else it
        }
        val x = paddingLeft + insetX + column * cellWidth + cellWidth / 2
        val y = paddingTop + insetY + grid.rowOf(cell) * cellHeight +
            if (nearBottom) cellHeight - 1 else cellHeight / 2
        assertEquals(cell, cellAtLocal(x.toFloat(), y.toFloat()))
        return x to y
    }

    private fun withWorkspace(check: (WorkspaceView, Boolean) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var result: Result<Unit>? = null
        instrumentation.runOnMainSync {
            result = runCatching {
                for (rtl in listOf(true, false)) {
                    val view = WorkspaceView(instrumentation.targetContext).apply {
                        layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                        setPadding(7, 11, 19, 23)
                    }
                    check(view, rtl)
                }
            }
        }
        result!!.getOrThrow()
    }

    private fun layOut(grid: WorkspaceView) {
        val density = grid.resources.displayMetrics.density
        val width = (360 * density).toInt() + 3
        val height = (520 * density).toInt() + 2
        grid.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        grid.layout(0, 0, width, height)
    }

    private fun WorkspaceView.pixels(x: Int, otherX: Int, y: Int): Pair<Int, Int> {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            draw(Canvas(bitmap))
            bitmap.getPixel(x, y) to bitmap.getPixel(otherX, y)
        } finally {
            bitmap.recycle()
        }
    }

    private fun View.pixel(x: Int, y: Int): Int {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            draw(Canvas(bitmap))
            bitmap.getPixel(x, y)
        } finally {
            bitmap.recycle()
        }
    }
}
