package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderSetting
import dev.vladon.vesna.launcher.settings.SearchSettingsPreview
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.settings.defaultSearchProviders
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchProviderConsumerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    private val workSerial = serial + 10_000
    private val prefix = "provider-consumer-${UUID.randomUUID()}"
    private val names = ConcurrentHashMap.newKeySet<String>()
    private val directory = File(context.cacheDir, prefix)
    private val handed = CopyOnWriteArrayList<Intent>()
    private val keyguardUnavailable = AtomicBoolean(false)
    private val first = SearchProviderSetting(SearchProviderPreferences.newId(), name = "First engine", template = "https://vesna-search.invalid/first?q=%s")
    private val second = SearchProviderSetting(SearchProviderPreferences.newId(), enabled = false, name = "Second engine", template = "https://vesna-search.invalid/second?q=%s")
    private val access = AtomicReference(DrawerProfileAccess(setOf(serial, workSerial), true, personalSerial = serial))
    private val accessProvider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
    private var scenario: ActivityScenario<SettingsActivity>? = null
    private lateinit var fixtureContext: Context
    private lateinit var drawer: DrawerView
    private lateinit var feed: FeedView

    @After
    fun cleanup() {
        scenario?.close()
        names.forEach { context.deleteSharedPreferences(it) }
        directory.deleteRecursively()
    }

    @Test
    fun drawerReflectsProviderChangesAndDispatchesOnlyTheCurrentTappedQuery() {
        openDrawer()
        onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("$prefix old query") }
        assertTrue(until { drawerProvider("First engine") == null })
        assertTrue(handed.isEmpty())
        onDrawer { it.externalSearchActions = true }
        val stale = awaitDrawerProvider("First engine")
        assertTrue(drawerProvider("Second engine") == null)
        onDrawer {
            replaceProviders()
            assertTrue(stale.performClick())
        }
        assertTrue(handed.isEmpty())
        val secondView = awaitDrawerProvider("Second engine")
        assertTrue(drawerProvider("First engine") == null)
        onDrawer {
            showBothReversed()
            it.findViewById<EditText>(R.id.drawer_search).setText("$prefix fresh query")
        }
        assertTrue(until { drawerProviderLabels() == listOf("Second engine", "First engine") })
        assertTrue(handed.isEmpty())
        val beforeFinalQuery = awaitDrawerProvider("Second engine")
        val finalQuery = "$prefix coffee & milk/#?"
        onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText(finalQuery) }
        assertTrue(handed.isEmpty())
        assertTrue(until { drawerProvider("Second engine")?.let { it !== beforeFinalQuery } == true })
        val current = awaitDrawerProvider("Second engine")
        onDrawer {
            secondView.performClick()
            assertTrue(handed.isEmpty())
            assertTrue(current.performClick())
        }
        assertEquals(1, handed.size)
        assertEquals(finalQuery, handed.single().data?.getQueryParameter("q"))
        assertEquals("q=$prefix%20coffee%20%26%20milk%2F%23%3F", handed.single().data?.encodedQuery)
    }

    @Test
    fun workOnlyQuietAndLockedDrawerStatesNeverExposeOrDispatchPersonalProviders() {
        openDrawer()
        onDrawer {
            it.externalSearchActions = true
            it.findViewById<EditText>(R.id.drawer_search).setText("$prefix private query")
        }
        val personal = awaitDrawerProvider("First engine")
        onDrawer { it.tabBarPlacement = DrawerTabBarPlacement.TOP }
        assertTrue(until {
            var shown = false
            onDrawer { shown = it.findViewById<View>(R.id.drawer_tab_work).isShown }
            shown
        })
        onDrawer {
            assertTrue(it.findViewById<View>(R.id.drawer_tab_work).performClick())
            personal.performClick()
        }
        assertTrue(until { drawerWorkState { it.workTabActive } && drawerProvider("First engine") == null })
        assertTrue(handed.isEmpty())

        access.set(DrawerProfileAccess(setOf(serial), false, setOf(serial, workSerial), setOf(workSerial), serial))
        onDrawer { it.profileAccessProvider = accessProvider }
        assertTrue(until { drawerWorkState { it.workTabActive && it.workAppsPaused && workSerial !in it.eligibleProfileSerials } })
        assertTrue(drawerProvider("First engine") == null)
        onDrawer { personal.performClick() }
        assertTrue(handed.isEmpty())

        access.set(DrawerProfileAccess(setOf(serial), false, setOf(serial, workSerial), emptySet(), serial))
        onDrawer { it.profileAccessProvider = accessProvider }
        assertTrue(until {
            drawerWorkState { it.workTabActive && !it.workAppsPaused && workSerial !in it.eligibleProfileSerials && it.findViewById<View>(R.id.drawer_work_paused).isShown }
        })
        assertTrue(drawerProvider("First engine") == null)
        onDrawer { personal.performClick() }
        assertTrue(handed.isEmpty())
    }

    @Test
    fun feedReflectsProviderChangesAndMasksUnavailablePersonalScope() {
        openFeed()
        onActivity { feed.firstEditor().setText("$prefix old query") }
        val stale = awaitFeedProvider("First engine")
        assertTrue(handed.isEmpty())
        onActivity {
            replaceProviders()
            stale.performClick()
        }
        assertTrue(handed.isEmpty())
        awaitFeedProvider("Second engine")
        assertTrue(feedProvider("First engine") == null)
        onActivity {
            showBothReversed()
            feed.firstEditor().setText("$prefix fresh query")
        }
        assertTrue(until { feedProviderLabels() == listOf("Second engine", "First engine") })
        assertTrue(handed.isEmpty())
        val beforeFinalQuery = awaitFeedProvider("Second engine")
        val finalQuery = "$prefix tea & lemon/#?"
        onActivity { feed.firstEditor().setText(finalQuery) }
        assertTrue(handed.isEmpty())
        assertTrue(until { feedProvider("Second engine")?.let { it !== beforeFinalQuery } == true })
        val current = awaitFeedProvider("Second engine")
        onActivity { assertTrue(current.performClick()) }
        assertEquals(1, handed.size)
        assertEquals(finalQuery, handed.single().data?.getQueryParameter("q"))
        onActivity {
            feed.submitApps(emptyList(), emptySet(), setOf(workSerial))
            current.performClick()
        }
        assertTrue(until { feedProvider("Second engine") == null && feedProvider("First engine") == null })
        assertEquals(1, handed.size)
        onActivity { feed.submitApps(emptyList(), emptySet(), emptySet()) }
        assertTrue(until { feedProvider("Second engine") == null && feedProvider("First engine") == null })
        assertEquals(1, handed.size)
    }

    @Test
    fun settingsPreviewReflectsProviderChangesAndDispatchesOnlyTheCurrentTap() {
        openPreview()
        assertTrue(until {
            var ready = false
            onActivity { activity -> ready = previewEditor(activity) != null }
            ready
        })
        onActivity { activity -> requireNotNull(previewEditor(activity)).setText("$prefix old query") }
        val stale = awaitPreviewProvider("First engine")
        assertTrue(handed.isEmpty())
        onActivity {
            replaceProviders()
            stale.performClick()
        }
        assertTrue(handed.isEmpty())
        awaitPreviewProvider("Second engine")
        assertTrue(previewProvider("First engine") == null)
        onActivity { activity ->
            showBothReversed()
            requireNotNull(previewEditor(activity)).setText("$prefix fresh query")
        }
        assertTrue(until { previewProviderLabels() == listOf("Second engine", "First engine") })
        assertTrue(handed.isEmpty())
        val beforeFinalQuery = awaitPreviewProvider("Second engine")
        val finalQuery = "$prefix books & maps/#?"
        onActivity { activity -> requireNotNull(previewEditor(activity)).setText(finalQuery) }
        assertTrue(handed.isEmpty())
        assertTrue(until { previewProvider("Second engine")?.let { it !== beforeFinalQuery } == true })
        val current = awaitPreviewProvider("Second engine")
        onActivity { assertTrue(current.performClick()) }
        assertEquals(1, handed.size)
        assertEquals(finalQuery, handed.single().data?.getQueryParameter("q"))
        keyguardUnavailable.set(true)
        onActivity { current.performClick() }
        assertTrue(until { previewProvider("Second engine") == null })
        assertEquals(1, handed.size)
    }

    private fun initialProviders(context: Context) {
        SearchProviderPreferences(context).save(defaultSearchProviders.map { it.copy(enabled = false) } + listOf(first, second))
        LauncherSearchPreferences(context).apply {
            mode = LauncherSearchMode.WINDOW
            shortcutsEnabled = false
            microresultsEnabled = false
            foldersEnabled = false
        }
    }

    private fun replaceProviders() {
        SearchProviderPreferences(fixtureContext).save(listOf(second.copy(enabled = true), first.copy(enabled = false)) +
            defaultSearchProviders.map { it.copy(enabled = false) })
    }

    private fun showBothReversed() {
        SearchProviderPreferences(fixtureContext).save(listOf(second.copy(enabled = true), first) +
            defaultSearchProviders.map { it.copy(enabled = false) })
    }

    private fun isolated(activity: SettingsActivity): Context = object : ContextWrapper(activity) {
        private var inflater: LayoutInflater? = null
        override fun getSystemService(name: String): Any? = when {
            name == Context.KEYGUARD_SERVICE && keyguardUnavailable.get() -> null
            name == Context.LAYOUT_INFLATER_SERVICE ->
                inflater ?: LayoutInflater.from(activity).cloneInContext(this).also { inflater = it }
            else -> super.getSystemService(name)
        }
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val fixture = "$prefix-$name"
            names.add(fixture)
            return context.getSharedPreferences(fixture, mode)
        }
        override fun startActivity(intent: Intent) { handed.add(Intent(intent)) }
    }

    private fun openDrawer() {
        check(directory.mkdirs())
        val running = ActivityScenario.launch(SettingsActivity::class.java)
        scenario = running
        running.onActivity { activity ->
            fixtureContext = isolated(activity)
            initialProviders(fixtureContext)
            drawer = DrawerView(fixtureContext).apply {
                providerCache = SearchProviderCache(fixtureContext)
                groupsStore = DrawerGroupsStore(File(directory, "groups.json"))
                profileAccessProvider = accessProvider
                onSearchAction = { handed.add(Intent(it)) }
            }
            activity.findViewById<FrameLayout>(android.R.id.content).addView(
                drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            drawer.workProfileUserSerial = workSerial
            drawer.submitApps(emptyList())
            drawer.open(showKeyboard = false)
        }
        assertTrue(until { drawerWorkState { serial in it.eligibleProfileSerials && it.hasWindowFocus() } })
    }

    private fun openFeed() {
        val running = ActivityScenario.launch(SettingsActivity::class.java)
        scenario = running
        running.onActivity { activity ->
            fixtureContext = isolated(activity)
            initialProviders(fixtureContext)
            DrawerPreferences(fixtureContext).externalSearchActions = true
            feed = FeedView(fixtureContext, FeedCards(fixtureContext.getSharedPreferences("feed_cards", Context.MODE_PRIVATE)), {}, {}, {})
            feed.providerCache = SearchProviderCache(fixtureContext)
            activity.findViewById<FrameLayout>(android.R.id.content).addView(
                feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            feed.submitApps(emptyList(), emptySet(), setOf(serial))
        }
        assertTrue(until { var focused = false; onActivity { focused = feed.hasWindowFocus() }; focused })
    }

    private fun openPreview() {
        check(directory.mkdirs())
        val running = ActivityScenario.launch(SettingsActivity::class.java)
        scenario = running
        running.onActivity { activity ->
            fixtureContext = isolated(activity)
            initialProviders(fixtureContext)
            DrawerPreferences(fixtureContext).externalSearchActions = true
            val cache = SearchProviderCache(fixtureContext)
            val groups = DrawerGroupsStore(File(directory, "preview-groups.json"))
            activity.setContent {
                CompositionLocalProvider(LocalContext provides fixtureContext) {
                    VesnaTheme(dark = false) {
                        SearchSettingsPreview(
                            mode = LauncherSearchMode.WINDOW,
                            modeLabel = activity.getString(R.string.search_settings_mode_window),
                            limitApps = false, folders = false, microresults = false, shortcuts = false,
                            privateKeyboard = true, externalActions = true, hiddenApps = emptySet(),
                            height = 400.dp, wallpaperActive = false, providerCache = cache, groupsStore = groups,
                        )
                    }
                }
            }
        }
    }

    private fun onActivity(block: (SettingsActivity) -> Unit) = requireNotNull(scenario).onActivity { block(it) }
    private fun onDrawer(block: (DrawerView) -> Unit) = onActivity { block(drawer) }
    private fun drawerWorkState(predicate: (DrawerView) -> Boolean): Boolean {
        var value = false
        onDrawer { value = predicate(it) }
        return value
    }
    private fun drawerProvider(label: String): View? {
        var found: View? = null
        onDrawer { view ->
            val list = view.findViewById<RecyclerView>(R.id.drawer_list)
            val adapter = list.adapter as DrawerAppsAdapter
            val position = adapter.currentList.indexOf(DrawerEntry.Actions)
            if (position >= 0) list.scrollToPosition(position)
            found = adapter.actionsView?.findAction(label)
        }
        return found
    }
    private fun drawerProviderLabels(): List<String> {
        var labels = emptyList<String>()
        onDrawer { view ->
            val list = view.findViewById<RecyclerView>(R.id.drawer_list)
            val adapter = list.adapter as DrawerAppsAdapter
            val position = adapter.currentList.indexOf(DrawerEntry.Actions)
            if (position >= 0) list.scrollToPosition(position)
            labels = adapter.actionsView?.providerLabels() ?: emptyList()
        }
        return labels
    }
    private fun feedProviderLabels(): List<String> {
        var labels = emptyList<String>()
        onActivity { labels = feed.providerLabels() }
        return labels
    }
    private fun previewProviderLabels(): List<String> {
        var labels = emptyList<String>()
        onActivity { labels = it.window.decorView.providerLabels() }
        return labels
    }
    private fun awaitDrawerProvider(label: String): View {
        var result: View? = null
        assertTrue("Drawer provider missing: $label", until { result = drawerProvider(label); result != null })
        return requireNotNull(result)
    }
    private fun feedProvider(label: String): View? {
        var result: View? = null
        onActivity { result = feed.findAction(label) }
        return result
    }
    private fun awaitFeedProvider(label: String): View {
        var result: View? = null
        assertTrue("Feed provider missing: $label", until { result = feedProvider(label); result != null })
        return requireNotNull(result)
    }
    private fun previewProvider(label: String): View? {
        var result: View? = null
        onActivity { result = it.window.decorView.findAction(label) }
        return result
    }
    private fun awaitPreviewProvider(label: String): View {
        var result: View? = null
        assertTrue("Preview provider missing: $label", until { result = previewProvider(label); result != null })
        return requireNotNull(result)
    }
    private fun previewEditor(activity: SettingsActivity): EditText? =
        activity.window.decorView.walk().filterIsInstance<EditText>().firstOrNull {
            it.contentDescription?.toString() == context.getString(R.string.drawer_search_hint)
        }
    private fun View.firstEditor(): EditText = walk().filterIsInstance<EditText>().first()
    private fun View.findAction(label: String): View? = walk().firstOrNull {
        it.isShown && it.isClickable && it.contentDescription?.toString() == label
    }
    private fun View.providerLabels(): List<String> = walk()
        .filter { it.isShown && it.isClickable }
        .mapNotNull { it.contentDescription?.toString() }
        .filter { it == "First engine" || it == "Second engine" }
        .toList()
    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        val group = this@walk as? ViewGroup ?: return@sequence
        for (index in 0 until group.childCount) yieldAll(group.getChildAt(index).walk())
    }
    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
