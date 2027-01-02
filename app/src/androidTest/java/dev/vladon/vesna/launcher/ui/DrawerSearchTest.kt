package dev.vladon.vesna.launcher.ui

import android.animation.ValueAnimator
import android.app.SearchManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
import android.provider.Settings
import android.util.SparseArray
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DrawerBackgroundMode
import dev.vladon.vesna.launcher.settings.DrawerGrid
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.DrawerTransition
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.MAX_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.PageTransition
import dev.vladon.vesna.launcher.settings.ResolvedPalette
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.installPalette
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil

/**
 * On-device regression for the drawer search (R-DRAWER-100.4 / R-DRAWER-101.1,
 * OBS-DRAWER-001/002): mixed-case query narrows results, no match shows the empty
 * state, clearing the query restores the full list.
 *
 * The production [DrawerView] is hosted on [SettingsActivity] (Vesna theme, no
 * live app-state collector) by adding it to the window's content frame; nothing
 * feeds it real apps, so the injected fixture stays in place deterministically.
 *
 * The unsorted fixture tests DrawerView's supplied order before and after filtering.
 */
@RunWith(AndroidJUnit4::class)
class DrawerSearchTest {

    private val fixture = listOf(
        app("dev.vladon.fixture.marigold", ".MarigoldActivity", "Marigold"),
        app("dev.vladon.fixture.quokka", ".QuokkaActivity", "Quokka"),
        app("dev.vladon.fixture.elder", ".ElderActivity", "Elderberry"),
        app("dev.vladon.fixture.alpha", ".AlphaActivity", "Aardwolf"),
        app("dev.vladon.fixture.fig", ".FigActivity", "Fig"),
        app("dev.vladon.fixture.cherry", ".CherryActivity", "Cherry"),
        app("dev.vladon.fixture.amber", ".AmberActivity", "amber fox"),
        app("dev.vladon.fixture.reader", ".ReaderActivity", "Café\u00a0Reader"),
        app("dev.vladon.fixture.pro", ".ProActivity", "Cafe\u0301 Reader Pro"),
    )

    private var scenario: ActivityScenario<SettingsActivity>? = null
    private var drawer: DrawerView? = null
    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixturePrefix = "drawer-search-${UUID.randomUUID()}"
    private val fixtureNames = ConcurrentHashMap.newKeySet<String>()

