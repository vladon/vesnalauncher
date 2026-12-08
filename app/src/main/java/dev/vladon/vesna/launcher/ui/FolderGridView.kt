package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.workspace.FolderPin
import kotlin.math.abs

/**
 * The member grid of an open folder. Touch works like any grid: taps launch,
 * holds open the item menu, and drags scroll.
 *
 * After touch slop, an armed hold previews ordering within the folder or
 * hands its coordinates to Home after leaving the panel. The grid retains
 * the original touch stream through release or cancellation.
 */
internal class FolderGridView(context: Context, attrs: AttributeSet) : RecyclerView(context, attrs) {

    /** Whether a member hold may become a drag; false keeps it a menu request. */
    var isMemberDragAllowed: () -> Boolean = { false }

    /** Exact item options for a stationary hold, or one under layout lock. */
    var onMemberHoldOptions: ((FolderPin, View) -> Unit)? = null

    var onMemberSwipe: ((FolderPin, Boolean) -> Unit)? = null

    /** A member hold armed a drag session; returning false refuses it. */
    var onMemberDragStarted: ((FolderPin) -> Boolean)? = null

    /** Real drag progress in raw screen coordinates. */
    var onMemberDragMoved: ((Float, Float) -> Unit)? = null

    /** An armed hold ended, including a stationary release that opens the menu. */
    var onMemberDragFinished: ((Float, Float, Boolean) -> Unit)? = null

    /** While true every touch is discarded (a queued drop is resolving). */
    var isMemberInputLocked: () -> Boolean = { false }

