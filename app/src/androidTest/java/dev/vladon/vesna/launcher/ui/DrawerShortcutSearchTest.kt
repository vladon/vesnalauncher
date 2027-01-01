package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.CalendarContract
import android.text.TextUtils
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
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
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
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.ThemeTimeSource
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.LocalTime
import java.time.ZonedDateTime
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
    private val directory = File(context.cacheDir, "shortcut-drawer-$token").apply { check(mkdirs()) }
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
    fun drawerChipsRankSuccessfulShortcutsAndRejectHiddenOrStaleTargets() {
        val first = candidate("route", "Route")
        val second = candidate("save", "Save")
        val hidden = candidate("hidden", "Secret", packageName = "fixture.hidden")
        val app = app("publisher", "Publisher")
        val secret = app("hidden", "Private")
        platform = FakePlatform(serial).apply {
            candidates = listOf(second, first, hidden, candidate("unused", "Unused"))
        }
        listOf(hidden, first, first, second).forEach { shortcutHistory.recordSuccessfulLaunch(it.key) }
        open(LauncherSearchMode.IMMERSIVE, listOf(app, secret), setOf(secret.key))
        onDrawer { view ->
            view.closeOnLaunch = { false }
            view.open(showKeyboard = false)
        }
        fun chips(view: DrawerView) = view.findViewById<LinearLayout>(R.id.drawer_shortcut_chips)
        fun ready() = until {
            var shown = false
            onDrawer { view ->
                val row = chips(view) ?: return@onDrawer
                shown = row.isShown && row.childCount == 2 && row.height >= dp(48) &&
                    (row.getChildAt(0) as TextView).text == "Route" && (row.getChildAt(1) as TextView).text == "Save" &&
                    (0..1).all { index ->
                        val chip = row.getChildAt(index) as TextView
                        val art = chip.compoundDrawablesRelative[0]?.bounds
                        chip.height >= dp(48) && art?.width() == dp(24) && art.height() == dp(24)
                    }
            }
            shown
        }
        assertTrue("Visible publishers' used shortcuts must show icons and labels, most frequent first", ready())
        onDrawer { view ->
            val chip = chips(view).getChildAt(0)
            assertEquals("Publisher: Route", chip.contentDescription.toString())
            assertTrue(chip.isFocusable && chip.isClickable)
            chip.performClick()
            assertEquals(listOf(first.key), platform.starts.toList())
            DrawerPreferences(view.context).showFrequentShortcuts = false
            view.refreshSurfaceStyle()
            assertEquals(0, chips(view).childCount)
            chip.performClick()
            assertEquals(listOf(first.key), platform.starts.toList())
            DrawerPreferences(view.context).showFrequentShortcuts = true
            view.refreshSurfaceStyle()
        }
        assertTrue("Turning suggestions back on keeps history", ready())
        onDrawer { it.openSearch() }
        assertTrue("Blank immersive search offers the same eligible shortcuts", ready())
        onDrawer { view ->
            val chip = chips(view).getChildAt(1)
            view.findViewById<EditText>(R.id.drawer_search).setText("Route")
            assertEquals(0, chips(view).childCount)
            chip.performClick()
            assertEquals(listOf(first.key), platform.starts.toList())
            view.findViewById<EditText>(R.id.drawer_search).setText("")
        }
        assertTrue(ready())
        onDrawer { view ->
            platform.host = false
            chips(view).getChildAt(1).performClick()
            assertEquals(0, chips(view).childCount)
            assertEquals(listOf(first.key), platform.starts.toList())
        }
    }

    @Test
    fun savedCardActionsRespectTheCurrentQueryAndHiddenPublishers() {
        val owner = app("owner", "Planner")
        val maps = app("maps", "Maps")
        val publisher = app("publisher", "Publisher")
        val hidden = app("hidden", "Hidden")
        val shortcut = candidate("route", "Directions")
        platform = FakePlatform(serial).apply { candidates = listOf(shortcut) }
        open(LauncherSearchMode.IMMERSIVE, listOf(owner, maps, publisher, hidden), setOf(hidden.key))
        onDrawer { view ->
            val store = FeedCards(view.context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
            store.save(listOf(FeedCard("Plans", listOf(maps.key, publisher.key.copy(shortcutId = "route"), hidden.key), owner.key)))
            view.onEditAppCard = { error("An action must not edit its card") }
            view.closeOnLaunch = { false }
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(owner.label)
        }
        assertTrue("Only the visible app and the live shortcut are offered in saved order", until {
            var ready = false
            onDrawer { ready = actions(it).map { button -> button.text.toString() } == listOf("Maps", "Publisher: Directions") }
            ready
        })
        onDrawer { view ->
            val buttons = actions(view)
            assertTrue(buttons.all { it.isFocusable && it.height >= dp(48) })
            buttons[0].performClick()
            buttons[1].performClick()
            assertEquals(listOf(maps.key), launchedApps)
            assertEquals(listOf(shortcut.key), platform.starts.toList())
            view.findViewById<EditText>(R.id.drawer_search).setText("Missing")
            buttons.forEach { it.performClick() }
            assertEquals(listOf(maps.key), launchedApps)
            assertEquals(listOf(shortcut.key), platform.starts.toList())
        }
    }

    @Test
    fun savedCardHoursRefreshOnlyAtBoundariesAndRejectExpiredClicks() {
        val owner = app("owner", "Planner")
        val maps = app("maps", "Maps")
        val other = app("other", "Other")
        platform = FakePlatform(serial)
        open(LauncherSearchMode.IMMERSIVE, listOf(owner, maps, other))
        val utc = ZoneId.of("UTC")
        var now = ZonedDateTime.of(LocalDate.of(2024, 1, 7), LocalTime.of(9, 0), utc)
        val zonedClock = ThemeTimeSource.nowZoned
        try {
            ThemeTimeSource.nowZoned = { now }
            onDrawer { view ->
                val store = FeedCards(view.context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
                assertTrue(store.save(listOf(
                    FeedCard("Plans", listOf(maps.key), owner.key, FeedCardHours(540, 600, setOf(DayOfWeek.MONDAY))),
                    FeedCard("Duplicate", listOf(other.key), owner.key),
                )))
                view.onEditAppCard = { error("An action must not edit its card") }
                view.closeOnLaunch = { false }
                view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).setText(owner.label)
                view.refreshCardHours()
                assertTrue("Monday-only actions stay hidden on Sunday", actions(view).isEmpty())
                view.findViewById<EditText>(R.id.drawer_search).setText("Plans")
            }
            val heading = context.getString(R.string.feed_card_result_label, "Plans")
            assertTrue(until {
                var ready = false
                onDrawer { view ->
                    ready = actions(view).map { button -> button.text.toString() } == listOf(owner.label, maps.label) &&
                        view.descendants.filterIsInstance<TextView>().any { it.text.toString() == heading }
                }
                ready
            })
            onDrawer { view ->
                actions(view).single { it.text.toString() == maps.label }.performClick()
                view.findViewById<EditText>(R.id.drawer_search).setText(owner.label)
            }
            onDrawer { view ->
                now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(8, 59), utc)
                view.refreshCardHours()
                assertTrue("Action stays hidden before its scheduled start", actions(view).isEmpty())
                now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(9, 0), utc)
                view.refreshCardHours()
            }
            fun mapsShown() = until {
                var shown = false
                onDrawer { shown = actions(it).singleOrNull()?.text?.toString() == maps.label }
                shown
            }
            assertTrue(mapsShown())
            onDrawer { view ->
                val button = actions(view).single()
                now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(9, 59), utc)
                view.refreshCardHours()
                assertTrue(button === actions(view).single())
                now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(10, 0), utc)
                button.performClick()
                assertEquals(listOf(maps.key), launchedApps)
                view.refreshCardHours()
                assertTrue("A duplicate must not take over", actions(view).isEmpty())
                assertEquals(owner.label, view.findViewById<EditText>(R.id.drawer_search).text.toString())
                now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(9, 0), utc)
                view.refreshCardHours()
            }
            assertTrue(mapsShown())
            onDrawer { actions(it).single().performClick() }
            assertEquals(listOf(maps.key, maps.key), launchedApps)
        } finally {
            ThemeTimeSource.nowZoned = zonedClock
        }
    }

    @Test
    fun hiddenOnlyMatchingCardDoesNotSuppressUniqueAppQuickLaunch() {
        val owner = app("owner", "Planner")
        val hidden = app("hidden", "Secret")
        platform = FakePlatform(serial)
        open(LauncherSearchMode.IMMERSIVE, listOf(owner, hidden), setOf(hidden.key))
        onDrawer { view ->
            val store = FeedCards(view.context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
            assertTrue(store.save(listOf(FeedCard(owner.label, listOf(hidden.key), hidden.key))))
            view.openSearch()
            val field = view.findViewById<EditText>(R.id.drawer_search)
            field.setText(owner.label)
        }
        assertTrue(until {
            var ready = false
            onDrawer { view -> ready = entries(view).any { it is DrawerEntry.App && it.app.key == owner.key } }
            ready
        })
        onDrawer { view -> typeEnter(view) }
        assertEquals(listOf(owner.key), launchedApps)
    }

    @Test
    fun cardGroupingMatchesPackageAndProfileAndKeepsUnmatchedRows() {
        fun shortcut(candidate: ShortcutSearchCandidate) = DrawerEntry.Shortcut(
            ShortcutSearchEntry.AndroidShortcut(candidate.key, requireNotNull(candidate.shortLabel), "Publisher", null, candidate),
            "Publisher", "apps", 1L, true, false,
        )
        fun grouped(apps: List<DrawerEntry>, shortcuts: List<DrawerEntry.Shortcut>): List<DrawerEntry> =
            buildList { addCardShortcuts(apps, shortcuts) }
        val personal = app("publisher", "Publisher")
        val work = personal.copy(key = personal.key.copy(userSerial = workSerial))
        val first = shortcut(candidate("first", "First"))
        val second = shortcut(candidate("second", "Second"))
        val otherPackage = shortcut(candidate("other", "Other", packageName = "fixture.other"))
        val otherProfile = shortcut(candidate("work", "Work", user = workSerial))
        val local = DrawerEntry.Shortcut(
            ShortcutSearchEntry.LocalSettings(serial, personal.key.packageName, "Settings", "Publisher", android.content.ComponentName("fixture.publisher", "Settings")),
            "Publisher", "apps", 1L, true, false,
        )
        val shortcuts = listOf(otherPackage, first, otherProfile, second, local)
        val personalCard = DrawerEntry.App(personal, asCard = true)
        assertEquals(
            listOf(
                personalCard.copy(hasGroupedShortcuts = true),
                first.copy(cardPosition = ShortcutCardPosition.MIDDLE),
                second.copy(cardPosition = ShortcutCardPosition.LAST),
                otherPackage, otherProfile, local,
            ),
            grouped(listOf(personalCard), shortcuts),
        )
        val workCard = DrawerEntry.App(work, asCard = true)
        assertEquals(
            listOf(
                workCard.copy(hasGroupedShortcuts = true),
                otherProfile.copy(cardPosition = ShortcutCardPosition.LAST),
                otherPackage, first, second, local,
            ),
            grouped(listOf(workCard), shortcuts),
        )
        val tile = DrawerEntry.App(personal)
        assertEquals(listOf(tile) + shortcuts, grouped(listOf(tile), shortcuts))
        assertEquals(shortcuts, grouped(emptyList(), shortcuts))
    }

    @Test
    fun groupedCardShortcutsRemainAccessibleAndRejectStaleClicksInBothSearchModes() {
        for (mode in LauncherSearchMode.entries) {
            val publisher = app("publisher", "Publisher")
            val first = candidate("compose", "Compose a new message with a very long label")
            val second = candidate("other-action", "Another action")
            val unrelated = candidate("unrelated", "Unrelated action", packageName = "fixture.other")
            val iconGate = CountDownLatch(1)
            platform = FakePlatform(serial).apply {
                candidates = listOf(unrelated, first, second)
                this.iconGate = iconGate
            }
            open(mode, listOf(publisher))
            onDrawer { view ->
                view.onEditAppCard = {}
                view.closeOnLaunch = { false }
                view.layoutDirection = View.LAYOUT_DIRECTION_RTL
                view.layoutParams = view.layoutParams.apply { width = dp(240) }
                view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).setText("Publisher")
            }
            assertTrue(until {
                var ready = false
                onDrawer { view ->
                    val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                    val results = entries(view)
                    val card = results.getOrNull(0) as? DrawerEntry.App
                    val firstRow = results.getOrNull(1) as? DrawerEntry.Shortcut
                    val secondRow = results.getOrNull(2) as? DrawerEntry.Shortcut
                    val lastRow = results.getOrNull(3) as? DrawerEntry.Shortcut
                    ready = card?.hasGroupedShortcuts == true &&
                        (firstRow?.entry as? ShortcutSearchEntry.AndroidShortcut)?.key == first.key &&
                        firstRow?.cardPosition == ShortcutCardPosition.MIDDLE &&
                        (secondRow?.entry as? ShortcutSearchEntry.AndroidShortcut)?.key == second.key &&
                        secondRow?.cardPosition == ShortcutCardPosition.LAST &&
                        (lastRow?.entry as? ShortcutSearchEntry.AndroidShortcut)?.key == unrelated.key &&
                        lastRow?.cardPosition == ShortcutCardPosition.STANDALONE &&
                        (list.findViewHolderForAdapterPosition(0)?.itemView?.width ?: 0) > 0 &&
                        (list.findViewHolderForAdapterPosition(1)?.itemView?.width ?: 0) > 0
                }
                ready
            })
            assertTrue(platform.iconStarted.await(5, TimeUnit.SECONDS))
            val description = "Publisher: ${first.shortLabel}"
            var previousTouchMode = true
            lateinit var oldIcon: ImageView
            onDrawer { view ->
                val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                val card = requireNotNull(list.findViewHolderForAdapterPosition(0)).itemView as AppIconView
                val shortcut = requireNotNull(list.findViewHolderForAdapterPosition(1)).itemView as LinearLayout
                val label = shortcut.getChildAt(1) as TextView
                oldIcon = shortcut.getChildAt(0) as ImageView
                assertEquals(card.left, shortcut.left)
                assertEquals(card.right, shortcut.right)
                assertEquals(card.bottom, shortcut.top)
                assertEquals(View.LAYOUT_DIRECTION_RTL, shortcut.layoutDirection)
                assertTrue(shortcut.width >= dp(48) && shortcut.height >= dp(48))
                assertTrue(shortcut.isFocusable && shortcut.isClickable)
                assertEquals(first.shortLabel, label.text.toString())
                assertEquals(1, label.maxLines)
                assertEquals(TextUtils.TruncateAt.END, label.ellipsize)
                val node = shortcut.createAccessibilityNodeInfo()
                assertEquals(description, node.contentDescription.toString())
                assertTrue(node.isClickable)
                node.recycle()
                val cardFill = ((card.background as LayerDrawable).getDrawable(0) as GradientDrawable).color!!.defaultColor
                val shortcutFill = ((shortcut.background as LayerDrawable).getDrawable(0) as GradientDrawable).color!!.defaultColor
                assertEquals(cardFill, shortcutFill)
                assertTrue(ColorUtils.calculateContrast(label.currentTextColor, shortcutFill) >= 4.5)
                val edit = card.getChildAt(card.childCount - 1)
                assertTrue(edit.isFocusable && edit.isClickable && edit.width >= dp(48) && edit.height >= dp(48))
                typeEnter(view)
                assertTrue(launchedApps.isEmpty() && platform.starts.isEmpty())
                previousTouchMode = view.isInTouchMode
            }
            try {
                instrumentation.setInTouchMode(false)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                instrumentation.waitForIdleSync()
                onDrawer { view ->
                    val shortcut = requireNotNull(row(view, description)) as LinearLayout
                    assertTrue(shortcut.requestFocus())
                    val label = shortcut.getChildAt(1) as TextView
                    assertTrue(ColorUtils.calculateContrast(label.currentTextColor, view.context.vesnaPaletteColor(R.attr.home_control_surface)) >= 4.5)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                instrumentation.waitForIdleSync()
                assertEquals(listOf(first.key), platform.starts.toList())
                onDrawer { view ->
                    val stale = requireNotNull(row(view, description))
                    view.findViewById<EditText>(R.id.drawer_search).setText("No matching fixture")
                    stale.performClick()
                    assertEquals(listOf(first.key), platform.starts.toList())
                    assertNull(oldIcon.drawable)
                }
                iconGate.countDown()
                assertTrue(platform.iconFinished.await(5, TimeUnit.SECONDS))
                onDrawer { view ->
                    assertNull(oldIcon.drawable)
                    view.findViewById<EditText>(R.id.drawer_search).setText("Compose")
                }
                val standalone = awaitRow(description) as LinearLayout
                onDrawer { view ->
                    val entry = entries(view).filterIsInstance<DrawerEntry.Shortcut>().single()
                    assertEquals(ShortcutCardPosition.STANDALONE, entry.cardPosition)
                    val params = standalone.layoutParams as RecyclerView.LayoutParams
                    assertEquals(0, params.leftMargin)
                    assertEquals(0, params.rightMargin)
                    assertEquals(description, (standalone.getChildAt(1) as TextView).text.toString())
                    assertTrue(standalone.isFocusable && standalone.isClickable)
                    view.findViewById<EditText>(R.id.drawer_search).setText("Publisher")
                }
                val current = awaitRow(description)
                platform.host = false
                onDrawer { current.performClick() }
                assertEquals(listOf(first.key), platform.starts.toList())
            } finally {
                iconGate.countDown()
                instrumentation.setInTouchMode(previousTouchMode)
            }
            scenario!!.close()
            scenario = null
        }
    }

    @Test
    fun fullSpanRowsFollowUntruncatedAppsAndPrecedeCalculatorInBothModes() { for (mode in LauncherSearchMode.entries) {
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
    } }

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
        // The adapter can still expose the previous, now masked, result for the same query.
        awaitRow("Publisher: Distinctive action")
        onDrawer { view ->
            val field = view.findViewById<EditText>(R.id.drawer_search)
            val switch = view.findViewWithTag<View>("drawer:profile-switch")
            assertTrue("Profile switch squeezed the editor to ${field.width}px", field.width >= dp(48))
            assertTrue("No room for the query", field.width > field.compoundPaddingLeft + field.compoundPaddingRight)
            assertTrue(switch.isShown && switch.width >= dp(48))
            assertTrue("Changing the query while Enter is held must keep focus in search", field.hasFocus())
            typeEnter(view)
        }
        assertEquals(listOf(ShortcutSearchKey(serial, "fixture.publisher", "single")), platform.starts.toList())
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
    fun narrowProfileSearchKeepsClearAndCloseReachableInBothModes() {
        for (mode in LauncherSearchMode.entries) {
            platform = FakePlatform(serial)
            open(mode, emptyList())
            onDrawer { view ->
                view.layoutDirection = View.LAYOUT_DIRECTION_RTL
                view.layoutParams = view.layoutParams.apply { width = dp(120) }
                view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).setText("narrow")
            }
            assertTrue(until {
                var ready = false
                onDrawer { view ->
                    val close = view.findViewById<View>(R.id.drawer_close)
                    ready = view.width == dp(120) && close.contentDescription == context.getString(R.string.drawer_clear_search)
                }
                ready
            })
            onDrawer { view ->
                val field = view.findViewById<EditText>(R.id.drawer_search)
                val switch = view.findViewWithTag<View>("drawer:profile-switch")
                val close = view.findViewById<View>(R.id.drawer_close)
                for (control in listOf(field, switch, close)) {
                    val rect = android.graphics.Rect()
                    val visible = control.getGlobalVisibleRect(rect)
                    assertTrue("$mode: ${control.javaClass.simpleName} target is $rect", visible && rect.width() >= dp(48) && rect.height() >= dp(48))
                }
                assertTrue(field.hasFocus() && field.width > field.compoundPaddingLeft + field.compoundPaddingRight)
                assertTrue(close.performClick())
                assertTrue(view.isOpen && field.text.isEmpty() && field.hasFocus())
                assertEquals(context.getString(R.string.drawer_close), close.contentDescription)
                assertTrue(close.performClick())
                assertFalse(view.isOpen)
            }
            scenario!!.close()
            scenario = null
        }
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

    @Test
    fun calendarSearchAppearsAndDisappearsInDrawerAndHomeSearch() {
        val title = context.getString(R.string.feed_calendar_title)
        val matchingApp = app("calendar", title)
        for (mode in listOf(LauncherSearchMode.IMMERSIVE, LauncherSearchMode.WINDOW, null)) {
            platform = FakePlatform(serial).apply { host = false }
            open(mode ?: LauncherSearchMode.IMMERSIVE, listOf(matchingApp))
            var connects = 0
            onDrawer { view ->
                LauncherSearchPreferences(view.context).shortcutsEnabled = false
                view.refreshSurfaceStyle()
                view.onConnectCalendar = { connects++ }
                view.layoutDirection = View.LAYOUT_DIRECTION_RTL
                if (mode == null) view.open(showKeyboard = false) else view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).setText(title)
            }
            val card = awaitCalendar()
            var previousTouchMode = true
            onDrawer { view ->
                assertTrue(view.visibleApps.any { it.key == matchingApp.key })
                assertEquals(0, connects)
                val ignore = card.actionButton(R.string.search_calendar_ignore)
                assertTrue(ignore.isFocusable && ignore.isClickable)
                assertTrue(ignore.height >= dp(48))
                assertEquals(android.widget.Button::class.java.name, ignore.accessibilityClassName)
                val connect = card.actionButton(R.string.search_calendar_connect)
                assertTrue(connect.isFocusable && connect.isClickable)
                assertTrue(connect.height >= dp(48))
                assertTrue(ignore.left >= connect.right)
                assertTrue(ignore.width >= dp(48) && connect.width >= dp(48))
                assertEquals(View.LAYOUT_DIRECTION_RTL, connect.layoutDirection)
                val fill = (card.background as GradientDrawable).color!!.defaultColor
                assertTrue(ColorUtils.calculateContrast(connect.currentTextColor, fill) >= 4.5)
                previousTouchMode = view.isInTouchMode
            }
            try {
                instrumentation.setInTouchMode(false)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                instrumentation.waitForIdleSync()
                val currentCard = awaitCalendar()
                onDrawer { view ->
                    assertTrue(view.hasWindowFocus())
                    assertFalse(view.isInTouchMode)
                    val connect = currentCard.actionButton(R.string.search_calendar_connect)
                    assertTrue(connect.requestFocus())
                    assertTrue(connect.isFocused)
                    assertTrue(ColorUtils.calculateContrast(connect.currentTextColor, view.context.vesnaPaletteColor(R.attr.home_control_surface)) >= 4.5)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                instrumentation.waitForIdleSync()
                onDrawer { view -> assertTrue(requireNotNull(calendar(view)).actionButton(R.string.feed_calendar_new_event).isFocused) }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                instrumentation.waitForIdleSync()
                onDrawer { view ->
                    assertTrue(requireNotNull(calendar(view)).actionButton(R.string.search_calendar_connect).isFocused)
                    assertEquals(0, connects)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
                instrumentation.waitForIdleSync()
                onDrawer { view ->
                    assertEquals(1, connects)
                    view.findViewById<EditText>(R.id.drawer_search).setText("unrelated fixture")
                    assertNull(calendar(view))
                    view.findViewById<EditText>(R.id.drawer_search).setText("")
                    assertNull(calendar(view))
                    assertEquals(1, connects)
                }
            } finally {
                instrumentation.setInTouchMode(previousTouchMode)
            }
            scenario!!.close()
            scenario = null
        }
    }

    @Test
    fun calendarIgnoreOnlyDismissesTheCurrentQueryAndRejectsStaleActions() {
        platform = FakePlatform(serial).apply { host = false }
        val title = context.getString(R.string.feed_calendar_title)
        val matchingApp = app("calendar", title)
        open(LauncherSearchMode.WINDOW, listOf(matchingApp))
        var connects = 0
        onDrawer { view ->
            LauncherSearchPreferences(view.context).shortcutsEnabled = false
            view.refreshSurfaceStyle()
            view.onConnectCalendar = { connects++ }
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
        }
        val card = awaitCalendar()
        lateinit var ignore: TextView
        lateinit var connect: TextView
        onDrawer { view ->
            ignore = card.actionButton(R.string.search_calendar_ignore)
            connect = card.actionButton(R.string.search_calendar_connect)
            assertTrue(ignore.performClick())
            assertNull(calendar(view))
            assertEquals(title, view.findViewById<EditText>(R.id.drawer_search).text.toString())
            assertEquals(0, connects)
            assertFalse(FeedCalendarConsent(view.context, CalendarConsentScope.SEARCH).isConnected())
        }
        assertTrue(until {
            var onlyApp = false
            onDrawer { view -> onlyApp = (entries(view).singleOrNull() as? DrawerEntry.App)?.app?.key == matchingApp.key }
            onlyApp
        })
        onDrawer { view ->
            view.submitApps(listOf(matchingApp))
            assertNull(calendar(view))
            val query = view.findViewById<EditText>(R.id.drawer_search)
            query.text.clear()
            query.setText(title)
        }
        val fresh = awaitCalendar()
        onDrawer { view ->
            ignore.performClick()
            connect.performClick()
            assertEquals(0, connects)
            assertTrue(calendar(view) === fresh)
            assertTrue(fresh.actionButton(R.string.search_calendar_ignore).performClick())
            assertNull(calendar(view))
            view.findViewById<EditText>(R.id.drawer_search).setText(title.dropLast(1))
        }
        val partial = awaitCalendar()
        onDrawer { view ->
            val stale = partial.actionButton(R.string.search_calendar_ignore)
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
            stale.performClick()
            assertNotNull(calendar(view))
            assertEquals(0, connects)
        }
    }

    @Test
    fun calendarSearchRejectsWorkAndUnavailableProfileScopes() {
        platform = FakePlatform(serial).apply { host = false }
        val title = context.getString(R.string.feed_calendar_title)
        open(LauncherSearchMode.IMMERSIVE, listOf(app("calendar", title)))
        var connects = 0
        onDrawer { view ->
            LauncherSearchPreferences(view.context).shortcutsEnabled = false
            view.refreshSurfaceStyle()
            view.onConnectCalendar = { connects++ }
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
        }
        val staleWorkButton = awaitCalendar().actionButton(R.string.search_calendar_connect)
        onDrawer { view ->
            view.selectWorkTab(true)
            assertNull(calendar(view))
            staleWorkButton.performClick()
            assertEquals(0, connects)
            view.selectWorkTab(false)
        }
        val staleLockedButton = awaitCalendar().actionButton(R.string.search_calendar_connect)
        access.set(DrawerProfileAccess(emptySet(), false, setOf(serial, workSerial), personalSerial = serial))
        onDrawer { view ->
            view.profileAccessProvider = { access.get() }
            assertNull(calendar(view))
            staleLockedButton.performClick()
            assertEquals(0, connects)
        }
    }

    @Test
    fun calendarSearchRespectsPersonalAndWorkOnlyCustomTabs() {
        platform = FakePlatform(serial).apply { host = false }
        val title = context.getString(R.string.feed_calendar_title)
        val personal = app("calendar", title)
        val work = LauncherApp(AppKey("fixture.work", "Main", workSerial), title)
        val personalTab = DrawerTab(id = "calendar-personal", title = "Personal", apps = listOf(personal.key), keepAppsInMain = true)
        val workTab = DrawerTab(id = "calendar-work", title = "Work only", apps = listOf(work.key), keepAppsInMain = true)
        open(LauncherSearchMode.IMMERSIVE, listOf(personal, work))
        onDrawer { view ->
            LauncherSearchPreferences(view.context).shortcutsEnabled = false
            view.refreshSurfaceStyle()
            view.groupsStore.update { it.addingTab(personalTab).addingTab(workTab) }
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
        }
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                ready = (0 until bar.childCount).any { bar.getChildAt(it).tag == workTab.id }
            }
            ready
        })
        awaitCalendar()
        onDrawer { view ->
            val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
            assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == workTab.id }.performClick())
            assertNull(calendar(view))
            assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == personalTab.id }.performClick())
        }
        awaitCalendar()
    }

    @Test
    fun calendarCardDoesNotDisableUniqueAppQuickLaunch() {
        platform = FakePlatform(serial).apply { host = false }
        val title = context.getString(R.string.feed_calendar_title)
        val matchingApp = app("calendar", title)
        open(LauncherSearchMode.WINDOW, listOf(matchingApp))
        var connects = 0
        onDrawer { view ->
            LauncherSearchPreferences(view.context).shortcutsEnabled = false
            view.refreshSurfaceStyle()
            view.onConnectCalendar = { connects++ }
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
        }
        awaitCalendar()
        onDrawer { typeEnter(it) }
        assertEquals(listOf(matchingApp.key), launchedApps)
        assertEquals(0, connects)
    }

    @Test
    fun calendarCardGroupsWithoutSuppressingSameNamedActions() {
        val title = context.getString(R.string.feed_calendar_title)
        val event = context.getString(R.string.feed_calendar_new_event)
        val createEvent = context.getString(R.string.search_calendar_create_event)
        val app = app("calendar", title)
        val published = candidate("event", event, packageName = app.key.packageName)
        for (mode in LauncherSearchMode.entries) {
            platform = FakePlatform(serial).apply { publisher = title; candidates = listOf(published) }
            open(mode, listOf(app))
            var connects = 0
            onDrawer { view ->
                FeedCards(view.context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
                    .save(listOf(FeedCard(title, listOf(app.key.copy(shortcutId = "event")), app.key)))
                view.calendarAppHandlesInsert = { it == app.key.packageName }
                view.onEditAppCard = {}
                view.onConnectCalendar = { connects++ }
                view.closeOnLaunch = { false }
                view.layoutDirection = View.LAYOUT_DIRECTION_RTL
                view.openSearch()
                view.findViewById<EditText>(R.id.drawer_search).setText(title)
            }
            assertTrue(until {
                var ready = false
                onDrawer { view ->
                    val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                    list.scrollToPosition(0)
                    val results = entries(view)
                    val shortcut = row(view, "$title: $event")
                    val card = calendar(view)
                    ready = list.itemAnimator?.isRunning != true &&
                        (results.firstOrNull() as? DrawerEntry.App)?.hasGroupedShortcuts == true &&
                        (results.getOrNull(1) as? DrawerEntry.Shortcut)?.cardPosition == ShortcutCardPosition.MIDDLE &&
                        results.getOrNull(2) == DrawerEntry.Actions && shortcut?.isShown == true &&
                        card?.isShown == true && card.descendants.filterIsInstance<TextView>().any { it.isShown && it.text.toString() == createEvent }
                }
                ready
            })
            onDrawer { view ->
                val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                val appCard = requireNotNull(list.findViewHolderForAdapterPosition(0)).itemView
                val shortcut = requireNotNull(row(view, "$title: $event"))
                val card = requireNotNull(calendar(view))
                val appBounds = IntArray(2).also(appCard::getLocationOnScreen)
                val shortcutBounds = IntArray(2).also(shortcut::getLocationOnScreen)
                val panelBounds = IntArray(2).also(card::getLocationOnScreen)
                assertEquals(appBounds[0], shortcutBounds[0])
                assertEquals(appBounds[0], panelBounds[0])
                assertEquals(appBounds[1] + appCard.height, shortcutBounds[1])
                assertEquals(shortcutBounds[1] + shortcut.height, panelBounds[1])
                val appFill = ((appCard.background as LayerDrawable).getDrawable(0) as GradientDrawable).color!!.defaultColor
                assertEquals(appFill, (card.background as GradientDrawable).color!!.defaultColor)
                assertEquals(View.LAYOUT_DIRECTION_RTL, card.layoutDirection)
                assertEquals(View.GONE, card.descendants.filterIsInstance<TextView>()
                    .first { it.text.toString() == title }.visibility)
                assertTrue(card.actionButton(R.string.search_calendar_ignore).isShown)
                assertTrue(card.actionButton(R.string.search_calendar_connect).isShown)
                val saved = view.findViewById<LinearLayout>(R.id.drawer_search_actions)
                assertEquals(View.VISIBLE, saved.getChildAt(0).visibility)
                assertEquals(0, connects)
                val systemAction = card.actionButton(R.string.search_calendar_create_event)
                val shortcutLabel = (shortcut as ViewGroup).getChildAt(1) as TextView
                assertEquals(event, shortcutLabel.text.toString())
                assertFalse(event.equals(createEvent, ignoreCase = true))
                val shortcutNode = shortcut.createAccessibilityNodeInfo()
                val systemNode = systemAction.createAccessibilityNodeInfo()
                assertEquals("$title: $event", shortcutNode.contentDescription.toString())
                assertEquals(createEvent, (systemNode.contentDescription ?: systemNode.text).toString())
                assertEquals(android.widget.Button::class.java.name, systemNode.className.toString())
                assertTrue(shortcutNode.isClickable && systemNode.isClickable)
                shortcutNode.recycle()
                systemNode.recycle()
                assertTrue(shortcut.performClick())
                assertEquals(listOf(published.key), platform.starts.toList())
                assertTrue(systemAction.performClick())
                assertEquals(Intent.ACTION_INSERT, localIntents.last().action)
                assertEquals(CalendarContract.Events.CONTENT_URI, localIntents.last().data)
                assertNull(localIntents.last().`package`)
                assertEquals(0, connects)
                val before = localIntents.size
                view.findViewById<EditText>(R.id.drawer_search).setText("unrelated fixture")
                shortcut.performClick()
                systemAction.performClick()
                assertEquals(listOf(published.key), platform.starts.toList())
                assertEquals(before, localIntents.size)
            }
            scenario!!.close()
            scenario = null
            localIntents.clear()
        }
    }

    @Test
    fun calendarFallbackRemainsForOtherPublishersAndWithoutAnAppCard() {
        val title = context.getString(R.string.feed_calendar_title)
        val event = context.getString(R.string.feed_calendar_new_event)
        val app = app("calendar", title)
        platform = FakePlatform(serial).apply {
            publisher = title
            candidates = listOf(
                candidate("event", "$event +", packageName = app.key.packageName),
                candidate("other", event, packageName = "fixture.other"),
            )
        }
        open(LauncherSearchMode.WINDOW, listOf(app))
        onDrawer { view ->
            view.calendarAppHandlesInsert = { it == app.key.packageName }
            view.onEditAppCard = {}
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
        }
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                val card = calendar(view)
                ready = entries(view).any { it is DrawerEntry.Shortcut && (it.entry as? ShortcutSearchEntry.AndroidShortcut)?.key?.packageName == "fixture.other" } &&
                    entries(view).any { it is DrawerEntry.Shortcut && it.cardPosition == ShortcutCardPosition.MIDDLE && it.label == "$event +" } &&
                    card?.isShown == true && card.actionButton(R.string.feed_calendar_new_event).isShown
            }
            ready
        })
        onDrawer { view ->
            view.calendarAppHandlesInsert = { false }
            view.submitApps(listOf(app))
        }
        assertTrue(until {
            var standalone = false
            onDrawer { view ->
                val card = calendar(view)
                standalone = card?.isShown == true && card.descendants.filterIsInstance<TextView>()
                    .first { it.text.toString() == title }.visibility == View.VISIBLE
            }
            standalone
        })
        onDrawer { it.submitApps(emptyList()) }
        // The adapter commits the list before the pre-draw that restores the standalone heading.
        assertTrue(until {
            var ready = false
            onDrawer { view ->
                val card = calendar(view)
                ready = entries(view).none { it is DrawerEntry.App } && card?.isShown == true &&
                    card.actionButton(R.string.feed_calendar_new_event).isShown &&
                    card.descendants.filterIsInstance<TextView>().any { it.text.toString() == title && it.isShown }
            }
            ready
        })
    }

    @Test
    fun standaloneCalendarKeepsSameNamedPublishedAndSystemActions() {
        val title = context.getString(R.string.feed_calendar_title)
        val event = context.getString(R.string.feed_calendar_new_event)
        val published = candidate("event", event, packageName = "fixture.calendar")
        platform = FakePlatform(serial).apply { publisher = title; candidates = listOf(published) }
        open(LauncherSearchMode.WINDOW, emptyList())
        onDrawer { view ->
            view.calendarAppHandlesInsert = { it == published.key.packageName }
            view.closeOnLaunch = { false }
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
        }
        awaitRow("$title: $event")
        assertTrue(until {
            var fullyVisible = false
            onDrawer { view ->
                val current = row(view, "$title: $event")
                val rect = android.graphics.Rect()
                fullyVisible = current?.isShown == true && current.getGlobalVisibleRect(rect) &&
                    rect.width() == current.width && rect.height() == current.height
            }
            fullyVisible
        })
        onDrawer { view ->
            val shortcut = requireNotNull(row(view, "$title: $event"))
            val rect = android.graphics.Rect()
            assertTrue(shortcut.isShown && shortcut.getGlobalVisibleRect(rect))
            assertEquals(shortcut.width, rect.width())
            assertEquals(shortcut.height, rect.height())
            assertTrue(shortcut.performClick())
            assertEquals(listOf(published.key), platform.starts.toList())
        }
        val card = awaitCalendar()
        onDrawer { view ->
            assertTrue(card.descendants.filterIsInstance<TextView>().first { it.text.toString() == title }.isShown)
            val list = view.findViewById<RecyclerView>(R.id.drawer_list)
            list.scrollBy(0, list.height)
        }
        assertTrue(until {
            var visible = false
            onDrawer { view ->
                val currentCard = calendar(view)
                val button = currentCard?.actionButton(R.string.feed_calendar_new_event)
                val rect = android.graphics.Rect()
                visible = button?.isShown == true && button.getGlobalVisibleRect(rect) &&
                    rect.width() == button.width && rect.height() == button.height
            }
            visible
        })
        onDrawer { view ->
            val currentCard = requireNotNull(calendar(view))
            val currentButton = currentCard.actionButton(R.string.feed_calendar_new_event)
            val rect = android.graphics.Rect()
            assertTrue(currentButton.isShown)
            assertTrue(currentButton.getGlobalVisibleRect(rect))
            assertEquals(currentButton.width, rect.width())
            assertEquals(currentButton.height, rect.height())
            assertTrue(currentButton.performClick())
            assertEquals(Intent.ACTION_INSERT, localIntents.single().action)
            assertEquals(CalendarContract.Events.CONTENT_URI, localIntents.single().data)
        }
    }

    @Test
    fun workCalendarAppDoesNotAbsorbPersonalCalendarPanel() {
        val title = context.getString(R.string.feed_calendar_title)
        val work = LauncherApp(AppKey("fixture.calendar", "Main", workSerial), title)
        platform = FakePlatform(serial).apply { host = false }
        open(LauncherSearchMode.WINDOW, listOf(work))
        onDrawer { view ->
            view.calendarAppHandlesInsert = { true }
            view.onEditAppCard = {}
            view.tabBarPlacement = DrawerTabBarPlacement.TOP
            view.workAppsInOwnTab = false
            view.openSearch()
            view.findViewById<EditText>(R.id.drawer_search).setText(title)
        }
        val card = awaitCalendar()
        onDrawer { view ->
            assertTrue(entries(view).any { it is DrawerEntry.App && it.asCard && it.app.key == work.key })
            assertTrue(card.descendants.filterIsInstance<TextView>().first { it.text.toString() == title }.isShown)
            assertTrue(card.actionButton(R.string.feed_calendar_new_event).isShown)
        }
    }

    private fun open(mode: LauncherSearchMode, apps: List<LauncherApp>, hidden: Set<AppKey> = emptySet()) {
        val sourceContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun startActivity(intent: Intent) { localIntents.add(Intent(intent)) }
        }
        scenario = ActivityScenario.launch(SettingsActivity::class.java).also { current ->
            current.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    private var inflater: LayoutInflater? = null
                    override fun getNoBackupFilesDir(): File = directory
                    override fun startActivity(intent: Intent) { localIntents.add(Intent(intent)) }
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
    private fun actions(view: DrawerView) = view.findViewById<ViewGroup>(R.id.drawer_search_actions)
        ?.descendants?.filterIsInstance<android.widget.Button>()?.filter { it.isShown }?.toList().orEmpty()
    private fun entries(view: DrawerView): List<DrawerEntry> =
        (view.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter).currentList
    private fun calendar(view: DrawerView): FeedCalendarCard? {
        val list = view.findViewById<RecyclerView>(R.id.drawer_list)
        val host = (list.adapter as DrawerAppsAdapter).actionsView ?: return null
        return (0 until host.childCount).map(host::getChildAt).filterIsInstance<FeedCalendarCard>().firstOrNull()
    }

    private fun FeedCalendarCard.actionButton(label: Int): TextView =
        descendants.filterIsInstance<TextView>()
            .single { it.text.toString() == context.getString(label) }

    private fun awaitCalendar(): FeedCalendarCard {
        var found: FeedCalendarCard? = null
        assertTrue(until {
            onDrawer { view ->
                val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                val position = entries(view).indexOf(DrawerEntry.Actions)
                if (position >= 0) list.scrollToPosition(position)
                found = calendar(view)?.takeIf {
                    it.isAttachedToWindow && it.isShown && it.width > 0 && it.height > 0 &&
                        it.getGlobalVisibleRect(android.graphics.Rect())
                }
            }
            found != null
        })
        return requireNotNull(found)
    }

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
        @Volatile var publisher = "Publisher"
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
        override fun publisherLabel(packageName: String): String = publisher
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
