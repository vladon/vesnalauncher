package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.FolderBackgroundShape
import dev.vladon.vesna.launcher.settings.FolderIconLayout
import dev.vladon.vesna.launcher.settings.FolderPreferences
import dev.vladon.vesna.launcher.settings.IconShapeMode
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.paletteScheme
import dev.vladon.vesna.launcher.workspace.FolderPin
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal class FolderPreviewDrawable(private val resources: Resources, private val members: List<FolderPin>) : Drawable(), Drawable.Callback {
    private val artwork = arrayOfNulls<Drawable>(minOf(members.size, 9))
    private val artworkLoaded = BooleanArray(artwork.size)
    private var currentColorFilter: ColorFilter? = null

    private fun artworkAt(index: Int): Drawable? {
        if (artworkLoaded[index]) return artwork[index]
        artworkLoaded[index] = true
        val source = members[index].app.icon ?: return null
        val icon = source.constantState?.newDrawable(resources)?.mutate()
        val result = when {
            icon == null -> {
                val size = (30 * resources.displayMetrics.density).roundToInt()
                val callback = source.callback
                try {
                    BitmapDrawable(resources, (if (IconShape.mode != IconShapeMode.SYSTEM && source is AdaptiveIconDrawable) RoundedSquareIcon(source, IconShape.mode, IconShape.custom) else source).toBitmap(size, size))
                } finally {
                    source.callback = callback
                }
            }
            IconShape.mode != IconShapeMode.SYSTEM && icon is AdaptiveIconDrawable -> RoundedSquareIcon(icon, IconShape.mode, IconShape.custom)
            else -> icon
        }
        result.alpha = opacity
        result.colorFilter = currentColorFilter
        result.callback = this
        result.setVisible(isVisible, false)
        artwork[index] = result
        return result
    }
    private var layout = FolderIconLayout.GRID_2
    private var shape = FolderBackgroundShape.ADAPTIVE
    private var clips = true
    private var drawsOutline = true
    private var plateColor = 0x99FFFFFF.toInt()
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = plateColor }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE }
    private val clip = Path()
    private var adaptiveMask: Path? = null
    private var diameter = 0f
    private var opacity = 255

    fun applyPreferences(context: Context, previewLayout: FolderIconLayout? = null, previewShape: FolderBackgroundShape? = null, previewColor: Int? = null) {
        val preferences = FolderPreferences(context)
        layout = previewLayout ?: preferences.iconLayout
        shape = previewShape ?: preferences.backgroundShape
        adaptiveMask = if (shape == FolderBackgroundShape.ADAPTIVE && IconShape.mode == IconShapeMode.SYSTEM) {
            (context.getDrawable(R.mipmap.ic_launcher) as? AdaptiveIconDrawable)?.let { icon ->
                icon.setBounds(0, 0, 100, 100)
                Path(icon.iconMask).apply { transform(Matrix().apply { setScale(.01f, .01f) }) }
            }
        } else null
        clips = preferences.clipToBackground
        drawsOutline = previewColor == null && preferences.outline
        rim.color = context.paletteScheme().outline.toArgb()
        rim.alpha = opacity
        plateColor = previewColor ?: if (preferences.matchWindowColor) {
            val color = context.paletteFolderSurface(SurfaceStylePreferences(context).get(StyleSurface.FOLDER))
            ColorUtils.setAlphaComponent(color, 153)
        } else preferences.iconBackgroundColor
        plate.color = plateColor
        plate.alpha = Color.alpha(plateColor) * opacity / 255
        onBoundsChange(bounds)
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        diameter = minOf(bounds.width(), bounds.height()).toFloat()
        rim.strokeWidth = diameter * 0.018f
        clip.reset()
        if (diameter <= 0f) return
        if (shape == FolderBackgroundShape.PLATFORM) {
            clip.moveTo(.16f, .42f); clip.lineTo(.84f, .42f)
            clip.lineTo(.95f, .9f); clip.lineTo(.05f, .9f); clip.close()
        } else {
            val mode = if (shape == FolderBackgroundShape.ADAPTIVE) IconShape.mode else IconShapeMode.valueOf(shape.name)
            clip.set(adaptiveMask ?: iconShapePath(mode, IconShape.custom))
        }
        clip.transform(Matrix().apply {
            setScale(diameter, diameter)
            postTranslate(bounds.exactCenterX() - diameter / 2f, bounds.exactCenterY() - diameter / 2f)
        })
        placeArtwork(bounds)
    }

    override fun onLayoutDirectionChanged(layoutDirection: Int): Boolean {
        placeArtwork(bounds)
        return true
    }

    private fun visibleArtworkCount(): Int = minOf(artwork.size, when (layout) {
        FolderIconLayout.GRID_2 -> 4
        FolderIconLayout.GRID_3, FolderIconLayout.RADIAL_9 -> 9
        FolderIconLayout.RADIAL_5 -> 5
        FolderIconLayout.STACK, FolderIconLayout.FAN, FolderIconLayout.LINE -> 3
    })

    private fun placeArtwork(bounds: Rect) {
        val count = visibleArtworkCount()
        for (index in count until artwork.size) artwork[index]?.setVisible(false, false)
        if (diameter <= 0f) return
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val size = (diameter * when (layout) {
            FolderIconLayout.GRID_2 -> if (count == 1) .58f else .47f
            FolderIconLayout.GRID_3 -> .30f
            FolderIconLayout.RADIAL_5 -> .35f
            FolderIconLayout.RADIAL_9 -> .25f
            else -> .58f
        }).roundToInt()
        for (index in 0 until count) {
            val icon = artworkAt(index) ?: continue
            icon.setVisible(isVisible, false)
            var x = 0f
            var y = 0f
            when (layout) {
                FolderIconLayout.GRID_2 -> {
                    x = (when {
                        count == 1 || count == 3 && index == 2 -> 0
                        index % 2 == 0 -> -1
                        else -> 1
                    }) * .27f
                    y = (if (count <= 2) 0 else if (index < 2) -1 else 1) * .24f
                }
                FolderIconLayout.GRID_3 -> { x = (index % 3 - 1) * .31f; y = (index / 3 - 1) * .31f }
                FolderIconLayout.RADIAL_5, FolderIconLayout.RADIAL_9 -> {
                    val angle = -PI / 2 + 2 * PI * index / count.coerceAtLeast(1)
                    x = (.30 * cos(angle)).toFloat()
                    y = (.30 * sin(angle)).toFloat()
                }
                FolderIconLayout.STACK -> { x = (index - 1) * .13f; y = (1 - index) * .13f }
                FolderIconLayout.FAN -> { x = (index - 1) * .18f; y = if (index == 1) .08f else 0f }
                FolderIconLayout.LINE -> y = (index - 1) * .18f
            }
            val left = (bounds.exactCenterX() + (if (rtl) -x else x) * diameter - size / 2f).roundToInt()
            val top = (bounds.exactCenterY() + y * diameter - size / 2f).roundToInt()
            icon.setBounds(left, top, left + size, top + size)
            icon.layoutDirection = layoutDirection
        }
    }

    override fun draw(canvas: Canvas) {
        if (diameter <= 0f) return
        canvas.drawPath(clip, plate)
        val save = canvas.save()
        if (clips) canvas.clipPath(clip)
        for (index in 0 until visibleArtworkCount()) artwork[index]?.draw(canvas)
        canvas.restoreToCount(save)
        if (drawsOutline) {
            val outlineSave = canvas.save()
            canvas.clipPath(clip)
            canvas.drawPath(clip, rim)
            canvas.restoreToCount(outlineSave)
        }
    }

    override fun invalidateDrawable(who: Drawable) {
        invalidateSelf()
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        scheduleSelf(what, `when`)
    }

    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        unscheduleSelf(what)
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        val count = visibleArtworkCount()
        for (index in artwork.indices) artwork[index]?.setVisible(visible && index < count, restart)
        return changed
    }

    override fun setAlpha(alpha: Int) {
        if (opacity == alpha) return
        opacity = alpha
        plate.alpha = alpha * Color.alpha(plateColor) / 255
        rim.alpha = alpha
        for (icon in artwork) icon?.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = opacity

    override fun setColorFilter(colorFilter: ColorFilter?) {
        currentColorFilter = colorFilter
        plate.colorFilter = colorFilter
        rim.colorFilter = colorFilter
        for (icon in artwork) icon?.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
