package dev.vladon.vesna.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkProfileRecoveryTest {
    @Test
    fun lockedRecoveryUsesSettingsFallbackWithoutExposingApps() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(target.cacheDir, "work-recovery-${UUID.randomUUID()}")
        check(dir.mkdirs())
        val personal = LauncherApp(AppKey("fixture.personal", "Main", 0), "Personal")
        val work = LauncherApp(AppKey("fixture.work", "Main", 11), "Work secret")
        val access = AtomicReference(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), emptySet(), 0L, inventoryComplete = true, workSerial = 11L))
        val attempted = CopyOnWriteArrayList<String?>()
        var rejectAll = false
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    val themed = object : ContextThemeWrapper(activity, 0) {
                        override fun startActivity(intent: Intent) {
                            attempted.add(intent.action)
                            if (intent.action == Settings.ACTION_SECURITY_SETTINGS || rejectAll) throw ActivityNotFoundException()
                        }
                    }
                    themed.applyOverrideConfiguration(Configuration(activity.resources.configuration).apply { fontScale = 2f })
                    drawer = DrawerView(themed)
                    drawer.groupsStore = DrawerGroupsStore(File(dir, "groups.json"))
                    drawer.profileAccessProvider = { access.get() }
                    drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                    drawer.workAppsInOwnTab = true
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(drawer, ViewGroup.LayoutParams(-1, -1))
                    drawer.workProfileUserSerial = 11L
                    drawer.submitApps(listOf(personal, work))
                    drawer.open(showKeyboard = false)
                    drawer.selectWorkTab(true)
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(drawer) }
                fun until(check: () -> Boolean): Boolean {
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    while (SystemClock.uptimeMillis() < deadline) {
                        if (check()) return true
                        SystemClock.sleep(25)
                    }
                    return false
                }
                fun shown(id: Int): Boolean {
                    var result = false
                    onDrawer { result = it.findViewById<View>(id).isShown }
                    return result
                }
                assertTrue(until {
                    var ready = false
                    onDrawer { ready = !it.profileAccessPending && it.findViewById<Button>(R.id.drawer_work_resume).height > 0 }
                    ready && shown(R.id.drawer_work_resume)
                })
                onDrawer {
                    val button = it.findViewById<Button>(R.id.drawer_work_resume)
                    assertEquals(target.getString(R.string.drawer_work_open_security_settings), button.text.toString())
                    assertEquals(button.text, button.contentDescription)
                    assertTrue(button.isClickable && button.isFocusable)
                    assertTrue(button.height >= (48 * target.resources.displayMetrics.density).toInt())
                    assertEquals(target.getString(R.string.drawer_work_locked), it.findViewById<TextView>(R.id.drawer_work_paused_text).text.toString())
                    assertTrue(it.visibleApps.isEmpty())
                    assertTrue(button.performClick())
                }
                assertTrue(until { attempted.size == 2 })
                assertEquals(listOf(Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS), attempted)
                onDrawer {
                    assertTrue(it.visibleApps.isEmpty())
                    it.selectWorkTab(false)
                    assertFalse(it.findViewById<View>(R.id.drawer_work_paused).isShown)
                    it.workAppsInOwnTab = false
                    assertTrue(it.findViewById<View>(R.id.drawer_work_paused).isShown)
                    rejectAll = true
                    it.findViewById<Button>(R.id.drawer_work_resume).performClick()
                }
                assertTrue(until { attempted.size == 4 })
                assertEquals(listOf(Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS), attempted.takeLast(2))
                // The displayed button is stale when the profile disappears before the click.
                access.set(DrawerProfileAccess(setOf(0L), true, setOf(0L), emptySet(), 0L, inventoryComplete = true))
                onDrawer { it.findViewById<Button>(R.id.drawer_work_resume).performClick() }
                assertTrue(until {
                    var removed = false
                    onDrawer { removed = it.workProfileUserSerial == null }
                    removed
                })
                assertEquals(4, attempted.size)
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L, inventoryComplete = true, workSerial = 11L))
                onDrawer { it.profileAccessProvider = { access.get() } }
                assertTrue(until {
                    var paused = false
                    onDrawer { paused = it.workAppsPaused && it.findViewById<Button>(R.id.drawer_work_resume).text.toString() == target.getString(R.string.drawer_work_resume) }
                    paused
                })
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, setOf(0L, 11L), emptySet(), 0L, inventoryComplete = true, workSerial = 11L))
                onDrawer { it.profileAccessProvider = { access.get() } }
                assertTrue(until {
                    var ready = false
                    onDrawer { ready = it.visibleApps.map { app -> app.key }.toSet() == setOf(personal.key, work.key) }
                    ready
                })
                onDrawer { assertFalse(it.findViewById<View>(R.id.drawer_work_paused).isShown) }
                access.set(DrawerProfileAccess(setOf(0L), true, setOf(0L), emptySet(), 0L, inventoryComplete = true))
                onDrawer { it.profileAccessProvider = { access.get() } }
                assertTrue(until {
                    var removed = false
                    onDrawer { removed = it.workProfileUserSerial == null && it.visibleApps.map { app -> app.key } == listOf(personal.key) }
                    removed
                })
                onDrawer { assertFalse(it.findViewById<View>(R.id.drawer_work_paused).isShown) }
                assertEquals(4, attempted.size)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
