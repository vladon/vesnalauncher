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
    private val indexFile = File(dir, "index.json")
    private val resources = context.resources

    /** Blocking; callers run off the main thread. Missing/corrupt cache → empty. */
    fun load(keys: Set<AppKey>): List<LauncherApp> {
        val entries = IconCacheCodec.parse(runCatching { indexFile.readText() }.getOrDefault(""))
        if (entries.isEmpty()) return emptyList()
        val byKey = entries.associateBy { it.key }
        return keys.mapNotNull { key ->
            val entry = byKey[key.drawerPreferenceKey()] ?: return@mapNotNull null
            val file = File(dir, entry.file)
            val bitmap = runCatching { android.graphics.BitmapFactory.decodeFile(file.path) }.getOrNull()
                ?: return@mapNotNull null
            LauncherApp(key, entry.label, BitmapDrawable(resources, bitmap))
        }
    }

    /** Blocking; callers run off the main thread. Best effort — failures never propagate. */
    fun save(apps: List<LauncherApp>, keys: Set<AppKey>) {
        runCatching {
            dir.mkdirs()
            val kept = apps.filter { it.key in keys && it.icon != null }
            val entries = kept.map { app ->
                val key = app.key.drawerPreferenceKey()
                val file = File(dir, key.replace('/', '_') + ".png")
                encode(app.icon ?: return@map null)?.compress(Bitmap.CompressFormat.PNG, 100, file.outputStream())
                IconCacheEntry(key, app.label, file.name)
            }.filterNotNull()
            indexFile.writeText(IconCacheCodec.format(entries))
        }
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
