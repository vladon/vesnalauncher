package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.platform.ShortcutSearchKey
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry
import dev.vladon.vesna.launcher.platform.ShortcutSearchSnapshot
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal fun ShortcutSearchSnapshot.frequentShortcuts(
    usage: Map<ShortcutSearchKey, SearchUsage>,
    limit: Int,
    eligible: (ShortcutSearchEntry.AndroidShortcut) -> Boolean,
) = entries.filterIsInstance<ShortcutSearchEntry.AndroidShortcut>()
    .filter { (usage[it.key]?.count ?: 0) > 0 && eligible(it) }
    .sortedWith(compareByDescending<ShortcutSearchEntry.AndroidShortcut> { usage[it.key]?.count ?: 0 }
        .thenByDescending { usage[it.key]?.last ?: 0 })
    .take(limit)

/** Shortcut identities and usage stay in no-backup storage, separate from saved feed cards. */
internal class FeedShortcutHistory internal constructor(private val file: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "feed_shortcut_history.json"))

    fun recordSuccessfulLaunch(key: AppKey) {
        val id = key.shortcutId ?: return
        if (key.legacyId != null) return
        recordSuccessfulLaunch(ShortcutSearchKey(key.userSerial, key.packageName, id))
    }

    fun recordSuccessfulLaunch(key: ShortcutSearchKey) {
        executor.execute {
            try {
                val history = read()
                val sequence = history.sequence + 1
                val previous = history.usage[key]
                history.usage[key] = SearchUsage((previous?.count ?: 0) + 1, sequence)
                val updated = History(sequence, history.usage)
                prune(updated)
                write(updated)
            } catch (error: IOException) {
                Log.w(TAG, "Unable to save shortcut history")
            } catch (error: JSONException) {
                Log.w(TAG, "Unable to read shortcut history")
            }
        }
    }

    suspend fun usageSnapshot(): Map<ShortcutSearchKey, SearchUsage> = withContext(dispatcher) {
        try {
            val history = read()
            if (prune(history)) write(history)
            history.usage
        } catch (error: IOException) {
            Log.w(TAG, "Unable to read shortcut history")
            emptyMap()
        } catch (error: JSONException) {
            Log.w(TAG, "Unable to read shortcut history")
            emptyMap()
        }
    }

    private data class History(val sequence: Long, val usage: LinkedHashMap<ShortcutSearchKey, SearchUsage>)

    private fun prune(history: History): Boolean {
        if (history.usage.size <= MAX_ENTRIES) return false
        val retained = history.usage.entries
            .sortedWith(compareByDescending<Map.Entry<ShortcutSearchKey, SearchUsage>> { it.value.last }
                .thenBy { it.key.userSerial }
                .thenBy { it.key.packageName }
                .thenBy { it.key.shortcutId })
            .take(MAX_ENTRIES)
            .mapTo(hashSetOf()) { it.key }
        history.usage.keys.retainAll(retained)
        return true
    }

    private fun read(): History {
        val atomic = AtomicFile(file)
        val text = try {
            atomic.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (error: FileNotFoundException) {
            if (file.exists() || File(file.path + ".bak").exists()) throw error
            return History(0, linkedMapOf())
        }
        val json = JSONObject(text)
        val entries = json.getJSONArray("entries")
        val usage = linkedMapOf<ShortcutSearchKey, SearchUsage>()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            val key = ShortcutSearchKey(entry.getLong("user"), entry.getString("package"), entry.getString("id"))
            usage[key] = SearchUsage(entry.getLong("count"), entry.getLong("last"))
        }
        return History(json.getLong("sequence"), usage)
    }

    private fun write(history: History) {
        val entries = JSONArray()
        for ((key, usage) in history.usage) {
            entries.put(JSONObject().put("user", key.userSerial).put("package", key.packageName)
                .put("id", key.shortcutId).put("count", usage.count).put("last", usage.last))
        }
        val data = JSONObject().put("sequence", history.sequence).put("entries", entries).toString()
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(data.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (error: IOException) {
            atomic.failWrite(output)
            throw error
        }
    }

    companion object {
        internal const val MAX_ENTRIES = 256
        private const val TAG = "FeedShortcutHistory"
        private val executor = Executors.newSingleThreadExecutor()
        private val dispatcher = executor.asCoroutineDispatcher()
    }
}
