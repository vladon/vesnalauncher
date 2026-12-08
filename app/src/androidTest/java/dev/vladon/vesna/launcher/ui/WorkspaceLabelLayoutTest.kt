package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.effectiveAccentColor
import dev.vladon.vesna.launcher.settings.homeLabelReferenceBackground
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WorkspaceLabelLayoutTest {
    @Test
    fun shortCellsFitCompleteScaledLinesWithoutLosingTapTargets() {
        val checkLayout = FutureTask<Unit>(::verifyCompactLayout)
        InstrumentationRegistry.getInstrumentation().runOnMainSync(checkLayout)
        checkLayout.get()
    }

    @Test
    fun landscapeCellsKeepFullArtworkAndAccessibleUnnamedFolders() {
        val verify = FutureTask<Unit> {
            val context = ApplicationProvider.getApplicationContext<Context>()
                .createConfigurationContext(Configuration().apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                    fontScale = 1f
                })
            val density = context.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).roundToInt()
            val app = LauncherApp(AppKey("qa.landscape", "Main"), "Landscape", ColorDrawable(Color.BLUE))
            val folder = Folder(id = 10L, title = "", cellIndex = 1)
            val members = listOf(FolderPin(1L, app), FolderPin(2L, app))
            val workspace = WorkspaceView(context)
            workspace.setPadding(0, dp(24), 0, dp(24))
            workspace.bind(GridCanvas.DEFAULT, mapOf(
                0 to CellContent.App(app),
                1 to CellContent.FolderCell(folder, memberCount = 2),
            ), folderContents = mapOf(folder.id to members))
            workspace.measure(MeasureSpec.makeMeasureSpec(dp(700), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(360), MeasureSpec.EXACTLY))
            workspace.layout(0, 0, dp(700), dp(360))
            for (index in 0 until workspace.childCount) {
                val tile = workspace.getChildAt(index)
                val icon = tile.findViewById<View>(R.id.app_icon)
                val label = tile.findViewById<TextView>(R.id.app_label)
                assertEquals("Normal landscape keeps full-size artwork", (43.5f * density).roundToInt(), icon.height)
                assertTrue("Labels stay within the touch cell", label.left >= 0 && label.top >= 0 && label.right <= tile.width && label.bottom <= tile.height)
                assertTrue("Labels do not overlap the icon", !Rect.intersects(Rect(label.left, label.top, label.right, label.bottom), Rect(icon.left, icon.top, icon.right, icon.bottom)))
                assertTrue("Touch cells remain at least 48dp high", tile.height >= dp(48))
                assertTrue("Artwork stays below the top system inset", tile.top + icon.top >= dp(24))
            }
            workspace.iconScale = 1.01f
            workspace.measure(MeasureSpec.makeMeasureSpec(dp(700), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(360), MeasureSpec.EXACTLY))
            workspace.layout(0, 0, dp(700), dp(360))
            for (index in 0 until workspace.childCount) {
                val tile = workspace.getChildAt(index)
                val icon = tile.findViewById<View>(R.id.app_icon)
                val label = tile.findViewById<TextView>(R.id.app_label)
                assertEquals("101% artwork stays full-sized", ((43.5f * density).roundToInt() * 1.01f).roundToInt(), icon.height)
                assertTrue("Labels stay within the touch cell", label.left >= 0 && label.top >= 0 && label.right <= tile.width && label.bottom <= tile.height)
                assertTrue("Labels do not overlap the scaled icon", !Rect.intersects(Rect(label.left, label.top, label.right, label.bottom), Rect(icon.left, icon.top, icon.right, icon.bottom)))
                assertTrue("Touch cells remain at least 48dp high", tile.height >= dp(48))
            }
            workspace.iconScale = 1f
            workspace.measure(MeasureSpec.makeMeasureSpec(dp(700), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(480), MeasureSpec.EXACTLY))
            workspace.layout(0, 0, dp(700), dp(480))
            for (index in 0 until workspace.childCount) {
                val tile = workspace.getChildAt(index)
                val icon = tile.findViewById<View>(R.id.app_icon)
                val label = tile.findViewById<TextView>(R.id.app_label)
                assertEquals("Taller landscape keeps full-size artwork", (43.5f * density).roundToInt(), icon.height)
                assertTrue("Labels stay below the icon", label.top >= icon.bottom)
            }
            val folderTile = requireNotNull(workspace.findChildForCell(1))
            assertEquals("", folderTile.findViewById<TextView>(R.id.app_label).text.toString())
            assertEquals(context.getString(R.string.folder_open_hint, 2), folderTile.contentDescription.toString())
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(verify)
        verify.get()
    }

    @Test
    fun wrappingKeepsArtworkAndNeighborsFixedAndContainsMixedRtlLabels() {
        val verify = FutureTask<Unit> {
            val appContext = ApplicationProvider.getApplicationContext<Context>()
            val context = appContext.createConfigurationContext(
                Configuration(appContext.resources.configuration).apply {
                    orientation = Configuration.ORIENTATION_PORTRAIT
                    fontScale = 1f
                },
            )
            val density = context.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).roundToInt()
            val longName = "Illustrated Long App Label"
            val app = LauncherApp(AppKey("qa.labels", "Long"), longName, ColorDrawable(Color.RED))
            val neighbor = LauncherApp(AppKey("qa.labels", "Neighbor"), "Gmail", ColorDrawable(Color.BLUE))
            val workspace = WorkspaceView(context).apply {
                refreshLabelTypography(100, LabelFont.CONDENSED)
                bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(app), 1 to CellContent.App(neighbor)))
            }
            fun layout(width: Int, height: Int = 800) {
                workspace.measure(MeasureSpec.makeMeasureSpec(dp(width), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dp(height), MeasureSpec.EXACTLY))
                workspace.layout(0, 0, dp(width), dp(height))
            }
            val tile = requireNotNull(workspace.findChildForCell(0))
            val adjacent = requireNotNull(workspace.findChildForCell(1))
            val label = tile.findViewById<TextView>(R.id.app_label)
            fun artRect(view: View): Rect {
                val icon = view.findViewById<View>(R.id.app_icon)
                return Rect(view.left + icon.left, view.top + icon.top, view.left + icon.right, view.top + icon.bottom)
            }
            layout(440)
            val before = listOf(artRect(tile), artRect(adjacent))
            assertEquals(1, label.maxLines)
            assertTrue(label.layout.getEllipsisCount(0) > 0)
            assertTrue(label.shadowRadius > 0f)

            workspace.refreshLabelOptions(shadow = false, singleLine = false)
            layout(440)
            assertEquals(before, listOf(artRect(tile), artRect(adjacent)))
            assertEquals(2, label.layout.lineCount)
            assertEquals(0, label.layout.getEllipsisCount(1))
            assertEquals(0f, label.shadowRadius, 0.001f)
            assertTrue(label.bottom <= tile.height && label.left >= 0 && label.right <= tile.width)
            for (line in 0 until label.layout.lineCount) {
                val center = (label.layout.getLineLeft(line) + label.layout.getLineRight(line)) / 2f
                assertEquals(label.layout.width / 2f, center, 1.5f)
                assertTrue(label.layout.getLineWidth(line) <= label.layout.width + 1f)
            }

            val requestedColor = 0xFF757575.toInt()
            workspace.applyWallpaperLabelColor(requestedColor, 45, 20, Color.BLACK)
            assertEquals(requestedColor, label.currentTextColor)
            assertTrue(label.background == null)
            workspace.applyWallpaperLabelColor(requestedColor, 45, 50, Color.BLACK)
            val displayedColor = effectiveAccentColor(requestedColor, Color.BLACK, 50)
            assertEquals(displayedColor, label.currentTextColor)
            assertNotEquals(requestedColor, label.currentTextColor)
            assertTrue(label.background == null)

            val live = workspace.capturePageBitmap()
            val pagePreview = workspace.capturePageBitmapFor(
                LauncherUiState(grid = GridCanvas.DEFAULT, workspaceCells = mapOf(0 to CellContent.App(app), 1 to CellContent.App(neighbor))),
            ) { null }
            assertTrue("A page preview must preserve the live label options", live.sameAs(pagePreview))
            live.recycle()
            pagePreview.recycle()
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(app), 1 to CellContent.App(neighbor)))
            val reboundLabel = requireNotNull(workspace.findChildForCell(0)).findViewById<TextView>(R.id.app_label)
            assertEquals(displayedColor, reboundLabel.currentTextColor)
            workspace.applyWallpaperLabelColor(requestedColor, 45, 20, Color.BLACK)
            assertEquals(requestedColor, reboundLabel.currentTextColor)
            assertTrue(reboundLabel.background == null)

            val landscapeContext = appContext.createConfigurationContext(
                Configuration(appContext.resources.configuration).apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                    fontScale = 1f
                },
            )
            val landscape = WorkspaceView(landscapeContext).apply {
                refreshLabelTypography(100, LabelFont.CONDENSED)
                bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(app)))
            }
            fun layoutLandscape() {
                landscape.measure(MeasureSpec.makeMeasureSpec(dp(640), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dp(350), MeasureSpec.EXACTLY))
                landscape.layout(0, 0, dp(640), dp(350))
            }
            layoutLandscape()
            val landscapeTile = requireNotNull(landscape.findChildForCell(0))
            val originalLandscapeArt = artRect(landscapeTile)
            landscape.refreshLabelOptions(shadow = true, singleLine = false)
            layoutLandscape()
            assertEquals(originalLandscapeArt, artRect(landscapeTile))
            val landscapeLabel = landscapeTile.findViewById<TextView>(R.id.app_label)
            assertTrue(landscapeLabel.top >= 0 && landscapeLabel.bottom <= landscapeTile.height)

            val scaledContext = appContext.createConfigurationContext(
                Configuration(appContext.resources.configuration).apply {
                    orientation = Configuration.ORIENTATION_PORTRAIT
                    fontScale = 1.6f
                },
            )
            val mixed = "صور العائلة Gallery والذكريات ومقاطع الفيديو Long mixed RTL label for the work profile"
            val accessibleName = "$mixed (Work)"
            val work = LauncherApp(AppKey("qa.labels", "Work", 42), mixed, ColorDrawable(Color.GREEN), accessibleName)
            val scaled = WorkspaceView(scaledContext).apply {
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                refreshLabelTypography(120, LabelFont.CONDENSED)
                refreshLabelOptions(shadow = false, singleLine = false)
                bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(work), 1 to CellContent.App(neighbor)))
            }
            fun layoutScaled() {
                scaled.measure(MeasureSpec.makeMeasureSpec(dp(240), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dp(800), MeasureSpec.EXACTLY))
                scaled.layout(0, 0, dp(240), dp(800))
            }
            layoutScaled()
            val workTile = requireNotNull(scaled.findChildForCell(0))
            val workLabel = workTile.findViewById<TextView>(R.id.app_label)
            assertEquals(mixed, workLabel.text.toString())
            assertEquals(accessibleName, workTile.contentDescription.toString())
            assertEquals(2, workLabel.layout.lineCount)
            assertTrue(workLabel.layout.getEllipsisCount(1) > 0)
            assertTrue(workLabel.left >= 0 && workLabel.right <= workTile.width && workLabel.bottom <= workTile.height)
            assertTrue(workTile.width >= dp(48) && workTile.height >= dp(48))
            assertFalse(workLabel.shadowRadius > 0f)
            // Layout.getLineWidth includes non-drawing trailing whitespace; inspect rendered pixels instead.
            assertTrue(workLabel.background == null)
            val margin = dp(4)
            val pixels = Bitmap.createBitmap(workLabel.width + 2 * margin, workLabel.height + 2 * margin, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(pixels)
            canvas.translate(margin.toFloat(), margin.toFloat())
            workLabel.draw(canvas)
            var painted = false
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                if (Color.alpha(pixels.getPixel(x, y)) != 0) {
                    painted = true
                    assertTrue("Label ink must stay inside its cell",
                        x in margin until margin + workLabel.width && y in margin until margin + workLabel.height)
                }
            }
            assertTrue("The mixed RTL label must actually draw", painted)
            pixels.recycle()

            val added = LauncherApp(AppKey("qa.labels", "Added"), "Newly bound app", ColorDrawable(Color.YELLOW))
            scaled.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(work), 1 to CellContent.App(neighbor), 2 to CellContent.App(added)))
            layoutScaled()
            val addedLabel = requireNotNull(scaled.findChildForCell(2)).findViewById<TextView>(R.id.app_label)
            assertEquals(2, addedLabel.maxLines)
            assertEquals(0f, addedLabel.shadowRadius, 0.001f)
            scaled.applyWallpaperLabelColor(Color.GRAY, 45, 20)
            assertTrue(workLabel.background == null)
            assertEquals(Color.GRAY, workLabel.currentTextColor)
            scaled.applyWallpaperLabelColor(Color.GRAY, 45, 50)
            assertEquals(effectiveAccentColor(Color.GRAY, homeLabelReferenceBackground(null), 50), workLabel.currentTextColor)
            assertNotEquals(Color.GRAY, workLabel.currentTextColor)
            assertTrue(workLabel.background == null)
            scaled.applyWallpaperLabelColor(Color.GRAY, 70, 50)
            val backing = requireNotNull(workLabel.backgroundTintList).defaultColor
            assertTrue(ColorUtils.calculateContrast(workLabel.currentTextColor, backing) >= 7.0)
            scaled.refreshLabelOptions(shadow = true, singleLine = false)
            assertTrue(ColorUtils.calculateContrast(workLabel.currentTextColor, requireNotNull(workLabel.backgroundTintList).defaultColor) >= 7.0)
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(verify)
        verify.get()
    }

    private fun verifyCompactLayout() {
        val context = ApplicationProvider.getApplicationContext<Context>()
            .createConfigurationContext(Configuration().apply { fontScale = 2f })
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).roundToInt()

        val appName = "Calendar and scheduling"
        val folderName = "Семейные фотографии"
        val workspace = WorkspaceView(context)
        workspace.bind(
            GridCanvas.DEFAULT,
            mapOf(
                0 to CellContent.App(LauncherApp(AppKey("qa.calendar", "Main"), appName, ColorDrawable(Color.BLUE))),
                1 to CellContent.FolderCell(Folder(1L, folderName, cellIndex = 1), memberCount = 2),
            ),
        )
        fun layout(height: Int, width: Int = 320) {
            val widthPx = dp(width)
            val heightPx = dp(height)
            workspace.measure(
                MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
            )
            workspace.layout(0, 0, widthPx, heightPx)
        }

        val tiles = listOf(workspace.getChildAt(0), workspace.getChildAt(1))
        val labels = tiles.map { it.findViewById<TextView>(R.id.app_label) }
        val artwork = tiles.map { it.findViewById<View>(R.id.app_icon) }
        layout(height = 560)
        val fullLineHeights = labels.map { it.height }
        val fullArtworkHeights = artwork.map { it.height }

        layout(height = 376)
        labels.forEachIndexed { i, label ->
            assertEquals("${label.text} should have room for the whole scaled line", fullLineHeights[i], label.height)
            assertTrue(label.layout.getEllipsisCount(0) > 0)
            assertTrue(label.bottom <= tiles[i].height)
            assertTrue(artwork[i].height in 1 until fullArtworkHeights[i])
            assertTrue(tiles[i].width >= dp(48) && tiles[i].height >= dp(48))
        }
        assertEquals(listOf(appName, folderName), tiles.map { it.contentDescription })

        // Landscape tiles can be shorter than the preferred artwork alone.
        layout(height = 560, width = 640)
        val landscapeLineHeights = labels.map { it.height }
        layout(height = 270, width = 640)
        labels.forEachIndexed { i, label ->
            assertEquals("Landscape must fit a complete label line", landscapeLineHeights[i], label.height)
            assertTrue(label.bottom <= tiles[i].height)
            assertTrue(artwork[i].height in 1 until fullArtworkHeights[i])
        }

        // A wide tile with no space above its label must still draw the app or folder art.
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            labels.forEachIndexed { i, label ->
                val tile = tiles[i]
                val icon = artwork[i]
                val height = landscapeLineHeights[i] + tile.paddingTop + tile.paddingBottom
                val width = tile.width
                tile.layoutDirection = direction
                tile.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                )
                tile.layout(0, 0, width, height)
                assertEquals("The scaled label must stay complete", landscapeLineHeights[i], label.height)
                assertEquals("Artwork must use the available height", landscapeLineHeights[i], icon.height)
                val gap = if (direction == View.LAYOUT_DIRECTION_RTL) icon.left - label.right else label.left - icon.right
                assertEquals(dp(4), gap)
                for (child in listOf(icon, label)) {
                    assertTrue(child.left >= tile.paddingLeft && child.right <= width - tile.paddingRight)
                    assertTrue(child.top >= tile.paddingTop && child.bottom <= height - tile.paddingBottom)
                }
            }
        }

        layout(height = 560)
        assertEquals(fullArtworkHeights, artwork.map { it.height })
    }
}
