package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.os.Process
import android.os.UserManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.platform.ShortcutSearchKey
import dev.vladon.vesna.launcher.settings.FeedPreferences
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedPreferencesHistoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun feedOptionsPersistIndependentlyAndClampRowCounts() {
        val name = "feed-options-${UUID.randomUUID()}"
        val shared = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val options = FeedPreferences(shared)
            assertTrue(options.showBeforeFirstPage)
            assertFalse(options.edgeSwipe)
            assertTrue(options.showFrequentApps)
            assertTrue(options.showFrequentShortcuts)
            assertFalse(options.showKeyboardOnOpen)
            assertEquals(1, options.frequentAppRows)
            assertEquals(1, options.suggestedShortcutRows)
            options.showBeforeFirstPage = false
            options.edgeSwipe = true
            options.showFrequentApps = false
            options.showFrequentShortcuts = false
            options.showKeyboardOnOpen = true
            options.frequentAppRows = 9
            options.suggestedShortcutRows = 0
            val reopened = FeedPreferences(shared)
            assertFalse(reopened.showBeforeFirstPage)
            assertTrue(reopened.edgeSwipe)
            assertFalse(reopened.showFrequentApps)
            assertFalse(reopened.showFrequentShortcuts)
            assertTrue(reopened.showKeyboardOnOpen)
            assertEquals(3, reopened.frequentAppRows)
            assertEquals(1, reopened.suggestedShortcutRows)
            shared.edit().putInt(FeedPreferences.FREQUENT_APP_ROWS, -1)
                .putInt(FeedPreferences.SUGGESTED_SHORTCUT_ROWS, 8).commit()
            assertEquals(1, reopened.frequentAppRows)
            assertEquals(3, reopened.suggestedShortcutRows)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun shortcutUsageIsPrivateSeparateAndSurvivesReopening() {
        val directory = File(context.noBackupFilesDir, "feed-history-test-${UUID.randomUUID()}")
        assertTrue(directory.mkdirs())
        val isolated = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File = directory
        }
        val first = ShortcutSearchKey(10, "fixture.publisher", "first")
        val otherProfile = first.copy(userSerial = 20)
        try {
            val history = FeedShortcutHistory(isolated)
            history.recordSuccessfulLaunch(first)
            history.recordSuccessfulLaunch(AppKey(first.packageName, "Main", first.userSerial, first.shortcutId))
            history.recordSuccessfulLaunch(otherProfile)
            history.recordSuccessfulLaunch(AppKey("fixture.app", "Main", 10))
            history.recordSuccessfulLaunch(AppKey(first.packageName, "Main", first.userSerial, first.shortcutId, legacyId = "legacy"))
            val after = runBlocking { FeedShortcutHistory(isolated).usageSnapshot() }
            assertEquals(mapOf(first to SearchUsage(2, 2), otherProfile to SearchUsage(1, 3)), after)
            val file = File(directory, "feed_shortcut_history.json")
            assertTrue(file.isFile)
            val text = file.readText()
            assertFalse(text.contains("label"))
            assertFalse(text.contains("intent"))
            assertFalse(text.contains("icon"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun oversizedHistoryIsAtomicallyPrunedByRecencyAndRetainsNewLaunches() {
        val directory = File(context.noBackupFilesDir, "feed-history-prune-${UUID.randomUUID()}")
        assertTrue(directory.mkdirs())
        try {
            val file = File(directory, "history.json")
            val total = FeedShortcutHistory.MAX_ENTRIES + 20
            val entries = JSONArray()
            repeat(total) { index ->
                entries.put(JSONObject().apply {
                    put("package", "fixture.publisher")
                    put("id", "shortcut-$index")
                    put("user", 10)
                    put("count", 1)
                    put("last", index + 1)
                })
            }
            file.writeText(JSONObject().put("sequence", total).put("entries", entries).toString())
            val oldestRetained = total - FeedShortcutHistory.MAX_ENTRIES
            fun key(index: Int) = ShortcutSearchKey(10, "fixture.publisher", "shortcut-$index")
            val pruned = key(0)
            val nextLeastRecent = key(oldestRetained)
            val newest = key(total - 1)

            val snapshot = runBlocking { FeedShortcutHistory(file).usageSnapshot() }
            assertEquals(FeedShortcutHistory.MAX_ENTRIES, snapshot.size)
            assertFalse(snapshot.containsKey(pruned))
            assertTrue(snapshot.containsKey(newest))
            assertEquals(FeedShortcutHistory.MAX_ENTRIES, JSONObject(file.readText()).getJSONArray("entries").length())

            FeedShortcutHistory(file).recordSuccessfulLaunch(pruned)
            val reopened = runBlocking { FeedShortcutHistory(file).usageSnapshot() }
            assertEquals(FeedShortcutHistory.MAX_ENTRIES, reopened.size)
            assertTrue(reopened.containsKey(pruned))
            assertFalse(reopened.containsKey(nextLeastRecent))
            assertTrue(reopened.containsKey(newest))
            assertEquals(FeedShortcutHistory.MAX_ENTRIES, JSONObject(file.readText()).getJSONArray("entries").length())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun missingWorkspaceAndDockShortcutsAreNotRecorded() {
        val serial = context.getSystemService(UserManager::class.java)
            .getSerialNumberForUser(Process.myUserHandle())
        val shortcutId = "missing-${UUID.randomUUID()}"
        val key = AppKey(context.packageName, "Missing", serial, shortcutId)
        val usageKey = ShortcutSearchKey(serial, context.packageName, shortcutId)
        val history = FeedShortcutHistory(context)
        assertFalse(runBlocking { history.usageSnapshot() }.containsKey(usageKey))
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val app = LauncherApp(key, "Missing")
                requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).onAppClick)(app)
                requireNotNull(activity.findViewById<DockView>(R.id.dock).onAppClick)(app)
            }
        }
        assertFalse(runBlocking { history.usageSnapshot() }.containsKey(usageKey))
    }

    @Test
    fun feedRankingExcludesUnlaunchedHiddenAndMissingWithoutChangingDrawerLimit() {
        val name = "feed-app-usage-${UUID.randomUUID()}"
        val shared = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val store = FeedCards(shared)
            val apps = (1..18).map { LauncherApp(AppKey("fixture.app$it", "Main", 10), "App $it") }
            apps.forEach { store.recordLaunch(it.key) }
            val hidden = apps[16].key
            val current = apps.dropLast(1).associateBy { it.key }
            assertEquals(apps.dropLast(2).takeLast(15).reversed(), store.frequentFeedApps(current, setOf(hidden), 15))
            assertEquals(apps.takeLast(6).reversed(), store.frequentApps(apps.associateBy { it.key }, emptySet()))
            shared.edit().putString("usage", """[{"package":"fixture.zero","class":"Main","user":10,"count":0,"last":1}]""").commit()
            val zero = LauncherApp(AppKey("fixture.zero", "Main", 10), "Unlaunched")
            assertTrue(store.frequentFeedApps(mapOf(zero.key to zero), emptySet(), 15).isEmpty())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
