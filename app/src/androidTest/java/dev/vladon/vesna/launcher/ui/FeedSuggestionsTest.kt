package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.os.Process
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.platform.ShortcutSearchCandidate
import dev.vladon.vesna.launcher.platform.ShortcutSearchKey
import dev.vladon.vesna.launcher.platform.ShortcutSearchPlatform
import dev.vladon.vesna.launcher.platform.ShortcutSearchSource
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedSuggestionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val token = UUID.randomUUID().toString()
    private val directory = File(target.noBackupFilesDir, "feed-suggestions-$token").apply { mkdirs() }
    private val names = mutableSetOf<String>()
    private val history = FeedShortcutHistory(File(directory, "history.json"))
    private val platform = FakePlatform()
    private var scenario: ActivityScenario<SettingsActivity>? = null
    private lateinit var feed: FeedView
    private lateinit var options: FeedPreferences
    private val appLaunches = mutableListOf<AppKey>()
    private var shortcutLaunches = 0
    private var previousTouchMode: Boolean? = null

    @After
    fun tearDown() {
        platform.queryGate?.countDown()
        scenario?.close()
        names.forEach { target.deleteSharedPreferences(it) }
        directory.deleteRecursively()
        previousTouchMode?.let { instrumentation.setInTouchMode(it) }
    }

    @Test
    fun feedColumnSizingAccountsForPaddingAndFontScale() {
        assertEquals(5, feedSuggestionColumns(360, 1f, 1f))
        assertEquals(3, feedSuggestionColumns(360, 1f, 2f))
        assertEquals(2, feedSuggestionColumns(200, 1f, 1f))
    }

    @Test
    fun frequentAppsUseResponsiveRtlGridAndTogglesPreserveHistory() {
        val apps = (1..18).map {
            LauncherApp(AppKey("fixture.app$it", "Main", 42), "App $it", icon = ColorDrawable(Color.BLUE), badgedLabel = "Profile app $it")
        }
        open(apps, fontScale = 1f, rtl = true, configure = { it.frequentAppRows = 3 }) { store ->
            apps.forEach { store.recordLaunch(it.key) }
        }
        assertTrue(until { appCells().size == 15 && appCells().first().width > 0 })
        onFeed { view ->
            val cells = appCells(view)
            assertEquals(apps.takeLast(15).reversed().map { it.label }, cells.map { it.text.toString() })
            val rows = cells.map { it.parent }.distinct()
            assertEquals(3, rows.size)
            val firstRow = rows.first() as LinearLayout
            assertEquals(5, firstRow.childCount)
            assertTrue(firstRow.getChildAt(0).left > firstRow.getChildAt(1).left)
            assertEquals("Profile app 18", cells.first().contentDescription)
            assertTrue(cells.first().isClickable && cells.first().isFocusable)
            val first = cells.first()
            assertEquals("android.widget.Button", first.accessibilityClassName.toString())
            val icon = first.compoundDrawables[1]
            assertTrue(icon != null)
            assertEquals(dp(48), icon!!.bounds.width())
            assertEquals(dp(48), icon.bounds.height())
            assertTrue(first.background is RippleDrawable)
            val ripple = first.background as RippleDrawable
            assertEquals(1, ripple.numberOfLayers)
            assertEquals(android.R.id.mask, ripple.getId(0))
            previousTouchMode = view.isInTouchMode
            assertTrue(first.requestFocusFromTouch())
            first.isPressed = true
            first.refreshDrawableState()
            assertTrue(ripple.state.contains(android.R.attr.state_pressed))
            assertTrue(ripple.state.contains(android.R.attr.state_focused))
            first.isPressed = false
            assertTrue(cells.all { it.width >= dp(48) && it.height >= dp(48) })
            val stale = cells.first()
            options.showFrequentApps = false
            assertTrue(appCells(view).isEmpty())
            stale.performClick()
            assertTrue(appLaunches.isEmpty())
            options.showFrequentApps = true
            options.frequentAppRows = 1
            assertEquals(5, appCells(view).size)
            appCells(view).first().performClick()
            assertEquals(listOf(apps.last().key), appLaunches)
        }
    }

    @Test
    fun largeTextShrinksColumnCountWithoutLosingAccessibleTargets() {
        val apps = (1..15).map { LauncherApp(AppKey("fixture.app$it", "Main", 42), "App $it") }
        open(apps, fontScale = 1.8f, rtl = true, configure = { it.frequentAppRows = 3 }) { store ->
            apps.forEach { store.recordLaunch(it.key) }
        }
        assertTrue(until { appCells().isNotEmpty() && appCells().first().width > 0 })
        onFeed { view ->
            val cells = appCells(view)
            val rows = cells.map { it.parent }.distinct()
            assertTrue(rows.size <= 3)
            val firstRow = rows.first() as LinearLayout
            assertTrue(firstRow.childCount in 1..4)
            assertTrue(cells.all { it.width >= dp(48) && it.height >= dp(48) && it.isFocusable })
            assertTrue(cells.all { it.height - it.paddingTop - it.paddingBottom >= it.paint.fontMetricsInt.run { bottom - top } })
            assertEquals(View.LAYOUT_DIRECTION_RTL, cells.first().layoutDirection)
        }
    }

    @Test
    fun keyboardIsRequestedOnlyForAnExplicitInitialOpenWhenEnabled() {
        open(emptyList())
        assertTrue(until {
            var focused = false
            onFeed { focused = it.hasWindowFocus() }
            focused
        })
        onFeed { view ->
            val search = view.walk().filterIsInstance<EditText>().first()
            view.isFocusableInTouchMode = true
            view.requestFocus()
            options.showKeyboardOnOpen = false
            view.showKeyboardOnInitialOpen()
            assertFalse(search.isFocused)

            options.showKeyboardOnOpen = true
            view.showKeyboardOnInitialOpen()
            assertTrue(search.isFocused)

            view.showCardsManager()
            view.handleBack()
            val restoredSearch = view.walk().filterIsInstance<EditText>().first()
            assertFalse(restoredSearch.isFocused)
            options.showKeyboardOnOpen = false
            (restoredSearch.parent as LinearLayout).getChildAt(0).performClick()
            assertTrue(restoredSearch.isFocused)
        }
    }

    @Test
    fun deferredInitialKeyboardRequestIsCancelledByLeavingFeedOrHidingKeyboard() {
        open(emptyList(), configure = { it.showKeyboardOnOpen = true })
        assertTrue(until {
            var focused = false
            onFeed { focused = it.hasWindowFocus() }
            focused
        })
        onFeed { view ->
            val parent = view.parent as ViewGroup
            fun candidate(): FeedView {
                val context = view.context
                val store = FeedCards(context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
                return FeedView(context, store, {}, {}, {})
            }
            val transitions: List<(FeedView) -> Unit> = listOf(
                { it.hideKeyboard() },
                { it.showCardsManager(); assertTrue(it.handleBack()) },
                { editor -> assertTrue(requireNotNull(editor.byText(editor.context.getString(R.string.feed_add_card))).performClick()); assertTrue(editor.handleBack()) },
                { it.showCardsManager(); it.showKeyboardOnInitialOpen(); assertTrue(it.handleBack()) },
            )
            transitions.forEach { transition ->
                val candidate = candidate()
                candidate.showKeyboardOnInitialOpen()
                transition(candidate)
                parent.addView(candidate)
                candidate.submitApps(emptyList(), emptySet(), setOf(42))
                val search = candidate.walk().filterIsInstance<EditText>().first()
                assertFalse(search.isFocused)
                candidate.onWindowFocusChanged(true)
                assertFalse(search.isFocused)
                parent.removeView(candidate)
            }
            val candidate = candidate()
            candidate.showKeyboardOnInitialOpen()
            parent.addView(candidate)
            candidate.submitApps(emptyList(), emptySet(), setOf(42))
            candidate.onWindowFocusChanged(true)
            assertTrue(candidate.walk().filterIsInstance<EditText>().first().isFocused)
            candidate.hideKeyboard()
            parent.removeView(candidate)
        }
    }

    @Test
    fun asynchronousShortcutLoadingPreservesTheFocusedAppView() {
        val publisher = LauncherApp(AppKey("fixture.publisher", "Main", 42), "App publisher")
        val action = candidate("action", "Action published")
        platform.candidates = listOf(action)
        history.recordSuccessfulLaunch(action.key)
        runBlocking { history.usageSnapshot() }
        platform.queryGate = CountDownLatch(1)
        open(listOf(publisher), seed = { it.recordLaunch(publisher.key) })
        assertTrue(platform.queryStarted.await(5, TimeUnit.SECONDS))
        lateinit var focusedApp: TextView
        assertTrue(until { appCells().isNotEmpty() })
        onFeed { view ->
            focusedApp = appCells(view).single()
            focusedApp.isFocusableInTouchMode = true
            assertTrue(focusedApp.requestFocus())
        }
        platform.queryGate?.countDown()
        assertTrue(until { var found = false; onFeed { found = it.byText("Action published") != null }; found })
        onFeed { view ->
            assertSame(focusedApp, appCells(view).single())
            assertTrue(focusedApp.isFocused)
        }
    }

    @Test
    fun unavailableShortcutQueryRetriesOnLaterRefreshWithoutLosingHistory() {
        val publisher = LauncherApp(AppKey("fixture.publisher", "Main", 42), "Publisher")
        val action = candidate("action", "Action published")
        platform.candidates = listOf(action)
        history.recordSuccessfulLaunch(action.key)
        runBlocking { history.usageSnapshot() }
        platform.queryUnavailable = true
        platform.queryGate = CountDownLatch(1)
        open(listOf(publisher))
        assertTrue(platform.queryStarted.await(5, TimeUnit.SECONDS))
        platform.queryGate?.countDown()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(200)
        onFeed { assertNull(it.byText("Action published")) }
        val failedQueries = platform.queryCount
        SystemClock.sleep(300)
        assertEquals(failedQueries, platform.queryCount)
        platform.queryUnavailable = false
        assertTrue(until {
            var found = false
            onFeed { view ->
                found = view.byText("Action published") != null
                if (!found) view.submitApps(listOf(publisher), emptySet(), setOf(42))
            }
            found
        })
        assertTrue(platform.queryCount > failedQueries)
        assertEquals(1L, runBlocking { history.usageSnapshot() }.getValue(action.key).count)
    }

    @Test
    fun visibleSuggestionsClearOnSilentHostAndProfileRevocationAndPause() {
        val publisher = LauncherApp(AppKey("fixture.publisher", "Main", 42), "Publisher")
        val action = candidate("action", "Action published")
        platform.candidates = listOf(action)
        history.recordSuccessfulLaunch(action.key)
        runBlocking { history.usageSnapshot() }
        open(listOf(publisher), accessCheckMillis = 40L)
        fun visible(): Boolean {
            var result = false
            onFeed { result = it.byText("Action published")?.getGlobalVisibleRect(Rect()) == true }
            return result
        }
        fun absent(): Boolean {
            var result = false
            onFeed { result = it.byText("Action published") == null }
            return result
        }
        fun refresh() = onFeed { it.onWindowFocusChanged(false); it.onWindowFocusChanged(true) }
        assertTrue(until { visible() })
        platform.host = false
        assertTrue(until { absent() })
        assertTrue(platform.starts.isEmpty())
        platform.host = true
        refresh()
        assertTrue(until { visible() })
        platform.userAvailable = false
        assertTrue(until { absent() })
        platform.userAvailable = true
        refresh()
        assertTrue(until { visible() })
        scenario!!.moveToState(Lifecycle.State.STARTED)
        assertTrue(until { absent() })
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        assertTrue(until { visible() })
    }

    @Test
    fun offscreenShortcutsStopMonitoringAndAreRevalidatedBeforeReturning() {
        val publisher = LauncherApp(AppKey("fixture.publisher", "Main", 42), "Publisher")
        val action = candidate("action", "Action published")
        platform.candidates = listOf(action)
        history.recordSuccessfulLaunch(action.key)
        runBlocking { history.usageSnapshot() }
        open(listOf(publisher), accessCheckMillis = 40L, seed = { store ->
            store.save((1..8).map { FeedCard("Card $it", listOf(publisher.key)) })
        })
        assertTrue(until {
            var visible = false
            onFeed { visible = it.byText("Action published")?.getGlobalVisibleRect(Rect()) == true }
            visible
        })
        lateinit var scroll: ScrollView
        onFeed { view ->
            var ancestor = requireNotNull(view.byText("Action published")).parent
            while (ancestor !is ScrollView) ancestor = requireNotNull(ancestor.parent)
            scroll = ancestor
            scroll.scrollTo(0, scroll.getChildAt(0).height)
        }
        SystemClock.sleep(200)
        val checks = platform.hostChecks.get()
        SystemClock.sleep(150)
        assertEquals(checks, platform.hostChecks.get())
        platform.host = false
        onFeed { scroll.scrollTo(0, 0) }
        assertTrue(until {
            var absent = false
            onFeed { absent = it.byText("Action published") == null }
            absent
        })
        assertTrue(platform.starts.isEmpty())
    }

    @Test
    fun packageRemovalMasksSuggestionsUntilANewCatalogueArrives() {
        val publisher = LauncherApp(AppKey("fixture.publisher", "Main", 42), "Publisher")
        val action = candidate("action", "Action published")
        platform.candidates = listOf(action)
        history.recordSuccessfulLaunch(action.key)
        runBlocking { history.usageSnapshot() }
        open(listOf(publisher))
        fun present(): Boolean {
            var result = false
            onFeed { result = it.byText("Action published") != null }
            return result
        }
        assertTrue(until { present() })
        onFeed { view ->
            VesnaApplication.graph(view.context).packageChangeMonitor.callback.onPackageRemoved(
                "fixture.publisher", Process.myUserHandle(),
            )
        }
        assertTrue(until { !present() })
        val queriesAfterRemoval = platform.queryCount
        SystemClock.sleep(300)
        assertEquals(queriesAfterRemoval, platform.queryCount)
        onFeed { it.submitApps(emptyList(), emptySet(), setOf(42)) }
        assertTrue(until { platform.queryCount > queriesAfterRemoval })
        instrumentation.waitForIdleSync()
        assertFalse(present())
    }

    @Test
    fun shortcutsRequireRecordedUseAndCurrentAuthorizedVisiblePublisher() {
        val publisher = LauncherApp(AppKey("fixture.publisher", "Main", 42), "Publisher")
        val hidden = LauncherApp(AppKey("fixture.hidden", "Main", 42), "Hidden")
        val entries = (1..16).map { candidate("id$it", "Action $it") }
        val hiddenEntry = candidate("hidden", "Hidden action", "fixture.hidden")
        val disabled = candidate("disabled", "Disabled action", enabled = false)
        val neverUsed = candidate("never", "Never launched")
        platform.candidates = entries + hiddenEntry + disabled + neverUsed
        entries.forEach { history.recordSuccessfulLaunch(it.key) }
        history.recordSuccessfulLaunch(hiddenEntry.key)
        history.recordSuccessfulLaunch(disabled.key)
        history.recordSuccessfulLaunch(ShortcutSearchKey(42, "fixture.publisher", "removed"))
        runBlocking { history.usageSnapshot() }
        open(listOf(publisher, hidden), configure = { it.suggestedShortcutRows = 3 }, hidden = setOf(hidden.key))
        assertTrue(until { shortcutCells().size == 15 })
        onFeed { view ->
            assertNull(view.byText("Hidden action"))
            assertNull(view.byText("Disabled action"))
            assertNull(view.byText("Never launched"))
            assertNull(view.byText("Action 1"))
            val first = requireNotNull(view.byText("Action 16"))
            assertTrue(first.isClickable && first.isFocusable)
            assertTrue(first.contentDescription.toString().contains("Publisher"))
            options.showFrequentShortcuts = false
            assertTrue(shortcutCells(view).isEmpty())
            first.performClick()
            assertTrue(platform.starts.isEmpty())
            options.showFrequentShortcuts = true
            options.suggestedShortcutRows = 1
        }
        assertTrue(until { shortcutCells().size == 5 })
        onFeed { view ->
            requireNotNull(view.byText("Action 16")).performClick()
            assertEquals(listOf(entries.last().key), platform.starts)
            assertEquals(1, shortcutLaunches)
        }
        assertEquals(2L, runBlocking { history.usageSnapshot() }.getValue(entries.last().key).count)

        val queriesBeforeChange = platform.queryCount
        val queryGate = CountDownLatch(1)
        platform.queryGate = queryGate
        lateinit var stale: TextView
        onFeed { view ->
            stale = requireNotNull(view.byText("Action 15"))
            platform.candidates = platform.candidates.filterNot { it.key == entries[14].key }
            VesnaApplication.graph(view.context).packageChangeMonitor.callback.onShortcutsChanged(
                "fixture.publisher", mutableListOf(), Process.myUserHandle(),
            )
        }
        assertTrue(until { platform.queryCount > queriesBeforeChange })
        onFeed { view ->
            stale.performClick()
            assertEquals(1, platform.starts.size)
            assertNull(view.byText("Action 15"))
        }
        queryGate.countDown()
        assertTrue(until {
            var found = false
            onFeed { found = it.byText("Action 16") != null }
            found
        })
        platform.queryGate = null

        onFeed { view ->
            val stale = requireNotNull(view.byText("Action 14"))
            platform.host = false
            stale.performClick()
            assertTrue(shortcutCells(view).isEmpty())
            assertEquals(1, platform.starts.size)
        }
        onFeed { view ->
            platform.host = true
            view.onWindowFocusChanged(false)
            view.onWindowFocusChanged(true)
        }
        assertTrue(until { shortcutCells().isNotEmpty() })
        val queriesBeforeHiddenPublisher = platform.queryCount
        onFeed { view ->
            val stale = requireNotNull(view.byText("Action 16"))
            view.submitApps(listOf(publisher, hidden), setOf(hidden.key), emptySet())
            assertTrue(shortcutCells(view).isEmpty())
            stale.performClick()
            assertEquals(1, platform.starts.size)
            view.submitApps(listOf(publisher, hidden), setOf(publisher.key, hidden.key), setOf(42))
        }
        assertTrue(until { platform.queryCount > queriesBeforeHiddenPublisher })
        onFeed { view -> assertTrue(shortcutCells(view).isEmpty()) }
        assertEquals(2L, runBlocking { history.usageSnapshot() }.getValue(entries.last().key).count)
    }

    private fun open(
        apps: List<LauncherApp>,
        fontScale: Float = 1f,
        rtl: Boolean = false,
        configure: (FeedPreferences) -> Unit = {},
        hidden: Set<AppKey> = emptySet(),
        accessCheckMillis: Long = 10_000L,
        seed: (FeedCards) -> Unit = {},
    ) {
        scenario = ActivityScenario.launch(SettingsActivity::class.java)
        scenario!!.onActivity { activity ->
            val configuration = Configuration(activity.resources.configuration).apply { this.fontScale = fontScale }
            val configured = activity.createConfigurationContext(configuration)
            val isolated = object : ContextWrapper(activity) {
                private var inflater: LayoutInflater? = null
                override fun getResources() = configured.resources
                override fun getNoBackupFilesDir(): File = directory
                override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
                    inflater ?: LayoutInflater.from(activity).cloneInContext(this).also { inflater = it }
                } else super.getSystemService(name)
                override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
                    val isolatedName = "$token-$name"
                    names.add(isolatedName)
                    return target.getSharedPreferences(isolatedName, mode)
                }
            }
            options = FeedPreferences(isolated).also(configure)
            val store = FeedCards(isolated.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
            seed(store)
            feed = FeedView(isolated, store, { appLaunches.add(it.key) }, {}, {}, onShortcutLaunched = { shortcutLaunches++ })
            feed.shortcutSource = ShortcutSearchSource(isolated, platform)
            feed.shortcutHistory = history
            feed.shortcutAccessCheckIntervalMillis = accessCheckMillis
            if (rtl) feed.layoutDirection = View.LAYOUT_DIRECTION_RTL
            activity.findViewById<FrameLayout>(android.R.id.content).addView(
                feed, FrameLayout.LayoutParams(dp(360), ViewGroup.LayoutParams.MATCH_PARENT),
            )
            feed.submitApps(apps, hidden, setOf(42))
        }
    }

    private fun onFeed(block: (FeedView) -> Unit) = scenario!!.onActivity { block(feed) }

    private fun appCells(): List<TextView> {
        var cells = emptyList<TextView>()
        onFeed { cells = appCells(it) }
        return cells
    }

    private fun appCells(view: FeedView): List<TextView> = view.walk().filterIsInstance<TextView>()
        .filter { it.text.toString().startsWith("App ") && it.isClickable }.toList()

    private fun shortcutCells(): List<TextView> {
        var cells = emptyList<TextView>()
        onFeed { cells = shortcutCells(it) }
        return cells
    }

    private fun shortcutCells(view: FeedView): List<TextView> = view.walk().filterIsInstance<TextView>()
        .filter { it.text.toString().startsWith("Action ") && it.isClickable }.toList()

    private fun View.byText(text: String): TextView? = walk().filterIsInstance<TextView>().firstOrNull { it.text.toString() == text }
    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        val group = this@walk as? ViewGroup ?: return@sequence
        for (index in 0 until group.childCount) yieldAll(group.getChildAt(index).walk())
    }

    private fun dp(value: Int) = (value * target.resources.displayMetrics.density + 0.5f).toInt()

    private fun until(condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < end)
        return false
    }

    private fun candidate(id: String, label: String, pkg: String = "fixture.publisher", enabled: Boolean = true) =
        ShortcutSearchCandidate(ShortcutSearchKey(42, pkg, id), label, null, null, enabled,
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)

    private class FakePlatform : ShortcutSearchPlatform {
        @Volatile var host = true
        @Volatile var userAvailable = true
        @Volatile var queryUnavailable = false
        @Volatile var queryGate: CountDownLatch? = null
        @Volatile var candidates = emptyList<ShortcutSearchCandidate>()
        @Volatile var queryCount = 0
        val queryStarted = CountDownLatch(1)
        val hostChecks = AtomicInteger()
        val starts = CopyOnWriteArrayList<ShortcutSearchKey>()
        override fun currentUserSerial() = 42L
        override fun isCurrentUserAvailable() = userAvailable
        override fun canQueryCurrentUser() = true
        override fun hasHostPermission(): Boolean {
            hostChecks.incrementAndGet()
            return host
        }
        override fun query(userSerial: Long, flags: Int): List<ShortcutSearchCandidate>? {
            queryCount++
            queryStarted.countDown()
            queryGate?.await(5, TimeUnit.SECONDS)
            return if (queryUnavailable) null else candidates
        }
        override fun publisherLabel(packageName: String) = "Publisher"
        override fun shortcutIcon(candidate: ShortcutSearchCandidate, density: Int): Drawable = ColorDrawable(Color.BLUE)
        override fun publisherIcon(packageName: String): Drawable? = null
        override fun startShortcut(key: ShortcutSearchKey): Boolean { starts.add(key); return true }
    }
}
