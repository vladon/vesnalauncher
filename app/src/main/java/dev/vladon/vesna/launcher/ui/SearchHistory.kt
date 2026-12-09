package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.platform.SearchPackageTimes
import dev.vladon.vesna.launcher.platform.knownSearchTime

internal data class SearchUsage(val count: Long, val last: Long)

internal data class SearchHistoryRankings(
    val frequent: List<LauncherApp>,
    val recent: List<LauncherApp>,
    val newUpdated: List<LauncherApp>,
)

private val appKeyOrder = compareBy<LauncherApp>(
    { it.key.packageName }, { it.key.className }, { it.key.userSerial },
)

private fun SearchPackageTimes.latestKnownTime(): Long =
    maxOf(firstInstalled.knownSearchTime() ?: 0L, lastUpdated.knownSearchTime() ?: 0L)

/** Ranks only the current, visible catalogue and its recorded Vesna launches. */
internal fun rankSearchHistory(
    apps: Collection<LauncherApp>,
    hidden: Set<AppKey>,
    eligibleSerials: Set<Long>,
    usage: Map<AppKey, SearchUsage>,
    times: Map<AppKey, SearchPackageTimes>,
): SearchHistoryRankings {
    val eligible = apps.filter { app ->
        app.key.userSerial in eligibleSerials && app.key !in hidden && app.key.shortcutId == null
    }
    val launched = eligible.filter { (usage[it.key]?.count ?: 0L) > 0L }
    val frequent = launched.sortedWith(
        compareByDescending<LauncherApp> { usage.getValue(it.key).count }
            .thenByDescending { usage.getValue(it.key).last }
            .then(appKeyOrder),
    )
    val recent = launched.filter { usage.getValue(it.key).last > 0L }.sortedWith(
        compareByDescending<LauncherApp> { usage.getValue(it.key).last }.then(appKeyOrder),
    )
    val newUpdated = eligible.filter { (times[it.key]?.latestKnownTime() ?: 0L) > 0L }.sortedWith(
        compareByDescending<LauncherApp> { times.getValue(it.key).latestKnownTime() }.then(appKeyOrder),
    )
    return SearchHistoryRankings(frequent, recent, newUpdated)
}
