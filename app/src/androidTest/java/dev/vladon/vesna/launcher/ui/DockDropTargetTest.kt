package dev.vladon.vesna.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.DockPadding
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.WorkspacePadding
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockLayout
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DockDropTargetTest {
    @Test
    fun folderTileOpensAndLockedHoldShowsOptions() = withDock { dock, pins ->
        val folder = Folder(id = 20L, title = "Favorites", cellIndex = 0, pageId = null, container = Container.DOCK)
        dock.bind(listOf(DockEntry.Folder(folder), DockEntry.App(pins[0])), mapOf(folder.id to listOf(FolderPin(30L, pins[0].app))))
        layOut(dock)
        var opened: Folder? = null
        var options: Folder? = null
        var dragged = false
        dock.onFolderClick = { opened = it }
        dock.onFolderOptions = { item, _ -> options = item }
        dock.onDragStarted = { _, _ -> dragged = true }
        val tile = dock.getChildAt(0)
        assertEquals("Favorites", tile.contentDescription.toString())
        tile.performClick()
        assertEquals(folder, opened)
        dock.isLayoutLocked = { true }
        tile.performLongClick(tile.width / 2f, tile.height / 2f)
        assertEquals(folder, options)
        assertEquals(false, dragged)
    }

    @Test
    fun bothEdgesOfEachDrawnTileResolveToItsSavedSlot() = withDock { dock, _ ->
        for (slot in 0 until dock.childCount) {
            val tile = dock.getChildAt(slot)
            assertEquals("Left edge of $slot in direction ${dock.layoutDirection}", slot, dock.slotAtLocalX(tile.left + 0.25f))
            assertEquals("Right edge of $slot in direction ${dock.layoutDirection}", slot, dock.slotAtLocalX(tile.right - 0.25f))
        }
    }

    @Test
    fun highlightedEmptyDropSlotMatchesItsPositionInTheFullDock() = withDock { dock, pins ->
        val target = dock.getChildAt(pins.lastIndex)
        val targetX = target.left + target.width / 6
        val occupied = dock.getChildAt(0)
        val occupiedX = occupied.left + occupied.width / 6
        val y = dock.height / 2
        dock.bind(pins.take(2).map { DockEntry.App(it) })
        layOut(dock)
        val before = dock.pixels(targetX, occupiedX, y)

        assertEquals(pins.lastIndex, dock.slotAtLocalX(targetX.toFloat()))
        dock.showSlotHighlight(pins.lastIndex)
        val after = dock.pixels(targetX, occupiedX, y)
        assertNotEquals("The empty target should be highlighted", before.first, after.first)
        assertEquals("The occupied slot is not the drop target", before.second, after.second)
    }

    @Test
    fun heldDockPinSurvivesEquivalentRebindBeforeAndDuringRealDrag() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val pin = DockPin(101L, LauncherApp(AppKey("qa.held", "Main"), "Held"))
        val other = DockPin(102L, LauncherApp(AppKey("qa.other", "Main"), "Other"))
        val refreshed = pin.copy(app = pin.app.copy(label = "Refreshed"))
        val changedOther = other.copy(app = other.app.copy(key = AppKey("qa.replacement", "Main")))
        val updated = listOf(DockEntry.App(refreshed), DockEntry.App(changedOther))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var dock: DockView
            var source: View? = null
            var dragged: DockEntry? = null
            var draggedAnchor: View? = null
            var released: DockEntry? = null
            var releaseMoved = false
            var releaseCancelled = true
            var clicks = 0
            var held = false
            var down = 0L
            var x = 0f
            var y = 0f
            fun send(action: Int, eventX: Float, eventY: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, eventX, eventY, 0)
                try { assertTrue(dock.dispatchTouchEvent(event)) } finally { event.recycle() }
            }
            scenario.onActivity { activity ->
                dock = DockView(activity).apply {
                    capacity = 2
                    bind(listOf(DockEntry.App(pin), DockEntry.App(other)))
                    onAppClick = { clicks++ }
                    onDragStarted = { entry, anchor -> dragged = entry; draggedAnchor = anchor }
                    onDragReleased = { _, _, moved, cancelled, entry, _ ->
                        released = entry
                        releaseMoved = moved
                        releaseCancelled = cancelled
                    }
                }
                val height = (96 * activity.resources.displayMetrics.density).toInt()
                activity.setContentView(FrameLayout(activity).apply {
                    addView(dock, FrameLayout.LayoutParams(-1, height))
                })
            }
            instrumentation.waitForIdleSync()
            try {
                scenario.onActivity {
                    assertTrue(dock.isAttachedToWindow && dock.hasWindowFocus())
                    source = dock.getChildAt(0)
                    val tile = requireNotNull(source)
                    assertTrue(tile.width > 0 && tile.height > 0)
                    x = (tile.left + tile.right) / 2f
                    y = (tile.top + tile.bottom) / 2f
                    down = SystemClock.uptimeMillis()
                    send(MotionEvent.ACTION_DOWN, x, y)
                    held = true
                    dock.refreshNotificationDots()
                    dock.bind(updated)
                    assertTrue("Equivalent rebinding must keep the held touch target", dock.getChildAt(0) === tile)
                }
                val deadline = SystemClock.uptimeMillis() + ViewConfiguration.getLongPressTimeout() + 5_000L
                var started = false
                while (!started && SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity { started = dragged != null }
                    if (!started) SystemClock.sleep(20)
                }
                assertTrue("A real held pointer must start the dock drag", started)
                scenario.onActivity {
                    assertEquals(pin.id, (requireNotNull(dragged) as DockEntry.App).pin.id)
                    assertTrue("The original touch target must own the drag", draggedAnchor === source)
                    dock.bind(updated)
                    dock.refreshNotificationDots()
                    assertTrue("A live drag must retain its original anchor", dock.getChildAt(0) === source)
                    val target = dock.getChildAt(1)
                    val targetX = (target.left + target.right) / 2f
                    val targetY = (target.top + target.bottom) / 2f
                    assertTrue(kotlin.math.abs(targetX - x) > ViewConfiguration.get(dock.context).scaledTouchSlop)
                    send(MotionEvent.ACTION_MOVE, targetX, targetY)
                    send(MotionEvent.ACTION_UP, targetX, targetY)
                    held = false
                    assertEquals(pin.id, (requireNotNull(released) as DockEntry.App).pin.id)
                    assertTrue("The drag must reach its destination", releaseMoved)
                    assertTrue("An equivalent rebind must not cancel the drag", !releaseCancelled)
                    assertEquals(0, clicks)
                }
            } finally {
                if (held) scenario.onActivity { send(MotionEvent.ACTION_CANCEL, x, y) }
            }
        }
    }

    @Test
    fun mutatedDockSourceOrProfileCancelsTheHeldGesture() = withDock { dock, pins ->
        val pin = pins.first()
        val serial = pin.app.key.userSerial
        val entries = pins.map { DockEntry.App(it) }
        val releases = mutableListOf<Pair<Boolean, Boolean>>()
        val clicks = mutableListOf<AppKey>()
        var starts = 0
        dock.onAppClick = { clicks.add(it.key) }
        dock.onDragStarted = { _, _ -> starts++ }
        dock.onDragReleased = { _, _, moved, cancelled, _, _ -> releases.add(moved to cancelled) }
        dock.setVisibleProfiles(setOf(serial))
        layOut(dock)

        fun send(action: Int, x: Float, y: Float, down: Long) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            try { assertTrue(dock.dispatchTouchEvent(event)) } finally { event.recycle() }
        }
        fun downOnFirst(): Triple<View, Pair<Float, Float>, Long> {
            val tile = dock.getChildAt(0)
            val point = (tile.left + tile.right) / 2f to (tile.top + tile.bottom) / 2f
            val down = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN, point.first, point.second, down)
            return Triple(tile, point, down)
        }

        val (heldTile, heldPoint, heldDown) = downOnFirst()
        val replacedPin = pin.copy(app = pin.app.copy(key = AppKey("qa.changed", "Main", serial)))
        dock.bind(listOf(DockEntry.App(replacedPin)) + entries.drop(1))
        assertTrue("A different app key must replace the held tile", dock.getChildAt(0) !== heldTile)
        send(MotionEvent.ACTION_UP, heldPoint.first, heldPoint.second, heldDown)
        assertEquals(0, starts)
        assertTrue("A changed pin must not launch either app", clicks.isEmpty())

        dock.bind(entries)
        layOut(dock)
        val (roleTile, rolePoint, roleDown) = downOnFirst()
        assertTrue(roleTile.performLongClick(roleTile.width / 2f, roleTile.height / 2f))
        assertEquals(1, starts)
        val roleChanged = pin.copy(app = pin.app.copy(isSavedActivity = !pin.app.isSavedActivity))
        dock.bind(listOf(DockEntry.App(roleChanged)) + entries.drop(1))
        assertEquals(listOf(false to true), releases)
        send(MotionEvent.ACTION_UP, rolePoint.first, rolePoint.second, roleDown)
        assertTrue(clicks.isEmpty())

        dock.bind(entries)
        layOut(dock)
        val (profileTile, profilePoint, profileDown) = downOnFirst()
        assertTrue(profileTile.performLongClick(profileTile.width / 2f, profileTile.height / 2f))
        dock.setVisibleProfiles(emptySet())
        assertEquals(listOf(false to true, false to true), releases)
        assertTrue("A revoked profile must not leave its icon visible", dock.getChildAt(0) !is AppIconView)
        send(MotionEvent.ACTION_UP, profilePoint.first, profilePoint.second, profileDown)
        assertTrue(clicks.isEmpty())

        dock.setVisibleProfiles(setOf(serial))
        val folder = Folder(id = 400L, title = "Folder", cellIndex = 0, pageId = null, container = Container.DOCK)
        val member = FolderPin(401L, pin.app)
        val folderEntries = listOf(DockEntry.Folder(folder))
        dock.bind(folderEntries, mapOf(folder.id to listOf(member)))
        layOut(dock)
        val (folderTile, folderPoint, folderDown) = downOnFirst()
        assertTrue(folderTile.performLongClick(folderTile.width / 2f, folderTile.height / 2f))
        val changedMember = member.copy(app = member.app.copy(key = AppKey("qa.changed.member", "Main", serial)))
        dock.bind(folderEntries, mapOf(folder.id to listOf(changedMember)))
        assertEquals(listOf(false to true, false to true, false to true), releases)
        send(MotionEvent.ACTION_UP, folderPoint.first, folderPoint.second, folderDown)
        assertTrue(clicks.isEmpty())
    }

    @Test
    fun smallMovementDuringAHoldStillReleasesToTheShortcutMenu() = withDock { dock, _ ->
        var release: Pair<Boolean, Boolean>? = null
        var preview: Float? = null
        dock.onDragProgress = { x, _ -> preview = x }
        dock.onDragReleased = { _, _, moved, cancelled, _, _ -> release = moved to cancelled }

        val tile = dock.getChildAt(0)
        val x = (tile.left + tile.right) / 2f
        val y = (tile.top + tile.bottom) / 2f
        val slop = ViewConfiguration.get(dock.context).scaledTouchSlop
        fun dispatch(action: Int, toX: Float, down: Long) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, toX, y, 0)
            try {
                assertTrue(dock.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
        fun hold(): Long {
            val down = SystemClock.uptimeMillis()
            dispatch(MotionEvent.ACTION_DOWN, x, down)
            assertTrue(tile.performLongClick(tile.width / 2f, tile.height / 2f))
            return down
        }

        val stationary = hold()
        val near = x + slop / 2f
        dispatch(MotionEvent.ACTION_MOVE, near, stationary)
        dispatch(MotionEvent.ACTION_UP, near, stationary)
        assertEquals("A small movement must leave the shortcut menu available", false to false, release)
        assertNull("A small movement must not preview a drop", preview)

        val moving = hold()
        val target = dock.getChildAt(1)
        val targetX = (target.left + target.right) / 2f
        dispatch(MotionEvent.ACTION_MOVE, targetX, moving)
        assertEquals("A real drag must still preview the neighboring slot", targetX, preview)
        dispatch(MotionEvent.ACTION_MOVE, x, moving)
        dispatch(MotionEvent.ACTION_UP, x, moving)
        assertEquals("Returning to the origin must not turn a drag into a menu", true to false, release)
    }

    @Test
    fun movingIntoTheSystemNavigationInsetClearsTheDockDropPreview() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val controller = VesnaApplication.graph(instrumentation.targetContext).controller
        withTimeout(10_000) { controller.state.first { it.dock.pins.isNotEmpty() } }
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val root = activity.findViewById<View>(R.id.launcher_root)
                val dock = activity.findViewById<DockView>(R.id.dock)
                val source = controller.state.value.dock.pins.first()
                val previous = requireNotNull(ViewCompat.getRootWindowInsets(root))
                val navigation = WindowInsetsCompat.Type.navigationBars()
                val reserved = (32 * dock.resources.displayMetrics.density).toInt()
                val withNavigation = WindowInsetsCompat.Builder()
                    .setInsets(navigation, Insets.of(0, 0, 0, reserved))
                    .setVisible(navigation, true)
                    .build()
                // Apply as compat insets: pre-30 devices drop synthetic typed
                // values if they are round-tripped through platform dispatch.
                activity.updateSystemBarInsets(withNavigation)
                try {
                    root.measure(
                        View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
                    )
                    root.layout(root.left, root.top, root.right, root.bottom)
                    val tile = dock.getChildAt(0)
                    val x = tile.left + tile.width / 8
                    val y = (tile.top + tile.bottom) / 2
                    val before = dock.pixels(x, x, y).first
                    requireNotNull(dock.onDragStarted)(DockEntry.App(source), tile)
                    try {
                        requireNotNull(dock.onDragProgress)(x.toFloat(), y.toFloat())
                        assertNotEquals("The dock body must show the drop preview", before, dock.pixels(x, x, y).first)
                        val dockArea = dock.parent as View
                        requireNotNull(dock.onDragProgress)(x.toFloat(), root.height - dockArea.top - dock.top - reserved / 2f)
                        assertEquals("The navigation inset must clear the preview", before, dock.pixels(x, x, y).first)
                    } finally {
                        requireNotNull(dock.onDragReleased)(x.toFloat(), y.toFloat(), true, true, DockEntry.App(source), tile)
                    }
                } finally {
                    activity.updateSystemBarInsets(previous)
                }
            }
        }
    }

    @Test
    fun landscapeDropTargetsAndUnnamedFolderFollowTheirVisibleSlots() = withDock { dock, pins ->
        dock.landscapeRail = true
        val density = dock.resources.displayMetrics.density
        val height = (320 * density).toInt()
        val width = dock.railWidthForHeight(height) + dock.paddingLeft + dock.paddingRight
        fun layoutRail() {
            dock.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            dock.layout(0, 0, width, height)
        }
        layoutRail()
        for (slot in 0 until dock.childCount) {
            val tile = dock.getChildAt(slot)
            assertEquals(slot, dock.slotAtLocal(tile.left + 0.25f, tile.top + 0.25f))
            assertEquals(slot, dock.slotAtLocal(tile.right - 0.25f, tile.bottom - 0.25f))
        }
        val target = dock.getChildAt(4)
        val nextSlot = dock.getChildAt(1)
        val nextSlotY = (nextSlot.top + nextSlot.bottom) / 2
        val x = (target.left + target.right) / 2
        val y = (target.top + target.bottom) / 2
        val folder = Folder(id = 20L, title = "", cellIndex = 0, pageId = null, container = Container.DOCK)
        dock.bind(listOf(DockEntry.Folder(folder), DockEntry.App(pins[0])),
            mapOf(folder.id to listOf(FolderPin(30L, pins[0].app))))
        layoutRail()
        val tile = dock.getChildAt(0)
        assertEquals("", tile.findViewById<TextView>(R.id.app_label).text.toString())
        assertEquals(dock.context.getString(R.string.folder_open_hint, 1), tile.contentDescription.toString())
        fun pixel(px: Int, py: Int): Int {
            val bitmap = Bitmap.createBitmap(dock.width, dock.height, Bitmap.Config.ARGB_8888)
            dock.draw(Canvas(bitmap))
            return bitmap.getPixel(px, py).also { bitmap.recycle() }
        }
        assertEquals(4, dock.slotAtLocal(x.toFloat(), y.toFloat()))
        val before = pixel(x, y)
        dock.showSlotHighlight(4)
        assertNotEquals("The empty vertical slot must show its drop target", before, pixel(x, y))
        dock.showSlotHighlight(null)
        assertEquals(before, pixel(x, y))
        val overflow = DockPin(99L, LauncherApp(AppKey("qa.overflow", "Main"), "Overflow"))
        val entries = (pins + overflow).map { DockEntry.App(it) }
        val layout = DockLayout(entries.map { it.identity }, entries)
        dock.bind(entries)
        dock.showPage(1)
        layoutRail()
        val first = dock.getChildAt(0)
        first.animate().cancel()
        first.translationY = 0f
        val x0 = first.left + (8 * density).toInt()
        val y0 = (first.top + first.bottom) / 2
        val bottomBefore = pixel(x0, y0)
        val topBefore = pixel(x, y)
        val nextBefore = pixel(x0, nextSlotY)
        dock.showGlobalSlotHighlight(8)
        assertNotEquals("Page-two physical slot eight highlights local slot zero", bottomBefore, pixel(x0, y0))
        assertEquals("The last local slot must not be highlighted", topBefore, pixel(x, y))
        val append = layout.dropColumn(9, capacityPerPage = 5)
        dock.showGlobalSlotHighlight(append)
        assertEquals("The occupied bottom slot is no longer highlighted", bottomBefore, pixel(x0, y0))
        assertNotEquals("A partial second page previews the actual append slot", nextBefore, pixel(x0, nextSlotY))
    }

    @Test
    fun dockPaddingMovesIconsWithoutChangingSlots() = withDock { dock, _ ->
        for (rail in listOf(false, true)) {
            dock.dockPadding = DockPadding()
            dock.landscapeRail = rail
            if (rail) {
                val height = (320 * dock.resources.displayMetrics.density).toInt()
                val width = dock.railWidthForHeight(height) + dock.paddingLeft + dock.paddingRight
                dock.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                dock.layout(0, 0, width, height)
            } else {
                layOut(dock)
            }
            val children = (0 until dock.childCount).map { dock.getChildAt(it) }
            val bounds = children.map { Rect(it.left, it.top, it.right, it.bottom) }
            val hits = bounds.map { dock.slotAtLocal(it.exactCenterX(), it.exactCenterY()) }
            val icons = children.map { it.findViewById<View>(R.id.app_icon) }

            dock.dockPadding = DockPadding(false, WorkspacePadding.LARGE, WorkspacePadding.LARGE)
            assertTrue("Padding must translate at least one icon", icons.any { it.translationX != 0f || it.translationY != 0f })
            if (!rail) {
                if (dock.layoutDirection == View.LAYOUT_DIRECTION_LTR) {
                    assertTrue("First icon must translate right in LTR", icons.first().translationX > 0f)
                } else {
                    assertTrue("First icon must translate left in RTL", icons.first().translationX < 0f)
                }
            }
            children.forEachIndexed { index, child ->
                assertEquals(bounds[index], Rect(child.left, child.top, child.right, child.bottom))
                assertEquals(hits[index], dock.slotAtLocal(bounds[index].exactCenterX(), bounds[index].exactCenterY()))
            }
            dock.dockPadding = DockPadding()
            icons.forEach { icon ->
                assertEquals(0f, icon.translationX, 0f)
                assertEquals(0f, icon.translationY, 0f)
            }
        }
    }

    @Test
    fun defaultDockPaddingDoesNotShiftOverflowingArtwork() = withDock { dock, _ ->
        layOut(dock)
        val tile = dock.getChildAt(0)
        val bounds = Rect(tile.left, tile.top, tile.right, tile.bottom)
        val slot = dock.slotAtLocal(bounds.exactCenterX(), bounds.exactCenterY())
        val icon = tile.findViewById<View>(R.id.app_icon)
        val iconWidth = icon.width
        val iconHeight = icon.height
        icon.layout(-1, -1, iconWidth - 1, iconHeight - 1)

        dock.dockPadding = DockPadding(false, WorkspacePadding.LARGE, WorkspacePadding.LARGE)
        dock.dockPadding = DockPadding()

        assertEquals(0f, icon.translationX, 0f)
        assertEquals(0f, icon.translationY, 0f)
        assertEquals(bounds, Rect(tile.left, tile.top, tile.right, tile.bottom))
        assertEquals(slot, dock.slotAtLocal(bounds.exactCenterX(), bounds.exactCenterY()))
    }

    private fun withDock(check: (DockView, List<DockPin>) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val pins = List(GridCanvas.DOCK_CAPACITY) {
            DockPin(it + 1L, LauncherApp(AppKey("qa.dock$it", "Main"), "Pin $it"))
        }
        var result: Result<Unit>? = null
        instrumentation.runOnMainSync {
            result = runCatching {
                for (direction in intArrayOf(View.LAYOUT_DIRECTION_RTL, View.LAYOUT_DIRECTION_LTR)) {
                    val dock = DockView(instrumentation.targetContext).apply {
                        layoutDirection = direction
                        setPadding(7, 0, 19, 0)
                        bind(pins.map { DockEntry.App(it) })
                    }
                    layOut(dock)
                    check(dock, pins)
                }
            }
        }
        result!!.getOrThrow()
    }

    private fun layOut(dock: DockView) {
        val density = dock.resources.displayMetrics.density
        // Exercise unequal integer slot widths and asymmetric padding.
        val width = (100 * density).toInt() * GridCanvas.DOCK_CAPACITY + 2 + dock.paddingLeft + dock.paddingRight
        val height = (96 * density).toInt()
        dock.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        dock.layout(0, 0, width, height)
    }

    private fun DockView.pixels(targetX: Int, occupiedX: Int, y: Int): Pair<Int, Int> {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            draw(Canvas(bitmap))
            bitmap.getPixel(targetX, y) to bitmap.getPixel(occupiedX, y)
        } finally {
            bitmap.recycle()
        }
    }
}
