package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask
import kotlin.math.roundToInt

/** Icon sizing preserves labels and portrait cells and list rows while artwork scales. */
@RunWith(AndroidJUnit4::class)
class IconScaleLayoutTest {

    @Test
    fun workspaceScaleGrowsOnlyTheArtworkAndStillFitsNarrowCells() = checkLayout { context ->
        val workspace = WorkspaceView(context)
        workspace.bind(
            GridCanvas.DEFAULT,
            mapOf(
                0 to CellContent.App(app(context, 0)),
                3 to CellContent.FolderCell(Folder(1L, "Folder", cellIndex = 3), memberCount = 2),
            ),
        )
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        fun measureAndLayout(widthDp: Int) {
            workspace.measure(
                MeasureSpec.makeMeasureSpec(dp(widthDp), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(560), MeasureSpec.EXACTLY),
            )
            workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)
        }
        fun tiles() = (0 until workspace.childCount).map(workspace::getChildAt)
        fun View.artwork() = findViewById<View>(R.id.app_icon)
        fun View.label() = findViewById<View>(R.id.app_label)

        measureAndLayout(320)
        tiles().forEach { tile ->
            val artwork = tile.artwork()
            val label = tile.label()
            assertTrue("Artwork and label group is vertically centered",
                kotlin.math.abs(artwork.top + label.bottom - tile.height) <= 1)
            val expectedCenter = (tile.left + tile.right) / 2f
            val artworkCenter = tile.left + tile.translationX + artwork.left + artwork.translationX + artwork.width / 2f
            assertTrue("Artwork is centered in its logical column",
                kotlin.math.abs(artworkCenter - expectedCenter) <= 1f)
        }
        val before = tiles().map { Triple(it.width to it.height, it.label().top to it.label().height, it.artwork().width) }
        assertTrue("The default is the unscaled artwork", before.all { it.third == (43.5f * context.resources.displayMetrics.density).roundToInt() })

        workspace.iconScale = 1.3f
        measureAndLayout(320)
        tiles().forEachIndexed { index, tile ->
            assertEquals("Tile $index keeps its size", before[index].first, tile.width to tile.height)
            assertEquals("Tile $index keeps its label size", before[index].second.second, tile.label().height)
            assertEquals("Tile $index keeps its label below the artwork", tile.artwork().bottom + dp(4), tile.label().top)
            val limit = tile.width - tile.paddingLeft - tile.paddingRight
            val preferred = minOf((before[index].third * 1.3f + 0.5f).toInt(), limit)
            val artwork = tile.artwork()
            assertTrue("Tile $index fits the requested artwork inside its cell", artwork.width <= preferred)
            assertEquals("Tile $index artwork remains square", artwork.width, artwork.height)
            if (tile.height - tile.paddingTop - tile.paddingBottom >= preferred + tile.label().height + dp(4)) {
                assertEquals("Tile $index uses the requested size when there is room", preferred, artwork.width)
            }
            assertTrue("Tile $index artwork grows", tile.artwork().width > before[index].third)
        }

        measureAndLayout(184)
        tiles().forEach { tile ->
            val artwork = tile.artwork()
            assertTrue("A narrow tile still fits the enlarged artwork",
                artwork.width > 0 && artwork.width <= tile.width - tile.paddingLeft - tile.paddingRight)
        }

