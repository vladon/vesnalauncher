package dev.vladon.vesna.launcher.ui

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DarkStatusIcons
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.HomeOrientation
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeSystemBarsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val appearance = AppearancePreferences(context)
    private lateinit var previous: Map<String, *>
    private val keys = setOf(
        AppearancePreferences.SHOW_NOTIFICATION_BAR,
        AppearancePreferences.TRANSPARENT_NOTIFICATION_BAR,
        AppearancePreferences.TRANSPARENT_NAVIGATION_BAR,
        AppearancePreferences.DARK_STATUS_ICONS,
        "home_orientation", "gesture_hint_shown",
        "gesture_home_button", "gesture_home_button_main_page_only",
    )

    @Before
    fun setUp() {
        previous = raw.all.filterKeys { it in keys }
        raw.edit().apply {
            keys.forEach { remove(it) }
            putBoolean("gesture_hint_shown", true)
        }.commit()
    }

    @After
    fun tearDown() {
        raw.edit().apply {
            keys.forEach { remove(it) }
            previous.forEach { (key, value) ->
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is String -> putString(key, value)
                }
            }
        }.commit()
    }

    @Test
    fun autoWallpaperColorsDistinguishLightAndDarkBackgrounds() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return
        val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            assertTrue(wallpaperColorsSupportDarkText(WallpaperColors.fromBitmap(bitmap)))
            bitmap.eraseColor(Color.BLACK)
            assertFalse(wallpaperColorsSupportDarkText(WallpaperColors.fromBitmap(bitmap)))
            assertFalse(wallpaperColorsSupportDarkText(null))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun anUnchangedInstallKeepsTheOriginalHomeWindowDefaults() {
        assertTrue(appearance.showNotificationBar)
        assertTrue(appearance.transparentNotificationBar)
        assertTrue(appearance.transparentNavigationBar)
        assertEquals(DarkStatusIcons.AUTO, appearance.darkStatusIcons)
        assertFalse(appearance.hasDarkStatusIconsChoice)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                statusBarVisible(activity, insets) &&
                    activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT &&
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars ==
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        try {
                            wallpaperColorsSupportDarkText(
                                WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM),
                            )
                        } catch (_: SecurityException) {
                            false
                        }
                    } else {
                        false
                    })
            })
            assertFalse(raw.contains(AppearancePreferences.DARK_STATUS_ICONS))
            assertFalse(raw.contains(AppearancePreferences.TRANSPARENT_NAVIGATION_BAR))
        }
    }

    @Test
    fun homeButtonToggleChangesOnlyStatusBarAndSurvivesPause() {
        WorkspacePreferences(context).apply {
            homeButtonBinding = GestureAction.TOGGLE_NOTIFICATION_BAR
            homeButtonMainPageOnly = false
        }
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                statusBarVisible(activity, insets) &&
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars())
            })
            home.onActivity { activity ->
                instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                !statusBarVisible(activity, insets) &&
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars()) && safeInsetsMatch(activity, insets)
            })
            assertFalse(appearance.showNotificationBar)
            home.moveToState(Lifecycle.State.CREATED)
            home.moveToState(Lifecycle.State.RESUMED)
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                !statusBarVisible(activity, insets) &&
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars())
            })
            home.onActivity { activity ->
                instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                statusBarVisible(activity, insets) &&
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars()) && safeInsetsMatch(activity, insets)
            })
            assertTrue(appearance.showNotificationBar)
        }
    }

    @Test
    fun homeBarsAndSafeInsetsFollowChangesAcrossDrawerPauseRecreationAndRotation() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
            instrumentation.runOnMainSync { appearance.showNotificationBar = false }
            assertTrue("Status bar should hide without hiding navigation", await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                !statusBarVisible(activity, insets) &&
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars()) && safeInsetsMatch(activity, insets)
            })

            instrumentation.runOnMainSync {
                appearance.showNotificationBar = true
                appearance.transparentNotificationBar = false
                appearance.transparentNavigationBar = false
                appearance.darkStatusIcons = DarkStatusIcons.ON
            }
            assertTrue("Opaque bars and dark status icons should reach the actual window", await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                statusBarVisible(activity, insets) &&
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    !WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightNavigationBars &&
                    safeInsetsMatch(activity, insets) && barPixelsMatch(activity, insets, Color.WHITE, Color.BLACK)
            })

            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                activity.findViewById<DrawerView>(R.id.drawer).isOpen &&
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    barPixelsMatch(activity, insets, Color.WHITE, Color.BLACK)
            })
            home.recreate()
            assertTrue("Recreation must restore the drawer and the chosen icon contrast", await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                activity.findViewById<DrawerView>(R.id.drawer).isOpen &&
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    barPixelsMatch(activity, insets, Color.WHITE, Color.BLACK)
            })
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
            home.moveToState(Lifecycle.State.CREATED)
            home.moveToState(Lifecycle.State.RESUMED)
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                statusBarVisible(activity, insets) &&
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    barPixelsMatch(activity, insets, Color.WHITE, Color.BLACK)
            })

            WorkspacePreferences(context).orientation = HomeOrientation.SYSTEM
            home.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            assertTrue("Rotation must retain bar styling and safe insets", await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    safeInsetsMatch(activity, insets) && barPixelsMatch(activity, insets, Color.WHITE, Color.BLACK)
            })
        }
    }

    @Test
    fun explicitIconChoicesStayReadableOverBothWallpaperExtremes() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
            instrumentation.runOnMainSync {
                appearance.transparentNotificationBar = true
                appearance.darkStatusIcons = DarkStatusIcons.ON
            }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                val status = insets.getInsets(WindowInsetsCompat.Type.statusBars())
                if (status.top == 0) return@await false
                val pixel = statusPixel(activity, status.top / 2, Color.BLACK)
                WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    ColorUtils.calculateContrast(Color.BLACK, pixel) >= 4.5
            })
            instrumentation.runOnMainSync { appearance.darkStatusIcons = DarkStatusIcons.OFF }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                val status = insets.getInsets(WindowInsetsCompat.Type.statusBars())
                if (status.top == 0) return@await false
                val pixel = statusPixel(activity, status.top / 2, Color.WHITE)
                !WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    ColorUtils.calculateContrast(Color.WHITE, pixel) >= 4.5
            })
            instrumentation.runOnMainSync { appearance.transparentNotificationBar = false }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                statusBarVisible(activity, insets) && top > 0 &&
                    !WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    statusPixel(activity, top / 2, Color.WHITE) == Color.BLACK
            })
            instrumentation.runOnMainSync { appearance.transparentNotificationBar = true }
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
            assertTrue(await(home) { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                top > 0 && !WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars &&
                    ColorUtils.calculateContrast(Color.WHITE, statusPixel(activity, top / 2, Color.WHITE)) >= 4.5
            })
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
            instrumentation.runOnMainSync { appearance.darkStatusIcons = DarkStatusIcons.AUTO }
            val supportsDarkText = if (Build.VERSION.SDK_INT >= 27) {
                try {
                    val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                    colors != null && if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
                    } else {
                        ColorUtils.calculateLuminance(colors.primaryColor.toArgb()) > 0.5
                    }
                } catch (_: SecurityException) {
                    false
                }
            } else {
                false
            }
            assertTrue(await(home) { activity ->
                WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars == supportsDarkText
            })
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                assertTrue("Auto icons need contrast over either wallpaper extreme on older Android", await(home) { activity ->
                    val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return@await false
                    val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                    val foreground = if (supportsDarkText) Color.BLACK else Color.WHITE
                    top > 0 && ColorUtils.calculateContrast(foreground, statusPixel(activity, top / 2, Color.BLACK)) >= 4.5 &&
                        ColorUtils.calculateContrast(foreground, statusPixel(activity, top / 2, Color.WHITE)) >= 4.5
                })
            }
            home.recreate()
            assertTrue(await(home) { activity ->
                appearance.darkStatusIcons == DarkStatusIcons.AUTO &&
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars == supportsDarkText
            })
        }
    }

    @Test
    fun cutoutsGestureAndSideNavigationInsetsKeepContentSafe() {
        instrumentation.runOnMainSync {
            appearance.transparentNotificationBar = false
            appearance.transparentNavigationBar = false
            appearance.darkStatusIcons = DarkStatusIcons.OFF
        }
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            assertTrue(await(home) { activity ->
                val root = activity.findViewById<View>(R.id.launcher_root)
                root.isLaidOut && root.width > 0 && root.height > 0 &&
                    ViewCompat.getRootWindowInsets(activity.window.decorView) != null
            })
            home.onActivity { activity ->
                val root = activity.findViewById<View>(R.id.launcher_root)
                val original = checkNotNull(ViewCompat.getRootWindowInsets(activity.window.decorView))
                try {
                    val bottomInsets = WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
                        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 20))
                        .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, 40, 0, 0))
                        .build()
                    activity.updateSystemBarInsets(bottomInsets)
                    assertTrue(safeInsetsMatch(activity, bottomInsets))
                    assertEquals(Color.BLACK, viewPixel(root, root.width / 2, 12, Color.TRANSPARENT))
                    assertEquals(Color.BLACK, viewPixel(root, root.width / 2, root.height - 11, Color.TRANSPARENT))

                    val sideInsets = WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
                        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 28, 0))
                        .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(36, 0, 0, 0))
                        .build()
                    activity.updateSystemBarInsets(sideInsets)
                    assertTrue(safeInsetsMatch(activity, sideInsets))
                    assertEquals(Color.BLACK, viewPixel(root, root.width / 2, 12, Color.TRANSPARENT))
                    assertEquals(Color.BLACK, viewPixel(root, root.width - 15, root.height / 2, Color.TRANSPARENT))
                } finally {
                    activity.updateSystemBarInsets(original)
                }
            }
        }
    }

    private fun statusBarVisible(activity: HomeActivity, insets: WindowInsetsCompat): Boolean {
        // Pre-30 LAYOUT_STABLE retains the top inset even when the system hides the bar.
        if (Build.VERSION.SDK_INT < 30 &&
            activity.window.decorView.windowSystemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN != 0
        ) return false
        return insets.isVisible(WindowInsetsCompat.Type.statusBars())
    }

    private fun safeInsetsMatch(activity: HomeActivity, insets: WindowInsetsCompat): Boolean {
        val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val workspace = activity.findViewById<View>(R.id.workspace)
        val content = activity.findViewById<View>(R.id.home_content)
        val dock = activity.findViewById<View>(R.id.home_dock_area)
        // Legacy decor dispatches the visible top to content but reports the stable top at the root.
        val top = if (Build.VERSION.SDK_INT < 30 && !statusBarVisible(activity, insets)) {
            insets.displayCutout?.safeInsetTop ?: 0
        } else safe.top
        return workspace.paddingTop == top && content.paddingLeft == safe.left &&
            content.paddingRight == safe.right && dock.paddingBottom == safe.bottom
    }

    private fun barPixelsMatch(activity: HomeActivity, insets: WindowInsetsCompat, status: Int, navigation: Int): Boolean {
        val root = activity.findViewById<View>(R.id.launcher_root)
        if (root.width == 0 || root.height == 0) return false
        val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
        val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
        if (top <= 0 || (nav.bottom == 0 && nav.left == 0 && nav.right == 0)) return false
        val navLocation = when {
            nav.bottom > 0 -> root.width / 2 to root.height - nav.bottom / 2 - 1
            nav.left > 0 -> nav.left / 2 to root.height / 2
            else -> root.width - nav.right / 2 - 1 to root.height / 2
        }
        val statusPixel = viewPixel(root, root.width / 2, top / 2, Color.TRANSPARENT)
        val navPixel = viewPixel(root, navLocation.first, navLocation.second, Color.TRANSPARENT)
        return statusPixel == status && navPixel == navigation
    }

    private fun statusPixel(activity: HomeActivity, y: Int, background: Int): Int {
        val root = activity.findViewById<View>(R.id.launcher_root)
        if (root.width == 0 || root.height == 0) return background
        return viewPixel(root, root.width / 2, y.coerceIn(0, root.height - 1), background)
    }

    private fun viewPixel(view: View, x: Int, y: Int, background: Int): Int {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(background)
            val canvas = Canvas(bitmap)
            canvas.translate(-x.toFloat(), -y.toFloat())
            view.draw(canvas)
            bitmap.getPixel(0, 0)
        } finally {
            bitmap.recycle()
        }
    }

    private fun await(home: ActivityScenario<HomeActivity>, condition: (HomeActivity) -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var matches = false
            home.onActivity { matches = condition(it) }
            if (matches) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
