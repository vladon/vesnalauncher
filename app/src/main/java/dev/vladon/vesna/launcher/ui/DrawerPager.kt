package dev.vladon.vesna.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.PageTransition
import kotlin.math.abs

/** Each RecyclerView item is a viewport-sized page of drawer entries. */
internal class DrawerPager(context: Context, attrs: AttributeSet) : RecyclerView(context, attrs) {
    private val pages = PageLayout(context)
    private val snap = PagerSnapHelper()
    private val pageAdapter = PageAdapter()
    private var entries = emptyList<DrawerEntry>()
    private var requestedColumns = MAX_APP_GRID_COLUMNS
    private var requestedRows: Int? = null
    private var columns = requestedColumns
    private var rows = 1
    private var viewportAnchor: Int? = null
    private val capacity get() = columns * rows
    private var infiniteScroll = false
    private var transition = PageTransition.SIMPLE
    private var outgoing: Page? = null
    private val pageCount get() = (entries.size + capacity - 1) / capacity
    // One extra page at either end lets the normal snap gesture cross the seam.
    private val inset get() = if (infiniteScroll && pageCount > 1) 1 else 0

    private fun logicalPage(position: Int): Int = when {
        inset == 0 || position == NO_POSITION -> position
        position == 0 -> pageCount - 1
        position > pageCount -> 0
        else -> position - 1
    }

    fun applyPaging(preferences: DrawerPreferences) {
        val effect = if (!ValueAnimator.areAnimatorsEnabled() ||
            Settings.Secure.getInt(context.contentResolver, "accessibility_remove_animations", 0) == 1
        ) PageTransition.NONE else preferences.pageTransition
        if (transition != effect) {
            transition = effect
            updateEffects(0)
        }
        val loop = preferences.infiniteScroll
        if (infiniteScroll == loop) return
        val anchor = viewportAppPosition()
        val focus = focusedIdentity()
        infiniteScroll = loop
        if (pageCount > 1) reflow(anchor, focus)
    }

    var bindEntry: ((AppIconView, DrawerEntry) -> Unit)? = null
    var labelStyle = DrawerLabelStyle()
        set(value) {
            if (field == value) return
            field = value
            for (index in 0 until childCount) (getChildAt(index) as Page).setLabelStyle(value)
            requestLayout()
        }
    var showAppNames = true
        set(value) {
            if (field == value) return
            field = value
            for (index in 0 until childCount) (getChildAt(index) as Page).showAppNames(value)
        }

    /** Scales artwork; page cells expand when needed to keep it visible. */
    var iconScale = 1f
        set(value) {
            if (field == value) return
            field = value
            for (index in 0 until childCount) (getChildAt(index) as Page).iconScale = value
            requestLayout()
        }

    init {
        layoutManager = pages
        adapter = pageAdapter
        itemAnimator = null
        snap.attachToRecyclerView(this)
    }

    fun setGrid(columns: Int, rows: Int?) {
        if (requestedColumns == columns && requestedRows == rows) return
        requestedColumns = columns
        requestedRows = rows
        requestLayout()
    }

    fun refreshLabelColors(colors: ColorStateList) {
        pageAdapter.notifyItemRangeChanged(0, pageAdapter.itemCount, colors)
    }

    fun clearForProfilePrivacy() {
        swapAdapter(null, true)
        recycledViewPool.clear()
        entries = emptyList()
        viewportAnchor = null
        swapAdapter(pageAdapter, true)
    }

    fun submitEntries(entries: List<DrawerEntry>) {
        if (this.entries === entries) return
        val oldPosition = viewportAppPosition()
        val oldKey = appKeyAt(oldPosition)
        val oldFolderId = folderIdAt(oldPosition)
        this.entries = entries
        pageAdapter.notifyDataSetChanged()
        val anchor = oldKey?.let(::positionOf) ?: oldFolderId?.let(::positionOfFolder) ?: NO_POSITION
        scrollToApp(if (anchor >= 0) anchor else oldPosition)
    }

    fun viewportAppPosition(): Int {
        viewportAnchor?.let { return it }
        val pageView = (snap.findSnapView(pages) ?: pages.findViewByPosition(pages.findFirstVisibleItemPosition())) as? Page
        val pagePosition = logicalPage(pageView?.let(pages::getPosition) ?: NO_POSITION)
        return (pagePosition.coerceAtLeast(0) * capacity + (pageView?.firstVisibleTile() ?: 0)).coerceAtMost(entries.lastIndex.coerceAtLeast(0))
    }

