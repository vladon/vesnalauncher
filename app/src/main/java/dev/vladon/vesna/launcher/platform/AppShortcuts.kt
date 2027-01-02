package dev.vladon.vesna.launcher.platform

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.pm.ShortcutInfo
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp

internal fun isVerifiedNewPin(previousIds: Set<String>, requestedId: String, actualIds: Set<String>?): Boolean =
    requestedId !in previousIds && actualIds != null && actualIds.size == previousIds.size + 1 &&
        requestedId in actualIds && actualIds.containsAll(previousIds)

internal data class ShortcutPublisher(val packageName: String, val userSerial: Long) {
    constructor(key: AppKey) : this(key.packageName, key.userSerial)
}

/** Public Android shortcut-host APIs, scoped to the publisher and Android profile. */
internal class AppShortcuts(private val context: Context, private val platform: PinnedShortcutPlatform = AndroidPinnedShortcutPlatform(context)) {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val pinRecovery = ShortcutPinRecovery(context)
    private val retainedPins = ShortcutRetainedPins(context)
    private val ownedPins = ShortcutRetainedPins(context, "owned-shortcut-pins.json")

    fun retainUnmanagedPins(publisher: ShortcutPublisher, ids: Set<String>): Boolean = retainedPins.retain(publisher, ids)
    fun forgetRetainedPins(publisher: ShortcutPublisher): Boolean = retainedPins.forget(publisher) && ownedPins.forget(publisher)

    fun preparePinOwnership(publisher: ShortcutPublisher, previous: Set<String>): Boolean {
        val entry = ownedPins.entry(publisher) ?: return false
        if (entry.first) return true
        // Pins predating ownership tracking cannot safely be attributed to this layout.
        return retainedPins.retain(publisher, previous) && ownedPins.replace(publisher, emptySet())
    }

    fun retainOwnedPins(publisher: ShortcutPublisher, ids: Set<String>): Boolean = ownedPins.retain(publisher, ids)

    fun hasPinRecovery(): Boolean = pinRecovery.exists()
    fun pendingPinRecovery(): PendingShortcutPinRecovery? = pinRecovery.read()
    fun writePinRecovery(pending: PendingShortcutPinRecovery): Boolean = pinRecovery.write(pending)
    fun clearPinRecovery(): Boolean = pinRecovery.clear()

    fun canQuery(): Boolean = available { platform.canQuery() } == true

    fun published(app: LauncherApp): List<LauncherApp> = queryActions(app, PUBLISHED)

    fun folderProfileAvailable(userSerial: Long): Boolean = available { platform.folderProfileAvailable(userSerial) } == true

    fun selectable(publishedOnly: Boolean = false): List<Pair<LauncherApp, LauncherApp>> = available {
        val service = launcher ?: return@available emptyList()
        val user = android.os.Process.myUserHandle()
        val serial = users.getSerialNumberForUser(user)
        if (serial < 0 || !folderProfileAvailable(serial) || !service.hasShortcutHostPermission()) return@available emptyList()
        val query = ShortcutQuery().setQueryFlags(PUBLISHED or ShortcutQuery.FLAG_MATCH_PINNED)
        val shortcuts = service.getShortcuts(query, user).orEmpty()
        if (!folderProfileAvailable(serial) || !service.hasShortcutHostPermission()) return@available emptyList()
        val publishers = mutableMapOf<String, LauncherApp?>()
        val result = shortcuts.asSequence()
            .filter { it.userHandle == user && it.isEnabled && it.id.isNotBlank() && !it.shortLabel.isNullOrBlank() &&
                (!publishedOnly || it.isDynamic || it.isDeclaredInManifest) }
            .mapNotNull { info ->
                val key = AppKey(info.`package`, info.activity?.className.orEmpty(), serial, shortcutId = info.id)
                val publisher = publishers.getOrPut(info.`package`) { available { publisherApp(key, user) } } ?: return@mapNotNull null
                val shortcut = available { descriptor(info, key, user, publisher) } ?: return@mapNotNull null
                publisher to shortcut
            }
            .sortedWith(compareBy<Pair<LauncherApp, LauncherApp>> { it.first.label }.thenBy { it.second.label })
            .toList()
        if (folderProfileAvailable(serial) && service.hasShortcutHostPermission()) result else emptyList()
    }.orEmpty()

