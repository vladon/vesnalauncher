package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WorkspaceGestureCatalogTest {
    private data class Pointer(val id: Int, val x: Float, val y: Float)

    private class Fixture(context: Context) {
        private val density = context.resources.displayMetrics.density
        private val base = SystemClock.uptimeMillis()
        val gestures = mutableListOf<GestureId>()
        var swipeUp = 0
        val pages = mutableListOf<Boolean>()
        var feed = 0
        val view = WorkspaceView(context).apply {
            measure(
                View.MeasureSpec.makeMeasureSpec((600 * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((900 * density).toInt(), View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, measuredWidth, measuredHeight)
            onGesture = { gestures.add(it) }
            onSwipeUp = { swipeUp++ }
            onSwipePage = { pages.add(it) }
            onOpenFeed = { feed++ }
        }

        fun send(down: Long, time: Long, action: Int, vararg points: Pointer) {
            val properties = points.map { point ->
                MotionEvent.PointerProperties().apply { id = point.id; toolType = MotionEvent.TOOL_TYPE_FINGER }
            }.toTypedArray()
            val coordinates = points.map { point ->
                MotionEvent.PointerCoords().apply {
                    x = point.x * density
                    y = point.y * density
                    pressure = 1f
                    size = 1f
                }
            }.toTypedArray()
            val event = MotionEvent.obtain(
                base + down, base + time, action, points.size, properties, coordinates,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            try { view.dispatchTouchEvent(event) } finally { event.recycle() }
        }

        fun tapThenMove(endY: Float, lastAction: Int = MotionEvent.ACTION_UP) {
            val start = Pointer(0, 300f, 450f)
            send(0, 0, MotionEvent.ACTION_DOWN, start)
            send(0, 30, MotionEvent.ACTION_UP, start)
            send(100, 100, MotionEvent.ACTION_DOWN, start)
            if (endY != start.y) send(100, 120, MotionEvent.ACTION_MOVE, Pointer(0, 300f, endY))
            send(100, 140, lastAction, Pointer(0, 300f, endY))
        }

        fun twoFingers(first: Pointer, second: Pointer, endFirst: Pointer, endSecond: Pointer, cancel: Boolean = false) {
            send(0, 0, MotionEvent.ACTION_DOWN, first)
            send(0, 20, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
            send(0, 80, MotionEvent.ACTION_MOVE, endFirst, endSecond)
            if (cancel) {
                send(0, 100, MotionEvent.ACTION_CANCEL, endFirst, endSecond)
            } else {
                send(0, 100, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), endFirst, endSecond)
                send(0, 120, MotionEvent.ACTION_UP, endFirst)
            }
        }
    }

    private fun onMain(block: (Context) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { block(instrumentation.targetContext) }
    }

    @Test
    fun ordinaryUpAndDownSwipesRetainSlowAndFastBehavior() = onMain { context ->
        val slowUp = Fixture(context)
        slowUp.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 700f))
        slowUp.send(0, 500, MotionEvent.ACTION_MOVE, Pointer(0, 300f, 450f))
        slowUp.send(0, 800, MotionEvent.ACTION_UP, Pointer(0, 300f, 300f))
        assertEquals(1, slowUp.swipeUp)
        assertTrue(slowUp.gestures.isEmpty())

        val fastUp = Fixture(context)
        fastUp.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 500f))
        fastUp.send(0, 10, MotionEvent.ACTION_MOVE, Pointer(0, 300f, 460f))
        fastUp.send(0, 20, MotionEvent.ACTION_UP, Pointer(0, 300f, 420f))
        assertEquals(1, fastUp.swipeUp)

        val down = Fixture(context)
        down.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 200f))
        down.send(0, 400, MotionEvent.ACTION_MOVE, Pointer(0, 300f, 400f))
        down.send(0, 800, MotionEvent.ACTION_UP, Pointer(0, 300f, 600f))
        assertEquals(listOf(GestureId.SWIPE_DOWN), down.gestures)

        val tap = Fixture(context)
        tap.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 450f))
        tap.send(0, 20, MotionEvent.ACTION_UP, Pointer(0, 300f, 450f))
        assertTrue(tap.gestures.isEmpty())
        assertEquals(0, tap.swipeUp)
    }

    @Test
    fun detectsBothTwoFingerSwipesPinchesAndRotations() = onMain { context ->
        val first = Pointer(0, 200f, 450f)
        val second = Pointer(1, 400f, 450f)
        val cases = listOf(
            Triple(GestureId.TWO_FINGER_SWIPE_UP, Pointer(0, 200f, 320f), Pointer(1, 400f, 320f)),
            Triple(GestureId.TWO_FINGER_SWIPE_DOWN, Pointer(0, 200f, 580f), Pointer(1, 400f, 580f)),
            Triple(GestureId.PINCH_IN, Pointer(0, 250f, 450f), Pointer(1, 350f, 450f)),
            Triple(GestureId.PINCH_OUT, Pointer(0, 100f, 450f), Pointer(1, 500f, 450f)),
            Triple(GestureId.TWO_FINGER_ROTATE_CLOCKWISE, Pointer(0, 300f, 350f), Pointer(1, 300f, 550f)),
            Triple(GestureId.TWO_FINGER_ROTATE_COUNTERCLOCKWISE, Pointer(0, 300f, 550f), Pointer(1, 300f, 350f)),
        )
        for ((expected, endFirst, endSecond) in cases) {
            val fixture = Fixture(context)
            fixture.twoFingers(first, second, endFirst, endSecond)
            assertEquals(expected.name, listOf(expected), fixture.gestures)
            assertEquals(0, fixture.swipeUp)
            assertTrue(fixture.pages.isEmpty())
        }
    }

    @Test
    fun detectsDoubleTapAndBothDoubleTapSwipesWithoutOrdinarySwipe() = onMain { context ->
        for ((endY, gesture) in listOf(
            450f to GestureId.DOUBLE_TAP,
            350f to GestureId.DOUBLE_TAP_SWIPE_UP,
            550f to GestureId.DOUBLE_TAP_SWIPE_DOWN,
        )) {
            val fixture = Fixture(context)
            fixture.tapThenMove(endY)
            assertEquals(listOf(gesture), fixture.gestures)
            assertEquals(0, fixture.swipeUp)
        }
        val fallback = Fixture(context)
        fallback.view.isGestureAssigned = { it == GestureId.DOUBLE_TAP }
        fallback.tapThenMove(50f)
        assertTrue(fallback.gestures.isEmpty())
        assertEquals(1, fallback.swipeUp)
    }

    @Test
    fun horizontalBindingsYieldToFeedAndUnassignedPaging() = onMain { context ->
        fun swipe(fixture: Fixture, startX: Float, endX: Float) {
            fixture.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, startX, 450f))
            fixture.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, endX, 450f))
            fixture.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, endX, 450f))
        }
        for ((end, expected) in listOf(150f to GestureId.SWIPE_LEFT, 450f to GestureId.SWIPE_RIGHT)) {
            val fixture = Fixture(context)
            fixture.view.isGestureAssigned = { it == expected }
            swipe(fixture, 300f, end)
            assertEquals(listOf(expected), fixture.gestures)
            assertTrue(fixture.pages.isEmpty())
        }
        val paging = Fixture(context)
        paging.view.isGestureAssigned = { false }
        swipe(paging, 300f, 150f)
        assertEquals(listOf(true), paging.pages)
        assertTrue(paging.gestures.isEmpty())
        val rtl = Fixture(context)
        rtl.view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        rtl.view.isGestureAssigned = { false }
        swipe(rtl, 300f, 450f)
        assertEquals(listOf(true), rtl.pages)
        val rtlAssigned = Fixture(context)
        rtlAssigned.view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        rtlAssigned.view.isGestureAssigned = { it == GestureId.SWIPE_LEFT }
        swipe(rtlAssigned, 300f, 150f)
        assertEquals(listOf(GestureId.SWIPE_LEFT), rtlAssigned.gestures)
        assertTrue(rtlAssigned.pages.isEmpty())

        val reversed = Fixture(context)
        reversed.view.isGestureAssigned = { it == GestureId.SWIPE_LEFT }
        reversed.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 450f))
        reversed.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, 220f, 450f))
        reversed.send(0, 60, MotionEvent.ACTION_UP, Pointer(0, 450f, 450f))
        assertTrue(reversed.gestures.isEmpty())
        assertEquals(listOf(false), reversed.pages)

        val feed = Fixture(context)
        feed.view.canOpenFeed = { true }
        swipe(feed, 20f, 180f)
        assertEquals(1, feed.feed)
        assertTrue(feed.gestures.isEmpty())

        val rtlFeed = Fixture(context)
        rtlFeed.view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        rtlFeed.view.canOpenFeed = { true }
        swipe(rtlFeed, 580f, 420f)
        assertEquals(1, rtlFeed.feed)
        assertTrue(rtlFeed.gestures.isEmpty())
    }

    @Test
    fun firstPageAndEdgeFeedGesturesRespectDirectionBindingsAndCancellation() = onMain { context ->
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val rtl = direction == View.LAYOUT_DIRECTION_RTL
            fun swipe(fixture: Fixture, fromEdge: Boolean, forward: Boolean = false) {
                val startX = if (fromEdge) { if (rtl) 580f else 20f } else 300f
                val delta = if (rtl) -150f else 150f
                val endX = startX + if (forward) -delta else delta
                fixture.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, startX, 450f))
                fixture.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, endX, 450f))
                fixture.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, endX, 450f))
            }
            for (firstEnabled in listOf(false, true)) {
                for (edgeEnabled in listOf(false, true)) {
                    for (onFirst in listOf(false, true)) {
                        for (fromEdge in listOf(false, true)) {
                            val fixture = Fixture(context)
                            fixture.view.layoutDirection = direction
                            fixture.view.canOpenFeed = { edgeEnabled }
                            fixture.view.canOpenFeedBeforeFirstPage = { firstEnabled && onFirst }
                            fixture.view.isGestureAssigned = { false }
                            swipe(fixture, fromEdge)
                            val opensFeed = (onFirst && firstEnabled) || (fromEdge && edgeEnabled)
                            assertEquals(if (opensFeed) 1 else 0, fixture.feed)
                            assertEquals(if (opensFeed) emptyList<Boolean>() else listOf(false), fixture.pages)
                            assertTrue(fixture.gestures.isEmpty())

                            val forward = Fixture(context)
                            forward.view.layoutDirection = direction
                            forward.view.canOpenFeed = { edgeEnabled }
                            forward.view.canOpenFeedBeforeFirstPage = { firstEnabled && onFirst }
                            forward.view.isGestureAssigned = { false }
                            swipe(forward, fromEdge, forward = true)
                            assertEquals(0, forward.feed)
                        }
                    }
                }
            }
            val forwardPage = Fixture(context)
            forwardPage.view.layoutDirection = direction
            forwardPage.view.canOpenFeedBeforeFirstPage = { true }
            forwardPage.view.isGestureAssigned = { false }
            val forwardEndX = if (rtl) 450f else 150f
            forwardPage.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 450f))
            forwardPage.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, if (rtl) 150f else 450f, 450f))
            forwardPage.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, forwardEndX, 450f))
            assertEquals(0, forwardPage.feed)
            assertEquals(listOf(true), forwardPage.pages)

            val previousGesture = if (rtl) GestureId.SWIPE_LEFT else GestureId.SWIPE_RIGHT
            val assigned = Fixture(context)
            assigned.view.layoutDirection = direction
            assigned.view.canOpenFeedBeforeFirstPage = { true }
            assigned.view.isGestureAssigned = { it == previousGesture }
            swipe(assigned, false)
            assertEquals(listOf(previousGesture), assigned.gestures)
            assertEquals(0, assigned.feed)
            assertTrue(assigned.pages.isEmpty())

            val edge = Fixture(context)
            edge.view.layoutDirection = direction
            edge.view.canOpenFeed = { true }
            edge.view.canOpenFeedBeforeFirstPage = { true }
            edge.view.isGestureAssigned = { it == previousGesture }
            swipe(edge, true)
            assertEquals(1, edge.feed)
            assertTrue(edge.gestures.isEmpty())
            assertTrue(edge.pages.isEmpty())

            val startX = if (rtl) 580f else 20f
            val endX = if (rtl) 430f else 170f
            fun claimingFixture(): Fixture = Fixture(context).also {
                it.view.layoutDirection = direction
                it.view.canOpenFeed = { true }
                it.view.isGestureAssigned = { false }
                it.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, startX, 450f))
                it.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, endX, 450f))
            }
            val cancelled = claimingFixture()
            cancelled.send(0, 100, MotionEvent.ACTION_CANCEL, Pointer(0, endX, 450f))
            assertEquals(0, cancelled.feed)

            val verticalScroll = claimingFixture()
            verticalScroll.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, endX, 750f))
            assertEquals(0, verticalScroll.feed)

            val interrupted = claimingFixture()
            interrupted.send(0, 80, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                Pointer(0, endX, 450f), Pointer(1, 300f, 450f))
            interrupted.send(0, 100, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                Pointer(0, endX, 450f), Pointer(1, 300f, 450f))
            interrupted.send(0, 120, MotionEvent.ACTION_UP, Pointer(0, endX, 450f))
            assertEquals(0, interrupted.feed)

            val disabled = claimingFixture()
            disabled.view.canOpenFeed = { false }
            disabled.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, endX, 450f))
            assertEquals(0, disabled.feed)

            val firstPageDisabled = Fixture(context)
            firstPageDisabled.view.layoutDirection = direction
            firstPageDisabled.view.canOpenFeedBeforeFirstPage = { true }
            firstPageDisabled.view.isGestureAssigned = { false }
            val interiorEndX = if (rtl) 150f else 450f
            firstPageDisabled.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 450f))
            firstPageDisabled.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, interiorEndX, 450f))
            firstPageDisabled.view.canOpenFeedBeforeFirstPage = { false }
            firstPageDisabled.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, interiorEndX, 450f))
            assertEquals(0, firstPageDisabled.feed)
        }
    }

    @Test
    fun reversingAnUnassignedPageSwipeToAnAssignedGestureAbandonsThePreview() = onMain { context ->
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val rtl = direction == View.LAYOUT_DIRECTION_RTL
            val assigned = if (rtl) GestureId.SWIPE_LEFT else GestureId.SWIPE_RIGHT
            val fixture = Fixture(context)
            fixture.view.layoutDirection = direction
            fixture.view.canOpenFeedBeforeFirstPage = { true }
            fixture.view.isGestureAssigned = { it == assigned }
            var previews = 0
            var abandoned = 0
            fixture.view.onPageDrag = { previews++ }
            fixture.view.onPageDragAbandoned = { abandoned++ }
            val forwardX = if (rtl) 450f else 150f
            val previousX = if (rtl) 150f else 450f
            fixture.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 450f))
            fixture.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, forwardX, 450f))
            fixture.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, previousX, 450f))
            fixture.send(0, 90, MotionEvent.ACTION_UP, Pointer(0, previousX, 450f))
            assertTrue(previews > 0)
            assertEquals(1, abandoned)
            assertEquals(listOf(assigned), fixture.gestures)
            assertEquals(0, fixture.feed)
            assertTrue(fixture.pages.isEmpty())

            val reversedOnUp = Fixture(context)
            reversedOnUp.view.layoutDirection = direction
            reversedOnUp.view.canOpenFeedBeforeFirstPage = { true }
            reversedOnUp.view.isGestureAssigned = { it == assigned }
            var abandonedOnUp = 0
            reversedOnUp.view.onPageDragAbandoned = { abandonedOnUp++ }
            reversedOnUp.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 450f))
            reversedOnUp.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, forwardX, 450f))
            reversedOnUp.send(0, 60, MotionEvent.ACTION_UP, Pointer(0, previousX, 450f))
            assertEquals(1, abandonedOnUp)
            assertEquals(listOf(assigned), reversedOnUp.gestures)
            assertEquals(0, reversedOnUp.feed)
        }
    }

    @Test
    fun feedSwipeDoesNotCancelATentativeWidgetLongPress() = onMain { context ->
        val density = context.resources.displayMetrics.density
        val displacement = ViewConfiguration.get(context).scaledTouchSlop / density + 1f
        assertTrue(displacement < 56f)
        fun widgetFixture(events: MutableList<Int>): Pair<Fixture, WidgetCellView> {
            val fixture = Fixture(context)
            val widget = WidgetCellView(context).apply {
                setOnTouchListener { _, event -> events.add(event.actionMasked); true }
            }
            fixture.view.addView(widget)
            widget.layout(0, 0, fixture.view.width, fixture.view.height)
            fixture.view.canOpenFeedBeforeFirstPage = { true }
            fixture.view.isGestureAssigned = { false }
            return fixture to widget
        }
        val heldEvents = mutableListOf<Int>()
        val (held, widget) = widgetFixture(heldEvents)
        var longPresses = 0
        widget.setOnLongClickListener { longPresses++; true }
        held.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 200f, 450f))
        held.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, 200f + displacement, 450f))
        assertFalse(heldEvents.contains(MotionEvent.ACTION_CANCEL))
        assertEquals(0, held.feed)
        assertTrue(widget.performLongClick())
        assertEquals(1, longPresses)
        held.send(0, 200, MotionEvent.ACTION_CANCEL, Pointer(0, 200f + displacement, 450f))

        val swipeEvents = mutableListOf<Int>()
        val (swipe, _) = widgetFixture(swipeEvents)
        swipe.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 200f, 450f))
        swipe.send(0, 150, MotionEvent.ACTION_MOVE, Pointer(0, 200f + displacement, 450f))
        swipe.send(0, 180, MotionEvent.ACTION_MOVE, Pointer(0, 350f, 450f))
        swipe.send(0, 200, MotionEvent.ACTION_UP, Pointer(0, 350f, 450f))
        assertTrue(swipeEvents.contains(MotionEvent.ACTION_CANCEL))
        assertEquals(1, swipe.feed)
    }

    @Test
    fun cancellationThirdPointersAndPageInterruptionNeverDispatch() = onMain { context ->
        val first = Pointer(0, 200f, 450f)
        val second = Pointer(1, 400f, 450f)
        val cancelled = Fixture(context)
        cancelled.twoFingers(first, second, Pointer(0, 250f, 450f), Pointer(1, 350f, 450f), cancel = true)
        assertTrue(cancelled.gestures.isEmpty())
        val afterLift = Fixture(context)
        afterLift.send(0, 0, MotionEvent.ACTION_DOWN, first)
        afterLift.send(0, 20, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        afterLift.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, 250f, 450f), Pointer(1, 350f, 450f))
        afterLift.send(0, 80, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), Pointer(0, 250f, 450f), Pointer(1, 350f, 450f))
        afterLift.send(0, 100, MotionEvent.ACTION_CANCEL, Pointer(0, 250f, 450f))
        assertTrue(afterLift.gestures.isEmpty())
        val horizontal = Fixture(context)
        horizontal.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 300f, 450f))
        horizontal.send(0, 50, MotionEvent.ACTION_MOVE, Pointer(0, 150f, 450f))
        horizontal.send(0, 80, MotionEvent.ACTION_CANCEL, Pointer(0, 150f, 450f))
        assertTrue(horizontal.gestures.isEmpty())
        assertTrue(horizontal.pages.isEmpty())
        val double = Fixture(context)
        double.tapThenMove(350f, MotionEvent.ACTION_CANCEL)
        assertTrue(double.gestures.isEmpty())
        assertEquals(0, double.swipeUp)
        val third = Fixture(context)
        third.send(0, 0, MotionEvent.ACTION_DOWN, first)
        third.send(0, 20, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        val extra = Pointer(2, 300f, 550f)
        third.send(0, 30, MotionEvent.ACTION_POINTER_DOWN or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second, extra)
        third.send(0, 50, MotionEvent.ACTION_POINTER_UP or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second, extra)
        third.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, 250f, 450f), Pointer(1, 350f, 450f))
        third.send(0, 80, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), Pointer(0, 250f, 450f), Pointer(1, 350f, 450f))
        third.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, 250f, 450f))
        assertTrue(third.gestures.isEmpty())
        val page = Fixture(context)
        page.view.isGestureAssigned = { false }
        page.send(0, 0, MotionEvent.ACTION_DOWN, first)
        page.send(0, 20, MotionEvent.ACTION_MOVE, Pointer(0, 100f, 450f))
        page.send(0, 30, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), Pointer(0, 100f, 450f), second)
        page.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, 100f, 300f), Pointer(1, 400f, 300f))
        page.send(0, 80, MotionEvent.ACTION_UP, Pointer(0, 100f, 300f))
        assertTrue(page.gestures.isEmpty())
        assertTrue(page.pages.isEmpty())
    }

    @Test
    fun stationaryFingerDoesNotBecomeTwoFingerSwipeAndPointerIdsSurviveReordering() = onMain { context ->
        val fixture = Fixture(context)
        val first = Pointer(0, 200f, 450f)
        val second = Pointer(1, 400f, 450f)
        fixture.send(0, 0, MotionEvent.ACTION_DOWN, first)
        fixture.send(0, 20, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, second)
        val moved = Pointer(1, 400f, 300f)
        fixture.send(0, 60, MotionEvent.ACTION_MOVE, moved, first)
        fixture.send(0, 80, MotionEvent.ACTION_POINTER_UP, moved, first)
        fixture.send(0, 100, MotionEvent.ACTION_UP, first)
        assertFalse(fixture.gestures.contains(GestureId.TWO_FINGER_SWIPE_UP))
        assertEquals(1, fixture.gestures.size)
    }

    @Test
    fun sparseLandscapeLargeIconLeavesTheNextRowAvailableForEmptyGestures() = onMain { context ->
        val configuration = Configuration(context.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
            fontScale = 1f
        }
        val landscape = context.createConfigurationContext(configuration)
        val density = landscape.resources.displayMetrics.density
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val fixture = Fixture(landscape)
            val workspace = fixture.view
            workspace.layoutDirection = direction
            val app = LauncherApp(AppKey("fixture.app", "fixture.app.Main"), "Fixture")
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(app, pinId = 1)))
            fun layoutWorkspace() {
                workspace.measure(
                    View.MeasureSpec.makeMeasureSpec((700 * density).roundToInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((360 * density).roundToInt(), View.MeasureSpec.EXACTLY),
                )
                workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)
            }
            layoutWorkspace()
            val tile = requireNotNull(workspace.findChildForCell(0))
            fun descendants(view: View): List<View> = listOf(view) +
                if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
            val artwork = descendants(tile).filterIsInstance<android.widget.ImageView>().first { it.visibility == View.VISIBLE }
            val label = descendants(tile).filterIsInstance<android.widget.TextView>().first { it.visibility == View.VISIBLE }
            assertEquals((43.5f * density).roundToInt(), artwork.width)
            assertEquals((43.5f * density).roundToInt(), artwork.height)
            assertTrue(tile.height >= (48 * density).roundToInt())

            workspace.iconScale = 2f
            layoutWorkspace()
            val rowHeight = (workspace.height - 2 * (8 * density).toInt()) / GridCanvas.DEFAULT.rows
            assertEquals(tile.top + rowHeight, tile.bottom)
            assertEquals(artwork.width, artwork.height)
            fun bounds(view: View): android.graphics.Rect = android.graphics.Rect(0, 0, view.width, view.height).also {
                (tile as android.view.ViewGroup).offsetDescendantRectToMyCoords(view, it)
            }
            val artBounds = bounds(artwork)
            val labelBounds = bounds(label)
            val tileBounds = android.graphics.Rect(0, 0, tile.width, tile.height)
            assertTrue(tileBounds.contains(artBounds))
            assertTrue(tileBounds.contains(labelBounds))
            assertTrue(labelBounds.top >= artBounds.bottom)

            var downs = 0
            tile.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) downs++
                false
            }
            val x = (tile.left + tile.right) / (2f * density)
            val emptyY = (tile.top + rowHeight + 4 * density) / density
            val empty = Pointer(0, x, emptyY)
            fixture.send(0, 0, MotionEvent.ACTION_DOWN, empty)
            fixture.send(0, 30, MotionEvent.ACTION_UP, empty)
            fixture.send(100, 100, MotionEvent.ACTION_DOWN, empty)
            fixture.send(100, 140, MotionEvent.ACTION_UP, empty)
            assertEquals(0, downs)
            assertEquals(listOf(GestureId.DOUBLE_TAP), fixture.gestures)
            val center = Pointer(0, x, (tile.top + tile.bottom) / (2f * density))
            fixture.send(500, 500, MotionEvent.ACTION_DOWN, center)
            fixture.send(500, 530, MotionEvent.ACTION_UP, center)
            assertEquals(1, downs)
        }
    }

    @Test
    fun iconAndFolderBindingsWinTheirOwnStreamsWithoutDuplicateGlobalActions() = onMain { context ->
        val density = context.resources.displayMetrics.density
        fun place(fixture: Fixture, content: CellContent): Pair<Float, Float> {
            fixture.view.bind(GridCanvas.DEFAULT, mapOf(0 to content))
            fixture.view.measure(
                View.MeasureSpec.makeMeasureSpec((600 * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((900 * density).toInt(), View.MeasureSpec.EXACTLY),
            )
            fixture.view.layout(0, 0, (600 * density).toInt(), (900 * density).toInt())
            val child = requireNotNull(fixture.view.findChildForCell(0))
            return (child.left + child.right) / (2f * density) to (child.top + child.bottom) / (2f * density)
        }

        val icon = Fixture(context)
        val app = LauncherApp(AppKey("fixture.app", "fixture.app.Main"), "Fixture")
        val (iconX, iconY) = place(icon, CellContent.App(app, pinId = 1, swipeTarget = app.key))
        var iconSwipes = 0
        var iconClicks = 0
        icon.view.onAppSwipeUp = { _, _ -> iconSwipes++ }
        icon.view.onAppClick = { iconClicks++ }
        icon.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, iconX, iconY))
        icon.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, iconX, iconY - 48f))
        icon.send(0, 60, MotionEvent.ACTION_UP, Pointer(0, iconX, iconY - 48f))
        assertEquals(1, iconSwipes)
        assertEquals(0, iconClicks)
        assertEquals(0, icon.swipeUp)
        assertTrue(icon.gestures.isEmpty())

        val folder = Fixture(context)
        val folderModel = Folder(7, "Tools", 0, swipeDownAction = FolderAction.Global(GestureAction.OPEN_SEARCH))
        val (folderX, folderY) = place(folder, CellContent.FolderCell(folderModel, 2))
        var folderSwipes = 0
        var folderClicks = 0
        folder.view.onFolderSwipe = { _, _, _ -> folderSwipes++ }
        folder.view.onCellClick = { folderClicks++ }
        folder.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, folderX, folderY))
        folder.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, folderX, folderY + 48f))
        folder.send(0, 60, MotionEvent.ACTION_UP, Pointer(0, folderX, folderY + 48f))
        assertEquals(1, folderSwipes)
        assertEquals(0, folderClicks)
        assertTrue(folder.gestures.isEmpty())

        val horizontal = Fixture(context)
        val (x, y) = place(horizontal, CellContent.App(app, pinId = 2))
        var launches = 0
        horizontal.view.onAppClick = { launches++ }
        horizontal.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, x, y))
        horizontal.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, x + 140f, y))
        horizontal.send(0, 60, MotionEvent.ACTION_UP, Pointer(0, x + 140f, y))
        assertEquals(listOf(GestureId.SWIPE_RIGHT), horizontal.gestures)
        assertEquals(0, launches)
        assertTrue(horizontal.pages.isEmpty())

        val pinch = Fixture(context)
        val (pinchX, pinchY) = place(pinch, CellContent.App(app, pinId = 3))
        var pinchLaunches = 0
        pinch.view.onAppClick = { pinchLaunches++ }
        pinch.twoFingers(Pointer(0, pinchX, pinchY), Pointer(1, pinchX + 200f, pinchY),
            Pointer(0, pinchX + 50f, pinchY), Pointer(1, pinchX + 150f, pinchY))
        assertEquals(listOf(GestureId.PINCH_IN), pinch.gestures)
        assertEquals(0, pinchLaunches)

        val drag = Fixture(context)
        val (dragX, dragY) = place(drag, CellContent.App(app, pinId = 4))
        val child = requireNotNull(drag.view.findChildForCell(0))
        var dragStarts = 0
        var cancelled = false
        drag.view.onDragStarted = { _, _, _ -> dragStarts++ }
        drag.view.onDragReleased = { _, _, _, wasCancelled, _, _ -> cancelled = wasCancelled }
        drag.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, dragX, dragY))
        assertTrue(child.performLongClick())
        drag.send(0, 30, MotionEvent.ACTION_MOVE, Pointer(0, dragX + 80f, dragY))
        drag.send(0, 40, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            Pointer(0, dragX + 80f, dragY), Pointer(1, dragX + 160f, dragY))
        drag.send(0, 60, MotionEvent.ACTION_UP, Pointer(0, dragX + 80f, dragY))
        assertEquals(1, dragStarts)
        assertTrue(cancelled)
        assertTrue(drag.gestures.isEmpty())
        assertTrue(drag.pages.isEmpty())
    }

    @Test
    fun rotationAcrossAngleWrapDoesNotCreateAFalseRotation() = onMain { context ->
        val fixture = Fixture(context)
        val first = Pointer(0, 400f, 450f)
        val second = Pointer(1, 200f, 460f)
        fixture.twoFingers(first, second, first, Pointer(1, 200f, 440f))
        assertTrue(fixture.gestures.isEmpty())
    }

    @Test
    fun widgetKeepsItsOwnSingleAndMultiPointerStreams() = onMain { context ->
        val fixture = Fixture(context)
        val widgetEvents = mutableListOf<Int>()
        val widget = WidgetCellView(context).apply {
            setOnTouchListener { _, event -> widgetEvents.add(event.actionMasked); true }
        }
        fixture.view.addView(widget)
        widget.layout(0, 0, fixture.view.width, fixture.view.height)
        fixture.view.canOpenFeed = { true }
        fixture.view.canOpenFeedBeforeFirstPage = { true }
        fixture.view.isGestureAssigned = { false }
        fixture.twoFingers(Pointer(0, 200f, 450f), Pointer(1, 400f, 450f), Pointer(0, 250f, 450f), Pointer(1, 350f, 450f))
        assertTrue(fixture.gestures.isEmpty())
        assertEquals(0, fixture.swipeUp)
        assertTrue(widgetEvents.contains(MotionEvent.ACTION_DOWN))
        assertTrue(widgetEvents.contains(MotionEvent.ACTION_UP))

        fixture.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 200f, 450f))
        fixture.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, 200f, 600f))
        fixture.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, 200f, 600f))
        assertEquals(0, fixture.feed)

        fixture.send(0, 0, MotionEvent.ACTION_DOWN, Pointer(0, 200f, 450f))
        fixture.send(0, 60, MotionEvent.ACTION_MOVE, Pointer(0, 350f, 450f))
        fixture.send(0, 100, MotionEvent.ACTION_UP, Pointer(0, 350f, 450f))
        assertEquals(1, fixture.feed)
    }
}