    fun appKeyAt(position: Int): AppKey? = (entries.getOrNull(position) as? DrawerEntry.App)?.app?.key

    fun folderIdAt(position: Int): String? = (entries.getOrNull(position) as? DrawerEntry.Folder)?.id

    fun positionOf(key: AppKey): Int = entries.indexOfFirst { it is DrawerEntry.App && it.app.key == key }

    fun positionOfFolder(id: String): Int = entries.indexOfFirst { it is DrawerEntry.Folder && it.id == id }

    fun identityAt(position: Int): DrawerIdentity? = entries.getOrNull(position)?.identity

    fun positionOf(identity: DrawerIdentity): Int = when (identity) {
        is DrawerIdentity.App -> positionOf(identity.key)
        is DrawerIdentity.Folder -> positionOfFolder(identity.id)
    }

    fun scrollToApp(position: Int) {
        val target = position.coerceIn(0, entries.lastIndex.coerceAtLeast(0))
        viewportAnchor = target
        pages.scrollToPositionWithOffset(target / capacity + inset, 0)
        doOnPreDraw {
            (pages.findViewByPosition(target / capacity + inset) as? Page)?.revealTile(target % capacity)
            viewportAnchor = target
        }
    }

    fun focusedIdentity(): DrawerIdentity? {
        val page = focusedChild as? Page ?: return null
        val pagePosition = logicalPage(getChildAdapterPosition(page))
        val tile = page.findFocus() ?: return null
        val index = page.indexOfTile(tile)
        return if (pagePosition == NO_POSITION || index < 0) null else identityAt(pagePosition * capacity + index)
    }

    fun restoreFocus(identity: DrawerIdentity): Boolean {
        val position = positionOf(identity)
        if (position == NO_POSITION) return false
        if (requestAppFocus(position)) return true
        scrollToApp(position)
        doOnPreDraw {
            if (isShown && !isInTouchMode) requestAppFocus(positionOf(identity))
        }
        return true
    }

    fun refreshNotificationDots() {
        for (pageIndex in 0 until childCount) {
            val page = getChildAt(pageIndex) as Page
            val pagePosition = logicalPage(getChildAdapterPosition(page))
            if (pagePosition == NO_POSITION) continue
            for (index in 0 until page.tileCount) {
                val tile = page.tileAt(index)!!
                when (val entry = entries.getOrNull(pagePosition * capacity + index)) {
                    is DrawerEntry.App -> tile.refreshNotificationBadge(entry.app.key)
                    is DrawerEntry.Folder -> tile.refreshFolderNotificationBadge(entry.pins())
                    else -> Unit
                }
            }
        }
    }

    private fun requestAppFocus(position: Int): Boolean {
        if (position < 0) return false
        val page = pages.findViewByPosition(position / capacity + inset) as? Page ?: return false
        return page.tileAt(position % capacity)?.requestFocus() == true
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val height = MeasureSpec.getSize(heightSpec) - paddingTop - paddingBottom
        if (height > 0) {
            val rowHeight = maxOf(drawerGridMinimumRowHeight(context, labelStyle), drawerGridAccessibleRowHeight(context, labelStyle, iconScale))
            val rowCount = requestedRows ?: (height / rowHeight).coerceAtLeast(1)
            if (rows != rowCount || columns != requestedColumns) {
                val anchor = viewportAppPosition()
                val focus = focusedIdentity()
                rows = rowCount
                columns = requestedColumns
                reflow(anchor, focus)
            }
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    private fun reflow(anchor: Int, focus: DrawerIdentity?) {
        pageAdapter.notifyDataSetChanged()
        scrollToApp(anchor)
        if (focus != null) doOnPreDraw { if (isShown && !isInTouchMode) restoreFocus(focus) }
    }

    // Recenter only after snapping: the same logical page stays visible in both directions.
    private fun recenterEdge() {
        if (inset == 0 || hasPendingAdapterUpdates()) return
        val page = snap.findSnapView(pages) as? Page ?: return
        if (page.left != paddingLeft) return
        val position = getChildAdapterPosition(page)
        if (position != 0 && position != pageCount + 1) return
        val focus = if (page.hasFocus()) focusedIdentity() else null
        val target = logicalPage(position) + inset
        val x = page.scrollX
        val y = page.contentScrollY
        pages.scrollToPositionWithOffset(target, 0)
        doOnPreDraw {
            (pages.findViewByPosition(target) as? Page)?.scrollContentTo(x, y)
            if (focus != null && isShown && !isInTouchMode) restoreFocus(focus)
        }
    }

    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        if (state == SCROLL_STATE_IDLE) recenterEdge()
    }

    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        if (transition != PageTransition.NONE) return super.fling(velocityX, velocityY)
        if (abs(velocityX) >= minFlingVelocity) {
            val target = snap.findTargetSnapPosition(pages, velocityX, 0)
            pages.findViewByPosition(target)?.let { scrollBy(it.left - paddingLeft, 0) }
        }
        return false
    }

