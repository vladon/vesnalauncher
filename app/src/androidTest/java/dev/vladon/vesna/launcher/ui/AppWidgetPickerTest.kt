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
            scenario.onActivity { activity ->
                val first = AppWidgetPickerDialog(activity, "Fixture", content, { selected = it.provider }, {})
                first.show()
                assertNull(selected)
                first.dismiss()
                assertNull(selected)

                val second = AppWidgetPickerDialog(activity, "Fixture", content, { selected = it.provider }, {})
                second.show()
                val target = findClickable(second.window!!.decorView, "${entry.widgetLabel}, ${entry.spanText}")
                assertNotNull(target)
                requireNotNull(target).performClick()
                assertEquals(provider, selected)
            }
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
        val (actual, isRealPreview) = widgetPreview(context, WidgetPickerEntry(info, "Fixture", "1 × 1"), fallback)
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
            catalogWidgetPreview(context, WidgetPickerEntry(info, "Fixture", "1 × 1"), fallbackLoader)
        }
        assertSame(fallback, actual)
        assertFalse(isRealPreview)
    }
}
