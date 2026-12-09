package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class IconShapePreferencesTest {
    @Test
    fun existingAndCustomShapesSurviveReload() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "shape-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(nameForTest, mode)
            private val nameForTest = name
        }
        try {
            val prefs = AppearancePreferences(context)
            assertEquals(IconShapeMode.SYSTEM, prefs.iconShape)
            prefs.iconShape = IconShapeMode.ROUNDED_SQUARE
            assertEquals(IconShapeMode.ROUNDED_SQUARE, AppearancePreferences(context).iconShape)
            val custom = CustomIconShape(listOf(IconCorner(IconCornerType.CROP, 17), IconCorner(), IconCorner(IconCornerType.SQUIRCLE, 61), IconCorner(percent = 0)))
            prefs.customIconShape = custom
            prefs.iconShape = IconShapeMode.CUSTOM
            val restored = AppearancePreferences(context)
            assertEquals(IconShapeMode.CUSTOM, restored.iconShape)
            assertEquals(custom, restored.customIconShape)
            prefs.iconShape = IconShapeMode.ROUND
            prefs.iconPack = "dev.example.iconpack"
            val withIconPack = AppearancePreferences(context)
            assertEquals("dev.example.iconpack", withIconPack.iconPack)
            assertEquals(custom, withIconPack.customIconShape)
            prefs.iconPack = AppearancePreferences.SYSTEM_ICON_PACK
            val withSystemIconPack = AppearancePreferences(context)
            assertEquals(AppearancePreferences.SYSTEM_ICON_PACK, withSystemIconPack.iconPack)
            assertEquals(custom, withSystemIconPack.customIconShape)
        } finally {
            base.deleteSharedPreferences(name)
        }
    }
}
