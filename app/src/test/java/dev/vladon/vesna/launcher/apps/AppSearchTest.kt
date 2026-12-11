package dev.vladon.vesna.launcher.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTest {

    private fun app(label: String) = LauncherApp(
        key = AppKey("pkg.$label", "pkg.$label.MainActivity"),
        label = label,
    )

    private val apps = listOf(app("Chrome"), app("Camera"), app("Calculator"), app("YouTube"))
    private val search = AppSearch(apps)

    @Test
    fun `blank query returns all apps`() {
        assertEquals(apps, search.filter(""))
        assertEquals(apps, search.filter(" \t\u00a0 "))
        assertEquals(apps, search.filter(null))
    }

    @Test
    fun `substring match is case insensitive`() {
        assertEquals(listOf("Chrome"), search.filter("ch").map { it.label })
        assertEquals(listOf("Chrome"), search.filter("CHR").map { it.label })
    }

    @Test
    fun `query is trimmed`() {
        assertEquals(listOf("Chrome"), search.filter("  chrome  ").map { it.label })
    }

    @Test
    fun `no match returns empty list`() {
        assertTrue(search.filter("zzz").isEmpty())
    }

    @Test
    fun `match keeps original list order`() {
        assertEquals(listOf("Camera", "Calculator"), search.filter("ca").map { it.label })
    }

    @Test
    fun `accents and spacing match without changing displayed labels or order`() {
        val names = listOf("Café\u00a0Reader", "Cafe\u0301 Reader Pro", "Cafe Notes")
        val search = AppSearch(names.map(::app))

        assertEquals(names.take(2), search.filter("CAFE\t   READER").map { it.label })
        assertEquals(listOf(names.last()), search.filter("café\u202fnotes").map { it.label })
        assertTrue(search.filter("reader cafe").isEmpty())
    }

    @Test
    fun `fullwidth spelling and both forms of Greek sigma match`() {
        val apps = listOf(app("Ｃａｆｅ"), app("ΤΕΛΟΣ"))
        val search = AppSearch(apps)

        assertEquals(listOf(apps[0]), search.filter("cafe"))
        assertEquals(listOf(apps[1]), search.filter("λος"))
        assertEquals(listOf(apps[1]), search.filter("λοσ"))
    }

    @Test
    fun `Russian yo is optional but short i and Japanese voicing stay distinct`() {
        val apps = listOf(app("Ёлки"), app("Йога"), app("ｶﾞｸ"))
        val search = AppSearch(apps)

        assertEquals(listOf(apps[0]), search.filter("елки"))
        assertTrue(search.filter("иога").isEmpty())
        assertEquals(listOf(apps[2]), search.filter("ガク"))
        assertTrue(search.filter("カク").isEmpty())
    }

    @Test
    fun `hidden entries are excluded only from browsing and match ordinary searches`() {
        val personal = app("Café Reader")
        val work = personal.copy(key = personal.key.copy(userSerial = 10))
        val differentActivity = personal.copy(key = AppKey("pkg.Café Reader", "pkg.Café Reader.OtherActivity"))
        val other = app("Cafe Notes")
        val search = AppSearch(
            listOf(other, personal, work, differentActivity),
            hiddenApps = setOf(personal.key, differentActivity.key),
        )

        assertEquals(listOf(other, work), search.filter(null))
        assertEquals(listOf(other, work), search.filter("  "))
        assertEquals(listOf(other, personal, work, differentActivity), search.filter("cafe"))
        assertEquals(listOf(personal, work, differentActivity), search.filter("READER"))
        assertEquals(listOf(personal, work, differentActivity), search.filter("  CAFE\u00a0Reader "))
    }

    @Test
    fun `hidden Chrome matches prefix and full name`() {
        val chrome = app("Chrome")
        val camera = app("Camera")
        val search = AppSearch(listOf(chrome, camera), hiddenApps = setOf(chrome.key))

        assertEquals(listOf(camera), search.filter(""))
        assertEquals(listOf(camera), search.filter("  "))
        assertEquals(listOf(chrome), search.filter("Chro"))
        assertEquals(listOf(chrome), search.filter("chrome"))
    }

    @Test
    fun `hidden apps are captured when search is constructed`() {
        val chrome = apps[0]
        val camera = apps[1]
        val hidden = mutableSetOf(chrome.key)
        val search = AppSearch(apps, hiddenApps = hidden)

        hidden.clear()
        hidden.add(camera.key)

        assertEquals(apps.drop(1), search.filter(""))
        assertEquals(listOf(chrome), search.filter("ch"))
        assertEquals(listOf(camera), search.filter("cam"))
        assertEquals(listOf(chrome), search.filter("chrome"))
    }

    @Test
    fun `substring results precede fuzzy results while each retains its input order`() {
        val fuzzyFirst = app("Chorme")
        val exactFirst = app("My Chrome")
        val fuzzySecond = app("Chroqe")
        val exactSecond = app("Chrome Browser")
        val search = AppSearch(listOf(fuzzyFirst, exactFirst, fuzzySecond, exactSecond))

        assertEquals(listOf(exactFirst, exactSecond, fuzzyFirst, fuzzySecond), search.filter("chrome"))
    }

    @Test
    fun `one insertion deletion substitution or transposition matches a partial label`() {
        val calendar = app("Bright Calendar Pro")
        val search = AppSearch(listOf(calendar))

        for (query in listOf("calendr", "calxendar", "calindar", "calnedar", "lendxr")) {
            assertEquals(query, listOf(calendar), search.filter(query))
        }
        assertTrue(search.filter("calxndbr").isEmpty())
    }

    @Test
    fun `fuzzy matching requires four normalized Unicode code points`() {
        val search = AppSearch(listOf(app("Cat"), app("😀abx"), app("Calendar")))
        assertTrue(search.filter("ct").isEmpty())
        assertTrue(search.filter("😀ac").isEmpty())
        assertEquals(listOf("😀abx"), search.filter("😀abc").map { it.label })
        assertEquals(listOf("Calendar"), search.filter("  CALNEDAR  ").map { it.label })
        assertTrue(search.filter("a".repeat(4096)).isEmpty())
        val longLabel = "p".repeat(256) + "calendar"
        val longQuery = "p".repeat(256) + "calnedar"
        assertEquals(listOf(longLabel), AppSearch(listOf(app(longLabel))).filter(longQuery).map { it.label })
    }

    @Test
    fun `fuzzy matching cannot erase significant non Latin diacritics at span edges`() {
        val marked = AppSearch(listOf(app("Йога"), app("Гора йога тут")))
        val plain = AppSearch(listOf(app("Иога")))
        assertTrue(marked.filter("иога").isEmpty())
        assertTrue(plain.filter("йога").isEmpty())
        assertTrue(AppSearch(listOf(app("Герой"))).filter("герои").isEmpty())
        assertTrue(AppSearch(listOf(app("Герои"))).filter("герой").isEmpty())
        assertTrue(AppSearch(listOf(app("ガクエン"))).filter("カクエン").isEmpty())
        assertTrue(AppSearch(listOf(app("カクエン"))).filter("ガクエン").isEmpty())
        assertTrue(AppSearch(listOf(app("е\u0323ога"))).filter("еога").isEmpty())
        assertTrue(AppSearch(listOf(app("еога"))).filter("е\u0323ога").isEmpty())
    }

    @Test
    fun `fuzzy searches include hidden entries and retain separate profile twins`() {
        val personal = app("Calendar")
        val work = personal.copy(key = personal.key.copy(userSerial = 10))
        val exact = app("Calnedar Notes")
        val search = AppSearch(listOf(personal, work, exact), setOf(personal.key))

        assertEquals(listOf(work, exact), search.filter(null))
        assertEquals(listOf(exact, personal, work), search.filter("calnedar"))
    }
}
