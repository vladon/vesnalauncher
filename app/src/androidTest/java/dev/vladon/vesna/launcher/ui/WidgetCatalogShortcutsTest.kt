package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetCatalogShortcutsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val user = Process.myUserHandle()
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val testPackage = InstrumentationRegistry.getInstrumentation().context.packageName
    private val component = ComponentName(testPackage, ShortcutCatalogFixtureActivity::class.java.name)

    private fun fixture(): LauncherActivityInfo {
        return requireNotNull(launcher.getShortcutConfigActivityList(testPackage, user)
            .firstOrNull { it.componentName == component && it.user == user })
    }

    @Suppress("DEPRECATION")
    @Test fun shortcutOnlyProviderIsDiscoveredAndInstallIdentityIsRevalidated() {
        val activity = fixture()
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(testPackage)
        assertTrue(context.packageManager.queryIntentActivities(main, 0).none { it.activityInfo.name == component.className })
        val catalog = runBlocking { loadWidgetCatalog(context) }
        val own = catalog.single { it.packageName == context.packageName && it.userSerial == serial }
        assertTrue(own.widgets.any { it.info.provider == ComponentName(context, WidgetFixtureProvider::class.java) })
        assertEquals(LocalShortcut.entries, own.localShortcuts.map { it.kind })
        assertTrue(catalog.none { it !== own && it.localShortcuts.isNotEmpty() })
        val provider = requireNotNull(catalog.singleOrNull {
            it.packageName == testPackage && it.userSerial == serial
        })
        assertTrue(provider.widgets.isEmpty())
        assertTrue(provider.shortcuts.any { it.info.componentName == component && it.info.user == user })

        val installed = activity.firstInstallTime
        val uid = activity.applicationInfo.uid
        val path = activity.applicationInfo.sourceDir
        fun current(time: Long = installed, appUid: Int = uid, source: String = path,
                    profile: Long = serial, target: ComponentName = component,
                    sourceActivity: ComponentName? = null) =
            currentShortcutConfigActivity(context, target, profile, time, appUid, source, sourceActivity,
                direct = !launcher.hasShortcutHostPermission())

        assertEquals(component, current()?.componentName)
        assertEquals(component, current(sourceActivity = ComponentName(testPackage, DrawerEditFixtureActivity::class.java.name))?.componentName)
        assertNull(current(sourceActivity = component))
        if (!launcher.hasShortcutHostPermission()) {
            assertNull(currentShortcutConfigActivity(context, component, serial, installed, uid, path))
        }
        assertNull(current(time = installed + 1))
        assertNull(current(appUid = uid + 1))
        assertNull(current(source = "$path.replaced"))
        assertNull(current(profile = Long.MAX_VALUE))
        assertNull(current(target = ComponentName(testPackage, "$testPackage.Removed")))
        assertNull(current(sourceActivity = ComponentName("other.package", "other.package.Main")))
    }

    @Test fun mixedProviderSearchShowsOnlyMatchingShortcutAndSelectsItsActivity() {
        val activity = fixture()
        val widget = ComponentName(context, WidgetFixtureProvider::class.java)
        val info = AppWidgetManager.getInstance(context).getInstalledProvidersForProfile(user)
            .single { it.provider == widget }
        val provider = WidgetCatalogProvider(
            testPackage, serial, "Fixture publisher", lazy { null },
            listOf(WidgetPickerEntry(info, "Fixture clock", 1 to 1)),
            listOf(WidgetShortcutEntry(activity, "Configured fixture", lazy { null })),
        )
        val selected = AtomicReference<Pair<Long, ComponentName>?>(null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        lateinit var dialog: HomeEditOverview
        lateinit var catalog: ComposeView

        fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (isVisibleToUser && predicate(this)) return this
            for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
            return null
        }
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow?.findVisible(predicate)
        }
        fun await(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                find(predicate)?.let { return it }
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Could not find $description")
        }
        fun clickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo =
            generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
                ?: throw AssertionError("Accessible label has no clickable ancestor")

        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            val providers = mutableStateOf(listOf(
                provider.copy(label = "Standalone", shortcuts = emptyList()),
                provider.copy(widgets = emptyList()),
            ))
            scenario.onActivity { home ->
                catalog = ComposeView(home).apply {
                    setContent {
                        WidgetCatalog(providers.value, expanded.value, { expanded.value = true }, {},
                            { selectedSerial, selectedActivity -> selected.set(selectedSerial to selectedActivity.componentName) })
                    }
                }
                dialog = HomeEditOverview(home, "Main page", true, null, {}, {}, catalog, expanded, null)
                dialog.show()
            }
            try {
                val handle = await("widget handle") {
                    it.contentDescription?.toString() == context.getString(R.string.home_edit_widgets) &&
                        it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_EXPAND }
                }
                assertTrue(handle.performAction(AccessibilityNodeInfo.ACTION_EXPAND))
                val separate = clickable(await("standalone group") { it.text?.toString() == "Standalone" })
                assertTrue(separate.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await("standalone widget") { it.text?.toString() == "Fixture clock" }
                val sibling = clickable(await("shortcut group") { it.text?.toString() == "Fixture publisher" })
                assertTrue(sibling.actionList.any { it.id == AccessibilityNodeInfo.ACTION_EXPAND })
                assertTrue(separate.refresh() && separate.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                scenario.onActivity { providers.value = listOf(provider) }
                val widgetCount = context.resources.getQuantityString(R.plurals.widget_picker_count, 1, 1)
                val shortcutCount = context.resources.getQuantityString(R.plurals.widget_picker_shortcut_count, 1, 1)
                val combined = context.getString(R.string.widget_picker_counts, widgetCount, shortcutCount)
                await("combined counts") { it.text?.toString()?.contains(combined) == true }
                assertNull(selected.get())
                val search = await("catalog search") { it.isEditable }
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Configured fixture")
                }
                assertTrue(search.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
                val filteredProvider = clickable(await("collapsed filtered provider") {
                    it.text?.toString()?.contains("Fixture publisher") == true &&
                        generateSequence(it) { node -> node.parent }.firstOrNull { node -> node.isClickable }
                            ?.findVisible { node -> node.text?.toString()?.contains("Configured fixture") == true } != null
                })
                assertNotNull(filteredProvider.findVisible {
                    it.text?.toString()?.contains("Configured fixture") == true
                })
                assertTrue(filteredProvider.actionList.any { it.id == AccessibilityNodeInfo.ACTION_EXPAND })
                assertTrue(filteredProvider.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val shortcut = await("configured shortcut") {
                    it.isClickable &&
                        it.findVisible { node -> node.text?.toString()?.contains("Configured fixture") == true } != null &&
                        it.findVisible { node -> node.text?.toString()?.contains(context.getString(R.string.widget_picker_shortcut)) == true } != null &&
                        it.findVisible { node -> node.text?.toString()?.contains("Fixture publisher") == true } == null
                }
                assertNull(find { it.text?.toString()?.contains("Fixture clock") == true })
                val clickable = generateSequence(shortcut) { it.parent }.firstOrNull { it.isClickable }
                assertNotNull(clickable)
                assertTrue(requireNotNull(clickable).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals(serial to component, selected.get())
            } catch (failure: Throwable) {
                failure.addSuppressed(AssertionError(widgetCatalogDiagnostics(automation, dialog, catalog)))
                throw failure
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }
}
