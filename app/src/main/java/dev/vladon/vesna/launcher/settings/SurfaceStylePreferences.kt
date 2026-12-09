package dev.vladon.vesna.launcher.settings

import android.content.Context
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils

// WCAG contrast ratios in tenths.
internal const val MIN_STYLE_TEXT_CONTRAST = 45
internal const val MAX_STYLE_TEXT_CONTRAST = 70
internal const val MIN_STYLE_TEXT_TONE_DIFFERENCE = 20
internal const val MAX_STYLE_TEXT_TONE_DIFFERENCE = 50
internal const val MIN_STYLE_ACCENT_CONTRAST = 20
internal const val MAX_STYLE_ACCENT_CONTRAST = 50

internal enum class StyleSurface {
    SETTINGS, HOME, HOME_SEARCH, DRAWER, DRAWER_SEARCH, FEED, FEED_SEARCH, FOLDER, POPUP;

    val legacyParent: StyleSurface?
        get() = when (this) {
            HOME_SEARCH -> HOME
            DRAWER_SEARCH -> DRAWER
            else -> null
        }

    val isSearchBar: Boolean
        get() = this == HOME_SEARCH || this == DRAWER_SEARCH || this == FEED_SEARCH
}
internal enum class StyleColorRole { SURFACE, TEXT, ACCENT }

internal data class SurfaceStyle(
    val surface: Int? = null,
    val text: Int? = null,
    val accent: Int? = null,
    val minimumTextContrast: Int = MIN_STYLE_TEXT_CONTRAST,
    val minimumTextToneDifference: Int = MIN_STYLE_TEXT_TONE_DIFFERENCE,
    val minimumAccentContrast: Int = MIN_STYLE_ACCENT_CONTRAST,
    val popupIconPaletteIndex: Int? = null,
) {
    fun readableText(requested: Int, background: Int): Int =
        effectiveTextColor(requested, background, minimumTextToneDifference, minimumTextContrast)

    fun effectiveAccent(requested: Int, background: Int): Int =
        effectiveAccentColor(requested, background, minimumAccentContrast)
}

internal class SurfaceStylePreferences(context: Context) {
    companion object {
        internal const val POPUP_ICON_PALETTE_INDEX = "style_popup_icon_palette_index"
        internal const val FEED_SEARCH_PREFIX = "style_feed_search_"
        internal const val FEED_SEARCH_ENABLED = "${FEED_SEARCH_PREFIX}enabled"
        internal const val FEED_SEARCH_SHADOW = "${FEED_SEARCH_PREFIX}shadow"
        internal const val FEED_SEARCH_RADIUS_PERCENT = "${FEED_SEARCH_PREFIX}radius_percent"
    }

