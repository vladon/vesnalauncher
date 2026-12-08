package dev.vladon.vesna.launcher.settings

import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.AppIconView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class HomeLabelPreviewTest {
    @Test
    fun previewUsesRealCellWidthsTypographyWrappingShadowAndVisibility() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val font = mutableStateOf(LabelFont.NORMAL)
        val percent = mutableIntStateOf(100)
        val shadow = mutableStateOf(true)
        val singleLine = mutableStateOf(true)
        val showLabels = mutableStateOf(true)
        val style = mutableStateOf(SurfaceStyle())
        val longName = "Illustrated Long App Label"
        val apps = listOf(
            LauncherApp(AppKey("qa.calculator", "Main"), "Mail", ColorDrawable(Color.BLUE)),
            LauncherApp(AppKey("qa.messaging", "Main"), longName, ColorDrawable(Color.RED)),
        )
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val previewContext = activity.createConfigurationContext(Configuration(activity.resources.configuration).apply { fontScale = 1f })
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides previewContext) {
                        VesnaTheme(dark = false) {
                            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                Box(Modifier.width(320.dp)) {
                                    HomeSettingsPreview(apps, 100, 4, showLabels.value, percent.intValue,
                                        font.value, shadow.value, singleLine.value, style.value)
                                }
                            }
                        }
                    }
                }
            }
            instrumentation.waitForIdleSync()
            var normalWidth = 0f
            scenario.onActivity { activity ->
                val calendar = requireNotNull(findTile(activity.window.decorView, "Mail"))
                val long = requireNotNull(findTile(activity.window.decorView, longName))
                val label = calendar.findViewById<TextView>(R.id.app_label)
                val longLabel = long.findViewById<TextView>(R.id.app_label)
                assertTrue(kotlin.math.abs((80 * activity.resources.displayMetrics.density).roundToInt() - calendar.width) <= 1)
                assertEquals(1, longLabel.maxLines)
                assertTrue(longLabel.shadowRadius > 0f)
                normalWidth = label.layout.getLineWidth(0)
                font.value = LabelFont.CONDENSED
                singleLine.value = false
                shadow.value = false
            }
            instrumentation.waitForIdleSync()
            var condensedWidth = 0f
            scenario.onActivity { activity ->
                val calendar = requireNotNull(findTile(activity.window.decorView, "Mail"))
                val long = requireNotNull(findTile(activity.window.decorView, longName))
                val label = calendar.findViewById<TextView>(R.id.app_label)
                val longLabel = long.findViewById<TextView>(R.id.app_label)
                condensedWidth = label.layout.getLineWidth(0)
                assertTrue(condensedWidth < normalWidth)
                assertEquals(2, longLabel.layout.lineCount)
                assertEquals(0f, longLabel.shadowRadius, 0.001f)
                percent.intValue = 120
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val calendar = requireNotNull(findTile(activity.window.decorView, "Mail"))
                assertTrue(calendar.findViewById<TextView>(R.id.app_label).layout.getLineWidth(0) > condensedWidth)
                showLabels.value = false
                style.value = SurfaceStyle(text = Color.GRAY, minimumTextContrast = 70, minimumTextToneDifference = 50)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val long = requireNotNull(findTile(activity.window.decorView, longName))
                val label = long.findViewById<TextView>(R.id.app_label)
                assertEquals(View.INVISIBLE, label.visibility)
                assertNotNull(label.backgroundTintList)
                val backing = label.backgroundTintList!!.defaultColor
                assertEquals(style.value.readableText(Color.GRAY, backing), label.currentTextColor)
                assertTrue(ColorUtils.calculateContrast(label.currentTextColor, backing) >= 7.0)
            }
        }
    }

    @Test
    fun unbackedHomePreviewUsesConfiguredReferenceAndRestoresRequestedColor() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val requested = 0xFF757575.toInt()
        val style = mutableStateOf(SurfaceStyle(surface = Color.BLACK, text = requested, minimumTextToneDifference = 20))
        val apps = listOf(LauncherApp(AppKey("qa.calculator", "Main"), "Mail", ColorDrawable(Color.BLUE)))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            fun awaitLabel(expected: Int): Boolean {
                val deadline = SystemClock.uptimeMillis() + 5_000
                do {
                    var matches = false
                    scenario.onActivity { activity ->
                        val label = findTile(activity.window.decorView, "Mail")?.findViewById<TextView>(R.id.app_label)
                        matches = label != null && label.currentTextColor == expected && label.background == null
                    }
                    if (matches) return true
                    SystemClock.sleep(50)
                } while (SystemClock.uptimeMillis() < deadline)
                return false
            }

            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        Box(Modifier.width(320.dp)) {
                            HomeSettingsPreview(apps, 100, 4, true, 100, LabelFont.NORMAL, true, true, style.value)
                        }
                    }
                }
            }
            instrumentation.waitForIdleSync()
            assertTrue(awaitLabel(requested))
            scenario.onActivity { style.value = style.value.copy(minimumTextToneDifference = 50) }
            val highColor = effectiveAccentColor(requested, Color.BLACK, 50)
            assertNotEquals(requested, highColor)
            assertTrue(awaitLabel(highColor))
            scenario.onActivity {
                assertEquals(requested, style.value.text)
                style.value = style.value.copy(minimumTextToneDifference = 20)
            }
            assertTrue(awaitLabel(requested))
        }
    }

    @Test
    fun launcherPreviewIconRefreshesOnConfigurationChange() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        var iconColor = Color.RED
        val resources = object : Resources(target.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getDrawable(id: Int, theme: Theme?): Drawable =
                if (id == R.mipmap.ic_launcher_round) ColorDrawable(iconColor) else super.getDrawable(id, theme)
        }
        val configuration = mutableStateOf(Configuration(target.resources.configuration))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val previewContext = object : ContextWrapper(activity) {
                    override fun getResources() = resources
                }
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides previewContext, LocalConfiguration provides configuration.value) {
                        VesnaTheme(dark = false) {
                            Box(Modifier.width(320.dp)) {
                                HomeSettingsPreview(emptyList(), 100, 4, true, 100, LabelFont.NORMAL, true, true, SurfaceStyle())
                            }
                        }
                    }
                }
            }
            fun awaitIconColor(expected: Int): Boolean {
                val deadline = SystemClock.uptimeMillis() + 5_000
                do {
                    var matches = false
                    scenario.onActivity { activity ->
                        val tile = findTile(activity.window.decorView, target.getString(R.string.app_name))
                        val drawable = tile?.findViewById<ImageView>(R.id.app_icon)?.drawable as? ColorDrawable
                        matches = drawable?.color == expected
                    }
                    if (matches) return true
                    SystemClock.sleep(50)
                } while (SystemClock.uptimeMillis() < deadline)
                return false
            }
            instrumentation.waitForIdleSync()
            assertTrue("Initial launcher preview icon was not red", awaitIconColor(Color.RED))
            scenario.onActivity {
                iconColor = Color.BLUE
                configuration.value = Configuration(configuration.value).apply { fontScale += .1f }
            }
            instrumentation.waitForIdleSync()
            assertTrue("Launcher preview icon did not refresh to blue", awaitIconColor(Color.BLUE))
        }
    }

    private fun findTile(view: View, label: String): AppIconView? {
        if (view is AppIconView && view.findViewById<TextView>(R.id.app_label).text.toString() == label) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) findTile(view.getChildAt(index), label)?.let { return it }
        }
        return null
    }
}
