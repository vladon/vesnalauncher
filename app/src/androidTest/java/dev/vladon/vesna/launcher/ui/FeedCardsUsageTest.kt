package dev.vladon.vesna.launcher.ui

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FeedCardsUsageTest {
    @Test
    fun frequentTiesKeepLegacyJsonInsertionOrder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "feed-history-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            preferences.edit().putString(
                "usage",
                """[{"package":"z","class":"Main","user":10,"count":2,"last":6},
                    {"package":"a","class":"Main","user":10,"count":2,"last":6}]""".trimIndent(),
            ).commit()
            val z = AppKey("z", "Main", 10)
            val a = AppKey("a", "Main", 10)
            val zApp = LauncherApp(z, "Z")
            val aApp = LauncherApp(a, "A")

            assertEquals(
                listOf(zApp, aApp),
                FeedCards(preferences).frequentApps(mapOf(a to aApp, z to zApp), emptySet()),
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun legacyJsonAndSequenceSurviveLaunchesAndReopeningWithoutRecordingShortcuts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "feed-history-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            preferences.edit().putString(
                "usage",
                """[{"package":"personal","class":"Main","user":10,"count":2,"last":6},
                    {"package":"work","class":"Main","user":20,"count":5,"last":8},
                    {"package":"legacy","class":"Main","user":10}]""".trimIndent(),
            ).putLong("usage_sequence", 8L).commit()
            val personal = AppKey("personal", "Main", 10)
            val work = AppKey("work", "Main", 20)
            val legacy = AppKey("legacy", "Main", 10)
            val shortcut = personal.copy(shortcutId = "route")
            val store = FeedCards(preferences)
            val before = store.usageSnapshot()
            assertEquals(SearchUsage(2, 6), before[personal])
            assertEquals(SearchUsage(5, 8), before[work])
            assertEquals(SearchUsage(0, 0), before[legacy])

            store.recordLaunch(personal)
            store.recordLaunch(shortcut)
            store.recordLaunch(work)
            val reopened = FeedCards(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            val after = reopened.usageSnapshot()
            assertEquals(SearchUsage(2, 6), before[personal])
            assertEquals(SearchUsage(3, 9), after[personal])
            assertEquals(SearchUsage(6, 10), after[work])
            assertEquals(SearchUsage(0, 0), after[legacy])
            assertFalse(shortcut in after)
            assertEquals(10L, preferences.getLong("usage_sequence", 0L))
            val personalApp = LauncherApp(personal, "Personal")
            val workApp = LauncherApp(work, "Work")
            assertEquals(
                listOf(workApp, personalApp),
                reopened.frequentApps(mapOf(personal to personalApp, work to workApp), emptySet()),
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
