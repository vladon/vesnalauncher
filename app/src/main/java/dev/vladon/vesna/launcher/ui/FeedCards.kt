package dev.vladon.vesna.launcher.ui

import android.content.SharedPreferences
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.search.searchKey
import dev.vladon.vesna.launcher.settings.ThemeTimeSource
import dev.vladon.vesna.launcher.settings.isInDailyInterval
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.util.Collections
import java.util.WeakHashMap

internal fun currentCardTime() = ThemeTimeSource.nowZoned()

internal data class FeedCardHours(
    val start: Int,
    val end: Int,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet()
) {
    init {
        require(isValid(start, end))
    }

    operator fun contains(minute: Int): Boolean = isInDailyInterval(minute, start, end)

    fun contains(day: DayOfWeek, minute: Int): Boolean {
        val startDay = if (minute < start) day.minus(1) else day
        return startDay in days && contains(minute)
    }

    companion object {
        fun fromMinutes(start: Int, end: Int, days: Set<DayOfWeek> = DayOfWeek.entries.toSet()): FeedCardHours? =
            if (isValid(start, end)) FeedCardHours(start, end, days) else null

        fun startingNow(now: ZonedDateTime): FeedCardHours {
            val start = now.toLocalTime().toSecondOfDay() / 60
            return FeedCardHours(start, (start + 60) % 1440, setOf(now.dayOfWeek))
        }

        private fun isValid(start: Int, end: Int): Boolean =
            start in 0..1439 && end in 0..1439 && start != end
    }
}

internal data class FeedCard(
    val name: String,
    val actions: List<AppKey>,
    val featured: AppKey? = null,
    val hours: FeedCardHours? = null,
    val conditions: FeedCardConditions = FeedCardConditions(),
    val widget: FeedCardWidget? = null
) {
    private val nameKey = searchKey(name)

    fun visibleAt(now: ZonedDateTime, state: FeedCardConnectionState = FeedCardConnectionState()) =
        hours?.contains(now.dayOfWeek, now.toLocalTime().toSecondOfDay() / 60) != false && conditions.matches(state)

    fun matches(normalizedQuery: String): Boolean = nameKey.contains(normalizedQuery)

    fun visibleForQuery(normalizedQuery: String, now: ZonedDateTime, state: FeedCardConnectionState = FeedCardConnectionState()): Boolean =
        matches(normalizedQuery) && (normalizedQuery.isNotEmpty() || visibleAt(now, state))

    companion object {
        const val MAX_ACTIONS = 6
    }
}

internal class FeedCards(private val preferences: SharedPreferences) {
    fun load(): List<FeedCard> = synchronized(preferences) {
        saveStates[preferences]?.pending?.previousCards ?: readCards(preferences.getString("cards", null) ?: "[]")
    }

