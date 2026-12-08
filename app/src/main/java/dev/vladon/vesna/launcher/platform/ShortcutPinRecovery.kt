package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

internal data class PendingShortcutPinRecovery(
    val publisher: ShortcutPublisher,
    val token: String,
    val previousIds: Set<String>,
)

/** Kept out of backups: this journal describes one local Android pin-set transaction. */
internal class ShortcutPinRecovery(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "configured-shortcut-pin.json"))

    fun exists(): Boolean = file.baseFile.exists()

    fun write(pending: PendingShortcutPinRecovery): Boolean {
        if (exists()) return false
        val data = JSONObject().put("package", pending.publisher.packageName)
            .put("user", pending.publisher.userSerial).put("token", pending.token)
            .put("ids", JSONArray(pending.previousIds.toList())).toString().toByteArray(Charsets.UTF_8)
        var stream: java.io.FileOutputStream? = null
        return try {
            stream = file.startWrite()
            stream.write(data)
            file.finishWrite(stream)
            true
        } catch (_: IOException) {
            if (stream != null) file.failWrite(stream)
            false
        }
    }

    fun read(): PendingShortcutPinRecovery? {
        if (!exists() || file.baseFile.length() > 1024 * 1024) return null
        return try {
            val json = JSONObject(file.readFully().toString(Charsets.UTF_8))
            val packageName = json.getString("package").takeIf { it.isNotBlank() } ?: return null
            val serial = json.getLong("user").takeIf { it >= 0 } ?: return null
            val token = json.getString("token").takeIf { it.isNotBlank() } ?: return null
            val ids = json.getJSONArray("ids")
            val previous = buildSet {
                for (index in 0 until ids.length()) {
                    val id = ids.get(index) as? String ?: return null
                    if (id.isEmpty()) return null
                    add(id)
                }
            }
            PendingShortcutPinRecovery(ShortcutPublisher(packageName, serial), token, previous)
        } catch (_: IOException) {
            null
        } catch (_: org.json.JSONException) {
            null
        }
    }

    fun clear(): Boolean {
        file.delete()
        return !exists()
    }
}
