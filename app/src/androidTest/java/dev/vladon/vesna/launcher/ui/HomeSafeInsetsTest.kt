package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.DockPadding
import dev.vladon.vesna.launcher.settings.DockPreferences
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.WorkspacePadding
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class HomeSafeInsetsTest {
    @Test
    fun workspacePaddingUpdatesLiveWithoutMovingDockOrSearchAndSurvivesRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(WorkspacePreferences.HOME_PADDING_HORIZONTAL, WorkspacePreferences.HOME_PADDING_VERTICAL,
            WorkspacePreferences.SEARCH_BAR_PLACEMENT)
        val saved = keys.associateWith { raw.getString(it, null) }
        val preferences = WorkspacePreferences(context)
        try {
            preferences.homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE
            preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val search = activity.findViewById<View>(R.id.home_search_action)
                    val density = root.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density).roundToInt()
                    fun layout() {
                        repeat(3) {
                            root.measure(MeasureSpec.makeMeasureSpec(dp(440), MeasureSpec.EXACTLY),
                                MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY))
                            root.layout(0, 0, dp(440), dp(800))
                        }
                    }
                    fun bounds(view: View): Rect = Rect(0, 0, view.width, view.height).also {
                        root.offsetDescendantRectToMyCoords(view, it)
                    }
                    val insets = WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(dp(16), dp(24), dp(16), dp(20))).build()
                    val app = CellContent.App(LauncherApp(AppKey("qa.padding", "Main"), "Padded"))
                    workspace.bind(GridCanvas(4, 4), mapOf(0 to app))
                    activity.updateSystemBarInsets(insets)
                    layout()
                    val beforeDock = bounds(dock)
                    val beforeSearch = bounds(search)
                    val before = bounds(requireNotNull(workspace.findChildForCell(0)))
                    val systemTop = workspace.paddingTop
                    val systemBottom = workspace.paddingBottom
                    preferences.homePadding = WorkspacePadding.LARGE to WorkspacePadding.MEDIUM
                    layout()
                    val after = bounds(requireNotNull(workspace.findChildForCell(0)))
                    assertEquals(beforeDock, bounds(dock))
                    assertEquals(beforeSearch, bounds(search))
                    assertEquals(systemTop, workspace.paddingTop)
                    assertEquals(systemBottom, workspace.paddingBottom)
                    assertTrue(after.width() < before.width())
                    assertTrue(after.top > before.top)
                    assertEquals(app, workspace.contentAt(0))
                    preferences.searchBarPlacement = HomeSearchBarPlacement.OFF
                    layout()
                    assertEquals(24, workspace.workspacePaddingHorizontalDp)
                    assertEquals(8, workspace.workspacePaddingVerticalDp)
                    assertEquals(app, workspace.contentAt(0))
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    assertEquals(24, workspace.workspacePaddingHorizontalDp)
                    assertEquals(8, workspace.workspacePaddingVerticalDp)
                }
            }
        } finally {
            raw.edit().apply {
                for ((key, value) in saved) if (value == null) remove(key) else putString(key, value)
            }.commit()
        }
    }

    @Test
    fun dockPaddingUpdatesLiveAndSurvivesRecreationWithoutChangingHomeBounds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val saved = raw.all.filterKeys { it.startsWith("dock_padding_") }
        val preferences = DockPreferences(raw)
        val updated = DockPadding(false, WorkspacePadding.LARGE, WorkspacePadding.LARGE)
        try {
            preferences.padding = DockPadding()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val search = activity.findViewById<View>(R.id.home_search_action)
                    val density = root.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density).roundToInt()
                    fun layout() {
                        repeat(3) {
                            root.measure(MeasureSpec.makeMeasureSpec(dp(440), MeasureSpec.EXACTLY),
                                MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY))
                            root.layout(0, 0, dp(440), dp(800))
                        }
                    }
                    fun bounds(view: View): Rect = Rect(0, 0, view.width, view.height).also {
                        root.offsetDescendantRectToMyCoords(view, it)
                    }
                    val pins = List(2) {
                        DockPin(it + 1L, LauncherApp(AppKey("qa.dock.padding$it", "Main"), "Pin $it"))
                    }
                    dock.bind(pins.map { DockEntry.App(it) })
                    layout()
                    val child = dock.getChildAt(0)
                    val dockBounds = bounds(dock)
                    val searchBounds = bounds(search)
                    val childBounds = bounds(child)
                    val artworkViews = (0 until dock.childCount).mapNotNull {
                        dock.getChildAt(it).findViewById<View>(R.id.app_icon)
                    }
                    assertTrue(artworkViews.isNotEmpty())
                    val translations = artworkViews.map { it.translationX to it.translationY }
                    preferences.padding = updated
                    assertEquals(updated, dock.dockPadding)
                    layout()
                    assertTrue(artworkViews.withIndex().any { (index, artwork) ->
                        val tile = artwork.parent as View
                        tile.visibility == View.VISIBLE && artwork.visibility == View.VISIBLE &&
                            (kotlin.math.abs(artwork.translationX - translations[index].first) > 0.01f ||
                                kotlin.math.abs(artwork.translationY - translations[index].second) > 0.01f)
                    })
                    assertEquals(dockBounds, bounds(dock))
                    assertEquals(searchBounds, bounds(search))
                    assertEquals(childBounds, bounds(child))
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertEquals(updated, activity.findViewById<DockView>(R.id.dock).dockPadding)
                }
            }
        } finally {
            raw.edit().apply {
                raw.all.keys.filter { it.startsWith("dock_padding_") }.forEach { remove(it) }
                for ((key, value) in saved) {
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
            }.commit()
        }
    }

    @Test
    fun outsideWorkspaceAndDockTilesStayClearOfSideBars() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val dock = activity.findViewById<DockView>(R.id.dock)
                val density = root.resources.displayMetrics.density
                fun dp(value: Int) = (value * density).roundToInt()
                val width = dp(720)
                val height = dp(400)
                val left = dp(54)
                val right = dp(48)
                val pins = List(4) { DockPin(it + 1L, LauncherApp(AppKey("qa.side$it", "Main"), "App $it")) }
                workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(pins.first().app), 3 to CellContent.App(pins.last().app)))
                dock.bind(pins.map { DockEntry.App(it) })
                ViewCompat.dispatchApplyWindowInsets(root, WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(left, 0, right, 0))
                    .build())
                root.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                root.layout(0, 0, width, height)
                for (container in listOf(workspace, dock)) {
                    for (index in 0 until container.childCount) {
                        val tile = container.getChildAt(index)
                        val bounds = Rect(0, 0, tile.width, tile.height)
                        root.offsetDescendantRectToMyCoords(tile, bounds)
                        assertTrue("${tile.contentDescription} in ${container.javaClass.simpleName} overlaps a side bar: $bounds",
                            bounds.left >= left && bounds.right <= width - right)
                    }
                }
            }
        }
    }

    @Test
    fun portraitReservesVisibleControlsAndInsetsDockWithoutShrinkingTargets() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                val content = activity.findViewById<View>(R.id.home_content)
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val dock = activity.findViewById<DockView>(R.id.dock)
                val area = activity.findViewById<View>(R.id.home_dock_area)
                val pages = activity.findViewById<View>(R.id.workspace_page_controls)
                val overlay = activity.findViewById<View>(R.id.workspace_page_decoration)
                fun assertOverlayGeometry() {
                    val workspaceBounds = Rect(0, 0, workspace.width, workspace.height)
                    val overlayBounds = Rect(0, 0, overlay.width, overlay.height)
                    val areaBounds = Rect(0, 0, area.width, area.height)
                    root.offsetDescendantRectToMyCoords(workspace, workspaceBounds)
                    root.offsetDescendantRectToMyCoords(overlay, overlayBounds)
                    root.offsetDescendantRectToMyCoords(area, areaBounds)
                    assertEquals(workspaceBounds.left, overlayBounds.left)
                    assertEquals(workspaceBounds.right, overlayBounds.right)
                    assertEquals(areaBounds.top, overlayBounds.bottom)
                }
                val originalConfig = Configuration(activity.resources.configuration)
                val originalDirection = content.layoutDirection
                val originalPageVisibility = pages.visibility
                val originalDockVisibility = dock.visibility
                val originalCapacity = dock.capacity
                val originalPage = dock.currentPage
                val originalInsets = ViewCompat.getRootWindowInsets(root)
                val density = root.resources.displayMetrics.density
                fun dp(value: Int) = (value * density).roundToInt()
                fun layout(width: Int) {
                    repeat(3) {
                        root.measure(MeasureSpec.makeMeasureSpec(dp(width), MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY))
                        root.layout(0, 0, dp(width), dp(800))
                    }
                }
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(dp(16), dp(24), dp(16), dp(20)))
                    .build()
                val pins = List(8) {
                    DockPin(it + 1L, LauncherApp(AppKey("qa.portrait.inset$it", "Main"), "Pin $it"))
                }
                try {
                    activity.onConfigurationChanged(Configuration(originalConfig).apply {
                        orientation = Configuration.ORIENTATION_PORTRAIT
                    })
                    dock.visibility = View.VISIBLE
                    dock.capacity = 5
                    dock.bind(pins.take(5).map { DockEntry.App(it) })
                    workspace.bind(GridCanvas(4, 4), mapOf(
                        0 to CellContent.App(pins.first().app),
                        15 to CellContent.App(pins.last().app),
                    ))
                    pages.visibility = View.GONE
                    activity.updateSystemBarInsets(insets)
                    for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                        content.layoutDirection = direction
                        layout(440)
                        activity.updateSystemBarInsets(insets)
                        layout(440)
                        assertOverlayGeometry()
                        assertEquals("Hidden controls do not consume a workspace row", area.height, workspace.paddingBottom)
                        assertEquals(dp(10), dock.paddingStart)
                        assertEquals(dp(10), dock.paddingEnd)
                        for (cell in listOf(0, 15)) {
                            val tile = requireNotNull(workspace.findChildForCell(cell))
                            val bounds = Rect(0, 0, tile.width, tile.height)
                            root.offsetDescendantRectToMyCoords(tile, bounds)
                            assertTrue(bounds.left >= dp(16) && bounds.right <= dp(440) - dp(16))
                            assertTrue(bounds.top >= dp(24) && bounds.bottom <= area.top)
                            assertTrue(tile.width >= dp(48) && tile.height >= dp(48))
                        }
                        for (slot in 0 until dock.childCount) {
                            val tile = dock.getChildAt(slot)
                            assertTrue(tile.width >= dp(48))
                            assertEquals(slot, dock.slotAtLocalX((tile.left + tile.right) / 2f))
                        }
                        val first = dock.getChildAt(0)
                        assertEquals(if (direction == View.LAYOUT_DIRECTION_RTL) dock.width - dock.paddingRight else dock.paddingLeft,
                            if (direction == View.LAYOUT_DIRECTION_RTL) first.right else first.left)
                    }
                    pages.visibility = View.VISIBLE
                    activity.updateSystemBarInsets(insets)
                    layout(440)
                    assertOverlayGeometry()
                    assertEquals("Navigation overlays rather than reserves a workspace row",
                        area.height, workspace.paddingBottom)
                    val lastTile = requireNotNull(workspace.findChildForCell(15))
                    val lastBounds = Rect(0, 0, lastTile.width, lastTile.height)
                    root.offsetDescendantRectToMyCoords(lastTile, lastBounds)
                    assertTrue("The last row must remain above the dock area", lastBounds.bottom <= area.top)

                    dock.capacity = 8
                    dock.bind(pins.map { DockEntry.App(it) })
                    activity.updateSystemBarInsets(insets)
                    layout(440)
                    for (slot in 0 until dock.childCount) {
                        assertTrue("A roomy eight-slot dock keeps 48dp targets", dock.getChildAt(slot).width >= dp(48))
                    }
                    layout(320)
                    assertEquals("No decorative inset may shrink an already narrow dock", 0, dock.paddingStart)
                    assertEquals(0, dock.paddingEnd)
                } finally {
                    pages.visibility = originalPageVisibility
                    dock.visibility = originalDockVisibility
                    val state = VesnaApplication.graph(activity).controller.state.value
                    workspace.bind(state.grid, state.workspaceCells, state.isDragPagePreview, state.folderContents)
                    dock.capacity = originalCapacity
                    dock.bind(state.dock.entries, state.folderContents, state.dock.slots)
                    dock.showPage(originalPage)
                    content.layoutDirection = originalDirection
                    activity.onConfigurationChanged(originalConfig)
                    if (originalInsets != null) activity.updateSystemBarInsets(originalInsets)
                    else ViewCompat.requestApplyInsets(root)
                }
            }
        }
    }
}
