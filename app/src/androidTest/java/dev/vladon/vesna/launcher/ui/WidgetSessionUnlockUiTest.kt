package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.compose.material3.SnackbarHostState
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetSessionUnlockUiTest {
    @Test
    fun unlockingHomeAllowsWidgetPlacementOnlyUntilTheActivityIsRecreated() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val preferences = WorkspacePreferences(context)
        val originalLock = preferences.layoutLocked
        val sharedPreferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val originalGestureHintShown = if (sharedPreferences.contains("gesture_hint_shown")) {
            sharedPreferences.getBoolean("gesture_hint_shown", false)
        } else {
            null
        }
        val pages = graph.database.workspacePageDao()
        val pageId = graph.database.withTransaction {
            pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        }
        try {
            check(sharedPreferences.edit().putBoolean("gesture_hint_shown", false).commit())
            preferences.layoutLocked = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity {
                    it.findViewById<DrawerView>(R.id.drawer).close()
                    check(sharedPreferences.edit().putBoolean("gesture_hint_shown", false).commit())
                }
                scenario.recreate()
                assertNull(graph.workspaceRepository.findWidgetCell(pageId, 1, 1))
                lateinit var actionLabel: String
                lateinit var hintMessage: String
                val homeMarker = "widget-unlock-${UUID.randomUUID()}"
                scenario.onActivity { activity ->
                    actionLabel = activity.getString(R.string.workspace_unlock_action)
                    hintMessage = activity.getString(R.string.gesture_hint_message)
                    val marker = View(activity).apply {
                        contentDescription = homeMarker
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    }
                    activity.findViewById<LauncherDragLayer>(R.id.launcher_root).addView(
                        marker,
                        FrameLayout.LayoutParams(1, 1, Gravity.CENTER)
                    )
                }
                var lastWindowId: Int? = null
                var markerSeen = false
                fun focusedHomeRoot(): AccessibilityNodeInfo? =
                    instrumentation.uiAutomation.rootInActiveWindow
                        ?.also { lastWindowId = it.windowId }
                        ?.takeIf { root ->
                            val found = root.findVisible {
                                it.contentDescription?.toString() == homeMarker
                            } != null
                            if (found) markerSeen = true
                            found
                        }

                val hintDeadline = SystemClock.uptimeMillis() + 5_000
                var hintVisible = false
                while (!hintVisible && SystemClock.uptimeMillis() < hintDeadline) {
                    hintVisible = focusedHomeRoot()
                        ?.findVisible { it.text?.toString() == hintMessage } != null
                    if (!hintVisible) delay(50)
                }
                if (!hintVisible) {
                    failWithHierarchy(
                        "The gesture hint should be visible " +
                            "(markerSeen=$markerSeen, lastWindowId=$lastWindowId)",
                        instrumentation, scenario, context, homeMarker, "not reached"
                    )
                }
                var afterLongPress = ""
                var longPressed = false
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    longPressed = workspace.performLongClick()
                    afterLongPress = homeState(activity)
                }
                if (!longPressed) {
                    failWithHierarchy(
                        "The workspace long press failed",
                        instrumentation, scenario, context, homeMarker, afterLongPress
                    )
                }
                val deadline = SystemClock.uptimeMillis() + 5_000
                var clicked = false
                var actionSeen = false
                var clickableSeen = false
                while (!clicked && SystemClock.uptimeMillis() < deadline) {
                    val node = focusedHomeRoot()
                        ?.findVisible { it.text?.toString() == actionLabel }
                    if (node != null) actionSeen = true
                    val target = node?.let {
                        generateSequence(it) { current -> current.parent }.firstOrNull { it.isClickable }
                    }
                    if (target != null) clickableSeen = true
                    clicked = target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    if (!clicked) delay(50)
                }
                if (!clicked) {
                    failWithHierarchy(
                        "The session unlock action should be available " +
                            "(markerSeen=$markerSeen, lastWindowId=$lastWindowId, " +
                            "actionSeen=$actionSeen, clickableSeen=$clickableSeen)",
                        instrumentation, scenario, context, homeMarker, afterLongPress
                    )
                }
                withTimeout(5_000) {
                    while (graph.workspaceRepository.findWidgetCell(pageId, 1, 1) == null) delay(25)
                }
                assertEquals(0, graph.workspaceRepository.findWidgetCell(pageId, 1, 1))
                assertTrue(preferences.layoutLocked)
                scenario.recreate()
                assertNull(graph.workspaceRepository.findWidgetCell(pageId, 1, 1))
                assertTrue(preferences.layoutLocked)
            }
        } finally {
            preferences.layoutLocked = originalLock
            val editor = sharedPreferences.edit()
            if (originalGestureHintShown == null) {
                editor.remove("gesture_hint_shown")
            } else {
                editor.putBoolean("gesture_hint_shown", originalGestureHintShown)
            }
            check(editor.commit())
            pages.deleteIfEmpty(pageId)
        }
    }

    private fun homeState(activity: HomeActivity): String {
        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
        val state = StringBuilder().append(
            "lifecycle=${activity.lifecycle.currentState}, hasWindowFocus=${activity.hasWindowFocus()}, " +
                "isFinishing=${activity.isFinishing}, workspaceVisibility=${workspace.visibility}, " +
                "layoutLocked=${workspace.isLayoutLocked()}, longClickable=${workspace.isLongClickable}, " +
                "widgetMoveTarget=${workspace.widgetMoveTarget != null}"
        )
        try {
            val jobField = HomeActivity::class.java.getDeclaredField("snackbarJob").apply { isAccessible = true }
            val job = jobField.get(activity) as Job?
            val delegateField = HomeActivity::class.java.getDeclaredField("homeSnackbar\$delegate")
                .apply { isAccessible = true }
            val delegate = delegateField.get(activity) as Lazy<*>
            val visuals = if (delegate.isInitialized()) {
                (delegate.value as SnackbarHostState).currentSnackbarData?.visuals
            } else {
                null
            }
            state.append(
                ", snackbarJob(active=${job?.isActive}, cancelled=${job?.isCancelled}, " +
                    "completed=${job?.isCompleted}), snackbarInitialized=${delegate.isInitialized()}, " +
                    "message=${visuals?.message}, actionLabel=${visuals?.actionLabel}, duration=${visuals?.duration}"
            )
        } catch (e: Exception) {
            state.append(", snackbar inspection failed: $e")
        }
        return state.toString()
    }

    private fun failWithHierarchy(
        reason: String,
        instrumentation: Instrumentation,
        scenario: ActivityScenario<HomeActivity>,
        context: Context,
        marker: String,
        afterLongPress: String
    ): Nothing {
        val report = StringBuilder()
        report.appendLine("Reason: $reason")
        report.appendLine("Android API: ${android.os.Build.VERSION.SDK_INT}")
        report.appendLine("Marker: $marker")
        report.appendLine("Post-long-press state: $afterLongPress")
        try {
            scenario.onActivity { activity ->
                try {
                    report.appendLine("Failure-time activity state: ${homeState(activity)}")
                } catch (e: Exception) {
                    report.appendLine("Failure-time activity state collection failed: $e")
                }
            }
        } catch (e: Exception) {
            report.appendLine("Failure-time activity state collection failed: $e")
        }
        val automation = instrumentation.uiAutomation
        try {
            val screenshot = automation.takeScreenshot()
            if (screenshot == null) {
                report.appendLine("Screenshot capture failed: null bitmap")
            } else {
                try {
                    val screenshotFile = File(context.cacheDir, "$marker-screen.png")
                    val compressed = screenshotFile.outputStream().use {
                        screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    if (compressed) {
                        report.appendLine("Screenshot saved to ${screenshotFile.absolutePath}")
                    } else {
                        report.appendLine("Screenshot compression failed for ${screenshotFile.absolutePath}")
                    }
                } finally {
                    screenshot.recycle()
                }
            }
        } catch (e: Exception) {
            report.appendLine("Screenshot capture or save failed: $e")
        }
        report.appendLine("Active accessibility tree:")
        try {
            val root = automation.rootInActiveWindow
            if (root == null) report.appendLine("  <null root>") else root.dumpHierarchy(report, 0)
        } catch (e: Exception) {
            report.appendLine("Active tree collection failed: $e")
        }
        report.appendLine("Refreshed active accessibility tree:")
        try {
            val root = automation.rootInActiveWindow
            if (root == null) report.appendLine("  <null root>") else root.dumpHierarchy(report, 0, fresh = true)
        } catch (e: Exception) {
            report.appendLine("Refreshed active tree collection failed: $e")
        }
        try {
            val serviceInfo = automation.serviceInfo
            val originalFlags = serviceInfo.flags
            try {
                serviceInfo.flags = originalFlags or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                automation.serviceInfo = serviceInfo
                for (window in automation.windows) {
                    report.appendLine(
                        "Window id=${window.id}, type=${window.type}, " +
                            "active=${window.isActive}, focused=${window.isFocused}:"
                    )
                    try {
                        val root = window.root
                        if (root == null) report.appendLine("  <null root>") else root.dumpHierarchy(report, 0)
                    } catch (e: Exception) {
                        report.appendLine("  Window tree collection failed: $e")
                    }
                }
            } finally {
                try {
                    serviceInfo.flags = originalFlags
                    automation.serviceInfo = serviceInfo
                } catch (e: Exception) {
                    report.appendLine("Service flags restoration failed: $e")
                }
            }
        } catch (e: Exception) {
            report.appendLine("Interactive window collection failed: $e")
        }
        val file = File(context.cacheDir, "$marker-hierarchy.txt")
        val saveResult = try {
            file.writeText(report.toString())
            "Report saved to ${file.absolutePath}"
        } catch (e: IOException) {
            "Report save failed for ${file.absolutePath}: $e"
        } catch (e: SecurityException) {
            "Report save failed for ${file.absolutePath}: $e"
        }
        report.lineSequence().forEach { Log.e("WidgetUnlockFailure", it) }
        throw AssertionError("$reason\n$saveResult\n$report")
    }

    private fun AccessibilityNodeInfo.dumpHierarchy(out: StringBuilder, depth: Int, fresh: Boolean = false) {
        if (fresh && !refresh()) {
            out.appendLine("  ".repeat(depth) + "<stale node: refresh failed>")
            return
        }
        val bounds = Rect()
        getBoundsInScreen(bounds)
        out.appendLine(
            "  ".repeat(depth) + "class=$className, id=$viewIdResourceName, text=$text, " +
                "description=$contentDescription, windowId=$windowId, bounds=$bounds, " +
                "visible=$isVisibleToUser, enabled=$isEnabled, clickable=$isClickable, " +
                "focused=$isFocused, accessibilityFocused=$isAccessibilityFocused, actions=$actionList"
        )
        for (index in 0 until childCount) {
            val child = getChild(index)
            if (child == null) {
                out.appendLine("  ".repeat(depth + 1) + "<null child at index $index>")
            } else {
                child.dumpHierarchy(out, depth + 1, fresh)
            }
        }
    }

    private fun AccessibilityNodeInfo.findVisible(
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (!refresh()) return null
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) {
            val match = getChild(index)?.findVisible(predicate)
            if (match != null) return match
        }
        return null
    }
}
