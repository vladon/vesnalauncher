package dev.vladon.vesna.launcher.data

import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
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
        assertEquals("pkg" to "pkg.Main\$Home", NovaBackupImport.component("component=pkg/pkg.Main%24Home;end"))
        assertEquals("pkg" to "pkg.Main", NovaBackupImport.component("component=pkg/pkg.Main#0;end"))
        assertNull(NovaBackupImport.component("component=pkg/pkg.Main#11;end"))
        assertNull(NovaBackupImport.component("component=pkg/pkg.Main%2311;end"))
        assertNull(NovaBackupImport.component("component=pkg/pkg.Main#4294967296;end"))
        assertNull(NovaBackupImport.component("component=pkg/pkg.Main#-2;end"))
        assertNull(NovaBackupImport.component("component=pkg/pkg.Main#work;end"))
        assertNull(NovaBackupImport.component("#Intent;component=pkg/.Main#0;component=pkg/.Main#11;end"))
        assertNull(NovaBackupImport.component("component=pkg/;end"))
        assertNull(NovaBackupImport.component("#Intent;action=android.intent.action.MAIN;end"))
    }

    @Test
    fun `work profile intents are detected`() {
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;l.profile=10;end"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;i.userid=1;end"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;l.profile=4294967296;end"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;l.profile=0;i.userid=11;end"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;component=pkg/.Main#0;component=pkg/.Main#11;end"))
        assertEquals(true, NovaBackupImport.isWorkProfileIntent("#Intent;component=pkg/pkg.Main#11;end"))
        assertEquals(false, NovaBackupImport.isWorkProfileIntent("#Intent;l.profile=000;end"))
        assertEquals(false, NovaBackupImport.isWorkProfileIntent("#Intent;component=pkg/pkg.Main;end"))
    }

    @Test
    fun `non-finite desktop coordinates are rejected`() {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val invalidX = app(1, desktop, cellX = 0, cellY = 0).copy(cellX = Float.NaN)
        val invalidY = app(2, desktop, cellX = 0, cellY = 0).copy(cellY = Float.POSITIVE_INFINITY)
        for (favorite in listOf(invalidX, invalidY)) {
            assertThrows(LayoutSnapshotException::class.java) {
                NovaBackupImport.snapshotFrom(emptyMap(), listOf(favorite), emptyMap())
            }
        }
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
            NovaFavoriteRow(3, 2, NovaBackupImport.DESKTOP_CONTAINER, 0, 2f, 0f, "Media", "#Intent;component=pkg/pkg.Main;end", -1L),
            app(4, container = 3, screen = 8, cellX = 0, cellY = 0),
            app(5, container = 3, screen = 9, cellX = 1, cellY = 0),
            app(6, NovaBackupImport.HOTSEAT_CONTAINER, screen = 0, cellX = 2, cellY = 0),
            app(7, NovaBackupImport.HOTSEAT_CONTAINER, screen = 0, cellX = 0, cellY = 0),
        )
        val snapshot = NovaBackupImport.snapshotFrom(mapOf("desktop_grid" to "5x5"), favorites, emptyMap())

        assertEquals(5 to 5, snapshot.columns to snapshot.rows)
        assertEquals(false, snapshot.subgrid)
        assertEquals(listOf(0), snapshot.pages)
        assertEquals(1, snapshot.folders.size)
        assertEquals("Media" to 2, snapshot.folders[0].title to snapshot.folders[0].cell)
        // Reading order inside the folder; member pins carry the folder index.
        val members = snapshot.pins.filter { it.folderIndex != null }
        assertEquals(listOf(0 to 0, 0 to 1), members.map { it.folderIndex to it.cell })
        // Dock order follows cellX, not row order.
        assertEquals(listOf(7, 6).map { "pkg$it" }, snapshot.dock.filterIsInstance<DockPinSnapshot>().map { it.packageName })
        // Desktop pin in cell (1,1) = linear 6.
        val top = snapshot.pins.first { it.packageName == "pkg2" }
        assertEquals(6, top.cell)
    }

    @Test
    fun `dock folders preserve mixed order and members`() {
        val hotseat = NovaBackupImport.HOTSEAT_CONTAINER
        val rows = listOf(
            app(1, hotseat, cellX = 0, cellY = 0),
            NovaFavoriteRow(2, 2, hotseat, 0, 1f, 0f, "Tools", "", -1L),
            app(3, 2, cellX = 1, cellY = 0).copy(itemType = 6, title = "Second", intent = "#Intent;component=pkg3/pkg3.activity.Main;S.shortcut_id=deep%2Bid;end"),
            app(4, 2, cellX = 0, cellY = 0).copy(title = "First"),
            app(5, hotseat, cellX = 2, cellY = 0),
        )
        val result = NovaBackupImport.snapshotFrom(emptyMap(), rows, emptyMap())
        assertEquals(listOf(DockPinSnapshot("pkg1", "pkg1.activity.Main", null, null, null, slot = 0), DockFolderSnapshot(0, slot = 1), DockPinSnapshot("pkg5", "pkg5.activity.Main", null, null, null, slot = 2)), result.dock)
        assertEquals(FolderSnapshot("Tools", -1, -1), result.folders.single())
        assertEquals(listOf("First", "Second"), result.pins.map { it.customLabel })
        assertEquals("deep+id", result.pins[1].shortcutId)
        assertEquals(listOf(0, 0), result.pins.map { it.folderIndex })
        result.validateCollisions()
    }

    @Test
    fun `subgrid dimensions and fractional positions preserve Nova settings`() {
        for ((grid, dimensions) in listOf("4x4 subgrid" to (4 to 4), "6x5 subgrid" to (5 to 6))) {
            val (columns, rows) = dimensions
            val favorites = listOf(
                NovaFavoriteRow(1, 0, NovaBackupImport.DESKTOP_CONTAINER, 0, 2f, 0f, "Nova Settings",
                    "#Intent;component=com.teslacoilsw.launcher/.preferences.SettingsActivity;end",
                    -1L,
                ),
                app(2, NovaBackupImport.DESKTOP_CONTAINER, cellX = 0, cellY = 1).copy(cellY = 1.5f),
                app(3, NovaBackupImport.DESKTOP_CONTAINER, cellX = 1, cellY = 1).copy(cellY = 1.5f),
            )
            val snapshot = NovaBackupImport.snapshotFrom(mapOf("desktop_grid" to grid), favorites, emptyMap())
            assertEquals(columns to rows, snapshot.columns to snapshot.rows)
            assertEquals(true, snapshot.subgrid)
            assertEquals(listOf(2, columns, columns + 1), snapshot.pins.map { it.cell })
            assertEquals(1.5f, snapshot.pins[1].exactY)
            assertEquals(0f, snapshot.pins[1].exactX)
            assertEquals(1.5f, snapshot.pins[2].exactY)
            assertEquals(1f, snapshot.pins[2].exactX)
            val settings = snapshot.pins.first()
            assertEquals("Nova Settings", settings.customLabel)
            assertEquals("com.teslacoilsw.launcher", settings.packageName)
            assertEquals("com.teslacoilsw.launcher.preferences.SettingsActivity", settings.className)
        }
    }

    @Test
    fun `fractional folder coordinates survive and overlapping backups reflow without loss`() {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val favorites = listOf(
            app(1, desktop, cellX = 0, cellY = 0).copy(cellX = 0.5f),
            NovaFavoriteRow(2, 2, desktop, 0, 1f, 0f, "Folder", "", -1L),
            NovaFavoriteRow(3, 2, desktop, 0, 0f, 2.5f, "Fractional", "", -1L),
            app(4, container = 2, cellX = 0, cellY = 0),
            app(5, container = 3, cellX = 0, cellY = 0),
        )
        val snapshot = NovaBackupImport.snapshotFrom(mapOf("desktop_grid" to "4x4 subgrid"), favorites, emptyMap())
        snapshot.validateCollisions()
        assertEquals(2, snapshot.folders.size)
        assertEquals(3, snapshot.pins.size)
        val fractional = snapshot.folders.single { it.title == "Fractional" }
        assertEquals(8, fractional.cell)
        assertEquals(0f, fractional.exactX)
        assertEquals(2.5f, fractional.exactY)
        assertEquals(0.5f, snapshot.pins.single { it.packageName == "pkg1" }.exactX)
    }

    @Test
    fun `custom titles and activities survive on workspace folder and dock`() {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val favorites = listOf(
            app(1, desktop, cellX = 0, cellY = 0).copy(title = "Workspace title"),
            NovaFavoriteRow(2, 2, desktop, 0, 1f, 0f, "Folder", "", -1L),
            app(3, 2, cellX = 0, cellY = 0).copy(title = "Member title"),
            app(4, NovaBackupImport.HOTSEAT_CONTAINER, cellX = 0, cellY = 0).copy(title = "Dock title"),
        )
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), favorites, emptyMap())
        val workspace = snapshot.pins.first { it.packageName == "pkg1" }
        val member = snapshot.pins.first { it.packageName == "pkg3" }
        val dock = snapshot.dock.single() as DockPinSnapshot
        assertEquals("Workspace title" to "pkg1.activity.Main", workspace.customLabel to workspace.className)
        assertEquals("Member title" to "pkg3.activity.Main", member.customLabel to member.className)
        assertEquals(0, member.folderIndex)
        assertEquals("Dock title" to "pkg4.activity.Main", dock.customLabel to dock.className)
    }

    @Test
    fun `oversized column does not wrap and valid bottom right cell stays`() {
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
        assertEquals(mapOf("pkg1" to 0, "pkg2" to 29), snapshot.pins.associate { it.packageName to it.cell })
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
    fun `profile ids and component suffixes cannot turn work rows into personal apps`() {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val dock = NovaBackupImport.HOTSEAT_CONTAINER
        val rows = listOf(
            app(1, desktop, cellX = 0, cellY = 0).copy(profileId = -1L),
            app(2, desktop, cellX = 1, cellY = 0).copy(profileId = 0L),
            app(3, desktop, cellX = 2, cellY = 0).copy(profileId = null),
            app(4, desktop, cellX = 3, cellY = 0).copy(profileId = 11L),
            app(5, dock, cellX = 0, cellY = 0).copy(profileId = 4_294_967_296L),
            app(6, desktop, cellX = 4, cellY = 0).copy(profileId = -2L),
            NovaFavoriteRow(7, 2, desktop, 0, 0f, 1f, "Personal folder", "", 0L),
            app(8, 7, cellX = 0, cellY = 0).copy(profileId = 11L),
            app(9, 7, cellX = 1, cellY = 0).copy(profileId = -1L),
            NovaFavoriteRow(10, 2, desktop, 0, 1f, 1f, "Work folder", "", 11L),
            app(11, 10, cellX = 0, cellY = 0),
            app(12, desktop, cellX = 2, cellY = 1).copy(profileId = 0L, intent = "#Intent;component=pkg12/.Main#11;l.profile=0;end"),
            app(13, desktop, cellX = 3, cellY = 1).copy(profileId = -1L, intent = "#Intent;component=pkg13/.Main#0;i.userid=11;end"),
            app(14, desktop, cellX = 4, cellY = 1).copy(profileId = 0L, intent = "#Intent;component=pkg14/.Main#0;component=pkg14/.Main#11;end"),
        )
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), rows, emptyMap())
        assertEquals(setOf("pkg1", "pkg2", "pkg9"), snapshot.pins.map { it.packageName }.toSet())
        assertEquals(listOf("Personal folder"), snapshot.folders.map { it.title })
        assertEquals(emptyList<DockSnapshot>(), snapshot.dock)
        assertThrows(LayoutSnapshotException::class.java) {
            NovaBackupImport.snapshotFrom(emptyMap(), listOf(rows[3]), emptyMap())
        }
    }

    @Test
    fun `widgets and work rows are skipped while supported shortcuts import`() {
        val widget = NovaFavoriteRow(
            1, 4, NovaBackupImport.DESKTOP_CONTAINER, 71, 0f, 0f, "",
            "#Intent;component=pkg/pkg.Main;appWidgetProvider=pkg/pkg.Widget;end",
            -1L,
        )
        val shortcut = NovaFavoriteRow(
            2, 6, NovaBackupImport.DESKTOP_CONTAINER, 72, 1f, 0f, "",
            "#Intent;S.shortcut_id=abc;component=pkg/pkg.Main;end",
            -1L,
        )
        val work = NovaFavoriteRow(
            3, 0, NovaBackupImport.DESKTOP_CONTAINER, 73, 2f, 0f, "",
            "#Intent;component=pkg/pkg.Main;l.profile=10;end",
            -1L,
        )
        val unsupported = listOf(widget, work)
        val valid = app(4, NovaBackupImport.DESKTOP_CONTAINER, screen = 0, cellX = 0, cellY = 0)
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), unsupported + valid, emptyMap())
        assertEquals(listOf("pkg4"), snapshot.pins.map { it.packageName })
        assertEquals(0, snapshot.dock.size)
        assertEquals(listOf(0), snapshot.pages)
        val withShortcut = NovaBackupImport.snapshotFrom(emptyMap(), listOf(shortcut, valid), emptyMap())
        val shortcutPin = withShortcut.pins.first { it.packageName == "pkg" }
        assertEquals("abc", shortcutPin.shortcutId)
        assertThrows(LayoutSnapshotException::class.java) {
            NovaBackupImport.snapshotFrom(emptyMap(), unsupported, emptyMap())
        }
    }

    @Test
    fun `bottom row overflows without displacing valid coordinates on four and five columns`() {
        for (columns in listOf(4, 5)) {
            val desktop = NovaBackupImport.DESKTOP_CONTAINER
            val favorites = listOf(
                app(1, desktop, cellX = 4, cellY = 5),
                app(2, desktop, cellX = 0, cellY = 0),
                NovaFavoriteRow(3, 2, desktop, 0, 4f, 5f, "Overflow", "", -1L),
                app(4, container = 3, screen = 52, cellX = 0, cellY = 0),
                NovaFavoriteRow(5, 2, desktop, 0, 1f, 0f, "Valid", "", -1L),
                app(6, container = 5, screen = 53, cellX = 0, cellY = 0),
            )
            val prefs = mapOf("desktop_grid" to "5x$columns")
            val snapshot = NovaBackupImport.snapshotFrom(prefs, favorites, emptyMap())
            assertEquals(columns to 5, snapshot.columns to snapshot.rows)
            assertEquals(listOf(0), snapshot.pages)
            assertEquals(listOf("Overflow" to 3, "Valid" to 1), snapshot.folders.map { it.title to it.cell })
            assertEquals(mapOf("pkg4" to 0, "pkg6" to 1), snapshot.pins.filter { it.folderIndex != null }
                .associate { it.packageName to it.folderIndex })
            assertEquals(mapOf("pkg1" to 2, "pkg2" to 0), snapshot.pins.filter { it.folderIndex == null }
                .associate { it.packageName to it.cell })
            assertEquals(snapshot, NovaBackupImport.snapshotFrom(prefs, favorites.reversed(), emptyMap()))
        }
    }

    @Test
    fun `colliding pin spills to a new page only when the existing page is full`() {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val fullPage = List(25) { app(it + 1, desktop, cellX = it % 5, cellY = it / 5) }
        val extra = app(26, desktop, cellX = 4, cellY = 4).copy(cellX = 4.5f)
        val snapshot = NovaBackupImport.snapshotFrom(emptyMap(), fullPage + extra, emptyMap())

        assertEquals(listOf(0, 1), snapshot.pages)
        assertEquals(List(25) { 0 to it } + (1 to 0), snapshot.pins.map { it.pagePosition to it.cell })
    }

    @Test
    fun `dock page two retains sparse slots and geometry`() {
        val hotseat = NovaBackupImport.HOTSEAT_CONTAINER
        val rows = listOf(
            app(1, hotseat, cellX = 0, cellY = 0),
            app(2, hotseat, cellX = 4, cellY = 0),
            app(3, hotseat, screen = 1, cellX = 2, cellY = 0),
            app(4, hotseat, screen = 1, cellX = 3, cellY = 0).copy(profileId = 10L),
            app(5, hotseat, screen = 1, cellX = 4, cellY = 0).copy(profileId = null),
        )
        val snapshot = NovaBackupImport.snapshotFrom(mapOf("dock_grid_cols" to "5", "dock_pages_count" to "2"), rows, emptyMap())
        assertEquals(listOf(0, 4, 10), snapshot.dock.map { it.slot })
        assertEquals(5, snapshot.dockCapacity)
        assertEquals(2, snapshot.dockPageCount)
    }

    @Test
    fun `invalid dock coordinates and duplicate slots are rejected`() {
        val hotseat = NovaBackupImport.HOTSEAT_CONTAINER
        val valid = app(1, hotseat, cellX = 0, cellY = 0)
        val invalidRows = listOf(
            listOf(valid, app(2, hotseat, cellX = 0, cellY = 0)),
            listOf(valid.copy(cellX = Float.NaN)),
            listOf(valid.copy(cellX = 0.5f)),
            listOf(valid.copy(cellY = 1f)),
            listOf(valid.copy(screen = 5)),
            listOf(valid.copy(cellX = 8f)),
        )
        for (rows in invalidRows) {
            assertThrows(LayoutSnapshotException::class.java) {
                NovaBackupImport.snapshotFrom(emptyMap(), rows, emptyMap())
            }
        }
    }

    @Test
    fun `extra source screens are packed but an overfull workspace is rejected`() {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val onePerScreen = List(MAX_WORKSPACE_PAGES + 1) {
            app(it + 1, desktop, screen = it, cellX = 0, cellY = 0)
        }
        val packed = NovaBackupImport.snapshotFrom(emptyMap(), onePerScreen, emptyMap())
        assertEquals((0 until MAX_WORKSPACE_PAGES).toList(), packed.pages)
        assertEquals(packed.pages.map { it to 0 } + (0 to 1), packed.pins.map { it.pagePosition to it.cell })

        val tooMany = List(MAX_WORKSPACE_PAGES * 25 + 1) { app(it + 1, desktop, cellX = 0, cellY = 0) }
        assertThrows(LayoutSnapshotException::class.java) {
            NovaBackupImport.snapshotFrom(emptyMap(), tooMany, emptyMap())
        }
    }
}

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
    profileId = -1L,
)
