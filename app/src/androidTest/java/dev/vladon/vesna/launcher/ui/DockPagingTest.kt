package dev.vladon.vesna.launcher.ui

import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.DockPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Dock paging (#115 stage 2): [DockPages.MAX_PAGES] separately configured pages
 * of physical slots, with [DockView.capacity] visible slots per page. A horizontal
 * sweep flips the page while a dock drag keeps the stream, and page-local columns
 * map back onto physical slot indexes for Home's drop and focus logic.
 */
@RunWith(AndroidJUnit4::class)
class DockPagingTest {

    @Test
    fun overflowPinsWaitOnTheSecondPage() {
        val pins = (1L..3L).map { DockPin(it, LauncherApp(AppKey("qa.page$it", "Main"), "Pin $it")) }
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withDock(pins, capacity = 2, direction = direction) { dock ->
                assertEquals("A two-slot dock shows the first two pins", 2, dock.childCount)
                assertEquals(0, dock.pinIndexAt(0))
                assertEquals(1, dock.pinIndexAt(1))
                dock.showPage(1)
                assertEquals("The overflow pin fills the second page", 1, dock.childCount)
                assertEquals(2, dock.pinIndexAt(0))
                assertNotNull(dock.childAtPin(2))
                assertNull("Page two hides the first-page pins", dock.childAtPin(0))
                dock.showPage(5)
                assertEquals("A clamped request stays on the last page", 1, dock.currentPage)
                dock.showPage(-3)
                assertEquals(0, dock.currentPage)
            }
        }
    }

    @Test
    fun capacityChangeHidesAndRestoresTheSameSlot() {
        val pins = (1L..5L).map { DockPin(it, LauncherApp(AppKey("qa.reflow$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 5, direction = View.LAYOUT_DIRECTION_LTR) { dock ->
            assertEquals(5, dock.childCount)
            val fifthPin = dock.childAtPin(4)
            assertNotNull(fifthPin)
            dock.capacity = 4
            assertEquals(4, dock.childCount)
            assertEquals(2, dock.pageCount)
            dock.capacity = 5
            assertEquals(5, dock.childCount)
            assertNotNull(dock.childAtPin(4))
            assertEquals(4, dock.pinIndexAt(4))
        }
    }

    @Test
    fun emptySecondPageRemainsReachable() {
        val pins = (1L..2L).map { DockPin(it, LauncherApp(AppKey("qa.empty$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 5, direction = View.LAYOUT_DIRECTION_LTR) { dock ->
            dock.pageCount = 2
            swipe(dock, fromX = dock.width - 4f, toX = 4f, y = dock.height / 2f)
            assertEquals(1, dock.currentPage)
            assertEquals(1, dock.childCount)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, dock.getChildAt(0).importantForAccessibility)
            swipe(dock, fromX = 4f, toX = dock.width - 4f, y = dock.height / 2f)
            assertEquals(0, dock.currentPage)
        }
    }

    @Test
    fun rtlSwipeForwardMovesRight() {
        val pins = (1L..3L).map { DockPin(it, LauncherApp(AppKey("qa.rtl$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_RTL) { dock ->
            swipe(dock, fromX = 4f, toX = dock.width - 4f, y = dock.height / 2f)
            assertEquals(1, dock.currentPage)
            swipe(dock, fromX = dock.width - 4f, toX = 4f, y = dock.height / 2f)
            assertEquals(0, dock.currentPage)
        }
    }

    @Test
    fun horizontalSweepFlipsThePage() {
        val pins = (1L..3L).map { DockPin(it, LauncherApp(AppKey("qa.sweep$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_LTR) { dock ->
            swipe(dock, fromX = dock.width / 2f, toX = 0f, y = dock.height / 2f)
            assertEquals("A leftward sweep opens the second page", 1, dock.currentPage)
            assertEquals(1, dock.childCount)
            swipe(dock, fromX = 4f, toX = dock.width - 4f, y = dock.height / 2f)
            assertEquals("A rightward sweep returns to the first page", 0, dock.currentPage)
            assertEquals(2, dock.childCount)
        }
    }

    @Test
    fun wraparoundPagesAtBothEdgesInPortraitRtlAndLandscape() {
        val pins = (1L..3L).map { DockPin(it, LauncherApp(AppKey("qa.wrap$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_LTR) { dock ->
            assertPageEdges(dock)
        }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_RTL) { dock ->
            assertPageEdges(dock)
        }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_LTR, landscape = true) { dock ->
            assertPageEdges(dock)
        }
    }

    @Test
    fun rebindKeepsClaimedPagingButCancelsStaleIconActions() {
        val target = AppKey("qa.target", "Main")
        val pins = (1L..3L).map {
            DockPin(it, LauncherApp(AppKey("qa.rebind$it", "Main"), "Pin $it"), target)
        }
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withDock(pins, capacity = 2, direction = direction) { dock ->
                var clicks = 0
                var swipes = 0
                dock.onAppClick = { clicks++ }
                dock.onAppSwipe = { _, _, _ -> swipes++ }
                val tile = dock.getChildAt(1)
                val x = (tile.left + tile.right) / 2f
                val y = (tile.top + tile.bottom) / 2f
                val endX = if (direction == View.LAYOUT_DIRECTION_LTR) {
                    dock.paddingLeft + 1f
                } else {
                    dock.width - dock.paddingRight - 1f
                }
                var down = SystemClock.uptimeMillis()
                dispatch(dock, MotionEvent.ACTION_DOWN, x, y, down)
                dispatch(dock, MotionEvent.ACTION_MOVE, (x + endX) / 2f, y, down)
                dock.refreshNotificationDots()
                dispatch(dock, MotionEvent.ACTION_CANCEL, endX, y, down)
                assertEquals("Cancellation must not turn the page", 0, dock.currentPage)
                assertEquals(0, clicks)
                assertEquals(0, swipes)

                layOut(dock)
                down = SystemClock.uptimeMillis()
                dispatch(dock, MotionEvent.ACTION_DOWN, x, y, down)
                dispatch(dock, MotionEvent.ACTION_MOVE, (x + endX) / 2f, y, down)
                dock.refreshNotificationDots()
                dispatch(dock, MotionEvent.ACTION_MOVE, endX, y, down)
                dispatch(dock, MotionEvent.ACTION_UP, endX, y, down)
                assertEquals("A claimed page swipe must survive rebinding", 1, dock.currentPage)
                assertEquals("The next page must show its saved pin", 2, dock.pinIndexAt(0))
                assertEquals(0, clicks)
                assertEquals(0, swipes)
            }

            withDock(pins, capacity = 2, direction = direction) { dock ->
                var clicks = 0
                var swipes = 0
                dock.onAppClick = { clicks++ }
                dock.onAppSwipe = { _, _, _ -> swipes++ }
                val tile = dock.getChildAt(1)
                val x = (tile.left + tile.right) / 2f
                val y = (tile.top + tile.bottom) / 2f
                val endY = y - 48 * dock.resources.displayMetrics.density
                fun swipe(rebind: Boolean) {
                    val down = SystemClock.uptimeMillis()
                    dispatch(dock, MotionEvent.ACTION_DOWN, x, y, down)
                    if (rebind) dock.refreshNotificationDots()
                    dispatch(dock, MotionEvent.ACTION_MOVE, x, endY, down)
                    dispatch(dock, MotionEvent.ACTION_UP, x, endY, down)
                }
                swipe(false)
                assertEquals("The configured icon swipe must work before rebinding", 1, swipes)
                swipe(true)
                assertEquals("A rebound icon must not execute its stale swipe", 1, swipes)
                assertEquals("An interrupted icon swipe must not click", 0, clicks)
                assertEquals(0, dock.currentPage)
            }
        }
    }

    @Test
    fun secondPointerCancelsClaimedPageSwipeAfterRebind() {
        val pins = (1L..3L).map { DockPin(it, LauncherApp(AppKey("qa.pointer$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_LTR) { dock ->
            var clicks = 0
            dock.onAppClick = { clicks++ }
            val tile = dock.getChildAt(1)
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            val endX = dock.paddingLeft + 1f
            val movedX = (x + endX) / 2f
            val down = SystemClock.uptimeMillis()
            dispatch(dock, MotionEvent.ACTION_DOWN, x, y, down)
            dispatch(dock, MotionEvent.ACTION_MOVE, movedX, y, down)
            dock.refreshNotificationDots()
            val properties = Array(2) { index -> MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            } }
            val pointerY = y
            val coordinates = Array(2) { index -> MotionEvent.PointerCoords().apply {
                this.x = movedX + index * 20f
                this.y = pointerY
                pressure = 1f
                size = 1f
            } }
            fun pointer(action: Int) {
                val event = MotionEvent.obtain(
                    down, SystemClock.uptimeMillis(), action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    2, properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0,
                )
                try { dock.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            pointer(MotionEvent.ACTION_POINTER_DOWN)
            pointer(MotionEvent.ACTION_POINTER_UP)
            dispatch(dock, MotionEvent.ACTION_UP, endX, y, down)
            assertEquals("A multi-pointer interruption must not turn the page", 0, dock.currentPage)
            assertEquals("A cancelled page swipe must not click an icon", 0, clicks)
        }
    }

    @Test
    fun verticalSweepDoesNotPage() {
        val pins = (1L..3L).map { DockPin(it, LauncherApp(AppKey("qa.vertical$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_LTR) { dock ->
            val x = dock.width / 2f
            val y = dock.height / 2f
            dispatch(dock, MotionEvent.ACTION_DOWN, x, y)
            dispatch(dock, MotionEvent.ACTION_MOVE, x, y - 60f)
            dispatch(dock, MotionEvent.ACTION_MOVE, x, y - 120f)
            dispatch(dock, MotionEvent.ACTION_UP, x, y - 120f)
            assertEquals("A vertical sweep must leave the page alone", 0, dock.currentPage)
            assertEquals(2, dock.childCount)
        }
    }

    @Test
    fun dockDragKeepsTheStreamFromPaging() {
        val pins = (1L..3L).map { DockPin(it, LauncherApp(AppKey("qa.drag$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 2, direction = View.LAYOUT_DIRECTION_LTR) { dock ->
            var progress: Float? = null
            dock.onDragProgress = { x, _ -> progress = x }
            val tile = dock.getChildAt(0)
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            val down = SystemClock.uptimeMillis()
            dispatch(dock, MotionEvent.ACTION_DOWN, x, y, down)
            assertTrue(tile.performLongClick(tile.width / 2f, tile.height / 2f))
            dispatch(dock, MotionEvent.ACTION_MOVE, 0f, y)
            assertNotNull("The drag session must preview across the dock", progress)
            dispatch(dock, MotionEvent.ACTION_UP, 0f, y)
            assertEquals("An active drag must not flip the page", 0, dock.currentPage)
        }
    }

    @Test
    fun landscapePagesVerticallyAndKeepsPartialPageSlotsAtTheBottom() {
        val pins = (1L..4L).map { DockPin(it, LauncherApp(AppKey("qa.rail$it", "Main"), "Pin $it")) }
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withDock(pins, capacity = 3, direction = direction, landscape = true) { dock ->
                val first = dock.getChildAt(0)
                val second = dock.getChildAt(1)
                assertTrue("Slot zero must be below slot one", first.top > second.top)
                val emptySlotX = (second.left + second.right) / 2f
                val emptySlotY = (second.top + second.bottom) / 2f
                val x = (first.left + first.right) / 2f
                val y = (first.top + first.bottom) / 2f
                dispatch(dock, MotionEvent.ACTION_DOWN, x, y)
                dispatch(dock, MotionEvent.ACTION_MOVE, x + dock.width, y)
                dispatch(dock, MotionEvent.ACTION_UP, x + dock.width, y)
                assertEquals("A horizontal sweep must not page the rail", 0, dock.currentPage)
                dispatch(dock, MotionEvent.ACTION_DOWN, x, 1f)
                dispatch(dock, MotionEvent.ACTION_MOVE, x, dock.height - 1f)
                dispatch(dock, MotionEvent.ACTION_UP, x, dock.height - 1f)
                assertEquals(1, dock.currentPage)
                layOut(dock)
                assertEquals(3, dock.pinIndexAt(0))
                assertEquals(1, dock.childCount)
                assertEquals(1, dock.slotAtLocal(emptySlotX, emptySlotY))
                assertTrue("The partial page starts at the bottom", dock.getChildAt(0).top > emptySlotY)
                dispatch(dock, MotionEvent.ACTION_DOWN, x, dock.height - 1f)
                dispatch(dock, MotionEvent.ACTION_MOVE, x, 1f)
                dispatch(dock, MotionEvent.ACTION_UP, x, 1f)
                assertEquals("An upward sweep returns to the first page", 0, dock.currentPage)
                dock.showPage(1)
                dock.landscapeRail = false
                layOut(dock)
                assertEquals("Rotation must retain the selected dock page", 1, dock.currentPage)
                assertEquals(3, dock.pinIndexAt(0))
                dock.landscapeRail = true
                layOut(dock)
                assertEquals(1, dock.currentPage)
                assertEquals(3, dock.pinIndexAt(0))
            }
        }
    }

    @Test
    fun narrowPortraitUsesAccessibleRowsWithoutChangingSlots() {
        val pins = (1L..8L).map { DockPin(it, LauncherApp(AppKey("qa.narrow$it", "Main"), "Pin $it")) }
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withDock(pins, capacity = 8, direction = direction, landscape = false) { dock ->
                val density = dock.resources.displayMetrics.density
                fun measure(widthDp: Int) {
                    val width = (widthDp * density).toInt()
                    val height = (600 * density).toInt()
                    dock.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
                    dock.layout(0, 0, width, dock.measuredHeight)
                }
                measure(320)
                for (index in 0 until 8) {
                    val tile = dock.getChildAt(index)
                    assertTrue(tile.width >= 48 * density)
                    assertTrue(tile.height >= 48 * density)
                    assertEquals(index, dock.slotAtLocal((tile.left + tile.right) / 2f, (tile.top + tile.bottom) / 2f))
                }
                assertTrue(dock.getChildAt(0).top < dock.getChildAt(7).top)
                if (direction == View.LAYOUT_DIRECTION_RTL) {
                    assertTrue(dock.getChildAt(0).left > dock.getChildAt(1).left)
                } else {
                    assertTrue(dock.getChildAt(0).left < dock.getChildAt(1).left)
                }
                measure(480)
                val top = dock.getChildAt(0).top
                for (index in 0 until 8) {
                    val tile = dock.getChildAt(index)
                    assertEquals(top, tile.top)
                    assertEquals(index, dock.slotAtLocal((tile.left + tile.right) / 2f, (tile.top + tile.bottom) / 2f))
                }
            }
        }
    }

    @Test
    fun shortAdaptivePortraitCanScrollForKeyboardAndAccessibility() {
        val pins = (1L..8L).map { DockPin(it, LauncherApp(AppKey("qa.short$it", "Main"), "Pin $it")) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withAttachedDock(pins, direction, landscape = false) { scenario, dock ->
                var start = 0
                scenario.onActivity {
                    assertEquals(8, dock.childCount)
                    for (slot in 0 until 8) {
                        val tile = dock.getChildAt(slot)
                        val minimum = (48 * dock.resources.displayMetrics.density).toInt()
                        assertTrue("Slot $slot is too narrow", tile.width >= minimum)
                        assertTrue("Slot $slot is too short", tile.height >= minimum)
                    }
                    assertSavedSlots(dock)
                    assertVisibleSlot(dock, 0)
                    assertTrue("The last tile must start offscreen", !dock.getChildAt(7).getLocalVisibleRect(Rect()))
                    start = dock.scrollY
                }
                val node = scrollableDockNode(scenario, dock)
                assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    assertTrue(dock.scrollY > 0)
                    assertTrue("Forward must scroll toward later rows", dock.scrollY > start)
                }
                assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val focused = dock.rootView.findFocus()
                    val next = focused?.focusSearch(View.FOCUS_DOWN)
                    val state = focusState(dock, focused, next)
                    assertTrue("Dock window lost keyboard focus: $state", dock.hasWindowFocus())
                    assertTrue("Dock returned to touch mode: $state", !dock.isInTouchMode)
                    assertTrue("Accessibility scrolling changed the focused tile: $state", focused === dock.getChildAt(0))
                    assertTrue("Focus search should select the second row: $state", next === dock.getChildAt(6))
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val focused = dock.rootView.findFocus()
                    val state = focusState(dock, focused, focused?.focusSearch(View.FOCUS_DOWN))
                    assertTrue("Down should focus the second row: $state", focused === dock.getChildAt(6))
                    assertVisibleSlot(dock, 6)
                }
                instrumentation.sendKeyDownUpSync(
                    if (direction == View.LAYOUT_DIRECTION_RTL) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT,
                )
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val tile = dock.getChildAt(7)
                    assertTrue("Keyboard navigation should reach the last tile", tile.isFocused)
                    assertTrue(tile.requestFocus())
                    assertTrue(dock.scrollY > 0)
                    assertVisibleSlot(dock, 7)
                    assertSavedSlots(dock)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val focused = dock.rootView.findFocus()
                    val state = focusState(dock, focused, focused?.focusSearch(View.FOCUS_UP))
                    assertTrue("Up should focus the nearest tile in the first row: $state", focused === dock.getChildAt(3))
                    assertVisibleSlot(dock, 3)
                    assertSavedSlots(dock)
                }
            }
        }
    }

    @Test
    fun sparseAdaptivePortraitKeyboardNavigationSkipsGapsAndCanLeaveDock() {
        val pins = (1L..4L).map { DockPin(it, LauncherApp(AppKey("qa.sparse$it", "Main"), "Pin $it")) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withAttachedDock(pins, direction, landscape = false, widthDp = 110, savedPositions = listOf(0, 3, 6, 7)) { scenario, dock ->
                fun move(key: Int, slot: Int) {
                    instrumentation.sendKeyDownUpSync(key)
                    instrumentation.waitForIdleSync()
                    scenario.onActivity {
                        val focused = dock.rootView.findFocus()
                        val state = focusState(dock, focused, focused?.focusSearch(View.FOCUS_DOWN))
                        assertTrue("Keyboard navigation should reach slot $slot: $state", focused === dock.getChildAt(slot))
                        assertVisibleSlot(dock, slot)
                    }
                }
                scenario.onActivity {
                    for (slot in listOf(1, 2, 4, 5)) {
                        assertTrue("Empty slot $slot must not be focusable", !dock.getChildAt(slot).isFocusable)
                    }
                }
                move(KeyEvent.KEYCODE_DPAD_DOWN, 3)
                move(KeyEvent.KEYCODE_DPAD_DOWN, 7)
                move(KeyEvent.KEYCODE_DPAD_UP, 3)
                move(KeyEvent.KEYCODE_DPAD_UP, 0)

                lateinit var neighbor: View
                scenario.onActivity { activity ->
                    activity.findViewById<ViewGroup>(android.R.id.content).isFocusable = false
                    val density = activity.resources.displayMetrics.density
                    neighbor = View(activity).apply { isFocusable = true }
                    (dock.parent as FrameLayout).addView(neighbor, FrameLayout.LayoutParams(
                        (64 * density).toInt(), (48 * density).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                    ).apply { topMargin = (96 * density).toInt() })
                }
                instrumentation.waitForIdleSync()
                move(KeyEvent.KEYCODE_DPAD_DOWN, 3)
                move(KeyEvent.KEYCODE_DPAD_DOWN, 7)
                scenario.onActivity {
                    assertTrue("The last row must allow focus to leave the dock",
                        dock.getChildAt(7).focusSearch(View.FOCUS_DOWN) === neighbor)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    assertTrue("Down should reach the neighboring control", neighbor.isFocused)
                    for ((pin, slot) in listOf(0, 3, 6, 7).withIndex()) {
                        assertEquals(pin, dock.pinIndexAt(slot))
                        assertTrue(dock.childAtPin(pin) === dock.getChildAt(slot))
                    }
                }
            }
        }
    }

    @Test
    fun landscapeDragOwnsTheStreamInsteadOfPaging() {
        val pins = (1L..4L).map { DockPin(it, LauncherApp(AppKey("qa.raildrag$it", "Main"), "Pin $it")) }
        withDock(pins, capacity = 3, direction = View.LAYOUT_DIRECTION_LTR, landscape = true) { dock ->
            var progress: Float? = null
            dock.onDragProgress = { _, y -> progress = y }
            val tile = dock.getChildAt(0)
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            val down = SystemClock.uptimeMillis()
            dispatch(dock, MotionEvent.ACTION_DOWN, x, y, down)
            assertTrue(tile.performLongClick(tile.width / 2f, tile.height / 2f))
            dispatch(dock, MotionEvent.ACTION_MOVE, x, 1f, down)
            assertNotNull(progress)
            dispatch(dock, MotionEvent.ACTION_UP, x, 1f, down)
            assertEquals(0, dock.currentPage)
        }
    }

    @Test
    fun crowdedLandscapeRailKeepsTargetsAccessibleAndHitTestsEverySlot() {
        val pins = (1L..8L).map { DockPin(it, LauncherApp(AppKey("qa.crowded$it", "Main"), "Pin $it")) }
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withDock(pins, capacity = 8, direction = direction, landscape = true) { dock ->
                val density = dock.resources.displayMetrics.density
                val height = (240 * density).toInt()
                val width = dock.railWidthForHeight(height)
                dock.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                dock.layout(0, 0, width, height)
                for (slot in 0 until dock.childCount) {
                    val tile = dock.getChildAt(slot)
                    assertTrue("Slot $slot is too narrow", tile.width >= (48 * density).toInt())
                    assertTrue("Slot $slot is too short", tile.height >= (48 * density).toInt())
                    assertEquals(slot, dock.slotAtLocal(tile.left + 0.5f, tile.top + 0.5f))
                    assertEquals(slot, dock.slotAtLocal(tile.right - 0.5f, tile.bottom - 0.5f))
                }
                val first = dock.getChildAt(0)
                val last = dock.getChildAt(7)
                assertTrue(if (direction == View.LAYOUT_DIRECTION_RTL) first.left < last.left else first.left > last.left)
            }
        }
    }

    @Test
    fun tightLandscapeRailScrollsWithoutShrinkingTargets() {
        val pins = (1L..8L).map { DockPin(it, LauncherApp(AppKey("qa.tight$it", "Main"), "Pin $it")) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withAttachedDock(pins, direction, landscape = true) { scenario, dock ->
                var start = 0
                scenario.onActivity {
                    val density = dock.resources.displayMetrics.density
                    assertEquals(8, dock.childCount)
                    for (slot in 0 until 8) {
                        val tile = dock.getChildAt(slot)
                        assertTrue("Slot $slot is too narrow", tile.width >= (48 * density).toInt())
                        assertTrue("Slot $slot is too short", tile.height >= (48 * density).toInt())
                    }
                    assertSavedSlots(dock)
                    assertVisibleSlot(dock, 0)
                    assertTrue("The last tile must start offscreen", !dock.getChildAt(7).getLocalVisibleRect(Rect()))
                    start = dock.scrollX
                }
                val node = scrollableDockNode(scenario, dock)
                assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    assertTrue(
                        "Forward must scroll toward later slots",
                        if (direction == View.LAYOUT_DIRECTION_RTL) dock.scrollX > start else dock.scrollX < start,
                    )
                }
                assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))
                instrumentation.waitForIdleSync()
                val key = if (direction == View.LAYOUT_DIRECTION_RTL) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                for (slot in 1 until 8) {
                    instrumentation.sendKeyDownUpSync(key)
                    instrumentation.waitForIdleSync()
                    scenario.onActivity {
                        assertTrue("Keyboard navigation should reach slot $slot", dock.getChildAt(slot).isFocused)
                        assertVisibleSlot(dock, slot)
                    }
                }
                scenario.onActivity {
                    val last = dock.getChildAt(7)
                    assertTrue(last.requestFocus())
                    assertVisibleSlot(dock, 7)
                    assertSavedSlots(dock)
                }
            }
        }
    }

    private fun withAttachedDock(
        pins: List<DockPin>,
        direction: Int,
        landscape: Boolean,
        widthDp: Int = if (landscape) 100 else 320,
        savedPositions: List<Int> = pins.indices.reversed().toList(),
        check: (ActivityScenario<SettingsActivity>, DockView) -> Unit,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var dock: DockView
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                val entries = pins.map { DockEntry.App(it) }
                dock = DockView(activity).apply {
                    layoutDirection = direction
                    setPadding(
                        (3 * density + 0.5f).toInt(), (2 * density + 0.5f).toInt(),
                        (7 * density + 0.5f).toInt(), (2 * density + 0.5f).toInt(),
                    )
                    capacity = 8
                    landscapeRail = landscape
                    bind(entries, savedSlots = entries.mapIndexed { index, entry -> savedPositions[index] to entry.identity }.toMap())
                }
                activity.setContentView(FrameLayout(activity).apply {
                    addView(dock, FrameLayout.LayoutParams(
                        (widthDp * density).toInt(),
                        (60 * density).toInt(),
                    ))
                })
            }
            instrumentation.waitForIdleSync()
            var wasInTouchMode = true
            scenario.onActivity {
                assertTrue("Dock must be attached", dock.isAttachedToWindow)
                assertTrue("Dock window must have focus", dock.hasWindowFocus())
                assertTrue("Dock must be exposed to accessibility services", dock.isImportantForAccessibility)
                wasInTouchMode = dock.isInTouchMode
            }
            try {
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    assertTrue("Keyboard input must leave touch mode", !dock.isInTouchMode)
                    assertTrue(dock.getChildAt(0).requestFocus())
                }
                check(scenario, dock)
            } finally {
                instrumentation.setInTouchMode(wasInTouchMode)
            }
        }
    }

    private fun scrollableDockNode(
        scenario: ActivityScenario<SettingsActivity>,
        dock: DockView,
    ): AccessibilityNodeInfo {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun find(node: AccessibilityNodeInfo?, expected: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node == null || node == expected) return node
            for (index in 0 until node.childCount) {
                val match = find(node.getChild(index), expected)
                if (match != null) {
                    node.recycle()
                    return match
                }
            }
            node.recycle()
            return null
        }

        val deadline = SystemClock.uptimeMillis() + 5_000
        var observed = "attached dock not present in the active window"
        do {
            lateinit var expected: AccessibilityNodeInfo
            scenario.onActivity {
                assertTrue("Dock must remain attached", dock.isAttachedToWindow)
                expected = dock.createAccessibilityNodeInfo()
            }
            try {
                val forward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                val backward = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                assertTrue("Dock does not publish scrollability", expected.isScrollable)
                assertTrue("Dock does not publish forward scrolling", expected.actionList.any { it.id == forward })
                assertTrue("Dock does not publish backward scrolling", expected.actionList.any { it.id == backward })
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val node = find(automation.rootInActiveWindow, expected)
                if (node != null) {
                    val hasForward = node.actionList.any { it.id == forward }
                    val hasBackward = node.actionList.any { it.id == backward }
                    if (node.isVisibleToUser && node.isScrollable && hasForward && hasBackward) return node
                    observed = "visible=${node.isVisibleToUser}, scrollable=${node.isScrollable}, " +
                        "forward=$hasForward, backward=$hasBackward"
                    node.recycle()
                }
            } finally {
                expected.recycle()
            }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Attached dock accessibility node was not ready: $observed")
    }

    private fun focusState(dock: DockView, focused: View?, next: View?): String {
        fun describe(view: View?): String {
            if (view == null) return "null"
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            val visible = Rect()
            val isVisible = view.getLocalVisibleRect(visible)
            return "${view.javaClass.simpleName}(slot=${dock.indexOfChild(view)}, " +
                "screen=${location[0]},${location[1]} ${view.width}x${view.height}, " +
                "focusable=${view.isFocusable}, focused=${view.isFocused}, visible=$isVisible:$visible)"
        }
        val slots = (0 until dock.childCount).joinToString { describe(dock.getChildAt(it)) }
        return "direction=${dock.layoutDirection}, windowFocus=${dock.hasWindowFocus()}, " +
            "touchMode=${dock.isInTouchMode}, scroll=${dock.scrollX},${dock.scrollY}, " +
            "focused=${describe(focused)}, nextDown=${describe(next)}, slots=[$slots]"
    }

    private fun assertSavedSlots(dock: DockView) {
        for (slot in 0 until 8) {
            assertEquals("Saved pin in slot $slot changed", 7 - slot, dock.pinIndexAt(slot))
            assertTrue(dock.childAtPin(7 - slot) === dock.getChildAt(slot))
        }
    }

    private fun assertVisibleSlot(dock: DockView, slot: Int) {
        val tile = dock.getChildAt(slot)
        val visible = Rect()
        val minimum = (48 * dock.resources.displayMetrics.density + 0.5f).toInt()
        assertTrue("Slot $slot is not visible", tile.getLocalVisibleRect(visible))
        assertTrue("Slot $slot has less than 48dp visible width", visible.width() >= minimum)
        assertTrue("Slot $slot has less than 48dp visible height", visible.height() >= minimum)
        val x = (tile.left + tile.right) / 2f - dock.scrollX
        val y = (tile.top + tile.bottom) / 2f - dock.scrollY
        assertTrue("Slot $slot center is outside the viewport", x >= 0 && x < dock.width && y >= 0 && y < dock.height)
        assertEquals(slot, dock.slotAtLocal(x, y))
    }

    private fun assertPageEdges(dock: DockView) {
        assertEquals(2, dock.pageCount)
        dock.infiniteScroll = false
        sweepPage(dock, forward = true)
        sweepPage(dock, forward = true)
        assertEquals(1, dock.currentPage)
        sweepPage(dock, forward = false)
        sweepPage(dock, forward = false)
        assertEquals(0, dock.currentPage)

        dock.infiniteScroll = true
        dock.showPage(2)
        assertEquals("Infinite scrolling must not affect programmatic upper clamping", 1, dock.currentPage)
        dock.showPage(-1)
        assertEquals("Infinite scrolling must not affect programmatic lower clamping", 0, dock.currentPage)
        sweepPage(dock, forward = false)
        assertEquals(1, dock.currentPage)
        sweepPage(dock, forward = false)
        assertEquals(0, dock.currentPage)
        sweepPage(dock, forward = true)
        assertEquals(1, dock.currentPage)
        sweepPage(dock, forward = true)
        assertEquals(0, dock.currentPage)

        dock.pageCount = 1
        sweepPage(dock, forward = true)
        assertEquals(0, dock.currentPage)
        sweepPage(dock, forward = false)
        assertEquals(0, dock.currentPage)
    }

    private fun sweepPage(dock: DockView, forward: Boolean) {
        if (dock.landscapeRail) {
            val fromY = if (forward) 4f else dock.height - 4f
            val toY = if (forward) dock.height - 4f else 4f
            val x = dock.width / 2f
            dispatch(dock, MotionEvent.ACTION_DOWN, x, fromY)
            val steps = 6
            for (step in 1..steps) {
                val y = fromY + (toY - fromY) * step / steps
                dispatch(dock, MotionEvent.ACTION_MOVE, x, y)
            }
            dispatch(dock, MotionEvent.ACTION_UP, x, toY)
        } else {
            val fromRight = forward.xor(dock.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            val fromX = if (fromRight) dock.width - 4f else 4f
            val toX = if (fromRight) 4f else dock.width - 4f
            swipe(dock, fromX, toX, dock.height / 2f)
        }
    }

    private fun withDock(
        pins: List<DockPin>,
        capacity: Int,
        direction: Int,
        landscape: Boolean = false,
        check: (DockView) -> Unit,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var result: Result<Unit>? = null
        instrumentation.runOnMainSync {
            result = runCatching {
                val dock = DockView(instrumentation.targetContext).apply {
                    layoutDirection = direction
                    setPadding(7, 0, 19, 0)
                    this.capacity = capacity
                    landscapeRail = landscape
                    pageCount = 2
                    bind(pins.map { dev.vladon.vesna.launcher.workspace.DockEntry.App(it) })
                }
                layOut(dock)
                check(dock)
            }
        }
        result!!.getOrThrow()
    }

    private fun layOut(dock: DockView) {
        val density = dock.resources.displayMetrics.density
        val height = if (dock.landscapeRail) (96 * density).toInt() * dock.capacity + 2 + dock.paddingTop + dock.paddingBottom
            else (96 * density).toInt()
        val width = if (dock.landscapeRail) dock.railWidthForHeight(height - dock.paddingTop - dock.paddingBottom)
            else (100 * density).toInt() * dock.capacity + 2 + dock.paddingLeft + dock.paddingRight
        dock.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        dock.layout(0, 0, width, height)
    }

    private fun dispatch(dock: DockView, action: Int, x: Float, y: Float, down: Long = 0L) {
        val event = MotionEvent.obtain(
            if (down == 0L) SystemClock.uptimeMillis() else down,
            SystemClock.uptimeMillis(),
            action,
            x,
            y,
            0,
        )
        try {
            dock.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun swipe(dock: DockView, fromX: Float, toX: Float, y: Float) {
        dispatch(dock, MotionEvent.ACTION_DOWN, fromX, y)
        val steps = 6
        for (step in 1..steps) {
            val x = fromX + (toX - fromX) * step / steps
            dispatch(dock, MotionEvent.ACTION_MOVE, x, y)
        }
        dispatch(dock, MotionEvent.ACTION_UP, toX, y)
    }
}
