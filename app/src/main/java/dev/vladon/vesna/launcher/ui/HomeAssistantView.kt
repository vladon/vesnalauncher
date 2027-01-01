package dev.vladon.vesna.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.view.ViewOutlineProvider
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.HomeSearchAppearance
import dev.vladon.vesna.launcher.settings.HomeSearchIcon
import dev.vladon.vesna.launcher.settings.HomeSearchOptions
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.HOME_SEARCH_WALLPAPER_BACKING
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.readableStyleColor
import kotlin.math.roundToInt

internal fun applyHomeSearchBarStyle(
    bar: LinearLayout,
    style: SurfaceStyle,
    appearance: HomeSearchAppearance = HomeSearchAppearance.Default,
    previewFill: Int? = null,
    options: HomeSearchOptions = HomeSearchOptions.Default,
) {
    val context = bar.context
    val barPaddingStart = bar.paddingStart
    val barPaddingTop = bar.paddingTop
    val barPaddingEnd = bar.paddingEnd
    val barPaddingBottom = bar.paddingBottom
    val fill = previewFill ?: style.surface ?: context.vesnaPaletteColor(R.attr.home_control_surface)
    val backed = appearance.wireframe || appearance.transparency > 0
    val inkBackground = if (backed) HOME_SEARCH_WALLPAPER_BACKING else fill
    val customInk = style.accent?.let { style.effectiveAccent(it, inkBackground) } ?: style.text
    val ink = customInk ?: context.vesnaPaletteColor(R.attr.home_control_on_surface)
    val accent = customInk ?: context.vesnaPaletteColor(R.attr.home_control_secondary)
    val dotTint = if (style.accent == null) style.readableText(ink, inkBackground) else readableStyleColor(ink, inkBackground)
    val accentTint = if (style.accent == null) style.readableText(style.effectiveAccent(accent, inkBackground), inkBackground)
        else readableStyleColor(accent, inkBackground)
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).roundToInt()
    val previous = bar.background as LayerDrawable
    val leftInset = previous.getLayerInsetLeft(0)
    val rightInset = previous.getLayerInsetRight(0)
    val background = requireNotNull(ContextCompat.getDrawable(context, R.drawable.home_search_bar)).mutate() as LayerDrawable
    background.setLayerInset(0, leftInset, 0, rightInset, 0)
    val inset = background.getDrawable(0) as InsetDrawable
    fun surface(color: Int, strokeColor: Int? = null, strokeWidth: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = appearance.radiusDp * density
        if (strokeColor != null) setStroke(dp(strokeWidth).coerceAtLeast(1), strokeColor)
    }
    fun focusRing(oval: Boolean): StateListDrawable {
        val black = surface(Color.TRANSPARENT, Color.BLACK, 3).apply { if (oval) shape = GradientDrawable.OVAL }
        val white = surface(Color.TRANSPARENT, Color.WHITE, 1).apply { if (oval) shape = GradientDrawable.OVAL }
        val layers = LayerDrawable(arrayOf(black, white))
        val ring = InsetDrawable(layers, dp(2), dp(if (oval) 2 else 4), dp(2), dp(if (oval) 2 else 4))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), ring)
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
    }
    inset.drawable = if (appearance.wireframe) {
        LayerDrawable(arrayOf(surface(Color.TRANSPARENT, Color.BLACK, 3), surface(Color.TRANSPARENT, Color.WHITE, 1)))
    } else {
        surface(ColorUtils.setAlphaComponent(fill, ((100 - appearance.transparency) * 255f / 100f).roundToInt()))
    }
    bar.backgroundTintList = null
    bar.background = background
    bar.setPaddingRelative(barPaddingStart, barPaddingTop, barPaddingEnd, barPaddingBottom)
    if (appearance == HomeSearchAppearance.Default) bar.backgroundTintList = ColorStateList.valueOf(fill)
    bar.elevation = if (appearance.shadow) dp(4).toFloat() else 0f
    bar.outlineProvider = if (appearance.shadow) object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val current = view.background as LayerDrawable
            outline.setRoundRect(current.getLayerInsetLeft(0), dp(2),
                view.width - current.getLayerInsetRight(0), view.height - dp(2), appearance.radiusDp * density)
            outline.alpha = 1f
        }
    } else ViewOutlineProvider.BACKGROUND

    val action = bar.findViewById<View>(R.id.home_search_action)
    val focus = requireNotNull(ContextCompat.getDrawable(context, R.drawable.home_search_focus)).mutate()
    action.foregroundTintList = null
    if (backed) {
        focus.setTint(dotTint)
        action.foreground = LayerDrawable(arrayOf(focus, focusRing(false))).apply {
            paddingMode = LayerDrawable.PADDING_MODE_STACK
        }
    } else {
        action.foreground = focus
        action.foregroundTintList = ColorStateList.valueOf(dotTint)
    }
    val icon = bar.findViewById<ImageView>(R.id.home_search_icon)
    icon.background = if (backed) GradientDrawable().apply { setColor(HOME_SEARCH_WALLPAPER_BACKING); cornerRadius = dp(4).toFloat() } else null
    if (icon.tag != options.icon) {
        if (icon.imageTintList != null) icon.imageTintList = null
        if (icon.tag != null || options.icon != HomeSearchIcon.DEFAULT) {
            icon.setImageResource(options.icon.drawable)
        }
        icon.tag = options.icon
    }
    if (options.icon == HomeSearchIcon.DEFAULT) {
        val layers = icon.drawable.mutate() as LayerDrawable
        layers.findDrawableByLayerId(R.id.home_search_dots).setTint(dotTint)
        layers.findDrawableByLayerId(R.id.home_search_magnifier).setTint(if (options.monochrome) dotTint else accentTint)
    } else {
        icon.imageTintList = ColorStateList.valueOf(if (options.monochrome) dotTint else accentTint)
    }
    val assistant = bar.findViewById<HomeAssistantView>(R.id.home_assistant)
    fun styleButton(button: ImageView, isAssistant: Boolean) {
        button.imageTintList = if (isAssistant && !options.monochrome) null
            else ColorStateList.valueOf(if (options.monochrome) dotTint else accentTint)
        val states = requireNotNull(ContextCompat.getDrawable(context, R.drawable.home_control_states)).mutate()
        val start = button.paddingStart
        val top = button.paddingTop
        val end = button.paddingEnd
        val bottom = button.paddingBottom
        button.backgroundTintList = null
        if (backed) {
            states.setTint(dotTint)
            val backing = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(HOME_SEARCH_WALLPAPER_BACKING) }
            button.background = LayerDrawable(arrayOf(InsetDrawable(backing, dp(8)), states, focusRing(true))).apply {
                paddingMode = LayerDrawable.PADDING_MODE_STACK
            }
        } else {
            button.background = states
            button.backgroundTintList = ColorStateList.valueOf(dotTint)
        }
        button.setPaddingRelative(start, top, end, bottom)
    }
    styleButton(assistant, true)
    val strip = bar.findViewWithTag<ViewGroup>("home:bar-actions")
    val row = strip?.getChildAt(0) as? LinearLayout
    if (row != null) for (index in 0 until row.childCount) {
        val button = row.getChildAt(index) as ImageView
        if (button !== assistant) styleButton(button, false)
    }
}

