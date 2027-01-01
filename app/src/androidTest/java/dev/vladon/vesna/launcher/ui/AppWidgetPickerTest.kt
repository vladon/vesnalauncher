package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.workspace.WidgetHostManager
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppWidgetPickerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val user = Process.myUserHandle()
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
    private val key = AppKey(context.packageName, HomeActivity::class.java.name, serial)
    private val provider = ComponentName(context, WidgetFixtureProvider::class.java)

    @Test fun workspaceSizeThenLocalizedNameOrderKeepsDuplicateProvidersSelectable() {
        fun widget(name: String, width: Int, height: Int) = WidgetPickerEntry(
            android.appwidget.AppWidgetProviderInfo().apply { minWidth = width; minHeight = height },
            name, 1 to 1,
        )
        val wide = widget("Agenda", 5, 2)
        val second = widget("Zulu", 3, 2)
        val tall = widget("Alarm", 3, 4)
        val first = widget("Digital", 3, 2)
        val duplicate = widget("Digital", 3, 2)
        val rows = listOf(wide, second, tall, first, duplicate).forWorkspace(java.util.Locale.US) {
            it.minWidth to it.minHeight
        }
        assertEquals(listOf(first, duplicate, second, tall, wide).map { it.info }, rows.map { it.info })
        assertEquals(listOf("3 × 2", "3 × 2", "3 × 2", "3 × 4", "5 × 2"), rows.map { it.spanText })
        assertTrue(rows.first().previewWidthDp < rows.last().previewWidthDp)
    }

    @Test fun openingPickerOnlyEnumeratesExactPackageAndProfileWithoutBinding() {
        val manager = AppWidgetManager.getInstance(context)
        val before = manager.getAppWidgetIds(provider).toSet()
        val content = requireNotNull(loadAppWidgetPicker(context, key))
        assertTrue(content.widgets.any { it.info.provider == provider })
        assertTrue(content.widgets.all { it.info.provider.packageName == key.packageName && it.info.profile == user })
        assertTrue(content.shortcuts.all { it.componentName.packageName == key.packageName && it.user == user })
        assertEquals(before, manager.getAppWidgetIds(provider).toSet())
        assertNull(loadAppWidgetPicker(context, key.copy(userSerial = Long.MAX_VALUE)))
        assertNull(loadAppWidgetPicker(context, key.copy(shortcutId = "already-an-action")))
        assertNull(loadAppWidgetPicker(context, AppKey("missing.package", "missing.package.Main", serial)))
        assertEquals(before, manager.getAppWidgetIds(provider).toSet())
    }

    @Test fun selectionIsExplicitAndCancellationNeverBinds() {
        val content = requireNotNull(loadAppWidgetPicker(context, key))
        val entry = content.widgets.first { it.info.provider == provider }
        val manager = AppWidgetManager.getInstance(context)
        val before = manager.getAppWidgetIds(provider).toSet()
        val graph = VesnaApplication.graph(context)
        val host = WidgetHostManager(context, graph.widgetDao)
        var selections = 0
        var selected: ComponentName? = null

        fun findClickable(view: View, description: String): View? {
            if (view.isClickable && view.contentDescription?.toString() == description) return view
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    findClickable(view.getChildAt(i), description)?.let { return it }
                }
            }
            return null
        }

        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val beforeAllocated = host.host().appWidgetIds.toSet()
            val beforeWidgets = runBlocking { graph.widgetDao.all() }
            scenario.onActivity { activity ->
                val first = AppWidgetPickerDialog(activity, "Fixture", content, { selected = it.provider; selections++ }, {})
                first.show()
                val stale = requireNotNull(findClickable(first.window!!.decorView, "${entry.widgetLabel}, ${entry.spanText}"))
                assertNull(selected)
                first.onBackPressedDispatcher.onBackPressed()
                assertFalse(first.isShowing)
                stale.performClick()
                assertNull(selected)
                assertEquals(0, selections)

                val described = entry.copy(description = "Upcoming appointments")
                val second = AppWidgetPickerDialog(activity, "Fixture", content.copy(widgets = listOf(described)), { selected = it.provider; selections++ }, {})
                second.show()
                val target = requireNotNull(findClickable(second.window!!.decorView, "${entry.widgetLabel}, ${entry.spanText}, Upcoming appointments"))
                assertEquals(android.widget.Button::class.java.name, target.createAccessibilityNodeInfo().className)
                target.performClick()
                target.performClick()
                assertEquals(provider, selected)
                assertEquals(1, selections)
            }
            assertEquals(beforeAllocated, host.host().appWidgetIds.toSet())
            assertEquals(beforeWidgets, runBlocking { graph.widgetDao.all() })
        }
        assertEquals(before, manager.getAppWidgetIds(provider).toSet())
    }

    @Test fun missingProviderPreviewUsesTheBadgedAppIcon() {
        val info = requireNotNull(AppWidgetManager.getInstance(context).getInstalledProvidersForProfile(user)
            .firstOrNull { it.provider == provider }).clone().apply {
            this.provider = ComponentName("missing.package", "missing.package.Provider")
            previewImage = 0
            if (Build.VERSION.SDK_INT >= 31) previewLayout = 0
        }
        val fallback = ColorDrawable(Color.MAGENTA)
        val (actual, isRealPreview) = widgetPreview(context, WidgetPickerEntry(info, "Fixture", 1 to 1), fallback)
        assertSame(fallback, actual)
        assertFalse(isRealPreview)
    }

    @Test fun catalogMissingPreviewLoadsItsRealFallbackOffMain() {
        val info = requireNotNull(AppWidgetManager.getInstance(context).getInstalledProvidersForProfile(user)
            .firstOrNull { it.provider == provider }).clone().apply {
            this.provider = ComponentName("missing.package", "missing.package.Provider")
            previewImage = 0
            if (Build.VERSION.SDK_INT >= 31) previewLayout = 0
        }
        val fallback = ColorDrawable(Color.MAGENTA)
        val fallbackLoader = lazy {
            assertTrue("The fallback icon must load off the main thread",
                android.os.Looper.myLooper() != android.os.Looper.getMainLooper())
            fallback
        }
        val (actual, isRealPreview) = runBlocking {
            catalogWidgetPreview(context, WidgetPickerEntry(info, "Fixture", 1 to 1), fallbackLoader)
        }
        assertSame(fallback, actual)
        assertFalse(isRealPreview)
    }
}
