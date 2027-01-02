package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.notifications.BadgePosition
import dev.vladon.vesna.launcher.notifications.BadgeSize
import dev.vladon.vesna.launcher.notifications.BadgeStyle
import dev.vladon.vesna.launcher.notifications.NotificationBadgeDrawable
import dev.vladon.vesna.launcher.notifications.NotificationBadges
import dev.vladon.vesna.launcher.platform.IconPackInfo
import dev.vladon.vesna.launcher.search.searchKey
import dev.vladon.vesna.launcher.ui.VesnaFocusRingOutset
import dev.vladon.vesna.launcher.ui.applyWorkspacePageEffect
import dev.vladon.vesna.launcher.ui.dockBackgroundDefaultColor
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import dev.vladon.vesna.launcher.ui.vesnaSliderSemantics
import dev.vladon.vesna.launcher.workspace.DockLayout
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.LayoutRestoreAttempt
import dev.vladon.vesna.launcher.workspace.LayoutRestorePreview
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.GridResizeResult
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class DefaultHomeState { ACTIVE, AVAILABLE, UNAVAILABLE }

internal data class SettingsSystemChrome(val search: Color, val result: Color, val bar: Color, val indicator: Color, val indicatorInk: Color)

internal fun settingsSystemChrome(
    colors: ColorScheme,
    style: SurfaceStyle,
    palette: LauncherPalette,
    sdkInt: Int = Build.VERSION.SDK_INT,
): SettingsSystemChrome? {
    if (palette != LauncherPalette.SYSTEM || sdkInt < Build.VERSION_CODES.S || style.surface != null || style.accent != null) return null

    val page = colors.surface.toArgb()
    val primary = colors.primary.toArgb()
    val secondary = colors.secondary.toArgb()
    val ink = colors.onSurface.toArgb()
    val detail = colors.onSurfaceVariant.toArgb()
    val minimumTextContrast = style.minimumTextContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST)
    val minimumTextToneDifference = style.minimumTextToneDifference.coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)
    val minimumAccentContrast = style.minimumAccentContrast.coerceIn(MIN_STYLE_ACCENT_CONTRAST, MAX_STYLE_ACCENT_CONTRAST)

    val lab = DoubleArray(3)
    fun tone(argb: Int): Double {
        ColorUtils.colorToLAB(argb, lab)
        return lab[0]
    }
    val inkTone = tone(ink)
    val detailTone = tone(detail)
    val primaryTone = tone(primary)
    val secondaryTone = tone(secondary)

    fun fits(fill: Int): Boolean {
        val fillTone = tone(fill)
        return ColorUtils.calculateContrast(ink, fill) >= minimumTextContrast / 10.0 &&
            kotlin.math.abs(inkTone - fillTone) >= minimumTextToneDifference &&
            ColorUtils.calculateContrast(detail, fill) >= minimumTextContrast / 10.0 &&
            kotlin.math.abs(detailTone - fillTone) >= minimumTextToneDifference &&
            ColorUtils.calculateContrast(primary, fill) >= 4.5 &&
            kotlin.math.abs(primaryTone - fillTone) >= minimumAccentContrast &&
            ColorUtils.calculateContrast(secondary, fill) >= 4.5 &&
            kotlin.math.abs(secondaryTone - fillTone) >= minimumAccentContrast
    }

    if (!fits(page)) return null
    fun blend(target: Int, amount: Float): Int = ColorUtils.blendARGB(page, target, amount) or 0xFF000000.toInt()
    fun bounded(target: Int, maximum: Float): Float {
        if (fits(blend(target, maximum))) return maximum
        var low = 0f
        var high = maximum
        repeat(12) {
            val middle = (low + high) / 2f
            if (fits(blend(target, middle))) low = middle else high = middle
        }
        return low
    }

    val dark = colors.surface.luminance() < 0.5f
    val bound = bounded(primary, if (dark) 0.095f else 0.138f)
    val search = Color(blend(primary, bound))
    val result = Color(blend(primary, minOf(bound, if (dark) 0.083f else 0.12f)))
    val bar = if (dark) {
        val high = colors.surfaceContainerHigh.toArgb()
        Color(blend(high, bounded(high, 0.5f)))
    } else if (fits(colors.surfaceContainer.toArgb())) colors.surfaceContainer else colors.surface
    val indicator = Color(blend(primary, if (dark) 0.24f else 0.35f))
    val indicatorInk = Color(style.readableText(ink, indicator.toArgb()))
    return SettingsSystemChrome(search, result, bar, indicator, indicatorInk)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun SettingsScreen(
    page: SettingsPage,
    query: String,
    onQueryChange: (String) -> Unit,
    searchTarget: Int?,
    onNavigate: (SettingsPage, Int?) -> Unit,
    onManageCards: () -> Unit,
    onResetInputFocus: () -> Unit,
    versionName: String,
    defaultHome: DefaultHomeState,
    onSetDefaultHome: () -> Unit,
    themeMode: ThemeMode,
    onThemeSelected: (ThemeMode) -> Unit,
    effectiveThemeMode: ThemeMode = themeMode,
    autoTheme: AutoTheme? = null,
    locationEnhancement: Boolean = false,
    locationStatus: AutoLocationStatus = AutoLocationStatus.OFF,
    onLocationEnhancementChanged: (Boolean) -> Unit = {},
    iconShape: IconShapeMode,
    onIconShapeSelected: (IconShapeMode) -> Unit,
    iconPack: String,
    iconPackOptions: List<IconPackInfo>,
    onIconPackSelected: (String) -> Unit,
    palette: LauncherPalette,
    onPaletteSelected: (LauncherPalette) -> Unit,
    showAppNames: Boolean,
    onShowAppNamesChanged: (Boolean) -> Unit,
    layoutLocked: Boolean,
    onLayoutLockedChanged: (Boolean) -> Unit,
    showHomeDragTargets: Boolean = false,
    onShowHomeDragTargetsChanged: (Boolean) -> Unit = {},
    drawerOpening: DrawerOpening,
    onDrawerOpeningChanged: (DrawerOpening) -> Unit,
    autoRelock: Boolean,
    onAutoRelockChanged: (Boolean) -> Unit,
    folderHorizontalPaging: Boolean,
    onFolderHorizontalPagingChanged: (Boolean) -> Unit,
    homeButtonBinding: GestureAction,
    onHomeButtonBindingChanged: (GestureAction) -> Unit,
    homeButtonMainPageOnly: Boolean,
    onHomeButtonMainPageOnlyChanged: (Boolean) -> Unit,
    searchBarPlacement: HomeSearchBarPlacement,
    labelFontScalePercent: Int,
    onLabelFontScaleChanged: (Int) -> Unit,
    labelFont: LabelFont,
    onLabelFontChanged: (LabelFont) -> Unit,
    labelShadow: Boolean,
    onLabelShadowChanged: (Boolean) -> Unit,
    labelSingleLine: Boolean,
    onLabelSingleLineChanged: (Boolean) -> Unit,
    onSearchBarPlacementChanged: (HomeSearchBarPlacement) -> Unit,
    pageTransition: PageTransition,
    onPageTransitionChanged: (PageTransition) -> Unit,
    reduceMotion: Boolean = false,
    onReduceMotionChanged: (Boolean) -> Unit = {},
    appLaunchAnimation: AppLaunchAnimation = AppLaunchAnimation.SYSTEM,
    onAppLaunchAnimationChanged: (AppLaunchAnimation) -> Unit = {},
    pageLoop: Boolean,
    onPageLoopChanged: (Boolean) -> Unit,
    wallpaperScroll: WallpaperScroll,
    onWallpaperScrollChanged: (WallpaperScroll) -> Unit,
    wallpaperTopShadow: Boolean = false,
    onWallpaperTopShadowChanged: (Boolean) -> Unit = {},
    wallpaperBottomShadow: Boolean = false,
    onWallpaperBottomShadowChanged: (Boolean) -> Unit = {},
    gestureBindings: Map<GestureId, GestureAction>,
    onGestureBindingChanged: (GestureId, GestureAction) -> Unit,
    pageIndicator: PageIndicator,
    onPageIndicatorChanged: (PageIndicator) -> Unit,
    homePadding: Pair<WorkspacePadding, WorkspacePadding>,
    onHomePaddingChanged: (WorkspacePadding, WorkspacePadding) -> Unit,
    widgetCornerRadiusDp: Int,
    onWidgetCornerRadiusChanged: (Int) -> Unit,
    widgetOverlapOnPlacement: Boolean,
    onWidgetOverlapOnPlacementChanged: (Boolean) -> Unit,
    widgetOverlapOnResize: Boolean,
    onWidgetOverlapOnResizeChanged: (Boolean) -> Unit,
    grid: GridCanvas?,
    onApplyGridResize: suspend (GridCanvas) -> GridResizeResult,
    pinNewApps: Boolean,
    onPinNewAppsChanged: (Boolean) -> Unit,
    hideHomeAppNames: Boolean,
    onHideHomeAppNamesChanged: (Boolean) -> Unit,
    showDock: Boolean,
    onShowDockChanged: (Boolean) -> Unit,
    showDockLabels: Boolean,
    onShowDockLabelsChanged: (Boolean) -> Unit,
    dockBackgroundStyle: DockBackgroundStyle,
    onDockBackgroundStyleChange: ((DockBackgroundStyle) -> DockBackgroundStyle) -> Unit,
    dockCapacity: Int?,
    onDockCapacityChanged: (Int) -> Unit,
    dockPageCount: Int?,
    onDockPageCountChanged: (Int) -> Unit,
    homeOrientation: HomeOrientation,
    onHomeOrientationSelected: (HomeOrientation) -> Unit,
    homeIconPercent: Int,
    onHomeIconPercentChanged: (Int) -> Unit,
    dockIconPercent: Int,
    onDockIconPercentChanged: (Int) -> Unit,
    dockFollowsHome: Boolean,
    onDockFollowsHomeChanged: (Boolean) -> Unit,
    onExportLayout: suspend (String) -> Boolean,
    onRestoreLayout: suspend (String) -> LayoutRestoreAttempt,
    onNovaRestoreLayout: suspend (String) -> LayoutRestoreAttempt,
    onConfirmRestore: suspend (LayoutRestorePreview) -> Boolean,
    onResetSettings: suspend () -> Boolean,
    drawerLayoutMode: DrawerLayoutMode,
    onDrawerLayoutModeSelected: (DrawerLayoutMode) -> Unit,
    drawerTabBarPlacement: DrawerTabBarPlacement,
    onDrawerTabBarPlacementSelected: (DrawerTabBarPlacement) -> Unit,
    closeDrawerOnLaunch: Boolean,
    onCloseDrawerOnLaunchChanged: (Boolean) -> Unit,
    rememberDrawerPosition: Boolean,
    onRememberDrawerPositionChanged: (Boolean) -> Unit,
    showKeyboardOnDrawerOpen: Boolean,
    onShowKeyboardOnDrawerOpenChanged: (Boolean) -> Unit,
    drawerSearchActions: Boolean,
    onDrawerSearchActionsChanged: (Boolean) -> Unit,
    drawerBackground: DrawerBackgroundMode,
    onDrawerBackgroundSelected: (DrawerBackgroundMode) -> Unit,
    drawerIconPercent: Int,
    onDrawerIconPercentChanged: (Int) -> Unit,
    drawerFollowsHome: Boolean,
    onDrawerFollowsHomeChanged: (Boolean) -> Unit,
    hasWorkProfile: Boolean,
    notificationDots: Boolean,
    onNotificationDotsChanged: (Boolean) -> Unit,
    notificationAccessGranted: Boolean,
    onNotificationAccessClicked: () -> Unit,
    drawerApps: List<LauncherApp>,
    hiddenDrawerApps: Set<AppKey>,
    onDrawerAppHiddenChanged: (AppKey, Boolean) -> Unit,
    surfaceStyles: Map<StyleSurface, SurfaceStyle>,
    styleRole: StyleColorRole,
    onStyleRoleChange: (StyleColorRole) -> Unit,
    onStyleColorChange: (StyleSurface, StyleColorRole, Int?) -> Unit,
    onPopupIconPaletteChange: (Int) -> Unit = {},
    onStyleMinimumTextToneDifferenceChange: (StyleSurface, Int) -> Unit,
    onStyleMinimumTextContrastChange: (StyleSurface, Int) -> Unit = { _, _ -> },
    onStyleMinimumTextContrastReset: (StyleSurface) -> Unit = {},
    onStyleMinimumAccentContrastChange: (StyleSurface, Int) -> Unit = { _, _ -> },
    onTestNotification: () -> Unit = {},
    drawerCatalogueReady: Boolean = false,
    drawerProfilesAvailable: Boolean = false,
    dockPreviewLayout: DockLayout? = null,
    dockPreviewFolderContents: Map<Long, List<FolderPin>> = emptyMap(),
    dockPadding: DockPadding = DockPadding(),
    onDockPaddingChanged: (DockPadding) -> Unit = {},
    homeScaleMaximum: Int? = null,
    dockScaleMaximum: Int? = null,
    homeSearchBackToHome: Boolean = false,
    onShareLayout: () -> Unit = {},
    onSetupReplayFinished: () -> Unit = {},
) {
    if (page == SettingsPage.POPUP_MENU) {
        PopupMenuScreen(
            onBack = { onNavigate(SettingsPage.APPEARANCE, null) },
            onColors = { onNavigate(SettingsPage.STYLE_POPUP, null) },
            searchTarget = searchTarget,
            style = surfaceStyles[StyleSurface.POPUP] ?: SurfaceStyle(),
        )
        return
    }
    if (page == SettingsPage.ICON_STYLE) {
        IconStyleScreen(
            onBack = { onNavigate(SettingsPage.APPEARANCE, null) },
            shape = iconShape,
            onShapeSelected = onIconShapeSelected,
            iconPack = iconPack,
            iconPacks = iconPackOptions,
            onIconPackSelected = onIconPackSelected,
            searchTarget = searchTarget,
        )
        return
    }
    if (page == SettingsPage.SEARCH) {
        SearchSettingsScreen(
            onBack = { onNavigate(SettingsPage.ROOT, null) },
            searchTarget = searchTarget,
        )
        return
    }
    if (page == SettingsPage.FEED) {
        val context = LocalContext.current
        val preferences = remember(context) { FeedPreferences(context) }
        FeedSettingsScreen(
            preferences = preferences,
            onBack = { onNavigate(SettingsPage.ROOT, null) },
            onOpenColors = { onNavigate(SettingsPage.STYLE_FEED, null) },
            onOpenSearchStyle = { onNavigate(SettingsPage.STYLE_FEED_SEARCH, null) },
            searchTarget = searchTarget,
        )
        return
    }
    if (page == SettingsPage.FOLDERS) {
        FolderSettingsScreen(
            onBack = { onNavigate(SettingsPage.ROOT, null) },
            onColors = { onNavigate(SettingsPage.STYLE_FOLDERS, null) },
            searchTarget = searchTarget,
        )
        return
    }
    if (page == SettingsPage.DRAWER_GROUPS) {
        DrawerGroupsScreen(
            store = VesnaApplication.graph(LocalContext.current).drawerGroups,
            apps = drawerApps,
            hasWorkProfile = hasWorkProfile,
            catalogueReady = drawerCatalogueReady,
            profilesAvailable = drawerProfilesAvailable,
            onBack = { onNavigate(SettingsPage.APP_DRAWER, null) },
        )
        return
    }
    val editorSurface = page.styleSurface
    val styleScroll = rememberScrollState()
    val gestureScroll = rememberScrollState()
    val homeSettingsState = rememberSaveableStateHolder()
    var homeScrollEntry by rememberSaveable { mutableIntStateOf(0) }
    val homeScroll = key(homeScrollEntry) { rememberScrollState() }
    val inSubpage = !page.isPeerTab
    val searchEditorFocus = remember(page) { FocusRequester() }
    var restoreSearchFocus by remember(page) { mutableStateOf(false) }
    val up = {
        if (page == SettingsPage.HOME_SCREEN) {
            homeSettingsState.removeState("home")
            homeScrollEntry++
        }
        onNavigate(if (page == SettingsPage.DOCK) SettingsPage.HOME_SCREEN else SettingsPage.ROOT, null)
    }
    BackHandler(enabled = page != SettingsPage.ROOT, onBack = up)
    val density = LocalDensity.current
    val appBarHeight = maxOf(64.dp, with(density) {
        MaterialTheme.typography.titleLarge.lineHeight.toDp() * 2 + 8.dp
    })
    val searchHeight = maxOf(56.dp, with(density) {
        MaterialTheme.typography.bodyLarge.lineHeight.toDp() + 32.dp
    })
    val title = stringResource(page.title)
    val wallpaperActive = if (page == SettingsPage.DOCK) rememberFolderWallpaperPreview() else false
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    var previewBounds by remember { mutableStateOf<Rect?>(null) }
    val chrome = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    val colors = MaterialTheme.colorScheme
    val gestureStyle = surfaceStyles[StyleSurface.SETTINGS]
    val gestureMinimumContrast = gestureStyle?.minimumTextContrast ?: MIN_STYLE_TEXT_CONTRAST
    val systemChrome = if (page.isPeerTab) remember(colors, gestureStyle, palette) { settingsSystemChrome(colors, gestureStyle ?: SurfaceStyle(), palette) } else null
    val gestureTitleColor = if (page == SettingsPage.GESTURES) {
        remember(colors, gestureStyle) { gestureSettingsTextColor(colors, gestureStyle, colors.surface) }
    } else colors.onSurface
    val gestureBarColor = if (page == SettingsPage.GESTURES) {
        remember(colors, gestureStyle) { gestureSettingsTextColor(colors, gestureStyle, colors.surfaceContainer) }
    } else colors.onSurface
    val gestureDetailColor = if (page == SettingsPage.GESTURES) {
        remember(colors, gestureStyle) {
            val preferred = if (gestureStyle?.text != null) colors.onSurfaceVariant else colors.secondary
            gestureReadableColor(preferred, colors.onSurfaceVariant, colors.surface, gestureMinimumContrast)
        }
    } else colors.onSurfaceVariant
    val rootDirectory = page == SettingsPage.ROOT
    val directoryColors = if (rootDirectory) remember(colors, gestureStyle, palette) {
        val defaultSystemInk = palette == LauncherPalette.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && gestureStyle?.surface == null && gestureStyle?.accent == null
        val title = if (gestureStyle?.text != null || defaultSystemInk) colors.onSurface else lerp(colors.onSurface, colors.primary, .25f)
        val detail = if (gestureStyle?.text != null) colors.onSurfaceVariant else lerp(colors.onSurfaceVariant, colors.primary, .25f)
        gestureReadableColor(title, colors.onSurface, colors.surface, gestureMinimumContrast) to
            gestureReadableColor(detail, colors.onSurfaceVariant, colors.surface, gestureMinimumContrast)
    } else null
    val badgeTopInset = if (page == SettingsPage.NOTIFICATION_BADGES) WindowInsets.safeDrawing.getTop(density).toFloat() else 0f
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onGloballyPositioned { rootPosition = it.positionInRoot() }
            .drawBehind {
                drawWallpaperPreviewMask(chrome, wallpaperPreviewOpening(previewBounds, rootPosition, wallpaperActive && page == SettingsPage.DOCK))
                if (badgeTopInset > 0f) {
                    drawRect(colors.surfaceContainer.copy(alpha = 1f), size = Size(size.width, badgeTopInset))
                }
            }
            .safeDrawingPadding()
            .then(if (page == SettingsPage.ROOT) Modifier.semantics { paneTitle = title } else Modifier),
    ) {
        // Keep the root search usable when the IME leaves no room for both
        // the visual heading and the directory. Subpages keep their Up action.
        val searchBarHeight = searchHeight + VesnaFocusRingOutset * 2
        val standardChrome = appBarHeight + searchBarHeight + 12.dp + 12.dp + 24.dp
        val shortDirectory = !inSubpage && maxHeight < standardChrome + 48.dp
        val narrow = maxWidth < 320.dp
        // Match the directory's centered content width and 16 dp side margins.
        val searchWidth = (minOf(maxWidth, 560.dp) - 32.dp).coerceAtLeast(0.dp)
        val rootSearchWidth = (minOf(maxWidth, 560.dp) - 36.dp).coerceAtLeast(0.dp)
        val expandedRoot = !inSubpage && maxHeight >= 440.dp &&
            (page != SettingsPage.ROOT && query.isBlank() || (page == SettingsPage.ROOT &&
                    maxWidth >= with(density) { 180.sp.toDp() } + 44.dp &&
                    maxHeight >= 90.dp + 16.dp + with(density) { 44.sp.toDp() * 2 } +
                        searchBarHeight + 4.dp + 8.dp + 24.dp +
                        maxOf(64.dp, with(density) { 40.sp.toDp() } + 16.dp) + 80.dp
                ))
        val showTabs = page.isPeerTab && maxHeight >= 320.dp && !WindowInsets.isImeVisible
        val boundedAppBarHeight = (maxHeight - 48.dp).coerceAtLeast(0.dp)
        val homeAppBarHeight = minOf(maxOf(72.dp, appBarHeight), boundedAppBarHeight)
        val roomyHome = maxHeight >= homeAppBarHeight + 300.dp
        val expandedGestures = page == SettingsPage.GESTURES && maxHeight >= 440.dp
        val gestureScrolled = expandedGestures && gestureScroll.value > with(density) { 100.dp.toPx() }
        // Keep navigation chrome in reading order.
        Column(Modifier.fillMaxSize()) {
            if (page == SettingsPage.ROOT) {
                val term = remember(query) { searchKey(query) }
                val listState = rememberSaveable(term, saver = LazyListState.Saver) { LazyListState() }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                    item(key = "heading") {
                        if (expandedRoot) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.app_name),
                                    Modifier.widthIn(max = 560.dp).fillMaxWidth()
                                        .padding(start = 22.dp, end = 22.dp, top = 90.dp, bottom = 16.dp)
                                        .semantics { heading() },
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
                                        fontSize = 36.sp, lineHeight = 44.sp,
                                    ),
                                    color = directoryColors?.first ?: colors.onSurface,
                                )
                            }
                        } else if (!shortDirectory) {
                            TopAppBar(
                                title = { Text(title, Modifier.semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                expandedHeight = appBarHeight,
                                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
                            )
                        }
                    }
                    stickyHeader(key = "search") {
                        Box(
                            Modifier.fillMaxWidth().background(chrome)
                                .then(if (shortDirectory) Modifier else Modifier.padding(top = 2.dp))
                                .padding(vertical = VesnaFocusRingOutset),
                            contentAlignment = Alignment.Center,
                        ) {
                            SettingsSearchField(
                                query, onQueryChange, onResetInputFocus, shortDirectory, narrow,
                                true, Modifier.width(rootSearchWidth).height(searchHeight),
                                searchEditorFocus, restoreSearchFocus,
                                systemChrome?.search ?: colors.surfaceContainerHigh,
                                { restoreSearchFocus = true; onQueryChange("") },
                                { restoreSearchFocus = false },
                            )
                        }
                    }
                    item(key = "directory") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                            Column(
                                Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(
                                    start = 16.dp, end = 16.dp,
                                    top = if (shortDirectory) VesnaFocusRingOutset else if (rootDirectory) 8.dp else 12.dp,
                                    bottom = if (shortDirectory) VesnaFocusRingOutset else 24.dp,
                                ),
                            ) {
                                if (defaultHome == DefaultHomeState.AVAILABLE) {
                                    DefaultHomeWarning(directoryColors, onSetDefaultHome)
                                }
                                SettingsDirectory(
                                    directoryColors = directoryColors, resultFill = systemChrome?.result, defaultHome = defaultHome, query = query,
                                    onNavigate = onNavigate, onManageCards = onManageCards,
                                    hasWorkProfile = hasWorkProfile, notificationAccessGranted = notificationAccessGranted,
                                    scrollable = false,
                                )
                            }
                        }
                    }
                }
            } else {
                if (expandedRoot) {
                    Text(
                        stringResource(R.string.app_name),
                        Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth()
                            .padding(
                                start = 22.dp,
                                end = 22.dp,
                                top = 98.dp,
                                bottom = 20.dp,
                            )
                            .semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFamily = MaterialTheme.typography.headlineLarge.fontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 36.sp,
                            lineHeight = 44.sp,
                        ),
                        color = colors.onSurface,
                    )
                } else if (!shortDirectory) {
                    TopAppBar(
                        modifier = if (page == SettingsPage.HOME_SCREEN || page == SettingsPage.APP_DRAWER || page == SettingsPage.DOCK) Modifier.heightIn(max = boundedAppBarHeight).clipToBounds() else Modifier,
                        title = {
                            if (!expandedGestures || gestureScrolled) {
                                Text(
                                    title,
                                    modifier = Modifier.semantics { heading() },
                                    style = if (editorSurface != null) MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold) else if (page == SettingsPage.HOME_SCREEN || page == SettingsPage.GESTURES) MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold) else if (page == SettingsPage.APP_DRAWER || page == SettingsPage.NOTIFICATION_BADGES) MaterialTheme.typography.titleLarge.copy(fontFamily = MaterialTheme.typography.headlineSmall.fontFamily, fontWeight = FontWeight.Bold) else MaterialTheme.typography.titleLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        navigationIcon = {
                            if (inSubpage) {
                                val backLabel = stringResource(if (page == SettingsPage.DOCK || (page == SettingsPage.STYLE_HOME_SEARCH && homeSearchBackToHome)) R.string.settings_dock_back_to_home else if (editorSurface == null) R.string.settings_back_to_root else R.string.settings_style_back)
                                Box(if (page == SettingsPage.GESTURES || page == SettingsPage.APP_DRAWER || page == SettingsPage.NOTIFICATION_BADGES || page == SettingsPage.STYLE_FEED_SEARCH) Modifier.width(60.dp) else Modifier, contentAlignment = Alignment.Center) {
                                    IconButton(
                                        onClick = up,
                                        modifier = Modifier
                                            .vesnaFocusRing()
                                            .semantics { contentDescription = backLabel },
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_settings_back),
                                            contentDescription = null,
                                        )
                                    }
                                }
                            }
                        },
                        expandedHeight = if (page == SettingsPage.HOME_SCREEN && roomyHome) maxOf(72.dp, appBarHeight) else appBarHeight,
                        colors = if (page == SettingsPage.GESTURES) {
                            TopAppBarDefaults.topAppBarColors(
                                containerColor = if (gestureScrolled) colors.surfaceContainer else colors.surface,
                                navigationIconContentColor = if (gestureScrolled) gestureBarColor else gestureTitleColor,
                                titleContentColor = if (gestureScrolled) gestureBarColor else gestureTitleColor,
                            )
                        } else {
                            TopAppBarDefaults.topAppBarColors(
                                containerColor = if (page == SettingsPage.HOME_SCREEN || page == SettingsPage.NOTIFICATION_BADGES || editorSurface != null) colors.surfaceContainer else colors.surface,
                            )
                        },
                    )
                }
                if (!inSubpage) {
                    Box(
                        Modifier.fillMaxWidth().then(if (shortDirectory) Modifier.semantics { paneTitle = title } else Modifier.padding(top = 4.dp)).padding(vertical = VesnaFocusRingOutset),
                        contentAlignment = Alignment.Center,
                    ) {
                        SettingsSearchField(
                            query, onQueryChange, onResetInputFocus, shortDirectory, narrow,
                            false, Modifier.width(searchWidth).height(searchHeight),
                            searchEditorFocus, restoreSearchFocus,
                            systemChrome?.search ?: colors.surfaceContainerHigh,
                            { restoreSearchFocus = true; onQueryChange("") },
                            { restoreSearchFocus = false },
                        )
                    }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    key(page) {
                        if (editorSurface != null) {
                            SurfaceStyleEditor(
                                surface = editorSurface,
                                title = page.title,
                                openHomeAppearance = homeSearchBackToHome,
                                openDrawerAppearance = searchTarget == R.string.settings_drawer_search_placement,
                                onOpenSearchSettings = { onNavigate(SettingsPage.SEARCH, null) },
                                style = surfaceStyles[editorSurface] ?: SurfaceStyle(),
                                legacyStyle = editorSurface.legacyParent?.let { surfaceStyles[it] },
                                homeSearchStyle = surfaceStyles[StyleSurface.HOME_SEARCH],
                                role = styleRole,
                                onRoleChange = onStyleRoleChange,
                                palette = palette,
                                themeMode = effectiveThemeMode,
                                drawerBackground = drawerBackground,
                                apps = drawerApps,
                                hiddenApps = hiddenDrawerApps,
                                onPopupIconPaletteChange = onPopupIconPaletteChange,
                                onColorChange = { role, color -> onStyleColorChange(editorSurface, role, color) },
                                onMinimumTextToneDifferenceChange = { onStyleMinimumTextToneDifferenceChange(editorSurface, it) },
                                onMinimumTextContrastChange = { onStyleMinimumTextContrastChange(editorSurface, it) },
                                onMinimumTextContrastReset = { onStyleMinimumTextContrastReset(editorSurface) },
                                onMinimumAccentContrastChange = { onStyleMinimumAccentContrastChange(editorSurface, it) },
                                modifier = Modifier.widthIn(max = 560.dp).fillMaxSize().padding(if (editorSurface == StyleSurface.FEED_SEARCH || editorSurface == StyleSurface.DRAWER_SEARCH) 0.dp else 8.dp),
                            )
                        } else Column(
                            Modifier
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .then(if (page == SettingsPage.HOME_SCREEN || page == SettingsPage.APP_DRAWER || page == SettingsPage.DOCK) Modifier.fillMaxHeight() else Modifier)
                                .then(if ((inSubpage && page != SettingsPage.APP_DRAWER && page != SettingsPage.HOME_SCREEN && page != SettingsPage.DOCK) || (page == SettingsPage.STYLE && query.isBlank()))
                                    Modifier.verticalScroll(when (page) {
                                        SettingsPage.GESTURES -> gestureScroll
                                        SettingsPage.STYLE -> styleScroll
                                        else -> rememberScrollState()
                                    }) else Modifier)
                                .then(if (page == SettingsPage.HOME_SCREEN || page == SettingsPage.APP_DRAWER || page == SettingsPage.DOCK) Modifier else Modifier.padding(
                                    start = if (page == SettingsPage.NOTIFICATION_BADGES) 8.dp else 16.dp,
                                    end = if (page == SettingsPage.NOTIFICATION_BADGES) 8.dp else 16.dp,
                                    top = when {
                                        page == SettingsPage.NOTIFICATION_BADGES -> 4.dp
                                        inSubpage -> 16.dp
                                        shortDirectory -> VesnaFocusRingOutset
                                        else -> 12.dp
                                    },
                                    bottom = if (shortDirectory) VesnaFocusRingOutset else 24.dp,
                                )),
                        ) {
                            when (page) {
                                SettingsPage.ROOT -> Unit
                                SettingsPage.STYLE -> if (query.isBlank()) {
                                    StyleTab(
                                        mode = themeMode,
                                        effectiveMode = effectiveThemeMode,
                                        autoTheme = autoTheme,
                                        locationEnhancement = locationEnhancement,
                                        locationStatus = locationStatus,
                                        onLocationEnhancementChanged = onLocationEnhancementChanged,
                                        onModeSelect = onThemeSelected,
                                        palette = palette,
                                        onPaletteSelect = onPaletteSelected,
                                        showAppNames = showAppNames,
                                        onShowAppNamesChange = onShowAppNamesChanged,
                                        surfaceStyles = surfaceStyles,
                                        drawerBackground = drawerBackground,
                                        onOpenEditor = { onNavigate(it, null) },
                                    )
                                } else {
                                    SettingsDirectory(
                                        defaultHome = defaultHome,
                                        resultFill = systemChrome?.result,
                                        query = query,
                                        onNavigate = onNavigate,
                                        onManageCards = onManageCards,
                                        hasWorkProfile = hasWorkProfile,
                                        notificationAccessGranted = notificationAccessGranted,
                                    )
                                }
                                SettingsPage.DEFAULT_LAUNCHER -> SearchTarget(searchTarget == R.string.settings_default_launcher) {
                                    DefaultLauncherSetup(defaultHome, onSetDefaultHome)
                                }
                                SettingsPage.BACKUP_RESTORE -> {
                                    LayoutBackupSettings(
                                        onExportLayout, onRestoreLayout, onNovaRestoreLayout, onConfirmRestore,
                                        searchTarget == R.string.settings_layout_export,
                                        searchTarget == R.string.settings_layout_restore,
                                        searchTarget == R.string.settings_layout_nova,
                                    )
                                    BackupRestoreExtras(
                                        onShareLayout,
                                        onSetupReplayFinished,
                                        searchTarget == R.string.settings_layout_share,
                                        searchTarget == R.string.settings_setup_replay,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    SearchTarget(searchTarget == R.string.settings_reset, revealTop = true) {
                                        ResetSettingsRow(onResetSettings)
                                    }
                                }
                                SettingsPage.HOME_SCREEN -> homeSettingsState.SaveableStateProvider("home") {
                                    if (roomyHome) {
                                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                                            if (maxHeight >= 160.dp) {
                                                Box(Modifier.fillMaxWidth().heightIn(max = maxHeight * .4f).clipToBounds()) {
                                                    HomeSettingsPreview(
                                                        drawerApps, homeIconPercent, grid?.columns ?: GridCanvas.DEFAULT.columns, showAppNames && !hideHomeAppNames,
                                                        labelFontScalePercent, labelFont, labelShadow, labelSingleLine,
                                                        surfaceStyles[StyleSurface.HOME] ?: SurfaceStyle(),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(homeScroll).padding(start = 16.dp, end = 16.dp, top = if (roomyHome) 0.dp else 16.dp, bottom = 24.dp)) {
                                        if (roomyHome) {
                                            Spacer(Modifier.height(10.dp))
                                            HomeSettingsSection(R.string.settings_section_layout)
                                        }
                                        val labelTarget = searchTarget == R.string.settings_label_font_size || searchTarget == R.string.settings_label_font ||
                                            searchTarget == R.string.settings_label_shadow || searchTarget == R.string.settings_label_single_line
                                        var labelsExpanded by rememberSaveable { mutableStateOf(labelTarget) }
                                        val previewControls: @Composable () -> Unit = {
                                            SearchTarget(searchTarget == R.string.settings_home_icon_size) {
                                                HomeIconSizeSetting(homeIconPercent, maxOf(IconScale.MAX, homeScaleMaximum ?: IconScale.MAX), onHomeIconPercentChanged)
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Column(
                                                Modifier.fillMaxWidth().background(
                                                    if (labelsExpanded) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                                                    RoundedCornerShape(16.dp),
                                                ),
                                            ) {
                                                SearchTarget(searchTarget == R.string.settings_hide_home_app_names) {
                                                    HomeLabelSetting(
                                                        !hideHomeAppNames, { onHideHomeAppNamesChanged(!it) },
                                                        labelsExpanded, transparentBackground = labelsExpanded,
                                                    ) { labelsExpanded = !labelsExpanded }
                                                }
                                                if (labelsExpanded) {
                                                    HomeLabelOptions(
                                                        labelFontScalePercent, onLabelFontScaleChanged,
                                                        labelFont, onLabelFontChanged,
                                                        labelShadow, onLabelShadowChanged,
                                                        labelSingleLine, onLabelSingleLineChanged,
                                                        enabled = !hideHomeAppNames,
                                                        searchTarget = searchTarget,
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        previewControls()
                                        if (grid != null) {
                                            // The row waits for the persisted grid instead of
                                            // flashing the default dimensions while loading.
                                            SearchTarget(searchTarget == R.string.settings_workspace_grid) {
                                                WorkspaceGridSettings(grid, layoutLocked, onApplyGridResize)
                                            }
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        SearchTarget(searchTarget == R.string.settings_home_padding) {
                                            HomePaddingSetting(homePadding, onHomePaddingChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        HomeDockSetting {
                                            homeSettingsState.removeState("home")
                                            homeScrollEntry++
                                            onNavigate(SettingsPage.DOCK, null)
                                        }
                                        HomeSettingsSection(R.string.settings_tab_search, divider = true)
                                        SearchTarget(searchTarget == R.string.settings_search_bar) {
                                            SearchBarPlacementRow(searchBarPlacement, onSearchBarPlacementChanged) { onNavigate(SettingsPage.STYLE_HOME_SEARCH, null) }
                                        }
                                        SearchTarget(searchTarget == R.string.settings_search_bar_assistant) {
                                            HomeSearchAssistantSetting()
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        HomeSettingsSection(R.string.settings_section_scroll, divider = true)
                                        SearchTarget(searchTarget == R.string.settings_wallpaper_scroll) {
                                            WallpaperScrollRow(wallpaperScroll, onWallpaperScrollChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_wallpaper_top_shadow) {
                                            SettingsSwitch(R.string.settings_wallpaper_top_shadow, R.string.settings_wallpaper_top_shadow_detail, wallpaperTopShadow, onWallpaperTopShadowChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_wallpaper_bottom_shadow) {
                                            SettingsSwitch(R.string.settings_wallpaper_bottom_shadow, R.string.settings_wallpaper_bottom_shadow_detail, wallpaperBottomShadow, onWallpaperBottomShadowChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_widget_corner_radius) {
                                            WidgetCornerRadiusSetting(widgetCornerRadiusDp, onWidgetCornerRadiusChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_widget_overlap_placement) {
                                            SettingsSwitch(R.string.settings_widget_overlap_placement, R.string.settings_widget_overlap_placement_detail, widgetOverlapOnPlacement, onWidgetOverlapOnPlacementChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_widget_overlap_resize) {
                                            SettingsSwitch(R.string.settings_widget_overlap_resize, R.string.settings_widget_overlap_resize_detail, widgetOverlapOnResize, onWidgetOverlapOnResizeChanged)
                                        }
                                        HomeSettingsSection(R.string.settings_motion, divider = true)
                                        SearchTarget(searchTarget == R.string.settings_reduce_motion) {
                                            SettingsSwitch(R.string.settings_reduce_motion, R.string.settings_reduce_motion_detail, reduceMotion, onReduceMotionChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_app_launch_animation) {
                                            AppLaunchAnimationRow(appLaunchAnimation, onAppLaunchAnimationChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_page_transition) {
                                            PageTransitionRow(pageTransition, onSelect = onPageTransitionChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_page_loop) {
                                            SettingsSwitch(R.string.settings_page_loop, R.string.settings_page_loop_detail, pageLoop, onPageLoopChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_page_indicator) {
                                            PageIndicatorRow(pageIndicator, onPageIndicatorChanged)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        HomeSettingsSection(R.string.settings_section_other, divider = true)
                                        SearchTarget(searchTarget == R.string.settings_drag_targets) {
                                            SettingsSwitch(
                                                R.string.settings_drag_targets, R.string.settings_drag_targets_detail,
                                                showHomeDragTargets, onShowHomeDragTargetsChanged,
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        SearchTarget(searchTarget == R.string.settings_lock_layout) {
                                            SettingsSwitch(
                                                R.string.settings_lock_layout, R.string.settings_lock_layout_detail,
                                                layoutLocked, onLayoutLockedChanged,
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        SearchTarget(searchTarget == R.string.settings_auto_relock) {
                                            SettingsSwitch(
                                                R.string.settings_auto_relock, R.string.settings_auto_relock_detail,
                                                autoRelock, onAutoRelockChanged,
                                            )
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_folder_paging) {
                                            SettingsSwitch(
                                                R.string.settings_folder_paging, R.string.settings_folder_paging_detail,
                                                folderHorizontalPaging, onFolderHorizontalPagingChanged,
                                            )
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        SearchTarget(searchTarget == R.string.settings_pin_new_apps) {
                                            SettingsSwitch(
                                                R.string.settings_pin_new_apps, R.string.settings_pin_new_apps_detail,
                                                pinNewApps, onPinNewAppsChanged,
                                            )
                                        }
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                                SettingsPage.DOCK -> BoxWithConstraints(Modifier.fillMaxSize()) {
                                    val effectiveDockPercent = if (dockFollowsHome) homeIconPercent else dockIconPercent
                                    val slots = dockCapacity ?: DockPages.DEFAULT_CAPACITY
                                    val columns = ((maxWidth - 20.dp) / 48.dp).toInt().coerceIn(1, slots)
                                    val rows = (slots + columns - 1) / columns
                                    val labelHeight = with(density) { (16.sp * (labelFontScalePercent / 100f)).toDp() }
                                    val artworkResources = LocalContext.current.resources
                                    val artworkSize = with(density) { artworkResources.getDimensionPixelSize(R.dimen.app_icon_artwork_size).toDp() }
                                    val rowHeight = maxOf(48.dp, artworkSize * (effectiveDockPercent / 100f) + 18.dp + labelHeight)
                                    val previewHeight = maxOf(154.dp, rowHeight * rows + 24.dp)
                                    val showPreview = maxWidth >= 200.dp && maxHeight >= previewHeight + 180.dp
                                    LaunchedEffect(showPreview) { if (!showPreview) previewBounds = null }
                                    Column(Modifier.fillMaxSize()) {
                                        if (showPreview) {
                                            DockSettingsPreview(
                                                dockPreviewLayout, dockPreviewFolderContents, showDock,
                                                dockCapacity, dockPageCount, effectiveDockPercent,
                                                showAppNames && !hideHomeAppNames && showDockLabels,
                                                labelFontScalePercent, labelFont,
                                                surfaceStyles[StyleSurface.HOME] ?: SurfaceStyle(),
                                                dockBackgroundStyle, dockBackgroundDefaultColor(LocalContext.current, effectiveThemeMode, palette),
                                                Modifier.fillMaxWidth().height(previewHeight).onGloballyPositioned { previewBounds = it.boundsInRoot() },
                                                padding = dockPadding, wallpaperActive = wallpaperActive,
                                                landscapeRail = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE && homeOrientation != HomeOrientation.PORTRAIT,
                                                railOnLeft = LocalView.current.display?.rotation == android.view.Surface.ROTATION_270,
                                            )
                                        }
                                        Column(
                                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                                                .padding(start = 16.dp, end = 16.dp, top = if (showPreview) 4.dp else 16.dp, bottom = 24.dp),
                                        ) {
                                            SearchTarget(searchTarget == R.string.settings_show_dock) {
                                                DockSettingsSwitch(R.string.settings_dock_enable, R.string.settings_show_dock, showDock, onShowDockChanged)
                                            }
                                            HomeSettingsSection(R.string.settings_section_layout)
                                            SearchTarget(searchTarget == R.string.settings_dock_icon_size) {
                                                SettingsIconSizeSetting(
                                                    effectiveDockPercent, onDockIconPercentChanged, enabled = !dockFollowsHome,
                                                    min = IconScale.DOCK_MIN, max = maxOf(IconScale.DOCK_MIN + 1, dockScaleMaximum ?: IconScale.DOCK_MAX),
                                                    labelRes = R.string.settings_dock_icon_size,
                                                    titleRes = R.string.settings_dock_icon_size_short,
                                                    showActiveThumbWhenDisabled = true,
                                                )
                                            }
                                            Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                                HomeLabelCheckbox(R.string.settings_dock_match_desktop, dockFollowsHome, true, onDockFollowsHomeChanged)
                                            }
                                            SearchTarget(searchTarget == R.string.settings_show_dock_labels) {
                                                DockSettingsSwitch(R.string.settings_section_label, R.string.settings_show_dock_labels, showDockLabels, onShowDockLabelsChanged)
                                            }
                                            SearchTarget(searchTarget == R.string.settings_dock_padding) {
                                                DockPaddingSetting(dockPadding, onDockPaddingChanged)
                                            }
                                            DockBackgroundSettings(dockBackgroundStyle, onDockBackgroundStyleChange, palette, searchTarget)
                                            if (dockCapacity != null) {
                                                val highlighted = searchTarget == R.string.settings_dock_capacity
                                                DockGeometrySearchTarget(highlighted) { modifier ->
                                                    DockCapacitySettings(dockCapacity, onDockCapacityChanged, modifier, highlighted)
                                                }
                                            }
                                            if (dockPageCount != null) {
                                                val highlighted = searchTarget == R.string.settings_dock_pages
                                                DockGeometrySearchTarget(highlighted) { modifier ->
                                                    DockPageCountSettings(dockPageCount, onDockPageCountChanged, modifier, highlighted)
                                                }
                                            }
                                            DockAdvancedSettings(searchTarget)
                                        }
                                    }
                                }
                                SettingsPage.APP_DRAWER -> DrawerAppSettings(
                                    drawerOpening, onDrawerOpeningChanged,
                                    drawerLayoutMode, onDrawerLayoutModeSelected,
                                    drawerTabBarPlacement, onDrawerTabBarPlacementSelected,
                                    drawerBackground, onDrawerBackgroundSelected,
                                    closeDrawerOnLaunch, onCloseDrawerOnLaunchChanged,
                                    rememberDrawerPosition, onRememberDrawerPositionChanged,
                                    showKeyboardOnDrawerOpen, onShowKeyboardOnDrawerOpenChanged,
                                    drawerSearchActions, onDrawerSearchActionsChanged,
                                    drawerIconPercent, onDrawerIconPercentChanged,
                                    drawerFollowsHome, onDrawerFollowsHomeChanged,
                                    notificationDots, onNotificationDotsChanged,
                                    notificationAccessGranted, onNotificationAccessClicked,
                                    drawerApps, hiddenDrawerApps, onDrawerAppHiddenChanged,
                                    searchTarget == R.string.settings_hide_drawer_apps,
                                    searchTarget == R.string.settings_drawer_layout,
                                    searchTarget == R.string.settings_drawer_tab_bar_placement,
                                    searchTarget == R.string.settings_drawer_background,
                                    searchTarget == R.string.settings_drawer_close_on_launch,
                                    searchTarget == R.string.settings_drawer_remember_position,
                                    searchTarget == R.string.settings_drawer_show_keyboard,
                                    searchTarget == R.string.settings_search_actions,
                                    searchTarget == R.string.settings_drawer_follow_home,
                                    searchTarget == R.string.settings_notification_dots,
                                    searchTarget == R.string.settings_notification_access,
                                    searchTarget == R.string.settings_drawer_icon_size,
                                    smartFoldersHighlighted = searchTarget == R.string.settings_smart_folders,
                                    homeIconPercent = homeIconPercent,
                                    searchTarget = searchTarget,
                                    style = surfaceStyles[StyleSurface.DRAWER] ?: SurfaceStyle(),
                                    palette = palette,
                                    themeMode = effectiveThemeMode,
                                    onOpenColors = { onNavigate(SettingsPage.STYLE_DRAWER, null) },
                                    onOpenSearchStyle = { onNavigate(SettingsPage.STYLE_DRAWER_SEARCH, R.string.settings_drawer_search_placement) },
                                    onOpenGroups = { onNavigate(SettingsPage.DRAWER_GROUPS, null) },
                                )
                                SettingsPage.NOTIFICATION_BADGES -> NotificationBadgeSettings(
                                    notificationDots, onNotificationDotsChanged,
                                    notificationAccessGranted, onNotificationAccessClicked,
                                    onTestNotification, searchTarget, palette, effectiveThemeMode,
                                )
                                SettingsPage.APPEARANCE -> {
                                    val context = LocalContext.current
                                    val appearancePreferences = remember(context) { AppearancePreferences(context) }
                                    var showUndoBar by remember(appearancePreferences) { mutableStateOf(appearancePreferences.showUndoBar) }
                                    IconStyleLink { onNavigate(SettingsPage.ICON_STYLE, null) }
                                    ListItem(
                                        headlineContent = { Text(stringResource(R.string.settings_style_popup), style = homePreferenceStyle()) },
                                        supportingContent = { Text(stringResource(R.string.settings_popup_detail)) },
                                        trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), null) },
                                        modifier = Modifier.heightIn(min = 64.dp).vesnaFocusRing()
                                            .clickable(role = Role.Button) { onNavigate(SettingsPage.POPUP_MENU, null) },
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    SearchTarget(searchTarget == R.string.settings_home_orientation) {
                                        SettingsSwitch(R.string.settings_home_orientation, R.string.settings_home_orientation_detail, homeOrientation == HomeOrientation.SYSTEM, {
                                            onHomeOrientationSelected(if (it) HomeOrientation.SYSTEM else HomeOrientation.PORTRAIT)
                                        })
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    LookFeelSystemBarSettings(searchTarget)
                                    Spacer(Modifier.height(8.dp))
                                    SearchTarget(searchTarget == R.string.settings_theme) {
                                        ThemeSettings(themeMode, onThemeSelected, autoTheme, locationEnhancement, locationStatus, onLocationEnhancementChanged)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    SearchTarget(searchTarget == R.string.settings_palette) {
                                        PaletteSettings(palette, onPaletteSelected)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    SearchTarget(searchTarget == R.string.settings_show_app_names) {
                                        SettingsSwitch(
                                            R.string.settings_show_app_names, R.string.settings_show_app_names_detail,
                                            showAppNames, onShowAppNamesChanged,
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    SearchTarget(searchTarget == R.string.settings_show_undo_bar) {
                                        SettingsSwitch(
                                            R.string.settings_show_undo_bar, R.string.settings_show_undo_bar_detail,
                                            showUndoBar, {
                                                showUndoBar = it
                                                appearancePreferences.showUndoBar = it
                                            },
                                        )
                                    }
                                }
                                SettingsPage.GESTURES -> {
                                    if (expandedGestures) {
                                        Text(
                                            title,
                                            Modifier.padding(start = 8.dp, top = 8.dp, bottom = 32.dp).semantics { heading() },
                                            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp),
                                            color = gestureTitleColor,
                                        )
                                    }
                                    GesturesSettings(
                                        gestureBindings, onGestureBindingChanged,
                                        homeButtonBinding, onHomeButtonBindingChanged,
                                        homeButtonMainPageOnly, onHomeButtonMainPageOnlyChanged,
                                        gestureTitleColor, gestureDetailColor, gestureMinimumContrast,
                                    )
                                }
                                SettingsPage.ABOUT -> AboutContent(versionName)
                                SettingsPage.STYLE_SETTINGS, SettingsPage.STYLE_HOME, SettingsPage.STYLE_DRAWER,
                                SettingsPage.STYLE_FOLDERS, SettingsPage.STYLE_POPUP, SettingsPage.STYLE_HOME_SEARCH,
                                SettingsPage.STYLE_DRAWER_SEARCH, SettingsPage.STYLE_FEED, SettingsPage.STYLE_FEED_SEARCH, SettingsPage.DRAWER_GROUPS,
                                SettingsPage.FOLDERS, SettingsPage.SEARCH, SettingsPage.FEED, SettingsPage.ICON_STYLE, SettingsPage.POPUP_MENU -> Unit
                            }
                        }
                    }
                }
            }
            if (showTabs) SettingsTabs(page == SettingsPage.STYLE, rootDirectory, systemChrome) { onNavigate(it, null) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onResetInputFocus: () -> Unit,
    short: Boolean,
    narrow: Boolean,
    root: Boolean,
    modifier: Modifier,
    editorFocus: FocusRequester,
    restoreEditorFocus: Boolean,
    fill: Color,
    onClearQuery: () -> Unit,
    onEditorFocusRestored: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(query, restoreEditorFocus, editorFocus) {
        if (restoreEditorFocus && query.isEmpty()) {
            withFrameNanos { }
            editorFocus.requestFocus()
            onEditorFocusRestored()
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val searchLabel = stringResource(R.string.settings_search)
    val keyboardNavigation = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val colors = MaterialTheme.colorScheme
    // While the IME is visible, let Android handle Back before changing the search state.
    BackHandler(enabled = !WindowInsets.isImeVisible && (focused || query.isNotEmpty())) {
        onResetInputFocus()
        onQueryChange("")
    }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .then(
                if (root) Modifier.drawBehind {
                    val inset = 2.dp.toPx()
                    val height = size.height - inset * 2f
                    drawRoundRect(
                        color = fill,
                        topLeft = Offset(0f, inset),
                        size = Size(size.width, height),
                        cornerRadius = CornerRadius(height / 2f),
                    )
                } else Modifier,
            )
            .focusRequester(editorFocus)
            .then(if (keyboardNavigation) Modifier.vesnaFocusRing() else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = searchLabel },
        placeholder = {
            Text(
                stringResource(R.string.settings_search_compact),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = if (root) FontFamily.SansSerif else null,
                letterSpacing = if (root) 0.sp else TextUnit.Unspecified,
            )
        },
        leadingIcon = if (short && narrow) null else {
            {
                if (root) {
                    Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = null)
                    }
                } else {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = null)
                }
            }
        },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(
                    onClick = { onClearQuery() },
                    modifier = Modifier.vesnaFocusRing(),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_clear_search),
                        contentDescription = stringResource(R.string.drawer_clear_search),
                    )
                }
            }
        },
        singleLine = true,
        textStyle = if (root) {
            MaterialTheme.typography.bodyLarge.copy(
                fontFamily = FontFamily.SansSerif,
                letterSpacing = 0.sp,
            )
        } else {
            MaterialTheme.typography.bodyLarge
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = if (root) Color.Transparent else fill,
            unfocusedContainerColor = if (root) Color.Transparent else fill,
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            focusedLeadingIconColor = colors.primary,
            unfocusedLeadingIconColor = colors.primary,
            focusedPlaceholderColor = colors.onSurfaceVariant,
            unfocusedPlaceholderColor = colors.onSurfaceVariant,
        ),
    )
}

@Composable
private fun SettingsDirectory(
    defaultHome: DefaultHomeState,
    query: String,
    onNavigate: (SettingsPage, Int?) -> Unit,
    onManageCards: () -> Unit,
    hasWorkProfile: Boolean,
    notificationAccessGranted: Boolean,
    directoryColors: Pair<Color, Color>? = null,
    resultFill: Color? = null,
    scrollable: Boolean = true,
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val resultColor = resultFill ?: colors.surfaceContainerHigh
    val term = remember(query) { searchKey(query) }
    val terms = remember(term) { if (' ' in term) term.split(' ') else emptyList() }
    val open: (SettingsPage, Int?) -> Unit = { page, target ->
        keyboard?.hide()
        focusManager.clearFocus()
        onNavigate(page, target)
    }
    key(term) {
        Column(Modifier.then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier), verticalArrangement = Arrangement.spacedBy(if (term.isEmpty()) 0.dp else 8.dp)) {
            var found = false
            if (term.isNotEmpty()) {
                val entries = listOf(
                    SearchEntry(
                        SettingsPage.DEFAULT_LAUNCHER,
                        if (defaultHome == DefaultHomeState.AVAILABLE) R.string.menu_set_default_home
                        else R.string.settings_default_launcher,
                        defaultHome.summary,
                    ),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_workspace_grid, R.string.settings_workspace_grid_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_home_padding, R.string.settings_home_padding_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_widget_corner_radius, R.string.settings_widget_corner_radius_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_widget_overlap_placement, R.string.settings_widget_overlap_placement_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_widget_overlap_resize, R.string.settings_widget_overlap_resize_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_reduce_motion, R.string.settings_reduce_motion_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_app_launch_animation, R.string.settings_app_launch_animation_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_page_transition, R.string.settings_page_transition_detail),
                    SearchEntry(SettingsPage.FOLDERS, R.string.settings_folder_paging, R.string.settings_folder_paging_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_search_bar, R.string.settings_directory_search_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_search_bar_assistant, R.string.settings_search_bar_assistant_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.search_settings_mode, R.string.search_settings_directory_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.search_settings_limit_apps, R.string.search_settings_limit_apps_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.search_settings_microresults, R.string.search_settings_microresults_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.search_settings_folders, R.string.search_settings_folders_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.search_settings_shortcuts, R.string.search_settings_shortcuts_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.settings_search_actions, R.string.settings_search_actions_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.settings_local_contacts_enable, R.string.settings_local_contacts_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.contact_card_content_title, R.string.contact_card_content_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.provider_history_title, R.string.provider_history_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.search_integration_title, R.string.search_integration_detail),
                    SearchEntry(SettingsPage.SEARCH, R.string.search_settings_private_keyboard, R.string.search_settings_private_keyboard_detail),
                    SearchEntry(SettingsPage.FEED, R.string.feed_settings_before_first, R.string.feed_settings_before_first_detail),
                    SearchEntry(SettingsPage.STYLE_FEED, R.string.settings_style_colors, R.string.settings_style_search_detail),
                    SearchEntry(SettingsPage.FEED, R.string.feed_settings_edge_swipe, R.string.feed_settings_edge_swipe_detail),
                    SearchEntry(SettingsPage.FEED, R.string.feed_settings_frequent_apps, R.string.feed_settings_frequent_apps_detail),
                    SearchEntry(SettingsPage.FEED, R.string.feed_settings_frequent_app_rows, R.string.feed_settings_frequent_app_rows_detail),
                    SearchEntry(SettingsPage.FEED, R.string.feed_settings_frequent_shortcuts, R.string.feed_settings_frequent_shortcuts_detail),
                    SearchEntry(SettingsPage.FEED, R.string.feed_settings_suggested_rows, R.string.feed_settings_suggested_rows_detail),
                    SearchEntry(SettingsPage.FEED, R.string.feed_settings_keyboard, R.string.feed_settings_keyboard_detail),
                    SearchEntry(SettingsPage.STYLE_FEED_SEARCH, R.string.feed_settings_search_style, R.string.feed_settings_search_style_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_label_font_size, R.string.settings_label_font_size_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_label_font, R.string.settings_label_font_size_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_label_shadow, R.string.settings_label_shadow_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_label_single_line, R.string.settings_label_single_line_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_drag_targets, R.string.settings_drag_targets_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_lock_layout, R.string.settings_lock_layout_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_pin_new_apps, R.string.settings_pin_new_apps_detail),
                    SearchEntry(SettingsPage.BACKUP_RESTORE, R.string.settings_layout_export, R.string.settings_backup_restore_detail),
                    SearchEntry(SettingsPage.BACKUP_RESTORE, R.string.settings_layout_restore, R.string.settings_layout_restore_detail),
                    SearchEntry(SettingsPage.BACKUP_RESTORE, R.string.settings_layout_nova, R.string.settings_layout_nova_detail),
                    SearchEntry(SettingsPage.BACKUP_RESTORE, R.string.settings_layout_share, R.string.settings_layout_share_detail),
                    SearchEntry(SettingsPage.BACKUP_RESTORE, R.string.settings_setup_replay, R.string.settings_setup_replay_detail),
                    SearchEntry(SettingsPage.BACKUP_RESTORE, R.string.settings_reset, R.string.settings_reset_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_show_dock, R.string.settings_show_dock_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_background, R.string.settings_dock_background_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_background_color, R.string.settings_dock_background_color_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_background_navigation, R.string.settings_dock_background_navigation_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_background_padding, R.string.settings_dock_background_padding_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_corner_top_left, R.string.settings_dock_corner_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_corner_top_right, R.string.settings_dock_corner_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_corner_bottom_left, R.string.settings_dock_corner_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_corner_bottom_right, R.string.settings_dock_corner_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_show_dock_labels, R.string.settings_show_dock_labels_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_padding, R.string.settings_dock_padding_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_capacity, R.string.settings_dock_capacity_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_pages, R.string.settings_dock_pages_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_infinite_scroll, R.string.settings_dock_infinite_scroll_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_overlay, R.string.settings_dock_overlay_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_auto_close, R.string.settings_dock_auto_close_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_remember_position, R.string.settings_dock_remember_position_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_home_orientation, R.string.settings_home_orientation_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_hide_home_app_names, R.string.settings_hide_home_app_names_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_page_loop, R.string.settings_page_loop_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_page_indicator, R.string.settings_page_indicator_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_wallpaper_scroll, R.string.settings_wallpaper_scroll_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_wallpaper_top_shadow, R.string.settings_wallpaper_top_shadow_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_wallpaper_bottom_shadow, R.string.settings_wallpaper_bottom_shadow_detail),
                    SearchEntry(SettingsPage.HOME_SCREEN, R.string.settings_home_icon_size, R.string.settings_home_icon_size_detail),
                    SearchEntry(SettingsPage.DOCK, R.string.settings_dock_icon_size, R.string.settings_dock_icon_size_detail),
                    SearchEntry(SettingsPage.DRAWER_GROUPS, R.string.drawer_groups_title, R.string.drawer_groups_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_folders_first, R.string.settings_drawer_folders_first_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_work_apps_in_own_tab, R.string.settings_drawer_work_apps_in_own_tab_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_smart_folders, R.string.settings_smart_folders_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_labels, R.string.settings_drawer_labels_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_label_font_size, R.string.settings_drawer_labels_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_label_font, R.string.settings_drawer_labels_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_label_shadow, R.string.settings_drawer_labels_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_label_single_line, R.string.settings_drawer_labels_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_grid, R.string.settings_drawer_grid_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_layout, R.string.settings_drawer_layout_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_transition, R.string.settings_drawer_transition_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_search_placement, R.string.settings_drawer_search_placement_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_tab_bar_placement, R.string.settings_drawer_tab_bar_placement_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_frequent_apps, R.string.settings_drawer_frequent_apps_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_frequent_shortcuts, R.string.settings_drawer_frequent_shortcuts_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.drawer_open, R.string.settings_drawer_open_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_pull_to_search, R.string.settings_drawer_pull_to_search_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_horizontal_scroll, R.string.settings_drawer_horizontal_scroll_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_infinite_scroll, R.string.settings_drawer_infinite_scroll_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_page_transition, R.string.settings_drawer_page_transition_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_advanced, R.string.settings_drawer_advanced_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_close_on_launch, R.string.settings_drawer_close_on_launch_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_remember_position, R.string.settings_drawer_remember_position_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_show_keyboard, R.string.settings_drawer_show_keyboard_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_fast_scrollbar, R.string.settings_drawer_fast_scrollbar_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_background, R.string.settings_drawer_background_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_follow_home, R.string.settings_drawer_follow_home_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_notification_dots, R.string.settings_notification_dots_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_notification_access, if (notificationAccessGranted) R.string.settings_notification_access_granted else R.string.settings_notification_access_needed),
                    SearchEntry(SettingsPage.NOTIFICATION_BADGES, R.string.settings_badge_style, R.string.settings_notification_badges_detail),
                    SearchEntry(SettingsPage.NOTIFICATION_BADGES, R.string.settings_badge_size, R.string.settings_notification_badges_detail),
                    SearchEntry(SettingsPage.NOTIFICATION_BADGES, R.string.settings_badge_images, R.string.settings_badge_images_detail),
                    SearchEntry(SettingsPage.NOTIFICATION_BADGES, R.string.settings_badge_popup, R.string.settings_badge_popup_detail),
                    SearchEntry(SettingsPage.NOTIFICATION_BADGES, R.string.settings_badge_test, R.string.settings_badge_test_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_drawer_icon_size, R.string.settings_drawer_icon_size_detail),
                    SearchEntry(SettingsPage.APP_DRAWER, R.string.settings_hide_drawer_apps, R.string.settings_hide_drawer_apps_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_theme, R.string.settings_theme_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_show_notification_bar, R.string.settings_show_notification_bar_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_transparent_notification_bar, R.string.settings_transparent_notification_bar_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_transparent_navigation_bar, R.string.settings_transparent_navigation_bar_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_dark_status_icons, R.string.settings_dark_status_icons_detail),
                    SearchEntry(SettingsPage.ICON_STYLE, R.string.settings_icon_style, R.string.settings_icon_style_detail),
                    SearchEntry(SettingsPage.POPUP_MENU, R.string.settings_style_popup, R.string.settings_popup_detail),
                    SearchEntry(SettingsPage.POPUP_MENU, R.string.settings_popup_card_background, R.string.settings_popup_detail),
                    SearchEntry(SettingsPage.POPUP_MENU, R.string.settings_popup_group_shortcuts, R.string.settings_popup_detail),
                    SearchEntry(SettingsPage.POPUP_MENU, R.string.settings_popup_corner_radius, R.string.settings_popup_detail),
                    SearchEntry(SettingsPage.POPUP_MENU, R.string.menu_uninstall, R.string.settings_popup_detail),
                    SearchEntry(SettingsPage.POPUP_MENU, R.string.menu_play_store, R.string.settings_popup_detail),
                    SearchEntry(SettingsPage.POPUP_MENU, R.string.menu_hide_drawer, R.string.settings_popup_detail),
                    SearchEntry(SettingsPage.ICON_STYLE, R.string.settings_icon_shape, R.string.settings_icon_shape_detail),
                    SearchEntry(SettingsPage.ICON_STYLE, R.string.settings_icon_pack, R.string.settings_icon_pack_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_palette, R.string.settings_palette_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_show_app_names, R.string.settings_show_app_names_detail),
                    SearchEntry(SettingsPage.APPEARANCE, R.string.settings_show_undo_bar, R.string.settings_show_undo_bar_detail),
                )
                for (entry in entries) {
                    val title = stringResource(entry.title)
                    val summary = stringResource(entry.summary)
                    val pageLabel = stringResource(when {
                        entry.page == SettingsPage.DRAWER_GROUPS -> SettingsPage.APP_DRAWER.title
                        entry.page == SettingsPage.STYLE_FEED_SEARCH && entry.title == R.string.feed_settings_search_style -> SettingsPage.FEED.title
                        else -> entry.page.title
                    })
                    val titleKey = searchKey(title)
                    val summaryKey = searchKey(summary)
                    val pageAliasKey = if (entry.page == SettingsPage.APPEARANCE)
                        searchKey(stringResource(R.string.settings_appearance_search_alias)) else ""
                    val textMatches = term in titleKey || term in summaryKey || term in pageAliasKey ||
                        (terms.isNotEmpty() && terms.all { it in titleKey || it in summaryKey || it in pageAliasKey })
                    if (!textMatches && (entry.page != SettingsPage.STYLE_FEED || term !in searchKey(stringResource(R.string.settings_style_search_title, pageLabel)))) continue
                    found = true
                    SettingsSearchResult(pageLabel, title, summary, resultColor) {
                        open(entry.page, if (entry.page == SettingsPage.DEFAULT_LAUNCHER)
                            R.string.settings_default_launcher else entry.title)
                    }
                }
                val styleLabel = stringResource(R.string.settings_tab_style)
                for (stylePage in SettingsPage.styleEditors) {
                    val title = stringResource(R.string.settings_style_search_title, stringResource(stylePage.title))
                    val summary = stringResource(if (stylePage.styleSurface == StyleSurface.POPUP || stylePage.styleSurface?.isSearchBar == true)
                        R.string.settings_style_search_popup_detail else R.string.settings_style_search_detail)
                    val accentContrast = stringResource(R.string.settings_style_accent_contrast)
                    val accentTarget = stylePage.styleSurface != StyleSurface.POPUP && stylePage.styleSurface?.isSearchBar == false &&
                        (term in searchKey(accentContrast) || term in searchKey(stringResource(R.string.settings_style_minimum_contrast))) && term !in searchKey(summary)
                    if (!accentTarget && term !in searchKey(title) && term !in searchKey(summary) && term != searchKey(styleLabel)) continue
                    found = true
                    SettingsSearchResult(styleLabel, title, if (accentTarget) accentContrast else summary, resultColor) {
                        open(stylePage, if (accentTarget) R.string.settings_style_accent else null)
                    }
                }
            }
            if (term.isNotEmpty() && (term in searchKey(stringResource(R.string.settings_cards)) ||
                    term in searchKey(stringResource(R.string.settings_cards_detail)))) {
                found = true
                SettingsSearchResult(null, stringResource(R.string.settings_cards), stringResource(R.string.settings_cards_detail), resultColor) {
                    keyboard?.hide()
                    focusManager.clearFocus()
                    onManageCards()
                }
            }
            for (page in listOf(
                SettingsPage.HOME_SCREEN, SettingsPage.APP_DRAWER, SettingsPage.FOLDERS, SettingsPage.SEARCH, SettingsPage.APPEARANCE,
                SettingsPage.GESTURES, SettingsPage.FEED, SettingsPage.NOTIFICATION_BADGES, SettingsPage.DEFAULT_LAUNCHER, SettingsPage.ABOUT,
            )) {
                if (page == SettingsPage.DEFAULT_LAUNCHER && (term.isEmpty() ||
                        term in searchKey(stringResource(R.string.settings_backup_restore)) ||
                        term in searchKey(stringResource(R.string.settings_backup_restore_detail)))) {
                    found = true
                    if (term.isEmpty()) {
                        SettingsDirectoryRow(R.string.settings_backup_restore, stringResource(R.string.settings_backup_restore_detail), SettingsGlyph.BACKUP, directoryColors) {
                            open(SettingsPage.BACKUP_RESTORE, null)
                        }
                        Box(
                            Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.width(128.dp).height(4.dp).background(colors.outlineVariant, CircleShape))
                        }
                    } else {
                        SettingsSearchResult(null, stringResource(R.string.settings_backup_restore), stringResource(R.string.settings_backup_restore_detail), resultColor) {
                            open(SettingsPage.BACKUP_RESTORE, null)
                        }
                    }
                }
                if (page == SettingsPage.APPEARANCE && term.isEmpty()) {
                    SettingsDirectoryRow(R.string.settings_cards, stringResource(R.string.settings_cards_detail), null, directoryColors) {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        onManageCards()
                    }
                }
                val (summaryId, glyph) = when (page) {
                    SettingsPage.ROOT, SettingsPage.STYLE, SettingsPage.STYLE_SETTINGS, SettingsPage.STYLE_HOME,
                    SettingsPage.STYLE_DRAWER, SettingsPage.STYLE_FOLDERS, SettingsPage.STYLE_POPUP,
                    SettingsPage.STYLE_HOME_SEARCH, SettingsPage.STYLE_DRAWER_SEARCH, SettingsPage.STYLE_FEED, SettingsPage.STYLE_FEED_SEARCH,
                    SettingsPage.BACKUP_RESTORE, SettingsPage.DRAWER_GROUPS, SettingsPage.DOCK, SettingsPage.ICON_STYLE, SettingsPage.POPUP_MENU -> continue
                    SettingsPage.DEFAULT_LAUNCHER -> defaultHome.summary to SettingsGlyph.DEFAULT
                    SettingsPage.HOME_SCREEN -> R.string.settings_home_screen_detail to SettingsGlyph.HOME
                    SettingsPage.APP_DRAWER -> R.string.settings_app_drawer_detail to SettingsGlyph.DRAWER
                    SettingsPage.NOTIFICATION_BADGES -> R.string.settings_notification_badges_detail to SettingsGlyph.BADGES
                    SettingsPage.FOLDERS -> R.string.folder_settings_detail to SettingsGlyph.FOLDERS
                    SettingsPage.SEARCH -> R.string.search_settings_directory_detail to SettingsGlyph.SEARCH
                    SettingsPage.FEED -> R.string.feed_settings_directory_detail to SettingsGlyph.FEED
                    SettingsPage.APPEARANCE -> R.string.settings_appearance_detail to SettingsGlyph.PALETTE
                    SettingsPage.GESTURES -> R.string.settings_gestures_detail to SettingsGlyph.GESTURES
                    SettingsPage.ABOUT -> R.string.settings_about_detail to SettingsGlyph.INFO
                }
                val summary = when (page) {
                    SettingsPage.FOLDERS -> stringResource(R.string.settings_root_folder_detail)
                    SettingsPage.FEED -> stringResource(R.string.settings_root_feed_detail, stringResource(summaryId))
                    else -> stringResource(summaryId)
                }
                val title = stringResource(page.title)
                if (term.isNotEmpty() && (page == SettingsPage.DEFAULT_LAUNCHER ||
                        term !in searchKey(title) && term !in searchKey(summary))) continue
                found = true
                if (term.isEmpty()) {
                    SettingsDirectoryRow(page.title, summary, glyph, directoryColors) { open(page, null) }
                } else {
                    SettingsSearchResult(null, title, summary, resultColor) { open(page, null) }
                }
            }
            if (!found) {
                Text(stringResource(R.string.settings_search_empty),
                    Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DefaultHomeWarning(directoryColors: Pair<Color, Color>?, onSetDefaultHome: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = directoryColors?.first ?: colors.onSurface
    val detail = directoryColors?.second ?: colors.onSurfaceVariant
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp)
            .vesnaFocusRing(radius = 16.dp)
            .border(2.dp, colors.error, shape)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onSetDefaultHome)
            .heightIn(min = 64.dp)
            .padding(start = 28.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val triangle = Path().apply {
                moveTo(size.width / 2, 0f)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(triangle, ink)
            drawLine(colors.surface, Offset(size.width / 2, size.height * .3f), Offset(size.width / 2, size.height * .62f), strokeWidth = size.width * .09f)
            drawCircle(colors.surface, radius = size.width * .05f, center = Offset(size.width / 2, size.height * .78f))
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_default_home_warning), style = homePreferenceStyle(), color = ink)
            Text(stringResource(R.string.settings_default_home_setup),
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp), color = detail)
        }
    }
}

@Composable
private fun SettingsSearchResult(pageLabel: String?, title: String, summary: String, fill: Color, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().vesnaFocusRing(radius = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = fill, contentColor = colors.onSurface),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (pageLabel != null) {
                Text(pageLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
            }
            Text(title, style = homePreferenceStyle())
            Text(summary, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp), color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun homePreferenceStyle() = MaterialTheme.typography.titleMedium.copy(
    fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal,
)

@Composable
private fun SettingsDirectoryRow(
    title: Int,
    summary: String,
    glyph: SettingsGlyph?,
    directoryColors: Pair<Color, Color>? = null,
    onClick: () -> Unit,
) {
    if (directoryColors == null) {
        ListItem(
            modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
                .clickable(role = Role.Button, onClick = onClick),
            headlineContent = { Text(stringResource(title), style = homePreferenceStyle()) },
            supportingContent = { Text(summary, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp)) },
            leadingContent = { Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { if (glyph != null) SettingsGraphic(glyph) else CardsDirectoryGraphic() } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    } else {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing(radius = 12.dp)
                .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { if (glyph != null) SettingsGraphic(glyph) else CardsDirectoryGraphic() }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(title),
                    style = homePreferenceStyle().copy(
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = 0.sp,
                    ),
                    color = directoryColors.first,
                )
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = 0.sp,
                        lineHeight = 16.sp,
                    ),
                    color = directoryColors.second,
                )
            }
        }
    }
}

@Composable
private fun CardsDirectoryGraphic() {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(24.dp)) {
        val scale = size.minDimension / 24f
        drawPath(
            Path().apply {
                moveTo(4f * scale, 12f * scale)
                lineTo(2f * scale, 16.5f * scale)
                quadraticTo(1.3f * scale, 18.5f * scale, 4f * scale, 19.5f * scale)
                close()
            },
            color,
        )
        drawPath(
            Path().apply {
                moveTo(5.5f * scale, 14f * scale)
                lineTo(5.5f * scale, 20f * scale)
                quadraticTo(5.8f * scale, 21.5f * scale, 8.5f * scale, 21.5f * scale)
                close()
            },
            color,
        )
        rotate(-20f) {
            drawRoundRect(
                color = color,
                topLeft = androidx.compose.ui.geometry.Offset(7f * scale, 2f * scale),
                size = androidx.compose.ui.geometry.Size(13f * scale, 20f * scale),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.7f * scale),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8f * scale),
            )
            drawPath(
                Path().apply {
                    moveTo(13.5f * scale, 8f * scale)
                    lineTo(16.4f * scale, 12f * scale)
                    lineTo(13.5f * scale, 16f * scale)
                    lineTo(10.6f * scale, 12f * scale)
                    close()
                },
                color,
            )
        }
    }
}

private data class SearchEntry(val page: SettingsPage, val title: Int, val summary: Int)

internal fun searchTargetContentColor(colors: ColorScheme): Color =
    gestureReadableColor(colors.onTertiaryContainer, colors.onSurface, colors.tertiaryContainer, MIN_STYLE_TEXT_CONTRAST)

@Composable
internal fun SearchTarget(highlighted: Boolean, revealTop: Boolean = false, content: @Composable () -> Unit) {
    if (!highlighted) {
        content()
        return
    }
    val requester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    var placed by remember { mutableStateOf(false) }
    var targetBounds by remember { mutableStateOf<Rect?>(null) }
    var revealed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(placed) {
        // A search result scrolls into view once, not over a restored reading position.
        if (placed && !revealed) {
            requester.bringIntoView(if (revealTop) targetBounds else null)
            revealed = true
        }
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
            .onPlaced { coordinates ->
                if (revealTop && !placed && !revealed) {
                    targetBounds = Rect(0f, 0f, coordinates.size.width.toFloat(), minOf(coordinates.size.height.toFloat(), with(density) { 96.dp.toPx() }))
                }
                placed = true
            },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = searchTargetContentColor(MaterialTheme.colorScheme),
    ) {
        Column {
            Text(stringResource(R.string.settings_search_match), Modifier.padding(start = 16.dp, top = 8.dp),
                style = MaterialTheme.typography.labelMedium)
            content()
        }
    }
}

private val DefaultHomeState.summary: Int
    get() = when (this) {
        DefaultHomeState.ACTIVE -> R.string.settings_default_home_active
        DefaultHomeState.AVAILABLE -> R.string.settings_default_home_setup
        DefaultHomeState.UNAVAILABLE -> R.string.settings_default_home_unavailable
    }

@Composable
private fun StyleTab(
    mode: ThemeMode,
    effectiveMode: ThemeMode,
    autoTheme: AutoTheme?,
    locationEnhancement: Boolean,
    locationStatus: AutoLocationStatus,
    onLocationEnhancementChanged: (Boolean) -> Unit,
    onModeSelect: (ThemeMode) -> Unit,
    palette: LauncherPalette,
    onPaletteSelect: (LauncherPalette) -> Unit,
    showAppNames: Boolean,
    onShowAppNamesChange: (Boolean) -> Unit,
    surfaceStyles: Map<StyleSurface, SurfaceStyle>,
    drawerBackground: DrawerBackgroundMode,
    onOpenEditor: (SettingsPage) -> Unit,
) {
    PaletteChoiceRow(palette, onPaletteSelect)
    ThemeModeChooser(mode, onModeSelect, dropdown = true, autoTheme = autoTheme,
        locationEnhancement = locationEnhancement, locationStatus = locationStatus,
        onLocationEnhancementChanged = onLocationEnhancementChanged)
    Spacer(Modifier.height(20.dp))
    StyleEditorRows(surfaceStyles, palette, effectiveMode, drawerBackground, onOpenEditor)
    Spacer(Modifier.height(20.dp))
    IconStyleLink { onOpenEditor(SettingsPage.ICON_STYLE) }
    SettingsSwitch(R.string.settings_show_app_names, R.string.settings_show_app_names_detail, showAppNames, onShowAppNamesChange)
}

private val paletteChoices = listOf(LauncherPalette.SYSTEM, LauncherPalette.VESNA, LauncherPalette.WALLPAPER, LauncherPalette.CUSTOM, LauncherPalette.OCEAN, LauncherPalette.SUNSET)

@Composable
private fun PaletteChoiceRow(palette: LauncherPalette, onSelect: (LauncherPalette) -> Unit) {
    val context = LocalContext.current
    var custom by rememberSaveable { mutableStateOf(false) }
    StyleChoiceRow(
        stringResource(R.string.settings_palette), palette, paletteChoices,
        onSelect = { if (it == LauncherPalette.CUSTOM) custom = true else onSelect(it) },
        label = {
            val name = stringResource(paletteLabel(it))
            if (it != palette || context.paletteColors(it).available) name
            else "$name · ${stringResource(R.string.settings_palette_unavailable)}"
        },
        indicator = { StylePaletteSwatch(palette) },
        choiceIndicator = { StylePaletteSwatch(it) },
    )
    if (custom) CustomPaletteDialog(
        seed = AppearancePreferences(context).customPaletteSeed,
        onDismiss = { custom = false },
        onConfirm = {
            AppearancePreferences(context).customPaletteSeed = it
            custom = false
            onSelect(LauncherPalette.CUSTOM)
        },
    )
}

@Composable
private fun <T> StyleChoiceRow(
    title: String,
    selectedValue: T,
    choices: List<T>,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    summary: @Composable (() -> Unit)? = null,
    indicator: @Composable () -> Unit = { Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.size(16.dp).rotate(90f)) },
    choiceIndicator: (@Composable (T) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = label(selectedValue)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = homePreferenceStyle(), color = LocalContentColor.current)
            summary?.invoke()
        }
        Box(Modifier.weight(1f, fill = false)) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing().semantics {
                    contentDescription = title
                    stateDescription = currentLabel
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(currentLabel, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                indicator()
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (choice in choices) {
                    DropdownMenuItem(
                        text = { Text(label(choice)) },
                        onClick = { onSelect(choice); expanded = false },
                        modifier = Modifier.semantics { selected = choice == selectedValue },
                        trailingIcon = if (choiceIndicator != null) { { choiceIndicator(choice) } } else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun StylePaletteSwatch(palette: LauncherPalette) {
    val resolved = LocalContext.current.paletteColors(palette)
    if (!resolved.available) {
        Text("—")
        return
    }
    val light = resolved.light
    val dark = resolved.dark
    Canvas(Modifier.size(28.dp).clip(CircleShape)) {
        drawArc(light.primary, 0f, 90f, useCenter = true)
        drawArc(light.primaryContainer, 90f, 90f, useCenter = true)
        drawArc(dark.primary, 180f, 90f, useCenter = true)
        drawArc(dark.primaryContainer, 270f, 90f, useCenter = true)
    }
}

private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
    ThemeMode.AUTO -> R.string.settings_theme_auto
    ThemeMode.SCHEDULE -> R.string.settings_theme_schedule
}

private fun paletteLabel(palette: LauncherPalette): Int = when (palette) {
    LauncherPalette.SYSTEM -> R.string.settings_palette_system
    LauncherPalette.WALLPAPER -> R.string.settings_palette_wallpaper
    LauncherPalette.CUSTOM -> R.string.settings_palette_custom
    LauncherPalette.VESNA -> R.string.settings_palette_vesna
    LauncherPalette.OCEAN -> R.string.settings_palette_ocean
    LauncherPalette.SUNSET -> R.string.settings_palette_sunset
}

@Composable
private fun ThemeSettings(
    mode: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    autoTheme: AutoTheme?,
    locationEnhancement: Boolean,
    locationStatus: AutoLocationStatus,
    onLocationEnhancementChanged: (Boolean) -> Unit,
) {
    Text(
        text = stringResource(R.string.settings_theme),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    ThemeModeChooser(mode, onSelect, dropdown = false, autoTheme = autoTheme,
        locationEnhancement = locationEnhancement, locationStatus = locationStatus,
        onLocationEnhancementChanged = onLocationEnhancementChanged)
}

private val themeModeChoices = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.AUTO, ThemeMode.SCHEDULE)

@Composable
internal fun ThemeModeChooser(
    mode: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    dropdown: Boolean,
    autoTheme: AutoTheme? = null,
    locationEnhancement: Boolean = false,
    locationStatus: AutoLocationStatus = AutoLocationStatus.OFF,
    onLocationEnhancementChanged: (Boolean) -> Unit = {},
) {
    var scheduleOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val preferences = remember(context) { AppearancePreferences(context) }
    var schedule by remember(context) { mutableStateOf(preferences.themeSchedule) }
    val automatic = if (mode == ThemeMode.AUTO) autoTheme ?: AutoTheme.forTime(ThemeTimeSource.nowZoned()) else null
    val summary = if (automatic == null) null else autoThemeSummaryText(automatic)
    val choose: (ThemeMode) -> Unit = { choice ->
        if (choice == ThemeMode.SCHEDULE) scheduleOpen = true
        else onSelect(choice)
    }
    if (dropdown) {
        StyleChoiceRow(
            title = stringResource(R.string.settings_style_mode),
            selectedValue = mode,
            choices = themeModeChoices,
            onSelect = choose,
            label = { choice ->
                stringResource(if (choice == ThemeMode.SYSTEM) R.string.settings_style_follow_system else themeLabel(choice))
            },
            summary = if (summary == null) null else { { AutoThemeSummary(summary) } },
        )
    } else {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (choice in themeModeChoices) {
                val selected = choice == mode
                val label = stringResource(themeLabel(choice))
                val accessibleLabel = if (choice == ThemeMode.AUTO && summary != null) "$label\n$summary" else label
                ListItem(
                    headlineContent = { Text(label) },
                    supportingContent = if (choice == ThemeMode.AUTO && summary != null) { { AutoThemeSummary(summary) } } else null,
                    leadingContent = { RadioButton(selected = selected, onClick = null) },
                    modifier = Modifier.vesnaFocusRing(radius = 12.dp)
                        .clearAndSetSemantics {
                            contentDescription = accessibleLabel
                            role = Role.RadioButton
                            toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
                            onClick { choose(choice); true }
                        }
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { choose(choice) }),
                )
            }
        }
    }
    if (dropdown && mode == ThemeMode.SCHEDULE) {
        val format = android.text.format.DateFormat.getTimeFormat(context).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        Column(
            Modifier.fillMaxWidth().heightIn(min = 68.dp).vesnaFocusRing()
                .clickable(role = Role.Button) { schedule = preferences.themeSchedule; scheduleOpen = true }
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Text(stringResource(R.string.settings_theme_schedule), style = homePreferenceStyle(), color = MaterialTheme.colorScheme.onSurface)
            Text(
                stringResource(
                    R.string.settings_theme_schedule_summary,
                    format.format(java.util.Date(schedule.dayMinutes * 60_000L)),
                    format.format(java.util.Date(schedule.nightMinutes * 60_000L)),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (mode == ThemeMode.AUTO) {
        SettingsSwitch(R.string.settings_theme_location, R.string.settings_theme_location_detail, locationEnhancement, onLocationEnhancementChanged)
        if (locationEnhancement) {
            val status = when (locationStatus) {
                AutoLocationStatus.AVAILABLE -> R.string.settings_theme_location_active
                AutoLocationStatus.PERMISSION_REQUIRED -> R.string.settings_theme_location_permission
                AutoLocationStatus.LOCATION_DISABLED -> R.string.settings_theme_location_disabled
                AutoLocationStatus.FINDING -> R.string.settings_theme_location_finding
                AutoLocationStatus.OFF, AutoLocationStatus.UNAVAILABLE -> R.string.settings_theme_location_unavailable
            }
            Text(stringResource(status), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
    if (scheduleOpen) {
        ThemeScheduleDialog(
            initial = preferences.themeSchedule,
            onDismiss = { scheduleOpen = false },
            onConfirm = {
                preferences.themeSchedule = it
                schedule = it
                scheduleOpen = false
                onSelect(ThemeMode.SCHEDULE)
            },
        )
    }
}

@Composable
private fun autoThemeSummaryText(automatic: AutoTheme): String {
    val context = LocalContext.current
    val format = android.text.format.DateFormat.getTimeFormat(context).apply {
        timeZone = java.util.TimeZone.getTimeZone(automatic.zone)
    }
    val day = when {
        automatic.alwaysDark == false -> stringResource(R.string.settings_theme_auto_all_day)
        automatic.sunrise != null -> format.format(java.util.Date.from(automatic.sunrise))
        else -> stringResource(R.string.settings_theme_auto_no_transition)
    }
    val night = when {
        automatic.alwaysDark == true -> stringResource(R.string.settings_theme_auto_all_day)
        automatic.sunset != null -> format.format(java.util.Date.from(automatic.sunset))
        else -> stringResource(R.string.settings_theme_auto_no_transition)
    }
    return stringResource(R.string.settings_theme_auto_summary, automatic.zone.id, day, night) + "\n" +
        stringResource(if (automatic.estimated) R.string.settings_theme_auto_estimated else R.string.settings_theme_auto_location)
}

@Composable
private fun AutoThemeSummary(summary: String) {
    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun IconStyleLink(onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_icon_style), style = homePreferenceStyle()) },
        supportingContent = { Text(stringResource(R.string.settings_icon_style_detail)) },
        trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), null) },
        modifier = Modifier.heightIn(min = 64.dp).vesnaFocusRing()
            .clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun PaletteSettings(chosen: LauncherPalette, onSelect: (LauncherPalette) -> Unit) {
    val context = LocalContext.current
    var custom by rememberSaveable { mutableStateOf(false) }
    Text(
        text = stringResource(R.string.settings_palette),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (palette in paletteChoices) {
            val selected = palette == chosen
            val label = stringResource(paletteLabel(palette))
            val available = palette != chosen || context.paletteColors(palette).available
            ListItem(
                headlineContent = { Text(label) },
                supportingContent = if (available) null else {
                    { Text(stringResource(R.string.settings_palette_unavailable)) }
                },
                leadingContent = { RadioButton(selected = selected, onClick = null) },
                modifier = Modifier.vesnaFocusRing(radius = 12.dp)
                    .selectable(selected = selected, role = Role.RadioButton) {
                        if (palette == LauncherPalette.CUSTOM) custom = true else onSelect(palette)
                    },
            )
        }
    }
    if (custom) CustomPaletteDialog(
        seed = AppearancePreferences(context).customPaletteSeed,
        onDismiss = { custom = false },
        onConfirm = {
            AppearancePreferences(context).customPaletteSeed = it
            custom = false
            onSelect(LauncherPalette.CUSTOM)
        },
    )
}

@Composable
private fun SettingsSwitch(
    @StringRes title: Int,
    @StringRes summary: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val label = if (enabled) Modifier else Modifier.alpha(0.38f)
    ListItem(
        headlineContent = { Text(stringResource(title), label) },
        supportingContent = { Text(stringResource(summary), label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier
            .vesnaFocusRing(radius = 12.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
    )
}

@Composable
private fun DockBackgroundSettings(
    style: DockBackgroundStyle,
    onChange: ((DockBackgroundStyle) -> DockBackgroundStyle) -> Unit,
    palette: LauncherPalette,
    searchTarget: Int?,
) {
    val optionsTarget = when (searchTarget) {
        R.string.settings_dock_background_color, R.string.settings_dock_background_navigation,
        R.string.settings_dock_background_padding, R.string.settings_dock_corner_top_left,
        R.string.settings_dock_corner_top_right, R.string.settings_dock_corner_bottom_left,
        R.string.settings_dock_corner_bottom_right -> true
        else -> false
    }
    var expanded by rememberSaveable(searchTarget) { mutableStateOf(optionsTarget) }
    var colorExpanded by rememberSaveable(searchTarget) { mutableStateOf(searchTarget == R.string.settings_dock_background_color) }
    val label = stringResource(R.string.settings_dock_background)
    val options = stringResource(R.string.settings_dock_background_options)
    val expandedState = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    SearchTarget(searchTarget == R.string.settings_dock_background) {
        ListItem(
            modifier = Modifier.heightIn(min = 72.dp),
            headlineContent = { Text(label, style = homePreferenceStyle()) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { expanded = !expanded }, modifier = Modifier.vesnaFocusRing()
                        .semantics { contentDescription = options; stateDescription = expandedState }) {
                        Icon(painterResource(R.drawable.ic_settings_forward), null,
                            modifier = Modifier.rotate(if (expanded) -90f else 90f))
                    }
                    Box(
                        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).vesnaFocusRing()
                            .toggleable(value = style.enabled, role = Role.Switch) { value -> onChange { it.copy(enabled = value) } }
                            .clearAndSetSemantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        Switch(checked = style.enabled, onCheckedChange = null)
                    }
                }
            },
        )
    }
    if (expanded) {
        SearchTarget(searchTarget == R.string.settings_dock_background_navigation) {
            HomeLabelCheckbox(R.string.settings_dock_background_navigation, style.drawBehindNavigationBar, true) { value ->
                onChange { it.copy(drawBehindNavigationBar = value) }
            }
        }
        SearchTarget(searchTarget == R.string.settings_dock_background_padding) {
            HomeLabelCheckbox(R.string.settings_dock_background_padding, style.padding, true) { value ->
                onChange { it.copy(padding = value) }
            }
        }
        SearchTarget(searchTarget == R.string.settings_dock_background_color) {
            val colorLabel = stringResource(R.string.settings_dock_background_color)
            val colorState = stringResource(if (colorExpanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
            ListItem(
                modifier = Modifier.heightIn(min = 56.dp).vesnaFocusRing().clickable(role = Role.Button) { colorExpanded = !colorExpanded }
                    .semantics { contentDescription = colorLabel; stateDescription = colorState },
                headlineContent = { Text(colorLabel, style = homePreferenceStyle()) },
                supportingContent = { Text(style.color?.let { java.lang.String.format(java.util.Locale.ROOT, "#%08X", it) }
                    ?: stringResource(R.string.settings_style_theme_default)) },
                trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), null,
                    modifier = Modifier.rotate(if (colorExpanded) -90f else 90f)) },
            )
        }
        if (colorExpanded) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                StyleColorPicker(
                    role = StyleColorRole.SURFACE, selected = style.color,
                    previewSurface = MaterialTheme.colorScheme.surfaceContainerHigh, palette = palette,
                    minimumContrast = MIN_STYLE_TEXT_CONTRAST, onMinimumTextToneDifferenceChange = {},
                    selectionKey = "dock_background",
                    onSelect = { value -> onChange { it.copy(color = value) } },
                )
            }
        }
        DockBackgroundCorner(R.string.icon_corner_top_left, R.string.settings_dock_corner_top_left, style.topLeft,
            searchTarget == R.string.settings_dock_corner_top_left) { change -> onChange { it.copy(topLeft = change(it.topLeft)) } }
        DockBackgroundCorner(R.string.icon_corner_top_right, R.string.settings_dock_corner_top_right, style.topRight,
            searchTarget == R.string.settings_dock_corner_top_right) { change -> onChange { it.copy(topRight = change(it.topRight)) } }
        DockBackgroundCorner(R.string.icon_corner_bottom_left, R.string.settings_dock_corner_bottom_left, style.bottomLeft,
            searchTarget == R.string.settings_dock_corner_bottom_left) { change -> onChange { it.copy(bottomLeft = change(it.bottomLeft)) } }
        DockBackgroundCorner(R.string.icon_corner_bottom_right, R.string.settings_dock_corner_bottom_right, style.bottomRight,
            searchTarget == R.string.settings_dock_corner_bottom_right) { change -> onChange { it.copy(bottomRight = change(it.bottomRight)) } }
    }
}

@Composable
private fun DockBackgroundCorner(
    @StringRes label: Int,
    @StringRes description: Int,
    corner: IconCorner,
    highlighted: Boolean,
    onChange: ((IconCorner) -> IconCorner) -> Unit,
) {
    val name = stringResource(label)
    val accessibleName = stringResource(description)
    val percent = stringResource(R.string.icon_corner_percent, corner.percent)
    val typeLabel = stringResource(R.string.settings_dock_corner_type, name)
    val type = stringResource(when (corner.type) {
        IconCornerType.ROUND -> R.string.icon_shape_round
        IconCornerType.CROP -> R.string.icon_shape_crop
        IconCornerType.SQUIRCLE -> R.string.icon_shape_squircle
    })
    var menuExpanded by remember { mutableStateOf(false) }
    DockGeometrySearchTarget(highlighted) { targetModifier ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = homePreferenceStyle())
                Text(percent, style = homePreferenceStyle())
            }
            Column(targetModifier.fillMaxWidth()) {
                if (highlighted) {
                    Text(stringResource(R.string.settings_search_match), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DockCornerStepButton(false, corner.percent > 0, name) { onChange { it.copy(percent = (it.percent - 1).coerceAtLeast(0)) } }
                    Slider(
                        value = corner.percent.toFloat(), onValueChange = { value -> onChange { it.copy(percent = value.roundToInt()) } },
                        valueRange = 0f..100f, steps = 99,
                        modifier = Modifier.weight(1f).vesnaFocusRing().clearAndSetSemantics {
                            contentDescription = accessibleName
                            stateDescription = percent
                            progressBarRangeInfo = ProgressBarRangeInfo(corner.percent.toFloat(), 0f..100f, 99)
                            setProgress { target ->
                                if (target.isNaN()) false else {
                                    val next = target.coerceIn(0f, 100f).roundToInt()
                                    if (next == corner.percent) false else {
                                        onChange { it.copy(percent = next) }
                                        true
                                    }
                                }
                            }
                        },
                    )
                    DockCornerStepButton(true, corner.percent < 100, name) { onChange { it.copy(percent = (it.percent + 1).coerceAtMost(100)) } }
                }
            }
            Box {
                OutlinedButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.vesnaFocusRing().semantics { contentDescription = typeLabel; stateDescription = type },
                ) {
                    Text(type)
                    Spacer(Modifier.width(8.dp))
                    Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.rotate(90f))
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    listOf(IconCornerType.ROUND, IconCornerType.CROP, IconCornerType.SQUIRCLE).forEach { choice ->
                        DropdownMenuItem(
                            text = { Text(stringResource(when (choice) {
                                IconCornerType.ROUND -> R.string.icon_shape_round
                                IconCornerType.CROP -> R.string.icon_shape_crop
                                IconCornerType.SQUIRCLE -> R.string.icon_shape_squircle
                            })) },
                            onClick = { menuExpanded = false; onChange { it.copy(type = choice) } },
                            modifier = Modifier.semantics { selected = choice == corner.type },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockCornerStepButton(increase: Boolean, enabled: Boolean, corner: String, onClick: () -> Unit) {
    val description = stringResource(if (increase) R.string.settings_dock_corner_increase else R.string.settings_dock_corner_decrease, corner)
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = description }) {
        Canvas(Modifier.size(20.dp)) {
            drawCircle(if (enabled) colors.primary else colors.outlineVariant)
            val ink = if (enabled) colors.onPrimary else colors.onSurfaceVariant
            val half = 5.dp.toPx()
            val stroke = 2.dp.toPx()
            drawLine(ink, Offset(center.x - half, center.y), Offset(center.x + half, center.y), stroke, StrokeCap.Round)
            if (increase) drawLine(ink, Offset(center.x, center.y - half), Offset(center.x, center.y + half), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun DockSettingsSwitch(
    @StringRes title: Int,
    @StringRes description: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val accessibilityLabel = stringResource(description)
    ListItem(
        headlineContent = { Text(stringResource(title), style = homePreferenceStyle()) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .clearAndSetSemantics { contentDescription = accessibilityLabel },
    )
}

@Composable
internal fun SmartFoldersSetting(store: DrawerGroupsStore, highlighted: Boolean = false) {
    val context = LocalContext.current.applicationContext
    val groups by store.state.collectAsState()
    val scope = remember(context) { VesnaApplication.graph(context).applicationScope }
    val saveMutex = remember(store) { Mutex() }
    SearchTarget(highlighted) {
        SettingsSwitch(
            R.string.settings_smart_folders, R.string.settings_smart_folders_detail,
            groups.smartFoldersEnabled, { enabled ->
                scope.launch(Dispatchers.Main.immediate) {
                    try {
                        saveMutex.withLock { withContext(Dispatchers.IO) { store.setSmartFoldersEnabled(enabled) } }
                    } catch (_: IOException) {
                        Toast.makeText(context, R.string.drawer_groups_save_failed, Toast.LENGTH_LONG).show()
                    }
                }
            },
        )
    }
}

/** Home button and gesture action bindings. */
@Composable
internal fun GesturesSettings(
    bindings: Map<GestureId, GestureAction>,
    onBind: (GestureId, GestureAction) -> Unit,
    homeButtonBinding: GestureAction,
    onHomeButtonBindingChanged: (GestureAction) -> Unit,
    homeButtonMainPageOnly: Boolean,
    onHomeButtonMainPageOnlyChanged: (Boolean) -> Unit,
    titleColor: Color,
    detailColor: Color,
    minimumTextContrast: Int,
) {
    GestureSettingsContent(
        bindings, onBind, homeButtonBinding, onHomeButtonBindingChanged,
        homeButtonMainPageOnly, onHomeButtonMainPageOnlyChanged,
        titleColor, detailColor, minimumTextContrast,
    )
}

@Composable
internal fun PageIndicatorRow(style: PageIndicator, onSelect: (PageIndicator) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val choices = listOf(
        PageIndicator.NONE to R.string.settings_page_indicator_none,
        PageIndicator.CIRCLE to R.string.settings_page_indicator_circle,
        PageIndicator.DOT to R.string.settings_page_indicator_dot,
        PageIndicator.LINE to R.string.settings_page_indicator_line,
        PageIndicator.COUNTER to R.string.settings_page_indicator_counter,
    )
    val title = stringResource(R.string.settings_page_indicator)
    val currentLabel = stringResource(choices.first { it.first == style }.second)

    @Composable
    fun Preview(choice: PageIndicator) {
        when (choice) {
            PageIndicator.NONE -> Text(stringResource(R.string.settings_page_indicator_none))
            PageIndicator.COUNTER -> Text(stringResource(R.string.settings_page_indicator_counter))
            else -> {
                val color = MaterialTheme.colorScheme.onSurface
                Canvas(Modifier.width(40.dp).height(24.dp)) {
                    when (choice) {
                        PageIndicator.LINE -> drawLine(
                            color = color,
                            start = Offset(center.x - 18.dp.toPx(), center.y),
                            end = Offset(center.x + 18.dp.toPx(), center.y),
                            strokeWidth = 1.5.dp.toPx(),
                        )
                        PageIndicator.CIRCLE, PageIndicator.DOT -> {
                            for (index in -1..1) {
                                drawCircle(
                                    color = color,
                                    radius = if (choice == PageIndicator.CIRCLE && index == 0) 4.dp.toPx() else 3.dp.toPx(),
                                    center = Offset(center.x + index * 15.dp.toPx(), center.y),
                                )
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }

    @Composable
    fun Choice() {
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing().clearAndSetSemantics {
                    contentDescription = title
                    stateDescription = currentLabel
                    role = Role.Button
                    onClick { expanded = true; true }
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Preview(style)
                Spacer(Modifier.width(8.dp))
                Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.size(16.dp).rotate(90f))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for ((choice, label) in choices) {
                    val choiceLabel = stringResource(label)
                    DropdownMenuItem(
                        text = { Preview(choice) },
                        onClick = { onSelect(choice); expanded = false },
                        modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                            contentDescription = choiceLabel
                            selected = choice == style
                            role = Role.RadioButton
                            onClick { onSelect(choice); expanded = false; true }
                        },
                    )
                }
            }
        }
    }

    @Composable
    fun Description(modifier: Modifier = Modifier) {
        Column(modifier) {
            Text(title, style = homePreferenceStyle(), modifier = Modifier.semantics { heading() })
            Text(
                stringResource(R.string.settings_page_indicator_summary),
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp),
            )
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 8.dp, vertical = 8.dp)) {
        if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.5f) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Description()
                Box(Modifier.align(Alignment.End)) { Choice() }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Description(Modifier.weight(1f))
                Choice()
            }
        }
    }
}

@Composable
internal fun WallpaperScrollRow(mode: WallpaperScroll, onSelect: (WallpaperScroll) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val title = stringResource(R.string.settings_wallpaper_scroll)
    val currentLabel = stringResource(mode.label)
    @Composable
    fun Choice() {
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing().clearAndSetSemantics {
                    contentDescription = title
                    stateDescription = currentLabel
                    role = Role.Button
                    onClick { expanded = true; true }
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(currentLabel, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.size(16.dp).rotate(90f))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (choice in WallpaperScroll.entries) {
                    val choiceLabel = stringResource(choice.label)
                    DropdownMenuItem(
                        text = { Text(choiceLabel) },
                        onClick = { onSelect(choice); expanded = false },
                        modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                            contentDescription = choiceLabel
                            selected = choice == mode
                            role = Role.RadioButton
                            onClick { onSelect(choice); expanded = false; true }
                        },
                    )
                }
            }
        }
    }
    @Composable
    fun Description(modifier: Modifier = Modifier) {
        Column(modifier) {
            Text(title, style = homePreferenceStyle(), modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.settings_wallpaper_scroll_detail), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 8.dp, vertical = 8.dp)) {
        if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.5f) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Description()
                Box(Modifier.align(Alignment.End)) { Choice() }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Description(Modifier.weight(1f))
                Choice()
            }
        }
    }
}

@Composable
internal fun PageTransitionRow(transition: PageTransition, @StringRes detail: Int = R.string.settings_page_transition_detail, onSelect: (PageTransition) -> Unit) {
    TransitionRow(
        title = stringResource(R.string.settings_page_transition),
        detail = stringResource(detail),
        transition = transition,
        choices = PageTransition.entries,
        label = {
            when (it) {
                PageTransition.NONE -> R.string.page_effect_none
                PageTransition.SIMPLE -> R.string.page_effect_simple
                PageTransition.CUBE -> R.string.page_effect_cube
                PageTransition.CARD_STACK -> R.string.page_effect_card_stack
                PageTransition.TABLET -> R.string.page_effect_tablet
                PageTransition.REVOLVING_DOOR -> R.string.page_effect_revolving_door
                PageTransition.FLIP -> R.string.page_effect_flip
                PageTransition.FLIP_VERTICAL -> R.string.page_effect_flip_vertical
                PageTransition.IN_AND_OUT -> R.string.page_effect_in_and_out
            }
        },
        onSelect = onSelect,
    ) { PageTransitionIllustration(it) }
}

@Composable
internal fun AppLaunchAnimationRow(animation: AppLaunchAnimation, onSelect: (AppLaunchAnimation) -> Unit) {
    TransitionRow(
        title = stringResource(R.string.settings_app_launch_animation),
        detail = stringResource(R.string.settings_app_launch_animation_detail),
        transition = animation,
        choices = AppLaunchAnimation.entries,
        label = { it.label },
        onSelect = onSelect,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T : Enum<T>> TransitionRow(
    title: String,
    detail: String,
    transition: T,
    choices: List<T>,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    illustration: (@Composable (T) -> Unit)? = null,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(transition) }
    val contentColor = LocalContentColor.current
    ListItem(
        headlineContent = { Text(title, style = homePreferenceStyle(), color = contentColor) },
        supportingContent = {
            Text(detail, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp), color = contentColor)
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = contentColor,
            supportingColor = contentColor,
        ),
        modifier = modifier.heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp)
            .clickable(role = Role.Button) {
                draft = transition
                editing = true
            },
    )
    if (editing) {
        val dialogDensity = LocalDensity.current
        val dialogDirection = LocalLayoutDirection.current
        Dialog(onDismissRequest = { editing = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            CompositionLocalProvider(LocalDensity provides dialogDensity, LocalLayoutDirection provides dialogDirection) {
                val window = (LocalView.current.parent as DialogWindowProvider).window
                val configuration = androidx.compose.ui.platform.LocalConfiguration.current
                val densityRatio = LocalContext.current.resources.displayMetrics.density / LocalDensity.current.density
                val dialogWidth = minOf(400.dp, (configuration.screenWidthDp * densityRatio).dp - 48.dp)
                val maxDialogHeight = (configuration.screenHeightDp * densityRatio).dp - 32.dp
                SideEffect { window.setDimAmount(0.32f) }
                Surface(
                    modifier = Modifier.width(dialogWidth).heightIn(max = maxDialogHeight).semantics { paneTitle = title },
                    shape = RoundedCornerShape(28.dp),
                    color = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer, 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column {
                        Column(
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                title,
                                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 24.dp)
                                    .semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = TextAlign.Center,
                            )
                            if (illustration != null) {
                                Spacer(Modifier.height(30.dp))
                                Surface(
                                    modifier = Modifier.size(134.dp).clearAndSetSemantics { },
                                    shape = RoundedCornerShape(3.dp),
                                    shadowElevation = 2.dp,
                                ) {
                                    illustration(draft)
                                }
                                Spacer(Modifier.height(16.dp))
                            }
                            Column(Modifier.fillMaxWidth().selectableGroup()) {
                                for (choice in choices) {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                            .vesnaFocusRing(radius = 8.dp)
                                            .selectable(
                                                selected = draft == choice,
                                                role = Role.RadioButton,
                                                onClick = { draft = choice },
                                            )
                                            .padding(start = 20.dp, end = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(stringResource(label(choice)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        RadioButton(
                                            selected = draft == choice,
                                            onClick = null,
                                            colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary, unselectedColor = MaterialTheme.colorScheme.onSurface),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        HorizontalDivider()
                        FlowRow(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                onClick = { editing = false },
                                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(),
                            ) {
                                Text(stringResource(R.string.settings_workspace_grid_cancel))
                            }
                            TextButton(
                                onClick = {
                                    onSelect(draft)
                                    editing = false
                                },
                                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(),
                            ) {
                                Text(stringResource(R.string.drawer_groups_ok))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerTransitionIllustration(effect: DrawerTransition, searchBarPlacement: DrawerTabBarPlacement) {
    val context = LocalContext.current
    val progress = remember { Animatable(1f) }
    LaunchedEffect(effect) {
        if (AnimationPolicy.isEnabled(context)) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 250, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
        } else {
            progress.snapTo(1f)
        }
    }
    AndroidView(
        factory = { TransitionPreviewPage(it, false).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
        modifier = Modifier.fillMaxSize(),
    )
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxSize().graphicsLayer {
        val remaining = 1f - progress.value
        translationY = if (effect == DrawerTransition.SLIDE_UP) size.height * remaining else 0f
        alpha = if (effect == DrawerTransition.SLIDE_UP) 1f else progress.value
        scaleX = if (effect == DrawerTransition.ZOOM) 1f - (1f - DrawerTransition.ZOOM_START_SCALE) * remaining else 1f
        scaleY = scaleX
    }) {
        drawRect(colors.surface)
        val unit = size.minDimension / 120f
        if (searchBarPlacement != DrawerTabBarPlacement.NONE) {
            val top = if (searchBarPlacement == DrawerTabBarPlacement.TOP) 10f else 94f
            drawRoundRect(colors.secondaryContainer, Offset(10f * unit, top * unit), Size(100f * unit, 16f * unit), CornerRadius(8f * unit))
        }
        val firstRow = if (searchBarPlacement == DrawerTabBarPlacement.TOP) 1 else 0
        val lastRow = if (searchBarPlacement == DrawerTabBarPlacement.BOTTOM) 2 else 3
        for (row in firstRow..lastRow) for (column in 0..3) {
            val center = Offset((18f + column * 28f) * unit, (18f + row * 28f) * unit)
            drawCircle(if ((row + column) % 2 == 0) colors.primary else colors.tertiary, 8f * unit, center)
        }
    }
}

@Composable
private fun PageTransitionIllustration(effect: PageTransition) {
    val context = LocalContext.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1 else -1
    val progress = remember { Animatable(1f) }
    var previousEffect by remember { mutableStateOf(effect) }
    var targetPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(effect) {
        if (effect != previousEffect) {
            previousEffect = effect
            targetPage = 1 - targetPage
            if (effect == PageTransition.NONE || !AnimationPolicy.isEnabled(context)) {
                progress.snapTo(1f)
            } else {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(durationMillis = 250, easing = LinearOutSlowInEasing))
            }
        }
    }
    AndroidView(
        factory = { PageTransitionPreview(it) },
        update = { it.show(effect, progress.value, targetPage, direction) },
        modifier = Modifier.fillMaxSize(),
    )
}

private class PageTransitionPreview(context: Context) : FrameLayout(context) {
    private val pages = arrayOf(TransitionPreviewPage(context, false), TransitionPreviewPage(context, true))
    private var effect = PageTransition.SIMPLE
    private var progress = 1f
    private var target = 0
    private var direction = -1

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        clipChildren = true
        pages.forEach { addView(it, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
    }

    fun show(effect: PageTransition, progress: Float, target: Int, direction: Int) {
        this.effect = effect
        this.progress = progress
        this.target = target
        this.direction = direction
        updatePages()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updatePages()
    }

    private fun updatePages() {
        if (width == 0 || height == 0) return
        val incoming = pages[target]
        val outgoing = pages[1 - target]
        if (indexOfChild(incoming) != childCount - 1) bringChildToFront(incoming)
        applyWorkspacePageEffect(effect, progress, direction, width.toFloat(), height / 2f, outgoing, incoming)
    }
}

private class TransitionPreviewPage(context: Context, private val alternate: Boolean) : View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val landscape = android.graphics.Path()

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.scale(width / 120f, height / 120f)
        paint.color = android.graphics.Color.rgb(46, 66, 74)
        canvas.drawRect(0f, 0f, 120f, 120f, paint)
        landscape.reset()
        landscape.moveTo(0f, 76f)
        landscape.lineTo(120f, 2f)
        landscape.lineTo(120f, 43f)
        landscape.lineTo(0f, 90f)
        landscape.close()
        paint.color = android.graphics.Color.rgb(159, 131, 119)
        canvas.drawPath(landscape, paint)
        landscape.reset()
        landscape.moveTo(0f, 90f)
        landscape.lineTo(120f, 43f)
        landscape.lineTo(120f, 120f)
        landscape.lineTo(0f, 120f)
        landscape.close()
        paint.color = android.graphics.Color.rgb(60, 167, 176)
        canvas.drawPath(landscape, paint)
        paint.color = android.graphics.Color.WHITE
        if (!alternate) canvas.drawRoundRect(9f, 9f, 111f, 41f, 3f, 3f, paint)
        val rows = if (alternate) 1 else 2
        for (row in 0 until rows) {
            for (column in 0 until 4) {
                val x = 9f + column * 27f
                val y = 65f + (row + 2 - rows) * 27f
                canvas.drawRoundRect(x, y, x + 18f, y + 18f, 3f, 3f, paint)
            }
        }
        canvas.restoreToCount(save)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeLabelOptions(
    percent: Int,
    onPercentChanged: (Int) -> Unit,
    font: LabelFont,
    onFontChanged: (LabelFont) -> Unit,
    shadow: Boolean,
    onShadowChanged: (Boolean) -> Unit,
    singleLine: Boolean,
    onSingleLineChanged: (Boolean) -> Unit,
    enabled: Boolean,
    searchTarget: Int?,
) {
    val size: @Composable () -> Unit = {
        SearchTarget(searchTarget == R.string.settings_label_font_size) {
            val title = stringResource(R.string.settings_label_font_size)
            val value = stringResource(R.string.settings_icon_size_value, percent)
            val colors = MaterialTheme.colorScheme
            val steps = LabelFontScale.steps
            val range = steps.first().toFloat()..steps.last().toFloat()
            Column(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.settings_label_size_short), style = homePreferenceStyle())
                Slider(
                    value = percent.toFloat(),
                    onValueChange = { onPercentChanged(LabelFontScale.coerce(it.toInt())) },
                    valueRange = range,
                    steps = steps.size - 2,
                    enabled = enabled,
                    thumb = { Box(Modifier.size(20.dp).background(if (enabled) colors.primary else colors.outline, CircleShape)) },
                    track = { state ->
                        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                            val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                            val end = size.width - start
                            val y = size.height / 2
                            val amount = (state.value - state.valueRange.start) / (state.valueRange.endInclusive - state.valueRange.start)
                            drawLine(colors.outlineVariant, Offset(start, y), Offset(end, y), 2.dp.toPx(), StrokeCap.Round)
                            if (amount > 0f) drawLine(if (enabled) colors.primary else colors.outline, Offset(start, y), Offset(start + (end - start) * amount, y), 2.dp.toPx(), StrokeCap.Round)
                            repeat(7) { index ->
                                drawCircle(colors.onSurfaceVariant.copy(alpha = if (enabled) 0.55f else 0.25f), 3.dp.toPx(), Offset(start + (end - start) * index / 6f, y))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing().clearAndSetSemantics {
                        contentDescription = title
                        stateDescription = value
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            percent.toFloat().coerceIn(range.start, range.endInclusive), range, steps.size - 2,
                        )
                        if (!enabled) {
                            disabled()
                        } else {
                            setProgress { target ->
                                if (target.isNaN()) false else {
                                    val next = LabelFontScale.coerce(target.coerceIn(range.start, range.endInclusive).toInt())
                                    if (next == percent) false else {
                                        onPercentChanged(next)
                                        true
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
    val fontChoice: @Composable () -> Unit = {
        SearchTarget(searchTarget == R.string.settings_label_font) {
            LabelFontRow(font, enabled, onFontChanged)
        }
    }
    val shadowChoice: @Composable () -> Unit = {
        SearchTarget(searchTarget == R.string.settings_label_shadow) {
            HomeLabelCheckbox(R.string.settings_label_shadow, shadow, enabled, onShadowChanged)
        }
    }
    val lineChoice: @Composable () -> Unit = {
        SearchTarget(searchTarget == R.string.settings_label_single_line) {
            HomeLabelCheckbox(R.string.settings_label_single_line, singleLine, enabled, onSingleLineChanged)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val sideBySide = maxWidth >= 280.dp && LocalDensity.current.fontScale < 1.4f
        Column(Modifier.fillMaxWidth()) {
            if (sideBySide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1.2f)) { size() }
                    Column(Modifier.weight(1f)) { fontChoice() }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f)) { shadowChoice() }
                    Column(Modifier.weight(1f)) { lineChoice() }
                }
            } else {
                size()
                fontChoice()
                shadowChoice()
                lineChoice()
            }
        }
    }
}

@Composable
private fun LabelFontRow(font: LabelFont, enabled: Boolean, onSelect: (LabelFont) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val title = stringResource(R.string.settings_label_font)
    val selectedLabel = stringResource(font.labelRes)
    val choices = listOf(LabelFont.CONDENSED, LabelFont.NORMAL, LabelFont.MEDIUM, LabelFont.LIGHT)
        .let { if (font in it) it else it + font }
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_label_font_short), style = homePreferenceStyle())
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing().clearAndSetSemantics {
                    contentDescription = title
                    stateDescription = selectedLabel
                    role = Role.Button
                    if (enabled) onClick { expanded = true; true } else disabled()
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(selectedLabel, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.size(16.dp).rotate(90f))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (choice in choices) {
                    DropdownMenuItem(
                        text = { Text(stringResource(choice.labelRes)) },
                        onClick = { expanded = false; onSelect(choice) },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { selected = choice == font },
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeLabelCheckbox(@StringRes label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f), style = homePreferenceStyle())
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun HomeSearchAssistantSetting() {
    val context = LocalContext.current
    val preferences = remember(context) { WorkspacePreferences(context) }
    var enabled by remember(preferences) { mutableStateOf(preferences.searchBarAssistantEnabled) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED) {
                enabled = preferences.searchBarAssistantEnabled
            }
        }
        preferences.registerListener(listener)
        enabled = preferences.searchBarAssistantEnabled
        onDispose { preferences.unregisterListener(listener) }
    }
    val label = stringResource(R.string.settings_search_bar_assistant)
    val detail = stringResource(R.string.settings_search_bar_assistant_detail)
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(detail) },
        trailingContent = { Checkbox(checked = enabled, onCheckedChange = null) },
        modifier = Modifier.vesnaFocusRing(radius = 12.dp)
            .toggleable(value = enabled, role = Role.Checkbox) { value ->
                preferences.searchBarAssistantEnabled = value
                enabled = value
            }
            .clearAndSetSemantics { contentDescription = "$label. $detail" },
    )
}

internal fun searchBarPlacementLabel(placement: HomeSearchBarPlacement): Int = when (placement) {
    HomeSearchBarPlacement.BELOW_DOCK -> R.string.settings_search_bar_below
    HomeSearchBarPlacement.ABOVE_DOCK -> R.string.settings_search_bar_above
    HomeSearchBarPlacement.OFF -> R.string.settings_search_bar_off
}

/** #186: the persistent Home search bar placement choice. */
@Composable
private fun SearchBarPlacementRow(
    placement: HomeSearchBarPlacement,
    onSelect: (HomeSearchBarPlacement) -> Unit,
    onOpenAppearance: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val choices = HomeSearchBarPlacement.entries.map { it to stringResource(searchBarPlacementLabel(it)) }
    val title = stringResource(R.string.settings_search_bar)
    val currentLabel = choices.first { it.first == placement }.second
    val menuDensity = LocalDensity.current
    val menuDirection = LocalLayoutDirection.current
    val appearanceLabel = stringResource(R.string.settings_home_search_appearance)

    @Composable
    fun Controls(modifier: Modifier = Modifier) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing().clearAndSetSemantics {
                        contentDescription = title
                        stateDescription = currentLabel
                        role = Role.Button
                        onClick { expanded = true; true }
                    },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(currentLabel, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    CompositionLocalProvider(LocalDensity provides menuDensity, LocalLayoutDirection provides menuDirection) {
                        for ((choice, choiceLabel) in choices) {
                            DropdownMenuItem(
                                text = { Text(choiceLabel) },
                                onClick = { onSelect(choice); expanded = false },
                                modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                                    contentDescription = choiceLabel
                                    selected = choice == placement
                                    role = Role.RadioButton
                                    onClick { onSelect(choice); expanded = false; true }
                                },
                            )
                        }
                    }
                }
            }
            IconButton(
                onClick = onOpenAppearance,
                modifier = Modifier.size(48.dp).vesnaFocusRing().semantics { contentDescription = appearanceLabel },
            ) {
                SettingsGraphic(SettingsGlyph.SETTINGS, MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        if (maxWidth < 380.dp || LocalDensity.current.fontScale >= 1.3f) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, Modifier.semantics { heading() }, style = homePreferenceStyle(), color = MaterialTheme.colorScheme.onSurface)
                Controls(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1.2f).semantics { heading() }, style = homePreferenceStyle(), color = MaterialTheme.colorScheme.onSurface)
                Controls(Modifier.weight(1f))
            }
        }
    }
}

/** A tappable settings row without state of its own (deep links, one-shot actions). */
@Composable
private fun SettingsActionRow(title: String, detail: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        modifier = Modifier
            .vesnaFocusRing(radius = 12.dp)
            .clickable(onClick = onClick),
    )
}

@Composable
private fun ResetSettingsRow(onResetSettings: suspend () -> Boolean) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    SettingsActionRow(
        title = stringResource(R.string.settings_reset),
        detail = stringResource(R.string.settings_reset_detail),
        onClick = { confirming = true },
    )
    if (!confirming && !resetting) return

    val scope = rememberCoroutineScope()
    var failed by rememberSaveable { mutableStateOf(false) }
    val dismiss = { if (!resetting) confirming = false }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.settings_reset_title)) },
        text = {
            key(failed) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (failed) {
                        Text(
                            stringResource(R.string.settings_reset_failed),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(stringResource(R.string.settings_reset_message))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (!resetting) {
                        confirming = false
                        resetting = true
                        failed = false
                        scope.launch {
                            failed = !onResetSettings()
                            confirming = failed
                            resetting = false
                        }
                    }
                },
                enabled = !resetting,
                modifier = Modifier.vesnaFocusRing(),
            ) { Text(stringResource(R.string.settings_reset_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = dismiss, enabled = !resetting, modifier = Modifier.vesnaFocusRing()) {
                Text(stringResource(R.string.settings_workspace_grid_cancel))
            }
        },
    )
}

/**
 * Export and restore of the workspace layout to a user-picked file
 * (ADR-BACKUP-1 part 1, #116). Export writes through the system file picker;
 * restore validates first and only applies after the previewed confirmation,
 * so cancel, an invalid file, or a failure always leaves the layout as it was.
 */
@Composable
private fun LayoutBackupSettings(
    onExportLayout: suspend (String) -> Boolean,
    onRestoreLayout: suspend (String) -> LayoutRestoreAttempt,
    onNovaRestoreLayout: suspend (String) -> LayoutRestoreAttempt,
    onConfirmRestore: suspend (LayoutRestorePreview) -> Boolean,
    exportTargeted: Boolean,
    restoreTargeted: Boolean,
    novaRestoreTargeted: Boolean,
) {
    val scope = rememberCoroutineScope()
    var showInvalidExport by remember { mutableStateOf(false) }
    var showExportDisclosure by rememberSaveable { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                showInvalidExport = !onExportLayout(uri.toString())
            }
        }
    }
    Column {
        SearchTarget(exportTargeted, revealTop = true) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_layout_export)) },
                supportingContent = { Text(stringResource(R.string.settings_layout_export_detail)) },
                modifier = Modifier
                    .vesnaFocusRing(radius = 12.dp)
                    .clickable { showExportDisclosure = true },
            )
        }
        Spacer(Modifier.height(8.dp))
        LayoutRestoreActions(onRestoreLayout, onNovaRestoreLayout, onConfirmRestore) { restore, importNova ->
            SearchTarget(restoreTargeted) {
                SettingsActionRow(stringResource(R.string.settings_layout_restore), stringResource(R.string.settings_layout_restore_detail), restore)
            }
            Spacer(Modifier.height(8.dp))
            SearchTarget(novaRestoreTargeted) {
                SettingsActionRow(stringResource(R.string.settings_layout_nova), stringResource(R.string.settings_layout_nova_detail), importNova)
            }
        }
    }

    if (showExportDisclosure) {
        AlertDialog(
            onDismissRequest = { showExportDisclosure = false },
            title = { Text(stringResource(R.string.settings_layout_export)) },
            text = { Text(stringResource(R.string.layout_export_photo_disclosure)) },
            confirmButton = {
                TextButton(onClick = {
                    showExportDisclosure = false
                    exportLauncher.launch("vesna-layout.json")
                }) { Text(stringResource(R.string.pin_icon_photo_backup_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { showExportDisclosure = false }) {
                    Text(stringResource(R.string.settings_workspace_grid_cancel))
                }
            },
        )
    }

    if (showInvalidExport) {
        AlertDialog(
            onDismissRequest = { showInvalidExport = false },
            title = { Text(stringResource(R.string.layout_export_failed_title)) },
            text = { Text(stringResource(R.string.layout_export_failed)) },
            confirmButton = {
                TextButton(onClick = { showInvalidExport = false }) {
                    Text(stringResource(R.string.settings_workspace_grid_cancel))
                }
            },
        )
    }
}

@Composable
private fun BackupRestoreExtras(
    onShareLayout: () -> Unit,
    onSetupReplayFinished: () -> Unit,
    shareTargeted: Boolean,
    replayTargeted: Boolean,
) {
    val context = LocalContext.current
    val workspace = remember(context) { WorkspacePreferences(context) }
    val drawer = remember(context) { DrawerPreferences(context) }
    val appearance = remember(context) { AppearancePreferences(context) }
    var showShareDisclosure by rememberSaveable { mutableStateOf(false) }
    var showReplaySetup by rememberSaveable { mutableStateOf(false) }

    SearchTarget(shareTargeted, revealTop = true) {
        SettingsActionRow(
            stringResource(R.string.settings_layout_share),
            stringResource(R.string.settings_layout_share_detail),
        ) { showShareDisclosure = true }
    }
    Spacer(Modifier.height(8.dp))
    SearchTarget(replayTargeted, revealTop = true) {
        SettingsActionRow(
            stringResource(R.string.settings_setup_replay),
            stringResource(R.string.settings_setup_replay_detail),
        ) { showReplaySetup = true }
    }

    if (showShareDisclosure) {
        AlertDialog(
            onDismissRequest = { showShareDisclosure = false },
            title = { Text(stringResource(R.string.settings_layout_share)) },
            text = { Text(stringResource(R.string.settings_layout_share_disclosure)) },
            confirmButton = {
                TextButton(onClick = {
                    showShareDisclosure = false
                    onShareLayout()
                }) { Text(stringResource(R.string.pin_icon_photo_backup_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { showShareDisclosure = false }) {
                    Text(stringResource(R.string.settings_workspace_grid_cancel))
                }
            },
        )
    }
    if (showReplaySetup) {
        FirstRunSetup(workspace, drawer, appearance, replay = true) {
            showReplaySetup = false
            onSetupReplayFinished()
        }
    }
}

@Composable
internal fun LayoutRestoreActions(
    onRestoreLayout: suspend (String) -> LayoutRestoreAttempt,
    onNovaRestoreLayout: suspend (String) -> LayoutRestoreAttempt,
    onConfirmRestore: suspend (LayoutRestorePreview) -> Boolean,
    content: @Composable (restore: () -> Unit, importNova: () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pendingRestore by remember { mutableStateOf<LayoutRestoreAttempt.Ready?>(null) }
    var rejected by remember { mutableStateOf<LayoutRestoreAttempt.Rejected?>(null) }
    var showRestoreFailed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var nova by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val read = if (nova) onNovaRestoreLayout else onRestoreLayout
                    when (val attempt = read(uri.toString())) {
                        is LayoutRestoreAttempt.Ready -> pendingRestore = attempt
                        is LayoutRestoreAttempt.Rejected -> rejected = attempt
                    }
                } finally {
                    busy = false
                }
            }
        }
    }
    fun pick(fromNova: Boolean) {
        nova = fromNova
        try {
            picker.launch(arrayOf(if (nova) "*/*" else "application/json"))
        } catch (_: android.content.ActivityNotFoundException) {
            showRestoreFailed = true
        }
    }
    content({ pick(false) }, { pick(true) })
    if (busy) {
        Dialog(onDismissRequest = {}) { androidx.compose.material3.CircularProgressIndicator() }
    }
    pendingRestore?.let { attempt ->
        RestorePreviewDialog(
            preview = attempt.preview,
            onDismiss = { pendingRestore = null },
            onConfirm = {
                pendingRestore = null
                busy = true
                scope.launch {
                    try {
                        if (!onConfirmRestore(attempt.preview)) showRestoreFailed = true
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
    rejected?.let { attempt ->
        AlertDialog(
            onDismissRequest = { rejected = null },
            title = { Text(stringResource(R.string.layout_restore_invalid_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.layout_restore_invalid))
                    attempt.reason?.let { reason ->
                        Text(reason, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { rejected = null }) {
                    Text(stringResource(R.string.settings_workspace_grid_cancel))
                }
            },
        )
    }
    if (showRestoreFailed) {
        AlertDialog(
            onDismissRequest = { showRestoreFailed = false },
            title = { Text(stringResource(R.string.layout_restore_failed_title)) },
            text = { Text(stringResource(R.string.layout_restore_failed)) },
            confirmButton = {
                TextButton(onClick = { showRestoreFailed = false }) {
                    Text(stringResource(R.string.settings_workspace_grid_cancel))
                }
            },
        )
    }
}

@Composable
internal fun RestorePreviewDialog(
    preview: LayoutRestorePreview,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.layout_restore_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.layout_restore_summary, preview.pageCount, preview.workspacePinCount, preview.dockPinCount, preview.folderCount))
                Text(stringResource(R.string.layout_restore_replaces, preview.replacedPinCount), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.layout_restore_excludes), style = MaterialTheme.typography.bodySmall)
                if (preview.snapshot.drawerOverrides != null) {
                    Text(stringResource(R.string.layout_restore_drawer_overrides), style = MaterialTheme.typography.bodySmall)
                }
                Text(stringResource(R.string.layout_restore_legacy_shortcuts), style = MaterialTheme.typography.bodySmall)
                if (preview.folderTitles.isNotEmpty()) {
                    Text(stringResource(R.string.layout_restore_folders, preview.folderTitles.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
                }
                if (preview.unavailablePackages.isNotEmpty()) {
                    Text(stringResource(R.string.layout_restore_unavailable, preview.unavailablePackages.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.layout_restore_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_workspace_grid_cancel)) }
        },
    )
}

@Composable
private fun LookFeelSystemBarSettings(searchTarget: Int?) {
    val context = LocalContext.current
    val preferences = remember(context) { AppearancePreferences(context) }
    var showBar by remember(preferences) { mutableStateOf(preferences.showNotificationBar) }
    var transparentBar by remember(preferences) { mutableStateOf(preferences.transparentNotificationBar) }
    var transparentNavigation by remember(preferences) { mutableStateOf(preferences.transparentNavigationBar) }
    var darkIcons by remember(preferences) { mutableStateOf(preferences.darkStatusIcons) }
    DisposableEffect(context, preferences) {
        val shared = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == AppearancePreferences.SHOW_NOTIFICATION_BAR) {
                showBar = preferences.showNotificationBar
            }
            if (key == null || key == AppearancePreferences.TRANSPARENT_NOTIFICATION_BAR) {
                transparentBar = preferences.transparentNotificationBar
            }
            if (key == null || key == AppearancePreferences.TRANSPARENT_NAVIGATION_BAR) {
                transparentNavigation = preferences.transparentNavigationBar
            }
            if (key == null || key == AppearancePreferences.DARK_STATUS_ICONS) {
                darkIcons = preferences.darkStatusIcons
            }
        }
        shared.registerOnSharedPreferenceChangeListener(listener)
        showBar = preferences.showNotificationBar
        transparentBar = preferences.transparentNotificationBar
        transparentNavigation = preferences.transparentNavigationBar
        darkIcons = preferences.darkStatusIcons
        onDispose { shared.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    HomeSettingsSection(R.string.settings_notification_bar_section, divider = true)
    SearchTarget(searchTarget == R.string.settings_show_notification_bar) {
        SettingsSwitch(R.string.settings_show_notification_bar, R.string.settings_show_notification_bar_detail, showBar, {
            preferences.showNotificationBar = it
            showBar = it
        })
    }
    SearchTarget(searchTarget == R.string.settings_transparent_notification_bar) {
        LookFeelCheckbox(R.string.settings_transparent_notification_bar, R.string.settings_transparent_notification_bar_detail, transparentBar) {
            preferences.transparentNotificationBar = it
            transparentBar = it
        }
    }
    SearchTarget(searchTarget == R.string.settings_transparent_navigation_bar) {
        LookFeelCheckbox(R.string.settings_transparent_navigation_bar, R.string.settings_transparent_navigation_bar_detail, transparentNavigation) {
            preferences.transparentNavigationBar = it
            transparentNavigation = it
        }
    }
    SearchTarget(searchTarget == R.string.settings_dark_status_icons) {
        var expanded by remember { mutableStateOf(false) }
        val title = stringResource(R.string.settings_dark_status_icons)
        val currentLabel = when (darkIcons) {
            DarkStatusIcons.AUTO -> stringResource(R.string.settings_dark_status_icons_auto)
            DarkStatusIcons.ON -> stringResource(R.string.settings_dark_status_icons_on)
            DarkStatusIcons.OFF -> stringResource(R.string.settings_dark_status_icons_off)
        }
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(stringResource(R.string.settings_dark_status_icons_detail)) },
            trailingContent = {
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing().semantics {
                            contentDescription = title
                            stateDescription = currentLabel
                        },
                    ) { Text(currentLabel) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        for (choice in DarkStatusIcons.entries) {
                            val label = when (choice) {
                                DarkStatusIcons.AUTO -> stringResource(R.string.settings_dark_status_icons_auto)
                                DarkStatusIcons.ON -> stringResource(R.string.settings_dark_status_icons_on)
                                DarkStatusIcons.OFF -> stringResource(R.string.settings_dark_status_icons_off)
                            }
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = { preferences.darkStatusIcons = choice; darkIcons = choice; expanded = false },
                                modifier = Modifier.semantics { selected = choice == darkIcons },
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun LookFeelCheckbox(@StringRes title: Int, @StringRes detail: Int, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(detail)) },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        modifier = Modifier.vesnaFocusRing(radius = 12.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange),
    )
}

@Composable
private fun DockGeometrySearchTarget(highlighted: Boolean, content: @Composable (Modifier) -> Unit) {
    if (!highlighted) {
        content(Modifier)
        return
    }
    val requester = remember { BringIntoViewRequester() }
    var placed by remember { mutableStateOf(false) }
    var revealed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(placed) {
        if (placed && !revealed) {
            requester.bringIntoView()
            revealed = true
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        content(Modifier.bringIntoViewRequester(requester).onPlaced { placed = true })
    }
}

/** Favorite slots per dock page; hidden columns retain their pins. */
@Composable
private fun DockCapacitySettings(
    capacity: Int,
    onCapacityChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    DockCountSetting(capacity, DockPages.MIN_CAPACITY, DockPages.MAX_CAPACITY, R.string.settings_dock_capacity, R.string.settings_dock_capacity_value, true, onCapacityChanged, modifier, highlighted)
}

@Composable
private fun DockPageCountSettings(
    pageCount: Int,
    onPageCountChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    DockCountSetting(pageCount, 1, DockPages.MAX_PAGES, R.string.settings_dock_pages, R.string.settings_dock_pages_value, false, onPageCountChanged, modifier, highlighted)
}

@Composable
private fun DockAdvancedSettings(searchTarget: Int?) {
    val context = LocalContext.current.applicationContext
    val dock = remember(context) { DockPreferences(context) }
    val workspace = remember(context) { WorkspacePreferences(context) }
    var infiniteScroll by remember { mutableStateOf(dock.infiniteScroll) }
    var overlay by remember { mutableStateOf(dock.displayAsOverlay) }
    var autoClose by remember { mutableStateOf(dock.autoCloseAfterLaunch) }
    var rememberPosition by remember { mutableStateOf(dock.rememberPosition) }
    val toggleDockGestureAvailable = remember(workspace) {
        workspace.homeButtonBinding == GestureAction.TOGGLE_DOCK ||
            GestureId.ALL.any { workspace.gestureBinding(it) == GestureAction.TOGGLE_DOCK }
    }
    HomeSettingsSection(R.string.settings_dock_advanced)
    SearchTarget(searchTarget == R.string.settings_dock_infinite_scroll) {
        SettingsSwitch(R.string.settings_dock_infinite_scroll, R.string.settings_dock_infinite_scroll_detail, infiniteScroll, {
            dock.infiniteScroll = it
            infiniteScroll = it
        })
    }
    SearchTarget(searchTarget == R.string.settings_dock_overlay) {
        SettingsSwitch(R.string.settings_dock_overlay, R.string.settings_dock_overlay_detail, overlay, {
            dock.displayAsOverlay = it
            overlay = it
        })
    }
    SearchTarget(searchTarget == R.string.settings_dock_auto_close) {
        SettingsSwitch(R.string.settings_dock_auto_close, R.string.settings_dock_auto_close_detail, autoClose, {
            dock.autoCloseAfterLaunch = it
            autoClose = it
        }, enabled = toggleDockGestureAvailable)
    }
    SearchTarget(searchTarget == R.string.settings_dock_remember_position) {
        SettingsSwitch(R.string.settings_dock_remember_position, R.string.settings_dock_remember_position_detail, rememberPosition, {
            dock.rememberPosition = it
            rememberPosition = it
        })
    }
}

@Composable
private fun NotificationBadgeSettings(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    accessGranted: Boolean,
    onAccess: () -> Unit,
    onTest: () -> Unit,
    searchTarget: Int?,
    palette: LauncherPalette,
    themeMode: ThemeMode,
) {
    val revision by NotificationBadges.updates.collectAsState()
    val style = remember(revision) { NotificationBadges.style }
    val size = remember(revision) { NotificationBadges.size }
    val position = remember(revision) { NotificationBadges.position }
    val numericCornerRadius = remember(revision) { NotificationBadges.numericCornerRadius }
    val numericOutline = remember(revision) { NotificationBadges.numericOutline }
    val dynamicImages = remember(revision) { NotificationBadges.dynamicImages }
    val popupContent = remember(revision) { NotificationBadges.popupContent }
    var choosingStyle by rememberSaveable { mutableStateOf(false) }
    var pendingStyle by rememberSaveable { mutableStateOf(style) }
    var additionalExpanded by rememberSaveable(searchTarget) { mutableStateOf(searchTarget == R.string.settings_badge_images || searchTarget == R.string.settings_notification_access) }
    var popupDisclosureVisible by rememberSaveable { mutableStateOf(false) }
    var enableBadgesAfterDisclosure by rememberSaveable { mutableStateOf(false) }

    SearchTarget(searchTarget == R.string.settings_notification_dots) {
        BadgeSettingsSwitch(R.string.settings_notification_dots, null, enabled) { value ->
            if (value && popupContent && !NotificationBadges.popupContentExplicit) {
                enableBadgesAfterDisclosure = true
                popupDisclosureVisible = true
            } else {
                onEnabledChange(value)
                if (value && !accessGranted) onAccess()
            }
        }
    }
    if (enabled && !accessGranted) BadgePermissionNotice(onAccess)
    SearchTarget(searchTarget == R.string.settings_badge_style) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_badge_style), style = homePreferenceStyle().copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp)) },
            supportingContent = { Text(stringResource(badgeStyleLabel(style)), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp, lineHeight = 16.sp)) },
            trailingContent = { BadgeStyleSample(style) },
            modifier = Modifier.vesnaFocusRing(radius = 12.dp).clickable { pendingStyle = style; choosingStyle = true },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
    if (choosingStyle) {
        AlertDialog(
            onDismissRequest = { choosingStyle = false },
            title = {
                Text(
                    stringResource(R.string.settings_badge_style),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    for (choice in BadgeStyle.entries) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 80.dp)
                                .vesnaFocusRing(radius = 12.dp)
                                .selectable(selected = choice == pendingStyle, role = Role.RadioButton) {
                                    pendingStyle = choice
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BadgeStyleSample(choice)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(badgeStyleLabel(choice)),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    stringResource(badgeStyleDescription(choice)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            RadioButton(selected = choice == pendingStyle, onClick = null)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (pendingStyle != NotificationBadges.style) NotificationBadges.style = pendingStyle
                        choosingStyle = false
                    },
                    modifier = Modifier.vesnaFocusRing(),
                ) {
                    Text(stringResource(R.string.drawer_groups_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { choosingStyle = false }, modifier = Modifier.vesnaFocusRing()) {
                    Text(stringResource(R.string.settings_workspace_grid_cancel))
                }
            },
        )
    }
    SearchTarget(searchTarget == R.string.settings_badge_size) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.4f) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    BadgePositionPicker(style, size, position, numericCornerRadius, numericOutline, revision)
                    BadgeSizePicker(size, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically) {
                    BadgePositionPicker(style, size, position, numericCornerRadius, numericOutline, revision)
                    BadgeSizePicker(size)
                }
            }
        }
    }
    SearchTarget(searchTarget == R.string.settings_badge_popup) {
        BadgeSettingsSwitch(R.string.settings_badge_popup, R.string.settings_badge_popup_detail,
            popupContent) { value ->
                if (value) {
                    enableBadgesAfterDisclosure = false
                    popupDisclosureVisible = true
                } else {
                    NotificationBadges.popupContent = false
                }
            }
        if (popupContent && !NotificationBadges.popupContentExplicit) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = {
                    enableBadgesAfterDisclosure = false
                    popupDisclosureVisible = true
                }, modifier = Modifier.vesnaFocusRing()) { Text(stringResource(R.string.settings_badge_popup_review)) }
            }
        }
    }
    SearchTarget(searchTarget == R.string.settings_badge_test) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_badge_test), style = homePreferenceStyle().copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp)) },
            supportingContent = { Text(stringResource(R.string.settings_badge_test_detail), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp, lineHeight = 16.sp)) },
            modifier = Modifier.vesnaFocusRing(radius = 12.dp).clickable(role = Role.Button, onClick = onTest),
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
    if (style == BadgeStyle.NUMERIC) {
        NumericBadgeControls(numericCornerRadius, numericOutline)
        NumericBadgeColors(palette, revision, numericOutline, themeMode)
    }
    val expansionState = stringResource(if (additionalExpanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    ListItem(
        headlineContent = { Text(stringResource(R.string.feed_more), style = homePreferenceStyle()) },
        supportingContent = { Text(stringResource(R.string.settings_badge_additional_detail)) },
        trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.rotate(if (additionalExpanded) -90f else 90f)) },
        modifier = Modifier.vesnaFocusRing(radius = 12.dp).clickable(role = Role.Button) { additionalExpanded = !additionalExpanded }
            .semantics { stateDescription = expansionState },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
    if (popupDisclosureVisible) {
        AlertDialog(
            onDismissRequest = {
                popupDisclosureVisible = false
                enableBadgesAfterDisclosure = false
            },
            title = { Text(stringResource(R.string.settings_badge_popup_disclosure_title)) },
            text = { Text(stringResource(R.string.settings_badge_popup_disclosure_body)) },
            confirmButton = {
                TextButton(onClick = {
                    NotificationBadges.popupContent = true
                    val enableBadges = enableBadgesAfterDisclosure
                    popupDisclosureVisible = false
                    enableBadgesAfterDisclosure = false
                    if (enableBadges) {
                        onEnabledChange(true)
                        if (!accessGranted) onAccess()
                    }
                }, modifier = Modifier.vesnaFocusRing()) { Text(stringResource(R.string.settings_badge_popup_disclosure_enable)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    popupDisclosureVisible = false
                    enableBadgesAfterDisclosure = false
                }, modifier = Modifier.vesnaFocusRing()) { Text(stringResource(R.string.settings_badge_popup_disclosure_not_now)) }
            },
        )
    }
    if (additionalExpanded) {
        SearchTarget(searchTarget == R.string.settings_badge_images) {
            BadgeSettingsSwitch(R.string.settings_badge_images, R.string.settings_badge_images_detail,
                dynamicImages) { NotificationBadges.dynamicImages = it }
        }
        SearchTarget(searchTarget == R.string.settings_notification_access) {
            SettingsActionRow(stringResource(R.string.settings_notification_access),
                stringResource(if (accessGranted) R.string.settings_notification_access_granted else R.string.settings_notification_access_needed),
                onAccess)
        }
    }
}

@Composable
private fun BadgePermissionNotice(onAccess: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = Color(readableStyleColor(colors.onSurface.toArgb(), colors.surfaceContainerHigh.toArgb()))
    val title = stringResource(R.string.settings_notification_permission_required)
    val detail = stringResource(R.string.settings_notification_access_needed)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
            .clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHigh)
            .clearAndSetSemantics { contentDescription = "$title. $detail"; role = Role.Button; onClick { onAccess(); true } }
            .clickable(role = Role.Button, onClick = onAccess)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(24.dp).clearAndSetSemantics { }) {
            val path = Path().apply {
                moveTo(size.width * .5f, size.height * .08f)
                lineTo(size.width * .95f, size.height * .9f)
                lineTo(size.width * .05f, size.height * .9f)
                close()
            }
            drawPath(path, ink, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
            drawLine(ink, Offset(size.width * .5f, size.height * .35f), Offset(size.width * .5f, size.height * .62f), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(ink, 1.2.dp.toPx(), Offset(size.width * .5f, size.height * .75f))
        }
        Spacer(Modifier.width(20.dp))
        Text(title, style = homePreferenceStyle().copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp), color = ink)
    }
}

