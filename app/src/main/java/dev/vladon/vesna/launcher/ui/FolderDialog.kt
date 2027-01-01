package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.PopupWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.doOnNextLayout
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.notifications.addBadgeNotifications
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.FolderMode
import dev.vladon.vesna.launcher.settings.FolderPreferences
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MAX_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.settings.accentToneDifference
import dev.vladon.vesna.launcher.settings.readableStyleColor
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.LauncherUiState

internal fun folderHintColor(style: SurfaceStyle, textColor: Int, surfaceColor: Int): Int {
    val background = surfaceColor or 0xFF000000.toInt()
    val minimumAlpha = ColorUtils.calculateMinimumAlpha(
        textColor,
        background,
        style.minimumTextContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST) / 10f,
    )
    if (minimumAlpha < 0) return textColor
    if (accentToneDifference(textColor, background) < style.minimumTextToneDifference) return textColor
    var low = maxOf(128, minimumAlpha)
    var high = 255
    while (low < high) {
        val mid = (low + high) / 2
        val composite = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(textColor, mid), background)
        if (accentToneDifference(composite, background) >= style.minimumTextToneDifference) {
            high = mid
        } else {
            low = mid + 1
        }
    }
    return ColorUtils.compositeColors(ColorUtils.setAlphaComponent(textColor, low), background)
}

/**
 * Opens a folder: shows its member apps in a grid. Members launch on tap; a
 * long-press offers removal back to the workspace. The folder can be renamed and
 * its apps selected or sorted. [update] is called by the owner whenever launcher state emits.
 *
 * A drag stays in the folder while pointing at the panel. Leaving the panel
 * reveals Home for the rest of that gesture, using the same attached window.
 */
