package dev.vladon.vesna.launcher.ui

import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DRAWER_LABEL_MAX_CHARS
import dev.vladon.vesna.launcher.data.DrawerAppOverrideEntity
import dev.vladon.vesna.launcher.data.parsePinIconOverride
import dev.vladon.vesna.launcher.workspace.UnresolvedGestureState
import java.util.UUID

internal class HomeRename(
    val pinId: Long,
    val cell: Int,
    val pageId: Long?,
    val key: AppKey,
    val preview: LauncherApp,
    val savedLabel: String,
    val editor: RenameEditorState,
    val originalTarget: AppKey?,
    val originalDownTarget: AppKey?,
    val lockGeneration: Long,
    val originalIcon: String? = preview.pinIconOverride,
    var stageId: String = UUID.randomUUID().toString(),
    val folderId: Long? = null,
    val drawerTarget: PopupAppTarget? = null,
    val drawerOriginal: DrawerAppOverrideEntity? = null,
    val drawerEpoch: Long = 0L,
) {
    var expectedGestures: UnresolvedGestureState? = null
    var gestureFingerprint: String? = null
    var gestureRestorePending = false
    var upUnavailable by mutableStateOf(false)
    var downUnavailable by mutableStateOf(false)
    var clearUnresolvedUp by mutableStateOf(false)
    var clearUnresolvedDown by mutableStateOf(false)

    fun captureGestures(state: UnresolvedGestureState) {
        expectedGestures = state
        gestureFingerprint = state.fingerprint
        upUnavailable = state.up
        downUnavailable = state.down
    }

    fun selectSwipe(down: Boolean, target: AppKey?) {
        if (down) {
            swipeDownTarget = target
            downUnavailable = false
            clearUnresolvedDown = target == null && expectedGestures?.down == true
        } else {
            swipeTarget = target
            upUnavailable = false
            clearUnresolvedUp = target == null && expectedGestures?.up == true
        }
    }

    var swipeTarget by mutableStateOf(originalTarget)
    var swipeDownTarget by mutableStateOf(originalDownTarget)
    var pickerDown by mutableStateOf<Boolean?>(null)
    var drawerGroups by mutableStateOf<DrawerGroupDraft?>(null)
    var drawerConflict by mutableStateOf(false)
    var pickerQuery by mutableStateOf("")
    var pickerShowApps by mutableStateOf(false)
    var iconOverride by mutableStateOf(originalIcon)
    var previewIcon by mutableStateOf(preview.icon)
    var iconStage by mutableStateOf<String?>(null)
    var iconPack by mutableStateOf<String?>(null)
    var imageUri: String? = null
    var saveSucceeded = false
    var cropBitmap by mutableStateOf<Bitmap?>(null)
    var cropZoom by mutableStateOf(1f)
    var cropX by mutableStateOf(.5f)
    var cropY by mutableStateOf(.5f)

    fun toBundle(): Bundle = Bundle().apply {
        if (drawerTarget != null && !drawerLabelsFit(savedLabel, editor.draft.text, drawerOriginal?.customLabel)) return@apply
        putLong("id", pinId)
        putInt("cell", cell)
        pageId?.let { putLong("page", it) }
        folderId?.let { putLong("folder", it) }
        putBundle("key", key.toBundle())
        putString("savedLabel", savedLabel)
        putString("draft", editor.draft.text.toString())
        putBoolean("keyboard", editor.keyboardRequested)
        putBoolean("saveFailed", editor.saveFailed)
        putString("gestureFingerprint", gestureFingerprint)
        putBoolean("upUnavailable", upUnavailable)
        putBoolean("downUnavailable", downUnavailable)
        putBoolean("clearUnresolvedUp", clearUnresolvedUp)
        putBoolean("clearUnresolvedDown", clearUnresolvedDown)
        putBundle("originalUp", originalTarget?.toBundle())
        putBundle("originalDown", originalDownTarget?.toBundle())
        putBundle("up", swipeTarget?.toBundle())
        putBundle("down", swipeDownTarget?.toBundle())
        putInt("pickerDown", when (pickerDown) { true -> 1; false -> 0; null -> -1 })
        putString("pickerQuery", pickerQuery)
        putBoolean("pickerShowApps", pickerShowApps)
        putString("originalIcon", originalIcon)
        putString("icon", iconOverride)
        putString("stage", iconStage)
        putString("stageId", stageId)
        drawerTarget?.let {
            putBoolean("drawer", true)
            putLong("drawerEpoch", drawerEpoch)
            putString("drawerProcess", processToken)
            putInt("drawerUid", it.uid)
            putString("drawerSourceDir", it.sourceDir)
            putLong("drawerInstalled", it.firstInstallTime)
            putBoolean("drawerSystem", it.systemApp)
            putBoolean("drawerHadOverride", drawerOriginal != null)
            putString("drawerOriginalLabel", drawerOriginal?.customLabel)
        }
        putBundle("drawerGroups", drawerGroups?.toBundle())
        putBoolean("drawerConflict", drawerConflict)
        putString("pack", iconPack)
        putString("imageUri", imageUri)
        putFloat("zoom", cropZoom)
        putFloat("x", cropX)
        putFloat("y", cropY)
    }

    companion object {
        private val processToken = UUID.randomUUID().toString()

        private fun drawerLabelsFit(saved: String, draft: CharSequence, original: String?): Boolean =
            saved.length <= DRAWER_LABEL_MAX_CHARS && draft.length <= DRAWER_LABEL_MAX_CHARS &&
                (original == null || original.length <= DRAWER_LABEL_MAX_CHARS)

        private fun AppKey.toBundle(): Bundle = Bundle().apply {
            putString("package", packageName)
            putString("class", className)
            putLong("user", userSerial)
            putString("shortcut", shortcutId)
            putString("legacy", legacyId)
        }

        fun key(bundle: Bundle?): AppKey? {
            if (bundle == null) return null
            return AppKey(bundle.getString("package") ?: return null, bundle.getString("class") ?: return null,
                bundle.getLong("user"), bundle.getString("shortcut"), bundle.getString("legacy"))
        }

        fun fromBundle(bundle: Bundle, preview: LauncherApp, generation: Long, drawerTarget: PopupAppTarget? = null, drawerEpoch: Long = 0L): HomeRename? {
            if (!bundle.containsKey("id") || !bundle.containsKey("cell")) return null
            if (bundle.containsKey("page") && bundle.containsKey("folder")) return null
            val source = key(bundle.getBundle("key")) ?: return null
            if (source != preview.key) return null
            val originalIcon = bundle.getString("originalIcon")
            val icon = bundle.getString("icon")
            if ((originalIcon != null && parsePinIconOverride(originalIcon) == null) ||
                (icon != null && parsePinIconOverride(icon) == null)) return null
            val savedLabel = bundle.getString("savedLabel") ?: return null
            val draft = bundle.getString("draft") ?: return null
            val originalLabel = bundle.getString("drawerOriginalLabel")
            if (bundle.getBoolean("drawer")) {
                if (!drawerLabelsFit(savedLabel, draft, originalLabel)) return null
                if (drawerTarget == null || drawerTarget.key != source ||
                    drawerTarget.uid != bundle.getInt("drawerUid") ||
                    drawerTarget.sourceDir != bundle.getString("drawerSourceDir") ||
                    drawerTarget.firstInstallTime != bundle.getLong("drawerInstalled") ||
                    drawerTarget.systemApp != bundle.getBoolean("drawerSystem")) return null
            } else if (drawerTarget != null) return null
            val stageId = bundle.getString("stageId") ?: return null
            if (!(try { UUID.fromString(stageId).toString() == stageId } catch (_: IllegalArgumentException) { false })) return null
            val stage = bundle.getString("stage")
            if (stage != null && stage !in setOf("theme", "builtin", "pack", "document", "loading", "crop", "photo-disclosure")) return null
            fun value(name: String, default: Float, low: Float, high: Float): Float {
                val value = bundle.getFloat(name, default)
                return if (value.isFinite()) value.coerceIn(low, high) else default
            }
            return HomeRename(
                bundle.getLong("id"), bundle.getInt("cell"),
                if (bundle.containsKey("page")) bundle.getLong("page") else null,
                source, preview, savedLabel,
                RenameEditorState(
                    draft,
                    selectAll = source.shortcutId != null || source.legacyId != null,
                ),
                key(bundle.getBundle("originalUp")), key(bundle.getBundle("originalDown")), generation, originalIcon, stageId,
                if (bundle.containsKey("folder")) bundle.getLong("folder") else null,
                drawerTarget,
                if (bundle.getBoolean("drawerHadOverride")) DrawerAppOverrideEntity(
                    source.packageName, source.className, source.userSerial,
                    originalLabel, originalIcon,
                ) else null,
                if (bundle.getString("drawerProcess") == processToken) bundle.getLong("drawerEpoch") else drawerEpoch,
            ).apply {
                drawerGroups = bundle.getBundle("drawerGroups")?.let { DrawerGroupDraft.fromBundle(it) ?: return null }
                drawerConflict = bundle.getBoolean("drawerConflict")
                editor.keyboardRequested = bundle.getBoolean("keyboard")
                editor.saveFailed = bundle.getBoolean("saveFailed")
                gestureFingerprint = bundle.getString("gestureFingerprint")
                upUnavailable = bundle.getBoolean("upUnavailable")
                downUnavailable = bundle.getBoolean("downUnavailable")
                clearUnresolvedUp = bundle.getBoolean("clearUnresolvedUp")
                clearUnresolvedDown = bundle.getBoolean("clearUnresolvedDown")
                swipeTarget = key(bundle.getBundle("up"))
                swipeDownTarget = key(bundle.getBundle("down"))
                pickerDown = when (bundle.getInt("pickerDown", -1)) { 0 -> false; 1 -> true; else -> null }
                pickerQuery = bundle.getString("pickerQuery").orEmpty()
                pickerShowApps = bundle.getBoolean("pickerShowApps", pickerDown != null)
                iconOverride = icon
                iconStage = stage
                iconPack = bundle.getString("pack")
                imageUri = bundle.getString("imageUri")
                cropZoom = value("zoom", 1f, 1f, 4f)
                cropX = value("x", .5f, 0f, 1f)
                cropY = value("y", .5f, 0f, 1f)
            }
        }
    }
}
