package dev.vladon.vesna.launcher.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.folderActionFromStorage
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Room migration verification through the unmodified production
 * [LauncherDatabase.build]: authentic historical schemas are seeded into a
 * unique disposable test file and migrated to version 21. A fresh install
 * exercises Room's on-create path.
 * Migration and Room's own post-migration schema + identity validation run
 * inside Room; any failure throws uncaught and fails the test.
 *
 * Historical sources (authentic Room-generated DDL of the era):
 * - v1: tag `v0.1.0` — `app/src/main/java/dev/vladon/vesna/launcher/data/LauncherDatabase.kt`
 *   (version 1, no migrations) + `WorkspaceItemEntity.kt`.
 * - v2: tag `v0.2.0` — same files, adds `userSerial INTEGER NOT NULL` inline.
 * - v3: tag `v0.4.2` — same files at version 3 (`MIGRATION_1_2`/`MIGRATION_2_3`):
 *   `folderId` on `workspace_items`, `folders` table without pages.
 * - v5: pre app-actions schema — `workspace_pages` + enforced `pageId` foreign
 *   keys (3→4) and `workspace_grid` (4→5); no shortcut/label columns.
 *
 * Fixture matrix: v1/v2 layout rows (page assignment derived), a full v3
 * workspace/dock/folder-member mix, an empty v3 database, a malformed v3
 * database (unknown container, orphan `folderId`, negative and duplicate
 * `cellIndex`), a v5 workspace/dock/folder mix, and a fresh install (default
 * page seed callback).
 *
 * Kept checks (not duplicated by Room): isolation fails fast before Room opens
 * (seeded file absent, production path/dir distinct, opened file IS the seeded
 * one), `PRAGMA user_version` = 21, surviving `(packageName, className)` index
 * columns plus the 3→4 `pageId` indices, row identity/container/cell/
 * userSerial/folderId, derived `pageId` (default page for top-level non-DOCK
 * rows, null for dock rows and folder members), folders on the default page,
 * exactly one page row (the default page, rank 0), data intact after
 * close/reopen. The 5→6 regression additionally proves the migrated schema
 * accepts action rows (`shortcutId` + cached `shortcutLabel`) and per-pin
 * `customLabel` writes/clears. Table_info, identity-hash equality and the
 * enforced page foreign keys (child column, parent table, `ON DELETE RESTRICT`
 * action) are deliberately not re-asserted: Room validates all of them itself
 * on open via its schema comparison. Process-death/reboot durability is a
 * separate task; the production database is never touched.
 */
@RunWith(AndroidJUnit4::class)
class RoomMigrationQaTest {

    private val appContext: Context = ApplicationProvider.getApplicationContext()

    /** Unique app-private directory per test instance (JUnit4: one instance per test). */
    private val isolatedDir: File =
        appContext.getDir("qa-room-migration-${UUID.randomUUID()}", Context.MODE_PRIVATE)

    /** The seeded file, named exactly what the production builder passes to Room. */
    private val seededDbFile: File = File(isolatedDir, BUILDER_DB_NAME)

    @Before
    fun ensureCleanTarget() {
        isolatedDir.listFiles()?.forEach { it.delete() }
        assertFalse("isolated test database must not pre-exist", seededDbFile.exists())
    }

    @After
    fun deleteIsolatedDirectory() {
        // ContextImpl.getDir prefixes "app_"; guard against deleting anything else.
        check(isolatedDir.name.contains("qa-room-migration-")) { "unexpected isolated dir: ${isolatedDir.name}" }
        appContext.deleteSharedPreferences("vesna_launcher_${seededDbFile.parentFile!!.name}")
        appContext.deleteSharedPreferences("gesture_work_targets_${seededDbFile.parentFile!!.name}")
        isolatedDir.deleteRecursively()
    }

    // ------------------------------------------------------------ test cases

    @Test
    fun migrationFromV1PreservesLayoutAndDerivesDefaults() = migrateAndVerify(
        version = 1,
        createItemsSql = SQL_CREATE_ITEMS_V1,
        rows = listOf(
            FixtureRow(id = 1, pkg = "dev.vladon.qa.fixture1", cls = ".AlphaActivity", container = "WORKSPACE", cell = 5),
            FixtureRow(id = 2, pkg = "dev.vladon.qa.fixture2", cls = ".BetaActivity", container = "DOCK", cell = 2),
            FixtureRow(id = 3, pkg = "dev.vladon.qa.fixture3", cls = ".GammaActivity", container = "WORKSPACE", cell = 9),
        ),
        expectedItems = listOf(
            WorkspaceItemEntity(id = 1, packageName = "dev.vladon.qa.fixture1", className = ".AlphaActivity", container = "WORKSPACE", cellIndex = 5, userSerial = 0, folderId = null, pageId = 1),
            WorkspaceItemEntity(id = 2, packageName = "dev.vladon.qa.fixture2", className = ".BetaActivity", container = "DOCK", cellIndex = 0, userSerial = 0, folderId = null, pageId = null),
            WorkspaceItemEntity(id = 3, packageName = "dev.vladon.qa.fixture3", className = ".GammaActivity", container = "WORKSPACE", cellIndex = 9, userSerial = 0, folderId = null, pageId = 1),
        ),
    )

    @Test
    fun migrationFromV2PreservesUserSerialsAndAddsFolders() = migrateAndVerify(
        version = 2,
        createItemsSql = SQL_CREATE_ITEMS_V2,
        rows = listOf(
            FixtureRow(id = 1, pkg = "dev.vladon.qa.fixture1", cls = ".AlphaActivity", container = "WORKSPACE", cell = 5, userSerial = 0),
            FixtureRow(id = 2, pkg = "dev.vladon.qa.fixture2", cls = ".BetaActivity", container = "DOCK", cell = 2, userSerial = 11),
        ),
        expectedItems = listOf(
            WorkspaceItemEntity(id = 1, packageName = "dev.vladon.qa.fixture1", className = ".AlphaActivity", container = "WORKSPACE", cellIndex = 5, userSerial = 0, folderId = null, pageId = 1),
            WorkspaceItemEntity(id = 2, packageName = "dev.vladon.qa.fixture2", className = ".BetaActivity", container = "DOCK", cellIndex = 0, userSerial = 11, folderId = null, pageId = null),
        ),
    )

    @Test
    fun migrationFromV3AssignsDefaultPageAndKeepsMembership() = migrateAndVerify(
        version = 3,
        createItemsSql = SQL_CREATE_ITEMS_V3,
        rows = listOf(
            FixtureRow(id = 1, pkg = "dev.vladon.qa.fixture1", cls = ".AlphaActivity", container = "WORKSPACE", cell = 5),
            FixtureRow(id = 2, pkg = "dev.vladon.qa.fixture2", cls = ".BetaActivity", container = "DOCK", cell = 2),
            FixtureRow(id = 3, pkg = "dev.vladon.qa.fixture3", cls = ".GammaActivity", container = "WORKSPACE", cell = 6, folderId = 1),
            FixtureRow(id = 4, pkg = "dev.vladon.qa.fixture4", cls = ".DeltaActivity", container = "DOCK", cell = 0, folderId = 1),
        ),
        expectedItems = listOf(
            WorkspaceItemEntity(id = 1, packageName = "dev.vladon.qa.fixture1", className = ".AlphaActivity", container = "WORKSPACE", cellIndex = 5, userSerial = 0, folderId = null, pageId = 1),
            WorkspaceItemEntity(id = 2, packageName = "dev.vladon.qa.fixture2", className = ".BetaActivity", container = "DOCK", cellIndex = 0, userSerial = 0, folderId = null, pageId = null),
            WorkspaceItemEntity(id = 3, packageName = "dev.vladon.qa.fixture3", className = ".GammaActivity", container = "WORKSPACE", cellIndex = 6, userSerial = 0, folderId = 1, pageId = null),
            WorkspaceItemEntity(id = 4, packageName = "dev.vladon.qa.fixture4", className = ".DeltaActivity", container = "DOCK", cellIndex = 0, userSerial = 0, folderId = 1, pageId = null),
        ),
        folders = listOf(
            FolderRow(id = 1, title = "Work", cellIndex = 9),
            FolderRow(id = 2, title = "Play", cellIndex = 10),
        ),
        expectedFolders = listOf(
            FolderEntity(id = 1, title = "Work", cellIndex = 9, pageId = 1),
            FolderEntity(id = 2, title = "Play", cellIndex = 10, pageId = 1),
        ),
    )

    @Test
    fun migrationFromV3EmptyDatabaseStillSeedsDefaultPage() = migrateAndVerify(
        version = 3,
        createItemsSql = SQL_CREATE_ITEMS_V3,
        rows = emptyList(),
        expectedItems = emptyList(),
    )

    @Test
    fun migrationFromV3MalformedRowsFallBackToDefaultPage() = migrateAndVerify(
        version = 3,
        createItemsSql = SQL_CREATE_ITEMS_V3,
        rows = listOf(
            // Unknown legacy container value: the migration treats it like any
            // non-DOCK row (the domain fallback resolves it to WORKSPACE, so
            // the row must end up on the default page to stay consistent).
            FixtureRow(id = 1, pkg = "dev.vladon.qa.fixture1", cls = ".EpsilonActivity", container = "WIDGET", cell = 4),
            FixtureRow(id = 2, pkg = "dev.vladon.qa.fixture2", cls = ".ZetaActivity", container = "DOCK", cell = 1),
            // Orphan folder membership (no matching folder row) must neither
            // crash the migration nor gain a page; a negative and a duplicate
            // cellIndex must be preserved verbatim.
            FixtureRow(id = 3, pkg = "dev.vladon.qa.fixture3", cls = ".EtaActivity", container = "WORKSPACE", cell = -3, folderId = 99),
            FixtureRow(id = 4, pkg = "dev.vladon.qa.fixture4", cls = ".ThetaActivity", container = "WORKSPACE", cell = 4),
        ),
        expectedItems = listOf(
            WorkspaceItemEntity(id = 1, packageName = "dev.vladon.qa.fixture1", className = ".EpsilonActivity", container = "WIDGET", cellIndex = 4, userSerial = 0, folderId = null, pageId = 1),
            WorkspaceItemEntity(id = 2, packageName = "dev.vladon.qa.fixture2", className = ".ZetaActivity", container = "DOCK", cellIndex = 0, userSerial = 0, folderId = null, pageId = null),
            WorkspaceItemEntity(id = 3, packageName = "dev.vladon.qa.fixture3", className = ".EtaActivity", container = "WORKSPACE", cellIndex = -3, userSerial = 0, folderId = 99, pageId = null),
            WorkspaceItemEntity(id = 4, packageName = "dev.vladon.qa.fixture4", className = ".ThetaActivity", container = "WORKSPACE", cellIndex = 4, userSerial = 0, folderId = null, pageId = 1),
        ),
        // folderId 99 has no matching folder row; the migration must not invent one.
        folders = emptyList(),
        expectedFolders = emptyList(),
    )

