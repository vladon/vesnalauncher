package dev.vladon.vesna.launcher.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.settings.SearchProviderPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderSetting
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

class SearchProviderTestActivity : Activity()

@RunWith(AndroidJUnit4::class)
class SearchProviderDispatchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val fixture = "search-provider-dispatch-${UUID.randomUUID()}"

    @After
    fun cleanup() { context.deleteSharedPreferences(fixture) }

    @Test
    fun encodedQueryIsDispatchedOnlyOnTapAndStaleProviderIsRejected() {
        val template = "https://vesna-search.invalid/search?q=%s"
        val setting = SearchProviderSetting(SearchProviderPreferences.newId(), name = "Books", template = template)
        lateinit var icon: View
        lateinit var store: SearchProviderPreferences
        lateinit var component: ComponentName
        lateinit var container: LinearLayout
        lateinit var provider: SearchProvider
        var serial = -1L
        val handed = mutableListOf<Intent>()
        var current = "old"
        var invalidated = 0
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            until {
                var focused = false
                scenario.onActivity { activity -> focused = activity.hasWindowFocus() }
                focused
            }
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        baseContext.getSharedPreferences(if (name == "vesna_search_providers") fixture else name, mode)
                }
                store = SearchProviderPreferences(isolated)
                store.save(listOf(setting))
                provider = resolveSearchProviders(isolated, listOf(setting)).single()
                component = provider.component
                val cache = SearchProviderCache { listOf(provider) }
                serial = isolated.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
                container = LinearLayout(isolated).apply { orientation = LinearLayout.VERTICAL }
                activity.findViewById<ViewGroup>(android.R.id.content).addView(container)
                populateSearchExtras(container, current, external = true, microresultsEnabled = false, textColor = Color.BLACK,
                    providerCache = cache, eligibleSerials = { setOf(serial) }, currentQuery = { current },
                    onProvidersInvalidated = { invalidated++ }, launch = { handed.add(Intent(it)) })
                icon = requireNotNull(findAction(container, "Books"))
                assertTrue(containsText(icon, "Books"))
            }
            until {
                var ready = false
                scenario.onActivity { activity ->
                    ready = icon.isAttachedToWindow && icon.isShown && icon.width > 0 && icon.height > 0 && activity.hasWindowFocus()
                }
                ready
            }
            scenario.onActivity {
                current = "coffee & milk/#?\uD83D\uDE80"
                assertTrue(handed.isEmpty())
                assertTrue(icon.performClick())
                assertEquals(1, handed.size)
                val sent = handed.single()
                assertEquals(component, sent.component)
                assertEquals("vesna-search.invalid", sent.data?.host)
                assertEquals(current, sent.data?.getQueryParameter("q"))
                assertEquals("q=coffee%20%26%20milk%2F%23%3F%F0%9F%9A%80", sent.data?.encodedQuery)
                store.save(listOf(setting.copy(enabled = false)))
                assertTrue(icon.performClick())
                assertEquals(1, handed.size)
                assertEquals(1, invalidated)
            }
            scenario.onActivity {
                store.save(listOf(setting))
                val settingsComponent = ComponentName(context, SettingsActivity::class.java)
                @Suppress("DEPRECATION")
                val info = context.packageManager.getActivityInfo(settingsComponent, 0)
                assertTrue(info.exported && info.enabled && info.applicationInfo.enabled)
                assertNull(info.permission)
                val cache = SearchProviderCache { listOf(provider.copy(component = settingsComponent)) }
                populateSearchExtras(container, current, external = true, microresultsEnabled = false, textColor = Color.BLACK,
                    providerCache = cache, eligibleSerials = { setOf(serial) }, currentQuery = { current },
                    onProvidersInvalidated = { invalidated++ }, launch = { handed.add(Intent(it)) })
                icon = requireNotNull(findAction(container, "Books"))
            }
            until {
                var ready = false
                scenario.onActivity { activity ->
                    ready = icon.isAttachedToWindow && icon.isShown && icon.width > 0 && icon.height > 0 && activity.hasWindowFocus()
                }
                ready
            }
            scenario.onActivity {
                assertTrue(icon.performClick())
                assertEquals(1, handed.size)
                assertEquals(2, invalidated)
            }
        }
    }

    @Test
    fun builtinWebSearchIntentsPreserveQueriesAndDestinations() {
        val query = "coffee & milk/#? café 🚀"
        val providers = listOf(
            Triple("wikipedia", "en.wikipedia.org", "search"),
            Triple("google_web", "www.google.com", "q"),
            Triple("duckduckgo", "duckduckgo.com", "q"),
            Triple("youtube_music", "music.youtube.com", "q"),
            Triple("web", "www.google.com", "q"),
            Triple("store", "play.google.com", "q"),
            Triple("maps", "www.google.com", "query"),
            Triple("videos", "www.youtube.com", "search_query")
        )
        for ((name, host, parameter) in providers) {
            val intent = searchProviderWebIntent(requireNotNull(builtinSearchProviderTemplate(name)), query)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
            assertEquals(host, intent.data?.host)
            assertEquals(query, intent.data?.getQueryParameter(parameter))
        }
    }

    private fun until(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for provider test readiness" }
            SystemClock.sleep(25)
        }
    }

    private fun containsText(view: View, text: String): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view is TextView && view.text.toString() == text) return true
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                if (containsText(view.getChildAt(index), text)) return true
            }
        }
        return false
    }

    private fun findAction(view: View, label: String): View? {
        if (view.isClickable && view.contentDescription?.toString() == label) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) findAction(view.getChildAt(index), label)?.let { return it }
        }
        return null
    }
}
