package dev.vladon.vesna.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Home orientation choices are stored by stable name and default to portrait. */
class HomeOrientationTest {

    @Test
    fun stableNamesRoundTrip() {
        assertEquals("system", HomeOrientation.SYSTEM.preferenceValue)
        assertEquals("portrait", HomeOrientation.PORTRAIT.preferenceValue)
        assertEquals(
            HomeOrientation.PORTRAIT,
            HomeOrientation.entries.firstOrNull { it.preferenceValue == "portrait" },
        )
        assertEquals(
            HomeOrientation.SYSTEM,
            HomeOrientation.entries.firstOrNull { it.preferenceValue == "system" },
        )
    }

}
