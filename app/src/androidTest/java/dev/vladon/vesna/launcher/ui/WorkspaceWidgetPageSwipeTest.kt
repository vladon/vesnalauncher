package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetDao
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.PageTransition
import dev.vladon.vesna.launcher.settings.WorkspacePadding
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.LauncherController
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
open class WorkspaceWidgetPageSwipeTest {
    protected open val inProcessRemoteViews = false

    private class RecordingHost(context: Context) : AppWidgetHostView(context) {
        var lastOptions: Bundle? = null
        override fun updateAppWidgetOptions(options: Bundle) {
            lastOptions = Bundle(options)
        }
    }

    @Test
    fun changingRadiusCancelsCachedWidgetPageAndKeepsTheLiveHost() = runBlocking {
        if (!inProcessRemoteViews) return@runBlocking
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = WorkspacePreferences.WIDGET_CORNER_RADIUS
        val saved = if (raw.contains(key)) raw.getInt(key, 16) else null
        try {
            WorkspacePreferences(context).widgetCornerRadiusDp = 0
            withWidgetPages { scenario, fixture ->
                val swipe = startWidgetSwipe(scenario)
                awaitView(scenario, "The incoming widget was not captured") { activity ->
                    pageLayer(activity)?.let { containsColor(it, incomingColor) } == true
                }
                fun assertSnapshotCorners(activity: HomeActivity, rounded: Boolean) {
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val cell = workspace.findChildForCell(0) as WidgetCellView
                    val host = cell.getChildAt(0) as AppWidgetHostView
                    val background = requireNotNull(host.findViewById<View>(android.R.id.text1))
                    val bounds = Rect(0, 0, background.width, background.height)
                    workspace.offsetDescendantRectToMyCoords(background, bounds)
                    val layer = requireNotNull(pageLayer(activity))
                    if (Build.VERSION.SDK_INT >= 35) {
                        assertTrue(layer.getChildAt(0).isContentSensitive)
                        assertTrue(layer.getChildAt(1).isContentSensitive)
                    }
                    val incoming = ((layer.getChildAt(0) as ImageView).drawable as BitmapDrawable).bitmap
                    val outgoing = ((layer.getChildAt(1) as ImageView).drawable as BitmapDrawable).bitmap
                    assertEquals(if (rounded) Color.TRANSPARENT else incomingColor,
                        incoming.getPixel(bounds.left + 1, bounds.top + 1))
                    assertEquals(incomingColor, incoming.getPixel(bounds.centerX(), bounds.centerY()))
                    val corner = outgoing.getPixel(bounds.left + 1, bounds.top + 1)
                    val center = outgoing.getPixel(bounds.centerX(), bounds.centerY())
                    if (rounded) {
                        assertTrue("Rounded outgoing corner must reveal its underlay", Color.alpha(corner) < 255)
                        assertTrue("Outgoing widget content changed: center=$center underlay=$corner",
                            matchesWidgetPixel(center, outgoingColor, corner))
                    } else {
                        assertEquals("The zero-radius widget must fill its corners", center, corner)
                        // Focus highlights may tint a live widget when the swipe starts.
                        val outside = listOf(
                            (bounds.left - 1) to bounds.centerY(), bounds.right to bounds.centerY(),
                            bounds.centerX() to (bounds.top - 1), bounds.centerX() to bounds.bottom,
                        ).firstOrNull { (x, y) -> x >= cell.left && x < cell.right && y >= cell.top && y < cell.bottom }
                        val underlay = outside?.let { (x, y) -> outgoing.getPixel(x, y) } ?: Color.TRANSPARENT
                        assertTrue("Outgoing widget content changed: center=$center underlay=$underlay",
                            matchesWidgetPixel(center, outgoingColor, underlay))
                    }
                }
                scenario.onActivity { activity ->
                    assertSnapshotCorners(activity, rounded = false)
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val cell = workspace.findChildForCell(0) as WidgetCellView
                    val host = cell.getChildAt(0)
                    assertTrue((host as RecordingHost).lastOptions != null)
                    WorkspacePreferences(activity).widgetCornerRadiusDp = 28
                    assertNull(pageLayer(activity))
                    assertSame(host, cell.getChildAt(0))
                    assertEquals(28, cell.cornerRadiusDp)
                    swipe.send(MotionEvent.ACTION_MOVE, workspace.width * 0.9f)
                    swipe.send(MotionEvent.ACTION_MOVE, workspace.width * 0.1f)
                    assertNull("A stale cached page must not return", pageLayer(activity))
                    swipe.send(MotionEvent.ACTION_UP, workspace.width * 0.1f)
                }
                withTimeout(10_000) {
                    fixture.controller.state.first { it.activePageId == fixture.middle && !it.isDragPagePreview }
                }
                val fresh = startWidgetSwipe(scenario)
                awaitView(scenario, "The updated incoming widget was not captured") { activity ->
                    pageLayer(activity)?.let { containsColor(it, incomingColor) } == true
                }
                scenario.onActivity { activity ->
                    assertSnapshotCorners(activity, rounded = true)
                    fresh.send(MotionEvent.ACTION_CANCEL, fresh.workspace.width * 0.1f)
                }
            }
        } finally {
            raw.edit().apply { if (saved == null) remove(key) else putInt(key, saved) }.commit()
        }
    }