@Composable
private fun BadgeSettingsSwitch(
    @StringRes title: Int,
    @StringRes summary: Int?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(stringResource(title), style = homePreferenceStyle().copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp)) },
        supportingContent = if (summary != null) { { Text(stringResource(summary), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp, lineHeight = 16.sp)) } } else null,
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primaryContainer,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                uncheckedBorderColor = MaterialTheme.colorScheme.onSurface,
            ))
        },
        modifier = Modifier.heightIn(min = 60.dp).vesnaFocusRing(radius = 12.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun NumericBadgeControls(cornerRadius: Int, outline: Boolean) {
    val label = stringResource(R.string.settings_badge_corner_radius)
    val value = stringResource(R.string.settings_badge_corner_radius_value, cornerRadius)
    val color = MaterialTheme.colorScheme.primary
    Column {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(16.dp))
            Canvas(Modifier.size(24.dp).clearAndSetSemantics { }) {
                val inset = size.width * 0.15f
                val radius = (size.width - 2 * inset) * cornerRadius.coerceIn(0, 100) / 200f
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(inset, size.height - inset)
                    lineTo(inset, inset + radius)
                    quadraticTo(inset, inset, inset + radius, inset)
                    lineTo(size.width - inset, inset)
                }
                drawPath(path, color = color, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            NumericBadgeStepButton(R.string.settings_badge_corner_radius_decrease, cornerRadius > 0, false) {
                NotificationBadges.numericCornerRadius = (cornerRadius - 5).coerceAtLeast(0)
            }
            Slider(
                value = cornerRadius.toFloat(),
                onValueChange = { NotificationBadges.numericCornerRadius = it.roundToInt() },
                valueRange = 0f..100f,
                modifier = Modifier.weight(1f).vesnaFocusRing().semantics { contentDescription = label; stateDescription = value },
            )
            NumericBadgeStepButton(R.string.settings_badge_corner_radius_increase, cornerRadius < 100, true) {
                NotificationBadges.numericCornerRadius = (cornerRadius + 5).coerceAtMost(100)
            }
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_badge_outline)) },
            trailingContent = { Checkbox(checked = outline, onCheckedChange = null) },
            modifier = Modifier.vesnaFocusRing(radius = 12.dp)
                .toggleable(value = outline, role = Role.Checkbox) { NotificationBadges.numericOutline = it },
        )
    }
}

