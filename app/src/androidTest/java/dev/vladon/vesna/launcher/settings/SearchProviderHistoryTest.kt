package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchProviderHistoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val suffix = UUID.randomUUID().toString()
    private val historyName = "search-history-$suffix"
    private val launcherName = "search-history-settings-$suffix"
    private val isolated = object : ContextWrapper(context) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int) =
            baseContext.getSharedPreferences(
                when (name) {
                    "vesna_search_history" -> historyName
                    "vesna_launcher" -> launcherName
                    else -> name
                }, mode,
            )
    }

    @After
    fun cleanup() {
        context.deleteSharedPreferences(historyName)
        context.deleteSharedPreferences(launcherName)
    }

    @Test
    fun savedSearchesSurviveRecreationButStayProfileAndProviderScoped() {
        val first = SearchProviderHistory(isolated)
        first.record(12, "web", "  local trail  ")
        first.record(12, "maps", "park")
        first.record(12, "web", "local trail")

        val restarted = SearchProviderHistory(isolated)
        assertEquals(listOf("local trail"), restarted.entries(12, setOf("web")).map { it.query })
        assertTrue(restarted.entries(13, setOf("web", "maps")).isEmpty())
        assertTrue(restarted.entries(12, setOf("store")).isEmpty())
    }

    @Test
    fun deletingProviderOrDisablingHistoryRemovesSavedQueries() {
        val history = SearchProviderHistory(isolated)
        history.record(12, "web", "local trail")
        history.record(12, "maps", "park")
        history.removeProviders(setOf("web"))
        assertEquals(listOf("local trail"), history.entries(12, setOf("web", "maps")).map { it.query })

        LauncherSearchPreferences(isolated).providerHistoryEnabled = false
        assertTrue(SearchProviderHistory(isolated).entries(12, setOf("web", "maps")).isEmpty())
    }
}
