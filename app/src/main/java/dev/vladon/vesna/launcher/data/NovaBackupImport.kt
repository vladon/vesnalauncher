package dev.vladon.vesna.launcher.data

import android.database.sqlite.SQLiteDatabase
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
import java.io.File
import java.util.zip.ZipInputStream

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
)

/**
 * Converts a Nova Launcher backup (a `.novabackup` archive with a `nova.db`
 * SQLite database and `nova.xml` preferences) into a Vesna layout snapshot
 * (#284). Imports personal-profile app pins, folders with their members, and
 * the dock order; Nova widgets, deep shortcuts, launcher actions, drawer
 * groups, and work-profile rows are skipped — the snapshot format
 * (ADR-BACKUP-1) does not carry them.
 *
 * Nova's grid can exceed Vesna's 5×6 canvas (Nova goes to 7×7); the grid is
 * clamped to Vesna's bounds; coordinates are clamped and items whose cells are
 * occupied are relocated to free cells or trailing pages.
 */
internal object NovaBackupImport {
    const val DESKTOP_CONTAINER = -100
    const val HOTSEAT_CONTAINER = -101
    private const val FOLDER_ITEM_TYPE = 2
    private const val MAX_FOLDER_MEMBERS = 32
    private val COMPONENT_EXTRA = Regex("component=([^;]+)")
    private val COMPONENT_SUFFIX = Regex("#-?\\d+$")
    private val PROFILE_EXTRA = Regex("(?:l\\.profile|i\\.userid)=(\\d+)")
    private val GRID_STRING = Regex("(\\d+)x(\\d+)")

    /** The `pkg/class` component of a Nova intent URI, or null for non-app rows. */
    internal fun component(intent: String): Pair<String, String>? {
        val raw = COMPONENT_EXTRA.find(intent)?.groupValues?.get(1)?.replace(COMPONENT_SUFFIX, "")
            ?: return null
        val slash = raw.indexOf('/')
        if (slash <= 0) return null
        val pkg = raw.substring(0, slash)
        val activity = raw.substring(slash + 1)
        if (activity.isBlank()) return null
        val cls = when {
            activity.startsWith(".") -> pkg + activity
            !activity.contains('.') -> "$pkg.$activity"
            else -> activity
        }
        if (pkg.isBlank() || cls.isBlank()) return null
        return pkg to cls
    }

    /** True when the intent URI carries a non-zero work-profile user id. */
    internal fun isWorkProfileIntent(intent: String): Boolean =
        PROFILE_EXTRA.findAll(intent).any { match -> match.groupValues[1].any { it != '0' } }

