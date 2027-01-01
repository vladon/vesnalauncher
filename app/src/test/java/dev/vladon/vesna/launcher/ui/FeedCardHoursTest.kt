package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedCardHoursTest {
    @Test
    fun daytimeIncludesStartButNotEnd() {
        val hours = FeedCardHours(8 * 60, 17 * 60)
        val day = DayOfWeek.MONDAY
        assertFalse(hours.contains(day, 7 * 60 + 59))
        assertTrue(hours.contains(day, 8 * 60))
        assertTrue(hours.contains(day, 16 * 60 + 59))
        assertFalse(hours.contains(day, 17 * 60))
    }

    @Test
    fun overnightSpansMidnightAndEndsInTheMorning() {
        val hours = FeedCardHours(22 * 60, 6 * 60)
        val day = DayOfWeek.MONDAY
        assertFalse(hours.contains(day, 21 * 60 + 59))
        assertTrue(hours.contains(day, 22 * 60))
        assertTrue(hours.contains(day, 1439))
        assertTrue(hours.contains(DayOfWeek.TUESDAY, 0))
        assertTrue(hours.contains(DayOfWeek.TUESDAY, 5 * 60 + 59))
        assertFalse(hours.contains(DayOfWeek.TUESDAY, 6 * 60))
    }

    @Test
    fun mondayOnlyOvernightDoesNotRepeatOnTuesdayNight() {
        val hours = FeedCardHours(22 * 60, 6 * 60, setOf(DayOfWeek.MONDAY))
        assertTrue(hours.contains(DayOfWeek.MONDAY, 22 * 60))
        assertTrue(hours.contains(DayOfWeek.TUESDAY, 5 * 60 + 59))
        assertFalse(hours.contains(DayOfWeek.TUESDAY, 6 * 60))
        assertFalse(hours.contains(DayOfWeek.TUESDAY, 22 * 60))
    }

    @Test
    fun sundayOvernightCrossesIntoMonday() {
        val hours = FeedCardHours(22 * 60, 6 * 60, setOf(DayOfWeek.SUNDAY))
        assertTrue(hours.contains(DayOfWeek.SUNDAY, 22 * 60))
        assertTrue(hours.contains(DayOfWeek.SUNDAY, 1439))
        assertTrue(hours.contains(DayOfWeek.MONDAY, 0))
        assertTrue(hours.contains(DayOfWeek.MONDAY, 5 * 60 + 59))
        assertFalse(hours.contains(DayOfWeek.MONDAY, 6 * 60))
        assertFalse(hours.contains(DayOfWeek.MONDAY, 22 * 60))
    }

    @Test
    fun startingNowUsesTheCurrentDateAndTime() {
        val sundayAtNight = ZonedDateTime.of(LocalDate.of(2024, 1, 7), LocalTime.of(23, 30), ZoneId.of("UTC"))
        val sundayAtMidnight = ZonedDateTime.of(LocalDate.of(2024, 1, 7), LocalTime.MIDNIGHT, ZoneId.of("UTC"))
        assertEquals(FeedCardHours(23 * 60 + 30, 30, setOf(DayOfWeek.SUNDAY)), FeedCardHours.startingNow(sundayAtNight))
        assertEquals(FeedCardHours(0, 60, setOf(DayOfWeek.SUNDAY)), FeedCardHours.startingNow(sundayAtMidnight))
    }

    @Test
    fun restoredHoursRequireTwoDistinctMinutesOfTheDay() {
        assertEquals(FeedCardHours(1439, 0), FeedCardHours.fromMinutes(1439, 0))
        assertNull(FeedCardHours.fromMinutes(300, 300))
        assertNull(FeedCardHours.fromMinutes(-1, 60))
        assertNull(FeedCardHours.fromMinutes(60, -1))
        assertNull(FeedCardHours.fromMinutes(1440, 60))
        assertNull(FeedCardHours.fromMinutes(60, 1440))
    }

    private val shortcut = AppKey("calendar", "Main", 1, "tomorrow")
    private val card = FeedCard("Plan", listOf(shortcut), shortcut)
    private val keyJson = """{"package":"calendar","class":"Main","user":1,"shortcut":"tomorrow"}"""
    private val fields = """"name":"Plan","actions":[$keyJson],"featured":$keyJson"""

    @Test
    fun oldCardsStayUnscheduledAlongsideScheduledCardsAfterSaving() {
        val old = FeedCards.readCards("[{$fields}]").single()
        assertEquals(card, old)
        val cards = listOf(old, card.copy(name = "Night", hours = FeedCardHours(1320, 360)))
        assertEquals(cards, FeedCards.readCards(FeedCards.writeCards(cards)))
    }

    @Test
    fun weekdayScheduleRoundTripsAndUsesTheInstantInEachTimezone() {
        val scheduled = card.copy(hours = FeedCardHours(8 * 60, 17 * 60, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)))
        val restored = FeedCards.readCards(FeedCards.writeCards(listOf(scheduled))).single()
        assertEquals(scheduled, restored)

        val instant = ZonedDateTime.of(LocalDate.of(2024, 1, 1), LocalTime.NOON, ZoneId.of("UTC")).toInstant()
        val utc = instant.atZone(ZoneId.of("UTC"))
        val losAngeles = instant.atZone(ZoneId.of("America/Los_Angeles"))
        assertTrue(restored.hours!!.contains(utc.dayOfWeek, utc.hour * 60 + utc.minute))
        assertFalse(restored.hours!!.contains(losAngeles.dayOfWeek, losAngeles.hour * 60 + losAngeles.minute))
    }

    @Test
    fun legacyHoursApplyEveryDayAndMalformedWeekdaysLeaveCardUnscheduled() {
        val legacy = FeedCards.readCards("""[{$fields,"hours":{"start":480,"end":1020}}]""").single()
        assertTrue(legacy.hours!!.contains(DayOfWeek.SUNDAY, 12 * 60))

        val malformed = FeedCards.readCards("""[{$fields,"hours":{"start":480,"end":1020,"days":["MONDAY",99]}}]""").single()
        assertEquals(card, malformed)
        assertNull(malformed.hours)

        val outOfRange = FeedCards.readCards("""[{$fields,"hours":{"start":480,"end":1020,"days":[8]}}]""").single()
        assertEquals(card, outOfRange)
        assertNull(outOfRange.hours)
    }

    @Test
    fun malformedHoursDoNotLoseActionsOrHideTheCard() {
        for (hours in listOf(
            "null", "[]", """{"start":0}""", """{"end":60}""",
            """{"start":"0","end":60}""", """{"start":0,"end":60.5}""",
            """{"start":4294967296,"end":60}""", """{"start":0,"end":1440}""",
            """{"start":60,"end":60}"""
        )) {
            val restored = FeedCards.readCards("""[{$fields,"hours":$hours}]""")
            assertEquals(hours, listOf(card), restored)
        }
    }
}
