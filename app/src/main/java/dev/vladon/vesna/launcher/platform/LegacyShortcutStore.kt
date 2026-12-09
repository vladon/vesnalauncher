package dev.vladon.vesna.launcher.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.UserManager
import android.util.AtomicFile
import dev.vladon.vesna.launcher.apps.AppKey
import java.io.File
import java.io.IOException
import java.net.URISyntaxException
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Private, device-local shortcut data is deliberately excluded from Android and layout backups. */
internal class LegacyShortcutStore(private val context: Context) {
    private val directory = File(context.noBackupFilesDir, "legacy-shortcuts")
    private val active = mutableSetOf<String>()
    private val lock = Any()

    fun prepare(key: AppKey, shortcut: LegacyShortcut): Boolean = synchronized(lock) {
        val id = validId(key.legacyId) ?: return@synchronized false
        if (!directory.exists() && !directory.mkdirs()) return@synchronized false
        val file = AtomicFile(File(directory, "$id.json"))
        if (file.baseFile.exists() || !active.add(id)) return@synchronized false
        val json = JSONObject().put("package", key.packageName).put("class", key.className)
            .put("user", key.userSerial).put("id", id).put("label", shortcut.label)
            .put("intent", shortcut.intentUri).putOpt("icon", shortcut.icon)
            .put("recipient", shortcut.recipient.flattenToString())
            .put("sourceIdentity", identityJson(shortcut.sourceIdentity))
            .put("recipientIdentity", identityJson(shortcut.recipientIdentity))
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_FILE_BYTES) {
            active.remove(id)
            return@synchronized false
        }
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(bytes)
            file.finishWrite(stream)
            true
        } catch (_: IOException) {
            if (stream != null) file.failWrite(stream)
            active.remove(id)
            false
        }
    }

    fun finish(key: AppKey, committed: Boolean) = synchronized(lock) {
        val id = validId(key.legacyId) ?: return@synchronized
        if (!committed) AtomicFile(File(directory, "$id.json")).delete()
        active.remove(id)
    }

    /** Call while the repository mutation lock protects the supplied live IDs. */
    fun prune(liveIds: Set<String>) = synchronized(lock) {
        directory.listFiles()?.forEach { file ->
            val id = file.name.removeSuffix(".json")
            if (file.name == "$id.json" && validId(id) != null && id !in liveIds && id !in active) {
                AtomicFile(file).delete()
            }
        }
    }

    fun load(key: AppKey): LegacyShortcut? {
        val id = validId(key.legacyId) ?: return null
        val users = context.getSystemService(UserManager::class.java) ?: return null
        if (users.getSerialNumberForUser(Process.myUserHandle()) != key.userSerial) return null
        val file = AtomicFile(File(directory, "$id.json"))
        if (!file.baseFile.exists() || file.baseFile.length() > MAX_FILE_BYTES) return null
        return try {
            val json = file.openRead().use { input ->
                val size = input.channel.size()
                if (size !in 0..MAX_FILE_BYTES.toLong()) return null
                val buffer = ByteArray(size.toInt() + 1)
                var count = 0
                while (count < buffer.size) {
                    val read = input.read(buffer, count, buffer.size - count)
                    if (read == -1) break
                    count += read
                }
                if (count.toLong() != size) return null
                JSONObject(String(buffer, 0, count, Charsets.UTF_8))
            }
            if (json.getString("package") != key.packageName || json.getString("class") != key.className ||
                json.getLong("user") != key.userSerial || json.getString("id") != id
            ) return null
            val label = json.getString("label").takeIf { it.isNotBlank() && it.length <= 1024 } ?: return null
            val uri = json.getString("intent").takeIf { it.length <= 16384 } ?: return null
            val icon = if (json.has("icon")) json.getString("icon").takeIf { it.length <= MAX_ICON_CHARS } ?: return null else null
            val recipient = ComponentName.unflattenFromString(json.getString("recipient")) ?: return null
            val sourceIdentity = parseIdentity(json.getJSONObject("sourceIdentity")) ?: return null
            val recipientIdentity = parseIdentity(json.getJSONObject("recipientIdentity")) ?: return null
            if (!shortcutIdentityStillMatches(context, key.packageName, sourceIdentity) ||
                !shortcutIdentityStillMatches(context, recipient.packageName, recipientIdentity)
            ) return null
            val target = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
            if (target.component != recipient || !safeLegacyIntent(context, target)) return null
            LegacyShortcut(label, uri, icon, recipient, sourceIdentity, recipientIdentity)
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: URISyntaxException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun identityJson(identity: ShortcutPackageIdentity) = JSONObject()
        .put("installTime", identity.installTime).put("signers", JSONArray(identity.signers))

    private fun parseIdentity(json: JSONObject): ShortcutPackageIdentity? {
        val time = json.getLong("installTime")
        val array = json.getJSONArray("signers")
        if (time < 0 || array.length() !in 1..16) return null
        val signers = List(array.length()) { array.getString(it) }
        if (signers.any { it.length != 64 || it.any { c -> c !in '0'..'9' && c !in 'a'..'f' } } ||
            signers != signers.sorted() || signers.distinct().size != signers.size
        ) return null
        return ShortcutPackageIdentity(time, signers)
    }

    private fun validId(id: String?): String? = try {
        id?.takeIf { UUID.fromString(it).toString() == it }
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val MAX_FILE_BYTES = 96 * 1024
        const val MAX_ICON_CHARS = 64 * 1024
    }
}
