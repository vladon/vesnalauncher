package dev.vladon.vesna.launcher.workspace

import android.graphics.drawable.Drawable
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WidgetEntity

/** A rendered dock tile keeps the ID of its persisted pin. */
data class DockPin(val id: Long, val app: LauncherApp, val swipeTarget: AppKey? = null, val swipeDownTarget: AppKey? = null)

/** A rendered folder tile keeps the ID of its persisted membership. */
data class FolderPin(val id: Long, val app: LauncherApp, val swipeTarget: AppKey? = null, val swipeDownTarget: AppKey? = null)

sealed interface DockIdentity {
    data class App(val id: Long) : DockIdentity
    data class Folder(val id: Long) : DockIdentity
}

sealed interface DockEntry {
    val identity: DockIdentity

    data class App(val pin: DockPin) : DockEntry {
        override val identity: DockIdentity = DockIdentity.App(pin.id)
    }

    data class Folder(val folder: dev.vladon.vesna.launcher.workspace.Folder) : DockEntry {
        override val identity: DockIdentity = DockIdentity.Folder(folder.id)
    }
}

/** Unavailable identities retain their physical cells without appearing in visible entries. */
data class DockLayout(
    val savedOrder: List<DockIdentity>,
    val entries: List<DockEntry>,
    val slots: Map<Int, DockIdentity> = savedOrder.withIndex().associate { it.index to it.value },
) {
    val pins: List<DockPin> get() = entries.mapNotNull { (it as? DockEntry.App)?.pin }

    fun slotOf(identity: DockIdentity): Int? = slots.entries.firstOrNull { it.value == identity }?.key

    fun entryAt(slot: Int): DockEntry? = slots[slot]?.let { identity ->
        entries.firstOrNull { it.identity == identity }
    }

    internal fun dropColumn(
        column: Int,
        capacityPerPage: Int = GridCanvas.DOCK_CAPACITY,
        pageCount: Int = DockPages.DEFAULT_PAGE_COUNT,
    ): Int? {
        if (column < 0 || capacityPerPage <= 0 || pageCount <= 0) return null
        return column.takeIf { DockPages.pageOf(it) < pageCount && DockPages.columnOf(it) < capacityPerPage }
    }
}

/** Visible cells and a bit per cell held by an unavailable shortcut on the same page. */
internal data class WorkspaceLayout(
    val cells: Map<Int, CellContent>,
    val reservedCellsMask: Long,
    val widgets: List<WidgetEntity> = emptyList(),
)

/**
 * Pure projection of persisted layout items onto live apps. Unavailable apps
 * are hidden without changing their stored positions. Items inside folders
 * (non-null folderId) are excluded from the grid and dock views.
 *
 * A pin's [WorkspaceItem.customLabel] rename is projected onto the rendered
 * [LauncherApp] of every surface (grid, dock, folders) while the catalogue entry
 * itself stays untouched; keys with an [AppKey.shortcutId] resolve against the
 * combined app map the caller passes in, exactly like ordinary apps.
 * [WorkspaceItem.shortcutLabel] is a storage-level fallback consumed when the
 * platform re-synthesizes saved actions, not projected here.
 */
internal object WorkspaceResolver {

    private fun projectPin(item: WorkspaceItem, app: LauncherApp, artwork: Map<Long, Drawable>): LauncherApp {
        val visible = app.withVisibleLabel(item.customLabel)
        return if (item.iconOverride != null) {
            visible.copy(icon = artwork[item.id] ?: visible.icon, pinIconOverride = item.iconOverride)
        } else {
            visible
        }
    }

