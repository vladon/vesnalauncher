package dev.vladon.vesna.launcher.platform

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserManager
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.search.searchKey
import dev.vladon.vesna.launcher.settings.SettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ShortcutSearchKey(val userSerial: Long, val packageName: String, val shortcutId: String)

internal sealed class ShortcutSearchEntry(
    val userSerial: Long,
    val label: String,
    val publisherLabel: String,
) {
    private val labelKey = searchKey(label)
    private val publisherKey = searchKey(publisherLabel)

    internal fun matches(needle: String): Boolean = labelKey.contains(needle) || publisherKey.contains(needle)

    class AndroidShortcut internal constructor(
        val key: ShortcutSearchKey,
        label: String,
        publisherLabel: String,
        val activity: ComponentName?,
        internal val candidate: ShortcutSearchCandidate,
    ) : ShortcutSearchEntry(key.userSerial, label, publisherLabel)

    class LocalSettings internal constructor(
        userSerial: Long,
        val packageName: String,
        label: String,
        publisherLabel: String,
        val activity: ComponentName,
    ) : ShortcutSearchEntry(userSerial, label, publisherLabel)
}

internal enum class ShortcutHostAccess { AVAILABLE, DENIED, UNAVAILABLE }

internal class ShortcutSearchSnapshot internal constructor(
    val generation: Long,
    val hostAccess: ShortcutHostAccess,
    val entries: List<ShortcutSearchEntry>,
) {
    fun filter(query: String?): List<ShortcutSearchEntry> {
        val needle = searchKey(query.orEmpty())
        return if (needle.isEmpty()) emptyList() else entries.filter { it.matches(needle) }
    }
}

internal const val SHORTCUT_SEARCH_FLAGS = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED

/** Injectable boundary for the platform calls that determine shortcut visibility. */
internal interface ShortcutSearchPlatform {
    fun currentUserSerial(): Long?
    fun isCurrentUserAvailable(): Boolean
    fun canQueryCurrentUser(): Boolean
    fun hasHostPermission(): Boolean?
    fun query(userSerial: Long, flags: Int): List<ShortcutSearchCandidate>?
    fun publisherLabel(packageName: String): String?
    fun shortcutIcon(candidate: ShortcutSearchCandidate, density: Int): Drawable?
    fun publisherIcon(packageName: String): Drawable?
    fun startShortcut(key: ShortcutSearchKey): Boolean
}

internal class ShortcutSearchCandidate(
    val key: ShortcutSearchKey,
    val shortLabel: String?,
    val longLabel: String?,
    val activity: ComponentName?,
    val enabled: Boolean,
    val flags: Int,
    val info: ShortcutInfo? = null,
)

