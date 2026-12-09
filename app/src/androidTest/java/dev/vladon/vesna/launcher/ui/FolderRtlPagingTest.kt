package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.NestedScrollingParent2
import androidx.core.view.NestedScrollingParentHelper
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.FolderPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class FolderRtlPagingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun physicalScrollConsumptionBoundsAndMirroredTiles() {
        for (direction in directions) withGrid(direction) { fixture ->
            fixture.onMain { grid, _ ->
                val manager = grid.layoutManager as FolderPageLayoutManager
                assertEquals(6, manager.pageItems)
                val first = requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView
                val second = requireNotNull(grid.findViewHolderForAdapterPosition(1)).itemView
                val fourth = requireNotNull(grid.findViewHolderForAdapterPosition(3)).itemView
                val minTarget = grid.dp(48)
                assertTrue(first.width >= minTarget && first.height >= minTarget)
                assertEquals(first.top, second.top)
                assertTrue(fourth.top > first.top)
                if (direction == View.LAYOUT_DIRECTION_RTL) {
                    assertEquals(grid.width - grid.paddingRight, first.right)
                    assertEquals(first.left, second.right)
                } else {
                    assertEquals(grid.paddingLeft, first.left)
                    assertEquals(first.right, second.left)
                }

                val consumed = mutableListOf<Int>()
                grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        if (dx != 0) consumed += dx
                    }
                })
                val sign = forwardScrollSign(direction)
                val half = (grid.width + 1) / 2
                assertFalse(grid.canScrollHorizontally(-sign))
                assertTrue(grid.canScrollHorizontally(sign))
                grid.scrollBy(sign * half, 0)
                assertEquals(sign * half, consumed.last())
                assertEquals(manager.pageItems, manager.pageSnapTarget())
                val nextPageFirst = requireNotNull(grid.findViewHolderForAdapterPosition(6)).itemView
                if (direction == View.LAYOUT_DIRECTION_RTL) {
                    assertEquals(half - grid.paddingRight, nextPageFirst.right)
                } else {
                    assertEquals(grid.width - half + grid.paddingLeft, nextPageFirst.left)
                }
                grid.scrollBy(sign * grid.width * 3, 0)
                assertEquals(sign * (2 * grid.width - half), consumed.last())
                assertEquals(2 * manager.pageItems, manager.currentPageStart())
                assertFalse(grid.canScrollHorizontally(sign))
                assertTrue(grid.canScrollHorizontally(-sign))
                val count = consumed.size
                grid.scrollBy(sign * grid.width, 0)
                assertEquals(count, consumed.size)
                grid.scrollBy(-sign * grid.width * 3, 0)
                assertEquals(-sign * 2 * grid.width, consumed.last())
                assertEquals(0, manager.currentPageStart())
                assertNull(manager.pageSnapTarget())
            }
        }
    }

    @Test
    fun realSlowSwipesSnapAndFastSwipesHonorNestedFling() {
        for (direction in directions) withGrid(direction) { fixture ->
            val rightward = direction == View.LAYOUT_DIRECTION_RTL
            fixture.swipe(rightward, fraction = 0.72f, fast = false)
            fixture.awaitPage(1)
            fixture.swipe(rightward, fraction = 0.2f, fast = false)
            fixture.awaitPage(1)
            fixture.swipe(!rightward, fraction = 0.2f, fast = false)
            fixture.awaitPage(1)
            fixture.swipe(rightward, fraction = 0.72f, fast = false)
            fixture.awaitPage(2)
            fixture.swipe(!rightward, fraction = 0.72f, fast = false)
            fixture.awaitPage(1)
            fixture.swipe(!rightward, fraction = 0.72f, fast = false)
            fixture.awaitPage(0)

            fixture.onMain { _, parent ->
                parent.scrolls.clear()
                parent.preFlingVelocities.clear()
                parent.flings.clear()
                parent.blockFling = true
            }
            fixture.swipe(rightward, fraction = 0.26f, fast = true)
            fixture.awaitPage(0)
            fixture.onMain { _, parent ->
                val sign = forwardScrollSign(direction)
                assertTrue("The actual swipe must reach the nested parent", parent.scrolls.isNotEmpty())
                val touch = parent.scrolls.filter { it.type == ViewCompat.TYPE_TOUCH && it.dxConsumed != 0 }
                assertTrue(touch.isNotEmpty())
                assertTrue("Consumed deltas must retain RecyclerView's physical sign", touch.all { it.dxConsumed * sign > 0 })
                assertTrue("A swipe inside the range must not report leftover distance", touch.all { it.dxUnconsumed == 0 })
                assertTrue("Horizontal touch scrolls must have zero Y deltas: $touch", touch.all { it.dyConsumed == 0 && it.dyUnconsumed == 0 })
                assertTrue("The parent must see the real fling first: ${parent.preFlingVelocities}", parent.preFlingVelocities.any { it.x * sign > 0 && it.y == 0f })
                assertEquals("A consumed pre-fling must not be dispatched as a child fling", 0, parent.flings.size)
                parent.blockFling = false
                parent.scrolls.clear()
                parent.preFlingVelocities.clear()
            }
            fixture.swipe(rightward, fraction = 0.26f, fast = true)
            fixture.awaitPage(1)
            fixture.onMain { _, parent ->
                val sign = forwardScrollSign(direction)
                assertTrue("Forward pre-flings: ${parent.preFlingVelocities}", parent.preFlingVelocities.any { it.x * sign > 0 && it.y == 0f })
                assertTrue("Forward nested flings: ${parent.flings}", parent.flings.any { it.consumed && it.x * sign > 0 && it.y == 0f })
                assertTrue("Forward non-touch scrolls: ${parent.scrolls}", parent.scrolls.any {
                    it.type == ViewCompat.TYPE_NON_TOUCH && it.dxConsumed * sign > 0 && it.dyConsumed == 0 && it.dyUnconsumed == 0
                })
                parent.scrolls.clear()
                parent.preFlingVelocities.clear()
                parent.flings.clear()
            }
            fixture.swipe(!rightward, fraction = 0.26f, fast = true)
            fixture.awaitPage(0)
            fixture.onMain { _, parent ->
                val sign = forwardScrollSign(direction)
                assertTrue("Reverse pre-flings: ${parent.preFlingVelocities}", parent.preFlingVelocities.any { it.x * sign < 0 && it.y == 0f })
                assertTrue("Reverse nested flings: ${parent.flings}", parent.flings.any { it.consumed && it.x * sign < 0 && it.y == 0f })
                assertTrue("Reverse non-touch scrolls: ${parent.scrolls}", parent.scrolls.any {
                    it.type == ViewCompat.TYPE_NON_TOUCH && it.dxConsumed * sign < 0 && it.dyConsumed == 0 && it.dyUnconsumed == 0
                })
            }
        }
    }

    @Test
    fun accessibilityAndKeyboardReachPagesInReadingOrder() {
        for (direction in directions) withGrid(direction) { fixture ->
            fixture.onMain { grid, _ ->
                val node = grid.createAccessibilityNodeInfo()
                try {
                    assertTrue(node.isScrollable)
                    assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })
                    assertFalse(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD })
                    val forwardAction = if (direction == View.LAYOUT_DIRECTION_RTL) android.R.id.accessibilityActionScrollLeft
                        else android.R.id.accessibilityActionScrollRight
                    val backwardAction = if (direction == View.LAYOUT_DIRECTION_RTL) android.R.id.accessibilityActionScrollRight
                        else android.R.id.accessibilityActionScrollLeft
                    assertTrue(node.actionList.any { it.id == forwardAction })
                    assertFalse(node.actionList.any { it.id == backwardAction })
                    val tile = requireNotNull(grid.findViewHolderForAdapterPosition(3)).itemView.createAccessibilityNodeInfo()
                    try {
                        assertEquals(1, tile.collectionItemInfo.rowIndex)
                        assertEquals(0, tile.collectionItemInfo.columnIndex)
                    } finally {
                        tile.recycle()
                    }
                } finally {
                    node.recycle()
                }
                assertTrue(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            }
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                assertTrue(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            }
            fixture.awaitPage(2)
            fixture.onMain { grid, _ ->
                assertFalse(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                assertTrue(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
            }
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                assertTrue(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
            }
            fixture.awaitPage(0)
            fixture.onMain { grid, _ ->
                val action = if (direction == View.LAYOUT_DIRECTION_RTL) android.R.id.accessibilityActionScrollLeft
                    else android.R.id.accessibilityActionScrollRight
                assertTrue(grid.performAccessibilityAction(action, null))
            }
            fixture.awaitPage(1)
            fixture.onMain { grid, _ -> grid.scrollToPosition(0) }
            fixture.awaitPage(0)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(2)).itemView.requestFocus())
            }
            instrumentation.sendKeyDownUpSync(
                if (direction == View.LAYOUT_DIRECTION_RTL) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT,
            )
            fixture.awaitFocus(6)
            fixture.awaitPage(1)
            instrumentation.sendKeyDownUpSync(
                if (direction == View.LAYOUT_DIRECTION_RTL) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT,
            )
            fixture.awaitFocus(2)
            fixture.awaitPage(0)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(5)).itemView.requestFocus())
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            fixture.awaitFocus(6)
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(11)).itemView.requestFocus())
            }
            instrumentation.sendKeyDownUpSync(
                if (direction == View.LAYOUT_DIRECTION_RTL) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT,
            )
            fixture.awaitFocus(12)
            fixture.awaitPage(2)
        }
    }

    @Test
    fun resizingAndDirectionChangeKeepTheFocusedMemberAndPageAligned() {
        for (direction in directions) withGrid(direction) { fixture ->
            fixture.onMain { grid, _ -> grid.scrollToPosition(6) }
            fixture.awaitPage(1)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(8)).itemView.requestFocus())
                grid.setViewport(2, grid.dp(72))
                grid.layoutParams = grid.layoutParams.apply { width = grid.dp(228) }
            }
            fixture.awaitFocus(8)
            fixture.awaitPage(2)
            fixture.onMain { grid, _ ->
                val manager = grid.layoutManager as FolderPageLayoutManager
                assertEquals(4, manager.pageItems)
                grid.layoutDirection = if (direction == View.LAYOUT_DIRECTION_RTL) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
            }
            fixture.awaitFocus(8)
            fixture.awaitPage(2)
            fixture.onMain { grid, _ ->
                val first = requireNotNull(grid.findViewHolderForAdapterPosition(8)).itemView
                if (grid.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                    assertEquals(grid.width - grid.paddingRight, first.right)
                } else {
                    assertEquals(grid.paddingLeft, first.left)
                }
                assertTrue(first.width >= grid.dp(48) && first.height >= grid.dp(48))
            }
        }
    }

    @Test
    fun resizingDuringARealFlingStopsNestedScrollAndSettles() {
        for (direction in directions) withGrid(direction) { fixture ->
            fixture.swipe(direction == View.LAYOUT_DIRECTION_RTL, fraction = 0.26f, fast = true)
            fixture.onMain { grid, _ ->
                grid.setViewport(2, grid.dp(72))
                grid.layoutParams = grid.layoutParams.apply { width = grid.dp(228) }
            }
            fixture.await("Folder did not settle after resizing during a fling") { grid, _ ->
                val manager = grid.layoutManager as FolderPageLayoutManager
                grid.width == grid.dp(228) && !grid.isLayoutRequested && manager.pageItems == 4 &&
                    manager.pageSnapTarget() == null && grid.scrollState == RecyclerView.SCROLL_STATE_IDLE &&
                    !grid.hasNestedScrollingParent(ViewCompat.TYPE_NON_TOUCH)
            }
            fixture.swipe(direction == View.LAYOUT_DIRECTION_RTL, fraction = 0.26f, fast = true)
            fixture.onMain { grid, _ ->
                grid.layoutParams = grid.layoutParams.apply { height += grid.dp(1) }
            }
            fixture.await("Folder did not settle after height-only resizing during a fling") { grid, _ ->
                val manager = grid.layoutManager as FolderPageLayoutManager
                grid.isLayoutRequested.not() && manager.pageItems == 4 &&
                    manager.pageSnapTarget() == null && grid.scrollState == RecyclerView.SCROLL_STATE_IDLE &&
                    !grid.hasNestedScrollingParent(ViewCompat.TYPE_NON_TOUCH)
            }
        }
    }

    @Test
    fun singlePageDoesNotAdvertiseOrPerformPaging() {
        for (direction in directions) withGrid(direction, count = 3) { fixture ->
            fixture.onMain { grid, _ ->
                val node = grid.createAccessibilityNodeInfo()
                try {
                    assertFalse(node.isScrollable)
                    assertFalse(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })
                    assertFalse(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD })
                } finally {
                    node.recycle()
                }
                assertFalse(grid.canScrollHorizontally(-1))
                assertFalse(grid.canScrollHorizontally(1))
                assertFalse(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            }
            fixture.swipe(direction == View.LAYOUT_DIRECTION_RTL, fraction = 0.72f, fast = true)
            fixture.awaitPage(0)
            fixture.swipe(direction != View.LAYOUT_DIRECTION_RTL, fraction = 0.72f, fast = true)
            fixture.awaitPage(0)
        }
    }

    @Test
    fun shrinkingAndRefillingTheFolderClampsToAValidPage() {
        for (direction in directions) withGrid(direction) { fixture ->
            fixture.onMain { grid, _ -> grid.scrollToPosition(12) }
            fixture.awaitPage(2)

            lateinit var members: List<FolderPin>
            fixture.onMain { grid, _ ->
                val adapter = grid.adapter as FolderContentsAdapter
                members = adapter.currentList.toList()
                adapter.submitList(members.take(7))
            }
            fixture.await("Folder did not clamp to page 1 with seven members") { grid, _ ->
                val manager = grid.layoutManager as FolderPageLayoutManager
                grid.adapter?.itemCount == 7 && manager.currentPageStart() == manager.pageItems &&
                    manager.pageSnapTarget() == null && grid.scrollState == RecyclerView.SCROLL_STATE_IDLE
            }
            fixture.onMain { grid, _ ->
                (grid.adapter as FolderContentsAdapter).submitList(emptyList())
            }
            fixture.await("Folder did not become empty") { grid, _ ->
                grid.adapter?.itemCount == 0 && grid.childCount == 0
            }
            fixture.onMain { grid, _ ->
                (grid.adapter as FolderContentsAdapter).submitList(members)
            }
            fixture.await("Folder did not refill on page 0") { grid, _ ->
                val manager = grid.layoutManager as FolderPageLayoutManager
                grid.adapter?.itemCount == 14 && manager.currentPageStart() == 0 &&
                    grid.findViewHolderForAdapterPosition(0) != null &&
                    manager.pageSnapTarget() == null && grid.scrollState == RecyclerView.SCROLL_STATE_IDLE
            }
        }
    }

    @Test
    fun realHeldMemberDragCanReachTheAdjacentPage() {
        for (direction in directions) withGrid(direction) { fixture ->
            var started = false
            var finished = false
            fixture.onMain { grid, _ ->
                grid.isMemberDragAllowed = { true }
                grid.onMemberDragStarted = { started = true; true }
                grid.onMemberDragMoved = { x, y -> grid.previewReorder(x, y) }
                grid.onMemberDragFinished = { _, _, cancelled ->
                    finished = !cancelled
                    grid.clearReorderPreview()
                }
            }
            var x = 0f
            var y = 0f
            var edge = 0f
            fixture.onMain { grid, _ ->
                val tile = requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView
                val location = IntArray(2)
                tile.getLocationOnScreen(location)
                x = location[0] + tile.width / 2f
                y = location[1] + tile.height / 2f
                grid.getLocationOnScreen(location)
                assertEquals("Touch must hit the attached member", tile, grid.findChildViewUnder(x - location[0], y - location[1]))
                edge = (location[0] + if (direction == View.LAYOUT_DIRECTION_RTL) grid.dp(4) else grid.width - grid.dp(4)).toFloat()
            }
            val down = SystemClock.uptimeMillis()
            var downSent = false
            try {
                inject(down, MotionEvent.ACTION_DOWN, x, y)
                downSent = true
                fixture.await("The held member did not arm a drag") { _, _ -> started }
                inject(down, MotionEvent.ACTION_MOVE, edge, y)
                fixture.await("The held drag did not scroll into the next page") { grid, _ ->
                    (grid.layoutManager as FolderPageLayoutManager).currentPageStart() > 0
                }
                inject(down, MotionEvent.ACTION_UP, edge, y)
                downSent = false
                fixture.await("The drag did not finish and snap") { grid, _ ->
                    val manager = grid.layoutManager as FolderPageLayoutManager
                    finished && manager.currentPageStart() > 0 && manager.pageSnapTarget() == null &&
                        grid.scrollState == RecyclerView.SCROLL_STATE_IDLE &&
                        visiblePositions(grid) == pagePositions(grid, manager)
                }
            } finally {
                if (downSent) inject(down, MotionEvent.ACTION_CANCEL, edge, y)
            }
        }
    }

    @Test
    fun verticalPagesHaveTheSameMembersAndClampAtBothEnds() {
        for (direction in directions) withGrid(direction, horizontal = false) { fixture ->
            fixture.onMain { grid, _ ->
                val manager = grid.layoutManager as FolderPageLayoutManager
                assertEquals(6, manager.pageItems)
                assertFalse(grid.canScrollHorizontally(-1))
                assertFalse(grid.canScrollHorizontally(1))
                assertFalse(grid.canScrollVertically(-1))
                assertTrue(grid.canScrollVertically(1))
                val first = requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView
                val second = requireNotNull(grid.findViewHolderForAdapterPosition(1)).itemView
                assertEquals(grid.paddingTop, first.top)
                assertEquals(first.top, second.top)
                if (direction == View.LAYOUT_DIRECTION_RTL) assertEquals(first.left, second.right)
                else assertEquals(first.right, second.left)
                val half = (grid.height + 1) / 2
                grid.scrollBy(0, half)
                assertEquals(6, manager.pageSnapTarget())
                assertEquals(grid.height - half + grid.paddingTop,
                    requireNotNull(grid.findViewHolderForAdapterPosition(6)).itemView.top)
                grid.scrollBy(0, grid.height * 3)
                assertEquals(12, manager.currentPageStart())
                assertFalse(grid.canScrollVertically(1))
                assertTrue(grid.canScrollVertically(-1))
                assertEquals(grid.paddingTop, requireNotNull(grid.findViewHolderForAdapterPosition(12)).itemView.top)
                assertTrue(grid.findViewHolderForAdapterPosition(13) != null)
                assertNull(grid.findViewHolderForAdapterPosition(14))
                grid.scrollBy(0, -grid.height * 3)
                assertEquals(0, manager.currentPageStart())
                assertNull(manager.pageSnapTarget())
            }
        }
    }

    @Test
    fun changingAxisRetainsTheVisibleGroupAndFocusedMember() {
        for (direction in directions) withGrid(direction) { fixture ->
            fixture.onMain { grid, _ -> grid.scrollToPosition(6) }
            fixture.awaitPage(1)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(8)).itemView.requestFocus())
                grid.setHorizontalPaging(false)
            }
            fixture.awaitFocus(8)
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                for (position in 6..11) assertTrue(grid.findViewHolderForAdapterPosition(position) != null)
                assertEquals(grid.paddingTop, requireNotNull(grid.findViewHolderForAdapterPosition(6)).itemView.top)
                assertFalse(grid.canScrollHorizontally(1))
                grid.setHorizontalPaging(true)
            }
            fixture.awaitFocus(8)
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                for (position in 6..11) assertTrue(grid.findViewHolderForAdapterPosition(position) != null)
                assertFalse(grid.canScrollVertically(1))
            }
        }
    }

    @Test
    fun changingAxisDuringScrollKeepsTheNearestVisibleGroup() {
        for (direction in directions) withGrid(direction) { fixture ->
            fixture.onMain { grid, parent ->
                parent.isFocusableInTouchMode = true
                assertTrue(parent.requestFocus())
                grid.scrollBy(forwardScrollSign(direction) * grid.width * 3 / 4, 0)
                grid.setHorizontalPaging(false)
            }
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                for (position in 6..11) assertTrue(grid.findViewHolderForAdapterPosition(position) != null)
                grid.scrollBy(0, -grid.height / 4)
                grid.setHorizontalPaging(true)
            }
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                for (position in 6..11) assertTrue(grid.findViewHolderForAdapterPosition(position) != null)
            }
        }
    }

    @Test
    fun singleVerticalPageDoesNotAdvertiseOrPerformPaging() {
        for (direction in directions) withGrid(direction, count = 3, horizontal = false) { fixture ->
            fixture.onMain { grid, _ ->
                val node = grid.createAccessibilityNodeInfo()
                try {
                    assertFalse(node.isScrollable)
                    assertFalse(node.actionList.any {
                        it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                            it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ||
                            it.id == android.R.id.accessibilityActionScrollUp ||
                            it.id == android.R.id.accessibilityActionScrollDown
                    })
                } finally {
                    node.recycle()
                }
                assertFalse(grid.canScrollVertically(-1))
                assertFalse(grid.canScrollVertically(1))
                assertFalse(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            }
            fixture.swipeVertical(upward = true, fraction = 0.72f, fast = true)
            fixture.awaitPage(0)
            fixture.swipeVertical(upward = false, fraction = 0.72f, fast = true)
            fixture.awaitPage(0)
        }
    }

    @Test
    fun boundMemberSwipeWinsButUnboundMembersStillPageVertically() {
        withGrid(View.LAYOUT_DIRECTION_LTR, horizontal = false) { fixture ->
            var calls = 0
            val target = AppKey("fixture.target", "Main")
            fixture.onMain { grid, _ ->
                val adapter = grid.adapter as FolderContentsAdapter
                adapter.submitList(adapter.currentList.mapIndexed { index, pin -> if (index == 0) pin.copy(swipeTarget = target) else pin })
                grid.onMemberSwipe = { _, down -> if (!down) calls++ }
            }
            fixture.await("The member swipe was rebound") { grid, _ ->
                val holder = grid.findViewHolderForItemId(1) ?: return@await false
                holder.itemView.createAccessibilityNodeInfo().actionList.any { it.id == R.id.folder_accessibility_swipe_up }
            }
            var x = 0f; var y = 0f; var distance = 0f
            fixture.onMain { grid, _ ->
                val tile = requireNotNull(grid.findViewHolderForItemId(1)).itemView
                val location = IntArray(2); tile.getLocationOnScreen(location)
                x = location[0] + tile.width / 2f; y = location[1] + tile.height / 2f
                distance = grid.dp(48).toFloat()
            }
            swipe(x, y, x, y - distance, fast = true)
            fixture.await("Bound member did not dispatch its swipe") { _, _ -> calls == 1 }
            fixture.awaitPage(0)
            fixture.swipeVertical(upward = true, fraction = 0.72f, fast = false)
            fixture.awaitPage(1)
            assertEquals(1, calls)
        }
    }

    @Test
    fun verticalSwipesSnapAndFlingThroughNestedScrollingInBothLayoutDirections() {
        for (direction in directions) withGrid(direction, horizontal = false) { fixture ->
            fixture.swipeVertical(upward = true, fraction = 0.72f, fast = false)
            fixture.awaitPage(1)
            fixture.swipeVertical(upward = true, fraction = 0.2f, fast = false)
            fixture.awaitPage(1)
            fixture.swipeVertical(upward = false, fraction = 0.72f, fast = false)
            fixture.awaitPage(0)
            fixture.onMain { _, parent ->
                parent.scrolls.clear()
                parent.preFlingVelocities.clear()
                parent.flings.clear()
                parent.blockFling = true
            }
            fixture.swipeVertical(upward = true, fraction = 0.26f, fast = true)
            fixture.awaitPage(0)
            fixture.onMain { _, parent ->
                val touch = parent.scrolls.filter { it.type == ViewCompat.TYPE_TOUCH && it.dyConsumed != 0 }
                assertTrue("Vertical touch scrolls: ${parent.scrolls}", touch.isNotEmpty() && touch.all {
                    it.dyConsumed > 0 && it.dxConsumed == 0 && it.dxUnconsumed == 0 && it.dyUnconsumed == 0
                })
                assertTrue("Blocked pre-flings: ${parent.preFlingVelocities}", parent.preFlingVelocities.any { it.y > 0 && it.x == 0f })
                assertEquals(0, parent.flings.size)
                parent.blockFling = false
                parent.scrolls.clear()
                parent.preFlingVelocities.clear()
            }
            fixture.swipeVertical(upward = true, fraction = 0.26f, fast = true)
            fixture.awaitPage(1)
            fixture.onMain { _, parent ->
                assertTrue("Forward pre-flings: ${parent.preFlingVelocities}", parent.preFlingVelocities.any { it.y > 0 && it.x == 0f })
                assertTrue("Forward nested flings: ${parent.flings}", parent.flings.any { it.consumed && it.y > 0 && it.x == 0f })
                assertTrue("Forward non-touch scrolls: ${parent.scrolls}", parent.scrolls.any {
                    it.type == ViewCompat.TYPE_NON_TOUCH && it.dyConsumed > 0 && it.dxConsumed == 0 && it.dxUnconsumed == 0
                })
                parent.scrolls.clear()
                parent.preFlingVelocities.clear()
                parent.flings.clear()
            }
            fixture.swipeVertical(upward = false, fraction = 0.26f, fast = true)
            fixture.awaitPage(0)
            fixture.onMain { _, parent ->
                assertTrue("Reverse pre-flings: ${parent.preFlingVelocities}", parent.preFlingVelocities.any { it.y < 0 && it.x == 0f })
                assertTrue("Reverse nested flings: ${parent.flings}", parent.flings.any { it.consumed && it.y < 0 && it.x == 0f })
                assertTrue("Reverse non-touch scrolls: ${parent.scrolls}", parent.scrolls.any {
                    it.type == ViewCompat.TYPE_NON_TOUCH && it.dyConsumed < 0 && it.dxConsumed == 0 && it.dxUnconsumed == 0
                })
            }
        }
    }

    @Test
    fun verticalAccessibilityAndKeyboardNavigateInReadingOrder() {
        for (direction in directions) withGrid(direction, horizontal = false) { fixture ->
            fixture.onMain { grid, _ ->
                val node = grid.createAccessibilityNodeInfo()
                try {
                    assertTrue(node.isScrollable)
                    assertEquals(5, node.collectionInfo.rowCount)
                    assertEquals(3, node.collectionInfo.columnCount)
                    assertTrue(node.actionList.any { it.id == android.R.id.accessibilityActionScrollDown })
                    assertFalse(node.actionList.any { it.id == android.R.id.accessibilityActionScrollUp })
                    assertFalse(node.actionList.any { it.id == android.R.id.accessibilityActionScrollLeft || it.id == android.R.id.accessibilityActionScrollRight })
                } finally {
                    node.recycle()
                }
                assertFalse(grid.performAccessibilityAction(android.R.id.accessibilityActionScrollLeft, null))
                assertTrue(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            }
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                val tile = requireNotNull(grid.findViewHolderForAdapterPosition(6)).itemView.createAccessibilityNodeInfo()
                try {
                    assertEquals(2, tile.collectionItemInfo.rowIndex)
                    assertEquals(0, tile.collectionItemInfo.columnIndex)
                } finally {
                    tile.recycle()
                }
                assertTrue(grid.performAccessibilityAction(android.R.id.accessibilityActionScrollDown, null))
            }
            fixture.awaitPage(2)
            fixture.onMain { grid, _ ->
                val node = grid.createAccessibilityNodeInfo()
                try {
                    assertFalse(node.actionList.any { it.id == android.R.id.accessibilityActionScrollDown })
                } finally {
                    node.recycle()
                }
                assertFalse(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                assertTrue(grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
            }
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                assertTrue(grid.performAccessibilityAction(android.R.id.accessibilityActionScrollUp, null))
            }
            fixture.awaitPage(0)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(4)).itemView.requestFocus())
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            fixture.awaitFocus(7)
            fixture.awaitPage(1)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            fixture.awaitFocus(4)
            fixture.awaitPage(0)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(5)).itemView.requestFocus())
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            fixture.awaitFocus(6)
            fixture.awaitPage(1)
            fixture.onMain { grid, _ ->
                assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(10)).itemView.requestFocus())
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            fixture.awaitFocus(13)
            fixture.awaitPage(2)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            fixture.awaitFocus(10)
            fixture.awaitPage(1)
        }
    }

    @Test
    fun shortAndLargeTextViewportsStillPageByWholeRows() {
        for (direction in directions) withGrid(direction, horizontal = false, fontScale = 2f) { fixture ->
            fixture.onMain { grid, _ ->
                val fontHeight = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, 13f, grid.resources.displayMetrics,
                )
                val rowHeight = grid.dp(86) +
                    (fontHeight - grid.dp(13)).roundToInt().coerceAtLeast(0)
                grid.setViewport(3, rowHeight)
            }
            fixture.await("Large labels did not reduce the number of rows per page") { grid, _ ->
                (grid.layoutManager as FolderPageLayoutManager).pageItems == 3 && !grid.isLayoutRequested
            }
            fixture.onMain { grid, _ ->
                assertEquals(2f, grid.resources.configuration.fontScale, 0.001f)
                val label = requireNotNull(grid.findViewHolderForAdapterPosition(0))
                    .itemView.findViewById<TextView>(R.id.app_label)
                val textLayout = requireNotNull(label.layout)
                assertTrue(label.measuredHeight >= textLayout.getLineBottom(0) +
                    label.compoundPaddingTop + label.compoundPaddingBottom)
                grid.scrollToPosition(12)
                grid.layoutParams = grid.layoutParams.apply { height = grid.dp(50) }
            }
            fixture.awaitPage(4)
            fixture.onMain { grid, _ ->
                val first = requireNotNull(grid.findViewHolderForAdapterPosition(12)).itemView
                assertTrue(first.top >= grid.paddingTop)
                assertTrue(first.bottom <= grid.height)
                assertFalse(grid.canScrollVertically(1))
            }
            fixture.onMain { grid, _ -> grid.setHorizontalPaging(true) }
            fixture.awaitPage(4)
            fixture.onMain { grid, _ ->
                assertTrue(grid.findViewHolderForAdapterPosition(12) != null)
                assertTrue(grid.findViewHolderForAdapterPosition(13) != null)
                assertNull(grid.findViewHolderForAdapterPosition(11))
                assertEquals(3, (grid.layoutManager as FolderPageLayoutManager).pageItems)
            }
        }
    }

    @Test
    fun verticalDragPagesAtTheTopAndBottomEdges() {
        for (direction in directions) for (forward in listOf(false, true)) {
            withGrid(direction, horizontal = false) { fixture ->
                fixture.onMain { grid, _ -> grid.scrollToPosition(6) }
                fixture.awaitPage(1)
                var started = false
                var finished = false
                var x = 0f
                var y = 0f
                var edgeY = 0f
                fixture.onMain { grid, _ ->
                    grid.isMemberDragAllowed = { true }
                    grid.onMemberDragStarted = { started = true; true }
                    grid.onMemberDragMoved = { rawX, rawY -> grid.previewReorder(rawX, rawY) }
                    grid.onMemberDragFinished = { _, _, cancelled ->
                        finished = !cancelled
                        grid.clearReorderPreview()
                    }
                    val tile = requireNotNull(grid.findViewHolderForAdapterPosition(7)).itemView
                    val location = IntArray(2)
                    tile.getLocationOnScreen(location)
                    x = location[0] + tile.width / 2f
                    y = location[1] + tile.height / 2f
                    grid.getLocationOnScreen(location)
                    edgeY = (location[1] + if (forward) grid.height - grid.dp(4) else grid.dp(4)).toFloat()
                }
                val down = SystemClock.uptimeMillis()
                var downSent = false
                try {
                    inject(down, MotionEvent.ACTION_DOWN, x, y)
                    downSent = true
                    fixture.await("The held member did not arm a drag") { _, _ -> started }
                    inject(down, MotionEvent.ACTION_MOVE, x, edgeY)
                    fixture.await("The held drag did not reach the page edge") { grid, _ ->
                        !grid.canScrollVertically(if (forward) 1 else -1)
                    }
                    inject(down, MotionEvent.ACTION_UP, x, edgeY)
                    downSent = false
                    fixture.await("The drag did not finish on the adjacent page") { grid, _ ->
                        val manager = grid.layoutManager as FolderPageLayoutManager
                        finished && manager.currentPageStart() == (if (forward) 12 else 0) &&
                            manager.pageSnapTarget() == null && grid.scrollState == RecyclerView.SCROLL_STATE_IDLE &&
                            visiblePositions(grid) == pagePositions(grid, manager)
                    }
                } finally {
                    if (downSent) inject(down, MotionEvent.ACTION_CANCEL, x, edgeY)
                }
            }
        }
    }

    @Test
    fun wholeViewportJumpsShowOnlyTheDestinationPage() {
        for (direction in directions) for (horizontal in listOf(true, false)) {
            withGrid(direction, horizontal = horizontal) { fixture ->
                fixture.onMain { grid, _ ->
                    fun jump(pages: Int) {
                        if (horizontal) grid.scrollBy(forwardScrollSign(direction) * pages * grid.width, 0)
                        else grid.scrollBy(0, pages * grid.height)
                    }
                    assertEquals((0..5).toList(), visiblePositions(grid))
                    jump(1)
                    assertEquals((6..11).toList(), visiblePositions(grid))
                    jump(1)
                    assertEquals(listOf(12, 13), visiblePositions(grid))
                    jump(-2)
                    assertEquals((0..5).toList(), visiblePositions(grid))
                }
            }
        }
    }

    private fun visiblePositions(grid: FolderGridView): List<Int> =
        (0 until grid.childCount).map(grid::getChildAt)
            .filter {
                grid.getChildAdapterPosition(it) != RecyclerView.NO_POSITION &&
                    it.left < grid.width && it.right > 0 && it.top < grid.height && it.bottom > 0
            }
            .map(grid::getChildAdapterPosition)
            .sorted()

    private fun pagePositions(grid: FolderGridView, manager: FolderPageLayoutManager): List<Int> {
        val start = manager.currentPageStart()
        return (start until minOf(start + manager.pageItems, grid.adapter?.itemCount ?: 0)).toList()
    }

    private fun withGrid(direction: Int, count: Int = 14, horizontal: Boolean = true, fontScale: Float? = null, block: (Fixture) -> Unit) {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var grid: FolderGridView
            lateinit var parent: NestedParent
            scenario.onActivity { activity ->
                parent = NestedParent(activity)
                val gridContext = fontScale?.let { scale ->
                    val configuration = Configuration(activity.resources.configuration).apply { this.fontScale = scale }
                    ContextThemeWrapper(activity.createConfigurationContext(configuration), activity.theme)
                } ?: activity
                grid = LayoutInflater.from(gridContext).inflate(R.layout.dialog_folder, parent, false) as FolderGridView
                grid.layoutDirection = direction
                grid.setPadding(grid.dp(7), grid.dp(8), grid.dp(19), 0)
                grid.overScrollMode = View.OVER_SCROLL_NEVER
                grid.itemAnimator = null
                grid.setViewport(3, grid.dp(72))
                grid.setHorizontalPaging(horizontal)
                val adapter = FolderContentsAdapter({}, { _, _ -> }, { pin, anchor -> grid.onMemberHold(pin, anchor) }, { _, _ -> })
                grid.adapter = adapter
                val members = (0 until count).map { index ->
                    val app = LauncherApp(AppKey("test.folder.$index", "Main"), "Folder item $index", ColorDrawable(Color.RED))
                    FolderPin(index.toLong() + 1, app)
                }
                adapter.submitList(members)
                parent.addView(grid, FrameLayout.LayoutParams(grid.dp(288), grid.dp(154), Gravity.CENTER))
                activity.setContentView(parent)
            }
            val fixture = Fixture(scenario, grid, parent)
            fixture.await("Folder fixture did not lay out") { view, _ ->
                view.isLaidOut && view.hasWindowFocus() && view.adapter?.itemCount == count && view.childCount > 0 &&
                    (view.layoutManager as FolderPageLayoutManager).pageItems == 6
            }
            block(fixture)
        }
    }

    private inner class Fixture(
        private val scenario: ActivityScenario<SettingsActivity>,
        private val grid: FolderGridView,
        private val parent: NestedParent,
    ) {
        fun onMain(block: (FolderGridView, NestedParent) -> Unit) = scenario.onActivity { block(grid, parent) }

        fun await(message: String, condition: (FolderGridView, NestedParent) -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                onMain { view, nested -> ready = condition(view, nested) }
                if (ready) return
                SystemClock.sleep(20)
            }
            throw AssertionError(message)
        }

        fun awaitPage(page: Int) {
            try {
                await("Folder did not settle on page $page") { view, _ ->
                    val manager = view.layoutManager as FolderPageLayoutManager
                    manager.currentPageStart() == page * manager.pageItems && manager.pageSnapTarget() == null &&
                        view.scrollState == RecyclerView.SCROLL_STATE_IDLE && !view.isLayoutRequested &&
                        visiblePositions(view) == pagePositions(view, manager)
                }
            } catch (failure: AssertionError) {
                var diagnostics = ""
                onMain { view, nested ->
                    val manager = view.layoutManager as FolderPageLayoutManager
                    diagnostics = "horizontalPaging=${manager.horizontalPaging}, currentPageStart=${manager.currentPageStart()}, " +
                        "pageItems=${manager.pageItems}, pageSnapTarget=${manager.pageSnapTarget()}, " +
                        "size=${view.width}x${view.height}, scrollState=${view.scrollState}, " +
                        "layoutRequested=${view.isLayoutRequested}, preFlingVelocities=${nested.preFlingVelocities}, " +
                        "flings=${nested.flings}, scrolls=${nested.scrolls}, visiblePositions=${visiblePositions(view)}"
                }
                throw AssertionError("Folder did not settle on page $page: $diagnostics", failure)
            }
        }

        fun awaitFocus(position: Int) = await("Folder item $position did not receive focus") { view, _ ->
            view.focusedChild?.let(view::getChildAdapterPosition) == position
        }

        fun swipe(rightward: Boolean, fraction: Float, fast: Boolean) {
            var startX = 0f
            var endX = 0f
            var y = 0f
            onMain { view, _ ->
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                val center = location[0] + view.width / 2f
                val halfDistance = view.width * fraction / 2f
                startX = center + if (rightward) -halfDistance else halfDistance
                endX = center + if (rightward) halfDistance else -halfDistance
                y = location[1] + view.height / 2f
            }
            this@FolderRtlPagingTest.swipe(startX, y, endX, y, fast)
        }

        fun swipeVertical(upward: Boolean, fraction: Float, fast: Boolean) {
            var x = 0f
            var startY = 0f
            var endY = 0f
            onMain { view, _ ->
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                x = location[0] + view.width / 2f
                val center = location[1] + view.height / 2f
                val halfDistance = view.height * fraction / 2f
                startY = center + if (upward) halfDistance else -halfDistance
                endY = center + if (upward) -halfDistance else halfDistance
            }
            this@FolderRtlPagingTest.swipe(x, startY, x, endY, fast)
        }
    }

    private fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, fast: Boolean) {
        val down = SystemClock.uptimeMillis()
        val fastStepMillis = 4L
        val fastDurationMillis = 8 * fastStepMillis + 1
        var downSent = false
        try {
            inject(down, MotionEvent.ACTION_DOWN, startX, startY, down)
            downSent = true
            // Keep injected sample timestamps in the past.
            if (fast) SystemClock.sleep(fastDurationMillis)
            for (step in 1..8) {
                if (!fast) SystemClock.sleep(35)
                val x = startX + (endX - startX) * step / 8f
                val y = startY + (endY - startY) * step / 8f
                if (fast) inject(down, MotionEvent.ACTION_MOVE, x, y, down + step * fastStepMillis)
                else inject(down, MotionEvent.ACTION_MOVE, x, y)
            }
            if (!fast) SystemClock.sleep(250)
            if (fast) inject(down, MotionEvent.ACTION_UP, endX, endY, down + fastDurationMillis)
            else inject(down, MotionEvent.ACTION_UP, endX, endY)
            downSent = false
        } finally {
            if (downSent) inject(down, MotionEvent.ACTION_CANCEL, endX, endY)
        }
    }

    private fun inject(down: Long, action: Int, x: Float, y: Float, eventTime: Long = SystemClock.uptimeMillis()) {
        val pointer = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 1f
            size = 1f
        })
        val event = MotionEvent.obtain(
            down, eventTime, action, 1, pointer, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            assertTrue("Touch injection failed", instrumentation.uiAutomation.injectInputEvent(event, true))
        } finally {
            event.recycle()
        }
    }

    private data class NestedScroll(
        val type: Int,
        val dxConsumed: Int,
        val dyConsumed: Int,
        val dxUnconsumed: Int,
        val dyUnconsumed: Int,
    )
    private data class NestedVelocity(val x: Float, val y: Float)
    private data class NestedFling(val x: Float, val y: Float, val consumed: Boolean)

    private class NestedParent(context: Context) : FrameLayout(context), NestedScrollingParent2 {
        private val helper = NestedScrollingParentHelper(this)
        val scrolls = mutableListOf<NestedScroll>()
        val preFlingVelocities = mutableListOf<NestedVelocity>()
        val flings = mutableListOf<NestedFling>()
        var blockFling = false

        override fun onStartNestedScroll(child: View, target: View, axes: Int, type: Int): Boolean =
            axes and (ViewCompat.SCROLL_AXIS_HORIZONTAL or ViewCompat.SCROLL_AXIS_VERTICAL) != 0

        override fun onNestedScrollAccepted(child: View, target: View, axes: Int, type: Int) {
            helper.onNestedScrollAccepted(child, target, axes, type)
        }

        override fun onStopNestedScroll(target: View, type: Int) = helper.onStopNestedScroll(target, type)

        override fun onNestedScroll(target: View, dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int, type: Int) {
            scrolls += NestedScroll(type, dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed)
        }

        override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray, type: Int) = Unit

        override fun onStartNestedScroll(child: View, target: View, axes: Int): Boolean =
            onStartNestedScroll(child, target, axes, ViewCompat.TYPE_TOUCH)

        override fun onNestedScrollAccepted(child: View, target: View, axes: Int) =
            onNestedScrollAccepted(child, target, axes, ViewCompat.TYPE_TOUCH)

        override fun onStopNestedScroll(target: View) = onStopNestedScroll(target, ViewCompat.TYPE_TOUCH)

        override fun onNestedScroll(target: View, dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int) =
            onNestedScroll(target, dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, ViewCompat.TYPE_TOUCH)

        override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray) =
            onNestedPreScroll(target, dx, dy, consumed, ViewCompat.TYPE_TOUCH)

        override fun onNestedPreFling(target: View, velocityX: Float, velocityY: Float): Boolean {
            preFlingVelocities += NestedVelocity(velocityX, velocityY)
            return blockFling
        }

        override fun onNestedFling(target: View, velocityX: Float, velocityY: Float, consumed: Boolean): Boolean {
            flings += NestedFling(velocityX, velocityY, consumed)
            return false
        }

        override fun getNestedScrollAxes(): Int = helper.nestedScrollAxes
    }

    private fun View.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun forwardScrollSign(direction: Int): Int = if (direction == View.LAYOUT_DIRECTION_RTL) -1 else 1

    private companion object {
        val directions = intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)
    }
}
