package dev.vladon.vesna.launcher.ui

import android.os.Process
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerAppOverrideEntity
import dev.vladon.vesna.launcher.data.DrawerGroups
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
    fun drawerRenameBoundsSavedLabelsAndRejectsOversizedRestoredDrafts() {
        val key = AppKey("example.app", "Main", 3)
        val app = LauncherApp(key, "App")
        val target = PopupAppTarget(key, Process.myUserHandle(), 10001, "/example", 7, false)
        val label = "x".repeat(1024)
        val original = DrawerAppOverrideEntity(key.packageName, key.className, key.userSerial, label, null)
        val rename = HomeRename(
            -1, -1, null, key, app, label, RenameEditorState(label), null, null, 8,
            drawerTarget = target, drawerOriginal = original,
        )
        val restored = requireNotNull(HomeRename.fromBundle(rename.toBundle(), app, 9, target))
        assertEquals(label, restored.editor.draft.text.toString())
        assertEquals(original, restored.drawerOriginal)
        for (field in listOf("draft", "savedLabel", "drawerOriginalLabel")) {
            val bad = rename.toBundle().apply { putString(field, label + "x") }
            assertNull(HomeRename.fromBundle(bad, app, 9, target))
        }
        rename.editor.draft.edit { append("x") }
        assertTrue(rename.toBundle().isEmpty)
    }

    @Test
    fun drawerGroupDraftSurvivesSavedStateAndKeepsConflictChecks() {
        val key = AppKey("example.app", "example.app.Main", 3)
        val app = LauncherApp(key, "App")
        val target = PopupAppTarget(key, Process.myUserHandle(), 10001, "/example", 7, false)
        val choice = DrawerGroupChoice("new-group", "Group", tab = false, created = true, selected = true)
        val original = HomeRename(
            -1, -1, null, key, app, "App", RenameEditorState("Pending title"), null, null, 8,
            drawerTarget = target,
        ).apply {
            drawerGroups = DrawerGroupDraft(listOf(choice)).apply {
                mainInitialOverride = true
                mainTouched = true
                mainDesired = false
                title = "Another group"
                creating = true
                tab = true
                keep = true
                saving = true
            }
        }

        val restored = requireNotNull(HomeRename.fromBundle(original.toBundle(), app, 9, target))
        val draft = requireNotNull(restored.drawerGroups)
        assertEquals("Pending title", restored.editor.draft.text.toString())
        assertEquals(listOf(choice), draft.choices)
        assertEquals("Another group", draft.title)
        assertTrue(draft.creating)
        assertTrue(draft.tab)
        assertTrue(draft.keep)
        assertTrue(draft.saveFailed)
        assertFalse(draft.saving)
        assertNull(applyDrawerGroupDraft(
            DrawerGroups().withMainTabOverride(key, false), key, draft.choices,
            draft.mainTouched, draft.mainInitialOverride, draft.mainDesired,
        ))
        requireNotNull(original.drawerGroups).apply {
            saving = false
            saveFailed = true
            conflict = true
        }
        val conflicted = requireNotNull(HomeRename.fromBundle(original.toBundle(), app, 9, target)?.drawerGroups)
        assertTrue(conflicted.saveFailed)
        assertTrue(conflicted.conflict)
        assertEquals(listOf(choice), conflicted.choices)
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
