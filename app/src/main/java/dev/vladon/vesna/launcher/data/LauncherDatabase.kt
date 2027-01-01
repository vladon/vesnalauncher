package dev.vladon.vesna.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.DEFAULT_WORKSPACE_PAGE_ID
import dev.vladon.vesna.launcher.workspace.WorkspaceItem
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.folderActionFromJson
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

@Database(
    entities = [WorkspaceItemEntity::class, FolderEntity::class, WorkspacePageEntity::class, WorkspaceGridEntity::class, WidgetEntity::class, WorkspaceStateEntity::class, DrawerAppOverrideEntity::class],
    version = 21,
    exportSchema = true,
)
abstract class LauncherDatabase : RoomDatabase() {

    abstract fun workspaceItemDao(): WorkspaceItemDao

    abstract fun folderDao(): FolderDao

    abstract fun drawerAppOverrideDao(): DrawerAppOverrideDao

    abstract fun workspacePageDao(): WorkspacePageDao

    internal abstract fun workspaceGridDao(): WorkspaceGridDao

    internal abstract fun workspaceStateDao(): WorkspaceStateDao

    internal abstract fun widgetDao(): WidgetDao

    companion object {
        /** Room DDL for `workspace_pages` (fresh installs get it from the entity). */
        private const val SQL_CREATE_PAGES =
            "CREATE TABLE IF NOT EXISTS `workspace_pages` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`rank` INTEGER NOT NULL)"

        /** The single default page row. */
        private const val SQL_SEED_DEFAULT_PAGE =
            "INSERT INTO `workspace_pages` (`id`, `rank`) VALUES ($DEFAULT_WORKSPACE_PAGE_ID, 0)"

        /**
         * Seeds the default page at schema creation. The production builder and
         * every in-memory test builder add this same callback so both start
         * with page [DEFAULT_WORKSPACE_PAGE_ID]; upgraded installs get the row
         * from [MIGRATION_3_4] instead (onCreate never runs for existing files).
         */
        val DEFAULT_PAGE_SEED_CALLBACK: RoomDatabase.Callback = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(SQL_SEED_DEFAULT_PAGE)
            }
        }

        /** 1 → 2: added per-profile ownership of layout entries. */
        /** 6 → 7: the widget placements table (ENG-102; additive, no fallback). */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `widgets` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`appWidgetId` INTEGER NOT NULL, " +
                        "`providerPackage` TEXT NOT NULL, " +
                        "`providerClass` TEXT NOT NULL, " +
                        "`pageId` INTEGER NOT NULL, " +
                        "`cellIndex` INTEGER NOT NULL, " +
                        "`spanX` INTEGER NOT NULL, " +
                        "`spanY` INTEGER NOT NULL, " +
                        "`userSerial` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_widgets_pageId` ON `widgets` (`pageId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_widgets_appWidgetId` ON `widgets` (`appWidgetId`)")
            }
        }

        /**
         * 7 → 8 (#267): the slice-1 migration created two indices the entity
         * does not declare, which Room's schema validation rejects on every
         * launch of an upgraded database. The entity now declares them, so
         * this migration only adds the missing indices; columns match as-is
         * (Room does not compare DEFAULT clauses) and all rows are kept.
         */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_widgets_appWidgetId` ON `widgets` (`appWidgetId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_widgets_pageId` ON `widgets` (`pageId`)")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE widgets ADD COLUMN ownerToken TEXT")
            }
        }

        private fun columns(db: SupportSQLiteDatabase, table: String): Set<String> =
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                buildSet { while (cursor.moveToNext()) add(cursor.getString(nameIndex)) }
            }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Two v9 releases used the same version for different schemas.
                val hasContainer = "container" in columns(db, "folders")
                val hasOwnerToken = "ownerToken" in columns(db, "widgets")
                check(hasContainer != hasOwnerToken) { "Unsupported v9 launcher database schema" }
                if (!hasContainer) {
                    db.execSQL("ALTER TABLE folders ADD COLUMN container TEXT NOT NULL DEFAULT 'WORKSPACE'")
                }
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN exactX REAL")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN exactY REAL")
                db.execSQL("ALTER TABLE folders ADD COLUMN exactX REAL")
                db.execSQL("ALTER TABLE folders ADD COLUMN exactY REAL")
                db.execSQL("ALTER TABLE workspace_grid ADD COLUMN subgrid INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN restoredPending INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE workspace_items SET restoredPending = 1")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `workspace_state` (" +
                        "`id` INTEGER NOT NULL PRIMARY KEY, " +
                        "`seeded` INTEGER NOT NULL, " +
                        "`initialized` INTEGER NOT NULL, " +
                        "`legacySeedPending` INTEGER NOT NULL)",
                )
                db.execSQL("INSERT INTO `workspace_state` (`id`, `seeded`, `initialized`, `legacySeedPending`) VALUES (1, 0, 1, 1)")
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN userSerial INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 2 → 3: added folders and per-entry folder membership. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, `cellIndex` INTEGER NOT NULL)",
                )
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN folderId INTEGER")
            }
        }

        /**
         * 3 → 4: added workspace pages. Creates `workspace_pages`, seeds the
         * default page, then adds the nullable `pageId` foreign-key columns and
         * their indices. `ALTER TABLE ADD COLUMN` accepts a `REFERENCES` clause
         * when the added column's default is NULL (ours declares none), so
         * existing installs get the same enforced `ON DELETE RESTRICT` page
         * reference that fresh installs are created with. Every top-level
         * non-DOCK row lands on the default page — including rows with unknown
         * legacy container values, which the domain mapping falls back to
         * WORKSPACE — while dock rows and folder members keep no page (NULL
         * passes the foreign key). All folders move onto the default page; the
         * parent row is inserted before any child references it.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(SQL_CREATE_PAGES)
                db.execSQL(SQL_SEED_DEFAULT_PAGE)
                db.execSQL(
                    "ALTER TABLE workspace_items ADD COLUMN pageId INTEGER " +
                        "REFERENCES workspace_pages(id) ON DELETE RESTRICT",
                )
                db.execSQL(
                    "UPDATE workspace_items SET pageId = $DEFAULT_WORKSPACE_PAGE_ID " +
                        "WHERE folderId IS NULL AND container != 'DOCK'",
                )
                db.execSQL(
                    "ALTER TABLE folders ADD COLUMN pageId INTEGER " +
                        "REFERENCES workspace_pages(id) ON DELETE RESTRICT",
                )
                db.execSQL("UPDATE folders SET pageId = $DEFAULT_WORKSPACE_PAGE_ID")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_items_pageId` ON `workspace_items` (`pageId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_folders_pageId` ON `folders` (`pageId`)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // An absent preference keeps the original grid and every saved cell unchanged.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `workspace_grid` (" +
                        "`id` INTEGER NOT NULL PRIMARY KEY, `columnCount` INTEGER NOT NULL, `rowCount` INTEGER NOT NULL)",
                )
            }
        }

        /**
         * 5 → 6: app-published shortcut (action) support. Three additive,
         * nullable TEXT columns with no SQL default: `shortcutId` marks a saved
         * action row, `shortcutLabel` caches the publisher's action label at
         * pin time, `customLabel` stores a per-pin rename. No index, no backfill
         * and no rewrite: row IDs, placements and every existing value are
         * preserved verbatim, and ordinary app pins keep all three NULL.
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN shortcutId TEXT")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN customLabel TEXT")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN shortcutLabel TEXT")
            }
        }

        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN swipePackage TEXT")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeClass TEXT")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeUserSerial INTEGER")
            }
        }

        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyId TEXT")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN legacyRecreate INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN configuredToken TEXT")
            }
        }

        internal fun migration14to15(protectedTargets: SharedPreferences): Migration = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val itemColumns = columns(db, "workspace_items")
                val commonColumns = setOf(
                    "id", "packageName", "className", "container", "cellIndex", "userSerial", "folderId", "pageId",
                    "shortcutId", "customLabel", "shortcutLabel", "exactX", "exactY", "restoredPending",
                    "swipePackage", "swipeClass", "swipeUserSerial", "legacyId", "configuredToken",
                )
                val sensitiveColumns = setOf("legacyIntentUri", "legacyIcon", "legacyInstallTime")
                val hasLegacyRecreate = "legacyRecreate" in itemColumns
                val unsafe = itemColumns.containsAll(sensitiveColumns)
                val expectedColumns = commonColumns +
                    (if (hasLegacyRecreate) setOf("legacyRecreate") else emptySet()) +
                    (if (unsafe) sensitiveColumns else emptySet())
                check((hasLegacyRecreate || unsafe) && itemColumns == expectedColumns) {
                    "Unsupported v14 launcher database schema"
                }

                protectGestureTargets(db, protectedTargets)
                db.execSQL(
                    "CREATE TABLE `workspace_items_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`packageName` TEXT NOT NULL, `className` TEXT NOT NULL, " +
                        "`container` TEXT NOT NULL, `cellIndex` INTEGER NOT NULL, " +
                        "`userSerial` INTEGER NOT NULL, `folderId` INTEGER, `pageId` INTEGER, " +
                        "`shortcutId` TEXT, `customLabel` TEXT, `shortcutLabel` TEXT, " +
                        "`exactX` REAL, `exactY` REAL, `restoredPending` INTEGER NOT NULL DEFAULT 0, " +
                        "`swipePackage` TEXT, `swipeClass` TEXT, `swipeUserSerial` INTEGER, " +
                        "`legacyId` TEXT, `legacyRecreate` INTEGER NOT NULL DEFAULT 0, `configuredToken` TEXT, " +
                        "FOREIGN KEY(`pageId`) REFERENCES `workspace_pages`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)",
                )
                val oldMarker = if (hasLegacyRecreate) "`legacyRecreate`" else "0"
                val legacyRecreate = if (unsafe) "CASE WHEN `legacyId` IS NOT NULL THEN 1 ELSE $oldMarker END" else oldMarker
                fun preserved(column: String): String = if (unsafe)
                    "CASE WHEN `legacyId` IS NOT NULL THEN NULL ELSE `$column` END" else "`$column`"
                db.execSQL(
                    "INSERT INTO `workspace_items_new` (" +
                        "`id`, `packageName`, `className`, `container`, `cellIndex`, `userSerial`, `folderId`, `pageId`, " +
                        "`shortcutId`, `customLabel`, `shortcutLabel`, `exactX`, `exactY`, `restoredPending`, " +
                        "`swipePackage`, `swipeClass`, `swipeUserSerial`, `legacyId`, `legacyRecreate`, `configuredToken`) " +
                        "SELECT `id`, `packageName`, `className`, `container`, `cellIndex`, `userSerial`, `folderId`, `pageId`, " +
                        "`shortcutId`, ${preserved("customLabel")}, ${preserved("shortcutLabel")}, `exactX`, `exactY`, `restoredPending`, " +
                        "`swipePackage`, `swipeClass`, `swipeUserSerial`, " +
                        "`legacyId`, $legacyRecreate, `configuredToken` FROM `workspace_items`",
                )
                db.query("PRAGMA secure_delete = ON").use { cursor -> check(cursor.moveToFirst() && cursor.getInt(0) == 1) { "Unable to enable secure deletion for workspace migration" } }
                db.execSQL("DROP TABLE `workspace_items`")
                db.execSQL("ALTER TABLE `workspace_items_new` RENAME TO `workspace_items`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_items_packageName_className` ON `workspace_items` (`packageName`, `className`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_items_pageId` ON `workspace_items` (`pageId`)")
            }
        }

        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeDownPackage TEXT")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeDownClass TEXT")
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN swipeDownUserSerial INTEGER")
            }
        }

        internal val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE folders ADD COLUMN swipeToOpen INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE folders ADD COLUMN swipeUpAction TEXT")
                db.execSQL("ALTER TABLE folders ADD COLUMN swipeDownAction TEXT")
                db.execSQL("ALTER TABLE folders ADD COLUMN tapAction TEXT")
            }
        }

        internal fun migration11to12(
            capacity: Int?,
            activePageId: Long? = null,
            mainPageId: Long? = null,
            legacySeeded: Boolean = false,
        ): Migration {
            return object : Migration(11, 12) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    val releasedMain = "ownerToken" in columns(db, "widgets")
                    // Released main rendered four dock slots by default; visual builds used the current default.
                    val oldCapacity = DockPages.coerce(capacity ?: if (releasedMain) 4 else DockPages.DEFAULT_CAPACITY)
                    data class OldDockRow(val folder: Boolean, val id: Long, val slot: Long)

                    val rows = mutableListOf<OldDockRow>()
                    db.query(
                        "SELECT folder, id, cellIndex FROM (" +
                            "SELECT 0 AS folder, id, cellIndex FROM workspace_items WHERE container = 'DOCK' AND folderId IS NULL " +
                            "UNION ALL SELECT 1 AS folder, id, cellIndex FROM folders WHERE container = 'DOCK'" +
                            ") ORDER BY cellIndex, folder, id",
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            rows.add(OldDockRow(cursor.getInt(0) != 0, cursor.getLong(1), cursor.getLong(2)))
                        }
                    }
                    val physicalCapacity = DockPages.MAX_PAGES * DockPages.MAX_CAPACITY
                    check(rows.size <= physicalCapacity) { "Too many dock rows to migrate" }
                    val newCapacity = maxOf(oldCapacity, (rows.size + DockPages.MAX_PAGES - 1) / DockPages.MAX_PAGES)
                    val planned = mutableListOf<Pair<OldDockRow, Int>>()
                    val repairPending: Boolean
                    if (releasedMain) {
                        var previousOrdinal: Long? = null
                        var invalidOrdinal = false
                        for ((index, row) in rows.withIndex()) {
                            if (row.slot < 0 || row.slot == previousOrdinal) invalidOrdinal = true
                            previousOrdinal = row.slot
                            val physical = (index / newCapacity) * DockPages.MAX_CAPACITY + index % newCapacity
                            planned.add(row to physical)
                        }
                        repairPending = invalidOrdinal || newCapacity > oldCapacity
                    } else {
                        val oldLimit = oldCapacity * DockPages.MAX_PAGES
                        val visibleCapacity = newCapacity * DockPages.MAX_PAGES
                        val occupied = BooleanArray(physicalCapacity)
                        val repairs = mutableListOf<OldDockRow>()
                        for (row in rows) {
                            if (row.slot >= 0 && row.slot < oldLimit) {
                                val slot = row.slot.toInt()
                                val physical = (slot / oldCapacity) * DockPages.MAX_CAPACITY + slot % oldCapacity
                                if (!occupied[physical]) {
                                    occupied[physical] = true
                                    planned.add(row to physical)
                                    continue
                                }
                            }
                            repairs.add(row)
                        }
                        for (row in repairs) {
                            val start = if (row.slot >= 0 && row.slot < oldLimit) {
                                val slot = row.slot.toInt()
                                val dense = (slot / oldCapacity) * newCapacity + slot % oldCapacity
                                (dense + 1) % visibleCapacity
                            } else 0
                            var target = -1
                            for (offset in 0 until visibleCapacity) {
                                val slot = (start + offset) % visibleCapacity
                                val physical = (slot / newCapacity) * DockPages.MAX_CAPACITY + slot % newCapacity
                                if (!occupied[physical]) {
                                    target = physical
                                    break
                                }
                            }
                            check(target >= 0) { "No free dock slot" }
                            occupied[target] = true
                            planned.add(row to target)
                        }
                        repairPending = repairs.isNotEmpty() || newCapacity > oldCapacity
                    }
                    db.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockCapacity INTEGER NOT NULL DEFAULT 5")
                    db.execSQL("ALTER TABLE workspace_grid ADD COLUMN dockPageCount INTEGER NOT NULL DEFAULT 2")
                    db.execSQL(
                        "INSERT OR IGNORE INTO workspace_grid (id, columnCount, rowCount, subgrid, dockCapacity, dockPageCount) " +
                            "VALUES (1, ${GridCanvas.DEFAULT.columns}, ${GridCanvas.DEFAULT.rows}, 0, $newCapacity, 2)",
                    )
                    val highestSlot = planned.maxOfOrNull { it.second } ?: -1
                    val pageCount = maxOf(2, if (highestSlot < 0) 0 else highestSlot / DockPages.MAX_CAPACITY + 1)
                    db.execSQL("UPDATE workspace_grid SET dockCapacity = $newCapacity, dockPageCount = $pageCount")
                    for ((row, slot) in planned) {
                        val table = if (row.folder) "folders" else "workspace_items"
                        db.execSQL("UPDATE $table SET cellIndex = ? WHERE id = ?", arrayOf<Any>(slot, row.id))
                    }
                    db.execSQL("ALTER TABLE workspace_state ADD COLUMN activePageId INTEGER NOT NULL DEFAULT 1")
                    db.execSQL("ALTER TABLE workspace_state ADD COLUMN mainPageId INTEGER NOT NULL DEFAULT 1")
                    db.execSQL("ALTER TABLE workspace_state ADD COLUMN dockRepairPending INTEGER NOT NULL DEFAULT 0")
                    val pageIds = mutableListOf<Long>()
                    db.query("SELECT id FROM workspace_pages ORDER BY rank").use { cursor ->
                        while (cursor.moveToNext()) pageIds.add(cursor.getLong(0))
                    }
                    check(pageIds.isNotEmpty()) { "Workspace must contain at least one page" }
                    val active = activePageId?.takeIf { it in pageIds } ?: pageIds.first()
                    val main = mainPageId?.takeIf { it in pageIds } ?: pageIds.first()
                    db.execSQL(
                        "INSERT OR IGNORE INTO workspace_state (id, seeded, initialized, legacySeedPending) VALUES (1, 0, 0, 0)",
                    )
                    if (releasedMain) {
                        val seeded = if (legacySeeded) 1 else 0
                        db.execSQL(
                            "UPDATE workspace_state SET seeded = ?, initialized = ?, legacySeedPending = 0 " +
                                "WHERE id = 1 AND legacySeedPending = 1",
                            arrayOf<Any>(seeded, seeded),
                        )
                    }
                    db.execSQL(
                        "UPDATE workspace_state SET activePageId = ?, mainPageId = ? WHERE id = 1",
                        arrayOf(active, main),
                    )
                    if (repairPending) {
                        db.execSQL("UPDATE workspace_state SET dockRepairPending = 1 WHERE id = 1")
                    }
                }
            }
        }

        internal val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_items ADD COLUMN iconOverride TEXT")
            }
        }

        internal val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_pages ADD COLUMN pageTargetGeneration TEXT NOT NULL DEFAULT ''")
            }
        }

        private fun isGestureToken(value: String?): Boolean {
            if (value == null || !value.startsWith(GestureTargetStore.TOKEN_PREFIX)) return false
            val id = value.removePrefix(GestureTargetStore.TOKEN_PREFIX)
            return try {
                UUID.fromString(id).toString() == id
            } catch (_: IllegalArgumentException) {
                false
            }
        }

        private fun isSafeInlineFolderAction(value: String): Boolean = try {
            val action = folderActionFromJson(JSONObject(value))
            action != null && action !is FolderAction.App
        } catch (_: JSONException) {
            false
        }

        private fun gestureText(cursor: Cursor, index: Int): String? = when (cursor.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
            else -> error("Unsupported gesture text value")
        }

        private fun gestureSerial(cursor: Cursor, index: Int): Long? = when (cursor.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
            else -> error("Unsupported gesture profile value")
        }

        private fun protectGestureTargets(db: SupportSQLiteDatabase, protectedTargets: SharedPreferences) {
            val store = GestureTargetStore(protectedTargets) { false }
            // Historical profile serials do not prove source-device provenance, so restored payloads must not auto-launch.
            val quarantinedTokens by lazy {
                val tokens = mutableMapOf<String, String>()
                for ((token, value) in protectedTargets.all) {
                    if (isGestureToken(token) && value is String) tokens.putIfAbsent(value, token)
                }
                tokens
            }
            fun quarantine(raw: String): String {
                val envelope = JSONObject().put("kind", "legacy_quarantined").put("payload", raw).toString()
                quarantinedTokens[envelope]?.let { return it }
                val token = checkNotNull(store.protect(envelope)) {
                    "Could not protect quarantined legacy gesture target"
                }
                quarantinedTokens[envelope] = token
                return token
            }

            val itemColumns = columns(db, "workspace_items")

            fun protectDirection(packageColumn: String, classColumn: String, serialColumn: String) {
                val expected = setOf(packageColumn, classColumn, serialColumn)
                val present = itemColumns.intersect(expected)
                check(present.isEmpty() || present == expected) { "Incomplete gesture schema" }
                if (present.isEmpty()) return
                val updates = mutableListOf<Pair<Long, String>>()
                db.query("SELECT id, `$packageColumn`, `$classColumn`, `$serialColumn` FROM workspace_items").use { cursor ->
                    while (cursor.moveToNext()) {
                        val pkg = gestureText(cursor, 1)
                        val cls = gestureText(cursor, 2)
                        val serial = gestureSerial(cursor, 3)
                        if (pkg == null && cls == null && serial == null) continue
                        if (isGestureToken(pkg) && cls == null && serial == null) continue
                        val payload = JSONObject()
                            .put("package", pkg ?: JSONObject.NULL)
                            .put("class", cls ?: JSONObject.NULL)
                            .put("user", serial ?: JSONObject.NULL)
                        if (pkg != null && cls != null && serial != null && !pkg.startsWith(GestureTargetStore.TOKEN_PREFIX)) {
                            payload.put("kind", "app")
                        }
                        val token = quarantine(payload.toString())
                        updates.add(cursor.getLong(0) to token)
                    }
                }
                for ((id, token) in updates) {
                    db.execSQL(
                        "UPDATE workspace_items SET `$packageColumn` = ?, `$classColumn` = NULL, `$serialColumn` = NULL WHERE id = ?",
                        arrayOf<Any>(token, id),
                    )
                }
            }

            protectDirection("swipePackage", "swipeClass", "swipeUserSerial")
            protectDirection("swipeDownPackage", "swipeDownClass", "swipeDownUserSerial")

            val folderColumns = columns(db, "folders")
            val actions = setOf("swipeUpAction", "swipeDownAction", "tapAction")
            val presentActions = folderColumns.intersect(actions)
            check(presentActions.isEmpty() || presentActions == actions) { "Incomplete folder gesture schema" }
            for (column in presentActions) {
                val updates = mutableListOf<Pair<Long, String>>()
                db.query("SELECT id, `$column` FROM folders").use { cursor ->
                    while (cursor.moveToNext()) {
                        val value = gestureText(cursor, 1) ?: continue
                        if (isGestureToken(value) || isSafeInlineFolderAction(value)) continue
                        val token = quarantine(value)
                        updates.add(cursor.getLong(0) to token)
                    }
                }
                for ((id, token) in updates) {
                    db.execSQL("UPDATE folders SET `$column` = ? WHERE id = ?", arrayOf<Any>(token, id))
                }
            }
        }

        internal fun requireProtectedGestureTargets(db: SupportSQLiteDatabase) {
            fun verifyDirection(packageColumn: String, classColumn: String, serialColumn: String) {
                db.query("SELECT `$packageColumn`, `$classColumn`, `$serialColumn` FROM workspace_items").use { cursor ->
                    while (cursor.moveToNext()) {
                        val pkg = gestureText(cursor, 0)
                        val cls = gestureText(cursor, 1)
                        val serial = gestureSerial(cursor, 2)
                        check((pkg == null && cls == null && serial == null) ||
                            (isGestureToken(pkg) && cls == null && serial == null)) {
                            "Unprotected pin gesture target"
                        }
                    }
                }
            }
            verifyDirection("swipePackage", "swipeClass", "swipeUserSerial")
            verifyDirection("swipeDownPackage", "swipeDownClass", "swipeDownUserSerial")
            db.query("SELECT swipeUpAction, swipeDownAction, tapAction FROM folders").use { cursor ->
                while (cursor.moveToNext()) {
                    for (index in 0..2) {
                        val value = gestureText(cursor, index) ?: continue
                        check(isGestureToken(value) || isSafeInlineFolderAction(value)) {
                            "Unprotected folder gesture action"
                        }
                    }
                }
            }
        }

        internal fun migration19to20(protectedTargets: SharedPreferences): Migration = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                protectGestureTargets(db, protectedTargets)
                if ("ownerToken" !in columns(db, "widgets")) {
                    db.execSQL("ALTER TABLE widgets ADD COLUMN ownerToken TEXT")
                }
            }
        }

        internal fun migration20to21(protectedTargets: SharedPreferences): Migration = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Visual v20 already has overrides but skipped main's gesture and widget migration.
                if (columns(db, "drawer_app_overrides").isNotEmpty()) {
                    migration19to20(protectedTargets).migrate(db)
                    return
                }
                db.execSQL(
                    "CREATE TABLE `drawer_app_overrides` (" +
                        "`packageName` TEXT NOT NULL, `className` TEXT NOT NULL, " +
                        "`userSerial` INTEGER NOT NULL, `customLabel` TEXT, `iconOverride` TEXT, " +
                        "PRIMARY KEY(`packageName`, `className`, `userSerial`))",
                )
            }
        }

        /** Every migration in order; exposed for MigrationTestHelper-based tests. */
        internal val MIGRATIONS_1_TO_11: Array<Migration> = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
            MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
            MIGRATION_10_11,
        )

        private val NON_DESTRUCTIVE_OPEN_HELPER_FACTORY = object : SupportSQLiteOpenHelper.Factory {
            override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
                val original = configuration.callback
                val callback = object : SupportSQLiteOpenHelper.Callback(original.version) {
                    override fun onConfigure(db: SupportSQLiteDatabase) = original.onConfigure(db)
                    override fun onCreate(db: SupportSQLiteDatabase) = original.onCreate(db)
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                        original.onUpgrade(db, oldVersion, newVersion)
                    override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                        original.onDowngrade(db, oldVersion, newVersion)
                    override fun onOpen(db: SupportSQLiteDatabase) = original.onOpen(db)
                    override fun onCorruption(db: SupportSQLiteDatabase) {
                        throw SQLiteDatabaseCorruptException("Launcher database corruption detected")
                    }
                }
                return FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration(
                        configuration.context,
                        configuration.name,
                        callback,
                        configuration.useNoBackupDirectory,
                        false,
                    ),
                )
            }
        }

        fun build(appContext: Context): LauncherDatabase {
            val preferences = appContext.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
            val protectedTargets = appContext.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)
            val legacyPreferences = preferences.all
            val activePageId = legacyPreferences["workspace_active_page"] as? Long
            val mainPageId = legacyPreferences["workspace_main_page"] as? Long
            val dockCapacity = legacyPreferences["dock_capacity"] as? Int
            val legacySeeded = legacyPreferences["workspace_seeded"] as? Boolean ?: false
            return Room.databaseBuilder(appContext, LauncherDatabase::class.java, "vesna-launcher.db")
                .openHelperFactory(NON_DESTRUCTIVE_OPEN_HELPER_FACTORY)
                .addMigrations(*MIGRATIONS_1_TO_11)
                .addMigrations(migration11to12(dockCapacity, activePageId, mainPageId, legacySeeded))
                .addMigrations(MIGRATION_12_13)
                .addMigrations(MIGRATION_13_14)
                .addMigrations(migration14to15(protectedTargets))
                .addMigrations(MIGRATION_15_16)
                .addMigrations(MIGRATION_16_17)
                .addMigrations(MIGRATION_17_18)
                .addMigrations(MIGRATION_18_19)
                .addMigrations(migration19to20(protectedTargets))
                .addMigrations(migration20to21(protectedTargets))
                .addCallback(DEFAULT_PAGE_SEED_CALLBACK)
                .build()
        }
    }
}

