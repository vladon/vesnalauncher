package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.ui.FolderPreviewDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinIconRenderingTest {
    @Test
    fun onePlacementProjectsIndependentlyOntoEachSurfaceAndFolderPreview() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val key = AppKey("example.app", "example.app.Main")
        val original = ColorDrawable(Color.RED)
        val app = LauncherApp(key, "App", original)
        val spec = PinIconOverride.BuiltIn("clock").encode()
        val items = listOf(
            WorkspaceItem(1, key, Container.WORKSPACE, 0, iconOverride = spec),
            WorkspaceItem(2, key, Container.WORKSPACE, 1),
            WorkspaceItem(3, key, Container.DOCK, 0, iconOverride = spec),
            WorkspaceItem(4, key, Container.WORKSPACE, 0, folderId = 9, iconOverride = spec),
        )
        val home = ColorDrawable(Color.GREEN)
        val dock = ColorDrawable(Color.BLUE)
        val folder = ColorDrawable(Color.YELLOW)
        val artwork = mapOf(1L to home, 3L to dock, 4L to folder)
        val apps = mapOf(key to app)
        val cells = WorkspaceResolver.workspaceLayout(items, apps, emptyList(), artwork = artwork).cells
        assertSame(home, (cells.getValue(0) as CellContent.App).app.icon)
        assertSame(original, (cells.getValue(1) as CellContent.App).app.icon)
        assertNull((cells.getValue(1) as CellContent.App).app.pinIconOverride)
        assertSame(dock, WorkspaceResolver.dockLayout(items, apps, artwork = artwork).pins.single().app.icon)
        val members = WorkspaceResolver.folderContents(items, apps, artwork).getValue(9)
        assertSame(folder, members.single().app.icon)
        assertSame(original, app.icon)

        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val drawable = FolderPreviewDrawable(context.resources, members)
        drawable.applyPreferences(context)
        drawable.setBounds(0, 0, 128, 128)
        drawable.draw(Canvas(bitmap))
        val pixels = IntArray(128 * 128)
        bitmap.getPixels(pixels, 0, 128, 0, 0, 128, 128)
        assertTrue("The folder thumbnail must contain its member's selected artwork", pixels.any { it == Color.YELLOW })
        bitmap.recycle()

        val fallback = WorkspaceResolver.workspaceLayout(items, apps, emptyList()).cells.getValue(0) as CellContent.App
        assertSame(original, fallback.app.icon)
        assertEquals(spec, fallback.app.pinIconOverride)
    }
}
