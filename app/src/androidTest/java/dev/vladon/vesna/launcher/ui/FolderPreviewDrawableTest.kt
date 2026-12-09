package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.FolderPreferences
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
class FolderPreviewDrawableTest {
    @Test
    fun refreshingPreferencesKeepsThePreviewTransparent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "folder-preview-alpha-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int) = prefs
        }
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        try {
            FolderPreferences(isolated).outline = true
            val preview = FolderPreviewDrawable(isolated.resources, emptyList())
            preview.applyPreferences(isolated)
            preview.alpha = 0
            preview.applyPreferences(isolated)
            preview.setBounds(0, 0, 100, 100)
            preview.draw(Canvas(bitmap))
            val pixels = IntArray(100 * 100)
            bitmap.getPixels(pixels, 0, 100, 0, 0, 100, 100)
            assertTrue("Preference refresh must preserve transparent artwork and outline", pixels.all { Color.alpha(it) == 0 })
        } finally {
            bitmap.recycle()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun previewUpdatesInPlaceWhenArtworkArrivesAndMirrorsMemberOrder() {
        val task = FutureTask<Unit> {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val workspace = WorkspaceView(context)
            val folder = Folder(1L, "Folder", cellIndex = 0)
            val first = FolderPin(1L, LauncherApp(AppKey("qa.preview.first", "Main"), "First"))
            val second = FolderPin(2L, LauncherApp(AppKey("qa.preview.second", "Main"), "Second"))
            val pending = mapOf(folder.id to listOf(first, second))
            workspace.bind(
                GridCanvas.DEFAULT,
                mapOf(0 to CellContent.FolderCell(folder, memberCount = 2)),
                folderContents = pending,
            )
            val tile = workspace.getChildAt(0)
            val image = tile.findViewById<ImageView>(R.id.app_icon)
            val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            fun draw(direction: Int = View.LAYOUT_DIRECTION_LTR) {
                bitmap.eraseColor(Color.TRANSPARENT)
                image.drawable.layoutDirection = direction
                image.drawable.setBounds(0, 0, 100, 100)
                image.drawable.draw(canvas)
            }

            draw()
            assertEquals(Color.TRANSPARENT, bitmap.getPixel(0, 0))
            assertNotEquals(Color.TRANSPARENT, bitmap.getPixel(23, 50))
            assertEquals(bitmap.getPixel(23, 50), bitmap.getPixel(77, 50))

            val red = first.copy(app = first.app.copy(icon = ColorDrawable(Color.RED)))
            val blue = second.copy(app = second.app.copy(icon = ColorDrawable(Color.BLUE)))
            val ready = mapOf(folder.id to listOf(red, blue))
            workspace.refreshFolderThumbnails(pending, ready)
            assertEquals(tile, workspace.getChildAt(0))
            draw()
            assertEquals(Color.RED, bitmap.getPixel(23, 50))
            assertEquals(Color.BLUE, bitmap.getPixel(77, 50))

            workspace.refreshFolderThumbnails(ready, mapOf(folder.id to listOf(blue, red)))
            draw()
            assertEquals(Color.BLUE, bitmap.getPixel(23, 50))
            draw(View.LAYOUT_DIRECTION_RTL)
            assertEquals(Color.RED, bitmap.getPixel(23, 50))
            assertEquals(Color.BLUE, bitmap.getPixel(77, 50))
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }
}
