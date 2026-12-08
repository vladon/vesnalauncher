package dev.vladon.vesna.launcher.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockIdentity
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.UnresolvedGestureState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderSwipeGestureTest {
    private fun layout(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    private fun send(view: View, action: Int, x: Float, y: Float, start: Long, time: Long) {
        val event = MotionEvent.obtain(start, time, action, x, y, 0)
        try { view.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    @Test
    fun workspaceClaimsConfiguredDirectionsButCancelsStaleOrInterruptedStreams() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val grid = WorkspaceView(InstrumentationRegistry.getInstrumentation().targetContext)
            val density = grid.resources.displayMetrics.density
            val folder = Folder(7, "Tools", 0, swipeToOpen = true,
                swipeUpAction = FolderAction.Global(GestureAction.OPEN_DRAWER),
                swipeDownAction = FolderAction.Global(GestureAction.OPEN_SEARCH))
            val contents = mapOf(0 to CellContent.FolderCell(folder, 2))
            val seen = mutableListOf<Boolean>()
            grid.onFolderSwipe = { _, _, down -> seen.add(down) }
            grid.bind(GridCanvas.DEFAULT, contents)
            layout(grid, (400 * density).toInt(), (900 * density).toInt())
            val tile = requireNotNull(grid.findChildForCell(0))
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            var start = SystemClock.uptimeMillis()
            fun gesture(distance: Float, cancel: Boolean = false) {
                start += 500
                send(grid, MotionEvent.ACTION_DOWN, x, y, start, start)
                send(grid, MotionEvent.ACTION_MOVE, x, y + distance, start, start + 30)
                send(grid, if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP,
                    x, y + distance, start, start + 60)
            }
            gesture(-48 * density)
            gesture(48 * density)
            gesture(-48 * density, cancel = true)
            assertEquals(listOf(false, true), seen)
            assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_open, null))
            assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
            assertEquals(listOf(false, true, false, true), seen)
            start += 500
            send(grid, MotionEvent.ACTION_DOWN, x, y, start, start)
            send(grid, MotionEvent.ACTION_MOVE, x, y - 48 * density, start, start + 30)
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.FolderCell(folder.copy(id = 8), 2)))
            send(grid, MotionEvent.ACTION_UP, x, y - 48 * density, start, start + 60)
            assertEquals(listOf(false, true, false, true), seen)
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.FolderCell(
                folder.copy(swipeToOpen = false, swipeUpAction = FolderAction.None, swipeDownAction = FolderAction.None), 2)))
            layout(grid, (400 * density).toInt(), (900 * density).toInt())
            var folderClicks = 0
            var globalSwipes = 0
            grid.onCellClick = { folderClicks++ }
            grid.onSwipeUp = { globalSwipes++ }
            gesture(-180 * density)
            assertEquals(0, folderClicks)
            assertEquals(1, globalSwipes)
        }
    }

    @Test
    fun dockUsesTheSameVerticalActionsInBothOrientations() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val dock = DockView(InstrumentationRegistry.getInstrumentation().targetContext)
            val density = dock.resources.displayMetrics.density
            dock.capacity = 2
            dock.pageCount = 2
            val folder = Folder(4, "Tools", 0, pageId = null, container = Container.DOCK,
                swipeToOpen = true, swipeDownAction = FolderAction.Global(GestureAction.OPEN_SETTINGS))
            val seen = mutableListOf<Boolean>()
            dock.onFolderSwipe = { _, down -> seen.add(down) }
            for (rail in listOf(false, true)) {
                dock.landscapeRail = rail
                dock.bind(listOf(DockEntry.Folder(folder)), savedSlots = mapOf(0 to DockIdentity.Folder(folder.id)))
                layout(dock, ((if (rail) 160 else 400) * density).toInt(), ((if (rail) 500 else 160) * density).toInt())
                val tile = dock.getChildAt(0)
                val x = (tile.left + tile.right) / 2f - dock.scrollX
                val y = (tile.top + tile.bottom) / 2f - dock.scrollY
                val start = SystemClock.uptimeMillis() + if (rail) 1000 else 0
                send(dock, MotionEvent.ACTION_DOWN, x, y, start, start)
                send(dock, MotionEvent.ACTION_MOVE, x, y - 48 * density, start, start + 30)
                send(dock, MotionEvent.ACTION_UP, x, y - 48 * density, start, start + 60)
                assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
            }
            assertEquals(listOf(false, true, false, true), seen)
        }
    }

    @Test
    fun portraitDockUnconfiguredFolderSwipeDoesNotClickButTapDoes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var clicks = 0
        lateinit var dock: DockView
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                dock = DockView(activity).apply {
                    capacity = 2
                    pageCount = 1
                    landscapeRail = false
                    onFolderClick = { clicks++ }
                    val folder = Folder(4, "Tools", 0, pageId = null, container = Container.DOCK,
                        swipeToOpen = false, swipeUpAction = FolderAction.None, swipeDownAction = FolderAction.None)
                    bind(listOf(DockEntry.Folder(folder)), savedSlots = mapOf(0 to DockIdentity.Folder(folder.id)))
                }
                activity.setContentView(dock)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val tile = dock.getChildAt(0)
                assertTrue(tile.isAttachedToWindow && tile.width > 0 && tile.height > 0)
                val density = dock.resources.displayMetrics.density
                val x = (tile.left + tile.right) / 2f - dock.scrollX
                val y = (tile.top + tile.bottom) / 2f - dock.scrollY
                val start = SystemClock.uptimeMillis()
                send(dock, MotionEvent.ACTION_DOWN, x, y, start, start)
                send(dock, MotionEvent.ACTION_MOVE, x, y - 48 * density, start, start + 30)
                send(dock, MotionEvent.ACTION_UP, x, y - 48 * density, start, start + 60)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals("An unassigned vertical swipe must not click", 0, clicks)
                val tile = dock.getChildAt(0)
                val x = (tile.left + tile.right) / 2f - dock.scrollX
                val y = (tile.top + tile.bottom) / 2f - dock.scrollY
                val start = SystemClock.uptimeMillis()
                send(dock, MotionEvent.ACTION_DOWN, x, y, start, start)
                send(dock, MotionEvent.ACTION_UP, x, y, start, start + 60)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals("The next stationary tap must still click", 1, clicks)
            }
        }
    }

    @Test
    fun landscapeDockWithoutFolderHandlerPagesOnDownwardSwipe() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val dock = DockView(InstrumentationRegistry.getInstrumentation().targetContext)
            val density = dock.resources.displayMetrics.density
            dock.capacity = 2
            dock.pageCount = 2
            dock.landscapeRail = true
            val folder = Folder(4, "Tools", 0, pageId = null, container = Container.DOCK,
                swipeToOpen = true, swipeDownAction = FolderAction.Global(GestureAction.OPEN_SETTINGS))
            dock.bind(listOf(DockEntry.Folder(folder)), savedSlots = mapOf(0 to DockIdentity.Folder(folder.id)))
            layout(dock, (160 * density).toInt(), (500 * density).toInt())
            val tile = dock.getChildAt(0)
            val x = (tile.left + tile.right) / 2f - dock.scrollX
            val y = (tile.top + tile.bottom) / 2f - dock.scrollY
            val start = SystemClock.uptimeMillis()
            send(dock, MotionEvent.ACTION_DOWN, x, y, start, start)
            send(dock, MotionEvent.ACTION_MOVE, x, y + 120 * density, start, start + 30)
            send(dock, MotionEvent.ACTION_UP, x, y + 120 * density, start, start + 60)
            assertEquals(1, dock.currentPage)
        }
    }

    @Test
    fun rtlPortraitDockPagesOnRightwardSwipeWithoutFolderCallback() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val dock = DockView(InstrumentationRegistry.getInstrumentation().targetContext)
            val density = dock.resources.displayMetrics.density
            dock.layoutDirection = View.LAYOUT_DIRECTION_RTL
            dock.capacity = 2
            dock.pageCount = 2
            dock.landscapeRail = false
            val folder = Folder(4, "Tools", 0, pageId = null, container = Container.DOCK,
                swipeToOpen = true, swipeDownAction = FolderAction.Global(GestureAction.OPEN_SETTINGS))
            val seen = mutableListOf<Boolean>()
            dock.onFolderSwipe = { _, down -> seen.add(down) }
            dock.bind(listOf(DockEntry.Folder(folder)), savedSlots = mapOf(0 to DockIdentity.Folder(folder.id)))
            layout(dock, (400 * density).toInt(), (160 * density).toInt())
            val tile = dock.getChildAt(0)
            val x = (tile.left + tile.right) / 2f - dock.scrollX
            val y = (tile.top + tile.bottom) / 2f - dock.scrollY
            val start = SystemClock.uptimeMillis()
            send(dock, MotionEvent.ACTION_DOWN, x, y, start, start)
            send(dock, MotionEvent.ACTION_MOVE, x + 120 * density, y, start, start + 30)
            send(dock, MotionEvent.ACTION_UP, x + 120 * density, y, start, start + 60)
            assertEquals(1, dock.currentPage)
            assertTrue(seen.isEmpty())
        }
    }

    @Test
    fun unavailableFolderGesturesRequireExplicitDirectionChanges() {
        val folder = Folder(1, "Tools", 2, 1)
        val draft = FolderEditState(folder, false, 0)
        draft.captureGestures(UnresolvedGestureState(true, true, true, "opaque"))

        draft.selectGesture(2, FolderAction.None)
        assertTrue(draft.clearUnresolvedTap)
        assertFalse(draft.tapUnavailable)
        assertTrue(draft.upUnavailable)
        assertTrue(draft.downUnavailable)

        draft.selectGesture(2, FolderAction.Global(GestureAction.OPEN_DRAWER))
        assertFalse(draft.clearUnresolvedTap)
        assertTrue(draft.upUnavailable)
        assertTrue(draft.downUnavailable)
    }

    @Test
    fun recreatedDraftRetainsHiddenUpBindingAndIndependentTapAndDown() {
        val original = Folder(9, "Original", 3,
            swipeUpAction = FolderAction.Global(GestureAction.OPEN_DRAWER),
            swipeDownAction = FolderAction.App(AppKey("work.app", "work.app.Main", 10)))
        val draft = FolderEditState(original, restoreFocus = true, generation = 3)
        draft.title = "Draft"
        draft.swipeToOpen = true
        draft.tap = FolderAction.Global(GestureAction.OPEN_SEARCH)
        draft.picker = 2
        draft.pickerShowApps = false
        draft.query = "clock"
        draft.gestureFingerprint = "fingerprint"
        draft.upUnavailable = true
        draft.clearUnresolvedDown = true
        draft.showTitleError = true
        val restored = requireNotNull(FolderEditState.fromBundle(draft.toBundle(), 4))
        assertEquals("Original", restored.expected.title)
        assertEquals("fingerprint", restored.gestureFingerprint)
        assertTrue(restored.upUnavailable)
        assertTrue(restored.clearUnresolvedDown)
        assertTrue(restored.showTitleError)
        assertEquals(null, restored.expectedGestures)
        assertEquals("Draft", restored.title)
        assertTrue(restored.swipeToOpen)
        assertEquals(original.swipeUpAction, restored.up)
        assertEquals(original.swipeDownAction, restored.down)
        assertEquals(FolderAction.Global(GestureAction.OPEN_SEARCH), restored.tap)
        assertEquals(2, restored.picker)
        assertEquals("clock", restored.query)
        assertFalse(restored.pickerShowApps)
        assertFalse(restored.keyboardRequested)
        draft.pickerShowApps = true
        draft.query = ""
        val restoredApps = requireNotNull(FolderEditState.fromBundle(draft.toBundle(), 4))
        assertEquals(2, restoredApps.picker)
        assertEquals("", restoredApps.query)
        assertTrue(restoredApps.pickerShowApps)
        draft.picker = null
        draft.keyboardRequested = true
        val restoredWithKeyboard = requireNotNull(FolderEditState.fromBundle(draft.toBundle(), 4))
        assertTrue(restoredWithKeyboard.keyboardRequested)
        restored.swipeToOpen = false
        assertEquals(FolderAction.Global(GestureAction.OPEN_DRAWER), restored.up)
        assertEquals(FolderAction.Global(GestureAction.OPEN_SEARCH), restored.tap)
        assertTrue(restored.restoreFocus)
    }

    @Test
    fun swipeToOpenNeverRendersAVisibleProxyForAnUnavailableFirstMember() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val grid = WorkspaceView(InstrumentationRegistry.getInstrumentation().targetContext)
            val second = FolderPin(2, LauncherApp(AppKey("example", "example.Main"), "Example", ColorDrawable(Color.RED)))
            val folder = Folder(7, "Tools", 0, swipeToOpen = true, firstMemberId = 1)
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.FolderCell(folder, 2)), folderContents = mapOf(7L to listOf(second)))
            val tile = requireNotNull(grid.findChildForCell(0))
            val image = tile.findViewById<ImageView>(R.id.app_icon)
            assertTrue(image.drawable is FolderPreviewDrawable)
            assertTrue(tile.contentDescription.toString().contains(grid.context.getString(R.string.folder_action_unavailable)))
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.FolderCell(folder.copy(firstMemberId = 2), 2)), folderContents = mapOf(7L to listOf(second)))
            val reboundTile = requireNotNull(grid.findChildForCell(0))
            assertTrue(reboundTile.findViewById<ImageView>(R.id.app_icon).drawable is ColorDrawable)
            assertTrue(reboundTile.contentDescription.toString().contains("Example"))
            assertTrue(reboundTile.contentDescription.toString().contains(grid.context.getString(R.string.folder_open_action)))
            assertFalse(folderHasSwipe(folder.copy(swipeToOpen = false), down = false))
        }
    }
}
