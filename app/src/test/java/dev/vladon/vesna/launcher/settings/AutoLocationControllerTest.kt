package dev.vladon.vesna.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLocationControllerTest {
    private var now = 10_000_000L
    private val provider = FakeProvider()
    private val controller = AutoLocationController(provider) { now }
    private var notifications = 0
    private val listener: () -> Unit = { notifications++ }

    @Test
    fun consentAndPermissionGateAllLocationReadsAndRequests() {
        controller.start(listener, false)
        assertEquals(AutoLocationStatus.OFF, controller.snapshot(false).status)
        assertEquals(0, provider.reads)
        assertEquals(0, provider.requests)
        assertFalse(provider.watching)

        controller.update(true)
        assertEquals(AutoLocationStatus.PERMISSION_REQUIRED, controller.snapshot(true).status)
        assertEquals(0, provider.reads)
        assertEquals(0, provider.requests)
        assertTrue(provider.watching)

        provider.permitted = true
        provider.change()
        assertEquals(AutoLocationStatus.FINDING, controller.snapshot(true).status)
        assertEquals(1, provider.requests)
        val fix = AutoLocationFix(51.5, -0.1, now - 1_000)
        provider.result?.invoke(fix)
        assertEquals(AutoLocationState(AutoLocationStatus.AVAILABLE, fix), controller.snapshot(true))
        assertTrue(notifications >= 2)

        controller.update(false)
        assertEquals(AutoLocationStatus.OFF, controller.snapshot(false).status)
        assertFalse(provider.watching)
        assertNull(controller.snapshot(false).fix)
    }

    @Test
    fun disablingRevokingOrStoppingCancelsAndRejectsLateResults() {
        provider.permitted = true
        controller.start(listener, true)
        val late = requireNotNull(provider.result)
        controller.stop(listener)
        assertFalse(provider.watching)
        assertEquals(1, provider.cancels)
        late(AutoLocationFix(10.0, 20.0, now - 1))
        assertEquals(AutoLocationStatus.UNAVAILABLE, controller.snapshot(true).status)

        controller.start(listener, true)
        val revoked = requireNotNull(provider.result)
        provider.permitted = false
        provider.change()
        assertEquals(AutoLocationStatus.PERMISSION_REQUIRED, controller.snapshot(true).status)
        revoked(AutoLocationFix(10.0, 20.0, now - 1))
        assertNull(controller.snapshot(true).fix)

        provider.permitted = true
        provider.change()
        val disabled = requireNotNull(provider.result)
        provider.locationEnabled = false
        provider.change()
        assertEquals(AutoLocationStatus.LOCATION_DISABLED, controller.snapshot(true).status)
        disabled(AutoLocationFix(10.0, 20.0, now - 1))
        provider.locationEnabled = true
        provider.change()
        assertEquals(AutoLocationStatus.FINDING, controller.snapshot(true).status)
        controller.update(false)
        assertEquals(AutoLocationStatus.OFF, controller.snapshot(false).status)
        assertFalse(provider.watching)
    }

    @Test
    fun recentFixExpiresAndUnavailableOrInvalidFixesUseFallback() {
        provider.permitted = true
        val fix = AutoLocationFix(35.7, 139.7, now - 1_000)
        provider.last = fix
        controller.start(listener, true)
        assertEquals(fix, controller.snapshot(true).fix)
        assertEquals(0, provider.requests)

        now = fix.elapsedMillis + AutoLocationController.MAX_AGE_MILLIS
        controller.update(true)
        assertEquals(AutoLocationStatus.FINDING, controller.snapshot(true).status)
        assertEquals(1, provider.requests)
        provider.result?.invoke(null)
        assertEquals(AutoLocationStatus.UNAVAILABLE, controller.snapshot(true).status)
        controller.update(true)
        assertEquals(1, provider.requests)

        provider.last = AutoLocationFix(Double.NaN, 0.0, now - 1)
        assertNull(controller.snapshot(true).fix)
        provider.last = AutoLocationFix(0.0, 181.0, now - 1)
        assertNull(controller.snapshot(true).fix)
        provider.last = AutoLocationFix(0.0, 0.0, now + 1)
        assertNull(controller.snapshot(true).fix)
        provider.last = AutoLocationFix(0.0, 0.0, 0)
        assertNull(controller.snapshot(true).fix)

        now += 15 * 60 * 1000L
        controller.update(true)
        assertEquals(2, provider.requests)
        assertEquals(AutoLocationStatus.FINDING, controller.snapshot(true).status)
    }

    @Test
    fun missingLastKnownLocationIsNotPolledRepeatedly() {
        provider.permitted = true
        controller.start(listener, true)
        val reads = provider.reads
        repeat(5) { controller.snapshot(true) }
        assertEquals(reads, provider.reads)

        controller.stop(listener)
        val fix = AutoLocationFix(51.5, -0.1, now - 1)
        provider.last = fix
        controller.start(listener, true)
        assertEquals(fix, controller.snapshot(true).fix)
    }

    @Test
    fun foregroundRestartUsesANewerLastKnownFix() {
        provider.permitted = true
        val london = AutoLocationFix(51.5, -0.1, now - 2_000)
        provider.last = london
        controller.start(listener, true)
        assertEquals(london, controller.snapshot(true).fix)

        controller.stop(listener)
        val tokyo = AutoLocationFix(35.7, 139.7, now - 1_000)
        provider.last = tokyo
        controller.start(listener, true)
        assertEquals(tokyo, controller.snapshot(true).fix)
    }

    @Test
    fun newLastKnownFixCancelsPendingRequestAndIgnoresItsLateResult() {
        provider.permitted = true
        controller.start(listener, true)
        val pending = requireNotNull(provider.result)
        val london = AutoLocationFix(51.5, -0.1, now - 1_000)
        provider.last = london
        provider.change()

        assertEquals(AutoLocationState(AutoLocationStatus.AVAILABLE, london), controller.snapshot(true))
        assertEquals(1, provider.cancels)
        pending(null)
        assertEquals(AutoLocationState(AutoLocationStatus.AVAILABLE, london), controller.snapshot(true))
    }

    private class FakeProvider : AutoLocationProvider {
        var permitted = false
        var locationEnabled = true
        var watching = false
        var reads = 0
        var requests = 0
        var cancels = 0
        var last: AutoLocationFix? = null
        var result: ((AutoLocationFix?) -> Unit)? = null
        private var changed: (() -> Unit)? = null

        override fun hasPermission() = permitted
        override fun isLocationEnabled() = locationEnabled
        override fun lastKnown(): AutoLocationFix? { reads++; return last }
        override fun watch(onChanged: () -> Unit) { watching = true; changed = onChanged }
        override fun unwatch() { watching = false; changed = null }
        override fun request(onResult: (AutoLocationFix?) -> Unit): Boolean { requests++; result = onResult; return true }
        override fun cancel() { cancels++; result = null }
        fun change() { changed?.invoke() }
    }
}
