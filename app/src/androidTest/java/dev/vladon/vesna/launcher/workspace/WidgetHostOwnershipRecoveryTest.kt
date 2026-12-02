package dev.vladon.vesna.launcher.workspace

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetDao
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.ui.HomeActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WidgetHostOwnershipRecoveryTest {
    private lateinit var context: Context
    private lateinit var db: LauncherDatabase
    private lateinit var dao: WidgetDao
    private lateinit var hostManager: WidgetHostManager
    private lateinit var stateName: String
    private var hostId = 0
    private var failNextDelete = false
    private val unavailableProvider = ComponentName("qa.widget", "qa.widget.Provider")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val realDao = db.widgetDao()
        dao = object : WidgetDao by realDao {
            override suspend fun deleteById(id: Long) {
                if (failNextDelete) {
                    failNextDelete = false
                    throw SQLiteException("simulated interrupted deletion")
                }
                realDao.deleteById(id)
            }
        }
        stateName = "widget-recovery-${UUID.randomUUID()}"
        hostId = (UUID.randomUUID().hashCode() and 0x3fffffff) + 20_000
        hostManager = WidgetHostManager(context, dao, null, hostId, stateName)
    }

    @After
    fun tearDown() {
        try {
            hostManager.host().appWidgetIds.forEach { hostManager.host().deleteAppWidgetId(it) }
        } finally {
            db.close()
            context.deleteSharedPreferences(stateName)
        }
    }

    private suspend fun ownedRow(provider: ComponentName, cell: Int, serial: Long): WidgetEntity {
        val pending = requireNotNull(hostManager.begin(provider, 1, cell, 1, 1, serial))
        val rowId = dao.insert(pending.row())
        hostManager.reconcile()
        return pending.row().copy(id = rowId)
    }

    private suspend fun interruptNextDeletion(block: suspend () -> Unit) {
        failNextDelete = true
        try {
            block()
            fail("Expected the simulated database failure")
        } catch (_: SQLiteException) {
            // Simulates the process stopping before the confirmed row was deleted.
        }
    }

    @Test
    fun lostBindingCleanupRetriesAfterDatabaseFailure() = runBlocking {
        val row = ownedRow(unavailableProvider, 0, 0)
        hostManager.host().deleteAppWidgetId(row.appWidgetId)
        interruptNextDeletion { hostManager.reconcile() }

        assertEquals(row, dao.all().single())
        assertTrue(hostManager.owns(row))
        val restarted = WidgetHostManager(context, dao, null, hostId, stateName)
        restarted.reconcile()
        assertTrue(dao.all().isEmpty())
        assertFalse(restarted.owns(row))
    }

    @Test
    fun providerRemovalRetriesAfterDatabaseFailure() = runBlocking {
        val row = ownedRow(unavailableProvider, 0, 0)
        interruptNextDeletion { hostManager.providerRemoved(unavailableProvider.packageName, 0) }

        assertEquals(row, dao.all().single())
        assertTrue(hostManager.owns(row))
        assertTrue(row.appWidgetId in hostManager.host().appWidgetIds)
        val restarted = WidgetHostManager(context, dao, null, hostId, stateName)
        restarted.providerRemoved(unavailableProvider.packageName, 0)
        assertTrue(dao.all().isEmpty())
        assertFalse(row.appWidgetId in restarted.host().appWidgetIds)
    }

    @Test
    fun detachedViewsStopReceivingUpdatesWhileVisibleViewsAndBindingsSurvive() = runBlocking {
        val appWidgets = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, WidgetFixtureProvider::class.java)
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())

        suspend fun boundWidget(cell: Int): WidgetEntity {
            val pending = requireNotNull(hostManager.begin(provider, 1, cell, 1, 1, serial))
            assumeTrue(
                "The launcher must have widget-bind permission for the fixture",
                appWidgets.bindAppWidgetIdIfAllowed(pending.appWidgetId, provider),
            )
            val rowId = dao.insert(pending.row())
            hostManager.reconcile()
            return pending.row().copy(id = rowId)
        }

        val first = boundWidget(0)
        val second = boundWidget(1)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var root: FrameLayout
        lateinit var firstHolder: FrameLayout
        lateinit var firstView: AppWidgetHostView
        lateinit var secondView: AppWidgetHostView

        fun update(id: Int, text: String) {
            val views = RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
            views.setTextViewText(android.R.id.text1, text)
            appWidgets.updateAppWidget(id, views)
        }

        fun textOf(view: AppWidgetHostView): String? {
            var text: String? = null
            instrumentation.runOnMainSync {
                text = view.findViewById<TextView>(android.R.id.text1)?.text?.toString()
            }
            return text
        }

        fun awaitText(view: AppWidgetHostView, expected: String) {
            val deadline = SystemClock.uptimeMillis() + 4_000
            var actual = textOf(view)
            while (actual != expected && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(25)
                actual = textOf(view)
            }
            assertEquals(expected, actual)
        }

        val scenario = ActivityScenario.launch(HomeActivity::class.java)
        try {
            scenario.onActivity { activity ->
                root = FrameLayout(activity)
                firstHolder = FrameLayout(activity)
                val secondHolder = FrameLayout(activity)
                firstView = requireNotNull(hostManager.createHostView(first)) as AppWidgetHostView
                secondView = requireNotNull(hostManager.createHostView(second)) as AppWidgetHostView
                firstHolder.addView(firstView)
                secondHolder.addView(secondView)
                root.addView(firstHolder)
                root.addView(secondHolder)
                activity.addContentView(root, ViewGroup.LayoutParams(1, 1))
                hostManager.startListening()
            }
            update(first.appWidgetId, "first visible")
            update(second.appWidgetId, "second visible")
            awaitText(firstView, "first visible")
            awaitText(secondView, "second visible")

            scenario.onActivity {
                root.removeView(firstHolder)
                assertSame(firstHolder, firstView.parent)
            }
            update(first.appWidgetId, "first detached")
            update(second.appWidgetId, "second updated")
            awaitText(secondView, "second updated")
            assertEquals("first visible", textOf(firstView))
            assertTrue(first.appWidgetId in hostManager.host().appWidgetIds)

            scenario.onActivity { root.addView(firstHolder) }
            awaitText(firstView, "first detached")
            scenario.recreate()
            lateinit var recreatedView: AppWidgetHostView
            scenario.onActivity { activity ->
                recreatedView = requireNotNull(hostManager.createHostView(first)) as AppWidgetHostView
                val recreatedRoot = FrameLayout(activity)
                recreatedRoot.addView(recreatedView)
                activity.addContentView(recreatedRoot, ViewGroup.LayoutParams(1, 1))
            }
            awaitText(recreatedView, "first detached")
            update(first.appWidgetId, "after recreation")
            awaitText(recreatedView, "after recreation")
            assertEquals("first detached", textOf(firstView))
            assertTrue(first.appWidgetId in hostManager.host().appWidgetIds)
            assertTrue(second.appWidgetId in hostManager.host().appWidgetIds)
            assertEquals(setOf(first, second), dao.all().toSet())
        } finally {
            scenario.close()
            instrumentation.runOnMainSync { hostManager.stopListening() }
        }
    }
}
