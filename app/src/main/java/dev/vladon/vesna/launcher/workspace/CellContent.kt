package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WidgetEntity

/** What a workspace grid cell renders: a single app, a folder, or a widget. */
sealed interface CellContent {
    data class App(val app: LauncherApp, val exactX: Float? = null, val exactY: Float? = null, val pinId: Long? = null, val swipeTarget: AppKey? = null, val swipeDownTarget: AppKey? = null) : CellContent

    data class FolderCell(val folder: Folder, val memberCount: Int) : CellContent

    /** A committed widget placement; [WidgetEntity.cellIndex] is the anchor cell. */
    data class WidgetCell(val widget: WidgetEntity) : CellContent
}