/** An in-memory search-only snapshot; it never changes Android's pinned shortcuts. */
internal class ShortcutSearchSource internal constructor(
    context: Context,
    private val platform: ShortcutSearchPlatform,
) {
    constructor(context: Context) : this(context, AndroidShortcutSearchPlatform(context.applicationContext))

    private val context = context.applicationContext
    private val lock = Any()
    private var generation = 0L
    private var active: Active? = null

    private class Active(
        val snapshot: ShortcutSearchSnapshot,
        val serial: Long,
        val eligibleSerials: Set<Long>,
    )

    /** Call immediately on package, shortcut, profile, locale or role invalidation. */
    fun invalidate() = synchronized(lock) {
        generation++
        active = null
    }

    suspend fun load(eligibleSerials: Set<Long>): ShortcutSearchSnapshot {
        val eligible = eligibleSerials.toSet()
        val ticket = synchronized(lock) {
            active = null
            ++generation
        }
        return withContext(Dispatchers.IO) {
            val serial = availableSerial(eligible)
            if (serial == null) return@withContext ShortcutSearchSnapshot(ticket, ShortcutHostAccess.UNAVAILABLE, emptyList())

            val local = ShortcutSearchEntry.LocalSettings(
                userSerial = serial,
                packageName = context.packageName,
                label = context.getString(R.string.settings_tab_settings),
                publisherLabel = context.applicationInfo.loadLabel(context.packageManager).toString()
                    .ifBlank { context.packageName },
                activity = ComponentName(context, SettingsActivity::class.java),
            )
            var access = hostAccess()
            val shortcuts = if (access == ShortcutHostAccess.AVAILABLE) {
                try {
                    val candidates = platform.query(serial, SHORTCUT_SEARCH_FLAGS)
                    val accessAfterQuery = if (candidates == null) ShortcutHostAccess.UNAVAILABLE else hostAccess()
                    if (candidates == null) {
                        access = ShortcutHostAccess.UNAVAILABLE
                        emptyList()
                    } else if (synchronized(lock) { generation != ticket } ||
                        availableSerial(eligible) != serial || accessAfterQuery != ShortcutHostAccess.AVAILABLE
                    ) {
                        access = if (accessAfterQuery == ShortcutHostAccess.AVAILABLE) ShortcutHostAccess.UNAVAILABLE else accessAfterQuery
                        emptyList()
                    } else {
                        val publishers = HashMap<String, String>()
                        val seen = HashSet<ShortcutSearchKey>()
                        candidates.mapNotNull { candidate ->
                            val key = candidate.key
                            if (key.userSerial != serial || !candidate.enabled ||
                                candidate.flags and SHORTCUT_SEARCH_FLAGS == 0 || key in seen
                            ) return@mapNotNull null
                            val label = candidate.shortLabel?.takeUnless(String::isBlank)
                                ?: candidate.longLabel?.takeUnless(String::isBlank)
                                ?: return@mapNotNull null
                            seen.add(key)
                            val publisher = publishers.getOrPut(key.packageName) {
                                platform.publisherLabel(key.packageName)?.takeUnless(String::isBlank) ?: key.packageName
                            }
                            ShortcutSearchEntry.AndroidShortcut(key, label, publisher, candidate.activity, candidate)
                        }
                    }
                } catch (_: SecurityException) {
                    access = ShortcutHostAccess.UNAVAILABLE
                    emptyList()
                } catch (_: IllegalStateException) {
                    access = ShortcutHostAccess.UNAVAILABLE
                    emptyList()
                }
            } else {
                emptyList()
            }

            if (availableSerial(eligible) != serial) {
                return@withContext ShortcutSearchSnapshot(ticket, ShortcutHostAccess.UNAVAILABLE, emptyList())
            }
            val finalAccess = hostAccess()
            val entries: List<ShortcutSearchEntry> = when {
                access == ShortcutHostAccess.AVAILABLE && finalAccess != ShortcutHostAccess.AVAILABLE -> {
                    access = finalAccess
                    listOf(local)
                }
                access == ShortcutHostAccess.DENIED && finalAccess != ShortcutHostAccess.DENIED -> {
                    return@withContext ShortcutSearchSnapshot(ticket, ShortcutHostAccess.UNAVAILABLE, emptyList())
                }
                else -> listOf(local) + shortcuts
            }
            val snapshot = ShortcutSearchSnapshot(ticket, access, entries)
            synchronized(lock) {
                if (generation != ticket) {
                    ShortcutSearchSnapshot(ticket, ShortcutHostAccess.UNAVAILABLE, emptyList())
                } else {
                    active = Active(snapshot, serial, eligible)
                    snapshot
                }
            }
        }
    }

    /** A caller must also validate its current query before rendering or launching an entry. */
    fun isCurrent(snapshot: ShortcutSearchSnapshot): Boolean {
        val state = synchronized(lock) { active?.takeIf { it.snapshot === snapshot } } ?: return false
        if (availableSerial(state.eligibleSerials) != state.serial) return false
        val access = hostAccess()
        if (snapshot.hostAccess != ShortcutHostAccess.UNAVAILABLE && snapshot.hostAccess != access) return false
        return synchronized(lock) { active === state }
    }

    suspend fun icon(entry: ShortcutSearchEntry, density: Int): Drawable? = withContext(Dispatchers.IO) {
        if (!isEntryCurrent(entry)) return@withContext null
        val drawable = try {
            when (entry) {
                is ShortcutSearchEntry.AndroidShortcut -> platform.shortcutIcon(entry.candidate, density)
                    ?: platform.publisherIcon(entry.key.packageName)
                is ShortcutSearchEntry.LocalSettings -> context.applicationInfo.loadIcon(context.packageManager)
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
        drawable.takeIf { isEntryCurrent(entry) }
    }

    fun launch(entry: ShortcutSearchEntry): Boolean {
        if (!isEntryCurrent(entry)) return false
        return try {
            when (entry) {
                is ShortcutSearchEntry.AndroidShortcut -> platform.startShortcut(entry.key)
                is ShortcutSearchEntry.LocalSettings -> {
                    context.startActivity(Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }
            }
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun isEntryCurrent(entry: ShortcutSearchEntry): Boolean {
        val state = synchronized(lock) {
            active?.takeIf { current -> current.snapshot.entries.any { it === entry } }
        } ?: return false
        if (availableSerial(state.eligibleSerials) != state.serial) return false
        if (entry is ShortcutSearchEntry.AndroidShortcut && hostAccess() != ShortcutHostAccess.AVAILABLE) return false
        return synchronized(lock) { active === state }
    }

    private fun availableSerial(eligible: Set<Long>): Long? = try {
        platform.currentUserSerial()?.takeIf { it >= 0 && it in eligible && platform.isCurrentUserAvailable() }
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private fun hostAccess(): ShortcutHostAccess {
        return try {
            if (!platform.canQueryCurrentUser()) return ShortcutHostAccess.UNAVAILABLE
            when (platform.hasHostPermission()) {
                true -> ShortcutHostAccess.AVAILABLE
                false -> ShortcutHostAccess.DENIED
                null -> ShortcutHostAccess.UNAVAILABLE
            }
        } catch (_: SecurityException) {
            ShortcutHostAccess.UNAVAILABLE
        } catch (_: IllegalStateException) {
            ShortcutHostAccess.UNAVAILABLE
        }
    }
}

private class AndroidShortcutSearchPlatform(private val context: Context) : ShortcutSearchPlatform {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val currentUser = Process.myUserHandle()

    override fun currentUserSerial(): Long? = users?.getSerialNumberForUser(currentUser)?.takeIf { it >= 0 }

    override fun isCurrentUserAvailable(): Boolean = users != null && keyguard != null &&
        users.isUserUnlocked(currentUser) && !users.isQuietModeEnabled(currentUser) && !keyguard.isDeviceLocked

    override fun canQueryCurrentUser(): Boolean = when {
        Build.VERSION.SDK_INT >= 33 -> users?.isProfile == false
        else -> users?.isSystemUser == true
    }

    override fun hasHostPermission(): Boolean? = launcher?.hasShortcutHostPermission()

    override fun query(userSerial: Long, flags: Int): List<ShortcutSearchCandidate>? {
        val service = launcher ?: return null
        val query = LauncherApps.ShortcutQuery().setQueryFlags(flags)
        return service.getShortcuts(query, currentUser)?.mapNotNull { info ->
            // A work challenge cannot be checked through a public per-profile lock API.
            if (info.userHandle != currentUser) return@mapNotNull null
            val matches = (if (info.isDynamic) LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC else 0) or
                (if (info.isDeclaredInManifest) LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST else 0) or
                (if (info.isPinned) LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED else 0)
            ShortcutSearchCandidate(
                key = ShortcutSearchKey(userSerial, info.`package`, info.id),
                shortLabel = info.shortLabel?.toString(),
                longLabel = info.longLabel?.toString(),
                activity = info.activity,
                enabled = info.isEnabled,
                flags = matches,
                info = info,
            )
        }
    }

    override fun publisherLabel(packageName: String): String? = try {
        launcher?.getApplicationInfo(packageName, 0, currentUser)?.loadLabel(context.packageManager)?.toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    override fun shortcutIcon(candidate: ShortcutSearchCandidate, density: Int): Drawable? = try {
        candidate.info?.let { launcher?.getShortcutBadgedIconDrawable(it, density) }
    } catch (_: Resources.NotFoundException) {
        null
    }

    override fun publisherIcon(packageName: String): Drawable? = try {
        launcher?.getApplicationInfo(packageName, 0, currentUser)?.let {
            context.packageManager.getUserBadgedIcon(it.loadIcon(context.packageManager), currentUser)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    override fun startShortcut(key: ShortcutSearchKey): Boolean {
        val service = launcher ?: return false
        // Android rejects removed or disabled shortcuts at startShortcut itself.
        service.startShortcut(key.packageName, key.shortcutId, null, null, currentUser)
        return true
    }
}
