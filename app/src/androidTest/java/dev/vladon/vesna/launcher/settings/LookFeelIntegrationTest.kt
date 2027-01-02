package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.DrawerView
import dev.vladon.vesna.launcher.ui.HomeActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LookFeelIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val appearance = AppearancePreferences(context)
    private val keys = setOf(
        AppearancePreferences.SHOW_NOTIFICATION_BAR,
        AppearancePreferences.TRANSPARENT_NOTIFICATION_BAR,
        AppearancePreferences.TRANSPARENT_NAVIGATION_BAR,
        AppearancePreferences.DARK_STATUS_ICONS,
        "home_orientation", "gesture_hint_shown",
    )
    private lateinit var previous: Map<String, *>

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
    fun controlsPersistThroughSettingsRecreationAndApplyOnlyToHome() {
        val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
        try {
            WorkspacePreferences(context).orientation = HomeOrientation.SYSTEM
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/appearance"))
                    .setClass(context, SettingsActivity::class.java)
                home.onActivity { it.startActivity(intent) }
                val originalSettings = requireNotNull(monitor.waitForActivityWithTimeout(5_000)) as SettingsActivity
                var currentSettings = originalSettings
                try {
                    var originalStatusIcons = false
                    var originalNavigationIcons = false
                    var originalOrientation = 0
                    assertTrue(until {
                        var shown = false
                        instrumentation.runOnMainSync {
                            val activity = currentSettings
                            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                            originalStatusIcons = bars.isAppearanceLightStatusBars
                            originalNavigationIcons = bars.isAppearanceLightNavigationBars
                            originalOrientation = activity.requestedOrientation
                            shown = ViewCompat.getRootWindowInsets(activity.window.decorView)
                                ?.isVisible(WindowInsetsCompat.Type.statusBars()) == true
                        }
                        shown
                    })
                    clickSwitch(R.string.settings_home_orientation, expected = true)
                    clickSwitch(R.string.settings_show_notification_bar, expected = true)
                    clickSwitch(R.string.settings_transparent_notification_bar, expected = true)
                    clickSwitch(R.string.settings_transparent_navigation_bar, expected = true)
                    assertTrue(reveal { darkIconsButton() != null })
                    assertTrue(requireNotNull(darkIconsButton()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val on = context.getString(R.string.settings_dark_status_icons_on)
                    assertTrue(until { namedClickable(on) != null })
                    assertTrue(requireNotNull(namedClickable(on)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(HomeOrientation.PORTRAIT, WorkspacePreferences(context).orientation)
                    assertFalse(appearance.showNotificationBar)
                    assertFalse(appearance.transparentNotificationBar)
                    assertFalse(appearance.transparentNavigationBar)
                    assertEquals(DarkStatusIcons.ON, appearance.darkStatusIcons)

                    instrumentation.runOnMainSync { originalSettings.recreate() }
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var recreatedSettings: SettingsActivity? = null
                    while (recreatedSettings == null && SystemClock.uptimeMillis() < deadline) {
                        val remaining = deadline - SystemClock.uptimeMillis()
                        if (remaining <= 0) break
                        val activity = monitor.waitForActivityWithTimeout(remaining) as? SettingsActivity
                        if (activity != null && activity !== originalSettings) recreatedSettings = activity
                    }
                    currentSettings = requireNotNull(recreatedSettings) { "Settings was not recreated" }
                    assertTrue(reveal { control(R.string.settings_show_notification_bar)?.isChecked == false })
                    assertTrue(reveal { control(R.string.settings_transparent_notification_bar)?.isChecked == false })
                    assertTrue(reveal { control(R.string.settings_transparent_navigation_bar)?.isChecked == false })
                    assertTrue(reveal { darkIconsButton()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == on } == true })
                    assertTrue(reveal { control(R.string.settings_home_orientation)?.isChecked == false })
                    assertTrue("Settings must retain its own visible bars and icon style", until {
                        var matches = false
                        instrumentation.runOnMainSync {
                            val activity = currentSettings
                            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                            matches = ViewCompat.getRootWindowInsets(activity.window.decorView)
                                ?.isVisible(WindowInsetsCompat.Type.statusBars()) == true &&
                                bars.isAppearanceLightStatusBars == originalStatusIcons &&
                                bars.isAppearanceLightNavigationBars == originalNavigationIcons &&
                                activity.requestedOrientation == originalOrientation
                        }
                        matches
                    })
                } finally {
                    instrumentation.runOnMainSync { currentSettings.finish() }
                }
                assertTrue(until { home.state == Lifecycle.State.RESUMED })
                assertTrue("Returning to Home must apply the saved choices", until {
                    var matches = false
                    home.onActivity { activity ->
                        val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
                        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                        matches = insets != null && !insets.isVisible(WindowInsetsCompat.Type.statusBars()) &&
                            insets.isVisible(WindowInsetsCompat.Type.navigationBars()) &&
                            bars.isAppearanceLightStatusBars &&
                            activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                    matches
                })
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun appearanceAliasAndEveryNewControlRemainSearchableAndHighlighted() {
        ActivityScenario.launch(SettingsActivity::class.java).use { settings ->
            val alias = if (context.resources.configuration.locales[0].language == "ru") "внешний вид" else "appearance"
            assertTrue(until { editor()?.setQuery(alias) == true })
            val page = context.getString(R.string.settings_appearance)
            assertTrue("Appearance alias must reveal the Look & feel page", reveal { namedClickable(page) != null })
            assertTrue(requireNotNull(namedClickable(page)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { control(R.string.settings_home_orientation) != null })
        }
        val targets = listOf(
            R.string.settings_home_orientation,
            R.string.settings_show_notification_bar,
            R.string.settings_transparent_notification_bar,
            R.string.settings_transparent_navigation_bar,
            R.string.settings_dark_status_icons,
        )
        for (target in targets) {
            ActivityScenario.launch(SettingsActivity::class.java).use { settings ->
                val title = context.getString(target)
                val query = if (target == R.string.settings_home_orientation) {
                    if (context.resources.configuration.locales[0].language == "ru") "Ориентация главного экрана" else "Home screen orientation"
                } else title
                assertTrue(until { editor()?.setQuery(query) == true })
                assertTrue("Missing search result for $title", reveal { namedClickable(title) != null })
                assertTrue(requireNotNull(namedClickable(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                fun highlighted() = find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null &&
                    find { it.text?.toString()?.contains(title) == true || it.contentDescription?.toString()?.contains(title) == true } != null
                assertTrue("Search must reveal $title on Look & feel", until { highlighted() })
                settings.recreate()
                assertTrue("Recreation lost the highlighted $title result", until { highlighted() })
            }
        }
    }

    private fun clickSwitch(title: Int, expected: Boolean) {
        assertTrue(reveal { control(title)?.isChecked == expected })
        assertTrue(requireNotNull(control(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until { control(title)?.isChecked == !expected })
    }

    private fun darkIconsButton(): AccessibilityNodeInfo? {
        val title = context.getString(R.string.settings_dark_status_icons)
        return find { it.contentDescription?.toString() == title && it.clickableAncestor() != null }?.clickableAncestor()
    }

    private fun control(title: Int): AccessibilityNodeInfo? {
        val label = context.getString(title)
        return find {
            (it.text?.toString()?.contains(label) == true || it.contentDescription?.toString()?.contains(label) == true) &&
                it.checkableAncestor() != null
        }?.checkableAncestor()
    }

    private fun editor(): AccessibilityNodeInfo? = find { it.isEditable }

    private fun namedClickable(title: String): AccessibilityNodeInfo? = find {
        it.text?.toString()?.lineSequence()?.any { line -> line == title } == true &&
            generateSequence(it) { node -> node.parent }.none { node -> node.isEditable } && it.clickableAncestor() != null
    }?.clickableAncestor()

    private fun AccessibilityNodeInfo.clickableAncestor(): AccessibilityNodeInfo? =
        generateSequence(this) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable }

    private fun AccessibilityNodeInfo.checkableAncestor(): AccessibilityNodeInfo? =
        generateSequence(this) { it.parent }.firstOrNull { it.isVisibleToUser && it.isCheckable && it.isClickable }

    private fun AccessibilityNodeInfo.setQuery(text: String): Boolean =
        performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        })

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.rootInActiveWindow?.findVisible(predicate)
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun reveal(condition: () -> Boolean): Boolean {
        if (condition()) return true
        if (!until { condition() || find { it.isScrollable } != null }) return false
        if (condition()) return true
        repeat(16) {
            val scroller = find { it.isScrollable } ?: return@repeat
            if (!scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return@repeat
            SystemClock.sleep(50)
            if (condition()) return true
        }
        repeat(16) {
            val scroller = find { it.isScrollable } ?: return@repeat
            if (!scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return@repeat
            SystemClock.sleep(50)
            if (condition()) return true
        }
        return condition()
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
