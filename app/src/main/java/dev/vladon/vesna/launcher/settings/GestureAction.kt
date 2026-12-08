package dev.vladon.vesna.launcher.settings

import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.folderActionFromStorage

/** Actions a Home gesture can be bound to (#183 phase 1: the swipe down). */
enum class GestureAction(val preferenceValue: String) {
    NONE("none"),
    EXPAND_NOTIFICATIONS("notifications"),
    OPEN_DRAWER("drawer"),
    OPEN_SEARCH("search"),
    DESKTOP_PREVIEWS("desktop_previews"),
    DEFAULT_PAGE("default_page"),
    JUMP_TO_PAGE("jump_page"),
    OPEN_SETTINGS("settings"),
    OPEN_ASSISTANT("assistant"),
    OPEN_FEED("feed"),
    EXPAND_QUICK_SETTINGS("quick_settings"),
    RECENT_APPS("recent_apps"),
    SCREEN_LOCK("screen_lock"),
    TOGGLE_NOTIFICATION_BAR("toggle_notification_bar"),
    TOGGLE_DOCK("toggle_dock");

    companion object {
        fun fromPreference(value: String?): GestureAction {
            if (value?.startsWith("jump_page:") == true) {
                return if (PageTarget.parse(value.removePrefix("jump_page:")) != null) JUMP_TO_PAGE else NONE
            }
            return entries.firstOrNull { it != JUMP_TO_PAGE && it.preferenceValue == value } ?: NONE
        }
    }
}

data class PageTarget(val generation: String, val pageId: Long) {
    val storageValue: String get() = "$generation:$pageId"

    internal fun isValid(): Boolean = parse(storageValue) == this

    companion object {
        fun parse(value: String?): PageTarget? {
            if (value == null) return null
            val separator = value.indexOf(':')
            if (separator < 0) return null
            val generation = value.substring(0, separator)
            val pageIdString = value.substring(separator + 1)
            val uuid = try {
                java.util.UUID.fromString(generation)
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (uuid.toString() != generation) return null
            val pageId = pageIdString.toLongOrNull() ?: return null
            if (pageId <= 0 || pageId.toString() != pageIdString) return null
            return PageTarget(generation, pageId)
        }
    }
}

internal data class GestureBinding(
    val action: GestureAction,
    val pageTarget: PageTarget? = null,
    val target: AppKey? = null,
    val targetToken: String? = null,
) {
    val isTarget: Boolean get() = targetToken != null
    val isAssigned: Boolean get() = isTarget || action != GestureAction.NONE

    fun sameSelectionAs(other: GestureBinding): Boolean =
        if (targetToken != null || other.targetToken != null) {
            targetToken != null && targetToken == other.targetToken
        } else {
            this == other
        }

    companion object {
        fun fromPreference(value: String?, protectedTarget: String? = null): GestureBinding {
            if (value?.startsWith("target:") == true) {
                val personal = value.startsWith("target:personal:")
                val work = value.startsWith("target:work:")
                val stored = when {
                    personal -> value.removePrefix("target:personal:")
                    work -> protectedTarget
                    else -> null
                }
                val app = stored?.let { folderActionFromStorage(it) } as? FolderAction.App
                val key = app?.key?.takeIf { if (personal) it.userSerial == 0L else work && it.userSerial != 0L }
                return GestureBinding(GestureAction.NONE, target = key, targetToken = value)
            }
            if (value?.startsWith("jump_page:") == true) {
                val target = PageTarget.parse(value.removePrefix("jump_page:"))
                return if (target != null) GestureBinding(GestureAction.JUMP_TO_PAGE, target)
                else GestureBinding(GestureAction.NONE)
            }
            return GestureBinding(GestureAction.fromPreference(value))
        }
    }
}

internal fun GestureAction.systemGestureIcon(): Int? = when (this) {
    GestureAction.EXPAND_QUICK_SETTINGS -> R.drawable.ic_gesture_quick_settings
    GestureAction.RECENT_APPS -> R.drawable.ic_gesture_recents
    GestureAction.SCREEN_LOCK -> R.drawable.ic_gesture_screen_lock
    GestureAction.TOGGLE_NOTIFICATION_BAR -> R.drawable.ic_gesture_toggle_notification_bar
    GestureAction.TOGGLE_DOCK -> R.drawable.ic_gesture_toggle_dock
    GestureAction.DESKTOP_PREVIEWS -> R.drawable.ic_gesture_desktop_previews
    GestureAction.OPEN_FEED -> R.drawable.ic_gesture_feed
    else -> null
}
