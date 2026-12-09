package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WorkspaceLabelTypographyTest {
    @Test
    fun labelOptionsDefaultOnWithoutWritingAndPersistThroughRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "qa_label_options_${System.nanoTime()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            raw.edit().putString(WorkspacePreferences.LABEL_FONT, LabelFont.LIGHT.preferenceValue)
                .putInt(WorkspacePreferences.LABEL_FONT_SCALE_PERCENT, 120).commit()
            var preferences = WorkspacePreferences(raw)
            assertTrue(preferences.labelShadow)
            assertTrue(preferences.labelSingleLine)
            assertFalse(raw.contains(WorkspacePreferences.LABEL_SHADOW))
            assertFalse(raw.contains(WorkspacePreferences.LABEL_SINGLE_LINE))
            preferences.labelShadow = false
            preferences.labelSingleLine = false
            preferences = WorkspacePreferences(raw)
            assertFalse(preferences.labelShadow)
            assertFalse(preferences.labelSingleLine)
            assertEquals(LabelFont.LIGHT, preferences.labelFont)
            assertEquals(120, preferences.labelFontScalePercent)
            preferences.labelShadow = true
            preferences.labelSingleLine = true
            preferences = WorkspacePreferences(raw)
            assertTrue(preferences.labelShadow)
            assertTrue(preferences.labelSingleLine)
            assertTrue(raw.getBoolean(WorkspacePreferences.LABEL_SHADOW, false))
            assertTrue(raw.getBoolean(WorkspacePreferences.LABEL_SINGLE_LINE, false))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun homeAppliesSavedOptionsAtStartupAndUpdatesExistingTiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(WorkspacePreferences.LABEL_SHADOW, WorkspacePreferences.LABEL_SINGLE_LINE, "style_home_minimum_text_contrast")
        val saved = raw.all.filterKeys { it in keys }
        val preferences = WorkspacePreferences(raw)
        val app = LauncherApp(AppKey("qa.home.label", "Main"), "A long Home label", ColorDrawable(Color.BLUE))
        try {
            raw.edit().putInt("style_home_minimum_text_contrast", 45).commit()
            preferences.labelShadow = false
            preferences.labelSingleLine = false
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(app)))
                    val label = requireNotNull(workspace.findChildForCell(0)).findViewById<TextView>(R.id.app_label)
                    assertEquals(2, label.maxLines)
                    assertEquals(0f, label.shadowRadius, 0.001f)
                    preferences.labelShadow = true
                    preferences.labelSingleLine = true
                    assertEquals(1, label.maxLines)
                    assertTrue(label.shadowRadius > 0f)
                    preferences.labelShadow = false
                    preferences.labelSingleLine = false
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(app)))
                    val label = requireNotNull(workspace.findChildForCell(0)).findViewById<TextView>(R.id.app_label)
                    assertEquals(2, label.maxLines)
                    assertEquals(0f, label.shadowRadius, 0.001f)
                }
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                saved.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun savedFontsRenderOnWorkspaceWithoutLosingScaledRtlAccessibility() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val preferenceName = "qa_label_typography_${System.nanoTime()}"
        val rawPreferences = appContext.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        try {
            val verify = FutureTask<Unit> {
                val preferences = WorkspacePreferences(rawPreferences)
                assertEquals(LabelFont.CONDENSED, preferences.labelFont)
                assertFalse(rawPreferences.contains(WorkspacePreferences.LABEL_FONT))
                rawPreferences.edit().putString(WorkspacePreferences.LABEL_FONT, "future_font").commit()
                assertEquals(LabelFont.CONDENSED, preferences.labelFont)
                assertEquals("future_font", rawPreferences.getString(WorkspacePreferences.LABEL_FONT, null))
                rawPreferences.edit().remove(WorkspacePreferences.LABEL_FONT).commit()

                val context = appContext.createConfigurationContext(
                    Configuration(appContext.resources.configuration).apply { fontScale = 1.6f },
                )
                val unscaledContext = appContext.createConfigurationContext(
                    Configuration(appContext.resources.configuration).apply { fontScale = 1f },
                )
                val density = context.resources.displayMetrics.density
                fun dp(value: Int) = (value * density).roundToInt()
                val longName = "اسم التطبيق الطويل لحفظ الصور ومقاطع الفيديو والذكريات"
                val accessibleName = "$longName (Work)"
                val workspace = WorkspaceView(context).apply {
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    labelFont = preferences.labelFont
                    bind(
                        GridCanvas.DEFAULT,
                        mapOf(
                            0 to CellContent.App(LauncherApp(AppKey("qa.typography", "Short"), "Gmail", ColorDrawable(Color.BLUE))),
                            1 to CellContent.App(LauncherApp(AppKey("qa.typography", "Long", 42), longName, ColorDrawable(Color.RED), accessibleName)),
                        ),
                    )
                }
                val shortTile = requireNotNull(workspace.findChildForCell(0))
                val longTile = requireNotNull(workspace.findChildForCell(1)).apply {
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                }
                val shortLabel = shortTile.findViewById<TextView>(R.id.app_label)
                val longLabel = longTile.findViewById<TextView>(R.id.app_label)
                val artwork = shortTile.findViewById<View>(R.id.app_icon)
                fun layoutWorkspace() {
                    workspace.measure(
                        MeasureSpec.makeMeasureSpec(dp(320), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(dp(560), MeasureSpec.EXACTLY),
                    )
                    workspace.layout(0, 0, dp(320), dp(560))
                }
                layoutWorkspace()
                val baseSize = shortLabel.textSize
                val unscaledSize = AppIconView(unscaledContext).findViewById<TextView>(R.id.app_label).textSize
                assertTrue("System font scale must enlarge labels", baseSize > unscaledSize)
                assertEquals(Typeface.create("sans-serif-condensed", Typeface.NORMAL), shortLabel.typeface)
                val initialArtworkSize = artwork.width to artwork.height

                val systemFaces = listOf(
                    LabelFont.NORMAL to Typeface.create("sans-serif", Typeface.NORMAL),
                    LabelFont.MEDIUM to Typeface.create("sans-serif-medium", Typeface.NORMAL),
                    LabelFont.CONDENSED to Typeface.create("sans-serif-condensed", Typeface.NORMAL),
                    LabelFont.LIGHT to Typeface.create("sans-serif-light", Typeface.NORMAL),
                )
                var normalWidth = 0f
                var condensedWidth = 0f
                for ((font, expectedTypeface) in systemFaces) {
                    preferences.labelFont = font
                    assertEquals(font.preferenceValue, rawPreferences.getString(WorkspacePreferences.LABEL_FONT, null))
                    val restored = WorkspacePreferences(rawPreferences).labelFont
                    assertEquals(font, restored)
                    workspace.refreshLabelTypography(100, restored)
                    layoutWorkspace()
                    assertEquals(expectedTypeface, shortLabel.typeface)
                    assertEquals(expectedTypeface, longLabel.typeface)
                    if (font == LabelFont.NORMAL) normalWidth = shortLabel.layout.getLineWidth(0)
                    if (font == LabelFont.CONDENSED) condensedWidth = shortLabel.layout.getLineWidth(0)
                    assertEquals(initialArtworkSize, artwork.width to artwork.height)
                    assertTrue(shortTile.width >= dp(48) && shortTile.height >= dp(48))
                    assertEquals(View.LAYOUT_DIRECTION_RTL, longTile.layoutDirection)
                    assertEquals(longName, longLabel.text.toString())
                    assertEquals(accessibleName, longTile.contentDescription.toString())
                    assertEquals(1, longLabel.maxLines)
                    assertTrue(longLabel.layout.getEllipsisCount(0) > 0)
                    assertTrue(longLabel.shadowRadius > 0f)
                }
                assertTrue("Condensed must render a narrower workspace label", condensedWidth < normalWidth)

                val legacyFaces = listOf(
                    Triple("inter_medium", LabelFont.INTER_MEDIUM, R.font.inter_medium),
                    Triple("inter_regular", LabelFont.INTER_REGULAR, R.font.inter_regular),
                    Triple("nunito_regular", LabelFont.NUNITO_REGULAR, R.font.nunito_regular),
                )
                for ((savedValue, font, resource) in legacyFaces) {
                    rawPreferences.edit().putString(WorkspacePreferences.LABEL_FONT, savedValue).commit()
                    assertEquals(font, preferences.labelFont)
                    workspace.refreshLabelTypography(100, preferences.labelFont)
                    assertEquals(ResourcesCompat.getFont(context, resource), shortLabel.typeface)
                    assertEquals(savedValue, rawPreferences.getString(WorkspacePreferences.LABEL_FONT, null))
                }

                workspace.refreshLabelTypography(120, LabelFont.CONDENSED)
                layoutWorkspace()
                assertEquals(baseSize * 1.2f, shortLabel.textSize, 0.01f)
                assertEquals(accessibleName, longTile.contentDescription.toString())
                workspace.refreshLabelTypography(100, LabelFont.CONDENSED)
                assertEquals(baseSize, shortLabel.textSize, 0.01f)
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync(verify)
            verify.get()
        } finally {
            rawPreferences.edit().clear().commit()
            appContext.deleteSharedPreferences(preferenceName)
        }
    }
}
