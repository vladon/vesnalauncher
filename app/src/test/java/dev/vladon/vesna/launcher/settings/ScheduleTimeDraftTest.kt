package dev.vladon.vesna.launcher.settings

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTimeDraftTest {
    @Test
    fun twelveAndTwentyFourHourValuesResolveAndValidate() {
        val time = ScheduleTimeDraft("12", "00", false, false)
        assertEquals(0, time.minutes())
        time.pm = true
        assertEquals(12 * 60, time.minutes())
        time.hour = "1"
        time.minute = "05"
        assertEquals(13 * 60 + 5, time.minutes())
        time.hour = "0"
        assertFalse(time.hourValid)
        assertNull(time.minutes())
        time.changeFormat(true, Locale.US)
        time.hour = "23"
        time.minute = "59"
        assertEquals(1439, time.minutes())
        time.hour = "24"
        assertFalse(time.hourValid)
        time.hour = "23"
        time.minute = "60"
        assertFalse(time.minuteValid)
        assertNull(time.minutes())
        time.minute = ""
        assertNull(time.minutes())
    }

    @Test
    fun minuteAndHourStepsWrapMidnightAndUpdatePeriod() {
        val time = ScheduleTimeDraft("11", "59", true, false)
        time.step(1, Locale.US)
        assertEquals(0, time.minutes())
        assertEquals("12", time.hour)
        assertEquals("00", time.minute)
        assertFalse(time.pm)
        time.step(-1, Locale.US)
        assertEquals(1439, time.minutes())
        assertEquals("11", time.hour)
        assertEquals("59", time.minute)
        assertTrue(time.pm)
        time.step(60, Locale.US)
        assertEquals(59, time.minutes())
        assertEquals("12", time.hour)
        assertFalse(time.pm)
    }

    @Test
    fun formatAndLocalizedDigitsPreserveTheSameTime() {
        val time = ScheduleTimeDraft("9", "45", true, false)
        time.changeFormat(true, Locale.US)
        assertEquals("21", time.hour)
        assertEquals(21 * 60 + 45, time.minutes())
        time.changeFormat(false, Locale.US)
        assertEquals("9", time.hour)
        assertTrue(time.pm)
        assertEquals(21 * 60 + 45, time.minutes())
        val arabic = Locale.forLanguageTag("ar-EG")
        time.setMinutes(5 * 60 + 7, arabic)
        assertEquals(5 * 60 + 7, time.minutes())
        time.step(1, arabic)
        assertEquals(5 * 60 + 8, time.minutes())
    }
}
