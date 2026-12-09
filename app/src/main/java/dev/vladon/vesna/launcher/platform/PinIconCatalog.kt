package dev.vladon.vesna.launcher.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserManager
import android.util.Xml
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

private const val MAX_PACK_XML_BYTES = 8 * 1024 * 1024
private const val MAX_PACK_ICONS = 25000
private val DRAWABLE_NAME_PATTERN = Regex("[a-z][a-z0-9_]*")

/** Only enumerate declared drawable catalogues or actual appfilter entries. */
internal fun packIconNames(context: Context, packageName: String): List<String> {
    val resources = try {
        context.packageManager.getResourcesForApplication(packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        return emptyList()
    } catch (_: SecurityException) {
        return emptyList()
    }
    fun parse(parser: XmlPullParser): List<String> = parsePackIconNames(parser) { raw, id ->
        try {
            val name = if (id != 0) resources.getResourceEntryName(id) else raw.removePrefix("@drawable/")
            name.takeIf {
                it.matches(DRAWABLE_NAME_PATTERN) && resources.getIdentifier(it, "drawable", packageName) != 0
            }
        } catch (_: Resources.NotFoundException) {
            null
        }
    }
    fun asset(name: String): List<String>? = try {
        resources.assets.open(name).use { stream ->
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            parser.setInput(PackLimitStream(stream), "UTF-8")
            parse(parser).takeIf { it.isNotEmpty() }
        }
    } catch (_: IOException) {
        null
    } catch (_: XmlPullParserException) {
        null
    } catch (_: Resources.NotFoundException) {
        null
    }
    fun xml(name: String): List<String>? {
        val id = resources.getIdentifier(name, "xml", packageName)
        if (id == 0) return null
        return try {
            resources.getXml(id).use { parse(it).takeIf { names -> names.isNotEmpty() } }
        } catch (_: Resources.NotFoundException) {
            null
        } catch (_: XmlPullParserException) {
            null
        } catch (_: IOException) {
            null
        }
    }
    return asset("drawable.xml") ?: xml("drawable") ?: asset("appfilter.xml") ?: xml("appfilter") ?: emptyList()
}

internal fun parsePackIconNames(parser: XmlPullParser, resolve: (String, Int) -> String?): List<String> {
    val names = LinkedHashSet<String>()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
        val index = (0 until parser.attributeCount).firstOrNull { parser.getAttributeName(it) == "drawable" } ?: continue
        val raw = parser.getAttributeValue(index) ?: continue
        val id = (parser as? XmlResourceParser)?.getAttributeResourceValue(index, 0) ?: 0
        val name = resolve(raw, id) ?: continue
        names.add(name)
        if (names.size == MAX_PACK_ICONS) break
    }
    return names.toList()
}

private class PackLimitStream(input: InputStream) : FilterInputStream(input) {
    private var remaining = MAX_PACK_XML_BYTES
    override fun read(): Int {
        val value = super.read()
        if (value >= 0 && --remaining < 0) throw IOException("Icon catalogue exceeds size limit")
        return value
    }
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        val count = super.read(bytes, offset, minOf(length, remaining + 1))
        if (count > 0) {
            remaining -= count
            if (remaining < 0) throw IOException("Icon catalogue exceeds size limit")
        }
        return count
    }
    override fun skip(n: Long): Long {
        if (n <= 0) return 0
        val count = super.skip(minOf(n, remaining.toLong() + 1))
        remaining -= count.toInt()
        if (remaining < 0) throw IOException("Icon catalogue exceeds size limit")
        return count
    }
}

internal fun personalIconApps(context: Context): List<LauncherApp> {
    return try {
        val launcher = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val users = context.getSystemService(UserManager::class.java) ?: return emptyList()
        val serial = users.getSerialNumberForUser(Process.myUserHandle())
        if (serial < 0) return emptyList()
        launcher.getActivityList(null, Process.myUserHandle())
            .map { activity ->
                val component = activity.componentName
                LauncherApp(
                    AppKey(component.packageName, component.className, serial),
                    activity.label.toString().ifBlank { component.packageName }
                )
            }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    } catch (_: SecurityException) {
        emptyList()
    } catch (_: IllegalStateException) {
        emptyList()
    }
}

/** Fetch the personal system activity artwork, not the globally selected icon pack. */
internal fun personalActivityIcon(context: Context, packageName: String, className: String): Drawable? {
    return try {
        val launcher = context.getSystemService(LauncherApps::class.java) ?: return null
        launcher.getActivityList(packageName, Process.myUserHandle())
            .firstOrNull { it.componentName == ComponentName(packageName, className) }
            ?.getBadgedIcon(context.resources.displayMetrics.densityDpi)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}
