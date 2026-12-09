package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import java.io.Reader
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** One installed icon pack discoverable through the ADW theme action. */
internal data class IconPackInfo(val packageName: String, val label: String)

/**
 * Serves artwork from an installed icon pack in the documented ADW format, which
 * Arcticons and other CandyBar packs follow: a launchable activity declaring the
 * `org.adw.launcher.THEMES` action, plus `assets/appfilter.xml` mapping
 * `ComponentInfo{package/class}` entries to drawable resource names inside the
 * pack package. A component the pack does not cover resolves to null, so the
 * caller falls back to system artwork.
 *
 * All lookups must be off the main thread; [LauncherAppsAppDiscovery.discover] callers already run on IO.
 */
internal class IconPackResolver(context: Context, private val appearance: AppearancePreferences) {

    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager

    private val cache = IconPackCache(::loadPack)

    private class PackResources(
        val resources: Resources,
        val components: Map<String, String>,
        val drawableIds: HashMap<String, Int> = HashMap(),
    )

    /** Refreshes the selected pack's version at the start of a discovery pass. */
    fun refreshSelectedPack() {
        val pack = appearance.iconPack
        val info = if (pack == AppearancePreferences.SYSTEM_ICON_PACK) null else try {
            packageManager.getPackageInfo(pack, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        }
        cache.prepare(pack, info?.lastUpdateTime, info?.applicationInfo?.publicSourceDir)
    }

    /** Installed, visible packs sorted by label for a stable settings list. */
    fun installedPacks(): List<IconPackInfo> {
        val intent = Intent(THEME_ACTION).addCategory(Intent.CATEGORY_DEFAULT)
        val packs = try {
            packageManager.queryIntentActivities(intent, 0)
        } catch (_: Exception) {
            emptyList()
        }
        return packs.mapNotNull { info ->
            val label = info.loadLabel(packageManager).toString()
            if (label.isBlank()) null else IconPackInfo(info.activityInfo.packageName, label)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    /**
     * The selected pack's artwork for a launchable activity, or null when the
     * user chose system icons, the pack is missing, or the pack does not cover
     * the component. The caller badges work-profile artwork itself.
     */
    fun selectedDrawableFor(appPackage: String, activityClass: String, densityDpi: Int): Drawable? {
        val pack = appearance.iconPack
        if (pack == AppearancePreferences.SYSTEM_ICON_PACK) return null
        val packData = packResources(pack) ?: return null
        val resources = packData.resources
        val drawableName = packData.components["$appPackage/$activityClass"] ?: return null
        val resId = synchronized(packData.drawableIds) { packData.drawableIds.getOrPut(drawableName) {
            resources.getIdentifier(drawableName, "drawable", pack)
        } }
        if (resId <= 0) return null
        return try {
            resources.getDrawableForDensity(resId, densityDpi, null)
        } catch (_: Resources.NotFoundException) {
            synchronized(packData.drawableIds) { packData.drawableIds.remove(drawableName) }
            null
        } catch (_: Exception) {
            null
        }
    }

    /** Loads the pack's resources and component map for the selected package and its checked update time. */
    private fun packResources(pack: String): PackResources? = cache.getOrLoad(pack)

    private fun loadPack(pack: String): PackResources? =
        try {
            val resources = packageManager.getResourcesForApplication(pack)
            val componentMap = resources.assets.open(APPFILTER_ASSET).bufferedReader().use {
                parseAppfilter(it)
            }
            PackResources(resources, componentMap)
        } catch (_: Exception) {
            null
        }

    private companion object {
        const val THEME_ACTION = "org.adw.launcher.THEMES"
        const val APPFILTER_ASSET = "appfilter.xml"
    }
}

internal class IconPackCache<T : Any>(private val load: (String) -> T?) {
    private var packageName: String? = null
    private var updateTime: Long? = null
    private var sourceDir: String? = null
    private var value: T? = null

    @Synchronized
    fun prepare(pack: String, updateTime: Long?, sourceDir: String? = null) {
        if (packageName != pack || this.updateTime != updateTime || this.sourceDir != sourceDir || updateTime == null) {
            value = null
        }
        packageName = pack
        this.updateTime = updateTime
        this.sourceDir = sourceDir
    }

    @Synchronized
    fun getOrLoad(pack: String): T? {
        if (packageName != pack) {
            packageName = pack
            updateTime = null
            sourceDir = null
            value = null
        }
        return value ?: load(pack)?.also { value = it }
    }
}

/** Parses appfilter items, discarding the entire map if the XML is malformed. */
internal fun parseAppfilter(reader: Reader): Map<String, String> {
    val map = HashMap<String, String>()
    val handler = object : DefaultHandler2() {
        override fun startDTD(name: String?, publicId: String?, systemId: String?) {
            throw SAXException("DTDs are not permitted")
        }

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            if (qName != "item") return
            val component = attributes.getValue("component") ?: return
            val drawable = attributes.getValue("drawable") ?: return
            val prefix = "ComponentInfo{"
            if (!component.startsWith(prefix) || !component.endsWith('}')) return
            val subject = component.substring(prefix.length, component.length - 1)
            val slash = subject.indexOf('/')
            if (slash <= 0 || slash == subject.lastIndex || subject.indexOf('/', slash + 1) >= 0) return
            val pkg = subject.substring(0, slash)
            val cls = subject.substring(slash + 1)
            if (!isDottedComponentName(pkg)) return
            val normalizedClass = if (cls.startsWith('.')) pkg + cls else cls
            if (!isDottedComponentName(normalizedClass)) return
            if (drawable.isEmpty() || drawable.any { it !in 'a'..'z' && it !in '0'..'9' && it != '_' }) return
            map.putIfAbsent("$pkg/$normalizedClass", drawable)
        }
    }
    return try {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        val parser = factory.newSAXParser()
        parser.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        parser.parse(InputSource(reader), handler)
        map
    } catch (_: SAXException) {
        emptyMap()
    }
}

/** Checks dot-separated component names; DEX names need not be valid Java source identifiers. */
private fun isDottedComponentName(value: String): Boolean {
    var atStart = true
    var index = 0
    while (index < value.length) {
        val codePoint = Character.codePointAt(value, index)
        if (codePoint == '.'.code) {
            if (atStart) return false
            atStart = true
        } else {
            if (!Character.isJavaIdentifierPart(codePoint) && codePoint != '-'.code) return false
            atStart = false
        }
        index += Character.charCount(codePoint)
    }
    return !atStart
}

/** Convenience overload for in-memory fixtures. */
internal fun parseAppfilter(xml: String): Map<String, String> = parseAppfilter(xml.reader())