    private val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)

    var feedSearchEnabled: Boolean
        get() = prefs.getBoolean(FEED_SEARCH_ENABLED, true)
        set(value) { prefs.edit { putBoolean(FEED_SEARCH_ENABLED, value) } }

    var feedSearchShadow: Boolean
        get() = prefs.getBoolean(FEED_SEARCH_SHADOW, false)
        set(value) { prefs.edit { putBoolean(FEED_SEARCH_SHADOW, value) } }

    var feedSearchRadiusPercent: Int
        get() = prefs.getInt(FEED_SEARCH_RADIUS_PERCENT, 25).coerceIn(0, 50)
        set(value) { prefs.edit { putInt(FEED_SEARCH_RADIUS_PERCENT, value.coerceIn(0, 50)) } }

    private fun key(surface: StyleSurface, role: StyleColorRole) =
        "style_${surface.name.lowercase()}_${role.name.lowercase()}"

    private fun contrastKey(surface: StyleSurface) =
        "style_${surface.name.lowercase()}_minimum_text_contrast"

    private fun textToneKey(surface: StyleSurface) =
        "style_${surface.name.lowercase()}_minimum_text_tone_difference"

    private fun accentContrastKey(surface: StyleSurface) =
        "style_${surface.name.lowercase()}_minimum_accent_contrast"

    private fun color(surface: StyleSurface, role: StyleColorRole): Int? {
        val key = key(surface, role)
        return if (prefs.contains(key)) prefs.getInt(key, 0) else null
    }

    fun get(surface: StyleSurface): SurfaceStyle = SurfaceStyle(
        surface = color(surface, StyleColorRole.SURFACE),
        text = color(surface, StyleColorRole.TEXT),
        accent = color(surface, StyleColorRole.ACCENT),
        minimumTextContrast = prefs.getInt(
            contrastKey(surface),
            surface.legacyParent?.let { get(it).minimumTextContrast } ?: MIN_STYLE_TEXT_CONTRAST,
        ).coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST),
        minimumTextToneDifference = prefs.getInt(
            textToneKey(surface),
            surface.legacyParent?.let { get(it).minimumTextToneDifference } ?: MIN_STYLE_TEXT_TONE_DIFFERENCE,
        ).coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE),
        minimumAccentContrast = prefs.getInt(
            accentContrastKey(surface), MIN_STYLE_ACCENT_CONTRAST,
        ).coerceIn(MIN_STYLE_ACCENT_CONTRAST, MAX_STYLE_ACCENT_CONTRAST),
        popupIconPaletteIndex = if (surface == StyleSurface.POPUP) {
            prefs.getInt(POPUP_ICON_PALETTE_INDEX, -1).takeIf { it in 0..35 }
        } else null,
    )

    fun getSearchBar(surface: StyleSurface): SurfaceStyle =
        get(surface).withSearchBarFallback(surface, surface.legacyParent?.let(::get))

    fun set(surface: StyleSurface, role: StyleColorRole, argb: Int?) = prefs.edit {
        val key = key(surface, role)
        if (argb == null) remove(key) else putInt(key, argb or 0xFF000000.toInt())
        if (surface == StyleSurface.POPUP && role == StyleColorRole.SURFACE) remove(POPUP_ICON_PALETTE_INDEX)
    }

    fun setPopupIconPaletteIndex(index: Int) {
        require(index in 0..35)
        prefs.edit { putInt(POPUP_ICON_PALETTE_INDEX, index) }
    }

    fun setMinimumTextContrast(surface: StyleSurface, value: Int) = prefs.edit {
        val key = contrastKey(surface)
        val contrast = value.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST)
        if (contrast == MIN_STYLE_TEXT_CONTRAST && !surface.isSearchBar) remove(key) else putInt(key, contrast)
    }

    fun resetMinimumTextContrast(surface: StyleSurface) = prefs.edit {
        remove(contrastKey(surface))
    }

    fun setMinimumTextToneDifference(surface: StyleSurface, value: Int) = prefs.edit {
        val key = textToneKey(surface)
        val difference = value.coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)
        if (difference == MIN_STYLE_TEXT_TONE_DIFFERENCE && !surface.isSearchBar) remove(key) else putInt(key, difference)
    }

    fun resetMinimumTextToneDifference(surface: StyleSurface) = prefs.edit {
        remove(textToneKey(surface))
    }

    fun setMinimumAccentContrast(surface: StyleSurface, value: Int) = prefs.edit {
        val contrast = value.coerceIn(MIN_STYLE_ACCENT_CONTRAST, MAX_STYLE_ACCENT_CONTRAST)
        if (contrast == MIN_STYLE_ACCENT_CONTRAST) remove(accentContrastKey(surface)) else putInt(accentContrastKey(surface), contrast)
    }
}

internal fun SurfaceStyle.feedSearchMutedColor(text: Int, background: Int, amount: Float): Int {
    val fill = background or 0xFF000000.toInt()
    val minimumContrast = minimumTextContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST) / 10.0
    val minimumTone = minimumTextToneDifference.coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)
    val lab = DoubleArray(3)
    ColorUtils.colorToLAB(fill, lab)
    val backgroundTone = lab[0]
    fun meetsMinimums(color: Int): Boolean {
        if (ColorUtils.calculateContrast(color, fill) < minimumContrast) return false
        ColorUtils.colorToLAB(color, lab)
        return kotlin.math.abs(lab[0] - backgroundTone) >= minimumTone
    }
    val muted = ColorUtils.blendARGB(fill, text, amount)
    if (meetsMinimums(muted)) return muted
    if (!meetsMinimums(text)) return text
    // Move only as far toward the readable text as the user's contrast and tone require.
    var low = amount
    var high = 1f
    repeat(12) {
        val middle = (low + high) / 2f
        if (meetsMinimums(ColorUtils.blendARGB(fill, text, middle))) high = middle else low = middle
    }
    return ColorUtils.blendARGB(fill, text, high)
}

