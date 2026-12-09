package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.IconShapeMode
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class IconArtworkRebindTest {
    private class StatelessColor(private val color: Int) : Drawable() {
        override fun draw(canvas: Canvas) { canvas.drawRect(bounds, Paint().apply { this.color = this@StatelessColor.color }) }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }

    private fun app(color: Int) = LauncherApp(AppKey("fixture.artwork", "Main"), "App", StatelessColor(color))

    private fun bitmap(drawable: Drawable): Bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also {
        drawable.setBounds(0, 0, 100, 100)
        drawable.draw(Canvas(it))
    }

    @Test
    fun workspaceDockAndFolderThumbnailsRebindChangedArtwork() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val previousShape = IconShape.mode
            val baseContext = instrumentation.targetContext
            val preferenceName = "icon_artwork_rebind_${UUID.randomUUID()}"
            val context = object : ContextWrapper(baseContext) {
                override fun getSharedPreferences(name: String?, mode: Int) =
                    baseContext.getSharedPreferences(preferenceName, mode)
            }
            try {
                IconShape.mode = IconShapeMode.SYSTEM
                val old = app(Color.RED)
                val next = app(Color.BLUE)
                val folder = Folder(id = 91L, title = "Folder", cellIndex = 1)
                fun cells(app: LauncherApp) = mapOf(0 to CellContent.App(app), 1 to CellContent.FolderCell(folder, 1))
                fun members(app: LauncherApp) = mapOf(folder.id to listOf(FolderPin(2L, app)))
                val workspace = WorkspaceView(context)
                workspace.bind(GridCanvas.DEFAULT, cells(old), folderContents = members(old))
                val workspaceTile = requireNotNull(workspace.findChildForCell(0))
                val folderTile = requireNotNull(workspace.findChildForCell(1))
                val oldFolder = bitmap(folderTile.findViewById<ImageView>(R.id.app_icon).drawable)
                val dock = DockView(context)
                dock.bind(listOf(DockEntry.App(DockPin(1L, old)), DockEntry.Folder(folder)), members(old))
                val oldDockFolder = bitmap(dock.getChildAt(1).findViewById<ImageView>(R.id.app_icon).drawable)
                workspace.bind(GridCanvas.DEFAULT, cells(next), folderContents = members(next))
                dock.bind(listOf(DockEntry.App(DockPin(1L, next)), DockEntry.Folder(folder)), members(next))
                assertSame(workspaceTile, workspace.findChildForCell(0))
                assertEquals(Color.BLUE, bitmap(workspaceTile.findViewById<ImageView>(R.id.app_icon).drawable).getPixel(50, 50))
                assertEquals(Color.BLUE, bitmap(dock.getChildAt(0).findViewById<ImageView>(R.id.app_icon).drawable).getPixel(50, 50))
                val newFolder = bitmap(folderTile.findViewById<ImageView>(R.id.app_icon).drawable)
                val newDockFolder = bitmap(dock.getChildAt(1).findViewById<ImageView>(R.id.app_icon).drawable)
                assertFalse("Workspace folder thumbnail should change", oldFolder.sameAs(newFolder))
                assertFalse("Dock folder thumbnail should change", oldDockFolder.sameAs(newDockFolder))
                oldFolder.recycle(); newFolder.recycle(); oldDockFolder.recycle(); newDockFolder.recycle()
            } finally {
                IconShape.mode = previousShape
                baseContext.deleteSharedPreferences(preferenceName)
            }
        }
    }

    @Test
    fun drawerAndOpenFolderRebindDifferentStatelessDrawables() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val old = app(Color.RED)
        val next = app(Color.BLUE)
        val changed = CountDownLatch(2)
        val finished = CountDownLatch(2)
        lateinit var drawer: DrawerAppsAdapter
        lateinit var folder: FolderContentsAdapter
        instrumentation.runOnMainSync {
            drawer = DrawerAppsAdapter({}, { _, _ -> }, { _, _ -> }, {})
            folder = FolderContentsAdapter({}, { _, _ -> }, { _, _ -> }, { _, _ -> })
            drawer.submitList(listOf(DrawerEntry.App(old)))
            folder.submitList(listOf(FolderPin(1L, old)))
            val observer = object : RecyclerView.AdapterDataObserver() {
                override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) { changed.countDown() }
                override fun onItemRangeChanged(positionStart: Int, itemCount: Int) { changed.countDown() }
            }
            drawer.registerAdapterDataObserver(observer)
            folder.registerAdapterDataObserver(observer)
            drawer.submitList(listOf(DrawerEntry.App(next))) { finished.countDown() }
            folder.submitList(listOf(FolderPin(1L, next))) { finished.countDown() }
        }
        assertTrue("Diffs should finish", finished.await(5, TimeUnit.SECONDS))
        assertTrue("Both visible lists must rebind", changed.await(5, TimeUnit.SECONDS))
        instrumentation.runOnMainSync {
            val previousShape = IconShape.mode
            try {
                IconShape.mode = IconShapeMode.SYSTEM
                val parent = RecyclerView(instrumentation.targetContext)
                val drawerHolder = drawer.onCreateViewHolder(parent, drawer.getItemViewType(0))
                drawer.onBindViewHolder(drawerHolder, 0)
                val folderHolder = folder.onCreateViewHolder(parent, 0)
                folder.onBindViewHolder(folderHolder, 0)
                assertEquals(Color.BLUE, bitmap(drawerHolder.itemView.findViewById<ImageView>(R.id.app_icon).drawable).getPixel(50, 50))
                assertEquals(Color.BLUE, bitmap(folderHolder.itemView.findViewById<ImageView>(R.id.app_icon).drawable).getPixel(50, 50))
            } finally {
                IconShape.mode = previousShape
            }
        }
    }
}
