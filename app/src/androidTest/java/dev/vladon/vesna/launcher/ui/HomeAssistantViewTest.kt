package dev.vladon.vesna.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.HomeSearchAppearance
import dev.vladon.vesna.launcher.settings.HomeSearchIcon
import dev.vladon.vesna.launcher.settings.HomeSearchOptions
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.readableStyleColor
import dev.vladon.vesna.launcher.settings.withSearchBarFallback
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.UUID
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
class HomeAssistantViewTest {
    private val fixtureName = "home-assistant-${UUID.randomUUID()}"

    @After
    fun deleteFixturePreferences() {
        ApplicationProvider.getApplicationContext<Context>().deleteSharedPreferences(fixtureName)
    }

    @Test
    fun referenceSearchIsTwoToneAndAssistantIsMulticolorInBothDirections() = onMain {
        val context = themedContext(Configuration.UI_MODE_NIGHT_NO)
        val bar = inflateBar(context)
        val icon = bar.findViewById<ImageView>(R.id.home_search_icon)
        val assistant = bar.findViewById<HomeAssistantView>(R.id.home_assistant)
        applyHomeSearchBarStyle(bar, SurfaceStyle())
        val fill = bar.context.vesnaPaletteColor(R.attr.home_control_surface)
        val ink = SurfaceStyle().readableText(bar.context.vesnaPaletteColor(R.attr.home_control_on_surface), fill)
        val accent = SurfaceStyle().readableText(
            SurfaceStyle().effectiveAccent(bar.context.vesnaPaletteColor(R.attr.home_control_secondary), fill), fill,
        )

        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val bitmap = render(bar, direction)
            assertEquals(fill, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
            assertTrue(containsColor(bitmap, ink))
            val magnifierX = averageX(bitmap, accent)
            val iconCenter = bar.findViewById<View>(R.id.home_search_action).left + (icon.left + icon.right) / 2
            assertTrue(
                if (direction == View.LAYOUT_DIRECTION_LTR) magnifierX > iconCenter
                else magnifierX < iconCenter,
            )
            assertTrue(containsColor(bitmap, 0xFF4285F4.toInt()))
            assertTrue(containsColor(bitmap, 0xFFEA4335.toInt()))
            assertTrue(containsColor(bitmap, 0xFFFBBC04.toInt()))
            assertTrue(containsColor(bitmap, 0xFF34A853.toInt()))
            assertTrue(assistant.width >= (48 * context.resources.displayMetrics.density).toInt())
            assertTrue(if (direction == View.LAYOUT_DIRECTION_LTR) assistant.left > icon.right else assistant.right < icon.left)
        }
    }