    private fun queryActions(app: LauncherApp, flags: Int): List<LauncherApp> = available {
        val service = launcher ?: return@available emptyList()
        val key = app.key
        if (key.shortcutId != null || key.legacyId != null || !service.hasShortcutHostPermission()) return@available emptyList()
        val user = users.getUserForSerialNumber(key.userSerial) ?: return@available emptyList()
        if (!platform.profileAvailable(key.userSerial)) return@available emptyList()
        val query = ShortcutQuery()
            .setPackage(key.packageName)
            .setActivity(ComponentName(key.packageName, key.className))
            .setQueryFlags(flags)
        val result = service.getShortcuts(query, user).orEmpty().asSequence()
            .filter { it.`package` == key.packageName && it.userHandle == user && it.isEnabled &&
                it.id.isNotBlank() && !it.shortLabel.isNullOrBlank() }
            .sortedWith(compareBy<ShortcutInfo> { it.rank }.thenBy { it.id })
            .map { descriptor(it, key.copy(shortcutId = it.id), user, app) }
            .toList()
        if (platform.profileAvailable(key.userSerial) && service.hasShortcutHostPermission()) result else emptyList()
    }.orEmpty()

    /** A removed or disabled action remains reserved in Room, not in the visible grid. */
    fun resolvePinned(
        savedLabels: Map<AppKey, String?>,
        apps: Map<AppKey, LauncherApp>,
    ): Map<AppKey, LauncherApp> = buildMap {
        val host = canQuery()
        for ((publisher, entries) in savedLabels.entries.groupBy { ShortcutPublisher(it.key) }) {
            if (available { platform.profileAvailable(publisher.userSerial) } != true) continue
            val current = if (host) available {
                platform.query(
                    publisher,
                    entries.mapNotNull { it.key.shortcutId }.distinct(),
                    ShortcutQuery.FLAG_MATCH_PINNED,
                )?.filter { it.pinned && it.enabled }?.associateBy { it.id }
            } ?: continue else emptyMap()
            for ((key, label) in entries) {
                val parent = apps[key.copy(shortcutId = null)]
                    ?: apps.values.firstOrNull { it.key.packageName == key.packageName && it.key.userSerial == key.userSerial }
                    ?: available {
                        users.getUserForSerialNumber(key.userSerial)?.let { publisherApp(key, it) }
                    }
                    ?: continue
                val shortcut = current[key.shortcutId]
                if (shortcut != null) {
                    available { platform.descriptor(shortcut, key, parent) }?.let { put(key, it) }
                } else if (!host && label != null) {
                    // A cached publisher label preserves the existing role-loss fallback.
                    available { platform.cached(key, label, parent) }?.let { put(key, it) }
                }
            }
        }
    }

    fun launch(key: AppKey, options: android.os.Bundle? = null): Boolean = available {
        platform.profileAvailable(key.userSerial) && platform.launch(key, options)
    } == true

    fun launchFolderShortcut(key: AppKey, options: android.os.Bundle? = null): Boolean = available {
        val id = key.shortcutId ?: return@available false
        platform.canQuery() && platform.profileAvailable(key.userSerial) && platform.folderProfileAvailable(key.userSerial) &&
            platform.query(ShortcutPublisher(key), listOf(id), ShortcutQuery.FLAG_MATCH_PINNED)
                ?.any { it.id == id && it.pinned && it.enabled } == true &&
            platform.canQuery() && platform.folderProfileAvailable(key.userSerial) && platform.launch(key, options)
    } == true

