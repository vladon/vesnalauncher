package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserManager
import dev.vladon.vesna.launcher.apps.AppKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Times are epoch milliseconds; null means unavailable, not the current time.
 * [firstInstalled] is the public `PackageInfo` value looked up in the calling profile;
 * on AOSP API 26–32 it is package-global, and on API 33+ it is calling-user state.
 * [lastUpdated] is a package-global time read through the calling profile, not a
 * work-profile-specific time.
 */
data class SearchPackageTimes(val firstInstalled: Long?, val lastUpdated: Long?)

internal fun Long?.knownSearchTime(): Long? = this?.takeIf { it > 0L && it != Long.MAX_VALUE }

class SearchPackageTimeReader internal constructor(
    private val callingUserSerial: () -> Long?,
    private val lookup: (String) -> SearchPackageTimes,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSystemService(UserManager::class.java),
        context.applicationContext.packageManager,
    )

    @Suppress("DEPRECATION")
    private constructor(users: UserManager?, packages: PackageManager) : this(
        { users?.getSerialNumberForUser(Process.myUserHandle()) },
        { name -> packages.getPackageInfo(name, 0).let { SearchPackageTimes(it.firstInstallTime, it.lastUpdateTime) } },
    )

    /**
     * Captures eligible ordinary keys before doing package lookups off the main thread.
     * A result is present for each captured key; missing/invisible or denied packages
     * have null times. Only packages with an eligible calling-profile key are looked up.
     * If the calling-user serial is unavailable, every result has unknown times.
     * Unexpected lookup errors propagate. The caller must revalidate profile eligibility
     * and catalogue generation afterward.
     */
    suspend fun read(keys: Collection<AppKey>, eligibleSerials: Set<Long>): Map<AppKey, SearchPackageTimes> {
        val eligibleKeys = keys.asSequence()
            .filter { it.shortcutId == null && it.userSerial in eligibleSerials }
            .distinct()
            .toList()
        return withContext(Dispatchers.IO) {
            val serial = try {
                callingUserSerial()?.takeIf { it >= 0L }
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalStateException) {
                null
            }
            val byPackage = mutableMapOf<String, SearchPackageTimes?>()
            for (key in eligibleKeys) {
                if (key.userSerial == serial && !byPackage.containsKey(key.packageName)) {
                    byPackage[key.packageName] = try {
                        lookup(key.packageName)
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    } catch (_: SecurityException) {
                        null
                    }
                }
            }
            eligibleKeys.associateWith { key ->
                val observed = byPackage[key.packageName]
                SearchPackageTimes(
                    firstInstalled = if (key.userSerial == serial) observed?.firstInstalled.knownSearchTime() else null,
                    lastUpdated = observed?.lastUpdated.knownSearchTime(),
                )
            }
        }
    }
}
