package dev.vladon.vesna.launcher.ui

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.max
import kotlin.math.min

/**
 * Pages folder members in a fixed row-major grid, with one viewport per page on the selected axis.
 *
 * Geometry is pure math over the viewport, so the first layout pass — even one
 * that runs before any members arrive — already sizes every page correctly.
 */
internal class FolderPageLayoutManager(var viewportColumns: Int, var preferredRowHeight: Int) : RecyclerView.LayoutManager() {
    /** Adapter positions per full page. */
    var pageItems = 1
        private set
    var horizontalPaging = true

    private var columns = 1
    private var rows = MAX_PAGE_ROWS
    private var offset = 0
    private var pendingPosition = RecyclerView.NO_POSITION
    private var layoutWidth = 0
    private var layoutHeight = 0
    private var layoutColumns = 1
    private var layoutRowHeight = 0
    private var layoutPageItems = 1
    private var layoutHorizontalPaging = true
    private var layoutDirectionOnLastPass = View.LAYOUT_DIRECTION_LTR
    private var host: RecyclerView? = null
    private val childBounds = Rect()
    private val isRtl: Boolean get() = layoutDirection == View.LAYOUT_DIRECTION_RTL

    override fun generateDefaultLayoutParams(): RecyclerView.LayoutParams =
        RecyclerView.LayoutParams(RecyclerView.LayoutParams.WRAP_CONTENT, RecyclerView.LayoutParams.WRAP_CONTENT)

    override fun canScrollHorizontally(): Boolean = horizontalPaging
    override fun canScrollVertically(): Boolean = !horizontalPaging

    override fun scrollHorizontallyBy(dx: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State): Int =
        if (horizontalPaging) scrollBy(dx, recycler) else 0

    override fun scrollVerticallyBy(dy: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State): Int =
        if (horizontalPaging) 0 else scrollBy(dy, recycler)

    private fun scrollBy(distance: Int, recycler: RecyclerView.Recycler): Int {
        val reversed = horizontalPaging && isRtl
        val consumed = if (reversed) distance.coerceIn(offset - scrollRange(), offset)
            else distance.coerceIn(-offset, scrollRange() - offset)
        if (consumed == 0) return 0
        offset += if (reversed) -consumed else consumed
        if (horizontalPaging) offsetChildrenHorizontal(-consumed) else offsetChildrenVertical(-consumed)
        fill(recycler)
        return consumed
    }

    override fun onAttachedToWindow(view: RecyclerView) {
        super.onAttachedToWindow(view)
        host = view
    }

    override fun onDetachedFromWindow(view: RecyclerView, recycler: RecyclerView.Recycler) {
        super.onDetachedFromWindow(view, recycler)
        host = null
    }

    override fun scrollToPosition(position: Int) {
        pendingPosition = position
        requestLayout()
    }

    override fun smoothScrollToPosition(recyclerView: RecyclerView, state: RecyclerView.State, position: Int) {
        if (pageSize == 0 || itemCount == 0) {
            scrollToPosition(position)
            return
        }
        val distance = distanceToPosition(position)
        if (distance != 0) {
            if (horizontalPaging) recyclerView.smoothScrollBy(distance, 0)
            else recyclerView.smoothScrollBy(0, distance)
        }
    }

    private val pageSize: Int get() = if (horizontalPaging) width else height

    private fun scrollRange(): Int = if (itemCount == 0) 0 else ((itemCount - 1) / pageItems) * pageSize

    private fun physical(logical: Int): Int = if (horizontalPaging && isRtl) -logical else logical

    private fun distanceToPosition(position: Int): Int =
        physical((position.coerceIn(0, itemCount - 1) / pageItems) * pageSize - offset)

