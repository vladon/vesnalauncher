package dev.vladon.vesna.launcher.ui

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.settings.PopupActionVisibility

internal data class PopupAppMenuState(
    val visibility: PopupActionVisibility,
    val target: PopupAppTarget?,
    val uninstall: Boolean,
    val store: Boolean,
)

internal data class PopupAppTarget(
    val key: AppKey,
    val profile: UserHandle,
    val uid: Int,
    val sourceDir: String?,
    val firstInstallTime: Long,
    val systemApp: Boolean,
)

/** Package operations are deliberately limited to the selected, still-available profile. */
internal class PopupAppActions(
    private val context: Context,
    private val resolveHandler: (Intent, Boolean) -> ComponentName? = { intent, systemOnly ->
        val pm = context.packageManager
        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).firstNotNullOfOrNull { result ->
            val info = result.activityInfo ?: return@firstNotNullOfOrNull null
            if (!info.exported || !info.enabled || !info.applicationInfo.enabled ||
                (systemOnly && info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0) ||
                (info.permission != null && context.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
            ) null else ComponentName(info.packageName, info.name)
        }
    },
) {
    fun target(key: AppKey): PopupAppTarget? {
        if (key.shortcutId != null || key.legacyId != null) return null
        return try {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return null
            val users = context.getSystemService(UserManager::class.java) ?: return null
            val launcher = context.getSystemService(LauncherApps::class.java) ?: return null
            val profile = users.getUserForSerialNumber(key.userSerial) ?: return null
            if (keyguard.isDeviceLocked || profile !in users.userProfiles || profile !in launcher.profiles ||
                users.getSerialNumberForUser(profile) != key.userSerial || !users.isUserUnlocked(profile) ||
                users.isQuietModeEnabled(profile) || !launcher.isPackageEnabled(key.packageName, profile)
            ) return null
            val component = ComponentName(key.packageName, key.className)
            if (!launcher.isActivityEnabled(component, profile)) return null
            val activity = launcher.getActivityList(key.packageName, profile)
                .firstOrNull { it.user == profile && it.componentName == component } ?: return null
            val info = activity.applicationInfo
            if (!info.enabled || activity.firstInstallTime <= 0L) return null
            PopupAppTarget(key, profile, info.uid, info.sourceDir, activity.firstInstallTime,
                info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun isCurrent(target: PopupAppTarget): Boolean = this.target(target.key) == target

    fun canUninstall(target: PopupAppTarget): Boolean {
        return try {
            val users = context.getSystemService(UserManager::class.java) ?: return false
            val policy = context.getSystemService(DevicePolicyManager::class.java)
            if (policy == null && context.packageManager.hasSystemFeature(PackageManager.FEATURE_DEVICE_ADMIN)) return false
            target.profile == Process.myUserHandle() && isPersonalProfile(users) && !target.systemApp &&
                policy?.isUninstallBlocked(null, target.key.packageName) != true &&
                policy?.activeAdmins?.none { it.packageName == target.key.packageName } != false &&
                !users.hasUserRestriction(UserManager.DISALLOW_UNINSTALL_APPS) &&
                !users.hasUserRestriction(UserManager.DISALLOW_APPS_CONTROL) &&
                resolveHandler(uninstallIntent(target), true) != null
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    fun canOpenStore(target: PopupAppTarget): Boolean {
        return try {
            val users = context.getSystemService(UserManager::class.java) ?: return false
            target.profile == Process.myUserHandle() && isPersonalProfile(users) &&
                resolveHandler(storeIntent(target), false) != null
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    fun uninstall(target: PopupAppTarget): Boolean {
        if (!isCurrent(target) || !canUninstall(target)) return false
        return start(uninstallIntent(target), true)
    }

    fun openStore(target: PopupAppTarget): Boolean {
        if (!isCurrent(target) || !canOpenStore(target)) return false
        return start(storeIntent(target), false)
    }

    private fun start(intent: Intent, systemOnly: Boolean): Boolean {
        return try {
            val handler = resolveHandler(intent, systemOnly) ?: return false
            context.startActivity(intent.setComponent(handler))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun isPersonalProfile(users: UserManager): Boolean = when {
        Build.VERSION.SDK_INT >= 33 -> !users.isProfile
        Build.VERSION.SDK_INT >= 30 -> !users.isManagedProfile
        // shortcut: Android 8–10 cannot publicly distinguish every profile; upgrade when a reliable profile API exists.
        else -> users.isSystemUser
    }

    private fun uninstallIntent(target: PopupAppTarget) =
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", target.key.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun storeIntent(target: PopupAppTarget) = Intent(
        Intent.ACTION_VIEW,
        Uri.Builder().scheme("market").authority("details").appendQueryParameter("id", target.key.packageName).build(),
    ).setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
