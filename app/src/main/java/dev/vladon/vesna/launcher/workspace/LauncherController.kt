package dev.vladon.vesna.launcher.workspace

import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.graphics.drawable.Drawable
import android.util.Log
import java.io.IOException
import dev.vladon.vesna.launcher.platform.PendingShortcutPinRecovery
import dev.vladon.vesna.launcher.platform.PinIconArtwork
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureBinding
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.DrawerOpening
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.ui.DRAWER_SHORTCUT
import dev.vladon.vesna.launcher.ui.ConfiguredShortcutResult
import dev.vladon.vesna.launcher.ui.ConfiguredShortcutCallGate
import dev.vladon.vesna.launcher.ui.ConfiguredCallResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WorkspaceIconCache
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import dev.vladon.vesna.launcher.platform.ShortcutPublisher
import dev.vladon.vesna.launcher.ui.FeedCard
import java.util.Locale

/** Non-fatal feedback from launcher actions, mapped to user-visible strings by the UI. */
enum class LauncherMessage {
    WORKSPACE_FULL, DOCK_FULL, WORKSPACE_PAGE_NOT_EMPTY,
    SHORTCUT_MOVED, FOLDER_MOVED, NO_MOVE_DESTINATION, MOVE_DESTINATION_FULL, MOVE_UNAVAILABLE,
    WORKSPACE_PAGE_REORDERED, WORKSPACE_PAGE_ORDER_CHANGED,
    APP_INFO_UNAVAILABLE, SHORTCUT_UNAVAILABLE, SHORTCUT_ALREADY_PINNED,
    FOLDER_APPS_UNAVAILABLE,
}

/** Render-only page identity; never included in [LauncherUiState.pageIds] or persisted. */
internal const val NEW_WORKSPACE_PAGE_PREVIEW_ID = Long.MIN_VALUE

/** Everything the launcher UI renders. */
data class LauncherUiState(
    val apps: List<LauncherApp> = emptyList(),
    val catalogueReady: Boolean = false,
    val workspaceCells: Map<Int, CellContent> = emptyMap(),
    val reservedWorkspaceCellsMask: Long = 0L,
    val workspaceWidgets: List<dev.vladon.vesna.launcher.data.WidgetEntity> =
        workspaceCells.values.filterIsInstance<CellContent.WidgetCell>().map { it.widget },
    val grid: GridCanvas = GridCanvas.DEFAULT,
    val dock: DockLayout = DockLayout(emptyList(), emptyList()),
    val dockCapacity: Int = DockPages.DEFAULT_CAPACITY,
    val dockPageCount: Int = DockPages.DEFAULT_PAGE_COUNT,
    val dockRepairPending: Boolean = false,
    val mainPageId: Long? = null,
    val folders: Map<Long, Folder> = emptyMap(),
    val folderContents: Map<Long, List<FolderPin>> = emptyMap(),
    /** Persisted workspace page IDs in display order. */
    val pageIds: List<Long> = emptyList(),
    val activePageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
    val canRemoveActivePage: Boolean = false,
    internal val isDragPagePreview: Boolean = false,
    internal val newPagePreviewAfter: Long? = null,
    internal val layoutRestoreRevision: Long = 0,
    internal val folderRenameVersion: Long = 0,
    internal val folderRenameSignal: Long = 0,
    internal val folderRenameRevision: Long = 0,
) {
    val isWorkspaceEmpty: Boolean get() = workspaceCells.isEmpty() && workspaceWidgets.isEmpty()
}

internal data class WorkspacePageGestureState(
    val epoch: Long = 0,
    val restoreInProgress: Boolean = false,
    val requiredLayoutRevision: Long = 0,
)

internal class WorkspacePageVisuals(
    val pageIds: List<Long>,
    val grid: GridCanvas,
    val folderContents: Map<Long, List<FolderPin>>,
    private val project: (Long) -> WorkspaceLayout,
) {
    fun page(pageId: Long): WorkspaceLayout =
        if (pageId in pageIds) project(pageId) else WorkspaceLayout(emptyMap(), 0L)

    fun matches(state: LauncherUiState): Boolean {
        if (state.activePageId !in pageIds || state.grid != grid) return false
        val layout = page(state.activePageId)
        val cells = layout.cells
        if (cells != state.workspaceCells || layout.widgets != state.workspaceWidgets) return false
        return cells.values.none { cell ->
            cell is CellContent.FolderCell &&
                folderContents[cell.folder.id].orEmpty() != state.folderContents[cell.folder.id].orEmpty()
        }
    }
}

internal data class FolderTitleSnapshot(val title: String, val version: Long)

/**
 * Application-scoped state holder of the launcher. A launcher process is long-lived
 * and its layout must survive activity recreation, so state lives here instead of
 * per-activity ViewModels.
 *
 * Combines live app discovery with the persisted layout and exposes one
 * [StateFlow] for the UI plus action methods that mutate persistence.
 */
