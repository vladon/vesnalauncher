package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View

/** Subtle independent gradients behind Home content and system icons, never over app artwork. */
internal class WallpaperShadeView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var topEnabled = false
    private var bottomEnabled = false
    private var topColor = Color.BLACK
    private var bottomColor = Color.BLACK

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        setWillNotDraw(false)
    }

    fun setShadows(top: Boolean, bottom: Boolean, topColor: Int, bottomColor: Int) {
        if (topEnabled == top && bottomEnabled == bottom && this.topColor == topColor && this.bottomColor == bottomColor) return
        topEnabled = top
        bottomEnabled = bottom
        this.topColor = topColor
        this.bottomColor = bottomColor
        updateShaders()
        invalidate()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        updateShaders()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val extent = minOf(height.toFloat(), 192f * density)
        if (topEnabled && topPaint.shader != null) canvas.drawRect(0f, 0f, width.toFloat(), extent, topPaint)
        if (bottomEnabled && bottomPaint.shader != null) {
            canvas.drawRect(0f, height - extent, width.toFloat(), height.toFloat(), bottomPaint)
        }
    }

    private fun updateShaders() {
        val extent = minOf(height.toFloat(), 192f * density)
        if (extent <= 0f) {
            topPaint.shader = null
            bottomPaint.shader = null
            return
        }
        topPaint.shader = if (topEnabled) LinearGradient(
            0f, 0f, 0f, extent,
            shade(topColor), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        ) else null
        bottomPaint.shader = if (bottomEnabled) LinearGradient(
            0f, height - extent, 0f, height.toFloat(),
            Color.TRANSPARENT, shade(bottomColor), Shader.TileMode.CLAMP,
        ) else null
    }

    private fun shade(color: Int): Int {
        val alpha = if (Color.red(color) > 0) 0x32 else 0x60
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }
}