internal fun SurfaceStyle.popupSurface(iconColor: Int?): Int? = if (popupIconPaletteIndex != null) iconColor else surface

internal fun SurfaceStyle.withSearchBarFallback(kind: StyleSurface, parent: SurfaceStyle?): SurfaceStyle {
    if (parent == null) return this
    return copy(
        surface = surface ?: parent.surface.takeIf { kind == StyleSurface.HOME_SEARCH },
        text = text ?: parent.text,
        accent = if (text == null) parent.accent else accent,
        minimumAccentContrast = if (text == null) parent.minimumAccentContrast else minimumAccentContrast,
    )
}

internal fun homeLabelReferenceBackground(surface: Int?): Int = surface ?: 0xFF18251E.toInt()

internal fun accentToneDifference(color: Int, background: Int): Double {
    val lab = DoubleArray(3)
    ColorUtils.colorToLAB(color, lab)
    val tone = lab[0]
    ColorUtils.colorToLAB(background or 0xFF000000.toInt(), lab)
    return kotlin.math.abs(tone - lab[0])
}

internal fun effectiveAccentColor(requested: Int, background: Int, minimumContrast: Int): Int {
    val minimum = minimumContrast.coerceIn(MIN_STYLE_ACCENT_CONTRAST, MAX_STYLE_ACCENT_CONTRAST).toDouble()
    if (accentToneDifference(requested, background) >= minimum) return requested
    val lab = DoubleArray(3)
    ColorUtils.colorToLAB(background or 0xFF000000.toInt(), lab)
    val backgroundTone = lab[0]
    val hct = FloatArray(3)
    ColorUtils.colorToM3HCT(requested, hct)
    val lower = backgroundTone - minimum
    val upper = backgroundTone + minimum
    val target = when {
        lower < 0 -> upper
        upper > 100 -> lower
        kotlin.math.abs(hct[2] - lower) <= kotlin.math.abs(hct[2] - upper) -> lower
        else -> upper
    }
    val outward = if (target < backgroundTone) -1 else 1
    var adjustedTone = target
    var result = requested
    repeat(10) {
        result = ColorUtils.M3HCTToColor(hct[0], hct[1], adjustedTone.toFloat().coerceIn(0f, 100f))
        if (accentToneDifference(result, background) >= minimum) return result
        adjustedTone += outward * 0.2
    }
    return result
}

// HCT tone adjustment is an approximation; WCAG contrast correction remains authoritative.
internal fun effectiveTextColor(requested: Int, background: Int, minimumToneDifference: Int, minimumContrast: Int): Int =
    readableStyleColor(
        effectiveAccentColor(requested, background, minimumToneDifference.coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)),
        background,
        minimumContrast,
    )

internal fun readableStyleColor(
    requested: Int,
    background: Int,
    minimumContrast: Int = MIN_STYLE_TEXT_CONTRAST,
): Int {
    val opaqueBackground = background or 0xFF000000.toInt()
    val target = minimumContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST) / 10.0
    if (ColorUtils.calculateContrast(requested, opaqueBackground) >= target) return requested
    val black = 0xFF000000.toInt()
    val white = 0xFFFFFFFF.toInt()
    val blackContrast = ColorUtils.calculateContrast(black, opaqueBackground)
    if (blackContrast >= target) return black
    val whiteContrast = ColorUtils.calculateContrast(white, opaqueBackground)
    return if (blackContrast >= whiteContrast) black else white
}

// A solid backing makes a raised minimum enforceable over any wallpaper.
internal fun wallpaperStyleLabelBacking(requested: Int, minimumContrast: Int): Int? =
    if (minimumContrast > MIN_STYLE_TEXT_CONTRAST) {
        readableStyleColor(0xFF000000.toInt(), requested, MAX_STYLE_TEXT_CONTRAST)
    } else {
        null
    }
