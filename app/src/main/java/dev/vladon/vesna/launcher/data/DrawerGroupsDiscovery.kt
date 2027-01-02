package dev.vladon.vesna.launcher.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.UserHandle
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserManager
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.core.content.IntentCompat
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import kotlinx.coroutines.delay

/** A null category is unclassified, not an inferred personal interest. */
internal fun drawerSmartCategory(category: Int): DrawerSmartCategory? = when (category) {
    ApplicationInfo.CATEGORY_GAME -> DrawerSmartCategory.GAMES
    ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> DrawerSmartCategory.ENTERTAINMENT
    ApplicationInfo.CATEGORY_SOCIAL -> DrawerSmartCategory.SOCIAL
    ApplicationInfo.CATEGORY_MAPS -> DrawerSmartCategory.TRAVEL
    else -> null
}

// Exact package IDs; provenance: https://play.google.com/store/apps/details?id=com.google.android.apps.walletnfcrel,
// https://play.google.com/store/apps/details?id=com.mcdonalds.app, https://play.google.com/store/apps/details?id=com.amazon.mShop.android.shopping
private fun drawerExactPackageCategory(packageName: String): DrawerSmartCategory? = when (packageName) {
    "com.google.android.apps.walletnfcrel" -> DrawerSmartCategory.FINANCE
    "com.mcdonalds.app" -> DrawerSmartCategory.FOOD
    "com.amazon.mShop.android.shopping" -> DrawerSmartCategory.SHOPPING
    else -> null
}


internal class DrawerCategoryResolver(
    private val personalSerial: Long?,
    private val dialerPackage: String?,
    private val smsPackage: String?,
) {
    fun resolve(key: AppKey, category: Int, flags: Int): DrawerSmartCategory? {
        if (key.userSerial == personalSerial &&
            (key.packageName == dialerPackage || key.packageName == smsPackage)
        ) return DrawerSmartCategory.SOCIAL
        drawerExactPackageCategory(key.packageName)?.let { return it }
        if (category == ApplicationInfo.CATEGORY_SOCIAL && flags and ApplicationInfo.FLAG_HAS_CODE == 0) return null
        return drawerSmartCategory(category)
    }
}

private fun drawerCategoryResolver(context: Context, personalSerial: Long?): DrawerCategoryResolver {
    val pm = context.packageManager
    val telecom = if (Build.VERSION.SDK_INT >= 33) PackageManager.FEATURE_TELECOM else PackageManager.FEATURE_TELEPHONY
    val messaging = if (Build.VERSION.SDK_INT >= 33) PackageManager.FEATURE_TELEPHONY_MESSAGING else PackageManager.FEATURE_TELEPHONY
    return DrawerCategoryResolver(
        personalSerial,
        dialerPackage = if (pm.hasSystemFeature(telecom)) {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        } else null,
        smsPackage = if (pm.hasSystemFeature(messaging)) Telephony.Sms.getDefaultSmsPackage(context) else null,
    )
}

internal data class DrawerGroupDiscovery(
    val members: Map<DrawerSmartCategory, Collection<AppKey>>,
    val complete: Boolean,
    val observedKeys: Set<AppKey>,
    val profileSerials: Set<Long>,
)

internal data class DrawerProfileAccess(
    val availableSerials: Set<Long>,
    val complete: Boolean,
    val reportedSerials: Set<Long> = availableSerials,
    val quietSerials: Set<Long> = emptySet(),
    val personalSerial: Long? = null,
    val inventoryComplete: Boolean = complete,
    val workSerial: Long? = null,
    val nonWorkSerials: Set<Long> = emptySet(),
    val unidentifiedSerials: Set<Long> = emptySet(),
    val legacyOtherSerials: Set<Long> = emptySet(),
    val managedWorkSerials: Set<Long> = emptySet(),
) {
    fun verifiedWorkProfileSerials(): Set<Long> {
        val primary = workSerial ?: return emptySet()
        if (primary !in reportedSerials || primary in nonWorkSerials ||
            primary in unidentifiedSerials || primary in legacyOtherSerials
        ) return emptySet()
        return (managedWorkSerials + primary).filterTo(HashSet()) {
            it in reportedSerials && it !in nonWorkSerials &&
                it !in unidentifiedSerials && it !in legacyOtherSerials
        }
    }
}

