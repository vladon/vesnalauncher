package dev.vladon.vesna.launcher.platform

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.LAUNCHER_ACTION_PREFIX
import dev.vladon.vesna.launcher.ui.launcherActionBinding
import dev.vladon.vesna.launcher.ui.launcherActionSerial
import dev.vladon.vesna.launcher.ui.resolveLauncherAction
import java.util.Locale

/**
 * Discovers launchable applications using [LauncherApps], the public API designed
 * for home apps: one call enumerates the calling user's apps plus every managed
 * profile (for example the work profile), already badged for the profile.
 *
 * Package visibility on Android 10+ is granted by the single `<queries>` intent
 * declaration in the manifest; the app deliberately does not request
 * [android.Manifest.permission.QUERY_ALL_PACKAGES].
 *
 * Implementations must be callable from any thread. Callers must run [discover]
 * off the main thread because it reads icon assets and decodes artwork.
 */
interface AppDiscovery {
    /**
     * Enumerates launchable apps. [decodeIconsFor] limits icon decoding to those
     * keys: entries outside the set carry a null icon and are filled in by a
     * second pass, which keeps the first workspace render off the cold-start
     * critical path. `null` decodes every icon.
     */
    fun discover(decodeIconsFor: Set<AppKey>? = null): List<LauncherApp>

    fun resolveSavedActivities(keys: Set<AppKey>): Map<AppKey, LauncherApp> = emptyMap()

    /**
     * Returns true only for a positive application lookup in an available, unlocked,
     * non-quiet profile. False also covers unknown status and is never uninstall evidence.
     */
    fun isPackageConfirmedInstalled(packageName: String, userSerial: Long): Boolean

    fun isActivityAvailable(key: AppKey): Boolean = false

    /** Returns null when handler ordering cannot be provided; an empty list is a known empty result. */
    fun freshDockPackageOrder(): List<String>? = null
}

