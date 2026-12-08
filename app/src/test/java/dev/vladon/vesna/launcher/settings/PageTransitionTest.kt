package dev.vladon.vesna.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class PageTransitionTest {
    @Test
    fun legacyAndMissingPreferencesKeepTheirMeaning() {
        assertEquals(PageTransition.NONE, PageTransition.fromPreference("instant"))
        assertEquals(PageTransition.SIMPLE, PageTransition.fromPreference("slide"))
        assertEquals(PageTransition.SIMPLE, PageTransition.fromPreference(null))
        assertEquals(PageTransition.SIMPLE, PageTransition.fromPreference("unknown"))
    }

    @Test
    fun everyEffectRoundTripsThroughItsOwnStoredValue() {
        assertEquals(9, PageTransition.entries.map { it.preferenceValue }.toSet().size)
        for (effect in PageTransition.entries) {
            assertEquals(effect, PageTransition.fromPreference(effect.preferenceValue))
        }
    }
}
