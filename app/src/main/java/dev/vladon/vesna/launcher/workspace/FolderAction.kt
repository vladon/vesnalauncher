package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.PageTarget
import org.json.JSONObject

/** A folder gesture can run a Home action, activity, or published shortcut in its own profile. */
sealed interface FolderAction {
    data object None : FolderAction
    data object FirstItem : FolderAction
    data class Global(val action: GestureAction) : FolderAction
    data class JumpToPage(val target: PageTarget) : FolderAction
    data class SnapshotPage(val position: Int) : FolderAction
    data class App(val key: AppKey) : FolderAction
}

internal fun FolderAction.isValidFolderAction(): Boolean = when (this) {
    FolderAction.None -> true
    FolderAction.FirstItem -> true
    is FolderAction.Global -> action != GestureAction.NONE && action != GestureAction.JUMP_TO_PAGE
    is FolderAction.JumpToPage -> PageTarget.parse("${target.generation}:${target.pageId}") == target
    is FolderAction.SnapshotPage -> position >= 0
    is FolderAction.App -> key.packageName.isNotBlank() && (key.shortcutId != null || key.className.isNotBlank()) &&
        key.userSerial >= 0 && (key.shortcutId == null || key.shortcutId.isNotBlank()) && key.legacyId == null
}

internal fun FolderAction.personalBackupAction(): FolderAction =
    if (this is FolderAction.App && key.userSerial != 0L) FolderAction.None else this

internal fun folderShortcutKeys(vararg actions: FolderAction): Set<AppKey> = actions.mapNotNullTo(linkedSetOf()) { (it as? FolderAction.App)?.key?.takeIf { key -> key.shortcutId != null } }

internal fun FolderAction.toFolderActionJson(includeNone: Boolean = false): JSONObject? = when (this) {
    FolderAction.None -> if (includeNone) JSONObject().put("kind", "none") else null
    FolderAction.FirstItem -> JSONObject().put("kind", "first")
    is FolderAction.Global -> JSONObject().put("kind", "global").put("action", action.preferenceValue)
    is FolderAction.JumpToPage -> JSONObject().put("kind", "jump").put("target", "${target.generation}:${target.pageId}")
    is FolderAction.SnapshotPage -> JSONObject().put("kind", "jump_position").put("page", position)
    is FolderAction.App -> JSONObject().put("kind", if (key.shortcutId == null) "app" else "shortcut").put("package", key.packageName).put("class", key.className).put("user", key.userSerial).apply { key.shortcutId?.let { put("id", it) } }
}

internal fun folderActionFromJson(json: JSONObject): FolderAction? {
    val action = when (json.opt("kind")) {
        "none" -> {
            if (json.length() != 1) return null
            FolderAction.None
        }
        "first" -> {
            if (json.length() != 1) return null
            FolderAction.FirstItem
        }
        "global" -> {
            if (json.length() != 2) return null
            val name = json.opt("action") as? String ?: return null
            val value = GestureAction.entries.firstOrNull { it.preferenceValue == name } ?: return null
            FolderAction.Global(value)
        }
        "jump" -> {
            if (json.length() != 2) return null
            val target = json.opt("target") as? String ?: return null
            FolderAction.JumpToPage(PageTarget.parse(target) ?: return null)
        }
        "jump_position" -> {
            if (json.length() != 2) return null
            val position = when (val value = json.opt("page")) {
                is Int -> value
                is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt() else return null
                else -> return null
            }
            FolderAction.SnapshotPage(position)
        }
        "app", "shortcut" -> {
            val isShortcut = json.opt("kind") == "shortcut"
            if (json.length() != if (isShortcut) 5 else 4) return null
            val pkg = json.opt("package") as? String ?: return null
            val cls = json.opt("class") as? String ?: return null
            val serial = when (val value = json.opt("user")) {
                is Int -> value.toLong()
                is Long -> value
                else -> return null
            }
            val id = if (isShortcut) json.opt("id") as? String ?: return null else null
            FolderAction.App(AppKey(pkg, cls, serial, shortcutId = id))
        }
        else -> return null
    }
    return action.takeIf { it.isValidFolderAction() }
}

internal fun FolderAction.toFolderActionStorage(includeNone: Boolean = false): String? =
    toFolderActionJson(includeNone)?.toString()

internal fun folderActionFromStorage(value: String?, default: FolderAction = FolderAction.None): FolderAction = if (value == null) {
    default
} else {
    try {
        folderActionFromJson(JSONObject(value))?.takeUnless { it is FolderAction.SnapshotPage } ?: FolderAction.None
    } catch (_: org.json.JSONException) {
        FolderAction.None
    }
}