    @Test
    fun migrationFromV5PreservesRowsAndAddsNullableShortcutColumns() = migrateAndVerify(
        version = 5,
        createItemsSql = SQL_CREATE_ITEMS_V5,
        rows = listOf(
            FixtureRow(id = 1, pkg = "dev.vladon.qa.fixture1", cls = ".AlphaActivity", container = "WORKSPACE", cell = 5, pageId = 1),
            FixtureRow(id = 2, pkg = "dev.vladon.qa.fixture2", cls = ".BetaActivity", container = "DOCK", cell = 2),
            FixtureRow(id = 3, pkg = "dev.vladon.qa.fixture3", cls = ".GammaActivity", container = "WORKSPACE", cell = 6, folderId = 1),
        ),
        expectedItems = listOf(
            WorkspaceItemEntity(
                id = 1, packageName = "dev.vladon.qa.fixture1", className = ".AlphaActivity",
                container = "WORKSPACE", cellIndex = 5, userSerial = 0, folderId = null, pageId = 1,
                shortcutId = null, customLabel = null, shortcutLabel = null,
            ),
            WorkspaceItemEntity(
                id = 2, packageName = "dev.vladon.qa.fixture2", className = ".BetaActivity",
                container = "DOCK", cellIndex = 0, userSerial = 0, folderId = null, pageId = null,
                shortcutId = null, customLabel = null, shortcutLabel = null,
            ),
            WorkspaceItemEntity(
                id = 3, packageName = "dev.vladon.qa.fixture3", className = ".GammaActivity",
                container = "WORKSPACE", cellIndex = 6, userSerial = 0, folderId = 1, pageId = null,
                shortcutId = null, customLabel = null, shortcutLabel = null,
            ),
        ),
        folders = listOf(FolderRow(id = 1, title = "Work", cellIndex = 9, pageId = 1)),
        expectedFolders = listOf(FolderEntity(id = 1, title = "Work", cellIndex = 9, pageId = 1)),
        afterMigrate = { db ->
            // The migrated schema must accept saved action rows (publisher
            // package + profile + shortcut ID, with the cached label) and
            // per-pin label writes/clears on both migrated and new rows.
            val dao = db.workspaceItemDao()
            dao.insert(
                WorkspaceItemEntity(
                    packageName = "dev.vladon.qa.fixture1",
                    className = ".AlphaActivity",
                    container = dev.vladon.vesna.launcher.workspace.Container.WORKSPACE.name,
                    cellIndex = 7,
                    pageId = 1,
                    shortcutId = "share",
                    shortcutLabel = "Share",
                ),
            )
            val savedAction = dao.getAll().single { it.shortcutId == "share" }
            assertEquals("Share", savedAction.shortcutLabel)
            assertEquals(listOf("share"), dao.shortcutIds("dev.vladon.qa.fixture1", userSerial = 0))

            dao.updateCustomLabel(savedAction.id, "Send it")
            assertEquals("Send it", dao.getAll().single { it.id == savedAction.id }.customLabel)
            dao.updateCustomLabel(savedAction.id, null)
            assertNull(dao.getAll().single { it.id == savedAction.id }.customLabel)

            // The migrated ordinary app row keeps every new column NULL.
            val migratedApp = dao.getAll().single { it.id == 1L }
            assertNull(migratedApp.shortcutId)
            assertNull(migratedApp.shortcutLabel)
            assertNull(migratedApp.customLabel)
        },
    )

