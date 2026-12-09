package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkProfileLaunchFeedbackTest {
    @Test
    fun failureNoticeUsesTheLaunchedProfileRatherThanTheSelectedWorkTab() {
        val personal = AppKey("fixture.calendar", "Main", 0)
        val selectedRunning = personal.copy(userSerial = 11)
        val otherPaused = personal.copy(userSerial = 22)
        val access = DrawerProfileAccess(
            availableSerials = setOf(0L, 11L),
            complete = false,
            reportedSerials = setOf(0L, 11L, 22L),
            quietSerials = setOf(22L),
            personalSerial = 0L,
            inventoryComplete = true,
        )

        assertEquals(R.string.drawer_work_paused, appLaunchFailureMessage(otherPaused, access))
        assertEquals(R.string.app_launch_failed, appLaunchFailureMessage(selectedRunning, access))
        assertEquals(R.string.app_launch_failed, appLaunchFailureMessage(personal, access))
        assertEquals(R.string.app_launch_failed, appLaunchFailureMessage(personal.copy(userSerial = 99), access))
        assertEquals(R.string.legacy_shortcut_recreate,
            appLaunchFailureMessage(selectedRunning.copy(legacyId = "old"), access))
        assertEquals(R.string.drawer_work_paused,
            appLaunchFailureMessage(otherPaused.copy(legacyId = "old"), access))
        assertEquals(R.string.app_launch_failed,
            appLaunchFailureMessage(otherPaused, access.copy(reportedSerials = setOf(0L, 11L))))
        assertEquals(R.string.app_launch_failed,
            appLaunchFailureMessage(otherPaused, access.copy(personalSerial = null)))
    }
}