    fun flingDistance(velocity: Int): Int {
        if (pageSize == 0 || itemCount == 0 || velocity == 0) return 0
        val forward = if (horizontalPaging && isRtl) velocity < 0 else velocity > 0
        val basePage = offset / pageSize + if (!forward && offset % pageSize != 0) 1 else 0
        val target = FolderPaging.targetPosition(basePage * pageItems, pageItems, forward, itemCount)
        return physical((target / pageItems) * pageSize - offset)
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        if (itemCount == 0) {
            offset = 0
            layoutWidth = 0
            layoutHeight = 0
            detachAndScrapAttachedViews(recycler)
            return
        }
        val focusedPosition = focusedChild?.let(::getPosition)?.takeIf { it != RecyclerView.NO_POSITION }
        computeGeometry()
        val geometryChanged = width != layoutWidth || height != layoutHeight ||
            columns != layoutColumns || preferredRowHeight != layoutRowHeight ||
            pageItems != layoutPageItems || layoutDirection != layoutDirectionOnLastPass ||
            horizontalPaging != layoutHorizontalPaging
        val previousPageSize = if (layoutHorizontalPaging) layoutWidth else layoutHeight
        val anchorPosition = pendingPosition.takeIf { it != RecyclerView.NO_POSITION }
            ?: if (geometryChanged && previousPageSize != 0) {
                focusedPosition ?: ((offset + previousPageSize / 2) / previousPageSize * layoutPageItems)
            } else null
        val anchor = anchorPosition?.let { (it.coerceIn(0, itemCount - 1) / pageItems) * pageSize } ?: offset
        offset = anchor.coerceIn(0, scrollRange())
        layoutWidth = width
        layoutHeight = height
        layoutColumns = columns
        layoutRowHeight = preferredRowHeight
        layoutPageItems = pageItems
        layoutHorizontalPaging = horizontalPaging
        layoutDirectionOnLastPass = layoutDirection
        pendingPosition = RecyclerView.NO_POSITION
        detachAndScrapAttachedViews(recycler)
        fill(recycler)
    }

    /** Lays out every member whose page intersects the viewport; scraps the rest. */
    private fun fill(recycler: RecyclerView.Recycler) {
        if (itemCount == 0 || width == 0 || height == 0) return
        val visibleStart = offset
        val visibleEnd = offset + pageSize
        val firstPage = max(0, visibleStart / pageSize)
        val lastPage = min((visibleEnd - 1) / pageSize, (itemCount - 1) / pageItems)
        for (page in firstPage..lastPage.coerceAtLeast(firstPage)) {
            layoutPage(page, recycler)
        }
        for (index in childCount - 1 downTo 0) {
            val view = getChildAt(index) ?: continue
            getDecoratedBoundsWithMargins(view, childBounds)
            val outside = if (horizontalPaging) childBounds.right <= 0 || childBounds.left >= width
                else childBounds.bottom <= 0 || childBounds.top >= height
            if (outside) detachAndScrapView(view, recycler)
        }
    }

    private fun layoutPage(page: Int, recycler: RecyclerView.Recycler) {
        val first = page * pageItems
        val last = min(first + pageItems - 1, itemCount - 1)
        for (position in first..last) {
            val within = position - first
            val view = findViewByPosition(position) ?: recycler.getViewForPosition(position).also { child ->
                val index = (0 until childCount).firstOrNull { i ->
                    getChildAt(i)?.let { getPosition(it) > position } == true
                }
                if (index == null) addView(child) else addView(child, index)
            }
            measureChild(view, 0, 0)
            val pageOffset = page * pageSize - offset
            val pageTop = if (horizontalPaging) 0 else pageOffset
            val left = if (horizontalPaging) {
                FolderPaging.cellLeft(page, within, columns, cellWidth, offset, width, isRtl) +
                    if (isRtl) -paddingRight else paddingLeft
            } else if (isRtl) width - paddingRight - (within % columns + 1) * cellWidth
            else paddingLeft + (within % columns) * cellWidth
            val top = pageTop + paddingTop + (within / columns) * cellHeight
            layoutDecorated(view, left, top, left + cellWidth, top + cellHeight)
        }
    }

