package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.accessibility.AccessibilityNodeInfo
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.EXTRA_FEED_OVERFLOW_ORIGIN
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.SettingsPage
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.ThemeTimeSource
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FeedViewTest {
    @Test
    fun hoursFilterOnlyNamedCardsAndExpireLiveSearchAndOldClicks() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.reader", "Main"), "Reader")
        val mondayNight = FeedCard("Monday night", listOf(app.key), hours = FeedCardHours(1320, 360, setOf(DayOfWeek.MONDAY)))
        assertTrue(store.save(listOf(mondayNight)))
        val clock = ThemeTimeSource.nowZoned
        val utc = ZoneId.of("UTC")
        var now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(21, 59), utc)
        ThemeTimeSource.nowZoned = { now }
        try {
            val launches = mutableListOf<AppKey>()
            val feed = FeedView(context, store, { launches += it.key }, {}, {})
            feed.submitApps(listOf(app), emptySet(), setOf(0L))
            feed.refreshCardHours()
            assertEquals(null, feed.byText(mondayNight.name))

            val query = feed.firstEditText()
            query.setText(mondayNight.name)
            val action = requireNotNull(feed.byText(app.label))
            assertNotNull(feed.byText(mondayNight.name))
            assertTrue(action.performClick())
            assertEquals(listOf(app.key), launches)
            query.setText("")
            assertEquals(null, feed.byText(mondayNight.name))

            now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(22, 0), utc)
            feed.refreshCardHours()
            assertNotNull(feed.byText(mondayNight.name))
            now = ZonedDateTime.of(LocalDate.of(2024, 1, 9), LocalTime.MIDNIGHT, utc)
            feed.refreshCardHours()
            assertNotNull(feed.byText(mondayNight.name))
            now = ZonedDateTime.of(LocalDate.of(2024, 1, 9), LocalTime.of(6, 0), utc)
            feed.refreshCardHours()
            assertEquals(null, feed.byText(mondayNight.name))
        } finally {
            ThemeTimeSource.nowZoned = clock
        }
    }

    @Test
    fun managerCanEditHiddenCardAfterRecreationWithoutLosingHours() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.maps", "Main"), "Maps")
        val hours = FeedCardHours(540, 1020, setOf(DayOfWeek.MONDAY))
        val conditions = FeedCardConditions()
        val widget = FeedCardWidget(321, "fixture.widget", "fixture.widget.Provider", 0L)
        val card = FeedCard("Commute", emptyList(), hours = hours, conditions = conditions, widget = widget)
        assertTrue(store.save(listOf(card)))
        val clock = ThemeTimeSource.nowZoned
        val utc = ZoneId.of("UTC")
        ThemeTimeSource.nowZoned = { ZonedDateTime.of(LocalDate.of(2024, 1, 7), LocalTime.NOON, utc) }
        try {
            fun feed() = FeedView(context, store, {}, {}, {}).apply {
                submitApps(listOf(app), emptySet(), setOf(0L))
            }
            val before = feed()
            assertEquals(null, before.byText(card.name))
            before.showCardsManager()
            before.walk().filterIsInstance<TextView>().single { it.text.startsWith(card.name) }.performClick()
            before.firstEditText().setText("Ride")
            val editorState = parcelCopy(before.saveFeedState())
            val restored = feed()
            restored.restoreFeedState(editorState)
            requireNotNull(restored.byText(context.getString(R.string.feed_save))).performClick()
            assertEquals(listOf(card.copy(name = "Ride")), store.load())
            assertEquals(hours, store.load().single().hours)
            assertEquals(conditions, store.load().single().conditions)
            assertEquals(widget, store.load().single().widget)
            assertNotNull(restored.byText(context.getString(R.string.feed_cards_manager)))
            assertTrue(restored.handleBack())
            assertEquals(null, restored.byText("Ride"))
            ThemeTimeSource.nowZoned = { ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.of(9, 0), utc) }
            restored.refreshCardHours()
            assertNotNull(restored.byText("Ride"))
        } finally {
            ThemeTimeSource.nowZoned = clock
        }
    }

    @Test
    fun cardNameSearchResolvesSavedProfileActionAndEditsPersist() = withFeedStore { context, store ->
        val personal = LauncherApp(AppKey("test.maps", "Maps"), "Maps")
        val work = LauncherApp(personal.key.copy(userSerial = 12), "Maps", badgedLabel = "Work Maps")
        val card = FeedCard("Café plan", listOf(work.key))
        store.save(listOf(card))
        val launches = mutableListOf<AppKey>()
        val feed = FeedView(context, store, { launches += it.key }, {}, {})
        feed.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))

        val search = feed.firstEditText()
        search.setText("  CAFE ")
        assertNotNull(feed.byText(card.name))
        assertTrue(requireNotNull(feed.byText("Maps")).performClick())
        assertEquals(listOf(work.key), launches)

        val editDescription = context.getString(R.string.feed_edit_card, card.name)
        assertTrue(requireNotNull(feed.walk().firstOrNull { it.contentDescription == editDescription }).performClick())
        val name = feed.firstEditText()
        name.setText("  ")
        val save = requireNotNull(feed.byText(context.getString(R.string.feed_save)))
        assertFalse(save.isEnabled)
        name.setText("Weekend plan")
        assertTrue(save.isEnabled)
        assertTrue(save.performClick())
        assertEquals(listOf(FeedCard("Weekend plan", listOf(work.key))), store.load())
        assertEquals("  CAFE ", feed.firstEditText().text.toString())
        assertNotNull(feed.byText(context.getString(R.string.feed_no_results)))

        feed.firstEditText().setText("maps")
        assertFalse(feed.walk().any { it is TextView && it.text.toString() == "Weekend plan" })
        assertEquals(2, feed.walk().count { it is TextView && it.text.toString() == "Maps" })
        feed.firstEditText().setText("")
        assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_add_card))).performClick())
        feed.firstEditText().setText("Unsaved card")
        assertFalse(requireNotNull(feed.byText(context.getString(R.string.feed_save))).isEnabled)
        assertTrue(feed.handleBack())
        assertEquals(listOf("Weekend plan"), store.load().map { it.name })
        assertFalse(feed.handleBack())
    }

    @Test
    fun featuredProfilePersistsAndManagerReturnsToSavedCards() = withFeedStore { context, store ->
        val work = LauncherApp(AppKey("test.maps", "Maps", userSerial = 12), "Maps", badgedLabel = "Work Maps")
        val card = FeedCard("Work card", emptyList(), work.key)
        store.save(listOf(card))
        val launches = mutableListOf<AppKey>()
        val feed = FeedView(context, store, { launches += it.key }, {}, {})
        feed.submitApps(listOf(work), emptySet(), setOf(12L))

        feed.showCardsManager()
        val managerTitle = context.getString(R.string.feed_cards_manager)
        assertNotNull(feed.byText(managerTitle))
        assertTrue(feed.walk().any { it is FeedMediaCard })
        assertEquals("Work Maps", requireNotNull(feed.byText("Maps")).contentDescription.toString())
        feed.submitApps(listOf(work), emptySet(), emptySet())
        assertEquals(null, feed.byText("Maps"))
        feed.submitApps(listOf(work), setOf(work.key), setOf(12L))
        assertEquals(null, feed.byText("Maps"))
        feed.submitApps(listOf(work), emptySet(), setOf(12L))
        assertNotNull(feed.byText("Maps"))
        assertTrue(requireNotNull(feed.byText(card.name)).performClick())
        val save = requireNotNull(feed.byText(context.getString(R.string.feed_save)))
        assertTrue(save.isEnabled)
        assertTrue(save.performClick())
        assertEquals(listOf(card), store.load())
        assertNotNull(feed.byText(managerTitle))
        assertTrue(feed.handleBack())
        assertTrue(requireNotNull(feed.byText("Maps")).performClick())
        assertEquals(listOf(work.key), launches)
    }

    @Test
    fun appSearchStartsAnUnsavedFeaturedCardAndBackSkipsTheManager() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.maps", "Main", 12), "Maps", badgedLabel = "Work Maps")
        val feed = FeedView(context, store, {}, {}, {})
        var closed = 0
        feed.onAppCardEditorClosed = { closed++ }
        feed.submitApps(listOf(app), emptySet(), setOf(12L))
        feed.showCardsManager()
        assertTrue(feed.editAppCard(app.copy(label = "Old label")))
        assertEquals(app.label, feed.firstEditText().text.toString())
        assertNotNull(feed.byText(app.accessibilityLabel))
        assertNotNull(feed.byText(context.getString(R.string.feed_replace_featured)))
        assertTrue(store.load().isEmpty())
        feed.firstEditText().setText("Discard this")
        assertTrue(feed.handleBack())
        assertEquals(1, closed)
        assertFalse(feed.handleBack())
        assertEquals(null, feed.byText(context.getString(R.string.feed_cards_manager)))
        assertEquals(null, feed.byText(context.getString(R.string.feed_add_card)))
        assertTrue(store.load().isEmpty())

        assertTrue(feed.editAppCard(app))
        val save = requireNotNull(feed.byText(context.getString(R.string.feed_save)))
        assertTrue(save.isEnabled)
        assertTrue(save.performClick())
        assertEquals(listOf(FeedCard(app.label, emptyList(), app.key)), store.load())
        assertEquals(2, closed)
        assertFalse(feed.handleBack())
    }

    @Test
    fun restoredAppSearchEditsOnlyTheMatchingFeaturedProfileCard() = withFeedStore { context, store ->
        val personal = LauncherApp(AppKey("test.maps", "Main"), "Personal maps")
        val work = LauncherApp(personal.key.copy(userSerial = 12), "Work maps")
        val other = FeedCard("Personal", listOf(work.key), personal.key)
        val match = FeedCard("Commute", listOf(personal.key), work.key, FeedCardHours(1320, 360))
        store.save(listOf(other, match))
        val before = FeedView(context, store, {}, {}, {})
        before.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
        assertTrue(before.editAppCard(work))
        assertEquals(match.name, before.firstEditText().text.toString())
        assertNotNull(before.byText(personal.label))
        before.firstEditText().setText("  Office trip  ")

        val restored = FeedView(context, store, {}, {}, {})
        var closed = 0
        restored.onAppCardEditorClosed = { closed++ }
        restored.restoreFeedState(parcelCopy(before.saveFeedState()))
        assertEquals(null, restored.byText("  Office trip  "))
        restored.submitApps(listOf(personal, work), emptySet(), setOf(12L))
        assertEquals("  Office trip  ", restored.firstEditText().text.toString())
        assertEquals(null, restored.byText(personal.label))
        assertTrue(requireNotNull(restored.byText(context.getString(R.string.feed_save))).performClick())
        assertEquals(listOf(other, match.copy(name = "Office trip")), store.load())
        assertEquals(1, closed)
        assertFalse(restored.handleBack())

        restored.showCardsManager()
        assertTrue(requireNotNull(restored.byText("Office trip\n${requireNotNull(match.hours).summary(context)}")).performClick())
        assertTrue(restored.handleBack())
        assertNotNull(restored.byText(context.getString(R.string.feed_cards_manager)))
        assertEquals(1, closed)
    }

    @Test
    fun appSearchRejectsStaleOrHiddenAppsAndMasksDraftUntilProfileReturns() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.private", "Main", 12), "Private app")
        val feed = FeedView(context, store, {}, {}, {})
        var closed = 0
        feed.onAppCardEditorClosed = { closed++ }
        assertFalse(feed.editAppCard(app))
        feed.submitApps(listOf(app), setOf(app.key), setOf(12L))
        assertFalse(feed.editAppCard(app))
        feed.submitApps(listOf(app), emptySet(), setOf(0L))
        assertFalse(feed.editAppCard(app))
        assertEquals(0, closed)

        feed.submitApps(listOf(app), emptySet(), setOf(12L))
        assertTrue(feed.editAppCard(app))
        val staleSave = requireNotNull(feed.byText(context.getString(R.string.feed_save)))
        feed.submitApps(listOf(app), emptySet(), emptySet())
        assertEquals(null, feed.byText(app.label))
        assertFalse(requireNotNull(feed.byText(context.getString(R.string.feed_save))).isEnabled)
        staleSave.performClick()
        assertTrue(store.load().isEmpty())
        assertEquals(0, closed)
        feed.submitApps(listOf(app), emptySet(), setOf(12L))
        assertEquals(app.label, feed.firstEditText().text.toString())
        val back = context.getString(R.string.settings_style_back)
        assertTrue(feed.walk().first { it.contentDescription == back }.performClick())
        assertEquals(1, closed)
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun frequentAppsRankAndExcludeHiddenAndMissing() = withFeedStore { _, store ->
        val personal = LauncherApp(AppKey("test.maps", "Maps"), "Maps")
        val work = LauncherApp(personal.key.copy(userSerial = 12), "Maps", badgedLabel = "Work Maps")
        val missing = AppKey("test.missing", "Missing")
        store.recordLaunch(work.key)
        store.recordLaunch(work.key)
        store.recordLaunch(personal.key)
        store.recordLaunch(missing)
        val apps = mapOf(personal.key to personal, work.key to work)
        assertEquals(listOf(work, personal), store.frequentApps(apps, emptySet()))
        assertEquals(listOf(personal), store.frequentApps(apps, setOf(work.key)))
        store.recordLaunch(personal.key)
        assertEquals(listOf(personal, work), store.frequentApps(apps, emptySet()))
    }

    @Test
    fun frequentChipLaunchesAndMediaAppearsInSearch() = withFeedStore { context, store ->
        val work = LauncherApp(AppKey("test.maps", "Maps", userSerial = 12), "Maps", badgedLabel = "Work Maps")
        store.recordLaunch(work.key)
        val launches = mutableListOf<AppKey>()
        val feed = FeedView(context, store, { launches += it.key }, {}, {})
        feed.submitApps(listOf(work), emptySet(), setOf(12L))

        assertTrue(requireNotNull(feed.byText("Maps")).performClick())
        assertEquals(listOf(work.key), launches)
        feed.firstEditText().setText("media")
        assertTrue(feed.walk().any { it is FeedMediaCard })
    }

    @Test
    fun calendarSearchAndManagerEntryShowCalendarCard() = withFeedStore { context, store ->
        val feed = FeedView(context, store, {}, {}, {})
        feed.firstEditText().setText("cal")
        assertTrue(feed.walk().any { it is FeedCalendarCard })

        feed.showCardsManager()
        assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_calendar_title))).performClick())
        assertTrue(feed.walk().any { it is FeedCalendarCard })
    }

    @Test
    fun frequentAppsCapAtSix() = withFeedStore { _, store ->
        val apps = (1..7).map { LauncherApp(AppKey("test.app$it", "App$it"), "App$it") }
        apps.forEach { store.recordLaunch(it.key) }
        assertEquals(apps.takeLast(6).reversed(), store.frequentApps(apps.associateBy { it.key }, emptySet()))
    }

    @Test
    fun shortcutIdentitySurvivesCardStorage() = withFeedStore { _, store ->
        val card = FeedCard("Route", listOf(AppKey("test.maps", "Maps", 12, "route")))
        store.save(listOf(card))
        assertEquals(listOf(card), store.load())
    }

    @Test
    fun savedShortcutResolvesAndLaunchesOrShowsUnavailable() = withFeedStore { context, store ->
        val parent = LauncherApp(AppKey("test.maps", "Maps", userSerial = 12), "Maps")
        val shortcut = LauncherApp(parent.key.copy(shortcutId = "route"), "Route")
        store.save(listOf(FeedCard("Trip", listOf(shortcut.key))))
        val launches = mutableListOf<AppKey>()
        val feed = FeedView(context, store, { launches += it.key }, {}, {}, onResolveActions = { _, result -> result(listOf(shortcut)) })
        feed.submitApps(listOf(parent), emptySet(), setOf(12L))
        assertTrue(requireNotNull(feed.byText("Route")).performClick())
        assertEquals(listOf(shortcut.key), launches)

        val unavailable = FeedView(context, store, {}, {}, {}, onResolveActions = { _, result -> result(emptyList()) })
        unavailable.submitApps(listOf(parent), emptySet(), setOf(12L))
        assertEquals(null, unavailable.byText("Route"))
        assertNotNull(unavailable.byText(context.getString(R.string.feed_unavailable_app, shortcut.key.packageName)))
    }

    @Test
    fun savingWhileFeaturedProfileIsLockedPreservesItsShortcuts() = withFeedStore { context, store ->
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal app")
        val work = LauncherApp(AppKey("test.work", "Main", 12), "Work app")
        val regular = LauncherApp(personal.key.copy(shortcutId = "regular"), "Personal shortcut")
        val workAction = LauncherApp(work.key.copy(shortcutId = "regular"), "Work shortcut")
        val featured = LauncherApp(work.key.copy(shortcutId = "featured"), "Work featured")
        val card = FeedCard("Planner", listOf(regular.key, workAction.key), featured.key)
        store.save(listOf(card))
        val launches = mutableListOf<AppKey>()
        val feed = FeedView(context, store, { launches += it.key }, {}, {}, onResolveActions = { keys, result ->
            result(listOf(regular, workAction, featured).filter { it.key in keys })
        })
        val apps = listOf(personal, work)
        feed.submitApps(apps, emptySet(), setOf(0L, 12L))
        feed.showCardsManager()
        assertTrue(requireNotNull(feed.byText(card.name)).performClick())
        feed.firstEditText().setText("Renamed")
        feed.submitApps(apps, emptySet(), setOf(0L))
        assertEquals(null, feed.byText(featured.label))
        assertEquals(null, feed.byText(workAction.label))
        assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick())
        assertEquals(listOf(card.copy(name = "Renamed")), store.load())

        assertTrue(feed.handleBack())
        assertTrue(requireNotNull(feed.byText(regular.label)).performClick())
        assertEquals(null, feed.byText(featured.label))
        feed.submitApps(apps, emptySet(), setOf(0L, 12L))
        assertTrue(requireNotNull(feed.byText(featured.label)).performClick())
        assertTrue(requireNotNull(feed.byText(workAction.label)).performClick())
        assertEquals(listOf(regular.key, featured.key, workAction.key), launches)
    }

    @Test
    fun featuredShortcutProfileLossAndUnavailableResolutionPreserveRegularActions() = withFeedStore { context, store ->
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal app")
        val work = LauncherApp(AppKey("test.work", "Main", 12), "Work app")
        val regular = LauncherApp(personal.key.copy(shortcutId = "regular"), "Regular shortcut")
        val featured = LauncherApp(work.key.copy(shortcutId = "featured"), "Featured shortcut")
        val card = FeedCard("Trip", listOf(regular.key), featured.key)
        store.save(listOf(card))
        val launches = mutableListOf<AppKey>()
        val requests = mutableListOf<Pair<List<AppKey>, (List<LauncherApp>) -> Unit>>()
        val feed = FeedView(context, store, { launches += it.key }, {}, {}, onResolveActions = { keys, result ->
            requests += keys to result
        })
        val apps = listOf(personal, work)
        feed.submitApps(apps, emptySet(), setOf(0L, 12L))
        val staleResolution = requests.last().second
        staleResolution(listOf(regular, featured))
        val staleFeatured = requireNotNull(feed.byText(featured.label))
        assertTrue(requireNotNull(feed.byText(regular.label)).performClick())

        feed.submitApps(apps, emptySet(), setOf(0L))
        staleFeatured.performClick()
        staleResolution(listOf(regular, featured))
        assertEquals(listOf(regular.key), launches)
        assertEquals(null, feed.byText(featured.label))
        assertEquals(null, feed.byText(context.getString(R.string.feed_unavailable_app, work.key.packageName)))
        assertEquals(listOf(card), store.load())

        feed.submitApps(apps, emptySet(), setOf(0L, 12L))
        requests.last().second(listOf(regular))
        assertEquals(null, feed.byText(featured.label))
        assertNotNull(feed.byText(context.getString(R.string.feed_unavailable_app, work.key.packageName)))
        assertTrue(requireNotNull(feed.byText(regular.label)).performClick())

        feed.submitApps(apps, emptySet(), setOf(0L, 12L))
        requests.last().second(listOf(regular, featured))
        assertTrue(requireNotNull(feed.byText(featured.label)).performClick())
        assertEquals(listOf(regular.key, regular.key, featured.key), launches)
        assertEquals(listOf(card), store.load())
    }

    @Test
    fun cancelingWidgetCardEditKeepsItsSavedAllocation() = withFeedStore { context, store ->
        val host = FeedWidgetHost(context)
        val initialIds = host.appWidgetIds.toSet()
        try {
            val id = host.allocate()
            val card = FeedCard("Widget card", emptyList(), widget = FeedCardWidget(id, "fixture.widget", "fixture.widget.Provider", 0L))
            assertTrue(store.save(listOf(card)))
            val feed = FeedView(
                context,
                store,
                {},
                {},
                {},
                feedWidgetHost = host,
                onReleaseFeedWidget = host::release,
                onReleaseFeedWidgetId = host::release
            )
            feed.submitApps(emptyList(), emptySet(), setOf(0L))
            feed.showCardsManager()
            assertTrue(requireNotNull(feed.byText(card.name)).performClick())
            assertTrue(feed.handleBack())
            assertEquals(listOf(card), store.load())
            assertTrue(id in host.appWidgetIds)
            assertTrue(id in feed.retainedWidgetIds())
        } finally {
            host.appWidgetIds.filter { it !in initialIds }.forEach(host::release)
        }
    }

    @Test
    fun profileChangesMaskCardsSearchAndStaleActionsWithoutLosingEdits() = withFeedStore { context, store ->
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal calendar")
        val work = LauncherApp(AppKey("test.work.secret", "Main", 12), "Work secret")
        val shortcut = LauncherApp(work.key.copy(shortcutId = "confidential"), "Work shortcut")
        val card = FeedCard("Planner", listOf(personal.key, work.key, shortcut.key), work.key)
        store.save(listOf(card))
        store.recordLaunch(personal.key)
        store.recordLaunch(work.key)
        val launches = mutableListOf<AppKey>()
        val requests = mutableListOf<Pair<List<AppKey>, (List<LauncherApp>) -> Unit>>()
        val feed = FeedView(context, store, { launches += it.key }, {}, {}, onResolveActions = { keys, result -> requests += keys to result })
        val apps = listOf(personal, work)
        val hidden = setOf(personal.key)
        feed.submitApps(apps, hidden, setOf(0L))
        assertTrue(requests.isEmpty())
        assertNotNull(feed.byText(personal.label))
        assertEquals(null, feed.byText(work.label))
        assertEquals(null, feed.byText(context.getString(R.string.feed_unavailable_app, work.key.packageName)))
        feed.firstEditText().setText("personal calendar")
        assertNotNull("A user-hidden app remains explicitly searchable", feed.byText(personal.label))
        feed.firstEditText().setText("")
        feed.submitApps(apps, hidden, setOf(0L, 12L))
        assertEquals(listOf(shortcut.key), requests.last().first)
        val staleWork = requireNotNull(feed.byText(work.label))
        val staleResolution = requests.last().second
        feed.submitApps(apps, hidden, setOf(0L))
        staleWork.performClick()
        staleResolution(listOf(shortcut))
        assertTrue(launches.isEmpty())
        assertEquals(null, feed.byText(work.label))
        assertEquals(null, feed.byText(shortcut.label))
        assertEquals(listOf(card), store.load())
        feed.submitApps(apps, hidden, setOf(0L, 12L))
        requests.last().second(listOf(shortcut))
        assertNotNull(feed.byText(shortcut.label))
        val edit = context.getString(R.string.feed_edit_card, card.name)
        assertTrue(requireNotNull(feed.walk().firstOrNull { it.contentDescription == edit }).performClick())
        feed.firstEditText().setText("Draft planner")
        feed.submitApps(apps, hidden, setOf(0L))
        assertEquals("Draft planner", feed.firstEditText().text.toString())
        assertEquals(null, feed.byText(work.label))
        assertEquals(null, feed.byText(shortcut.label))
        assertEquals(null, feed.byText(context.getString(R.string.feed_unavailable_app, work.key.packageName)))
        feed.submitApps(apps, hidden, setOf(0L, 12L))
        requests.last().second(listOf(shortcut))
        assertEquals("Draft planner", feed.firstEditText().text.toString())
        assertNotNull(feed.byText(work.label))
        assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick())
        assertEquals(listOf(card.copy(name = "Draft planner")), store.load())
    }

    @Test
    fun overflowSettingsReturnsToWorkspaceAndColorsReturnsToFeed() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val lifecycle = ActivityLifecycleMonitorRegistry.getInstance()
        val liveSettings = mutableSetOf<SettingsActivity>()
        val lifecycleEvents = mutableListOf<String>()
        val lifecycleCallback = ActivityLifecycleCallback { activity, stage ->
            if (activity is SettingsActivity) {
                lifecycleEvents.add("$stage ${System.identityHashCode(activity)} ${activity.intent}")
                when (stage) {
                    Stage.PRE_ON_CREATE, Stage.CREATED -> liveSettings.add(activity)
                    Stage.DESTROYED -> liveSettings.remove(activity)
                    else -> Unit
                }
            }
        }
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return true
                SystemClock.sleep(25)
            } while (SystemClock.uptimeMillis() < deadline)
            return false
        }
        fun freshRoot(): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
            return instrumentation.uiAutomation.rootInActiveWindow
        }
        fun dumpTree(): String {
            val root = freshRoot() ?: return "<no active accessibility window>"
            val result = StringBuilder()
            fun append(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null) return
                result.append("  ".repeat(depth)).append("class=").append(node.className)
                    .append(" text=").append(node.text).append(" contentDescription=").append(node.contentDescription)
                    .append(" clickable=").append(node.isClickable).append(" visible=").append(node.isVisibleToUser)
                    .append('\n')
                for (index in 0 until node.childCount) append(node.getChild(index), depth + 1)
            }
            append(root, 0)
            return result.toString()
        }
        fun checkStep(step: String, condition: Boolean) {
            if (!condition) {
                var events = emptyList<String>()
                instrumentation.runOnMainSync { events = lifecycleEvents.toList() }
                throw AssertionError("$step\nLifecycle events: $events\nAccessibility tree:\n${dumpTree()}")
            }
        }
        fun findNode(root: AccessibilityNodeInfo?, text: String, popupRow: Boolean = false): AccessibilityNodeInfo? {
            if (root == null) return null
            if (root.isVisibleToUser && if (popupRow) {
                    root.isClickable && root.text?.toString() == text &&
                        root.parent?.className?.toString() == "android.widget.ListView"
                } else {
                    root.text?.toString()?.contains(text) == true ||
                        root.contentDescription?.toString()?.contains(text) == true
                }
            ) return root
            for (index in 0 until root.childCount) {
                findNode(root.getChild(index), text, popupRow)?.let { return it }
            }
            return null
        }
        fun findClickableDescription(root: AccessibilityNodeInfo?, description: String): AccessibilityNodeInfo? {
            if (root == null) return null
            if (root.isVisibleToUser && root.isClickable && root.contentDescription?.toString() == description) return root
            for (index in 0 until root.childCount) {
                findClickableDescription(root.getChild(index), description)?.let { return it }
            }
            return null
        }
        fun activateControl(text: String): Boolean {
            fun find(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (root == null) return null
                if (root.isVisibleToUser && root.isClickable &&
                    (root.text?.toString() == text || root.contentDescription?.toString() == text)) return root
                for (index in 0 until root.childCount) find(root.getChild(index))?.let { return it }
                return null
            }
            return (findClickableDescription(freshRoot(), text) ?: find(freshRoot()))
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        instrumentation.runOnMainSync { lifecycle.addLifecycleCallback(lifecycleCallback) }
        try {
            val scenario = try {
                ActivityScenario.launch(HomeActivity::class.java)
            } catch (error: AssertionError) {
                throw AssertionError("Home launch failed\nAccessibility tree:\n${dumpTree()}", error)
            }
            scenario.use {
                fun awaitResumedSettings(previous: android.app.Activity?, step: String): SettingsActivity {
                    var found: SettingsActivity? = null
                    checkStep(step, until {
                        instrumentation.runOnMainSync {
                            found = lifecycle.getActivitiesInStage(Stage.RESUMED)
                                .filterIsInstance<SettingsActivity>()
                                .firstOrNull { activity ->
                                    activity in liveSettings && activity !== previous &&
                                        !activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus()
                                }
                        }
                        found != null
                    })
                    return requireNotNull(found)
                }
                try {
                    // Home consumes this action, so deliver it after ActivityScenario matches its launch intent.
                    scenario.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        drawer.open(showKeyboard = false)
                        assertTrue(drawer.isOpen)
                        instrumentation.callActivityOnNewIntent(
                            activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"),
                        )
                    }
                    lateinit var feed: FeedView
                    checkStep("Cards manager did not appear", until {
                        var ready = false
                        scenario.onActivity { activity ->
                            val candidate = activity.findViewById<View>(android.R.id.content).walk()
                                .filterIsInstance<FeedView>().firstOrNull()
                            if (candidate != null && candidate.byText(context.getString(R.string.feed_cards_manager)) != null) {
                                feed = candidate
                                ready = true
                            }
                        }
                        ready
                    })
                    fun backAndOpenOverflow(step: String) {
                        var backed = false
                        var opened = false
                        scenario.onActivity {
                            backed = feed.handleBack()
                            if (backed) {
                                val more = feed.walk().firstOrNull {
                                    it.contentDescription?.toString() == context.getString(R.string.feed_more)
                                }
                                opened = more?.performClick() == true
                            }
                        }
                        checkStep("$step: Back did not return to feed", backed)
                        checkStep("$step: feed overflow did not open", opened)
                    }
                    backAndOpenOverflow("Cards manager")
                    checkStep("Cards manager popup row could not be activated", until {
                        findNode(freshRoot(), context.getString(R.string.feed_cards_manager), popupRow = true)
                            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                    checkStep("Cards manager did not reopen from popup", until {
                        var ready = false
                        scenario.onActivity { activity ->
                            val candidate = activity.findViewById<View>(android.R.id.content).walk()
                                .filterIsInstance<FeedView>().firstOrNull()
                            ready = candidate?.byText(context.getString(R.string.feed_cards_manager)) != null
                            if (ready) feed = candidate!!
                        }
                        ready
                    })
                    backAndOpenOverflow("Reopened cards manager")
                    checkStep("Add card popup row could not be activated", until {
                        findNode(freshRoot(),
                            context.getString(R.string.feed_add_card), popupRow = true)
                            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                    checkStep("Card editor did not appear", until {
                        var shown = false
                        scenario.onActivity { shown = feed.byText(context.getString(R.string.feed_card_details)) != null }
                        shown
                    })
                    backAndOpenOverflow("Card editor")
                    checkStep("Settings popup row could not be activated", until {
                        findNode(freshRoot(),
                            context.getString(R.string.settings_tab_settings), popupRow = true)
                            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                    val launched = awaitResumedSettings(null, "SettingsActivity was not launched and resumed")
                    checkStep("Settings intent is not ACTION_VIEW: ${launched.intent}", launched.intent.action == Intent.ACTION_VIEW)
                    checkStep("Settings intent has the wrong URI: ${launched.intent}", launched.intent.data == Uri.parse("vesna://settings/feed"))
                    checkStep("Settings intent lacks overflow origin", launched.intent.getBooleanExtra(EXTRA_FEED_OVERFLOW_ORIGIN, false))
                    checkStep("Settings intent does not resolve to Feed: ${launched.intent}", SettingsPage.fromIntent(launched.intent) == SettingsPage.FEED)
                    checkStep("Feed settings page did not appear", until {
                        findNode(freshRoot(),
                            context.getString(R.string.feed_settings_before_first)) != null
                    })
                    fun homeReady(): Boolean {
                        var ready = false
                        scenario.onActivity { activity ->
                            ready = activity.hasWindowFocus() &&
                                !activity.findViewById<DrawerView>(R.id.drawer).isOpen &&
                                activity.findViewById<View>(android.R.id.content).walk().none { it is FeedView }
                        }
                        return ready
                    }
                    fun feedSettingsVisible() = findNode(freshRoot(), context.getString(R.string.feed_settings_before_first)) != null
                    val savedRows = FeedPreferences(context).frequentAppRows
                    checkStep("Frequent apps options could not be activated", until {
                        activateControl(context.getString(R.string.feed_settings_frequent_apps_options))
                    })
                    checkStep("Frequent apps dialog did not appear", until {
                        findNode(freshRoot(), context.getString(R.string.drawer_groups_cancel)) != null
                    })
                    val increasing = savedRows < 3
                    val changedRows = savedRows + if (increasing) 1 else -1
                    val direction = if (increasing) "increase" else "decrease"
                    val stepLabel = if (increasing) R.string.feed_settings_increase_app_rows else R.string.feed_settings_decrease_app_rows
                    checkStep("Rows $direction button could not be activated", until {
                        activateControl(context.getString(stepLabel))
                    })
                    val rowValue = context.resources.getQuantityString(R.plurals.feed_settings_rows, changedRows, changedRows)
                    checkStep("Dialog did not show $changedRows rows", until {
                        findNode(freshRoot(), context.getString(R.string.drawer_groups_cancel)) != null &&
                            findNode(freshRoot(), rowValue) != null
                    })
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    checkStep("Dialog did not close on Feed settings", until {
                        findNode(freshRoot(), context.getString(R.string.drawer_groups_cancel)) == null && feedSettingsVisible()
                    })
                    checkStep("Cancelled rows draft was persisted", FeedPreferences(context).frequentAppRows == savedRows)
                    checkStep("Colors row could not be activated", until {
                        activateControl(context.getString(R.string.settings_style_colors))
                    })
                    checkStep("Colors editor did not appear", until {
                        findClickableDescription(freshRoot(), context.getString(R.string.settings_style_back)) != null
                    })
                    instrumentation.runOnMainSync {
                        launched.viewModelStore.clear()
                        launched.recreate()
                    }
                    val recreated = awaitResumedSettings(launched, "SettingsActivity was not recreated and resumed")
                    checkStep("Original SettingsActivity was not destroyed", until {
                        var destroyed = false
                        instrumentation.runOnMainSync { destroyed = launched.isDestroyed }
                        destroyed
                    })
                    checkStep("Recreated SettingsActivity lost overflow origin", recreated.intent.getBooleanExtra(EXTRA_FEED_OVERFLOW_ORIGIN, false))
                    checkStep("Colors editor was not restored", until {
                        findClickableDescription(freshRoot(), context.getString(R.string.settings_style_back)) != null
                    })
                    checkStep("Colors Up could not be activated", until {
                        activateControl(context.getString(R.string.settings_style_back))
                    })
                    checkStep("Feed settings did not return from Colors", until { feedSettingsVisible() })
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    checkStep("Home did not regain focus directly from Feed settings", until { homeReady() })

                    fun reopenManager() {
                        scenario.onActivity { activity ->
                            instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
                        }
                        checkStep("Cards manager did not reopen", until {
                            var ready = false
                            scenario.onActivity { activity ->
                                val candidate = activity.findViewById<View>(android.R.id.content).walk()
                                    .filterIsInstance<FeedView>().firstOrNull()
                                if (candidate != null && candidate.byText(context.getString(R.string.feed_cards_manager)) != null) {
                                    feed = candidate
                                    ready = true
                                }
                            }
                            ready
                        })
                    }
                    reopenManager()
                    backAndOpenOverflow("Reopened cards manager")
                    checkStep("Settings popup row could not be activated again", until {
                        findNode(freshRoot(), context.getString(R.string.settings_tab_settings), popupRow = true)
                            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                    val toolbarSettings = awaitResumedSettings(recreated, "SettingsActivity was not relaunched and resumed")
                    checkStep("Toolbar Settings intent lost overflow origin", toolbarSettings.intent.getBooleanExtra(EXTRA_FEED_OVERFLOW_ORIGIN, false))
                    checkStep("Feed settings did not reopen", until { feedSettingsVisible() })
                    checkStep("Feed settings Up could not be activated", until {
                        activateControl(context.getString(R.string.feed_settings_back))
                    })
                    checkStep("Feed settings Up did not return directly to Home", until { homeReady() })

                    reopenManager()
                    var backed = false
                    scenario.onActivity { backed = feed.handleBack() }
                    checkStep("Cards manager did not return to feed", backed)
                    var chipClicked = false
                    scenario.onActivity {
                        chipClicked = feed.walk().firstOrNull {
                            it is TextView && it.text.toString() == context.getString(R.string.feed_settings)
                        }?.performClick() == true
                    }
                    checkStep("Feed settings chip could not be activated", chipClicked)
                    val chipSettings = awaitResumedSettings(toolbarSettings, "SettingsActivity was not launched and resumed from chip")
                    checkStep("Chip intent unexpectedly has overflow origin", !chipSettings.intent.getBooleanExtra(EXTRA_FEED_OVERFLOW_ORIGIN, false))
                    checkStep("Feed settings did not appear from chip", until { feedSettingsVisible() })
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    checkStep("Settings directory did not appear after chip Back", until {
                        findNode(freshRoot(), context.getString(R.string.settings_home_screen)) != null
                    })
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    checkStep("Home did not regain focus after Settings directory", until { homeReady() })
                } finally {
                    instrumentation.runOnMainSync { liveSettings.toList().forEach { if (!it.isFinishing && !it.isDestroyed) it.finish() } }
                    instrumentation.waitForIdleSync()
                }
            }
        } finally {
            instrumentation.runOnMainSync { lifecycle.removeLifecycleCallback(lifecycleCallback) }
        }
    }

    @Test
    fun newPublicFeedIntentClearsOverflowOrigin() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun freshRoot(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
            return instrumentation.uiAutomation.rootInActiveWindow
        }
        fun dump(node: AccessibilityNodeInfo?, depth: Int = 0): String {
            if (node == null) return if (depth == 0) "<no active accessibility window>" else ""
            return "${"  ".repeat(depth)}${node.className} text=${node.text} description=${node.contentDescription}\n" +
                (0 until node.childCount).joinToString("") { dump(node.getChild(it), depth + 1) }
        }
        fun contains(node: AccessibilityNodeInfo?, text: String): Boolean {
            if (node == null) return false
            if (node.isVisibleToUser && (node.text?.toString()?.contains(text) == true ||
                    node.contentDescription?.toString()?.contains(text) == true)) return true
            return (0 until node.childCount).any { contains(node.getChild(it), text) }
        }
        fun checkEventually(step: String, condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return
                SystemClock.sleep(25)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("$step\nAccessibility tree:\n${dump(freshRoot())}")
        }
        val uri = Uri.parse("vesna://settings/feed")
        val initial = Intent(context, SettingsActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(uri).putExtra(EXTRA_FEED_OVERFLOW_ORIGIN, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<SettingsActivity>(initial).use { scenario ->
            checkEventually("Feed settings did not appear") {
                contains(freshRoot(), context.getString(R.string.feed_settings_before_first))
            }
            lateinit var original: SettingsActivity
            scenario.onActivity { activity ->
                original = activity
                activity.startActivity(Intent(Intent.ACTION_VIEW, uri).setClass(activity, SettingsActivity::class.java))
            }
            checkEventually("Existing SettingsActivity did not receive the public intent") {
                var received = false
                scenario.onActivity { activity ->
                    received = activity === original && !activity.intent.hasExtra(EXTRA_FEED_OVERFLOW_ORIGIN)
                }
                received
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            checkEventually("Settings directory did not appear after Back") {
                contains(freshRoot(), context.getString(R.string.settings_home_screen))
            }
        }
    }

    @Test
    fun feedSearchAppearanceUpdatesLiveAndPreservesQueryAcrossDisabledRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val prefix = "feed-search-appearance-${UUID.randomUUID()}"
        val calendarDirectory = File(target.noBackupFilesDir, "$prefix-calendar")
        check(calendarDirectory.mkdirs())
        val names = mutableSetOf<String>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            lateinit var feed: FeedView
            lateinit var preferences: SurfaceStylePreferences
            lateinit var store: FeedCards
            lateinit var isolated: Context
            val app = LauncherApp(AppKey("fixture.feed.appearance", "Main", 0L), "Suggested fixture")
            scenario.onActivity { activity ->
                val configuration = Configuration(activity.resources.configuration).apply {
                    fontScale = 2f
                    setLayoutDirection(java.util.Locale("ar"))
                }
                isolated = object : ContextWrapper(activity.createConfigurationContext(configuration)) {
                    override fun getNoBackupFilesDir(): File = calendarDirectory
                    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                        val fixture = "$prefix-$name"
                        names.add(fixture)
                        return target.getSharedPreferences(fixture, mode)
                    }
                }
                preferences = SurfaceStylePreferences(isolated)
                preferences.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, 0xff2a3042.toInt())
                preferences.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, Color.WHITE)
                FeedPreferences(isolated).showFrequentApps = true
                FeedPreferences(isolated).showKeyboardOnOpen = true
                store = FeedCards(isolated.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
                store.recordLaunch(app.key)
                feed = FeedView(isolated, store, {}, {}, {})
                feed.layoutDirection = View.LAYOUT_DIRECTION_RTL
                activity.findViewById<FrameLayout>(android.R.id.content).addView(
                    feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                feed.submitApps(listOf(app), emptySet(), setOf(0L))
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { _ ->
                val search = feed.firstEditText()
                val bar = search.parent as View
                val header = bar.parent as View
                val overflow = requireNotNull(header.walk().firstOrNull { it.contentDescription == isolated.getString(R.string.feed_more) })
                assertTrue(search.text.isEmpty())
                assertEquals(isolated.getString(R.string.drawer_search_hint), search.hint.toString())
                val text = search.currentTextColor
                val hint = search.currentHintTextColor
                val icon = requireNotNull((bar as LinearLayout).getChildAt(0) as? android.widget.ImageView)
                val iconColor = requireNotNull(icon.imageTintList).defaultColor
                assertTrue(ColorUtils.calculateContrast(hint, 0xff2a3042.toInt()) >= 4.5)
                assertTrue(ColorUtils.calculateLuminance(iconColor) > ColorUtils.calculateLuminance(hint))
                assertTrue(ColorUtils.calculateLuminance(text) > ColorUtils.calculateLuminance(iconColor))
                assertTrue("The empty-query hint must be muted, not full text", hint != text)
                preferences.setMinimumTextContrast(StyleSurface.FEED_SEARCH, 70)
                val highContrastHint = search.currentHintTextColor
                assertTrue(ColorUtils.calculateContrast(highContrastHint, 0xff2a3042.toInt()) >= 7.0)
                assertTrue(ColorUtils.calculateLuminance(highContrastHint) > ColorUtils.calculateLuminance(hint))
                preferences.resetMinimumTextContrast(StyleSurface.FEED_SEARCH)
                assertEquals(hint, search.currentHintTextColor)
                fun pixels(dp: Int) = (dp * isolated.resources.displayMetrics.density + .5f).toInt()
                assertEquals(pixels(12), header.paddingTop)
                assertEquals(-pixels(10), (header.layoutParams as LinearLayout.LayoutParams).marginEnd)
                assertEquals(feed.width - 2 * pixels(18) + pixels(10), header.width)
                val suggestion = requireNotNull(feed.byText(app.label))
                val suggestionGrid = (suggestion.parent as View).parent as View
                assertEquals(pixels(17), (suggestionGrid.layoutParams as LinearLayout.LayoutParams).topMargin)
                assertEquals(View.LAYOUT_DIRECTION_RTL, feed.layoutDirection)
                val verticalPadding = (16 * isolated.resources.displayMetrics.density + .5f).toInt()
                assertTrue(search.height >= search.paint.fontMetricsInt.run { bottom - top } + verticalPadding)
                assertTrue(search.height >= (52 * isolated.resources.displayMetrics.density).toInt())
                for (radius in listOf(0, 25, 50)) {
                    preferences.feedSearchRadiusPercent = radius
                    assertEquals(bar.height * radius / 100f, (bar.background as GradientDrawable).cornerRadius, .01f)
                }
                assertEquals(0f, bar.elevation, .01f)
                preferences.feedSearchShadow = true
                assertTrue(bar.elevation > 0f)
                preferences.set(StyleSurface.FEED_SEARCH, StyleColorRole.ACCENT, 0xffe22853.toInt())
                assertEquals(text, search.currentTextColor)
                assertEquals(hint, search.currentHintTextColor)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val cursor = requireNotNull(search.textCursorDrawable)
                    val bitmap = android.graphics.Bitmap.createBitmap(20, 60, android.graphics.Bitmap.Config.ARGB_8888)
                    try {
                        cursor.setBounds(0, 0, bitmap.width, bitmap.height)
                        cursor.draw(android.graphics.Canvas(bitmap))
                        assertTrue((0 until bitmap.height).any { y ->
                            (0 until bitmap.width).any { x ->
                                val color = bitmap.getPixel(x, y)
                                Color.alpha(color) > 128 && Color.red(color) > 2 * Color.green(color) &&
                                    Color.blue(color) > Color.green(color)
                            }
                        })
                    } finally {
                        bitmap.recycle()
                    }
                }
                search.setText("unmatched fixture")
                assertTrue(search.requestFocus())
                search.setSelection(2, 7)
                preferences.feedSearchEnabled = false
                assertEquals(View.GONE, header.visibility)
                assertFalse(search.isShown)
                assertFalse(overflow.isShown)
                assertFalse(search.hasFocus())
                assertEquals("unmatched fixture", search.text.toString())
                assertEquals(2, search.selectionStart)
                assertEquals(7, search.selectionEnd)
                assertNotNull(feed.byText(isolated.getString(R.string.feed_settings)))
                val disabledSuggestion = requireNotNull(feed.byText(app.label))
                val disabledSuggestionGrid = (disabledSuggestion.parent as View).parent as View
                assertEquals(pixels(9), (disabledSuggestionGrid.layoutParams as LinearLayout.LayoutParams).topMargin)
                assertTrue(feed.walk().any { it is FeedMediaCard })
                assertTrue(feed.walk().any { it is FeedCalendarCard })
                feed.showKeyboardOnInitialOpen()
                assertFalse(search.hasFocus())

                val state = parcelCopy(feed.saveFeedState())
                val host = feed.parent as ViewGroup
                host.removeView(feed)
                val restored = FeedView(isolated, store, {}, {}, {})
                restored.layoutDirection = View.LAYOUT_DIRECTION_RTL
                restored.restoreFeedState(state)
                host.addView(restored, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                restored.submitApps(listOf(app), emptySet(), setOf(0L))
                val restoredSearch = restored.firstEditText()
                assertEquals(View.GONE, (restoredSearch.parent as View).parent.let { it as View }.visibility)
                restored.showKeyboardOnInitialOpen()
                assertFalse(restoredSearch.hasFocus())
                assertEquals("unmatched fixture", restoredSearch.text.toString())
                assertEquals(2, restoredSearch.selectionStart)
                assertEquals(7, restoredSearch.selectionEnd)
                assertNotNull(restored.byText(isolated.getString(R.string.feed_settings)))
                preferences.feedSearchEnabled = true
                assertEquals(View.VISIBLE, (restoredSearch.parent as View).parent.let { it as View }.visibility)
                assertTrue(restored.byText(isolated.getString(R.string.feed_settings)) == null)
                assertEquals("unmatched fixture", restoredSearch.text.toString())
                assertEquals(2, restoredSearch.selectionStart)
                assertEquals(7, restoredSearch.selectionEnd)
                assertFalse(restoredSearch.hasFocus())
                assertEquals(50, preferences.feedSearchRadiusPercent)
                assertTrue(preferences.feedSearchShadow)
                host.removeView(restored)
                preferences.feedSearchEnabled = false
                preferences.feedSearchRadiusPercent = 25
                host.addView(restored, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                assertEquals(View.GONE, (restoredSearch.parent as View).parent.let { it as View }.visibility)
                assertEquals("unmatched fixture", restoredSearch.text.toString())
                assertEquals(2, restoredSearch.selectionStart)
                assertEquals(7, restoredSearch.selectionEnd)
                val restoredBar = restoredSearch.parent as View
                val actualHeight = restoredBar.height.takeIf { it > 0 } ?: restoredBar.layoutParams.height
                assertEquals(actualHeight * .25f, (restoredBar.background as GradientDrawable).cornerRadius, .01f)
                host.removeView(restored)
            }
        } finally {
            scenario.close()
            names.forEach(target::deleteSharedPreferences)
            calendarDirectory.deleteRecursively()
        }
    }

    @Test
    fun feedColorsUpdateExistingViewsAndReattachWithoutChangingSearchOrDraft() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val prefix = "feed-colors-${UUID.randomUUID()}"
        val calendarDirectory = File(target.noBackupFilesDir, "$prefix-calendar")
        check(calendarDirectory.mkdirs())
        val names = mutableSetOf<String>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        lateinit var feed: FeedView
        lateinit var styles: SurfaceStylePreferences
        val app = LauncherApp(AppKey("fixture.feed.app", "Main", 0L), "Fixture app", badgedLabel = "Fixture app source")
        val work = LauncherApp(AppKey("fixture.feed.work", "Main", 12L), "Private work action")
        val launches = mutableListOf<AppKey>()
        val systemBars = mutableListOf<Boolean>()
        try {
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getNoBackupFilesDir(): File = calendarDirectory
                    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                        val fixture = "$prefix-$name"
                        names.add(fixture)
                        return target.getSharedPreferences(fixture, mode)
                    }
                }
                styles = SurfaceStylePreferences(isolated)
                styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, 0xff233650.toInt())
                styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, Color.WHITE)
                val store = FeedCards(isolated.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
                store.save(listOf(FeedCard("Planner", listOf(app.key, work.key))) +
                    (1..18).map { FeedCard("Extra $it", emptyList()) })
                feed = FeedView(isolated, store, { launches.add(it.key) }, {}, { systemBars.add(it) })
                activity.findViewById<FrameLayout>(android.R.id.content).addView(
                    feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                feed.submitApps(listOf(app, work), emptySet(), setOf(0L))
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                fun fill(view: View): Int {
                    val drawable = view.background
                    return when (drawable) {
                        is ColorDrawable -> drawable.color
                        is GradientDrawable -> requireNotNull(drawable.color).defaultColor
                        is RippleDrawable -> requireNotNull((drawable.getDrawable(0) as GradientDrawable).color).defaultColor
                        else -> error("Unexpected background $drawable")
                    }
                }
                val search = feed.firstEditText()
                val searchBar = search.parent as View
                val searchFill = fill(searchBar)
                val searchText = search.currentTextColor
                val title = requireNotNull(feed.byText("Planner"))
                val panel = title.parent.let { it as View }.parent as View
                val action = requireNotNull(feed.byText(app.label))
                val add = requireNotNull(feed.byText(activity.getString(R.string.feed_add_card)))
                val settings = requireNotNull(feed.byText(activity.getString(R.string.feed_settings)))
                val calendar = feed.walk().filterIsInstance<FeedCalendarCard>().single()
                val calendarTitle = requireNotNull(calendar.byText(activity.getString(R.string.feed_calendar_title)))
                val context = feed.context
                val expectedCanvas: Int
                val expectedCard: Int
                if (Build.VERSION.SDK_INT >= 31) {
                    expectedCanvas = context.resources.getColor(
                        android.R.color.system_accent2_900, context.theme,
                    )
                    expectedCard = context.resources.getColor(
                        android.R.color.system_neutral1_800, context.theme,
                    )
                } else {
                    val scheme = LauncherPalette.VESNA.darkScheme
                    expectedCanvas = scheme.surface.toArgb()
                    expectedCard = scheme.surfaceContainerHigh.toArgb()
                }
                val scroll = feed.walk().filterIsInstance<ScrollView>().single()
                scroll.scrollTo(0, 80)
                val scrollY = scroll.scrollY
                assertTrue(scrollY > 0)
                assertEquals(expectedCanvas, fill(feed))
                assertEquals(expectedCard, fill(panel))
                assertEquals(expectedCard, fill(calendar))
                assertTrue(ColorUtils.calculateContrast(title.currentTextColor, fill(panel)) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(add.currentTextColor, fill(add)) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(settings.currentTextColor, fill(settings)) >= 4.5)
                assertEquals(app.accessibilityLabel, action.contentDescription)
                assertEquals(null, feed.byText(work.label))

                val surface = 0xfffe4e7f.toInt()
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, surface)
                assertFalse(systemBars.last())
                assertEquals(surface, fill(feed))
                assertEquals(ColorUtils.blendARGB(surface, Color.BLACK, 0.175f), fill(panel))
                assertEquals(fill(panel), fill(calendar))
                assertEquals(Color.BLACK, title.currentTextColor)
                assertEquals(Color.BLACK, calendarTitle.currentTextColor)
                assertTrue(ColorUtils.calculateContrast(title.currentTextColor, fill(panel)) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(calendarTitle.currentTextColor, fill(calendar)) >= 4.5)
                assertSame(title, feed.byText("Planner"))
                assertSame(action, feed.byText(app.label))
                assertSame(calendar, feed.walk().filterIsInstance<FeedCalendarCard>().single())
                assertEquals(scrollY, scroll.scrollY)
                assertEquals(searchFill, fill(searchBar))
                assertEquals(searchText, search.currentTextColor)

                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, Color.BLACK)
                assertFalse(systemBars.last())
                styles.set(StyleSurface.FEED, StyleColorRole.TEXT, 0xff757575.toInt())
                val beforeTone = title.currentTextColor
                styles.setMinimumTextToneDifference(StyleSurface.FEED, 50)
                assertEquals(
                    styles.get(StyleSurface.FEED).readableText(0xff757575.toInt(), fill(panel)),
                    title.currentTextColor,
                )
                assertTrue(beforeTone != title.currentTextColor)
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, Color.WHITE)
                assertTrue(systemBars.last())
                styles.set(StyleSurface.FEED, StyleColorRole.TEXT, Color.BLACK)
                styles.setMinimumTextContrast(StyleSurface.FEED, 70)
                styles.setMinimumTextToneDifference(StyleSurface.FEED, 50)
                assertEquals(styles.get(StyleSurface.FEED).readableText(Color.BLACK, fill(panel)), title.currentTextColor)
                assertTrue(ColorUtils.calculateContrast(title.currentTextColor, fill(panel)) >= 7.0)
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, surface)
                val oldPill = fill(settings)
                styles.set(StyleSurface.FEED, StyleColorRole.ACCENT, 0xffff4081.toInt())
                styles.setMinimumAccentContrast(StyleSurface.FEED, 50)
                val accentStyle = styles.get(StyleSurface.FEED)
                assertEquals(
                    accentStyle.readableText(accentStyle.effectiveAccent(requireNotNull(accentStyle.accent), fill(add)), fill(add)),
                    add.currentTextColor,
                )
                assertTrue(oldPill != fill(settings))
                assertEquals(null, feed.byText(work.label))
                assertEquals(surface, fill(feed))
                assertEquals(searchFill, fill(searchBar))
                assertEquals(scrollY, scroll.scrollY)
                assertTrue(action.performClick())
                assertEquals(listOf(app.key), launches)

                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, null)
                assertEquals(expectedCanvas, fill(feed))
                assertEquals(expectedCard, fill(panel))
                assertEquals(expectedCard, fill(calendar))
                styles.set(StyleSurface.FEED, StyleColorRole.TEXT, null)
                styles.set(StyleSurface.FEED, StyleColorRole.ACCENT, null)
                styles.resetMinimumTextContrast(StyleSurface.FEED)
                styles.resetMinimumTextToneDifference(StyleSurface.FEED)
                styles.setMinimumAccentContrast(StyleSurface.FEED, 20)
                assertTrue(ColorUtils.calculateContrast(title.currentTextColor, fill(panel)) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(settings.currentTextColor, fill(settings)) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(add.currentTextColor, fill(add)) >= 4.5)

                styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, null)
                styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, null)
                feed.refreshSearchStyle()
                val defaultSearchFill = fill(searchBar)
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, surface)
                assertEquals(defaultSearchFill, fill(searchBar))
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, null)
                styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, 0xff233650.toInt())
                styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, Color.WHITE)
                feed.refreshSearchStyle()
                assertEquals(searchFill, fill(searchBar))
                assertTrue(search.requestFocus())
                search.setText("Planner")
                search.setSelection(1, 4)
                val searchedTitle = requireNotNull(feed.byText("Planner"))
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, surface)
                assertSame(searchedTitle, feed.byText("Planner"))
                assertTrue(search.hasFocus())
                assertEquals("Planner", search.text.toString())
                assertEquals(1, search.selectionStart)
                assertEquals(4, search.selectionEnd)
                assertEquals(searchFill, fill(searchBar))
                assertEquals(searchText, search.currentTextColor)

                val host = feed.parent as ViewGroup
                host.removeView(feed)
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, Color.BLUE)
                host.addView(feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                feed.submitApps(listOf(app, work), emptySet(), setOf(0L))
                assertEquals(Color.BLUE, fill(feed))
                assertEquals(searchFill, fill(searchBar))
                assertEquals("Planner", search.text.toString())

                search.setText("")
                assertTrue(requireNotNull(feed.byText(activity.getString(R.string.feed_add_card))).performClick())
                val draft = feed.firstEditText()
                draft.setText("Unfinished draft")
                assertTrue(draft.requestFocus())
                draft.setSelection(2, 7)
                val editorBackground = fill(feed)
                styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, surface)
                assertEquals(editorBackground, fill(feed))
                assertSame(draft, feed.firstEditText())
                assertEquals("Unfinished draft", draft.text.toString())
                assertEquals(2, draft.selectionStart)
                assertEquals(7, draft.selectionEnd)
                assertTrue(draft.hasFocus())
                assertTrue(feed.handleBack())
                assertEquals(surface, fill(feed))
                host.removeView(feed)
            }
        } finally {
            scenario.close()
            names.forEach { target.deleteSharedPreferences(it) }
            calendarDirectory.deleteRecursively()
        }
    }

    @Test
    fun feedSearchStyleRendersPersistentlyWithLargeTextInBothThemesAndRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val prefix = "feed-style-${UUID.randomUUID()}"
        val names = mutableSetOf<String>()
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        val app = LauncherApp(AppKey("fixture.feed.orchid", "Main", 0L), "Orchid fixture")
        try {
            for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                lateinit var feed: FeedView
                lateinit var styles: SurfaceStylePreferences
                scenario.onActivity { activity ->
                    val configuration = Configuration(activity.resources.configuration).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                        fontScale = 1.8f
                    }
                    val configured = activity.createConfigurationContext(configuration)
                    val isolated = object : ContextWrapper(configured) {
                        private var inflater: LayoutInflater? = null
                        override fun getResources() = configured.resources
                        override fun getSystemService(name: String): Any? =
                            if (name == Context.LAYOUT_INFLATER_SERVICE) {
                                inflater ?: LayoutInflater.from(activity).cloneInContext(this).also { inflater = it }
                            } else super.getSystemService(name)
                        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                            val fixture = "$prefix-$name"
                            names.add(fixture)
                            return target.getSharedPreferences(fixture, mode)
                        }
                    }
                    AppearancePreferences(isolated).palette = LauncherPalette.VESNA
                    styles = SurfaceStylePreferences(isolated)
                    if (night == Configuration.UI_MODE_NIGHT_NO) {
                        styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, Color.WHITE)
                        styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, Color.WHITE)
                        styles.setMinimumTextContrast(StyleSurface.FEED_SEARCH, 70)
                        styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, Color.RED)
                        styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, Color.BLUE)
                    }
                    val store = FeedCards(isolated.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
                    feed = FeedView(isolated, store, {}, {}, {}).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    feed.submitApps(listOf(app), emptySet(), setOf(0L))
                    val search = feed.firstEditText()
                    val bar = search.parent as LinearLayout
                    val searchFill = (bar.background as GradientDrawable).color!!.defaultColor
                    val calendar = feed.walk().filterIsInstance<FeedCalendarCard>().single()
                    val calendarTitle = requireNotNull(calendar.byText(isolated.getString(R.string.feed_calendar_title)))
                    val expectedCanvas = if (Build.VERSION.SDK_INT >= 31) {
                        isolated.resources.getColor(android.R.color.system_accent2_900, isolated.theme)
                    } else {
                        LauncherPalette.VESNA.darkScheme.surface.toArgb()
                    }
                    val expectedCard = if (Build.VERSION.SDK_INT >= 31) {
                        isolated.resources.getColor(android.R.color.system_neutral1_800, isolated.theme)
                    } else {
                        LauncherPalette.VESNA.darkScheme.surfaceContainerHigh.toArgb()
                    }
                    assertEquals(expectedCanvas, (feed.background as ColorDrawable).color)
                    assertEquals(expectedCard, (calendar.background as GradientDrawable).color!!.defaultColor)
                    val red = 0xfffe4e7f.toInt()
                    styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, red)
                    assertEquals(red, (feed.background as ColorDrawable).color)
                    val calendarFill = (calendar.background as GradientDrawable).color!!.defaultColor
                    assertEquals(ColorUtils.blendARGB(red, Color.BLACK, 0.175f), calendarFill)
                    assertEquals(Color.BLACK, calendarTitle.currentTextColor)
                    assertTrue(ColorUtils.calculateContrast(calendarTitle.currentTextColor, calendarFill) >= 4.5)
                    assertEquals(searchFill, (bar.background as GradientDrawable).color!!.defaultColor)
                    styles.set(StyleSurface.FEED, StyleColorRole.SURFACE, null)
                    assertTrue(search.requestFocus())
                    search.setText("Orchid")
                    search.setSelection(3)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val search = feed.firstEditText()
                    val bar = search.parent as LinearLayout
                    val fill = (bar.background as GradientDrawable).color!!.defaultColor
                    assertTrue(search.isShown && bar.isShown)
                    assertEquals(View.LAYOUT_DIRECTION_RTL, search.layoutDirection)
                    assertEquals(Color.WHITE, fill)
                    assertTrue(ColorUtils.calculateContrast(search.currentTextColor, fill) >= 7.0)
                    assertTrue(ColorUtils.calculateContrast(search.currentHintTextColor, fill) >= 7.0)
                    styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, Color.BLACK)
                    styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, 0xFF757575.toInt())
                    styles.setMinimumTextContrast(StyleSurface.FEED_SEARCH, 45)
                    styles.setMinimumTextToneDifference(StyleSurface.FEED_SEARCH, 50)
                    feed.refreshSearchStyle()
                    assertEquals(
                        styles.get(StyleSurface.FEED_SEARCH).readableText(0xFF757575.toInt(), Color.BLACK),
                        search.currentTextColor,
                    )
                    assertEquals(0xFF757575.toInt(), styles.get(StyleSurface.FEED_SEARCH).text)
                    styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, Color.WHITE)
                    styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, Color.WHITE)
                    styles.setMinimumTextContrast(StyleSurface.FEED_SEARCH, 70)
                    feed.refreshSearchStyle()
                    assertEquals("Orchid", search.text.toString())
                    assertEquals(3, search.selectionStart)
                    assertTrue(requireNotNull(feed.byText(app.label)).isShown)
                    assertTrue(search.height - search.paddingTop - search.paddingBottom >= search.paint.fontMetricsInt.run { bottom - top })
                    assertTrue(search.getGlobalVisibleRect(Rect()))
                    feed.refreshSearchStyle()
                    assertEquals("Orchid", search.text.toString())
                    assertEquals(3, search.selectionStart)
                    assertNotNull(feed.byText(app.label))
                    assertEquals(Color.RED, styles.get(StyleSurface.HOME_SEARCH).surface)
                    assertEquals(Color.BLUE, styles.get(StyleSurface.DRAWER_SEARCH).surface)
                    if (night == Configuration.UI_MODE_NIGHT_YES) {
                        styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, null)
                        styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, null)
                        styles.resetMinimumTextContrast(StyleSurface.FEED_SEARCH)
                        styles.resetMinimumTextToneDifference(StyleSurface.FEED_SEARCH)
                        feed.refreshSearchStyle()
                        assertEquals(0xFF242B3C.toInt(), (bar.background as GradientDrawable).color!!.defaultColor)
                        assertEquals("Orchid", search.text.toString())
                    }
                    (feed.parent as ViewGroup).removeView(feed)
                }
            }
        } finally {
            scenario.close()
            names.forEach { target.deleteSharedPreferences(it) }
        }
    }

    @Test
    fun providerCacheUsesCurrentFeedQueryAndMasksUnavailableProfiles() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val prefix = "feed-provider-${UUID.randomUUID()}"
        val names = mutableSetOf<String>()
        val handed = mutableListOf<Intent>()
        var resolutions = 0
        val provider = SearchProvider(
            R.string.drawer_search_action_web,
            android.content.ComponentName(instrumentation.context, SearchProviderTestActivity::class.java),
            false,
            ColorDrawable(Color.BLUE),
        )
        val cache = SearchProviderCache { resolutions++; listOf(provider) }
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        lateinit var feed: FeedView
        lateinit var microresults: LauncherSearchPreferences
        lateinit var drawerPreferences: DrawerPreferences
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return true
                SystemClock.sleep(25)
            } while (SystemClock.uptimeMillis() < deadline)
            return false
        }
        fun providerView(): View? {
            var found: View? = null
            scenario.onActivity {
                found = feed.walk().firstOrNull { view ->
                    view.isShown && view.contentDescription?.toString() == context.getString(R.string.drawer_search_action_web)
                }
            }
            return found
        }
        try {
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                        val fixture = "$prefix-$name"
                        names.add(fixture)
                        return context.getSharedPreferences(fixture, mode)
                    }
                    override fun startActivity(intent: Intent) { handed.add(Intent(intent)) }
                }
                drawerPreferences = DrawerPreferences(isolated).apply { externalSearchActions = true }
                microresults = LauncherSearchPreferences(isolated).apply { microresultsEnabled = true }
                feed = FeedView(isolated, FeedCards(isolated.getSharedPreferences("feed_cards", Context.MODE_PRIVATE)), {}, {}, {})
                feed.providerCache = cache
                activity.findViewById<FrameLayout>(android.R.id.content)
                    .addView(feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                feed.submitApps(emptyList(), emptySet(), setOf(serial))
            }
            assertTrue(until {
                var focused = false
                scenario.onActivity { focused = feed.hasWindowFocus() }
                focused
            })
            for ((query, result) in listOf(
                "70F" to "21°C\n70°F",
                "1/2 pounds in grams" to "226.8 ${context.getString(R.string.search_unit_gram)}\n0.5 ${context.getString(R.string.search_unit_pound)}",
            )) {
                scenario.onActivity { feed.firstEditText().setText(query) }
                assertTrue(until {
                    var shown = false
                    scenario.onActivity { shown = feed.byText(result) != null }
                    shown
                })
                assertTrue(until { providerView() != null })
                assertTrue(handed.isEmpty())
            }
            scenario.onActivity { feed.firstEditText().setText("alpha") }
            assertTrue(until { providerView() != null })
            val stale = requireNotNull(providerView())
            scenario.onActivity {
                feed.firstEditText().setText("a")
                feed.firstEditText().setText("beta")
                assertTrue(handed.isEmpty())
            }
            assertTrue(until { providerView() != null })
            val current = requireNotNull(providerView())
            assertEquals(1, resolutions)
            scenario.onActivity {
                stale.performClick()
                assertTrue(handed.isEmpty())
                current.performClick()
            }
            assertEquals(1, handed.size)
            assertEquals("beta", handed.single().getStringExtra(android.app.SearchManager.QUERY))
            scenario.onActivity {
                feed.submitApps(emptyList(), emptySet(), emptySet())
                current.performClick()
                assertEquals(1, handed.size)
            }
            assertTrue(until { providerView() == null })
            scenario.onActivity { feed.submitApps(emptyList(), emptySet(), setOf(serial)) }
            assertTrue(until { providerView() != null })
            assertEquals(2, resolutions)
            val beforeFocusChange = requireNotNull(providerView())
            scenario.onActivity {
                feed.onWindowFocusChanged(false)
                beforeFocusChange.performClick()
                assertEquals(1, handed.size)
                feed.onWindowFocusChanged(true)
            }
            assertTrue(until { providerView() != null })
            assertEquals(3, resolutions)
            val url = "https://example.org/a%2Fb?q=x%2By%26z"
            val urlLabel = context.getString(R.string.search_open_url, url)
            handed.clear()
            scenario.onActivity {
                drawerPreferences.externalSearchActions = false
                feed.firstEditText().setText(url)
            }
            fun urlResult(): View? {
                var result: View? = null
                scenario.onActivity {
                    result = feed.walk().firstOrNull { it.isShown && it.contentDescription?.toString() == urlLabel }
                }
                return result
            }
            assertTrue(until { urlResult() != null })
            scenario.onActivity {
                assertTrue(handed.isEmpty())
                assertEquals(url, feed.firstEditText().text.toString())
                assertEquals(null, feed.byText(context.getString(R.string.feed_no_results)))
                feed.firstEditText().onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)
                assertTrue(handed.isEmpty())
                assertTrue(requireNotNull(feed.walk().firstOrNull { it.isShown && it.contentDescription?.toString() == urlLabel }).performClick())
                assertEquals(1, handed.size)
                assertEquals(Intent.ACTION_VIEW, handed.single().action)
                assertTrue(handed.single().hasCategory(Intent.CATEGORY_BROWSABLE))
                assertEquals(null, handed.single().component)
                assertEquals(url, handed.single().data.toString())
                microresults.microresultsEnabled = false
                feed.firstEditText().setText("$url#changed")
                assertEquals(null, feed.walk().firstOrNull {
                    it.isShown && it.contentDescription?.toString() == context.getString(R.string.search_open_url, "$url#changed")
                })
                assertEquals(1, handed.size)
                handed.clear()
                microresults.microresultsEnabled = true
                val schemeless = "example.org/a%2Fb?q=x%2By"
                val destination = "https://$schemeless"
                feed.firstEditText().setText(schemeless)
                val direct = requireNotNull(feed.walk().firstOrNull {
                    it.isShown && it.contentDescription?.toString() == context.getString(R.string.search_open_url, destination)
                })
                assertEquals(schemeless, feed.firstEditText().text.toString())
                assertEquals(null, feed.byText(context.getString(R.string.feed_no_results)))
                assertTrue(handed.isEmpty())
                assertTrue(direct.performClick())
                assertEquals(1, handed.size)
                assertEquals(Intent.ACTION_VIEW, handed.single().action)
                assertTrue(handed.single().hasCategory(Intent.CATEGORY_BROWSABLE))
                assertEquals(null, handed.single().component)
                assertEquals(destination, handed.single().data.toString())
            }
        } finally {
            scenario.close()
            names.forEach { context.deleteSharedPreferences(it) }
        }
    }

    @Test
    fun editorStateParcelRoundTripKeepsLockedProfileDraftAndQuery() = withFeedStore { context, store ->
        val personal = LauncherApp(AppKey("test.personal", "Main", 0), "Personal")
        val work = LauncherApp(AppKey("test.work", "Main", 12), "Work")
        val workAction = LauncherApp(work.key.copy(shortcutId = "action"), "Work action")
        val featured = LauncherApp(work.key.copy(shortcutId = "featured"), "Work featured")
        val original = FeedCard("Trip", listOf(personal.key, workAction.key), featured.key)
        store.save(listOf(original))
        fun feed() = FeedView(context, store, {}, {}, {}, onResolveActions = { keys, result ->
            result(listOf(workAction, featured).filter { it.key in keys })
        })
        val before = feed()
        before.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
        before.firstEditText().setText("trip")
        before.showCardsManager()
        requireNotNull(before.byText(original.name)).performClick()
        val removePersonal = context.getString(R.string.feed_remove_action, personal.accessibilityLabel)
        requireNotNull(before.walk().firstOrNull { it.contentDescription == removePersonal }).performClick()
        before.firstEditText().setText("  Draft trip  ")

        val restored = feed()
        restored.restoreFeedState(parcelCopy(before.saveFeedState()))
        assertEquals(null, restored.byText(workAction.label))
        assertEquals(null, restored.byText(featured.label))
        assertEquals(null, restored.byText(context.getString(R.string.feed_unavailable_app, work.packageName)))
        restored.submitApps(listOf(personal, work), emptySet(), setOf(0L))
        assertEquals("  Draft trip  ", restored.firstEditText().text.toString())
        assertEquals(null, restored.byText(workAction.label))
        assertEquals(null, restored.byText(featured.label))
        assertEquals(null, restored.byText(context.getString(R.string.feed_unavailable_app, work.packageName)))
        assertTrue(requireNotNull(restored.byText(context.getString(R.string.feed_save))).performClick())
        assertEquals(listOf(FeedCard("Draft trip", listOf(workAction.key), featured.key)), store.load())
        assertNotNull(restored.byText(context.getString(R.string.feed_cards_manager)))
        assertTrue(restored.handleBack())
        assertEquals("trip", restored.firstEditText().text.toString())
        restored.submitApps(listOf(personal, work), emptySet(), setOf(0L, 12L))
        assertNotNull(restored.byText(workAction.label))
        assertNotNull(restored.byText(featured.label))
    }

    @Test
    fun feedManagerAndMediaScreensSurviveParcelRoundTrip() = withFeedStore { context, store ->
        val feed = FeedView(context, store, {}, {}, {})
        feed.firstEditText().setText("calendar")
        feed.firstEditText().setSelection(3)
        val restoredFeed = FeedView(context, store, {}, {}, {})
        restoredFeed.restoreFeedState(parcelCopy(feed.saveFeedState()))
        assertEquals("calendar", restoredFeed.firstEditText().text.toString())
        assertEquals(3, restoredFeed.firstEditText().selectionStart)
        assertTrue(restoredFeed.walk().any { it is FeedCalendarCard })

        feed.showCardsManager()
        val restoredManager = FeedView(context, store, {}, {}, {})
        restoredManager.restoreFeedState(parcelCopy(feed.saveFeedState()))
        assertNotNull(restoredManager.byText(context.getString(R.string.feed_cards_manager)))
        assertTrue(restoredManager.handleBack())
        assertEquals("calendar", restoredManager.firstEditText().text.toString())

        val mediaSettings = context.getString(R.string.feed_media_settings)
        requireNotNull(feed.walk().firstOrNull { it.contentDescription == mediaSettings }).performClick()
        val restoredMedia = FeedView(context, store, {}, {}, {})
        restoredMedia.restoreFeedState(parcelCopy(feed.saveFeedState()))
        assertNotNull(restoredMedia.byText(mediaSettings))
        assertTrue(restoredMedia.handleBack())
        assertNotNull(restoredMedia.byText(context.getString(R.string.feed_cards_manager)))
        assertTrue(restoredMedia.handleBack())
        assertEquals("calendar", restoredMedia.firstEditText().text.toString())
    }

    @Test
    fun delayedSaveCannotReplaceAnotherEditorOrDiscardLaterEdits() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.app", "Main", 0), "App")
        val first = FeedCard("First", listOf(app.key))
        val second = FeedCard("Second", listOf(app.key))
        store.save(listOf(first, second))
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val feed = FeedView(context, store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
        feed.submitApps(listOf(app), emptySet(), setOf(0L))
        feed.showCardsManager()
        requireNotNull(feed.byText(first.name)).performClick()
        feed.firstEditText().setText("First saved")
        requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
        assertTrue(feed.handleBack())
        requireNotNull(feed.byText(second.name)).performClick()
        feed.firstEditText().setText("Second draft")
        assertFalse(requireNotNull(feed.byText(context.getString(R.string.feed_save))).isEnabled)

        store.save(pending[0].first)
        pending[0].second(true)
        assertEquals("Second draft", feed.firstEditText().text.toString())
        assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_save))).isEnabled)
        requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
        feed.firstEditText().setText("Second newer draft")
        store.save(pending[1].first)
        pending[1].second(true)
        assertEquals("Second newer draft", feed.firstEditText().text.toString())
        assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_save))).isEnabled)
        requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
        store.save(pending[2].first)
        pending[2].second(true)
        assertEquals(listOf(first.copy(name = "First saved"), second.copy(name = "Second newer draft")), store.load())
        assertNotNull(feed.byText(context.getString(R.string.feed_cards_manager)))
    }

    @Test
    fun restoredBusyEditorRebasesBeforeUnlockAndKeepsBothCommits() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.busy", "Main"), "Busy app")
        val first = FeedCard("First", listOf(app.key))
        val second = FeedCard("Second", listOf(app.key))
        store.save(listOf(first, second))
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val old = FeedView(context, store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
        old.submitApps(listOf(app), emptySet(), setOf(0L))
        old.showCardsManager()
        requireNotNull(old.byText(first.name)).performClick()
        old.firstEditText().setText("First committed")
        requireNotNull(old.byText(context.getString(R.string.feed_save))).performClick()
        assertTrue(old.handleBack())
        requireNotNull(old.byText(second.name)).performClick()
        old.firstEditText().setText("Second restored draft")
        val state = parcelCopy(old.saveFeedState())

        val restored = FeedView(context, store, {}, {}, {})
        restored.setSaveInProgress(true)
        restored.restoreFeedState(state)
        restored.submitApps(listOf(app), emptySet(), setOf(0L))
        val save = requireNotNull(restored.byText(context.getString(R.string.feed_save)))
        assertFalse(save.isEnabled)
        store.save(pending.single().first)
        pending.single().second(true)
        restored.refreshSavedCards()
        assertEquals("Second restored draft", restored.firstEditText().text.toString())
        assertFalse(save.isEnabled)
        restored.setSaveInProgress(false)
        assertTrue(save.isEnabled)
        assertTrue(save.performClick())
        assertEquals(listOf(first.copy(name = "First committed"), second.copy(name = "Second restored draft")), store.load())
    }

    @Test
    fun staleFailedSaveLeavesTheReplacementEditorIntact() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.failure", "Main"), "App")
        val first = FeedCard("First", listOf(app.key))
        val second = FeedCard("Second", listOf(app.key))
        store.save(listOf(first, second))
        var completion: ((Boolean) -> Unit)? = null
        val feed = FeedView(context, store, {}, {}, {}, onSaveCards = { _, result -> completion = result })
        feed.submitApps(listOf(app), emptySet(), setOf(0L))
        feed.showCardsManager()
        requireNotNull(feed.byText(first.name)).performClick()
        feed.firstEditText().setText("Failed change")
        requireNotNull(feed.byText(context.getString(R.string.feed_save))).performClick()
        assertTrue(feed.handleBack())
        requireNotNull(feed.byText(second.name)).performClick()
        feed.firstEditText().setText("Keep this draft")
        requireNotNull(completion)(false)
        assertEquals("Keep this draft", feed.firstEditText().text.toString())
        assertTrue(requireNotNull(feed.byText(context.getString(R.string.feed_save))).isEnabled)
        assertEquals(listOf(first, second), store.load())
    }

    @Test
    fun commitDuringRecreationGapRebasesRestoredEditorWithoutDuplicateOrWrongCard() = withFeedStore { context, store ->
        val app = LauncherApp(AppKey("test.gap", "Main"), "App")
        val first = FeedCard("First", listOf(app.key))
        val second = FeedCard("Second", listOf(app.key))
        store.save(listOf(first, second))
        val pending = mutableListOf<Pair<List<FeedCard>, (Boolean) -> Unit>>()
        val old = FeedView(context, store, {}, {}, {}, onSaveCards = { cards, result -> pending += cards to result })
        old.submitApps(listOf(app), emptySet(), setOf(0L))
        old.showCardsManager()
        requireNotNull(old.byText(first.name)).performClick()
        old.firstEditText().setText("First committed")
        requireNotNull(old.byText(context.getString(R.string.feed_save))).performClick()
        old.firstEditText().setText("First later draft")
        val state = parcelCopy(old.saveFeedState())
        store.save(pending.single().first)

        val restored = FeedView(context, store, {}, {}, {})
        restored.restoreFeedState(state)
        restored.submitApps(listOf(app), emptySet(), setOf(0L))
        assertEquals("First later draft", restored.firstEditText().text.toString())
        assertTrue(requireNotNull(restored.byText(context.getString(R.string.feed_save))).performClick())
        assertEquals(listOf(first.copy(name = "First later draft"), second), store.load())
    }

    private fun parcelCopy(state: Bundle): Bundle {
        val parcel = Parcel.obtain()
        return try {
            state.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            Bundle.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    private fun withFeedStore(block: (Context, FeedCards) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "feed-test-${UUID.randomUUID()}"
        val store = FeedCards(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        var result: Result<Unit>? = null
        try {
            instrumentation.runOnMainSync { result = runCatching { block(context, store) } }
            result!!.getOrThrow()
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    private fun FeedView.firstEditText() = walk().filterIsInstance<EditText>().first()

    private fun View.byText(text: String) = walk().filterIsInstance<TextView>().firstOrNull { it.text.toString() == text }

    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        val group = this@walk as? ViewGroup ?: return@sequence
        for (index in 0 until group.childCount) yieldAll(group.getChildAt(index).walk())
    }
}