internal fun configureLandscapeHomeSearchBar(bar: LinearLayout) {
    val density = bar.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val action = bar.findViewById<View>(R.id.home_search_action)
    val icon = bar.findViewById<View>(R.id.home_search_icon)
    action.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    action.setPadding(0, 0, 0, 0)
    icon.layoutParams = FrameLayout.LayoutParams(icon.layoutParams as FrameLayout.LayoutParams).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        leftMargin = 0
        rightMargin = 0
        marginStart = 0
        marginEnd = 0
        topMargin = dp(12)
    }
}

internal fun applyHomeSearchSurfaceInset(bar: LinearLayout, landscape: Boolean) {
    val background = bar.background.mutate() as LayerDrawable
    val inset = if (landscape) (LANDSCAPE_SEARCH_SURFACE_INSET_DP * bar.resources.displayMetrics.density + .5f).toInt() else 0
    if (background.getLayerInsetLeft(0) != inset || background.getLayerInsetRight(0) != inset) {
        val bounds = background.bounds
        val left = bounds.left
        val top = bounds.top
        val right = bounds.right
        val bottom = bounds.bottom
        background.setLayerInset(0, inset, 0, inset, 0)
        background.setBounds(0, 0, 0, 0)
        background.setBounds(left, top, right, bottom)
        bar.invalidateOutline()
        bar.invalidate()
    }
}

internal fun launchHomeAssistant(context: Context): Boolean {
    val intent = Intent(Intent.ACTION_ASSIST)
    try {
        context.startActivity(intent)
        return true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.home_assistant_unavailable, Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, R.string.home_assistant_unavailable, Toast.LENGTH_SHORT).show()
    }
    return false
}

class HomeAssistantView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ImageView(context, attrs) {
    internal var onLaunched: (() -> Unit)? = null
    private val preferences = WorkspacePreferences(context)
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED) updateVisibility()
    }

    init {
        updateVisibility()
        isFocusable = true
        setOnClickListener { if (launchHomeAssistant(context)) onLaunched?.invoke() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        preferences.registerListener(preferenceListener)
        updateVisibility()
    }

    override fun onDetachedFromWindow() {
        preferences.unregisterListener(preferenceListener)
        super.onDetachedFromWindow()
    }

    private fun updateVisibility() {
        visibility = if (preferences.searchBarAssistantEnabled) View.VISIBLE else View.GONE
    }
}
