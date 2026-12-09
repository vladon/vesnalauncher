package dev.vladon.vesna.launcher.ui

import android.content.Context
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.FolderPin

internal fun folderHasSwipe(folder: Folder, down: Boolean): Boolean =
    if (down) folder.swipeDownAction != FolderAction.None
    else folder.swipeToOpen || folder.swipeUpAction != FolderAction.None

internal fun gestureActionLabel(action: GestureAction): Int = when (action) {
    GestureAction.NONE -> R.string.settings_gesture_action_none
    GestureAction.DESKTOP_PREVIEWS -> R.string.settings_gesture_action_desktop_previews
    GestureAction.DEFAULT_PAGE -> R.string.settings_gesture_action_default_page
    GestureAction.JUMP_TO_PAGE -> R.string.settings_gesture_action_jump_page
    GestureAction.EXPAND_NOTIFICATIONS -> R.string.settings_gesture_action_notifications
    GestureAction.EXPAND_QUICK_SETTINGS -> R.string.settings_gesture_action_quick_settings
    GestureAction.RECENT_APPS -> R.string.settings_gesture_action_recents
    GestureAction.SCREEN_LOCK -> R.string.settings_gesture_action_screen_lock
    GestureAction.TOGGLE_NOTIFICATION_BAR -> R.string.settings_gesture_action_toggle_notification_bar
    GestureAction.OPEN_DRAWER -> R.string.settings_gesture_action_drawer
    GestureAction.OPEN_SEARCH -> R.string.settings_gesture_action_search
    GestureAction.OPEN_SETTINGS -> R.string.settings_gesture_action_settings
    GestureAction.OPEN_ASSISTANT -> R.string.settings_gesture_action_assistant
    GestureAction.OPEN_FEED -> R.string.settings_gesture_action_feed
    GestureAction.TOGGLE_DOCK -> R.string.settings_gesture_action_toggle_dock
}

internal fun folderTileDescription(context: Context, folder: Folder, members: List<FolderPin>): String {
    val name = folder.title.ifBlank { context.getString(R.string.folder_open_hint, members.size) }
    if (!folder.swipeToOpen) return name
    val action = when (val binding = folder.tapAction) {
        FolderAction.None -> context.getString(R.string.icon_swipe_none)
        FolderAction.FirstItem -> members.firstOrNull { it.id == folder.firstMemberId }?.app?.accessibilityLabel
            ?: context.getString(R.string.folder_action_unavailable)
        is FolderAction.App -> members.firstOrNull { it.app.key == binding.key }?.app?.accessibilityLabel
            ?: context.getString(R.string.folder_assigned_app)
        is FolderAction.JumpToPage -> context.getString(R.string.settings_gesture_action_jump_page)
        is FolderAction.SnapshotPage -> context.getString(R.string.settings_gesture_action_jump_page)
        is FolderAction.Global -> context.getString(gestureActionLabel(binding.action))
    }
    return context.getString(R.string.folder_cover_accessibility, name, action)
}
