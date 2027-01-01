package dev.vladon.vesna.launcher.settings

import android.app.WallpaperManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

internal data class ResolvedPalette(
    val source: LauncherPalette,
    val light: ColorScheme,
    val dark: ColorScheme,
    val available: Boolean = true,
) {
    fun scheme(dark: Boolean): ColorScheme = if (dark) this.dark else light

    fun sameColors(other: ResolvedPalette): Boolean {
        fun sameScheme(a: ColorScheme, b: ColorScheme): Boolean =
            a.primary == b.primary && a.onPrimary == b.onPrimary &&
                a.primaryContainer == b.primaryContainer && a.onPrimaryContainer == b.onPrimaryContainer &&
                a.inversePrimary == b.inversePrimary &&
                a.secondary == b.secondary && a.onSecondary == b.onSecondary &&
                a.secondaryContainer == b.secondaryContainer && a.onSecondaryContainer == b.onSecondaryContainer &&
                a.tertiary == b.tertiary && a.onTertiary == b.onTertiary &&
                a.tertiaryContainer == b.tertiaryContainer && a.onTertiaryContainer == b.onTertiaryContainer &&
                a.background == b.background && a.onBackground == b.onBackground &&
                a.surface == b.surface && a.onSurface == b.onSurface &&
                a.surfaceVariant == b.surfaceVariant && a.onSurfaceVariant == b.onSurfaceVariant &&
                a.surfaceDim == b.surfaceDim && a.surfaceBright == b.surfaceBright &&
                a.surfaceContainerLowest == b.surfaceContainerLowest &&
                a.surfaceContainerLow == b.surfaceContainerLow && a.surfaceContainer == b.surfaceContainer &&
                a.surfaceContainerHigh == b.surfaceContainerHigh &&
                a.surfaceContainerHighest == b.surfaceContainerHighest && a.surfaceTint == b.surfaceTint &&
                a.outline == b.outline && a.outlineVariant == b.outlineVariant &&
                a.inverseSurface == b.inverseSurface && a.inverseOnSurface == b.inverseOnSurface &&
                a.error == b.error && a.onError == b.onError &&
                a.errorContainer == b.errorContainer && a.onErrorContainer == b.onErrorContainer &&
                a.scrim == b.scrim

        return source == other.source && available == other.available &&
            sameScheme(light, other.light) && sameScheme(dark, other.dark)
    }
}

/** Android's LAB tonal colors approximate Material roles; Nova's algorithm is not known. */
internal fun seedPalette(seed: Int, dark: Boolean): ColorScheme {
    val lab = DoubleArray(3)
    ColorUtils.colorToLAB(seed or 0xFF000000.toInt(), lab)
    val chroma = hypot(lab[1], lab[2])
    val a = if (chroma == 0.0) 0.0 else lab[1] / chroma
    val b = if (chroma == 0.0) 0.0 else lab[2] / chroma
    fun tone(lightness: Double, strength: Double, rotate: Boolean = false): Color {
        val c = min(chroma, strength) * min(1.0, min(lightness, 100.0 - lightness) / 5.0)
        val x = if (rotate) a * cos(PI / 3) - b * sin(PI / 3) else a
        val y = if (rotate) a * sin(PI / 3) + b * cos(PI / 3) else b
        return Color(ColorUtils.LABToColor(lightness, x * c, y * c))
    }
    fun primary(l: Double) = tone(l, 48.0)
    fun secondary(l: Double) = tone(l, 18.0)
    fun tertiary(l: Double) = tone(l, 30.0, true)
    fun neutral(l: Double) = tone(l, 6.0)
    fun variant(l: Double) = tone(l, 10.0)
    val accentTone = if (dark) 80.0 else 35.0
    val onAccentTone = if (dark) 20.0 else 100.0
    val containerTone = if (dark) 30.0 else 90.0
    val onContainerTone = if (dark) 90.0 else 15.0
    val surfaceTone = if (dark) 6.0 else 98.0
    val base = if (dark) darkColorScheme() else lightColorScheme()
    fun ink(requested: Color, background: Color) = Color(readableStyleColor(requested.toArgb(), background.toArgb()))
    val p = primary(accentTone)
    val pc = primary(containerTone)
    val s = secondary(accentTone)
    val sc = secondary(containerTone)
    val t = tertiary(accentTone)
    val tc = tertiary(containerTone)
    val surface = neutral(surfaceTone)
    val surfaceInk = ink(tone(if (dark) 90.0 else 15.0, 32.0), surface)
    val surfaceVariant = variant(if (dark) 30.0 else 90.0)
    val inverseSurface = neutral(if (dark) 90.0 else 20.0)
    return base.copy(
        primary = p, onPrimary = ink(primary(onAccentTone), p),
        primaryContainer = pc, onPrimaryContainer = ink(primary(onContainerTone), pc),
        inversePrimary = primary(if (dark) 35.0 else 80.0),
        secondary = s, onSecondary = ink(secondary(onAccentTone), s),
        secondaryContainer = sc, onSecondaryContainer = ink(secondary(onContainerTone), sc),
        tertiary = t, onTertiary = ink(tertiary(onAccentTone), t),
        tertiaryContainer = tc, onTertiaryContainer = ink(tertiary(onContainerTone), tc),
        background = surface, onBackground = surfaceInk,
        surface = surface, onSurface = surfaceInk,
        surfaceVariant = surfaceVariant, onSurfaceVariant = ink(variant(if (dark) 80.0 else 30.0), surfaceVariant),
        surfaceDim = neutral(if (dark) 6.0 else 87.0),
        surfaceBright = neutral(if (dark) 24.0 else 98.0),
        surfaceContainerLowest = neutral(if (dark) 4.0 else 100.0),
        surfaceContainerLow = neutral(if (dark) 10.0 else 96.0),
        surfaceContainer = neutral(if (dark) 12.0 else 94.0),
        surfaceContainerHigh = neutral(if (dark) 17.0 else 92.0),
        surfaceContainerHighest = neutral(if (dark) 22.0 else 90.0),
        surfaceTint = p, outline = variant(if (dark) 70.0 else 40.0),
        outlineVariant = variant(if (dark) 30.0 else 80.0),
        inverseSurface = inverseSurface, inverseOnSurface = neutral(if (dark) 20.0 else 95.0),
    )
}

