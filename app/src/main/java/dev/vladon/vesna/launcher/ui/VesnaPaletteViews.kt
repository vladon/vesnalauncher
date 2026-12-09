package dev.vladon.vesna.launcher.ui

import android.content.Context
import androidx.annotation.AttrRes
import androidx.compose.ui.graphics.toArgb
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.paletteScheme

/** Reads a View-layer palette role from the context theme (see Theme.Vesna.Chrome overlays). */
internal fun Context.vesnaPaletteColor(@AttrRes attr: Int): Int {
    val source = AppearancePreferences(this).palette
    if (!source.isLegacy) {
        val scheme = paletteScheme(source)
        val color = when (attr) {
            R.attr.vesna_surface -> scheme.surface
            R.attr.vesna_surface_container -> scheme.surfaceContainer
            R.attr.vesna_outline -> scheme.outline
            R.attr.vesna_on_surface_variant -> scheme.onSurfaceVariant
            R.attr.workspace_page_primary -> scheme.primary
            R.attr.home_control_surface -> scheme.surfaceContainerHigh
            R.attr.home_control_secondary -> scheme.secondary
            R.attr.home_control_on_surface -> scheme.onSurface
            else -> null
        }
        if (color != null) return color.toArgb()
    }
    return obtainStyledAttributes(intArrayOf(attr)).run {
        try { getColor(0, 0) } finally { recycle() }
    }
}

internal fun Context.paletteFolderSurface(style: SurfaceStyle): Int =
    style.surface ?: paletteScheme().surfaceContainerHigh.toArgb()

internal fun Context.paletteFolderForeground(style: SurfaceStyle, surface: Int): Int =
    style.readableText(style.text ?: paletteScheme().onSurface.toArgb(), surface)

internal fun Context.palettePopupSurface(legacyColor: Int = R.color.vesna_popup_surface): Int =
    if (AppearancePreferences(this).palette.isLegacy) getColor(legacyColor) else paletteScheme().surfaceContainerHigh.toArgb()

internal fun Context.palettePopupForeground(): Int =
    if (AppearancePreferences(this).palette.isLegacy) getColor(R.color.vesna_popup_foreground) else paletteScheme().onSurface.toArgb()

internal fun Context.palettePopupStrip(): Int =
    if (AppearancePreferences(this).palette.isLegacy) getColor(R.color.vesna_popup_action_strip) else paletteScheme().surfaceContainerHighest.toArgb()
