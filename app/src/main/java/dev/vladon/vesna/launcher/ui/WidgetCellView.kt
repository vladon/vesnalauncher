package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

/**
 * The workspace cell that hosts a committed app widget (ENG-102 slice 2).
 * Sized by [spanX]/[spanY] grid cells by [WorkspaceView] measure/layout; the
 * platform host view is installed once and survives rebinding.
 */
class WidgetCellView(context: Context) : FrameLayout(context) {

    var spanX: Int = 2
    var spanY: Int = 2

    /** Fired on a long press; taps still reach the live widget. */
    var onWidgetLongPress: (() -> Unit)? = null

    /** Drag progress: the finger position in WorkspaceView-local coordinates. */
    var onWidgetDragProgress: ((Float, Float) -> Unit)? = null
    /** The drag ended: finger position and whether the stream was cancelled. */
    var onWidgetDragEnd: ((Float, Float, Boolean) -> Unit)? = null
    private var dragEngaged = false

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                dragEngaged = true
                onWidgetLongPress?.invoke()
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (dragEngaged) {
                    onWidgetDragProgress?.invoke(x + e2.x, y + e2.y)
                    return true
                }
                return false
            }
        },
    )

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        // Observe the gesture for the cell options without stealing taps from
        // the platform host view.
        gestureDetector.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE ->
                if (dragEngaged) onWidgetDragProgress?.invoke(x + ev.x, y + ev.y)
            MotionEvent.ACTION_UP -> {
                if (dragEngaged) {
                    dragEngaged = false
                    onWidgetDragEnd?.invoke(x + ev.x, y + ev.y, false)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragEngaged) {
                    dragEngaged = false
                    onWidgetDragEnd?.invoke(x + ev.x, y + ev.y, true)
                }
            }
        }
        return false
    }

    /** Installs the host view once; a rebind keeps the live widget instance. */
    fun installHost(view: View) {
        if (childCount > 0) return
        addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }
}