class LauncherController(
    private val scope: CoroutineScope,
    private val discovery: AppDiscovery,
    private val appLauncher: AppLauncher,
    private val workspaceRepository: WorkspaceRepository,
    private val iconCache: WorkspaceIconCache,
    private val widgetDao: dev.vladon.vesna.launcher.data.WidgetDao,
    packageEvents: Flow<PackageEvent>,
) {

    internal suspend fun acknowledgeDockRepair() = workspaceRepository.acknowledgeDockRepair()

    private val refreshMutex = Mutex()
    private val pageActionMutex = Mutex()
    private val restoreOperationMutex = Mutex()
    private val pageRestoreLock = Any()
    private val _workspacePageGestureState = MutableStateFlow(WorkspacePageGestureState())
    internal val workspacePageGestureState: StateFlow<WorkspacePageGestureState> = _workspacePageGestureState.asStateFlow()
    internal val workspacePageEpoch: Long get() = _workspacePageGestureState.value.epoch
    internal val workspaceRestoreInProgress: Boolean get() = _workspacePageGestureState.value.restoreInProgress
    private val shortcutMutationMutex = Mutex()
    private data class ShortcutRetryState(
        val savedIds: Set<String>,
        val pinnedIds: Set<String>,
        val publishedIds: Set<String>,
    )
    private val gesturePreferences = WorkspacePreferences(appLauncher.contextForLegacy())
    private data class PendingFolderRename(val title: String, val version: Long, val revision: Long? = null)
    private data class FolderRenames(
        val version: Long = 0,
        val signal: Long = 0,
        val pending: Map<Long, PendingFolderRename> = emptyMap(),
    )
    private data class FolderRenameRequest(
        val folderId: Long,
        val title: String,
        val version: Long,
        val access: FolderRenameAccess,
        val generation: Long,
    )
    private val folderRenames = MutableStateFlow(FolderRenames())
    private val folderRenameRequests = Channel<FolderRenameRequest>(Channel.UNLIMITED)
    private val folderRenameLock = Any()
    // Keep Android action pins alive across the Undo window even while their Room rows are absent.
    // A genuine package removal invalidates its snapshots, but completion still releases their pins.
    private val pendingFolderUnpins = mutableMapOf<RemovedFolder, Boolean>()
    private val pendingPinSync = mutableSetOf<ShortcutPublisher>()
    private val shortcutRevision = MutableStateFlow(0)
    private val pinArtworkRevision = MutableStateFlow(0)
    private var hadShortcutHostPermission = false
    // The ordered drawer list and the placement index come from the same discovery.
    private data class AppCatalogue(val apps: List<LauncherApp>, val ready: Boolean = true) {
        val byKey = apps.associateBy { it.key }
    }

    private class LayoutProjection(
        val catalogue: AppCatalogue,
        val saved: SavedLayout,
        val renderedApps: Map<AppKey, LauncherApp>,
        val pinArtwork: Map<Long, Drawable>,
    ) {
        val firstMemberIds = WorkspaceResolver.firstFolderMemberIds(saved.items)
        val folders = saved.folders.map { it.copy(firstMemberId = firstMemberIds[it.id]) }
        val dock = WorkspaceResolver.dockLayout(saved.items, renderedApps, folders, pinArtwork)
        val foldersById = folders.associateBy { it.id }
        val folderContents = WorkspaceResolver.folderContents(saved.items, renderedApps, pinArtwork)
    }

    private val appCatalogue = MutableStateFlow(AppCatalogue(emptyList(), ready = false))
    private val discoveredCatalogue = MutableStateFlow<AppCatalogue?>(null)
    private val pinArtwork = PinIconArtwork(appLauncher.contextForLegacy())
    private var artworkCatalogue: AppCatalogue? = null
    private var cachedArtworkRevision = -1

    /**
     * The catalogue the drawer shows. It starts on the fast phase-1 list (labels
     * with pending icons) and is replaced by the fully decoded one after the
     * first frame — a second pass decodes the rest and re-emits so pending artwork lands (#283).
     */
    private val drawerCatalogue = MutableStateFlow<List<LauncherApp>>(emptyList())
    val drawerApps: StateFlow<List<LauncherApp>> = drawerCatalogue.asStateFlow()

    private sealed interface DragPagePreview {
        data class Existing(val pageId: Long) : DragPagePreview
        data class Append(val afterPageId: Long, val committing: Boolean = false) : DragPagePreview
    }

    private data class PageSelection(val saved: Long?, val dragPreview: DragPagePreview? = null, val layoutRestoreRevision: Long = 0)

    private val pageSelection = MutableStateFlow(PageSelection(null))

    private val _messages = MutableSharedFlow<LauncherMessage>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<LauncherMessage> = _messages.asSharedFlow()

    // Page navigation changes the grid, not the global dock or saved folder contents.
    private val layout = combine(appCatalogue, workspaceRepository.savedLayout, shortcutRevision, pinArtworkRevision) { catalogue, saved, revision, artworkRevision ->
        val apps = placementApps(catalogue, saved, revision)
        val artwork = withContext(Dispatchers.IO) {
            if (artworkCatalogue !== catalogue || cachedArtworkRevision != artworkRevision) {
                pinArtwork.clear()
                artworkCatalogue = catalogue
                cachedArtworkRevision = artworkRevision
            }
            saved.items.mapNotNull { item ->
                item.iconOverride?.let { icon ->
                    pinArtwork.resolve(icon, item.key.userSerial)?.let { item.id to it }
                }
            }.toMap()
        }
        LayoutProjection(catalogue, saved, apps, artwork)
    }

    private data class SavedLegacyShortcut(val recreate: Boolean)

    private data class PinnedAppProjection(
        val catalogue: AppCatalogue,
        val savedLabels: Map<AppKey, String?>,
        val activityKeys: Set<AppKey>,
        val legacyItems: Map<AppKey, SavedLegacyShortcut>,
        val revision: Int,
        val apps: Map<AppKey, LauncherApp>,
    )

    // Confined to the layout collector. Geometry and label edits should not reload publisher icons.
    private var pinnedAppProjection: PinnedAppProjection? = null

    private suspend fun placementApps(
        catalogue: AppCatalogue,
        saved: SavedLayout,
        revision: Int,
    ): Map<AppKey, LauncherApp> {
        val activityKeys = saved.items.asSequence()
            .map { it.key }
            .filter { it.shortcutId == null && it.legacyId == null && it !in catalogue.byKey }
            .toSet()
        val legacyItems = buildMap {
            for (item in saved.items) {
                if (item.key.legacyId == null) continue
                put(item.key, SavedLegacyShortcut(item.legacyRecreate))
            }
        }
        val cached = pinnedAppProjection?.takeIf {
            it.catalogue === catalogue && it.revision == revision && it.activityKeys == activityKeys &&
                it.legacyItems == legacyItems
        }
        val labels = buildMap<AppKey, String?> {
            for (item in saved.items) {
                if (item.key.shortcutId == null) continue
                if (!containsKey(item.key) || (get(item.key) == null && item.shortcutLabel != null)) {
                    put(item.key, item.shortcutLabel)
                }
            }
            for (key in saved.folders.flatMap { it.shortcutKeys() }) {
                if (appLauncher.shortcuts.folderProfileAvailable(key.userSerial) && !containsKey(key)) put(key, null)
            }
        }
        if (labels.isEmpty() && activityKeys.isEmpty() && legacyItems.isEmpty()) {
            pinnedAppProjection = null
            return catalogue.byKey
        }
        if (cached != null && cached.savedLabels == labels) return cached.apps
        val pinned = withContext(Dispatchers.IO) {
            var iconBudget = 4 * 1024 * 1024
            val iconBytes = 96 * 96 * 4
            val legacy = legacyItems.mapNotNull { (key, details) ->
                val parent = catalogue.byKey[key.copy(legacyId = null)]
                    ?: catalogue.apps.firstOrNull {
                        it.key.packageName == key.packageName && it.key.userSerial == key.userSerial
                    }
                    ?: appLauncher.shortcuts.publisherApp(key)
                    ?: return@mapNotNull null
                val record = if (details.recreate) null else appLauncher.legacyShortcuts.load(key)
                val icon = if (record?.icon != null && iconBudget >= iconBytes) {
                    iconBudget -= iconBytes
                    dev.vladon.vesna.launcher.platform.legacyIcon(appLauncher.contextForLegacy(), record.icon, parent.icon)
                } else {
                    parent.icon
                }
                key to LauncherApp(
                    key,
                    record?.label ?: appLauncher.contextForLegacy().getString(dev.vladon.vesna.launcher.R.string.legacy_shortcut_recreate),
                    icon,
                    legacyReady = record != null,
                )
            }.toMap()
            discovery.resolveSavedActivities(activityKeys) + appLauncher.shortcuts.resolvePinned(labels, catalogue.byKey) + legacy
        }
        val apps = if (pinned.isEmpty()) catalogue.byKey else catalogue.byKey + pinned
        pinnedAppProjection = PinnedAppProjection(catalogue, labels, activityKeys, legacyItems, revision, apps)
        return apps
    }

    private val widgetPlacements: StateFlow<List<dev.vladon.vesna.launcher.data.WidgetEntity>> =
        widgetDao.observeAll().stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Cached swipe pages need the same inputs as the selected page, without projecting every page eagerly.
    private class PageModels(val layout: LayoutProjection, widgets: List<dev.vladon.vesna.launcher.data.WidgetEntity>) {
        val visuals = WorkspacePageVisuals(layout.saved.pageIds, layout.saved.grid, layout.folderContents) { pageId ->
            WorkspaceResolver.workspaceLayout(
                layout.saved.items, layout.renderedApps, layout.folders, pageId, layout.saved.grid, widgets, layout.pinArtwork,
            )
        }
    }

    private val pageModels: StateFlow<PageModels?> = combine(layout, widgetPlacements) { layout, widgets ->
        PageModels(layout, widgets)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    internal val workspacePageVisuals: Flow<WorkspacePageVisuals> =
        pageModels.filterNotNull().map { it.visuals }
    internal val currentWorkspacePageVisuals: WorkspacePageVisuals? get() = pageModels.value?.visuals

    private val projectedState =
        combine(pageModels.filterNotNull(), pageSelection) { models, pages ->
            val layout = models.layout
            val saved = layout.saved
            val orderedIds = saved.pageIds
            // The stored ID can outlive a deleted page if the process stopped
            // between the Room write and the preference update.
            val drag = pages.dragPreview
            val appendAfter = (drag as? DragPagePreview.Append)?.let {
                it.afterPageId.takeIf { id -> id in orderedIds || it.committing }
            }
            val preview = if (appendAfter != null) NEW_WORKSPACE_PAGE_PREVIEW_ID
            else (drag as? DragPagePreview.Existing)?.pageId?.takeIf { it in orderedIds }
            val selection = preview ?: pages.saved?.takeIf { it in orderedIds }
                ?: saved.activePageId.takeIf { it in orderedIds }
                ?: orderedIds.firstOrNull() ?: DEFAULT_WORKSPACE_PAGE_ID
            val workspace = if (appendAfter != null) null else models.visuals.page(selection)
            LauncherUiState(
                apps = layout.catalogue.apps,
                catalogueReady = layout.catalogue.ready,
                workspaceCells = workspace?.cells.orEmpty(),
                reservedWorkspaceCellsMask = workspace?.reservedCellsMask ?: 0L,
                workspaceWidgets = workspace?.widgets.orEmpty(),
                grid = saved.grid,
                dock = layout.dock,
                dockCapacity = saved.dockCapacity,
                dockPageCount = saved.dockPageCount,
                dockRepairPending = saved.dockRepairPending,
                mainPageId = saved.mainPageId,
                folders = layout.foldersById,
                folderContents = layout.folderContents,
                pageIds = orderedIds,
                activePageId = selection,
                canRemoveActivePage = appendAfter == null && orderedIds.size > 1 && selection != orderedIds.first() &&
                    saved.items.none { it.pageId == selection } && saved.folders.none { it.pageId == selection } &&
                    widgetPlacements.value.none { it.pageId == selection },
                isDragPagePreview = preview != null,
                newPagePreviewAfter = appendAfter,
                layoutRestoreRevision = minOf(saved.layoutRestoreRevision, pages.layoutRestoreRevision),
                folderRenameRevision = saved.folderRenameRevision,
            )
        }

    val state: StateFlow<LauncherUiState> =
        combine(projectedState, folderRenames) { projected, renames ->
            projected.copy(folderRenameVersion = renames.version, folderRenameSignal = renames.signal)
        }.stateIn(scope, SharingStarted.Eagerly, LauncherUiState())

    init {
        scope.launch { pageActionMutex.withLock { workspaceRepository.repairPageSelections() } }
        scope.launch {
            state.map { it.pageIds }.distinctUntilChanged().collect { pageIds ->
                pageActionMutex.withLock {
                    val selected = pageSelection.value.saved
                    if (selected != null && selected !in pageIds && !workspaceRepository.pageExists(selected)) {
                        workspaceRepository.repairPageSelections()
                        val active = workspaceRepository.savedActivePageId()
                        pageSelection.update { if (it.saved == selected) it.copy(saved = active) else it }
                    }
                }
            }
        }
        scope.launch {
            var previousCatalogue: AppCatalogue? = null
            combine(
                discoveredCatalogue.filterNotNull(),
                workspaceRepository.savedLayout
                    .map { saved -> saved.items.mapNotNullTo(HashSet()) { it.key.takeIf { key -> key.shortcutId == null } } }
                    .distinctUntilChanged(),
            ) { catalogue, keys -> catalogue to keys }
                .conflate()
                .collect { (catalogue, keys) ->
                    val refreshArtwork = catalogue !== previousCatalogue
                    withContext(Dispatchers.IO) { iconCache.save(catalogue.apps, keys, refreshArtwork) }
                    previousCatalogue = catalogue
                }
        }
        scope.launch {
            for (request in folderRenameRequests) {
                val revision = workspaceRepository.renameFolderForEdit(
                    request.folderId,
                    request.title,
                    request.access,
                    request.generation,
                )
                folderRenames.update { renames ->
                    val pending = renames.pending[request.folderId]
                    if (pending?.version == request.version) {
                        // The Room snapshot may precede this acknowledgment; signal the editor to resynchronize.
                        renames.copy(
                            signal = renames.signal + 1,
                            pending = renames.pending + (request.folderId to pending.copy(revision = revision)),
                        )
                    } else renames
                }
            }
        }
        scope.launch {
            combine(state, folderRenames) { rendered, _ -> rendered }.collect { rendered ->
                folderRenames.update { renames ->
                    if (renames.pending.isEmpty()) return@update renames
                    val pending = renames.pending.filterValues { entry ->
                        val revision = entry.revision
                        revision == null || rendered.folderRenameVersion < entry.version ||
                            rendered.folderRenameRevision < revision
                    }
                    if (pending.size == renames.pending.size) renames else renames.copy(pending = pending)
                }
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val pendingEvents = ArrayDeque<PackageEvent>()
            val queuedShortcutPublishers = mutableSetOf<ShortcutPublisher>()
            val failedShortcutRetries = mutableMapOf<ShortcutPublisher, MutableSet<ShortcutRetryState>>()
            packageEvents.collect { event ->
                if (event !is PackageEvent.ShortcutsChanged) pinArtworkRevision.update { it + 1 }
                if (event is PackageEvent.Added || event is PackageEvent.Removed || event is PackageEvent.Available) {
                    pendingEvents.addLast(event)
                } else if (event is PackageEvent.ShortcutsChanged && event.userSerial != null) {
                    val publisher = ShortcutPublisher(event.packageName, event.userSerial)
                    if (queuedShortcutPublishers.add(publisher)) {
                        pendingEvents.addLast(event)
                    } else {
                        val index = pendingEvents.indexOfFirst {
                            it is PackageEvent.ShortcutsChanged && it.packageName == event.packageName &&
                                it.userSerial == event.userSerial
                        }
                        if (index >= 0) pendingEvents[index] = event
                    }
                }
                while (pendingEvents.isNotEmpty()) {
                    val head = pendingEvents.first()
                    try {
                        when (head) {
                            is PackageEvent.Removed -> {
                                shortcutMutationMutex.withLock {
                                    val publisher = ShortcutPublisher(head.packageName, head.userSerial)
                                    failedShortcutRetries.remove(publisher)
                                    if (appLauncher.shortcuts.hasPinRecovery()) {
                                        val pending = appLauncher.shortcuts.pendingPinRecovery()
                                            ?: throw IllegalStateException("Failed to read shortcut pin recovery journal")
                                        if (pending.publisher == publisher && !recoverConfiguredPin()) {
                                            throw IllegalStateException("Failed to recover shortcut pin journal for ${head.packageName}")
                                        }
                                    }
                                    val removed = workspaceRepository.removeAllForPackage(head.packageName, head.userSerial, head.observedAtNanos)
                                    if (removed) {
                                        if (!appLauncher.shortcuts.forgetRetainedPins(publisher)) {
                                            throw IllegalStateException("Failed to forget retained pins for ${head.packageName}")
                                        }
                                        for (entry in pendingFolderUnpins.entries) {
                                            if (entry.key.members.any {
                                                    !it.restoredPending && it.packageName == head.packageName && it.userSerial == head.userSerial
                                                } || entry.key.shortcutKeys().any {
                                                    it.packageName == head.packageName && it.userSerial == head.userSerial
                                                }
                                            ) entry.setValue(false)
                                        }
                                    }
                                }
                                pendingEvents.removeFirst()
                                try {
                                    refresh()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Log.e("LauncherController", "Failed to refresh after package removal", e)
                                }
                            }
                            is PackageEvent.Added -> {
                                failedShortcutRetries.remove(ShortcutPublisher(head.packageName, head.userSerial))
                                refresh(added = head)
                                retryAvailableShortcuts(setOf(head.packageName), head.userSerial)
                                pendingEvents.removeFirst()
                            }
                            is PackageEvent.Available -> {
                                failedShortcutRetries.keys.removeAll { it.userSerial == head.userSerial && it.packageName in head.packageNames }
                                refresh()
                                retryAvailableShortcuts(head.packageNames, head.userSerial)
                                pendingEvents.removeFirst()
                            }
                            is PackageEvent.ShortcutsChanged -> {
                                val publisher = ShortcutPublisher(head.packageName, requireNotNull(head.userSerial))
                                retryChangedShortcuts(publisher, head.publishedIds, failedShortcutRetries)
                                queuedShortcutPublishers.remove(publisher)
                                pendingEvents.removeFirst()
                                if (head !== event) shortcutRevision.update { it + 1 }
                            }
                            else -> error("Unexpected queued package event: $head")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("LauncherController", "Failed to process package event $head", e)
                        break
                    }
                }
                if (event is PackageEvent.ShortcutsChanged) {
                    shortcutRevision.update { it + 1 }
                } else if (event == PackageEvent.CatalogueChanged && pendingEvents.isEmpty()) {
                    try {
                        refresh()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("LauncherController", "Failed to refresh after package event", e)
                    }
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            var previousKeys = emptySet<AppKey>()
            var hadDrawerIcon = false
            val ownPackage = appLauncher.contextForLegacy().packageName
            workspaceRepository.savedLayout.collect { saved ->
                val hasDrawerIcon = saved.items.any {
                    it.key.className == DRAWER_SHORTCUT && it.key.packageName == ownPackage &&
                        it.key.shortcutId == null && it.key.legacyId == null
                }
                if (hadDrawerIcon && !hasDrawerIcon && gesturePreferences.drawerOpening == DrawerOpening.ICON) {
                    gesturePreferences.drawerOpening = DrawerOpening.OTHER
                }
                hadDrawerIcon = hasDrawerIcon
                val currentKeys = saved.folders.flatMap { it.shortcutKeys() }.toSet()
                shortcutMutationMutex.withLock {
                    for (publisher in (previousKeys - currentKeys).map(::ShortcutPublisher).distinct()) {
                        syncAndroidPins(publisher)
                    }
                    pruneLegacySecrets()
                    previousKeys = currentKeys
                }
            }
        }
        scope.launch { refresh() }
        recheckAppActions()
    }

    internal fun launch(app: LauncherApp, launchOptions: Bundle? = null): Boolean {
        if (app.key.shortcutId != null) {
            val launched = appLauncher.launch(app, launchOptions)
            if (!launched) shortcutRevision.update { it + 1 }
            return launched
        }
        if (appLauncher.launch(app, launchOptions)) return true
        // A package change may have made the tile stale. Refresh the catalogue.
        scope.launch { refresh() }
        return false
    }

    internal fun gestureAppAvailable(key: AppKey): Boolean =
        key.shortcutId == null && key.legacyId == null && key in appCatalogue.value.byKey &&
            discovery.isActivityAvailable(key) && appLauncher.shortcuts.folderProfileAvailable(key.userSerial)

    internal fun gestureTargetApp(key: AppKey): LauncherApp? =
        if (gestureAppAvailable(key)) appCatalogue.value.byKey[key] else null

    internal suspend fun saveGestureBinding(
        gesture: GestureId?,
        action: GestureAction,
        target: AppKey?,
        expected: GestureBinding,
    ): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        require(action != GestureAction.JUMP_TO_PAGE)
        shortcutMutationMutex.withLock {
            val old = gesturePreferences.binding(gesture)
            if (!old.sameSelectionAs(expected)) return@withLock false
            val touched = linkedSetOf<ShortcutPublisher>()
            try {
                if (target != null) {
                    if (!FolderAction.App(target).isValidFolderAction()) return@withLock false
                    val id = target.shortcutId
                    if (id == null) {
                        if (!gestureAppAvailable(target)) return@withLock false
                    } else {
                        val publisher = ShortcutPublisher(target)
                        if (!appLauncher.shortcuts.isGestureShortcutSelectable(target)) return@withLock false
                        val snapshot = appLauncher.shortcuts.pinnedIds(publisher) ?: return@withLock false
                        val managed = retainFeedAndUndoPins(
                            publisher, workspaceRepository.shortcutIds(publisher.packageName, publisher.userSerial),
                        )
                        if (!appLauncher.shortcuts.retainUnmanagedPins(publisher, snapshot - managed)) return@withLock false
                        touched.add(publisher)
                        if (!replacePinsPreservingUnresolved(publisher, managed + id, id)) return@withLock false
                        if (!appLauncher.shortcuts.isGestureShortcutSelectable(target)) return@withLock false
                    }
                }
                val saved = if (target == null) gesturePreferences.setActionBinding(gesture, action, expected)
                    else gesturePreferences.setTargetBinding(gesture, target, expected)
                if (saved) {
                    old.target?.takeIf { it.shortcutId != null }?.let { touched.add(ShortcutPublisher(it)) }
                    if (old.isTarget && old.target == null) touched.addAll(appLauncher.shortcuts.pinnedPublishers())
                    shortcutRevision.update { it + 1 }
                }
                saved
            } finally {
                for (publisher in touched) {
                    val synced = try { syncAndroidPins(publisher) } catch (_: Exception) { false }
                    if (synced) pendingPinSync.remove(publisher) else pendingPinSync.add(publisher)
                }
            }
        }
    }

    internal suspend fun bindGesturePage(gesture: GestureId?, target: PageTarget, expected: GestureBinding): Boolean =
        withContext(Dispatchers.IO + NonCancellable) {
            shortcutMutationMutex.withLock {
                val saved = workspaceRepository.bindJumpPage(gesture, target, expected)
                if (saved) releaseGestureTargets(listOf(expected))
                saved
            }
        }

    internal suspend fun resetSettings(): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        shortcutMutationMutex.withLock {
            val previous = GestureId.ALL.map { gesturePreferences.gestureBindingValue(it) } +
                gesturePreferences.homeButtonBindingValue()
            if (!gesturePreferences.resetSettings()) return@withLock false
            releaseGestureTargets(previous)
            true
        }
    }

    private suspend fun releaseGestureTargets(previous: List<GestureBinding>) {
        val publishers = buildSet {
            for (binding in previous) {
                gesturePreferences.forgetProtectedTarget(binding)
                binding.target?.takeIf { it.shortcutId != null }?.let { add(ShortcutPublisher(it)) }
            }
            if (previous.any { it.isTarget && it.target == null }) addAll(appLauncher.shortcuts.pinnedPublishers())
        }
        for (publisher in publishers) {
            val synced = try { syncAndroidPins(publisher) } catch (_: Exception) { false }
            if (synced) pendingPinSync.remove(publisher) else pendingPinSync.add(publisher)
        }
        shortcutRevision.update { it + 1 }
    }

    private fun gestureShortcutKeys(): Set<AppKey> = buildSet {
        gesturePreferences.homeButtonBindingValue().target?.takeIf { it.shortcutId != null }?.let(::add)
        for (gesture in GestureId.ALL) {
            gesturePreferences.gestureBindingValue(gesture).target?.takeIf { it.shortcutId != null }?.let(::add)
        }
    }

    internal fun folderActionApp(key: AppKey): LauncherApp? =
        if (appLauncher.shortcuts.folderProfileAvailable(key.userSerial)) pageModels.value?.layout?.renderedApps?.get(key) else null

    internal fun launchFolderShortcut(key: AppKey, launchOptions: Bundle? = null): Boolean {
        val launched = appLauncher.shortcuts.launchFolderShortcut(key, launchOptions)
        if (!launched) shortcutRevision.update { it + 1 }
        return launched
    }

    internal fun openAppInfo(app: LauncherApp) {
        if (!appLauncher.openAppInfo(app)) _messages.tryEmit(LauncherMessage.APP_INFO_UNAVAILABLE)
    }

    /**
     * Appends and selects a page (capped at [MAX_WORKSPACE_PAGES]). [onComplete] is invoked
     * on the controller scope after the mutex is released, with the selected page ID or null
     * if creation or selection was rejected or became stale.
     */
    fun createWorkspacePage(onComplete: ((Long?) -> Unit)? = null) {
        val epoch = workspacePageEpoch
        scope.launch {
            val result = pageActionMutex.withLock {
                if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock null
                val pageId = workspaceRepository.createPage() ?: return@withLock null
                state.first { pageId in it.pageIds }
                if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock null
                if (!workspaceRepository.selectPage(pageId) || epoch != workspacePageEpoch) return@withLock null
                pageSelection.value = pageSelection.value.copy(saved = pageId, dragPreview = null)
                pageId
            }
            onComplete?.invoke(result)
        }
    }

    /** Selects an existing page and persists the choice for the next process; a no-op for unknown IDs. */
    fun selectWorkspacePage(pageId: Long) {
        if (workspaceRestoreInProgress) return
        val epoch = workspacePageEpoch
        scope.launch {
            pageActionMutex.withLock {
                if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock
                if (workspaceRepository.selectPage(pageId) && epoch == workspacePageEpoch) pageSelection.value = pageSelection.value.copy(saved = pageId, dragPreview = null)
            }
        }
    }

    internal fun selectWorkspacePage(target: PageTarget, mainPageOnly: Boolean = false) {
        if (workspaceRestoreInProgress) return
        val epoch = workspacePageEpoch
        scope.launch {
            pageActionMutex.withLock {
                if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock
                val pageId = workspaceRepository.selectPageTarget(target, mainPageOnly) ?: return@withLock
                if (epoch == workspacePageEpoch) pageSelection.value = pageSelection.value.copy(saved = pageId, dragPreview = null)
            }
        }
    }

    internal suspend fun prepareForLayoutRestore() {
        restoreOperationMutex.lock()
        var prepared = false
        try {
            synchronized(pageRestoreLock) {
                _workspacePageGestureState.value = _workspacePageGestureState.value.let { it.copy(epoch = it.epoch + 1, restoreInProgress = true) }
            }
            pageActionMutex.withLock {
                pageSelection.update { it.copy(dragPreview = null) }
            }
            withContext(Dispatchers.IO) {
                shortcutMutationMutex.withLock {
                    for (publisher in appLauncher.shortcuts.pinnedPublishers()) {
                        val snapshot = appLauncher.shortcuts.pinnedIds(publisher) ?: continue
                        if (!appLauncher.shortcuts.preparePinOwnership(publisher, snapshot)) {
                            throw dev.vladon.vesna.launcher.data.LayoutSnapshotException("Cannot preserve existing shortcut pins")
                        }
                    }
                }
            }
            prepared = true
        } finally {
            if (!prepared) {
                synchronized(pageRestoreLock) {
                    _workspacePageGestureState.value = _workspacePageGestureState.value.let { it.copy(epoch = it.epoch + 1, restoreInProgress = false) }
                }
                restoreOperationMutex.unlock()
            }
        }
    }

    internal fun finishLayoutRestore() {
        synchronized(pageRestoreLock) {
            _workspacePageGestureState.value = _workspacePageGestureState.value.let {
                it.copy(epoch = it.epoch + 1, restoreInProgress = false, requiredLayoutRevision = workspaceRepository.layoutRestoreRevision)
            }
        }
        restoreOperationMutex.unlock()
    }

    internal suspend fun commitWorkspaceGesture(epoch: Long, action: suspend () -> Boolean): Boolean =
        restoreOperationMutex.withLock {
            if (workspaceRestoreInProgress || workspacePageEpoch != epoch) return@withLock false
            action()
        }

    private fun launchWorkspaceGesture(action: suspend () -> Unit) {
        val captured = _workspacePageGestureState.value
        if (captured.restoreInProgress) return
        scope.launch {
            restoreOperationMutex.withLock {
                if (!workspaceRestoreInProgress && workspacePageEpoch == captured.epoch) action()
            }
        }
    }

    internal suspend fun onLayoutRestored(firstRestoredPage: Long) {
        pageActionMutex.withLock {
            pageSelection.value = PageSelection(firstRestoredPage, layoutRestoreRevision = workspaceRepository.layoutRestoreRevision)
        }
        withContext(Dispatchers.IO) {
            shortcutMutationMutex.withLock {
                val publishers = appLauncher.shortcuts.pinnedPublishers() + workspaceRepository.shortcutPublishers() + feedShortcutKeys().map(::ShortcutPublisher) + gestureShortcutKeys().map(::ShortcutPublisher)
                for (publisher in publishers.distinct()) {
                    if (appLauncher.shortcuts.preparePinOwnership(publisher, emptySet())) {
                        syncAndroidPins(publisher)
                    }
                }
                shortcutRevision.update { it + 1 }
            }
        }
    }

    /** Drag hover changes what Home renders, not the page restored on a cold start. */
    internal fun previewWorkspacePageForDrag(pageId: Long) {
        synchronized(pageRestoreLock) {
            if (!workspaceRestoreInProgress) pageSelection.update { it.copy(dragPreview = DragPagePreview.Existing(pageId)) }
        }
    }

    internal fun previewNewWorkspacePageForDrag(afterPageId: Long) {
        synchronized(pageRestoreLock) {
            if (!workspaceRestoreInProgress) pageSelection.update { it.copy(dragPreview = DragPagePreview.Append(afterPageId)) }
        }
    }

    internal fun cancelWorkspacePagePreview() {
        pageSelection.update { if (it.dragPreview == null) it else it.copy(dragPreview = null) }
    }

    /** Commit the preview's page only after the exact drop has succeeded. */
    internal suspend fun finishWorkspacePagePreview(pageId: Long) {
        val epoch = workspacePageEpoch
        pageActionMutex.withLock {
            if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock
            if ((pageSelection.value.dragPreview as? DragPagePreview.Existing)?.pageId == pageId &&
                workspaceRepository.selectPage(pageId) && epoch == workspacePageEpoch
            ) {
                pageSelection.value = pageSelection.value.copy(saved = pageId, dragPreview = null)
            }
        }
    }

    internal suspend fun finishNewWorkspacePagePreview(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        cell: Int,
        grid: GridCanvas,
    ): Boolean = commitNewWorkspacePagePreview { afterPageId ->
        workspaceRepository.appendPageWithWorkspacePin(pinId, sourcePageId, sourceCell, afterPageId, cell, grid)
    }

    internal suspend fun finishNewWorkspacePagePreviewFromFolder(
        pinId: Long,
        folderId: Long,
        sourcePageId: Long?,
        cell: Int,
        grid: GridCanvas,
    ): Boolean = commitNewWorkspacePagePreview { afterPageId ->
        workspaceRepository.appendPageWithFolderMember(pinId, folderId, sourcePageId, afterPageId, cell, grid)
    }

    /** Materializes the trailing preview and moves the exact closed folder in one commit. */
    internal suspend fun finishNewWorkspacePagePreviewWithFolder(
        folderId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        cell: Int,
        grid: GridCanvas,
    ): Boolean = commitNewWorkspacePagePreview { afterPageId ->
        workspaceRepository.appendPageWithFolder(folderId, sourcePageId, sourceCell, afterPageId, cell, grid)
    }

    internal suspend fun finishNewWorkspacePagePreviewAtPosition(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        sourceExactX: Float?,
        sourceExactY: Float?,
        x: Float,
        y: Float,
        grid: GridCanvas,
    ): Boolean = commitNewWorkspacePagePreview { afterPageId ->
        workspaceRepository.appendPageWithWorkspacePinAtPosition(
            pinId, sourcePageId, sourceCell, sourceExactX, sourceExactY, afterPageId, x, y, grid,
        )
    }

    internal suspend fun finishNewWorkspacePagePreviewWithFolderAtPosition(
        folder: Folder,
        x: Float,
        y: Float,
        grid: GridCanvas,
    ): Boolean = commitNewWorkspacePagePreview { afterPageId ->
        workspaceRepository.appendPageWithFolderAtPosition(folder, afterPageId, x, y, grid)
    }

    internal suspend fun finishNewWorkspacePagePreviewFromDrawerAtPosition(
        app: LauncherApp,
        x: Float,
        y: Float,
        grid: GridCanvas,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean {
        val shortcutId = app.key.shortcutId
        if (shortcutId == null) {
            if (expectedSource != null) return false
            return commitNewWorkspacePagePreview { afterPageId ->
                workspaceRepository.appendPageWithDrawerAppAtPosition(app, afterPageId, x, y, grid)
            }
        }
        val publisher = ShortcutPublisher(app.key)
        return withContext(Dispatchers.IO) {
            shortcutMutationMutex.withLock {
                val added = commitNewWorkspacePagePreview { afterPageId ->
                    workspaceRepository.appendPageWithDrawerAppAtPosition(app, afterPageId, x, y, grid, desiredIds = { ids ->
                        replacePinsPreservingUnresolved(publisher, retainFeedAndUndoPins(publisher, ids), shortcutId.takeIf { it in ids })
                    }, expectedSource = expectedSource)
                }
                if (added) shortcutRevision.update { it + 1 }
                else _messages.tryEmit(LauncherMessage.SHORTCUT_UNAVAILABLE)
                added
            }
        }
    }

    internal suspend fun finishNewWorkspacePagePreviewWithDockPinAtPosition(
        pinId: Long,
        x: Float,
        y: Float,
        grid: GridCanvas,
        sourceSlot: Int? = null,
    ): Boolean = commitNewWorkspacePagePreview { afterPageId ->
        workspaceRepository.appendPageWithDockPinAtPosition(pinId, afterPageId, x, y, grid, sourceSlot)
    }

    internal suspend fun finishNewWorkspacePagePreviewFromFolderAtPosition(
        pinId: Long,
        folderId: Long,
        sourcePageId: Long?,
        x: Float,
        y: Float,
        grid: GridCanvas,
    ): Boolean = commitNewWorkspacePagePreview { afterPageId ->
        workspaceRepository.appendPageWithFolderMemberAtPosition(pinId, folderId, sourcePageId, afterPageId, x, y, grid)
    }

    private suspend inline fun commitNewWorkspacePagePreview(append: (Long) -> Long?): Boolean {
        val epoch = workspacePageEpoch
        return pageActionMutex.withLock {
            if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock false
            val preview = pageSelection.value.dragPreview as? DragPagePreview.Append ?: return@withLock false
            val committing = preview.copy(committing = true)
            pageSelection.update { it.copy(dragPreview = committing) }
            val pageId = try {
                append(preview.afterPageId)
            } catch (error: Throwable) {
                pageSelection.update { if (it.dragPreview == committing) it.copy(dragPreview = preview) else it }
                throw error
            }
            if (pageId == null) {
                pageSelection.update { if (it.dragPreview == committing) it.copy(dragPreview = preview) else it }
                return@withLock false
            }
            if (workspaceRestoreInProgress || epoch != workspacePageEpoch) {
                pageSelection.update { if (it.dragPreview == committing) it.copy(dragPreview = null) else it }
                return@withLock false
            }
            withContext(NonCancellable) {
                if (!workspaceRestoreInProgress && epoch == workspacePageEpoch && workspaceRepository.selectPage(pageId)) {
                    pageSelection.update { it.copy(saved = pageId) }
                }
            }
            try {
                // Keep the append preview until the committed destination is available to render.
                combine(state, workspacePageGestureState) { rendered, gesture ->
                    pageId in rendered.pageIds || gesture.epoch != epoch || gesture.restoreInProgress
                }.first { it }
            } catch (error: Throwable) {
                pageSelection.update { if (it.dragPreview == committing) it.copy(dragPreview = null) else it }
                throw error
            }
            if (workspaceRestoreInProgress || epoch != workspacePageEpoch) {
                pageSelection.update { if (it.dragPreview == committing) it.copy(dragPreview = null) else it }
                return@withLock false
            }
            true
        }
    }

    private suspend fun commitExistingWorkspacePageDrop(
        pageId: Long,
        requirePreview: Boolean,
        move: suspend () -> Boolean,
    ): Boolean {
        val epoch = workspacePageEpoch
        return pageActionMutex.withLock {
            if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock false
            val preview = pageSelection.value.dragPreview
            if ((requirePreview || preview != null) && (preview as? DragPagePreview.Existing)?.pageId != pageId) {
                return@withLock false
            }
            if (!move()) return@withLock false
            if (preview is DragPagePreview.Existing) {
                withContext(NonCancellable) {
                    if (!workspaceRestoreInProgress && epoch == workspacePageEpoch && workspaceRepository.selectPage(pageId)) {
                        pageSelection.update { it.copy(saved = pageId) }
                    }
                }
            }
            true
        }
    }

    private suspend fun reconcileRemovedPage(pageId: Long) {
        if (pageSelection.value.saved == pageId && !workspaceRepository.pageExists(pageId)) {
            pageSelection.update { it.copy(saved = workspaceRepository.savedActivePageId()) }
        }
    }

    /** Removes the captured page only if it is still active and has no saved content. */
    fun removeEmptyWorkspacePage(pageId: Long) {
        if (workspaceRestoreInProgress) return
        val epoch = workspacePageEpoch
        scope.launch {
            pageActionMutex.withLock {
                if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock
                if (pageId == state.value.pageIds.firstOrNull() || pageSelection.value.saved != pageId) return@withLock
                if (workspaceRepository.removeEmptyPage(pageId)) {
                    pageSelection.value = PageSelection(workspaceRepository.savedActivePageId())
                } else {
                    _messages.tryEmit(LauncherMessage.WORKSPACE_PAGE_NOT_EMPTY)
                }
            }
        }
    }

    /** Reorders the active page without changing the selected ID or its contents. */
    internal fun reorderWorkspacePage(pageId: Long, destinationIndex: Int, displayedOrder: List<Long>) {
        if (workspaceRestoreInProgress) return
        val epoch = workspacePageEpoch
        scope.launch {
            pageActionMutex.withLock {
                if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock
                val moved = pageSelection.value.saved == pageId &&
                    workspaceRepository.reorderPage(pageId, destinationIndex, displayedOrder)
                _messages.tryEmit(
                    if (moved) LauncherMessage.WORKSPACE_PAGE_REORDERED else LauncherMessage.WORKSPACE_PAGE_ORDER_CHANGED,
                )
            }
        }
    }

    /** Drawer/app-source insert into an empty workspace [cell] on [pageId]. */
    fun insertWorkspaceAt(app: LauncherApp, cell: Int, pageId: Long) {
        launchWorkspaceGesture { workspaceRepository.insertWorkspaceAt(app, cell, pageId) }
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
    ): Boolean = withContext(Dispatchers.IO) {
        workspaceRepository.placeCatalogSelection(
            keys, asFolder, anchor, expected, access, generation,
            available = { pageSelection.value.dragPreview == null && available(it) },
            jumpTarget = jumpTarget,
        )
    }

    internal suspend fun insertWorkspaceAtPosition(app: LauncherApp, pageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null, expectedSource: ShortcutDragSource? = null): Boolean {
        val shortcutId = app.key.shortcutId
        if (shortcutId == null) {
            if (expectedSource != null) return false
            return workspaceRepository.insertWorkspaceAtPosition(app, pageId, x, y, expectedToken)
        }
        val publisher = ShortcutPublisher(app.key)
        return withContext(Dispatchers.IO) {
            val result = shortcutMutationMutex.withLock {
                workspaceRepository.pinAppActionAtPosition(app, pageId, x, y, desiredIds = { ids ->
                    replacePinsPreservingUnresolved(publisher, retainFeedAndUndoPins(publisher, ids), shortcutId.takeIf { it in ids })
                }, expectedToken = expectedToken, expectedSource = expectedSource)
            }
            when (result) {
                AppActionPinResult.PINNED -> { shortcutRevision.update { it + 1 }; true }
                AppActionPinResult.FULL -> { _messages.tryEmit(LauncherMessage.WORKSPACE_FULL); false }
                AppActionPinResult.ALREADY_PINNED -> { _messages.tryEmit(LauncherMessage.SHORTCUT_ALREADY_PINNED); false }
                AppActionPinResult.UNAVAILABLE -> { _messages.tryEmit(LauncherMessage.SHORTCUT_UNAVAILABLE); false }
            }
        }
    }

    /** Drawer-source insert into the dock at [slot]; emits DOCK_FULL when full. */
    internal fun insertIntoDock(app: LauncherApp, slot: Int, expected: DockPlacementExpectation? = null) {
        launchWorkspaceGesture {
            if (!workspaceRepository.insertIntoDock(app, slot, expected)) {
                _messages.tryEmit(LauncherMessage.DOCK_FULL)
            }
        }
    }

    internal suspend fun dropShortcutIntoDock(
        app: LauncherApp,
        source: ShortcutDragSource?,
        expected: DockPlacementExpectation,
        groupTarget: DockIdentity?,
    ): Boolean {
        if (source == null) {
            if (app.key.className != DRAWER_SHORTCUT || app.key.packageName != appLauncher.contextForLegacy().packageName || app.key.shortcutId != null || app.key.legacyId != null) return false
        } else if (app.key.shortcutId == null) return false
        return commitSubgridFolderDrop(app, WorkspaceRepository.SubgridFolderDropSource.Drawer) { desiredIds ->
            when (groupTarget) {
                is DockIdentity.App -> workspaceRepository.createDockFolder(
                    app, groupTarget.id, "", WorkspaceRepository.FolderDropSource.Drawer, expected,
                    desiredIds = desiredIds, expectedSource = source,
                )
                is DockIdentity.Folder -> workspaceRepository.addToFolder(
                    app, groupTarget.id, WorkspaceRepository.FolderDropSource.Drawer, expected,
                    desiredIds = desiredIds, expectedSource = source,
                )
                null -> workspaceRepository.insertIntoDock(
                    app, expected.slot, expected, desiredIds = desiredIds, expectedSource = source,
                )
            }
        }
    }

    internal suspend fun createFolderAtPosition(
        dragged: LauncherApp,
        targetPinId: Long,
        targetPageId: Long,
        targetCell: Int,
        targetExactX: Float?,
        targetExactY: Float?,
        x: Float,
        y: Float,
        defaultTitle: String,
        source: WorkspaceRepository.SubgridFolderDropSource,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean {
        val created = commitSubgridFolderDrop(dragged, source) { desiredIds ->
            workspaceRepository.createFolderAtPosition(
                dragged, targetPinId, targetPageId, targetCell, targetExactX, targetExactY, x, y, defaultTitle, source, desiredIds = desiredIds, expectedSource = expectedSource,
            )
        }
        if (created && source is WorkspaceRepository.SubgridFolderDropSource.Workspace) {
            autoRemoveEmptiedPage(source.pageId)
        }
        return created
    }

    internal suspend fun addToFolderAtPosition(
        app: LauncherApp,
        folder: Folder,
        x: Float,
        y: Float,
        source: WorkspaceRepository.SubgridFolderDropSource,
        expectedSource: ShortcutDragSource? = null,
    ): Boolean {
        val added = commitSubgridFolderDrop(app, source) { desiredIds ->
            workspaceRepository.addToFolderAtPosition(app, folder, x, y, source, desiredIds = desiredIds, expectedSource = expectedSource)
        }
        if (added && source is WorkspaceRepository.SubgridFolderDropSource.Workspace) {
            autoRemoveEmptiedPage(source.pageId)
        }
        return added
    }

    private suspend fun commitSubgridFolderDrop(
        app: LauncherApp,
        source: WorkspaceRepository.SubgridFolderDropSource,
        commit: suspend ((suspend (Set<String>) -> Boolean)?) -> Boolean,
    ): Boolean {
        val shortcutId = app.key.shortcutId
        if (source != WorkspaceRepository.SubgridFolderDropSource.Drawer || shortcutId == null) return commit(null)
        val publisher = ShortcutPublisher(app.key)
        return withContext(Dispatchers.IO) {
            shortcutMutationMutex.withLock {
                val added = commit { ids ->
                    replacePinsPreservingUnresolved(publisher, retainFeedAndUndoPins(publisher, ids), shortcutId.takeIf { it in ids })
                }
                if (added) shortcutRevision.update { it + 1 }
                else _messages.tryEmit(LauncherMessage.SHORTCUT_UNAVAILABLE)
                added
            }
        }
    }

    /** Creates a folder at [targetCell] on [pageId] from a drop of [dragged] onto its occupant. */
    internal fun createFolderFromDrop(dragged: LauncherApp, targetCell: Int, defaultTitle: String, source: WorkspaceRepository.FolderDropSource, pageId: Long, expectedTargetPinId: Long? = null) {
        launchWorkspaceGesture {
            workspaceRepository.createFolderFromDrop(dragged, targetCell, defaultTitle, source, pageId, expectedTargetPinId)
        }
    }

    internal fun createDockFolder(dragged: LauncherApp, targetPinId: Long, title: String, source: WorkspaceRepository.FolderDropSource, expected: DockPlacementExpectation? = null) {
        launchWorkspaceGesture { workspaceRepository.createDockFolder(dragged, targetPinId, title, source, expected) }
    }

    internal fun reorderDockEntry(identity: DockIdentity, slot: Int, expected: DockPlacementExpectation? = null, sourceSlot: Int? = null) {
        launchWorkspaceGesture { workspaceRepository.reorderDockEntry(identity, slot, expected, sourceSlot) }
    }

    internal fun moveFolderToDock(folder: Folder, slot: Int, expected: DockPlacementExpectation? = null) {
        launchWorkspaceGesture { workspaceRepository.moveFolderToDock(folder, slot, expected) }
    }

    internal fun moveDockFolderToWorkspace(folder: Folder, pageId: Long, cell: Int) {
        launchWorkspaceGesture { workspaceRepository.moveDockFolderToWorkspace(folder, pageId, cell) }
    }

    /** Adds a dragged app into an existing folder. */
    internal fun addToFolder(app: LauncherApp, folderId: Long, source: WorkspaceRepository.FolderDropSource, expected: DockPlacementExpectation? = null, expectedFolder: Folder? = null) {
        launchWorkspaceGesture {
            if (workspaceRepository.addToFolder(app, folderId, source, expected, expectedFolder) &&
                source is WorkspaceRepository.FolderDropSource.Workspace
            ) {
                autoRemoveEmptiedPage(source.pageId)
            }
        }
    }

    /** Awaits an edge-preview drop so Home keeps the preview until the folder change is saved. */
    internal suspend fun groupWithCell(
        dragged: LauncherApp,
        targetCell: Int,
        defaultTitle: String,
        source: WorkspaceRepository.FolderDropSource,
        pageId: Long,
        target: AppKey,
        targetPinId: Long? = null,
    ): Boolean = commitExistingWorkspacePageDrop(pageId, requirePreview = true) {
        workspaceRepository.createFolderFromDrop(dragged, targetCell, defaultTitle, source, pageId, expectedTargetPinId = targetPinId, expectedTarget = target)
    }

    internal suspend fun joinFolder(
        app: LauncherApp,
        folderId: Long,
        source: WorkspaceRepository.FolderDropSource,
        pageId: Long,
        cell: Int,
    ): Boolean = commitExistingWorkspacePageDrop(pageId, requirePreview = true) {
        workspaceRepository.addToFolder(app, folderId, source, expectedPageId = pageId, expectedCell = cell)
    }

    internal suspend fun folderSelectionSnapshot(
        folder: Folder, access: FolderRenameAccess, generation: Long,
    ): FolderSelectionSnapshot? = workspaceRepository.folderSelectionSnapshot(folder, access, generation)

    private fun folderSelectionLabels(keys: Set<AppKey>): Map<AppKey, String> {
        val apps = try {
            val catalogue = discovery.discover(emptySet()).associateBy { it.key }
            val activities = keys.filterTo(mutableSetOf()) {
                it.shortcutId == null && it.legacyId == null && it !in catalogue
            }
            if (activities.isEmpty()) catalogue else catalogue + discovery.resolveSavedActivities(activities)
        } catch (_: SecurityException) {
            return emptyMap()
        } catch (_: IllegalStateException) {
            return emptyMap()
        }
        val shortcuts = keys.filter {
            it.shortcutId != null && appLauncher.shortcuts.folderProfileAvailable(it.userSerial)
        }
        val resolvedShortcuts = if (shortcuts.isNotEmpty() && appLauncher.shortcuts.canQuery()) {
            appLauncher.shortcuts.resolvePinned(shortcuts.associateWith { null }, apps)
        } else emptyMap()
        return buildMap {
            for (key in keys) {
                when {
                    key.legacyId != null -> {
                        if (!appLauncher.shortcuts.folderProfileAvailable(key.userSerial)) continue
                        if (apps[key.copy(legacyId = null)] == null && apps.values.none {
                                it.key.packageName == key.packageName && it.key.userSerial == key.userSerial
                            } && appLauncher.shortcuts.publisherApp(key) == null
                        ) continue
                        val record = appLauncher.legacyShortcuts.load(key) ?: continue
                        if (appLauncher.shortcuts.folderProfileAvailable(key.userSerial)) put(key, record.label)
                    }
                    key.shortcutId != null -> {
                        val app = resolvedShortcuts[key] ?: continue
                        if (appLauncher.shortcuts.canQuery() && appLauncher.shortcuts.folderProfileAvailable(key.userSerial)) {
                            put(key, app.label)
                        }
                    }
                    else -> {
                        val app = apps[key] ?: continue
                        if (discovery.isActivityAvailable(key)) put(key, app.label)
                    }
                }
            }
            entries.removeAll { (key, _) ->
                when {
                    key.shortcutId != null -> !appLauncher.shortcuts.canQuery() ||
                        !appLauncher.shortcuts.folderProfileAvailable(key.userSerial)
                    key.legacyId != null -> !appLauncher.shortcuts.folderProfileAvailable(key.userSerial)
                    else -> !discovery.isActivityAvailable(key)
                }
            }
        }
    }

    internal fun saveFolderSelection(
        snapshot: FolderSelectionSnapshot,
        removed: Set<AppKey>,
        added: List<AppKey>,
        access: FolderRenameAccess,
        generation: Long,
    ) {
        scope.launch(Dispatchers.IO) {
            val apps = added.mapNotNull { appCatalogue.value.byKey[it] }
            val context = appLauncher.contextForLegacy()
            val locale = context.resources.configuration.locales[0]
            val saved = apps.size == added.size && workspaceRepository.saveFolderSelection(
                snapshot, removed, apps, access, generation,
                locale,
                { keys ->
                    if (context.resources.configuration.locales[0] != locale) emptyMap()
                    else folderSelectionLabels(keys).takeIf { context.resources.configuration.locales[0] == locale } ?: emptyMap()
                },
            ) { key -> key in appCatalogue.value.byKey && discovery.isActivityAvailable(key) }
            if (!saved) _messages.tryEmit(LauncherMessage.FOLDER_APPS_UNAVAILABLE)
        }
    }

    internal suspend fun reorderFolderMember(folderId: Long, pageId: Long?, pinId: Long, targetId: Long): Boolean =
        workspaceRepository.reorderFolderMember(folderId, pageId, pinId, targetId)

    internal fun sortFolderMembers(folder: Folder, locale: Locale) {
        val members = state.value.folderContents[folder.id] ?: return
        if (members.size < 2) return
        val labels = buildMap(members.size) {
            for (member in members) put(member.id, member.app.label)
        }
        scope.launch { workspaceRepository.sortFolderMembers(folder.id, folder.pageId, labels, locale) }
    }

    internal suspend fun moveFolderMemberToCell(
        pinId: Long,
        folderId: Long,
        pageId: Long?,
        cell: Int,
        destinationPageId: Long? = pageId,
    ): Boolean = if (destinationPageId == null) {
        workspaceRepository.moveFolderMemberToCell(pinId, folderId, pageId, cell, destinationPageId)
    } else {
        commitExistingWorkspacePageDrop(destinationPageId, requirePreview = pageId != null && pageId != destinationPageId) {
            workspaceRepository.moveFolderMemberToCell(pinId, folderId, pageId, cell, destinationPageId)
        }
    }

    internal suspend fun moveFolderMemberToDock(pinId: Long, folder: Folder, slot: Int, expected: DockPlacementExpectation, group: Boolean): Boolean =
        workspaceRepository.moveFolderMemberToDock(pinId, folder, slot, expected, group)

    internal suspend fun moveWorkspacePinToCell(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        destinationPageId: Long,
        destinationCell: Int,
    ): Boolean =
        commitExistingWorkspacePageDrop(destinationPageId, requirePreview = true) {
            workspaceRepository.moveWorkspacePinToCell(pinId, sourcePageId, sourceCell, destinationPageId, destinationCell)
        }

    internal suspend fun moveDockPinToPosition(pinId: Long, destinationPageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null, sourceSlot: Int? = null): Boolean =
        workspaceRepository.moveDockPinToPosition(pinId, destinationPageId, x, y, expectedToken, sourceSlot)

    internal suspend fun moveDockFolderToPosition(folder: Folder, destinationPageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null): Boolean =
        workspaceRepository.moveDockFolderToPosition(folder, destinationPageId, x, y, expectedToken)

    internal suspend fun moveFolderMemberToPosition(
        pinId: Long,
        folderId: Long,
        sourcePageId: Long?,
        destinationPageId: Long,
        x: Float,
        y: Float,
        expectedToken: SubgridLayoutToken? = null,
    ): Boolean = workspaceRepository.moveFolderMemberToPosition(pinId, folderId, sourcePageId, destinationPageId, x, y, expectedToken)

    internal suspend fun previewSubgridPlacement(
        pageId: Long,
        x: Float,
        y: Float,
        excludedItemId: Long? = null,
        excludedFolderId: Long? = null,
        expectedSource: ShortcutDragSource? = null,
    ): SubgridPreview? =
        workspaceRepository.previewSubgridPlacement(pageId, x, y, excludedItemId, excludedFolderId, expectedSource)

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
    ): Boolean = workspaceRepository.moveWorkspacePinToPosition(
        pinId, sourcePageId, sourceCell, sourceExactX, sourceExactY, destinationPageId, x, y, expectedToken,
    )

    /** Returns a member of [folderId] to the first free grid cell (dissolves sparse folders). */
    internal suspend fun removeFromFolder(pinId: Long, folderId: Long, destinationPageId: Long? = null): FolderRemovalResult =
        workspaceRepository.removeFromFolder(pinId, folderId, destinationPageId)

    /** Renames a folder. */
    internal fun renameFolder(folderId: Long, title: String, access: FolderRenameAccess): Long = synchronized(folderRenameLock) {
        val generation = access.generation.get()
        val version = folderRenames.value.version + 1
        folderRenames.update { renames ->
            renames.copy(version = version, pending = renames.pending + (folderId to PendingFolderRename(title, version)))
        }
        check(folderRenameRequests.trySend(FolderRenameRequest(folderId, title, version, access, generation)).isSuccess)
        version
    }

    internal fun folderTitleSnapshot(folder: Folder): FolderTitleSnapshot {
        val renames = folderRenames.value
        val rendered = state.value
        val pending = renames.pending[folder.id]
        val title = if (pending != null && (pending.version > rendered.folderRenameVersion ||
                pending.revision == null || rendered.folderRenameRevision < pending.revision)
        ) pending.title else rendered.folders[folder.id]?.title ?: folder.title
        return FolderTitleSnapshot(title, renames.version)
    }

    /** Removes a folder, returning members to free grid cells. */
    internal suspend fun removeFolder(folderId: Long, destinationPageId: Long? = null): FolderRemovalResult =
        workspaceRepository.removeFolder(folderId, destinationPageId)

    internal suspend fun unpinFolderWithUndo(folder: Folder): RemovedFolder? = withContext(Dispatchers.IO) {
        shortcutMutationMutex.withLock {
            val removed = workspaceRepository.unpinFolder(folder) ?: return@withLock null
            pendingFolderUnpins[removed] = true
            removed
        }
    }

    internal suspend fun finishFolderUnpin(removed: RemovedFolder, undo: Boolean): FolderRestoreResult? =
        withContext(Dispatchers.IO) {
            shortcutMutationMutex.withLock {
                val restorable = pendingFolderUnpins.remove(removed) ?: return@withLock null
                try {
                    when {
                        !undo -> null
                        restorable -> workspaceRepository.restoreFolder(removed)
                        else -> FolderRestoreResult.UNAVAILABLE
                    }
                } finally {
                    try {
                        workspaceRepository.finishFolderUndo(removed)
                    } finally {
                        val publishers = buildSet {
                            for (member in removed.members) {
                                if (member.shortcutId != null) add(ShortcutPublisher(member.packageName, member.userSerial))
                            }
                            for (key in removed.shortcutKeys()) add(ShortcutPublisher(key))
                        }
                        for (publisher in publishers) syncAndroidPins(publisher)
                        pruneLegacySecrets()
                    }
                }
            }
        }

    internal suspend fun moveWorkspacePinToDockAtPosition(
        pinId: Long,
        sourcePageId: Long,
        sourceCell: Int,
        sourceExactX: Float?,
        sourceExactY: Float?,
        slot: Int,
        expected: DockPlacementExpectation? = null,
    ): Boolean {
        val result = workspaceRepository.moveWorkspacePinToDockAtPosition(
            pinId, sourcePageId, sourceCell, sourceExactX, sourceExactY, slot, expected,
        )
        if (result == DockMoveResult.FULL) _messages.tryEmit(LauncherMessage.DOCK_FULL)
        return result == DockMoveResult.MOVED
    }

    /** Workspace → dock drag at [slot] from [pageId]; emits [LauncherMessage.DOCK_FULL] when full. */
    internal fun moveWorkspaceToDock(app: LauncherApp, fromCell: Int, slot: Int, pageId: Long, expected: DockPlacementExpectation? = null, sourcePinId: Long? = null) {
        launchWorkspaceGesture {
            if (workspaceRepository.moveWorkspaceToDock(app, fromCell, slot, pageId, expected, sourcePinId) == DockMoveResult.FULL) {
                _messages.tryEmit(LauncherMessage.DOCK_FULL)
            }
        }
    }

    /** Dock → workspace drag onto an empty [cell] of [pageId]; no-op when the cell is occupied. */
    fun moveDockToWorkspace(pinId: Long, cell: Int, pageId: Long, sourceSlot: Int? = null) {
        launchWorkspaceGesture { workspaceRepository.moveDockToWorkspace(pinId, cell, pageId, sourceSlot) }
    }

    /** Moves the workspace pin from [fromCell] to [toCell] on [pageId]. */
    fun moveWithinWorkspace(app: LauncherApp, fromCell: Int, toCell: Int, pageId: Long) {
        launchWorkspaceGesture { workspaceRepository.moveWithinWorkspace(app, fromCell, toCell, pageId) }
    }

    internal suspend fun pageMoveOptions(app: LauncherApp, cell: Int, pageId: Long): PageMoveOptions? =
        workspaceRepository.pageMoveOptions(app.key, cell, pageId)

    internal fun movePinToPage(pinId: Long, cell: Int, pageId: Long, destinationId: Long, source: ShortcutDragSource, epoch: Long) {
        scope.launch {
            commitWorkspaceGesture(epoch) {
                val result = workspaceRepository.movePinToPage(pinId, cell, pageId, destinationId, source)
                reportPageMove(result, LauncherMessage.SHORTCUT_MOVED)
                if (result == PageMoveResult.MOVED) autoRemoveEmptiedPage(pageId)
                true
            }
        }
    }

    internal suspend fun folderPageMoveOptions(folder: Folder): PageMoveOptions? =
        workspaceRepository.folderPageMoveOptions(folder)

    internal fun moveFolderToPage(folder: Folder, destinationId: Long) {
        launchWorkspaceGesture {
            val result = workspaceRepository.moveFolderToPage(folder, destinationId)
            reportPageMove(result, LauncherMessage.FOLDER_MOVED)
            if (result == PageMoveResult.MOVED) folder.pageId?.let { autoRemoveEmptiedPage(it) }
        }
    }

    internal suspend fun moveFolderToCell(folder: Folder, pageId: Long, cell: Int, grid: GridCanvas): Boolean {
        val moved = commitExistingWorkspacePageDrop(pageId, requirePreview = folder.pageId != null && folder.pageId != pageId) {
            workspaceRepository.moveFolderToCell(folder, pageId, cell, grid)
        }
        if (moved) folder.pageId?.let { autoRemoveEmptiedPage(it) }
        return moved
    }

    internal suspend fun moveFolderToPosition(folder: Folder, destinationPageId: Long, x: Float, y: Float, expectedToken: SubgridLayoutToken? = null): Boolean {
        val moved = workspaceRepository.moveFolderToPosition(folder, destinationPageId, x, y, expectedToken)
        if (moved) folder.pageId?.let { autoRemoveEmptiedPage(it) }
        return moved
    }

    /** #184: makes the given page the main one (Home press/start/restart open it). */
    fun makePageMain(pageId: Long) {
        launchWorkspaceGesture { workspaceRepository.setMainPage(pageId) }
    }

    /** #184: the main page id, or null while the layout is unavailable. */
    fun mainPageId(): Long? = state.value.mainPageId

    /** #184: opens the main page (the Home press, a launcher start, a restart). */
    suspend fun selectMainPage(): Boolean {
        if (workspaceRestoreInProgress) return false
        val epoch = workspacePageEpoch
        return pageActionMutex.withLock {
            if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock false
            val main = workspaceRepository.repairPageSelections()
            if (workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock false
            if (!workspaceRepository.selectPage(main) || workspaceRestoreInProgress || epoch != workspacePageEpoch) return@withLock false
            pageSelection.value = pageSelection.value.copy(saved = main, dragPreview = null)
            true
        }
    }

    private suspend fun autoRemoveEmptiedPage(sourcePage: Long) {
        if (workspaceRepository.autoRemoveIfEmptied(sourcePage)) {
            val fallback = workspaceRepository.savedActivePageId()
            pageSelection.update { selection ->
                if (selection.saved == sourcePage) selection.copy(saved = fallback) else selection
            }
        }
    }

    private fun reportPageMove(result: PageMoveResult, success: LauncherMessage) {
        _messages.tryEmit(when (result) {
            PageMoveResult.MOVED -> success
            PageMoveResult.FULL -> LauncherMessage.MOVE_DESTINATION_FULL
            PageMoveResult.UNAVAILABLE -> LauncherMessage.MOVE_UNAVAILABLE
        })
    }

    /** Dock-internal reorder to [slot]. */
    fun reorderDock(pinId: Long, slot: Int) {
        scope.launch { workspaceRepository.reorderDock(pinId, slot) }
    }

    /** Places [app] into the first free cell of [pageId]; emits WORKSPACE_FULL when that page is full. */
    fun addToWorkspace(app: LauncherApp, pageId: Long) {
        scope.launch {
            if (!workspaceRepository.addToWorkspace(app, pageId)) _messages.tryEmit(LauncherMessage.WORKSPACE_FULL)
        }
    }

    internal suspend fun appActions(app: LauncherApp): List<LauncherApp> =
        withContext(Dispatchers.IO) { appLauncher.shortcuts.published(app) }

    internal suspend fun folderAppActions(): List<Pair<LauncherApp, LauncherApp>> =
        withContext(Dispatchers.IO) { appLauncher.shortcuts.selectable() }

    internal suspend fun gestureAppActions(): List<Pair<LauncherApp, LauncherApp>> =
        withContext(Dispatchers.IO) { appLauncher.shortcuts.selectable(publishedOnly = true) }

    internal suspend fun canQueryAppActions(): Boolean = withContext(Dispatchers.IO) { appLauncher.shortcuts.canQuery() }

    internal fun shortcutRecoveryPending(): Boolean = appLauncher.shortcuts.hasPinRecovery()

    private suspend fun recoverConfiguredPin(): Boolean {
        if (!appLauncher.shortcuts.hasPinRecovery()) return true
        val pending = appLauncher.shortcuts.pendingPinRecovery() ?: return false
        val shortcutId = workspaceRepository.configuredShortcutId(pending.token, pending.publisher.packageName, pending.publisher.userSerial)
            ?: return false
        if (shortcutId in pending.previousIds) return false
        if (!appLauncher.shortcuts.preparePinOwnership(pending.publisher, pending.previousIds)) return false
        if (!appLauncher.shortcuts.retainOwnedPins(pending.publisher, setOf(shortcutId))) return false
        return appLauncher.shortcuts.clearPinRecovery()
    }

    private data class ConfiguredPinAttempt(val publisher: ShortcutPublisher, val token: String, val previousIds: Set<String>)

    /** Called only under [shortcutMutationMutex]. */
    private fun rollbackCompletedConfiguredPin(attempt: ConfiguredPinAttempt, preserveExisting: Boolean) {
        val pending = appLauncher.shortcuts.pendingPinRecovery() ?: return
        if (pending.token != attempt.token) return
        val ids = if (preserveExisting) {
            val currentPinned = appLauncher.shortcuts.pinnedIds(attempt.publisher) ?: return
            attempt.previousIds + currentPinned
        } else attempt.previousIds
        if (appLauncher.shortcuts.restorePins(attempt.publisher, ids)) {
            appLauncher.shortcuts.clearPinRecovery()
        }
    }

    internal suspend fun placeConfiguredShortcut(
        source: AppKey, anchor: ConfiguredShortcutAnchor?, pageId: Long,
        result: ConfiguredShortcutResult, access: FolderRenameAccess, generation: Long,
        validate: () -> Boolean,
    ): AppActionPinResult =
        withContext(Dispatchers.IO + NonCancellable) {
            if ((result.legacy == null) == (result.request == null)) return@withContext AppActionPinResult.UNAVAILABLE
            val legacy = result.legacy
            if (legacy != null) {
                return@withContext shortcutMutationMutex.withLock {
                    val status = workspaceRepository.checkConfiguredShortcut(source, anchor, pageId, result.item, access, generation, validate)
                    if (status != AppActionPinResult.PINNED) return@withLock status
                    if (!appLauncher.legacyShortcuts.prepare(result.item.key, legacy)) return@withLock AppActionPinResult.UNAVAILABLE
                    var committed = false
                    try {
                        val placed = workspaceRepository.placeConfiguredShortcut(source, anchor, pageId, result.item, access, generation, validate)
                        committed = placed == AppActionPinResult.PINNED
                        if (committed) shortcutRevision.update { it + 1 }
                        placed
                    } finally {
                        appLauncher.legacyShortcuts.finish(result.item.key, committed)
                    }
                }
            }
            val request = result.request ?: return@withContext AppActionPinResult.UNAVAILABLE
            val shortcutId = result.item.key.shortcutId ?: return@withContext AppActionPinResult.UNAVAILABLE
            val publisher = ShortcutPublisher(result.item.key)
            var attempt: ConfiguredPinAttempt? = null
            val preflight = shortcutMutationMutex.withLock {
                if (!recoverConfiguredPin()) return@withLock AppActionPinResult.UNAVAILABLE
                val status = workspaceRepository.checkConfiguredShortcut(source, anchor, pageId, result.item, access, generation, validate)
                if (status != AppActionPinResult.PINNED) return@withLock status
                val snapshot = appLauncher.shortcuts.pinnedIds(publisher) ?: return@withLock AppActionPinResult.UNAVAILABLE
                if (shortcutId in snapshot) return@withLock AppActionPinResult.ALREADY_PINNED
                val managed = retainFeedAndUndoPins(publisher, workspaceRepository.shortcutIds(publisher.packageName, publisher.userSerial))
                if (!appLauncher.shortcuts.retainUnmanagedPins(publisher, snapshot - managed)) return@withLock AppActionPinResult.UNAVAILABLE
                if (!appLauncher.shortcuts.preparePinOwnership(publisher, snapshot)) return@withLock AppActionPinResult.UNAVAILABLE
                val token = java.util.UUID.randomUUID().toString()
                if (!appLauncher.shortcuts.writePinRecovery(PendingShortcutPinRecovery(publisher, token, snapshot))) return@withLock AppActionPinResult.UNAVAILABLE
                attempt = ConfiguredPinAttempt(publisher, token, snapshot)
                AppActionPinResult.PINNED
            }
            if (preflight != AppActionPinResult.PINNED) return@withContext preflight
            val pinAttempt = checkNotNull(attempt)
            val call = ConfiguredShortcutCallGate.call(
                timeoutMillis = 5_000,
                onLate = {
                    scope.launch(Dispatchers.IO) {
                        shortcutMutationMutex.withLock {
                            val preserveExisting = hasUnresolvedGestureTargets()
                            rollbackCompletedConfiguredPin(pinAttempt, preserveExisting)
                        }
                    }
                },
            ) { request.isValid && request.accept() }
            when (call) {
                ConfiguredCallResult.TimedOut -> AppActionPinResult.UNAVAILABLE
                ConfiguredCallResult.Busy -> {
                    shortcutMutationMutex.withLock { appLauncher.shortcuts.clearPinRecovery() }
                    AppActionPinResult.UNAVAILABLE
                }
                is ConfiguredCallResult.Completed -> shortcutMutationMutex.withLock {
                    val preserveExisting = hasUnresolvedGestureTargets()
                    val result = finalizeConfiguredPin(
                        accepted = call.result.getOrNull() == true,
                        confirmedLabel = { appLauncher.shortcuts.confirmedConfiguredLabel(publisher, shortcutId, pinAttempt.previousIds) },
                        commit = { label ->
                            workspaceRepository.placeConfiguredShortcut(
                                source, anchor, pageId,
                                result.item.copy(configuredToken = pinAttempt.token, shortcutLabel = label),
                                access, generation, validate,
                            )
                        },
                        rollback = { rollbackCompletedConfiguredPin(pinAttempt, preserveExisting) },
                        complete = {
                            shortcutRevision.update { it + 1 }
                        },
                    )
                    if (result == AppActionPinResult.PINNED) recoverConfiguredPin()
                    result
                }
            }
        }

    internal fun pinAppAction(action: LauncherApp, pageId: Long, source: ShortcutDragSource, epoch: Long) {
        val shortcutId = action.key.shortcutId ?: return
        val publisher = ShortcutPublisher(action.key)
        scope.launch(Dispatchers.IO) {
            var result = AppActionPinResult.UNAVAILABLE
            commitWorkspaceGesture(epoch) {
                result = shortcutMutationMutex.withLock {
                    workspaceRepository.pinAppAction(action, pageId, { ids ->
                        replacePinsPreservingUnresolved(publisher, retainFeedAndUndoPins(publisher, ids), shortcutId.takeIf { it in ids })
                    }, expectedSource = source)
                }
                true
            }
            when (result) {
                AppActionPinResult.PINNED -> shortcutRevision.update { it + 1 }
                AppActionPinResult.FULL -> _messages.tryEmit(LauncherMessage.WORKSPACE_FULL)
                AppActionPinResult.ALREADY_PINNED -> _messages.tryEmit(LauncherMessage.SHORTCUT_ALREADY_PINNED)
                AppActionPinResult.UNAVAILABLE -> _messages.tryEmit(LauncherMessage.SHORTCUT_UNAVAILABLE)
            }
        }
    }

    internal suspend fun resolveFeedActions(keys: Set<AppKey>): Map<AppKey, LauncherApp> =
        withContext(Dispatchers.IO) {
            appLauncher.shortcuts.resolvePinned(
                keys.filter { it.shortcutId != null }.associateWith { it.packageName },
                appCatalogue.value.byKey,
            )
        }

    internal suspend fun resolveFolderActions(keys: Set<AppKey>): Map<AppKey, LauncherApp> =
        withContext(Dispatchers.IO) {
            val resolved = appLauncher.shortcuts.resolvePinned(
                keys.filter { it.shortcutId != null && appLauncher.shortcuts.folderProfileAvailable(it.userSerial) }.associateWith { null },
                appCatalogue.value.byKey,
            )
            resolved.filterKeys { key ->
                appLauncher.shortcuts.folderProfileAvailable(key.userSerial) && appLauncher.shortcuts.canQuery()
            }
        }

    internal suspend fun saveFeedCards(cards: List<FeedCard>): Boolean = withContext(Dispatchers.IO) {
        shortcutMutationMutex.withLock {
            withContext(NonCancellable) {
                val oldKeys = feedShortcutKeys()
                val newKeys = feedShortcutKeys(cards)
                val oldIds = oldKeys.groupBy(::ShortcutPublisher).mapValues { (_, keys) -> keys.mapNotNull { it.shortcutId }.toSet() }
                val newIds = newKeys.groupBy(::ShortcutPublisher).mapValues { (_, keys) -> keys.mapNotNull { it.shortcutId }.toSet() }
                val touched = mutableSetOf<ShortcutPublisher>()
                val prepared = try {
                    var ok = true
                    prepare@ for ((publisher, ids) in newIds) {
                        for (id in ids - oldIds[publisher].orEmpty()) {
                            touched.add(publisher)
                            val workspaceIds = workspaceRepository.shortcutIds(publisher.packageName, publisher.userSerial)
                            val retained = retainFeedAndUndoPins(publisher, workspaceIds) + ids
                            if (!replacePinsPreservingUnresolved(publisher, retained, id)) {
                                ok = false
                                break@prepare
                            }
                        }
                    }
                    ok
                } catch (_: SQLiteException) {
                    false
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
                if (!prepared) {
                    for (previous in touched) {
                        val synced = try { syncAndroidPins(previous) } catch (_: Exception) { false }
                        if (synced) pendingPinSync.remove(previous)
                        else pendingPinSync.add(previous)
                    }
                    return@withContext false
                }
                val saved = try { appLauncher.feedCards.save(cards) } catch (_: Exception) { false }
                for (publisher in oldIds.keys + newIds.keys + touched) {
                    val synced = try { syncAndroidPins(publisher) } catch (_: Exception) { false }
                    if (synced) pendingPinSync.remove(publisher)
                    else pendingPinSync.add(publisher)
                }
                saved
            }
        }
    }

    internal suspend fun workspacePinId(app: LauncherApp, cell: Int, pageId: Long): Long? = workspaceRepository.workspacePinId(app.key, cell, pageId)

    internal suspend fun pinForEdit(pinId: Long, cell: Int, pageId: Long?, key: AppKey, folderId: Long? = null): WorkspaceItem? =
        workspaceRepository.pinForEdit(pinId, cell, pageId, key, folderId)

    internal suspend fun unresolvedPinGestures(pinId: Long) = withContext(Dispatchers.IO) {
        try {
            workspaceRepository.unresolvedPinGestures(pinId)
        } catch (_: SQLiteException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    internal suspend fun unresolvedFolderGestures(folderId: Long) = withContext(Dispatchers.IO) {
        try {
            workspaceRepository.unresolvedFolderGestures(folderId)
        } catch (_: SQLiteException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    internal suspend fun editFolder(expected: Folder, title: String, swipeToOpen: Boolean, up: FolderAction, down: FolderAction, tap: FolderAction, access: FolderRenameAccess, generation: Long, expectedGestures: UnresolvedGestureState? = null, clearUnresolvedUp: Boolean = false, clearUnresolvedDown: Boolean = false, clearUnresolvedTap: Boolean = false): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        shortcutMutationMutex.withLock {
            if (folderRenames.value.pending.containsKey(expected.id)) return@withLock false
            val oldKeys = expected.shortcutKeys().toSet()
            val newKeys = folderShortcutKeys(up, down, tap)
            val added = newKeys - oldKeys
            val touched = mutableSetOf<ShortcutPublisher>()
            var committed = false
            val saved = try {
                workspaceRepository.editFolder(expected, title, swipeToOpen, up, down, tap, access, generation, expectedGestures = expectedGestures, clearUnresolvedUp = clearUnresolvedUp, clearUnresolvedDown = clearUnresolvedDown, clearUnresolvedTap = clearUnresolvedTap, beforeSave = beforeSave@ { workspaceIds ->
                    for ((publisher, keys) in added.groupBy(::ShortcutPublisher)) {
                        val managed = retainFeedAndUndoPins(publisher, workspaceIds[publisher].orEmpty())
                        if (!appLauncher.shortcuts.folderProfileAvailable(publisher.userSerial)) return@beforeSave false
                        val snapshot = appLauncher.shortcuts.pinnedIds(publisher)
                        if (snapshot == null || !appLauncher.shortcuts.retainUnmanagedPins(publisher, snapshot - managed)) {
                            return@beforeSave false
                        }
                        val ids = keys.mapNotNull { it.shortcutId }.toSet()
                        touched.add(publisher)
                        for (id in ids) {
                            if (!replacePinsPreservingUnresolved(publisher, managed + ids, id)) {
                                return@beforeSave false
                            }
                        }
                    }
                    true
                }) { key ->
                    if (key.shortcutId != null) (key in oldKeys || key in added) && appLauncher.shortcuts.folderProfileAvailable(key.userSerial)
                    else key in appCatalogue.value.byKey && discovery.isActivityAvailable(key)
                }.also { committed = it }
            } finally {
                val publishers = if (committed) (oldKeys + newKeys).map(::ShortcutPublisher).toSet() else touched
                for (publisher in publishers) {
                    val synced = try { syncAndroidPins(publisher) } catch (_: Exception) { false }
                    if (synced) pendingPinSync.remove(publisher) else pendingPinSync.add(publisher)
                }
            }
            if (saved) {
                resyncAfterUnresolvedResolution(expectedGestures)
                shortcutRevision.update { it + 1 }
            }
            saved
        }
    }

    internal suspend fun editWorkspacePin(pinId: Long, cell: Int, pageId: Long?, source: AppKey, expectedTarget: AppKey?, target: AppKey?, changeLabel: Boolean, label: String?, expectedDownTarget: AppKey?, downTarget: AppKey?, access: FolderRenameAccess, generation: Long, sourceAvailable: () -> Boolean, expectedIcon: String? = null, icon: String? = null, changeIcon: Boolean = false, folderId: Long? = null, expectedGestures: UnresolvedGestureState? = null, clearUnresolvedUp: Boolean = false, clearUnresolvedDown: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (target != expectedTarget && target != null && target !in appCatalogue.value.byKey) return@withContext false
        if (downTarget != expectedDownTarget && downTarget != null && downTarget !in appCatalogue.value.byKey) return@withContext false
        shortcutMutationMutex.withLock {
            val saved = workspaceRepository.editWorkspacePin(pinId, cell, pageId, source, expectedTarget, target, changeLabel, label, expectedDownTarget, downTarget, access, generation, available = { key ->
                key in appCatalogue.value.byKey && discovery.isActivityAvailable(key)
            }, sourceAvailable = { sourceAvailable() && (!changeIcon || discovery.isActivityAvailable(source)) }, expectedIcon = expectedIcon, icon = icon, changeIcon = changeIcon, folderId = folderId, expectedGestures = expectedGestures, clearUnresolvedUp = clearUnresolvedUp, clearUnresolvedDown = clearUnresolvedDown)
            if (saved) resyncAfterUnresolvedResolution(expectedGestures)
            saved
        }
    }

    internal fun recheckAppActions() {
        scope.launch(Dispatchers.IO) {
            val changed = shortcutMutationMutex.withLock {
                val allowed = appLauncher.shortcuts.canQuery()
                if (hadShortcutHostPermission == allowed && !appLauncher.shortcuts.hasPinRecovery() && pendingPinSync.isEmpty()) return@withLock false
                hadShortcutHostPermission = allowed
                if (allowed && recoverConfiguredPin()) {
                    // Reconcile a prior interruption between Android and Room, or a removal while
                    // another launcher held the Home role. Only our own Android pins are touched.
                    val publishers = (appLauncher.shortcuts.pinnedPublishers() + workspaceRepository.shortcutPublishers() + feedShortcutKeys().map(::ShortcutPublisher) + gestureShortcutKeys().map(::ShortcutPublisher) + pendingPinSync).distinct()
                    for (publisher in publishers) {
                        val synced = try { syncAndroidPins(publisher) } catch (_: Exception) { false }
                        if (synced) pendingPinSync.remove(publisher)
                        else pendingPinSync.add(publisher)
                    }
                }
                true
            }
            if (changed) shortcutRevision.update { it + 1 }
        }
    }

    /** Called under [shortcutMutationMutex] to retain secrets needed for folder undo. */
    private suspend fun pruneLegacySecrets() {
        val undoIds = buildSet {
            for (snapshot in pendingFolderUnpins.keys) {
                for (member in snapshot.members) {
                    if (!member.legacyRecreate) member.legacyId?.let { add(it) }
                }
            }
        }
        workspaceRepository.pruneLegacySecrets { live -> appLauncher.legacyShortcuts.prune(live + undoIds) }
    }

    private suspend fun hasUnresolvedGestureTargets(): Boolean =
        gesturePreferences.hasUnresolvedLegacyGestureTargets() ||
            workspaceRepository.hasUnresolvedLegacyGestureTargets()

    /** Called under [shortcutMutationMutex] after resolving captured unavailable gestures. */
    private suspend fun resyncAfterUnresolvedResolution(expected: UnresolvedGestureState?) {
        if (expected == null || !(expected.up || expected.down || expected.tap)) return
        val unresolved = try {
            hasUnresolvedGestureTargets()
        } catch (_: SQLiteException) {
            pendingPinSync.addAll(appLauncher.shortcuts.pinnedPublishers())
            return
        } catch (_: IOException) {
            pendingPinSync.addAll(appLauncher.shortcuts.pinnedPublishers())
            return
        } catch (_: SecurityException) {
            pendingPinSync.addAll(appLauncher.shortcuts.pinnedPublishers())
            return
        }
        if (unresolved) return
        for (publisher in appLauncher.shortcuts.pinnedPublishers()) {
            val synced = try { syncAndroidPins(publisher) } catch (_: Exception) { false }
            if (synced) pendingPinSync.remove(publisher) else pendingPinSync.add(publisher)
        }
    }

    private suspend fun replacePinsPreservingUnresolved(
        publisher: ShortcutPublisher,
        ids: Set<String>,
        newId: String? = null,
    ): Boolean {
        val retained = if (hasUnresolvedGestureTargets()) {
            val pinned = appLauncher.shortcuts.pinnedIds(publisher) ?: return false
            ids + pinned
        } else ids
        return appLauncher.shortcuts.replacePins(publisher, retained, newId)
    }

    private suspend fun syncAndroidPins(publisher: ShortcutPublisher, skipEmpty: Boolean = false): Boolean {
        val ids = retainFeedAndUndoPins(publisher, workspaceRepository.shortcutIds(publisher.packageName, publisher.userSerial))
        if (skipEmpty && ids.isEmpty()) return false
        if (!recoverConfiguredPin()) return false
        return replacePinsPreservingUnresolved(publisher, ids)
    }

    private suspend fun retryChangedShortcuts(
        publisher: ShortcutPublisher,
        publishedIds: Set<String>,
        failures: MutableMap<ShortcutPublisher, MutableSet<ShortcutRetryState>>,
    ) = withContext(Dispatchers.IO) {
        shortcutMutationMutex.withLock {
            val ids = retainFeedAndUndoPins(publisher, workspaceRepository.shortcutIds(publisher.packageName, publisher.userSerial))
            if (ids.isEmpty()) {
                failures.remove(publisher)
                return@withLock
            }
            val pinned = appLauncher.shortcuts.pinnedIds(publisher)
            if (pinned == null) {
                failures.remove(publisher)
                return@withLock
            }
            val state = ShortcutRetryState(ids, pinned, publishedIds.intersect(ids))
            if (state in failures[publisher].orEmpty() || !recoverConfiguredPin()) return@withLock
            if (replacePinsPreservingUnresolved(publisher, ids)) {
                failures.remove(publisher)
            } else if (appLauncher.shortcuts.pinnedIds(publisher) != null) {
                // Failed pin and rollback callbacks must not retry the same observed state forever.
                failures.getOrPut(publisher) { mutableSetOf() }.add(state)
            }
        }
    }

    private suspend fun retryAvailableShortcuts(packageNames: Set<String>, userSerial: Long) = withContext(Dispatchers.IO) {
        shortcutMutationMutex.withLock {
            val publishers = workspaceRepository.shortcutPublishers() + feedShortcutKeys().map(::ShortcutPublisher) +
                gestureShortcutKeys().map(::ShortcutPublisher) +
                pendingFolderUnpins.keys.flatMap { snapshot ->
                    snapshot.members.filter { it.shortcutId != null }.map { ShortcutPublisher(it.packageName, it.userSerial) } +
                        snapshot.shortcutKeys().map(::ShortcutPublisher)
                }
            var changed = false
            for (publisher in publishers) {
                if (publisher.userSerial == userSerial && publisher.packageName in packageNames &&
                    syncAndroidPins(publisher, skipEmpty = true)
                ) changed = true
            }
            if (changed) shortcutRevision.update { it + 1 }
        }
    }

    private fun feedShortcutKeys(): Set<AppKey> =
        feedShortcutKeys(appLauncher.feedCards.load()) + feedShortcutKeys(appLauncher.feedCards.recoveryCards())

    private fun feedShortcutKeys(cards: List<FeedCard>): Set<AppKey> = buildSet {
        for (card in cards) {
            for (key in card.actions) if (key.shortcutId != null) add(key)
            card.featured?.let { if (it.shortcutId != null) add(it) }
        }
    }

    /** Called under [shortcutMutationMutex] for every Android publisher replacement. */
    private fun retainFeedAndUndoPins(publisher: ShortcutPublisher, ids: Set<String>): Set<String> {
        var retained: MutableSet<String>? = null
        for (key in gestureShortcutKeys()) {
            val id = key.shortcutId ?: continue
            if (key.packageName == publisher.packageName && key.userSerial == publisher.userSerial && id !in ids) {
                (retained ?: ids.toMutableSet().also { retained = it }).add(id)
            }
        }
        for (key in feedShortcutKeys()) {
            val id = key.shortcutId ?: continue
            if (key.packageName == publisher.packageName && key.userSerial == publisher.userSerial && id !in ids) {
                (retained ?: ids.toMutableSet().also { retained = it }).add(id)
            }
        }
        for (snapshot in pendingFolderUnpins.keys) {
            for (key in snapshot.shortcutKeys()) {
                val id = key.shortcutId ?: continue
                if (key.packageName == publisher.packageName && key.userSerial == publisher.userSerial && id !in ids) {
                    (retained ?: ids.toMutableSet().also { retained = it }).add(id)
                }
            }
            for (member in snapshot.members) {
                val id = member.shortcutId ?: continue
                if (member.packageName == publisher.packageName && member.userSerial == publisher.userSerial && id !in ids) {
                    (retained ?: ids.toMutableSet().also { retained = it }).add(id)
                }
            }
        }
        return retained ?: ids
    }

    fun removeFromWorkspace(app: LauncherApp, cell: Int, pageId: Long, expectedPinId: Long? = null) {
        scope.launch(Dispatchers.IO) {
            if (app.key.shortcutId == null) {
                pageActionMutex.withLock {
                    if (workspaceRepository.removeFromWorkspace(app, cell, pageId, expectedPinId)) {
                        reconcileRemovedPage(pageId)
                    }
                }
            } else {
                shortcutMutationMutex.withLock {
                    workspaceRepository.removeFromWorkspace(app, cell, pageId, expectedPinId)
                    syncAndroidPins(ShortcutPublisher(app.key))
                }
            }
        }
    }

    fun addToDock(app: LauncherApp) {
        scope.launch {
            if (!workspaceRepository.addToDock(app)) _messages.tryEmit(LauncherMessage.DOCK_FULL)
        }
    }

    internal fun copyWorkspacePinToDock(app: LauncherApp, source: ShortcutDragSource, epoch: Long) {
        scope.launch {
            var result = DockMoveResult.SOURCE_MISSING
            commitWorkspaceGesture(epoch) {
                result = workspaceRepository.copyWorkspacePinToDock(app, source)
                true
            }
            when (result) {
                DockMoveResult.MOVED -> Unit
                DockMoveResult.FULL -> _messages.tryEmit(LauncherMessage.DOCK_FULL)
                DockMoveResult.SOURCE_MISSING -> _messages.tryEmit(LauncherMessage.MOVE_UNAVAILABLE)
            }
        }
    }

    fun removeFromDock(pinId: Long) {
        val key = state.value.dock.pins.firstOrNull { it.id == pinId }?.app?.key
        scope.launch(Dispatchers.IO) {
            if (key?.shortcutId == null) {
                workspaceRepository.removeFromDock(pinId)
            } else {
                shortcutMutationMutex.withLock {
                    workspaceRepository.removeFromDock(pinId)
                    syncAndroidPins(ShortcutPublisher(key))
                }
            }
        }
    }

    /** A locale change updates app metadata, not the saved layout. */
    internal fun refreshLocalizedApps() {
        scope.launch {
            refreshMutex.withLock {
                publishCatalogue(discoverApps())
            }
        }
    }

    /** An icon-pack change updates app artwork, not the saved layout. */
    internal fun refreshAppArtwork() {
        scope.launch {
            refreshMutex.withLock {
                publishCatalogue(discoverApps())
            }
        }
    }

    private fun publishCatalogue(catalogue: AppCatalogue) {
        appCatalogue.value = catalogue
        drawerCatalogue.value = catalogue.apps
        discoveredCatalogue.value = catalogue
    }

    private suspend fun discoverApps(decodeIconsFor: Set<AppKey>? = null): AppCatalogue =
        withContext(Dispatchers.IO) { AppCatalogue(discovery.discover(decodeIconsFor)) }

    /** Refresh membership for a smart-folder snapshot without decoding or publishing icons. */
    internal suspend fun catalogueForDrawerGroupConversion(): List<LauncherApp> =
        refreshMutex.withLock { withContext(Dispatchers.IO) { discovery.discover(emptySet()) } }

    /**
     * Re-enumerates the catalogue outside the package-event pipeline (#203): a
     * framework that loses or withholds package events (observed on a wedged AVD
     * session where installs stopped emitting and only a framework restart
     * refreshed the drawer) self-heals on the next call. Runs the full pass so
     * the emission carries complete icons and lands as a single update.
     */
    fun refreshCatalogue() {
        scope.launch { refresh(quickPhase = false) }
    }

    /**
     * Refreshes launchable apps, seeds the layout on first run, and confirms
     * installed packages without removing pins for unconfirmed packages.
     * Serialized with a mutex so overlapping package events cannot double-seed;
     * [WorkspaceRepository.seedOrAdopt] additionally keeps the adopt-or-seed
     * decision atomic against pins placed before the first seed completes.
     *
     * Two phases: the first catalogue decodes icons only for the saved layout
     * (the tiles the first frame shows) so Home renders without waiting for one
     * launcher IPC per app; a second pass decodes the rest and re-emits so pending
     * artwork lands (#283).
     */
    private suspend fun refresh(quickPhase: Boolean = true, added: PackageEvent.Added? = null): Unit = refreshMutex.withLock {
        // The fast phase (process init) decodes icons only for the tiles the first
        // frame shows and fills the drawer in a second pass. A mid-session refresh
        // (lost package events, #203) runs the full pass: the catalogue is already
        // warm, and a single complete emission avoids the pending-icon flicker.
        val savedKeys = if (quickPhase) workspaceRepository.savedLayout.first().items.mapTo(HashSet()) { it.key } else null
        if (savedKeys != null && discoveredCatalogue.value == null) {
            val cached = withContext(Dispatchers.IO) { iconCache.load(savedKeys) }
            if (cached.isNotEmpty()) appCatalogue.value = AppCatalogue(cached, ready = false)
        }
        val catalogue = discoverApps(savedKeys)
        publishCatalogue(catalogue)
        if (catalogue.apps.isNotEmpty()) {
            workspaceRepository.seedOrAdopt(catalogue.apps, discovery::freshDockPackageOrder)
        }
        withContext(Dispatchers.IO) {
            workspaceRepository.confirmInstalledPackages(discovery::isPackageConfirmedInstalled)
            shortcutMutationMutex.withLock {
                for (snapshot in pendingFolderUnpins.keys) {
                    snapshot.confirmInstalled(discovery::isPackageConfirmedInstalled)
                }
            }
        }
        if (added != null) {
            val app = catalogue.apps.firstOrNull {
                it.key.packageName == added.packageName && it.key.userSerial == added.userSerial
            }
            if (app != null) workspaceRepository.pinNewlyInstalledApp(app)
        }
        val deferred = if (quickPhase) catalogue.apps.count { it.icon == null } else 0
        if (deferred > 0) {
            // Let the fast catalogue propagate to Home before the slower full decode.
            yield()
            // #283: on first run the layout is seeded with no saved keys, so the fast
            // phase decodes zero icons. Re-emit the fully decoded catalogue so workspace
            // tiles bind with artwork instead of staying label-only until restart.
            publishCatalogue(discoverApps(decodeIconsFor = null))
        }
    }
}
