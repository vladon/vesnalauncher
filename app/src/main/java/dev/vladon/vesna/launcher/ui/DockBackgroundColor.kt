package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.paletteColors

internal fun dockBackgroundDefaultColor(context: Context, themeMode: ThemeMode, palette: LauncherPalette): Int {
    val systemDark = context.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val resolvedTheme = AppearancePreferences(context).resolveTheme(themeMode)
    val scheme = context.paletteColors(palette).scheme(resolvedTheme.isDark(systemDark))
    return scheme.surfaceContainerHigh.toArgb()
}
