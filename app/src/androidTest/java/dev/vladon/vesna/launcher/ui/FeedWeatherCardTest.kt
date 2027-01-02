package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FeedWeatherCardTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val city = FeedWeatherCity("Fixture City", "Fixture Country", 48.8566, 2.3522)
    private val snapshot = FeedWeatherSnapshot(
        city, -4.2, 61,
        Instant.parse("2027-01-02T08:15:00Z"),
        Instant.parse("2027-01-02T08:16:00Z"),
    )

    @Test
    fun emptyCardRequiresAnExplicitCityChoice() {
        var choices = 0
        lateinit var card: FeedWeatherCard
        instrumentation.runOnMainSync {
            card = FeedWeatherCard(context, null, null, true, false, false, { choices++ }, {}, {}, {})
            val labels = walk(card).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(context.getString(R.string.feed_weather_manual_detail) in labels)
            assertTrue(context.getString(R.string.feed_weather_choose_city) in labels)
            assertFalse(labels.any { it.contains("°C") })
            assertTrue(requireNotNull(walk(card).filterIsInstance<TextView>().firstOrNull { it.text == context.getString(R.string.feed_weather_choose_city) }).performClick())
        }
        assertEquals(1, choices)
    }

    @Test
    fun cachedWeatherShowsManualCityAndExplicitRefreshAndAttributionActions() {
        val opened = mutableListOf<String>()
        var refreshes = 0
        lateinit var card: FeedWeatherCard
        instrumentation.runOnMainSync {
            card = FeedWeatherCard(context, city, snapshot, false, false, false, {}, { refreshes++ }, {}, { opened += it })
            val labels = walk(card).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(city.displayName in labels)
            assertTrue(context.getString(R.string.feed_weather_condition_rain) in labels.joinToString(" "))
            assertTrue(labels.any { it.contains("°C") })
            assertTrue(walk(card).filterIsInstance<TextView>().single { it.text == context.getString(R.string.feed_weather_refresh) }.performClick())
            walk(card).filterIsInstance<TextView>().single { it.text == context.getString(R.string.feed_weather_attribution) }.performClick()
            walk(card).filterIsInstance<TextView>().single { it.text == context.getString(R.string.feed_weather_city_attribution) }.performClick()
        }
        assertEquals(1, refreshes)
        assertEquals(listOf("https://open-meteo.com/", "https://www.geonames.org/"), opened)
    }

    @Test
    fun offlineRefreshKeepsCachedConditionsAndShowsFailure() {
        instrumentation.runOnMainSync {
            val card = FeedWeatherCard(context, city, snapshot, false, false, true, {}, {}, {}, {})
            val labels = walk(card).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(labels.any { it.contains("°C") })
            assertTrue(context.getString(R.string.feed_weather_location_error) in labels)
        }
    }

    @Test
    fun weatherCodeOneShowsMainlyClearCondition() {
        lateinit var card: FeedWeatherCard
        instrumentation.runOnMainSync {
            card = FeedWeatherCard(context, city, snapshot.copy(weatherCode = 1), false, false, false, {}, {}, {}, {})
            val labels = walk(card).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(labels.joinToString(" ").contains(context.getString(R.string.feed_weather_condition_mainly_clear)))
        }
    }

    @Test
    fun largeTextKeepsWeatherActionsAccessibleInBothThemes() {
        for (nightMode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val configuration = Configuration(context.resources.configuration).apply {
                fontScale = 2f
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
            }
            val themedContext = context.createConfigurationContext(configuration)
            instrumentation.runOnMainSync {
                val card = FeedWeatherCard(themedContext, city, snapshot, false, false, false, {}, {}, {}, {})
                card.applyFeedColors(
                    FeedColors(themedContext, SurfaceStylePreferences(themedContext).get(StyleSurface.FEED)),
                )
                val density = themedContext.resources.displayMetrics.density
                val width = (320 * density + 0.5f).toInt()
                val minimumTarget = (48 * density + 0.5f).toInt()
                card.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                card.layout(0, 0, width, card.measuredHeight)
                val background = requireNotNull((card.background as GradientDrawable).color).defaultColor
                val labels = walk(card).filterIsInstance<TextView>().toList()
                assertTrue(labels.isNotEmpty())
                assertTrue(labels.all { ColorUtils.calculateContrast(it.currentTextColor, background) >= 4.5 })
                val actions = labels.filter { it.isClickable }
                assertTrue(actions.isNotEmpty())
                actions.forEach {
                    assertTrue("${it.text}: laid-out height ${it.height} < $minimumTarget", it.height >= minimumTarget)
                    assertTrue("${it.text}: action is not keyboard-focusable", it.isFocusable)
                    assertEquals(android.widget.Button::class.java.name, it.accessibilityClassName)
                }
            }
        }
    }

    @Test
    fun selectedCityAndSnapshotPersistUntilExplicitRemoval() {
        val preferences = context.getSharedPreferences("weather_test_${UUID.randomUUID()}", Context.MODE_PRIVATE)
        try {
            val store = FeedWeatherStore(preferences)
            assertNull(store.city)
            assertNull(store.snapshot)
            assertTrue(store.selectCity(city))
            assertTrue(store.saveSnapshot(snapshot))
            val restored = FeedWeatherStore(preferences)
            assertEquals(city, restored.city)
            assertEquals(snapshot, restored.snapshot)
            assertTrue(restored.removeCity())
            assertNull(restored.city)
            assertNull(restored.snapshot)
        } finally {
            preferences.edit().clear().commit()
        }
    }

    private fun walk(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (index in 0 until root.childCount) yieldAll(walk(root.getChildAt(index)))
    }
}
