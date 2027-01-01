package dev.vladon.vesna.launcher.data

import android.util.JsonReader
import android.util.JsonToken
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.ui.LAUNCHER_ACTION_OWNER
import dev.vladon.vesna.launcher.ui.LAUNCHER_ACTION_PREFIX
import dev.vladon.vesna.launcher.ui.validLauncherActionSnapshot
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.folderActionFromJson
import dev.vladon.vesna.launcher.workspace.isValidFolderAction
import dev.vladon.vesna.launcher.workspace.toFolderActionJson
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
import dev.vladon.vesna.launcher.workspace.WorkspacePosition
import dev.vladon.vesna.launcher.workspace.workspaceRectanglesOverlap
import java.io.StringReader
import org.json.JSONArray
import org.json.JSONObject

private const val MAX_RESTORED_ITEMS = 1024
private const val MAX_DRAWER_OVERRIDES = 1024

/** Portable layout; list positions are references, never database IDs. */
internal data class LayoutSnapshot(
    val columns: Int,
    val rows: Int,
    val seeded: Boolean,
    val pages: List<Int>,
    val dock: List<DockSnapshot>,
    val folders: List<FolderSnapshot>,
    val pins: List<PinSnapshot>,
    val subgrid: Boolean = false,
    val dockCapacity: Int? = null,
    val dockPageCount: Int? = null,
    val drawerOverrides: List<DrawerAppOverrideSnapshot>? = null,
) {
    fun packages(): List<String> =
        (dock.filterIsInstance<DockPinSnapshot>().map { it.packageName } +
            pins.map { it.packageName } +
            folders.flatMap { folder ->
                listOf(folder.swipeUpAction, folder.swipeDownAction, folder.tapAction)
                    .filterIsInstance<FolderAction.App>()
                    .map { it.key.packageName }
            }).distinct()

    fun toJson(): String {
        validateCollisions()
        val json = JSONObject().apply {
        val hasDockGeometry = dockCapacity != null && dockPageCount != null
        val hasSwipeTargets = dock.any { it is DockPinSnapshot && it.swipeTarget != null } || pins.any { it.swipeTarget != null }
        val hasDownTargets = dock.any { it is DockPinSnapshot && it.swipeDownTarget != null } || pins.any { it.swipeDownTarget != null }
        val hasLegacy = dock.any { it is DockPinSnapshot && it.legacyId != null } || pins.any { it.legacyId != null }
        val hasFolderActions = folders.any { it.swipeToOpen || it.swipeUpAction != FolderAction.None || it.swipeDownAction != FolderAction.None || it.tapAction != FolderAction.FirstItem }
        val hasIcons = dock.any { it is DockPinSnapshot && it.iconOverride != null } || pins.any { it.iconOverride != null }
        val hasSnapshotPage = folders.any { folder ->
            listOf(folder.swipeUpAction, folder.swipeDownAction, folder.tapAction).any { it is FolderAction.SnapshotPage }
        }
        put("version", if (drawerOverrides != null) 11 else if (hasSnapshotPage) 10 else if (hasIcons) 9 else if (hasFolderActions) 8 else if (hasDownTargets) 7 else if (hasLegacy) 6 else if (hasSwipeTargets) 5 else if (hasDockGeometry) 4 else 3)
        if (hasDockGeometry) {
            put("dockCapacity", dockCapacity)
            put("dockPageCount", dockPageCount)
        }
        put("columns", columns)
        put("rows", rows)
        put("subgrid", subgrid)
        put("seeded", seeded)
        put("pages", JSONArray(pages))
        put("dock", JSONArray().apply {
            dock.forEach { entry ->
                val json = when (entry) {
                    is DockPinSnapshot -> appJson(entry.packageName, entry.className, entry.shortcutId, entry.customLabel, entry.shortcutLabel, entry.swipeTarget, entry.legacyId, entry.swipeDownTarget).put("type", "app").putOpt("icon", entry.iconOverride?.let(::JSONObject))
                    is DockFolderSnapshot -> JSONObject().put("type", "folder").put("folder", entry.folderIndex)
                }
                if (hasDockGeometry) {
                    val slot = entry.slot ?: throw LayoutSnapshotException("Dock entry missing slot")
                    json.put("page", slot / DockPages.MAX_CAPACITY).put("column", slot % DockPages.MAX_CAPACITY)
                }
                put(json)
            }
        })
        put("folders", JSONArray().apply {
            folders.forEach {
                val json = JSONObject().put("title", it.title).put("page", it.pagePosition).put("cell", it.cell).putOpt("x", it.exactX).putOpt("y", it.exactY)
                if (hasFolderActions) {
                    json.put("swipeToOpen", it.swipeToOpen)
                        .putOpt("swipeUpAction", it.swipeUpAction.toFolderActionJson())
                        .putOpt("swipeDownAction", it.swipeDownAction.toFolderActionJson())
                        .putOpt("tapAction", it.tapAction.toFolderActionJson(includeNone = true))
                }
                put(json)
            }
        })
        put("pins", JSONArray().apply {
            pins.forEach {
                put(appJson(it.packageName, it.className, it.shortcutId, it.customLabel, it.shortcutLabel, it.swipeTarget, it.legacyId, it.swipeDownTarget)
                    .putOpt("icon", it.iconOverride?.let(::JSONObject))
                    .put("page", it.pagePosition).put("cell", it.cell).putOpt("folder", it.folderIndex).putOpt("x", it.exactX).putOpt("y", it.exactY))
            }
        })
        drawerOverrides?.let { overrides ->
            put("drawerOverrides", JSONArray().apply {
                overrides.forEach { entry ->
                    put(JSONObject().put("package", entry.packageName).put("class", entry.className)
                        .putOpt("customLabel", entry.customLabel).putOpt("icon", entry.iconOverride?.let(::JSONObject)))
                }
            })
        }
        }.toString()
        requireSnapshotSize(json)
        return json
    }

    /** Validate both decoded and programmatically constructed snapshots before any restore. */
    fun validateCollisions() {
        if (dock.size.toLong() + folders.size + pins.size > MAX_RESTORED_ITEMS)
            throw LayoutSnapshotException("Too many restored items")
        if (columns !in GridCanvas.MIN_COLUMNS..GridCanvas.MAX_COLUMNS || rows !in GridCanvas.MIN_ROWS..GridCanvas.MAX_ROWS)
            throw LayoutSnapshotException("Grid ${columns}x${rows} is out of range")
        if (pages.isEmpty() || pages.size > MAX_WORKSPACE_PAGES || pages.any { it < 0 } || pages.distinct().size != pages.size)
            throw LayoutSnapshotException("Invalid page ranks")
        if (dock.size > DockPages.totalCapacity(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES))
            throw LayoutSnapshotException("Dock exceeds hard capacity")
        if ((dockCapacity == null) != (dockPageCount == null))
            throw LayoutSnapshotException("Incomplete dock geometry")
        if (dockCapacity != null && dockPageCount != null &&
            (dockCapacity !in DockPages.MIN_CAPACITY..DockPages.MAX_CAPACITY || dockPageCount !in 1..DockPages.MAX_PAGES))
            throw LayoutSnapshotException("Invalid dock geometry")
        var iconChars = 0L
        fun validateIcon(icon: String?, legacyId: String?) {
            if (icon == null) return
            if (legacyId != null || parsePinIconOverride(icon) == null)
                throw LayoutSnapshotException("Invalid icon override")
            iconChars += icon.length
            if (iconChars > PIN_ICON_MAX_TOTAL_CHARS)
                throw LayoutSnapshotException("Icon overrides exceed the size limit")
        }
        drawerOverrides?.let { overrides ->
            if (overrides.size > MAX_DRAWER_OVERRIDES) throw LayoutSnapshotException("Too many drawer overrides")
            val seen = HashSet<Pair<String, String>>()
            var drawerIconChars = 0L
            overrides.forEach { entry ->
                if (entry.packageName.isBlank() || entry.packageName.length > 255 || entry.packageName.any { it == '/' || Character.isISOControl(it) } ||
                    entry.className.startsWith(LAUNCHER_ACTION_PREFIX) ||
                    entry.className.isBlank() || entry.className.length > 255 || entry.className.any { it == '/' || Character.isISOControl(it) } ||
                    (entry.customLabel != null && (entry.customLabel.length > DRAWER_LABEL_MAX_CHARS || entry.customLabel.isBlank())) ||
                    !seen.add(entry.packageName to entry.className))
                    throw LayoutSnapshotException("Invalid drawer override")
                entry.iconOverride?.let { icon ->
                    if (parsePinIconOverride(icon) == null) throw LayoutSnapshotException("Invalid drawer icon override")
                    drawerIconChars += icon.length
                    if (drawerIconChars > PIN_ICON_MAX_TOTAL_CHARS)
                        throw LayoutSnapshotException("Drawer icon overrides exceed the size limit")
                }
            }
        }
        val legacyIds = HashSet<String>()
        fun validateLegacy(shortcutId: String?, label: String?, legacyId: String?) {
            if (legacyId != null) {
                val canonical = try {
                    java.util.UUID.fromString(legacyId).toString() == legacyId
                } catch (_: IllegalArgumentException) {
                    false
                }
                if (shortcutId != null || label != null || !canonical || !legacyIds.add(legacyId))
                    throw LayoutSnapshotException("Invalid legacy shortcut")
            }
        }
        fun validatePin(
            pkg: String,
            cls: String,
            shortcutId: String?,
            shortcutLabel: String?,
            legacyId: String?,
        ) {
            requireApp(pkg, cls)
            validateLegacy(shortcutId, shortcutLabel, legacyId)
            if (cls.startsWith(LAUNCHER_ACTION_PREFIX) &&
                (pkg != LAUNCHER_ACTION_OWNER || shortcutId != null || shortcutLabel != null || legacyId != null ||
                    !cls.validLauncherActionSnapshot(pages.indices))
            ) throw LayoutSnapshotException("Invalid launcher action pin")
        }
        fun validateSwipe(target: AppKey?) {
            if (target != null) {
                requireApp(target.packageName, target.className)
                if (target.userSerial != 0L || target.shortcutId != null || target.legacyId != null ||
                    target.className.startsWith(LAUNCHER_ACTION_PREFIX))
                    throw LayoutSnapshotException("Invalid swipe target")
            }
        }
        val dockSlots = HashSet<Int>()
        val dockFolders = HashSet<Int>()
        dock.forEach {
            val slot = it.slot
            if (dockCapacity == null) {
                if (slot != null) throw LayoutSnapshotException("Dock slot without geometry")
            } else if (slot == null || slot !in 0 until DockPages.MAX_PAGES * DockPages.MAX_CAPACITY || !dockSlots.add(slot)) {
                throw LayoutSnapshotException("Invalid or duplicate dock slot")
            }
            when (it) {
                is DockPinSnapshot -> {
                    validatePin(it.packageName, it.className, it.shortcutId, it.shortcutLabel, it.legacyId)
                    validateIcon(it.iconOverride, it.legacyId)
                    if (it.legacyId != null && (it.customLabel != null || it.swipeTarget != null || it.swipeDownTarget != null))
                        throw LayoutSnapshotException("Invalid legacy shortcut")
                    validateSwipe(it.swipeTarget)
                    validateSwipe(it.swipeDownTarget)
                }
                is DockFolderSnapshot -> if (it.folderIndex !in folders.indices || !dockFolders.add(it.folderIndex))
                    throw LayoutSnapshotException("Invalid or duplicate dock folder reference")
            }
        }
        val canvas = GridCanvas(columns, rows)
        val occupied = Array(pages.size) { mutableListOf<WorkspacePosition>() }
        fun place(page: Int, cell: Int, x: Float?, y: Float?): Boolean {
            if (page !in pages.indices) return false
            val position = canvas.position(cell, x, y) ?: return false
            if (occupied[page].any { workspaceRectanglesOverlap(it.x, it.y, 1f, 1f, position.x, position.y, 1f, 1f) }) return false
            occupied[page].add(position)
            return true
        }
        val members = HashSet<Pair<Int, Int>>()
        folders.forEachIndexed { index, folder ->
            listOf(folder.swipeUpAction, folder.swipeDownAction, folder.tapAction).forEach { action ->
                if (!action.isValidFolderAction() || (action is FolderAction.App && (action.key.userSerial != 0L || action.key.className.startsWith(LAUNCHER_ACTION_PREFIX))) ||
                    action is FolderAction.JumpToPage || (action is FolderAction.SnapshotPage && action.position !in pages.indices))
                    throw LayoutSnapshotException("Invalid folder action")
            }
            if (folder.swipeUpAction == FolderAction.FirstItem || folder.swipeDownAction == FolderAction.FirstItem)
                throw LayoutSnapshotException("Invalid folder action")
            if (index in dockFolders) {
                if (folder.pagePosition != -1 || folder.cell != -1 || folder.exactX != null || folder.exactY != null) throw LayoutSnapshotException("Dock folder has workspace coordinates")
            } else {
                if (!place(folder.pagePosition, folder.cell, folder.exactX, folder.exactY))
                    throw LayoutSnapshotException("Invalid or overlapping workspace folder")
            }
        }
        pins.forEach { pin ->
            validatePin(pin.packageName, pin.className, pin.shortcutId, pin.shortcutLabel, pin.legacyId)
            validateIcon(pin.iconOverride, pin.legacyId)
            if (pin.legacyId != null && (pin.customLabel != null || pin.swipeTarget != null || pin.swipeDownTarget != null))
                throw LayoutSnapshotException("Invalid legacy shortcut")
            validateSwipe(pin.swipeTarget)
            validateSwipe(pin.swipeDownTarget)
            if (pin.pagePosition !in pages.indices) throw LayoutSnapshotException("Invalid pin page")
            if (pin.folderIndex != null) {
                if (pin.folderIndex !in folders.indices || pin.cell < 0 || pin.exactX != null || pin.exactY != null || !members.add(pin.folderIndex to pin.cell))
                    throw LayoutSnapshotException("Invalid or overlapping folder member")
            } else if (!place(pin.pagePosition, pin.cell, pin.exactX, pin.exactY)) {
                throw LayoutSnapshotException("Invalid or overlapping workspace pin")
            }
        }
    }

    companion object {
        private fun appJson(pkg: String, cls: String, shortcut: String?, label: String?, shortcutLabel: String?, swipeTarget: AppKey?, legacyId: String?, downTarget: AppKey?) =
            JSONObject().put("package", pkg).put("class", cls).putOpt("shortcutId", shortcut)
                .putOpt("customLabel", label).putOpt("shortcutLabel", shortcutLabel)
                .putOpt("swipeApp", swipeTarget?.let { JSONObject().put("package", it.packageName).put("class", it.className) })
                .putOpt("swipeDownApp", downTarget?.let { JSONObject().put("package", it.packageName).put("class", it.className) })
                .putOpt("legacyId", legacyId)

        private fun requireApp(pkg: String, cls: String) {
            if (pkg.isBlank() || cls.isBlank()) throw LayoutSnapshotException("App missing package or class")
        }

        private fun requireSnapshotSize(text: String) {
            if (text.length > LAYOUT_MAX_JSON_BYTES ||
                (text.length > LAYOUT_MAX_JSON_BYTES / 3 && text.toByteArray(Charsets.UTF_8).size > LAYOUT_MAX_JSON_BYTES))
                throw LayoutSnapshotException("Layout snapshot exceeds size limit")
        }

        private fun rejectDuplicateV11Fields(text: String) {
            JsonReader(StringReader(text)).use { reader ->
                reader.isLenient = false
                fun inspectValue(depth: Int) {
                    if (depth > 64) throw LayoutSnapshotException("Snapshot nesting exceeds depth limit")
                    when (reader.peek()) {
                        JsonToken.BEGIN_OBJECT -> {
                            reader.beginObject()
                            val names = HashSet<String>()
                            while (reader.hasNext()) {
                                if (!names.add(reader.nextName())) throw LayoutSnapshotException("Duplicate property name")
                                inspectValue(depth + 1)
                            }
                            reader.endObject()
                        }
                        JsonToken.BEGIN_ARRAY -> {
                            reader.beginArray()
                            while (reader.hasNext()) inspectValue(depth + 1)
                            reader.endArray()
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.beginObject()
                val names = HashSet<String>()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    if (!names.add(name)) throw LayoutSnapshotException("Duplicate property name")
                    if (name == "drawerOverrides") inspectValue(1) else reader.skipValue()
                }
                reader.endObject()
                if (reader.peek() != JsonToken.END_DOCUMENT) throw LayoutSnapshotException("Trailing snapshot content")
            }
        }

        fun fromJson(text: String): LayoutSnapshot {
            try {
                requireSnapshotSize(text)
                val root = JSONObject(text)
                val dockJson = root.getJSONArray("dock")
                val foldersJson = root.getJSONArray("folders")
                val pinsJson = root.getJSONArray("pins")
                if (dockJson.length().toLong() + foldersJson.length() + pinsJson.length() > MAX_RESTORED_ITEMS)
                    throw LayoutSnapshotException("Too many restored items")
                val version = root.strictInt("version")
                if (version !in 1..11) throw LayoutSnapshotException("Unsupported snapshot version $version")
                if (version == 11) rejectDuplicateV11Fields(text)
                if (version < 11 && root.has("drawerOverrides"))
                    throw LayoutSnapshotException("Drawer overrides require snapshot version 11")
                val drawerOverrides = if (version == 11) {
                    val array = root.opt("drawerOverrides") as? JSONArray
                        ?: throw LayoutSnapshotException("Invalid drawer overrides")
                    if (array.length() > MAX_DRAWER_OVERRIDES) throw LayoutSnapshotException("Too many drawer overrides")
                    List(array.length()) { index ->
                        val entry = array.opt(index) as? JSONObject
                            ?: throw LayoutSnapshotException("Invalid drawer override")
                        val keys = entry.keys()
                        while (keys.hasNext()) {
                            when (keys.next()) {
                                "package", "class", "customLabel", "icon" -> Unit
                                else -> throw LayoutSnapshotException("Invalid drawer override field")
                            }
                        }
                        val packageName = entry.opt("package") as? String
                            ?: throw LayoutSnapshotException("Invalid drawer override package")
                        val className = entry.opt("class") as? String
                            ?: throw LayoutSnapshotException("Invalid drawer override class")
                        val customLabel = if (entry.has("customLabel") && !entry.isNull("customLabel")) {
                            entry.opt("customLabel") as? String
                                ?: throw LayoutSnapshotException("Invalid drawer override label")
                        } else null
                        DrawerAppOverrideSnapshot(packageName, className, customLabel, entry.optionalIcon())
                    }
                } else null
                if (version < 3 && root.has("subgrid") && !root.isNull("subgrid"))
                    throw LayoutSnapshotException("Subgrid requires snapshot version 3")
                if (version < 4 && listOf("dockCapacity", "dockPageCount").any { root.has(it) && !root.isNull(it) })
                    throw LayoutSnapshotException("Dock geometry requires snapshot version 4")
                val hasDockGeometry = version == 4 || (version >= 5 && (root.has("dockCapacity") || root.has("dockPageCount")))
                val dockCapacity = if (hasDockGeometry) root.strictInt("dockCapacity") else null
                val dockPageCount = if (hasDockGeometry) root.strictInt("dockPageCount") else null
                val pagesJson = root.getJSONArray("pages")
                val pages = List(pagesJson.length()) { index ->
                    when (val value = pagesJson.opt(index)) {
                        is Int -> value
                        is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt()
                            else throw LayoutSnapshotException("Invalid page rank")
                        else -> throw LayoutSnapshotException("Invalid page rank")
                    }
                }
                val dock = List(dockJson.length()) { index ->
                    val entry = dockJson.getJSONObject(index)
                    if (version < 2 && entry.has("type") && !entry.isNull("type"))
                        throw LayoutSnapshotException("Dock type requires snapshot version 2")
                    if (version < 4 && listOf("page", "column").any { entry.has(it) && !entry.isNull(it) })
                        throw LayoutSnapshotException("Dock position requires snapshot version 4")
                    entry.validatePinFields()
                    if (version < 5 && entry.has("swipeApp") && !entry.isNull("swipeApp"))
                        throw LayoutSnapshotException("Swipe target requires snapshot version 5")
                    if (version < 6 && entry.has("legacyId") && !entry.isNull("legacyId"))
                        throw LayoutSnapshotException("Legacy ID requires snapshot version 6")
                    if (version < 9 && entry.has("icon"))
                        throw LayoutSnapshotException("Icon override requires snapshot version 9")
                    if (version < 7 && entry.has("swipeDownApp"))
                        throw LayoutSnapshotException("Swipe down requires snapshot version 7")
                    val slot = if (hasDockGeometry) {
                        val page = entry.strictInt("page")
                        val column = entry.strictInt("column")
                        if (page !in 0 until DockPages.MAX_PAGES || column !in 0 until DockPages.MAX_CAPACITY)
                            throw LayoutSnapshotException("Invalid dock position")
                        page * DockPages.MAX_CAPACITY + column
                    } else null
                    when (if (version == 1) "app" else entry.getString("type")) {
                        "app" -> DockPinSnapshot(entry.strictString("package"), entry.strictString("class"), entry.optional("shortcutId"), entry.optional("customLabel"), entry.optional("shortcutLabel"), slot, entry.optionalSwipeApp(),
                            if (version >= 6) entry.optional("legacyId") else null, if (version >= 7) entry.optionalSwipeApp("swipeDownApp") else null, entry.optionalIcon())
                        "folder" -> DockFolderSnapshot(entry.strictInt("folder"), slot)
                        else -> throw LayoutSnapshotException("Unknown dock entry type")
                    }
                }
                val folders = List(foldersJson.length()) { index ->
                    val entry = foldersJson.getJSONObject(index)
                    if (version < 3 && listOf("x", "y").any { entry.has(it) && !entry.isNull(it) })
                        throw LayoutSnapshotException("Exact coordinates require snapshot version 3")
                    if (version < 8 && listOf("swipeToOpen", "swipeUpAction", "swipeDownAction", "tapAction").any { entry.has(it) })
                        throw LayoutSnapshotException("Folder actions require snapshot version 8")
                    val swipeToOpen = if (version >= 8 && entry.has("swipeToOpen")) {
                        entry.opt("swipeToOpen") as? Boolean ?: throw LayoutSnapshotException("Invalid swipeToOpen")
                    } else false
                    fun folderAction(key: String, default: FolderAction = FolderAction.None): FolderAction {
                        if (version < 8 || !entry.has(key)) return default
                        val json = entry.opt(key) as? JSONObject ?: throw LayoutSnapshotException("Invalid folder action")
                        val action = folderActionFromJson(json) ?: throw LayoutSnapshotException("Invalid folder action")
                        if (action is FolderAction.JumpToPage || (action is FolderAction.SnapshotPage && version < 10))
                            throw LayoutSnapshotException("Invalid folder action")
                        return action
                    }
                    FolderSnapshot(entry.optString("title"), entry.strictInt("page"), entry.strictInt("cell"),
                        if (version >= 3) entry.optionalFloat("x") else null, if (version >= 3) entry.optionalFloat("y") else null,
                        swipeToOpen = swipeToOpen, swipeUpAction = folderAction("swipeUpAction"), swipeDownAction = folderAction("swipeDownAction"),
                        tapAction = folderAction("tapAction", FolderAction.FirstItem))
                }
                val pins = List(pinsJson.length()) { index ->
                    val entry = pinsJson.getJSONObject(index)
                    if (version < 3 && listOf("x", "y").any { entry.has(it) && !entry.isNull(it) })
                        throw LayoutSnapshotException("Exact coordinates require snapshot version 3")
                    entry.validatePinFields()
                    if (version < 5 && entry.has("swipeApp") && !entry.isNull("swipeApp"))
                        throw LayoutSnapshotException("Swipe target requires snapshot version 5")
                    if (version < 6 && entry.has("legacyId") && !entry.isNull("legacyId"))
                        throw LayoutSnapshotException("Legacy ID requires snapshot version 6")
                    if (version < 9 && entry.has("icon"))
                        throw LayoutSnapshotException("Icon override requires snapshot version 9")
                    if (version < 7 && entry.has("swipeDownApp"))
                        throw LayoutSnapshotException("Swipe down requires snapshot version 7")
                    PinSnapshot(entry.strictString("package"), entry.strictString("class"), entry.strictInt("page"), entry.strictInt("cell"),
                        if (entry.has("folder")) entry.strictInt("folder") else null,
                        entry.optional("shortcutId"), entry.optional("customLabel"), entry.optional("shortcutLabel"),
                        if (version >= 3) entry.optionalFloat("x") else null, if (version >= 3) entry.optionalFloat("y") else null, entry.optionalSwipeApp(),
                        if (version >= 6) entry.optional("legacyId") else null, if (version >= 7) entry.optionalSwipeApp("swipeDownApp") else null, entry.optionalIcon())
                }
                return LayoutSnapshot(root.strictInt("columns"), root.strictInt("rows"), root.optBoolean("seeded", false), pages, dock, folders, pins,
                    subgrid = if (version >= 3 && root.has("subgrid")) root.getBoolean("subgrid") else false,
                    dockCapacity = dockCapacity, dockPageCount = dockPageCount, drawerOverrides = drawerOverrides)
                    .also { it.validateCollisions() }
            } catch (error: LayoutSnapshotException) {
                throw error
            } catch (error: Exception) {
                throw LayoutSnapshotException("Invalid layout snapshot", error)
            }
        }

        private fun JSONObject.validatePinFields() {
            if (optString("class").startsWith(LAUNCHER_ACTION_PREFIX)) {
                val fields = keys()
                while (fields.hasNext()) {
                    when (fields.next()) {
                        "package", "class", "type", "page", "column", "cell", "folder", "x", "y",
                        "customLabel", "icon", "swipeApp", "swipeDownApp" -> Unit
                        else -> throw LayoutSnapshotException("Invalid launcher action pin field")
                    }
                }
                return
            }
            if (listOf("legacyIntentUri", "legacyIcon", "legacyInstallTime", "configuredToken").any { has(it) })
                throw LayoutSnapshotException("Forbidden legacy field")
        }

        private fun JSONObject.strictInt(key: String): Int {
            val value = opt(key)
            return when (value) {
                is Int -> value
                is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt()
                    else throw LayoutSnapshotException("Invalid integer for $key")
                else -> throw LayoutSnapshotException("Invalid integer for $key")
            }
        }

        private fun JSONObject.optionalIcon(): String? {
            if (!has("icon")) return null
            return (opt("icon") as? JSONObject)?.toString() ?: throw LayoutSnapshotException("Invalid icon override")
        }

        private fun JSONObject.optionalSwipeApp(key: String = "swipeApp"): AppKey? {
            if (!has(key)) return null
            val target = opt(key) as? JSONObject
                ?: throw LayoutSnapshotException("Invalid swipe target")
            if (target.length() != 2 || !target.has("package") || !target.has("class"))
                throw LayoutSnapshotException("Invalid swipe target")
            val packageName = target.opt("package") as? String
                ?: throw LayoutSnapshotException("Invalid swipe target")
            val className = target.opt("class") as? String
                ?: throw LayoutSnapshotException("Invalid swipe target")
            return AppKey(packageName, className)
        }

        private fun JSONObject.strictString(key: String): String =
            opt(key) as? String ?: throw LayoutSnapshotException("Invalid string for $key")

        private fun JSONObject.optional(key: String): String? =
            if (has(key) && !isNull(key)) strictString(key) else null

        private fun JSONObject.optionalFloat(key: String): Float? =
            if (has(key) && !isNull(key))
                (opt(key) as? Number)?.toFloat() ?: throw LayoutSnapshotException("Invalid number for $key")
            else null
    }
}

internal data class DrawerAppOverrideSnapshot(val packageName: String, val className: String, val customLabel: String?, val iconOverride: String?)

internal sealed interface DockSnapshot { val slot: Int? }
internal data class DockPinSnapshot(val packageName: String, val className: String, val shortcutId: String?, val customLabel: String?, val shortcutLabel: String?, override val slot: Int? = null, val swipeTarget: AppKey? = null, val legacyId: String? = null, val swipeDownTarget: AppKey? = null, val iconOverride: String? = null) : DockSnapshot
/** A dock folder's physical position belongs to this entry, rather than its list index. */
internal data class DockFolderSnapshot(val folderIndex: Int, override val slot: Int? = null) : DockSnapshot
/** Dock folders use -1 for both coordinates; physical position belongs to the dock entry. */
internal data class FolderSnapshot(val title: String, val pagePosition: Int, val cell: Int, val exactX: Float? = null, val exactY: Float? = null, val swipeToOpen: Boolean = false, val swipeUpAction: FolderAction = FolderAction.None, val swipeDownAction: FolderAction = FolderAction.None, val tapAction: FolderAction = FolderAction.FirstItem)
internal data class PinSnapshot(val packageName: String, val className: String, val pagePosition: Int, val cell: Int, val folderIndex: Int?, val shortcutId: String?, val customLabel: String?, val shortcutLabel: String?, val exactX: Float? = null, val exactY: Float? = null, val swipeTarget: AppKey? = null, val legacyId: String? = null, val swipeDownTarget: AppKey? = null, val iconOverride: String? = null)
internal class LayoutSnapshotException(message: String, cause: Throwable? = null) : Exception(message, cause)