@Composable
private fun NumericBadgeStepButton(@StringRes description: Int, enabled: Boolean, plus: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    val label = stringResource(description)
    val circleColor = if (enabled) MaterialTheme.colorScheme.primary else if (compact) lerp(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surface, .2f) else MaterialTheme.colorScheme.outlineVariant
    val color = if (enabled) MaterialTheme.colorScheme.onPrimary else if (compact) Color(readableStyleColor(MaterialTheme.colorScheme.onPrimary.toArgb(), circleColor.toArgb())) else MaterialTheme.colorScheme.onSurfaceVariant
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = label }) {
        Canvas(Modifier.size(if (compact) 20.dp else 24.dp)) {
            drawCircle(circleColor)
            val stroke = 2.dp.toPx()
            drawLine(color, Offset(size.width * 0.25f, center.y), Offset(size.width * 0.75f, center.y), stroke, StrokeCap.Round)
            if (plus) drawLine(color, Offset(center.x, size.height * 0.25f), Offset(center.x, size.height * 0.75f), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun NumericBadgeColors(palette: LauncherPalette, revision: Long, outline: Boolean, themeMode: ThemeMode) {
    val surfaceColor = remember(revision) { NotificationBadges.numericSurfaceColor }
    val textColor = remember(revision) { NotificationBadges.numericTextColor }
    val accentColor = remember(revision) { NotificationBadges.numericAccentColor }
    val minimumContrast = remember(revision) { NotificationBadges.numericMinimumTextContrast }
    val minimumTextToneDifference = remember(revision) { NotificationBadges.numericMinimumTextToneDifference }
    val minimumAccentContrast = remember(revision) { NotificationBadges.numericMinimumAccentContrast }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var role by rememberSaveable { mutableStateOf(StyleColorRole.SURFACE) }
    val background = surfaceColor ?: colorResource(R.color.notification_dot).toArgb()
    val ink = effectiveTextColor(textColor ?: readableStyleColor(android.graphics.Color.WHITE, background), background, minimumTextToneDifference, minimumContrast)
    val selected = when (role) {
        StyleColorRole.SURFACE -> surfaceColor
        StyleColorRole.TEXT -> textColor
        StyleColorRole.ACCENT -> accentColor
    }
    val expansionState = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (expanded) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
    ) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_style_colors)) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).clearAndSetSemantics { }) {
                        Box(Modifier.fillMaxSize().background(Color(background), CircleShape), contentAlignment = Alignment.Center) {
                            Text("Tt", color = Color(ink), style = MaterialTheme.typography.labelMedium)
                        }
                        if (outline) {
                            Box(Modifier.align(Alignment.BottomEnd).size(10.dp).background(Color(effectiveAccentColor(accentColor ?: ink, background, minimumAccentContrast)), CircleShape))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.rotate(if (expanded) 270f else 90f).clearAndSetSemantics { })
                }
            },
            modifier = Modifier.vesnaFocusRing(radius = 12.dp)
                .clickable { expanded = !expanded }
                .semantics { stateDescription = expansionState },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
        if (expanded) {
            HorizontalDivider()
            key(role) {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    StyleColorPicker(role, selected, Color(background), palette, minimumContrast,
                        { NotificationBadges.numericMinimumTextToneDifference = it },
                        "numeric_badge",
                        minimumTextToneDifference = minimumTextToneDifference,
                        onMinimumTextContrastChange = { NotificationBadges.numericMinimumTextContrast = it },
                        onMinimumTextContrastReset = { NotificationBadges.numericMinimumTextContrast = MIN_STYLE_TEXT_CONTRAST },
                        dark = AppearancePreferences(LocalContext.current).resolveTheme(themeMode).isDark(isSystemInDarkTheme()),
                        minimumAccentContrast = minimumAccentContrast,
                        onMinimumAccentContrastChange = { NotificationBadges.numericMinimumAccentContrast = it },
                        onSelect = { chosen ->
                            when (role) {
                                StyleColorRole.SURFACE -> NotificationBadges.numericSurfaceColor = chosen
                                StyleColorRole.TEXT -> NotificationBadges.numericTextColor = chosen
                                StyleColorRole.ACCENT -> NotificationBadges.numericAccentColor = chosen
                            }
                        })
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                for (candidate in StyleColorRole.entries) {
                    Column(
                        Modifier.weight(1f).heightIn(min = 64.dp).vesnaFocusRing()
                            .selectable(selected = role == candidate, role = Role.Tab) { role = candidate }
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val selectedTab = role == candidate
                        Box(
                            Modifier.size(32.dp).clearAndSetSemantics { }.background(
                                if (selectedTab) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                CircleShape,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            StyleRoleGraphic(
                                candidate,
                                if (selectedTab) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(stringResource(candidate.label), fontWeight = if (selectedTab) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

private fun badgeStyleLabel(style: BadgeStyle): Int = when (style) {
    BadgeStyle.DYNAMIC -> R.string.settings_badge_dynamic
    BadgeStyle.DOTS -> R.string.settings_badge_dots
    BadgeStyle.NUMERIC -> R.string.settings_badge_numeric
}

private fun badgeStyleDescription(style: BadgeStyle): Int = when (style) {
    BadgeStyle.DYNAMIC -> R.string.settings_badge_dynamic_detail
    BadgeStyle.DOTS -> R.string.settings_badge_dots_detail
    BadgeStyle.NUMERIC -> R.string.settings_badge_numeric_detail
}

@Composable
private fun BadgeStyleSample(style: BadgeStyle) {
    val badgeColor = when (style) {
        BadgeStyle.DYNAMIC -> colorResource(R.color.badge_style_dynamic)
        BadgeStyle.DOTS -> colorResource(R.color.vesna_green)
        BadgeStyle.NUMERIC -> MaterialTheme.colorScheme.primary
    }
    val contentColor = MaterialTheme.colorScheme.onPrimary
    Box(
        Modifier.size(24.dp).clearAndSetSemantics { }
            .background(badgeColor, if (style == BadgeStyle.NUMERIC) RoundedCornerShape(8.dp) else CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when (style) {
            BadgeStyle.NUMERIC -> Text("3", color = contentColor, style = MaterialTheme.typography.labelLarge)
            BadgeStyle.DYNAMIC -> Icon(painterResource(R.drawable.ic_badge_preview_person), contentDescription = null, modifier = Modifier.size(24.dp), tint = Color.White)
            BadgeStyle.DOTS -> Unit
        }
    }
}

@Composable
private fun BadgePositionPicker(style: BadgeStyle, size: BadgeSize, position: BadgePosition, cornerRadius: Int, outline: Boolean, revision: Long) {
    val surfaceColor = remember(revision) { NotificationBadges.numericSurfaceColor }
    val textColor = remember(revision) { NotificationBadges.numericTextColor }
    val accentColor = remember(revision) { NotificationBadges.numericAccentColor }
    val minimumTextContrast = remember(revision) { NotificationBadges.numericMinimumTextContrast }
    val minimumTextToneDifference = remember(revision) { NotificationBadges.numericMinimumTextToneDifference }
    val minimumAccentContrast = remember(revision) { NotificationBadges.numericMinimumAccentContrast }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val envelopeBack = colorResource(R.color.badge_preview_envelope_back)
    val envelopePaper = colorResource(R.color.badge_preview_envelope_paper)
    val envelopeFlap = colorResource(R.color.badge_preview_envelope_flap)
    Box(Modifier.size(144.dp).selectableGroup()) {
        Canvas(Modifier.align(Alignment.Center).size(72.dp)) {
            val w = this.size.width
            val h = this.size.height
            drawPath(Path().apply {
                moveTo(w * 0.5f, h * 0.02f)
                lineTo(0f, h * 0.40f)
                lineTo(w, h * 0.40f)
                close()
            }, envelopeBack)
            drawRoundRect(envelopePaper,
                topLeft = Offset(w * 0.06f, h * 0.10f),
                size = androidx.compose.ui.geometry.Size(w * 0.88f, h * 0.60f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.04f))
            drawRoundRect(envelopeBack,
                topLeft = Offset(0f, h * 0.32f),
                size = androidx.compose.ui.geometry.Size(w, h * 0.65f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f))
            drawPath(Path().apply {
                moveTo(0f, h * 0.32f)
                lineTo(w * 0.5f, h * 0.70f)
                lineTo(w, h * 0.32f)
                close()
            }, envelopePaper)
            drawPath(Path().apply {
                moveTo(0f, h * 0.97f)
                lineTo(w, h * 0.32f)
                lineTo(w, h * 0.91f)
                quadraticTo(w, h * 0.97f, w * 0.94f, h * 0.97f)
                close()
            }, envelopeFlap)
        }
        AndroidView(
            factory = { context ->
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
            },
            update = { image ->
                image.foreground = NotificationBadgeDrawable(
                    when (style) {
                        BadgeStyle.DYNAMIC -> image.context.getColor(R.color.badge_preview_dynamic)
                        BadgeStyle.NUMERIC -> surfaceColor ?: image.context.getColor(R.color.notification_dot)
                        BadgeStyle.DOTS -> image.context.getColor(R.color.notification_dot)
                    }, 3, style, size, position,
                    if (style == BadgeStyle.DYNAMIC) image.context.getDrawable(R.drawable.ic_badge_preview_person) else null,
                    cornerRadius = cornerRadius,
                    outline = outline,
                    textColor = textColor,
                    accentColor = accentColor,
                    minimumTextContrast = minimumTextContrast,
                    minimumTextToneDifference = minimumTextToneDifference,
                    minimumAccentContrast = minimumAccentContrast,
                )
            },
            modifier = Modifier.align(Alignment.Center).size(72.dp),
        )
        for (choice in BadgePosition.entries) {
            val (alignment, label) = when (choice) {
                BadgePosition.TOP_LEFT -> (if (rtl) Alignment.TopEnd else Alignment.TopStart) to R.string.settings_badge_top_left
                BadgePosition.TOP_RIGHT -> (if (rtl) Alignment.TopStart else Alignment.TopEnd) to R.string.settings_badge_top_right
                BadgePosition.BOTTOM_LEFT -> (if (rtl) Alignment.BottomEnd else Alignment.BottomStart) to R.string.settings_badge_bottom_left
                BadgePosition.BOTTOM_RIGHT -> (if (rtl) Alignment.BottomStart else Alignment.BottomEnd) to R.string.settings_badge_bottom_right
            }
            val description = stringResource(label)
            Box(
                Modifier.align(alignment).size(48.dp)
                    .vesnaFocusRing()
                    .selectable(selected = choice == position, role = Role.RadioButton) {
                        NotificationBadges.position = choice
                    }
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                RadioButton(selected = choice == position, onClick = null, colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                    unselectedColor = MaterialTheme.colorScheme.onSurface,
                ))
            }
        }
    }
}

@Composable
private fun BadgeSizePicker(size: BadgeSize, modifier: Modifier = Modifier.width(128.dp)) {
    Column(modifier.selectableGroup()) {
        for (choice in BadgeSize.entries) {
            val label = when (choice) {
                BadgeSize.LARGE -> R.string.settings_badge_large
                BadgeSize.MEDIUM -> R.string.settings_badge_medium
                BadgeSize.SMALL -> R.string.settings_badge_small
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).vesnaFocusRing().selectable(selected = choice == size, role = Role.RadioButton) {
                    NotificationBadges.size = choice
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(label), Modifier.weight(1f),
                    style = homePreferenceStyle().copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp),
                    color = MaterialTheme.colorScheme.onSurface)
                RadioButton(selected = choice == size, onClick = null, colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                    unselectedColor = MaterialTheme.colorScheme.onSurface,
                ))
            }
        }
    }
}

internal fun drawerSettingsColors(colors: ColorScheme, style: SurfaceStyle): ColorScheme =
    if (style.text != null) colors else colors.copy(
        onSurface = gestureSettingsTextColor(colors, style, colors.surfaceContainerHighest),
        onSurfaceVariant = gestureReadableColor(colors.secondary, colors.onSurfaceVariant, colors.surfaceContainerHighest, style.minimumTextContrast),
    )

@Composable
internal fun DrawerAppSettings(
    opening: DrawerOpening,
    onOpeningChanged: (DrawerOpening) -> Unit,
    layoutMode: DrawerLayoutMode,
    onLayoutModeSelected: (DrawerLayoutMode) -> Unit,
    tabBarPlacement: DrawerTabBarPlacement,
    onTabBarPlacementSelected: (DrawerTabBarPlacement) -> Unit,
    background: DrawerBackgroundMode,
    onBackgroundSelected: (DrawerBackgroundMode) -> Unit,
    closeOnLaunch: Boolean,
    onCloseOnLaunchChanged: (Boolean) -> Unit,
    rememberPosition: Boolean,
    onRememberPositionChanged: (Boolean) -> Unit,
    showKeyboard: Boolean,
    onShowKeyboardChanged: (Boolean) -> Unit,
    searchActions: Boolean,
    onSearchActionsChanged: (Boolean) -> Unit,
    iconPercent: Int,
    onIconPercentChanged: (Int) -> Unit,
    followHome: Boolean,
    onFollowHomeChanged: (Boolean) -> Unit,
    notificationDots: Boolean,
    onNotificationDotsChanged: (Boolean) -> Unit,
    notificationAccessGranted: Boolean,
    onNotificationAccessClicked: () -> Unit,
    apps: List<LauncherApp>,
    hiddenApps: Set<AppKey>,
    onHiddenChanged: (AppKey, Boolean) -> Unit,
    hideHighlighted: Boolean,
    layoutHighlighted: Boolean,
    tabBarPlacementHighlighted: Boolean,
    backgroundHighlighted: Boolean,
    closeOnLaunchHighlighted: Boolean,
    rememberPositionHighlighted: Boolean,
    showKeyboardHighlighted: Boolean,
    searchActionsHighlighted: Boolean,
    followHomeHighlighted: Boolean,
    notificationDotsHighlighted: Boolean,
    notificationAccessHighlighted: Boolean,
    iconSizeHighlighted: Boolean,
    smartFoldersHighlighted: Boolean,
    homeIconPercent: Int,
    style: SurfaceStyle,
    palette: LauncherPalette,
    themeMode: ThemeMode,
    onOpenColors: () -> Unit,
    onOpenGroups: () -> Unit,
    searchTarget: Int? = null,
    onOpenSearchStyle: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val preferences = remember(context) { DrawerPreferences(context) }
    val searchPreferences = remember(context) { LauncherSearchPreferences(context) }
    var searchMode by remember(searchPreferences) { mutableStateOf(searchPreferences.mode) }
    var pullToSearch by remember(preferences) { mutableStateOf(preferences.pullToSearch) }
    var pageTransition by remember(preferences) { mutableStateOf(preferences.pageTransition) }
    var infiniteScroll by remember(preferences) { mutableStateOf(preferences.infiniteScroll) }
    var confirmKeyboard by rememberSaveable { mutableStateOf(false) }
    var labelStyle by remember(preferences) { mutableStateOf(preferences.labelStyle) }
    var gridConfiguration by remember(preferences) { mutableStateOf(preferences.grid) }
    var transition by remember(preferences) { mutableStateOf(preferences.transition) }
    var searchBarPlacement by remember(preferences) { mutableStateOf(preferences.searchBarPlacement) }
    var foldersFirst by remember(preferences) { mutableStateOf(preferences.foldersFirst) }
    var workAppsInOwnTab by remember(preferences) { mutableStateOf(preferences.workAppsInOwnTab) }
    var showFrequentApps by remember(preferences) { mutableStateOf(preferences.showFrequentApps) }
    var showFrequentShortcuts by remember(preferences) { mutableStateOf(preferences.showFrequentShortcuts) }
    var fastScrollbar by remember(preferences) { mutableStateOf(preferences.fastScrollbar) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("drawer_label")) {
                labelStyle = preferences.labelStyle
            }
            if (key == null || key == DrawerPreferences.GRID) {
                gridConfiguration = preferences.grid
            }
            if (key == null || key == DrawerPreferences.TRANSITION) {
                transition = preferences.transition
            }
            if (key == null || key == DrawerPreferences.PAGE_TRANSITION) pageTransition = preferences.pageTransition
            if (key == null || key == DrawerPreferences.INFINITE_SCROLL) infiniteScroll = preferences.infiniteScroll
            if (key == null || key == LauncherSearchPreferences.MODE) searchMode = searchPreferences.mode
            if (key == null || key == DrawerPreferences.PULL_TO_SEARCH) pullToSearch = preferences.pullToSearch
            if (key == null || key == DrawerPreferences.SEARCH_BAR_PLACEMENT) {
                searchBarPlacement = preferences.searchBarPlacement
            }
            if (key == null || key == DrawerPreferences.FOLDERS_FIRST) {
                foldersFirst = preferences.foldersFirst
            }
            if (key == null || key == DrawerPreferences.WORK_APPS_IN_OWN_TAB) {
                workAppsInOwnTab = preferences.workAppsInOwnTab
            }
            if (key == null || key == DrawerPreferences.SHOW_FREQUENT_APPS) {
                showFrequentApps = preferences.showFrequentApps
            }
            if (key == null || key == DrawerPreferences.SHOW_FREQUENT_SHORTCUTS) {
                showFrequentShortcuts = preferences.showFrequentShortcuts
            }
            if (key == null || key == DrawerPreferences.FAST_SCROLLBAR) {
                fastScrollbar = preferences.fastScrollbar
            }
        }
        preferences.registerListener(listener)
        labelStyle = preferences.labelStyle
        gridConfiguration = preferences.grid
        transition = preferences.transition
        searchBarPlacement = preferences.searchBarPlacement
        searchMode = searchPreferences.mode
        pullToSearch = preferences.pullToSearch
        pageTransition = preferences.pageTransition
        infiniteScroll = preferences.infiniteScroll
        foldersFirst = preferences.foldersFirst
        workAppsInOwnTab = preferences.workAppsInOwnTab
        showFrequentApps = preferences.showFrequentApps
        showFrequentShortcuts = preferences.showFrequentShortcuts
        fastScrollbar = preferences.fastScrollbar
        onDispose { preferences.unregisterListener(listener) }
    }
    val updateLabels: (DrawerLabelStyle) -> Unit = {
        if (labelStyle != it) {
            preferences.labelStyle = it
            labelStyle = it
        }
    }
    val labelTarget = searchTarget == R.string.settings_label_font_size || searchTarget == R.string.settings_label_font ||
        searchTarget == R.string.settings_label_shadow || searchTarget == R.string.settings_label_single_line
    var labelsExpanded by rememberSaveable { mutableStateOf(labelTarget) }
    LaunchedEffect(searchTarget) { if (labelTarget) labelsExpanded = true }
    var hideAppsExpanded by rememberSaveable { mutableStateOf(hideHighlighted) }
    val horizontalTarget = searchTarget == R.string.settings_drawer_horizontal_scroll ||
        searchTarget == R.string.settings_drawer_infinite_scroll || searchTarget == R.string.settings_page_transition
    val advancedTarget = searchTarget == R.string.settings_drawer_advanced || closeOnLaunchHighlighted ||
        rememberPositionHighlighted || searchActionsHighlighted || notificationDotsHighlighted ||
        notificationAccessHighlighted || backgroundHighlighted
    var horizontalExpanded by rememberSaveable(searchTarget) { mutableStateOf(horizontalTarget) }
    var advancedExpanded by rememberSaveable(searchTarget) { mutableStateOf(advancedTarget) }
    val pullAvailable = isPullToSearchAvailable(searchBarPlacement, searchMode)
    if (confirmKeyboard) {
        DrawerKeyboardDialog(
            hiddenBar = searchBarPlacement == DrawerTabBarPlacement.NONE,
            onDismiss = { confirmKeyboard = false },
            onConfirm = {
                searchPreferences.mode = LauncherSearchMode.IMMERSIVE
                if (searchBarPlacement == DrawerTabBarPlacement.NONE) preferences.searchBarPlacement = DrawerTabBarPlacement.TOP
                onShowKeyboardChanged(true)
                confirmKeyboard = false
            },
        )
    }
    // Search targets must be composed even in a short, scaled viewport.
    val expandedAppCount = if (hideAppsExpanded) apps.size else 0
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = when {
        backgroundHighlighted -> 29 + expandedAppCount
        notificationAccessHighlighted -> 28 + expandedAppCount
        notificationDotsHighlighted -> 27 + expandedAppCount
        searchActionsHighlighted -> 26 + expandedAppCount
        advancedTarget -> 25 + expandedAppCount
        horizontalTarget -> 24 + expandedAppCount
        searchTarget == R.string.settings_drawer_work_apps_in_own_tab -> 22 + expandedAppCount
        searchTarget == R.string.settings_drawer_folders_first -> 21 + expandedAppCount
        hideHighlighted -> 19
        searchTarget == R.string.settings_drawer_fast_scrollbar -> 17
        showKeyboardHighlighted -> 16
        searchTarget == R.string.settings_drawer_pull_to_search -> 15
        searchTarget == R.string.drawer_open -> 14
        smartFoldersHighlighted -> 12
        searchTarget == R.string.settings_drawer_frequent_shortcuts -> 11
        searchTarget == R.string.settings_drawer_frequent_apps -> 10
        tabBarPlacementHighlighted -> 9
        searchTarget == R.string.settings_drawer_search_placement -> 8
        searchTarget == R.string.settings_drawer_transition -> 7
        layoutHighlighted -> 6
        searchTarget == R.string.settings_drawer_grid -> 4
        searchTarget == R.string.settings_drawer_labels || labelTarget -> 3
        followHomeHighlighted -> 2
        iconSizeHighlighted -> 1
        else -> 0
    })
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val effectiveIconPercent = if (followHome) homeIconPercent else iconPercent
        val previewHeight = drawerSettingsPreviewHeight(layoutMode, tabBarPlacement, effectiveIconPercent, labelStyle, gridConfiguration)
        val showPreview = maxWidth >= 200.dp && maxHeight >= previewHeight + 180.dp
        // Leave room for the settings list before enlarging the pinned sample.
        val extraHeight = (maxHeight - previewHeight - 240.dp).coerceIn(0.dp, 40.dp)
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxSize()) {
                if (showPreview) {
                    DrawerSettingsPreview(
                        apps, hiddenApps, layoutMode, tabBarPlacement, effectiveIconPercent,
                        labelStyle, background, style, palette, themeMode,
                        modifier = Modifier.fillMaxWidth().height(previewHeight + extraHeight),
                        grid = gridConfiguration,
                        foldersFirst = foldersFirst,
                        workAppsInOwnTab = workAppsInOwnTab,
                        searchBarPlacement = searchBarPlacement,
                    )
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = if (showPreview) 4.dp else 16.dp, bottom = 24.dp),
                ) {
                    item(key = "layout-heading") {
                        Text(stringResource(R.string.settings_section_layout), Modifier.padding(horizontal = 8.dp, vertical = 12.dp).semantics { heading() }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    item(key = "icon-size") {
                        SearchTarget(iconSizeHighlighted) {
                            SettingsIconSizeSetting(
                                effectiveIconPercent, onIconPercentChanged, enabled = !followHome,
                                min = IconScale.DRAWER_MIN, max = IconScale.DRAWER_MAX,
                                labelRes = R.string.settings_drawer_icon_size, titleRes = R.string.settings_drawer_icon_size_label,
                                showActiveThumbWhenDisabled = true, drawerAppearance = true,
                            )
                        }
                    }
                    item(key = "follow-home") {
                        SearchTarget(followHomeHighlighted) {
                            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)) {
                                if (maxWidth < 160.dp * LocalDensity.current.fontScale) {
                                    Column(
                                        Modifier.fillMaxWidth().vesnaFocusRing()
                                            .toggleable(value = followHome, role = Role.Checkbox, onValueChange = onFollowHomeChanged),
                                    ) {
                                        Text(stringResource(R.string.settings_drawer_match_desktop), Modifier.fillMaxWidth(), style = homePreferenceStyle())
                                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = followHome, onCheckedChange = null)
                                        }
                                    }
                                } else {
                                    HomeLabelCheckbox(
                                        R.string.settings_drawer_match_desktop, followHome, true, onFollowHomeChanged,
                                    )
                                }
                            }
                        }
                    }
                    item(key = "drawer-labels") {
                        Column(
                            Modifier.fillMaxWidth().background(
                                if (labelsExpanded) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                                RoundedCornerShape(16.dp),
                            ),
                        ) {
                            SearchTarget(searchTarget == R.string.settings_drawer_labels) {
                                DrawerLabelSetting(
                                    labelStyle.visible, { updateLabels(labelStyle.copy(visible = it)) },
                                    labelsExpanded,
                                ) { labelsExpanded = !labelsExpanded }
                            }
                            if (labelsExpanded) {
                                HomeLabelOptions(
                                    labelStyle.fontScalePercent, { updateLabels(labelStyle.copy(fontScalePercent = it)) },
                                    labelStyle.font, { updateLabels(labelStyle.copy(font = it)) },
                                    labelStyle.shadow, { updateLabels(labelStyle.copy(shadow = it)) },
                                    labelStyle.singleLine, { updateLabels(labelStyle.copy(singleLine = it)) },
                                    enabled = labelStyle.visible,
                                    searchTarget = searchTarget,
                                )
                            }
                        }
                    }
                    item(key = "drawer-grid") {
                        SearchTarget(searchTarget == R.string.settings_drawer_grid) {
                            DrawerGridSetting(gridConfiguration) { preferences.grid = it }
                        }
                    }
                    item(key = "drawer-colors") {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 76.dp).vesnaFocusRing(radius = 12.dp)
                                .clickable(role = Role.Button, onClick = onOpenColors)
                                .padding(start = 8.dp, end = 0.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.settings_style_colors), Modifier.weight(1f),
                                style = homePreferenceStyle(), color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.width(8.dp))
                            DrawerColorsGraphic(style, palette, themeMode, background)
                        }
                    }
                    item(key = "drawer-layout") {
                        SearchTarget(layoutHighlighted) {
                            DrawerChoiceRow(
                                stringResource(R.string.settings_drawer_style),
                                layoutMode, DrawerLayoutMode.entries, onLayoutModeSelected,
                                label = { stringResource(it.title) },
                            )
                        }
                    }
                    item(key = "drawer-transition") {
                        SearchTarget(searchTarget == R.string.settings_drawer_transition) {
                            val title = stringResource(R.string.settings_drawer_transition)
                            val currentLabel = stringResource(transition.title)
                            TransitionRow(
                                title = title,
                                detail = currentLabel,
                                transition = transition,
                                choices = DrawerTransition.entries,
                                label = { it.title },
                                onSelect = { preferences.transition = it },
                                modifier = Modifier.semantics {
                                    contentDescription = title
                                    stateDescription = currentLabel
                                },
                            ) { DrawerTransitionIllustration(it, searchBarPlacement) }
                        }
                    }
                    item(key = "drawer-search-placement") {
                        SearchTarget(searchTarget == R.string.settings_drawer_search_placement) {
                            DrawerSearchPlacementRow(searchBarPlacement, preferences, onOpenSearchStyle)
                        }
                    }
                    item(key = "drawer-tab-placement") {
                        SearchTarget(tabBarPlacementHighlighted) {
                            DrawerChoiceRow(
                                stringResource(R.string.settings_drawer_tab_bar_placement),
                                tabBarPlacement, DrawerTabBarPlacement.entries, onTabBarPlacementSelected,
                                label = { stringResource(it.title) },
                            )
                        }
                    }
                    item(key = "drawer-frequent-apps") {
                        SearchTarget(searchTarget == R.string.settings_drawer_frequent_apps) {
                            DrawerSettingsSwitch(
                                R.string.settings_drawer_frequent_apps, R.string.settings_drawer_frequent_apps_detail,
                                showFrequentApps,
                            ) {
                                preferences.showFrequentApps = it
                                showFrequentApps = it
                            }
                        }
                    }
                    item(key = "drawer-frequent-shortcuts") {
                        SearchTarget(searchTarget == R.string.settings_drawer_frequent_shortcuts) {
                            DrawerSettingsSwitch(
                                R.string.settings_drawer_frequent_shortcuts, R.string.settings_drawer_frequent_shortcuts_detail,
                                showFrequentShortcuts,
                            ) {
                                preferences.showFrequentShortcuts = it
                                showFrequentShortcuts = it
                            }
                        }
                    }
                    item(key = "smart-folders") {
                        SmartFoldersSetting(VesnaApplication.graph(LocalContext.current).drawerGroups, smartFoldersHighlighted)
                    }
                    item(key = "drawer-opening-divider") {
                        Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.width(128.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
                        }
                    }
                    item(key = "drawer-opening") {
                        SearchTarget(searchTarget == R.string.drawer_open) {
                            DrawerOpeningRow(opening, onOpeningChanged)
                        }
                    }
                    item(key = "pull-to-search") {
                        SearchTarget(searchTarget == R.string.settings_drawer_pull_to_search) {
                            DrawerSettingsSwitch(
                                R.string.settings_drawer_pull_to_search, R.string.settings_drawer_pull_to_search_detail,
                                pullToSearch, enabled = pullAvailable,
                            ) { preferences.pullToSearch = it }
                        }
                    }
                    item(key = "show-keyboard") {
                        SearchTarget(showKeyboardHighlighted) {
                            DrawerSettingsSwitch(
                                R.string.settings_drawer_show_keyboard, R.string.settings_drawer_show_keyboard_detail,
                                showKeyboard,
                            ) { enabled ->
                                if (enabled && pullAvailable) confirmKeyboard = true else onShowKeyboardChanged(enabled)
                            }
                        }
                    }
                    item(key = "fast-scrollbar") {
                        SearchTarget(searchTarget == R.string.settings_drawer_fast_scrollbar) {
                            DrawerSettingsSwitch(
                                R.string.settings_drawer_fast_scrollbar, R.string.settings_drawer_fast_scrollbar_detail,
                                fastScrollbar,
                            ) {
                                preferences.fastScrollbar = it
                                fastScrollbar = it
                            }
                        }
                    }
                    item(key = "apps-heading") {
                        HomeSettingsSection(R.string.drawer_tab_apps, divider = true)
                    }
                    item(key = "hide-apps") {
                        SearchTarget(hideHighlighted) {
                            val expansionState = stringResource(
                                if (hideAppsExpanded) R.string.settings_group_expanded else R.string.settings_group_collapsed,
                            )
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.settings_hide_drawer_apps)) },
                                supportingContent = { Text(stringResource(R.string.settings_hide_drawer_apps_detail)) },
                                trailingContent = {
                                    Icon(
                                        painterResource(R.drawable.ic_settings_forward), contentDescription = null,
                                        modifier = Modifier.rotate(if (hideAppsExpanded) -90f else 90f),
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(radius = 12.dp)
                                    .clickable(role = Role.Button) { hideAppsExpanded = !hideAppsExpanded }
                                    .semantics { stateDescription = expansionState },
                            )
                        }
                    }
                    if (hideAppsExpanded) {
                        items(apps, key = { it.key.drawerPreferenceKey() }) { app ->
                            val hidden = app.key in hiddenApps
                            val visibility = stringResource(
                                if (hidden) R.string.settings_drawer_app_hidden else R.string.settings_drawer_app_shown,
                            )
                            val resources = LocalContext.current.resources
                            val icon = remember(app.icon, resources) { app.icon?.constantState?.newDrawable(resources)?.mutate() }
                            ListItem(
                                headlineContent = { Text(app.accessibilityLabel) },
                                leadingContent = if (icon == null) null else {
                                    {
                                        AndroidView(
                                            factory = { context ->
                                                ImageView(context).apply {
                                                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                                }
                                            },
                                            modifier = Modifier.size(24.dp),
                                            update = { it.setImageDrawable(icon) },
                                        )
                                    }
                                },
                                trailingContent = { Switch(checked = hidden, onCheckedChange = null) },
                                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(radius = 12.dp)
                                    .toggleable(value = hidden, role = Role.Switch) { onHiddenChanged(app.key, it) }
                                    .semantics { stateDescription = visibility },
                            )
                        }
                    }
                    item(key = "drawer-groups") {
                        SettingsActionRow(
                            title = stringResource(R.string.drawer_groups_title),
                            detail = stringResource(R.string.drawer_groups_detail),
                            onClick = onOpenGroups,
                        )
                    }
                    item(key = "folders-first") {
                        SearchTarget(searchTarget == R.string.settings_drawer_folders_first) {
                            val onChange: (Boolean) -> Unit = {
                                preferences.foldersFirst = it
                                foldersFirst = it
                            }
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                if (maxWidth < 220.dp * LocalDensity.current.fontScale) {
                                    Column(
                                        Modifier.fillMaxWidth().vesnaFocusRing(radius = 12.dp)
                                            .toggleable(value = foldersFirst, role = Role.Checkbox, onValueChange = onChange)
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Text(stringResource(R.string.settings_drawer_folders_first), style = MaterialTheme.typography.bodyLarge)
                                        Spacer(Modifier.height(4.dp))
                                        Text(stringResource(R.string.settings_drawer_folders_first_detail), style = MaterialTheme.typography.bodyMedium)
                                        Row(
                                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(checked = foldersFirst, onCheckedChange = null)
                                        }
                                    }
                                } else {
                                    LookFeelCheckbox(R.string.settings_drawer_folders_first, R.string.settings_drawer_folders_first_detail, foldersFirst, onChange)
                                }
                            }
                        }
                    }
                    item(key = "work-apps-in-own-tab") {
                        SearchTarget(searchTarget == R.string.settings_drawer_work_apps_in_own_tab) {
                            val onChange: (Boolean) -> Unit = {
                                preferences.workAppsInOwnTab = it
                                workAppsInOwnTab = it
                            }
                            val label = stringResource(R.string.settings_drawer_work_apps_in_own_tab)
                            val detail = stringResource(R.string.settings_drawer_work_apps_in_own_tab_detail)
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val rowModifier = Modifier.fillMaxWidth().vesnaFocusRing(radius = 12.dp)
                                    .toggleable(value = workAppsInOwnTab, role = Role.Checkbox, onValueChange = onChange)
                                    .clearAndSetSemantics { contentDescription = "$label. $detail" }
                                if (maxWidth < 220.dp * LocalDensity.current.fontScale) {
                                    Column(
                                        rowModifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Text(label, style = MaterialTheme.typography.bodyLarge)
                                        Row(
                                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(checked = workAppsInOwnTab, onCheckedChange = null)
                                        }
                                    }
                                } else {
                                    ListItem(
                                        headlineContent = { Text(label) },
                                        trailingContent = { Checkbox(checked = workAppsInOwnTab, onCheckedChange = null) },
                                        modifier = rowModifier,
                                    )
                                }
                            }
                        }
                    }
                    item(key = "drawer-scroll-divider") {
                        Box(
                            Modifier.fillMaxWidth().padding(end = 8.dp, top = 24.dp, bottom = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.width(128.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
                        }
                    }
                    item(key = "drawer-horizontal-scroll") {
                        DrawerSettingsGroup(
                            R.string.settings_drawer_horizontal_scroll, horizontalExpanded,
                            onToggle = { horizontalExpanded = !horizontalExpanded },
                            highlighted = searchTarget == R.string.settings_drawer_horizontal_scroll,
                            revealBelow = DrawerGroupGap + DrawerGroupHeaderHeight,
                        ) {
                            SearchTarget(searchTarget == R.string.settings_drawer_infinite_scroll) {
                                DrawerGroupCheckbox(
                                    R.string.settings_drawer_infinite_scroll, R.string.settings_drawer_infinite_scroll_detail,
                                    infiniteScroll,
                                ) { preferences.infiniteScroll = it }
                            }
                            SearchTarget(searchTarget == R.string.settings_page_transition) {
                                PageTransitionRow(pageTransition, R.string.settings_drawer_page_transition_detail) {
                                    preferences.pageTransition = it
                                }
                            }
                        }
                    }
                    item(key = "drawer-advanced") {
                        Spacer(Modifier.height(DrawerGroupGap))
                        DrawerSettingsGroup(
                            R.string.settings_drawer_advanced, advancedExpanded,
                            onToggle = { advancedExpanded = !advancedExpanded },
                            highlighted = searchTarget == R.string.settings_drawer_advanced,
                        ) {
                            SearchTarget(closeOnLaunchHighlighted) {
                                DrawerGroupCheckbox(
                                    R.string.settings_drawer_close_on_launch, R.string.settings_drawer_close_on_launch_detail,
                                    closeOnLaunch, onCloseOnLaunchChanged,
                                )
                            }
                            SearchTarget(rememberPositionHighlighted) {
                                DrawerGroupCheckbox(
                                    R.string.settings_drawer_remember_position, R.string.settings_drawer_remember_position_detail,
                                    rememberPosition, onRememberPositionChanged,
                                )
                            }
                        }
                    }
                    if (advancedExpanded) {
                        item(key = "search-actions") {
                            SearchTarget(searchActionsHighlighted) {
                                DrawerSettingsSwitch(
                                    R.string.settings_search_actions, R.string.settings_search_actions_detail,
                                    searchActions, onCheckedChange = onSearchActionsChanged,
                                )
                            }
                        }
                        item(key = "notification-dots") {
                            SearchTarget(notificationDotsHighlighted) {
                                DrawerSettingsSwitch(
                                    R.string.settings_notification_dots, R.string.settings_notification_dots_detail,
                                    notificationDots, onCheckedChange = onNotificationDotsChanged,
                                )
                            }
                        }
                        item(key = "notification-access") {
                            Spacer(Modifier.height(4.dp))
                            SearchTarget(notificationAccessHighlighted) {
                                SettingsActionRow(
                                    title = stringResource(R.string.settings_notification_access),
                                    detail = stringResource(
                                        if (notificationAccessGranted) {
                                            R.string.settings_notification_access_granted
                                        } else {
                                            R.string.settings_notification_access_needed
                                        },
                                    ),
                                    onClick = onNotificationAccessClicked,
                                )
                            }
                        }
                        item(key = "drawer-background") {
                            SearchTarget(backgroundHighlighted) {
                                DrawerBackgroundSettings(background, onBackgroundSelected)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val DrawerGroupHeaderHeight = 68.dp
private val DrawerGroupGap = 16.dp

@Composable
private fun DrawerDisclosure(expanded: Boolean, diameter: Dp) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(diameter).rotate(if (expanded) 180f else 0f)) {
        drawPath(Path().apply {
            moveTo(size.width * .25f, size.height * .375f)
            lineTo(size.width * .75f, size.height * .375f)
            lineTo(center.x, size.height * .625f)
            close()
        }, ink)
    }
}

@Composable
private fun DrawerSettingsGroup(
    @StringRes title: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    highlighted: Boolean,
    revealBelow: Dp = 8.dp,
    content: @Composable () -> Unit,
) {
    val state = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    val focus = remember { FocusRequester() }
    var focused by rememberSaveable { mutableStateOf(false) }
    val input = LocalInputModeManager.current
    val restoreFocus = remember { focused }
    LaunchedEffect(Unit) {
        if (restoreFocus && input.inputMode == InputMode.Keyboard) focus.requestFocus()
    }
    // Search and restoration have their own scroll positions. Only reveal after a user expansion.
    var reveal by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(end = 8.dp)
            .background(if (expanded) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, MaterialTheme.shapes.large),
    ) {
        SearchTarget(highlighted) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = DrawerGroupHeaderHeight)
                    .focusRequester(focus).onFocusChanged { focused = it.isFocused }
                    .vesnaFocusRing(radius = 16.dp)
                    .clickable(role = Role.Button) {
                        reveal = !expanded
                        onToggle()
                    }
                    .semantics { heading(); stateDescription = state }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(title), Modifier.weight(1f), style = homePreferenceStyle())
                DrawerDisclosure(expanded, 20.dp)
            }
        }
        if (expanded) {
            val children = remember { BringIntoViewRequester() }
            val scope = rememberCoroutineScope()
            val extra = with(LocalDensity.current) { revealBelow.toPx() }
            Column(
                Modifier.fillMaxWidth().bringIntoViewRequester(children).onPlaced { coordinates ->
                    if (reveal) {
                        reveal = false
                        // Leave the next group in view when there is enough room for both.
                        val size = coordinates.size
                        val bounds = Rect(0f, 0f, size.width.toFloat(), size.height + extra)
                        scope.launch { children.bringIntoView(bounds) }
                    }
                },
            ) {
                content()
            }
        }
    }
}

