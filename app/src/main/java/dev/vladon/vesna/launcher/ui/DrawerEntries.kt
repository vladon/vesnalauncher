package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.apps.matchesFuzzyAppSearch
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DRAWER_WORK_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerFolderMember
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry
import dev.vladon.vesna.launcher.search.searchKey
import java.util.Locale

internal sealed interface DrawerIdentity {
    data class App(val key: AppKey) : DrawerIdentity
    data class Folder(val id: String) : DrawerIdentity
}

internal enum class ShortcutCardPosition { STANDALONE, MIDDLE, LAST }

internal sealed interface DrawerEntry {
    val label: String

    data class App(val app: LauncherApp, val asCard: Boolean = false, val hasGroupedShortcuts: Boolean = false) : DrawerEntry {
        override val label: String get() = app.label
    }

    data class Folder(val id: String, override val label: String, val members: List<LauncherApp>, val path: List<String> = listOf(id), val hasChildFolders: Boolean = false) : DrawerEntry

    data class Shortcut(val entry: ShortcutSearchEntry, val query: String, val scope: String, val generation: Long, val search: Boolean, val window: Boolean, val cardPosition: ShortcutCardPosition = ShortcutCardPosition.STANDALONE) : DrawerEntry {
        override val label: String get() = entry.label
    }

    data class Status(override val label: String) : DrawerEntry

    data object Actions : DrawerEntry {
        override val label: String get() = ""
    }
}

internal val DrawerEntry.identity: DrawerIdentity?
    get() = when (this) {
        is DrawerEntry.App -> DrawerIdentity.App(app.key)
        is DrawerEntry.Folder -> DrawerIdentity.Folder(id)
        is DrawerEntry.Shortcut, is DrawerEntry.Status, DrawerEntry.Actions -> null
    }

internal fun projectDrawerEntry(entry: DrawerEntry, projected: Map<AppKey, LauncherApp>): DrawerEntry = when (entry) {
    is DrawerEntry.App -> projected[entry.app.key]?.let { entry.copy(app = it) } ?: entry
    is DrawerEntry.Folder -> if (projected.isEmpty()) entry else entry.copy(members = entry.members.map { projected[it.key] ?: it })
    is DrawerEntry.Shortcut, is DrawerEntry.Status, DrawerEntry.Actions -> entry
}

internal fun MutableList<DrawerEntry>.addCardShortcuts(apps: List<DrawerEntry>, shortcuts: List<DrawerEntry.Shortcut>) {
    val card = (apps.singleOrNull() as? DrawerEntry.App)?.takeIf { it.asCard }
    if (card != null) {
        val key = card.app.key
        fun matches(row: DrawerEntry.Shortcut): Boolean {
            val shortcut = row.entry as? ShortcutSearchEntry.AndroidShortcut
            return shortcut != null && shortcut.key.packageName == key.packageName && shortcut.key.userSerial == key.userSerial
        }
        val last = shortcuts.indexOfLast { matches(it) }
        if (last >= 0) {
            add(card.copy(hasGroupedShortcuts = true))
            shortcuts.forEachIndexed { index, row ->
                if (matches(row)) add(row.copy(cardPosition = if (index == last) ShortcutCardPosition.LAST else ShortcutCardPosition.MIDDLE))
            }
            shortcuts.forEach { row -> if (!matches(row)) add(row) }
            return
        }
    }
    addAll(apps)
    addAll(shortcuts)
}

internal fun addOwnLauncherSearchResult(
    entries: List<DrawerEntry>,
    self: LauncherApp?,
    query: String,
    tabId: String,
    visibleSerials: Set<Long>,
): List<DrawerEntry> {
    if (self == null || tabId != DRAWER_APPS_TAB_ID || self.key.userSerial !in visibleSerials) return entries
    val needle = searchKey(query)
    if (needle.isEmpty() || entries.any { it is DrawerEntry.App && it.app.key == self.key }) return entries
    val label = searchKey(self.label)
    if (label.contains(needle)) return listOf(DrawerEntry.App(self)) + entries
    if (needle.codePointCount(0, needle.length) < 4 || !matchesFuzzyAppSearch(label, needle)) return entries
    val position = entries.indexOfFirst { it is DrawerEntry.App && !searchKey(it.label).contains(needle) }
        .let { if (it < 0) entries.size else it }
    return entries.toMutableList().apply { add(position, DrawerEntry.App(self)) }
}

