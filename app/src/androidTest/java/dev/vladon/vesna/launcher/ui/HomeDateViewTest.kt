package dev.vladon.vesna.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.text.NumberFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeDateViewTest {
    @Test
    fun dateTracksDayTimezoneFocusReattachmentAndRecreation() {
        val utc = TimeZone.getTimeZone("UTC")
        val losAngeles = TimeZone.getTimeZone("America/Los_Angeles")
        fun instant(month: Int, day: Int, hour: Int): Long = GregorianCalendar(utc, Locale.US).apply {
            clear()
            set(2024, month, day, hour, 30)
        }.timeInMillis
        var zone = utc
        var current = instant(Calendar.FEBRUARY, 29, 23)
        lateinit var date: HomeDateView
        lateinit var dateContext: TimeContext
        lateinit var host: FrameLayout
        lateinit var beforeRecreation: TimeContext
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            fun attach(activity: SettingsActivity) {
                val configuration = Configuration(activity.resources.configuration).apply { setLocale(Locale.US) }
                dateContext = TimeContext(ContextThemeWrapper(activity.createConfigurationContext(configuration), R.style.Theme_Vesna))
                date = HomeDateView(dateContext) { Calendar.getInstance(zone, Locale.US).apply { timeInMillis = current } }
                date.imageTintList = ColorStateList.valueOf(Color.BLACK)
                date.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                val padding = (12 * activity.resources.displayMetrics.density + .5f).toInt()
                date.setPadding(padding, padding, padding, padding)
                host = FrameLayout(activity)
                val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                host.addView(date, FrameLayout.LayoutParams(size, size))
                activity.addContentView(host, FrameLayout.LayoutParams(size, size))
            }
            scenario.onActivity { activity ->
                attach(activity)
                for (action in listOf(Intent.ACTION_TIME_TICK, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED)) {
                    assertTrue(requireNotNull(dateContext.filter).hasAction(action))
                }
                assertEquals("Open calendar, Thursday, February 29, 2024", date.contentDescription.toString())
                assertEquals(date.contentDescription, date.tooltipText)
                val leapDay = render(date)
                try {
                    current = instant(Calendar.MARCH, 1, 0)
                    dateContext.send(Intent.ACTION_DATE_CHANGED)
                    assertEquals("Open calendar, Friday, March 1, 2024", date.contentDescription.toString())
                    val march = render(date)
                    try { assertFalse("The visible day must change at midnight", leapDay.sameAs(march)) }
                    finally { march.recycle() }

                    zone = losAngeles
                    dateContext.send(Intent.ACTION_TIMEZONE_CHANGED)
                    assertEquals("Open calendar, Thursday, February 29, 2024", date.contentDescription.toString())
                    val localLeapDay = render(date)
                    try { assertTrue("A time zone change must redraw the local day", leapDay.sameAs(localLeapDay)) }
                    finally { localLeapDay.recycle() }
                } finally { leapDay.recycle() }

                current = instant(Calendar.MARCH, 2, 1)
                dateContext.send(Intent.ACTION_TIME_CHANGED)
                assertEquals("Open calendar, Friday, March 1, 2024", date.contentDescription.toString())
                current = instant(Calendar.MARCH, 3, 9)
                date.onWindowFocusChanged(true)
                assertEquals("Open calendar, Sunday, March 3, 2024", date.contentDescription.toString())
                host.removeView(date)
                assertNull(dateContext.receiver)
                current = instant(Calendar.MARCH, 4, 9)
                val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                host.addView(date, FrameLayout.LayoutParams(size, size))
                assertNotNull(dateContext.receiver)
                assertEquals("Open calendar, Monday, March 4, 2024", date.contentDescription.toString())
                beforeRecreation = dateContext
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertNull(beforeRecreation.receiver)
                attach(activity)
                assertEquals("Open calendar, Monday, March 4, 2024", date.contentDescription.toString())
                assertNotNull(dateContext.receiver)
            }
        }
        assertNull(dateContext.receiver)
    }

    @Test
    fun dateUsesLocalizedNumbersAndTintInRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val task = java.util.concurrent.FutureTask {
            val base = instrumentation.targetContext
            val zone = TimeZone.getTimeZone("UTC")
            val current = GregorianCalendar(zone, Locale.US).apply {
                clear()
                set(2024, Calendar.FEBRUARY, 29, 12, 0)
            }.timeInMillis
            fun date(locale: Locale, color: Int): HomeDateView {
                val configuration = Configuration(base.resources.configuration).apply { setLocale(locale) }
                val context = ContextThemeWrapper(base.createConfigurationContext(configuration), R.style.Theme_Vesna)
                return HomeDateView(context) { Calendar.getInstance(zone, locale).apply { timeInMillis = current } }.apply {
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                    val padding = (12 * resources.displayMetrics.density + .5f).toInt()
                    setPadding(padding, padding, padding, padding)
                    imageTintList = ColorStateList.valueOf(color)
                }
            }
            val english = date(Locale.US, Color.BLACK)
            val arabic = date(Locale("ar"), Color.WHITE)
            val localizedDay = NumberFormat.getIntegerInstance(Locale("ar")).format(29)
            assertTrue(arabic.contentDescription.toString().contains(localizedDay))
            val englishBitmap = render(english)
            val arabicBitmap = render(arabic)
            try {
                assertFalse(englishBitmap.sameAs(arabicBitmap))
                assertTrue(hasColor(englishBitmap, Color.BLACK))
                assertTrue(hasColor(arabicBitmap, Color.WHITE))
            } finally {
                englishBitmap.recycle()
                arabicBitmap.recycle()
            }
        }
        instrumentation.runOnMainSync(task)
        task.get()
    }

    private fun render(view: View): Bitmap {
        val size = (48 * view.resources.displayMetrics.density + .5f).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, size, size)
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun hasColor(bitmap: Bitmap, color: Int): Boolean =
        (0 until bitmap.width).any { x -> (0 until bitmap.height).any { y -> bitmap.getPixel(x, y) == color } }

    private class TimeContext(base: Context) : ContextWrapper(base) {
        var receiver: BroadcastReceiver? = null
        var filter: IntentFilter? = null

        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? = remember(receiver, filter)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?): Intent? = remember(receiver, filter)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?, flags: Int): Intent? = remember(receiver, filter)

        private fun remember(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? {
            assertNull(this.receiver)
            this.receiver = receiver
            this.filter = filter
            return null
        }

        override fun unregisterReceiver(receiver: BroadcastReceiver) {
            assertTrue(this.receiver === receiver)
            this.receiver = null
            filter = null
        }

        fun send(action: String) {
            assertTrue(requireNotNull(filter).hasAction(action))
            requireNotNull(receiver).onReceive(this, Intent(action))
        }
    }
}
