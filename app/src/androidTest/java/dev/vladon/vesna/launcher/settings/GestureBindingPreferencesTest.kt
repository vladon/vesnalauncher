package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.isPersonalGestureSerial
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class GestureBindingPreferencesTest {
    @Test
    fun swipeDownNotificationHapticDefaultsOnAndPersistsWithoutChangingBindings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "swipe-down-haptic-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val preferences = WorkspacePreferences(stored)
            assertTrue(preferences.swipeDownNotificationsHapticEnabled)
            preferences.setGestureBinding(GestureId.SWIPE_DOWN, GestureAction.OPEN_SEARCH)
            preferences.swipeDownNotificationsHapticEnabled = false

            val recreated = WorkspacePreferences(stored)
            assertFalse(recreated.swipeDownNotificationsHapticEnabled)
            assertEquals(GestureAction.OPEN_SEARCH, recreated.gestureBinding(GestureId.SWIPE_DOWN))
            recreated.setGestureBinding(GestureId.SWIPE_DOWN, GestureAction.EXPAND_NOTIFICATIONS)
            assertFalse(recreated.swipeDownNotificationsHapticEnabled)
            recreated.swipeDownNotificationsHapticEnabled = true

            val recreatedAgain = WorkspacePreferences(stored)
            assertTrue(recreatedAgain.swipeDownNotificationsHapticEnabled)
            assertEquals(GestureAction.EXPAND_NOTIFICATIONS, recreatedAgain.gestureBinding(GestureId.SWIPE_DOWN))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun targetsSurviveRecreationButAllIdentitiesStayOutOfPersonalBackup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "gesture-binding-${UUID.randomUUID()}"
        val protectedName = "$name-protected"
        val restoredName = "$name-restored"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val protected = context.getSharedPreferences(protectedName, Context.MODE_PRIVATE)
        val restored = context.getSharedPreferences(restoredName, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored, protected)
        val personal = AppKey("personal.example", "personal.example.Main")
        val shortcut = personal.copy(shortcutId = "published-action")
        val work = AppKey("private.work.example", "private.work.example.Main", 42, "sensitive-action")
        try {
            assertTrue(preferences.setTargetBinding(null, personal, preferences.homeButtonBindingValue()))
            assertTrue(preferences.setTargetBinding(GestureId.DOUBLE_TAP, shortcut, preferences.gestureBindingValue(GestureId.DOUBLE_TAP)))
            assertTrue(preferences.setTargetBinding(GestureId.SWIPE_UP, work, preferences.gestureBindingValue(GestureId.SWIPE_UP)))

            val recreated = WorkspacePreferences(stored, protected)
            assertEquals(personal, recreated.homeButtonBindingValue().target)
            assertEquals(shortcut, recreated.gestureBindingValue(GestureId.DOUBLE_TAP).target)
            assertEquals(work, recreated.gestureBindingValue(GestureId.SWIPE_UP).target)
            val backedUp = stored.all.toString()
            assertFalse(backedUp.contains(personal.packageName))
            assertFalse(backedUp.contains(personal.className))
            assertFalse(backedUp.contains(shortcut.shortcutId!!))
            assertFalse(backedUp.contains(work.packageName))
            assertFalse(backedUp.contains(work.className))
            assertFalse(backedUp.contains(work.shortcutId!!))
            val edit = restored.edit()
            for ((key, value) in stored.all) if (value is String) edit.putString(key, value)
            assertTrue(edit.commit())

            val afterBackup = WorkspacePreferences(restored)
            assertTrue(afterBackup.homeButtonBindingValue().isTarget)
            assertNull(afterBackup.homeButtonBindingValue().target)
            assertTrue(afterBackup.gestureBindingValue(GestureId.DOUBLE_TAP).isTarget)
            assertNull(afterBackup.gestureBindingValue(GestureId.DOUBLE_TAP).target)
            val missingWork = afterBackup.gestureBindingValue(GestureId.SWIPE_UP)
            assertTrue(missingWork.isTarget)
            assertTrue(missingWork.isAssigned)
            assertNull(missingWork.target)
            assertTrue(missingWork.sameSelectionAs(recreated.gestureBindingValue(GestureId.SWIPE_UP)))
            assertTrue(afterBackup.hasUnresolvedLegacyGestureTargets())
            assertFalse(recreated.hasUnresolvedLegacyGestureTargets())
        } finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences(protectedName)
            context.deleteSharedPreferences(restoredName)
        }
    }

    @Test
    fun malformedTargetsNeverBecomeAProfileFallbackAndStaleSelectionsAreRejected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "gesture-stale-${UUID.randomUUID()}"
        val protectedName = "$name-protected"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val protected = context.getSharedPreferences(protectedName, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored, protected)
        try {
            val expected = preferences.gestureBindingValue(GestureId.SWIPE_UP)
            preferences.setGestureBinding(GestureId.SWIPE_UP, GestureAction.OPEN_DRAWER)
            assertFalse(preferences.setTargetBinding(GestureId.SWIPE_UP, AppKey("app", "app.Main"), expected))
            assertEquals(GestureAction.OPEN_DRAWER, preferences.gestureBinding(GestureId.SWIPE_UP))

            val invalid = "target:personal:{\"kind\":\"app\",\"package\":\"work.package\",\"class\":\"work.Main\",\"user\":42}"
            assertTrue(stored.edit().putString(GestureId.SWIPE_UP.preferenceKey, invalid).commit())
            val parsed = preferences.gestureBindingValue(GestureId.SWIPE_UP)
            assertTrue(parsed.isAssigned)
            assertTrue(parsed.isTarget)
            assertNull(parsed.target)
            val target = PageTarget(UUID.randomUUID().toString(), 7)
            val readerWithoutProtectedStore = WorkspacePreferences(stored)
            assertTrue(readerWithoutProtectedStore.setJumpPageBinding(GestureId.SWIPE_UP, target, parsed))
            assertEquals(target, preferences.gestureBindingValue(GestureId.SWIPE_UP).pageTarget)
        } finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences(protectedName)
        }
    }

    @Test
    fun failedWritesRestoreThePreviousBindingAndDoNotLeaveProtectedTargets() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "gesture-write-failure-${UUID.randomUUID()}"
        val protectedName = "$name-protected"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val protected = context.getSharedPreferences(protectedName, Context.MODE_PRIVATE)
        fun failing(prefs: SharedPreferences): SharedPreferences = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor {
                val editor = prefs.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                        editor.putString(key, value)
                        return this
                    }
                    override fun remove(key: String?): SharedPreferences.Editor {
                        editor.remove(key)
                        return this
                    }
                    override fun commit(): Boolean {
                        editor.apply()
                        return false
                    }
                }
            }
        }
        try {
            assertTrue(stored.edit().putString(WorkspacePreferences.HOME_BUTTON_ACTION, GestureAction.OPEN_SEARCH.preferenceValue).commit())
            val failingMain = WorkspacePreferences(failing(stored), protected)
            val before = failingMain.homeButtonBindingValue()
            assertFalse(failingMain.setActionBinding(null, GestureAction.OPEN_DRAWER, before))
            assertEquals(before, WorkspacePreferences(stored, protected).homeButtonBindingValue())

            val failingProtected = WorkspacePreferences(stored, failing(protected))
            val work = AppKey("private.example", "private.example.Main", 42)
            assertFalse(failingProtected.setTargetBinding(null, work, failingProtected.homeButtonBindingValue()))
            assertEquals(before, WorkspacePreferences(stored, protected).homeButtonBindingValue())
            assertTrue(protected.all.isEmpty())
            val legacy = "target:personal:{\"kind\":\"shortcut\",\"package\":\"private.example\",\"class\":\"private.Main\",\"user\":0,\"id\":\"conversation\"}"
            assertTrue(stored.edit().putString(GestureId.DOUBLE_TAP.preferenceKey, legacy).commit())
            try {
                failingProtected.requireBackupSafe()
                fail("Backup must fail if the protected target could not be saved")
            } catch (_: IllegalStateException) {
            }
            assertEquals(legacy, stored.getString(GestureId.DOUBLE_TAP.preferenceKey, null))
            assertTrue(protected.all.isEmpty())
            try {
                failingMain.requireBackupSafe()
                fail("Backup must fail if the public binding could not be replaced")
            } catch (_: IllegalStateException) {
            }
            assertEquals(legacy, stored.getString(GestureId.DOUBLE_TAP.preferenceKey, null))
            assertTrue(protected.all.values.any { it == "quarantined:$legacy" })
            val protectedBeforeRetry = protected.all.toMap()
            WorkspacePreferences(stored, protected).requireBackupSafe()
            assertEquals(protectedBeforeRetry, protected.all)
            assertFalse(stored.all.toString().contains("conversation"))
            assertTrue(protected.all.values.any { it == "quarantined:$legacy" })
        } finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences(protectedName)
        }
    }

    @Test
    fun freshDefaultsAreSeededOnceWithoutChangingUpgradesOrRestores() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val freshName = "gesture-fresh-${UUID.randomUUID()}"
        val upgradedName = "gesture-upgraded-${UUID.randomUUID()}"
        val restoredName = "gesture-restored-${UUID.randomUUID()}"
        val freshStore = context.getSharedPreferences(freshName, Context.MODE_PRIVATE)
        val upgradedStore = context.getSharedPreferences(upgradedName, Context.MODE_PRIVATE)
        val restoredStore = context.getSharedPreferences(restoredName, Context.MODE_PRIVATE)
        try {
            val fresh = WorkspacePreferences(freshStore)
            fresh.initializeDefaults(false)
            assertEquals(GestureAction.OPEN_SETTINGS, fresh.gestureBinding(GestureId.TWO_FINGER_SWIPE_UP))
            assertEquals(GestureAction.OPEN_SEARCH, fresh.gestureBinding(GestureId.TWO_FINGER_SWIPE_DOWN))
            assertEquals(GestureAction.DESKTOP_PREVIEWS, fresh.gestureBinding(GestureId.PINCH_IN))
            assertEquals(GestureAction.RECENT_APPS, fresh.gestureBinding(GestureId.PINCH_OUT))
            fresh.setGestureBinding(GestureId.PINCH_IN, GestureAction.NONE)
            WorkspacePreferences(freshStore).initializeDefaults(true)
            assertEquals(GestureAction.NONE, WorkspacePreferences(freshStore).gestureBinding(GestureId.PINCH_IN))

            val upgraded = WorkspacePreferences(upgradedStore)
            upgraded.initializeDefaults(true)
            assertEquals(GestureAction.NONE, upgraded.gestureBinding(GestureId.TWO_FINGER_SWIPE_UP))
            assertEquals(GestureAction.NONE, upgraded.gestureBinding(GestureId.PINCH_OUT))
            WorkspacePreferences(upgradedStore).initializeDefaults(false)
            assertEquals(GestureAction.NONE, upgraded.gestureBinding(GestureId.TWO_FINGER_SWIPE_DOWN))

            assertTrue(restoredStore.edit().putString(GestureId.PINCH_IN.preferenceKey, GestureAction.OPEN_DRAWER.preferenceValue).commit())
            val restored = WorkspacePreferences(restoredStore)
            restored.initializeDefaults(false)
            assertEquals(GestureAction.OPEN_DRAWER, restored.gestureBinding(GestureId.PINCH_IN))
            assertEquals(GestureAction.NONE, restored.gestureBinding(GestureId.PINCH_OUT))
        } finally {
            context.deleteSharedPreferences(freshName)
            context.deleteSharedPreferences(upgradedName)
            context.deleteSharedPreferences(restoredName)
        }
    }

    @Test
    fun everyGesturePersistsActionsAppsShortcutsAndPageTargets() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "gesture-all-targets-${UUID.randomUUID()}"
        val protectedName = "$name-protected"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val protected = context.getSharedPreferences(protectedName, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored, protected)
        val app = AppKey("catalog.example", "catalog.example.Main")
        val shortcut = app.copy(shortcutId = "shortcut")
        val page = PageTarget(UUID.randomUUID().toString(), 42)
        try {
            for (gesture in GestureId.ALL) {
                assertTrue(preferences.setActionBinding(gesture, GestureAction.OPEN_SEARCH, preferences.gestureBindingValue(gesture)))
                assertEquals(GestureAction.OPEN_SEARCH, WorkspacePreferences(stored, protected).gestureBinding(gesture))
                assertTrue(preferences.setTargetBinding(gesture, app, preferences.gestureBindingValue(gesture)))
                assertEquals(app, WorkspacePreferences(stored, protected).gestureBindingValue(gesture).target)
                assertTrue(preferences.setTargetBinding(gesture, shortcut, preferences.gestureBindingValue(gesture)))
                assertEquals(shortcut, WorkspacePreferences(stored, protected).gestureBindingValue(gesture).target)
                assertTrue(preferences.setJumpPageBinding(gesture, page, preferences.gestureBindingValue(gesture)))
                assertEquals(page, WorkspacePreferences(stored, protected).gestureBindingValue(gesture).pageTarget)
                assertTrue(preferences.setActionBinding(gesture, GestureAction.NONE, preferences.gestureBindingValue(gesture)))
                assertFalse(WorkspacePreferences(stored, protected).gestureBindingValue(gesture).isAssigned)
            }
        } finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences(protectedName)
        }
    }

    @Test
    fun legacyInlineTargetsAreQuarantinedAndMigrationIsIdempotent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "gesture-migration-${UUID.randomUUID()}"
        val protectedName = "$name-protected"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val protected = context.getSharedPreferences(protectedName, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored, protected)
        val legacy = "target:personal:{\"kind\":\"shortcut\",\"package\":\"chat.example\",\"class\":\"chat.Main\",\"user\":0,\"id\":\"conversation-123\"}"
        val legacyWorkToken = "target:work:${UUID.randomUUID()}"
        val workJson = "{\"kind\":\"app\",\"package\":\"work.example\",\"class\":\"work.Main\",\"user\":42}"
        val unknown = "target:unexpected:private-identity"
        val unknownAction = "unrecognized-private-binding"
        try {
            assertTrue(protected.edit().putString(legacyWorkToken, workJson).commit())
            assertTrue(stored.edit()
                .putString(WorkspacePreferences.HOME_BUTTON_ACTION, legacy)
                .putString(GestureId.SWIPE_UP.preferenceKey, legacyWorkToken)
                .putString(GestureId.DOUBLE_TAP.preferenceKey, unknown)
                .putString(GestureId.PINCH_IN.preferenceKey, GestureAction.OPEN_DRAWER.preferenceValue)
                .putString(GestureId.PINCH_OUT.preferenceKey, unknownAction)
                .commit())
            preferences.requireBackupSafe()
            val publicValues = stored.all.toString()
            assertFalse(publicValues.contains("chat.example"))
            assertFalse(publicValues.contains("conversation-123"))
            assertFalse(publicValues.contains("work.example"))
            assertFalse(publicValues.contains("private-identity"))
            assertTrue(preferences.homeButtonBindingValue().isTarget)
            assertNull(preferences.homeButtonBindingValue().target)
            assertEquals(AppKey("work.example", "work.Main", 42), preferences.gestureBindingValue(GestureId.SWIPE_UP).target)
            assertNull(preferences.gestureBindingValue(GestureId.DOUBLE_TAP).target)
            assertEquals(GestureAction.OPEN_DRAWER, preferences.gestureBinding(GestureId.PINCH_IN))
            assertTrue(protected.all.values.any { it == "quarantined:$legacy" })
            assertTrue(protected.all.values.any { it == "quarantined:$unknown" })
            assertTrue(protected.all.values.any { it == "quarantined:$unknownAction" })
            assertTrue(preferences.gestureBindingValue(GestureId.PINCH_OUT).isTarget)

            val publicSnapshot = stored.all.toMap()
            val protectedSnapshot = protected.all.toMap()
            preferences.requireBackupSafe()
            assertEquals(publicSnapshot, stored.all)
            assertEquals(protectedSnapshot, protected.all)
            assertTrue(preferences.hasUnresolvedLegacyGestureTargets())
            assertTrue(preferences.setActionBinding(null, GestureAction.OPEN_SEARCH, preferences.homeButtonBindingValue()))
            assertTrue(preferences.setActionBinding(GestureId.DOUBLE_TAP, GestureAction.NONE, preferences.gestureBindingValue(GestureId.DOUBLE_TAP)))
            assertTrue(preferences.setActionBinding(GestureId.PINCH_OUT, GestureAction.NONE, preferences.gestureBindingValue(GestureId.PINCH_OUT)))
            assertFalse(preferences.hasUnresolvedLegacyGestureTargets())
        } finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences(protectedName)
        }
    }

    @Test
    fun personalSerialRequiresTheCurrentNonProfileUserAndAvailableServices() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val users = context.getSystemService(UserManager::class.java)
        val current = users.getSerialNumberForUser(Process.myUserHandle())
        val expected = current >= 0 && users.getUserForSerialNumber(current) == Process.myUserHandle() &&
            if (Build.VERSION.SDK_INT >= 33) !users.isProfile else users.isSystemUser
        assertEquals(expected, isPersonalGestureSerial(context, current))
        assertFalse(isPersonalGestureSerial(context, -1))
        assertFalse(isPersonalGestureSerial(context, if (current == 0L) 1L else 0L))
        val unavailable = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.USER_SERVICE) null else super.getSystemService(name)
        }
        val denied = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.USER_SERVICE) throw SecurityException("denied") else super.getSystemService(name)
        }
        val failed = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.USER_SERVICE) throw IllegalStateException("unavailable") else super.getSystemService(name)
        }
        assertFalse(isPersonalGestureSerial(unavailable, current))
        assertFalse(isPersonalGestureSerial(denied, current))
        assertFalse(isPersonalGestureSerial(failed, current))
    }

    @Test
    fun protectedTargetsAreExcludedFromCloudAndDeviceTransfer() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        fun preferenceAllowlist(id: Int): Map<String, Set<String>> {
            val paths = mutableMapOf<String, MutableSet<String>>()
            resources.getXml(id).use { parser ->
                var section = ""
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != XmlPullParser.START_TAG) continue
                    when (parser.name) {
                        "full-backup-content", "cloud-backup", "device-transfer" -> section = parser.name
                        "include" -> if (parser.getAttributeValue(null, "domain") == "sharedpref") {
                            paths.getOrPut(section) { mutableSetOf() }
                                .add(parser.getAttributeValue(null, "path").orEmpty())
                        }
                    }
                }
            }
            return paths
        }
        val allowed = setOf("vesna_launcher.xml")
        assertEquals(mapOf("full-backup-content" to allowed), preferenceAllowlist(R.xml.backup_rules))
        assertEquals(
            mapOf("cloud-backup" to allowed, "device-transfer" to allowed),
            preferenceAllowlist(R.xml.data_extraction_rules),
        )
    }
}
