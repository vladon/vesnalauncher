package dev.vladon.vesna.launcher.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.FocusFinder
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.WorkspacePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WorkspaceFractionalPositionTest {
    @Test
    fun portraitSubgridUsesTheFullSafeCellsAndKeepsLabelsReadable() {
        val check = FutureTask<Unit> {
            val base = InstrumentationRegistry.getInstrumentation().targetContext
            val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_PORTRAIT
                densityDpi = 420
                fontScale = 1f
            })
            val workspace = WorkspaceView(context).apply { setPadding(0, 136, 0, 500) }
            val photos = CellContent.App(LauncherApp(AppKey("qa.photos", "Main"), "Photos"), pinId = 1)
            val settings = CellContent.App(LauncherApp(AppKey("qa.settings", "Main"), "Nova Settings"), 0f, 1.5f, 2)
            val gmail = CellContent.App(LauncherApp(AppKey("qa.gmail", "Main"), "Gmail"), 1f, 1.5f, 3)
            workspace.bind(GridCanvas(4, 4, subgrid = true), mapOf(2 to photos, 4 to settings, 5 to gmail))
            val minTarget = (48 * context.resources.displayMetrics.density + 0.5f).toInt()
            for (rtl in listOf(false, true)) {
                workspace.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                workspace.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY))
                workspace.layout(0, 0, 1080, 2400)
                val photoTile = requireNotNull(workspace.findChildForCell(2))
                val settingsTile = requireNotNull(workspace.findChildForCell(4))
                val gmailTile = requireNotNull(workspace.findChildForCell(5))
                assertEquals(if (rtl) 270 else 540, photoTile.left)
                assertEquals(136, photoTile.top)
                assertEquals(270, photoTile.width)
                assertEquals(441, photoTile.height)
                assertEquals(if (rtl) 810 else 0, settingsTile.left)
                assertEquals(if (rtl) 540 else 270, gmailTile.left)
                assertTrue(abs(settingsTile.top - 797) <= 1)
                assertEquals(settingsTile.top, gmailTile.top)
                for ((cell, content) in mapOf(2 to photos, 4 to settings, 5 to gmail)) {
                    val tile = requireNotNull(workspace.findChildForCell(cell))
                    assertTrue(tile.width >= minTarget && tile.height >= minTarget)
                    val x = (tile.left + tile.right) / 2f
                    val y = (tile.top + tile.bottom) / 2f
                    assertEquals(cell to content, workspace.contentAtLocal(x, y))
                    assertEquals(workspace.positionOf(cell), workspace.positionAtLocal(x, y))
                }
                val label = settingsTile.findViewById<TextView>(R.id.app_label)
                assertEquals("Nova Settings", label.text.toString())
                assertEquals("The full-width cell must not ellipsize the label", 0, label.layout.getEllipsisCount(0))
            }
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(check)
        check.get()
    }

    @Test
    fun exactPositionsDriveLayoutHitTestingAndSnapping() = withWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        fun app(name: String, id: Long, x: Float? = null, y: Float? = null) =
            CellContent.App(LauncherApp(AppKey("qa.$name", "Main"), name), x, y, id)
        val cells = mapOf(
            2 to app("Photos", 1),
            4 to app("NovaSettings", 2, 0f, 1.5f),
            5 to app("Gmail", 3, 1f, 1.5f),
            10 to CellContent.FolderCell(Folder(8, "Folder", 10, exactX = 2f, exactY = 2.5f), 2),
        )
        view.bind(geometry, cells)
        layOut(view)
        val photos = requireNotNull(view.findChildForCell(2))
        val settings = requireNotNull(view.findChildForCell(4))
        val gmail = requireNotNull(view.findChildForCell(5))
        val folder = requireNotNull(view.findChildForCell(10))
        val gutter = if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            (8 * view.resources.displayMetrics.density).toInt() else 0
        val cellHeight = (view.height - view.paddingTop - view.paddingBottom - 2 * gutter) / geometry.rows
        assertTrue(abs(settings.top - photos.top - 1.5f * cellHeight) <= 1f)
        assertEquals(settings.top, gmail.top)
        assertTrue(abs(folder.top - photos.top - 2.5f * cellHeight) <= 1f)
        assertTrue(if (rtl) settings.left > gmail.left else settings.left < gmail.left)
        for ((cell, content) in cells) {
            val tile = requireNotNull(view.findChildForCell(cell))
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            assertEquals(cell to content, view.contentAtLocal(x, y))
            assertEquals(view.positionOf(cell), view.positionAtLocal(x, y))
        }
        val centerX = (settings.left + settings.right) / 2f
        val centerY = (settings.top + settings.bottom) / 2f + 1f
        val oldTop = settings.top
        assertEquals(WorkspacePosition(0f, 1.5f), view.positionAtLocal(centerX, centerY))
        view.bind(geometry.copy(subgrid = false), cells)
        layOut(view)
        assertTrue(abs(oldTop - requireNotNull(view.findChildForCell(4)).top - 0.5f * cellHeight) <= 1f)
        assertEquals(WorkspacePosition(0f, 2f), view.positionAtLocal(centerX, centerY))
    }

    @Test
    fun togglingSubgridProjectsSavedPositionsWithoutChangingThem() = withAttachedWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        val app = CellContent.App(LauncherApp(AppKey("qa.toggle", "Main"), "App"), 0.5f, 0.5f, 1)
        val folder = CellContent.FolderCell(Folder(2, "Folder", 6, exactX = 2.5f, exactY = 1.5f), 2)
        val widget = CellContent.WidgetCell(WidgetEntity(
            id = 3, appWidgetId = 4, providerPackage = "qa.widget", providerClass = "Widget",
            pageId = 1, cellIndex = 12, spanX = 2, spanY = 1,
        ))
        val cells: Map<Int, CellContent> = mapOf(0 to app, 6 to folder, 12 to widget)
        view.reservedCellsMask = (1L shl 12) or (1L shl 13)
        var appClicks = 0
        var folderClicks = 0
        view.onAppClick = { assertSame(app.app, it); appClicks++ }
        view.onCellClick = { assertSame(folder, it); folderClicks++ }

        val originalChildren = mutableMapOf<Int, View>()
        val originalBounds = mutableMapOf<Int, Rect>()
        for ((stage, enabled) in listOf(true, false, true).withIndex()) {
            view.bind(geometry.copy(subgrid = enabled), cells)
            layOut(view)
            val gutter = if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                (8 * view.resources.displayMetrics.density).toInt() else 0
            val gridLeft = view.paddingLeft + gutter
            val gridTop = view.paddingTop + gutter
            val cellWidth = (view.width - view.paddingLeft - view.paddingRight - 2 * gutter) / geometry.columns
            val cellHeight = (view.height - view.paddingTop - view.paddingBottom - 2 * gutter) / geometry.rows
            fun point(x: Float, y: Float): Pair<Float, Float> =
                (gridLeft + (if (rtl) geometry.columns - x else x) * cellWidth) to (gridTop + y * cellHeight)

            assertSame(app, view.contentAt(0))
            assertSame(folder, view.contentAt(6))
            assertSame(widget, view.contentAt(12))
            assertEquals(0.5f, app.exactX!!, 0f)
            assertEquals(0.5f, app.exactY!!, 0f)
            assertEquals(2.5f, folder.folder.exactX!!, 0f)
            assertEquals(1.5f, folder.folder.exactY!!, 0f)
            assertEquals(if (enabled) WorkspacePosition(0.5f, 0.5f) else WorkspacePosition(0f, 0f), view.positionOf(0))
            assertEquals(if (enabled) WorkspacePosition(2.5f, 1.5f) else WorkspacePosition(2f, 1f), view.positionOf(6))
            assertEquals(WorkspacePosition(0f, 3f), view.positionOf(12))

            for (cell in cells.keys) {
                val tile = requireNotNull(view.findChildForCell(cell))
                val bounds = Rect(tile.left, tile.top, tile.right, tile.bottom)
                if (stage == 0) {
                    originalChildren[cell] = tile
                    originalBounds[cell] = bounds
                } else {
                    assertSame(originalChildren[cell], tile)
                    val original = originalBounds.getValue(cell)
                    if (stage == 1 && cell != 12) {
                        assertTrue(abs(bounds.left - original.left - (if (rtl) 0.5f else -0.5f) * cellWidth) <= 1f)
                        assertTrue(abs(bounds.top - original.top + 0.5f * cellHeight) <= 1f)
                        assertEquals(original.width(), bounds.width())
                        assertEquals(original.height(), bounds.height())
                    } else {
                        assertEquals(original, bounds)
                    }
                }
                if (cell != 12) {
                    val accessibilityBounds = Rect()
                    val node = tile.createAccessibilityNodeInfo()
                    try {
                        node.getBoundsInScreen(accessibilityBounds)
                        val location = IntArray(2)
                        tile.getLocationOnScreen(location)
                        assertEquals(Rect(location[0], location[1], location[0] + tile.width, location[1] + tile.height), accessibilityBounds)
                        assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                    } finally {
                        node.recycle()
                    }
                }
            }

            val appTile = originalChildren.getValue(0)
            val folderTile = originalChildren.getValue(6)
            originalChildren.getValue(12).isFocusable = false
            appTile.isFocusable = true
            folderTile.isFocusable = true
            appTile.isFocusableInTouchMode = true
            folderTile.isFocusableInTouchMode = true
            if (stage == 0) assertTrue(appTile.requestFocus()) else assertTrue(appTile.isFocused)
            assertSame(folderTile, FocusFinder.getInstance().findNextFocus(
                view, appTile, if (rtl) View.FOCUS_LEFT else View.FOCUS_RIGHT,
            ))
            assertEquals(0f, appTile.translationX, 0f)
            assertEquals(0f, appTile.translationY, 0f)

            var touched: Int? = null
            for (cell in listOf(0, 6)) {
                originalChildren.getValue(cell).setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) touched = cell
                    false
                }
            }
            fun assertHit(x: Float, y: Float, expected: Int?) {
                val (px, py) = point(x, y)
                assertEquals(expected?.let { it to cells.getValue(it) }, view.contentAtLocal(px, py))
                touched = null
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL)) {
                    val event = MotionEvent.obtain(now, now, action, px, py, 0)
                    try { view.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                assertEquals(expected, touched)
            }
            assertHit(0.25f, 0.25f, if (enabled) null else 0)
            assertHit(1.25f, 1.25f, if (enabled) 0 else null)
            assertHit(2.25f, 1.25f, if (enabled) null else 6)
            assertHit(3.25f, 2.25f, if (enabled) 6 else null)
            val (widgetX, widgetY) = point(0.5f, 3.5f)
            assertEquals(12 to widget, view.contentAtLocal(widgetX, widgetY))
            if (!enabled) {
                val (oldAppX, oldAppY) = point(1.25f, 1.25f)
                assertNull(view.folderDropTarget(oldAppX, oldAppY))
                assertNull(view.folderDropTarget(widgetX, widgetY))
                val (freeX, freeY) = point(3.5f, 0.5f)
                assertEquals(3, view.folderDropTarget(freeX, freeY))
            }
            assertTrue(appTile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
            assertTrue(folderTile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
            assertEquals(stage + 1, appClicks)
            assertEquals(stage + 1, folderClicks)

            if (stage == 0) {
                view.showSubgridPreview(WorkspacePosition(1f, 1f), mapOf(0 to WorkspacePosition(1f, 1f)))
                assertEquals((if (rtl) -0.5f else 0.5f) * cellWidth, appTile.translationX, 0.01f)
                assertEquals(0.5f * cellHeight, appTile.translationY, 0.01f)
            }
        }
    }

    @Test
    fun offLatticeGroupingUsesExactCentersWithoutExpandingHitZones() = withWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        val app = CellContent.App(LauncherApp(AppKey("qa.offgrid", "Main"), "App"), 0.25f, 1.5f, 1)
        val folder = CellContent.FolderCell(Folder(2, "Folder", 6, exactX = 2.25f, exactY = 1.25f), 2)
        view.bind(geometry, mapOf(4 to app, 6 to folder))
        layOut(view)
        val gutter = if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            (8 * view.resources.displayMetrics.density).toInt() else 0
        val left = view.paddingLeft + gutter
        val top = view.paddingTop + gutter
        val cellW = (view.width - view.paddingLeft - view.paddingRight - 2 * gutter) / geometry.columns
        val cellH = (view.height - view.paddingTop - view.paddingBottom - 2 * gutter) / geometry.rows
        fun groupAt(x: Float, y: Float): Pair<Int, CellContent>? =
            view.positionAtLocal(x, y)?.let { view.subgridContentAtLocal(x, y, it) }
        for ((cell, content) in mapOf(4 to app, 6 to folder)) {
            val tile = requireNotNull(view.findChildForCell(cell))
            val x = (tile.left + tile.right) / 2f
            val y = (tile.top + tile.bottom) / 2f
            val group = requireNotNull(groupAt(x, y))
            assertEquals(cell to content, group)
            assertEquals(if (cell == 4) WorkspacePosition(0.25f, 1.5f) else WorkspacePosition(2.25f, 1.25f),
                view.positionOf(group.first))
            assertNotEquals(view.positionOf(cell), view.positionAtLocal(x, y))
            for (sign in listOf(-1, 1)) {
                assertEquals(cell to content, groupAt(x + sign * 0.24f * cellW, y))
                assertEquals(cell to content, groupAt(x, y + sign * 0.24f * cellH))
                assertNull(groupAt(x + sign * 0.26f * cellW, y))
                assertNull(groupAt(x, y + sign * 0.26f * cellH))
            }
        }
        val startX = if (rtl) (left + geometry.columns * cellW - 1).toFloat() else left + 1f
        val appTile = requireNotNull(view.findChildForCell(4))
        assertNull(groupAt(startX, (appTile.top + appTile.bottom) / 2f))
        val edgeApp = CellContent.App(LauncherApp(AppKey("qa.edge", "Main"), "Edge"), 0f, 1.25f, 3)
        view.bind(geometry, mapOf(4 to edgeApp))
        layOut(view)
        val edgeTile = requireNotNull(view.findChildForCell(4))
        assertEquals(4 to edgeApp, groupAt(startX, (edgeTile.top + edgeTile.bottom) / 2f))
        val lattice = CellContent.App(LauncherApp(AppKey("qa.lattice", "Main"), "Lattice"), 0.5f, 1.5f, 6)
        view.bind(geometry, mapOf(4 to lattice))
        layOut(view)
        val latticeTile = requireNotNull(view.findChildForCell(4))
        val latticeX = (latticeTile.left + latticeTile.right) / 2f
        val latticeY = (latticeTile.top + latticeTile.bottom) / 2f
        for (sign in listOf(-1, 1)) {
            assertEquals(4 to lattice, groupAt(latticeX + sign * 0.24f * cellW, latticeY))
            assertEquals(4 to lattice, groupAt(latticeX, latticeY + sign * 0.24f * cellH))
            assertNull(groupAt(latticeX + sign * 0.26f * cellW, latticeY))
            assertNull(groupAt(latticeX, latticeY + sign * 0.26f * cellH))
        }
        val first = CellContent.App(LauncherApp(AppKey("qa.first", "Main"), "First"), 0.875f, 1.5f, 4)
        val second = CellContent.App(LauncherApp(AppKey("qa.second", "Main"), "Second"), 1.125f, 1.5f, 5)
        view.bind(geometry, mapOf(4 to first, 5 to second))
        layOut(view)
        val ambiguousX = left + (if (rtl) 2.5f else 1.5f) * cellW
        assertNull(groupAt(ambiguousX, top + 2f * cellH))
        val widget = CellContent.WidgetCell(WidgetEntity(
            appWidgetId = 8, providerPackage = "qa.widget", providerClass = "Widget",
            pageId = 1, cellIndex = 0, spanX = 1, spanY = 1,
        ))
        view.bind(geometry, mapOf(0 to widget))
        layOut(view)
        val widgetX = left + (if (rtl) 3.5f else 0.5f) * cellW
        assertNull(groupAt(widgetX, top + 0.5f * cellH))
    }

    @Test
    fun paddedEdgesAndFractionalPlacementShareGridGeometryInBothDirections() = withWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        val app = CellContent.App(LauncherApp(AppKey("qa.padded", "Main"), "Padded"), 0.5f, 1.5f, 7)
        view.bind(geometry, mapOf(4 to app))
        val density = view.resources.displayMetrics.density
        val gutter = if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) (8 * density).toInt() else 0
        for ((horizontal, vertical) in listOf(0 to 0, 4 to 24, 8 to 4, 12 to 8, 16 to 12, 24 to 16)) {
            view.setWorkspacePadding(horizontal, vertical)
            layOut(view)
            val left = view.paddingLeft + gutter + (horizontal * density).roundToInt()
            val top = view.paddingTop + gutter + (vertical * density).roundToInt()
            val cellW = (view.width - view.paddingLeft - view.paddingRight - 2 * (left - view.paddingLeft)) / geometry.columns
            val cellH = (view.height - view.paddingTop - view.paddingBottom - 2 * (top - view.paddingTop)) / geometry.rows
            assertNull(view.cellAtLocal(left - 0.25f, top + cellH / 2f))
            assertNull(view.cellAtLocal((left + geometry.columns * cellW).toFloat(), top + cellH / 2f))
            assertNull(view.cellAtLocal(left + cellW / 2f, top - 0.25f))
            assertNull(view.cellAtLocal(left + cellW / 2f, (top + geometry.rows * cellH).toFloat()))
            assertEquals(if (rtl) 3 else 0, view.cellAtLocal(left + cellW / 2f, top + cellH / 2f))
            assertEquals(if (rtl) 0 else 3, view.cellAtLocal(left + 3.5f * cellW, top + cellH / 2f))
            val tile = requireNotNull(view.findChildForCell(4))
            val centerX = (tile.left + tile.right) / 2f
            val centerY = (tile.top + tile.bottom) / 2f
            assertEquals(WorkspacePosition(0.5f, 1.5f), view.positionAtLocal(centerX, centerY))
            assertEquals(4 to app, view.contentAtLocal(centerX, centerY))
            val expandIcon = gutter != 0 && view.resources.configuration.fontScale * view.labelFontScalePercent <= 100f &&
                cellH >= (48 * density + 0.5f).toInt()
            val innerY = if (gutter != 0 && !expandIcon) (4 * density).toInt() else 0
            assertEquals(top + (1.5f * cellH).roundToInt() + innerY, tile.top)
            view.showSubgridPreview(WorkspacePosition(1f, 2f), mapOf(4 to WorkspacePosition(1f, 2f)))
            assertEquals((if (rtl) -0.5f else 0.5f) * cellW, tile.translationX, 0.01f)
            assertEquals(0.5f * cellH, tile.translationY, 0.01f)
            view.showSubgridPreview(null)
        }
    }

    @Test
    fun tinyPaddedWindowsKeepValidCellsInsideTheirAvailableArea() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val check = FutureTask<Unit> {
            val base = instrumentation.targetContext
            for (orientation in listOf(Configuration.ORIENTATION_PORTRAIT, Configuration.ORIENTATION_LANDSCAPE)) {
                val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                    this.orientation = orientation
                })
                val view = WorkspaceView(context).apply {
                    setPadding(1, 2, 3, 4)
                    setWorkspacePadding(24, 24)
                }
                val geometry = GridCanvas(4, 4)
                view.bind(geometry, (0 until geometry.capacity).associateWith {
                    CellContent.App(LauncherApp(AppKey("qa.tiny$it", "Main"), "Tile $it"))
                })
                view.measure(View.MeasureSpec.makeMeasureSpec(64, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(72, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, 64, 72)
                for (cell in 0 until geometry.capacity) {
                    val tile = requireNotNull(view.findChildForCell(cell))
                    assertTrue(tile.width > 0 && tile.height > 0)
                    assertTrue(tile.left >= 1 && tile.right <= 61 && tile.top >= 2 && tile.bottom <= 68)
                    assertEquals(cell, view.cellAtLocal((tile.left + tile.right) / 2f, (tile.top + tile.bottom) / 2f))
                }
            }
        }
        instrumentation.runOnMainSync(check)
        check.get()
    }

    @Test
    fun previewAndRebindPreserveTileIdentityAndFocus() = withWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        val first = CellContent.App(LauncherApp(AppKey("qa.first", "Main"), "First"), pinId = 11)
        val second = CellContent.App(LauncherApp(AppKey("qa.second", "Main"), "Second"), pinId = 12)
        view.bind(geometry, mapOf(0 to first, 4 to second))
        layOut(view)
        val original = requireNotNull(view.findChildForCell(4))
        val focused = original.requestFocus()
        val gutter = if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            (8 * view.resources.displayMetrics.density).toInt() else 0
        val cellWidth = (view.width - view.paddingLeft - view.paddingRight - 2 * gutter) / geometry.columns
        val cellHeight = (view.height - view.paddingTop - view.paddingBottom - 2 * gutter) / geometry.rows
        view.showSubgridPreview(WorkspacePosition(0f, 0.5f), mapOf(4 to WorkspacePosition(0.5f, 1.5f)))
        assertEquals(cellHeight * 0.5f, original.translationY, 0.01f)
        assertEquals(cellWidth * (if (rtl) -0.5f else 0.5f), original.translationX, 0.01f)
        view.showSubgridPreview(null)
        assertEquals(0f, original.translationY, 0.01f)
        assertEquals(0f, original.translationX, 0.01f)
        view.bind(geometry, mapOf(0 to first, 4 to second.copy(exactX = 0f, exactY = 1.5f)))
        layOut(view)
        assertSame(original, view.findChildForCell(4))
        view.bind(geometry, mapOf(0 to first, 8 to second.copy(exactX = 0f, exactY = 2f)))
        layOut(view)
        assertSame(original, view.findChildForCell(8))
        if (focused) assertTrue(original.hasFocus())
    }

    @Test
    fun spanningWidgetUsesReadingStartCoordinates() = withWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        val widget = WidgetEntity(
            id = 41, appWidgetId = 8, providerPackage = "qa.widget", providerClass = "Widget",
            pageId = 1, cellIndex = 0, spanX = 2, spanY = 1,
        )
        val content = CellContent.WidgetCell(widget)
        val app = CellContent.App(LauncherApp(AppKey("qa.widget.neighbour", "Main"), "Neighbour"))
        view.bind(geometry, mapOf(0 to content, 2 to app))
        layOut(view)
        val tile = requireNotNull(view.findChildForCell(0))
        val neighbour = requireNotNull(view.findChildForCell(2))
        assertTrue(if (rtl) tile.left >= neighbour.right else tile.right <= neighbour.left)
        assertEquals(0 to content, view.contentAtLocal((tile.left + tile.right) / 2f, (tile.top + tile.bottom) / 2f))
    }

    @Test
    fun fractionalHighlightMatchesTheFullTargetRectangle() = withWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        view.bind(geometry, emptyMap())
        layOut(view)
        val gutter = if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            (8 * view.resources.displayMetrics.density).toInt() else 0
        val cellWidth = (view.width - view.paddingLeft - view.paddingRight - 2 * gutter) / geometry.columns
        val cellHeight = (view.height - view.paddingTop - view.paddingBottom - 2 * gutter) / geometry.rows
        val visualColumn = if (rtl) 2 else 1
        val x = view.paddingLeft + gutter + (visualColumn + 0.5f) * cellWidth
        val upperY = view.paddingTop + gutter + 1.75f * cellHeight
        val lowerY = view.paddingTop + gutter + 2.25f * cellHeight
        val outsideY = view.paddingTop + gutter + 1.25f * cellHeight
        fun pixel(y: Float): Int {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            return try {
                view.draw(Canvas(bitmap))
                bitmap.getPixel(x.toInt(), y.toInt())
            } finally {
                bitmap.recycle()
            }
        }
        val beforeUpper = pixel(upperY)
        val beforeLower = pixel(lowerY)
        val beforeOutside = pixel(outsideY)
        view.showSubgridPreview(WorkspacePosition(1f, 1.5f))
        assertNotEquals(beforeUpper, pixel(upperY))
        assertNotEquals(beforeLower, pixel(lowerY))
        assertEquals(beforeOutside, pixel(outsideY))
        view.showSubgridPreview(null)
        assertEquals(beforeUpper, pixel(upperY))
    }

    @Test
    fun folderCanDragHalfCellWithinItsOriginalAnchor() = withWorkspace { view, rtl ->
        val geometry = GridCanvas(columns = 4, rows = 4, subgrid = true)
        val folder = Folder(9, "Folder", 4, exactX = 0f, exactY = 1.5f)
        view.bind(geometry, mapOf(4 to CellContent.FolderCell(folder, 2)))
        layOut(view)
        val tile = requireNotNull(view.findChildForCell(4))
        val x = (tile.left + tile.right) / 2f
        val y = (tile.top + tile.bottom) / 2f
        val gutter = if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            (8 * view.resources.displayMetrics.density).toInt() else 0
        val cellWidth = (view.width - view.paddingLeft - view.paddingRight - 2 * gutter) / geometry.columns
        val targetX = x + (if (rtl) -0.5f else 0.5f) * cellWidth
        var preview: WorkspacePosition? = null
        var released: WorkspacePosition? = null
        var releasedCell: Int? = null
        view.onFolderDragProgress = { px, py -> preview = view.positionAtLocal(px, py); true }
        view.onFolderDragReleased = { _, cell, px, py, cancelled ->
            if (!cancelled) { releasedCell = cell; released = view.positionAtLocal(px, py) }
        }
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, px: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, px, y, 0)
            try { view.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        send(MotionEvent.ACTION_DOWN, x)
        try {
            assertTrue(tile.performLongClick())
            send(MotionEvent.ACTION_MOVE, targetX)
            assertEquals(WorkspacePosition(0.5f, 1.5f), preview)
            send(MotionEvent.ACTION_UP, targetX)
            assertEquals(WorkspacePosition(0.5f, 1.5f), released)
            assertEquals(4, releasedCell)
        } finally {
            if (view.isDragging) send(MotionEvent.ACTION_CANCEL, targetX)
        }
    }

    private fun withAttachedWorkspace(check: (WorkspaceView, Boolean) -> Unit) {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            for (rtl in listOf(false, true)) {
                scenario.onActivity { activity ->
                    val view = WorkspaceView(activity).apply {
                        layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                        setPadding(7, 11, 19, 23)
                    }
                    val container = FrameLayout(activity).apply { addView(view) }
                    activity.setContentView(container)
                    val density = view.resources.displayMetrics.density
                    val width = (360 * density).toInt() + 3
                    val height = (520 * density).toInt() + 2
                    container.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    container.layout(0, 0, width, height)
                    check(view, rtl)
                }
            }
        }
    }

    private fun withWorkspace(check: (WorkspaceView, Boolean) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var result: Result<Unit>? = null
        instrumentation.runOnMainSync {
            result = runCatching {
                for (rtl in listOf(false, true)) {
                    val view = WorkspaceView(instrumentation.targetContext).apply {
                        layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                        setPadding(7, 11, 19, 23)
                    }
                    check(view, rtl)
                }
            }
        }
        result!!.getOrThrow()
    }

    private fun layOut(view: WorkspaceView) {
        val density = view.resources.displayMetrics.density
        val width = (360 * density).toInt() + 3
        val height = (520 * density).toInt() + 2
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }
}
