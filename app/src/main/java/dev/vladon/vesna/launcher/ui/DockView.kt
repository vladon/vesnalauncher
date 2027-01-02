package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.AnimationPolicy
import dev.vladon.vesna.launcher.settings.DockPadding
import dev.vladon.vesna.launcher.settings.WorkspacePadding
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_TONE_DIFFERENCE
import dev.vladon.vesna.launcher.settings.homeLabelReferenceBackground
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import kotlin.math.abs

internal const val DOCK_SIDE_INSET_DP = 10

/** Favorite slots page horizontally in portrait and vertically in landscape. */
class DockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    var labelFontScalePercent: Int = 100
    private var wallpaperLabelColor: Int? = null
    private var wallpaperLabelContrast = MIN_STYLE_TEXT_CONTRAST
    private var wallpaperLabelToneDifference = MIN_STYLE_TEXT_TONE_DIFFERENCE
    private var wallpaperLabelReferenceBackground = homeLabelReferenceBackground(null)
    var labelFont: LabelFont = LabelFont.CONDENSED

    var onAppClick: ((LauncherApp) -> Unit)? = null
    internal var onAppOptions: ((DockPin, View) -> Unit)? = null
    internal var onAppSwipe: ((slot: Int, pin: DockPin, down: Boolean) -> Unit)? = null
    internal var onFolderClick: ((Folder) -> Unit)? = null
    internal var onFolderSwipe: ((Folder, Boolean) -> Unit)? = null
    internal var onFolderOptions: ((Folder, View) -> Unit)? = null
    internal var onFolderRename: ((Folder) -> Unit)? = null
    internal var onFolderUngroup: ((Folder) -> Unit)? = null
    internal var onPageChanged: (() -> Unit)? = null

    internal var showAppNames = false
        set(value) {
            if (field == value) return
            field = value
            for (index in 0 until childCount) {
                val child = getChildAt(index) as? AppIconView
                val entry = entryAtChild(index)
                if (child != null && entry != null) applyTileLayout(child, entry)
            }
        }

    /** Scales artwork without scaling labels or changing saved pins; the landscape rail follows the artwork. */
    internal var iconScale = 1f
        set(value) {
            if (field == value) return
            field = value
            for (index in 0 until childCount) (getChildAt(index) as? AppIconView)?.artworkScale = value
            if (landscapeRail) requestLayout()
        }

    internal var dockPadding: DockPadding = DockPadding()
        set(value) {
            if (field == value) return
            field = value
            updateDockContentOffsets()
        }

    internal var railOnLeft = false
        set(value) {
            if (field == value) return
            field = value
            updateDockContentOffsets()
        }

    internal var landscapeRail = false
        set(value) {
            if (field == value) return
            cancelDrag()
            field = value
            if (!value) {
                scrollTo(0, scrollY)
                previousRailRange = 0
            }
            orientation = if (value) VERTICAL else HORIZONTAL
            for (index in 0 until childCount) {
                getChildAt(index).animate().cancel()
                getChildAt(index).translationX = 0f
                getChildAt(index).translationY = 0f
                val child = getChildAt(index) as? AppIconView
                val entry = entryAtChild(index)
                if (child != null && entry != null) applyTileLayout(child, entry)
            }
            updateDockContentOffsets()
            requestLayout()
            invalidate()
        }

    /** Slots per page; pins outside the current visible width retain their page and column. */
    internal var capacity: Int = DockPages.DEFAULT_CAPACITY
        set(value) {
            val coerced = DockPages.coerce(value)
            if (field == coerced) return
            field = coerced
            weightSum = coerced.toFloat()
            currentPage = DockPages.coercePage(currentPage, pageCount)
            renderPage()
        }

    internal var pageCount: Int = DockPages.DEFAULT_PAGE_COUNT
        set(value) {
            val coerced = value.coerceIn(1, DockPages.MAX_PAGES)
            if (field == coerced) return
            field = coerced
            currentPage = DockPages.coercePage(currentPage, field)
            renderPage()
        }

    internal var infiniteScroll: Boolean = false

    var currentPage: Int = 0
        private set(value) {
            if (field == value) return
            field = value
            onPageChanged?.invoke()
        }

    private var entries: List<DockEntry> = emptyList()
    private var slots: Map<Int, dev.vladon.vesna.launcher.workspace.DockIdentity> = emptyMap()

    private fun entryAtChild(index: Int): DockEntry? =
        slots[currentPage * DockPages.MAX_CAPACITY + index]?.let { identity -> entries.firstOrNull { it.identity == identity } }
    private var folderContents: Map<Long, List<FolderPin>> = emptyMap()
    private var visibleProfileSerials: Set<Long>? = null
    private var renderedPage = -1
    private var renderedCapacity = 0
    private var renderedFolderContents: Map<Long, List<FolderPin>> = emptyMap()

    /** The user lifted a dock icon by long-pressing it; a drag session has begun. */
    var isLayoutLocked: () -> Boolean = { false }

    internal var onDragStarted: ((entry: DockEntry, anchor: View) -> Unit)? = null

    /** Drag progress in dock-local coordinates. */
    var onDragProgress: ((Float, Float) -> Unit)? = null

    /**
     * The finger was released: [moved] is false when it never left the touch slop
     * (the item menu should open); [cancelled] is true when the system cancelled
     * the gesture (no commit, no menu).
     */
    internal var onDragReleased: ((x: Float, y: Float, moved: Boolean, cancelled: Boolean, entry: DockEntry, anchor: android.view.View) -> Unit)? =
        null

    private val density = resources.displayMetrics.density
    private val slotBounds = Rect()
    private val minimumTarget = (48 * density + 0.5f).toInt()
    private var portraitColumns = capacity
    private var portraitRowHeight = 0
    private var minimumDockRowHeight = minimumTarget
    private val wallpaperArtworkSize = (resources.getDimension(R.dimen.app_icon_artwork_size) + 0.5f).toInt()
    private val scaleGeometrySample by lazy(LazyThreadSafetyMode.NONE) { AppIconView(context).apply { useWallpaperStyle() } }
    private val iconTilePadding = resources.getDimension(R.dimen.app_icon_tile_padding).toInt()
    private val iconLabelGap = resources.getDimensionPixelSize(R.dimen.app_icon_label_gap)
    // Match the label-free portrait tile's fixed padding and label gap, even on empty pages.
    internal val railColumnWidth: Int
        get() = maxOf(minimumTarget, (wallpaperArtworkSize * iconScale + 0.5f).toInt() + 3 * iconTilePadding + iconLabelGap)
    private val dragSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragSource: DockEntry? = null
    private var dragAnchor: android.view.View? = null
    private var dragTargetSlot: Int? = null
    private var dragMoved = false
    private var folderSwipeCandidate: Folder? = null
    private var folderSwipeChild = -1
    private var folderSwipePage = -1
    private var folderSwipeClaimed = false
    private var folderSwipeDown = false
    private var folderSwipeInterrupted = false
    private var appSwipeCandidate: DockPin? = null
    private var appSwipeClaimed = false
    private var appSwipeDown = false
    private var appSwipeInterrupted = false

    /** True from ACTION_DOWN until a dock drag claims the gesture, so a sweep may page. */
    private var pageGesture = false
    private var pageMoved = false
    private var scrollGesture = false
    private var scrollStartY = 0
    private var scrollStartX = 0
    private var previousRailRange = 0
    private var previousRailDirection = layoutDirection

    private val railScrollRange: Int
        get() {
            if (!landscapeRail) return 0
            val rows = railRows((height - paddingTop - paddingBottom).coerceAtLeast(0))
            val columns = (capacity + rows - 1) / rows
            return (columns * minimumTarget + paddingLeft + paddingRight - width).coerceAtLeast(0)
        }

    private val portraitScrollRange: Int
        get() = if (landscapeRail || portraitColumns >= capacity) 0 else
            (paddingTop + paddingBottom + ((capacity + portraitColumns - 1) / portraitColumns) * portraitRowHeight - height).coerceAtLeast(0)

    private companion object {
        const val PAGE_ANIMATION_MS = 150L
    }

    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x2E4CAF50
        style = Paint.Style.FILL
    }

    init {
        orientation = HORIZONTAL
        weightSum = capacity.toFloat()
        if (importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_AUTO) importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        setWillNotDraw(false)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = event.x
            downY = event.y
            val x = event.x + scrollX
            val y = event.y + scrollY
            folderSwipeChild = (childCount - 1 downTo 0).firstOrNull { index ->
                val child = getChildAt(index)
                child.visibility == View.VISIBLE && x >= child.left && x < child.right &&
                    y >= child.top && y < child.bottom
            } ?: -1
            folderSwipePage = currentPage
            folderSwipeCandidate = if (folderSwipeChild >= 0) {
                (entryAtChild(folderSwipeChild) as? DockEntry.Folder)?.folder
            } else {
                null
            }
            appSwipeCandidate = if (folderSwipeChild >= 0) {
                (entryAtChild(folderSwipeChild) as? DockEntry.App)?.pin
            } else {
                null
            }
            appSwipeClaimed = false
            appSwipeInterrupted = false
            folderSwipeClaimed = false
            folderSwipeInterrupted = false
            // A new gesture may page the dock only while no drag owns the stream.
            pageGesture = dragSource == null
            pageMoved = false
            scrollGesture = false
            scrollStartY = scrollY
            scrollStartX = scrollX
        } else if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            pageGesture = false
            pageMoved = false
            if (!folderSwipeClaimed) folderSwipeCandidate = null
            if (!appSwipeClaimed) {
                appSwipeInterrupted = true
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP && !appSwipeClaimed && !pageMoved) {
            val candidate = appSwipeCandidate
            if (candidate != null) {
                val changed = appSwipeInterrupted || currentPage != folderSwipePage ||
                    (entryAtChild(folderSwipeChild) as? DockEntry.App)?.pin != candidate
                val dy = abs(event.y - downY)
                val sweep = dragSource == null && !scrollGesture &&
                    dy >= maxOf(dragSlop.toFloat(), 32f * density) && abs(event.x - downX) < dy / 2f
                if (changed || sweep) {
                    val cancelEvent = MotionEvent.obtain(event)
                    cancelEvent.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancelEvent)
                    cancelEvent.recycle()
                    appSwipeCandidate = null
                    if (!changed) {
                        val down = event.y > downY
                        if (if (down) candidate.swipeDownTarget != null else candidate.swipeTarget != null) {
                            onAppSwipe?.invoke(folderSwipePage * DockPages.MAX_CAPACITY + folderSwipeChild, candidate, down)
                        }
                    }
                    return true
                }
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP && !folderSwipeClaimed) {
            val candidate = folderSwipeCandidate
            val dy = abs(event.y - downY)
            if (candidate != null && dragSource == null && !pageMoved && !scrollGesture &&
                currentPage == folderSwipePage &&
                (entryAtChild(folderSwipeChild) as? DockEntry.Folder)?.folder == candidate &&
                dy >= maxOf(dragSlop.toFloat(), 32f * density) &&
                abs(event.x - downX) < dy / 2f
            ) {
                val cancelEvent = MotionEvent.obtain(event)
                cancelEvent.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancelEvent)
                cancelEvent.recycle()
                folderSwipeCandidate = null
                if (folderHasSwipe(candidate, event.y > downY)) {
                    onFolderSwipe?.invoke(candidate, event.y > downY)
                }
                return true
            }
        }
        return super.dispatchTouchEvent(event)
    }

    // A sweep along the dock axis pages only while no drag owns the stream.
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return false
        val dx = abs(event.x - downX)
        val dy = abs(event.y - downY)
        val appCandidate = appSwipeCandidate
        val appDown = event.y > downY
        if (appCandidate != null && onAppSwipe != null && dragSource == null && !appSwipeInterrupted &&
            currentPage == folderSwipePage && (entryAtChild(folderSwipeChild) as? DockEntry.App)?.pin == appCandidate &&
            (if (appDown) appCandidate.swipeDownTarget != null else appCandidate.swipeTarget != null) &&
            dy > dragSlop && dy > dx * 2
        ) {
            if (dy < maxOf(dragSlop.toFloat(), 32f * density)) return false
            appSwipeClaimed = true
            appSwipeDown = appDown
            return true
        }
        val candidate = folderSwipeCandidate
        if (candidate != null && onFolderSwipe != null && dragSource == null && currentPage == folderSwipePage &&
            (entryAtChild(folderSwipeChild) as? DockEntry.Folder)?.folder == candidate &&
            dy > dragSlop && dy > dx * 2 && folderHasSwipe(candidate, event.y > downY)
        ) {
            if (dy < maxOf(dragSlop.toFloat(), 32f * density)) return false
            folderSwipeClaimed = true
            folderSwipeDown = event.y > downY
            return true
        }
        if (dragSource == null && railScrollRange > 0 && dx > dragSlop && dx > dy) {
            scrollGesture = true
            pageGesture = false
            return true
        }
        if (dragSource == null && portraitScrollRange > 0 && dy > dragSlop && dy > dx) {
            scrollGesture = true
            pageGesture = false
            return true
        }
        if (!sweepMayPage || pageMoved) return false
        if (!sweepStarted(event.x, event.y)) return false
        pageMoved = true
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (appSwipeClaimed) {
            val candidate = appSwipeCandidate
            val distance = if (appSwipeDown) event.y - downY else downY - event.y
            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN || candidate == null || dragSource != null ||
                currentPage != folderSwipePage ||
                (entryAtChild(folderSwipeChild) as? DockEntry.App)?.pin != candidate ||
                (event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_UP) &&
                (distance < maxOf(dragSlop.toFloat(), 32f * density) || abs(event.x - downX) >= distance / 2f)
            ) appSwipeInterrupted = true
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                appSwipeClaimed = false
                appSwipeCandidate = null
                if (event.actionMasked == MotionEvent.ACTION_UP && !appSwipeInterrupted && candidate != null) {
                    onAppSwipe?.invoke(folderSwipePage * DockPages.MAX_CAPACITY + folderSwipeChild, candidate, appSwipeDown)
                }
            }
            return true
        }
        if (folderSwipeClaimed) {
            val candidate = folderSwipeCandidate
            val distance = if (folderSwipeDown) event.y - downY else downY - event.y
            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN || candidate == null ||
                currentPage != folderSwipePage ||
                (entryAtChild(folderSwipeChild) as? DockEntry.Folder)?.folder != candidate ||
                (event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_UP) &&
                (distance < maxOf(dragSlop.toFloat(), 32f * density) || abs(event.x - downX) >= distance / 2f)
            ) folderSwipeInterrupted = true
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                folderSwipeClaimed = false
                folderSwipeCandidate = null
                if (event.actionMasked == MotionEvent.ACTION_UP && !folderSwipeInterrupted && candidate != null) {
                    onFolderSwipe?.invoke(candidate, folderSwipeDown)
                }
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (scrollGesture) {
                    if (landscapeRail) {
                        scrollTo((scrollStartX + downX - event.x).toInt().coerceIn(0, railScrollRange), scrollY)
                    } else {
                        scrollTo(scrollX, (scrollStartY + downY - event.y).toInt().coerceIn(0, portraitScrollRange))
                    }
                    return true
                }
                if (sweepMayPage && !pageMoved && sweepStarted(event.x, event.y)) pageMoved = true
            }
            MotionEvent.ACTION_UP -> {
                if (scrollGesture) {
                    scrollGesture = false
                    return true
                }
                val moved = pageMoved
                pageMoved = false
                if (!moved || !sweepMayPage || currentPage != folderSwipePage) return true
                val forward = if (landscapeRail) event.y > downY
                else if (layoutDirection == LAYOUT_DIRECTION_RTL) event.x > downX
                else event.x < downX
                showPage(currentPage + if (forward) 1 else -1, movingForward = forward)
            }
            MotionEvent.ACTION_CANCEL -> {
                pageMoved = false
                scrollGesture = false
            }
        }
        return true
    }

    /** Paging stays off while a dock drag owns the stream or there is one page. */
    private val sweepMayPage: Boolean
        get() = pageGesture && dragSource == null && pageCount > 1

    private fun sweepStarted(x: Float, y: Float): Boolean {
        val dx = abs(x - downX)
        val dy = abs(y - downY)
        return if (landscapeRail) dy > dragSlop && dy > dx else dx > dragSlop && dx > dy
    }

    /** Flips to [page] and slides the incoming tiles in from the swipe edge. */
    internal fun showPage(page: Int, movingForward: Boolean? = null) {
        val target = if (infiniteScroll && movingForward != null) Math.floorMod(page, pageCount) else DockPages.coercePage(page, pageCount)
        if (target == currentPage) return
        val focusedIndex = focusedChild?.let { indexOfChild(it) } ?: -1
        val previous = currentPage
        currentPage = target
        scrollTo(scrollX, 0)
        renderPage()
        if (focusedIndex >= 0 && childCount > 0) {
            getChildAt(focusedIndex.coerceAtMost(childCount - 1)).requestFocus()
        }
        val cameFromEnd = movingForward?.let { forward ->
            if (landscapeRail) forward else if (layoutDirection == LAYOUT_DIRECTION_RTL) !forward else forward
        } ?: (if (landscapeRail) target < previous
            else if (layoutDirection == LAYOUT_DIRECTION_RTL) target < previous else target > previous)
        if (AnimationPolicy.isEnabled(context)) {
            val offset = (if (cameFromEnd) 1 else -1) * (if (landscapeRail) height else width) / 4f
            for (index in 0 until childCount) {
                val tile = getChildAt(index)
                if (landscapeRail) {
                    tile.translationY = offset
                    tile.animate().translationY(0f).setDuration(PAGE_ANIMATION_MS).start()
                } else {
                    tile.translationX = offset
                    tile.animate().translationX(0f).setDuration(PAGE_ANIMATION_MS).start()
                }
            }
        } else {
            for (index in 0 until childCount) {
                val tile = getChildAt(index)
                tile.animate().cancel()
                tile.translationX = 0f
                tile.translationY = 0f
            }
        }
    }

    /** The saved-order index behind a page-local child, for Home's focus and menus. */
    internal fun pinIndexAt(childIndex: Int): Int = entryAtChild(childIndex)?.let { entries.indexOf(it) } ?: -1

    /** The page tile showing the saved-order pin at [pinIndex], if this page shows it. */
    internal fun childAtPin(pinIndex: Int): View? {
        val identity = entries.getOrNull(pinIndex)?.identity ?: return null
        val slot = slots.entries.firstOrNull { it.value == identity }?.key ?: return null
        if (DockPages.pageOf(slot) != currentPage || DockPages.columnOf(slot) >= capacity) return null
        return getChildAt(DockPages.columnOf(slot))
    }

    // The dragged dock icon keeps the touch stream; observed via an OnTouchListener
    // installed on the anchor. Intercepting on UP would swallow the event.
    private val dragTouchListener =
        View.OnTouchListener { view, event ->
            if (dragSource == null) return@OnTouchListener false
            val dockX = view.left - scrollX + event.x
            val dockY = view.top - scrollY + event.y
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    // Match Home's drag threshold; finger drift during a hold
                    // must not replace the shortcut menu with a drop.
                    dragMoved = dragMoved || abs(dockX - downX) > dragSlop || abs(dockY - downY) > dragSlop
                    if (dragMoved) onDragProgress?.invoke(dockX, dockY)
                }
                MotionEvent.ACTION_UP -> endDrag(dockX, dockY, cancelled = false, anchor = view)
                MotionEvent.ACTION_CANCEL -> endDrag(dockX, dockY, cancelled = true, anchor = view)
            }
            true
        }

    /** Starts a drag for the selected dock pin; the item dims until drop. */
    private fun beginDrag(entry: DockEntry, anchor: View) {
        appSwipeCandidate = null
        folderSwipeCandidate = null
        if (isLayoutLocked()) {
            when (entry) {
                is DockEntry.App -> onAppOptions?.invoke(entry.pin, anchor)
                is DockEntry.Folder -> onFolderOptions?.invoke(entry.folder, anchor)
            }
            return
        }
        dragSource = entry
        dragAnchor = anchor
        dragMoved = false
        dragTargetSlot = null
        anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        anchor.alpha = 0.45f
        // The parent takes the gesture over: deliver a synthetic CANCEL so the
        // child clears its pressed/ripple state, then install the drag listener.
        val cancelEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        anchor.dispatchTouchEvent(cancelEvent)
        cancelEvent.recycle()
        anchor.setOnTouchListener(dragTouchListener)
        onDragStarted?.invoke(entry, anchor)
    }

    /** Shows (slot != null) or hides the drop-target highlight for drag sessions. */
    fun showSlotHighlight(slot: Int?) {
        val clamped = slot?.coerceIn(0, capacity - 1)
        if (clamped != dragTargetSlot) {
            dragTargetSlot = clamped
            invalidate()
        }
    }

    internal fun showGlobalSlotHighlight(slot: Int?) {
        val local = slot?.minus(currentPage * DockPages.MAX_CAPACITY)?.takeIf { it in 0 until capacity }
        showSlotHighlight(local)
    }

    /** Logical slot from the start edge, matching the weighted children in either direction. */
    fun slotAtLocalX(x: Float): Int {
        val contentWidth = width - paddingLeft - paddingRight
        if (contentWidth <= 0) return 0
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val fromStart = if (rtl) width - paddingRight - x else x - paddingLeft
        for (slot in 0 until capacity - 1) {
            val edge = slotOffset(slot + 1, contentWidth)
            // Keep the physical left edge inclusive, like View hit testing.
            val inSlot = if (rtl) fromStart <= edge else fromStart < edge
            if (inSlot) return slot
        }
        return capacity - 1
    }

    private fun slotOffset(slot: Int, contentSize: Int, count: Int = capacity): Int {
        val narrowSlots = count - contentSize % count
        return slot * (contentSize / count) + (slot - narrowSlots).coerceAtLeast(0)
    }

    private fun portraitSlotBounds(slot: Int, viewWidth: Int, out: Rect) {
        val contentWidth = (viewWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        val row = slot / portraitColumns
        val column = slot % portraitColumns
        val remaining = capacity - row * portraitColumns
        val rowColumns = remaining.coerceAtMost(portraitColumns)
        val offset = (contentWidth - slotOffset(rowColumns, contentWidth, portraitColumns)) / 2
        val start = offset + slotOffset(column, contentWidth, portraitColumns)
        val end = offset + slotOffset(column + 1, contentWidth, portraitColumns)
        val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) viewWidth - paddingRight - end else paddingLeft + start
        val top = paddingTop + row * portraitRowHeight
        out.set(left, top, left + end - start, top + portraitRowHeight)
    }

    private fun railRows(contentHeight: Int): Int =
        (contentHeight / minimumTarget.coerceAtLeast(1)).coerceIn(1, capacity)

    internal fun projectedPortraitHeight(expectedCapacity: Int, expectedLabels: Boolean, scalePercent: Int): Int {
        val projectedInset = minOf(
            (DOCK_SIDE_INSET_DP * density + 0.5f).toInt(),
            ((width - expectedCapacity * minimumTarget) / 2).coerceAtLeast(0),
        )
        val contentWidth = (width - maxOf(paddingLeft + paddingRight, 2 * projectedInset)).coerceAtLeast(0)
        val columns = (contentWidth / minimumTarget.coerceAtLeast(1)).coerceIn(1, expectedCapacity)
        val rows = (expectedCapacity + columns - 1) / columns
        val sample = scaleGeometrySample
        sample.setLabelTypography(labelFontScalePercent, labelFont)
        val label = sample.findViewById<TextView>(R.id.app_label)
        val labelHeight = if (!expectedLabels) 0 else {
            val metrics = label.paint.fontMetricsInt
            metrics.bottom - metrics.top + label.compoundPaddingTop + label.compoundPaddingBottom +
                (label.layoutParams as MarginLayoutParams).topMargin
        }
        val art = (wallpaperArtworkSize * (scalePercent / 100f) + 0.5f).toInt()
            .coerceAtMost((contentWidth / columns - sample.paddingLeft - sample.paddingRight).coerceAtLeast(0))
        val verticalPadding = iconTilePadding * if (expectedLabels) 2 else 3
        return rows * maxOf(minimumTarget, art + verticalPadding + labelHeight)
    }

    internal fun maximumIconScalePercent(expectedCapacity: Int?, expectedLabels: Boolean, availableWidth: Int, availableHeight: Int): Int? {
        if (!isLaidOut || expectedCapacity == null || width <= 0 || height <= 0) return null
        val columns: Int
        val rows: Int
        val cellWidth: Int
        val cellHeight: Int
        if (landscapeRail) {
            val contentHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
            rows = (contentHeight / minimumTarget.coerceAtLeast(1)).coerceIn(1, expectedCapacity)
            columns = (expectedCapacity + rows - 1) / rows
            cellWidth = (availableWidth - paddingLeft - paddingRight).coerceAtLeast(0) / columns
            cellHeight = contentHeight / rows
        } else {
            val projectedInset = minOf((DOCK_SIDE_INSET_DP * density + 0.5f).toInt(), ((width - expectedCapacity * minimumTarget) / 2).coerceAtLeast(0))
            val contentWidth = (width - maxOf(paddingLeft + paddingRight, 2 * projectedInset)).coerceAtLeast(0)
            columns = (contentWidth / minimumTarget.coerceAtLeast(1)).coerceIn(1, expectedCapacity)
            rows = (expectedCapacity + columns - 1) / columns
            cellWidth = contentWidth / columns
            cellHeight = availableHeight.coerceAtLeast(0) / rows
        }
        var limit: Int? = null
        fun include(tile: AppIconView, folderLabel: Boolean) {
            val label = tile.findViewById<TextView>(R.id.app_label)
            val labels = expectedLabels || folderLabel
            val labelHeight = if (!labels) 0 else {
                val metrics = label.paint.fontMetricsInt
                val line = metrics.bottom - metrics.top + label.compoundPaddingTop + label.compoundPaddingBottom
                maxOf(line, label.measuredHeight) + (label.layoutParams as MarginLayoutParams).topMargin
            }
            val verticalPadding = if (landscapeRail) 0 else iconTilePadding * if (labels) 2 else 3
            val availableArtWidth = (cellWidth - tile.paddingLeft - tile.paddingRight).coerceAtLeast(0)
            val availableArtHeight = (cellHeight - verticalPadding - labelHeight).coerceAtLeast(0)
            val percent = (minOf(availableArtWidth, availableArtHeight).toLong() * 100 / wallpaperArtworkSize).toInt()
            limit = limit?.let { minOf(it, percent) } ?: percent
        }
        for (index in 0 until childCount) {
            val tile = getChildAt(index) as? AppIconView ?: continue
            val folderLabel = (entryAtChild(index) as? DockEntry.Folder)?.folder?.title?.isNotBlank() == true
            include(tile, folderLabel)
        }
        if (limit == null) {
            scaleGeometrySample.setLabelTypography(labelFontScalePercent, labelFont)
            include(scaleGeometrySample, false)
        }
        return limit
    }

    internal fun railWidthForHeight(contentHeight: Int): Int {
        val rows = railRows(contentHeight.coerceAtLeast(0))
        return ((capacity + rows - 1) / rows) * railColumnWidth
    }

    private fun railSlotBounds(slot: Int, viewWidth: Int, viewHeight: Int, out: Rect) {
        val contentHeight = (viewHeight - paddingTop - paddingBottom).coerceAtLeast(0)
        val rows = railRows(contentHeight)
        val columns = (capacity + rows - 1) / rows
        val contentWidth = maxOf(viewWidth - paddingLeft - paddingRight, columns * minimumTarget).coerceAtLeast(0)
        val column = slot / rows
        val row = slot % rows
        val start = slotOffset(column, contentWidth, columns)
        val end = slotOffset(column + 1, contentWidth, columns)
        val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) paddingLeft + start
            else paddingLeft + contentWidth - end
        // Equal integral rows leave any division remainder below the rail, not between targets.
        val rowHeight = contentHeight / rows
        val bottom = paddingTop + (rows - row) * rowHeight
        val top = bottom - rowHeight
        out.set(left, top, left + end - start, bottom)
    }

    internal fun slotAtLocal(x: Float, y: Float): Int? {
        if (!landscapeRail) {
            if (portraitColumns >= capacity) return slotAtLocalX(x)
            for (slot in 0 until capacity) {
                portraitSlotBounds(slot, width, slotBounds)
                if (x >= slotBounds.left && x < slotBounds.right &&
                    y + scrollY >= slotBounds.top && y + scrollY < slotBounds.bottom
                ) return slot
            }
            return null
        }
        for (slot in 0 until capacity) {
            railSlotBounds(slot, width, height, slotBounds)
            if (x + scrollX >= slotBounds.left && x + scrollX < slotBounds.right &&
                y >= slotBounds.top && y < slotBounds.bottom
            ) return slot
        }
        return null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!landscapeRail) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val contentWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
            portraitColumns = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                capacity
            } else {
                (contentWidth / minimumTarget.coerceAtLeast(1)).coerceIn(1, capacity)
            }
            if (portraitColumns == capacity) {
                if (scrollX != 0 || scrollY != 0) scrollTo(0, 0)
                portraitRowHeight = 0
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                var iconHeight = 0
                var hasIcon = false
                for (index in 0 until childCount) {
                    val child = getChildAt(index)
                    if (child is AppIconView) {
                        hasIcon = true
                        iconHeight = maxOf(iconHeight, child.measuredHeight)
                    }
                }
                if (hasIcon) minimumDockRowHeight = maxOf(minimumTarget, iconHeight)
                return
            }
            if (scrollX != 0) scrollTo(0, scrollY)
            var iconHeight = 0
            var hasIcon = false
            for (index in 0 until childCount) {
                portraitSlotBounds(index, width, slotBounds)
                val child = getChildAt(index)
                child.measure(
                    MeasureSpec.makeMeasureSpec(slotBounds.width().coerceAtLeast(0), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                if (child is AppIconView) {
                    hasIcon = true
                    iconHeight = maxOf(iconHeight, child.measuredHeight)
                }
            }
            portraitRowHeight = if (iconHeight > 0) maxOf(minimumTarget, iconHeight) else minimumDockRowHeight
            if (hasIcon) minimumDockRowHeight = portraitRowHeight
            val rows = (capacity + portraitColumns - 1) / portraitColumns
            setMeasuredDimension(
                resolveSize(width, widthMeasureSpec),
                resolveSize(paddingTop + paddingBottom + rows * portraitRowHeight, heightMeasureSpec),
            )
            for (index in 0 until childCount) {
                portraitSlotBounds(index, measuredWidth, slotBounds)
                getChildAt(index).measure(
                    MeasureSpec.makeMeasureSpec(slotBounds.width().coerceAtLeast(0), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(portraitRowHeight, MeasureSpec.EXACTLY),
                )
            }
            return
        }
        if (scrollY != 0) scrollTo(scrollX, 0)
        val width = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val height = getDefaultSize(suggestedMinimumHeight, heightMeasureSpec)
        setMeasuredDimension(width, height)
        for (index in 0 until childCount) {
            railSlotBounds(index, width, height, slotBounds)
            val child = getChildAt(index)
            val label = child.findViewById<View>(R.id.app_label)
            val heightMode = if (label == null || label.visibility == GONE) MeasureSpec.AT_MOST else MeasureSpec.EXACTLY
            child.measure(
                MeasureSpec.makeMeasureSpec(slotBounds.width().coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(slotBounds.height().coerceAtLeast(0), heightMode),
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!landscapeRail) {
            if (portraitColumns < capacity) {
                for (index in 0 until childCount) {
                    portraitSlotBounds(index, right - left, slotBounds)
                    getChildAt(index).layout(slotBounds.left, slotBounds.top, slotBounds.right, slotBounds.bottom)
                }
                updateDockContentOffsets()
                return
            }
            super.onLayout(changed, left, top, right, bottom)
            updateDockContentOffsets()
            return
        }
        val range = railScrollRange
        val targetScrollX = if ((previousRailRange == 0 && range > 0) || previousRailDirection != layoutDirection) {
            if (layoutDirection == LAYOUT_DIRECTION_RTL) 0 else range
        } else {
            scrollX.coerceIn(0, range)
        }
        if (scrollX != targetScrollX) scrollTo(targetScrollX, scrollY)
        previousRailRange = range
        previousRailDirection = layoutDirection
        for (index in 0 until childCount) {
            railSlotBounds(index, right - left, bottom - top, slotBounds)
            getChildAt(index).layout(slotBounds.left, slotBounds.top, slotBounds.right, slotBounds.bottom)
        }
        updateDockContentOffsets()
    }

    private fun updateDockContentOffsets() {
        val horizontalPx = (if (dockPadding.horizontalAuto) 0 else dockPadding.horizontal.dp) * density
        val verticalPx = (dockPadding.vertical.dp - WorkspacePadding.MEDIUM.dp) * density
        val contentWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val contentHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        val centerX = paddingLeft + contentWidth / 2f
        val centerY = paddingTop + contentHeight / 2f
        for (index in 0 until childCount) {
            val child = getChildAt(index) as? AppIconView ?: continue
            val dx = if (landscapeRail) {
                if (railOnLeft) horizontalPx else -horizontalPx
            } else if (contentWidth > 0) {
                (centerX - (child.left + child.right) / 2f) * 2f * horizontalPx / contentWidth
            } else 0f
            val dy = if (landscapeRail) {
                if (contentHeight > 0) {
                    (centerY - (child.top + child.bottom) / 2f) * 2f * verticalPx / contentHeight
                } else 0f
            } else -verticalPx
            val icon = child.findViewById<View>(R.id.app_icon)
            val label = child.findViewById<View>(R.id.app_label)?.takeIf { it.visibility == View.VISIBLE }
            // shortcut: stop distances are inferred; replace when measured on Nova.
            val clampedX: Float
            val clampedY: Float
            if (icon != null || label != null) {
                val left = if (icon == null) label!!.left else if (label == null) icon.left else minOf(icon.left, label.left)
                val right = if (icon == null) label!!.right else if (label == null) icon.right else maxOf(icon.right, label.right)
                val top = if (icon == null) label!!.top else if (label == null) icon.top else minOf(icon.top, label.top)
                val bottom = if (icon == null) label!!.bottom else if (label == null) icon.bottom else maxOf(icon.bottom, label.bottom)
                val minX = minOf(0f, -left.toFloat())
                val maxX = maxOf(0f, (child.width - right).toFloat())
                val minY = minOf(0f, -top.toFloat())
                val maxY = maxOf(0f, (child.height - bottom).toFloat())
                clampedX = dx.coerceIn(minX, maxX)
                clampedY = dy.coerceIn(minY, maxY)
            } else {
                clampedX = dx
                clampedY = dy
            }
            child.setWorkspaceContentOffset(clampedX)
            icon?.translationY = clampedY
            child.findViewById<View>(R.id.app_label)?.translationY = clampedY
        }
    }

    override fun focusSearch(focused: View, direction: Int): View? {
        if (!landscapeRail && portraitColumns < capacity &&
            (direction == View.FOCUS_UP || direction == View.FOCUS_DOWN)
        ) {
            var tile = focused
            while (tile.parent is View && tile.parent !== this) tile = tile.parent as View
            val slot = indexOfChild(tile)
            if (slot >= 0) {
                val center = tile.left + tile.right
                val step = if (direction == View.FOCUS_DOWN) 1 else -1
                val rows = (capacity + portraitColumns - 1) / portraitColumns
                var row = slot / portraitColumns + step
                while (row in 0 until rows) {
                    var closest: View? = null
                    var distance = Int.MAX_VALUE
                    val start = row * portraitColumns
                    for (index in start until minOf(start + portraitColumns, childCount)) {
                        val candidate = getChildAt(index)
                        if (!candidate.isFocusable || !candidate.isEnabled || candidate.visibility != View.VISIBLE ||
                            (isInTouchMode && !candidate.isFocusableInTouchMode)
                        ) continue
                        val delta = abs(candidate.left + candidate.right - center)
                        if (delta < distance) {
                            closest = candidate
                            distance = delta
                        }
                    }
                    if (closest != null) return closest
                    row += step
                }
            }
        }
        return super.focusSearch(focused, direction)
    }

    override fun requestChildRectangleOnScreen(child: View, rectangle: Rect, immediate: Boolean): Boolean {
        val railRange = railScrollRange
        if (railRange > 0) {
            val left = child.left + rectangle.left - child.scrollX
            val right = child.left + rectangle.right - child.scrollX
            val viewportLeft = if (clipToPadding) paddingLeft else 0
            val viewportRight = if (clipToPadding) width - paddingRight else width
            val target = when {
                left < scrollX + viewportLeft -> left - viewportLeft
                right > scrollX + viewportRight -> right - viewportRight
                else -> scrollX
            }.coerceIn(0, railRange)
            if (target != scrollX) {
                scrollTo(target, scrollY)
                return true
            }
        }
        val range = portraitScrollRange
        if (range > 0) {
            val top = child.top + rectangle.top - child.scrollY
            val bottom = child.top + rectangle.bottom - child.scrollY
            val viewportTop = if (clipToPadding) paddingTop else 0
            val viewportBottom = if (clipToPadding) height - paddingBottom else height
            val target = when {
                top < scrollY + viewportTop -> top - viewportTop
                bottom > scrollY + viewportBottom -> bottom - viewportBottom
                else -> scrollY
            }.coerceIn(0, range)
            if (target != scrollY) {
                scrollTo(scrollX, target)
                return true
            }
        }
        return super.requestChildRectangleOnScreen(child, rectangle, immediate)
    }

    override fun requestChildFocus(child: View, focused: View) {
        super.requestChildFocus(child, focused)
        if (portraitScrollRange > 0 || railScrollRange > 0) {
            val rect = Rect()
            focused.getDrawingRect(rect)
            offsetDescendantRectToMyCoords(focused, rect)
            rect.offset(-child.left + child.scrollX, -child.top + child.scrollY)
            requestChildRectangleOnScreen(child, rect, true)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (portraitScrollRange > 0 || railScrollRange > 0) {
            info.isScrollable = true
            info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (railScrollRange > 0 &&
            (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        ) {
            val forward = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            val direction = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else -1
            val delta = if (forward) direction * width else -direction * width
            val target = (scrollX + delta).coerceIn(0, railScrollRange)
            if (target == scrollX) return false
            scrollTo(target, scrollY)
            return true
        }
        if (portraitScrollRange > 0 &&
            (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        ) {
            val delta = if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) height else -height
            val target = (scrollY + delta).coerceIn(0, portraitScrollRange)
            if (target == scrollY) return false
            scrollTo(scrollX, target)
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val slot = dragTargetSlot ?: return
        if (landscapeRail) {
            railSlotBounds(slot, width, height, slotBounds)
            val inset = 6 * density
            val radius = 20 * density
            canvas.drawRoundRect(
                slotBounds.left + inset, slotBounds.top + inset,
                slotBounds.right - inset, slotBounds.bottom - inset,
                radius, radius, highlightPaint,
            )
            return
        }
        if (portraitColumns < capacity) {
            portraitSlotBounds(slot, width, slotBounds)
            val inset = 6 * density
            val radius = 20 * density
            canvas.drawRoundRect(
                slotBounds.left + inset, slotBounds.top + inset,
                slotBounds.right - inset, slotBounds.bottom - inset,
                radius, radius, highlightPaint,
            )
            return
        }
        val contentWidth = width - paddingLeft - paddingRight
        if (contentWidth <= 0) return
        val start = slotOffset(slot, contentWidth)
        val end = slotOffset(slot + 1, contentWidth)
        val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - paddingRight - end else paddingLeft + start
        val inset = (6 * density).toInt()
        val radius = 20f * density
        val x = (left + inset).toFloat()
        canvas.drawRoundRect(
            x,
            paddingTop + inset.toFloat(),
            (left + end - start - inset).toFloat(),
            height - paddingBottom - inset.toFloat(),
            radius,
            radius,
            highlightPaint,
        )
    }

    internal fun setVisibleProfiles(serials: Set<Long>) {
        if (visibleProfileSerials == serials) return
        visibleProfileSerials = serials
        cancelDrag()
        for (index in 0 until childCount) {
            val tile = getChildAt(index) as? AppIconView ?: continue
            tile.setOnClickListener(null)
            tile.clearOptions()
            tile.bindFolderAccessibility(null, null, null)
            tile.bindWorkspaceAccessibility(null, null, null, null)
            tile.bindContent(null, "", "")
            tile.isEnabled = false
            tile.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        renderPage()
    }

    private fun profileVisible(serial: Long): Boolean = visibleProfileSerials?.contains(serial) != false

    /** Binds visible entries and their saved physical slots without repacking. */
    internal fun bind(
        entries: List<DockEntry>,
        folderContents: Map<Long, List<FolderPin>> = emptyMap(),
        savedSlots: Map<Int, dev.vladon.vesna.launcher.workspace.DockIdentity> = entries.mapIndexed { index, entry -> DockPages.globalSlot(index / capacity, index % capacity, capacity) to entry.identity }.toMap(),
    ) {
        this.entries = entries
        this.folderContents = folderContents
        this.slots = savedSlots
        currentPage = DockPages.coercePage(currentPage, pageCount)
        renderPage()
    }

    /** Re-renders the current dock page so notification dots follow the badge state (#200). */
    internal fun refreshNotificationDots() {
        renderPage()
    }

    /** Re-renders the current page so label typography follows (#173). */
    internal fun refreshLabelTypography(percent: Int, font: LabelFont) {
        labelFontScalePercent = percent
        labelFont = font
        renderPage()
    }

    internal fun applyWallpaperLabelColor(
        color: Int?,
        minimumContrast: Int,
        minimumToneDifference: Int = MIN_STYLE_TEXT_TONE_DIFFERENCE,
        referenceBackground: Int = homeLabelReferenceBackground(null),
    ) {
        if (wallpaperLabelColor == color && wallpaperLabelContrast == minimumContrast &&
            wallpaperLabelToneDifference == minimumToneDifference &&
            wallpaperLabelReferenceBackground == referenceBackground
        ) return
        wallpaperLabelColor = color
        wallpaperLabelContrast = minimumContrast
        wallpaperLabelToneDifference = minimumToneDifference
        wallpaperLabelReferenceBackground = referenceBackground
        for (i in 0 until childCount) {
            (getChildAt(i) as? AppIconView)?.setWallpaperLabelColor(color, minimumContrast, minimumToneDifference, referenceBackground)
        }
    }

    private fun sameGestureEntry(old: DockEntry?, next: DockEntry?): Boolean {
        if (old is DockEntry.App && next is DockEntry.App) {
            return old.pin.id == next.pin.id && old.pin.app.key == next.pin.app.key &&
                old.pin.app.isSavedActivity == next.pin.app.isSavedActivity &&
                old.pin.app.legacyReady == next.pin.app.legacyReady &&
                old.pin.swipeTarget == next.pin.swipeTarget && old.pin.swipeDownTarget == next.pin.swipeDownTarget
        }
        if (old is DockEntry.Folder && next is DockEntry.Folder) {
            if (old.folder != next.folder) return false
            val oldMembers = renderedFolderContents[old.folder.id].orEmpty()
            val newMembers = folderContents[next.folder.id].orEmpty()
            if (oldMembers.size != newMembers.size) return false
            for (index in oldMembers.indices) {
                val a = oldMembers[index]
                val b = newMembers[index]
                if (a.id != b.id || a.app.key != b.app.key ||
                    a.app.isSavedActivity != b.app.isSavedActivity || a.app.legacyReady != b.app.legacyReady
                ) return false
            }
            return true
        }
        return false
    }

    private fun renderPage() {
        if (appSwipeCandidate != null) appSwipeInterrupted = true
        val sameGeometry = renderedPage == currentPage && renderedCapacity == capacity
        val anchor = dragAnchor
        if (anchor != null) {
            val column = indexOfChild(anchor)
            val next = if (column in 0 until capacity) entryAtChild(column) else null
            if (!sameGeometry || next == null ||
                next is DockEntry.App && !profileVisible(next.pin.app.key.userSerial) ||
                !sameGestureEntry(anchor.tag as? DockEntry, next)
            ) cancelDrag()
        }
        val lastVisible = (0 until capacity).lastOrNull { entryAtChild(it) != null }
        val last = lastVisible ?: 0
        while (childCount > last + 1) removeViewAt(childCount - 1)
        for (column in 0..last) {
            val entry = entryAtChild(column)
            val visibleEntry = if (entry is DockEntry.App && !profileVisible(entry.pin.app.key.userSerial)) null else entry
            val existing = getChildAt(column)
            val reusable = if (visibleEntry == null) existing != null && existing !is AppIconView
                else existing is AppIconView && sameGeometry && sameGestureEntry(existing.tag as? DockEntry, visibleEntry)
            if (existing != null && !reusable) removeViewAt(column)
            if (visibleEntry == null) {
                val placeholder = if (reusable) existing!! else View(context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    isFocusable = false
                }
                placeholder.minimumHeight = if (lastVisible == null) minimumDockRowHeight else minimumTarget
                // A plain View with wrap-content otherwise consumes the full AT_MOST height.
                val params = placeholder.layoutParams as? LayoutParams
                if (params == null || params.width != 0 || params.height != placeholder.minimumHeight || params.weight != 1f) {
                    placeholder.layoutParams = LayoutParams(0, placeholder.minimumHeight, 1f)
                }
                if (!reusable) addView(placeholder, column)
                continue
            }
            val view = if (reusable) existing as AppIconView else AppIconView(context).apply {
                useWallpaperStyle()
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                this@DockView.addView(this, column)
            }
            view.tag = visibleEntry
            view.isEnabled = true
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            when (val entry = visibleEntry) {
                is DockEntry.App -> {
                    view.bind(entry.pin.app)
                    val slot = currentPage * DockPages.MAX_CAPACITY + column
                    view.bindFolderAccessibility(
                        null,
                        if (entry.pin.swipeTarget != null && onAppSwipe != null) ({ onAppSwipe?.invoke(slot, entry.pin, false) }) else null,
                        if (entry.pin.swipeDownTarget != null && onAppSwipe != null) ({ onAppSwipe?.invoke(slot, entry.pin, true) }) else null,
                    )
                    view.setOnClickListener { onAppClick?.invoke(entry.pin.app) }
                    view.bindOptions(
                        onOptions = { anchor -> onAppOptions?.invoke(entry.pin, anchor) },
                        onTouchHold = { anchor -> beginDrag(entry, anchor) },
                    )
                }
                is DockEntry.Folder -> {
                    val members = folderContents[entry.folder.id].orEmpty()
                    val visibleMembers = if (members.all { profileVisible(it.app.key.userSerial) }) members
                        else members.filter { profileVisible(it.app.key.userSerial) }
                    view.bindContent(
                        icon = if (entry.folder.swipeToOpen) {
                            visibleMembers.firstOrNull { it.id == entry.folder.firstMemberId }?.app?.icon
                                ?: FolderPreviewDrawable(resources, emptyList())
                        } else FolderPreviewDrawable(resources, visibleMembers),
                        label = entry.folder.title,
                        description = folderTileDescription(context, entry.folder, visibleMembers),
                    )
                    view.refreshFolderNotificationBadge(visibleMembers)
                    val folder = entry.folder
                    view.bindFolderAccessibility(
                        if (onFolderSwipe != null && folder.swipeToOpen) ({ onFolderSwipe?.invoke(folder, false) }) else null,
                        if (onFolderSwipe != null && !folder.swipeToOpen && folderHasSwipe(folder, false)) ({ onFolderSwipe?.invoke(folder, false) }) else null,
                        if (onFolderSwipe != null && folderHasSwipe(folder, true)) ({ onFolderSwipe?.invoke(folder, true) }) else null,
                        { !isLayoutLocked() },
                        if (onFolderRename != null) ({ onFolderRename?.invoke(folder) }) else null,
                        if (onFolderUngroup != null) ({ onFolderUngroup?.invoke(folder) }) else null,
                    )
                    view.setOnClickListener { onFolderClick?.invoke(entry.folder) }
                    view.bindOptions(
                        onOptions = { anchor -> onFolderOptions?.invoke(entry.folder, anchor) },
                        onTouchHold = { anchor -> beginDrag(entry, anchor) },
                    )
                }
            }
            view.setLabelTypography(labelFontScalePercent, labelFont)
            view.setWallpaperLabelColor(wallpaperLabelColor, wallpaperLabelContrast, wallpaperLabelToneDifference, wallpaperLabelReferenceBackground)
            view.artworkScale = iconScale
            applyTileLayout(view, visibleEntry)
        }
        renderedPage = currentPage
        renderedCapacity = capacity
        renderedFolderContents = folderContents
    }

    private fun applyTileLayout(view: AppIconView, entry: DockEntry) {
        val labels = when (entry) {
            is DockEntry.App -> showAppNames
            is DockEntry.Folder -> entry.folder.title.isNotBlank()
        }
        if (labels) view.setAppNameVisible(true) else view.findViewById<View>(R.id.app_label).visibility = GONE
        val verticalPadding = if (landscapeRail) 0 else iconTilePadding
        // Portrait label-free tiles reserve fixed padding instead of a font-scaled hidden text line.
        view.setPadding(view.paddingLeft, verticalPadding, view.paddingRight, if (!landscapeRail && !labels) verticalPadding * 2 else verticalPadding)
        view.minimumHeight = minimumTarget
        view.gravity = if (landscapeRail) Gravity.CENTER else Gravity.CENTER_HORIZONTAL
    }

    internal fun cancelDrag() {
        val anchor = dragAnchor ?: return
        endDrag(0f, 0f, cancelled = true, anchor)
    }

    private fun endDrag(x: Float, y: Float, cancelled: Boolean, anchor: View) {
        val entry = dragSource
        val moved = dragMoved
        dragSource = null
        dragAnchor = null
        dragTargetSlot = null
        dragMoved = false
        anchor.setOnTouchListener(null)
        anchor.alpha = 1f
        invalidate()
        if (entry == null) return
        onDragReleased?.invoke(x, y, moved, cancelled, entry, anchor)
    }
}
