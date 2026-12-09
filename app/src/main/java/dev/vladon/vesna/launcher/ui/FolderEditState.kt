package dev.vladon.vesna.launcher.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.UnresolvedGestureState
import dev.vladon.vesna.launcher.workspace.folderActionFromStorage
import dev.vladon.vesna.launcher.workspace.toFolderActionStorage

internal class FolderEditState(val expected: Folder, val restoreFocus: Boolean, val generation: Long) {
    var expectedGestures: UnresolvedGestureState? = null
    var gestureFingerprint: String? = null
    var gestureRestorePending = false
    var upUnavailable by mutableStateOf(false)
    var downUnavailable by mutableStateOf(false)
    var tapUnavailable by mutableStateOf(false)
    var clearUnresolvedUp by mutableStateOf(false)
    var clearUnresolvedDown by mutableStateOf(false)
    var clearUnresolvedTap by mutableStateOf(false)
    var showTitleError by mutableStateOf(false)

    fun captureGestures(state: UnresolvedGestureState) {
        expectedGestures = state
        gestureFingerprint = state.fingerprint
        upUnavailable = state.up
        downUnavailable = state.down
        tapUnavailable = state.tap
    }

    fun selectGesture(direction: Int, action: FolderAction) {
        when (direction) {
            0 -> {
                up = action
                upUnavailable = false
                clearUnresolvedUp = action == FolderAction.None && expectedGestures?.up == true
            }
            1 -> {
                down = action
                downUnavailable = false
                clearUnresolvedDown = action == FolderAction.None && expectedGestures?.down == true
            }
            2 -> {
                tap = action
                tapUnavailable = false
                clearUnresolvedTap = action == FolderAction.None && expectedGestures?.tap == true
            }
        }
    }

    var title by mutableStateOf(expected.title)
    var swipeToOpen by mutableStateOf(expected.swipeToOpen)
    var up by mutableStateOf(expected.swipeUpAction)
    var down by mutableStateOf(expected.swipeDownAction)
    var tap by mutableStateOf(expected.tapAction)
    var picker by mutableStateOf<Int?>(null)
    var pagePicker by mutableStateOf(false)
    var query by mutableStateOf("")
    var pickerShowApps by mutableStateOf(false)
    var pickerShowShortcuts by mutableStateOf(false)
    var keyboardRequested by mutableStateOf(false)

    fun toBundle(): Bundle = Bundle().apply {
        putLong("id", expected.id)
        putString("title", expected.title)
        putInt("cell", expected.cellIndex)
        expected.pageId?.let { putLong("page", it) }
        putString("container", expected.container.name)
        expected.exactX?.let { putFloat("x", it) }
        expected.exactY?.let { putFloat("y", it) }
        putBoolean("open", expected.swipeToOpen)
        putString("up", expected.swipeUpAction.toFolderActionStorage())
        putString("down", expected.swipeDownAction.toFolderActionStorage())
        putString("tap", expected.tapAction.toFolderActionStorage(includeNone = true))
        putBoolean("focus", restoreFocus)
        putString("draftTitle", title)
        putBoolean("draftOpen", swipeToOpen)
        putString("draftUp", up.toFolderActionStorage())
        putString("draftDown", down.toFolderActionStorage())
        putString("draftTap", tap.toFolderActionStorage(includeNone = true))
        picker?.let { putInt("picker", it) }
        putBoolean("pagePicker", pagePicker)
        putString("query", query)
        putBoolean("pickerShowApps", pickerShowApps)
        putBoolean("pickerShowShortcuts", pickerShowShortcuts)
        putBoolean("keyboardRequested", keyboardRequested)
        putString("gestureFingerprint", gestureFingerprint)
        putBoolean("upUnavailable", upUnavailable)
        putBoolean("downUnavailable", downUnavailable)
        putBoolean("tapUnavailable", tapUnavailable)
        putBoolean("clearUnresolvedUp", clearUnresolvedUp)
        putBoolean("clearUnresolvedDown", clearUnresolvedDown)
        putBoolean("clearUnresolvedTap", clearUnresolvedTap)
        putBoolean("showTitleError", showTitleError)
    }

    companion object {
        fun fromBundle(bundle: Bundle, generation: Long): FolderEditState? {
            val container = when (bundle.getString("container")) {
                Container.WORKSPACE.name -> Container.WORKSPACE
                Container.DOCK.name -> Container.DOCK
                else -> return null
            }
            val page = if (bundle.containsKey("page")) bundle.getLong("page") else null
            if ((container == Container.WORKSPACE) != (page != null)) return null
            val folder = Folder(
                id = bundle.getLong("id"), title = bundle.getString("title") ?: return null,
                cellIndex = bundle.getInt("cell"), pageId = page, container = container,
                exactX = if (bundle.containsKey("x")) bundle.getFloat("x") else null,
                exactY = if (bundle.containsKey("y")) bundle.getFloat("y") else null,
                swipeToOpen = bundle.getBoolean("open"),
                swipeUpAction = folderActionFromStorage(bundle.getString("up")),
                swipeDownAction = folderActionFromStorage(bundle.getString("down")),
                tapAction = folderActionFromStorage(bundle.getString("tap"), FolderAction.FirstItem),
            )
            return FolderEditState(folder, bundle.getBoolean("focus"), generation).apply {
                title = bundle.getString("draftTitle") ?: folder.title
                swipeToOpen = bundle.getBoolean("draftOpen", folder.swipeToOpen)
                up = folderActionFromStorage(bundle.getString("draftUp"))
                down = folderActionFromStorage(bundle.getString("draftDown"))
                tap = folderActionFromStorage(bundle.getString("draftTap"), FolderAction.FirstItem)
                picker = if (bundle.containsKey("picker")) bundle.getInt("picker").takeIf { it in 0..2 } else null
                pagePicker = picker != null && bundle.getBoolean("pagePicker")
                query = bundle.getString("query").orEmpty()
                pickerShowApps = bundle.getBoolean("pickerShowApps", query.isNotEmpty())
                pickerShowShortcuts = bundle.getBoolean("pickerShowShortcuts")
                keyboardRequested = bundle.getBoolean("keyboardRequested")
                gestureFingerprint = bundle.getString("gestureFingerprint")
                upUnavailable = bundle.getBoolean("upUnavailable")
                downUnavailable = bundle.getBoolean("downUnavailable")
                tapUnavailable = bundle.getBoolean("tapUnavailable")
                clearUnresolvedUp = bundle.getBoolean("clearUnresolvedUp")
                clearUnresolvedDown = bundle.getBoolean("clearUnresolvedDown")
                clearUnresolvedTap = bundle.getBoolean("clearUnresolvedTap")
                showTitleError = bundle.getBoolean("showTitleError")
            }
        }
    }
}