internal enum class DrawerProfileType { MANAGED, OTHER, UNKNOWN }

internal fun drawerProfileType(userType: String?): DrawerProfileType = when (userType) {
    UserManager.USER_TYPE_PROFILE_MANAGED -> DrawerProfileType.MANAGED
    UserManager.USER_TYPE_PROFILE_CLONE, UserManager.USER_TYPE_PROFILE_PRIVATE -> DrawerProfileType.OTHER
    else -> DrawerProfileType.UNKNOWN
}

internal fun drawerWorkSerial(types: Map<Long, DrawerProfileType>): Long? {
    var lowest: Long? = null
    for ((serial, type) in types) {
        if (type == DrawerProfileType.MANAGED && (lowest == null || serial < lowest)) {
            lowest = serial
        }
    }
    return lowest
}

private fun profileType(launcher: LauncherApps?, profile: UserHandle, serial: Long): DrawerProfileType {
    // API 26–34 have no public per-user type query; secondary profiles stay unclassified.
    if (Build.VERSION.SDK_INT < 35) return DrawerProfileType.UNKNOWN
    return try {
        val info = launcher?.getLauncherUserInfo(profile)
        if (info == null || info.userSerialNumber.toLong() != serial) DrawerProfileType.UNKNOWN
        else drawerProfileType(info.userType)
    } catch (_: SecurityException) {
        DrawerProfileType.UNKNOWN
    } catch (_: IllegalStateException) {
        DrawerProfileType.UNKNOWN
    } catch (_: IllegalArgumentException) {
        DrawerProfileType.UNKNOWN
    } catch (_: UnsupportedOperationException) {
        DrawerProfileType.UNKNOWN
    } catch (_: LinkageError) {
        DrawerProfileType.UNKNOWN
    }
}

/** Tracks profile-stop and quiet-mode signals separately until their matching start signals. */
internal class DrawerProfileLifecycle(private val serialResolver: ((Context, UserHandle) -> Long?)? = null) {
    private val stopped = mutableSetOf<Long>()
    private val quiet = mutableSetOf<Long>()
    private val unresolvedStopped = mutableSetOf<UserHandle>()
    private val unresolvedQuiet = mutableSetOf<UserHandle>()
    private var unknownStopped = false
    private var unknownQuiet = false

    @Volatile var revision: Long = 0
        private set

    @Synchronized fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val handle = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_USER, UserHandle::class.java)
        if (handle == Process.myUserHandle()) {
            revision++
            return
        }
        val serial = try {
            handle?.let {
                if (serialResolver != null) serialResolver.invoke(context, it)
                else context.getSystemService(UserManager::class.java)?.getSerialNumberForUser(it)
            }?.takeIf { it >= 0 }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        when (action) {
            Intent.ACTION_PROFILE_INACCESSIBLE -> when {
                serial != null -> stopped.add(serial)
                handle != null -> unresolvedStopped.add(handle)
                else -> unknownStopped = true
            }
            Intent.ACTION_PROFILE_ACCESSIBLE -> {
                if (serial != null) stopped.remove(serial)
                if (handle != null) unresolvedStopped.remove(handle)
            }
            Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE, Intent.ACTION_PROFILE_UNAVAILABLE -> when {
                serial != null -> quiet.add(serial)
                handle != null -> unresolvedQuiet.add(handle)
                else -> unknownQuiet = true
            }
            Intent.ACTION_MANAGED_PROFILE_AVAILABLE, Intent.ACTION_PROFILE_AVAILABLE -> {
                if (serial != null) quiet.remove(serial)
                if (handle != null) unresolvedQuiet.remove(handle)
            }
            Intent.ACTION_MANAGED_PROFILE_REMOVED, Intent.ACTION_PROFILE_REMOVED -> {
                if (serial != null) {
                    stopped.remove(serial)
                    quiet.remove(serial)
                }
                if (handle != null) {
                    unresolvedStopped.remove(handle)
                    unresolvedQuiet.remove(handle)
                }
            }
        }
        revision++
    }

    @Synchronized fun mask(access: DrawerProfileAccess): DrawerProfileAccess {
        val unresolved = unknownStopped || unknownQuiet || unresolvedStopped.isNotEmpty() || unresolvedQuiet.isNotEmpty()
        if (!unresolved && stopped.isEmpty() && quiet.isEmpty()) return access
        val available = if (unresolved) access.availableSerials.intersect(setOfNotNull(access.personalSerial)) else access.availableSerials - stopped - quiet
        return access.copy(
            availableSerials = available,
            legacyOtherSerials = access.legacyOtherSerials.intersect(available),
            quietSerials = access.quietSerials + quiet,
            complete = false,
            inventoryComplete = false,
        )
    }

    @Synchronized fun clear() {
        stopped.clear()
        quiet.clear()
        unresolvedStopped.clear()
        unresolvedQuiet.clear()
        unknownStopped = false
        unknownQuiet = false
        revision++
    }
}

