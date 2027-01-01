package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.ui.DrawerView
import dev.vladon.vesna.launcher.ui.vesnaPaletteColor
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerSettingsSearchParityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    private data class PreviewCase(val context: Context, val palette: LauncherPalette, val dark: Boolean)

    @Test
    fun fullDrawerPreviewTracksIdleSearchSurfaceAndSelectedControls() {
        val prefix = "drawer-preview-parity-${UUID.randomUUID()}"
        val files = mutableSetOf<String>()
        val current = mutableStateOf<PreviewCase?>(null)
        val settingsScheme = mutableStateOf<ColorScheme?>(null)
        val parentStyle = mutableStateOf(SurfaceStyle())
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val fontScale = mutableStateOf(1f)
        val previewBounds = AtomicReference<Rect>()
        var runtime: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        current.value?.let { case ->
                            val density = activity.resources.displayMetrics.density
                            CompositionLocalProvider(
                                LocalContext provides case.context,
                                LocalConfiguration provides case.context.resources.configuration,
                                LocalDensity provides Density(density, fontScale.value),
                                LocalLayoutDirection provides direction.value,
                            ) {
                                VesnaTheme(dark = case.dark, palette = case.palette, colorScheme = settingsScheme.value) {
                                    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                                        DrawerSettingsPreviewContent(
                                            apps = emptyList(), hiddenApps = emptySet(),
                                            access = DrawerProfileAccess(setOf(1L), true, personalSerial = 1L),
                                            groups = DrawerGroups(), layoutMode = DrawerLayoutMode.GRID,
                                            placement = DrawerTabBarPlacement.NONE, iconPercent = 100,
                                            labelStyle = DrawerLabelStyle(), background = DrawerBackgroundMode.THEME,
                                            style = parentStyle.value, palette = case.palette,
                                            themeMode = if (case.dark) ThemeMode.DARK else ThemeMode.LIGHT,
                                            modifier = Modifier.width(320.dp).height(160.dp).onGloballyPositioned { coordinates ->
                                                val position = IntArray(2)
                                                activity.window.decorView.getLocationOnScreen(position)
                                                val bounds = coordinates.boundsInWindow()
                                                previewBounds.set(Rect(
                                                    (bounds.left + position[0]).roundToInt(),
                                                    (bounds.top + position[1]).roundToInt(),
                                                    (bounds.right + position[0]).roundToInt(),
                                                    (bounds.bottom + position[1]).roundToInt(),
                                                ))
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                fun startCase(palette: LauncherPalette, dark: Boolean): Context {
                    lateinit var result: Context
                    scenario.onActivity { activity ->
                        val configuration = Configuration(activity.resources.configuration).apply {
                            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                        }
                        val themed = ContextThemeWrapper(activity.createConfigurationContext(configuration), R.style.Theme_Vesna_Chrome)
                        if (palette.overlayStyle != 0) themed.theme.applyStyle(palette.overlayStyle, true)
                        result = object : ContextWrapper(themed) {
                            private var inflater: LayoutInflater? = null
                            override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
                                inflater ?: LayoutInflater.from(themed).cloneInContext(this).also { inflater = it }
                            } else super.getSystemService(name)

                            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                                val file = "$prefix-$name"
                                files.add(file)
                                return target.getSharedPreferences(file, mode)
                            }
                        }
                        result.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE).edit().clear().commit()
                        AppearancePreferences(result).apply {
                            this.palette = palette
                            themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
                            customPaletteSeed = 0xFFCC5438.toInt()
                        }
                        val resolved = loadPalette(result, palette)
                        result.installPalette(resolved)
                        settingsScheme.value = drawerSettingsColors(settingsBaseColors(dark, palette, resolved, result), SurfaceStyle())
                        parentStyle.value = SurfaceStyle()
                        direction.value = LayoutDirection.Ltr
                        fontScale.value = 1f
                        runtime = DrawerView(result).apply { open(showKeyboard = false) }
                        current.value = PreviewCase(result, palette, dark)
                    }
                    return result
                }

                fun runtimeColors(): Pair<Int, Int> {
                    var result = 0 to 0
                    scenario.onActivity {
                        val drawer = requireNotNull(runtime)
                        drawer.refreshSurfaceStyle()
                        val background = (drawer.background as ColorDrawable).color
                        val bar = drawer.findViewById<View>(R.id.drawer_search_bar)
                        val shape = bar.background.current as GradientDrawable
                        result = background to ColorUtils.compositeColors(shape.color!!.defaultColor, background)
                        assertTrue(drawer.isOpen && !drawer.isSearchOpen && !bar.isActivated)
                    }
                    return result
                }

                fun dp(value: Int): Int = (value * target.resources.displayMetrics.density).roundToInt()

                fun previewPixel(x: (Rect) -> Int, y: (Rect) -> Int): Int? {
                    val bounds = previewBounds.get() ?: return null
                    val image = automation.takeScreenshot() ?: return null
                    try {
                        val px = x(bounds)
                        val py = y(bounds)
                        return if (px in 0 until image.width && py in 0 until image.height) image.getPixel(px, py) else null
                    } finally {
                        image.recycle()
                    }
                }

                fun checkFill(label: String, expected: Int? = null) {
                    val (_, fill) = runtimeColors()
                    if (expected != null) assertEquals("$label runtime fill", expected, fill)
                    instrumentation.waitForIdleSync()
                    assertTrue("$label preview does not match runtime fill ${Integer.toHexString(fill)}", until {
                        previewPixel({ it.centerX() }, { it.top + dp(42) }) == fill
                    })
                }

                fun checkOutline(label: String) {
                    val (background, _) = runtimeColors()
                    val edgeY = (target.resources.displayMetrics.density / 2f).toInt()
                    var edge = background
                    scenario.onActivity {
                        val shape = requireNotNull(runtime).findViewById<View>(R.id.drawer_search_bar).background.current
                        val image = Bitmap.createBitmap(dp(160), dp(48), Bitmap.Config.ARGB_8888)
                        val old = Rect(shape.bounds)
                        try {
                            image.eraseColor(background)
                            shape.setBounds(0, 0, image.width, image.height)
                            shape.draw(Canvas(image))
                            edge = image.getPixel(image.width / 2, edgeY)
                        } finally {
                            shape.bounds = old
                            image.recycle()
                        }
                    }
                    assertNotEquals("$label runtime outline", background, edge)
                    instrumentation.waitForIdleSync()
                    assertTrue("$label preview outline differs from runtime", until {
                        previewPixel({ it.centerX() }, { it.top + dp(20) + edgeY })?.let { colorDistance(it, edge) <= 6 } == true
                    })
                }

                fun checkIcon(label: String, action: DrawerBarAction? = null) {
                    val (_, background) = runtimeColors()
                    val height = dp(24)
                    var width = 0
                    lateinit var expected: IntArray
                    scenario.onActivity {
                        val drawer = requireNotNull(runtime)
                        val drawable: Drawable = if (action == null) {
                            requireNotNull(drawer.findViewById<EditText>(R.id.drawer_search).compoundDrawablesRelative[0])
                        } else {
                            requireNotNull(drawer.findViewWithTag<ImageButton>("drawer:bar-action:${action.name}")?.drawable)
                        }
                        width = drawable.intrinsicWidth
                        expected = IntArray(width * height)
                        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        val old = Rect(drawable.bounds)
                        try {
                            image.eraseColor(background)
                            drawable.setBounds(0, 0, width, height)
                            drawable.draw(Canvas(image))
                            image.getPixels(expected, 0, width, 0, 0, width, height)
                        } finally {
                            drawable.bounds = old
                            image.recycle()
                        }
                    }
                    instrumentation.waitForIdleSync()
                    assertTrue("$label preview icon differs from the drawer", until {
                        val bounds = previewBounds.get() ?: return@until false
                        val image = automation.takeScreenshot() ?: return@until false
                        try {
                            val leading = action == null
                            val left = if ((direction.value == LayoutDirection.Ltr) == leading) {
                                bounds.left + dp(32)
                            } else {
                                bounds.right - dp(32) - width
                            }
                            val top = bounds.top + dp(30)
                            if (left < 0 || top < 0 || left + width > image.width || top + height > image.height) return@until false
                            var union = 0
                            var overlap = 0
                            var matching = 0
                            for (y in 0 until height) for (x in 0 until width) {
                                val wanted = expected[y * width + x]
                                val actual = image.getPixel(left + x, top + y)
                                val wantedInk = colorDistance(wanted, background) > 32
                                val actualInk = colorDistance(actual, background) > 32
                                if (wantedInk || actualInk) union++
                                if (wantedInk && actualInk) {
                                    overlap++
                                    if (colorDistance(wanted, actual) <= 48) matching++
                                }
                            }
                            union > 10 && overlap * 100 >= union * 60 && matching * 100 >= overlap * 70
                        } finally {
                            image.recycle()
                        }
                    })
                }

                for (palette in listOf(LauncherPalette.VESNA, LauncherPalette.OCEAN, LauncherPalette.SUNSET, LauncherPalette.CUSTOM, LauncherPalette.SYSTEM)) {
                    for (dark in listOf(false, true)) {
                        val context = startCase(palette, dark)
                        val label = "$palette ${if (dark) "dark" else "light"}"
                        val scheme = context.paletteColors(palette).scheme(dark)
                        val controlSurface = context.vesnaPaletteColor(R.attr.home_control_surface)
                        assertEquals("$label palette role", scheme.surfaceContainerHigh.toArgb(), controlSurface)
                        var defaultFill = controlSurface
                        checkFill("$label default", defaultFill)

                        if (palette == LauncherPalette.CUSTOM) {
                            val oldDefault = defaultFill
                            scenario.onActivity {
                                AppearancePreferences(context).customPaletteSeed = 0xFF2D8ACE.toInt()
                                val replacement = loadPalette(context, palette)
                                context.installPalette(replacement)
                                settingsScheme.value = drawerSettingsColors(settingsBaseColors(dark, palette, replacement, context), SurfaceStyle())
                            }
                            defaultFill = context.vesnaPaletteColor(R.attr.home_control_surface)
                            assertNotEquals("$label changed custom palette", oldDefault, defaultFill)
                            checkFill("$label changed custom palette", defaultFill)
                        }
                        if (palette != LauncherPalette.VESNA && palette != LauncherPalette.CUSTOM) continue
                        val styles = SurfaceStylePreferences(context)
                        val preferences = DrawerPreferences(context)
                        val drawerFill = 0xFF314B3D.toInt()
                        val searchFill = 0xFF73528A.toInt()
                        scenario.onActivity {
                            styles.set(StyleSurface.DRAWER, StyleColorRole.SURFACE, drawerFill)
                            parentStyle.value = styles.get(StyleSurface.DRAWER)
                        }
                        checkFill("$label parent override", defaultFill)
                        scenario.onActivity {
                            styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, searchFill)
                            styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, Color.WHITE)
                        }
                        checkFill("$label search override", searchFill)
                        scenario.onActivity { preferences.searchAppearance = DrawerSearchAppearance(transparency = 40, radiusDp = 0) }
                        checkFill("$label partial transparency", ColorUtils.blendARGB(searchFill, drawerFill, .4f))
                        scenario.onActivity { preferences.searchAppearance = DrawerSearchAppearance(transparency = 100, radiusDp = 0) }
                        checkFill("$label full transparency", drawerFill)
                        scenario.onActivity { preferences.searchAppearance = DrawerSearchAppearance(wireframe = true, radiusDp = 0) }
                        checkFill("$label wireframe", drawerFill)
                        checkOutline(label)
                        scenario.onActivity {
                            preferences.searchAppearance = DrawerSearchAppearance.Default
                            styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, null)
                            styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, null)
                            styles.set(StyleSurface.DRAWER, StyleColorRole.SURFACE, null)
                            parentStyle.value = styles.get(StyleSurface.DRAWER)
                        }
                        checkFill("$label restored", defaultFill)
                        checkIcon("$label default logo")
                        scenario.onActivity { requireNotNull(runtime).findViewById<EditText>(R.id.drawer_search).setText("calendar") }
                        checkIcon("$label default logo while typing")
                        scenario.onActivity {
                            requireNotNull(runtime).findViewById<EditText>(R.id.drawer_search).text.clear()
                            preferences.barOptions = DrawerBarOptions(logo = DrawerBarLogo.SEARCH)
                        }
                        checkIcon("$label explicit magnifier")
                        scenario.onActivity {
                            direction.value = LayoutDirection.Rtl
                            fontScale.value = 2f
                            preferences.barOptions = DrawerBarOptions(DrawerBarLogo.APPS, true, listOf(DrawerBarAction.VOICE))
                            styles.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.TEXT, 0xFFEA2051.toInt())
                        }
                        checkIcon("$label selected logo")
                        checkIcon("$label selected action", DrawerBarAction.VOICE)
                        scenario.onActivity {
                            preferences.barOptions = DrawerBarOptions(DrawerBarLogo.VESNA, false, listOf(DrawerBarAction.DATE))
                        }
                        checkIcon("$label changed logo")
                        checkIcon("$label changed action", DrawerBarAction.DATE)
                        scenario.onActivity { requireNotNull(runtime).findViewById<EditText>(R.id.drawer_search).setText("calendar") }
                        checkIcon("$label selected logo while typing")
                    }
                }
            }
        } finally {
            files.forEach { target.deleteSharedPreferences(it) }
        }
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun colorDistance(first: Int, second: Int): Int = maxOf(
        abs(Color.red(first) - Color.red(second)),
        abs(Color.green(first) - Color.green(second)),
        abs(Color.blue(first) - Color.blue(second)),
    )
}