internal fun resolvePalette(
    source: LauncherPalette,
    customSeed: Int,
    wallpaperSeed: Int?,
    system: Pair<ColorScheme, ColorScheme>?,
): ResolvedPalette {
    val schemes = when (source) {
        LauncherPalette.SYSTEM -> system
        LauncherPalette.WALLPAPER -> wallpaperSeed?.let { seedPalette(it, false) to seedPalette(it, true) }
        LauncherPalette.CUSTOM -> seedPalette(customSeed, false) to seedPalette(customSeed, true)
        else -> source.lightScheme to source.darkScheme
    }
    return ResolvedPalette(source, schemes?.first ?: LauncherPalette.VESNA.lightScheme,
        schemes?.second ?: LauncherPalette.VESNA.darkScheme, schemes != null)
}

internal fun loadPalette(context: Context, source: LauncherPalette): ResolvedPalette {
    val system = if (source == LauncherPalette.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicLightColorScheme(context) to dynamicDarkColorScheme(context)
    } else null
    val wallpaper = if (source == LauncherPalette.WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        try {
            context.getSystemService(WallpaperManager::class.java)
                ?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
        } catch (_: SecurityException) {
            null
        }
    } else null
    return resolvePalette(source, AppearancePreferences(context).customPaletteSeed, wallpaper, system)
}

private val activityPalettes = WeakHashMap<Context, ResolvedPalette>()

internal fun Context.installPalette(palette: ResolvedPalette) {
    activityPalettes[this] = palette
}

internal fun Context.paletteColors(source: LauncherPalette = AppearancePreferences(this).palette): ResolvedPalette {
    var current = this
    while (true) {
        activityPalettes[current]?.takeIf { it.source == source }?.let { return it }
        if (current !is ContextWrapper || current.baseContext === current) break
        current = current.baseContext
    }
    return loadPalette(this, source)
}

internal inline fun popupSurfaceColor(
    context: Context,
    style: SurfaceStyle,
    dark: Boolean,
    palette: LauncherPalette,
    fallback: () -> Int,
): Int = style.surface ?: if (palette == LauncherPalette.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    context.resources.getColor(
        if (dark) android.R.color.system_accent1_800 else android.R.color.system_neutral1_10,
        context.theme,
    )
} else {
    fallback()
}

internal fun defaultFeedSurface(context: Context, dark: Boolean): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.resources.getColor(
            if (dark) android.R.color.system_accent2_900 else android.R.color.system_accent2_10,
            context.theme,
        )
    } else {
        context.paletteColors(LauncherPalette.SYSTEM).scheme(dark).surface.toArgb()
    }

internal fun defaultFeedCard(context: Context, dark: Boolean): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.resources.getColor(
            if (dark) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_100,
            context.theme,
        )
    } else {
        context.paletteColors(LauncherPalette.SYSTEM).scheme(dark).surfaceContainerHigh.toArgb()
    }

internal fun defaultFeedAccent(context: Context, dark: Boolean): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.resources.getColor(
            if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_700,
            context.theme,
        )
    } else {
        context.paletteColors(LauncherPalette.SYSTEM).scheme(dark).primary.toArgb()
    }

internal fun defaultFeedText(surface: Int): Int {
    val opaqueSurface = surface or 0xFF000000.toInt()
    return if (ColorUtils.calculateContrast(android.graphics.Color.BLACK, opaqueSurface) >=
        ColorUtils.calculateContrast(android.graphics.Color.WHITE, opaqueSurface)
    ) android.graphics.Color.BLACK else android.graphics.Color.WHITE
}

internal fun Context.paletteScheme(source: LauncherPalette = AppearancePreferences(this).palette): ColorScheme {
    val systemDark = applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    return paletteColors(source).scheme(AppearancePreferences(this).resolveTheme().isDark(systemDark))
}
