package dev.vladon.vesna.launcher.ui

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.activity.result.ActivityResult
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.workspace.DEFAULT_WORKSPACE_PAGE_ID
import dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WidgetActivityResultSafetyTest {
    @Test
    fun wrongIdsCancelOnlyTheMatchingPendingOperationAndStaleResultsDoNothing() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = VesnaApplication.graph(context).widgetHostManager
        assertNull("The test must not replace an existing pending operation", manager.pending())
        val hostId = (UUID.randomUUID().hashCode() and 0x3fffffff) + 20_000
        val foreignHost = AppWidgetHost(context, hostId)
        val foreignId = foreignHost.allocateAppWidgetId()
        val tokens = mutableListOf<String>()
        val provider = ComponentName("qa.widget", "qa.widget.Provider")
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var activity: HomeActivity
                scenario.onActivity { activity = it }
                val cases = listOf(
                    Triple(WidgetPlacementPhase.BIND, Activity.RESULT_OK, foreignId),
                    Triple(WidgetPlacementPhase.CONFIGURE, Activity.RESULT_OK, foreignId),
                    Triple(WidgetPlacementPhase.CONFIGURE, Activity.RESULT_CANCELED, foreignId),
                    Triple(WidgetPlacementPhase.BIND, Activity.RESULT_OK, AppWidgetManager.INVALID_APPWIDGET_ID),
                )
                for ((phase, code, id) in cases) {
                    val original = requireNotNull(manager.begin(provider, DEFAULT_WORKSPACE_PAGE_ID, 0, 1, 1, 0))
                    tokens.add(original.token)
                    val current = if (phase == WidgetPlacementPhase.CONFIGURE) {
                        requireNotNull(manager.advance(original.token, WidgetPlacementPhase.BIND, phase))
                    } else original
                    val result = ActivityResult(code, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    withContext(Dispatchers.Main) { activity.handleWidgetResult(current, result) }
                    assertNull(manager.pending())
                    assertFalse(current.appWidgetId in manager.host().appWidgetIds)
                    assertTrue(foreignId in foreignHost.appWidgetIds)
                }

                val old = requireNotNull(manager.begin(provider, DEFAULT_WORKSPACE_PAGE_ID, 0, 1, 1, 0))
                tokens.add(old.token)
                val configuring = requireNotNull(manager.advance(old.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.CONFIGURE))
                assertFalse(manager.startPendingConfiguration(activity, configuring.copy(token = "forged-token"), 1234))
                assertFalse(manager.startConfiguration(activity, configuring.row().copy(ownerToken = null), 1234))
                assertEquals(configuring, manager.pending())
                val wrongId = ActivityResult(Activity.RESULT_OK,
                    Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, foreignId))
                withContext(Dispatchers.Main) { activity.handleWidgetResult(old, wrongId) }
                assertEquals(configuring, manager.pending())
                assertTrue(configuring.appWidgetId in manager.host().appWidgetIds)
                manager.cancel(old.token)
                val current = requireNotNull(manager.begin(provider, DEFAULT_WORKSPACE_PAGE_ID, 0, 1, 1, 0))
                tokens.add(current.token)
                withContext(Dispatchers.Main) { activity.handleWidgetResult(old, wrongId) }
                assertEquals(current, manager.pending())
                assertTrue(current.appWidgetId in manager.host().appWidgetIds)
                assertTrue(foreignId in foreignHost.appWidgetIds)
            }
        } finally {
            tokens.forEach { manager.cancel(it) }
            foreignHost.deleteAppWidgetId(foreignId)
        }
    }
}
