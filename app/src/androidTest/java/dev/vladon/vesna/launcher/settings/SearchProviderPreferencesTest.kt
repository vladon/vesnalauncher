package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchProviderPreferencesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "search-providers-${UUID.randomUUID()}"
    private val isolated = object : ContextWrapper(context) {
        override fun getSharedPreferences(name: String, mode: Int) =
            baseContext.getSharedPreferences(if (name == "vesna_search_providers") this@SearchProviderPreferencesTest.name else name, mode)
    }

    @After
    fun cleanup() { context.deleteSharedPreferences(name) }

    @Test
    fun preservesDefaultOrderDisabledStateAndCustomIdentity() {
        val store = SearchProviderPreferences(isolated)
        val defaults = store.load()
        assertEquals(listOf("web", "store", "wikipedia", "maps", "videos", "google_web", "duckduckgo", "youtube_music"), defaults.map { it.id })
        assertTrue(defaults.take(5).all { it.enabled })
        assertTrue(defaults.drop(5).all { !it.enabled })
        val custom = SearchProviderSetting(SearchProviderPreferences.newId(), name = "Books", template = "https://example.com/?q=%s")
        val template = requireNotNull(custom.template)
        val saved = listOf(custom, defaultSearchProviders.first { it.id == "maps" }.copy(enabled = false)) +
            defaultSearchProviders.filterNot { it.id == "maps" }
        store.save(saved)
        assertEquals(saved, SearchProviderPreferences(isolated).load())
        assertTrue(searchProviderConflict(saved, null, "books", "https://another.example/?q=%s"))
        assertTrue(searchProviderConflict(saved, null, "Other", template))
        assertFalse(searchProviderConflict(saved, custom.id, "Books", template))
    }

    @Test
    fun discardsInvalidDuplicatesAndRestoresMissingBuiltins() {
        val customId = SearchProviderPreferences.newId()
        val values = JSONArray()
            .put(JSONObject().put("id", "maps").put("enabled", false))
            .put(JSONObject().put("id", customId).put("enabled", true).put("name", "Books").put("template", "https://example.com/?q=%s"))
            .put(JSONObject().put("id", customId).put("enabled", true).put("name", "Repeated").put("template", "https://other.example/?q=%s"))
            .put(JSONObject().put("id", SearchProviderPreferences.newId()).put("enabled", true).put("name", "books").put("template", "https://other.example/?q=%s"))
            .put(JSONObject().put("id", SearchProviderPreferences.newId()).put("enabled", true).put("name", "Unsafe").put("template", "https://user@example.com/?q=%s"))
        isolated.getSharedPreferences("vesna_search_providers", Context.MODE_PRIVATE).edit().putString("providers", values.toString()).commit()
        val loaded = SearchProviderPreferences(isolated).load()
        assertEquals(listOf("web", "store", "wikipedia", "maps", customId, "videos", "google_web", "duckduckgo", "youtube_music"), loaded.map { it.id })
        assertFalse(loaded.first { it.id == "maps" }.enabled)
    }

    @Test
    fun migratesLegacyProvidersWithoutRewritingOrLosingOrderAndState() {
        val customId = SearchProviderPreferences.newId()
        val template = "https://example.com/?q=%s"
        val legacy = JSONArray()
            .put(JSONObject().put("id", "videos").put("enabled", false))
            .put(JSONObject().put("id", customId).put("enabled", false).put("name", "Books").put("template", template))
            .put(JSONObject().put("id", "maps").put("enabled", false))
            .put(JSONObject().put("id", "web").put("enabled", true))
            .put(JSONObject().put("id", "store").put("enabled", true))
        val serialized = legacy.toString()
        val preferences = isolated.getSharedPreferences("vesna_search_providers", Context.MODE_PRIVATE)
        preferences.edit().putString("providers", serialized).commit()

        val store = SearchProviderPreferences(isolated)
        val migrated = store.load()
        val legacyIds = listOf("videos", customId, "maps", "web", "store")
        assertEquals(legacyIds, migrated.map { it.id }.filter { it in legacyIds })
        assertFalse(migrated.first { it.id == "videos" }.enabled)
        assertFalse(migrated.first { it.id == "maps" }.enabled)
        assertTrue(migrated.first { it.id == "web" }.enabled)
        assertTrue(migrated.first { it.id == "store" }.enabled)
        val custom = migrated.first { it.id == customId }
        assertFalse(custom.enabled)
        assertEquals("Books", custom.name)
        assertEquals(template, custom.template)
        assertTrue(migrated.first { it.id == "wikipedia" }.enabled)
        listOf("google_web", "duckduckgo", "youtube_music").forEach { id ->
            assertFalse(migrated.first { it.id == id }.enabled)
        }
        assertEquals(serialized, preferences.getString("providers", null))
        store.save(migrated)
        assertEquals(migrated, SearchProviderPreferences(isolated).load())
    }
}
