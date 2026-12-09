package dev.vladon.vesna.launcher.ui

import android.Manifest
import android.app.Activity
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedCalendarCardTest {
    @Test
    fun permissionStateOffersExplicitConnectAndNewEvent() = withIsolatedCalendarContext { context ->
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            var connects = 0
            val card = FeedCalendarCard(context) { connects++ }
            card.render(FeedCalendarState.Permission)
            assertNotNull(card.text(R.string.feed_calendar_permission))
            val connect = card.text(R.string.feed_calendar_connect)!!
            assertEquals(android.widget.Button::class.java.name, connect.accessibilityClassName)
            assertNotNull(card.text(R.string.feed_calendar_new_event))
            assertEquals(0, connects)
            assertTrue(connect.performClick())
            assertEquals(1, connects)
        }
    }

    @Test
    fun emptyStateShowsNoEventsAndStillOffersNewEvent() = withIsolatedCalendarContext { context ->
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val card = FeedCalendarCard(context) { error("Unexpected permission request") }
            card.render(FeedCalendarState.Events(emptyList()))
            assertNotNull(card.text(R.string.feed_calendar_empty))
            assertNotNull(card.text(R.string.feed_calendar_new_event))
            assertFalse((0 until card.childCount).map(card::getChildAt).filterIsInstance<TextView>()
                .any { it.text.toString() == context.getString(R.string.feed_calendar_connect) })
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun grantedPermissionWithoutConsentNeverReadsCalendarAfterRecreation() = withCalendarFixture { scenario, context ->
        scenario.onActivity { activity ->
            context.granted = true
            val first = activity.attachCalendar(context) { error("Unexpected connection request") }
            assertNotNull(first.text(R.string.feed_calendar_connect))
            assertEquals(0, context.resolverAccesses.get())
            activity.findViewById<ViewGroup>(android.R.id.content).removeView(first)
            val recreated = activity.attachCalendar(context) { error("Unexpected connection request") }
            assertNotNull(recreated.text(R.string.feed_calendar_permission))
            assertEquals(0, context.resolverAccesses.get())
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun explicitConnectionAndGrantRenderEventsAndSurviveRecreation() = withCalendarFixture { scenario, context ->
        lateinit var card: FeedCalendarCard
        var requests = 0
        scenario.onActivity { activity ->
            card = activity.attachCalendar(context) { requests++ }
            assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
            assertEquals(1, requests)
            assertFalse(FeedCalendarConsent(context).isConnected())
            context.granted = true
            assertTrue(FeedCalendarConsent(context).onPermissionResult(true))
            card.refresh()
        }
        assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
        scenario.recreate()
        scenario.onActivity { activity ->
            val restoredContext = CalendarTestContext(activity, context.noBackupFilesDir).apply { granted = true }
            card = activity.attachCalendar(restoredContext) { error("Unexpected connection request") }
        }
        assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
        assertTrue(context.provider.queries.get() > 0)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun connectingAfterPermissionWasAlreadyGrantedRendersEvents() = withCalendarFixture { scenario, context ->
        lateinit var card: FeedCalendarCard
        scenario.onActivity { activity ->
            context.granted = true
            card = activity.attachCalendar(context) {}
            assertNotNull(card.text(R.string.feed_calendar_connect))
            assertEquals(0, context.resolverAccesses.get())
            assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
            assertTrue(FeedCalendarConsent(context).onPermissionResult(true))
            card.refresh()
        }
        assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun denialAndRecreationDuringRequestNeverConnectOnLaterGrant() = withCalendarFixture { scenario, context ->
        scenario.onActivity { activity ->
            context.granted = true
            assertTrue(FeedCalendarConsent(context).onPermissionResult(true))
            context.granted = false
            var requests = 0
            val card = activity.attachCalendar(context) { requests++ }
            assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
            assertEquals(1, requests)
            assertFalse(FeedCalendarConsent(context).isConnected())
        }
        scenario.recreate()
        scenario.onActivity { activity ->
            val restoredContext = CalendarTestContext(activity, context.noBackupFilesDir)
            val recreated = activity.attachCalendar(restoredContext) { error("Unexpected connection request") }
            assertNotNull(recreated.text(R.string.feed_calendar_permission))
            assertTrue(FeedCalendarConsent(restoredContext).onPermissionResult(false))
            assertTrue(FeedCalendarConsent(restoredContext).onPermissionResult(true))
            assertFalse(FeedCalendarConsent(restoredContext).isConnected())
            restoredContext.granted = true
            recreated.refresh()
            assertNotNull(recreated.text(R.string.feed_calendar_permission))
            assertEquals(0, restoredContext.resolverAccesses.get())
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun appearanceChangeKeepsInFlightCalendarQueryAndRendersItsResult() = withCalendarFixture { scenario, context ->
        lateinit var card: FeedCalendarCard
        val entered = CountDownLatch(1)
        val released = CountDownLatch(1)
        val finished = CountDownLatch(1)
        context.provider.entered = entered
        context.provider.release = released
        context.provider.finished = finished
        try {
            scenario.onActivity { activity ->
                context.granted = true
                card = activity.attachCalendar(context) {}
                assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
                assertTrue(FeedCalendarConsent(context).onPermissionResult(true))
                card.refresh()
            }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val queries = context.provider.queries.get()
            scenario.onActivity {
                val loading = requireNotNull(card.text(R.string.feed_calendar_loading))
                val colors = FeedColors(context, SurfaceStyle(surface = 0xfffe4e7f.toInt(), text = Color.BLACK, accent = Color.BLUE))
                card.applyFeedColors(colors)
                assertSame(loading, card.text(R.string.feed_calendar_loading))
                assertEquals(queries, context.provider.queries.get())
                assertEquals(colors.card, (card.background as GradientDrawable).color!!.defaultColor)
            }
            released.countDown()
            assertTrue(finished.await(3, TimeUnit.SECONDS))
            assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
            scenario.onActivity {
                assertEquals(queries, context.provider.queries.get())
                val title = requireNotNull(card.text(R.string.feed_calendar_title)) as TextView
                val expected = FeedColors(context, SurfaceStyle(surface = 0xfffe4e7f.toInt(), text = Color.BLACK, accent = Color.BLUE))
                assertEquals(expected.text(Color.WHITE, expected.card), title.currentTextColor)
                val event = (0 until card.childCount).map(card::getChildAt).filterIsInstance<TextView>()
                    .single { it.text.toString().startsWith("Fixture event\n") }
                assertTrue(event.text.toString().substringAfter('\n').isNotBlank())
                assertEquals(expected.accent(expected.card), event.currentTextColor)
                assertEquals(android.widget.Button::class.java.name, event.accessibilityClassName)
                assertTrue(event.isClickable)
                assertNotNull(card.text(R.string.feed_calendar_new_event))
            }
        } finally {
            released.countDown()
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun revocationHidesEventsAndCancelsInFlightWorkAcrossReattachment() = withCalendarFixture { scenario, context ->
        lateinit var card: FeedCalendarCard
        scenario.onActivity { activity ->
            context.granted = true
            card = activity.attachCalendar(context) {}
            assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
            assertTrue(FeedCalendarConsent(context).onPermissionResult(true))
            card.refresh()
        }
        assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
        scenario.onActivity {
            context.granted = false
            card.onWindowFocusChanged(true)
            assertNotNull(card.text(R.string.feed_calendar_permission))
            assertFalse(card.hasFixtureEvent())
            assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
            context.granted = true
            assertTrue(FeedCalendarConsent(context).onPermissionResult(true))
            card.refresh()
        }
        assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
        val entered = CountDownLatch(1)
        val released = CountDownLatch(1)
        val finished = CountDownLatch(1)
        context.provider.entered = entered
        context.provider.release = released
        context.provider.finished = finished
        try {
            scenario.onActivity { card.refresh() }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val queryCount = context.provider.queries.get()
            scenario.onActivity { activity ->
                context.granted = false
                card.onWindowFocusChanged(true)
                assertNotNull(card.text(R.string.feed_calendar_permission))
                assertFalse(card.hasFixtureEvent())
                val host = activity.findViewById<ViewGroup>(android.R.id.content)
                host.removeView(card)
                host.addView(card)
            }
            released.countDown()
            assertTrue(finished.await(3, TimeUnit.SECONDS))
            SystemClock.sleep(100)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity {
                assertNotNull(card.text(R.string.feed_calendar_permission))
                assertFalse(card.hasFixtureEvent())
                card.refresh()
            }
            assertEquals(queryCount, context.provider.queries.get())
        } finally {
            released.countDown()
        }
    }

    private fun withIsolatedCalendarContext(block: (Context) -> Unit) {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(targetContext.noBackupFilesDir, "calendar-fixture-${UUID.randomUUID()}")
        check(directory.mkdirs())
        try {
            block(object : ContextWrapper(targetContext) {
                override fun getNoBackupFilesDir(): File = directory
            })
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun withCalendarFixture(block: (ActivityScenario<SettingsActivity>, CalendarTestContext) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = File(instrumentation.targetContext.noBackupFilesDir, "calendar-fixture-${UUID.randomUUID()}")
        check(directory.mkdirs())
        try {
            instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.READ_CALENDAR)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var context: CalendarTestContext
                scenario.onActivity { context = CalendarTestContext(it, directory) }
                block(scenario, context)
            }
        } finally {
            instrumentation.uiAutomation.dropShellPermissionIdentity()
            directory.deleteRecursively()
        }
    }

    private fun Activity.attachCalendar(context: Context, onConnect: () -> Unit): FeedCalendarCard =
        FeedCalendarCard(context, onConnect).also {
            findViewById<ViewGroup>(android.R.id.content).addView(it)
        }

    private fun awaitCard(scenario: ActivityScenario<SettingsActivity>, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 3_000
        do {
            var matched = false
            scenario.onActivity { matched = condition() }
            if (matched) return true
            SystemClock.sleep(20)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun FeedCalendarCard.hasFixtureEvent(): Boolean =
        (0 until childCount).map(::getChildAt).filterIsInstance<TextView>()
            .any { it.text.toString().startsWith("Fixture event\n") }

    private class CalendarTestContext(base: Context, private val directory: File) : ContextWrapper(base) {
        @Volatile var granted = false
        val provider = FixtureProvider()
        val resolverAccesses = AtomicInteger()
        private val resolver: ContentResolver by lazy { ContentResolver.wrap(provider) }

        override fun getNoBackupFilesDir(): File = directory
        override fun getContentResolver(): ContentResolver {
            resolverAccesses.incrementAndGet()
            // Calendar queries run on the card's worker; date formatting needs the real Settings provider.
            return if (Looper.myLooper() == Looper.getMainLooper()) baseContext.contentResolver else resolver
        }

        override fun checkSelfPermission(permission: String): Int =
            if (permission == Manifest.permission.READ_CALENDAR) {
                if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            } else {
                baseContext.checkSelfPermission(permission)
            }
    }

    private class FixtureProvider : ContentProvider() {
        val queries = AtomicInteger()
        @Volatile var entered: CountDownLatch? = null
        @Volatile var release: CountDownLatch? = null
        @Volatile var finished: CountDownLatch? = null

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            check(Looper.myLooper() != Looper.getMainLooper())
            check(uri.authority == CalendarContract.AUTHORITY)
            queries.incrementAndGet()
            entered?.countDown()
            try {
                release?.await(3, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                finished?.countDown()
            }
            val now = System.currentTimeMillis()
            return MatrixCursor(projection!!).apply {
                addRow(arrayOf<Any>(7L, "Fixture event", now + 60_000L, now + 120_000L, 0))
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    private fun FeedCalendarCard.text(id: Int): View? =
        (0 until childCount).map(::getChildAt).filterIsInstance<TextView>()
            .firstOrNull { it.text.toString() == context.getString(id) }
}
