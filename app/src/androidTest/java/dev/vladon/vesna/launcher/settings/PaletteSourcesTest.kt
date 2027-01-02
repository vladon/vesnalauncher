package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.DockBackgroundDrawable
import dev.vladon.vesna.launcher.ui.dockBackgroundDefaultColor
import dev.vladon.vesna.launcher.ui.palettePopupSurface
import dev.vladon.vesna.launcher.ui.vesnaPaletteColor
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaletteSourcesTest {
    private inline fun isolated(block: (Context) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceFile = "palette-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) =
                super.getSharedPreferences(preferenceFile, Context.MODE_PRIVATE)
        }
        try { block(context) } finally { target.deleteSharedPreferences(preferenceFile) }
    }

    @Test
    fun freshAndUpgradedInstallsDefaultToSystem() = isolated { context ->
        val shared = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        assertEquals(LauncherPalette.SYSTEM, AppearancePreferences(shared).palette)
        shared.edit().clear().putString(AppearancePreferences.THEME_MODE, ThemeMode.DARK.preferenceValue).commit()
        val upgraded = AppearancePreferences(shared)
        assertEquals(LauncherPalette.SYSTEM, upgraded.palette)
        assertEquals(ThemeMode.DARK, upgraded.themeMode)
    }

    @Test
    fun savedPaletteChoicesSurviveRecreation() = isolated { context ->
        val shared = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        for (source in LauncherPalette.entries) {
            shared.edit().putString(AppearancePreferences.PALETTE, source.preferenceValue).commit()
            assertEquals(source, AppearancePreferences(shared).palette)
        }
        AppearancePreferences(shared).palette = LauncherPalette.SYSTEM
        assertEquals(LauncherPalette.SYSTEM, AppearancePreferences(shared).palette)
    }

    @Test
    fun freshSettingsUseSystemRolesInBothThemes() = isolated { context ->
        val appearance = AppearancePreferences(context)
        assertEquals(LauncherPalette.SYSTEM, appearance.palette)
        val style = SurfaceStylePreferences(context).get(StyleSurface.SETTINGS)
        val resolved = loadPalette(context, appearance.palette)
        for (dark in listOf(false, true)) {
            val colors = settingsBaseColors(dark, appearance.palette, resolved).withSettingsStyle(style)
            val expected = resolved.scheme(dark)
            assertEquals(expected.primary, colors.primary)
            assertEquals(expected.secondary, colors.secondary)
            assertEquals(expected.surface, colors.surface)
            assertEquals(expected.onSurface, colors.onSurface)
            assertEquals(expected.onSurfaceVariant, colors.onSurfaceVariant)
            assertEquals(expected.surfaceContainerHigh, colors.surfaceContainerHigh)
            assertEquals(expected.secondaryContainer, colors.secondaryContainer)
        }
    }

    @Test
    fun selectedSystemAndCuratedPalettesReachSettings() = isolated { context ->
        val appearance = AppearancePreferences(context)
        val style = SurfaceStylePreferences(context).get(StyleSurface.SETTINGS)
        val system = LauncherPalette.OCEAN.lightScheme to LauncherPalette.SUNSET.darkScheme
        for (source in listOf(LauncherPalette.SYSTEM, LauncherPalette.OCEAN, LauncherPalette.SUNSET)) {
            appearance.palette = source
            val selected = AppearancePreferences(context).palette
            val resolved = if (source == LauncherPalette.SYSTEM) {
                resolvePalette(source, appearance.customPaletteSeed, null, system)
            } else {
                loadPalette(context, source)
            }
            for (dark in listOf(false, true)) {
                val colors = settingsBaseColors(dark, selected, resolved).withSettingsStyle(style)
                val expected = resolved.scheme(dark)
                assertEquals(expected.surface, colors.surface)
                assertEquals(expected.primary, colors.primary)
            }
        }
    }

    @Test
    fun customSeedAndSurfaceOverridesSurviveSourceAndModeChanges() = isolated { context ->
        val appearance = AppearancePreferences(context)
        val styles = SurfaceStylePreferences(context)
        styles.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, 0xFFF6F2E9.toInt())
        styles.set(StyleSurface.SETTINGS, StyleColorRole.ACCENT, 0xFF213B71.toInt())
        appearance.customPaletteSeed = 0x00752DCE
        appearance.palette = LauncherPalette.CUSTOM
        appearance.themeMode = ThemeMode.DARK
        val reopened = AppearancePreferences(context)
        assertEquals(0xFF752DCE.toInt(), reopened.customPaletteSeed)
        assertEquals(LauncherPalette.CUSTOM, reopened.palette)
        assertEquals(ThemeMode.DARK, reopened.themeMode)
        val colors = seedPalette(reopened.customPaletteSeed, true).withSettingsStyle(styles.get(StyleSurface.SETTINGS))
        assertEquals(0xFFF6F2E9.toInt(), colors.surface.toArgb())
        assertEquals(0xFF213B71.toInt(), colors.primary.toArgb())
        reopened.palette = LauncherPalette.SYSTEM
        reopened.themeMode = ThemeMode.LIGHT
        assertEquals(0xFF752DCE.toInt(), AppearancePreferences(context).customPaletteSeed)
        assertEquals(0xFFF6F2E9.toInt(), styles.get(StyleSurface.SETTINGS).surface)
        assertEquals(0xFF213B71.toInt(), styles.get(StyleSurface.SETTINGS).accent)
    }

    @Test
    fun customSettingsSurfacesKeepVisibleLayersAndReadableInk() {
        val base = LauncherPalette.VESNA.lightScheme
        val cases = listOf(
            0xFF000000.toInt() to 45,
            0xFF060306.toInt() to 45,
            0xFFFFFFFF.toInt() to 45,
            0xFF777777.toInt() to 45,
            0xFF000000.toInt() to 70,
            0xFFFFFFFF.toInt() to 70,
        )
        for ((surface, minimum) in cases) {
            val colors = base.withSettingsStyle(SurfaceStyle(surface = surface, minimumTextContrast = minimum))
            assertEquals(surface, colors.surface.toArgb())
            val fills = listOf(colors.background, colors.surface, colors.surfaceBright, colors.surfaceDim,
                colors.surfaceContainerLowest, colors.surfaceContainerLow, colors.surfaceContainer,
                colors.surfaceContainerHigh, colors.surfaceContainerHighest, colors.surfaceVariant)
            assertEquals(255, android.graphics.Color.alpha(colors.outlineVariant.toArgb()))
            for (fill in fills) {
                assertEquals("Settings layers must remain opaque", 255, android.graphics.Color.alpha(fill.toArgb()))
                assertTrue("Text contrast on ${fill.toArgb().toUInt().toString(16)}",
                    ColorUtils.calculateContrast(colors.onSurface.toArgb(), fill.toArgb()) >= minimum / 10.0)
                assertTrue(ColorUtils.calculateContrast(colors.primary.toArgb(), fill.toArgb()) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(colors.secondary.toArgb(), fill.toArgb()) >= 4.5)
            }
            if (surface != 0xFF777777.toInt()) {
                assertNotEquals("A dialog layer must remain visible against its page", surface, colors.surfaceContainerHigh.toArgb())
            }
        }
        val text = 0xFF6D0000.toInt()
        val accent = 0xFF0000AA.toInt()
        val customized = base.withSettingsStyle(SurfaceStyle(surface = 0xFFFFFFFF.toInt(), text = text, accent = accent))
        assertEquals(0xFFFFFFFF.toInt(), customized.surface.toArgb())
        assertEquals(text, customized.onSurface.toArgb())
        assertEquals(accent, customized.primary.toArgb())
    }

    @Test
    fun persistedSettingsColorsMatchObservedLightHierarchy() = isolated { context ->
        val surface = 0xFFFEFBFF.toInt()
        val ink = 0xFF152E60.toInt()
        val accent = 0xFF475D92.toInt()
        val styles = SurfaceStylePreferences(context)
        styles.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, surface)
        styles.set(StyleSurface.SETTINGS, StyleColorRole.TEXT, ink)
        styles.set(StyleSurface.SETTINGS, StyleColorRole.ACCENT, accent)
        val style = SurfaceStylePreferences(context).get(StyleSurface.SETTINGS)
        val base = lightColorScheme(surface = Color(surface), onSurface = Color(ink), primary = Color(accent), secondary = Color(accent))
        val colors = base.withSettingsStyle(style)
        fun near(expected: Int, actual: Color) {
            val argb = actual.toArgb()
            for (shift in listOf(16, 8, 0)) {
                assertTrue("Expected %08X, got %08X".format(expected, argb),
                    kotlin.math.abs((expected shr shift and 255) - (argb shr shift and 255)) <= 3)
            }
        }
        assertEquals(SurfaceStyle(surface = surface, text = ink, accent = accent), style)
        assertEquals(ink, colors.onSurface.toArgb())
        assertEquals(accent, colors.primary.toArgb())
        // Inferred from one matched light capture, not a claim about other Nova palettes.
        near(0xFF506188.toInt(), colors.onSurfaceVariant)
        near(0xFFE5E5F0.toInt(), colors.surfaceContainerHigh)
        near(0xFFBEC3D6.toInt(), colors.secondaryContainer)
        assertNotEquals(colors.primary, colors.secondaryContainer)
        for (fill in listOf(colors.surface, colors.surfaceContainerHigh)) {
            assertTrue(ColorUtils.calculateContrast(colors.onSurfaceVariant.toArgb(), fill.toArgb()) >= 4.5)
        }
        assertTrue(ColorUtils.calculateContrast(colors.onSecondaryContainer.toArgb(), colors.secondaryContainer.toArgb()) >= 4.5)
        assertEquals(ink, gestureSettingsTextColor(colors, style, colors.surface).toArgb())
        assertEquals(colors.onSurfaceVariant, drawerSettingsColors(colors, style).onSurfaceVariant)
    }

    @Test
    fun settingsOverridesFollowSurfacePolarityAndRespectAvailableContrast() {
        val cases = listOf(
            Triple(0xFFFFFFFF.toInt(), 0xFF152E60.toInt(), 0xFF3156A0.toInt()),
            Triple(0xFF000000.toInt(), 0xFFE9EEFF.toInt(), 0xFFA7C2FF.toInt()),
            Triple(0xFF777777.toInt(), 0xFF777777.toInt(), 0xFFAC80BC.toInt()),
        )
        fun assertReadable(ink: Color, fill: Color, minimum: Double) {
            val background = fill.toArgb()
            val best = maxOf(ColorUtils.calculateContrast(android.graphics.Color.BLACK, background),
                ColorUtils.calculateContrast(android.graphics.Color.WHITE, background))
            assertTrue("Contrast on %08X".format(background),
                ColorUtils.calculateContrast(ink.toArgb(), background) + 0.001 >= minOf(minimum, best))
        }
        for ((surface, text, accent) in cases) {
            val style = SurfaceStyle(surface = surface, text = text, accent = accent, minimumTextContrast = 70)
            val light = settingsBaseColors(false, LauncherPalette.VESNA).withSettingsStyle(style)
            val dark = settingsBaseColors(true, LauncherPalette.VESNA).withSettingsStyle(style)
            assertEquals(surface, light.surface.toArgb())
            assertEquals(light.surfaceContainerHigh, dark.surfaceContainerHigh)
            assertEquals(light.onSurface, dark.onSurface)
            assertEquals(light.onSurfaceVariant, dark.onSurfaceVariant)
            assertEquals(light.secondaryContainer, dark.secondaryContainer)
            if (surface != 0xFF777777.toInt()) assertEquals(text, light.onSurface.toArgb())
            for (colors in listOf(light, dark)) {
                for (fill in listOf(colors.surface, colors.surfaceContainerHigh, colors.surfaceVariant)) {
                    assertReadable(colors.onSurface, fill, 7.0)
                    assertReadable(colors.onSurfaceVariant, fill, 7.0)
                }
                assertReadable(colors.onPrimaryContainer, colors.primaryContainer, 7.0)
                assertReadable(colors.onSecondaryContainer, colors.secondaryContainer, 7.0)
                assertReadable(gestureSettingsTextColor(colors, style, colors.surface), colors.surface, 7.0)
                assertEquals(colors.onSurface, drawerSettingsColors(colors, style).onSurface)
            }
        }
    }

    @Test
    fun settingsKeepUnstyledSchemesAndRespondToIndividualOverrides() {
        for (dark in listOf(false, true)) {
            val base = settingsBaseColors(dark, LauncherPalette.VESNA)
            val unchanged = base.withSettingsStyle(SurfaceStyle())
            assertEquals(base.surface, unchanged.surface)
            assertEquals(base.onSurface, unchanged.onSurface)
            assertEquals(base.onSurfaceVariant, unchanged.onSurfaceVariant)
            assertEquals(base.surfaceContainerHigh, unchanged.surfaceContainerHigh)
            assertEquals(base.secondaryContainer, unchanged.secondaryContainer)
            assertEquals(base.onSecondaryContainer, unchanged.onSecondaryContainer)
        }
        val base = settingsBaseColors(false, LauncherPalette.VESNA)
        val text = 0xFF152E60.toInt()
        val textOnly = base.withSettingsStyle(SurfaceStyle(text = text))
        assertEquals(text, textOnly.onSurface.toArgb())
        assertNotEquals(textOnly.onSurface, textOnly.onSurfaceVariant)
        assertTrue(ColorUtils.calculateContrast(textOnly.onSurfaceVariant.toArgb(), textOnly.surfaceContainerHigh.toArgb()) >= 4.5)
        val blue = base.withSettingsStyle(SurfaceStyle(accent = 0xFF244A92.toInt()))
        val red = base.withSettingsStyle(SurfaceStyle(accent = 0xFF932A3A.toInt()))
        assertEquals(base.surface, blue.surface)
        assertNotEquals(blue.surfaceContainerHigh, red.surfaceContainerHigh)
        assertNotEquals(blue.secondaryContainer, red.secondaryContainer)
    }

    @Test
    fun systemSettingsUseDeviceTonesAndHonorOverrides() = isolated { context ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@isolated
        val resolved = loadPalette(context, LauncherPalette.SYSTEM)
        for (dark in listOf(false, true)) {
            val page = context.getColor(if (dark) android.R.color.system_accent2_900 else android.R.color.system_neutral1_10)
            val title = context.getColor(if (dark) android.R.color.system_neutral1_10 else android.R.color.system_accent1_800)
            val accent = context.getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
            val base = settingsBaseColors(dark, LauncherPalette.SYSTEM, resolved, context)
            val colors = base.withSettingsStyle(SurfaceStyle())
            assertEquals(page, colors.surface.toArgb())
            assertEquals(readableStyleColor(title, page), colors.onSurface.toArgb())
            assertEquals(readableStyleColor(accent, page), colors.primary.toArgb())
            assertEquals(colors.surface, colors.background)
            assertEquals(colors.onSurface, colors.onBackground)
            assertTrue(ColorUtils.calculateContrast(colors.onSurface.toArgb(), page) >= 4.5)
            assertTrue(ColorUtils.calculateContrast(colors.onSurfaceVariant.toArgb(), colors.surfaceContainerHigh.toArgb()) >= 4.5)
            val style = SurfaceStyle(surface = 0xFFFAF6EE.toInt(), text = 0xFF371946.toInt(),
                accent = 0xFF234682.toInt(), minimumTextContrast = 70)
            val overridden = base.withSettingsStyle(style)
            assertEquals(style.surface, overridden.surface.toArgb())
            assertEquals(style.text, overridden.onSurface.toArgb())
            assertEquals(style.accent, overridden.primary.toArgb())
            assertTrue(ColorUtils.calculateContrast(overridden.onSurface.toArgb(), overridden.surface.toArgb()) >= 7.0)
            assertTrue(ColorUtils.calculateContrast(overridden.onSurface.toArgb(), overridden.surfaceContainerHigh.toArgb()) >= 7.0)
        }
    }

    @Test
    fun systemChromeTracksPaletteAndPreservesReadabilityAndOverrides() {
        fun contrast(foreground: Color, background: Color) =
            ColorUtils.calculateContrast(foreground.toArgb(), background.toArgb())
        fun toneDifference(first: Color, second: Color) = kotlin.math.abs(
            ColorUtils.calculateLuminance(first.toArgb()).let { luminance ->
                if (luminance <= 216.0 / 24389.0) luminance * 24389.0 / 27.0
                else 116.0 * Math.cbrt(luminance) - 16.0
            } - ColorUtils.calculateLuminance(second.toArgb()).let { luminance ->
                if (luminance <= 216.0 / 24389.0) luminance * 24389.0 / 27.0
                else 116.0 * Math.cbrt(luminance) - 16.0
            }
        )
        for (dark in listOf(false, true)) {
            val searches = mutableListOf<Color>()
            for (seed in listOf(0xFF375DDF.toInt(), 0xFFB54135.toInt())) {
                val colors = seedPalette(seed, dark).withSettingsStyle(SurfaceStyle())
                val chrome = requireNotNull(settingsSystemChrome(colors, SurfaceStyle(), LauncherPalette.SYSTEM, 31))
                for (fill in listOf(chrome.search, chrome.result, chrome.bar, chrome.indicator)) {
                    assertEquals(255, android.graphics.Color.alpha(fill.toArgb()))
                }
                assertNotEquals(chrome.search, chrome.result)
                searches.add(chrome.search)
                for (fill in listOf(chrome.search, chrome.result)) {
                    for (foreground in listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary, colors.secondary)) {
                        assertTrue(contrast(foreground, fill) >= 4.5)
                    }
                }
                assertTrue(contrast(chrome.indicatorInk, chrome.indicator) >= 4.5)
                for (foreground in listOf(colors.onSurface, colors.onSurfaceVariant, colors.secondary)) {
                    assertTrue(contrast(foreground, chrome.bar) >= 4.5)
                }
            }
            assertNotEquals(searches[0], searches[1])

            val style = SurfaceStyle(text = if (dark) 0xFFF6F6F6.toInt() else 0xFF080808.toInt(),
                minimumTextContrast = 70, minimumTextToneDifference = 50, minimumAccentContrast = 50)
            val colors = seedPalette(0xFF375DDF.toInt(), dark).withSettingsStyle(style)
            val chrome = requireNotNull(settingsSystemChrome(colors, style, LauncherPalette.SYSTEM, 31))
            for (fill in listOf(chrome.search, chrome.result, chrome.bar, chrome.indicator)) {
                assertEquals(255, android.graphics.Color.alpha(fill.toArgb()))
            }
            for (fill in listOf(chrome.search, chrome.result)) {
                for (foreground in listOf(colors.onSurface, colors.onSurfaceVariant)) {
                    assertTrue(contrast(foreground, fill) >= 7.0)
                    assertTrue(toneDifference(foreground, fill) + 0.001 >= 50.0)
                }
                for (foreground in listOf(colors.primary, colors.secondary)) {
                    assertTrue(contrast(foreground, fill) >= 4.5)
                    assertTrue(toneDifference(foreground, fill) + 0.001 >= 50.0)
                }
            }
            assertTrue(contrast(chrome.indicatorInk, chrome.indicator) >= 7.0)
        }
        val colors = seedPalette(0xFF375DDF.toInt(), false)
        assertNull(settingsSystemChrome(colors, SurfaceStyle(), LauncherPalette.SYSTEM, 30))
        assertNull(settingsSystemChrome(colors, SurfaceStyle(), LauncherPalette.CUSTOM, 31))
        assertNull(settingsSystemChrome(colors, SurfaceStyle(surface = 0xFFFFFFFF.toInt()), LauncherPalette.SYSTEM, 31))
        assertNull(settingsSystemChrome(colors, SurfaceStyle(accent = 0xFF375DDF.toInt()), LauncherPalette.SYSTEM, 31))
    }

    @Test
    fun systemSettingsTrackChangedTonesAndKeepOtherSourcesAndPre31Fallback() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val tones = mutableMapOf(
            android.R.color.system_neutral1_10 to 0xFFF7FAFA.toInt(),
            android.R.color.system_accent2_900 to 0xFF172C28.toInt(),
            android.R.color.system_accent1_800 to 0xFF183B33.toInt(),
            android.R.color.system_accent1_600 to 0xFF2B6256.toInt(),
            android.R.color.system_accent1_200 to 0xFFB5DCD2.toInt(),
        )
        val resources = object : Resources(target.resources.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getColor(id: Int, theme: Resources.Theme?): Int = tones[id] ?: super.getColor(id, theme)
        }
        val context = object : ContextWrapper(target) {
            override fun getResources(): Resources = resources
        }
        val resolved = resolvePalette(LauncherPalette.SYSTEM, 0xFF3276B8.toInt(), null, lightColorScheme() to darkColorScheme())
        fun checkTones() {
            for (dark in listOf(false, true)) {
                val colors = settingsBaseColors(dark, LauncherPalette.SYSTEM, resolved, context, 31)
                assertEquals(tones.getValue(if (dark) android.R.color.system_accent2_900 else android.R.color.system_neutral1_10), colors.surface.toArgb())
                assertEquals(tones.getValue(if (dark) android.R.color.system_neutral1_10 else android.R.color.system_accent1_800), colors.onSurface.toArgb())
                assertEquals(tones.getValue(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600), colors.primary.toArgb())
            }
        }
        checkTones()
        tones[android.R.color.system_neutral1_10] = 0xFFFAF5FF.toInt()
        tones[android.R.color.system_accent2_900] = 0xFF24182E.toInt()
        tones[android.R.color.system_accent1_800] = 0xFF391C4C.toInt()
        tones[android.R.color.system_accent1_600] = 0xFF6A397D.toInt()
        tones[android.R.color.system_accent1_200] = 0xFFE1B8EF.toInt()
        checkTones()
        assertEquals(resolved.light, settingsBaseColors(false, LauncherPalette.SYSTEM, resolved, context, 30))
        val custom = resolvePalette(LauncherPalette.CUSTOM, 0xFF3276B8.toInt(), null, null)
        assertEquals(custom.light, settingsBaseColors(false, LauncherPalette.CUSTOM, custom, context, 31))
    }

    @Test
    fun searchTargetContentMeetsContrastWithWeakDynamicTertiaryInk() {
        val colors = darkColorScheme(
            tertiaryContainer = Color(0xFF808080),
            onTertiaryContainer = Color(0xFF858585),
            onSurface = Color(0xFF121212),
        )
        val content = searchTargetContentColor(colors)
        assertTrue(ColorUtils.calculateContrast(content.toArgb(), colors.tertiaryContainer.toArgb()) >= 4.5)
    }

    @Test
    fun systemAndWallpaperSourcesTrackOnlyTheirOwnInputsAndReportMissingColors() {
        val systemA = lightColorScheme(primary = Color.Red) to darkColorScheme(primary = Color.Cyan)
        val systemB = lightColorScheme(primary = Color.Blue) to darkColorScheme(primary = Color.Yellow)
        val seed = 0xFF3276B8.toInt()
        val wallpaperA = 0xFFB03048.toInt()
        val wallpaperB = 0xFF1D8E60.toInt()
        val first = resolvePalette(LauncherPalette.SYSTEM, seed, wallpaperA, systemA)
        val changed = resolvePalette(LauncherPalette.SYSTEM, seed, wallpaperB, systemB)
        assertEquals(Color.Red, first.light.primary)
        assertEquals(Color.Cyan, first.dark.primary)
        assertEquals(Color.Blue, changed.light.primary)
        assertFalse(first.sameColors(changed))
        assertTrue(first.sameColors(resolvePalette(LauncherPalette.SYSTEM, seed, wallpaperB, systemA)))
        val wallpaper = resolvePalette(LauncherPalette.WALLPAPER, seed, wallpaperA, systemA)
        assertTrue(wallpaper.sameColors(resolvePalette(LauncherPalette.WALLPAPER, seed, wallpaperA, systemB)))
        assertFalse(wallpaper.sameColors(resolvePalette(LauncherPalette.WALLPAPER, seed, wallpaperB, systemA)))
        assertFalse(resolvePalette(LauncherPalette.WALLPAPER, seed, null, systemA).available)
        val systemFallback = resolvePalette(LauncherPalette.SYSTEM, seed, wallpaperA, null)
        assertFalse(systemFallback.available)
        assertEquals(LauncherPalette.VESNA.lightScheme, systemFallback.light)
        assertEquals(LauncherPalette.VESNA.darkScheme, systemFallback.dark)
        val custom = resolvePalette(LauncherPalette.CUSTOM, seed, wallpaperA, systemA)
        assertTrue(custom.sameColors(resolvePalette(LauncherPalette.CUSTOM, seed, wallpaperB, systemB)))
        assertFalse(custom.sameColors(resolvePalette(LauncherPalette.CUSTOM, wallpaperB, wallpaperA, systemA)))
    }

    @Test
    fun generatedTonesRemainReadableAcrossSeedsAndBothModes() {
        for (seed in listOf(0xFFEA006B.toInt(), 0xFF00A030.toInt(), 0xFF375DDF.toInt(), 0xFF777777.toInt())) {
            for (dark in listOf(false, true)) {
                val scheme = seedPalette(seed, dark)
                for ((foreground, background) in listOf(
                    scheme.onPrimary to scheme.primary,
                    scheme.onPrimaryContainer to scheme.primaryContainer,
                    scheme.onSecondary to scheme.secondary,
                    scheme.onSecondaryContainer to scheme.secondaryContainer,
                    scheme.onTertiary to scheme.tertiary,
                    scheme.onTertiaryContainer to scheme.tertiaryContainer,
                    scheme.onSurface to scheme.surface,
                    scheme.onSurfaceVariant to scheme.surfaceVariant,
                )) {
                    assertTrue(ColorUtils.calculateContrast(foreground.toArgb(), background.toArgb()) >= 4.5)
                }
            }
            assertNotEquals(seedPalette(seed, false).surface, seedPalette(seed, true).surface)
        }
    }

    @Test
    fun resolvedColorsReachViewsAndDockInSelectedMode() = isolated { context ->
        val appearance = AppearancePreferences(context)
        appearance.customPaletteSeed = 0xFFAA2369.toInt()
        appearance.palette = LauncherPalette.CUSTOM
        appearance.themeMode = ThemeMode.LIGHT
        val resolved = loadPalette(context, LauncherPalette.CUSTOM)
        context.installPalette(resolved)
        assertEquals(resolved.light.surface.toArgb(), context.vesnaPaletteColor(R.attr.vesna_surface))
        assertEquals(resolved.light.surfaceContainerHigh.toArgb(), context.palettePopupSurface())
        assertEquals(resolved.light.surfaceContainerHigh.toArgb(), dockBackgroundDefaultColor(context, ThemeMode.LIGHT, LauncherPalette.CUSTOM))
        appearance.themeMode = ThemeMode.DARK
        assertEquals(resolved.dark.surface.toArgb(), context.vesnaPaletteColor(R.attr.vesna_surface))
        assertEquals(resolved.dark.surfaceContainerHigh.toArgb(), context.palettePopupSurface())
        assertEquals(resolved.dark.surfaceContainerHigh.toArgb(), dockBackgroundDefaultColor(context, ThemeMode.DARK, LauncherPalette.CUSTOM))
        appearance.customPaletteSeed = 0xFF149873.toInt()
        val replacement = loadPalette(context, LauncherPalette.CUSTOM)
        context.installPalette(replacement)
        assertNotEquals(resolved.dark.primary.toArgb(), context.vesnaPaletteColor(R.attr.workspace_page_primary))
        assertEquals(replacement.dark.primary.toArgb(), context.vesnaPaletteColor(R.attr.workspace_page_primary))
        val defaultColor = dockBackgroundDefaultColor(context, ThemeMode.DARK, LauncherPalette.CUSTOM)
        assertEquals(replacement.dark.surfaceContainerHigh.toArgb(), defaultColor)
        val override = 0xFF8A2244.toInt()
        val drawable = DockBackgroundDrawable(DockBackgroundStyle(enabled = true, color = override), defaultColor)
        drawable.setBounds(0, 0, 20, 20)
        val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            drawable.draw(Canvas(bitmap))
            assertEquals(override, bitmap.getPixel(10, 10))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun systemAndWallpaperReplacementsReachViewRoles() = isolated { context ->
        val appearance = AppearancePreferences(context)
        appearance.themeMode = ThemeMode.LIGHT
        appearance.palette = LauncherPalette.SYSTEM
        val seed = 0xFF3276B8.toInt()
        val firstSystem = lightColorScheme(surface = Color.Red) to darkColorScheme(surface = Color.Cyan)
        val secondSystem = lightColorScheme(surface = Color.Blue) to darkColorScheme(surface = Color.Yellow)
        context.installPalette(resolvePalette(LauncherPalette.SYSTEM, seed, null, firstSystem))
        assertEquals(Color.Red.toArgb(), context.vesnaPaletteColor(R.attr.vesna_surface))
        context.installPalette(resolvePalette(LauncherPalette.SYSTEM, seed, null, secondSystem))
        assertEquals(Color.Blue.toArgb(), context.vesnaPaletteColor(R.attr.vesna_surface))
        appearance.palette = LauncherPalette.WALLPAPER
        val first = resolvePalette(LauncherPalette.WALLPAPER, seed, 0xFFE10036.toInt(), null)
        val second = resolvePalette(LauncherPalette.WALLPAPER, seed, 0xFF0879E1.toInt(), null)
        context.installPalette(first)
        assertEquals(first.light.primary.toArgb(), context.vesnaPaletteColor(R.attr.workspace_page_primary))
        context.installPalette(second)
        assertEquals(second.light.primary.toArgb(), context.vesnaPaletteColor(R.attr.workspace_page_primary))
        assertNotEquals(first.light.primary, second.light.primary)
    }
}
