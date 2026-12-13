package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.pm.LauncherActivityInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class WidgetProviderKey(val userSerial: Long, val packageName: String)

internal fun <T> widgetBindingMatches(expectedProvider: T, expectedSerial: Long, actualProvider: T, actualSerial: Long): Boolean = expectedProvider == actualProvider && expectedSerial == actualSerial

internal fun <T> filterWidgetProfile(
    items: List<T>,
    personalSerial: Long,
    work: Boolean,
    serial: (T) -> Long,
): List<T> = items.filter { (serial(it) != personalSerial) == work }

internal fun shortcutConfigProfileAllowed(serial: Long, personalSerial: Long): Boolean = serial >= 0 && serial == personalSerial

internal fun <W, S> groupWidgetCatalogEntries(
    widgets: List<W>,
    shortcuts: List<S>,
    widgetKey: (W) -> WidgetProviderKey,
    shortcutKey: (S) -> WidgetProviderKey,
): Map<WidgetProviderKey, Pair<List<W>, List<S>>> {
    val groupedWidgets = widgets.groupBy(widgetKey)
    val groupedShortcuts = shortcuts.groupBy(shortcutKey)
    return (groupedWidgets.keys + groupedShortcuts.keys).associateWith { key ->
        groupedWidgets[key].orEmpty() to groupedShortcuts[key].orEmpty()
    }
}

