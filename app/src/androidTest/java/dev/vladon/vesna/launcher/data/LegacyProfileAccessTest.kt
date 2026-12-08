package dev.vladon.vesna.launcher.data

import android.content.Intent
import android.os.UserHandle
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Delay
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyProfileAccessTest {
    @Test
    fun onlyExplicitManagedProfilesCanSupplyTheWorkSerial() {
        val types = linkedMapOf(
            1L to drawerProfileType(UserManager.USER_TYPE_PROFILE_CLONE),
            2L to drawerProfileType(null),
            3L to drawerProfileType(UserManager.USER_TYPE_PROFILE_PRIVATE),
            4L to drawerProfileType("future.profile.type"),
        )
        assertNull(drawerWorkSerial(types))
        types[40L] = drawerProfileType(UserManager.USER_TYPE_PROFILE_MANAGED)
        assertEquals(40L, drawerWorkSerial(types))
        assertEquals(40L, drawerWorkSerial(types.toList().reversed().toMap()))
    }

    @Test
    fun stoppedAndUnresolvedProfilesMaskImmediatelyWithoutHidingPersonalOrGrantingAccess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val secondary = UserHandle.getUserHandleForUid(2_000_000_000)
        val access = DrawerProfileAccess(
            availableSerials = setOf(10L, 11L),
            complete = false,
            personalSerial = 10L,
            unidentifiedSerials = setOf(11L),
            legacyOtherSerials = setOf(11L),
        )
        val stopped = DrawerProfileLifecycle { _, _ -> 11L }
        fun send(lifecycle: DrawerProfileLifecycle, action: String) {
            lifecycle.onReceive(context, Intent(action).putExtra(Intent.EXTRA_USER, secondary))
        }

        send(stopped, Intent.ACTION_PROFILE_INACCESSIBLE)
        assertEquals(setOf(10L), stopped.mask(access).availableSerials)
        assertTrue(stopped.mask(access).legacyOtherSerials.isEmpty())
        send(stopped, Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
        assertEquals(setOf(10L), stopped.mask(access).availableSerials)
        send(stopped, Intent.ACTION_PROFILE_ACCESSIBLE)
        val stillLocked = access.copy(availableSerials = setOf(10L), legacyOtherSerials = emptySet())
        assertEquals(setOf(10L), stopped.mask(stillLocked).availableSerials)
        assertEquals(setOf(10L, 11L), stopped.mask(access).availableSerials)

        val unresolved = DrawerProfileLifecycle { _, _ -> null }
        send(unresolved, Intent.ACTION_PROFILE_INACCESSIBLE)
        assertEquals(setOf(10L), unresolved.mask(access).availableSerials)
        assertTrue(unresolved.mask(access).legacyOtherSerials.isEmpty())
        send(unresolved, Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
        send(unresolved, Intent.ACTION_PROFILE_ACCESSIBLE)
        assertEquals(setOf(10L), unresolved.mask(access).availableSerials)
        send(unresolved, Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
        assertEquals(setOf(10L), unresolved.mask(stillLocked).availableSerials)
        assertEquals(setOf(10L, 11L), unresolved.mask(access).availableSerials)
    }

    @Test
    fun legacyPollingMasksARevokedVisibleProfileWithinOneSecond() {
        for (sdk in listOf(26, 30)) {
            val clock = FakeClock()
            val scope = CoroutineScope(clock + SupervisorJob())
            var available = setOf(10L, 11L)
            var visible = available
            try {
                val watch = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    pollLegacyProfileAccess(
                        sdk = sdk,
                        visibleSerials = setOf(11L),
                        readAvailable = { available },
                        invalidate = { visible = available },
                    )
                }
                clock.advanceBy(1_000)
                assertEquals(setOf(10L, 11L), visible)
                assertFalse(watch.isCompleted)
                available = setOf(10L)
                clock.advanceBy(999)
                assertEquals(setOf(10L, 11L), visible)
                clock.advanceBy(1)
                assertEquals("API $sdk should mask at the next tick", setOf(10L), visible)
                assertTrue(watch.isCompleted)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun modernOrInvisibleProfilesDoNotStartTheLegacyPoller() {
        for ((sdk, visible) in listOf(31 to setOf(11L), 35 to setOf(11L), 26 to emptySet<Long>())) {
            val clock = FakeClock()
            val scope = CoroutineScope(clock + SupervisorJob())
            var invalidated = false
            try {
                val watch = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    pollLegacyProfileAccess(
                        sdk = sdk,
                        visibleSerials = visible,
                        readAvailable = { emptySet() },
                        invalidate = { invalidated = true },
                    )
                }
                clock.advanceBy(3_000)
                assertTrue(watch.isCompleted)
                assertFalse(invalidated)
            } finally {
                scope.cancel()
            }
        }
    }

    @OptIn(InternalCoroutinesApi::class)
    private class FakeClock : CoroutineDispatcher(), Delay {
        private data class Scheduled(val time: Long, val continuation: CancellableContinuation<Unit>)
        private val scheduled = mutableListOf<Scheduled>()
        private var now = 0L

        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()

        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
            val event = Scheduled(now + timeMillis, continuation)
            scheduled.add(event)
            continuation.invokeOnCancellation { scheduled.remove(event) }
        }

        fun advanceBy(millis: Long) {
            val target = now + millis
            while (true) {
                val next = scheduled.filter { it.time <= target }.minByOrNull { it.time } ?: break
                scheduled.remove(next)
                now = next.time
                if (next.continuation.isActive) next.continuation.resume(Unit)
            }
            now = target
        }
    }
}
