package dev.vladon.vesna.launcher.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The documented ADW appfilter mapping contract, verified against Arcticons. */
class IconPackResolverTest {

    @Test
    fun `parses component entries into package-class keys`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <resources>
                <!-- #C-pla -->
                <item component="ComponentInfo{li.yapp.appAF4B724D/li.yapp.sdk.YLSplashActivity}" drawable="c_pla"/>
                <item component="ComponentInfo{com.android.chrome/com.android.chrome.Main}" drawable="google_chrome"/>
            </resources>
        """.trimIndent()

        val map = parseAppfilter(xml)

        assertEquals(
            mapOf(
                "li.yapp.appAF4B724D/li.yapp.sdk.YLSplashActivity" to "c_pla",
                "com.android.chrome/com.android.chrome.Main" to "google_chrome",
            ),
            map,
        )
    }

    @Test
    fun `first entry wins for a duplicated component`() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.a.b/com.a.b.Main}" drawable="first"/>
                <item component="ComponentInfo{com.a.b/com.a.b.Main}" drawable="second"/>
            </resources>
        """.trimIndent()

        assertEquals("first", parseAppfilter(xml)["com.a.b/com.a.b.Main"])
    }

    @Test
    fun `skips malformed and unrelated lines`() {
        val xml = """
            <resources>
                <category title="New" />
                <item drawable="no_component_attribute" />
                <item component="ComponentInfo{only.package}" drawable="no_activity" />
                <item component="ComponentInfo{com.ok/com.ok.Main}" drawable="ok" />
                <item component="ComponentInfo{com.bad/com.bad.Main}" drawable="" />
            </resources>
        """.trimIndent()

        val map = parseAppfilter(xml)

        assertEquals("ok", map["com.ok/com.ok.Main"])
        assertTrue(map.keys.none { it.contains("only.package") || it.contains("com.bad") })
    }

    @Test
    fun `handles whitespace variations`() {
        val xml = """
            <resources>
                <item  component="ComponentInfo{com.space/com.space.Main}"    drawable="spaced"/>
            </resources>
        """.trimIndent()

        assertEquals("spaced", parseAppfilter(xml)["com.space/com.space.Main"])
    }

    @Test
    fun `parses reordered attributes multiline items and short class names`() {
        val xml = """
            <resources><!-- <item component="ComponentInfo{com.ignored/com.ignored.Main}" drawable="ignored"/> --><item drawable='first_icon' component='ComponentInfo{com.a/com.a.Main}'/><item
            component = 'ComponentInfo{com.b/.Main}'
            drawable = "second_icon"/></resources>
        """.trimIndent()

        assertEquals(
            mapOf("com.a/com.a.Main" to "first_icon", "com.b/com.b.Main" to "second_icon"),
            parseAppfilter(xml),
        )
    }

    @Test
    fun `rejects invalid mappings without borrowing attributes from other items`() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.ok/com.ok.Main}" drawable="good"/>
                <item component="ComponentInfo{com.bad/com.bad.Main/extra}" drawable="bad"/>
                <item component="ComponentInfo{com.bad/com.bad.Main}suffix" drawable="bad"/>
                <item component="ComponentInfo{com.bad/com.bad.Main" drawable="bad"/>
                <item component="ComponentInfo{/com.bad.Main}" drawable="bad"/>
                <item component="ComponentInfo{com.bad/}" drawable="bad"/>
                <item component="ComponentInfo{com.bad/com.bad. Main}" drawable="bad"/>
                <item component="ComponentInfo{com.bad/com.bad.Main}" drawable="bad icon"/>
                <item component="ComponentInfo{com.bad/com.bad.Main}" drawable="bad/icon"/>
                <item component="ComponentInfo{com.missing/com.missing.Main}"/>
                <item drawable="orphan"/>
            </resources>
        """.trimIndent()

        assertEquals(mapOf("com.ok/com.ok.Main" to "good"), parseAppfilter(xml))
    }

    @Test
    fun `returns empty map for malformed XML after a valid item`() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.ok/com.ok.Main}" drawable="good"/>
                <item
            </resources>
        """.trimIndent()

        assertEquals(emptyMap<String, String>(), parseAppfilter(xml))
    }

    @Test
    fun `returns empty map for document with entity declaration`() {
        val xml = """
            <!DOCTYPE resources [<!ENTITY x 'icon'>]>
            <resources>
                <item component="ComponentInfo{com.ok/com.ok.Main}" drawable="&x;"/>
            </resources>
        """.trimIndent()

        assertEquals(emptyMap<String, String>(), parseAppfilter(xml))
    }

    @Test
    fun `cache reloads when source APK path changes`() {
        var installed = "first"
        var loads = 0
        val cache = IconPackCache<String> { loads++; installed }

        cache.prepare("icons", 1L, "first.apk")
        assertEquals("first", cache.getOrLoad("icons"))
        assertEquals(1, loads)

        installed = "updated"
        cache.prepare("icons", 1L, "first.apk")
        assertEquals("first", cache.getOrLoad("icons"))
        assertEquals(1, loads)

        cache.prepare("icons", 1L, "second.apk")
        assertEquals("updated", cache.getOrLoad("icons"))
        assertEquals(2, loads)
    }

    @Test
    fun `cache reloads when package version changes or is reinstalled`() {
        var installed: String? = "first"
        var loads = 0
        val cache = IconPackCache<String> { loads++; installed }

        cache.prepare("icons", 1L)
        assertEquals("first", cache.getOrLoad("icons"))
        assertEquals(1, loads)

        installed = "updated"
        cache.prepare("icons", 1L)
        assertEquals("first", cache.getOrLoad("icons"))
        assertEquals(1, loads)

        cache.prepare("icons", 2L)
        assertEquals("updated", cache.getOrLoad("icons"))
        assertEquals(2, loads)

        installed = null
        cache.prepare("icons", null)
        assertNull(cache.getOrLoad("icons"))

        installed = "reinstalled"
        cache.prepare("icons", 3L)
        assertEquals("reinstalled", cache.getOrLoad("icons"))
        assertEquals(4, loads)
    }
}
