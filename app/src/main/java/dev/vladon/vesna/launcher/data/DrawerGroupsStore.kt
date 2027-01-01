package dev.vladon.vesna.launcher.data

import android.content.Context
import androidx.core.util.AtomicFile
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import dev.vladon.vesna.launcher.apps.AppKey
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.lang.ref.WeakReference
import java.nio.charset.CodingErrorAction
import java.util.WeakHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class DrawerGroupIncompleteException : IOException("Drawer group discovery is incomplete")

/** Device-local group membership; all instances for the same file share serialized updates. */
internal class DrawerGroupsStore(file: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "drawer_groups.json"))

    private val shared = sharedFile(file)
    val state: StateFlow<DrawerGroups> = shared.state.asStateFlow()

    internal suspend fun <T> withDiscoveryLock(block: suspend () -> T): T =
        shared.discoveryMutex.withLock { block() }

    /** The transformation sees the latest complete snapshot and must not call update recursively. */
    fun update(transform: (DrawerGroups) -> DrawerGroups): DrawerGroups = synchronized(shared) {
        check(!shared.updating) { "Recursive drawer group update" }
        shared.updating = true
        try {
            val current = shared.state.value
            val candidate = transform(current)
            if (candidate == current) return@synchronized current
            val next = candidate.frozen().also { it.validate() }
            val actual = shared.readBytes()
            if (!sameBytes(shared.persistedBytes, actual)) {
                throw IOException("Drawer groups file changed outside this store")
            }
            val bytes = encode(next)
            shared.writeBytes(bytes)
            shared.persistedBytes = bytes
            shared.updating = false
            shared.state.value = next
            next
        } finally {
            shared.updating = false
        }
    }

    fun addTab(tab: DrawerTab, index: Int? = null): DrawerGroups =
        update { it.addingTab(tab, index ?: it.orderedTabIds.size) }

    fun removeTab(tabId: String): DrawerGroups = update { it.removingTab(tabId) }

    fun reorderTabs(ids: List<String>): DrawerGroups = update { it.reorderingTabs(ids) }

    /** Atomically moves a tab one position; direction must be -1 or 1. */
    fun moveTab(tabId: String, direction: Int): DrawerGroups {
        require(direction == -1 || direction == 1)
        return update { current ->
            val order = current.orderedTabIds
            val index = order.indexOf(tabId)
            val destination = index + direction
            if (index < 0 || destination !in order.indices) {
                current
            } else {
                val reordered = order.toMutableList()
                val temporary = reordered[index]
                reordered[index] = reordered[destination]
                reordered[destination] = temporary
                current.reorderingTabs(reordered)
            }
        }
    }

    fun setSmartFoldersEnabled(enabled: Boolean): DrawerGroups = update { it.withSmartFoldersEnabled(enabled) }

    fun addFolder(folder: DrawerFolder): DrawerGroups = update { it.addingFolder(folder) }

    fun removeFolder(folderId: String): DrawerGroups = update { it.removingFolder(folderId) }

    fun rememberProfileSerials(serials: Set<Long>, workProfileSerials: Set<Long> = emptySet()): DrawerGroups = update { current ->
        require(serials.all { it >= 0 } && serials.containsAll(workProfileSerials))
        current.copy(
            knownProfileSerials = (current.knownProfileSerials + serials.sorted()).distinct(),
            knownWorkProfileSerials = (current.knownWorkProfileSerials + workProfileSerials.sorted()).distinct(),
        )
    }

    fun recordAutoDiscovery(discovery: DrawerGroupDiscovery): DrawerGroups = update { current ->
        if (!discovery.complete || !discovery.profileSerials.containsAll(current.requiredProfileSerials())) {
            current
        } else {
            current.withAutoDiscovery(discovery)
        }
    }

    fun convertWithDiscovery(
        folderId: String,
        discovery: DrawerGroupDiscovery,
        title: String? = null,
    ): DrawerGroups = update { current ->
        if (!discovery.complete || !discovery.profileSerials.containsAll(current.requiredProfileSerials())) {
            throw DrawerGroupIncompleteException()
        }
        val updated = current.withAutoDiscovery(discovery)
        updated.convertingFolderToTab(folderId, updated.cachedAutoMembers(), title)
    }

    private class SharedFile(val path: File) {
        val discoveryMutex = Mutex()
        // The AndroidX implementation keeps modern atomic-write behavior on API 26 too.
        private val file = AtomicFile(path)
        var persistedBytes: ByteArray? = readBytes()
        val state = MutableStateFlow((persistedBytes?.let(::decode) ?: DrawerGroups()).frozen().also { it.validate() })
        var updating = false

        fun readBytes(): ByteArray? = try {
            file.openRead().use { it.readBytes() }
        } catch (error: FileNotFoundException) {
            if (!path.exists() && !File(path.path + ".bak").exists()) null else throw error
        }

        fun writeBytes(bytes: ByteArray) {
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                stream.fd.sync()
                file.finishWrite(stream)
            } catch (error: Exception) {
                try {
                    file.failWrite(stream)
                } catch (rollback: Exception) {
                    error.addSuppressed(rollback)
                }
                throw error
            }
            if (!sameBytes(bytes, readBytes())) throw IOException("Drawer groups write did not commit")
        }
    }

    companion object {
        private val files = WeakHashMap<File, WeakReference<SharedFile>>()

        private fun sharedFile(file: File): SharedFile = synchronized(files) {
            val path = file.canonicalFile
            files[path]?.get() ?: SharedFile(path).also { files[path] = WeakReference(it) }
        }

        private fun sameBytes(a: ByteArray?, b: ByteArray?): Boolean =
            if (a == null || b == null) a == null && b == null else a.contentEquals(b)
    }
}

