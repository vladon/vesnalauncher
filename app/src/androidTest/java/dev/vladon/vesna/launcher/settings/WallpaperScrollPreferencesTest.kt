package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WallpaperScrollPreferencesTest {
    @Test
    fun legacyAndNewValuesSurviveReloadWithoutWritesOnRead() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "wallpaper-scroll-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        var edits = 0
        val observed = object : SharedPreferences by stored {
            override fun edit(): SharedPreferences.Editor {
                edits++
                return stored.edit()
            }
        }
        val legacy = WorkspacePreferences.WALLPAPER_SCROLL
        val modeKey = WorkspacePreferences.WALLPAPER_SCROLL_MODE
        fun assertRead(expected: WallpaperScroll) {
            val before = stored.all.toMap()
            val editsBefore = edits
            assertEquals(expected, WorkspacePreferences(observed).wallpaperScroll)
            assertEquals(expected, WorkspacePreferences(observed).wallpaperScroll)
            assertEquals(before, stored.all)
            assertEquals(editsBefore, edits)
        }
        try {
            assertRead(WallpaperScroll.ON)
            assertFalse(stored.contains(modeKey))
            for ((legacyValue, expected) in listOf(true to WallpaperScroll.ON, false to WallpaperScroll.OFF)) {
                assertTrue(stored.edit().putBoolean(legacy, legacyValue).remove(modeKey).commit())
                assertRead(expected)
                assertFalse(stored.contains(modeKey))
            }

            for (legacyValue in listOf(true, false)) {
                assertTrue(stored.edit().putBoolean(legacy, legacyValue).remove(modeKey).commit())
                val preferences = WorkspacePreferences(observed)
                for (mode in WallpaperScroll.entries) {
                    preferences.wallpaperScroll = mode
                    assertEquals(mode.preferenceValue, stored.getString(modeKey, null))
                    assertEquals(legacyValue, stored.getBoolean(legacy, !legacyValue))
                    assertRead(mode)
                }
                assertTrue(stored.edit().putString(modeKey, "future-mode").commit())
                assertRead(if (legacyValue) WallpaperScroll.ON else WallpaperScroll.OFF)
            }
            assertTrue(stored.edit().remove(legacy).putString(modeKey, "future-mode").commit())
            assertRead(WallpaperScroll.ON)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
