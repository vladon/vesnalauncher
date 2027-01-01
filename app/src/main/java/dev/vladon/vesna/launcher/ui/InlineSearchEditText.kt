package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.widget.EditText

/** Draws the local result without inserting it into the editable query. */
class InlineSearchEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : EditText(context, attrs) {
    private val resultPaint = TextPaint()
    private val resultGap = 8f * resources.displayMetrics.density
    private var resultLabel: String? = null
    internal var inlineResult: String? = null
        set(value) {
            if (field == value) return
            field = value
            resultLabel = if (value == null || value.startsWith("= ")) value else "– $value"
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val label = resultLabel ?: return
        val textLayout = layout ?: return
        if (text.isNullOrEmpty()) return

        resultPaint.set(paint)
        resultPaint.color = currentHintTextColor
        val rtl = textLayout.getParagraphDirection(0) < 0
        val edge = compoundPaddingLeft + if (rtl) textLayout.getLineLeft(0) - resultGap else textLayout.getLineRight(0) + resultGap
        val visibleLeft = scrollX + compoundPaddingLeft
        val visibleRight = scrollX + width - compoundPaddingRight
        val available = if (rtl) edge - visibleLeft else visibleRight - edge
        if (available <= 0 || edge < visibleLeft || edge > visibleRight) return
        val displayed = if (resultPaint.measureText(label) <= available) label else {
            // A truncated equation could be mistaken for a different answer.
            if (label.startsWith("= ") || available < resultPaint.textSize * 3) return
            TextUtils.ellipsize(label, resultPaint, available, TextUtils.TruncateAt.END).toString()
        }
        val left = if (rtl) edge - resultPaint.measureText(displayed) else edge
        canvas.drawText(displayed, left, baseline.toFloat(), resultPaint)
    }
}
