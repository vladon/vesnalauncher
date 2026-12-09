package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.UserManager
import android.util.LruCache
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.parsePinIconOverride
import java.util.Base64

/** The cache is tied to one catalogue revision, including package changes. */
internal class PinIconArtwork(private val context: Context) {
    private val users = context.getSystemService(UserManager::class.java)
    private val cache = object : LruCache<String, Drawable>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Drawable): Int =
            ((value as? BitmapDrawable)?.bitmap?.allocationByteCount ?: 64 * 1024).coerceAtLeast(1)
    }

    private val unavailable = HashSet<String>()

    fun clear() {
        cache.evictAll()
        unavailable.clear()
    }

    fun resolve(encoded: String, userSerial: Long): Drawable? {
        val cacheKey = "$userSerial:$encoded"
        val profile = try {
            users.getUserForSerialNumber(userSerial)
        } catch (_: SecurityException) {
            return null
        } catch (_: IllegalStateException) {
            return null
        } ?: return null
        fun available(): Boolean = try {
            users.isUserUnlocked(profile) && !users.isQuietModeEnabled(profile)
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
        if (!available()) return null
        cache.get(cacheKey)?.let { return it }
        if (cacheKey in unavailable) return null
        val choice = parsePinIconOverride(encoded) ?: run {
            unavailable.add(cacheKey)
            return null
        }
        val drawable = when (choice) {
            is PinIconOverride.BuiltIn -> builtInIcon(context, choice.name)
            is PinIconOverride.Image -> {
                val bytes = Base64.getDecoder().decode(choice.base64)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { BitmapDrawable(context.resources, it) }
            }
            is PinIconOverride.App -> personalActivityIcon(context, choice.packageName, choice.className)
            is PinIconOverride.Pack -> packDrawable(context, choice.packageName, choice.drawableName)
        } ?: run {
            unavailable.add(cacheKey)
            return null
        }
        if (!available()) return null
        val badged = try {
            context.packageManager.getUserBadgedIcon(drawable, profile)
        } catch (_: SecurityException) {
            return null
        } catch (_: IllegalStateException) {
            return null
        }
        cache.put(cacheKey, badged)
        return badged
    }
}

internal fun packDrawable(context: Context, packageName: String, name: String): Drawable? {
    return try {
    val resources = context.packageManager.getResourcesForApplication(packageName)
    val id = resources.getIdentifier(name, "drawable", packageName)
    if (id == 0) return null
    val value = android.util.TypedValue()
    resources.getValue(id, value, true)
    val path = value.string?.toString()?.lowercase(java.util.Locale.ROOT) ?: return null
    when {
        path.endsWith(".png") || path.endsWith(".webp") ||
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resources.openRawResource(id).use { BitmapFactory.decodeStream(it, null, bounds) }
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width !in 1..16384 || height !in 1..16384 ||
                width.toLong() * height > 64L * 1024 * 1024) return null
            var sample = 1
            while ((width + sample - 1) / sample > 192 || (height + sample - 1) / sample > 192) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false }
            val bitmap = resources.openRawResource(id).use { BitmapFactory.decodeStream(it, null, options) }
                ?: return null
            if (bitmap.width > 192 || bitmap.height > 192 || bitmap.allocationByteCount > 192 * 192 * 4) {
                bitmap.recycle()
                return null
            }
            BitmapDrawable(context.resources, bitmap)
        }
        path.endsWith(".xml") -> boundedPackXml(context, resources, id)
        else -> null
    }
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: Resources.NotFoundException) {
    null
} catch (_: SecurityException) {
    null
} catch (_: java.io.IOException) {
    null
} catch (_: org.xmlpull.v1.XmlPullParserException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: android.view.InflateException) {
    null
}
}

