package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.PathShape
import android.os.Build
import android.os.UserManager
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureBinding
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.systemGestureIcon

// Reserved non-component names. Only the local store ever contains a page generation.
internal const val LAUNCHER_ACTION_OWNER = dev.vladon.vesna.launcher.BuildConfig.APPLICATION_ID
internal const val LAUNCHER_ACTION_PREFIX = "@vesna:"
private const val JUMP = "${LAUNCHER_ACTION_PREFIX}jump_page:"
private const val SNAPSHOT_PAGE = "${LAUNCHER_ACTION_PREFIX}page:"
private const val MISSING_PAGE = "${LAUNCHER_ACTION_PREFIX}missing_page"

internal fun Context.launcherActionSerial(): Long? {
    val access = drawerProfileAccess(this)
    val serial = access.personalSerial?.takeIf { it in access.availableSerials } ?: return null
    return try {
        val users = getSystemService(UserManager::class.java) ?: return null
        when {
            Build.VERSION.SDK_INT >= 33 -> serial.takeUnless { users.isProfile }
            Build.VERSION.SDK_INT >= 30 -> serial.takeUnless { users.isManagedProfile }
            else -> serial.takeIf { users.isSystemUser }
        }
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}

// A new gesture must explicitly opt in to being a pin. App-target tokens are never decoded.
private fun String.simpleAction(): GestureAction? = when (
    val action = GestureAction.fromPreference(removePrefix(LAUNCHER_ACTION_PREFIX))
) {
    GestureAction.NONE, GestureAction.OPEN_DRAWER, GestureAction.JUMP_TO_PAGE -> null
    GestureAction.EXPAND_NOTIFICATIONS, GestureAction.OPEN_SEARCH, GestureAction.DEFAULT_PAGE,
    GestureAction.OPEN_SETTINGS, GestureAction.OPEN_ASSISTANT, GestureAction.DESKTOP_PREVIEWS,
    GestureAction.OPEN_FEED, GestureAction.EXPAND_QUICK_SETTINGS, GestureAction.RECENT_APPS,
    GestureAction.SCREEN_LOCK, GestureAction.TOGGLE_NOTIFICATION_BAR, GestureAction.TOGGLE_DOCK -> action
}

private fun AppKey.ownedAction(ownerPackage: String, personalSerial: Long): Boolean =
    className.startsWith(LAUNCHER_ACTION_PREFIX) && packageName == ownerPackage &&
        personalSerial >= 0 && userSerial == personalSerial && shortcutId == null && legacyId == null

internal fun AppKey.launcherActionBinding(ownerPackage: String, personalSerial: Long): GestureBinding? {
    if (!ownedAction(ownerPackage, personalSerial)) return null
    if (className.startsWith(JUMP)) {
        val target = PageTarget.parse(className.removePrefix(JUMP)) ?: return null
        return GestureBinding(GestureAction.JUMP_TO_PAGE, target)
    }
    return GestureBinding(className.simpleAction() ?: return null)
}

internal fun Context.launcherActionBinding(key: AppKey): GestureBinding? {
    if (!key.className.startsWith(LAUNCHER_ACTION_PREFIX)) return null
    return key.launcherActionBinding(packageName, launcherActionSerial() ?: return null)
}

internal fun Context.launcherActionPin(action: GestureAction, target: PageTarget?): LauncherApp? {
    if ((action == GestureAction.JUMP_TO_PAGE) != (target != null) || target?.isValid() == false || action == GestureAction.NONE) return null
    val serial = launcherActionSerial() ?: return null
    if (action == GestureAction.OPEN_DRAWER) return drawerShortcut().takeIf { it.key.userSerial == serial }
        ?.copy(icon = getDrawable(R.drawable.ic_drawer_shortcut))
    val name = if (target == null) LAUNCHER_ACTION_PREFIX + action.preferenceValue else JUMP + target.storageValue
    return actionApp(AppKey(packageName, name, serial), action)
}

internal fun Context.resolveLauncherAction(key: AppKey, personalSerial: Long): LauncherApp? {
    if (key.className == MISSING_PAGE && key.ownedAction(packageName, personalSerial))
        return actionApp(key, GestureAction.JUMP_TO_PAGE)
    return actionApp(key, key.launcherActionBinding(packageName, personalSerial)?.action ?: return null)
}

private fun Context.actionGlyph(action: GestureAction): Drawable {
    val resource = when (action) {
        GestureAction.EXPAND_NOTIFICATIONS -> {
            val bell = Path().apply {
                moveTo(3f, 18f)
                lineTo(5f, 15f)
                lineTo(5f, 10f)
                quadTo(5f, 4f, 10.5f, 3.5f)
                lineTo(10.5f, 2f)
                lineTo(13.5f, 2f)
                lineTo(13.5f, 3.5f)
                quadTo(19f, 4f, 19f, 10f)
                lineTo(19f, 15f)
                lineTo(21f, 18f)
                close()
                addCircle(12f, 20.5f, 1.8f, Path.Direction.CW)
            }
            return ShapeDrawable(PathShape(bell, 24f, 24f))
        }
        GestureAction.OPEN_SEARCH -> R.drawable.ic_search
        GestureAction.DEFAULT_PAGE -> R.drawable.ic_home_edit_main
        GestureAction.JUMP_TO_PAGE -> R.drawable.ic_workspace_next_page
        GestureAction.OPEN_SETTINGS -> R.drawable.ic_home_edit_settings
        GestureAction.OPEN_ASSISTANT -> R.drawable.ic_drawer_voice
        else -> requireNotNull(action.systemGestureIcon())
    }
    return requireNotNull(getDrawable(resource)).mutate()
}

private fun Context.actionApp(key: AppKey, action: GestureAction): LauncherApp {
    val label = if (key.className == MISSING_PAGE) R.string.settings_gesture_action_jump_page_unavailable else gestureActionLabel(action)
    val background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(getColor(R.color.vesna_surface))
        val size = (54 * resources.displayMetrics.density).toInt()
        setSize(size, size)
    }
    val glyph = actionGlyph(action)
    glyph.setTint(getColor(R.color.workspace_page_primary))
    val icon = LayerDrawable(arrayOf(background, InsetDrawable(glyph, 0.19f)))
    return LauncherApp(key, getString(label), icon, isSavedActivity = true)
}

internal fun String.exportLauncherAction(position: (PageTarget) -> Int?): String {
    if (!startsWith(JUMP)) return this
    val target = PageTarget.parse(removePrefix(JUMP)) ?: return this
    return position(target)?.let { SNAPSHOT_PAGE + it } ?: MISSING_PAGE
}

internal fun String.validLauncherActionSnapshot(pages: IntRange): Boolean {
    if (startsWith(SNAPSHOT_PAGE)) {
        val index = removePrefix(SNAPSHOT_PAGE).toIntOrNull() ?: return false
        return index in pages && this == SNAPSHOT_PAGE + index
    }
    return this == MISSING_PAGE || (startsWith(LAUNCHER_ACTION_PREFIX) && simpleAction() != null)
}

/** Called only after snapshot validation, with the freshly generated page identities. */
internal fun String.restoreLauncherAction(targets: List<PageTarget>): String =
    if (startsWith(SNAPSHOT_PAGE)) JUMP + targets[removePrefix(SNAPSHOT_PAGE).toInt()].storageValue else this
