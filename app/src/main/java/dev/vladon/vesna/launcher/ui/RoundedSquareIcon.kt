package dev.vladon.vesna.launcher.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import dev.vladon.vesna.launcher.platform.PublisherLiveIcon
import dev.vladon.vesna.launcher.settings.CustomIconShape
import dev.vladon.vesna.launcher.settings.IconCorner
import dev.vladon.vesna.launcher.settings.IconCornerType
import dev.vladon.vesna.launcher.settings.IconShapeMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object IconShape {
    @Volatile var mode = IconShapeMode.SYSTEM
    @Volatile var custom = CustomIconShape()
}

/** Builds masks in unit coordinates so previews and icons share exactly the same geometry. */
internal fun iconShapePath(mode: IconShapeMode, custom: CustomIconShape = CustomIconShape()): Path {
    val path = Path()
    fun polygon(sides: Int, rotation: Double) {
        for (i in 0 until sides) {
            val angle = rotation + 2 * PI * i / sides
            val x = .5f + .5f * cos(angle).toFloat()
            val y = .5f + .5f * sin(angle).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }
    fun corners(values: List<IconCorner>) {
        // Corner order is top-left, top-right, bottom-right, bottom-left.
        val points = arrayOf(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f), floatArrayOf(1f, 1f), floatArrayOf(0f, 1f))
        val radii = values.map { it.percent.coerceIn(0, 100) / 200f }
        for (i in 0..3) {
            val previous = points[(i + 3) % 4]; val point = points[i]; val next = points[(i + 1) % 4]
            val r = radii[i]
            val sx = point[0] + (previous[0] - point[0]) * r
            val sy = point[1] + (previous[1] - point[1]) * r
            val ex = point[0] + (next[0] - point[0]) * r
            val ey = point[1] + (next[1] - point[1]) * r
            if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            when (values[i].type) {
                IconCornerType.CROP -> path.lineTo(ex, ey)
                else -> {
                    val k = if (values[i].type == IconCornerType.ROUND) .55228475f else .82f
                    path.cubicTo(sx + (point[0] - sx) * k, sy + (point[1] - sy) * k,
                        ex + (point[0] - ex) * k, ey + (point[1] - ey) * k, ex, ey)
                }
            }
        }
        path.close()
    }
    fun uniform(type: IconCornerType, percent: Int) = corners(List(4) { IconCorner(type, percent) })
    when (mode) {
        IconShapeMode.SYSTEM, IconShapeMode.ROUND -> uniform(IconCornerType.ROUND, 100)
        IconShapeMode.SQUIRCLE -> uniform(IconCornerType.SQUIRCLE, 100)
        IconShapeMode.ROUNDED_SQUARE -> uniform(IconCornerType.ROUND, 44)
        IconShapeMode.SQUARE -> uniform(IconCornerType.ROUND, 0)
        IconShapeMode.TEARDROP -> corners(listOf(IconCorner(), IconCorner(), IconCorner(percent = 0), IconCorner()))
        IconShapeMode.PEBBLE -> corners(listOf(IconCorner(percent = 80), IconCorner(), IconCorner(percent = 80), IconCorner()))
        IconShapeMode.CROP -> uniform(IconCornerType.CROP, 40)
        IconShapeMode.CUSTOM -> corners(custom.corners)
        IconShapeMode.PENTAGON -> polygon(5, -PI / 2)
        IconShapeMode.HEXAGON_FLAT -> polygon(6, 0.0)
        IconShapeMode.HEXAGON_POINT -> polygon(6, -PI / 2)
        IconShapeMode.HEPTAGON -> polygon(7, -PI / 2)
        IconShapeMode.OCTAGON -> polygon(8, PI / 8)
        IconShapeMode.FLOWER -> {
            for (i in 0..96) {
                val a = 2 * PI * i / 96
                val r = .44 + .06 * cos(4 * a)
                val x = (.5 + r * cos(a)).toFloat(); val y = (.5 + r * sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        IconShapeMode.VESSEL -> {
            path.moveTo(.15f, 0f); path.lineTo(.85f, 0f)
            path.cubicTo(1f, 0f, 1f, .12f, .95f, .23f)
            path.cubicTo(.9f, .34f, 1f, .4f, .95f, .5f)
            path.cubicTo(.9f, .6f, 1f, .66f, .95f, .77f)
            path.cubicTo(1f, .88f, 1f, 1f, .85f, 1f)
            path.lineTo(.15f, 1f)
            path.cubicTo(0f, 1f, 0f, .88f, .05f, .77f)
            path.cubicTo(.1f, .66f, 0f, .6f, .05f, .5f)
            path.cubicTo(.1f, .4f, 0f, .34f, .05f, .23f)
            path.cubicTo(0f, .12f, 0f, 0f, .15f, 0f); path.close()
        }
    }
    return path
}

internal class RoundedSquareIcon(
    private val source: AdaptiveIconDrawable,
    private val mode: IconShapeMode = IconShapeMode.ROUNDED_SQUARE,
    private val custom: CustomIconShape = CustomIconShape(),
) : Drawable(), Drawable.Callback {
    private val mask = Path()
    private val layerBounds = Rect()

    init { source.callback = this }

    override fun onBoundsChange(bounds: Rect) {
        mask.set(iconShapePath(mode, custom))
        mask.transform(Matrix().apply { setScale(bounds.width().toFloat(), bounds.height().toFloat()); postTranslate(bounds.left.toFloat(), bounds.top.toFloat()) })
        val dx = bounds.width() / 4; val dy = bounds.height() / 4
        layerBounds.set(bounds.left - dx, bounds.top - dy, bounds.right + dx, bounds.bottom + dy)
    }
    override fun draw(canvas: Canvas) {
        (source as? PublisherLiveIcon)?.let { it.drawShaped(canvas, mask, layerBounds, bounds); return }
        val checkpoint = canvas.save()
        canvas.clipPath(mask)
        source.background?.let { it.bounds = layerBounds; it.draw(canvas) }
        source.foreground?.let { it.bounds = layerBounds; it.draw(canvas) }
        canvas.restoreToCount(checkpoint)
    }
    override fun isStateful() = source.isStateful
    override fun onStateChange(state: IntArray): Boolean { source.state = state; return true }
    override fun onLayoutDirectionChanged(direction: Int): Boolean { source.layoutDirection = direction; return true }
    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        val sourceChanged = source.setVisible(visible, restart)
        return changed || sourceChanged
    }
    override fun setAlpha(alpha: Int) = source.setAlpha(alpha)
    override fun setColorFilter(colorFilter: ColorFilter?) = source.setColorFilter(colorFilter)
    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getOutline(outline: Outline) {
        if (mode == IconShapeMode.ROUNDED_SQUARE) outline.setRoundRect(bounds, bounds.width() * .22f)
        else if (mask.isConvex) outline.setConvexPath(mask)
        else outline.setEmpty()
    }
}
