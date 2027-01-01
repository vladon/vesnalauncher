package dev.vladon.vesna.launcher.ui

import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.DrawerBarLogo
import dev.vladon.vesna.launcher.settings.DrawerBarOptions
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.launchDrawerBarAction
import kotlin.math.ceil

/** Keep the chosen logo while editing; only the action strip belongs to the empty query. */
internal class DrawerBarExtras(
    private val drawer: DrawerView,
    private val field: EditText,
    private val profileSwitch: Button,
    private val preferences: DrawerPreferences,
) {
    private val bar = field.parent as LinearLayout
    private val density = field.resources.displayMetrics.density
    private val target = ceil(48f * density).toInt()
    private val switchMaxWidth = profileSwitch.maxWidth
    val searchIcon: Drawable? = field.compoundDrawablesRelative[0]
    private val drawerIconGap = field.compoundDrawablePadding
    private val launcherIcon by lazy(LazyThreadSafetyMode.NONE) {
        (field.context.getDrawable(R.drawable.ic_home_app_search)!!.mutate() as LayerDrawable).apply {
            setBounds(0, 0, intrinsicWidth, intrinsicHeight)
        }
    }
    private var customIcon: Drawable? = null
    private var shownIcon = searchIcon
    private var showIcon = true
    private var options: DrawerBarOptions? = null
    private var placement = DrawerTabBarPlacement.NONE
    private var tint = 0
    private var scroller: HorizontalScrollView? = null
    val hasFocus: Boolean get() = scroller?.hasFocus() == true

    fun refresh(position: DrawerTabBarPlacement, styling: DrawerSurfaceStyling) {
        val next = if (!drawer.isSearchOpen && field.isVisible) preferences.barOptions else null
        val color = if (next?.monochrome == true) field.currentTextColor else styling.searchAccent
        if (drawer.isSearchOpen || next?.logo == DrawerBarLogo.DEFAULT) {
            launcherIcon.findDrawableByLayerId(R.id.home_search_dots).setTint(field.currentTextColor)
            launcherIcon.findDrawableByLayerId(R.id.home_search_magnifier).setTint(color)
        }
        if (next == options && position == placement && color == tint) return
        tint = color
        if (next != options || position != placement) {
            options = next
            placement = position
            customIcon = if (next != null && next.logo != DrawerBarLogo.DEFAULT && (next.logo != DrawerBarLogo.SEARCH || next.monochrome)) {
                field.context.getDrawable(next.logo.icon)?.mutate()?.apply { setBounds(0, 0, intrinsicWidth, intrinsicHeight) }
            } else null
            val focus = scroller?.findFocus()?.tag
            scroller?.let { bar.removeView(it) }
            scroller = if (next != null && next.actions.isNotEmpty()) createActions(next, position) else null
            updateQuery()
            if (focus != null && scroller?.findViewWithTag<View>(focus)?.requestFocus() != true && field.isVisible) field.requestFocus()
        }
        customIcon?.setTint(color)
        val row = scroller?.getChildAt(0) as? LinearLayout ?: return
        for (index in 0 until row.childCount) styling.styleIconButton(row.getChildAt(index) as ImageButton, color)
    }

    private fun createActions(bound: DrawerBarOptions, position: DrawerTabBarPlacement): HorizontalScrollView {
        val row = LinearLayout(field.context)
        for (action in bound.actions) {
            val button = ImageButton(field.context).apply {
                tag = "drawer:bar-action:${action.name}"
                contentDescription = context.getString(action.title)
                tooltipText = contentDescription
                isFocusable = true
                scaleType = ImageView.ScaleType.CENTER
                setPadding(0, 0, 0, 0)
                setImageResource(action.icon)
                setOnClickListener {
                    if (isAttachedToWindow && isShown && windowVisibility == View.VISIBLE && hasWindowFocus() &&
                        drawer.isOpen && !drawer.obscuredByFeed && !drawer.isSearchOpen && field.isShown && field.length() == 0 &&
                        preferences.searchBarPlacement == position && preferences.barOptions == bound
                    ) {
                        if (launchDrawerBarAction(context, action)) drawer.onBarActionLaunched()
                    }
                }
            }
            row.addView(button, LinearLayout.LayoutParams(target, target))
        }
        return HorizontalScrollView(field.context).apply {
            tag = "drawer:bar-actions"
            isFocusable = false
            addView(row)
            bar.addView(this, bar.indexOfChild(profileSwitch), LinearLayout.LayoutParams(WRAP_CONTENT, target))
        }
    }

    fun updateQuery() {
        val empty = field.length() == 0
        if (!empty && hasFocus) field.requestFocus()
        scroller?.isVisible = empty
        val useLauncherIcon = drawer.isSearchOpen || options?.logo == DrawerBarLogo.DEFAULT
        val icon = when {
            !showIcon -> null
            useLauncherIcon -> launcherIcon
            else -> customIcon ?: searchIcon
        }
        if (shownIcon !== icon) {
            shownIcon = icon
            field.compoundDrawablePadding = if (useLauncherIcon) (16f * density + 0.5f).toInt() else drawerIconGap
            field.setCompoundDrawablesRelative(icon, null, null, null)
        }
    }

    fun fit(width: Int, compact: Boolean) {
        val strip = scroller?.takeIf { it.isVisible }
        val reservedWidth = when {
            !field.isVisible -> 0
            strip != null -> 3 * target
            else -> target
        }
        val switchLimit = (width - reservedWidth).coerceIn(target, switchMaxWidth)
        if (profileSwitch.maxWidth != switchLimit) profileSwitch.maxWidth = switchLimit
        val available = if (profileSwitch.isVisible) {
            profileSwitch.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
            width - profileSwitch.measuredWidth
        } else width
        val visible = when {
            available < 2 * target -> false
            strip != null && available < 4 * target -> false
            customIcon != null && field.length() == 0 -> true
            else -> !compact
        }
        if (visible != showIcon) {
            showIcon = visible
            updateQuery()
        }
        if (strip == null) return
        val hint = field.hint ?: ""
        val natural = field.compoundPaddingLeft + field.compoundPaddingRight + ceil(field.paint.measureText(hint, 0, hint.length)).toInt()
        val reserved = maxOf(natural, if (showIcon) 3 * target else 2 * target)
        val content = (strip.getChildAt(0) as LinearLayout).childCount * target
        val viewport = (available - reserved).coerceIn(target, content)
        if (strip.layoutParams.width != viewport) strip.updateLayoutParams { this.width = viewport }
    }
}
