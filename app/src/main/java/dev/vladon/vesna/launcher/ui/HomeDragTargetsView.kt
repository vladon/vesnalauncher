package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.content.res.ResourcesCompat
import dev.vladon.vesna.launcher.R

internal enum class HomeDragTarget(@StringRes val label: Int) {
    REMOVE(R.string.menu_remove),
    INFO(R.string.menu_app_info),
    UNINSTALL(R.string.menu_uninstall),
}

/** Optional Home drag actions; ordinary item menus remain available to keyboard and TalkBack users. */
internal class HomeDragTargetsView(context: Context) : LinearLayout(context) {
    private val targets = LinkedHashMap<HomeDragTarget, TextView>()
    private val targetBounds = Rect()
    private val density = resources.displayMetrics.density
    private var highlighted: HomeDragTarget? = null

    init {
        orientation = HORIZONTAL
        visibility = GONE
        isFocusable = false
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = panelBackground()
        elevation = dp(8).toFloat()
    }

    fun show(actions: List<HomeDragTarget>) {
        removeAllViews()
        targets.clear()
        highlighted = null
        for (action in actions) {
            val label = context.getString(action.label)
            val button = TextView(context).apply {
                text = label
                contentDescription = label
                textSize = 16f
                typeface = ResourcesCompat.getFont(context, R.font.inter_medium)
                setTextColor(context.vesnaPaletteColor(R.attr.home_control_on_surface))
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(8), dp(16), dp(8))
                minimumHeight = dp(56)
                minWidth = dp(48)
                isClickable = false
                isFocusable = false
                background = targetBackground(false)
            }
            addView(button, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                if (targets.isNotEmpty()) marginStart = dp(8)
            })
            targets[action] = button
        }
        visibility = if (targets.isEmpty()) GONE else VISIBLE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun highlight(target: HomeDragTarget?) {
        if (highlighted == target) return
        val previous = highlighted
        highlighted = target
        previous?.let { targets[it]?.background = targetBackground(false) }
        target?.let { targets[it]?.background = targetBackground(true) }
    }

    fun targetAt(root: ViewGroup, x: Float, y: Float): HomeDragTarget? {
        if (visibility != VISIBLE) return null
        val pointX = x.toInt()
        val pointY = y.toInt()
        for ((target, view) in targets) {
            targetBounds.set(0, 0, view.width, view.height)
            root.offsetDescendantRectToMyCoords(view, targetBounds)
            if (targetBounds.contains(pointX, pointY)) return target
        }
        return null
    }

    fun containsPoint(root: ViewGroup, x: Float, y: Float): Boolean {
        if (visibility != VISIBLE) return false
        targetBounds.set(0, 0, width, height)
        root.offsetDescendantRectToMyCoords(this, targetBounds)
        return targetBounds.contains(x.toInt(), y.toInt())
    }

    fun hide() {
        visibility = GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        clearFocus()
        removeAllViews()
        targets.clear()
        highlighted = null
    }

    private fun panelBackground() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(16).toFloat()
        setColor(context.vesnaPaletteColor(R.attr.vesna_surface_container))
        setStroke(dp(1), context.vesnaPaletteColor(R.attr.vesna_outline))
    }

    private fun targetBackground(selected: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(12).toFloat()
        setColor(context.vesnaPaletteColor(if (selected) R.attr.home_control_surface else R.attr.vesna_surface))
        setStroke(
            dp(if (selected) 2 else 1),
            context.vesnaPaletteColor(if (selected) R.attr.home_control_secondary else R.attr.vesna_outline),
        )
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
