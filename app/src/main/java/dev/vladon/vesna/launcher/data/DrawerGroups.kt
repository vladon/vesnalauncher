package dev.vladon.vesna.launcher.data

import dev.vladon.vesna.launcher.apps.AppKey
import java.text.Collator
import java.util.ArrayDeque
import java.util.Collections
import java.util.Locale
import java.util.UUID

internal const val DRAWER_APPS_TAB_ID = "builtin:apps"
internal const val DRAWER_WORK_TAB_ID = "builtin:work"

internal enum class DrawerSmartCategory(val folderId: String) {
    ENTERTAINMENT("smart:entertainment"),
    FINANCE("smart:finance"),
    FOOD("smart:food"),
    GAMES("smart:games"),
    SHOPPING("smart:shopping"),
    SOCIAL("smart:social"),
    TRAVEL("smart:travel"),
}

internal data class DrawerTab(
    val title: String,
    val id: String = UUID.randomUUID().toString(),
    val keepAppsInMain: Boolean = false,
    val apps: List<AppKey> = emptyList(),
    val folderIds: List<String> = emptyList(),
    val color: Int? = null,
)

/** A null title on a smart folder lets the caller supply its localized built-in label. */
internal data class DrawerFolder(
    val title: String?,
    val id: String = UUID.randomUUID().toString(),
    val enabled: Boolean = true,
    val keepAppsInMain: Boolean = false,
    val smartCategory: DrawerSmartCategory? = null,
    val includedApps: List<AppKey> = emptyList(),
    val excludedApps: List<AppKey> = emptyList(),
    val memberOrder: List<AppKey> = emptyList(),
    val folderIds: List<String> = emptyList(),
    val color: Int? = null,
)

internal sealed interface DrawerFolderMember {
    data class Folder(val id: String) : DrawerFolderMember
    data class App(val key: AppKey) : DrawerFolderMember
}

internal class DrawerFolderHasParentsException : IllegalStateException("Remove the folder from its parent folders before converting it")
internal class DrawerFolderReferenceException : IllegalArgumentException("Folder reference is no longer valid")

internal data class DrawerTabContents(val apps: List<AppKey>, val folders: List<DrawerFolder>)