private fun encode(groups: DrawerGroups): ByteArray {
    val bytes = ByteArrayOutputStream()
    JsonWriter(OutputStreamWriter(bytes, Charsets.UTF_8)).use { writer ->
        writer.beginObject()
        writer.name("version").value(11L)
        writer.name("smartFoldersEnabled").value(groups.smartFoldersEnabled)
        writer.name("appsTabTitle").value(groups.appsTabTitle)
        writer.name("appsTabColor").value(groups.appsTabColor?.toLong())
        writer.name("mainTabOverrides").beginArray()
        for ((key, visible) in groups.mainTabOverrides) {
            writer.beginObject()
            writer.name("key"); writer.appKey(key)
            writer.name("visible").value(visible)
            writer.endObject()
        }
        writer.endArray()
        writer.name("tabs").beginArray()
        for (tab in groups.tabs) {
            writer.beginObject()
            writer.name("id").value(tab.id)
            writer.name("title").value(tab.title)
            writer.name("keepAppsInMain").value(tab.keepAppsInMain)
            writer.name("color").value(tab.color?.toLong())
            writer.name("apps"); writer.appKeys(tab.apps)
            writer.name("folderIds").beginArray()
            tab.folderIds.forEach { writer.value(it) }
            writer.endArray()
            writer.endObject()
        }
        writer.endArray()
        writer.name("orderedTabIds").beginArray()
        groups.orderedTabIds.forEach { writer.value(it) }
        writer.endArray()
        writer.name("folders").beginArray()
        for (folder in groups.folders) {
            writer.beginObject()
            writer.name("id").value(folder.id)
            writer.name("title").value(folder.title)
            writer.name("enabled").value(folder.enabled)
            writer.name("keepAppsInMain").value(folder.keepAppsInMain)
            writer.name("color").value(folder.color?.toLong())
            writer.name("smartCategory").value(folder.smartCategory?.name)
            writer.name("includedApps"); writer.appKeys(folder.includedApps)
            writer.name("excludedApps"); writer.appKeys(folder.excludedApps)
            writer.name("memberOrder"); writer.appKeys(folder.memberOrder)
            writer.name("folderIds").beginArray()
            folder.folderIds.forEach { writer.value(it) }
            writer.endArray()
            writer.endObject()
        }
        writer.endArray()
        writer.name("autoMembers").beginArray()
        for (category in DrawerSmartCategory.entries) {
            val apps = groups.autoMembers[category] ?: continue
            writer.beginObject()
            writer.name("category").value(category.name)
            writer.name("apps"); writer.appKeys(apps)
            writer.endObject()
        }
        writer.endArray()
        writer.name("knownProfileSerials").beginArray()
        groups.knownProfileSerials.forEach { writer.value(it) }
        writer.endArray()
        writer.name("knownWorkProfileSerials").beginArray()
        groups.knownWorkProfileSerials.forEach { writer.value(it) }
        writer.endArray()
        writer.endObject()
    }
    return bytes.toByteArray()
}

