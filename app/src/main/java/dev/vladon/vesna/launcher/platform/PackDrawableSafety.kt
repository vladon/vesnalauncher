package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import java.util.Locale
import org.xmlpull.v1.XmlPullParser

private val SAFE_ROOTS = setOf("vector", "shape", "adaptive-icon", "layer-list", "selector", "inset", "scale", "rotate", "bitmap", "ripple", "gradient")
private const val MAX_XML_EVENTS = 4096
private const val MAX_NESTED_PIXELS = 512L * 512

/** Validate nested raster sizes before Android inflates composite pack artwork. */
internal fun boundedPackXml(context: Context, resources: Resources, id: Int): Drawable? {
    val complete = HashSet<Int>()
    val active = HashSet<Int>()
    var events = 0
    var pixels = 0L
    fun safe(resourceId: Int, depth: Int): Boolean {
        if (resourceId in complete) return true
        if (depth > 16 || !active.add(resourceId)) return false
        try {
            val value = TypedValue()
            resources.getValue(resourceId, value, true)
            val path = value.string?.toString()?.lowercase(Locale.ROOT) ?: return false
            if (path.endsWith(".png") || path.endsWith(".webp") || path.endsWith(".jpg") || path.endsWith(".jpeg")) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resources.openRawResource(resourceId).use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth !in 1..512 || bounds.outHeight !in 1..512) return false
                pixels += bounds.outWidth.toLong() * bounds.outHeight
                if (pixels > MAX_NESTED_PIXELS) return false
            } else if (path.endsWith(".xml")) {
                resources.getXml(resourceId).use { parser ->
                    var rootSeen = false
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        if (++events > MAX_XML_EVENTS) return false
                        if (parser.eventType != XmlPullParser.START_TAG) continue
                        if (!rootSeen) {
                            if (parser.name !in SAFE_ROOTS) return false
                            rootSeen = true
                        }
                        for (index in 0 until parser.attributeCount) {
                            val ref = parser.getAttributeResourceValue(index, 0)
                            if (ref == 0) continue
                            val type = resources.getResourceTypeName(ref)
                            if ((type == "drawable" || type == "mipmap") && !safe(ref, depth + 1)) return false
                        }
                    }
                    if (!rootSeen) return false
                }
            } else return false
            complete.add(resourceId)
            return true
        } finally {
            active.remove(resourceId)
        }
    }
    if (!safe(id, 0)) return null
    val source = resources.getDrawableForDensity(id, android.util.DisplayMetrics.DENSITY_DEFAULT, null) ?: return null
    val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
    var completeDraw = false
    try {
        source.setBounds(0, 0, bitmap.width, bitmap.height)
        source.draw(Canvas(bitmap))
        val drawable = BitmapDrawable(context.resources, bitmap)
        completeDraw = true
        return drawable
    } finally {
        if (!completeDraw) bitmap.recycle()
    }
}