internal data class DrawerGroups(
    val tabs: List<DrawerTab> = emptyList(),
    val folders: List<DrawerFolder> = DrawerSmartCategory.entries.map {
        DrawerFolder(title = null, id = it.folderId, enabled = false, smartCategory = it)
    },
    val orderedTabIds: List<String> = listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID) + tabs.map { it.id },
    val autoMembers: Map<DrawerSmartCategory, List<AppKey>> = emptyMap(),
    val knownProfileSerials: List<Long> = emptyList(),
    val smartFoldersEnabled: Boolean = true,
    val knownWorkProfileSerials: List<Long> = emptyList(),
    val appsTabTitle: String? = null,
    val appsTabColor: Int? = null,
    val mainTabOverrides: Map<AppKey, Boolean> = emptyMap(),
) {
    fun requiredProfileSerials(): Set<Long> = buildSet {
        addAll(knownProfileSerials)
        mainTabOverrides.keys.forEach { add(it.userSerial) }
        autoMembers.values.forEach { apps -> apps.forEach { add(it.userSerial) } }
        tabs.forEach { tab -> tab.apps.forEach { add(it.userSerial) } }
        folders.forEach { folder ->
            folder.includedApps.forEach { add(it.userSerial) }
            folder.excludedApps.forEach { add(it.userSerial) }
        }
    }

    fun cachedAutoMembers(): Map<DrawerSmartCategory, Collection<AppKey>> =
        DrawerSmartCategory.entries.associateWith { autoMembers[it].orEmpty() }

    fun withAutoDiscovery(discovery: DrawerGroupDiscovery): DrawerGroups {
        require(discovery.complete) { "Discovery must be complete" }
        require(discovery.profileSerials.containsAll(requiredProfileSerials())) { "Discovery is missing profiles" }
        require(discovery.members.keys.containsAll(DrawerSmartCategory.entries)) { "Discovery is missing categories" }
        require(discovery.profileSerials.all { it >= 0 }) { "Invalid discovery profile serial" }
        require(discovery.observedKeys.all { it.userSerial in discovery.profileSerials }) { "Observed key has an unknown profile" }
        val discoveredKeys = HashSet<AppKey>()
        for (members in discovery.members.values) {
            for (key in members) {
                require(key in discovery.observedKeys && key.userSerial in discovery.profileSerials && discoveredKeys.add(key)) {
                    "Invalid or duplicate discovered member"
                }
            }
        }
        val updated = DrawerSmartCategory.entries.associateWith { category ->
            val members = discovery.members[category].orEmpty()
            val memberSet = members.toHashSet()
            LinkedHashSet<AppKey>().apply {
                addAll(autoMembers[category].orEmpty().filter { it !in discovery.observedKeys || it in memberSet })
                addAll(members)
            }.toList()
        }
        return copy(
            autoMembers = updated,
            knownProfileSerials = (knownProfileSerials + discovery.profileSerials.sorted()).distinct(),
        )
    }

    fun addingTab(tab: DrawerTab, index: Int = orderedTabIds.size): DrawerGroups {
        require(index in 0..orderedTabIds.size) { "Invalid tab insertion index" }
        val customIndex = orderedTabIds.subList(0, index).count { it != DRAWER_APPS_TAB_ID && it != DRAWER_WORK_TAB_ID }
        return copy(
            tabs = tabs.toMutableList().apply { add(customIndex, tab) },
            orderedTabIds = orderedTabIds.toMutableList().apply { add(index, tab.id) },
        ).also { it.validate() }
    }

    fun removingTab(tabId: String): DrawerGroups {
        require(tabs.any { it.id == tabId }) { "Unknown custom tab" }
        return copy(
            tabs = tabs.filterNot { it.id == tabId },
            orderedTabIds = orderedTabIds.filterNot { it == tabId },
        ).also { it.validate() }
    }

    fun reorderingTabs(ids: List<String>): DrawerGroups {
        val newIds = ids.toSet()
        require(ids.size == orderedTabIds.size && newIds.size == ids.size && newIds == orderedTabIds.toSet()) {
            "Tab order must be an exact permutation"
        }
        val byId = tabs.associateBy { it.id }
        return copy(
            tabs = ids.mapNotNull { byId[it] },
            orderedTabIds = ids.toList(),
        ).also { it.validate() }
    }

    fun addingFolder(folder: DrawerFolder): DrawerGroups =
        copy(folders = folders + folder).also { it.validate() }

    fun removingFolder(folderId: String): DrawerGroups {
        require(folders.any { it.id == folderId }) { "Unknown folder" }
        return copy(
            folders = folders.filterNot { it.id == folderId }.map { folder -> if (folderId in folder.folderIds) folder.copy(folderIds = folder.folderIds.filterNot { it == folderId }) else folder },
            tabs = tabs.map { tab ->
                if (folderId !in tab.folderIds) tab else tab.copy(folderIds = tab.folderIds.filterNot { it == folderId })
            },
        ).also { it.validate() }
    }

    fun withSmartFoldersEnabled(enabled: Boolean): DrawerGroups {
        if (enabled == smartFoldersEnabled) return this
        return copy(
            smartFoldersEnabled = enabled,
            folders = if (enabled) folders.map {
                if (it.smartCategory != null && it.enabled) it.copy(enabled = false) else it
            } else folders,
        )
    }

    private fun isFolderEnabled(folder: DrawerFolder): Boolean =
        folder.enabled && (folder.smartCategory == null || smartFoldersEnabled)

    fun enabledFolders(): List<DrawerFolder> = folders.filter(::isFolderEnabled)

    fun folderAncestors(folderId: String): Set<String> {
        val parents = HashMap<String, MutableList<String>>()
        folders.forEach { folder ->
            folder.folderIds.forEach { child -> parents.getOrPut(child) { mutableListOf() }.add(folder.id) }
        }
        val visited = LinkedHashSet<String>()
        val pending = ArrayDeque<String>()
        pending.add(folderId)
        while (pending.isNotEmpty()) {
            for (parent in parents[pending.removeFirst()].orEmpty()) {
                if (visited.add(parent)) pending.addLast(parent)
            }
        }
        visited.remove(folderId)
        return visited
    }

    /** Visits each saved descendant once in depth-first child order, including disabled folders; callers must apply visibility and profile filtering. */
    fun folderDescendants(folderId: String): List<DrawerFolder> {
        val root = folders.first { it.id == folderId }
        val byId = folders.associateBy { it.id }
        val visited = hashSetOf(root.id)
        val pending = ArrayDeque<String>()
        root.folderIds.asReversed().forEach { pending.addLast(it) }
        val result = mutableListOf<DrawerFolder>()
        while (pending.isNotEmpty()) {
            val id = pending.removeLast()
            if (!visited.add(id)) continue
            val folder = byId[id] ?: continue
            result.add(folder)
            folder.folderIds.asReversed().forEach { pending.addLast(it) }
        }
        return result
    }

    fun withFolderReference(parentId: String, childId: String, selected: Boolean): DrawerGroups {
        val parent = folders.firstOrNull { it.id == parentId } ?: throw DrawerFolderReferenceException()
        if (folders.none { it.id == childId }) throw DrawerFolderReferenceException()
        if (selected && childId !in parent.folderIds &&
            (parentId == childId || childId in folderAncestors(parentId))) {
            throw DrawerFolderReferenceException()
        }
        val childIds = if (selected) {
            if (childId in parent.folderIds) parent.folderIds else parent.folderIds + childId
        } else {
            parent.folderIds.filterNot { it == childId }
        }
        return copy(folders = folders.map { if (it.id == parentId) it.copy(folderIds = childIds) else it })
            .also { it.validate() }
    }

    /** Saved keys are returned even when the app or profile is currently unavailable. */
    fun tabContents(tabId: String): DrawerTabContents {
        val tab = tabs.first { it.id == tabId }
        val byId = folders.associateBy { it.id }
        return DrawerTabContents(tab.apps, tab.folderIds.mapNotNull { byId[it]?.takeIf(::isFolderEnabled) })
    }

    /** Callers must provide an entry for each projected smart category, even when its discovered list is empty; explicit exclusions always win. */
    fun folderApps(
        folderId: String,
        discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
    ): List<AppKey> = folderApps(folders.first { it.id == folderId }, discovered)

    /** Returns direct children in saved order followed by direct apps in app order, without visibility or profile filtering. */
    fun folderMembers(
        folderId: String,
        discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
    ): List<DrawerFolderMember> {
        val folder = folders.first { it.id == folderId }
        val apps = folderApps(folder, discovered)
        val members = ArrayList<DrawerFolderMember>(folder.folderIds.size + apps.size)
        folder.folderIds.forEach { members.add(DrawerFolderMember.Folder(it)) }
        apps.forEach { members.add(DrawerFolderMember.App(it)) }
        return members
    }

    fun tabApps(
        tabId: String,
        discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
    ): List<AppKey> {
        val contents = tabContents(tabId)
        val byId = folders.associateBy { it.id }
        val visited = HashSet<String>()
        return LinkedHashSet<AppKey>().apply {
            addAll(contents.apps)
            contents.folders.forEach { addEnabledFolderApps(it, byId, discovered, visited, this) }
        }.toList()
    }

    fun withMainTabOverride(key: AppKey, visible: Boolean?): DrawerGroups {
        require(key.isMainTabActivity()) { "Main tab overrides require an activity key" }
        if (mainTabOverrides[key] == visible) return this
        val updated = if (visible == null) mainTabOverrides - key else mainTabOverrides + (key to visible)
        return copy(mainTabOverrides = updated)
    }

    /** Apply after the caller has selected the personal-profile catalogue for Apps. */
    fun mainTabApps(
        availableApps: List<AppKey>,
        discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
        customTabsVisible: Boolean = true,
    ): List<AppKey> {
        val hidden = HashSet<AppKey>()
        for (folder in folders) {
            if (isFolderEnabled(folder) && !folder.keepAppsInMain) hidden.addAll(folderApps(folder, discovered))
        }
        // Hypothesis pending Nova verification: any non-keep group wins an overlap.
        if (customTabsVisible) {
            val byId = folders.associateBy { it.id }
            val visited = HashSet<String>()
            for (tab in tabs) {
                if (tab.keepAppsInMain) continue
                hidden.addAll(tab.apps)
                for (id in tab.folderIds) {
                    val folder = byId[id] ?: continue
                    addEnabledFolderApps(folder, byId, discovered, visited, hidden)
                }
            }
        }
        return availableApps.filter { mainTabOverrides[it] ?: (it !in hidden) }
    }

    fun sortingFolder(
        folderId: String,
        labels: Map<AppKey, String>,
        locale: Locale,
        folderLabels: Map<String, String> = emptyMap(),
    ): DrawerGroups {
        val folder = folders.firstOrNull { it.id == folderId } ?: return this
        if (labels.size < 2 && folderLabels.size < 2) return this
        val members = folderApps(folder, cachedAutoMembers())
        val labelled = members.filter { it in labels }
        val labelledFolders = folder.folderIds.filter { it in folderLabels }
        if (labelled.size < 2 && labelledFolders.size < 2) return this
        val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        val sorted = labelled.sortedWith { a, b -> collator.compare(labels.getValue(a), labels.getValue(b)) }.iterator()
        val order = members.map { if (it in labels) sorted.next() else it }
        val sortedFolders = labelledFolders.sortedWith { a, b ->
            collator.compare(folderLabels.getValue(a), folderLabels.getValue(b))
        }.iterator()
        val childOrder = folder.folderIds.map { if (it in folderLabels) sortedFolders.next() else it }
        if (order == members && childOrder == folder.folderIds) return this
        return copy(folders = folders.map {
            if (it.id == folderId) it.copy(
                memberOrder = if (order == members) it.memberOrder else order,
                folderIds = childOrder,
            ) else it
        })
    }

    /** Convert the current folder membership to a snapshot, replacing every folder reference. */
    fun convertingFolderToTab(
        folderId: String,
        discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
        title: String? = null,
    ): DrawerGroups {
        val folder = folders.first { it.id == folderId }
        if (folders.any { folderId in it.folderIds }) throw DrawerFolderHasParentsException()
        val members = folderApps(folder, discovered)
        val updatedTabs = tabs.map { tab ->
            if (folderId !in tab.folderIds) tab else tab.copy(
                apps = LinkedHashSet<AppKey>().apply { addAll(tab.apps); addAll(members) }.toList(),
                folderIds = LinkedHashSet<String>().apply { tab.folderIds.forEach { id -> if (id == folderId) addAll(folder.folderIds) else add(id) } }.toList(),
            )
        }
        return copy(
            tabs = updatedTabs + DrawerTab(
                id = folder.id,
                title = title ?: requireNotNull(folder.title) { "Supply a localized title when converting a built-in folder" },
                keepAppsInMain = folder.keepAppsInMain,
                apps = members,
                folderIds = folder.folderIds,
                color = folder.color,
            ),
            folders = folders.filterNot { it.id == folderId },
            orderedTabIds = orderedTabIds + folder.id,
        ).also { it.validate() }
    }

    private fun addEnabledFolderApps(
        root: DrawerFolder,
        byId: Map<String, DrawerFolder>,
        discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
        visited: MutableSet<String>,
        result: MutableSet<AppKey>,
    ) {
        val pending = ArrayDeque<DrawerFolder>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            val folder = pending.removeLast()
            if (!isFolderEnabled(folder) || !visited.add(folder.id)) continue
            result.addAll(folderApps(folder, discovered))
            folder.folderIds.asReversed().forEach { id ->
                byId[id]?.let { pending.addLast(it) }
            }
        }
    }

    private fun folderApps(
        folder: DrawerFolder,
        discovered: Map<DrawerSmartCategory, Collection<AppKey>>,
    ): List<AppKey> {
        val category = folder.smartCategory
        val members = if (category == null) {
            folder.includedApps
        } else {
            val discoveredApps = requireNotNull(discovered[category]) { "Missing discovered members for $category" }
            val excluded = folder.excludedApps.toHashSet()
            LinkedHashSet<AppKey>().apply {
                addAll(discoveredApps)
                addAll(folder.includedApps)
                removeAll(excluded)
            }.toList()
        }
        if (folder.memberOrder.isEmpty()) return members
        val remaining = members.toMutableSet()
        return buildList {
            folder.memberOrder.forEach { if (remaining.remove(it)) add(it) }
            members.forEach { if (remaining.remove(it)) add(it) }
        }
    }
}

