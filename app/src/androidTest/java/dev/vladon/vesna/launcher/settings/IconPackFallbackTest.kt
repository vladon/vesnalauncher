package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.platform.IconPackResolver
import dev.vladon.vesna.launcher.platform.LauncherAppsAppDiscovery
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class IconPackFallbackTest {
    @Test
    fun missingPackKeepsTheRealSystemArtwork() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "icon-pack-fallback-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(nameForTest, mode)
            private val nameForTest = name
        }
        fun bitmap(drawable: Drawable): Bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, 100, 100)
            drawable.draw(Canvas(it))
        }
        try {
            val preferences = AppearancePreferences(context)
            val discovery = LauncherAppsAppDiscovery(context, IconPackResolver(context, preferences))
            val serial = base.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
            val key = AppKey(base.packageName, SettingsActivity::class.java.name, serial)
            val system = bitmap(requireNotNull(discovery.resolveSavedActivities(setOf(key))[key]?.icon))
            preferences.iconPack = "dev.vesna.missing.${UUID.randomUUID()}"
            val fallback = bitmap(requireNotNull(discovery.resolveSavedActivities(setOf(key))[key]?.icon))
            assertTrue("An unavailable pack must retain the publisher's system icon", system.sameAs(fallback))
            system.recycle()
            fallback.recycle()
        } finally {
            base.deleteSharedPreferences(name)
        }
    }
}
