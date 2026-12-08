package dev.vladon.vesna.launcher.ui

import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.workspace.UnresolvedGestureState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeRenameStateTest {
    @Test
    fun savedStateRetainsThePlacementDraftAndPendingCropButRejectsAnotherPin() {
        val key = AppKey("example.app", "example.app.Main")
        val originalIcon = PinIconOverride.BuiltIn("clock").encode()
        val chosenIcon = PinIconOverride.BuiltIn("phone").encode()
        val app = LauncherApp(key, "App", pinIconOverride = originalIcon)
        val target = AppKey("example.target", "example.target.Main")
        val original = HomeRename(42, 3, 1, key, app, "App", RenameEditorState("New name"), target, null, 8).apply {
            iconOverride = chosenIcon
            iconStage = "crop"
            imageUri = "content://example.provider/one"
            cropZoom = 2f
            cropX = .25f
            cropY = .75f
            swipeTarget = null
            pickerDown = true
            pickerQuery = "target"
            pickerShowApps = true
            gestureFingerprint = "fingerprint"
            upUnavailable = true
            clearUnresolvedDown = true
        }
        val saved = original.toBundle()
        val restored = requireNotNull(HomeRename.fromBundle(saved, app, 9))
        assertEquals(42L, restored.pinId)
        assertEquals(3, restored.cell)
        assertEquals("New name", restored.editor.draft.text.toString())
        assertEquals(TextRange("New name".length), restored.editor.draft.selection)
        assertEquals(originalIcon, restored.originalIcon)
        assertEquals(chosenIcon, restored.iconOverride)
        assertEquals("crop", restored.iconStage)
        assertEquals(original.stageId, restored.stageId)
        assertEquals("content://example.provider/one", restored.imageUri)
        assertEquals(2f, restored.cropZoom, .001f)
        assertEquals(.25f, restored.cropX, .001f)
        assertEquals(.75f, restored.cropY, .001f)
        original.iconStage = "photo-disclosure"
        val restoredDisclosure = requireNotNull(HomeRename.fromBundle(original.toBundle(), app, 9))
        assertEquals("photo-disclosure", restoredDisclosure.iconStage)
        assertEquals(target, restored.originalTarget)
        assertNull(restored.swipeTarget)
        assertEquals(true, restored.pickerDown)
        assertEquals("target", restored.pickerQuery)
        assertTrue(restored.pickerShowApps)
        assertEquals("fingerprint", restored.gestureFingerprint)
        assertTrue(restored.upUnavailable)
        assertTrue(restored.clearUnresolvedDown)
        assertNull(restored.expectedGestures)
        original.pickerShowApps = false
        val restoredWithoutApps = requireNotNull(HomeRename.fromBundle(original.toBundle(), app, 9))
        assertEquals("target", restoredWithoutApps.pickerQuery)
        assertFalse(restoredWithoutApps.pickerShowApps)
        assertEquals(9L, restored.lockGeneration)
        assertNull(HomeRename.fromBundle(saved, LauncherApp(key.copy(userSerial = 10), "Work"), 9))
        val other = HomeRename(43, 4, 1, key, app, "App", RenameEditorState("App"), null, null, 9)
        assertNotEquals(original.stageId, other.stageId)
    }

    @Test
    fun unavailableSwipeIsClearedOnlyOnExplicitSelection() {
        val key = AppKey("example.app", "Main")
        val app = LauncherApp(key, "App")
        val draft = HomeRename(42, 3, 1, key, app, "App", RenameEditorState("App"), null, null, 0)
        draft.captureGestures(UnresolvedGestureState(true, true, false, "opaque"))
        assertTrue(draft.upUnavailable)
        assertTrue(draft.downUnavailable)

        draft.selectSwipe(false, null)
        assertFalse(draft.upUnavailable)
        assertTrue(draft.clearUnresolvedUp)
        assertTrue(draft.downUnavailable)

        draft.selectSwipe(false, AppKey("example.target", "Main"))
        assertFalse(draft.clearUnresolvedUp)
        assertTrue(draft.downUnavailable)
    }

    @Test
    fun restoringSavedActionRetainsSelectAll() {
        val key = AppKey("example.app", "example.app.Main", shortcutId = "action")
        val app = LauncherApp(key, "Action")
        val original = HomeRename(42, 3, 1, key, app, "Action", RenameEditorState("Action"), null, null, 8)

        val restored = requireNotNull(HomeRename.fromBundle(original.toBundle(), app, 9))

        assertEquals(TextRange(0, "Action".length), restored.editor.draft.selection)
    }
}