@Composable
private fun DrawerGroupCheckbox(
    @StringRes title: Int,
    @StringRes detail: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val label = stringResource(title)
    val description = stringResource(detail)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 220.dp * LocalDensity.current.fontScale
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
                .clearAndSetSemantics { contentDescription = "$label\n$description" }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = homePreferenceStyle())
                Text(
                    description, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (stacked) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterEnd) {
                        Checkbox(checked = checked, onCheckedChange = null)
                    }
                }
            }
            if (!stacked) Checkbox(checked = checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun DrawerOpeningRow(opening: DrawerOpening, onChange: (DrawerOpening) -> Unit) {
    var showShortcut by rememberSaveable { mutableStateOf(false) }
    var showSwipeOptions by rememberSaveable { mutableStateOf(false) }
    DrawerChoiceRow(
        stringResource(R.string.drawer_open), opening, DrawerOpening.entries,
        onSelect = { if (it == DrawerOpening.ICON) showShortcut = true else onChange(it) },
        label = {
            stringResource(
                when (it) {
                    DrawerOpening.SWIPE -> R.string.settings_gesture_swipe_up
                    DrawerOpening.ICON -> R.string.settings_drawer_open_icon
                    DrawerOpening.OTHER -> R.string.settings_drawer_open_other
                },
            )
        },
        onCustomize = if (opening == DrawerOpening.SWIPE) ({ showSwipeOptions = true }) else null,
        customizeLabel = R.string.settings_drawer_swipe_options,
        wholeRow = true,
    )
    if (showShortcut) DrawerShortcutSheet(onDismiss = { showShortcut = false })
    if (showSwipeOptions) DrawerSwipeDialog(onDismiss = { showSwipeOptions = false })
}

@Composable
private fun DrawerSwipeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember(context) { WorkspacePreferences(context) }
    var haptic by remember(workspace) { mutableStateOf(workspace.drawerSwipeHaptic) }
    var indicator by remember(workspace) { mutableStateOf(workspace.drawerSwipeIndicator) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.drawer_open), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(16.dp))
                HomeLabelCheckbox(R.string.settings_gesture_haptic_feedback, haptic, true) {
                    workspace.drawerSwipeHaptic = it
                    haptic = it
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing()
                        .toggleable(value = indicator, role = Role.Switch) {
                            workspace.drawerSwipeIndicator = it
                            indicator = it
                        }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_drawer_swipe_indicator), style = homePreferenceStyle())
                        Text(stringResource(R.string.settings_drawer_swipe_indicator_detail), style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(checked = indicator, onCheckedChange = null)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.vesnaFocusRing()) {
                Text(stringResource(R.string.drawer_groups_ok))
            }
        },
    )
}