    @Test
    fun changingPaddingCancelsCachedWidgetPageWithoutRevivingIt() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(WorkspacePreferences.HOME_PADDING_HORIZONTAL, WorkspacePreferences.HOME_PADDING_VERTICAL)
        val saved = keys.associateWith { raw.getString(it, null) }
        try {
            WorkspacePreferences(context).homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE
            withWidgetPages { scenario, fixture ->
                val swipe = startWidgetSwipe(scenario)
                awaitView(scenario, "The incoming widget was not visible") { activity ->
                    pageLayer(activity)?.let { containsColor(it, incomingColor) } == true
                }
                scenario.onActivity {
                    WorkspacePreferences(it).homePadding = WorkspacePadding.LARGE to WorkspacePadding.MEDIUM
                    assertNull(pageLayer(it))
                    swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.9f)
                    swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.1f)
                    assertNull("A stale cached page must not reappear", pageLayer(it))
                    swipe.send(MotionEvent.ACTION_UP, swipe.workspace.width * 0.1f)
                }
                withTimeout(10_000) {
                    fixture.controller.state.first { it.activePageId == fixture.middle && !it.isDragPagePreview }
                }
            }
        } finally {
            raw.edit().apply {
                for ((key, value) in saved) if (value == null) remove(key) else putString(key, value)
            }.commit()
        }
    }

    @Test
    fun removingTheVisibleIncomingWidgetCancelsTheHeldSwipe() = runBlocking {
        withWidgetPages { scenario, fixture ->
            val swipe = startWidgetSwipe(scenario)
            awaitView(scenario, "The incoming widget was not visible") { activity ->
                pageLayer(activity)?.let { containsColor(it, incomingColor) } == true
            }
            lateinit var original: View
            lateinit var host: View
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                original = requireNotNull(workspace.findChildForCell(0))
                host = (original as WidgetCellView).getChildAt(0)
            }

            fixture.dao.deleteById(fixture.incoming.id)
            awaitView(scenario, "Removing the incoming widget did not cancel the preview") { pageLayer(it) == null }
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                assertSame(original, workspace.findChildForCell(0))
                assertSame(host, (original as WidgetCellView).getChildAt(0))
                swipe.send(MotionEvent.ACTION_MOVE, workspace.width * 0.9f)
                swipe.send(MotionEvent.ACTION_MOVE, workspace.width * 0.1f)
                assertNull("A cancelled held gesture must not restore its cached page", pageLayer(activity))
                assertFalse("Removed widget pixels must not remain in the live workspace", containsColor(workspace, incomingColor))
                swipe.send(MotionEvent.ACTION_UP, workspace.width * 0.1f)
            }
            withTimeout(10_000) {
                fixture.controller.state.first { it.activePageId == fixture.middle && !it.isDragPagePreview }
            }
        }
    }

    @Test
    fun movingTheVisibleIncomingWidgetCancelsTheHeldSwipe() = runBlocking {
        withWidgetPages { scenario, fixture ->
            val swipe = startWidgetSwipe(scenario)
            awaitView(scenario, "The incoming widget was not visible") { activity ->
                pageLayer(activity)?.let { containsColor(it, incomingColor) } == true
            }
            fixture.dao.updateCell(fixture.incoming.id, 1)
            awaitView(scenario, "Moving the incoming widget did not cancel the preview") { pageLayer(it) == null }
            scenario.onActivity { activity ->
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.9f)
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.1f)
                assertNull("The former widget position must not return on reversal", pageLayer(activity))
                assertFalse(containsColor(swipe.workspace, incomingColor))
                swipe.send(MotionEvent.ACTION_UP, swipe.workspace.width * 0.1f)
            }
            withTimeout(10_000) {
                fixture.controller.state.first { it.activePageId == fixture.middle && !it.isDragPagePreview }
            }
        }
    }

    @Test
    fun replacingAnOffscreenCachedWidgetCannotResurrectItOnReversal() = runBlocking {
        withWidgetPages { scenario, fixture ->
            val swipe = startWidgetSwipe(scenario)
            awaitView(scenario, "The incoming widget was not visible") { activity ->
                pageLayer(activity)?.let { containsColor(it, incomingColor) } == true
            }
            lateinit var layer: FrameLayout
            lateinit var cached: Bitmap
            lateinit var original: View
            scenario.onActivity { activity ->
                layer = requireNotNull(pageLayer(activity))
                cached = ((layer.getChildAt(0) as ImageView).drawable as BitmapDrawable).bitmap
                original = requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0))
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.9f)
            }
            withTimeout(10_000) {
                fixture.controller.state.first { it.isDragPagePreview && it.activePageId == fixture.left }
            }
            awaitView(scenario, "The reverse page was not captured") { activity ->
                pageLayer(activity)?.let { (it.getChildAt(0) as ImageView).drawable != null } == true
            }

            fixture.dao.updateCell(fixture.other.id, 1)
            withTimeout(10_000) {
                fixture.controller.workspacePageVisuals.first { visuals ->
                    (visuals.page(fixture.other.pageId).cells[1] as? CellContent.WidgetCell)?.widget?.id == fixture.other.id
                }
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertSame("A change on an uncaptured page must not cancel the swipe", layer, pageLayer(activity))
                assertSame(original, activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0))
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.1f)
            }
            awaitView(scenario, "The unchanged incoming page was not reused") { activity ->
                val current = pageLayer(activity)
                current != null && current === layer && ((current.getChildAt(0) as ImageView).drawable as? BitmapDrawable)?.bitmap === cached &&
                    containsColor(current, incomingColor)
            }
            scenario.onActivity { swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.9f) }
            withTimeout(10_000) {
                fixture.controller.state.first { it.isDragPagePreview && it.activePageId == fixture.left }
            }
            fixture.database.withTransaction {
                fixture.dao.deleteById(fixture.incoming.id)
                fixture.dao.deleteById(fixture.other.id)
                fixture.dao.insert(fixture.other.copy(id = 0, pageId = fixture.right, cellIndex = 0))
            }
            awaitView(scenario, "Replacing a cached widget did not cancel the preview") { pageLayer(it) == null }
            scenario.onActivity { activity ->
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.1f)
                assertNull("The old cached widget must not reappear on reversal", pageLayer(activity))
                assertFalse(containsColor(swipe.workspace, incomingColor))
                swipe.send(MotionEvent.ACTION_UP, swipe.workspace.width * 0.1f)
            }
            withTimeout(10_000) {
                fixture.controller.state.first { it.activePageId == fixture.middle && !it.isDragPagePreview }
            }

            scenario.onActivity {
                swipe.send(MotionEvent.ACTION_DOWN, swipe.workspace.width * 0.5f)
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.1f)
                swipe.send(MotionEvent.ACTION_UP, swipe.workspace.width * 0.1f)
            }
            withTimeout(10_000) {
                fixture.controller.state.first { it.activePageId == fixture.right && !it.isDragPagePreview }
            }
            var observation = ""
            try {
                awaitView(scenario, "A fresh swipe did not show the replacement widget") { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val cell = workspace.findChildForCell(0) as? WidgetCellView
                    val host = cell?.getChildAt(0) as? AppWidgetHostView
                    val background = host?.findViewById<View>(android.R.id.text1)
                    val color = (background?.background as? ColorDrawable)?.color
                    observation = "suppressed=${workspace.suppressPageDrawing}, cell=$cell, hostId=${host?.appWidgetId}, color=$color, size=${background?.width}x${background?.height}"
                    !workspace.suppressPageDrawing && host?.appWidgetId == fixture.other.appWidgetId &&
                        color == replacementColor && background != null && background.width > 0 && background.height > 0
                }
            } catch (error: AssertionError) {
                throw AssertionError("A fresh swipe did not show the replacement widget: $observation", error)
            }
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val cell = workspace.findChildForCell(0) as WidgetCellView
                val host = cell.getChildAt(0) as AppWidgetHostView
                val background = requireNotNull(host.findViewById<View>(android.R.id.text1))
                val bounds = Rect(0, 0, background.width, background.height)
                workspace.offsetDescendantRectToMyCoords(background, bounds)
                val live = workspace.capturePageBitmap()
                val original = background.background
                val withoutWidgetColor = try {
                    background.background = ColorDrawable(Color.TRANSPARENT)
                    workspace.capturePageBitmap()
                } finally {
                    background.background = original
                }
                try {
                    val center = live.getPixel(bounds.centerX(), bounds.centerY())
                    val overlay = withoutWidgetColor.getPixel(bounds.centerX(), bounds.centerY())
                    assertTrue("Replacement pixels=$center overlay=$overlay", matchesWidgetPixel(center, replacementColor, overlay))
                    assertFalse("Old widget pixels must not return", containsColor(workspace, incomingColor))
                    assertEquals(fixture.other.appWidgetId, host.appWidgetId)
                    assertEquals(1, workspace.childCount)
                } finally {
                    live.recycle()
                    withoutWidgetColor.recycle()
                }
            }
        }
    }

    @Test
    fun changingTheOutgoingWidgetCancelsWithoutReplacingItsLiveHost() = runBlocking {
        withWidgetPages { scenario, fixture ->
            val swipe = startWidgetSwipe(scenario)
            awaitView(scenario, "The incoming widget was not visible") { activity ->
                pageLayer(activity)?.let { containsColor(it, incomingColor) } == true
            }
            lateinit var original: WidgetCellView
            lateinit var host: View
            scenario.onActivity { activity ->
                original = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0) as WidgetCellView
                host = original.getChildAt(0)
            }

            fixture.dao.updateCell(fixture.outgoing.id, 1)
            awaitView(scenario, "Changing the outgoing page did not cancel the preview") { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                pageLayer(activity) == null && workspace.findChildForCell(1) === original
            }
            scenario.onActivity { activity ->
                assertSame(host, original.getChildAt(0))
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.9f)
                swipe.send(MotionEvent.ACTION_MOVE, swipe.workspace.width * 0.1f)
                assertNull(pageLayer(activity))
                swipe.send(MotionEvent.ACTION_UP, swipe.workspace.width * 0.1f)
            }
            withTimeout(10_000) {
                fixture.controller.state.first { it.activePageId == fixture.middle && !it.isDragPagePreview }
            }
        }
    }

    private data class WidgetSwipePages(
        val left: Long,
        val middle: Long,
        val right: Long,
        val outgoing: WidgetEntity,
        val incoming: WidgetEntity,
        val other: WidgetEntity,
        val database: LauncherDatabase,
        val dao: WidgetDao,
        val controller: LauncherController,
    )

    private suspend fun withWidgetPages(test: suspend (ActivityScenario<HomeActivity>, WidgetSwipePages) -> Unit) {
        assumeTrue(
            "Widget fixture binding requires explicit user consent; the opt-in flag does not grant consent",
            InstrumentationRegistry.getArguments().getString("widgetFixtureBindingConsent") == "confirmed",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val database = graph.database
        val pages = database.workspacePageDao()
        val dao = database.widgetDao()
        val host = graph.widgetHostManager
        val manager = AppWidgetManager.getInstance(context)
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val transitionKey = WorkspacePreferences.PAGE_TRANSITION
        val hadTransition = preferences.contains(transitionKey)
        val oldTransition = preferences.getString(transitionKey, null)
        val initial = withTimeout(10_000) { controller.state.first { it.pageIds.isNotEmpty() } }
        val fixturePages = mutableListOf<Long>()
        val widgetIds = mutableListOf<Int>()
        val ownedWidgets = mutableListOf<WidgetEntity>()
        val widgetColors = mutableMapOf<Int, Int>()
        try {
            WorkspacePreferences(context).pageTransition = PageTransition.SIMPLE
            database.withTransaction {
                val rank = pages.getAll().last().rank
                repeat(4) { index -> fixturePages += pages.insert(WorkspacePageEntity(rank = rank + index + 1)) }
            }
            val provider = ComponentName(context, WidgetFixtureProvider::class.java)
            suspend fun createWidget(color: Int, page: Long): WidgetEntity {
                val serial = context.getSystemService(UserManager::class.java)
                    .getSerialNumberForUser(Process.myUserHandle())
                val pending = requireNotNull(host.begin(provider, page, 0, 1, 1, serial, grid = controller.state.value.grid))
                try {
                    widgetIds += pending.appWidgetId
                    widgetColors[pending.appWidgetId] = color
                    assertTrue(
                        "The real fixture widget is not permitted to bind; obtain user consent and use the system binding flow before this test",
                        manager.bindAppWidgetIdIfAllowed(pending.appWidgetId, provider),
                    )
                    if (!inProcessRemoteViews) manager.updateAppWidget(pending.appWidgetId, widgetViews(color))
                    host.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.READY)
                    assertTrue(host.complete(pending.token))
                    return dao.all().first { it.appWidgetId == pending.appWidgetId }.also { ownedWidgets += it }
                } catch (error: Throwable) {
                    host.cancel(pending.token)
                    throw error
                }
            }
            val outgoing = createWidget(outgoingColor, fixturePages[1])
            val incoming = createWidget(incomingColor, fixturePages[2])
            val other = createWidget(replacementColor, fixturePages[3])
            val fixture = WidgetSwipePages(fixturePages[0], fixturePages[1], fixturePages[2],
                outgoing, incoming, other, database, dao, controller)

            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                // These bound host IDs use views that receive in-process RemoteViews.
                if (inProcessRemoteViews) {
                    val info = requireNotNull(
                        manager.getInstalledProvidersForPackage(context.packageName, Process.myUserHandle())
                            .firstOrNull { it.provider == provider }
                    ) { "The app's debug widget fixture provider must be installed" }
                    scenario.onActivity { activity ->
                        val createHostView: (Int) -> View? = { id ->
                            widgetColors[id]?.let { color ->
                                RecordingHost(activity).apply {
                                    setAppWidget(id, info)
                                    updateAppWidget(widgetViews(color))
                                }
                            }
                        }
                        activity.pagePreviewWidgetViewProvider = createHostView
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        workspace.widgetViewProvider = { widget -> createHostView(widget.appWidgetId) }
                    }
                }
                controller.selectWorkspacePage(fixture.middle)
                withTimeout(10_000) {
                    controller.state.first { state ->
                        state.activePageId == fixture.middle && !state.isDragPagePreview &&
                            (state.workspaceCells[0] as? CellContent.WidgetCell)?.widget?.id == outgoing.id
                    }
                }
                awaitView(scenario, "The outgoing platform widget was not bound") { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val cell = workspace.findChildForCell(0) as? WidgetCellView
                    workspace.width > 0 && workspace.height > 0 && cell != null && cell.childCount == 1 &&
                        cell.getChildAt(0) is android.appwidget.AppWidgetHostView
                }
                test(scenario, fixture)
            }
        } finally {
            try {
                database.withTransaction {
                    dao.all().filter { it.pageId in fixturePages }.forEach { dao.deleteById(it.id) }
                }
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && !it.isDragPagePreview } }
                fixturePages.forEach { assertEquals(1, pages.deleteIfEmpty(it)) }
            } finally {
                ownedWidgets.forEach(host::release)
                preferences.edit().apply {
                    if (hadTransition) putString(transitionKey, oldTransition) else remove(transitionKey)
                }.apply()
            }
        }
    }

    private fun widgetViews(color: Int): RemoteViews =
        RemoteViews("android", android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "")
            setInt(android.R.id.text1, "setBackgroundColor", color)
        }

    private fun startWidgetSwipe(scenario: ActivityScenario<HomeActivity>): TouchStream {
        lateinit var swipe: TouchStream
        scenario.onActivity { activity ->
            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
            workspace.layoutDirection = View.LAYOUT_DIRECTION_LTR
            swipe = TouchStream(workspace)
            swipe.send(MotionEvent.ACTION_DOWN, workspace.width * 0.5f)
            swipe.send(MotionEvent.ACTION_MOVE, workspace.width * 0.1f)
        }
        return swipe
    }

    private fun pageLayer(activity: HomeActivity): FrameLayout? {
        val home = activity.findViewById<FrameLayout>(R.id.home_content)
        return (0 until home.childCount).asSequence().map { home.getChildAt(it) }
            .filterIsInstance<FrameLayout>()
            .firstOrNull { it.childCount == 2 && it.getChildAt(0) is ImageView && it.getChildAt(1) is ImageView }
    }

    private fun matchesWidgetPixel(actual: Int, color: Int, overlay: Int): Boolean {
        val composited = ColorUtils.compositeColors(overlay, color)
        return actual == color || (Color.alpha(actual) == Color.alpha(composited) &&
            kotlin.math.abs(Color.red(actual) - Color.red(composited)) <= 1 &&
            kotlin.math.abs(Color.green(actual) - Color.green(composited)) <= 1 &&
            kotlin.math.abs(Color.blue(actual) - Color.blue(composited)) <= 1)
    }

    private fun containsColor(view: View, color: Int): Boolean {
        if (view.width <= 0 || view.height <= 0) return false
        val bitmap = Bitmap.createBitmap((view.width / 4).coerceAtLeast(1), (view.height / 4).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bitmap)
            canvas.scale(bitmap.width.toFloat() / view.width, bitmap.height.toFloat() / view.height)
            view.draw(canvas)
            (0 until bitmap.height).any { y -> (0 until bitmap.width).any { x -> bitmap.getPixel(x, y) == color } }
        } finally {
            bitmap.recycle()
        }
    }

    private fun awaitView(scenario: ActivityScenario<HomeActivity>, message: String, predicate: (HomeActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        var ready = false
        while (!ready && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { ready = predicate(it) }
            if (!ready) SystemClock.sleep(30)
        }
        assertTrue(message, ready)
    }

    private class TouchStream(val workspace: WorkspaceView) {
        private var downTime = 0L
        private var eventTime = 0L

        fun send(action: Int, x: Float) {
            if (action == MotionEvent.ACTION_DOWN) {
                downTime = SystemClock.uptimeMillis()
                eventTime = downTime
            } else {
                eventTime += 20
            }
            val event = MotionEvent.obtain(downTime, eventTime, action, x, workspace.height / 2f, 0)
            try {
                workspace.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    private companion object {
        val outgoingColor = Color.rgb(13, 162, 220)
        val incomingColor = Color.rgb(221, 18, 135)
        val replacementColor = Color.rgb(25, 204, 74)
    }
}
