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
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.WorkspaceItem
import java.util.UUID

internal data class PendingConfiguredShortcut(
    val source: AppKey,
    val pinId: Long?,
    val cell: Int?,
    val pageId: Long,
    val component: ComponentName,
    val firstInstallTime: Long,
    val generation: Long,
    val applicationUid: Int,
    val sourceDir: String,
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString("package", source.packageName)
        putString("class", source.className)
        putLong("serial", source.userSerial)
        putString("origin", if (pinId == null) "catalog" else "pin")
        if (pinId != null) {
            putLong("pinId", pinId)
            putInt("cell", requireNotNull(cell))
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
                val origin = if (bundle.containsKey("origin")) bundle.getString("origin") else "pin"
                if (origin != "pin" && origin != "catalog") return null
                if (!listOf("serial", "pageId", "firstInstallTime", "generation", "applicationUid")
                        .all { bundle.containsKey(it) }
                ) return null
                val pinId: Long?
                val cell: Int?
                if (origin == "pin") {
                    if (!bundle.containsKey("pinId") || !bundle.containsKey("cell")) return null
                    pinId = bundle.getLong("pinId")
                    cell = bundle.getInt("cell")
                    if (pinId <= 0 || cell < 0) return null
                } else {
                    if (bundle.containsKey("pinId") || bundle.containsKey("cell") || className != component.className) return null
                    pinId = null
                    cell = null
                }
                val serial = bundle.getLong("serial")
                val pageId = bundle.getLong("pageId")
                val firstInstallTime = bundle.getLong("firstInstallTime")
                val generation = bundle.getLong("generation")
                val applicationUid = bundle.getInt("applicationUid")
                val sourceDir = bundle.getString("sourceDir")?.takeIf { it.isNotBlank() } ?: return null
                if (serial < 0 || pageId <= 0 || firstInstallTime <= 0 || generation < 0 || applicationUid < 0) return null
                PendingConfiguredShortcut(AppKey(packageName, className, serial), pinId, cell, pageId, component, firstInstallTime, generation, applicationUid, sourceDir)
            } catch (_: RuntimeException) {
                null
            }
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
