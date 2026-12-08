package dev.vladon.vesna.launcher.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserManager
import android.util.Base64
import java.io.ByteArrayOutputStream

internal data class LegacyShortcut(
    val label: String,
    val intentUri: String,
    val icon: String?,
    val recipient: ComponentName,
    val sourceIdentity: ShortcutPackageIdentity,
    val recipientIdentity: ShortcutPackageIdentity
)

/** Legacy results have a real launch intent, not a platform shortcut ID. */
@Suppress("DEPRECATION")
internal fun readLegacyShortcut(context: Context, data: Intent, publisher: String, userSerial: Long): LegacyShortcut? {
    val users = context.getSystemService(UserManager::class.java) ?: return null
    if (users.getSerialNumberForUser(Process.myUserHandle()) != userSerial) return null
    return try {
        val target = data.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT) ?: return null
        val label = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (label.length > 1024 || !safeLegacyIntent(context, target)) return null
        val recipient = target.resolveActivity(context.packageManager) ?: return null
        val sourceIdentity = shortcutPackageIdentity(context, publisher) ?: return null
        val recipientIdentity = shortcutPackageIdentity(context, recipient.packageName) ?: return null
        // Intent URIs cannot represent parcelable, bundle, or array extras without losing data.
        val extras = target.extras
        if (extras != null) {
            if (extras.size() > 128) return null
            if (extras.keySet().any { key ->
                    if (key.length > 1024) true else when (val value = extras.get(key)) {
                        is String -> value.length > 8192
                        is Boolean, is Byte, is Char, is Double, is Float, is Int, is Long, is Short -> false
                        else -> true
                    }
                }) return null
        }
        val uri = Intent(target).setComponent(recipient).toUri(Intent.URI_INTENT_SCHEME)
        if (uri.length > 16384) return null
        val bitmap = data.getParcelableExtra<Bitmap>(Intent.EXTRA_SHORTCUT_ICON)
        val resource = data.getParcelableExtra<Intent.ShortcutIconResource>(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)
        val drawable = if (bitmap != null && bitmap.width in 1..2048 && bitmap.height in 1..2048 &&
            bitmap.allocationByteCount <= 4 * 1024 * 1024
        ) BitmapDrawable(context.resources, bitmap) else if (resource?.packageName == publisher) {
            loadBoundedResourceIcon(context, publisher, resource.resourceName)
        } else null
        LegacyShortcut(label, uri, drawable?.let(::encodeLegacyIcon), recipient, sourceIdentity, recipientIdentity)
    } catch (_: RuntimeException) {
        null // The result and its parcelables come from another application.
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

internal fun safeLegacyIntent(context: Context, intent: Intent): Boolean {
    val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
    if (intent.selector != null || intent.clipData != null || intent.flags and grants != 0 ||
        intent.data?.scheme == "file" || intent.component?.packageName == context.packageName ||
        intent.`package` == context.packageName
    ) return false
    val target = intent.resolveActivity(context.packageManager) ?: return false
    if (target.packageName == context.packageName) return false
    val info = try { context.packageManager.getActivityInfo(target, 0) } catch (_: PackageManager.NameNotFoundException) { return false }
    return info.exported && info.enabled && info.applicationInfo.enabled && info.permission == null
}

private fun loadBoundedResourceIcon(context: Context, publisher: String, resourceName: String): Drawable? {
    return try {
        val resources = context.packageManager.getResourcesForApplication(publisher)
        val id = resources.getIdentifier(resourceName, null, publisher)
        if (id == 0) return null
        if (resources.getResourcePackageName(id) != publisher) return null
        val bitmap = decodeBoundedLegacyResource { resources.openRawResource(id) } ?: return null
        BitmapDrawable(context.resources, bitmap)
    } catch (_: RuntimeException) {
        null
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: java.io.IOException) {
        null
    }
}

internal fun decodeBoundedLegacyResource(open: () -> java.io.InputStream): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BoundedLegacyInputStream(open()).use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return null
    var sample = 1
    while ((bounds.outWidth + sample - 1) / sample > 192 || (bounds.outHeight + sample - 1) / sample > 192) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inScaled = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = BoundedLegacyInputStream(open()).use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    return bitmap.takeIf { it.allocationByteCount <= 256 * 1024 }
}

private class BoundedLegacyInputStream(input: java.io.InputStream) : java.io.FilterInputStream(input) {
    private var remaining = 2L * 1024 * 1024

    override fun read(): Int {
        if (remaining == 0L) throw java.io.IOException("Resource stream limit exceeded")
        val value = `in`.read()
        if (value != -1) remaining--
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (off < 0 || len < 0 || off > b.size - len) throw IndexOutOfBoundsException()
        if (len == 0) return 0
        if (remaining == 0L) throw java.io.IOException("Resource stream limit exceeded")
        val count = `in`.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (count > 0) remaining -= count
        return count
    }

    override fun skip(n: Long): Long {
        if (n <= 0) return 0
        if (remaining == 0L) throw java.io.IOException("Resource stream limit exceeded")
        val count = `in`.skip(minOf(n, remaining))
        remaining -= count
        return count
    }
}

private fun encodeLegacyIcon(drawable: Drawable): String {
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val width = drawable.intrinsicWidth.coerceAtLeast(1)
    val height = drawable.intrinsicHeight.coerceAtLeast(1)
    val scale = minOf(96f / width, 96f / height)
    val w = (width * scale).toInt().coerceAtLeast(1)
    val h = (height * scale).toInt().coerceAtLeast(1)
    drawable.setBounds((96 - w) / 2, (96 - h) / 2, (96 + w) / 2, (96 + h) / 2)
    drawable.draw(canvas)
    val bytes = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
    return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
}

internal fun legacyIcon(context: Context, encoded: String?, fallback: Drawable?): Drawable? {
    if (encoded == null || encoded.length > 256 * 1024) return fallback
    return try {
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..512 || bounds.outHeight !in 1..512) return fallback
        var sample = 1
        while ((bounds.outWidth + sample - 1) / sample > 96 || (bounds.outHeight + sample - 1) / sample > 96) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.let { BitmapDrawable(context.resources, it) } ?: fallback
    } catch (_: IllegalArgumentException) {
        fallback
    }
}