@Composable
private fun DrawerKeyboardDialog(hiddenBar: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.settings_drawer_keyboard_title), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(if (hiddenBar) R.string.settings_drawer_keyboard_bar else R.string.settings_drawer_keyboard_mode))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.vesnaFocusRing()) {
                Text(stringResource(R.string.drawer_groups_cancel))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.vesnaFocusRing()) {
                Text(stringResource(R.string.settings_drawer_keyboard_confirm))
            }
        },
    )
}

@Composable
private fun DrawerLabelSetting(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    expanded: Boolean,
    onExpand: () -> Unit,
) {
    val label = stringResource(R.string.settings_section_label)
    val options = stringResource(R.string.settings_label_options)
    val expandedState = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    val color = LocalContentColor.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = homePreferenceStyle())
        IconButton(
            onClick = onExpand,
            modifier = Modifier.vesnaFocusRing().semantics {
                contentDescription = options
                stateDescription = expandedState
            },
        ) {
            Canvas(Modifier.size(16.dp).rotate(if (expanded) 180f else 0f)) {
                val triangle = Path().apply {
                    moveTo(size.width * .2f, size.height * .35f)
                    lineTo(size.width * .8f, size.height * .35f)
                    lineTo(size.width * .5f, size.height * .65f)
                    close()
                }
                drawPath(triangle, color)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.vesnaFocusRing().semantics { contentDescription = label },
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primaryContainer,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Composable
private fun DrawerSettingsSwitch(
    @StringRes title: Int,
    @StringRes summary: Int,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 220.dp && LocalDensity.current.fontScale >= 1.5f) {
            val label = if (enabled) Modifier else Modifier.alpha(0.38f)
            Column(
                Modifier.fillMaxWidth().vesnaFocusRing(radius = 12.dp)
                    .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(stringResource(title), label, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(summary), label, style = MaterialTheme.typography.bodyMedium)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Switch(checked = checked, onCheckedChange = null, enabled = enabled)
                }
            }
        } else {
            SettingsSwitch(title, summary, checked, onCheckedChange, enabled)
        }
    }
}

