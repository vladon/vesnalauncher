package dev.vladon.vesna.launcher.ui

import android.Manifest
import android.app.Activity
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.view.View
import android.view.ViewGroup
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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

    @Test
    fun searchPresentationKeepsNewEventThroughCalendarStateChanges() = withIsolatedCalendarContext { context ->
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val card = FeedCalendarCard(context, onIgnore = {}, onConnect = {})
            card.setSearchPresentation(grouped = true, sameNamedShortcut = false)
            card.render(FeedCalendarState.Events(emptyList()))
            assertEquals(View.GONE, card.text(R.string.feed_calendar_title)!!.visibility)
            assertEquals(View.VISIBLE, card.text(R.string.feed_calendar_new_event)!!.visibility)
            assertNotNull(card.text(R.string.feed_calendar_empty))
            val original = card.text(R.string.feed_calendar_new_event)
            card.setSearchPresentation(grouped = true, sameNamedShortcut = true)
            assertSame(original, card.text(R.string.search_calendar_create_event))
            for (state in listOf(FeedCalendarState.Loading, FeedCalendarState.Unavailable,
                FeedCalendarState.Events(emptyList()), FeedCalendarState.Permission)) {
                card.render(state)
                assertEquals(View.VISIBLE, card.text(R.string.search_calendar_create_event)!!.visibility)
            }
            card.renewPermissionPrompt()
            val renewed = requireNotNull(card.text(R.string.search_calendar_create_event))
            card.setSearchPresentation(grouped = true, sameNamedShortcut = false)
            assertSame(renewed, card.text(R.string.feed_calendar_new_event))
            card.setSearchPresentation(grouped = false, sameNamedShortcut = false)
            assertEquals(View.VISIBLE, card.text(R.string.feed_calendar_title)!!.visibility)
            assertEquals(View.VISIBLE, card.text(R.string.feed_calendar_new_event)!!.visibility)
            card.render(FeedCalendarState.Permission)
            assertNotNull(card.text(R.string.feed_calendar_permission))
            assertEquals(View.VISIBLE, card.text(R.string.feed_calendar_new_event)!!.visibility)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun searchByTitleFindsMatchesBeyondFeedPreviewLimit() = withCalendarFixture { _, context ->
        context.provider.titles = listOf("One", "Two", "Three", "Needle", "Needle twin")
        val now = System.currentTimeMillis()
        val matches = queryFeedCalendar(context.contentResolver, now, CancellationSignal(), titleQuery = "needle", resultLimit = 8)
        assertEquals(listOf("Needle", "Needle twin"), matches?.map { it.title })
        val limited = queryFeedCalendar(context.contentResolver, now, CancellationSignal(), titleQuery = "needle", resultLimit = 1)
        assertEquals(listOf("Needle"), limited?.map { it.title })
    }

    @Test
    fun groupedPermissionControlsFitNarrowRtlAtDoubleFontScale() = withIsolatedCalendarContext { context ->
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val configuration = Configuration(context.resources.configuration).apply { fontScale = 2f }
            val largeText = context.createConfigurationContext(configuration)
            val card = FeedCalendarCard(largeText, consent = FeedCalendarConsent(context, CalendarConsentScope.SEARCH), onIgnore = {}, onConnect = {})
            card.layoutDirection = View.LAYOUT_DIRECTION_RTL
            card.setSearchPresentation(grouped = true, sameNamedShortcut = true)
            card.render(FeedCalendarState.Permission)
            val density = largeText.resources.displayMetrics.density
            val width = (240 * density + 0.5f).toInt()
            val touchTarget = (48 * density + 0.5f).toInt()
            card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            card.layout(0, 0, width, card.measuredHeight)
            val buttons = card.descendants.filterIsInstance<TextView>().toList()
            val ignore = buttons.single { it.text.toString() == context.getString(R.string.search_calendar_ignore) }
            val connect = buttons.single { it.text.toString() == context.getString(R.string.search_calendar_connect) }
            assertTrue(ignore.measuredWidth >= touchTarget && ignore.measuredHeight >= touchTarget)
            assertTrue(connect.measuredWidth >= touchTarget && connect.measuredHeight >= touchTarget)
            assertTrue(ignore.left >= connect.right)
            assertTrue(ignore.layout.height <= ignore.height && connect.layout.height <= connect.height)
            val create = buttons.single { it.text.toString() == context.getString(R.string.search_calendar_create_event) }
            assertTrue(create.measuredWidth >= touchTarget && create.measuredHeight >= touchTarget)
            assertTrue(create.left >= card.paddingLeft && create.right <= width - card.paddingRight)
            assertTrue(create.layout.height <= create.height)
            assertEquals(create.text.length, create.layout.getLineEnd(create.lineCount - 1))
            assertTrue((0 until create.lineCount).all { create.layout.getEllipsisCount(it) == 0 })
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

    @Test
    fun searchAndFeedConsentRemainIndependentAcrossInstances() = withIsolatedCalendarContext { isolated ->
        var permissionGranted = true
        fun calendarContext(): Context = object : ContextWrapper(isolated) {
            override fun checkSelfPermission(permission: String): Int =
                if (permission == Manifest.permission.READ_CALENDAR && permissionGranted) {
                    PackageManager.PERMISSION_GRANTED
                } else {
                    PackageManager.PERMISSION_DENIED
                }

            override fun getContentResolver(): ContentResolver =
                error("Consent must not access the calendar provider")
        }

        val first = calendarContext()
        assertFalse(FeedCalendarConsent(first).isConnected())
        assertFalse(FeedCalendarConsent(first, CalendarConsentScope.SEARCH).isConnected())
        assertTrue(FeedCalendarConsent(first).onPermissionResult(true))
        assertTrue(FeedCalendarConsent(first).isConnected())
        assertFalse(FeedCalendarConsent(first, CalendarConsentScope.SEARCH).isConnected())

        val restored = calendarContext()
        assertTrue(FeedCalendarConsent(restored).isConnected())
        assertTrue(FeedCalendarConsent(restored, CalendarConsentScope.SEARCH).onPermissionResult(true))
        assertTrue(FeedCalendarConsent(restored).onPermissionResult(false))
        assertFalse(FeedCalendarConsent(restored).isConnected())
        assertTrue(FeedCalendarConsent(restored, CalendarConsentScope.SEARCH).isConnected())

        val recreated = calendarContext()
        assertTrue(FeedCalendarConsent(recreated).onPermissionResult(true))
        permissionGranted = false
        assertTrue(FeedCalendarConsent(recreated, CalendarConsentScope.SEARCH).onPermissionResult(true))
        assertFalse(FeedCalendarConsent(recreated, CalendarConsentScope.SEARCH).isConnected())
        assertTrue(FeedCalendarConsent(recreated).isConnected())
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun searchConsentIsSeparateFromFeedAndSurvivesRecreation() = withCalendarFixture { scenario, context ->
        lateinit var card: FeedCalendarCard
        var requests = 0
        scenario.onActivity { activity ->
            context.granted = true
            assertTrue(FeedCalendarConsent(context).onPermissionResult(true))
            card = FeedCalendarCard(context, consent = FeedCalendarConsent(context, CalendarConsentScope.SEARCH), onConnect = { requests++ })
            activity.findViewById<ViewGroup>(android.R.id.content).addView(card)
            assertNotNull(card.text(R.string.feed_calendar_connect))
            assertEquals(0, context.resolverAccesses.get())
            assertEquals(0, requests)
            assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
            assertEquals(1, requests)
            assertFalse(FeedCalendarConsent(context, CalendarConsentScope.SEARCH).isConnected())
            assertTrue(FeedCalendarConsent(context, CalendarConsentScope.SEARCH).onPermissionResult(true))
            card.refresh()
        }
        assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
        scenario.recreate()
        scenario.onActivity { activity ->
            val restoredContext = CalendarTestContext(activity, context.noBackupFilesDir).apply { granted = true }
            card = FeedCalendarCard(restoredContext, consent = FeedCalendarConsent(restoredContext, CalendarConsentScope.SEARCH), onConnect = { error("Unexpected connection request") })
            activity.findViewById<ViewGroup>(android.R.id.content).addView(card)
        }
        assertTrue(awaitCard(scenario) { card.hasFixtureEvent() })
        scenario.onActivity {
            assertTrue(FeedCalendarConsent(context).onPermissionResult(false))
            assertTrue(FeedCalendarConsent(context, CalendarConsentScope.SEARCH).isConnected())
            assertTrue(FeedCalendarConsent(context, CalendarConsentScope.SEARCH).onPermissionResult(false))
            assertFalse(FeedCalendarConsent(context, CalendarConsentScope.SEARCH).isConnected())
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun searchPermissionResultAfterRecreationKeepsFeedDisconnected() = withCalendarFixture { scenario, context ->
        var requests = 0
        scenario.onActivity { activity ->
            val card = FeedCalendarCard(
                context,
                consent = FeedCalendarConsent(context, CalendarConsentScope.SEARCH),
                onConnect = { requests++ },
            )
            activity.findViewById<ViewGroup>(android.R.id.content).addView(card)
            assertEquals(0, requests)
            assertEquals(0, context.resolverAccesses.get())
            assertTrue(card.text(R.string.feed_calendar_connect)!!.performClick())
            assertEquals(1, requests)
        }
        scenario.recreate()
        lateinit var restored: FeedCalendarCard
        scenario.onActivity { activity ->
            val restoredContext = CalendarTestContext(activity, context.noBackupFilesDir).apply { granted = true }
            assertTrue(FeedCalendarConsent(restoredContext, CalendarConsentScope.SEARCH).onPermissionResult(true))
            assertFalse(FeedCalendarConsent(restoredContext).isConnected())
            restored = FeedCalendarCard(
                restoredContext,
                consent = FeedCalendarConsent(restoredContext, CalendarConsentScope.SEARCH),
                onConnect = { error("Unexpected connection request") },
            )
            activity.findViewById<ViewGroup>(android.R.id.content).addView(restored)
        }
        assertTrue(awaitCard(scenario) { restored.hasFixtureEvent() })
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun hiddenSearchCancelsItsInFlightCalendarQuery() = withCalendarFixture { scenario, context ->
        lateinit var card: FeedCalendarCard
        val allowRead = AtomicBoolean(true)
        val entered = CountDownLatch(1)
        val released = CountDownLatch(1)
        val finished = CountDownLatch(1)
        context.provider.entered = entered
        context.provider.release = released
        context.provider.finished = finished
        try {
            scenario.onActivity { activity ->
                context.granted = true
                assertTrue(FeedCalendarConsent(context, CalendarConsentScope.SEARCH).onPermissionResult(true))
                card = FeedCalendarCard(context, consent = FeedCalendarConsent(context, CalendarConsentScope.SEARCH), allowRead = { allowRead.get() }, onConnect = {})
                activity.findViewById<ViewGroup>(android.R.id.content).addView(card)
            }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val queryCount = context.provider.queries.get()
            scenario.onActivity { activity ->
                allowRead.set(false)
                activity.findViewById<ViewGroup>(android.R.id.content).removeView(card)
            }
            released.countDown()
            assertTrue(finished.await(3, TimeUnit.SECONDS))
            SystemClock.sleep(100)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                activity.findViewById<ViewGroup>(android.R.id.content).addView(card)
                card.refresh()
                assertFalse(card.hasFixtureEvent())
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
        FeedCalendarCard(context, onConnect = onConnect).also {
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
        var titles = listOf("Fixture event")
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
                titles.forEachIndexed { index, title ->
                    addRow(arrayOf<Any>(index.toLong() + 7L, title, now + 60_000L, now + 120_000L, 0))
                }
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