    /**
     * Builds the snapshot from already-read backup data. Pure over its inputs so
     * unit tests can feed synthetic rows without an Android database.
     */
    fun snapshotFrom(
        prefs: Map<String, String>,
        favorites: List<NovaFavoriteRow>,
        screenRanks: Map<Int, Int>,
    ): LayoutSnapshotV1 {
        val columns = (prefs["desktop_grid_cols"]?.toIntOrNull()
            ?: gridString(prefs, rows = false) ?: 5)
            .coerceIn(GridCanvas.MIN_COLUMNS, GridCanvas.MAX_COLUMNS)
        val rows = (prefs["desktop_grid_rows"]?.toIntOrNull()
            ?: gridString(prefs, rows = true) ?: 5)
            .coerceIn(GridCanvas.MIN_ROWS, GridCanvas.MAX_ROWS)

        val folderRows = favorites.filter {
            it.container == DESKTOP_CONTAINER && it.itemType == FOLDER_ITEM_TYPE
        }

        val desktopApps = favorites.asSequence()
            .filter { it.container == DESKTOP_CONTAINER && it.itemType != FOLDER_ITEM_TYPE }
            .filter { it.itemType == 0 }
            .mapNotNull { row -> component(row.intent)?.let { row to it } }
            .filterNot { (row, _) -> isWorkProfileIntent(row.intent) }
            .toList()

        // Dense page positions in Nova's screen order (rank table when present, else id order).
        val pageIds = (folderRows.map { it.screen } + desktopApps.map { it.first.screen })
            .distinct()
            .sortedWith(compareBy({ screenRanks[it] ?: Int.MAX_VALUE }, { it }))
            .ifEmpty { listOf(0) }
            .toMutableList()
        val pagePosition = pageIds.withIndex().associate { (index, id) -> id to index }
        val capacity = columns * rows
        // page -> occupied cells.
        val occupied = HashMap<Int, MutableSet<Int>>()

        fun freeCellOnPage(page: Int): Int? {
            val used = occupied.getOrPut(page) { HashSet() }
            return (0 until capacity).firstOrNull { it !in used }
        }

        /** First free cell for an overflowed item: own page, then later pages, then a new page. */
        fun relocate(page: Int): Pair<Int, Int> {
            freeCellOnPage(page)?.let { return page to it }
            for (later in page + 1 until pageIds.size) {
                freeCellOnPage(later)?.let { return later to it }
            }
            // Every page is full: overflow onto a fresh trailing page (#289 keeps pins renderable).
            pageIds.add(pageIds.size)
            return pageIds.lastIndex to 0
        }

        val folders = ArrayList<FolderSnapshot>()
        val folderIndices = HashMap<Int, Int>()
        for (folder in folderRows) {
            val page = pagePosition.getValue(folder.screen)
            val wanted = folder.cellY.toInt().coerceIn(0, rows - 1) * columns +
                folder.cellX.toInt().coerceIn(0, columns - 1)
            val used = occupied.getOrPut(page) { HashSet() }
            val (cellPage, cell) = if (wanted !in used) page to wanted else relocate(page)
            folderIndices[folder.id] = folders.size
            occupied.getOrPut(cellPage) { HashSet() }.add(cell)
            folders.add(FolderSnapshot(folder.title, cellPage, cell))
        }

        val pins = ArrayList<PinSnapshot>()
        // Members grouped per folder, in Nova's reading order, before the top-level pass.
        val membersByFolder = HashMap<Int, MutableList<Pair<NovaFavoriteRow, Pair<String, String>>>>()
        for (row in favorites) {
            if (row.container !in folderIndices) continue
            if (row.itemType == FOLDER_ITEM_TYPE || row.itemType != 0) continue
            val app = component(row.intent) ?: continue
            if (isWorkProfileIntent(row.intent)) continue
            membersByFolder.getOrPut(row.container) { ArrayList() }.add(row to app)
        }
        for ((folderId, members) in membersByFolder) {
            members.sortedBy { (row, _) -> row.cellY * 16 + row.cellX }
                .take(MAX_FOLDER_MEMBERS)
                .forEachIndexed { position, (row, app) ->
                    pins.add(PinSnapshot(app.first, app.second, 0, position, folderIndices.getValue(folderId), null, null, null))
                }
        }
        for ((row, app) in desktopApps) {
            if (row.container != DESKTOP_CONTAINER) continue
            if (row.itemType == FOLDER_ITEM_TYPE || row.id in folderIndices) continue
            if (row.itemType != 0) continue
            val page = pagePosition.getValue(row.screen)
            val cellX = row.cellX.toInt().coerceIn(0, columns - 1)
            val cellY = row.cellY.toInt().coerceIn(0, rows - 1)
            val wanted = cellY * columns + cellX
            val used = occupied.getOrPut(page) { HashSet() }
            // In-canvas free cells keep their Nova position; everything else — an
            // out-of-canvas coordinate, a half-cell rounding collision — re-places
            // onto the first free cell so every converted pin renders (#289).
            val (cellPage, cell) = if (wanted !in used) page to wanted else relocate(page)
            occupied.getOrPut(cellPage) { HashSet() }.add(cell)
            pins.add(PinSnapshot(app.first, app.second, cellPage, cell, null, null, null, null))
        }

        // Pages that received nothing (their rows were widgets or overflow that
        // landed elsewhere) never reach the layout — no empty trailing pages (#289).
        val usedPages = (folders.map { it.pagePosition } + pins.mapNotNull { it.folderIndex?.let { _ -> null } ?: it.pagePosition })
            .toSortedSet()
        val remap = HashMap<Int, Int>()
        usedPages.forEachIndexed { index, page -> remap[page] = index }
        folders.forEachIndexed { index, folder -> folders[index] = folder.copy(pagePosition = remap.getValue(folder.pagePosition)) }
        pins.forEachIndexed { index, pin ->
            if (pin.folderIndex == null) pins[index] = pin.copy(pagePosition = remap.getValue(pin.pagePosition))
        }
        val densePages = remap.keys.sorted().map { it }
        if (densePages.size > MAX_WORKSPACE_PAGES) {
            throw LayoutSnapshotException("Nova backup needs more than $MAX_WORKSPACE_PAGES workspace pages")
        }

        if (folders.isEmpty() && pins.isEmpty()) {
            throw LayoutSnapshotException("Nova backup has no importable workspace items")
        }

        val dock = favorites.asSequence()
            .filter { it.container == HOTSEAT_CONTAINER }
            .mapNotNull { row -> component(row.intent)?.let { row to it } }
            .filterNot { (row, _) -> isWorkProfileIntent(row.intent) }
            .sortedBy { (row, _) -> row.cellX }
            .map { (_, app) -> DockPinSnapshot(app.first, app.second, null, null, null) }
            .take(DockPages.totalCapacity(DockPages.MAX_CAPACITY))
            .toList()

        return LayoutSnapshotV1(
            columns, rows, seeded = true,
            pages = densePages.indices.toList(),
            dock = dock,
            folders = folders,
            pins = pins,
        )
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
    fun read(bytes: ByteArray, cacheDir: File): LayoutSnapshotV1 {
        val dbBytes = zipEntry(bytes, listOf("nova.db", "backup.db"), ".db")
            ?: throw LayoutSnapshotException("The archive does not contain a Nova database")
        val prefs = zipEntry(bytes, listOf("nova.xml"), ".xml")
            ?.let { parsePreferences(it) } ?: emptyMap()

        val dbFile = File.createTempFile("nova-import", ".db", cacheDir)
        try {
            dbFile.writeBytes(dbBytes)
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val favorites = readTable(db, "SELECT * FROM favorites") { text, int, float ->
                    val id = int("_id") ?: return@readTable null
                    NovaFavoriteRow(
                        id = id,
                        itemType = int("itemType") ?: 0,
                        container = int("container") ?: NovaBackupImport.DESKTOP_CONTAINER,
                        screen = int("screen") ?: 0,
                        cellX = float("cellX") ?: 0f,
                        cellY = float("cellY") ?: 0f,
                        title = text("title").orEmpty(),
                        intent = text("intent").orEmpty(),
                    )
                }
                val screenRanks = if (hasTable(db, "workspaceScreens")) {
                    readTable(db, "SELECT * FROM workspaceScreens") { _, int, _ ->
                        val id = int("_id") ?: return@readTable null
                        val rank = int("screenRank") ?: int("rank") ?: return@readTable null
                        id to rank
                    }.toMap()
                } else {
                    emptyMap()
                }
                return NovaBackupImport.snapshotFrom(prefs, favorites, screenRanks)
            }
        } finally {
            dbFile.delete()
        }
    }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table))
            .use { it.moveToFirst() }

    /** Reads each row through accessor lambdas that look up columns by name. */
    private fun <T> readTable(
        db: SQLiteDatabase,
        sql: String,
        mapRow: (text: (String) -> String?, int: (String) -> Int?, float: (String) -> Float?) -> T?,
    ): List<T> = buildList {
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                fun text(name: String): String? =
                    cursor.getColumnIndex(name).takeIf { it >= 0 }?.let { cursor.getString(it) }
                fun int(name: String): Int? =
                    cursor.getColumnIndex(name).takeIf { it >= 0 }?.let { cursor.getInt(it) }
                fun float(name: String): Float? =
                    cursor.getColumnIndex(name).takeIf { it >= 0 }?.let { cursor.getFloat(it) }
                mapRow(::text, ::int, ::float)?.let(::add)
            }
        }
    }

    /** Finds the first archive entry whose path ends with one of [names] and [suffix]. */
    private fun zipEntry(bytes: ByteArray, names: List<String>, suffix: String): ByteArray? {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                val path = entry.name.substringAfterLast('/')
                if (path.endsWith(suffix) && names.any { path == it || path.endsWith(".$it") }) {
                    return zip.readBytes()
                }
            }
        }
    }

    /** Parses Nova preference XML entries (`<string>`, `<int>`, `<boolean>`) into a map. */
    private fun parsePreferences(bytes: ByteArray): Map<String, String> {
        val xml = bytes.decodeToString()
        val result = mutableMapOf<String, String>()
        for (match in PREFERENCE_TAG.findAll(xml)) {
            val name = match.groupValues[2]
            val value = match.groupValues[3].ifEmpty { match.groupValues[4] }
            result[name] = value
        }
        return result
    }

    private val PREFERENCE_TAG =
        Regex("""<(string|int|boolean|float|long)\b[^>]*\bname="([^"]*)"[^>]*(?:>([^<]*)</|\bvalue="([^"]*)")""")
}