private fun JsonWriter.appKeys(keys: List<AppKey>) {
    beginArray()
    keys.forEach { appKey(it) }
    endArray()
}

private fun JsonWriter.appKey(key: AppKey) {
    beginObject()
    name("packageName").value(key.packageName)
    name("className").value(key.className)
    name("userSerial").value(key.userSerial)
    name("shortcutId").value(key.shortcutId)
    endObject()
}

private fun decode(bytes: ByteArray): DrawerGroups = try {
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    JsonReader(InputStreamReader(ByteArrayInputStream(bytes), decoder)).use { reader ->
        reader.isLenient = false
        var version: Long? = null
        var smartFoldersEnabled: Boolean? = null
        var appsTabTitle: String? = null
        var appsTabColor: Int? = null
        var mainTabOverrides: Map<AppKey, Boolean>? = null
        var tabs: List<Pair<DrawerTab, Set<String>>>? = null
        var orderedTabIds: List<String>? = null
        var folders: List<Pair<DrawerFolder, Set<String>>>? = null
        var autoMembers: Map<DrawerSmartCategory, List<AppKey>>? = null
        var knownProfileSerials: List<Long>? = null
        var knownWorkProfileSerials: List<Long>? = null
        val fields = reader.fields { name ->
            when (name) {
                "version" -> version = reader.longValue()
                "smartFoldersEnabled" -> smartFoldersEnabled = reader.booleanValue()
                "appsTabTitle" -> appsTabTitle = reader.nullableString()
                "appsTabColor" -> appsTabColor = reader.nullableColor()
                "mainTabOverrides" -> {
                    val overrides = LinkedHashMap<AppKey, Boolean>()
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val (key, visible) = reader.mainTabOverride()
                        if (overrides.put(key, visible) != null) throw IOException("Duplicate main tab override: $key")
                    }
                    reader.endArray()
                    mainTabOverrides = overrides
                }
                "tabs" -> tabs = reader.array { tab() }
                "orderedTabIds" -> orderedTabIds = reader.array { stringValue() }
                "folders" -> folders = reader.array { folder() }
                "autoMembers" -> {
                    val members = LinkedHashMap<DrawerSmartCategory, List<AppKey>>()
                    for ((category, apps) in reader.array { autoMember() }) {
                        if (members.put(category, apps) != null) {
                            throw IOException("Duplicate auto member category: $category")
                        }
                    }
                    autoMembers = members
                }
                "knownProfileSerials" -> knownProfileSerials = reader.array { longValue() }
                "knownWorkProfileSerials" -> knownWorkProfileSerials = reader.array { longValue() }
                else -> throw IOException("Unknown drawer groups field: $name")
            }
        }
        fields.requireFields("version", "tabs", "folders")
        val schema = version ?: throw IOException("Missing drawer groups version")
        if (schema !in 1L..11L) throw IOException("Unsupported drawer groups version: $schema")
        if (schema >= 11L) fields.requireFields("mainTabOverrides")
        else if ("mainTabOverrides" in fields) throw IOException("Unexpected main tab overrides in version $schema")
        if (schema >= 10L) fields.requireFields("appsTabTitle", "appsTabColor")
        else if ("appsTabTitle" in fields || "appsTabColor" in fields) {
            throw IOException("Unexpected apps tab fields in version $schema")
        }
        if (schema >= 8L) fields.requireFields("knownWorkProfileSerials")
        else if ("knownWorkProfileSerials" in fields) throw IOException("Unexpected work profile field in version $schema")
        if (schema >= 4L) fields.requireFields("smartFoldersEnabled")
        else if ("smartFoldersEnabled" in fields) throw IOException("Unexpected smart folders field in version $schema")
        if (schema >= 3L) {
            fields.requireFields("autoMembers", "knownProfileSerials")
        } else if ("autoMembers" in fields || "knownProfileSerials" in fields) {
            throw IOException("Unexpected discovery fields in version $schema")
        }
        val order = if (schema == 1L) {
            if ("orderedTabIds" in fields) throw IOException("Unexpected tab order in version 1")
            listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID) + tabs!!.map { it.first.id }
        } else {
            orderedTabIds ?: throw IOException("Missing drawer groups field: orderedTabIds")
        }
        if (reader.peek() != JsonToken.END_DOCUMENT) throw IOException("Trailing drawer groups data")
        val parsedFolders = folders!!
        if (schema < 5L && parsedFolders.any { "memberOrder" in it.second }) {
            throw IOException("Unexpected folder member order in version $schema")
        }
        if (schema >= 5L && parsedFolders.any { "memberOrder" !in it.second }) {
            throw IOException("Missing folder member order in version $schema")
        }
        if (schema < 6L && parsedFolders.any { "folderIds" in it.second }) {
            throw IOException("Unexpected folder IDs in version $schema")
        }
        if (schema >= 6L && parsedFolders.any { "folderIds" !in it.second }) {
            throw IOException("Missing folder IDs in version $schema")
        }
        if (schema < 9L && parsedFolders.any { "color" in it.second }) {
            throw IOException("Unexpected folder color in version $schema")
        }
        if (schema >= 9L && parsedFolders.any { "color" !in it.second }) {
            throw IOException("Missing folder color in version $schema")
        }
        val parsedTabs = tabs!!
        if (schema < 7L && parsedTabs.any { "color" in it.second }) {
            throw IOException("Unexpected tab color in version $schema")
        }
        if (schema >= 7L && parsedTabs.any { "color" !in it.second }) {
            throw IOException("Missing tab color in version $schema")
        }
        DrawerGroups(
            tabs = parsedTabs.map { it.first },
            folders = parsedFolders.map { it.first },
            orderedTabIds = order,
            autoMembers = autoMembers ?: emptyMap(),
            knownProfileSerials = knownProfileSerials ?: emptyList(),
            knownWorkProfileSerials = knownWorkProfileSerials ?: emptyList(),
            smartFoldersEnabled = smartFoldersEnabled ?: true,
            appsTabTitle = appsTabTitle,
            appsTabColor = appsTabColor,
            mainTabOverrides = mainTabOverrides ?: emptyMap(),
        ).also { it.validate() }
    }
} catch (error: RuntimeException) {
    throw IOException("Invalid drawer groups data", error)
}

