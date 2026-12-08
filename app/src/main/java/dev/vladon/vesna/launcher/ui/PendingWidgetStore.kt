package dev.vladon.vesna.launcher.ui

import android.content.ComponentName
import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import org.json.JSONException
import org.json.JSONObject

internal data class PendingWidget(
    val id: Int,
    val provider: ComponentName,
    val userSerial: Long,
    val pageId: Long,
    val cell: Int,
    val spanX: Int,
    val spanY: Int,
    val configuring: Boolean,
    val committing: Boolean = false,
)

internal class PendingWidgetStore(file: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "pending_widget.json"))

    private val file = AtomicFile(file)

    fun read(): PendingWidget? {
        val json = try {
            JSONObject(file.openRead().bufferedReader().use { it.readText() })
        } catch (_: FileNotFoundException) {
            return null
        } catch (_: JSONException) {
            return null
        }
        return try {
            val provider = ComponentName.unflattenFromString(json.getString("provider")) ?: return null
            PendingWidget(
                id = json.getInt("id"),
                provider = provider,
                userSerial = json.getLong("userSerial"),
                pageId = json.getLong("pageId"),
                cell = json.getInt("cell"),
                spanX = json.getInt("spanX"),
                spanY = json.getInt("spanY"),
                configuring = json.getBoolean("configuring"),
                committing = json.getBoolean("committing"),
            ).takeIf { it.id > 0 }
        } catch (_: JSONException) {
            null
        }
    }

    fun write(pending: PendingWidget?) {
        if (pending == null) {
            file.delete()
            return
        }
        val json = JSONObject()
            .put("id", pending.id)
            .put("provider", pending.provider.flattenToString())
            .put("userSerial", pending.userSerial)
            .put("pageId", pending.pageId)
            .put("cell", pending.cell)
            .put("spanX", pending.spanX)
            .put("spanY", pending.spanY)
            .put("configuring", pending.configuring)
            .put("committing", pending.committing)
        val stream = file.startWrite()
        try {
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }
}
