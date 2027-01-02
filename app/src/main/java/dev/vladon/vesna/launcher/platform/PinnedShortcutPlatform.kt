package dev.vladon.vesna.launcher.platform

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.res.Resources
import android.os.Bundle
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.drawerProfileAccess

internal data class PinnedShortcut(
    val id: String,
    val enabled: Boolean,
    val pinned: Boolean,
    val dynamic: Boolean,
    val manifest: Boolean,
    val info: ShortcutInfo? = null,
)

/** Platform boundary shared by saved-action resolution, pin reconciliation and launch. */
internal interface PinnedShortcutPlatform {
    fun canQuery(): Boolean
    fun profileAvailable(userSerial: Long): Boolean
    fun folderProfileAvailable(userSerial: Long): Boolean
    fun query(publisher: ShortcutPublisher, ids: List<String>?, flags: Int): List<PinnedShortcut>?
    fun descriptor(shortcut: PinnedShortcut, key: AppKey, parent: LauncherApp): LauncherApp?
    fun cached(key: AppKey, label: String, parent: LauncherApp): LauncherApp?
    fun pin(publisher: ShortcutPublisher, ids: List<String>)
    fun launch(key: AppKey, options: Bundle? = null): Boolean
    fun pinnedPublishers(): Set<ShortcutPublisher>
}

internal class AndroidPinnedShortcutPlatform(private val context: Context) : PinnedShortcutPlatform {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    private fun user(serial: Long): UserHandle? {
        val user = users.getUserForSerialNumber(serial) ?: return null
        if (serial !in drawerProfileAccess(context, setOf(serial)).availableSerials) return null
        if (!users.isUserUnlocked(user) || users.isQuietModeEnabled(user) || launcher?.profiles?.contains(user) != true) return null
        return user
    }

    override fun canQuery(): Boolean = launcher?.hasShortcutHostPermission() == true

    override fun profileAvailable(userSerial: Long): Boolean = user(userSerial) != null

    override fun folderProfileAvailable(userSerial: Long): Boolean {
        val keyguard = keyguard ?: return false
        // A separate work challenge cannot be verified with the public per-profile lock API.
        return userSerial == users.getSerialNumberForUser(android.os.Process.myUserHandle()) &&
            user(userSerial) != null && !keyguard.isDeviceLocked
    }

    override fun query(publisher: ShortcutPublisher, ids: List<String>?, flags: Int): List<PinnedShortcut>? {
        val service = launcher ?: return null
        val user = user(publisher.userSerial) ?: return null
        val query = LauncherApps.ShortcutQuery().setPackage(publisher.packageName).setQueryFlags(flags)
        if (ids != null) query.setShortcutIds(ids)
        return service.getShortcuts(query, user)?.mapNotNull { info ->
            if (info.`package` != publisher.packageName || info.userHandle != user) return@mapNotNull null
            PinnedShortcut(info.id, info.isEnabled, info.isPinned, info.isDynamic, info.isDeclaredInManifest, info)
        }
    }

    override fun descriptor(shortcut: PinnedShortcut, key: AppKey, parent: LauncherApp): LauncherApp? {
        val user = user(key.userSerial) ?: return null
        val info = shortcut.info ?: return null
        val label = info.shortLabel?.toString()?.takeUnless(String::isBlank) ?: parent.publisherLabel
        val icon = try {
            launcher?.getShortcutBadgedIconDrawable(info, context.resources.displayMetrics.densityDpi)
        } catch (_: Resources.NotFoundException) {
            null
        } ?: parent.icon
        return LauncherApp(key, label, icon, badgedLabel(label, user))
            .let { if (Build.VERSION.SDK_INT < 35 && user != Process.myUserHandle()) it.inOtherProfile(context) else it }
    }

    override fun cached(key: AppKey, label: String, parent: LauncherApp): LauncherApp? {
        val user = user(key.userSerial) ?: return null
        return LauncherApp(key, label, parent.icon, badgedLabel(label, user))
            .let { if (Build.VERSION.SDK_INT < 35 && user != Process.myUserHandle()) it.inOtherProfile(context) else it }
    }

    override fun pin(publisher: ShortcutPublisher, ids: List<String>) {
        val service = launcher ?: throw IllegalStateException("LauncherApps is unavailable")
        val user = user(publisher.userSerial) ?: throw IllegalStateException("Profile is unavailable")
        service.pinShortcuts(publisher.packageName, ids, user)
    }

    override fun launch(key: AppKey, options: Bundle?): Boolean {
        val service = launcher ?: return false
        val user = user(key.userSerial) ?: return false
        val id = key.shortcutId ?: return false
        service.startShortcut(key.packageName, id, null, options, user)
        return true
    }

    override fun pinnedPublishers(): Set<ShortcutPublisher> = buildSet {
        val service = launcher ?: return@buildSet
        for (profile in service.profiles) {
            try {
                val serial = users.getSerialNumberForUser(profile)
                if (serial < 0 || user(serial) != profile) continue
                val query = LauncherApps.ShortcutQuery().setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY,
                )
                for (shortcut in service.getShortcuts(query, profile).orEmpty()) {
                    if (shortcut.userHandle == profile) add(ShortcutPublisher(shortcut.`package`, serial))
                }
            } catch (_: SecurityException) {
                // Another profile can remain available.
            } catch (_: IllegalStateException) {
                // A profile can lock while it is being queried.
            } catch (_: IllegalArgumentException) {
                // A profile can disappear during enumeration.
            }
        }
    }

    private fun badgedLabel(label: String, user: UserHandle): String? =
        context.packageManager.getUserBadgedLabel(label, user).toString().takeUnless { it == label }
}