internal fun Context.canPinScreen(info: ActivityInfo): Boolean {
    val app = info.applicationInfo ?: return false
    if (!info.exported || !info.enabled || !app.enabled || app.flags and ApplicationInfo.FLAG_SUSPENDED != 0) return false
    val permission = info.permission ?: return true
    return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

internal fun chooseAppArtwork(pack: Drawable?, dynamic: () -> Drawable?, fallback: () -> Drawable): Drawable = pack ?: dynamic() ?: fallback()

internal class LauncherAppsAppDiscovery(
    private val appContext: Context,
    private val iconPacks: IconPackResolver,
) : AppDiscovery {

    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)
    private val publisherIcons = PublisherIcons(appContext, launcherApps)

    init {
        check(launcherApps != null) { "LauncherApps system service is unavailable" }
    }

    override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
        if (decodeIconsFor == null || decodeIconsFor.isNotEmpty()) iconPacks.refreshSelectedPack()
        val result = ArrayList<LauncherApp>()
        val packageManager = appContext.packageManager
        val densityDpi = appContext.resources.displayMetrics.densityDpi
        val eligibleProfiles = dev.vladon.vesna.launcher.data.drawerProfileAccess(appContext).availableSerials
        if (eligibleProfiles.isEmpty()) return emptyList()
        for (profile in launcherApps.profiles) {
            val userSerial = try {
                userManager.getSerialNumberForUser(profile)
            } catch (_: SecurityException) {
                continue
            } catch (_: IllegalStateException) {
                continue
            }
            if (userSerial !in eligibleProfiles) continue
            val legacyOther = Build.VERSION.SDK_INT < 35 && profile != Process.myUserHandle()
            // Android returns the original label for an unbadged profile.
            // Once it does, skip the call for the rest of that profile.
            var badgeLabels = true
            val activities = try {
                launcherApps.getActivityList(null, profile)
            } catch (_: SecurityException) {
                continue
            } catch (_: IllegalStateException) {
                continue
            }
            if (userSerial !in dev.vladon.vesna.launcher.data.drawerProfileAccess(appContext, setOf(userSerial)).availableSerials) continue
            val resultStart = result.size
            try {
                for (activity in activities) {
                    val component = activity.componentName
                    // Vesna's own settings entry is reachable from the workspace menu; it
                    // does not belong in the drawer.
                    if (component.packageName == appContext.packageName) continue
                    val key = AppKey(component.packageName, component.className, userSerial)
                    val label = activity.label.toString().ifBlank { component.packageName }
                    val profileLabel = if (badgeLabels) packageManager.getUserBadgedLabel(label, profile) else label
                    badgeLabels = profileLabel !== label
                    // Pack artwork replaces the system icon before badging, so a work
                    // profile still shows its badge on top of the pack's drawing.
                    // The cold start decodes only the icons the saved layout puts on
                    // screen; the drawer's icons are filled in by a second pass so the
                    // first frame does not wait for one launcher IPC per app.
                    val icon = if (decodeIconsFor != null && key !in decodeIconsFor) {
                        null
                    } else {
                        val packIcon = iconPacks.selectedDrawableFor(component.packageName, component.className, densityDpi)
                            ?.let { packageManager.getUserBadgedIcon(it, profile) }
                        chooseAppArtwork(
                            packIcon,
                            dynamic = { publisherIcons.forActivity(component, profile, densityDpi, launcherActivity = activity) { activity.getIcon(densityDpi) } },
                            fallback = { activity.getBadgedIcon(densityDpi) },
                        )
                    }
                    result.add(
                        LauncherApp(
                            key = key,
                            label = label,
                            icon = icon,
                            badgedLabel = if (badgeLabels) profileLabel.toString() else null,
                        ).let { if (legacyOther) it.inOtherProfile(appContext) else it },
                    )
                }
            } catch (_: SecurityException) {
                result.subList(resultStart, result.size).clear()
                continue
            } catch (_: IllegalStateException) {
                result.subList(resultStart, result.size).clear()
                continue
            } catch (_: IllegalArgumentException) {
                result.subList(resultStart, result.size).clear()
                continue
            }
            if (userSerial !in dev.vladon.vesna.launcher.data.drawerProfileAccess(appContext, setOf(userSerial)).availableSerials) {
                result.subList(resultStart, result.size).clear()
            }
        }
        result.sortBy { it.label.lowercase(Locale.ROOT) }
        return result
    }

    override fun resolveSavedActivities(keys: Set<AppKey>): Map<AppKey, LauncherApp> {
        if (keys.isEmpty()) return emptyMap()
        val currentSerial = try {
            userManager.getSerialNumberForUser(Process.myUserHandle())
        } catch (_: SecurityException) {
            return emptyMap()
        } catch (_: IllegalStateException) {
            return emptyMap()
        }
        if (currentSerial < 0) return emptyMap()
        var localSerial: Long? = null
        var packReady = false
        val packageManager = appContext.packageManager
        val result = mutableMapOf<AppKey, LauncherApp>()
        for (key in keys) {
            if (key.userSerial != currentSerial || key.shortcutId != null || key.legacyId != null) continue
            if (key.className.startsWith(LAUNCHER_ACTION_PREFIX)) {
                if (localSerial == null) localSerial = appContext.launcherActionSerial() ?: -1L
                if (localSerial == currentSerial) appContext.resolveLauncherAction(key, currentSerial)?.let { result[key] = it }
                continue
            }
            val component = ComponentName(key.packageName, key.className)
            val activity = try {
                packageManager.getActivityInfo(component, PackageManager.GET_META_DATA)
            } catch (_: PackageManager.NameNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
            if (!appContext.canPinScreen(activity)) continue
            if (!packReady) {
                iconPacks.refreshSelectedPack()
                packReady = true
            }
            val densityDpi = appContext.resources.displayMetrics.densityDpi
            result[key] = LauncherApp(
                key = key,
                label = activity.loadLabel(packageManager).toString().ifBlank { key.packageName },
                icon = chooseAppArtwork(
                    iconPacks.selectedDrawableFor(key.packageName, key.className, densityDpi),
                    dynamic = { publisherIcons.forActivity(component, Process.myUserHandle(), densityDpi, savedActivity = activity) { activity.loadIcon(packageManager) } },
                    fallback = { activity.loadIcon(packageManager) },
                ),
                isSavedActivity = true,
            )
        }
        return result
    }

    override fun freshDockPackageOrder(): List<String> {
        val packageManager = appContext.packageManager
        fun resolvedPackage(intent: Intent): String? = try {
            packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        } catch (_: SecurityException) {
            null
        }

        val dialer = resolvedPackage(Intent(Intent.ACTION_DIAL))
        val sms = resolvedPackage(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
        val maps = resolvedPackage(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))
        val browser = resolvedPackage(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid")))
        val camera = resolvedPackage(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
        return listOfNotNull(dialer, sms, maps, browser, camera).distinct()
    }

    override fun isActivityAvailable(key: AppKey): Boolean {
        if (key.shortcutId != null || key.legacyId != null || key.userSerial < 0) return false
        if (key.className.startsWith(LAUNCHER_ACTION_PREFIX)) return appContext.launcherActionBinding(key) != null
        if (key.userSerial !in dev.vladon.vesna.launcher.data.drawerProfileAccess(appContext, setOf(key.userSerial)).availableSerials) return false
        return try {
            val profile = userManager.getUserForSerialNumber(key.userSerial) ?: return false
            fun available() = userManager.isUserRunning(profile) && userManager.isUserUnlocked(profile) && !userManager.isQuietModeEnabled(profile)
            available() && launcherApps.profiles.contains(profile) &&
                launcherApps.isActivityEnabled(ComponentName(key.packageName, key.className), profile) && available()
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long): Boolean {
        return try {
            val profile = userManager.getUserForSerialNumber(userSerial) ?: return false
            fun available(): Boolean =
                userSerial in dev.vladon.vesna.launcher.data.drawerProfileAccess(appContext, setOf(userSerial)).availableSerials

            if (!available()) return false
            val application = launcherApps.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS, profile)
            application != null && available()
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }
}

/**
 * Starts launchable activities through public APIs. Main-profile apps launch via
 * the classic intent path, which works regardless of whether Vesna holds the
 * default-home role; work-profile apps must go through
 * [LauncherApps.startMainActivity] because their components are not resolvable
 * from the main-profile context.
 */
class AppLauncher private constructor(
    private val appContext: Context,
    internal val shortcuts: AppShortcuts,
) {
    constructor(appContext: Context) : this(appContext, AppShortcuts(appContext))
    internal constructor(appContext: Context, platform: PinnedShortcutPlatform) : this(appContext, AppShortcuts(appContext, platform))

    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)
    internal val legacyShortcuts = LegacyShortcutStore(appContext)
    internal val feedCards = dev.vladon.vesna.launcher.ui.FeedCards(appContext.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))

    internal fun contextForLegacy(): Context = appContext

    /**
     * @return false when the activity no longer exists (disabled or uninstalled since
     * the last discovery pass); the caller should refresh its app list. Failures that
     * leave the app installed (for example a locked work profile) also return false
     * without crashing, but the list itself is still correct.
     */
    fun launch(app: LauncherApp, options: Bundle? = null): Boolean {
        if (app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) return false
        if (app.key.legacyId == null && app.key.shortcutId != null) return shortcuts.launch(app.key, options)
        if (app.key.userSerial !in dev.vladon.vesna.launcher.data.drawerProfileAccess(appContext, setOf(app.key.userSerial)).availableSerials) return false
        if (app.key.legacyId != null) {
            if (!app.legacyReady) return false
            val profile = Process.myUserHandle()
            val launcher = launcherApps ?: return false
            try {
                if (app.key.userSerial != userManager.getSerialNumberForUser(profile)) return false
                if (!userManager.isUserUnlocked(profile) || userManager.isQuietModeEnabled(profile)) return false
                if (!launcher.isPackageEnabled(app.key.packageName, profile)) return false
                if (!launcher.isActivityEnabled(ComponentName(app.key.packageName, app.key.className), profile)) return false
                val record = legacyShortcuts.load(app.key) ?: return false
                val intent = try {
                    Intent.parseUri(record.intentUri, Intent.URI_INTENT_SCHEME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                } catch (_: java.net.URISyntaxException) {
                    return false
                }
                return tryStart { appContext.startActivity(intent, options) }
            } catch (_: SecurityException) {
                return false
            } catch (_: IllegalStateException) {
                return false
            }
        }
        if (app.isSavedActivity) {
            val key = app.key
            if (key.userSerial != userManager.getSerialNumberForUser(Process.myUserHandle())) return false
            val component = ComponentName(key.packageName, key.className)
            val activity = try {
                appContext.packageManager.getActivityInfo(component, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return false
            } catch (_: SecurityException) {
                return false
            }
            if (!appContext.canPinScreen(activity)) return false
            return tryStart {
                appContext.startActivity(Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
            }
        }
        return tryStart {
            if (app.key.userSerial == userManager.getSerialNumberForUser(Process.myUserHandle())) {
                appContext.startActivity(mainProfileIntent(app), options)
            } else {
                val launcher = launcherApps ?: return false
                val user = userManager.getUserForSerialNumber(app.key.userSerial) ?: return false
                launcher.startMainActivity(ComponentName(app.key.packageName, app.key.className), user, null, options)
            }
        }
    }

    /** Opens the application's Settings page in the profile selected in Vesna. */
    internal fun openAppInfo(app: LauncherApp): Boolean {
        if (app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) return false
        if (app.key.userSerial !in dev.vladon.vesna.launcher.data.drawerProfileAccess(appContext, setOf(app.key.userSerial)).availableSerials) return false
        val launcher = launcherApps ?: return false
        val key = app.key
        return tryStart {
            val user = userManager.getUserForSerialNumber(key.userSerial) ?: return false
            launcher.startAppDetailsActivity(ComponentName(key.packageName, key.className), user, null, null)
        }
    }

    private inline fun tryStart(start: () -> Unit): Boolean =
        try {
            start()
            true
        } catch (e: ActivityNotFoundException) {
            // Stale entry: activity was disabled or removed since the last discovery pass.
            false
        } catch (e: SecurityException) {
            // Profile access was revoked or the profile is in restricted mode.
            false
        } catch (e: IllegalStateException) {
            // Work profile is turned off or in quiet mode.
            false
        }

    private fun mainProfileIntent(app: LauncherApp): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(app.key.packageName, app.key.className)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

}