internal class FolderDialog(
    context: Context,
    private val folder: Folder,
    private var pendingMemberFocus: Long?,
    private val onLaunch: (LauncherApp) -> Unit,
    private val onAppInfo: (LauncherApp) -> Unit,
    private val onAddAppActions: (VesnaPopupMenu, LauncherApp) -> Unit,
    private val onPrepareItemMenu: (FolderPin, View, ((() -> Unit)?) -> Unit) -> Unit,
    private val onRemoveFromFolder: (Long) -> Unit,
    private val onEditMember: (FolderPin) -> Unit,
    private val onMemberSwipe: (FolderPin, Boolean) -> Unit,
    private val onRename: () -> Unit,
    private val onSelectApps: () -> Unit,
    private val onSort: () -> Unit,
    private val onShowPopup: (VesnaPopupMenu) -> Unit,
    private val onDismissed: () -> Unit,
    private val onMemberDragStarted: (FolderPin) -> Boolean,
    private val onMemberDragMoved: (Float, Float) -> Unit,
    private val onMemberDragFinished: (Float, Float, Boolean) -> Boolean,
    private val onMemberReordered: (Long) -> Boolean,
) {

    private val host = ComposeView(context)
    private val snackbar = SnackbarHostState()
    private val list = LayoutInflater.from(context).inflate(R.layout.dialog_folder, null) as FolderGridView
    private val appNames = GridAppNames(list)
    private val adapter = FolderContentsAdapter(
        onItemClick = { app -> if (!awaitingMemberDrop && currentMembers.any { it.app.key == app.key }) onLaunch(app) },
        onItemOptions = ::showItemMenu,
        onItemHold = { pin, anchor -> list.onMemberHold(pin, anchor) },
        onItemSwipe = ::performMemberSwipe,
    )
    private var currentTitle by mutableStateOf(folder.title)
    private var currentFolder = folder
    private var dockFolderIndex = -1
    internal var actionsPopup: PopupWindow? = null
        private set
    private var currentMembers by mutableStateOf<List<FolderPin>>(emptyList())
    private var memberHeaderHeight = 0
    private val layoutLockedState = mutableStateOf(false)
    private val preferences = FolderPreferences(context)
    private var appearance by mutableStateOf(preferences.snapshot())
    private var appearanceRevision by mutableStateOf(0)
    private var globalAppNames = true
    private var homeParent: ViewGroup? = null
    private val hiddenHomeChildren = LinkedHashMap<View, Int>()
    private var homeChildren: List<View> = emptyList()

    /** The Compose dialog's own window, found lazily from the grid's parents. */
    internal var memberWindow: Window? = null
        private set
    private val panelLocation = IntArray(2)
    private var memberSurfaceHidden = false
    private data class SystemBarStyle(
        val lightStatus: Boolean,
        val lightNavigation: Boolean,
        val statusColor: Int,
        val navigationColor: Int,
        val drawsBackgrounds: Boolean,
        val statusContrast: Boolean,
        val navigationContrast: Boolean,
    )
    private var systemBarStyle: SystemBarStyle? = null
    private var appliedDecorFits: Boolean? = null
    private var appliedWindowBackground: Int? = null
    private var awaitingMemberDrop = false

    var layoutLocked: Boolean
        get() = layoutLockedState.value
        set(value) {
            if (layoutLockedState.value == value) return
            layoutLockedState.value = value
            if (value) {
                list.cancelMemberDrag()
                memberWindow?.let {
                    WindowCompat.getInsetsController(it, it.decorView).hide(WindowInsetsCompat.Type.ime())
                }
            }
        }

    internal var showAppNames: Boolean
        get() = globalAppNames
        set(value) {
            globalAppNames = value
            appNames.visible = value && appearance.showLabels
        }

    init {
        list.setHorizontalPaging(appearance.horizontalPaging)
        list.adapter = adapter
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            adapter.positionAttachedRowContents(list)
        }
        list.isMemberDragAllowed = { !layoutLocked }
        list.isMemberInputLocked = { awaitingMemberDrop }
        list.onMemberHoldOptions = ::showItemMenu
        list.onMemberSwipe = ::performMemberSwipe
        list.onMemberDragStarted = onMemberDragStarted
        list.onMemberDragMoved = { x, y ->
            if (!memberSurfaceHidden && isOverFolder(x, y)) {
                list.previewReorder(x, y)
            } else {
                list.clearReorderPreview()
                hideMemberSurface()
                onMemberDragMoved(x, y)
            }
        }
        list.onMemberDragFinished = { x, y, cancelled ->
            list.clearReorderPreview()
            if (!cancelled && !memberSurfaceHidden && isOverFolder(x, y)) {
                val targetId = list.reorderTargetAt(x, y)
                awaitingMemberDrop = if (targetId != null) onMemberReordered(targetId)
                    else onMemberDragFinished(x, y, true)
            } else {
                awaitingMemberDrop = onMemberDragFinished(x, y, cancelled)
                if (awaitingMemberDrop) {
                    hideMemberSurface()
                    memberWindow?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                } else {
                    restoreMemberSurface()
                }
            }
        }
    }

    fun show(parent: ViewGroup, themeMode: ThemeMode, palette: LauncherPalette, anchor: View? = null) {
        homeParent = parent
        homeChildren = (0 until parent.childCount).map(parent::getChildAt)
        refreshAppearance()
        host.setContent {
            val revision = appearanceRevision
            val iconPercent = remember(revision) { adapter.iconPercent }
            val context = host.context
            val style = remember(revision) { SurfaceStylePreferences(context).get(StyleSurface.FOLDER) }
            val surfaceColor = context.paletteFolderSurface(style)
            val textColor = context.paletteFolderForeground(style, surfaceColor)
            val hintColor = folderHintColor(style, textColor, surfaceColor)
            val defaultOptionsColor = textColor
            val optionsColor = style.accent?.let { readableStyleColor(style.effectiveAccent(it, surfaceColor), surfaceColor) }
                ?: style.readableText(style.effectiveAccent(defaultOptionsColor, surfaceColor), surfaceColor)
            val immersive = appearance.mode == FolderMode.IMMERSIVE
            VesnaTheme(dark = AppearancePreferences(context).resolveTheme(themeMode).isDark(isSystemInDarkTheme()), palette = palette) {
                Dialog(
                    onDismissRequest = {
                        val window = memberWindow
                        if (window != null && ViewCompat.getRootWindowInsets(window.decorView)
                                ?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
                            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
                        } else if (!list.cancelMemberDrag()) dismiss()
                    },
                    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !immersive),
                ) {
                    val dialogView = LocalView.current
                    val density = LocalDensity.current
                    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
                    val availableWidth = if (parent.width > 0) with(density) { parent.width.toDp() } else screenWidth
                    val panelWidthLimit = (availableWidth - if (immersive) 48.dp else 16.dp).coerceAtLeast(1.dp)
                    val baseArtwork = context.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                    val scaledArtwork = with(density) { (baseArtwork * (iconPercent / 100f) + 0.5f).toInt().toDp() }
                    val labelCellWidth = remember(revision, currentMembers, density) { with(density) { adapter.measurePreferredCellWidth(list, currentMembers).toDp().coerceAtMost(112.dp) } }
                    val windowCellWidth = maxOf(
                        48.dp,
                        labelCellWidth,
                        dimensionResource(R.dimen.folder_grid_cell_extra_width) + scaledArtwork + dimensionResource(R.dimen.app_icon_tile_padding) * 2 * (iconPercent / 100f),
                    )
                    val columns = if (immersive) minOf(appearance.columns, (panelWidthLimit / 48.dp).toInt().coerceAtLeast(1)) else {
                        val limit = (panelWidthLimit / windowCellWidth).toInt().coerceIn(1, MAX_APP_GRID_COLUMNS)
                        var candidate = 1
                        while (candidate < limit && candidate * candidate < currentMembers.size) candidate++
                        candidate
                    }
                    val panelWidth = if (immersive) panelWidthLimit else (windowCellWidth * columns).coerceAtLeast(48.dp * 2).coerceAtMost(panelWidthLimit)
                    var panelSize by remember { mutableStateOf(IntSize.Zero) }
                    DisposableEffect(dialogView, anchor, parent, immersive) {
                        val listener = ViewTreeObserver.OnGlobalLayoutListener {
                            if (!immersive && panelSize != IntSize.Zero) {
                                currentAnchor(parent, anchor)?.let { positionPanel(dialogView, it, panelSize) }
                            }
                        }
                        parent.viewTreeObserver.addOnGlobalLayoutListener(listener)
                        onDispose {
                            if (parent.viewTreeObserver.isAlive) parent.viewTreeObserver.removeOnGlobalLayoutListener(listener)
                        }
                    }
                    SideEffect {
                        applyHomeVisibility(immersive && !memberSurfaceHidden)
                        findMemberWindow(dialogView)?.let { window ->
                            if (memberWindow !== window) {
                                memberWindow = window
                                val bars = WindowCompat.getInsetsController(window, window.decorView)
                                systemBarStyle = SystemBarStyle(
                                    lightStatus = bars.isAppearanceLightStatusBars,
                                    lightNavigation = bars.isAppearanceLightNavigationBars,
                                    statusColor = window.statusBarColor,
                                    navigationColor = window.navigationBarColor,
                                    drawsBackgrounds = (window.attributes.flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) != 0,
                                    statusContrast = Build.VERSION.SDK_INT >= 29 && window.isStatusBarContrastEnforced,
                                    navigationContrast = Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced,
                                )
                                appliedDecorFits = null
                                appliedWindowBackground = null
                            }

                            val fits = !immersive
                            if (appliedDecorFits != fits) {
                                WindowCompat.setDecorFitsSystemWindows(window, fits)
                                appliedDecorFits = fits
                            }
                            val noCard = immersive && !appearance.cardBackground
                            val windowBackground = if (noCard) surfaceColor else android.graphics.Color.TRANSPARENT
                            if (appliedWindowBackground != windowBackground) {
                                window.setBackgroundDrawable(ColorDrawable(windowBackground))
                                appliedWindowBackground = windowBackground
                            }
                            val originalBars = requireNotNull(systemBarStyle)
                            val statusColor = if (noCard) android.graphics.Color.TRANSPARENT else originalBars.statusColor
                            val navigationColor = if (noCard) android.graphics.Color.TRANSPARENT else originalBars.navigationColor
                            if (window.statusBarColor != statusColor) window.statusBarColor = statusColor
                            if (window.navigationBarColor != navigationColor) window.navigationBarColor = navigationColor
                            if (Build.VERSION.SDK_INT >= 29) {
                                val statusContrast = !noCard && originalBars.statusContrast
                                val navigationContrast = !noCard && originalBars.navigationContrast
                                if (window.isStatusBarContrastEnforced != statusContrast) window.isStatusBarContrastEnforced = statusContrast
                                if (window.isNavigationBarContrastEnforced != navigationContrast) window.isNavigationBarContrastEnforced = navigationContrast
                            }

                            val layoutFlags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                                WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
                            val mask = WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER or
                                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or layoutFlags
                            val dim = !noCard && !memberSurfaceHidden
                            val flags = (if (immersive) layoutFlags else 0) or
                                (if (dim) WindowManager.LayoutParams.FLAG_DIM_BEHIND else 0) or
                                (if (noCard || originalBars.drawsBackgrounds) WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS else 0)
                            if ((window.attributes.flags and mask) != flags) window.setFlags(flags, mask)
                            if (dim && window.attributes.dimAmount != .32f) window.setDimAmount(.32f)

                            val bars = WindowCompat.getInsetsController(window, window.decorView)
                            val lightStatus = if (noCard) ColorUtils.calculateLuminance(surfaceColor) > .5 else originalBars.lightStatus
                            val lightNavigation = if (noCard) lightStatus else originalBars.lightNavigation
                            if (bars.isAppearanceLightStatusBars != lightStatus) bars.isAppearanceLightStatusBars = lightStatus
                            if (bars.isAppearanceLightNavigationBars != lightNavigation) bars.isAppearanceLightNavigationBars = lightNavigation

                            val width = if (immersive) ViewGroup.LayoutParams.MATCH_PARENT else with(density) { panelWidth.roundToPx() }
                            val height = if (immersive) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
                            val attrs = window.attributes
                            var changed = false
                            if (attrs.width != width) { attrs.width = width; changed = true }
                            if (attrs.height != height) { attrs.height = height; changed = true }
                            if (immersive && (attrs.gravity != Gravity.CENTER || attrs.x != 0 || attrs.y != 0)) {
                                attrs.gravity = Gravity.CENTER
                                attrs.x = 0
                                attrs.y = 0
                                changed = true
                            }
                            if (Build.VERSION.SDK_INT >= 28) {
                                val cutout = if (!immersive) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                                    else if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                                if (attrs.layoutInDisplayCutoutMode != cutout) {
                                    attrs.layoutInDisplayCutoutMode = cutout
                                    changed = true
                                }
                            }
                            if (Build.VERSION.SDK_INT >= 30) {
                                val types = if (immersive) 0 else WindowInsets.Type.systemBars()
                                val sides = if (immersive) 0 else WindowInsets.Side.all()
                                if (attrs.fitInsetsTypes != types) { attrs.fitInsetsTypes = types; changed = true }
                                if (attrs.fitInsetsSides != sides) { attrs.fitInsetsSides = sides; changed = true }
                            }
                            if (changed) window.attributes = attrs
                        }
                    }
                    val rootModifier = if (immersive) {
                        Modifier.fillMaxSize()
                            .background(if (appearance.cardBackground) Color.Transparent else Color(surfaceColor))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (!list.cancelMemberDrag()) dismiss() }
                    } else Modifier
                    BoxWithConstraints(rootModifier, contentAlignment = if (immersive && appearance.alignBottom) Alignment.BottomCenter else Alignment.Center) {
                        val rows = if (immersive) appearance.rows else ((currentMembers.size.coerceAtLeast(1) - 1) / columns + 1).coerceIn(1, FolderPageLayoutManager.MAX_PAGE_ROWS)
                        val rowHeight = remember(revision, panelWidth, columns, currentMembers, density) {
                            val cellWidth = (with(density) { panelWidth.roundToPx() } - list.paddingLeft - list.paddingRight)
                                .coerceAtLeast(columns) / columns
                            adapter.measureRowHeight(list, cellWidth, currentMembers)
                        }
                        val desiredGridHeight = with(density) {
                            (list.paddingTop + list.paddingBottom + rowHeight * rows +
                                if (!immersive) 10.dp.roundToPx() * (rows - 1) else 0).toDp()
                        }
                        val hint = stringResource(R.string.folder_edit_name_hint)
                        val title = currentTitle.ifEmpty { hint }
                        val titleStyle = (if (immersive) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.labelLarge).copy(
                            fontWeight = if (immersive) FontWeight.Bold else FontWeight.Medium,
                            fontSize = if (immersive) 24.sp else 14.sp,
                        )
                        val headerStartPadding = if (immersive) 0.dp else
                            32.dp.coerceAtMost((panelWidth - 48.dp * 2).coerceAtLeast(0.dp))
                        val titleWidth = (panelWidth - headerStartPadding -
                            (if (layoutLocked) 32.dp else 48.dp)).coerceAtLeast(1.dp)
                        val textMeasurer = rememberTextMeasurer()
                        val titleHeight = if (appearance.showName) {
                            textMeasurer.measure(
                                text = title,
                                style = titleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                constraints = Constraints(maxWidth = with(density) { titleWidth.roundToPx() }),
                            ).size.height
                        } else 0
                        val headerHeight = with(density) { maxOf(48.dp.roundToPx(), titleHeight).toDp() }
                        val contentRoom = (maxHeight - headerHeight - if (immersive) 16.dp else 0.dp).coerceAtLeast(1.dp)
                        val bottomPadding = if (immersive && appearance.alignBottom) {
                            96.dp.coerceAtMost((contentRoom - desiredGridHeight).coerceAtLeast(0.dp))
                        } else 0.dp
                        val gridHeight = desiredGridHeight.coerceAtMost((contentRoom - bottomPadding).coerceAtLeast(1.dp))
                        val contentModifier = Modifier.width(panelWidth)
                            .then(if (immersive && appearance.alignBottom) Modifier.padding(bottom = bottomPadding) else Modifier)
                            .onSizeChanged { size ->
                                panelSize = size
                                if (!immersive) currentAnchor(parent, anchor)?.doOnLayout { positionPanel(dialogView, it, size) }
                            }
                        if (immersive) {
                            Column(contentModifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }) {
                                FolderHeader(
                                    color = textColor,
                                    hintColor = hintColor,
                                    optionsColor = optionsColor,
                                    backingColor = if (appearance.cardBackground) surfaceColor else null,
                                    large = true,
                                    height = headerHeight,
                                    startPadding = headerStartPadding,
                                )
                                Surface(
                                    modifier = Modifier.fillMaxWidth().height(gridHeight),
                                    shape = RoundedCornerShape(if (appearance.cardBackground) appearance.cornerRadius.dp else 0.dp),
                                    color = if (appearance.cardBackground) Color(surfaceColor) else Color.Transparent,
                                    contentColor = Color(textColor),
                                ) {
                                    FolderMembers(columns, rowHeight, gridHeight)
                                }
                            }
                        } else {
                            Surface(
                                modifier = contentModifier,
                                shape = RoundedCornerShape(appearance.cornerRadius.dp),
                                color = Color(surfaceColor),
                                contentColor = Color(textColor),
                                shadowElevation = if (appearance.shadow) 8.dp else 0.dp,
                            ) {
                                Box {
                                    Column {
                                        FolderMembers(columns, rowHeight, gridHeight)
                                        FolderHeader(textColor, hintColor, optionsColor, large = false, height = headerHeight, startPadding = headerStartPadding)
                                    }
                                    SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
                                }
                            }
                        }
                        if (immersive) SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        parent.addView(host, 0, 0)
    }

    @Composable
    private fun FolderMembers(columns: Int, rowHeight: Int, height: androidx.compose.ui.unit.Dp) {
        AndroidView(
            factory = { list },
            update = { grid ->
                grid.setViewport(columns, rowHeight)
            },
            modifier = Modifier.fillMaxWidth().height(height).clipToBounds(),
        )
    }

    @Composable
    private fun FolderHeader(color: Int, hintColor: Int, optionsColor: Int, large: Boolean, height: androidx.compose.ui.unit.Dp, startPadding: androidx.compose.ui.unit.Dp, backingColor: Int? = null) {
        val hint = stringResource(R.string.folder_edit_name_hint)
        Row(
            Modifier.fillMaxWidth().height(height).onSizeChanged { memberHeaderHeight = it.height }
                .then(if (backingColor != null) Modifier.background(Color(backingColor), RoundedCornerShape(12.dp)) else Modifier)
                .padding(start = startPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .padding(end = if (layoutLocked) 32.dp else 0.dp)
                    .then(if (!layoutLocked && appearance.showName) Modifier.vesnaFocusRing(radius = 4.dp)
                        .clickable(role = Role.Button) { requestRename() } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (appearance.showName) {
                    Text(
                        text = currentTitle.ifEmpty { hint },
                        color = Color(if (currentTitle.isEmpty()) hintColor else color),
                        style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.labelLarge,
                        fontWeight = if (large) FontWeight.Bold else FontWeight.Medium,
                        fontSize = if (large) 24.sp else 14.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!layoutLocked) {
                AndroidView(
                    factory = { ctx ->
                        ImageButton(ctx, null, android.R.attr.borderlessButtonStyle).apply {
                            setImageResource(R.drawable.ic_popup_more)
                            scaleType = ImageView.ScaleType.CENTER
                            contentDescription = ctx.getText(R.string.folder_options)
                            tooltipText = contentDescription
                            isFocusable = true
                            setPaddingRelative((10 * resources.displayMetrics.density + 0.5f).toInt(), 0, 0, 0)
                            setOnClickListener { showFolderActions(this) }
                        }
                    },
                    update = { it.setColorFilter(optionsColor) },
                    modifier = Modifier.size(48.dp),
                )
            }
        }
    }

    fun refreshAppearance() {
        appearance = preferences.snapshot()
        list.setHorizontalPaging(appearance.horizontalPaging)
        appNames.visible = globalAppNames && appearance.showLabels
        adapter.appearance = appearance
        adapter.iconPercent = if (appearance.matchDesktopSize) WorkspacePreferences(host.context).iconScalePercent else appearance.iconPercent
        val style = SurfaceStylePreferences(host.context).get(StyleSurface.FOLDER)
        val surfaceColor = host.context.paletteFolderSurface(style)
        adapter.labelColor = host.context.paletteFolderForeground(style, surfaceColor)
        adapter.notifyDataSetChanged()
        appearanceRevision++
    }

    private fun applyHomeVisibility(hidden: Boolean) {
        val parent = homeParent ?: return
        if (hidden) {
            for (child in homeChildren) {
                if (child.parent === parent && child !in hiddenHomeChildren) {
                    hiddenHomeChildren[child] = child.visibility
                    child.visibility = View.INVISIBLE
                }
            }
        } else {
            for ((child, visibility) in hiddenHomeChildren) {
                if (child.parent === parent && child.visibility == View.INVISIBLE) child.visibility = visibility
            }
            hiddenHomeChildren.clear()
        }
    }

    private fun currentAnchor(parent: ViewGroup, original: View?): View? {
        val resolved = if (currentFolder.pageId == null) {
            parent.findViewById<DockView>(R.id.dock)?.childAtPin(dockFolderIndex)
        } else {
            val workspace = parent.findViewById<WorkspaceView>(R.id.workspace)
            val content = workspace?.contentAt(currentFolder.cellIndex)
            if (content is dev.vladon.vesna.launcher.workspace.CellContent.FolderCell && content.folder.id == folder.id) {
                workspace.findChildForCell(currentFolder.cellIndex)
            } else {
                null
            }
        }
        return (resolved ?: original)?.takeIf { it.isAttachedToWindow && it.isShown }
    }

    private fun positionPanel(dialogView: View, anchor: View, size: IntSize) {
        val window = findMemberWindow(dialogView) ?: return
        if (!anchor.isAttachedToWindow || !anchor.isShown) return
        val frame = Rect()
        anchor.getWindowVisibleDisplayFrame(frame)
        val insets = ViewCompat.getRootWindowInsets(anchor)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        if (insets != null) {
            val root = anchor.rootView
            // An edge-to-edge host's visible frame can include a landscape cutout excluded from the floating dialog's gravity frame.
            root.getLocationOnScreen(panelLocation)
            if (!frame.intersect(
                    panelLocation[0] + insets.left,
                    panelLocation[1] + insets.top,
                    panelLocation[0] + root.width - insets.right,
                    panelLocation[1] + root.height - insets.bottom,
                )) return
        }
        val target = if (currentFolder.pageId == null) anchor.popupArtworkAnchor() else anchor
        target.getLocationOnScreen(panelLocation)
        val margin = (8 * anchor.resources.displayMetrics.density + 0.5f).toInt()
        val x = (panelLocation[0] + target.width / 2 - size.width / 2)
            .coerceIn(frame.left + margin, (frame.right - margin - size.width).coerceAtLeast(frame.left + margin)) - frame.left
        val y = (panelLocation[1] + target.height / 2 - size.height / 2)
            .coerceIn(frame.top + margin, (frame.bottom - margin - size.height).coerceAtLeast(frame.top + margin)) - frame.top
        // LEFT keeps this positioning in physical screen coordinates, including in RTL.
        val gravity = Gravity.TOP or Gravity.LEFT
        if (window.attributes.x != x || window.attributes.y != y || window.attributes.gravity != gravity) {
            window.attributes = window.attributes.apply {
                this.gravity = gravity
                this.x = x
                this.y = y
            }
        }
    }

    /** Closes the dialog (for example when the folder dissolved). */
    fun dismiss() {
        removeSurface(true)
    }

    internal fun suspendForProfileRefresh() {
        removeSurface(false)
    }

    private fun removeSurface(notifyOwner: Boolean) {
        actionsPopup?.dismiss()
        // End member motion silently: callbacks must not outlive the window,
        // and the owner tears its own armed drag down through [onDismissed].
        awaitingMemberDrop = false
        list.clearMemberDrag()
        applyHomeVisibility(false)
        homeParent = null
        homeChildren = emptyList()
        val parent = host.parent as? ViewGroup ?: return
        parent.removeView(host)
        if (notifyOwner) onDismissed()
    }

    /**
     * Resolves a queued member drop: [placed] closes the dialog on the accepted
     * placement; false restores the hidden surface, the same window and focus.
     * No-op once the dialog is gone.
     */
    fun finishMemberDrop(placed: Boolean) {
        if (!awaitingMemberDrop) return
        if (placed) {
            dismiss()
            return
        }
        if (host.parent == null) {
            // Dismissed while the drop resolved; the window no longer exists.
            awaitingMemberDrop = false
            return
        }
        restoreMemberSurface()
    }

    fun finishMemberReorder() {
        awaitingMemberDrop = false
    }

    /** Cancels an armed or active member drag (for example the owner's onStop). */
    fun cancelMemberDrag() {
        list.cancelMemberDrag()
    }

    suspend fun showSnackbar(message: String) {
        snackbar.showSnackbar(message)
    }

    fun update(state: LauncherUiState) {
        val folder = state.folders[folder.id] ?: return dismiss()
        currentFolder = folder
        dockFolderIndex = state.dock.entries.indexOfFirst { (it as? DockEntry.Folder)?.folder?.id == folder.id }
        currentTitle = folder.title
        val members = state.folderContents[folder.id].orEmpty()
        currentMembers = members
        if (pendingMemberFocus == null) {
            adapter.submitList(members)
        } else {
            // A newer submission may skip this callback; keep the target until a list commits.
            adapter.submitList(members) { list.doOnLayout { restoreMemberFocus() } }
        }
    }

    internal fun refreshNotificationDots() {
        for (index in 0 until list.childCount) {
            val child = list.getChildAt(index)
            if (child is AppIconView) {
                val position = list.getChildAdapterPosition(child)
                adapter.currentList.getOrNull(position)?.let { child.refreshNotificationBadge(it.app.key) }
            }
        }
    }

    fun focusMember(id: Long) { pendingMemberFocus = id; restoreMemberFocus() }

    fun focusedMemberId(): Long? {
        val focused = list.focusedChild ?: return null
        return adapter.currentList.getOrNull(list.getChildAdapterPosition(focused))?.id
    }

    private fun restoreMemberFocus() {
        val memberId = pendingMemberFocus ?: return
        pendingMemberFocus = null
        val position = adapter.currentList.indexOfFirst { it.id == memberId }
        if (position < 0) return
        val tile = list.findViewHolderForAdapterPosition(position)?.itemView
        if (tile != null) {
            tile.requestFocus()
        } else {
            list.scrollToPosition(position)
            list.doOnNextLayout {
                val currentPosition = adapter.currentList.indexOfFirst { it.id == memberId }
                if (currentPosition >= 0) {
                    list.findViewHolderForAdapterPosition(currentPosition)?.itemView?.requestFocus()
                }
            }
        }
    }

    private fun requestRename() {
        if (!layoutLocked && !awaitingMemberDrop && host.parent != null) onRename()
    }

    internal fun memberAnchorCurrent(pin: FolderPin, anchor: View): Boolean {
        if (awaitingMemberDrop || !anchor.isAttachedToWindow || !anchor.isShown) return false
        val bound = adapter.currentList.getOrNull(list.getChildAdapterPosition(anchor)) ?: return false
        return bound.id == pin.id && bound.app.key == pin.app.key
    }

    private fun performMemberSwipe(pin: FolderPin, down: Boolean) {
        if (!awaitingMemberDrop && currentMembers.any {
                it.id == pin.id && it.app.key == pin.app.key &&
                    if (down) it.swipeDownTarget == pin.swipeDownTarget else it.swipeTarget == pin.swipeTarget
            }) onMemberSwipe(pin, down)
    }

    private fun showFolderActions(anchor: View) {
        if (layoutLocked || awaitingMemberDrop) return
        actionsPopup?.dismiss()
        actionsPopup = showFolderActionsMenu(anchor, onSelectApps, onSort, onRename = ::requestRename) { actionsPopup = null }
    }

    private fun showItemMenu(boundPin: FolderPin, anchor: View) {
        if (awaitingMemberDrop) return
        val pin = currentMembers.firstOrNull { it.id == boundPin.id && it.app.key == boundPin.app.key } ?: return
        if (pin.app.key.userSerial !in dev.vladon.vesna.launcher.data.drawerProfileAccess(
                anchor.context, setOf(pin.app.key.userSerial),
            ).availableSerials) return
        actionsPopup?.dismiss()
        onPrepareItemMenu(pin, anchor) { showWidgets ->
            val popup = VesnaPopupMenu(anchor, iconPalette = true)
            popup.addBadgeNotifications(pin.app.key) { onLaunch(pin.app) }
            if (!layoutLocked) popup.add(R.string.menu_remove, icon = R.drawable.ic_popup_remove) { onRemoveFromFolder(pin.id) }
            if (!layoutLocked && showWidgets != null) {
                popup.add(R.string.home_edit_widgets, icon = R.drawable.ic_home_edit_widgets, onClick = showWidgets)
            }
            popup.add(R.string.menu_app_info, icon = R.drawable.ic_popup_info) { onAppInfo(pin.app) }
            if (!layoutLocked) {
                val label = if (pin.app.key.shortcutId == null && pin.app.key.legacyId == null) R.string.icon_swipe_edit else R.string.menu_edit_name
                popup.add(label, icon = R.drawable.ic_folder_edit) { onEditMember(pin) }
            }
            onAddAppActions(popup, pin.app)
            onShowPopup(popup)
        }
    }

    private fun isOverFolder(rawX: Float, rawY: Float): Boolean {
        if (appearance.mode == FolderMode.IMMERSIVE) {
            list.getLocationOnScreen(panelLocation)
            return rawX >= panelLocation[0] && rawX < panelLocation[0] + list.width &&
                rawY >= panelLocation[1] - memberHeaderHeight && rawY < panelLocation[1] + list.height
        }
        val window = memberWindow ?: findMemberWindow(list)?.also { memberWindow = it } ?: return false
        val decor = window.decorView
        decor.getLocationOnScreen(panelLocation)
        val x = rawX - panelLocation[0]
        val y = rawY - panelLocation[1]
        return x >= 0 && x < decor.width && y >= 0 && y < decor.height
    }

    /**
     * Hides the decor with alpha while retaining the same window and pointer stream.
     */
    private fun hideMemberSurface() {
        if (memberSurfaceHidden) return
        val window = memberWindow ?: findMemberWindow(list)?.also { memberWindow = it } ?: return
        memberSurfaceHidden = true
        applyHomeVisibility(false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.decorView.alpha = 0f
    }

    /** Restores the hidden surface without losing the window or its focus. */
    private fun restoreMemberSurface() {
        awaitingMemberDrop = false
        if (!memberSurfaceHidden) return
        val window = memberWindow ?: return
        memberSurfaceHidden = false
        applyHomeVisibility(appearance.mode == FolderMode.IMMERSIVE)
        if (appearance.mode != FolderMode.IMMERSIVE || appearance.cardBackground) {
            window.setDimAmount(.32f)
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        window.decorView.alpha = 1f
        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    }

    private fun findMemberWindow(view: View): Window? {
        var candidate: View? = view
        while (candidate != null) {
            if (candidate is DialogWindowProvider) return candidate.window
            candidate = candidate.parent as? View
        }
        return null
    }
}