    /**
     * Project one page's visible shortcuts and folders while keeping unavailable
     * top-level shortcuts reserved. Folder members do not occupy grid cells.
     * A committed widget occupies its anchor cell and reserves every covered
     * cell (its spans), so drag targets reject them. Invalid saved top-level
     * positions reserve the entire page without deleting the item.
     */
    fun workspaceLayout(
        items: List<WorkspaceItem>,
        appsByKey: Map<AppKey, LauncherApp>,
        folders: List<Folder>,
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
        grid: GridCanvas = GridCanvas.DEFAULT,
        widgets: List<WidgetEntity> = emptyList(),
        artwork: Map<Long, Drawable> = emptyMap(),
    ): WorkspaceLayout {
        val cells = LinkedHashMap<Int, CellContent>()
        var reservedCellsMask = 0L
        val pageWidgets = widgets.filter { it.pageId == pageId }.sortedBy { it.id }
        for (item in items) {
            if (item.container != Container.WORKSPACE) continue
            if (item.folderId != null || item.pageId != pageId) continue
            val cell = item.cellIndex
            val covered = grid.coveredCells(cell, item.exactX, item.exactY)
            if (covered.isEmpty()) reservedCellsMask = -1L
            if (!grid.isValidCell(cell) || cells.containsKey(cell)) continue
            val app = appsByKey[item.key]
            for (coveredCell in covered) {
                if (app == null || coveredCell != cell) {
                    reservedCellsMask = reservedCellsMask or (1L shl coveredCell)
                }
            }
            if (app != null) {
                cells[cell] = CellContent.App(projectPin(item, app, artwork), item.exactX, item.exactY, item.id, item.swipeTarget, item.swipeDownTarget)
            }
        }
        for (folder in folders) {
            if (folder.container != Container.WORKSPACE) continue
            if (folder.pageId != pageId) continue
            val covered = grid.coveredCells(folder.cellIndex, folder.exactX, folder.exactY)
            if (covered.isEmpty()) reservedCellsMask = -1L
            if (!grid.isValidCell(folder.cellIndex)) continue
            if (cells.containsKey(folder.cellIndex)) continue
            for (coveredCell in covered) {
                if (coveredCell != folder.cellIndex) {
                    reservedCellsMask = reservedCellsMask or (1L shl coveredCell)
                }
            }
            val members = items.count { it.folderId == folder.id }
            cells[folder.cellIndex] = CellContent.FolderCell(folder, members)
        }
        for (widget in pageWidgets) {
            // Reserve the whole page if the stored rectangle is invalid.
            reservedCellsMask = reservedCellsMask or
                (grid.rectangleMask(widget.cellIndex, widget.spanX, widget.spanY) ?: -1L)
            if (!grid.isValidCell(widget.cellIndex)) continue
            if (cells.containsKey(widget.cellIndex)) continue
            cells[widget.cellIndex] = CellContent.WidgetCell(widget)
        }
        return WorkspaceLayout(cells, reservedCellsMask, pageWidgets)
    }

    private val folderMemberOrder = compareBy<WorkspaceItem> { it.cellIndex }.thenBy { it.id }

    /** Includes unresolved members and breaks duplicate ranks by persisted row ID. */
    fun firstFolderMemberIds(items: List<WorkspaceItem>): Map<Long, Long> {
        val first = mutableMapOf<Long, WorkspaceItem>()
        for (item in items) {
            val folderId = item.folderId ?: continue
            val previous = first[folderId]
            if (previous == null || folderMemberOrder.compare(item, previous) < 0) first[folderId] = item
        }
        return first.mapValues { it.value.id }
    }

    /** Visible pins inside each folder, ordered by their saved positions. */
    fun folderContents(
        items: List<WorkspaceItem>,
        appsByKey: Map<AppKey, LauncherApp>,
        artwork: Map<Long, Drawable> = emptyMap(),
    ): Map<Long, List<FolderPin>> {
        return items.asSequence()
            .filter { it.folderId != null }
            .groupBy { it.folderId!! }
            .mapValues { (_, members) ->
                members.sortedWith(folderMemberOrder).mapNotNull { item ->
                    appsByKey[item.key]?.let { FolderPin(item.id, projectPin(item, it, artwork), item.swipeTarget, item.swipeDownTarget) }
                }
            }
    }

    /** Only top-level pins and dock folders consume capacity; unavailable pins are not drawn. */
    fun dockLayout(
        items: List<WorkspaceItem>,
        appsByKey: Map<AppKey, LauncherApp>,
        folders: List<Folder> = emptyList(),
        artwork: Map<Long, Drawable> = emptyMap(),
    ): DockLayout {
        val dockItems = items.filter { it.container == Container.DOCK && it.folderId == null }
        val dockFolders = folders.filter { it.container == Container.DOCK }
        val itemsById = dockItems.associateBy { it.id }
        val foldersById = dockFolders.associateBy { it.id }
        val savedSlots = (dockItems.map { it.cellIndex to DockIdentity.App(it.id) } +
            dockFolders.map { it.cellIndex to DockIdentity.Folder(it.id) })
            .sortedBy { it.first }
        val saved = savedSlots.map { it.second }
        return DockLayout(
            savedOrder = saved,
            slots = savedSlots.toMap(),
            entries = saved.mapNotNull { identity ->
                when (identity) {
                    is DockIdentity.App -> itemsById[identity.id]?.let { item ->
                        appsByKey[item.key]?.let { DockEntry.App(DockPin(item.id, projectPin(item, it, artwork), item.swipeTarget, item.swipeDownTarget)) }
                    }
                    is DockIdentity.Folder -> foldersById[identity.id]?.let { DockEntry.Folder(it) }
                }
            },
        )
    }
}
