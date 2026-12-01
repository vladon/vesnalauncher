package dev.vladon.vesna.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Index codec of the persisted workspace icon cache (#293). */
class WorkspaceIconCacheCodecTest {
    @Test
    fun `entries round-trip`() {
        val entries = listOf(
            IconCacheEntry("0/com.example/.Main", "Example", "0_com.example_.Main.png"),
            IconCacheEntry("11/com.other/other.ui.Home", "Другое", "b.png"),
        )
        assertEquals(entries, IconCacheCodec.parse(IconCacheCodec.format(entries)))
    }

    @Test
    fun `empty list round-trips`() {
        assertEquals(emptyList<IconCacheEntry>(), IconCacheCodec.parse(IconCacheCodec.format(emptyList())))
    }

    @Test
    fun `corrupt text degrades to empty`() {
        assertTrue(IconCacheCodec.parse("not json at all").isEmpty())
        assertTrue(IconCacheCodec.parse("{\"k\":1}").isEmpty())
    }

    @Test
    fun `entries missing key or file are dropped`() {
        val parsed = IconCacheCodec.parse("""[{"k":"a/b/c","l":"","f":"x.png"},{"l":"nolabel","f":"y.png"}]""")
        assertEquals(listOf("a/b/c"), parsed.map { it.key })
    }
}
