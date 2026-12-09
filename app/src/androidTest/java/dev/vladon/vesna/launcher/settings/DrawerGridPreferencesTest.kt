package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerGridPreferencesTest {
    private fun withPreferences(block: (Context, SharedPreferences) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "drawer-grid-${UUID.randomUUID()}"
        val raw = base.getSharedPreferences(name, Context.MODE_PRIVATE)
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = raw
        }
        try { block(context, raw) } finally { base.deleteSharedPreferences(name) }
    }

    @Test
    fun freshDefaultsRemainStableAfterAnUpgrade() = withPreferences { context, _ ->
        val fresh = DrawerPreferences(context) { false }
        assertEquals(DrawerGrid(6, 5, 5, 6), fresh.grid)
        assertEquals(6, fresh.grid!!.rows(false))
        assertEquals(5, fresh.grid!!.columns(false))
        assertEquals(5, fresh.grid!!.rows(true))
        assertEquals(6, fresh.grid!!.columns(true))
        assertEquals(fresh.grid, DrawerPreferences(context) { true }.grid)
    }

    @Test
    fun upgradeKeepsAutomaticGeometryUntilTheUserCommits() = withPreferences { context, raw ->
        raw.edit().putString("drawer_layout_mode", "paged").commit()
        val legacy = DrawerPreferences(context) { true }
        assertNull(legacy.grid)
        assertEquals(DrawerLayoutMode.PAGED, legacy.layoutMode)
        assertNull(DrawerPreferences(context) { false }.grid)
        val selected = DrawerGrid(1, 12, 12, 1)
        legacy.grid = selected
        assertEquals(selected, DrawerPreferences(context) { true }.grid)
        assertEquals(DrawerLayoutMode.PAGED, legacy.layoutMode)
    }

    @Test
    fun fourDimensionsCommitAsOnePreferenceAndInvalidValuesCannotBePersisted() = withPreferences { context, raw ->
        val preferences = DrawerPreferences(context) { false }
        val seen = mutableListOf<DrawerGrid?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == DrawerPreferences.GRID) seen.add(preferences.grid)
        }
        raw.registerOnSharedPreferenceChangeListener(listener)
        try {
            val selected = DrawerGrid(1, 12, 12, 1)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { preferences.grid = selected }
            assertEquals(listOf(selected), seen)
            assertEquals(selected, DrawerPreferences(context) { false }.grid)
            var rejected = false
            try { preferences.grid = selected.copy(portraitRows = 0) } catch (_: IllegalArgumentException) { rejected = true }
            assertTrue(rejected)
            assertEquals(selected, preferences.grid)
            raw.edit().putString(DrawerPreferences.GRID, "1,13,1,1").commit()
            assertNull(preferences.grid)
        } finally {
            raw.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
}
