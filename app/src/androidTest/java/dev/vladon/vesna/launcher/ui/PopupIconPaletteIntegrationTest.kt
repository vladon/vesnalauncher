package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class PopupIconPaletteIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    @Test
    fun displayedArtworkControlsPopupAndInvalidatedSourcesCloseIt() {
        val file = "popup-artwork-${UUID.randomUUID()}"
        val label = "Popup palette fixture"
        val dismissed = AtomicInteger()
        var previousTouchMode: Boolean? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var tile: AppIconView
                lateinit var alternate: AppIconView
                lateinit var preferences: SurfaceStylePreferences
                lateinit var key: AppKey
                lateinit var themedContext: Context
                var popup: VesnaPopupMenu? = null
                scenario.onActivity { activity ->
                    themedContext = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
                    }
                    AppearancePreferences(themedContext).apply {
                        palette = LauncherPalette.SYSTEM
                        themeMode = ThemeMode.LIGHT
                    }
                    preferences = SurfaceStylePreferences(themedContext)
                    preferences.set(StyleSurface.POPUP, StyleColorRole.SURFACE, Color.MAGENTA)
                    preferences.setPopupIconPaletteIndex(3)
                    val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
                    key = AppKey(activity.packageName, activity.javaClass.name, serial)
                    tile = AppIconView(themedContext)
                    tile.bind(LauncherApp(key, "Fixture", ColorDrawable(Color.RED)))
                    alternate = AppIconView(themedContext)
                    alternate.bind(LauncherApp(key, "Fixture", ColorDrawable(Color.BLUE)))
                    val host = FrameLayout(activity)
                    host.addView(tile, FrameLayout.LayoutParams(dp(100), dp(100), Gravity.LEFT or Gravity.CENTER_VERTICAL))
                    host.addView(alternate, FrameLayout.LayoutParams(dp(100), dp(100), Gravity.RIGHT or Gravity.CENTER_VERTICAL))
                    (activity.window.decorView as ViewGroup).addView(host, ViewGroup.LayoutParams(-1, -1))
                }
                assumeTrue(popupArtworkAvailable(themedContext, key))
                val defaultSurface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) themedContext.getColor(android.R.color.system_neutral1_10) else themedContext.palettePopupSurface()
                assertTrue(until { tile.isShown && tile.width > 0 })
                enterPopupTouchMode(scenario) { previousTouchMode = it }

                fun open(appMenu: Boolean, iconPalette: Boolean = appMenu, anchor: AppIconView = tile) {
                    scenario.onActivity {
                        popup?.dismiss()
                        popup = VesnaPopupMenu(anchor, appMenu = appMenu, iconPalette = iconPalette).also { menu ->
                            menu.add(label) {}
                            menu.show { dismissed.incrementAndGet() }
                        }
                    }
                    assertTrue("Popup row did not appear", until { findText(label) != null })
                }
                fun pixel(): Int? {
                    val node = findText(label) ?: return null
                    val rect = Rect().also(node::getBoundsInScreen)
                    val shot = automation.takeScreenshot() ?: return null
                    return try {
                        shot.getPixel((rect.right - dp(8)).coerceIn(0, shot.width - 1), rect.centerY().coerceIn(0, shot.height - 1))
                    } finally {
                        shot.recycle()
                    }
                }
                fun close() {
                    val before = dismissed.get()
                    scenario.onActivity { popup?.dismiss() }
                    assertTrue(until { dismissed.get() > before })
                }

                open(appMenu = true)
                val red = IconPopupPalette.colorFromSeed(Color.RED, 3)
                assertTrue(until { pixel() == red })
                close()

                // Same app identity, different displayed artwork (e.g. a second pin override).
                open(appMenu = true, anchor = alternate)
                val blue = IconPopupPalette.colorFromSeed(Color.BLUE, 3)
                assertTrue(until { pixel() == blue })
                assertNotEquals(red, blue)
                close()

                // Folder members use the non-app layout but still derive from their own icon.
                open(appMenu = false, iconPalette = true, anchor = alternate)
                assertTrue(until { pixel() == blue })
                close()

                // Other menus must not inherit either the saved literal or this app's palette.
                open(appMenu = false, iconPalette = false, anchor = alternate)
                assertTrue(until { pixel() == defaultSurface })
                close()

                scenario.onActivity {
                    popup = VesnaPopupMenu(
                        tile,
                        appMenu = false,
                        iconPalette = true,
                        paletteTarget = LauncherApp(key.copy(shortcutId = "fixture"), "Shortcut", ColorDrawable(Color.GREEN))
                    ).also { menu ->
                        menu.add(label) {}
                        menu.show { dismissed.incrementAndGet() }
                    }
                }
                assertTrue("Popup row did not appear", until { findText(label) != null })
                assertTrue(until { pixel() == IconPopupPalette.colorFromSeed(Color.GREEN, 3) })
                close()

                scenario.onActivity { alternate.bind(LauncherApp(key, "Fixture", null)) }
                open(appMenu = true, anchor = alternate)
                assertTrue(until { pixel() == defaultSurface })
                close()

                scenario.onActivity { preferences.set(StyleSurface.POPUP, StyleColorRole.SURFACE, Color.MAGENTA) }
                open(appMenu = true)
                assertTrue(until { pixel() == Color.MAGENTA })
                close()
                scenario.onActivity { preferences.setPopupIconPaletteIndex(3) }

                val beforeRebind = dismissed.get()
                scenario.onActivity {
                    popup = VesnaPopupMenu(tile, appMenu = true).also { menu ->
                        menu.add(label) {}
                        menu.show { dismissed.incrementAndGet() }
                    }
                    tile.bind(LauncherApp(key, "Fixture", ColorDrawable(Color.GREEN)))
                }
                assertTrue(until { dismissed.get() > beforeRebind && findText(label) == null })

                val beforeChange = dismissed.get()
                scenario.onActivity {
                    popup = VesnaPopupMenu(tile, appMenu = true).also { menu ->
                        menu.add(label) {}
                        menu.show { dismissed.incrementAndGet() }
                    }
                    preferences.setPopupIconPaletteIndex(12)
                }
                assertTrue(until { dismissed.get() > beforeChange && findText(label) == null })

                open(appMenu = true)
                val beforePause = dismissed.get()
                scenario.moveToState(Lifecycle.State.CREATED)
                assertTrue(until { dismissed.get() > beforePause })
            }
        } finally {
            try {
                previousTouchMode?.let { instrumentation.setInTouchMode(it) }
            } finally {
                target.deleteSharedPreferences(file)
            }
        }
    }

    @Test
    fun hardwareSamplingIsOffMainAndOutsideTouchCancelsWithoutReopening() {
        val file = "popup-pending-${UUID.randomUUID()}"
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val armed = AtomicBoolean(false)
        val worker = AtomicReference<Thread>()
        val dismissed = AtomicInteger()
        val label = "Pending palette fixture"
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var tile: AppIconView
                lateinit var isolated: Context
                lateinit var key: AppKey
                var menu: VesnaPopupMenu? = null
                scenario.onActivity { activity ->
                    isolated = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
                    }
                    SurfaceStylePreferences(isolated).setPopupIconPaletteIndex(3)
                    val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
                    key = AppKey(activity.packageName, activity.javaClass.name, serial)
                    tile = AppIconView(isolated).apply {
                        bind(LauncherApp(key, "Fixture", WaitingHardwareDrawable(entered, release, finished, worker, armed)))
                    }
                    val host = FrameLayout(activity)
                    host.addView(tile, FrameLayout.LayoutParams(dp(100), dp(100), Gravity.CENTER))
                    (activity.window.decorView as ViewGroup).addView(host, ViewGroup.LayoutParams(-1, -1))
                }
                assumeTrue(popupArtworkAvailable(isolated, key))
                assertTrue(until { tile.isShown && tile.width > 0 })
                var hardwareWindow = false
                scenario.onActivity { hardwareWindow = tile.isHardwareAccelerated }
                assumeTrue("Hardware window unavailable", hardwareWindow)
                scenario.onActivity {
                    armed.set(true)
                    menu = VesnaPopupMenu(tile, appMenu = true).also {
                        it.add(label) {}
                        it.show { dismissed.incrementAndGet() }
                    }
                }
                assertTrue(until { findText(label) != null })
                assumeTrue("Hardware canvas unavailable", entered.await(3, TimeUnit.SECONDS))
                assertNotEquals(Looper.getMainLooper().thread, worker.get())
                val location = IntArray(2)
                var x = 0f
                var y = 0f
                scenario.onActivity {
                    tile.getLocationOnScreen(location)
                    x = location[0] + tile.width / 2f
                    y = location[1] + tile.height / 2f
                }
                val now = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
                val up = MotionEvent.obtain(now, now + 30, MotionEvent.ACTION_UP, x, y, 0)
                try {
                    instrumentation.sendPointerSync(down)
                    instrumentation.sendPointerSync(up)
                } finally {
                    down.recycle()
                    up.recycle()
                }
                assertTrue(until { dismissed.get() > 0 })
                release.countDown()
                assertTrue(finished.await(3, TimeUnit.SECONDS))
                instrumentation.waitForIdleSync()
                assertTrue(until { findText(label) == null })
                scenario.onActivity { menu?.dismiss() }
            }
        } finally {
            release.countDown()
            target.deleteSharedPreferences(file)
        }
    }

    private class WaitingHardwareDrawable(
        private val entered: CountDownLatch,
        private val release: CountDownLatch,
        private val finished: CountDownLatch,
        private val worker: AtomicReference<Thread>,
        private val armed: AtomicBoolean,
    ) : Drawable() {
        override fun draw(canvas: Canvas) {
            if (!canvas.isHardwareAccelerated) {
                if (armed.get()) throw IllegalStateException("hardware fixture")
                canvas.drawColor(Color.RED)
                return
            }
            if (Thread.currentThread() === Looper.getMainLooper().thread) { canvas.drawColor(Color.RED); return }
            worker.set(Thread.currentThread())
            entered.countDown()
            try {
                release.await(3, TimeUnit.SECONDS)
                canvas.drawColor(Color.RED)
            } finally {
                finished.countDown()
            }
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.OPAQUE
        override fun getIntrinsicWidth() = 64
        override fun getIntrinsicHeight() = 64
        override fun getConstantState(): ConstantState = object : ConstantState() {
            override fun getChangingConfigurations() = 0
            override fun newDrawable(): Drawable = WaitingHardwareDrawable(entered, release, finished, worker, armed)
        }
    }

    private fun dp(value: Int) = (value * target.resources.displayMetrics.density).roundToInt()

    private fun findText(text: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && node.text?.toString() == text) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { find(it)?.let { result -> return result } }
            return null
        }
        return automation.rootInActiveWindow?.let(::find)
    }

    private fun until(condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < end)
        return false
    }
}