        workspace.iconScale = 1f
        measureAndLayout(320)
        tiles().forEachIndexed { index, tile -> assertEquals(before[index].third, tile.artwork().width) }
    }

    @Test
    fun measuredWorkspaceAndDockBoundsDetermineScaleLimits() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val grid = GridCanvas(2, 5)
        val workspace = WorkspaceView(context).apply {
            bind(grid, mapOf(0 to CellContent.App(app(context, 0))))
        }
        fun measureWorkspace(height: Int): Int {
            workspace.measure(
                MeasureSpec.makeMeasureSpec(dp(400), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(height), MeasureSpec.EXACTLY),
            )
            workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)
            return requireNotNull(workspace.maximumIconScalePercent(grid, 0, 0))
        }
        val tallLimit = measureWorkspace(800)
        workspace.iconScale = 1.25f
        assertTrue("The workspace scale limit remains available while relayout is pending",
            workspace.maximumIconScalePercent(grid, 0, 0) != null)
        val shortLimit = measureWorkspace(400)
        assertTrue("The actual shorter cells must yield a lower Home limit", shortLimit < tallLimit)
        val projectedGrid = GridCanvas(2, 2)
        val projectedLimit = requireNotNull(workspace.maximumIconScalePercent(projectedGrid, 0, 0))
        assertTrue("Fewer projected rows must yield a higher Home limit without rebinding", projectedLimit > shortLimit)
        val paddedProjectedLimit = requireNotNull(workspace.maximumIconScalePercent(projectedGrid, 20, 20))
        assertTrue("Larger projected padding must not increase the Home limit", paddedProjectedLimit <= projectedLimit)

        val railGrid = GridCanvas(2, 2)
        val railWorkspace = WorkspaceView(context).apply {
            bind(railGrid, mapOf(0 to CellContent.App(app(context, 0))))
        }
        fun measureRailWorkspace(width: Int): Int {
            railWorkspace.measure(
                MeasureSpec.makeMeasureSpec(dp(width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY),
            )
            railWorkspace.layout(0, 0, railWorkspace.measuredWidth, railWorkspace.measuredHeight)
            return requireNotNull(railWorkspace.maximumIconScalePercent(railGrid, 0, 0))
        }
        val wideWorkspaceLimit = measureRailWorkspace(600)
        val narrowWorkspaceLimit = measureRailWorkspace(420)
        assertTrue("A rail reducing workspace width must lower the Home limit", narrowWorkspaceLimit < wideWorkspaceLimit)

        val emptyWorkspace = WorkspaceView(context).apply { bind(grid, emptyMap()) }
        emptyWorkspace.measure(
            MeasureSpec.makeMeasureSpec(dp(400), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY),
        )
        emptyWorkspace.layout(0, 0, emptyWorkspace.measuredWidth, emptyWorkspace.measuredHeight)
        assertTrue("An empty workspace still has a scale limit", emptyWorkspace.maximumIconScalePercent(grid, 0, 0) != null)

        val emptyDock = DockView(context).apply { capacity = 2; bind(emptyList()) }
        emptyDock.measure(
            MeasureSpec.makeMeasureSpec(dp(400), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY),
        )
        emptyDock.layout(0, 0, emptyDock.measuredWidth, emptyDock.measuredHeight)
        val emptyDockLimit = requireNotNull(emptyDock.maximumIconScalePercent(2, false, dp(400), dp(800)))
        assertTrue("An empty two-slot dock should fit artwork above 200%", emptyDockLimit > 200)

        val dock = DockView(context).apply {
            capacity = 2
            bind((0 until 2).map { DockEntry.App(DockPin(it + 1L, app(context, it))) })
        }
        dock.measure(MeasureSpec.makeMeasureSpec(dp(400), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        dock.layout(0, 0, dock.measuredWidth, dock.measuredHeight)
        val twoSlots = requireNotNull(dock.maximumIconScalePercent(2, false, dp(400), dp(500)))
        dock.iconScale = 1.25f
        assertTrue("The dock scale limit remains available while relayout is pending",
            dock.maximumIconScalePercent(2, false, dp(400), dp(500)) != null)
        val fiveSlots = requireNotNull(dock.maximumIconScalePercent(5, false, dp(400), dp(500)))
        val shortDock = requireNotNull(dock.maximumIconScalePercent(2, true, dp(400), dp(100)))
        assertTrue("A two-slot dock should fit artwork above 200%", twoSlots > 200)
        assertTrue("More slots must reduce the measured fit", fiveSlots < twoSlots)
        assertTrue("Available height and labels also constrain the dock fit", shortDock < twoSlots)

        dock.landscapeRail = true
        dock.measure(
            MeasureSpec.makeMeasureSpec(dp(160), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY),
        )
        dock.layout(0, 0, dock.measuredWidth, dock.measuredHeight)
        val wideRail = requireNotNull(dock.maximumIconScalePercent(2, false, dp(160), dp(800)))
        val narrowRail = requireNotNull(dock.maximumIconScalePercent(2, false, dp(100), dp(800)))
        assertTrue("A narrower landscape rail must yield a smaller dock fit", narrowRail < wideRail)
    }

    @Test
    fun landscapeWorkspaceFitsLargeIconsInAdjacentRows() = checkLayout { baseContext ->
        val context = baseContext.createConfigurationContext(
            Configuration(baseContext.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                fontScale = 1f
            },
        )
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val first = app(context, 0)
        val second = app(context, 1)
        val workspace = WorkspaceView(context).apply {
            iconScale = 2.14f
            bind(
                GridCanvas.DEFAULT,
                mapOf(0 to CellContent.App(first), 4 to CellContent.App(second)),
            )
        }
        var previousArtworkWidth = 0
        for (scale in listOf(1f, 1.01f)) {
            workspace.iconScale = scale
            workspace.measure(
                MeasureSpec.makeMeasureSpec(dp(700), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(360), MeasureSpec.EXACTLY),
            )
            workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)
            for (index in 0 until workspace.childCount) {
                val tile = workspace.getChildAt(index)
                val artwork = tile.findViewById<View>(R.id.app_icon)
                val label = tile.findViewById<View>(R.id.app_label)
                for (child in listOf(artwork, label)) {
                    assertTrue("Artwork and label stay inside their tile at scale $scale",
                        child.left >= 0 && child.right <= tile.width && child.top >= 0 && child.bottom <= tile.height)
                }
                if (scale == 1.01f) {
                    assertTrue("Artwork at 101% is no smaller than at 100%", artwork.width >= previousArtworkWidth)
                }
            }
            if (scale == 1f) previousArtworkWidth = workspace.getChildAt(0).findViewById<View>(R.id.app_icon).width
        }
        workspace.iconScale = 2.14f
        workspace.measure(
            MeasureSpec.makeMeasureSpec(dp(700), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(360), MeasureSpec.EXACTLY),
        )
        workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)
        assertEquals(2, workspace.childCount)
        val tiles = (0 until workspace.childCount).map(workspace::getChildAt)
        assertEquals(setOf(first.accessibilityLabel, second.accessibilityLabel), tiles.map { it.contentDescription.toString() }.toSet())
        tiles.forEach { tile ->
            val artwork = tile.findViewById<View>(R.id.app_icon)
            val label = tile.findViewById<View>(R.id.app_label)
            for (child in listOf(artwork, label)) {
                assertTrue("Artwork and label stay inside their tile",
                    child.left >= 0 && child.right <= tile.width && child.top >= 0 && child.bottom <= tile.height)
            }
            assertTrue("Label stays below artwork", label.top >= artwork.bottom)
        }
        val (a, b) = tiles
        assertTrue("Adjacent tiles do not overlap",
            a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
    }

    @Test
    fun workspaceArtworkCentersInReflectedColumnsWithRtlPadding() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val workspace = WorkspaceView(context).apply {
            setPadding(dp(12), dp(8), dp(20), dp(10))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            iconScale = 1.3f
            bind(
                GridCanvas.DEFAULT,
                mapOf(
                    0 to CellContent.App(app(context, 0)),
                    3 to CellContent.FolderCell(Folder(1L, "Folder", cellIndex = 3), memberCount = 2),
                ),
            )
        }
        workspace.measure(
            MeasureSpec.makeMeasureSpec(dp(320), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(560), MeasureSpec.EXACTLY),
        )
        workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)
        assertEquals(2, workspace.childCount)
        for (index in 0 until workspace.childCount) {
            val tile = workspace.getChildAt(index)
            val artwork = tile.findViewById<View>(R.id.app_icon)
            val expectedCenter = (tile.left + tile.right) / 2f
            val artworkCenter = tile.left + tile.translationX + artwork.left + artwork.translationX + artwork.width / 2f
            assertTrue("Artwork is centered in its reflected column", kotlin.math.abs(artworkCenter - expectedCenter) <= 1f)
            assertTrue("Tile stays within workspace bounds",
                tile.left + tile.translationX >= 0 && tile.right + tile.translationX <= workspace.width &&
                    tile.top + tile.translationY >= 0 && tile.bottom + tile.translationY <= workspace.height)
        }
    }

    @Test
    fun drawerListRowGrowsToFitLargeArtwork() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val boundApp = app(context, 0)
        val row = AppIconView(context).apply {
            useSurfaceLabel()
            useDrawerListRow()
            bind(boundApp)
        }
        val artwork = row.findViewById<View>(R.id.app_icon)
        val label = row.findViewById<View>(R.id.app_label)
        var width120 = 0
        var width125 = 0
        var width150 = 0
        var width200 = 0
        for (scale in listOf(0.7f, 1f, 1.2f, 1.25f, 1.3f, 1.5f, 2f)) {
            row.artworkScale = scale
            row.measure(
                MeasureSpec.makeMeasureSpec(dp(320), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            row.layout(0, 0, row.measuredWidth, row.measuredHeight)
            val expectedArtwork = ((43.5f * context.resources.displayMetrics.density).roundToInt() * scale + 0.5f).toInt()
            assertEquals("Row height at scale $scale", maxOf(dp(64), expectedArtwork + row.paddingTop + row.paddingBottom), row.measuredHeight)
            assertEquals("Artwork at scale $scale", expectedArtwork, artwork.height)
            assertEquals("The artwork stays square at scale $scale", artwork.height, artwork.width)
            assertTrue("The artwork stays inside the row", artwork.top >= 0 && artwork.bottom <= row.height)
            assertTrue("Artwork and label do not overlap horizontally at scale $scale", artwork.right <= label.left || label.right <= artwork.left)
            assertTrue("Row has at least a 48dp touch height", row.height >= dp(48))
            assertEquals(boundApp.accessibilityLabel, row.contentDescription)
            if (scale == 1.2f) width120 = artwork.width
            if (scale == 1.25f) width125 = artwork.width
            if (scale == 1.5f) width150 = artwork.width
            if (scale == 2f) width200 = artwork.width
        }
        assertTrue("Artwork at 125% is wider than at 120%", width125 > width120)
        assertTrue("Artwork at 200% is wider than at 150%", width200 > width150)
    }

    @Test
    fun narrowDrawerListRowsKeepLabelAndArtworkAtLargeScales() = checkLayout { baseContext ->
        val context = baseContext.createConfigurationContext(
            Configuration(baseContext.resources.configuration).apply { fontScale = 2f },
        )
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val boundApp = app(context, 0)
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            for (width in listOf(144, 160)) {
                val row = AppIconView(context).apply {
                    layoutDirection = direction
                    useSurfaceLabel()
                    useDrawerListRow()
                    artworkScale = 2f
                    bind(boundApp)
                }
                row.measure(
                    MeasureSpec.makeMeasureSpec(dp(width), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                row.layout(0, 0, row.measuredWidth, row.measuredHeight)
                val artwork = row.findViewById<View>(R.id.app_icon)
                val label = row.findViewById<View>(R.id.app_label)
                assertTrue("Label has at least 32dp at $width dp, direction $direction", label.width >= dp(32))
                assertTrue("Artwork has positive width", artwork.width > 0)
                assertTrue("Artwork and label do not overlap", artwork.right <= label.left || label.right <= artwork.left)
                assertEquals(boundApp.accessibilityLabel, row.contentDescription)
            }
        }
    }

    @Test
    fun drawerHoldersBindBeforeRecyclerViewAssignsLayoutParams() = checkLayout { context ->
        val adapter = DrawerAppsAdapter(onItemClick = {}, onItemOptions = { _, _ -> }, onItemTouchHold = { _, _ -> }, onAppsCommitted = {})
        val parent = RecyclerView(context)
        val app = app(context, 0)
        val folderTitle = "Folder"
        val entries = listOf(DrawerEntry.App(app), DrawerEntry.Folder("folder:42", folderTitle, listOf(app)))
        adapter.submitList(entries)
        val height = (100 * context.resources.displayMetrics.density).roundToInt()
        for (singleColumn in listOf(false, true)) {
            adapter.singleColumn = singleColumn
            for (position in entries.indices) {
                val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(position))
                adapter.gridCellHeight = height
                adapter.onBindViewHolder(holder, position)
                val label = holder.itemView.findViewById<TextView>(R.id.app_label)
                assertEquals(if (position == 0) app.label else folderTitle, label.text.toString())
                assertEquals(if (singleColumn) ViewGroup.LayoutParams.WRAP_CONTENT else height, holder.itemView.layoutParams.height)
                if (!singleColumn) {
                    adapter.gridCellHeight = 0
                    adapter.onBindViewHolder(holder, position)
                    assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, holder.itemView.layoutParams.height)
                }
            }
        }
    }

    @Test
    fun drawerGridTileKeepsItsCellBelowTheDefaultSize() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        fun tile(scale: Float) = AppIconView(context).apply {
            useSurfaceLabel()
            keepDefaultTileHeight()
            artworkScale = scale
            bind(app(context, 0))
            measure(
                MeasureSpec.makeMeasureSpec(dp(96), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            layout(0, 0, measuredWidth, measuredHeight)
        }
        val normal = tile(1f)
        val small = tile(0.8f)
        assertEquals("A smaller artwork leaves the cell as it was", normal.height, small.height)
        assertEquals("The cell keeps its width", dp(96), small.width)
        assertEquals("Artwork at 80 %", ((43.5f * context.resources.displayMetrics.density).roundToInt() * 0.8f + 0.5f).toInt(), small.findViewById<View>(R.id.app_icon).width)
        assertTrue("The artwork sits inside the cell", small.findViewById<View>(R.id.app_icon).top >= small.paddingTop)
    }

    @Test
    fun drawerLabelsApplyToAppsAndFoldersWithoutClippingOrLosingNames() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val adapter = DrawerAppsAdapter(onItemClick = {}, onItemOptions = { _, _ -> }, onItemTouchHold = { _, _ -> }, onAppsCommitted = {})
        val style = DrawerLabelStyle(true, 130, LabelFont.LIGHT, true, false)
        val longApp = LauncherApp(
            AppKey("qa.icon.scale.long", "Main"),
            "A very long application name that wraps",
            context.getDrawable(android.R.drawable.ic_dialog_email),
        )
        val folderTitle = "A very long folder name that wraps"
        val folder = DrawerEntry.Folder("folder:42", folderTitle, listOf(longApp))
        val appEntry = DrawerEntry.App(longApp)
        val folderDescription = context.getString(R.string.drawer_folder_accessibility, folderTitle)
        fun gridTile() = AppIconView(context).apply {
            useSurfaceLabel()
            keepDefaultTileHeight()
        }
        fun measure(tile: AppIconView, widthDp: Int) {
            tile.measure(
                MeasureSpec.makeMeasureSpec(dp(widthDp), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            tile.layout(0, 0, tile.measuredWidth, tile.measuredHeight)
        }
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            adapter.labelStyle = style
            val appTile = gridTile().apply { layoutDirection = direction }
            val folderTile = gridTile().apply { layoutDirection = direction }
            adapter.bindEntry(appTile, appEntry)
            adapter.bindEntry(folderTile, folder)
            val tiles = listOf(appTile, folderTile)
            tiles.forEach { tile ->
                measure(tile, 96)
                val label = tile.findViewById<TextView>(R.id.app_label)
                assertEquals(2, label.maxLines)
                assertEquals(2, label.minLines)
                assertTrue("Label has a shadow", label.shadowRadius > 0f)
                assertTrue("Both lines fit in the label", label.measuredHeight >= label.layout.getLineBottom(1))
                assertTrue("Label fits in its tile", label.bottom <= tile.height)
            }
            assertEquals(2, appTile.findViewById<TextView>(R.id.app_label).layout.lineCount)
            assertEquals(appTile.findViewById<View>(R.id.app_icon).top, folderTile.findViewById<View>(R.id.app_icon).top)
            assertEquals(longApp.accessibilityLabel, appTile.contentDescription)
            assertEquals(folderDescription, folderTile.contentDescription)

            val row = AppIconView(context).apply {
                layoutDirection = direction
                useSurfaceLabel()
                useDrawerListRow()
            }
            adapter.bindEntry(row, appEntry)
            val appLabel = appTile.findViewById<TextView>(R.id.app_label)
            assertEquals(android.text.TextUtils.TruncateAt.END, appLabel.ellipsize)
            assertEquals(2, appLabel.layout.lineCount)
            assertTrue(appLabel.layout.getEllipsisCount(1) > 0)
            val rowLabel = row.findViewById<TextView>(R.id.app_label)
            val expectedSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, context.resources.displayMetrics) * 1.3f
            assertEquals(expectedSize, rowLabel.textSize, 0.01f)
            measure(row, 320)
            assertTrue("List label fits in its row", rowLabel.bottom <= row.height)

            val compact = gridTile().apply {
                layoutDirection = direction
                setDrawerLabelStyle(DrawerLabelStyle(singleLine = true))
                bindContent(null, "Messages", "Messages")
            }
            val name = compact.findViewById<TextView>(R.id.app_label)
            val textWidth = name.paint.measureText(name.text.toString())
            measure(compact, kotlin.math.ceil(textWidth / context.resources.displayMetrics.density).toInt() + 6)
            assertEquals("A name with room for one shared gap should fit", 0, name.layout.getEllipsisCount(0))
            assertTrue(name.left >= dp(2) && compact.width - name.right >= dp(2))

            adapter.labelStyle = style.copy(visible = false)
            adapter.bindEntry(appTile, appEntry)
            adapter.bindEntry(folderTile, folder)
            measure(appTile, 96)
            measure(folderTile, 96)
            assertEquals(View.INVISIBLE, appTile.findViewById<TextView>(R.id.app_label).visibility)
            assertEquals(View.INVISIBLE, folderTile.findViewById<TextView>(R.id.app_label).visibility)
            assertEquals(longApp.accessibilityLabel, appTile.contentDescription)
            assertEquals(folderDescription, folderTile.contentDescription)
        }
    }

    @Test
    fun recycledDrawerTileTakesTheCurrentScaleWhenRebound() = checkLayout { context ->
        val adapter = DrawerAppsAdapter(onItemClick = {}, onItemOptions = { _, _ -> }, onItemTouchHold = { _, _ -> }, onAppsCommitted = {})
        // A holder created while the drawer still used the default size.
        val tile = AppIconView(context).apply {
            useSurfaceLabel()
            keepDefaultTileHeight()
            artworkScale = adapter.iconScale
        }
        adapter.iconScale = 1.3f
        adapter.bindTile(tile, app(context, 0))
        val size = (200 * context.resources.displayMetrics.density).roundToInt()
        val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        tile.measure(spec, spec)
        tile.layout(0, 0, tile.measuredWidth, tile.measuredHeight)
        assertEquals("A rebound tile uses the new size", ((43.5f * context.resources.displayMetrics.density).roundToInt() * 1.3f + 0.5f).toInt(), tile.findViewById<View>(R.id.app_icon).width)
    }

    @Test
    fun dockLabelsCanBeShownWithoutLosingAccessibleNames() = checkLayout { context ->
        val dock = DockView(context)
        val favorite = app(context, 0)
        dock.bind(listOf(DockEntry.App(DockPin(1L, favorite))))
        val tile = dock.getChildAt(0)
        val label = tile.findViewById<View>(R.id.app_label)
        assertTrue("The dock label starts hidden", label.visibility != View.VISIBLE)
        assertEquals(favorite.accessibilityLabel, tile.contentDescription)
        dock.showAppNames = true
        assertEquals(View.VISIBLE, label.visibility)
    }

    @Test
    fun dockScaleGrowsOnlyTheArtworkWithinItsBar() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val dock = DockView(context)
        dock.bind((0 until GridCanvas.DOCK_CAPACITY).map { DockEntry.App(DockPin(it + 1L, app(context, it))) })
        fun measure() {
            dock.measure(
                MeasureSpec.makeMeasureSpec(dp(420), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            dock.layout(0, 0, dock.measuredWidth, dock.measuredHeight)
        }
        measure()
        val tiles = (0 until dock.childCount).map(dock::getChildAt)
        val baseArtwork = tiles.map { it.findViewById<View>(R.id.app_icon).width }
        val baseWidths = tiles.map { it.width }
        val baseBarHeight = dock.measuredHeight
        assertTrue("The default is the unscaled artwork", baseArtwork.all { it == (43.5f * context.resources.displayMetrics.density).roundToInt() })

        dock.iconScale = 1.3f
        measure()
        tiles.forEachIndexed { index, tile ->
            assertEquals("Slot $index keeps its width", baseWidths[index], tile.width)
            assertEquals("Slot $index artwork at 130 %", (baseArtwork[index] * 1.3f + 0.5f).toInt(), tile.findViewById<View>(R.id.app_icon).width)
            assertTrue("The enlarged artwork stays inside its slot", tile.findViewById<View>(R.id.app_icon).bottom <= tile.height)
        }
        assertTrue("The dock bar grows with the artwork", dock.measuredHeight > baseBarHeight)

        dock.iconScale = 0.8f
        measure()
        tiles.forEachIndexed { index, tile ->
            assertEquals("Slot $index artwork at 80 %", (baseArtwork[index] * 0.8f + 0.5f).toInt(), tile.findViewById<View>(R.id.app_icon).width)
        }
        assertTrue("A smaller artwork shrinks the bar", dock.measuredHeight < baseBarHeight)
    }

    @Test
    fun dockRescalesExistingAppsAndFoldersAcrossPagesRebindingAndRtlRails() = checkLayout { context ->
        val first = DockEntry.App(DockPin(1L, app(context, 0)))
        val folder = DockEntry.Folder(Folder(2L, "Folder", cellIndex = 1))
        val later = DockEntry.App(DockPin(3L, app(context, 1)))
        val entries = listOf(first, folder, later)
        val slots = mapOf(0 to first.identity, 1 to folder.identity, DockPages.MAX_CAPACITY to later.identity)
        val dock = DockView(context).apply { capacity = 5; pageCount = 2; bind(entries, savedSlots = slots) }
        fun scaleOf(column: Int) = (dock.getChildAt(column) as AppIconView).artworkScale
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            dock.layoutDirection = direction
            for (rail in listOf(false, true)) {
                dock.landscapeRail = rail
                dock.showPage(0)
                dock.iconScale = .8f
                assertEquals(.8f, scaleOf(0), .001f)
                assertEquals(.8f, scaleOf(1), .001f)
                dock.iconScale = 1.3f
                assertEquals(1.3f, scaleOf(0), .001f)
                assertEquals(1.3f, scaleOf(1), .001f)
                dock.showPage(1)
                assertEquals(1.3f, scaleOf(0), .001f)
                dock.bind(entries, savedSlots = slots)
                assertEquals(1.3f, scaleOf(0), .001f)
                dock.showPage(0)
                assertEquals(1.3f, scaleOf(0), .001f)
                assertEquals(1.3f, scaleOf(1), .001f)
            }
        }
    }

    @Test
    fun maximumDockScaleKeepsNarrowSlotsAndArtworkSeparate() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val dock = DockView(context).apply {
            capacity = 8
            showAppNames = true
            iconScale = 2f
            bind((0 until 8).map { DockEntry.App(DockPin(it + 1L, app(context, it))) })
        }
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            dock.layoutDirection = direction
            dock.measure(
                MeasureSpec.makeMeasureSpec(dp(220), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            dock.layout(0, 0, dock.measuredWidth, dock.measuredHeight)
            for (index in 0 until dock.childCount) {
                val tile = dock.getChildAt(index)
                val artwork = tile.findViewById<View>(R.id.app_icon)
                val label = tile.findViewById<View>(R.id.app_label)
                assertTrue(tile.width >= dp(48) && tile.height >= dp(48))
                assertTrue("Tile remains clickable", tile.isClickable)
                assertTrue("Tile has a content description", !tile.contentDescription.isNullOrEmpty())
                assertTrue(artwork.left >= 0 && artwork.right <= tile.width && artwork.top >= 0 && artwork.bottom <= tile.height)
                assertTrue(label.top >= artwork.bottom && label.bottom <= tile.height)
                for (other in 0 until index) {
                    val previous = dock.getChildAt(other)
                    assertTrue(tile.right <= previous.left || previous.right <= tile.left ||
                        tile.bottom <= previous.top || previous.bottom <= tile.top)
                }
            }
        }
    }

    @Test
    fun surfacesRenderTheSameArtworkAtPreciseScales() = checkLayout { context ->
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        val member = app(context, 0)
        val workspace = WorkspaceView(context).apply {
            bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(member)))
        }
        val dock = DockView(context).apply {
            capacity = 2
            showAppNames = true
            bind(listOf(DockEntry.App(DockPin(1L, member))))
        }
        val row = AppIconView(context).apply {
            useSurfaceLabel()
            useDrawerListRow()
            bind(member)
        }
        val adapter = FolderContentsAdapter({}, { _, _ -> }, { _, _ -> }, { _, _ -> })
        adapter.submitList(listOf(FolderPin(1L, member)))
        val holder = adapter.onCreateViewHolder(RecyclerView(context), 0)
        fun layout(view: View, width: Int, height: Int, heightMode: Int = MeasureSpec.EXACTLY) {
            view.measure(MeasureSpec.makeMeasureSpec(dp(width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(height), heightMode))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        }
        for (percent in listOf(100, 125, 126)) {
            workspace.iconScale = percent / 100f
            dock.iconScale = percent / 100f
            row.artworkScale = percent / 100f
            adapter.iconPercent = percent
            adapter.onBindViewHolder(holder, 0)
            layout(workspace, 800, 1000)
            layout(dock, 400, 0, MeasureSpec.UNSPECIFIED)
            layout(row, 400, 0, MeasureSpec.UNSPECIFIED)
            layout(holder.view, 200, 200)
            val tiles = listOf(workspace.getChildAt(0), dock.getChildAt(0), row, holder.view)
            val expected = ((43.5f * density).roundToInt() * percent / 100f).roundToInt()
            tiles.forEach { tile ->
                val artwork = tile.findViewById<View>(R.id.app_icon)
                val label = tile.findViewById<View>(R.id.app_label)
                assertEquals(View.VISIBLE, artwork.visibility)
                assertEquals("Artwork width at $percent%", expected, artwork.width)
                assertEquals("Artwork height at $percent%", expected, artwork.height)
                assertTrue("Tile remains at least 48dp", tile.width >= dp(48) && tile.height >= dp(48))
                assertTrue("Label remains outside artwork", label.right <= artwork.left || label.left >= artwork.right ||
                    label.bottom <= artwork.top || label.top >= artwork.bottom)
            }
        }
    }

    @Test
    fun folderMembersRenderPreciseScalesAndFitAtBothEndpoints() = checkLayout { context ->
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val member = app(context, 0)
        val adapter = FolderContentsAdapter({}, { _, _ -> }, { _, _ -> }, { _, _ -> })
        adapter.submitList(listOf(FolderPin(1L, member)))
        val holder = adapter.onCreateViewHolder(RecyclerView(context), 0)
        val tile = holder.view
        val artwork = tile.findViewById<View>(R.id.app_icon)
        val label = tile.findViewById<View>(R.id.app_label)
        fun measure(percent: Int, width: Int, height: Int) {
            adapter.iconPercent = percent
            adapter.onBindViewHolder(holder, 0)
            tile.measure(
                MeasureSpec.makeMeasureSpec(dp(width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(height), MeasureSpec.EXACTLY),
            )
            tile.layout(0, 0, tile.measuredWidth, tile.measuredHeight)
        }
        val baseline = (43.5f * context.resources.displayMetrics.density).roundToInt()
        var width120 = 0
        for (percent in listOf(100, 120, 125, 126)) {
            measure(percent, 180, 180)
            val expected = (baseline * percent / 100f).roundToInt()
            assertEquals("Folder artwork width at $percent%", expected, artwork.width)
            assertEquals("Folder artwork height at $percent%", expected, artwork.height)
            if (percent == 120) width120 = artwork.width
            if (percent == 125) assertTrue("125% must render larger artwork than 120%", artwork.width > width120)
        }
        assertEquals(member.accessibilityLabel, tile.contentDescription)
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            tile.layoutDirection = direction
            for (percent in listOf(70, 200)) {
                measure(percent, 64, 120)
                assertTrue("Artwork must fit in its cell at $percent%", artwork.left >= 0 && artwork.right <= tile.width && artwork.top >= 0 && artwork.bottom <= tile.height)
                assertTrue("Label must fit below the artwork at $percent%", label.top >= artwork.bottom && label.bottom <= tile.height)
                assertTrue("The whole cell remains a touch target", tile.width >= dp(48) && tile.height >= dp(48) && tile.isClickable)
                assertEquals(member.accessibilityLabel, tile.contentDescription)
            }
        }
    }

    private fun checkLayout(check: (Context) -> Unit) {
        val task = FutureTask<Unit> {
            val context = ApplicationProvider.getApplicationContext<Context>()
                .createConfigurationContext(Configuration().apply { fontScale = 2f })
            check(context)
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }

    private fun app(context: Context, index: Int) = LauncherApp(
        AppKey("qa.icon.scale.$index", "Main"),
        "Calendar $index",
        context.getDrawable(android.R.drawable.ic_dialog_email),
    )
}
