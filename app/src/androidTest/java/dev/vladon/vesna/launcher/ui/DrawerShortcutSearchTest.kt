package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.platform.ShortcutSearchCandidate
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry
import dev.vladon.vesna.launcher.platform.ShortcutSearchKey
import dev.vladon.vesna.launcher.platform.ShortcutSearchPlatform
import dev.vladon.vesna.launcher.platform.ShortcutSearchSource
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerShortcutSearchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    private val workSerial = serial + 10_000
    private val token = UUID.randomUUID().toString()
    private val directory = File(context.cacheDir, "shortcut-drawer-$token")
    private val shortcutHistory = FeedShortcutHistory(File(directory, "history.json"))
    private val names = mutableSetOf<String>()
    private val access = AtomicReference(DrawerProfileAccess(setOf(serial, workSerial), true, personalSerial = serial, workSerial = workSerial))
    private val launchedApps = mutableListOf<AppKey>()
    private val localIntents = CopyOnWriteArrayList<Intent>()
    private var scenario: ActivityScenario<SettingsActivity>? = null
    private lateinit var drawer: DrawerView
    private lateinit var platform: FakePlatform
    private var injectedProviderCache: SearchProviderCache? = null

    @After
    fun tearDown() {
        if (::platform.isInitialized) {
            platform.queryGate?.countDown()
            platform.iconGate?.countDown()
        }
        scenario?.close()
        names.forEach { context.deleteSharedPreferences(it) }
        directory.deleteRecursively()
    }

    @Test
    fun fullSpanRowsFollowUntruncatedAppsAndPrecedeCalculatorInBothModes() {
        for (mode in LauncherSearchMode.entries) {
            platform = FakePlatform(serial).apply {
                candidates = listOf(candidate("first", "1+1 first"), candidate("second", "1+1 second"))
            }
            val apps = (0..6).map { app("$it", "1+1 App $it") }
            open(mode, apps)
            onDrawer { view ->
                view.layoutDirection = View.LAYOUT_DIRECTION_RTL
                view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).setText("1+1")
            }
            assertTrue(until {
                var ready = false
                onDrawer { view ->
                    val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                    val grid = list.layoutManager as GridLayoutManager
                    val entries = (list.adapter as DrawerAppsAdapter).currentList
                    val shortcuts = entries.filterIsInstance<DrawerEntry.Shortcut>()
                    ready = grid.spanCount >= 2 && entries.count { it is DrawerEntry.App } == grid.spanCount &&
                        shortcuts.size == 2 && entries.lastOrNull() == DrawerEntry.Actions
                }
                ready
            })
            onDrawer { view ->
                val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                val grid = list.layoutManager as GridLayoutManager
                val entries = (list.adapter as DrawerAppsAdapter).currentList
                val firstShortcut = entries.indexOfFirst { it is DrawerEntry.Shortcut }
                assertEquals(grid.spanCount, firstShortcut)
                assertEquals(grid.spanCount, grid.spanSizeLookup.getSpanSize(firstShortcut))
                assertEquals(grid.spanCount, grid.spanSizeLookup.getSpanSize(firstShortcut + 1))
                assertEquals(grid.spanCount, grid.spanSizeLookup.getSpanSize(entries.lastIndex))
                list.scrollToPosition(firstShortcut)
            }
            assertTrue(until {
                var found = false
                onDrawer { view -> found = row(view, "Publisher: 1+1 first")?.isShown == true }
                found
            })
            onDrawer { view ->
                val row = requireNotNull(row(view, "Publisher: 1+1 first")) as LinearLayout
                val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                assertTrue(row.height >= dp(48))
                assertEquals(list.width - list.paddingLeft - list.paddingRight, row.width)
                assertEquals(View.LAYOUT_DIRECTION_RTL, row.layoutDirection)
                assertTrue(row.isFocusable && row.isClickable)
                assertTrue(row.getChildAt(0).left > row.getChildAt(1).left)
                val node = row.createAccessibilityNodeInfo()
                assertEquals("Publisher: 1+1 first", node.contentDescription.toString())
                assertTrue(node.isClickable)
                node.recycle()
            }
            scenario!!.close()
            scenario = null
        }
    }

    @Test
    fun localSettingsWorksWithoutHostAndOwnLauncherIsSearchOnly() {
        platform = FakePlatform(serial).apply { host = false }
        val appLabel = context.packageManager.getActivityInfo(
            android.content.ComponentName(context, HomeActivity::class.java), 0,
        ).loadLabel(context.packageManager).toString()
        val apps = (0..6).map { app("$it", "$appLabel fixture $it") }
        open(LauncherSearchMode.WINDOW, apps)
        onDrawer { it.openSearch() }
        assertTrue(until {
            var absent = false
            onDrawer { absent = it.visibleApps.none { app -> app.key.packageName == context.packageName } }
            absent
        })
        onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText(appLabel) }
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                val entries = entries(view)
                val self = entries.filterIsInstance<DrawerEntry.App>().firstOrNull()
                val local = entries.filterIsInstance<DrawerEntry.Shortcut>().singleOrNull()
                ready = self != null && local != null && entries.firstOrNull() == self &&
                    self.app.key.className == HomeActivity::class.java.name &&
                    self.app.icon != null && local.entry is ShortcutSearchEntry.LocalSettings &&
                    entries.indexOf(self) < entries.indexOf(local)
            }
            ready
        })
        val description = context.getString(R.string.search_shortcut_label, appLabel, context.getString(R.string.settings_tab_settings))
        val row = awaitRow(description)
        onDrawer { row.performClick() }
        assertEquals(1, localIntents.size)
        assertEquals(SettingsActivity::class.java.name, localIntents.single().component?.className)
        assertTrue(localIntents.single().flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(0, platform.queryCalls.get())
        assertEquals(0, platform.starts.size)
        assertTrue(runBlocking { shortcutHistory.usageSnapshot() }.isEmpty())
    }

    @Test
    fun providerCacheTracksRevisionLocaleDensityAndEligibleProfiles() {
        var resolutions = 0
        val provider = SearchProvider(
            R.string.drawer_search_action_web,
            android.content.ComponentName(context, SettingsActivity::class.java),
            false,
            ColorDrawable(Color.BLUE),
        )
        val cache = SearchProviderCache { resolutions++; listOf(provider) }
        val state = SearchProviderScope(1, "en-US", 320, setOf(serial))
        assertEquals(listOf(provider), cache.providers(state))
        assertEquals(listOf(provider), cache.providers(state))
        assertEquals(1, resolutions)
        assertTrue(cache.contains(state, provider))
        assertFalse(cache.contains(state.copy(revision = 2), provider))
        cache.providers(state.copy(revision = 2))
        cache.providers(state.copy(revision = 2, locales = "ru-RU"))
        cache.providers(state.copy(revision = 2, locales = "ru-RU", density = 480))
        cache.providers(state.copy(revision = 2, locales = "ru-RU", density = 480, eligible = setOf(workSerial)))
        assertEquals(5, resolutions)
        assertTrue(cache.providers(null).isEmpty())
        assertFalse(cache.contains(state, provider))

        val eligible = mutableSetOf(serial)
        val mutableScope = SearchProviderScope(1, "en-US", 320, eligible)
        cache.providers(mutableScope)
        eligible.clear()
        assertFalse(cache.contains(mutableScope, provider))
    }

    @Test
    fun providerResolutionIsCachedAndOnlyCurrentExplicitClicksSendQueries() {
        platform = FakePlatform(serial).apply { host = false }
        var published = true
        var resolutions = 0
        val handed = mutableListOf<Intent>()
        val provider = SearchProvider(
            R.string.drawer_search_action_web,
            android.content.ComponentName(context, SettingsActivity::class.java),
            false,
            ColorDrawable(Color.BLUE),
        )
        injectedProviderCache = SearchProviderCache {
            resolutions++
            if (published) listOf(provider) else emptyList()
        }
        open(LauncherSearchMode.WINDOW, emptyList())
        onDrawer { view ->
            LauncherSearchPreferences(view.context).shortcutsEnabled = false
            view.externalSearchActions = true
            view.onSearchAction = { handed.add(it) }
            view.open(showKeyboard = false)
            view.findViewById<EditText>(R.id.drawer_search).setText("alpha")
        }
        val stale = awaitProvider()
        onDrawer { view ->
            val query = view.findViewById<EditText>(R.id.drawer_search)
            query.setText("a")
            query.setText("al")
            query.setText("beta")
            assertTrue(handed.isEmpty())
        }
        val current = awaitProvider()
        assertEquals("Typing must not resolve providers again", 1, resolutions)
        onDrawer {
            stale.performClick()
            assertTrue(handed.isEmpty())
            current.performClick()
        }
        assertEquals(1, handed.size)
        assertEquals("beta", handed.single().getStringExtra(android.app.SearchManager.QUERY))
        published = false
        onDrawer { view ->
            view.invalidateShortcutSearch()
            current.performClick()
            assertEquals(1, handed.size)
            view.findViewById<EditText>(R.id.drawer_search).setText("gamma")
        }
        assertTrue(until {
            var absent = false
            onDrawer { view -> absent = entries(view).none { it is DrawerEntry.Actions } }
            absent
        })
        assertEquals(2, resolutions)
    }

    @Test
    fun workOnlySearchDoesNotOfferPersonalProviders() {
        platform = FakePlatform(serial).apply { host = false }
        val handed = mutableListOf<Intent>()
        val provider = SearchProvider(
            R.string.drawer_search_action_web,
            android.content.ComponentName(context, SettingsActivity::class.java),
            false,
            ColorDrawable(Color.BLUE),
        )
        injectedProviderCache = SearchProviderCache { listOf(provider) }
        open(LauncherSearchMode.WINDOW, emptyList())
        onDrawer { view ->
            LauncherSearchPreferences(view.context).shortcutsEnabled = false
            view.externalSearchActions = true
            view.onSearchAction = { handed.add(it) }
            view.open(showKeyboard = false)
            view.findViewById<EditText>(R.id.drawer_search).setText("private query")
        }
        val personalProvider = awaitProvider()
        onDrawer { view ->
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.selectWorkTab(true)
            personalProvider.performClick()
            assertTrue(handed.isEmpty())
        }
        assertTrue(until {
            var absent = false
            onDrawer { view -> absent = entries(view).none { it is DrawerEntry.Actions } }
            absent
        })
    }

    @Test
    fun unavailableHostIsDistinctFromAnEmptyResultAndRefreshesOnFocus() {
        platform = FakePlatform(serial).apply {
            host = null
            candidates = listOf(candidate("restored", "Restored action"))
        }
        open(LauncherSearchMode.WINDOW, emptyList())
        onDrawer { view ->
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("Restored")
        }
        assertTrue(until {
            var unavailable = false
            onDrawer { view ->
                unavailable = entries(view).any { it is DrawerEntry.Status } &&
                    entries(view).none { it is DrawerEntry.Shortcut }
            }
            unavailable
        })
        assertEquals(0, platform.queryCalls.get())
        platform.host = true
        onDrawer { view ->
            view.onWindowFocusChanged(false)
            view.onWindowFocusChanged(true)
        }
        assertNotNull(awaitRow("Publisher: Restored action"))
        assertTrue(platform.queryCalls.get() > 0)
    }

    @Test
    fun shortcutSwitchMasksStaleRowsWithoutRemovingTheOwnAppInBothModes() {
        val appLabel = context.packageManager.getActivityInfo(
            android.content.ComponentName(context, HomeActivity::class.java), 0,
        ).loadLabel(context.packageManager).toString()
        val description = context.getString(R.string.search_shortcut_label, appLabel, context.getString(R.string.settings_tab_settings))
        for (mode in LauncherSearchMode.entries) {
            platform = FakePlatform(serial).apply { host = false }
            open(mode, emptyList())
            onDrawer { view ->
                view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).setText(appLabel)
            }
            val stale = awaitRow(description)
            onDrawer { view ->
                LauncherSearchPreferences(view.context).shortcutsEnabled = false
                view.refreshSurfaceStyle()
                stale.performClick()
                assertTrue(localIntents.isEmpty())
                assertEquals(appLabel, view.findViewById<EditText>(R.id.drawer_search).text.toString())
            }
            assertTrue(until {
                var correct = false
                onDrawer { view ->
                    correct = entries(view).none { it is DrawerEntry.Shortcut } &&
                        view.visibleApps.any { it.key.className == HomeActivity::class.java.name }
                }
                correct
            })
            onDrawer { view ->
                LauncherSearchPreferences(view.context).shortcutsEnabled = true
                view.refreshSurfaceStyle()
            }
            assertNotNull(awaitRow(description))
            scenario!!.close()
            scenario = null
        }
    }

    @Test
    fun cachedQueriesEnterAmbiguityRoleLossAndWorkScopeAreFailClosed() {
        platform = FakePlatform(serial).apply {
            candidates = listOf(
                candidate("action", "Tool one action"),
                candidate("single", "Distinctive action"),
                candidate("private", "Tool work secret", user = workSerial),
                candidate("hidden", "Hidden action", packageName = "fixture.hidden"),
            )
        }
        val first = app("one", "Tool one Only")
        val hidden = app("hidden", "Tool hidden Only")
        open(LauncherSearchMode.IMMERSIVE, listOf(first, hidden), setOf(hidden.key))
        onDrawer { view ->
            view.layoutParams = view.layoutParams.apply { width = dp(120) }
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("Tool")
        }
        assertTrue(until {
            var ready = false
            onDrawer { ready = entries(it).any { entry -> entry is DrawerEntry.Shortcut && entry.label == "Tool one action" } }
            ready
        })
        awaitRow("Publisher: Tool one action")
        assertTrue(platform.iconFinished.await(5, TimeUnit.SECONDS))
        val iconBaseline = platform.iconCalls.get()
        val before = platform.queryCalls.get()
        onDrawer { view ->
            val field = view.findViewById<EditText>(R.id.drawer_search)
            field.setText("Tool one")
            typeEnter(view)
            assertTrue("A matching shortcut makes the app result ambiguous", launchedApps.isEmpty())
            field.setText("Only")
            typeEnter(view)
            assertTrue("The hidden second app still counts for Enter", launchedApps.isEmpty())
            field.setText("Tool")
        }
        awaitRow("Publisher: Tool one action")
        assertEquals(iconBaseline, platform.iconCalls.get())
        onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Hidden action") }
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                ready = entries(view).any { entry ->
                    entry is DrawerEntry.Shortcut && entry.label == "Hidden action" &&
                        entry.entry is ShortcutSearchEntry.AndroidShortcut &&
                        entry.entry.key.packageName == "fixture.hidden"
                }
            }
            ready
        })
        onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Distinctive") }
        assertTrue(until {
            var ready = false
            onDrawer { ready = entries(it).any { entry -> entry is DrawerEntry.Shortcut && entry.label == "Distinctive action" } }
            ready
        })
        assertEquals("Typing must filter the cached snapshot", before, platform.queryCalls.get())
        onDrawer { view ->
            val time = SystemClock.uptimeMillis()
            view.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0))
            val field = view.findViewById<EditText>(R.id.drawer_search)
            field.setText("Only")
            view.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0))
            assertTrue(platform.starts.isEmpty())
            assertTrue(launchedApps.isEmpty())
            field.setText("Distinctive")
        }
        assertTrue(until {
            var ready = false
            onDrawer { ready = entries(it).any { entry -> entry is DrawerEntry.Shortcut && entry.label == "Distinctive action" } }
            ready
        })
        onDrawer { typeEnter(it) }
        assertEquals("single", platform.starts.single().shortcutId)
        val expectedHistory = mapOf(ShortcutSearchKey(serial, "fixture.publisher", "single") to SearchUsage(1, 1))
        assertEquals(expectedHistory, runBlocking { shortcutHistory.usageSnapshot() })

        val oldModeRow = awaitRow("Publisher: Distinctive action")
        onDrawer { view ->
            LauncherSearchPreferences(view.context).mode = LauncherSearchMode.WINDOW
            view.openSearch()
            oldModeRow.performClick()
            assertEquals(1, platform.starts.size)
        }
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                ready = entries(view).any { it is DrawerEntry.Shortcut && it.label == "Distinctive action" }
            }
            ready
        })
        val stale = awaitRow("Publisher: Distinctive action")
        platform.host = false
        onDrawer { stale.performClick() }
        assertEquals("Role loss must reject the old row immediately", 1, platform.starts.size)
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                ready = entries(view).none { it is DrawerEntry.Shortcut && it.entry is ShortcutSearchEntry.AndroidShortcut } &&
                    entries(view).any { it is DrawerEntry.Status }
            }
            ready
        })
        platform.host = true
        onDrawer { view ->
            view.onWindowFocusChanged(false)
            view.onWindowFocusChanged(true)
        }
        assertTrue(until {
            var ready = false
            onDrawer { ready = entries(it).any { entry -> entry is DrawerEntry.Shortcut && entry.label == "Distinctive action" } }
            ready
        })
        val personalRow = awaitRow("Publisher: Distinctive action")
        onDrawer { view ->
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.selectWorkTab(true)
            personalRow.performClick()
            assertEquals(1, platform.starts.size)
        }
        assertTrue(until {
            var hiddenFromWork = false
            onDrawer { view -> hiddenFromWork = entries(view).none { it is DrawerEntry.Shortcut } }
            hiddenFromWork
        })
        assertEquals(expectedHistory, runBlocking { shortcutHistory.usageSnapshot() })
    }

    @Test
    fun hiddenTabBarKeepsPersonalShortcutsOutOfWorkAndRejectsStaleRows() {
        platform = FakePlatform(serial).apply {
            candidates = listOf(candidate("personal", "Shared action"), candidate("work", "Shared work action", user = workSerial))
        }
        open(LauncherSearchMode.IMMERSIVE, emptyList())
        onDrawer { view ->
            assertEquals(DrawerTabBarPlacement.NONE, view.tabBarPlacement)
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("Shared")
        }
        val personalRow = awaitRow("Publisher: Shared action")
        onDrawer { view ->
            assertTrue(view.findViewWithTag<View>("drawer:profile-switch").performClick())
            assertTrue(view.workTabActive)
            personalRow.performClick()
            assertTrue(platform.starts.isEmpty())
        }
        assertTrue(until {
            var none = false
            onDrawer { view -> none = entries(view).none { it is DrawerEntry.Shortcut } }
            none
        })
        onDrawer { view -> assertTrue(view.findViewWithTag<View>("drawer:profile-switch").performClick()) }
        assertNotNull(awaitRow("Publisher: Shared action"))
    }

    @Test
    fun onlySuccessfulCurrentPublishedShortcutLaunchesEnterFeedHistory() {
        platform = FakePlatform(serial).apply {
            candidates = listOf(
                candidate("recorded", "Recorded action"),
                candidate("work", "Recorded work action", user = workSerial),
            )
        }
        open(LauncherSearchMode.IMMERSIVE, emptyList())
        onDrawer { view ->
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("Recorded")
        }
        val failedRow = awaitRow("Publisher: Recorded action")
        var failedGeneration = 0L
        onDrawer { view ->
            failedGeneration = entries(view).filterIsInstance<DrawerEntry.Shortcut>()
                .first { it.label == "Recorded action" }.generation
        }
        platform.startSucceeds = false
        onDrawer { failedRow.performClick() }
        assertTrue(runBlocking { shortcutHistory.usageSnapshot() }.isEmpty())

        platform.startSucceeds = true
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                val visibleRow = row(view, "Publisher: Recorded action") as? LinearLayout
                val bound = (visibleRow?.getChildAt(0) as? ImageView)?.tag as? DrawerEntry.Shortcut
                ready = visibleRow?.isShown == true && bound != null && bound.generation != failedGeneration
            }
            ready
        })
        val restoredRow = awaitRow("Publisher: Recorded action")
        onDrawer { restoredRow.performClick() }
        val expectedHistory = mapOf(ShortcutSearchKey(serial, "fixture.publisher", "recorded") to SearchUsage(1, 1))
        assertEquals(expectedHistory, runBlocking { shortcutHistory.usageSnapshot() })

        val oldRow = awaitRow("Publisher: Recorded action")
        onDrawer { view ->
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.selectWorkTab(true)
            oldRow.performClick()
        }
        assertEquals(expectedHistory, runBlocking { shortcutHistory.usageSnapshot() })

        onDrawer { it.selectWorkTab(false) }
        var unavailableRow: View? = null
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                val current = entries(view).filterIsInstance<DrawerEntry.Shortcut>()
                    .firstOrNull { it.label == "Recorded action" }
                val visibleRow = row(view, "Publisher: Recorded action") as? LinearLayout
                val bound = (visibleRow?.getChildAt(0) as? ImageView)?.tag
                if (visibleRow?.isShown == true && current != null && bound === current) {
                    unavailableRow = visibleRow
                    ready = true
                }
            }
            ready
        })
        platform.available = false
        onDrawer { requireNotNull(unavailableRow).performClick() }
        assertEquals(expectedHistory, runBlocking { shortcutHistory.usageSnapshot() })
    }

    @Test
    fun recycledSelfTileClearsOptionsDragAndBadgeAndNormalTileRestoresThem() {
        platform = FakePlatform(serial)
        val normal = app("normal", "Normal app")
        val self = LauncherApp(AppKey("fixture.self.$token", HomeActivity::class.java.name, serial), "Launcher")
        open(LauncherSearchMode.IMMERSIVE, listOf(normal))
        onDrawer { view ->
            val options = mutableListOf<AppKey>()
            val drags = mutableListOf<AppKey>()
            val adapter = DrawerAppsAdapter({}, { app, _ -> options.add(app.key) }, { app, _ -> drags.add(app.key) }, {})
            adapter.canShowOptions = { it.key != self.key }
            adapter.submitList(listOf(DrawerEntry.App(normal)))
            val list = view.findViewById<RecyclerView>(R.id.drawer_list)
            val tile = adapter.onCreateViewHolder(list, adapter.getItemViewType(0)).view as AppIconView
            val parent = view.rootView.findViewById<FrameLayout>(android.R.id.content)
            parent.addView(tile)
            try {
                assertTrue(tile.isAttachedToWindow)
                fun hasLongAction(): Boolean {
                    val node = tile.createAccessibilityNodeInfo()
                    val has = node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }
                    node.recycle()
                    return has
                }
                fun touch(action: Int, time: Long) {
                    val event = MotionEvent.obtain(time, time, action, 1f, 1f, 0)
                    try { tile.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                fun accessibilityLongClick() =
                    tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)

                adapter.bindTile(tile, self)
                assertFalse(tile.isLongClickable)
                assertFalse(hasLongAction())
                assertFalse(tile.performLongClick())
                assertFalse(accessibilityLongClick())

                adapter.bindTile(tile, normal)
                assertTrue(tile.isLongClickable)
                assertTrue(hasLongAction())
                val time = SystemClock.uptimeMillis()
                touch(MotionEvent.ACTION_DOWN, time)
                tile.findViewById<ImageView>(R.id.app_icon).foreground = ColorDrawable(Color.RED)
                assertTrue(tile.notificationDotShowing)

                adapter.bindTile(tile, self)
                assertFalse(tile.isLongClickable)
                assertFalse(hasLongAction())
                assertFalse(tile.notificationDotShowing)
                assertFalse(tile.performLongClick())
                assertFalse(accessibilityLongClick())
                touch(MotionEvent.ACTION_DOWN, time)
                assertFalse(tile.performLongClick())
                assertFalse(accessibilityLongClick())
                touch(MotionEvent.ACTION_CANCEL, time)
                assertTrue(options.isEmpty())
                assertTrue(drags.isEmpty())

                adapter.bindTile(tile, normal)
                assertTrue(tile.isLongClickable)
                assertTrue(hasLongAction())
                assertTrue(tile.performLongClick())
                assertTrue(accessibilityLongClick())
                assertEquals(listOf(normal.key, normal.key), options)
                touch(MotionEvent.ACTION_DOWN, time)
                assertTrue(tile.performLongClick())
                touch(MotionEvent.ACTION_CANCEL, time)
                assertEquals(listOf(normal.key), drags)

                adapter.bindTile(tile, self)
                assertFalse(tile.isLongClickable)
                assertFalse(hasLongAction())
                assertFalse(tile.performLongClick())
                assertFalse(accessibilityLongClick())
                assertEquals(listOf(normal.key, normal.key), options)
                assertEquals(listOf(normal.key), drags)
            } finally {
                parent.removeView(tile)
            }
        }
    }

    @Test
    fun invalidationRejectsOldLoadsIconsAndClicks() {
        val oldLoadGate = CountDownLatch(1)
        platform = FakePlatform(serial).apply {
            candidates = listOf(candidate("old", "Old action"))
            queryGate = oldLoadGate
        }
        open(LauncherSearchMode.WINDOW, emptyList())
        onDrawer { view ->
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("Old")
        }
        assertTrue(platform.queryStarted.await(5, TimeUnit.SECONDS))
        platform.queryGate = null
        platform.candidates = listOf(candidate("new", "New action"), candidate("disabled", "New disabled", enabled = false))
        onDrawer { view ->
            view.findViewById<EditText>(R.id.drawer_search).setText("New")
            VesnaApplication.graph(context).packageChangeMonitor.callback.onShortcutsChanged(
                "fixture.publisher", mutableListOf(), Process.myUserHandle(),
            )
        }
        assertTrue(until {
            var ready = false
            onDrawer { view -> ready = entries(view).any { it is DrawerEntry.Shortcut && it.label == "New action" } }
            ready
        })
        oldLoadGate.countDown()
        onDrawer { view ->
            assertTrue(entries(view).none { it is DrawerEntry.Shortcut && (it.label == "Old action" || it.label == "New disabled") })
        }
        val oldRow = awaitRow("Publisher: New action")
        val iconGate = CountDownLatch(1)
        val iconStarted = CountDownLatch(1)
        val iconFinished = CountDownLatch(1)
        platform.iconGate = iconGate
        platform.iconStarted = iconStarted
        platform.iconFinished = iconFinished
        platform.candidates = listOf(candidate("new", "Renamed action"))
        onDrawer { view ->
            VesnaApplication.graph(context).packageChangeMonitor.callback.onShortcutsChanged(
                "fixture.publisher", mutableListOf(), Process.myUserHandle(),
            )
            oldRow.performClick()
            assertTrue(platform.starts.isEmpty())
            view.findViewById<EditText>(R.id.drawer_search).setText("Renamed")
        }
        assertTrue(until {
            var ready = false
            onDrawer { ready = entries(it).any { entry -> entry is DrawerEntry.Shortcut && entry.label == "Renamed action" } }
            ready
        })
        val renamed = awaitRow("Publisher: Renamed action")
        val image = (renamed as LinearLayout).getChildAt(0) as ImageView
        assertTrue(iconStarted.await(5, TimeUnit.SECONDS))
        access.set(DrawerProfileAccess(emptySet(), false, setOf(serial, workSerial), personalSerial = serial))
        onDrawer { view ->
            view.profileAccessProvider = { access.get() }
            renamed.performClick()
            assertTrue(platform.starts.isEmpty())
            assertNull("Profile invalidation clears old artwork immediately", image.drawable)
        }
        iconGate.countDown()
        assertTrue(iconFinished.await(5, TimeUnit.SECONDS))
        onDrawer { assertNull("Invalidated artwork remains cleared", image.drawable) }
        assertTrue(until {
            var empty = false
            onDrawer { empty = entries(it).none { entry -> entry is DrawerEntry.Shortcut } }
            empty
        })
    }

    @Test
    fun nestedFolderMembersScopeShortcutsAndRejectUnlinkedResults() {
        platform = FakePlatform(serial).apply {
            candidates = listOf(
                candidate("nested", "Scoped nested action"),
                candidate("outside", "Scoped outside action", packageName = "fixture.outside"),
            )
        }
        val nested = LauncherApp(AppKey("fixture.publisher", "Main", serial), "Nested publisher")
        val outside = LauncherApp(AppKey("fixture.outside", "Main", serial), "Outside publisher")
        open(LauncherSearchMode.IMMERSIVE, listOf(nested, outside))
        val child = DrawerFolder(id = "nested:shortcut-child", title = "Child", includedApps = listOf(nested.key))
        val parent = DrawerFolder(id = "nested:shortcut-parent", title = "Parent", folderIds = listOf(child.id))
        val tab = DrawerTab(id = "nested:shortcut-tab", title = "Nested scope", folderIds = listOf(parent.id))
        onDrawer { view ->
            view.groupsStore.update { it.addingFolder(child).addingFolder(parent).addingTab(tab) }
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.open(showKeyboard = false)
        }
        assertTrue(until {
            var found = false
            onDrawer { view ->
                val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                found = (0 until bar.childCount).any { bar.getChildAt(it).tag == tab.id && bar.getChildAt(it).isShown }
            }
            found
        })
        onDrawer { view ->
            val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
            assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == tab.id }.performClick())
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText("Scoped")
        }
        assertTrue(until {
            var labels = emptyList<String>()
            onDrawer { labels = entries(it).filterIsInstance<DrawerEntry.Shortcut>().map { row -> row.label } }
            labels == listOf("Scoped nested action")
        })
        val stale = awaitRow("Publisher: Scoped nested action")
        onDrawer { view ->
            view.groupsStore.update { groups ->
                groups.copy(folders = groups.folders.map { if (it.id == parent.id) it.copy(folderIds = emptyList()) else it })
            }
            stale.performClick()
        }
        assertTrue(platform.starts.isEmpty())
        assertTrue(until {
            var visible = true
            onDrawer { visible = entries(it).any { entry -> entry is DrawerEntry.Shortcut && entry.label == "Scoped nested action" } }
            !visible
        })
    }

    private fun open(mode: LauncherSearchMode, apps: List<LauncherApp>, hidden: Set<AppKey> = emptySet()) {
        check(directory.exists() || directory.mkdirs())
        val sourceContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun startActivity(intent: Intent) { localIntents.add(Intent(intent)) }
        }
        scenario = ActivityScenario.launch(SettingsActivity::class.java).also { current ->
            current.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    private var inflater: LayoutInflater? = null
                    override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
                        inflater ?: LayoutInflater.from(activity).cloneInContext(this).also { inflater = it }
                    } else super.getSystemService(name)
                    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                        val fixture = "shortcut-drawer-$token-$name"
                        names.add(fixture)
                        return context.getSharedPreferences(fixture, mode)
                    }
                }
                LauncherSearchPreferences(isolated).apply {
                    this.mode = mode
                    shortcutsEnabled = true
                    limitAppsToOneRow = true
                    microresultsEnabled = true
                }
                drawer = DrawerView(isolated).apply {
                    injectedProviderCache?.let { providerCache = it }
                    groupsStore = DrawerGroupsStore(File(directory, "groups.json"))
                    profileAccessProvider = { access.get() }
                    shortcutSource = ShortcutSearchSource(sourceContext, platform)
                    shortcutHistory = this@DrawerShortcutSearchTest.shortcutHistory
                    onAppClick = { launchedApps.add(it.key); true }
                }
                activity.findViewById<FrameLayout>(android.R.id.content)
                    .addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                drawer.submitApps(apps, hidden)
            }
        }
        assertTrue(until {
            var ready = false
            onDrawer { ready = serial in it.eligibleProfileSerials && it.workProfileUserSerial == workSerial }
            ready
        })
    }

    private fun onDrawer(block: (DrawerView) -> Unit) = requireNotNull(scenario).onActivity { block(drawer) }
    private fun entries(view: DrawerView): List<DrawerEntry> =
        (view.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter).currentList
    private fun row(view: DrawerView, description: String): View? {
        val list = view.findViewById<RecyclerView>(R.id.drawer_list)
        return (0 until list.childCount).map(list::getChildAt).firstOrNull { it.contentDescription?.toString() == description }
    }
    private fun awaitProvider(): View {
        var found: View? = null
        val description = context.getString(R.string.drawer_search_action_web)
        fun find(view: View): View? {
            if (view.isShown && view.contentDescription?.toString() == description) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        assertTrue(until {
            onDrawer { view ->
                val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                val position = entries(view).indexOf(DrawerEntry.Actions)
                if (position >= 0) list.scrollToPosition(position)
                found = (list.adapter as DrawerAppsAdapter).actionsView?.let(::find)
            }
            found != null
        })
        return requireNotNull(found)
    }
    private fun awaitRow(description: String): View {
        var found: View? = null
        assertTrue(until {
            onDrawer { view ->
                val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                val position = entries(view).indexOfFirst {
                    it is DrawerEntry.Shortcut &&
                        context.getString(R.string.search_shortcut_label, it.entry.publisherLabel, it.label) == description
                }
                if (position >= 0) list.scrollToPosition(position)
                found = row(view, description)?.takeIf { it.isShown }
            }
            found != null
        })
        return requireNotNull(found)
    }
    private fun app(id: String, label: String) = LauncherApp(AppKey("fixture.$id", "Main", serial), label)
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density + 0.5f).toInt()
    private fun typeEnter(view: View) {
        val time = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0))
        view.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0))
    }
    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private class FakePlatform(private val serial: Long) : ShortcutSearchPlatform {
        @Volatile var host: Boolean? = true
        @Volatile var available = true
        @Volatile var startSucceeds = true
        @Volatile var candidates = emptyList<ShortcutSearchCandidate>()
        @Volatile var queryGate: CountDownLatch? = null
        @Volatile var iconGate: CountDownLatch? = null
        @Volatile var iconStarted = CountDownLatch(1)
        @Volatile var iconFinished = CountDownLatch(1)
        val queryStarted = CountDownLatch(1)
        val queryCalls = AtomicInteger()
        val iconCalls = AtomicInteger()
        val starts = CopyOnWriteArrayList<ShortcutSearchKey>()
        override fun currentUserSerial(): Long = serial
        override fun isCurrentUserAvailable() = available
        override fun canQueryCurrentUser() = true
        override fun hasHostPermission(): Boolean? = host
        override fun query(userSerial: Long, flags: Int): List<ShortcutSearchCandidate> {
            queryCalls.incrementAndGet()
            val result = candidates
            val gate = queryGate
            queryStarted.countDown()
            gate?.await(5, TimeUnit.SECONDS)
            return result
        }
        override fun publisherLabel(packageName: String): String = "Publisher"
        override fun shortcutIcon(candidate: ShortcutSearchCandidate, density: Int): Drawable {
            iconCalls.incrementAndGet()
            val gate = iconGate
            val started = iconStarted
            val finished = iconFinished
            started.countDown()
            gate?.await(5, TimeUnit.SECONDS)
            finished.countDown()
            return ColorDrawable(Color.BLUE)
        }
        override fun publisherIcon(packageName: String): Drawable? = null
        override fun startShortcut(key: ShortcutSearchKey): Boolean { starts.add(key); return startSucceeds }
    }

    private fun candidate(
        id: String,
        label: String,
        enabled: Boolean = true,
        user: Long = serial,
        packageName: String = "fixture.publisher",
    ) = ShortcutSearchCandidate(
            ShortcutSearchKey(user, packageName, id), label, null, null, enabled,
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC,
        )
}