private fun JsonReader.mainTabOverride(): Pair<AppKey, Boolean> {
    var key: AppKey? = null
    var visible: Boolean? = null
    val fields = fields { name ->
        when (name) {
            "key" -> key = appKey()
            "visible" -> visible = booleanValue()
            else -> throw IOException("Unknown main tab override field: $name")
        }
    }
    fields.requireFields("key", "visible")
    return key!! to visible!!
}

private fun JsonReader.autoMember(): Pair<DrawerSmartCategory, List<AppKey>> {
    var category: DrawerSmartCategory? = null
    var apps: List<AppKey>? = null
    val fields = fields { name ->
        when (name) {
            "category" -> {
                val value = stringValue()
                category = DrawerSmartCategory.entries.firstOrNull { it.name == value }
                    ?: throw IOException("Unknown smart category: $value")
            }
            "apps" -> apps = array { appKey() }
            else -> throw IOException("Unknown auto member field: $name")
        }
    }
    fields.requireFields("category", "apps")
    return category!! to apps!!
}

private fun JsonReader.tab(): Pair<DrawerTab, Set<String>> {
    var id: String? = null
    var title: String? = null
    var keep: Boolean? = null
    var apps: List<AppKey>? = null
    var folderIds: List<String>? = null
    var color: Int? = null
    val fields = fields { name ->
        when (name) {
            "id" -> id = stringValue()
            "title" -> title = stringValue()
            "keepAppsInMain" -> keep = booleanValue()
            "apps" -> apps = array { appKey() }
            "folderIds" -> folderIds = array { stringValue() }
            "color" -> color = nullableColor()
            else -> throw IOException("Unknown tab field: $name")
        }
    }
    fields.requireFields("id", "title", "keepAppsInMain", "apps", "folderIds")
    return DrawerTab(title = title!!, id = id!!, keepAppsInMain = keep!!, apps = apps!!, folderIds = folderIds!!, color = color) to fields
}

