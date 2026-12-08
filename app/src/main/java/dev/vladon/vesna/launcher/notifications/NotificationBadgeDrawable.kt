package dev.vladon.vesna.launcher.notifications

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import dev.vladon.vesna.launcher.settings.MIN_STYLE_ACCENT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_TONE_DIFFERENCE
import dev.vladon.vesna.launcher.settings.effectiveAccentColor
import dev.vladon.vesna.launcher.settings.effectiveTextColor

/** Draws the chosen badge inside the artwork bounds, without changing the app icon. */
internal class NotificationBadgeDrawable(
    private val color: Int,
    private val count: Int,
    private val style: BadgeStyle,
    private val size: BadgeSize,
    private val position: BadgePosition,
    private val image: Drawable? = null,
    private val cornerRadius: Int = 100,
    private val outline: Boolean = false,
    private val textColor: Int? = null,
    private val accentColor: Int? = null,
    private val minimumTextContrast: Int = MIN_STYLE_TEXT_CONTRAST,
    private val minimumTextToneDifference: Int = MIN_STYLE_TEXT_TONE_DIFFERENCE,
    private val minimumAccentContrast: Int = MIN_STYLE_ACCENT_CONTRAST,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val automaticColor = if (ColorUtils.calculateContrast(Color.WHITE, this@NotificationBadgeDrawable.color) >= 4.5) Color.WHITE else Color.BLACK
        color = effectiveTextColor(textColor ?: automaticColor, this@NotificationBadgeDrawable.color, minimumTextToneDifference, minimumTextContrast)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val outlineColor = if (style == BadgeStyle.NUMERIC && outline) effectiveAccentColor(accentColor ?: textPaint.color, color, minimumAccentContrast) else Color.TRANSPARENT
    private val rect = RectF()
    private val clip = Path()
    private var opacity = 255

    override fun draw(canvas: Canvas) {
        val artworkSize = minOf(bounds.width(), bounds.height()).toFloat()
        if (artworkSize <= 0) return
        val fraction = when (style) {
            BadgeStyle.DOTS -> when (size) {
                BadgeSize.SMALL -> 0.20f
                BadgeSize.MEDIUM -> 0.26f
                BadgeSize.LARGE -> 0.32f
            }
            else -> when (size) {
                BadgeSize.SMALL -> 0.32f
                BadgeSize.MEDIUM -> 0.39f
                BadgeSize.LARGE -> 0.46f
            }
        }
        val diameter = artworkSize * fraction
        val label = if (style == BadgeStyle.NUMERIC) {
            textPaint.textSize = diameter * 0.58f
            textPaint.alpha = opacity
            if (count > 99) "99+" else count.toString()
        } else ""
        val width = if (style == BadgeStyle.NUMERIC) maxOf(diameter, textPaint.measureText(label) + diameter * 0.45f) else diameter
        val left = when (position) {
            BadgePosition.TOP_LEFT, BadgePosition.BOTTOM_LEFT -> bounds.left.toFloat()
            else -> bounds.right - width
        }
        val top = when (position) {
            BadgePosition.TOP_LEFT, BadgePosition.TOP_RIGHT -> bounds.top.toFloat()
            else -> bounds.bottom - diameter
        }
        rect.set(left, top, left + width, top + diameter)
        paint.color = color
        paint.alpha = opacity
        val radius = if (style == BadgeStyle.NUMERIC) diameter * cornerRadius.coerceIn(0, 100) / 200f else diameter / 2
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, radius, radius, paint)
        if (style == BadgeStyle.NUMERIC && outline) {
            val strokeWidth = maxOf(1f, diameter * 0.08f)
            val halfStroke = strokeWidth / 2f
            val strokeRadius = (radius - halfStroke).coerceAtLeast(0f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = strokeWidth
            paint.color = outlineColor
            paint.alpha = opacity
            canvas.drawRoundRect(
                rect.left + halfStroke, rect.top + halfStroke,
                rect.right - halfStroke, rect.bottom - halfStroke,
                strokeRadius, strokeRadius, paint
            )
        }
        if (style == BadgeStyle.DYNAMIC && image != null) {
            clip.reset()
            clip.addOval(rect, Path.Direction.CW)
            val checkpoint = canvas.save()
            canvas.clipPath(clip)
            image.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
            image.alpha = opacity
            image.draw(canvas)
            canvas.restoreToCount(checkpoint)
        } else if (style == BadgeStyle.NUMERIC) {
            val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
            canvas.drawText(label, rect.centerX(), baseline, textPaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        opacity = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        textPaint.colorFilter = colorFilter
        image?.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
