package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.os.SystemClock
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.platform.ComposeView
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DockRepairNoticeTest {
    @Test
    fun recreationAndHostDetachmentDoNotAcknowledgeRepair() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val hadHint = prefs.contains("gesture_hint_shown")
        val hint = prefs.getBoolean("gesture_hint_shown", false)
        val db = VesnaApplication.graph(context).database
        val states = db.workspaceStateDao()
        var previousPending: Boolean? = null
        try {
            prefs.edit().putBoolean("gesture_hint_shown", true).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                assertTrue(until { runBlocking { states.get() != null } })
                previousPending = runBlocking {
                    db.withTransaction {
                        val state = requireNotNull(states.get())
                        states.set(state.copy(dockRepairPending = true))
                        state.dockRepairPending
                    }
                }
                val notice = context.getString(R.string.dock_repair_notice)
                val action = context.getString(R.string.dock_repair_acknowledge)
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                    automation.rootInActiveWindow?.findVisible(predicate)
                fun noticeVisible() = find { it.text?.toString() == notice } != null
                fun pending() = runBlocking { states.get()?.dockRepairPending == true }

                assertTrue("The pending repair must be shown", until { noticeVisible() })
                scenario.recreate()
                assertTrue("Recreation must show the still-pending notice", until { noticeVisible() })
                assertTrue(pending())

                scenario.onActivity { activity ->
                    val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                    val host = (0 until root.childCount).map(root::getChildAt).filterIsInstance<ComposeView>().single()
                    root.removeView(host)
                }
                assertTrue("Detaching the notice is not an acknowledgement", pending())
                scenario.recreate()
                assertTrue("The notice must return after host detachment", until { noticeVisible() })
                assertTrue(pending())
                assertTrue(until {
                    val label = find { it.text?.toString() == action } ?: return@until false
                    val button = generateSequence(label) { it.parent }.firstOrNull { it.isClickable } ?: return@until false
                    button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                })
                assertTrue("Only the explicit action clears the pending flag", until { !pending() })
                scenario.recreate()
                assertFalse(pending())
                assertFalse("The acknowledged notice must not return", noticeVisible())
            }
        } finally {
            try {
                previousPending?.let { original ->
                    runBlocking {
                        db.withTransaction {
                            val state = requireNotNull(states.get())
                            states.set(state.copy(dockRepairPending = original))
                        }
                    }
                }
            } finally {
                prefs.edit().apply {
                    if (hadHint) putBoolean("gesture_hint_shown", hint) else remove("gesture_hint_shown")
                }.commit()
            }
        }
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