@Composable
private fun DrawerBackgroundSettings(mode: DrawerBackgroundMode, onSelect: (DrawerBackgroundMode) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.settings_drawer_background),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.settings_drawer_background_detail),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (choice in DrawerBackgroundMode.entries) {
                val selected = choice == mode
                val label = stringResource(
                    when (choice) {
                        DrawerBackgroundMode.THEME -> R.string.settings_drawer_background_theme
                        DrawerBackgroundMode.ROSE -> R.string.settings_drawer_background_rose
                        DrawerBackgroundMode.SAGE -> R.string.settings_drawer_background_sage
                    },
                )
                ListItem(
                    headlineContent = { Text(label) },
                    leadingContent = { RadioButton(selected = selected, onClick = null) },
                    modifier = Modifier
                        .vesnaFocusRing(radius = 12.dp)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(choice) }),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsIconSizeSetting(
    percent: Int, onValueChange: (Int) -> Unit, enabled: Boolean,
    min: Int, max: Int,
    @StringRes labelRes: Int, @StringRes titleRes: Int,
    showActiveThumbWhenDisabled: Boolean = false,
    drawerAppearance: Boolean = false,
) {
    val label = stringResource(labelRes)
    val value = stringResource(R.string.settings_icon_size_value, percent)
    val range = min.toFloat()..max.toFloat()
    val decrease = (percent - 1).takeIf { it >= min }
    val increase = (percent + 1).takeIf { it <= max }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MaterialTheme.colorScheme

    @Composable
    fun Step(plus: Boolean) {
        val next = if (plus) increase else decrease
        NumericBadgeStepButton(
            if (plus) R.string.settings_icon_size_increase else R.string.settings_icon_size_decrease,
            enabled && next != null, plus, compact = drawerAppearance,
        ) { next?.let(onValueChange) }
    }

    @Composable
    fun SizeSlider(modifier: Modifier) {
        Slider(
            value = percent.coerceIn(min, max).toFloat(),
            onValueChange = { onValueChange(it.roundToInt().coerceIn(min, max)) },
            valueRange = range,
            steps = max - min - 1,
            enabled = enabled,
            thumb = {
                Box(Modifier.size(20.dp).background(if (enabled || showActiveThumbWhenDisabled) colors.primary else colors.outlineVariant, CircleShape))
            },
            track = { state ->
                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                    val amount = (state.value - min) / (max - min)
                    val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                    val end = size.width - start
                    val y = size.height / 2
                    drawLine(colors.outlineVariant, Offset(start, y), Offset(end, y), size.height, StrokeCap.Round)
                    if (amount > 0f) {
                        drawLine(
                            if (enabled) colors.primary else if (drawerAppearance) lerp(colors.primary, colors.surface, .35f) else colors.outline,
                            Offset(start, y), Offset(start + (end - start) * amount, y), size.height, StrokeCap.Round,
                        )
                    }
                }
            },
            modifier = modifier.heightIn(min = 48.dp).vesnaFocusRing().onPreviewKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) {
                    false
                } else {
                    val delta = when (event.key) {
                        Key.DirectionRight -> if (rtl) -1 else 1
                        Key.DirectionLeft -> if (rtl) 1 else -1
                        Key.DirectionUp -> 1
                        Key.DirectionDown -> -1
                        else -> 0
                    }
                    if (delta == 0) false else {
                        val next = (percent + delta).coerceIn(min, maxOf(max, percent))
                        if (next != percent) onValueChange(next)
                        true
                    }
                }
            }.vesnaSliderSemantics(enabled = enabled) {
                contentDescription = label
                stateDescription = value
                val reportedRange = min.toFloat()..maxOf(max, percent).toFloat()
                progressBarRangeInfo = ProgressBarRangeInfo(
                    percent.toFloat(),
                    reportedRange,
                    (maxOf(max, percent) - min - 1).coerceAtLeast(0),
                )
                if (!enabled) {
                    disabled()
                } else {
                    setProgress { target ->
                        if (target.isNaN()) false else {
                            val next = target.coerceIn(reportedRange.start, reportedRange.endInclusive).roundToInt()
                            if (next == percent) false else {
                                onValueChange(next)
                                true
                            }
                        }
                    }
                }
            },
        )
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (drawerAppearance && maxWidth < 160.dp * LocalDensity.current.fontScale) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(titleRes),
                        Modifier.fillMaxWidth().semantics { heading() }, style = homePreferenceStyle(),
                    )
                    Text(value, Modifier.align(Alignment.End), style = homePreferenceStyle())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(titleRes),
                        Modifier.weight(1f).semantics { heading() }, style = homePreferenceStyle(),
                    )
                    Text(value, style = homePreferenceStyle())
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 144.dp) {
                Column(Modifier.fillMaxWidth()) {
                    SizeSlider(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Step(false)
                        Step(true)
                    }
                }
            } else {
                Row((if (drawerAppearance) Modifier.offset(x = (-4).dp).requiredWidth(maxWidth + 24.dp) else Modifier.fillMaxWidth()).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Step(false)
                    SizeSlider(Modifier.weight(1f))
                    Step(true)
                }
            }
        }
    }
}

