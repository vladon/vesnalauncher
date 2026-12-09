package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.widget.Button
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.PageIndicator
import kotlin.math.ceil

/** A page picker button whose dots show the current page and total count. */
class WorkspacePageIndicator(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val primary = context.vesnaPaletteColor(R.attr.workspace_page_primary)
    private val outline = context.vesnaPaletteColor(R.attr.vesna_outline)
    private var selected = -1
    private var count = 0

    /** #174: the drawing style; Counter keeps today's dots plus the bar. */
    internal var mode: PageIndicator = PageIndicator.LINE
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    internal val preferredWidth: Int
        get() = ceil(((count + 1) * STEP_DP).coerceAtMost(MAX_WIDTH_DP) * density)
            .toInt().coerceAtLeast(suggestedMinimumWidth)

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    fun bind(position: Int, pageCount: Int) {
        if (position == selected && pageCount == count) return
        if (pageCount != count) requestLayout()
        selected = position
        count = pageCount
        contentDescription = if (position >= 0) {
            context.getString(R.string.workspace_page_position, position + 1, count)
        } else null
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(preferredWidth, widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val step = minOf(STEP_DP * density, width / (count + 1f))
        val y = height / 2f
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (index in 0 until count) {
            val slot = if (rtl) count - 1 - index else index
            val x = width / 2f + (slot - (count - 1) / 2f) * step
            if (index == selected) {
                paint.color = primary
                if (mode == PageIndicator.DOT || mode == PageIndicator.CIRCLE) {
                    canvas.drawCircle(x, y, 3f * density, paint)
                } else {
                    val radius = 3f * density
                    canvas.drawRoundRect(x - step / 2, y - radius, x + step / 2, y + radius, radius, radius, paint)
                }
            } else {
                paint.color = outline
                if (mode == PageIndicator.CIRCLE) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = density
                }
                canvas.drawCircle(x, y, 2.5f * density, paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    private companion object {
        const val STEP_DP = 12f
        // Leave 16 dp at each side of the full Home control row on a 320 dp display.
        const val MAX_WIDTH_DP = 80f
    }
}

class WorkspacePageIndicatorOverlay(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val primary = context.vesnaPaletteColor(R.attr.workspace_page_primary)
    private val outline = context.vesnaPaletteColor(R.attr.vesna_outline)
    private var position = 0f
    private var count = 0
    private val hide = Runnable {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() ||
            android.provider.Settings.Secure.getInt(context.contentResolver, "accessibility_remove_animations", 0) == 1
        ) {
            hideNow()
        } else {
            animate().alpha(0f).setDuration(200L).withEndAction {
                visibility = INVISIBLE
                alpha = 1f
            }.start()
        }
    }

    internal var mode: PageIndicator = PageIndicator.LINE
        set(value) {
            if (field == value) return
            field = value
            hideNow()
            invalidate()
        }

    internal fun bind(selected: Int, pageCount: Int) {
        val countChanged = count != pageCount
        if (countChanged) {
            removeCallbacks(hide)
            animate().cancel()
            alpha = 1f
        }
        count = pageCount
        position = selected.toFloat()
        if (selected !in 0 until pageCount || mode == PageIndicator.NONE) {
            hideNow()
        } else if (countChanged && visibility == VISIBLE) {
            finish()
        }
        invalidate()
    }

    internal fun showProgress(from: Int, to: Int, progress: Float, pageCount: Int) {
        count = pageCount
        if (mode == PageIndicator.NONE || from !in 0 until pageCount || to !in 0 until pageCount) {
            hideNow()
            return
        }
        removeCallbacks(hide)
        animate().cancel()
        alpha = 1f
        visibility = VISIBLE
        position = from + (to - from) * progress.coerceIn(0f, 1f)
        invalidate()
    }

    internal fun finish() {
        removeCallbacks(hide)
        if (visibility == VISIBLE) postDelayed(hide, 700L)
    }

    internal fun hideNow() {
        removeCallbacks(hide)
        animate().cancel()
        visibility = INVISIBLE
        alpha = 1f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (mode == PageIndicator.NONE || count <= 0) return

        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        paint.style = Paint.Style.FILL
        if (mode == PageIndicator.LINE) {
            val segmentWidth = width / count.toFloat()
            val visualPosition = if (rtl) count - 1 - position else position
            val left = visualPosition * segmentWidth
            paint.color = primary
            paint.alpha = 128
            canvas.drawRect(left, height - density, left + segmentWidth, height.toFloat(), paint)
            paint.alpha = 255
            return
        }

        val step = minOf(12f * density, width / (count + 1f))
        val y = height / 2f
        val selected = position.toInt()
        for (index in 0 until count) {
            val slot = if (rtl) count - 1 - index else index
            val x = width / 2f + (slot - (count - 1) / 2f) * step
            if (index == selected) {
                paint.color = primary
                if (mode == PageIndicator.COUNTER) {
                    val radius = 3f * density
                    canvas.drawRoundRect(x - step / 2, y - radius, x + step / 2, y + radius, radius, radius, paint)
                } else {
                    canvas.drawCircle(x, y, 3f * density, paint)
                }
            } else {
                paint.color = outline
                if (mode == PageIndicator.CIRCLE) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = density
                }
                canvas.drawCircle(x, y, 2.5f * density, paint)
                paint.style = Paint.Style.FILL
            }
        }
        paint.style = Paint.Style.FILL
    }

    override fun onDetachedFromWindow() {
        hideNow()
        super.onDetachedFromWindow()
    }
}
