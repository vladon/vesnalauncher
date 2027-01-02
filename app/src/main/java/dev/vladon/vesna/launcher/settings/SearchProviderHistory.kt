package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Process
import android.os.UserManager
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class ProviderSearchShortcut(val providerId: String, val query: String)

internal fun currentSearchProfileSerial(context: Context): Long {
    return try {
        val userManager = context.getSystemService(UserManager::class.java) ?: return -1L
        userManager.getSerialNumberForUser(Process.myUserHandle())
    } catch (_: SecurityException) {
        -1L
    } catch (_: IllegalStateException) {
        -1L
    }
}

/** Recent searches are stored separately so Android backup and device transfer omit them. */
internal class SearchProviderHistory(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("vesna_search_history", Context.MODE_PRIVATE))

    fun entries(profileSerial: Long, providerIds: Set<String>): List<ProviderSearchShortcut> {
        if (profileSerial < 0 || providerIds.isEmpty()) return emptyList()
        return decode().filter { it.first == profileSerial && it.second.providerId in providerIds }.map { it.second }
    }

    fun record(profileSerial: Long, providerId: String, query: String) {
        val clean = query.trim()
        if (profileSerial < 0 || providerId.isBlank() || clean.isEmpty()) return
        val next = decode().filterNot { it.first == profileSerial && it.second.providerId == providerId && it.second.query == clean }
        prefs.edit { putString(ENTRIES, encode(listOf(profileSerial to ProviderSearchShortcut(providerId, clean)) + next).toString()) }
    }

    fun remove(profileSerial: Long, shortcut: ProviderSearchShortcut) {
        prefs.edit { putString(ENTRIES, encode(decode().filterNot { it.first == profileSerial && it.second == shortcut }).toString()) }
    }

    fun removeProviders(keptProviderIds: Set<String>) {
        prefs.edit { putString(ENTRIES, encode(decode().filter { it.second.providerId in keptProviderIds }).toString()) }
    }

    fun clear() = prefs.edit { remove(ENTRIES) }

    private fun decode(): List<Pair<Long, ProviderSearchShortcut>> = try {
        val values = JSONArray(prefs.getString(ENTRIES, "[]"))
        buildList {
            for (index in 0 until values.length()) {
                val value = values.optJSONObject(index) ?: continue
                val serial = value.optLong("profile", -1L)
                val provider = value.optString("provider")
                val query = value.optString("query")
                if (serial >= 0 && provider.isNotBlank() && query.isNotBlank()) {
                    add(serial to ProviderSearchShortcut(provider, query))
                }
            }
        }.distinctBy { it.first to it.second.providerId to it.second.query }.take(MAX_ENTRIES)
    } catch (_: JSONException) {
        emptyList()
    } catch (_: RuntimeException) {
        emptyList()
    }

    private fun encode(values: List<Pair<Long, ProviderSearchShortcut>>) = JSONArray().apply {
        values.take(MAX_ENTRIES).forEach { (profile, shortcut) ->
            put(JSONObject().put("profile", profile).put("provider", shortcut.providerId).put("query", shortcut.query))
        }
    }

    private companion object {
        const val ENTRIES = "entries"
        const val MAX_ENTRIES = 20
    }
}