    override fun smoothScrollBy(dx: Int, dy: Int) {
        if (transition == PageTransition.NONE) scrollBy(dx, dy) else super.smoothScrollBy(dx, dy)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        updateEffects(0)
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        // Keep the original anchor through reflows until the user actually scrolls again.
        if (dx != 0) viewportAnchor = null
        updateEffects(dx)
        if (dx != 0 && scrollState == SCROLL_STATE_IDLE) recenterEdge()
    }

    private fun updateEffects(dx: Int) {
        val enabled = transition != PageTransition.NONE && transition != PageTransition.SIMPLE
        if (!enabled && outgoing == null) return
        var left: Page? = null
        var right: Page? = null
        for (index in 0 until childCount) {
            val page = getChildAt(index) as Page
            when {
                !enabled || page.right <= paddingLeft || page.left >= width - paddingRight -> page.resetEffect()
                page.left < paddingLeft -> left = page
                page.left > paddingLeft -> right = page
                else -> page.resetEffect()
            }
        }
        if (left == null || right == null) {
            left?.resetEffect()
            right?.resetEffect()
            outgoing = null
            return
        }
        // Reversing a drag must unwind the same effect, not swap the stack halfway through.
        val from = when (outgoing) {
            left -> left
            right -> right
            else -> if (dx < 0) right else left
        }
        val to = if (from === left) right else left
        outgoing = from
        val width = from.width.toFloat()
        val progress = abs(from.left - paddingLeft) / width
        from.hasEffect = true
        to.hasEffect = true
        applyWorkspacePageEffect(transition, progress, if (from === left) -1 else 1, width, from.height / 2f, from, to)
        // Unlike Home's overlaid pages, RecyclerView already moved both children.
        from.translationX -= from.left - paddingLeft
        to.translationX -= to.left - paddingLeft
        from.translationZ = 1f
        to.translationZ = 0f
    }

    private inner class PageLayout(context: Context) : LinearLayoutManager(context, RecyclerView.HORIZONTAL, false) {
        override fun getColumnCountForAccessibility(recycler: RecyclerView.Recycler, state: RecyclerView.State): Int = pageCount

        override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
            super.onInitializeAccessibilityEvent(event)
            event.itemCount = pageCount
            event.fromIndex = logicalPage(event.fromIndex)
            event.toIndex = logicalPage(event.toIndex)
        }

