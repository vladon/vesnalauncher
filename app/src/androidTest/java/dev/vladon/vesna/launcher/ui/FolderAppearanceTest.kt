package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.FolderBackgroundShape
import dev.vladon.vesna.launcher.settings.FolderIconLayout
import dev.vladon.vesna.launcher.settings.FolderMode
import dev.vladon.vesna.launcher.settings.FolderPreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
class FolderAppearanceTest {
    @Test
    fun folderSurfaceAndForegroundFollowTheSelectedPaletteAndTheme() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "folder-colors-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int) = stored
        }
        try {
            val appearance = AppearancePreferences(isolated)
            for (palette in listOf(LauncherPalette.VESNA, LauncherPalette.OCEAN)) {
                appearance.palette = palette
                for (dark in listOf(false, true)) {
                    appearance.themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
                    val scheme = if (dark) palette.darkScheme else palette.lightScheme
                    val style = SurfaceStyle()
                    val surface = isolated.paletteFolderSurface(style)
                    assertEquals(scheme.surfaceContainerHigh.toArgb(), surface)
                    assertEquals(scheme.onSurface.toArgb(), isolated.paletteFolderForeground(style, surface))
                    val custom = SurfaceStyle(surface = Color.WHITE, text = Color.BLACK)
                    assertEquals(Color.WHITE, isolated.paletteFolderSurface(custom))
                    assertEquals(Color.BLACK, isolated.paletteFolderForeground(custom, Color.WHITE))
                }
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun pagingDefaultsToHorizontalWithoutWritingAndPreservesExplicitChoices() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "folder-appearance-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertEquals(false, stored.contains("folder_horizontal_paging"))
            assertTrue(FolderPreferences(stored).horizontalPaging)
            assertTrue(FolderPreferences(stored).snapshot().horizontalPaging)
            assertEquals(false, stored.contains("folder_horizontal_paging"))

            FolderPreferences(stored).horizontalPaging = false
            assertTrue(stored.contains("folder_horizontal_paging"))
            assertEquals(false, FolderPreferences(stored).snapshot().horizontalPaging)

            FolderPreferences(stored).horizontalPaging = true
            assertTrue(stored.contains("folder_horizontal_paging"))
            assertTrue(FolderPreferences(stored).snapshot().horizontalPaging)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun preciseFolderAndDesktopSizesPersistAndKeepIndependentValues() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "folder-scale-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(stored.edit().putInt("workspace_icon_scale_percent", 125)
                .putInt("folder_icon_percent", 126).commit())
            val before = stored.all.toMap()
            val desktop = WorkspacePreferences(stored)
            val folder = FolderPreferences(stored)
            assertEquals(125, desktop.iconScalePercent)
            assertEquals(126, folder.iconPercent)
            assertEquals(before, stored.all)
            assertTrue(folder.matchDesktopSize)

            desktop.iconScalePercent = 126
            assertEquals(126, WorkspacePreferences(stored).iconScalePercent)
            assertEquals(126, FolderPreferences(stored).iconPercent)
            desktop.iconScalePercent = 214
            assertEquals(214, WorkspacePreferences(stored).iconScalePercent)
            assertEquals(126, FolderPreferences(stored).iconPercent)
            folder.matchDesktopSize = false
            for (value in listOf(70, 125, 126, 200)) {
                folder.iconPercent = value
                assertEquals(value, FolderPreferences(stored).iconPercent)
                assertEquals(value, stored.getInt("folder_icon_percent", -1))
            }
            folder.iconPercent = 126
            folder.matchDesktopSize = true
            desktop.iconScalePercent = 125
            assertEquals(125, WorkspacePreferences(stored).iconScalePercent)
            assertEquals(126, FolderPreferences(stored).iconPercent)
            folder.matchDesktopSize = false
            assertEquals(126, FolderPreferences(stored).iconPercent)
            folder.iconPercent = 0
            assertEquals(70, FolderPreferences(stored).iconPercent)
            folder.iconPercent = 201
            assertEquals(200, FolderPreferences(stored).iconPercent)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun preferencesSurviveRecreationAndPreserveLegacyPaging() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "folder-appearance-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            stored.edit().putBoolean("folder_horizontal_paging", true).apply()
            val first = FolderPreferences(stored)
            assertTrue(first.horizontalPaging)
            first.mode = FolderMode.IMMERSIVE
            first.matchDesktopSize = false
            first.iconPercent = 130
            first.showLabels = false
            first.labelPercent = 125
            first.labelShadow = true
            first.shadow = false
            first.cornerRadius = 99
            first.showName = false
            first.cardBackground = false
            first.alignBottom = true
            first.rows = 2
            first.columns = 5
            first.iconLayout = FolderIconLayout.RADIAL_9
            first.backgroundShape = FolderBackgroundShape.HEXAGON_POINT
            first.clipToBackground = false
            first.outline = false
            first.matchWindowColor = false
            first.iconBackgroundColor = 0x88553311.toInt()
            val second = FolderPreferences(stored).snapshot()
            assertEquals(FolderMode.IMMERSIVE, second.mode)
            assertTrue(second.horizontalPaging)
            assertEquals(false, second.matchDesktopSize)
            assertEquals(130, second.iconPercent)
            assertEquals(false, second.showLabels)
            assertEquals(125, second.labelPercent)
            assertTrue(second.labelShadow)
            assertEquals(false, second.shadow)
            assertEquals(48, second.cornerRadius)
            assertEquals(false, second.showName)
            assertEquals(false, second.cardBackground)
            assertTrue(second.alignBottom)
            assertEquals(2, second.rows)
            assertEquals(5, second.columns)
            assertEquals(FolderIconLayout.RADIAL_9, second.iconLayout)
            assertEquals(FolderBackgroundShape.HEXAGON_POINT, second.backgroundShape)
            assertEquals(false, second.clipToBackground)
            assertEquals(false, second.outline)
            assertEquals(false, second.matchWindowColor)
            assertEquals(0x88553311.toInt(), second.iconBackgroundColor)
            FolderPreferences(stored).cornerRadius = -1
            assertEquals(0, FolderPreferences(stored).cornerRadius)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun actualPreviewClipsChangesLayoutsColorsAndRebindsExistingFolder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val saved = stored.all.filterKeys { it.startsWith("folder_") }
        val styles = SurfaceStylePreferences(context)
        val oldSurface = styles.get(StyleSurface.FOLDER).surface
        try {
            val prefs = FolderPreferences(context)
            prefs.backgroundShape = FolderBackgroundShape.ROUND
            prefs.iconLayout = FolderIconLayout.GRID_2
            prefs.clipToBackground = true
            prefs.outline = false
            prefs.matchWindowColor = true
            styles.set(StyleSurface.FOLDER, StyleColorRole.SURFACE, Color.CYAN)
            val pins = (0 until 9).map { index ->
                FolderPin(index.toLong() + 1, LauncherApp(AppKey("fixture.$index", "Main"), "App $index", ColorDrawable(Color.RED)))
            }
            val task = FutureTask<Unit> {
                val folder = Folder(42L, "Folder", cellIndex = 0)
                val cells = mapOf(0 to CellContent.FolderCell(folder, memberCount = pins.size))
                val members = mapOf(folder.id to pins)
                val workspace = WorkspaceView(context)
                workspace.bind(GridCanvas.DEFAULT, cells, folderContents = members)
                val tile = workspace.getChildAt(0)
                val image = tile.findViewById<ImageView>(R.id.app_icon)
                fun draw(): Bitmap {
                    val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                    image.drawable.setBounds(0, 0, 100, 100)
                    image.drawable.draw(Canvas(bitmap))
                    return bitmap
                }
                var bitmap = draw()
                assertEquals(Color.TRANSPARENT, bitmap.getPixel(4, 4))
                bitmap.recycle()
                prefs.clipToBackground = false
                workspace.bind(GridCanvas.DEFAULT, cells, folderContents = members)
                assertEquals(tile, workspace.getChildAt(0))
                bitmap = draw()
                assertEquals(Color.RED, bitmap.getPixel(4, 4))
                bitmap.recycle()
                prefs.clipToBackground = true
                prefs.backgroundShape = FolderBackgroundShape.SQUARE
                prefs.iconLayout = FolderIconLayout.GRID_3
                workspace.bind(GridCanvas.DEFAULT, cells, folderContents = members)
                bitmap = draw()
                assertNotEquals(Color.TRANSPARENT, bitmap.getPixel(1, 1))
                assertEquals(Color.RED, bitmap.getPixel(50, 50))
                bitmap.recycle()
                prefs.iconLayout = FolderIconLayout.RADIAL_9
                workspace.bind(GridCanvas.DEFAULT, cells, folderContents = members)
                bitmap = draw()
                val matchedColor = bitmap.getPixel(50, 50)
                assertNotEquals(Color.RED, matchedColor)
                bitmap.recycle()
                prefs.matchWindowColor = false
                prefs.iconBackgroundColor = 0xFF2255AA.toInt()
                workspace.bind(GridCanvas.DEFAULT, cells, folderContents = members)
                bitmap = draw()
                assertNotEquals(matchedColor, bitmap.getPixel(50, 50))
                assertEquals(0xFF2255AA.toInt(), bitmap.getPixel(50, 50))
                bitmap.recycle()
                prefs.matchWindowColor = true
                prefs.clipToBackground = false
                val preview = FolderPreviewDrawable(context.resources, pins)
                fun previewBitmap(): Bitmap {
                    val result = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                    preview.applyPreferences(context)
                    preview.setBounds(0, 0, 100, 100)
                    preview.draw(Canvas(result))
                    return result
                }
                prefs.backgroundShape = FolderBackgroundShape.ROUND
                prefs.iconLayout = FolderIconLayout.GRID_2
                val grid = previewBitmap()
                for (layout in FolderIconLayout.entries.filter { it != FolderIconLayout.GRID_2 }) {
                    prefs.iconLayout = layout
                    val variant = previewBitmap()
                    assertTrue("Layout $layout must draw differently from Grid", !grid.sameAs(variant))
                    variant.recycle()
                }
                grid.recycle()
                val emptyPreview = FolderPreviewDrawable(context.resources, emptyList())
                fun shapeBitmap(): Bitmap {
                    val result = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                    emptyPreview.applyPreferences(context)
                    emptyPreview.setBounds(0, 0, 100, 100)
                    emptyPreview.draw(Canvas(result))
                    return result
                }
                val round = shapeBitmap()
                for (shape in FolderBackgroundShape.entries.filter { it != FolderBackgroundShape.ROUND && it != FolderBackgroundShape.ADAPTIVE }) {
                    prefs.backgroundShape = shape
                    val variant = shapeBitmap()
                    assertTrue("Shape $shape must not draw as Round", !round.sameAs(variant))
                    variant.recycle()
                }
                prefs.backgroundShape = FolderBackgroundShape.ROUND
                prefs.outline = true
                val outlined = shapeBitmap()
                assertTrue("Outline must change the rendered edge", !round.sameAs(outlined))
                outlined.recycle()
                round.recycle()
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
            task.get()
        } finally {
            styles.set(StyleSurface.FOLDER, StyleColorRole.SURFACE, oldSurface)
            val edit = stored.edit()
            stored.all.keys.filter { it.startsWith("folder_") }.forEach(edit::remove)
            saved.forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is String -> edit.putString(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
            edit.commit()
        }
    }
}
