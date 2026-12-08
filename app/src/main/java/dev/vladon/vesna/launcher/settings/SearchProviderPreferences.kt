package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import dev.vladon.vesna.launcher.R
import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class SearchProviderSetting(
    val id: String,
    val enabled: Boolean = true,
    val name: String? = null,
    val template: String? = null,
) {
    val isCustom: Boolean get() = name != null && template != null
}

internal val defaultSearchProviders = listOf(
    SearchProviderSetting("web"),
    SearchProviderSetting("store"),
    SearchProviderSetting("wikipedia"),
    SearchProviderSetting("maps"),
    SearchProviderSetting("videos"),
    SearchProviderSetting("google_web", enabled = false),
    SearchProviderSetting("duckduckgo", enabled = false),
    SearchProviderSetting("youtube_music", enabled = false),
)

internal fun searchProviderLabel(id: String): Int = when (id) {
    "web" -> R.string.search_provider_web
    "store" -> R.string.search_provider_store
    "wikipedia" -> R.string.search_provider_wikipedia
    "maps" -> R.string.search_provider_maps
    "videos" -> R.string.search_provider_videos
    "google_web" -> R.string.search_provider_google_web
    "duckduckgo" -> R.string.search_provider_duckduckgo
    "youtube_music" -> R.string.search_provider_youtube_music
    else -> 0
}

internal fun searchProviderIcon(id: String): Int = when (id) {
    "web", "google_web" -> R.drawable.ic_search_provider_google
    "store" -> R.drawable.ic_search_provider_store
    "wikipedia" -> R.drawable.ic_search_provider_wikipedia
    "maps" -> R.drawable.ic_search_provider_maps
    "videos" -> R.drawable.ic_search_provider_video
    "duckduckgo" -> R.drawable.ic_search_provider_duck
    "youtube_music" -> R.drawable.ic_search_provider_music
    else -> 0
}

private val encodedControl = Regex("%(?:0[0-9a-f]|1[0-9a-f]|7f)", RegexOption.IGNORE_CASE)

/** The query may affect the path, query or fragment, never the destination authority. */
internal fun validSearchProviderTemplate(template: String): Boolean {
    val placeholder = template.indexOf("%s")
    if (placeholder < 0 || template.any { it.isWhitespace() || it.isISOControl() || it == '\\' } ||
        encodedControl.containsMatchIn(template)
    ) return false
    val uri = try {
        URI(template.replace("%s", "vesna-query"))
    } catch (_: URISyntaxException) {
        return false
    }
    if ((!uri.scheme.equals("http", ignoreCase = true) && !uri.scheme.equals("https", ignoreCase = true)) ||
        uri.isOpaque || uri.host.isNullOrBlank() || uri.rawUserInfo != null ||
        uri.port !in -1..65535 || uri.rawAuthority.isNullOrEmpty() || uri.rawAuthority.endsWith(':')
    ) return false
    val start = template.indexOf("://") + 3
    val authorityEnd = template.indexOfAny(charArrayOf('/', '?', '#'), start).let { if (it < 0) template.length else it }
    return start >= 3 && placeholder >= authorityEnd
}

internal fun encodeSearchProviderQuery(query: String): String = URLEncoder.encode(query, "UTF-8").replace("+", "%20").replace("*", "%2A")

internal fun validSearchProviderName(name: String): Boolean =
    name.isNotBlank() && name == name.trim() && name.none { it.isISOControl() }

internal fun searchProviderConflict(
    providers: List<SearchProviderSetting>,
    id: String?,
    name: String,
    template: String,
): Boolean = providers.any {
    it.id != id && it.isCustom && (it.name?.lowercase(Locale.ROOT) == name.lowercase(Locale.ROOT) || it.template == template)
}

internal class SearchProviderPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("vesna_search_providers", Context.MODE_PRIVATE)

    val token: String? get() = prefs.getString(KEY, null)

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun load(): List<SearchProviderSetting> {
        val saved = token ?: return defaultSearchProviders
        val values = try { JSONArray(saved) } catch (_: JSONException) { return defaultSearchProviders }
        val result = mutableListOf<SearchProviderSetting>()
        val ids = mutableSetOf<String>()
        val names = mutableSetOf<String>()
        val templates = mutableSetOf<String>()
        for (index in 0 until values.length()) {
            val item = values.optJSONObject(index) ?: continue
            val id = item.optString("id")
            val enabled = item.opt("enabled") as? Boolean ?: continue
            if (id in ids) continue
            val builtin = defaultSearchProviders.firstOrNull { it.id == id }
            if (builtin != null) {
                result.add(builtin.copy(enabled = enabled))
                ids.add(id)
                continue
            }
            if (!id.startsWith("custom:")) continue
            val uuid = id.removePrefix("custom:")
            try {
                if (UUID.fromString(uuid).toString() != uuid) continue
            } catch (_: IllegalArgumentException) {
                continue
            }
            val name = item.optString("name")
            val template = item.optString("template")
            val nameKey = name.lowercase(Locale.ROOT)
            if (!validSearchProviderName(name) || !validSearchProviderTemplate(template) ||
                nameKey in names || template in templates
            ) continue
            result.add(SearchProviderSetting(id, enabled, name, template))
            ids.add(id)
            names.add(nameKey)
            templates.add(template)
        }
        for ((index, builtin) in defaultSearchProviders.withIndex()) {
            if (builtin.id in ids) continue
            val successor = defaultSearchProviders.drop(index + 1).firstOrNull { it.id in ids }
            val position = successor?.let { next -> result.indexOfFirst { it.id == next.id } } ?: result.size
            result.add(position, builtin)
            ids.add(builtin.id)
        }
        return result
    }

    fun save(providers: List<SearchProviderSetting>) {
        val values = JSONArray()
        providers.forEach { provider ->
            values.put(JSONObject().apply {
                put("id", provider.id)
                put("enabled", provider.enabled)
                if (provider.isCustom) {
                    put("name", provider.name)
                    put("template", provider.template)
                }
            })
        }
        prefs.edit().putString(KEY, values.toString()).apply()
    }

    companion object {
        private const val KEY = "providers"
        fun newId(): String = "custom:${UUID.randomUUID()}"
    }
}
