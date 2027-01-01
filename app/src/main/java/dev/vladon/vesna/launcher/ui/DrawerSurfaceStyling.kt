package dev.vladon.vesna.launcher.ui

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.material3.ColorScheme
import androidx.core.graphics.ColorUtils
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerSearchAppearance
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.paletteScheme
import dev.vladon.vesna.launcher.settings.readableStyleColor
import dev.vladon.vesna.launcher.settings.withSearchBarFallback
import kotlin.math.roundToInt

/** Colors all drawer presentations without rebuilding the controls or their app contents. */
internal class DrawerSurfaceStyling(
    private val drawer: DrawerView,
    private val searchIcon: Drawable?,
    private val apps: DrawerAppsAdapter,
    private val pager: DrawerPager,
    private val searchActions: LinearLayout,
) {
    private val context = drawer.context
    private val drawerPreferences = DrawerPreferences(context)
    private val stylePreferences = SurfaceStylePreferences(context)
    private val density = context.resources.displayMetrics.density
    private val search = drawer.findViewById<EditText>(R.id.drawer_search)
    private var appliedSearchAppearance: DrawerSearchAppearance? = null
    private var appliedStyle: SurfaceStyle? = null
    private var appliedSearchStyle: SurfaceStyle? = null
    private var appliedBackground = 0
    private var appliedTabFill = 0
    private var appliedThemeSurface = 0
    private var appliedPaletteScheme: ColorScheme? = null
    private var appliedWindow: Boolean? = null
    private var appliedCloseInBar = false
    var searchAccent = 0
        private set
    var supportingTextColor = 0
        private set
    var calendarBackground = 0
        private set
    var calendarTextColor = 0
        private set
    var calendarActionColor = 0
        private set

    fun refresh() {
        val style = stylePreferences.get(StyleSurface.DRAWER)
        val searchStyle = stylePreferences.get(StyleSurface.DRAWER_SEARCH)
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val themeSurface = context.vesnaPaletteColor(R.attr.vesna_surface)
        val paletteScheme = context.paletteScheme()
        val mode = drawerPreferences.background
        val named = if (dark) mode.darkArgb else mode.lightArgb
        val background = style.surface ?: if (named != 0) named else themeSurface
        val window = drawer.isWindowSearchOpen
        val closeInBar = drawer.findViewById<View>(R.id.drawer_close).parent === search.parent
        val appearance = if (search.visibility == View.VISIBLE) drawerPreferences.searchAppearance else null
        if (style == appliedStyle && searchStyle == appliedSearchStyle && appearance == appliedSearchAppearance &&
            background == appliedBackground && themeSurface == appliedThemeSurface && paletteScheme == appliedPaletteScheme &&
            window == appliedWindow && closeInBar == appliedCloseInBar
        ) return
        appliedSearchAppearance = appearance
        val content = drawer.findViewById<View>(R.id.drawer_content)
        if (window) {
            drawer.background = null
            content.background = roundedSurface(background, 16)
            content.clipToOutline = true
            content.elevation = 8 * density
        } else {
            drawer.setBackgroundColor(background)
            content.background = null
            content.clipToOutline = false
            content.elevation = 0f
        }
        appliedWindow = window
        appliedCloseInBar = closeInBar
        appliedStyle = style
        appliedSearchStyle = searchStyle
        appliedBackground = background
        appliedThemeSurface = themeSurface
        appliedPaletteScheme = paletteScheme
        applyControls(style, searchStyle.withSearchBarFallback(StyleSurface.DRAWER_SEARCH, style), searchStyle.text != null, background)
    }

    private fun applyControls(style: SurfaceStyle, searchStyle: SurfaceStyle, customSearchText: Boolean, background: Int) {
        val controlSurface = context.vesnaPaletteColor(R.attr.home_control_surface)
        val appearance = appliedSearchAppearance
        val requestedFill = searchStyle.surface ?: if (drawer.isWindowSearchOpen) background else controlSurface
        val searchFill = appearance?.fill(requestedFill, background) ?: background
        val tabFill = context.vesnaPaletteColor(R.attr.vesna_surface_container)
        appliedTabFill = tabFill
        val text = style.text ?: context.vesnaPaletteColor(R.attr.home_control_on_surface)
        val supporting = style.text ?: context.vesnaPaletteColor(R.attr.vesna_on_surface_variant)
        val searchText = searchStyle.text ?: context.vesnaPaletteColor(R.attr.home_control_on_surface)
        val searchSupporting = searchStyle.text ?: context.vesnaPaletteColor(R.attr.vesna_on_surface_variant)
        val requestedAccent = style.accent ?: context.vesnaPaletteColor(R.attr.home_control_secondary)
        val accent = style.effectiveAccent(requestedAccent, background)
        searchAccent = if (customSearchText) searchStyle.readableText(searchText, searchFill) else readableStyleColor(searchStyle.effectiveAccent(searchStyle.accent ?: requestedAccent, searchFill), searchFill)
        val backgroundAccent = readableStyleColor(accent, background)
        calendarBackground = if (style.surface != null) background else tabFill
        calendarTextColor = style.readableText(text, calendarBackground)
        calendarActionColor = style.readableText(if (style.accent != null) accent else text, calendarBackground)
        val selectedText = style.readableText(style.text ?: Color.BLACK, accent)
        val stroke = density.roundToInt().coerceAtLeast(1)
        val bar = drawer.findViewById<View>(R.id.drawer_search_bar)
        bar.background = appearance?.let {
            val fill = if (it.wireframe) Color.TRANSPARENT else searchFill
            val resting = roundedSurface(fill, it.radiusDp)
            if (it.wireframe) resting.setStroke(stroke, searchAccent)
            val active = roundedSurface(fill, it.radiusDp).apply { setStroke(2 * stroke, searchAccent) }
            StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_activated), active)
                addState(intArrayOf(), resting)
            }
        }
        val shadow = appearance?.shadow == true
        drawer.findViewById<LinearLayout>(R.id.drawer_header).clipChildren = !shadow
        bar.elevation = if (shadow) 4 * density else 0f
        bar.outlineProvider = if (shadow && appearance?.wireframe == true) WireframeOutline else ViewOutlineProvider.BACKGROUND
        // With search hidden the same row can still hold the work-profile switch.
        search.setTextColor(if (appearance == null) style.readableText(text, background) else searchStyle.readableText(searchText, searchFill))
        search.setHintTextColor(searchStyle.readableText(searchSupporting, searchFill))
        searchIcon?.mutate()?.setTint(searchAccent)
        // Older releases use the XML caret, which already contrasts with the theme search fill.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            search.textCursorDrawable?.mutate()?.let { cursor ->
                cursor.setTint(searchAccent)
                search.textCursorDrawable = cursor
            }
        }
        val onSearch = if (customSearchText) searchAccent else readableStyleColor(if (style.accent != null) searchAccent else supporting, searchFill)
        styleIconButton(drawer.findViewById(R.id.drawer_close), if (appliedCloseInBar) onSearch else readableStyleColor(if (style.accent != null) accent else text, background))
        styleIconButton(drawer.findViewById(R.id.drawer_clear_search), onSearch)

        val selected = intArrayOf(android.R.attr.state_selected)
        val focused = intArrayOf(android.R.attr.state_focused)
        val selectedFocused = intArrayOf(android.R.attr.state_selected, android.R.attr.state_focused)
        val default = intArrayOf()
        val tabText = style.readableText(supporting, tabFill)
        val tabLabelColors = ColorStateList(arrayOf(selected, default), intArrayOf(selectedText, tabText))
        val feedback = ColorStateList.valueOf(context.getColor(R.color.home_control_focus_press))
        val inset = (4 * density).roundToInt()
        val selectedNeedsOutline = ColorUtils.calculateContrast(accent, ColorUtils.compositeColors(tabFill, background or 0xFF000000.toInt())) < 3
        val unselectedFocus = readableStyleColor(accent, tabFill)
        for (id in intArrayOf(R.id.drawer_tab_apps, R.id.drawer_tab_work)) {
            val fills = StateListDrawable().apply {
                addState(selectedFocused, roundedSurface(accent, 12).apply { setStroke(2 * stroke, selectedText) })
                addState(focused, roundedSurface(tabFill, 12).apply { setStroke(2 * stroke, unselectedFocus) })
                addState(selected, roundedSurface(accent, 12).apply {
                    if (selectedNeedsOutline) setStroke(stroke, selectedText)
                })
                addState(default, roundedSurface(tabFill, 12))
            }
            drawer.findViewById<TextView>(id).apply {
                this.background = InsetDrawable(RippleDrawable(feedback, fills, null), 0, inset, 0, inset)
                setTextColor(tabLabelColors)
            }
        }

        fun historyFill(underline: Boolean, focus: Boolean) = LayerDrawable(arrayOf(
            roundedSurface(Color.TRANSPARENT, 0).apply { if (focus) setStroke(2 * stroke, backgroundAccent) },
            roundedSurface(if (underline) backgroundAccent else Color.TRANSPARENT, 0),
        )).apply {
            setLayerHeight(1, (3 * density).roundToInt().coerceAtLeast(1))
            setLayerGravity(1, Gravity.BOTTOM)
        }
        val historyColors = ColorStateList(arrayOf(selected, default), intArrayOf(
            style.readableText(text, background), style.readableText(supporting, background),
        ))
        for (id in intArrayOf(R.id.drawer_search_frequent, R.id.drawer_search_recent, R.id.drawer_search_new_updated)) {
            val states = StateListDrawable().apply {
                addState(selectedFocused, historyFill(underline = true, focus = true))
                addState(focused, historyFill(underline = false, focus = true))
                addState(selected, historyFill(underline = true, focus = false))
                addState(default, historyFill(underline = false, focus = false))
            }
            drawer.findViewById<TextView>(id).apply {
                this.background = RippleDrawable(feedback, states, null)
                setTextColor(historyColors)
            }
        }

        supportingTextColor = style.readableText(supporting, background)
        drawer.findViewById<TextView>(R.id.drawer_no_results).setTextColor(supportingTextColor)
        drawer.findViewById<TextView>(R.id.drawer_work_paused_text).setTextColor(supportingTextColor)
        val actions = searchActions
        for (index in 0 until actions.childCount) {
            (actions.getChildAt(index) as? TextView)?.setTextColor(supportingTextColor)
        }
        val buttonFill = ColorStateList.valueOf(accent)
        for (id in intArrayOf(R.id.drawer_work_resume, R.id.drawer_turn_off_work)) {
            drawer.findViewById<Button>(id).apply {
                backgroundTintList = buttonFill
                setTextColor(selectedText)
            }
        }

        val outline = context.vesnaPaletteColor(R.attr.vesna_outline)
        val thumb = style.effectiveAccent(style.accent ?: context.vesnaPaletteColor(R.attr.workspace_page_primary), background)
        drawer.findViewById<DrawerFastScroller>(R.id.drawer_fast_scroller).updateColors(
            readableStyleColor(outline, background),
            readableStyleColor(thumb, background),
            backgroundAccent,
        )
        drawer.findViewById<TextView>(R.id.drawer_section_indicator).apply {
            this.background = roundedSurface(tabFill, 24).apply {
                setStroke(stroke, readableStyleColor(if (style.accent != null) accent else outline, tabFill))
            }
            setTextColor(style.readableText(text, tabFill))
        }

        // The existing keyboard focus tile fills with the palette's control surface.
        val labelColors = ColorStateList(arrayOf(focused, default), intArrayOf(
            style.readableText(text, controlSurface),
            style.readableText(text, background),
        ))
        apps.cardBackground = calendarBackground
        apps.cardLabelColors = ColorStateList(arrayOf(focused, default), intArrayOf(
            style.readableText(text, controlSurface), calendarTextColor,
        ))
        apps.labelColors = labelColors
        pager.refreshLabelColors(labelColors)
    }

    fun applyCustomTabColor(tab: TextView, color: Int) {
        val label = readableStyleColor(Color.BLACK, color)
        val stroke = density.roundToInt().coerceAtLeast(1)
        val needsOutline = ColorUtils.calculateContrast(color, ColorUtils.compositeColors(appliedTabFill, appliedBackground or 0xFF000000.toInt())) < 3
        val fills = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), roundedSurface(color, 12).apply {
                setStroke(2 * stroke, label)
            })
            addState(intArrayOf(), roundedSurface(color, 12).apply {
                if (needsOutline) setStroke(stroke, label)
            })
        }
        val feedback = ColorStateList.valueOf(context.getColor(R.color.home_control_focus_press))
        val inset = (4 * density).roundToInt()
        tab.background = InsetDrawable(RippleDrawable(feedback, fills, null), 0, inset, 0, inset)
        tab.setTextColor(label)
    }

    // A transparent GradientDrawable otherwise gives the wireframe a zero-alpha shadow.
    private object WireframeOutline : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            BACKGROUND.getOutline(view, outline)
            outline.alpha = 1f
        }
    }

    private fun roundedSurface(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius * density
    }

    fun styleIconButton(button: ImageButton, color: Int) {
        button.imageTintList = ColorStateList.valueOf(color)
        val hover = ColorUtils.setAlphaComponent(color, 20)
        val press = ColorUtils.setAlphaComponent(color, 26)
        val focusInset = (2 * density).roundToInt()
        val maskInset = (4 * density).roundToInt()
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_focused),
                InsetDrawable(roundedSurface(press, 100).apply { setStroke(focusInset, color) }, focusInset))
            addState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_hovered),
                InsetDrawable(roundedSurface(hover, 100), maskInset))
            addState(intArrayOf(), roundedSurface(Color.TRANSPARENT, 100))
        }
        val mask = InsetDrawable(roundedSurface(Color.WHITE, 100), maskInset)
        button.background = RippleDrawable(ColorStateList.valueOf(press), states, mask)
    }
}
