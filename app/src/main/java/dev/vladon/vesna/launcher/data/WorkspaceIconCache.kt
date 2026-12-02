package dev.vladon.vesna.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.drawerPreferenceKey
import java.io.File
import java.io.OutputStream
import org.json.JSONArray
import org.json.JSONObject

/** One cached tile: the key string, its label, and the artwork file name. */
internal data class IconCacheEntry(val key: String, val label: String, val file: String)

/**
 * Pure codec for the on-disk index. Corrupt input degrades to an empty list —
 * the cache is an accelerator, never a dependency (#293).
 */
internal object IconCacheCodec {
    fun format(entries: List<IconCacheEntry>): String =
        JSONArray().apply {
            entries.forEach { entry ->
                put(
                    JSONObject()
                        .put("k", entry.key)
                        .put("l", entry.label)
                        .put("f", entry.file)
                )
            }
        }.toString()

    fun parse(text: String): List<IconCacheEntry> = try {
        val array = JSONArray(text)
        List(array.length()) { index ->
            val entry = array.getJSONObject(index)
            IconCacheEntry(
                key = entry.optString("k"),
                label = entry.optString("l"),
                file = entry.optString("f"),
            )
        }.filter { it.key.isNotBlank() && it.file.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }
}

/**
 * Persists the saved-layout tiles' artwork and labels across launcher runs
 * (#293): the quick refresh seeds the workspace catalogue from this cache
 * before any launcher IPC, so the first cold-start frame already shows icons.
 * Only the saved-layout keys are cached (grid + dock, a few dozen tiles);
 * discovery replaces the catalogue right after, so stale entries self-heal.
 * Everything lives in filesDir/icon_cache — included in backup and device-to-device transfer by an explicit allowlist rule (ADR-BACKUP-1 revision, #295), so the first start after a restore already has the artwork.
 */
class WorkspaceIconCache(context: Context) {
    private val dir = File(context.filesDir, "icon_cache")
    // Staging files are not part of the backup-eligible cache directory.
    private val tempDir = context.noBackupFilesDir
    private val indexFile = File(dir, "index.json")
    private val resources = context.resources
    private val failedArtwork = HashSet<String>()

    /** Blocking; callers run off the main thread. Missing/corrupt cache → empty. */
    fun load(keys: Set<AppKey>): List<LauncherApp> {
        val entries = IconCacheCodec.parse(runCatching { indexFile.readText() }.getOrDefault(""))
        if (entries.isEmpty()) return emptyList()
        val byKey = entries.associateBy { it.key }
        return keys.mapNotNull { key ->
            if (key.shortcutId != null) return@mapNotNull null
            val entry = byKey[key.drawerPreferenceKey()] ?: return@mapNotNull null
            if (entry.file != artworkName(entry.key)) return@mapNotNull null
            val file = File(dir, entry.file)
            val bitmap = runCatching { android.graphics.BitmapFactory.decodeFile(file.path) }.getOrNull()
                ?: return@mapNotNull null
            LauncherApp(key, entry.label, BitmapDrawable(resources, bitmap))
        }
    }

    /** Blocking; callers run off the main thread. Layout-only saves reuse existing artwork. */
    @Synchronized
    fun save(apps: List<LauncherApp>, keys: Set<AppKey>, refreshArtwork: Boolean) {
        runCatching {
            dir.mkdirs()
            val savedKeys = keys.asSequence().filter { it.shortcutId == null }
                .map { it.drawerPreferenceKey() }.toSet()
            val entries = IconCacheCodec.parse(runCatching { indexFile.readText() }.getOrDefault(""))
                .filter { it.key in savedKeys && it.file == artworkName(it.key) && File(dir, it.file).isFile }
                .associateByTo(LinkedHashMap()) { it.key }

            val keptFiles = savedKeys.mapTo(HashSet()) { artworkName(it) }
            dir.listFiles()?.forEach { file ->
                if (file.isFile && LEGACY_ARTWORK.matches(file.name) && file.name !in keptFiles) {
                    runCatching { file.delete() }
                }
            }

            failedArtwork.retainAll(savedKeys)
            for (app in apps) {
                if (app.key !in keys || app.key.shortcutId != null) continue
                val icon = app.icon ?: continue
                val key = app.key.drawerPreferenceKey()
                val existing = entries[key]
                if (!refreshArtwork && existing != null && key !in failedArtwork) {
                    if (existing.label != app.label) entries[key] = existing.copy(label = app.label)
                    continue
                }
                val file = File(dir, artworkName(key))
                val written = runCatching {
                    val bitmap = checkNotNull(encode(icon))
                    writeAtomically(file) { output ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                    }
                }.isSuccess
                if (written) {
                    failedArtwork.remove(key)
                    entries[key] = IconCacheEntry(key, app.label, file.name)
                } else {
                    failedArtwork.add(key)
                }
            }
            if (runCatching {
                    writeAtomically(indexFile) { it.write(IconCacheCodec.format(entries.values.toList()).toByteArray(Charsets.UTF_8)) }
                }.isFailure
            ) {
                // An old index can still name removed apps when staging is unavailable.
                runCatching { indexFile.delete() }
            }
        }
    }

    private fun artworkName(key: String): String = key.replace('/', '_') + ".png"

    private inline fun writeAtomically(file: File, write: (OutputStream) -> Unit) {
        val temporary = File.createTempFile("workspace-icon-", ".tmp", tempDir)
        try {
            temporary.outputStream().use(write)
            check(temporary.renameTo(file))
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        // Legacy artwork names contain a user serial, Android package and component.
        val LEGACY_ARTWORK = Regex("""-?\d+_(?:android|[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+)_.+\.png""")
    }

    private fun encode(drawable: Drawable): Bitmap? = when (drawable) {
        is BitmapDrawable -> drawable.bitmap
        else -> {
            val width = drawable.intrinsicWidth.coerceIn(1, 512)
            val height = drawable.intrinsicHeight.coerceIn(1, 512)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, width, height)
            drawable.draw(canvas)
            bitmap
        }
    }
}
