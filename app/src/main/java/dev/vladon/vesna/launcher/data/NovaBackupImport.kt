package dev.vladon.vesna.launcher.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Xml
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.GridPlacement
import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
import dev.vladon.vesna.launcher.workspace.reflowWorkspaceGrid
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipFile
import kotlin.math.floor
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/** One parsed `favorites` row of a Nova backup, carrying the fields the import maps. */
internal data class NovaFavoriteRow(
    val id: Int,
    val itemType: Int,
    val container: Int,
    val screen: Int,
    val cellX: Float,
    val cellY: Float,
    val title: String,
    val intent: String,
    val profileId: Long? = -1L,
)

/**
 * Converts a Nova Launcher backup (a `.novabackup` archive with a `nova.db`
 * SQLite database and `nova.xml` preferences) into a Vesna layout snapshot
 * (#284). Imports personal-profile app pins, folders with their members, and
 * the dock order, plus shortcuts with an explicit component and shortcut ID;
 * Nova widgets, launcher actions, drawer groups, and work-profile rows are skipped — the snapshot format
 * (ADR-BACKUP-1) does not carry them.
 *
 * Vesna keeps in-grid coordinates and reflows displaced workspace items into free cells.
 */
internal object NovaBackupImport {
    const val DESKTOP_CONTAINER = -100
    const val HOTSEAT_CONTAINER = -101
    private const val FOLDER_ITEM_TYPE = 2
    private val COMPONENT_EXTRA = Regex("(?:^|;)component=([^;]+)")
    private val PROFILE_EXTRA = Regex("(?:^|;)(?:l\\.profile|i\\.userid)=([^;]*)")
    private val SHORTCUT_EXTRA = Regex("(?:^|;)S\\.shortcut_id=([^;]+)")
    private val GRID_STRING = Regex("(\\d+)x(\\d+)")
    private val SUBGRID = Regex("\\bsubgrid\\b", RegexOption.IGNORE_CASE)

    private fun decodedComponent(intent: String): String? {
        val components = COMPONENT_EXTRA.findAll(intent).iterator()
        if (!components.hasNext()) return null
        val raw = components.next().groupValues[1]
        if (components.hasNext()) return null
        return decodeComponent(raw)
    }

