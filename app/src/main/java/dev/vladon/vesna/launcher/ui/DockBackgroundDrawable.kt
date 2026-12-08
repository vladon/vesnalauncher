package dev.vladon.vesna.launcher.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import dev.vladon.vesna.launcher.settings.DockBackgroundStyle
import dev.vladon.vesna.launcher.settings.IconCorner
import dev.vladon.vesna.launcher.settings.IconCornerType

/** Draws in caller-supplied bounds; padding and system insets are applied by the caller. */
internal class DockBackgroundDrawable(
    style: DockBackgroundStyle,
    defaultColor: Int,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var style = style
    private var defaultColor = defaultColor
    private var drawableAlpha = 255

    init {
        updateColor()
    }

    fun update(style: DockBackgroundStyle, defaultColor: Int) {
        if (this.style == style && this.defaultColor == defaultColor) return
        val cornersChanged = this.style.topLeft != style.topLeft ||
            this.style.topRight != style.topRight ||
            this.style.bottomRight != style.bottomRight ||
            this.style.bottomLeft != style.bottomLeft
        this.style = style
        this.defaultColor = defaultColor
        if (cornersChanged) rebuildPath(bounds)
        updateColor()
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        rebuildPath(bounds)
    }

    override fun draw(canvas: Canvas) {
        if (style.enabled && !bounds.isEmpty) canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) {
        val value = alpha.coerceIn(0, 255)
        if (drawableAlpha == value) return
        drawableAlpha = value
        updateColor()
        invalidateSelf()
    }

    override fun getAlpha(): Int = drawableAlpha

    override fun setColorFilter(colorFilter: ColorFilter?) {
        if (paint.colorFilter == colorFilter) return
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private fun updateColor() {
        val color = style.color ?: defaultColor
        paint.color = color
        paint.alpha = (Color.alpha(color) * drawableAlpha + 127) / 255
    }

    private fun rebuildPath(bounds: Rect) {
        path.rewind()
        if (bounds.isEmpty) return
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val right = bounds.right.toFloat()
        val bottom = bounds.bottom.toFloat()
        val maxRadius = minOf(right - left, bottom - top) / 2f
        val topLeft = maxRadius * style.topLeft.percent.coerceIn(0, 100) / 100f
        val topRight = maxRadius * style.topRight.percent.coerceIn(0, 100) / 100f
        val bottomRight = maxRadius * style.bottomRight.percent.coerceIn(0, 100) / 100f
        val bottomLeft = maxRadius * style.bottomLeft.percent.coerceIn(0, 100) / 100f

        path.moveTo(left, top + topLeft)
        corner(left, top + topLeft, left, top, left + topLeft, top, style.topLeft)
        path.lineTo(right - topRight, top)
        corner(right - topRight, top, right, top, right, top + topRight, style.topRight)
        path.lineTo(right, bottom - bottomRight)
        corner(right, bottom - bottomRight, right, bottom, right - bottomRight, bottom, style.bottomRight)
        path.lineTo(left + bottomLeft, bottom)
        corner(left + bottomLeft, bottom, left, bottom, left, bottom - bottomLeft, style.bottomLeft)
        path.close()
    }

    private fun corner(
        startX: Float,
        startY: Float,
        cornerX: Float,
        cornerY: Float,
        endX: Float,
        endY: Float,
        corner: IconCorner,
    ) {
        if (corner.type == IconCornerType.CROP) {
            path.lineTo(endX, endY)
        } else {
            val k = if (corner.type == IconCornerType.ROUND) .55228475f else .82f
            path.cubicTo(
                startX + (cornerX - startX) * k,
                startY + (cornerY - startY) * k,
                endX + (cornerX - endX) * k,
                endY + (cornerY - endY) * k,
                endX,
                endY,
            )
        }
    }
}
