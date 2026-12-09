package dev.vladon.vesna.launcher.platform

import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Work-profile suspension (#199, #198): a paused profile changes which activities
 * launch, so suspend/unsuspend callbacks must refresh the catalogue exactly like
 * install and availability events do.
 */
@RunWith(AndroidJUnit4::class)
class PackageChangeMonitorSuspendTest {

    @Test
    fun consumedEventsAreNotReplayed() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = PackageChangeMonitor(context)
        val user = Process.myUserHandle()
        val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(user)

        monitor.callback.onPackageAdded("qa.first", user)
        assertEquals(PackageEvent.Added("qa.first", serial), withTimeout(5_000) { monitor.events.first() })

        val subscriber = async(start = CoroutineStart.UNDISPATCHED) { monitor.events.first() }
        monitor.callback.onPackageAdded("qa.second", user)
        assertEquals(PackageEvent.Added("qa.second", serial), withTimeout(5_000) { subscriber.await() })
    }

    @Test
    fun shortcutChangesCoalesceToLatestPublishedIds() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = PackageChangeMonitor(context)
        val user = Process.myUserHandle()
        val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(user)

        monitor.shortcutChanged(PackageEvent.ShortcutsChanged("qa.package", serial, setOf("old")))
        monitor.shortcutChanged(PackageEvent.ShortcutsChanged("qa.package", serial, setOf("new")))

        assertEquals(PackageEvent.ShortcutsChanged("qa.package", serial, setOf("new")), withTimeout(5_000) { monitor.events.first() })
        assertEquals(2L, monitor.shortcutRevision.value)
    }

    @Test
    fun removalsAreBufferedBeforeCollectionAndNotDroppedDuringRefreshStorms() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = PackageChangeMonitor(context)
        val user = Process.myUserHandle()
        val names = (0 until 100).map { "qa.removed.$it" }
        names.forEach { name ->
            monitor.callback.onPackageRemoved(name, user)
            monitor.callback.onPackagesSuspended(arrayOf(name as String?), user)
        }

        val removals = withTimeout(5_000) {
            monitor.events.filterIsInstance<PackageEvent.Removed>()
                .take(100)
                .toList()
        }
        assertEquals(names, removals.map { it.packageName })
        assertTrue(removals.all { it.userSerial >= 0 })
    }

    @Test
    fun revisionAdvancesForEachPackageCallbackWithoutStealingEvents() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = PackageChangeMonitor(context)
        val user = Process.myUserHandle()
        val name = "qa.package"
        val packages = arrayOf(name as String?)

        monitor.callback.onPackageAdded(name, user)
        monitor.callback.onPackageChanged(name, user)
        monitor.callback.onPackageChanged(name, user)
        monitor.callback.onPackagesAvailable(packages, user, false)
        monitor.callback.onPackagesUnavailable(packages, user, false)
        monitor.callback.onPackagesSuspended(packages, user)
        monitor.callback.onPackagesUnsuspended(packages, user)
        monitor.callback.onPackageRemoved(name, user)

        assertEquals(8L, monitor.revision.value)
        assertEquals(0L, monitor.shortcutRevision.value)
        val events = withTimeout(5_000) { monitor.events.take(4).toList() }
        assertTrue(events[0] is PackageEvent.Added)
        assertEquals(name, (events[0] as PackageEvent.Added).packageName)
        assertTrue(events[1] is PackageEvent.Available)
        assertEquals(setOf(name), (events[1] as PackageEvent.Available).packageNames)
        assertEquals(PackageEvent.CatalogueChanged, events[2])
        assertTrue(events[3] is PackageEvent.Removed)
        assertEquals(name, (events[3] as PackageEvent.Removed).packageName)
    }

    @Test
    fun shortcutRevisionAdvancesForEveryCallbackWhileEventsRemainCoalesced() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = PackageChangeMonitor(context)
        val user = Process.myUserHandle()

        assertEquals(0L, monitor.revision.value)
        assertEquals(0L, monitor.shortcutRevision.value)

        monitor.callback.onShortcutsChanged("qa.package", mutableListOf(), user)
        assertEquals(1L, monitor.shortcutRevision.value)
        monitor.callback.onShortcutsChanged("qa.package", mutableListOf(), user)
        assertEquals(2L, monitor.shortcutRevision.value)
        assertEquals(0L, monitor.revision.value)

        monitor.callback.onShortcutsChanged("qa.other", mutableListOf(), user)

        monitor.callback.onPackageChanged("qa.package", user)
        assertEquals(1L, monitor.revision.value)
        assertEquals(3L, monitor.shortcutRevision.value)
        val events = withTimeout(5_000) { monitor.events.take(3).toList() }
        val monitorUserSerial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(user)
        assertEquals(listOf(PackageEvent.ShortcutsChanged("qa.package", monitorUserSerial, emptySet()), PackageEvent.ShortcutsChanged("qa.other", monitorUserSerial, emptySet()), PackageEvent.Available(setOf("qa.package"), monitorUserSerial)), events)

        monitor.callback.onShortcutsChanged("qa.package", mutableListOf(), user)
        assertEquals(4L, monitor.shortcutRevision.value)
        assertEquals(1L, monitor.revision.value)
        assertEquals(PackageEvent.ShortcutsChanged("qa.package", monitorUserSerial, emptySet()), withTimeout(5_000) { monitor.events.first() })
    }

    @Test
    fun availabilityBatchPreservesPublisherAndProfileWithoutSplittingRefreshes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = PackageChangeMonitor(context)
        val user = Process.myUserHandle()
        val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(user)
        monitor.callback.onPackagesAvailable(arrayOf("qa.one", "qa.two", "qa.one"), user, false)
        monitor.callback.onPackagesAvailable(arrayOf("qa.two", "qa.one"), user, false)
        assertEquals(2L, monitor.revision.value)
        monitor.callback.onPackageRemoved("qa.barrier", user)
        val events = withTimeout(5_000) { monitor.events.take(2).toList() }
        assertEquals(PackageEvent.Available(setOf("qa.one", "qa.two"), serial), events[0])
        assertTrue(events[1] is PackageEvent.Removed)
        assertEquals("qa.barrier", (events[1] as PackageEvent.Removed).packageName)
    }

    @Test
    fun suspendAndUnsuspendEmitCatalogueRefreshes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = PackageChangeMonitor(context)
        monitor.start()
        try {
            val user = Process.myUserHandle()
            // UNDISPATCHED: subscribe before the callbacks emit (the flow has no replay).
            var event: PackageEvent? = null
            val job = launch(start = CoroutineStart.UNDISPATCHED) { event = monitor.events.first() }
            monitor.callback.onPackagesSuspended(arrayOf("qa.suspended" as String?), user)
            monitor.callback.onPackagesUnsuspended(arrayOf("qa.suspended" as String?), user)
            withTimeout(5_000) { job.join() }
            assertEquals(PackageEvent.CatalogueChanged, event)
            val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(user)
            assertEquals(PackageEvent.Available(setOf("qa.suspended"), serial), withTimeout(5_000) { monitor.events.first() })
        } finally {
            monitor.stop()
        }
    }
}
