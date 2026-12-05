package dev.vladon.vesna.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** Pure mapping rules of the Nova backup import (#284). */
class NovaBackupImportTest {
    @Test
    fun `component parses absolute relative and suffixed classes`() {
        assertEquals("pkg" to "pkg.Main", NovaBackupImport.component("#Intent;component=pkg/pkg.Main;end"))
        assertEquals("pkg" to "pkg.MainActivity", NovaBackupImport.component("component=pkg/.MainActivity"))
        assertEquals("pkg" to "pkg.Main", NovaBackupImport.component("component=pkg/Main"))
        assertEquals("pkg" to "pkg.Main", NovaBackupImport.component("component=pkg/pkg.Main#-1;end"))
        assertNull(NovaBackupImport.component("#Intent;action=android.intent.action.MAIN;end"))
        assertNull(NovaBackupImport.component("component=pkg/;end"))
    }

    @Test
    fun `work profile intents are detected`() {
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;l.profile=10;end"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;i.userid=1;end"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("l.profile=9223372036854775808"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("l.profile=0;i.userid=10"))
        assertEquals(false, NovaBackupImport.isWorkProfileIntent("l.profile=0000"))
        assertEquals(false, NovaBackupImport.isWorkProfileIntent("#Intent;component=pkg/pkg.Main;end"))
    }

    @Test
    fun `empty backup is rejected`() {
        assertThrows(LayoutSnapshotException::class.java) {
            NovaBackupImport.snapshotFrom(emptyMap(), emptyList(), emptyMap())
        }
    }

    @Test
    fun `desktop pins dock and folders map onto positions`() {
        val favorites = listOf(
            app(1, NovaBackupImport.DESKTOP_CONTAINER, cellX = 0, cellY = 0),
            app(2, NovaBackupImport.DESKTOP_CONTAINER, cellX = 1, cellY = 1),
            NovaFavoriteRow(3, 2, NovaBackupImport.DESKTOP_CONTAINER, 0, 2f, 0f, "Media", "#Intent;component=pkg/pkg.Main;end"),
            app(4, container = 3, cellX = 0, cellY = 0),
            app(5, container = 3, cellX = 1, cellY = 0),
            app(6, NovaBackupImport.HOTSEAT_CONTAINER, cellX = 2, cellY = 0),
            app(7, NovaBackupImport.HOTSEAT_CONTAINER, cellX = 0, cellY = 0),
        )
        val snapshot = NovaBackupImport.snapshotFrom(mapOf("desktop_grid" to "5x5"), favorites, emptyMap())

        assertEquals(5 to 5, snapshot.columns to snapshot.rows)
        assertEquals(listOf(0), snapshot.pages)
        assertEquals(1, snapshot.folders.size)
        assertEquals("Media" to 2, snapshot.folders[0].title to snapshot.folders[0].cell)
        // Reading order inside the folder; member pins carry the folder index.
        val members = snapshot.pins.filter { it.folderIndex != null }
        assertEquals(listOf(0 to 0, 0 to 1), members.map { it.folderIndex to it.cell })
        // Dock order follows cellX, not row order.
        assertEquals(listOf(7, 6).map { "pkg$it" }, snapshot.dock.map { it.packageName })
        // Desktop pin in cell (1,1) = linear 6.
        val top = snapshot.pins.first { it.packageName == "pkg2" }
        assertEquals(6, top.cell)
    }

    @Test
    fun `out of canvas items clamp into the canvas`() {
        val favorites = listOf(
            app(1, NovaBackupImport.DESKTOP_CONTAINER, cellX = 6, cellY = 0),
            app(2, NovaBackupImport.DESKTOP_CONTAINER, cellX = 4, cellY = 5),
        )
        val snapshot = NovaBackupImport.snapshotFrom(
            mapOf("desktop_grid_cols" to "7", "desktop_grid_rows" to "7"),
            favorites,
            emptyMap(),
        )
        assertEquals(5 to 6, snapshot.columns to snapshot.rows)
        assertEquals(listOf("pkg1", "pkg2"), snapshot.pins.map { it.packageName })
        assertEquals(listOf(4, 29), snapshot.pins.map { it.cell })
    }

    @Test
    fun `screens order by rank table and pages remap densely`() {
        val favorites = listOf(
            app(1, NovaBackupImport.DESKTOP_CONTAINER, screen = 10, cellX = 0, cellY = 0),
            app(2, NovaBackupImport.DESKTOP_CONTAINER, screen = 4, cellX = 1, cellY = 0),
        )
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), favorites, mapOf(4 to 0, 10 to 1))
        assertEquals(listOf(0, 1), snapshot.pages)
        assertEquals(1 to 0, snapshot.pins[0].pagePosition to snapshot.pins[0].cell)
        assertEquals(0 to 1, snapshot.pins[1].pagePosition to snapshot.pins[1].cell)
    }

    @Test
    fun `widgets shortcuts and work rows are skipped`() {
        val widget = NovaFavoriteRow(
            1, 4, NovaBackupImport.DESKTOP_CONTAINER, 0, 0f, 0f, "",
            "#Intent;component=pkg/pkg.Main;appWidgetProvider=pkg/pkg.Widget;end",
        )
        val shortcut = NovaFavoriteRow(
            2, 6, NovaBackupImport.DESKTOP_CONTAINER, 0, 1f, 0f, "",
            "#Intent;S.shortcut_id=abc;component=pkg/pkg.Main;end",
        )
        val work = NovaFavoriteRow(
            3, 0, NovaBackupImport.DESKTOP_CONTAINER, 0, 2f, 0f, "",
            "#Intent;component=pkg/pkg.Main;l.profile=10;end",
        )
        val app = app(4, NovaBackupImport.DESKTOP_CONTAINER, cellX = 3, cellY = 0, pkg = "good", cls = "good.Main")
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), listOf(app, widget, shortcut, work), emptyMap())
        assertEquals(listOf("good"), snapshot.pins.map { it.packageName })
        assertEquals(0, snapshot.dock.size)
    }

    @Test
    fun `half cell rounding collision keeps the first claim`() {
        val favorites = listOf(
            app(1, NovaBackupImport.DESKTOP_CONTAINER, cellX = 2, cellY = 2),
            app(2, NovaBackupImport.DESKTOP_CONTAINER, cellX = 2, cellY = 2),
        )
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), favorites, emptyMap())
        assertEquals(listOf("pkg1", "pkg2"), snapshot.pins.map { it.packageName })
        // The colliding item re-places onto the first free cell instead of dropping.
        assertEquals(listOf(12, 0), snapshot.pins.map { it.cell })
    }

    @Test
    fun `pages without renderable items are dropped`() {
        // Screen 1 holds only a widget row; screen 0 holds the only app.
        val widget = NovaFavoriteRow(
            1, 4, NovaBackupImport.DESKTOP_CONTAINER, 1, 0f, 0f, "",
            "#Intent;component=pkg/pkg.Main;appWidgetProvider=pkg/pkg.Widget;end",
        )
        val app = app(2, NovaBackupImport.DESKTOP_CONTAINER, screen = 0, cellX = 0, cellY = 0)
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), listOf(widget, app), emptyMap())
        assertEquals(listOf(0), snapshot.pages)
        assertEquals(0, snapshot.pins.single().pagePosition)
    }

    @Test
    fun `overflowing items land on a fresh trailing page`() {
        // Grid 5x4 = 20 cells on one Nova screen; 25 app pins overflow by five.
        val favorites = (0 until 25).map { index ->
            app(
                id = 100 + index,
                container = NovaBackupImport.DESKTOP_CONTAINER,
                screen = 0,
                cellX = index % 5,
                cellY = index / 5,
            )
        }
        val snapshot = NovaBackupImport.snapshotFrom(mapOf("desktop_grid" to "4x5"), favorites, emptyMap())
        assertEquals(listOf(0, 1), snapshot.pages)
        assertEquals(20, snapshot.pins.count { it.pagePosition == 0 })
        assertEquals(5, snapshot.pins.count { it.pagePosition == 1 })
    }

    @Test
    fun `folder members reference folder list order rather than id order`() {
        val favorites = listOf(
            NovaFavoriteRow(99, 2, NovaBackupImport.DESKTOP_CONTAINER, 0, 0f, 0f, "First", ""),
            NovaFavoriteRow(1, 2, NovaBackupImport.DESKTOP_CONTAINER, 0, 1f, 0f, "Second", ""),
            app(100, container = 99, cellX = 0, cellY = 0),
            app(101, container = 1, cellX = 0, cellY = 0),
        )
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), favorites, emptyMap())
        assertEquals("First", snapshot.folders[snapshot.pins.first { it.packageName == "pkg100" }.folderIndex!!].title)
        assertEquals("Second", snapshot.folders[snapshot.pins.first { it.packageName == "pkg101" }.folderIndex!!].title)
    }

    @Test
    fun `import requiring too many workspace pages is rejected`() {
        val favorites = (0..8).map { app(it + 1, NovaBackupImport.DESKTOP_CONTAINER, screen = it, cellX = 0, cellY = 0) }
        assertThrows(LayoutSnapshotException::class.java) {
            NovaBackupImport.snapshotFrom(emptyMap(), favorites, emptyMap())
        }
    }

    @Test
    fun `import with only widget rows is rejected`() {
        val widget = NovaFavoriteRow(
            1, 4, NovaBackupImport.DESKTOP_CONTAINER, 0, 0f, 0f, "",
            "#Intent;component=pkg/pkg.Main;appWidgetProvider=pkg/pkg.Widget;end",
        )
        assertThrows(LayoutSnapshotException::class.java) {
            NovaBackupImport.snapshotFrom(emptyMap(), listOf(widget), emptyMap())
        }
    }
}

private var appCounter = 0

private fun app(
    id: Int,
    container: Int,
    screen: Int = 0,
    cellX: Int,
    cellY: Int,
    pkg: String = "pkg$id",
    cls: String = "$pkg.activity.Main",
): NovaFavoriteRow = NovaFavoriteRow(
    id = id,
    itemType = 0,
    container = container,
    screen = screen,
    cellX = cellX.toFloat(),
    cellY = cellY.toFloat(),
    title = "",
    intent = "#Intent;action=android.intent.action.MAIN;component=$pkg/$cls;end",
)