    private fun decodeComponent(raw: String): String? = try {
        URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun isPersonalSerial(serial: String): Boolean =
        serial.toLongOrNull().let { it == -1L || it == 0L }

    /** The `pkg/class` component of a Nova intent URI, or null for non-personal or invalid rows. */
    internal fun component(intent: String): Pair<String, String>? {
        val decoded = decodedComponent(intent) ?: return null
        val suffix = decoded.lastIndexOf('#')
        if (suffix >= 0 && !isPersonalSerial(decoded.substring(suffix + 1))) return null
        val value = if (suffix >= 0) decoded.substring(0, suffix) else decoded
        if ('#' in value) return null
        val slash = value.indexOf('/')
        if (slash <= 0) return null
        val pkg = value.substring(0, slash)
        val activity = value.substring(slash + 1)
        if (activity.isEmpty()) return null
        val cls = when {
            activity.startsWith(".") -> pkg + activity
            !activity.contains('.') -> "$pkg.$activity"
            else -> activity
        }
        if (pkg.isBlank() || cls.isBlank()) return null
        return pkg to cls
    }

    /** Work and unknown profile markers must not be mapped to the personal user. */
    internal fun isWorkProfileIntent(intent: String): Boolean {
        if (PROFILE_EXTRA.findAll(intent).any { !isPersonalSerial(it.groupValues[1]) }) return true
        val components = COMPONENT_EXTRA.findAll(intent).iterator()
        if (!components.hasNext()) return false
        val raw = components.next().groupValues[1]
        if (components.hasNext()) return true
        val decoded = decodeComponent(raw) ?: return true
        val suffix = decoded.lastIndexOf('#')
        return suffix >= 0 &&
            (!isPersonalSerial(decoded.substring(suffix + 1)) || '#' in decoded.substring(0, suffix))
    }

    /**
     * Builds the snapshot from already-read backup data. Pure over its inputs so
     * unit tests can feed synthetic rows without an Android database.
     */
    fun snapshotFrom(
        prefs: Map<String, String>,
        favorites: List<NovaFavoriteRow>,
        screenRanks: Map<Int, Int>,
    ): LayoutSnapshot {
        val dockCapacity = prefs["dock_grid_cols"]?.let {
            it.toIntOrNull()?.takeIf { value -> value in DockPages.MIN_CAPACITY..DockPages.MAX_CAPACITY }
                ?: throw LayoutSnapshotException("Invalid Nova dock capacity")
        } ?: DockPages.DEFAULT_CAPACITY
        val dockPageCount = prefs["dock_pages_count"]?.let {
            it.toIntOrNull()?.takeIf { value -> value in 1..DockPages.MAX_PAGES }
                ?: throw LayoutSnapshotException("Invalid Nova dock page count")
        } ?: DockPages.DEFAULT_PAGE_COUNT
        val columns = (prefs["desktop_grid_cols"]?.toIntOrNull()
            ?: gridString(prefs, rows = false) ?: 5)
            .coerceIn(GridCanvas.MIN_COLUMNS, GridCanvas.MAX_COLUMNS)
        val rows = (prefs["desktop_grid_rows"]?.toIntOrNull()
            ?: gridString(prefs, rows = true) ?: 5)
            .coerceIn(GridCanvas.MIN_ROWS, GridCanvas.MAX_ROWS)

        val personalFavorites = favorites.filter { (it.profileId == -1L || it.profileId == 0L) && !isWorkProfileIntent(it.intent) }
        val desktop = personalFavorites.filter { it.container == DESKTOP_CONTAINER }.sortedBy { it.id }
        val folderRows = desktop.filter { it.itemType == FOLDER_ITEM_TYPE }
        val desktopApps = desktop.mapNotNull { row -> personalApp(row)?.let { row to it } }
        val dockRows = personalFavorites.filter { it.container == HOTSEAT_CONTAINER }
            .filter { it.itemType == FOLDER_ITEM_TYPE || personalApp(it) != null }
            .sortedWith(compareBy({ it.screen }, { it.cellX }, { it.id }))
        val dockFolderRows = dockRows.filter { it.itemType == FOLDER_ITEM_TYPE }
        val allFolderRows = folderRows + dockFolderRows
        val pagePositions = (folderRows.asSequence().map { it.screen } + desktopApps.asSequence().map { it.first.screen })
            .distinct()
            .sortedWith(compareBy({ screenRanks[it] ?: Int.MAX_VALUE }, { it }))
            .take(MAX_WORKSPACE_PAGES)
            .withIndex()
            .associate { (index, id) -> id to index }
        val canvas = GridCanvas(columns, rows)
        fun placement(row: NovaFavoriteRow, folder: Boolean): GridPlacement {
            if (!row.cellX.isFinite() || !row.cellY.isFinite()) {
                throw LayoutSnapshotException("Nova workspace position is not finite")
            }
            val cell = canvas.cellForPosition(row.cellX, row.cellY) ?: -1
            val fractional = cell >= 0 && (row.cellX != floor(row.cellX) || row.cellY != floor(row.cellY))
            return GridPlacement(
                row.id.toLong(), folder, pagePositions[row.screen] ?: -1, cell,
                oldX = row.cellX.takeIf { fractional }, oldY = row.cellY.takeIf { fractional },
            )
        }

        val placements = ArrayList<GridPlacement>(folderRows.size + desktopApps.size)
        folderRows.forEach { placements.add(placement(it, folder = true)) }
        desktopApps.forEach { (row, _) -> placements.add(placement(row, folder = false)) }
        val pageCount = reflowWorkspaceGrid(canvas, canvas, pagePositions.size.coerceAtLeast(1), placements)
            ?: throw LayoutSnapshotException("Nova workspace exceeds Vesna's page capacity")
        val byId = placements.associateBy { it.id.toInt() }
        val folders = folderRows.map { folder ->
            val position = byId.getValue(folder.id)
            FolderSnapshot(folder.title, position.page, position.cell, position.exactX, position.exactY)
        } + dockFolderRows.map { FolderSnapshot(it.title, -1, -1) }

        val membersByFolder = if (allFolderRows.isEmpty()) {
            emptyMap()
        } else {
            val folderIds = allFolderRows.mapTo(HashSet()) { it.id }
            personalFavorites.asSequence().filter { it.container in folderIds }.groupBy { it.container }
        }
        val pins = ArrayList<PinSnapshot>()
        allFolderRows.forEachIndexed { folderIndex, folder ->
            membersByFolder[folder.id].orEmpty()
                .mapNotNull { row -> personalApp(row)?.let { row to it } }
                .sortedWith(compareBy({ it.first.cellY }, { it.first.cellX }, { it.first.id }))
                .forEachIndexed { position, (row, app) ->
                    pins.add(PinSnapshot(app.first, app.second, 0, position, folderIndex, app.third, row.title.takeIf { it.isNotBlank() }, null))
                }
        }
        desktopApps.forEach { (row, app) ->
            val position = byId.getValue(row.id)
            pins.add(PinSnapshot(app.first, app.second, position.page, position.cell, null, app.third, row.title.takeIf { it.isNotBlank() }, null, position.exactX, position.exactY))
        }

        val folderIndices = allFolderRows.mapIndexed { index, folder -> folder.id to index }.toMap()
        val dock = dockRows.mapNotNull { row ->
            if (!row.cellX.isFinite() || row.cellX != floor(row.cellX) || row.cellY != 0f ||
                row.screen !in 0 until DockPages.MAX_PAGES ||
                row.cellX < 0f || row.cellX >= DockPages.MAX_CAPACITY
            ) {
                throw LayoutSnapshotException("Invalid Nova dock position")
            }
            val slot = row.screen * DockPages.MAX_CAPACITY + row.cellX.toInt()
            if (row.itemType == FOLDER_ITEM_TYPE) {
                DockFolderSnapshot(folderIndices.getValue(row.id), slot = slot)
            } else {
                personalApp(row)?.let { app ->
                    DockPinSnapshot(app.first, app.second, app.third, row.title.takeIf { it.isNotBlank() }, null, slot = slot)
                }
            }
        }

        if (dock.size > DockPages.totalCapacity(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES)) {
            throw LayoutSnapshotException("Nova dock exceeds Vesna's dock capacity")
        }
        if (placements.isEmpty() && dock.isEmpty()) {
            throw LayoutSnapshotException("Nova backup has no importable items")
        }

        return LayoutSnapshot(
            columns, rows, seeded = true,
            pages = (0 until pageCount).toList(),
            dock = dock,
            dockCapacity = dockCapacity,
            dockPageCount = dockPageCount,
            folders = folders,
            pins = pins,
            subgrid = prefs["desktop_grid"]?.let { SUBGRID.containsMatchIn(it) } == true,
        ).also { it.validateCollisions() }
    }

    private fun personalApp(row: NovaFavoriteRow): Triple<String, String, String?>? {
        if (row.itemType != 0 && row.itemType != 6) return null
        val (pkg, cls) = component(row.intent) ?: return null
        val shortcutId = if (row.itemType == 6) {
            val raw = SHORTCUT_EXTRA.find(row.intent)?.groupValues?.get(1) ?: return null
            val decoded = try {
                URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
            } catch (_: IllegalArgumentException) {
                return null
            }
            decoded.takeIf { it.isNotBlank() } ?: return null
        } else {
            null
        }
        return Triple(pkg, cls, shortcutId)
    }

    private fun gridString(prefs: Map<String, String>, rows: Boolean): Int? =
        prefs["desktop_grid"]?.let {
            GRID_STRING.find(it)?.groupValues?.get(if (rows) 1 else 2)?.toIntOrNull()
        }
}

/**
 * Reads a `.novabackup` archive: extracts the SQLite database and preferences,
 * then maps them through [NovaBackupImport.snapshotFrom]. Throws
 * [LayoutSnapshotException] when the archive is not a Nova backup.
 */
internal object NovaBackupReader {
    suspend fun read(
        cacheDir: File,
        limits: BackupReadLimits = BackupReadLimits(),
        open: () -> InputStream?,
    ): LayoutSnapshot = readBackup(open) { input, checkCancelled ->
        try {
            readArchive(input, cacheDir, limits, checkCancelled)
        } catch (error: SQLiteException) {
            throw LayoutSnapshotException("Invalid Nova database", error)
        } catch (error: XmlPullParserException) {
            throw LayoutSnapshotException("Invalid Nova preferences", error)
        }
    }