private fun AppKey.isMainTabActivity(): Boolean =
    packageName.isNotBlank() && className.isNotBlank() && userSerial >= 0 &&
        shortcutId == null && legacyId == null

/** Preserves unavailable selections while merging changes to visible apps. */
internal fun mergeVisibleAppSelection(
    saved: List<AppKey>,
    visible: Collection<AppKey>,
    selected: Collection<AppKey>,
): List<AppKey> {
    val visibleSet = visible.toHashSet()
    val selectedSet = selected.toHashSet()
    require(selectedSet.all { it in visibleSet }) { "Selected apps must be visible" }
    return LinkedHashSet<AppKey>().apply {
        addAll(saved.filter { it !in visibleSet || it in selectedSet })
        addAll(selected)
    }.toList()
}

/** Detach caller-owned collections before validating, persisting or publishing a snapshot. */
internal fun DrawerGroups.frozen(): DrawerGroups = copy(
    tabs = immutableList(tabs.map { it.copy(apps = immutableList(it.apps), folderIds = immutableList(it.folderIds)) }),
    folders = immutableList(folders.map {
        it.copy(
            includedApps = immutableList(it.includedApps),
            excludedApps = immutableList(it.excludedApps),
            memberOrder = immutableList(it.memberOrder),
            folderIds = immutableList(it.folderIds),
        )
    }),
    orderedTabIds = immutableList(orderedTabIds),
    autoMembers = Collections.unmodifiableMap(autoMembers.mapValuesTo(LinkedHashMap()) { immutableList(it.value) }),
    mainTabOverrides = Collections.unmodifiableMap(LinkedHashMap(mainTabOverrides)),
    knownProfileSerials = immutableList(knownProfileSerials),
    knownWorkProfileSerials = immutableList(knownWorkProfileSerials),
)

