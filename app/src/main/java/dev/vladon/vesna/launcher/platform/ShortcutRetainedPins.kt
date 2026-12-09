package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Platform pins not represented by this launcher's current layout, feed or undo records. */
internal class ShortcutRetainedPins(context: Context, filename: String = "retained-shortcut-pins.json") {
    private val file = AtomicFile(File(context.noBackupFilesDir, filename))

    fun ids(publisher: ShortcutPublisher): Set<String>? {
        val entries = read() ?: return null
        return entries[publisher].orEmpty()
    }

    fun entry(publisher: ShortcutPublisher): Pair<Boolean, Set<String>>? {
        val entries = read() ?: return null
        return entries.containsKey(publisher) to entries[publisher].orEmpty()
    }

    fun replace(publisher: ShortcutPublisher, ids: Set<String>): Boolean {
        val entries = read() ?: return false
        if (entries[publisher] == ids) return true
        entries[publisher] = ids
        return write(entries)
    }

    fun retain(publisher: ShortcutPublisher, ids: Set<String>): Boolean {
        if (ids.isEmpty()) return read() != null
        val entries = read() ?: return false
        val previous = entries[publisher].orEmpty()
        if (previous.containsAll(ids)) return true
        entries[publisher] = previous + ids
        return write(entries)
    }

    fun forget(publisher: ShortcutPublisher): Boolean {
        val entries = read() ?: return false
        if (entries.remove(publisher) == null) return true
        return write(entries)
    }

    private fun write(entries: Map<ShortcutPublisher, Set<String>>): Boolean {
        val array = JSONArray()
        for ((key, values) in entries) {
            array.put(JSONObject().put("package", key.packageName).put("user", key.userSerial)
                .put("ids", JSONArray(values.toList())))
        }
        var stream: java.io.FileOutputStream? = null
        return try {
            stream = file.startWrite()
            stream.write(array.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
            true
        } catch (_: IOException) {
            if (stream != null) file.failWrite(stream)
            false
        }
    }

    private fun read(): MutableMap<ShortcutPublisher, Set<String>>? {
        if (!file.baseFile.exists()) return mutableMapOf()
        if (file.baseFile.length() > 1024 * 1024) return null
        return try {
            val array = JSONArray(file.readFully().toString(Charsets.UTF_8))
            val result = mutableMapOf<ShortcutPublisher, Set<String>>()
            for (index in 0 until array.length()) {
                val entry = array.getJSONObject(index)
                val packageName = entry.getString("package").takeIf { it.isNotBlank() } ?: return null
                val serial = entry.getLong("user").takeIf { it >= 0 } ?: return null
                val publisher = ShortcutPublisher(packageName, serial)
                if (publisher in result) return null
                val values = entry.getJSONArray("ids")
                val ids = buildSet {
                    for (item in 0 until values.length()) {
                        val id = values.get(item) as? String ?: return null
                        if (id.isEmpty()) return null
                        add(id)
                    }
                }
                result[publisher] = ids
            }
            result
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }
}
