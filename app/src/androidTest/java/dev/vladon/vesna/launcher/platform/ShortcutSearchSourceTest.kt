package dev.vladon.vesna.launcher.platform

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.SettingsActivity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ShortcutSearchSourceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun bulkQueryDeduplicatesRealActionsAndFiltersLocally() = runBlocking {
        val platform = FakePlatform().apply {
            publisherLabels["alpha"] = "Éditeur"
            candidates = listOf(
                candidate("alpha", "same", "Café", flags = DYNAMIC),
                candidate("alpha", "same", "Café", flags = MANIFEST),
                candidate("beta", "same", "Train", flags = MANIFEST),
                candidate("gamma", "pinned", "Pinned", flags = PINNED),
                candidate("alpha", "disabled", "Disabled", enabled = false),
                candidate("alpha", "blank", " ", longLabel = "\t"),
                candidate("alpha", "long", " ", longLabel = "Long action"),
                candidate("alpha", "not-published", "Not published", flags = 0),
                candidate("alpha", "same", "Work Café", serial = 77),
                candidate("alpha", "same", "Private Café", serial = 88),
                candidate("work", "secret", "Private work text", serial = 77),
                candidate("private", "secret", "Private space text", serial = 88),
            )
        }
        val source = ShortcutSearchSource(context, platform)
        val snapshot = source.load(setOf(42, 77, 88))
        val shortcuts = snapshot.hostEntries()

        assertEquals(ShortcutHostAccess.AVAILABLE, snapshot.hostAccess)
        assertTrue(source.isCurrent(snapshot))
        assertEquals(1, platform.queryCalls)
        assertEquals(SHORTCUT_SEARCH_FLAGS, platform.queryFlags)
        assertFalse(platform.queryOnMain)
        assertEquals(
            setOf(
                ShortcutSearchKey(42, "alpha", "same"), ShortcutSearchKey(42, "beta", "same"),
                ShortcutSearchKey(42, "gamma", "pinned"), ShortcutSearchKey(42, "alpha", "long"),
            ),
            shortcuts.map { it.key }.toSet(),
        )
        assertNull(shortcuts.first { it.key.packageName == "alpha" }.activity)
        assertEquals("Éditeur", shortcuts.first { it.key.shortcutId == "same" && it.key.packageName == "alpha" }.publisherLabel)
        assertEquals(1, platform.publisherLookups.count { it == "alpha" })
        assertFalse(platform.publisherLookups.any { it == "work" || it == "private" })
        assertEquals(listOf("Café"), snapshot.filter("CAFE").map { it.label })
        assertEquals(setOf("Café", "Long action"), snapshot.filter("editeur").map { it.label }.toSet())
        assertEquals(listOf("Train"), snapshot.filter("train").map { it.label })
        assertTrue(snapshot.filter("private").isEmpty())
        assertTrue(snapshot.filter("work").isEmpty())
        assertTrue(snapshot.filter("   ").isEmpty())
        assertEquals(1, platform.queryCalls)
    }

    @Test
    fun settingsIsLocalAndUsesTheRealOwnIntentWithoutHostAccess() = runBlocking {
        var started: Intent? = null
        val capturingContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun startActivity(intent: Intent) { started = intent }
        }
        val platform = FakePlatform().apply { host = false }
        val source = ShortcutSearchSource(capturingContext, platform)
        val snapshot = source.load(setOf(42))
        val local = snapshot.entries.single() as ShortcutSearchEntry.LocalSettings

        assertEquals(ShortcutHostAccess.DENIED, snapshot.hostAccess)
        assertEquals(context.getString(R.string.settings_tab_settings), local.label)
        assertEquals(context.applicationInfo.loadLabel(context.packageManager).toString(), local.publisherLabel)
        assertEquals(listOf(local), snapshot.filter(local.label))
        assertEquals(listOf(local), snapshot.filter(local.publisherLabel))
        assertTrue(snapshot.filter("unrelated-search-text").isEmpty())
        assertNotNull(source.icon(local, context.resources.displayMetrics.densityDpi))
        assertTrue(source.launch(local))
        assertEquals(context.packageName, started?.component?.packageName)
        assertEquals(SettingsActivity::class.java.name, started?.component?.className)
        assertTrue(started!!.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(0, platform.queryCalls)
        assertEquals(0, platform.startCalls)
    }

    @Test
    fun unknownLockedAndUnconfirmedUsersNeverExposeEntries() = runBlocking {
        val platform = FakePlatform().apply { candidates = listOf(candidate("alpha", "id", "Sensitive")) }
        val source = ShortcutSearchSource(context, platform)
        assertTrue(source.load(setOf(77, 88)).entries.isEmpty())
        platform.serial = null
        assertTrue(source.load(setOf(42)).entries.isEmpty())
        platform.serial = 42
        platform.userAvailable = false
        assertTrue(source.load(setOf(42)).entries.isEmpty())
        assertEquals(0, platform.queryCalls)

        platform.userAvailable = true
        platform.queryUser = false
        val localOnly = source.load(setOf(42, 77, 88))
        assertEquals(ShortcutHostAccess.UNAVAILABLE, localOnly.hostAccess)
        assertTrue(localOnly.hostEntries().isEmpty())
        assertTrue(localOnly.entries.single() is ShortcutSearchEntry.LocalSettings)
        assertEquals(0, platform.queryCalls)
        platform.userAvailable = false
        assertFalse(source.isCurrent(localOnly))
        assertFalse(source.launch(localOnly.entries.single()))
        assertNull(source.icon(localOnly.entries.single(), 160))
    }

    @Test
    fun queryFailuresDoNotBecomeUninstallClaimsAndMissingPublisherUsesItsPackage() = runBlocking {
        val platform = FakePlatform()
        val source = ShortcutSearchSource(context, platform)
        for (failure in listOf(SecurityException(), IllegalStateException())) {
            platform.queryFailure = failure
            val unavailable = source.load(setOf(42))
            assertEquals(ShortcutHostAccess.UNAVAILABLE, unavailable.hostAccess)
            assertTrue(unavailable.hostEntries().isEmpty())
            assertTrue(unavailable.filter("missing-publisher").isEmpty())
            assertEquals(1, unavailable.entries.size)
        }
        platform.queryFailure = null
        platform.candidates = emptyList()
        val noMatches = source.load(setOf(42))
        assertEquals(ShortcutHostAccess.AVAILABLE, noMatches.hostAccess)
        assertTrue(noMatches.hostEntries().isEmpty())
        assertEquals(1, noMatches.entries.size)

        platform.candidates = listOf(candidate("missing-publisher", "id", "Real action"))
        val entry = source.load(setOf(42)).hostEntries().single()
        assertEquals("Real action", entry.label)
        assertEquals("missing-publisher", entry.publisherLabel)
    }

    @Test
    fun hostAndProfileAreRecheckedBeforePublishingAndLaunching() = runBlocking {
        val platform = FakePlatform().apply {
            candidates = listOf(candidate("alpha", "id", "Real action"))
            onQuery = { host = false }
        }
        val source = ShortcutSearchSource(context, platform)
        val afterRoleLoss = source.load(setOf(42))
        assertEquals(ShortcutHostAccess.DENIED, afterRoleLoss.hostAccess)
        assertTrue(afterRoleLoss.hostEntries().isEmpty())
        assertTrue(afterRoleLoss.entries.single() is ShortcutSearchEntry.LocalSettings)

        platform.host = true
        platform.onQuery = {}
        val snapshot = source.load(setOf(42))
        val entry = snapshot.hostEntries().single()
        platform.host = false
        assertFalse(source.isCurrent(snapshot))
        assertFalse(source.launch(entry))
        assertNull(source.icon(entry, 160))
        assertEquals(0, platform.startCalls)

        platform.host = true
        val refreshed = source.load(setOf(42))
        val current = refreshed.hostEntries().single()
        for (failure in listOf(ActivityNotFoundException(), SecurityException(), IllegalStateException())) {
            platform.startFailure = failure
            assertFalse(source.launch(current))
        }
        assertEquals(3, platform.startCalls)
        platform.userAvailable = false
        assertFalse(source.launch(current))
        assertFalse(source.isCurrent(refreshed))

        platform.userAvailable = true
        platform.onQuery = { userAvailable = false }
        val unavailable = source.load(setOf(42))
        assertTrue(unavailable.entries.isEmpty())
        assertFalse(source.isCurrent(unavailable))
    }

    @Test
    fun visibleIconFallsBackToGenuinePublisherArtwork() = runBlocking {
        val artwork = ColorDrawable(Color.RED)
        val platform = FakePlatform().apply {
            candidates = listOf(candidate("alpha", "id", "Real action"))
            shortcutDrawable = null
            publisherDrawable = artwork
        }
        val source = ShortcutSearchSource(context, platform)
        val entry = source.load(setOf(42)).hostEntries().single()
        val queryCalls = platform.queryCalls

        assertTrue(source.icon(entry, 160) === artwork)
        assertEquals(queryCalls, platform.queryCalls)
    }

    @Test
    fun invalidationRejectsOldLoadsAndVisibleRowIcons() = runBlocking {
        val platform = FakePlatform().apply { candidates = listOf(candidate("alpha", "id", "Real action")) }
        val source = ShortcutSearchSource(context, platform)
        val original = source.load(setOf(42))
        val entry = original.hostEntries().single()
        val iconStarted = CountDownLatch(1)
        val releaseIcon = CountDownLatch(1)
        platform.onIcon = {
            iconStarted.countDown()
            check(releaseIcon.await(5, TimeUnit.SECONDS))
        }
        val pendingIcon = async(start = CoroutineStart.UNDISPATCHED) { source.icon(entry, 160) }
        try {
            assertTrue(iconStarted.await(5, TimeUnit.SECONDS))
            source.invalidate()
        } finally {
            releaseIcon.countDown()
        }
        assertNull(pendingIcon.await())
        assertFalse(source.isCurrent(original))
        assertFalse(source.launch(entry))

        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        platform.onQuery = {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        val pending = async(start = CoroutineStart.UNDISPATCHED) { source.load(setOf(42)) }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            source.invalidate()
        } finally {
            release.countDown()
        }
        val stale = pending.await()
        assertTrue(stale.entries.isEmpty())
        assertEquals(ShortcutHostAccess.UNAVAILABLE, stale.hostAccess)
        assertFalse(source.isCurrent(stale))
    }

    @Test
    fun eligibilityIsCopiedBeforeTheBackgroundQuery() = runBlocking {
        val platform = FakePlatform().apply { candidates = listOf(candidate("alpha", "id", "Real action")) }
        val source = ShortcutSearchSource(context, platform)
        val eligible = mutableSetOf(42L)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        platform.onQuery = {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        val pending = async(start = CoroutineStart.UNDISPATCHED) { source.load(eligible) }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            eligible.clear()
            eligible.add(77)
        } finally {
            release.countDown()
        }
        val snapshot = pending.await()
        assertEquals(listOf(ShortcutSearchKey(42, "alpha", "id")), snapshot.hostEntries().map { it.key })
        source.invalidate()
        assertFalse(source.isCurrent(snapshot))
    }

    private fun ShortcutSearchSnapshot.hostEntries(): List<ShortcutSearchEntry.AndroidShortcut> =
        entries.filterIsInstance<ShortcutSearchEntry.AndroidShortcut>()

    private class FakePlatform : ShortcutSearchPlatform {
        var serial: Long? = 42
        @Volatile var userAvailable = true
        @Volatile var queryUser = true
        @Volatile var host: Boolean? = true
        var candidates: List<ShortcutSearchCandidate> = emptyList()
        var queryFailure: RuntimeException? = null
        var startFailure: RuntimeException? = null
        var onQuery: FakePlatform.() -> Unit = {}
        var onIcon: FakePlatform.() -> Unit = {}
        var shortcutDrawable: Drawable? = ColorDrawable(Color.BLUE)
        var publisherDrawable: Drawable? = null
        var queryCalls = 0
        var queryFlags = 0
        var queryOnMain = false
        var startCalls = 0
        val publisherLabels = mutableMapOf<String, String>()
        val publisherLookups = mutableListOf<String>()

        override fun currentUserSerial(): Long? = serial
        override fun isCurrentUserAvailable(): Boolean = userAvailable
        override fun canQueryCurrentUser(): Boolean = queryUser
        override fun hasHostPermission(): Boolean? = host
        override fun query(userSerial: Long, flags: Int): List<ShortcutSearchCandidate> {
            queryCalls++
            queryFlags = flags
            queryOnMain = Looper.myLooper() == Looper.getMainLooper()
            onQuery()
            queryFailure?.let { throw it }
            return candidates
        }
        override fun publisherLabel(packageName: String): String? {
            publisherLookups += packageName
            return publisherLabels[packageName]
        }
        override fun shortcutIcon(candidate: ShortcutSearchCandidate, density: Int): Drawable? {
            onIcon()
            return shortcutDrawable
        }
        override fun publisherIcon(packageName: String): Drawable? = publisherDrawable
        override fun startShortcut(key: ShortcutSearchKey): Boolean {
            startCalls++
            startFailure?.let { throw it }
            return true
        }
    }

    private companion object {
        const val DYNAMIC = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
        const val MANIFEST = LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
        const val PINNED = LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED

        fun candidate(
            packageName: String,
            id: String,
            label: String?,
            serial: Long = 42,
            longLabel: String? = null,
            activity: ComponentName? = null,
            enabled: Boolean = true,
            flags: Int = DYNAMIC,
        ) = ShortcutSearchCandidate(ShortcutSearchKey(serial, packageName, id), label, longLabel, activity, enabled, flags)
    }
}