    /** Folder tiles are always exactly one cell: labels ellipsize, artwork scales (#133). */
    override fun measureChild(child: View, widthUsed: Int, heightUsed: Int) {
        child.measure(
            View.MeasureSpec.makeMeasureSpec(cellWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(cellHeight, View.MeasureSpec.EXACTLY),
        )
    }

    private fun computeGeometry() {
        val availableHeight = (height - paddingTop - paddingBottom).coerceAtLeast(1)
        columns = viewportColumns
        rows = (availableHeight / preferredRowHeight).coerceIn(1, MAX_PAGE_ROWS)
        pageItems = rows * columns
    }

    private val cellWidth: Int get() = availableWidth() / columns
    private val cellHeight: Int get() = availableHeight() / rows

    private fun availableWidth(): Int = (width - paddingLeft - paddingRight).coerceAtLeast(1)
    private fun availableHeight(): Int = (height - paddingTop - paddingBottom).coerceAtLeast(1)

    /** The first adapter position of the page currently on screen. */
    fun currentPageStart(): Int = (offset / pageSize.coerceAtLeast(1)) * pageItems

    /** Adapter position to settle on for the nearest page, or null when aligned. */
    fun pageSnapTarget(): Int? {
        if (pageSize == 0 || pageItems <= 0) return null
        val page = Math.round(offset.toFloat() / pageSize)
        val lastPage = if (itemCount == 0) 0 else (itemCount - 1) / pageItems
        val aligned = page.coerceIn(0, lastPage) * pageSize
        if (aligned == offset) return null
        return (aligned / pageSize) * pageItems
    }

    override fun computeHorizontalScrollExtent(state: RecyclerView.State): Int = if (horizontalPaging) width else 0
    override fun computeHorizontalScrollRange(state: RecyclerView.State): Int = if (horizontalPaging) width + scrollRange() else 0
    override fun computeHorizontalScrollOffset(state: RecyclerView.State): Int =
        if (!horizontalPaging) 0 else if (isRtl) scrollRange() - offset else offset

    override fun computeVerticalScrollExtent(state: RecyclerView.State): Int = if (horizontalPaging) 0 else height
    override fun computeVerticalScrollRange(state: RecyclerView.State): Int = if (horizontalPaging) 0 else height + scrollRange()
    override fun computeVerticalScrollOffset(state: RecyclerView.State): Int = if (horizontalPaging) 0 else offset

    override fun onFocusSearchFailed(
        focused: View, direction: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State
    ): View? {
        val item = findContainingItemView(focused) ?: return null
        val position = getPosition(item)
        if (position !in 0 until itemCount) return null
        val page = position / pageItems
        val target: Int
        val targetPage: Int
        when (direction) {
            View.FOCUS_FORWARD, View.FOCUS_BACKWARD -> {
                target = position + if (direction == View.FOCUS_FORWARD) 1 else -1
                if (target !in 0 until itemCount) return null
                targetPage = target / pageItems
                if (targetPage == page) return null
            }
            View.FOCUS_LEFT, View.FOCUS_RIGHT -> {
                if (!horizontalPaging) return null
                val forward = if (isRtl) direction == View.FOCUS_LEFT else direction == View.FOCUS_RIGHT
                targetPage = page + if (forward) 1 else -1
                if (targetPage < 0 || targetPage > (itemCount - 1) / pageItems) return null
                val pageStart = targetPage * pageItems
                val pageLast = min(pageStart + pageItems - 1, itemCount - 1)
                val row = ((position % pageItems) / columns).coerceAtMost((pageLast - pageStart) / columns)
                val rowStart = pageStart + row * columns
                target = min(if (forward) rowStart else rowStart + columns - 1, pageLast)
            }
            View.FOCUS_UP, View.FOCUS_DOWN -> {
                if (horizontalPaging) return null
                val forward = direction == View.FOCUS_DOWN
                targetPage = page + if (forward) 1 else -1
                if (targetPage < 0 || targetPage > (itemCount - 1) / pageItems) return null
                val pageStart = targetPage * pageItems
                val pageLast = min(pageStart + pageItems - 1, itemCount - 1)
                val row = if (forward) 0 else (pageLast - pageStart) / columns
                target = min(pageStart + row * columns + position % columns, pageLast)
            }
            else -> return null
        }
        layoutPage(targetPage, recycler)
        return findViewByPosition(target)
    }

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView, child: View, rect: Rect, immediate: Boolean, focusedChildVisible: Boolean
    ): Boolean {
        val position = getPosition(child)
        if (position !in 0 until itemCount || pageSize == 0 || (focusedChildVisible && focusedChild !== child)) {
            return super.requestChildRectangleOnScreen(parent, child, rect, immediate, focusedChildVisible)
        }
        val distance = distanceToPosition(position)
        if (distance == 0) return false
        if (horizontalPaging) {
            if (immediate) parent.scrollBy(distance, 0) else parent.smoothScrollBy(distance, 0)
        } else {
            if (immediate) parent.scrollBy(0, distance) else parent.smoothScrollBy(0, distance)
        }
        return true
    }

