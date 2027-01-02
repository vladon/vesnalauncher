package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.TextView
import android.view.GestureDetector
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_TONE_DIFFERENCE
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.settings.homeLabelReferenceBackground
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.WorkspacePosition
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The workspace: one [AppIconView] child per occupied cell of the [GridCanvas]
 * geometry adopted by [bind] ([GridCanvas.DEFAULT] until then).
 *
 * Touch model:
 * - tap launches an app or opens a folder; a long press on empty space opens the launcher menu; an upward
 *   fling, or a slow upward drag long enough, opens the drawer and a horizontal swipe selects an adjacent page;
 * - long-pressing an icon starts a drag session: the view dims the icon, reports
 *   progress in workspace-local coordinates and lets [HomeActivity] decide the drop
 *   target (grid cell or dock); highlights are drawn via [showDropHighlight];
 * - once an app drag passes the touch slop its pointer stream is promoted to this
 *   view, so page rebinds (edge dwell previews) cannot cancel the gesture; folder
 *   tiles and stationary holds keep the child-owned stream.
 */
class WorkspaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    var onAppClick: ((LauncherApp) -> Unit)? = null
    internal var onAppOptions: ((Int, LauncherApp, View) -> Unit)? = null
    internal var onBindAppAccessibility: ((Int, CellContent.App, AppIconView) -> Unit)? = null
    internal var onAppSwipeUp: ((Int, CellContent.App) -> Unit)? = null
    internal var onAppSwipeDown: ((Int, CellContent.App) -> Unit)? = null
    internal var onFolderSwipe: ((Int, Folder, Boolean) -> Unit)? = null

    /** A workspace cell was tapped: an app (launch) or a folder (open). */
    var onCellClick: ((CellContent) -> Unit)? = null
    var isLayoutLocked: () -> Boolean = { false }
    var labelFontScalePercent: Int = 100
    private var wallpaperLabelColor: Int? = null
    private var wallpaperLabelContrast = MIN_STYLE_TEXT_CONTRAST
    private var wallpaperLabelToneDifference = MIN_STYLE_TEXT_TONE_DIFFERENCE
    private var wallpaperLabelReferenceBackground = homeLabelReferenceBackground(null)
    var labelFont: LabelFont = LabelFont.INTER_MEDIUM
    internal var labelShadow = true
    internal var labelSingleLine = true
    var onEmptyAreaLongClick: (() -> Unit)? = null
    var onSwipeUp: (() -> Unit)? = null

    /** Creates the live host view for a committed widget (ENG-102 slice 2). */
    var widgetViewProvider: ((dev.vladon.vesna.launcher.data.WidgetEntity) -> View?)? = null
    internal var widgetCanAttach: ((dev.vladon.vesna.launcher.data.WidgetEntity) -> Boolean)? = null

    /** The long-press options for a placed widget (ENG-102 slice 2b). */
    var onWidgetOptions: ((dev.vladon.vesna.launcher.data.WidgetEntity, View) -> Unit)? = null

    // A hold opens widget options unless the finger moves beyond the touch slop.
    private var widgetDragEntity: dev.vladon.vesna.launcher.data.WidgetEntity? = null
    private var widgetDragArmed = false
    private var widgetDragActive = false
    private var widgetDragFromCell = -1

    /** The pending widget move: set by the options, consumed by the next cell tap. */
    var widgetMoveTarget: dev.vladon.vesna.launcher.data.WidgetEntity? = null
    var onWidgetMoveCellPicked: ((dev.vladon.vesna.launcher.data.WidgetEntity, Int) -> Unit)? = null

    internal var onWidgetResizeCommit: ((WidgetEntity, WidgetEntity, (Boolean) -> Unit) -> Unit)? = null
    internal var onWidgetResizeModeChanged: ((Boolean) -> Unit)? = null
    internal var onWidgetReconfigure: ((WidgetEntity) -> Unit)? = null
    internal var onWidgetSizeChanged: ((AppWidgetHostView, Int, Int) -> Unit)? = null
    internal var allowWidgetOverlapOnResize: () -> Boolean = { false }

    private class WidgetResizeSession(
        var widget: WidgetEntity,
        val info: AppWidgetProviderInfo,
        val canConfigure: Boolean,
        val cell: WidgetCellView,
        val previousAccessibilityImportance: Int,
        val layoutDirection: Int,
    ) {
        var preview: WidgetEntity? = null
        var pending: WidgetEntity? = null
        var edge: WidgetResizeEdge? = null
        var downX = 0f
        var downY = 0f
        var lastDelta = Int.MIN_VALUE
    }

    private data class ResizeAction(val id: Int, val label: Int, val edge: WidgetResizeEdge, val delta: Int)
    private val resizeActions = listOf(
        ResizeAction(R.id.widget_resize_left_expand, R.string.widget_resize_left_expand, WidgetResizeEdge.LEFT, -1),
        ResizeAction(R.id.widget_resize_left_shrink, R.string.widget_resize_left_shrink, WidgetResizeEdge.LEFT, 1),
        ResizeAction(R.id.widget_resize_right_expand, R.string.widget_resize_right_expand, WidgetResizeEdge.RIGHT, 1),
        ResizeAction(R.id.widget_resize_right_shrink, R.string.widget_resize_right_shrink, WidgetResizeEdge.RIGHT, -1),
        ResizeAction(R.id.widget_resize_top_expand, R.string.widget_resize_top_expand, WidgetResizeEdge.TOP, -1),
        ResizeAction(R.id.widget_resize_top_shrink, R.string.widget_resize_top_shrink, WidgetResizeEdge.TOP, 1),
        ResizeAction(R.id.widget_resize_bottom_expand, R.string.widget_resize_bottom_expand, WidgetResizeEdge.BOTTOM, 1),
        ResizeAction(R.id.widget_resize_bottom_shrink, R.string.widget_resize_bottom_shrink, WidgetResizeEdge.BOTTOM, -1),
    )
    private var widgetResize: WidgetResizeSession? = null
    private var resizeTouchConsumed = false
    private var resizeWasFocusable = false
    internal val isWidgetResizing: Boolean get() = widgetResize != null

    private val resizeFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.vesnaPaletteColor(R.attr.home_control_secondary)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
    }
    private val resizeBackingPaint by lazy {
        Paint(resizeFramePaint).apply {
            color = context.vesnaPaletteColor(R.attr.home_control_surface)
            strokeWidth = 4f * density
        }
    }
    private val resizeHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.vesnaPaletteColor(R.attr.home_control_secondary)
    }
    private val resizePencilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.vesnaPaletteColor(R.attr.workspace_page_primary)
    }
    private val resizePencil by lazy {
        context.getDrawable(R.drawable.ic_folder_edit)?.mutate()?.apply {
            setTint(context.vesnaPaletteColor(R.attr.home_control_surface))
        }
    }

    internal fun beginWidgetResize(widget: WidgetEntity, info: AppWidgetProviderInfo, canConfigure: Boolean): Boolean {
        if (isLayoutLocked() || widgetCanAttach?.invoke(widget) != true ||
            info.resizeMode and AppWidgetProviderInfo.RESIZE_BOTH == 0 ||
            boundWidgets.firstOrNull { it.id == widget.id } != widget
        ) return false
        val cell = findWidgetView(widget.id) ?: return false
        if (cell.getChildAt(0) !is AppWidgetHostView) return false
        endWidgetResize()
        widgetResize = WidgetResizeSession(widget, info, canConfigure, cell, cell.importantForAccessibility, layoutDirection)
        updateResizeGestureExclusion()
        cell.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        resizeWasFocusable = isFocusable
        isFocusable = true
        requestFocus()
        onWidgetResizeModeChanged?.invoke(true)
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        invalidate()
        return true
    }

    internal fun endWidgetResize() {
        val session = widgetResize ?: return
        widgetResize = null
        if (android.os.Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = emptyList()
        session.cell.importantForAccessibility = session.previousAccessibilityImportance
        isFocusable = resizeWasFocusable
        onWidgetResizeModeChanged?.invoke(false)
        requestLayout()
        invalidate()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }

    internal fun defaultWidgetSpans(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val padding = AppWidgetHostView.getDefaultPaddingForWidget(context, info.provider, null)
        fun span(target: Int, minimum: Int, pad: Int, cell: Int, fallback: Int): Int =
            if (target > 0) target
            else if (minimum > 0 && cell > 0) kotlin.math.ceil((minimum.toDouble() + pad) / cell).toInt().coerceAtLeast(1)
            else fallback
        val targetX = if (android.os.Build.VERSION.SDK_INT >= 31) info.targetCellWidth else 0
        val targetY = if (android.os.Build.VERSION.SDK_INT >= 31) info.targetCellHeight else 0
        return span(targetX, info.minWidth, padding.left + padding.right + 2 * cellHPadPx, lastCellW, 2) to
            span(targetY, info.minHeight, padding.top + padding.bottom + 2 * cellVPadPx, lastCellH, 2)
    }

    internal fun widgetResizeStillAllowed(expected: WidgetEntity, target: WidgetEntity, info: AppWidgetProviderInfo): Boolean {
        val session = widgetResize ?: return false
        val before = session.info
        return !isLayoutLocked() && widgetCanAttach?.invoke(expected) == true &&
            session.widget == expected && session.pending == target &&
            info.provider == before.provider && info.resizeMode == before.resizeMode &&
            info.minWidth == before.minWidth && info.minHeight == before.minHeight &&
            info.minResizeWidth == before.minResizeWidth && info.minResizeHeight == before.minResizeHeight &&
            (android.os.Build.VERSION.SDK_INT < 31 ||
                info.maxResizeWidth == before.maxResizeWidth && info.maxResizeHeight == before.maxResizeHeight)
    }

    private fun resizeSupports(session: WidgetResizeSession, edge: WidgetResizeEdge): Boolean {
        val axis = if (edge == WidgetResizeEdge.LEFT || edge == WidgetResizeEdge.RIGHT) {
            AppWidgetProviderInfo.RESIZE_HORIZONTAL
        } else AppWidgetProviderInfo.RESIZE_VERTICAL
        return session.info.resizeMode and axis != 0
    }

    private fun resizeRect(widget: WidgetEntity): RectF {
        val x = positionLeft(grid.columnOf(widget.cellIndex).toFloat(), widget.spanX, lastCellW)
        val y = gridTop + grid.rowOf(widget.cellIndex) * lastCellH
        return RectF(x.toFloat(), y.toFloat(),
            (x + (widget.spanX * lastCellW - 2 * cellHPadPx).coerceAtLeast(1)).toFloat(),
            (y + (widget.spanY * lastCellH - 2 * cellVPadPx).coerceAtLeast(1)).toFloat())
    }

    private fun resizePencilCenter(rect: RectF): Pair<Float, Float> =
        (rect.right - 24f * density).coerceAtLeast(rect.left + 24f * density) to
            (rect.bottom - 24f * density).coerceAtLeast(rect.top + 24f * density)

    private fun resizeHandleCenter(rect: RectF, edge: WidgetResizeEdge): Pair<Float, Float> = when (edge) {
        WidgetResizeEdge.LEFT -> rect.left to rect.centerY()
        WidgetResizeEdge.RIGHT -> rect.right to rect.centerY()
        WidgetResizeEdge.TOP -> rect.centerX() to rect.top
        WidgetResizeEdge.BOTTOM -> rect.centerX() to rect.bottom
    }

    private fun resizeHitCenter(rect: RectF, edge: WidgetResizeEdge): Pair<Float, Float> {
        val (x, y) = resizeHandleCenter(rect, edge)
        val dx = min(24f * density, width / 2f)
        val dy = min(24f * density, height / 2f)
        return x.coerceIn(dx, width - dx) to y.coerceIn(dy, height - dy)
    }

    // Keep system Back everywhere except the active handles at the screen edges.
    private fun updateResizeGestureExclusion() {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val session = widgetResize ?: return
        val rect = resizeRect(session.widget)
        val half = (24f * density).roundToInt()
        systemGestureExclusionRects = WidgetResizeEdge.entries.mapNotNull { edge ->
            if (!resizeSupports(session, edge)) return@mapNotNull null
            val (x, y) = resizeHitCenter(rect, edge)
            val cx = x.roundToInt()
            val cy = y.roundToInt()
            if (cx > half && cx < width - half) return@mapNotNull null
            Rect(cx - half, cy - half, cx + half, cy + half)
        }
    }

    private fun resizeCandidate(session: WidgetResizeSession, edge: WidgetResizeEdge, delta: Int): WidgetEntity? {
        val host = findWidgetView(session.widget.id)?.getChildAt(0) as? AppWidgetHostView
            ?: return null
        val result = resizeWidgetEdge(session.widget, grid, session.info, edge, delta,
            layoutDirection == LAYOUT_DIRECTION_RTL, lastCellW, lastCellH,
            host.paddingLeft + host.paddingRight + 2 * cellHPadPx,
            host.paddingTop + host.paddingBottom + 2 * cellVPadPx)
        if (allowWidgetOverlapOnResize()) return result
        val oldColumn = grid.columnOf(session.widget.cellIndex)
        val oldRow = grid.rowOf(session.widget.cellIndex)
        for (row in grid.rowOf(result.cellIndex) until grid.rowOf(result.cellIndex) + result.spanY) {
            for (column in grid.columnOf(result.cellIndex) until grid.columnOf(result.cellIndex) + result.spanX) {
                if (column in oldColumn until oldColumn + session.widget.spanX &&
                    row in oldRow until oldRow + session.widget.spanY) continue
                val cell = row * grid.columns + column
                if (isCellReserved(cell) || boundContent.any { (index, content) ->
                    when (content) {
                        is CellContent.WidgetCell -> content.widget.id != session.widget.id &&
                            column in grid.columnOf(index) until grid.columnOf(index) + content.widget.spanX &&
                            row in grid.rowOf(index) until grid.rowOf(index) + content.widget.spanY
                        is CellContent.App -> {
                            val x = content.exactX ?: grid.columnOf(index).toFloat()
                            val y = content.exactY ?: grid.rowOf(index).toFloat()
                            x < column + 1 && x + 1 > column && y < row + 1 && y + 1 > row
                        }
                        is CellContent.FolderCell -> {
                            val x = content.folder.exactX ?: grid.columnOf(index).toFloat()
                            val y = content.folder.exactY ?: grid.rowOf(index).toFloat()
                            x < column + 1 && x + 1 > column && y < row + 1 && y + 1 > row
                        }
                    }
                }) return null
            }
        }
        return result
    }

    private fun submitWidgetResize(session: WidgetResizeSession, candidate: WidgetEntity) {
        if (candidate == session.widget || session.pending != null || isLayoutLocked()) {
            session.preview = null
            requestLayout()
            invalidate()
            return
        }
        val commit = onWidgetResizeCommit ?: run {
            session.preview = null
            requestLayout()
            invalidate()
            return
        }
        session.pending = candidate
        session.preview = candidate
        commit(session.widget, candidate) { accepted ->
            if (widgetResize === session && session.pending == candidate) {
                session.pending = null
                if (accepted) {
                    session.widget = candidate
                    updateResizeGestureExclusion()
                    announceForAccessibility(context.getString(R.string.widget_resize_description, candidate.spanX, candidate.spanY))
                }
                val bound = boundWidgets.firstOrNull { it.id == candidate.id }
                session.preview = if (accepted && bound != candidate) candidate else null
                requestLayout()
                invalidate()
                sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            }
        }
    }

    private fun dispatchWidgetResizeTouch(event: MotionEvent): Boolean {
        val session = widgetResize
        if (session == null) {
            if (!resizeTouchConsumed) return false
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                resizeTouchConsumed = false
            }
            return true
        }
        if (isLayoutLocked()) {
            endWidgetResize()
            resizeTouchConsumed = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resizeTouchConsumed = true
                if (session.pending != null || session.preview != null) return true
                val rect = resizeRect(session.widget)
                val target = 24f * density
                if (session.canConfigure) {
                    val (x, y) = resizePencilCenter(rect)
                    if (abs(event.x - x) <= target && abs(event.y - y) <= target) {
                        onWidgetReconfigure?.invoke(session.widget)
                        return true
                    }
                }
                val edge = WidgetResizeEdge.entries.filter { resizeSupports(session, it) }.minByOrNull {
                    val (hitX, hitY) = resizeHitCenter(rect, it)
                    hypot(event.x - hitX, event.y - hitY)
                }
                if (edge != null) {
                    val (hitX, hitY) = resizeHitCenter(rect, edge)
                    if (abs(event.x - hitX) <= target && abs(event.y - hitY) <= target) {
                        session.edge = edge
                        session.downX = event.x
                        session.downY = event.y
                        session.lastDelta = 0
                        session.preview = session.widget
                        return true
                    }
                }
                if (!rect.contains(event.x, event.y)) endWidgetResize()
            }
            MotionEvent.ACTION_MOVE -> {
                val edge = session.edge ?: return true
                val horizontal = edge == WidgetResizeEdge.LEFT || edge == WidgetResizeEdge.RIGHT
                val size = if (horizontal) lastCellW else lastCellH
                if (size > 0) {
                    val delta = ((if (horizontal) event.x - session.downX else event.y - session.downY) / size).roundToInt()
                    if (delta == session.lastDelta) return true
                    session.lastDelta = delta
                    resizeCandidate(session, edge, delta)?.let {
                        if (session.preview != it) {
                            session.preview = it
                            requestLayout()
                            invalidate()
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                val edge = session.edge
                val candidate = session.preview
                session.edge = null
                resizeTouchConsumed = false
                if (edge != null && candidate != null) submitWidgetResize(session, candidate)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                session.edge = null
                if (session.pending == null) session.preview = null
                requestLayout()
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) resizeTouchConsumed = false
            }
        }
        return true
    }

    /** #228: the gesture-only desktop — the workspace exposes the drawer and
     *  the Home options as custom accessibility actions for TalkBack users. */
    var onGestureOpenDrawer: (() -> Unit)? = null
    var onGestureHomeOptions: (() -> Unit)? = null

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val resize = widgetResize
        if (resize != null) {
            info.contentDescription = context.getString(R.string.widget_resize_description, resize.widget.spanX, resize.widget.spanY)
            for (action in resizeActions.filter { resizeSupports(resize, it.edge) }) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(action.id, context.getString(action.label)))
            }
            if (resize.canConfigure) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                R.id.widget_resize_configure, context.getString(R.string.widget_settings)))
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                R.id.widget_resize_done, context.getString(R.string.widget_resize_done)))
            return
        }
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                AccessibilityNodeInfo.ACTION_CLICK,
                context.getString(R.string.a11y_open_drawer),
            ),
        )
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                AccessibilityNodeInfo.ACTION_LONG_CLICK,
                context.getString(R.string.a11y_home_options),
            ),
        )
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val resize = widgetResize
        if (resize != null) {
            if (action == R.id.widget_resize_done) { endWidgetResize(); return true }
            if (action == R.id.widget_resize_configure && resize.canConfigure) {
                onWidgetReconfigure?.invoke(resize.widget)
                return true
            }
            val spec = resizeActions.firstOrNull { it.id == action && resizeSupports(resize, it.edge) }
                ?: return super.performAccessibilityAction(action, arguments)
            if (resize.pending != null || resize.preview != null || isLayoutLocked()) return false
            val candidate = resizeCandidate(resize, spec.edge, spec.delta) ?: return false
            if (candidate == resize.widget) return false
            submitWidgetResize(resize, candidate)
            return true
        }
        when (action) {
            AccessibilityNodeInfo.ACTION_CLICK -> {
                onGestureOpenDrawer?.invoke()
                return true
            }
            AccessibilityNodeInfo.ACTION_LONG_CLICK -> {
                onGestureHomeOptions?.invoke()
                return true
            }
        }
        return super.performAccessibilityAction(action, arguments)
    }

    /** #183: a bound gesture was recognised on an empty Home cell. */
    var onGesture: ((dev.vladon.vesna.launcher.settings.GestureId) -> Unit)? = null
    internal var isGestureAssigned: ((GestureId) -> Boolean)? = null
    private fun gestureAssigned(id: GestureId): Boolean = isGestureAssigned?.invoke(id) ?: true
    private fun horizontalGestureAssigned(dx: Float): Boolean =
        if (dx < 0f) leftGestureAssigned ?: gestureAssigned(GestureId.SWIPE_LEFT).also { leftGestureAssigned = it }
        else rightGestureAssigned ?: gestureAssigned(GestureId.SWIPE_RIGHT).also { rightGestureAssigned = it }

    /** Test/inspection probe: the last gesture this view recognised. */
    internal var lastFiredGesture: dev.vladon.vesna.launcher.settings.GestureId? = null
        private set

    private fun fireGesture(gesture: dev.vladon.vesna.launcher.settings.GestureId) {
        lastFiredGesture = gesture
        onGesture?.invoke(gesture)
    }

    private var twoFingerActive = false
    private var twoFingerLifted = false
    private var twoFingerStartX0 = 0f
    private var twoFingerStartY0 = 0f
    private var twoFingerStartX1 = 0f
    private var twoFingerStartY1 = 0f
    private var twoFingerX0 = 0f
    private var twoFingerY0 = 0f
    private var twoFingerX1 = 0f
    private var twoFingerY1 = 0f
    private var twoFingerStartSpan = 0f
    private var twoFingerLastAngle = 0f
    private var twoFingerRotation = 0f
    private var twoFingerId0 = -1
    private var twoFingerId1 = -1

    private fun updateTwoFinger(event: MotionEvent) {
        val i0 = event.findPointerIndex(twoFingerId0)
        val i1 = event.findPointerIndex(twoFingerId1)
        if (i0 < 0 || i1 < 0) {
            twoFingerActive = false
            return
        }
        twoFingerX0 = event.getX(i0)
        twoFingerY0 = event.getY(i0)
        twoFingerX1 = event.getX(i1)
        twoFingerY1 = event.getY(i1)
        val angle = atan2(twoFingerY1 - twoFingerY0, twoFingerX1 - twoFingerX0)
        var change = angle - twoFingerLastAngle
        if (change > PI) change -= (2 * PI).toFloat()
        if (change < -PI) change += (2 * PI).toFloat()
        twoFingerRotation += change
        twoFingerLastAngle = angle
    }

    private fun resolveTwoFinger() {
        if (!twoFingerActive || twoFingerStartSpan <= dragSlop) return
        val dx0 = twoFingerX0 - twoFingerStartX0
        val dy0 = twoFingerY0 - twoFingerStartY0
        val dx1 = twoFingerX1 - twoFingerStartX1
        val dy1 = twoFingerY1 - twoFingerStartY1
        val dx = (dx0 + dx1) / 2f
        val dy = (dy0 + dy1) / 2f
        val swipe = if (dy0 * dy1 > 0f && abs(dy0) > dragSlop && abs(dy1) > dragSlop &&
            abs(dy) > abs(dx) * 1.5f
        ) abs(dy) / (TWO_FINGER_SWIPE_DP * density) else 0f
        val span = hypot(twoFingerX1 - twoFingerX0, twoFingerY1 - twoFingerY0)
        val pinch = abs(span / twoFingerStartSpan - 1f) / 0.15f
        val rotation = abs(twoFingerRotation) / TWO_FINGER_ROTATION_RADIANS
        val strongest = maxOf(swipe, pinch, rotation)
        if (strongest < 1f) return
        val gesture = when (strongest) {
            swipe -> if (dy < 0f) GestureId.TWO_FINGER_SWIPE_UP else GestureId.TWO_FINGER_SWIPE_DOWN
            pinch -> if (span < twoFingerStartSpan) GestureId.PINCH_IN else GestureId.PINCH_OUT
            else -> if (twoFingerRotation < 0f) GestureId.TWO_FINGER_ROTATE_COUNTERCLOCKWISE else GestureId.TWO_FINGER_ROTATE_CLOCKWISE
        }
        fireGesture(gesture)
    }

    private fun twoFingerGestureAllowed(): Boolean =
        !dragPromoted && !pageSwipe && !longPressed && !widgetDragArmed &&
            widgetMoveTarget == null && pageDownChild !is WidgetCellView

    /** Both taps must start on empty workspace; the action is chosen on the second UP. */
    private var lastDownEmpty = false
    private var doubleTapCandidate = false

    var onSwipePage: ((forward: Boolean) -> Unit)? = null
    internal var canOpenFeed: (() -> Boolean)? = null
    internal var canOpenFeedBeforeFirstPage: (() -> Boolean)? = null
    internal var onOpenFeed: (() -> Unit)? = null
    private var feedSwipe = false
    private var feedSwipeFromEdge = false

    /** Raw horizontal drag delta while a page swipe is in progress (#180 phase 2). */
    var onPageDrag: ((dx: Float) -> Unit)? = null

    /** Ends a page stream; only an uninterrupted UP is eligible to commit. */
    var onPageDragEnd: ((dx: Float, completed: Boolean) -> Unit)? = null
    internal var onPageDragAbandoned: (() -> Unit)? = null
    internal var onPageTouchDown: (() -> Boolean)? = null

    /** The displacement that commits a page swipe, in pixels. */
    internal val pageSwipeThresholdPx: Int
        get() = (PAGE_SWIPE_DP * density).toInt()

    internal fun pageSwipeContentDelta(dx: Float): Float =
        if (dx < 0f) -max(0f, -dx - dragSlop) else max(0f, dx - dragSlop)

    /** Opens folder options after a hold without drag, or from keyboard/accessibility. */
    var onFolderLongClick: ((Folder, View) -> Unit)? = null
    internal var onFolderRename: ((Folder) -> Unit)? = null
    internal var onFolderUngroup: ((Folder) -> Unit)? = null
    /** Reports movement and returns whether the currently bound page accepts folder drops. */
    internal var onFolderDragProgress: ((Float, Float) -> Boolean)? = null
    /** A null cell cancels the drop, including a release outside a valid target. */
    internal var onFolderDragReleased: ((Folder, Int?, Float, Float, Boolean) -> Unit)? = null

    /** The user lifted an icon by long-pressing it; a drag session has begun. */
    var onDragStarted: ((cell: Int, app: LauncherApp, anchor: View) -> Unit)? = null

    /** Drag progress in workspace-local coordinates. */
    var onDragProgress: ((Float, Float) -> Unit)? = null

    /**
     * The finger was released: [moved] is false when it never left the touch slop
     * (the item menu should open, anchored at [anchor]); [cancelled] is true when
     * the system cancelled the gesture (no commit, no menu).
     */
    var onDragReleased: ((x: Float, y: Float, moved: Boolean, cancelled: Boolean, app: LauncherApp, anchor: View) -> Unit)? =
        null

    private val density: Float get() = resources.displayMetrics.density
    internal var widgetCornerRadiusDp = WorkspacePreferences.DEFAULT_WIDGET_CORNER_RADIUS_DP
        private set

    internal fun updateWidgetCornerRadius(radiusDp: Int) {
        val next = radiusDp.coerceIn(0, WorkspacePreferences.MAX_WIDGET_CORNER_RADIUS_DP)
        if (widgetCornerRadiusDp == next) return
        widgetCornerRadiusDp = next
        for (index in 0 until childCount) {
            (getChildAt(index) as? WidgetCellView)?.cornerRadiusDp = next
        }
    }

    internal var workspacePaddingHorizontalDp = 0
        private set
    internal var workspacePaddingVerticalDp = 0
        private set

    internal fun setWorkspacePadding(horizontalDp: Int, verticalDp: Int) {
        if (workspacePaddingHorizontalDp == horizontalDp && workspacePaddingVerticalDp == verticalDp) return
        endWidgetResize()
        cancelDrag()
        showSubgridPreview(null)
        workspacePaddingHorizontalDp = horizontalDp
        workspacePaddingVerticalDp = verticalDp
        requestLayout()
        invalidate()
    }

    private fun gridInsetXFor(expectedGrid: GridCanvas, horizontalPaddingDp: Int): Int =
        (gutterPx + (horizontalPaddingDp * density).roundToInt())
            .coerceAtMost((measuredWidth - paddingLeft - paddingRight - expectedGrid.columns).coerceAtLeast(0) / 2)
    private fun gridInsetYFor(expectedGrid: GridCanvas, verticalPaddingDp: Int): Int =
        (gutterPx + (verticalPaddingDp * density).roundToInt())
            .coerceAtMost((measuredHeight - paddingTop - paddingBottom - expectedGrid.rows).coerceAtLeast(0) / 2)
    private val gridInsetX: Int get() = gridInsetXFor(grid, workspacePaddingHorizontalDp)
    private val gridInsetY: Int get() = gridInsetYFor(grid, workspacePaddingVerticalDp)
    private val gridLeft: Int get() = paddingLeft + gridInsetX
    private val gridTop: Int get() = paddingTop + gridInsetY
    private val gutterPx: Int
        get() = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) (8 * density).toInt() else 0
    private val cellHPadPx: Int
        get() = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) (4 * density).toInt() else 0
    private val cellVPadPx: Int
        get() = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) (4 * density).toInt() else 0
    private val dragSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var boundContent: Map<Int, CellContent> = emptyMap()
    private var boundWidgets: List<WidgetEntity> = emptyList()
    private var boundFolderContents: Map<Long, List<FolderPin>> = emptyMap()

    /** Geometry every measure, draw and hit test resolves against. */
    private var grid: GridCanvas = GridCanvas.DEFAULT
    private var visibleProfileSerials: Set<Long>? = null
    private var boundDragPagePreview = false
    private val scaleGeometrySample by lazy(LazyThreadSafetyMode.NONE) {
        AppIconView(context).apply { useWallpaperStyle() }
    }

    internal var showAppNames = true
        set(value) {
            if (field == value) return
            field = value
            for (index in 0 until childCount) {
                val view = getChildAt(index) as? AppIconView ?: continue
                if (boundContent[view.tag as Int] is CellContent.App) view.setAppNameVisible(value)
            }
        }

    /** Scales only the artwork of every tile; cells, labels and touch targets keep their size. */
    internal var iconScale = 1f
        set(value) {
            if (field == value) return
            field = value
            for (index in 0 until childCount) (getChildAt(index) as? AppIconView)?.artworkScale = value
        }

    private var lastCellW = 0
    private var lastCellH = 0
    private var lastGridLeft = Int.MIN_VALUE
    private var lastGridTop = Int.MIN_VALUE
    private var lastResolvedLayoutDirection = layoutDirection

    // Active drag-and-drop state. While a drag is running the grid intercepts the
    // gesture and the swipe-up detector is bypassed.
    private var dragContent: CellContent? = null
    private var dragAnchor: View? = null
    private var dragTargetPosition: WorkspacePosition? = null
    private var previewPositions: Map<Int, WorkspacePosition> = emptyMap()
    private var dragMoved = false

    /** True once a lifted tile's pointer stream was promoted to this view. */
    private var dragPromoted = false

    internal val isDragging: Boolean get() = dragAnchor != null
    internal val draggingFolder: Folder? get() = (dragContent as? CellContent.FolderCell)?.folder
    internal var reservedCellsMask: Long = 0L
        set(value) {
            if (field == value) return
            field = value
            val target = dragTargetPosition
            if (widgetDragEntity == null && !grid.subgrid && target != null && grid.cellForPosition(target.x, target.y)?.let(::isCellReserved) == true) showDropHighlight(null)
        }

    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(context.vesnaPaletteColor(R.attr.workspace_page_primary), HIGHLIGHT_ALPHA)
        style = Paint.Style.FILL
    }

    // Observe the whole stream, whether an app child or the empty grid owns it.
    private var downX = 0f
    private var downY = 0f
    private var pageSwipe = false
    private var pageSwipeDirection = 0
    private var horizontalGesture = false
    private var leftGestureAssigned: Boolean? = null
    private var rightGestureAssigned: Boolean? = null
    private var pageSwipeInterrupted = false
    private var pageSwipeEndSent = false
    private var pendingPageSwipe = false
    private var pendingPageDx = 0f
    private var pageDownChild: View? = null
    private var pinSwipeCandidate: CellContent.App? = null
    private var folderSwipeCandidate: CellContent.FolderCell? = null
    private var folderSwipeCell = -1
    private var folderSwipeClaimed = false
    private var folderSwipeDown = false
    private var folderSwipeInterrupted = false
    private var pinSwipeCell = -1
    private var pinSwipeClaimed = false
    private var pinSwipeDown = false
    private var pinSwipeInterrupted = false
    private var downOnApp = false
    private var unboundAppSwipe = false
    private var staleAppSwipe = false
    private var deferredPageTouches: MutableList<MotionEvent>? = null
    private var discardPageTouchUntilEnd = false
    private var pageTouchActive = false
    private var longPressed = false

    /** The fast swipe-up path already answered this gesture. */
    private var swipeUpSent = false

    /** True when the DOWN landed on the empty grid, whose own long press opens the launcher menu. */
    private var emptyAreaPressed = false

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                doubleTapCandidate = lastDownEmpty && pageDownChild == null && !dragPromoted && !longPressed
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float,
            ): Boolean {
                val dx = abs(e2.x - (e1?.x ?: e2.x))
                if (velocityY < -FLING_VELOCITY && dx < MAX_FLING_DRIFT_DP * density) {
                    swipeUpSent = true
                    return true
                }
                return false
            }
        },
    )

    init {
        setWillNotDraw(false) // The grid paints the drag target behind its children.
        // Long press on any empty part of the grid.
        isLongClickable = true
        setOnLongClickListener {
            longPressed = true
            // In the widget-move pick mode a long press selects the cell
            // instead of opening the empty-area menu.
            if (widgetMoveTarget == null) onEmptyAreaLongClick?.invoke()
            true
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (widgetResize != null || resizeTouchConsumed) return dispatchWidgetResizeTouch(ev)
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            discardPageTouchUntilEnd = false
            pinSwipeCandidate = null
            folderSwipeCandidate = null
            folderSwipeClaimed = false
            folderSwipeInterrupted = false
            if (onPageTouchDown?.invoke() == true && deferredPageTouches == null) deferredPageTouches = mutableListOf()
            pageTouchActive = true
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pageTouchActive = false
        }
        if (discardPageTouchUntilEnd) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) discardPageTouchUntilEnd = false
            return true
        }
        deferredPageTouches?.let {
            it.add(MotionEvent.obtain(ev))
            return true
        }
        if (widgetDragActive && action != MotionEvent.ACTION_DOWN) return super.dispatchTouchEvent(ev)
        if (staleAppSwipe && action != MotionEvent.ACTION_DOWN) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                unboundAppSwipe = false
                staleAppSwipe = false
                twoFingerActive = false
            }
            return true
        }
        if (action == MotionEvent.ACTION_CANCEL) twoFingerActive = false
        if (action == MotionEvent.ACTION_POINTER_UP && twoFingerActive && ev.pointerCount == 2) {
            updateTwoFinger(ev)
            twoFingerLifted = true
        }
        if (action == MotionEvent.ACTION_UP) {
            if (twoFingerGestureAllowed()) resolveTwoFinger()
            twoFingerActive = false
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) doubleTapCandidate = false
        if (folderSwipeClaimed && action != MotionEvent.ACTION_DOWN) {
            val candidate = folderSwipeCandidate
            val distance = if (folderSwipeDown) ev.y - downY else downY - ev.y
            if (action == MotionEvent.ACTION_POINTER_DOWN || candidate == null ||
                boundContent[folderSwipeCell] != candidate ||
                (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) &&
                (distance < max(dragSlop.toFloat(), 32f * density) || abs(ev.x - downX) >= distance / 2f)
            ) folderSwipeInterrupted = true
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                folderSwipeCandidate = null
                folderSwipeClaimed = false
                if (action == MotionEvent.ACTION_UP && !folderSwipeInterrupted && candidate != null) {
                    onFolderSwipe?.invoke(folderSwipeCell, candidate.folder, folderSwipeDown)
                }
            }
            return true
        }
        if (pinSwipeClaimed && action != MotionEvent.ACTION_DOWN) {
            if (action == MotionEvent.ACTION_POINTER_DOWN) pageSwipeInterrupted = true
            val pinCandidate = pinSwipeCandidate
            val distance = if (pinSwipeDown) ev.y - downY else downY - ev.y
            if (action == MotionEvent.ACTION_POINTER_DOWN || pinCandidate == null ||
                boundContent[pinSwipeCell] != pinCandidate ||
                (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) &&
                (distance < max(dragSlop.toFloat(), 32f * density) || abs(ev.x - downX) >= distance / 2f)
            ) pinSwipeInterrupted = true
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                pinSwipeCandidate = null
                pinSwipeClaimed = false
                if (action == MotionEvent.ACTION_UP && !pageSwipeInterrupted && !pinSwipeInterrupted && pinCandidate != null) {
                    if (pinSwipeDown) onAppSwipeDown?.invoke(pinSwipeCell, pinCandidate)
                    else onAppSwipeUp?.invoke(pinSwipeCell, pinCandidate)
                }
            }
            return true
        }
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.x
            downY = ev.y
            pageSwipe = false
            pageSwipeDirection = 0
            horizontalGesture = false
            leftGestureAssigned = null
            rightGestureAssigned = null
            doubleTapCandidate = false
            twoFingerActive = false
            twoFingerLifted = false
            feedSwipe = false
            feedSwipeFromEdge = false
            pageSwipeInterrupted = false
            pageSwipeEndSent = false
            pendingPageSwipe = false
            pageDownChild = null
            for (index in childCount - 1 downTo 0) {
                val child = getChildAt(index)
                if (child.visibility == View.VISIBLE && ev.x >= child.left && ev.x < child.right &&
                    ev.y >= child.top && ev.y < child.bottom
                ) {
                    pageDownChild = child
                    break
                }
            }
            val appCell = pageDownChild?.tag as? Int
            folderSwipeCell = appCell ?: -1
            folderSwipeCandidate = appCell?.let { boundContent[it] as? CellContent.FolderCell }
            val app = appCell?.let { boundContent[it] as? CellContent.App }
            downOnApp = app != null
            pinSwipeCell = appCell ?: -1
            pinSwipeCandidate = if (app != null && app.pinId != null) app else null
            pinSwipeClaimed = false
            pinSwipeDown = false
            pinSwipeInterrupted = false
            unboundAppSwipe = false
            staleAppSwipe = false
            longPressed = false
            swipeUpSent = false
            emptyAreaPressed = false
            dragPromoted = false
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            // A different finger may occupy index zero later in this stream.
            val downOnFolder = folderSwipeCandidate != null
            folderSwipeCandidate = null
            pageSwipeInterrupted = true
            cancelPendingPageSwipe()
            if ((downOnApp || downOnFolder) && !pageSwipe && !dragPromoted && !widgetDragArmed) {
                unboundAppSwipe = true
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                gestureDetector.onTouchEvent(cancel)
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            if (pageSwipe && !feedSwipe && !pageSwipeEndSent) {
                pageSwipeEndSent = true
                onPageDragEnd?.invoke(ev.getX(0) - downX, false)
            }
            if (twoFingerGestureAllowed() && ev.pointerCount == 2 && !twoFingerLifted) {
                twoFingerActive = true
                twoFingerId0 = ev.getPointerId(0)
                twoFingerId1 = ev.getPointerId(1)
                twoFingerStartX0 = ev.getX(0)
                twoFingerStartY0 = ev.getY(0)
                twoFingerStartX1 = ev.getX(1)
                twoFingerStartY1 = ev.getY(1)
                twoFingerStartSpan = hypot(twoFingerStartX1 - twoFingerStartX0, twoFingerStartY1 - twoFingerStartY0)
                twoFingerLastAngle = atan2(twoFingerStartY1 - twoFingerStartY0, twoFingerStartX1 - twoFingerStartX0)
                twoFingerRotation = 0f
                updateTwoFinger(ev)
                super.cancelLongPress()
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                gestureDetector.onTouchEvent(cancel)
                cancel.recycle()
            } else {
                twoFingerActive = false
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            // Android keeps the empty grid's long press pending until the pointer leaves the
            // whole view, so a slow swipe must end it as soon as it passes the slop. A tile's
            // own long press keeps Android's tolerance for a finger that wanders while holding.
            if (emptyAreaPressed && !longPressed && hypot(ev.x - downX, ev.y - downY) > dragSlop) {
                super.cancelLongPress()
            }
            if (twoFingerActive && !twoFingerLifted && ev.pointerCount == 2) updateTwoFinger(ev)
            if (!longPressed && !pageSwipe && !pageSwipeInterrupted && !widgetDragArmed && !unboundAppSwipe) {
                val signedDx = ev.x - downX
                val dx = abs(signedDx)
                val horizontal = dx > dragSlop && dx > abs(ev.y - downY) * 1.5f
                if (horizontal) {
                    val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
                    val distanceFromStart = if (rtl) width - downX else downX
                    val previous = (signedDx > 0f) != rtl
                    val edgeFeedCandidate = previous && distanceFromStart <= 48f * density &&
                        widgetMoveTarget == null && canOpenFeed?.invoke() == true
                    val assignedHorizontal = !edgeFeedCandidate && !pendingPageSwipe && pageDownChild !is WidgetCellView &&
                        horizontalGestureAssigned(signedDx)
                    val feedCandidate = edgeFeedCandidate || (!assignedHorizontal && !pendingPageSwipe && previous &&
                        widgetMoveTarget == null && canOpenFeedBeforeFirstPage?.invoke() == true)
                    val child = pageDownChild
                    val keepTileHold = !emptyAreaPressed && child != null &&
                        (child is WidgetCellView || (!feedCandidate &&
                            ev.eventTime - ev.downTime >= ViewConfiguration.getTapTimeout())) &&
                        dx < pageSwipeThresholdPx &&
                        ev.x >= child.left && ev.x < child.right && ev.y >= child.top && ev.y < child.bottom
                    if (keepTileHold) {
                        if (feedCandidate) {
                            cancelPendingPageSwipe()
                        } else if (!assignedHorizontal) {
                            pendingPageSwipe = true
                            pendingPageDx = signedDx
                            onPageDrag?.invoke(signedDx)
                        } else cancelPendingPageSwipe()
                    } else {
                        pageSwipe = true
                        pageSwipeDirection = if (signedDx < 0f) -1 else 1
                        feedSwipe = feedCandidate
                        feedSwipeFromEdge = edgeFeedCandidate
                        horizontalGesture = assignedHorizontal
                        if (feedSwipe || horizontalGesture) cancelPendingPageSwipe() else pendingPageSwipe = false
                        val cancel = MotionEvent.obtain(ev)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        gestureDetector.onTouchEvent(cancel)
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                } else if (pendingPageSwipe) {
                    if (abs(ev.y - downY) > dx * 1.5f) cancelPendingPageSwipe()
                    else {
                        pendingPageDx = signedDx
                        onPageDrag?.invoke(signedDx)
                    }
                }
            }
        }
        val child = pageDownChild
        val keepVerticalTileHold = action == MotionEvent.ACTION_MOVE && child != null &&
            child.visibility == View.VISIBLE && ev.x >= child.left && ev.x < child.right &&
            ev.y >= child.top && ev.y < child.bottom &&
            ev.eventTime - ev.downTime >= ViewConfiguration.getTapTimeout() &&
            abs(downY - ev.y) < pageSwipeThresholdPx
        val folderCandidate = folderSwipeCandidate
        if ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) &&
            !keepVerticalTileHold && !pageSwipe && !pageSwipeInterrupted && !folderSwipeInterrupted &&
            !longPressed && !widgetDragArmed && !dragPromoted && onFolderSwipe != null && folderCandidate != null &&
            boundContent[folderSwipeCell] == folderCandidate
        ) {
            val vertical = ev.y - downY
            val distance = abs(vertical)
            if (distance >= max(dragSlop.toFloat(), 32f * density) &&
                abs(ev.x - downX) < distance / 2f && folderHasSwipe(folderCandidate.folder, vertical > 0)
            ) {
                folderSwipeDown = vertical > 0
                folderSwipeClaimed = true
                cancelPendingPageSwipe()
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                gestureDetector.onTouchEvent(cancel)
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
        }
        if (folderSwipeClaimed) {
            if (action == MotionEvent.ACTION_UP) {
                folderSwipeCandidate = null
                folderSwipeClaimed = false
                if (folderCandidate != null && boundContent[folderSwipeCell] == folderCandidate) {
                    onFolderSwipe?.invoke(folderSwipeCell, folderCandidate.folder, folderSwipeDown)
                }
            }
            return true
        }
        val pinCandidate = pinSwipeCandidate
        if ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) && !keepVerticalTileHold && !pinSwipeClaimed && !pageSwipe &&
            !pageSwipeInterrupted && !pinSwipeInterrupted && !longPressed && !widgetDragArmed &&
            pinCandidate != null && boundContent[pinSwipeCell] == pinCandidate
        ) {
            val vertical = ev.y - downY
            val distance = abs(vertical)
            if ((if (vertical > 0) pinCandidate.swipeDownTarget else pinCandidate.swipeTarget) != null &&
                distance >= max(dragSlop.toFloat(), 32f * density) && abs(ev.x - downX) < distance / 2f
            ) {
                pinSwipeDown = vertical > 0
                pinSwipeClaimed = true
                cancelPendingPageSwipe()
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                gestureDetector.onTouchEvent(cancel)
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
        }
        if (pinSwipeClaimed) {
            if (action == MotionEvent.ACTION_UP) {
                pinSwipeCandidate = null
                pinSwipeClaimed = false
                if (pinCandidate != null && boundContent[pinSwipeCell] == pinCandidate) {
                    if (pinSwipeDown) onAppSwipeDown?.invoke(pinSwipeCell, pinCandidate)
                    else onAppSwipeUp?.invoke(pinSwipeCell, pinCandidate)
                }
            }
            return true
        }
        if ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) && downOnApp &&
            !keepVerticalTileHold && !unboundAppSwipe && !pageSwipe && !pageSwipeInterrupted && !longPressed && !widgetDragArmed
        ) {
            val distance = abs(ev.y - downY)
            if (distance >= max(dragSlop.toFloat(), 32f * density) && abs(ev.x - downX) < distance / 2f) {
                unboundAppSwipe = true
                staleAppSwipe = pinSwipeInterrupted || pinCandidate != null && boundContent[pinSwipeCell] != pinCandidate
                cancelPendingPageSwipe()
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                if (staleAppSwipe) gestureDetector.onTouchEvent(cancel)
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
        }
        if ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) &&
            folderCandidate != null && !keepVerticalTileHold && !unboundAppSwipe &&
            !pageSwipe && !pageSwipeInterrupted && !longPressed && !widgetDragArmed && !dragPromoted
        ) {
            val distance = abs(ev.y - downY)
            if (distance >= max(dragSlop.toFloat(), 32f * density) && abs(ev.x - downX) < distance / 2f) {
                unboundAppSwipe = true
                staleAppSwipe = folderSwipeInterrupted || boundContent[folderSwipeCell] != folderCandidate
                cancelPendingPageSwipe()
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                if (staleAppSwipe) gestureDetector.onTouchEvent(cancel)
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
        }
        if (staleAppSwipe) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                unboundAppSwipe = false
                staleAppSwipe = false
                twoFingerActive = false
            }
            return true
        }
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && pendingPageSwipe) {
            cancelPendingPageSwipe()
        }
        if (dragPromoted) {
            // The stream belongs to this view: children may be rebound or removed
            // mid-drag, so the remaining MOVE/UP/CANCEL must never reach one.
            when (action) {
                MotionEvent.ACTION_MOVE -> reportDragProgress(ev.x, ev.y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    dragAnchor?.let { endDrag(ev.x, ev.y, cancelled = action == MotionEvent.ACTION_CANCEL, anchor = it) }
                // A second finger cancels the session; the stream is still swallowed
                // until it fully terminates so no residual event finds a new child.
                MotionEvent.ACTION_POINTER_DOWN -> cancelDrag()
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) dragPromoted = false
            return true
        }
        if (pageSwipe) {
            // Once intercepted, consume the rest of the stream even if it cannot page.
            if ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) && !pageSwipeInterrupted) {
                val dx = ev.x - downX
                val direction = if (dx < 0f) -1 else if (dx > 0f) 1 else 0
                if (direction != 0 && direction != pageSwipeDirection) {
                    pageSwipeDirection = direction
                    if (feedSwipe && ((dx < 0f) != (layoutDirection == LAYOUT_DIRECTION_RTL))) {
                        feedSwipe = false
                        feedSwipeFromEdge = false
                    }
                    if (!feedSwipe) {
                        val assigned = pageDownChild !is WidgetCellView && horizontalGestureAssigned(dx)
                        if (assigned && !horizontalGesture) {
                            val abandoned = onPageDragAbandoned
                            if (abandoned != null) abandoned() else onPageDragEnd?.invoke(dx, false)
                        }
                        horizontalGesture = assigned
                    }
                }
                if (action == MotionEvent.ACTION_MOVE && !feedSwipe && !horizontalGesture) onPageDrag?.invoke(dx)
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                val dx = ev.x - downX
                if (horizontalGesture) {
                    val gesture = if (dx < 0f) GestureId.SWIPE_LEFT else GestureId.SWIPE_RIGHT
                    if (action == MotionEvent.ACTION_CANCEL || pageSwipeInterrupted || gestureAssigned(gesture)) {
                        if (action == MotionEvent.ACTION_UP && !pageSwipeInterrupted &&
                            abs(dx) >= PAGE_SWIPE_DP * density && abs(dx) > abs(ev.y - downY) * 1.5f
                        ) fireGesture(gesture)
                        return true
                    }
                    horizontalGesture = false
                }
                if (feedSwipe) {
                    if (action == MotionEvent.ACTION_UP && !pageSwipeInterrupted &&
                        abs(dx) >= PAGE_SWIPE_DP * density &&
                        abs(dx) > abs(ev.y - downY) * 1.5f &&
                        ((dx > 0f) != (layoutDirection == LAYOUT_DIRECTION_RTL)) &&
                        (if (feedSwipeFromEdge) canOpenFeed?.invoke() == true else canOpenFeedBeforeFirstPage?.invoke() == true)
                    ) {
                        onOpenFeed?.invoke()
                    }
                    return true
                }
                val completed = action == MotionEvent.ACTION_UP && !pageSwipeInterrupted
                if (!pageSwipeEndSent) {
                    pageSwipeEndSent = true
                    val end = onPageDragEnd
                    if (end != null) {
                        end(dx, completed)
                    } else if (completed && abs(dx) >= PAGE_SWIPE_DP * density) {
                        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
                        onSwipePage?.invoke((dx < 0f) != rtl)
                    }
                }
            }
            return true
        }
        // In the widget-move pick mode the tap belongs to the pick, not to the
        // empty-grid gesture pipeline. The pick commits on the DOWN, which is
        // the one event reliably delivered to the view while the empty-area
        // long-click is gated off.
        if (widgetMoveTarget != null) {
            if (action == MotionEvent.ACTION_DOWN) {
                val target = widgetMoveTarget
                widgetMoveTarget = null
                isLongClickable = true
                val cell = cellAtLocal(ev.x, ev.y)
                if (cell != null && target != null) {
                    onWidgetMoveCellPicked?.invoke(target, cell)
                }
            }
            return super.dispatchTouchEvent(ev)
        }
        if (widgetMoveTarget == null && !widgetDragArmed && !widgetDragActive && !longPressed && !pageSwipeInterrupted && pageDownChild !is WidgetCellView) gestureDetector.onTouchEvent(ev)
        if (action == MotionEvent.ACTION_UP && !widgetDragArmed && !widgetDragActive && doubleTapCandidate && emptyAreaPressed && !longPressed && !pageSwipeInterrupted) {
            val dx = ev.x - downX
            val dy = ev.y - downY
            val distance = max(dragSlop.toFloat(), PAGE_SWIPE_DP * density)
            val gesture = when {
                abs(dy) >= distance && abs(dx) < MAX_FLING_DRIFT_DP * density ->
                    if (dy < 0f) GestureId.DOUBLE_TAP_SWIPE_UP else GestureId.DOUBLE_TAP_SWIPE_DOWN
                hypot(dx, dy) <= dragSlop -> GestureId.DOUBLE_TAP
                else -> null
            }
            if (gesture != null && gestureAssigned(gesture)) {
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                fireGesture(gesture)
                return true
            }
        }
        if (action == MotionEvent.ACTION_UP && !widgetDragArmed && !widgetDragActive && !longPressed && !swipeUpSent && pageDownChild !is WidgetCellView) swipeUpSent = longSwipeUp(ev)
        if (action == MotionEvent.ACTION_UP && !widgetDragArmed && !widgetDragActive && swipeUpSent && !pageSwipeInterrupted && pageDownChild !is WidgetCellView) {
            if (downOnApp && !unboundAppSwipe) {
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                unboundAppSwipe = true
            }
            onSwipeUp?.invoke()
        }
        if (action == MotionEvent.ACTION_UP && !widgetDragArmed && !widgetDragActive && !longPressed && !swipeUpSent && !pageSwipeInterrupted && pageDownChild !is WidgetCellView) longSwipeDown(ev)
        if (unboundAppSwipe) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) unboundAppSwipe = false
            return true
        }
        val alreadyPromoted = dragPromoted
        val handled = super.dispatchTouchEvent(ev)
        if (!alreadyPromoted && dragPromoted) {
            // The child listener promoted a drag during that move: cancel the
            // old target now that its dispatch has unwound. Its listener is gone, so
            // this cancel cannot end the active session.
            val cancel = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        if (action == MotionEvent.ACTION_DOWN) lastDownEmpty = emptyAreaPressed
        return handled
    }

    private fun cancelPendingPageSwipe() {
        if (!pendingPageSwipe) return
        pendingPageSwipe = false
        onPageDragEnd?.invoke(pendingPageDx, false)
    }

    internal fun cancelPageSwipe() {
        pendingPageSwipe = false
        if (pageTouchActive && !pageSwipe && deferredPageTouches == null) {
            val cancel = MotionEvent.obtain(0L, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            gestureDetector.onTouchEvent(cancel)
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        deferredPageTouches?.let { events ->
            events.forEach(MotionEvent::recycle)
            deferredPageTouches = null
            discardPageTouchUntilEnd = true
        }
        if (pageTouchActive) discardPageTouchUntilEnd = true
        twoFingerActive = false
        doubleTapCandidate = false
        pageSwipeInterrupted = true
        pageSwipeEndSent = true
    }

    internal fun resumeDeferredPageTouches() {
        val events = deferredPageTouches ?: return
        deferredPageTouches = null
        for (event in events) {
            try {
                dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    // Translate the anchor by the finger's displacement, even when held on another cell of the widget.
    private fun widgetDropCell(x: Float, y: Float): Int? = cellAtLocal(
        gridLeft + (orientedColumn(widgetDragFromCell) + .5f) * lastCellW + (x - downX),
        gridTop + (grid.rowOf(widgetDragFromCell) + .5f) * lastCellH + (y - downY),
    )

    private fun reportWidgetDragProgress(x: Float, y: Float) {
        val entity = widgetDragEntity ?: return
        if (max(abs(x - downX), abs(y - downY)) > dragSlop) widgetDragActive = true
        if (!widgetDragActive) return
        val cell = widgetDropCell(x, y)
        showDropHighlight(if (cell != null && cell != entity.cellIndex) cell else null)
    }

    /** Opens options for a hold, or moves a dragged widget to a different cell. */
    private fun finishWidgetDrag(x: Float, y: Float, cancelled: Boolean) {
        val entity = widgetDragEntity
        val fromCell = widgetDragFromCell
        val moved = widgetDragActive || max(abs(x - downX), abs(y - downY)) > dragSlop
        widgetDragEntity = null
        widgetDragArmed = false
        widgetDragActive = false
        showDropHighlight(null)
        if (cancelled || entity == null) return
        if (!moved) {
            findWidgetView(entity.id)?.let { onWidgetOptions?.invoke(entity, it) }
        } else {
            val cell = widgetDropCell(x, y)
            if (cell != null && cell != fromCell) {
                onWidgetMoveCellPicked?.invoke(entity, cell)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Only the empty grid reaches this path; a tile owns and consumes its own stream.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) emptyAreaPressed = true
        return super.onTouchEvent(event)
    }

    /** A slow upward drag opens the drawer as well, once it has travelled far enough. */
    private fun longSwipeUp(up: MotionEvent): Boolean {
        val drift = abs(up.x - downX)
        // A short workspace, such as landscape or split screen, asks for half of its height instead,
        // but never less than the touch slop, so a tap never opens the drawer.
        val distance = max(
            dragSlop.toFloat(),
            min(SWIPE_UP_DISTANCE_DP * density, (height - paddingTop - paddingBottom) / 2f),
        )
        return !pageSwipeInterrupted && downY - up.y >= distance && drift < MAX_FLING_DRIFT_DP * density
    }

    /** #183: the slow downward drag on an empty grid fires the bound swipe-down gesture. */
    private fun longSwipeDown(up: MotionEvent) {
        val drift = abs(up.x - downX)
        val distance = max(
            dragSlop.toFloat(),
            min(SWIPE_UP_DISTANCE_DP * density, (height - paddingTop - paddingBottom) / 2f),
        )
        if (!pageSwipeInterrupted && up.y - downY >= distance && drift < MAX_FLING_DRIFT_DP * density) {
            fireGesture(dev.vladon.vesna.launcher.settings.GestureId.SWIPE_DOWN)
        }
    }

    // Until promotion the dragged tile keeps the stream, so a stationary hold
    // can still open its menu on UP. Moving beyond slop promotes either tile type.
    private val dragTouchListener =
        View.OnTouchListener { view, event ->
            if (dragContent == null) return@OnTouchListener false
            val workspaceX = view.left + event.x
            val workspaceY = view.top + event.y
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    dragMoved = dragMoved || max(abs(workspaceX - downX), abs(workspaceY - downY)) > dragSlop
                    if (dragMoved) {
                        promoteDragStream(view)
                        reportDragProgress(workspaceX, workspaceY)
                    }
                }
                MotionEvent.ACTION_UP -> endDrag(workspaceX, workspaceY, cancelled = false, anchor = view)
                MotionEvent.ACTION_CANCEL -> endDrag(workspaceX, workspaceY, cancelled = true, anchor = view)
            }
            true
        }

    private fun reportDragProgress(x: Float, y: Float) {
        when (dragContent) {
            is CellContent.App -> onDragProgress?.invoke(x, y)
            is CellContent.WidgetCell -> {}
            is CellContent.FolderCell -> {
                val ready = onFolderDragProgress?.invoke(x, y) != false
                if (!grid.subgrid) showDropHighlight(if (ready) folderDropTarget(x, y, allowApps = true) else null)
            }
            null -> Unit
        }
    }

    /**
     * Promotes a drag to a workspace-owned pointer stream: the anchor listener
     * stops so the synthetic cancel that [dispatchTouchEvent] sends after the move
     * has unwound clears the old child target without ending the session. [bind] can
     * then replace children mid-drag; the anchor reference stays as the drag identity
     * and its alpha is restored at release.
     */
    private fun promoteDragStream(anchor: View) {
        if (dragPromoted) return
        dragPromoted = true
        anchor.setOnTouchListener(null)
    }

    /** Starts a drag for the icon at [cell]; the item dims until it is dropped. */
    private fun beginDrag(cell: Int, content: CellContent, anchor: View) {
        cancelPendingPageSwipe()
        longPressed = true
        if (isLayoutLocked()) {
            when (content) {
                is CellContent.App -> onAppOptions?.invoke(cell, content.app, anchor)
                is CellContent.FolderCell -> onFolderLongClick?.invoke(content.folder, anchor)
                is CellContent.WidgetCell -> onWidgetOptions?.invoke(content.widget, anchor)
            }
            return
        }
        dragContent = content
        dragAnchor = anchor
        dragMoved = false
        showDropHighlight(null)
        anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        anchor.alpha = DRAGGED_ALPHA
        // The parent takes the gesture over: deliver a synthetic CANCEL so the
        // child clears its pressed/ripple state, then install the drag listener.
        val cancel = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        anchor.dispatchTouchEvent(cancel)
        cancel.recycle()
        anchor.setOnTouchListener(dragTouchListener)
        if (content is CellContent.App) onDragStarted?.invoke(cell, content.app, anchor)
    }

    /** Ends the drag session: restores the icon, clears highlights, reports release. */
    private fun endDrag(x: Float, y: Float, cancelled: Boolean, anchor: View) {
        val content = dragContent
        val moved = dragMoved
        dragContent = null
        dragAnchor = null
        showDropHighlight(null)
        dragMoved = false
        anchor.setOnTouchListener(null)
        anchor.alpha = 1f
        invalidate()
        when (content) {
            is CellContent.App -> onDragReleased?.invoke(x, y, moved, cancelled, content.app, anchor)
            is CellContent.FolderCell -> if (moved || cancelled) {
                val cell = if (cancelled || isLayoutLocked()) null else folderDropTarget(x, y, allowApps = true)
                onFolderDragReleased?.invoke(content.folder, cell, x, y, cancelled)
            } else {
                onFolderLongClick?.invoke(content.folder, anchor)
            }
            is CellContent.WidgetCell -> {}
            null -> Unit
        }
    }

    internal fun folderDropTarget(x: Float, y: Float, allowApps: Boolean = false): Int? =
        if (grid.subgrid) positionAtLocal(x, y)?.let { grid.cellForPosition(it.x, it.y) } else cellAtLocal(x, y)?.takeUnless { target ->
            isCellReserved(target) || boundContent.any { (cell, content) ->
                if (content is CellContent.WidgetCell || (allowApps && content is CellContent.App) ||
                    (content is CellContent.FolderCell && content == dragContent &&
                        content.folder.exactX != null && content.folder.exactY != null && cell == target)
                ) false else {
                    val position = contentPosition(cell, content)
                    grid.cellForPosition(position.x, position.y) == target || when (content) {
                        is CellContent.App -> target in grid.coveredCells(cell, content.exactX, content.exactY)
                        is CellContent.FolderCell -> target in grid.coveredCells(cell, content.folder.exactX, content.folder.exactY)
                        is CellContent.WidgetCell -> false
                    }
                }
            }
        }

    internal fun cancelDrag() {
        if (widgetDragEntity != null) {
            val widgetView = widgetDragEntity?.let { findWidgetView(it.id) }
            widgetDragEntity = null
            widgetDragArmed = false
            widgetDragActive = false
            showDropHighlight(null)
            val cancel = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            widgetView?.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        val anchor = dragAnchor ?: return
        endDrag(0f, 0f, cancelled = true, anchor)
    }

    /**
     * Restores the dragged icon's full alpha before a rebind may reuse its view for
     * another pin; Home calls this just before rendering an authorized preview page.
     * The session keeps the anchor as its drag identity, so a release still restores
     * the alpha and reports the old view without opening its menu ([dragMoved] latched
     * true at promotion).
     */
    internal fun clearDragAnchorHighlight() {
        dragAnchor?.alpha = 1f
    }

    /** Shows (cell != null) or hides the drop-target highlight for drag sessions. */
    fun showDropHighlight(cell: Int?) {
        if (cell == null && previewPositions.isNotEmpty()) { showSubgridPreview(null); return }
        showDropPosition(cell?.takeIf(grid::isValidCell)?.let {
            WorkspacePosition(grid.columnOf(it).toFloat(), grid.rowOf(it).toFloat())
        })
    }
    internal fun showDropPosition(position: WorkspacePosition?) {
        if (position != dragTargetPosition) {
            dragTargetPosition = position
            invalidate()
        }
    }
    internal fun showSubgridPreview(position: WorkspacePosition?, moved: Map<Int, WorkspacePosition> = emptyMap()) {
        val hadMoves = previewPositions.isNotEmpty()
        showDropPosition(position)
        previewPositions = moved
        if (!hadMoves && moved.isEmpty()) return
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child is WidgetCellView) continue
            val cell = child.tag as? Int ?: continue
            val old = boundContent[cell]?.let { contentPosition(cell, it) }
            val next = moved[cell]
            child.translationX = if (old != null && next != null) {
                (next.x - old.x) * lastCellW * if (layoutDirection == LAYOUT_DIRECTION_RTL) -1 else 1
            } else 0f
            child.translationY = if (old != null && next != null) (next.y - old.y) * lastCellH else 0f
            if (child is AppIconView && old != null) {
                val target = next ?: old
                val columnWidth = lastCellW.toFloat()
                val column = if (layoutDirection == LAYOUT_DIRECTION_RTL) grid.columns - 1f - target.x else target.x
                val center = gridLeft + (column + 0.5f) * columnWidth
                child.setWorkspaceContentOffset(center - (child.left + child.translationX + child.width / 2f))
            }
        }
    }

    /** The saved cell containing the point, or null when outside the grid. */
    fun cellAtLocal(x: Float, y: Float): Int? {
        val visualCell = grid.cellAtPoint(
            x,
            y,
            gridLeft.toFloat(),
            gridTop.toFloat(),
            lastCellW.toFloat(),
            lastCellH.toFloat(),
        ) ?: return null
        return grid.rowOf(visualCell) * grid.columns + orientedColumn(visualCell)
    }

    internal fun positionAtLocal(x: Float, y: Float): WorkspacePosition? {
        if (cellAtLocal(x, y) == null) return null
        val visualX = (x - gridLeft) / lastCellW
        val logicalX = if (layoutDirection == LAYOUT_DIRECTION_RTL) grid.columns - visualX - 0.5f else visualX - 0.5f
        val logicalY = (y - gridTop) / lastCellH - 0.5f
        val scale = if (grid.subgrid) 2f else 1f
        return WorkspacePosition(
            ((logicalX * scale).roundToInt() / scale).coerceIn(0f, (grid.columns - 1).toFloat()),
            ((logicalY * scale).roundToInt() / scale).coerceIn(0f, (grid.rows - 1).toFloat()),
        )
    }
    private fun contentPosition(cell: Int, content: CellContent): WorkspacePosition {
        // Keep the saved fractional coordinates for when subgrid is enabled again.
        if (!grid.subgrid) return WorkspacePosition(grid.columnOf(cell).toFloat(), grid.rowOf(cell).toFloat())
        val exact = when (content) {
            is CellContent.App -> grid.position(cell, content.exactX, content.exactY)
            is CellContent.FolderCell -> grid.position(cell, content.folder.exactX, content.folder.exactY)
            is CellContent.WidgetCell -> null
        }
        return exact ?: WorkspacePosition(grid.columnOf(cell).toFloat(), grid.rowOf(cell).toFloat())
    }
    internal fun positionOf(cell: Int): WorkspacePosition? =
        boundContent[cell]?.let { contentPosition(cell, it) }
    internal fun subgridContentAtLocal(x: Float, y: Float, snapped: WorkspacePosition): Pair<Int, CellContent>? {
        val visualX = (x - gridLeft) / lastCellW
        val logicalX = if (layoutDirection == LAYOUT_DIRECTION_RTL) grid.columns - visualX - 0.5f else visualX - 0.5f
        val logicalY = (y - gridTop) / lastCellH - 0.5f
        return boundContent.entries.singleOrNull { (cell, content) ->
            if (content is CellContent.WidgetCell) false else {
                val target = contentPosition(cell, content)
                (target.x == snapped.x || ((logicalX - target.x) * 2f).roundToInt() == 0) &&
                    (target.y == snapped.y || ((logicalY - target.y) * 2f).roundToInt() == 0)
            }
        }?.let { it.key to it.value }
    }

    internal fun contentAtLocal(x: Float, y: Float): Pair<Int, CellContent>? {
        if (cellAtLocal(x, y) == null) return null
        val visualX = (x - gridLeft) / lastCellW
        val logicalX = if (layoutDirection == LAYOUT_DIRECTION_RTL) grid.columns - visualX else visualX
        val logicalY = (y - gridTop) / lastCellH
        val widget = boundWidgets.lastOrNull { candidate ->
            val cell = candidate.cellIndex
            if (cell !in 0 until grid.columns * grid.rows || grid.rectangleMask(cell, candidate.spanX, candidate.spanY) == null) false else {
                val column = grid.columnOf(cell).toFloat()
                val row = grid.rowOf(cell).toFloat()
                logicalX >= column && logicalX < column + candidate.spanX &&
                    logicalY >= row && logicalY < row + candidate.spanY
            }
        }
        if (widget != null) return widget.cellIndex to CellContent.WidgetCell(widget)
        return boundContent.entries.firstOrNull { (cell, content) ->
            val position = contentPosition(cell, content)
            val spanX = (content as? CellContent.WidgetCell)?.widget?.spanX ?: 1
            val spanY = (content as? CellContent.WidgetCell)?.widget?.spanY ?: 1
            logicalX >= position.x && logicalX < position.x + spanX &&
                logicalY >= position.y && logicalY < position.y + spanY
        }?.let { it.key to it.value }
    }

    /** Whether a valid grid cell is held by a saved shortcut that is not drawn. */
    internal fun isCellReserved(cell: Int): Boolean = reservedCellsMask and (1L shl cell) != 0L

    internal var suppressPageDrawing = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    override fun dispatchDraw(canvas: Canvas) {
        if (!suppressPageDrawing) super.dispatchDraw(canvas)
        val session = widgetResize
        if (!suppressPageDrawing && session != null && lastCellW > 0 && lastCellH > 0) {
            val rect = resizeRect(session.preview ?: session.widget)
            canvas.drawRoundRect(rect, 8f * density, 8f * density, resizeBackingPaint)
            canvas.drawRoundRect(rect, 8f * density, 8f * density, resizeFramePaint)
            for (edge in WidgetResizeEdge.entries) {
                if (!resizeSupports(session, edge)) continue
                val (x, y) = resizeHandleCenter(rect, edge)
                val inset = min(10f * density, min(width, height) / 2f)
                val cx = x.coerceIn(inset, width - inset)
                val cy = y.coerceIn(inset, height - inset)
                canvas.drawCircle(cx, cy, 8f * density, resizeBackingPaint)
                canvas.drawCircle(cx, cy, 8f * density, resizeHandlePaint)
            }
            if (session.canConfigure) {
                val (x, y) = resizePencilCenter(rect)
                canvas.drawCircle(x, y, 19f * density, resizePencilPaint)
                val half = (12f * density).roundToInt()
                resizePencil?.apply {
                    setBounds(x.roundToInt() - half, y.roundToInt() - half, x.roundToInt() + half, y.roundToInt() + half)
                    draw(canvas)
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (suppressPageDrawing) return
        super.onDraw(canvas)
        val position = dragTargetPosition ?: return
        if (lastCellW <= 0 || lastCellH <= 0) return
        val inset = (HIGHLIGHT_INSET_DP * density).toInt()
        val radius = HIGHLIGHT_RADIUS_DP * density
        val x = positionLeft(position.x, 1, lastCellW) + inset
        val y = gridTop + (position.y * lastCellH).roundToInt() + inset
        canvas.drawRoundRect(
            x.toFloat(),
            y.toFloat(),
            (x + lastCellW - 2 * inset).toFloat(),
            (y + lastCellH - 2 * inset).toFloat(),
            radius,
            radius,
            highlightPaint,
        )
    }

    /**
     * Adopts [grid], then reconciles children with the current cell contents. A
     * geometry change ends the active drag, drops the stale highlight and
     * reschedules layout; an unchanged grid leaves a live drag alone.
     */
    internal fun setVisibleProfiles(serials: Set<Long>) {
        if (visibleProfileSerials == serials) return
        visibleProfileSerials = serials
        cancelDrag()
        bind(grid, boundContent, boundDragPagePreview, boundFolderContents, boundWidgets)
    }

    private fun profileVisible(serial: Long): Boolean = visibleProfileSerials?.contains(serial) != false

    fun bind(
        grid: GridCanvas,
        cells: Map<Int, CellContent>,
        isDragPagePreview: Boolean = false,
        folderContents: Map<Long, List<FolderPin>> = emptyMap(),
        widgets: List<WidgetEntity> = cells.values.filterIsInstance<CellContent.WidgetCell>().map { it.widget },
    ) {
        // Persistent IDs keep overlap z-order stable across rebinds and restarts.
        val orderedWidgets = widgets.sortedBy { it.id }
        boundDragPagePreview = isDragPagePreview
        val sourceCell = dragAnchor?.tag as? Int
        if (!isDragPagePreview && sourceCell != null) {
            val sameSource = when (val source = dragContent) {
                is CellContent.App -> (cells[sourceCell] as? CellContent.App)?.let {
                    it.pinId == source.pinId && it.app.key == source.app.key &&
                        it.exactX == source.exactX && it.exactY == source.exactY
                } == true
                is CellContent.FolderCell -> (cells[sourceCell] as? CellContent.FolderCell)?.folder?.let {
                    it.id == source.folder.id && it.exactX == source.folder.exactX && it.exactY == source.folder.exactY
                } == true
                else -> true
            }
            if (!sameSource) cancelDrag()
        }
        widgetResize?.let { session ->
            if (boundContent != cells || boundWidgets != orderedWidgets) {
                session.lastDelta = Int.MIN_VALUE
                if (session.edge != null) {
                    session.edge = null
                    session.preview = null
                    requestLayout()
                }
            }
            val current = orderedWidgets.firstOrNull { it.id == session.widget.id }
            if (grid != this.grid || current == null ||
                current != session.widget && current != session.pending
            ) {
                endWidgetResize()
            } else if (current == session.widget && session.pending == null && session.edge == null) {
                session.preview = null
            }
        }
        if (grid != this.grid) {
            cancelDrag()
            showSubgridPreview(null)
            this.grid = grid
            invalidate()
            requestLayout()
        }
        if (boundContent != cells || boundWidgets != orderedWidgets) { showSubgridPreview(null); requestLayout() }
        pinSwipeCandidate?.let { candidate ->
            if (pageTouchActive && !pageSwipe && !dragPromoted && !longPressed && !widgetDragArmed &&
                cells[pinSwipeCell] != candidate
            ) {
                pinSwipeInterrupted = true
                if (!pinSwipeClaimed) {
                    staleAppSwipe = true
                    val cancel = MotionEvent.obtain(0L, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                    gestureDetector.onTouchEvent(cancel)
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
            }
        }
        folderSwipeCandidate?.let { candidate ->
            if (pageTouchActive && !pageSwipe && !dragPromoted && !longPressed && !widgetDragArmed &&
                cells[folderSwipeCell] != candidate
            ) {
                folderSwipeInterrupted = true
                if (!folderSwipeClaimed) {
                    staleAppSwipe = true
                    val cancel = MotionEvent.obtain(0L, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                    gestureDetector.onTouchEvent(cancel)
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
            }
        }
        val previousContent = boundContent
        boundContent = cells
        boundFolderContents = folderContents
        boundWidgets = orderedWidgets
        val claimedCells = mutableSetOf<Int>()
        val claimedWidgetIds = mutableSetOf<Long>()
        for (i in childCount - 1 downTo 0) {
            val child = getChildAt(i)
            if (child is WidgetCellView) {
                val id = child.widgetDatabaseId
                val match = id?.takeIf { claimedWidgetIds.add(it) }?.let { widgetId ->
                    orderedWidgets.firstOrNull { it.id == widgetId && grid.rectangleMask(it.cellIndex, it.spanX, it.spanY) != null }
                }
                if (match != null) {
                    child.tag = match.cellIndex
                } else {
                    removeViewAt(i)
                }
                continue
            }
            val oldCell = child.tag as? Int
            val oldContent = oldCell?.let(previousContent::get)
            val match = cells.entries.firstOrNull { (cell, content) ->
                cell !in claimedCells && when (oldContent) {
                    is CellContent.App -> content is CellContent.App &&
                        if (oldContent.pinId != null) content.pinId == oldContent.pinId
                        else cell == oldCell && content.app.key == oldContent.app.key
                    is CellContent.FolderCell -> content is CellContent.FolderCell &&
                        content.folder.id == oldContent.folder.id
                    is CellContent.WidgetCell -> false
                    null -> false
                }
            }
            if (match != null) {
                child.tag = match.key
                claimedCells.add(match.key)
            } else {
                removeViewAt(i)
            }
        }
        for ((cell, content) in cells) {
            if (content is CellContent.WidgetCell) continue
            var view = findChildForCell(cell) as? AppIconView
            view = view ?: AppIconView(context).also {
                it.useWallpaperStyle()
                it.gravity = android.view.Gravity.CENTER
                // The grid already insets each cell. Keep the tile's vertical
                // space for the icon and a complete line of scaled label text.
                it.setPadding(it.paddingLeft, 0, it.paddingRight, 0)
                it.tag = cell
                it.artworkScale = iconScale
                addView(it)
            }
            if (content is CellContent.App && !profileVisible(content.app.key.userSerial)) {
                val tile = view as AppIconView
                tile.clearOptions()
                tile.bindFolderAccessibility(null, null, null)
                tile.bindWorkspaceAccessibility(null, null, null, null)
                tile.setOnClickListener(null)
                tile.bindContent(null, "", "")
                tile.isEnabled = false
                tile.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                tile.visibility = View.INVISIBLE
                continue
            }
            if (view is AppIconView) {
                view.visibility = View.VISIBLE
                view.isEnabled = true
                view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
            val iconView = view as AppIconView
            iconView.setWorkspaceLabelOptions(labelShadow, labelSingleLine)
            iconView.setWallpaperLabelColor(wallpaperLabelColor, wallpaperLabelContrast, wallpaperLabelToneDifference, wallpaperLabelReferenceBackground)
            iconView.setLabelTypography(labelFontScalePercent, labelFont)
            when (content) {
                is CellContent.App -> {
                    iconView.bindFolderAccessibility(null, if (content.swipeTarget != null && onAppSwipeUp != null) ({ onAppSwipeUp?.invoke(cell, content) }) else null, if (content.swipeDownTarget != null && onAppSwipeDown != null) ({ onAppSwipeDown?.invoke(cell, content) }) else null)
                    onBindAppAccessibility?.invoke(cell, content, iconView)
                    iconView.bind(content.app)
                    iconView.setAppNameVisible(showAppNames)
                    view.setOnClickListener { onAppClick?.invoke(content.app) }
                    view.bindOptions(
                        onOptions = { anchor -> onAppOptions?.invoke(cell, content.app, anchor) },
                        onTouchHold = { anchor -> beginDrag(cell, content, anchor) },
                    )
                }
                is CellContent.WidgetCell -> {} // Unreachable: widgets continue above.
                is CellContent.FolderCell -> {
                    iconView.bindWorkspaceAccessibility(null, null, null, null)
                    bindFolderThumbnail(iconView, content.folder, folderContents[content.folder.id].orEmpty())
                    val folder = content.folder
                    iconView.bindFolderAccessibility(
                        if (onFolderSwipe != null && folder.swipeToOpen) ({ onFolderSwipe?.invoke(cell, folder, false) }) else null,
                        if (onFolderSwipe != null && !folder.swipeToOpen && folderHasSwipe(folder, false)) ({ onFolderSwipe?.invoke(cell, folder, false) }) else null,
                        if (onFolderSwipe != null && folderHasSwipe(folder, true)) ({ onFolderSwipe?.invoke(cell, folder, true) }) else null,
                        { !isLayoutLocked() },
                        if (onFolderRename != null) ({ onFolderRename?.invoke(folder) }) else null,
                        if (onFolderUngroup != null) ({ onFolderUngroup?.invoke(folder) }) else null,
                    )
                    // A tile reused from an app still needs to show the folder's own name.
                    iconView.setAppNameVisible(true)
                    view.setOnClickListener { onCellClick?.invoke(content) }
                    view.bindOptions(
                        onOptions = { anchor -> onFolderLongClick?.invoke(content.folder, anchor) },
                        onTouchHold = { anchor -> beginDrag(cell, content, anchor) },
                    )
                }
            }
        }
        ensureWidgetCells(orderedWidgets)
    }

    private fun ensureWidgetCells(widgets: List<dev.vladon.vesna.launcher.data.WidgetEntity>) {
        for (widget in widgets) {
            if (grid.rectangleMask(widget.cellIndex, widget.spanX, widget.spanY) == null) continue
            val view = findWidgetView(widget.id) ?: WidgetCellView(context).also { addView(it) }
            view.widgetDatabaseId = widget.id
            view.tag = widget.cellIndex
            view.spanX = widget.spanX
            view.spanY = widget.spanY
            view.cornerRadiusDp = widgetCornerRadiusDp
            val identity = Triple(widget.appWidgetId, widget.ownerToken, widget.providerPackage + "/" + widget.providerClass)
            if (view.widgetIdentity != identity) {
                view.removeAllViews()
                view.widgetIdentity = identity
            }
            refreshWidgetHost(view, widget)
            val providerLabel = (view.getChildAt(0) as? AppWidgetHostView)?.appWidgetInfo
                ?.loadLabel(context.packageManager)?.takeIf { it.isNotBlank() }
            view.contentDescription = providerLabel ?: context.getString(R.string.widget_cell_description)
            view.visibility = View.VISIBLE
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            view.bringToFront()
            view.onWidgetAccessibilityOptions = { onWidgetOptions?.invoke(widget, view) }
            view.onWidgetDragProgress = { x, y -> reportWidgetDragProgress(x, y) }
            view.onWidgetDragEnd = { x, y, cancelled -> finishWidgetDrag(x, y, cancelled) }
            view.onWidgetLongPress = {
                cancelPendingPageSwipe()
                widgetDragEntity = widget
                widgetDragFromCell = widget.cellIndex
                widgetDragArmed = true
            }
            view.setOnClickListener {
                val target = widgetMoveTarget
                if (target != null) onWidgetMoveCellPicked?.invoke(target, widget.cellIndex)
                else onWidgetOptions?.invoke(widget, view)
            }
        }
    }

    internal fun refreshWidgetHosts() {
        for (i in 0 until childCount) {
            val view = getChildAt(i) as? WidgetCellView ?: continue
            val widget = view.widgetDatabaseId?.let { id -> boundWidgets.firstOrNull { it.id == id } } ?: continue
            refreshWidgetHost(view, widget)
        }
    }

    private fun refreshWidgetHost(view: WidgetCellView, widget: dev.vladon.vesna.launcher.data.WidgetEntity) {
        val canAttach = widgetCanAttach?.invoke(widget) == true
        if (view.getChildAt(0) is android.appwidget.AppWidgetHostView && !canAttach) {
            view.removeAllViews()
        }
        if (view.getChildAt(0) !is android.appwidget.AppWidgetHostView) {
            view.installHost(if (canAttach) widgetViewProvider?.invoke(widget) else null)
        }
    }

    internal fun refreshFolderThumbnails(
        previous: Map<Long, List<FolderPin>>,
        current: Map<Long, List<FolderPin>>,
    ) {
        boundFolderContents = current
        for (i in 0 until childCount) {
            val view = getChildAt(i) as? AppIconView ?: continue
            val cell = view.tag as? Int ?: continue
            val folder = (boundContent[cell] as? CellContent.FolderCell)?.folder ?: continue
            if (current[folder.id] != previous[folder.id]) {
                bindFolderThumbnail(view, folder, current[folder.id].orEmpty())
            }
        }
    }

    private fun bindFolderThumbnail(view: AppIconView, folder: Folder, members: List<FolderPin>) {
        val visibleMembers = if (members.all { profileVisible(it.app.key.userSerial) }) members
            else members.filter { profileVisible(it.app.key.userSerial) }
        view.bindContent(
            icon = if (folder.swipeToOpen) visibleMembers.firstOrNull { it.id == folder.firstMemberId }?.app?.icon ?: FolderPreviewDrawable(resources, emptyList()) else FolderPreviewDrawable(resources, visibleMembers),
            label = folder.title,
            description = folderTileDescription(context, folder, visibleMembers),
        )
        view.refreshFolderNotificationBadge(visibleMembers)
    }

    /**
     * #180: captures the current page rendering as a bitmap for the slide
     * transition. Call before switching the page content.
     */
    fun capturePageBitmap(): Bitmap {
        refreshWidgetHosts()
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        return bitmap
    }

    internal fun capturePageBitmapFor(
        state: dev.vladon.vesna.launcher.workspace.LauncherUiState,
        previewWidget: (WidgetEntity) -> View?,
    ): Bitmap {
        val preview = WorkspaceView(context).apply {
            layoutDirection = this@WorkspaceView.layoutDirection
            setPadding(this@WorkspaceView.paddingLeft, this@WorkspaceView.paddingTop, this@WorkspaceView.paddingRight, this@WorkspaceView.paddingBottom)
            setWorkspacePadding(this@WorkspaceView.workspacePaddingHorizontalDp, this@WorkspaceView.workspacePaddingVerticalDp)
            updateWidgetCornerRadius(this@WorkspaceView.widgetCornerRadiusDp)
            showAppNames = this@WorkspaceView.showAppNames
            iconScale = this@WorkspaceView.iconScale
            labelFontScalePercent = this@WorkspaceView.labelFontScalePercent
            labelFont = this@WorkspaceView.labelFont
            labelShadow = this@WorkspaceView.labelShadow
            labelSingleLine = this@WorkspaceView.labelSingleLine
            applyWallpaperLabelColor(this@WorkspaceView.wallpaperLabelColor, this@WorkspaceView.wallpaperLabelContrast, this@WorkspaceView.wallpaperLabelToneDifference, this@WorkspaceView.wallpaperLabelReferenceBackground)
            widgetViewProvider = previewWidget
            widgetCanAttach = this@WorkspaceView.widgetCanAttach
            this@WorkspaceView.visibleProfileSerials?.let { setVisibleProfiles(it) }
            bind(state.grid, state.workspaceCells, folderContents = state.folderContents, widgets = state.workspaceWidgets)
            measure(MeasureSpec.makeMeasureSpec(this@WorkspaceView.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(this@WorkspaceView.height, MeasureSpec.EXACTLY))
            layout(0, 0, this@WorkspaceView.width, this@WorkspaceView.height)
        }
        return preview.capturePageBitmap()
    }

    internal fun applyWallpaperLabelColor(color: Int?, minimumContrast: Int, minimumToneDifference: Int = MIN_STYLE_TEXT_TONE_DIFFERENCE, referenceBackground: Int = homeLabelReferenceBackground(null)) {
        if (wallpaperLabelColor == color && wallpaperLabelContrast == minimumContrast && wallpaperLabelToneDifference == minimumToneDifference && wallpaperLabelReferenceBackground == referenceBackground) return
        wallpaperLabelColor = color
        wallpaperLabelContrast = minimumContrast
        wallpaperLabelToneDifference = minimumToneDifference
        wallpaperLabelReferenceBackground = referenceBackground
        for (i in 0 until childCount) {
            (getChildAt(i) as? AppIconView)?.setWallpaperLabelColor(color, minimumContrast, minimumToneDifference, referenceBackground)
        }
    }

    /** Rebinds label typography on the existing workspace tiles (#173). */
    internal fun refreshLabelTypography(percent: Int, font: LabelFont) {
        labelFontScalePercent = percent
        labelFont = font
        for (i in 0 until childCount) {
            (getChildAt(i) as? AppIconView)?.setLabelTypography(percent, font)
        }
    }

    internal fun refreshLabelOptions(shadow: Boolean, singleLine: Boolean) {
        labelShadow = shadow
        labelSingleLine = singleLine
        for (i in 0 until childCount) {
            (getChildAt(i) as? AppIconView)?.setWorkspaceLabelOptions(shadow, singleLine)
        }
    }

    /** Rebinds notification dots on the existing workspace tiles (#200). */
    internal fun refreshNotificationDots() {
        for (i in 0 until childCount) {
            val view = getChildAt(i) as? AppIconView ?: continue
            val cell = view.tag as? Int ?: continue
            val content = boundContent[cell] ?: continue
            when (content) {
                is CellContent.App -> view.refreshNotificationBadge(content.app.key)
                is CellContent.FolderCell -> view.refreshFolderNotificationBadge(boundFolderContents[content.folder.id].orEmpty().filter { profileVisible(it.app.key.userSerial) })
                is CellContent.WidgetCell -> Unit
            }
        }
    }

    /** The visible content bound to [cell], if any. */
    fun contentAt(cell: Int): CellContent? = boundContent[cell]

    internal fun findChildForCell(cell: Int): View? {
        var widgetFallback: WidgetCellView? = null
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if ((child.tag as? Int) != cell) continue
            if (child !is WidgetCellView) return child
            if (widgetFallback == null) widgetFallback = child
        }
        return widgetFallback
    }

    internal fun findWidgetView(id: Long): WidgetCellView? {
        for (i in 0 until childCount) {
            val child = getChildAt(i) as? WidgetCellView ?: continue
            if (child.widgetDatabaseId == id) return child
        }
        return null
    }

    internal fun minimumGridWidthForDock(
        expectedGrid: GridCanvas = grid,
        horizontalPaddingDp: Int = workspacePaddingHorizontalDp,
    ): Int {
        val insetX = gridInsetXFor(expectedGrid, horizontalPaddingDp)
        return paddingLeft + paddingRight + 2 * insetX + expectedGrid.columns * (48 * density).roundToInt()
    }

    internal fun minimumGridHeightForDock(
        expectedGrid: GridCanvas = grid,
        verticalPaddingDp: Int = workspacePaddingVerticalDp,
    ): Int {
        val insetY = gridInsetYFor(expectedGrid, verticalPaddingDp)
        return paddingTop + 2 * insetY + expectedGrid.rows * (48 * density).roundToInt()
    }

    internal fun maximumIconScalePercent(expectedGrid: GridCanvas?, horizontalPaddingDp: Int, verticalPaddingDp: Int): Int? {
        if (!isLaidOut || expectedGrid == null) return null
        val projectedLayout = expectedGrid != grid || horizontalPaddingDp != workspacePaddingHorizontalDp || verticalPaddingDp != workspacePaddingVerticalDp
        val insetX = gridInsetXFor(expectedGrid, horizontalPaddingDp)
        val insetY = gridInsetYFor(expectedGrid, verticalPaddingDp)
        val cellW = ((measuredWidth - paddingLeft - paddingRight - 2 * insetX).coerceAtLeast(0) / expectedGrid.columns - 2 * cellHPadPx).coerceAtLeast(0)
        val fullCellH = (measuredHeight - paddingTop - paddingBottom - 2 * insetY).coerceAtLeast(0) / expectedGrid.rows
        val cellH = (fullCellH - if (canExpandLandscapeIcons(fullCellH)) 0 else 2 * cellVPadPx).coerceAtLeast(0)
        val baseArt = (resources.getDimension(R.dimen.app_icon_artwork_size) + 0.5f).toInt()
        var limit: Int? = null
        fun include(tile: AppIconView, estimated: Boolean) {
            val label = tile.findViewById<TextView>(R.id.app_label)
            val labelHeight = if (label.visibility == GONE) 0 else {
                val metrics = label.paint.fontMetricsInt
                val lines = if (estimated && !labelSingleLine) 2 else label.minLines.coerceIn(1, 2)
                val line = (metrics.bottom - metrics.top) * lines + label.compoundPaddingTop + label.compoundPaddingBottom
                maxOf(line, label.measuredHeight) + (label.layoutParams as MarginLayoutParams).topMargin
            }
            val availableWidth = (cellW - tile.paddingLeft - tile.paddingRight).coerceAtLeast(0)
            val availableHeight = (cellH - tile.paddingTop - tile.paddingBottom - labelHeight).coerceAtLeast(0)
            val fit = minOf(availableWidth, availableHeight)
            val percent = (fit.toLong() * 100 / baseArt).toInt()
            limit = limit?.let { minOf(it, percent) } ?: percent
        }
        for (index in 0 until childCount) {
            val tile = getChildAt(index) as? AppIconView ?: continue
            include(tile, projectedLayout)
        }
        if (limit == null) {
            val tile = scaleGeometrySample
            tile.setLabelTypography(labelFontScalePercent, labelFont)
            tile.setWorkspaceLabelOptions(labelShadow, labelSingleLine)
            include(tile, true)
        }
        return limit
    }

    private fun canExpandLandscapeIcons(cellHeight: Int): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.fontScale * labelFontScalePercent <= 100f &&
            cellHeight >= (48 * density + 0.5f).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = max(suggestedMinimumWidth, getDefaultSize(suggestedMinimumWidth, widthMeasureSpec))
        val height = max(suggestedMinimumHeight, getDefaultSize(suggestedMinimumHeight, heightMeasureSpec))
        setMeasuredDimension(width, height)

        val cellW = cellWidth(width)
        val cellH = cellHeight(height)
        val geometryChanged = cellW != lastCellW || cellH != lastCellH ||
            gridLeft != lastGridLeft || gridTop != lastGridTop
        if (geometryChanged && lastGridLeft != Int.MIN_VALUE) {
            endWidgetResize()
            cancelDrag()
            showSubgridPreview(null)
        }
        lastGridLeft = gridLeft
        lastGridTop = gridTop
        lastCellW = cellW
        lastCellH = cellH
        // Guard against degenerate layouts (tiny windows) where the padding would
        // exceed the cell.
        val childW = (cellW - 2 * cellHPadPx).coerceAtLeast(1)
        val expandIcons = canExpandLandscapeIcons(cellH)
        clipChildren = true
        val childH = (cellH - if (expandIcons) 0 else 2 * cellVPadPx).coerceAtLeast(1)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val spans = child as? WidgetCellView
            val resize = widgetResize?.takeIf {
                spans != null && spans.widgetDatabaseId == it.widget.id
            }?.preview
            val childWSpan = if (spans == null) childW else (resize?.spanX ?: spans.spanX) * cellW - 2 * cellHPadPx
            val childHSpan = if (spans == null) childH else (resize?.spanY ?: spans.spanY) * cellH - 2 * cellVPadPx
            child.measure(
                MeasureSpec.makeMeasureSpec(childWSpan.coerceAtLeast(1), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childHSpan.coerceAtLeast(1), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val cellW = cellWidth(width)
        val cellH = cellHeight(height)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cell = child.tag as? Int ?: continue
            val spans = child as? WidgetCellView
            val widget = spans?.widgetDatabaseId?.let { id -> boundWidgets.firstOrNull { it.id == id } }
            val resize = widgetResize?.takeIf { widget?.id == it.widget.id }?.preview
            val position = if (spans != null) {
                val placedWidget = resize ?: widget ?: continue
                WorkspacePosition(grid.columnOf(placedWidget.cellIndex).toFloat(), grid.rowOf(placedWidget.cellIndex).toFloat())
            } else {
                boundContent[cell]?.let { contentPosition(cell, it) } ?: continue
            }
            val xPad = if (spans == null) min(cellHPadPx, (cellW - 1).coerceAtLeast(0) / 2) else 0
            val expandIcon = spans == null && child is AppIconView && canExpandLandscapeIcons(cellH)
            val yPad = if (spans == null && !expandIcon) min(cellVPadPx, (cellH - 1).coerceAtLeast(0) / 2) else 0
            val x = positionLeft(position.x, resize?.spanX ?: spans?.spanX ?: 1, cellW) + xPad
            val y = gridTop + (position.y * cellH).roundToInt() + yPad
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            if (child is WidgetCellView && resize == null) {
                val host = child.getChildAt(0) as? AppWidgetHostView
                val report = onWidgetSizeChanged
                if (host != null && widget != null && widgetCanAttach?.invoke(widget) == true && report != null &&
                    (child.reportedWidth != child.measuredWidth || child.reportedHeight != child.measuredHeight)
                ) {
                    report(host, child.measuredWidth, child.measuredHeight)
                    child.reportedWidth = child.measuredWidth
                    child.reportedHeight = child.measuredHeight
                }
            }
            if (child is AppIconView) {
                val columnWidth = cellW.toFloat()
                val columnCenter = gridLeft + ((if (layoutDirection == LAYOUT_DIRECTION_RTL) grid.columns - 1f - position.x else position.x) + 0.5f) * columnWidth
                child.setWorkspaceContentOffset(columnCenter - (x + child.measuredWidth / 2f))
            }
        }
        if (previewPositions.isNotEmpty()) showSubgridPreview(dragTargetPosition, previewPositions)
    }

    // Column reflection is its own inverse: both rendering and hit testing use it.
    private fun orientedColumn(cell: Int): Int {
        val column = grid.columnOf(cell)
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) grid.columns - 1 - column else column
    }

    private fun positionLeft(x: Float, spanX: Int, cellWidth: Int): Int =
        gridLeft + ((if (layoutDirection == LAYOUT_DIRECTION_RTL) grid.columns - spanX - x else x) * cellWidth).roundToInt()

    private fun cellWidth(totalWidth: Int): Int =
        (totalWidth - paddingLeft - paddingRight - 2 * gridInsetX).coerceAtLeast(0) / grid.columns

    private fun cellHeight(totalHeight: Int): Int =
        (totalHeight - paddingTop - paddingBottom - 2 * gridInsetY).coerceAtLeast(0) / grid.rows

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        if (widgetResize?.layoutDirection?.let { it != layoutDirection } == true) endWidgetResize()
        if (lastResolvedLayoutDirection != layoutDirection) {
            lastResolvedLayoutDirection = layoutDirection
            cancelDrag()
            showSubgridPreview(null)
        }
        requestLayout()
    }

    override fun generateDefaultLayoutParams(): LayoutParams =
        LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    private companion object {
        const val FLING_VELOCITY = 1200f
        const val MAX_FLING_DRIFT_DP = 100f
        const val PAGE_SWIPE_DP = 56f
        const val TWO_FINGER_SWIPE_DP = 80f
        const val TWO_FINGER_ROTATION_RADIANS = 0.35f
        const val SWIPE_UP_DISTANCE_DP = 360f
        const val DRAGGED_ALPHA = 0.45f
        const val HIGHLIGHT_INSET_DP = 6
        const val HIGHLIGHT_RADIUS_DP = 12f
        const val HIGHLIGHT_ALPHA = 41 // 16% dragged state layer.
    }
}
