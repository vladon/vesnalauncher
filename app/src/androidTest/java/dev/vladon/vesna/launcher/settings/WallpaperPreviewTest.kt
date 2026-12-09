package dev.vladon.vesna.launcher.settings

import android.app.Activity
import android.app.Application
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class WallpaperPreviewTest {
    @Test
    fun touchDisablePrecedesShowingWallpaperAndRestoresEveryPriorValue() {
        for (initialShow in listOf(false, true)) for (initialTouches in listOf(false, true)) {
            val initial = WallpaperPreviewWindowState(PixelFormat.OPAQUE, initialShow, initialTouches)
            val window = FakeWindow(initial)
            val session = WallpaperPreviewSession(window)
            assertEquals(initial.copy(wallpaperTouches = false) to false, window.events[0])
            assertEquals(initial.copy(wallpaperTouches = false) to true, window.events[1])
            assertEquals(WallpaperPreviewWindowState(PixelFormat.TRANSLUCENT, true, false) to true, window.events[2])
            session.close()
            assertEquals(WallpaperPreviewWindowState(PixelFormat.TRANSLUCENT, true, false) to false, window.events[3])
            assertEquals(initial, window.state)
            val second = WallpaperPreviewSession(window)
            session.close()
            assertTrue(window.transparent)
            assertEquals(WallpaperPreviewWindowState(PixelFormat.TRANSLUCENT, true, false), window.state)
            second.close()
            assertEquals(initial, window.state)
        }
    }

    @Test
    fun onlyDocumentedNoTouchPlatformsAreEligible() {
        for (sdk in 26..33) assertFalse(supportsFolderWallpaperPreview(sdk, true, true))
        assertFalse(supportsFolderWallpaperPreview(34, false, true))
        assertFalse(supportsFolderWallpaperPreview(34, true, false))
        assertTrue(supportsFolderWallpaperPreview(34, true, true))
        assertTrue(supportsFolderWallpaperPreview(37, true, true))
        assertTrue(needsFolderWallpaperPreview(false, FolderMode.WINDOW, false))
        assertTrue(needsFolderWallpaperPreview(false, FolderMode.IMMERSIVE, true))
        assertTrue(needsFolderWallpaperPreview(true, FolderMode.IMMERSIVE, false))
        assertFalse(needsFolderWallpaperPreview(false, FolderMode.IMMERSIVE, false))
    }

    @Test
    fun maskLeavesOnlyMeasuredPreviewTransparent() {
        val bounds = Rect(12f, 18f, 18f, 22f)
        val opening = wallpaperPreviewOpening(bounds, Offset(10f, 15f), true)
        assertEquals(Rect(2f, 3f, 8f, 7f), opening)
        assertNull(wallpaperPreviewOpening(bounds, Offset.Zero, false))
        assertNull(wallpaperPreviewOpening(null, Offset.Zero, true))
        fun render(rect: Rect?): androidx.compose.ui.graphics.PixelMap {
            val image = ImageBitmap(12, 10)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(12f, 10f)) {
                drawWallpaperPreviewMask(Color.Red, rect)
            }
            return image.toPixelMap()
        }
        val pixels = render(opening)
        assertEquals(Color.Red, pixels[0, 0])
        assertEquals(Color.Transparent, pixels[2, 3])
        assertEquals(Color.Transparent, pixels[7, 6])
        assertEquals(Color.Red, pixels[8, 6])
        assertEquals(Color.Red, pixels[7, 7])
        assertEquals(Color.Red, render(null)[3, 4])
        assertEquals(Color.Red, render(Rect(2f, 3f, 2f, 7f))[2, 3])
        val clipped = render(Rect(-3f, -5f, 2f, 3f))
        assertEquals(Color.Transparent, clipped[0, 0])
        assertEquals(Color.Red, clipped[2, 0])
        assertEquals(Color.Red, clipped[0, 3])
        val rotated = render(wallpaperPreviewOpening(Rect(21f, 10f, 25f, 12f), Offset(20f, 9f), true))
        assertEquals(Color.Transparent, rotated[1, 1])
        assertEquals(Color.Red, rotated[8, 6])
    }

    @Test
    fun folderRoutesAndRecreationRestoreWindowAndKeepPreviewDecorative() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val oldMode = prefs.all["folder_mode"] as? String
        val oldShowName = prefs.all["folder_show_name"] as? Boolean
        prefs.edit().putString("folder_mode", FolderMode.WINDOW.name).putBoolean("folder_show_name", true).commit()
        try {
            ActivityScenario.launch<SettingsActivity>(Intent(context, SettingsActivity::class.java)).use { scenario ->
                instrumentation.waitForIdleSync()
                lateinit var before: WindowState
                var available = false
                scenario.onActivity { activity ->
                    activity.theme.applyStyle(R.style.ThemeOverlay_Vesna_Palette_Ocean, true)
                    activity.window.setBackgroundDrawable(ColorDrawable(0xAD445566.toInt()))
                    before = snapshot(activity)
                    available = supportsFolderWallpaperPreview(
                        Build.VERSION.SDK_INT,
                        if (Build.VERSION.SDK_INT >= 34) WallpaperManager.getInstance(activity).isWallpaperSupported else false,
                        before.background is ColorDrawable,
                    )
                }
                clickByScrolling(context.getString(R.string.settings_directory_folders))
                assertTrue("Folder window was not configured", until {
                    var matches = false
                    scenario.onActivity { matches = isFolderWindow(it.window, before, available) }
                    matches
                })
                val automation = instrumentation.uiAutomation
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) = automation.rootInActiveWindow?.findVisible(predicate)
                assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_directory_folders) } != null })
                assertNull("Decorative preview must not expose a separate folder title", find {
                    it.text?.toString() == context.getString(R.string.folder_default_title) ||
                        it.contentDescription?.toString() == context.getString(R.string.folder_default_title)
                })
                assertTrue(find { it.text?.toString() == context.getString(R.string.folder_icon_size) } != null)
                if (!available) {
                    assertTrue("Unavailable status should be announced on the existing heading", until {
                        find { it.contentDescription?.toString() == context.getString(R.string.settings_directory_folders) + ". " + context.getString(R.string.folder_wallpaper_preview_unavailable) } != null
                    })
                }
                clickByScrolling(context.getString(R.string.folder_colors))
                assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_style_surface) } != null })
                assertTrue("Colors route did not restore the window", until {
                    var restored = false
                    scenario.onActivity { restored = sameState(before, snapshot(it)) }
                    restored
                })
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                assertTrue(until { find { it.text?.toString() == context.getString(R.string.folder_icon_size) } != null })
                assertTrue("Returning to folders did not configure the window", until {
                    var matches = false
                    scenario.onActivity { matches = isFolderWindow(it.window, before, available) }
                    matches
                })
                clickByScrolling(context.getString(R.string.folder_icon_appearance))
                assertTrue(until { find { it.text?.toString() == context.getString(R.string.folder_icon_layout) } != null })
                scenario.onActivity { activity ->
                    val images = activity.window.decorView.previewImages()
                    assertTrue("Expected preview images", images.isNotEmpty())
                    images.forEach { image ->
                        assertFalse("Preview image must not be focusable", image.isFocusable)
                        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, image.importantForAccessibility)
                    }
                }
                assertNull(find { it.text?.toString() == context.getString(R.string.folder_default_title) })
                scenario.onActivity { instrumentation.callActivityOnNewIntent(it, Intent(context, SettingsActivity::class.java)) }
                assertTrue("Leaving folders did not restore the window", until {
                    var restored = false
                    scenario.onActivity { restored = sameState(before, snapshot(it)) }
                    restored
                })
                // ActivityScenario matches lifecycle callbacks to the original launch intent.
                // Directory navigation retains it while exercising recreation.
                clickByScrolling(context.getString(R.string.settings_directory_folders))
                assertTrue(until {
                    var matches = false
                    scenario.onActivity { matches = isFolderWindow(it.window, before, available) }
                    matches
                })
                clickByScrolling(context.getString(R.string.folder_icon_appearance))
                assertTrue(until { find { it.text?.toString() == context.getString(R.string.folder_icon_layout) } != null })
                val destroyed = scenario.recreateAndCaptureOnDestroy { snapshot(it) }
                assertTrue("Old activity window was not restored on recreation: before=$before, destroyed=$destroyed",
                    sameWindowState(before, destroyed))
                assertTrue("Recreated folder window was not configured", until {
                    var matches = false
                    scenario.onActivity { activity ->
                        val flag = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0
                        val recreatedAvailable = supportsFolderWallpaperPreview(
                            Build.VERSION.SDK_INT,
                            if (Build.VERSION.SDK_INT >= 34) WallpaperManager.getInstance(activity).isWallpaperSupported else false,
                            activity.wallpaperPreviewBackground != null,
                        )
                        matches = if (recreatedAvailable) flag && !wallpaperTouches(activity.window) else !flag
                    }
                    matches
                })
                assertTrue("Recreation did not retain the icon-appearance subpage", until {
                    find { it.text?.toString() == context.getString(R.string.folder_icon_layout) } != null
                })
                lateinit var recreatedTheme: android.content.res.Resources.Theme
                var recreatedSurface = 0
                scenario.onActivity { activity ->
                    recreatedTheme = activity.theme
                    recreatedSurface = themeSurface(activity)
                    instrumentation.callActivityOnNewIntent(activity, Intent(context, SettingsActivity::class.java))
                }
                assertTrue("Recreated route did not dispose", until {
                    var restored = false
                    scenario.onActivity { activity ->
                        restored = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER == 0 &&
                            activity.window.decorView.background?.alpha == 255 && activity.theme === recreatedTheme &&
                            themeSurface(activity) == recreatedSurface
                    }
                    restored
                })
            }
        } finally {
            val edit = prefs.edit()
            if (oldMode == null) edit.remove("folder_mode") else edit.putString("folder_mode", oldMode)
            if (oldShowName == null) edit.remove("folder_show_name") else edit.putBoolean("folder_show_name", oldShowName)
            edit.commit()
        }
    }

    @Test
    fun wrappedBackgroundUsesLabelledFallbackWithoutChangingWindow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        ActivityScenario.launch<SettingsActivity>(Intent(context, SettingsActivity::class.java)).use { scenario ->
            instrumentation.waitForIdleSync()
            lateinit var before: WindowState
            scenario.onActivity { activity ->
                activity.window.setBackgroundDrawable(InsetDrawable(ColorDrawable(0xFF445566.toInt()), 2))
                before = snapshot(activity)
                assertFalse("Wrapped background must not be a ColorDrawable", before.background is ColorDrawable)
                instrumentation.callActivityOnNewIntent(activity, folderIntent(context))
            }
            val unavailableDescription = context.getString(R.string.settings_directory_folders) + ". " +
                context.getString(R.string.folder_wallpaper_preview_unavailable)
            assertTrue("Wrapped background should show the labelled fallback without changing the window", until {
                val heading = instrumentation.uiAutomation.rootInActiveWindow?.findVisible {
                    it.contentDescription?.toString() == unavailableDescription
                }
                var unchanged = false
                scenario.onActivity { unchanged = sameState(before, snapshot(it)) }
                heading != null && unchanged
            })
            scenario.onActivity { instrumentation.callActivityOnNewIntent(it, Intent(context, SettingsActivity::class.java)) }
            assertTrue("Returning to root should preserve the original window state", until {
                var unchanged = false
                scenario.onActivity { unchanged = sameState(before, snapshot(it)) }
                unchanged
            })
        }
    }

    @Test
    fun settingsThemeProvidesOpaquePlainBackgroundInLightAndDark() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (nightMode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val configuration = Configuration(context.resources.configuration)
            configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
            val configured = context.createConfigurationContext(configuration)
            val themed = ContextThemeWrapper(configured, R.style.Theme_Vesna_Settings)
            val attributes = themed.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
            val background = try {
                attributes.getDrawable(0)
            } finally {
                attributes.recycle()
            }
            assertTrue(background is ColorDrawable)
            background as ColorDrawable
            assertEquals(255, background.alpha)
            assertEquals(configured.getColor(R.color.vesna_surface), background.color)
        }
    }

    @Test
    fun defaultSettingsPreviewsUseAndRestoreTheProductionWindow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        assumeTrue(WallpaperManager.getInstance(context).isWallpaperSupported)
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val oldMode = prefs.all["folder_mode"] as? String
        prefs.edit().putString("folder_mode", FolderMode.WINDOW.name).commit()
        try {
            ActivityScenario.launch<SettingsActivity>(Intent(context, SettingsActivity::class.java)).use { scenario ->
                instrumentation.waitForIdleSync()
                lateinit var before: WindowState
                scenario.onActivity { activity ->
                    before = snapshot(activity)
                    assertTrue("Initial background must exist", before.background != null)
                }
                val unavailable = context.getString(R.string.folder_wallpaper_preview_unavailable)
                for (route in listOf(R.string.settings_directory_folders, R.string.settings_tab_search)) {
                    clickByScrolling(context.getString(route))
                    assertTrue("Preview window was not configured", until {
                        var matches = false
                        scenario.onActivity { matches = isFolderWindow(it.window, before, true) }
                        matches
                    })
                    val root = instrumentation.uiAutomation.rootInActiveWindow
                    assertTrue("Expected a visible accessibility tree", root != null)
                    assertNull(root?.findVisible {
                        it.text?.toString() == unavailable ||
                            it.contentDescription?.toString()?.contains(unavailable) == true
                    })
                    scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                    assertTrue("Root window was not restored", until {
                        var restored = false
                        scenario.onActivity { restored = sameState(before, snapshot(it)) }
                        restored
                    })
                }
            }
        } finally {
            val edit = prefs.edit()
            if (oldMode == null) edit.remove("folder_mode") else edit.putString("folder_mode", oldMode)
            edit.commit()
        }
    }

    @Test
    fun coldDeepLinksUseCompositorOnTheirFirstDraw() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        assumeTrue(WallpaperManager.getInstance(context).isWallpaperSupported)
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val oldMode = prefs.all["folder_mode"] as? String
        prefs.edit().putString("folder_mode", FolderMode.WINDOW.name).commit()
        try {
            val application = context.applicationContext as Application
            val unavailable = context.getString(R.string.folder_wallpaper_preview_unavailable)
            for ((path, control) in listOf(
                "folders" to R.string.folder_icon_size,
                "search" to R.string.search_settings_mode,
            )) {
                val uri = Uri.parse("vesna://settings/$path")
                val firstDraw = AtomicReference<WindowState>()
                val callbacks = object : Application.ActivityLifecycleCallbacks {
                    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                    override fun onActivityStarted(activity: Activity) {}
                    override fun onActivityResumed(activity: Activity) {}
                    override fun onActivityPaused(activity: Activity) {}
                    override fun onActivityStopped(activity: Activity) {}
                    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                    override fun onActivityDestroyed(activity: Activity) {}
                    override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
                        if (activity is SettingsActivity && activity.intent?.action == Intent.ACTION_VIEW &&
                            activity.intent?.data == uri
                        ) {
                            activity.window.decorView.viewTreeObserver.addOnDrawListener {
                                if (firstDraw.get() == null) firstDraw.compareAndSet(null, snapshot(activity))
                            }
                        }
                    }
                }
                application.registerActivityLifecycleCallbacks(callbacks)
                try {
                    val intent = Intent(Intent.ACTION_VIEW, uri).setClass(context, SettingsActivity::class.java)
                    ActivityScenario.launch<SettingsActivity>(intent).use {
                        assertTrue("No first draw captured for $path: ${firstDraw.get()}", until { firstDraw.get() != null })
                        val state = requireNotNull(firstDraw.get())
                        assertTrue("First draw lacks wallpaper flag for $path: $state",
                            state.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0)
                        assertEquals("First draw format for $path: $state", PixelFormat.TRANSLUCENT, state.format)
                        assertEquals("First draw background alpha for $path: $state", 0, state.alpha)
                        assertEquals("First draw wallpaper touches for $path: $state", false, state.touches)
                        assertTrue("Control not visible for $path", until {
                            instrumentation.uiAutomation.rootInActiveWindow?.findVisible {
                                if (path == "search") {
                                    it.contentDescription?.toString() == context.getString(control) &&
                                        it.className?.toString() == "android.widget.Button" && it.isClickable
                                } else {
                                    it.text?.toString() == context.getString(control)
                                }
                            } != null
                        })
                        val root = instrumentation.uiAutomation.rootInActiveWindow
                        assertTrue("Expected a visible accessibility tree for $path", root != null)
                        assertNull("Unavailable preview exposed for $path", root?.findVisible {
                            it.text?.toString()?.contains(unavailable) == true ||
                                it.contentDescription?.toString()?.contains(unavailable) == true
                        })
                    }
                } finally {
                    application.unregisterActivityLifecycleCallbacks(callbacks)
                }
            }
        } finally {
            val edit = prefs.edit()
            if (oldMode == null) edit.remove("folder_mode") else edit.putString("folder_mode", oldMode)
            edit.commit()
        }
    }

    @Test
    fun ownedInsetBackgroundRestoresTheSameDrawableAndAlpha() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        assumeTrue(WallpaperManager.getInstance(context).isWallpaperSupported)
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val oldMode = prefs.all["folder_mode"] as? String
        prefs.edit().putString("folder_mode", FolderMode.WINDOW.name).commit()
        try {
            ActivityScenario.launch<SettingsActivity>(Intent(context, SettingsActivity::class.java)).use { scenario ->
                instrumentation.waitForIdleSync()
                lateinit var owned: Drawable
                lateinit var before: WindowState
                lateinit var beforeBackground: BackgroundState
                scenario.onActivity { activity ->
                    owned = requireNotNull(activity.wallpaperPreviewBackground)
                    assertEquals(255, owned.alpha)
                    activity.window.setBackgroundDrawable(InsetDrawable(owned, 2))
                    before = snapshot(activity)
                    beforeBackground = requireNotNull(backgroundState(before.background))
                }
                clickByScrolling(context.getString(R.string.settings_directory_folders))
                assertTrue("Owned inset preview was not configured", until {
                    var matches = false
                    scenario.onActivity { activity ->
                        matches = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0 &&
                            !wallpaperTouches(activity.window) &&
                            activity.window.decorView.background === before.background &&
                            activity.window.decorView.background?.alpha == 0
                    }
                    matches
                })
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                assertTrue("Owned inset background was not restored", until {
                    var restored = false
                    scenario.onActivity { activity ->
                        restored = sameState(before, snapshot(activity)) && owned.alpha == 255 &&
                            beforeBackground.sameBackground(backgroundState(activity.window.decorView.background))
                    }
                    restored
                })
                clickByScrolling(context.getString(R.string.settings_directory_folders))
                assertTrue("Owned inset preview was not configured again", until {
                    var matches = false
                    scenario.onActivity { activity ->
                        matches = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0 &&
                            !wallpaperTouches(activity.window) && activity.window.decorView.background?.alpha == 0
                    }
                    matches
                })
                lateinit var oldActivity: SettingsActivity
                scenario.onActivity { oldActivity = it }
                val baseline = AtomicReference<RecreatedWindowBaseline>()
                val application = oldActivity.application
                var observer: ViewTreeObserver? = null
                var listener: ViewTreeObserver.OnPreDrawListener? = null
                val callbacks = object : Application.ActivityLifecycleCallbacks {
                    private fun observe(activity: SettingsActivity, decor: View) {
                        val treeObserver = decor.viewTreeObserver
                        val preDraw = object : ViewTreeObserver.OnPreDrawListener {
                            override fun onPreDraw(): Boolean {
                                val ownedBackground = activity.wallpaperPreviewBackground
                                baseline.compareAndSet(null, RecreatedWindowBaseline(
                                    activity.window, snapshot(activity), backgroundState(activity.window.decorView.background),
                                    ownedBackground, ownedBackground?.alpha,
                                ))
                                if (treeObserver.isAlive) treeObserver.removeOnPreDrawListener(this)
                                return true
                            }
                        }
                        observer = treeObserver
                        listener = preDraw
                        treeObserver.addOnPreDrawListener(preDraw)
                    }

                    override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                        if (activity is SettingsActivity && activity !== oldActivity) {
                            activity.window.peekDecorView()?.let { observe(activity, it) }
                        }
                    }
                    override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
                        if (activity is SettingsActivity && activity !== oldActivity && listener == null) {
                            observe(activity, activity.window.decorView)
                        }
                    }
                    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                    override fun onActivityStarted(activity: Activity) {}
                    override fun onActivityResumed(activity: Activity) {}
                    override fun onActivityPaused(activity: Activity) {}
                    override fun onActivityStopped(activity: Activity) {}
                    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                    override fun onActivityDestroyed(activity: Activity) {}
                }
                application.registerActivityLifecycleCallbacks(callbacks)
                try {
                    val (destroyed, oldAlpha, destroyedBackground) = scenario.recreateAndCaptureOnDestroy {
                        Triple(snapshot(it), owned.alpha, backgroundState(it.window.decorView.background))
                    }
                    assertTrue("Old owned inset window was not restored on recreation: before=$before, destroyed=$destroyed, oldAlpha=$oldAlpha, expectedBackground=$beforeBackground, actualBackground=$destroyedBackground",
                        sameWindowState(before, destroyed) && oldAlpha == 255 &&
                            beforeBackground.sameBackground(destroyedBackground))
                    assertTrue("New window baseline was not captured", until { baseline.get() != null })
                } finally {
                    application.unregisterActivityLifecycleCallbacks(callbacks)
                    instrumentation.runOnMainSync {
                        val currentObserver = observer
                        val currentListener = listener
                        if (currentObserver != null && currentObserver.isAlive && currentListener != null) {
                            currentObserver.removeOnPreDrawListener(currentListener)
                        }
                    }
                }
                val newBaseline = requireNotNull(baseline.get())
                lateinit var recreatedWindow: Window
                lateinit var recreatedBackground: Drawable
                lateinit var recreatedOwned: Drawable
                assertTrue("Recreated owned preview was not configured", until {
                    var matches = false
                    scenario.onActivity { activity ->
                        val window = activity.window
                        val background = window.decorView.background
                        val ownedBackground = activity.wallpaperPreviewBackground
                        matches = window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0 &&
                            !wallpaperTouches(window) && background != null && background.alpha == 0 &&
                            ownedBackground != null && ownedBackground.alpha == 0
                        if (matches) {
                            recreatedWindow = window
                            recreatedBackground = requireNotNull(background)
                            recreatedOwned = requireNotNull(ownedBackground)
                        }
                    }
                    matches
                })
                assertTrue(recreatedWindow === newBaseline.window)
                assertTrue(recreatedBackground === newBaseline.background?.drawable)
                assertTrue(recreatedOwned === newBaseline.owned)
                assertEquals(255, newBaseline.background?.alpha)
                assertEquals(255, newBaseline.ownedAlpha)
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                var actualState: WindowState? = null
                var actualBackground: BackgroundState? = null
                var actualOwned: Drawable? = null
                var actualOwnedAlpha: Int? = null
                val restored = until {
                    var matches = false
                    scenario.onActivity { activity ->
                        val state = snapshot(activity)
                        val background = backgroundState(activity.window.decorView.background)
                        val currentOwned = activity.wallpaperPreviewBackground
                        actualState = state
                        actualBackground = background
                        actualOwned = currentOwned
                        actualOwnedAlpha = currentOwned?.alpha
                        matches = sameWindowState(newBaseline.state, state) &&
                            newBaseline.background.sameBackground(background) &&
                            currentOwned === newBaseline.owned && currentOwned?.alpha == newBaseline.ownedAlpha
                    }
                    matches
                }
                assertTrue("Recreated owned background was not restored: expectedState=${newBaseline.state}, actualState=$actualState, expectedBackground=${newBaseline.background}, actualBackground=$actualBackground, expectedOwned=${newBaseline.owned}, actualOwned=$actualOwned, expectedOwnedAlpha=${newBaseline.ownedAlpha}, actualOwnedAlpha=$actualOwnedAlpha", restored)
            }
        } finally {
            val edit = prefs.edit()
            if (oldMode == null) edit.remove("folder_mode") else edit.putString("folder_mode", oldMode)
            edit.commit()
        }
    }

    private data class RecreatedWindowBaseline(
        val window: Window,
        val state: WindowState,
        val background: BackgroundState?,
        val owned: Drawable?,
        val ownedAlpha: Int?,
    )

    private data class BackgroundState(
        val drawable: Drawable,
        val alpha: Int,
        val color: Int?,
        val opticalInsets: android.graphics.Rect?,
        val child: BackgroundState?,
    )

    private fun backgroundState(drawable: Drawable?): BackgroundState? {
        drawable ?: return null
        val insets = if (drawable is InsetDrawable && Build.VERSION.SDK_INT >= 29) {
            val optical = drawable.opticalInsets
            android.graphics.Rect(optical.left, optical.top, optical.right, optical.bottom)
        } else null
        return BackgroundState(
            drawable,
            drawable.alpha,
            (drawable as? ColorDrawable)?.color,
            insets,
            if (drawable is InsetDrawable) backgroundState(drawable.drawable) else null,
        )
    }

    private fun BackgroundState?.sameBackground(other: BackgroundState?): Boolean {
        if (this == null || other == null) return this == null && other == null
        return drawable === other.drawable && alpha == other.alpha && color == other.color &&
            opticalInsets == other.opticalInsets && child.sameBackground(other.child)
    }

    private class FakeWindow(var state: WallpaperPreviewWindowState) : WallpaperPreviewWindow {
        val events = mutableListOf<Pair<WallpaperPreviewWindowState, Boolean>>()
        var transparent = false
        override fun snapshot() = state
        override fun setTransparentBackground(enabled: Boolean) {
            transparent = enabled
            events += state to transparent
        }
        override fun setAttributes(format: Int, showWallpaper: Boolean, wallpaperTouches: Boolean) {
            state = state.copy(format = format, showWallpaper = showWallpaper, wallpaperTouches = wallpaperTouches)
            events += state to transparent
        }
    }

    private data class WindowState(
        val background: Drawable?, val alpha: Int?, val format: Int, val flags: Int, val touches: Boolean?,
        val statusBar: Int, val navigationBar: Int, val systemUi: Int,
        val theme: android.content.res.Resources.Theme, val themeSurface: Int,
    )

    private fun snapshot(activity: SettingsActivity): WindowState {
        val window = activity.window
        val background = window.decorView.background
        return WindowState(background, background?.alpha, window.attributes.format, window.attributes.flags,
            if (Build.VERSION.SDK_INT >= 34) wallpaperTouches(window) else null,
            window.statusBarColor, window.navigationBarColor, window.decorView.systemUiVisibility,
            activity.theme, themeSurface(activity))
    }

    private fun themeSurface(activity: SettingsActivity): Int {
        val value = TypedValue()
        activity.theme.resolveAttribute(R.attr.vesna_surface, value, true)
        return value.data
    }

    private fun wallpaperTouches(window: Window): Boolean =
        if (Build.VERSION.SDK_INT >= 34) window.attributes.areWallpaperTouchEventsEnabled() else false

    private fun sameWindowState(expected: WindowState, window: Window): Boolean =
        window.decorView.background === expected.background && window.decorView.background?.alpha == expected.alpha &&
            window.attributes.format == expected.format && window.attributes.flags == expected.flags &&
            (Build.VERSION.SDK_INT < 34 || wallpaperTouches(window) == expected.touches)

    private fun sameWindowState(expected: WindowState, actual: WindowState): Boolean =
        expected.background === actual.background && expected.alpha == actual.alpha &&
            expected.format == actual.format && expected.flags == actual.flags && expected.touches == actual.touches

    private fun sameState(expected: WindowState, actual: WindowState): Boolean =
        expected.background === actual.background && expected.alpha == actual.alpha && expected.format == actual.format &&
            expected.flags == actual.flags && expected.touches == actual.touches && expected.statusBar == actual.statusBar &&
            expected.navigationBar == actual.navigationBar && expected.systemUi == actual.systemUi &&
            expected.theme === actual.theme && expected.themeSurface == actual.themeSurface

    private fun isFolderWindow(window: Window, before: WindowState, available: Boolean): Boolean {
        val attrs = window.attributes
        val flag = WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
        return if (available) {
            window.decorView.background?.alpha == 0 &&
                attrs.format == PixelFormat.TRANSLUCENT && attrs.flags == (before.flags or flag) && !wallpaperTouches(window)
        } else {
            sameWindowState(before, window)
        }
    }

    private fun folderIntent(context: Context) = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/folders"))
        .setClass(context, SettingsActivity::class.java)

    private fun clickByScrolling(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        repeat(30) {
            val root = automation.rootInActiveWindow
            val node = root?.findVisible { candidate ->
                (candidate.text?.toString() == label || candidate.contentDescription?.toString() == label) &&
                    generateSequence(candidate) { it.parent }.none { it.isEditable } &&
                    generateSequence(candidate) { it.parent }.any { it.isClickable }
            }
            val action = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
            if (action != null && action.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            root?.findVisible { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            SystemClock.sleep(100)
        }
        throw AssertionError("Missing action: $label")
    }

    private fun View.previewImages(): List<ImageView> {
        val images = mutableListOf<ImageView>()
        if (this is ImageView) images.add(this)
        if (this is ViewGroup) {
            for (index in 0 until childCount) images.addAll(getChildAt(index).previewImages())
        }
        return images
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

internal fun <T : Any> ActivityScenario<SettingsActivity>.recreateAndCaptureOnDestroy(
    capture: (SettingsActivity) -> T,
): T {
    lateinit var oldActivity: SettingsActivity
    onActivity { oldActivity = it }
    val application = oldActivity.application
    var captured: T? = null
    val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {
            if (activity === oldActivity) captured = capture(oldActivity)
        }
    }
    application.registerActivityLifecycleCallbacks(callbacks)
    try {
        recreate()
    } finally {
        application.unregisterActivityLifecycleCallbacks(callbacks)
    }
    return checkNotNull(captured) { "Old SettingsActivity was not captured during destruction" }
}