internal fun WorkspaceItemEntity.swipeTarget(): AppKey? = if (swipePackage != null && swipeClass != null && swipeUserSerial != null) AppKey(swipePackage, swipeClass, swipeUserSerial) else null

internal fun WorkspaceItemEntity.swipeDownTarget(): AppKey? = if (swipeDownPackage != null && swipeDownClass != null && swipeDownUserSerial != null) AppKey(swipeDownPackage, swipeDownClass, swipeDownUserSerial) else null

/** Entity to domain mapping. Unknown container values fall back to WORKSPACE. */
fun WorkspaceItemEntity.toDomain(): WorkspaceItem =
    WorkspaceItem(
        id = id,
        key = AppKey(packageName, className, userSerial, shortcutId, legacyId),
        swipeTarget = swipeTarget(),
        swipeDownTarget = swipeDownTarget(),
        container = Container.entries.firstOrNull { it.name == container } ?: Container.WORKSPACE,
        cellIndex = cellIndex,
        userSerial = userSerial,
        folderId = folderId,
        pageId = pageId,
        customLabel = customLabel,
        shortcutLabel = shortcutLabel,
        legacyRecreate = legacyRecreate,
        configuredToken = configuredToken,
        exactX = exactX,
        exactY = exactY,
        iconOverride = iconOverride,
    )

/** Domain to entity mapping (used for inserts; `id = 0` lets Room autogenerate). */
fun WorkspaceItem.toEntity(): WorkspaceItemEntity =
    WorkspaceItemEntity(
        id = id,
        packageName = key.packageName,
        className = key.className,
        container = container.name,
        cellIndex = cellIndex,
        userSerial = key.userSerial,
        folderId = folderId,
        pageId = pageId,
        shortcutId = key.shortcutId,
        legacyId = key.legacyId,
        swipePackage = swipeTarget?.packageName,
        swipeClass = swipeTarget?.className,
        swipeUserSerial = swipeTarget?.userSerial,
        swipeDownPackage = swipeDownTarget?.packageName,
        swipeDownClass = swipeDownTarget?.className,
        swipeDownUserSerial = swipeDownTarget?.userSerial,
        customLabel = customLabel,
        shortcutLabel = shortcutLabel,
        legacyRecreate = legacyRecreate,
        configuredToken = configuredToken,
        exactX = exactX,
        exactY = exactY,
        iconOverride = iconOverride,
    )
