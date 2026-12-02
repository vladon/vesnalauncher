package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import dev.vladon.vesna.launcher.R

/**
 * The workspace cell that hosts a committed app widget (ENG-102 slice 2).
 * Sized by [spanX]/[spanY] grid cells by [WorkspaceView] measure/layout; the
 * platform host view is installed once and survives rebinding.
 */
class WidgetCellView(context: Context) : FrameLayout(context) {

    var spanX: Int = 2
    var spanY: Int = 2
    var widgetIdentity: Triple<Int, String?, String>? = null

    /** Fired on a long press; taps still reach the live widget. */
    var onWidgetLongPress: (() -> Unit)? = null
    var onWidgetAccessibilityOptions: (() -> Unit)? = null

    /** Drag progress: the finger position in WorkspaceView-local coordinates. */
    var onWidgetDragProgress: ((Float, Float) -> Unit)? = null
    /** The drag ended: finger position and whether the stream was cancelled. */
    var onWidgetDragEnd: ((Float, Float, Boolean) -> Unit)? = null
    private var dragEngaged = false
    private var pointerDown = false
    private var placeholder: TextView? = null

    init {
        setOnLongClickListener {
            if (!pointerDown && placeholder != null && getChildAt(0) === placeholder) {
                onWidgetAccessibilityOptions?.invoke()
            }
            true
        }
        isLongClickable = false
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                dragEngaged = true
                cancelWidgetTouch(e)
                onWidgetLongPress?.invoke()
            }
        },
    )

    private fun cancelWidgetTouch(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        try {
            super.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            pointerDown = true
            dragEngaged = false
        }
        // Observe both child-owned and container-owned streams without stealing taps.
        gestureDetector.onTouchEvent(ev)
        val claimed = dragEngaged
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
        val handled = if (claimed) true else super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL ||
            (ev.actionMasked == MotionEvent.ACTION_DOWN && !handled)
        ) pointerDown = false
        return handled
    }

    override fun onDetachedFromWindow() {
        pointerDown = false
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (placeholder != null && getChildAt(0) === placeholder) {
            info.contentDescription = context.getText(R.string.widget_unavailable)
        }
        info.isLongClickable = true
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.widget_options)))
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) {
            onWidgetAccessibilityOptions?.invoke()
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    /** Installs the host view or a placeholder when the widget is unavailable. */
    fun installHost(view: View?) {
        if (view == null && getChildAt(0) is AppWidgetHostView) return
        if (view == null && placeholder != null && getChildAt(0) === placeholder) return
        if (view != null && childCount == 1 && getChildAt(0) === view) return
        lastReportedHost = null
        lastReportedWidthDp = -1
        lastReportedHeightDp = -1
        removeAllViews()
        background = if (view == null) ContextCompat.getDrawable(context, R.drawable.app_tile_states) else null
        isLongClickable = view == null
        val child = view ?: object : TextView(context) {
            private val candidates = arrayOf(
                context.getText(R.string.widget_unavailable),
                context.getText(R.string.widget_unavailable_action_hint),
                context.getText(R.string.widget_unavailable_compact),
                context.getText(R.string.widget_unavailable_short),
                context.getText(R.string.widget_unavailable_symbol),
            )

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val selected = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ||
                    MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                ) {
                    candidates.first()
                } else {
                    val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                    val height = MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
                    candidates.firstOrNull { candidate ->
                        if (width <= 0 || height <= 0) return@firstOrNull false
                        val layout = StaticLayout.Builder.obtain(candidate, 0, candidate.length, paint, width)
                            .setAlignment(Layout.Alignment.ALIGN_CENTER)
                            .setBreakStrategy(breakStrategy)
                            .setHyphenationFrequency(hyphenationFrequency)
                            .setIncludePad(includeFontPadding)
                            .setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
                            .build()
                        layout.height <= height && (0 until layout.lineCount).all { line ->
                            val end = layout.getLineEnd(line)
                            // Trailing whitespace is not visible.
                            layout.getLineMax(line) <= width &&
                                (line == layout.lineCount - 1 || end <= 0 || end >= candidate.length ||
                                    !candidate[end - 1].isLetterOrDigit() || !candidate[end].isLetterOrDigit())
                        }
                    } ?: candidates.last()
                }
                if (!TextUtils.equals(text, selected)) text = selected
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            gravity = Gravity.CENTER
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
            background = ContextCompat.getDrawable(context, R.drawable.workspace_label_backing)
            setTextColor(ContextCompat.getColor(context, R.color.icon_label_color))
            typeface = ResourcesCompat.getFont(context, R.font.inter_medium)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            letterSpacing = 0.041667f
            val padding = (4 * resources.displayMetrics.density + 0.5f).toInt()
            setPadding(padding, padding, padding, padding)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setText(R.string.widget_unavailable)
        }
        placeholder = if (view == null) child as TextView else null
        addView(
            child,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ).apply {
                if (view == null) {
                    val margin = (4 * resources.displayMetrics.density + 0.5f).toInt()
                    setMargins(margin, margin, margin, margin)
                }
            },
        )
    }

    private var lastReportedHost: AppWidgetHostView? = null
    private var lastReportedWidthDp = -1
    private var lastReportedHeightDp = -1

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val host = getChildAt(0) as? AppWidgetHostView ?: return
        if (host.width <= 0 || host.height <= 0) return
        val density = resources.displayMetrics.density
        val widthDp = (host.width / density).toInt()
        val heightDp = (host.height / density).toInt()
        if (host === lastReportedHost && widthDp == lastReportedWidthDp && heightDp == lastReportedHeightDp) return
        host.updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp)
        lastReportedHost = host
        lastReportedWidthDp = widthDp
        lastReportedHeightDp = heightDp
    }
}
