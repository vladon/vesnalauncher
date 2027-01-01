package dev.vladon.vesna.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class FeedCalendarQueryTest {
    @Test
    fun windowStartsNowAndCoversThirtyDays() {
        val now = 1_700_000_000_000L
        val window = feedCalendarWindow(now)
        assertEquals(now, window.first)
        assertEquals(now + 30L * 24 * 60 * 60 * 1000, window.last)
    }

    @Test
    fun calendarSearchUsesFeedNormalizationAndRejectsBlankQueries() {
        assertTrue(calendarSearchMatches("CAL", "Календарь"))
        assertTrue(calendarSearchMatches("КАЛ", "Календарь"))
        assertFalse(calendarSearchMatches("", "Календарь"))
        assertFalse(calendarSearchMatches("   ", "Календарь"))
        assertFalse(calendarSearchMatches("unrelated", "Календарь"))
    }
}
