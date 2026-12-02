package dev.vladon.vesna.launcher.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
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
        val db = Room.databaseBuilder(context, LauncherDatabase::class.java, name)
            .addMigrations(*LauncherDatabase.MIGRATIONS_1_TO_9)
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

    private fun countMatches(text: String, needle: String): Int =
        Regex(Regex.escape(needle)).findAll(text).count()
}
