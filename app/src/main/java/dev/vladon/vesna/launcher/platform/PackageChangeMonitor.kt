package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

sealed interface PackageEvent {
    /** Refresh the launchable app list without treating the change as an uninstall. */
    data object CatalogueChanged : PackageEvent

    /** Publisher actions can change without a package update. */
    data class ShortcutsChanged(val packageName: String, val userSerial: Long?, val publishedIds: Set<String>) : PackageEvent

    /** A batch of existing publishers became available or changed. */
    data class Available(val packageNames: Set<String>, val userSerial: Long) : PackageEvent

    /** A fresh install in one Android profile, not a replacing update. */
    data class Added(val packageName: String, val userSerial: Long) : PackageEvent

    /** An uninstall in one Android profile. */
    data class Removed(
        val packageName: String,
        val userSerial: Long,
        val observedAtNanos: Long = android.os.SystemClock.elapsedRealtimeNanos(),
    ) : PackageEvent
}

/**
 * Observes install, update, uninstall, availability, and suspension events for the
 * launcher process across all accessible Android profiles via
 * [LauncherApps.registerPackageCallback], which supersedes the single-profile
 * PACKAGE_* broadcasts.
 *
 * Work-profile suspension (quiet mode) is part of this surface: a paused profile
 * changes which activities launch, so every suspend/unsuspend callback refreshes
 * the catalogue the same way an install does.
 */
class PackageChangeMonitor(private val appContext: Context) {

    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)

    private val eventQueue = Channel<PackageEvent>(Channel.UNLIMITED)
    private val catalogueChangePending = AtomicBoolean(false)
    private val shortcutsChangePending = ConcurrentHashMap<Pair<String, Long?>, PackageEvent.ShortcutsChanged>()
    private val availablePending = ConcurrentHashMap.newKeySet<PackageEvent.Available>()
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()
    private val _shortcutRevision = MutableStateFlow(0L)
    val shortcutRevision: StateFlow<Long> = _shortcutRevision.asStateFlow()

    val events: Flow<PackageEvent> = eventQueue.receiveAsFlow().map { event ->
        if (event is PackageEvent.ShortcutsChanged) {
            shortcutsChangePending.remove(event.packageName to event.userSerial) ?: event
        } else {
            event
        }
    }.onEach { event ->
        when (event) {
            PackageEvent.CatalogueChanged -> catalogueChangePending.set(false)
            is PackageEvent.Available -> availablePending.remove(event)
            else -> Unit
        }
    }

    /** Exposed for tests: the callbacks are invoked exactly as LauncherApps delivers them. */
    internal val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) {
            val serial = userSerial(user)
            if (serial != null) {
                _revision.update { it + 1 }
                eventQueue.trySend(PackageEvent.Added(packageName, serial))
            } else {
                catalogueChanged()
            }
        }

        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            val observedAtNanos = android.os.SystemClock.elapsedRealtimeNanos()
            val serial = userSerial(user)
            if (serial != null) {
                _revision.update { it + 1 }
                eventQueue.trySend(PackageEvent.Removed(packageName, serial, observedAtNanos))
            } else {
                catalogueChanged()
            }
        }

        override fun onPackageChanged(packageName: String, user: UserHandle) {
            publishersAvailable(arrayOf(packageName), user)
        }

        override fun onPackagesAvailable(
            packageNames: Array<out String?>,
            user: UserHandle,
            replacing: Boolean,
        ) = publishersAvailable(packageNames, user)

        override fun onPackagesUnavailable(
            packageNames: Array<out String?>,
            user: UserHandle,
            replacing: Boolean,
        ) = onAvailabilityChanged(packageNames)

        override fun onPackagesSuspended(packageNames: Array<out String?>, user: UserHandle) = catalogueChanged()

        override fun onPackagesUnsuspended(packageNames: Array<out String?>, user: UserHandle) = publishersAvailable(packageNames, user)

        override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
            val serial = userSerial(user)
            val publishedIds = shortcuts.asSequence()
                .filter { it.`package` == packageName && it.userHandle == user && it.isEnabled && (it.isDynamic || it.isDeclaredInManifest) }
                .map { it.id }
                .toSet()
            shortcutChanged(PackageEvent.ShortcutsChanged(packageName, serial, publishedIds))
        }
    }

    internal fun shortcutChanged(event: PackageEvent.ShortcutsChanged) {
        _shortcutRevision.update { it + 1 }
        if (shortcutsChangePending.put(event.packageName to event.userSerial, event) == null) {
            eventQueue.trySend(event)
        }
    }

    private fun publishersAvailable(packageNames: Array<out String?>, user: UserHandle) {
        val names = packageNames.filterNotNull().toSet()
        if (names.isEmpty()) return
        val serial = userSerial(user)
        if (serial == null) {
            catalogueChanged()
            return
        }
        _revision.update { it + 1 }
        val event = PackageEvent.Available(names, serial)
        if (availablePending.add(event)) eventQueue.trySend(event)
    }

    private fun onAvailabilityChanged(packageNames: Array<out String?>) {
        // Availability changes are not uninstalls. Refresh the whole catalogue once per batch.
        if (packageNames.any { it != null }) catalogueChanged()
    }

    private fun userSerial(user: UserHandle): Long? = try {
        userManager.getSerialNumberForUser(user).takeIf { it >= 0 }
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private fun catalogueChanged() {
        _revision.update { it + 1 }
        if (catalogueChangePending.compareAndSet(false, true)) {
            eventQueue.trySend(PackageEvent.CatalogueChanged)
        }
    }

    fun start() {
        launcherApps?.registerCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun stop() {
        launcherApps?.unregisterCallback(callback)
    }
}
