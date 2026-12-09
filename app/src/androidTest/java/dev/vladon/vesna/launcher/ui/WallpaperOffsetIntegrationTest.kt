package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.WallpaperScroll
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class WallpaperOffsetIntegrationTest {
    @Test
    fun liveOffsetsFollowDragModeChangesAndCancellationInBothDirections() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(WorkspacePreferences.WALLPAPER_SCROLL, WorkspacePreferences.WALLPAPER_SCROLL_MODE)
        val saved = raw.all.filterKeys { it in keys }
        val preferences = WorkspacePreferences(context)
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val dao = graph.database.workspacePageDao()
        val initial = withTimeout(10_000) { controller.state.first { it.pageIds.isNotEmpty() && !it.isDragPagePreview } }
        var fixturePage: Long? = null
        var failure: Throwable? = null
        try {
            if (initial.pageIds.size < 2) {
                fixturePage = dao.insert(WorkspacePageEntity(rank = dao.getAll().last().rank + 1))
            }
            val pages = withTimeout(10_000) { controller.state.first { it.pageIds.size >= 2 } }.pageIds
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                controller.mainPageId()?.let { main ->
                    withTimeout(10_000) { controller.state.first { it.activePageId == main && !it.isDragPagePreview } }
                }
                controller.selectWorkspacePage(pages.first())
                withTimeout(10_000) {
                    controller.state.first { it.activePageId == pages.first() && it.pageIds == pages && !it.isDragPagePreview }
                    controller.workspacePageVisuals.first { it != null && it.pageIds == pages }
                }
                instrumentation.waitForIdleSync()
                val samples = mutableListOf<Float>()
                var originalDirection = View.LAYOUT_DIRECTION_LTR
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    originalDirection = workspace.layoutDirection
                    activity.wallpaperOffsetObserver = { samples.add(it) }
                }
                try {
                    for (rtl in listOf(false, true)) {
                        val startOffset = if (rtl) 1f else 0f
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            workspace.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                            preferences.wallpaperScroll = WallpaperScroll.OFF
                            preferences.wallpaperScroll = WallpaperScroll.ON
                            assertEquals(startOffset, samples.last(), .001f)
                            samples.clear()
                            val width = workspace.width.toFloat()
                            val start = width * if (rtl) .25f else .75f
                            val delta = width * if (rtl) .4f else -.4f
                            val down = SystemClock.uptimeMillis()
                            fun send(action: Int, x: Float, time: Long) {
                                val event = MotionEvent.obtain(down, time, action, x, workspace.height / 2f, 0)
                                try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
                            }
                            send(MotionEvent.ACTION_DOWN, start, down)
                            try {
                                send(MotionEvent.ACTION_MOVE, start + delta, down + 20)
                                assertTrue("The real drag must send an offset", samples.isNotEmpty())
                                val progress = abs(workspace.pageSwipeContentDelta(delta)) / width
                                val ltrOffset = progress / (pages.size - 1)
                                val onOffset = if (rtl) 1f - ltrOffset else ltrOffset
                                assertEquals(onOffset, samples.last(), .001f)
                                preferences.wallpaperScroll = WallpaperScroll.REVERSE
                                assertEquals(1f - onOffset, samples.last(), .001f)
                                preferences.wallpaperScroll = WallpaperScroll.OFF
                                assertEquals(.5f, samples.last(), .001f)
                                val count = samples.size
                                send(MotionEvent.ACTION_MOVE, start + delta * 1.2f, down + 40)
                                assertEquals("Off must not send drag updates", count, samples.size)
                                preferences.wallpaperScroll = WallpaperScroll.REVERSE
                                val newProgress = abs(workspace.pageSwipeContentDelta(delta * 1.2f)) / width
                                val newOn = if (rtl) 1f - newProgress / (pages.size - 1) else newProgress / (pages.size - 1)
                                assertEquals(1f - newOn, samples.last(), .001f)
                                preferences.wallpaperScroll = WallpaperScroll.ON
                                assertEquals(newOn, samples.last(), .001f)
                                samples.clear()
                            } finally {
                                send(MotionEvent.ACTION_CANCEL, start + delta * 1.2f, down + 60)
                            }
                        }
                        assertTrue("Cancellation must return the wallpaper to the original page", until {
                            var settled = false
                            scenario.onActivity { settled = samples.lastOrNull()?.let { abs(it - startOffset) < .001f } == true }
                            settled
                        })
                    }
                    scenario.onActivity { activity ->
                        samples.clear()
                        activity.onConfigurationChanged(Configuration(activity.resources.configuration))
                    }
                    assertTrue("Configuration relayout must resend the current offset", until {
                        var sent = false
                        scenario.onActivity { sent = samples.lastOrNull()?.let { abs(it - 1f) < .001f } == true }
                        sent
                    })
                } finally {
                    scenario.onActivity { activity ->
                        activity.wallpaperOffsetObserver = null
                        activity.findViewById<WorkspaceView>(R.id.workspace).layoutDirection = originalDirection
                    }
                }
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                try {
                    controller.selectWorkspacePage(initial.activePageId)
                    withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && !it.isDragPagePreview } }
                    fixturePage?.let { assertEquals(1, dao.deleteIfEmpty(it)) }
                } finally {
                    assertTrue(raw.edit().apply {
                        keys.forEach { remove(it) }
                        for ((key, value) in saved) when (value) {
                            is Boolean -> putBoolean(key, value)
                            is String -> putString(key, value)
                        }
                    }.commit())
                }
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(20)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
