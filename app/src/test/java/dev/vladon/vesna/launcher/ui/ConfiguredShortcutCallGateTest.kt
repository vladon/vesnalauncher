package dev.vladon.vesna.launcher.ui

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfiguredShortcutCallGateTest {
    @Test fun timedOutCallStaysIsolatedUntilItActuallyReturns() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val drained = CountDownLatch(1)
        val late = CompletableDeferred<Result<Boolean>>()
        val queuedRan = AtomicBoolean(false)
        val originalPins = setOf("existing")
        val platformPins = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { addAll(originalPins) }
        val journal = AtomicBoolean(true)
        var queued = false
        try {
            val first = ConfiguredShortcutCallGate.call(timeoutMillis = 100, onLate = {
                platformPins.clear()
                platformPins.addAll(originalPins)
                journal.set(false)
                late.complete(it)
            }) {
                entered.countDown()
                release.await()
                platformPins.add("configured")
                true
            }
            assertTrue(entered.await(1, TimeUnit.SECONDS))
            assertTrue(first is ConfiguredCallResult.TimedOut)
            val second = async {
                ConfiguredShortcutCallGate.call(timeoutMillis = 100, onLate = { drained.countDown() }) {
                    queuedRan.set(true)
                    true
                }
            }
            queued = true
            assertTrue(second.await() is ConfiguredCallResult.TimedOut)
            assertTrue(ConfiguredShortcutCallGate.call(timeoutMillis = 100) { true } is ConfiguredCallResult.Busy)
            assertTrue(journal.get())
            release.countDown()
            assertTrue(withTimeout(2_000) { late.await() }.getOrThrow())
            assertFalse(journal.get())
            org.junit.Assert.assertEquals(originalPins, platformPins)
            assertTrue(withContext(Dispatchers.IO) { drained.await(2, TimeUnit.SECONDS) })
            assertFalse(queuedRan.get())
        } finally {
            release.countDown()
            if (queued) withContext(Dispatchers.IO) { drained.await(2, TimeUnit.SECONDS) }
        }
    }
}
