package dev.vladon.vesna.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsPageTest {
    @Test
    fun styleEditorsGroupSurfaceDestinationsBeforeSearchDestinations() {
        assertEquals(
            listOf(
                SettingsPage.STYLE_SETTINGS,
                SettingsPage.STYLE_HOME,
                SettingsPage.STYLE_DRAWER,
                SettingsPage.STYLE_FOLDERS,
                SettingsPage.STYLE_POPUP,
                SettingsPage.STYLE_FEED,
                SettingsPage.STYLE_HOME_SEARCH,
                SettingsPage.STYLE_DRAWER_SEARCH,
                SettingsPage.STYLE_FEED_SEARCH,
            ),
            SettingsPage.styleEditors,
        )
    }
}
