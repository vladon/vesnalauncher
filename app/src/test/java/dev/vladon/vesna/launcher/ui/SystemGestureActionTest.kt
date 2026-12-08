package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityService
import dev.vladon.vesna.launcher.accessibility.SystemGestureResult
import dev.vladon.vesna.launcher.accessibility.performSystemGestureAction
import dev.vladon.vesna.launcher.settings.GestureAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemGestureActionTest {
    private class FakeService(var acceptsAction: Boolean = true) {
        val calls = mutableListOf<Int>()

        fun performGlobalAction(action: Int): Boolean {
            calls.add(action)
            return acceptsAction
        }
    }

    @Test
    fun eachSelectedActionDispatchesOnlyItsGlobalAction() {
        val cases = listOf(
            Triple(GestureAction.EXPAND_QUICK_SETTINGS, 26, AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS),
            Triple(GestureAction.RECENT_APPS, 27, AccessibilityService.GLOBAL_ACTION_RECENTS),
            Triple(GestureAction.SCREEN_LOCK, 28, AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN),
        )
        for ((action, sdk, expected) in cases) {
            val service = FakeService()
            assertEquals(SystemGestureResult.PERFORMED,
                performSystemGestureAction(action, sdk, false, service::performGlobalAction))
            assertEquals(listOf(expected), service.calls)
        }
    }

    @Test
    fun lockedUnavailableUnsupportedOrFailedActionsNeverPretendSuccess() {
        for (action in listOf(GestureAction.EXPAND_QUICK_SETTINGS, GestureAction.RECENT_APPS, GestureAction.SCREEN_LOCK)) {
            val service = FakeService()
            assertEquals(SystemGestureResult.LOCKED,
                performSystemGestureAction(action, 28, true, service::performGlobalAction))
            assertEquals(SystemGestureResult.FAILED,
                performSystemGestureAction(action, 28, null, service::performGlobalAction))
            assertEquals(SystemGestureResult.SERVICE_UNAVAILABLE,
                performSystemGestureAction(action, 28, false, null))
            assertTrue(service.calls.isEmpty())
            service.acceptsAction = false
            assertEquals(SystemGestureResult.FAILED,
                performSystemGestureAction(action, 28, false, service::performGlobalAction))
            assertEquals(1, service.calls.size)
            assertEquals(SystemGestureResult.FAILED,
                performSystemGestureAction(action, 28, false) { throw SecurityException() })
        }
        val service = FakeService()
        for (sdk in listOf(26, 27)) {
            assertEquals(SystemGestureResult.UNSUPPORTED,
                performSystemGestureAction(GestureAction.SCREEN_LOCK, sdk, false, service::performGlobalAction))
        }
        assertEquals(SystemGestureResult.UNSUPPORTED,
            performSystemGestureAction(GestureAction.OPEN_DRAWER, 28, false, service::performGlobalAction))
        assertTrue(service.calls.isEmpty())
    }
}