    fun isGestureShortcutSelectable(key: AppKey): Boolean = available {
        val id = key.shortcutId ?: return@available false
        platform.canQuery() && platform.folderProfileAvailable(key.userSerial) &&
            platform.query(ShortcutPublisher(key), listOf(id), PUBLISHED)
                ?.any { it.id == id && it.enabled && (it.dynamic || it.manifest) } == true &&
            platform.canQuery() && platform.folderProfileAvailable(key.userSerial)
    } == true

    /** pinShortcuts replaces the whole publisher list. Check a newly selected action before and after. */
    fun replacePins(publisher: ShortcutPublisher, ids: Set<String>, newId: String? = null): Boolean = available {
        if (pinRecovery.exists() || !platform.canQuery() || !platform.profileAvailable(publisher.userSerial)) return@available false
        val shortcuts = platform.query(publisher, null, PUBLISHED or ShortcutQuery.FLAG_MATCH_PINNED) ?: return@available false
        val unmanaged = retainedPins.ids(publisher) ?: return@available false
        if (newId != null && shortcuts.none { it.id == newId && it.enabled && (it.pinned || it.dynamic || it.manifest) }) {
            return@available false
        }
        val previous = shortcuts.filter { it.pinned }.mapTo(linkedSetOf()) { it.id }
        if (!preparePinOwnership(publisher, previous)) return@available false
        val owned = ownedPins.ids(publisher) ?: return@available false
        val protected = (previous - owned) + unmanaged
        val desired = shortcuts.filter {
            (it.id in ids || it.id in protected) && (it.pinned || it.dynamic || it.manifest) && (it.enabled || it.pinned)
        }.mapTo(linkedSetOf()) { it.id }
        val persistedOwned = owned + (desired - previous)
        if (!ownedPins.replace(publisher, persistedOwned)) return@available false
        if (!verifyOrRollback(
                check = {
                    if (previous != desired) {
                        platform.pin(publisher, desired.toList())
                        val observed = platform.query(publisher, null, ShortcutQuery.FLAG_MATCH_PINNED)
                            ?.mapTo(linkedSetOf()) { it.id }
                        if (observed != desired) return@verifyOrRollback false
                    }
                    newId == null || platform.query(
                        publisher, listOf(newId), ShortcutQuery.FLAG_MATCH_PINNED,
                    ).orEmpty().any { it.id == newId && it.enabled && it.pinned }
                },
                rollback = {
                    if (previous != desired) {
                        platform.pin(publisher, previous.toList())
                        val observed = platform.query(publisher, null, ShortcutQuery.FLAG_MATCH_PINNED)
                            ?.filter { it.pinned }?.mapTo(linkedSetOf()) { it.id }
                        if (observed == previous) ownedPins.replace(publisher, owned)
                    }
                },
            )
        ) return@available false
        ownedPins.replace(publisher, persistedOwned intersect desired)
    } == true

    fun pinnedIds(publisher: ShortcutPublisher): Set<String>? = available {
        if (!platform.canQuery() || !platform.profileAvailable(publisher.userSerial)) return@available null
        platform.query(publisher, null, ShortcutQuery.FLAG_MATCH_PINNED)
            ?.filter { it.pinned }?.mapTo(linkedSetOf()) { it.id }
    }

    fun confirmedConfiguredLabel(publisher: ShortcutPublisher, id: String, previousIds: Set<String>): String? = available {
        val service = launcher ?: return@available null
        if (!service.hasShortcutHostPermission()) return@available null
        if (!platform.profileAvailable(publisher.userSerial)) return@available null
        val user = users.getUserForSerialNumber(publisher.userSerial) ?: return@available null
        if (!isVerifiedNewPin(previousIds, id, pinnedIds(publisher))) return@available null
        val query = ShortcutQuery().setPackage(publisher.packageName)
            .setShortcutIds(listOf(id))
            .setQueryFlags(ShortcutQuery.FLAG_MATCH_PINNED)
        service.getShortcuts(query, user).orEmpty()
            .firstOrNull { it.`package` == publisher.packageName && it.id == id && it.userHandle == user && it.isEnabled && it.isPinned }
            ?.shortLabel?.toString()?.takeUnless(String::isBlank)
    }

