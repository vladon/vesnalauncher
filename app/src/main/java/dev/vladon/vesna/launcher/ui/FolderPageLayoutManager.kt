package dev.vladon.vesna.launcher.ui

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Pages folder members in a fixed grid (#133): up to [MAX_PAGE_ROWS] rows that
 * fit the viewport and as many columns as fit the width, one page per viewport
 * width, scrollable horizontally only. Within a page members keep their saved
 * order in row-major reading order, like Nova's horizontal folders.
 *
 * Geometry is pure math over the viewport, so the first layout pass — even one
 * that runs before any members arrive — already sizes every page correctly.
 */
internal class FolderPageLayoutManager(private val density: Float, private val isRtlProvider: () -> Boolean = { false }) : RecyclerView.LayoutManager() {
    internal var folderGridViewLayoutDirection: () -> Int = { -1 }
    /** Adapter positions per full page. */
    var pageItems = 1
        private set

    private var columns = 1
    private var rows = MAX_PAGE_ROWS
    private var offset = 0
    private var isRtl = false
    private var pendingPosition = RecyclerView.NO_POSITION

    override fun generateDefaultLayoutParams(): RecyclerView.LayoutParams =
        RecyclerView.LayoutParams(RecyclerView.LayoutParams.WRAP_CONTENT, RecyclerView.LayoutParams.WRAP_CONTENT)

    override fun canScrollHorizontally(): Boolean = true
    override fun canScrollVertically(): Boolean = false

    override fun scrollHorizontallyBy(dx: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State): Int {
        // RecyclerView negates horizontal deltas under RTL: un-negate so a
        // rightward drag keeps advancing pages from the left (#133 RTL).
        val signed = if (isRtl) -dx else dx
        val consumed = signed.coerceIn(-offset, max(0, scrollRange() - offset))
        if (consumed == 0) return 0
        offset += consumed
        fill(recycler)
        return consumed
    }

    override fun scrollVerticallyBy(dy: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State): Int = 0

    override fun scrollToPosition(position: Int) {
        pendingPosition = position
        requestLayout()
    }

    override fun smoothScrollToPosition(recyclerView: RecyclerView, state: RecyclerView.State, position: Int) {
        scrollToPosition(position)
    }

    private fun scrollRange(): Int = max(0, ceil(itemCount / pageItems.toFloat()).toInt() * width - width)

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        if (itemCount == 0) {
            detachAndScrapAttachedViews(recycler)
            return
        }
        isRtl = isRtlProvider()
        computeGeometry()
        val anchor = pendingPosition.takeIf { it != RecyclerView.NO_POSITION }?.let { (it.coerceIn(0, itemCount - 1) / pageItems) * width } ?: offset
        offset = anchor.coerceIn(0, scrollRange())
        pendingPosition = RecyclerView.NO_POSITION
        detachAndScrapAttachedViews(recycler)
        fill(recycler)
    }

    /** Lays out every member whose page intersects the viewport; scraps the rest. */
    private fun fill(recycler: RecyclerView.Recycler) {
        if (itemCount == 0 || width == 0) return
        val attached = HashMap<Int, View>()
        for (index in 0 until childCount) {
            val child = getChildAt(index) ?: continue
            attached[getPosition(child)] = child
        }
        val visibleStart = offset
        val visibleEnd = offset + width
        val firstPage = max(0, visibleStart / width)
        val lastPage = min((visibleEnd - 1) / width, (itemCount - 1) / pageItems)
        for (page in firstPage..lastPage.coerceAtLeast(firstPage)) {
            val first = page * pageItems
            val last = min(first + pageItems - 1, itemCount - 1)
            for (position in first..last) {
                val within = position - first
                val view = attached.remove(position) ?: recycler.getViewForPosition(position).also { addView(it) }
                measureChild(view, 0, 0)
                // RTL fills each row right-to-left (Nova's folder reading order) and
                // advances pages from the left; LTR is the unchanged layout.
                val left = FolderPaging.cellLeft(page, within, columns, cellWidth, offset, width, isRtl) +
                    (paddingLeft.takeIf { !isRtl } ?: 0)
                val top = paddingTop + (within / columns) * cellHeight
                layoutDecorated(view, left, top, left + cellWidth, top + cellHeight)
            }
        }
        for (index in childCount - 1 downTo 0) {
            val view = getChildAt(index) ?: continue
            val bounds = Rect()
            getDecoratedBoundsWithMargins(view, bounds)
            if (bounds.right <= 0 || bounds.left >= width) detachAndScrapView(view, recycler)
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
        val availableWidth = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        val availableHeight = (height - paddingTop - paddingBottom).coerceAtLeast(1)
        columns = appGridColumnCount(availableWidth, density)
        rows = MAX_PAGE_ROWS
        pageItems = rows * columns
        offset = offset.coerceIn(0, scrollRange())
    }

    private val cellWidth: Int get() = availableWidth() / columns
    private val cellHeight: Int get() = availableHeight() / rows

    private fun availableWidth(): Int = (width - paddingLeft - paddingRight).coerceAtLeast(1)
    private fun availableHeight(): Int = (height - paddingTop - paddingBottom).coerceAtLeast(1)

    /** The first adapter position of the page currently on screen. */
    fun currentPageStart(): Int = (offset / width.coerceAtLeast(1)) * pageItems

    /** Adapter position to settle on for the nearest page, or null when aligned. */
    fun pageSnapTarget(): Int? {
        if (width == 0 || pageItems <= 0) return null
        val page = Math.round(offset.toFloat() / width)
        val lastPage = max(0, ceil(itemCount / pageItems.toFloat()).toInt() - 1)
        val aligned = page.coerceIn(0, lastPage) * width
        if (aligned == offset) return null
        return (aligned / width) * pageItems
    }

    companion object {
        /** Nova's folder windows hold at most a four-row grid per page. */
        const val MAX_PAGE_ROWS = 4
    }
}
