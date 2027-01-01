package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.AppKey

/** Where a persisted launcher item lives. */
enum class Container { WORKSPACE, DOCK }

internal const val DEFAULT_WORKSPACE_PAGE_ID = 1L

/** A folder member keeps its own [pinId], but the placement describes its folder, not its rank. */
internal data class ConfiguredShortcutAnchor(
    val pinId: Long,
    val cell: Int,
    val container: Container = Container.WORKSPACE,
    val folderId: Long? = null,
    val exactX: Float? = null,
    val exactY: Float? = null,
)

/**
 * One persisted entry of the launcher layout: an app placed either in a workspace
 * grid cell or at a dock position (docks reuse [cellIndex] as the sort order).
 * [userSerial] keeps entries of different Android profiles apart. A non-null
 * [folderId] means the entry lives inside that folder ([cellIndex] is then its
 * position within the folder). [pageId] identifies the page for top-level
 * workspace items only; it is null for dock items and folder members.
 *
 * [customLabel] is a per-pin rename by the user: it overrides the visible label
 * of this one pin without changing the app's catalogue entry or any position.
 * [shortcutLabel] caches the publisher's action label at pin time so saved
 * app-published action pins ([AppKey.shortcutId] set) can still be rendered and
 * launched if the launcher later loses the role and the live action query. Both
 * stay null for ordinary app pins.
 */
data class WorkspaceItem(
    val id: Long,
    val key: AppKey,
    val container: Container,
    val cellIndex: Int,
    val userSerial: Long = 0,
    val folderId: Long? = null,
    val pageId: Long? = if (container == Container.WORKSPACE && folderId == null) DEFAULT_WORKSPACE_PAGE_ID else null,
    val customLabel: String? = null,
    val shortcutLabel: String? = null,
    val exactX: Float? = null,
    val exactY: Float? = null,
    val swipeTarget: AppKey? = null,
    val configuredToken: String? = null,
    val legacyRecreate: Boolean = false,
    val swipeDownTarget: AppKey? = null,
    val iconOverride: String? = null,
)