internal fun accessibleWidgetProfiles(context: Context): List<UserHandle> {
    val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
    val users = context.getSystemService(UserManager::class.java) ?: return emptyList()
    val profiles = try {
        launcherApps.profiles
    } catch (_: SecurityException) {
        return emptyList()
    } catch (_: IllegalStateException) {
        return emptyList()
    } catch (_: IllegalArgumentException) {
        return emptyList()
    }
    return profiles.filter { profile ->
        try {
            val serial = users.getSerialNumberForUser(profile)
            serial >= 0 &&
                users.getUserForSerialNumber(serial) == profile &&
                users.isUserUnlocked(profile) &&
                !users.isQuietModeEnabled(profile)
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

internal fun shortcutConfigProfileAccessible(context: Context, profile: UserHandle): Boolean {
    // A separate work challenge cannot be verified by the public per-profile keyguard API.
    if (profile != Process.myUserHandle()) return false
    return try {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
        val users = context.getSystemService(UserManager::class.java) ?: return false
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return false
        val serial = users.getSerialNumberForUser(profile)
        val personalSerial = users.getSerialNumberForUser(Process.myUserHandle())
        shortcutConfigProfileAllowed(serial, personalSerial) &&
            users.getUserForSerialNumber(serial) == profile &&
            launcherApps.profiles.contains(profile) && users.isUserUnlocked(profile) &&
            !users.isQuietModeEnabled(profile) && !keyguard.isDeviceLocked
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}

internal class WidgetWorkRecovery(val paused: Boolean, val recover: () -> Unit)

internal fun DrawerProfileAccess.unavailableWidgetWorkSerial(): Long? {
    if (!inventoryComplete || personalSerial !in availableSerials) return null
    return workSerial?.takeIf { it !in availableSerials && it in verifiedWorkProfileSerials() }
}

internal data class WidgetCatalogSnapshot(
    val providers: List<WidgetCatalogProvider>,
    val profiles: Set<UserHandle>,
    val workRecovery: WidgetWorkRecovery?,
)

internal suspend fun loadWidgetCatalogSnapshot(
    context: Context,
    onRecoverWork: (Long, Boolean) -> Unit,
): WidgetCatalogSnapshot {
    currentCoroutineContext().ensureActive()
    val profiles = accessibleWidgetProfiles(context)
    // Do not replace an accessible secondary catalog or guess a profile type on older Android.
    val recovery = if (Build.VERSION.SDK_INT >= 35 && profiles.singleOrNull() == Process.myUserHandle()) {
        val access = drawerProfileAccess(context)
        access.unavailableWidgetWorkSerial()?.let { serial ->
            val paused = serial in access.quietSerials
            WidgetWorkRecovery(paused) { onRecoverWork(serial, paused) }
        }
    } else null
    return WidgetCatalogSnapshot(loadWidgetCatalog(context, profiles), profiles.toSet(), recovery)
}

internal suspend fun loadWidgetCatalog(context: Context): List<WidgetCatalogProvider> {
    currentCoroutineContext().ensureActive()
    return loadWidgetCatalog(context, accessibleWidgetProfiles(context))
}

private suspend fun loadWidgetCatalog(context: Context, profiles: List<UserHandle>): List<WidgetCatalogProvider> {
    val job = currentCoroutineContext()
    val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
    val users = context.getSystemService(UserManager::class.java) ?: return emptyList()
    val manager = AppWidgetManager.getInstance(context)
    val pm = context.packageManager
    val result = mutableListOf<WidgetCatalogProvider>()
    for (profile in profiles) {
        job.ensureActive()
        val serial = try {
            users.getSerialNumberForUser(profile)
        } catch (_: SecurityException) {
            continue
        } catch (_: IllegalStateException) {
            continue
        } catch (_: IllegalArgumentException) {
            continue
        }
        if (serial < 0) continue
        val widgets = try {
            manager.getInstalledProvidersForProfile(profile).orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalStateException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }.filter { it.provider != null && it.profile == profile }
        val shortcuts = try {
            if (shortcutConfigProfileAccessible(context, profile) && launcherApps.hasShortcutHostPermission()) {
                val activities = launcherApps.getShortcutConfigActivityList(null, profile).orEmpty()
                if (shortcutConfigProfileAccessible(context, profile) && launcherApps.hasShortcutHostPermission()) {
                    activities
                } else emptyList()
            } else emptyList()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalStateException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }.filter { activity ->
            job.ensureActive()
            try {
                val component = activity.componentName
                val app = activity.applicationInfo
                activity.user == profile && component.packageName.isNotBlank() &&
                    component.className.isNotBlank() && activity.firstInstallTime > 0 &&
                    app.uid >= 0 && !app.sourceDir.isNullOrBlank() &&
                    launcherApps.isPackageEnabled(component.packageName, profile) &&
                    launcherApps.isActivityEnabled(component, profile)
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalStateException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
        }
        val groups = groupWidgetCatalogEntries(
            widgets, shortcuts,
            { WidgetProviderKey(serial, it.provider.packageName) },
            { WidgetProviderKey(serial, it.componentName.packageName) },
        )
        for ((key, groupedEntries) in groups) {
            job.ensureActive()
            val packageName = key.packageName
            val (entries, shortcutEntries) = groupedEntries
            val app = try {
                launcherApps.getApplicationInfo(packageName, 0, profile)
            } catch (_: PackageManager.NameNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            } catch (_: IllegalStateException) {
                continue
            } catch (_: IllegalArgumentException) {
                continue
            }
            val label = try {
                pm.getUserBadgedLabel(app.loadLabel(pm), profile).toString()
            } catch (_: SecurityException) {
                continue
            } catch (_: Resources.NotFoundException) {
                continue
            } catch (_: IllegalStateException) {
                continue
            } catch (_: IllegalArgumentException) {
                continue
            }
            val providerIcon = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                try {
                    pm.getUserBadgedIcon(app.loadIcon(pm), profile)
                } catch (_: Resources.NotFoundException) {
                    null
                } catch (_: SecurityException) {
                    null
                } catch (_: IllegalStateException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            val provider = WidgetCatalogProvider(
                packageName = packageName,
                userSerial = serial,
                label = label,
                icon = providerIcon,
                widgets = entries.mapNotNull { info ->
                    job.ensureActive()
                    try {
                        val widgetLabel = info.loadLabel(pm)?.toString() ?: info.provider.shortClassName
                        WidgetPickerEntry(
                            info = info,
                            widgetLabel = pm.getUserBadgedLabel(widgetLabel, profile).toString(),
                            spanText = widgetSpanText(info),
                        )
                    } catch (_: SecurityException) {
                        null
                    } catch (_: Resources.NotFoundException) {
                        null
                    } catch (_: IllegalStateException) {
                        null
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                },
                shortcuts = shortcutEntries.map { activity ->
                    job.ensureActive()
                    val shortcutLabel = try {
                        pm.getUserBadgedLabel(activity.label, profile).toString()
                    } catch (_: Resources.NotFoundException) {
                        activity.componentName.shortClassName
                    } catch (_: SecurityException) {
                        activity.componentName.shortClassName
                    } catch (_: IllegalStateException) {
                        activity.componentName.shortClassName
                    } catch (_: IllegalArgumentException) {
                        activity.componentName.shortClassName
                    }
                    WidgetShortcutEntry(
                        info = activity,
                        label = shortcutLabel,
                        icon = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                            try {
                                activity.getBadgedIcon(context.resources.displayMetrics.densityDpi)
                            } catch (_: Resources.NotFoundException) {
                                providerIcon.value
                            } catch (_: SecurityException) {
                                providerIcon.value
                            } catch (_: IllegalStateException) {
                                providerIcon.value
                            } catch (_: IllegalArgumentException) {
                                providerIcon.value
                            }
                        },
                    )
                },
            )
            if (provider.widgets.isNotEmpty() || provider.shortcuts.isNotEmpty()) result += provider
        }
    }
    return result.sortedWith(compareBy<WidgetCatalogProvider> { it.packageName != context.packageName }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
        .thenBy { it.userSerial }
        .thenBy { it.packageName })
}

internal fun currentShortcutConfigActivity(
    context: Context,
    component: ComponentName,
    userSerial: Long,
    firstInstallTime: Long,
    applicationUid: Int,
    sourceDir: String,
    sourceActivity: ComponentName? = null,
): LauncherActivityInfo? {
    val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return null
    val users = context.getSystemService(UserManager::class.java) ?: return null
    if (userSerial < 0 || firstInstallTime <= 0 || applicationUid < 0 || sourceDir.isBlank() ||
        component.packageName.isBlank() || component.className.isBlank()) return null
    return try {
        val profile = users.getUserForSerialNumber(userSerial) ?: return null
        fun validProfile(): Boolean =
            users.getSerialNumberForUser(profile) == userSerial &&
                shortcutConfigProfileAccessible(context, profile) &&
                launcherApps.hasShortcutHostPermission() &&
                launcherApps.isPackageEnabled(component.packageName, profile) &&
                launcherApps.isActivityEnabled(component, profile) &&
                (sourceActivity == null || (sourceActivity.packageName == component.packageName &&
                    launcherApps.isActivityEnabled(sourceActivity, profile)))
        if (!validProfile()) return null
        val app = launcherApps.getApplicationInfo(component.packageName, 0, profile) ?: return null
        if (app.uid != applicationUid || app.sourceDir != sourceDir) return null
        val activity = launcherApps.getShortcutConfigActivityList(component.packageName, profile)
            .orEmpty().firstOrNull {
                it.componentName == component && it.user == profile &&
                    it.firstInstallTime == firstInstallTime &&
                    it.applicationInfo.uid == applicationUid && it.applicationInfo.sourceDir == sourceDir
            } ?: return null
        val currentApp = launcherApps.getApplicationInfo(component.packageName, 0, profile) ?: return null
        if (currentApp.uid != applicationUid || currentApp.sourceDir != sourceDir) return null
        if (validProfile()) activity else null
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal fun widgetSpanText(info: AppWidgetProviderInfo): String {
    if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
        return "${info.targetCellWidth} × ${info.targetCellHeight}"
    }
    val cellDp = 70
    val width = ((info.minWidth + cellDp - 1) / cellDp).coerceAtMost(4)
    val height = ((info.minHeight + cellDp - 1) / cellDp).coerceAtMost(5)
    return "$width × $height"
}
