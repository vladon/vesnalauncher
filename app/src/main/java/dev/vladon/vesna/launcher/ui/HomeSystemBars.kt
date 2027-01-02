package dev.vladon.vesna.launcher.ui

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DarkStatusIcons

/** Applies Home's choices to its window, never to Settings or the system. */
internal class HomeSystemBars(
    private val activity: HomeActivity,
    private val preferences: AppearancePreferences,
    root: FrameLayout,
) {
    private val window = activity.window
    private val controller = WindowCompat.getInsetsController(window, window.decorView)
    private val wallpaper = activity.getSystemService(WallpaperManager::class.java)
    private val shared = activity.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val scrim = SystemBarScrim(activity)
    private val wallpaperShade = WallpaperShadeView(activity)
    private val originalStatusContrast = Build.VERSION.SDK_INT >= 29 && window.isStatusBarContrastEnforced
    private val originalNavigationContrast = Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced
    private var active = false
    private var surfaceIsDrawer = false
    private var lightSurface = false
    private var dialogWindow: Window? = null
    private var dialogController: WindowInsetsControllerCompat? = null
    private var coveredWindow: (() -> Window)? = null
    private var dialogShowsStatus: Boolean? = null

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (active && (key == null || key == AppearancePreferences.SHOW_NOTIFICATION_BAR ||
                key == AppearancePreferences.TRANSPARENT_NOTIFICATION_BAR ||
                key == AppearancePreferences.TRANSPARENT_NAVIGATION_BAR ||
                key == AppearancePreferences.DARK_STATUS_ICONS ||
                key == AppearancePreferences.HOME_TOP_SHADOW ||
                key == AppearancePreferences.HOME_BOTTOM_SHADOW)) apply()
    }
    private val wallpaperListener = if (Build.VERSION.SDK_INT >= 27) {
        WallpaperManager.OnColorsChangedListener { _, which ->
            if (active && which and WallpaperManager.FLAG_SYSTEM != 0 &&
                preferences.darkStatusIcons == DarkStatusIcons.AUTO) apply()
        }
    } else null

    init {
        scrim.translationZ = root.findViewById<View>(R.id.drawer).elevation + activity.resources.displayMetrics.density
        root.addView(wallpaperShade, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(scrim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        shared.registerOnSharedPreferenceChangeListener(preferenceListener)
        if (Build.VERSION.SDK_INT >= 27 && wallpaperListener != null) {
            wallpaper.addOnColorsChangedListener(wallpaperListener, Handler(Looper.getMainLooper()))
        }
    }

    fun setSurface(drawer: Boolean, light: Boolean) {
        surfaceIsDrawer = drawer
        lightSurface = light
        if (active) apply()
    }

    fun followDialog(dialog: Window, source: () -> Window) {
        dialogWindow = dialog
        dialogController = WindowCompat.getInsetsController(dialog, dialog.decorView)
        coveredWindow = source
        dialogShowsStatus = null
        updateDialog()
    }

    fun unfollowDialog(dialog: Window) {
        if (dialogWindow === dialog) {
            dialogWindow = null
            dialogController = null
            coveredWindow = null
            dialogShowsStatus = null
        }
    }

    fun updateDialog() {
        val dialog = dialogWindow ?: return
        val dialogController = dialogController ?: return
        val source = coveredWindow?.invoke() ?: return
        val sourceController = if (source === window) controller
        else WindowCompat.getInsetsController(source, source.decorView)
        // The transparent dialog must preserve the system bar appearance of the window underneath.
        if (dialogController.isAppearanceLightStatusBars != sourceController.isAppearanceLightStatusBars) {
            dialogController.isAppearanceLightStatusBars = sourceController.isAppearanceLightStatusBars
        }
        if (dialogController.isAppearanceLightNavigationBars != sourceController.isAppearanceLightNavigationBars) {
            dialogController.isAppearanceLightNavigationBars = sourceController.isAppearanceLightNavigationBars
        }
        if (Build.VERSION.SDK_INT >= 29) {
            if (dialog.isStatusBarContrastEnforced != source.isStatusBarContrastEnforced) {
                dialog.isStatusBarContrastEnforced = source.isStatusBarContrastEnforced
            }
            if (dialog.isNavigationBarContrastEnforced != source.isNavigationBarContrastEnforced) {
                dialog.isNavigationBarContrastEnforced = source.isNavigationBarContrastEnforced
            }
        }
        val showStatus = preferences.showNotificationBar
        if (dialogShowsStatus != showStatus) {
            if (showStatus) dialogController.show(WindowInsetsCompat.Type.statusBars())
            else dialogController.hide(WindowInsetsCompat.Type.statusBars())
            dialogShowsStatus = showStatus
        }
    }

    fun resume() {
        active = true
        apply()
    }

    fun pause() {
        active = false
        controller.show(WindowInsetsCompat.Type.statusBars())
    }

    fun updateInsets(insets: WindowInsetsCompat) {
        scrim.updateInsets(insets)
    }

    fun destroy() {
        shared.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        if (Build.VERSION.SDK_INT >= 27 && wallpaperListener != null) {
            wallpaper.removeOnColorsChangedListener(wallpaperListener)
        }
    }

    private fun apply() {
        val transparentStatus = preferences.transparentNotificationBar
        val transparentNavigation = preferences.transparentNavigationBar
        val explicitIcons = preferences.hasDarkStatusIconsChoice
        val darkStatus = when (preferences.darkStatusIcons) {
            DarkStatusIcons.ON -> true
            DarkStatusIcons.OFF -> false
            DarkStatusIcons.AUTO -> transparentStatus &&
                if (surfaceIsDrawer) lightSurface else wallpaperSupportsDarkText()
        }
        val darkNavigation = transparentNavigation && surfaceIsDrawer && lightSurface
        wallpaperShade.setShadows(
            preferences.homeTopShadow,
            preferences.homeBottomShadow,
            if (darkStatus) Color.WHITE else Color.BLACK,
            if (darkNavigation) Color.WHITE else Color.BLACK,
        )
        val statusColor = when {
            !transparentStatus -> if (darkStatus) Color.WHITE else Color.BLACK
            explicitIcons && preferences.darkStatusIcons == DarkStatusIcons.ON -> 0xC0FFFFFF.toInt()
            explicitIcons && preferences.darkStatusIcons == DarkStatusIcons.OFF -> 0x99000000.toInt()
            // Older Android versions do not expose the wallpaper's contrast hints.
            preferences.darkStatusIcons == DarkStatusIcons.AUTO && !surfaceIsDrawer &&
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> if (darkStatus) 0xC0FFFFFF.toInt() else 0x99000000.toInt()
            else -> Color.TRANSPARENT
        }
        scrim.setColors(statusColor, if (transparentNavigation) Color.TRANSPARENT else Color.BLACK)
        if (Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = if (
                explicitIcons || preferences.hasStatusTransparencyChoice ||
                (transparentStatus && preferences.darkStatusIcons == DarkStatusIcons.AUTO)
            ) false else originalStatusContrast
            window.isNavigationBarContrastEnforced = if (preferences.hasNavigationTransparencyChoice) false else originalNavigationContrast
        }
        controller.isAppearanceLightStatusBars = darkStatus
        controller.isAppearanceLightNavigationBars = darkNavigation
        if (preferences.showNotificationBar) controller.show(WindowInsetsCompat.Type.statusBars())
        else controller.hide(WindowInsetsCompat.Type.statusBars())
        updateDialog()
    }

    private fun wallpaperSupportsDarkText(): Boolean {
        if (Build.VERSION.SDK_INT < 27) return false
        val colors = try {
            wallpaper.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (_: SecurityException) {
            null
        }
        return wallpaperColorsSupportDarkText(colors)
    }
}

@RequiresApi(Build.VERSION_CODES.O_MR1)
internal fun wallpaperColorsSupportDarkText(colors: WallpaperColors?): Boolean {
    if (colors == null) return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
    } else {
        ColorUtils.calculateLuminance(colors.primaryColor.toArgb()) > 0.5
    }
}

/** Draws behind system icons even where Android enforces edge-to-edge. */
private class SystemBarScrim(context: Context) : View(context) {
    private val paint = Paint()
    private var statusInsets = Insets.NONE
    private var navigationInsets = Insets.NONE
    private var statusColor = Color.TRANSPARENT
    private var navigationColor = Color.TRANSPARENT

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    fun updateInsets(insets: WindowInsetsCompat) {
        statusInsets = insets.getInsets(WindowInsetsCompat.Type.statusBars())
        navigationInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
        invalidate()
    }

    fun setColors(status: Int, navigation: Int) {
        if (statusColor == status && navigationColor == navigation) return
        statusColor = status
        navigationColor = navigation
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color = navigationColor
        if (Color.alpha(navigationColor) != 0) {
            if (navigationInsets.left > 0) canvas.drawRect(0f, 0f, navigationInsets.left.toFloat(), height.toFloat(), paint)
            if (navigationInsets.right > 0) canvas.drawRect((width - navigationInsets.right).toFloat(), 0f, width.toFloat(), height.toFloat(), paint)
            if (navigationInsets.bottom > 0) canvas.drawRect(0f, (height - navigationInsets.bottom).toFloat(), width.toFloat(), height.toFloat(), paint)
            if (navigationInsets.top > 0) canvas.drawRect(0f, 0f, width.toFloat(), navigationInsets.top.toFloat(), paint)
        }
        paint.color = statusColor
        if (Color.alpha(statusColor) != 0 && statusInsets.top > 0) {
            canvas.drawRect(0f, 0f, width.toFloat(), statusInsets.top.toFloat(), paint)
        }
    }
}