        override fun onInitializeAccessibilityNodeInfoForItem(
            recycler: RecyclerView.Recycler, state: RecyclerView.State, host: View, info: AccessibilityNodeInfoCompat,
        ) {
            super.onInitializeAccessibilityNodeInfoForItem(recycler, state, host, info)
            val page = logicalPage(getPosition(host))
            if (inset != 0 && page >= 0) {
                info.setCollectionItemInfo(AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
                    0, 1, page, 1, false, false,
                ))
            }
        }

        override fun performAccessibilityAction(recycler: RecyclerView.Recycler, state: RecyclerView.State, action: Int, args: Bundle?): Boolean {
            if (inset != 0 && action == android.R.id.accessibilityActionScrollToPosition) {
                val page = args?.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT, -1) ?: -1
                if (page !in 0 until pageCount) return false
                scrollToPositionWithOffset(page + inset, 0)
                return true
            }
            return super.performAccessibilityAction(recycler, state, action, args)
        }
    }

    private inner class PageAdapter : Adapter<PageHolder>() {
        override fun onViewAttachedToWindow(holder: PageHolder) {
            super.onViewAttachedToWindow(holder)
            holder.page.setLabelStyle(labelStyle)
        }

        override fun onViewDetachedFromWindow(holder: PageHolder) {
            holder.page.resetEffect()
            if (outgoing === holder.page) outgoing = null
        }

        override fun getItemCount(): Int = pageCount + 2 * inset

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder =
            PageHolder(Page(parent.context) { viewportAnchor = null }.apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            })

        override fun onBindViewHolder(holder: PageHolder, position: Int, payloads: MutableList<Any>) {
            val colors = payloads.lastOrNull() as? ColorStateList ?: return onBindViewHolder(holder, position)
            val page = holder.page
            for (index in 0 until page.tileCount) {
                (page.tileAt(index)!!).setDrawerLabelColors(colors)
            }
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val logical = logicalPage(position)
            val start = logical * capacity
            val count = minOf(capacity, entries.size - start)
            val page = holder.page
            page.bindPosition(logical)
            page.setGrid(columns, rows)
            while (page.tileCount < count) {
                page.addTile(AppIconView(page.context).apply { useSurfaceLabel(); tag = false })
            }
            for (index in 0 until page.tileCount) {
                var tile = page.tileAt(index)!!
                if (index < count) {
                    val entry = entries[start + index]
                    val isFolder = entry is DrawerEntry.Folder
                    if (tile.tag != isFolder) {
                        page.removeTileAt(index)
                        tile = AppIconView(page.context).apply { useSurfaceLabel(); tag = isFolder }
                        page.addTile(tile, index)
                    }
                    tile.visibility = VISIBLE
                    bindEntry?.invoke(tile, entry)
                } else {
                    tile.visibility = GONE
                }
            }
            page.showAppNames(showAppNames)
            page.iconScale = iconScale
        }
    }

    private class PageHolder(val page: Page) : ViewHolder(page)

    private class Page(context: Context, private val onContentScrolled: (() -> Unit)?) : HorizontalScrollView(context) {
        private val cells = Cells(context)
        private val scroll = ScrollView(context)
        private var columns = 1
        private var rows = 1
        private var style = DrawerLabelStyle()
        private var touchX = 0f
        private var boundPosition = RecyclerView.NO_POSITION
        private var resetOnLayout = false

        init {
            cameraDistance = 8000f * resources.displayMetrics.density
            isFillViewport = true
            scroll.isFillViewport = true
            scroll.setOnScrollChangeListener { _, _, _, _, _ -> onContentScrolled?.invoke() }
            scroll.addView(cells, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(scroll, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        val tileCount: Int get() = cells.tileCount
        fun tileAt(index: Int): AppIconView? = cells.tileAt(index)
        fun addTile(tile: AppIconView, index: Int = -1) = cells.addTile(tile, index)
        fun removeTileAt(index: Int) = cells.removeTileAt(index)
        fun indexOfTile(view: View): Int = cells.indexOfTile(view)

        fun firstVisibleTile(): Int {
            for (index in 0 until tileCount) {
                val tile = tileAt(index) ?: continue
                if (tile.visibility == VISIBLE && tile.getGlobalVisibleRect(Rect())) return index
            }
            return 0
        }

        val contentScrollY get() = scroll.scrollY

        var hasEffect = false

        fun scrollContentTo(x: Int, y: Int) {
            scrollTo(x, 0)
            scroll.scrollTo(0, y)
        }

        fun revealTile(index: Int) {
            val tile = tileAt(index) ?: return
            val x = when {
                tile.left < scrollX -> tile.left
                tile.right > scrollX + width -> tile.right - width
                else -> scrollX
            }
            val y = when {
                tile.top < scroll.scrollY -> tile.top
                tile.bottom > scroll.scrollY + scroll.height -> tile.bottom - scroll.height
                else -> scroll.scrollY
            }
            scrollContentTo(x.coerceAtLeast(0), y.coerceAtLeast(0))
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            if (l != oldl) onContentScrolled?.invoke()
        }

        fun resetEffect() {
            if (!hasEffect) return
            hasEffect = false
            translationX = 0f
            translationZ = 0f
            rotationX = 0f
            rotationY = 0f
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            pivotX = width / 2f
            pivotY = height / 2f
        }

        fun bindPosition(position: Int) {
            if (boundPosition != position) {
                boundPosition = position
                resetOnLayout = true
            }
        }

        fun setGrid(columns: Int, rows: Int) {
            if (this.columns == columns && this.rows == rows) return
            this.columns = columns
            this.rows = rows
            cells.setGrid(columns, rows)
            requestLayout()
        }

        fun setLabelStyle(style: DrawerLabelStyle) {
            this.style = style
            cells.setLabelStyle(style)
            requestLayout()
        }

        fun showAppNames(show: Boolean) = cells.showAppNames(show)

        var iconScale: Float
            get() = cells.iconScale
            set(value) { cells.iconScale = value; requestLayout() }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val viewportWidth = MeasureSpec.getSize(widthSpec)
            val viewportHeight = MeasureSpec.getSize(heightSpec)
            val width = maxOf(viewportWidth, columns * drawerGridCellWidth(context, style, iconScale))
            if (scroll.minimumWidth != width) scroll.minimumWidth = width
            if (cells.minimumWidth != width) cells.minimumWidth = width
            val height = maxOf(viewportHeight, rows * drawerGridAccessibleRowHeight(context, style, iconScale))
            if (cells.minimumHeight != height) cells.minimumHeight = height
            val scrollParams = scroll.layoutParams
            if (scrollParams.width != width) {
                scrollParams.width = width
                scroll.layoutParams = scrollParams
            }
            val cellsParams = cells.layoutParams
            if (cellsParams.height != height) {
                cellsParams.height = height
                cells.layoutParams = cellsParams
            }
            super.onMeasure(widthSpec, heightSpec)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (resetOnLayout) {
                resetOnLayout = false
                scroll.scrollTo(0, 0)
                val start = if (layoutDirection == LAYOUT_DIRECTION_RTL) (cells.width - width).coerceAtLeast(0) else 0
                scrollTo(start, 0)
            }
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchX = event.x
                    parent?.requestDisallowInterceptTouchEvent(canScrollHorizontally(-1) || canScrollHorizontally(1))
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - touchX
                    val canScroll = canScrollHorizontally(-1) || canScrollHorizontally(1)
                    val atEdge = (dx > 0 && !canScrollHorizontally(-1)) ||
                        (dx < 0 && !canScrollHorizontally(1))
                    parent?.requestDisallowInterceptTouchEvent(canScroll && !atEdge)
                    touchX = event.x
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    parent?.requestDisallowInterceptTouchEvent(false)
            }
            return super.dispatchTouchEvent(event)
        }
    }

    private class Cells(context: Context) : ViewGroup(context) {
        private var columns = 1
        private var rows = 1

        init {
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
        }

        val tileCount: Int get() = childCount

        fun tileAt(index: Int): AppIconView? = getChildAt(index) as? AppIconView

        fun addTile(tile: AppIconView, index: Int = -1) = addView(tile, index)

        fun removeTileAt(index: Int) = removeViewAt(index)

        fun indexOfTile(view: View): Int {
            var current = view
            while (current.parent is View && current.parent !== this) {
                current = current.parent as View
            }
            return indexOfChild(current)
        }

        fun setGrid(columns: Int, rows: Int) {
            if (this.columns == columns && this.rows == rows) return
            this.columns = columns
            this.rows = rows
            requestLayout()
        }

        fun setLabelStyle(style: DrawerLabelStyle) {
            for (index in 0 until childCount) (getChildAt(index) as AppIconView).setDrawerLabelStyle(style)
        }

        fun showAppNames(show: Boolean) {
            for (index in 0 until childCount) (getChildAt(index) as AppIconView).setAppNameVisible(show)
        }

        var iconScale = 1f
            set(value) {
                if (field == value) return
                field = value
                for (index in 0 until childCount) (getChildAt(index) as AppIconView).artworkScale = value
            }

        override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams =
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = maxOf(MeasureSpec.getSize(widthSpec), minimumWidth)
            val height = maxOf(MeasureSpec.getSize(heightSpec), minimumHeight)
            setMeasuredDimension(width, height)
            for (index in 0 until childCount) {
                val tile = getChildAt(index)
                if (tile.visibility == GONE) continue
                val col = index % columns
                val row = index / columns
                val w = (col + 1) * width / columns - col * width / columns
                val h = (row + 1) * height / rows - row * height / rows
                tile.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            for (index in 0 until childCount) {
                val tile = getChildAt(index)
                if (tile.visibility == GONE) continue
                val col = index % columns
                val y = (index / columns) * height / rows
                val x = if (rtl) width - (col + 1) * width / columns else col * width / columns
                tile.layout(x, y, x + tile.measuredWidth, y + tile.measuredHeight)
            }
        }
    }
}