    override fun getRowCountForAccessibility(recycler: RecyclerView.Recycler, state: RecyclerView.State): Int =
        if (itemCount == 0) 0 else if (horizontalPaging) min(rows, (itemCount + columns - 1) / columns)
        else (itemCount + columns - 1) / columns

    override fun getColumnCountForAccessibility(recycler: RecyclerView.Recycler, state: RecyclerView.State): Int =
        if (itemCount == 0) 0 else if (horizontalPaging) ((itemCount - 1) / pageItems + 1) * columns
        else columns

    override fun onInitializeAccessibilityNodeInfoForItem(
        recycler: RecyclerView.Recycler, state: RecyclerView.State, host: View, info: AccessibilityNodeInfoCompat
    ) {
        super.onInitializeAccessibilityNodeInfoForItem(recycler, state, host, info)
        val position = getPosition(host)
        if (position !in 0 until itemCount) return
        val page = position / pageItems
        val within = position % pageItems
        info.setCollectionItemInfo(AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
            if (horizontalPaging) within / columns else page * rows + within / columns, 1,
            if (horizontalPaging) page * columns + within % columns else within % columns, 1, false, false
        ))
    }

    override fun onInitializeAccessibilityNodeInfo(
        recycler: RecyclerView.Recycler, state: RecyclerView.State, info: AccessibilityNodeInfoCompat
    ) {
        super.onInitializeAccessibilityNodeInfo(recycler, state, info)
        info.setGranularScrollingSupported(false)
        info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
        info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
        info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_LEFT)
        info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_RIGHT)
        info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_UP)
        info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_DOWN)
        if (offset < scrollRange()) info.addAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD)
        if (offset > 0) info.addAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD)
        if (horizontalPaging) {
            if (flingDistance(-1) != 0) info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_LEFT)
            if (flingDistance(1) != 0) info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_RIGHT)
        } else {
            if (flingDistance(-1) != 0) info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_UP)
            if (flingDistance(1) != 0) info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_DOWN)
        }
    }

    override fun performAccessibilityAction(
        recycler: RecyclerView.Recycler, state: RecyclerView.State, action: Int, args: Bundle?
    ): Boolean {
        val velocity = when (action) {
            AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD -> if (horizontalPaging && isRtl) -1 else 1
            AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD -> if (horizontalPaging && isRtl) 1 else -1
            android.R.id.accessibilityActionScrollLeft -> if (horizontalPaging) -1 else return false
            android.R.id.accessibilityActionScrollRight -> if (horizontalPaging) 1 else return false
            android.R.id.accessibilityActionScrollUp -> if (horizontalPaging) return false else -1
            android.R.id.accessibilityActionScrollDown -> if (horizontalPaging) return false else 1
            else -> return super.performAccessibilityAction(recycler, state, action, args)
        }
        val view = host ?: return false
        val distance = flingDistance(velocity)
        if (distance == 0) return false
        if (horizontalPaging) view.smoothScrollBy(distance, 0)
        else view.smoothScrollBy(0, distance)
        return true
    }

    companion object {
        /** Nova's folder windows hold at most a four-row grid per page. */
        const val MAX_PAGE_ROWS = 4
    }
}
