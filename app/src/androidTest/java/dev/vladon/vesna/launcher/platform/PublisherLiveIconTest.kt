package dev.vladon.vesna.launcher.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.LocaleList
import android.os.Process
import android.os.UserHandle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.IconConfigurationRefresh
import dev.vladon.vesna.launcher.iconConfigurationRefresh
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.settings.FolderBackgroundShape
import dev.vladon.vesna.launcher.settings.FolderIconLayout
import dev.vladon.vesna.launcher.settings.IconShapeMode
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.ui.FolderPreviewDrawable
import dev.vladon.vesna.launcher.ui.RoundedSquareIcon
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.WorkspaceItem
import dev.vladon.vesna.launcher.workspace.WorkspaceResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
class PublisherLiveIconTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun calendarRollsOverLeapDayAndChangesWithTimezone() {
        var instant = utc(2024, Calendar.FEBRUARY, 28, 23, 59)
        var zone = TimeZone.getTimeZone("UTC")
        val icon = requireNotNull(createCalendarLiveIcon(
            context,
            loadDay = { ColorDrawable(when (it) { 28 -> Color.RED; 29 -> Color.BLUE; 1 -> Color.GREEN; else -> Color.BLACK }) },
            fallback = ColorDrawable(Color.BLACK),
            now = { Calendar.getInstance(zone).apply { timeInMillis = instant } },
        ))
        assertEquals(Color.RED, pixel(icon))
        instant = utc(2024, Calendar.FEBRUARY, 29, 0, 0)
        assertEquals(Color.BLUE, pixel(icon))
        instant = utc(2024, Calendar.FEBRUARY, 29, 23, 30)
        assertEquals(Color.BLUE, pixel(icon))
        zone = TimeZone.getTimeZone("GMT+02:00")
        assertEquals(Color.GREEN, pixel(icon))
        zone = TimeZone.getTimeZone("UTC")
        assertEquals(Color.BLUE, pixel(icon))
        instant = utc(2024, Calendar.MARCH, 1, 0, 0)
        assertEquals(Color.GREEN, pixel(icon))
    }

    @Test
    fun missingCurrentCalendarEntryUsesFallbackUntilAValidDayArrives() {
        var current = time(2024, Calendar.MARCH, 1, 23, 59)
        val icon = requireNotNull(createCalendarLiveIcon(
            context,
            loadDay = { day -> if (day == 2) ColorDrawable(Color.BLUE) else null },
            fallback = ColorDrawable(Color.BLACK),
            now = { current },
        ))
        val clone = requireNotNull(icon.constantState).newDrawable().mutate()
        assertEquals(Color.BLACK, pixel(icon))
        assertEquals(Color.BLACK, pixel(clone))
        current = time(2024, Calendar.MARCH, 2, 0, 0)
        assertEquals(Color.BLUE, pixel(icon))
        assertEquals(Color.BLUE, pixel(clone))
        current = time(2024, Calendar.MARCH, 3, 0, 0)
        assertEquals(Color.BLACK, pixel(icon))
        assertEquals(Color.BLACK, pixel(clone))
    }

    @Test
    fun calendarMetadataUsesOneBasedDaysAndMissingEntriesFallBack() {
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val resources = testContext.resources
        val arrayId = resources.getIdentifier("publisher_calendar_fixture", "array", testContext.packageName)
        assertTrue(arrayId != 0)
        val source = requireNotNull(calendarSource(resources, arrayId, resources.displayMetrics.densityDpi))
        assertEquals(resources.getColor(android.R.color.holo_red_dark, null), pixel(requireNotNull(source(1))))
        assertEquals(resources.getColor(android.R.color.holo_blue_dark, null), pixel(requireNotNull(source(2))))
        assertEquals(resources.getColor(android.R.color.holo_green_dark, null), pixel(requireNotNull(source(3))))
        assertNull(source(0))
        assertNull(source(4))
        var current = time(2024, Calendar.MARCH, 1, 8, 0)
        val icon = requireNotNull(createCalendarLiveIcon(context, source, ColorDrawable(Color.BLACK), now = { current }))
        assertEquals(resources.getColor(android.R.color.holo_red_dark, null), pixel(icon))
        current = time(2024, Calendar.MARCH, 4, 8, 0)
        assertEquals(Color.BLACK, pixel(icon))
        current = time(2024, Calendar.MARCH, 2, 8, 0)
        assertEquals(resources.getColor(android.R.color.holo_blue_dark, null), pixel(icon))
        val malformedArrayId = resources.getIdentifier("publisher_calendar_malformed", "array", testContext.packageName)
        assertTrue(malformedArrayId != 0)
        val malformedSource = calendarSource(resources, malformedArrayId, resources.displayMetrics.densityDpi)
        assertTrue(
            malformedSource == null || createCalendarLiveIcon(
                context, malformedSource, ColorDrawable(Color.BLACK),
                now = { time(2024, Calendar.MARCH, 1, 8, 0) }
            ) == null
        )
        assertNull(calendarSource(resources, android.R.color.holo_red_dark, resources.displayMetrics.densityDpi))
    }

    @Test
    fun clockHandsFollowPublisherLevelsAndAdvanceOnDraw() {
        val layers = LayerDrawable(arrayOf(ColorDrawable(), ColorDrawable(), ColorDrawable()))
        val metadata = Bundle().apply {
            putInt("com.android.launcher3.HOUR_LAYER_INDEX", 0)
            putInt("com.android.launcher3.MINUTE_LAYER_INDEX", 1)
            putInt("com.android.launcher3.SECOND_LAYER_INDEX", 2)
            putInt("com.android.launcher3.DEFAULT_HOUR", 10)
            putInt("com.android.launcher3.DEFAULT_MINUTE", 10)
        }
        val levels = requireNotNull(ClockIconLevels.from(metadata, 3))
        levels.apply(layers, time(2024, Calendar.MARCH, 1, 11, 58))
        assertEquals(118, layers.getDrawable(0).level)
        assertEquals(708, layers.getDrawable(1).level)
        levels.apply(layers, time(2024, Calendar.MARCH, 2, 0, 0))
        assertEquals(120, layers.getDrawable(0).level)
        assertEquals(50, layers.getDrawable(1).level)
        val twelve = requireNotNull(ClockIconLevels.from(Bundle().apply {
            putInt("com.android.launcher3.HOUR_LAYER_INDEX", 0)
            putInt("com.android.launcher3.DEFAULT_HOUR", 12)
        }, 3))
        twelve.apply(layers, time(2024, Calendar.MARCH, 2, 0, 0))
        assertEquals(0, layers.getDrawable(0).level)

        var current = time(2024, Calendar.MARCH, 1, 1, 15)
        val artwork = AdaptiveIconDrawable(ColorDrawable(Color.BLACK), LayerDrawable(arrayOf(LevelColorDrawable(), ColorDrawable(Color.MAGENTA))))
        val hourOnly = Bundle().apply {
            putInt("com.android.launcher3.HOUR_LAYER_INDEX", 0)
            putInt("com.android.launcher3.SECOND_LAYER_INDEX", 1)
        }
        val live = requireNotNull(createClockLiveIcon(context, artwork, hourOnly, now = { current }))
        val clone = requireNotNull(live.constantState).newDrawable().mutate()
        assertEquals(Color.MAGENTA, pixel(artwork))
        val shaped = RoundedSquareIcon(requireNotNull(live.constantState).newDrawable().mutate() as AdaptiveIconDrawable, IconShapeMode.ROUND)
        assertEquals(Color.rgb(1, 15, 0), pixel(live))
        assertEquals(Color.rgb(1, 15, 0), pixel(clone))
        assertEquals(Color.rgb(1, 15, 0), pixel(shaped))
        current = time(2024, Calendar.MARCH, 1, 2, 16)
        assertEquals(Color.rgb(2, 16, 0), pixel(live))
        assertEquals(Color.rgb(2, 16, 0), pixel(clone))
        assertEquals(Color.rgb(2, 16, 0), pixel(shaped))
    }

    @Test
    fun clonesAreIndependentAndShapesKeepTheirBadge() {
        var current = time(2024, Calendar.MARCH, 1, 8, 0)
        val live = requireNotNull(createCalendarLiveIcon(
            context,
            loadDay = { day -> AdaptiveIconDrawable(ColorDrawable(if (day == 1) Color.RED else Color.BLUE), ColorDrawable(Color.TRANSPARENT)) },
            fallback = ColorDrawable(Color.BLACK),
            badge = CornerBadgeState,
            now = { current },
        ))
        val first = requireNotNull(live.constantState).newDrawable().mutate()
        val second = requireNotNull(live.constantState).newDrawable().mutate()
        assertNotSame(first, second)
        first.alpha = 0
        assertEquals(Color.TRANSPARENT, pixel(first))
        assertEquals(Color.RED, pixel(second))
        val maskBounds = RectF()
        (second as AdaptiveIconDrawable).iconMask.computeBounds(maskBounds, true)
        assertTrue(maskBounds.width() > 32f && maskBounds.width() <= 64f)

        val shaped = RoundedSquareIcon(second as AdaptiveIconDrawable, IconShapeMode.ROUND)
        assertEquals(Color.RED, pixel(shaped, 32, 32))
        assertEquals(Color.MAGENTA, pixel(shaped, 60, 60))
        current = time(2024, Calendar.MARCH, 2, 8, 0)
        assertEquals(Color.BLUE, pixel(shaped, 32, 32))
        assertEquals(Color.MAGENTA, pixel(shaped, 60, 60))
        shaped.alpha = 0
        assertEquals(Color.TRANSPARENT, pixel(shaped, 32, 32))
        assertEquals(Color.TRANSPARENT, pixel(shaped, 60, 60))
        shaped.alpha = 255
        assertEquals(Color.BLUE, pixel(shaped, 32, 32))
    }

    @Test
    fun folderPreviewRetainsLiveChildrenAndForwardsInvalidation() {
        var current = time(2024, Calendar.MARCH, 1, 8, 0)
        val loaded = mutableListOf<Drawable>()
        val live = requireNotNull(createCalendarLiveIcon(
            context,
            loadDay = { day -> ColorDrawable(if (day == 1) Color.RED else Color.BLUE).also { loaded.add(it) } },
            fallback = ColorDrawable(Color.BLACK),
            now = { current },
        ))
        val app = LauncherApp(AppKey("fixture.calendar", "Main"), "Calendar", live)
        val preview = FolderPreviewDrawable(context.resources, listOf(FolderPin(1, app)))
        val callback = object : Drawable.Callback {
            var invalidations = 0
            override fun invalidateDrawable(who: Drawable) { invalidations++ }
            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = Unit
            override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit
        }
        preview.callback = callback
        preview.applyPreferences(context, FolderIconLayout.GRID_2, FolderBackgroundShape.ROUND, Color.TRANSPARENT)
        assertEquals(Color.RED, pixel(preview))
        callback.invalidations = 0
        loaded.last().invalidateSelf()
        assertTrue("A nested icon must invalidate its folder thumbnail", callback.invalidations > 0)
        current = time(2024, Calendar.MARCH, 2, 8, 0)
        assertEquals(Color.BLUE, pixel(preview))
    }

    @Test
    fun folderHidesPreviouslyDisplayedChildrenOutsideItsLayout() {
        val loaded = Array(5) { mutableListOf<Drawable>() }
        val members = (0 until 5).map { index ->
            val icon = requireNotNull(createCalendarLiveIcon(
                context,
                loadDay = { ColorDrawable(Color.RED).also { loaded[index].add(it) } },
                fallback = ColorDrawable(Color.BLACK),
                now = { time(2024, Calendar.MARCH, 1, 8, 0) },
            ))
            FolderPin(index.toLong(), LauncherApp(AppKey("fixture.calendar$index", "Main"), "Calendar", icon))
        }
        val preview = FolderPreviewDrawable(context.resources, members)
        preview.applyPreferences(context, FolderIconLayout.GRID_3, FolderBackgroundShape.ROUND, Color.TRANSPARENT)
        pixel(preview)
        val fifth = loaded[4].last().callback as PublisherLiveIcon
        assertTrue(fifth.isVisible)
        preview.applyPreferences(context, FolderIconLayout.GRID_2, FolderBackgroundShape.ROUND, Color.TRANSPARENT)
        assertFalse(fifth.isVisible)
    }

    @Test
    fun visibleChooserAndFolderInvalidateOnTimeChangesButHiddenViewsDoNot() {
        var current = time(2024, Calendar.MARCH, 1, 8, 0)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var chooser: CountingImageView
            lateinit var folder: CountingImageView
            scenario.onActivity { activity ->
                val live = requireNotNull(createCalendarLiveIcon(
                    activity,
                    loadDay = { ColorDrawable(if (it == 1) Color.RED else Color.BLUE) },
                    fallback = ColorDrawable(Color.BLACK),
                    now = { current },
                ))
                chooser = CountingImageView(activity).apply {
                    setImageDrawable(requireNotNull(live.constantState).newDrawable().mutate())
                }
                val app = LauncherApp(AppKey("fixture.calendar", "Main"), "Calendar", live)
                val preview = FolderPreviewDrawable(activity.resources, listOf(FolderPin(1, app))).apply {
                    applyPreferences(activity, FolderIconLayout.GRID_2, FolderBackgroundShape.ROUND, Color.TRANSPARENT)
                }
                folder = CountingImageView(activity).apply { setImageDrawable(preview) }
                activity.setContentView(LinearLayout(activity).apply {
                    addView(chooser, LinearLayout.LayoutParams(64, 64))
                    addView(folder, LinearLayout.LayoutParams(64, 64))
                })
            }
            scenario.onActivity {
                assertTrue(chooser.isAttachedToWindow)
                assertEquals(Color.RED, pixel(chooser.drawable))
                assertEquals(Color.RED, pixel(folder.drawable))
                chooser.invalidations = 0
                folder.invalidations = 0
                current = time(2024, Calendar.MARCH, 2, 8, 0)
                LiveIconTicker.refresh()
                assertTrue(chooser.invalidations > 0)
                assertTrue(folder.invalidations > 0)
                assertEquals(Color.BLUE, pixel(chooser.drawable))
                assertEquals(Color.BLUE, pixel(folder.drawable))
                chooser.visibility = View.INVISIBLE
                folder.visibility = View.INVISIBLE
                chooser.invalidations = 0
                folder.invalidations = 0
                LiveIconTicker.refresh()
                assertEquals(0, chooser.invalidations)
                assertEquals(0, folder.invalidations)
            }
        }
    }

    @Test
    fun profileMetadataAndArtworkPrecedenceDoNotLeakOrReplaceOverrides() {
        val dynamic = requireNotNull(createCalendarLiveIcon(context, { ColorDrawable(Color.RED) }, ColorDrawable(Color.BLACK)))
        val pack = ColorDrawable(Color.BLUE)
        val fallback = ColorDrawable(Color.YELLOW)
        assertSame(pack, chooseAppArtwork(pack, { dynamic }, { fallback }))
        assertSame(dynamic, chooseAppArtwork(null, { dynamic }, { fallback }))
        assertSame(fallback, chooseAppArtwork(null, { null }, { fallback }))
        val key = AppKey("fixture.calendar", "Main")
        val app = LauncherApp(key, "Calendar", dynamic)
        val encoded = PinIconOverride.BuiltIn("clock").encode()
        val items = listOf(
            WorkspaceItem(1, key, Container.WORKSPACE, 0, iconOverride = encoded),
            WorkspaceItem(2, key, Container.WORKSPACE, 1),
        )
        val override = ColorDrawable(Color.GREEN)
        val cells = WorkspaceResolver.workspaceLayout(items, mapOf(key to app), emptyList(), artwork = mapOf(1L to override)).cells
        assertSame(override, (cells.getValue(0) as CellContent.App).app.icon)
        assertSame(dynamic, (cells.getValue(1) as CellContent.App).app.icon)
    }

    @Test
    fun identicalPublisherArtifactsShareOnlyMetadataAndUseWorkResourcesAndBadge() {
        val target = publisherApplication()
        val personal = publisherActivity(ApplicationInfo(target), calendarId = fixtureCalendarId())
        var current = time(2024, Calendar.MARCH, 1, 8, 0)
        var resourceLookups = 0
        val testResources = InstrumentationRegistry.getInstrumentation().context.resources
        val icon = requireNotNull(testPublisherIcon(
            target,
            listed = ListedPublisherActivity(publisherComponent, workUser, target, publisherActivity(target, calendarId = fixtureCalendarId()).apply { metaData = null }),
            ownActivity = { personal },
            resourcesFor = {
                assertSame(target, it)
                resourceLookups++
                testResources
            },
            now = { current },
        ))
        assertEquals(1, resourceLookups)
        assertEquals(testResources.getColor(android.R.color.holo_red_dark, null), pixel(icon))
        assertEquals(Color.MAGENTA, pixel(icon, 60, 60))
        current = time(2024, Calendar.MARCH, 2, 8, 0)
        assertEquals(testResources.getColor(android.R.color.holo_blue_dark, null), pixel(icon))
        assertEquals(Color.MAGENTA, pixel(icon, 60, 60))
    }

    @Test
    fun identicalUnsplitArtifactsCanShareCalendarMetadata() {
        val target = publisherApplication().apply {
            splitNames = null
            splitSourceDirs = null
            splitPublicSourceDirs = null
        }
        val personal = publisherActivity(ApplicationInfo(target), calendarId = fixtureCalendarId())
        val icon = requireNotNull(testPublisherIcon(target, ownActivity = { personal }))
        val resources = InstrumentationRegistry.getInstrumentation().context.resources
        assertEquals(resources.getColor(android.R.color.holo_red_dark, null), pixel(icon))
        assertEquals(Color.MAGENTA, pixel(icon, 60, 60))
    }

    @Test
    fun mismatchedOrIncompletePublisherIdentityNeverBorrowsMetadata() {
        val target = publisherApplication()
        val id = fixtureCalendarId()
        val differentPackage = ComponentName("other.package", publisherComponent.className)
        val differentComponent = ComponentName(publisherComponent.packageName, "fixture.calendar.Other")
        val candidates = listOf(
            publisherActivity(ApplicationInfo(target), component = differentPackage, calendarId = id),
            publisherActivity(ApplicationInfo(target), component = differentComponent, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { packageName = "other.package" }, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { sourceDir = "/different/base.apk" }, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { publicSourceDir = "/different/public.apk" }, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { splitNames = arrayOf("other") }, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { splitSourceDirs = arrayOf("/different/split.apk") }, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { splitPublicSourceDirs = arrayOf("/different/split-public.apk") }, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { sourceDir = null }, calendarId = id),
            publisherActivity(ApplicationInfo(target).apply { splitNames = null }, calendarId = id),
            publisherActivity(null, calendarId = id),
        )
        candidates.forEachIndexed { index, personal ->
            assertNull("candidate $index must not borrow personal metadata", testPublisherIcon(target, ownActivity = { personal }))
        }
        val personal = publisherActivity(ApplicationInfo(target), calendarId = id)
        assertNull(testPublisherIcon(target, listed = ListedPublisherActivity(
            differentComponent, workUser, target, null,
        ), ownActivity = { personal }))
        assertNull(testPublisherIcon(target, listed = ListedPublisherActivity(
            publisherComponent, Process.myUserHandle(), target, null,
        ), ownActivity = { personal }))
        assertNull(testPublisherIcon(target, listed = ListedPublisherActivity(
            publisherComponent, workUser, ApplicationInfo(target).apply { sourceDir = "/old/base.apk" }, null,
        ), ownActivity = { personal }))
        val wrongTarget = ApplicationInfo(target).apply { packageName = "other.package" }
        assertNull(testPublisherIcon(wrongTarget, ownActivity = { personal }))
        assertNull(testPublisherIcon(target, listed = ListedPublisherActivity(
            publisherComponent, workUser, target,
            publisherActivity(ApplicationInfo(target).apply { publicSourceDir = "/replacement/base.apk" }, calendarId = id),
        ), ownActivity = { personal }))
        assertNull(testPublisherIcon(target, listed = ListedPublisherActivity(
            publisherComponent, workUser, null, null,
        ), ownActivity = { personal }))
        assertNull(testPublisherIcon(target, ownActivity = { personal }, targetApplication = { null }))
        assertNull(testPublisherIcon(target, listed = null, ownActivity = { personal }))
    }

    @Test
    fun unavailableProfilesOrPersonalAppNeverSupplyBorrowedMetadata() {
        val target = publisherApplication()
        val id = fixtureCalendarId()
        var lookups = 0
        val personal = publisherActivity(ApplicationInfo(target), calendarId = id)
        assertNull(testPublisherIcon(target, ownActivity = { lookups++; personal }, profileAvailable = { it != workUser }))
        assertEquals(0, lookups)
        assertNull(testPublisherIcon(target, ownActivity = { lookups++; personal }, profileAvailable = { it == workUser }))
        assertEquals(0, lookups)
        assertNull(testPublisherIcon(target, ownActivity = { null }))
        assertNull(testPublisherIcon(target, ownActivity = { publisherActivity(ApplicationInfo(target).apply { enabled = false }, calendarId = id) }))
        assertNull(testPublisherIcon(target, ownActivity = { publisherActivity(ApplicationInfo(target), calendarId = id).apply { enabled = false } }))
        assertNull(testPublisherIcon(target, ownActivity = {
            publisherActivity(ApplicationInfo(target).apply { flags = flags or ApplicationInfo.FLAG_SUSPENDED }, calendarId = id)
        }))
        assertNull(testPublisherIcon(target, ownActivity = { personal }, profileBadge = { null }))
        var workChecks = 0
        assertNull(testPublisherIcon(target, ownActivity = { personal }, profileAvailable = {
            it != workUser || ++workChecks == 1
        }))
        var personalChecks = 0
        assertNull(testPublisherIcon(target, ownActivity = { personal }, profileAvailable = {
            it == workUser || ++personalChecks == 1
        }))
    }

    @Test
    fun workMetadataWinsAndPersonalProfileStillUsesItsOwnMetadata() {
        val target = publisherApplication()
        val workActivity = publisherActivity(target, calendarId = fixtureCalendarId())
        var personalLookups = 0
        val listed = ListedPublisherActivity(publisherComponent, workUser, target, workActivity)
        val workIcon = requireNotNull(testPublisherIcon(target, listed = listed, ownActivity = {
            personalLookups++
            null
        }))
        assertEquals(0, personalLookups)
        val testResources = InstrumentationRegistry.getInstrumentation().context.resources
        assertEquals(testResources.getColor(android.R.color.holo_red_dark, null), pixel(workIcon))
        assertEquals(Color.MAGENTA, pixel(workIcon, 60, 60))

        val personalIcon = requireNotNull(publisherLiveIconForActivity(
            context = context,
            component = publisherComponent,
            user = Process.myUserHandle(),
            density = testResources.displayMetrics.densityDpi,
            listed = null,
            ownActivity = { workActivity },
            profileApplication = { fail("personal icons do not request profile applications"); null },
            profileAvailable = { false },
            resourcesFor = { assertSame(target, it); testResources },
            profileBadge = { fail("personal icons are not badged"); null },
            fallback = { ColorDrawable(Color.BLACK) },
            now = { time(2024, Calendar.MARCH, 1, 8, 0) },
        ))
        assertEquals(testResources.getColor(android.R.color.holo_red_dark, null), pixel(personalIcon))
    }

    @Test
    fun staleSnapshotsAndMissingTargetResourcesFallBackWithoutHidingErrors() {
        val target = publisherApplication()
        val personal = publisherActivity(ApplicationInfo(target), calendarId = fixtureCalendarId())
        var targetReads = 0
        assertNull(testPublisherIcon(target, ownActivity = { personal }, targetApplication = {
            if (++targetReads == 1) target else ApplicationInfo(target).apply { sourceDir = "/replacement/base.apk" }
        }))
        var ownReads = 0
        assertNull(testPublisherIcon(target, ownActivity = {
            if (++ownReads == 1) personal else publisherActivity(
                ApplicationInfo(target).apply { splitSourceDirs = arrayOf("/replacement/split.apk") },
                calendarId = fixtureCalendarId(),
            )
        }))
        var metadataReads = 0
        assertNull(testPublisherIcon(target, ownActivity = {
            if (++metadataReads == 1) personal else publisherActivity(ApplicationInfo(target), calendarId = fixtureCalendarId() + 1)
        }))
        var removedReads = 0
        assertNull(testPublisherIcon(target, ownActivity = { personal }, targetApplication = {
            if (++removedReads == 1) target else null
        }))
        val missing = publisherActivity(ApplicationInfo(target), calendarId = Int.MAX_VALUE)
        assertNull(testPublisherIcon(target, ownActivity = { missing }))
        assertNull(testPublisherIcon(target, ownActivity = { personal }, resourcesFor = {
            throw PackageManager.NameNotFoundException("removed")
        }))
        val error = IllegalStateException("unexpected programming error")
        try {
            testPublisherIcon(target, ownActivity = { personal }, resourcesFor = { throw error })
            fail("unexpected errors must propagate")
        } catch (caught: IllegalStateException) {
            assertSame(error, caught)
        }
    }

    @Test
    fun workOnlyClockUsesWorkMetadataAndPackArtworkStillWins() {
        val target = publisherApplication().apply {
            metaData = Bundle().apply {
                putInt("com.android.launcher3.LEVEL_PER_TICK_ICON_ROUND", CLOCK_FIXTURE_ID)
                putInt("com.android.launcher3.HOUR_LAYER_INDEX", 0)
            }
        }
        val clock = AdaptiveIconDrawable(
            ColorDrawable(Color.BLACK),
            LayerDrawable(arrayOf(LevelColorDrawable())),
        )
        val testResources = InstrumentationRegistry.getInstrumentation().context.resources
        val clockResources = ClockFixtureResources(testResources, clock)
        var current = time(2024, Calendar.MARCH, 1, 1, 15)
        val icon = requireNotNull(testPublisherIcon(target, ownActivity = { null }, resourcesFor = {
            assertSame(target, it)
            clockResources
        }, now = { current }))
        assertEquals(Color.rgb(1, 15, 0), pixel(icon))
        assertEquals(Color.MAGENTA, pixel(icon, 60, 60))
        current = time(2024, Calendar.MARCH, 1, 2, 16)
        assertEquals(Color.rgb(2, 16, 0), pixel(icon))
        assertEquals(Color.MAGENTA, pixel(icon, 60, 60))

        val calendar = publisherActivity(ApplicationInfo(target), calendarId = fixtureCalendarId())
        val clockRequestsBeforeCalendar = clockResources.clockRequests
        val both = requireNotNull(testPublisherIcon(target, ownActivity = { calendar }, resourcesFor = { clockResources }))
        assertEquals(testResources.getColor(android.R.color.holo_red_dark, null), pixel(both))
        assertEquals(clockRequestsBeforeCalendar, clockResources.clockRequests)

        val pack = ColorDrawable(Color.BLUE)
        var attempted = false
        assertSame(pack, chooseAppArtwork(pack, { attempted = true; testPublisherIcon(target, resourcesFor = { clockResources }) }, { ColorDrawable(Color.YELLOW) }))
        assertFalse(attempted)
    }

    @Test
    fun configurationRefreshesArtworkOnceOnlyWhenResourcesChange() {
        val previous = Configuration(context.resources.configuration)
        assertEquals(IconConfigurationRefresh.NONE, iconConfigurationRefresh(previous, Configuration(previous)))
        val density = Configuration(previous).apply { densityDpi = previous.densityDpi + 1 }
        assertEquals(IconConfigurationRefresh.ARTWORK, iconConfigurationRefresh(previous, density))
        val language = if (previous.locales[0]?.language == "en") "fr" else "en"
        val both = Configuration(density).apply { setLocales(LocaleList(Locale.forLanguageTag(language))) }
        assertEquals(IconConfigurationRefresh.LOCALIZED, iconConfigurationRefresh(previous, both))
    }

    @Test
    fun malformedMetadataUsesOrdinaryArtwork() {
        assertNull(createCalendarLiveIcon(context, { null }, ColorDrawable(Color.BLACK)))
        val adaptive = AdaptiveIconDrawable(ColorDrawable(Color.BLACK), LayerDrawable(arrayOf(ColorDrawable())))
        assertNull(createClockLiveIcon(context, adaptive, null))
        assertNull(createClockLiveIcon(context, ColorDrawable(Color.RED), Bundle().apply {
            putInt("com.android.launcher3.HOUR_LAYER_INDEX", 0)
        }))
        assertNull(createClockLiveIcon(context, adaptive, Bundle().apply {
            putInt("com.android.launcher3.HOUR_LAYER_INDEX", 5)
        }))
        assertNull(createClockLiveIcon(context, adaptive, Bundle().apply {
            putInt("com.android.launcher3.HOUR_LAYER_INDEX", 0)
            putInt("com.android.launcher3.DEFAULT_HOUR", 99)
        }))
        assertNull(createClockLiveIcon(context, adaptive, Bundle().apply {
            putInt("com.android.launcher3.HOUR_LAYER_INDEX", 0)
            putString("com.android.launcher3.DEFAULT_HOUR", "bad")
        }))
        val fallback = ColorDrawable(Color.YELLOW)
        assertSame(fallback, chooseAppArtwork(null, { null }, { fallback }))
    }

    private val publisherComponent: ComponentName
        get() = ComponentName("fixture.calendar", "fixture.calendar.Main")

    private val workUser: UserHandle
        get() = sequenceOf(1_000_123, 2_000_123).map(UserHandle::getUserHandleForUid)
            .first { it != Process.myUserHandle() }

    private fun fixtureCalendarId(): Int {
        val testContext = InstrumentationRegistry.getInstrumentation().context
        return testContext.resources.getIdentifier("publisher_calendar_fixture", "array", testContext.packageName).also {
            assertTrue(it != 0)
        }
    }

    private fun publisherApplication(): ApplicationInfo = ApplicationInfo().apply {
        packageName = publisherComponent.packageName
        sourceDir = "/fixtures/base.apk"
        publicSourceDir = "/fixtures/base-public.apk"
        splitNames = arrayOf("feature")
        splitSourceDirs = arrayOf("/fixtures/feature.apk")
        splitPublicSourceDirs = arrayOf("/fixtures/feature-public.apk")
        enabled = true
    }

    private fun publisherActivity(
        application: ApplicationInfo?,
        component: ComponentName = publisherComponent,
        calendarId: Int,
    ): ActivityInfo = ActivityInfo().apply {
        packageName = component.packageName
        name = component.className
        applicationInfo = application
        enabled = true
        metaData = Bundle().apply { putInt("${publisherComponent.packageName}.dynamic_icons", calendarId) }
    }

    private fun testPublisherIcon(
        application: ApplicationInfo,
        listed: ListedPublisherActivity? = ListedPublisherActivity(publisherComponent, workUser, application, null),
        ownActivity: () -> ActivityInfo? = { null },
        targetApplication: () -> ApplicationInfo? = { application },
        profileAvailable: (UserHandle) -> Boolean = { true },
        resourcesFor: (ApplicationInfo) -> Resources = { InstrumentationRegistry.getInstrumentation().context.resources },
        profileBadge: () -> Drawable.ConstantState? = { CornerBadgeState },
        now: () -> Calendar = { time(2024, Calendar.MARCH, 1, 8, 0) },
    ): PublisherLiveIcon? = publisherLiveIconForActivity(
        context = context,
        component = publisherComponent,
        user = workUser,
        density = context.resources.displayMetrics.densityDpi,
        listed = listed,
        ownActivity = ownActivity,
        profileApplication = targetApplication,
        profileAvailable = profileAvailable,
        resourcesFor = resourcesFor,
        profileBadge = profileBadge,
        fallback = { ColorDrawable(Color.BLACK) },
        now = now,
    )

    @Suppress("DEPRECATION")
    private class ClockFixtureResources(base: Resources, private val clock: Drawable) :
        Resources(base.assets, base.displayMetrics, base.configuration) {
        var clockRequests = 0
            private set
        override fun getDrawableForDensity(id: Int, density: Int, theme: Theme?): Drawable? {
            if (id != CLOCK_FIXTURE_ID) return super.getDrawableForDensity(id, density, theme)
            clockRequests++
            return clock
        }
    }

    private companion object {
        const val CLOCK_FIXTURE_ID = 0x7e010001
    }

    private fun pixel(drawable: Drawable, x: Int = 32, y: Int = 32): Int {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 64, 64)
        drawable.draw(Canvas(bitmap))
        return bitmap.getPixel(x, y).also { bitmap.recycle() }
    }

    private fun utc(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        time(year, month, day, hour, minute).timeInMillis

    private fun time(year: Int, month: Int, day: Int, hour: Int, minute: Int): Calendar =
        GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(year, month, day, hour, minute) }

    private class CountingImageView(context: Context) : ImageView(context) {
        var invalidations = 0
        override fun invalidateDrawable(drawable: Drawable) {
            invalidations++
            super.invalidateDrawable(drawable)
        }
    }

    private class LevelColorDrawable : Drawable() {
        private val paint = Paint()
        override fun draw(canvas: Canvas) {
            paint.color = Color.rgb(level / 60, level % 60, 0)
            canvas.drawRect(bounds, paint)
        }
        override fun onLevelChange(level: Int): Boolean { invalidateSelf(); return true }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        override fun getConstantState(): ConstantState = LevelColorState
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private object LevelColorState : Drawable.ConstantState() {
        override fun newDrawable(): Drawable = LevelColorDrawable()
        override fun getChangingConfigurations(): Int = 0
    }

    private class CornerBadgeDrawable : Drawable() {
        private val paint = Paint().apply { color = Color.MAGENTA }
        override fun draw(canvas: Canvas) {
            canvas.drawRect(bounds.left + bounds.width() * .75f, bounds.top + bounds.height() * .75f, bounds.right.toFloat(), bounds.bottom.toFloat(), paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        override fun getConstantState(): ConstantState = CornerBadgeState
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private object CornerBadgeState : Drawable.ConstantState() {
        override fun newDrawable(): Drawable = CornerBadgeDrawable()
        override fun getChangingConfigurations(): Int = 0
    }
}
