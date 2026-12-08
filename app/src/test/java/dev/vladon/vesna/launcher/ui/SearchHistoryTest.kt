package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.platform.SearchPackageTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryTest {
    private fun app(packageName: String, className: String = "Main", serial: Long = 10L) =
        LauncherApp(AppKey(packageName, className, serial), packageName)

    @Test
    fun historiesAreUncappedAndExcludeHiddenInaccessibleShortcutsAndUnrecordedApps() {
        val visible = (1..8).map { app("visible$it") }
        val hidden = app("hidden")
        val inaccessible = app("inaccessible", serial = 30L)
        val shortcut = LauncherApp(visible[0].key.copy(shortcutId = "shortcut"), "Shortcut")
        val unrecorded = app("unrecorded")
        val zeroCount = app("zero-count")
        val usage = visible.mapIndexed { index, entry -> entry.key to SearchUsage(1, index + 1L) }.toMap() + mapOf(
            hidden.key to SearchUsage(100, 100),
            inaccessible.key to SearchUsage(100, 100),
            shortcut.key to SearchUsage(100, 100),
            zeroCount.key to SearchUsage(0, 100),
        )
        val times = mapOf(
            visible[0].key to SearchPackageTimes(1, 2),
            unrecorded.key to SearchPackageTimes(3, null),
            hidden.key to SearchPackageTimes(100, 100),
            inaccessible.key to SearchPackageTimes(100, 100),
            shortcut.key to SearchPackageTimes(100, 100),
        )
        val rankings = rankSearchHistory(
            visible + listOf(hidden, inaccessible, shortcut, unrecorded, zeroCount),
            setOf(hidden.key), setOf(10L, 20L), usage, times,
        )

        assertEquals(visible.reversed(), rankings.frequent)
        assertEquals(visible.reversed(), rankings.recent)
        assertEquals(listOf(unrecorded, visible[0]), rankings.newUpdated)
    }

    @Test
    fun tiesUseStableActivityAndProfileKeysAndNewUpdatedUsesKnownTimes() {
        val personal = app("same", "A", 10L)
        val work = app("same", "A", 20L)
        val secondActivity = app("same", "B", 10L)
        val olderLaunch = app("other")
        val neverLaunched = app("new")
        val unknown = app("unknown")
        val apps = listOf(work, unknown, secondActivity, neverLaunched, olderLaunch, personal)
        val usage = mapOf(
            personal.key to SearchUsage(2, 9), work.key to SearchUsage(2, 9),
            secondActivity.key to SearchUsage(2, 9), olderLaunch.key to SearchUsage(3, 4),
        )
        val times = mapOf(
            personal.key to SearchPackageTimes(1_000, 2_000),
            work.key to SearchPackageTimes(null, 2_000),
            secondActivity.key to SearchPackageTimes(1_000, 2_000),
            olderLaunch.key to SearchPackageTimes(3_000, 100),
            neverLaunched.key to SearchPackageTimes(null, 4_000),
            unknown.key to SearchPackageTimes(0, Long.MAX_VALUE),
        )

        val rankings = rankSearchHistory(apps, emptySet(), setOf(10L, 20L), usage, times)
        assertEquals(listOf(olderLaunch, personal, work, secondActivity), rankings.frequent)
        assertEquals(listOf(personal, work, secondActivity, olderLaunch), rankings.recent)
        assertEquals(listOf(neverLaunched, olderLaunch, personal, work, secondActivity), rankings.newUpdated)
    }

    @Test
    fun unknownSequenceDoesNotInventRecencyAndEmptyHistoryStaysEmpty() {
        val app = app("one")
        val unknownSequence = rankSearchHistory(
            listOf(app), emptySet(), setOf(10L), mapOf(app.key to SearchUsage(4, 0)), emptyMap(),
        )
        assertEquals(listOf(app), unknownSequence.frequent)
        assertTrue(unknownSequence.recent.isEmpty())
        assertTrue(unknownSequence.newUpdated.isEmpty())

        val noHistory = rankSearchHistory(listOf(app), emptySet(), setOf(10L), emptyMap(), emptyMap())
        assertTrue(noHistory.frequent.isEmpty())
        assertTrue(noHistory.recent.isEmpty())
        assertTrue(noHistory.newUpdated.isEmpty())

        val noEligibleSerials = rankSearchHistory(
            listOf(app), emptySet(), emptySet(),
            mapOf(app.key to SearchUsage(1, 1)), mapOf(app.key to SearchPackageTimes(1, 1)),
        )
        assertTrue(noEligibleSerials.frequent.isEmpty())
        assertTrue(noEligibleSerials.recent.isEmpty())
        assertTrue(noEligibleSerials.newUpdated.isEmpty())
    }
}
