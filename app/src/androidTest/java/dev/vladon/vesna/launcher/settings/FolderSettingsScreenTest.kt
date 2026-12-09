package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import java.util.UUID
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderSettingsScreenTest {
    @Test
    fun implicitFolderDeepLinkResolvesToSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/folders"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
        val matches = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue(matches.any { it.activityInfo.name == SettingsActivity::class.java.name })
    }

    @Test
    fun previewIncludesOnlyVisibleAppsFromTheUnlockedCurrentProfile() {
        val personal = LauncherApp(AppKey("calendar", "Main", 10), "Calendar")
        val secondActivity = LauncherApp(AppKey("calendar", "Other", 10), "Calendar")
        val work = LauncherApp(AppKey("calendar", "Main", 11), "Calendar")
        val hidden = LauncherApp(AppKey("hidden", "Main", 10), "Hidden")
        val others = (0..9).map { LauncherApp(AppKey("app$it", "Main", 10), "App $it") }
        val apps = listOf(hidden, work, personal, secondActivity) + others
        assertEquals(listOf(personal, secondActivity) + others.take(7),
            folderPreviewApps(apps, setOf(10, 11), setOf(hidden.key), 10, true))
        assertEquals(emptyList<LauncherApp>(), folderPreviewApps(apps, setOf(11), emptySet(), 10, true))
        assertEquals(emptyList<LauncherApp>(), folderPreviewApps(apps, setOf(10, 11), emptySet(), 10, false))
        assertEquals(emptyList<LauncherApp>(), folderPreviewApps(apps, setOf(10, 11), emptySet(), null, true))
    }

    @Test
    fun folderAndColorEditorPreviewsUseResolvedPaletteAndCustomOverrides() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val preferenceName = "folder-palette-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                if (name == "vesna_launcher") context.getSharedPreferences(preferenceName, mode)
                else super.getSharedPreferences(name, mode)
        }
        val light = LauncherPalette.VESNA.lightScheme.copy(
            surfaceContainerHigh = ComposeColor(0xFFF2D4C0),
            onSurface = ComposeColor(0xFF212121),
        )
        val dark = LauncherPalette.VESNA.darkScheme.copy(
            surfaceContainerHigh = ComposeColor(0xFF263849),
            onSurface = ComposeColor(0xFFF4F4F4),
        )
        val resolved = ResolvedPalette(LauncherPalette.VESNA, light, dark)
        isolated.installPalette(resolved)
        val appearance = AppearancePreferences(isolated).apply {
            palette = LauncherPalette.VESNA
            themeMode = ThemeMode.LIGHT
        }
        val folder = FolderPreferences(isolated).snapshot().copy(shadow = false)
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val source = mutableStateOf(LauncherPalette.VESNA)
        val style = mutableStateOf(SurfaceStyle())
        val editing = mutableStateOf(false)
        val folderLabel = "Folder preview fixture"
        val editorLabel = context.getString(R.string.settings_style_preview, context.getString(R.string.folder_colors))
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides isolated) {
                            VesnaTheme(dark = mode.value == ThemeMode.DARK, colorScheme = resolved.scheme(mode.value == ThemeMode.DARK)) {
                                if (editing.value) {
                                    SurfaceStyleEditor(
                                        surface = StyleSurface.FOLDER,
                                        title = R.string.folder_colors,
                                        style = style.value,
                                        legacyStyle = null,
                                        role = StyleColorRole.SURFACE,
                                        onRoleChange = {},
                                        palette = source.value,
                                        themeMode = mode.value,
                                        drawerBackground = DrawerBackgroundMode.THEME,
                                        apps = emptyList(),
                                        onColorChange = { _, _ -> },
                                        onMinimumTextToneDifferenceChange = {},
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Box(Modifier.width(320.dp).semantics { contentDescription = folderLabel }) {
                                        FolderSettingsPreview(
                                            appearance = folder,
                                            apps = emptyList(),
                                            desktopPercent = 100,
                                            iconsPage = false,
                                            height = 300.dp,
                                            wallpaperActive = false,
                                            surface = style.value,
                                            showLabels = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                fun assertPreview(isEditor: Boolean, selectedPalette: LauncherPalette, selectedMode: ThemeMode, selectedStyle: SurfaceStyle) {
                    scenario.onActivity {
                        appearance.palette = selectedPalette
                        isolated.installPalette(ResolvedPalette(selectedPalette, light, dark))
                        source.value = selectedPalette
                        appearance.themeMode = selectedMode
                        mode.value = selectedMode
                        style.value = selectedStyle
                        editing.value = isEditor
                    }
                    val scheme = resolved.scheme(selectedMode == ThemeMode.DARK)
                    val expectedFill = selectedStyle.surface ?: scheme.surfaceContainerHigh.toArgb()
                    val expectedInk = selectedStyle.readableText(selectedStyle.text ?: scheme.onSurface.toArgb(), expectedFill)
                    val label = if (isEditor) editorLabel else folderLabel
                    assertTrue("Preview must render the folder surface and readable ink ($isEditor, $selectedMode)", until {
                        val node = automation.rootInActiveWindow?.findVisible {
                            it.contentDescription?.toString() == label
                        } ?: return@until false
                        val bounds = Rect().also(node::getBoundsInScreen)
                        val bitmap = automation.takeScreenshot() ?: return@until false
                        try {
                            if (!bounds.intersect(0, 0, bitmap.width, bitmap.height)) return@until false
                            var fillPixels = 0
                            var inkPixels = 0
                            for (y in bounds.top until bounds.bottom) {
                                for (x in bounds.left until bounds.right) {
                                    when (bitmap.getPixel(x, y)) {
                                        expectedFill -> fillPixels++
                                        expectedInk -> inkPixels++
                                    }
                                    if (fillPixels >= 20 && inkPixels >= 3) return@until true
                                }
                            }
                            false
                        } finally {
                            bitmap.recycle()
                        }
                    })
                }
                for (isEditor in listOf(false, true)) {
                    assertPreview(isEditor, LauncherPalette.VESNA, ThemeMode.LIGHT, SurfaceStyle())
                    assertPreview(isEditor, LauncherPalette.VESNA, ThemeMode.DARK, SurfaceStyle())
                    assertPreview(isEditor, LauncherPalette.SYSTEM, ThemeMode.LIGHT, SurfaceStyle())
                    assertPreview(isEditor, LauncherPalette.SYSTEM, ThemeMode.DARK, SurfaceStyle())
                    assertPreview(isEditor, LauncherPalette.VESNA, ThemeMode.LIGHT, SurfaceStyle(surface = 0xFFCEDAEF.toInt(), text = 0xFF102844.toInt()))
                    assertPreview(isEditor, LauncherPalette.VESNA, ThemeMode.DARK, SurfaceStyle(surface = 0xFF28344B.toInt(), text = 0xFFEDF7FF.toInt()))
                }
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun previewRendersLinkedAndIndependentPreciseSizes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "folder-preview-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val folders = FolderPreferences(stored)
            folders.iconPercent = 126
            folders.matchDesktopSize = true
            val appearance = mutableStateOf(folders.snapshot())
            val desktop = mutableStateOf(100)
            val baseline = (43.5f * context.resources.displayMetrics.density).roundToInt()
            val sample = LauncherApp(AppKey("test.folder.preview", "Main"), "Preview", ColorDrawable(Color.RED))
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        VesnaTheme(dark = false) {
                            Box(Modifier.width(320.dp)) {
                                FolderSettingsPreview(
                                    appearance = appearance.value,
                                    apps = listOf(sample),
                                    desktopPercent = desktop.value,
                                    iconsPage = false,
                                    height = 300.dp,
                                    wallpaperActive = false,
                                    surface = SurfaceStyle(),
                                    showLabels = true,
                                )
                            }
                        }
                    }
                }
                fun artworkWidth(): Int {
                    var width = 0
                    scenario.onActivity { activity ->
                        fun visit(view: View) {
                            if (view is ImageView && (view.drawable as? ColorDrawable)?.color == Color.RED) {
                                width = view.width
                            }
                            if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
                        }
                        visit(activity.window.decorView)
                    }
                    return width
                }
                assertTrue("The 100% preview must match the baseline width", until { artworkWidth() == baseline })
                scenario.onActivity { desktop.value = 120 }
                assertTrue("The 120% preview must match the scaled baseline width", until { artworkWidth() == (baseline * 1.2f).roundToInt() })
                val width120 = artworkWidth()
                scenario.onActivity { desktop.value = 125 }
                assertTrue("The 125% preview must match the scaled baseline width", until { artworkWidth() == (baseline * 1.25f).roundToInt() })
                val width125 = artworkWidth()
                scenario.onActivity { desktop.value = 214 }
                assertTrue("The linked preview must render 214% larger than 125%", until { artworkWidth() > width125 })
                val width214 = artworkWidth()
                scenario.onActivity { desktop.value = 150 }
                assertTrue("The linked preview must render 150% smaller than 214%", until { artworkWidth() in (width125 + 1) until width214 })
                val width150 = artworkWidth()
                scenario.onActivity { desktop.value = 200 }
                assertTrue("The linked preview must render 200% larger than 150%", until { artworkWidth() > width150 })
                scenario.onActivity { desktop.value = 120 }
                assertTrue("The linked preview must return to its 120% width", until { artworkWidth() == width120 })
                scenario.onActivity {
                    folders.matchDesktopSize = false
                    appearance.value = folders.snapshot()
                }
                assertTrue("Unlinking restores the saved 126% preview", until { artworkWidth() == (baseline * 1.26f).roundToInt() })
                assertEquals(126, folders.iconPercent)
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun paletteInkAndLinkedSliderHonorSettingsAndRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val prefix = "folder-visual-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences("$prefix-$name", mode)
        }
        val folders = FolderPreferences(isolated)
        val workspace = WorkspacePreferences(isolated)
        val styles = SurfaceStylePreferences(isolated)
        folders.iconPercent = 126
        folders.matchDesktopSize = true
        workspace.iconScalePercent = 125
        val light = lightColorScheme(
            primary = ComposeColor(0xFF435986), onPrimary = ComposeColor.White,
            primaryContainer = ComposeColor(0xFFD6E0FA), onPrimaryContainer = ComposeColor(0xFF777777),
            surface = ComposeColor(0xFFFAF8FA), surfaceContainer = ComposeColor(0xFFF0EEF3),
            surfaceContainerHighest = ComposeColor(0xFFDDDFE9), onSurface = ComposeColor(0xFF111217),
            onSurfaceVariant = ComposeColor(0xFF444A56), outlineVariant = ComposeColor(0xFFC5C8D5),
        )
        val dark = darkColorScheme(
            primary = ComposeColor(0xFFBAC9F2), onPrimary = ComposeColor(0xFF192D53),
            primaryContainer = ComposeColor(0xFF314466), onPrimaryContainer = ComposeColor(0xFFD6E0FA),
            surface = ComposeColor(0xFF11141A), surfaceContainer = ComposeColor(0xFF1E222A),
            surfaceContainerHighest = ComposeColor(0xFF333842), onSurface = ComposeColor(0xFFF4F5FA),
            onSurfaceVariant = ComposeColor(0xFFC2C5D6), outlineVariant = ComposeColor(0xFF444A56),
        )
        val lightInk = gestureSettingsTextColor(light, SurfaceStyle(), light.surfaceContainerHighest)
        val darkInk = gestureSettingsTextColor(dark, SurfaceStyle(), dark.surfaceContainerHighest)
        assertNotEquals(light.onSurface, lightInk)
        assertNotEquals(light.onPrimaryContainer, lightInk)
        assertTrue(lightInk.blue > lightInk.red)
        assertTrue(ColorUtils.calculateContrast(lightInk.toArgb(), light.surfaceContainerHighest.toArgb()) >= 4.5)
        val scheme = mutableStateOf(light)
        val style = mutableStateOf(SurfaceStyle())
        val direction = mutableStateOf(LayoutDirection.Ltr)
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean) = automation.rootInActiveWindow?.findVisible(predicate)
        fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
        fun containsColor(rect: Rect, color: Int): Boolean {
            val clipped = Rect(rect)
            val image = automation.takeScreenshot() ?: return false
            try {
                if (!clipped.intersect(0, 0, image.width, image.height)) return false
                for (y in clipped.top until clipped.bottom) for (x in clipped.left until clipped.right) {
                    if (image.getPixel(x, y) == color) return true
                }
                return false
            } finally {
                image.recycle()
            }
        }
        fun containsColor(node: AccessibilityNodeInfo?, color: Int): Boolean = node?.let { containsColor(bounds(it), color) } ?: false
        val sliderTitle = context.getString(R.string.folder_icon_size)
        val screenTitle = context.getString(R.string.settings_directory_folders)
        val match = context.getString(R.string.folder_match_desktop)
        fun label(text: String) = find { it.text?.toString() == text }
        fun slider() = find { it.contentDescription?.toString() == sliderTitle && it.rangeInfo != null }
        fun step(suffix: String) = find { it.contentDescription?.toString() == "$sliderTitle $suffix" }
        fun assertInk(color: ComposeColor) {
            assertTrue("Folder title and icon-size label must use the requested ink", until {
                val percentage = context.getString(R.string.settings_icon_size_value, slider()?.rangeInfo?.current?.toInt() ?: return@until false)
                containsColor(label(screenTitle), color.toArgb()) && containsColor(label(sliderTitle), color.toArgb()) &&
                    containsColor(label(match), color.toArgb()) && containsColor(label(percentage), color.toArgb())
            })
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val screenContext = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences("$prefix-$name", mode)
                    }
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides screenContext, LocalLayoutDirection provides direction.value) {
                            VesnaTheme(dark = false, colorScheme = scheme.value.withSettingsStyle(style.value)) {
                                CompositionLocalProvider(LocalContentColor provides ComposeColor.Magenta) {
                                    FolderSettingsScreen(onBack = {}, onColors = {})
                                }
                            }
                        }
                    }
                }
                assertInk(lightInk)
                assertTrue(until { slider()?.rangeInfo?.current == 125f })
                val linked = requireNotNull(slider())
                assertFalse(linked.isEnabled)
                assertFalse(linked.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
                assertFalse(linked.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                    putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 110f)
                }))
                assertEquals(126, folders.iconPercent)
                assertTrue("The disabled linked slider keeps its palette thumb and muted track", until {
                    containsColor(slider(), light.primary.toArgb()) &&
                        containsColor(slider(), lerp(light.primary, light.surface, .5f).toArgb()) &&
                        containsColor(slider(), lerp(light.primary, light.surface, .85f).toArgb())
                })
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                fun revealTouchTarget(locate: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                    repeat(40) { attempt ->
                        val viewport = find { it.isScrollable } ?: return null
                        val area = bounds(viewport)
                        if (area.isEmpty) return null
                        val node = locate()
                        val rect = node?.let(::bounds)
                        if (node != null && rect != null && rect.width() >= minimum && rect.height() >= minimum &&
                            rect.left >= area.left && rect.right <= area.right && rect.top >= area.top && rect.bottom <= area.bottom) return node
                        val forward = if (rect != null) rect.centerY() >= area.centerY() else attempt < 20
                        val distance = (area.height() / 6).coerceAtLeast(1)
                        val x = area.left + (area.width() / 12).coerceAtLeast(1)
                        val start = area.centerY() + if (forward) distance else -distance
                        val end = area.centerY() + if (forward) -distance else distance
                        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input swipe $x $start $x $end 300")).use { it.readBytes() }
                        automation.waitForIdle(100, 2_000)
                    }
                    return null
                }
                val minus = requireNotNull(step("−"))
                val plus = requireNotNull(step("+"))
                for (button in listOf(minus, plus)) {
                    assertFalse(button.isEnabled)
                    val rect = bounds(button)
                    assertTrue("Stepper target must be at least 48dp", rect.width() >= minimum && rect.height() >= minimum)
                }
                assertTrue(until {
                    listOf(step("−"), step("+")).all {
                        containsColor(it, light.onPrimary.toArgb()) &&
                            containsColor(it, lerp(light.primary, light.surface, .5f).toArgb())
                    }
                })
                assertTrue(bounds(plus).centerX() > bounds(minus).centerX())
                assertFalse(plus.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals(126, folders.iconPercent)
                scenario.onActivity { direction.value = LayoutDirection.Rtl }
                assertTrue("RTL reverses the stepper positions", until {
                    val left = step("+") ?: return@until false
                    val right = step("−") ?: return@until false
                    bounds(left).centerX() < bounds(right).centerX() &&
                        bounds(left).width() >= minimum && bounds(right).width() >= minimum
                })
                val checkbox = requireNotNull(find { it.isCheckable && it.contentDescription?.toString() == match })
                val checkboxBounds = bounds(checkbox)
                assertTrue(checkboxBounds.width() >= minimum && checkboxBounds.height() >= minimum)
                assertTrue(checkbox.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { slider()?.let { it.isEnabled && it.rangeInfo.current == 126f } == true })
                val unlinkedSlider = requireNotNull(slider())
                assertTrue(unlinkedSlider.isFocusable)
                assertTrue(unlinkedSlider.isFocused || unlinkedSlider.actionList.any { it.id == AccessibilityNodeInfo.ACTION_FOCUS })
                val range = requireNotNull(slider()).rangeInfo
                assertEquals(70f, range.min, .001f)
                assertEquals(200f, range.max, .001f)
                fun setProgress(value: Float) {
                    val progress = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value) }
                    assertTrue(requireNotNull(slider()).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, progress))
                }
                setProgress(70f)
                assertTrue(until { slider()?.rangeInfo?.current == 70f && folders.iconPercent == 70 && step("−")?.isEnabled == false })
                setProgress(200f)
                assertTrue(until { slider()?.rangeInfo?.current == 200f && folders.iconPercent == 200 && step("+")?.isEnabled == false })
                setProgress(126f)
                assertTrue(until { slider()?.rangeInfo?.current == 126f && folders.iconPercent == 126 })
                assertTrue(requireNotNull(find { it.isCheckable && it.contentDescription?.toString() == match }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { slider()?.let { !it.isEnabled && it.rangeInfo.current == 125f } == true })
                scenario.onActivity { workspace.iconScalePercent = 126 }
                assertTrue(until { slider()?.let { !it.isEnabled && it.rangeInfo.current == 126f } == true })
                scenario.onActivity { workspace.iconScalePercent = 214 }
                assertTrue(until {
                    slider()?.let {
                        !it.isEnabled && it.rangeInfo.current == 214f && it.rangeInfo.max >= 214f &&
                            it.actionList.none { action -> action.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id }
                    } == true
                })
                assertEquals(126, folders.iconPercent)
                assertTrue(requireNotNull(find { it.isCheckable && it.contentDescription?.toString() == match }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { slider()?.let { it.isEnabled && it.rangeInfo.current == 126f } == true && folders.iconPercent == 126 })
                val enabledMinus = requireNotNull(step("−"))
                assertTrue(enabledMinus.isEnabled)
                assertTrue(until {
                    containsColor(step("−"), light.onPrimary.toArgb()) &&
                        containsColor(step("−"), light.primary.toArgb())
                })
                assertTrue(enabledMinus.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { folders.iconPercent == 125 && slider()?.rangeInfo?.current == 125f })
                val enabledPlus = requireNotNull(step("+"))
                assertTrue(enabledPlus.isEnabled)
                assertTrue(enabledPlus.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { folders.iconPercent == 126 && slider()?.rangeInfo?.current == 126f })
                setProgress(110f)
                assertTrue(until { folders.iconPercent == 110 })
                assertEquals(214, workspace.iconScalePercent)
                scenario.onActivity {
                    styles.setMinimumTextContrast(StyleSurface.SETTINGS, 70)
                    style.value = styles.get(StyleSurface.SETTINGS)
                }
                val strictColors = light.withSettingsStyle(style.value)
                val strictInk = gestureSettingsTextColor(strictColors, style.value, strictColors.surfaceContainerHighest)
                assertTrue(ColorUtils.calculateContrast(strictInk.toArgb(), strictColors.surfaceContainerHighest.toArgb()) >= 7.0)
                assertInk(strictInk)
                val customSurface = ComposeColor(0xFFFAF8FA)
                val customText = ComposeColor(0xFF21314A)
                val customAccent = ComposeColor(0xFF344E83)
                scenario.onActivity {
                    styles.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, customSurface.toArgb())
                    styles.set(StyleSurface.SETTINGS, StyleColorRole.TEXT, customText.toArgb())
                    styles.set(StyleSurface.SETTINGS, StyleColorRole.ACCENT, customAccent.toArgb())
                    styles.setMinimumTextContrast(StyleSurface.SETTINGS, 70)
                    style.value = styles.get(StyleSurface.SETTINGS)
                }
                assertInk(customText)
                val matchAgain = requireNotNull(find { it.isCheckable && it.contentDescription?.toString() == match })
                assertTrue(matchAgain.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { slider()?.let { !it.isEnabled && it.rangeInfo.current == 214f } == true })
                assertTrue("The disabled slider at 214% must show the custom thumb and active track", until {
                    containsColor(slider(), customAccent.toArgb()) &&
                        containsColor(slider(), lerp(customAccent, customSurface, .5f).toArgb())
                })
                scenario.onActivity { workspace.iconScalePercent = 125 }
                assertTrue(until { slider()?.let { !it.isEnabled && it.rangeInfo.current == 125f } == true })
                assertTrue("The disabled slider must follow the custom accent", until {
                    containsColor(slider(), customAccent.toArgb()) &&
                        containsColor(slider(), lerp(customAccent, customSurface, .5f).toArgb()) &&
                        containsColor(slider(), lerp(customAccent, customSurface, .85f).toArgb())
                })
                val customColors = light.withSettingsStyle(style.value)
                assertTrue(until {
                    listOf(step("−"), step("+")).all {
                        containsColor(it, customColors.onPrimary.toArgb()) &&
                            containsColor(it, lerp(customColors.primary, customColors.surface, .5f).toArgb())
                    }
                })
                scenario.onActivity {
                    for (role in StyleColorRole.entries) styles.set(StyleSurface.SETTINGS, role, null)
                    styles.resetMinimumTextContrast(StyleSurface.SETTINGS)
                    style.value = styles.get(StyleSurface.SETTINGS)
                    scheme.value = dark
                }
                assertInk(darkInk)
                assertTrue(until {
                    listOf(step("−"), step("+")).all {
                        containsColor(it, dark.onPrimary.toArgb()) &&
                            containsColor(it, lerp(dark.primary, dark.surface, .5f).toArgb())
                    }
                })
                fun control(description: String, checkable: Boolean): AccessibilityNodeInfo? {
                    val node = find { node ->
                        (node.contentDescription?.toString() == description || node.text?.toString() == description) &&
                            generateSequence(node) { it.parent }.any { it.isClickable && (!checkable || it.isCheckable) }
                    } ?: return null
                    return generateSequence(node) { it.parent }.firstOrNull { it.isClickable && (!checkable || it.isCheckable) }
                }
                val labelSwitch = requireNotNull(revealTouchTarget { control(context.getString(R.string.settings_section_label), true) }) {
                    "Label switch is not fully visible with a 48dp target"
                }
                assertTrue(until { containsColor(label(context.getString(R.string.settings_section_label)), darkInk.toArgb()) })
                val labelSwitchBounds = bounds(labelSwitch)
                assertTrue(labelSwitchBounds.width() >= minimum && labelSwitchBounds.height() >= minimum)
                assertTrue(labelSwitch.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { !folders.showLabels })
                val labelOptions = requireNotNull(revealTouchTarget { control(context.getString(R.string.settings_label_options), false) }) {
                    "Label options are not fully visible with a 48dp target"
                }
                val labelOptionsBounds = bounds(labelOptions)
                assertTrue(labelOptionsBounds.width() >= minimum && labelOptionsBounds.height() >= minimum)
                assertTrue(labelOptions.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val fontSizeSlider = requireNotNull(revealTouchTarget {
                    find { it.contentDescription?.toString() == context.getString(R.string.settings_label_font_size) && it.rangeInfo != null }
                }) { "Label font-size slider is not fully visible with a 48dp target" }
                assertFalse("Label font-size slider must be disabled when folder labels are off", fontSizeSlider.isEnabled)
                assertEquals(folders.labelPercent.toFloat(), fontSizeSlider.rangeInfo.current, .001f)
                val colors = requireNotNull(revealTouchTarget { control(context.getString(R.string.folder_colors), false) }) {
                    "Colors action is not fully visible with a 48dp target"
                }
                assertTrue("Colors action must be enabled", colors.isEnabled)
                val colorsTextBounds = bounds(colors).apply {
                    if (direction.value == LayoutDirection.Rtl) left = centerX() else right = centerX()
                }
                assertTrue("Colors action text must use dark ink", until {
                    containsColor(colorsTextBounds, darkInk.toArgb())
                })
                val mode = requireNotNull(revealTouchTarget { control(context.getString(R.string.folder_mode), false) }) {
                    "Mode button is not fully visible with a 48dp target"
                }
                assertTrue("Mode button must be enabled", mode.isEnabled)
                assertTrue("Mode button must use dark ink", until {
                    containsColor(bounds(mode), darkInk.toArgb())
                })
            }
        } finally {
            context.deleteSharedPreferences("$prefix-vesna_launcher")
        }
    }

    @Test
    fun menusGridAndAppearancePersistAcrossRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = FolderPreferences(context)
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val saved = stored.all.filterKeys { it.startsWith("folder_") }
        try {
            preferences.mode = FolderMode.WINDOW
            preferences.cardBackground = true
            preferences.alignBottom = false
            preferences.horizontalPaging = false
            preferences.rows = 3
            preferences.columns = 4
            preferences.iconLayout = FolderIconLayout.GRID_2
            preferences.backgroundShape = FolderBackgroundShape.ADAPTIVE
            preferences.matchWindowColor = true
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/folders"))
                .setClass(context, SettingsActivity::class.java)
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                val automation = instrumentation.uiAutomation
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                    automation.rootInActiveWindow?.findVisible(predicate)
                fun scrollTo(label: String): AccessibilityNodeInfo? {
                    repeat(20) {
                        find {
                            (it.text?.toString() == label || it.contentDescription?.toString() == label) &&
                                generateSequence(it) { node -> node.parent }.any { node -> node.isClickable }
                        }?.let { return it }
                        val scroll = find { it.isScrollable }
                        scroll?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        SystemClock.sleep(100)
                    }
                    return null
                }
                fun click(label: String) {
                    val node = scrollTo(label)
                    val action = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
                    assertTrue("Missing action: $label", action != null)
                    assertTrue("Could not select: $label", action!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                fun text(id: Int) = context.getString(id)
                assertTrue(until { find { it.text?.toString() == text(R.string.settings_directory_folders) } != null })
                click(text(R.string.folder_mode))
                click(text(R.string.folder_mode_immersive))
                assertTrue(until { preferences.mode == FolderMode.IMMERSIVE })
                click(text(R.string.folder_card_background))
                click(text(R.string.folder_align_bottom))
                assertTrue(until { !preferences.cardBackground })
                assertTrue(until { preferences.alignBottom })
                click(text(R.string.folder_grid))
                click(text(R.string.folder_columns) + " +")
                click(context.getString(android.R.string.ok))
                assertTrue(until { preferences.columns == 5 })
                click(text(R.string.folder_scroll_direction))
                click(text(R.string.folder_scroll_horizontal))
                assertTrue(until { preferences.horizontalPaging })
                click(text(R.string.folder_icon_appearance))
                click(text(R.string.folder_icon_grid_3))
                assertTrue(until { preferences.iconLayout == FolderIconLayout.GRID_3 })
                click(text(R.string.folder_more))
                click(text(R.string.folder_shape_hexagon_point))
                assertTrue(until { preferences.backgroundShape == FolderBackgroundShape.HEXAGON_POINT })
                click(text(R.string.folder_match_window_color))
                assertTrue(until { !preferences.matchWindowColor })
                click(text(R.string.folder_icon_background_color))
                assertTrue(until { find { it.isEditable } != null })
                val input = requireNotNull(find { it.isEditable })
                val value = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "#FF2255AA") }
                assertTrue(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value))
                click(context.getString(android.R.string.ok))
                assertTrue(until { preferences.iconBackgroundColor == 0xFF2255AA.toInt() })
                scenario.recreate()
                assertTrue(until { find { it.text?.toString() == text(R.string.folder_icon_appearance) } != null })
                assertEquals(FolderMode.IMMERSIVE, FolderPreferences(context).mode)
                assertEquals(false, FolderPreferences(context).cardBackground)
                assertEquals(true, FolderPreferences(context).alignBottom)
                assertEquals(5, FolderPreferences(context).columns)
                assertTrue(FolderPreferences(context).horizontalPaging)
                assertEquals(FolderIconLayout.GRID_3, FolderPreferences(context).iconLayout)
                assertEquals(FolderBackgroundShape.HEXAGON_POINT, FolderPreferences(context).backgroundShape)
                assertEquals(false, FolderPreferences(context).matchWindowColor)
                assertEquals(0xFF2255AA.toInt(), FolderPreferences(context).iconBackgroundColor)
            }
        } finally {
            val edit = stored.edit()
            stored.all.keys.filter { it.startsWith("folder_") }.forEach(edit::remove)
            saved.forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is String -> edit.putString(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
            edit.commit()
        }
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
