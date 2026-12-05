package dev.vladon.vesna.launcher.notifications

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The #200 badge pipeline's package bookkeeping: presence-only per package,
 * Vesna's own package skipped, the toggle gating dot rendering, and the
 * rebuild semantics behind [VesnaNotificationListener]'s callbacks (the
 * service wrapper itself is covered end to end on the QA AVD).
 */
@RunWith(AndroidJUnit4::class)
class NotificationListenerBadgeTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        NotificationBadges.init(context)
        NotificationBadges.enabled = true
        NotificationBadges.clear()
    }

    @Test
    fun addPackageAppearsAndClearRemovesIt() {
        NotificationBadges.addPackage("qa.chatty")
        assertTrue("The posted package enters the set", NotificationBadges.shows("qa.chatty"))
        NotificationBadges.clear()
        assertFalse("Clear removes the dot", NotificationBadges.shows("qa.chatty"))
    }

    @Test
    fun ownPackageNeverGetsADot() {
        NotificationBadges.addPackage(context.packageName)
        assertFalse(NotificationBadges.shows(context.packageName))
        assertEquals(emptySet<String>(), NotificationBadges.packages.value)
    }

    @Test
    fun toggleGatesDotRendering() {
        NotificationBadges.addPackage("qa.chatty")
        NotificationBadges.enabled = false
        assertFalse("The toggle mutes dots", NotificationBadges.shows("qa.chatty"))
        NotificationBadges.enabled = true
        assertTrue(NotificationBadges.shows("qa.chatty"))
    }

    @Test
    fun rebuildReplacesTheWholeSet() {
        NotificationBadges.addPackage("qa.first")
        NotificationBadges.addPackage("qa.second")
        // A removal triggers the listener's rebuild with the still-active set.
        NotificationBadges.setPackages(setOf("qa.second"))
        assertEquals(setOf("qa.second"), NotificationBadges.packages.value)
        NotificationBadges.setPackages(emptySet())
        assertTrue(NotificationBadges.packages.value.isEmpty())
    }

    @Test
    fun setPackagesFiltersOwnPackageAndPreservesPresence() {
        NotificationBadges.setPackages(setOf("qa.a", context.packageName, "qa.b"))
        assertEquals(setOf("qa.a", "qa.b"), NotificationBadges.packages.value)
        assertTrue(NotificationBadges.shows("qa.a"))
        assertFalse(NotificationBadges.shows(context.packageName))
    }

    @Test
    fun concurrentAdditionsKeepAllPackagesAndCountEachOnce() {
        val workers = 8
        val perWorker = 40
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(workers)
        val before = NotificationBadges.updates.value
        try {
            val tasks = (0 until workers).map { worker ->
                executor.submit {
                    start.await()
                    repeat(perWorker) { index ->
                        NotificationBadges.addPackage("qa.$worker.$index")
                        NotificationBadges.addPackage("qa.shared")
                    }
                }
            }
            start.countDown()
            tasks.forEach { it.get() }

            val expected = (0 until workers).flatMap { worker ->
                (0 until perWorker).map { index -> "qa.$worker.$index" }
            }.toSet() + "qa.shared"
            assertEquals(expected, NotificationBadges.packages.value)
            assertEquals(before + expected.size, NotificationBadges.updates.value)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun folderRecycleClearsTheDot() {
        // A tile recycled from a dotted app into non-app content (a folder)
        // must not keep the stale dot (the v0.4.90 fix).
        val tile = dev.vladon.vesna.launcher.ui.AppIconView(context)
        tile.setNotificationDot(true)
        assertTrue(tile.notificationDotShowing)
        tile.bindContent(null, "Folder", "Folder")
        assertFalse("The recycled tile loses the stale dot", tile.notificationDotShowing)
    }
}