    private fun readArchive(
        input: InputStream,
        cacheDir: File,
        limits: BackupReadLimits,
        checkCancelled: () -> Unit,
    ): LayoutSnapshot {
        val directory = Files.createTempDirectory(cacheDir.toPath(), "nova-import-").toFile()
        try {
            val archive = File(directory, "archive.zip")
            archive.outputStream().use { input.copyBounded(it, limits.archiveBytes, checkCancelled) }
            checkCancelled()
            checkZipDirectory(archive, limits)

            var dbFile: File? = null
            var prefs: Map<String, String> = emptyMap()
            var foundPrefs = false
            ZipFile(archive).use { zip ->
                if (zip.size() > limits.entries) throw LayoutSnapshotException("Nova archive has too many entries")
                val entries = zip.entries()
                val names = HashSet<String>()
                val total = BackupByteBudget(limits.totalBytes)
                var entryCount = 0
                while (entries.hasMoreElements()) {
                    checkCancelled()
                    if (++entryCount > limits.entries) throw LayoutSnapshotException("Nova archive has too many entries")
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (name.startsWith('/') || name.startsWith('\\') ||
                        (name.length >= 2 && name[0].isLetter() && name[1] == ':') ||
                        name.split('/', '\\').any { it == ".." } || !names.add(name)
                    ) {
                        throw LayoutSnapshotException("Invalid Nova archive entry")
                    }

                    val baseName = name.substringAfterLast('/')
                    val isDatabase = !entry.isDirectory && dbFile == null &&
                        (baseName == "nova.db" || baseName.endsWith(".nova.db") || baseName == "backup.db" || baseName.endsWith(".backup.db"))
                    val isPreferences = !entry.isDirectory && !foundPrefs &&
                        (baseName == "nova.xml" || baseName.endsWith(".nova.xml"))
                    val entryLimit = when { isDatabase -> minOf(limits.entryBytes, limits.databaseBytes); isPreferences -> minOf(limits.entryBytes, limits.xmlBytes); else -> limits.entryBytes }
                    if (entry.size >= 0 && (entry.size > entryLimit || entry.size > total.remaining)) {
                        throw LayoutSnapshotException("Backup exceeds size limit")
                    }

                    val crc = CRC32()
                    val xml = if (isPreferences) ByteArrayOutputStream() else null
                    val size = zip.getInputStream(entry).use { entryInput ->
                        if (isDatabase) {
                            val file = File(directory, "database.db")
                            dbFile = file
                            file.outputStream().use {
                                entryInput.copyBounded(it, entryLimit, checkCancelled, total, crc)
                            }
                        } else {
                            entryInput.copyBounded(xml, entryLimit, checkCancelled, total, crc)
                        }
                    }
                    if ((entry.size >= 0 && entry.size != size) || (entry.crc >= 0 && entry.crc != crc.value)) {
                        throw LayoutSnapshotException("Invalid Nova archive")
                    }
                    if (xml != null) {
                        prefs = parsePreferences(xml.toByteArray().inputStream(), checkCancelled)
                        foundPrefs = true
                    }
                }
            }

            val database = dbFile ?: throw LayoutSnapshotException("The archive does not contain a Nova database")
            checkCancelled()
            SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val favorites = readTable(db, "favorites", listOf("_id", "itemType", "container", "screen", "cellX", "cellY", "title", "intent", "profileId"), checkCancelled) { text, int, float, long ->
                    val id = int("_id") ?: return@readTable null
                    val itemType = int("itemType") ?: 0
                    // Null means the column is absent in older Nova schemas; a present SQL NULL
                    // or non-integer returns the unknown-profile sentinel and remains excluded.
                    val profileId = long("profileId") ?: -1L
                    if (itemType != 0 && itemType != 2 && itemType != 6 ||
                        profileId != -1L && profileId != 0L
                    ) return@readTable null
                    val container = int("container") ?: throw LayoutSnapshotException("Nova favorite has no container")
                    val hotseat = container == NovaBackupImport.HOTSEAT_CONTAINER
                    val screen = int("screen") ?: if (hotseat) throw LayoutSnapshotException("Nova dock position has no screen") else 0
                    val cellX = float("cellX") ?: if (hotseat) throw LayoutSnapshotException("Nova dock position has no cellX") else 0f
                    val cellY = float("cellY") ?: if (hotseat) throw LayoutSnapshotException("Nova dock position has no cellY") else 0f
                    NovaFavoriteRow(
                        id = id,
                        itemType = itemType,
                        container = container,
                        screen = screen,
                        cellX = cellX,
                        cellY = cellY,
                        title = text("title").orEmpty(),
                        intent = text("intent").orEmpty(),
                        profileId = profileId,
                    )
                }
                val screenRanks = if (hasTable(db, "workspaceScreens")) {
                    readTable(db, "workspaceScreens", listOf("_id", "screenRank", "rank"), checkCancelled) { _, int, _, _ ->
                        val id = int("_id") ?: return@readTable null
                        val rank = int("screenRank") ?: int("rank") ?: return@readTable null
                        id to rank
                    }.toMap()
                } else {
                    emptyMap()
                }
                checkCancelled()
                return NovaBackupImport.snapshotFrom(prefs, favorites, screenRanks)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table))
            .use { it.moveToFirst() }

