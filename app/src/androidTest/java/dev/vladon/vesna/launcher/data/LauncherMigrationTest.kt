package dev.vladon.vesna.launcher.data

import android.database.sqlite.SQLiteDatabase
import android.content.Context
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.WorkspaceRepository
import java.util.UUID
import kotlinx.coroutines.runBlocking
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Historical migration paths for the `widgets` table (issue #267).
 *
 * MigrationTestHelper is unusable here: androidx.savedstate 1.4.0 pins
 * kotlinx-serialization strictly to 1.7.3 while Room 2.8.5 needs 1.8, and
 * the strict constraint beats any resolutionStrategy force. These tests
 * instead hand-craft the historical database shapes through raw SQLite and
 * let Room perform the migrations and its own schema validation on open:
 * a wrong migration throws IllegalStateException and fails the test, which
 * is exactly the #267 crash loop.
 *
 * Covered shapes of the widgets table at user_version = 7:
 * - broken (the v0.4.111-v0.4.121 shape): DEFAULT columns, indexless;
 * - indexless without defaults (the fresh-v0.4.112-v0.4.121 shape);
 * - correct (the v0.4.122+ shape) - must open without any migration.
 */
@RunWith(AndroidJUnit4::class)
class LauncherMigrationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val brokenV7Create =
        "CREATE TABLE widgets (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "appWidgetId INTEGER NOT NULL, " +
            "providerPackage TEXT NOT NULL, " +
            "providerClass TEXT NOT NULL, " +
            "pageId INTEGER NOT NULL, " +
            "cellIndex INTEGER NOT NULL, " +
            "spanX INTEGER NOT NULL DEFAULT 2, " +
            "spanY INTEGER NOT NULL DEFAULT 2, " +
            "userSerial INTEGER NOT NULL DEFAULT 0)"

    private val indexlessV7Create =
        "CREATE TABLE widgets (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "appWidgetId INTEGER NOT NULL, " +
            "providerPackage TEXT NOT NULL, " +
            "providerClass TEXT NOT NULL, " +
            "pageId INTEGER NOT NULL, " +
            "cellIndex INTEGER NOT NULL, " +
            "spanX INTEGER NOT NULL, " +
            "spanY INTEGER NOT NULL, " +
            "userSerial INTEGER NOT NULL)"

    /** The exact v7 schema (exported 7.json): every table Room validates. */
    private fun seedV7(name: String, brokenWidgets: Boolean, withRow: Boolean) {
        context.deleteDatabase(name)
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null)
        db.execSQL("CREATE TABLE workspace_pages (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, rank INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE workspace_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packageName TEXT NOT NULL, className TEXT NOT NULL, container TEXT NOT NULL, cellIndex INTEGER NOT NULL, userSerial INTEGER NOT NULL, folderId INTEGER, pageId INTEGER, shortcutId TEXT, customLabel TEXT, shortcutLabel TEXT, FOREIGN KEY(pageId) REFERENCES workspace_pages(id) ON UPDATE NO ACTION ON DELETE RESTRICT)",
        )
        db.execSQL("CREATE TABLE folders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, cellIndex INTEGER NOT NULL, pageId INTEGER, FOREIGN KEY(pageId) REFERENCES workspace_pages(id) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE TABLE workspace_grid (id INTEGER NOT NULL, columnCount INTEGER NOT NULL, rowCount INTEGER NOT NULL, PRIMARY KEY(id))")
        db.execSQL(
            if (brokenWidgets) brokenV7Create else indexlessV7Create,
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_workspace_items_packageName_className ON workspace_items (packageName, className)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_workspace_items_pageId ON workspace_items (pageId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_folders_pageId ON folders (pageId)")
        // The broken slice-1 migration DID create the two widgets indices;
        // the fresh v0.4.112-v0.4.121 installs (Room-created) did not.
        if (brokenWidgets) {
            db.execSQL("CREATE INDEX IF NOT EXISTS index_widgets_appWidgetId ON widgets (appWidgetId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_widgets_pageId ON widgets (pageId)")
        }
        db.execSQL("INSERT INTO workspace_pages (id, rank) VALUES (1, 0)")
        if (withRow) {
            db.execSQL(
                "INSERT INTO widgets (appWidgetId, providerPackage, providerClass, pageId, cellIndex, spanX, spanY, userSerial) " +
                    "VALUES (41, 'dev.vladon.vesna.launcher', 'dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider', 1, 1, 2, 1, 0)",
            )
        }
        db.version = 7
        db.close()
    }

    private fun openThroughMigrations(name: String): androidx.room.RoomDatabase {
        val protectedTargets = context.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)
        val db = Room.databaseBuilder(context, LauncherDatabase::class.java, name)
            .addMigrations(*LauncherDatabase.MIGRATIONS_1_TO_11)
            .addMigrations(LauncherDatabase.migration11to12(5))
            .addMigrations(LauncherDatabase.MIGRATION_12_13)
            .addMigrations(LauncherDatabase.MIGRATION_13_14)
            .addMigrations(LauncherDatabase.migration14to15(protectedTargets))
            .addMigrations(LauncherDatabase.MIGRATION_15_16)
            .addMigrations(LauncherDatabase.MIGRATION_16_17)
            .addMigrations(LauncherDatabase.MIGRATION_17_18)
            .addMigrations(LauncherDatabase.MIGRATION_18_19)
            .addMigrations(LauncherDatabase.migration19to20(protectedTargets))
            .addMigrations(LauncherDatabase.migration20to21(protectedTargets))
            .allowMainThreadQueries()
            .build()
        // Force the open now so a broken migration or validation throws here,
        // inside the test, instead of crashing the app later.
        db.openHelper.writableDatabase.query("SELECT count(*) FROM widgets").use { it.moveToFirst() }
        return db
    }

    private fun schemaOf(name: String): String {
        val raw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(name).path,
            null as SQLiteDatabase.CursorFactory?,
            SQLiteDatabase.OPEN_READONLY,
        )
        val schema = StringBuilder()
        raw.rawQuery("SELECT sql FROM sqlite_master WHERE name = 'widgets'", null).use { cursor ->
            if (cursor.moveToFirst()) schema.append(cursor.getString(0))
        }
        val indices = StringBuilder()
        raw.rawQuery("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'widgets'", null).use { cursor ->
            while (cursor.moveToNext()) indices.append(cursor.getString(0)).append(';')
        }
        raw.close()
        return schema.append('|').append(indices).toString()
    }

    @Test
    fun v17ToV18PreservesPinsAndStoresIndependentOverrides() {
        val name = "mig-pins-v17.db"
        try {
            seedV7(name, brokenWidgets = false, withRow = false)
            val raw = SQLiteDatabase.openDatabase(
                context.getDatabasePath(name).path,
                null as SQLiteDatabase.CursorFactory?,
                SQLiteDatabase.OPEN_READWRITE,
            )
            try {
                raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, pageId) VALUES (41, 'pkg', 'First', 'WORKSPACE', 0, 0, 1)")
                raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, pageId) VALUES (42, 'pkg', 'Second', 'WORKSPACE', 1, 0, 1)")
            } finally {
                raw.close()
            }

            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(name)
                    .callback(object : SupportSQLiteOpenHelper.Callback(17) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            error("The seeded database must exist")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            LauncherDatabase.MIGRATIONS_1_TO_11
                                .filter { it.startVersion >= oldVersion }
                                .forEach { it.migrate(db) }
                            LauncherDatabase.migration11to12(5).migrate(db)
                            LauncherDatabase.MIGRATION_12_13.migrate(db)
                            LauncherDatabase.MIGRATION_13_14.migrate(db)
                            LauncherDatabase.migration14to15(context.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)).migrate(db)
                            LauncherDatabase.MIGRATION_15_16.migrate(db)
                            LauncherDatabase.MIGRATION_16_17.migrate(db)
                        }
                    })
                    .build(),
            )
            try {
                helper.writableDatabase
            } finally {
                helper.close()
            }

            val icon = "{\"type\":\"builtin\",\"name\":\"star\"}"
            val db = openThroughMigrations(name)
            try {
                db.openHelper.writableDatabase.query("SELECT id, iconOverride FROM workspace_items WHERE id IN (41, 42) ORDER BY id").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(41, cursor.getInt(0))
                    assertTrue(cursor.isNull(1))
                    assertTrue(cursor.moveToNext())
                    assertEquals(42, cursor.getInt(0))
                    assertTrue(cursor.isNull(1))
                    assertEquals(false, cursor.moveToNext())
                }
                db.openHelper.writableDatabase.execSQL(
                    "UPDATE workspace_items SET iconOverride = ? WHERE id = 41",
                    arrayOf(icon),
                )
            } finally {
                db.close()
            }

            val reopened = openThroughMigrations(name)
            try {
                reopened.openHelper.writableDatabase.query("SELECT id, iconOverride FROM workspace_items WHERE id IN (41, 42) ORDER BY id").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(41, cursor.getInt(0))
                    assertEquals(icon, cursor.getString(1))
                    assertTrue(cursor.moveToNext())
                    assertEquals(42, cursor.getInt(0))
                    assertTrue(cursor.isNull(1))
                    assertEquals(false, cursor.moveToNext())
                }
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun v18ToV19PreservesPagesAndItemsAndKeepsPageTargetsSafeAcrossReopen() {
        runBlocking {
            val name = "mig-pages-v18-${UUID.randomUUID()}.db"
            val prefName = "mig-pages-v18-${UUID.randomUUID()}"
            val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
            try {
                seedV7(name, brokenWidgets = false, withRow = false)
                SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null as SQLiteDatabase.CursorFactory?, SQLiteDatabase.OPEN_READWRITE).use { raw ->
                    raw.execSQL("INSERT INTO workspace_pages (id, rank) VALUES (8, 3), (11, 9)")
                    raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, pageId) VALUES (41, 'first.pkg', 'First', 'WORKSPACE', 2, 0, 1)")
                    raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, pageId) VALUES (42, 'second.pkg', 'Second', 'WORKSPACE', 4, 0, 8)")
                }
                val helper = FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(name)
                        .callback(object : SupportSQLiteOpenHelper.Callback(18) {
                            override fun onCreate(db: SupportSQLiteDatabase) = error("The seeded database must exist")
                            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                                LauncherDatabase.MIGRATIONS_1_TO_11.filter { it.startVersion >= oldVersion }.forEach { it.migrate(db) }
                                LauncherDatabase.migration11to12(5).migrate(db)
                                LauncherDatabase.MIGRATION_12_13.migrate(db)
                                LauncherDatabase.MIGRATION_13_14.migrate(db)
                                LauncherDatabase.migration14to15(context.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)).migrate(db)
                                LauncherDatabase.MIGRATION_15_16.migrate(db)
                                LauncherDatabase.MIGRATION_16_17.migrate(db)
                                LauncherDatabase.MIGRATION_17_18.migrate(db)
                            }
                        }).build(),
                )
                try { helper.writableDatabase } finally { helper.close() }
                SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null as SQLiteDatabase.CursorFactory?, SQLiteDatabase.OPEN_READONLY).use {
                    assertEquals(18, it.version)
                }
                val preferences = WorkspacePreferences(prefs)
                val stale = PageTarget(UUID.randomUUID().toString(), 11L)
                assertTrue(preferences.setJumpPageBinding(GestureId.SWIPE_UP, stale))
                val migrated = openThroughMigrations(name) as LauncherDatabase
                val targets: List<PageTarget>
                val originalItems: List<WorkspaceItemEntity>
                try {
                    migrated.openHelper.writableDatabase.query("PRAGMA user_version").use { cursor ->
                        assertTrue(cursor.moveToFirst())
                        assertEquals(21, cursor.getInt(0))
                    }
                    val pages = migrated.workspacePageDao().getAll()
                    assertEquals(listOf(1L to 0, 8L to 3, 11L to 9), pages.map { it.id to it.rank })
                    assertTrue(pages.all { it.pageTargetGeneration.isEmpty() })
                    originalItems = migrated.workspaceItemDao().getAll().sortedBy { it.id }
                    assertEquals(listOf(41L, 42L), originalItems.map { it.id })
                    assertEquals(listOf("first.pkg", "second.pkg"), originalItems.map { it.packageName })
                    assertEquals(listOf("First", "Second"), originalItems.map { it.className })
                    assertEquals(listOf(1L, 8L), originalItems.map { it.pageId })
                    assertEquals(listOf(2, 4), originalItems.map { it.cellIndex })
                    val repo = WorkspaceRepository(migrated.workspaceItemDao(), migrated, migrated.folderDao(), prefs)
                    targets = repo.jumpPageChoices()
                    assertEquals(listOf(1L, 8L, 11L), targets.map { it.pageId })
                    assertEquals(3, targets.map { it.generation }.toSet().size)
                    targets.forEach { target ->
                        assertTrue(target.generation.isNotEmpty())
                        assertEquals(target.generation, UUID.fromString(target.generation).toString())
                    }
                    assertEquals(1L, repo.selectPageTarget(targets.first()))
                    assertNull(repo.selectPageTarget(stale))
                    assertFalse(repo.bindJumpPage(GestureId.SWIPE_UP, stale))
                    assertEquals(stale, preferences.gestureBindingValue(GestureId.SWIPE_UP).pageTarget)
                } finally {
                    migrated.close()
                }
                val reopened = openThroughMigrations(name) as LauncherDatabase
                try {
                    val repo = WorkspaceRepository(reopened.workspaceItemDao(), reopened, reopened.folderDao(), prefs)
                    assertEquals(targets, repo.jumpPageChoices())
                    assertEquals(originalItems, reopened.workspaceItemDao().getAll().sortedBy { it.id })
                    val previous = targets.single { it.pageId == 11L }
                    assertTrue(repo.bindJumpPage(GestureId.DOUBLE_TAP, previous))
                    assertTrue(repo.removeEmptyPage(11L))
                    assertEquals(11L, reopened.workspacePageDao().insert(WorkspacePageEntity(id = 11L, rank = 9)))
                    val replacement = repo.jumpPageChoices().single { it.pageId == 11L }
                    assertNotEquals(previous.generation, replacement.generation)
                    assertNull(repo.selectPageTarget(previous))
                    assertFalse(repo.bindJumpPage(GestureId.PINCH_IN, previous))
                    val persisted = requireNotNull(preferences.gestureBindingValue(GestureId.DOUBLE_TAP).pageTarget)
                    assertEquals(previous, persisted)
                    assertNull(repo.selectPageTarget(persisted))
                    assertEquals(11L, repo.selectPageTarget(replacement))
                    assertEquals(originalItems, reopened.workspaceItemDao().getAll().sortedBy { it.id })
                } finally {
                    reopened.close()
                }
            } finally {
                context.deleteDatabase(name)
                context.deleteSharedPreferences(prefName)
            }
        }
    }

    @Test
    fun v19ToV21PreservesDataAndSeparatesDrawerProfiles() = runBlocking {
        val name = "mig-drawer-v19-${UUID.randomUUID()}.db"
        try {
            seedV7(name, brokenWidgets = false, withRow = true)
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null as SQLiteDatabase.CursorFactory?, SQLiteDatabase.OPEN_READWRITE).use { raw ->
                raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, pageId) VALUES (41, 'kept.pkg', 'Main', 'WORKSPACE', 2, 0, 1)")
                raw.execSQL("INSERT INTO folders (id, title, cellIndex, pageId) VALUES (37, 'Kept folder', 4, 1)")
            }
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
                    .callback(object : SupportSQLiteOpenHelper.Callback(19) {
                        override fun onCreate(db: SupportSQLiteDatabase) = error("The seeded database must exist")
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            LauncherDatabase.MIGRATIONS_1_TO_11.filter { it.startVersion >= oldVersion }.forEach { it.migrate(db) }
                            LauncherDatabase.migration11to12(5).migrate(db)
                            LauncherDatabase.MIGRATION_12_13.migrate(db)
                            LauncherDatabase.MIGRATION_13_14.migrate(db)
                            LauncherDatabase.migration14to15(context.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)).migrate(db)
                            LauncherDatabase.MIGRATION_15_16.migrate(db)
                            LauncherDatabase.MIGRATION_16_17.migrate(db)
                            LauncherDatabase.MIGRATION_17_18.migrate(db)
                            LauncherDatabase.MIGRATION_18_19.migrate(db)
                        }
                    }).build(),
            )
            try { helper.writableDatabase } finally { helper.close() }
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null as SQLiteDatabase.CursorFactory?, SQLiteDatabase.OPEN_READONLY).use { assertEquals(19, it.version) }

            val db = openThroughMigrations(name) as LauncherDatabase
            try {
                assertEquals("kept.pkg", db.workspaceItemDao().getAll().single().packageName)
                assertEquals("Kept folder", db.folderDao().getAll().single().title)
                assertEquals(41, db.widgetDao().all().single().appWidgetId)
                assertTrue(db.drawerAppOverrideDao().getAll().isEmpty())
                db.drawerAppOverrideDao().put(DrawerAppOverrideEntity("same.pkg", "Main", 42, "Old", null))
                db.drawerAppOverrideDao().put(DrawerAppOverrideEntity("same.pkg", "Main", 7, "Other profile", null))
                db.drawerAppOverrideDao().put(DrawerAppOverrideEntity("same.pkg", "Main", 42, "New", "{\"type\":\"builtin\",\"name\":\"clock\"}"))
            } finally { db.close() }

            val reopened = openThroughMigrations(name) as LauncherDatabase
            try {
                assertEquals("kept.pkg", reopened.workspaceItemDao().getAll().single().packageName)
                assertEquals("Kept folder", reopened.folderDao().getAll().single().title)
                assertEquals(41, reopened.widgetDao().all().single().appWidgetId)
                assertEquals("New", reopened.drawerAppOverrideDao().get("same.pkg", "Main", 42)?.customLabel)
                assertEquals("Other profile", reopened.drawerAppOverrideDao().get("same.pkg", "Main", 7)?.customLabel)
                reopened.drawerAppOverrideDao().deleteForUser(42)
                assertEquals(listOf(7L), reopened.drawerAppOverrideDao().getAll().map { it.userSerial })
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test
    fun brokenV7SchemaRepairsOnUpgradeAndKeepsRows() {
        val name = "mig-broken-v7.db"
        seedV7(name, brokenWidgets = true, withRow = true)
        val db = openThroughMigrations(name)
        db.openHelper.writableDatabase.query("SELECT appWidgetId, spanX, spanY, ownerToken FROM widgets").use { cursor ->
            assertTrue("The placed row must survive the repair", cursor.moveToFirst())
            assertEquals(41, cursor.getInt(0))
            assertEquals(2, cursor.getInt(1))
            assertEquals(1, cursor.getInt(2))
            assertTrue(cursor.isNull(3))
        }
        db.close()
        val schema = schemaOf(name)
        // The index-only repair leaves the legacy DEFAULT clauses in place:
        // Room does not compare them, so validation passes.
        assertTrue("Both indices must exist", countMatches(schema, "index_widgets") >= 2)
        context.deleteDatabase(name)
    }

    @Test
    fun indexlessV7SchemaGainsIndicesOnUpgrade() {
        val name = "mig-indexless-v7.db"
        seedV7(name, brokenWidgets = false, withRow = false)
        openThroughMigrations(name).close()
        val schema = schemaOf(name)
        assertEquals("No column defaults may remain", 0, countMatches(schema, "DEFAULT"))
        assertTrue("Both indices must exist", countMatches(schema, "index_widgets") >= 2)
        context.deleteDatabase(name)
    }

    @Test
    fun correctSchema8UpgradesAndKeepsRows() {
        // Version 8 gains a nullable ownership token without changing existing rows.
        val name = "mig-correct-v8.db"
        seedV7(name, brokenWidgets = true, withRow = true)
        val raw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(name).path,
            null as SQLiteDatabase.CursorFactory?,
            SQLiteDatabase.OPEN_READWRITE,
        )
        raw.version = 8
        raw.close()
        val db = openThroughMigrations(name)
        db.openHelper.writableDatabase.query("SELECT appWidgetId, ownerToken FROM widgets").use { cursor ->
            assertTrue("The placed row must survive the upgrade", cursor.moveToFirst())
            assertEquals(41, cursor.getInt(0))
            assertTrue(cursor.isNull(1))
        }
        db.close()
        val schema = schemaOf(name)
        assertTrue("Both indices must exist", countMatches(schema, "index_widgets") >= 2)
        context.deleteDatabase(name)
    }

    @Test
    fun v8FoldersRetainPlacementAndMembership() {
        val name = "mig-folders-v8.db"
        seedV7(name, brokenWidgets = false, withRow = false)
        val raw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(name).path,
            null as SQLiteDatabase.CursorFactory?,
            SQLiteDatabase.OPEN_READWRITE,
        )
        raw.execSQL("CREATE INDEX IF NOT EXISTS index_widgets_appWidgetId ON widgets (appWidgetId)")
        raw.execSQL("CREATE INDEX IF NOT EXISTS index_widgets_pageId ON widgets (pageId)")
        raw.execSQL("INSERT INTO folders (id, title, cellIndex, pageId) VALUES (37, 'Kept', 5, 1)")
        raw.execSQL("INSERT INTO workspace_items (id, packageName, className, container, cellIndex, userSerial, folderId, pageId) VALUES (41, 'pkg', 'Activity', 'DOCK', 0, 0, 37, NULL)")
        raw.version = 8
        raw.close()

        val db = openThroughMigrations(name)
        db.openHelper.writableDatabase.query("SELECT id, title, cellIndex, pageId, container FROM folders WHERE id = 37").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(37, cursor.getInt(0))
            assertEquals("Kept", cursor.getString(1))
            assertEquals(5, cursor.getInt(2))
            assertEquals(1, cursor.getInt(3))
            assertEquals("WORKSPACE", cursor.getString(4))
        }
        db.openHelper.writableDatabase.query("SELECT folderId FROM workspace_items WHERE id = 41").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(37, cursor.getInt(0))
        }
        db.close()
        context.deleteDatabase(name)
    }

    private fun countMatches(text: String, needle: String): Int =
        Regex(Regex.escape(needle)).findAll(text).count()
}
