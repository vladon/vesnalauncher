package dev.vladon.vesna.launcher.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.view.View
import android.widget.Toast
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.DrawerOpening
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// The activity alias has no launcher filter. It resolves only as a saved pin.
internal const val DRAWER_SHORTCUT = "dev.vladon.vesna.launcher.ui.OpenDrawer"

internal fun Context.drawerShortcut(): LauncherApp {
    val serial = getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    return LauncherApp(AppKey(packageName, DRAWER_SHORTCUT, serial), getString(R.string.drawer_title), isSavedActivity = true)
}

private fun Context.returnToHome() {
    startActivity(Intent(this, HomeActivity::class.java).setAction(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun Context.canPlaceShortcut(): Boolean {
    if (!WorkspacePreferences(this).layoutLocked) return true
    Toast.makeText(this, R.string.workspace_layout_locked, Toast.LENGTH_SHORT).show()
    return false
}

/** Only the live Settings gesture can authorize a drop, never an incoming Home intent. */
internal class DrawerShortcutDrag(val epoch: Long) {
    val nonce = UUID.randomUUID().toString()
    var started = false
    companion object {
        const val MIME = "application/vnd.vesna.drawer-shortcut"
        var active: DrawerShortcutDrag? = null
    }
}

internal fun startDrawerShortcutDrag(view: View): Boolean {
    val context = view.context
    if (!context.canPlaceShortcut()) return false
    val drag = DrawerShortcutDrag(VesnaApplication.graph(context).controller.workspacePageEpoch)
    val clip = ClipData(ClipDescription(context.getString(R.string.drawer_title), arrayOf(DrawerShortcutDrag.MIME)), ClipData.Item(drag.nonce))
    val flags = if (Build.VERSION.SDK_INT >= 35) View.DRAG_FLAG_GLOBAL_SAME_APPLICATION else View.DRAG_FLAG_GLOBAL
    DrawerShortcutDrag.active = drag
    if (!view.startDragAndDrop(clip, View.DragShadowBuilder(view), null, flags)) {
        DrawerShortcutDrag.active = null
        Toast.makeText(context, R.string.toast_shortcut_unavailable, Toast.LENGTH_SHORT).show()
        return false
    }
    context.returnToHome()
    return true
}

/** Keyboard and accessibility activation use the same first-free-cell placement as Add to Home. */
internal fun addDrawerShortcut(context: Context) {
    val app = context.applicationContext
    if (!app.canPlaceShortcut()) return
    val graph = VesnaApplication.graph(app)
    val epoch = graph.controller.workspacePageEpoch
    graph.applicationScope.launch(Dispatchers.Main.immediate) {
        val placed = graph.controller.commitWorkspaceGesture(epoch) {
            val page = graph.workspaceRepository.savedActivePageId()
            graph.workspaceRepository.addToWorkspace(app.drawerShortcut(), page)
        }
        if (placed) {
            WorkspacePreferences(app).drawerOpening = DrawerOpening.ICON
            app.returnToHome()
        } else if (app.canPlaceShortcut()) {
            Toast.makeText(app, R.string.toast_workspace_full, Toast.LENGTH_SHORT).show()
        }
    }
}
