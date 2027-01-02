package dev.vladon.vesna.launcher.workspace

import android.content.SharedPreferences
import android.os.PowerManager
import android.os.SystemClock
import androidx.room.withTransaction
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.GestureBinding
import dev.vladon.vesna.launcher.platform.ShortcutPublisher
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.data.DockSnapshot
import dev.vladon.vesna.launcher.data.DockFolderSnapshot
import dev.vladon.vesna.launcher.data.DockPinSnapshot
import dev.vladon.vesna.launcher.data.DrawerAppOverrideEntity
import dev.vladon.vesna.launcher.data.DrawerAppOverrideSnapshot
import dev.vladon.vesna.launcher.data.FolderDao
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.FolderSnapshot
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.PinSnapshot
import dev.vladon.vesna.launcher.data.PIN_ICON_MAX_TOTAL_CHARS
import dev.vladon.vesna.launcher.data.parsePinIconOverride
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspaceGridEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemDao
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.data.WorkspaceStateEntity
import dev.vladon.vesna.launcher.data.toDomain
import dev.vladon.vesna.launcher.data.toEntity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.ui.LAUNCHER_ACTION_OWNER
import dev.vladon.vesna.launcher.ui.LAUNCHER_ACTION_PREFIX
import dev.vladon.vesna.launcher.ui.exportLauncherAction
import dev.vladon.vesna.launcher.ui.restoreLauncherAction
import dev.vladon.vesna.launcher.ui.launcherActionBinding
import java.text.Collator
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class DockMoveResult { MOVED, SOURCE_MISSING, FULL }
internal enum class PageMoveResult { MOVED, FULL, UNAVAILABLE }
internal enum class FolderRemovalResult { REMOVED, NO_ROOM, UNAVAILABLE }
internal enum class FolderRestoreResult { RESTORED, NO_ROOM, UNAVAILABLE, LOCKED }
internal enum class GridResizeResult { APPLIED, TOO_MANY_ITEMS, LOCKED }

private class PinEditLockRevoked : RuntimeException()
private class ProtectedGestureWriteFailed : RuntimeException()
private class WidgetPlacementLockRevoked : RuntimeException()
private class FolderSelectionRevoked : RuntimeException()

internal class FolderRenameAccess(private val interactive: (PowerManager?) -> Boolean = { it?.isInteractive == true }) {
    val allowed = AtomicBoolean(false)
    val sessionUnlocked = AtomicBoolean(false)
    @Volatile var powerManager: PowerManager? = null
    val generation = AtomicLong(0)
    fun isInteractive(): Boolean = interactive(powerManager)
    fun permits(generation: Long, layoutLocked: Boolean): Boolean =
        this.generation.get() == generation && allowed.get() &&
            (!layoutLocked || (sessionUnlocked.get() && isInteractive()))
}

internal data class FolderSelectionMember(val id: Long, val key: AppKey, val rank: Int, val revision: String)

private fun WorkspaceItemEntity.folderSelectionMember(): FolderSelectionMember {
    val revision = buildString {
        for (value in listOf(
            container, folderId, pageId, customLabel, shortcutLabel, exactX, exactY, restoredPending,
            swipePackage, swipeClass, swipeUserSerial, legacyRecreate, configuredToken,
            swipeDownPackage, swipeDownClass, swipeDownUserSerial,
            iconOverride?.let { icon -> java.security.MessageDigest.getInstance("SHA-256").digest(icon.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } },
        )) {
            val text = value?.toString()
            if (text == null) append("-1:") else append(text.length).append(':').append(text)
        }
    }
    return FolderSelectionMember(id, AppKey(packageName, className, userSerial, shortcutId, legacyId), cellIndex, revision)
}
internal data class FolderSelectionSnapshot(val folder: Folder, val members: List<FolderSelectionMember>)

private fun folderLabelCollator(locale: Locale) = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }

internal data class DockPlacementExpectation(
    val slot: Int,
    val occupant: DockIdentity?,
    val capacity: Int? = null,
    val pageCount: Int? = null,
)

internal data class ShortcutDragSource(
    val key: AppKey,
    val pinId: Long,
    val cell: Int,
    val pageId: Long?,
    val access: FolderRenameAccess? = null,
    val generation: Long = 0L,
    val profileAvailable: () -> Boolean = { true },
) {
    fun permits(layoutLocked: Boolean): Boolean =
        (access?.permits(generation, layoutLocked) ?: !layoutLocked) && profileAvailable()
}

internal data class SubgridPreviewMove(val id: Long, val folder: Boolean, val sourceCell: Int, val cell: Int, val exactX: Float?, val exactY: Float?)
internal data class SubgridOccupant(val id: Long, val folder: Boolean, val position: WorkspacePosition)
internal data class SubgridLayoutToken(val pageId: Long, val grid: GridCanvas, val occupants: List<SubgridOccupant>, val widgets: List<WidgetEntity>)
internal data class SubgridPreview(val moves: List<SubgridPreviewMove>, val token: SubgridLayoutToken)
internal class UnresolvedGestureState internal constructor(
    val up: Boolean,
    val down: Boolean,
    val tap: Boolean,
    val fingerprint: String,
) {
    internal fun matches(other: UnresolvedGestureState): Boolean =
        up == other.up && down == other.down && tap == other.tap && fingerprint == other.fingerprint
}

/** Outcome of pinning an app-published action to a workspace page. */
enum class AppActionPinResult {
    /** The action was pinned to the platform and recorded in the layout. */
    PINNED,

    /** A configured shortcut request refers to an already pinned platform shortcut. */
    ALREADY_PINNED,

    /** The selected page has no free cell. */
    FULL,

    /** Locked layout, missing page, not an action, or the platform pin failed. */
    UNAVAILABLE,
}

internal data class PageMoveTarget(val id: Long, val number: Int)
internal data class PageMoveOptions(val sourceId: Long, val pages: List<PageMoveTarget>)

internal class RemovedFolder(val folder: FolderEntity, members: List<WorkspaceItemEntity>, private val targetStore: GestureTargetStore? = null) {
    fun shortcutKeys(): Set<AppKey> = folder.shortcutKeys(targetStore)

    var members: List<WorkspaceItemEntity> = members
        private set

    fun confirmInstalled(isConfirmedInstalled: (String, Long) -> Boolean) {
        if (members.none { it.restoredPending && it.userSerial >= 0 }) return
        val confirmed = HashMap<Pair<String, Long>, Boolean>()
        var updated: MutableList<WorkspaceItemEntity>? = null
        for ((index, member) in members.withIndex()) {
            if (member.restoredPending && member.userSerial >= 0 &&
                confirmed.getOrPut(member.packageName to member.userSerial) {
                    isConfirmedInstalled(member.packageName, member.userSerial)
                }
            ) {
                val replacement = updated ?: members.toMutableList().also { updated = it }
                replacement[index] = member.copy(restoredPending = false)
            }
        }
        if (updated != null) members = updated
    }
}

private fun resolvedFolderAction(value: String?, store: GestureTargetStore?, default: FolderAction = FolderAction.None): FolderAction {
    if (value?.startsWith(GestureTargetStore.TOKEN_PREFIX) == true) {
        val resolved = store?.resolve(value) ?: return FolderAction.None
        return folderActionFromStorage(resolved).let { if (it is FolderAction.App) it else FolderAction.None }
    }
    return folderActionFromStorage(value, default).let { if (it is FolderAction.App) FolderAction.None else it }
}

private fun unresolvedFolderAction(value: String?, store: GestureTargetStore?): Boolean {
    if (value == null) return false
    if (value.startsWith(GestureTargetStore.TOKEN_PREFIX)) {
        val secret = store?.resolve(value) ?: return true
        return folderActionFromStorage(secret) !is FolderAction.App
    }
    return try {
        when (folderActionFromJson(org.json.JSONObject(value))) {
            null, is FolderAction.App, is FolderAction.SnapshotPage -> true
            else -> false
        }
    } catch (_: org.json.JSONException) {
        true
    }
}

private fun portableFolderAction(action: FolderAction, pagePositions: Map<Long, Int>, pagesById: Map<Long, WorkspacePageEntity>): FolderAction = when (action) {
    is FolderAction.JumpToPage -> {
        val position = pagePositions[action.target.pageId]
        if (action.target.generation.isNotEmpty() && action.target.generation == pagesById[action.target.pageId]?.pageTargetGeneration && position != null) FolderAction.SnapshotPage(position)
        else FolderAction.None
    }
    is FolderAction.App -> FolderAction.None
    else -> action
}

internal fun Folder.shortcutKeys() = folderShortcutKeys(swipeUpAction, swipeDownAction, tapAction)
internal fun FolderEntity.shortcutKeys(store: GestureTargetStore? = null) = folderShortcutKeys(
    resolvedFolderAction(swipeUpAction, store),
    resolvedFolderAction(swipeDownAction, store),
    resolvedFolderAction(tapAction, store, FolderAction.FirstItem),
)

internal class SavedLayout(
    val items: List<WorkspaceItem>,
    val folders: List<Folder>,
    val pageIds: List<Long>,
    val grid: GridCanvas,
    val dockCapacity: Int,
    val dockPageCount: Int,
    val mainPageId: Long,
    val activePageId: Long,
    val layoutRestoreRevision: Long,
    val dockRepairPending: Boolean,
    val folderRenameRevision: Long,
)

/**
 * What a #116 layout restore would apply, shown for the explicit
 * confirmation before anything changes (ADR-BACKUP-1 part 1).
 */
internal data class LayoutRestorePreview(
    val snapshot: LayoutSnapshot,
    val pageCount: Int,
    val workspacePinCount: Int,
    val dockPinCount: Int,
    val folderCount: Int,
    val folderTitles: List<String>,
    val unavailablePackages: List<String>,
    val replacedPinCount: Int,
    val drawerOverrideProfileSerial: Long? = null,
    val drawerOverridesBefore: List<DrawerAppOverrideEntity>? = null,
)

/** Outcome of opening a snapshot file for a #116 restore. */
internal sealed interface LayoutRestoreAttempt {
    /** Validated preview awaiting the explicit confirmation. */
    data class Ready(val preview: LayoutRestorePreview) : LayoutRestoreAttempt

    /** Rejected file; [reason] carries the validation failure for the dialog. */
    data class Rejected(val reason: String? = null) : LayoutRestoreAttempt
}

/** Hard cap on workspace pages; removing an empty extra page frees a slot. */
internal const val MAX_WORKSPACE_PAGES = 9

/**
 * Room-backed store of the launcher layout: which apps sit in which workspace
 * cells and dock slots.
 */