    private fun isolated(base: Context): Context = object : ContextWrapper(base) {
        private var inflater: LayoutInflater? = null
        override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
            inflater ?: LayoutInflater.from(base).cloneInContext(this).also { inflater = it }
        } else base.getSystemService(name)

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val fixture = "$fixturePrefix-$name"
            fixtureNames.add(fixture)
            return base.getSharedPreferences(fixture, mode)
        }
    }

    private fun app(pkg: String, cls: String, label: String) =
        LauncherApp(key = AppKey(pkg, cls), label = label, icon = null)

    @Before
    fun setUp() {
        val launched = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            launched.onActivity { activity ->
                val content = activity.findViewById<FrameLayout>(android.R.id.content)
                val host = DrawerView(ContextWrapper(isolated(activity)))
                LauncherSearchPreferences(host.context).shortcutsEnabled = false
                host.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(0L, 10L, 11L), true) }
                host.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                // The drawer already carries an 8dp elevation, so it draws over the
                // Compose settings screen that shares the content frame.
                content.addView(host)
                host.submitApps(fixture)
                host.open()
                drawer = host
            }
            scenario = launched
            assertVisibleLabels(fixture.map { it.label })
        } catch (t: Throwable) {
            drawer = null
            // Teardown must be safe even when setup failed mid-way.
            runCatching { launched.close() }
            throw t
        }
    }

    @After
    fun tearDown() {
        try {
            scenario?.onActivity { drawer?.close() }
        } finally {
            try {
                scenario?.close()
            } finally {
                drawer = null
                scenario = null
                fixtureNames.forEach { targetContext.deleteSharedPreferences(it) }
            }
        }
    }

    @Test
    fun drawerAndSearchFollowVesnaAndSelectedSystemRolesInBothThemes() {
        for (dark in listOf(false, true)) {
            scenario!!.onActivity { activity ->
                val configuration = Configuration(activity.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                }
                val themed = ContextThemeWrapper(activity.createConfigurationContext(configuration), R.style.Theme_Vesna)
                val context = isolated(themed)
                val appearance = AppearancePreferences(context)
                appearance.palette = LauncherPalette.VESNA
                appearance.themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
                val host = DrawerView(context)
                val content = activity.findViewById<FrameLayout>(android.R.id.content)
                content.addView(host, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                try {
                    host.open(showKeyboard = false)
                    host.selectWorkTab(false)
                    fun assertColors(scheme: androidx.compose.material3.ColorScheme) {
                        val surface = scheme.surface.toArgb()
                        val fill = (host.findViewById<View>(R.id.drawer_search_bar).background.current as GradientDrawable).color!!.defaultColor
                        val search = host.findViewById<EditText>(R.id.drawer_search)
                        val tab = host.findViewById<TextView>(R.id.drawer_tab_apps)
                        val tabFill = (((tab.background as InsetDrawable).drawable as RippleDrawable).getDrawable(0).current as GradientDrawable).color!!.defaultColor
                        val accent = SurfaceStyle().effectiveAccent(scheme.secondary.toArgb(), surface)
                        assertEquals(surface, (host.background as ColorDrawable).color)
                        assertEquals(scheme.surfaceContainerHigh.toArgb(), fill)
                        assertEquals(accent, tabFill)
                        assertTrue(ColorUtils.calculateContrast(search.currentTextColor, fill) >= 4.5)
                        assertTrue(ColorUtils.calculateContrast(search.currentHintTextColor, fill) >= 4.5)
                        assertTrue(ColorUtils.calculateContrast(tab.currentTextColor, tabFill) >= 4.5)
                    }

                    val vesna = if (dark) LauncherPalette.VESNA.darkScheme else LauncherPalette.VESNA.lightScheme
                    assertColors(vesna)

                    val dynamic = vesna.copy(
                        surface = ComposeColor(if (dark) 0xFF17101F else 0xFFFFF7F2),
                        surfaceContainerHigh = ComposeColor(if (dark) 0xFF3B283C else 0xFFF4E0CF),
                        secondary = ComposeColor(if (dark) 0xFFD9B5C8 else 0xFF765665),
                    )
                    context.installPalette(ResolvedPalette(LauncherPalette.SYSTEM,
                        if (dark) LauncherPalette.VESNA.lightScheme else dynamic,
                        if (dark) dynamic else LauncherPalette.VESNA.darkScheme))
                    appearance.palette = LauncherPalette.SYSTEM
                    host.refreshSurfaceStyle()
                    assertColors(dynamic)

                    val replacement = dynamic.copy(
                        surfaceContainerHigh = ComposeColor(if (dark) 0xFF263B35 else 0xFFDDEBDD),
                        secondary = ComposeColor(if (dark) 0xFFA8D4C0 else 0xFF426B57),
                    )
                    context.installPalette(ResolvedPalette(LauncherPalette.SYSTEM,
                        if (dark) LauncherPalette.VESNA.lightScheme else replacement,
                        if (dark) replacement else LauncherPalette.VESNA.darkScheme))
                    host.refreshSurfaceStyle()
                    assertColors(replacement)
                } finally {
                    host.close()
                    content.removeView(host)
                }
            }
        }
    }

    @Test
    fun styledDrawerSearchRemainsReadableInDarkModeWithLargeText() {
        var temporary: DrawerView? = null
        try {
            scenario!!.onActivity { activity ->
                val configuration = Configuration(activity.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
                    fontScale = 1.8f
                }
                val configured = activity.createConfigurationContext(configuration)
                val base = object : ContextWrapper(activity) {
                    private var inflater: LayoutInflater? = null
                    override fun getResources() = configured.resources
                    override fun getSystemService(name: String): Any? =
                        if (name == Context.LAYOUT_INFLATER_SERVICE) {
                            inflater ?: LayoutInflater.from(activity).cloneInContext(this).also { inflater = it }
                        } else super.getSystemService(name)
                }
                val host = DrawerView(isolated(base))
                temporary = host
                val styles = SurfaceStylePreferences(host.context)
                styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, Color.WHITE)
                styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, Color.WHITE)
                styles.setMinimumTextContrast(StyleSurface.DRAWER_SEARCH, 70)
                styles.setMinimumTextToneDifference(StyleSurface.DRAWER_SEARCH, 50)
                host.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(0L, 10L, 11L), true) }
                host.layoutDirection = View.LAYOUT_DIRECTION_RTL
                activity.findViewById<FrameLayout>(android.R.id.content).addView(
                    host, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                host.submitApps(fixture)
                host.open(showKeyboard = false)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val deadline = SystemClock.uptimeMillis() + 5_000
            var visible = false
            var diagnostic = ""
            while (SystemClock.uptimeMillis() < deadline) {
                scenario!!.onActivity {
                    val search = requireNotNull(temporary).findViewById<EditText>(R.id.drawer_search)
                    val rect = Rect()
                    visible = search.isAttachedToWindow && search.isShown &&
                        search.getGlobalVisibleRect(rect) && !rect.isEmpty
                    if (!visible) {
                        val snapshot = mutableListOf<String>()
                        var view: View? = search
                        while (view != null) {
                            val current = view
                            val global = Rect()
                            val hasGlobal = current.getGlobalVisibleRect(global)
                            snapshot.add(
                                "${current.javaClass.name} id=${current.id} visibility=${current.visibility} " +
                                    "shown=${current.isShown} attached=${current.isAttachedToWindow} " +
                                    "laidOut=${current.isLaidOut} width=${current.width} height=${current.height} " +
                                    "bounds=${current.left},${current.top},${current.right},${current.bottom} " +
                                    "translation=${current.translationX},${current.translationY} " +
                                    "globalVisibleRect=$global hasGlobalVisibleRect=$hasGlobal",
                            )
                            view = current.parent as? View
                        }
                        diagnostic = snapshot.joinToString("\n")
                    }
                }
                if (visible) break
                SystemClock.sleep(25)
            }
            assertTrue("Timed out waiting for the search view to become visible:\n$diagnostic", visible)
            scenario!!.onActivity {
                val host = requireNotNull(temporary)
                val search = host.findViewById<EditText>(R.id.drawer_search)
                val bar = host.findViewById<View>(R.id.drawer_search_bar)
                val fill = (bar.background.current as GradientDrawable).color!!.defaultColor
                assertTrue(search.isShown)
                assertEquals(View.LAYOUT_DIRECTION_RTL, search.layoutDirection)
                assertEquals(Color.WHITE, fill)
                assertTrue(ColorUtils.calculateContrast(search.currentTextColor, fill) >= 7.0)
                assertTrue(ColorUtils.calculateContrast(search.currentHintTextColor, fill) >= 7.0)
                assertTrue(search.height - search.paddingTop - search.paddingBottom >= search.paint.fontMetricsInt.run { bottom - top })
                assertTrue(search.getGlobalVisibleRect(Rect()))
                assertEquals(
                    SurfaceStylePreferences(host.context).get(StyleSurface.DRAWER_SEARCH).readableText(Color.WHITE, fill),
                    search.currentTextColor,
                )

                val styles = SurfaceStylePreferences(host.context)
                val requestedText = 0xFF757575.toInt()
                styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, Color.BLACK)
                styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, requestedText)
                styles.setMinimumTextContrast(StyleSurface.DRAWER_SEARCH, 45)
                styles.setMinimumTextToneDifference(StyleSurface.DRAWER_SEARCH, 20)
                host.refreshSurfaceStyle()
                assertEquals(requestedText, search.currentTextColor)

                styles.setMinimumTextToneDifference(StyleSurface.DRAWER_SEARCH, 50)
                host.refreshSurfaceStyle()
                val style = styles.get(StyleSurface.DRAWER_SEARCH)
                assertEquals(style.readableText(requestedText, Color.BLACK), search.currentTextColor)
                assertNotEquals(requestedText, search.currentTextColor)
                assertEquals(requestedText, style.text)
            }
        } finally {
            scenario!!.onActivity { (temporary?.parent as? ViewGroup)?.removeView(temporary) }
        }
    }

    @Test
    fun drawerSearchColorsDoNotRecolorDrawerOrDisturbPausedWorkSearch() = onDrawer { host ->
        val styles = SurfaceStylePreferences(host.context)
        val blue = 0xFF001040.toInt()
        styles.set(StyleSurface.DRAWER, StyleColorRole.SURFACE, Color.WHITE)
        styles.set(StyleSurface.DRAWER, StyleColorRole.TEXT, Color.BLACK)
        styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, blue)
        styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, blue)
        styles.setMinimumTextContrast(StyleSurface.DRAWER_SEARCH, 70)
        styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, Color.RED)
        styles.set(StyleSurface.FEED_SEARCH, StyleColorRole.SURFACE, Color.GREEN)
        host.tabBarPlacement = DrawerTabBarPlacement.TOP
        host.profileAccessProvider = { DrawerProfileAccess(setOf(0L), true, setOf(0L, 11L), setOf(11L), 0L) }
        host.workProfileUserSerial = 11L
        host.selectWorkTab(true)
        host.workAppsPaused = true
        val search = host.findViewById<EditText>(R.id.drawer_search)
        assertTrue(search.requestFocus())
        search.setText("unmatched")
        search.setSelection(3)
        host.refreshSurfaceStyle()
        val bar = host.findViewById<View>(R.id.drawer_search_bar)
        fun fill() = (bar.background.current as GradientDrawable).color!!.defaultColor
        assertEquals(blue, fill())
        assertEquals(Color.WHITE, (host.background as ColorDrawable).color)
        assertTrue(ColorUtils.calculateContrast(search.currentTextColor, blue) >= 7.0)
        assertTrue(ColorUtils.calculateContrast(search.currentHintTextColor, blue) >= 7.0)
        assertTrue(host.workTabActive)
        assertTrue(host.findViewById<View>(R.id.drawer_work_paused).isShown)
        assertEquals("unmatched", search.text.toString())
        assertEquals(3, search.selectionStart)
        assertTrue(search.hasFocus())
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            host.layoutDirection = direction
            assertEquals(blue, fill())
            assertTrue(search.isFocusable)
            val node = search.createAccessibilityNodeInfo()
            try {
                assertTrue(node.isEditable)
            } finally {
                node.recycle()
            }
        }
        styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, null)
        styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, null)
        styles.resetMinimumTextContrast(StyleSurface.DRAWER_SEARCH)
        host.refreshSurfaceStyle()
        assertNotEquals(blue, fill())
        assertEquals(Color.RED, styles.get(StyleSurface.HOME_SEARCH).surface)
        assertEquals(Color.GREEN, styles.get(StyleSurface.FEED_SEARCH).surface)
    }

    @Test
    fun drawerStyleRefreshKeepsWorkSearchAndNamedBackgroundFallback() = onDrawer { host ->
        val drawerPrefs = DrawerPreferences(host.context)
        val stylePrefs = SurfaceStylePreferences(host.context)
        val surface = StyleSurface.DRAWER
        val previousNamed = drawerPrefs.background
        val previousStyle = stylePrefs.get(surface)
        val accent = 0xFF005A47.toInt()
        try {
            stylePrefs.setMinimumTextContrast(surface, MIN_STYLE_TEXT_CONTRAST)
            stylePrefs.setMinimumAccentContrast(surface, 20)
            drawerPrefs.background = DrawerBackgroundMode.SAGE
            stylePrefs.set(surface, StyleColorRole.SURFACE, null)
            stylePrefs.set(surface, StyleColorRole.TEXT, Color.WHITE)
            stylePrefs.set(surface, StyleColorRole.ACCENT, accent)
            val dark = (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val sage = if (dark) DrawerBackgroundMode.SAGE.darkArgb else DrawerBackgroundMode.SAGE.lightArgb

            host.tabBarPlacement = DrawerTabBarPlacement.TOP
            host.workProfileUserSerial = 11L
            host.selectWorkTab(true)
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertTrue(search.requestFocus())
            search.setText("unmatched Vesna fixture")
            search.setSelection(2)
            host.refreshSurfaceStyle()
            assertEquals(sage, (host.background as ColorDrawable).color)

            stylePrefs.set(surface, StyleColorRole.SURFACE, Color.WHITE)
            host.refreshSurfaceStyle()
            assertEquals(Color.WHITE, (host.background as ColorDrawable).color)
            assertEquals("unmatched Vesna fixture", search.text.toString())
            assertTrue(search.hasFocus())
            assertEquals(2, search.selectionStart)
            val work = host.findViewById<TextView>(R.id.drawer_tab_work)
            assertTrue(host.workTabActive && work.isSelected)
            assertEquals(Color.WHITE, work.currentTextColor)
            val workRipple = (work.background as InsetDrawable).drawable as RippleDrawable
            val workFill = workRipple.getDrawable(0).current as GradientDrawable
            assertEquals(accent, workFill.color!!.defaultColor)
            val requestedAccent = 0xFF999999.toInt()
            stylePrefs.set(surface, StyleColorRole.ACCENT, requestedAccent)
            host.refreshSurfaceStyle()
            fun selectedFill(): Int = (((work.background as InsetDrawable).drawable as RippleDrawable).getDrawable(0).current as GradientDrawable).color!!.defaultColor
            assertEquals(requestedAccent, selectedFill())
            stylePrefs.setMinimumAccentContrast(surface, 50)
            host.refreshSurfaceStyle()
            assertEquals(stylePrefs.get(surface).effectiveAccent(requestedAccent, Color.WHITE), selectedFill())
            assertNotEquals(requestedAccent, selectedFill())
            assertEquals(requestedAccent, stylePrefs.get(surface).accent)
            stylePrefs.setMinimumAccentContrast(surface, 20)
            host.refreshSurfaceStyle()
            assertEquals(requestedAccent, selectedFill())
            val empty = host.findViewById<TextView>(R.id.drawer_no_results)
            assertTrue(empty.isShown)
            assertEquals(Color.BLACK, empty.currentTextColor)

            val searchFill = (host.findViewById<View>(R.id.drawer_search_bar).background.current as GradientDrawable)
                .color!!.defaultColor
            assertTrue(ColorUtils.calculateContrast(search.currentTextColor, searchFill) >= 4.5)
            assertTrue(ColorUtils.calculateContrast(search.currentHintTextColor, searchFill) >= 4.5)

            val gray = 0xFF707070.toInt()
            stylePrefs.set(surface, StyleColorRole.TEXT, gray)
            host.refreshSurfaceStyle()
            assertEquals(gray, empty.currentTextColor)

            stylePrefs.setMinimumTextContrast(surface, MAX_STYLE_TEXT_CONTRAST)
            host.refreshSurfaceStyle()
            assertTrue(ColorUtils.calculateContrast(empty.currentTextColor, Color.WHITE) >= 7.0)

            stylePrefs.set(surface, StyleColorRole.SURFACE, null)
            host.refreshSurfaceStyle()
            assertEquals(sage, (host.background as ColorDrawable).color)
        } finally {
            drawerPrefs.background = previousNamed
            stylePrefs.setMinimumTextContrast(surface, previousStyle.minimumTextContrast)
            stylePrefs.setMinimumAccentContrast(surface, previousStyle.minimumAccentContrast)
            stylePrefs.set(surface, StyleColorRole.SURFACE, previousStyle.surface)
            stylePrefs.set(surface, StyleColorRole.TEXT, previousStyle.text)
            stylePrefs.set(surface, StyleColorRole.ACCENT, previousStyle.accent)
            host.refreshSurfaceStyle()
        }
    }

    private fun awaitDrawerState(message: String, ready: (DrawerView) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var matched = false
            onDrawer { matched = ready(it) }
            if (matched) return
            SystemClock.sleep(30)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }

    @Test
    fun drawerSearchPlacementKeepsTabsAndGlobalSearchAccessible() {
        fun bounds(view: View) = Rect().also { view.getGlobalVisibleRect(it) }
        onDrawer { host ->
            host.tabBarPlacement = DrawerTabBarPlacement.BOTTOM
            DrawerPreferences(host.context).searchBarPlacement = DrawerTabBarPlacement.BOTTOM
            host.applyContentInsets(Insets.of(0, 0, 0, host.height / 3))
            host.refreshSurfaceStyle()
        }
        awaitDrawerState("The bottom search field is above tabs and the keyboard, below apps") { host ->
            val field = bounds(host.findViewById(R.id.drawer_search))
            val tabs = bounds(host.findViewById(R.id.drawer_tabs_scroller))
            val apps = bounds(host.findViewById(R.id.drawer_grid_scroll))
            !field.isEmpty && !tabs.isEmpty && !apps.isEmpty && field.top >= apps.bottom &&
                field.bottom <= tabs.top && tabs.bottom <= bounds(host).bottom - host.height / 3
        }
        setQuery("elder")
        assertVisibleLabels(listOf("Elderberry"))
        onDrawer { host ->
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertTrue(search.requestFocus())
            DrawerPreferences(host.context).searchBarPlacement = DrawerTabBarPlacement.NONE
            host.refreshSurfaceStyle()
            assertFalse(search.isShown)
            assertFalse(search.hasFocus())
            assertTrue(search.text.isEmpty())
            assertFalse(host.findViewById<View>(R.id.drawer_clear_search).isShown)
            assertTrue(host.findViewById<View>(R.id.drawer_close).isShown)
        }
        assertVisibleLabels(fixture.map { it.label })
        onDrawer { host ->
            host.applyContentInsets(Insets.NONE)
            host.tabBarPlacement = DrawerTabBarPlacement.NONE
            host.workProfileUserSerial = 10L
            val workSwitch = host.findViewWithTag<View>("drawer:profile-switch")
            assertTrue(workSwitch.isShown)
            assertTrue(workSwitch.requestFocusFromTouch())
            host.workProfileUserSerial = null
            assertTrue(host.findViewById<View>(R.id.drawer_close).hasFocus())
            host.openSearch()
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertTrue(search.isShown && search.hasFocus())
            host.open(showKeyboard = true)
            assertFalse(search.isShown)
            assertFalse(search.hasFocus())
            DrawerPreferences(host.context).searchBarPlacement = DrawerTabBarPlacement.TOP
            host.refreshSurfaceStyle()
        }
        awaitDrawerState("Top puts the field before results again") { host ->
            val field = bounds(host.findViewById(R.id.drawer_search))
            !field.isEmpty && field.bottom <= bounds(host.findViewById(R.id.drawer_grid_scroll)).top
        }
    }

    @Test
    fun drawerTransitionsFinishVisibleEvenWhenCloseIsInterrupted() {
        for (transition in DrawerTransition.entries) {
            onDrawer { host ->
                DrawerPreferences(host.context).transition = transition
                host.close()
            }
            awaitDrawerState("$transition did not close") { it.visibility == View.GONE }
            onDrawer { host ->
                host.open(showKeyboard = false)
                when (transition) {
                    DrawerTransition.SLIDE_UP -> assertTrue(host.translationY > 0f)
                    DrawerTransition.ZOOM -> assertTrue(host.scaleX < 1f && host.scaleY < 1f)
                    DrawerTransition.FADE -> assertTrue(host.alpha < 1f && host.scaleX == 1f && host.translationY == 0f)
                }
                host.close()
                host.open(showKeyboard = false)
            }
            awaitDrawerState("$transition left the app drawer obscured") {
                it.isShown && it.translationY == 0f && it.alpha == 1f && it.scaleX == 1f && it.scaleY == 1f &&
                    it.findViewById<View>(R.id.drawer_list).isShown
            }
        }
    }

    @Test
    fun searchNarrowsShowsEmptyStateAndRestore() {
        onDrawer { host ->
            host.tabBarPlacement = DrawerTabBarPlacement.TOP
            assertTrue(host.findViewById<View>(R.id.drawer_tabs_scroller).isShown)
        }

        // The unfiltered drawer preserves the supplied order.
        assertVisibleLabels(fixture.map { it.label })
        assertNoResults(false)

        // Mixed-case query narrows to a single entry.
        setQuery("eLd")
        onDrawer { assertFalse(it.findViewById<View>(R.id.drawer_tabs_scroller).isShown) }
        assertVisibleLabels(listOf("Elderberry"))
        assertNoResults(false)

        // Mixed-case query hitting a lowercase fixture label.
        setQuery("AMber")
        assertVisibleLabels(listOf("amber fox"))
        assertNoResults(false)

        // Both matches keep their supplied order.
        setQuery("rY")
        assertVisibleLabels(listOf("Elderberry", "Cherry"))
        assertNoResults(false)

        // No match shows the empty state.
        setQuery("zzz")
        assertVisibleLabels(emptyList())
        assertNoResults(true)

        // Use the visible control, not setText, to prove the user can recover.
        onDrawer { host ->
            val clear = host.findViewById<View>(R.id.drawer_clear_search)
            assertTrue(clear.isShown)
            clear.performClick()
            assertTrue(host.findViewById<EditText>(R.id.drawer_search).hasFocus())
            assertEquals(View.GONE, clear.visibility)
            assertTrue(host.findViewById<View>(R.id.drawer_tabs_scroller).isShown)
        }
        assertVisibleLabels(fixture.map { it.label })
        assertNoResults(false)
    }

    @Test
    fun fastScrollbarToggleKeepsContentAndSupportsDynamicUpdatesInEveryMode() {
        val apps = List(100) { app("fixture.rail", ".A$it", "Alpha $it") } +
            listOf(app("fixture.rail", ".B", "Beta"), app("fixture.rail", ".C", "Cedar"))
        val expanded = apps + app("fixture.rail", ".Z", "Zulu")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        fun rail(host: DrawerView) = host.findViewById<DrawerFastScroller>(R.id.drawer_fast_scroller)
        fun await(message: String, condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                if (condition()) return
                SystemClock.sleep(50)
            }
            throw AssertionError(message)
        }
        fun shown(): Boolean {
            var result = false
            onDrawer { result = rail(it).isShown }
            return result
        }
        fun accessibleRail(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val description = targetContext.getString(R.string.drawer_fast_scroll)
            fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                node ?: return null
                if (node.isVisibleToUser && node.contentDescription?.toString() == description) return node
                for (index in 0 until node.childCount) find(node.getChild(index))?.let { return it }
                return null
            }
            return find(automation.rootInActiveWindow)
        }

        onDrawer {
            it.layoutMode = DrawerLayoutMode.GRID
            it.gridConfiguration = DrawerGrid(6, 3, 6, 3)
            it.submitApps(apps)
        }
        assertVisibleLabels(apps.map { it.label })
        await("Fast scrollbar did not appear", ::shown)
        awaitDrawerState("The scrollbar must not cover the last column before the first interaction") { host ->
            val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
            val bar = rail(host)
            bar.isShown && scroll.width > 0 && (scroll.right <= bar.left || scroll.left >= bar.right)
        }
        await("Fast scrollbar missing from accessibility tree") { accessibleRail() != null }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            val layout = list.layoutManager as GridLayoutManager
            val margin = (host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll).layoutParams as ViewGroup.MarginLayoutParams).marginEnd
            val first = layout.findFirstVisibleItemPosition()
            assertTrue(rail(host).requestFocus())
            host.fastScrollbar = false
            assertTrue(host.findViewById<EditText>(R.id.drawer_search).hasFocus())
            assertFalse(rail(host).isShown)
            assertFalse(rail(host).isEnabled)
            assertEquals(first, layout.findFirstVisibleItemPosition())
            assertEquals(margin, (host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll).layoutParams as ViewGroup.MarginLayoutParams).marginEnd)
            assertFalse(rail(host).performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertFalse(rail(host).performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 1f) }))
            assertFalse(rail(host).onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
            val node = rail(host).createAccessibilityNodeInfo()
            try {
                assertTrue(node.actionList.none { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
            } finally {
                node.recycle()
            }
            val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0)
            try { assertFalse(rail(host).onTouchEvent(event)) } finally { event.recycle() }
        }
        await("Disabled fast scrollbar remained accessible") { accessibleRail() == null }
        onDrawer { it.submitApps(expanded) }
        assertVisibleLabels(expanded.map { it.label })
        assertFalse(shown())
        setQuery("Beta")
        assertVisibleLabels(listOf("Beta"))
        onDrawer { assertFalse(rail(it).isShown) }
        setQuery("")
        assertVisibleLabels(expanded.map { it.label })
        onDrawer { it.fastScrollbar = true }
        await("Fast scrollbar did not return after re-enabling", ::shown)
        await("Re-enabled fast scrollbar missing from accessibility tree") { accessibleRail() != null }
        onDrawer { host ->
            val scroller = rail(host)
            scroller.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0f) })
            val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 3f) }
            assertTrue(scroller.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
            assertEquals("Z", ViewCompat.getStateDescription(scroller))
        }
        await("The re-enabled scrollbar did not reach the last app") {
            var reached = false
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                reached = (list.layoutManager as GridLayoutManager).findLastVisibleItemPosition() == expanded.lastIndex
            }
            reached
        }
        onDrawer { host ->
            val scroller = rail(host)
            val time = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, scroller.width / 2f, scroller.height / 2f, 0)
            try { assertTrue(scroller.onTouchEvent(down)) } finally { down.recycle() }
            assertTrue(host.findViewById<View>(R.id.drawer_section_indicator).isShown)
            host.fastScrollbar = false
            assertFalse(host.findViewById<View>(R.id.drawer_section_indicator).isShown)
            host.fastScrollbar = true
        }
        await("Fast scrollbar did not recover after an interrupted drag", ::shown)
        onDrawer { it.layoutMode = DrawerLayoutMode.LIST }
        await("Fast scrollbar did not appear in list mode", ::shown)
        onDrawer { host ->
            rail(host).performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0f) })
            val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 3f) }
            assertTrue(rail(host).performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
            assertEquals("Z", ViewCompat.getStateDescription(rail(host)))
            host.fastScrollbar = false
            assertFalse(rail(host).isShown)
            host.fastScrollbar = true
        }
        await("Fast scrollbar did not return in list mode", ::shown)
        await("List-mode scrollbar did not reach the last app") {
            var reached = false
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                reached = (list.layoutManager as GridLayoutManager).findLastVisibleItemPosition() == expanded.lastIndex
            }
            reached
        }
        onDrawer { it.layoutMode = DrawerLayoutMode.PAGED }
        await("Paged drawer did not retain the fixture") {
            var ready = false
            onDrawer { host ->
                val pager = host.findViewById<DrawerPager>(R.id.drawer_pager)
                ready = pager.positionOf(expanded.first().key) >= 0 && pager.positionOf(expanded.last().key) >= 0
            }
            ready
        }
        onDrawer { host ->
            val pager = host.findViewById<DrawerPager>(R.id.drawer_pager)
            val first = pager.positionOf(expanded.first().key)
            val last = pager.positionOf(expanded.last().key)
            host.fastScrollbar = false
            assertFalse(rail(host).isShown)
            host.fastScrollbar = true
            assertFalse(rail(host).isShown)
            assertEquals(first, pager.positionOf(expanded.first().key))
            assertEquals(last, pager.positionOf(expanded.last().key))
        }
    }

    @Test
    fun enlargedConfiguredGridKeepsFastScrollbarAndHorizontalAccess() {
        val apps = List(120) { app("fixture.enlarged-rail", ".A$it", "Alpha $it") } +
            app("fixture.enlarged-rail", ".Z", "Zulu")
        fun rail(host: DrawerView) = host.findViewById<DrawerFastScroller>(R.id.drawer_fast_scroller)
        fun scroll(host: DrawerView) = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
        fun list(host: DrawerView) = host.findViewById<RecyclerView>(R.id.drawer_list)
        fun await(description: String, condition: (DrawerView) -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                onDrawer { ready = condition(it) }
                if (ready) return
                SystemClock.sleep(50)
            }
            throw AssertionError("Timed out waiting for $description")
        }
        var tightWidth = 0
        var roomyWidth = 0
        try {
            onDrawer { host ->
                val content = host.getChildAt(0)
                val padding = content.paddingLeft + content.paddingRight + list(host).paddingLeft + list(host).paddingRight
                val normalGridWidth = 3 * drawerGridCellWidth(host.context, DrawerLabelStyle(), 1f)
                val gutter = rail(host).layoutParams.width
                tightWidth = padding + normalGridWidth + gutter / 2
                roomyWidth = padding + normalGridWidth + gutter + (8 * host.resources.displayMetrics.density).toInt()
                host.layoutParams = host.layoutParams.apply { width = tightWidth }
                host.layoutMode = DrawerLayoutMode.GRID
                host.gridConfiguration = DrawerGrid(6, 3, 6, 3)
                host.showFrequentApps = false
                host.fastScrollbar = true
                host.submitApps(apps)
            }
            await("normal grid without room for a rail") { host ->
                host.width == tightWidth && !host.isLayoutRequested && !list(host).isLayoutRequested &&
                    list(host).adapter?.itemCount == apps.size && list(host).canScrollVertically(1)
            }
            onDrawer { host ->
                assertFalse("A rail must not force a fitting normal grid to overflow", rail(host).isShown)
                assertFalse(scroll(host).canScrollHorizontally(-1))
                assertFalse(scroll(host).canScrollHorizontally(1))
                host.layoutParams = host.layoutParams.apply { width = roomyWidth }
            }
            await("normal grid with a rail") { host ->
                host.width == roomyWidth && !host.isLayoutRequested && rail(host).isShown
            }
            onDrawer { host ->
                assertFalse(scroll(host).canScrollHorizontally(-1))
                assertFalse(scroll(host).canScrollHorizontally(1))
                host.labelStyle = DrawerLabelStyle(true, 130, LabelFont.LIGHT, true, false)
                host.iconScale = 1.3f
            }
            await("enlarged grid with horizontal scrolling and a rail") { host ->
                !host.isLayoutRequested && !list(host).isLayoutRequested &&
                    rail(host).isShown && list(host).width > scroll(host).width
            }
            onDrawer { host ->
                assertTrue(rail(host).isEnabled)
                assertEquals(rail(host).width, (scroll(host).layoutParams as ViewGroup.MarginLayoutParams).marginEnd)
                host.fastScrollbar = false
                assertFalse(rail(host).isShown)
                assertFalse(rail(host).isEnabled)
                host.fastScrollbar = true
            }
            await("re-enabled rail") { rail(it).isShown && rail(it).isEnabled }

            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                onDrawer { host ->
                    host.layoutDirection = direction
                    val max = (list(host).width - scroll(host).width).coerceAtLeast(0)
                    scroll(host).scrollTo(if (direction == View.LAYOUT_DIRECTION_RTL) max else 0, 0)
                }
                await("the first full tile in direction $direction") { host ->
                    val tile = list(host).findViewHolderForAdapterPosition(0)?.itemView
                    val visible = Rect()
                    !host.isLayoutRequested && tile != null && tile.getGlobalVisibleRect(visible) && visible.width() == tile.width
                }
                onDrawer { host ->
                    val tile = list(host).findViewHolderForAdapterPosition(0)!!.itemView
                    val artwork = tile.findViewById<View>(R.id.app_icon)
                    val baseArtwork = host.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                    assertEquals((baseArtwork * 1.3f + 0.5f).toInt(), artwork.width)
                    val horizontalAction = if (direction == View.LAYOUT_DIRECTION_RTL) {
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id
                    } else {
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id
                    }
                    val node = scroll(host).createAccessibilityNodeInfo()
                    try {
                        assertTrue(node.isScrollable)
                        assertTrue(node.actionList.any { it.id == horizontalAction })
                    } finally {
                        node.recycle()
                    }
                    assertTrue(scroll(host).performAccessibilityAction(horizontalAction, null))
                }
                await("an accessible horizontal scroll in direction $direction") { host ->
                    !scroll(host).canScrollHorizontally(if (direction == View.LAYOUT_DIRECTION_RTL) -1 else 1)
                }
                await("the last full tile in direction $direction") { host ->
                    val tile = list(host).findViewHolderForAdapterPosition(2)?.itemView
                    val visible = Rect()
                    val railBounds = Rect()
                    tile != null && tile.getGlobalVisibleRect(visible) && visible.width() == tile.width &&
                        rail(host).getGlobalVisibleRect(railBounds) && !Rect.intersects(visible, railBounds)
                }
            }

            onDrawer { host ->
                val node = rail(host).createAccessibilityNodeInfo()
                try {
                    assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
                } finally {
                    node.recycle()
                }
                val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 1f) }
                assertTrue(rail(host).performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
                assertEquals("Z", ViewCompat.getStateDescription(rail(host)))
            }
            await("fast scrolling to the last app") { host ->
                (list(host).layoutManager as GridLayoutManager).findLastVisibleItemPosition() == apps.lastIndex
            }

            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply { width = (96 * host.resources.displayMetrics.density).toInt() }
            }
            await("rail hidden in a too-narrow viewport") { host -> !host.isLayoutRequested && !rail(host).isShown }
            onDrawer { host -> host.layoutParams = host.layoutParams.apply { width = roomyWidth } }
            await("rail restored when the viewport widens") { host ->
                host.width == roomyWidth && !host.isLayoutRequested && rail(host).isShown
            }
        } finally {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
                host.gridConfiguration = null
                host.labelStyle = DrawerLabelStyle()
                host.iconScale = 1f
                host.layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
        }
    }

    @Test
    fun fastScrollerCanAdvancePastSectionsThatShareTheBottomViewport() {
        val apps = List(100) { app("fixture.fast", ".A$it", "Aster $it") } +
            listOf(
                app("fixture.fast", ".B", "Birch"),
                app("fixture.fast", ".C", "Clover"),
                app("fixture.fast", ".Yu", "Юла"),
            )
        onDrawer { it.submitApps(apps) }
        assertVisibleLabels(apps.map { it.label })
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        fun rail(host: DrawerView) = host.findViewById<View>(R.id.drawer_fast_scroller)

        onDrawer { host ->
            assertTrue(rail(host).isShown)
            assertTrue(rail(host).requestFocus())
            val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 1f) }
            assertTrue(rail(host).performAccessibilityAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args,
            ))
        }
        instrumentation.waitForIdleSync()
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            assertTrue("The jump must bring Birch into the viewport",
                (0 until list.childCount).any { list.getChildAt(it).contentDescription == "Birch" })
            assertEquals("B", ViewCompat.getStateDescription(rail(host)))
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        instrumentation.waitForIdleSync()
        onDrawer { host ->
            assertEquals("C", ViewCompat.getStateDescription(rail(host)))
            assertTrue(rail(host).performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertEquals("Ю", ViewCompat.getStateDescription(rail(host)))
        }
        setQuery("birch")
        assertVisibleLabels(listOf("Birch"))
        onDrawer { host ->
            assertTrue("A filter must remove the rail from navigation", !rail(host).isShown)
            host.findViewById<View>(R.id.drawer_clear_search).performClick()
        }
        assertVisibleLabels(apps.map { it.label })
        instrumentation.waitForIdleSync()
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            assertTrue(rail(host).isShown)
            assertEquals(0, (list.layoutManager as GridLayoutManager).findFirstVisibleItemPosition())
        }
    }

    @Test
    fun configuredGridUsesTheCurrentResourceOrientation() {
        fun tileHeight(orientation: Int, expectedSpans: Int): Int {
            var temporary: DrawerView? = null
            try {
                scenario!!.onActivity { activity ->
                    val configuration = Configuration(activity.resources.configuration).apply {
                        this.orientation = orientation
                    }
                    val orientedResources = activity.createConfigurationContext(configuration).resources
                    val context = object : ContextWrapper(activity) {
                        private var inflater: LayoutInflater? = null
                        override fun getResources() = orientedResources
                        override fun getSystemService(name: String): Any? =
                            if (name == Context.LAYOUT_INFLATER_SERVICE) {
                                inflater ?: activity.layoutInflater.cloneInContext(this).also { inflater = it }
                            } else super.getSystemService(name)
                    }
                    val host = DrawerView(context)
                    temporary = host
                    host.profileAccessProvider = { required ->
                        DrawerProfileAccess(required + setOf(0L, 10L, 11L), true)
                    }
                    host.gridConfiguration = DrawerGrid(1, 2, 12, 3)
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        host,
                        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    host.submitApps(fixture)
                    host.open()
                }
                val deadline = SystemClock.uptimeMillis() + 5_000
                while (SystemClock.uptimeMillis() < deadline) {
                    var height = 0
                    scenario!!.onActivity {
                        val list = temporary!!.findViewById<RecyclerView>(R.id.drawer_list)
                        val gridCellHeight = (list.adapter as DrawerAppsAdapter).gridCellHeight
                        val tileHeight = list.findViewHolderForAdapterPosition(0)?.itemView?.height ?: 0
                        if ((list.layoutManager as GridLayoutManager).spanCount == expectedSpans &&
                            gridCellHeight > 0 && tileHeight == gridCellHeight
                        ) {
                            height = tileHeight
                        }
                    }
                    if (height > 0) return height
                    SystemClock.sleep(50)
                }
                throw AssertionError("Timed out waiting for $expectedSpans spans and a laid out tile")
            } finally {
                scenario!!.onActivity { (temporary?.parent as? ViewGroup)?.removeView(temporary) }
            }
        }

        val portraitHeight = tileHeight(Configuration.ORIENTATION_PORTRAIT, 2)
        val landscapeHeight = tileHeight(Configuration.ORIENTATION_LANDSCAPE, 3)
        val minimum = ceil(48 * targetContext.resources.displayMetrics.density).toInt()
        assertTrue("Portrait tile must be at least 48dp", portraitHeight >= minimum)
        assertTrue("Landscape tile must be at least 48dp", landscapeHeight >= minimum)
        assertTrue("The 12-row landscape tile must be shorter than the 1-row portrait tile", landscapeHeight < portraitHeight)
    }

    @Test
    fun automaticAndDefaultGridsFitLongLabelsInBothDirections() {
        val apps = List(24) {
            app("fixture.long-label", ".A$it", "Very long fixture application label number $it with additional words to wrap")
        }
        var initialWidth = 0
        var widthLimit = 0
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline && initialWidth <= 0) {
            onDrawer { host ->
                if (host.width > 0) {
                    initialWidth = host.width
                    val density = host.resources.displayMetrics.density
                    widthLimit = (360 * density).toInt()
                }
            }
            if (initialWidth <= 0) SystemClock.sleep(50)
        }
        assertTrue("Timed out waiting for a positive initial drawer width", initialWidth > 0)
        val configurations = listOf(null, DrawerGrid())
        try {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply {
                    width = minOf(initialWidth, widthLimit)
                }
                host.layoutMode = DrawerLayoutMode.GRID
                host.submitApps(apps)
            }
            for (style in listOf(DrawerLabelStyle(), DrawerLabelStyle(true, 130, LabelFont.LIGHT, true, false))) {
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    for (configuration in configurations) {
                        onDrawer { host ->
                            host.labelStyle = style
                            host.layoutDirection = direction
                            host.gridConfiguration = configuration
                        }
                        val deadline = SystemClock.uptimeMillis() + 5_000
                        var ready = false
                        var diagnostic = ""
                        while (SystemClock.uptimeMillis() < deadline) {
                            onDrawer { host ->
                                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                                val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                                val span = (list.layoutManager as? GridLayoutManager)?.spanCount
                                val width = (host.width - host.getChildAt(0).paddingLeft - host.getChildAt(0).paddingRight - list.paddingLeft - list.paddingRight).coerceAtLeast(0)
                                val expected = configuration?.columns(host.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ?: drawerGridColumnCount(width, host.context, style, host.iconScale)
                                val count = list.adapter?.itemCount
                                diagnostic = "direction=$direction configuration=$configuration span=$span expected=$expected listWidth=${list.width} scrollWidth=${scroll.width} hostLayoutRequested=${host.isLayoutRequested} listLayoutRequested=${list.isLayoutRequested} scrollLayoutRequested=${scroll.isLayoutRequested} adapterCount=$count"
                                ready = list.isShown && list.isLaidOut && !host.isLayoutRequested &&
                                    !list.isLayoutRequested && !scroll.isLayoutRequested && span == expected &&
                                    count == apps.size && list.findViewHolderForAdapterPosition(0) != null
                            }
                            if (ready) break
                            SystemClock.sleep(50)
                        }
                        assertTrue("Timed out: $diagnostic", ready)
                        onDrawer { host ->
                            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                            val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                            val span = (list.layoutManager as GridLayoutManager).spanCount
                            val viewport = scroll.width - scroll.paddingLeft - scroll.paddingRight
                            val message = "direction=$direction configuration=$configuration span=$span listWidth=${list.width} scrollWidth=${scroll.width} viewport=$viewport"
                            if (list.width <= viewport) {
                                assertEquals(message, viewport, list.width)
                                assertFalse(message, scroll.canScrollHorizontally(-1))
                                assertFalse(message, scroll.canScrollHorizontally(1))
                            } else {
                                assertTrue(message, configuration != null || span == 1)
                                assertTrue(message, scroll.canScrollHorizontally(-1) || scroll.canScrollHorizontally(1))
                            }
                            for (position in 0 until minOf(span, apps.size)) {
                                val tile = list.findViewHolderForAdapterPosition(position)?.itemView
                                assertTrue("$message missing tile $position", tile != null)
                                if (list.width > viewport) scroll.scrollTo(list.left + tile!!.left, 0)
                                val visible = Rect()
                                assertTrue("$message tile=$position width=${tile!!.width} visible=$visible",
                                    tile.getGlobalVisibleRect(visible) &&
                                        if (tile.width > viewport) !visible.isEmpty else visible.width() == tile.width)
                            }
                        }
                    }
                }
            }
        } finally {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
                host.gridConfiguration = null
                host.labelStyle = DrawerLabelStyle()
                host.layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
        }
    }

    @Test
    fun denseGridScrollsWithoutCrushingTargetsAndListAndSearchStillWork() {
        val apps = List(36) { app("fixture.dense", ".A$it", "Grid ${it.toString().padStart(3, '0')}") }
        var target = 0
        fun settled(description: String, condition: (DrawerView) -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                onDrawer { ready = condition(it) }
                if (ready) return
                SystemClock.sleep(50)
            }
            throw AssertionError("Timed out waiting for $description")
        }
        fun firstTile(host: DrawerView): AppIconView? =
            host.findViewById<RecyclerView>(R.id.drawer_list)
                .findViewHolderForAdapterPosition(0)?.itemView as? AppIconView
        fun spans(host: DrawerView) =
            (host.findViewById<RecyclerView>(R.id.drawer_list).layoutManager as GridLayoutManager).spanCount

        try {
            onDrawer { host ->
                val density = host.resources.displayMetrics.density
                target = ceil(48 * density).toInt()
                host.layoutParams = host.layoutParams.apply { width = (180 * density).toInt() }
                host.gridConfiguration = DrawerGrid(1, 12, 1, 12)
                host.layoutMode = DrawerLayoutMode.GRID
                host.submitApps(apps)
            }
            settled("12 spans and a laid out tile") { host ->
                spans(host) == 12 && (firstTile(host)?.height ?: 0) > 0 &&
                    (host.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter).gridCellHeight == firstTile(host)?.height
            }
            var originalHeight = 0
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                assertTrue(list.width >= 12 * target)
                assertTrue(scroll.width < list.width)
                originalHeight = firstTile(host)!!.height
                host.gridConfiguration = DrawerGrid(12, 12, 12, 12)
            }
            settled("shorter grid tiles") { host ->
                val height = firstTile(host)?.height ?: 0
                height >= target && height < originalHeight
            }
            onDrawer { host ->
                host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll).fullScroll(View.FOCUS_RIGHT)
            }
            settled("the twelfth tile at the end of the scroller") { host ->
                val tile = host.findViewById<RecyclerView>(R.id.drawer_list)
                    .findViewHolderForAdapterPosition(11)?.itemView as? AppIconView
                val visible = Rect()
                tile != null && tile.getGlobalVisibleRect(visible) && !visible.isEmpty
            }
            onDrawer { host ->
                val tile = host.findViewById<RecyclerView>(R.id.drawer_list)
                    .findViewHolderForAdapterPosition(11)!!.itemView as AppIconView
                assertTrue(tile.measuredWidth >= target)
                assertTrue(tile.measuredHeight >= target)
                assertEquals("Grid 011", tile.contentDescription.toString())
            }
            setQuery("Grid 011")
            settled("the exact search result to be displayed first") { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                list.isShown && host.visibleApps.firstOrNull()?.key == apps[11].key &&
                    (list.adapter as DrawerAppsAdapter).currentList.filterIsInstance<DrawerEntry.App>()
                        .firstOrNull()?.app?.key == apps[11].key
            }
            settled("the first search result at the logical beginning") { host ->
                val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                val tile = firstTile(host)
                val visible = Rect()
                !scroll.canScrollHorizontally(if (scroll.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else -1) &&
                    tile != null && tile.contentDescription?.toString() == "Grid 011" &&
                    tile.height >= drawerGridMinimumRowHeight(host.context, host.labelStyle) &&
                    tile.getGlobalVisibleRect(visible) && !visible.isEmpty
            }
            onDrawer { host ->
                host.findViewById<View>(R.id.drawer_clear_search).performClick()
                host.layoutMode = DrawerLayoutMode.LIST
            }
            var listHeight = 0
            settled("a laid out list row") { host ->
                spans(host) == 1 && (firstTile(host)?.height ?: 0) > 0
            }
            onDrawer { host ->
                listHeight = firstTile(host)!!.height
                host.gridConfiguration = DrawerGrid(1, 1, 1, 1)
            }
            settled("the unchanged list row") { host ->
                spans(host) == 1 && firstTile(host)?.height == listHeight
            }
        } finally {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
            }
        }
    }

    @Test
    fun switchingFromPagedToOverflowingGridShowsLogicalStartAndKeepsLaterHorizontalScroll() {
        val apps = List(24) { app("fixture.switch-grid", ".A$it", "Switch grid ${it.toString().padStart(3, '0')}") }
        val added = app("fixture.switch-grid", ".Extra", "Switch grid extra")
        fun await(label: String, condition: (DrawerView) -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                var ready = false
                onDrawer { ready = condition(it) }
                if (ready) return
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Timed out waiting for $label")
        }
        try {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply {
                    width = (180 * host.resources.displayMetrics.density).toInt()
                }
                host.gridConfiguration = DrawerGrid(1, 12, 1, 12)
            }
            for (direction in listOf(View.LAYOUT_DIRECTION_RTL, View.LAYOUT_DIRECTION_LTR)) {
                onDrawer { host ->
                    host.layoutDirection = direction
                    host.layoutMode = DrawerLayoutMode.LIST
                    host.submitApps(apps)
                }
                await("list in direction $direction") { host ->
                    val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                    list.isShown && (list.layoutManager as GridLayoutManager).spanCount == 1 &&
                        (list.adapter as DrawerAppsAdapter).currentList.size == apps.size
                }
                onDrawer { it.layoutMode = DrawerLayoutMode.PAGED }
                await("paged drawer in direction $direction") { host ->
                    val pager = host.findViewById<DrawerPager>(R.id.drawer_pager)
                    pager.isShown && pager.positionOf(apps.first().key) >= 0
                }
                onDrawer { it.layoutMode = DrawerLayoutMode.GRID }
                await("visible logical grid start in direction $direction") { host ->
                    val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                    val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                    val tile = list.findViewHolderForAdapterPosition(0)?.itemView
                    val visible = Rect()
                    list.isShown && !host.isLayoutRequested && !list.isLayoutRequested &&
                        list.width > scroll.width &&
                        !scroll.canScrollHorizontally(if (direction == View.LAYOUT_DIRECTION_RTL) 1 else -1) &&
                        tile != null && tile.getGlobalVisibleRect(visible) && visible.width() == tile.width
                }
                var manualOffset = -1
                onDrawer { host ->
                    val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                    val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                    val max = (list.width - scroll.width).coerceAtLeast(0)
                    assertTrue(max > 0)
                    scroll.scrollTo(if (direction == View.LAYOUT_DIRECTION_RTL) 0 else max, 0)
                    manualOffset = scroll.scrollX
                    assertTrue(scroll.canScrollHorizontally(if (direction == View.LAYOUT_DIRECTION_RTL) 1 else -1))
                    host.submitApps(apps + added)
                }
                await("manual horizontal scroll after package update in direction $direction") { host ->
                    val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                    val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                    !list.isLayoutRequested &&
                        (list.adapter as DrawerAppsAdapter).currentList.filterIsInstance<DrawerEntry.App>()
                            .any { it.app.key == added.key } && scroll.scrollX == manualOffset
                }
                onDrawer { host ->
                    val saved = Bundle().also(host::saveResultViewport)
                    val parent = host.parent as ViewGroup
                    val params = host.layoutParams
                    parent.removeView(host)
                    val replacement = DrawerView(host.context)
                    replacement.profileAccessProvider = host.profileAccessProvider
                    replacement.gridConfiguration = DrawerGrid(1, 12, 1, 12)
                    replacement.layoutDirection = direction
                    replacement.layoutMode = DrawerLayoutMode.GRID
                    parent.addView(replacement, params)
                    replacement.submitApps(apps + added)
                    replacement.open(showKeyboard = false)
                    replacement.restoreResults(saved, focusedApp = null)
                    drawer = replacement
                }
                await("restored horizontal scroll and fully visible tile in direction $direction") { host ->
                    val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                    val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                    val tile = list.findViewHolderForAdapterPosition(11)?.itemView
                    val visible = Rect()
                    list.isShown && !host.isLayoutRequested && !list.isLayoutRequested &&
                        scroll.scrollX == manualOffset && tile != null &&
                        tile.getGlobalVisibleRect(visible) && visible.width() == tile.width
                }
            }
        } finally {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
                host.gridConfiguration = null
                host.layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
        }
    }

    @Test
    fun pagedDrawerWrapsOnlyWhenEnabledAndSkipsEmptyCellsInBothDirections() {
        val apps = List(5) { app("fixture.wrap", ".A$it", "Wrap $it") }
        fun pager(host: DrawerView) = host.findViewById<DrawerPager>(R.id.drawer_pager)
        fun awaitPage(position: Int) = awaitDrawerState("Expected logical page containing $position") { host ->
            val view = pager(host)
            view.isShown && !view.isLayoutRequested && !view.hasPendingAdapterUpdates() &&
                view.scrollState == RecyclerView.SCROLL_STATE_IDLE &&
                view.identityAt(view.viewportAppPosition()) == DrawerIdentity.App(apps[position].key) &&
                visiblePagedTile(view, apps[position].label) != null
        }
        fun swipe(forward: Boolean, position: Int) {
            onDrawer { host ->
                val view = pager(host)
                val left = forward != (view.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                val start = SystemClock.uptimeMillis() - 120
                fun dispatch(action: Int, time: Long, x: Float) {
                    val event = MotionEvent.obtain(start, start + time, action,
                        view.width * (if (left) 1f - x else x), view.height / 2f, 0)
                    try {
                        view.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                }
                dispatch(MotionEvent.ACTION_DOWN, 0, 0.06f)
                dispatch(MotionEvent.ACTION_MOVE, 30, 0.18f)
                dispatch(MotionEvent.ACTION_MOVE, 60, 0.5f)
                dispatch(MotionEvent.ACTION_MOVE, 90, 0.88f)
                dispatch(MotionEvent.ACTION_UP, 120, 0.94f)
            }
            awaitPage(position)
        }
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            onDrawer { host ->
                host.layoutDirection = direction
                DrawerPreferences(host.context).infiniteScroll = false
                host.gridConfiguration = DrawerGrid(1, 2, 1, 2)
                host.layoutMode = DrawerLayoutMode.PAGED
                host.refreshSurfaceStyle()
                host.submitApps(apps)
                pager(host).scrollToApp(0)
            }
            awaitPage(0)
            swipe(false, 0)
            onDrawer { pager(it).scrollToApp(4) }
            awaitPage(4)
            swipe(true, 4)
            onDrawer { host ->
                DrawerPreferences(host.context).infiniteScroll = true
                host.refreshSurfaceStyle()
            }
            awaitPage(4)
            onDrawer { assertEquals(3, pager(it).createAccessibilityNodeInfo().collectionInfo?.columnCount) }
            swipe(true, 0)
            swipe(true, 2)
            swipe(false, 0)
            swipe(false, 4)
            swipe(false, 2)
            onDrawer { it.submitApps(apps.take(1)) }
            awaitPage(0)
            onDrawer {
                assertFalse(pager(it).canScrollHorizontally(-1))
                assertFalse(pager(it).canScrollHorizontally(1))
                it.submitApps(emptyList())
            }
            awaitDrawerState("Empty drawer must not wrap") {
                pager(it).identityAt(0) == null && !pager(it).canScrollHorizontally(-1) && !pager(it).canScrollHorizontally(1)
            }
        }
    }

    @Test
    fun pagedDrawerKeepsFocusedAppWhenLoopChangesAndResetsLivePageEffects() {
        fun pager(host: DrawerView) = host.findViewById<DrawerPager>(R.id.drawer_pager)
        val target = fixture[3]
        onDrawer { host ->
            host.layoutDirection = View.LAYOUT_DIRECTION_LTR
            host.gridConfiguration = DrawerGrid(1, 2, 1, 2)
            host.layoutMode = DrawerLayoutMode.PAGED
        }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        onDrawer { pager(it).scrollToApp(3) }
        awaitDrawerState("Expected second page") { visiblePagedTile(pager(it), target.label) != null }
        onDrawer { host ->
            assertTrue(visiblePagedTile(pager(host), target.label)!!.requestFocus())
            DrawerPreferences(host.context).apply {
                infiniteScroll = true
                pageTransition = PageTransition.CARD_STACK
            }
            host.refreshSurfaceStyle()
        }
        awaitDrawerState("Loop toggle lost the focused app") {
            val view = pager(it)
            !view.isLayoutRequested && view.focusedIdentity() == DrawerIdentity.App(target.key) &&
                visiblePagedTile(view, target.label)?.hasFocus() == true
        }
        onDrawer { host ->
            val view = pager(host)
            val prefs = DrawerPreferences(host.context)
            val motion = ValueAnimator.areAnimatorsEnabled() &&
                Settings.Secure.getInt(host.context.contentResolver, "accessibility_remove_animations", 0) != 1
            val from = view.findContainingItemView(visiblePagedTile(view, target.label)!!)!!
            val half = from.width / 2
            view.scrollBy(half, 0)
            val to = (0 until view.childCount).map { view.getChildAt(it) }.first { it.left > view.paddingLeft }
            assertEquals(if (motion) 0.5f else 1f, to.alpha, 0.01f)
            assertEquals(if (motion) 0.9f else 1f, to.scaleX, 0.01f)
            prefs.pageTransition = PageTransition.CUBE
            host.refreshSurfaceStyle()
            assertEquals(1f, to.alpha, 0f)
            assertEquals(1f, to.scaleX, 0f)
            assertEquals(if (motion) 45f else 0f, from.rotationY, 0.2f)
            view.scrollBy(from.width - half, 0)
            for (page in listOf(from, to)) {
                assertEquals(0f, page.rotationY, 0f)
                assertEquals(0f, page.translationX, 0f)
                assertEquals(0f, page.translationZ, 0f)
            }
            assertTrue(visiblePagedTile(view, fixture[4].label) != null)
        }
    }

    @Test
    fun densePagedGridRevealsAndPreservesItsAnchorAcrossReflowAndSearch() {
        val apps = List(180) { app("fixture.dense", ".A$it", "Dense ${it.toString().padStart(3, '0')}") }
        val target = apps[131]
        fun pager(host: DrawerView) = host.findViewById<DrawerPager>(R.id.drawer_pager)
        fun await(description: String, condition: (DrawerView) -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                var matched = false
                onDrawer { matched = condition(it) }
                if (matched) return
                SystemClock.sleep(50)
            }
            throw AssertionError("Timed out waiting for $description")
        }

        try {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply {
                    width = (180 * host.resources.displayMetrics.density).toInt()
                }
                host.gridConfiguration = DrawerGrid(12, 12, 12, 12)
                host.layoutMode = DrawerLayoutMode.PAGED
                host.submitApps(apps)
            }
            await("pager to know the target") { host ->
                pager(host).isShown && pager(host).positionOf(target.key) >= 0
            }
            onDrawer { host -> pager(host).scrollToApp(pager(host).positionOf(target.key)) }
            await("target tile to be fully visible") { host ->
                visiblePagedTile(pager(host), target.label) != null
            }
            onDrawer { it.gridConfiguration = DrawerGrid(1, 1, 1, 1) }
            await("anchor after grid reflow") { host ->
                pager(host).identityAt(pager(host).viewportAppPosition()) == DrawerIdentity.App(target.key) &&
                    visiblePagedTile(pager(host), target.label) != null
            }
            setQuery("Dense 131")
            await("the exact search result to be displayed first") { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                list.isShown && host.visibleApps.firstOrNull()?.key == target.key &&
                    (list.adapter as DrawerAppsAdapter).currentList.filterIsInstance<DrawerEntry.App>()
                        .firstOrNull()?.app?.key == target.key
            }
            onDrawer { it.findViewById<View>(R.id.drawer_clear_search).performClick() }
            await("anchor after search") { host ->
                pager(host).isShown && pager(host).identityAt(pager(host).viewportAppPosition()) == DrawerIdentity.App(target.key) &&
                    visiblePagedTile(pager(host), target.label) != null
            }
        } finally {
            onDrawer { host ->
                host.layoutParams = host.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
            }
        }
    }

    @Test
    fun horizontalBrowsingPageSurvivesAnActiveSearchButNotClosingTheDrawer() {
        val apps = List(150) { app("fixture.pages", ".A$it", "Aster ${it.toString().padStart(3, '0')}") }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun pager(host: DrawerView) = host.findViewById<DrawerPager>(R.id.drawer_pager)
        fun shows(pager: DrawerPager, name: String) = visiblePagedTile(pager, name) != null
        fun awaitSearchResults(): List<String> {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                var labels: List<String>? = null
                onDrawer { host ->
                    val current = host.visibleApps.map { it.label }
                    if (!pager(host).isShown && current.size < apps.size &&
                        current.firstOrNull() == apps.first().label && apps[1].label in current
                    ) labels = current
                }
                labels?.let { return it }
                SystemClock.sleep(50)
            }
            throw AssertionError("Timed out waiting for exact and fuzzy search results")
        }
        onDrawer { host ->
            host.layoutMode = DrawerLayoutMode.PAGED
            host.submitApps(apps)
        }
        instrumentation.waitForIdleSync()
        onDrawer { host -> pager(host).scrollToApp(120) }
        instrumentation.waitForIdleSync()
        var originalHeight = 0
        onDrawer { host ->
            assertTrue("The app must be visible on a later page", shows(pager(host), apps[120].label))
            originalHeight = host.layoutParams.height
        }

        setQuery("Aster 000")
        val searchResults = awaitSearchResults()
        val saved = Bundle()
        onDrawer { host ->
            assertTrue(!pager(host).isShown)
            host.saveResultViewport(saved)
            host.close()
        }
        onDrawer { host ->
            host.open()
            host.findViewById<EditText>(R.id.drawer_search).setText("Aster 000")
            host.restoreResults(saved, focusedApp = null)
            // Clearing while the IME is up can briefly show a shorter, repaginated grid.
            host.layoutParams = host.layoutParams.apply { height = (host.height * 0.68).toInt() }
        }
        assertVisibleLabels(searchResults)
        onDrawer { host -> host.findViewById<View>(R.id.drawer_clear_search).performClick() }
        instrumentation.waitForIdleSync()
        onDrawer { host -> host.layoutParams = host.layoutParams.apply { height = originalHeight } }
        instrumentation.waitForIdleSync()
        onDrawer { host ->
            assertTrue(pager(host).isShown)
            assertTrue("Restoring the full viewport must return the original page", shows(pager(host), apps[120].label))
            host.close()
        }
        onDrawer { it.open() }
        instrumentation.waitForIdleSync()
        onDrawer { assertTrue("A new drawer starts with the first page", shows(pager(it), apps.first().label)) }
    }

    @Test
    fun pagedLabelReflowKeepsItsVisibleAnchorAcrossResize() {
        val apps = List(150) { app("fixture.reflow", ".A$it", "Long application label ${it.toString().padStart(3, '0')}") }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun pager(host: DrawerView) = host.findViewById<DrawerPager>(R.id.drawer_pager)
        fun visibleTile(pager: DrawerPager, name: String) = visiblePagedTile(pager, name)
        fun assertStyledTile(pager: DrawerPager, name: String) {
            val tile = visibleTile(pager, name)
            assertTrue("Anchor $name must remain visible", tile != null)
            val label = tile!!.findViewById<TextView>(R.id.app_label)
            assertEquals(2, label.maxLines)
            assertTrue(label.shadowRadius > 0f)
            assertEquals(name, tile.contentDescription.toString())
        }

        onDrawer { host ->
            host.layoutMode = DrawerLayoutMode.PAGED
            host.submitApps(apps)
        }
        instrumentation.waitForIdleSync()
        onDrawer { pager(it).scrollToApp(120) }
        instrumentation.waitForIdleSync()
        var anchor = ""
        var originalHeight = 0
        onDrawer { host ->
            anchor = apps[pager(host).viewportAppPosition()].label
            assertTrue("Initial anchor must be visible", visibleTile(pager(host), anchor) != null)
            originalHeight = host.layoutParams.height
            host.labelStyle = DrawerLabelStyle(true, 130, LabelFont.LIGHT, true, false)
        }
        try {
            instrumentation.waitForIdleSync()
            onDrawer { host ->
                assertStyledTile(pager(host), anchor)
                anchor = apps[pager(host).viewportAppPosition()].label
                assertTrue("Resize anchor must be visible", visibleTile(pager(host), anchor) != null)
                host.layoutParams = host.layoutParams.apply { height = (host.height * 0.7).toInt() }
            }
            instrumentation.waitForIdleSync()
            onDrawer { host -> assertStyledTile(pager(host), anchor) }
        } finally {
            onDrawer { host -> host.layoutParams = host.layoutParams.apply { height = originalHeight } }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun typoSearchOrdersCatalogueAndInjectedLauncherResults() {
        val fuzzy = app("dev.vladon.fixture.fuzzy", ".Main", "Vesnn Notes")
        val exact = app("dev.vladon.fixture.exact", ".Main", "Vesan Maps")
        val launcherLabel = targetContext.packageManager.getActivityInfo(
            android.content.ComponentName(targetContext, HomeActivity::class.java), 0,
        ).loadLabel(targetContext.packageManager).toString()
        onDrawer { it.submitApps(listOf(fuzzy, exact)) }

        setQuery("vesan")
        assertVisibleLabels(listOf(exact.label, launcherLabel, fuzzy.label))
    }

    @Test
    fun internationalQueryKeepsOriginalLabelsAndUsesTheUpdatedAppList() {
        val query = "  CAFE   READER  "
        setQuery(query)
        assertVisibleLabels(listOf("Café\u00a0Reader", "Cafe\u0301 Reader Pro"))
        assertNoResults(false)

        val renamed = fixture.map { app ->
            if (app.key.packageName == "dev.vladon.fixture.reader") app.copy(label = "Café Tools") else app
        }
        onDrawer { it.submitApps(renamed) }
        assertVisibleLabels(listOf("Cafe\u0301 Reader Pro"))
        onDrawer { assertEquals(query, it.findViewById<EditText>(R.id.drawer_search).text.toString()) }

        setQuery("cafe tools")
        assertVisibleLabels(listOf("Café Tools"))
    }

    @Test
    fun profileDescriptionsDistinguishCopiesAndUpdateWithoutChangingSearch() {
        val personal = fixture.first()
        val work = personal.copy(key = personal.key.copy(userSerial = 10), badgedLabel = "Marigold (Work)")
        onDrawer { it.submitApps(listOf(personal, work)) }
        setQuery("Marigold")
        assertFirstDrawerRow(listOf("Marigold", "Marigold (Work)"))

        onDrawer {
            it.showAppNames = false
            it.submitApps(listOf(personal, work.copy(badgedLabel = "Marigold (Managed)")))
        }
        assertFirstDrawerRow(listOf("Marigold", "Marigold (Managed)"))

        setQuery("Managed")
        assertVisibleLabels(emptyList())
        assertNoResults(true)
    }

    @Test
    fun changingDrawerLabelStyleKeepsTheFilteredProfileResultsAndNames() {
        val personal = fixture.first()
        val work = personal.copy(key = personal.key.copy(userSerial = 10), badgedLabel = "Marigold (Work)")
        val apps = listOf(personal, work)
        val names = listOf("Marigold", "Marigold (Work)")
        onDrawer { it.submitApps(apps) }
        setQuery("Marigold")
        assertVisibleLabels(apps.map { it.label })
        onDrawer { host ->
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertTrue(search.requestFocus())
            search.setSelection(3)
        }

        fun waitForLabels(visibility: Int) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                onDrawer { host ->
                    val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                    val tiles = (0 until list.childCount).map(list::getChildAt)
                        .filter { it is AppIconView && it.isShown }
                    ready = tiles.size == 2 && tiles.map { it.contentDescription.toString() } == names &&
                        tiles.all { tile ->
                            val label = tile.findViewById<TextView>(R.id.app_label)
                            label.visibility == visibility && label.maxLines == 2 && label.shadowRadius > 0f
                        }
                }
                if (ready) return
                SystemClock.sleep(50)
            }
            throw AssertionError("Filtered profile labels did not reach visibility $visibility")
        }

        onDrawer { it.labelStyle = DrawerLabelStyle(false, 130, LabelFont.LIGHT, true, false) }
        waitForLabels(View.INVISIBLE)
        onDrawer { host ->
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertEquals("Marigold", search.text.toString())
            assertTrue(search.hasFocus())
            assertEquals(3, search.selectionStart)
            assertEquals(apps, host.visibleApps)
        }

        onDrawer { it.labelStyle = DrawerLabelStyle(true, 130, LabelFont.LIGHT, true, false) }
        waitForLabels(View.VISIBLE)
        onDrawer { host ->
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertEquals("Marigold", search.text.toString())
            assertTrue(search.hasFocus())
            assertEquals(3, search.selectionStart)
            assertEquals(apps, host.visibleApps)
        }
    }

    @Test
    fun typingFromDrawerControlsStartsAndContinuesSearch() {
        // A real navigation key leaves touch mode so drawer buttons can receive focus.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        onDrawer { host ->
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertTrue(host.findViewById<View>(R.id.drawer_close).requestFocus())
            typeKey(host, KeyEvent.KEYCODE_Q, KeyEvent.META_CTRL_ON)
            assertEquals("", search.text.toString())
            assertTrue(host.findViewById<View>(R.id.drawer_close).hasFocus())
            typeKey(host, KeyEvent.KEYCODE_Q, KeyEvent.META_SHIFT_ON)
            assertTrue(search.hasFocus())
            assertEquals("Q", search.text.toString())
        }
        assertVisibleLabels(listOf("Quokka"))

        onDrawer { host ->
            val search = host.findViewById<EditText>(R.id.drawer_search)
            search.setSelection(0)
            assertTrue(host.findViewById<View>(R.id.drawer_clear_search).requestFocus())
            typeKey(host, KeyEvent.KEYCODE_U)
            assertTrue(search.hasFocus())
            assertEquals("Qu", search.text.toString())
        }
        assertVisibleLabels(listOf("Quokka"))
    }

    @Test
    fun keyboardOnOpenMovesTheInitialFocusToSearch() {
        // Direct hosts set both values; HomeActivity supplies the persisted default.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        onDrawer { host ->
            host.close()
            host.open()
            assertTrue(host.findViewById<View>(R.id.drawer_close).hasFocus())
            host.close()
            host.keyboardOnOpen = true
            host.open()
            assertTrue(host.findViewById<EditText>(R.id.drawer_search).hasFocus())
            assertFalse(host.findViewById<View>(R.id.drawer_close).hasFocus())
            // A drawer restored after recreation is already open and must not raise the keyboard.
            host.close()
            host.open(showKeyboard = false)
            assertTrue(host.findViewById<View>(R.id.drawer_close).hasFocus())
        }
    }

    @Test
    fun providerSettingsNoticeDoesNotBlockEnterForUniqueApp() {
        val launched = mutableListOf<AppKey>()
        onDrawer { host ->
            host.profileAccessProvider = { required ->
                DrawerProfileAccess(required + setOf(0L, 10L, 11L), true, personalSerial = 0L)
            }
            host.externalSearchActions = false
            host.closeOnLaunch = { false }
            host.onAppClick = { launched.add(it.key); true }
            host.submitApps(listOf(fixture[1]))
            host.openSearch()
            host.findViewById<EditText>(R.id.drawer_search).setText("quokka")
        }
        assertVisibleLabels(listOf("Quokka"))
        awaitDrawerState("Provider settings route must be displayed in search") { host ->
            val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
            (0 until actions.childCount).any {
                actions.getChildAt(it).isShown &&
                    actions.getChildAt(it).contentDescription ==
                    host.context.getString(R.string.provider_settings_route)
            }
        }
        onDrawer { host ->
            val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
            val route = (0 until actions.childCount).map(actions::getChildAt).firstOrNull {
                it.contentDescription == host.context.getString(R.string.provider_settings_route)
            }
            assertTrue(route?.isShown == true)
            val search = host.findViewById<EditText>(R.id.drawer_search)
            search.requestFocus()
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertEquals(listOf(fixture[1].key), launched)
            search.setText("quokka ")
        }
        assertVisibleLabels(listOf("Quokka"))
        onDrawer { host ->
            val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
            val route = (0 until actions.childCount).map(actions::getChildAt).first {
                it.contentDescription == host.context.getString(R.string.provider_settings_route)
            }
            route.visibility = View.GONE
            val search = host.findViewById<EditText>(R.id.drawer_search)
            search.requestFocus()
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertEquals(listOf(fixture[1].key, fixture[1].key), launched)
        }
    }

    @Test
    fun enterLaunchesOnlyTheLatestUniqueNonblankMatch() {
        val launched = mutableListOf<AppKey>()
        setQuery("quokka")
        assertVisibleLabels(listOf("Quokka"))

        onDrawer { host ->
            host.onAppClick = { launched.add(it.key) }
            val search = host.findViewById<EditText>(R.id.drawer_search)
            search.requestFocus()
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertEquals(listOf(fixture[1].key), launched)

            // A pending adapter diff must not let the old Quokka result launch.
            search.setText("cafe reader")
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertTrue(search.hasFocus())
            search.setText("no matches")
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertTrue(search.hasFocus())
            assertEquals(listOf(fixture[1].key), launched)

            val onlyApp = fixture[2]
            host.submitApps(listOf(onlyApp))
            search.setText(" ")
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertEquals(listOf(fixture[1].key), launched)

            search.setText("elderberry")
            search.onEditorAction(EditorInfo.IME_ACTION_DONE)
            assertFalse("The soft keyboard Done action clears search focus", search.hasFocus())
            assertEquals(listOf(fixture[1].key), launched)
            search.requestFocus()
            typeKey(host, KeyEvent.KEYCODE_NUMPAD_ENTER)
            assertEquals(listOf(fixture[1].key, onlyApp.key), launched)
        }
    }

    @Test
    fun autoCloseKeepsAFailedSearchLaunchOpenButClosesAfterSuccess() {
        setQuery("quokka")
        assertVisibleLabels(listOf("Quokka"))

        onDrawer { host ->
            host.closeOnLaunch = { true }
            val search = host.findViewById<EditText>(R.id.drawer_search)
            search.requestFocus()
            host.onAppClick = { false }
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertTrue("A failed launch must keep the drawer open", host.isOpen)
            assertEquals("quokka", search.text.toString())

            host.onAppClick = { true }
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, host.importantForAccessibility)
            assertEquals("", search.text.toString())
        }
    }

    @Test
    fun releasingEnterDoesNotLaunchAnotherAppIfTheMatchChangesWhileHeld() {
        val launched = mutableListOf<AppKey>()
        onDrawer { host ->
            host.onAppClick = { launched.add(it.key) }
            val search = host.findViewById<EditText>(R.id.drawer_search)
            search.requestFocus()
            search.setText("quokka")
            val time = SystemClock.uptimeMillis()
            host.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0))
            search.setText("elderberry")
            host.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0))
            assertTrue(launched.isEmpty())
            typeKey(host, KeyEvent.KEYCODE_ENTER)
            assertEquals(listOf(fixture[2].key), launched)
        }
    }

    @Test
    fun homeReturnRestoresOnlyAnOptedInUnfilteredListViewport() {
        val apps = List(64) { app("dev.vladon.fixture.tool$it", ".Main", "Tool $it") }
        val anchor = 9
        val offset = -24
        onDrawer { host ->
            host.layoutMode = DrawerLayoutMode.LIST
            host.submitApps(apps)
        }
        assertVisibleLabels(apps.map { it.label })

        fun scrollAwayFromTop() {
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(anchor, offset)
            }
            assertFirstVisibleApp(apps[anchor].label, offset)
        }

        fun reopenFromHome() {
            onDrawer { host ->
                host.closeForHome()
                host.open()
            }
        }

        scrollAwayFromTop()
        reopenFromHome()
        assertFirstVisibleApp(apps.first().label, 0)

        onDrawer { it.rememberPosition = true }
        scrollAwayFromTop()
        reopenFromHome()
        assertFirstVisibleApp(apps[anchor].label, offset)

        setQuery("tool")
        assertVisibleLabels(apps.map { it.label })
        scrollAwayFromTop()
        reopenFromHome()
        assertFirstVisibleApp(apps.first().label, 0)
    }

    @Test
    fun autoClosedListRestoresThePreLaunchOffsetOnlyAfterHome() {
        val apps = List(64) { app("dev.vladon.fixture.tool$it", ".Main", "Tool $it") }
        val anchor = 9
        val offset = -24
        onDrawer { host ->
            host.layoutMode = DrawerLayoutMode.LIST
            host.closeOnLaunch = { true }
            host.rememberPosition = true
            host.onAppClick = { it.key == apps[anchor + 1].key }
            host.submitApps(apps)
        }
        assertVisibleLabels(apps.map { it.label })

        fun launchFromScrolledListAndReturn(viaHome: Boolean) {
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(anchor, offset)
            }
            assertFirstVisibleApp(apps[anchor].label, offset)
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                assertTrue(requireNotNull(list.findViewHolderForAdapterPosition(anchor + 1)).itemView.performClick())
                assertTrue("A successful launch must auto-close the drawer", !host.isOpen)
                if (viaHome) host.closeForHome()
                host.discardUnconfirmedAutoCloseViewport()
                host.open()
            }
        }

        launchFromScrolledListAndReturn(viaHome = true)
        assertFirstVisibleApp(apps[anchor].label, offset)
        launchFromScrolledListAndReturn(viaHome = false)
        assertFirstVisibleApp(apps.first().label, 0)
        onDrawer { it.rememberPosition = false }
        launchFromScrolledListAndReturn(viaHome = true)
        assertFirstVisibleApp(apps.first().label, 0)
    }

    @Test
    fun quickDownwardSwipeScrollsBackBeforeItCanCloseTheDrawer() {
        val apps = List(96) { app("dev.vladon.fixture.tool$it", ".Main", "Tool $it") }
        onDrawer { it.submitApps(apps) }
        assertVisibleLabels(apps.map { it.label })
        assertFirstVisibleApp(apps.first().label, offset = 0)

        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            list.scrollBy(0, 4 * ViewConfiguration.get(list.context).scaledTouchSlop)
            assertTrue("The swipe must begin below the top", list.canScrollVertically(-1))

            swipeDown(list, MotionEvent.ACTION_UP)
            assertTrue("The swipe must actually reach the top", !list.canScrollVertically(-1))
            assertNotEquals(
                "Returning to the top must not dismiss the drawer",
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                host.importantForAccessibility,
            )

            swipeDown(list, MotionEvent.ACTION_CANCEL)
            assertNotEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, host.importantForAccessibility)

            swipeDown(list, MotionEvent.ACTION_UP)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, host.importantForAccessibility)
        }
    }

    @Test
    fun pullDownStillClosesWhenWindowSearchIsAvailableButNotEnabled() {
        assertFirstVisibleApp(fixture.first().label, offset = 0)
        onDrawer { host ->
            LauncherSearchPreferences(host.context).mode = LauncherSearchMode.WINDOW
            swipeDown(host.findViewById(R.id.drawer_list), MotionEvent.ACTION_UP)
            assertFalse(host.isOpen)
        }
    }

    @Test
    fun pullDownStillClosesWithVisibleBarAndImmersiveSearch() {
        assertFirstVisibleApp(fixture.first().label, offset = 0)
        onDrawer { host ->
            DrawerPreferences(host.context).pullToSearch = true
            assertTrue(host.findViewById<View>(R.id.drawer_search).isShown)
            swipeDown(host.findViewById(R.id.drawer_list), MotionEvent.ACTION_UP)
            assertFalse(host.isOpen)
        }
    }

    @Test
    fun pullDownFromPagerOpensWindowSearchWithVisibleBar() {
        onDrawer { host ->
            LauncherSearchPreferences(host.context).mode = LauncherSearchMode.WINDOW
            DrawerPreferences(host.context).pullToSearch = true
            host.layoutMode = DrawerLayoutMode.PAGED
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        onDrawer { host ->
            val pager = host.findViewById<DrawerPager>(R.id.drawer_pager)
            assertTrue(pager.isShown && pager.height > 0)
            swipeDown(pager, MotionEvent.ACTION_UP)
            assertTrue(host.isWindowSearchOpen)
            assertTrue(host.findViewById<EditText>(R.id.drawer_search).hasFocus())
        }
    }

    @Test
    fun pullFromTopRevealsHiddenSearchWithoutChangingProfileOrSearchMode() {
        val work = List(96) { LauncherApp(AppKey("fixture.work$it", "Main", 10L), "Tool $it ($it)") }
        onDrawer { host ->
            DrawerPreferences(host.context).apply {
                searchBarPlacement = DrawerTabBarPlacement.NONE
                pullToSearch = true
            }
            host.refreshSurfaceStyle()
            host.layoutMode = DrawerLayoutMode.LIST
            host.workProfileUserSerial = 10L
            host.selectWorkTab(true)
            host.submitApps(work + app("fixture.personal", "Main", "Tool 95 (95) Personal"))
        }
        assertVisibleLabels(work.map { it.label })
        assertFirstVisibleApp(work.first().label, offset = 0)
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            val search = host.findViewById<EditText>(R.id.drawer_search)
            assertFalse(search.isShown)
            list.scrollBy(0, 4 * ViewConfiguration.get(list.context).scaledTouchSlop)
            assertTrue(list.canScrollVertically(-1))
            swipeDown(list, MotionEvent.ACTION_UP)
            assertFalse(list.canScrollVertically(-1))
            assertTrue(host.isOpen && !host.isSearchOpen)
            swipeDown(list, MotionEvent.ACTION_CANCEL)
            assertTrue(host.isOpen && !host.isSearchOpen)
            swipeDown(list, MotionEvent.ACTION_UP)
            assertTrue(host.isWindowSearchOpen && host.workTabActive)
            assertTrue(search.isShown && search.hasFocus())
            assertEquals(LauncherSearchMode.IMMERSIVE, LauncherSearchPreferences(host.context).mode)
            search.setText(work.last().label)
        }
        assertVisibleLabels(listOf(work.last().label))
        onDrawer { host ->
            swipeDown(host.findViewById(R.id.drawer_list), MotionEvent.ACTION_UP)
            assertFalse(host.isOpen)
        }
    }

    @Test
    fun appRefreshKeepsTheVisibleRowButClearingSearchResetsToTheNewestTop() {
        val tools = List(96) { app("dev.vladon.fixture.tool$it", ".Main", "Tool $it") }
        val before = List(4) { app("dev.vladon.fixture.before$it", ".Main", "Before $it") }
        val added = List(4) { app("dev.vladon.fixture.added$it", ".Main", "Tool added $it") }
        val latest = app("dev.vladon.fixture.latest", ".Main", "Latest")
        onDrawer { it.submitApps(before + tools) }
        setQuery("tool")
        assertVisibleLabels(tools.map { it.label })
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(40, -12)
        }
        assertFirstVisibleApp(tools[40].label, offset = -12)

        onDrawer { it.submitApps(before + added + tools) }
        assertVisibleLabels((added + tools).map { it.label })
        assertFirstVisibleApp(tools[40].label, offset = -12)

        onDrawer { it.submitApps(before + tools) }
        assertVisibleLabels(tools.map { it.label })
        assertFirstVisibleApp(tools[40].label, offset = -12)

        onDrawer { host ->
            host.findViewById<View>(R.id.drawer_clear_search).performClick()
            // The refresh may replace the pending async result of clearing the query.
            host.submitApps(listOf(latest) + before + tools)
        }
        assertVisibleLabels((listOf(latest) + before + tools).map { it.label })
        assertFirstVisibleApp(latest.label, offset = 0)
    }

    @Test
    fun recreatedDrawerAnchorsToTheSameAppAndProfileAfterResultsChange() {
        val tools = List(96) { app("dev.vladon.fixture.tool$it", ".Main", "Tool $it") }
        val other = app("dev.vladon.fixture.other", ".Main", "Other")
        val personal = tools[40]
        val work = personal.copy(key = personal.key.copy(userSerial = 10), badgedLabel = "Work Tool 40")
        val catalogue = listOf(other) + tools.map { if (it == personal) work else it }
        onDrawer { it.submitApps(catalogue) }
        setQuery("tool")
        assertVisibleLabels(tools.map { it.label })
        onDrawer { host ->
            val grid = host.findViewById<RecyclerView>(R.id.drawer_list).layoutManager as GridLayoutManager
            grid.scrollToPositionWithOffset(40, -12)
        }
        assertFirstVisibleApp(work.accessibilityLabel, offset = -12)

        fun recreateWith(apps: List<LauncherApp>) {
            onDrawer { host ->
                val viewState = SparseArray<Parcelable>().also(host::saveHierarchyState)
                val resultState = Bundle().also(host::saveResultViewport)
                val content = host.parent as ViewGroup
                val params = host.layoutParams
                content.removeView(host)
                val replacement = DrawerView(host.context)
                replacement.profileAccessProvider = host.profileAccessProvider
                content.addView(replacement, params)
                replacement.open()
                replacement.restoreHierarchyState(viewState)
                replacement.restoreResults(resultState, focusedApp = null)
                replacement.submitApps(emptyList())
                drawer = replacement
            }
            assertVisibleLabels(emptyList())
            onDrawer { assertEquals("tool", it.findViewById<EditText>(R.id.drawer_search).text.toString()) }
            onDrawer { it.submitApps(apps) }
        }

        // The personal copy now occupies the old slot; the work copy is a row down.
        val added = List(3) { app("dev.vladon.fixture.new$it", ".Main", "New Tool $it") }
        val changed = listOf(other) + tools.take(41) + added + work + tools.drop(41)
        recreateWith(changed)
        assertFirstVisibleApp(work.accessibilityLabel, offset = -12)

        recreateWith(changed.filterNot { it.key == work.key })
        assertFirstVisibleApp(tools[41].accessibilityLabel, offset = -12)

        onDrawer { it.findViewById<View>(R.id.drawer_clear_search).performClick() }
        assertFirstVisibleApp(other.label, offset = 0)
    }

    @Test
    fun refreshingByOneAppKeepsTheFirstVisibleShortcutAtTheSameHeight() {
        // Leave enough rows below Tool 60 that even a tall viewport won't clamp its offset.
        val tools = List(160) { app("dev.vladon.fixture.tool$it", ".Main", "Tool $it") }
        val anchored = tools[40]
        onDrawer { it.submitApps(tools) }
        setQuery("tool")
        assertVisibleLabels(tools.map { it.label })
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(40, -12)
        }
        assertFirstVisibleApp(anchored.label, offset = -12)

        val fewer = tools.drop(1)
        onDrawer { it.submitApps(fewer) }
        assertVisibleLabels(fewer.map { it.label })
        assertAppOffset(anchored.label, offset = -12)

        onDrawer { it.submitApps(tools) }
        assertVisibleLabels(tools.map { it.label })
        assertAppOffset(anchored.label, offset = -12)

        // Scrolling to a different row gives the next refresh a new anchor.
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(60, -20)
        }
        assertFirstVisibleApp(tools[60].label, offset = -20)
        onDrawer { it.submitApps(fewer) }
        assertVisibleLabels(fewer.map { it.label })
        assertAppOffset(tools[60].label, offset = -20)
        onDrawer { assertEquals("tool", it.findViewById<EditText>(R.id.drawer_search).text.toString()) }
    }

    @Test
    fun drawerFitsTilesInsideSideInsetsAndKeepsTheFocusedAppOnResize() {
        var minCellWidth = 0
        onDrawer { host ->
            minCellWidth = ceil(64 * host.resources.displayMetrics.density).toInt()
            host.layoutParams = host.layoutParams.apply { width = minCellWidth * 4 }
        }
        assertFirstDrawerRow(fixture.take(4).map { it.label }, minCellWidth)

        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        onDrawer { host ->
            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
            assertTrue(list.findViewHolderForAdapterPosition(0)!!.itemView.requestFocus())
            val side = minCellWidth / 4
            host.applyContentInsets(Insets.of(side, 0, side, 0))
        }
        assertFirstDrawerRow(fixture.take(3).map { it.label }, minCellWidth, focused = fixture.first().label)

        onDrawer { host ->
            host.applyContentInsets(Insets.NONE)
            host.layoutParams = host.layoutParams.apply { width = minCellWidth * 2 + minCellWidth / 2 }
        }
        assertFirstDrawerRow(fixture.take(2).map { it.label }, minCellWidth, focused = fixture.first().label)

        onDrawer { host -> host.layoutParams = host.layoutParams.apply { width = minCellWidth * 4 } }
        assertFirstDrawerRow(fixture.take(4).map { it.label }, minCellWidth, focused = fixture.first().label)
    }

    @Test
    fun largeTextSearchKeepsIconsAndShortLabelsInShortViewports() {
        for (scale in listOf(1f, 2f)) {
            for (windowSearch in listOf(false, true)) {
                var temporary: DrawerView? = null
                try {
                    scenario!!.onActivity { activity ->
                        val configured = activity.createConfigurationContext(
                            Configuration(activity.resources.configuration).apply { fontScale = scale },
                        )
                        val context = isolated(ContextThemeWrapper(configured, R.style.Theme_Vesna))
                        LauncherSearchPreferences(context).apply {
                            shortcutsEnabled = false
                            microresultsEnabled = false
                            if (windowSearch) mode = LauncherSearchMode.WINDOW
                        }
                        val host = DrawerView(context)
                        temporary = host
                        val density = host.resources.displayMetrics.density
                        fun dp(value: Int) = (value * density + 0.5f).toInt()
                        host.profileAccessProvider = { required ->
                            DrawerProfileAccess(required + setOf(0L, 10L, 11L), true)
                        }
                        host.tabBarPlacement = DrawerTabBarPlacement.NONE
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            host, FrameLayout.LayoutParams(dp(320), dp(220)),
                        )
                        host.submitApps(listOf(LauncherApp(AppKey("fixture.chrome", ".Main"), "Chrome", ColorDrawable(Color.BLUE), badgedLabel = "Chrome (Work)")))
                        if (windowSearch) host.openSearch() else host.open(showKeyboard = false)
                        host.applyContentInsets(Insets.of(0, 0, 0, dp(40)))
                        val search = host.findViewById<EditText>(R.id.drawer_search)
                        search.setText("Chrome")
                        if (windowSearch) search.clearFocus()
                    }
                    for (grid in listOf(null, DrawerGrid(12, 5, 12, 5))) {
                        for (singleLine in listOf(true, false)) {
                            for (iconScale in listOf(1f, 1.25f)) {
                                scenario!!.onActivity {
                                    val host = requireNotNull(temporary)
                                    host.gridConfiguration = grid
                                    host.labelStyle = DrawerLabelStyle(singleLine = singleLine)
                                    host.iconScale = iconScale
                                }
                                val deadline = SystemClock.uptimeMillis() + 5_000
                                var ready = false
                                while (SystemClock.uptimeMillis() < deadline) {
                                    scenario!!.onActivity {
                                        val host = requireNotNull(temporary)
                                        val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                                        val tile = list.findViewHolderForAdapterPosition(0)?.itemView as? AppIconView
                                        val label = tile?.findViewById<TextView>(R.id.app_label)
                                        val height = (list.adapter as DrawerAppsAdapter).gridCellHeight
                                        ready = tile != null && tile.isLaidOut && tile.artworkScale == iconScale &&
                                            label?.maxLines == if (singleLine) 1 else 2
                                        ready = ready && !host.isLayoutRequested && !list.isLayoutRequested &&
                                            (grid == null || ((list.layoutManager as GridLayoutManager).spanCount == 5 &&
                                                height > 0 && height == tile?.height))
                                    }
                                    if (ready) break
                                    SystemClock.sleep(50)
                                }
                                assertTrue("Timed out: scale=$scale window=$windowSearch grid=$grid singleLine=$singleLine iconScale=$iconScale", ready)
                                scenario!!.onActivity {
                                    val host = requireNotNull(temporary)
                                    val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                                    val scroll = host.findViewById<HorizontalScrollView>(R.id.drawer_grid_scroll)
                                    val tile = list.findViewHolderForAdapterPosition(0)!!.itemView as AppIconView
                                    val icon = tile.findViewById<View>(R.id.app_icon)
                                    val label = tile.findViewById<TextView>(R.id.app_label)
                                    assertEquals(scale, host.resources.configuration.fontScale, 0f)
                                    val expectedTextSize = android.util.TypedValue.applyDimension(
                                        android.util.TypedValue.COMPLEX_UNIT_SP, 12f, host.resources.displayMetrics,
                                    )
                                    assertEquals(expectedTextSize, label.textSize, 0.5f)
                                    val size = (host.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * iconScale + 0.5f).toInt()
                                    assertEquals(size, icon.width)
                                    assertEquals(size, icon.height)
                                    assertTrue(label.isShown)
                                    assertEquals("Chrome", label.text.toString())
                                    val textLayout = requireNotNull(label.layout)
                                    for (line in 0 until textLayout.lineCount) {
                                        assertEquals(
                                            "scale=$scale windowSearch=$windowSearch grid=$grid singleLine=$singleLine iconScale=$iconScale textSize=${label.textSize} labelWidth=${label.width} tileWidth=${tile.width} line=$line",
                                            0, textLayout.getEllipsisCount(line),
                                        )
                                    }
                                    assertTrue(textLayout.getLineBottom(textLayout.lineCount - 1) <= label.height - label.compoundPaddingTop - label.compoundPaddingBottom)
                                    val bounds = Rect()
                                    label.getDrawingRect(bounds)
                                    tile.offsetDescendantRectToMyCoords(label, bounds)
                                    assertTrue(bounds.bottom <= tile.height)
                                    val minimum = ceil(48 * host.resources.displayMetrics.density).toInt()
                                    assertTrue(tile.width >= minimum && tile.height >= minimum)
                                    assertEquals("Chrome (Work)", tile.contentDescription.toString())
                                    val node = tile.createAccessibilityNodeInfo()
                                    try {
                                        assertEquals("Chrome (Work)", node.contentDescription.toString())
                                        assertTrue(node.isClickable)
                                    } finally {
                                        node.recycle()
                                    }
                                    assertTrue(tile.isFocusable)
                                    if (grid != null && scale == 2f) {
                                        assertEquals(5, (list.layoutManager as GridLayoutManager).spanCount)
                                        assertTrue(list.width > scroll.width)
                                    }
                                    if (grid != null && scale == 1f && iconScale == 1f) {
                                        assertEquals(scroll.width, list.width)
                                    }
                                    if (scale == 2f && !singleLine && tile.height > list.height) {
                                        list.scrollBy(0, -tile.height)
                                        assertTrue(list.canScrollVertically(1))
                                        list.scrollBy(0, tile.height)
                                        val visible = Rect()
                                        assertTrue(label.getGlobalVisibleRect(visible) && !visible.isEmpty)
                                    }
                                    assertTrue(tile.requestFocusFromTouch())
                                    assertTrue(tile.hasFocus())
                                }
                            }
                        }
                    }
                    if (scale == 2f && !windowSearch) {
                        scenario!!.onActivity {
                            val host = requireNotNull(temporary)
                            host.findViewById<EditText>(R.id.drawer_search).setText("")
                            host.layoutMode = DrawerLayoutMode.PAGED
                            host.gridConfiguration = DrawerGrid(12, 5, 12, 5)
                            host.labelStyle = DrawerLabelStyle(singleLine = false)
                            host.iconScale = 1f
                        }
                        val deadline = SystemClock.uptimeMillis() + 5_000
                        var ready = false
                        while (SystemClock.uptimeMillis() < deadline) {
                            scenario!!.onActivity {
                                val pager = requireNotNull(temporary).findViewById<DrawerPager>(R.id.drawer_pager)
                                ready = pager.isShown && visiblePagedTile(pager, "Chrome (Work)") != null
                            }
                            if (ready) break
                            SystemClock.sleep(50)
                        }
                        assertTrue("Timed out waiting for the paged Chrome tile", ready)
                        scenario!!.onActivity {
                            val host = requireNotNull(temporary)
                            val pager = host.findViewById<DrawerPager>(R.id.drawer_pager)
                            val tile = requireNotNull(visiblePagedTile(pager, "Chrome (Work)"))
                            val icon = tile.findViewById<View>(R.id.app_icon)
                            val label = tile.findViewById<TextView>(R.id.app_label)
                            val size = host.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                            assertEquals(size, icon.width)
                            assertEquals(size, icon.height)
                            assertEquals("Chrome", label.text.toString())
                            val textLayout = requireNotNull(label.layout)
                            for (line in 0 until textLayout.lineCount) assertEquals(0, textLayout.getEllipsisCount(line))
                            val bounds = Rect()
                            label.getDrawingRect(bounds)
                            tile.offsetDescendantRectToMyCoords(label, bounds)
                            assertTrue(bounds.bottom <= tile.height)
                            val minimum = ceil(48 * host.resources.displayMetrics.density).toInt()
                            assertTrue(tile.width >= minimum && tile.height >= minimum)
                            assertEquals("Chrome (Work)", tile.contentDescription.toString())
                        }
                    }
                } finally {
                    scenario!!.onActivity {
                        temporary?.close()
                        (temporary?.parent as? ViewGroup)?.removeView(temporary)
                    }
                }
            }
        }
    }

    @Test
    fun interMediumChromeFitsRealScaledSearchGrids() {
        for (windowSearch in listOf(false, true)) {
            var temporary: DrawerView? = null
            try {
                scenario!!.onActivity { activity ->
                    val scaledContext = if (activity.resources.configuration.fontScale == 2f) activity else {
                        activity.createConfigurationContext(
                            Configuration(activity.resources.configuration).apply { fontScale = 2f },
                        )
                    }
                    val context = isolated(ContextThemeWrapper(scaledContext, R.style.Theme_Vesna))
                    LauncherSearchPreferences(context).apply {
                        shortcutsEnabled = false
                        microresultsEnabled = false
                        if (windowSearch) mode = LauncherSearchMode.WINDOW
                    }
                    val host = DrawerView(context)
                    temporary = host
                    val density = host.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density + 0.5f).toInt()
                    host.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(0L), true) }
                    host.tabBarPlacement = DrawerTabBarPlacement.NONE
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        host, FrameLayout.LayoutParams(dp(410), dp(220)),
                    )
                    host.submitApps(listOf(LauncherApp(AppKey("fixture.chrome", ".Main"), "Chrome", ColorDrawable(Color.BLUE), badgedLabel = "Chrome (Work)")))
                    if (windowSearch) host.openSearch() else host.open(showKeyboard = false)
                    host.applyContentInsets(Insets.of(0, 0, 0, dp(40)))
                    val search = host.findViewById<EditText>(R.id.drawer_search)
                    search.setText("chorme")
                    if (windowSearch) search.clearFocus()
                }
                for (grid in listOf(null, DrawerGrid())) {
                    for (singleLine in listOf(true, false)) {
                      for (fontScalePercent in listOf(100, 130)) {
                        val style = DrawerLabelStyle(fontScalePercent = fontScalePercent, font = LabelFont.INTER_MEDIUM, singleLine = singleLine)
                        scenario!!.onActivity {
                            val host = requireNotNull(temporary)
                            host.gridConfiguration = grid
                            host.labelStyle = style
                        }
                        val deadline = SystemClock.uptimeMillis() + 5_000
                        var ready = false
                        while (SystemClock.uptimeMillis() < deadline) {
                            scenario!!.onActivity {
                                val host = requireNotNull(temporary)
                                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                                val tile = list.findViewHolderForAdapterPosition(0)?.itemView as? AppIconView
                                val label = tile?.findViewById<TextView>(R.id.app_label)
                                val columns = grid?.columns(host.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                                ready = tile != null && tile.isLaidOut && label?.layout != null &&
                                    label.maxLines == (if (singleLine) 1 else 2) &&
                                    label.typeface == androidx.core.content.res.ResourcesCompat.getFont(host.context, R.font.inter_medium) &&
                                    !host.isLayoutRequested && !list.isLayoutRequested &&
                                    (columns == null || (list.layoutManager as GridLayoutManager).spanCount == columns)
                            }
                            if (ready) break
                            SystemClock.sleep(50)
                        }
                        assertTrue("Timed out: window=$windowSearch grid=$grid singleLine=$singleLine", ready)
                        scenario!!.onActivity {
                            val host = requireNotNull(temporary)
                            val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                            val tile = list.findViewHolderForAdapterPosition(0)!!.itemView as AppIconView
                            val label = tile.findViewById<TextView>(R.id.app_label)
                            val icon = tile.findViewById<View>(R.id.app_icon)
                            assertEquals(2f, host.resources.configuration.fontScale, 0f)
                            val expectedSize = android.util.TypedValue.applyDimension(
                                android.util.TypedValue.COMPLEX_UNIT_SP, 12f, host.resources.displayMetrics,
                            )
                            assertEquals(expectedSize * fontScalePercent / 100f, label.textSize, 0.5f)
                            assertEquals(androidx.core.content.res.ResourcesCompat.getFont(host.context, R.font.inter_medium), label.typeface)
                            assertEquals("Chrome", label.text.toString())
                            val textLayout = requireNotNull(label.layout)
                            for (line in 0 until textLayout.lineCount) assertEquals(0, textLayout.getEllipsisCount(line))
                            assertEquals(label.text.length, textLayout.getLineEnd(textLayout.lineCount - 1))
                            assertTrue(textLayout.getLineBottom(textLayout.lineCount - 1) <= label.height - label.compoundPaddingTop - label.compoundPaddingBottom)
                            val bounds = Rect()
                            label.getDrawingRect(bounds)
                            tile.offsetDescendantRectToMyCoords(label, bounds)
                            assertTrue(bounds.top >= 0 && bounds.bottom <= tile.height)
                            val size = host.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                            assertEquals(size, icon.width)
                            assertEquals(size, icon.height)
                            val minimum = ceil(48 * host.resources.displayMetrics.density).toInt()
                            assertTrue(tile.width >= minimum && tile.height >= minimum)
                            assertEquals("Chrome (Work)", tile.contentDescription.toString())
                            if (grid != null) {
                                assertEquals(grid.columns(host.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE), (list.layoutManager as GridLayoutManager).spanCount)
                            }
                        }
                      }
                    }
                }
            } finally {
                scenario!!.onActivity {
                    temporary?.close()
                    (temporary?.parent as? ViewGroup)?.removeView(temporary)
                }
            }
        }
    }

    @Test
    fun shortKeyboardViewportKeepsSearchAndActionsUsable() {
        setQuery("eld")
        assertVisibleLabels(listOf("Elderberry"))
        onDrawer { host ->
            val search = host.findViewById<EditText>(R.id.drawer_search)
            val close = host.findViewById<View>(R.id.drawer_close)
            val clear = host.findViewById<View>(R.id.drawer_clear_search)
            assertTrue(search.requestFocus())
            val editor = EditorInfo()
            search.onCreateInputConnection(editor)
            assertTrue("The keyboard must leave the in-app editor and results visible",
                editor.imeOptions and EditorInfo.IME_FLAG_NO_FULLSCREEN != 0)
            fun layoutAboveKeyboard(heightDp: Int): Int {
                val visibleHeight = ceil(heightDp * host.resources.displayMetrics.density).toInt()
                host.applyContentInsets(Insets.of(0, 0, 0, host.height - visibleHeight))
                host.measure(
                    View.MeasureSpec.makeMeasureSpec(host.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(host.height, View.MeasureSpec.EXACTLY),
                )
                host.layout(host.left, host.top, host.right, host.bottom)
                return visibleHeight
            }
            val visibleHeight = layoutAboveKeyboard(86)

            fun bounds(view: View) = Rect().apply {
                view.getDrawingRect(this)
                host.offsetDescendantRectToMyCoords(view, this)
            }
            assertTrue("The search field lost its minimum height", search.height >= search.minimumHeight)
            assertTrue("Close overlaps search", !Rect.intersects(bounds(close), bounds(search)))
            assertTrue("Controls extend under the keyboard", maxOf(
                bounds(search).bottom, bounds(close).bottom, bounds(clear).bottom,
            ) <= visibleHeight)
            assertTrue("Search results have no viewport", host.findViewById<View>(R.id.drawer_list).height > 0)
            assertEquals("eld", search.text.toString())
            assertTrue(search.hasFocus())

            search.setText("noSuchVesnaAppZZ")
            val feedbackBottom = layoutAboveKeyboard(108)
            val noResults = host.findViewById<TextView>(R.id.drawer_no_results)
            assertTrue(noResults.isShown)
            assertTrue("The no-results message is clipped above the keyboard",
                noResults.layout.height <= noResults.height -
                    noResults.compoundPaddingTop - noResults.compoundPaddingBottom &&
                    bounds(noResults).bottom <= feedbackBottom)
            clear.performClick()
            assertEquals("", search.text.toString())
            assertTrue(search.hasFocus())
            host.applyContentInsets(Insets.NONE)
        }
        assertVisibleLabels(fixture.map { it.label })
    }

    private fun assertFirstDrawerRow(expected: List<String>, minWidth: Int = 0, focused: String? = null) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var labels: List<String> = emptyList()
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val first = list.getChildAt(0) ?: return@onDrawer
                val row = (0 until list.childCount).map(list::getChildAt).takeWhile { it.top == first.top }
                labels = row.map { it.contentDescription.toString() }
                ready = labels == expected && row.all { it.width >= minWidth } &&
                    (focused == null || list.findFocus()?.contentDescription?.toString() == focused)
            }
            if (ready) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Expected row $expected with tiles at least $minWidth px wide, found $labels")
    }

    private fun assertFirstVisibleApp(expected: String, offset: Int) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var actual: CharSequence? = null
        var actualOffset: Int? = null
        while (SystemClock.uptimeMillis() < deadline) {
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val layout = list.layoutManager as GridLayoutManager
                val child = layout.findViewByPosition(layout.findFirstVisibleItemPosition())
                actual = child?.contentDescription
                actualOffset = child?.let { layout.getDecoratedTop(it) - list.paddingTop }
            }
            if (expected == actual && offset == actualOffset) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Expected $expected at offset $offset, found $actual at $actualOffset")
    }

    private fun assertAppOffset(label: String, offset: Int) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var actual: Int? = null
        while (SystemClock.uptimeMillis() < deadline) {
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val layout = list.layoutManager as GridLayoutManager
                val view = (0 until list.childCount).firstNotNullOfOrNull { index ->
                    list.getChildAt(index).takeIf { it.contentDescription == label }
                }
                actual = view?.let { layout.getDecoratedTop(it) - list.paddingTop }
            }
            if (actual == offset) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Expected $label at offset $offset after refresh, found it at $actual")
    }

    private fun swipeDown(list: RecyclerView, endAction: Int) {
        val start = SystemClock.uptimeMillis()
        val x = list.width * 0.5f
        fun dispatch(action: Int, y: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            try {
                list.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        dispatch(MotionEvent.ACTION_DOWN, list.height * 0.2f)
        dispatch(MotionEvent.ACTION_MOVE, list.height * 0.4f)
        dispatch(MotionEvent.ACTION_MOVE, list.height * 0.6f)
        SystemClock.sleep(2)
        dispatch(endAction, list.height * 0.7f)
    }

    private fun typeKey(host: View, keyCode: Int, metaState: Int = 0) {
        val time = SystemClock.uptimeMillis()
        host.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        host.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }

    /** Runs [block] on the main thread with the DrawerView added in setUp. */
    private fun onDrawer(block: (DrawerView) -> Unit) {
        val host = drawer
        scenario!!.onActivity { block(host!!) }
    }

    @Test
    fun searchActionsAppearOnlyWhenEnabledOnAnEmptySearch() {
        onDrawer { host -> host.externalSearchActions = true }
        setQuery("zzz")
        awaitSearchActions()
        onDrawer { host ->
            val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
            assertTrue(actions.isShown)
            assertTrue("At least the web action resolves on the device", actions.childCount >= 1)
            assertEquals("Search with", (actions.getChildAt(0) as TextView).text.toString())
        }

        // Local matches do not hide provider actions.
        setQuery("eLd")
        awaitSearchActions()
        onDrawer { host -> assertTrue(host.findViewById<View>(R.id.drawer_search_actions).isShown) }

        // The setting keeps them out even on an empty search.
        onDrawer { host -> host.externalSearchActions = false }
        setQuery("zzz")
        awaitNoSearchActions()
    }

    @Test
    fun styleRefreshKeepsProviderAndCalculatorResult() {
        val handed = mutableListOf<Intent>()
        lateinit var stylePrefs: SurfaceStylePreferences
        lateinit var previousStyle: dev.vladon.vesna.launcher.settings.SurfaceStyle
        val surface = StyleSurface.DRAWER
        onDrawer { host ->
            stylePrefs = SurfaceStylePreferences(host.context)
            previousStyle = stylePrefs.get(surface)
        }
        try {
            onDrawer { host ->
                stylePrefs.setMinimumTextContrast(surface, MIN_STYLE_TEXT_CONTRAST)
                stylePrefs.set(surface, StyleColorRole.SURFACE, Color.WHITE)
                stylePrefs.set(surface, StyleColorRole.TEXT, Color.BLACK)
                host.refreshSurfaceStyle()
                host.externalSearchActions = true
                host.onSearchAction = { handed.add(it) }
                host.findViewById<EditText>(R.id.drawer_search).setText("2+2")
            }
            awaitSearchActions()
            onDrawer { host ->
                val search = host.findViewById<EditText>(R.id.drawer_search)
                val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
                val result = actions.getChildAt(0) as TextView
                val heading = actions.getChildAt(1) as TextView
                val scroll = actions.getChildAt(2) as android.widget.HorizontalScrollView
                val icons = scroll.getChildAt(0) as ViewGroup
                val web = (0 until icons.childCount).map { icons.getChildAt(it) }
                    .first { it.contentDescription == "Search the web" }
                assertTrue(actions.isShown)
                assertEquals("= 4", result.text.toString())
                assertEquals("Search with", heading.text.toString())
                assertEquals(Color.BLACK, result.currentTextColor)
                assertEquals(Color.BLACK, heading.currentTextColor)

                val gray = 0xFF707070.toInt()
                stylePrefs.set(surface, StyleColorRole.TEXT, gray)
                host.refreshSurfaceStyle()
                assertEquals("2+2", search.text.toString())
                assertTrue(result.isShown)
                assertTrue(heading.isShown)
                assertTrue(web.isShown)
                assertEquals("= 4", result.text.toString())
                assertEquals("Search with", heading.text.toString())
                assertEquals(gray, result.currentTextColor)
                assertEquals(gray, heading.currentTextColor)
                web.performClick()
                assertEquals(1, handed.size)
                assertEquals("2+2", handed[0].getStringExtra(SearchManager.QUERY) ?: handed[0].data?.getQueryParameter("q"))
            }
        } finally {
            onDrawer { host ->
                host.findViewById<EditText>(R.id.drawer_search).setText("")
                stylePrefs.setMinimumTextContrast(surface, previousStyle.minimumTextContrast)
                stylePrefs.set(surface, StyleColorRole.SURFACE, previousStyle.surface)
                stylePrefs.set(surface, StyleColorRole.TEXT, previousStyle.text)
                stylePrefs.set(surface, StyleColorRole.ACCENT, previousStyle.accent)
                host.refreshSurfaceStyle()
            }
        }
    }

    @Test
    fun offscreenProviderFooterReceivesStyleChangesBeforeReattachment() {
        lateinit var styles: SurfaceStylePreferences
        lateinit var previous: dev.vladon.vesna.launcher.settings.SurfaceStyle
        lateinit var actions: ViewGroup
        lateinit var searchActions: ViewGroup
        lateinit var heading: TextView
        var previousGrid: DrawerGrid? = null
        val surface = StyleSurface.DRAWER
        val apps = List(40) { app("dev.vladon.fixture.offscreen$it", ".Main", "Tool $it") }

        fun await(description: String, condition: (DrawerView) -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                onDrawer { ready = condition(it) }
                if (ready) return
                SystemClock.sleep(25)
            }
            throw AssertionError("Timed out waiting for $description")
        }

        onDrawer { host ->
            styles = SurfaceStylePreferences(host.context)
            previous = styles.get(surface)
            previousGrid = host.gridConfiguration
        }
        try {
            onDrawer { host ->
                styles.setMinimumTextContrast(surface, MIN_STYLE_TEXT_CONTRAST)
                styles.set(surface, StyleColorRole.SURFACE, Color.WHITE)
                styles.set(surface, StyleColorRole.TEXT, Color.BLACK)
                host.refreshSurfaceStyle()
                assertTrue(host.isOpen)
                assertFalse(host.isSearchOpen)
                host.gridConfiguration = DrawerGrid(4, 1, 4, 1)
                host.submitApps(apps)
                host.externalSearchActions = true
            }
            setQuery("tool")
            await("all search results and the provider footer") { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val adapter = list.adapter as DrawerAppsAdapter
                val layout = list.layoutManager as GridLayoutManager
                list.height > 0 && layout.spanCount == 1 &&
                    adapter.currentList.count { it is DrawerEntry.App } == apps.size &&
                    adapter.currentList.indexOf(DrawerEntry.Actions) >= apps.size
            }
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val adapter = list.adapter as DrawerAppsAdapter
                actions = requireNotNull(adapter.actionsView)
                searchActions = actions.findViewById(R.id.drawer_search_actions)
                (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(
                    adapter.currentList.indexOf(DrawerEntry.Actions), 0,
                )
            }
            await("the provider footer to be attached and visible") { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val position = (list.adapter as DrawerAppsAdapter).currentList.indexOf(DrawerEntry.Actions)
                val holder = list.findViewHolderForAdapterPosition(position)
                val visible = Rect()
                position >= 0 && holder != null && actions.parent === holder.itemView &&
                    actions.isAttachedToWindow && actions.getGlobalVisibleRect(visible) && !visible.isEmpty
            }
            onDrawer { host ->
                heading = searchActions.getChildAt(0) as TextView
                val visible = Rect()
                assertTrue(heading.isShown)
                assertTrue(heading.getGlobalVisibleRect(visible) && !visible.isEmpty)
                assertEquals(host.context.getString(R.string.search_with), heading.text.toString())
                assertEquals(Color.BLACK, heading.currentTextColor)
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(0, 0)
            }
            await("the provider footer to detach while the results are at the top") { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val position = (list.adapter as DrawerAppsAdapter).currentList.indexOf(DrawerEntry.Actions)
                val layout = list.layoutManager as GridLayoutManager
                position >= 0 && layout.findFirstVisibleItemPosition() == 0 &&
                    layout.findLastVisibleItemPosition() < position && list.canScrollVertically(1) &&
                    list.findViewHolderForAdapterPosition(position) == null && !actions.isAttachedToWindow
            }
            val gray = 0xFF707070.toInt()
            onDrawer { host ->
                styles.set(surface, StyleColorRole.TEXT, gray)
                host.refreshSurfaceStyle()
                assertFalse("The footer must stay detached while the style changes", actions.isAttachedToWindow)
                assertEquals(gray, heading.currentTextColor)
                assertEquals("tool", host.findViewById<EditText>(R.id.drawer_search).text.toString())
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val adapter = list.adapter as DrawerAppsAdapter
                (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(
                    adapter.currentList.indexOf(DrawerEntry.Actions), 0,
                )
            }
            await("the same styled provider footer to reattach") { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val adapter = list.adapter as DrawerAppsAdapter
                val position = adapter.currentList.indexOf(DrawerEntry.Actions)
                val holder = list.findViewHolderForAdapterPosition(position)
                val visible = Rect()
                position >= 0 && holder != null && adapter.actionsView === actions &&
                    actions.parent === holder.itemView && actions.isAttachedToWindow &&
                    actions.getGlobalVisibleRect(visible) && !visible.isEmpty
            }
            onDrawer { host ->
                assertTrue(host.findViewById<View>(R.id.drawer_search_actions) === searchActions)
                assertTrue(searchActions.getChildAt(0) === heading)
                val visible = Rect()
                assertTrue(heading.isShown)
                assertTrue(heading.getGlobalVisibleRect(visible) && !visible.isEmpty)
                assertEquals(host.context.getString(R.string.search_with), heading.text.toString())
                assertEquals(gray, heading.currentTextColor)
            }
        } finally {
            onDrawer { host ->
                host.gridConfiguration = previousGrid
                styles.setMinimumTextContrast(surface, previous.minimumTextContrast)
                styles.set(surface, StyleColorRole.SURFACE, previous.surface)
                styles.set(surface, StyleColorRole.TEXT, previous.text)
                styles.set(surface, StyleColorRole.ACCENT, previous.accent)
                host.refreshSurfaceStyle()
            }
        }
    }

    @Test
    fun searchActionTapHandsTheQueryToTheCallback() {
        val handed = mutableListOf<Intent>()
        onDrawer { host ->
            host.externalSearchActions = true
            host.onSearchAction = { handed.add(it) }
        }
        setQuery("golden gate bridge")
        awaitSearchActions()
        onDrawer { host ->
            val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
            val icons = (actions.getChildAt(1) as android.widget.HorizontalScrollView).getChildAt(0) as ViewGroup
            val web = (0 until icons.childCount).map { icons.getChildAt(it) }.first { it.contentDescription == "Search the web" }
            web.performClick()
            assertEquals(1, handed.size)
            assertEquals("golden gate bridge", handed[0].getStringExtra(SearchManager.QUERY) ?: handed[0].data?.getQueryParameter("q"))
        }
    }

    @Test
    fun calculatorCopiesResultWithoutLaunchingSearch() {
        val handed = mutableListOf<Intent>()
        onDrawer { host ->
            host.externalSearchActions = false
            host.onSearchAction = { handed.add(it) }
        }
        fun assertCopy(query: String, expected: String, label: String = "= $expected") {
            setQuery(query)
            awaitSearchActions(label)
            onDrawer { host ->
                val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
                val result = actions.getChildAt(0) as TextView
                assertEquals(label, result.text.toString())
                assertTrue(result.performClick())
                val clipboard = host.context.getSystemService(android.content.ClipboardManager::class.java)
                assertEquals(expected, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
                assertTrue(handed.isEmpty())
            }
        }
        assertCopy("2*(3+4)", "14")
        assertCopy("10km to mi", "6.21371192237334 mi", "6.214 ${targetContext.getString(R.string.search_unit_mile)}\n10 ${targetContext.getString(R.string.search_unit_kilometre)}")
    }

    private fun awaitSearchActions(expectedResult: String? = null) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            var visible = false
            onDrawer { host ->
                val list = host.findViewById<RecyclerView>(R.id.drawer_list)
                val position = (list.adapter as DrawerAppsAdapter).currentList.indexOf(DrawerEntry.Actions)
                if (position >= 0) {
                    list.scrollToPosition(position)
                    val actions = host.findViewById<ViewGroup>(R.id.drawer_search_actions)
                    // The row can still show the previous query; clipboard reads require window, not EditText, focus.
                    visible = actions?.isShown == true && (expectedResult == null ||
                        (host.hasWindowFocus() && (actions.getChildAt(0) as? TextView)?.text?.toString() == expectedResult))
                }
            }
            if (visible) return
            SystemClock.sleep(25)
        }
        if (expectedResult != null) throw AssertionError("Expected a focused drawer showing $expectedResult")
        throw AssertionError("Search actions were not attached to the result viewport")
    }

    private fun awaitNoSearchActions() {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            var absent = false
            onDrawer { host ->
                absent = (host.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter)
                    .currentList.none { it is DrawerEntry.Actions }
            }
            if (absent) return
            SystemClock.sleep(25)
        }
        throw AssertionError("Search actions remained in the result viewport")
    }

    private fun setQuery(text: String) {
        onDrawer { drawer ->
            drawer.findViewById<EditText>(R.id.drawer_search).setText(text)
        }
    }

    /**
     * Waits (bounded) until ListAdapter's ASYNC DiffUtil dispatch lands in
     * [androidx.recyclerview.widget.ListAdapter.getCurrentList] and then asserts
     * on the main thread. Adapter existence alone proves nothing about the diff;
     * the expected snapshot content does.
     */
    private fun assertVisibleLabels(expected: List<String>) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var lastActual: List<String> = emptyList()
        while (SystemClock.uptimeMillis() < deadline) {
            var matched = false
            onDrawer { drawer ->
                lastActual = drawer.visibleApps.map { it.label }
                matched = lastActual == expected
            }
            if (matched) return
            SystemClock.sleep(50)
        }
        throw AssertionError(
            "Drawer contents did not settle within 5s; expected=$expected actual=$lastActual",
        )
    }

    private fun visiblePagedTile(pager: DrawerPager, name: String): AppIconView? {
        fun visit(view: View): AppIconView? {
            if (view is AppIconView && view.isShown && view.contentDescription == name) {
                val visible = Rect()
                if (view.getGlobalVisibleRect(visible) && !visible.isEmpty && visible.width() == view.width) {
                    return view
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    visit(view.getChildAt(index))?.let { return it }
                }
            }
            return null
        }
        return visit(pager)
    }

    private fun assertNoResults(shown: Boolean) {
        onDrawer { host ->
            val empty = host.findViewById<TextView>(R.id.drawer_no_results)
            assertEquals(shown, empty.visibility == TextView.VISIBLE)
        }
    }
}