    fun restorePins(publisher: ShortcutPublisher, ids: Set<String>): Boolean = available {
        val service = launcher ?: return@available false
        if (!service.hasShortcutHostPermission()) return@available false
        if (!platform.profileAvailable(publisher.userSerial)) return@available false
        val user = users.getUserForSerialNumber(publisher.userSerial) ?: return@available false
        service.pinShortcuts(publisher.packageName, ids.toList(), user)
        val query = ShortcutQuery().setPackage(publisher.packageName)
            .setQueryFlags(ShortcutQuery.FLAG_MATCH_PINNED)
        val observed = service.getShortcuts(query, user)?.mapTo(linkedSetOf()) { it.id }
        observed != null && observed == ids
    } == true

    /** Only this launcher's pins are returned. Called at startup or when the Home role returns. */
    fun pinnedPublishers(): Set<ShortcutPublisher> =
        if (canQuery()) available { platform.pinnedPublishers() }.orEmpty() else emptySet()

    internal fun publisherApp(key: AppKey): LauncherApp? = available {
        if (!platform.profileAvailable(key.userSerial)) return@available null
        val user = users.getUserForSerialNumber(key.userSerial) ?: return@available null
        if (users.getSerialNumberForUser(user) != key.userSerial) return@available null
        val publisher = publisherApp(key, user) ?: return@available null
        if (!platform.profileAvailable(key.userSerial)) return@available null
        publisher
    }

    private fun publisherApp(key: AppKey, user: UserHandle): LauncherApp? {
        val service = launcher ?: return null
        val application = try {
            service.getApplicationInfo(key.packageName, 0, user)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        } ?: return null
        val packageManager = context.packageManager
        val label = try {
            application.loadLabel(packageManager).toString().ifEmpty { key.packageName }
        } catch (_: Resources.NotFoundException) {
            key.packageName
        }
        val icon = try {
            packageManager.getUserBadgedIcon(application.loadIcon(packageManager), user)
        } catch (_: Resources.NotFoundException) {
            null
        }
        return LauncherApp(key.copy(shortcutId = null, legacyId = null), label, icon, badgedLabel(label, user))
            .let { if (Build.VERSION.SDK_INT < 35 && user != Process.myUserHandle()) it.inOtherProfile(context) else it }
    }

    private fun descriptor(info: ShortcutInfo, key: AppKey, user: UserHandle, parent: LauncherApp): LauncherApp {
        val label = info.shortLabel?.toString()?.takeUnless(String::isBlank) ?: parent.publisherLabel
        val icon = try {
            launcher?.getShortcutBadgedIconDrawable(info, context.resources.displayMetrics.densityDpi)
        } catch (_: Resources.NotFoundException) {
            null
        } ?: parent.icon
        return LauncherApp(key, label, icon, badgedLabel(label, user))
            .let { if (Build.VERSION.SDK_INT < 35 && user != Process.myUserHandle()) it.inOtherProfile(context) else it }
    }

    private fun badgedLabel(label: String, user: UserHandle): String? =
        context.packageManager.getUserBadgedLabel(label, user).toString().takeUnless { it == label }

    private inline fun <T> available(block: () -> T): T? = try {
        block()
    } catch (_: SecurityException) {
        null // No longer Home or the profile is not accessible.
    } catch (_: IllegalStateException) {
        null // The user or work profile is locked.
    } catch (_: IllegalArgumentException) {
        null // The publisher ceased to be eligible while we were acting.
    } catch (_: ActivityNotFoundException) {
        null // The publisher removed or disabled the shortcut.
    } catch (_: Resources.NotFoundException) {
        null // The publisher's resources are no longer available.
    }

    private companion object {
        const val PUBLISHED = ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_MANIFEST
    }
}

internal inline fun verifyOrRollback(check: () -> Boolean, rollback: () -> Unit): Boolean {
    var verified = false
    try {
        verified = check()
        return verified
    } finally {
        if (!verified) rollback()
    }
}
