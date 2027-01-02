package dev.vladon.vesna.launcher.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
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
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderSetting
import dev.vladon.vesna.launcher.settings.SearchProviderHistory
import dev.vladon.vesna.launcher.settings.currentSearchProfileSerial
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun providerHistoryKeepsProviderIdentityAndRejectsRemovedProvider() {
        var used: Pair<String, String>? = null
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        baseContext.getSharedPreferences(fixture, mode)
                }
                SearchProviderPreferences(isolated).save(listOf(SearchProviderSetting("web")))
                val serial = currentSearchProfileSerial(isolated)
                SearchProviderHistory(isolated).record(serial, "web", "saved trail")
                val container = LinearLayout(isolated).apply { orientation = LinearLayout.VERTICAL }
                activity.findViewById<ViewGroup>(android.R.id.content).addView(container)
                appendProviderSearchHistory(
                    container, "", searchOpen = true, workSelected = false,
                    preferences = LauncherSearchPreferences(isolated), textColor = Color.BLACK,
                    onUse = { providerId, query -> used = providerId to query },
                    onRemove = {},
                )
                assertNull(used)
                val row = container.getChildAt(1) as ViewGroup
                assertTrue(row.getChildAt(0).performClick())
                assertEquals("web" to "saved trail", used)
                val disabledProviders = SearchProviderPreferences(isolated).load().map { if (it.id == "web") it.copy(enabled = false) else it }
                SearchProviderPreferences(isolated).save(disabledProviders)
                assertNull(searchProviderHistoryIntent(isolated, "web", "saved trail"))
            }
        }
    }

    @Test
    fun directUrlResultsValidateBeforeShowingAndDispatchOnlyTheExactTappedUri() {
        val handed = mutableListOf<Intent>()
        var current = ""
        lateinit var container: LinearLayout
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            until {
                var focused = false
                scenario.onActivity { focused = it.hasWindowFocus() }
                focused
            }
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        baseContext.getSharedPreferences(if (name == "vesna_launcher") fixture else name, mode)
                }
                container = LinearLayout(isolated).apply { orientation = LinearLayout.VERTICAL }
                activity.findViewById<ViewGroup>(android.R.id.content).addView(container)
                val cache = SearchProviderCache { emptyList() }
                fun render(query: String, enabled: Boolean = true) {
                    current = query
                    populateSearchExtras(container, query, external = false, microresultsEnabled = enabled,
                        textColor = Color.BLACK, providerCache = cache, eligibleSerials = { emptySet() },
                        currentQuery = { current }, onProvidersInvalidated = {},
                        launch = { handed.add(Intent(it)) })
                }
                for (query in listOf(
                    "https://example.org",
                    "HTTP://example.org/a%2Fb?q=a%2Bb%26c%252F#part%20one",
                    "https://пример.рф/путь?q=%D1%82%D0%B5%D1%81%D1%82",
                    "http://[::1]:8080/a",
                )) {
                    render(query)
                    val result = requireNotNull(findAction(container, activity.getString(R.string.search_open_url, query)))
                    assertTrue(result.isShown && result.isClickable)
                    assertEquals(query, (result as TextView).text.toString())
                    assertTrue(handed.isEmpty())
                    assertTrue(result.performClick())
                    val intent = handed.single()
                    assertEquals(Intent.ACTION_VIEW, intent.action)
                    assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
                    assertNull(intent.component)
                    assertNull(intent.`package`)
                    assertEquals(query.replaceRange(0, query.indexOf(':'), query.substringBefore(':').lowercase()), intent.data.toString())
                    handed.clear()
                }
                for (query in listOf(
                    "javascript:alert(1)", "ftp://example.org", "https://", "https:///example.org",
                    "https://example.org:", "https://example.org:65536", "https://example.org:abc",
                    "https://user:pass@example.org/", "https://user%40example.org@evil.test/",
                    "https://example.org/%zz", "https://example.org/%0A", "https://example.org/?q=%C2%80",
                    "https://example.org/?q=%E2%80%AE", "https://example.org/\u202Eevil",
                    "https://example.org/\nnext", "https://example.org/a b", " https://example.org",
                    "https://example.org\\@evil.test/", "https://[::1",
                )) {
                    render(query)
                    assertEquals(query, 0, container.childCount)
                }
                render("https://example.org", enabled = false)
                assertEquals(0, container.childCount)
                render("https://example.org")
                val stale = requireNotNull(findAction(container, activity.getString(R.string.search_open_url, current)))
                current = "https://other.example/"
                assertTrue(stale.performClick())
                assertTrue(handed.isEmpty())
                LauncherSearchPreferences(isolated).microresultsEnabled = false
                try {
                    current = "https://example.org"
                    assertTrue(stale.performClick())
                    assertTrue(handed.isEmpty())
                } finally {
                    LauncherSearchPreferences(isolated).microresultsEnabled = true
                }
            }
        }
    }

    @Test
    fun schemelessDomainsDefaultToHttpsWithoutChangingEncodedComponents() {
        val handed = mutableListOf<Intent>()
        var current = ""
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            until {
                var focused = false
                scenario.onActivity { focused = it.hasWindowFocus() }
                focused
            }
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        baseContext.getSharedPreferences(if (name == "vesna_launcher") fixture else name, mode)
                }
                val container = LinearLayout(isolated).apply { orientation = LinearLayout.VERTICAL }
                activity.findViewById<ViewGroup>(android.R.id.content).addView(container)
                val cache = SearchProviderCache { emptyList() }
                fun render(query: String, enabled: Boolean = true) {
                    current = query
                    populateSearchExtras(container, query, external = false, microresultsEnabled = enabled,
                        textColor = Color.BLACK, providerCache = cache, eligibleSerials = { emptySet() },
                        currentQuery = { current }, onProvidersInvalidated = {}, launch = { handed.add(Intent(it)) })
                }
                for ((query, url) in listOf(
                    "example.org" to "https://example.org",
                    "example.org:8443/a%2Fb?q=x%2By%26z#part%20one" to "https://example.org:8443/a%2Fb?q=x%2By%26z#part%20one",
                    "пример.рф/путь?q=%D1%82%D0%B5%D1%81%D1%82" to "https://xn--e1afmkfd.xn--p1ai/путь?q=%D1%82%D0%B5%D1%81%D1%82",
                    "192.0.2.1:8080/a" to "https://192.0.2.1:8080/a",
                    "[2001:db8::1]:8443/a" to "https://[2001:db8::1]:8443/a",
                )) {
                    render(query)
                    val result = requireNotNull(findAction(container, activity.getString(R.string.search_open_url, url)))
                    assertEquals(url, (result as TextView).text.toString())
                    assertTrue(handed.isEmpty())
                    assertTrue(result.performClick())
                    val intent = handed.single()
                    assertEquals(Intent.ACTION_VIEW, intent.action)
                    assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
                    assertNull(intent.component)
                    assertNull(intent.`package`)
                    assertEquals(url, intent.data.toString())
                    handed.clear()
                }
                for (query in listOf(
                    "", "weather", "plain search", "find example.org", "example.org words",
                    ".example.org", "example..org", "example.org.", "example.c", "example.123",
                    "-bad.example", "bad-.example", "1.2.3", "192.0.2.999", "192.0.2.01",
                    "user@example.org", "user:pass@example.org", "//example.org", "ftp://example.org",
                    "javascript:alert(1)", "mailto:user@example.org", "http:example.org",
                    "example.org:", "example.org:abc", "example.org:65536", "example.org:80@evil.test",
                    "example.org/%zz", "example.org/%0A", "example.org/?q=%E2%80%AE",
                    "example.org/\u202Eevil", "example.org\\@evil.test",
                )) {
                    render(query)
                    assertEquals(query, 0, container.childCount)
                    assertTrue(handed.isEmpty())
                }
                render("faß.de")
                (container.getChildAt(0) as? TextView)?.let {
                    assertEquals("https://xn--fa-hia.de", it.text.toString())
                }
                assertTrue(handed.isEmpty())
                render("example.org", enabled = false)
                assertEquals(0, container.childCount)
                render("example.org")
                val stale = requireNotNull(findAction(container, activity.getString(R.string.search_open_url, "https://example.org")))
                current = "other.example"
                assertTrue(stale.performClick())
                assertTrue(handed.isEmpty())
            }
        }
    }

    @Test
    fun directUrlAppearsAboveSearchProvidersWithoutSendingAQuery() {
        val handed = mutableListOf<Intent>()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            until {
                var focused = false
                scenario.onActivity { focused = it.hasWindowFocus() }
                focused
            }
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        baseContext.getSharedPreferences(if (name == "vesna_launcher") fixture else name, mode)
                }
                val serial = isolated.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
                val provider = SearchProvider(R.string.drawer_search_action_web,
                    ComponentName(activity, SettingsActivity::class.java), false, ColorDrawable(Color.BLUE))
                val container = LinearLayout(isolated).apply { orientation = LinearLayout.VERTICAL }
                activity.findViewById<ViewGroup>(android.R.id.content).addView(container)
                val query = "https://example.org/a%2Fb"
                populateSearchExtras(container, query, external = true, microresultsEnabled = true,
                    textColor = Color.BLACK, providerCache = SearchProviderCache { listOf(provider) },
                    eligibleSerials = { setOf(serial) }, currentQuery = { query }, onProvidersInvalidated = {},
                    launch = { handed.add(Intent(it)) })
                assertEquals(query, (container.getChildAt(0) as TextView).text.toString())
                assertEquals(activity.getString(R.string.search_with), (container.getChildAt(1) as TextView).text.toString())
                assertTrue(handed.isEmpty())
                assertTrue(requireNotNull(findAction(container, activity.getString(R.string.search_open_url, query))).performClick())
                assertEquals(query, handed.single().data.toString())
                assertEquals(Intent.ACTION_VIEW, handed.single().action)
            }
        }
    }

    @Test
    fun missingBrowserDoesNotFallBackToAnotherSearchAction() {
        val attempted = mutableListOf<Intent>()
        var unavailable = false
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            until {
                var focused = false
                scenario.onActivity { focused = it.hasWindowFocus() }
                focused
            }
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        baseContext.getSharedPreferences(if (name == "vesna_launcher") fixture else name, mode)
                }
                val container = LinearLayout(isolated)
                activity.findViewById<ViewGroup>(android.R.id.content).addView(container)
                val query = "https://example.org/path?q=a%2Bb"
                populateSearchExtras(container, query, external = false, microresultsEnabled = true,
                    textColor = Color.BLACK, providerCache = SearchProviderCache { emptyList() },
                    eligibleSerials = { emptySet() }, currentQuery = { query },
                    onProvidersInvalidated = { unavailable = true },
                    launch = { attempted.add(Intent(it)); throw ActivityNotFoundException() })
                assertTrue(requireNotNull(findAction(container, activity.getString(R.string.search_open_url, query))).performClick())
                assertEquals(1, attempted.size)
                assertEquals(Intent.ACTION_VIEW, attempted.single().action)
                assertNull(attempted.single().component)
                assertEquals(query, attempted.single().data.toString())
                assertFalse(unavailable)
            }
        }
    }

    @Test
    fun disabledProviderActionsRouteToSettingsWithoutSendingQuery() {
        val query = "private account token 8472"
        val handed = mutableListOf<Intent>()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            until {
                var focused = false
                scenario.onActivity { focused = it.hasWindowFocus() }
                focused
            }
            scenario.onActivity { activity ->
                val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                activity.findViewById<ViewGroup>(android.R.id.content).addView(container)
                populateSearchExtras(container, query, external = false, microresultsEnabled = true,
                    showProviderNotice = true, textColor = Color.BLACK,
                    providerCache = SearchProviderCache { emptyList() },
                    eligibleSerials = { emptySet() }, currentQuery = { query }, onProvidersInvalidated = {},
                    launch = { handed.add(Intent(it)) })

                val route = requireNotNull(findAction(container, activity.getString(R.string.provider_settings_route)))
                assertTrue(route.performClick())
                assertEquals(1, handed.size)
                val intent = handed.single()
                assertEquals(Intent.ACTION_VIEW, intent.action)
                assertEquals("vesna://settings/search", intent.data.toString())
                assertEquals(ComponentName(activity, SettingsActivity::class.java), intent.component)
                assertFalse(intent.data.toString().contains(query))
                assertTrue(intent.extras?.keySet()?.none { key ->
                    intent.extras?.get(key)?.toString()?.contains(query) == true
                } ?: true)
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