    @Test
    fun searchIconChoicesAndMonochromeRemainReadableAndReversible() = onMain {
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                for (landscape in listOf(false, true)) {
                    val bar = inflateBar(themedContext(night))
                    if (landscape) {
                        bar.orientation = LinearLayout.VERTICAL
                        configureLandscapeHomeSearchBar(bar)
                        applyHomeSearchSurfaceInset(bar, true)
                    }
                    bar.layoutDirection = direction
                    val density = bar.resources.displayMetrics.density
                    val width = ((if (landscape) 48 else 320) * density).toInt()
                    val height = ((if (landscape) 320 else 48) * density).toInt()
                    fun draw(): Bitmap {
                        bar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                        bar.layout(0, 0, width, height)
                        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bar.draw(Canvas(it)) }
                    }
                    val style = SurfaceStyle(surface = Color.WHITE)
                    val action = bar.findViewById<View>(R.id.home_search_action)
                    val icon = bar.findViewById<ImageView>(R.id.home_search_icon)
                    val assistant = bar.findViewById<ImageView>(R.id.home_assistant)
                    for (appearance in listOf(HomeSearchAppearance.Default,
                        HomeSearchAppearance(transparency = 100),
                        HomeSearchAppearance(wireframe = true))) {
                        applyHomeSearchBarStyle(bar, style, appearance)
                        val original = draw()
                        var defaultIcon: Bitmap? = null
                        try {
                            for (choice in HomeSearchIcon.entries) {
                                applyHomeSearchBarStyle(bar, style, appearance, options = HomeSearchOptions(choice))
                                val colored = draw()
                                if (choice != HomeSearchIcon.DEFAULT) {
                                    val tint = requireNotNull(icon.imageTintList).defaultColor
                                    val background = if (appearance.wireframe || appearance.transparency > 0)
                                        (icon.background as GradientDrawable).color!!.defaultColor else Color.WHITE
                                    assertTrue(ColorUtils.calculateContrast(tint, background) >= 4.5)
                                }
                                colored.recycle()
                                applyHomeSearchBarStyle(bar, style, appearance, options = HomeSearchOptions(choice, true))
                                val monochrome = draw()
                                try {
                                    val background = if (appearance.wireframe || appearance.transparency > 0)
                                        (icon.background as GradientDrawable).color!!.defaultColor else Color.WHITE
                                    val ink = requireNotNull(assistant.imageTintList).defaultColor
                                    assertTrue(ColorUtils.calculateContrast(ink, background) >= 4.5)
                                    if (choice != HomeSearchIcon.DEFAULT) assertEquals(ink, icon.imageTintList!!.defaultColor)
                                    val iconBitmap = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
                                    try {
                                        icon.draw(Canvas(iconBitmap))
                                        assertTrue("The selected icon must render in readable ink", containsColor(iconBitmap, ink))
                                        if (choice == HomeSearchIcon.DEFAULT) {
                                            defaultIcon = iconBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                        } else {
                                            assertFalse("Each alternative must differ from the default icon", requireNotNull(defaultIcon).sameAs(iconBitmap))
                                        }
                                    } finally { iconBitmap.recycle() }
                                    assertTrue(action.isClickable && action.isFocusable)
                                    assertEquals(bar.context.getString(R.string.search_bar_hint), action.contentDescription.toString())
                                } finally { monochrome.recycle() }
                            }
                            applyHomeSearchBarStyle(bar, style, appearance)
                            val restored = draw()
                            try {
                                assertTrue("Reset must restore the original two-tone bar", original.sameAs(restored))
                                assertNull(assistant.imageTintList)
                            } finally { restored.recycle() }
                        } finally { original.recycle(); defaultIcon?.recycle() }
                    }
                }
            }
        }
    }

    @Test
    fun homeAppearanceUsesRealAlphaReadableBackingsAndIndependentGeometry() = onMain {
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val bar = inflateBar(themedContext(night))
            val density = bar.resources.displayMetrics.density
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                val style = SurfaceStyle(surface = Color.WHITE, text = Color.BLACK)
                applyHomeSearchBarStyle(bar, style, HomeSearchAppearance(transparency = 50, shadow = true, radiusDp = 0))
                val square = render(bar, direction)
                try {
                    assertEquals(128, Color.alpha(square.getPixel(square.width / 2, square.height / 2)))
                    assertTrue(bar.elevation > 0f)
                    val backing = (bar.findViewById<ImageView>(R.id.home_search_icon).background as GradientDrawable).color!!.defaultColor
                    assertTrue(ColorUtils.calculateContrast(Color.WHITE, backing) >= 4.5)
                    for (assistantColor in listOf(0xFF4285F4.toInt(), 0xFFEA4335.toInt(), 0xFFFBBC04.toInt(), 0xFF34A853.toInt())) {
                        assertTrue(ColorUtils.calculateContrast(assistantColor, backing) >= 3.0)
                    }
                    assertTrue(containsColor(square, Color.WHITE))
                    assertTrue(Color.alpha(square.getPixel((3 * density).toInt(), (4 * density).toInt())) > 0)
                } finally { square.recycle() }
                applyHomeSearchBarStyle(bar, style, HomeSearchAppearance(transparency = 50, radiusDp = 22))
                val rounded = render(bar, direction)
                try {
                    assertEquals(0, Color.alpha(rounded.getPixel((3 * density).toInt(), (4 * density).toInt())))
                    assertEquals(0f, bar.elevation, 0f)
                } finally { rounded.recycle() }
                applyHomeSearchBarStyle(bar, style, HomeSearchAppearance(transparency = 100, radiusDp = 0))
                val transparent = render(bar, direction)
                try {
                    assertEquals(0, Color.alpha(transparent.getPixel(transparent.width / 2, transparent.height / 2)))
                    assertTrue(bar.findViewById<ImageView>(R.id.home_search_icon).background != null)
                } finally { transparent.recycle() }
                applyHomeSearchBarStyle(bar, style, HomeSearchAppearance(transparency = 50, wireframe = true, shadow = true, radiusDp = 0))
                val outline = render(bar, direction)
                try {
                    assertEquals(0, Color.alpha(outline.getPixel(outline.width / 2, outline.height / 2)))
                    assertTrue(Color.alpha(outline.getPixel(outline.width / 2, (2 * density).toInt() + 1)) > 0)
                    assertTrue(bar.elevation > 0f)
                } finally { outline.recycle() }
                applyHomeSearchBarStyle(bar, style)
                val reset = render(bar, direction)
                try {
                    assertEquals(Color.WHITE, reset.getPixel(reset.width / 2, reset.height / 2))
                    assertNull(bar.findViewById<ImageView>(R.id.home_search_icon).background)
                    assertEquals(0f, bar.elevation, 0f)
                } finally { reset.recycle() }
            }
        }
    }

    @Test
    fun homeAppearanceDoesNotChangeAssistantArtworkGeometry() = onMain {
        for (nightMode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                val context = themedContext(nightMode)
                val bar = inflateBar(context)
                val assistant = bar.findViewById<HomeAssistantView>(R.id.home_assistant)
                val initial = render(bar, direction)
                val barPadding = intArrayOf(bar.paddingLeft, bar.paddingTop, bar.paddingRight, bar.paddingBottom)
                val assistantPadding = intArrayOf(assistant.paddingLeft, assistant.paddingTop, assistant.paddingRight, assistant.paddingBottom)
                val drawableBounds = android.graphics.Rect(assistant.drawable.bounds)
                val imageMatrix = android.graphics.Matrix(assistant.imageMatrix)
                val density = context.resources.displayMetrics.density
                assertEquals((12 * density + .5f).toInt(), assistant.paddingLeft)
                val appearances = listOf(
                    HomeSearchAppearance(),
                    HomeSearchAppearance(transparency = 50),
                    HomeSearchAppearance(transparency = 50, wireframe = true, shadow = true),
                    HomeSearchAppearance(),
                )
                try {
                    for ((index, appearance) in appearances.withIndex()) {
                        applyHomeSearchBarStyle(bar, SurfaceStyle(), appearance)
                        val rendered = render(bar, direction)
                        try {
                            assertEquals(barPadding.toList(), listOf(bar.paddingLeft, bar.paddingTop, bar.paddingRight, bar.paddingBottom))
                            assertEquals(assistantPadding.toList(), listOf(assistant.paddingLeft, assistant.paddingTop, assistant.paddingRight, assistant.paddingBottom))
                            assertEquals(drawableBounds, assistant.drawable.bounds)
                            assertEquals(imageMatrix, assistant.imageMatrix)
                            if (index == 2) {
                                val freshBar = inflateBar(context)
                                applyHomeSearchBarStyle(freshBar, SurfaceStyle(), appearance)
                                val fresh = render(freshBar, direction)
                                try {
                                    if (!rendered.sameAs(fresh)) {
                                        var count = 0
                                        var first = ""
                                        for (y in 0 until rendered.height) for (x in 0 until rendered.width) {
                                            val actual = rendered.getPixel(x, y)
                                            val expected = fresh.getPixel(x, y)
                                            if (actual != expected) {
                                                count++
                                                if (first.isEmpty()) first = "($x,$y): actual=0x${actual.toUInt().toString(16)}, fresh=0x${expected.toUInt().toString(16)}"
                                            }
                                        }
                                        org.junit.Assert.fail("Reapplying appearance must match a fresh bar; night=$nightMode direction=$direction, differences=$count, first=$first")
                                    }
                                } finally { fresh.recycle() }
                            }
                        } finally { rendered.recycle() }
                    }
                } finally { initial.recycle() }
            }
        }
    }

    @Test
    fun homeOverridesRemainReadableAndResetToReference() = onMain {
        val context = themedContext(Configuration.UI_MODE_NIGHT_NO)
        val bar = inflateBar(context)

        applyHomeSearchBarStyle(bar, SurfaceStyle(surface = Color.BLACK, text = Color.BLACK))
        val customized = render(bar, View.LAYOUT_DIRECTION_LTR)
        assertEquals(Color.BLACK, customized.getPixel(customized.width / 2, customized.height / 2))
        assertTrue(containsColor(customized, Color.WHITE))
        assertTrue(containsColor(customized, 0xFF4285F4.toInt()))
        assertTrue(containsColor(customized, 0xFFEA4335.toInt()))

        applyHomeSearchBarStyle(bar, SurfaceStyle(surface = Color.WHITE, accent = Color.BLUE))
        val accented = render(bar, View.LAYOUT_DIRECTION_LTR)
        assertEquals(Color.WHITE, accented.getPixel(accented.width / 2, accented.height / 2))
        assertTrue(containsColor(accented, Color.BLUE))
        assertTrue(containsColor(accented, 0xFF4285F4.toInt()))
        assertTrue(containsColor(accented, 0xFFEA4335.toInt()))

        applyHomeSearchBarStyle(bar, SurfaceStyle())
        val reset = render(bar, View.LAYOUT_DIRECTION_LTR)
        val fill = bar.context.vesnaPaletteColor(R.attr.home_control_surface)
        val ink = SurfaceStyle().readableText(bar.context.vesnaPaletteColor(R.attr.home_control_on_surface), fill)
        val accent = SurfaceStyle().readableText(
            SurfaceStyle().effectiveAccent(bar.context.vesnaPaletteColor(R.attr.home_control_secondary), fill), fill,
        )
        assertEquals(fill, reset.getPixel(reset.width / 2, reset.height / 2))
        assertTrue(containsColor(reset, ink))
        assertTrue(containsColor(reset, accent))
    }

    @Test
    fun defaultSearchUsesPaletteRolesInBothThemes() = onMain {
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            for (palette in listOf(LauncherPalette.VESNA, LauncherPalette.SYSTEM)) {
                val bar = inflateBar(themedContext(night))
                AppearancePreferences(bar.context).apply {
                    this.palette = palette
                    themeMode = if (night == Configuration.UI_MODE_NIGHT_YES) ThemeMode.DARK else ThemeMode.LIGHT
                }
                val style = SurfaceStyle()
                applyHomeSearchBarStyle(bar, style)
                val fill = bar.context.vesnaPaletteColor(R.attr.home_control_surface)
                val ink = style.readableText(bar.context.vesnaPaletteColor(R.attr.home_control_on_surface), fill)
                val accent = style.readableText(
                    style.effectiveAccent(bar.context.vesnaPaletteColor(R.attr.home_control_secondary), fill), fill,
                )
                val bitmap = render(bar, View.LAYOUT_DIRECTION_LTR)
                try {
                    assertEquals(fill, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
                    assertTrue(containsColor(bitmap, ink))
                    assertTrue(containsColor(bitmap, accent))
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    @Test
    fun inheritedHomeAccentThresholdRecolorsSearchReversibly() = onMain {
        val bar = inflateBar(themedContext(Configuration.UI_MODE_NIGHT_NO))
        val original = 0xFF6C6C6C.toInt()
        val home = SurfaceStyle(accent = original)
        val search = SurfaceStyle(surface = Color.BLACK)
        applyHomeSearchBarStyle(bar, search.withSearchBarFallback(StyleSurface.HOME_SEARCH, home))
        val low = render(bar, View.LAYOUT_DIRECTION_LTR)
        val raisedHome = home.copy(minimumAccentContrast = 50)
        val raised = search.withSearchBarFallback(StyleSurface.HOME_SEARCH, raisedHome)
        applyHomeSearchBarStyle(bar, raised)
        val high = render(bar, View.LAYOUT_DIRECTION_LTR)
        applyHomeSearchBarStyle(bar, search.withSearchBarFallback(StyleSurface.HOME_SEARCH, home))
        val restored = render(bar, View.LAYOUT_DIRECTION_LTR)
        try {
            assertTrue(containsColor(low, Color.WHITE))
            assertTrue(containsColor(high, raised.effectiveAccent(original, Color.BLACK)))
            assertFalse(low.sameAs(high))
            assertTrue(low.sameAs(restored))
            assertEquals(original, home.accent)
        } finally {
            listOf(low, high, restored).forEach(Bitmap::recycle)
        }
    }

    @Test
    fun homeSearchTextToneChangesWithoutDiscardingRequestedColor() = onMain {
        val bar = inflateBar(themedContext(Configuration.UI_MODE_NIGHT_NO))
        val requested = 0xFF757575.toInt()
        val lowStyle = SurfaceStyle(surface = Color.BLACK, text = requested, minimumTextToneDifference = 20)
        val highStyle = lowStyle.copy(minimumTextToneDifference = 50)
        applyHomeSearchBarStyle(bar, lowStyle)
        val low = render(bar, View.LAYOUT_DIRECTION_LTR)
        applyHomeSearchBarStyle(bar, highStyle)
        val high = render(bar, View.LAYOUT_DIRECTION_LTR)
        applyHomeSearchBarStyle(bar, lowStyle)
        val restored = render(bar, View.LAYOUT_DIRECTION_LTR)
        try {
            assertFalse(low.sameAs(high))
            assertTrue(containsColor(high, highStyle.readableText(requested, Color.BLACK)))
            assertTrue(low.sameAs(restored))
            assertEquals(requested, highStyle.text)
        } finally {
            listOf(low, high, restored).forEach(Bitmap::recycle)
        }
    }

    @Test
    fun lowContrastHomeAccentUsesReadableInkWithoutReplacingSavedColor() = onMain {
        val bar = inflateBar(themedContext(Configuration.UI_MODE_NIGHT_NO))
        val original = 0xFF999999.toInt()
        val home = SurfaceStyle(accent = original, minimumAccentContrast = 20)
        val search = SurfaceStyle(surface = Color.WHITE).withSearchBarFallback(StyleSurface.HOME_SEARCH, home)
        assertEquals(original, search.effectiveAccent(original, Color.WHITE))
        assertEquals(Color.BLACK, readableStyleColor(original, Color.WHITE))
        applyHomeSearchBarStyle(bar, search)
        val bitmap = render(bar, View.LAYOUT_DIRECTION_LTR)
        try {
            assertTrue(containsColor(bitmap, Color.BLACK))
            assertEquals(original, home.accent)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun independentSearchSurfaceControlsHomeAccentInBothThemes() = onMain {
        val original = 0xFF999999.toInt()
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val bar = inflateBar(themedContext(night))
            for (searchColor in listOf(Color.BLACK, Color.WHITE)) {
                val home = SurfaceStyle(
                    surface = if (searchColor == Color.BLACK) Color.WHITE else Color.BLACK,
                    accent = original, minimumAccentContrast = 50,
                )
                val search = SurfaceStyle(surface = searchColor).withSearchBarFallback(StyleSurface.HOME_SEARCH, home)
                applyHomeSearchBarStyle(bar, search)
                assertEquals(searchColor, bar.backgroundTintList!!.defaultColor)
                val bitmap = render(bar, View.LAYOUT_DIRECTION_LTR)
                try {
                    val effective = search.effectiveAccent(original, searchColor)
                    assertTrue(containsColor(bitmap, readableStyleColor(effective, searchColor)))
                    assertEquals(original, home.accent)
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    @Test
    fun independentSearchColorsRenderInBothThemesAndDirectionsAndResetToLegacy() = onMain {
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val bar = inflateBar(themedContext(night))
            val styles = SurfaceStylePreferences(bar.context)
            val legacy = 0xFF17305A.toInt()
            styles.set(StyleSurface.HOME, StyleColorRole.SURFACE, legacy)
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, Color.WHITE)
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.TEXT, Color.WHITE)
            styles.setMinimumTextContrast(StyleSurface.HOME_SEARCH, 70)
            applyHomeSearchBarStyle(bar, styles.getSearchBar(StyleSurface.HOME_SEARCH))
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                val bitmap = render(bar, direction)
                assertEquals(Color.WHITE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
                assertTrue(containsColor(bitmap, Color.BLACK))
            }
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, null)
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.TEXT, null)
            styles.resetMinimumTextContrast(StyleSurface.HOME_SEARCH)
            applyHomeSearchBarStyle(bar, styles.getSearchBar(StyleSurface.HOME_SEARCH))
            val reset = render(bar, View.LAYOUT_DIRECTION_RTL)
            assertEquals(legacy, reset.getPixel(reset.width / 2, reset.height / 2))
        }
    }

    @Test
    fun systemSearchTracksLiveRolesOverridesAndResetInEveryLocale() = onMain {
        for (locale in listOf(Locale.ENGLISH, Locale("ru"), Locale("tr"))) {
            for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val bar = inflateBar(themedContext(night, locale = locale))
                val context = bar.context
                AppearancePreferences(context).apply {
                    palette = LauncherPalette.SYSTEM
                    themeMode = if (night == Configuration.UI_MODE_NIGHT_YES) ThemeMode.DARK else ThemeMode.LIGHT
                }
                val styles = SurfaceStylePreferences(context)
                styles.set(StyleSurface.HOME, StyleColorRole.SURFACE, null)
                styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, null)
                val expected = context.vesnaPaletteColor(R.attr.home_control_surface)
                fun checkFill(color: Int) {
                    applyHomeSearchBarStyle(bar, styles.getSearchBar(StyleSurface.HOME_SEARCH))
                    val bitmap = render(bar, View.LAYOUT_DIRECTION_LTR)
                    try {
                        assertEquals(color, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
                    } finally {
                        bitmap.recycle()
                    }
                }
                checkFill(expected)
                styles.set(StyleSurface.HOME, StyleColorRole.SURFACE, 0xFF166140.toInt())
                checkFill(0xFF166140.toInt())
                styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, 0xFF92466B.toInt())
                checkFill(0xFF92466B.toInt())
                styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, null)
                checkFill(0xFF166140.toInt())
                styles.set(StyleSurface.HOME, StyleColorRole.SURFACE, null)
                checkFill(expected)
            }
        }
    }

    @Test
    fun nonSystemPalettesKeepTheirOwnSearchSurfaceInBothThemes() = onMain {
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            for (palette in listOf(LauncherPalette.WALLPAPER, LauncherPalette.CUSTOM)) {
                val bar = inflateBar(themedContext(night))
                AppearancePreferences(bar.context).apply {
                    this.palette = palette
                    themeMode = if (night == Configuration.UI_MODE_NIGHT_YES) ThemeMode.DARK else ThemeMode.LIGHT
                }
                applyHomeSearchBarStyle(bar, SurfaceStyle())
                val bitmap = render(bar, View.LAYOUT_DIRECTION_LTR)
                try {
                    assertEquals(
                        bar.context.vesnaPaletteColor(R.attr.home_control_surface),
                        bitmap.getPixel(bitmap.width / 2, bitmap.height / 2),
                    )
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    @Test
    fun darkAndOtherPalettesKeepTheirOwnSearchSurface() = onMain {
        for ((night, overlay) in listOf(
            Configuration.UI_MODE_NIGHT_YES to 0,
            Configuration.UI_MODE_NIGHT_NO to R.style.ThemeOverlay_Vesna_Palette_Ocean,
        )) {
            val context = themedContext(night, overlay)
            val bar = inflateBar(context)
            applyHomeSearchBarStyle(bar, SurfaceStyle())
            val bitmap = render(bar, View.LAYOUT_DIRECTION_LTR)
            assertEquals(
                bar.context.vesnaPaletteColor(R.attr.home_control_surface),
                bitmap.getPixel(bitmap.width / 2, bitmap.height / 2),
            )
        }
    }

    @Test
    fun searchAndAssistantAreSeparateAccessibleAndKeyboardFocusableActions() {
        var launched: Intent? = null
        var searchClicks = 0
        lateinit var bar: LinearLayout
        lateinit var search: View
        lateinit var assistant: HomeAssistantView
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val context = object : ContextWrapper(activity) {
                    override fun startActivity(intent: Intent) { launched = intent }
                }
                bar = inflateBar(context)
                search = bar.findViewById(R.id.home_search_action)
                assistant = bar.findViewById(R.id.home_assistant)
                search.setOnClickListener { searchClicks++ }
                activity.addContentView(
                    bar,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        (48 * activity.resources.displayMetrics.density).toInt(),
                    ),
                )
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            scenario.onActivity {
                assertTrue(search.isAttachedToWindow)
                assertTrue(assistant.isAttachedToWindow)
                val searchNode = search.createAccessibilityNodeInfo()
                val assistantNode = assistant.createAccessibilityNodeInfo()
                try {
                    assertEquals(search.context.getString(R.string.search_bar_hint), searchNode.contentDescription.toString())
                    assertEquals(assistant.context.getString(R.string.home_assistant), assistantNode.contentDescription.toString())
                    assertTrue(searchNode.isClickable && searchNode.isFocusable)
                    assertTrue(assistantNode.isClickable && assistantNode.isFocusable)
                    assertTrue(search.requestFocus())
                    assertTrue(search.isFocused)
                    val focusables = bar.getFocusables(View.FOCUS_FORWARD)
                    assertTrue(focusables.contains(search))
                    assertTrue(focusables.contains(assistant))
                    assertFalse(focusables.contains(bar))
                    assertTrue(assistant.requestFocus())
                    assertTrue(assistant.isFocused)

                    assertTrue(search.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    assertEquals(1, searchClicks)
                    assertTrue(assistant.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    assertEquals(1, searchClicks)
                    assertEquals(Intent.ACTION_ASSIST, launched?.action)
                } finally {
                    searchNode.recycle()
                    assistantNode.recycle()
                }
            }
        }
    }

    @Test
    fun assistantPreferenceUpdatesAttachedAndReattachedBarInBothOrientations() {
        var launched: Intent? = null
        var clicks = 0
        lateinit var bar: LinearLayout
        lateinit var search: View
        lateinit var assistant: HomeAssistantView
        lateinit var preferences: WorkspacePreferences
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val context = object : ContextWrapper(activity) { override fun startActivity(intent: Intent) { launched = intent } }
                bar = inflateBar(context)
                search = bar.findViewById(R.id.home_search_action)
                assistant = bar.findViewById(R.id.home_assistant)
                preferences = WorkspacePreferences(bar.context)
                val raw = activity.getSharedPreferences(fixtureName, Context.MODE_PRIVATE)
                search.setOnClickListener { clicks++ }
                activity.addContentView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (48 * activity.resources.displayMetrics.density).toInt()))
                assertTrue(preferences.searchBarAssistantEnabled)
                assertFalse(raw.contains(WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED))
            }
            var completed = 0
            for (orientation in listOf(LinearLayout.HORIZONTAL, LinearLayout.VERTICAL)) {
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    scenario.onActivity { activity ->
                        val density = activity.resources.displayMetrics.density
                        preferences.searchBarAssistantEnabled = true
                        bar.orientation = orientation
                        bar.layoutDirection = direction
                        search.layoutParams = if (orientation == LinearLayout.HORIZONTAL) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f) else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                        fun layoutBar() {
                            val width = ((if (orientation == LinearLayout.HORIZONTAL) 320 else 48) * density).toInt()
                            val height = ((if (orientation == LinearLayout.HORIZONTAL) 48 else 320) * density).toInt()
                            bar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                            bar.layout(0, 0, width, height)
                        }
                        layoutBar()
                        assertEquals(View.VISIBLE, assistant.visibility)
                        val x = (assistant.left + assistant.right) / 2f
                        val y = (assistant.top + assistant.bottom) / 2f
                        assistant.isFocusableInTouchMode = true
                        assertTrue(assistant.requestFocus())
                        preferences.searchBarAssistantEnabled = false
                        layoutBar()
                        assertEquals(View.GONE, assistant.visibility)
                        assertFalse(assistant.hasFocus())
                        assertFalse(assistant.requestFocus())
                        assertFalse(bar.getFocusables(View.FOCUS_FORWARD).contains(assistant))
                        if (orientation == LinearLayout.HORIZONTAL) {
                            assertEquals(bar.paddingLeft, search.left)
                            assertEquals(bar.width - bar.paddingRight, search.right)
                        } else {
                            assertEquals(bar.paddingTop, search.top)
                            assertEquals(bar.height - bar.paddingBottom, search.bottom)
                        }
                        val now = SystemClock.uptimeMillis()
                        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
                        val up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0)
                        assertTrue(bar.dispatchTouchEvent(down))
                        assertTrue(bar.dispatchTouchEvent(up))
                        down.recycle()
                        up.recycle()
                        assertEquals(null, launched)
                    }
                    completed++
                    Thread.sleep(ViewConfiguration.getPressedStateDuration().toLong() + 50)
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                    scenario.onActivity {
                        assertEquals(completed, clicks)
                        assertEquals(null, launched)
                    }
                }
            }
            scenario.onActivity {
                assertEquals(4, clicks)
                preferences.searchBarAssistantEnabled = true
                val parent = bar.parent as ViewGroup
                parent.removeView(bar)
                preferences.searchBarAssistantEnabled = false
                assertEquals(View.VISIBLE, assistant.visibility)
                parent.addView(bar)
                assertEquals(View.GONE, assistant.visibility)
            }
        }
    }

    @Test
    fun assistantUsesAnUnscopedIntentAndReportsAnUnavailableHandler() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val attempts = mutableListOf<Intent>()
        var unavailable = false
        lateinit var assistant: HomeAssistantView
        lateinit var unavailableMessage: String
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val context = object : ContextWrapper(activity) {
                    override fun startActivity(intent: Intent) {
                        attempts.add(Intent(intent))
                        if (unavailable) throw ActivityNotFoundException()
                    }
                }
                val bar = inflateBar(context)
                assistant = bar.findViewById(R.id.home_assistant)
                unavailableMessage = activity.getString(R.string.home_assistant_unavailable)
                activity.addContentView(
                    bar,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        (48 * activity.resources.displayMetrics.density).toInt(),
                    ),
                )
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertTrue(assistant.performClick())
                val intent = attempts.single()
                assertEquals(Intent.ACTION_ASSIST, intent.action)
                assertNull(intent.`package`)
                assertNull(intent.component)
                assertNull(intent.extras)
                assertEquals(0, intent.flags)
                unavailable = true
            }
            val event = instrumentation.uiAutomation.executeAndWaitForEvent(
                { instrumentation.runOnMainSync { assertTrue(assistant.performClick()) } },
                { candidate ->
                    candidate.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                        candidate.text.any { it.toString() == unavailableMessage }
                },
                5000,
            )
            event.recycle()
            scenario.onActivity {
                assertEquals(2, attempts.size)
                assertTrue(attempts.all { it.action == Intent.ACTION_ASSIST })
            }
        }
    }

    @Test
    fun keyboardActivatesSearchAndAssistantSeparately() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var searchClicks = 0
        var launched: Intent? = null
        lateinit var search: View
        lateinit var assistant: HomeAssistantView
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val context = object : ContextWrapper(activity) {
                    override fun startActivity(intent: Intent) { launched = intent }
                }
                val bar = inflateBar(context)
                search = bar.findViewById(R.id.home_search_action)
                assistant = bar.findViewById(R.id.home_assistant)
                search.setOnClickListener { searchClicks++ }
                activity.addContentView(
                    bar,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        (48 * activity.resources.displayMetrics.density).toInt(),
                    ),
                )
            }
            instrumentation.waitForIdleSync()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            scenario.onActivity { assertTrue(search.requestFocus()) }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals(1, searchClicks)
                assertEquals(null, launched)
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            scenario.onActivity { assertTrue(assistant.isFocused) }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals(1, searchClicks)
                assertEquals(Intent.ACTION_ASSIST, launched?.action)
            }
        }
    }

    private fun themedContext(night: Int, overlay: Int = 0, locale: Locale? = null): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val palette = if (overlay == R.style.ThemeOverlay_Vesna_Palette_Ocean) LauncherPalette.OCEAN else LauncherPalette.VESNA
        base.getSharedPreferences(fixtureName, Context.MODE_PRIVATE).edit()
            .putString(AppearancePreferences.PALETTE, palette.preferenceValue)
            .apply()
        val configuration = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            if (locale != null) setLocale(locale)
        }
        return ContextThemeWrapper(base.createConfigurationContext(configuration), R.style.Theme_Vesna).apply {
            if (overlay != 0) theme.applyStyle(overlay, true)
        }
    }

    private fun inflateBar(context: Context): LinearLayout {
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(if (name == "vesna_launcher") fixtureName else name, mode)
        }
        return LayoutInflater.from(isolated).cloneInContext(isolated)
            .inflate(R.layout.view_home_search_bar, null) as LinearLayout
    }

    private fun render(bar: LinearLayout, direction: Int): Bitmap {
        bar.layoutDirection = direction
        val density = bar.resources.displayMetrics.density
        val width = (320 * density).toInt()
        val height = (48 * density).toInt()
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        bar.layout(0, 0, width, height)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bar.draw(Canvas(it)) }
    }

    private fun containsColor(bitmap: Bitmap, color: Int): Boolean =
        (0 until bitmap.width).any { x ->
            (0 until bitmap.height).any { y -> bitmap.getPixel(x, y) == color }
        }

    private fun averageX(bitmap: Bitmap, color: Int): Double {
        var sum = 0L
        var count = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (bitmap.getPixel(x, y) == color) {
                    sum += x
                    count++
                }
            }
        }
        assertTrue("Expected color was not rendered", count > 0)
        return sum.toDouble() / count
    }

    private fun onMain(block: () -> Unit) {
        val task = FutureTask { block() }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }
}
