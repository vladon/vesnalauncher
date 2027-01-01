package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.settings.DrawerGrid
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerPredictionsTest {
    @Test
    fun predictionsFollowUsageQueryProfileAndInstalledApps() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE)
        val hadUsage = prefs.contains("usage")
        val usage = prefs.getString("usage", null)
        val hadSequence = prefs.contains("usage_sequence")
        val sequence = prefs.getLong("usage_sequence", 0)
        val personal = LauncherApp(AppKey("fixture.personal", ".Main"), "Personal", null)
        val hidden = LauncherApp(AppKey("fixture.hidden", ".Main"), "Hidden", null)
        val second = LauncherApp(AppKey("fixture.second", ".Main"), "Second", null)
        val work = LauncherApp(AppKey("fixture.work", ".Main", 10), "Work", null)
        val removed = AppKey("fixture.removed", ".Main")
        try {
            prefs.edit().remove("usage").remove("usage_sequence").commit()
            val store = FeedCards(prefs)
            store.recordLaunch(personal.key)
            store.recordLaunch(personal.key)
            store.recordLaunch(hidden.key)
            store.recordLaunch(second.key)
            store.recordLaunch(work.key)
            store.recordLaunch(removed)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(activity)
                    drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                    drawer.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(0L, 10L), true) }
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(listOf(personal, hidden, second, work), setOf(hidden.key))
                    drawer.workProfileUserSerial = 10
                    drawer.layoutMode = DrawerLayoutMode.LIST
                    drawer.open(showKeyboard = false)
                }
                val deadline = SystemClock.uptimeMillis() + 5_000
                var predictionsReady = false
                while (!predictionsReady && SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity {
                        predictionsReady = drawer.findViewById<LinearLayout>(R.id.drawer_predictions).childCount == 2
                    }
                    if (!predictionsReady) SystemClock.sleep(50)
                }
                assertTrue("Predictions did not load within five seconds", predictionsReady)
                scenario.onActivity {
                    val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                    val search = drawer.findViewById<EditText>(R.id.drawer_search)
                    assertEquals(2, row.childCount)
                    assertEquals(personal.accessibilityLabel, row.getChildAt(0).contentDescription)
                    assertEquals(second.accessibilityLabel, row.getChildAt(1).contentDescription)
                    search.setText("Personal")
                    assertEquals(0, row.childCount)
                    search.text.clear()
                    assertEquals(2, row.childCount)
                    drawer.selectWorkTab(true)
                    assertEquals(1, row.childCount)
                    assertEquals(work.accessibilityLabel, row.getChildAt(0).contentDescription)
                    var launched: AppKey? = null
                    drawer.onAppClick = { launched = it.key; true }
                    row.getChildAt(0).performClick()
                    assertEquals(work.key, launched)
                    val staleWorkPrediction = row.getChildAt(0)
                    launched = null
                    drawer.workAppsInOwnTab = false
                    assertEquals(
                        setOf(personal.accessibilityLabel, second.accessibilityLabel, work.accessibilityLabel),
                        (0 until row.childCount).map { row.getChildAt(it).contentDescription.toString() }.toSet(),
                    )
                    drawer.workAppsInOwnTab = true
                    assertEquals(
                        listOf(personal.accessibilityLabel, second.accessibilityLabel),
                        (0 until row.childCount).map { row.getChildAt(it).contentDescription.toString() },
                    )
                    staleWorkPrediction.performClick()
                    assertEquals(null, launched)
                    drawer.selectWorkTab(true)
                    drawer.close()
                    assertEquals(0, row.childCount)
                    drawer.open(showKeyboard = false)
                    assertEquals(1, row.childCount)
                    drawer.selectWorkTab(false)
                    drawer.submitApps(emptyList())
                    assertEquals(0, row.childCount)
                }
            }
        } finally {
            val editor = prefs.edit()
            if (hadUsage) editor.putString("usage", usage) else editor.remove("usage")
            if (hadSequence) editor.putLong("usage_sequence", sequence) else editor.remove("usage_sequence")
            editor.commit()
        }
    }

    @Test
    fun noUsageHistoryHidesThePredictionRowButKeepsAppsBrowseable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "drawer-no-usage-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val app = LauncherApp(AppKey("fixture.personal", ".Main"), "Personal", null)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int) =
                            if (name == "feed_cards" || name == "vesna_launcher") prefs else super.getSharedPreferences(name, mode)
                    })
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(listOf(app))
                    drawer.showFrequentApps = true
                    drawer.open(showKeyboard = false)
                }
                assertTrue(await {
                    var ready = false
                    scenario.onActivity {
                        val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                        ready = row.visibility == View.GONE && drawer.visibleApps.any { it.key == app.key }
                    }
                    ready
                })
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun predictionDismissalIsProfileScopedAndRestoresWithoutHiding() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "drawer-dismissal-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val personalApps = List(7) { index ->
            LauncherApp(AppKey("fixture.personal$index", ".Main"), "Personal $index", null)
        }
        val personal = personalApps.first()
        val workTwin = LauncherApp(AppKey(personal.key.packageName, personal.key.className, 10), "Work twin", null)
        val allApps = personalApps + workTwin
        try {
            val store = FeedCards(prefs)
            personalApps.forEach { store.recordLaunch(it.key) }
            store.recordLaunch(workTwin.key)
            store.recordLaunch(personal.key)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int) =
                            if (name == "feed_cards" || name == "vesna_launcher") prefs else super.getSharedPreferences(name, mode)
                    })
                    drawer.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(0L, 10L), true) }
                    drawer.workProfileUserSerial = 10
                    drawer.workAppsInOwnTab = false
                    drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                    drawer.layoutMode = DrawerLayoutMode.LIST
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(allApps)
                    drawer.open(showKeyboard = false)
                }
                assertTrue(await {
                    var ready = false
                    scenario.onActivity {
                        ready = drawer.isFrequentPrediction(personal.key) && drawer.isFrequentPrediction(workTwin.key)
                    }
                    ready
                })
                var longPressedKey: AppKey? = null
                scenario.onActivity {
                    drawer.onItemOptions = { app, _ -> longPressedKey = app.key }
                    drawer.findViewById<LinearLayout>(R.id.drawer_predictions).getChildAt(0).performLongClick()
                    assertEquals(personal.key, longPressedKey)
                    val initialPredictions = allApps.filter { drawer.isFrequentPrediction(it.key) }.map { it.key }.toSet()
                    val predictionRow = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                    val initialPredictionCount = predictionRow.childCount
                    drawer.setFrequentAppDismissed(personal.key, true)
                    assertTrue(drawer.isFrequentAppDismissed(personal.key))
                    assertFalse(drawer.isFrequentPrediction(personal.key))
                    assertTrue(drawer.isFrequentPrediction(workTwin.key))
                    assertEquals(initialPredictionCount, predictionRow.childCount)
                    assertTrue(allApps.any { it.key !in initialPredictions && drawer.isFrequentPrediction(it.key) })
                    assertTrue(drawer.visibleApps.any { it.key == personal.key })
                    drawer.findViewById<EditText>(R.id.drawer_search).setText("Personal 0")
                    assertTrue(drawer.visibleApps.any { it.key == personal.key })
                    drawer.findViewById<EditText>(R.id.drawer_search).text.clear()
                    drawer.close()
                    drawer.open(showKeyboard = false)
                    assertTrue(drawer.isFrequentAppDismissed(personal.key))
                    assertFalse(drawer.isFrequentPrediction(personal.key))
                    drawer.showFrequentApps = false
                    drawer.showFrequentApps = true
                    assertTrue(drawer.isFrequentAppDismissed(personal.key))
                    assertFalse(drawer.isFrequentPrediction(personal.key))
                    drawer.setFrequentAppDismissed(personal.key, false)
                    assertFalse(drawer.isFrequentAppDismissed(personal.key))
                    assertTrue(drawer.isFrequentPrediction(personal.key))
                }
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun displaySwitchPreservesUsageSearchAndProfileFilteringAcrossLayouts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "drawer-predictions-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val personal = LauncherApp(AppKey("fixture.personal", ".Main"), "Personal", null)
        val second = LauncherApp(AppKey("fixture.second", ".Main"), "Second", null)
        val hidden = LauncherApp(AppKey("fixture.hidden", ".Main"), "Hidden", null)
        val work = LauncherApp(AppKey("fixture.work", ".Main", 10), "Work", null)
        val available = AtomicBoolean(true)
        val provider: (Set<Long>) -> DrawerProfileAccess = { required ->
            if (available.get()) DrawerProfileAccess(required + setOf(0L, 10L), true)
            else DrawerProfileAccess(setOf(0L), false, required + setOf(0L, 10L), setOf(10L), 0L)
        }
        try {
            val store = FeedCards(prefs)
            store.recordLaunch(personal.key)
            store.recordLaunch(personal.key)
            store.recordLaunch(second.key)
            store.recordLaunch(hidden.key)
            store.recordLaunch(work.key)
            val originalUsage = store.usageSnapshot()
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int) =
                            if (name == "feed_cards" || name == "vesna_launcher") prefs else super.getSharedPreferences(name, mode)
                    })
                    drawer.profileAccessProvider = provider
                    drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.workProfileUserSerial = 10
                    drawer.submitApps(listOf(personal, second, hidden, work), setOf(hidden.key))
                    drawer.open(showKeyboard = false)
                }
                fun labels(): List<String> {
                    var result = emptyList<String>()
                    scenario.onActivity {
                        val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions) ?: return@onActivity
                        result = (0 until row.childCount).map { row.getChildAt(it).contentDescription.toString() }
                    }
                    return result
                }
                fun eligible(serial: Long): Boolean {
                    var result = false
                    scenario.onActivity { result = serial in drawer.eligibleProfileSerials }
                    return result
                }
                assertTrue(await { labels() == listOf(personal.accessibilityLabel, second.accessibilityLabel) })
                scenario.onActivity {
                    val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                    drawer.showFrequentApps = false
                    assertEquals(0, row.childCount)
                    assertEquals(View.GONE, row.visibility)
                    assertEquals(originalUsage, store.usageSnapshot())
                    for (mode in DrawerLayoutMode.entries) {
                        drawer.layoutMode = mode
                        drawer.showFrequentApps = true
                        assertEquals(2, row.childCount)
                        drawer.showFrequentApps = false
                        val width = View.MeasureSpec.makeMeasureSpec(drawer.width, View.MeasureSpec.EXACTLY)
                        val height = View.MeasureSpec.makeMeasureSpec(drawer.height, View.MeasureSpec.EXACTLY)
                        drawer.measure(width, height)
                        drawer.layout(0, 0, drawer.width, drawer.height)
                        assertEquals(0, row.childCount)
                        assertEquals(View.GONE, row.visibility)
                    }
                    drawer.onWindowFocusChanged(true)
                    assertEquals(0, row.childCount)
                }
                scenario.moveToState(Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                assertTrue(await { eligible(0L) && eligible(10L) })
                assertTrue(labels().isEmpty())
                scenario.onActivity {
                    drawer.layoutMode = DrawerLayoutMode.LIST
                    drawer.findViewById<EditText>(R.id.drawer_search).setText("Personal")
                }
                assertTrue(await {
                    var keys = emptyList<AppKey>()
                    scenario.onActivity { keys = drawer.visibleApps.map { it.key } }
                    keys == listOf(personal.key)
                })
                scenario.onActivity {
                    val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                    drawer.showFrequentApps = true
                    assertEquals(0, row.childCount)
                    drawer.findViewById<EditText>(R.id.drawer_search).text.clear()
                }
                assertTrue(await { labels() == listOf(personal.accessibilityLabel, second.accessibilityLabel) })
                scenario.onActivity {
                    drawer.showFrequentApps = false
                    store.recordLaunch(second.key)
                    assertEquals(originalUsage.getValue(second.key).count + 1, store.usageSnapshot().getValue(second.key).count)
                    drawer.showFrequentApps = true
                }
                assertTrue(await { labels() == listOf(second.accessibilityLabel, personal.accessibilityLabel) })
                scenario.onActivity {
                    drawer.selectWorkTab(true)
                }
                assertTrue(await { labels() == listOf(work.accessibilityLabel) })
                scenario.onActivity {
                    val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                    drawer.showFrequentApps = false
                    available.set(false)
                    drawer.profileAccessProvider = provider
                    drawer.showFrequentApps = true
                    assertEquals(0, row.childCount)
                }
                assertTrue(await { eligible(0L) && !eligible(10L) })
                assertTrue(labels().isEmpty())
                scenario.onActivity {
                    available.set(true)
                    drawer.profileAccessProvider = provider
                }
                assertTrue(await { labels() == listOf(work.accessibilityLabel) })
                scenario.onActivity {
                    val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                    drawer.gridConfiguration = DrawerGrid(6, 3, 6, 3)
                    drawer.openSearch()
                    drawer.showFrequentApps = false
                    assertEquals(0, row.childCount)
                    drawer.showFrequentApps = true
                    drawer.onWindowFocusChanged(true)
                    assertEquals(0, row.childCount)
                }
                assertTrue(await { labels() == listOf(work.accessibilityLabel) })
                assertTrue("The suggestion and result should share the first grid column", await {
                    var aligned = false
                    scenario.onActivity {
                        val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions) ?: return@onActivity
                        val first = row.getChildAt(0) ?: return@onActivity
                        val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                        val appIndex = (list.adapter as DrawerAppsAdapter).currentList.indexOfFirst { it is DrawerEntry.App }
                        val result = list.findViewHolderForAdapterPosition(appIndex)?.itemView ?: return@onActivity
                        aligned = first.getGlobalVisibleRect(android.graphics.Rect()) && !list.canScrollVertically(-1) &&
                            result.isShown && result.width > 0 &&
                            kotlin.math.abs(first.width - result.width) <= 1
                    }
                    aligned
                })
                scenario.onActivity {
                    val row = drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                    drawer.findViewById<EditText>(R.id.drawer_search).setText("Work")
                    assertEquals(0, row.childCount)
                    drawer.close()
                    drawer.showFrequentApps = false
                    drawer.keyboardOnOpen = true
                    drawer.open()
                    assertTrue(drawer.findViewById<EditText>(R.id.drawer_search).hasFocus())
                    assertEquals(0, row.childCount)
                }
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun browsingScrollsSuggestionsUnderOneFixedAccessibleSearchRow() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "drawer-scroll-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val apps = List(72) { LauncherApp(AppKey("fixture.grid", ".App$it"), "Item $it", null) }
        try {
            FeedCards(prefs).recordLaunch(apps.first().key)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int) = prefs
                    })
                    drawer.profileAccessProvider = { required -> DrawerProfileAccess(required + 0L, true) }
                    drawer.gridConfiguration = DrawerGrid()
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(drawer)
                    drawer.submitApps(apps)
                    drawer.open(showKeyboard = false)
                }
                fun bounds(id: Int) = android.graphics.Rect().also { rect ->
                    drawer.findViewById<View>(id)?.getGlobalVisibleRect(rect)
                }
                assertTrue("The suggested app must share the first grid column and row height", await {
                    var ready = false
                    scenario.onActivity {
                        val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                        val first = list.findViewHolderForAdapterPosition(1)?.itemView ?: return@onActivity
                        val suggested = drawer.findViewById<LinearLayout>(R.id.drawer_predictions).getChildAt(0)
                            ?: return@onActivity
                        ready = !bounds(R.id.drawer_predictions_divider).isEmpty && first.height > 0 &&
                            suggested.height == first.height && kotlin.math.abs(suggested.width - first.width) <= 1 &&
                            !bounds(R.id.drawer_predictions).isEmpty
                    }
                    ready
                })
                scenario.onActivity {
                    val search = bounds(R.id.drawer_search)
                    val close = bounds(R.id.drawer_close)
                    val target = (48 * drawer.resources.displayMetrics.density + .5f).toInt()
                    assertTrue(search.height() >= target && close.width() >= target && close.height() >= target)
                    assertTrue(close.centerY() in search.top until search.bottom)
                    assertFalse(android.graphics.Rect.intersects(close, search))
                    val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                    list.scrollBy(0, list.height)
                    assertTrue(bounds(R.id.drawer_predictions).isEmpty)
                    assertEquals(search, bounds(R.id.drawer_search))
                    assertEquals(close, bounds(R.id.drawer_close))
                    list.scrollBy(0, -list.height)
                    assertFalse(bounds(R.id.drawer_predictions).isEmpty)
                }
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun homeTracksDisplayPreferenceAcrossResumeAndRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            DrawerPreferences.SHOW_FREQUENT_APPS, DrawerPreferences.GRID, DrawerPreferences.FOLDERS_FIRST,
            DrawerPreferences.LABELS_INITIALIZED, DrawerPreferences.LABEL_VISIBLE,
            DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE,
            "drawer_tab_bar_placement", "gesture_hint_shown",
        )
        val previous = raw.all.filterKeys { it in keys }
        val feed = context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE)
        val hadUsage = feed.contains("usage")
        val usage = feed.getString("usage", null)
        val hadSequence = feed.contains("usage_sequence")
        val sequence = feed.getLong("usage_sequence", 0)
        try {
            raw.edit().putBoolean("gesture_hint_shown", true).commit()
            val preferences = DrawerPreferences(context)
            preferences.showFrequentApps = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).apply {
                        layoutMode = DrawerLayoutMode.LIST
                        open(showKeyboard = false)
                    }
                }
                var candidate: LauncherApp? = null
                assertTrue(await {
                    scenario.onActivity { activity ->
                        candidate = activity.findViewById<DrawerView>(R.id.drawer).visibleApps
                            .firstOrNull { it.key.shortcutId == null && it.key.legacyId == null }
                    }
                    candidate != null
                })
                val app = requireNotNull(candidate)
                feed.edit().remove("usage").remove("usage_sequence").commit()
                FeedCards(feed).recordLaunch(app.key)
                fun prepare() {
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).apply {
                            layoutMode = DrawerLayoutMode.LIST
                            if (!isOpen) open(showKeyboard = false)
                        }
                    }
                }
                fun rowCount(): Int {
                    var count = -1
                    scenario.onActivity { count = it.findViewById<LinearLayout>(R.id.drawer_predictions).childCount }
                    return count
                }
                fun rowHasApp(): Boolean {
                    var matches = false
                    scenario.onActivity { activity ->
                        val row = activity.findViewById<LinearLayout>(R.id.drawer_predictions)
                        matches = row.childCount == 1 &&
                            row.getChildAt(0).contentDescription.toString() == app.accessibilityLabel
                    }
                    return matches
                }
                scenario.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    drawer.close()
                    drawer.open(showKeyboard = false)
                }
                assertTrue(await { rowHasApp() })
                scenario.onActivity { activity ->
                    preferences.showFrequentApps = false
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    assertFalse(drawer.showFrequentApps)
                    assertEquals(0, drawer.findViewById<LinearLayout>(R.id.drawer_predictions).childCount)
                    drawer.onWindowFocusChanged(true)
                }
                scenario.moveToState(Lifecycle.State.CREATED)
                preferences.showFrequentApps = true
                scenario.moveToState(Lifecycle.State.RESUMED)
                prepare()
                assertTrue(await { rowHasApp() })
                scenario.onActivity { preferences.showFrequentApps = false }
                scenario.recreate()
                scenario.onActivity { assertFalse(it.findViewById<DrawerView>(R.id.drawer).showFrequentApps) }
                prepare()
                assertTrue(await {
                    var ready = false
                    scenario.onActivity {
                        val drawer = it.findViewById<DrawerView>(R.id.drawer)
                        ready = app.key.userSerial in drawer.eligibleProfileSerials && !drawer.showFrequentApps
                    }
                    ready && rowCount() == 0
                })
                scenario.onActivity { preferences.showFrequentApps = true }
                assertTrue(await { rowHasApp() })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                for ((key, value) in previous) when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is String -> putString(key, value)
                }
            }.commit()
            feed.edit().apply {
                if (hadUsage) putString("usage", usage) else remove("usage")
                if (hadSequence) putLong("usage_sequence", sequence) else remove("usage_sequence")
            }.commit()
        }
    }

    private fun await(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