private fun JsonReader.folder(): Pair<DrawerFolder, Set<String>> {
    var id: String? = null
    var title: String? = null
    var enabled: Boolean? = null
    var keep: Boolean? = null
    var category: DrawerSmartCategory? = null
    var included: List<AppKey>? = null
    var excluded: List<AppKey>? = null
    var order: List<AppKey>? = null
    var folderIds: List<String>? = null
    var color: Int? = null
    val fields = fields { name ->
        when (name) {
            "id" -> id = stringValue()
            "title" -> title = nullableString()
            "enabled" -> enabled = booleanValue()
            "keepAppsInMain" -> keep = booleanValue()
            "smartCategory" -> category = nullableString()?.let { value ->
                DrawerSmartCategory.entries.firstOrNull { it.name == value }
                    ?: throw IOException("Unknown smart category: $value")
            }
            "includedApps" -> included = array { appKey() }
            "excludedApps" -> excluded = array { appKey() }
            "memberOrder" -> order = array { appKey() }
            "folderIds" -> folderIds = array { stringValue() }
            "color" -> color = nullableColor()
            else -> throw IOException("Unknown folder field: $name")
        }
    }
    fields.requireFields("id", "title", "enabled", "keepAppsInMain", "smartCategory", "includedApps", "excludedApps")
    return DrawerFolder(title, id!!, enabled!!, keep!!, category, included!!, excluded!!, memberOrder = order ?: emptyList(), folderIds = folderIds ?: emptyList(), color = color) to fields
}

private fun JsonReader.appKey(): AppKey {
    var packageName: String? = null
    var className: String? = null
    var serial: Long? = null
    var shortcutId: String? = null
    val fields = fields { name ->
        when (name) {
            "packageName" -> packageName = stringValue()
            "className" -> className = stringValue()
            "userSerial" -> serial = longValue()
            "shortcutId" -> shortcutId = nullableString()
            else -> throw IOException("Unknown app key field: $name")
        }
    }
    fields.requireFields("packageName", "className", "userSerial", "shortcutId")
    return AppKey(packageName!!, className!!, serial!!, shortcutId)
}

private inline fun JsonReader.fields(read: (String) -> Unit): Set<String> {
    val seen = HashSet<String>()
    beginObject()
    while (hasNext()) {
        val name = nextName()
        if (!seen.add(name)) throw IOException("Duplicate drawer groups field: $name")
        read(name)
    }
    endObject()
    return seen
}

private fun Set<String>.requireFields(vararg names: String) {
    val missing = names.filterNot { it in this }
    if (missing.isNotEmpty()) throw IOException("Missing drawer groups fields: $missing")
}

private inline fun <T> JsonReader.array(read: JsonReader.() -> T): List<T> {
    val values = ArrayList<T>()
    beginArray()
    while (hasNext()) values.add(read())
    endArray()
    return values
}

private fun JsonReader.stringValue(): String {
    if (peek() != JsonToken.STRING) throw IOException("Expected a string in drawer groups")
    return nextString()
}

private fun JsonReader.nullableString(): String? = if (peek() == JsonToken.NULL) {
    nextNull(); null
} else stringValue()

private fun JsonReader.nullableColor(): Int? {
    if (peek() == JsonToken.NULL) {
        nextNull()
        return null
    }
    val value = longValue()
    if (value !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) throw IOException("Invalid drawer group color")
    return value.toInt()
}

private fun JsonReader.booleanValue(): Boolean {
    if (peek() != JsonToken.BOOLEAN) throw IOException("Expected a boolean in drawer groups")
    return nextBoolean()
}

private fun JsonReader.longValue(): Long {
    if (peek() != JsonToken.NUMBER) throw IOException("Expected an integer in drawer groups")
    return nextString().toLongOrNull() ?: throw IOException("Invalid integer in drawer groups")
}