@Composable
internal fun DrawerSearchPlacementRow(
    placement: DrawerTabBarPlacement,
    preferences: DrawerPreferences,
    onOpenSearchStyle: (() -> Unit)? = null,
) {
    DrawerChoiceRow(
        stringResource(R.string.settings_drawer_search_placement),
        placement, DrawerTabBarPlacement.entries, { preferences.searchBarPlacement = it },
        label = { stringResource(it.title) },
        onCustomize = onOpenSearchStyle,
    )
}

@Composable
internal fun <T> DrawerChoiceRow(
    title: String,
    selectedValue: T,
    choices: List<T>,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    onCustomize: (() -> Unit)? = null,
    @StringRes customizeLabel: Int = R.string.settings_drawer_search_customize,
    wholeRow: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = label(selectedValue)
    val shape = RoundedCornerShape(16.dp)
    val outline = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    val selector = Modifier.heightIn(min = 48.dp).vesnaFocusRing().semantics {
        contentDescription = title
        stateDescription = currentLabel
    }
    @Composable
    fun Face() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(currentLabel, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.width(8.dp))
            DrawerDisclosure(expanded, 16.dp)
        }
    }
    @Composable
    fun Choice() {
        Box {
            val padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            if (wholeRow) {
                Box(
                    Modifier.heightIn(min = 48.dp).border(outline, shape).padding(padding).clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) { Face() }
            } else {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = selector,
                    shape = shape,
                    border = outline,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current),
                    contentPadding = padding,
                ) { Face() }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                offset = DpOffset(0.dp, -(48 * choices.size + 16).dp),
                shape = MaterialTheme.shapes.medium,
                shadowElevation = 0.dp,
                border = outline,
            ) {
                for (choice in choices) {
                    DropdownMenuItem(
                        text = { Text(label(choice)) },
                        onClick = { onSelect(choice); expanded = false },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { selected = choice == selectedValue },
                    )
                }
            }
        }
    }
    @Composable
    fun Customize() {
        if (onCustomize != null) {
            IconButton(onClick = onCustomize, modifier = Modifier.size(48.dp).vesnaFocusRing()) {
                Icon(
                    painterResource(R.drawable.ic_home_edit_settings),
                    stringResource(customizeLabel),
                    Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
    val row = if (wholeRow) selector.clickable(role = Role.Button) { expanded = true } else Modifier
    BoxWithConstraints(row.fillMaxWidth().heightIn(min = 76.dp).padding(8.dp)) {
        if (maxWidth < (if (wholeRow || onCustomize == null) 280.dp else 336.dp) || LocalDensity.current.fontScale >= 1.5f) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = homePreferenceStyle())
                    if (!wholeRow) Customize()
                }
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    if (wholeRow) Customize()
                    Choice()
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = homePreferenceStyle())
                Customize()
                Choice()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomePaddingSetting(
    padding: Pair<WorkspacePadding, WorkspacePadding>,
    onApply: (WorkspacePadding, WorkspacePadding) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var horizontal by rememberSaveable { mutableIntStateOf(padding.first.ordinal) }
    var vertical by rememberSaveable { mutableIntStateOf(padding.second.ordinal) }
    val choices = WorkspacePadding.entries
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_home_padding), style = homePreferenceStyle()) },
        supportingContent = {
            Text(stringResource(R.string.settings_padding_summary, stringResource(padding.first.title), stringResource(padding.second.title)))
        },
        modifier = Modifier.heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp).clickable(role = Role.Button) {
            horizontal = padding.first.ordinal
            vertical = padding.second.ordinal
            editing = true
        },
    )
    if (editing) {
        Dialog(onDismissRequest = { editing = false }) {
            val window = (LocalView.current.parent as DialogWindowProvider).window
            SideEffect { window.setDimAmount(0.32f) }
            Surface(shape = RoundedCornerShape(28.dp), color = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer, 0.5f)) {
                Column(
                    Modifier.width(280.dp).verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.settings_home_padding),
                        Modifier.padding(horizontal = 20.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 20.dp, end = 28.dp)) {
                        val previewWidth = minOf(128.dp, (maxWidth - 48.dp).coerceAtLeast(0.dp))
                        val previewHeight = previewWidth * (216f / 128f)
                        Row(Modifier.align(Alignment.TopEnd), verticalAlignment = Alignment.Top) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                HomePaddingPreview(
                                    choices[horizontal].dp, choices[vertical].dp,
                                    Modifier.width(previewWidth).height(previewHeight),
                                )
                                HomePaddingSlider(
                                    choices[horizontal], stringResource(R.string.settings_padding_horizontal),
                                    { horizontal = it.ordinal }, Modifier.width(previewWidth).height(48.dp),
                                )
                            }
                            Box(Modifier.width(48.dp).height(previewHeight), contentAlignment = Alignment.Center) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    HomePaddingSlider(
                                        choices[vertical], stringResource(R.string.settings_padding_vertical),
                                        { vertical = it.ordinal },
                                        Modifier.requiredWidth(previewHeight).height(48.dp).rotate(-90f),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { editing = false }, modifier = Modifier.vesnaFocusRing()) {
                            Text(stringResource(R.string.settings_workspace_grid_cancel))
                        }
                        TextButton(onClick = {
                            onApply(choices[horizontal], choices[vertical])
                            editing = false
                        }, modifier = Modifier.vesnaFocusRing()) {
                            Text(stringResource(R.string.drawer_groups_ok))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceGridSettings(
    grid: GridCanvas,
    locked: Boolean,
    onResize: suspend (GridCanvas) -> GridResizeResult,
) {
    // The draft survives recreation; navigating away keys the page content and
    // starts a new session, matching the rest of Settings.
    var editing by rememberSaveable { mutableStateOf(false) }
    var revealEditor by remember { mutableStateOf(false) }
    var draftColumns by rememberSaveable { mutableIntStateOf(grid.columns) }
    var draftRows by rememberSaveable { mutableIntStateOf(grid.rows) }
    var draftSubgrid by rememberSaveable { mutableStateOf(grid.subgrid) }
    var rejection by rememberSaveable { mutableIntStateOf(GRID_REJECTION_NONE) }
    // Not saveable: a recreation cancels the in-flight submit with its scope and
    // re-enables Apply on the restored editor instead of leaving it stuck.
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_workspace_grid), style = homePreferenceStyle()) },
        supportingContent = {
            Column {
                Text(workspaceGridSummary(grid))
                if (locked) Text(stringResource(R.string.workspace_layout_locked))
            }
        },
        trailingContent = { SettingsGridGraphic(grid) },
        modifier = Modifier.vesnaFocusRing(radius = 12.dp).then(
            // Locked layouts disable the row; the supporting text names the reason.
            // While the editor is open, the row stays inert so a stray tap cannot
            // discard the draft.
            if (locked || editing) Modifier else Modifier.clickable(role = Role.Button) {
                draftColumns = grid.columns
                draftRows = grid.rows
                draftSubgrid = grid.subgrid
                rejection = GRID_REJECTION_NONE
                revealEditor = true
                editing = true
            },
        ),
    )
    if (!editing) return

    val requester = remember { BringIntoViewRequester() }
    var introPlaced by remember { mutableStateOf(false) }
    LaunchedEffect(revealEditor, introPlaced) {
        if (revealEditor && introPlaced) {
            requester.bringIntoView()
            revealEditor = false
        }
    }

    Spacer(Modifier.height(8.dp))
    Column {
        Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester).onPlaced { introPlaced = true }) {
            Text(
                stringResource(R.string.settings_workspace_grid),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.settings_workspace_grid_editor_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        WorkspaceGridDimensionChoice(
            label = stringResource(R.string.settings_workspace_grid_columns),
            selected = draftColumns,
            range = GridCanvas.MIN_COLUMNS..GridCanvas.MAX_COLUMNS,
            enabled = !submitting,
        ) {
            draftColumns = it
            rejection = GRID_REJECTION_NONE
        }
        Spacer(Modifier.height(8.dp))
        WorkspaceGridDimensionChoice(
            label = stringResource(R.string.settings_workspace_grid_rows),
            selected = draftRows,
            range = GridCanvas.MIN_ROWS..GridCanvas.MAX_ROWS,
            enabled = !submitting,
        ) {
            draftRows = it
            rejection = GRID_REJECTION_NONE
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(value = draftSubgrid, enabled = !submitting && !locked, role = Role.Checkbox) { draftSubgrid = it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = draftSubgrid, onCheckedChange = null, enabled = !submitting && !locked)
            Text(stringResource(R.string.settings_workspace_subgrid), Modifier.padding(start = 8.dp))
        }
        val notice = when {
            locked -> stringResource(R.string.workspace_layout_locked) to true
            rejection == GRID_REJECTION_TOO_MANY_ITEMS ->
                stringResource(R.string.settings_workspace_grid_too_many_items) to false
            rejection == GRID_REJECTION_LOCKED -> stringResource(R.string.workspace_layout_locked) to false
            else -> null
        }
        if (notice != null) {
            Spacer(Modifier.height(8.dp))
            WorkspaceGridNotice(notice.first, informational = notice.second)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (!submitting) {
                    scope.launch {
                        submitting = true
                        val result = onResize(GridCanvas(columns = draftColumns, rows = draftRows, subgrid = draftSubgrid))
                        submitting = false
                        when (result) {
                            GridResizeResult.APPLIED -> {
                                rejection = GRID_REJECTION_NONE
                                editing = false
                            }
                            GridResizeResult.TOO_MANY_ITEMS -> rejection = GRID_REJECTION_TOO_MANY_ITEMS
                            GridResizeResult.LOCKED -> rejection = GRID_REJECTION_LOCKED
                        }
                    }
                }
            },
            enabled = !submitting && !locked,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(),
        ) {
            Text(stringResource(R.string.settings_workspace_grid_apply), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                editing = false
                rejection = GRID_REJECTION_NONE
            },
            enabled = !submitting,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(),
        ) {
            Text(stringResource(R.string.settings_workspace_grid_cancel), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun WorkspaceGridDimensionChoice(
    label: String,
    selected: Int,
    range: IntRange,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(4.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val count = range.count()
        range.forEachIndexed { index, value ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = count),
                modifier = Modifier.vesnaFocusRing(),
            ) {
                Text(value.toString())
            }
        }
    }
}

@Composable
private fun WorkspaceGridNotice(text: String, informational: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = if (informational) MaterialTheme.colorScheme.tertiaryContainer
        else MaterialTheme.colorScheme.errorContainer,
        contentColor = if (informational) MaterialTheme.colorScheme.onTertiaryContainer
        else MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun workspaceGridSummary(grid: GridCanvas): String = stringResource(
    R.string.settings_workspace_grid_summary_fmt,
    pluralStringResource(R.plurals.workspace_grid_columns, grid.columns, grid.columns),
    pluralStringResource(R.plurals.workspace_grid_rows, grid.rows, grid.rows),
)

private const val GRID_REJECTION_NONE = 0
private const val GRID_REJECTION_TOO_MANY_ITEMS = 1
private const val GRID_REJECTION_LOCKED = 2

@Composable
private fun DefaultLauncherSetup(state: DefaultHomeState, onSetDefaultHome: () -> Unit) {
    Text(
        text = stringResource(state.summary),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (state == DefaultHomeState.AVAILABLE) {
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onSetDefaultHome,
            modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(),
        ) {
            Text(stringResource(R.string.menu_set_default_home), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun AboutContent(versionName: String) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Android renders the same adaptive artwork and mask as the installed app icon.
        AndroidView(
            factory = { viewContext ->
                ImageView(viewContext).apply {
                    setImageResource(R.mipmap.ic_launcher)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
            },
            modifier = Modifier.size(96.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.about_version_fmt, versionName),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.about_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.about_license),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, REPOSITORY_URL.toUri())) },
            modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(),
        ) {
            Text(stringResource(R.string.about_github), textAlign = TextAlign.Center)
        }
    }
}

private const val REPOSITORY_URL = "https://github.com/vladon/vesnalauncher"