internal suspend fun pollLegacyProfileAccess(
    sdk: Int,
    visibleSerials: Set<Long>,
    readAvailable: suspend () -> Set<Long>,
    pause: suspend () -> Unit = { delay(1_000) },
    invalidate: () -> Unit,
) {
    if (sdk >= 31 || visibleSerials.isEmpty()) return
    while (true) {
        pause()
        if (!readAvailable().containsAll(visibleSerials)) {
            invalidate()
            return
        }
    }
}

internal fun legacyProfileAvailable(quiet: Boolean, running: Boolean, unlocked: Boolean): Boolean =
    !quiet && running && unlocked

internal fun drawerProfileIntentFilter(): IntentFilter = IntentFilter().apply {
    addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
    addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
    addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
    addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
    addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
    addAction(Intent.ACTION_USER_UNLOCKED)
    if (Build.VERSION.SDK_INT >= 31) {
        addAction(Intent.ACTION_PROFILE_ACCESSIBLE)
        addAction(Intent.ACTION_PROFILE_INACCESSIBLE)
    }
    if (Build.VERSION.SDK_INT >= 34) {
        addAction(Intent.ACTION_PROFILE_ADDED)
        addAction(Intent.ACTION_PROFILE_REMOVED)
    }
    if (Build.VERSION.SDK_INT >= 35) {
        addAction(Intent.ACTION_PROFILE_AVAILABLE)
        addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
    }
}

