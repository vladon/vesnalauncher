package dev.vladon.vesna.launcher.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class HomeButtonPreferencesTest {
    @Test
    fun unassignedGesturesAndDrawerSwipeUseDefaults() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "gesture-defaults-test-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(stored.all.isEmpty())
            val preferences = WorkspacePreferences(stored)
            assertEquals(GestureAction.NONE, preferences.gestureBinding(GestureId.SWIPE_UP))
            assertEquals(GestureAction.EXPAND_NOTIFICATIONS, preferences.gestureBinding(GestureId.SWIPE_DOWN))
            for (gesture in GestureId.ALL.filter { it != GestureId.SWIPE_UP && it != GestureId.SWIPE_DOWN }) {
                assertEquals(GestureAction.NONE, preferences.gestureBinding(gesture))
            }
            assertTrue(preferences.drawerOpensBySwipe)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun assistantUsesStablePreferenceValueForEveryHomeGesture() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "home-button-test-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertEquals("assistant", GestureAction.OPEN_ASSISTANT.preferenceValue)
            val preferences = WorkspacePreferences(stored)
            for (gesture in GestureId.ALL) {
                preferences.setGestureBinding(gesture, GestureAction.OPEN_ASSISTANT)
            }
            preferences.homeButtonBinding = GestureAction.OPEN_ASSISTANT

            val reloaded = WorkspacePreferences(stored)
            for (gesture in GestureId.ALL) {
                assertEquals("assistant", stored.getString(gesture.preferenceKey, null))
                assertEquals(GestureAction.OPEN_ASSISTANT, reloaded.gestureBinding(gesture))
            }
            assertEquals("assistant", stored.getString("gesture_home_button", null))
            assertEquals(GestureAction.OPEN_ASSISTANT, reloaded.homeButtonBinding)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun desktopPreviewsUsesStableValueForEveryGestureAndHomeButton() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "desktop-previews-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val preferences = WorkspacePreferences(stored)
            for (gesture in GestureId.ALL) preferences.setGestureBinding(gesture, GestureAction.DESKTOP_PREVIEWS)
            preferences.homeButtonBinding = GestureAction.DESKTOP_PREVIEWS
            val restored = WorkspacePreferences(stored)
            for (gesture in GestureId.ALL) {
                assertEquals("desktop_previews", stored.getString(gesture.preferenceKey, null))
                assertEquals(GestureAction.DESKTOP_PREVIEWS, restored.gestureBinding(gesture))
            }
            assertEquals("desktop_previews", stored.getString("gesture_home_button", null))
            assertEquals(GestureAction.DESKTOP_PREVIEWS, restored.homeButtonBinding)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun systemActionsUseStableValuesForEveryGestureAndHomeButton() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "home-button-test-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(stored.edit().putString("unrelated", "sentinel").commit())
            val preferences = WorkspacePreferences(stored)
            val actions = listOf(
                GestureAction.EXPAND_QUICK_SETTINGS to "quick_settings",
                GestureAction.RECENT_APPS to "recent_apps",
                GestureAction.SCREEN_LOCK to "screen_lock",
                GestureAction.TOGGLE_DOCK to "toggle_dock",
                GestureAction.TOGGLE_NOTIFICATION_BAR to "toggle_notification_bar",
            )
            for ((action, value) in actions) {
                for (gesture in GestureId.ALL) {
                    preferences.setGestureBinding(gesture, action)
                }
                preferences.homeButtonBinding = action

                val reloaded = WorkspacePreferences(stored)
                for (gesture in GestureId.ALL) {
                    assertEquals(value, stored.getString(gesture.preferenceKey, null))
                    assertEquals(action, reloaded.gestureBinding(gesture))
                }
                assertEquals(value, stored.getString("gesture_home_button", null))
                assertEquals(action, reloaded.homeButtonBinding)
                assertEquals("sentinel", stored.getString("unrelated", null))
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun defaultsAndStoredBindingsSurviveReloadWithoutReadWrites() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "home-button-test-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        var editCalls = 0
        val observed = object : SharedPreferences by stored {
            override fun edit(): SharedPreferences.Editor {
                editCalls++
                return stored.edit()
            }
        }
        val actionKey = "gesture_home_button"
        val scopeKey = "gesture_home_button_main_page_only"
        try {
            var preferences = WorkspacePreferences(observed)
            assertEquals(GestureAction.OPEN_SEARCH, preferences.homeButtonBinding)
            assertTrue(preferences.homeButtonMainPageOnly)
            assertTrue(stored.all.isEmpty())
            preferences = WorkspacePreferences(observed)
            assertEquals(GestureAction.OPEN_SEARCH, preferences.homeButtonBinding)
            assertTrue(preferences.homeButtonMainPageOnly)
            assertTrue(stored.all.isEmpty())

            assertEquals(0, editCalls)
            for (action in GestureAction.entries.filter { it != GestureAction.JUMP_TO_PAGE }) {
                preferences.homeButtonBinding = action
                preferences.homeButtonMainPageOnly = false
                val before = stored.all.toMap()
                val editsBeforeRead = editCalls
                val reloaded = WorkspacePreferences(observed)
                assertEquals(action, reloaded.homeButtonBinding)
                assertFalse(reloaded.homeButtonMainPageOnly)
                assertEquals(action.preferenceValue, stored.getString(actionKey, null))
                assertFalse(stored.getBoolean(scopeKey, true))
                assertEquals(before, stored.all)
                assertEquals(editsBeforeRead, editCalls)
            }

            assertTrue(stored.edit().putString(actionKey, "future-action").commit())
            val before = stored.all.toMap()
            val editsBeforeRead = editCalls
            val reloaded = WorkspacePreferences(observed)
            assertEquals(GestureAction.NONE, reloaded.homeButtonBinding)
            assertFalse(reloaded.homeButtonMainPageOnly)
            assertEquals(before, stored.all)
            assertEquals(editsBeforeRead, editCalls)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
