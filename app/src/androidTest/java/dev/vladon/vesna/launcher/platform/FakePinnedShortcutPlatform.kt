package dev.vladon.vesna.launcher.platform

import android.content.pm.LauncherApps.ShortcutQuery
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import kotlinx.coroutines.channels.Channel

internal class FakePinnedShortcutPlatform : PinnedShortcutPlatform {
    private data class Record(
        val label: String,
        val enabled: Boolean,
        var pinned: Boolean,
        val dynamic: Boolean,
        val manifest: Boolean,
    )

    @Volatile var host = true
    @Volatile var ignorePinUpdates = false
    @Volatile var onPin: ((ShortcutPublisher, Set<String>) -> Unit)? = null
    @Volatile var onQuery: ((ShortcutPublisher, List<String>?, Int) -> Unit)? = null
    private val available = mutableSetOf<Long>()
    private val folderVisibilityDenied = mutableSetOf<Long>()
    private val installed = mutableSetOf<ShortcutPublisher>()
    private val records = mutableMapOf<ShortcutPublisher, MutableMap<String, Record>>()
    private val pins = mutableListOf<Pair<ShortcutPublisher, Set<String>>>()
    private val launches = mutableListOf<AppKey>()
    val publisherQueries = Channel<Unit>(Channel.UNLIMITED)

    @Synchronized fun setProfile(serial: Long, enabled: Boolean) {
        if (enabled) available.add(serial) else available.remove(serial)
    }

    @Synchronized fun setFolderVisibility(serial: Long, visible: Boolean) {
        if (visible) folderVisibilityDenied.remove(serial) else folderVisibilityDenied.add(serial)
    }

    @Synchronized fun setInstalled(publisher: ShortcutPublisher, enabled: Boolean) {
        if (enabled) installed.add(publisher) else installed.remove(publisher)
    }

    @Synchronized fun put(
        publisher: ShortcutPublisher,
        id: String,
        label: String,
        enabled: Boolean = true,
        pinned: Boolean = false,
        dynamic: Boolean = true,
        manifest: Boolean = false,
    ) {
        records.getOrPut(publisher) { linkedMapOf() }[id] = Record(label, enabled, pinned, dynamic, manifest)
    }

    @Synchronized fun pinCalls(): List<Pair<ShortcutPublisher, Set<String>>> = pins.toList()
    @Synchronized fun launched(): List<AppKey> = launches.toList()

    override fun canQuery(): Boolean = host
    @Synchronized override fun profileAvailable(userSerial: Long): Boolean = userSerial in available
    @Synchronized override fun folderProfileAvailable(userSerial: Long): Boolean =
        userSerial in available && userSerial !in folderVisibilityDenied

    @Synchronized override fun query(publisher: ShortcutPublisher, ids: List<String>?, flags: Int): List<PinnedShortcut>? {
        onQuery?.invoke(publisher, ids, flags)
        if (!host || publisher.userSerial !in available || publisher !in installed) return null
        return records[publisher].orEmpty().mapNotNull { (id, record) ->
            val matches = (record.pinned && flags and ShortcutQuery.FLAG_MATCH_PINNED != 0) ||
                (record.dynamic && flags and ShortcutQuery.FLAG_MATCH_DYNAMIC != 0) ||
                (record.manifest && flags and ShortcutQuery.FLAG_MATCH_MANIFEST != 0)
            if (!matches || (ids != null && id !in ids)) null
            else PinnedShortcut(id, record.enabled, record.pinned, record.dynamic, record.manifest)
        }
    }

    @Synchronized override fun descriptor(shortcut: PinnedShortcut, key: AppKey, parent: LauncherApp): LauncherApp? {
        val publisher = ShortcutPublisher(key)
        if (publisher !in installed || key.userSerial !in available) return null
        val label = records[publisher]?.get(shortcut.id)?.label ?: return null
        return LauncherApp(key, label, parent.icon, if (key.userSerial == 0L) null else "$label (work)")
    }

    @Synchronized override fun cached(key: AppKey, label: String, parent: LauncherApp): LauncherApp? =
        if (key.userSerial in available && ShortcutPublisher(key) in installed) LauncherApp(key, label, parent.icon) else null

    @Synchronized override fun pin(publisher: ShortcutPublisher, ids: List<String>) {
        check(host && publisher.userSerial in available && publisher in installed)
        val entries = records[publisher].orEmpty()
        check(ids.all { it in entries })
        if (!ignorePinUpdates) {
            for ((id, record) in entries) record.pinned = id in ids
        }
        val pinnedIds = ids.toSet()
        pins.add(publisher to pinnedIds)
        onPin?.invoke(publisher, pinnedIds)
    }

    @Synchronized override fun launch(key: AppKey, options: android.os.Bundle?): Boolean {
        val publisher = ShortcutPublisher(key)
        val id = key.shortcutId ?: return false
        val record = records[publisher]?.get(id) ?: return false
        if (publisher !in installed || key.userSerial !in available || !record.enabled || !record.pinned) return false
        launches.add(key)
        return true
    }

    @Synchronized override fun pinnedPublishers(): Set<ShortcutPublisher> {
        val result = records.filter { (publisher, entries) ->
            publisher in installed && publisher.userSerial in available && entries.values.any { it.pinned }
        }.keys.toSet()
        publisherQueries.trySend(Unit)
        return result
    }
}