internal fun drawerProfileAccess(
    context: Context,
    requiredSerials: Set<Long> = emptySet(),
): DrawerProfileAccess {
    val unavailable = DrawerProfileAccess(emptySet(), false)
    val launcher = try {
        context.getSystemService(LauncherApps::class.java)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
    val users = try {
        context.getSystemService(UserManager::class.java)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    } ?: return unavailable
    val userProfiles = try {
        users.userProfiles.toSet()
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
    val launcherProfiles = try {
        launcher?.profiles?.toSet()
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
    val userProfileSet = userProfiles.orEmpty()
    val launcherProfileSet = launcherProfiles.orEmpty()
    val currentUser = Process.myUserHandle()
    var inventoryComplete = userProfiles != null && launcherProfiles != null &&
        userProfileSet == launcherProfileSet &&
        currentUser in userProfileSet && currentUser in launcherProfileSet
    var complete = inventoryComplete
    val available = mutableSetOf<Long>()
    val seen = mutableSetOf<Long>()
    val duplicates = mutableSetOf<Long>()
    val reported = mutableSetOf<Long>()
    val quiet = mutableSetOf<Long>()
    val types = mutableMapOf<Long, DrawerProfileType>()
    val nonWork = mutableSetOf<Long>()
    val unidentified = mutableSetOf<Long>()
    val legacyOther = mutableSetOf<Long>()
    var personalSerial: Long? = null
    for (profile in userProfileSet union launcherProfileSet) {
        try {
            val serial = users.getSerialNumberForUser(profile)
            if (serial < 0) {
                complete = false
                inventoryComplete = false
                continue
            }
            if (profile == currentUser) personalSerial = serial
            val duplicate = !seen.add(serial)
            if (duplicate) {
                duplicates.add(serial)
                available.remove(serial)
                reported.remove(serial)
                quiet.remove(serial)
                types.remove(serial)
                nonWork.remove(serial)
                unidentified.remove(serial)
                legacyOther.remove(serial)
                if (serial == personalSerial) personalSerial = null
                complete = false
                inventoryComplete = false
            }
            val isQuiet = users.isQuietModeEnabled(profile)
            val serialMatches = users.getUserForSerialNumber(serial) == profile
            if (!serialMatches) inventoryComplete = false
            if (duplicate || serial in duplicates) continue
            if (profile != currentUser) {
                if (!serialMatches || profile !in userProfileSet || profile !in launcherProfileSet) {
                    unidentified.add(serial)
                    complete = false
                    continue
                }
                val type = profileType(launcher, profile, serial)
                types[serial] = type
                if (type != DrawerProfileType.MANAGED) {
                    if (type == DrawerProfileType.OTHER) nonWork.add(serial) else unidentified.add(serial)
                    complete = false
                    if (Build.VERSION.SDK_INT < 35 && type == DrawerProfileType.UNKNOWN &&
                        legacyProfileAvailable(isQuiet, users.isUserRunning(profile), users.isUserUnlocked(profile))
                    ) {
                        available.add(serial)
                        legacyOther.add(serial)
                    }
                    continue
                }
            }
            reported.add(serial)
            if (isQuiet && serialMatches) quiet.add(serial)
            if (profile !in userProfileSet || profile !in launcherProfileSet || isQuiet ||
                !serialMatches || !users.isUserRunning(profile) || !users.isUserUnlocked(profile)
            ) {
                complete = false
                continue
            }
            available.add(serial)
        } catch (_: SecurityException) {
            complete = false
            inventoryComplete = false
        } catch (_: IllegalStateException) {
            complete = false
            inventoryComplete = false
        } catch (_: IllegalArgumentException) {
            complete = false
            inventoryComplete = false
        }
    }
    available.removeAll(duplicates)
    quiet.removeAll(duplicates)
    if (!available.containsAll(requiredSerials)) complete = false
    return DrawerProfileAccess(
        available, complete, reported, quiet, personalSerial, inventoryComplete,
        workSerial = drawerWorkSerial(types), nonWorkSerials = nonWork, unidentifiedSerials = unidentified,
        legacyOtherSerials = legacyOther,
        managedWorkSerials = types.entries.filter { it.value == DrawerProfileType.MANAGED }.mapTo(mutableSetOf()) { it.key },
    )
}

/**
 * Completeness covers only the supplied catalogue. Unknown public categories are valid,
 * but missing services, profiles, or package metadata make discovery incomplete.
 */
internal fun discoverDrawerGroups(
    context: Context,
    apps: List<LauncherApp>,
    requiredSerials: Set<Long> = emptySet(),
): DrawerGroupDiscovery {
    val result = DrawerSmartCategory.entries.associateWith { mutableListOf<AppKey>() }
    val observed = apps.mapTo(mutableSetOf()) { it.key }
    val before = drawerProfileAccess(context, requiredSerials)
    if (!before.complete || observed.any { it.userSerial !in before.availableSerials }) {
        return DrawerGroupDiscovery(result, false, observed, before.availableSerials)
    }
    val launcher = try {
        context.getSystemService(LauncherApps::class.java)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
    val users = try {
        context.getSystemService(UserManager::class.java)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
    if (launcher == null || users == null) return DrawerGroupDiscovery(result, false, observed, before.availableSerials)
    val resolver = try {
        drawerCategoryResolver(context, before.personalSerial)
    } catch (_: RuntimeException) {
        // A failed platform lookup is not evidence that the user cleared their defaults.
        return DrawerGroupDiscovery(result, false, observed, before.availableSerials)
    }
    val categories = HashMap<Pair<String, Long>, DrawerSmartCategory?>()
    var complete = true
    for (app in apps) {
        val key = app.key
        val packageUser = key.packageName to key.userSerial
        if (!categories.containsKey(packageUser)) {
            val user = try {
                users.getUserForSerialNumber(key.userSerial)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalStateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            if (user == null) {
                complete = false
                categories[packageUser] = null
            } else {
                val info = try {
                    launcher.getApplicationInfo(key.packageName, 0, user)
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                } catch (_: SecurityException) {
                    null
                } catch (_: IllegalStateException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
                if (info == null) {
                    complete = false
                    categories[packageUser] = null
                } else {
                    categories[packageUser] = resolver.resolve(key, info.category, info.flags)
                }
            }
        }
        categories[packageUser]?.let { result.getValue(it).add(key) }
    }
    val after = drawerProfileAccess(context, requiredSerials + before.availableSerials)
    return DrawerGroupDiscovery(
        result,
        complete && after.complete && before.availableSerials == after.availableSerials,
        observed,
        after.availableSerials,
    )
}