internal fun drawerFolderContents(
    groups: DrawerGroups,
    folderId: String,
    browsing: List<LauncherApp>,
    discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
    availableSerials: Set<Long>,
    folderTitle: (DrawerFolder) -> String,
): List<DrawerEntry> {
    val enabledById = groups.enabledFolders().associateBy { it.id }
    if (folderId !in enabledById) return emptyList()
    val byKey = browsing.filter { it.key.userSerial in availableSerials }.associateBy { it.key }
    return groups.folderMembers(folderId, discovered).mapNotNull { member ->
        when (member) {
            is DrawerFolderMember.Folder -> enabledById[member.id]?.let { child ->
                DrawerEntry.Folder(child.id, folderTitle(child), groups.folderApps(child.id, discovered).mapNotNull(byKey::get), hasChildFolders = child.folderIds.any { it in enabledById })
            }
            is DrawerFolderMember.App -> byKey[member.key]?.let { DrawerEntry.App(it) }
        }
    }
}

/** Projects persisted identities onto the current catalogue without changing saved membership. */
internal fun drawerEntries(
    groups: DrawerGroups,
    tabId: String,
    browsing: List<LauncherApp>,
    matching: List<LauncherApp>,
    query: String,
    discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
    workSerial: Long?,
    workUnavailable: Boolean,
    availableSerials: Set<Long>,
    foldersEnabled: Boolean,
    foldersFirst: Boolean = false,
    separateWorkApps: Boolean = true,
    customTabsVisible: Boolean = true,
    folderTitle: (DrawerFolder) -> String,
): List<DrawerEntry> {
    fun available(app: LauncherApp) = app.key.userSerial in availableSerials &&
        (!workUnavailable || workSerial == null || app.key.userSerial != workSerial)
    val visible = browsing.filter(::available)
    val byKey = visible.associateBy { it.key }
    val needle = searchKey(query)
    val searching = needle.isNotEmpty()
    val folders = if (searching && !foldersEnabled) emptyList() else when (tabId) {
        DRAWER_APPS_TAB_ID -> {
            val moved = if (customTabsVisible) groups.tabs.asSequence().filterNot { it.keepAppsInMain }.flatMap { it.folderIds.asSequence() }.toSet() else emptySet()
            groups.enabledFolders().filterNot { it.id in moved }
        }
        DRAWER_WORK_TAB_ID -> emptyList()
        else -> groups.tabs.firstOrNull { it.id == tabId }?.let { groups.tabContents(tabId).folders }.orEmpty()
    }
    val enabledById = groups.enabledFolders().associateBy { it.id }
    val pending = ArrayDeque<Pair<DrawerFolder, List<String>>>()
    folders.asReversed().forEach { pending.addLast(it to listOf(it.id)) }
    val visited = mutableSetOf<String>()
    val folderEntries = mutableListOf<DrawerEntry.Folder>()
    while (pending.isNotEmpty()) {
        val (folder, path) = pending.removeLast()
        if (!visited.add(folder.id)) continue
        val label = folderTitle(folder)
        if (!searching || searchKey(label).contains(needle)) {
            folderEntries.add(DrawerEntry.Folder(folder.id, label, groups.folderApps(folder.id, discovered).mapNotNull(byKey::get), path, hasChildFolders = folder.folderIds.any { it in enabledById }))
        }
        if (searching) {
            folder.folderIds.asReversed().forEach { childId ->
                enabledById[childId]?.let { child -> pending.addLast(child to (path + child.id)) }
            }
        }
    }
    val source = if (searching) matching.filter(::available) else visible
    val appEntries = when (tabId) {
        DRAWER_APPS_TAB_ID -> {
            if (searching) source else {
                val personal = WorkTabSlice.apply(source, workSerial.takeIf { separateWorkApps }, false)
                val keys = groups.mainTabApps(personal.map { it.key }, discovered, customTabsVisible).toHashSet()
                personal.filter { it.key in keys }
            }
        }
        DRAWER_WORK_TAB_ID -> if (workSerial == null) emptyList() else WorkTabSlice.apply(source, workSerial, true)
        else -> {
            val tab = groups.tabs.firstOrNull { it.id == tabId }
            if (tab == null) emptyList() else {
                val keys = (if (searching) groups.tabApps(tabId, discovered) else tab.apps).toHashSet()
                source.filter { it.key in keys }
            }
        }
    }.map { DrawerEntry.App(it) }
    if (folderEntries.isEmpty()) return appEntries
    if (searching) {
        val (substrings, fuzzy) = appEntries.partition { searchKey(it.label).contains(needle) }
        return (substrings + folderEntries).sortedBy { it.label.lowercase(Locale.ROOT) } + fuzzy
    }
    return (appEntries + folderEntries).sortedWith(compareBy<DrawerEntry>({ if (foldersFirst && it is DrawerEntry.Folder) 0 else 1 }, { it.label.lowercase(Locale.ROOT) }))
}
