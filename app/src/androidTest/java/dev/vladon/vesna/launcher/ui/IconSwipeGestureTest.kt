package dev.vladon.vesna.launcher.ui

import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockIdentity
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconSwipeGestureTest {
    @Test
    fun dockGesturesArbitrateWithPagingFoldersDragsAndRebinding() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val serial = requireNotNull(context.getSystemService(UserManager::class.java))
            .getSerialNumberForUser(Process.myUserHandle())
        assumeTrue("A real current-profile launcher target is required", serial >= 0)
        val component = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)?.component)
        val key = AppKey(component.packageName, component.className, serial)
        val app = LauncherApp(key, context.getString(R.string.app_name))
        instrumentation.runOnMainSync {
            val dock = DockView(context)
            val density = context.resources.displayMetrics.density
            val pin = DockPin(11, app, key, key)
            val folder = Folder(22, "Folder", 1, pageId = null, container = Container.DOCK,
                swipeDownAction = FolderAction.App(key))
            val slots = mapOf(0 to DockIdentity.App(pin.id), 1 to DockIdentity.Folder(folder.id))
            val appEvents = mutableListOf<Pair<Int, Boolean>>()
            val folderEvents = mutableListOf<Boolean>()
            var drags = 0
            dock.capacity = 2
            dock.pageCount = 2
            dock.onAppSwipe = { slot, captured, down ->
                assertEquals(pin.id, captured.id)
                assertEquals(key, if (down) captured.swipeDownTarget else captured.swipeTarget)
                appEvents.add(slot to down)
            }
            dock.onFolderSwipe = { _, down -> folderEvents.add(down) }
            dock.onDragStarted = { _, _ -> drags++ }
            var start = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float, y: Float, time: Long) {
                val event = MotionEvent.obtain(start, time, action, x, y, 0)
                try { dock.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            fun gesture(child: View, dx: Float, dy: Float) {
                start += 500
                val x = child.left + child.width / 2f - dock.scrollX
                val y = child.top + child.height / 2f - dock.scrollY
                send(MotionEvent.ACTION_DOWN, x, y, start)
                send(MotionEvent.ACTION_MOVE, x + dx, y + dy, start + 30)
                send(MotionEvent.ACTION_UP, x + dx, y + dy, start + 60)
            }
            fun layout(rail: Boolean) {
                val width = ((if (rail) 160 else 400) * density).toInt()
                val height = ((if (rail) 500 else 200) * density).toInt()
                dock.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                dock.layout(0, 0, width, height)
            }
            for (rail in listOf(false, true)) for (rtl in listOf(false, true)) {
                dock.landscapeRail = rail
                dock.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                dock.showPage(0)
                dock.bind(listOf(DockEntry.App(pin), DockEntry.Folder(folder)), savedSlots = slots)
                layout(rail)
                val first = dock.getChildAt(0)
                val second = dock.getChildAt(1)
                val before = appEvents.size
                gesture(first, 0f, -48 * density)
                gesture(first, 0f, 48 * density)
                assertEquals(listOf(0 to false, 0 to true), appEvents.drop(before))
                assertTrue(first.performAccessibilityAction(R.id.folder_accessibility_swipe_up, null))
                assertTrue(first.performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
                assertEquals(listOf(0 to false, 0 to true), appEvents.drop(before + 2))
                val foldersBefore = folderEvents.size
                gesture(second, 0f, 48 * density)
                assertEquals(listOf(true), folderEvents.drop(foldersBefore))

                start += 500
                val x = first.left + first.width / 2f - dock.scrollX
                val y = first.top + first.height / 2f - dock.scrollY
                send(MotionEvent.ACTION_DOWN, x, y, start)
                send(MotionEvent.ACTION_MOVE, x, y - 48 * density, start + 30)
                dock.bind(listOf(DockEntry.App(pin.copy(id = 12)), DockEntry.Folder(folder)),
                    savedSlots = mapOf(0 to DockIdentity.App(12), 1 to DockIdentity.Folder(folder.id)))
                dock.bind(listOf(DockEntry.App(pin), DockEntry.Folder(folder)), savedSlots = slots)
                send(MotionEvent.ACTION_UP, x, y - 48 * density, start + 60)
                assertEquals(before + 4, appEvents.size)
                layout(rail)

                start += 500
                val swipeChild = dock.getChildAt(0)
                val swipeX = swipeChild.left + swipeChild.width / 2f - dock.scrollX
                val swipeY = swipeChild.top + swipeChild.height / 2f - dock.scrollY
                send(MotionEvent.ACTION_DOWN, swipeX, swipeY, start)
                send(MotionEvent.ACTION_MOVE, swipeX, swipeY - 48 * density, start + 30)
                val properties = Array(2) { index -> MotionEvent.PointerProperties().apply {
                    id = index
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                } }
                val coordinates = Array(2) { index -> MotionEvent.PointerCoords().apply {
                    this.x = swipeX + index * 20 * density
                    this.y = swipeY - 48 * density
                    pressure = 1f
                    size = 1f
                } }
                val pointerDown = MotionEvent.obtain(start, start + 40,
                    MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2,
                    properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
                try { dock.dispatchTouchEvent(pointerDown) } finally { pointerDown.recycle() }
                send(MotionEvent.ACTION_UP, swipeX, swipeY - 48 * density, start + 60)
                assertEquals(before + 4, appEvents.size)

                start += 500
                val current = dock.getChildAt(0)
                val dragX = current.left + current.width / 2f - dock.scrollX
                val dragY = current.top + current.height / 2f - dock.scrollY
                send(MotionEvent.ACTION_DOWN, dragX, dragY, start)
                assertTrue(current.performLongClick())
                send(MotionEvent.ACTION_MOVE, dragX, dragY - 48 * density, start + 30)
                send(MotionEvent.ACTION_CANCEL, dragX, dragY - 48 * density, start + 60)
                assertEquals(before + 4, appEvents.size)

                dock.bind(listOf(DockEntry.App(pin.copy(swipeDownTarget = null)), DockEntry.Folder(folder)), savedSlots = slots)
                layout(rail)
                if (rail) gesture(dock.getChildAt(0), 0f, 120 * density)
                else gesture(dock.getChildAt(0), (if (rtl) 120 else -120) * density, 0f)
                assertEquals("Unbound rail sweeps and horizontal portrait sweeps page the dock", 1, dock.currentPage)
            }
            assertEquals(4, drags)
        }
    }

    @Test
    fun sameAppPinsDispatchTheirOwnSwipeWhileTapBlankAndPageKeepTheirActions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = LauncherApp(AppKey("mail", "mail.Main"), "Mail")
        val clock = AppKey("clock", "clock.Main")
        val notes = AppKey("notes", "notes.Main", 10)
        val first = CellContent.App(app, pinId = 11, swipeTarget = clock)
        val second = CellContent.App(app, pinId = 12, swipeTarget = notes)
        val third = CellContent.App(app, pinId = 13)
        val launches = mutableListOf<AppKey>()
        val swipes = mutableListOf<AppKey?>()
        var drawer = 0
        var pages = 0
        lateinit var grid: WorkspaceView
        var nextGestureTime = SystemClock.uptimeMillis()
        fun gesture(x: Float, y: Float, dx: Float, dy: Float, durationMs: Long = 60) {
            val start = maxOf(SystemClock.uptimeMillis(), nextGestureTime)
            fun send(action: Int, px: Float, py: Float, eventTime: Long) {
                val event = MotionEvent.obtain(start, eventTime, action, px, py, 0)
                try { grid.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, x, y, start)
            if (dx != 0f || dy != 0f) send(MotionEvent.ACTION_MOVE, x + dx, y + dy, start + durationMs / 2)
            send(MotionEvent.ACTION_UP, x + dx, y + dy, start + durationMs)
            nextGestureTime = start + durationMs + 500
        }
        fun center(cell: Int): Pair<Float, Float> {
            val tile = grid.findChildForCell(cell)
            assertNotNull(tile)
            return (tile!!.left + tile.right) / 2f to (tile.top + tile.bottom) / 2f
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                grid = WorkspaceView(activity)
                grid.bind(GridCanvas.DEFAULT, mapOf(0 to first, 1 to second, 2 to third))
                grid.onAppClick = { launches.add(it.key) }
                grid.onAppSwipeUp = { _, content -> swipes.add(content.swipeTarget) }
                grid.onSwipeUp = { drawer++ }
                grid.onSwipePage = { pages++ }
                activity.setContentView(grid)
            }
            var ready = false
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (!ready && SystemClock.uptimeMillis() < deadline) {
                scenario.onActivity {
                    val firstTile = grid.findChildForCell(0)
                    val secondTile = grid.findChildForCell(1)
                    val thirdTile = grid.findChildForCell(2)
                    ready = grid.isAttachedToWindow && grid.width > 0 && grid.height > 0 &&
                        firstTile != null && firstTile.isAttachedToWindow && firstTile.width > 0 && firstTile.height > 0 &&
                        secondTile != null && secondTile.isAttachedToWindow && secondTile.width > 0 && secondTile.height > 0 &&
                        thirdTile != null && thirdTile.isAttachedToWindow && thirdTile.width > 0 && thirdTile.height > 0
                }
                if (!ready) SystemClock.sleep(20)
            }
            assertTrue("Workspace tiles did not attach and lay out in time", ready)
            scenario.onActivity {
                val density = grid.resources.displayMetrics.density
                val (x1, y1) = center(0)
                val (x2, y2) = center(1)
                gesture(x1, y1, 0f, -48 * density)
                gesture(x2, y2, 0f, -48 * density)
                assertEquals(listOf(clock, notes), swipes)
                assertEquals(emptyList<AppKey>(), launches)
                assertEquals(0, drawer)
                val (x3, y3) = center(2)
                gesture(x3, y3, 0f, -48 * density, durationMs = 1500)
                assertEquals(emptyList<AppKey>(), launches)
                assertEquals(0, drawer)
                assertEquals(listOf(clock, notes), swipes)
                gesture(x3, y3, 0f, -48 * density, durationMs = 20)
                assertEquals(emptyList<AppKey>(), launches)
                assertEquals(1, drawer)
                assertEquals(listOf(clock, notes), swipes)
                gesture(x3, y3, 30 * density, -48 * density, durationMs = 20)
                assertEquals(emptyList<AppKey>(), launches)
                assertEquals(2, drawer)
                assertEquals(listOf(clock, notes), swipes)
                gesture(x1, y1, 0f, 0f)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals(listOf(app.key), launches)
                val density = grid.resources.displayMetrics.density
                val width = grid.width
                val height = grid.height
                gesture(width / 2f, height - 30 * density, 0f, -500 * density)
                assertEquals(3, drawer)
                assertEquals(listOf(clock, notes), swipes)
                val (x1, y1) = center(0)
                gesture(x1, y1, 160 * density, 0f)
                assertEquals(1, pages)
                assertEquals(listOf(clock, notes), swipes)
                assertEquals(listOf(app.key), launches)
            }
        }
    }

    @Test
    fun downwardPinGestureWinsOverGlobalButUnboundPinsKeepGlobalAndInterruptionsCancel() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val grid = WorkspaceView(instrumentation.targetContext)
            val density = grid.resources.displayMetrics.density
            val app = LauncherApp(AppKey("mail", "mail.Main"), "Mail")
            val up = AppKey("clock", "clock.Main")
            val down = AppKey("notes", "notes.Main", 10)
            val configured = CellContent.App(app, pinId = 1, swipeTarget = up, swipeDownTarget = down)
            val unbound = CellContent.App(app, pinId = 2, swipeTarget = up)
            val replacement = CellContent.App(app, pinId = 3, swipeDownTarget = down)
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to configured, 1 to unbound))
            fun layoutGrid() {
                grid.measure(View.MeasureSpec.makeMeasureSpec((400 * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((900 * density).toInt(), View.MeasureSpec.EXACTLY))
                grid.layout(0, 0, (400 * density).toInt(), (900 * density).toInt())
            }
            layoutGrid()
            val first = requireNotNull(grid.findChildForCell(0))
            val second = requireNotNull(grid.findChildForCell(1))
            val x = (first.left + first.right) / 2f
            val y = (first.top + first.bottom) / 2f
            val x2 = (second.left + second.right) / 2f
            var taps = 0
            var upSwipes = 0
            var downSwipes = 0
            var globalDown = 0
            var pages = 0
            var dragMoves = 0
            grid.onAppClick = { taps++ }
            grid.onAppSwipeUp = { _, content -> assertEquals(up, content.swipeTarget); upSwipes++ }
            grid.onAppSwipeDown = { _, content -> assertEquals(down, content.swipeDownTarget); downSwipes++ }
            grid.onGesture = { if (it == dev.vladon.vesna.launcher.settings.GestureId.SWIPE_DOWN) globalDown++ }
            grid.onSwipePage = { pages++ }
            grid.onDragProgress = { _, _ -> dragMoves++ }
            fun send(downTime: Long, time: Long, action: Int, px: Float, py: Float) {
                val event = MotionEvent.obtain(downTime, time, action, px, py, 0)
                try { grid.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            fun swipe(start: Long, sx: Float, dx: Float, dy: Float, sy: Float = y) {
                send(start, start, MotionEvent.ACTION_DOWN, sx, sy)
                send(start, start + 30, MotionEvent.ACTION_MOVE, sx + dx, sy + dy)
                send(start, start + 60, MotionEvent.ACTION_UP, sx + dx, sy + dy)
            }
            swipe(1000, x, 0f, 48 * density)
            swipe(2000, x, 0f, -48 * density)
            swipe(3000, x2, 0f, 420 * density)
            swipe(3500, 200 * density, 0f, 420 * density, sy = 400 * density)
            swipe(4000, x, 0f, 420 * density)
            assertEquals(2, downSwipes)
            assertEquals(1, upSwipes)
            assertEquals(2, globalDown)
            assertEquals(0, taps)

            send(5000, 5000, MotionEvent.ACTION_DOWN, x, y)
            send(5000, 5030, MotionEvent.ACTION_MOVE, x, y + 48 * density)
            send(5000, 5060, MotionEvent.ACTION_CANCEL, x, y + 48 * density)
            send(6000, 6000, MotionEvent.ACTION_DOWN, x, y)
            send(6000, 6030, MotionEvent.ACTION_MOVE, x, y + 48 * density)
            send(6000, 6040, MotionEvent.ACTION_MOVE, x, y + 10 * density)
            send(6000, 6060, MotionEvent.ACTION_UP, x, y + 48 * density)
            send(7000, 7000, MotionEvent.ACTION_DOWN, x, y)
            send(7000, 7030, MotionEvent.ACTION_MOVE, x, y + 48 * density)
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to replacement, 1 to unbound))
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to configured, 1 to unbound))
            send(7000, 7060, MotionEvent.ACTION_UP, x, y + 420 * density)
            layoutGrid()

            send(8000, 8000, MotionEvent.ACTION_DOWN, x, y)
            send(8000, 8030, MotionEvent.ACTION_MOVE, x, y + 48 * density)
            val properties = Array(2) { index -> MotionEvent.PointerProperties().apply { id = index; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coordinates = Array(2) { index -> MotionEvent.PointerCoords().apply { this.x = x + index * 20 * density; this.y = y + 48 * density; pressure = 1f; size = 1f } }
            for (action in listOf(MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP)) {
                val event = MotionEvent.obtain(8000, 8040, action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2,
                    properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
                try { grid.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(8000, 8060, MotionEvent.ACTION_UP, x, y + 48 * density)
            send(8500, 8500, MotionEvent.ACTION_DOWN, x, y)
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to replacement, 1 to unbound))
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to configured, 1 to unbound))
            send(8500, 8560, MotionEvent.ACTION_UP, x, y)
            layoutGrid()
            send(8600, 8600, MotionEvent.ACTION_DOWN, x, y)
            coordinates.forEach { it.y = y }
            for (action in listOf(MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP)) {
                val event = MotionEvent.obtain(8600, 8610, action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2,
                    properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
                try { grid.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(8600, 8630, MotionEvent.ACTION_MOVE, x, y + 420 * density)
            send(8600, 8660, MotionEvent.ACTION_UP, x, y + 420 * density)
            assertEquals(2, downSwipes)
            assertEquals(1, upSwipes)
            assertEquals(2, globalDown)
            assertEquals(0, taps)
            swipe(9000, x, 160 * density, 0f)
            assertEquals(2, downSwipes)
            assertEquals(1, upSwipes)
            assertEquals(2, globalDown)
            assertEquals(0, taps)
            assertEquals(1, pages)
            send(10000, 10000, MotionEvent.ACTION_DOWN, x, y)
            assertTrue(requireNotNull(grid.findChildForCell(0)).performLongClick())
            send(10000, 10030, MotionEvent.ACTION_MOVE, x, y + 48 * density)
            assertTrue(grid.isDragging)
            assertTrue(dragMoves > 0)
            send(10000, 10060, MotionEvent.ACTION_CANCEL, x, y + 48 * density)
            assertEquals(2, downSwipes)
            assertEquals(2, globalDown)
            assertEquals(0, taps)
        }
    }

    @Test
    fun folderMemberSwipesCompeteWithTapsHoldsCancellationAndRebinding() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var grid: FolderGridView
            lateinit var adapter: FolderContentsAdapter
            lateinit var tile: View
            lateinit var pin: FolderPin
            var density = 1f
            var x = 0f
            var y = 0f
            var taps = 0
            var holds = 0
            val actions = mutableListOf<Pair<Long, Boolean>>()
            scenario.onActivity { activity ->
                grid = android.view.LayoutInflater.from(activity).inflate(R.layout.dialog_folder, null) as FolderGridView
                density = activity.resources.displayMetrics.density
                val app = LauncherApp(AppKey("mail", "mail.Main"), "Mail")
                pin = FolderPin(1, app, AppKey("clock", "clock.Main"), AppKey("notes", "notes.Main"))
                adapter = FolderContentsAdapter({ taps++ }, { _, _ -> holds++ }, { member, view -> grid.onMemberHold(member, view) }, { member, down -> actions += member.id to down })
                grid.adapter = adapter
                grid.onMemberSwipe = { member, down -> actions += member.id to down }
                grid.setViewport(2, (80 * density).toInt())
                adapter.submitList(listOf(pin, FolderPin(2, app)))
                val root = android.widget.FrameLayout(activity)
                root.addView(grid, android.widget.FrameLayout.LayoutParams((360 * density).toInt(), (180 * density).toInt()))
                activity.setContentView(root)
            }
            instrumentation.waitForIdleSync()
            fun send(action: Int, time: Long, xx: Float, yy: Float, start: Long) {
                val event = MotionEvent.obtain(start, time, action, xx, yy, 0)
                try { grid.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            scenario.onActivity {
                tile = requireNotNull(grid.findViewHolderForItemId(1)).itemView
                assertTrue(tile.isAttachedToWindow && tile.isShown)
                x = (tile.left + tile.right) / 2f
                y = (tile.top + tile.bottom) / 2f
                val start = SystemClock.uptimeMillis()
                send(MotionEvent.ACTION_DOWN, start, x, y, start)
                send(MotionEvent.ACTION_UP, start + 10, x, y, start)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals(1, taps)
                assertTrue(tile.performLongClick())
                assertEquals(1, holds)
                val start = SystemClock.uptimeMillis()
                send(MotionEvent.ACTION_DOWN, start, x, y, start); send(MotionEvent.ACTION_MOVE, start + 30, x, y - 48 * density, start); send(MotionEvent.ACTION_UP, start + 60, x, y - 48 * density, start)
                assertEquals(listOf(1L to false), actions)
                assertEquals(1, taps)
                assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
                assertEquals(listOf(1L to false, 1L to true), actions)
                val horizontal = start + 500
                send(MotionEvent.ACTION_DOWN, horizontal, x, y, horizontal); send(MotionEvent.ACTION_MOVE, horizontal + 30, x + 60 * density, y + 4 * density, horizontal); send(MotionEvent.ACTION_UP, horizontal + 60, x + 60 * density, y + 4 * density, horizontal)
                assertEquals(2, actions.size)
                val cancelled = start + 1000
                send(MotionEvent.ACTION_DOWN, cancelled, x, y, cancelled); send(MotionEvent.ACTION_MOVE, cancelled + 30, x, y - 48 * density, cancelled); send(MotionEvent.ACTION_CANCEL, cancelled + 60, x, y - 48 * density, cancelled)
                assertEquals(2, actions.size)
                val rebound = start + 1500
                send(MotionEvent.ACTION_DOWN, rebound, x, y, rebound); send(MotionEvent.ACTION_MOVE, rebound + 30, x, y - 48 * density, rebound)
                adapter.submitList(null); adapter.submitList(listOf(pin.copy(id = 3), FolderPin(2, pin.app)))
                send(MotionEvent.ACTION_UP, rebound + 60, x, y - 48 * density, rebound)
                assertEquals(2, actions.size)
            }
        }
    }

    @Test
    fun rebindingOrCancellingAnInProgressSwipeNeverLaunchesAnotherPin() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val grid = WorkspaceView(instrumentation.targetContext)
            val density = grid.resources.displayMetrics.density
            val app = LauncherApp(AppKey("mail", "mail.Main"), "Mail")
            val first = CellContent.App(app, pinId = 1, swipeTarget = AppKey("clock", "clock.Main"))
            val replacement = CellContent.App(app, pinId = 2, swipeTarget = AppKey("notes", "notes.Main"))
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to first))
            val width = (400 * density).toInt()
            val height = (900 * density).toInt()
            grid.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            grid.layout(0, 0, width, height)
            val tile = requireNotNull(grid.findChildForCell(0))
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            var swipes = 0
            var drawer = 0
            grid.onAppSwipeUp = { _, _ -> swipes++ }
            grid.onSwipeUp = { drawer++ }
            fun send(action: Int, eventTime: Long, yy: Float, downTime: Long = 1000L) {
                val event = MotionEvent.obtain(downTime, eventTime, action, x, yy, 0)
                try { grid.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, 1000, y)
            send(MotionEvent.ACTION_MOVE, 1030, y - 48 * density)
            send(MotionEvent.ACTION_CANCEL, 1060, y - 48 * density)
            assertEquals(0, swipes)
            send(MotionEvent.ACTION_DOWN, 2000, y, downTime = 2000L)
            send(MotionEvent.ACTION_MOVE, 2030, y - 48 * density, downTime = 2000L)
            send(MotionEvent.ACTION_UP, 2060, y, downTime = 2000L)
            assertEquals(0, swipes)
            send(MotionEvent.ACTION_DOWN, 3000, y, downTime = 3000L)
            send(MotionEvent.ACTION_MOVE, 3030, y - 48 * density, downTime = 3000L)
            grid.bind(GridCanvas.DEFAULT, mapOf(0 to replacement))
            send(MotionEvent.ACTION_UP, 3060, y - 48 * density, downTime = 3000L)
            assertEquals(0, swipes)
            assertEquals(0, drawer)
        }
    }
}