    /** Reads each row through accessor lambdas that look up columns by name. */
    private fun <T> readTable(
        db: SQLiteDatabase,
        table: String,
        columns: List<String>,
        checkCancelled: () -> Unit,
        mapRow: (text: (String) -> String?, int: (String) -> Int?, float: (String) -> Float?, long: (String) -> Long?) -> T?,
    ): List<T> = buildList {
        val available = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                checkCancelled()
                available.add(cursor.getString(nameIndex))
            }
        }
        if (available.none { it.equals("_id", ignoreCase = true) }) throw LayoutSnapshotException("Invalid Nova database")
        val sql = "SELECT ${columns.filter { column -> available.any { it.equals(column, ignoreCase = true) } }.joinToString(",") { "\"$it\"" }} FROM $table"
        var rows = 0
        var textCharacters = 0
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                checkCancelled()
                if (++rows > 16_384) throw LayoutSnapshotException("Nova database has too many rows")
                fun text(name: String): String? {
                    val index = cursor.getColumnIndex(name)
                    if (index < 0 || cursor.getType(index) == Cursor.FIELD_TYPE_NULL) return null
                    val value = cursor.getString(index)
                    if (value.length > 16_384 || value.length > 2_097_152 - textCharacters) {
                        throw LayoutSnapshotException("Nova backup contains too much layout text")
                    }
                    textCharacters += value.length
                    return value
                }
                fun int(name: String): Int? =
                    cursor.getColumnIndex(name).takeIf { it >= 0 }?.let { index ->
                        if (cursor.getType(index) != Cursor.FIELD_TYPE_INTEGER) null
                        else cursor.getLong(index).takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
                    }
                fun float(name: String): Float? =
                    cursor.getColumnIndex(name).takeIf { it >= 0 }?.let { index ->
                        when (cursor.getType(index)) {
                            Cursor.FIELD_TYPE_INTEGER, Cursor.FIELD_TYPE_FLOAT -> cursor.getFloat(index)
                            else -> null
                        }
                    }
                fun long(name: String): Long? =
                    cursor.getColumnIndex(name).takeIf { it >= 0 }?.let {
                        // A present but invalid profile ID is unknown, not personal.
                        if (cursor.getType(it) == Cursor.FIELD_TYPE_INTEGER) cursor.getLong(it) else Long.MIN_VALUE
                    }
                mapRow(::text, ::int, ::float, ::long)?.let(::add)
            }
        }
    }

    private fun parsePreferences(input: InputStream, checkCancelled: () -> Unit): Map<String, String> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(input, null)
        val result = mutableMapOf<String, String>()
        var rootSeen = false
        var rootClosed = false
        while (true) {
            checkCancelled()
            when (parser.nextToken()) {
                XmlPullParser.DOCDECL -> throw LayoutSnapshotException("Invalid Nova preferences")
                XmlPullParser.START_TAG -> {
                    if (parser.depth == 1) {
                        if (rootSeen || parser.name != "map") throw LayoutSnapshotException("Invalid Nova preferences")
                        rootSeen = true
                    } else if (parser.depth == 2 &&
                        parser.name in preferenceTags
                    ) {
                        val name = parser.getAttributeValue(null, "name")
                        if (name != null && name in preferenceNames) {
                            result[name] = parser.getAttributeValue(null, "value") ?: parser.nextText()
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (parser.depth == 1 && parser.name == "map") rootClosed = true
                XmlPullParser.END_DOCUMENT -> {
                    if (!rootSeen || !rootClosed) throw LayoutSnapshotException("Invalid Nova preferences")
                    return result
                }
            }
        }
    }

    private val preferenceTags = setOf("string", "int", "boolean", "float", "long")
    private val preferenceNames = setOf("desktop_grid", "desktop_grid_cols", "desktop_grid_rows", "dock_grid_cols", "dock_pages_count")
}
