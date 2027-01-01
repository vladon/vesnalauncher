package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedProfileDialogTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val fixturePrefix = "feed-dialog-${UUID.randomUUID()}"
    private val fixtureNames = ConcurrentHashMap.newKeySet<String>()
    private var scenario: ActivityScenario<SettingsActivity>? = null
    private var attachedView: View? = null

    private fun isolated(base: Context): Context = object : ContextWrapper(base) {
        private var inflater: LayoutInflater? = null
        override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
            inflater ?: LayoutInflater.from(base).cloneInContext(this).also { inflater = it }
        } else base.getSystemService(name)

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val fixture = "$fixturePrefix-$name"
            fixtureNames.add(fixture)
            return base.getSharedPreferences(fixture, mode)
        }
    }

    @After
    fun tearDown() {
        try {
            scenario?.onActivity { attachedView?.let { view -> (view.parent as? ViewGroup)?.removeView(view) } }
        } finally {
            try {
                scenario?.close()
            } finally {
                attachedView = null
                scenario = null
                fixtureNames.forEach { context.deleteSharedPreferences(it) }
            }
        }
    }

    @Test
    fun lockingProfileDismissesCardChooserWithoutDiscardingDraftOrSavedKeys() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal chooser")
        val work = LauncherApp(AppKey("test.work", "Main", 12), "Work chooser")
        val card = FeedCard("Planner", listOf(personal.key, work.key))
        store.save(listOf(card))
        val pending = AtomicReference<((List<LauncherApp>) -> Unit)?>(null)
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        lateinit var feed: FeedView
        scenario.onActivity { activity ->
            feed = FeedView(isolated(activity), store, {}, {}, {}, onChooseActions = { _, result -> pending.set(result) })
            attachedView = feed
            activity.findViewById<FrameLayout>(android.R.id.content).addView(feed)
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            feed.showCardsManager()
            requireNotNull(feed.byText("Planner")).performClick()
            feed.walk().filterIsInstance<EditText>().first().setText("Draft planner")
            requireNotNull(feed.byText(context.getString(R.string.feed_add_action))).performClick()
        }
        assertTrue(until { choice("Work chooser") != null })
        scenario.onActivity { feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L)) }
        assertTrue(until { choice("Work chooser") != null })
        scenario.onActivity {
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L))
            assertEquals("Draft planner", feed.walk().filterIsInstance<EditText>().first().text.toString())
            assertEquals(null, feed.byText("Work chooser"))
            assertEquals(listOf(card), store.load())
        }
        assertTrue(until { choice("Work chooser") == null })
        scenario.onActivity {
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            assertNotNull(feed.byText("Work chooser"))
            assertEquals("Draft planner", feed.walk().filterIsInstance<EditText>().first().text.toString())
            requireNotNull(feed.byText(context.getString(R.string.feed_add_action))).performClick()
        }
        assertTrue(until { choice("Work chooser") != null })
        assertTrue(requireNotNull(choice("Work chooser")).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until { pending.get() != null })
        scenario.onActivity {
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L))
            pending.get()!!.invoke(listOf(LauncherApp(work.key.copy(shortcutId = "stale"), "Stale work shortcut")))
            assertEquals(null, feed.byText("Stale work shortcut"))
            assertEquals("Draft planner", feed.walk().filterIsInstance<EditText>().first().text.toString())
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(card.copy(name = "Draft planner")), store.load())
        }
        assertTrue(until { node("Stale work shortcut") == null })
    }

    @Test
    fun featuredShortcutCanBeSavedReopenedLaunchedReplacedAndRemovedWithoutChangingActions() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val maps = LauncherApp(AppKey("test.maps", "Main", 0), "Maps app")
        val featured = LauncherApp(maps.key.copy(shortcutId = "featured"), "Featured route")
        val existing = LauncherApp(maps.key.copy(shortcutId = "existing"), "Existing stop")
        val added = LauncherApp(maps.key.copy(shortcutId = "added"), "New stop")
        val foreign = LauncherApp(AppKey("test.foreign", "Main", 0, "foreign"), "Foreign shortcut")
        val otherApps = (1..4).map { LauncherApp(AppKey("test.other$it", "Main", 0), "Other app $it") }
        val original = FeedCard("Trip", listOf(existing.key) + otherApps.map { it.key })
        val untouched = FeedCard("Other card", listOf(existing.key))
        store.save(listOf(original, untouched))
        val launches = mutableListOf<AppKey>()
        val resolutions = mutableListOf<List<AppKey>>()
        val saves = mutableListOf<List<FeedCard>>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        val apps = listOf(maps) + otherApps
        lateinit var feed: FeedView

        fun makeFeed(activity: SettingsActivity): FeedView = FeedView(
            isolated(activity), store, { launches += it.key }, {}, {},
            onChooseActions = { app, result ->
                result(if (app.key == maps.key) listOf(featured, existing, added, foreign) else emptyList())
            },
            onResolveActions = { keys, result ->
                resolutions += keys
                result(listOf(featured, existing, added).filter { it.key in keys })
            },
            onSaveCards = { cards, result ->
                saves += cards
                store.save(cards)
                result(true)
            },
        )
        fun select(label: String) {
            assertTrue("Missing choice: $label", until { choice(label) != null })
            assertTrue(requireNotNull(choice(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        scenario.onActivity { activity ->
            feed = makeFeed(activity)
            attachedView = feed
            activity.findViewById<FrameLayout>(android.R.id.content).addView(feed)
            feed.submitApps(apps, emptySet(), setOf(0L))
            feed.showCardsManager()
            requireNotNull(feed.byText(original.name)).performClick()
            requireNotNull(feed.byText(context.getString(R.string.feed_add_featured))).performClick()
        }
        select(maps.accessibilityLabel)
        assertTrue(until { choice(featured.accessibilityLabel) != null })
        assertEquals(null, choice(foreign.accessibilityLabel))
        select(featured.accessibilityLabel)
        scenario.onActivity {
            assertNotNull(feed.byText(featured.label))
            assertEquals(listOf(original, untouched), store.load())
            requireNotNull(feed.byText(context.getString(R.string.feed_add_action))).performClick()
        }
        select(maps.accessibilityLabel)
        assertTrue(until { choice(added.accessibilityLabel) != null })
        assertEquals(null, choice(existing.accessibilityLabel))
        select(added.accessibilityLabel)
        val saved = original.copy(actions = original.actions + added.key, featured = featured.key)
        scenario.onActivity {
            assertEquals(View.GONE, requireNotNull(feed.byText(context.getString(R.string.feed_add_action))).visibility)
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(saved, untouched), store.load())
            assertEquals(listOf(saved, untouched), saves.last())
        }

        scenario.onActivity { activity ->
            val host = activity.findViewById<FrameLayout>(android.R.id.content)
            host.removeView(feed)
            feed = makeFeed(activity)
            attachedView = feed
            host.addView(feed)
            feed.submitApps(apps, emptySet(), setOf(0L))
            assertTrue(resolutions.last().containsAll(listOf(featured.key, existing.key, added.key)))
            assertTrue(requireNotNull(feed.byText(featured.label)).performClick())
            assertTrue(requireNotNull(feed.byText(existing.label)).performClick())
            assertEquals(listOf(featured.key, existing.key), launches)
            feed.showCardsManager()
            requireNotNull(feed.byText(saved.name)).performClick()
            requireNotNull(feed.byText(context.getString(R.string.feed_replace_featured))).performClick()
        }
        select(maps.accessibilityLabel)
        assertTrue(until { choice(featured.accessibilityLabel) != null })
        select(maps.accessibilityLabel)
        val replaced = saved.copy(featured = maps.key)
        scenario.onActivity {
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(replaced, untouched), store.load())
            requireNotNull(feed.byText(replaced.name)).performClick()
            requireNotNull(feed.byText(context.getString(R.string.feed_replace_featured))).performClick()
        }
        select(otherApps.first().accessibilityLabel)
        val appOnly = saved.copy(featured = otherApps.first().key)
        scenario.onActivity {
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(appOnly, untouched), store.load())
            requireNotNull(feed.byText(appOnly.name)).performClick()
            val remove = context.getString(R.string.feed_remove_action, otherApps.first().accessibilityLabel)
            assertTrue(requireNotNull(feed.walk().firstOrNull { it.contentDescription == remove }).performClick())
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(appOnly.copy(featured = null), untouched), store.load())
        }
    }

    @Test
    fun featuredChooserRejectsStaleProfilesAndFailedSaveRetainsOtherShortcuts() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal app")
        val work = LauncherApp(AppKey("test.work", "Main", 12), "Work app")
        val regular = LauncherApp(personal.key.copy(shortcutId = "regular"), "Personal shortcut")
        val workRegular = LauncherApp(work.key.copy(shortcutId = "regular"), "Work shortcut")
        val featured = LauncherApp(work.key.copy(shortcutId = "featured"), "Work featured")
        val original = FeedCard("Planner", listOf(regular.key, workRegular.key))
        val untouched = FeedCard("Other card", listOf(workRegular.key))
        store.save(listOf(original, untouched))
        val pending = AtomicReference<((List<LauncherApp>) -> Unit)?>(null)
        val attempts = mutableListOf<List<FeedCard>>()
        val launches = mutableListOf<AppKey>()
        var automatic = false
        var published = listOf(workRegular, featured)
        var allowSave = false
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        lateinit var feed: FeedView
        fun selectWork() {
            assertTrue(until { choice(work.accessibilityLabel) != null })
            assertTrue(requireNotNull(choice(work.accessibilityLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { pending.get() != null })
        }
        fun makeFeed(activity: SettingsActivity): FeedView = FeedView(
            isolated(activity), store, { launches += it.key }, {}, {},
            onChooseActions = { _, result ->
                if (automatic) result(published) else pending.set(result)
            },
            onResolveActions = { keys, result ->
                result(listOf(regular, workRegular, featured).filter { it.key in keys })
            },
            onSaveCards = { cards, result ->
                attempts += cards
                if (allowSave) store.save(cards)
                result(allowSave)
            },
        )
        scenario.onActivity { activity ->
            feed = makeFeed(activity)
            attachedView = feed
            activity.findViewById<FrameLayout>(android.R.id.content).addView(feed)
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            feed.showCardsManager()
            requireNotNull(feed.byText(original.name)).performClick()
            requireNotNull(feed.byText(context.getString(R.string.feed_add_featured))).performClick()
        }
        selectWork()
        val staleEditor = requireNotNull(pending.getAndSet(null))
        scenario.onActivity {
            assertTrue(feed.handleBack())
            requireNotNull(feed.byText(original.name)).performClick()
            feed.walk().filterIsInstance<EditText>().first().setText("Draft planner")
            staleEditor(listOf(featured))
        }
        assertEquals(null, choice(featured.accessibilityLabel))

        scenario.onActivity { requireNotNull(feed.byText(context.getString(R.string.feed_add_featured))).performClick() }
        selectWork()
        val staleProfile = requireNotNull(pending.getAndSet(null))
        scenario.onActivity {
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L))
            staleProfile(listOf(featured))
            assertEquals(null, feed.byText(featured.label))
            assertEquals("Draft planner", feed.walk().filterIsInstance<EditText>().first().text.toString())
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            requireNotNull(feed.byText(context.getString(R.string.feed_add_featured))).performClick()
        }
        selectWork()
        scenario.onActivity { requireNotNull(pending.getAndSet(null))(listOf(workRegular, featured)) }
        assertTrue(until { choice(featured.accessibilityLabel) != null })
        val staleChoice = requireNotNull(choice(featured.accessibilityLabel))
        scenario.onActivity { feed.submitApps(listOf(personal, work), emptySet(), setOf(0L)) }
        staleChoice.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue(until { choice(featured.accessibilityLabel) == null })
        scenario.onActivity {
            assertEquals(null, feed.byText(featured.label))
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            requireNotNull(feed.byText(context.getString(R.string.feed_add_featured))).performClick()
        }
        selectWork()
        scenario.onActivity { requireNotNull(pending.getAndSet(null))(listOf(workRegular, featured)) }
        assertTrue(until { choice(featured.accessibilityLabel) != null })
        assertTrue(requireNotNull(choice(featured.accessibilityLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val draft = original.copy(name = "Draft planner", featured = featured.key)
        scenario.onActivity { activity ->
            val state = parcelCopy(feed.saveFeedState())
            val host = activity.findViewById<FrameLayout>(android.R.id.content)
            host.removeView(feed)
            feed = makeFeed(activity)
            feed.restoreFeedState(state)
            host.addView(feed)
            attachedView = feed
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L))
            assertEquals(null, feed.byText(featured.label))
            assertEquals(null, feed.byText(context.getString(R.string.feed_unavailable_app, work.key.packageName)))
            assertEquals("Draft planner", feed.walk().filterIsInstance<EditText>().first().text.toString())
            automatic = true
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L))
            assertEquals(null, feed.byText(featured.label))
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(draft, untouched), attempts.last())
            assertEquals(listOf(original, untouched), store.load())
            assertEquals("Draft planner", feed.walk().filterIsInstance<EditText>().first().text.toString())
            published = listOf(workRegular)
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            assertEquals(null, feed.byText(featured.label))
            assertNotNull(feed.byText(context.getString(R.string.feed_unavailable_app, work.key.packageName)))
            assertEquals(listOf(original, untouched), store.load())
            published = listOf(workRegular, featured)
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            assertNotNull(feed.byText(featured.label))
            allowSave = true
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(draft, untouched), store.load())
            assertTrue(feed.handleBack())
            feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            assertTrue(requireNotNull(feed.byText(featured.label)).performClick())
            assertTrue(requireNotNull(feed.byText(regular.label)).performClick())
            assertEquals(listOf(featured.key, regular.key), launches)
        }
    }

    @Test
    fun lockingProfileDismissesMediaChooserAndPreservesUnavailableExclusions() {
        val options = FeedMediaPreferences(isolated(context))
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal player")
        val work = LauncherApp(AppKey("test.work.secret", "Main", 12), "Work player")
        options.setExcluded(setOf(work.packageName))
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        lateinit var settings: FeedMediaSettings
        lateinit var excludedRow: TextView
        scenario.onActivity { activity ->
            settings = FeedMediaSettings(isolated(activity), listOf(personal, work))
            excludedRow = requireNotNull(settings.byText(context.getString(R.string.feed_media_excluded)))
            val host = ScrollView(activity).apply {
                isFillViewport = true
                addView(settings)
            }
            attachedView = host
            activity.findViewById<FrameLayout>(android.R.id.content).addView(host)
        }
        openMediaChooser(scenario, excludedRow)
        assertTrue("Work exclusion should start checked", requireMediaChoice("Work player").isChecked)
        val personalChoice = requireMediaChoice("Personal player")
        assertFalse("Personal exclusion should start unchecked", personalChoice.isChecked)
        assertTrue(personalChoice.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until { mediaChoice("Personal player")?.isChecked == true })
        scenario.onActivity { settings.updateApps(listOf(personal, work)) }
        assertTrue("Unchanged apps must preserve the draft", requireMediaChoice("Personal player").isChecked)
        assertTrue("Unchanged apps must keep the work exclusion", requireMediaChoice("Work player").isChecked)
        val ok = context.getString(android.R.string.ok)
        val staleConfirm = requireNotNull(mediaDialogButton(ok))
        scenario.onActivity { settings.updateApps(listOf(personal)) }
        staleConfirm.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        instrumentation.waitForIdleSync()
        assertTrue("Profile lock must dismiss the whole chooser", until {
            var focused = false
            scenario.onActivity { focused = settings.hasWindowFocus() }
            focused && mediaChoice("Personal player") == null && mediaChoice("Work player") == null
        })
        assertEquals("A stale confirmation must not save the draft", setOf(work.packageName), options.excluded())

        openMediaChooser(scenario, excludedRow)
        val availablePersonal = requireMediaChoice("Personal player")
        assertFalse("The stale draft must not be restored", availablePersonal.isChecked)
        assertFalse("Unavailable work must not appear", mediaChoice("Work player") != null)
        assertTrue(availablePersonal.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until { mediaChoice("Personal player")?.isChecked == true })
        assertTrue(requireNotNull(mediaDialogButton(ok)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val expectedExclusions = setOf(personal.packageName, work.packageName)
        assertTrue("Saving an available app must retain the unavailable exclusion", until {
            options.excluded() == expectedExclusions
        })
        assertTrue("Saving must close the chooser", until {
            var focused = false
            scenario.onActivity { focused = settings.hasWindowFocus() }
            focused && mediaChoice("Personal player") == null
        })
        scenario.onActivity { settings.updateApps(listOf(personal, work)) }
        openMediaChooser(scenario, excludedRow)
        assertTrue("Unlock must restore the checked work row", requireMediaChoice("Work player").isChecked)
        assertTrue("The saved personal exclusion must remain checked", requireMediaChoice("Personal player").isChecked)
    }

    @Test
    fun delayedDeleteRebasesReplacementEditorWithoutLosingItsDraft() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val app = LauncherApp(AppKey("test.delete", "Main"), "App")
        val first = FeedCard("First", listOf(app.key))
        val second = FeedCard("Second", listOf(app.key))
        store.save(listOf(first, second))
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        lateinit var feed: FeedView
        lateinit var deleteControl: TextView
        scenario.onActivity { activity ->
            feed = FeedView(isolated(activity), store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
            attachedView = feed
            activity.findViewById<FrameLayout>(android.R.id.content).addView(feed)
            feed.submitApps(listOf(app), emptySet(), setOf(0L))
            feed.showCardsManager()
            requireNotNull(feed.byText(first.name)).performClick()
            deleteControl = requireNotNull(feed.byText(context.getString(R.string.feed_delete_card)))
        }
        val ready = until {
            var visible = false
            scenario.onActivity {
                if (deleteControl.isAttachedToWindow && deleteControl.isShown && deleteControl.hasWindowFocus() &&
                    deleteControl.width > 0 && deleteControl.height > 0) {
                    deleteControl.requestRectangleOnScreen(Rect(0, 0, deleteControl.width, deleteControl.height), true)
                    val bounds = Rect()
                    visible = deleteControl.getGlobalVisibleRect(bounds) &&
                        bounds.width() == deleteControl.width && bounds.height() == deleteControl.height
                }
            }
            visible
        }
        assertTrue("Delete control was not fully visible in the focused window", ready)
        val delete = context.getString(R.string.feed_delete_card)
        assertTrue("Editor delete control must be clickable and enabled", until {
            node(delete)?.let { it.isClickable && it.isEnabled } == true
        })
        assertTrue(requireNotNull(node(delete)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val message = context.getString(R.string.feed_confirm_delete, first.name)
        var confirm: AccessibilityNodeInfo? = null
        assertTrue("Delete confirmation button was not visible", until {
            confirmationButton(message, delete).also { confirm = it } != null
        })
        assertTrue(requireNotNull(confirm).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        scenario.onActivity {
            assertEquals(1, pending.size)
            assertTrue(feed.handleBack())
            requireNotNull(feed.byText(second.name)).performClick()
            feed.walk().filterIsInstance<EditText>().first().setText("Second draft")
            store.save(pending[0].first)
            pending[0].second(true)
            assertEquals("Second draft", feed.walk().filterIsInstance<EditText>().first().text.toString())
            assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick())
            store.save(pending[1].first)
            pending[1].second(true)
            assertEquals(listOf(second.copy(name = "Second draft")), store.load())
            assertNotNull(feed.byText(context.getString(R.string.feed_cards_manager)))
        }
    }

    @Test
    fun delayedSaveRefreshesManagerWithoutStealingCardFocus() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val app = LauncherApp(AppKey("test.manager", "Main"), "App")
        val first = FeedCard("First", listOf(app.key))
        val second = FeedCard("Second", listOf(app.key))
        store.save(listOf(first, second))
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        scenario.onActivity { activity ->
            val feed = FeedView(isolated(activity), store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
            attachedView = feed
            activity.findViewById<FrameLayout>(android.R.id.content).addView(feed)
            feed.submitApps(listOf(app), emptySet(), setOf(0L))
            feed.showCardsManager()
            requireNotNull(feed.byText(first.name)).performClick()
            feed.walk().filterIsInstance<EditText>().first().setText("First saved")
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
            assertTrue(feed.handleBack())
            assertTrue(requireNotNull(feed.byText(second.name)).requestFocusFromTouch())
            store.save(pending.single().first)
            pending.single().second(true)
            assertNotNull(feed.byText("First saved"))
            assertTrue(requireNotNull(feed.byText(second.name)).isFocused)
        }
    }

    @Test
    fun detachedSaveCompletionDoesNotReplaceRestoredLockedProfileDraft() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal")
        val work = LauncherApp(AppKey("test.work", "Main", 12), "Work private")
        val original = FeedCard("Plan", listOf(personal.key, work.key), work.key)
        store.save(listOf(original))
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        scenario.onActivity { activity ->
            val fixture = isolated(activity)
            val host = activity.findViewById<FrameLayout>(android.R.id.content)
            val old = FeedView(fixture, store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
            attachedView = old
            host.addView(old)
            old.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
            old.showCardsManager()
            requireNotNull(old.byText(original.name)).performClick()
            old.walk().filterIsInstance<EditText>().first().setText("First save")
            requireNotNull(old.byText(context.getString(R.string.feed_save))).performClick()
            old.walk().filterIsInstance<EditText>().first().setText("Later draft")
            val state = parcelCopy(old.saveFeedState())
            host.removeView(old)

            val restored = FeedView(fixture, store, {}, {}, {})
            restored.setSaveInProgress(true)
            restored.restoreFeedState(state)
            attachedView = restored
            host.addView(restored)
            restored.submitApps(listOf(personal, work), emptySet(), setOf(0L))
            assertEquals(null, restored.byText(work.label))
            assertFalse(requireNotNull(restored.byText(context.getString(R.string.feed_save))).isEnabled)
            store.save(pending.single().first)
            pending.single().second(true)
            restored.refreshSavedCards()
            assertEquals("Later draft", restored.walk().filterIsInstance<EditText>().first().text.toString())
            assertEquals(null, restored.byText(work.label))
            restored.setSaveInProgress(false)
            assertTrue(requireNotNull(restored.byText(context.getString(R.string.feed_save))).performClick())
            assertEquals(listOf(original.copy(name = "Later draft")), store.load())
        }
    }

    @Test
    fun newCardCommittedDuringRecreationGapDoesNotDuplicateRestoredDraft() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val app = LauncherApp(AppKey("test.new", "Main"), "New card app")
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        lateinit var old: FeedView
        val addAction = context.getString(R.string.feed_add_action)
        lateinit var addControl: TextView
        scenario.onActivity { activity ->
            old = FeedView(isolated(activity), store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
            attachedView = old
            activity.findViewById<FrameLayout>(android.R.id.content).addView(old)
            old.submitApps(listOf(app), emptySet(), setOf(0L))
            old.showCardsManager()
            requireNotNull(old.byText(context.getString(R.string.feed_add_card))).performClick()
            old.walk().filterIsInstance<EditText>().first().setText("First version")
            addControl = requireNotNull(old.byText(addAction))
        }
        val control = requireNotNull(chooserControl(scenario, addControl, addAction)) { "No actionable $addAction in the editor" }
        assertTrue("Could not open the action chooser", control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        var selected: AccessibilityNodeInfo? = null
        assertTrue("Missing actionable choice: ${app.accessibilityLabel}", until {
            choice(app.accessibilityLabel)?.takeIf { it.isEnabled && it.isClickable }.also { selected = it } != null
        })
        assertTrue("Could not select ${app.accessibilityLabel}", requireNotNull(selected).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        scenario.onActivity { activity ->
            assertNotNull(old.byText(app.accessibilityLabel))
            assertTrue(requireNotNull(old.byText(context.getString(R.string.feed_save))).performClick())
            old.walk().filterIsInstance<EditText>().first().setText("Later draft")
            val state = parcelCopy(old.saveFeedState())
            val host = activity.findViewById<FrameLayout>(android.R.id.content)
            host.removeView(old)
            store.save(pending.single().first)
            pending.single().second(true)

            val restored = FeedView(isolated(activity), store, {}, {}, {})
            restored.restoreFeedState(state)
            attachedView = restored
            host.addView(restored)
            restored.submitApps(listOf(app), emptySet(), setOf(0L))
            assertEquals("Later draft", restored.walk().filterIsInstance<EditText>().first().text.toString())
            assertTrue(requireNotNull(restored.byText(context.getString(R.string.feed_save))).performClick())
            assertEquals(listOf(FeedCard("Later draft", listOf(app.key))), store.load())
        }
    }

    @Test
    fun restoredSearchResultKeepsFocusWithoutOpeningKeyboard() {
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        val app = LauncherApp(AppKey("test.orchid", "Main"), "Orchid app")
        lateinit var restored: FeedView
        scenario.onActivity { activity ->
            val fixture = isolated(activity)
            FeedPreferences(fixture).showKeyboardOnOpen = true
            val store = FeedCards(fixture.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
            val host = activity.findViewById<FrameLayout>(android.R.id.content)
            val before = FeedView(fixture, store, {}, {}, {})
            attachedView = before
            host.addView(before)
            before.submitApps(listOf(app), emptySet(), setOf(0L))
            before.walk().filterIsInstance<EditText>().first().setText("Orchid")
            val result = before.walk().filterIsInstance<TextView>().last { it.tag == app.key }
            assertTrue(result.requestFocusFromTouch())
            val state = parcelCopy(before.saveFeedState())
            host.removeView(before)

            restored = FeedView(fixture, store, {}, {}, {})
            restored.showKeyboardOnInitialOpen()
            restored.restoreFeedState(state)
            attachedView = restored
            host.addView(restored)
            restored.submitApps(listOf(app), emptySet(), setOf(0L))
            restored.onWindowFocusChanged(true)
            assertFalse(restored.walk().filterIsInstance<EditText>().first().isFocused)
            assertTrue(restored.walk().filterIsInstance<TextView>().last { it.tag == app.key }.isFocused)

            store.save(listOf(FeedCard("Orchid note", listOf(app.key))))
            restored.refreshSavedCards()
            assertTrue(restored.walk().filterIsInstance<TextView>().last { it.tag == app.key }.isFocused)
        }
        instrumentation.waitForIdleSync()
        scenario.onActivity {
            val insets = ViewCompat.getRootWindowInsets(restored)
            assertNotNull(insets)
            assertFalse(requireNotNull(insets).isVisible(WindowInsetsCompat.Type.ime()))
        }
    }

    @Test
    fun saveCompletedWhilePausedKeepsTheEditorOnResume() {
        val store = FeedCards(isolated(context).getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
        val app = LauncherApp(AppKey("test.pause", "Main"), "App")
        val card = FeedCard("Plan", listOf(app.key))
        store.save(listOf(card))
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java).also { this.scenario = it }
        lateinit var feed: FeedView
        scenario.onActivity { activity ->
            feed = FeedView(isolated(activity), store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
            attachedView = feed
            activity.findViewById<FrameLayout>(android.R.id.content).addView(feed)
            feed.submitApps(listOf(app), emptySet(), setOf(0L))
            feed.showCardsManager()
            requireNotNull(feed.byText(card.name)).performClick()
            feed.walk().filterIsInstance<EditText>().first().setText("Saved during pause")
            requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
        }
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.onActivity {
            store.save(pending.single().first)
            pending.single().second(true)
            assertEquals("Saved during pause", feed.walk().filterIsInstance<EditText>().first().text.toString())
        }
        scenario.moveToState(Lifecycle.State.RESUMED)
        scenario.onActivity {
            assertEquals("Saved during pause", feed.walk().filterIsInstance<EditText>().first().text.toString())
            assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_save))).isEnabled)
            assertEquals(listOf(card.copy(name = "Saved during pause")), store.load())
        }
    }

    private fun parcelCopy(state: Bundle): Bundle {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(state)
            parcel.setDataPosition(0)
            requireNotNull(parcel.readBundle(state.classLoader))
        } finally {
            parcel.recycle()
        }
    }

    private fun chooserControl(
        scenario: ActivityScenario<SettingsActivity>,
        row: View,
        title: String,
    ): AccessibilityNodeInfo? {
        val visible = until {
            var ready = false
            scenario.onActivity {
                if (row.isAttachedToWindow && row.isShown && row.hasWindowFocus() && row.width > 0 && row.height > 0) {
                    row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), true)
                    val bounds = Rect()
                    ready = row.getGlobalVisibleRect(bounds) && bounds.width() == row.width && bounds.height() == row.height
                }
            }
            ready
        }
        assertTrue("$title was not fully visible in the focused window", visible)
        var found: AccessibilityNodeInfo? = null
        until { node(title)?.takeIf { it.isClickable && it.isEnabled }.also { found = it } != null }
        return found
    }

    private fun openMediaChooser(scenario: ActivityScenario<SettingsActivity>, row: View) {
        val title = context.getString(R.string.feed_media_excluded)
        val control = chooserControl(scenario, row, title)
            ?: throw AssertionError("Actionable excluded-apps control is absent from accessibility: ${mediaChooserDiagnostics()}")
        assertTrue("Excluded-apps accessibility action failed", control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun mediaChoice(text: String): AccessibilityNodeInfo? = activeRoot()
        ?.findAccessibilityNodeInfosByText(text)
        ?.firstOrNull { it.text?.toString() == text && it.isVisibleToUser && it.isCheckable }

    private fun requireMediaChoice(text: String): AccessibilityNodeInfo {
        var found: AccessibilityNodeInfo? = null
        if (!until { mediaChoice(text).also { found = it } != null }) {
            throw AssertionError("No visible checkable $text in media chooser: ${mediaChooserDiagnostics()}")
        }
        return requireNotNull(found)
    }

    private fun mediaChooserDiagnostics(): String {
        val root = activeRoot() ?: return "active accessibility root is null"
        val labels = listOf(
            "Personal player", "Work player", context.getString(R.string.feed_media_excluded),
            context.getString(R.string.feed_no_available_apps), context.getString(android.R.string.ok),
        )
        return "root=${root.className}, window=${root.windowId}; " + labels.joinToString { label ->
            val matches = root.findAccessibilityNodeInfosByText(label).joinToString { item ->
                val parents = generateSequence(item.parent) { it.parent }.take(8).joinToString(">") { it.className.toString() }
                "{text=${item.text}, class=${item.className}, visible=${item.isVisibleToUser}, " +
                    "checkable=${item.isCheckable}, checked=${item.isChecked}, parents=$parents}"
            }
            "$label=[$matches]"
        }
    }

    private fun choice(text: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.className?.toString() == "android.widget.ListView") {
                return node.findAccessibilityNodeInfosByText(text)
                    .firstOrNull { it.text?.toString() == text && it.isVisibleToUser }
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { find(it)?.let { found -> return found } }
            }
            return null
        }
        return activeRoot()?.let(::find)
    }

    private fun activeRoot(): AccessibilityNodeInfo? {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.rootInActiveWindow
    }

    private fun mediaDialogButton(text: String): AccessibilityNodeInfo? {
        val root = activeRoot() ?: return null
        if (root.findAccessibilityNodeInfosByText("Personal player").none { it.text?.toString() == "Personal player" && it.isVisibleToUser && it.isCheckable }) return null
        return root.findAccessibilityNodeInfosByText(text).firstOrNull { it.text?.toString() == text && it.isVisibleToUser && it.isClickable }
    }

    private fun confirmationButton(message: String, label: String): AccessibilityNodeInfo? {
        val root = activeRoot() ?: return null
        if (root.findAccessibilityNodeInfosByText(message).none { it.text?.toString() == message && it.isVisibleToUser }) return null
        return root.findAccessibilityNodeInfosByText(label).firstOrNull {
            it.text?.toString()?.equals(label, ignoreCase = true) == true && it.isVisibleToUser && it.isEnabled && it.isClickable
        }
    }

    private fun node(text: String) = activeRoot()
        ?.findAccessibilityNodeInfosByText(text)?.firstOrNull { it.text?.toString() == text && it.isVisibleToUser }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun View.byText(text: String) = walk().filterIsInstance<TextView>().firstOrNull { it.text.toString() == text }
    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        val group = this@walk as? ViewGroup ?: return@sequence
        for (index in 0 until group.childCount) yieldAll(group.getChildAt(index).walk())
    }
}