    fun save(cards: List<FeedCard>): Boolean = synchronized(preferences) {
        if (!recoverFailedSave()) return@synchronized false
        val previous = preferences.getString("cards", null)
        val previousCards = readCards(previous ?: "[]")
        val encoded = writeCards(cards)
        // A failed commit may still alter memory or reach disk.
        val state = saveStates[preferences] ?: SaveState().also { saveStates[preferences] = it }
        state.pending = FailedSave(previous, previousCards, encoded)
        val saved = try {
            preferences.edit().putString("cards", encoded).commit()
        } catch (failure: Throwable) {
            try {
                recoverFailedSave()
            } catch (rollbackFailure: Throwable) {
                if (failure !== rollbackFailure) failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
        if (saved) {
            state.pending = null
            if (state.uncertainCards.isEmpty()) saveStates.remove(preferences)
        } else {
            recoverFailedSave()
        }
        saved
    }

    fun recoveryCards(): List<FeedCard> = synchronized(preferences) {
        val state = saveStates[preferences] ?: return@synchronized emptyList()
        val pending = state.pending
        if (pending == null || pending.retained) state.uncertainCards.toList()
        else state.uncertainCards + pending.previousCards + readCards(pending.attempted)
    }

    fun recoverFailedSave(): Boolean = synchronized(preferences) {
        val state = saveStates[preferences] ?: return@synchronized true
        val failed = state.pending ?: return@synchronized true
        val restored = try {
            val editor = preferences.edit()
            if (failed.previous == null) editor.remove("cards") else editor.putString("cards", failed.previous)
            editor.commit()
        } catch (failure: Throwable) {
            retainUncertain(state, failed)
            throw failure
        }
        if (!restored) {
            retainUncertain(state, failed)
            return@synchronized false
        }
        state.pending = null
        if (state.uncertainCards.isEmpty()) saveStates.remove(preferences)
        true
    }

    private fun retainUncertain(state: SaveState, failed: FailedSave) {
        if (failed.retained) return
        // Both pin sets stay protected until process restart, even if rollback later succeeds.
        state.uncertainCards.addAll(failed.previousCards)
        state.uncertainCards.addAll(readCards(failed.attempted))
        failed.retained = true
    }

    fun recordLaunch(key: AppKey) {
        if (key.shortcutId != null || key.legacyId != null) return
        val usage = JSONArray(preferences.getString("usage", "[]") ?: "[]")
        val entry = (0 until usage.length())
            .map { usage.getJSONObject(it) }
            .firstOrNull { readKey(it) == key }
            ?: writeKey(key).also { usage.put(it) }
        entry.put("count", entry.optLong("count", 0L) + 1L)
        val sequence = preferences.getLong("usage_sequence", 0L) + 1L
        entry.put("last", sequence)
        preferences.edit().putString("usage", usage.toString()).putLong("usage_sequence", sequence).apply()
    }

    fun usageSnapshot(): Map<AppKey, SearchUsage> {
        val usage = JSONArray(preferences.getString("usage", "[]") ?: "[]")
        return buildMap {
            for (index in 0 until usage.length()) {
                val entry = usage.getJSONObject(index)
                put(readKey(entry), SearchUsage(entry.optLong("count", 0L), entry.optLong("last", 0L)))
            }
        }
    }

    fun dismissedFrequentApps(): Set<AppKey> = synchronized(preferences) {
        val dismissed = JSONArray(preferences.getString(DRAWER_FREQUENT_APP_DISMISSED, "[]") ?: "[]")
        buildSet {
            for (index in 0 until dismissed.length()) {
                add(readKey(dismissed.getJSONObject(index)))
            }
        }
    }

    fun setFrequentAppDismissed(key: AppKey, dismissed: Boolean) = synchronized(preferences) {
        val keys = dismissedFrequentApps().toMutableSet()
        if (dismissed) keys.add(key) else keys.remove(key)
        val array = JSONArray()
        keys.forEach { array.put(writeKey(it)) }
        preferences.edit().putString(DRAWER_FREQUENT_APP_DISMISSED, array.toString()).apply()
    }

    fun frequentApps(apps: Map<AppKey, LauncherApp>, hidden: Set<AppKey>): List<LauncherApp> =
        usageSnapshot().entries
            .filter { (key, _) -> key !in hidden && key in apps }
            .sortedWith(compareByDescending<Map.Entry<AppKey, SearchUsage>> { it.value.count }.thenByDescending { it.value.last })
            .take(6)
            .mapNotNull { apps[it.key] }

    fun frequentFeedApps(apps: Map<AppKey, LauncherApp>, hidden: Set<AppKey>, limit: Int): List<LauncherApp> =
        usageSnapshot().entries
            .filter { (key, usage) ->
                usage.count > 0 && key in apps && key !in hidden && key.shortcutId == null && key.legacyId == null
            }
            .sortedWith(compareByDescending<Map.Entry<AppKey, SearchUsage>> { it.value.count }.thenByDescending { it.value.last })
            .take(limit)
            .mapNotNull { apps[it.key] }

    private data class FailedSave(
        val previous: String?,
        val previousCards: List<FeedCard>,
        val attempted: String,
        var retained: Boolean = false
    )

    private class SaveState {
        var pending: FailedSave? = null
        val uncertainCards = mutableListOf<FeedCard>()
    }

    companion object {
        private const val DRAWER_FREQUENT_APP_DISMISSED = "drawer_frequent_app_dismissed"

        private val saveStates = Collections.synchronizedMap(WeakHashMap<SharedPreferences, SaveState>())

        fun readCards(value: String): List<FeedCard> {
            val cards = JSONArray(value)
            return List(cards.length()) { index ->
                val card = cards.getJSONObject(index)
                val actions = card.getJSONArray("actions")
                val hours = card.optJSONObject("hours")?.let {
                    val start = it.opt("start") as? Int ?: return@let null
                    val end = it.opt("end") as? Int ?: return@let null
                    val days = if (!it.has("days")) DayOfWeek.entries.toSet() else {
                        val dayArray = it.optJSONArray("days") ?: return@let null
                        buildSet {
                            for (dayIndex in 0 until dayArray.length()) {
                                val dayNumber = dayArray.opt(dayIndex) as? Int ?: return@let null
                                if (dayNumber !in 1..7) return@let null
                                add(DayOfWeek.of(dayNumber))
                            }
                        }
                    }
                    FeedCardHours.fromMinutes(start, end, days)
                }
                val conditions = card.optJSONObject("conditions")?.let {
                    FeedCardConditions(
                        wifiConnected = it.optBoolean("wifiConnected", false),
                        bluetoothConnected = it.optBoolean("bluetoothConnected", false)
                    )
                } ?: FeedCardConditions()
                val widget = card.optJSONObject("widget")?.let {
                    val id = it.opt("id") as? Int ?: return@let null
                    val providerPackage = it.optString("package", "")
                    val providerClass = it.optString("class", "")
                    val userSerial = it.opt("user") as? Long ?: (it.opt("user") as? Int)?.toLong()
                        ?: return@let null
                    if (id <= 0 || providerPackage.isBlank() || providerClass.isBlank() || userSerial < 0) null
                    else FeedCardWidget(id, providerPackage, providerClass, userSerial)
                }
                FeedCard(
                    name = card.getString("name"),
                    actions = List(actions.length()) { readKey(actions.getJSONObject(it)) },
                    featured = card.optJSONObject("featured")?.let { readKey(it) },
                    hours = hours,
                    conditions = conditions,
                    widget = widget
                )
            }
        }

        fun writeCards(cards: List<FeedCard>): String {
            val array = JSONArray()
            for (card in cards) {
                val actions = JSONArray()
                for (key in card.actions) actions.put(writeKey(key))
                array.put(
                    JSONObject().put("name", card.name).put("actions", actions).apply {
                        card.featured?.let { put("featured", writeKey(it)) }
                        card.widget?.let {
                            put("widget", JSONObject()
                                .put("id", it.appWidgetId)
                                .put("package", it.providerPackage)
                                .put("class", it.providerClass)
                                .put("user", it.userSerial))
                        }
                        if (!card.conditions.isEmpty) {
                            put("conditions", JSONObject()
                                .put("wifiConnected", card.conditions.wifiConnected)
                                .put("bluetoothConnected", card.conditions.bluetoothConnected))
                        }
                        card.hours?.let {
                            val hours = JSONObject().put("start", it.start).put("end", it.end)
                            if (it.days != DayOfWeek.entries.toSet()) {
                                hours.put("days", JSONArray().apply {
                                    it.days.sortedBy(DayOfWeek::getValue).forEach { day -> put(day.value) }
                                })
                            }
                            put("hours", hours)
                        }
                    }
                )
            }
            return array.toString()
        }

        private fun readKey(json: JSONObject): AppKey = AppKey(
            json.getString("package"), json.getString("class"), json.getLong("user"),
            if (json.isNull("shortcut")) null else json.getString("shortcut")
        )

        private fun writeKey(key: AppKey): JSONObject =
            JSONObject().put("package", key.packageName).put("class", key.className)
                .put("user", key.userSerial).apply {
                    key.shortcutId?.let { put("shortcut", it) }
                }
    }
}
