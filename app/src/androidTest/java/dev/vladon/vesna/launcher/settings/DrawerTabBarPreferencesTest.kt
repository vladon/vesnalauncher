package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerTabBarPreferencesTest {
    @Test
    fun firstCustomTabEnablesOnlyTheHiddenBarAndPersistsTheChoice() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "drawer-first-tab-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(preferenceName, mode)
        }
        try {
            val preferences = DrawerPreferences(isolated) { false }
            for (initial in DrawerTabBarPlacement.entries) {
                preferences.tabBarPlacement = initial
                preferences.showTabBarForFirstCustomTab()
                val expected = if (initial == DrawerTabBarPlacement.NONE) DrawerTabBarPlacement.TOP else initial
                assertEquals(expected, DrawerPreferences(isolated) { true }.tabBarPlacement)
            }
        } finally {
            base.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun firstTabPlacementRefreshesTheAlreadyOpenDrawerSettingsPage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = DrawerPreferences(context)
        val previous = preferences.tabBarPlacement
        val automation = instrumentation.uiAutomation
        fun findVisible(node: AccessibilityNodeInfo, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && predicate(node)) return node
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { child -> findVisible(child, predicate)?.let { return it } }
            }
            return null
        }
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow?.let { findVisible(it, predicate) }
        }
        fun placementControl(): AccessibilityNodeInfo? {
            var node = find { it.contentDescription?.toString() == context.getString(R.string.settings_drawer_tab_bar_placement) }
            while (node != null && !node.isClickable) node = node.parent
            return node
        }
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return true
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            return false
        }
        try {
            preferences.tabBarPlacement = DrawerTabBarPlacement.NONE
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(context.packageName)
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                assertTrue("Tab placement control was not reachable", until {
                    if (placementControl() != null) true else {
                        find { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        false
                    }
                })
                assertEquals(
                    context.getString(R.string.settings_drawer_tab_bar_none),
                    AccessibilityNodeInfoCompat.wrap(requireNotNull(placementControl())).stateDescription?.toString(),
                )
                scenario.onActivity { preferences.showTabBarForFirstCustomTab() }
                assertTrue("The open settings page did not update to Top", until {
                    placementControl()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } ==
                        context.getString(R.string.settings_drawer_tab_bar_top)
                })
                assertEquals(DrawerTabBarPlacement.TOP, DrawerPreferences(context).tabBarPlacement)
            }
        } finally {
            preferences.tabBarPlacement = previous
        }
    }

    @Test
    fun frequentAppsDefaultsEnabledAndChoiceSurvivesRecreation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "drawer-frequent-apps-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(preferenceName, mode)
        }
        try {
            assertTrue(DrawerPreferences(isolated) { false }.showFrequentApps)
            assertTrue(DrawerPreferences(isolated) { true }.showFrequentApps)
            DrawerPreferences(isolated) { false }.showFrequentApps = false
            assertFalse(DrawerPreferences(isolated) { true }.showFrequentApps)
            DrawerPreferences(isolated) { true }.showFrequentApps = true
            assertTrue(DrawerPreferences(isolated) { false }.showFrequentApps)
        } finally {
            base.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun keyboardOnOpenDefaultsEnabledAndChoiceSurvivesRecreation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "drawer-keyboard-on-open-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(preferenceName, mode)
        }
        try {
            assertTrue(DrawerPreferences(isolated) { false }.keyboardOnOpen)
            assertTrue(DrawerPreferences(isolated) { true }.keyboardOnOpen)
            DrawerPreferences(isolated) { false }.keyboardOnOpen = false
            assertFalse(DrawerPreferences(isolated) { false }.keyboardOnOpen)
            assertFalse(DrawerPreferences(isolated) { true }.keyboardOnOpen)
            DrawerPreferences(isolated) { true }.keyboardOnOpen = true
            assertTrue(DrawerPreferences(isolated) { false }.keyboardOnOpen)
            assertTrue(DrawerPreferences(isolated) { true }.keyboardOnOpen)
        } finally {
            base.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun fastScrollbarDefaultsEnabledAndChoiceSurvivesRecreation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "drawer-fast-scrollbar-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(preferenceName, mode)
        }
        try {
            assertTrue(DrawerPreferences(isolated) { false }.fastScrollbar)
            assertTrue(DrawerPreferences(isolated) { true }.fastScrollbar)
            DrawerPreferences(isolated) { false }.fastScrollbar = false
            assertFalse(DrawerPreferences(isolated) { true }.fastScrollbar)
            DrawerPreferences(isolated) { true }.fastScrollbar = true
            assertTrue(DrawerPreferences(isolated) { false }.fastScrollbar)
        } finally {
            base.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun foldersFirstDefaultsAndExplicitChoicesSurviveRecreation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val names = mutableListOf<String>()
        fun isolated(): Context {
            val preferenceName = "drawer-folders-first-${UUID.randomUUID()}"
            names.add(preferenceName)
            return object : ContextWrapper(base) {
                override fun getSharedPreferences(name: String, mode: Int) =
                    base.getSharedPreferences(preferenceName, mode)
            }
        }
        try {
            val fresh = isolated()
            assertTrue(DrawerPreferences(fresh) { false }.foldersFirst)
            assertTrue(DrawerPreferences(fresh) { true }.foldersFirst)
            DrawerPreferences(fresh) { false }.foldersFirst = false
            assertFalse(DrawerPreferences(fresh) { true }.foldersFirst)
            DrawerPreferences(fresh) { false }.foldersFirst = true
            assertTrue(DrawerPreferences(fresh) { true }.foldersFirst)

            val upgraded = isolated()
            assertFalse(DrawerPreferences(upgraded) { true }.foldersFirst)
            assertFalse(DrawerPreferences(upgraded) { true }.foldersFirst)
            DrawerPreferences(upgraded) { true }.foldersFirst = true
            assertTrue(DrawerPreferences(upgraded) { true }.foldersFirst)
            DrawerPreferences(upgraded) { true }.foldersFirst = false
            assertFalse(DrawerPreferences(upgraded) { true }.foldersFirst)
        } finally {
            names.forEach { base.deleteSharedPreferences(it) }
        }
    }

    @Test
    fun workTabChoicePreservesCurrentBehaviorWhenLegacyVersionIsUnknown() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val names = mutableListOf<String>()
        fun isolated(): Context {
            val preferenceName = "drawer-work-tab-${UUID.randomUUID()}"
            names.add(preferenceName)
            return object : ContextWrapper(base) {
                override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(preferenceName, mode)
            }
        }
        try {
            val fresh = isolated()
            assertTrue(DrawerPreferences(fresh) { false }.workAppsInOwnTab)
            assertTrue(DrawerPreferences(fresh) { true }.workAppsInOwnTab)
            DrawerPreferences(fresh) { false }.workAppsInOwnTab = false
            assertFalse(DrawerPreferences(fresh) { true }.workAppsInOwnTab)
            val upgraded = isolated()
            assertTrue(DrawerPreferences(upgraded) { true }.workAppsInOwnTab)
            for (legacyValue in listOf(false, true)) {
                val legacy = isolated()
                val raw = legacy.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
                raw.edit().putBoolean("drawer_work_tab", legacyValue).commit()
                assertTrue(DrawerPreferences(legacy) { true }.workAppsInOwnTab)
                assertFalse(raw.contains("drawer_work_tab"))
                DrawerPreferences(legacy) { true }.workAppsInOwnTab = false
                assertFalse(DrawerPreferences(legacy) { true }.workAppsInOwnTab)
            }
            val mixedKeys = isolated()
            val mixedRaw = mixedKeys.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
            mixedRaw.edit().putBoolean("drawer_work_tab", false)
                .putBoolean("drawer_folders_first", false)
                .putBoolean("drawer_fast_scrollbar", true)
                .commit()
            assertFalse(mixedRaw.contains("drawer_tab_bar_placement"))
            assertTrue(DrawerPreferences(mixedKeys) { true }.workAppsInOwnTab)
            assertFalse(mixedRaw.contains("drawer_work_tab"))
            for (explicitValue in listOf(false, true)) {
                val current = isolated()
                val raw = current.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
                raw.edit().putBoolean("drawer_work_tab", !explicitValue)
                    .putBoolean(DrawerPreferences.WORK_APPS_IN_OWN_TAB, explicitValue).commit()
                assertEquals(explicitValue, DrawerPreferences(current) { true }.workAppsInOwnTab)
                assertEquals(explicitValue, DrawerPreferences(current) { true }.workAppsInOwnTab)
            }
            for (placement in DrawerTabBarPlacement.entries) {
                val current = isolated()
                val raw = current.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
                raw.edit().putBoolean("drawer_work_tab", false)
                    .putString("drawer_tab_bar_placement", placement.preferenceValue).commit()
                val preferences = DrawerPreferences(current) { true }
                assertTrue(preferences.workAppsInOwnTab)
                assertEquals(placement, preferences.tabBarPlacement)
                preferences.workAppsInOwnTab = false
                assertFalse(DrawerPreferences(current) { true }.workAppsInOwnTab)
            }
        } finally {
            names.forEach { base.deleteSharedPreferences(it) }
        }
    }

    @Test
    fun freshAndUpgradedInstallsChooseOnceAndEveryChoiceSurvivesRecreation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val names = mutableListOf<String>()
        fun isolated(): Context {
            val preferenceName = "drawer-tab-placement-${UUID.randomUUID()}"
            names.add(preferenceName)
            return object : ContextWrapper(base) {
                override fun getSharedPreferences(name: String, mode: Int) =
                    base.getSharedPreferences(preferenceName, mode)
            }
        }
        try {
            val fresh = isolated()
            assertEquals(DrawerTabBarPlacement.NONE, DrawerPreferences(fresh) { false }.tabBarPlacement)
            // A subsequent application update must not change the first-run choice.
            assertEquals(DrawerTabBarPlacement.NONE, DrawerPreferences(fresh) { true }.tabBarPlacement)
            for (placement in DrawerTabBarPlacement.entries) {
                DrawerPreferences(fresh) { false }.tabBarPlacement = placement
                assertEquals(placement, DrawerPreferences(fresh) { true }.tabBarPlacement)
            }
            val upgraded = isolated()
            assertEquals(DrawerTabBarPlacement.TOP, DrawerPreferences(upgraded) { true }.tabBarPlacement)
            DrawerPreferences(upgraded) { true }.tabBarPlacement = DrawerTabBarPlacement.NONE
            assertEquals(DrawerTabBarPlacement.NONE, DrawerPreferences(upgraded) { true }.tabBarPlacement)
        } finally {
            names.forEach { base.deleteSharedPreferences(it) }
        }
    }
}
