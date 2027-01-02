package dev.vladon.vesna.launcher.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.TextRange
import org.json.JSONException
import android.app.KeyguardManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.content.ContextCompat
import android.content.ClipData
import android.content.ClipDescription
import android.content.ComponentName
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import java.io.IOException
import java.util.Base64
import java.lang.ref.WeakReference
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.SearchWidgetProvider
import dev.vladon.vesna.launcher.workspace.ShortcutDragSource
import dev.vladon.vesna.launcher.workspace.DockOrdering
import dev.vladon.vesna.launcher.settings.AutoThemeLocation
import dev.vladon.vesna.launcher.settings.AnimationPolicy
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.DRAWER_LABEL_MAX_CHARS
import dev.vladon.vesna.launcher.data.DrawerAppOverrideEntity
import dev.vladon.vesna.launcher.data.PIN_ICON_MAX_TOTAL_CHARS
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.data.pollLegacyProfileAccess
import dev.vladon.vesna.launcher.data.parsePinIconOverride
import dev.vladon.vesna.launcher.platform.PinIconArtwork
import dev.vladon.vesna.launcher.platform.stagePinIcon
import dev.vladon.vesna.launcher.platform.cleanupPinIconStages
import dev.vladon.vesna.launcher.platform.decodeStagedPinIcon
import dev.vladon.vesna.launcher.platform.deletePinIconStage
import dev.vladon.vesna.launcher.platform.pinIconStageFile
import dev.vladon.vesna.launcher.platform.croppedPinIcon
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.accessibilityservice.AccessibilityService
import android.app.WallpaperManager
import dev.vladon.vesna.launcher.accessibility.GestureAccessibilityService
import dev.vladon.vesna.launcher.accessibility.SystemGestureResult
import dev.vladon.vesna.launcher.accessibility.performSystemGestureAction
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.IntentSender
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.UserManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.SurfaceControl
import android.view.ViewTreeObserver
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.Canvas
import android.graphics.drawable.DrawableWrapper
import android.hardware.display.DisplayManager
import android.view.Surface
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.room.withTransaction
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.readableStyleColor
import dev.vladon.vesna.launcher.settings.homeLabelReferenceBackground
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.CustomIconShape
import dev.vladon.vesna.launcher.settings.DockBackgroundStyle
import dev.vladon.vesna.launcher.settings.DockPreferences
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.DrawerOpening
import dev.vladon.vesna.launcher.settings.EXTRA_CARDS_FROM_SETTINGS
import dev.vladon.vesna.launcher.settings.EXTRA_FEED_OVERFLOW_ORIGIN
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.FirstRunSetup
import dev.vladon.vesna.launcher.settings.PopupMenuPreferences
import dev.vladon.vesna.launcher.settings.HomeOrientation
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureBinding
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.launchHomeGoogleSearch
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.LabelFontScale
import dev.vladon.vesna.launcher.settings.PageTransition
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.platform.canPinScreen
import dev.vladon.vesna.launcher.settings.IconShapeMode
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.ResolvedPalette
import dev.vladon.vesna.launcher.settings.installPalette
import dev.vladon.vesna.launcher.settings.loadPalette
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.ThemeTimeObserver
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.settings.WallpaperScroll
import dev.vladon.vesna.launcher.workspace.AppActionPinResult
import dev.vladon.vesna.launcher.workspace.WorkspaceItem
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.ConfiguredShortcutAnchor
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockIdentity
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.DockPlacementExpectation
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.FolderRenameAccess
import dev.vladon.vesna.launcher.workspace.FolderSelectionMember
import dev.vladon.vesna.launcher.workspace.FolderSelectionSnapshot
import dev.vladon.vesna.launcher.workspace.FolderRemovalResult
import dev.vladon.vesna.launcher.workspace.FolderRestoreResult
import dev.vladon.vesna.launcher.workspace.LauncherMessage
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
import dev.vladon.vesna.launcher.workspace.NEW_WORKSPACE_PAGE_PREVIEW_ID
import dev.vladon.vesna.launcher.workspace.PageMoveOptions
import dev.vladon.vesna.launcher.workspace.WorkspacePosition
import dev.vladon.vesna.launcher.workspace.WorkspacePageVisuals
import dev.vladon.vesna.launcher.workspace.SubgridPreview
import dev.vladon.vesna.launcher.workspace.SubgridLayoutToken
import dev.vladon.vesna.launcher.workspace.WorkspaceRepository.SubgridFolderDropSource
import dev.vladon.vesna.launcher.workspace.WorkspaceRepository.FolderDropSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import dev.vladon.vesna.launcher.notifications.NotificationBadges
import dev.vladon.vesna.launcher.notifications.addBadgeNotifications
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

private const val WIDGET_RECONFIGURE_REQUEST = 12918
private const val WIDGET_CONFIGURE_SENDER_BRIDGE = -12917
private const val FEED_WIDGET_CONFIGURE_SENDER_BRIDGE = -12916
private const val FEED_WIDGET_PENDING_STATE = "feed_widget_pending"
private const val DRAWER_OPEN_STATE = "drawer_open"
private const val WIDGET_OPERATION_STATE = "widget_operation"
private const val WIDGET_PHASE_STATE = "widget_phase"
private const val FEED_OPEN_STATE = "feed_open_state"
private const val FEED_RETURN_FOCUS_STATE = "feed_return_focus"
private const val DRAG_PAGE_EDGE_DP = 32
private const val DRAG_PAGE_DWELL_MS = 650L
internal const val LANDSCAPE_SEARCH_SURFACE_INSET_DP = 2
internal const val LANDSCAPE_SEARCH_INNER_GAP_DP = 31
internal const val LANDSCAPE_SEARCH_OUTER_GAP_DP = 39
private class DrawerEditRevoked : IllegalStateException()

internal fun LauncherApp.withDrawerLabel(context: Context, customLabel: String?): LauncherApp {
    if (customLabel == null) return this
    // In the unedited catalogue only legacy Other profile entries carry a canonical label.
    val visible = if (canonicalLabel == null) customLabel
        else context.getString(R.string.drawer_other_profile_app_label, customLabel)
    return withVisibleLabel(visible)
}

internal data class PagePrivacySnapshot(val bitmap: Bitmap, val sensitive: Boolean)

/** Checks every descendant, including detached and currently invisible views. */
internal fun pageTreeHasSensitiveContent(view: View): Boolean {
    if (Build.VERSION.SDK_INT < 35) return false
    if (view is WidgetCellView || view is android.appwidget.AppWidgetHostView || PagePrivacyApi35.isSensitive(view)) return true
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            if (pageTreeHasSensitiveContent(view.getChildAt(index))) return true
        }
    }
    return false
}

internal fun capturePagePrivacySnapshot(view: View, containsWidget: Boolean): PagePrivacySnapshot {
    var sensitive = Build.VERSION.SDK_INT >= 35 && (containsWidget || pageTreeHasSensitiveContent(view))
    val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    view.draw(Canvas(bitmap))
    sensitive = sensitive || pageTreeHasSensitiveContent(view)
    return PagePrivacySnapshot(bitmap, sensitive)
}

internal class PagePrivacyFrameFence(private val complete: () -> Unit) {
    private var frameCommitted = false
    private var transactionCommitted = false
    private var completed = false

    fun onFrameCommitted() {
        frameCommitted = true
        completeIfReady()
    }

    fun onTransactionCommitted() {
        transactionCommitted = true
        completeIfReady()
    }

    private fun completeIfReady() {
        if (!completed && frameCommitted && transactionCommitted) {
            completed = true
            complete()
        }
    }
}

private fun afterProtectedPageFrame(view: View, complete: () -> Unit): Boolean =
    Build.VERSION.SDK_INT >= 35 && PagePrivacyApi35.afterFrame(view, complete)

@androidx.annotation.RequiresApi(35)
private object PagePrivacyApi35 {
    fun isSensitive(view: View): Boolean = view.isContentSensitive

    fun setSensitive(view: View, sensitive: Boolean) {
        view.contentSensitivity = if (sensitive) View.CONTENT_SENSITIVITY_SENSITIVE
            else View.CONTENT_SENSITIVITY_NOT_SENSITIVE
    }

    fun afterFrame(view: View, complete: () -> Unit): Boolean {
        if (!view.isAttachedToWindow || !view.isHardwareAccelerated) return false
        val surface = view.rootSurfaceControl ?: return false
        val observer = view.viewTreeObserver
        if (!observer.isAlive) return false
        val fence = PagePrivacyFrameFence(complete)
        val transaction = try {
            SurfaceControl.Transaction()
        } catch (error: RuntimeException) {
            return false
        }
        var transactionClosed = false
        fun closeTransaction() {
            if (!transactionClosed) {
                transactionClosed = true
                transaction.close()
            }
        }
        val frameCallback = Runnable {
            fence.onFrameCommitted()
        }
        return try {
            observer.registerFrameCommitCallback(frameCallback)
            transaction.addTransactionCommittedListener(view.context.mainExecutor) {
                closeTransaction()
                fence.onTransactionCommitted()
            }
            if (!surface.applyTransactionOnDraw(transaction)) {
                observer.unregisterFrameCommitCallback(frameCallback)
                closeTransaction()
                false
            } else {
                view.invalidate()
                true
            }
        } catch (error: RuntimeException) {
            if (observer.isAlive) observer.unregisterFrameCommitCallback(frameCallback)
            closeTransaction()
            false
        }
    }
}

/** Keeps old snapshot pixels protected until the replacement frame is committed. */
internal class PageSnapshotPrivacyGuard(
    private val host: FrameLayout,
    private val afterFrame: (View, () -> Unit) -> Boolean = ::afterProtectedPageFrame,
) {
    internal val marker: View? = if (Build.VERSION.SDK_INT >= 35) {
        View(host.context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            PagePrivacyApi35.setSensitive(this, false)
        }
    } else null
    private var sensitiveShown = false
    private var retired = false
    private var waiting = false
    private var generation = 0
    private var observedTree: ViewTreeObserver? = null
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        scheduleRetirement()
        true
    }
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            if (retired) scheduleRetirement()
        }
        override fun onViewDetachedFromWindow(view: View) {
            generation++
            waiting = false
            stopObserving()
        }
    }

    init {
        marker?.let {
            it.addOnAttachStateChangeListener(attachListener)
            host.addView(it, 0, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
        }
    }

    fun initialize(view: ImageView) {
        if (Build.VERSION.SDK_INT >= 35) PagePrivacyApi35.setSensitive(view, true)
    }

    fun show(view: ImageView, snapshot: PagePrivacySnapshot?) {
        if (Build.VERSION.SDK_INT >= 35) {
            val sensitive = snapshot?.sensitive == true
            if (sensitive) sensitiveShown = true
            marker?.let { PagePrivacyApi35.setSensitive(it, sensitiveShown) }
            PagePrivacyApi35.setSensitive(view, sensitive)
        }
        view.setImageBitmap(snapshot?.bitmap)
    }

    fun observeLiveContent(root: View, extra: View?, outgoing: ImageView, incoming: ImageView) {
        if (Build.VERSION.SDK_INT < 35 || sensitiveShown) return
        if (pageTreeHasSensitiveContent(root) || extra != null && pageTreeHasSensitiveContent(extra)) {
            sensitiveShown = true
            marker?.let { PagePrivacyApi35.setSensitive(it, true) }
            PagePrivacyApi35.setSensitive(outgoing, true)
            PagePrivacyApi35.setSensitive(incoming, true)
        }
    }

    fun retire() {
        if (retired) return
        retired = true
        val view = marker ?: return
        if (!sensitiveShown) {
            removeMarker(view)
        } else {
            scheduleRetirement()
        }
    }

    private fun scheduleRetirement() {
        val view = marker ?: return
        if (!retired || waiting || view.parent !== host) return
        val current = ++generation
        waiting = true
        if (afterFrame(view) {
                if (retired && waiting && generation == current) removeMarker(view)
            }
        ) {
            stopObserving()
        } else {
            waiting = false
            if (view.isAttachedToWindow) {
                val tree = view.viewTreeObserver
                if (tree.isAlive && observedTree !== tree) {
                    stopObserving()
                    observedTree = tree
                    tree.addOnPreDrawListener(preDraw)
                }
            }
        }
    }

    private fun stopObserving() {
        observedTree?.let { if (it.isAlive) it.removeOnPreDrawListener(preDraw) }
        observedTree = null
    }

    private fun removeMarker(view: View) {
        generation++
        waiting = false
        stopObserving()
        view.removeOnAttachStateChangeListener(attachListener)
        if (view.parent === host) host.removeView(view)
    }
}

internal fun workspaceWallpaperOffset(
    pages: List<Long>, original: Long, target: Long?, progress: Float, rtl: Boolean, mode: WallpaperScroll,
): Float {
    if (mode == WallpaperScroll.OFF || pages.size < 2) return 0.5f
    val from = pages.indexOf(original)
    if (from < 0) return 0.5f
    val targetIndex = if (target == null) -1 else pages.indexOf(target)
    val to = if (targetIndex < 0) from else targetIndex
    val position = (from + (to - from) * progress.coerceIn(0f, 1f)) / (pages.size - 1)
    val offset = if (rtl) 1f - position else position
    return if (mode == WallpaperScroll.REVERSE) 1f - offset else offset
}

private fun resetWorkspacePageTransform(view: View, width: Float, centerY: Float) {
    view.translationX = 0f
    view.translationY = 0f
    view.scaleX = 1f
    view.scaleY = 1f
    view.rotationX = 0f
    view.rotationY = 0f
    view.alpha = 1f
    view.pivotX = width / 2f
    view.pivotY = centerY
}

/** Both interactive movement and release use the same page geometry. */
internal fun applyWorkspacePageEffect(
    effect: PageTransition, progress: Float, direction: Int, width: Float, contentCenterY: Float,
    outgoing: View, incoming: View,
) {
    val p = progress.coerceIn(0f, 1f)
    val sign = direction.toFloat()
    resetWorkspacePageTransform(outgoing, width, contentCenterY)
    resetWorkspacePageTransform(incoming, width, contentCenterY)
    outgoing.translationX = sign * width * p
    incoming.translationX = sign * width * (p - 1f)
    when (effect) {
        PageTransition.NONE, PageTransition.SIMPLE -> Unit
        PageTransition.CUBE -> {
            outgoing.pivotX = if (direction < 0) width else 0f
            incoming.pivotX = if (direction < 0) 0f else width
            outgoing.rotationY = -sign * 90f * p
            incoming.rotationY = sign * 90f * (1f - p)
        }
        PageTransition.CARD_STACK -> {
            incoming.translationX = 0f
            incoming.scaleX = 0.8f + 0.2f * p
            incoming.scaleY = incoming.scaleX
            incoming.alpha = p
        }
        PageTransition.TABLET -> {
            outgoing.rotationY = -sign * 30f * p
            incoming.rotationY = sign * 30f * (1f - p)
        }
        PageTransition.REVOLVING_DOOR -> {
            outgoing.translationX = 0f
            incoming.translationX = 0f
            outgoing.rotationY = -sign * 90f * p
            incoming.rotationY = sign * 90f * (1f - p)
            outgoing.alpha = 1f - p
            incoming.alpha = p
        }
        PageTransition.FLIP, PageTransition.FLIP_VERTICAL -> {
            outgoing.translationX = 0f
            incoming.translationX = 0f
            if (effect == PageTransition.FLIP) {
                outgoing.rotationY = -sign * 180f * p
                incoming.rotationY = sign * 180f * (1f - p)
            } else {
                outgoing.rotationX = sign * 180f * p
                incoming.rotationX = -sign * 180f * (1f - p)
            }
            outgoing.alpha = if (p < 0.5f) 1f else 0f
            incoming.alpha = if (p >= 0.5f) 1f else 0f
        }
        PageTransition.IN_AND_OUT -> {
            outgoing.translationX *= 0.4f
            incoming.translationX *= 0.4f
            outgoing.scaleX = 1f - 0.8f * p
            outgoing.scaleY = outgoing.scaleX
            incoming.scaleX = 0.2f + 0.8f * p
            incoming.scaleY = incoming.scaleX
            outgoing.alpha = ((1f - p) * 5f).coerceAtMost(1f)
            incoming.alpha = (p * 5f).coerceAtMost(1f)
        }
    }
}

private class FolderRenameDraft(
    val folderId: Long,
    val pageId: Long?,
    val cell: Int,
    val original: String,
    val generation: Long,
    val editor: RenameEditorState,
    val wasOpen: Boolean,
    val restoreFocus: Boolean = false,
) {
    fun toBundle(): Bundle = Bundle().apply {
        putLong("id", folderId)
        pageId?.let { putLong("page", it) }
        putInt("cell", cell)
        putString("original", original)
        putString("draft", editor.draft.text.toString())
        putInt("start", editor.draft.selection.start)
        putInt("end", editor.draft.selection.end)
        putBoolean("error", editor.showValueError)
        putBoolean("keyboard", editor.keyboardRequested)
        putBoolean("wasOpen", wasOpen)
        putBoolean("restoreFocus", restoreFocus)
    }

    companion object {
        fun fromBundle(bundle: Bundle, generation: Long): FolderRenameDraft {
            val text = bundle.getString("draft").orEmpty()
            val editor = RenameEditorState(text, selectAll = false)
            editor.draft.edit {
                selection = TextRange(bundle.getInt("start").coerceIn(0, length), bundle.getInt("end").coerceIn(0, length))
            }
            editor.showValueError = bundle.getBoolean("error")
            editor.keyboardRequested = bundle.getBoolean("keyboard")
            return FolderRenameDraft(
                bundle.getLong("id"), if (bundle.containsKey("page")) bundle.getLong("page") else null,
                bundle.getInt("cell"), bundle.getString("original").orEmpty(), generation, editor, bundle.getBoolean("wasOpen"),
                bundle.getBoolean("restoreFocus"),
            )
        }
    }
}

private class FolderUndoVisuals(
    override val message: String,
    override val actionLabel: String,
    val focusAction: Boolean,
) : SnackbarVisuals {
    override val duration = SnackbarDuration.Long
    override val withDismissAction = true
}

internal fun performGestureHaptic(
    view: View,
    gesture: GestureId,
    binding: GestureBinding,
    preferences: WorkspacePreferences,
) {
    val enabled = when (gesture) {
        GestureId.SWIPE_DOWN -> binding.action == GestureAction.EXPAND_NOTIFICATIONS &&
            preferences.swipeDownNotificationsHapticEnabled
        GestureId.SWIPE_UP -> binding.action == GestureAction.OPEN_DRAWER && preferences.drawerSwipeHaptic
        else -> false
    }
    if (!binding.isTarget && enabled) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}

internal fun appLaunchFailureMessage(key: AppKey, access: DrawerProfileAccess): Int = when {
    access.personalSerial != null && key.userSerial != access.personalSerial &&
        key.userSerial in access.reportedSerials && key.userSerial in access.quietSerials -> R.string.drawer_work_paused
    key.legacyId != null -> R.string.legacy_shortcut_recreate
    else -> R.string.app_launch_failed
}

internal object LiveHomeIconGeometry {
    private var owner: WeakReference<HomeActivity>? = null
    var revision by mutableStateOf(0)
        private set

    fun attach(activity: HomeActivity) {
        owner = WeakReference(activity)
        revision++
    }

    fun changed(activity: HomeActivity) {
        if (owner?.get() === activity) revision++
    }

    fun detach(activity: HomeActivity) {
        if (owner?.get() === activity) {
            owner = null
            revision++
        }
    }

    fun homeMaximum(grid: GridCanvas?, horizontalPaddingDp: Int, verticalPaddingDp: Int): Int? =
        owner?.get()?.homeIconScaleMaximum(grid, horizontalPaddingDp, verticalPaddingDp)

    fun dockMaximum(capacity: Int?, labels: Boolean, grid: GridCanvas?, horizontalPaddingDp: Int, verticalPaddingDp: Int): Int? =
        owner?.get()?.dockIconScaleMaximum(capacity, labels, grid, horizontalPaddingDp, verticalPaddingDp)
}

/**
 * The HOME activity: hosts workspace, dock, and drawer, and opens the launcher
 * and app-item context menus.
 */
class HomeActivity : ComponentActivity() {

    private lateinit var dragLayer: LauncherDragLayer
    private var homeDragTargets: HomeDragTargetsView? = null
    private var homeDragAppAction: PopupAppTarget? = null
    private val homeIconGeometryLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        LiveHomeIconGeometry.changed(this)
    }
    private lateinit var workspace: WorkspaceView
    private lateinit var dock: DockView
    private lateinit var drawer: DrawerView
    private var feed: FeedView? = null
    private val feedWidgetHost by lazy { FeedWidgetHost(this) }
    private var pendingFeedWidgetId: Int? = null
    private var feedReturnFocus: View? = null
    private var cardsSettingsQuery: String? = null
    private data class PendingHomeFeed(val pageId: Long, val pageEpoch: Long, val mainPageId: Long?, val mainPageOnly: Boolean, val binding: GestureBinding, val eligibleProfiles: Set<Long>)
    private var pendingHomeFeed: PendingHomeFeed? = null
    private var homeImeVisible = false
    private lateinit var homeContent: FrameLayout
    private lateinit var dockArea: LinearLayout
    private lateinit var dockBackground: DockBackgroundDrawable
    private var dockBackgroundStyle = DockBackgroundStyle()
    private lateinit var homeControls: HomeControls
    private lateinit var menuAnchor: View
    private lateinit var emptyHint: TextView
    private lateinit var pageControls: View
    private lateinit var previousPage: View
    private lateinit var nextPage: View
    private lateinit var pageIndicator: WorkspacePageIndicator
    private lateinit var pageDecoration: WorkspacePageIndicatorOverlay
    private lateinit var drawerSwipeIndicator: View
    private val wallpaperManager by lazy { getSystemService(WallpaperManager::class.java) }
    private val widgetHostManager get() = VesnaApplication.graph(this).widgetHostManager
    private val widgetProvidersChanged: () -> Unit = {
        cancelPageTransitionsForLayout()
        workspace.refreshWidgetHosts()
    }
    private val dockWallpaperColorsListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        WallpaperManager.OnColorsChangedListener { _, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0 && ::palette.isInitialized &&
                ::appliedPaletteColors.isInitialized && ::dockBackground.isInitialized && ::homeContent.isInitialized
            ) {
                if ((palette == LauncherPalette.SYSTEM || palette == LauncherPalette.WALLPAPER) &&
                    !loadPalette(this, palette).sameColors(appliedPaletteColors)
                ) {
                    if (!isFinishing && !isDestroyed) recreate()
                } else {
                    applyDockBackground()
                    feed?.refreshFeedColors()
                }
            }
        }
    } else null

    /** The icon currently being dragged across workspace and dock. */
    private data class DragSource(
        val app: LauncherApp,
        val container: Container,
        val fromCell: Int,
        val pageId: Long,
        val fromDrawer: Boolean,
        val pageEpoch: Long,
        val dockPinId: Long = 0,
        val pinId: Long? = null,
        val exactX: Float? = null,
        val exactY: Float? = null,
        val popupSource: ShortcutDragSource? = null,
        val drawerShortcut: Boolean = false,
    ) {
        val systemDrag get() = popupSource != null || drawerShortcut
    }

    /** [wholeFolder] marks a closed folder dragged as a unit, which may also append a page. */
    private inner class EdgePageDrag(val homePin: DragSource? = null, val wholeFolder: Boolean = false) {
        val epoch = controller.workspacePageEpoch
        var direction = 0
        var dwell: Job? = null
        var requestedPage: Long? = null
        var stablePinId: Long? = null
        var submitting = false
    }

    private var edgePageDrag: EdgePageDrag? = null

    private var dragSource: DragSource? = null
    private var catalogShortcutDragging = false
    private var draggedDockFolder: Folder? = null
    private var dockFolderDragEpoch: Long? = null
    private var folderAppearanceRefreshPending = false
    private var rootDragMoved = false
    private data class SubgridRequest(
        val state: LauncherUiState,
        val pageEpoch: Long,
        val position: WorkspacePosition,
        val excludedItemId: Long?,
        val excludedFolderId: Long?,
        val group: Pair<Int, CellContent>?,
        val popupSource: ShortcutDragSource?,
    )
    private var subgridRequest: SubgridRequest? = null
    private var subgridPreviewJob: Job? = null
    private var subgridPreview: SubgridPreview? = null
    private var subgridPreviewReady = false

    /** The catalogue the drawer currently shows (fast at start, fully decoded right after). */
    private var drawerCatalogue: List<LauncherApp> = emptyList()
    private var drawerOverrideRows: List<DrawerAppOverrideEntity>? = null
    private var homeResumed = false
    private var feedCardNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var feedBluetoothReceiverRegistered = false
    private val feedCardBluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            feed?.refreshCardHours()
            if (::drawer.isInitialized) drawer.refreshCardHours()
        }
    }
    private var legacyProfileWatch: Job? = null
    private var watchedLegacySerials: Set<Long> = emptySet()
    internal var legacyProfileWatchSdk = Build.VERSION.SDK_INT
    internal var legacyProfileWatchPause: suspend () -> Unit = { delay(1_000) }

    private var drawerReturnFocus: View? = null
    private var activePopup: VesnaPopupMenu? = null
    private var appWidgetPicker: AppWidgetPickerDialog? = null
    private var appWidgetPickerSource: PickerSource? = null
    private var homeEditOverview: HomeEditOverview? = null
    private var pendingPageMenu: Job? = null
    private var folderDialog: FolderDialog? = null
    private var dockPageEpoch = 0L
    private var folderPickerPageRevision = 0L
    private data class FolderMemberDrag(val folderId: Long, val pinId: Long, val pageId: Long?, val epoch: Long, val folder: Folder)

    private var folderMemberDrag: FolderMemberDrag? = null
    private val workspaceScreenLocation = IntArray(2)
    private val dragBounds = Rect()

    private sealed interface ShortcutFocus {
        data class WorkspaceApp(val pageId: Long, val cell: Int, val key: AppKey) : ShortcutFocus
        data class WorkspaceFolder(val pageId: Long, val cell: Int, val id: Long) : ShortcutFocus
        data class Dock(val identity: DockIdentity) : ShortcutFocus
    }

    private class FolderAppSelection(
        val target: ShortcutFocus,
        val snapshot: FolderSelectionSnapshot,
        val restoreKeyboardFocus: Boolean,
        val lockGeneration: Long,
        selected: Set<AppKey>? = null,
    ) {
        val initial = snapshot.members.asSequence().map { it.key }
            .filter { it.shortcutId == null && it.legacyId == null }.toSet()
        val selected = mutableStateOf(selected ?: initial)

        fun toBundle(): Bundle = Bundle().apply {
            val folder = snapshot.folder
            putLong("folder", folder.id)
            putString("title", folder.title)
            putInt("cell", folder.cellIndex)
            folder.pageId?.let { putLong("page", it) }
            putString("container", folder.container.name)
            folder.exactX?.let { putFloat("x", it) }
            folder.exactY?.let { putFloat("y", it) }
            putBoolean("focus", restoreKeyboardFocus)
            putParcelableArrayList("members", ArrayList(snapshot.members.map { member ->
                Bundle().apply {
                    putLong("id", member.id)
                    putInt("rank", member.rank)
                    putString("revision", member.revision)
                    putBundle("key", keyBundle(member.key))
                }
            }))
            putParcelableArrayList("selected", ArrayList(selected.value.map(::keyBundle)))
        }

        companion object {
            private fun keyBundle(key: AppKey) = Bundle().apply {
                putString("package", key.packageName)
                putString("class", key.className)
                putLong("user", key.userSerial)
                putString("shortcut", key.shortcutId)
                putString("legacy", key.legacyId)
            }

            private fun keyFromBundle(bundle: Bundle): AppKey? {
                return AppKey(
                    bundle.getString("package") ?: return null,
                    bundle.getString("class") ?: return null,
                    bundle.getLong("user"),
                    bundle.getString("shortcut"),
                    bundle.getString("legacy"),
                )
            }

            fun fromBundle(bundle: Bundle, generation: Long): FolderAppSelection? {
                val container = when (bundle.getString("container")) {
                    Container.WORKSPACE.name -> Container.WORKSPACE
                    Container.DOCK.name -> Container.DOCK
                    else -> return null
                }
                val page = if (bundle.containsKey("page")) bundle.getLong("page") else null
                if ((container == Container.WORKSPACE) != (page != null)) return null
                val folder = Folder(
                    bundle.getLong("folder"), bundle.getString("title").orEmpty(), bundle.getInt("cell"),
                    page, container, if (bundle.containsKey("x")) bundle.getFloat("x") else null,
                    if (bundle.containsKey("y")) bundle.getFloat("y") else null,
                )
                val target = if (page == null) ShortcutFocus.Dock(DockIdentity.Folder(folder.id))
                    else ShortcutFocus.WorkspaceFolder(page, folder.cellIndex, folder.id)
                fun keys(name: String): List<AppKey>? {
                    val bundles = bundle.getParcelableArrayList<Bundle>(name) ?: return null
                    return bundles.map { keyFromBundle(it) ?: return null }
                }
                val members = (bundle.getParcelableArrayList<Bundle>("members") ?: return null).map {
                    FolderSelectionMember(it.getLong("id"), keyFromBundle(it.getBundle("key") ?: return null) ?: return null, it.getInt("rank"), it.getString("revision") ?: return null)
                }
                val selected = keys("selected")?.toSet() ?: return null
                return FolderAppSelection(
                    target, FolderSelectionSnapshot(folder, members), bundle.getBoolean("focus"), generation, selected,
                )
            }
        }
    }

    private data class FolderPickerSource(
        val folder: Folder,
        val dialog: FolderDialog,
        val dockPageEpoch: Long?,
        val pageRevision: Long,
        val lockGeneration: Long,
        val profileRevision: Int,
    )
    private data class PickerSource(
        val app: LauncherApp,
        val pinId: Long?,
        val pageId: Long,
        val cell: Int?,
        val drawerActionEpoch: Long? = null,
        val pageEpoch: Long? = null,
        val folder: FolderPickerSource? = null,
        val dockSlot: Int? = null,
    )

    private class HomeUiState : ViewModel() {
        @Volatile var activeHome: WeakReference<HomeActivity>? = null
        var pendingConfiguredShortcut: PendingConfiguredShortcut? = null
        var sessionUnlocked = false
        val folderRenameAccess = FolderRenameAccess()
        var dockPage: Int? = null
        var shortcutFocus: ShortcutFocus? = null
        var drawerAppFocus: AppKey? = null
        var openFolderId: Long? = null
        var folderRename: FolderRenameDraft? = null
        var focusedMemberId: Long? = null
        @Volatile var rename: HomeRename? = null
        @Volatile var drawerEditOpen = false
        var pinIconLoadJob: Job? = null
        var folderEdit: FolderEditState? = null
        var folderAppSelection: FolderAppSelection? = null
        val pendingWidgetEditor = MutableStateFlow<Int?>(null)
        var feedSaveInProgress = false
        var activeFeed: WeakReference<FeedView>? = null
    }

    private val homeUiState: HomeUiState by viewModels {
        viewModelFactory { initializer { HomeUiState() } }
    }
    private var pendingShortcutFocus: ShortcutFocus? = null
    private var renameHost: ComposeView? = null
    private var restoredHomeRename: Bundle? = null
    private var folderEditHost: ComposeView? = null
    private var folderProfileRevision by mutableStateOf(0)
    private var appPickerHost: ComposeView? = null
    private var appPickerPending: Job? = null
    private var snackbarJob: Job? = null
    private var dockRepairNoticeJob: Job? = null
    private val homeSnackbar by lazy { createHomeSnackbar() }
    private var renderedState = LauncherUiState()
    private var refreshOverviewCatalogSelection: (() -> Unit)? = null
    private var pendingDockPage: Int? = null
    private val workspacePreferences by lazy { WorkspacePreferences(this) }
    private val feedPreferences by lazy { FeedPreferences(this) }
    private val feedShortcutHistory by lazy { FeedShortcutHistory(this) }
    private val dockPreferences by lazy { DockPreferences(this) }
    private val userManager by lazy { getSystemService(UserManager::class.java) }
    private val drawerPreferences by lazy { DrawerPreferences(this) }
    private val popupMenuPreferences by lazy { PopupMenuPreferences(this) }
    private val popupAppActions by lazy { PopupAppActions(this) }
    private var hiddenDrawerApps = emptySet<AppKey>()
    private var layoutLocked = false

    /** #177: the current session's unlock — in-memory only, never persisted. */
    private var sessionUnlocked: Boolean
        get() = homeUiState.sessionUnlocked
        set(value) { homeUiState.sessionUnlocked = value }
    private var searchBar: LinearLayout? = null
    private var portraitSearchBarParams: LinearLayout.LayoutParams? = null
    private var portraitSearchActionParams: LinearLayout.LayoutParams? = null
    private var portraitSearchIconParams: FrameLayout.LayoutParams? = null
    private var portraitSearchActionPadding = intArrayOf(0, 0, 0, 0)
    private var safeHomeInsets = Insets.NONE
    private var navigationInsets = Insets.NONE
    private var nonNavigationInsets = Insets.NONE
    private var landscapeDockOnLeft = false
    private var dockLayoutDirection = View.LAYOUT_DIRECTION_INHERIT
    private val dockDirectionPreDraw = ViewTreeObserver.OnPreDrawListener {
        if (dock.landscapeRail && dockArea.layoutDirection != dockLayoutDirection) {
            val bar = searchBar
            val oldIndex = if (bar != null) dockArea.indexOfChild(bar) else -1
            applySearchBarPlacement()
            bar == null || dockArea.indexOfChild(bar) == oldIndex
        } else {
            true
        }
    }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (homeContent.display?.displayId == displayId) refreshPhysicalDockSide()
        }
    }
    private var labelFontScalePercent = LabelFontScale.DEFAULT
    private var labelFont = LabelFont.CONDENSED
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) relockWorkspaceForSession()
        }
    }
    private val workspacePreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if ((key == null || key == AppearancePreferences.THEME_MODE ||
                key == AppearancePreferences.THEME_SCHEDULE_DAY || key == AppearancePreferences.THEME_SCHEDULE_NIGHT) &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) onThemeTimeChanged()
        if ((key == AppearancePreferences.PALETTE || key == AppearancePreferences.PALETTE_CUSTOM_SEED) &&
            ::palette.isInitialized && ::appliedPaletteColors.isInitialized
        ) {
            val selected = appearance.palette
            if (!selected.isLegacy || !palette.isLegacy) {
                val updated = loadPalette(this, selected)
                installPalette(updated)
                if (!updated.sameColors(appliedPaletteColors) &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && !isDestroyed
                ) {
                    recreate()
                    return@OnSharedPreferenceChangeListener
                }
            }
        }
        if (key == null || key == WorkspacePreferences.HOME_PADDING_HORIZONTAL || key == WorkspacePreferences.HOME_PADDING_VERTICAL) {
            applyWorkspacePadding()
            homeContent.invalidate()
        }
        if (key == null || key.startsWith(DockPreferences.PADDING_KEY_PREFIX)) dock.dockPadding = dockPreferences.padding
        if (key == null || key == WorkspacePreferences.WIDGET_CORNER_RADIUS) applyWidgetCornerRadius()
        if (key == WorkspacePreferences.LAYOUT_LOCKED) applyWorkspaceLock()
        if (key == WorkspacePreferences.SEARCH_BAR_PLACEMENT) applySearchBarPlacement()
        if ((key == null || key == SurfaceStylePreferences.HOME_SEARCH_APPEARANCE || key == SurfaceStylePreferences.HOME_SEARCH_OPTIONS ||
                key == WorkspacePreferences.HOME_SEARCH_BAR_ACTIONS || key == WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED ||
                key == WorkspacePreferences.HOME_SEARCH_GOOGLE_INTERFACE) &&
            ::dockArea.isInitialized
        ) applyHomeSearchAppearance()
        if (key == null || key == "dock_visible") applyDockVisibility()
        if (key == null || key == DockPreferences.INFINITE_SCROLL) dock.infiniteScroll = dockPreferences.infiniteScroll
        if (key == null || key == DockPreferences.REMEMBER_POSITION) {
            if (dockPreferences.rememberPosition) dockPreferences.rememberedPage = dock.currentPage
        }
        if ((key == null || key == DockPreferences.DISPLAY_AS_OVERLAY) && ::homeControls.isInitialized) updateWorkspaceBottom()
        if (key == null || key.startsWith(DockPreferences.BACKGROUND_KEY_PREFIX) || key == AppearancePreferences.THEME_MODE || key == AppearancePreferences.PALETTE || key == AppearancePreferences.PALETTE_CUSTOM_SEED) applyDockBackground()
        if (key == WorkspacePreferences.PAGE_INDICATOR) applyPageIndicatorStyle()
        if (key == null || key == WorkspacePreferences.DRAWER_SWIPE_INDICATOR ||
            key == WorkspacePreferences.DRAWER_OPENS_BY_SWIPE || key == GestureId.SWIPE_UP.preferenceKey
        ) updateWorkspaceBottom()
        if ((key == null || key == FeedPreferences.SHOW_BEFORE_FIRST_PAGE) && renderedState.pageIds.isNotEmpty()) {
            val appendAfter = renderedState.newPagePreviewAfter
            val position = if (appendAfter == null) renderedState.pageIds.indexOf(renderedState.activePageId)
            else renderedState.pageIds.indexOf(appendAfter) + 1
            val count = if (appendAfter == null) renderedState.pageIds.size else position + 1
            updatePageNavigationControls(position, count, appendAfter == null)
        }
        if (key == null || key == WorkspacePreferences.WALLPAPER_SCROLL || key == WorkspacePreferences.WALLPAPER_SCROLL_MODE) applyWallpaperOffset()
        if (key == WorkspacePreferences.LABEL_FONT_SCALE_PERCENT || key == WorkspacePreferences.LABEL_FONT) applyLabelTypography()
        if (key == WorkspacePreferences.LABEL_SHADOW || key == WorkspacePreferences.LABEL_SINGLE_LINE) applyHomeLabelOptions()
        if (key == null || key.startsWith("drawer_label")) drawer.labelStyle = drawerPreferences.labelStyle
        if (key == null || key == DrawerPreferences.GRID) drawer.gridConfiguration = drawerPreferences.grid
        if (key == null || key == DrawerPreferences.FOLDERS_FIRST) drawer.foldersFirst = drawerPreferences.foldersFirst
        if (key == null || key == DrawerPreferences.TAB_BAR_PLACEMENT) drawer.tabBarPlacement = drawerPreferences.tabBarPlacement
        if (key == null || key == DrawerPreferences.WORK_APPS_IN_OWN_TAB) {
            val enabled = drawerPreferences.workAppsInOwnTab
            if (drawer.workAppsInOwnTab != enabled) {
                cancelDrawerGesture()
                drawer.workAppsInOwnTab = enabled
            }
        }
        if (key == null || key == DrawerPreferences.SHOW_FREQUENT_APPS) drawer.showFrequentApps = drawerPreferences.showFrequentApps
        if (key == null || key == DrawerPreferences.FAST_SCROLLBAR) drawer.fastScrollbar = drawerPreferences.fastScrollbar
        if (key == null || key == DrawerPreferences.HIDDEN_APPS) refreshHiddenDrawerApps()
        if (key == null || key == PopupMenuPreferences.UNINSTALL_HOME || key == PopupMenuPreferences.UNINSTALL_DRAWER ||
            key == PopupMenuPreferences.STORE_HOME || key == PopupMenuPreferences.STORE_DRAWER ||
            key == PopupMenuPreferences.HIDE_DRAWER
        ) {
            activePopup?.let { popup ->
                val state = popup.appActionState
                if (state != null && state.visibility != popupMenuPreferences.actions()) popup.dismiss()
            }
        }
        if (key == null || key == "workspace_icon_scale_percent" ||
            key == DockPreferences.ICON_SCALE_PERCENT || key == DockPreferences.FOLLOWS_HOME_ICON_SCALE ||
            key == DrawerPreferences.ICON_SCALE_PERCENT || key == DrawerPreferences.FOLLOWS_HOME_ICON_SCALE
        ) applyIconScales()
        if (folderDialog != null && (key == null || key == "workspace_icon_scale_percent" ||
            key == "folder_icon_percent" || key == "folder_match_desktop_size")
        ) {
            folderAppearanceRefreshPending = true
            refreshFolderAppearanceWhenIdle()
        }
    }
    // #286: the pack selection happens in Settings while Home is stopped; the
    // resume-time comparison is a backstop, the listener applies immediately.
    private val iconPackPreferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AppearancePreferences.ICON_PACK) controller.refreshAppArtwork()
        }
    private lateinit var appearance: AppearancePreferences
    private lateinit var homeSystemBars: HomeSystemBars
    private val surfaceStyle by lazy(LazyThreadSafetyMode.NONE) { SurfaceStylePreferences(this) }
    private lateinit var themeMode: ThemeMode
    private lateinit var appliedThemeMode: ThemeMode
    private var themeRecreationRequested = false
    private val themeTimeObserver by lazy { ThemeTimeObserver(this, ::onThemeTimeChanged) }
    private val autoLocation by lazy { AutoThemeLocation.controller(this) }
    private val locationChanged: () -> Unit = { onThemeTimeChanged() }
    private lateinit var iconShape: IconShapeMode
    private var customIconShape = CustomIconShape()
    private lateinit var palette: LauncherPalette
    private lateinit var appliedPaletteColors: ResolvedPalette
    private var showAppNames = true

    /** The icon pack the current catalogue artwork was built with. */
    private var appliedIconPack = AppearancePreferences.SYSTEM_ICON_PACK

    private val controller
        get() = VesnaApplication.graph(this).controller

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (workspace.isWidgetResizing) { workspace.endWidgetResize(); return }
            feed?.let {
                if (!it.handleBack()) closeFeed()
                return
            }
            if (workspace.isDragging) {
                workspace.cancelDrag()
                return
            }
            if (draggedDockFolder != null || dragSource?.container == Container.DOCK) {
                dock.cancelDrag()
                return
            }
            if (edgePageDrag != null && dragSource == null) { clearEdgeDrag(); return }
            cancelDrawerGesture()
            drawer.close()
        }
    }

    private val defaultHomeRequest =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    private val pinIconGalleryRequest = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> onPinIconGalleryResult(uri) }
    private val calendarPermissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!FeedCalendarConsent(this).onPermissionResult(granted)) {
            Toast.makeText(this, R.string.feed_calendar_unavailable, Toast.LENGTH_SHORT).show()
        }
        feed?.refreshCalendar()
    }

    private var widgetResultLauncher: androidx.activity.result.ActivityResultLauncher<Intent>? = null
    private var widgetConfigureResultLauncher: androidx.activity.result.ActivityResultLauncher<IntentSenderRequest>? = null
    private val feedWidgetPickerRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        receiveFeedWidgetPicker(it)
    }
    private val feedWidgetConfigureRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        receiveFeedWidgetConfiguration(it)
    }
    private var widgetResizeJob: Job? = null
    private var widgetResizeAccessGeneration = 0L
    private var widgetResizeOutsideTouch = false

    private val configuredShortcutRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        receiveConfiguredShortcut(it, direct = false)
    }
    private val directShortcutRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        receiveConfiguredShortcut(it, direct = true)
    }

    // AndroidX restores pending results by launcher registration order.
    private val searchCalendarPermissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!FeedCalendarConsent(this, CalendarConsentScope.SEARCH).onPermissionResult(granted)) {
            Toast.makeText(this, R.string.feed_calendar_unavailable, Toast.LENGTH_SHORT).show()
        }
        if (::drawer.isInitialized) drawer.refreshSearchCalendar()
    }
    private val contactsPermissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (::drawer.isInitialized) drawer.onContactsPermissionResult(granted)
    }
    private lateinit var feedImagePickerRequest: androidx.activity.result.ActivityResultLauncher<Array<String>>

    private fun receiveConfiguredShortcut(result: androidx.activity.result.ActivityResult, direct: Boolean) {
        val pending = homeUiState.pendingConfiguredShortcut?.takeIf { it.direct == direct } ?: return
        homeUiState.pendingConfiguredShortcut = null
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) finishConfiguredShortcut(pending, data)
    }

    private fun launchFeedWidgetPicker(id: Int) {
        if (pendingFeedWidgetId != null) {
            feed?.cancelFeedWidgetPick(id)
            feedWidgetHost.release(id)
            return
        }
        if (!VesnaApplication.graph(this).homeRoleChecker.isDefaultHome()) {
            feed?.cancelFeedWidgetPick(id)
            feedWidgetHost.release(id)
            val request = VesnaApplication.graph(this).homeRoleChecker.defaultHomeRequestIntent()
            if (request != null) defaultHomeRequest.launch(request)
            else showSnackbar(R.string.widget_setup_failed, null)
            return
        }
        pendingFeedWidgetId = id
        try {
            feedWidgetPickerRequest.launch(
                Intent(AppWidgetManager.ACTION_APPWIDGET_PICK)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            )
        } catch (_: ActivityNotFoundException) {
            cancelFeedWidgetPick(id)
            showSnackbar(R.string.widget_setup_failed, null)
        } catch (_: SecurityException) {
            cancelFeedWidgetPick(id)
            showSnackbar(R.string.widget_setup_failed, null)
        }
    }

    private fun receiveFeedWidgetPicker(result: androidx.activity.result.ActivityResult) {
        val id = pendingFeedWidgetId ?: return
        val resultId = result.data?.takeIf { it.hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID) }
            ?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = feedWidgetHost.providerInfo(id)
        if (result.resultCode != RESULT_OK || resultId != id || provider == null) {
            cancelFeedWidgetPick(id)
            return
        }
        if (provider.configure == null) {
            finishFeedWidgetSelection(id)
            return
        }
        try {
            if (!feedWidgetHost.startConfiguration(this, id, FEED_WIDGET_CONFIGURE_SENDER_BRIDGE)) {
                cancelFeedWidgetPick(id)
                showSnackbar(R.string.widget_setup_failed, null)
            }
        } catch (_: ActivityNotFoundException) {
            cancelFeedWidgetPick(id)
            showSnackbar(R.string.widget_setup_failed, null)
        } catch (_: SecurityException) {
            cancelFeedWidgetPick(id)
            showSnackbar(R.string.widget_setup_failed, null)
        } catch (_: IllegalStateException) {
            cancelFeedWidgetPick(id)
            showSnackbar(R.string.widget_setup_failed, null)
        }
    }

    private fun receiveFeedWidgetConfiguration(result: androidx.activity.result.ActivityResult) {
        val id = pendingFeedWidgetId ?: return
        val resultId = result.data?.takeIf { it.hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID) }
            ?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (resultId != null && resultId != id) cancelFeedWidgetPick(id)
        else if (result.resultCode == RESULT_OK) finishFeedWidgetSelection(id)
        else cancelFeedWidgetPick(id)
    }

    private fun cancelFeedWidgetPick(id: Int) {
        feed?.cancelFeedWidgetPick(id)
        feedWidgetHost.release(id)
        if (pendingFeedWidgetId == id) pendingFeedWidgetId = null
    }

    private fun releaseFeedWidgetId(id: Int) {
        feedWidgetHost.release(id)
        if (pendingFeedWidgetId == id) pendingFeedWidgetId = null
    }

    private fun finishFeedWidgetSelection(id: Int) {
        if (pendingFeedWidgetId != id) return
        val provider = feedWidgetHost.providerInfo(id)
        val serial = provider?.profile?.let { getSystemService(UserManager::class.java).getSerialNumberForUser(it) }
        val widget = if (provider != null && serial != null && serial >= 0) {
            FeedCardWidget(id, provider.provider.packageName, provider.provider.className, serial)
        } else null
        if (widget == null || feed?.acceptFeedWidget(widget) != true) {
            cancelFeedWidgetPick(id)
            showSnackbar(R.string.widget_setup_failed, null)
            return
        }
        pendingFeedWidgetId = null
    }

    private fun registerWidgetResult(pending: dev.vladon.vesna.launcher.workspace.PendingWidgetPlacement) {
        widgetResultLauncher?.unregister()
        widgetResultLauncher = null
        widgetConfigureResultLauncher?.unregister()
        widgetConfigureResultLauncher = null
        val key = "widget-${pending.token}-${pending.phase.name}"
        if (pending.phase == dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.CONFIGURE) {
            widgetConfigureResultLauncher = activityResultRegistry.register(
                key, ActivityResultContracts.StartIntentSenderForResult(),
            ) { result -> lifecycleScope.launch { handleWidgetResult(pending, result) } }
        } else {
            widgetResultLauncher = activityResultRegistry.register(
                key, ActivityResultContracts.StartActivityForResult(),
            ) { result -> lifecycleScope.launch { handleWidgetResult(pending, result) } }
        }
    }

    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        if (requestCode == FEED_WIDGET_CONFIGURE_SENDER_BRIDGE) {
            val request = IntentSenderRequest.Builder(intent)
                .setFillInIntent(fillInIntent)
                .setFlags(flagsValues, flagsMask)
                .build()
            feedWidgetConfigureRequest.launch(request)
            return
        }
        if (requestCode == WIDGET_CONFIGURE_SENDER_BRIDGE) {
            val launcher = requireNotNull(widgetConfigureResultLauncher)
            val request = IntentSenderRequest.Builder(intent)
                .setFillInIntent(fillInIntent)
                .setFlags(flagsValues, flagsMask)
                .build()
            launcher.launch(request)
            return
        }
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    internal suspend fun handleWidgetResult(
        pending: dev.vladon.vesna.launcher.workspace.PendingWidgetPlacement,
        result: ActivityResult,
    ) {
        val current = widgetHostManager.pending() ?: return
        if (current.token != pending.token || current.phase != pending.phase) return
        val data = result.data
        val resultId = data?.takeIf { it.hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID) }?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (result.resultCode != RESULT_OK) {
            widgetHostManager.cancel(pending.token)
        } else if (resultId != null && resultId != pending.appWidgetId) {
            widgetHostManager.cancel(pending.token)
            showSnackbar(R.string.widget_setup_failed, null)
        } else if (pending.phase == dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.BIND) {
            continueWidgetAfterBinding(pending)
        } else if (pending.phase == dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.CONFIGURE) {
            if (widgetHostManager.providerInfo(pending) == null) {
                widgetHostManager.cancel(pending.token)
                showSnackbar(R.string.widget_setup_failed, null)
            } else {
                val ready = widgetHostManager.advance(pending.token, pending.phase, dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.READY)
                if (ready == null) {
                    widgetHostManager.cancel(pending.token)
                    showSnackbar(R.string.widget_setup_failed, null)
                } else {
                    finishWidgetPlacement(ready)
                }
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        appearance = AppearancePreferences(newBase)
        themeMode = appearance.themeMode
        appliedThemeMode = appearance.resolveTheme(themeMode)
        iconShape = appearance.iconShape
        customIconShape = appearance.customIconShape
        palette = appearance.palette
        appliedIconPack = appearance.iconPack
        // Tiles read the shape when they bind, so it is fixed before any view inflates.
        IconShape.mode = iconShape
        IconShape.custom = customIconShape
        val night = appliedThemeMode.nightOverride
        // Override only the night bits; locale, density and other changes still come from Android.
        // Copy the base configuration: a fresh Configuration() would reset
        // locale-driven fields (layoutDirection among them) and pin the whole
        // launcher to LTR under RTL locales.
        val context = if (night == null) newBase else newBase.createConfigurationContext(
            Configuration(newBase.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            },
        )
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingFeedWidgetId = savedInstanceState?.getInt(FEED_WIDGET_PENDING_STATE, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?.takeIf { it > 0 }
        feedImagePickerRequest = activityResultRegistry.register(
            "feed-image-picker", this, ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris -> feed?.acceptPickedImages(uris) }
        if (homeUiState.rename == null) restoredHomeRename = savedInstanceState?.getBundle("home_rename")
        if (homeUiState.folderRename == null) {
            homeUiState.folderRename = savedInstanceState?.getBundle("folder_rename")?.let { bundle ->
                FolderRenameDraft.fromBundle(bundle, homeUiState.folderRenameAccess.generation.get())
            }
            homeUiState.folderRename?.takeIf { it.wasOpen && homeUiState.openFolderId == null }?.let {
                homeUiState.openFolderId = it.folderId
            }
        } else {
            val saved = savedInstanceState?.getBundle("folder_rename")
            val retained = homeUiState.folderRename
            if (saved != null && retained != null && saved.getLong("id") == retained.folderId &&
                saved.getString("original") == retained.original &&
                saved.getString("draft")?.contentEquals(retained.editor.draft.text) == true
            ) {
                retained.editor.draft.edit {
                    selection = TextRange(saved.getInt("start").coerceIn(0, length), saved.getInt("end").coerceIn(0, length))
                }
            }
        }
        if (homeUiState.openFolderId == null) homeUiState.openFolderId = homeUiState.rename?.folderId
        cleanupPinIconStages(this, homeUiState.rename?.stageId ?: restoredHomeRename?.getString("stageId"))
        if (homeUiState.folderEdit == null) {
            homeUiState.folderEdit = savedInstanceState?.getBundle("folder_edit")?.let {
                FolderEditState.fromBundle(it, homeUiState.folderRenameAccess.generation.get())
            }
        }
        if (homeUiState.folderAppSelection == null) {
            homeUiState.folderAppSelection = savedInstanceState?.getBundle("folder_selection")?.let {
                FolderAppSelection.fromBundle(it, homeUiState.folderRenameAccess.generation.get())
            }
        }
        if (homeUiState.openFolderId == null && homeUiState.folderAppSelection != null &&
            savedInstanceState?.containsKey("folder_selection_origin") == true
        ) {
            homeUiState.openFolderId = savedInstanceState.getLong("folder_selection_origin")
        }
        if (homeUiState.pendingConfiguredShortcut == null) homeUiState.pendingConfiguredShortcut =
            savedInstanceState?.getBundle("configured_shortcut")?.let(PendingConfiguredShortcut::fromBundle)
                ?.copy(generation = homeUiState.folderRenameAccess.generation.get())
        pendingDockPage = homeUiState.dockPage ?: dockPreferences.rememberedPage.takeIf { dockPreferences.rememberPosition }
        homeUiState.dockPage = null
        // View-layer launcher controls take their palette roles from the activity theme.
        appliedPaletteColors = loadPalette(this, palette)
        installPalette(appliedPaletteColors)
        if (palette.overlayStyle != 0) theme.applyStyle(palette.overlayStyle, true)
        pendingShortcutFocus = homeUiState.shortcutFocus
        homeUiState.shortcutFocus = null
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_home)
        homeSystemBars = HomeSystemBars(this, appearance, findViewById(R.id.launcher_root))
        applySystemBarAppearance(drawerOpened = false)
        if (intent.action == "dev.vladon.vesna.launcher.action.MANAGE_CARDS") {
            intent.action = null
            val fromSettings = intent.getStringExtra(EXTRA_CARDS_FROM_SETTINGS)
            window.decorView.post { openCardsManager(fromSettings) }
        } else if (intent.component?.className == DRAWER_SHORTCUT && savedInstanceState == null &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        ) {
            window.decorView.post { openDrawer() }
        } else if (intent.action == SearchWidgetProvider.ACTION_SEARCH && savedInstanceState == null &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        ) {
            window.decorView.post { openWidgetSearch() }
        }

        dragLayer = findViewById(R.id.launcher_root)
        workspace = findViewById(R.id.workspace)
        dock = findViewById(R.id.dock)
        drawer = findViewById(R.id.drawer)
        drawer.onConnectCalendar = { searchCalendarPermissionRequest.launch(android.Manifest.permission.READ_CALENDAR) }
        drawer.onRequestContactsPermission = { contactsPermissionRequest.launch(android.Manifest.permission.READ_CONTACTS) }
        drawer.onEditAppCard = { app ->
            if (feed == null && app.key !in hiddenDrawerApps && drawer.isProfileCurrent(app.key.userSerial)) {
                openFeed(force = true, showKeyboard = false)
                if (feed?.editAppCard(app) != true) closeFeed()
            }
        }
        homeContent = findViewById(R.id.home_content)
        drawer.isHomeOwnedWindow = {
            activePopup != null || appWidgetPicker != null || homeEditOverview != null || renameHost != null ||
                folderDialog != null || folderEditHost != null || appPickerHost != null
        }
        dockArea = findViewById(R.id.home_dock_area)
        LiveHomeIconGeometry.attach(this)
        workspace.viewTreeObserver.addOnGlobalLayoutListener(homeIconGeometryLayoutListener)
        setupDockBackground()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            dockWallpaperColorsListener?.let {
                wallpaperManager.addOnColorsChangedListener(it, Handler(Looper.getMainLooper()))
            }
        }
        setupSearchBar()
        // The saved label typography must apply at startup, not only when the
        // settings write it while Home is resumed (#231 restart case).
        applyLabelTypography()
        applyHomeLabelOptions()
        drawer.refreshSurfaceStyle()
        applyHomeSurfaceStyle()
        applyAppNameVisibility(appearance.showAppNames)
        drawer.labelStyle = drawerPreferences.labelStyle
        homeControls = findViewById(R.id.home_controls)
        menuAnchor = findViewById(R.id.menu_anchor)
        emptyHint = findViewById(R.id.workspace_empty_hint)
        pageControls = findViewById(R.id.workspace_page_controls)
        previousPage = findViewById(R.id.workspace_previous_page)
        nextPage = findViewById(R.id.workspace_next_page)
        pageIndicator = findViewById(R.id.workspace_page_indicator)
        pageDecoration = findViewById(R.id.workspace_page_decoration)
        drawerSwipeIndicator = findViewById(R.id.drawer_swipe_indicator)
        workspace.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (oldRight > oldLeft && oldBottom > oldTop &&
                (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom)
            ) cancelWorkspaceGeometryGestures()
        }
        applyHomeLayout(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        val dockAttachListener = object : View.OnAttachStateChangeListener {
            private var observedTree: ViewTreeObserver? = null

            override fun onViewAttachedToWindow(view: View) {
                observedTree = view.viewTreeObserver.also { it.addOnPreDrawListener(dockDirectionPreDraw) }
                refreshPhysicalDockSide()
            }

            override fun onViewDetachedFromWindow(view: View) {
                observedTree?.let { if (it.isAlive) it.removeOnPreDrawListener(dockDirectionPreDraw) }
                observedTree = null
            }
        }
        dockArea.addOnAttachStateChangeListener(dockAttachListener)
        if (dockArea.isAttachedToWindow) dockAttachListener.onViewAttachedToWindow(dockArea)
        previousPage.setOnClickListener { stepPage(forward = false) }
        nextPage.setOnClickListener { stepPage(forward = true) }
        pageIndicator.setOnClickListener { showPagePicker(pageIndicator) }
        ViewCompat.replaceAccessibilityAction(pageIndicator, ACTION_CLICK, getString(R.string.workspace_choose_page)) {
            view, _ -> view.performClick()
        }

        val graph = VesnaApplication.graph(this)
        val controller = graph.controller

        // Open the main page on a fresh launch; recreation must preserve the page for the restored open folder.
        if (savedInstanceState == null) {
            lifecycleScope.launch {
                controller.selectMainPage()
            }
        }

        workspace.labelFontScalePercent = labelFontScalePercent
        workspace.labelFont = labelFont
        dock.labelFontScalePercent = labelFontScalePercent
        dock.labelFont = labelFont
        workspace.isLayoutLocked = { effectiveLayoutLocked() }
        dock.isLayoutLocked = { effectiveLayoutLocked() }
        drawer.isLayoutLocked = { effectiveLayoutLocked() }

        workspace.onAppClick = { launchApp(it) }
        workspace.onAppSwipeUp = { cell, captured ->
            launchPinSwipe(cell, captured, captured.swipeTarget)
        }
        workspace.onAppSwipeDown = { cell, captured ->
            launchPinSwipe(cell, captured, captured.swipeDownTarget)
        }
        workspace.onAppOptions = { cell, app, anchor ->
            showWorkspaceItemMenu(anchor, app, cell, renderedState.activePageId)
        }
        workspace.onBindAppAccessibility = ::bindWorkspaceAppAccessibility
        workspace.onCellClick = { content ->
            if (content is CellContent.FolderCell) activateFolder(content.folder)
        }
        workspace.onFolderSwipe = { cell, folder, down ->
            if ((renderedState.workspaceCells[cell] as? CellContent.FolderCell)?.folder == folder) {
                swipeFolder(folder, down)
            }
        }
        workspace.onFolderLongClick = { folder, anchor -> showFolderMenu(folder, anchor) }
        workspace.onFolderRename = ::renameFolderFromAccessibility
        workspace.onFolderUngroup = ::ungroupFolderFromAccessibility
        workspace.onFolderDragProgress = ::updateWholeFolderDrag
        workspace.onFolderDragReleased = ::finishWholeFolderDrag
        workspace.onEmptyAreaLongClick = {
            if (effectiveLayoutLocked()) showLockedWorkspaceSnackbar()
            else showLauncherMenu()
        }
        workspace.onSwipeUp = { handleGesture(GestureId.SWIPE_UP) }
        workspace.canOpenFeed = { feedPreferences.edgeSwipe && canOpenFeed() }
        workspace.canOpenFeedBeforeFirstPage = { feedPreferences.showBeforeFirstPage && renderedState.pageIds.firstOrNull() == renderedState.activePageId && canOpenFeed() }
        workspace.onOpenFeed = { openFeed() }
        workspace.onGesture = ::handleGesture
        workspace.isGestureAssigned = { gesture -> workspacePreferences.gestureBindingValue(gesture).isAssigned && ViewCompat.getRootWindowInsets(workspace)?.isVisible(WindowInsetsCompat.Type.ime()) != true }
        workspace.onGestureOpenDrawer = ::openDrawer
        workspace.onGestureHomeOptions = ::showLauncherMenu
        workspace.widgetViewProvider = { widget -> widgetHostManager.createHostView(widget) }
        workspace.widgetCanAttach = { currentWidgetInfo(it) != null }
        workspace.allowWidgetOverlapOnResize = { workspacePreferences.widgetOverlapOnResize }
        workspace.onWidgetOptions = ::showWidgetOptions
        workspace.onWidgetMoveCellPicked = ::commitWidgetMove
        val pendingWidget = widgetHostManager.pending()
        if (pendingWidget == null) {
            lifecycleScope.launch { widgetHostManager.reconcile() }
        } else {
            when (pendingWidget.phase) {
                dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.BIND,
                dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.CONFIGURE -> {
                    if (savedInstanceState?.getString(WIDGET_OPERATION_STATE) == pendingWidget.token &&
                        savedInstanceState?.getString(WIDGET_PHASE_STATE) == pendingWidget.phase.name
                    ) {
                        registerWidgetResult(pendingWidget)
                        lifecycleScope.launch { widgetHostManager.reconcile() }
                    } else {
                        lifecycleScope.launch {
                            widgetHostManager.cancel(pendingWidget.token)
                            widgetHostManager.reconcile()
                        }
                    }
                }
                dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.READY -> lifecycleScope.launch {
                    finishWidgetPlacement(pendingWidget)
                    widgetHostManager.reconcile()
                }
            }
        }
        workspace.onWidgetSizeChanged = { host, width, height ->
            dev.vladon.vesna.launcher.workspace.WidgetHostManager.updateSize(host, width, height)
        }
        workspace.onWidgetReconfigure = ::reconfigureWidget
        workspace.onWidgetResizeModeChanged = { editing ->
            if (!editing) {
                widgetResizeJob?.cancel()
                widgetResizeJob = null
            }
            backCallback.isEnabled = editing || drawer.isOpen || rootDragMoved ||
                edgePageDrag != null || workspace.isDragging || feed != null
        }
        workspace.onWidgetResizeCommit = { expected, target, complete ->
            widgetResizeJob = lifecycleScope.launch {
                val info = currentWidgetInfo(expected)
                val accepted = info != null && workspace.widgetResizeStillAllowed(expected, target, info) &&
                    VesnaApplication.graph(this@HomeActivity).workspaceRepository.updateWidgetPlacement(
                        expected, target.cellIndex, target.spanX, target.spanY,
                        homeUiState.folderRenameAccess, widgetResizeAccessGeneration,
                    )
                complete(accepted)
                if (!accepted && workspace.isWidgetResizing) showSnackbar(R.string.widget_resize_no_room, null)
            }
        }
        workspace.onPageDrag = ::onPageDragProgress
        workspace.onPageDragEnd = ::onPageDragEnded
        workspace.onPageDragAbandoned = ::abandonPageDragForAssignedGesture
        workspace.onPageTouchDown = ::onPageTouchDown
        workspace.onDragStarted = workspaceDragStart@{ cell, app, _ ->
            if (!pageGestureIsCurrent(controller.workspacePageEpoch) || !drawer.isProfileCurrent(app.key.userSerial)) { workspace.cancelDrag(); return@workspaceDragStart }
            if (edgePageDrag == null && !renderedState.isDragPagePreview) {
                val content = workspace.contentAt(cell) as? CellContent.App
                val source = DragSource(
                    app, Container.WORKSPACE, cell, renderedState.activePageId, fromDrawer = false,
                    pageEpoch = controller.workspacePageEpoch,
                    pinId = content?.pinId, exactX = content?.exactX, exactY = content?.exactY,
                )
                dragSource = source
                showHomeDragTargets(source)
                if (renderedState.pageIds.size > 1 ||
                    ((renderedState.grid.subgrid || app.key.shortcutId == null) && renderedState.pageIds.isNotEmpty())
                ) {
                    edgePageDrag = EdgePageDrag(homePin = source)
                    backCallback.isEnabled = true
                }
            }
        }
        workspace.onDragProgress = { x, y ->
            val edge = edgePageDrag
            if (edge?.homePin != null) updateEdgeDwell(edge, x, y)
            if (edge?.requestedPage == null || renderedState.grid.subgrid) {
                val bounds = boundsInRoot(workspace)
                updateDragTarget(x + bounds.left, y + bounds.top)
            } else {
                dock.showSlotHighlight(null)
                workspace.showDropHighlight(edge.homePin?.let { previewDropCell(it, edge, x, y) })
            }
        }
        workspace.onDragReleased = { x, y, moved, cancelled, app, anchor ->
            val bounds = boundsInRoot(workspace)
            onDragReleased(Container.WORKSPACE, x + bounds.left, y + bounds.top, moved, cancelled, app, anchor)
            refreshFolderAppearanceWhenIdle()
        }

        dock.onAppClick = { launchDockApp(it) }
        dock.onAppSwipe = { slot, pin, down -> launchDockPinSwipe(slot, pin, down) }
        dock.onAppOptions = { pin, anchor -> showDockItemMenu(anchor, pin.app, pin.id) }
        dock.onPageChanged = {
            if (dockPreferences.rememberPosition) dockPreferences.rememberedPage = dock.currentPage
            dockPageEpoch++
            if (appWidgetPickerSource?.folder?.dockPageEpoch != null) appWidgetPicker?.dismiss()
        }
        dock.onFolderClick = ::activateFolder
        dock.onFolderSwipe = ::swipeFolder
        dock.onFolderOptions = { folder, anchor -> showFolderMenu(folder, anchor) }
        dock.onFolderRename = ::renameFolderFromAccessibility
        dock.onFolderUngroup = ::ungroupFolderFromAccessibility
        dock.onDragStarted = dockDragStart@{ entry, _ ->
            if (!pageGestureIsCurrent(controller.workspacePageEpoch)) { dock.cancelDrag(); return@dockDragStart }
            when (entry) {
                is DockEntry.App -> {
                    if (!drawer.isProfileCurrent(entry.pin.app.key.userSerial)) { dock.cancelDrag(); return@dockDragStart }
                    val source = DragSource(
                        entry.pin.app, Container.DOCK, renderedState.dock.slotOf(entry.identity) ?: return@dockDragStart, renderedState.activePageId,
                        fromDrawer = false, pageEpoch = controller.workspacePageEpoch, dockPinId = entry.pin.id,
                    )
                    dragSource = source
                    showHomeDragTargets(source)
                    if (renderedState.grid.subgrid && renderedState.pageIds.isNotEmpty()) {
                        edgePageDrag = EdgePageDrag(homePin = source)
                        backCallback.isEnabled = true
                    }
                }
                is DockEntry.Folder -> {
                    draggedDockFolder = entry.folder
                    dockFolderDragEpoch = controller.workspacePageEpoch
                    if (renderedState.grid.subgrid && renderedState.pageIds.isNotEmpty()) {
                        edgePageDrag = EdgePageDrag(wholeFolder = true)
                        backCallback.isEnabled = true
                    }
                }
            }
        }
        dock.onDragProgress = { x, y ->
            val bounds = boundsInRoot(dock)
            val rootX = x + bounds.left
            val rootY = y + bounds.top
            if (renderedState.grid.subgrid) edgePageDrag?.let {
                val workspaceBounds = boundsInRoot(workspace)
                updateEdgeDwell(it, rootX - workspaceBounds.left, rootY - workspaceBounds.top)
            }
            if (draggedDockFolder == null) updateDragTarget(rootX, rootY)
            else updateDockFolderDrag(rootX, rootY)
        }
        dock.onDragReleased = { x, y, moved, cancelled, entry, anchor ->
            val bounds = boundsInRoot(dock)
            val rootX = x + bounds.left
            val rootY = y + bounds.top
            when (entry) {
                is DockEntry.App -> onDragReleased(Container.DOCK, rootX, rootY, moved, cancelled, entry.pin.app, anchor)
                is DockEntry.Folder -> finishDockFolderDrag(entry.folder, rootX, rootY, moved, cancelled, anchor)
            }
            refreshFolderAppearanceWhenIdle()
        }

        drawer.onAppClick = { launchApp(it) }
        drawer.onSearchAction = ::launchSearchAction
        drawer.closeOnLaunch = { drawerPreferences.closeOnLaunch }
        drawer.onExternalLaunch = ::relockAfterLaunch
        drawer.onItemOptions = { app, anchor -> showDrawerItemMenu(anchor, app, renderedState.activePageId, touchHold = false) }
        drawer.onWorkProfileSerialChanged = ::bindWorkProfileActions
        workspace.setVisibleProfiles(emptySet())
        dock.setVisibleProfiles(emptySet())
        drawer.onDrawerActionsInvalidated = {
            if (drawer.isOpen) activePopup?.dismiss()
            appWidgetPickerSource?.takeIf { it.drawerActionEpoch != null }?.let { source ->
                if (!pickerSourceCurrent(source)) appWidgetPicker?.dismiss()
            }
        }
        drawer.onProfileVisibilityInvalidated = {
            cancelPageTransitionsForLayout()
            workspace.cancelDrag()
            dock.cancelDrag()
            homeEditOverview?.dismiss()
            activePopup?.dismiss()
            dismissFolderEdit()
            dismissAppPicker()
            if (appWidgetPickerSource?.app?.key?.userSerial?.let { !folderPickerProfileAvailable(it) } == true) appWidgetPicker?.dismiss()
            pendingHomeFeed = null
            cancelDrawerGesture()
            folderProfileRevision++
            if (drawer.isOpen) activePopup?.dismiss() else activePopup?.let { popup ->
                val target = popup.appActionState?.target
                if (target != null && !popupAppActions.isCurrent(target)) popup.dismiss()
            }
        }
        drawer.onItemDragStarted = drawerDragStart@{ app, _ ->
            if (!pageGestureIsCurrent(controller.workspacePageEpoch)) return@drawerDragStart
            val canonical = drawerCatalogue.firstOrNull { it.key == app.key } ?: return@drawerDragStart
            val source = DragSource(canonical, Container.WORKSPACE, -1, renderedState.activePageId, fromDrawer = true, pageEpoch = controller.workspacePageEpoch)
            dragSource = source
            if (renderedState.grid.subgrid && renderedState.pageIds.isNotEmpty()) {
                edgePageDrag = EdgePageDrag(homePin = source)
                backCallback.isEnabled = true
            }
        }
        drawer.onItemDragReleased = { app, anchor ->
            onDragReleased(Container.WORKSPACE, anchor.left.toFloat(), anchor.top.toFloat(), moved = false, cancelled = false, app, anchor)
            refreshFolderAppearanceWhenIdle()
        }
        drawer.onItemDragCancelled = ::cancelDrawerGesture
        drawer.onOpenedChanged = ::onDrawerOpenedChanged
        drawer.onSearchPresentationChanged = {
            // Opening captures Home focus in onDrawerOpenedChanged before hiding its controls.
            if (!drawer.isOpen || homeContent.descendantFocusability == FrameLayout.FOCUS_BLOCK_DESCENDANTS) updateDrawerPresentation()
        }
        drawer.onProfileAccessChanged = { eligible ->
            val visibleProfiles = if (drawer.profileAccessPending) emptySet() else eligible
            workspace.setVisibleProfiles(visibleProfiles)
            dock.setVisibleProfiles(visibleProfiles)
            restoreHomeShortcut(renderedState)
            feed?.submitApps(drawerCatalogue, hiddenDrawerApps, visibleProfiles)
            updateLegacyProfileWatch()
            folderProfileRevision++
            if (homeResumed) {
                if (!drawer.profileAccessPending && homeUiState.rename?.drawerTarget == null && homeUiState.rename?.key?.userSerial?.let { it !in eligible } == true) {
                    dismissHomeRename(force = true)
                }
                renderFolderUi(renderedState)
            }
            if (homeResumed && eligible.any { serial ->
                    (serial == drawer.workProfileUserSerial || serial in drawer.legacyOtherSerials) && drawerCatalogue.none { it.key.userSerial == serial }
                }) controller.refreshCatalogue()
        }

        dragLayer.setOnDragListener(drawerShortcutListener)
        dragLayer.isDragActive = { dragSource != null || workspace.isDragging || catalogShortcutDragging }
        dragLayer.isDrawerHoldArmed = { dragSource?.fromDrawer == true && dragSource?.systemDrag != true }
        dragLayer.cancelSystemDragOnTouch = {
            if (dragSource?.systemDrag == true || catalogShortcutDragging) {
                onRootDragCancelled()
                true
            } else false
        }
        dragLayer.dragTouchHandler = drawerDrag@{ ev ->
            if (dragSource?.fromDrawer != true || dragSource?.popupSource != null) return@drawerDrag
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (!rootDragMoved) {
                        drawer.transferHeldDrawerAppToRoot()
                        rootDragMoved = true
                        drawer.close()
                    }
                    if (renderedState.grid.subgrid) edgePageDrag?.let {
                        val bounds = boundsInRoot(workspace)
                        updateEdgeDwell(it, ev.x - bounds.left, ev.y - bounds.top)
                    }
                    updateDragTarget(ev.x, ev.y)
                }
                MotionEvent.ACTION_UP -> onRootDragReleased(ev.x, ev.y)
                MotionEvent.ACTION_CANCEL -> onRootDragCancelled()
            }
        }

        onBackPressedDispatcher.addCallback(this, backCallback)

        applySystemBarInsets()
        applyWorkspacePadding()
        applyWidgetCornerRadius()

        dockPreferences.initializeIconScaleLink()
        workspacePreferences.registerListener(workspacePreferenceListener)
        appearance.registerIconPackListener(iconPackPreferenceListener)
        homeUiState.folderRenameAccess.powerManager = applicationContext.getSystemService(PowerManager::class.java)
        if (sessionUnlocked) {
            registerScreenOffRelock()
            if (homeUiState.folderRenameAccess.powerManager?.isInteractive != true) {
                sessionUnlocked = false
                unregisterScreenOffRelock()
            }
        }
        applyWorkspaceLock()
        hiddenDrawerApps = drawerPreferences.hiddenApps
        drawer.gridConfiguration = drawerPreferences.grid
        drawer.foldersFirst = drawerPreferences.foldersFirst
        drawer.workAppsInOwnTab = drawerPreferences.workAppsInOwnTab
        drawer.showFrequentApps = drawerPreferences.showFrequentApps
        drawer.fastScrollbar = drawerPreferences.fastScrollbar
        drawer.layoutMode = drawerPreferences.layoutMode
        drawer.tabBarPlacement = drawerPreferences.tabBarPlacement
        drawer.keyboardOnOpen = drawerPreferences.keyboardOnOpen
        drawer.externalSearchActions = drawerPreferences.externalSearchActions
        applyDockVisibility()
        applyDockCapacity()
        applyHomeOrientation()
        applyIconScales()
        applyPageIndicatorStyle()

        // Open before hierarchy restoration so Android can restore the search text and focus.
        if (savedInstanceState?.getBoolean(DRAWER_OPEN_STATE) == true) drawer.open(showKeyboard = false)
        savedInstanceState?.getBundle(FEED_OPEN_STATE)?.let {
            window.setSoftInputMode((window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE.inv()) or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            openFeed(force = true, showKeyboard = false)
            setCardsReturn(savedInstanceState.getString(EXTRA_CARDS_FROM_SETTINGS))
            feed?.restoreFeedState(it)
            val id = savedInstanceState.getInt(FEED_RETURN_FOCUS_STATE, View.NO_ID)
            if (id != View.NO_ID) findViewById<View>(id)?.let { view -> feedReturnFocus = view }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val observedPageEpoch = controller.workspacePageEpoch
                launch {
                    var lastEpoch = observedPageEpoch
                    controller.workspacePageGestureState.collect { gestureState ->
                        if (gestureState.restoreInProgress || gestureState.epoch != lastEpoch) {
                            lastEpoch = gestureState.epoch
                            cancelWorkspaceGesturesForRestore()
                        }
                    }
                }
                launch {
                    controller.state.collect { render(it) }
                }
                launch { homeUiState.pendingWidgetEditor.collect { tryStartPendingWidgetEditor() } }
                launch { controller.workspacePageVisuals.collect { pageDragSession?.validatePages(controller.currentWorkspacePageVisuals) } }
                launch {
                    val graph = VesnaApplication.graph(this@HomeActivity)
                    val artwork = PinIconArtwork(applicationContext)
                    var lastApps: List<LauncherApp>? = null
                    var lastRevision: Long? = null
                    combine(controller.drawerApps, graph.database.drawerAppOverrideDao().observeAll(),
                        graph.packageChangeMonitor.revision) { apps, rows, revision -> Triple(apps, rows, revision) }
                        .collectLatest { (apps, rows, revision) ->
                            drawerOverrideRows = rows
                            if (lastApps != apps) {
                                lastApps = apps
                                updateAppCatalogue(apps)
                            }
                            if (homeResumed) renderFolderUi(renderedState)
                            if (lastRevision != revision) {
                                artwork.clear()
                                lastRevision = revision
                            }
                            val byKey = rows.associateBy { AppKey(it.packageName, it.className, it.userSerial) }
                            val projected = withContext(Dispatchers.IO) {
                                buildMap {
                                    for (app in apps) {
                                        currentCoroutineContext().ensureActive()
                                        if (app.key.shortcutId != null || app.key.legacyId != null) continue
                                        val row = byKey[app.key] ?: continue
                                        val icon = row.iconOverride?.let { artwork.resolve(it, app.key.userSerial) }
                                        val labeled = app.withDrawerLabel(this@HomeActivity, row.customLabel)
                                        put(app.key, if (icon == null) labeled else labeled.copy(icon = icon))
                                    }
                                }
                            }
                            if (controller.drawerApps.value == apps) drawer.submitAppOverrides(apps, projected)
                        }
                }
                launch {
                    val revision = VesnaApplication.graph(this@HomeActivity).packageChangeMonitor.revision
                    var lastRevision = revision.value
                    revision.collect { currentRevision ->
                        if (currentRevision != lastRevision) {
                            lastRevision = currentRevision
                            activePopup?.let { popup ->
                                val state = popup.appActionState
                                val target = state?.target
                                if (state != null && target != null && (!popupAppActions.isCurrent(target) ||
                                    (state.uninstall && !popupAppActions.canUninstall(target)) ||
                                    (state.store && !popupAppActions.canOpenStore(target))
                                )) popup.dismiss()
                            }
                        }
                    }
                }
                launch {
                    controller.messages.collect { message -> showMessage(message) }
                }
                launch {
                    // Notification dots (#200): rebind the visible tiles on every
                    // badge-state change (a posted or removed notification, the
                    // toggle, or a grant change).
                    NotificationBadges.updates.collect {
                        activePopup?.takeIf { it.containsNotificationContent }?.dismiss()
                        drawer.refreshNotificationDots()
                        dock.refreshNotificationDots()
                        workspace.refreshNotificationDots()
                        folderDialog?.refreshNotificationDots()
                    }
                }
            }
        }
        if (workspacePreferences.setupPending) showFirstRunSetup()
    }

    private fun showFirstRunSetup() {
        val host = ComposeView(this).apply { id = R.id.first_run_setup }
        host.setContent {
            VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                FirstRunSetup(workspacePreferences, drawerPreferences, appearance) {
                    lifecycleScope.launch {
                        VesnaApplication.graph(this@HomeActivity).workspaceRepository.initializeFreshSetupDefaults()
                        workspacePreferences.finishSetup()
                        (host.parent as? ViewGroup)?.removeView(host)
                        if (appearance.iconShape != iconShape) {
                            requestThemeRecreation()
                        } else {
                            drawer.layoutMode = drawerPreferences.layoutMode
                            controller.refreshCatalogue()
                            maybeShowGestureHint()
                        }
                    }
                }
            }
        }
        dragLayer.addView(host, 0, 0)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && activePopup == null && pendingPageMenu?.isActive == true) {
            pendingPageMenu?.cancel()
            pendingPageMenu = null
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN && ::workspace.isInitialized && workspace.isWidgetResizing) {
            val location = IntArray(2)
            workspace.getLocationOnScreen(location)
            if (event.rawX < location[0] || event.rawX >= location[0] + workspace.width ||
                event.rawY < location[1] || event.rawY >= location[1] + workspace.height
            ) {
                workspace.endWidgetResize()
                widgetResizeOutsideTouch = true
            }
        }
        if (widgetResizeOutsideTouch) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                widgetResizeOutsideTouch = false
            }
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        (homeUiState.rename?.toBundle() ?: restoredHomeRename)?.let { outState.putBundle("home_rename", it) }
        homeUiState.folderRename?.toBundle()?.let { outState.putBundle("folder_rename", it) }
        homeUiState.folderEdit?.let { outState.putBundle("folder_edit", it.toBundle()) }
        homeUiState.folderAppSelection?.let { outState.putBundle("folder_selection", it.toBundle()) }
        if (homeUiState.folderAppSelection != null) {
            homeUiState.openFolderId?.let { outState.putLong("folder_selection_origin", it) }
        }
        homeUiState.pendingConfiguredShortcut?.let { outState.putBundle("configured_shortcut", it.toBundle()) }
        outState.putBoolean(DRAWER_OPEN_STATE, drawer.isOpen)
        val pending = widgetHostManager.pending()
        outState.putString(WIDGET_OPERATION_STATE, pending?.token)
        outState.putString(WIDGET_PHASE_STATE, pending?.phase?.name)
        pendingFeedWidgetId?.let { outState.putInt(FEED_WIDGET_PENDING_STATE, it) }
        feed?.let { overlay ->
            outState.putBundle(FEED_OPEN_STATE, overlay.saveFeedState())
            outState.putString(EXTRA_CARDS_FROM_SETTINGS, cardsSettingsQuery)
            feedReturnFocus?.id?.takeIf { it != View.NO_ID }?.let { outState.putInt(FEED_RETURN_FOCUS_STATE, it) }
        }
        homeUiState.dockPage = dock.currentPage
        drawer.saveResultViewport(outState)
        homeUiState.drawerAppFocus = drawer.focusedAppKey()
        homeUiState.shortcutFocus = pendingShortcutFocus ?: focusedHomeShortcut()
        folderDialog?.let { homeUiState.focusedMemberId = it.focusedMemberId() }
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        // Resolve the viewport and focused result after Android restores the search field.
        val focus = homeUiState.drawerAppFocus
        homeUiState.drawerAppFocus = null
        drawer.restoreResults(savedInstanceState, focus)
    }

    override fun onResume() {
        super.onResume()
        homeResumed = true
        syncFeedCardConditionObservers()
        refreshFeedCardConditions()
        reconcileFeedWidgets()
        homeUiState.activeHome = WeakReference(this)
        homeUiState.rename?.takeIf { it.saveSucceeded || it.editor.saveFailed }?.let { finishPinRename(it) }
        renderFolderUi(renderedState)
        autoLocation.start(locationChanged, appearance.themeMode == ThemeMode.AUTO && appearance.locationEnhancement)
        feed?.refreshMedia()
        feed?.refreshSearchStyle()
        maybeShowGestureHint()
        // Android delivers a Home intent before resume. Returning via Back
        // does not confirm the viewport staged by an auto-closed launch.
        drawer.discardUnconfirmedAutoCloseViewport()
        // A pack picked in Settings only changes artwork; rebuild the catalogue in
        // place. Runs before the theme recreate below so a recreation, which
        // re-reads the preference into appliedIconPack, cannot swallow it.
        if (appearance.iconPack != appliedIconPack) {
            appliedIconPack = appearance.iconPack
            controller.refreshAppArtwork()
        }
        // Settings can change the preference while Home is on the back stack.
        if (appearance.themeMode != themeMode || appearance.resolveTheme().nightOverride != appliedThemeMode.nightOverride ||
            appearance.iconShape != iconShape || appearance.customIconShape != customIconShape || appearance.palette != palette ||
            !loadPalette(this, appearance.palette).sameColors(appliedPaletteColors)
        ) {
            requestThemeRecreation()
            return
        }
        homeSystemBars.resume()
        applyHomeLabelOptions()
        applyWorkspacePadding()
        dock.dockPadding = dockPreferences.padding
        applyWidgetCornerRadius()
        applyAppNameVisibility(appearance.showAppNames)
        drawer.labelStyle = drawerPreferences.labelStyle
        drawer.gridConfiguration = drawerPreferences.grid
        drawer.foldersFirst = drawerPreferences.foldersFirst
        drawer.workAppsInOwnTab = drawerPreferences.workAppsInOwnTab
        drawer.showFrequentApps = drawerPreferences.showFrequentApps
        drawer.fastScrollbar = drawerPreferences.fastScrollbar
        drawer.layoutMode = drawerPreferences.layoutMode
        drawer.tabBarPlacement = drawerPreferences.tabBarPlacement
        drawer.rememberPosition = drawerPreferences.rememberPosition
        drawer.keyboardOnOpen = drawerPreferences.keyboardOnOpen
        drawer.externalSearchActions = drawerPreferences.externalSearchActions
        drawer.refreshSurfaceStyle()
        applyHomeSurfaceStyle()
        if (feed == null) applySystemBarAppearance(drawerOpened = drawer.isOpen && !drawer.isWindowSearchOpen)
        applyDockBackground()
        applyDockVisibility()
        applyDockCapacity()
        applyHomeOrientation()
        applyWorkPausedState()
        applyIconScales()
        folderAppearanceRefreshPending = true
        refreshFolderAppearanceWhenIdle()
        if (!refreshHiddenDrawerApps()) feed?.submitApps(drawerCatalogue, hiddenDrawerApps, drawer.eligibleProfileSerials)
        // The Home role can change while Home is on the back stack; reconcile
        // the saved action pins with what Android still reports.
        controller.recheckAppActions()
        // Re-enumerate the catalogue outside the package-event pipeline (#203):
        // a framework that loses package events (observed on a wedged AVD session)
        // self-heals here instead of needing a framework restart. Full pass: no
        // pending-icon flicker on the already-rendered drawer.
        if (pendingHomeFeed != null) {
            workspace.post {
                if (pendingHomeFeed != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    ViewCompat.getRootWindowInsets(workspace)?.let { insets ->
                        homeImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
                        completePendingHomeFeed(insets)
                    }
                }
            }
        }
        controller.refreshCatalogue()
        updateLegacyProfileWatch()
    }

    internal fun onThemeTimeChanged() {
        feed?.refreshCardHours()
        drawer.refreshCardHours()
        autoLocation.update(appearance.themeMode == ThemeMode.AUTO && appearance.locationEnhancement)
        if (appearance.themeMode != themeMode || appearance.resolveTheme().nightOverride != appliedThemeMode.nightOverride) {
            requestThemeRecreation()
        }
    }

    private fun refreshFeedCardConditions() {
        feed?.refreshCardHours()
        if (::drawer.isInitialized) drawer.refreshCardHours()
    }

    private fun readFeedCardsForHome(): List<FeedCard>? {
        val store = FeedCards(getSharedPreferences("feed_cards", MODE_PRIVATE))
        return try {
            val saved = store.load()
            val recovery = store.recoveryCards()
            if (recovery.isEmpty()) saved else saved + recovery
        } catch (_: ClassCastException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    private fun reconcileFeedWidgets() {
        // A failed read cannot authorize deleting allocations.
        val cards = readFeedCardsForHome() ?: return
        val retainedIds = cards.mapNotNull { it.widget?.appWidgetId }.toMutableSet()
        retainedIds.addAll(feed?.retainedWidgetIds().orEmpty())
        pendingFeedWidgetId?.let(retainedIds::add)
        feedWidgetHost.reconcile(retainedIds)
    }

    private fun syncFeedCardConditionObservers() {
        if (!homeResumed) return
        val cards = readFeedCardsForHome() ?: return
        val needsWifi = cards.any { it.conditions.wifiConnected }
        val needsBluetooth = cards.any { it.conditions.bluetoothConnected }

        if (needsWifi) {
            if (feedCardNetworkCallback == null) {
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        runOnUiThread { refreshFeedCardConditions() }
                    }

                    override fun onLost(network: Network) {
                        runOnUiThread { refreshFeedCardConditions() }
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        runOnUiThread { refreshFeedCardConditions() }
                    }
                }
                val request = android.net.NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build()
                (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).registerNetworkCallback(request, callback)
                feedCardNetworkCallback = callback
            }
        } else {
            feedCardNetworkCallback?.let { callback ->
                try {
                    (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(callback)
                } catch (_: IllegalArgumentException) {
                }
                feedCardNetworkCallback = null
            }
        }

        if (needsBluetooth && hasBluetoothConnectionPermission(this)) {
            if (!feedBluetoothReceiverRegistered) {
                val filter = IntentFilter().apply {
                    addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                    addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                }
                ContextCompat.registerReceiver(this, feedCardBluetoothReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                feedBluetoothReceiverRegistered = true
            }
        } else if (feedBluetoothReceiverRegistered) {
            try {
                unregisterReceiver(feedCardBluetoothReceiver)
            } catch (_: IllegalArgumentException) {
            }
            feedBluetoothReceiverRegistered = false
        }
    }

    private fun stopFeedCardConditionObservers() {
        feedCardNetworkCallback?.let { callback ->
            try {
                (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(callback)
            } catch (_: IllegalArgumentException) {
            }
            feedCardNetworkCallback = null
        }
        if (feedBluetoothReceiverRegistered) {
            try {
                unregisterReceiver(feedCardBluetoothReceiver)
            } catch (_: IllegalArgumentException) {
            }
            feedBluetoothReceiverRegistered = false
        }
    }

    private fun requestThemeRecreation() {
        if (!themeRecreationRequested && !isFinishing && !isDestroyed) {
            themeRecreationRequested = true
            recreate()
        }
    }

    private fun refreshFolderAppearanceWhenIdle() {
        if (!folderAppearanceRefreshPending || renderedState.isDragPagePreview || dragSource != null || edgePageDrag != null ||
            workspace.isDragging || draggedDockFolder != null || folderMemberDrag != null || pageDragSession != null ||
            !pageGestureIsCurrent(controller.workspacePageEpoch)
        ) return
        folderAppearanceRefreshPending = false
        workspace.bind(renderedState.grid, renderedState.workspaceCells, renderedState.isDragPagePreview, renderedState.folderContents, renderedState.workspaceWidgets)
        dock.bind(renderedState.dock.entries, renderedState.folderContents, renderedState.dock.slots)
        folderDialog?.refreshAppearance()
    }

    /** Shows or hides the dock strip; hidden docks keep their pins. */
    private fun applyDockVisibility() {
        dock.visibility = if (dockPreferences.visible) View.VISIBLE else View.GONE
        applySearchBarPlacement()
        if (::homeControls.isInitialized) updateWorkspaceBottom()
        homeContent.invalidate()
    }

    /** Applies the number of visible dock columns and pages. */
    private fun applyDockCapacity() {
        dock.capacity = renderedState.dockCapacity
        dock.pageCount = renderedState.dockPageCount
        dock.infiniteScroll = dockPreferences.infiniteScroll
        updateDockGeometry()
    }

    private fun bindWorkProfileActions(serial: Long?) {
        val profile = try {
            serial?.let { userManager.getUserForSerialNumber(it) }
                ?.takeIf { it != Process.myUserHandle() && it in userManager.userProfiles }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        // The quiet-mode APIs need API 28; older devices have no Turn-off affordance.
        drawer.onTurnOffWorkApps = profile
            ?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.P }
            ?.let { handle ->
                turnOff@{
                    val expectedSerial = serial ?: return@turnOff
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        try {
                            if (drawer.workProfileUserSerial != expectedSerial ||
                                expectedSerial !in drawer.eligibleProfileSerials ||
                                userManager.getUserForSerialNumber(expectedSerial) != handle ||
                                handle !in userManager.userProfiles
                            ) return@turnOff
                            userManager.requestQuietModeEnabled(true, handle)
                            applyWorkPausedState()
                        } catch (e: SecurityException) {
                            openWorkProfileSettings(this)
                        }
                    }
                }
            }
    }

    private fun applyWorkPausedState() {
        // The quiet-mode APIs require API 28; API 26/27 devices keep the plain
        // dimmed tiles (no banner, no resume affordance).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val serial = drawer.workProfileUserSerial
        val pausedProfile = try {
            serial?.let { userManager.getUserForSerialNumber(it) }
                ?.takeIf { profile ->
                    profile != Process.myUserHandle() && profile in userManager.userProfiles &&
                        userManager.isQuietModeEnabled(profile)
                }
        } catch (_: SecurityException) {
            drawer.refreshProfileAccess()
            return
        } catch (_: IllegalStateException) {
            drawer.refreshProfileAccess()
            return
        } catch (_: IllegalArgumentException) {
            drawer.refreshProfileAccess()
            return
        }
        drawer.workAppsPaused = pausedProfile != null
        drawer.onResumeWorkApps = pausedProfile?.let { profile ->
            {
                if (serial != null && serial == drawer.workProfileUserSerial) resumeWorkApps(serial, profile)
                else drawer.refreshProfileAccess()
            }
        }
    }

    private fun resumeWorkApps(serial: Long, expectedProfile: android.os.UserHandle? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        try {
            val profile = userManager.getUserForSerialNumber(serial)
            if (profile == null || profile == Process.myUserHandle() ||
                (expectedProfile != null && profile != expectedProfile) ||
                profile !in userManager.userProfiles || !userManager.isQuietModeEnabled(profile)
            ) {
                drawer.refreshProfileAccess()
                return
            }
            // Android may start a credential challenge instead of resuming immediately.
            userManager.requestQuietModeEnabled(false, profile)
            applyWorkPausedState()
        } catch (_: SecurityException) {
            openWorkProfileSettings(this)
        } catch (_: IllegalArgumentException) {
            drawer.refreshProfileAccess()
        } catch (_: IllegalStateException) {
            drawer.refreshProfileAccess()
        }
    }

    private fun recoverWidgetWorkProfile(overview: HomeEditOverview, serial: Long, paused: Boolean) {
        if (homeEditOverview !== overview || !overview.isShowing) return
        overview.lifecycleScope.launch {
            val access = withContext(Dispatchers.IO) { drawerProfileAccess(applicationContext) }
            if (homeEditOverview !== overview || !overview.isShowing ||
                !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) return@launch
            overview.dismiss()
            if (access.unavailableWidgetWorkSerial() != serial || (serial in access.quietSerials) != paused) return@launch
            if (paused) resumeWorkApps(serial) else openWorkProfileSettings(this@HomeActivity, security = true)
        }
    }

    /**
     * Follow the device (the shipped default) or hold the launcher window portrait.
     * Home handles configuration changes in place (see the manifest), so switching
     * re-lays the workspace, dock, page controls and drawer out live, and a launch
     * from Home still gets the device orientation.
     */
    private fun applyHomeOrientation() {
        requestedOrientation = when (workspacePreferences.orientation) {
            HomeOrientation.SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            HomeOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (::workspace.isInitialized) applyWallpaperOffset()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::dock.isInitialized) return
        if (!loadPalette(this, palette).sameColors(appliedPaletteColors)) { recreate(); return }
        cancelPageTransitionsForLayout()
        workspace.cancelDrag()
        dock.cancelDrag()
        folderDialog?.cancelMemberDrag()
        onRootDragCancelled()
        clearEdgeDrag()
        applyHomeLayout(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
        applyHomeSurfaceStyle()
        applyDockBackground()
        ViewCompat.requestApplyInsets(findViewById(R.id.launcher_root))
        workspace.doOnPreDraw { applyWallpaperOffset() }
    }

    internal fun applyHomeLayout(landscape: Boolean, rotation: Int? = homeContent.display?.rotation) {
        landscapeDockOnLeft = landscape && rotation == Surface.ROTATION_270
        val areaParams = dockArea.layoutParams as FrameLayout.LayoutParams
        areaParams.width = if (landscape) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
        areaParams.height = if (landscape) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        areaParams.gravity = if (landscape) {
            if (landscapeDockOnLeft) Gravity.LEFT else Gravity.RIGHT
        } else Gravity.BOTTOM
        dockArea.layoutParams = areaParams
        dockArea.orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        dock.layoutParams = LinearLayout.LayoutParams(
            if (landscape) dock.railColumnWidth else ViewGroup.LayoutParams.MATCH_PARENT,
            if (landscape) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        dock.landscapeRail = landscape
        dock.railOnLeft = landscapeDockOnLeft
        val bar = searchBar ?: return
        val action = bar.findViewById<View>(R.id.home_search_action)
        val icon = bar.findViewById<View>(R.id.home_search_icon)
        bar.orientation = if (landscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        if (landscape) {
            bar.layoutParams = LinearLayout.LayoutParams(dpHome(48), ViewGroup.LayoutParams.MATCH_PARENT)
            configureLandscapeHomeSearchBar(bar)
        } else {
            bar.layoutParams = LinearLayout.LayoutParams(requireNotNull(portraitSearchBarParams))
            action.layoutParams = LinearLayout.LayoutParams(requireNotNull(portraitSearchActionParams))
            action.setPaddingRelative(
                portraitSearchActionPadding[0], portraitSearchActionPadding[1],
                portraitSearchActionPadding[2], portraitSearchActionPadding[3],
            )
            icon.layoutParams = FrameLayout.LayoutParams(requireNotNull(portraitSearchIconParams))
        }
        applyHomeSearchSurfaceInset(bar, landscape)
        applyHomeSearchAppearance()
        updateSystemBarInsetsForHome()
        applySearchBarPlacement()
    }

    private fun refreshPhysicalDockSide() {
        if (dock.landscapeRail && (homeContent.display?.rotation == Surface.ROTATION_270) != landscapeDockOnLeft) {
            applyHomeLayout(true)
            ViewCompat.requestApplyInsets(findViewById(R.id.launcher_root))
        }
    }

    private fun dpHome(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    /** Scale artwork without changing labels or saved placements; landscape rail columns follow the artwork. */
    private fun applyIconScales() {
        val home = workspacePreferences.iconScalePercent
        val homeScale = home / 100f
        val dockScale = dockPreferences.effectiveIconScalePercent(home) / 100f
        if ((workspace.iconScale != homeScale || dock.iconScale != dockScale) && pageDragSession != null) {
            cancelPageTransitionsForLayout()
        }
        workspace.iconScale = homeScale
        if (dock.iconScale != dockScale) {
            dock.iconScale = dockScale
            if (dock.landscapeRail) updateDockGeometry()
        }
        val drawerSize = if (drawerPreferences.followsHomeIconScale) home else drawerPreferences.iconScalePercent
        drawer.iconScale = drawerSize / 100f
    }

    override fun onPause() {
        if (homeUiState.activeHome?.get() === this) homeUiState.activeHome = null
        stopFeedCardConditionObservers()
        homeResumed = false
        updateLegacyProfileWatch()
        autoLocation.stop(locationChanged)
        homeSystemBars.pause()
        super.onPause()
    }

    override fun onDestroy() {
        if (homeUiState.activeFeed?.get() === feed) homeUiState.activeFeed = null
        if (::workspace.isInitialized && workspace.viewTreeObserver.isAlive) {
            workspace.viewTreeObserver.removeOnGlobalLayoutListener(homeIconGeometryLayoutListener)
        }
        clearEdgeDrag()
        unregisterScreenOffRelock()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            dockWallpaperColorsListener?.let { wallpaperManager.removeOnColorsChangedListener(it) }
        }
        workspacePreferences.unregisterListener(workspacePreferenceListener)
        appearance.unregisterIconPackListener(iconPackPreferenceListener)
        widgetHostManager.removeProvidersChangedListener(widgetProvidersChanged)
        VesnaApplication.graph(this).workspaceRepository.widgetSessionUnlocked = false
        widgetResultLauncher?.unregister()
        widgetConfigureResultLauncher?.unregister()
        homeSystemBars.destroy()
        LiveHomeIconGeometry.detach(this)
        super.onDestroy()
    }

    /** #177: the persisted lock gated by the current session's unlock. */
    private fun effectiveLayoutLocked(): Boolean =
        workspacePreferences.layoutLocked && !sessionUnlocked

    /** #177: unlocks layout editing for the current session (never persisted). */
    private fun unlockWorkspaceForSession() {
        sessionUnlocked = true
        registerScreenOffRelock()
        if (applicationContext.getSystemService(PowerManager::class.java)?.isInteractive != true) {
            sessionUnlocked = false
            unregisterScreenOffRelock()
            return
        }
        applyWorkspaceLock()
        showSnackbar(R.string.workspace_session_unlocked, null)
    }

    private fun relockAfterLaunch() {
        if (sessionUnlocked && workspacePreferences.autoRelock) relockWorkspaceForSession()
    }

    /** #177: relocks after an app launch or the display turning off. */
    private fun relockWorkspaceForSession() {
        if (!sessionUnlocked) return
        sessionUnlocked = false
        applyWorkspaceLock()
        unregisterScreenOffRelock()
        showSnackbar(R.string.workspace_relocked, null)
    }

    private fun registerScreenOffRelock() {
        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    private fun unregisterScreenOffRelock() {
        try {
            unregisterReceiver(screenOffReceiver)
        } catch (e: IllegalArgumentException) {
            // Already unregistered.
        }
    }

    /** The locked-workspace notice with the deliberate Unlock action (#177). */
    private fun showLockedWorkspaceSnackbar() {
        snackbarJob?.cancel()
        snackbarJob = lifecycleScope.launch {
            val result = homeSnackbar.showSnackbar(
                getString(R.string.workspace_layout_locked),
                actionLabel = getString(R.string.workspace_unlock_action),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) unlockWorkspaceForSession()
        }
    }

    private fun applyHomeSurfaceStyle() {
        val style = surfaceStyle.get(StyleSurface.HOME)
        val referenceBackground = homeLabelReferenceBackground(style.surface)
        workspace.applyWallpaperLabelColor(style.text, style.minimumTextContrast, style.minimumTextToneDifference, referenceBackground)
        dock.applyWallpaperLabelColor(style.text, style.minimumTextContrast, style.minimumTextToneDifference, referenceBackground)
        applyHomeSearchAppearance()
    }

    private fun applyHomeSearchAppearance() {
        val appearance = surfaceStyle.homeSearchAppearance
        dockArea.clipChildren = !appearance.shadow
        val bar = searchBar ?: return
        bindHomeBarActions(bar, workspacePreferences.homeSearchBarActions, ::relockAfterLaunch, ::openDrawer)
        bar.findViewById<View>(R.id.home_search_action).contentDescription = getString(
            if (workspacePreferences.homeSearchGoogleInterface) R.string.home_search_google_action else R.string.search_bar_hint
        )
        applyHomeSearchBarStyle(bar, surfaceStyle.getSearchBar(StyleSurface.HOME_SEARCH), appearance, options = surfaceStyle.homeSearchOptions)
    }

    private fun setupDockBackground() {
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val overviewScrim = appliedPaletteColors.scheme(dark).scrim.copy(alpha = 0.32f).toArgb()
        dockBackground = DockBackgroundDrawable(dockBackgroundStyle, dockBackgroundDefaultColor(this, appearance.themeMode, appearance.palette))
        homeContent.background = object : DrawableWrapper(dockBackground) {
            override fun draw(canvas: Canvas) {
                if (homeEditOverview != null) {
                    canvas.drawColor(overviewScrim)
                    return
                }
                if (!dockBackgroundStyle.enabled || dock.visibility != View.VISIBLE) return
                val behindNavigation = dockBackgroundStyle.drawBehindNavigationBar
                val horizontalPadding = if (dockBackgroundStyle.padding) dpHome(workspace.workspacePaddingHorizontalDp) else 0
                val verticalPadding = if (dockBackgroundStyle.padding) dpHome(workspace.workspacePaddingVerticalDp) else 0
                val leftEdge = if (behindNavigation) 0 else navigationInsets.left
                val rightEdge = homeContent.width - if (behindNavigation) 0 else navigationInsets.right
                val bottomInset = if (behindNavigation) nonNavigationInsets.bottom else safeHomeInsets.bottom
                val left = if (!dock.landscapeRail || landscapeDockOnLeft) leftEdge else dockArea.left
                val right = if (!dock.landscapeRail || !landscapeDockOnLeft) rightEdge else dockArea.right
                val topInset = if (behindNavigation) nonNavigationInsets.top else safeHomeInsets.top
                val top = dockArea.top + if (dock.landscapeRail) topInset else 0
                dockBackground.setBounds(left + horizontalPadding, top + verticalPadding,
                    right - horizontalPadding, dockArea.bottom - bottomInset - verticalPadding)
                super.draw(canvas)
            }
        }
        applyDockBackground()
    }

    private fun applyDockBackground() {
        dockBackgroundStyle = dockPreferences.backgroundStyle
        dockBackground.update(dockBackgroundStyle, dockBackgroundDefaultColor(this, appearance.themeMode, appearance.palette))
        homeContent.invalidate()
    }

    /** #186: builds the persistent search bar and places it per the setting. */
    private fun setupSearchBar() {
        val bar = layoutInflater.inflate(R.layout.view_home_search_bar, dockArea, false) as LinearLayout
        val action = bar.findViewById<View>(R.id.home_search_action)
        val icon = bar.findViewById<View>(R.id.home_search_icon)
        action.setOnClickListener {
            if (workspacePreferences.homeSearchGoogleInterface) {
                if (launchHomeGoogleSearch(this)) relockAfterLaunch()
            } else openDrawerWithSearch()
        }
        portraitSearchBarParams = LinearLayout.LayoutParams(bar.layoutParams as LinearLayout.LayoutParams)
        portraitSearchActionParams = LinearLayout.LayoutParams(action.layoutParams as LinearLayout.LayoutParams)
        portraitSearchIconParams = FrameLayout.LayoutParams(icon.layoutParams as FrameLayout.LayoutParams)
        portraitSearchActionPadding = intArrayOf(action.paddingStart, action.paddingTop, action.paddingEnd, action.paddingBottom)
        searchBar = bar
        dockArea.addView(bar)
        applySearchBarPlacement()
    }

    /** #186: applies the saved search bar placement (below/above the dock or off). */
    private fun applySearchBarPlacement() {
        val bar = searchBar ?: return
        val area = dockArea
        dockLayoutDirection = area.layoutDirection
        val placement = workspacePreferences.searchBarPlacement
        if (!dock.landscapeRail) {
            val params = bar.layoutParams as LinearLayout.LayoutParams
            val topMargin = if (placement == HomeSearchBarPlacement.BELOW_DOCK && dock.visibility == View.VISIBLE) {
                dpHome(21)
            } else {
                requireNotNull(portraitSearchBarParams).topMargin
            }
            if (params.topMargin != topMargin) {
                params.topMargin = topMargin
                bar.layoutParams = params
            }
        } else {
            updateLandscapeSearchMargins(bar, placement)
        }
        if (placement == HomeSearchBarPlacement.OFF) {
            bar.visibility = View.GONE
        } else {
            bar.visibility = View.VISIBLE
            val precedes = if (dock.landscapeRail) {
                val outsidePrecedes = landscapeDockOnLeft != (area.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                if (placement == HomeSearchBarPlacement.BELOW_DOCK) outsidePrecedes else !outsidePrecedes
            } else {
                placement == HomeSearchBarPlacement.ABOVE_DOCK
            }
            if ((area.indexOfChild(bar) < area.indexOfChild(dock)) != precedes) {
                val focused = bar.findFocus()
                area.removeView(bar)
                if (precedes) area.addView(bar, 0) else area.addView(bar)
                focused?.requestFocus()
            }
        }
        homeContent.invalidate()
        if (::homeControls.isInitialized && ::pageControls.isInitialized) updateWorkspaceBottom()
    }

    private fun updateLandscapeSearchMargins(bar: View, placement: HomeSearchBarPlacement) {
        val fullInner = dpHome(LANDSCAPE_SEARCH_INNER_GAP_DP) - dpHome(LANDSCAPE_SEARCH_SURFACE_INSET_DP)
        val fullOuter = dpHome(LANDSCAPE_SEARCH_OUTER_GAP_DP) - dpHome(LANDSCAPE_SEARCH_SURFACE_INSET_DP)
        // Reserve 48dp targets for the search hit box and visible dock viewport before optional margins.
        val budget = if (homeContent.measuredWidth > 0) {
            val contentWidth = homeContent.measuredWidth - homeContent.paddingLeft - homeContent.paddingRight
            (contentWidth - dpHome(48) - if (dock.visibility == View.VISIBLE) dpHome(48) else 0).coerceAtLeast(0)
        } else {
            fullInner + fullOuter
        }
        val inner = minOf(fullInner, budget)
        val outer = minOf(fullOuter, budget - inner)
        val searchOnLeft = landscapeDockOnLeft == (placement == HomeSearchBarPlacement.BELOW_DOCK)
        val left = if (searchOnLeft) outer else inner
        val right = if (searchOnLeft) inner else outer
        val params = bar.layoutParams as LinearLayout.LayoutParams
        if (params.leftMargin != left || params.rightMargin != right) {
            params.leftMargin = left
            params.rightMargin = right
            bar.layoutParams = params
        }
    }

    private fun openWidgetSearch() {
        if (feed != null || homeEditOverview != null || workspace.isWidgetResizing ||
            drawer.isHomeOwnedWindow?.invoke() == true || controller.workspacePageGestureState.value.restoreInProgress
        ) return
        openDrawerWithSearch()
    }

    /** #186: opens the drawer with the search field focused. */
    private fun openDrawerWithSearch() {
        if (dragSource == null && !workspace.isDragging && edgePageDrag == null && !renderedState.isDragPagePreview) {
            drawer.openSearch()
        }
    }

    /** #228: a one-time hint compensating the removed bottom pills. */
    private var gestureHintShown = false

    private fun maybeShowGestureHint() {
        if (gestureHintShown || workspacePreferences.setupPending) return
        val prefs = getSharedPreferences("vesna_launcher", MODE_PRIVATE)
        if (prefs.getBoolean("gesture_hint_shown", false)) return
        gestureHintShown = true
        prefs.edit().putBoolean("gesture_hint_shown", true).apply()
        snackbarJob = lifecycleScope.launch {
            homeSnackbar.showSnackbar(
                getString(R.string.gesture_hint_message),
                duration = SnackbarDuration.Long,
            )
        }
    }

    /** #183: runs the action bound to a recognised Home gesture. */
    private fun handleGesture(gesture: GestureId) {
        pendingHomeFeed = null
        // The gestures never fire over an open dialog, popup, folder or drag session.
        if (dragSource != null || workspace.isDragging || edgePageDrag != null ||
            folderDialog != null || activePopup != null || folderEditHost != null ||
            renameHost != null || appPickerHost != null || backCallback.isEnabled ||
            pageDragSession != null || renderedState.isDragPagePreview ||
            controller.workspacePageGestureState.value.restoreInProgress ||
            ViewCompat.getRootWindowInsets(workspace)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        ) return
        val assigned = workspacePreferences.gestureBindingValue(gesture)
        val binding = if (gesture == GestureId.SWIPE_UP && !assigned.isAssigned &&
            workspacePreferences.drawerOpensBySwipe
        ) {
            GestureBinding(GestureAction.OPEN_DRAWER)
        } else assigned
        performGestureHaptic(workspace, gesture, binding, workspacePreferences)
        performGestureBinding(binding)
    }

    private fun performGestureBinding(binding: dev.vladon.vesna.launcher.settings.GestureBinding) {
        if (!binding.isTarget) {
            performGestureAction(binding.action, binding.pageTarget)
            return
        }
        val key = binding.target
        if (key == null) {
            announce(R.string.toast_shortcut_unavailable)
        } else if (key.shortcutId != null) {
            launchApp(LauncherApp(key, ""), folderShortcut = true)
        } else {
            val app = controller.gestureTargetApp(key)
            if (app == null) announce(R.string.toast_shortcut_unavailable) else launchApp(app)
        }
    }

    /** The single dispatcher for every bound gesture action (R-GESTURE-112.2). */
    private fun performGestureAction(
        action: dev.vladon.vesna.launcher.settings.GestureAction,
        pageTarget: dev.vladon.vesna.launcher.settings.PageTarget? = null,
    ) {
        when (action) {
            dev.vladon.vesna.launcher.settings.GestureAction.OPEN_DRAWER -> drawer.open()
            dev.vladon.vesna.launcher.settings.GestureAction.OPEN_SEARCH -> openDrawerWithSearch()
            dev.vladon.vesna.launcher.settings.GestureAction.OPEN_ASSISTANT -> if (launchHomeAssistant(this)) relockAfterLaunch()
            GestureAction.OPEN_FEED -> openFeed()
            dev.vladon.vesna.launcher.settings.GestureAction.OPEN_SETTINGS ->
                startActivity(Intent(this, dev.vladon.vesna.launcher.settings.SettingsActivity::class.java))
            dev.vladon.vesna.launcher.settings.GestureAction.EXPAND_NOTIFICATIONS -> expandNotifications()
            GestureAction.TOGGLE_NOTIFICATION_BAR -> { appearance.showNotificationBar = !appearance.showNotificationBar }
            GestureAction.EXPAND_QUICK_SETTINGS, GestureAction.RECENT_APPS, GestureAction.SCREEN_LOCK ->
                performSystemGesture(action)
            dev.vladon.vesna.launcher.settings.GestureAction.DEFAULT_PAGE -> lifecycleScope.launch {
                controller.selectMainPage()
            }
            GestureAction.DESKTOP_PREVIEWS -> {
                if (effectiveLayoutLocked()) showLockedWorkspaceSnackbar() else showLauncherMenu()
            }
            GestureAction.JUMP_TO_PAGE -> pageTarget?.let { controller.selectWorkspacePage(it) }
            GestureAction.TOGGLE_DOCK -> { dockPreferences.visible = !dockPreferences.visible }
            dev.vladon.vesna.launcher.settings.GestureAction.NONE -> {}
        }
    }

    private fun performSystemGesture(action: GestureAction) {
        val locked = try {
            getSystemService(KeyguardManager::class.java)?.let { it.isDeviceLocked || it.isKeyguardLocked }
        } catch (e: SecurityException) {
            null
        }
        val service = GestureAccessibilityService.instance
        when (performSystemGestureAction(action, Build.VERSION.SDK_INT, locked, service?.let { it::performGlobalAction })) {
            SystemGestureResult.PERFORMED -> Unit
            SystemGestureResult.LOCKED -> announce(R.string.gesture_action_device_locked)
            SystemGestureResult.SERVICE_UNAVAILABLE -> announce(R.string.gesture_action_service_unavailable)
            SystemGestureResult.UNSUPPORTED -> announce(R.string.gesture_action_screen_lock_unsupported)
            SystemGestureResult.FAILED -> announce(R.string.gesture_action_failed)
        }
    }

    private fun dispatchHomeButton(drawerWasOpen: Boolean) {
        val binding = workspacePreferences.homeButtonBindingValue()
        if (!binding.isAssigned || (drawerWasOpen && binding.action == GestureAction.OPEN_SEARCH)) return
        if (binding.action == GestureAction.JUMP_TO_PAGE) {
            binding.pageTarget?.let { target ->
                controller.selectWorkspacePage(target, workspacePreferences.homeButtonMainPageOnly)
            }
            return
        }
        val mainId = controller.mainPageId()
        val onMainPage = mainId == null || !renderedState.pageIds.contains(mainId) || renderedState.activePageId == mainId
        if (!onMainPage && mainId != null && workspacePreferences.homeButtonMainPageOnly &&
            binding.action != dev.vladon.vesna.launcher.settings.GestureAction.DEFAULT_PAGE
        ) {
            controller.selectWorkspacePage(mainId)
            return
        }
        if (!binding.isTarget && binding.action == GestureAction.OPEN_FEED) { openHomeFeedAfterIme(binding); return }
        performGestureBinding(binding)
    }

    private fun openHomeFeedAfterIme(binding: GestureBinding) {
        val root = findViewById<View>(R.id.launcher_root)
        val current = ViewCompat.getRootWindowInsets(workspace)
        if (!homeImeVisible && current?.isVisible(WindowInsetsCompat.Type.ime()) != true) {
            openFeed()
            return
        }
        pendingHomeFeed = PendingHomeFeed(
            renderedState.activePageId, controller.workspacePageEpoch, controller.mainPageId(),
            workspacePreferences.homeButtonMainPageOnly, binding, drawer.eligibleProfileSerials,
        )
        WindowCompat.getInsetsController(window, workspace).hide(WindowInsetsCompat.Type.ime())
        ViewCompat.requestApplyInsets(root)
    }

    private fun completePendingHomeFeed(insets: WindowInsetsCompat) {
        val pending = pendingHomeFeed ?: return
        if (insets.isVisible(WindowInsetsCompat.Type.ime()) ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) return
        findViewById<View>(R.id.launcher_root).post {
            if (pendingHomeFeed !== pending) return@post
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@post
            if (homeImeVisible ||
                ViewCompat.getRootWindowInsets(workspace)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            ) return@post
            pendingHomeFeed = null
            val current = controller.state.value
            if (workspacePreferences.homeButtonBindingValue() == pending.binding &&
                workspacePreferences.homeButtonMainPageOnly == pending.mainPageOnly &&
                controller.mainPageId() == pending.mainPageId &&
                renderedState.activePageId == pending.pageId &&
                current.activePageId == pending.pageId && !current.isDragPagePreview &&
                drawer.eligibleProfileSerials == pending.eligibleProfiles &&
                pageGestureIsCurrent(pending.pageEpoch) && canOpenFeed()
            ) openFeed()
        }
    }

    /**
     * #183: expands the notification shade from the swipe-down gesture via the
     * status bar service. The accessor is a greylist reflection — wrapped so a
     * future platform change degrades the gesture to a no-op instead of
     * crashing the launcher.
     */
    private fun expandNotifications() {
        val expanded = try {
            val statusBar = getSystemService("statusbar")
            if (statusBar == null) false else {
                statusBar.javaClass.getMethod("expandNotificationsPanel").invoke(statusBar)
                true
            }
        } catch (e: Exception) {
            false
        }
        if (!expanded) {
            GestureAccessibilityService.instance?.performGlobalAction(
                AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
            )
        }
    }

    /** #174: applies the saved page indicator style to the workspace indicator. */
    private fun applyPageIndicatorStyle() {
        pageIndicator.mode = workspacePreferences.pageIndicator
        pageDecoration.mode = workspacePreferences.pageIndicator
    }

    @androidx.annotation.VisibleForTesting
    internal var wallpaperOffsetObserver: ((Float) -> Unit)? = null

    /** Updates the wallpaper position for the current page or page drag. */
    private fun applyWallpaperOffset(mode: WallpaperScroll = workspacePreferences.wallpaperScroll) {
        val token = window?.decorView?.windowToken ?: return
        val session = pageDragSession
        val xOffset = if (session != null) {
            workspaceWallpaperOffset(session.pages, session.originalPageId, session.targetPageId, session.progress,
                session.rtl, mode)
        } else {
            workspaceWallpaperOffset(renderedState.pageIds, renderedState.activePageId, null, 0f,
                workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL, mode)
        }
        wallpaperManager.setWallpaperOffsets(token, xOffset, 0.5f)
        wallpaperOffsetObserver?.invoke(xOffset)
    }

    /** #173: applies the label typography to the workspace and dock tiles. */
    private fun applyLabelTypography() {
        labelFontScalePercent = workspacePreferences.labelFontScalePercent
        labelFont = workspacePreferences.labelFont
        workspace.labelFontScalePercent = labelFontScalePercent
        workspace.labelFont = labelFont
        dock.labelFontScalePercent = labelFontScalePercent
        dock.labelFont = labelFont
        workspace.refreshLabelTypography(labelFontScalePercent, labelFont)
        dock.refreshLabelTypography(labelFontScalePercent, labelFont)
    }

    private fun applyHomeLabelOptions() {
        workspace.refreshLabelOptions(workspacePreferences.labelShadow, workspacePreferences.labelSingleLine)
    }

    private fun applyWorkspaceLock() {
        val locked = effectiveLayoutLocked()
        VesnaApplication.graph(this).workspaceRepository.widgetSessionUnlocked = sessionUnlocked
        if (locked) {
            if (homeUiState.folderRenameAccess.allowed.getAndSet(false)) {
                homeUiState.folderRenameAccess.generation.incrementAndGet()
            }
            homeUiState.folderRenameAccess.sessionUnlocked.set(false)
        } else {
            homeUiState.folderRenameAccess.sessionUnlocked.set(sessionUnlocked)
            homeUiState.folderRenameAccess.allowed.set(true)
        }
        if (layoutLocked == locked) return
        layoutLocked = locked
        homeEditOverview?.dismiss()
        appWidgetPicker?.dismiss()
        activePopup?.dismiss()
        pendingPageMenu?.cancel()
        if (locked) {
            workspace.widgetMoveTarget = null
            workspace.isLongClickable = true
            workspace.endWidgetResize()
            workspace.cancelDrag()
            dock.cancelDrag()
            cancelDrawerGesture()
            dismissHomeRename(force = true)
            dismissFolderEdit()
            dismissAppPicker()
        }
        folderDialog?.layoutLocked = locked
        emptyHint.setText(if (locked) R.string.workspace_layout_locked else R.string.workspace_empty_hint)
    }

    override fun onStart() {
        super.onStart()
        widgetHostManager.addProvidersChangedListener(widgetProvidersChanged)
        themeTimeObserver.start()
        onThemeTimeChanged()
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, null)
        refreshPhysicalDockSide()
        widgetHostManager.startListening()
        feedWidgetHost.startListening()
        workspace.refreshWidgetHosts()
    }

    override fun onStop() {
        if (homeUiState.folderAppSelection == null) dismissAppPicker()
        pendingHomeFeed = null
        cancelPageTransitionsForLayout()
        onRootDragCancelled()
        clearEdgeDrag()
        homeEditOverview?.dismiss()
        appWidgetPicker?.dismiss()
        workspace.endWidgetResize()
        widgetResizeOutsideTouch = false
        workspace.widgetMoveTarget = null
        workspace.isLongClickable = true
        widgetHostManager.removeProvidersChangedListener(widgetProvidersChanged)
        widgetHostManager.stopListening()
        feedWidgetHost.stopListening()
        workspace.cancelDrag()
        dock.cancelDrag()
        folderDialog?.cancelMemberDrag()
        snackbarJob?.cancel()
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        themeTimeObserver.stop()
        super.onStop()
    }

    override fun onUserInteraction() {
        pendingHomeFeed = null
        pendingShortcutFocus = null
        super.onUserInteraction()
    }

    override fun onNewIntent(intent: Intent) {
        if (homeUiState.folderAppSelection == null) dismissAppPicker()
        pendingHomeFeed = null
        cancelDrawerGesture()
        super.onNewIntent(intent)
        if (intent.component?.className == DRAWER_SHORTCUT) {
            closeFeed()
            dismissFolderDialog()
            openDrawer()
            return
        }
        if (intent.action == SearchWidgetProvider.ACTION_SEARCH) {
            openWidgetSearch()
            return
        }
        if (intent.action == "dev.vladon.vesna.launcher.action.MANAGE_CARDS") {
            intent.action = null
            openCardsManager(intent.getStringExtra(EXTRA_CARDS_FROM_SETTINGS))
            return
        }
        val fromSystemHome = intent.hasCategory(Intent.CATEGORY_HOME)
        // Android pauses even the foreground launcher before delivering a repeat Home.
        val repeatHome = fromSystemHome && (homeResumed || hasWindowFocus())
        val drawerWasOpen = drawer.isOpen
        if (fromSystemHome || intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            closeFeed()
            homeEditOverview?.dismiss()
            appWidgetPicker?.dismiss()
            workspace.endWidgetResize()
            workspace.cancelDrag()
            snackbarJob?.cancel()
            pendingPageMenu?.cancel()
            pendingPageMenu = null
            activePopup?.dismiss()
            dismissHomeRename()
            dismissFolderEdit()
            dismissAppPicker()
            dismissFolderDialog()
        }
        if (fromSystemHome) {
            drawer.closeForHome()
            if (repeatHome && !workspacePreferences.setupPending) dispatchHomeButton(drawerWasOpen)
        } else {
            drawer.close()
        }
    }

    private fun showPopup(popup: VesnaPopupMenu) {
        pendingHomeFeed = null
        pageDecoration.hideNow()
        activePopup?.dismiss()
        activePopup = popup
        updateLegacyProfileWatch()
        popup.show {
            if (activePopup === popup) {
                activePopup = null
                updateLegacyProfileWatch()
            }
        }
    }

    private fun schedulePageMenu(show: suspend () -> Unit) {
        pendingPageMenu?.cancel()
        // Let the invoking popup finish handling its click before opening the next one.
        pendingPageMenu = lifecycleScope.launch(Dispatchers.Main) { show() }
    }

    private fun applyAppNameVisibility(visible: Boolean) {
        val homeVisible = visible && !workspacePreferences.hideHomeAppNames
        workspace.showAppNames = homeVisible
        dock.showAppNames = homeVisible && dockPreferences.showLabels
        if (showAppNames == visible) return
        showAppNames = visible
        folderDialog?.showAppNames = visible
    }

    // Rotation reloads Drawables without moving the pins the picker was opened over.
    private fun sameCatalogOccupants(before: Map<Int, CellContent>, after: Map<Int, CellContent>): Boolean =
        before.size == after.size && after.all { (index, cell) ->
            val old = before[index]
            if (old is CellContent.App && cell is CellContent.App) {
                old.pinId == cell.pinId && old.app.key == cell.app.key &&
                    old.exactX == cell.exactX && old.exactY == cell.exactY
            } else old == cell
        }

    private fun render(state: LauncherUiState) {
        pageDragSession?.validatePages(controller.currentWorkspacePageVisuals)
        val pageSession = pageDragSession
        if (state.isDragPagePreview && edgePageDrag == null) {
            if (pageSession != null && state.activePageId == pageSession.targetPageId) {
                pageSession.captureIncoming(state)
            }
            return
        }
        if (pageSession != null) {
            val expectedPage = if (pageSession.committed) pageSession.targetPageId else pageSession.originalPageId
            if (state.pageIds != pageSession.pages || state.grid != renderedState.grid ||
                state.activePageId != expectedPage && state.activePageId != pageSession.originalPageId
            ) {
                cancelPageTransitionsForLayout()
            } else if (pageSession.committed && state.activePageId == pageSession.targetPageId) {
                pageSession.captureIncoming(state)
            }
        }
        if (pageVisualsInvalidated) {
            val visuals = controller.currentWorkspacePageVisuals
            if (visuals == null || state.pageIds != visuals.pageIds || state.grid != visuals.grid ||
                state.newPagePreviewAfter == null && !visuals.matches(state)
            ) return
            pageVisualsInvalidated = false
        }
        val previous = renderedState
        val gridChanged = state.grid != previous.grid
        val geometryChanged = gridChanged || state.activePageId != previous.activePageId ||
            state.reservedWorkspaceCellsMask != previous.reservedWorkspaceCellsMask
        val cellsChanged = state.workspaceCells != previous.workspaceCells || state.workspaceWidgets != previous.workspaceWidgets
        if (geometryChanged || cellsChanged) {
            clearSubgridPreview()
            if (homeUiState.folderAppSelection == null && (appPickerHost != null || appPickerPending != null) &&
                (geometryChanged || !sameCatalogOccupants(previous.workspaceCells, state.workspaceCells))
            ) dismissAppPicker()
        }
        if (state.activePageId != previous.activePageId) {
            folderPickerPageRevision++
            if (!state.isDragPagePreview) pendingHomeFeed = null
            workspace.endWidgetResize()
            if (state.isDragPagePreview && state.activePageId == edgePageDrag?.requestedPage) {
                // Keep the stream but release the old tile's dim before its cell is rebound.
                workspace.clearDragAnchorHighlight()
                workspace.showDropHighlight(null)
            } else {
                workspace.cancelDrag()
                onRootDragCancelled()
                if (previous.pageIds.isNotEmpty()) {
                    if (renameHost != null && homeUiState.rename?.drawerTarget == null) dismissHomeRename()
                    dismissFolderEdit()
                }
                if (!state.isDragPagePreview && !previous.isDragPagePreview &&
                    homeUiState.openFolderId?.let { previous.folders[it]?.pageId } != null
                ) folderDialog?.dismiss()
            }
        }
        if (gridChanged) {
            // Resizing invalidates every coordinate a live drag aims at, and
            // moves anything a popup or draft is anchored to.
            workspace.endWidgetResize()
            workspace.cancelDrag()
            dock.cancelDrag()
            folderDialog?.cancelMemberDrag()
            onRootDragCancelled()
            activePopup?.dismiss()
            pendingPageMenu?.cancel()
            if (previous.pageIds.isNotEmpty()) {
                if (homeUiState.rename?.drawerTarget == null && restoredHomeRename?.getBoolean("drawer") != true) dismissHomeRename()
                dismissFolderEdit()
            }
            folderDialog?.dismiss()
        }
        renderedState = state
        updateLegacyProfileWatch()
        if (state.folderContents != previous.folderContents && folderEditHost != null) {
            folderProfileRevision++
        }
        appWidgetPickerSource?.let { source ->
            if (!pickerSourcePresent(state, source)) appWidgetPicker?.dismiss()
        }
        workspace.reservedCellsMask = state.reservedWorkspaceCellsMask
        // A geometry-only change rebinds the same cells so the grid still resizes.
        if (gridChanged || cellsChanged) {
            pageDragSession?.observeLiveSensitivity()
            workspace.bind(state.grid, state.workspaceCells, state.isDragPagePreview, state.folderContents, state.workspaceWidgets)
        } else if (state.folderContents != previous.folderContents) {
            workspace.refreshFolderThumbnails(previous.folderContents, state.folderContents)
        }
        tryStartPendingWidgetEditor()
        if (state.dockCapacity != previous.dockCapacity || state.dockPageCount != previous.dockPageCount) {
            dock.cancelDrag()
            onRootDragCancelled()
            dock.capacity = state.dockCapacity
            dock.pageCount = state.dockPageCount
            updateDockGeometry()
        }
        if (state.dock != previous.dock || state.folderContents != previous.folderContents) {
            dock.bind(state.dock.entries, state.folderContents, state.dock.slots)
        }
        if (state.pageIds.isNotEmpty()) {
            if (state.dockRepairPending && dockRepairNoticeJob?.isActive != true) {
                dockRepairNoticeJob = lifecycleScope.launch {
                    while (renderedState.dockRepairPending) {
                        val result = homeSnackbar.showSnackbar(
                            getString(R.string.dock_repair_notice),
                            actionLabel = getString(R.string.dock_repair_acknowledge),
                            withDismissAction = false,
                            duration = SnackbarDuration.Indefinite,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            controller.acknowledgeDockRepair()
                            controller.state.first { !it.dockRepairPending }
                            break
                        }
                    }
                }
            }
            pendingDockPage?.let { dock.showPage(it) }
            pendingDockPage = null
        }
        val appendAfter = state.newPagePreviewAfter
        emptyHint.visibility = if (pageDragSession == null && state.isWorkspaceEmpty && appendAfter == null) View.VISIBLE else View.INVISIBLE
        if (state.pageIds != previous.pageIds || state.activePageId != previous.activePageId ||
            appendAfter != previous.newPagePreviewAfter
        ) {
            val position = if (appendAfter == null) state.pageIds.indexOf(state.activePageId)
            else state.pageIds.indexOf(appendAfter) + 1
            val count = if (appendAfter == null) state.pageIds.size else position + 1
            updatePageNavigationControls(position, count, appendAfter == null)
            pageIndicator.bind(position, count)
            pageDecoration.bind(position, count)
            if (pageDragSession != null) {
                pageDragSession?.updateIndicator()
            } else if (!state.isDragPagePreview && state.activePageId != previous.activePageId && previous.pageIds.isNotEmpty()) {
                showPageDecoration(position, position, 0f, count)
                pageDecoration.finish()
            }
            applyWallpaperOffset()
        }
        renderFolderUi(state)
        restoreHomeShortcut(state)
        pageDragSession?.let { session ->
            if (session.committed && state.activePageId == session.targetPageId && !state.isDragPagePreview) {
                workspace.doOnPreDraw {
                    if (pageDragSession === session) {
                        session.targetBound = true
                        session.finishIfReady()
                    }
                }
            }
        }
        refreshFolderAppearanceWhenIdle()
        refreshOverviewCatalogSelection?.invoke()
    }

    private fun refreshHiddenDrawerApps(): Boolean {
        val hiddenApps = drawerPreferences.hiddenApps
        if (hiddenApps == hiddenDrawerApps) return false
        hiddenDrawerApps = hiddenApps
        drawer.submitApps(drawerCatalogue, hiddenDrawerApps)
        feed?.submitApps(drawerCatalogue, hiddenDrawerApps, drawer.eligibleProfileSerials)
        return true
    }

    internal fun updateAppCatalogue(apps: List<LauncherApp>) {
        val source = dragSource
        if (source?.fromDrawer == true && !source.systemDrag && apps.none { it.key == source.app.key }) {
            // The root may already own the touch stream; losing a drawer tile
            // cannot cancel that stream on its own.
            onRootDragCancelled()
        }
        drawerCatalogue = apps
        drawer.submitApps(apps, hiddenDrawerApps)
        feed?.submitApps(apps, hiddenDrawerApps, drawer.eligibleProfileSerials)
        updateLegacyProfileWatch()
    }

    private fun focusedHomeShortcut(): ShortcutFocus? {
        if (drawer.isOpen || folderDialog != null || renameHost != null || folderEditHost != null || appPickerHost != null) return null
        val state = renderedState
        if (workspace.focusedChild is WidgetCellView) return null
        val cell = workspace.focusedChild?.tag as? Int
        if (cell != null) {
            return when (val content = state.workspaceCells[cell]) {
                is CellContent.App -> ShortcutFocus.WorkspaceApp(state.activePageId, cell, content.app.key)
                is CellContent.FolderCell -> ShortcutFocus.WorkspaceFolder(state.activePageId, cell, content.folder.id)
                is CellContent.WidgetCell -> null
                null -> null
            }
        }
        val tile = dock.focusedChild ?: return null
        return state.dock.entries.getOrNull(dock.pinIndexAt(dock.indexOfChild(tile)))?.let { ShortcutFocus.Dock(it.identity) }
    }

    private fun restoreHomeShortcut(state: LauncherUiState) {
        val focus = pendingShortcutFocus ?: return
        // Profile validation temporarily replaces dock pins with placeholders and hides workspace tiles.
        if (state.pageIds.isEmpty() || !state.catalogueReady || !hasWindowFocus() || drawer.profileAccessPending) return
        pendingShortcutFocus = null
        requestHomeShortcutFocus(focus)
    }

    private fun updatePageNavigationControls(position: Int, count: Int, realPages: Boolean) {
        val hadPreviousFocus = previousPage.hasFocus()
        val hadNextFocus = nextPage.hasFocus()
        val hadIndicatorFocus = pageIndicator.hasFocus()
        val beforeFirst = realPages && count > 0 && feedPreferences.showBeforeFirstPage
        homeControls.feedBeforeFirstPage = beforeFirst
        homeControls.pageCount = count
        updateWorkspaceBottom()
        previousPage.isEnabled = position > 0 || position == 0 && beforeFirst
        nextPage.isEnabled = position in 0 until count - 1
        previousPage.alpha = if (previousPage.isEnabled) 1f else 0.38f
        nextPage.alpha = if (nextPage.isEnabled) 1f else 0.38f
        previousPage.contentDescription = getString(
            if (position == 0 && beforeFirst) R.string.feed_title else R.string.workspace_previous_page,
        )
        if (pageControls.isVisible) {
            if (hadPreviousFocus && !previousPage.isEnabled) {
                if (!nextPage.isEnabled || !nextPage.requestFocus()) workspace.requestFocus()
            }
            if (hadNextFocus && !nextPage.isEnabled) {
                if (!previousPage.isEnabled || !previousPage.requestFocus()) workspace.requestFocus()
            }
        } else if (hadPreviousFocus || hadNextFocus || hadIndicatorFocus) {
            workspace.requestFocus()
        }
    }

    private fun requestHomeShortcutFocus(focus: ShortcutFocus) {
        // On recreation or dialog dismissal, wait for the underlying Home layout.
        homeContent.doOnPreDraw {
            if (drawer.isOpen || folderDialog != null || renameHost != null || folderEditHost != null || appPickerHost != null) {
                return@doOnPreDraw
            }
            val current = renderedState
            val tile = when (focus) {
                is ShortcutFocus.WorkspaceApp -> workspace.findChildForCell(focus.cell).takeIf {
                    current.activePageId == focus.pageId &&
                        (current.workspaceCells[focus.cell] as? CellContent.App)?.app?.key == focus.key
                }
                is ShortcutFocus.WorkspaceFolder -> workspace.findChildForCell(focus.cell).takeIf {
                    current.activePageId == focus.pageId &&
                        (current.workspaceCells[focus.cell] as? CellContent.FolderCell)?.folder?.id == focus.id
                }
                is ShortcutFocus.Dock -> {
                    val index = current.dock.entries.indexOfFirst { it.identity == focus.identity }
                    current.dock.slotOf(focus.identity)?.let { dock.showPage(DockPages.pageOf(it)) }
                    dock.childAtPin(index)
                }
            }
            tile?.requestFocus()
        }
    }

    private fun openDrawer() {
        if (dragSource == null && !workspace.isDragging && edgePageDrag == null && !renderedState.isDragPagePreview) {
            drawer.open()
        }
    }

    private fun updateLegacyProfileWatch() {
        val legacy = drawer.legacyOtherSerials
        val visible = if (!homeResumed || legacyProfileWatchSdk >= 31 || legacy.isEmpty()) emptySet() else {
            val serials = mutableSetOf<Long>()
            fun add(serial: Long) { if (serial in legacy) serials.add(serial) }
            if (drawer.isOpen || feed != null || homeEditOverview != null || pageDragSession != null ||
                folderEditHost != null || appPickerHost != null || renameHost != null
            ) {
                drawerCatalogue.forEach { add(it.key.userSerial) }
            } else {
                renderedState.workspaceCells.values.forEach { cell ->
                    when (cell) {
                        is CellContent.App -> add(cell.app.key.userSerial)
                        is CellContent.FolderCell -> renderedState.folderContents[cell.folder.id].orEmpty().forEach { add(it.app.key.userSerial) }
                        else -> Unit
                    }
                }
                renderedState.dock.entries.forEach { entry ->
                    when (entry) {
                        is DockEntry.App -> add(entry.pin.app.key.userSerial)
                        is DockEntry.Folder -> renderedState.folderContents[entry.folder.id].orEmpty().forEach { add(it.app.key.userSerial) }
                    }
                }
            }
            serials
        }
        if (visible == watchedLegacySerials && legacyProfileWatch?.isActive == true) return
        legacyProfileWatch?.cancel()
        legacyProfileWatch = null
        watchedLegacySerials = visible
        if (visible.isEmpty()) return
        legacyProfileWatch = lifecycleScope.launch {
            pollLegacyProfileAccess(
                sdk = legacyProfileWatchSdk,
                visibleSerials = visible,
                readAvailable = { withContext(Dispatchers.IO) { drawer.readProfileAccess(visible).availableSerials } },
                pause = legacyProfileWatchPause,
                invalidate = { drawer.refreshProfileAccess() },
            )
        }
    }

    private fun canOpenFeed(pageSwipe: PageDragSession? = null): Boolean =
        renderedState.pageIds.isNotEmpty() &&
            (!renderedState.isDragPagePreview || pageSwipe != null) &&
            !drawer.isOpen &&
            !backCallback.isEnabled &&
            dragSource == null &&
            draggedDockFolder == null &&
            folderMemberDrag == null &&
            !rootDragMoved &&
            !workspace.isDragging &&
            pageDragSession === pageSwipe &&
            pageGestureIsCurrent(controller.workspacePageEpoch) &&
            !workspace.isWidgetResizing &&
            workspace.widgetMoveTarget == null &&
            ViewCompat.getRootWindowInsets(workspace)?.isVisible(WindowInsetsCompat.Type.ime()) != true &&
            edgePageDrag == null &&
            feed == null &&
            appWidgetPicker == null &&
            pendingPageMenu?.isActive != true &&
            homeEditOverview == null &&
            activePopup == null &&
            folderDialog == null &&
            renameHost == null &&
            folderEditHost == null &&
            appPickerHost == null

    private fun openFeed(force: Boolean = false, showKeyboard: Boolean = true) {
        if (!force && !canOpenFeed()) return
        pageDecoration.hideNow()
        val root = findViewById<LauncherDragLayer>(R.id.launcher_root)
        feedReturnFocus = if (drawer.isOpen) drawer.findFocus() else homeContent.findFocus()
        homeContent.visibility = View.INVISIBLE
        backCallback.isEnabled = true
        val overlay = FeedView(
            this,
            FeedCards(getSharedPreferences("feed_cards", MODE_PRIVATE)),
            onLaunch = { if (launchApp(it)) closeFeed() },
            onShortcutLaunched = ::closeFeed,
            onSettings = { fromOverflow ->
                closeFeed()
                if (fromOverflow) drawer.closeForHome()
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/feed"), this, dev.vladon.vesna.launcher.settings.SettingsActivity::class.java).apply {
                    if (fromOverflow) putExtra(EXTRA_FEED_OVERFLOW_ORIGIN, true)
                })
            },
            onLightSystemBars = { light -> homeSystemBars.setSurface(drawer = true, light = light) },
            onChooseActions = { app, result ->
                lifecycleScope.launch {
                    val actions = if (drawer.isProfileCurrent(app.key.userSerial)) controller.appActions(app) else emptyList()
                    result(if (drawer.isProfileCurrent(app.key.userSerial)) actions else emptyList())
                }
            },
            onResolveActions = { keys, result -> lifecycleScope.launch { result(controller.resolveFeedActions(keys.toSet()).values.toList()) } },
            onSaveCards = { cards, result ->
                val state = homeUiState
                if (state.feedSaveInProgress) {
                    result(false)
                } else {
                    state.feedSaveInProgress = true
                    state.activeFeed?.get()?.setSaveInProgress(true)
                    state.viewModelScope.launch {
                        try {
                            val success = controller.saveFeedCards(cards)
                            if (success) {
                                state.activeFeed?.get()?.refreshSavedCards()
                                syncFeedCardConditionObservers()
                            }
                            result(success)
                        } catch (_: SQLiteException) {
                            result(false)
                        } catch (_: IOException) {
                            result(false)
                        } catch (_: SecurityException) {
                            result(false)
                        } finally {
                            state.activeFeed?.get()?.setSaveInProgress(false)
                            state.feedSaveInProgress = false
                        }
                    }
                }
            },
            onConnectCalendar = { calendarPermissionRequest.launch(android.Manifest.permission.READ_CALENDAR) },
            onPickImages = { feedImagePickerRequest.launch(arrayOf("image/*")) },
            feedWidgetHost = feedWidgetHost,
            onPickFeedWidget = ::launchFeedWidgetPicker,
            onReleaseFeedWidget = feedWidgetHost::release,
            onReleaseFeedWidgetId = ::releaseFeedWidgetId,
        )
        feed = overlay
        overlay.onAppCardEditorClosed = { if (feed === overlay) closeFeed() }
        homeUiState.activeFeed = WeakReference(overlay)
        overlay.setSaveInProgress(homeUiState.feedSaveInProgress)
        drawer.obscuredByFeed = true
        overlay.translationZ = drawer.elevation
        root.addView(
            overlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        overlay.submitApps(drawerCatalogue, hiddenDrawerApps, drawer.eligibleProfileSerials)
        updateLegacyProfileWatch()
        ViewCompat.getRootWindowInsets(root)?.let(::updateSystemBarInsets)
        overlay.requestFocus()
        if (showKeyboard) overlay.showKeyboardOnInitialOpen()
    }

    private fun openCardsManager(settingsQuery: String?) {
        pendingHomeFeed = null
        if (feed == null) openFeed(force = true, showKeyboard = false)
        setCardsReturn(settingsQuery)
        feed?.showCardsManager()
    }

    private fun setCardsReturn(query: String?) {
        cardsSettingsQuery = query
        feed?.onCardsManagerClosed = if (query != null) ::returnFromCardsToSettings else null
    }

    private fun returnFromCardsToSettings() {
        val query = cardsSettingsQuery
        closeFeed()
        // Reusing a singleTask Home can clear Settings above it.
        if (isTaskRoot) {
            startActivity(
                Intent(this, dev.vladon.vesna.launcher.settings.SettingsActivity::class.java)
                    .putExtra(EXTRA_CARDS_FROM_SETTINGS, query),
            )
        } else {
            finish()
        }
    }

    private fun closeFeed() {
        val overlay = feed ?: return
        if (homeUiState.activeFeed?.get() === overlay) homeUiState.activeFeed = null
        feed = null
        cardsSettingsQuery = null
        updateLegacyProfileWatch()
        overlay.hideKeyboard()
        findViewById<LauncherDragLayer>(R.id.launcher_root).removeView(overlay)
        drawer.obscuredByFeed = false
        homeContent.visibility = View.VISIBLE
        backCallback.isEnabled = drawer.isOpen
        applySystemBarAppearance(drawerOpened = drawer.isOpen && !drawer.isWindowSearchOpen)
        if (drawer.isOpen) drawer.restoreFocusAfterFeed(feedReturnFocus)
        else if (feedReturnFocus?.requestFocus() != true) workspace.requestFocus()
        feedReturnFocus = null
    }

    private fun onDrawerOpenedChanged(opened: Boolean) {
        if (!opened) homeUiState.drawerEditOpen = false
        if (!opened && homeUiState.rename?.drawerTarget != null && homeUiState.rename?.editor?.saving != true &&
            homeUiState.rename?.drawerGroups?.saving != true) dismissHomeRename()
        if (opened) pendingHomeFeed = null
        if (opened) pageDecoration.hideNow()
        // A drag hides the drawer itself, but Back should still cancel it.
        if (!opened && !rootDragMoved) cancelDrawerGesture()
        backCallback.isEnabled = opened || rootDragMoved || feed != null
        if (opened) drawerReturnFocus = homeContent.findFocus()
        // The drawer animates over Home, but only the active surface handles
        // keyboard traversal and accessibility navigation.
        homeContent.descendantFocusability =
            if (opened) FrameLayout.FOCUS_BLOCK_DESCENDANTS else FrameLayout.FOCUS_BEFORE_DESCENDANTS
        homeContent.importantForAccessibility =
            if (opened) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_NO
        updateDrawerPresentation()
        updateLegacyProfileWatch()
        if (!opened) {
            val target = drawerReturnFocus
            drawerReturnFocus = null
            if (feed == null && (target?.isShown != true || !target.requestFocus())) workspace.requestFocus()
        }
    }

    private fun updateDrawerPresentation() {
        val immersive = drawer.isOpen && !drawer.isWindowSearchOpen
        homeControls.visibility = if (immersive) View.INVISIBLE else View.VISIBLE
        if (feed == null) applySystemBarAppearance(drawerOpened = immersive)
    }

    private fun applySystemBarAppearance(drawerOpened: Boolean) {
        val lightDrawer = drawerOpened &&
            ((drawer.background as? android.graphics.drawable.ColorDrawable)?.let {
                androidx.core.graphics.ColorUtils.calculateLuminance(it.color) > 0.18
            } ?: ((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_NO))
        homeSystemBars.setSurface(drawer = drawerOpened, light = lightDrawer)
    }

    private fun showPageDecoration(from: Int, to: Int, progress: Float, count: Int) {
        if (!drawer.isOpen && feed == null && homeEditOverview == null &&
            folderDialog == null && renameHost == null && folderEditHost == null && appPickerHost == null
        ) {
            pageDecoration.showProgress(from, to, progress, count)
        }
    }

    private fun pageGestureIsCurrent(epoch: Long): Boolean {
        val state = controller.workspacePageGestureState.value
        return !state.restoreInProgress && epoch == state.epoch &&
            renderedState.layoutRestoreRevision == state.requiredLayoutRevision
    }

    private fun cancelWorkspaceGesturesForRestore() {
        if (homeUiState.folderAppSelection == null) dismissAppPicker()
        cancelPageTransitionsForLayout()
        clearEdgeDrag()
        workspace.cancelDrag()
        dock.cancelDrag()
        folderDialog?.cancelMemberDrag()
        onRootDragCancelled()
    }

    private fun stepPage(forward: Boolean) {
        if (!pageGestureIsCurrent(controller.workspacePageEpoch)) return
        if (dragSource != null || workspace.isDragging || backCallback.isEnabled || edgePageDrag != null ||
            pageDragSession != null || renderedState.isDragPagePreview
        ) return
        val state = renderedState
        val current = state.pageIds.indexOf(state.activePageId)
        if (current < 0) return
        if (!forward && current == 0 && feedPreferences.showBeforeFirstPage && canOpenFeed()) { openFeed(); return }
        val target = adjacentWorkspacePage(state.pageIds, current, forward)
        if (target == null) {
            if (!forward && current == 0) drawer.open()
            return
        }
        if (workspace.width <= 0 || workspace.height <= 0) {
            controller.selectWorkspacePage(target)
            return
        }
        val direction = if (forward != (workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL)) -1 else 1
        val session = PageDragSession(state)
        pageDragSession = session
        updateLegacyProfileWatch()
        session.update(direction.toFloat())
        if (pageDragSession !== session) return
        session.release(true)
    }

    private fun adjacentWorkspacePage(pages: List<Long>, current: Int, forward: Boolean): Long? {
        if (current !in pages.indices) return null
        return pages.getOrNull(current + if (forward) 1 else -1)
            ?: if (workspacePreferences.pageLoop && pages.size > 1) {
                if (forward) pages.first() else pages.last()
            } else null
    }

    private val workspacePageLayers = mutableSetOf<FrameLayout>()

    private fun createWorkspacePageLayer(): FrameLayout {
        val layer = FrameLayout(this).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        val params = FrameLayout.LayoutParams(workspace.width, workspace.height, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = workspace.left - homeContent.paddingLeft
            topMargin = workspace.top - homeContent.paddingTop
        }
        homeContent.addView(layer, homeContent.indexOfChild(dockArea), params)
        workspacePageLayers.add(layer)
        return layer
    }

    private fun removeWorkspacePageLayer(layer: FrameLayout) {
        workspacePageLayers.remove(layer)
        (layer.parent as? ViewGroup)?.removeView(layer)
    }

    // ---- #180 phase 2: the pages follow the finger and settle on release. ----

    /** The live finger-follow session; null while no page swipe layers exist. */
    private var pageDragSession: PageDragSession? = null
    @androidx.annotation.VisibleForTesting
    internal var pagePreviewWidgetViewProvider: ((Int) -> View?)? = null
    private var pageVisualsInvalidated = false
    private data class CapturedWorkspacePage(val state: LauncherUiState, val snapshot: PagePrivacySnapshot)

    private fun pageSnapshot(state: LauncherUiState, previewWidget: ((dev.vladon.vesna.launcher.data.WidgetEntity) -> View?)?): PagePrivacySnapshot {
        val containsWidget = Build.VERSION.SDK_INT >= 35 && state.workspaceWidgets.isNotEmpty()
        val snapshot = if (previewWidget == null) {
            workspace.refreshWidgetHosts()
            capturePagePrivacySnapshot(workspace, containsWidget)
        } else if (Build.VERSION.SDK_INT < 35) {
            PagePrivacySnapshot(workspace.capturePageBitmapFor(state, previewWidget), false)
        } else {
            val style = surfaceStyle.get(StyleSurface.HOME)
            val preview = WorkspaceView(this).apply {
                layoutDirection = workspace.layoutDirection
                setPadding(workspace.paddingLeft, workspace.paddingTop, workspace.paddingRight, workspace.paddingBottom)
                setWorkspacePadding(workspace.workspacePaddingHorizontalDp, workspace.workspacePaddingVerticalDp)
                updateWidgetCornerRadius(workspace.widgetCornerRadiusDp)
                showAppNames = workspace.showAppNames
                iconScale = workspace.iconScale
                labelFontScalePercent = workspace.labelFontScalePercent
                labelFont = workspace.labelFont
                labelShadow = workspace.labelShadow
                labelSingleLine = workspace.labelSingleLine
                applyWallpaperLabelColor(style.text, style.minimumTextContrast, style.minimumTextToneDifference, homeLabelReferenceBackground(style.surface))
                widgetViewProvider = previewWidget
                widgetCanAttach = workspace.widgetCanAttach
                setVisibleProfiles(drawer.eligibleProfileSerials)
                bind(state.grid, state.workspaceCells, folderContents = state.folderContents)
                measure(
                    View.MeasureSpec.makeMeasureSpec(workspace.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(workspace.height, View.MeasureSpec.EXACTLY),
                )
                layout(0, 0, workspace.width, workspace.height)
            }
            capturePagePrivacySnapshot(preview, containsWidget)
        }
        if (state.isWorkspaceEmpty && state.newPagePreviewAfter == null) {
            var sensitive = snapshot.sensitive || pageTreeHasSensitiveContent(emptyHint)
            val canvas = Canvas(snapshot.bitmap)
            canvas.translate((emptyHint.left - workspace.left).toFloat(), (emptyHint.top - workspace.top).toFloat())
            emptyHint.draw(canvas)
            sensitive = sensitive || pageTreeHasSensitiveContent(emptyHint)
            if (sensitive != snapshot.sensitive) return PagePrivacySnapshot(snapshot.bitmap, sensitive)
        }
        return snapshot
    }

    private inner class PageDragSession(state: LauncherUiState) {
        private val originalState = state
        val pages = state.pageIds
        val originalPageId = state.activePageId
        val epoch = controller.workspacePageEpoch
        val rtl = workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val reducedMotion = !AnimationPolicy.isEnabled(this@HomeActivity)
        val effect = if (reducedMotion) PageTransition.NONE else workspacePreferences.pageTransition
        val width = workspace.width.toFloat()
        val privacy = PageSnapshotPrivacyGuard(homeContent)
        val layer = createWorkspacePageLayer()
        val incomingView = ImageView(this@HomeActivity)
        val outgoingView = ImageView(this@HomeActivity)
        private val incomingPages = mutableMapOf<Long, CapturedWorkspacePage>()
        private var validatedVisuals: WorkspacePageVisuals? = null
        val previewHost by lazy {
            AppWidgetHost(applicationContext, dev.vladon.vesna.launcher.workspace.WidgetHostManager.HOST_ID)
        }
        var targetPageId: Long? = null
        var direction = 0
        var progress = 0f
        var incomingReady = false
        var released = false
        var committed = false
        var targetBound = false
        var animationFinished = false
        var finishOnBinding = false
        var animator: ValueAnimator? = null
        private val sensitivityTree = workspace.viewTreeObserver
        private val sensitivityPreDraw = ViewTreeObserver.OnPreDrawListener {
            if (pageDragSession === this && !validatePages(controller.currentWorkspacePageVisuals)) {
                false
            } else {
                if (pageDragSession === this) observeLiveSensitivity()
                true
            }
        }

        init {
            val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            incomingView.cameraDistance = 8000f * resources.displayMetrics.density
            outgoingView.cameraDistance = incomingView.cameraDistance
            privacy.initialize(incomingView)
            privacy.initialize(outgoingView)
            privacy.show(outgoingView, pageSnapshot(state, null))
            privacy.show(incomingView, null)
            layer.addView(incomingView, params)
            layer.addView(outgoingView, FrameLayout.LayoutParams(params))
            workspace.suppressPageDrawing = true
            emptyHint.visibility = View.INVISIBLE
            sensitivityTree.addOnPreDrawListener(sensitivityPreDraw)
        }

        fun observeLiveSensitivity() {
            privacy.observeLiveContent(workspace, emptyHint, outgoingView, incomingView)
        }

        fun validatePages(visuals: WorkspacePageVisuals?): Boolean {
            if (pageDragSession !== this) return false
            if (visuals == null) return false
            if (validatedVisuals === visuals) return true
            if (pages != visuals.pageIds || !visuals.matches(originalState) ||
                incomingPages.values.any { !visuals.matches(it.state) }
            ) {
                pageVisualsInvalidated = true
                // Replace a changed live page before the cancelled preview can draw again.
                val liveState = renderedState
                val livePage = if (!visuals.matches(liveState)) visuals.page(liveState.activePageId) else null
                cancelPageTransitionsForLayout()
                if (livePage != null) {
                    workspace.reservedCellsMask = livePage.reservedCellsMask
                    workspace.bind(visuals.grid, livePage.cells, folderContents = visuals.folderContents, widgets = livePage.widgets)
                    emptyHint.visibility = if (livePage.cells.isEmpty() && liveState.newPagePreviewAfter == null)
                        View.VISIBLE else View.INVISIBLE
                }
                return false
            }
            validatedVisuals = visuals
            return true
        }

        fun update(dx: Float) {
            if (!pageGestureIsCurrent(epoch)) { cancelPageTransitionsForLayout(); return }
            if (!validatePages(controller.currentWorkspacePageVisuals)) return
            if (released) return
            val sign = when { dx < 0f -> -1; dx > 0f -> 1; else -> 0 }
            val forward = (sign < 0) != rtl
            val target = if (sign == 0 || (!forward && pages.firstOrNull() == originalPageId &&
                    feedPreferences.showBeforeFirstPage)
            ) null else adjacentWorkspacePage(pages, pages.indexOf(originalPageId), forward)
            if (target != targetPageId || sign != direction) {
                direction = sign
                targetPageId = target
                val cached = if (target == null) null else incomingPages[target]
                incomingReady = cached != null
                privacy.show(incomingView, cached?.snapshot)
                if (target == null) controller.cancelWorkspacePagePreview()
                else {
                    controller.previewWorkspacePageForDrag(target)
                    val preview = controller.state.value
                    if (preview.isDragPagePreview && preview.activePageId == target && preview.pageIds == pages) {
                        captureIncoming(preview)
                    }
                }
            }
            updateProgress(if (target == null) 0f else (abs(dx) / width).coerceAtMost(1f))
        }

        fun captureIncoming(state: LauncherUiState) {
            if (!pageGestureIsCurrent(epoch)) { cancelPageTransitionsForLayout(); return }
            val visuals = controller.currentWorkspacePageVisuals
            if (!validatePages(visuals) || visuals == null || !visuals.matches(state)) return
            if (incomingReady || state.activePageId != targetPageId) return
            val previewProvider = pagePreviewWidgetViewProvider
            val snapshot = pageSnapshot(state) { widget ->
                val info = currentWidgetInfo(widget) ?: return@pageSnapshot null
                if (previewProvider != null) previewProvider(widget.appWidgetId) else
                    previewHost.createView(applicationContext, widget.appWidgetId, info)
            }
            // The projection may have changed while the widget snapshot was drawn.
            val latest = controller.currentWorkspacePageVisuals
            if (!validatePages(latest) || latest == null || !latest.matches(state)) {
                snapshot.bitmap.recycle()
                return
            }
            incomingPages[state.activePageId] = CapturedWorkspacePage(state, snapshot)
            privacy.show(incomingView, snapshot)
            incomingReady = true
            if (released && committed) {
                if (finishOnBinding) {
                    updateProgress(1f)
                    animationFinished = true
                    finishIfReady()
                } else settle()
            }
        }

        fun updateIndicator() {
            val from = pages.indexOf(originalPageId)
            val target = targetPageId?.let { pages.indexOf(it) } ?: -1
            val to = if (target < 0) from else target
            showPageDecoration(from, to, progress, pages.size)
        }

        fun updateProgress(value: Float) {
            if (!pageGestureIsCurrent(epoch)) { cancelPageTransitionsForLayout(); return }
            if (!validatePages(controller.currentWorkspacePageVisuals)) return
            progress = value.coerceIn(0f, 1f)
            updateIndicator()
            val centerY = workspace.paddingTop + (workspace.height - workspace.paddingTop - workspace.paddingBottom) / 2f
            applyWorkspacePageEffect(effect, progress, if (direction == 0) -1 else direction,
                width, centerY, outgoingView, incomingView)
            val wallpaperMode = workspacePreferences.wallpaperScroll
            if (wallpaperMode != WallpaperScroll.OFF) applyWallpaperOffset(wallpaperMode)
        }

        fun release(shouldCommit: Boolean) {
            if (!pageGestureIsCurrent(epoch)) { cancelPageTransitionsForLayout(); return }
            if (!validatePages(controller.currentWorkspacePageVisuals)) return
            if (released) return
            released = true
            committed = shouldCommit && targetPageId != null
            if (committed) controller.selectWorkspacePage(requireNotNull(targetPageId))
            else controller.cancelWorkspacePagePreview()
            if (!committed || incomingReady) settle()
        }

        private fun settle() {
            val end = if (committed) 1f else 0f
            if (effect == PageTransition.NONE || reducedMotion || progress == end) {
                updateProgress(end)
                animationFinished = true
                finishIfReady()
                return
            }
            animator = ValueAnimator.ofFloat(progress, end).apply {
                duration = (250f * abs(end - progress)).toLong().coerceAtLeast(1L)
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { updateProgress(it.animatedValue as Float) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (pageDragSession !== this@PageDragSession) return
                        animator = null
                        updateProgress(end)
                        animationFinished = true
                        finishIfReady()
                    }
                })
                start()
            }
        }

        fun finishIfReady() {
            if (!pageGestureIsCurrent(epoch)) { cancelPageTransitionsForLayout(); return }
            if (!validatePages(controller.currentWorkspacePageVisuals)) return
            if (!animationFinished || committed && !targetBound) return
            close()
        }

        fun close() {
            if (pageDragSession !== this) return
            observeLiveSensitivity()
            if (sensitivityTree.isAlive) sensitivityTree.removeOnPreDrawListener(sensitivityPreDraw)
            val currentTree = workspace.viewTreeObserver
            if (currentTree !== sensitivityTree && currentTree.isAlive) {
                currentTree.removeOnPreDrawListener(sensitivityPreDraw)
            }
            pageDragSession = null
            updateLegacyProfileWatch()
            pageDecoration.finish()
            animator?.cancel()
            animator = null
            removeWorkspacePageLayer(layer)
            workspace.suppressPageDrawing = false
            emptyHint.visibility = if (renderedState.isWorkspaceEmpty && renderedState.newPagePreviewAfter == null)
                View.VISIBLE else View.INVISIBLE
            privacy.retire()
            applyWallpaperOffset()
            refreshFolderAppearanceWhenIdle()
            workspace.resumeDeferredPageTouches()
        }
    }

    private fun abandonPageDragForAssignedGesture() {
        val session = pageDragSession ?: return
        if (session.released) return
        if (pageGestureIsCurrent(session.epoch)) controller.cancelWorkspacePagePreview()
        session.close()
    }

    private fun onPageTouchDown(): Boolean {
        pendingHomeFeed = null
        val session = pageDragSession ?: return false
        if (!pageGestureIsCurrent(session.epoch)) { cancelPageTransitionsForLayout(); return false }
        if (!session.released) {
            controller.cancelWorkspacePagePreview()
            session.close()
            return false
        }
        if (session.committed) session.finishOnBinding = true
        if (!session.committed || session.incomingReady) {
            session.animator?.cancel()
            if (pageDragSession === session) {
                session.updateProgress(if (session.committed) 1f else 0f)
                session.animationFinished = true
                session.finishIfReady()
            }
        }
        return pageDragSession === session
    }

    private fun onPageDragProgress(dx: Float) {
        if (!pageGestureIsCurrent(controller.workspacePageEpoch)) { cancelPageTransitionsForLayout(); return }
        var session = pageDragSession
        if (session?.released == true) return
        if (session == null) {
            val state = renderedState
            if (state.isDragPagePreview || dragSource != null || workspace.isDragging ||
                edgePageDrag != null || backCallback.isEnabled || workspace.width <= 0 || workspace.height <= 0
            ) return
            val forward = (dx < 0f) != (workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            if (adjacentWorkspacePage(state.pageIds, state.pageIds.indexOf(state.activePageId), forward) == null) return
            session = PageDragSession(state)
            pageDragSession = session
            updateLegacyProfileWatch()
        }
        session.update(workspace.pageSwipeContentDelta(dx))
    }

    private fun onPageDragEnded(dx: Float, completed: Boolean) {
        if (!pageGestureIsCurrent(controller.workspacePageEpoch)) { cancelPageTransitionsForLayout(); return }
        val session = pageDragSession
        if (session?.released == true) return
        val commit = completed && abs(dx) >= workspace.pageSwipeThresholdPx
        if (session == null) {
            if (commit) {
                val forward = (dx < 0f) != (workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                if (!forward && feedPreferences.showBeforeFirstPage &&
                    renderedState.activePageId == renderedState.pageIds.firstOrNull() && canOpenFeed()
                ) {
                    openFeed()
                } else {
                    stepPage(forward)
                }
            }
            return
        }
        session.update(workspace.pageSwipeContentDelta(dx))
        if (pageDragSession !== session) return
        val forward = (dx < 0f) != (workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL)
        if (commit && !forward && session.pages.firstOrNull() == session.originalPageId &&
            feedPreferences.showBeforeFirstPage && canOpenFeed(session)
        ) {
            controller.cancelWorkspacePagePreview()
            session.close()
            openFeed(force = true)
            return
        }
        if (commit && session.targetPageId == null) {
            session.close()
            stepPage((dx < 0f) != (workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL))
        } else {
            session.release(commit)
        }
    }

    private fun showPagePicker(anchor: View) {
        if (dragSource != null || workspace.isDragging || backCallback.isEnabled || edgePageDrag != null ||
            !anchor.isShown
        ) return
        val state = renderedState
        val activeIndex = state.pageIds.indexOf(state.activePageId)
        if (state.pageIds.size < 2 || activeIndex < 0) return

        val popup = VesnaPopupMenu(anchor)
        state.pageIds.forEachIndexed { index, pageId ->
            val number = index + 1
            popup.add(
                label = getString(R.string.workspace_page_picker_label, number),
                description = getString(R.string.workspace_page_number, number),
                checked = index == activeIndex,
            ) {
                if (pageId != renderedState.activePageId) controller.selectWorkspacePage(pageId)
            }
        }
        showPopup(popup)
    }

    /** One adjacent turn per edge entry; moving into the interior rearms the dwell. */
    private fun updateEdgeDwell(drag: EdgePageDrag, x: Float, y: Float) {
        if (!pageGestureIsCurrent(drag.epoch)) { clearEdgeDrag(); return }
        val width = workspace.width
        val band = (DRAG_PAGE_EDGE_DP * resources.displayMetrics.density).coerceAtMost(width / 4f)
        val direction = when {
            y < workspace.paddingTop || y >= workspace.height - workspace.paddingBottom -> 0
            x >= 0f && x < band -> -1
            x >= width - band && x < width -> 1
            else -> 0
        }
        if (drag.direction == direction) return
        drag.direction = direction
        drag.dwell?.cancel()
        if (direction == 0 || layoutLocked || drag.submitting) return
        val state = renderedState
        if (!isRenderedDragPage(drag)) return
        val step = if (workspace.layoutDirection == View.LAYOUT_DIRECTION_RTL) -direction else direction
        val appendAfter = state.newPagePreviewAfter
        val destination = if (appendAfter != null) {
            if (step < 0) appendAfter else return
        } else {
            val current = state.pageIds.indexOf(state.activePageId)
            if (current < 0) return
            state.pageIds.getOrNull(current + step) ?: if (
                step > 0 && current == state.pageIds.lastIndex && state.pageIds.size < MAX_WORKSPACE_PAGES &&
                (drag.wholeFolder || folderMemberDrag != null || drag.homePin?.popupSource != null ||
                    drag.homePin?.app?.key?.let { state.grid.subgrid || it.shortcutId == null } == true)
            ) NEW_WORKSPACE_PAGE_PREVIEW_ID else return
        }
        drag.dwell = lifecycleScope.launch {
            delay(DRAG_PAGE_DWELL_MS)
            val pin = drag.homePin
            if (pin != null && drag.stablePinId == null) {
                drag.stablePinId = when {
                    pin.fromDrawer -> null
                    pin.container == Container.DOCK -> pin.dockPinId
                    else -> pin.pinId ?: controller.workspacePinId(pin.app, pin.fromCell, pin.pageId) ?: return@launch
                }
            }
            if (!pageGestureIsCurrent(drag.epoch) || edgePageDrag !== drag || drag.direction != direction || layoutLocked ||
                renderedState.activePageId != state.activePageId || renderedState.pageIds != state.pageIds
            ) return@launch
            drag.requestedPage = destination
            workspace.showDropHighlight(null)
            if (destination == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                controller.previewNewWorkspacePageForDrag(state.activePageId)
            } else {
                controller.previewWorkspacePageForDrag(destination)
            }
        }
    }

    private fun isRenderedDragPage(drag: EdgePageDrag): Boolean =
        pageGestureIsCurrent(drag.epoch) && (drag.requestedPage?.let {
            renderedState.isDragPagePreview && renderedState.activePageId == it
        } ?: !renderedState.isDragPagePreview)

    /** A cell of the previewed page that accepts the pin: empty, an app to group with, or a folder to join. */
    private fun previewDropCell(source: DragSource, drag: EdgePageDrag, localX: Float, localY: Float): Int? {
        if (layoutLocked || !isRenderedDragPage(drag)) return null
        val cell = workspace.cellAtLocal(localX, localY) ?: return null
        // The preview can return to the source page, where the dragged pin's own cell is no target.
        val ownCell = drag.requestedPage == source.pageId && cell == source.fromCell
        return if (ownCell || workspace.isCellReserved(cell)) null else cell
    }

    private fun clearEdgeDrag() {
        val drag = edgePageDrag ?: return
        clearSubgridPreview()
        edgePageDrag = null
        drag.dwell?.cancel()
        if (drag.requestedPage != null && pageGestureIsCurrent(drag.epoch)) controller.cancelWorkspacePagePreview()
        backCallback.isEnabled = drawer.isOpen || rootDragMoved || feed != null
        refreshFolderAppearanceWhenIdle()
    }

    private fun submitEdgeDrop(
        drag: EdgePageDrag,
        destination: Long,
        move: suspend () -> Boolean,
        finish: (Boolean) -> Unit = {},
    ) {
        if (!pageGestureIsCurrent(drag.epoch)) { if (edgePageDrag === drag) clearEdgeDrag(); finish(false); return }
        drag.dwell?.cancel()
        drag.submitting = true
        lifecycleScope.launch {
            if (!pageGestureIsCurrent(drag.epoch)) { if (edgePageDrag === drag) clearEdgeDrag(); finish(false); return@launch }
            val placed = controller.commitWorkspaceGesture(drag.epoch) {
                val moved = move()
                if (moved && destination != NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                    controller.finishWorkspacePagePreview(destination)
                }
                moved
            }
            if (edgePageDrag !== drag || !pageGestureIsCurrent(drag.epoch)) return@launch
            clearEdgeDrag()
            finish(placed)
        }
    }

    private fun dropHomePinOnPreview(
        drag: EdgePageDrag,
        source: DragSource,
        x: Float,
        y: Float,
    ) {
        val destination = drag.requestedPage ?: return
        val bounds = boundsInRoot(workspace)
        val cell = previewDropCell(source, drag, x - bounds.left, y - bounds.top)
        val pinId = drag.stablePinId
        if (pinId == null || cell == null) {
            clearEdgeDrag()
            return
        }
        // The bound page is still the preview, so its occupant tells which change to save.
        val occupant = workspace.contentAt(cell)
        val grid = renderedState.grid
        val folderSource = source.folderDropSource()
        submitEdgeDrop(drag, destination, move = {
            when (occupant) {
                is CellContent.App -> controller.groupWithCell(source.app, cell, "", folderSource, destination, occupant.app.key, occupant.pinId)
                is CellContent.FolderCell -> controller.joinFolder(source.app, occupant.folder.id, folderSource, destination, cell)
                // A blank page only has empty cells, so a new page is always a plain move.
                null -> if (destination == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                    controller.finishNewWorkspacePagePreview(pinId, source.pageId, source.fromCell, cell, grid)
                } else {
                    controller.moveWorkspacePinToCell(pinId, source.pageId, source.fromCell, destination, cell)
                }
                // A widget cell is covered/reserved; a drop that slips past the
                // mask must not place a pin over a live widget.
                is CellContent.WidgetCell -> false
            }
        })
    }

    private fun updateWholeFolderDrag(x: Float, y: Float): Boolean {
        if (!pageGestureIsCurrent(controller.workspacePageEpoch)) return false
        if (dragSource != null || edgePageDrag?.submitting == true) return false
        val drag = edgePageDrag ?: EdgePageDrag(wholeFolder = true).also {
            edgePageDrag = it
            backCallback.isEnabled = true
        }
        updateEdgeDwell(drag, x, y)
        val workspaceBounds = boundsInRoot(workspace)
        val rootX = x + workspaceBounds.left
        val rootY = y + workspaceBounds.top
        if (dock.isVisible && withinDockDropBounds(rootX, rootY)) {
            clearSubgridPreview()
            dock.showGlobalSlotHighlight(dockDropColumn(rootX, rootY))
        } else {
            dock.showSlotHighlight(null)
            if (renderedState.grid.subgrid) {
                requestSubgridPreview(
                    if (!layoutLocked && isRenderedDragPage(drag)) workspace.positionAtLocal(x, y) else null,
                    excludedFolderId = workspace.draggingFolder?.id,
                )
            }
        }
        return !layoutLocked && isRenderedDragPage(drag)
    }

    private fun finishWholeFolderDrag(folder: Folder, cell: Int?, x: Float, y: Float, cancelled: Boolean) {
        dock.showSlotHighlight(null)
        val sourcePage = folder.pageId ?: return
        val drag = edgePageDrag ?: return
        if (!pageGestureIsCurrent(drag.epoch)) { clearEdgeDrag(); return }
        val workspaceBounds = boundsInRoot(workspace)
        val rootX = x + workspaceBounds.left
        val rootY = y + workspaceBounds.top
        if (!cancelled && drag.requestedPage == null && !renderedState.isDragPagePreview && !layoutLocked &&
            dock.isVisible && withinDockDropBounds(rootX, rootY)
        ) {
            val local = dockSlotAt(rootX, rootY)
            if (local == null) {
                clearEdgeDrag()
                return
            }
            val column = DockPages.globalSlot(dock.currentPage, local, dock.capacity)
            val slot = renderedState.dock.dropColumn(column, capacityPerPage = dock.capacity, pageCount = dock.pageCount)
            clearEdgeDrag()
            if (slot != null) controller.moveFolderToDock(folder, slot, DockPlacementExpectation(slot, renderedState.dock.slots[slot], dock.capacity, dock.pageCount))
            return
        }
        if (drag.submitting) return
        if (renderedState.grid.subgrid && !cancelled) {
            requestSubgridPreview(
                if (isRenderedDragPage(drag)) workspace.positionAtLocal(x, y) else null,
                excludedFolderId = folder.id,
            )
            finishSubgridPreview(onRejected = { if (edgePageDrag === drag) clearEdgeDrag() }) { request, token ->
                if (!pageGestureIsCurrent(drag.epoch)) { if (edgePageDrag === drag) clearEdgeDrag(); return@finishSubgridPreview }
                val position = request.position
                val destination = drag.requestedPage
                val move: suspend () -> Boolean = {
                    if (destination == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                        controller.finishNewWorkspacePagePreviewWithFolderAtPosition(folder, position.x, position.y, request.state.grid)
                    } else {
                        controller.moveFolderToPosition(folder, destination ?: sourcePage, position.x, position.y, token)
                    }
                }
                if (destination != null) submitEdgeDrop(drag, destination, move)
                else {
                    if (edgePageDrag === drag) clearEdgeDrag()
                    move()
                }
            }
            return
        }
        if (cell == null || !isRenderedDragPage(drag)) {
            clearEdgeDrag()
            return
        }
        val destination = drag.requestedPage
        val grid = renderedState.grid
        if (destination != null) {
            submitEdgeDrop(drag, destination, move = {
                if (destination == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                    controller.finishNewWorkspacePagePreviewWithFolder(
                        folder.id, sourcePage, folder.cellIndex, cell, grid,
                    )
                } else {
                    controller.moveFolderToCell(folder, destination, cell, grid)
                }
            })
        } else {
            clearEdgeDrag()
            lifecycleScope.launch { controller.commitWorkspaceGesture(drag.epoch) { controller.moveFolderToCell(folder, sourcePage, cell, grid) } }
        }
    }

    private fun updateDockFolderDrag(x: Float, y: Float) {
        val drag = edgePageDrag?.takeIf { it.wholeFolder }
        if (drag?.requestedPage == null && dock.isVisible && withinDockDropBounds(x, y)) {
            workspace.showDropHighlight(null)
            clearSubgridPreview()
            dock.showGlobalSlotHighlight(dockDropColumn(x, y))
        } else {
            dock.showSlotHighlight(null)
            val bounds = boundsInRoot(workspace)
            if (renderedState.grid.subgrid) {
                requestSubgridPreview(if (drag == null || isRenderedDragPage(drag)) workspace.positionAtLocal(x - bounds.left, y - bounds.top) else null)
                return
            }
            workspace.showDropHighlight(workspace.folderDropTarget(x - bounds.left, y - bounds.top))
        }
    }

    private fun finishDockFolderDrag(
        folder: Folder, x: Float, y: Float, moved: Boolean, cancelled: Boolean, anchor: View,
    ) {
        val gestureEpoch = dockFolderDragEpoch
        dockFolderDragEpoch = null
        draggedDockFolder = null
        dock.showSlotHighlight(null)
        workspace.showDropHighlight(null)
        val drag = edgePageDrag?.takeIf { it.wholeFolder }
        if (cancelled || layoutLocked || controller.workspaceRestoreInProgress || gestureEpoch != null && !pageGestureIsCurrent(gestureEpoch) || drag != null && !pageGestureIsCurrent(drag.epoch)) {
            if (drag != null && edgePageDrag === drag) clearEdgeDrag()
            clearSubgridPreview()
            return
        }
        if (!moved) {
            if (drag != null && edgePageDrag === drag) clearEdgeDrag()
            showFolderMenu(folder, anchor)
            return
        }
        if (drag?.requestedPage == null && dock.isVisible && withinDockDropBounds(x, y)) {
            if (drag != null && edgePageDrag === drag) clearEdgeDrag()
            val local = dockSlotAt(x, y) ?: return
            val column = DockPages.globalSlot(dock.currentPage, local, dock.capacity)
            val slot = renderedState.dock.dropColumn(column, capacityPerPage = dock.capacity, pageCount = dock.pageCount) ?: return
            controller.reorderDockEntry(DockIdentity.Folder(folder.id), slot, DockPlacementExpectation(slot, renderedState.dock.slots[slot], dock.capacity, dock.pageCount), folder.cellIndex)
        } else {
            val bounds = boundsInRoot(workspace)
            if (renderedState.grid.subgrid) {
                requestSubgridPreview(
                    if (drag == null || isRenderedDragPage(drag)) workspace.positionAtLocal(x - bounds.left, y - bounds.top) else null,
                )
                finishSubgridPreview(onRejected = { if (drag != null && edgePageDrag === drag) clearEdgeDrag() }) { request, token ->
                    if (gestureEpoch != null && !pageGestureIsCurrent(gestureEpoch)) { if (drag != null && edgePageDrag === drag) clearEdgeDrag(); return@finishSubgridPreview }
                    val destination = drag?.requestedPage
                    val position = request.position
                    val move: suspend () -> Boolean = {
                        if (destination == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                            controller.finishNewWorkspacePagePreviewWithFolderAtPosition(folder, position.x, position.y, request.state.grid)
                        } else {
                            controller.moveDockFolderToPosition(folder, destination ?: request.state.activePageId, position.x, position.y, token)
                        }
                    }
                    if (drag != null && destination != null) submitEdgeDrop(drag, destination, move)
                    else {
                        if (drag != null && edgePageDrag === drag) clearEdgeDrag()
                        move()
                    }
                }
                return
            }
            val cell = workspace.folderDropTarget(x - bounds.left, y - bounds.top) ?: return
            controller.moveDockFolderToWorkspace(folder, renderedState.activePageId, cell)
        }
    }

    private fun boundsInRoot(view: View): Rect = dragBounds.apply {
        set(0, 0, view.width, view.height)
        dragLayer.offsetDescendantRectToMyCoords(view, this)
    }

    /**
     * Computes and previews the drop target in launcher-root coordinates. The
     * dock zone wins when the finger is over it; otherwise the workspace
     * converts the point into its local cell coordinates.
     */
    private fun clearSubgridPreview() {
        subgridRequest = null
        subgridPreviewJob?.cancel()
        subgridPreviewJob = null
        subgridPreview = null
        subgridPreviewReady = false
        workspace.showSubgridPreview(null)
    }

    private fun requestSubgridPreview(
        position: WorkspacePosition?,
        excludedItemId: Long? = null,
        excludedFolderId: Long? = null,
        group: Pair<Int, CellContent>? = null,
        popupSource: ShortcutDragSource? = null,
    ) {
        if (position == null || effectiveLayoutLocked() || popupSource?.permits(workspacePreferences.layoutLocked) == false ||
            !pageGestureIsCurrent(controller.workspacePageEpoch)
        ) {
            clearSubgridPreview()
            return
        }
        val state = renderedState
        if (group != null && (state.reservedWorkspaceCellsMask and state.grid.fullMask) == state.grid.fullMask) { clearSubgridPreview(); return }
        val request = SubgridRequest(state, controller.workspacePageEpoch, position, excludedItemId, excludedFolderId, group, popupSource)
        if (subgridRequest == request) return
        clearSubgridPreview()
        subgridRequest = request
        if (group != null || state.activePageId == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
            subgridPreviewReady = true
            workspace.showSubgridPreview(position)
            return
        }
        subgridPreviewJob = lifecycleScope.launch {
            val preview = controller.previewSubgridPlacement(
                state.activePageId, position.x, position.y, excludedItemId, excludedFolderId, popupSource,
            )
            if (popupSource?.permits(workspacePreferences.layoutLocked) == false ||
                !pageGestureIsCurrent(request.pageEpoch) || subgridRequest !== request || renderedState.activePageId != state.activePageId ||
                renderedState.grid != state.grid || renderedState.workspaceCells != state.workspaceCells ||
                renderedState.reservedWorkspaceCellsMask != state.reservedWorkspaceCellsMask
            ) return@launch
            subgridPreview = preview
            subgridPreviewReady = preview != null
            if (preview != null) {
                val moved = preview.moves.mapNotNull { move ->
                    val content = workspace.contentAt(move.sourceCell)
                    val matches = when (content) {
                        is CellContent.App -> !move.folder && content.pinId == move.id
                        is CellContent.FolderCell -> move.folder && content.folder.id == move.id
                        else -> false
                    }
                    if (matches) state.grid.position(move.cell, move.exactX, move.exactY)?.let { move.sourceCell to it }
                    else null
                }.toMap()
                workspace.showSubgridPreview(position, moved)
            }
        }
    }

    private fun finishSubgridPreview(
        onRejected: () -> Unit = {},
        action: suspend (SubgridRequest, SubgridLayoutToken?) -> Unit,
    ) {
        val request = subgridRequest ?: run {
            onRejected()
            return
        }
        val previewJob = subgridPreviewJob
        lifecycleScope.launch {
            previewJob?.join()
            val sameRequest = subgridRequest === request
            val ready = pageGestureIsCurrent(request.pageEpoch) && sameRequest && subgridPreviewReady &&
                request.popupSource?.permits(workspacePreferences.layoutLocked) != false &&
                renderedState.activePageId == request.state.activePageId &&
                renderedState.grid == request.state.grid &&
                renderedState.workspaceCells == request.state.workspaceCells &&
                renderedState.reservedWorkspaceCellsMask == request.state.reservedWorkspaceCellsMask
            val token = subgridPreview?.token
            val reject = !ready && (sameRequest || subgridRequest == null)
            if (sameRequest) clearSubgridPreview()
            if (ready) {
                val accepted = controller.commitWorkspaceGesture(request.pageEpoch) {
                    action(request, token)
                    true
                }
                if (!accepted) onRejected()
            } else if (reject) onRejected()
        }
    }

    private fun requestSubgridAppPreview(source: DragSource, x: Float, y: Float) {
        if (!pageGestureIsCurrent(source.pageEpoch)) { clearSubgridPreview(); return }
        val edge = edgePageDrag
        if (edge != null && !isRenderedDragPage(edge)) {
            clearSubgridPreview()
            return
        }
        val position = workspace.positionAtLocal(x, y)
        if (position == null) {
            clearSubgridPreview()
            return
        }
        val group = workspace.subgridContentAtLocal(x, y, position)
        val content = group?.second
        val own = source.container == Container.WORKSPACE && !source.fromDrawer &&
            source.pageId == renderedState.activePageId && content is CellContent.App &&
            ((source.pinId != null && source.pinId == content.pinId) ||
                (source.pinId == null && group?.first == source.fromCell))
        val duplicate = source.fromDrawer && source.popupSource == null && when (content) {
            is CellContent.App -> content.app.key == source.app.key
            is CellContent.FolderCell -> renderedState.folderContents[content.folder.id].orEmpty().any { it.app.key == source.app.key }
            else -> false
        }
        if (own || duplicate) {
            clearSubgridPreview()
            return
        }
        requestSubgridPreview(
            group?.let { workspace.positionOf(it.first) } ?: position,
            excludedItemId = source.pinId.takeIf { source.container == Container.WORKSPACE && !source.fromDrawer },
            group = group,
            popupSource = source.popupSource,
        )
    }

    private fun finishSubgridAppDrop(source: DragSource, edge: EdgePageDrag?, x: Float, y: Float) {
        val bounds = boundsInRoot(workspace)
        requestSubgridAppPreview(source, x - bounds.left, y - bounds.top)
        finishSubgridPreview(onRejected = {
            if (edge != null && edgePageDrag === edge) clearEdgeDrag()
            if (source.systemDrag && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
            }
        }) { request, token ->
            if (!pageGestureIsCurrent(source.pageEpoch)) { if (edge != null && edgePageDrag === edge) clearEdgeDrag(); return@finishSubgridPreview }
            val destination = request.state.activePageId
            val position = request.position
            val move: suspend () -> Boolean = move@{
                if (source.systemDrag && (effectiveLayoutLocked() ||
                    !folderPickerProfileAvailable(source.app.key.userSerial) ||
                    !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                ) {
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
                    }
                    return@move false
                }
                val pinId = if (!source.fromDrawer && source.container == Container.WORKSPACE) {
                    source.pinId ?: edge?.stablePinId ?: controller.workspacePinId(source.app, source.fromCell, source.pageId)
                } else null
                val dropSource = when {
                    source.fromDrawer -> SubgridFolderDropSource.Drawer
                    source.container == Container.DOCK -> SubgridFolderDropSource.Dock(source.dockPinId, source.fromCell)
                    pinId != null -> SubgridFolderDropSource.Workspace(
                        pinId, source.pageId, source.fromCell, source.exactX, source.exactY,
                    )
                    else -> return@move false
                }
                val group = request.group
                val placed = when (val target = group?.second) {
                    is CellContent.App -> {
                        val targetId = target.pinId ?: return@move false
                        controller.createFolderAtPosition(
                            source.app, targetId, destination, group?.first ?: return@move false, target.exactX, target.exactY,
                            position.x, position.y, "", dropSource, expectedSource = source.popupSource,
                        )
                    }
                    is CellContent.FolderCell -> controller.addToFolderAtPosition(
                        source.app, target.folder, position.x, position.y, dropSource, expectedSource = source.popupSource,
                    )
                    is CellContent.WidgetCell -> false
                    null -> when {
                        destination == NEW_WORKSPACE_PAGE_PREVIEW_ID && pinId != null ->
                            controller.finishNewWorkspacePagePreviewAtPosition(
                                pinId, source.pageId, source.fromCell, source.exactX, source.exactY,
                                position.x, position.y, request.state.grid,
                            )
                        destination == NEW_WORKSPACE_PAGE_PREVIEW_ID && source.fromDrawer ->
                            controller.finishNewWorkspacePagePreviewFromDrawerAtPosition(
                                source.app, position.x, position.y, request.state.grid, expectedSource = source.popupSource,
                            )
                        destination == NEW_WORKSPACE_PAGE_PREVIEW_ID && source.container == Container.DOCK ->
                            controller.finishNewWorkspacePagePreviewWithDockPinAtPosition(
                                source.dockPinId, position.x, position.y, request.state.grid, source.fromCell,
                            )
                        destination == NEW_WORKSPACE_PAGE_PREVIEW_ID -> false
                        source.fromDrawer -> controller.insertWorkspaceAtPosition(source.app, destination, position.x, position.y, token, expectedSource = source.popupSource)
                        source.container == Container.DOCK ->
                            controller.moveDockPinToPosition(source.dockPinId, destination, position.x, position.y, token, source.fromCell)
                        pinId != null -> controller.moveWorkspacePinToPosition(
                            pinId, source.pageId, source.fromCell, source.exactX, source.exactY,
                            destination, position.x, position.y, token,
                        )
                        else -> false
                    }
                }
                if (placed && source.drawerShortcut) workspacePreferences.drawerOpening = DrawerOpening.ICON
                placed
            }
            if (edge?.requestedPage != null) {
                submitEdgeDrop(edge, destination, move)
            } else {
                if (edge != null && edgePageDrag === edge) clearEdgeDrag()
                move()
            }
        }
    }

    private fun hideHomeDragTargets() {
        homeDragTargets?.hide()
        homeDragAppAction = null
    }

    private fun performHomeDragTarget(source: DragSource, target: HomeDragTarget, appAction: PopupAppTarget?) {
        if (effectiveLayoutLocked() || !pageGestureIsCurrent(source.pageEpoch) ||
            !drawer.isProfileCurrent(source.app.key.userSerial)
        ) return
        when (target) {
            HomeDragTarget.REMOVE -> when (source.container) {
                Container.WORKSPACE -> source.pinId?.let { controller.removeFromWorkspace(source.app, source.fromCell, source.pageId, it) }
                Container.DOCK -> if (source.dockPinId != 0L) controller.removeFromDock(source.dockPinId)
            }
            HomeDragTarget.INFO -> if (homeDragSourceIsCurrent(source) && !source.app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) controller.openAppInfo(source.app)
            HomeDragTarget.UNINSTALL -> {
                if (!popupMenuPreferences.actions().uninstallHome || appAction == null ||
                    !homeDragSourceIsCurrent(source) || !popupAppActions.uninstall(appAction)
                ) {
                    showSnackbar(R.string.menu_action_unavailable, null)
                }
            }
        }
    }

    private fun homeDragSourceIsCurrent(source: DragSource): Boolean {
        val state = controller.state.value
        return when (source.container) {
            Container.WORKSPACE -> source.pinId != null && state.activePageId == source.pageId &&
                (state.workspaceCells[source.fromCell] as? CellContent.App)?.let {
                    it.pinId == source.pinId && it.app.key == source.app.key
                } == true
            Container.DOCK -> (state.dock.entryAt(source.fromCell) as? DockEntry.App)?.pin?.let {
                it.id == source.dockPinId && it.app.key == source.app.key
            } == true
            else -> false
        }
    }


    private fun showHomeDragTargets(source: DragSource) {
        homeDragAppAction = null
        if (!appearance.showHomeDragTargets || effectiveLayoutLocked() ||
            !pageGestureIsCurrent(source.pageEpoch) || !drawer.isProfileCurrent(source.app.key.userSerial) ||
            source.fromDrawer || source.systemDrag ||
            (source.container == Container.WORKSPACE && source.pinId == null) ||
            (source.container == Container.DOCK && source.dockPinId == 0L)
        ) return
        val appActions = popupMenuPreferences.actions()
        val appAction = if (appActions.uninstallHome) popupAppActions.target(source.app.key) else null
        homeDragAppAction = appAction
        val actions = buildList {
            add(HomeDragTarget.REMOVE)
            if (!source.app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) add(HomeDragTarget.INFO)
            if (appAction != null && popupAppActions.canUninstall(appAction)) add(HomeDragTarget.UNINSTALL)
        }
        val margin = (16 * resources.displayMetrics.density).toInt()
        val host = homeDragTargets ?: HomeDragTargetsView(this).also {
            homeDragTargets = it
            dragLayer.addView(it, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP,
            ).apply {
                setMargins(
                    safeHomeInsets.left + margin,
                    safeHomeInsets.top + margin,
                    safeHomeInsets.right + margin,
                    0,
                )
            })
        }
        host.show(actions)
    }

    private fun updateDragTarget(x: Float, y: Float) {
        val source = dragSource ?: return
        val target = homeDragTargets?.targetAt(dragLayer, x, y)
        homeDragTargets?.highlight(target)
        if (target != null) {
            workspace.showDropHighlight(null)
            dock.showSlotHighlight(null)
            clearSubgridPreview()
            return
        }
        if (homeDragTargets?.containsPoint(dragLayer, x, y) == true) {
            workspace.showDropHighlight(null)
            dock.showSlotHighlight(null)
            clearSubgridPreview()
            return
        }
        val edge = edgePageDrag
        if (edge?.requestedPage == null && dock.isVisible && withinDockDropBounds(x, y)) {
            workspace.showDropHighlight(null)
            clearSubgridPreview()
            dock.showGlobalSlotHighlight(dockDropColumn(x, y))
            return
        }
        if (dock.isVisible && withinDockDropBounds(x, y)) {
            workspace.showDropHighlight(null)
            dock.showSlotHighlight(null)
            clearSubgridPreview()
            return
        }
        dock.showSlotHighlight(null)
        if (renderedState.grid.subgrid || source.systemDrag) {
            val bounds = boundsInRoot(workspace)
            requestSubgridAppPreview(source, x - bounds.left, y - bounds.top)
            return
        }
        workspace.showDropHighlight(workspaceDropCell(source, x, y))
    }

    /** Commits the drag result, or falls back to the context menu without movement. */
    private fun onDragReleased(
        container: Container,
        x: Float,
        y: Float,
        moved: Boolean,
        cancelled: Boolean,
        app: LauncherApp,
        anchor: View,
    ) {
        val source = dragSource
        val releasedTarget = if (moved && !cancelled) homeDragTargets?.targetAt(dragLayer, x, y) else null
        val releasedInStrip = moved && !cancelled && homeDragTargets?.containsPoint(dragLayer, x, y) == true
        val releasedAppAction = homeDragAppAction
        workspace.showDropHighlight(null)
        dock.showSlotHighlight(null)
        hideHomeDragTargets()
        dragSource = null
        val edge = edgePageDrag?.takeIf { it.homePin != null && it.homePin === source }
        if (controller.workspaceRestoreInProgress ||
            source != null && !drawer.isProfileCurrent(source.app.key.userSerial) ||
            source != null && !pageGestureIsCurrent(source.pageEpoch) ||
            edge != null && !pageGestureIsCurrent(edge.epoch)
        ) {
            clearSubgridPreview()
            if (edge != null && edgePageDrag === edge) clearEdgeDrag()
            return
        }
        if (source != null && releasedTarget != null) {
            clearSubgridPreview()
            if (edge != null && edgePageDrag === edge) clearEdgeDrag()
            performHomeDragTarget(source, releasedTarget, releasedAppAction)
            return
        }
        if (releasedInStrip) {
            clearSubgridPreview()
            if (edge != null && edgePageDrag === edge) clearEdgeDrag()
            return
        }
        if (source != null && !cancelled && moved && edge?.requestedPage == null && dock.isVisible &&
            withinDockDropBounds(x, y) && dockDropColumn(x, y) == null
        ) {
            clearSubgridPreview()
            if (edge != null && edgePageDrag === edge) clearEdgeDrag()
            return
        }
        if (source != null && !cancelled && moved && renderedState.grid.subgrid &&
            (edge?.requestedPage != null || !dock.isVisible || !withinDockDropBounds(x, y))
        ) {
            finishSubgridAppDrop(source, edge, x, y)
            return
        }
        clearSubgridPreview()
        if (edge?.requestedPage != null && !cancelled && moved && source != null) {
            dropHomePinOnPreview(edge, source, x, y)
            return
        }
        if (edge != null) clearEdgeDrag()
        if (source == null || cancelled) return

        if (!moved) {
            when {
                source.fromDrawer -> showDrawerItemMenu(anchor, app, source.pageId, touchHold = true)
                container == Container.WORKSPACE -> showWorkspaceItemMenu(anchor, app, source.fromCell, source.pageId, source.pinId)
                else -> showDockItemMenu(anchor, app, source.dockPinId)
            }
            return
        }

        commitDrop(source, x, y)
    }

    /** Root-driven drag release (drawer sources; the drawer closes mid-gesture). */
    private fun onRootDragReleased(x: Float, y: Float) {
        val source = dragSource
        if (source?.systemDrag == true) {
            onRootDragCancelled()
            return
        }
        val moved = rootDragMoved
        val edge = edgePageDrag?.takeIf { it.homePin === source }
        if (controller.workspaceRestoreInProgress ||
            source != null && !drawer.isProfileCurrent(source.app.key.userSerial) ||
            source != null && !pageGestureIsCurrent(source.pageEpoch) ||
            edge != null && !pageGestureIsCurrent(edge.epoch)
        ) {
            onRootDragCancelled()
            return
        }
        if (source != null && moved && renderedState.grid.subgrid &&
            (edge?.requestedPage != null || !dock.isVisible || !withinDockDropBounds(x, y))
        ) {
            dragSource = null
            rootDragMoved = false
            backCallback.isEnabled = drawer.isOpen || edge != null || feed != null
            finishSubgridAppDrop(source, edge, x, y)
            return
        }
        onRootDragCancelled()
        if (source != null && moved) commitDrop(source, x, y)
    }

    private fun cancelDrawerGesture() {
        if (dragSource?.fromDrawer == true || catalogShortcutDragging) onRootDragCancelled()
    }

    private fun onRootDragCancelled() {
        hideHomeDragTargets()
        catalogShortcutDragging = false
        if (dragSource?.fromDrawer == true && dragSource?.systemDrag != true) drawer.transferHeldDrawerAppToRoot()
        if (edgePageDrag?.homePin != null && edgePageDrag?.submitting == false) clearEdgeDrag()
        clearSubgridPreview()
        dragSource = null
        workspace.showDropHighlight(null)
        dock.showSlotHighlight(null)
        rootDragMoved = false
        backCallback.isEnabled = drawer.isOpen || feed != null
        refreshFolderAppearanceWhenIdle()
    }

    // The search bar and navigation inset are outside the dock's drop area.
    private fun withinDockDropBounds(x: Float, y: Float): Boolean {
        val bounds = boundsInRoot(dock)
        return x >= bounds.left && x < bounds.right && y >= bounds.top && y < bounds.bottom
    }

    private fun dockSlotAt(x: Float, y: Float): Int? {
        val bounds = boundsInRoot(dock)
        return dock.slotAtLocal(x - bounds.left, y - bounds.top)
    }

    private fun dockDropColumn(x: Float, y: Float): Int? {
        val slot = dockSlotAt(x, y) ?: return null
        return renderedState.dock.dropColumn(
            DockPages.globalSlot(dock.currentPage, slot, dock.capacity),
            capacityPerPage = dock.capacity,
            pageCount = dock.pageCount,
        )
    }

    private fun workspaceDropCell(source: DragSource, x: Float, y: Float): Int? {
        val bounds = boundsInRoot(workspace)
        val localX = x - bounds.left
        val localY = y - bounds.top
        val hit = workspace.contentAtLocal(localX, localY)
        if (hit?.second is CellContent.WidgetCell) return null
        val cell = hit?.first ?: workspace.cellAtLocal(localX, localY) ?: return null
        if (hit == null && workspace.folderDropTarget(localX, localY) == null) return null
        if (workspace.isCellReserved(cell) && hit == null) return null
        if (cell == source.fromCell && source.container == Container.WORKSPACE && !source.fromDrawer &&
            source.pageId == renderedState.activePageId &&
            !((source.exactX != null || source.exactY != null) &&
                workspace.cellAtLocal(localX, localY) == source.fromCell)) return null
        if (!source.fromDrawer) return cell

        // A drawer drag copies an app; moving an existing pin is a separate operation.
        val key = source.app.key
        val duplicate = when (val content = workspace.contentAt(cell)) {
            null -> false
            is CellContent.App -> content.app.key == key
            is CellContent.FolderCell -> renderedState.folderContents[content.folder.id].orEmpty().any { it.app.key == key }
            is CellContent.WidgetCell -> false        }
        return if (duplicate) null else cell
    }

    private fun commitDrop(source: DragSource, x: Float, y: Float) {
        if (layoutLocked) return
        if (dock.isVisible && withinDockDropBounds(x, y)) {
            val column = dockSlotAt(x, y) ?: return
            val index = DockPages.globalSlot(dock.currentPage, column, dock.capacity)
            val tile = dock.getChildAt(column)
            val bounds = boundsInRoot(dock)
            val axis = if (dock.landscapeRail) y - bounds.top else x - bounds.left
            val start = if (dock.landscapeRail) tile?.top else tile?.left
            val length = if (dock.landscapeRail) tile?.height else tile?.width
            if (tile != null && start != null && length != null &&
                axis >= start + length / 4f && axis <= start + length * 3f / 4f
            ) {
                when (val target = renderedState.dock.entryAt(index)) {
                    is DockEntry.App -> if (target.pin.id != source.dockPinId) {
                        controller.createDockFolder(source.app, target.pin.id, "", source.folderDropSource(), DockPlacementExpectation(index, renderedState.dock.slots[index], dock.capacity, dock.pageCount))
                        return
                    }
                    is DockEntry.Folder -> {
                        controller.addToFolder(source.app, target.folder.id, source.folderDropSource(), DockPlacementExpectation(index, renderedState.dock.slots[index], dock.capacity, dock.pageCount))
                        return
                    }
                    null -> {}
                }
            }
            val dropColumn = dockDropColumn(x, y)
            if (dropColumn == null) {
                if (source.container != Container.DOCK) showMessage(LauncherMessage.DOCK_FULL)
                return
            }
            val slot = dropColumn
            val expected = DockPlacementExpectation(slot, renderedState.dock.slots[slot], dock.capacity, dock.pageCount)
            when {
                source.fromDrawer -> controller.insertIntoDock(source.app, slot, expected)
                source.container == Container.DOCK -> controller.reorderDockEntry(DockIdentity.App(source.dockPinId), slot, expected, source.fromCell)
                renderedState.grid.subgrid -> lifecycleScope.launch {
                    controller.commitWorkspaceGesture(source.pageEpoch) {
                        val pinId = source.pinId
                            ?: controller.workspacePinId(source.app, source.fromCell, source.pageId)
                            ?: return@commitWorkspaceGesture false
                        controller.moveWorkspacePinToDockAtPosition(
                            pinId, source.pageId, source.fromCell, source.exactX, source.exactY, slot, expected,
                        )
                    }
                }
                else -> controller.moveWorkspaceToDock(source.app, source.fromCell, slot, source.pageId, expected, source.pinId)
            }
            return
        }
        val cell = workspaceDropCell(source, x, y) ?: return
        commitOnCell(source, source.app, cell)
    }

    private fun startFolderMemberDrag(folder: Folder, pinId: Long): Boolean {
        if (!pageGestureIsCurrent(controller.workspacePageEpoch)) return false
        val state = renderedState
        if (layoutLocked || dragSource != null || folderMemberDrag != null || edgePageDrag != null ||
            state.isDragPagePreview ||
            (folder.pageId != null && state.activePageId != folder.pageId) ||
            state.folderContents[folder.id].orEmpty().none { it.id == pinId }
        ) return false
        val member = state.folderContents[folder.id].orEmpty().firstOrNull { it.id == pinId } ?: return false
        if (!drawer.isProfileCurrent(member.app.key.userSerial)) return false
        folderMemberDrag = FolderMemberDrag(folder.id, pinId, folder.pageId, controller.workspacePageEpoch, folder)
        edgePageDrag = EdgePageDrag()
        return true
    }

    private fun folderMemberDropCell(source: FolderMemberDrag, localX: Float, localY: Float): Int? {
        if (layoutLocked) return null
        val drag = edgePageDrag
        if (drag != null && !isRenderedDragPage(drag)) return null
        if (drag?.requestedPage == null && source.pageId != null && renderedState.activePageId != source.pageId) return null
        return workspace.folderDropTarget(localX, localY)
    }

    private fun updateFolderMemberDrag(rawX: Float, rawY: Float) {
        val source = folderMemberDrag ?: return
        workspace.getLocationOnScreen(workspaceScreenLocation)
        val x = rawX - workspaceScreenLocation[0]
        val y = rawY - workspaceScreenLocation[1]
        edgePageDrag?.let { updateEdgeDwell(it, x, y) }
        val workspaceBounds = boundsInRoot(workspace)
        val rootX = x + workspaceBounds.left
        val rootY = y + workspaceBounds.top
        if (edgePageDrag?.requestedPage == null && dock.isVisible && withinDockDropBounds(rootX, rootY)) {
            workspace.showDropHighlight(null)
            clearSubgridPreview()
            dock.showGlobalSlotHighlight(dockDropColumn(rootX, rootY))
            return
        }
        dock.showSlotHighlight(null)
        if (renderedState.grid.subgrid) {
            requestSubgridPreview(if (folderMemberDropCell(source, x, y) != null) workspace.positionAtLocal(x, y) else null)
            return
        }
        workspace.showDropHighlight(folderMemberDropCell(source, x, y))
    }

    private fun clearFolderMemberDrag(keepPreview: Boolean = false) {
        if (folderMemberDrag == null) return
        folderMemberDrag = null
        if (!keepPreview) {
            clearEdgeDrag()
            clearSubgridPreview()
        }
        workspace.showDropHighlight(null)
        dock.showSlotHighlight(null)
        refreshFolderAppearanceWhenIdle()
    }

    private fun finishFolderMemberDrag(rawX: Float, rawY: Float, cancelled: Boolean): Boolean {
        val source = folderMemberDrag ?: return false
        val member = renderedState.folderContents[source.folderId].orEmpty().firstOrNull { it.id == source.pinId }
        if (member == null || !drawer.isProfileCurrent(member.app.key.userSerial)) { clearFolderMemberDrag(); return false }
        if (!pageGestureIsCurrent(source.epoch) || edgePageDrag?.let { !pageGestureIsCurrent(it.epoch) } == true) { clearFolderMemberDrag(); return false }
        val dialog = folderDialog
        workspace.getLocationOnScreen(workspaceScreenLocation)
        val workspaceBounds = boundsInRoot(workspace)
        val rootX = rawX - workspaceScreenLocation[0] + workspaceBounds.left
        val rootY = rawY - workspaceScreenLocation[1] + workspaceBounds.top
        if (!cancelled && dialog != null && !layoutLocked && edgePageDrag?.requestedPage == null &&
            dock.isVisible && withinDockDropBounds(rootX, rootY)
        ) {
            val localColumn = dockSlotAt(rootX, rootY)
            if (localColumn == null) {
                clearFolderMemberDrag()
                return false
            }
            val slot = DockPages.globalSlot(dock.currentPage, localColumn, dock.capacity)
            val expected = DockPlacementExpectation(slot, renderedState.dock.slots[slot], dock.capacity, dock.pageCount)
            val tile = dock.getChildAt(localColumn)
            val dockBounds = boundsInRoot(dock)
            val axis = if (dock.landscapeRail) rootY - dockBounds.top else rootX - dockBounds.left
            val start = if (dock.landscapeRail) tile?.top else tile?.left
            val length = if (dock.landscapeRail) tile?.height else tile?.width
            val group = renderedState.dock.entryAt(slot) != null && tile != null && tile.isVisible && start != null && length != null &&
                axis >= start + length / 4f && axis <= start + length * 3f / 4f
            clearFolderMemberDrag()
            lifecycleScope.launch {
                val placed = controller.commitWorkspaceGesture(source.epoch) {
                    controller.moveFolderMemberToDock(source.pinId, source.folder, slot, expected, group)
                }
                if (dialog === folderDialog) dialog.finishMemberDrop(placed)
            }
            return true
        }
        if (renderedState.grid.subgrid) {
            val x = rawX - workspaceScreenLocation[0]
            val y = rawY - workspaceScreenLocation[1]
            val drag = edgePageDrag
            if (cancelled || dialog == null || folderMemberDropCell(source, x, y) == null) {
                clearFolderMemberDrag()
                clearSubgridPreview()
                return false
            }
            val destination = drag?.requestedPage
            requestSubgridPreview(workspace.positionAtLocal(x, y))
            clearFolderMemberDrag(keepPreview = true)
            finishSubgridPreview(onRejected = {
                if (edgePageDrag === drag) clearEdgeDrag()
                if (dialog === folderDialog) dialog.finishMemberDrop(false)
            }) { request, token ->
                if (drag != null && !pageGestureIsCurrent(drag.epoch)) { if (edgePageDrag === drag) clearEdgeDrag(); if (dialog === folderDialog) dialog.finishMemberDrop(false); return@finishSubgridPreview }
                val position = request.position
                val move: suspend () -> Boolean = {
                    if (destination == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                        controller.finishNewWorkspacePagePreviewFromFolderAtPosition(
                            source.pinId, source.folderId, source.pageId, position.x, position.y, request.state.grid,
                        )
                    } else {
                        controller.moveFolderMemberToPosition(
                            source.pinId, source.folderId, source.pageId, destination ?: request.state.activePageId,
                            position.x, position.y, token,
                        )
                    }
                }
                if (drag != null && destination != null) {
                    submitEdgeDrop(drag, destination, move) { placed ->
                        if (dialog === folderDialog) dialog.finishMemberDrop(placed)
                    }
                } else {
                    if (edgePageDrag === drag) clearEdgeDrag()
                    val placed = move()
                    if (dialog === folderDialog) dialog.finishMemberDrop(placed)
                }
            }
            return true
        }
        val cell = if (cancelled || dialog == null) null else {
            folderMemberDropCell(source, rawX - workspaceScreenLocation[0], rawY - workspaceScreenLocation[1])
        }
        val drag = edgePageDrag
        val destination = drag?.requestedPage
        clearFolderMemberDrag(keepPreview = cell != null && destination != null)
        if (cell == null || dialog == null) return false
        if (drag != null && destination != null) {
            val grid = renderedState.grid
            submitEdgeDrop(
                drag, destination,
                move = {
                    if (destination == NEW_WORKSPACE_PAGE_PREVIEW_ID) {
                        controller.finishNewWorkspacePagePreviewFromFolder(
                            source.pinId, source.folderId, source.pageId, cell, grid,
                        )
                    } else {
                        controller.moveFolderMemberToCell(source.pinId, source.folderId, source.pageId, cell, destination)
                    }
                },
                finish = { placed -> if (dialog === folderDialog) dialog.finishMemberDrop(placed) },
            )
        } else {
            lifecycleScope.launch {
                val placed = controller.commitWorkspaceGesture(source.epoch) { controller.moveFolderMemberToCell(source.pinId, source.folderId, source.pageId, cell, renderedState.activePageId) }
                if (dialog === folderDialog) dialog.finishMemberDrop(placed)
            }
        }
        return true
    }

    private fun reorderFolderMember(targetId: Long): Boolean {
        val source = folderMemberDrag ?: return false
        val members = renderedState.folderContents[source.folderId].orEmpty()
        if (members.none { it.id == source.pinId && drawer.isProfileCurrent(it.app.key.userSerial) } ||
            members.none { it.id == targetId && drawer.isProfileCurrent(it.app.key.userSerial) }
        ) { clearFolderMemberDrag(); return false }
        clearFolderMemberDrag()
        val dialog = folderDialog ?: return false
        if (!pageGestureIsCurrent(source.epoch) || layoutLocked || source.pinId == targetId ||
            (source.pageId != null && renderedState.activePageId != source.pageId)
        ) return false
        lifecycleScope.launch {
            controller.commitWorkspaceGesture(source.epoch) { controller.reorderFolderMember(source.folderId, source.pageId, source.pinId, targetId) }
            if (dialog === folderDialog) dialog.finishMemberReorder()
        }
        return true
    }

    private fun profileVisibleFolderState(state: LauncherUiState): LauncherUiState {
        val eligible = if (drawer.profileAccessPending) emptySet() else drawer.eligibleProfileSerials
        if (state.folderContents.values.all { members -> members.all { it.app.key.userSerial in eligible } }) return state
        return state.copy(folderContents = state.folderContents.mapValues { (_, members) ->
            members.filter { it.app.key.userSerial in eligible }
        })
    }

    private fun showFolderDialog(folder: Folder, focusedMemberId: Long? = null) {
        pageDecoration.hideNow()
        folderDialog?.dismiss()
        val dialog = FolderDialog(
            context = this,
            folder = folder,
            pendingMemberFocus = focusedMemberId,
            onLaunch = { if (folder.pageId == null) launchDockApp(it) else launchApp(it) },
            onMemberDragStarted = { startFolderMemberDrag(folder, it.id) },
            onMemberDragMoved = ::updateFolderMemberDrag,
            onMemberDragFinished = ::finishFolderMemberDrag,
            onMemberReordered = ::reorderFolderMember,
            onAppInfo = { if (drawer.isProfileCurrent(it.key.userSerial)) controller.openAppInfo(it) },
            onAddAppActions = { popup, app -> addPopupAppActions(popup, app, fromDrawer = false) },
            onPrepareItemMenu = { pin, anchor, show -> prepareFolderItemMenu(folder, pin, anchor, show) },
            onRemoveFromFolder = { pinId ->
                val member = renderedState.folderContents[folder.id].orEmpty().firstOrNull { it.id == pinId }
                if (member != null && drawer.isProfileCurrent(member.app.key.userSerial)) {
                    removeFolderItems(folder.pageId ?: renderedState.activePageId) {
                        controller.removeFromFolder(pinId, folder.id, renderedState.activePageId)
                    }
                }
            },
            onEditMember = { pin -> promptFolderMemberRename(folder.id, pin) },
            onMemberSwipe = { pin, down -> launchFolderMemberSwipe(folder.id, pin, down) },
            onRename = { promptFolderRename(folder.id) },
            onSelectApps = { promptFolderAppPicker(folder, false) },
            onSort = {
                if (!layoutLocked && (folder.pageId == null || renderedState.activePageId == folder.pageId)) {
                    controller.sortFolderMembers(folder, resources.configuration.locales[0])
                }
            },
            onShowPopup = ::showPopup,
            onDismissed = {
                if (appWidgetPickerSource?.folder?.dialog === folderDialog) appWidgetPicker?.dismiss()
                clearFolderMemberDrag()
                snackbarJob?.cancel()
                folderDialog = null
                homeUiState.openFolderId = null
                homeUiState.focusedMemberId = null
                renderedState.folders[folder.id]?.let { anchor ->
                    requestHomeShortcutFocus(
                        if (anchor.pageId == null) ShortcutFocus.Dock(DockIdentity.Folder(anchor.id))
                        else ShortcutFocus.WorkspaceFolder(anchor.pageId, anchor.cellIndex, anchor.id)
                    )
                }
            },
        )
        dialog.showAppNames = showAppNames
        dialog.layoutLocked = layoutLocked
        folderDialog = dialog
        homeUiState.openFolderId = folder.id
        homeUiState.focusedMemberId = null
        dialog.show(
            homeContent, appliedThemeMode, palette,
            anchor = if (folder.pageId == null) {
                dock.childAtPin(renderedState.dock.entries.indexOfFirst { it.identity == DockIdentity.Folder(folder.id) })
            } else {
                workspace.findChildForCell(folder.cellIndex)
            },
        )
        dialog.update(profileVisibleFolderState(renderedState))
    }

    private fun dismissFolderDialog() {
        homeUiState.openFolderId = null
        homeUiState.focusedMemberId = null
        folderDialog?.dismiss()
    }

    private fun showFolderMenu(folder: Folder, anchor: View) {
        if (layoutLocked) {
            showSnackbar(R.string.workspace_layout_locked, null)
            return
        }
        val popup = VesnaPopupMenu(anchor)
        val keyboardMenu = !anchor.isInTouchMode && anchor.hasFocus()
        popup.add(R.string.folder_unpin, icon = R.drawable.ic_popup_remove) { unpinFolderWithUndo(folder, keyboardMenu) }
        popup.add(R.string.folder_action_select_apps, icon = R.drawable.ic_popup_select_apps) { promptFolderAppPicker(folder, keyboardMenu) }
        popup.add(R.string.folder_action_sort, icon = R.drawable.ic_popup_sort) {
            if (!layoutLocked && (folder.pageId == null || renderedState.activePageId == folder.pageId)) {
                controller.sortFolderMembers(folder, resources.configuration.locales[0])
            }
        }
        popup.add(R.string.folder_rename) {
            schedulePageMenu {
                val current = renderedState.folders[folder.id]
                if (current != null && current.copy(firstMemberId = null) == folder.copy(firstMemberId = null)) promptFolderRename(folder.id, restoreFocus = keyboardMenu)
            }
        }
        popup.add(R.string.folder_edit, icon = R.drawable.ic_folder_edit) { promptFolderEdit(folder, keyboardMenu) }
        if (folder.pageId != null && renderedState.pageIds.size > 1) {
            popup.add(R.string.menu_move_to_page) {
                showMovePageMenu(anchor, folder.pageId, { controller.folderPageMoveOptions(folder) }) {
                    _, destinationId -> controller.moveFolderToPage(folder, destinationId)
                }
            }
        }
        showPopup(popup)
    }

    private fun renameFolderFromAccessibility(folder: Folder) {
        if (!layoutLocked && folderActionIsCurrent(folder)) promptFolderRename(folder.id, restoreFocus = true)
    }

    private fun ungroupFolderFromAccessibility(folder: Folder) {
        if (layoutLocked || !folderActionIsCurrent(folder)) return
        val pageId = folder.pageId ?: renderedState.activePageId
        removeFolderItems(pageId) { controller.removeFolder(folder.id, pageId) }
    }

    private fun promptFolderRename(folderId: Long, restoreFocus: Boolean = false) {
        val folder = renderedState.folders[folderId] ?: return
        if (effectiveLayoutLocked() || drawer.profileAccessPending ||
            (folder.pageId != null && folder.pageId != renderedState.activePageId)) return
        dismissHomeRename()
        val draft = FolderRenameDraft(
            folder.id, folder.pageId, folder.cellIndex, folder.title,
            homeUiState.folderRenameAccess.generation.get(), RenameEditorState(folder.title),
            folderDialog != null && homeUiState.openFolderId == folder.id,
            restoreFocus,
        )
        homeUiState.folderRename = draft
        showFolderRename(draft)
    }

    private fun restorePendingHomeRename(state: LauncherUiState) {
        val bundle = restoredHomeRename ?: return
        if (drawer.profileAccessPending || !state.catalogueReady) return
        if (bundle.getBoolean("drawer")) {
            val rows = drawerOverrideRows ?: return
            val key = HomeRename.key(bundle.getBundle("key")) ?: run {
                restoredHomeRename = null
                cleanupPinIconStages(this, null)
                return
            }
            if (!folderPickerProfileAvailable(key.userSerial)) return
            val app = drawerCatalogue.firstOrNull { it.key == key } ?: return
            val target = popupAppActions.target(key) ?: return
            val restored = HomeRename.fromBundle(bundle, app, homeUiState.folderRenameAccess.generation.get(), target, controller.workspacePageEpoch)
            restoredHomeRename = null
            if (restored == null || layoutLocked || !drawer.isOpen) {
                cleanupPinIconStages(this, null)
                return
            }
            val row = rows.firstOrNull { it.packageName == key.packageName && it.className == key.className && it.userSerial == key.userSerial }
            if (row != restored.drawerOriginal) {
                restored.editor.saveFailed = true
                restored.drawerConflict = true
            }
            homeUiState.drawerEditOpen = true
            homeUiState.rename = restored
            val encoded = restored.iconOverride
            if (encoded != null) {
                homeUiState.viewModelScope.launch {
                    val icon = withContext(Dispatchers.IO) { PinIconArtwork(applicationContext).resolve(encoded, key.userSerial) }
                    val owner = homeUiState.activeHome?.get()
                    if (homeUiState.rename === restored && restored.iconOverride == encoded &&
                        owner != null && owner.drawerEditCurrent(restored)) {
                        restored.previewIcon = icon ?: app.icon
                    }
                }
            }
            return
        }
        restoredHomeRename = null
        val id = bundle.getLong("id")
        val cell = bundle.getInt("cell")
        val page = if (bundle.containsKey("page")) bundle.getLong("page") else null
        val folderId = if (bundle.containsKey("folder")) bundle.getLong("folder") else null
        val workspacePin = if (folderId == null && page != null && state.activePageId == page) {
            (state.workspaceCells[cell] as? CellContent.App)?.takeIf { it.pinId == id }
        } else null
        val dockPin = if (folderId == null && page == null) {
            (state.dock.entryAt(cell) as? DockEntry.App)?.pin?.takeIf { it.id == id }
        } else null
        val folderPin = folderId?.let { folder -> state.folderContents[folder].orEmpty().firstOrNull { it.id == id } }
        val app = workspacePin?.app ?: dockPin?.app ?: folderPin?.app
        val restored = app?.let { HomeRename.fromBundle(bundle, it, homeUiState.folderRenameAccess.generation.get()) }
        if (app == null || restored == null || layoutLocked || !folderPickerProfileAvailable(app.key.userSerial) ||
            (folderId != null && !folderMemberPresent(state, folderId, id, app.key)) ||
            restored.originalIcon != app.pinIconOverride ||
            restored.originalTarget != (workspacePin?.swipeTarget ?: dockPin?.swipeTarget ?: folderPin?.swipeTarget) ||
            restored.originalDownTarget != (workspacePin?.swipeDownTarget ?: dockPin?.swipeDownTarget ?: folderPin?.swipeDownTarget)
        ) {
            cleanupPinIconStages(this, null)
            return
        }
        homeUiState.rename = restored
        if (folderId != null) {
            homeUiState.openFolderId = folderId
            homeUiState.focusedMemberId = id
        }
        if (restored.iconOverride != restored.originalIcon) {
            restored.previewIcon = controller.drawerApps.value.firstOrNull { it.key == restored.key }?.icon
            val encoded = restored.iconOverride
            if (encoded != null) {
                val fallback = restored.previewIcon
                homeUiState.viewModelScope.launch {
                    val icon = withContext(Dispatchers.IO) {
                        PinIconArtwork(applicationContext).resolve(encoded, restored.key.userSerial)
                    }
                    if (homeUiState.rename === restored && restored.iconOverride == encoded) {
                        restored.previewIcon = icon ?: fallback
                    }
                }
            }
        }
    }

    private fun suspendFolderUiForProfileRefresh() {
        renameHost?.let { host ->
            val editor = homeUiState.folderRename?.editor
            val selection = editor?.draft?.selection
            renameHost = null
            homeContent.removeView(host)
            if (editor != null && selection != null && homeUiState.folderRename?.editor === editor) {
                editor.draft.edit { this.selection = selection }
            }
        }
        folderDialog?.let { dialog ->
            homeUiState.focusedMemberId = dialog.focusedMemberId()
                ?: homeUiState.rename?.takeIf { it.folderId == homeUiState.openFolderId }?.pinId
                ?: homeUiState.focusedMemberId
            clearFolderMemberDrag()
            dialog.suspendForProfileRefresh()
            folderDialog = null
        }
    }

    private fun renderFolderUi(state: LauncherUiState) {
        homeUiState.rename?.takeIf { it.saveSucceeded }?.let {
            if (homeUiState.activeHome?.get() === this) finishPinRename(it) else return
        }
        if (drawer.profileAccessPending) {
            suspendFolderUiForProfileRefresh()
            return
        }
        if (state.pageIds.isEmpty() || !state.catalogueReady) return
        restorePendingHomeRename(state)
        homeUiState.openFolderId?.let { id ->
            val folder = state.folders[id]
            when {
                folder == null -> dismissFolderDialog()
                state.folderContents[id].orEmpty().any { it.app.key.userSerial !in drawer.eligibleProfileSerials } -> dismissFolderDialog()
                folder.pageId != null && folder.pageId != state.activePageId && (!state.isDragPagePreview || folderDialog == null) ->
                    dismissFolderDialog()
                folderDialog == null -> showFolderDialog(folder, homeUiState.focusedMemberId)
                else -> folderDialog?.update(profileVisibleFolderState(state))
            }
        }
        homeUiState.folderRename?.let { draft ->
            val folder = state.folders[draft.folderId]
            val valid = !effectiveLayoutLocked() && !drawer.profileAccessPending &&
                homeUiState.folderRenameAccess.generation.get() == draft.generation &&
                folder != null && folder.pageId == draft.pageId && folder.cellIndex == draft.cell &&
                folder.title == draft.original &&
                (folder.pageId == null || folder.pageId == state.activePageId)
            if (!valid) dismissHomeRename(force = true)
            else if (renameHost == null) showFolderRename(draft)
        }
        homeUiState.rename?.let { rename ->
            if (rename.drawerTarget != null) {
                if (!drawer.isOpen) {
                    if (!rename.editor.saving && rename.drawerGroups?.saving != true) dismissHomeRename()
                } else if (!folderPickerProfileAvailable(rename.key.userSerial)) {
                    renameHost?.let { host -> renameHost = null; homeContent.removeView(host) }
                } else {
                    if (!drawerEditCurrent(rename)) {
                        rename.editor.saveFailed = true
                        if (controller.workspacePageEpoch != rename.drawerEpoch) rename.drawerConflict = true
                    }
                    if (renameHost == null) showHomeRename(rename)
                }
            } else {
                val present = !layoutLocked && folderPickerProfileAvailable(rename.key.userSerial) &&
                    renamePinPresent(state, rename, checkOriginalValues = !rename.editor.saving)
                when {
                    !present -> dismissHomeRename(force = true)
                    rename.expectedGestures == null -> restorePinGestureSnapshot(rename)
                    renameHost == null -> showHomeRename(rename)
                }
            }
        }
        homeUiState.folderAppSelection?.let { selection ->
            if (editableFolder(selection.target, state) == null) {
                dismissAppPicker()
            } else if (appPickerHost == null) {
                showFolderAppPicker(selection)
            }
        }
        homeUiState.folderEdit?.let { edit ->
            val expected = edit.expected
            val target = folderEditTarget(edit.expected)
            val current = editableFolder(target, state)
            if (current == null || current.copy(firstMemberId = null) != expected.copy(firstMemberId = null)) {
                dismissFolderEdit()
            } else if (edit.expectedGestures == null) {
                restoreFolderGestureSnapshot(edit)
            } else if (folderEditHost == null) {
                showFolderEdit(edit)
            }
        }
    }

    private fun restorePinGestureSnapshot(rename: HomeRename) {
        if (rename.gestureRestorePending) return
        rename.gestureRestorePending = true
        homeUiState.viewModelScope.launch {
            val gestures = controller.unresolvedPinGestures(rename.pinId)
            rename.gestureRestorePending = false
            if (homeUiState.rename !== rename) return@launch
            if (gestures != null && rename.gestureFingerprint != null && gestures.fingerprint == rename.gestureFingerprint) {
                rename.expectedGestures = gestures
                homeUiState.activeHome?.get()?.let { it.renderFolderUi(it.renderedState) }
            } else {
                val home = homeUiState.activeHome?.get()
                if (home != null) home.dismissHomeRename(force = true) else homeUiState.rename = null
            }
        }
    }

    private fun restoreFolderGestureSnapshot(edit: FolderEditState) {
        if (edit.gestureRestorePending) return
        edit.gestureRestorePending = true
        homeUiState.viewModelScope.launch {
            val gestures = controller.unresolvedFolderGestures(edit.expected.id)
            edit.gestureRestorePending = false
            if (homeUiState.folderEdit !== edit) return@launch
            if (gestures != null && edit.gestureFingerprint != null && gestures.fingerprint == edit.gestureFingerprint) {
                edit.expectedGestures = gestures
                homeUiState.activeHome?.get()?.let { it.renderFolderUi(it.renderedState) }
            } else {
                val home = homeUiState.activeHome?.get()
                if (home != null) home.dismissFolderEdit() else homeUiState.folderEdit = null
            }
        }
    }

    private fun folderEditTarget(folder: Folder): ShortcutFocus =
        if (folder.pageId == null) ShortcutFocus.Dock(DockIdentity.Folder(folder.id))
        else ShortcutFocus.WorkspaceFolder(folder.pageId, folder.cellIndex, folder.id)

    private fun promptFolderEdit(folder: Folder, restoreFocus: Boolean) {
        schedulePageMenu {
            val target = folderEditTarget(folder)
            val current = editableFolder(target, renderedState) ?: return@schedulePageMenu
            if (current.copy(firstMemberId = null) != folder.copy(firstMemberId = null) ||
                !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) return@schedulePageMenu
            val gestures = controller.unresolvedFolderGestures(current.id) ?: run { announce(R.string.folder_edit_failed); return@schedulePageMenu }
            if (editableFolder(target, renderedState)?.copy(firstMemberId = null) != current.copy(firstMemberId = null) ||
                !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) return@schedulePageMenu
            dismissHomeRename()
            dismissAppPicker()
            dismissFolderEdit()
            val edit = FolderEditState(current, restoreFocus, homeUiState.folderRenameAccess.generation.get()).apply { captureGestures(gestures) }
            homeUiState.folderEdit = edit
            showFolderEdit(edit)
        }
    }

    private fun showFolderEdit(edit: FolderEditState) {
        pageDecoration.hideNow()
        val host = ComposeView(this)
        folderEditHost = host
        updateLegacyProfileWatch()
        host.setContent {
            VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                val catalogue by controller.drawerApps.collectAsState()
                var pageChoices by remember { mutableStateOf<List<dev.vladon.vesna.launcher.settings.PageTarget>>(emptyList()) }
                val pageState by controller.state.collectAsState()
                LaunchedEffect(pageState.pageIds, pageState.layoutRestoreRevision) { pageChoices = VesnaApplication.graph(this@HomeActivity).workspaceRepository.jumpPageChoices() }
                // Observe profile visibility changes even when the catalogue is unchanged.
                val profileRevision = folderProfileRevision
                val apps = remember(catalogue, profileRevision) {
                    catalogue.filter {
                        it.key.shortcutId == null && it.key.legacyId == null && folderPickerProfileAvailable(it.key.userSerial)
                    }.distinctBy { it.key }
                }
                val members = remember(renderedState.folderContents, profileRevision, edit.expected.id) {
                    renderedState.folderContents[edit.expected.id].orEmpty().filter {
                        folderPickerProfileAvailable(it.app.key.userSerial)
                    }
                }
                var shortcuts by remember(edit, apps) { mutableStateOf<List<LauncherApp>>(emptyList()) }
                var shortcutParents by remember(edit, apps) { mutableStateOf<List<LauncherApp>>(emptyList()) }
                var shortcutLoading by remember { mutableStateOf(false) }
                var shortcutHostUnavailable by remember { mutableStateOf(false) }
                LaunchedEffect(apps, profileRevision, edit.pickerShowShortcuts, edit.up, edit.down, edit.tap) {
                    if (edit.pickerShowShortcuts) {
                        shortcutLoading = true
                        shortcuts = emptyList()
                        shortcutParents = emptyList()
                        shortcutHostUnavailable = !controller.canQueryAppActions()
                        if (!shortcutHostUnavailable) {
                            val actions = controller.folderAppActions()
                            shortcutParents = actions.map { it.first }.distinctBy { it.key.packageName to it.key.userSerial }
                            shortcuts = actions.map { it.second }.distinctBy { it.key }
                        }
                        shortcutLoading = false
                    } else {
                        shortcutHostUnavailable = false
                        shortcutLoading = false
                        val keys = listOf(edit.up, edit.down, edit.tap)
                            .filterIsInstance<FolderAction.App>()
                            .map { it.key }
                            .filter { it.shortcutId != null }
                            .toSet()
                        shortcuts = controller.resolveFolderActions(keys).values.toList()
                    }
                }
                FolderEditDialog(
                    title = edit.title,
                    originalTitle = edit.expected.title,
                    showTitleError = edit.showTitleError,
                    onTitleErrorChange = { edit.showTitleError = it },
                    onTitleChange = { edit.title = it },
                    keyboardRequested = edit.keyboardRequested,
                    onKeyboardRequestedChange = { edit.keyboardRequested = it },
                    swipeToOpen = edit.swipeToOpen,
                    onSwipeToOpenChange = { edit.swipeToOpen = it },
                    up = edit.up, down = edit.down, tap = edit.tap, apps = apps + shortcuts, members = members,
                    upUnavailable = edit.upUnavailable,
                    downUnavailable = edit.downUnavailable,
                    tapUnavailable = edit.tapUnavailable,
                    onClear = { direction -> edit.selectGesture(direction, FolderAction.None) },
                    pageChoices = pageChoices,
                    onPick = { edit.query = ""; edit.pickerShowApps = false; edit.pickerShowShortcuts = false; edit.picker = it },
                    onDismiss = { dismissFolderEdit(restoreFocus = true) },
                    onSave = { commitFolderEdit(edit) },
                )
                val picker = edit.picker
                if (picker != null) {
                    fun select(action: FolderAction) {
                        edit.selectGesture(picker, action)
                        edit.pagePicker = false
                        edit.picker = null
                    }
                    val extras = mutableListOf<Pair<FolderAction, () -> Unit>>()
                    if (picker == 2) extras.add(FolderAction.FirstItem to { select(FolderAction.FirstItem) })
                    for (action in GestureAction.entries) {
                        if (action == GestureAction.NONE) continue
                        val value = FolderAction.Global(action)
                        extras.add(value to { if (action == GestureAction.JUMP_TO_PAGE) edit.pagePicker = true else select(value) })
                    }
                    IconSwipePickerDialog(
                        apps = apps,
                        query = edit.query,
                        onQueryChange = { edit.query = it },
                        onSelect = { select(if (it == null) FolderAction.None else FolderAction.App(it)) },
                        onDismiss = { edit.pagePicker = false; edit.picker = null },
                        titleRes = when (picker) {
                            0 -> R.string.icon_swipe_up
                            1 -> R.string.icon_swipe_down
                            else -> R.string.folder_tap_action
                        },
                        extraChoices = extras,
                        showApps = edit.pickerShowApps,
                        onShowAppsChange = { edit.pickerShowApps = it },
                        shortcuts = shortcuts,
                        shortcutParents = shortcutParents,
                        shortcutsLoading = shortcutLoading,
                        shortcutsUnavailable = shortcutHostUnavailable,
                        workShortcutsRestricted = apps.any { it.key.userSerial != userManager.getSerialNumberForUser(Process.myUserHandle()) },
                        showShortcuts = edit.pickerShowShortcuts,
                        onShowShortcutsChange = { edit.pickerShowShortcuts = it },
                    )
                    if (edit.pagePicker) JumpPageChooser(onDismiss = { edit.pagePicker = false }, onSelect = { select(FolderAction.JumpToPage(it)) })
                }
            }
        }
        homeContent.addView(host, 0, 0)
    }

    private fun dismissFolderEdit(restoreFocus: Boolean = false) {
        val edit = homeUiState.folderEdit
        homeUiState.folderEdit = null
        folderEditHost?.let { homeContent.removeView(it) }
        folderEditHost = null
        updateLegacyProfileWatch()
        if (restoreFocus && edit?.restoreFocus == true) requestHomeShortcutFocus(folderEditTarget(edit.expected))
    }

    private fun commitFolderEdit(edit: FolderEditState) {
        if (homeUiState.folderEdit !== edit) return
        val title = if (edit.title == edit.expected.title) edit.expected.title else edit.title.trim()
        if (edit.title != edit.expected.title && title.isBlank()) {
            edit.showTitleError = true
            return
        }
        val open = edit.swipeToOpen
        val up = edit.up
        val down = edit.down
        val tap = edit.tap
        val expectedGestures = edit.expectedGestures ?: return
        dismissFolderEdit(restoreFocus = true)
        if (title == edit.expected.title && open == edit.expected.swipeToOpen &&
            up == edit.expected.swipeUpAction && down == edit.expected.swipeDownAction && tap == edit.expected.tapAction &&
            !edit.clearUnresolvedUp && !edit.clearUnresolvedDown && !edit.clearUnresolvedTap
        ) return
        lifecycleScope.launch {
            val saved = withContext(NonCancellable) {
                controller.editFolder(edit.expected, title, open, up, down, tap,
                    homeUiState.folderRenameAccess, edit.generation,
                    expectedGestures = expectedGestures,
                    clearUnresolvedUp = edit.clearUnresolvedUp,
                    clearUnresolvedDown = edit.clearUnresolvedDown,
                    clearUnresolvedTap = edit.clearUnresolvedTap)
            }
            if (!saved && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) announce(R.string.folder_edit_failed)
        }
    }

    private fun drawerEditCurrent(rename: HomeRename): Boolean {
        val target = rename.drawerTarget ?: return false
        val access = homeUiState.folderRenameAccess
        return homeUiState.rename === rename && homeUiState.drawerEditOpen && rename.key.shortcutId == null && rename.key.legacyId == null &&
            !controller.workspaceRestoreInProgress && controller.workspacePageEpoch == rename.drawerEpoch &&
            access.allowed.get() && access.generation.get() == rename.lockGeneration &&
            !effectiveLayoutLocked() && drawer.isOpen && folderPickerProfileAvailable(rename.key.userSerial) &&
            drawer.isProfileCurrent(rename.key.userSerial) &&
            controller.drawerApps.value.any { it.key == rename.key } && popupAppActions.isCurrent(target)
    }

    private fun drawerEditMayPersist(rename: HomeRename): Boolean {
        val target = rename.drawerTarget ?: return false
        val access = homeUiState.folderRenameAccess
        if (homeUiState.rename !== rename || !homeUiState.drawerEditOpen || !access.allowed.get() || access.generation.get() != rename.lockGeneration ||
            controller.workspaceRestoreInProgress || controller.workspacePageEpoch != rename.drawerEpoch ||
            rename.key.shortcutId != null || rename.key.legacyId != null ||
            (workspacePreferences.layoutLocked && (!access.sessionUnlocked.get() || access.powerManager?.isInteractive != true)) ||
            controller.drawerApps.value.none { it.key == rename.key }
        ) return false
        val lifecycle = homeUiState.activeHome?.get()?.drawer?.profileLifecycle ?: drawer.profileLifecycle
        val profiles = lifecycle.mask(drawerProfileAccess(applicationContext, setOf(rename.key.userSerial)))
        return rename.key.userSerial in profiles.availableSerials && popupAppActions.isCurrent(target)
    }

    private fun pinIconCurrent(rename: HomeRename): Boolean {
        if (rename.drawerTarget != null) return drawerEditCurrent(rename)
        val access = homeUiState.folderRenameAccess
        if (homeUiState.rename !== rename || effectiveLayoutLocked() || !access.allowed.get() ||
            access.generation.get() != rename.lockGeneration || !folderPickerProfileAvailable(rename.key.userSerial)
        ) return false
        return renamePinPresent(controller.state.value, rename) && renamePinPresent(renderedState, rename)
    }

    private fun onPinIconGalleryResult(uri: Uri?) {
        if (uri?.authority?.contains('@') == true) {
            Toast.makeText(this, R.string.pin_icon_profile_restricted, Toast.LENGTH_SHORT).show()
            onPinIconGalleryResult(null)
            return
        }
        val rename = homeUiState.rename
        if (rename == null) {
            restoredHomeRename?.let {
                it.putString("stage", if (uri == null) "theme" else "loading")
                it.putString("imageUri", uri?.toString())
            }
            return
        }
        if (drawer.profileAccessPending) {
            rename.imageUri = uri?.toString()
            rename.iconStage = if (uri == null) "theme" else "loading"
            return
        }
        if (!pinIconCurrent(rename)) {
            if (rename.drawerTarget != null) {
                rename.imageUri = uri?.toString()
                rename.iconStage = if (uri == null) "theme" else "loading"
            } else {
                dismissHomeRename()
            }
            return
        }
        if (uri == null) {
            deletePinIconStage(this, rename.stageId)
            rename.imageUri = null
            rename.iconStage = "theme"
        } else {
            rename.imageUri = uri.toString()
            rename.iconStage = "loading"
            loadPinIconImage(rename)
        }
    }

    private fun loadPinIconImage(rename: HomeRename) {
        if (homeUiState.pinIconLoadJob?.isActive == true) return
        rename.iconStage = "loading"
        val context = applicationContext
        val stageId = rename.stageId
        val imageUri = rename.imageUri
        homeUiState.pinIconLoadJob = homeUiState.viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val operationContext = currentCoroutineContext()
                if (imageUri != null) {
                    stagePinIcon(context, stageId, Uri.parse(imageUri)) { operationContext.ensureActive() }
                }
                if (pinIconStageFile(context, stageId).exists()) decodeStagedPinIcon(context, stageId) else null
            }
            if (homeUiState.rename !== rename || rename.stageId != stageId) {
                bitmap?.recycle()
                deletePinIconStage(context, stageId)
                return@launch
            }
            rename.imageUri = null
            rename.cropBitmap = bitmap
            if (bitmap != null) {
                rename.iconStage = "crop"
            } else {
                deletePinIconStage(context, stageId)
                rename.iconStage = "theme"
                Toast.makeText(context, R.string.pin_icon_gallery_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun launchPinIconGallery(rename: HomeRename) {
        if (!pinIconCurrent(rename)) return
        homeUiState.pinIconLoadJob?.cancel()
        homeUiState.pinIconLoadJob = null
        deletePinIconStage(this, rename.stageId)
        rename.stageId = java.util.UUID.randomUUID().toString()
        rename.imageUri = null
        rename.cropBitmap = null
        rename.iconStage = "document"
        try {
            pinIconGalleryRequest.launch(arrayOf("image/*"))
        } catch (_: ActivityNotFoundException) {
            rename.iconStage = "theme"
            Toast.makeText(this, R.string.pin_icon_gallery_missing, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            rename.iconStage = "theme"
            Toast.makeText(this, R.string.pin_icon_gallery_missing, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openPinIconMarket() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=icon%20pack")))
            return
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=icon%20pack&c=apps")))
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        } catch (_: SecurityException) {
        }
        Toast.makeText(this, R.string.pin_icon_market_missing, Toast.LENGTH_SHORT).show()
    }

    private fun selectPinIcon(rename: HomeRename, encoded: String, drawable: Drawable) {
        if (!pinIconCurrent(rename) || parsePinIconOverride(encoded) == null) return
        val badged = try {
            val handle = userManager.getUserForSerialNumber(rename.key.userSerial) ?: return
            packageManager.getUserBadgedIcon(drawable, handle)
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.pin_icon_unavailable, Toast.LENGTH_SHORT).show()
            return
        } catch (_: IllegalStateException) {
            Toast.makeText(this, R.string.pin_icon_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        if (!pinIconCurrent(rename)) return
        rename.iconOverride = encoded
        rename.previewIcon = badged
        rename.iconStage = null
        rename.cropBitmap = null
        rename.imageUri = null
        deletePinIconStage(this, rename.stageId)
    }

    private fun resetPinIcon(rename: HomeRename) {
        if (!pinIconCurrent(rename)) return
        rename.iconOverride = null
        rename.previewIcon = controller.drawerApps.value.firstOrNull { it.key == rename.key }?.icon
        rename.iconStage = null
        rename.cropBitmap = null
        rename.imageUri = null
        deletePinIconStage(this, rename.stageId)
    }

    private fun savePinIconCrop(rename: HomeRename) {
        if (homeUiState.pinIconLoadJob?.isActive == true) return
        val source = rename.cropBitmap ?: return
        val zoom = rename.cropZoom
        val x = rename.cropX
        val y = rename.cropY
        homeUiState.pinIconLoadJob = lifecycleScope.launch {
            val (encoded, bitmap) = withContext(Dispatchers.Default) {
                val encoded = croppedPinIcon(source, zoom, x, y)
                val image = encoded?.let { parsePinIconOverride(it) as? PinIconOverride.Image }
                val bitmap = try {
                    image?.let {
                        val bytes = Base64.getDecoder().decode(it.base64)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                } catch (_: IllegalArgumentException) {
                    null
                }
                encoded to bitmap
            }
            if (homeUiState.rename !== rename || rename.iconStage != "crop" || rename.cropBitmap !== source || !pinIconCurrent(rename)) {
                bitmap?.recycle()
                return@launch
            }
            if (encoded == null || bitmap == null) {
                Toast.makeText(this@HomeActivity, R.string.pin_icon_gallery_unavailable, Toast.LENGTH_SHORT).show()
                return@launch
            }
            selectPinIcon(rename, encoded, BitmapDrawable(resources, bitmap))
        }
    }

    private fun finishFolderRename(rename: FolderRenameDraft) {
        if (homeUiState.folderRename !== rename) return
        dismissHomeRename()
        if (rename.restoreFocus && !rename.wasOpen) {
            renderedState.folders[rename.folderId]?.let { folder ->
                requestHomeShortcutFocus(folderEditTarget(folder))
            }
        }
    }

    private fun showFolderRename(rename: FolderRenameDraft) {
        pageDecoration.hideNow()
        val host = ComposeView(this)
        renameHost = host
        host.setContent {
            VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                VesnaRenameDialog(
                    editor = rename.editor,
                    title = stringResource(R.string.folder_rename),
                    fieldLabel = stringResource(R.string.folder_name),
                    errorMessage = stringResource(R.string.name_required),
                    onDismiss = { finishFolderRename(rename) },
                    onSave = { title ->
                        val folder = renderedState.folders[rename.folderId]
                        val access = homeUiState.folderRenameAccess
                        if (homeUiState.folderRename === rename && !effectiveLayoutLocked() &&
                            !drawer.profileAccessPending && access.generation.get() == rename.generation &&
                            folder != null && folder.pageId == rename.pageId && folder.cellIndex == rename.cell &&
                            folder.title == rename.original && (folder.pageId == null || folder.pageId == renderedState.activePageId)
                        ) {
                            if (title != folder.title) controller.renameFolder(folder.id, title, access)
                        }
                        finishFolderRename(rename)
                    },
                )
            }
        }
        homeContent.addView(host, 0, 0)
    }

    private fun showHomeRename(rename: HomeRename) {
        if (rename.drawerTarget != null && rename.drawerGroups == null) {
            rename.drawerGroups = drawerGroupDraft(this, drawer.groupsStore.state.value, rename.key)
        }
        pageDecoration.hideNow()
        val host = ComposeView(this)
        renameHost = host
        updateLegacyProfileWatch()
        host.setContent {
            VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                val apps by controller.drawerApps.collectAsState()
                val profileRevision = folderProfileRevision
                val availableApps = remember(apps, profileRevision) { apps.filter { folderPickerProfileAvailable(it.key.userSerial) } }
                val supportsSwipe = rename.key.shortcutId == null && rename.key.legacyId == null
                val groups by drawer.groupsStore.state.collectAsState()
                val draft = rename.drawerGroups
                if (supportsSwipe) {
                    AppShortcutEditDialog(
                        app = rename.preview.copy(icon = rename.previewIcon),
                        editor = rename.editor,
                        systemBars = homeSystemBars,
                        coveredWindow = { if (rename.folderId != null) folderDialog?.memberWindow ?: window else window },
                        apps = availableApps,
                        up = rename.swipeTarget,
                        down = rename.swipeDownTarget,
                        upUnavailable = rename.upUnavailable,
                        downUnavailable = rename.downUnavailable,
                        onClearUp = { rename.selectSwipe(false, null) },
                        onClearDown = { rename.selectSwipe(true, null) },
                        onPickIcon = { if (rename.drawerGroups?.saving != true) rename.iconStage = "theme" },
                        onPickUp = { rename.pickerShowApps = false; rename.pickerDown = false },
                        onPickDown = { rename.pickerShowApps = false; rename.pickerDown = true },
                        onDismiss = { if (!rename.editor.saving && rename.drawerGroups?.saving != true) { dismissHomeRename(); focusRenamedPin(rename) } },
                        onSave = { title -> if (rename.drawerTarget != null) commitDrawerRename(rename, title) else commitPinRename(rename, title) },
                        onReset = { if (rename.drawerTarget != null) commitDrawerRename(rename, null) else commitPinRename(rename, null) },
                        showSwipe = rename.drawerTarget == null,
                        saveErrorRes = if (rename.drawerTarget != null && rename.drawerConflict) R.string.drawer_edit_conflict else R.string.rename_save_retry,
                        groupEditor = draft?.let {
                            DrawerAppGroupEditor(
                                draft, groups, drawer.tabBarPlacement != DrawerTabBarPlacement.NONE,
                                rename.key.userSerial != drawer.workProfileUserSerial || (drawer.tabBarPlacement != DrawerTabBarPlacement.NONE && !drawer.workAppsInOwnTab),
                                onApply = { applyDrawerGroups(rename, draft) },
                                onReload = {
                                    if (!draft.saving && !rename.editor.saving && drawerEditCurrent(rename)) {
                                        rename.drawerGroups = drawerGroupDraft(this@HomeActivity, drawer.groupsStore.state.value, rename.key)
                                    }
                                },
                            )
                        },
                    )
                } else {
                    VesnaRenameDialog(
                        editor = rename.editor,
                        title = stringResource(R.string.menu_edit_name),
                        fieldLabel = stringResource(R.string.pin_name),
                        errorMessage = stringResource(R.string.name_required),
                        onDismiss = { if (!rename.editor.saving) { dismissHomeRename(); focusRenamedPin(rename) } },
                        onSave = { title -> commitPinRename(rename, title) },
                        onReset = { commitPinRename(rename, null) },
                    )
                }
                val pickerDown = rename.pickerDown
                if (supportsSwipe && pickerDown != null) {
                    IconSwipePickerDialog(
                        availableApps, rename.pickerQuery,
                        { rename.pickerQuery = it },
                        {
                            rename.selectSwipe(pickerDown, it)
                            rename.pickerDown = null
                        },
                        { rename.pickerDown = null },
                        titleRes = if (pickerDown) R.string.icon_swipe_down else R.string.icon_swipe_up,
                        showApps = rename.pickerShowApps,
                        onShowAppsChange = { rename.pickerShowApps = it },
                    )
                }
                if (supportsSwipe) HomePinIconDialogs(rename, availableApps)
            }
        }
        // Compose supplies a separate dialog window; Home needs only a composition host.
        homeContent.addView(host, 0, 0)
    }

    @Composable
    private fun HomePinIconDialogs(rename: HomeRename, apps: List<LauncherApp>) {
        LaunchedEffect(rename.iconStage, rename.cropBitmap) {
            if ((rename.iconStage == "loading" || rename.iconStage == "crop") && rename.cropBitmap == null) {
                loadPinIconImage(rename)
            }
        }
        when (rename.iconStage) {
            "theme" -> PinIconThemeDialog(
                preview = rename.previewIcon,
                onBuiltIn = { rename.iconStage = "builtin" },
                onPack = { rename.iconPack = it; rename.iconStage = "pack" },
                onGallery = { rename.iconStage = "photo-disclosure" },
                onMore = { openPinIconMarket() },
                onDefault = { resetPinIcon(rename) },
                onDismiss = { rename.iconStage = null },
            )
            "photo-disclosure" -> AlertDialog(
                onDismissRequest = { rename.iconStage = "theme" },
                title = { Text(stringResource(R.string.pin_icon_photo_backup_title)) },
                text = { Text(stringResource(R.string.pin_icon_photo_backup_detail)) },
                confirmButton = {
                    TextButton(onClick = { launchPinIconGallery(rename) }) {
                        Text(stringResource(R.string.pin_icon_photo_backup_continue))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { rename.iconStage = "theme" }) {
                        Text(stringResource(R.string.pin_icon_photo_backup_cancel))
                    }
                },
            )
            "builtin", "pack" -> PinIconGridDialog(
                pack = if (rename.iconStage == "builtin") null else rename.iconPack,
                apps = apps,
                onSelect = { encoded, drawable -> selectPinIcon(rename, encoded, drawable) },
                onDismiss = { rename.iconStage = "theme" },
            )
            "loading", "crop" -> PinIconCropDialog(
                bitmap = rename.cropBitmap,
                zoom = rename.cropZoom,
                x = rename.cropX,
                y = rename.cropY,
                onZoom = { rename.cropZoom = it },
                onX = { rename.cropX = it },
                onY = { rename.cropY = it },
                onSave = { savePinIconCrop(rename) },
                onCancel = {
                    homeUiState.pinIconLoadJob?.cancel()
                    homeUiState.pinIconLoadJob = null
                    val oldStageId = rename.stageId
                    rename.stageId = java.util.UUID.randomUUID().toString()
                    deletePinIconStage(this, oldStageId)
                    rename.imageUri = null
                    rename.cropBitmap = null
                    rename.iconStage = "theme"
                },
            )
            else -> Unit
        }
    }

    private fun dismissHomeRename(force: Boolean = false) {
        if (!force && (homeUiState.rename?.editor?.saving == true || homeUiState.rename?.drawerGroups?.saving == true)) return
        homeUiState.pinIconLoadJob?.cancel()
        homeUiState.pinIconLoadJob = null
        val old = homeUiState.rename
        if (old?.drawerTarget != null) homeUiState.drawerEditOpen = false
        homeUiState.rename = null
        homeUiState.folderRename = null
        if (old != null) deletePinIconStage(this, old.stageId)
        restoredHomeRename = null
        val host = renameHost ?: return
        renameHost = null
        updateLegacyProfileWatch()
        homeContent.removeView(host)
    }

    private fun editableFolder(target: ShortcutFocus, state: LauncherUiState): Folder? {
        if (layoutLocked) return null
        return when (target) {
            is ShortcutFocus.WorkspaceFolder -> if (state.activePageId == target.pageId) {
                (state.workspaceCells[target.cell] as? CellContent.FolderCell)?.folder?.takeIf { it.id == target.id }
            } else null
            is ShortcutFocus.Dock -> (target.identity as? DockIdentity.Folder)?.let { id ->
                state.dock.entries.filterIsInstance<DockEntry.Folder>().firstOrNull { it.folder.id == id.id }?.folder
            }
            is ShortcutFocus.WorkspaceApp -> null
        }
    }

    private fun folderPickerProfileAvailable(serial: Long): Boolean = !drawer.profileAccessPending && serial in drawer.eligibleProfileSerials

    private fun promptFolderAppPicker(folder: Folder, restoreKeyboardFocus: Boolean) {
        val target = if (folder.pageId == null) {
            ShortcutFocus.Dock(DockIdentity.Folder(folder.id))
        } else {
            ShortcutFocus.WorkspaceFolder(folder.pageId, folder.cellIndex, folder.id)
        }
        if (editableFolder(target, renderedState) == null) return
        appPickerPending?.cancel()
        val access = homeUiState.folderRenameAccess
        val generation = access.generation.get()
        appPickerPending = lifecycleScope.launch {
            val snapshot = controller.folderSelectionSnapshot(folder, access, generation)
            appPickerPending = null
            if (snapshot == null || editableFolder(target, renderedState) == null ||
                !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) return@launch
            val selection = FolderAppSelection(target, snapshot, restoreKeyboardFocus, generation)
            homeUiState.folderAppSelection = selection
            showFolderAppPicker(selection)
        }
    }

    private fun beginCatalogShortcut(kind: LocalShortcut, view: View?, pageId: Long, epoch: Long) {
        if (catalogShortcutDragging || dragSource != null || edgePageDrag != null || appPickerHost != null) return
        val access = homeUiState.folderRenameAccess
        val generation = access.generation.get()
        val grid = renderedState.grid
        val pageRevision = folderPickerPageRevision
        fun current(): Boolean = homeResumed && pageGestureIsCurrent(epoch) &&
            access.permits(generation, workspacePreferences.layoutLocked) && pageRevision == folderPickerPageRevision &&
            renderedState.activePageId == pageId && renderedState.grid == grid && !renderedState.isDragPagePreview &&
            !drawer.isOpen && !drawer.profileAccessPending
        fun free(cell: Int) = workspace.contentAt(cell) == null && !workspace.isCellReserved(cell)
        fun open(anchor: Int) {
            appPickerPending = lifecycleScope.launch {
                val repository = VesnaApplication.graph(this@HomeActivity).workspaceRepository
                val token = repository.catalogPlacementToken(pageId, anchor, access, generation)
                appPickerPending = null
                if (!current()) return@launch
                if (token == null || token.grid != grid || !free(anchor)) {
                    showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
                    return@launch
                }
                showCatalogShortcutPicker(kind, epoch, generation, anchor, token)
            }
        }
        if (!current()) return
        if (view == null) {
            val empty = (0 until grid.capacity).firstOrNull(::free)
            if (empty == null) {
                showMessage(LauncherMessage.WORKSPACE_FULL)
                return
            }
            homeEditOverview?.dismiss()
            open(empty)
            return
        }
        fun target(event: DragEvent): Int? {
            if (!current() || withinDockDropBounds(event.x, event.y) && dock.isVisible) return null
            val bounds = boundsInRoot(workspace)
            return workspace.cellAtLocal(event.x - bounds.left, event.y - bounds.top)?.takeIf(::free)
        }
        catalogShortcutDragging = true
        val started = startHomeShortcutDrag(
            view, { catalogShortcutDragging }, { workspace.showDropHighlight(target(it)) },
        ) { event, nonce ->
            val anchor = if (event.matchesShortcut(nonce)) target(event) else null
            onRootDragCancelled()
            if (anchor != null) open(anchor)
            anchor != null
        }
        if (started) {
            // Detaching the source window inside Compose's long-press callback cancels its own gesture.
            homeEditOverview?.let { overview -> workspace.post { overview.dismiss() } }
        } else {
            showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
        }
    }

    private fun showCatalogShortcutPicker(
        kind: LocalShortcut,
        epoch: Long,
        generation: Long,
        anchor: Int,
        token: SubgridLayoutToken,
    ) {
        val graph = VesnaApplication.graph(this)
        val host = newAppPickerHost()
        host.setContent {
            val revision = graph.packageChangeMonitor.revision.collectAsState().value
            fun commit(keys: List<AppKey>, asFolder: Boolean, jumpTarget: PageTarget? = null) {
                if (appPickerHost !== host) return
                dismissAppPicker()
                if (!homeResumed || !pageGestureIsCurrent(epoch) || renderedState.activePageId != token.pageId ||
                    keys.any { !folderPickerProfileAvailable(it.userSerial) }
                ) return
                lifecycleScope.launch {
                    val placed = controller.commitWorkspaceGesture(epoch) {
                        controller.placeCatalogSelection(
                            keys, asFolder, anchor, token, homeUiState.folderRenameAccess, generation,
                            available = { key ->
                                (kind == LocalShortcut.ACTION || graph.packageChangeMonitor.revision.value == revision) && when (kind) {
                                    LocalShortcut.APPS -> controller.gestureAppAvailable(key)
                                    LocalShortcut.ACTIVITY -> canPinActivity(key)
                                    LocalShortcut.ACTION -> graph.discovery.isActivityAvailable(key)
                                }
                            },
                            jumpTarget = jumpTarget,
                        )
                    }
                    if (!placed && homeResumed) showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
                }
            }
            VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                val apps = if (kind == LocalShortcut.APPS) {
                    val catalogue by controller.drawerApps.collectAsState()
                    val profiles = folderProfileRevision
                    remember(catalogue, profiles) {
                        catalogue.filter {
                            it.key.shortcutId == null && it.key.legacyId == null && it.key !in hiddenDrawerApps &&
                                folderPickerProfileAvailable(it.key.userSerial)
                        }
                    }
                } else emptyList()
                LauncherShortcutPicker(
                    kind, apps, revision,
                    onAction = { action, target ->
                        val pin = launcherActionPin(action, target)
                        if (pin != null) {
                            commit(listOf(pin.key), false, target)
                        } else if (appPickerHost === host) {
                            dismissAppPicker()
                            showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
                        }
                    },
                    onActivity = { commit(listOf(it), false) },
                    onApps = { keys, folder -> commit(keys, folder) },
                    onDismiss = { if (appPickerHost === host) dismissAppPicker() },
                )
            }
        }
        homeContent.addView(host, 0, 0)
    }

    private fun canPinActivity(key: AppKey): Boolean {
        val user = Process.myUserHandle()
        return try {
            shortcutConfigProfileAccessible(this, user) && userManager.getSerialNumberForUser(user) == key.userSerial &&
                canPinScreen(packageManager.getActivityInfo(ComponentName(key.packageName, key.className), 0))
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun newAppPickerHost(): ComposeView {
        pageDecoration.hideNow()
        val host = ComposeView(this)
        appPickerHost = host
        updateLegacyProfileWatch()
        return host
    }

    private fun showFolderAppPicker(selection: FolderAppSelection) {
        val host = newAppPickerHost()
        host.setContent {
            VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                val catalogue by controller.drawerApps.collectAsState()
                val apps = remember(catalogue) {
                    catalogue.filter { it.key.shortcutId == null && it.key.legacyId == null }
                }
                FolderEditAppsDialog(
                    apps = apps,
                    initial = selection.initial,
                    selected = selection.selected.value,
                    profileAvailable = ::folderPickerProfileAvailable,
                    onToggle = { key ->
                        val selected = selection.selected.value
                        selection.selected.value = if (key in selected) selected - key else selected + key
                    },
                    onDismiss = { dismissAppPicker(restoreFocus = true) },
                    onSave = save@{
                        if (homeUiState.folderAppSelection !== selection) return@save
                        val folder = editableFolder(selection.target, renderedState)
                        val selected = selection.selected.value
                        val removed = selection.initial - selected
                        val addedKeys = selected - selection.initial
                        val ordered = apps.mapNotNull { it.key.takeIf(addedKeys::contains) }
                        val added = ordered + (addedKeys - ordered.toSet())
                        dismissAppPicker(restoreFocus = true)
                        if (folder == null) {
                            showSnackbar(R.string.folder_add_apps_unavailable, null)
                        } else if (removed.isNotEmpty() || added.isNotEmpty()) {
                            controller.saveFolderSelection(
                                selection.snapshot, removed, added, homeUiState.folderRenameAccess, selection.lockGeneration,
                            )
                        }
                    },
                )
            }
        }
        homeContent.addView(host, 0, 0)
    }

    private fun dismissAppPicker(restoreFocus: Boolean = false) {
        appPickerPending?.cancel()
        appPickerPending = null
        val selection = homeUiState.folderAppSelection
        homeUiState.folderAppSelection = null
        val host = appPickerHost ?: return
        appPickerHost = null
        updateLegacyProfileWatch()
        homeContent.removeView(host)
        if (restoreFocus && selection?.restoreKeyboardFocus == true) requestHomeShortcutFocus(selection.target)
    }

    private suspend fun pinEditPreview(saved: WorkspaceItem, visible: LauncherApp): LauncherApp {
        val canonical = controller.drawerApps.value.firstOrNull { it.key == saved.key }
            ?: visible.copy(label = visible.publisherLabel, canonicalLabel = null,
                icon = if (visible.pinIconOverride == null) visible.icon else null, pinIconOverride = null)
        val encoded = saved.iconOverride
        val icon = when {
            encoded == visible.pinIconOverride -> visible.icon
            encoded == null -> canonical.icon
            else -> withContext(Dispatchers.IO) {
                PinIconArtwork(applicationContext).resolve(encoded, saved.userSerial)
            } ?: canonical.icon
        }
        return canonical.withVisibleLabel(saved.customLabel).copy(icon = icon, pinIconOverride = encoded)
    }

    private fun folderMemberPresent(state: LauncherUiState, folderId: Long, pinId: Long, key: AppKey): Boolean {
        val folder = state.folders[folderId] ?: return false
        val placed = if (folder.pageId != null) {
            state.activePageId == folder.pageId && (state.workspaceCells[folder.cellIndex] as? CellContent.FolderCell)?.folder?.id == folderId
        } else {
            dockPreferences.visible && DockPages.pageOf(folder.cellIndex) == dock.currentPage && (state.dock.entryAt(folder.cellIndex) as? DockEntry.Folder)?.folder?.id == folderId
        }
        return placed && state.folderContents[folderId].orEmpty().any { it.id == pinId && it.app.key == key }
    }

    private fun renamePinPresent(state: LauncherUiState, rename: HomeRename, checkOriginalValues: Boolean = true): Boolean {
        if (rename.folderId != null) {
            if (!folderMemberPresent(state, rename.folderId, rename.pinId, rename.key)) return false
            val pin = state.folderContents[rename.folderId].orEmpty().firstOrNull {
                it.id == rename.pinId && it.app.key == rename.key
            } ?: return false
            return !checkOriginalValues || (pin.swipeTarget == rename.originalTarget && pin.swipeDownTarget == rename.originalDownTarget &&
                pin.app.pinIconOverride == rename.originalIcon)
        }
        if (rename.pageId != null) {
            if (state.activePageId != rename.pageId) return false
            val pin = state.workspaceCells[rename.cell] as? CellContent.App ?: return false
            return pin.pinId == rename.pinId && pin.app.key == rename.key &&
                (!checkOriginalValues || (pin.swipeTarget == rename.originalTarget && pin.swipeDownTarget == rename.originalDownTarget &&
                pin.app.pinIconOverride == rename.originalIcon))
        }
        if (!dock.isShown || DockPages.pageOf(rename.cell) != dock.currentPage) return false
        val pin = (state.dock.entryAt(rename.cell) as? DockEntry.App)?.pin ?: return false
        return pin.id == rename.pinId && pin.app.key == rename.key &&
            (!checkOriginalValues || (pin.swipeTarget == rename.originalTarget && pin.swipeDownTarget == rename.originalDownTarget &&
            pin.app.pinIconOverride == rename.originalIcon))
    }

    private fun promptFolderMemberRename(folderId: Long, pin: FolderPin) {
        val access = homeUiState.folderRenameAccess
        val generation = access.generation.get()
        fun permitted(): Boolean = !effectiveLayoutLocked() && access.allowed.get() && access.generation.get() == generation &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && folderDialog != null && homeUiState.openFolderId == folderId &&
            drawer.isProfileCurrent(pin.app.key.userSerial) &&
            folderMemberPresent(renderedState, folderId, pin.id, pin.app.key) &&
            folderMemberPresent(controller.state.value, folderId, pin.id, pin.app.key)
        if (!permitted()) return
        schedulePageMenu {
            if (!permitted()) return@schedulePageMenu
            val saved = controller.pinForEdit(pin.id, 0, null, pin.app.key, folderId) ?: return@schedulePageMenu
            val gestures = controller.unresolvedPinGestures(pin.id) ?: run { announce(R.string.toast_shortcut_unavailable); return@schedulePageMenu }
            val visible = renderedState.folderContents[folderId].orEmpty().firstOrNull { it.id == pin.id && it.app.key == pin.app.key } ?: return@schedulePageMenu
            if (saved.swipeTarget != visible.swipeTarget || saved.swipeDownTarget != visible.swipeDownTarget || saved.iconOverride != visible.app.pinIconOverride) return@schedulePageMenu
            val preview = pinEditPreview(saved, visible.app)
            if (!permitted()) return@schedulePageMenu
            dismissHomeRename()
            val rename = HomeRename(pin.id, saved.cellIndex, null, pin.app.key, preview, preview.label,
                RenameEditorState(preview.label, selectAll = pin.app.key.shortcutId != null || pin.app.key.legacyId != null),
                saved.swipeTarget, saved.swipeDownTarget, generation, folderId = folderId).apply { captureGestures(gestures) }
            homeUiState.rename = rename
            showHomeRename(rename)
        }
    }

    private fun promptDrawerAppEdit(app: LauncherApp, actionEpoch: Long) {
        if (app.key.shortcutId != null || app.key.legacyId != null || effectiveLayoutLocked()) return
        schedulePageMenu {
            val restoreEpoch = controller.workspacePageEpoch
            if (!pageGestureIsCurrent(restoreEpoch)) return@schedulePageMenu
            if (!drawer.isDrawerActionCurrent(app, actionEpoch) || effectiveLayoutLocked()) return@schedulePageMenu
            val dao = VesnaApplication.graph(this@HomeActivity).database.drawerAppOverrideDao()
            val loaded = withContext(Dispatchers.IO) {
                val target = popupAppActions.target(app.key) ?: return@withContext null
                val row = dao.get(app.key.packageName, app.key.className, app.key.userSerial)
                val icon = row?.iconOverride?.let { PinIconArtwork(applicationContext).resolve(it, app.key.userSerial) }
                Triple(target, row, icon)
            } ?: return@schedulePageMenu
            if (!pageGestureIsCurrent(restoreEpoch) || !drawer.isDrawerActionCurrent(app, actionEpoch) || effectiveLayoutLocked() ||
                !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !popupAppActions.isCurrent(loaded.first)) return@schedulePageMenu
            val latest = withContext(Dispatchers.IO) { dao.get(app.key.packageName, app.key.className, app.key.userSerial) }
            val canonical = drawerCatalogue.firstOrNull { it.key == app.key } ?: return@schedulePageMenu
            if (!pageGestureIsCurrent(restoreEpoch) || latest != loaded.second || !drawer.isDrawerActionCurrent(app, actionEpoch) ||
                effectiveLayoutLocked() || !popupAppActions.isCurrent(loaded.first)) return@schedulePageMenu
            val label = latest?.customLabel ?: canonical.publisherLabel
            val preview = canonical.withDrawerLabel(this@HomeActivity, latest?.customLabel).copy(icon = loaded.third ?: canonical.icon)
            dismissHomeRename()
            val rename = HomeRename(
                pinId = -1, cell = -1, pageId = null, key = canonical.key, preview = preview,
                savedLabel = label, editor = RenameEditorState(label, selectAll = false),
                originalTarget = null, originalDownTarget = null,
                lockGeneration = homeUiState.folderRenameAccess.generation.get(),
                originalIcon = latest?.iconOverride, drawerTarget = loaded.first, drawerOriginal = latest,
                drawerEpoch = restoreEpoch,
            )
            homeUiState.drawerEditOpen = true
            homeUiState.rename = rename
            showHomeRename(rename)
        }
    }

    /**
     * Opens the label editor of a Home pin (an ordinary app pin or a saved
     * action pin). The stable pin ID is resolved first; the captured page and
     * cell are re-checked by [LauncherController.editWorkspacePin] at save
     * time, so a pin that moved or vanished cannot be renamed wrongly.
     */
    private fun promptPinRename(app: LauncherApp, cell: Int, pageId: Long, expectedPinId: Long) {
        if (layoutLocked) return
        schedulePageMenu {
            if (layoutLocked || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                !folderPickerProfileAvailable(app.key.userSerial) || renderedState.activePageId != pageId
            ) return@schedulePageMenu
            val saved = controller.pinForEdit(expectedPinId, cell, pageId, app.key) ?: return@schedulePageMenu
            val gestures = controller.unresolvedPinGestures(expectedPinId) ?: run { announce(R.string.toast_shortcut_unavailable); return@schedulePageMenu }
            val content = renderedState.workspaceCells[cell] as? CellContent.App ?: return@schedulePageMenu
            if (content.pinId != expectedPinId || content.app.key != app.key) return@schedulePageMenu
            val preview = pinEditPreview(saved, content.app)
            fun present(state: LauncherUiState): Boolean =
                (state.workspaceCells[cell] as? CellContent.App)?.let { placement ->
                    placement.pinId == expectedPinId && placement.app.key == app.key
                } == true
            if (layoutLocked || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                !folderPickerProfileAvailable(app.key.userSerial) || renderedState.activePageId != pageId ||
                controller.state.value.activePageId != pageId ||
                !present(renderedState) || !present(controller.state.value)
            ) return@schedulePageMenu
            dismissHomeRename()
            val rename = HomeRename(
                expectedPinId, cell, pageId, app.key, preview, preview.label,
                RenameEditorState(preview.label, selectAll = app.key.shortcutId != null || app.key.legacyId != null),
                saved.swipeTarget, saved.swipeDownTarget, homeUiState.folderRenameAccess.generation.get(),
            ).apply { captureGestures(gestures) }
            homeUiState.rename = rename
            showHomeRename(rename)
        }
    }

    private fun promptDockPinRename(app: LauncherApp, slot: Int, pinId: Long) {
        if (layoutLocked) return
        schedulePageMenu {
            if (layoutLocked || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                !dock.isShown || DockPages.pageOf(slot) != dock.currentPage ||
                !folderPickerProfileAvailable(app.key.userSerial)) return@schedulePageMenu
            val pin = (renderedState.dock.entryAt(slot) as? DockEntry.App)?.pin ?: return@schedulePageMenu
            if (pin.id != pinId || pin.app.key != app.key ||
                (controller.state.value.dock.entryAt(slot) as? DockEntry.App)?.pin != pin) return@schedulePageMenu
            val saved = controller.pinForEdit(pinId, slot, null, app.key) ?: return@schedulePageMenu
            val gestures = controller.unresolvedPinGestures(pinId) ?: run { announce(R.string.toast_shortcut_unavailable); return@schedulePageMenu }
            val preview = pinEditPreview(saved, pin.app)
            fun present(state: LauncherUiState): Boolean =
                (state.dock.entryAt(slot) as? DockEntry.App)?.pin?.let { placement ->
                    placement.id == pinId && placement.app.key == app.key
                } == true
            if (layoutLocked || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                !dock.isShown || DockPages.pageOf(slot) != dock.currentPage ||
                !folderPickerProfileAvailable(app.key.userSerial) ||
                !present(renderedState) || !present(controller.state.value)
            ) return@schedulePageMenu
            dismissHomeRename()
            val rename = HomeRename(pinId, slot, null, app.key, preview, preview.label,
                RenameEditorState(preview.label, selectAll = app.key.shortcutId != null || app.key.legacyId != null),
                saved.swipeTarget, saved.swipeDownTarget,
                homeUiState.folderRenameAccess.generation.get()).apply { captureGestures(gestures) }
            homeUiState.rename = rename
            showHomeRename(rename)
        }
    }

    private fun commitDrawerRename(rename: HomeRename, label: String?) {
        val state = homeUiState
        if (state.rename !== rename || rename.editor.saving || rename.drawerGroups?.saving == true) return
        if (!drawerEditCurrent(rename)) {
            rename.editor.saveFailed = true
            rename.drawerConflict = controller.workspacePageEpoch != rename.drawerEpoch
            return
        }
        val canonical = controller.drawerApps.value.firstOrNull { it.key == rename.key } ?: return
        val customLabel = when {
            label == null -> null
            label == rename.savedLabel -> rename.drawerOriginal?.customLabel
            label == canonical.publisherLabel -> null
            else -> label
        }
        val icon = rename.iconOverride
        if ((customLabel != null && customLabel.length > DRAWER_LABEL_MAX_CHARS) ||
            (icon != null && icon != rename.originalIcon && parsePinIconOverride(icon) == null)) {
            rename.editor.saveFailed = true
            return
        }
        rename.editor.saving = true
        rename.editor.saveFailed = false
        rename.drawerConflict = false
        val db = VesnaApplication.graph(this).database
        state.viewModelScope.launch {
            var conflict = false
            val saved = try {
                withContext(Dispatchers.IO + NonCancellable) {
                    db.withTransaction {
                        val dao = db.drawerAppOverrideDao()
                        val key = rename.key
                        if (!drawerEditMayPersist(rename)) return@withTransaction false
                        if (dao.get(key.packageName, key.className, key.userSerial) != rename.drawerOriginal) {
                            conflict = true
                            return@withTransaction false
                        }
                        if (customLabel == rename.drawerOriginal?.customLabel && icon == rename.originalIcon) {
                            return@withTransaction drawerEditMayPersist(rename)
                        }
                        if (icon != null && icon != rename.originalIcon) {
                            val size = dao.getForUser(key.userSerial).asSequence()
                                .filterNot { it.packageName == key.packageName && it.className == key.className && it.userSerial == key.userSerial }
                                .sumOf { (it.iconOverride?.length ?: 0).toLong() } + icon.length
                            if (size > PIN_ICON_MAX_TOTAL_CHARS) return@withTransaction false
                        }
                        if (customLabel == null && icon == null) dao.delete(key.packageName, key.className, key.userSerial)
                        else dao.put(DrawerAppOverrideEntity(key.packageName, key.className, key.userSerial, customLabel, icon))
                        if (!drawerEditMayPersist(rename)) throw DrawerEditRevoked()
                        true
                    }
                }
            } catch (_: SQLiteException) {
                false
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            } catch (_: DrawerEditRevoked) {
                false
            }
            rename.editor.saving = false
            if (state.rename === rename) {
                if (saved) rename.saveSucceeded = true else {
                    rename.editor.saveFailed = true
                    rename.drawerConflict = conflict || controller.workspacePageEpoch != rename.drawerEpoch
                }
                state.activeHome?.get()?.finishPinRename(rename)
            }
        }
    }

    private fun applyDrawerGroups(rename: HomeRename, draft: DrawerGroupDraft) {
        val state = homeUiState
        if (state.rename !== rename || rename.drawerGroups !== draft || draft.saving || rename.editor.saving) return
        if (!drawerEditCurrent(rename)) {
            draft.conflict = false
            draft.saveFailed = true
            return
        }
        draft.saving = true
        draft.saveFailed = false
        draft.conflict = false
        val store = drawer.groupsStore
        val choices = draft.choices
        val touched = draft.mainTouched
        val initial = draft.mainInitialOverride
        val desired = draft.mainDesired
        state.viewModelScope.launch {
            var tabVisibilityFailed = false
            var conflict = false
            val saved = try {
                withContext(Dispatchers.IO + NonCancellable) {
                    var accepted = false
                    var firstTab = false
                    // Discovery acquires the profile lifecycle monitor before updating the store.
                    store.withDiscoveryLock {
                        store.update { current ->
                            if (!drawerEditMayPersist(rename)) return@update current
                            val updated = applyDrawerGroupDraft(current, rename.key, choices, touched, initial, desired)
                                ?: run { conflict = true; return@update current }
                            if (!drawerEditMayPersist(rename)) return@update current
                            accepted = true
                            firstTab = current.tabs.isEmpty() && updated.tabs.isNotEmpty()
                            updated
                        }
                    }
                    if (accepted && firstTab) {
                        try {
                            drawerPreferences.showTabBarForFirstCustomTab()
                        } catch (_: SecurityException) {
                            tabVisibilityFailed = true
                        } catch (_: IllegalStateException) {
                            tabVisibilityFailed = true
                        }
                    }
                    accepted
                }
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
            draft.saving = false
            if (state.rename === rename && rename.drawerGroups === draft) {
                if (saved) {
                    rename.drawerGroups = drawerGroupDraft(applicationContext, store.state.value, rename.key)
                    state.activeHome?.get()?.let { home ->
                        if (!home.drawer.isOpen) home.dismissHomeRename()
                    }
                } else { draft.conflict = conflict; draft.saveFailed = true }
                if (tabVisibilityFailed) state.activeHome?.get()?.announce(R.string.drawer_edit_group_tab_visibility_failed)
            }
        }
    }

    /** Saves a pin label; [label] null restores the default name (Reset). */
    private fun commitPinRename(rename: HomeRename, label: String?) {
        val state = homeUiState
        if (state.rename !== rename || rename.editor.saving) return
        val expectedGestures = rename.expectedGestures ?: return
        if (drawer.profileAccessPending) {
            rename.editor.saveFailed = true
            return
        }
        val permitted = !effectiveLayoutLocked() && folderPickerProfileAvailable(rename.key.userSerial) &&
            renamePinPresent(controller.state.value, rename) && renamePinPresent(renderedState, rename)
        if (!permitted) {
            dismissHomeRename(force = true)
            announce(R.string.toast_shortcut_unavailable)
            focusRenamedPin(rename)
            return
        }
        val changeLabel = label == null || (label != rename.savedLabel && !rename.savedLabel.contentEquals(rename.editor.draft.text))
        val target = rename.swipeTarget
        val downTarget = rename.swipeDownTarget
        val icon = rename.iconOverride
        val changeIcon = icon != rename.originalIcon
        if (!changeLabel && target == rename.originalTarget && downTarget == rename.originalDownTarget && !changeIcon &&
            !rename.clearUnresolvedUp && !rename.clearUnresolvedDown) {
            dismissHomeRename()
            focusRenamedPin(rename)
            return
        }
        rename.editor.saving = true
        rename.editor.saveFailed = false
        val editController = controller
        state.viewModelScope.launch {
            val saved = try {
                withContext(NonCancellable) {
                    editController.editWorkspacePin(
                        rename.pinId, rename.cell, rename.pageId, rename.key, rename.originalTarget,
                        target, changeLabel, label, rename.originalDownTarget, downTarget,
                        state.folderRenameAccess, rename.lockGeneration,
                        sourceAvailable = {
                            val owner = state.activeHome?.get()
                            owner != null && owner.drawer.isProfileCurrent(rename.key.userSerial) &&
                                state.activeHome?.get() === owner
                        },
                        expectedIcon = rename.originalIcon, icon = icon, changeIcon = changeIcon,
                        folderId = rename.folderId,
                        expectedGestures = expectedGestures,
                        clearUnresolvedUp = rename.clearUnresolvedUp,
                        clearUnresolvedDown = rename.clearUnresolvedDown,
                    )
                }
            } catch (_: SQLiteException) {
                false
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            }
            rename.editor.saving = false
            if (state.rename === rename) {
                if (saved) rename.saveSucceeded = true else rename.editor.saveFailed = true
                state.activeHome?.get()?.finishPinRename(rename)
            }
        }
    }

    private fun finishPinRename(rename: HomeRename) {
        if (homeUiState.rename !== rename) return
        if (rename.saveSucceeded) {
            dismissHomeRename(force = true)
            focusRenamedPin(rename)
        } else if (rename.editor.saveFailed && !drawer.profileAccessPending) {
            drawer.refreshProfileAccess()
        }
    }

    private fun folderActionIsCurrent(folder: Folder): Boolean {
        if (drawer.profileAccessPending || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            controller.workspacePageGestureState.value.restoreInProgress || backCallback.isEnabled ||
            feed != null || homeEditOverview != null || appWidgetPicker != null || pendingPageMenu?.isActive == true ||
            dragSource != null || workspace.isDragging || edgePageDrag != null || activePopup != null ||
            folderDialog != null || renameHost != null || folderEditHost != null || appPickerHost != null ||
            drawer.isOpen || renderedState.isDragPagePreview
        ) return false
        val current = controller.state.value
        if (current.folders[folder.id] != folder || renderedState.folders[folder.id] != folder) return false
        return if (folder.pageId != null) {
            workspace.isShown && current.activePageId == folder.pageId && renderedState.activePageId == folder.pageId &&
                (current.workspaceCells[folder.cellIndex] as? CellContent.FolderCell)?.folder == folder &&
                (renderedState.workspaceCells[folder.cellIndex] as? CellContent.FolderCell)?.folder == folder
        } else {
            dock.isShown && DockPages.pageOf(folder.cellIndex) == dock.currentPage &&
                (current.dock.entryAt(folder.cellIndex) as? DockEntry.Folder)?.folder == folder &&
                (renderedState.dock.entryAt(folder.cellIndex) as? DockEntry.Folder)?.folder == folder
        }
    }

    private fun activateFolder(folder: Folder) {
        if (!folderActionIsCurrent(folder)) return
        if (folder.swipeToOpen) dispatchFolderAction(folder, folder.tapAction)
        else showFolderDialog(folder)
    }

    private fun swipeFolder(folder: Folder, down: Boolean) {
        if (!folderActionIsCurrent(folder)) return
        if (!down && folder.swipeToOpen) showFolderDialog(folder)
        else dispatchFolderAction(folder, if (down) folder.swipeDownAction else folder.swipeUpAction)
    }

    private fun dispatchFolderAction(folder: Folder, action: FolderAction) {
        when (action) {
            FolderAction.None -> Unit
            FolderAction.FirstItem -> {
                val id = folder.firstMemberId
                val current = controller.state.value.folderContents[folder.id].orEmpty().firstOrNull { it.id == id }
                val rendered = renderedState.folderContents[folder.id].orEmpty().firstOrNull { it.id == id }
                if (current == null || current != rendered || !folderPickerProfileAvailable(current.app.key.userSerial)) {
                    announce(R.string.toast_shortcut_unavailable)
                } else {
                    if (folder.pageId == null) launchDockApp(current.app) else launchApp(current.app)
                }
            }
            is FolderAction.App -> {
                val target = if (action.key.shortcutId != null) controller.folderActionApp(action.key)
                    else controller.state.value.apps.firstOrNull { it.key == action.key }
                if (target == null || !folderPickerProfileAvailable(action.key.userSerial)) {
                    announce(R.string.toast_shortcut_unavailable)
                } else {
                    if (folder.pageId == null) launchDockApp(target, folderShortcut = action.key.shortcutId != null)
                    else launchApp(target, folderShortcut = action.key.shortcutId != null)
                }
            }
            is FolderAction.Global -> performGestureAction(action.action)
            is FolderAction.JumpToPage -> controller.selectWorkspacePage(action.target)
            is FolderAction.SnapshotPage -> Unit
        }
    }

    private fun shortcutSwipeMayLaunch(): Boolean =
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            !controller.workspacePageGestureState.value.restoreInProgress &&
            !controller.state.value.isDragPagePreview && !renderedState.isDragPagePreview &&
            dragSource == null && !workspace.isDragging && edgePageDrag == null && activePopup == null &&
            folderMemberDrag == null && folderDialog == null && renameHost == null && folderEditHost == null &&
            appPickerHost == null && pendingPageMenu?.isActive != true && !drawer.isOpen &&
            feed == null && homeEditOverview == null && appWidgetPicker == null && !backCallback.isEnabled

    private fun launchPinSwipe(cell: Int, captured: CellContent.App, targetKey: AppKey?) {
        val current = controller.state.value
        if (shortcutSwipeMayLaunch() && workspace.isShown && targetKey != null && folderPickerProfileAvailable(captured.app.key.userSerial) &&
            folderPickerProfileAvailable(targetKey.userSerial) &&
            current.activePageId == renderedState.activePageId &&
            current.workspaceCells[cell] == captured && renderedState.workspaceCells[cell] == captured) {
            val target = current.apps.firstOrNull { it.key == targetKey }
            if (target != null) launchApp(target) else announce(R.string.toast_shortcut_unavailable)
        } else announce(R.string.toast_shortcut_unavailable)
    }

    private fun launchDockPinSwipe(slot: Int, captured: DockPin, down: Boolean) {
        val current = controller.state.value
        val key = if (down) captured.swipeDownTarget else captured.swipeTarget
        val currentPin = (current.dock.entryAt(slot) as? DockEntry.App)?.pin
        val renderedPin = (renderedState.dock.entryAt(slot) as? DockEntry.App)?.pin
        if (!shortcutSwipeMayLaunch() || !dock.isShown || DockPages.pageOf(slot) != dock.currentPage ||
            currentPin != captured || renderedPin != captured ||
            key == null || !folderPickerProfileAvailable(captured.app.key.userSerial) ||
            !folderPickerProfileAvailable(key.userSerial)) {
            announce(R.string.toast_shortcut_unavailable)
            return
        }
        val target = current.apps.firstOrNull { it.key == key }
        if (target != null) launchDockApp(target) else announce(R.string.toast_shortcut_unavailable)
    }

    private fun launchFolderMemberSwipe(folderId: Long, captured: FolderPin, down: Boolean) {
        val current = controller.state.value
        val key = if (down) captured.swipeDownTarget else captured.swipeTarget
        fun matches(pin: FolderPin): Boolean = pin.id == captured.id && pin.app.key == captured.app.key && pin.swipeTarget == captured.swipeTarget && pin.swipeDownTarget == captured.swipeDownTarget
        val valid = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !controller.workspacePageGestureState.value.restoreInProgress &&
            !current.isDragPagePreview && !renderedState.isDragPagePreview && folderDialog != null && homeUiState.openFolderId == folderId &&
            folderMemberDrag == null && dragSource == null && !workspace.isDragging && edgePageDrag == null && activePopup == null &&
            renameHost == null && folderEditHost == null && appPickerHost == null && pendingPageMenu?.isActive != true &&
            !drawer.isOpen && feed == null && homeEditOverview == null && appWidgetPicker == null &&
            folderMemberPresent(current, folderId, captured.id, captured.app.key) &&
            folderMemberPresent(renderedState, folderId, captured.id, captured.app.key) &&
            current.folderContents[folderId].orEmpty().any(::matches) &&
            renderedState.folderContents[folderId].orEmpty().any(::matches) &&
            key != null && drawer.isProfileCurrent(captured.app.key.userSerial) && folderPickerProfileAvailable(key.userSerial)
        if (!valid) { announce(R.string.toast_shortcut_unavailable); return }
        val target = current.apps.firstOrNull { it.key == key }
        if (target != null) launchApp(target) else announce(R.string.toast_shortcut_unavailable)
    }

    private fun focusRenamedPin(rename: HomeRename) {
        if (rename.drawerTarget != null) { drawer.requestFocus(); return }
        if (rename.folderId != null) { if (homeUiState.openFolderId == rename.folderId) folderDialog?.focusMember(rename.pinId); return }
        requestHomeShortcutFocus(
            if (rename.pageId == null) ShortcutFocus.Dock(DockIdentity.App(rename.pinId))
            else ShortcutFocus.WorkspaceApp(rename.pageId, rename.cell, rename.key)
        )
    }

    /**
     * Commits a drop on a grid cell for every route: a drawer app is inserted
     * (move ops require an existing row and silently no-op for unpinned apps),
     * workspace sources relocate within the grid, dock sources return to the
     * grid, and drops onto occupants create or extend folders.
     */
    private fun commitOnCell(source: DragSource, app: LauncherApp, cell: Int) {
        if (!source.fromDrawer && source.container == Container.WORKSPACE && cell == source.fromCell &&
            (source.exactX != null || source.exactY != null)
        ) {
            controller.moveWithinWorkspace(app, source.fromCell, cell, source.pageId)
            return
        }
        when (val content = workspace.contentAt(cell)) {
            null -> when {
                source.fromDrawer -> controller.insertWorkspaceAt(app, cell, source.pageId)
                source.container == Container.WORKSPACE ->
                    controller.moveWithinWorkspace(app, source.fromCell, cell, source.pageId)
                else -> controller.moveDockToWorkspace(source.dockPinId, cell, source.pageId, source.fromCell)
            }
            is CellContent.App -> controller.createFolderFromDrop(
                app,
                cell,
                "",
                source.folderDropSource(),
                source.pageId,
                expectedTargetPinId = content.pinId,
            )
            is CellContent.FolderCell -> controller.addToFolder(app, content.folder.id, source.folderDropSource(), expectedFolder = content.folder)
            // A committed widget cell is reserved; drops never legitimately land here.
            is CellContent.WidgetCell -> {}
        }
    }

    private fun DragSource.folderDropSource(): FolderDropSource = when {
        fromDrawer -> FolderDropSource.Drawer
        container == Container.WORKSPACE -> FolderDropSource.Workspace(fromCell, pageId, pinId, exactX, exactY)
        else -> FolderDropSource.Dock(dockPinId, fromCell)
    }

    private fun canRecordFeedShortcut(key: AppKey): Boolean {
        if (key.shortcutId == null || key.legacyId != null) return false
        return try {
            val currentUser = Process.myUserHandle()
            key.userSerial == userManager.getSerialNumberForUser(currentUser) &&
                (if (Build.VERSION.SDK_INT >= 33) !userManager.isProfile else userManager.isSystemUser) &&
                userManager.isUserUnlocked(currentUser) && !userManager.isQuietModeEnabled(currentUser) &&
                getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun launchDockApp(app: LauncherApp, folderShortcut: Boolean = false): Boolean {
        val launched = launchApp(app, folderShortcut)
        if (launched && app.key.packageName != packageName && canAutoCloseDock()) dockPreferences.visible = false
        return launched
    }

    private fun canAutoCloseDock(): Boolean = dockPreferences.autoCloseAfterLaunch && (
        workspacePreferences.homeButtonBinding == GestureAction.TOGGLE_DOCK ||
            GestureId.ALL.any { workspacePreferences.gestureBinding(it) == GestureAction.TOGGLE_DOCK }
    )

    private fun launchApp(app: LauncherApp, folderShortcut: Boolean = false): Boolean {
        if (!drawer.isProfileCurrent(app.key.userSerial)) { drawer.refreshProfileAccess(); return false }
        if (app.isSavedActivity && app.key.packageName == packageName) {
            launcherActionBinding(app.key)?.let { binding ->
                dismissFolderDialog()
                performGestureBinding(binding)
                return true
            }
        }
        if (app.key.className == DRAWER_SHORTCUT && app.key.packageName == packageName &&
            app.key.shortcutId == null && app.key.legacyId == null
        ) {
            dismissFolderDialog()
            openDrawer()
            return drawer.isOpen
        }
        val launchOptions = AnimationPolicy.appLaunchOptions(this)
        val launched = if (folderShortcut) controller.launchFolderShortcut(app.key, launchOptions)
            else controller.launch(app, launchOptions)
        if (launched) {
            FeedCards(getSharedPreferences("feed_cards", MODE_PRIVATE)).recordLaunch(app.key)
            if (canRecordFeedShortcut(app.key)) feedShortcutHistory.recordSuccessfulLaunch(app.key)
            relockAfterLaunch()
            return true
        }
        showSnackbar(appLaunchFailureMessage(app.key, drawerProfileAccess(applicationContext)), folderDialog)
        return false
    }

    /** Hands an explicitly selected search action to another app. */
    private fun launchSearchAction(intent: Intent): Boolean {
        return try {
            startActivity(intent, AnimationPolicy.appLaunchOptions(this))
            true
        } catch (_: ActivityNotFoundException) {
            showSnackbar(R.string.app_launch_failed, folderDialog)
            false
        } catch (_: SecurityException) {
            showSnackbar(R.string.app_launch_failed, folderDialog)
            false
        }
    }

    private fun removeFolderItems(pageId: Long, remove: suspend () -> FolderRemovalResult) {
        if (layoutLocked) return
        val dialog = folderDialog
        lifecycleScope.launch {
            if (remove() == FolderRemovalResult.NO_ROOM &&
                dialog === folderDialog && renderedState.activePageId == pageId &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) {
                showSnackbar(R.string.folder_removal_no_room, dialog)
            }
        }
    }

    private fun unpinFolderWithUndo(folder: Folder, keyboardMenu: Boolean) {
        if (layoutLocked || (folder.pageId != null && renderedState.activePageId != folder.pageId)) return
        snackbarJob?.cancel()
        snackbarJob = lifecycleScope.launch {
            // Acquire the removal token even if Home stops just as the Room transaction commits.
            val removed = withContext(NonCancellable) { controller.unpinFolderWithUndo(folder) } ?: return@launch
            var undo = false
            val result: FolderRestoreResult?
            try {
                if (appearance.showUndoBar && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    undo = homeSnackbar.showSnackbar(
                        FolderUndoVisuals(
                            getString(R.string.folder_unpinned),
                            getString(R.string.folder_unpin_undo),
                            focusAction = keyboardMenu,
                        ),
                    ) == SnackbarResult.ActionPerformed
                }
            } finally {
                result = withContext(NonCancellable) { controller.finishFolderUnpin(removed, undo) }
            }
            val notice = when (result) {
                FolderRestoreResult.NO_ROOM -> R.string.folder_restore_no_room
                FolderRestoreResult.UNAVAILABLE -> R.string.folder_restore_unavailable
                FolderRestoreResult.LOCKED -> R.string.workspace_layout_locked
                FolderRestoreResult.RESTORED, null -> return@launch
            }
            homeSnackbar.showSnackbar(getString(notice))
        }
    }

    private fun showShortcutRecoveryMessage() {
        snackbarJob?.cancel()
        snackbarJob = lifecycleScope.launch {
            homeSnackbar.showSnackbar(
                getString(R.string.toast_shortcut_recovery_pending),
                withDismissAction = true,
                duration = SnackbarDuration.Indefinite,
            )
        }
    }

    private fun showSnackbar(messageId: Int, dialog: FolderDialog?) {
        snackbarJob?.cancel()
        val message = getString(messageId)
        snackbarJob = lifecycleScope.launch {
            if (dialog != null) dialog.showSnackbar(message)
            else homeSnackbar.showSnackbar(message)
        }
    }

    private fun createHomeSnackbar(): SnackbarHostState {
        val state = SnackbarHostState()
        val host = ComposeView(this)
        // Draw after the elevated drawer without adding a shadow to the host.
        host.translationZ = drawer.elevation
        host.setContent {
            VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(8.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    SnackbarHost(state) { data ->
                        val undo = data.visuals as? FolderUndoVisuals
                        if (undo == null) {
                            Snackbar(data)
                        } else {
                            val action = remember { FocusRequester() }
                            Snackbar(data, Modifier.focusRequester(action), actionOnNewLine = resources.configuration.fontScale > 1f)
                            if (undo.focusAction) LaunchedEffect(data) { action.requestFocus() }
                        }
                    }
                }
            }
        }
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM,
        )
        findViewById<LauncherDragLayer>(R.id.launcher_root).addView(host, params)
        ViewCompat.requestApplyInsets(host)
        return state
    }

    private fun showMessage(message: LauncherMessage) {
        val text = when (message) {
            LauncherMessage.WORKSPACE_FULL -> getString(R.string.toast_workspace_full)
            LauncherMessage.DOCK_FULL -> getString(R.string.toast_dock_full)
            LauncherMessage.WORKSPACE_PAGE_NOT_EMPTY -> getString(R.string.toast_workspace_page_not_empty)
            LauncherMessage.SHORTCUT_MOVED -> getString(R.string.toast_shortcut_moved)
            LauncherMessage.FOLDER_MOVED -> getString(R.string.toast_folder_moved)
            LauncherMessage.NO_MOVE_DESTINATION -> getString(R.string.toast_no_move_destination)
            LauncherMessage.MOVE_DESTINATION_FULL -> getString(R.string.toast_move_destination_full)
            LauncherMessage.MOVE_UNAVAILABLE -> getString(R.string.toast_move_unavailable)
            LauncherMessage.WORKSPACE_PAGE_REORDERED -> getString(R.string.toast_workspace_page_reordered)
            LauncherMessage.WORKSPACE_PAGE_ORDER_CHANGED -> getString(R.string.toast_workspace_page_order_changed)
            LauncherMessage.APP_INFO_UNAVAILABLE -> getString(R.string.toast_app_info_unavailable)
            LauncherMessage.SHORTCUT_UNAVAILABLE -> getString(R.string.toast_shortcut_unavailable)
            LauncherMessage.SHORTCUT_ALREADY_PINNED -> getString(R.string.toast_shortcut_already_pinned)
            LauncherMessage.FOLDER_APPS_UNAVAILABLE -> return showSnackbar(R.string.folder_add_apps_unavailable, null)
        }
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    /** Feedback for a UI-initiated action that carries no [LauncherMessage]. */
    private fun announce(messageId: Int) {
        Toast.makeText(this, messageId, Toast.LENGTH_SHORT).show()
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.launcher_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            updateSystemBarInsets(insets)
            insets
        }
        // Update from the parent: changing dock layout params in its own layout callback is unsafe.
        dockArea.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) homeContent.invalidate()
            if (bottom - top != oldBottom - oldTop || right - left != oldRight - oldLeft) {
                updateDockGeometry()
                updateWorkspaceBottom()
            }
        }
        homeContent.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (dock.landscapeRail && right - left != oldRight - oldLeft) {
                updateDockGeometry()
            }
        }
    }

    internal fun updateSystemBarInsets(insets: WindowInsetsCompat) {
        homeImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
        homeSystemBars.updateInsets(insets)
        val homeInsets = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        val nextInsets = insets.getInsets(homeInsets)
        navigationInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
        nonNavigationInsets = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
        if (safeHomeInsets != nextInsets) cancelWorkspaceGeometryGestures()
        safeHomeInsets = nextInsets
        updateSystemBarInsetsForHome()
        updateWorkspaceBottom()
        drawer.applyContentInsets(insets.getInsets(homeInsets or WindowInsetsCompat.Type.ime()))
        feed?.applyInsets(insets.getInsets(homeInsets or WindowInsetsCompat.Type.ime()))
        completePendingHomeFeed(insets)
    }

    private fun updateSystemBarInsetsForHome() {
        homeContent.setPadding(safeHomeInsets.left, 0, safeHomeInsets.right, 0)
        workspace.setPadding(0, safeHomeInsets.top, 0, workspace.paddingBottom)
        dockArea.setPadding(0, if (dock.landscapeRail) safeHomeInsets.top else 0, 0, safeHomeInsets.bottom)
        homeContent.invalidate()
        updateDockGeometry()
    }

    internal fun homeIconScaleMaximum(grid: GridCanvas?, horizontalPaddingDp: Int, verticalPaddingDp: Int): Int? {
        if (!workspace.isAttachedToWindow || isDestroyed) return null
        return workspace.maximumIconScalePercent(grid, horizontalPaddingDp, verticalPaddingDp)
    }

    internal fun dockIconScaleMaximum(capacity: Int?, labels: Boolean, grid: GridCanvas?, horizontalPaddingDp: Int, verticalPaddingDp: Int): Int? {
        if (grid == null || !dock.isAttachedToWindow || isDestroyed || homeContent.width <= 0 || homeContent.height <= 0) return null
        val availableWidth: Int
        val availableHeight: Int
        if (dock.landscapeRail) {
            val otherRailWidth = (dockArea.width - dock.width).coerceAtLeast(0)
            availableWidth = (homeContent.width - homeContent.paddingLeft - homeContent.paddingRight - otherRailWidth - workspace.minimumGridWidthForDock(grid, horizontalPaddingDp)).coerceAtLeast(0)
            availableHeight = dock.height
        } else {
            val otherDockHeight = (dockArea.height - dock.height).coerceAtLeast(0)
            availableWidth = dock.width
            availableHeight = (homeContent.height - homeContent.paddingTop - homeContent.paddingBottom - workspace.minimumGridHeightForDock(grid, verticalPaddingDp) - otherDockHeight).coerceAtLeast(0)
        }
        return dock.maximumIconScalePercent(capacity, labels, availableWidth, availableHeight)
    }

    private fun updateDockGeometry() {
        if (!dock.landscapeRail) {
            val width = dock.width
            if (width <= 0) return
            val inset = minOf(dpHome(DOCK_SIDE_INSET_DP), ((width - dock.capacity * dpHome(48)) / 2).coerceAtLeast(0))
            if (dock.paddingStart != inset || dock.paddingEnd != inset) {
                dock.setPaddingRelative(inset, dock.paddingTop, inset, dock.paddingBottom)
            }
            return
        }
        if (dock.paddingStart != 0 || dock.paddingEnd != 0) {
            dock.setPaddingRelative(0, dock.paddingTop, 0, dock.paddingBottom)
        }
        val height = dockArea.height - dockArea.paddingTop - dockArea.paddingBottom
        if (height <= 0) return
        val params = dock.layoutParams as LinearLayout.LayoutParams
        val idealWidth = dock.railWidthForHeight(height)
        val contentWidth = homeContent.width - homeContent.paddingLeft - homeContent.paddingRight
        val bar = searchBar
        if (bar != null && bar.visibility == View.VISIBLE) {
            updateLandscapeSearchMargins(bar, workspacePreferences.searchBarPlacement)
        }
        val searchWidth = if (bar != null && bar.visibility == View.VISIBLE) {
            val barParams = bar.layoutParams as LinearLayout.LayoutParams
            val barWidth = if (barParams.width > 0) barParams.width else bar.measuredWidth.coerceAtLeast(0)
            barWidth + barParams.marginStart + barParams.marginEnd
        } else {
            0
        }
        val width = if (contentWidth > 0) {
            minOf(idealWidth, (contentWidth - searchWidth).coerceAtLeast(0))
        } else {
            idealWidth
        }
        if (params.width != width) {
            params.width = width
            dock.layoutParams = params
        }
    }

    private fun applyWidgetCornerRadius() {
        val radius = workspacePreferences.widgetCornerRadiusDp
        if (workspace.widgetCornerRadiusDp == radius) return
        cancelPageTransitionsForLayout()
        workspace.updateWidgetCornerRadius(radius)
    }

    private fun applyWorkspacePadding() {
        val (horizontal, vertical) = workspacePreferences.homePadding
        if (workspace.workspacePaddingHorizontalDp == horizontal.dp && workspace.workspacePaddingVerticalDp == vertical.dp) return
        cancelWorkspaceGeometryGestures()
        workspace.setWorkspacePadding(horizontal.dp, vertical.dp)
    }

    private fun cancelWorkspaceGeometryGestures() {
        cancelPageTransitionsForLayout()
        workspace.endWidgetResize()
        workspace.cancelDrag()
        dock.cancelDrag()
        folderDialog?.cancelMemberDrag()
        onRootDragCancelled()
        clearEdgeDrag()
    }

    private fun cancelPageTransitionsForLayout() {
        workspace.cancelPageSwipe()
        pageDragSession?.let { session ->
            if (!session.committed && pageGestureIsCurrent(session.epoch)) controller.cancelWorkspacePagePreview()
            session.close()
        }
        for (layer in workspacePageLayers.toList()) removeWorkspacePageLayer(layer)
        pageDecoration.hideNow()
    }

    private fun updateWorkspaceBottom() {
        val landscape = dock.landscapeRail
        val emptyArea = dock.visibility == View.GONE && searchBar?.visibility == View.GONE
        val overlay = dockPreferences.displayAsOverlay
        val railWidth = if (landscape && !emptyArea && !overlay) dockArea.width else 0
        val leftRailWidth = if (landscapeDockOnLeft) railWidth else 0
        val rightRailWidth = if (landscapeDockOnLeft) 0 else railWidth
        val workspaceParams = workspace.layoutParams as FrameLayout.LayoutParams
        val controlsInset = if (landscape || emptyArea) safeHomeInsets.bottom else dockArea.height
        val workspaceInset = if (overlay && !landscape && !emptyArea && dock.isVisible) {
            (controlsInset - dock.height).coerceAtLeast(safeHomeInsets.bottom)
        } else {
            controlsInset
        }
        val showSwipeHint = dock.isVisible && workspacePreferences.drawerSwipeIndicator &&
            workspacePreferences.drawerOpensBySwipe &&
            workspacePreferences.gestureBindingValue(GestureId.SWIPE_UP).let {
                !it.isAssigned || it.action == GestureAction.OPEN_DRAWER
            }
        drawerSwipeIndicator.isVisible = showSwipeHint
        val hint = drawerSwipeIndicator.layoutParams as FrameLayout.LayoutParams
        if (showSwipeHint && (hint.bottomMargin != controlsInset || hint.leftMargin != leftRailWidth / 2 ||
                hint.rightMargin != rightRailWidth / 2)
        ) {
            hint.bottomMargin = controlsInset
            hint.leftMargin = leftRailWidth / 2
            hint.rightMargin = rightRailWidth / 2
            drawerSwipeIndicator.layoutParams = hint
        }
        val controlsBottomMargin = controlsInset + (if (showSwipeHint) hint.height else 0)
        val workspaceBottomMargin = workspaceInset + (if (showSwipeHint) hint.height else 0)
        if (workspaceParams.leftMargin != leftRailWidth || workspaceParams.rightMargin != rightRailWidth ||
            workspace.paddingBottom != workspaceBottomMargin
        ) cancelWorkspaceGeometryGestures()
        if (workspaceParams.leftMargin != leftRailWidth || workspaceParams.rightMargin != rightRailWidth) {
            workspaceParams.leftMargin = leftRailWidth
            workspaceParams.rightMargin = rightRailWidth
            workspace.layoutParams = workspaceParams
        }
        val params = homeControls.layoutParams as FrameLayout.LayoutParams
        if (params.bottomMargin != controlsBottomMargin || params.leftMargin != leftRailWidth / 2 ||
            params.rightMargin != rightRailWidth / 2) {
            params.bottomMargin = controlsBottomMargin
            params.leftMargin = leftRailWidth / 2
            params.rightMargin = rightRailWidth / 2
            homeControls.layoutParams = params
        }
        val decorationParams = pageDecoration.layoutParams as FrameLayout.LayoutParams
        if (decorationParams.bottomMargin != controlsBottomMargin || decorationParams.leftMargin != leftRailWidth ||
            decorationParams.rightMargin != rightRailWidth) {
            decorationParams.bottomMargin = controlsBottomMargin
            decorationParams.leftMargin = leftRailWidth
            decorationParams.rightMargin = rightRailWidth
            pageDecoration.layoutParams = decorationParams
        }
        if (workspace.paddingBottom != workspaceBottomMargin) {
            workspace.setPadding(0, workspace.paddingTop, 0, workspaceBottomMargin)
        }
    }

    private fun workspaceMenuSourcePresent(app: LauncherApp, cell: Int, pageId: Long, pinId: Long, anchor: View): Boolean {
        fun present(state: LauncherUiState) = state.activePageId == pageId &&
            (state.workspaceCells[cell] as? CellContent.App)?.let {
                it.pinId == pinId && it.app.key == app.key
            } == true
        return pageGestureIsCurrent(controller.workspacePageEpoch) && drawer.isProfileCurrent(app.key.userSerial) &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && anchor.isAttachedToWindow &&
            anchor.isShown && present(renderedState) && present(controller.state.value)
    }

    private fun workspaceMenuSourceCurrent(app: LauncherApp, cell: Int, pageId: Long, pinId: Long, anchor: View): Boolean =
        !effectiveLayoutLocked() && workspaceMenuSourcePresent(app, cell, pageId, pinId, anchor)

    private fun workspaceMenuMutationSource(app: LauncherApp, cell: Int, pageId: Long?, pinId: Long): ShortcutDragSource {
        val access = homeUiState.folderRenameAccess
        return ShortcutDragSource(app.key, pinId, cell, pageId, access, access.generation.get()) {
            drawer.isProfileCurrent(app.key.userSerial)
        }
    }

    private fun workspaceMenuCanAddToDock(app: LauncherApp, cell: Int, pageId: Long, pinId: Long, anchor: View): Boolean {
        val state = controller.state.value
        return app.key.legacyId == null && dock.isVisible &&
            workspaceMenuSourceCurrent(app, cell, pageId, pinId, anchor) &&
            (0 until state.dockPageCount).any { page ->
                (0 until state.dockCapacity).any { column ->
                    DockPages.globalSlot(page, column, state.dockCapacity) !in state.dock.slots
                }
            }
    }

    private fun bindWorkspaceAppAccessibility(cell: Int, content: CellContent.App, anchor: AppIconView) {
        val pinId = content.pinId
        if (pinId == null) {
            anchor.bindWorkspaceAccessibility(null, null, null, null)
            return
        }
        val app = content.app
        val pageId = renderedState.activePageId
        val canAdd = { workspaceMenuCanAddToDock(app, cell, pageId, pinId, anchor) }
        val canMove = {
            workspaceMenuSourceCurrent(app, cell, pageId, pinId, anchor) &&
                controller.state.value.pageIds.size > 1
        }
        anchor.bindWorkspaceAccessibility(canAdd, {
            val epoch = controller.workspacePageEpoch
            if (pageGestureIsCurrent(epoch) && canAdd()) controller.copyWorkspacePinToDock(app, workspaceMenuMutationSource(app, cell, pageId, pinId), epoch)
        }, canMove, {
            val epoch = controller.workspacePageEpoch
            if (pageGestureIsCurrent(epoch) && canMove()) showMovePageMenu(anchor, pageId, { controller.pageMoveOptions(app, cell, pageId) }) {
                sourceId, destinationId ->
                if (pageGestureIsCurrent(epoch) && sourceId == pinId && workspaceMenuSourceCurrent(app, cell, pageId, pinId, anchor)) {
                    controller.movePinToPage(sourceId, cell, pageId, destinationId, workspaceMenuMutationSource(app, cell, pageId, pinId), epoch)
                }
            }
        })
    }

    /**
     * The Home context menu of a pinned app: the usual options plus the
     * publisher's enabled actions, queried asynchronously. The query result can
     * arrive after the anchor went stale, so every guard is re-checked before
     * the menu opens.
     */
    private fun showWorkspaceItemMenu(anchor: View, app: LauncherApp, cell: Int, pageId: Long, expectedPinId: Long? = null) {
        val menuEpoch = controller.workspacePageEpoch
        if (!pageGestureIsCurrent(menuEpoch)) return
        val content = renderedState.workspaceCells[cell] as? CellContent.App ?: return
        if (content.app.key != app.key) return
        val pinId = expectedPinId ?: content.pinId ?: return
        if (content.pinId != pinId) return
        fun present() = pageGestureIsCurrent(menuEpoch) && workspaceMenuSourcePresent(app, cell, pageId, pinId, anchor)
        fun current() = pageGestureIsCurrent(menuEpoch) && workspaceMenuSourceCurrent(app, cell, pageId, pinId, anchor)
        fun canAdd() = pageGestureIsCurrent(menuEpoch) && workspaceMenuCanAddToDock(app, cell, pageId, pinId, anchor)
        val pickerSource = PickerSource(app, pinId, pageId, cell)
        schedulePageMenu {
            val actions = controller.appActions(app)
            val widgetContent = if (!layoutLocked && app.key.shortcutId == null && app.key.legacyId == null &&
                dragSource == null && !workspace.isDragging && current() && pickerSourceCurrent(pickerSource)
            ) withContext(Dispatchers.IO) { loadAppWidgetPicker(this@HomeActivity, app.key) }
                ?.takeUnless { it.isEmpty } else null
            if (!present() || !pageGestureIsCurrent(menuEpoch) || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                dragSource != null || workspace.isDragging ||
                renderedState.activePageId != pageId ||
                (renderedState.workspaceCells[cell] as? CellContent.App)?.let {
                    it.pinId == pinId && it.app.key == app.key
                } != true ||
                !anchor.isAttachedToWindow || !anchor.isShown
            ) {
                return@schedulePageMenu
            }
            val popup = VesnaPopupMenu(anchor, appMenu = true)
            val editLabel = if (app.key.shortcutId == null && app.key.legacyId == null) R.string.icon_swipe_edit else R.string.menu_edit_name
            popup.addBadgeNotifications(app.key) { if (present()) launchApp(app) }
            if (actions.isEmpty()) {
                if (!layoutLocked) popup.add(editLabel, icon = R.drawable.ic_folder_edit, reverseWithAnchor = true) { if (current()) promptPinRename(app, cell, pageId, pinId) }
                if (!app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) popup.add(R.string.menu_app_info, icon = R.drawable.ic_popup_info, reverseWithAnchor = true) {
                    if (renderedState.activePageId == pageId &&
                        (renderedState.workspaceCells[cell] as? CellContent.App)?.let {
                            it.pinId == pinId && it.app.key == app.key
                        } == true
                    ) controller.openAppInfo(app)
                }
                if (widgetContent != null && !effectiveLayoutLocked()) {
                    popup.add(R.string.home_edit_widgets, icon = R.drawable.ic_home_edit_widgets, reverseWithAnchor = true) {
                        if (current() && pickerSourceCurrent(pickerSource)) showAppWidgetPicker(pickerSource, widgetContent)
                    }
                }
                if (!layoutLocked) popup.add(R.string.menu_remove, icon = R.drawable.ic_popup_remove, reverseWithAnchor = true) { if (current()) controller.removeFromWorkspace(app, cell, pageId, pinId) }
            } else {
                if (!layoutLocked) popup.addIconAction(editLabel, R.drawable.ic_folder_edit) { if (current()) promptPinRename(app, cell, pageId, pinId) }
                if (!app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) popup.addIconAction(R.string.menu_app_info, R.drawable.ic_popup_info) {
                    if (renderedState.activePageId == pageId &&
                        (renderedState.workspaceCells[cell] as? CellContent.App)?.let {
                            it.pinId == pinId && it.app.key == app.key
                        } == true
                    ) controller.openAppInfo(app)
                }
                if (widgetContent != null && !effectiveLayoutLocked()) popup.addIconAction(R.string.home_edit_widgets, R.drawable.ic_home_edit_widgets) { if (current()) showAppWidgetPicker(pickerSource, widgetContent) }
                if (!layoutLocked) popup.addIconAction(R.string.menu_remove, R.drawable.ic_popup_remove) { if (current()) controller.removeFromWorkspace(app, cell, pageId, pinId) }
            }
            addPopupAppActions(popup, app, fromDrawer = false, isCurrent = ::present)
            for (action in actions) {
                popup.add(action.label, icon = action.icon, endIcon = if (!layoutLocked) R.drawable.ic_popup_drag_handle else 0,
                    description = action.accessibilityLabel.takeUnless { it == action.label }, shortcut = true,
                    onAlternate = if (!layoutLocked) { {
                        if (present()) {
                            showActionMenu(anchor, action, pageId, menuEpoch, { workspaceMenuMutationSource(app, cell, pageId, pinId) }, ::present)
                        }
                    } } else null,
                    onDrag = if (!layoutLocked) ({ view: View ->
                        startPopupShortcutDrag(view, action, pageId, ShortcutDragSource(app.key, pinId, cell, pageId), ::current)
                    }) else null,
                ) {
                    if (present() && folderPickerProfileAvailable(action.key.userSerial)) launchApp(action)
                }
            }
            if (!anchor.isInTouchMode && !effectiveLayoutLocked()) {
                if (canAdd()) {
                    popup.add(R.string.menu_add_to_dock) {
                        if (canAdd()) controller.copyWorkspacePinToDock(app, workspaceMenuMutationSource(app, cell, pageId, pinId), menuEpoch)
                    }
                }
                if (renderedState.pageIds.size > 1) {
                    popup.add(R.string.menu_move_to_page) {
                        if (current()) {
                            showMovePageMenu(anchor, pageId, { controller.pageMoveOptions(app, cell, pageId) }) {
                                sourceId, destinationId ->
                                if (sourceId == pinId && current()) {
                                    controller.movePinToPage(sourceId, cell, pageId, destinationId, workspaceMenuMutationSource(app, cell, pageId, pinId), menuEpoch)
                                }
                            }
                        }
                    }
                }
            }
            showPopup(popup)
        }
    }

    private val drawerShortcutListener = View.OnDragListener { _, event ->
        val request = DrawerShortcutDrag.active ?: return@OnDragListener false
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED ->
                event.clipDescription?.hasMimeType(DrawerShortcutDrag.MIME) == true && dragSource == null
            DragEvent.ACTION_DRAG_LOCATION, DragEvent.ACTION_DROP -> {
                // Gaining window focus refreshes profiles and cancels outstanding drawer gestures.
                if (!request.started && dragSource == null && edgePageDrag == null && homeResumed &&
                    hasWindowFocus() && !drawer.profileAccessPending &&
                    !drawer.isOpen && !effectiveLayoutLocked() && renderedState.activePageId in renderedState.pageIds &&
                    pageGestureIsCurrent(request.epoch)
                ) {
                    val source = DragSource(drawerShortcut(), Container.WORKSPACE, -1, renderedState.activePageId,
                        fromDrawer = true, pageEpoch = request.epoch, drawerShortcut = true)
                    request.started = true
                    dragSource = source
                    edgePageDrag = EdgePageDrag(homePin = source)
                    backCallback.isEnabled = true
                }
                val source = dragSource?.takeIf { it.drawerShortcut } ?: return@OnDragListener false
                if (event.action == DragEvent.ACTION_DROP) dropSystemShortcut(source, event, request.nonce)
                else {
                    moveSystemShortcut(source, event)
                    true
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                DrawerShortcutDrag.active = null
                if (dragSource?.drawerShortcut == true) onRootDragCancelled()
                true
            }
            else -> true
        }
    }

    private fun moveSystemShortcut(source: DragSource, event: DragEvent) {
        if (dragSource === source && pageGestureIsCurrent(source.pageEpoch)) {
            edgePageDrag?.takeIf { it.homePin === source }?.let {
                val bounds = boundsInRoot(workspace)
                updateEdgeDwell(it, event.x - bounds.left, event.y - bounds.top)
            }
            updateDragTarget(event.x, event.y)
        }
    }

    private fun DragEvent.matchesShortcut(nonce: String): Boolean =
        clipData?.let { it.itemCount == 1 && it.getItemAt(0).text?.toString() == nonce } == true

    private fun dropSystemShortcut(source: DragSource, event: DragEvent, nonce: String): Boolean {
        val valid = event.matchesShortcut(nonce) && dragSource === source && pageGestureIsCurrent(source.pageEpoch) &&
            !effectiveLayoutLocked() && folderPickerProfileAvailable(source.app.key.userSerial) &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        return if (!valid) {
            onRootDragCancelled()
            false
        } else {
            val edge = edgePageDrag?.takeIf { it.homePin === source }
            dragSource = null
            rootDragMoved = false
            backCallback.isEnabled = drawer.isOpen || edge != null || feed != null
            if (edge?.requestedPage == null && dock.isVisible && withinDockDropBounds(event.x, event.y)) {
                clearSubgridPreview()
                if (edge != null && edgePageDrag === edge) clearEdgeDrag()
                dropShortcutOnDock(source, event.x, event.y)
            } else {
                finishSubgridAppDrop(source, edge, event.x, event.y)
            }
            true
        }
    }

    private fun startPopupShortcutDrag(
        view: View,
        action: LauncherApp,
        pageId: Long,
        popupSource: ShortcutDragSource,
        sourceCurrent: () -> Boolean,
    ): Boolean {
        val epoch = controller.workspacePageEpoch
        if (effectiveLayoutLocked() || !sourceCurrent() || !folderPickerProfileAvailable(action.key.userSerial) ||
            !pageGestureIsCurrent(epoch) || dragSource != null || edgePageDrag != null
        ) return false
        val access = homeUiState.folderRenameAccess
        val source = DragSource(action, Container.WORKSPACE, -1, pageId, fromDrawer = true,
            pageEpoch = epoch, popupSource = popupSource.copy(access = access, generation = access.generation.get(),
                profileAvailable = { folderPickerProfileAvailable(action.key.userSerial) }))
        dragSource = source
        edgePageDrag = EdgePageDrag(homePin = source)
        val started = startHomeShortcutDrag(
            view, { dragSource === source }, { moveSystemShortcut(source, it) },
        ) { event, nonce -> dropSystemShortcut(source, event, nonce) }
        if (started) activePopup?.dismiss()
        return started
    }

    private fun startHomeShortcutDrag(
        view: View,
        active: () -> Boolean,
        move: (DragEvent) -> Unit,
        drop: (DragEvent, String) -> Boolean,
    ): Boolean {
        val nonce = java.util.UUID.randomUUID().toString()
        val mime = "application/vnd.vesna.shortcut"
        val clip = ClipData(ClipDescription("Vesna shortcut", arrayOf(mime)), ClipData.Item(nonce))
        val root = findViewById<LauncherDragLayer>(R.id.launcher_root)
        backCallback.isEnabled = true
        root.setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> active() && event.clipDescription?.hasMimeType(mime) == true
                DragEvent.ACTION_DRAG_LOCATION -> { if (active()) move(event); true }
                DragEvent.ACTION_DROP -> active() && drop(event, nonce)
                DragEvent.ACTION_DRAG_ENDED -> {
                    root.setOnDragListener(drawerShortcutListener)
                    if (active()) onRootDragCancelled()
                    true
                }
                else -> true
            }
        }
        val dragFlags = if (Build.VERSION.SDK_INT >= 35) View.DRAG_FLAG_GLOBAL_SAME_APPLICATION else View.DRAG_FLAG_GLOBAL
        val started = view.startDragAndDrop(clip, View.DragShadowBuilder(view), null, dragFlags)
        if (!started) {
            root.setOnDragListener(drawerShortcutListener)
            onRootDragCancelled()
        }
        return started
    }

    private fun dropShortcutOnDock(source: DragSource, x: Float, y: Float) {
        val origin = source.popupSource
        val column = dockSlotAt(x, y) ?: run {
            showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
            return
        }
        val slot = DockPages.globalSlot(dock.currentPage, column, dock.capacity)
        val expected = DockPlacementExpectation(slot, renderedState.dock.slots[slot], dock.capacity, dock.pageCount)
        val tile = dock.getChildAt(column)
        val bounds = boundsInRoot(dock)
        val axis = if (dock.landscapeRail) y - bounds.top else x - bounds.left
        val start = if (dock.landscapeRail) tile?.top else tile?.left
        val length = if (dock.landscapeRail) tile?.height else tile?.width
        val groupTarget = if (tile != null && start != null && length != null &&
            axis >= start + length / 4f && axis <= start + length * 3f / 4f
        ) renderedState.dock.entryAt(slot)?.identity else null
        if (groupTarget == null && DockOrdering.insertAt(
                renderedState.dock.slots, DockIdentity.App(0), slot, dock.capacity, dock.pageCount,
            ) == null
        ) {
            showMessage(LauncherMessage.DOCK_FULL)
            return
        }
        lifecycleScope.launch {
            var invoked = false
            val placed = controller.commitWorkspaceGesture(source.pageEpoch) {
                if (effectiveLayoutLocked() || !folderPickerProfileAvailable(source.app.key.userSerial) ||
                    !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@commitWorkspaceGesture false
                invoked = true
                controller.dropShortcutIntoDock(source.app, origin, expected, groupTarget)
            }
            if (placed && source.drawerShortcut) workspacePreferences.drawerOpening = DrawerOpening.ICON
            if (!placed && (!invoked || source.drawerShortcut) && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                showMessage(LauncherMessage.SHORTCUT_UNAVAILABLE)
            }
        }
    }

    /**
     * The follow-up anchored menu of one published action: launch it now, or
     * pin it to the captured page. Pinning is a layout mutation, so it is
     * offered only while the layout is unlocked.
     */
    private fun showActionMenu(anchor: View, action: LauncherApp, pageId: Long, menuEpoch: Long, source: () -> ShortcutDragSource, isCurrent: () -> Boolean) {
        schedulePageMenu {
            if (!pageGestureIsCurrent(menuEpoch) || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                dragSource != null || workspace.isDragging || renderedState.activePageId != pageId ||
                !anchor.isAttachedToWindow || !anchor.isShown || !isCurrent() ||
                !folderPickerProfileAvailable(action.key.userSerial)
            ) {
                return@schedulePageMenu
            }
            val popup = VesnaPopupMenu(anchor, iconPalette = true, paletteTarget = action, artworkCurrent = isCurrent)
            popup.add(R.string.menu_action_open) {
                if (isCurrent() && folderPickerProfileAvailable(action.key.userSerial)) launchApp(action)
            }
            if (!layoutLocked) popup.add(R.string.menu_add_to_home) {
                if (pageGestureIsCurrent(menuEpoch) && isCurrent() && folderPickerProfileAvailable(action.key.userSerial) && !effectiveLayoutLocked()) {
                    controller.pinAppAction(action, pageId, source(), menuEpoch)
                }
            }
            showPopup(popup)
        }
    }

    private fun showMovePageMenu(
        anchor: View,
        pageId: Long,
        loadOptions: suspend () -> PageMoveOptions?,
        move: (sourceId: Long, destinationId: Long) -> Unit,
    ) = schedulePageMenu {
        val options = loadOptions()
        if (layoutLocked || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            renderedState.activePageId != pageId || !anchor.isAttachedToWindow || !anchor.isShown
        ) return@schedulePageMenu
        if (options == null) {
            showMessage(LauncherMessage.MOVE_UNAVAILABLE)
            return@schedulePageMenu
        }
        if (options.pages.isEmpty()) {
            showMessage(LauncherMessage.NO_MOVE_DESTINATION)
            return@schedulePageMenu
        }
        val popup = VesnaPopupMenu(anchor)
        for (target in options.pages) {
            popup.add(getString(R.string.workspace_page_number, target.number)) {
                move(options.sourceId, target.id)
            }
        }
        showPopup(popup)
    }

    private fun showDockItemMenu(anchor: View, app: LauncherApp, pinId: Long) {
        val menuEpoch = controller.workspacePageEpoch
        val slot = renderedState.dock.slotOf(DockIdentity.App(pinId)) ?: return
        val pageId = renderedState.activePageId
        fun isCurrent(): Boolean {
            fun present(state: LauncherUiState): Boolean =
                state.activePageId == pageId &&
                    (state.dock.entryAt(slot) as? DockEntry.App)?.pin?.let {
                        it.id == pinId && it.app.key == app.key
                    } == true
            return drawer.isProfileCurrent(app.key.userSerial) && pageGestureIsCurrent(menuEpoch) && DockPages.pageOf(slot) == dock.currentPage && dock.isShown &&
                anchor.isAttachedToWindow && anchor.isShown &&
                present(renderedState) && present(controller.state.value)
        }
        if (!isCurrent()) return
        val pickerSource = PickerSource(app, pinId, pageId, null, dockSlot = slot)
        schedulePageMenu {
            val actions = controller.appActions(app)
            val widgetContent = if (!layoutLocked && app.key.shortcutId == null && app.key.legacyId == null &&
                dragSource == null && !workspace.isDragging && isCurrent() && pickerSourceCurrent(pickerSource)
            ) withContext(Dispatchers.IO) { loadAppWidgetPicker(this@HomeActivity, app.key) }
                ?.takeUnless { it.isEmpty } else null
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                dragSource != null || workspace.isDragging || !isCurrent()
            ) return@schedulePageMenu
            val popup = VesnaPopupMenu(anchor, appMenu = true)
            val editLabel = if (app.key.shortcutId == null && app.key.legacyId == null) R.string.icon_swipe_edit else R.string.menu_edit_name
            popup.addBadgeNotifications(app.key) { if (isCurrent()) launchDockApp(app) }
            if (actions.isEmpty()) {
                if (!layoutLocked) popup.add(editLabel, icon = R.drawable.ic_folder_edit, reverseWithAnchor = true) {
                    if (isCurrent()) promptDockPinRename(app, slot, pinId)
                }
                if (!app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) popup.add(R.string.menu_app_info, icon = R.drawable.ic_popup_info, reverseWithAnchor = true) {
                    if (isCurrent()) controller.openAppInfo(app)
                }
                if (widgetContent != null && !effectiveLayoutLocked()) {
                    popup.add(R.string.home_edit_widgets, icon = R.drawable.ic_home_edit_widgets, reverseWithAnchor = true) {
                        if (isCurrent() && pickerSourceCurrent(pickerSource)) showAppWidgetPicker(pickerSource, widgetContent)
                    }
                }
                if (!layoutLocked) popup.add(R.string.menu_remove, icon = R.drawable.ic_popup_remove, reverseWithAnchor = true) {
                    if (isCurrent() && !effectiveLayoutLocked()) controller.removeFromDock(pinId)
                }
            } else {
                if (!layoutLocked) popup.addIconAction(editLabel, R.drawable.ic_folder_edit) {
                    if (isCurrent()) promptDockPinRename(app, slot, pinId)
                }
                if (!app.key.className.startsWith(LAUNCHER_ACTION_PREFIX)) popup.addIconAction(R.string.menu_app_info, R.drawable.ic_popup_info) {
                    if (isCurrent()) controller.openAppInfo(app)
                }
                if (widgetContent != null && !effectiveLayoutLocked()) {
                    popup.addIconAction(R.string.home_edit_widgets, R.drawable.ic_home_edit_widgets) {
                        if (isCurrent()) showAppWidgetPicker(pickerSource, widgetContent)
                    }
                }
                if (!layoutLocked) popup.addIconAction(R.string.menu_remove, R.drawable.ic_popup_remove) {
                    if (isCurrent() && !effectiveLayoutLocked()) controller.removeFromDock(pinId)
                }
            }
            addPopupAppActions(popup, app, fromDrawer = false, isCurrent = ::isCurrent)
            for (action in actions) {
                popup.add(action.label, icon = action.icon, endIcon = if (!layoutLocked) R.drawable.ic_popup_drag_handle else 0,
                    description = action.accessibilityLabel.takeUnless { it == action.label }, shortcut = true,
                    onAlternate = if (!layoutLocked) { { if (isCurrent()) showActionMenu(anchor, action, pageId, menuEpoch, source = { workspaceMenuMutationSource(app, slot, null, pinId) }, isCurrent = ::isCurrent) } } else null,
                    onDrag = if (!layoutLocked) ({ view: View ->
                        startPopupShortcutDrag(view, action, pageId, ShortcutDragSource(app.key, pinId, slot, null)) { isCurrent() }
                    }) else null,
                ) {
                    if (isCurrent() && folderPickerProfileAvailable(action.key.userSerial)) launchDockApp(action)
                }
            }
            showPopup(popup)
        }
    }

    private fun showDrawerItemMenu(anchor: View, app: LauncherApp, pageId: Long, touchHold: Boolean) {
        val actionEpoch = drawer.drawerActionEpoch
        val isCurrent = { drawer.isDrawerActionCurrent(app, actionEpoch) }
        if (!isCurrent()) return
        val source = PickerSource(app, null, pageId, null, actionEpoch, controller.workspacePageEpoch)
        schedulePageMenu {
            val widgetContent = if (!effectiveLayoutLocked() && pickerSourceCurrent(source)) {
                withContext(Dispatchers.IO) { loadAppWidgetPicker(this@HomeActivity, app.key) }
                    ?.takeUnless { it.isEmpty }
            } else null
            if (!isCurrent() || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                dragSource != null || workspace.isDragging || !anchor.isAttachedToWindow || !anchor.isShown
            ) return@schedulePageMenu
            val popup = VesnaPopupMenu(anchor, appMenu = true)
            popup.addBadgeNotifications(app.key) { if (isCurrent()) launchApp(app) }
            if (drawer.isFrequentPrediction(app.key)) {
                popup.add(R.string.menu_dismiss_frequent_app, reverseWithAnchor = touchHold) {
                    if (isCurrent() && drawer.isFrequentPrediction(app.key)) {
                        drawer.setFrequentAppDismissed(app.key, true)
                    }
                }
            } else if (drawer.isFrequentAppDismissed(app.key)) {
                popup.add(R.string.menu_restore_frequent_app, reverseWithAnchor = touchHold) {
                    if (isCurrent() && drawer.isFrequentAppDismissed(app.key)) {
                        drawer.setFrequentAppDismissed(app.key, false)
                    }
                }
            }
            if (!layoutLocked && app.key.shortcutId == null && app.key.legacyId == null) {
                popup.add(R.string.icon_swipe_edit, icon = R.drawable.ic_folder_edit, reverseWithAnchor = touchHold) {
                    if (isCurrent()) promptDrawerAppEdit(app, actionEpoch)
                }
            }
            if (!layoutLocked && !touchHold) {
                popup.add(R.string.menu_add_to_workspace, icon = R.drawable.ic_home_edit_main) {
                    if (isCurrent()) drawerCatalogue.firstOrNull { it.key == app.key }?.let { controller.addToWorkspace(it, pageId) }
                }
                if (dock.isVisible) popup.add(R.string.menu_add_to_dock, icon = R.drawable.ic_gesture_toggle_dock) {
                    if (isCurrent()) drawerCatalogue.firstOrNull { it.key == app.key }?.let { controller.addToDock(it) }
                }
            }
            addPopupAppActions(popup, app, fromDrawer = true, isCurrent = isCurrent, reverseWithAnchor = touchHold)
            popup.add(R.string.menu_app_info, icon = R.drawable.ic_popup_info, reverseWithAnchor = touchHold) {
                if (isCurrent()) controller.openAppInfo(app)
            }
            if (widgetContent != null && pickerSourceCurrent(source)) {
                popup.add(R.string.home_edit_widgets, icon = R.drawable.ic_home_edit_widgets, reverseWithAnchor = touchHold) {
                    if (pickerSourceCurrent(source)) showAppWidgetPicker(source, widgetContent)
                }
            }
            showPopup(popup)
        }
    }

    private fun addPopupAppActions(
        popup: VesnaPopupMenu,
        app: LauncherApp,
        fromDrawer: Boolean,
        isCurrent: () -> Boolean = { true },
        reverseWithAnchor: Boolean = false,
    ) {
        val visibility = popupMenuPreferences.actions()
        val wantUninstall = (if (fromDrawer) visibility.uninstallDrawer else visibility.uninstallHome) && !layoutLocked
        val wantStore = if (fromDrawer) visibility.storeDrawer else visibility.storeHome
        val wantHide = fromDrawer && visibility.hideDrawer && !layoutLocked &&
            drawerCatalogue.any { it.key == app.key } && app.key !in hiddenDrawerApps
        val target = if (wantUninstall || wantStore || wantHide) popupAppActions.target(app.key) else null
        val showUninstall = target != null && wantUninstall && popupAppActions.canUninstall(target)
        val showStore = target != null && wantStore && popupAppActions.canOpenStore(target)
        popup.appActionState = PopupAppMenuState(visibility, target, showUninstall, showStore)
        if (target == null) return
        if (wantHide) {
            popup.add(R.string.menu_hide_drawer, icon = R.drawable.ic_popup_hide, reverseWithAnchor = reverseWithAnchor) {
                if (!isCurrent() || !drawer.isProfileCurrent(app.key.userSerial) || effectiveLayoutLocked() || !popupMenuPreferences.actions().hideDrawer || !popupAppActions.isCurrent(target) ||
                    drawerCatalogue.none { it.key == app.key } || app.key in drawerPreferences.hiddenApps
                ) {
                    showSnackbar(R.string.menu_action_unavailable, folderDialog)
                } else {
                    drawerPreferences.hiddenApps = drawerPreferences.hiddenApps + app.key
                    refreshHiddenDrawerApps()
                }
            }
        }
        if (showUninstall) {
            popup.add(R.string.menu_uninstall, icon = R.drawable.ic_folder_delete, reverseWithAnchor = reverseWithAnchor) {
                val current = popupMenuPreferences.actions()
                if (!isCurrent() || !drawer.isProfileCurrent(app.key.userSerial) || effectiveLayoutLocked() || !(if (fromDrawer) current.uninstallDrawer else current.uninstallHome) ||
                    !popupAppActions.uninstall(target)
                ) {
                    showSnackbar(R.string.menu_action_unavailable, folderDialog)
                } else if (sessionUnlocked && workspacePreferences.autoRelock) {
                    relockWorkspaceForSession()
                }
            }
        }
        if (showStore) {
            popup.add(R.string.menu_play_store, icon = R.drawable.ic_popup_store, reverseWithAnchor = reverseWithAnchor) {
                val current = popupMenuPreferences.actions()
                if (!isCurrent() || !drawer.isProfileCurrent(app.key.userSerial) || !(if (fromDrawer) current.storeDrawer else current.storeHome) || !popupAppActions.openStore(target)) {
                    showSnackbar(R.string.menu_action_unavailable, folderDialog)
                } else if (sessionUnlocked && workspacePreferences.autoRelock) {
                    relockWorkspaceForSession()
                }
            }
        }
    }

    private fun prepareFolderItemMenu(
        folder: Folder,
        pin: FolderPin,
        anchor: View,
        show: ((() -> Unit)?) -> Unit,
    ) {
        val dialog = folderDialog ?: return
        val currentFolder = renderedState.folders[folder.id] ?: return
        val source = PickerSource(
            pin.app, pin.id, renderedState.activePageId, null,
            pageEpoch = controller.workspacePageEpoch,
            folder = FolderPickerSource(
                currentFolder, dialog, if (currentFolder.pageId == null) dockPageEpoch else null,
                folderPickerPageRevision,
                homeUiState.folderRenameAccess.generation.get(), folderProfileRevision,
            ),
        )
        fun menuCurrent(): Boolean =
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                drawer.isProfileCurrent(pin.app.key.userSerial) &&
                dragSource == null && !workspace.isDragging && dialog.memberAnchorCurrent(pin, anchor) &&
                pickerSourcePresent(renderedState, source) && pickerSourcePresent(controller.state.value, source)
        if (!menuCurrent()) return
        schedulePageMenu {
            val content = if (pin.app.key.shortcutId == null && pin.app.key.legacyId == null &&
                pickerSourceCurrent(source)
            ) {
                withContext(Dispatchers.IO) { loadAppWidgetPicker(this@HomeActivity, pin.app.key) }
                    ?.takeUnless { it.isEmpty }
            } else null
            if (!menuCurrent()) return@schedulePageMenu
            val showWidgets: (() -> Unit)? = if (content != null && pickerSourceCurrent(source)) {
                { if (pickerSourceCurrent(source)) showAppWidgetPicker(source, content) }
            } else null
            show(showWidgets)
        }
    }

    private fun sizedWidgets(entries: List<WidgetPickerEntry>): List<WidgetPickerEntry> =
        entries.forWorkspace(resources.configuration.locales[0], workspace::defaultWidgetSpans)

    private fun showAppWidgetPicker(source: PickerSource, expected: AppWidgetPickerContent) {
        val app = source.app
        schedulePageMenu {
            val content = withContext(Dispatchers.IO) { loadAppWidgetPicker(this@HomeActivity, app.key) }
            if (!pickerSourceCurrent(source)) return@schedulePageMenu
            if (content == null || content.isEmpty ||
                content.firstInstallTime != expected.firstInstallTime ||
                content.applicationUid != expected.applicationUid || content.sourceDir != expected.sourceDir
            ) {
                showSnackbar(R.string.widget_picker_unavailable, source.folder?.dialog)
                return@schedulePageMenu
            }
            appWidgetPicker?.dismiss()
            val pickerContent = content.copy(widgets = sizedWidgets(content.widgets))
            val dialog = AppWidgetPickerDialog(
                this@HomeActivity, app.publisherLabel, pickerContent,
                onWidget = { selected ->
                    lifecycleScope.launch {
                        val fresh = withContext(Dispatchers.IO) {
                            val freshContent = loadAppWidgetPicker(this@HomeActivity, app.key)
                            freshContent?.takeIf {
                                it.firstInstallTime == content.firstInstallTime &&
                                    it.applicationUid == content.applicationUid && it.sourceDir == content.sourceDir
                            }?.widgets?.firstOrNull {
                                it.info.provider == selected.provider && it.info.profile == selected.profile
                            }
                        }
                        if (!pickerSourceCurrent(source)) return@launch
                        if (fresh != null) {
                            source.folder?.let { folderSource ->
                                if (widgetHostManager.pending() != null) return@launch
                                val (spanX, spanY) = workspace.defaultWidgetSpans(fresh.info)
                                val repository = VesnaApplication.graph(this@HomeActivity).workspaceRepository
                                val cell = repository.findWidgetCell(source.pageId, spanX, spanY, renderedState.grid)
                                if (!pickerSourceCurrent(source)) return@launch
                                if (cell == null) {
                                    showSnackbar(R.string.widget_picker_no_room, folderSource.dialog)
                                    return@launch
                                }
                                folderSource.dialog.dismiss()
                            }
                            if (source.drawerActionEpoch != null) drawer.close()
                            placeWidget(fresh.info)
                        } else showSnackbar(R.string.widget_picker_unavailable, source.folder?.dialog)
                    }
                },
                onShortcut = { selected ->
                    if (pickerSourceCurrent(source)) startConfiguredShortcut(app.key, source.pageId, selected, source)
                },
            )
            if (!pickerSourceCurrent(source)) return@schedulePageMenu
            appWidgetPicker = dialog
            appWidgetPickerSource = source
            source.folder?.let { folderSource ->
                dialog.setCanceledOnTouchOutside(true)
                dialog.setOnCancelListener {
                    if (appWidgetPicker === dialog && pickerSourceCurrent(source)) folderSource.dialog.dismiss()
                }
            }
            dialog.setOnDismissListener {
                if (appWidgetPicker === dialog) {
                    appWidgetPicker = null
                    appWidgetPickerSource = null
                }
            }
            dialog.show()
        }
    }

    private fun pickerSourcePresent(state: LauncherUiState, source: PickerSource): Boolean {
        if (state.activePageId != source.pageId) return false
        source.folder?.let { folderSource ->
            val folder = state.folders[folderSource.folder.id] ?: return false
            val original = folderSource.folder
            val pinId = source.pinId ?: return false
            return !state.isDragPagePreview && folderDialog === folderSource.dialog &&
                homeUiState.openFolderId == original.id &&
                folder.container == original.container && folder.pageId == original.pageId &&
                folder.cellIndex == original.cellIndex && folder.exactX == original.exactX && folder.exactY == original.exactY &&
                (folderSource.dockPageEpoch == null || folderSource.dockPageEpoch == dockPageEpoch) &&
                folderSource.pageRevision == folderPickerPageRevision &&
                folderSource.lockGeneration == homeUiState.folderRenameAccess.generation.get() &&
                folderSource.profileRevision == folderProfileRevision &&
                source.pageEpoch?.let(::pageGestureIsCurrent) == true &&
                folderMemberPresent(state, original.id, pinId, source.app.key)
        }
        val actionEpoch = source.drawerActionEpoch
        if (actionEpoch != null) {
            val pageEpoch = source.pageEpoch ?: return false
            return pageGestureIsCurrent(pageEpoch) && drawer.isDrawerActionCurrent(source.app, actionEpoch)
        }
        val pinId = source.pinId ?: return false
        if (source.cell != null) {
            return (state.workspaceCells[source.cell] as? CellContent.App)?.let {
                it.pinId == pinId && it.app.key == source.app.key
            } == true
        }
        val slot = source.dockSlot ?: return false
        return DockPages.pageOf(slot) == dock.currentPage && (state.dock.entryAt(slot) as? DockEntry.App)?.pin?.let {
            it.id == pinId && it.app.key == source.app.key
        } == true
    }

    private fun pickerSourceCurrent(source: PickerSource): Boolean =
        !effectiveLayoutLocked() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            folderPickerProfileAvailable(source.app.key.userSerial) &&
            (source.folder != null || source.drawerActionEpoch != null || source.cell != null || dock.isShown) &&
            (source.folder == null || drawer.isProfileCurrent(source.app.key.userSerial)) &&
            pickerSourcePresent(renderedState, source) && pickerSourcePresent(controller.state.value, source)

    @Suppress("DEPRECATION")
    private fun startConfiguredShortcut(
        source: AppKey, pageId: Long, selected: LauncherActivityInfo, picker: PickerSource? = null,
    ) {
        if (homeUiState.pendingConfiguredShortcut != null || widgetHostManager.pending() != null ||
            selected.componentName.packageName != source.packageName) return
        val generation = homeUiState.folderRenameAccess.generation.get()
        val anchor = picker?.pinId?.let { id ->
            val folder = picker.folder?.folder
            when {
                folder != null -> ConfiguredShortcutAnchor(id, folder.cellIndex, folder.container, folder.id, folder.exactX, folder.exactY)
                picker.dockSlot != null -> ConfiguredShortcutAnchor(id, picker.dockSlot, Container.DOCK)
                else -> ConfiguredShortcutAnchor(id, picker.cell ?: return)
            }
        }
        lifecycleScope.launch {
            fun unavailable() {
                homeUiState.pendingConfiguredShortcut = null
                showSnackbar(R.string.toast_shortcut_unavailable, folderDialog)
            }
            try {
                val launcher = getSystemService(LauncherApps::class.java)
                val direct = !launcher.hasShortcutHostPermission()
                val fresh = withContext(Dispatchers.IO) {
                    if (getSystemService(UserManager::class.java).getUserForSerialNumber(source.userSerial) == selected.user) {
                        currentShortcutConfigActivity(
                            applicationContext, selected.componentName, source.userSerial, selected.firstInstallTime,
                            selected.applicationInfo.uid, selected.applicationInfo.sourceDir.orEmpty(),
                            if (picker != null) ComponentName(source.packageName, source.className) else null,
                            direct,
                        )
                    } else null
                }
                if (effectiveLayoutLocked() || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                    renderedState.activePageId != pageId || (picker != null && !pickerSourceCurrent(picker)) ||
                    homeUiState.folderRenameAccess.generation.get() != generation ||
                    homeUiState.pendingConfiguredShortcut != null || widgetHostManager.pending() != null) return@launch
                if (fresh == null) return@launch unavailable()
                val sender = if (direct) null else launcher.getShortcutConfigActivityIntent(fresh) ?: return@launch unavailable()
                val fromDrawer = picker?.drawerActionEpoch != null
                homeUiState.pendingConfiguredShortcut = PendingConfiguredShortcut(
                    source, anchor, pageId, fresh.componentName, fresh.firstInstallTime, generation,
                    fresh.applicationInfo.uid, fresh.applicationInfo.sourceDir.orEmpty(), fromDrawer, direct,
                )
                if (sender != null) {
                    configuredShortcutRequest.launch(IntentSenderRequest.Builder(sender).build())
                } else {
                    directShortcutRequest.launch(Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(fresh.componentName))
                }
                picker?.folder?.dialog?.dismiss()
                if (fromDrawer) drawer.close()
            } catch (_: ActivityNotFoundException) {
                unavailable()
            } catch (_: SecurityException) {
                unavailable()
            } catch (_: IllegalStateException) {
                unavailable()
            } catch (_: IllegalArgumentException) {
                unavailable()
            } catch (_: IntentSender.SendIntentException) {
                unavailable()
            }
        }
    }

    private fun finishConfiguredShortcut(pending: PendingConfiguredShortcut, data: Intent) {
        homeUiState.viewModelScope.launch {
            val call = ConfiguredShortcutCallGate.call(timeoutMillis = 5_000) {
                decodeConfiguredShortcutInWorker(applicationContext, pending.source, data)
            }
            val workerResult = when (call) {
                is ConfiguredCallResult.Completed -> call.result.getOrNull()
                else -> null
            }
            if (workerResult is ConfiguredShortcutWorkerResult.UnsupportedCrossProfileLegacy) {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    showSnackbar(R.string.shortcut_legacy_cross_profile_unsupported, null)
                }
                return@launch
            }
            val result = (workerResult as? ConfiguredShortcutWorkerResult.Success)?.value
            if (result == null || (pending.direct && result.legacy == null)) {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    showSnackbar(R.string.toast_shortcut_unavailable, null)
                }
                return@launch
            }
            val placement = controller.placeConfiguredShortcut(
                pending.source, pending.anchor, pending.pageId,
                result,
                homeUiState.folderRenameAccess, pending.generation,
                validate = {
                    currentShortcutConfigActivity(
                        applicationContext, pending.component, pending.source.userSerial, pending.firstInstallTime,
                        pending.applicationUid, pending.sourceDir,
                        if (pending.anchor != null || pending.fromDrawer) ComponentName(pending.source.packageName, pending.source.className) else null,
                        pending.direct,
                    ) != null
                },
            )
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                when (placement) {
                    AppActionPinResult.ALREADY_PINNED -> showSnackbar(R.string.configured_shortcut_already_pinned, null)
                    AppActionPinResult.FULL -> showSnackbar(R.string.toast_workspace_full, null)
                    AppActionPinResult.UNAVAILABLE -> {
                        if (controller.shortcutRecoveryPending()) showShortcutRecoveryMessage()
                        else showSnackbar(R.string.toast_shortcut_unavailable, null)
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun currentWidgetInfo(widget: dev.vladon.vesna.launcher.data.WidgetEntity): AppWidgetProviderInfo? {
        return try {
            if (!widgetHostManager.canAttach(widget)) return null
            val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(widget.appWidgetId) ?: return null
            val serial = getSystemService(UserManager::class.java).getSerialNumberForUser(info.profile)
            info.takeIf {
                it.provider.packageName == widget.providerPackage && it.provider.className == widget.providerClass &&
                    serial == widget.userSerial && it.profile in accessibleWidgetProfiles(this)
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    private fun canReconfigureWidget(info: AppWidgetProviderInfo): Boolean {
        if (Build.VERSION.SDK_INT < 28 ||
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE == 0
        ) return false
        val configure = info.configure ?: return false
        if (configure.packageName != info.provider.packageName) return false
        return try {
            getSystemService(LauncherApps::class.java).isActivityEnabled(configure, info.profile)
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun reconfigureWidget(widget: dev.vladon.vesna.launcher.data.WidgetEntity) {
        val info = currentWidgetInfo(widget)
        if (info == null || !canReconfigureWidget(info) ||
            renderedState.workspaceWidgets.none { it == widget }
        ) {
            showSnackbar(R.string.widget_settings_unavailable, null)
            return
        }
        try {
            if (!widgetHostManager.startConfiguration(this, widget, WIDGET_RECONFIGURE_REQUEST)) showSnackbar(R.string.widget_settings_unavailable, null)
        } catch (_: SecurityException) {
            showSnackbar(R.string.widget_settings_unavailable, null)
        } catch (_: ActivityNotFoundException) {
            showSnackbar(R.string.widget_settings_unavailable, null)
        } catch (_: IllegalArgumentException) {
            showSnackbar(R.string.widget_settings_unavailable, null)
        }
    }

    private fun beginWidgetResize(widget: dev.vladon.vesna.launcher.data.WidgetEntity) {
        val info = currentWidgetInfo(widget) ?: return
        if (!effectiveLayoutLocked()) {
            val generation = homeUiState.folderRenameAccess.generation.get()
            if (workspace.beginWidgetResize(widget, info, canReconfigureWidget(info))) {
                widgetResizeAccessGeneration = generation
            }
        }
    }

    private fun tryStartPendingWidgetEditor() {
        val id = homeUiState.pendingWidgetEditor.value ?: return
        if (renderedState.workspaceWidgets.none { it.appWidgetId == id }) return
        workspace.doOnLayout {
            if (homeUiState.pendingWidgetEditor.value != id) return@doOnLayout
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@doOnLayout
            val widget = renderedState.workspaceWidgets.firstOrNull { it.appWidgetId == id } ?: return@doOnLayout
            homeUiState.pendingWidgetEditor.value = null
            beginWidgetResize(widget)
        }
    }

    private fun showWidgetOptions(widget: dev.vladon.vesna.launcher.data.WidgetEntity, anchor: View) {
        val info = currentWidgetInfo(widget)
        val configurable = info != null && canReconfigureWidget(info)
        val unlocked = !effectiveLayoutLocked()
        if (!configurable && !unlocked) return
        val popup = VesnaPopupMenu(anchor)
        if (configurable) popup.add(R.string.widget_settings) { reconfigureWidget(widget) }
        if (unlocked) {
            if (widgetHostManager.isQuarantined(widget)) popup.add(R.string.widget_readd) { readdWidget(widget) }
            if (info != null && info.resizeMode and AppWidgetProviderInfo.RESIZE_BOTH != 0) {
                popup.add(R.string.widget_resize) { beginWidgetResize(widget) }
            }
            popup.add(R.string.widget_move) { if (!effectiveLayoutLocked()) beginWidgetMove(widget) }
            popup.add(R.string.widget_remove) { if (!effectiveLayoutLocked()) removeWidgetWithUndo(widget) }
        }
        showPopup(popup)
    }

    /**
     * Slice 2c move step 1: arm the pick mode; the next workspace-cell tap
     * commits the move. The grid highlights nothing yet (the placement keeps
     * its current cell until the pick lands on a free anchor).
     */
    private fun beginWidgetMove(widget: dev.vladon.vesna.launcher.data.WidgetEntity) {
        workspace.widgetMoveTarget = widget
        // The framework empty-area long press opens the launcher menu;
        // in the pick mode a long press selects the cell instead.
        workspace.isLongClickable = false
        showSnackbar(R.string.widget_move_pick_cell, null)
    }

    /** Slice 2c move step 2: validate the picked anchor and commit the move. */
    private fun commitWidgetMove(widget: dev.vladon.vesna.launcher.data.WidgetEntity, cell: Int) {
        workspace.widgetMoveTarget = null
        workspace.isLongClickable = true
        if (effectiveLayoutLocked()) {
            showLockedWorkspaceSnackbar()
            return
        }
        val access = homeUiState.folderRenameAccess
        val generation = access.generation.get()
        lifecycleScope.launch {
            if (!VesnaApplication.graph(this@HomeActivity).workspaceRepository.updateWidgetPlacement(widget, cell, widget.spanX, widget.spanY, access, generation)) showSnackbar(R.string.widget_move_no_room, null)
        }
    }

    /**
     * ADR-WIDGET-1 removal order: the Room record goes first (the widget
     * disappears immediately), the host binding is released only after the
     * undo window closes. Undo re-inserts the same record; the live binding
     * makes the widget reappear with no rebind dialog.
     */
    private fun removeWidgetWithUndo(widget: dev.vladon.vesna.launcher.data.WidgetEntity) {
        snackbarJob?.cancel()
        snackbarJob = lifecycleScope.launch {
            var removed = false
            var undo = false
            try {
                withContext(NonCancellable) { removed = widgetHostManager.remove(widget) }
                if (!removed) return@launch
                if (appearance.showUndoBar && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    undo = homeSnackbar.showSnackbar(
                        FolderUndoVisuals(
                            getString(R.string.widget_removed),
                            getString(R.string.widget_removed_undo),
                            focusAction = false,
                        ),
                    ) == SnackbarResult.ActionPerformed
                }
            } finally {
                if (removed) {
                    val restored = withContext(NonCancellable) { widgetHostManager.finishRemoval(widget, undo) }
                    if (undo && !restored) showSnackbar(R.string.widget_undo_failed, null)
                }
            }
        }
    }

    private fun showWidgetRecovery() {
        schedulePageMenu {
            val widgets = VesnaApplication.graph(this@HomeActivity).database.widgetDao().all()
                .filter { widgetHostManager.isQuarantined(it) }
            if (widgets.isEmpty()) {
                showSnackbar(R.string.widget_recovery_empty, null)
                return@schedulePageMenu
            }
            val popup = VesnaPopupMenu(menuAnchor)
            for (widget in widgets) {
                popup.add(getString(R.string.widget_recovery_entry, widget.providerPackage, widget.id)) {
                    val actions = VesnaPopupMenu(menuAnchor)
                    actions.add(R.string.widget_readd) { readdWidget(widget) }
                    actions.add(R.string.widget_remove) { removeWidgetWithUndo(widget) }
                    showPopup(actions)
                }
            }
            showPopup(popup)
        }
    }

    private fun readdWidget(widget: dev.vladon.vesna.launcher.data.WidgetEntity) {
        val provider = android.content.ComponentName(widget.providerPackage, widget.providerClass)
        val user = getSystemService(UserManager::class.java).getUserForSerialNumber(widget.userSerial)
        val info = user?.takeIf { it in accessibleWidgetProfiles(this) }?.let {
            AppWidgetManager.getInstance(this).getInstalledProvidersForProfile(it)
                .firstOrNull { entry -> entry.provider == provider }
        }
        if (info == null) showSnackbar(R.string.widget_readd_unavailable, null)
        else placeWidget(info, widget)
    }

    private fun placeWidget(
        info: AppWidgetProviderInfo,
        replacement: dev.vladon.vesna.launcher.data.WidgetEntity? = null,
    ) {
        if (effectiveLayoutLocked() || !menuAnchor.isShown || homeUiState.pendingConfiguredShortcut != null ||
            info.profile !in accessibleWidgetProfiles(this)) return
        val serial = getSystemService(UserManager::class.java).getSerialNumberForUser(info.profile)
        if (serial < 0) return
        val state = renderedState
        val grid = state.grid
        val (spanX, spanY) = if (replacement != null) {
            replacement.spanX.coerceIn(1, grid.columns) to replacement.spanY.coerceIn(1, grid.rows)
        } else {
            workspace.defaultWidgetSpans(info)
        }
        lifecycleScope.launch {
            if (widgetHostManager.pending() != null) {
                showSnackbar(R.string.widget_pending_active, null)
                return@launch
            }
            val repository = VesnaApplication.graph(this@HomeActivity).workspaceRepository
            val keepPosition = replacement != null && repository.canReplaceWidget(replacement, grid)
            val pageId = if (keepPosition) replacement!!.pageId else state.activePageId
            val cell = if (keepPosition) replacement!!.cellIndex
                else repository.findWidgetCell(pageId, spanX, spanY, grid)
            if (cell == null) {
                showSnackbar(R.string.widget_picker_no_room, null)
                return@launch
            }
            if (effectiveLayoutLocked() || info.profile !in accessibleWidgetProfiles(this@HomeActivity) ||
                homeUiState.pendingConfiguredShortcut != null) return@launch
            val pending = widgetHostManager.begin(info.provider, pageId, cell, spanX, spanY, serial, replacement, grid)
            if (pending == null) {
                showSnackbar(R.string.widget_pending_active, null)
                return@launch
            }
            try {
                if (AppWidgetManager.getInstance(this@HomeActivity).bindAppWidgetIdIfAllowed(pending.appWidgetId, info.profile, pending.provider, null)) {
                    continueWidgetAfterBinding(pending)
                } else {
                    val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending.appWidgetId)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, pending.provider)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
                    launchWidgetActivity(pending, intent)
                }
            } catch (_: SecurityException) {
                widgetHostManager.cancel(pending.token)
                showSnackbar(R.string.widget_setup_failed, null)
            } catch (_: ActivityNotFoundException) {
                widgetHostManager.cancel(pending.token)
                showSnackbar(R.string.widget_setup_failed, null)
            }
        }
    }

    private suspend fun continueWidgetAfterBinding(pending: dev.vladon.vesna.launcher.workspace.PendingWidgetPlacement) {
        val info = widgetHostManager.providerInfo(pending)
            ?.takeIf { it.profile in accessibleWidgetProfiles(this) }
        if (info == null) {
            widgetHostManager.cancel(pending.token)
            showSnackbar(R.string.widget_setup_failed, null)
            return
        }
        val configure = info.configure
        val next = if (configure == null) dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.READY
            else dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.CONFIGURE
        val updated = widgetHostManager.advance(pending.token, pending.phase, next) ?: run {
            widgetHostManager.cancel(pending.token)
            showSnackbar(R.string.widget_setup_failed, null)
            return
        }
        if (configure == null) {
            finishWidgetPlacement(updated)
        } else {
            try {
                registerWidgetResult(updated)
                if (!widgetHostManager.startPendingConfiguration(this, updated, WIDGET_CONFIGURE_SENDER_BRIDGE)) {
                    widgetHostManager.cancel(updated.token)
                    showSnackbar(R.string.widget_setup_failed, null)
                }
            } catch (_: ActivityNotFoundException) {
                widgetHostManager.cancel(updated.token)
                showSnackbar(R.string.widget_setup_failed, null)
            } catch (_: SecurityException) {
                widgetHostManager.cancel(updated.token)
                showSnackbar(R.string.widget_setup_failed, null)
            } catch (_: IllegalArgumentException) {
                widgetHostManager.cancel(updated.token)
                showSnackbar(R.string.widget_setup_failed, null)
            } catch (_: IllegalStateException) {
                widgetHostManager.cancel(updated.token)
                showSnackbar(R.string.widget_setup_failed, null)
            }
        }
    }

    private suspend fun launchWidgetActivity(
        pending: dev.vladon.vesna.launcher.workspace.PendingWidgetPlacement,
        intent: Intent,
    ) {
        try {
            registerWidgetResult(pending)
            widgetResultLauncher?.launch(intent)
        } catch (_: ActivityNotFoundException) {
            widgetHostManager.cancel(pending.token)
            showSnackbar(R.string.widget_setup_failed, null)
        } catch (_: SecurityException) {
            widgetHostManager.cancel(pending.token)
            showSnackbar(R.string.widget_setup_failed, null)
        }
    }

    private suspend fun finishWidgetPlacement(pending: dev.vladon.vesna.launcher.workspace.PendingWidgetPlacement) {
        val info = widgetHostManager.providerInfo(pending)
        if (info == null || info.profile !in accessibleWidgetProfiles(this)) {
            widgetHostManager.cancel(pending.token)
            showSnackbar(R.string.widget_setup_failed, null)
        } else if (!widgetHostManager.complete(pending.token)) {
            showSnackbar(R.string.widget_picker_no_room, null)
        } else {
            homeUiState.pendingWidgetEditor.value = pending.appWidgetId
        }
    }
    private fun showLauncherMenu() {
        val page = renderedState
        if (page.isDragPagePreview || homeEditOverview?.isShowing == true) return
        pageDecoration.hideNow()
        activePopup?.dismiss()

        val graph = VesnaApplication.graph(this)
        fun pageActionsFor(current: LauncherUiState): List<Pair<Int, () -> Unit>> {
            val actions = mutableListOf<Pair<Int, () -> Unit>>()
            val position = current.pageIds.indexOf(current.activePageId)
            if (!graph.homeRoleChecker.isDefaultHome() && graph.homeRoleChecker.defaultHomeRequestIntent() != null) {
                actions += R.string.menu_default_launcher to {
                    graph.homeRoleChecker.defaultHomeRequestIntent()?.let { defaultHomeRequest.launch(it) }
                }
            }
            if (current.activePageId != current.mainPageId) {
                actions += R.string.menu_make_main_page to {
                    controller.makePageMain(current.activePageId)
                    showSnackbar(R.string.menu_make_main_page_done, null)
                }
            }
            if (!layoutLocked) {
                actions += R.string.widget_recovery to { showWidgetRecovery() }
                widgetHostManager.pending()?.let { pending ->
                    actions += R.string.widget_pending_cancel to {
                        lifecycleScope.launch { widgetHostManager.cancel(pending.token) }
                    }
                }
                if (current.pageIds.size in 1 until MAX_WORKSPACE_PAGES) {
                    actions += R.string.menu_add_workspace_page to { controller.createWorkspacePage() }
                }
                if (current.canRemoveActivePage) {
                    actions += R.string.menu_remove_empty_workspace_page to {
                        controller.removeEmptyWorkspacePage(current.activePageId)
                    }
                }
                if (current.pageIds.size > 2 && position > 0) {
                    actions += R.string.menu_reorder_workspace_page to {
                        schedulePageMenu { showReorderPageMenu(current, position) }
                    }
                }
            }
            return actions
        }
        val pageEpoch = controller.workspacePageEpoch
        val workspaceAlpha = workspace.alpha
        val workspaceTranslationY = workspace.translationY
        val location = IntArray(2)
        val emptyHintAlpha = emptyHint.alpha
        var addPagePreview = false
        var addPreviewAfter: Long? = null
        var pendingPage: Long? = null
        var creatingFrom: Set<Long>? = null
        lateinit var overview: HomeEditOverview
        val catalogSelectionEnabled = androidx.compose.runtime.mutableStateOf(false)
        fun currentCatalogPage(): Long? {
            if (homeEditOverview !== overview || !overview.isShowing || addPagePreview || pendingPage != null ||
                creatingFrom != null || effectiveLayoutLocked() || controller.workspaceRestoreInProgress ||
                controller.workspacePageEpoch != pageEpoch
            ) return null
            val actual = controller.state.value
            if (actual.isDragPagePreview || actual.activePageId !in actual.pageIds ||
                renderedState.isDragPagePreview || renderedState.activePageId != actual.activePageId ||
                renderedState.grid != actual.grid || renderedState.workspaceCells != actual.workspaceCells ||
                renderedState.reservedWorkspaceCellsMask != actual.reservedWorkspaceCellsMask
            ) return null
            return actual.activePageId
        }
        val catalogExpanded = androidx.compose.runtime.mutableStateOf(false)
        val catalogSnapshot = androidx.compose.runtime.mutableStateOf<WidgetCatalogSnapshot?>(null)
        val catalog = if (layoutLocked) null else {
            androidx.compose.ui.platform.ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@HomeActivity)
                setViewTreeSavedStateRegistryOwner(this@HomeActivity)
                setContent {
                    VesnaTheme(dark = appliedThemeMode.isDark(isSystemInDarkTheme()), palette = palette) {
                        WidgetCatalog(
                            providers = catalogSnapshot.value?.providers,
                            workRecovery = catalogSnapshot.value?.workRecovery,
                            expanded = catalogExpanded.value,
                            selectionEnabled = catalogSelectionEnabled.value,
                            onExpand = { catalogExpanded.value = true },
                            onLocalShortcut = local@{ kind, view ->
                                val pageId = currentCatalogPage() ?: return@local
                                beginCatalogShortcut(kind, view, pageId, pageEpoch)
                            },
                            onShortcut = shortcut@{ serial, activity ->
                                val targetPage = currentCatalogPage() ?: return@shortcut
                                homeEditOverview?.dismiss()
                                if (effectiveLayoutLocked()) showLockedWorkspaceSnackbar()
                                else startConfiguredShortcut(AppKey(activity.componentName.packageName, activity.componentName.className, serial), targetPage, activity)
                            },
                            onPick = pick@{ info ->
                                if (currentCatalogPage() == null) return@pick
                                homeEditOverview?.dismiss()
                                if (effectiveLayoutLocked()) showLockedWorkspaceSnackbar()
                                else placeWidget(info)
                            },
                        )
                    }
                }
            }
        }
        val packageRevision = graph.packageChangeMonitor.revision
        val catalogRevision = packageRevision.value
        fun displayOverviewPage(state: LauncherUiState) {
            if (homeEditOverview !== overview || !overview.isShowing) return
            val position = state.pageIds.indexOf(state.activePageId)
            if (state.isDragPagePreview || position < 0) {
                overview.dismiss()
                return
            }
            pendingPage?.let { if (it == state.activePageId || it !in state.pageIds) pendingPage = null }
            creatingFrom?.let { old ->
                if (state.activePageId !in old) {
                    creatingFrom = null
                    addPagePreview = false
                    addPreviewAfter = null
                }
            }
            if (addPagePreview && creatingFrom == null &&
                (addPreviewAfter != state.pageIds.lastOrNull() || addPreviewAfter != state.activePageId)) {
                addPagePreview = false
                addPreviewAfter = null
            }
            catalogSelectionEnabled.value = currentCatalogPage() != null
            val main = state.activePageId == state.mainPageId
            val busy = pendingPage != null || creatingFrom != null
            val label = if (addPagePreview) getString(R.string.menu_add_workspace_page) else getString(
                if (main) R.string.home_edit_main_page_position else R.string.workspace_page_position,
                position + 1, state.pageIds.size,
            )
            overview.showPage(
                label, main, addPagePreview, state.pageIds.size > 1 && !busy,
                !busy && (addPagePreview || position > 0),
                !busy && !addPagePreview && (position < state.pageIds.lastIndex ||
                    (!effectiveLayoutLocked() && state.pageIds.size < MAX_WORKSPACE_PAGES)),
                pageActionsFor(state).isNotEmpty() && !busy && !addPagePreview, creatingFrom != null,
            )
            workspace.alpha = if (addPagePreview) 0f else workspaceAlpha
            emptyHint.alpha = 0f
        }
        overview = HomeEditOverview(
            context = this,
            currentPage = getString(
                if (page.activePageId == controller.mainPageId()) R.string.home_edit_main_page_position else R.string.workspace_page_position,
                page.pageIds.indexOf(page.activePageId) + 1, page.pageIds.size,
            ),
            isMainPage = page.activePageId == controller.mainPageId(),
            onChoosePage = { schedulePageMenu { showPagePicker(menuAnchor) } },
            onWallpaper = if (layoutLocked) null else ::startWallpaperPicker,
            onSettings = {
                startActivity(Intent(this, dev.vladon.vesna.launcher.settings.SettingsActivity::class.java))
            },
            widgetCatalog = catalog,
            catalogExpanded = catalogExpanded,
            onPreviewLayout = { preview ->
                if (homeEditOverview === overview && workspace.height > 0) {
                    // The preview and the live grid are in different windows. Fit the grid
                    // between the page selector and the actions, including on short displays.
                    preview.getLocationOnScreen(location)
                    val center = location[1] + preview.height / 2f
                    (workspace.parent as View).getLocationOnScreen(location)
                    val gridHeight = (workspace.height - workspace.paddingTop - workspace.paddingBottom).coerceAtLeast(1)
                    val scale = minOf(0.82f, preview.height.toFloat() / gridHeight)
                    workspace.scaleX = scale
                    workspace.scaleY = scale
                    val gridCenter = workspace.paddingTop + gridHeight / 2f
                    workspace.translationY = center - location[1] - workspace.top -
                        workspace.pivotY - (gridCenter - workspace.pivotY) * scale
                }
            },
            onPageSwipe = swipe@{ forward ->
                if (pendingPage != null || creatingFrom != null) return@swipe
                val current = controller.state.value
                val position = current.pageIds.indexOf(current.activePageId)
                if (current.isDragPagePreview || position < 0) return@swipe
                if (addPagePreview) {
                    if (!forward) {
                        addPagePreview = false
                        addPreviewAfter = null
                        displayOverviewPage(current)
                    }
                    return@swipe
                }
                val target = current.pageIds.getOrNull(position + if (forward) 1 else -1)
                if (target != null) {
                    pendingPage = target
                    displayOverviewPage(current)
                    controller.selectWorkspacePage(target)
                } else if (forward && position == current.pageIds.lastIndex &&
                    !effectiveLayoutLocked() && current.pageIds.size < MAX_WORKSPACE_PAGES) {
                    addPagePreview = true
                    addPreviewAfter = current.activePageId
                    displayOverviewPage(current)
                }
            },
            onAddPage = add@{
                val current = controller.state.value
                if (!addPagePreview || pendingPage != null || creatingFrom != null || current.isDragPagePreview ||
                    effectiveLayoutLocked() || current.pageIds.size >= MAX_WORKSPACE_PAGES ||
                    current.activePageId != addPreviewAfter || current.pageIds.lastOrNull() != addPreviewAfter
                ) return@add
                val creationPages = current.pageIds.toSet()
                creatingFrom = creationPages
                displayOverviewPage(current)
                controller.createWorkspacePage { result ->
                    if (result == null) {
                        overview.lifecycleScope.launch {
                            if (homeEditOverview === overview && overview.isShowing && creatingFrom === creationPages) {
                                creatingFrom = null
                                displayOverviewPage(controller.state.value)
                            }
                        }
                    }
                }
            },
            onMore = { anchor ->
                val pageActions = pageActionsFor(controller.state.value)
                if (pageActions.isNotEmpty()) {
                    val popup = VesnaPopupMenu(anchor)
                    for ((label, action) in pageActions) {
                        popup.add(label) {
                            homeEditOverview?.dismiss()
                            action()
                        }
                    }
                    showPopup(popup)
                }
            },
        )
        val dockAlpha = dockArea.alpha
        val controlsVisibility = homeControls.visibility
        homeEditOverview = overview
        homeContent.invalidate()
        updateLegacyProfileWatch()
        refreshOverviewCatalogSelection = { catalogSelectionEnabled.value = currentCatalogPage() != null }
        overview.setOnDismissListener {
            catalog?.disposeComposition()
            if (homeEditOverview === overview) {
                homeEditOverview = null
                homeContent.invalidate()
                updateLegacyProfileWatch()
                refreshOverviewCatalogSelection = null
                dockArea.alpha = dockAlpha
                homeControls.visibility = controlsVisibility
                workspace.scaleX = 1f
                workspace.scaleY = 1f
                workspace.translationY = workspaceTranslationY
                workspace.alpha = workspaceAlpha
                emptyHint.alpha = emptyHintAlpha
            }
        }
        overview.show()
        if (!overview.isShowing) return
        displayOverviewPage(controller.state.value)
        overview.lifecycleScope.launch {
            controller.state.distinctUntilChanged { old, new ->
                old.pageIds == new.pageIds &&
                    old.activePageId == new.activePageId &&
                    old.mainPageId == new.mainPageId &&
                    old.canRemoveActivePage == new.canRemoveActivePage &&
                    old.isDragPagePreview == new.isDragPagePreview
            }.collect { displayOverviewPage(it) }
        }
        overview.lifecycleScope.launch {
            controller.workspacePageGestureState.first { it.restoreInProgress || it.epoch != pageEpoch }
            overview.dismiss()
        }
        if (catalog != null) {
            overview.lifecycleScope.launch {
                launch {
                    packageRevision.first { it != catalogRevision }
                    overview.dismiss()
                }
                val snapshot = withContext(Dispatchers.IO) {
                    loadWidgetCatalogSnapshot(applicationContext) { serial, paused -> recoverWidgetWorkProfile(overview, serial, paused) }
                }
                if (homeEditOverview !== overview ||
                    !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                    controller.workspaceRestoreInProgress || controller.workspacePageEpoch != pageEpoch ||
                    packageRevision.value != catalogRevision ||
                    controller.state.value.isDragPagePreview ||
                    controller.state.value.activePageId !in controller.state.value.pageIds ||
                    effectiveLayoutLocked()
                ) {
                    overview.dismiss()
                    return@launch
                }
                if (overview.acceptCatalogProfiles(
                        snapshot.profiles,
                        snapshot.providers.mapTo(mutableSetOf()) { it.userSerial },
                    )
                ) {
                    catalogSnapshot.value = snapshot.copy(providers = snapshot.providers.map { provider ->
                        if (provider.widgets.isEmpty()) provider else provider.copy(
                            widgets = sizedWidgets(provider.widgets),
                        )
                    })
                }
            }
        }
        dockArea.alpha = 0f
        homeControls.visibility = View.INVISIBLE
    }

    private fun showReorderPageMenu(page: LauncherUiState, position: Int) {
        if (layoutLocked || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !workspace.isShown) return

        val popup = VesnaPopupMenu(menuAnchor)
        for (index in 1..page.pageIds.lastIndex) {
            if (index == position) continue
            val number = index + 1
            popup.add(getString(R.string.reorder_page_position, number)) {
                controller.reorderWorkspacePage(page.activePageId, index, page.pageIds)
            }
        }
        showPopup(popup)
    }

    private fun startWallpaperPicker() {
        val intent = Intent.createChooser(
            Intent(Intent.ACTION_SET_WALLPAPER),
            getString(R.string.menu_wallpaper),
        )
        startActivity(intent)
    }
}