class WorkspaceRepository(
    private val dao: WorkspaceItemDao,
    private val db: LauncherDatabase,
    private val folderDao: FolderDao,
    private val prefs: SharedPreferences,
    private val targetStore: GestureTargetStore? = null,
    private val personalProfileSerial: () -> Long? = { null },
) {
    private val workspacePreferences = WorkspacePreferences(prefs)
    private val gridDao = db.workspaceGridDao()
    private val stateDao = db.workspaceStateDao()
    private fun requirePersonalProfileSerial(): Long =
        personalProfileSerial()?.takeIf { it >= 0L } ?: throw LayoutSnapshotException("Personal profile is unavailable")

    // Serializes read-modify-write operations so two quick actions (for example two
    // "add to dock" taps) cannot both compute placements from the same snapshot.
    private val mutationMutex = Mutex()
    private val widgetDao = db.widgetDao()
    @Volatile internal var widgetSessionUnlocked = false
    private fun layoutEditingLocked() = workspacePreferences.layoutLocked && !widgetSessionUnlocked
    private fun protectedAction(action: FolderAction, includeNone: Boolean = false): String? = if (action is FolderAction.App) targetStore?.protect(action.toFolderActionStorage()!!) ?: throw ProtectedGestureWriteFailed() else action.toFolderActionStorage(includeNone)
    private fun quarantinedAction(action: FolderAction.App): String = targetStore?.protect(org.json.JSONObject().put("kind", "legacy_quarantined").put("payload", action.toFolderActionStorage()).toString()) ?: throw ProtectedGestureWriteFailed()

    private fun resolvePinTarget(packageName: String?, className: String?, serial: Long?): AppKey? {
        if (packageName?.startsWith(GestureTargetStore.TOKEN_PREFIX) == true) {
            if (className != null || serial != null) return null
            val action = resolvedFolderAction(packageName, targetStore)
            return (action as? FolderAction.App)?.key?.takeIf { it.shortcutId == null && it.legacyId == null }
        }
        return null
    }

    private fun unresolvedPinTarget(packageName: String?, className: String?, serial: Long?, disabled: Boolean = false): Boolean {
        if (packageName == null && className == null && serial == null) return false
        return disabled || resolvePinTarget(packageName, className, serial) == null
    }

    private fun gestureSecret(value: String?): String? = value?.takeIf { it.startsWith(GestureTargetStore.TOKEN_PREFIX) }?.let { targetStore?.resolve(it) }

    private fun gestureFingerprint(vararg values: Any?): String? {
        val encoded = org.json.JSONArray()
        values.forEach { encoded.put(it ?: org.json.JSONObject.NULL) }
        return targetStore?.fingerprint(encoded.toString())
    }

    private fun pinGestureState(item: WorkspaceItemEntity): UnresolvedGestureState? {
        val up = unresolvedPinTarget(item.swipePackage, item.swipeClass, item.swipeUserSerial, item.legacyRecreate)
        val down = unresolvedPinTarget(item.swipeDownPackage, item.swipeDownClass, item.swipeDownUserSerial, item.legacyRecreate)
        val fingerprint = gestureFingerprint(
            "pin", item.id, item.legacyRecreate,
            up, item.swipePackage, item.swipeClass, item.swipeUserSerial, gestureSecret(item.swipePackage),
            down, item.swipeDownPackage, item.swipeDownClass, item.swipeDownUserSerial, gestureSecret(item.swipeDownPackage),
        ) ?: return null
        return UnresolvedGestureState(up, down, false, fingerprint)
    }

    private fun folderGestureState(folder: FolderEntity): UnresolvedGestureState? {
        val up = unresolvedFolderAction(folder.swipeUpAction, targetStore)
        val down = unresolvedFolderAction(folder.swipeDownAction, targetStore)
        val tap = unresolvedFolderAction(folder.tapAction, targetStore)
        val fingerprint = gestureFingerprint(
            "folder", folder.id,
            up, folder.swipeUpAction, gestureSecret(folder.swipeUpAction),
            down, folder.swipeDownAction, gestureSecret(folder.swipeDownAction),
            tap, folder.tapAction, gestureSecret(folder.tapAction),
        ) ?: return null
        return UnresolvedGestureState(up, down, tap, fingerprint)
    }

    private fun WorkspaceItemEntity.resolvedSwipeTarget(): AppKey? = if (legacyRecreate) null else resolvePinTarget(swipePackage, swipeClass, swipeUserSerial)
    private fun WorkspaceItemEntity.resolvedSwipeDownTarget(): AppKey? = if (legacyRecreate) null else resolvePinTarget(swipeDownPackage, swipeDownClass, swipeDownUserSerial)
    private val pendingRemovedFolders = java.util.concurrent.ConcurrentHashMap<Long, RemovedFolder>()
    private val pendingFolderUndoPages = mutableMapOf<Long, Long>()
    private val pendingWidgetUndoPages = mutableMapOf<Long, Long>()
    private val deferredPageCleanup = mutableSetOf<Long>()
    private val folderRenameRevision = AtomicLong(0)
    private val folderRenameRefresh = MutableStateFlow(0L)
    private val restoreRevision = AtomicLong(0)
    internal val layoutRestoreRevision: Long get() = restoreRevision.get()

    /** Geometry, ordered page IDs and content describe the same transaction. */
    internal val savedLayout: Flow<SavedLayout> = combine(
        db.invalidationTracker.createFlow("workspace_items", "folders", "workspace_pages", "workspace_grid", "workspace_state"),
        folderRenameRefresh,
    ) { _, _ -> Unit }.map {
        mutationMutex.withLock {
            db.withTransaction {
                val geometry = readDockGrid()
                val pages = db.workspacePageDao().getAll()
                val selection = repairPageSelections(pages.map { it.id })
                SavedLayout(
                    items = dao.getAll().map { it.toDomain().copy(swipeTarget = it.resolvedSwipeTarget(), swipeDownTarget = it.resolvedSwipeDownTarget()) },
                    folders = folderDao.getAll().mapNotNull { row ->
                        if (row.pageId != null || row.container == Container.DOCK.name) {
                            Folder(row.id, row.title, row.cellIndex, row.pageId,
                                Container.entries.firstOrNull { it.name == row.container } ?: Container.WORKSPACE,
                                row.exactX, row.exactY, row.swipeToOpen,
                                resolvedFolderAction(row.swipeUpAction, targetStore), resolvedFolderAction(row.swipeDownAction, targetStore),
                                tapAction = resolvedFolderAction(row.tapAction, targetStore, FolderAction.FirstItem))
                        } else null
                    },
                    pageIds = pages.map { it.id },
                    grid = geometry.toGrid(),
                    dockCapacity = geometry.dockCapacity,
                    dockPageCount = geometry.dockPageCount,
                    activePageId = selection.activePageId,
                    mainPageId = selection.mainPageId,
                    layoutRestoreRevision = restoreRevision.get(),
                    dockRepairPending = selection.dockRepairPending,
                    folderRenameRevision = folderRenameRevision.get(),
                )
            }
        }
    }

    internal val grid: Flow<GridCanvas> = gridDao.observe().map { it.toGrid() }.distinctUntilChanged()

    private suspend fun readGrid(): GridCanvas = gridDao.get().toGrid()

    private suspend fun readDockGrid(): WorkspaceGridEntity {
        gridDao.get()?.let { return it }
        val state = readWorkspaceState()
        val pageCount = if (state.seeded || state.initialized || hasWorkspaceContent()) {
            DockPages.LEGACY_DEFAULT_PAGE_COUNT
        } else {
            DockPages.DEFAULT_PAGE_COUNT
        }
        return WorkspaceGridEntity(
            columnCount = GridCanvas.DEFAULT.columns,
            rowCount = GridCanvas.DEFAULT.rows,
            dockPageCount = pageCount,
        )
    }

    internal suspend fun setDockGeometry(capacity: Int? = null, pageCount: Int? = null) = mutationMutex.withLock {
        db.withTransaction {
            val current = readDockGrid()
            gridDao.set(current.copy(
                dockCapacity = capacity?.let { DockPages.coerce(it) } ?: current.dockCapacity,
                dockPageCount = pageCount?.coerceIn(1, DockPages.MAX_PAGES) ?: current.dockPageCount,
            ))
        }
    }

    private fun WorkspaceGridEntity?.toGrid(): GridCanvas =
        if (this == null) GridCanvas.DEFAULT else GridCanvas(columnCount, rowCount, subgrid)

    internal suspend fun setSubgridEnabled(enabled: Boolean): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction false
            val current = readGrid()
            if (workspacePreferences.layoutLocked) return@withTransaction false
            gridDao.set(readDockGrid().copy(subgrid = enabled))
            true
        }
    }

    /** Reflows top-level workspace cells only. Geometry and all writes commit together. */
    internal suspend fun resizeGrid(requested: GridCanvas, updateSubgrid: Boolean = false): GridResizeResult = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction GridResizeResult.LOCKED
            val previous = readGrid()
            val target = if (updateSubgrid) requested else requested.copy(subgrid = previous.subgrid)
            if (previous == target) return@withTransaction GridResizeResult.APPLIED
            if (previous.columns == target.columns && previous.rows == target.rows) {
                if (workspacePreferences.layoutLocked) return@withTransaction GridResizeResult.LOCKED
                gridDao.set(readDockGrid().copy(columnCount = target.columns, rowCount = target.rows, subgrid = target.subgrid))
                return@withTransaction GridResizeResult.APPLIED
            }
            val pageDao = db.workspacePageDao()
            val pages = db.workspacePageDao().getAll()
            val pageIndices = pages.withIndex().associate { (index, page) -> page.id to index }
            val widgets = db.widgetDao().all()
            val reserved = LongArray(MAX_WORKSPACE_PAGES)
            for (widget in widgets) {
                val page = pageIndices[widget.pageId] ?: return@withTransaction GridResizeResult.TOO_MANY_ITEMS
                if (widgetCells(widget, previous) == null) return@withTransaction GridResizeResult.TOO_MANY_ITEMS
                val row = previous.rowOf(widget.cellIndex)
                val column = previous.columnOf(widget.cellIndex)
                if (row + widget.spanY > target.rows || column + widget.spanX > target.columns) {
                    return@withTransaction GridResizeResult.TOO_MANY_ITEMS
                }
                for (y in row until row + widget.spanY) {
                    for (x in column until column + widget.spanX) {
                        val bit = 1L shl (y * target.columns + x)
                        reserved[page] = reserved[page] or bit
                    }
                }
            }
            fun pageIndex(id: Long?): Int = if (id == null) -1 else pageIndices[id] ?: -1
            val placements = mutableListOf<GridPlacement>()
            for (item in dao.getAll()) {
                if (item.folderId == null && item.container != Container.DOCK.name) {
                    placements.add(GridPlacement(item.id, false, pageIndex(item.pageId), item.cellIndex, item.exactX, item.exactY))
                }
            }
            for (folder in folderDao.getAll()) {
                if (folder.container != Container.DOCK.name) {
                    placements.add(GridPlacement(folder.id, true, pageIndex(folder.pageId), folder.cellIndex, folder.exactX, folder.exactY))
                }
            }
            val neededPages = reflowWorkspaceGrid(previous, target, pages.size, placements, reserved)
                ?: return@withTransaction GridResizeResult.TOO_MANY_ITEMS
            if (workspacePreferences.layoutLocked) return@withTransaction GridResizeResult.LOCKED
            val pageIds = LongArray(neededPages)
            val lastRank = pages.lastOrNull()?.rank ?: -1
            for (index in pageIds.indices) {
                pageIds[index] = if (index < pages.size) pages[index].id else {
                    db.workspacePageDao().insert(WorkspacePageEntity(rank = lastRank + index - pages.lastIndex))
                }
            }
            for (placement in placements) {
                if (placement.page == placement.oldPage && placement.cell == placement.oldCell &&
                    placement.exactX == placement.oldX && placement.exactY == placement.oldY
                ) continue
                val pageId = pageIds[placement.page]
                if (placement.folder) folderDao.updateWorkspacePosition(placement.id, placement.cell, pageId, placement.exactX, placement.exactY)
                else dao.updateWorkspacePosition(placement.id, placement.cell, pageId, placement.exactX, placement.exactY)
            }
            for (widget in widgets) {
                val cell = previous.rowOf(widget.cellIndex) * target.columns + previous.columnOf(widget.cellIndex)
                db.widgetDao().updateCell(widget.id, cell)
            }
            gridDao.set(readDockGrid().copy(columnCount = target.columns, rowCount = target.rows, subgrid = target.subgrid))
            GridResizeResult.APPLIED
        }
    }

    /** Caller holds a Room transaction. */
    private suspend fun readWorkspaceState(): WorkspaceStateEntity {
        val state = stateDao.get() ?: return WorkspaceStateEntity()
        if (!state.legacySeedPending) return state
        return state.copy(seeded = prefs.getBoolean(KEY_SEEDED, false), legacySeedPending = false).also {
            stateDao.set(it)
        }
    }

    internal suspend fun acknowledgeDockRepair() = mutationMutex.withLock {
        db.withTransaction {
            val state = readWorkspaceState()
            if (state.dockRepairPending) stateDao.set(state.copy(dockRepairPending = false))
        }
    }

    /**
     * Whether the initial seeding already happened. Deliberately not derived from
     * table emptiness: a user who removed every icon must not get the default
     * layout restored by the next package event, and an upgrading install with an
     * existing layout must keep it.
     */
    suspend fun isSeeded(): Boolean = mutationMutex.withLock {
        db.withTransaction { readWorkspaceState().seeded }
    }

    private suspend fun hasWorkspaceContent(): Boolean =
        dao.getAll().isNotEmpty() || folderDao.getAll().isNotEmpty() || widgetDao.count() != 0

    internal suspend fun canOfferSetup(): Boolean = mutationMutex.withLock {
        db.withTransaction { setupStillAvailable() }
    }

    internal suspend fun initializeFreshSetupDefaults(): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (!setupStillAvailable()) return@withTransaction false
            val defaults = GridCanvas.FIRST_RUN_DEFAULT
            gridDao.set(readDockGrid().copy(
                columnCount = defaults.columns,
                rowCount = defaults.rows,
                subgrid = defaults.subgrid,
            ))
            true
        }
    }

    /** Caller holds the mutation mutex and the same transaction as any restore. */
    private suspend fun setupStillAvailable(): Boolean {
        if (!workspacePreferences.setupPending) return false
        val state = stateDao.get()
        if (state != null && state != WorkspaceStateEntity()) return false
        val page = db.workspacePageDao().getAll().singleOrNull() ?: return false
        // Fresh Room databases have one default page and no saved grid row.
        return page.id == DEFAULT_WORKSPACE_PAGE_ID && page.rank == 0 && gridDao.get() == null &&
            !hasWorkspaceContent() && db.drawerAppOverrideDao().getAll().isEmpty()
    }

    /**
     * Seeds a fresh install with [apps], or adopts a pre-existing layout without
     * touching it. The emptiness check runs under [mutationMutex] together with
     * both outcomes, so a pin placed before the first seed completes can neither
     * be wiped by a racing seed nor adopted-as-is without the flag: the layout it
     * creates is kept and marked as seeded. Returns true when the layout was
     * seeded, false when already initialized, adopted or awaiting setup.
     */
    suspend fun seedOrAdopt(apps: List<LauncherApp>, freshDockPackageOrder: (() -> List<String>?)? = null): Boolean = mutationMutex.withLock {
        db.withTransaction {
            val state = readWorkspaceState()
            if (state.initialized) return@withTransaction false
            if (state.seeded || hasWorkspaceContent()) {
                stateDao.set(state.copy(seeded = true, initialized = true))
                return@withTransaction false
            }
            if (workspacePreferences.setupPending) return@withTransaction false
            val firstPageId = db.workspacePageDao().getAll().first().id
            val geometry = readDockGrid()
            if (gridDao.get() == null) gridDao.set(geometry)
            val grid = geometry.toGrid()
            val freshDockOrder = if (grid == GridCanvas.FIRST_RUN_DEFAULT) freshDockPackageOrder?.invoke() else null
            val planned = if (freshDockOrder != null) {
                SeedPlanner.planFresh(
                    apps,
                    freshDockOrder,
                    personalProfileSerial = personalProfileSerial() ?: 0L,
                    grid = grid,
                    dockCapacity = geometry.dockCapacity,
                )
            } else {
                SeedPlanner.plan(apps, grid, geometry.dockCapacity)
            }
            dao.insertAll(planned.map {
                val entity = it.toEntity()
                if (entity.pageId != null && firstPageId != DEFAULT_WORKSPACE_PAGE_ID) {
                    entity.copy(pageId = firstPageId)
                } else {
                    entity
                }
            })
            stateDao.set(state.copy(seeded = true, initialized = true))
            true
        }
    }

    // Pages ----------------------------------------------------------------------

    internal suspend fun jumpPageChoices(): List<PageTarget> = mutationMutex.withLock {
        db.withTransaction {
            val pageDao = db.workspacePageDao()
            pageDao.getAll().map { page ->
                val generation = page.pageTargetGeneration.ifEmpty {
                    java.util.UUID.randomUUID().toString().also {
                        pageDao.updateTargetGeneration(page.id, it)
                    }
                }
                PageTarget(generation, page.id)
            }
        }
    }

    internal suspend fun bindJumpPage(gesture: GestureId?, target: PageTarget, expected: GestureBinding? = null): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (!target.isValid() ||
                target.generation != db.workspacePageDao().getById(target.pageId)?.pageTargetGeneration
            ) return@withTransaction false
            workspacePreferences.setJumpPageBinding(gesture, target, expected)
        }
    }

    internal suspend fun selectPageTarget(target: PageTarget, mainPageOnly: Boolean = false): Long? = mutationMutex.withLock {
        db.withTransaction {
            val state = readWorkspaceState()
            if (!target.isValid() ||
                target.generation != db.workspacePageDao().getById(target.pageId)?.pageTargetGeneration
            ) return@withTransaction null
            val destination = if (mainPageOnly && state.activePageId != state.mainPageId && db.workspacePageDao().getById(state.mainPageId) != null) state.mainPageId else target.pageId
            stateDao.set(state.copy(activePageId = destination))
            destination
        }
    }

    /**
     * Appends a new page after every existing one and returns its ID, or null when
     * [MAX_WORKSPACE_PAGES] pages already exist. The rank continues from the current
     * maximum, and the cap check runs before the insert under [mutationMutex], so
     * concurrent creations can neither exceed the cap nor produce equal ranks.
     */
    suspend fun createPage(): Long? = mutationMutex.withLock {
        db.withTransaction {
            val existing = db.workspacePageDao().getAll()
            if (existing.size >= MAX_WORKSPACE_PAGES) return@withTransaction null
            insertPageAfter(existing.lastOrNull())
        }
    }

    private suspend fun insertPageAfter(last: WorkspacePageEntity?): Long =
        db.workspacePageDao().insert(WorkspacePageEntity(rank = (last?.rank ?: -1) + 1))

    /** Removes an empty extra page without changing any other page or placement. */
    internal suspend fun removeEmptyPage(pageId: Long): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (!deleteEmptyExtraPage(pageId)) return@withTransaction false
            clearRemovedPageSelection(pageId)
            true
        }
    }

    /**
     * #176: after an item moves away from [pageId], drops the page when the
     * move emptied it. The default page and non-empty pages are kept.
     */
    internal suspend fun autoRemoveIfEmptied(pageId: Long) = removeEmptyPage(pageId)

    private suspend fun deleteEmptyExtraPage(pageId: Long): Boolean {
        val pages = db.workspacePageDao().getAll()
        if (pages.size <= 1 || pages.first().id == pageId || pageId == DEFAULT_WORKSPACE_PAGE_ID) return false
        if (pageId in pendingFolderUndoPages.values || pageId in pendingWidgetUndoPages.values) {
            deferredPageCleanup.add(pageId)
            return false
        }
        return db.workspacePageDao().deleteIfEmpty(pageId) != 0
    }

    /** Caller holds a Room transaction. */
    private suspend fun clearRemovedPageSelection(pageId: Long) {
        val state = readWorkspaceState()
        val firstPageId = db.workspacePageDao().getAll().firstOrNull()?.id ?: return
        val corrected = state.copy(
            activePageId = if (state.activePageId == pageId) firstPageId else state.activePageId,
            mainPageId = if (state.mainPageId == pageId) firstPageId else state.mainPageId,
        )
        if (corrected != state) stateDao.set(corrected)
    }

    private suspend fun finishDeferredPageCleanup(pageId: Long) {
        if (pageId in pendingFolderUndoPages.values || pageId in pendingWidgetUndoPages.values || pageId !in deferredPageCleanup) return
        db.withTransaction {
            if (deleteEmptyExtraPage(pageId)) clearRemovedPageSelection(pageId)
        }
        deferredPageCleanup.remove(pageId)
    }

    internal suspend fun finishFolderUndo(removed: RemovedFolder) = mutationMutex.withLock {
        if (!pendingRemovedFolders.remove(removed.folder.id, removed)) return@withLock
        val pageId = removed.folder.pageId ?: return@withLock
        if (pendingFolderUndoPages[removed.folder.id] == pageId) {
            pendingFolderUndoPages.remove(removed.folder.id)
            finishDeferredPageCleanup(pageId)
        }
    }

    internal suspend fun finishWidgetUndo(widget: WidgetEntity) = mutationMutex.withLock {
        val pageId = widget.pageId
        if (pendingWidgetUndoPages[widget.id] == pageId) {
            pendingWidgetUndoPages.remove(widget.id)
            finishDeferredPageCleanup(pageId)
        }
    }

    internal suspend fun pageExists(pageId: Long): Boolean = mutationMutex.withLock { db.workspacePageDao().getById(pageId) != null }

    internal suspend fun repairPageSelections(): Long = mutationMutex.withLock {
        db.withTransaction { repairPageSelections(db.workspacePageDao().getAll().map { it.id }).mainPageId }
    }

    /** Moves a page to its new display index, shifting the pages in between. */
    internal suspend fun reorderPage(pageId: Long, destinationIndex: Int, displayedOrder: List<Long>): Boolean =
        mutationMutex.withLock {
            val sourceIndex = displayedOrder.indexOf(pageId)
            if (sourceIndex <= 0 || pageId == DEFAULT_WORKSPACE_PAGE_ID ||
                destinationIndex !in 1..displayedOrder.lastIndex || destinationIndex == sourceIndex
            ) return@withLock false

            val pageDao = db.workspacePageDao()
            val pages = db.workspacePageDao().getAll()
            // The chooser names positions, so reject a choice from an older order.
            if (pages.size != displayedOrder.size || pages.indices.any { pages[it].id != displayedOrder[it] }) {
                return@withLock false
            }

            db.withTransaction {
                val step = if (destinationIndex > sourceIndex) 1 else -1
                var index = sourceIndex
                while (index != destinationIndex) {
                    val next = index + step
                    pageDao.updateRank(pages[next].id, pages[index].rank)
                    index = next
                }
                pageDao.updateRank(pageId, pages[destinationIndex].rank)
            }
            true
        }

    /** The page selected in the last session; the first page until one is stored. */
    suspend fun savedActivePageId(): Long = stateDao.get()?.activePageId
        ?: db.workspacePageDao().getAll().firstOrNull()?.id ?: DEFAULT_WORKSPACE_PAGE_ID

    /** #184: the page the Home press, a launcher start and a restart open. */
    suspend fun mainPageId(): Long = stateDao.get()?.mainPageId
        ?: db.workspacePageDao().getAll().firstOrNull()?.id ?: DEFAULT_WORKSPACE_PAGE_ID

    private suspend fun repairPageSelections(pageIds: List<Long>): WorkspaceStateEntity {
        val state = readWorkspaceState()
        val fallback = pageIds.firstOrNull() ?: DEFAULT_WORKSPACE_PAGE_ID
        val corrected = state.copy(
            mainPageId = state.mainPageId.takeIf { it in pageIds } ?: fallback,
            activePageId = state.activePageId.takeIf { it in pageIds } ?: fallback,
        )
        if (corrected != state) stateDao.set(corrected)
        return corrected
    }

    internal suspend fun selectMainPage(): Long? = mutationMutex.withLock {
        db.withTransaction {
            val pageIds = db.workspacePageDao().getAll().map { it.id }
            if (pageIds.isEmpty()) return@withTransaction null
            val state = repairPageSelections(pageIds)
            if (state.activePageId != state.mainPageId) {
                stateDao.set(state.copy(activePageId = state.mainPageId))
            }
            state.mainPageId
        }
    }

    /** #184: makes [pageId] the main page; false when the page does not exist. */
    suspend fun setMainPage(pageId: Long): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (db.workspacePageDao().getById(pageId) == null) return@withTransaction false
            val state = readWorkspaceState()
            stateDao.set(state.copy(mainPageId = pageId))
            true
        }
    }

    /** Persists [pageId] as the selected page; returns false when it does not exist. */
    suspend fun selectPage(pageId: Long): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (db.workspacePageDao().getById(pageId) == null) return@withTransaction false
            val state = readWorkspaceState()
            stateDao.set(state.copy(activePageId = pageId))
            true
        }
    }

    private fun widgetMutationAllowed(access: FolderRenameAccess?, generation: Long): Boolean =
        if (access == null) !layoutEditingLocked()
        else access.permits(generation, workspacePreferences.layoutLocked)

    private fun shortcutMutationAllowed(source: ShortcutDragSource?): Boolean =
        source?.permits(workspacePreferences.layoutLocked) ?: !workspacePreferences.layoutLocked

    internal suspend fun commitWidget(
        widget: WidgetEntity,
        access: FolderRenameAccess? = null,
        generation: Long = 0L,
    ): Boolean = commitWidgetInternal(widget, null, null, access, generation)

    internal suspend fun commitWidget(
        widget: WidgetEntity,
        replacement: WidgetEntity?,
        expectedGrid: GridCanvas? = null,
    ): Boolean = commitWidgetInternal(widget, replacement, expectedGrid, null, 0L)

    private suspend fun commitWidgetInternal(
        widget: WidgetEntity,
        replacement: WidgetEntity?,
        expectedGrid: GridCanvas?,
        access: FolderRenameAccess?,
        generation: Long,
    ): Boolean = mutationMutex.withLock {
        try {
            db.withTransaction {
                if (!widgetMutationAllowed(access, generation)) return@withTransaction false
                val grid = readGrid()
                if (expectedGrid != null && expectedGrid != grid) return@withTransaction false
                val widgets = db.widgetDao().all()
                if (replacement != null && widgets.none { it == replacement }) return@withTransaction false
                val existing = widgets.firstOrNull { it.appWidgetId == widget.appWidgetId }
                if (replacement == null && existing != null) return@withTransaction existing == widget.copy(id = existing.id) &&
                    (widget.id == 0L || widget.id == existing.id)
                if (widgets.any { it.id != replacement?.id && (it.appWidgetId == widget.appWidgetId || (widget.id != 0L && it.id == widget.id)) }) return@withTransaction false
                if (db.workspacePageDao().getById(widget.pageId) == null) return@withTransaction false
                if (!widgetFits(widget, grid, replacement?.id, workspacePreferences.widgetOverlapOnPlacement)) return@withTransaction false
                if (!widgetMutationAllowed(access, generation)) return@withTransaction false
                if (replacement != null) db.widgetDao().deleteById(replacement.id)
                db.widgetDao().insert(widget)
                if (!widgetMutationAllowed(access, generation)) throw WidgetPlacementLockRevoked()
                true
            }
        } catch (_: WidgetPlacementLockRevoked) {
            false
        }
    }

    internal suspend fun updateWidgetPlacement(
        expected: WidgetEntity,
        cellIndex: Int,
        spanX: Int,
        spanY: Int,
        access: FolderRenameAccess? = null,
        generation: Long = 0L,
    ): Boolean = mutationMutex.withLock {
        try {
            db.withTransaction {
                if (!widgetMutationAllowed(access, generation)) return@withTransaction false
                val current = db.widgetDao().all().firstOrNull { it.id == expected.id }
                if (current != expected || db.workspacePageDao().getById(expected.pageId) == null) {
                    return@withTransaction false
                }
                val updated = expected.copy(cellIndex = cellIndex, spanX = spanX, spanY = spanY)
                val allowOverlap = if (spanX != expected.spanX || spanY != expected.spanY) {
                    workspacePreferences.widgetOverlapOnResize
                } else {
                    workspacePreferences.widgetOverlapOnPlacement
                }
                if (!widgetFits(updated, readGrid(), expected.id, allowOverlap)) return@withTransaction false
                if (!widgetMutationAllowed(access, generation)) return@withTransaction false
                db.widgetDao().updateCell(expected.id, cellIndex)
                db.widgetDao().updateSpan(expected.id, spanX, spanY)
                if (!widgetMutationAllowed(access, generation)) throw WidgetPlacementLockRevoked()
                true
            }
        } catch (_: WidgetPlacementLockRevoked) {
            false
        }
    }

    internal suspend fun removeWidget(
        expected: WidgetEntity,
        access: FolderRenameAccess? = null,
        generation: Long = 0L,
    ): Boolean = mutationMutex.withLock {
        withContext(NonCancellable) {
            val removed = try {
                db.withTransaction {
                    if (!widgetMutationAllowed(access, generation) ||
                        db.widgetDao().all().firstOrNull { it.id == expected.id } != expected
                    ) return@withTransaction false
                    db.widgetDao().deleteById(expected.id)
                    if (!widgetMutationAllowed(access, generation)) throw WidgetPlacementLockRevoked()
                    true
                }
            } catch (_: WidgetPlacementLockRevoked) {
                false
            }
            if (removed) pendingWidgetUndoPages[expected.id] = expected.pageId
            removed
        }
    }

    internal suspend fun findWidgetCell(pageId: Long, spanX: Int, spanY: Int, expectedGrid: GridCanvas? = null): Int? = mutationMutex.withLock {
        if (layoutEditingLocked() || db.workspacePageDao().getById(pageId) == null) return@withLock null
        val grid = readGrid()
        if (expectedGrid != null && expectedGrid != grid) return@withLock null
        val occupied = occupiedCells(dao.getAll(), folderDao.getAll(), pageId)
        if (layoutEditingLocked()) return@withLock null
        (0 until grid.capacity).firstOrNull { cell ->
            val mask = grid.rectangleMask(cell, spanX, spanY)
            mask != null && occupied.none { mask and (1L shl it) != 0L }
        } ?: if (workspacePreferences.widgetOverlapOnPlacement) {
            (0 until grid.capacity).firstOrNull { grid.rectangleMask(it, spanX, spanY) != null }
        } else null
    }

    internal suspend fun canReplaceWidget(widget: WidgetEntity, expectedGrid: GridCanvas? = null): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (layoutEditingLocked()) return@withTransaction false
            val grid = readGrid()
            if (expectedGrid != null && expectedGrid != grid) return@withTransaction false
            if (db.widgetDao().all().none { it == widget } || db.workspacePageDao().getById(widget.pageId) == null) return@withTransaction false
            widgetFits(widget, grid, widget.id, workspacePreferences.widgetOverlapOnPlacement) && !layoutEditingLocked()
        }
    }

    internal suspend fun moveOrResizeWidget(widget: WidgetEntity, cell: Int, spanX: Int, spanY: Int): Boolean =
        updateWidgetPlacement(widget, cell, spanX, spanY)

    internal suspend fun removeConfirmedWidget(widget: WidgetEntity): Boolean = mutationMutex.withLock {
        db.withTransaction {
            val row = db.widgetDao().all().firstOrNull {
                it.id == widget.id && it.appWidgetId == widget.appWidgetId && it.ownerToken == widget.ownerToken &&
                    it.providerPackage == widget.providerPackage && it.providerClass == widget.providerClass && it.userSerial == widget.userSerial
            } ?: return@withTransaction false
            db.widgetDao().deleteById(row.id)
            true
        }
    }

    internal suspend fun restoreWidget(widget: WidgetEntity): Boolean = mutationMutex.withLock {
        val restored = db.withTransaction {
            if (layoutEditingLocked() || db.workspacePageDao().getById(widget.pageId) == null) return@withTransaction false
            val grid = readGrid()
            if (db.widgetDao().all().any { it.id == widget.id || it.appWidgetId == widget.appWidgetId }) return@withTransaction false
            if (!widgetFits(widget, grid, null, workspacePreferences.widgetOverlapOnPlacement) || layoutEditingLocked()) return@withTransaction false
            db.widgetDao().insert(widget)
            true
        }
        if (restored && pendingWidgetUndoPages[widget.id] == widget.pageId) {
            pendingWidgetUndoPages.remove(widget.id)
            if (widget.pageId !in pendingFolderUndoPages.values && widget.pageId !in pendingWidgetUndoPages.values) {
                deferredPageCleanup.remove(widget.pageId)
            }
        }
        restored
    }

    /** Places the app into the first free grid cell (folder cells are occupied). */
    suspend fun addToWorkspace(
        app: LauncherApp,
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
    ): Boolean = mutationMutex.withLock {
        if (app.key.legacyId != null || db.workspacePageDao().getById(pageId) == null) return@withLock false
        val occupied = occupiedCells(dao.getAll(), folderDao.getAll(), pageId)
        val cell = readGrid().firstFreeCell(occupied) ?: return@withLock false
        if (layoutEditingLocked()) return@withLock false
        insertWorkspaceApp(app, cell, pageId)
        true
    }

    /** Auto-pins only to the selected page, without moving or duplicating existing items. */
    internal suspend fun pinNewlyInstalledApp(app: LauncherApp): Unit = mutationMutex.withLock {
        if (!allowsAutomaticPlacement()) return@withLock
        var pageId = savedActivePageId()
        if (db.workspacePageDao().getById(pageId) == null) {
            repairPageSelections(db.workspacePageDao().getAll().map { it.id })
            pageId = savedActivePageId()
            if (db.workspacePageDao().getById(pageId) == null) return@withLock
        }
        val items = dao.getAll()
        // An ordinary app row blocks the auto-pin; the package's saved action
        // pins do not — the fresh app itself must still be placed.
        if (items.any {
                it.shortcutId == null && it.legacyId == null && it.packageName == app.key.packageName && it.userSerial == app.key.userSerial
            }
        ) {
            return@withLock
        }
        val cell = readGrid().firstFreeCell(occupiedCells(items, folderDao.getAll(), pageId)) ?: return@withLock
        // Settings can change while Room reads are suspended.
        if (allowsAutomaticPlacement()) insertWorkspaceApp(app, cell, pageId)
    }

    private fun allowsAutomaticPlacement(): Boolean =
        !workspacePreferences.setupPending && workspacePreferences.pinNewApps && !workspacePreferences.layoutLocked

    private suspend fun insertWorkspaceApp(app: LauncherApp, cell: Int, pageId: Long) {
        dao.insert(pinEntity(app.key, Container.WORKSPACE, cell, pageId = pageId, publisherLabel = actionPinLabel(app)))
    }

    /**
     * The publisher label an action pin caches at creation time; ordinary app
     * pins keep no cached label. Reads the canonical [LauncherApp.publisherLabel]
     * so copying a renamed (already projected) pin persists the publisher's
     * name, never the user's visible override.
     */
    private fun actionPinLabel(app: LauncherApp): String? = if (app.key.shortcutId != null) app.publisherLabel else null

    private fun pinEntity(
        key: AppKey,
        container: Container,
        cellIndex: Int,
        pageId: Long? = null,
        folderId: Long? = null,
        publisherLabel: String? = null,
    ): WorkspaceItemEntity =
        WorkspaceItem(
            id = 0,
            key = key,
            container = container,
            cellIndex = cellIndex,
            folderId = folderId,
            pageId = pageId,
            shortcutLabel = publisherLabel,
        ).toEntity()

    /** Reads the selected pin and destinations from the same layout snapshot. */
    internal suspend fun pageMoveOptions(key: AppKey, cell: Int, pageId: Long): PageMoveOptions? =
        mutationMutex.withLock {
            val items = dao.getAll()
            val source = workspacePinAt(items, key, pageId, cell) ?: return@withLock null
            PageMoveOptions(source.id, pageMoveTargets(pageId, items, folderDao.getAll(), source.cellIndex, source.exactX, source.exactY))
        }

    /** Moves the same pin into the first free cell, without changing the selected page. */
    internal suspend fun movePinToPage(
        pinId: Long, cell: Int, pageId: Long, destinationId: Long, expectedSource: ShortcutDragSource? = null,
    ): PageMoveResult = mutationMutex.withLock {
        try {
            db.withTransaction {
                if (!shortcutMutationAllowed(expectedSource) || pageId == destinationId ||
                    db.workspacePageDao().getById(destinationId) == null
                ) return@withTransaction PageMoveResult.UNAVAILABLE
                val items = dao.getAll()
                val source = items.firstOrNull {
                    it.id == pinId && it.isOnPage(pageId) && it.cellIndex == cell &&
                        (expectedSource == null || (expectedSource.pinId == pinId && expectedSource.cell == cell &&
                            expectedSource.pageId == pageId && it.hasKey(expectedSource.key)))
                } ?: return@withTransaction PageMoveResult.UNAVAILABLE
                val folders = folderDao.getAll()
                val preserve = source.exactX != null && positionIsFree(items, folders, destinationId,
                    source.cellIndex, source.exactX, source.exactY)
                val destinationCell = if (preserve) source.cellIndex else
                    readGrid().firstFreeCell(occupiedCells(items, folders, destinationId))
                        ?: return@withTransaction PageMoveResult.FULL
                if (!shortcutMutationAllowed(expectedSource)) return@withTransaction PageMoveResult.UNAVAILABLE
                dao.updatePlacement(source.id, Container.WORKSPACE.name, destinationCell, destinationId,
                    source.exactX.takeIf { preserve }, source.exactY.takeIf { preserve })
                if (!shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                PageMoveResult.MOVED
            }
        } catch (_: PinEditLockRevoked) {
            PageMoveResult.UNAVAILABLE
        }
    }

    /**
     * Move the same pin from its exact source placement to an empty cell on an
     * existing page after an edge preview. Never substitute another cell or
     * another copy of the pin. This also accepts a preview back on the origin.
     */
    internal suspend fun moveWorkspacePinToCell(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        destinationPageId: Long,
        destinationCell: Int,
    ): Boolean = mutationMutex.withLock {
        if (workspacePreferences.layoutLocked) return@withLock false
        val items = dao.getAll()
        val source = items.firstOrNull { it.id == pinId && it.isOnPage(sourcePageId) && it.cellIndex == sourceCell }
            ?: return@withLock false
        if (destinationPageId != sourcePageId && db.workspacePageDao().getById(destinationPageId) == null) {
            return@withLock false
        }
        if (!readGrid().isValidCell(destinationCell) ||
            !positionIsFree(items, folderDao.getAll(), destinationPageId, destinationCell, null, null, excludedItemId = source.id)
        ) {
            return@withLock false
        }
        // Settings can change while the reads above are suspended.
        if (workspacePreferences.layoutLocked) return@withLock false
        dao.updatePlacement(source.id, Container.WORKSPACE.name, destinationCell, destinationPageId)
        true
    }

    /** Materializes a trailing drag preview and moves the exact regular pin in one commit. */
    internal suspend fun appendPageWithWorkspacePin(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        afterPageId: Long,
        destinationCell: Int,
        grid: GridCanvas,
    ): Long? = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked || !grid.isValidCell(destinationCell) ||
                !dao.hasRegularWorkspacePin(pinId, sourcePageId, sourceCell)
            ) return@withTransaction null
            val destinationPageId = insertPageForPreview(afterPageId, grid) ?: return@withTransaction null
            dao.updateWorkspacePosition(pinId, destinationCell, destinationPageId)
            destinationPageId
        }
    }

    /** Appends and promotes the exact member, resolving its source folder in the same commit. */
    internal suspend fun appendPageWithFolderMember(
        pinId: Long,
        folderId: Long,
        sourcePageId: Long?,
        afterPageId: Long,
        destinationCell: Int,
        grid: GridCanvas,
    ): Long? = mutationMutex.withLock {
        db.withTransaction {
            val folder = folderDao.getById(folderId)
            if (workspacePreferences.layoutLocked || !grid.isValidCell(destinationCell) ||
                !dao.hasFolderMember(pinId, folderId) || folder == null || folder.pageId != sourcePageId
            ) return@withTransaction null
            val destinationPageId = insertPageForPreview(afterPageId, grid) ?: return@withTransaction null
            promoteMemberToWorkspace(pinId, destinationCell, destinationPageId, folderId)
            destinationPageId
        }
    }

    /** Appends a page and moves the exact closed folder in one commit; its member rows stay as they are. */
    internal suspend fun appendPageWithFolder(
        folderId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        afterPageId: Long,
        destinationCell: Int,
        grid: GridCanvas,
    ): Long? = mutationMutex.withLock {
        db.withTransaction {
            val source = folderDao.getById(folderId)
            if (workspacePreferences.layoutLocked || !grid.isValidCell(destinationCell) || source == null ||
                source.pageId != sourcePageId || source.cellIndex != sourceCell
            ) return@withTransaction null
            val destinationPageId = insertPageForPreview(afterPageId, grid) ?: return@withTransaction null
            folderDao.updateWorkspacePosition(folderId, destinationCell, destinationPageId)
            destinationPageId
        }
    }

    internal suspend fun appendPageWithWorkspacePinAtPosition(
        pinId: Long, sourcePageId: Long, sourceCell: Int, sourceExactX: Float?, sourceExactY: Float?,
        afterPageId: Long, x: Float, y: Float, grid: GridCanvas,
    ): Long? = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction null
            val cell = grid.cellForPosition(x, y) ?: return@withTransaction null
            val source = dao.getAll().firstOrNull {
                it.id == pinId && it.isOnPage(sourcePageId) && it.cellIndex == sourceCell &&
                    it.exactX == sourceExactX && it.exactY == sourceExactY
            } ?: return@withTransaction null
            val pageId = insertPageForPreview(afterPageId, grid) ?: return@withTransaction null
            val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
            dao.updateWorkspacePosition(source.id, cell, pageId, x.takeIf { fractional }, y.takeIf { fractional })
            pageId
        }
    }

    internal suspend fun appendPageWithFolderAtPosition(
        folder: Folder, afterPageId: Long, x: Float, y: Float, grid: GridCanvas,
    ): Long? = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction null
            val cell = grid.cellForPosition(x, y) ?: return@withTransaction null
            val source = folderDao.getAll().atPlacement(folder) ?: return@withTransaction null
            val pageId = insertPageForPreview(afterPageId, grid) ?: return@withTransaction null
            val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
            folderDao.update(source.copy(container = Container.WORKSPACE.name, pageId = pageId,
                cellIndex = cell, exactX = x.takeIf { fractional }, exactY = y.takeIf { fractional }))
            pageId
        }
    }

    internal suspend fun appendPageWithFolderMemberAtPosition(
        pinId: Long, folderId: Long, sourcePageId: Long?, afterPageId: Long,
        x: Float, y: Float, grid: GridCanvas,
    ): Long? = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction null
            val cell = grid.cellForPosition(x, y) ?: return@withTransaction null
            val folder = folderDao.getById(folderId) ?: return@withTransaction null
            if (folder.pageId != sourcePageId || !dao.hasFolderMember(pinId, folderId)) return@withTransaction null
            val pageId = insertPageForPreview(afterPageId, grid) ?: return@withTransaction null
            val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
            promoteMemberToWorkspace(pinId, cell, pageId, folderId, x.takeIf { fractional }, y.takeIf { fractional })
            pageId
        }
    }

    internal suspend fun appendPageWithDockPinAtPosition(
        pinId: Long, afterPageId: Long, x: Float, y: Float, grid: GridCanvas, sourceSlot: Int? = null,
    ): Long? = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction null
            val cell = grid.cellForPosition(x, y) ?: return@withTransaction null
            val source = dao.getAll().firstOrNull { it.isDockPin(pinId) } ?: return@withTransaction null
            if (sourceSlot != null && source.cellIndex != sourceSlot) return@withTransaction null
            val pageId = insertPageForPreview(afterPageId, grid) ?: return@withTransaction null
            val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
            dao.updatePlacement(source.id, Container.WORKSPACE.name, cell, pageId, x.takeIf { fractional }, y.takeIf { fractional })
            pageId
        }
    }

    internal suspend fun appendPageWithDrawerAppAtPosition(
        app: LauncherApp, afterPageId: Long, x: Float, y: Float, grid: GridCanvas,
        desiredIds: (suspend (Set<String>) -> Boolean)? = null,
        expectedSource: ShortcutDragSource? = null,
    ): Long? = mutationMutex.withLock {
        if (!shortcutMutationAllowed(expectedSource)) return@withLock null
        val cell = grid.cellForPosition(x, y) ?: return@withLock null
        val pages = db.workspacePageDao().getAll()
        if (readGrid() != grid || pages.size >= MAX_WORKSPACE_PAGES || pages.lastOrNull()?.id != afterPageId ||
            !shortcutMutationAllowed(expectedSource)
        ) return@withLock null
        var newPageId: Long? = null
        val committed = commitSubgridFolderDrop(app, SubgridFolderDropSource.Drawer, desiredIds, expectedSource) {
            db.withTransaction {
                val pageId = insertPageForPreview(afterPageId, grid, expectedSource) ?: return@withTransaction false
                val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
                dao.insert(
                    pinEntity(app.key, Container.WORKSPACE, cell, pageId = pageId, publisherLabel = actionPinLabel(app))
                        .copy(exactX = x.takeIf { fractional }, exactY = y.takeIf { fractional }),
                )
                if (expectedSource != null && !shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                newPageId = pageId
                true
            }
        }
        if (committed) newPageId else null
    }

    /** Under the mutation lock and transaction, materialize only the still-current trailing preview. */
    private suspend fun insertPageForPreview(afterPageId: Long, grid: GridCanvas, expectedSource: ShortcutDragSource? = null): Long? {
        val pages = db.workspacePageDao().getAll()
        val last = pages.lastOrNull() ?: return null
        if (pages.size >= MAX_WORKSPACE_PAGES || last.id != afterPageId || readGrid() != grid ||
            !shortcutMutationAllowed(expectedSource)
        ) return null
        return insertPageAfter(last)
    }

    /** Reads eligible destinations only if the selected folder is still in its source cell. */
    internal suspend fun folderPageMoveOptions(folder: Folder): PageMoveOptions? = mutationMutex.withLock {
        val pageId = folder.pageId ?: return@withLock null
        val folders = folderDao.getAll()
        val source = folders.atPlacement(folder) ?: return@withLock null
        PageMoveOptions(source.id, pageMoveTargets(pageId, dao.getAll(), folders, source.cellIndex, source.exactX, source.exactY))
    }

    /** Changes only the folder's placement; its members still belong to the same folder ID. */
    internal suspend fun moveFolderToPage(folder: Folder, destinationId: Long): PageMoveResult =
        mutationMutex.withLock {
            if (folder.container != Container.WORKSPACE || folder.pageId == null ||
                folder.pageId == destinationId || db.workspacePageDao().getById(destinationId) == null
            ) {
                return@withLock PageMoveResult.UNAVAILABLE
            }
            val folders = folderDao.getAll()
            val source = folders.atPlacement(folder) ?: return@withLock PageMoveResult.UNAVAILABLE
            val items = dao.getAll()
            val preserve = source.exactX != null && positionIsFree(items, folders, destinationId, source.cellIndex, source.exactX, source.exactY)
            val destinationCell = if (preserve) source.cellIndex else
                readGrid().firstFreeCell(occupiedCells(items, folders, destinationId))
                    ?: return@withLock PageMoveResult.FULL
            folderDao.updateWorkspacePosition(source.id, destinationCell, destinationId, source.exactX.takeIf { preserve }, source.exactY.takeIf { preserve })
            PageMoveResult.MOVED
        }

    /** Changes only the dragged folder's placement on an existing page. */
    internal suspend fun moveFolderToCell(
        folder: Folder,
        pageId: Long,
        cell: Int,
        grid: GridCanvas,
    ): Boolean = mutationMutex.withLock {
        val sourcePageId = folder.pageId ?: return@withLock false
        // The caller's placement is matched literally: a stale drag source
        // (the UI always refreshes between drags) must not teleport the
        // folder — the move rejects instead (the stale-drop safety the
        // PagesTest suite asserts).
        if (workspacePreferences.layoutLocked || !grid.isValidCell(cell) ||
            (pageId == folder.pageId && cell == folder.cellIndex && folder.exactX == null && folder.exactY == null) || readGrid() != grid ||
            workspacePreferences.layoutLocked
        ) return@withLock false
        val items = dao.getAll()
        val folders = folderDao.getAll()
        if (folders.atPlacement(folder) == null || db.workspacePageDao().getById(pageId) == null) return@withLock false
        if (pageId == sourcePageId && cell == folder.cellIndex) {
            if (!positionIsFree(items, folders, pageId, cell, null, null, excludedFolderId = folder.id)) return@withLock false
            folderDao.updateWorkspacePosition(folder.id, cell, pageId)
            return@withLock true
        }
        val widgets = db.widgetDao().forPage(pageId)
        // #169: displace a top-level pin at the destination to the nearest free cell.
        val occupant = items.firstOrNull {
            it.container == Container.WORKSPACE.name && it.folderId == null &&
                it.pageId == pageId && it.cellIndex == cell
        }
        val occupied = buildSet {
            for (item in items) {
                if (item.id != occupant?.id && item.isOnPage(pageId)) {
                    val cells = grid.coveredCells(item.cellIndex, item.exactX, item.exactY)
                    if (cells.isEmpty()) return@withLock false
                    addAll(cells)
                }
            }
            for (placedFolder in folders) {
                if (placedFolder.id != folder.id && placedFolder.container != Container.DOCK.name && placedFolder.pageId == pageId) {
                    val cells = grid.coveredCells(placedFolder.cellIndex, placedFolder.exactX, placedFolder.exactY)
                    if (cells.isEmpty()) return@withLock false
                    addAll(cells)
                }
            }
            for (widget in widgets) {
                addAll(widgetCells(widget, grid) ?: return@withLock false)
            }
        }
        if (cell in occupied) return@withLock false
        if (occupant == null) return@withLock folderDao.moveToEmptyCell(folder.id, sourcePageId, folder.cellIndex, pageId, cell) == 1
        val pageCellCount = grid.rows * grid.columns
        var freeCell = -1
        for (step in 1 until pageCellCount) {
            val candidate = (cell + step) % pageCellCount
            if (candidate !in occupied) {
                freeCell = candidate
                break
            }
        }
        if (freeCell < 0) return@withLock false
        db.withTransaction {
            dao.updateCellIndex(occupant.id, freeCell)
            if (folderDao.moveToEmptyCell(folder.id, sourcePageId, folder.cellIndex, pageId, cell) != 1) {
                // Rolled back with the transaction; the drop is rejected.
                throw IllegalStateException("Folder placement lost its target cell")
            }
        }
        true
    }

    private fun List<FolderEntity>.atPlacement(folder: Folder): FolderEntity? =
        firstOrNull { it.id == folder.id && it.pageId == folder.pageId && it.cellIndex == folder.cellIndex && it.container == folder.container.name && it.exactX == folder.exactX && it.exactY == folder.exactY }

    private suspend fun pageMoveTargets(
        pageId: Long,
        items: List<WorkspaceItemEntity>,
        folders: List<FolderEntity>,
        sourceCell: Int,
        sourceExactX: Float?,
        sourceExactY: Float?,
    ): List<PageMoveTarget> = buildList {
        val grid = readGrid()
        db.workspacePageDao().getAll().forEachIndexed { index, page ->
            if (page.id != pageId &&
                ((sourceExactX != null && sourceExactY != null &&
                    positionIsFree(items, folders, page.id, sourceCell, sourceExactX, sourceExactY)) ||
                    grid.firstFreeCell(occupiedCells(items, folders, page.id)) != null)
            ) {
                add(PageMoveTarget(page.id, index + 1))
            }
        }
    }

    /** Includes unavailable apps and folders; folder members do not occupy dock slots. */
    private suspend fun dockSlots(): Map<Int, DockIdentity> {
        val pairs = dao.getAll().filter { it.container == Container.DOCK.name && it.folderId == null }
            .map { it.cellIndex to DockIdentity.App(it.id) } +
            folderDao.getAll().filter { it.container == Container.DOCK.name }
                .map { it.cellIndex to DockIdentity.Folder(it.id) }
        val slots = pairs.toMap()
        check(slots.size == pairs.size) { "Duplicate dock slots" }
        return slots
    }

    private suspend fun writeDockSlots(slots: Map<Int, DockIdentity>) {
        for ((slot, identity) in slots) {
            when (identity) {
                is DockIdentity.App -> dao.updateCellIndex(identity.id, slot)
                is DockIdentity.Folder -> folderDao.getById(identity.id)?.let {
                    folderDao.update(it.copy(cellIndex = slot))
                }
            }
        }
    }

    private suspend fun dockTargetIsCurrent(
        slots: Map<Int, DockIdentity>,
        slot: Int,
        expected: DockPlacementExpectation?,
    ): Boolean {
        if (expected == null) return true
        if (expected.slot != slot || slots[slot] != expected.occupant) return false
        val geometry = readDockGrid()
        return (expected.capacity == null || expected.capacity == geometry.dockCapacity) &&
            (expected.pageCount == null || expected.pageCount == geometry.dockPageCount)
    }

    suspend fun addToDock(app: LauncherApp): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (app.key.legacyId != null || workspacePreferences.layoutLocked) return@withTransaction false
            val geometry = readDockGrid()
            val occupied = dockSlots()
            val slot = (0 until geometry.dockPageCount).asSequence().flatMap { page ->
                (0 until geometry.dockCapacity).asSequence().map { column ->
                    DockPages.globalSlot(page, column, geometry.dockCapacity)
                }
            }.firstOrNull { it !in occupied } ?: return@withTransaction false
            if (workspacePreferences.layoutLocked) return@withTransaction false
            dao.insert(pinEntity(app.key, Container.DOCK, slot, publisherLabel = actionPinLabel(app)))
            true
        }
    }

    internal suspend fun copyWorkspacePinToDock(app: LauncherApp, source: ShortcutDragSource): DockMoveResult =
        mutationMutex.withLock {
            try {
                db.withTransaction {
                    val pageId = source.pageId ?: return@withTransaction DockMoveResult.SOURCE_MISSING
                    if (!shortcutMutationAllowed(source) || source.key != app.key || app.key.legacyId != null) {
                        return@withTransaction DockMoveResult.SOURCE_MISSING
                    }
                    val original = dao.getAll().firstOrNull {
                        it.id == source.pinId && it.isOnPage(pageId) &&
                            it.cellIndex == source.cell && it.hasKey(source.key)
                    } ?: return@withTransaction DockMoveResult.SOURCE_MISSING
                    if (dao.iconOverrideCharsExcluding(-1) + (original.iconOverride?.length ?: 0) > PIN_ICON_MAX_TOTAL_CHARS) {
                        return@withTransaction DockMoveResult.SOURCE_MISSING
                    }
                    val geometry = readDockGrid()
                    val slots = dockSlots()
                    val slot = (0 until geometry.dockPageCount).asSequence().flatMap { page ->
                        (0 until geometry.dockCapacity).asSequence().map { column ->
                            DockPages.globalSlot(page, column, geometry.dockCapacity)
                        }
                    }.firstOrNull { it !in slots } ?: return@withTransaction DockMoveResult.FULL
                    if (!shortcutMutationAllowed(source)) return@withTransaction DockMoveResult.SOURCE_MISSING
                    dao.insert(original.copy(id = 0, container = Container.DOCK.name, cellIndex = slot,
                        folderId = null, pageId = null, exactX = null, exactY = null))
                    if (!shortcutMutationAllowed(source)) throw PinEditLockRevoked()
                    DockMoveResult.MOVED
                }
            } catch (_: PinEditLockRevoked) {
                DockMoveResult.SOURCE_MISSING
            }
        }

    /** Unpins the exact shortcut; returns true only if this also removed its page. */
    internal suspend fun removeFromWorkspace(app: LauncherApp, cell: Int, pageId: Long = DEFAULT_WORKSPACE_PAGE_ID, expectedPinId: Long? = null): Boolean =
        mutationMutex.withLock {
            val key = app.key
            db.withTransaction {
                if (workspacePreferences.layoutLocked) return@withTransaction false
                val deleted = dao.deleteWorkspacePin(key.packageName, key.className, key.userSerial, key.shortcutId, pageId, cell, key.legacyId, expectedPinId)
                val pageRemoved = deleted != 0 && key.shortcutId == null && deleteEmptyExtraPage(pageId)
                if (pageRemoved) clearRemovedPageSelection(pageId)
                pageRemoved
            }
        }

    suspend fun removeFromDock(pinId: Long) = mutationMutex.withLock {
        if (!workspacePreferences.layoutLocked) dao.deleteDockPin(pinId)
    }

    // App actions -----------------------------------------------------------------

    internal suspend fun hasConfiguredToken(token: String): Boolean = mutationMutex.withLock {
        dao.hasConfiguredToken(token)
    }

    internal suspend fun configuredShortcutId(token: String, packageName: String, userSerial: Long): String? = mutationMutex.withLock {
        dao.getAll().firstOrNull { it.configuredToken == token && it.packageName == packageName && it.userSerial == userSerial }?.shortcutId
    }

    internal suspend fun pruneLegacySecrets(prune: (Set<String>) -> Unit) = mutationMutex.withLock {
        prune(dao.liveLegacyIds().toSet())
    }

    private fun ConfiguredShortcutAnchor.isCurrent(
        source: AppKey,
        pageId: Long,
        items: List<WorkspaceItemEntity>,
        folders: List<FolderEntity>,
    ): Boolean {
        val pin = items.firstOrNull { it.id == pinId && it.folderId == folderId && it.hasKey(source) } ?: return false
        val expectedPage = if (container == Container.WORKSPACE) pageId else null
        if (folderId == null) {
            return pin.container == container.name && pin.pageId == expectedPage && pin.cellIndex == cell
        }
        return folders.any {
            it.id == folderId && it.container == container.name && it.pageId == expectedPage &&
                it.cellIndex == cell && it.exactX == exactX && it.exactY == exactY
        }
    }

    private suspend fun configuredShortcutCell(
        source: AppKey, anchor: ConfiguredShortcutAnchor?, pageId: Long,
        item: WorkspaceItem, access: FolderRenameAccess, generation: Long,
        validate: () -> Boolean,
    ): Pair<AppActionPinResult, Int?> {
        if (!widgetMutationAllowed(access, generation) || !validate() ||
            db.workspacePageDao().getById(pageId) == null
        ) return AppActionPinResult.UNAVAILABLE to null
        if (source.shortcutId != null || source.legacyId != null ||
            item.key.packageName != source.packageName || item.key.className != source.className ||
            item.key.userSerial != source.userSerial ||
            item.legacyRecreate || (item.key.shortcutId == null) == (item.key.legacyId == null)
        ) return AppActionPinResult.UNAVAILABLE to null
        val items = dao.getAll()
        val folders = folderDao.getAll()
        if (anchor != null && !anchor.isCurrent(source, pageId, items, folders)) return AppActionPinResult.UNAVAILABLE to null
        val cell = readGrid().firstFreeCell(occupiedCells(items, folders, pageId))
            ?: return AppActionPinResult.FULL to null
        if (!widgetMutationAllowed(access, generation) || !validate()) return AppActionPinResult.UNAVAILABLE to null
        return AppActionPinResult.PINNED to cell
    }

    internal suspend fun checkConfiguredShortcut(
        source: AppKey, anchor: ConfiguredShortcutAnchor?, pageId: Long,
        item: WorkspaceItem, access: FolderRenameAccess, generation: Long,
        validate: () -> Boolean,
    ): AppActionPinResult = mutationMutex.withLock {
        db.withTransaction {
            configuredShortcutCell(source, anchor, pageId, item, access, generation, validate).first
        }
    }

    internal suspend fun placeConfiguredShortcut(
        source: AppKey, anchor: ConfiguredShortcutAnchor?, pageId: Long,
        item: WorkspaceItem, access: FolderRenameAccess, generation: Long,
        validate: () -> Boolean,
    ): AppActionPinResult = mutationMutex.withLock {
        try {
            db.withTransaction {
                val (status, cell) = configuredShortcutCell(source, anchor, pageId, item, access, generation, validate)
                if (status != AppActionPinResult.PINNED || cell == null) return@withTransaction status
                var entity = item.copy(id = 0, container = Container.WORKSPACE, cellIndex = cell, folderId = null, pageId = pageId).toEntity()
                item.swipeTarget?.let { target ->
                    entity = entity.copy(swipePackage = protectedAction(FolderAction.App(target))!!, swipeClass = null, swipeUserSerial = null)
                }
                item.swipeDownTarget?.let { target ->
                    entity = entity.copy(swipeDownPackage = protectedAction(FolderAction.App(target))!!, swipeDownClass = null, swipeDownUserSerial = null)
                }
                dao.insert(entity)
                if (!widgetMutationAllowed(access, generation) || !validate()) throw WidgetPlacementLockRevoked()
                AppActionPinResult.PINNED
            }
        } catch (_: WidgetPlacementLockRevoked) {
            AppActionPinResult.UNAVAILABLE
        } catch (_: ProtectedGestureWriteFailed) {
            AppActionPinResult.UNAVAILABLE
        } catch (_: android.database.SQLException) {
            AppActionPinResult.UNAVAILABLE
        } catch (_: IllegalStateException) {
            AppActionPinResult.UNAVAILABLE
        } catch (_: SecurityException) {
            AppActionPinResult.UNAVAILABLE
        }
    }

    /** Pins a published action in the first free cell, retaining existing copies and platform pins. */
    internal suspend fun pinAppAction(
        action: LauncherApp,
        pageId: Long,
        desiredIds: suspend (Set<String>) -> Boolean,
        expectedSource: ShortcutDragSource? = null,
    ): AppActionPinResult = mutationMutex.withLock {
        val key = action.key
        val shortcutId = key.shortcutId ?: return@withLock AppActionPinResult.UNAVAILABLE
        if (!shortcutMutationAllowed(expectedSource) || db.workspacePageDao().getById(pageId) == null ||
            !shortcutDragSourceCurrent(action, expectedSource)
        ) return@withLock AppActionPinResult.UNAVAILABLE

        if (expectedSource == null && dao.getAll().any {
                it.packageName == key.packageName && it.userSerial == key.userSerial && it.shortcutId == shortcutId
            }) return@withLock AppActionPinResult.ALREADY_PINNED
        val cell = readGrid().firstFreeCell(occupiedCells(dao.getAll(), folderDao.getAll(), pageId))
            ?: return@withLock AppActionPinResult.FULL
        val previousIds = shortcutIdsLocked(key.packageName, key.userSerial)
        withContext(NonCancellable) {
            try {
                if (!desiredIds(previousIds + shortcutId)) {
                    runCatching { desiredIds(previousIds) }
                    return@withContext AppActionPinResult.UNAVAILABLE
                }
                val committed = db.withTransaction {
                    if (!shortcutMutationAllowed(expectedSource) || db.workspacePageDao().getById(pageId) == null ||
                        !shortcutDragSourceCurrent(action, expectedSource) ||
                        cellIsOccupied(dao.getAll(), pageId, cell)
                    ) return@withTransaction false
                    dao.insert(pinEntity(key, Container.WORKSPACE, cell, pageId = pageId, publisherLabel = action.publisherLabel))
                    if (!shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                    true
                }
                if (!committed) {
                    runCatching { desiredIds(previousIds) }
                    return@withContext AppActionPinResult.UNAVAILABLE
                }
            } catch (_: Exception) {
                runCatching { desiredIds(previousIds) }
                return@withContext AppActionPinResult.UNAVAILABLE
            }
            AppActionPinResult.PINNED
        }
    }

    internal suspend fun pinAppActionAtPosition(
        action: LauncherApp,
        pageId: Long,
        x: Float,
        y: Float,
        desiredIds: suspend (Set<String>) -> Boolean,
        expectedToken: SubgridLayoutToken? = null,
        expectedSource: ShortcutDragSource? = null,
    ): AppActionPinResult = mutationMutex.withLock {
        val key = action.key
        val shortcutId = key.shortcutId ?: return@withLock AppActionPinResult.UNAVAILABLE
        if (!shortcutMutationAllowed(expectedSource) || db.workspacePageDao().getById(pageId) == null) {
            return@withLock AppActionPinResult.UNAVAILABLE
        }
        val grid = readGrid()
        val cell = grid.cellForPosition(x, y) ?: return@withLock AppActionPinResult.UNAVAILABLE
        if (expectedSource == null && dao.getAll().any {
                it.packageName == key.packageName && it.userSerial == key.userSerial && it.shortcutId == shortcutId
            }) return@withLock AppActionPinResult.ALREADY_PINNED
        val preview = db.withTransaction {
            planSubgridDisplacements(pageId, grid, x, y, null, null)
        } ?: return@withLock AppActionPinResult.FULL
        if (expectedToken != null && expectedToken != preview.token) return@withLock AppActionPinResult.UNAVAILABLE
        if (!shortcutDragSourceCurrent(action, expectedSource)) return@withLock AppActionPinResult.UNAVAILABLE
        val previousIds = shortcutIdsLocked(key.packageName, key.userSerial)
        withContext(NonCancellable) {
            try {
                if (!desiredIds(previousIds + shortcutId)) {
                    runCatching { desiredIds(previousIds) }
                    return@withContext AppActionPinResult.UNAVAILABLE
                }
                val committed = db.withTransaction {
                    if (!shortcutMutationAllowed(expectedSource) || db.workspacePageDao().getById(pageId) == null ||
                        readGrid() != grid || !shortcutDragSourceCurrent(action, expectedSource) ||
                        !displaceForSubgrid(pageId, grid, x, y, expectedToken = expectedToken, expectedSource = expectedSource)
                    ) return@withTransaction false
                    if (!shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                    val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
                    dao.insert(
                        pinEntity(key, Container.WORKSPACE, cell, pageId = pageId, publisherLabel = action.publisherLabel)
                            .copy(exactX = x.takeIf { fractional }, exactY = y.takeIf { fractional }),
                    )
                    if (expectedSource != null && !shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                    true
                }
                if (!committed) {
                    runCatching { desiredIds(previousIds) }
                    return@withContext AppActionPinResult.UNAVAILABLE
                }
            } catch (_: Exception) {
                runCatching { desiredIds(previousIds) }
                return@withContext AppActionPinResult.UNAVAILABLE
            }
            AppActionPinResult.PINNED
        }
    }

    // Called only while mutationMutex is held.
    private suspend fun shortcutIdsLocked(packageName: String, userSerial: Long): Set<String> =
        dao.shortcutIds(packageName, userSerial).toSet() + folderDao.getAll().flatMap { it.shortcutKeys(targetStore) }
            .filter { it.packageName == packageName && it.userSerial == userSerial }
            .mapNotNull { it.shortcutId }

    /**
     * Real snapshot of the pinned action IDs of one publisher package in one
     * profile, for syncing the platform pin set when saved pins are removed.
     */
    suspend fun shortcutIds(packageName: String, userSerial: Long): Set<String> = mutationMutex.withLock {
        shortcutIdsLocked(packageName, userSerial)
    }

    internal suspend fun shortcutPublishers(): Set<dev.vladon.vesna.launcher.platform.ShortcutPublisher> = mutationMutex.withLock {
        dao.getAll().asSequence()
            .filter { it.shortcutId != null }
            .map { dev.vladon.vesna.launcher.platform.ShortcutPublisher(it.packageName, it.userSerial) }
            .toSet() + folderDao.getAll().flatMap { it.shortcutKeys(targetStore) }.map { key ->
                dev.vladon.vesna.launcher.platform.ShortcutPublisher(key.packageName, key.userSerial)
            }
    }

    internal suspend fun hasUnresolvedLegacyGestureTargets(): Boolean = db.withTransaction {
        fun unresolvedPin(item: WorkspaceItemEntity): Boolean =
            unresolvedPinTarget(item.swipePackage, item.swipeClass, item.swipeUserSerial, item.legacyRecreate) ||
                unresolvedPinTarget(item.swipeDownPackage, item.swipeDownClass, item.swipeDownUserSerial, item.legacyRecreate)
        fun unresolvedFolder(folder: FolderEntity): Boolean =
            unresolvedFolderAction(folder.swipeUpAction, targetStore) ||
                unresolvedFolderAction(folder.swipeDownAction, targetStore) ||
                unresolvedFolderAction(folder.tapAction, targetStore)

        dao.getAll().any(::unresolvedPin) || folderDao.getAll().any(::unresolvedFolder) ||
            pendingRemovedFolders.values.any { removed ->
                unresolvedFolder(removed.folder) || removed.members.any(::unresolvedPin)
            }
    }

    /**
     * The stable row ID of the top-level pin for [key] still sitting at
     * ([pageId], [cell]), or null when the pin has moved or is gone.
     */
    internal suspend fun workspacePinId(key: AppKey, cell: Int, pageId: Long): Long? = mutationMutex.withLock {
        workspacePinAt(dao.getAll(), key, pageId, cell)?.id
    }

    internal suspend fun unresolvedPinGestures(pinId: Long): UnresolvedGestureState? = mutationMutex.withLock { dao.getById(pinId)?.let(::pinGestureState) }

    internal suspend fun unresolvedFolderGestures(folderId: Long): UnresolvedGestureState? = mutationMutex.withLock { folderDao.getById(folderId)?.let(::folderGestureState) }

    internal suspend fun pinForEdit(pinId: Long, cell: Int, pageId: Long?, key: AppKey, folderId: Long? = null): WorkspaceItem? = mutationMutex.withLock {
        if (folderId != null && (pageId != null || folderDao.getById(folderId) == null)) return@withLock null
        dao.getById(pinId)?.takeIf {
            it.id == pinId && it.hasKey(key) &&
                (if (folderId != null) it.folderId == folderId else it.cellIndex == cell && (if (pageId == null) it.isDockPin(pinId) else it.isOnPage(pageId)))
        }?.let { it.toDomain().copy(swipeTarget = it.resolvedSwipeTarget(), swipeDownTarget = it.resolvedSwipeDownTarget()) }
    }

    internal suspend fun editFolder(
        expected: Folder,
        title: String,
        swipeToOpen: Boolean,
        up: FolderAction,
        down: FolderAction,
        tap: FolderAction,
        access: FolderRenameAccess,
        generation: Long,
        expectedGestures: UnresolvedGestureState? = null,
        clearUnresolvedUp: Boolean = false,
        clearUnresolvedDown: Boolean = false,
        clearUnresolvedTap: Boolean = false,
        beforeSave: suspend (Map<ShortcutPublisher, Set<String>>) -> Boolean = { true },
        available: (AppKey) -> Boolean,
    ): Boolean = mutationMutex.withLock {
        if (up == FolderAction.FirstItem || down == FolderAction.FirstItem) return@withLock false
        if (clearUnresolvedUp && (expectedGestures?.up != true || up != FolderAction.None)) return@withLock false
        if (clearUnresolvedDown && (expectedGestures?.down != true || down != FolderAction.None)) return@withLock false
        if (clearUnresolvedTap && (expectedGestures?.tap != true || tap != FolderAction.None)) return@withLock false
        fun valid(action: FolderAction, previous: FolderAction): Boolean =
            action !is FolderAction.SnapshotPage && action.isValidFolderAction() &&
                (action == previous || action !is FolderAction.App || available(action.key))
        fun permitted(): Boolean = widgetMutationAllowed(access, generation) &&
            valid(up, expected.swipeUpAction) &&
            valid(down, expected.swipeDownAction) &&
            valid(tap, expected.tapAction) &&
            widgetMutationAllowed(access, generation)

        if (!permitted()) return@withLock false
        try {
            db.withTransaction {
                if (!permitted()) return@withTransaction false
                val row = folderDao.getAll().atPlacement(expected) ?: return@withTransaction false
                if (expectedGestures == null && (
                    (unresolvedFolderAction(row.swipeUpAction, targetStore) && up != expected.swipeUpAction) ||
                        (unresolvedFolderAction(row.swipeDownAction, targetStore) && down != expected.swipeDownAction) ||
                        (unresolvedFolderAction(row.tapAction, targetStore) && tap != expected.tapAction)
                    )) return@withTransaction false
                if (expectedGestures != null) {
                    val currentState = folderGestureState(row) ?: return@withTransaction false
                    if (!expectedGestures.matches(currentState)) return@withTransaction false
                }
                if (row.title != expected.title || row.swipeToOpen != expected.swipeToOpen ||
                    resolvedFolderAction(row.swipeUpAction, targetStore) != expected.swipeUpAction ||
                    resolvedFolderAction(row.swipeDownAction, targetStore) != expected.swipeDownAction ||
                    resolvedFolderAction(row.tapAction, targetStore, FolderAction.FirstItem) != expected.tapAction
                ) return@withTransaction false
                if (!permitted()) return@withTransaction false
                for ((action, previous) in listOf(up to expected.swipeUpAction, down to expected.swipeDownAction, tap to expected.tapAction)) {
                    if (action != previous && action is FolderAction.JumpToPage &&
                        (!action.target.isValid() || action.target.generation !=
                            db.workspacePageDao().getById(action.target.pageId)?.pageTargetGeneration)
                    ) return@withTransaction false
                }
                val publishers = (folderShortcutKeys(up, down, tap) - expected.shortcutKeys())
                    .map { ShortcutPublisher(it.packageName, it.userSerial) }
                    .toSet()
                val previousIds = publishers.associateWith { publisher ->
                    shortcutIdsLocked(publisher.packageName, publisher.userSerial)
                }
                if (!beforeSave(previousIds)) return@withTransaction false
                if (!permitted()) throw PinEditLockRevoked()
                folderDao.update(row.copy(
                    title = title,
                    swipeToOpen = swipeToOpen,
                    swipeUpAction = if (up == expected.swipeUpAction && !clearUnresolvedUp) row.swipeUpAction else protectedAction(up),
                    swipeDownAction = if (down == expected.swipeDownAction && !clearUnresolvedDown) row.swipeDownAction else protectedAction(down),
                    tapAction = if (tap == expected.tapAction && !clearUnresolvedTap) row.tapAction else protectedAction(tap, includeNone = true),
                ))
                if (!permitted()) throw PinEditLockRevoked()
                true
            }
        } catch (_: PinEditLockRevoked) {
            false
        } catch (_: ProtectedGestureWriteFailed) {
            false
        }
    }

    internal suspend fun editWorkspacePin(pinId: Long, cell: Int, pageId: Long?, source: AppKey, expectedTarget: AppKey?, target: AppKey?, changeLabel: Boolean, label: String?, expectedDownTarget: AppKey?, downTarget: AppKey?, access: FolderRenameAccess? = null, generation: Long = 0L, available: (AppKey) -> Boolean = { true }, sourceAvailable: () -> Boolean = { true }, expectedIcon: String? = null, icon: String? = null, changeIcon: Boolean = false, folderId: Long? = null, expectedGestures: UnresolvedGestureState? = null, clearUnresolvedUp: Boolean = false, clearUnresolvedDown: Boolean = false): Boolean = mutationMutex.withLock {
        if (clearUnresolvedUp && (expectedGestures?.up != true || target != null)) return@withLock false
        if (clearUnresolvedDown && (expectedGestures?.down != true || downTarget != null)) return@withLock false
        fun allowed(): Boolean = (if (access == null) {
            !workspacePreferences.layoutLocked
        } else {
            access.generation.get() == generation && access.allowed.get() &&
                (!workspacePreferences.layoutLocked || (access.sessionUnlocked.get() && access.powerManager?.isInteractive == true))
        }) && sourceAvailable()
        fun invalidTarget(target: AppKey?): Boolean = target != null && (target.shortcutId != null || target.legacyId != null || target.userSerial < 0 || target.packageName.isBlank() || target.className.isBlank())
        fun validTargets(): Boolean = (target == null || target == expectedTarget || available(target)) &&
            (downTarget == null || downTarget == expectedDownTarget || available(downTarget))
        if (!allowed() || invalidTarget(target) || invalidTarget(downTarget) || !validTargets() ||
            (changeIcon && (source.shortcutId != null || source.legacyId != null || (icon != null && parsePinIconOverride(icon) == null)))
        ) return@withLock false
        try {
            db.withTransaction {
                if (folderId != null && (pageId != null || folderDao.getById(folderId) == null)) return@withTransaction false
                val pin = dao.getById(pinId)?.takeIf { it.id == pinId && it.hasKey(source) && (if (folderId != null) it.folderId == folderId && it.cellIndex == cell else it.cellIndex == cell && (if (pageId == null) it.isDockPin(pinId) else it.isOnPage(pageId))) } ?: return@withTransaction false
                if (pin.legacyRecreate && (target != null || downTarget != null)) return@withTransaction false
                if (expectedGestures == null && (
                    (unresolvedPinTarget(pin.swipePackage, pin.swipeClass, pin.swipeUserSerial, pin.legacyRecreate) && target != expectedTarget) ||
                        (unresolvedPinTarget(pin.swipeDownPackage, pin.swipeDownClass, pin.swipeDownUserSerial, pin.legacyRecreate) && downTarget != expectedDownTarget)
                    )) return@withTransaction false
                if (expectedGestures != null) {
                    val currentState = pinGestureState(pin) ?: return@withTransaction false
                    if (!expectedGestures.matches(currentState)) return@withTransaction false
                }
                if (pin.resolvedSwipeTarget() != expectedTarget || pin.resolvedSwipeDownTarget() != expectedDownTarget ||
                    (changeIcon && pin.iconOverride != expectedIcon) || !allowed() || !validTargets()) return@withTransaction false
                if (changeIcon && dao.iconOverrideCharsExcluding(pin.id) + (icon?.length ?: 0) > PIN_ICON_MAX_TOTAL_CHARS) return@withTransaction false
                val (upPackage, upClass, upSerial) = if (target == expectedTarget && !clearUnresolvedUp) {
                    Triple(pin.swipePackage, pin.swipeClass, pin.swipeUserSerial)
                } else {
                    Triple(target?.let { protectedAction(FolderAction.App(it))!! }, null, null)
                }
                val (downPackage, downClass, downSerial) = if (downTarget == expectedDownTarget && !clearUnresolvedDown) {
                    Triple(pin.swipeDownPackage, pin.swipeDownClass, pin.swipeDownUserSerial)
                } else {
                    Triple(downTarget?.let { protectedAction(FolderAction.App(it))!! }, null, null)
                }
                val updated = if (changeLabel) {
                    dao.updatePinEdit(pin.id, label, upPackage, upClass, upSerial, downPackage, downClass, downSerial) > 0
                } else {
                    dao.updatePinSwipe(pin.id, upPackage, upClass, upSerial, downPackage, downClass, downSerial) > 0
                }
                if (changeIcon) dao.updateIconOverride(pin.id, icon)
                if (!allowed() || !validTargets()) throw PinEditLockRevoked()
                updated
            }
        } catch (_: PinEditLockRevoked) {
            false
        } catch (_: ProtectedGestureWriteFailed) {
            false
        }
    }

    /** Removes unprotected pins for an explicitly uninstalled package. */
    suspend fun removeAllForPackage(packageName: String, userSerial: Long, observedAtNanos: Long? = null): Boolean = mutationMutex.withLock {
        if (userSerial < 0) return@withLock false
        if (observedAtNanos != null && observedAtNanos <= (LAST_RESTORE_COMPLETED_NANOS[userSerial] ?: Long.MIN_VALUE)) return@withLock false
        db.withTransaction {
            val affectedFolders = dao.folderIdsForPackage(packageName, userSerial)
            dao.deleteByPackage(packageName, userSerial)
            fun clearMatching(action: FolderAction): FolderAction =
                if (action is FolderAction.App && action.key.shortcutId != null &&
                    action.key.packageName == packageName && action.key.userSerial == userSerial
                ) FolderAction.None else action
            for (folder in folderDao.getAll()) {
                val up = resolvedFolderAction(folder.swipeUpAction, targetStore)
                val down = resolvedFolderAction(folder.swipeDownAction, targetStore)
                val tap = resolvedFolderAction(folder.tapAction, targetStore, FolderAction.FirstItem)
                val newUp = clearMatching(up)
                val newDown = clearMatching(down)
                val newTap = clearMatching(tap)
                if (newUp != up || newDown != down || newTap != tap) {
                    folderDao.update(folder.copy(
                        swipeUpAction = if (newUp != up) newUp.toFolderActionStorage() else folder.swipeUpAction,
                        swipeDownAction = if (newDown != down) newDown.toFolderActionStorage() else folder.swipeDownAction,
                        tapAction = if (newTap != tap) newTap.toFolderActionStorage(includeNone = true) else folder.tapAction,
                    ))
                }
            }
            for (folderId in affectedFolders) {
                if (dao.firstTwoFolderMembers(folderId).none { it.restoredPending }) dissolveIfSparse(folderId)
            }
        }
        true
    }

    internal suspend fun confirmInstalledPackages(isConfirmedInstalled: (String, Long) -> Boolean) = mutationMutex.withLock {
        if (ACTIVE_RESTORES.get() != 0) return@withLock
        val pending = dao.restoredPendingItems()
        if (pending.isEmpty()) return@withLock
        val confirmed = HashMap<Pair<String, Long>, Boolean>()
        val ids = ArrayList<Long>()
        for (item in pending) {
            if (item.userSerial >= 0 && confirmed.getOrPut(item.packageName to item.userSerial) {
                    isConfirmedInstalled(item.packageName, item.userSerial)
                }
            ) {
                ids.add(item.id)
            }
        }
        if (ids.isEmpty() || ACTIVE_RESTORES.get() != 0) return@withLock
        db.withTransaction {
            for (chunk in ids.chunked(500)) dao.clearRestoredPending(chunk)
        }
    }

    /**
     * Reads the personal layout as a versioned export snapshot (ADR-BACKUP-1
     * part 1, #116). One consistent read under the mutation mutex: pages in
     * display order, personal-profile pins only, dock in order, folders with
     * their titles, and the seeding flag. Work-profile pins never cross the
     * file.
     */
    internal suspend fun exportLayout(): LayoutSnapshot = mutationMutex.withLock {
        db.withTransaction {
            val personalSerial = requirePersonalProfileSerial()
            val grid = readGrid()
            val dockGeometry = readDockGrid()
            val pages = db.workspacePageDao().getAll()
            val pagePositions = pages.withIndex().associate { (index, page) -> page.id to index }
            val pagesById = pages.associateBy { it.id }
            val backupPosition: (PageTarget) -> Int? = { target ->
                pagePositions[target.pageId]?.takeIf {
                    target.generation.isNotEmpty() && target.generation == pagesById[target.pageId]?.pageTargetGeneration
                }
            }
            fun backupAction(action: FolderAction): FolderAction = portableFolderAction(action, pagePositions, pagesById)
            val allItems = dao.getAll().filter { it.userSerial == personalSerial }
            val folders = folderDao.getAll()
            val exportedFolderIds = allItems.mapNotNull { it.folderId }.toSet()
            // Keep folders that a personal pin references or that hold no member at
            // all (an empty folder tile is layout structure); drop folders whose
            // members are exclusively work-profile rows the file never carries.
            val folderOrder = folders
                .filter { folder -> folder.id in exportedFolderIds || dao.firstTwoFolderMembers(folder.id).isEmpty() }
                .sortedWith(compareBy({ pagePositions[it.pageId] ?: Int.MAX_VALUE }, { it.cellIndex }))
            val folderPositions = folderOrder.withIndex().associate { (index, folder) -> folder.id to index }
            val dockEntries = mutableListOf<Pair<Int, DockSnapshot>>()
            // App gesture targets never leave the device.
            allItems.filter { it.container == Container.DOCK.name && it.folderId == null }.forEach {
                dockEntries.add(it.cellIndex to DockPinSnapshot(it.packageName, it.className.exportLauncherAction(backupPosition), it.shortcutId.takeIf { _ -> it.legacyId == null }, it.customLabel.takeIf { _ -> it.legacyId == null }, it.shortcutLabel.takeIf { _ -> it.legacyId == null }, slot = it.cellIndex, legacyId = it.legacyId, iconOverride = it.iconOverride.takeIf { _ -> it.legacyId == null }))
            }
            folderOrder.forEachIndexed { index, folder ->
                if (folder.container == Container.DOCK.name) dockEntries.add(folder.cellIndex to DockFolderSnapshot(index, slot = folder.cellIndex))
            }
            LayoutSnapshot(
                columns = grid.columns,
                rows = grid.rows,
                subgrid = grid.subgrid,
                dockCapacity = dockGeometry.dockCapacity,
                dockPageCount = dockGeometry.dockPageCount,
                seeded = readWorkspaceState().seeded,
                pages = pages.map { it.rank },
                dock = dockEntries.sortedBy { it.first }.map { it.second },
                folders = folderOrder.map { folder ->
                    if (folder.container == Container.DOCK.name) {
                        FolderSnapshot(
                            folder.title, -1, -1,
                            swipeToOpen = folder.swipeToOpen,
                            swipeUpAction = backupAction(resolvedFolderAction(folder.swipeUpAction, targetStore)),
                            swipeDownAction = backupAction(resolvedFolderAction(folder.swipeDownAction, targetStore)),
                            tapAction = backupAction(resolvedFolderAction(folder.tapAction, targetStore, FolderAction.FirstItem)),
                        )
                    } else {
                        FolderSnapshot(
                            title = folder.title,
                            pagePosition = pagePositions[folder.pageId] ?: throw LayoutSnapshotException("Cannot export a folder without a valid workspace page"),
                            cell = folder.cellIndex,
                            exactX = folder.exactX,
                            exactY = folder.exactY,
                            swipeToOpen = folder.swipeToOpen,
                            swipeUpAction = backupAction(resolvedFolderAction(folder.swipeUpAction, targetStore)),
                            swipeDownAction = backupAction(resolvedFolderAction(folder.swipeDownAction, targetStore)),
                            tapAction = backupAction(resolvedFolderAction(folder.tapAction, targetStore, FolderAction.FirstItem)),
                        )
                    }
                },
                drawerOverrides = db.drawerAppOverrideDao().getForUser(personalSerial).map {
                    DrawerAppOverrideSnapshot(it.packageName, it.className, it.customLabel, it.iconOverride)
                },
                pins = allItems
                    .filter { it.container != Container.DOCK.name || it.folderId != null }
                    .map { item ->
                        val pagePosition = pagePositions[item.pageId]
                        val folderIndex = item.folderId?.let { folderId -> folderPositions[folderId] }
                        if (item.folderId == null && pagePosition == null) {
                            throw LayoutSnapshotException("Cannot export a pin without a valid workspace page")
                        }
                        if (folderIndex == null && item.folderId != null) {
                            throw LayoutSnapshotException("Cannot export a pin with a missing folder")
                        }
                        PinSnapshot(
                            packageName = item.packageName,
                            className = item.className.exportLauncherAction(backupPosition),
                            pagePosition = pagePosition ?: 0,
                            cell = item.cellIndex,
                            folderIndex = folderIndex,
                            shortcutId = item.shortcutId.takeIf { item.legacyId == null },
                            customLabel = item.customLabel.takeIf { item.legacyId == null },
                            shortcutLabel = item.shortcutLabel.takeIf { item.legacyId == null },
                            exactX = item.exactX,
                            exactY = item.exactY,
                            legacyId = item.legacyId,
                            iconOverride = item.iconOverride.takeIf { item.legacyId == null },
                        )
                    },
            ).also {
                it.validateCollisions()
                if (requirePersonalProfileSerial() != personalSerial) throw LayoutSnapshotException("Personal profile changed")
            }
        }
    }

    private fun restoreSerial(snapshot: LayoutSnapshot): Long {
        if (snapshot.drawerOverrides != null) return requirePersonalProfileSerial()

        // Pre-v11 and Nova layouts replace serial zero without touching the drawer.
        val hasActions = snapshot.pins.any { it.className.startsWith(LAUNCHER_ACTION_PREFIX) } ||
            snapshot.dock.any { it is DockPinSnapshot && it.className.startsWith(LAUNCHER_ACTION_PREFIX) }
        if (hasActions && requirePersonalProfileSerial() != 0L) throw LayoutSnapshotException("Personal profile changed")
        return 0L
    }

    /**
     * Validates the snapshot and describes what a restore would apply: counts,
     * folder titles, the packages that are not installed here, and how many
     * current pins the restore replaces. Throws [LayoutSnapshotException] for
     * corrupt or unsupported input; the layout is untouched.
     */
    internal suspend fun restorePreview(
        snapshot: LayoutSnapshot,
        isPackageInstalled: (String) -> Boolean,
    ): LayoutRestorePreview = mutationMutex.withLock {
        db.withTransaction {
            val personalSerial = restoreSerial(snapshot)
            val drawerSerial = personalSerial.takeIf { snapshot.drawerOverrides != null }
            val items = dao.getAll()
            val workItems = items.filter { it.userSerial != personalSerial }
            val incomingDock = requireDockFits(snapshot, workItems)
            planRetainedWorkspace(snapshot, incomingDock, workItems)
            val unavailable = snapshot.packages().filterNot(isPackageInstalled).sorted()
            LayoutRestorePreview(
                snapshot = snapshot,
                pageCount = snapshot.pages.size,
                workspacePinCount = snapshot.pins.size,
                dockPinCount = snapshot.dock.size,
                folderCount = snapshot.folders.size,
                folderTitles = snapshot.folders.map { it.title },
                unavailablePackages = unavailable,
                replacedPinCount = items.size - workItems.size,
                drawerOverrideProfileSerial = drawerSerial,
                drawerOverridesBefore = drawerSerial?.let { db.drawerAppOverrideDao().getForUser(it) },
            ).also {
                if (restoreSerial(snapshot) != personalSerial) throw LayoutSnapshotException("Personal profile changed")
            }
        }
    }

    /** Validates incoming dock slots against retained work-profile placements. */
    private suspend fun requireDockFits(snapshot: LayoutSnapshot, workItems: List<WorkspaceItemEntity>): List<Pair<Int, DockSnapshot>> {
        snapshot.validateCollisions()
        val geometry = readDockGrid()
        val workFolderIds = workItems.mapNotNull { it.folderId }.toSet()
        val workPins = workItems.filter { it.folderId == null && it.container == Container.DOCK.name }
        val workFolders = folderDao.getAll().filter {
            it.id in workFolderIds && it.container == Container.DOCK.name
        }
        val workSlots = workPins.map { it.cellIndex } + workFolders.map { it.cellIndex }
        if (workSlots.size != workSlots.toSet().size) throw LayoutSnapshotException("Duplicate retained work-profile dock slots")
        var nextLegacy = 0
        val incomingDock = snapshot.dock.map { entry ->
            val explicitSlot = when (entry) {
                is DockPinSnapshot -> entry.slot
                is DockFolderSnapshot -> entry.slot
            }
            val slot = explicitSlot ?: run {
                var candidate: Int
                while (true) {
                    val ordinal = nextLegacy++
                    val page = ordinal / geometry.dockCapacity
                    val column = ordinal % geometry.dockCapacity
                    if (page >= DockPages.MAX_PAGES || page >= geometry.dockPageCount) throw LayoutSnapshotException("Dock exceeds configured pages")
                    candidate = page * DockPages.MAX_CAPACITY + column
                    if (workPins.any { it.cellIndex == candidate }) continue
                    val folder = workFolders.firstOrNull { it.cellIndex == candidate }
                    if (folder != null && (entry !is DockFolderSnapshot || snapshot.folders[entry.folderIndex].title != folder.title)) continue
                    break
                }
                candidate
            }
            slot to entry
        }
        if (incomingDock.map { it.first }.let { it.size != it.toSet().size }) throw LayoutSnapshotException("Duplicate incoming dock slots")
        if (workSlots.any { it !in 0 until DockPages.MAX_PAGES * DockPages.MAX_CAPACITY }) throw LayoutSnapshotException("Invalid retained work-profile dock slot")
        for ((slot, entry) in incomingDock) {
            if (workPins.any { it.cellIndex == slot }) throw LayoutSnapshotException("Dock conflicts with retained work-profile items")
            val folder = workFolders.firstOrNull { it.cellIndex == slot } ?: continue
            if (entry !is DockFolderSnapshot || snapshot.folders[entry.folderIndex].title != folder.title) {
                throw LayoutSnapshotException("Dock conflicts with retained work-profile items")
            }
        }
        return incomingDock
    }

    private data class RetainedWorkspacePlan(val placements: List<GridPlacement>, val neededPages: Int, val widgetCells: Map<Long, Int>, val matchedFolders: Map<Int, Long>, val folderMemberCells: Map<Int, Int>, val workMemberCells: Map<Long, Int>)

    /** Plans retained work placements without moving them or modifying the database. */
    private suspend fun planRetainedWorkspace(
        snapshot: LayoutSnapshot,
        incomingDock: List<Pair<Int, DockSnapshot>>,
        workItems: List<WorkspaceItemEntity>,
    ): RetainedWorkspacePlan {
        val pages = db.workspacePageDao().getAll()
        val pageIndices = pages.withIndex().associate { it.value.id to it.index }
        val pagesById = pages.associateBy { it.id }
        val oldGrid = readGrid()
        val targetGrid = GridCanvas(snapshot.columns, snapshot.rows)
        val folderIds = workItems.mapNotNull { it.folderId }.toSet()
        val folders = folderDao.getAll().filter { it.id in folderIds }
        if (folders.size != folderIds.size) throw LayoutSnapshotException("Cannot restore while a work-profile folder is missing")
        val matchedFolders = mutableMapOf<Int, Long>()
        val dockFolderIndices = incomingDock.mapNotNull { (_, entry) -> (entry as? DockFolderSnapshot)?.folderIndex }.toSet()
        for (folder in folders) {
            val index = if (folder.container == Container.DOCK.name) {
                (incomingDock.firstOrNull { it.first == folder.cellIndex }?.second as? DockFolderSnapshot)?.folderIndex
            } else {
                val page = pageIndices[folder.pageId] ?: throw LayoutSnapshotException("Cannot locate a work-profile folder's page")
                val position = oldGrid.position(folder.cellIndex, folder.exactX, folder.exactY)
                    ?: throw LayoutSnapshotException("Invalid retained workspace geometry")
                snapshot.folders.indices.firstOrNull { index ->
                    val incoming = snapshot.folders[index]
                    index !in dockFolderIndices && incoming.pagePosition == page &&
                        targetGrid.position(incoming.cell, incoming.exactX, incoming.exactY) == position
                }
            }
            if (index != null) {
                if (snapshot.folders[index].title != folder.title || index in matchedFolders) {
                    throw LayoutSnapshotException("Conflicting retained work-profile folder")
                }
                val incoming = snapshot.folders[index]
                fun conflicts(incoming: FolderAction, stored: String?, default: FolderAction = FolderAction.None): Boolean {
                    if (incoming == FolderAction.None) return false
                    val current = resolvedFolderAction(stored, targetStore, default)
                    if (incoming == portableFolderAction(current, pageIndices, pagesById)) return false
                    return current != FolderAction.None || unresolvedFolderAction(stored, targetStore)
                }
                if (incoming.swipeToOpen != folder.swipeToOpen ||
                    conflicts(incoming.swipeUpAction, folder.swipeUpAction) ||
                    conflicts(incoming.swipeDownAction, folder.swipeDownAction) ||
                    conflicts(incoming.tapAction, folder.tapAction, FolderAction.FirstItem)
                ) throw LayoutSnapshotException("The restored folder conflicts with a retained work-profile folder. Change its actions or move the work-profile folder before restoring.")
                matchedFolders[index] = folder.id
            }
        }
        val placements = mutableListOf<GridPlacement>()
        for (item in workItems) {
            if (item.folderId == null && item.container != Container.DOCK.name) {
                val page = pageIndices[item.pageId] ?: throw LayoutSnapshotException("Cannot locate a work-profile pin's page")
                placements.add(GridPlacement(item.id, false, page, item.cellIndex, item.exactX, item.exactY))
            }
        }
        for (folder in folders) {
            if (folder.container != Container.DOCK.name) {
                val page = pageIndices[folder.pageId] ?: throw LayoutSnapshotException("Cannot locate a work-profile folder's page")
                placements.add(GridPlacement(folder.id, true, page, folder.cellIndex, folder.exactX, folder.exactY))
            }
        }
        val occupied = mutableMapOf<Int, MutableList<WorkspacePosition>>()
        for (folder in snapshot.folders) {
            if (folder.pagePosition >= 0) {
                val position = targetGrid.position(folder.cell, folder.exactX, folder.exactY)
                    ?: throw LayoutSnapshotException("Invalid incoming folder geometry")
                occupied.getOrPut(folder.pagePosition) { mutableListOf() }.add(position)
            }
        }
        for (pin in snapshot.pins) {
            if (pin.folderIndex == null) {
                val position = targetGrid.position(pin.cell, pin.exactX, pin.exactY)
                    ?: throw LayoutSnapshotException("Invalid incoming pin geometry")
                occupied.getOrPut(pin.pagePosition) { mutableListOf() }.add(position)
            }
        }
        val widgetCells = mutableMapOf<Long, Int>()
        val widgetsByPage = mutableMapOf<Int, MutableList<WorkspacePosition>>()
        var lastWidgetPage = -1
        for (widget in widgetDao.all()) {
            val page = pageIndices[widget.pageId] ?: throw LayoutSnapshotException("Cannot locate a widget's page")
            oldGrid.rectangleMask(widget.cellIndex, widget.spanX, widget.spanY)
                ?: throw LayoutSnapshotException("Invalid retained widget geometry")
            val row = oldGrid.rowOf(widget.cellIndex)
            val column = oldGrid.columnOf(widget.cellIndex)
            if (row !in 0 until targetGrid.rows || column !in 0 until targetGrid.columns) {
                throw LayoutSnapshotException("Retained widget does not fit target grid")
            }
            val cell = row * targetGrid.columns + column
            val mask = targetGrid.rectangleMask(cell, widget.spanX, widget.spanY)
                ?: throw LayoutSnapshotException("Retained widget does not fit target grid")
            val rectangles = occupied[page].orEmpty()
            val widgetRectangles = widgetsByPage.getOrPut(page) { mutableListOf() }
            for (index in 0 until targetGrid.capacity) {
                if (mask and (1L shl index) == 0L) continue
                val position = WorkspacePosition(targetGrid.columnOf(index).toFloat(), targetGrid.rowOf(index).toFloat())
                if (rectangles.any { workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, it.x, it.y, 1f, 1f) }) {
                    throw LayoutSnapshotException("Workspace conflicts with retained widgets")
                }
                widgetRectangles.add(position)
            }
            widgetCells[widget.id] = cell
            lastWidgetPage = maxOf(lastWidgetPage, page)
        }
        for (placement in placements) {
            val position = oldGrid.position(placement.oldCell, placement.oldX, placement.oldY)
                ?: throw LayoutSnapshotException("Invalid retained workspace geometry")
            val cell = targetGrid.cellForPosition(position.x, position.y)
                ?: throw LayoutSnapshotException("Retained workspace item does not fit target grid")
            val rectangles = occupied.getOrPut(placement.oldPage) { mutableListOf() }
            if (placement.folder && placement.id in matchedFolders.values) {
                placement.page = placement.oldPage
                placement.cell = cell
                placement.exactX = placement.oldX
                placement.exactY = placement.oldY
                continue
            }
            if (rectangles.any { workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, it.x, it.y, 1f, 1f) } ||
                widgetsByPage[placement.oldPage].orEmpty().any { workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, it.x, it.y, 1f, 1f) }
            ) {
                throw LayoutSnapshotException("Workspace conflicts with retained work-profile items")
            }
            rectangles.add(position)
            placement.page = placement.oldPage
            placement.cell = cell
            placement.exactX = placement.oldX
            placement.exactY = placement.oldY
        }
        val folderMemberCells = mutableMapOf<Int, Int>()
        val workMemberCells = mutableMapOf<Long, Int>()
        for ((folderIndex, folderId) in matchedFolders) {
            val order = snapshot.pins.indices.filter { snapshot.pins[it].folderIndex == folderIndex }
                .sortedWith(compareBy<Int> { snapshot.pins[it].cell }.thenBy { it })
                .map { it as Int? to null as WorkspaceItemEntity? }.toMutableList()
            var previousSlot = -1
            for (member in workItems.filter { it.folderId == folderId }.sortedWith(compareBy<WorkspaceItemEntity> { it.cellIndex }.thenBy { it.id })) {
                if (member.cellIndex < 0) throw LayoutSnapshotException("Invalid retained folder member rank")
                val slot = maxOf(member.cellIndex.toLong(), previousSlot.toLong() + 1).coerceAtMost(order.size.toLong()).toInt()
                order.add(slot, null to member)
                previousSlot = slot
            }
            for ((ordinal, entry) in order.withIndex()) {
                entry.first?.let { folderMemberCells[it] = ordinal }
                entry.second?.let { workMemberCells[it.id] = ordinal }
            }
        }
        val lastUndoPage = (pendingFolderUndoPages.values + pendingWidgetUndoPages.values).mapNotNull { pageIndices[it] }.maxOrNull() ?: -1
        val neededPages = maxOf(snapshot.pages.size, (placements.maxOfOrNull { it.oldPage } ?: -1) + 1, lastWidgetPage + 1, lastUndoPage + 1)
        return RetainedWorkspacePlan(placements, neededPages, widgetCells, matchedFolders, folderMemberCells, workMemberCells)
    }

    /**
     * Restores the personal layout in one transaction while retaining work-profile
     * pins, their folders and dock order. Conflicting retained work workspace or dock placements
     * reject the restore. Pins for absent packages remain protected
     * until their installation is confirmed. Runs
     * after the previewed explicit confirmation; any failure rolls back to the
     * previous layout.
     */
    internal suspend fun applyRestore(
        snapshot: LayoutSnapshot,
        expectedDrawerProfileSerial: Long? = null,
        expectedDrawerOverrides: List<DrawerAppOverrideEntity>? = null,
        firstRun: Boolean = false,
    ): Long = mutationMutex.withLock {
        withContext(NonCancellable) {
            ACTIVE_RESTORES.incrementAndGet()
            val firstRestoredPage = try {
                val personalSerial = restoreSerial(snapshot)
                db.withTransaction {
                    if (firstRun && !setupStillAvailable()) throw LayoutSnapshotException("Workspace changed during setup")
                    val drawerSerial = personalSerial.takeIf { snapshot.drawerOverrides != null }
                    if (expectedDrawerProfileSerial != null && drawerSerial != expectedDrawerProfileSerial) {
                        throw LayoutSnapshotException("Personal profile changed")
                    }
                    if (expectedDrawerOverrides != null && (drawerSerial == null || db.drawerAppOverrideDao().getForUser(drawerSerial) != expectedDrawerOverrides)) {
                        throw LayoutSnapshotException("Drawer settings changed after preview")
                    }
                    val workItems = dao.getAll().filter { it.userSerial != personalSerial }
                    val incomingDock = requireDockFits(snapshot, workItems)
                    val pageDao = db.workspacePageDao()
                    val oldPages = pageDao.getAll()
                    val iconChars = workItems.sumOf { (it.iconOverride?.length ?: 0).toLong() } +
                        snapshot.dock.filterIsInstance<DockPinSnapshot>().sumOf { (it.iconOverride?.length ?: 0).toLong() } +
                        snapshot.pins.sumOf { (it.iconOverride?.length ?: 0).toLong() }
                    if (iconChars > PIN_ICON_MAX_TOTAL_CHARS) throw LayoutSnapshotException("Icon overrides exceed the total size limit")
                    val allFolders = folderDao.getAll()
                    val workFolderIds = workItems.mapNotNull { it.folderId }.toSet()
                    val retained = planRetainedWorkspace(snapshot, incomingDock, workItems)
                    val workPlacements = retained.placements
                    val neededPages = retained.neededPages

                    dao.deleteForUser(personalSerial)
                    for (folder in allFolders) {
                        if (folder.id !in workFolderIds) folderDao.deleteById(folder.id)
                    }
                    val extraPageCount = neededPages - snapshot.pages.size
                    val snapshotRanksAscending = snapshot.pages.zipWithNext().all { (a, b) -> a < b }
                    val canAppendRanks = snapshotRanksAscending && snapshot.pages.last() <= Int.MAX_VALUE - extraPageCount
                    val ranks = if (canAppendRanks) {
                        snapshot.pages + (1..extraPageCount).map { snapshot.pages.last() + it }
                    } else {
                        (0 until neededPages).toList()
                    }
                    val pageIds = ranks.mapIndexed { index, rank ->
                        oldPages.getOrNull(index)?.id?.also { pageDao.updateRank(it, rank) }
                            ?: pageDao.insert(WorkspacePageEntity(rank = rank))
                    }
                    val restoredTargets = pageIds.map { id -> PageTarget(java.util.UUID.randomUUID().toString(), id).also { pageDao.updateTargetGeneration(id, it.generation) } }
                    fun restoredAction(action: FolderAction, includeNone: Boolean = false): String? = when (action) {
                        is FolderAction.SnapshotPage -> FolderAction.JumpToPage(restoredTargets[action.position]).toFolderActionStorage(includeNone)
                        is FolderAction.App -> quarantinedAction(action)
                        else -> action.toFolderActionStorage(includeNone)
                    }
                    fun mergeRetainedAction(incoming: FolderAction, stored: String?, default: FolderAction = FolderAction.None, includeNone: Boolean = false): String? = if (incoming != FolderAction.None && resolvedFolderAction(stored, targetStore, default) == FolderAction.None && !unresolvedFolderAction(stored, targetStore)) restoredAction(incoming, includeNone) else stored
                    for (placement in workPlacements) {
                        val pageId = pageIds[placement.page]
                        if (placement.folder) {
                            folderDao.updateWorkspacePosition(placement.id, placement.cell, pageId, placement.exactX, placement.exactY)
                        } else {
                            dao.updateWorkspacePosition(placement.id, placement.cell, pageId, placement.exactX, placement.exactY)
                        }
                    }
                    for (page in oldPages.drop(neededPages)) {
                        if (pageDao.deleteIfEmpty(page.id) == 0) {
                            throw LayoutSnapshotException("Cannot remove a page containing retained items")
                        }
                    }
                    val dockFolderRanks = incomingDock.mapNotNull { (slot, entry) ->
                        if (entry is DockFolderSnapshot) entry.folderIndex to slot else null
                    }.toMap()
                    val folderIds = snapshot.folders.mapIndexed { index, folder ->
                        val dockRank = dockFolderRanks[index]
                        retained.matchedFolders[index]?.let { id ->
                            val current = folderDao.getById(id)
                                ?: throw LayoutSnapshotException("Cannot find retained work-profile folder")
                            val updated = current.copy(
                                swipeUpAction = mergeRetainedAction(folder.swipeUpAction, current.swipeUpAction),
                                swipeDownAction = mergeRetainedAction(folder.swipeDownAction, current.swipeDownAction),
                                tapAction = mergeRetainedAction(folder.tapAction, current.tapAction, FolderAction.FirstItem, includeNone = true),
                            )
                            if (updated != current) folderDao.update(updated)
                            id
                        } ?: folderDao.insert(
                            FolderEntity(
                                title = folder.title,
                                cellIndex = dockRank ?: folder.cell,
                                pageId = if (dockRank != null) null else pageIds[folder.pagePosition],
                                container = if (dockRank != null) Container.DOCK.name else Container.WORKSPACE.name,
                                exactX = folder.exactX,
                                exactY = folder.exactY,
                                swipeToOpen = folder.swipeToOpen,
                                swipeUpAction = restoredAction(folder.swipeUpAction),
                                swipeDownAction = restoredAction(folder.swipeDownAction),
                                tapAction = restoredAction(folder.tapAction, includeNone = true),
                            )
                        )
                    }
                    for ((id, cell) in retained.workMemberCells) dao.updateCellIndex(id, cell)
                    incomingDock.forEach { (slot, dockPin) ->
                        if (dockPin !is DockPinSnapshot) return@forEach
                        dao.insert(
                            WorkspaceItemEntity(
                                packageName = dockPin.packageName,
                                className = dockPin.className.restoreLauncherAction(restoredTargets),
                                container = Container.DOCK.name,
                                cellIndex = slot,
                                userSerial = personalSerial,
                                shortcutId = dockPin.shortcutId,
                                customLabel = dockPin.customLabel,
                                shortcutLabel = dockPin.shortcutLabel,
                                legacyId = dockPin.legacyId,
                                iconOverride = dockPin.iconOverride,
                                legacyRecreate = dockPin.legacyId != null,
                                swipePackage = dockPin.swipeTarget?.let { quarantinedAction(FolderAction.App(it)) },
                                swipeClass = null,
                                swipeUserSerial = null,
                                swipeDownPackage = dockPin.swipeDownTarget?.let { quarantinedAction(FolderAction.App(it)) },
                                swipeDownClass = null,
                                swipeDownUserSerial = null,
                                restoredPending = true,
                            )
                        )
                    }
                    snapshot.pins.forEachIndexed { index, pin ->
                        val inFolder = pin.folderIndex != null
                        dao.insert(
                            WorkspaceItemEntity(
                                packageName = pin.packageName,
                                className = pin.className.restoreLauncherAction(restoredTargets),
                                container = Container.WORKSPACE.name,
                                cellIndex = retained.folderMemberCells[index] ?: pin.cell,
                                userSerial = personalSerial,
                                folderId = pin.folderIndex?.let { folderIds[it] },
                                pageId = if (inFolder) null else pageIds[pin.pagePosition],
                                shortcutId = pin.shortcutId,
                                customLabel = pin.customLabel,
                                shortcutLabel = pin.shortcutLabel,
                                legacyId = pin.legacyId,
                                iconOverride = pin.iconOverride,
                                legacyRecreate = pin.legacyId != null,
                                swipePackage = pin.swipeTarget?.let { quarantinedAction(FolderAction.App(it)) },
                                swipeClass = null,
                                swipeUserSerial = null,
                                swipeDownPackage = pin.swipeDownTarget?.let { quarantinedAction(FolderAction.App(it)) },
                                swipeDownClass = null,
                                swipeDownUserSerial = null,
                                restoredPending = true,
                                exactX = pin.exactX,
                                exactY = pin.exactY,
                            )
                        )
                    }
                    if (drawerSerial != null) {
                        db.drawerAppOverrideDao().deleteForUser(drawerSerial)
                        for (entry in snapshot.drawerOverrides.orEmpty()) {
                            db.drawerAppOverrideDao().put(
                                DrawerAppOverrideEntity(
                                    entry.packageName,
                                    entry.className,
                                    drawerSerial,
                                    entry.customLabel,
                                    entry.iconOverride,
                                )
                            )
                        }
                    }
                    for ((id, cell) in retained.widgetCells) widgetDao.updateCell(id, cell)
                    val dockGeometry = readDockGrid()
                    gridDao.set(dockGeometry.copy(columnCount = snapshot.columns, rowCount = snapshot.rows, subgrid = snapshot.subgrid, dockCapacity = snapshot.dockCapacity ?: dockGeometry.dockCapacity, dockPageCount = snapshot.dockPageCount ?: dockGeometry.dockPageCount))
                    stateDao.set(readWorkspaceState().copy(seeded = snapshot.seeded, initialized = true, legacySeedPending = false, activePageId = pageIds.first(), mainPageId = pageIds.first()))
                    if (restoreSerial(snapshot) != personalSerial) throw LayoutSnapshotException("Personal profile changed")
                    pageIds.first()
                }.also {
                    restoreRevision.incrementAndGet()
                    LAST_RESTORE_COMPLETED_NANOS.merge(personalSerial, SystemClock.elapsedRealtimeNanos()) { old, now -> maxOf(old, now) }
                }
            } catch (error: ProtectedGestureWriteFailed) {
                throw LayoutSnapshotException("Cannot protect restored gesture target", error)
            } finally {
                ACTIVE_RESTORES.decrementAndGet()
            }
            firstRestoredPage
        }
    }

    /**
     * Moves the top-level pin for [app] from [fromCell] to an empty [toCell].
     * Returns false if the source is missing or the destination is invalid or
     * occupied. Dropping on the same cell succeeds without changing the pin.
     */
    suspend fun moveWithinWorkspace(
        app: LauncherApp,
        fromCell: Int,
        toCell: Int,
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
    ): Boolean = mutationMutex.withLock {
        if (!readGrid().isValidCell(toCell)) return@withLock false
        val items = dao.getAll()
        val source = workspacePinAt(items, app.key, pageId, fromCell) ?: return@withLock false
        if (source.cellIndex == toCell && source.exactX == null && source.exactY == null) return@withLock true
        if (!positionIsFree(items, folderDao.getAll(), pageId, toCell, null, null, excludedItemId = source.id)) return@withLock false
        db.withTransaction {
            dao.updateCellIndex(source.id, toCell)
        }
        true
    }

    private fun workspacePinAt(items: List<WorkspaceItemEntity>, key: AppKey, pageId: Long, cell: Int): WorkspaceItemEntity? =
        items.firstOrNull {
            it.isOnPage(pageId) && it.cellIndex == cell && it.hasKey(key)
        }

    private fun WorkspaceItemEntity.isOnPage(pageId: Long): Boolean =
        this.pageId == pageId && folderId == null && container != Container.DOCK.name

    private suspend fun cellIsOccupied(items: List<WorkspaceItemEntity>, pageId: Long, cell: Int): Boolean =
        cell in occupiedCells(items, folderDao.getAll(), pageId)

    private suspend fun folderAtCell(pageId: Long, cell: Int): FolderEntity? =
        folderDao.getAll().firstOrNull { it.pageId == pageId && it.cellIndex == cell }

    private suspend fun occupiedCells(
        items: List<WorkspaceItemEntity>,
        folders: List<FolderEntity>,
        pageId: Long,
        excludedFolderId: Long? = null,
        excludedWidgetId: Long? = null,
    ): Set<Int> = buildSet {
        val grid = readGrid()
        for (item in items) {
            if (item.isOnPage(pageId)) {
                val cells = grid.coveredCells(item.cellIndex, item.exactX, item.exactY)
                if (cells.isEmpty()) addAll(0 until grid.capacity) else addAll(cells)
            }
        }
        for (folder in folders) {
            if (folder.container != Container.DOCK.name && folder.pageId == pageId && folder.id != excludedFolderId) {
                val cells = grid.coveredCells(folder.cellIndex, folder.exactX, folder.exactY)
                if (cells.isEmpty()) addAll(0 until grid.capacity) else addAll(cells)
            }
        }
        for (widget in db.widgetDao().forPage(pageId)) {
            if (widget.id != excludedWidgetId) addAll(widgetCells(widget, grid) ?: (0 until grid.capacity))
        }
    }

    private suspend fun positionIsFree(
        items: List<WorkspaceItemEntity>,
        folders: List<FolderEntity>,
        pageId: Long,
        cell: Int,
        exactX: Float?,
        exactY: Float?,
        excludedItemId: Long? = null,
        excludedFolderId: Long? = null,
    ): Boolean {
        val grid = readGrid()
        val position = grid.position(cell, exactX, exactY) ?: return false
        for (item in items) {
            if (item.isOnPage(pageId) && item.id != excludedItemId) {
                val other = grid.position(item.cellIndex, item.exactX, item.exactY) ?: return false
                if (workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, other.x, other.y, 1f, 1f)) return false
            }
        }
        for (folder in folders) {
            if (folder.container != Container.DOCK.name && folder.pageId == pageId && folder.id != excludedFolderId) {
                val other = grid.position(folder.cellIndex, folder.exactX, folder.exactY) ?: return false
                if (workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, other.x, other.y, 1f, 1f)) return false
            }
        }
        for (widget in db.widgetDao().forPage(pageId)) {
            if (widgetCells(widget, grid) == null) return false
            if (workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, grid.columnOf(widget.cellIndex).toFloat(), grid.rowOf(widget.cellIndex).toFloat(), widget.spanX.toFloat(), widget.spanY.toFloat())) return false
        }
        return true
    }

    internal suspend fun previewSubgridPlacement(
        pageId: Long,
        x: Float,
        y: Float,
        excludedItemId: Long? = null,
        excludedFolderId: Long? = null,
        expectedSource: ShortcutDragSource? = null,
    ): SubgridPreview? = mutationMutex.withLock {
        db.withTransaction {
            if (!shortcutMutationAllowed(expectedSource) || db.workspacePageDao().getById(pageId) == null ||
                (expectedSource != null && !shortcutDragSourcePresent(expectedSource))
            ) return@withTransaction null
            val preview = planSubgridDisplacements(pageId, readGrid(), x, y, excludedItemId, excludedFolderId)
            if (shortcutMutationAllowed(expectedSource) && (expectedSource == null || shortcutDragSourcePresent(expectedSource))) preview else null
        }
    }

    /** Caller holds the mutation mutex and a Room transaction. */
    private suspend fun planSubgridDisplacements(
        pageId: Long,
        grid: GridCanvas,
        x: Float,
        y: Float,
        excludedItemId: Long?,
        excludedFolderId: Long?,
    ): SubgridPreview? {
        val entries = mutableListOf<SubgridOccupant>()
        for (item in dao.getAll()) {
            if (item.isOnPage(pageId)) {
                val position = grid.position(item.cellIndex, item.exactX, item.exactY) ?: return null
                entries.add(SubgridOccupant(item.id, false, position))
            }
        }
        for (folder in folderDao.getAll()) {
            if (folder.container != Container.DOCK.name && folder.pageId == pageId) {
                val position = grid.position(folder.cellIndex, folder.exactX, folder.exactY) ?: return null
                entries.add(SubgridOccupant(folder.id, true, position))
            }
        }
        entries.sortWith(compareBy<SubgridOccupant> { it.folder }.thenBy { it.id })
        val widgets = db.widgetDao().forPage(pageId).sortedBy { it.id }
        val obstacles = mutableListOf<SubgridObstacle>()
        for (widget in widgets) {
            if (widgetCells(widget, grid) == null) return null
            obstacles.add(SubgridObstacle(grid.columnOf(widget.cellIndex).toFloat(), grid.rowOf(widget.cellIndex).toFloat(), widget.spanX.toFloat(), widget.spanY.toFloat()))
        }
        val token = SubgridLayoutToken(pageId, grid, entries.toList(), widgets)
        val moving = entries.filter { if (it.folder) it.id != excludedFolderId else it.id != excludedItemId }
        val positions = planSubgridMove(grid, WorkspacePosition(x, y), moving.map { it.position }, obstacles)
            ?: return null
        val moves = moving.zip(positions).mapNotNull { (entry, position) ->
            if (position == entry.position) return@mapNotNull null
            val sourceCell = grid.cellForPosition(entry.position.x, entry.position.y) ?: return null
            val cell = grid.cellForPosition(position.x, position.y) ?: return null
            val fractional = position.x != kotlin.math.floor(position.x) || position.y != kotlin.math.floor(position.y)
            SubgridPreviewMove(entry.id, entry.folder, sourceCell, cell, position.x.takeIf { fractional }, position.y.takeIf { fractional })
        }
        return SubgridPreview(moves, token)
    }

    /** Caller holds the mutation mutex and a Room transaction. */
    private suspend fun displaceForSubgrid(
        pageId: Long,
        grid: GridCanvas,
        x: Float,
        y: Float,
        excludedItemId: Long? = null,
        excludedFolderId: Long? = null,
        expectedToken: SubgridLayoutToken? = null,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean {
        val preview = planSubgridDisplacements(pageId, grid, x, y, excludedItemId, excludedFolderId) ?: return false
        if ((expectedToken != null && expectedToken != preview.token) || !shortcutMutationAllowed(expectedSource)) return false
        for (move in preview.moves) {
            if (move.folder) folderDao.updateWorkspacePosition(move.id, move.cell, pageId, move.exactX, move.exactY)
            else dao.updateWorkspacePosition(move.id, move.cell, pageId, move.exactX, move.exactY)
        }
        return true
    }

    private fun widgetCells(widget: WidgetEntity, grid: GridCanvas): Set<Int>? {
        if (!grid.isValidCell(widget.cellIndex) || widget.spanX <= 0 || widget.spanY <= 0) return null
        val column = widget.cellIndex % grid.columns
        val row = widget.cellIndex / grid.columns
        if (widget.spanX > grid.columns - column || widget.spanY > grid.rows - row) return null
        return buildSet {
            for (y in row until row + widget.spanY) {
                for (x in column until column + widget.spanX) add(y * grid.columns + x)
            }
        }
    }

    private suspend fun widgetFits(
        widget: WidgetEntity,
        grid: GridCanvas,
        excludedWidgetId: Long?,
        allowOverlap: Boolean,
    ): Boolean {
        val cells = widgetCells(widget, grid) ?: return false
        if (allowOverlap) return true
        val occupied = occupiedCells(dao.getAll(), folderDao.getAll(), widget.pageId, excludedWidgetId = excludedWidgetId)
        return cells.none { it in occupied }
    }

    internal suspend fun moveWorkspacePinToPosition(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        sourceExactX: Float?,
        sourceExactY: Float?,
        destinationPageId: Long,
        x: Float,
        y: Float,
        expectedToken: SubgridLayoutToken? = null,
    ): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked || db.workspacePageDao().getById(destinationPageId) == null) return@withTransaction false
            val grid = readGrid()
            val cell = grid.cellForPosition(x, y) ?: return@withTransaction false
            val source = dao.getAll().firstOrNull {
                it.id == pinId && it.isOnPage(sourcePageId) && it.cellIndex == sourceCell &&
                    it.exactX == sourceExactX && it.exactY == sourceExactY
            } ?: return@withTransaction false
            val current = grid.position(source.cellIndex, source.exactX, source.exactY)
            if (sourcePageId == destinationPageId && current == WorkspacePosition(x, y)) {
                if (expectedToken != null && expectedToken != planSubgridDisplacements(destinationPageId, grid, x, y, pinId, null)?.token) return@withTransaction false
                return@withTransaction true
            }
            if (!displaceForSubgrid(destinationPageId, grid, x, y, excludedItemId = source.id, expectedToken = expectedToken)) return@withTransaction false
            val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
            dao.updateWorkspacePosition(source.id, cell, destinationPageId, x.takeIf { fractional }, y.takeIf { fractional })
            true
        }
    }

    internal suspend fun moveFolderToPosition(folder: Folder, destinationPageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null): Boolean =
        mutationMutex.withLock {
            db.withTransaction {
                if (workspacePreferences.layoutLocked || folder.container != Container.WORKSPACE ||
                    db.workspacePageDao().getById(destinationPageId) == null
                ) return@withTransaction false
                val grid = readGrid()
                val cell = grid.cellForPosition(x, y) ?: return@withTransaction false
                val source = folderDao.getAll().atPlacement(folder) ?: return@withTransaction false
                val current = grid.position(source.cellIndex, source.exactX, source.exactY)
                if (source.pageId == destinationPageId && current == WorkspacePosition(x, y)) {
                    if (expectedToken != null && expectedToken != planSubgridDisplacements(destinationPageId, grid, x, y, null, folder.id)?.token) return@withTransaction false
                    return@withTransaction true
                }
                if (!displaceForSubgrid(destinationPageId, grid, x, y, excludedFolderId = source.id, expectedToken = expectedToken)) return@withTransaction false
                val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
                folderDao.updateWorkspacePosition(source.id, cell, destinationPageId, x.takeIf { fractional }, y.takeIf { fractional })
                true
            }
        }

    internal suspend fun moveDockPinToPosition(pinId: Long, destinationPageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null, sourceSlot: Int? = null): Boolean =
        mutationMutex.withLock {
            db.withTransaction {
                if (workspacePreferences.layoutLocked || db.workspacePageDao().getById(destinationPageId) == null) return@withTransaction false
                val source = dao.getAll().firstOrNull { it.isDockPin(pinId) } ?: return@withTransaction false
                if (sourceSlot != null && source.cellIndex != sourceSlot) return@withTransaction false
                val grid = readGrid()
                val cell = grid.cellForPosition(x, y) ?: return@withTransaction false
                if (!displaceForSubgrid(destinationPageId, grid, x, y, expectedToken = expectedToken)) return@withTransaction false
                val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
                dao.updatePlacement(source.id, Container.WORKSPACE.name, cell, destinationPageId, x.takeIf { fractional }, y.takeIf { fractional })
                true
            }
        }

    internal suspend fun moveDockFolderToPosition(folder: Folder, destinationPageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null): Boolean =
        mutationMutex.withLock {
            db.withTransaction {
                if (workspacePreferences.layoutLocked || db.workspacePageDao().getById(destinationPageId) == null ||
                    folder.container != Container.DOCK || folder.pageId != null
                ) return@withTransaction false
                val source = folderDao.getById(folder.id) ?: return@withTransaction false
                if (source.container != Container.DOCK.name || source.pageId != folder.pageId ||
                    source.cellIndex != folder.cellIndex || source.exactX != folder.exactX || source.exactY != folder.exactY
                ) return@withTransaction false
                val grid = readGrid()
                val cell = grid.cellForPosition(x, y) ?: return@withTransaction false
                if (!displaceForSubgrid(destinationPageId, grid, x, y, expectedToken = expectedToken)) return@withTransaction false
                val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
                folderDao.update(source.copy(container = Container.WORKSPACE.name, pageId = destinationPageId,
                    cellIndex = cell, exactX = x.takeIf { fractional }, exactY = y.takeIf { fractional }))
                true
            }
        }

    internal suspend fun moveFolderMemberToPosition(
        pinId: Long, folderId: Long, sourcePageId: Long?, destinationPageId: Long, x: Float, y: Float,
        expectedToken: SubgridLayoutToken? = null,
    ): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked || db.workspacePageDao().getById(destinationPageId) == null) return@withTransaction false
            val folder = folderDao.getById(folderId) ?: return@withTransaction false
            if (folder.pageId != sourcePageId || !dao.hasFolderMember(pinId, folderId)) return@withTransaction false
            val grid = readGrid()
            val cell = grid.cellForPosition(x, y) ?: return@withTransaction false
            if (!displaceForSubgrid(destinationPageId, grid, x, y, expectedToken = expectedToken)) return@withTransaction false
            val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
            promoteMemberToWorkspace(pinId, cell, destinationPageId, folderId, x.takeIf { fractional }, y.takeIf { fractional })
            true
        }
    }

    internal suspend fun insertWorkspaceAtPosition(app: LauncherApp, pageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null): Boolean =
        mutationMutex.withLock {
            db.withTransaction {
                if (app.key.shortcutId != null || app.key.legacyId != null || workspacePreferences.layoutLocked || db.workspacePageDao().getById(pageId) == null) return@withTransaction false
                val grid = readGrid()
                val cell = grid.cellForPosition(x, y) ?: return@withTransaction false
                if (!displaceForSubgrid(pageId, grid, x, y, expectedToken = expectedToken)) return@withTransaction false
                val fractional = x != kotlin.math.floor(x) || y != kotlin.math.floor(y)
                dao.insert(
                    pinEntity(app.key, Container.WORKSPACE, cell, pageId = pageId, publisherLabel = actionPinLabel(app))
                        .copy(exactX = x.takeIf { fractional }, exactY = y.takeIf { fractional }),
                )
                true
            }
        }

    internal suspend fun catalogPlacementToken(
        pageId: Long,
        anchor: Int,
        access: FolderRenameAccess,
        generation: Long,
    ): SubgridLayoutToken? = mutationMutex.withLock {
        db.withTransaction { readCatalogPlacement(pageId, anchor, access, generation) }
    }

    /** Caller holds the mutation mutex and a Room transaction. Never accept a displacement. */
    private suspend fun readCatalogPlacement(
        pageId: Long,
        anchor: Int,
        access: FolderRenameAccess,
        generation: Long,
    ): SubgridLayoutToken? {
        if (!widgetMutationAllowed(access, generation) || savedActivePageId() != pageId ||
            db.workspacePageDao().getById(pageId) == null
        ) return null
        val grid = readGrid()
        if (!grid.isValidCell(anchor)) return null
        val preview = planSubgridDisplacements(
            pageId, grid, grid.columnOf(anchor).toFloat(), grid.rowOf(anchor).toFloat(), null, null,
        ) ?: return null
        return preview.token.takeIf { preview.moves.isEmpty() && widgetMutationAllowed(access, generation) }
    }

    private fun AppKey.validCatalogKey(jumpTarget: PageTarget?): Boolean {
        fun validName(value: String) = value.isNotEmpty() && value.first() != '.' && value.last() != '.' &&
            ".." !in value && value.none { it.isWhitespace() || it.isISOControl() || it == '/' || it == ':' }
        if (shortcutId != null || legacyId != null || userSerial < 0 || !validName(packageName)) return false
        if (!className.startsWith(LAUNCHER_ACTION_PREFIX)) return jumpTarget == null && validName(className)
        val binding = launcherActionBinding(LAUNCHER_ACTION_OWNER, personalProfileSerial() ?: return false) ?: return false
        return binding.pageTarget == jumpTarget
    }

    private fun SubgridLayoutToken.catalogCells(anchor: Int, count: Int): List<Int> {
        if (count == 1) return listOf(anchor)
        val occupied = mutableSetOf<Int>()
        for ((_, _, position) in occupants) {
            val cell = grid.cellForPosition(position.x, position.y) ?: return emptyList()
            occupied.addAll(grid.coveredCells(cell, position.x, position.y))
        }
        for (widget in widgets) occupied.addAll(widgetCells(widget, grid) ?: return emptyList())
        return buildList {
            for (offset in 0 until grid.capacity) {
                val cell = (anchor + offset) % grid.capacity
                if (cell !in occupied) add(cell)
                if (size == count) break
            }
        }
    }

    internal suspend fun placeCatalogSelection(
        keys: List<AppKey>,
        asFolder: Boolean,
        anchor: Int,
        expected: SubgridLayoutToken,
        access: FolderRenameAccess,
        generation: Long,
        available: (AppKey) -> Boolean,
        jumpTarget: PageTarget? = null,
    ): Boolean = mutationMutex.withLock {
        val selected = keys.toSet()
        if (selected.isEmpty() || selected.size != keys.size ||
            (jumpTarget != null && (asFolder || selected.size != 1 || !jumpTarget.isValid())) ||
            selected.any { !it.validCatalogKey(jumpTarget) }
        ) return@withLock false
        fun permitted() = widgetMutationAllowed(access, generation) && selected.all(available) &&
            widgetMutationAllowed(access, generation)
        try {
            db.withTransaction {
                val pageId = expected.pageId
                val current = readCatalogPlacement(pageId, anchor, access, generation) ?: return@withTransaction false
                if (current != expected || (jumpTarget != null &&
                        db.workspacePageDao().getById(jumpTarget.pageId)?.pageTargetGeneration != jumpTarget.generation)
                ) return@withTransaction false
                val cells = current.catalogCells(anchor, if (asFolder) 1 else selected.size)
                if ((!asFolder && cells.size != selected.size) || !permitted()) return@withTransaction false
                if (asFolder) {
                    val id = folderDao.insert(FolderEntity(title = "", cellIndex = anchor, pageId = pageId))
                    selected.forEachIndexed { rank, key -> insertFolderMember(key, id, rank, null) }
                } else {
                    selected.forEachIndexed { index, key ->
                        dao.insert(pinEntity(key, Container.WORKSPACE, cells[index], pageId = pageId))
                    }
                }
                if (!permitted()) throw FolderSelectionRevoked()
                true
            }
        } catch (_: FolderSelectionRevoked) {
            false
        }
    }

    /**
     * Inserts a top-level app (for example dragged from the drawer) into an empty
     * workspace [cell]. Returns false when the cell is occupied by an app or folder.
     */
    suspend fun insertWorkspaceAt(
        app: LauncherApp,
        cell: Int,
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
    ): Boolean = mutationMutex.withLock {
        if (app.key.legacyId != null || !readGrid().isValidCell(cell) || db.workspacePageDao().getById(pageId) == null) return@withLock false
        if (cellIsOccupied(dao.getAll(), pageId, cell)) return@withLock false
        insertWorkspaceApp(app, cell, pageId)
        true
    }

    /**
     * Inserts a top-level app at [slot], displacing entries into a vacancy on
     * the same dock page in a single transaction. Returns false if insertion is not possible.
     */
    internal suspend fun insertIntoDock(
        app: LauncherApp, slot: Int, expected: DockPlacementExpectation? = null,
        desiredIds: (suspend (Set<String>) -> Boolean)? = null,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean = mutationMutex.withLock {
        if (!shortcutMutationAllowed(expectedSource)) return@withLock false
        val commit: suspend () -> Boolean = {
            db.withTransaction {
                if (app.key.legacyId != null || !shortcutMutationAllowed(expectedSource)) return@withTransaction false
                val slots = dockSlots()
                val geometry = readDockGrid()
                if (!dockTargetIsCurrent(slots, slot, expected)) return@withTransaction false
                val placeholder = DockIdentity.App(0)
                val planned = DockOrdering.insertAt(slots, placeholder, slot, geometry.dockCapacity, geometry.dockPageCount)
                    ?: return@withTransaction false
                if (!shortcutMutationAllowed(expectedSource)) return@withTransaction false
                val id = dao.insert(pinEntity(app.key, Container.DOCK, slot, publisherLabel = actionPinLabel(app)))
                writeDockSlots(planned.mapValues { (_, identity) -> if (identity == placeholder) DockIdentity.App(id) else identity })
                if (expectedSource != null && !shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                true
            }
        }
        if (desiredIds != null) {
            commitSubgridFolderDrop(app, SubgridFolderDropSource.Drawer, desiredIds, expectedSource, commit)
        } else if (expectedSource == null) commit() else false
    }

    internal suspend fun moveWorkspacePinToDockAtPosition(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        sourceExactX: Float?,
        sourceExactY: Float?,
        slot: Int,
        expected: DockPlacementExpectation? = null,
    ): DockMoveResult = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction DockMoveResult.SOURCE_MISSING
            val source = dao.getAll().firstOrNull {
                it.id == pinId && it.isOnPage(sourcePageId) && it.cellIndex == sourceCell &&
                    it.exactX == sourceExactX && it.exactY == sourceExactY
            } ?: return@withTransaction DockMoveResult.SOURCE_MISSING
            val slots = dockSlots()
            val geometry = readDockGrid()
            if (!dockTargetIsCurrent(slots, slot, expected)) return@withTransaction DockMoveResult.FULL
            val planned = DockOrdering.insertAt(slots, DockIdentity.App(source.id), slot, geometry.dockCapacity, geometry.dockPageCount)
                ?: return@withTransaction DockMoveResult.FULL
            if (workspacePreferences.layoutLocked) return@withTransaction DockMoveResult.SOURCE_MISSING
            dao.updatePlacement(source.id, Container.DOCK.name, slot, pageId = null)
            writeDockSlots(planned)
            DockMoveResult.MOVED
        }
    }

    /**
     * Moves the pin at [fromCell] on [pageId] into dock [slot], displacing
     * existing entries into a vacancy on the same dock page.
     */
    internal suspend fun moveWorkspaceToDock(
        app: LauncherApp,
        fromCell: Int,
        slot: Int,
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
        expected: DockPlacementExpectation? = null,
        sourcePinId: Long? = null,
    ): DockMoveResult = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction DockMoveResult.SOURCE_MISSING
            val source = workspacePinAt(dao.getAll(), app.key, pageId, fromCell)
                ?: return@withTransaction DockMoveResult.SOURCE_MISSING
            if (sourcePinId != null && sourcePinId != source.id) return@withTransaction DockMoveResult.SOURCE_MISSING
            val slots = dockSlots()
            val geometry = readDockGrid()
            if (!dockTargetIsCurrent(slots, slot, expected)) return@withTransaction DockMoveResult.FULL
            val planned = DockOrdering.insertAt(slots, DockIdentity.App(source.id), slot, geometry.dockCapacity, geometry.dockPageCount)
                ?: return@withTransaction DockMoveResult.FULL
            if (workspacePreferences.layoutLocked) return@withTransaction DockMoveResult.SOURCE_MISSING
            dao.updatePlacement(source.id, Container.DOCK.name, slot, pageId = null)
            writeDockSlots(planned)
            DockMoveResult.MOVED
        }
    }

    /**
     * Drag-and-drop from the dock into the workspace grid at [cell]. Returns false
     * when the cell is occupied (the icon returns home). Only the top-level entry
     * moves: a dock row that is a hidden folder member never matches the source.
     */
    suspend fun moveDockToWorkspace(
        pinId: Long,
        cell: Int,
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
        sourceSlot: Int? = null,
    ): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction false
            if (!readGrid().isValidCell(cell) || db.workspacePageDao().getById(pageId) == null) return@withTransaction false
            val items = dao.getAll()
            val source = items.firstOrNull { it.isDockPin(pinId) } ?: return@withTransaction false
            if (sourceSlot != null && source.cellIndex != sourceSlot) return@withTransaction false
            if (cellIsOccupied(items, pageId, cell)) return@withTransaction false
            if (workspacePreferences.layoutLocked) return@withTransaction false
            dao.updatePlacement(source.id, Container.WORKSPACE.name, cell, pageId)
            true
        }
    }

    /** Reorders a dock entry to [slot] (dragging sideways inside the dock). */
    suspend fun reorderDock(pinId: Long, slot: Int): Boolean {
        return reorderDockEntry(DockIdentity.App(pinId), slot)
    }

    internal suspend fun reorderDockEntry(
        identity: DockIdentity,
        slot: Int,
        expected: DockPlacementExpectation? = null,
        sourceSlot: Int? = null,
    ): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction false
            val slots = dockSlots()
            if (identity !in slots.values || (sourceSlot != null && slots[sourceSlot] != identity)) return@withTransaction false
            if (!dockTargetIsCurrent(slots, slot, expected)) return@withTransaction false
            val geometry = readDockGrid()
            val planned = DockOrdering.insertAt(slots, identity, slot, geometry.dockCapacity, geometry.dockPageCount)
                ?: return@withTransaction false
            if (workspacePreferences.layoutLocked) return@withTransaction false
            writeDockSlots(planned)
            true
        }
    }

    internal suspend fun moveFolderToDock(folder: Folder, slot: Int, expected: DockPlacementExpectation? = null): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked || folder.container != Container.WORKSPACE || folder.pageId == null) return@withTransaction false
            val saved = folderDao.getById(folder.id) ?: return@withTransaction false
            if (saved.pageId != folder.pageId || saved.cellIndex != folder.cellIndex || saved.container != Container.WORKSPACE.name ||
                saved.exactX != folder.exactX || saved.exactY != folder.exactY
            ) return@withTransaction false
            val slots = dockSlots()
            val geometry = readDockGrid()
            if (!dockTargetIsCurrent(slots, slot, expected)) return@withTransaction false
            val planned = DockOrdering.insertAt(slots, DockIdentity.Folder(folder.id), slot, geometry.dockCapacity, geometry.dockPageCount)
                ?: return@withTransaction false
            if (workspacePreferences.layoutLocked) return@withTransaction false
            folderDao.update(saved.copy(container = Container.DOCK.name, pageId = null, cellIndex = slot, exactX = null, exactY = null))
            writeDockSlots(planned)
            true
        }
    }

    internal suspend fun moveDockFolderToWorkspace(folder: Folder, pageId: Long, cell: Int): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction false
            val saved = folderDao.getById(folder.id) ?: return@withTransaction false
            if (saved.container != Container.DOCK.name || saved.pageId != null || saved.cellIndex != folder.cellIndex) return@withTransaction false
            if (db.workspacePageDao().getById(pageId) == null || !readGrid().isValidCell(cell) ||
                cellIsOccupied(dao.getAll(), pageId, cell)
            ) return@withTransaction false
            folderDao.update(saved.copy(container = Container.WORKSPACE.name, pageId = pageId, cellIndex = cell, exactX = null, exactY = null))
            true
        }
    }

    // Folders -------------------------------------------------------------------

    internal sealed interface FolderDropSource {
        /** The moved pin's own placement, which may be on another page than the drop target. */
        data class Workspace(
            val cell: Int,
            val pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
            val pinId: Long? = null,
            val exactX: Float? = null,
            val exactY: Float? = null,
        ) : FolderDropSource
        data class Dock(val pinId: Long, val slot: Int? = null) : FolderDropSource
        data object Drawer : FolderDropSource
    }

    internal sealed interface SubgridFolderDropSource {
        data class Workspace(val pinId: Long, val pageId: Long, val cell: Int, val exactX: Float?, val exactY: Float?) : SubgridFolderDropSource
        data class Dock(val pinId: Long, val slot: Int? = null) : SubgridFolderDropSource
        data object Drawer : SubgridFolderDropSource
    }

    private fun subgridFolderDropPin(
        items: List<WorkspaceItemEntity>, key: AppKey, source: SubgridFolderDropSource,
    ): WorkspaceItemEntity? = when (source) {
        is SubgridFolderDropSource.Workspace -> items.firstOrNull {
            it.id == source.pinId && it.isOnPage(source.pageId) && it.cellIndex == source.cell &&
                it.exactX == source.exactX && it.exactY == source.exactY && it.hasKey(key)
        }
        is SubgridFolderDropSource.Dock -> items.firstOrNull {
            it.isDockPin(source.pinId) && it.hasKey(key) && (source.slot == null || it.cellIndex == source.slot)
        }
        SubgridFolderDropSource.Drawer -> null
    }

    private suspend fun shortcutDragSourcePresent(source: ShortcutDragSource): Boolean =
        dao.getAll().any {
            it.id == source.pinId && it.cellIndex == source.cell && it.hasKey(source.key) &&
                (if (source.pageId == null) it.isDockPin(source.pinId) else it.isOnPage(source.pageId))
        }

    private suspend fun shortcutDragSourceCurrent(app: LauncherApp, source: ShortcutDragSource?): Boolean {
        if (source == null) return true
        if (app.key.shortcutId == null || source.key.shortcutId != null || source.key.legacyId != null ||
            source.key.packageName != app.key.packageName || source.key.className != app.key.className ||
            source.key.userSerial != app.key.userSerial) return false
        return shortcutDragSourcePresent(source)
    }

    /** Caller holds the mutation mutex. */
    private suspend fun commitSubgridFolderDrop(
        app: LauncherApp,
        source: SubgridFolderDropSource,
        desiredIds: (suspend (Set<String>) -> Boolean)?,
        expectedSource: ShortcutDragSource? = null,
        commit: suspend () -> Boolean,
    ): Boolean {
        if (!shortcutMutationAllowed(expectedSource)) return false
        val key = app.key
        val shortcutId = key.shortcutId
        if (expectedSource != null && (source != SubgridFolderDropSource.Drawer || !shortcutDragSourceCurrent(app, expectedSource))) return false
        if (source != SubgridFolderDropSource.Drawer || shortcutId == null) return commit()
        val updatePins = desiredIds ?: return false
        if (expectedSource == null && dao.getAll().any {
                it.packageName == key.packageName && it.userSerial == key.userSerial && it.shortcutId == shortcutId
            }) return false
        val previousIds = shortcutIdsLocked(key.packageName, key.userSerial)
        return withContext(NonCancellable) {
            try {
                if (!updatePins(previousIds + shortcutId)) {
                    runCatching { updatePins(previousIds) }
                    return@withContext false
                }
                if (!shortcutMutationAllowed(expectedSource) || !shortcutDragSourceCurrent(app, expectedSource)) {
                    runCatching { updatePins(previousIds) }
                    return@withContext false
                }
                if (!commit()) {
                    runCatching { updatePins(previousIds) }
                    return@withContext false
                }
                true
            } catch (_: Exception) {
                runCatching { updatePins(previousIds) }
                false
            }
        }
    }

    internal suspend fun createFolderAtPosition(
        dragged: LauncherApp, targetPinId: Long, targetPageId: Long, targetCell: Int,
        targetExactX: Float?, targetExactY: Float?, x: Float, y: Float, defaultTitle: String,
        source: SubgridFolderDropSource, desiredIds: (suspend (Set<String>) -> Boolean)? = null,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean = mutationMutex.withLock {
        if (!shortcutMutationAllowed(expectedSource)) return@withLock false
        commitSubgridFolderDrop(dragged, source, desiredIds, expectedSource) {
            db.withTransaction {
                if (!shortcutMutationAllowed(expectedSource) || db.workspacePageDao().getById(targetPageId) == null) return@withTransaction false
                val items = dao.getAll()
                val target = items.firstOrNull {
                    it.id == targetPinId && it.isOnPage(targetPageId) && it.cellIndex == targetCell &&
                        it.exactX == targetExactX && it.exactY == targetExactY
                } ?: return@withTransaction false
                val grid = readGrid()
                if (grid.position(targetCell, targetExactX, targetExactY) != WorkspacePosition(x, y)) return@withTransaction false
                val draggedItem = if (source == SubgridFolderDropSource.Drawer) {
                    if (expectedSource == null && target.hasKey(dragged.key)) return@withTransaction false
                    null
                } else {
                    subgridFolderDropPin(items, dragged.key, source) ?: return@withTransaction false
                }
                if (draggedItem?.id == target.id ||
                    !positionIsFree(items, folderDao.getAll(), targetPageId, targetCell, targetExactX, targetExactY, excludedItemId = target.id)
                ) return@withTransaction false
                val folderId = folderDao.insert(FolderEntity(title = defaultTitle, cellIndex = targetCell, pageId = targetPageId, exactX = targetExactX, exactY = targetExactY))
                dao.updateFolder(target.id, folderId)
                if (draggedItem == null) insertFolderMember(dragged.key, folderId, targetCell + 1, actionPinLabel(dragged))
                else dao.updateFolder(draggedItem.id, folderId)
                if (expectedSource != null && !shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                true
            }
        }
    }

    internal suspend fun addToFolderAtPosition(
        app: LauncherApp, folder: Folder, x: Float, y: Float, source: SubgridFolderDropSource,
        desiredIds: (suspend (Set<String>) -> Boolean)? = null,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean = mutationMutex.withLock {
        if (!shortcutMutationAllowed(expectedSource)) return@withLock false
        commitSubgridFolderDrop(app, source, desiredIds, expectedSource) {
            db.withTransaction {
                if (!shortcutMutationAllowed(expectedSource) || folder.container != Container.WORKSPACE || folder.pageId == null ||
                    db.workspacePageDao().getById(folder.pageId) == null
                ) return@withTransaction false
                val folders = folderDao.getAll()
                val saved = folders.atPlacement(folder) ?: return@withTransaction false
                val position = readGrid().position(saved.cellIndex, saved.exactX, saved.exactY)
                    ?: return@withTransaction false
                if (position != WorkspacePosition(x, y)) return@withTransaction false
                val items = dao.getAll()
                if (!positionIsFree(items, folders, folder.pageId, saved.cellIndex, saved.exactX, saved.exactY, excludedFolderId = saved.id)) {
                    return@withTransaction false
                }
                val members = items.filter { it.folderId == saved.id }
                val entry = if (source == SubgridFolderDropSource.Drawer) {
                    if (expectedSource == null && members.any { it.hasKey(app.key) }) return@withTransaction false
                    null
                } else {
                    subgridFolderDropPin(items, app.key, source) ?: return@withTransaction false
                }
                val rank = (members.maxOfOrNull { it.cellIndex } ?: -1) + 1
                if (entry == null) insertFolderMember(app.key, saved.id, rank, actionPinLabel(app))
                else {
                    dao.updateFolder(entry.id, saved.id)
                    dao.updateCellIndex(entry.id, rank)
                }
                if (expectedSource != null && !shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                true
            }
        }
    }

    internal suspend fun createDockFolder(
        dragged: LauncherApp,
        targetPinId: Long,
        defaultTitle: String,
        source: FolderDropSource,
        expected: DockPlacementExpectation? = null,
        desiredIds: (suspend (Set<String>) -> Boolean)? = null,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean = mutationMutex.withLock {
        if (!shortcutMutationAllowed(expectedSource)) return@withLock false
        val commit: suspend () -> Boolean = {
            db.withTransaction {
                if (!shortcutMutationAllowed(expectedSource)) return@withTransaction false
                val items = dao.getAll()
                val target = items.firstOrNull { it.isDockPin(targetPinId) } ?: return@withTransaction false
                if (expected != null && (expected.occupant != DockIdentity.App(target.id) ||
                        !dockTargetIsCurrent(dockSlots(), target.cellIndex, expected))
                ) return@withTransaction false
                val draggedItem = if (source == FolderDropSource.Drawer) {
                    if (expectedSource == null && target.hasKey(dragged.key)) return@withTransaction false
                    null
                } else {
                    folderDropPin(items, dragged.key, source) ?: return@withTransaction false
                }
                if (draggedItem?.id == target.id) return@withTransaction false
                if (!shortcutMutationAllowed(expectedSource)) return@withTransaction false
                val folderId = folderDao.insert(
                    FolderEntity(title = defaultTitle, cellIndex = target.cellIndex, pageId = null, container = Container.DOCK.name),
                )
                dao.updateFolder(target.id, folderId)
                dao.updateCellIndex(target.id, 0)
                if (draggedItem == null) {
                    insertFolderMember(dragged.key, folderId, 1, actionPinLabel(dragged))
                } else {
                    dao.updateFolder(draggedItem.id, folderId)
                    dao.updateCellIndex(draggedItem.id, 1)
                }
                if (expectedSource != null && !shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                true
            }
        }
        if (desiredIds != null && source == FolderDropSource.Drawer) {
            commitSubgridFolderDrop(dragged, SubgridFolderDropSource.Drawer, desiredIds, expectedSource, commit)
        } else if (desiredIds == null && expectedSource == null) commit() else false
    }

    /**
     * Creates a folder from an occupied cell and a dropped app. Drawer apps
     * add a new member; workspace and dock pins are moved, not copied.
     */
    internal suspend fun createFolderFromDrop(
        dragged: LauncherApp,
        targetCell: Int,
        defaultTitle: String,
        source: FolderDropSource,
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
        expectedTargetPinId: Long? = null,
        expectedTarget: AppKey? = null,
    ): Boolean = mutationMutex.withLock {
        // Roll back the folder row if either membership update fails.
        db.withTransaction {
            if (workspacePreferences.layoutLocked || !readGrid().isValidCell(targetCell)) return@withTransaction false
            val items = dao.getAll()
            val target = items.firstOrNull {
                it.isOnPage(pageId) && it.cellIndex == targetCell
            } ?: return@withTransaction false
            if (expectedTarget != null && !target.hasKey(expectedTarget)) return@withTransaction false
            if (expectedTargetPinId != null && expectedTargetPinId != target.id) return@withTransaction false
            val copying = source == FolderDropSource.Drawer
            val key = dragged.key
            val draggedItem = if (copying) {
                if (target.hasKey(key)) return@withTransaction false
                null
            } else {
                folderDropPin(items, key, source) ?: return@withTransaction false
            }
            if (draggedItem?.id == target.id || folderAtCell(pageId, targetCell) != null) return@withTransaction false
            val grid = readGrid()
            if (db.widgetDao().forPage(pageId).any { targetCell in widgetCells(it, grid).orEmpty() }) return@withTransaction false
            if (workspacePreferences.layoutLocked) return@withTransaction false
            val folderId = folderDao.insert(FolderEntity(title = defaultTitle, cellIndex = targetCell, pageId = pageId, exactX = target.exactX, exactY = target.exactY))
            dao.updateFolder(target.id, folderId)
            if (draggedItem == null) insertFolderMember(key, folderId, targetCell + 1, actionPinLabel(dragged))
            else dao.updateFolder(draggedItem.id, folderId)
            true
        }
    }

    /** Adds a drawer copy or moves an existing top-level pin into a folder. */
    internal suspend fun addToFolder(
        app: LauncherApp,
        folderId: Long,
        source: FolderDropSource,
        expected: DockPlacementExpectation? = null,
        expectedFolder: Folder? = null,
        desiredIds: (suspend (Set<String>) -> Boolean)? = null,
        expectedSource: ShortcutDragSource? = null,
        expectedPageId: Long? = null,
        expectedCell: Int? = null,
    ): Boolean =
        mutationMutex.withLock {
            if (!shortcutMutationAllowed(expectedSource)) return@withLock false
            val commit: suspend () -> Boolean = {
                db.withTransaction {
                    if (!shortcutMutationAllowed(expectedSource)) return@withTransaction false
                    val folder = folderDao.getById(folderId) ?: return@withTransaction false
                    if (expectedPageId != null && (folder.pageId != expectedPageId || folder.container == Container.DOCK.name)) return@withTransaction false
                    if (expectedCell != null && folder.cellIndex != expectedCell) return@withTransaction false
                    if (expectedFolder != null && (expectedFolder.id != folderId || folderDao.getAll().atPlacement(expectedFolder) == null)) return@withTransaction false
                    if (expected != null && (folder.container != Container.DOCK.name || folder.cellIndex != expected.slot ||
                            expected.occupant != DockIdentity.Folder(folderId) ||
                            !dockTargetIsCurrent(dockSlots(), folder.cellIndex, expected))
                    ) return@withTransaction false
                    val items = dao.getAll()
                    val key = app.key
                    val members = items.filter { it.folderId == folderId }
                    val entry = if (source == FolderDropSource.Drawer) {
                        if (expectedSource == null && members.any { it.hasKey(key) }) return@withTransaction false
                        null
                    } else {
                        folderDropPin(items, key, source) ?: return@withTransaction false
                    }
                    val position = (members.maxOfOrNull { it.cellIndex } ?: -1) + 1
                    if (!shortcutMutationAllowed(expectedSource)) return@withTransaction false
                    if (entry == null) {
                        insertFolderMember(key, folderId, position, actionPinLabel(app))
                    } else {
                        dao.updateFolder(entry.id, folderId)
                        dao.updateCellIndex(entry.id, position)
                    }
                    if (expectedSource != null && !shortcutMutationAllowed(expectedSource)) throw PinEditLockRevoked()
                    true
                }
            }
            if (desiredIds != null && source == FolderDropSource.Drawer) {
                commitSubgridFolderDrop(app, SubgridFolderDropSource.Drawer, desiredIds, expectedSource, commit)
            } else if (desiredIds == null && expectedSource == null) commit() else false
        }

    internal suspend fun folderSelectionSnapshot(
        folder: Folder, access: FolderRenameAccess, generation: Long,
    ): FolderSelectionSnapshot? = mutationMutex.withLock {
        db.withTransaction {
            if (!widgetMutationAllowed(access, generation) || folderDao.getAll().atPlacement(folder) == null) {
                return@withTransaction null
            }
            val members = dao.folderMembersInOrder(folder.id).map { it.folderSelectionMember() }
            if (!widgetMutationAllowed(access, generation)) null else FolderSelectionSnapshot(folder, members)
        }
    }

    internal suspend fun saveFolderSelection(
        snapshot: FolderSelectionSnapshot,
        removed: Set<AppKey>,
        added: List<LauncherApp>,
        access: FolderRenameAccess,
        generation: Long,
        locale: Locale,
        resolveLabels: (Set<AppKey>) -> Map<AppKey, String>,
        available: (AppKey) -> Boolean,
    ): Boolean = mutationMutex.withLock {
        val addedKeys = added.map { it.key }
        val changedKeys = removed + addedKeys
        fun validKey(key: AppKey) = key.shortcutId == null && key.legacyId == null &&
            key.userSerial >= 0 && key.packageName.isNotBlank() && key.className.isNotBlank()
        fun permitted() = widgetMutationAllowed(access, generation) && changedKeys.all(available) &&
            widgetMutationAllowed(access, generation)
        if (changedKeys.isEmpty() || addedKeys.distinct().size != addedKeys.size ||
            changedKeys.any { !validKey(it) } || removed.any { it in addedKeys }
        ) return@withLock false
        if (!widgetMutationAllowed(access, generation)) return@withLock false
        val labelKeys = if (added.isEmpty() || snapshot.members.count { it.key !in removed } < 2) emptySet() else snapshot.members.asSequence()
            .filter { it.key !in removed }.map { it.key }.toMutableSet().apply { addAll(addedKeys) }
        val labels = if (labelKeys.isEmpty()) emptyMap() else resolveLabels(labelKeys)
        try {
            db.withTransaction {
                if (!permitted() || folderDao.getAll().atPlacement(snapshot.folder) == null) return@withTransaction false
                val members = dao.folderMembersInOrder(snapshot.folder.id)
                val current = members.map { it.folderSelectionMember() }
                if (current != snapshot.members ||
                    removed.any { key -> current.none { it.key == key } } ||
                    addedKeys.any { key -> current.any { it.key == key } }
                ) return@withTransaction false
                val survivors = if (labelKeys.isEmpty()) emptyList() else members.zip(current).filter { (_, member) -> member.key !in removed }
                val memberLabels = if (survivors.isEmpty()) emptyList() else survivors.mapNotNull { (row, member) ->
                    labels[member.key]?.takeUnless { row.legacyRecreate }?.let { row.customLabel ?: it }
                }
                val labelsComplete = added.isNotEmpty() && survivors.size >= 2 && memberLabels.size == survivors.size &&
                    addedKeys.all { it in labels }
                val collation = if (labelsComplete) folderLabelCollator(locale) else null
                val merge = collation != null &&
                    memberLabels.zipWithNext().all { (left, right) -> collation.compare(left, right) <= 0 }
                val rankLabels = if (merge) survivors.mapIndexed { index, (_, member) ->
                    member.id to memberLabels[index]
                }.toMap().toMutableMap() else null
                var rank = members.maxOfOrNull { it.cellIndex } ?: -1
                if (rank.toLong() + added.size > Int.MAX_VALUE) return@withTransaction false
                if (!permitted()) return@withTransaction false
                for (member in current) if (member.key in removed) dao.deleteById(member.id)
                for (app in added) {
                    val id = insertFolderMember(app.key, snapshot.folder.id, ++rank, actionPinLabel(app))
                    rankLabels?.put(id, labels.getValue(app.key))
                }
                if (rankLabels != null) {
                    val ordered = dao.folderMembersInOrder(snapshot.folder.id).sortedWith { left, right ->
                        collation!!.compare(rankLabels.getValue(left.id), rankLabels.getValue(right.id))
                    }
                    for ((index, member) in ordered.withIndex()) {
                        if (member.cellIndex != index) dao.updateCellIndex(member.id, index)
                    }
                }
                dissolveIfSparse(snapshot.folder.id)
                if (!permitted() || (labelsComplete && (resolveLabels(labelKeys) != labels || !permitted()))) throw FolderSelectionRevoked()
                true
            }
        } catch (_: FolderSelectionRevoked) {
            false
        }
    }

    private suspend fun insertFolderMember(key: AppKey, folderId: Long, position: Int, publisherLabel: String?): Long =
        dao.insert(pinEntity(key, Container.WORKSPACE, position, folderId = folderId, publisherLabel = publisherLabel))

    private fun folderDropPin(
        items: List<WorkspaceItemEntity>,
        key: AppKey,
        source: FolderDropSource,
    ): WorkspaceItemEntity? = when (source) {
        is FolderDropSource.Workspace -> workspacePinAt(items, key, source.pageId, source.cell)?.takeIf {
            source.pinId == null || (it.id == source.pinId && it.exactX == source.exactX && it.exactY == source.exactY)
        }
        is FolderDropSource.Dock -> items.firstOrNull {
            it.isDockPin(source.pinId) && it.hasKey(key) && (source.slot == null || it.cellIndex == source.slot)
        }
        FolderDropSource.Drawer -> null
    }

    private fun WorkspaceItemEntity.isDockPin(pinId: Long): Boolean =
        id == pinId && container == Container.DOCK.name && folderId == null

    private fun WorkspaceItemEntity.hasKey(key: AppKey): Boolean =
        packageName == key.packageName && className == key.className && userSerial == key.userSerial &&
            shortcutId == key.shortcutId && legacyId == key.legacyId

    /**
     * Returns the selected pin of [folderId] to the first free grid cell. If the folder
     * dissolves, its last member returns to the folder cell in the same transaction.
     * Reports insufficient space separately from a missing folder or membership.
     */
    internal suspend fun removeFromFolder(pinId: Long, folderId: Long, destinationPageId: Long? = null): FolderRemovalResult = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction FolderRemovalResult.UNAVAILABLE
            val items = dao.getAll()
            if (items.none { it.id == pinId && it.folderId == folderId }) return@withTransaction FolderRemovalResult.UNAVAILABLE
            val folder = folderDao.getById(folderId) ?: return@withTransaction FolderRemovalResult.UNAVAILABLE
            val pageId = folder.pageId ?: destinationPageId ?: return@withTransaction FolderRemovalResult.UNAVAILABLE
            if (db.workspacePageDao().getById(pageId) == null) return@withTransaction FolderRemovalResult.UNAVAILABLE
            val occupied = occupiedCells(items, folderDao.getAll(), pageId)
            val cell = readGrid().firstFreeCell(occupied) ?: return@withTransaction FolderRemovalResult.NO_ROOM
            if (workspacePreferences.layoutLocked) return@withTransaction FolderRemovalResult.UNAVAILABLE
            promoteMemberToWorkspace(pinId, cell, pageId, folderId)
            FolderRemovalResult.REMOVED
        }
    }

    /** Inserts the moving pin at the target pin's current rank, shifting intervening members. */
    internal suspend fun reorderFolderMember(
        folderId: Long,
        pageId: Long?,
        pinId: Long,
        targetId: Long,
    ): Boolean = mutationMutex.withLock {
        if (workspacePreferences.layoutLocked || pinId == targetId) return@withLock false
        if (folderDao.getById(folderId)?.pageId != pageId) return@withLock false
        val members = dao.folderMembersInOrder(folderId)
        val from = members.indexOfFirst { it.id == pinId }
        val to = members.indexOfFirst { it.id == targetId }
        if (from < 0 || to < 0) return@withLock false
        writeFolderRanks(members.size) { index ->
            val previousIndex = when {
                index == to -> from
                from < to && index in from until to -> index + 1
                to < from && index > to && index <= from -> index - 1
                else -> index
            }
            members[previousIndex]
        }
        true
    }

    /** Sorts the currently visible labels; unavailable members keep their ordinal slots. */
    internal suspend fun sortFolderMembers(
        folderId: Long,
        pageId: Long?,
        labels: Map<Long, String>,
        locale: Locale,
    ): Boolean = mutationMutex.withLock {
        if (workspacePreferences.layoutLocked || labels.size < 2) return@withLock false
        if (folderDao.getById(folderId)?.pageId != pageId) return@withLock false
        val members = dao.folderMembersInOrder(folderId)
        val visible = ArrayList<WorkspaceItemEntity>(labels.size)
        for (member in members) if (member.id in labels) visible.add(member)
        if (visible.size < 2) return@withLock false
        val collation = folderLabelCollator(locale)
        visible.sortWith { left, right ->
            collation.compare(labels.getValue(left.id), labels.getValue(right.id))
        }
        var visibleIndex = 0
        writeFolderRanks(members.size) { index ->
            val member = members[index]
            if (member.id in labels) visible[visibleIndex++] else member
        }
        true
    }

    private suspend inline fun writeFolderRanks(
        size: Int,
        crossinline memberAt: (Int) -> WorkspaceItemEntity,
    ) {
        db.withTransaction {
            // Older membership moves retained the previous cell, so ranks may be sparse or equal.
            for (index in 0 until size) {
                val member = memberAt(index)
                if (member.cellIndex != index) dao.updateCellIndex(member.id, index)
            }
        }
    }

    internal suspend fun moveFolderMemberToDock(
        pinId: Long, folder: Folder, slot: Int, expected: DockPlacementExpectation, group: Boolean,
    ): Boolean = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction false
            val source = folderDao.getAll().atPlacement(folder) ?: return@withTransaction false
            val items = dao.getAll()
            val members = items.filter { it.folderId == source.id }
            if (members.none { it.id == pinId }) return@withTransaction false
            val geometry = readDockGrid()
            val page = slot / DockPages.MAX_CAPACITY
            val column = slot % DockPages.MAX_CAPACITY
            if (slot < 0 || page !in 0 until geometry.dockPageCount || column !in 0 until geometry.dockCapacity) return@withTransaction false
            val slots = dockSlots()
            if (!dockTargetIsCurrent(slots, slot, expected) ||
                (source.container == Container.DOCK.name && slot == source.cellIndex)
            ) return@withTransaction false

            when (val target = expected.occupant.takeIf { group }) {
                is DockIdentity.App -> {
                    val targetPin = items.firstOrNull { it.isDockPin(target.id) && it.cellIndex == slot }
                        ?: return@withTransaction false
                    if (workspacePreferences.layoutLocked) return@withTransaction false
                    val targetFolderId = folderDao.insert(FolderEntity(title = "", cellIndex = slot, pageId = null, container = Container.DOCK.name))
                    dao.updateFolder(targetPin.id, targetFolderId)
                    dao.updateCellIndex(targetPin.id, 0)
                    dao.updateFolder(pinId, targetFolderId)
                    dao.updateCellIndex(pinId, 1)
                    dissolveIfSparse(source.id)
                    true
                }
                is DockIdentity.Folder -> {
                    val targetFolder = folderDao.getById(target.id)
                    if (targetFolder == null || targetFolder.container != Container.DOCK.name || targetFolder.cellIndex != slot || targetFolder.pageId != null) return@withTransaction false
                    val rank = (items.filter { it.folderId == target.id }.maxOfOrNull { it.cellIndex } ?: -1) + 1
                    if (workspacePreferences.layoutLocked) return@withTransaction false
                    dao.updateFolder(pinId, target.id)
                    dao.updateCellIndex(pinId, rank)
                    dissolveIfSparse(source.id)
                    true
                }
                null -> {
                    val physical = slots.toMutableMap()
                    val remaining = members.filter { it.id != pinId }
                    if (source.container == Container.DOCK.name && remaining.size < 2) {
                        if (remaining.isEmpty()) physical.remove(source.cellIndex)
                        else physical[source.cellIndex] = DockIdentity.App(remaining.single().id)
                    }
                    val planned = DockOrdering.insertAt(physical, DockIdentity.App(pinId), slot, geometry.dockCapacity, geometry.dockPageCount)
                        ?: return@withTransaction false
                    if (workspacePreferences.layoutLocked) return@withTransaction false
                    dao.updatePlacement(pinId, Container.DOCK.name, slot, pageId = null)
                    dissolveIfSparse(source.id)
                    writeDockSlots(planned)
                    true
                }
            }
        }
    }

    /**
     * Promote the same folder member into the exact empty destination cell.
     * The destination defaults to the source page for ordinary same-page drops.
     * Sparse-folder dissolution still returns the other member to the source
     * folder's cell in the same transaction.
     */
    internal suspend fun moveFolderMemberToCell(
        pinId: Long,
        folderId: Long,
        pageId: Long?,
        cell: Int,
        destinationPageId: Long? = pageId,
    ): Boolean = mutationMutex.withLock {
        if (destinationPageId == null) return@withLock false
        if (workspacePreferences.layoutLocked) return@withLock false
        val items = dao.getAll()
        if (items.none { it.id == pinId && it.folderId == folderId }) return@withLock false
        val folder = folderDao.getById(folderId) ?: return@withLock false
        if (folder.pageId != pageId) return@withLock false
        if (db.workspacePageDao().getById(destinationPageId) == null) {
            return@withLock false
        }
        if (!readGrid().isValidCell(cell) || cellIsOccupied(items, destinationPageId, cell)) {
            return@withLock false
        }
        // Settings can change while the reads above are suspended.
        if (workspacePreferences.layoutLocked) return@withLock false
        db.withTransaction { promoteMemberToWorkspace(pinId, cell, destinationPageId, folderId) }
        true
    }

    /**
     * The shared write behind "remove from folder" and an exact member drop:
     * moves [pinId] to the top-level workspace [cell] on the placement page
     * [pageId] — the destination page for a cross-page drop — and resolves the
     * folder inside the caller's Room transaction: a folder left with fewer than
     * two members dissolves with its remaining member returning to the folder
     * cell on the folder's own page.
     */
    private suspend fun promoteMemberToWorkspace(
        pinId: Long, cell: Int, pageId: Long, folderId: Long,
        exactX: Float? = null, exactY: Float? = null,
    ) {
        dao.updatePlacement(pinId, Container.WORKSPACE.name, cell, pageId, exactX, exactY)
        dissolveIfSparse(folderId)
    }

    suspend fun renameFolder(folderId: Long, title: String): Boolean =
        renameFolderChecked(folderId, title, null, 0L).first

    internal suspend fun renameFolderForEdit(
        folderId: Long,
        title: String,
        access: FolderRenameAccess,
        generation: Long,
    ): Long = renameFolderChecked(folderId, title, access, generation).second

    private suspend fun renameFolderChecked(
        folderId: Long, title: String, access: FolderRenameAccess?, generation: Long,
    ): Pair<Boolean, Long> = mutationMutex.withLock {
        fun allowed(): Boolean = if (access == null) {
            !workspacePreferences.layoutLocked
        } else {
            access.permits(generation, workspacePreferences.layoutLocked)
        }

        var changed = false
        val renamed = db.withTransaction {
            if (!allowed()) return@withTransaction false
            val folder = folderDao.getById(folderId) ?: return@withTransaction false
            if (!allowed()) return@withTransaction false
            if (folder.title != title) {
                folderDao.update(folder.copy(title = title))
                changed = true
            }
            true
        }
        val revision = folderRenameRevision.incrementAndGet()
        if (!changed) folderRenameRefresh.value = revision
        renamed to revision
    }

    /**
     * Removes a folder, returning every member to distinct free grid cells in order.
     * Reports insufficient space or a missing folder without changing any placement.
     */
    internal suspend fun removeFolder(folderId: Long, destinationPageId: Long? = null): FolderRemovalResult = mutationMutex.withLock {
        db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction FolderRemovalResult.UNAVAILABLE
            val folder = folderDao.getById(folderId) ?: return@withTransaction FolderRemovalResult.UNAVAILABLE
            val pageId = folder.pageId ?: destinationPageId ?: return@withTransaction FolderRemovalResult.UNAVAILABLE
            if (db.workspacePageDao().getById(pageId) == null) return@withTransaction FolderRemovalResult.UNAVAILABLE
            val items = dao.getAll()
            val members = items.filter { it.folderId == folderId }.sortedBy { it.cellIndex }
            val occupied = occupiedCells(items, folderDao.getAll(), pageId, excludedFolderId = folder.id)
            val freeCells = (0 until readGrid().capacity).filter { it !in occupied }
            if (members.size > freeCells.size) return@withTransaction FolderRemovalResult.NO_ROOM
            if (workspacePreferences.layoutLocked) return@withTransaction FolderRemovalResult.UNAVAILABLE
            folderDao.deleteById(folderId)
            for ((index, member) in members.withIndex()) {
                val cell = freeCells[index]
                dao.updatePlacement(member.id, Container.WORKSPACE.name, cell, pageId)
            }
            FolderRemovalResult.REMOVED
        }
    }

    /** Unpins the captured folder and its members; keeps an exact snapshot for Undo. */
    internal suspend fun unpinFolder(folder: Folder): RemovedFolder? = mutationMutex.withLock {
        withContext(NonCancellable) {
            var pending: RemovedFolder? = null
            var committed = false
            try {
                val removed = db.withTransaction {
                    if (workspacePreferences.layoutLocked) return@withTransaction null
                    val saved = folderDao.getById(folder.id)?.takeIf {
                        it.pageId == folder.pageId && it.cellIndex == folder.cellIndex && it.container == folder.container.name &&
                            it.exactX == folder.exactX && it.exactY == folder.exactY
                    } ?: return@withTransaction null
                    val members = dao.folderMembersInOrder(saved.id)
                    if (workspacePreferences.layoutLocked) return@withTransaction null
                    val snapshot = RemovedFolder(saved, members, targetStore)
                    pending = snapshot
                    pendingRemovedFolders[saved.id] = snapshot
                    dao.deleteFolderMembers(saved.id)
                    folderDao.deleteById(saved.id)
                    snapshot
                }
                committed = true
                removed?.folder?.pageId?.let { pageId -> pendingFolderUndoPages[removed.folder.id] = pageId }
                removed
            } finally {
                if (!committed) pending?.let { pendingRemovedFolders.remove(it.folder.id, it) }
            }
        }
    }

    /** Restores only the original placement and rows; never displaces a new pin. */
    internal suspend fun restoreFolder(removed: RemovedFolder): FolderRestoreResult = mutationMutex.withLock {
        if (pendingRemovedFolders[removed.folder.id] !== removed) return@withLock FolderRestoreResult.UNAVAILABLE
        val result = db.withTransaction {
            if (workspacePreferences.layoutLocked) return@withTransaction FolderRestoreResult.LOCKED
            val existingItems = dao.getAll()
            if (removed.members.any { member ->
                    member.shortcutId != null && existingItems.any {
                        it.packageName == member.packageName && it.userSerial == member.userSerial && it.shortcutId == member.shortcutId
                    }
                }) return@withTransaction FolderRestoreResult.UNAVAILABLE
            if (dao.iconOverrideCharsExcluding(-1) + removed.members.sumOf { (it.iconOverride?.length ?: 0).toLong() } > PIN_ICON_MAX_TOTAL_CHARS) {
                return@withTransaction FolderRestoreResult.NO_ROOM
            }
            val folder = removed.folder
            if (folder.container == Container.DOCK.name) {
                val items = dao.getAll()
                val dockFolders = folderDao.getAll().filter { it.container == Container.DOCK.name }
                if (items.any { it.container == Container.DOCK.name && it.folderId == null && it.cellIndex == folder.cellIndex } ||
                    dockFolders.any { it.cellIndex == folder.cellIndex }
                ) return@withTransaction FolderRestoreResult.NO_ROOM
                if (workspacePreferences.layoutLocked) return@withTransaction FolderRestoreResult.LOCKED
                folderDao.insert(folder)
                dao.insertAll(removed.members)
                return@withTransaction FolderRestoreResult.RESTORED
            }
            val pageId = folder.pageId ?: return@withTransaction FolderRestoreResult.UNAVAILABLE
            if (db.workspacePageDao().getById(pageId) == null) return@withTransaction FolderRestoreResult.UNAVAILABLE
            val items = dao.getAll()
            if (!positionIsFree(items, folderDao.getAll(), pageId, folder.cellIndex, folder.exactX, folder.exactY)) {
                return@withTransaction FolderRestoreResult.NO_ROOM
            }
            if (workspacePreferences.layoutLocked) return@withTransaction FolderRestoreResult.LOCKED
            folderDao.insert(folder)
            dao.insertAll(removed.members)
            FolderRestoreResult.RESTORED
        }
        if (result == FolderRestoreResult.RESTORED) pendingRemovedFolders.remove(removed.folder.id, removed)
        val pageId = removed.folder.pageId
        if (result == FolderRestoreResult.RESTORED && pageId != null && pendingFolderUndoPages[removed.folder.id] == pageId) {
            pendingFolderUndoPages.remove(removed.folder.id)
            if (pageId !in pendingFolderUndoPages.values && pageId !in pendingWidgetUndoPages.values) {
                deferredPageCleanup.remove(pageId)
            }
        }
        result
    }

    /**
     * Dissolves a folder that holds fewer than two members: the sole member returns
     * to the folder's grid cell, an empty folder is deleted.
     */
    private suspend fun dissolveIfSparse(folderId: Long) {
        val members = dao.firstTwoFolderMembers(folderId)
        when (members.size) {
            0 -> folderDao.deleteById(folderId)
            1 -> {
                val only = members.first()
                val folder = folderDao.getById(folderId) ?: return
                if (folder.container == Container.DOCK.name) {
                    dao.updatePlacement(only.id, Container.DOCK.name, folder.cellIndex, null)
                } else {
                    val pageId = folder.pageId ?: return
                    dao.updatePlacement(only.id, Container.WORKSPACE.name, folder.cellIndex, pageId, folder.exactX, folder.exactY)
                }
                folderDao.deleteById(folderId)
            }
        }
    }

    private companion object {
        private val ACTIVE_RESTORES = AtomicInteger(0)
        private val LAST_RESTORE_COMPLETED_NANOS = java.util.concurrent.ConcurrentHashMap<Long, Long>()

        const val KEY_SEEDED = "workspace_seeded"

    }
}
