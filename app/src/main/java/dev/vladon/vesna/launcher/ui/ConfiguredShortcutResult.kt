package dev.vladon.vesna.launcher.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.UserManager
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.platform.LegacyShortcut
import dev.vladon.vesna.launcher.platform.readLegacyShortcut
import dev.vladon.vesna.launcher.workspace.ConfiguredShortcutAnchor
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.WorkspaceItem
import java.util.UUID

internal data class PendingConfiguredShortcut(
    val source: AppKey,
    val anchor: ConfiguredShortcutAnchor?,
    val pageId: Long,
    val component: ComponentName,
    val firstInstallTime: Long,
    val generation: Long,
    val applicationUid: Int,
    val sourceDir: String,
    val fromDrawer: Boolean = false,
    val direct: Boolean = false,
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString("package", source.packageName)
        putString("class", source.className)
        putLong("serial", source.userSerial)
        putInt("version", 2)
        putBoolean("direct", direct)
        putString("origin", when {
            fromDrawer -> "drawer"
            anchor == null -> "catalog"
            anchor.folderId != null -> "folder"
            else -> "pin"
        })
        anchor?.let { pin ->
            putLong("pinId", pin.pinId)
            putInt("cell", pin.cell)
            putString("container", pin.container.name)
            pin.folderId?.let { putLong("folderId", it) }
            pin.exactX?.let { putFloat("exactX", it) }
            pin.exactY?.let { putFloat("exactY", it) }
        }
        putLong("pageId", pageId)
        putString("component", component.flattenToString())
        putLong("firstInstallTime", firstInstallTime)
        putLong("generation", generation)
        putInt("applicationUid", applicationUid)
        putString("sourceDir", sourceDir)
    }

    companion object {
        fun fromBundle(bundle: Bundle): PendingConfiguredShortcut? {
            return try {
                val packageName = bundle.getString("package")?.takeIf { it.isNotBlank() } ?: return null
                val className = bundle.getString("class")?.takeIf { it.isNotBlank() } ?: return null
                val component = bundle.getString("component")?.let { ComponentName.unflattenFromString(it) }
                    ?: return null
                if (component.packageName != packageName || component.className.isBlank()) return null
                // Older requests could only come from a workspace pin or the catalog.
                val legacy = !bundle.containsKey("version")
                if (!legacy && bundle.getInt("version") != 2) return null
                if (legacy && (bundle.containsKey("direct") || bundle.containsKey("container"))) return null
                @Suppress("DEPRECATION")
                val direct = if (legacy) false else bundle["direct"] as? Boolean ?: return null
                val origin = if (legacy && !bundle.containsKey("origin")) "pin" else bundle.getString("origin")
                if (legacy && origin != "pin" && origin != "catalog") return null
                val anchor = when (origin) {
                    "pin", "folder" -> readAnchor(bundle, legacy, origin == "folder") ?: return null
                    "drawer", "catalog" -> {
                        if (origin == "catalog" && className != component.className) return null
                        if (bundle.containsKey("pinId") || bundle.containsKey("cell") || bundle.containsKey("container") ||
                            bundle.containsKey("folderId") || bundle.containsKey("exactX") || bundle.containsKey("exactY")
                        ) return null
                        null
                    }
                    else -> return null
                }
                val serial = bundle.getLong("serial", -1)
                val pageId = bundle.getLong("pageId")
                val firstInstallTime = bundle.getLong("firstInstallTime")
                val generation = bundle.getLong("generation", -1)
                val applicationUid = bundle.getInt("applicationUid", -1)
                val sourceDir = bundle.getString("sourceDir")?.takeIf { it.isNotBlank() } ?: return null
                if (serial < 0 || pageId <= 0 || firstInstallTime <= 0 || generation < 0 || applicationUid < 0) return null
                PendingConfiguredShortcut(
                    AppKey(packageName, className, serial), anchor, pageId, component, firstInstallTime,
                    generation, applicationUid, sourceDir, fromDrawer = origin == "drawer", direct = direct,
                )
            } catch (_: RuntimeException) {
                null
            }
        }

        private fun readAnchor(bundle: Bundle, legacy: Boolean, folder: Boolean): ConfiguredShortcutAnchor? {
            val pinId = bundle.getLong("pinId")
            val cell = bundle.getInt("cell", -1)
            val container = if (legacy) Container.WORKSPACE else when (bundle.getString("container")) {
                Container.WORKSPACE.name -> Container.WORKSPACE
                Container.DOCK.name -> Container.DOCK
                else -> return null
            }
            val limit = when (container) {
                Container.WORKSPACE -> GridCanvas.MAX_COLUMNS * GridCanvas.MAX_ROWS
                Container.DOCK -> DockPages.MAX_CAPACITY * DockPages.MAX_PAGES
            }
            if (pinId <= 0 || cell !in 0 until limit || folder != bundle.containsKey("folderId")) return null
            val folderId = if (folder) bundle.getLong("folderId") else null
            if (folderId != null && folderId <= 0) return null
            if (!bundle.containsKey("exactX") && !bundle.containsKey("exactY")) {
                return ConfiguredShortcutAnchor(pinId, cell, container, folderId)
            }
            if (!folder || container != Container.WORKSPACE) return null
            val x = bundle.getFloat("exactX", Float.NaN)
            val y = bundle.getFloat("exactY", Float.NaN)
            if (x !in 0f..(GridCanvas.MAX_COLUMNS - 1f) || y !in 0f..(GridCanvas.MAX_ROWS - 1f)) return null
            return ConfiguredShortcutAnchor(pinId, cell, container, folderId, x, y)
        }
    }
}

internal data class ConfiguredShortcutResult(
    val item: WorkspaceItem,
    val request: LauncherApps.PinItemRequest? = null,
    val legacy: LegacyShortcut? = null,
)

/** Decode without accepting: only a later committed placement may consume the request. */
internal fun configuredShortcutResult(
    context: Context,
    source: AppKey,
    data: Intent,
    onUnsupportedCrossProfileLegacy: () -> Unit = {},
): ConfiguredShortcutResult? {
    val launcher = context.getSystemService(LauncherApps::class.java) ?: return null
    val users = context.getSystemService(UserManager::class.java) ?: return null
    return try {
        val request = launcher.getPinItemRequest(data)
        if (request != null) {
            if (request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT || !request.isValid) return null
            val info = request.shortcutInfo ?: return null
            val label = info.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: return null
            if (!info.isEnabled || info.id.isBlank() || info.`package` != source.packageName ||
                users.getSerialNumberForUser(info.userHandle) != source.userSerial
            ) return null
            ConfiguredShortcutResult(
                WorkspaceItem(0, source.copy(shortcutId = info.id), Container.WORKSPACE, 0, shortcutLabel = label),
                request = request,
            )
        } else {
            if (source.userSerial != users.getSerialNumberForUser(android.os.Process.myUserHandle())) {
                if (data.hasExtra(Intent.EXTRA_SHORTCUT_INTENT)) onUnsupportedCrossProfileLegacy()
                return null
            }
            val legacy = readLegacyShortcut(context, data, source.packageName, source.userSerial) ?: return null
            ConfiguredShortcutResult(
                WorkspaceItem(0, source.copy(legacyId = UUID.randomUUID().toString()), Container.WORKSPACE, 0),
                legacy = legacy,
            )
        }
    } catch (_: RuntimeException) {
        null // The result is supplied by the selected external activity.
    }
}