private fun <T> immutableList(items: Collection<T>): List<T> =
    Collections.unmodifiableList(ArrayList(items))

internal fun DrawerGroups.validate() {
    require(mainTabOverrides.keys.all { it.isMainTabActivity() }) { "Invalid main tab override activity" }
    require(appsTabColor == null || appsTabColor ushr 24 == 0xFF) { "Apps tab color must be opaque" }
    val ids = HashSet<String>()
    val reserved = setOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID)
    val categories = HashSet<DrawerSmartCategory>()
    for (tab in tabs) {
        require(tab.id.isNotBlank() && tab.id !in reserved && ids.add(tab.id)) { "Invalid or duplicate tab ID" }
        require(tab.color == null || tab.color ushr 24 == 0xFF) { "Tab color must be opaque" }
        require(tab.apps.distinct().size == tab.apps.size) { "Duplicate tab app" }
        require(tab.folderIds.distinct().size == tab.folderIds.size) { "Duplicate folder reference" }
    }
    for (folder in folders) {
        require(folder.id.isNotBlank() && folder.id !in reserved && ids.add(folder.id)) { "Invalid or duplicate folder ID" }
        require(folder.color == null || folder.color ushr 24 == 0xFF) { "Folder color must be opaque" }
        val category = folder.smartCategory
        if (category == null) {
            require(folder.title != null) { "A custom folder needs a title" }
            require(DrawerSmartCategory.entries.none { it.folderId == folder.id }) { "Reserved smart folder ID" }
            require(folder.excludedApps.isEmpty()) { "Only smart folders have exclusions" }
        } else {
            require(folder.title == null || folder.title.isNotBlank()) { "A folder title cannot be blank" }
            require(folder.id == category.folderId && categories.add(category)) { "Invalid or duplicate smart category" }
        }
        require(folder.includedApps.distinct().size == folder.includedApps.size) { "Duplicate included app" }
        require(folder.excludedApps.distinct().size == folder.excludedApps.size) { "Duplicate excluded app" }
        require(folder.memberOrder.distinct().size == folder.memberOrder.size) { "Duplicate ordered member" }
        require(folder.folderIds.distinct().size == folder.folderIds.size) { "Duplicate child folder reference" }
        require(folder.id !in folder.folderIds) { "A folder cannot contain itself" }
    }
    val folderIds = folders.mapTo(HashSet()) { it.id }
    require(tabs.all { tab -> tab.folderIds.all { it in folderIds } }) { "Unknown folder reference" }
    require(folders.all { folder -> folder.folderIds.all { it in folderIds } }) { "Unknown folder reference" }
    val byId = folders.associateBy { it.id }
    val indegrees = folders.associate { it.id to 0 }.toMutableMap()
    folders.forEach { folder -> folder.folderIds.forEach { child -> indegrees[child] = indegrees.getValue(child) + 1 } }
    val pending = ArrayDeque<String>()
    indegrees.forEach { (id, degree) -> if (degree == 0) pending.addLast(id) }
    var processed = 0
    while (pending.isNotEmpty()) {
        val id = pending.removeFirst()
        processed++
        byId.getValue(id).folderIds.forEach { child ->
            val degree = indegrees.getValue(child) - 1
            indegrees[child] = degree
            if (degree == 0) pending.addLast(child)
        }
    }
    require(processed == folders.size) { "Cyclic folder references" }
    val expectedTabIds = setOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID) + tabs.map { it.id }
    require(orderedTabIds.size == expectedTabIds.size && orderedTabIds.toSet() == expectedTabIds) {
        "Invalid tab order"
    }
    require(orderedTabIds.filter { it !in reserved } == tabs.map { it.id }) {
        "Custom tab order does not match tabs"
    }
    require(knownProfileSerials.all { it >= 0 } && knownProfileSerials.distinct().size == knownProfileSerials.size) {
        "Invalid or duplicate profile serial"
    }
    require(knownWorkProfileSerials.all { it >= 0 && it in knownProfileSerials } &&
        knownWorkProfileSerials.distinct().size == knownWorkProfileSerials.size
    ) { "Invalid or duplicate managed work profile serial" }
    val automaticKeys = HashSet<AppKey>()
    require(autoMembers.values.all { members -> members.all { automaticKeys.add(it) } }) {
        "Duplicate automatic member"
    }
}