/** Original, selectable illustrations of the ten observed legacy icon categories. */
internal fun builtInIcon(context: Context, name: String): Drawable? {
    if (name !in dev.vladon.vesna.launcher.data.BUILT_IN_ICON_NAMES) return null
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun color(value: Long) { p.color = value.toInt(); p.style = Paint.Style.FILL; p.strokeWidth = 1f }
    fun circle(x: Float, y: Float, r: Float, value: Long) { color(value); canvas.drawCircle(x, y, r, p) }
    fun box(l: Float, t: Float, r: Float, b: Float, radius: Float, value: Long) {
        color(value); canvas.drawRoundRect(l, t, r, b, radius, radius, p)
    }
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, value: Long) {
        color(value); p.style = Paint.Style.STROKE; p.strokeWidth = width; p.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x1, y1, x2, y2, p); p.style = Paint.Style.FILL
    }
    fun path(value: Long, vararg xy: Float) {
        color(value); val shape = Path(); shape.moveTo(xy[0], xy[1]); var i = 2
        while (i < xy.size) { shape.lineTo(xy[i], xy[i + 1]); i += 2 }; shape.close(); canvas.drawPath(shape, p)
    }
    when (name) {
        "mail" -> {
            circle(48f, 48f, 45f, 0xffe91e63); path(0xffffffff, 23f, 28f, 48f, 50f, 73f, 28f, 73f, 68f, 23f, 68f)
            path(0xfff48fb1, 23f, 28f, 48f, 50f, 73f, 28f, 73f, 39f, 48f, 61f, 23f, 39f)
        }
        "calculator" -> {
            box(9f, 9f, 85f, 87f, 8f, 0xff607d8b); line(21f, 29f, 37f, 29f, 4f, 0xffeeeeee)
            line(21f, 63f, 37f, 63f, 4f, 0xffeeeeee); line(29f, 55f, 29f, 71f, 4f, 0xffeeeeee)
            line(56f, 23f, 69f, 36f, 4f, 0xffeeeeee); line(69f, 23f, 56f, 36f, 4f, 0xffeeeeee)
            circle(68f, 67f, 24f, 0xff00d7a3); line(59f, 63f, 77f, 63f, 3f, 0xffffffff); line(59f, 70f, 77f, 70f, 3f, 0xffffffff)
        }
        "clock" -> {
            circle(48f, 48f, 45f, 0xffb0bec5); circle(48f, 48f, 39f, 0xff7986cb)
            line(48f, 48f, 48f, 19f, 3f, 0xffffffff); line(48f, 48f, 71f, 60f, 3f, 0xffffffff); line(48f, 48f, 27f, 60f, 3f, 0xffffffff)
        }
        "contacts" -> {
            box(9f, 8f, 87f, 88f, 9f, 0xff0277bd); box(16f, 15f, 80f, 81f, 6f, 0xff03a9f4)
            circle(48f, 38f, 11f, 0xffe1f5fe); box(28f, 55f, 68f, 73f, 9f, 0xffe1f5fe)
        }
        "downloads" -> {
            circle(48f, 48f, 45f, 0xff03a9f4); path(0xffffffff, 41f, 20f, 55f, 20f, 55f, 47f, 68f, 47f, 48f, 68f, 28f, 47f, 41f, 47f)
            box(28f, 73f, 68f, 78f, 2f, 0xffe1f5fe)
        }
        "email" -> {
            box(4f, 28f, 92f, 85f, 6f, 0xffffc107); path(0xffffe082, 4f, 33f, 48f, 62f, 92f, 33f)
            box(18f, 12f, 78f, 60f, 5f, 0xffeeeeee); color(0xff757575); p.textSize = 33f; p.textAlign = Paint.Align.CENTER; canvas.drawText("@", 48f, 46f, p)
            path(0xffffca28, 4f, 38f, 48f, 69f, 92f, 38f, 92f, 85f, 4f, 85f)
        }
        "phone" -> path(0xff03a9f4, 18f, 8f, 34f, 8f, 39f, 30f, 29f, 38f, 39f, 53f, 55f, 65f, 64f, 54f, 86f, 61f, 86f, 79f, 76f, 87f, 61f, 83f, 42f, 72f, 25f, 56f, 13f, 37f, 10f, 20f)
        "settings" -> {
            color(0xff607d8b); for (angle in 0 until 360 step 45) { canvas.save(); canvas.rotate(angle.toFloat(), 48f, 48f); canvas.drawRoundRect(40f, 3f, 56f, 27f, 3f, 3f, p); canvas.restore() }
            circle(48f, 48f, 34f, 0xff607d8b); circle(48f, 48f, 22f, 0xff263e43); circle(48f, 48f, 15f, 0xff80cbc4); circle(48f, 48f, 10f, 0xffb2dfdb)
        }
        "messages" -> {
            box(10f, 12f, 84f, 73f, 6f, 0xffeceff1); path(0xffb0bec5, 20f, 65f, 20f, 86f, 42f, 65f)
            box(4f, 30f, 76f, 80f, 5f, 0xff03a9f4); line(19f, 45f, 59f, 45f, 4f, 0xffffffff); line(19f, 57f, 49f, 57f, 4f, 0xffffffff)
        }
        "chat" -> {
            box(10f, 12f, 84f, 71f, 6f, 0xffeceff1); path(0xffb0bec5, 20f, 65f, 20f, 86f, 42f, 65f)
            box(4f, 30f, 76f, 80f, 5f, 0xff8bc34a); circle(26f, 49f, 4f, 0xffffffff); circle(55f, 49f, 4f, 0xffffffff)
            line(28f, 64f, 53f, 64f, 4f, 0xffffffff)
        }
    }
    return BitmapDrawable(context.resources, bitmap)
}