    private val pageManager = FolderPageLayoutManager(MAX_APP_GRID_COLUMNS, 1)
    private val dragSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val screenLocation = IntArray(2)
    private val density = resources.displayMetrics.density
    private val targetInset = 6 * density
    private val targetRadius = 12 * density
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(context.vesnaPaletteColor(R.attr.workspace_page_primary), 41)
    }
    private val scrollZone = 24 * density
    private val scrollStep = (6 * density).toInt().coerceAtLeast(1)
    private var reorderTarget: View? = null
    private var reorderScrollDirection = 0
    private val scrollDuringReorder = Runnable {
        val direction = reorderScrollDirection
        reorderScrollDirection = 0
        if (session != null && direction != 0) {
            val horizontal = pageManager.horizontalPaging
            if (if (horizontal) canScrollHorizontally(direction) else canScrollVertically(direction)) {
                if (horizontal) scrollBy(direction * scrollStep, 0) else scrollBy(0, direction * scrollStep)
                onMemberDragMoved?.invoke(lastRawX, lastRawY)
            }
        }
    }

    /** One armed hold. [moved] latches at the first slop crossing. */
    private class Session(val pin: FolderPin, val anchor: View) {
        var moved = false
    }

    private var session: Session? = null
    private var discardStream = false
    private var downX = 0f
    private var downY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var swipeCandidate: FolderPin? = null
    private var swipeClaimed = false
    private var swipeDown = false

    // Both directions use the same grid membership, with one page per viewport.
    private var viewportColumns = MAX_APP_GRID_COLUMNS
    private var preferredRowHeight = 1
    private var suppressPageSnap = false
    private val pageSnapListener = object : OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState != SCROLL_STATE_IDLE || suppressPageSnap) return
            pageManager.pageSnapTarget()?.let(::smoothScrollToPosition)
        }
    }

    private val pageFlingListener = object : OnFlingListener() {
        override fun onFling(velocityX: Int, velocityY: Int): Boolean {
            val horizontal = pageManager.horizontalPaging
            val distance = pageManager.flingDistance(if (horizontal) velocityX else velocityY)
            if (distance == 0) return false
            startNestedScroll(if (horizontal) ViewCompat.SCROLL_AXIS_HORIZONTAL else ViewCompat.SCROLL_AXIS_VERTICAL, ViewCompat.TYPE_NON_TOUCH)
            if (horizontal) smoothScrollBy(distance, 0) else smoothScrollBy(0, distance)
            return true
        }
    }

    init {
        layoutManager = pageManager
        onFlingListener = pageFlingListener
        addOnScrollListener(pageSnapListener)
    }

    /** Changes the scroll axis without replacing the pager or its current members. */
    fun setHorizontalPaging(enabled: Boolean) {
        if (pageManager.horizontalPaging == enabled) return
        clearReorderPreview()
        stopPageScrollForGeometryChange()
        pageManager.horizontalPaging = enabled
        requestLayout()
    }

    override fun focusSearch(focused: View, direction: Int): View? {
        if (direction != View.FOCUS_FORWARD && direction != View.FOCUS_BACKWARD) {
            return super.focusSearch(focused, direction)
        }
        val item = findContainingItemView(focused) ?: return super.focusSearch(focused, direction)
        val position = getChildAdapterPosition(item)
        if (position == NO_POSITION) return super.focusSearch(focused, direction)
        val target = position + if (direction == View.FOCUS_FORWARD) 1 else -1
        if (target !in 0 until (adapter?.itemCount ?: 0)) return super.focusSearch(focused, direction)
        findViewHolderForAdapterPosition(target)?.itemView?.let { return it }
        val result = super.focusSearch(focused, direction)
        return findViewHolderForAdapterPosition(target)?.itemView ?: result
    }

    private fun stopPageScrollForGeometryChange() {
        if (layoutManager !is FolderPageLayoutManager) return
        suppressPageSnap = true
        try {
            stopScroll()
            stopNestedScroll(ViewCompat.TYPE_NON_TOUCH)
        } finally {
            suppressPageSnap = false
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) stopPageScrollForGeometryChange()
    }

    private var lastLayoutDirection = layoutDirection

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        if (lastLayoutDirection != layoutDirection) {
            lastLayoutDirection = layoutDirection
            stopPageScrollForGeometryChange()
        }
    }

    fun setViewport(columns: Int, rowHeight: Int) {
        if (viewportColumns == columns && preferredRowHeight == rowHeight) return
        stopPageScrollForGeometryChange()
        viewportColumns = columns
        preferredRowHeight = rowHeight
        pageManager.apply {
            this.viewportColumns = columns
            this.preferredRowHeight = rowHeight
        }
        requestLayout()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        val pin = swipeCandidate
        if (event.actionMasked == MotionEvent.ACTION_MOVE && session == null && pin != null) {
            val dy = event.y - downY
            if (abs(dy) > dragSlop && abs(dy) > abs(event.x - downX) * 2 &&
                (if (dy > 0) pin.swipeDownTarget else pin.swipeTarget) != null) return false
        }
        return super.onInterceptTouchEvent(event).also { if (it) swipeCandidate = null }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        lastRawX = event.rawX
        lastRawY = event.rawY
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = event.x
            downY = event.y
            discardStream = false
            swipeClaimed = false
            val child = findChildViewUnder(event.x, event.y)
            val position = child?.let { getChildAdapterPosition(it) } ?: NO_POSITION
            swipeCandidate = (adapter as? FolderContentsAdapter)?.currentList?.getOrNull(position)
                ?.takeIf { pin ->
                    pin.app.key.shortcutId == null && pin.app.key.legacyId == null &&
                        (pin.swipeTarget != null || pin.swipeDownTarget != null)
                }
        }
        if (isMemberInputLocked() && !discardStream) {
            if (session != null) {
                cancelMemberDrag()
            } else {
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                discardStream = true
            }
        }
        if (discardStream || isMemberInputLocked()) {
            swipeCandidate = null
            swipeClaimed = false
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                discardStream = false
            }
            return true
        }
        val dx = event.x - downX
        val dy = event.y - downY
        val swipeThreshold = maxOf(dragSlop.toFloat(), 32f * density)
        val candidate = swipeCandidate
        if (!swipeClaimed && session == null && candidate != null &&
            (event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_UP) &&
            abs(dy) >= swipeThreshold && abs(dx) * 2 < abs(dy) &&
            (if (dy > 0) candidate.swipeDownTarget else candidate.swipeTarget) != null) {
            swipeClaimed = true
            swipeDown = dy > 0
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel)
            swipeCandidate = candidate
            cancel.recycle()
        }
        if (swipeClaimed) {
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    val pin = swipeCandidate
                    if (pin != null && (adapter as? FolderContentsAdapter)?.currentList
                            ?.any { it.id == pin.id && it.app.key == pin.app.key && it.swipeTarget == pin.swipeTarget && it.swipeDownTarget == pin.swipeDownTarget } == true &&
                        (if (swipeDown) dy >= swipeThreshold else dy <= -swipeThreshold) &&
                        abs(dx) * 2 < abs(dy)) {
                        onMemberSwipe?.invoke(pin, swipeDown)
                    }
                    swipeCandidate = null
                    swipeClaimed = false
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    swipeCandidate = null
                    swipeClaimed = false
                    if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) discardStream = true
                }
            }
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL ||
            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) swipeCandidate = null
        val active = session ?: return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!active.moved && movedBeyondSlop(event)) active.moved = true
                if (active.moved) onMemberDragMoved?.invoke(event.rawX, event.rawY)
            }
            MotionEvent.ACTION_UP -> endMemberSession(active, cancelled = !active.moved, menu = !active.moved)
            MotionEvent.ACTION_CANCEL -> endMemberSession(active, cancelled = true, menu = false)
            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger can never join a member drag.
                endMemberSession(active, cancelled = true, menu = false)
                discardStream = true
            }
        }
        // The grid owns the captured stream until it ends.
        return true
    }

    /** The tile's hold fired: arm a drag session, or keep the exact menu. */
    fun onMemberHold(pin: FolderPin, anchor: View) {
        if (session != null || discardStream || isMemberInputLocked()) return
        swipeCandidate = null
        if (!isMemberDragAllowed()) {
            onMemberHoldOptions?.invoke(pin, anchor)
            return
        }
        anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // The grid takes the stream over at the hold: deliver a synthetic CANCEL
        // through super so the tile drops its pressed/ripple state and
        // RecyclerView forgets the gesture, then keep ownership until the
        // stream ends.
        val cancel = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        session = Session(pin, anchor)
        if (onMemberDragStarted?.invoke(pin) != true) {
            // The owner refused the session; swallow the rest of the stream.
            session = null
            discardStream = true
        }
    }

    fun previewReorder(rawX: Float, rawY: Float) {
        val source = session?.pin?.id ?: return
        getLocationOnScreen(screenLocation)
        val x = rawX - screenLocation[0]
        val y = rawY - screenLocation[1]
        setReorderTarget(memberViewAt(x, y)?.takeUnless { getChildViewHolder(it).itemId == source })
        setReorderScrollDirection(when {
            x < 0 || x >= width || y < 0 || y >= height -> 0
            pageManager.horizontalPaging && x < scrollZone && canScrollHorizontally(-1) -> -1
            pageManager.horizontalPaging && x >= width - scrollZone && canScrollHorizontally(1) -> 1
            !pageManager.horizontalPaging && y < scrollZone && canScrollVertically(-1) -> -1
            !pageManager.horizontalPaging && y >= height - scrollZone && canScrollVertically(1) -> 1
            else -> 0
        })
    }

    fun reorderTargetAt(rawX: Float, rawY: Float): Long? {
        getLocationOnScreen(screenLocation)
        val tile = memberViewAt(rawX - screenLocation[0], rawY - screenLocation[1]) ?: return null
        return getChildViewHolder(tile).itemId
    }

    fun clearReorderPreview() {
        setReorderTarget(null)
        setReorderScrollDirection(0)
    }

    private fun memberViewAt(x: Float, y: Float): View? {
        if (x < 0 || x >= width || y < 0 || y >= height) return null
        return findChildViewUnder(x, y)?.takeIf { getChildAdapterPosition(it) != NO_POSITION }
    }

    private fun setReorderTarget(tile: View?) {
        if (tile === reorderTarget) return
        reorderTarget = tile
        invalidate()
    }

    private fun setReorderScrollDirection(direction: Int) {
        if (direction == reorderScrollDirection) return
        if (reorderScrollDirection != 0) removeCallbacks(scrollDuringReorder)
        reorderScrollDirection = direction
        if (direction != 0) {
            postOnAnimation(scrollDuringReorder)
        } else {
            pageManager.pageSnapTarget()?.let(::smoothScrollToPosition)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        reorderTarget?.takeIf { it.parent === this }?.let { tile ->
            canvas.drawRoundRect(
                tile.x + targetInset, tile.y + targetInset,
                tile.x + tile.width - targetInset, tile.y + tile.height - targetInset,
                targetRadius, targetRadius, targetPaint,
            )
        }
        super.dispatchDraw(canvas)
    }

    /** Cancels an armed or active member drag; the stream remainder is discarded. */
    fun cancelMemberDrag(): Boolean {
        if (session == null) return false
        session = null
        discardStream = true
        onMemberDragFinished?.invoke(lastRawX, lastRawY, true)
        return true
    }

    /** Clears the session silently; the dialog (and its window) is going away. */
    fun clearMemberDrag() {
        session = null
        swipeCandidate = null
        swipeClaimed = false
        discardStream = false
        clearReorderPreview()
    }

    private fun endMemberSession(active: Session, cancelled: Boolean, menu: Boolean) {
        session = null
        onMemberDragFinished?.invoke(lastRawX, lastRawY, cancelled)
        if (menu) onMemberHoldOptions?.invoke(active.pin, active.anchor)
    }

    private fun movedBeyondSlop(event: MotionEvent): Boolean =
        abs(event.x - downX) > dragSlop || abs(event.y - downY) > dragSlop

    override fun onDetachedFromWindow() {
        clearMemberDrag()
        super.onDetachedFromWindow()
    }
}