    @Test
    fun migrationFromV9KeepsRowsAndExactPositionsSurviveReopen() {
        assertIsolatedTarget()
        val itemsV9 = SQL_CREATE_ITEMS_V5.replace(
            "`pageId` INTEGER, ",
            "`pageId` INTEGER, `shortcutId` TEXT, `customLabel` TEXT, `shortcutLabel` TEXT, ",
        )
        val foldersV9 = SQL_CREATE_FOLDERS_V5.replace(
            "`pageId` INTEGER, ",
            "`pageId` INTEGER, `container` TEXT NOT NULL DEFAULT 'WORKSPACE', ",
        )
        val statements = listOf(
            "INSERT INTO workspace_pages (id, rank) VALUES (1, 0)",
            "INSERT INTO workspace_grid (id, columnCount, rowCount) VALUES (1, 4, 5)",
            "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (1, 'personal', 'Main', 'WORKSPACE', 0, 0, NULL, 1)",
            "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (2, 'work', 'Main', 'WORKSPACE', 3, 10, NULL, 1)",
            "INSERT INTO folders (id, title, cellIndex, pageId) VALUES (7, 'Tools', 8, 1)",
            "INSERT INTO folders (id, title, cellIndex, pageId, container) VALUES (8, 'Dock', 2, NULL, 'DOCK')",
            "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (3, 'member', 'Main', 'WORKSPACE', 0, 10, 7, NULL)",
            "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (4, 'dock.member', 'Main', 'DOCK', 0, 0, 8, NULL)",
            "INSERT INTO widgets (id, appWidgetId, providerPackage, providerClass, pageId, cellIndex, spanX, spanY, userSerial) VALUES (1, 42, 'provider', 'Widget', 1, 18, 1, 1, 0)",
        )
        seedHistoricalDatabase(9, Seed(
            createSql = itemsV9,
            folderCreateSql = null,
            extraCreateSqls = listOf(
                SQL_CREATE_PAGES_V5, foldersV9, SQL_CREATE_GRID_V5,
                SQL_CREATE_ITEMS_PAGE_INDEX_V5, SQL_CREATE_FOLDERS_PAGE_INDEX_V5,
                "CREATE TABLE IF NOT EXISTS widgets (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, appWidgetId INTEGER NOT NULL, providerPackage TEXT NOT NULL, providerClass TEXT NOT NULL, pageId INTEGER NOT NULL, cellIndex INTEGER NOT NULL, spanX INTEGER NOT NULL, spanY INTEGER NOT NULL, userSerial INTEGER NOT NULL)",
                "CREATE INDEX IF NOT EXISTS index_widgets_pageId ON widgets (pageId)",
                "CREATE INDEX IF NOT EXISTS index_widgets_appWidgetId ON widgets (appWidgetId)",
            ),
            inserts = statements.map { it to emptyArray<Any?>() },
        ))
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("UPDATE room_master_table SET identity_hash = '1e9c0d6bcf6fe6f05d76615049616136' WHERE id = 42")
        }
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            assertEquals(10L, readItems(db).single { it.id == 2L }.userSerial)
            assertEquals(7L, readItems(db).single { it.id == 3L }.folderId)
            assertNull(readItems(db).single { it.id == 1L }.exactY)
            assertNull(readFolders(db).single { it.id == 7L }.exactY)
            assertEquals("DOCK", readFolders(db).single { it.id == 8L }.container)
            assertEquals(8L, readItems(db).single { it.id == 4L }.folderId)
            assertEquals(1, runBlocking { db.widgetDao().count() })
            db.openHelper.writableDatabase.query(SimpleSQLiteQuery("SELECT ownerToken FROM widgets")).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }
            assertEquals(false, runBlocking { db.workspaceGridDao().get()?.subgrid })
            runBlocking {
                db.workspaceItemDao().updateWorkspacePosition(1, 0, 1, 0f, 0.5f)
                db.folderDao().updateWorkspacePosition(7, 8, 1, 0f, 2.5f)
                db.workspaceGridDao().set(WorkspaceGridEntity(columnCount = 4, rowCount = 5, subgrid = true))
            }
        }
        withOpenedDatabase { db ->
            assertEquals(true, runBlocking { db.workspaceGridDao().get()?.subgrid })
            assertEquals(0.5f, readItems(db).single { it.id == 1L }.exactY)
            assertEquals(2.5f, readFolders(db).single { it.id == 7L }.exactY)
            assertEquals("DOCK", readFolders(db).single { it.id == 8L }.container)
            assertEquals(8L, readItems(db).single { it.id == 4L }.folderId)
            assertEquals(7L, readItems(db).single { it.id == 3L }.folderId)
            assertEquals(1, runBlocking { db.widgetDao().count() })
            db.openHelper.writableDatabase.query(SimpleSQLiteQuery("SELECT ownerToken FROM widgets")).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }
        }
    }

    @Test
    fun migrationFromProductionV9PreservesWidgetAndLayout() {
        seedDualV9(hasContainer = false, hasOwnerToken = true)
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            db.openHelper.writableDatabase.query(SimpleSQLiteQuery("SELECT id, appWidgetId, ownerToken FROM widgets")).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(41L, cursor.getLong(0))
                assertEquals(42, cursor.getInt(1))
                assertEquals("install:owned", cursor.getString(2))
                assertFalse(cursor.moveToNext())
            }
            val folder = readFolders(db).single()
            assertEquals(7L, folder.id)
            assertEquals("Tools", folder.title)
            assertEquals(1L, folder.pageId)
            assertEquals("WORKSPACE", folder.container)
            assertEquals(7L, readItems(db).single { it.id == 3L }.folderId)
            assertEquals("kept label", readItems(db).single { it.id == 1L }.customLabel)
        }
        withOpenedDatabase { db -> assertWidgetAndMembership(db, "install:owned") }
    }

    @Test
    fun migrationFromV19PreservesOwnedWidget() {
        seedDualV9(false, true)
        advanceSeedTo(19)
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            assertWidgetAndMembership(db, "install:owned")
        }
        withOpenedDatabase { db -> assertWidgetAndMembership(db, "install:owned") }
    }

    @Test
    fun migrationFromV19PreservesNullWidgetOwner() {
        seedDualV9(true, false)
        advanceSeedTo(19)
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            assertWidgetAndMembership(db, null)
        }
        withOpenedDatabase { db -> assertWidgetAndMembership(db, null) }
    }

    @Test
    fun migrationFromReleasedV20PreservesOwnedWidgetAndAddsDrawerOverrides() {
        seedDualV9(hasContainer = false, hasOwnerToken = true)
        advanceSeedTo(20)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            assertEquals(20, raw.version)
            raw.execSQL("UPDATE room_master_table SET identity_hash = '15231bfe5e19ebb10956e8ecc8250b5d' WHERE id = 42")
        }
        val entry = DrawerAppOverrideEntity("personal", "Main", 0, "Drawer label", null)
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            assertWidgetAndMembership(db, "install:owned")
            runBlocking {
                assertTrue(db.drawerAppOverrideDao().getAll().isEmpty())
                db.drawerAppOverrideDao().put(entry)
            }
        }
        withOpenedDatabase { db ->
            assertWidgetAndMembership(db, "install:owned")
            assertEquals("kept label", readItems(db).single { it.id == 1L }.customLabel)
            assertEquals(listOf(entry), runBlocking { db.drawerAppOverrideDao().getAll() })
        }
    }

    @Test
    fun migrationFromVisualV20KeepsDrawerOverridesAndQuarantinesGestures() {
        seedDualV9(hasContainer = true, hasOwnerToken = false)
        advanceSeedTo(19)
        val icon = """{"type":"builtin","name":"clock"}"""
        val entry = DrawerAppOverrideEntity("member", "Main", 10, "Work label", icon)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL(
                "CREATE TABLE drawer_app_overrides (" +
                    "packageName TEXT NOT NULL, className TEXT NOT NULL, userSerial INTEGER NOT NULL, " +
                    "customLabel TEXT, iconOverride TEXT, PRIMARY KEY(packageName, className, userSerial))"
            )
            raw.execSQL(
                "INSERT INTO drawer_app_overrides VALUES ('member', 'Main', 10, 'Work label', ?)",
                arrayOf(icon)
            )
            raw.execSQL("UPDATE workspace_items SET swipePackage = 'work.target', swipeClass = 'Work', swipeUserSerial = 10 WHERE id = 1")
            raw.execSQL("UPDATE room_master_table SET identity_hash = '5bd4d6c5720539a7dcd7c65041c85b1d' WHERE id = 42")
            raw.version = 20
        }
        repeat(2) {
            withOpenedDatabase { db ->
                assertEquals(21, pragmaUserVersion(db))
                assertWidgetAndMembership(db, null)
                assertEquals(listOf(entry), runBlocking { db.drawerAppOverrideDao().getAll() })
                assertQuarantinedUp(readItems(db).single { it.id == 1L }, "work.target", "Work", 10L)
                LauncherDatabase.requireProtectedGestureTargets(db.openHelper.writableDatabase)
            }
        }
    }

    private fun assertWidgetAndMembership(db: LauncherDatabase, token: String?) {
        db.openHelper.writableDatabase.query(SimpleSQLiteQuery("SELECT id, appWidgetId, ownerToken FROM widgets")).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(41L, cursor.getLong(0))
            assertEquals(42, cursor.getInt(1))
            assertEquals(token, if (cursor.isNull(2)) null else cursor.getString(2))
            assertFalse(cursor.moveToNext())
        }
        assertEquals(7L, readItems(db).single { it.id == 3L }.folderId)
    }

    @Test
    fun migrationRejectsV9WithBothBranchColumns() = verifyUnsupportedV9(true, true)

    @Test
    fun migrationRejectsV9WithNeitherBranchColumn() = verifyUnsupportedV9(false, false)

    private fun verifyUnsupportedV9(hasContainer: Boolean, hasOwnerToken: Boolean) {
        seedDualV9(hasContainer, hasOwnerToken)
        try {
            withOpenedDatabase { }
            throw AssertionError("Unsupported v9 shape must reject migration")
        } catch (_: IllegalStateException) { }
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            assertEquals(9, raw.version)
            raw.rawQuery("SELECT COUNT(*) FROM workspace_items", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(2, c.getInt(0))
            }
            raw.rawQuery("SELECT COUNT(*) FROM widgets WHERE id = 41 AND appWidgetId = 42", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
            fun hasColumn(table: String, column: String): Boolean =
                raw.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    val name = c.getColumnIndexOrThrow("name")
                    var found = false
                    while (c.moveToNext()) if (c.getString(name) == column) found = true
                    found
                }
            assertEquals(hasContainer, hasColumn("folders", "container"))
            assertEquals(hasOwnerToken, hasColumn("widgets", "ownerToken"))
        }
    }

    @Test
    fun migrationRejectsUnsupportedV14WithoutDataLoss() = verifyUnsupportedV14("privatePayload")

    @Test
    fun migrationRejectsPartialUnsafeV14WithoutDataLoss() = verifyUnsupportedV14("legacyIntentUri")

    private fun verifyUnsupportedV14(column: String) {
        seedDualV9(false, true)
        advanceSeedTo(14)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN $column TEXT")
            raw.execSQL("UPDATE workspace_items SET $column = 'sentinel' WHERE id = 1")
        }
        try {
            withOpenedDatabase { }
            throw AssertionError("Unsupported v14 shape must reject migration")
        } catch (_: IllegalStateException) { }
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            assertEquals(14, raw.version)
            raw.rawQuery("SELECT $column FROM workspace_items WHERE id = 1", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("sentinel", c.getString(0))
            }
            raw.rawQuery("SELECT ownerToken FROM widgets WHERE id = 41", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("install:owned", c.getString(0))
            }
            raw.rawQuery("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'workspace_items_new'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test
    fun migrationQuarantinesEveryLegacyDirectionAndMalformedPayloadAcrossReopen() {
        seedDualV9(hasContainer = true, hasOwnerToken = false)
        advanceSeedTo(19)
        val folderUp = """{"kind":"app","package":"folder.work","class":"Work","user":10}"""
        val folderDown = """{"kind":"shortcut","package":"folder.personal","class":"Main","user":0,"id":"private-shortcut"}"""
        val first = """{"kind":"first"}"""
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("UPDATE workspace_items SET swipePackage = 'work.target', swipeClass = 'Work', swipeUserSerial = 10, swipeDownPackage = 'personal.target', swipeDownClass = 'Main', swipeDownUserSerial = 0 WHERE id = 1")
            raw.execSQL("UPDATE workspace_items SET swipePackage = 'partial.target', swipeClass = NULL, swipeUserSerial = NULL WHERE id = 3")
            raw.execSQL("UPDATE folders SET swipeUpAction = ?, swipeDownAction = ?, tapAction = ? WHERE id = 7", arrayOf(folderUp, folderDown, "broken private payload"))
            raw.execSQL("INSERT INTO folders (id, title, cellIndex, pageId, swipeUpAction) VALUES (8, 'Other', 9, 1, ?)", arrayOf(first))
        }
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)
        var savedTokens: List<String>? = null
        fun verify(db: LauncherDatabase, secretsPresent: Boolean) {
            LauncherDatabase.requireProtectedGestureTargets(db.openHelper.writableDatabase)
            val pin = readItems(db).single { it.id == 1L }
            val partial = readItems(db).single { it.id == 3L }
            assertNull(pin.swipeClass)
            assertNull(pin.swipeUserSerial)
            assertNull(pin.swipeDownClass)
            assertNull(pin.swipeDownUserSerial)
            assertNull(partial.swipeClass)
            assertNull(partial.swipeUserSerial)
            assertNull(partial.swipeDownPackage)
            assertNull(partial.swipeDownClass)
            assertNull(partial.swipeDownUserSerial)
            val folder = readFolders(db).single { it.id == 7L }
            val other = readFolders(db).single { it.id == 8L }
            assertEquals(first, other.swipeUpAction)
            assertNull(other.swipeDownAction)
            assertNull(other.tapAction)
            val tokens = listOf(pin.swipePackage, pin.swipeDownPackage, partial.swipePackage,
                folder.swipeUpAction, folder.swipeDownAction, folder.tapAction).map { requireNotNull(it) }
            assertTrue(tokens.all { it.startsWith("layout:work:") })
            assertEquals(tokens.size, tokens.toSet().size)
            savedTokens?.let { assertEquals(it, tokens) } ?: run { savedTokens = tokens }
            if (!secretsPresent) {
                tokens.forEach { assertNull(prefs.getString(it, null)) }
                return
            }
            val payloads = tokens.map { token ->
                val envelope = JSONObject(requireNotNull(prefs.getString(token, null)))
                assertEquals(FolderAction.None, folderActionFromStorage(envelope.toString()))
                assertEquals("legacy_quarantined", envelope.getString("kind"))
                envelope.getString("payload")
            }
            fun assertTarget(payload: String, pkg: String, cls: String?, serial: Long?) {
                val json = JSONObject(payload)
                assertEquals(pkg, json.getString("package"))
                if (cls == null) assertTrue(json.isNull("class")) else assertEquals(cls, json.getString("class"))
                if (serial == null) assertTrue(json.isNull("user")) else assertEquals(serial, json.getLong("user"))
            }
            assertTarget(payloads[0], "work.target", "Work", 10L)
            assertTarget(payloads[1], "personal.target", "Main", 0L)
            assertTarget(payloads[2], "partial.target", null, null)
            assertTarget(payloads[3], "folder.work", "Work", 10L)
            assertTarget(payloads[4], "folder.personal", "Main", 0L)
            assertEquals("private-shortcut", JSONObject(payloads[4]).getString("id"))
            assertEquals("broken private payload", payloads[5])
        }
        withOpenedDatabase { verify(it, true) }
        withOpenedDatabase { verify(it, true) }
        assertTrue(prefs.edit().clear().commit())
        withOpenedDatabase { verify(it, false) }
    }

    @Test
    fun failedProtectedPreferenceCommitRollsBackMigrationAndPreservesRows() {
        seedDualV9(false, true)
        advanceSeedTo(19)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("UPDATE workspace_items SET swipePackage = 'first.target', swipeClass = 'First', swipeUserSerial = 10 WHERE id = 1")
            raw.execSQL("UPDATE workspace_items SET swipePackage = 'second.target', swipeClass = 'Second', swipeUserSerial = 0 WHERE id = 3")
        }
        val isolated = IsolatedDbContext(appContext, seededDbFile)
        val delegate = isolated.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)
        var commits = 0
        val failing = object : SharedPreferences by delegate {
            override fun edit(): SharedPreferences.Editor {
                val editor = delegate.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                        editor.putString(key, value)
                        return this
                    }
                    override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor { editor.putStringSet(key, values); return this }
                    override fun putInt(key: String?, value: Int): SharedPreferences.Editor { editor.putInt(key, value); return this }
                    override fun putLong(key: String?, value: Long): SharedPreferences.Editor { editor.putLong(key, value); return this }
                    override fun putFloat(key: String?, value: Float): SharedPreferences.Editor { editor.putFloat(key, value); return this }
                    override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor { editor.putBoolean(key, value); return this }
                    override fun remove(key: String?): SharedPreferences.Editor { editor.remove(key); return this }
                    override fun clear(): SharedPreferences.Editor { editor.clear(); return this }
                    override fun commit(): Boolean {
                        commits++
                        return if (commits == 1) editor.commit() else false
                    }
                }
            }
        }
        val context = object : ContextWrapper(isolated) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "gesture_work_targets") failing else super.getSharedPreferences(name, mode)
        }
        val db = LauncherDatabase.build(context)
        try {
            try {
                db.openHelper.writableDatabase
                throw AssertionError("A failed protected preference commit must reject migration")
            } catch (_: IllegalStateException) { }
        } finally {
            db.close()
        }
        assertTrue("failure must follow a successful commit", commits >= 2)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            assertEquals(19, raw.version)
            raw.rawQuery("SELECT id, swipePackage, swipeClass, swipeUserSerial FROM workspace_items ORDER BY id", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1L, c.getLong(0))
                assertEquals("first.target", c.getString(1))
                assertEquals("First", c.getString(2))
                assertEquals(10L, c.getLong(3))
                assertTrue(c.moveToNext())
                assertEquals(3L, c.getLong(0))
                assertEquals("second.target", c.getString(1))
                assertEquals("Second", c.getString(2))
                assertEquals(0L, c.getLong(3))
                assertFalse(c.moveToNext())
            }
            raw.rawQuery("SELECT ownerToken FROM widgets WHERE id = 41", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("install:owned", c.getString(0))
            }
        }
        val committedToken = delegate.all.keys.single()
        withOpenedDatabase { reopened ->
            LauncherDatabase.requireProtectedGestureTargets(reopened.openHelper.writableDatabase)
            val tokens = readItems(reopened).filter { it.id == 1L || it.id == 3L }
                .map { requireNotNull(it.swipePackage) }
            assertEquals(2, tokens.size)
            assertTrue(tokens.contains(committedToken))
            assertEquals(2, tokens.toSet().size)
        }
    }

    @Test
    fun verifierRejectsRawTargetsInsteadOfTreatingThemAsPersonal() {
        withOpenedDatabase { db ->
            db.openHelper.writableDatabase.execSQL("INSERT INTO workspace_items (packageName, className, container, cellIndex, userSerial, pageId, swipePackage, swipeClass, swipeUserSerial) VALUES ('pin', 'Main', 'WORKSPACE', 0, 0, 1, 'target', 'Main', 0)")
            try {
                LauncherDatabase.requireProtectedGestureTargets(db.openHelper.writableDatabase)
                throw AssertionError("Inline personal targets must be rejected")
            } catch (_: IllegalStateException) { }
        }
    }

    @Test
    fun corruptDatabaseIsNotDeletedByProductionOpen() {
        assertIsolatedTarget()
        val sentinel = "not a SQLite database sentinel".toByteArray(Charsets.UTF_8)
        seededDbFile.writeBytes(sentinel)
        try {
            withOpenedDatabase { }
            throw AssertionError("Opening a corrupt database must fail")
        } catch (_: SQLiteException) { }
        assertTrue(seededDbFile.exists())
        assertTrue(sentinel.contentEquals(seededDbFile.readBytes()))
    }

    @Test
    fun migrationFromV12PreservesRowsAndPersistsSwipeTarget() {
        seedV10Fixture(true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("UPDATE workspace_items SET restoredPending = 1")
            raw.execSQL("CREATE TABLE workspace_state (id INTEGER NOT NULL PRIMARY KEY, seeded INTEGER NOT NULL, initialized INTEGER NOT NULL, legacySeedPending INTEGER NOT NULL)")
            raw.execSQL("INSERT INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 1, 1, 0)")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockCapacity INTEGER NOT NULL DEFAULT 5")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockPageCount INTEGER NOT NULL DEFAULT 2")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN activePageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN mainPageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN dockRepairPending INTEGER NOT NULL DEFAULT 0")
            raw.version = 12
        }
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            val items = readItems(db)
            assertEquals(3, items.size)
            val personal = items.single { it.id == 1L }
            assertEquals("personal", personal.packageName)
            assertEquals("WORKSPACE", personal.container)
            assertEquals(4, personal.cellIndex)
            assertEquals(0L, personal.userSerial)
            assertEquals(1L, personal.pageId)
            assertEquals(1.5f, personal.exactY)
            val work = items.single { it.id == 2L }
            assertEquals("work", work.packageName)
            assertEquals("DOCK", work.container)
            assertEquals(0, work.cellIndex)
            assertEquals(10L, work.userSerial)
            assertNull(work.pageId)
            val member = items.single { it.id == 3L }
            assertEquals("member", member.packageName)
            assertEquals("WORKSPACE", member.container)
            assertEquals(0, member.cellIndex)
            assertEquals(10L, member.userSerial)
            assertEquals(7L, member.folderId)
            assertNull(member.pageId)
            val folder = readFolders(db).single()
            assertEquals(7L, folder.id)
            assertEquals("Tools", folder.title)
            assertEquals(6, folder.cellIndex)
            assertEquals(1L, folder.pageId)
            items.forEach {
                assertNull(it.swipePackage)
                assertNull(it.swipeClass)
                assertNull(it.swipeUserSerial)
                assertNull(it.swipeDownPackage)
                assertNull(it.swipeDownClass)
                assertNull(it.swipeDownUserSerial)
                assertNull(it.legacyId)
                assertFalse(it.legacyRecreate)
                assertNull(it.configuredToken)
            }
            runBlocking { db.workspaceItemDao().updatePinSwipe(1, "clock", "clock.Main", 10L, null, null, null) }
            db.openHelper.writableDatabase.execSQL("UPDATE workspace_items SET legacyId = 'legacy-one', legacyRecreate = 1, configuredToken = 'committed-token' WHERE id = 1")
        }
        withOpenedDatabase { db ->
            val items = readItems(db)
            val personal = items.single { it.id == 1L }
            assertEquals("clock", personal.swipePackage)
            assertEquals("clock.Main", personal.swipeClass)
            assertEquals(10L, personal.swipeUserSerial)
            assertEquals("legacy-one", personal.legacyId)
            assertTrue(personal.legacyRecreate)
            assertEquals("committed-token", personal.configuredToken)
            assertEquals("work", items.single { it.id == 2L }.packageName)
            val member = items.single { it.id == 3L }
            assertEquals("member", member.packageName)
            assertEquals(7L, member.folderId)
        }
    }

    @Test
    fun migrationFromV16KeepsFolderMembersAndDefaultsToTapToOpen() {
        assertIsolatedTarget()
        seedV10Fixture(withRows = true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("CREATE TABLE workspace_state (id INTEGER NOT NULL PRIMARY KEY, seeded INTEGER NOT NULL, initialized INTEGER NOT NULL, legacySeedPending INTEGER NOT NULL, activePageId INTEGER NOT NULL DEFAULT 1, mainPageId INTEGER NOT NULL DEFAULT 1, dockRepairPending INTEGER NOT NULL DEFAULT 0)")
            raw.execSQL("INSERT INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 1, 1, 0)")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockCapacity INTEGER NOT NULL DEFAULT 5")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockPageCount INTEGER NOT NULL DEFAULT 2")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipePackage TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeClass TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeUserSerial INTEGER")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyId TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyRecreate INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN configuredToken TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeDownPackage TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeDownClass TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeDownUserSerial INTEGER")
            raw.version = 16
        }
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            val folder = readFolders(db).single()
            assertEquals(7L, folder.id)
            assertEquals("Tools", folder.title)
            assertFalse(folder.swipeToOpen)
            assertNull(folder.swipeUpAction)
            assertNull(folder.swipeDownAction)
            assertNull(folder.tapAction)
            assertEquals(7L, readItems(db).single { it.id == 3L }.folderId)
        }
    }

    @Test
    fun migrationFromV15PreservesUpAndInitializesDown() {
        assertIsolatedTarget()
        seedV10Fixture(withRows = true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("CREATE TABLE workspace_state (id INTEGER NOT NULL PRIMARY KEY, seeded INTEGER NOT NULL, initialized INTEGER NOT NULL, legacySeedPending INTEGER NOT NULL)")
            raw.execSQL("INSERT INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 1, 1, 0)")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockCapacity INTEGER NOT NULL DEFAULT 5")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockPageCount INTEGER NOT NULL DEFAULT 2")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN activePageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN mainPageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN dockRepairPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipePackage TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeClass TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeUserSerial INTEGER")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyId TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN configuredToken TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyRecreate INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("UPDATE workspace_items SET swipePackage = 'clock', swipeClass = 'clock.Main', swipeUserSerial = 10 WHERE id = 1")
            raw.version = 15
        }
        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            val items = readItems(db)
            val personal = items.single { it.id == 1L }
            assertEquals("personal", personal.packageName)
            assertEquals("Main", personal.className)
            assertEquals("WORKSPACE", personal.container)
            assertEquals(4, personal.cellIndex)
            assertEquals(0L, personal.userSerial)
            assertNull(personal.folderId)
            assertEquals(1L, personal.pageId)
            assertEquals(0f, personal.exactX)
            assertEquals(1.5f, personal.exactY)
            assertQuarantinedUp(personal, "clock", "clock.Main", 10L)
            items.forEach {
                assertNull(it.swipeDownPackage)
                assertNull(it.swipeDownClass)
                assertNull(it.swipeDownUserSerial)
            }
            runBlocking { db.workspaceItemDao().updatePinSwipe(1, "clock", "clock.Main", 10L, "notes", "notes.Main", 0L) }
        }
        withOpenedDatabase { db ->
            val personal = readItems(db).single { it.id == 1L }
            assertEquals("clock", personal.swipePackage)
            assertEquals("clock.Main", personal.swipeClass)
            assertEquals(10L, personal.swipeUserSerial)
            assertEquals("notes", personal.swipeDownPackage)
            assertEquals("notes.Main", personal.swipeDownClass)
            assertEquals(0L, personal.swipeDownUserSerial)
        }
    }

    @Test
    fun migrationFromUnsafeV14WithoutLegacyRecreateDiscardsPayloadButPreservesPlacements() {
        verifyUnsafeV14(false)
    }

    @Test
    fun migrationFromUnsafeV14WithLegacyRecreateDiscardsPayloadButPreservesPlacements() {
        verifyUnsafeV14(true)
    }

    private fun verifyUnsafeV14(withLegacyRecreate: Boolean) {
        assertIsolatedTarget()
        seedV10Fixture(withRows = true)
        val legacyId = "123e4567-e89b-12d3-a456-426614174000"
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("UPDATE workspace_items SET restoredPending = 1")
            raw.execSQL("CREATE TABLE workspace_state (id INTEGER NOT NULL PRIMARY KEY, seeded INTEGER NOT NULL, initialized INTEGER NOT NULL, legacySeedPending INTEGER NOT NULL)")
            raw.execSQL("INSERT INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 1, 1, 0)")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockCapacity INTEGER NOT NULL DEFAULT 5")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockPageCount INTEGER NOT NULL DEFAULT 2")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN activePageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN mainPageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN dockRepairPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipePackage TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeClass TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeUserSerial INTEGER")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyId TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyIntentUri TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyIcon TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyInstallTime INTEGER")
            if (withLegacyRecreate) {
                raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyRecreate INTEGER NOT NULL DEFAULT 0")
            }
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN configuredToken TEXT")
            raw.execSQL("UPDATE workspace_items SET legacyId = ?, legacyIntentUri = 'intent:#Intent;S.secret=private-token;end', legacyIcon = 'secret-icon-payload', legacyInstallTime = 123456, configuredToken = 'secret-token', customLabel = 'Private label', shortcutLabel = 'Private shortcut', swipePackage = 'clock', swipeClass = 'clock.Main', swipeUserSerial = 10 WHERE id = 1", arrayOf(legacyId))
            raw.version = 14
        }

        fun verifyPlacements(db: LauncherDatabase) {
            val items = readItems(db)
            assertEquals(3, items.size)
            val personal = items.single { it.id == 1L }
            assertEquals("personal", personal.packageName)
            assertEquals("WORKSPACE", personal.container)
            assertEquals(1L, personal.pageId)
            assertEquals(4, personal.cellIndex)
            assertEquals(legacyId, personal.legacyId)
            assertTrue(personal.legacyRecreate)
            assertEquals("secret-token", personal.configuredToken)
            assertNull(personal.customLabel)
            assertNull(personal.shortcutLabel)
            assertQuarantinedUp(personal, "clock", "clock.Main", 10L)
            val work = items.single { it.id == 2L }
            assertEquals("work", work.packageName)
            assertEquals("DOCK", work.container)
            assertEquals(0, work.cellIndex)
            assertEquals(10L, work.userSerial)
            assertNull(work.pageId)
            val member = items.single { it.id == 3L }
            assertEquals("member", member.packageName)
            assertEquals("WORKSPACE", member.container)
            assertEquals(0, member.cellIndex)
            assertEquals(10L, member.userSerial)
            assertEquals(7L, member.folderId)
            assertNull(member.pageId)
            val folder = readFolders(db).single()
            assertEquals(7L, folder.id)
            assertEquals("Tools", folder.title)
            assertEquals(6, folder.cellIndex)
            assertEquals(1L, folder.pageId)
        }

        withOpenedDatabase { db ->
            assertEquals(21, pragmaUserVersion(db))
            verifyPlacements(db)
            val columns = db.openHelper.writableDatabase.query(SimpleSQLiteQuery("PRAGMA table_info(workspace_items)")).use { cursor ->
                val names = mutableSetOf<String>()
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) names.add(cursor.getString(nameIndex))
                names
            }
            assertFalse(columns.contains("legacyIntentUri"))
            assertFalse(columns.contains("legacyIcon"))
            assertFalse(columns.contains("legacyInstallTime"))
        }
        withOpenedDatabase { db -> verifyPlacements(db) }
    }

    @Test
    fun migrationFromSafeV14PreservesLegacyMarkerAndOtherRows() {
        assertIsolatedTarget()
        seedV10Fixture(withRows = true)
        val legacyId = "123e4567-e89b-12d3-a456-426614174000"
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("UPDATE workspace_items SET restoredPending = 1")
            raw.execSQL("CREATE TABLE workspace_state (id INTEGER NOT NULL PRIMARY KEY, seeded INTEGER NOT NULL, initialized INTEGER NOT NULL, legacySeedPending INTEGER NOT NULL)")
            raw.execSQL("INSERT INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 1, 1, 0)")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockCapacity INTEGER NOT NULL DEFAULT 5")
            raw.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockPageCount INTEGER NOT NULL DEFAULT 2")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN activePageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN mainPageId INTEGER NOT NULL DEFAULT 1")
            raw.execSQL("ALTER TABLE workspace_state ADD COLUMN dockRepairPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipePackage TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeClass TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeUserSerial INTEGER")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyId TEXT")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyRecreate INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN configuredToken TEXT")
            raw.execSQL("UPDATE workspace_items SET legacyId = ?, legacyRecreate = 0, configuredToken = 'safe-token', customLabel = 'Custom label', shortcutLabel = 'Shortcut label', swipePackage = 'clock', swipeClass = 'clock.Main', swipeUserSerial = 10 WHERE id = 1", arrayOf(legacyId))
            raw.version = 14
        }

        fun verifyRows(db: LauncherDatabase) {
            assertEquals(21, pragmaUserVersion(db))
            val items = readItems(db)
            assertEquals(3, items.size)
            val personal = items.single { it.id == 1L }
            assertEquals(1L, personal.id)
            assertEquals("personal", personal.packageName)
            assertEquals("WORKSPACE", personal.container)
            assertEquals(1L, personal.pageId)
            assertEquals(4, personal.cellIndex)
            assertEquals(legacyId, personal.legacyId)
            assertFalse(personal.legacyRecreate)
            assertEquals("safe-token", personal.configuredToken)
            assertEquals("Custom label", personal.customLabel)
            assertEquals("Shortcut label", personal.shortcutLabel)
            assertQuarantinedUp(personal, "clock", "clock.Main", 10L)
            val work = items.single { it.id == 2L }
            assertEquals("work", work.packageName)
            assertEquals("DOCK", work.container)
            assertEquals(0, work.cellIndex)
            assertEquals(10L, work.userSerial)
            assertNull(work.pageId)
            val member = items.single { it.id == 3L }
            assertEquals("member", member.packageName)
            assertEquals("WORKSPACE", member.container)
            assertEquals(0, member.cellIndex)
            assertEquals(10L, member.userSerial)
            assertEquals(7L, member.folderId)
            assertNull(member.pageId)
            val folder = readFolders(db).single()
            assertEquals(7L, folder.id)
            assertEquals("Tools", folder.title)
            assertEquals(6, folder.cellIndex)
            assertEquals(1L, folder.pageId)
        }

        withOpenedDatabase { db -> verifyRows(db) }
        withOpenedDatabase { db -> verifyRows(db) }
    }

    @Test
    fun releasedMainUnseededEmptyLayoutSeedsWhenAppsArrive() = verifyReleasedMainEmptySeed(false)

    @Test
    fun releasedMainMissingSeedPreferenceSeedsWhenAppsArrive() = verifyReleasedMainEmptySeed(null)

    @Test
    fun releasedMainIntentionallyEmptySeededLayoutStaysEmpty() = verifyReleasedMainEmptySeed(true)

    private fun verifyReleasedMainEmptySeed(oldSeeded: Boolean?) {
        seedDualV9(false, true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DELETE FROM workspace_items")
            raw.execSQL("DELETE FROM folders")
            raw.execSQL("DELETE FROM widgets")
        }
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        if (oldSeeded != null) assertTrue(prefs.edit().putBoolean("workspace_seeded", oldSeeded).commit())
        var expectedItems = emptyList<WorkspaceItemEntity>()
        withOpenedDatabase { db ->
            runBlocking {
                val state = requireNotNull(db.workspaceStateDao().get())
                assertEquals(oldSeeded ?: false, state.seeded)
                assertEquals(oldSeeded ?: false, state.initialized)
                assertFalse(state.legacySeedPending)
                assertTrue(db.workspaceItemDao().getAll().isEmpty())
                assertTrue(db.folderDao().getAll().isEmpty())
                assertEquals(0, db.widgetDao().count())
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                val candidate = dev.vladon.vesna.launcher.apps.LauncherApp(
                    dev.vladon.vesna.launcher.apps.AppKey("candidate", "Main"), "Candidate",
                )
                assertEquals(oldSeeded != true, repo.seedOrAdopt(listOf(candidate)))
                expectedItems = db.workspaceItemDao().getAll()
                if (oldSeeded == true) {
                    assertTrue(expectedItems.isEmpty())
                } else {
                    assertEquals(1, expectedItems.size)
                    assertEquals("candidate", expectedItems.single().packageName)
                    assertEquals("Main", expectedItems.single().className)
                }
                val resultingState = requireNotNull(db.workspaceStateDao().get())
                assertTrue(resultingState.seeded)
                assertTrue(resultingState.initialized)
                assertFalse(resultingState.legacySeedPending)
            }
        }
        withOpenedDatabase { db ->
            runBlocking {
                assertEquals(expectedItems, db.workspaceItemDao().getAll())
                assertTrue(db.folderDao().getAll().isEmpty())
                assertEquals(0, db.widgetDao().count())
                val state = requireNotNull(db.workspaceStateDao().get())
                assertTrue(state.seeded)
                assertTrue(state.initialized)
                assertFalse(state.legacySeedPending)
            }
        }
    }

    @Test
    fun releasedMainUnseededNonemptyLayoutIsAdoptedWithoutReplacingRows() {
        seedDualV9(false, true)
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putBoolean("workspace_seeded", false).commit())
        var expectedItems = emptyList<WorkspaceItemEntity>()
        var expectedFolders = emptyList<FolderEntity>()
        var expectedWidgets = emptyList<WidgetEntity>()
        withOpenedDatabase { db ->
            runBlocking {
                val state = requireNotNull(db.workspaceStateDao().get())
                assertFalse(state.seeded)
                assertFalse(state.initialized)
                expectedItems = db.workspaceItemDao().getAll()
                expectedFolders = db.folderDao().getAll()
                expectedWidgets = db.widgetDao().all()
                assertTrue(expectedItems.isNotEmpty())
                assertTrue(expectedFolders.isNotEmpty())
                assertEquals(1, expectedWidgets.size)
                assertWidgetAndMembership(db, "install:owned")
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                val candidate = dev.vladon.vesna.launcher.apps.LauncherApp(
                    dev.vladon.vesna.launcher.apps.AppKey("candidate", "Main"), "Candidate",
                )
                assertFalse(repo.seedOrAdopt(listOf(candidate)))
                assertEquals(expectedItems, db.workspaceItemDao().getAll())
                assertEquals(expectedFolders, db.folderDao().getAll())
                assertEquals(expectedWidgets, db.widgetDao().all())
                assertWidgetAndMembership(db, "install:owned")
                val adopted = requireNotNull(db.workspaceStateDao().get())
                assertTrue(adopted.seeded)
                assertTrue(adopted.initialized)
            }
        }
        withOpenedDatabase { db ->
            runBlocking {
                assertEquals(expectedItems, db.workspaceItemDao().getAll())
                assertEquals(expectedFolders, db.folderDao().getAll())
                assertEquals(expectedWidgets, db.widgetDao().all())
                assertWidgetAndMembership(db, "install:owned")
                val state = requireNotNull(db.workspaceStateDao().get())
                assertTrue(state.seeded)
                assertTrue(state.initialized)
            }
        }
    }

    @Test
    fun migrationFromV10ProtectsAllProfilesAndImportsLegacySeedOnce() {
        assertIsolatedTarget()
        seedV10Fixture(withRows = true)
        val prefsName = "migration-v10-${UUID.randomUUID()}"
        val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().putBoolean("workspace_seeded", true)
            .putStringSet("restored_pending_packages", setOf("legacy:0")).commit()
        try {
            withOpenedDatabase { db ->
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                runBlocking {
                    assertTrue(repo.isSeeded())
                    val rows = db.workspaceItemDao().getAll()
                    assertEquals(3, rows.size)
                    assertTrue(rows.all { it.restoredPending })
                    assertEquals(1.5f, rows.single { it.id == 1L }.exactY)
                    repo.confirmInstalledPackages { _, _ -> false }
                    repo.removeAllForPackage("personal", 0)
                    assertEquals(rows, db.workspaceItemDao().getAll())
                }
            }
            prefs.edit().clear().commit()
            withOpenedDatabase { db ->
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                runBlocking {
                    assertTrue(repo.isSeeded())
                    assertTrue(db.workspaceItemDao().getAll().all { it.restoredPending })
                    repo.confirmInstalledPackages { pkg, serial -> pkg == "personal" && serial == 0L }
                    assertFalse(db.workspaceItemDao().getAll().single { it.id == 1L }.restoredPending)
                    assertTrue(db.workspaceItemDao().getAll().filter { it.userSerial == 10L }.all { it.restoredPending })
                }
            }
        } finally {
            appContext.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun migrationFromV10EmptyDatabaseRemainsInitializedWhenLegacySeedIsFalse() {
        assertIsolatedTarget()
        seedV10Fixture(withRows = false)
        val prefsName = "migration-empty-v10-${UUID.randomUUID()}"
        val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        try {
            withOpenedDatabase { db ->
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                runBlocking {
                    assertFalse(repo.isSeeded())
                    val candidate = dev.vladon.vesna.launcher.apps.LauncherApp(
                        dev.vladon.vesna.launcher.apps.AppKey("candidate", "Main"), "Candidate",
                    )
                    assertFalse(repo.seedOrAdopt(listOf(candidate)))
                    assertTrue(db.workspaceItemDao().getAll().isEmpty())
                }
            }
        } finally {
            appContext.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun restoredStateAndPendingProtectionSurviveDatabaseReopen() {
        assertIsolatedTarget()
        val prefsName = "restored-reopen-${UUID.randomUUID()}"
        val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        try {
            withOpenedDatabase { db ->
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                runBlocking {
                    repo.applyRestore(LayoutSnapshot(4, 5, false, listOf(0), emptyList(), emptyList(),
                        listOf(PinSnapshot("restored", "Main", 0, 4, null, null, null, null, 0f, 1.5f))))
                }
            }
            prefs.edit().clear().commit()
            withOpenedDatabase { db ->
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                runBlocking {
                    assertFalse(repo.isSeeded())
                    val row = db.workspaceItemDao().getAll().single()
                    assertTrue(row.restoredPending)
                    assertEquals(1.5f, row.exactY)
                    repo.confirmInstalledPackages { _, _ -> false }
                    repo.removeAllForPackage("restored", 0)
                    assertEquals(row, db.workspaceItemDao().getAll().single())
                    val candidate = dev.vladon.vesna.launcher.apps.LauncherApp(
                        dev.vladon.vesna.launcher.apps.AppKey("candidate", "Main"), "Candidate",
                    )
                    assertFalse(repo.seedOrAdopt(listOf(candidate)))
                    repo.confirmInstalledPackages { pkg, serial -> pkg == "restored" && serial == 0L }
                    repo.removeAllForPackage("restored", 0)
                    assertTrue(db.workspaceItemDao().getAll().isEmpty())
                }
            }
        } finally {
            appContext.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun releasedMainSparseDockUsesFourSlotsWhenCapacityWasNeverSaved() = verifyReleasedMainSparseDock(null)

    @Test
    fun releasedMainSparseDockHonorsExplicitSavedCapacity() = verifyReleasedMainSparseDock(6)

    private fun verifyReleasedMainSparseDock(savedCapacity: Int?) {
        seedDualV9(false, true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            listOf(0, 2, 3, 4, 9).forEachIndexed { index, cell ->
                raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (?, ?, 'Main', 'DOCK', ?, ?, NULL, NULL)",
                    arrayOf<Any>(10 + index, "dock.$index", cell, if (index % 2 == 0) 0 else 10))
            }
            raw.execSQL("UPDATE workspace_items SET container = 'DOCK', cellIndex = 21 WHERE id = 3")
        }
        if (savedCapacity != null) {
            val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
            assertTrue(prefs.edit().putInt("dock_capacity", savedCapacity).commit())
        }
        fun verify(db: LauncherDatabase) {
            val items = readItems(db)
            val pins = (10L..14L).map { id -> items.single { it.id == id } }
            assertEquals(listOf(10L, 11L, 12L, 13L, 14L), pins.map { it.id })
            assertEquals(listOf(0L, 10L, 0L, 10L, 0L), pins.map { it.userSerial })
            assertTrue(pins.all { it.container == "DOCK" && it.folderId == null })
            assertEquals(if (savedCapacity == null) listOf(0, 1, 2, 3, 8) else listOf(0, 1, 2, 3, 4), pins.map { it.cellIndex })
            val member = items.single { it.id == 3L }
            assertEquals("DOCK", member.container)
            assertEquals(7L, member.folderId)
            assertEquals(21, member.cellIndex)
            assertWidgetAndMembership(db, "install:owned")
            runBlocking {
                val grid = requireNotNull(db.workspaceGridDao().get())
                assertEquals(savedCapacity ?: 4, grid.dockCapacity)
                assertEquals(2, grid.dockPageCount)
                assertFalse(db.workspaceStateDao().get()!!.dockRepairPending)
            }
        }
        withOpenedDatabase { verify(it) }
        withOpenedDatabase { verify(it) }
    }

    @Test
    fun releasedMainDockTiesUseStableOrderAndKeepFolderMembers() {
        seedDualV9(false, true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            listOf(5, 5, 9).forEachIndexed { index, cell ->
                raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (?, ?, 'Main', 'DOCK', ?, 0, NULL, NULL)",
                    arrayOf<Any>(10 + index, "dock.$index", cell))
            }
        }
        advanceSeedTo(11)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("UPDATE folders SET container = 'DOCK', cellIndex = 5, pageId = NULL WHERE id = 7")
        }
        fun verify(db: LauncherDatabase) {
            val items = readItems(db)
            assertEquals(0, items.single { it.id == 10L }.cellIndex)
            assertEquals(1, items.single { it.id == 11L }.cellIndex)
            assertEquals(3, items.single { it.id == 12L }.cellIndex)
            val folder = readFolders(db).single { it.id == 7L }
            assertEquals("DOCK", folder.container)
            assertNull(folder.pageId)
            assertEquals(2, folder.cellIndex)
            val member = items.single { it.id == 3L }
            assertEquals(7L, member.folderId)
            assertEquals(0, member.cellIndex)
            assertWidgetAndMembership(db, "install:owned")
            runBlocking {
                assertEquals(4, db.workspaceGridDao().get()?.dockCapacity)
                assertTrue(db.workspaceStateDao().get()!!.dockRepairPending)
            }
        }
        withOpenedDatabase { verify(it) }
        withOpenedDatabase { verify(it) }
    }

    @Test
    fun migrationPreservesSparseDockAndPageSelections() {
        seedV10Fixture(withRows = true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("INSERT INTO workspace_pages (id, rank) VALUES (2, 1)")
            raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (10, 'personal.dock', 'Main', 'DOCK', 2, 0, NULL, NULL)")
            raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (11, 'work.dock', 'Main', 'DOCK', 5, 10, NULL, NULL)")
            raw.execSQL("INSERT INTO folders (id, title, cellIndex, pageId, container) VALUES (8, 'Work', 7, NULL, 'DOCK')")
            raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (12, 'work.member', 'Main', 'DOCK', 0, 10, 8, NULL)")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("CREATE TABLE workspace_state (id INTEGER NOT NULL PRIMARY KEY, seeded INTEGER NOT NULL, initialized INTEGER NOT NULL, legacySeedPending INTEGER NOT NULL)")
            raw.execSQL("INSERT INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 1, 1, 0)")
            raw.version = 11
        }
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        prefs.edit().putInt("dock_capacity", 4).putLong("workspace_active_page", 2).putLong("workspace_main_page", 1).commit()
        withOpenedDatabase { db ->
            runBlocking {
                val items = db.workspaceItemDao().getAll()
                assertEquals(0, items.single { it.id == 2L }.cellIndex)
                assertEquals(2, items.single { it.id == 10L }.cellIndex)
                assertEquals(0L, items.single { it.id == 10L }.userSerial)
                assertFalse(items.single { it.id == 10L }.restoredPending)
                assertEquals(9, items.single { it.id == 11L }.cellIndex)
                assertEquals(10L, items.single { it.id == 11L }.userSerial)
                assertFalse(items.single { it.id == 11L }.restoredPending)
                assertEquals(8L, items.single { it.id == 12L }.folderId)
                assertEquals(11, db.folderDao().getById(8)?.cellIndex)
                assertEquals(4, db.workspaceGridDao().get()?.dockCapacity)
                assertEquals(2, db.workspaceGridDao().get()?.dockPageCount)
                assertEquals(2L, db.workspaceStateDao().get()?.activePageId)
                assertEquals(1L, db.workspaceStateDao().get()?.mainPageId)
                assertFalse(db.workspaceStateDao().get()!!.dockRepairPending)
            }
        }
        withOpenedDatabase { db ->
            runBlocking {
                assertEquals(9, db.workspaceItemDao().getAll().single { it.id == 11L }.cellIndex)
                assertEquals(2L, db.workspaceStateDao().get()?.activePageId)
                assertEquals(1L, db.workspaceStateDao().get()?.mainPageId)
            }
        }
    }

    @Test
    fun migrationRepairsMissingAndStalePagePreferences() {
        seedV10Fixture(withRows = false)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("UPDATE workspace_pages SET id = 5 WHERE id = 1 AND rank = 0")
        }
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        prefs.edit().putLong("workspace_active_page", 999).commit()
        withOpenedDatabase { db ->
            runBlocking {
                assertEquals(5L, db.workspaceStateDao().get()?.activePageId)
                assertEquals(5L, db.workspaceStateDao().get()?.mainPageId)
            }
        }
    }

    @Test
    fun duplicateLegacyDockSlotsRepairWithoutLosingProfilesOrFolders() {
        seedV10Fixture(withRows = true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (10, 'personal', 'Main', 'DOCK', 0, 0, NULL, NULL)")
            raw.execSQL("INSERT INTO folders (id, title, cellIndex, pageId, container) VALUES (8, 'Dock', 0, NULL, 'DOCK')")
            raw.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
            raw.execSQL("CREATE TABLE workspace_state (id INTEGER NOT NULL PRIMARY KEY, seeded INTEGER NOT NULL, initialized INTEGER NOT NULL, legacySeedPending INTEGER NOT NULL)")
            raw.execSQL("INSERT INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 1, 1, 0)")
            raw.execSQL("UPDATE workspace_items SET restoredPending = 1 WHERE id = 2")
            raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId, restoredPending) VALUES (12, 'inaccessible.work', 'Main', 'DOCK', 0, 10, 8, NULL, 1)")
            raw.version = 11
        }
        suspend fun checkRepair(db: LauncherDatabase) {
            val items = db.workspaceItemDao().getAll()
            val work = items.single { it.id == 2L }
            val personal = items.single { it.id == 10L }
            assertEquals(0, work.cellIndex)
            assertEquals(1, personal.cellIndex)
            assertEquals(10L, work.userSerial)
            assertTrue(work.restoredPending)
            assertEquals(0L, personal.userSerial)
            val member = items.single { it.id == 12L }
            assertEquals(12L, member.id)
            assertEquals(10L, member.userSerial)
            assertEquals(8L, member.folderId)
            assertEquals("inaccessible.work", member.packageName)
            assertTrue(member.restoredPending)
            assertEquals(8L, db.folderDao().getById(8)?.id)
            assertEquals(2, db.folderDao().getById(8)?.cellIndex)
            assertTrue(db.workspaceStateDao().get()!!.dockRepairPending)
        }
        withOpenedDatabase { db -> runBlocking { checkRepair(db) } }
        withOpenedDatabase { db ->
            runBlocking {
                checkRepair(db)
                val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                repo.confirmInstalledPackages { _, _ -> false }
                checkRepair(db)
                repo.acknowledgeDockRepair()
                assertFalse(db.workspaceStateDao().get()!!.dockRepairPending)
            }
        }
    }

    @Test
    fun invalidLegacyDockSlotsAreRepairedWithoutLosingRows() {
        seedV10Fixture(withRows = true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (10, 'personal.invalid', 'Main', 'DOCK', -3, 0, NULL, NULL)")
            raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (11, 'work.invalid', 'Main', 'DOCK', 999, 10, NULL, NULL)")
        }
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        prefs.edit().putInt("dock_capacity", 4).commit()
        suspend fun checkRepair(db: LauncherDatabase) {
            val items = db.workspaceItemDao().getAll()
            val work = items.single { it.id == 2L }
            val personal = items.single { it.id == 10L }
            val invalidWork = items.single { it.id == 11L }
            val grid = requireNotNull(db.workspaceGridDao().get())
            assertEquals(0, work.cellIndex)
            assertEquals(10L, work.userSerial)
            assertEquals(10L, personal.id)
            assertEquals(0L, personal.userSerial)
            assertEquals(11L, invalidWork.id)
            assertEquals(10L, invalidWork.userSerial)
            assertEquals(3, setOf(work.cellIndex, personal.cellIndex, invalidWork.cellIndex).size)
            assertTrue(listOf(personal, invalidWork).all {
                it.cellIndex >= 0 && it.cellIndex % 8 < grid.dockCapacity && it.cellIndex / 8 < grid.dockPageCount
            })
            assertTrue(db.workspaceStateDao().get()!!.dockRepairPending)
        }
        withOpenedDatabase { db -> runBlocking { checkRepair(db) } }
        withOpenedDatabase { db -> runBlocking { checkRepair(db) } }
    }

    @Test
    fun migrationWidensDockToMakeEveryRepairedPinVisible() {
        seedV10Fixture(withRows = true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            repeat(10) { i ->
                raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (?, ?, 'Main', 'DOCK', 0, 0, NULL, NULL)", arrayOf<Any>(10 + i, "personal.$i"))
            }
        }
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        prefs.edit().putInt("dock_capacity", 2).commit()
        withOpenedDatabase { db ->
            runBlocking {
                val pins = db.workspaceItemDao().getAll().filter { it.container == "DOCK" && it.folderId == null }
                val grid = requireNotNull(db.workspaceGridDao().get())
                assertEquals(11, pins.size)
                assertEquals(11, pins.map { it.cellIndex }.toSet().size)
                assertEquals(3, grid.dockCapacity)
                assertTrue(pins.all { it.cellIndex >= 0 && it.cellIndex % 8 < 3 && it.cellIndex / 8 < grid.dockPageCount })
                assertEquals(10L, pins.single { it.id == 2L }.userSerial)
                assertTrue(db.workspaceStateDao().get()!!.dockRepairPending)
            }
        }
    }

    @Test
    fun migrationRejectsMoreThanFortyCorruptDockRowsWithoutDroppingData() {
        seedV10Fixture(withRows = true)
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            repeat(40) { i ->
                raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (?, ?, 'Main', 'DOCK', 0, 0, NULL, NULL)", arrayOf<Any>(10 + i, "extra.$i"))
            }
        }
        try {
            withOpenedDatabase { }
            throw AssertionError("More than forty dock rows must reject migration")
        } catch (_: IllegalStateException) { }
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            assertEquals(10, raw.version)
            raw.rawQuery("SELECT COUNT(*) FROM workspace_items WHERE container = 'DOCK' AND folderId IS NULL", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(41, cursor.getInt(0))
            }
        }
    }

    @Test
    fun restoredSelectionSurvivesImmediateDatabaseReopen() {
        var restored = -1L
        withOpenedDatabase { db ->
            runBlocking {
                val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
                val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
                val second = requireNotNull(repo.createPage())
                assertTrue(repo.setMainPage(second))
                assertTrue(repo.selectPage(second))
                db.openHelper.writableDatabase.execSQL("UPDATE workspace_state SET dockRepairPending = 1 WHERE id = 1")
                restored = repo.applyRestore(LayoutSnapshot(4, 5, true, listOf(0), emptyList(), emptyList(), emptyList()))
                assertTrue(db.workspaceStateDao().get()!!.dockRepairPending)
            }
        }
        withOpenedDatabase { db ->
            runBlocking {
                assertEquals(restored, db.workspaceStateDao().get()?.activePageId)
                assertEquals(restored, db.workspaceStateDao().get()?.mainPageId)
                assertTrue(db.workspaceStateDao().get()!!.dockRepairPending)
            }
        }
    }

    @Test
    fun freshInstallSeedsSingleDefaultPage() {
        assertIsolatedTarget()

        withOpenedDatabase { db ->
            assertEquals(seededDbFile.canonicalPath, File(db.openHelper.writableDatabase.path).canonicalPath)
            assertEquals(21, pragmaUserVersion(db))
            assertEquals(emptyList<WorkspaceItemEntity>(), readItems(db))
            assertEquals(emptyList<FolderEntity>(), readFolders(db))
            assertTrue(runBlocking { db.drawerAppOverrideDao().getAll().isEmpty() })
            assertEquals(listOf(WorkspacePageEntity(id = 1, rank = 0)), readPages(db))
        }
    }

    // ------------------------------------------------- historical schema seeds

    /** Room-generated DDL for the `workspace_items` entity at tag `v0.1.0` (v1). */
    private val SQL_CREATE_ITEMS_V1 =
        "CREATE TABLE IF NOT EXISTS `workspace_items` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`packageName` TEXT NOT NULL, " +
            "`className` TEXT NOT NULL, " +
            "`container` TEXT NOT NULL, " +
            "`cellIndex` INTEGER NOT NULL)"

    /** Room-generated DDL for the `workspace_items` entity at tag `v0.2.0` (v2): adds `userSerial` inline (no SQL DEFAULT). */
    private val SQL_CREATE_ITEMS_V2 =
        "CREATE TABLE IF NOT EXISTS `workspace_items` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`packageName` TEXT NOT NULL, " +
            "`className` TEXT NOT NULL, " +
            "`container` TEXT NOT NULL, " +
            "`cellIndex` INTEGER NOT NULL, " +
            "`userSerial` INTEGER NOT NULL)"

    /** Room-generated DDL for the `workspace_items` entity at tag `v0.4.2` (v3): adds `folderId` (nullable). */
    private val SQL_CREATE_ITEMS_V3 =
        "CREATE TABLE IF NOT EXISTS `workspace_items` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`packageName` TEXT NOT NULL, " +
            "`className` TEXT NOT NULL, " +
            "`container` TEXT NOT NULL, " +
            "`cellIndex` INTEGER NOT NULL, " +
            "`userSerial` INTEGER NOT NULL, " +
            "`folderId` INTEGER)"

    /** Room-generated DDL for the `workspace_items` entity at versions 4–5: adds the nullable `pageId` FK. */
    private val SQL_CREATE_ITEMS_V5 =
        "CREATE TABLE IF NOT EXISTS `workspace_items` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`packageName` TEXT NOT NULL, " +
            "`className` TEXT NOT NULL, " +
            "`container` TEXT NOT NULL, " +
            "`cellIndex` INTEGER NOT NULL, " +
            "`userSerial` INTEGER NOT NULL, " +
            "`folderId` INTEGER, " +
            "`pageId` INTEGER, " +
            "FOREIGN KEY(`pageId`) REFERENCES `workspace_pages`(`id`) " +
            "ON UPDATE NO ACTION ON DELETE RESTRICT)"

    /** Room-generated DDL for the `folders` entity at tag `v0.4.2` (v3): no pages yet. */
    private val SQL_CREATE_FOLDERS_V3 =
        "CREATE TABLE IF NOT EXISTS `folders` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`title` TEXT NOT NULL, " +
            "`cellIndex` INTEGER NOT NULL)"

    /** Room-generated DDL for the `folders` entity at versions 4–5: adds the nullable `pageId` FK. */
    private val SQL_CREATE_FOLDERS_V5 =
        "CREATE TABLE IF NOT EXISTS `folders` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`title` TEXT NOT NULL, " +
            "`cellIndex` INTEGER NOT NULL, " +
            "`pageId` INTEGER, " +
            "FOREIGN KEY(`pageId`) REFERENCES `workspace_pages`(`id`) " +
            "ON UPDATE NO ACTION ON DELETE RESTRICT)"

    /** Room-generated DDL for `workspace_pages` (introduced by 3→4, unchanged since). */
    private val SQL_CREATE_PAGES_V5 =
        "CREATE TABLE IF NOT EXISTS `workspace_pages` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`rank` INTEGER NOT NULL)"

    /** Room-generated DDL for `workspace_grid` (introduced by 4→5). */
    private val SQL_CREATE_GRID_V5 =
        "CREATE TABLE IF NOT EXISTS `workspace_grid` (" +
            "`id` INTEGER NOT NULL, `columnCount` INTEGER NOT NULL, `rowCount` INTEGER NOT NULL, PRIMARY KEY(`id`))"

    private val SQL_CREATE_ITEMS_PAGE_INDEX_V5 =
        "CREATE INDEX IF NOT EXISTS `index_workspace_items_pageId` ON `workspace_items` (`pageId`)"

    private val SQL_CREATE_FOLDERS_PAGE_INDEX_V5 =
        "CREATE INDEX IF NOT EXISTS `index_folders_pageId` ON `folders` (`pageId`)"

    /** Same index declaration on the entity at both historical tags. */
    private val SQL_CREATE_ITEMS_INDEX =
        "CREATE INDEX IF NOT EXISTS `index_workspace_items_packageName_className` " +
            "ON `workspace_items` (`packageName`, `className`)"

    /** Room's own master-table DDL (RoomMasterTable.CREATE_QUERY). */
    private val SQL_CREATE_ROOM_MASTER =
        "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)"

    private data class FixtureRow(
        val id: Long,
        val pkg: String,
        val cls: String,
        val container: String,
        val cell: Int,
        val userSerial: Long = 0,
        val folderId: Long? = null,
        val pageId: Long? = null,
    )

    private data class FolderRow(val id: Long, val title: String, val cellIndex: Int, val pageId: Long? = null)

    private data class Seed(
        val createSql: String,
        val folderCreateSql: String?,
        val extraCreateSqls: List<String> = emptyList(),
        val inserts: List<Pair<String, Array<Any?>>>,
    )

    /** Fixture rows inserted with parameter binding (no interpolated SQL). */
    private fun buildSeed(version: Int, createSql: String, rows: List<FixtureRow>, folders: List<FolderRow> = emptyList()): Seed {
        val itemInsertSql = when (version) {
            1 -> "INSERT INTO workspace_items (id, packageName, className, container, cellIndex) VALUES (?, ?, ?, ?, ?)"
            2 -> "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial) VALUES (?, ?, ?, ?, ?, ?)"
            3 -> "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId) VALUES (?, ?, ?, ?, ?, ?, ?)"
            else -> "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
        }
        val itemInserts = rows.map { row ->
            itemInsertSql to when (version) {
                1 -> arrayOf<Any?>(row.id, row.pkg, row.cls, row.container, row.cell)
                2 -> arrayOf<Any?>(row.id, row.pkg, row.cls, row.container, row.cell, row.userSerial)
                3 -> arrayOf<Any?>(row.id, row.pkg, row.cls, row.container, row.cell, row.userSerial, row.folderId)
                else -> arrayOf<Any?>(row.id, row.pkg, row.cls, row.container, row.cell, row.userSerial, row.folderId, row.pageId)
            }
        }
        val folderInsertSql =
            if (version >= 4) "INSERT INTO folders (id, title, cellIndex, pageId) VALUES (?, ?, ?, ?)"
            else "INSERT INTO folders (id, title, cellIndex) VALUES (?, ?, ?)"
        val folderInserts = folders.map { folder ->
            folderInsertSql to
                if (version >= 4) arrayOf<Any?>(folder.id, folder.title, folder.cellIndex, folder.pageId)
                else arrayOf<Any?>(folder.id, folder.title, folder.cellIndex)
        }
        // Page-augmented schemas also seed the single default page row (rank 0).
        val pageSeed = if (version >= 4) {
            listOf("INSERT INTO workspace_pages (id, rank) VALUES (1, 0)" to emptyArray<Any?>())
        } else {
            emptyList()
        }
        return Seed(
            createSql = createSql,
            folderCreateSql = SQL_CREATE_FOLDERS_V3.takeIf { version == 3 },
            extraCreateSqls = if (version >= 4) {
                listOf(
                    SQL_CREATE_PAGES_V5,
                    SQL_CREATE_FOLDERS_V5,
                    SQL_CREATE_GRID_V5,
                    SQL_CREATE_ITEMS_PAGE_INDEX_V5,
                    SQL_CREATE_FOLDERS_PAGE_INDEX_V5,
                )
            } else {
                emptyList()
            },
            inserts = pageSeed + itemInserts + folderInserts,
        )
    }

    private fun seedDualV9(hasContainer: Boolean, hasOwnerToken: Boolean) {
        assertIsolatedTarget()
        val items = SQL_CREATE_ITEMS_V5.replace(
            "`pageId` INTEGER, ",
            "`pageId` INTEGER, `shortcutId` TEXT, `customLabel` TEXT, `shortcutLabel` TEXT, ",
        )
        val folders = if (hasContainer) SQL_CREATE_FOLDERS_V5.replace(
            "`pageId` INTEGER, ",
            "`pageId` INTEGER, `container` TEXT NOT NULL DEFAULT 'WORKSPACE', ",
        ) else SQL_CREATE_FOLDERS_V5
        val ownerColumn = if (hasOwnerToken) ", ownerToken TEXT" else ""
        val widgetInsert = if (hasOwnerToken) {
            "INSERT INTO widgets (id, appWidgetId, providerPackage, providerClass, pageId, cellIndex, spanX, spanY, userSerial, ownerToken) VALUES (41, 42, 'provider', 'Widget', 1, 18, 1, 1, 0, 'install:owned')"
        } else {
            "INSERT INTO widgets (id, appWidgetId, providerPackage, providerClass, pageId, cellIndex, spanX, spanY, userSerial) VALUES (41, 42, 'provider', 'Widget', 1, 18, 1, 1, 0)"
        }
        val statements = listOf(
            "INSERT INTO workspace_pages (id, rank) VALUES (1, 0)",
            "INSERT INTO workspace_grid (id, columnCount, rowCount) VALUES (1, 4, 5)",
            "INSERT INTO folders (id, title, cellIndex, pageId) VALUES (7, 'Tools', 8, 1)",
            "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId, customLabel) VALUES (1, 'personal', 'Main', 'WORKSPACE', 0, 0, NULL, 1, 'kept label')",
            "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (3, 'member', 'Main', 'WORKSPACE', 0, 10, 7, NULL)",
            widgetInsert,
        )
        seedHistoricalDatabase(9, Seed(
            createSql = items,
            folderCreateSql = null,
            extraCreateSqls = listOf(
                SQL_CREATE_PAGES_V5, folders, SQL_CREATE_GRID_V5,
                SQL_CREATE_ITEMS_PAGE_INDEX_V5, SQL_CREATE_FOLDERS_PAGE_INDEX_V5,
                "CREATE TABLE IF NOT EXISTS widgets (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, appWidgetId INTEGER NOT NULL, providerPackage TEXT NOT NULL, providerClass TEXT NOT NULL, pageId INTEGER NOT NULL, cellIndex INTEGER NOT NULL, spanX INTEGER NOT NULL, spanY INTEGER NOT NULL, userSerial INTEGER NOT NULL$ownerColumn)",
                "CREATE INDEX IF NOT EXISTS index_widgets_pageId ON widgets (pageId)",
                "CREATE INDEX IF NOT EXISTS index_widgets_appWidgetId ON widgets (appWidgetId)",
            ),
            inserts = statements.map { it to emptyArray<Any?>() },
        ))
        val hash = if (hasContainer) "1e9c0d6bcf6fe6f05d76615049616136" else "6a69c203a592b3e260450177cdf2e21d"
        SQLiteDatabase.openDatabase(seededDbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("UPDATE room_master_table SET identity_hash = ? WHERE id = 42", arrayOf(hash))
        }
    }

    private fun advanceSeedTo(version: Int) {
        val isolated = IsolatedDbContext(appContext, seededDbFile)
        val protectedTargets = isolated.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(isolated)
            .name(BUILDER_DB_NAME)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    error("Expected an existing historical database")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    val migrations = LauncherDatabase.MIGRATIONS_1_TO_11 + listOf(
                        LauncherDatabase.migration11to12(5),
                        LauncherDatabase.MIGRATION_12_13,
                        LauncherDatabase.MIGRATION_13_14,
                        LauncherDatabase.migration14to15(protectedTargets),
                        LauncherDatabase.MIGRATION_15_16,
                        LauncherDatabase.MIGRATION_16_17,
                        LauncherDatabase.MIGRATION_17_18,
                        LauncherDatabase.MIGRATION_18_19,
                        LauncherDatabase.migration19to20(protectedTargets),
                    )
                    migrations.filter { it.startVersion >= oldVersion && it.endVersion <= newVersion }
                        .forEach { it.migrate(db) }
                }
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        try {
            helper.writableDatabase
        } finally {
            helper.close()
        }
    }

    private fun seedV10Fixture(withRows: Boolean) {
        val itemsV10 = SQL_CREATE_ITEMS_V5.replace(
            "`pageId` INTEGER, ",
            "`pageId` INTEGER, `shortcutId` TEXT, `customLabel` TEXT, `shortcutLabel` TEXT, `exactX` REAL, `exactY` REAL, ",
        )
        val foldersV10 = SQL_CREATE_FOLDERS_V5.replace(
            "`pageId` INTEGER, ",
            "`pageId` INTEGER, `container` TEXT NOT NULL DEFAULT 'WORKSPACE', `exactX` REAL, `exactY` REAL, ",
        )
        val gridV10 = SQL_CREATE_GRID_V5.replace(
            "`rowCount` INTEGER NOT NULL, ",
            "`rowCount` INTEGER NOT NULL, `subgrid` INTEGER NOT NULL DEFAULT 0, ",
        )
        val statements = mutableListOf(
            "INSERT INTO workspace_pages (id, rank) VALUES (1, 0)",
            "INSERT INTO workspace_grid (id, columnCount, rowCount, subgrid) VALUES (1, 4, 5, 1)",
        )
        if (withRows) {
            statements += listOf(
                "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId, exactX, exactY) VALUES (1, 'personal', 'Main', 'WORKSPACE', 4, 0, NULL, 1, 0, 1.5)",
                "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (2, 'work', 'Main', 'DOCK', 0, 10, NULL, NULL)",
                "INSERT INTO folders (id, title, cellIndex, pageId, container, exactX, exactY) VALUES (7, 'Tools', 6, 1, 'WORKSPACE', 2, 1.5)",
                "INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (3, 'member', 'Main', 'WORKSPACE', 0, 10, 7, NULL)",
            )
        }
        seedHistoricalDatabase(10, Seed(
            createSql = itemsV10,
            folderCreateSql = null,
            extraCreateSqls = listOf(
                SQL_CREATE_PAGES_V5, foldersV10, gridV10,
                SQL_CREATE_ITEMS_PAGE_INDEX_V5, SQL_CREATE_FOLDERS_PAGE_INDEX_V5,
                "CREATE TABLE IF NOT EXISTS widgets (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, appWidgetId INTEGER NOT NULL, providerPackage TEXT NOT NULL, providerClass TEXT NOT NULL, pageId INTEGER NOT NULL, cellIndex INTEGER NOT NULL, spanX INTEGER NOT NULL, spanY INTEGER NOT NULL, userSerial INTEGER NOT NULL)",
                "CREATE INDEX IF NOT EXISTS index_widgets_pageId ON widgets (pageId)",
                "CREATE INDEX IF NOT EXISTS index_widgets_appWidgetId ON widgets (appWidgetId)",
            ),
            inserts = statements.map { it to emptyArray<Any?>() },
        ))
    }

    private fun seedHistoricalDatabase(version: Int, seed: Seed) {
        SQLiteDatabase.openOrCreateDatabase(seededDbFile, null).use { raw ->
            raw.execSQL(seed.createSql)
            raw.execSQL(SQL_CREATE_ITEMS_INDEX)
            seed.extraCreateSqls.forEach(raw::execSQL)
            seed.folderCreateSql?.let(raw::execSQL)
            seed.inserts.forEach { (sql, args) -> raw.execSQL(sql, args) }
            raw.version = version
            raw.execSQL(SQL_CREATE_ROOM_MASTER)
            // Placeholder identity: Room overwrites it with the current hash
            // while running the migrations, then re-validates it on reopen.
            raw.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '$IDENTITY_PLACEHOLDER')",
            )
        }
    }

    // ----------------------------------------------- single migration check

    /**
     * The one migration check: isolation asserts fail fast before Room opens,
     * then the production builder migrates the seeded file (failures
     * propagate), metadata/rows are verified, and a close/reopen verifies the
     * data survived. Both Room instances are closed on every path.
     */
    private fun migrateAndVerify(
        version: Int,
        createItemsSql: String,
        rows: List<FixtureRow>,
        expectedItems: List<WorkspaceItemEntity>,
        folders: List<FolderRow> = emptyList(),
        expectedFolders: List<FolderEntity> = emptyList(),
        expectedPages: List<WorkspacePageEntity> = listOf(WorkspacePageEntity(id = 1, rank = 0)),
        afterMigrate: (suspend (LauncherDatabase) -> Unit)? = null,
    ) {
        assertIsolatedTarget()

        seedHistoricalDatabase(version, buildSeed(version, createItemsSql, rows, folders))

        withOpenedDatabase { db ->
            assertEquals(seededDbFile.canonicalPath, File(db.openHelper.writableDatabase.path).canonicalPath)
            assertEquals(21, pragmaUserVersion(db))
            assertEquals(listOf("packageName", "className"), pragmaIndexColumns(db, INDEX_ITEMS_LEGACY))
            assertEquals(listOf("pageId"), pragmaIndexColumns(db, INDEX_ITEMS_PAGE))
            assertEquals(listOf("pageId"), pragmaIndexColumns(db, INDEX_FOLDERS_PAGE))
            assertEquals(expectedItems.map { it.copy(restoredPending = true) }, readItems(db))
            assertEquals(expectedFolders, readFolders(db))
            assertEquals(expectedPages, readPages(db))
        }

        // Close/reopen: plain open makes Room re-validate the written identity.
        withOpenedDatabase { db ->
            assertEquals(seededDbFile.canonicalPath, File(db.openHelper.writableDatabase.path).canonicalPath)
            assertEquals(expectedItems.map { it.copy(restoredPending = true) }, readItems(db))
            assertEquals(expectedPages, readPages(db))
            afterMigrate?.let { runBlocking { it(db) } }
        }
    }

    /** Isolation asserts fail fast before anything touches Room. */
    private fun assertIsolatedTarget() {
        // Deterministic path proof; the production file's mtime is racy because
        // the app may open it itself.
        val productionPath = appContext.getDatabasePath(PRODUCTION_DB_NAME).canonicalPath
        assertFalse("seeded file must not pre-exist", seededDbFile.exists())
        assertNotEquals("test database must not resolve to the production file", productionPath, seededDbFile.canonicalPath)
        assertNotEquals("test database must not share the production directory", File(productionPath).parent, seededDbFile.parent)
    }

    private inline fun <T> withOpenedDatabase(block: (LauncherDatabase) -> T): T {
        val db = LauncherDatabase.build(IsolatedDbContext(appContext, seededDbFile))
        try {
            runBlocking { db.workspaceItemDao().getAll() } // forces the open + migration
            return block(db)
        } finally {
            runCatching { db.close() }
        }
    }

    // --------------------------------------------------------- small helpers

    private fun assertQuarantinedUp(item: WorkspaceItemEntity, pkg: String, cls: String, serial: Long) {
        val token = requireNotNull(item.swipePackage)
        assertTrue(token.startsWith(GestureTargetStore.TOKEN_PREFIX))
        assertNull(item.swipeClass)
        assertNull(item.swipeUserSerial)
        val prefs = IsolatedDbContext(appContext, seededDbFile).getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)
        val envelope = JSONObject(requireNotNull(prefs.getString(token, null)))
        assertEquals(FolderAction.None, folderActionFromStorage(envelope.toString()))
        assertEquals("legacy_quarantined", envelope.getString("kind"))
        val payload = JSONObject(envelope.getString("payload"))
        assertEquals(pkg, payload.getString("package"))
        assertEquals(cls, payload.getString("class"))
        assertEquals(serial, payload.getLong("user"))
    }

    private fun readItems(db: LauncherDatabase): List<WorkspaceItemEntity> =
        runBlocking { db.workspaceItemDao().getAll().sortedBy { it.id } }

    private fun readFolders(db: LauncherDatabase): List<FolderEntity> =
        runBlocking { db.folderDao().getAll() }

    private fun readPages(db: LauncherDatabase): List<WorkspacePageEntity> =
        runBlocking { db.workspacePageDao().getAll() }

    private fun pragmaUserVersion(db: LauncherDatabase): Int =
        db.openHelper.writableDatabase.query(SimpleSQLiteQuery("PRAGMA user_version")).use { c ->
            check(c.moveToFirst()) { "PRAGMA user_version returned no row" }
            c.getInt(0)
        }

    private fun pragmaIndexColumns(db: LauncherDatabase, indexName: String): List<String> =
        db.openHelper.writableDatabase
            .query(SimpleSQLiteQuery("PRAGMA index_info('$indexName')")).use { c ->
                buildList {
                    while (c.moveToNext()) add(c.getString(2)) // seqno, cid, name
                }
            }

    // --------------------------------------------------------- isolation shim

    /**
     * Routes every database name the production builder can pass (it hardcodes
     * `"vesna-launcher.db"`) to the exact seeded file — the only paths Room
     * 2.8.5 / sqlite-framework 2.6.2 use (verified in bytecode: no
     * `applicationContext` normalization). `deleteDatabase` is overridden so a
     * corruption-recovery path cannot delete the real production file.
     */
    private class IsolatedDbContext(base: Context, private val seededFile: File) : ContextWrapper(base) {
        override fun getDatabasePath(name: String): File = seededFile

        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences =
            super.getSharedPreferences(
                when (name) {
                    "vesna_launcher" -> "vesna_launcher_${seededFile.parentFile!!.name}"
                    "gesture_work_targets" -> "gesture_work_targets_${seededFile.parentFile!!.name}"
                    else -> name
                },
                mode,
            )

        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
            errorHandler: DatabaseErrorHandler?,
        ): SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(seededFile.path, factory, errorHandler)

        override fun deleteDatabase(name: String): Boolean = seededFile.exists() && seededFile.delete()
    }

    private companion object {
        /** The database name hardcoded in [LauncherDatabase.build]. */
        const val BUILDER_DB_NAME = "vesna-launcher.db"

        /** The real production database name, only ever used for path-distinct assertions. */
        const val PRODUCTION_DB_NAME = "vesna-launcher.db"

        const val INDEX_ITEMS_LEGACY = "index_workspace_items_packageName_className"
        const val INDEX_ITEMS_PAGE = "index_workspace_items_pageId"
        const val INDEX_FOLDERS_PAGE = "index_folders_pageId"

        const val IDENTITY_PLACEHOLDER = "qa-historical-seed"
    }
}
