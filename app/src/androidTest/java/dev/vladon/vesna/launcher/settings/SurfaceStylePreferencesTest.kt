package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SurfaceStylePreferencesTest {
    @Test
    fun valuesPersistPerSurfaceAndResetIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = SurfaceStylePreferences(context)
        val originalFolder = prefs.get(StyleSurface.FOLDER)
        val originalPopup = prefs.get(StyleSurface.POPUP)
        val folderColor = 0xFFF2DCDD.toInt()
        val popupColor = 0xFF14283E.toInt()
        try {
            prefs.set(StyleSurface.FOLDER, StyleColorRole.SURFACE, folderColor)
            prefs.set(StyleSurface.POPUP, StyleColorRole.SURFACE, popupColor)
            prefs.set(StyleSurface.FOLDER, StyleColorRole.TEXT, 0xFF281944.toInt())
            prefs.setMinimumTextContrast(StyleSurface.FOLDER, 68)
            prefs.setMinimumTextContrast(StyleSurface.POPUP, 55)
            val reopened = SurfaceStylePreferences(context)
            assertEquals(originalFolder.copy(surface = folderColor, text = 0xFF281944.toInt(), minimumTextContrast = 68), reopened.get(StyleSurface.FOLDER))
            assertEquals(originalPopup.copy(surface = popupColor, minimumTextContrast = 55, popupIconPaletteIndex = null), reopened.get(StyleSurface.POPUP))
            reopened.setMinimumTextContrast(StyleSurface.FOLDER, MIN_STYLE_TEXT_CONTRAST)
            assertEquals(originalFolder.copy(surface = folderColor, text = 0xFF281944.toInt(), minimumTextContrast = MIN_STYLE_TEXT_CONTRAST), prefs.get(StyleSurface.FOLDER))
            assertEquals(originalPopup.copy(surface = popupColor, minimumTextContrast = 55, popupIconPaletteIndex = null), prefs.get(StyleSurface.POPUP))
            reopened.set(StyleSurface.FOLDER, StyleColorRole.SURFACE, null)
            assertEquals(originalFolder.copy(surface = null, text = 0xFF281944.toInt(), minimumTextContrast = MIN_STYLE_TEXT_CONTRAST), prefs.get(StyleSurface.FOLDER))
        } finally {
            prefs.set(StyleSurface.FOLDER, StyleColorRole.SURFACE, originalFolder.surface)
            prefs.set(StyleSurface.FOLDER, StyleColorRole.TEXT, originalFolder.text)
            prefs.set(StyleSurface.POPUP, StyleColorRole.SURFACE, originalPopup.surface)
            originalPopup.popupIconPaletteIndex?.let(prefs::setPopupIconPaletteIndex)
            prefs.setMinimumTextContrast(StyleSurface.FOLDER, originalFolder.minimumTextContrast)
            prefs.setMinimumTextContrast(StyleSurface.POPUP, originalPopup.minimumTextContrast)
        }
    }

    @Test
    fun popupPaletteSourcePreservesLegacyLiteralAndShadeIdentity() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "popup-source-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val literal = 0xFF123456.toInt()
            context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE).edit()
                .putInt("style_popup_surface", literal).commit()
            assertNull(SurfaceStylePreferences(context).get(StyleSurface.POPUP).popupIconPaletteIndex)
            for (index in listOf(0, 12, 24)) {
                SurfaceStylePreferences(context).setPopupIconPaletteIndex(index)
                val restored = SurfaceStylePreferences(context).get(StyleSurface.POPUP)
                assertEquals(index, restored.popupIconPaletteIndex)
                assertEquals(literal, restored.surface)
                assertNull(restored.popupSurface(null))
                assertEquals(android.graphics.Color.RED, restored.popupSurface(android.graphics.Color.RED))
            }
            val prefs = SurfaceStylePreferences(context)
            prefs.set(StyleSurface.POPUP, StyleColorRole.TEXT, android.graphics.Color.BLACK)
            prefs.set(StyleSurface.HOME, StyleColorRole.SURFACE, android.graphics.Color.BLUE)
            assertEquals(24, prefs.get(StyleSurface.POPUP).popupIconPaletteIndex)
            prefs.set(StyleSurface.POPUP, StyleColorRole.SURFACE, android.graphics.Color.GREEN)
            assertNull(prefs.get(StyleSurface.POPUP).popupIconPaletteIndex)
            assertEquals(android.graphics.Color.GREEN, prefs.get(StyleSurface.POPUP).surface)
            prefs.setPopupIconPaletteIndex(35)
            prefs.set(StyleSurface.POPUP, StyleColorRole.SURFACE, null)
            val reset = SurfaceStylePreferences(context).get(StyleSurface.POPUP)
            assertNull(reset.surface)
            assertNull(reset.popupIconPaletteIndex)
            assertEquals(android.graphics.Color.BLACK, reset.text)
            assertEquals(android.graphics.Color.BLUE, prefs.get(StyleSurface.HOME).surface)
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun popupPalettePreviewNeverSelectsWorkOrHiddenArtwork() {
        val hidden = LauncherApp(AppKey("hidden", "Activity", 0), "Hidden", ColorDrawable(android.graphics.Color.RED))
        val hiddenShortcut = LauncherApp(hidden.key.copy(shortcutId = "shortcut"), "Hidden shortcut", ColorDrawable(android.graphics.Color.RED))
        val personal = LauncherApp(AppKey("personal", "Activity", 0), "Personal", ColorDrawable(android.graphics.Color.GREEN))
        val work = LauncherApp(AppKey("work", "Activity", 10), "Work", ColorDrawable(android.graphics.Color.BLUE))
        val noArtwork = LauncherApp(AppKey("missing", "Activity", 0), "Missing")
        assertEquals(emptyList<AppKey>(), popupPalettePreviewCandidates(listOf(work), emptySet(), 0).toList())
        assertEquals(listOf(personal.key), popupPalettePreviewCandidates(listOf(work, personal), emptySet(), 0).toList())
        assertEquals(listOf(noArtwork.key, personal.key), popupPalettePreviewCandidates(listOf(hidden, noArtwork, personal), setOf(hidden.key), 0).toList())
        assertEquals(listOf(personal.key), popupPalettePreviewCandidates(listOf(hiddenShortcut, personal), setOf(hidden.key), 0).toList())
        assertEquals(emptyList<AppKey>(), popupPalettePreviewCandidates(emptyList(), emptySet(), 0).toList())
    }

    @Test
    fun feedSearchHintStaysMutedWhileRespectingContrastAndTone() {
        val background = 0xff2a3042.toInt()
        val text = android.graphics.Color.WHITE
        val novaHint = 0xff9698a2.toInt()
        val normal = SurfaceStyle().feedSearchMutedColor(text, background, .5f)
        assertNotEquals(text, normal)
        assertTrue(ColorUtils.calculateContrast(normal, background) >= 4.5)
        assertTrue(ColorUtils.calculateContrast(normal, background) < 5.0)
        assertTrue(kotlin.math.abs(android.graphics.Color.red(normal) - android.graphics.Color.red(novaHint)) <= 4)
        assertTrue(kotlin.math.abs(android.graphics.Color.green(normal) - android.graphics.Color.green(novaHint)) <= 4)
        assertTrue(kotlin.math.abs(android.graphics.Color.blue(normal) - android.graphics.Color.blue(novaHint)) <= 4)

        val highContrast = SurfaceStyle(minimumTextContrast = 70).feedSearchMutedColor(text, background, .5f)
        assertNotEquals(text, highContrast)
        assertTrue(ColorUtils.calculateContrast(highContrast, background) >= 7.0)
        assertTrue(ColorUtils.calculateLuminance(highContrast) > ColorUtils.calculateLuminance(normal))
        val highTone = SurfaceStyle(minimumTextToneDifference = 50).feedSearchMutedColor(text, background, .5f)
        assertTrue(accentToneDifference(highTone, background) >= 50.0)
        assertTrue(ColorUtils.calculateContrast(highTone, background) >= 4.5)

        val middle = 0xff777777.toInt()
        val unattainable = SurfaceStyle(minimumTextContrast = 70)
        val bestText = unattainable.readableText(text, middle)
        assertEquals(bestText, unattainable.feedSearchMutedColor(bestText, middle, .5f))
    }

    @Test
    fun homeSearchAppearancePersistsIndependentlyAndRejectsMalformedValues() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "home-search-appearance-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val preferences = SurfaceStylePreferences(context)
            val drawerPreferences = DrawerPreferences(context)
            assertEquals(HomeSearchAppearance(0, false, false, 22), preferences.homeSearchAppearance)
            assertEquals(DrawerSearchAppearance.Default, drawerPreferences.searchAppearance)

            val homeColor = 0xFF223344.toInt()
            val drawer = DrawerSearchAppearance(35, true, true, 6)
            preferences.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, homeColor)
            drawerPreferences.searchAppearance = drawer
            preferences.feedSearchShadow = true
            val savedHome = HomeSearchAppearance(48, true, true, 7)
            preferences.homeSearchAppearance = savedHome

            val reopened = SurfaceStylePreferences(context)
            assertEquals(savedHome, reopened.homeSearchAppearance)
            assertEquals(drawer, DrawerPreferences(context).searchAppearance)
            assertTrue(reopened.feedSearchShadow)
            assertEquals(homeColor, reopened.get(StyleSurface.HOME_SEARCH).surface)

            reopened.homeSearchAppearance = HomeSearchAppearance.Default
            assertFalse(target.getSharedPreferences(file, Context.MODE_PRIVATE).contains(SurfaceStylePreferences.HOME_SEARCH_APPEARANCE))
            assertEquals(drawer, DrawerPreferences(context).searchAppearance)
            assertTrue(reopened.feedSearchShadow)
            assertEquals(homeColor, reopened.get(StyleSurface.HOME_SEARCH).surface)

            for (malformed in listOf("30,true", "101,false,false,8", "0,false,true,23", "0,no,false,8", "-1,false,false,2")) {
                context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE).edit()
                    .putString(SurfaceStylePreferences.HOME_SEARCH_APPEARANCE, malformed).commit()
                assertEquals(HomeSearchAppearance.Default, reopened.homeSearchAppearance)
                assertEquals(drawer, DrawerPreferences(context).searchAppearance)
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun homeBarActionsMigrateAssistantAndPersistWithoutChangingDrawer() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "home-actions-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
            val home = WorkspacePreferences(raw)
            val drawer = DrawerPreferences(context)
            val drawerOptions = DrawerBarOptions(DrawerBarLogo.APPS, true, listOf(DrawerBarAction.VOICE))
            drawer.barOptions = drawerOptions
            assertEquals(listOf(HomeBarAction.ASSISTANT), home.homeSearchBarActions)
            assertFalse(raw.contains(WorkspacePreferences.HOME_SEARCH_BAR_ACTIONS))
            assertFalse(home.homeSearchGoogleInterface)

            home.searchBarAssistantEnabled = false
            assertTrue(home.homeSearchBarActions.isEmpty())
            val ordered = listOf(HomeBarAction.WEATHER, HomeBarAction.VOICE, HomeBarAction.DRAWER, HomeBarAction.DATE)
            home.homeSearchBarActions = ordered
            assertFalse(home.searchBarAssistantEnabled)
            assertEquals(ordered, WorkspacePreferences(raw).homeSearchBarActions)
            assertEquals(drawerOptions, drawer.barOptions)

            home.homeSearchBarActions = listOf(HomeBarAction.VOICE, HomeBarAction.ASSISTANT, HomeBarAction.WEATHER)
            assertTrue(home.searchBarAssistantEnabled)
            home.searchBarAssistantEnabled = false
            assertEquals(listOf(HomeBarAction.VOICE, HomeBarAction.WEATHER), home.homeSearchBarActions)
            home.searchBarAssistantEnabled = true
            assertEquals(listOf(HomeBarAction.VOICE, HomeBarAction.ASSISTANT, HomeBarAction.WEATHER), home.homeSearchBarActions)

            home.homeSearchGoogleInterface = true
            assertTrue(WorkspacePreferences(raw).homeSearchGoogleInterface)
            raw.edit().putString(WorkspacePreferences.HOME_SEARCH_BAR_ACTIONS, "VOICE,UNKNOWN,VOICE,DATE").commit()
            assertEquals(listOf(HomeBarAction.VOICE, HomeBarAction.DATE, HomeBarAction.ASSISTANT), home.homeSearchBarActions)
            home.homeSearchBarActions = emptyList()
            assertFalse(home.searchBarAssistantEnabled)
            assertTrue(WorkspacePreferences(raw).homeSearchBarActions.isEmpty())
            assertEquals(drawerOptions, DrawerPreferences(context).barOptions)
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun homeSearchIconsMigratePersistAndResetIndependently() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "home-search-icons-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
            raw.edit().putString(SurfaceStylePreferences.HOME_SEARCH_APPEARANCE, "48,true,false,7").commit()
            val home = SurfaceStylePreferences(context)
            val drawer = DrawerPreferences(context)
            val drawerOptions = DrawerBarOptions(DrawerBarLogo.APPS, true, listOf(DrawerBarAction.VOICE))
            drawer.barOptions = drawerOptions
            assertEquals(HomeSearchOptions.Default, home.homeSearchOptions)
            assertEquals(HomeSearchAppearance(48, true, false, 7), home.homeSearchAppearance)
            for (icon in HomeSearchIcon.entries) for (monochrome in listOf(false, true)) {
                val selected = HomeSearchOptions(icon, monochrome)
                home.homeSearchOptions = selected
                assertEquals(selected, SurfaceStylePreferences(context).homeSearchOptions)
                assertEquals(drawerOptions, DrawerPreferences(context).barOptions)
                assertEquals(HomeSearchAppearance(48, true, false, 7), home.homeSearchAppearance)
            }
            for (invalid in listOf("", "UNKNOWN,true", "APPS", "APPS,yes", "APPS,true,extra")) {
                raw.edit().putString(SurfaceStylePreferences.HOME_SEARCH_OPTIONS, invalid).commit()
                assertEquals(HomeSearchOptions.Default, home.homeSearchOptions)
                assertEquals(HomeSearchAppearance(48, true, false, 7), home.homeSearchAppearance)
                assertEquals(drawerOptions, drawer.barOptions)
            }
            home.homeSearchOptions = HomeSearchOptions.Default
            assertFalse(raw.contains(SurfaceStylePreferences.HOME_SEARCH_OPTIONS))
            assertEquals(drawerOptions, drawer.barOptions)
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun feedSearchAppearancePersistsWithoutChangingColorsOrOtherSurfaces() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "feed-search-style-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val preferences = SurfaceStylePreferences(context)
            assertTrue(preferences.feedSearchEnabled)
            assertEquals(false, preferences.feedSearchShadow)
            assertEquals(25, preferences.feedSearchRadiusPercent)
            preferences.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, 0xFF223344.toInt())
            preferences.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, 0xFFCCDDEE.toInt())
            preferences.set(StyleSurface.FEED_SEARCH, StyleColorRole.ACCENT, 0xFFE22853.toInt())
            preferences.setMinimumTextToneDifference(StyleSurface.FEED_SEARCH, 37)
            preferences.setMinimumAccentContrast(StyleSurface.FEED_SEARCH, 32)
            preferences.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, android.graphics.Color.RED)
            preferences.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, android.graphics.Color.BLUE)
            val expectedSearch = preferences.get(StyleSurface.FEED_SEARCH)
            preferences.feedSearchEnabled = false
            preferences.feedSearchShadow = true
            preferences.feedSearchRadiusPercent = 50
            val reopened = SurfaceStylePreferences(context)
            assertEquals(false, reopened.feedSearchEnabled)
            assertTrue(reopened.feedSearchShadow)
            assertEquals(50, reopened.feedSearchRadiusPercent)
            assertEquals(expectedSearch, reopened.get(StyleSurface.FEED_SEARCH))
            assertEquals(android.graphics.Color.RED, reopened.get(StyleSurface.HOME_SEARCH).surface)
            assertEquals(android.graphics.Color.BLUE, reopened.get(StyleSurface.DRAWER_SEARCH).surface)
            reopened.feedSearchRadiusPercent = -3
            assertEquals(0, preferences.feedSearchRadiusPercent)
            reopened.feedSearchRadiusPercent = 80
            assertEquals(50, preferences.feedSearchRadiusPercent)
            reopened.feedSearchEnabled = true
            assertEquals(expectedSearch, reopened.get(StyleSurface.FEED_SEARCH))
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun searchBarStylesPersistIndependentlyAndResetToLegacyDefaults() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceFile = "surface-style-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) =
                super.getSharedPreferences(preferenceFile, Context.MODE_PRIVATE)
        }
        try {
            val prefs = SurfaceStylePreferences(context)
            prefs.set(StyleSurface.HOME, StyleColorRole.SURFACE, 0xFF112233.toInt())
            prefs.set(StyleSurface.HOME, StyleColorRole.TEXT, 0xFF445566.toInt())
            prefs.set(StyleSurface.HOME, StyleColorRole.ACCENT, 0xFF778899.toInt())
            prefs.setMinimumTextContrast(StyleSurface.HOME, 70)
            prefs.set(StyleSurface.DRAWER, StyleColorRole.SURFACE, 0xFF223344.toInt())
            prefs.set(StyleSurface.DRAWER, StyleColorRole.TEXT, 0xFF556677.toInt())
            prefs.set(StyleSurface.DRAWER, StyleColorRole.ACCENT, 0xFF8899AA.toInt())
            prefs.setMinimumTextContrast(StyleSurface.DRAWER, 60)
            val home = prefs.get(StyleSurface.HOME)
            val drawer = prefs.get(StyleSurface.DRAWER)
            assertEquals(home, prefs.getSearchBar(StyleSurface.HOME_SEARCH))
            assertEquals(drawer.copy(surface = null), prefs.getSearchBar(StyleSurface.DRAWER_SEARCH))
            assertEquals(SurfaceStyle(), prefs.getSearchBar(StyleSurface.FEED_SEARCH))

            prefs.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, 0xFF102030.toInt())
            prefs.set(StyleSurface.HOME_SEARCH, StyleColorRole.TEXT, 0x80123456.toInt())
            prefs.setMinimumTextContrast(StyleSurface.HOME_SEARCH, 45)
            prefs.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, 0xFF203040.toInt())
            prefs.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, 0xFF345678.toInt())
            prefs.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, 0xFF304050.toInt())
            prefs.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, 0xFF456789.toInt())
            val homeSearch = SurfaceStyle(surface = 0xFF102030.toInt(), text = 0xFF123456.toInt(), minimumTextContrast = 45)
            val drawerSearch = SurfaceStyle(surface = 0xFF203040.toInt(), text = 0xFF345678.toInt(), minimumTextContrast = 60)
            val feedSearch = SurfaceStyle(surface = 0xFF304050.toInt(), text = 0xFF456789.toInt())
            val reopened = SurfaceStylePreferences(context)
            assertEquals(homeSearch, reopened.get(StyleSurface.HOME_SEARCH))
            assertEquals(drawerSearch, reopened.get(StyleSurface.DRAWER_SEARCH))
            assertEquals(feedSearch, reopened.get(StyleSurface.FEED_SEARCH))
            assertEquals(homeSearch, reopened.getSearchBar(StyleSurface.HOME_SEARCH))
            assertEquals(drawerSearch, reopened.getSearchBar(StyleSurface.DRAWER_SEARCH))
            assertEquals(45, reopened.get(StyleSurface.HOME_SEARCH).minimumTextContrast)
            assertEquals(home, reopened.get(StyleSurface.HOME))
            assertEquals(drawer, reopened.get(StyleSurface.DRAWER))

            reopened.set(StyleSurface.HOME_SEARCH, StyleColorRole.TEXT, null)
            assertEquals(home.copy(surface = 0xFF102030.toInt(), minimumTextContrast = 45), reopened.getSearchBar(StyleSurface.HOME_SEARCH))
            reopened.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, null)
            reopened.resetMinimumTextContrast(StyleSurface.HOME_SEARCH)
            assertEquals(home, reopened.getSearchBar(StyleSurface.HOME_SEARCH))
            assertEquals(drawerSearch, reopened.get(StyleSurface.DRAWER_SEARCH))
            assertEquals(feedSearch, reopened.get(StyleSurface.FEED_SEARCH))
        } finally {
            target.deleteSharedPreferences(preferenceFile)
        }
    }

    @Test
    fun popupDefaultUsesSystemRolesOnlyWhenAvailable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fallback = 0xFF426173.toInt()
        val overrideColor = 0xFF92734C.toInt()
        for (dark in listOf(false, true)) {
            for (palette in LauncherPalette.values()) {
                assertEquals(overrideColor, popupSurfaceColor(context, SurfaceStyle(surface = overrideColor), dark, palette) {
                    error("An explicit popup color must not evaluate the fallback")
                })
                var fallbackCalls = 0
                val actual = popupSurfaceColor(context, SurfaceStyle(), dark, palette) {
                    fallbackCalls++
                    fallback
                }
                val usesSystem = palette == LauncherPalette.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                val expected = if (usesSystem) {
                    context.getColor(if (dark) android.R.color.system_accent1_800 else android.R.color.system_neutral1_10)
                } else fallback
                assertEquals(if (usesSystem) 0 else 1, fallbackCalls)
                assertEquals(expected, actual)
                val text = SurfaceStyle().readableText(android.graphics.Color.BLACK, actual)
                assertTrue(ColorUtils.calculateContrast(text, actual) >= 4.5)
            }
        }
    }

    @Test
    fun feedDefaultPaletteTracksSystemInLightAndDark() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val black = android.graphics.Color.BLACK
        val white = android.graphics.Color.WHITE
        for (dark in listOf(false, true)) {
            val surface = defaultFeedSurface(context, dark)
            val card = defaultFeedCard(context, dark)
            val accent = defaultFeedAccent(context, dark)
            if (Build.VERSION.SDK_INT >= 31) {
                assertEquals(context.getColor(if (dark) android.R.color.system_accent2_900 else android.R.color.system_accent2_10), surface)
                assertEquals(context.getColor(if (dark) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_100), card)
                assertEquals(context.getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_700), accent)
            } else {
                val scheme = context.paletteColors(LauncherPalette.SYSTEM).scheme(dark)
                assertEquals(scheme.surface.toArgb(), surface)
                assertEquals(scheme.surfaceContainerHigh.toArgb(), card)
                assertEquals(scheme.primary.toArgb(), accent)
            }
            assertEquals(255, android.graphics.Color.alpha(surface))
            assertEquals(255, android.graphics.Color.alpha(card))
            val expectedText = if (ColorUtils.calculateContrast(black, surface) >= ColorUtils.calculateContrast(white, surface)) black else white
            assertEquals(expectedText, defaultFeedText(surface))
        }
        assertEquals(black, defaultFeedText(white))
        assertEquals(white, defaultFeedText(black))
    }

    @Test
    fun feedColorsAndContrastPersistAndResetIndependentlyOfLegacySearch() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "feed-style-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
            val searchSurface = 0xFF123456.toInt()
            val searchText = 0xFF345678.toInt()
            val homeSurface = 0xFFABCDEF.toInt()
            raw.edit().putInt("style_feed_search_surface", searchSurface)
                .putInt("style_feed_search_text", searchText)
                .putInt("style_feed_search_minimum_text_contrast", 60)
                .putInt("style_feed_search_minimum_text_tone_difference", 40)
                .putInt("style_feed_search_minimum_accent_contrast", 35)
                .putInt("style_home_surface", homeSurface).commit()
            val search = SurfaceStyle(surface = searchSurface, text = searchText, minimumTextContrast = 60,
                minimumTextToneDifference = 40, minimumAccentContrast = 35)
            val prefs = SurfaceStylePreferences(context)
            assertEquals(SurfaceStyle(), prefs.get(StyleSurface.FEED))
            assertEquals(search, prefs.getSearchBar(StyleSurface.FEED_SEARCH))
            assertEquals(homeSurface, prefs.get(StyleSurface.HOME).surface)

            val surface = 0xFF102030.toInt()
            val text = 0xFF405060.toInt()
            val accent = 0xFF708090.toInt()
            prefs.set(StyleSurface.FEED, StyleColorRole.SURFACE, surface)
            prefs.set(StyleSurface.FEED, StyleColorRole.TEXT, 0x80405060.toInt())
            prefs.set(StyleSurface.FEED, StyleColorRole.ACCENT, accent)
            prefs.setMinimumTextContrast(StyleSurface.FEED, 70)
            prefs.setMinimumTextToneDifference(StyleSurface.FEED, 50)
            prefs.setMinimumAccentContrast(StyleSurface.FEED, 45)
            val feed = SurfaceStyle(surface = surface, text = text, accent = accent, minimumTextContrast = 70,
                minimumTextToneDifference = 50, minimumAccentContrast = 45)
            val reopened = SurfaceStylePreferences(context)
            assertEquals(feed, reopened.get(StyleSurface.FEED))
            assertEquals(search, reopened.getSearchBar(StyleSurface.FEED_SEARCH))
            assertEquals(surface, raw.getInt("style_feed_surface", 0))
            assertEquals(text, raw.getInt("style_feed_text", 0))
            assertEquals(accent, raw.getInt("style_feed_accent", 0))
            assertEquals(70, raw.getInt("style_feed_minimum_text_contrast", 0))
            assertEquals(50, raw.getInt("style_feed_minimum_text_tone_difference", 0))
            assertEquals(45, raw.getInt("style_feed_minimum_accent_contrast", 0))

            reopened.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, null)
            reopened.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, null)
            reopened.resetMinimumTextContrast(StyleSurface.FEED_SEARCH)
            reopened.resetMinimumTextToneDifference(StyleSurface.FEED_SEARCH)
            reopened.setMinimumAccentContrast(StyleSurface.FEED_SEARCH, 20)
            assertEquals(SurfaceStyle(), reopened.getSearchBar(StyleSurface.FEED_SEARCH))
            assertEquals(feed, reopened.get(StyleSurface.FEED))
            reopened.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, searchSurface)
            reopened.set(StyleSurface.FEED_SEARCH, StyleColorRole.TEXT, searchText)
            reopened.setMinimumTextContrast(StyleSurface.FEED_SEARCH, 60)
            reopened.setMinimumTextToneDifference(StyleSurface.FEED_SEARCH, 40)
            reopened.setMinimumAccentContrast(StyleSurface.FEED_SEARCH, 35)
            assertEquals(search, reopened.getSearchBar(StyleSurface.FEED_SEARCH))

            reopened.set(StyleSurface.FEED, StyleColorRole.SURFACE, null)
            assertEquals(feed.copy(surface = null), reopened.get(StyleSurface.FEED))
            assertEquals(search, reopened.getSearchBar(StyleSurface.FEED_SEARCH))
            reopened.set(StyleSurface.FEED, StyleColorRole.TEXT, null)
            assertEquals(feed.copy(surface = null, text = null), reopened.get(StyleSurface.FEED))
            assertEquals(search, reopened.getSearchBar(StyleSurface.FEED_SEARCH))
            reopened.set(StyleSurface.FEED, StyleColorRole.ACCENT, null)
            assertEquals(feed.copy(surface = null, text = null, accent = null), reopened.get(StyleSurface.FEED))
            assertEquals(search, reopened.getSearchBar(StyleSurface.FEED_SEARCH))
            reopened.resetMinimumTextContrast(StyleSurface.FEED)
            reopened.resetMinimumTextToneDifference(StyleSurface.FEED)
            reopened.setMinimumAccentContrast(StyleSurface.FEED, 20)
            assertEquals(SurfaceStyle(), reopened.get(StyleSurface.FEED))
            assertEquals(search, reopened.getSearchBar(StyleSurface.FEED_SEARCH))
            assertEquals(homeSurface, reopened.get(StyleSurface.HOME).surface)
            assertTrue(!raw.contains("style_feed_surface"))
            assertTrue(!raw.contains("style_feed_text"))
            assertTrue(!raw.contains("style_feed_accent"))
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun accentThresholdPersistsIndependentlyAndRestoresOriginalSelection() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "accent-style-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val prefs = SurfaceStylePreferences(context)
            val surface = StyleSurface.SETTINGS
            val original = 0xFF999999.toInt()
            prefs.set(surface, StyleColorRole.SURFACE, android.graphics.Color.WHITE)
            prefs.set(surface, StyleColorRole.TEXT, 0xFF303030.toInt())
            prefs.set(surface, StyleColorRole.ACCENT, original)
            prefs.setMinimumTextContrast(surface, 70)
            assertEquals(20, prefs.get(surface).minimumAccentContrast)
            assertEquals(original, prefs.get(surface).effectiveAccent(original, android.graphics.Color.WHITE))
            prefs.setMinimumAccentContrast(surface, 50)
            val reopened = SurfaceStylePreferences(context)
            val raised = reopened.get(surface)
            assertEquals(50, raised.minimumAccentContrast)
            assertEquals(70, raised.minimumTextContrast)
            assertEquals(original, raised.accent)
            assertEquals(0xFF303030.toInt(), raised.text)
            val adjusted = raised.effectiveAccent(original, android.graphics.Color.WHITE)
            assertNotEquals(original, adjusted)
            assertTrue(accentToneDifference(adjusted, android.graphics.Color.WHITE) >= 50.0)
            assertEquals(20, reopened.get(StyleSurface.DRAWER).minimumAccentContrast)
            reopened.setMinimumAccentContrast(StyleSurface.DRAWER, 33)
            reopened.setMinimumAccentContrast(surface, 20)
            val restored = SurfaceStylePreferences(context).get(surface)
            assertEquals(original, restored.accent)
            assertEquals(original, restored.effectiveAccent(original, android.graphics.Color.WHITE))
            assertEquals(33, reopened.get(StyleSurface.DRAWER).minimumAccentContrast)
            reopened.setMinimumAccentContrast(surface, 100)
            assertEquals(50, reopened.get(surface).minimumAccentContrast)
            reopened.setMinimumAccentContrast(surface, -1)
            assertEquals(20, reopened.get(surface).minimumAccentContrast)
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun accentAdjustmentHandlesLightDarkCustomAndThemeDefault() {
        val original = 0xFF8B7B91.toInt()
        for (background in listOf(0xFFF4EDF4.toInt(), 0xFF17151C.toInt(), android.graphics.Color.WHITE, android.graphics.Color.BLACK)) {
            val adjusted = effectiveAccentColor(original, background, 50)
            assertTrue("Expected 50Δ against %08X".format(background), accentToneDifference(adjusted, background) >= 49.9)
            val tone = DoubleArray(3)
            ColorUtils.colorToLAB(original, tone)
            val originalTone = tone[0]
            ColorUtils.colorToLAB(background, tone)
            if (kotlin.math.abs(originalTone - tone[0]) >= 50) assertEquals(original, adjusted)
        }
        for (dark in listOf(false, true)) {
            val base = settingsBaseColors(dark, LauncherPalette.VESNA)
            val background = if (dark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            val style = SurfaceStyle(surface = background, accent = original, minimumAccentContrast = 50)
            val effective = style.effectiveAccent(original, background)
            val colors = base.withSettingsStyle(style)
            assertEquals(readableStyleColor(effective, background), colors.primary.toArgb())
            assertTrue(colors.primaryContainer != colors.primary)
            assertTrue(ColorUtils.calculateContrast(colors.onPrimaryContainer.toArgb(), colors.primaryContainer.toArgb()) >= 4.5)
            val reset = style.copy(accent = null)
            assertEquals(50, reset.minimumAccentContrast)
            val resetColors = base.withSettingsStyle(reset)
            assertTrue(ColorUtils.calculateContrast(resetColors.onPrimaryContainer.toArgb(), resetColors.primaryContainer.toArgb()) >= 4.5)
            assertEquals(readableStyleColor(reset.effectiveAccent(base.primary.toArgb(), background), background), resetColors.primary.toArgb())
            assertEquals(original, style.accent)
        }
    }

    @Test
    fun raisingMinimumChangesReadableTextAndUsesBestAvailableContrast() {
        val requested = 0xFF707070.toInt()
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val middle = 0xFF777777.toInt()
        val raised = SurfaceStyle(minimumTextContrast = MAX_STYLE_TEXT_CONTRAST)

        assertEquals(requested, SurfaceStyle().readableText(requested, white))
        assertTrue(ColorUtils.calculateContrast(raised.readableText(requested, white), white) >= 7.0)
        assertEquals(
            maxOf(ColorUtils.calculateContrast(black, middle), ColorUtils.calculateContrast(white, middle)),
            ColorUtils.calculateContrast(raised.readableText(requested, middle), middle),
            0.0,
        )
        assertTrue(ColorUtils.calculateContrast(readableStyleColor(white, white, 10), white) >= 4.5)
    }

    @Test
    fun textTonePreferencesKeepLegacyRatiosAndSearchOverrides() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "text-tone-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
            val requested = 0xFF757575.toInt()
            raw.edit().putInt("style_home_minimum_text_contrast", 70)
                .putInt("style_drawer_minimum_text_contrast", 60)
                .putInt("style_home_text", requested).commit()
            val prefs = SurfaceStylePreferences(context)
            assertEquals(20, prefs.get(StyleSurface.HOME).minimumTextToneDifference)
            for ((parent, child) in listOf(StyleSurface.HOME to StyleSurface.HOME_SEARCH, StyleSurface.DRAWER to StyleSurface.DRAWER_SEARCH)) {
                prefs.setMinimumTextToneDifference(parent, 40)
                assertEquals(40, prefs.get(child).minimumTextToneDifference)
                prefs.setMinimumTextToneDifference(child, 20)
                prefs.setMinimumTextToneDifference(parent, 49)
                assertEquals(20, prefs.get(child).minimumTextToneDifference)
                prefs.resetMinimumTextToneDifference(child)
                assertEquals(49, prefs.get(child).minimumTextToneDifference)
                prefs.setMinimumTextToneDifference(child, 50)
                assertEquals(50, SurfaceStylePreferences(context).get(child).minimumTextToneDifference)
                prefs.resetMinimumTextToneDifference(child)
                assertEquals(49, prefs.get(child).minimumTextToneDifference)
            }
            assertEquals(20, prefs.get(StyleSurface.FEED_SEARCH).minimumTextToneDifference)
            prefs.setMinimumTextToneDifference(StyleSurface.FEED_SEARCH, 99)
            assertEquals(50, prefs.get(StyleSurface.FEED_SEARCH).minimumTextToneDifference)
            prefs.setMinimumTextToneDifference(StyleSurface.FEED_SEARCH, -1)
            assertEquals(20, prefs.get(StyleSurface.FEED_SEARCH).minimumTextToneDifference)
            assertEquals(70, raw.getInt("style_home_minimum_text_contrast", 0))
            assertEquals(60, raw.getInt("style_drawer_minimum_text_contrast", 0))
            assertEquals(requested, raw.getInt("style_home_text", 0))
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun textToneAdjustmentIsReversibleAndNeverWeakensWcagTargets() {
        val requested = 0xFF757575.toInt()
        val black = android.graphics.Color.BLACK
        val low = SurfaceStyle(text = requested, minimumTextToneDifference = 20)
        val high = low.copy(minimumTextToneDifference = 50)
        assertEquals(requested, low.readableText(requested, black))
        assertNotEquals(requested, high.readableText(requested, black))
        assertEquals(requested, high.text)
        assertEquals(requested, high.copy(minimumTextToneDifference = 20).readableText(requested, black))
        for (background in listOf(android.graphics.Color.WHITE, black, 0xFF777777.toInt())) {
            for (tone in listOf(20, 40, 49, 50)) for (wcag in listOf(45, 70)) {
                val effective = SurfaceStyle(text = requested, minimumTextContrast = wcag, minimumTextToneDifference = tone)
                    .readableText(requested, background)
                val contrast = ColorUtils.calculateContrast(effective, background)
                val best = maxOf(ColorUtils.calculateContrast(black, background),
                    ColorUtils.calculateContrast(android.graphics.Color.WHITE, background))
                if (best >= wcag / 10.0) assertTrue(contrast >= wcag / 10.0)
                else assertEquals(best, contrast, 0.0)
            }
        }
    }

    @Test
    fun suggestedTextTonesFilterByThresholdAndPreserveSavedIdentity() {
        val background = androidx.compose.ui.graphics.Color(0xFFFBFBFB)
        val choices = listOf(20, 40, 49, 50).associateWith { textToneSuggestions(background, it) }
        assertEquals(5, choices.getValue(20).size)
        assertEquals(5, choices.getValue(40).size)
        assertEquals(4, choices.getValue(49).size)
        assertEquals(4, choices.getValue(50).size)
        for ((threshold, swatches) in choices) {
            assertTrue(swatches.all { accentToneDifference(it.toArgb(), background.toArgb()) >= threshold + 10 })
            assertTrue(swatches.zipWithNext().all { (a, b) ->
                accentToneDifference(a.toArgb(), background.toArgb()) > accentToneDifference(b.toArgb(), background.toArgb())
            })
        }
        val selected = choices.getValue(20).last().toArgb()
        val preferred = StyleSwatchSelection(StyleSwatchGroup.SUGGESTED, 4, selected)
        val filtered = choices.getValue(50)
        assertNull(selectedStyleSwatch(selected, preferred, listOf(StyleSwatchGroup.SUGGESTED to filtered)))
        val kept = filtered + androidx.compose.ui.graphics.Color(selected)
        assertEquals(selected, selectedStyleSwatch(selected, preferred, listOf(StyleSwatchGroup.SUGGESTED to kept))?.color)
        assertEquals(selected, preferred.color)
        assertEquals(5, textToneSuggestions(androidx.compose.ui.graphics.Color.Black, 50).size)

        val middle = androidx.compose.ui.graphics.Color(0xFF808080)
        val middleSuggestions = textToneSuggestions(middle, 50, 45)
        assertTrue(middleSuggestions.isNotEmpty())
        assertTrue(middleSuggestions.all {
            accentToneDifference(it.toArgb(), middle.toArgb()) >= 50 &&
                ColorUtils.calculateContrast(it.toArgb(), middle.toArgb()) >= 4.5
        })
        val highContrastSuggestions = textToneSuggestions(middle, 50, 70)
        val bestContrast = maxOf(
            ColorUtils.calculateContrast(android.graphics.Color.BLACK, middle.toArgb()),
            ColorUtils.calculateContrast(android.graphics.Color.WHITE, middle.toArgb())
        )
        assertTrue(highContrastSuggestions.isNotEmpty())
        assertTrue(highContrastSuggestions.all {
            ColorUtils.calculateContrast(it.toArgb(), middle.toArgb()) >= bestContrast
        })
    }

    @Test
    fun inaccessibleTextFallsBackWithoutDiscardingReadableCustomColors() {
        val nearWhite = 0xFFF3EEF2.toInt()
        val readable = 0xFF3A1340.toInt()
        assertEquals(readable, readableStyleColor(readable, nearWhite))
        for (surface in intArrayOf(nearWhite, 0xFF777777.toInt(), 0xFF17101A.toInt())) {
            val foreground = readableStyleColor(surface, surface)
            assertTrue(ColorUtils.calculateContrast(foreground, surface) >= 4.5)
        }
    }
}
