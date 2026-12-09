package dev.vladon.vesna.launcher.notifications

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.effectiveAccentColor
import dev.vladon.vesna.launcher.settings.effectiveTextColor
import dev.vladon.vesna.launcher.ui.AppIconView
import java.util.concurrent.FutureTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationBadgeNumericTest {
    private fun render(
        style: BadgeStyle,
        count: Int = 3,
        radius: Int = 100,
        outline: Boolean = false,
        surface: Int = Color.RED,
        text: Int? = null,
        accent: Int? = null,
        minimumContrast: Int = 45,
        minimumAccentContrast: Int = 20,
        minimumTextToneDifference: Int = 20,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        NotificationBadgeDrawable(
            surface, count, style, BadgeSize.LARGE, BadgePosition.TOP_RIGHT,
            if (style == BadgeStyle.DYNAMIC) ColorDrawable(Color.GREEN) else null,
            cornerRadius = radius, outline = outline, textColor = text, accentColor = accent,
            minimumTextContrast = minimumContrast,
            minimumAccentContrast = minimumAccentContrast,
            minimumTextToneDifference = minimumTextToneDifference,
        ).apply {
            setBounds(0, 0, 100, 100)
            draw(Canvas(bitmap))
        }
        return bitmap
    }

    @Test
    fun numericRadiusOutlineAndMultidigitBadgesAreRenderedWithoutChangingOtherStyles() {
        val square = render(BadgeStyle.NUMERIC, radius = 0)
        val rounded = render(BadgeStyle.NUMERIC, radius = 100)
        val outlined = render(BadgeStyle.NUMERIC, radius = 0, outline = true)
        val many = render(BadgeStyle.NUMERIC, count = 100)
        val capped = render(BadgeStyle.NUMERIC, count = 900)
        val dots = render(BadgeStyle.DOTS)
        val dotsWithNumericSettings = render(BadgeStyle.DOTS, radius = 0, outline = true)
        val dynamic = render(BadgeStyle.DYNAMIC)
        val dynamicWithNumericSettings = render(BadgeStyle.DYNAMIC, radius = 0, outline = true)
        val colored = render(BadgeStyle.NUMERIC, radius = 0, outline = true, surface = Color.BLUE, text = Color.WHITE, accent = Color.GREEN)
        val noOutlineGreen = render(BadgeStyle.NUMERIC, radius = 0, surface = Color.BLUE, text = Color.WHITE, accent = Color.GREEN)
        val noOutlineRed = render(BadgeStyle.NUMERIC, radius = 0, surface = Color.BLUE, text = Color.WHITE, accent = Color.RED)
        val whiteOnWhite = render(BadgeStyle.NUMERIC, radius = 0, surface = Color.WHITE, text = Color.WHITE)
        val cyanAt45 = render(BadgeStyle.NUMERIC, radius = 0, surface = Color.BLUE, text = Color.CYAN, minimumContrast = 45)
        val cyanAt70 = render(BadgeStyle.NUMERIC, radius = 0, surface = Color.BLUE, text = Color.CYAN, minimumContrast = 70)
        try {
            assertEquals(Color.RED, square.getPixel(55, 1))
            assertEquals(Color.TRANSPARENT, rounded.getPixel(55, 1))
            assertNotEquals(square.getPixel(70, 1), outlined.getPixel(70, 1))
            fun leftmost(bitmap: Bitmap): Int = (0 until bitmap.width).first { x ->
                (0 until bitmap.height).any { y -> Color.alpha(bitmap.getPixel(x, y)) != 0 }
            }
            assertTrue("99+ must fit in a wider badge than a single digit", leftmost(many) < leftmost(rounded))
            assertTrue("Counts above 99 use the same 99+ label", many.sameAs(capped))
            assertTrue(dots.sameAs(dotsWithNumericSettings))
            assertTrue(dynamic.sameAs(dynamicWithNumericSettings))
            assertEquals(Color.GREEN, colored.getPixel(70, 1))
            assertEquals(Color.BLUE, colored.getPixel(58, 5))
            assertTrue(hasPixel(colored, Color.WHITE))
            assertTrue(noOutlineGreen.sameAs(noOutlineRed))
            assertTrue(hasPixel(whiteOnWhite, Color.BLACK))
            assertTrue(hasPixel(cyanAt45, Color.CYAN))
            assertFalse(hasPixel(cyanAt70, Color.CYAN))
            assertTrue(hasPixel(cyanAt70, Color.WHITE))
        } finally {
            listOf(square, rounded, outlined, many, capped, dots, dotsWithNumericSettings, dynamic, dynamicWithNumericSettings,
                colored, noOutlineGreen, noOutlineRed, whiteOnWhite, cyanAt45, cyanAt70)
                .forEach(Bitmap::recycle)
        }
    }

    @Test
    fun numericTextToneChangesReversiblyWithoutChangingTheSourceOrWcagFloor() {
        val requested = 0xFF757575.toInt()
        val original = render(BadgeStyle.NUMERIC, surface = Color.BLACK, text = requested, minimumTextToneDifference = 20)
        val raised = render(BadgeStyle.NUMERIC, surface = Color.BLACK, text = requested, minimumTextToneDifference = 50)
        val restored = render(BadgeStyle.NUMERIC, surface = Color.BLACK, text = requested, minimumTextToneDifference = 20)
        val wcag = render(BadgeStyle.NUMERIC, surface = Color.BLACK, text = requested, minimumContrast = 70, minimumTextToneDifference = 50)
        try {
            assertTrue(hasPixel(raised, effectiveTextColor(requested, Color.BLACK, 50, 45)))
            assertFalse(original.sameAs(raised))
            assertTrue(original.sameAs(restored))
            val wcagColor = effectiveTextColor(requested, Color.BLACK, 50, 70)
            assertTrue(hasPixel(wcag, wcagColor))
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(wcagColor, Color.BLACK) >= 7.0)
        } finally {
            listOf(original, raised, restored, wcag).forEach(Bitmap::recycle)
        }
    }

    @Test
    fun numericOutlineUsesReversibleAccentThreshold() {
        val original = 0xFF999999.toInt()
        val low = render(BadgeStyle.NUMERIC, radius = 0, outline = true, surface = Color.WHITE, accent = original)
        val high = render(BadgeStyle.NUMERIC, radius = 0, outline = true, surface = Color.WHITE, accent = original, minimumAccentContrast = 50)
        val restored = render(BadgeStyle.NUMERIC, radius = 0, outline = true, surface = Color.WHITE, accent = original)
        try {
            assertEquals(original, low.getPixel(70, 1))
            assertEquals(effectiveAccentColor(original, Color.WHITE, 50), high.getPixel(70, 1))
            assertNotEquals(low.getPixel(70, 1), high.getPixel(70, 1))
            assertTrue(low.sameAs(restored))
        } finally {
            listOf(low, high, restored).forEach(Bitmap::recycle)
        }
    }

    @Test
    fun syntheticAppBadgeAppliesLivePreferencesWithoutDroppingItsNotification() = onMain {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationBadges.init(context)
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("notification_dots_enabled", "badge_style", "badge_size", "badge_position",
            "badge_numeric_corner_radius", "badge_numeric_outline", "badge_numeric_surface_color",
            "badge_numeric_text_color", "badge_numeric_accent_color", "badge_numeric_minimum_text_contrast",
            "badge_numeric_minimum_accent_contrast", "badge_numeric_minimum_text_tone_difference")
        val saved = prefs.all.filterKeys { it in keys }
        val enabled = NotificationBadges.enabled
        val style = NotificationBadges.style
        val size = NotificationBadges.size
        val position = NotificationBadges.position
        val radius = NotificationBadges.numericCornerRadius
        val outline = NotificationBadges.numericOutline
        val surface = NotificationBadges.numericSurfaceColor
        val text = NotificationBadges.numericTextColor
        val accent = NotificationBadges.numericAccentColor
        val contrast = NotificationBadges.numericMinimumTextContrast
        val toneDifference = NotificationBadges.numericMinimumTextToneDifference
        val accentContrast = NotificationBadges.numericMinimumAccentContrast
        val homeStyle = SurfaceStylePreferences(context).get(StyleSurface.HOME)
        val refresh = NotificationBadges.refresh
        NotificationBadges.refresh = null
        try {
            prefs.edit()
                .remove("badge_numeric_corner_radius")
                .remove("badge_numeric_outline")
                .commit()
            NotificationBadges.init(context)
            assertEquals(100, NotificationBadges.numericCornerRadius)
            assertFalse(NotificationBadges.numericOutline)
            assertFalse(prefs.contains("badge_numeric_corner_radius"))
            assertFalse(prefs.contains("badge_numeric_outline"))
            NotificationBadges.enabled = true
            NotificationBadges.style = BadgeStyle.NUMERIC
            NotificationBadges.size = BadgeSize.LARGE
            NotificationBadges.position = BadgePosition.TOP_RIGHT
            NotificationBadges.numericCornerRadius = 100
            NotificationBadges.numericOutline = false
            NotificationBadges.numericSurfaceColor = null
            NotificationBadges.numericTextColor = null
            NotificationBadges.numericAccentColor = null
            NotificationBadges.numericMinimumTextContrast = 45
            NotificationBadges.numericMinimumTextToneDifference = 20
            NotificationBadges.numericMinimumAccentContrast = 20
            val serial = checkNotNull(NotificationBadges.eligibleCurrentSerial())
            val key = AppKey("synthetic.badge.numeric", "Main", serial)
            NotificationBadges.replace(mapOf((key.packageName to serial) to BadgeData(12)))
            val tile = AppIconView(context)
            tile.bind(LauncherApp(key, "Synthetic", ColorDrawable(Color.BLUE)))
            fun renderTile(): Bitmap {
                val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                tile.findViewById<ImageView>(R.id.app_icon).foreground.apply {
                    setBounds(0, 0, 100, 100)
                    draw(Canvas(bitmap))
                }
                return bitmap
            }
            val rounded = renderTile()
            NotificationBadges.numericCornerRadius = 0
            tile.refreshNotificationBadge(key)
            val square = renderTile()
            NotificationBadges.numericOutline = true
            tile.refreshNotificationBadge(key)
            val outlined = renderTile()
            try {
                assertEquals(12, NotificationBadges.badge(key)?.count)
                assertEquals(Color.TRANSPARENT, rounded.getPixel(55, 1))
                assertTrue(Color.alpha(square.getPixel(55, 1)) > 0)
                assertNotEquals(square.getPixel(70, 1), outlined.getPixel(70, 1))
                assertFalse(square.sameAs(outlined))
                NotificationBadges.numericSurfaceColor = Color.BLUE
                NotificationBadges.numericTextColor = Color.YELLOW
                NotificationBadges.numericAccentColor = Color.GREEN
                tile.refreshNotificationBadge(key)
                val colored = renderTile()
                try {
                    assertEquals(12, NotificationBadges.badge(key)?.count)
                    assertEquals(Color.BLUE, colored.getPixel(58, 5))
                    assertEquals(Color.GREEN, colored.getPixel(70, 1))
                    assertTrue(hasPixel(colored, Color.YELLOW))
                    NotificationBadges.init(context)
                    assertEquals(Color.BLUE, NotificationBadges.numericSurfaceColor)
                    assertEquals(Color.YELLOW, NotificationBadges.numericTextColor)
                    assertEquals(Color.GREEN, NotificationBadges.numericAccentColor)
                    val requestedText = 0xFF757575.toInt()
                    NotificationBadges.numericSurfaceColor = Color.BLACK
                    NotificationBadges.numericTextColor = requestedText
                    NotificationBadges.numericMinimumTextContrast = 45
                    NotificationBadges.numericMinimumTextToneDifference = 20
                    tile.refreshNotificationBadge(key)
                    val lowTone = renderTile()
                    try {
                        NotificationBadges.numericMinimumTextToneDifference = 50
                        tile.refreshNotificationBadge(key)
                        val raisedTone = renderTile()
                        try {
                            assertFalse(lowTone.sameAs(raisedTone))
                            NotificationBadges.init(context)
                            assertEquals(50, NotificationBadges.numericMinimumTextToneDifference)
                            assertEquals(homeStyle, SurfaceStylePreferences(context).get(StyleSurface.HOME))
                            assertEquals(requestedText, NotificationBadges.numericTextColor)
                            assertEquals(45, NotificationBadges.numericMinimumTextContrast)
                        } finally { raisedTone.recycle() }
                        NotificationBadges.numericMinimumTextToneDifference = 20
                        tile.refreshNotificationBadge(key)
                        val restoredTone = renderTile()
                        try { assertTrue(lowTone.sameAs(restoredTone)) } finally { restoredTone.recycle() }
                    } finally { lowTone.recycle() }
                    NotificationBadges.numericSurfaceColor = Color.WHITE
                    NotificationBadges.numericAccentColor = 0xFF999999.toInt()
                    NotificationBadges.numericMinimumAccentContrast = 20
                    tile.refreshNotificationBadge(key)
                    val lowAccent = renderTile()
                    try {
                        NotificationBadges.numericMinimumAccentContrast = 50
                        tile.refreshNotificationBadge(key)
                        val raisedAccent = renderTile()
                        try {
                            assertNotEquals(lowAccent.getPixel(70, 1), raisedAccent.getPixel(70, 1))
                            assertEquals(effectiveAccentColor(0xFF999999.toInt(), Color.WHITE, 50), raisedAccent.getPixel(70, 1))
                            assertEquals(0xFF999999.toInt(), NotificationBadges.numericAccentColor)
                        } finally { raisedAccent.recycle() }
                        NotificationBadges.numericMinimumAccentContrast = 20
                        tile.refreshNotificationBadge(key)
                        val restoredAccent = renderTile()
                        try { assertTrue(lowAccent.sameAs(restoredAccent)) } finally { restoredAccent.recycle() }
                        assertEquals(12, NotificationBadges.badge(key)?.count)
                    } finally { lowAccent.recycle() }
                } finally {
                    colored.recycle()
                }
            } finally {
                listOf(rounded, square, outlined).forEach(Bitmap::recycle)
            }
        } finally {
            NotificationBadges.clear()
            NotificationBadges.style = style
            NotificationBadges.size = size
            NotificationBadges.position = position
            NotificationBadges.numericCornerRadius = radius
            NotificationBadges.numericOutline = outline
            NotificationBadges.enabled = enabled
            NotificationBadges.numericSurfaceColor = surface
            NotificationBadges.numericTextColor = text
            NotificationBadges.numericAccentColor = accent
            NotificationBadges.numericMinimumTextContrast = contrast
            NotificationBadges.numericMinimumTextToneDifference = toneDifference
            NotificationBadges.numericMinimumAccentContrast = accentContrast
            val editor = prefs.edit()
            keys.forEach { editor.remove(it) }
            saved.forEach { (key, value) ->
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is String -> editor.putString(key, value)
                }
            }
            editor.commit()
            NotificationBadges.refresh = refresh
            refresh?.invoke()
        }
    }

    private fun hasPixel(bitmap: Bitmap, color: Int): Boolean =
        (0 until bitmap.width).any { x ->
            (0 until bitmap.height).any { y -> bitmap.getPixel(x, y) == color }
        }

    private fun onMain(block: () -> Unit) {
        val task = FutureTask { block() }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }
}
