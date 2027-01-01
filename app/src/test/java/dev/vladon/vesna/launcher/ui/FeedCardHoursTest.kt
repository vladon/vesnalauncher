package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedCardHoursTest {
    @Test
    fun daytimeIncludesStartButNotEnd() {
        val hours = FeedCardHours(8 * 60, 17 * 60)
        assertFalse(7 * 60 + 59 in hours)
        assertTrue(8 * 60 in hours)
        assertTrue(16 * 60 + 59 in hours)
        assertFalse(17 * 60 in hours)
    }

    @Test
    fun overnightSpansMidnightAndEndsInTheMorning() {
        val hours = FeedCardHours(22 * 60, 6 * 60)
        assertFalse(21 * 60 + 59 in hours)
        assertTrue(22 * 60 in hours)
        assertTrue(1439 in hours)
        assertTrue(0 in hours)
        assertTrue(5 * 60 + 59 in hours)
        assertFalse(6 * 60 in hours)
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
