package dev.vladon.vesna.launcher.settings

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ClipData
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.sqlite.SQLiteException
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DockPinSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.data.drawerProfileIntentFilter
import dev.vladon.vesna.launcher.data.LayoutBackupReader
import dev.vladon.vesna.launcher.data.NovaBackupReader
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.FolderPreferences
import dev.vladon.vesna.launcher.settings.PageTransition
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.LabelFontScale
import dev.vladon.vesna.launcher.platform.IconPackInfo
import dev.vladon.vesna.launcher.notifications.NotificationBadges
import dev.vladon.vesna.launcher.notifications.VesnaNotificationListener
import dev.vladon.vesna.launcher.platform.IconPackResolver
import dev.vladon.vesna.launcher.settings.HomeOrientation
import dev.vladon.vesna.launcher.ui.HomeActivity
import dev.vladon.vesna.launcher.ui.LiveHomeIconGeometry
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockLayout
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.LayoutRestoreAttempt
import dev.vladon.vesna.launcher.workspace.LayoutRestorePreview
import dev.vladon.vesna.launcher.workspace.WorkspaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal const val EXTRA_DRAWER_FOLDER_ID = "dev.vladon.vesna.launcher.extra.DRAWER_FOLDER_ID"
internal const val EXTRA_FEED_OVERFLOW_ORIGIN = "dev.vladon.vesna.launcher.extra.FEED_OVERFLOW_ORIGIN"
internal const val EXTRA_CARDS_FROM_SETTINGS = "dev.vladon.vesna.launcher.extra.CARDS_FROM_SETTINGS"
private const val SETTINGS_NAVIGATION_STATE = "settings_navigation_state"

/** Entry point for Vesna's settings directory and named pages. */
class SettingsActivity : ComponentActivity() {
    internal var wallpaperPreviewBackground: ColorDrawable? = null
        private set
    private lateinit var workspace: WorkspacePreferences
    private lateinit var appearance: AppearancePreferences
    private lateinit var stylePreferences: SurfaceStylePreferences
    private lateinit var dockPreferences: DockPreferences
    private lateinit var drawerPreferences: DrawerPreferences
    private var restoredNavigationState: Bundle? = null
    private val navigation: SettingsNavigation by viewModels {
        viewModelFactory { initializer { SettingsNavigation(SettingsPage.fromIntent(intent), restoredNavigationState, intent.getBooleanExtra(EXTRA_FEED_OVERFLOW_ORIGIN, false)).also { restoredNavigationState = null } } }
    }
    private var defaultHome by mutableStateOf(DefaultHomeState.UNAVAILABLE)
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)
    private var effectiveThemeMode by mutableStateOf(ThemeMode.SYSTEM)
    private var autoTheme by mutableStateOf<AutoTheme?>(null)
    private var locationEnhancement by mutableStateOf(false)
    private var locationStatus by mutableStateOf(AutoLocationStatus.OFF)
    private var appliedNightOverride: Int? = null
    private var themeRecreationRequested = false
    private val themeTimeObserver by lazy { ThemeTimeObserver(this, ::onThemeTimeChanged) }
    private val autoLocation by lazy { AutoThemeLocation.controller(this) }
    private val locationChanged: () -> Unit = { refreshTheme() }
    private var iconShape by mutableStateOf(IconShapeMode.SYSTEM)
    private var iconPack by mutableStateOf(AppearancePreferences.SYSTEM_ICON_PACK)
    private var iconPackOptions by mutableStateOf<List<IconPackInfo>>(emptyList())
    private var palette by mutableStateOf(LauncherPalette.SYSTEM)
    private var resolvedPalette by mutableStateOf<ResolvedPalette?>(null)
    private var paletteRevision by mutableIntStateOf(0)
    private val wallpaperManager by lazy { getSystemService(WallpaperManager::class.java) }
    private val paletteWallpaperListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        WallpaperManager.OnColorsChangedListener { _, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0 && ::appearance.isInitialized && !isDestroyed &&
                (palette == LauncherPalette.SYSTEM || palette == LauncherPalette.WALLPAPER)
            ) refreshPalette()
        }
    } else null
    private var surfaceStyles by mutableStateOf<Map<StyleSurface, SurfaceStyle>>(emptyMap())
    private var layoutLocked by mutableStateOf(false)
    private var autoRelock by mutableStateOf(true)
    private var folderHorizontalPaging by mutableStateOf(false)
    private var searchBarPlacement by mutableStateOf(HomeSearchBarPlacement.BELOW_DOCK)
    private var pageTransition by mutableStateOf(PageTransition.SIMPLE)
    private var reduceMotion by mutableStateOf(false)
    private var appLaunchAnimation by mutableStateOf(AppLaunchAnimation.SYSTEM)
    private var pageLoop by mutableStateOf(false)
    private var pageIndicator by mutableStateOf(PageIndicator.LINE)
    private var wallpaperScroll by mutableStateOf(WallpaperScroll.ON)
    private var wallpaperTopShadow by mutableStateOf(false)
    private var wallpaperBottomShadow by mutableStateOf(false)
    private var gestureBindings by mutableStateOf(emptyMap<GestureId, GestureAction>())
    private var labelFontScalePercent by mutableStateOf(LabelFontScale.DEFAULT)
    private var labelFont by mutableStateOf(LabelFont.CONDENSED)
    private var labelShadow by mutableStateOf(true)
    private var labelSingleLine by mutableStateOf(true)
    /** Null until the persisted grid arrives; the row must not flash the default. */
    private var grid by mutableStateOf<GridCanvas?>(null)
    private var scaleViewportWidth by mutableIntStateOf(0)
    private var scaleViewportHeight by mutableIntStateOf(0)
    private val scaleViewportListener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
        val width = right - left
        val height = bottom - top
        if (width > 0 && width != scaleViewportWidth) scaleViewportWidth = width
        if (height > 0 && height != scaleViewportHeight) scaleViewportHeight = height
    }
    private var homePadding by mutableStateOf(WorkspacePadding.NONE to WorkspacePadding.NONE)
    private var widgetCornerRadiusDp by mutableIntStateOf(WorkspacePreferences.DEFAULT_WIDGET_CORNER_RADIUS_DP)
    private var widgetOverlapOnPlacement by mutableStateOf(false)
    private var widgetOverlapOnResize by mutableStateOf(false)
    private var pinNewApps by mutableStateOf(false)
    private var hideHomeAppNames by mutableStateOf(false)
    private var showDock by mutableStateOf(true)
    private var showDockLabels by mutableStateOf(false)
    private var dockBackgroundStyle by mutableStateOf(DockBackgroundStyle())
    private var dockPadding by mutableStateOf(DockPadding())
    private var dockCapacity by mutableStateOf<Int?>(null)
    private var dockPageCount by mutableStateOf<Int?>(null)
    private var dockPreviewLayout by mutableStateOf<DockLayout?>(null)
    private var dockPreviewFolderContents by mutableStateOf<Map<Long, List<FolderPin>>>(emptyMap())
    private var homeOrientation by mutableStateOf(HomeOrientation.PORTRAIT)
    private var homeIconPercent by mutableStateOf(IconScale.DEFAULT)
    private var dockIconPercent by mutableStateOf(IconScale.DEFAULT)
    private var dockFollowsHome by mutableStateOf(false)
    private var drawerLayoutMode by mutableStateOf(DrawerLayoutMode.GRID)
    private var drawerTabBarPlacement by mutableStateOf(DrawerTabBarPlacement.NONE)
    private var closeDrawerOnLaunch by mutableStateOf(false)
    private var rememberDrawerPosition by mutableStateOf(false)
    private var showKeyboardOnDrawerOpen by mutableStateOf(false)
    private var drawerOpening by mutableStateOf(DrawerOpening.SWIPE)
    private var homeButtonBinding by mutableStateOf(GestureAction.OPEN_SEARCH)
    private var homeButtonMainPageOnly by mutableStateOf(true)
    private var drawerSearchActions by mutableStateOf(false)
    private var drawerBackground by mutableStateOf(DrawerBackgroundMode.THEME)
    private var drawerIconPercent by mutableStateOf(IconScale.DEFAULT)
    private var drawerFollowsHome by mutableStateOf(true)
    internal var hasWorkProfile by mutableStateOf(false)
        private set
    internal var drawerProfilesAvailable by mutableStateOf(false)
        private set
    private val profileLifecycle = DrawerProfileLifecycle()
    private var profileJob: Job? = null
    internal val profileReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            profileLifecycle.onReceive(context, intent)
            refreshProfileState()
        }
    }
    private var notificationDots by mutableStateOf(false)
    private var notificationAccessGranted by mutableStateOf(false)
    internal var notificationListenerAccessCheck: () -> Boolean = { NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName) }
    private var showAppNames by mutableStateOf(true)
    private var showHomeDragTargets by mutableStateOf(false)
    private var drawerApps by mutableStateOf<List<LauncherApp>>(emptyList())
    private var hiddenDrawerApps by mutableStateOf<Set<AppKey>>(emptySet())
    private var setupIntent: Intent? = null
    private val homeRequest =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshDefaultHome() }
    private val badgeNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) postTestBadge() else Toast.makeText(this, R.string.settings_badge_test_permission_denied, Toast.LENGTH_SHORT).show()
        }

    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (::appearance.isInitialized) {
                syncLocation()
                refreshTheme()
            }
        }

    internal var requestAutoLocationPermission: () -> Unit = { locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }

    private val iconScalePreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == AppearancePreferences.THEME_MODE ||
            key == AppearancePreferences.THEME_SCHEDULE_DAY || key == AppearancePreferences.THEME_SCHEDULE_NIGHT ||
            key == AppearancePreferences.LOCATION_ENHANCEMENT
        ) {
            syncLocation()
            refreshTheme()
        }
        if (key == null || key == WorkspacePreferences.HOME_BUTTON_ACTION) homeButtonBinding = workspace.homeButtonBinding
        if (key == null || key == WorkspacePreferences.DRAWER_OPENS_BY_SWIPE || key == WorkspacePreferences.DRAWER_OPENS_BY_ICON) {
            drawerOpening = workspace.drawerOpening
        }
        if (key == null || GestureId.ALL.any { it.preferenceKey == key }) {
            gestureBindings = GestureId.ALL.associateWith { workspace.gestureBinding(it) }
        }
        if (key == null || key == WorkspacePreferences.WIDGET_OVERLAP_ON_PLACEMENT) widgetOverlapOnPlacement = workspace.widgetOverlapOnPlacement
        if (key == null || key == WorkspacePreferences.WIDGET_OVERLAP_ON_RESIZE) widgetOverlapOnResize = workspace.widgetOverlapOnResize
        if (key == null || key == "workspace_icon_scale_percent") homeIconPercent = workspace.iconScalePercent
        if (key == null || key == DockPreferences.ICON_SCALE_PERCENT) dockIconPercent = dockPreferences.iconScalePercent
        if (key == null || key == DockPreferences.FOLLOWS_HOME_ICON_SCALE) dockFollowsHome = dockPreferences.followsHomeIconScale
        if (key == null || key == DrawerPreferences.ICON_SCALE_PERCENT) drawerIconPercent = drawerPreferences.iconScalePercent
        if (key == null || key == DrawerPreferences.FOLLOWS_HOME_ICON_SCALE) drawerFollowsHome = drawerPreferences.followsHomeIconScale
        if (key == null || key == DrawerPreferences.TAB_BAR_PLACEMENT) drawerTabBarPlacement = drawerPreferences.tabBarPlacement
        if (key == null || key == DrawerPreferences.HIDDEN_APPS) hiddenDrawerApps = drawerPreferences.hiddenApps
        if (key == null || key.startsWith(DockPreferences.BACKGROUND_KEY_PREFIX)) dockBackgroundStyle = dockPreferences.backgroundStyle
        if (key == null || key.startsWith(DockPreferences.PADDING_KEY_PREFIX)) dockPadding = dockPreferences.padding
    }

    override fun attachBaseContext(newBase: Context) {
        val night = AppearancePreferences(newBase).resolveTheme().nightOverride
        appliedNightOverride = night
        super.attachBaseContext(
            if (night == null) newBase else newBase.createConfigurationContext(Configuration().apply { uiMode = night })
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        restoredNavigationState = savedInstanceState?.getBundle(SETTINGS_NAVIGATION_STATE)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            intent.getStringExtra(EXTRA_CARDS_FROM_SETTINGS)?.let { navigation.query = it }
        }
        appearance = AppearancePreferences(this)
        stylePreferences = SurfaceStylePreferences(this)
        workspace = WorkspacePreferences(this)
        dockPreferences = DockPreferences(this)
        dockPreferences.initializeIconScaleLink()
        drawerPreferences = DrawerPreferences(this)
        readPreferences()
        refreshNotificationAccess()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            paletteWallpaperListener?.let { wallpaperManager.addOnColorsChangedListener(it, Handler(Looper.getMainLooper())) }
        }
        workspace.registerListener(iconScalePreferenceListener)
        // View-layer launcher controls take their palette roles from the activity theme.
        if (palette.overlayStyle != 0) theme.applyStyle(palette.overlayStyle, true)
        if (Build.VERSION.SDK_INT >= 34) {
            val attributes = theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
            val drawable = try {
                attributes.getDrawable(0)
            } finally {
                attributes.recycle()
            }
            if (drawable is ColorDrawable && drawable.alpha == 255) {
                val background = drawable.mutate() as ColorDrawable
                wallpaperPreviewBackground = background
                window.setBackgroundDrawable(background)
            }
        }
        enableEdgeToEdge()
        window.decorView.addOnLayoutChangeListener(scaleViewportListener)
        val version = readVersionName()
        val workspaceRepository = VesnaApplication.graph(this).workspaceRepository
        setContent {
            LaunchedEffect(workspaceRepository) {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    workspaceRepository.grid.collect { grid = it }
                }
            }
            if (navigation.page == SettingsPage.APP_DRAWER || navigation.page == SettingsPage.HOME_SCREEN || navigation.page == SettingsPage.DOCK || navigation.page == SettingsPage.STYLE_FOLDERS || navigation.page == SettingsPage.STYLE_POPUP) {
                LaunchedEffect(Unit) {
                    repeatOnLifecycle(Lifecycle.State.STARTED) {
                        VesnaApplication.graph(this@SettingsActivity).controller.state.collect {
                            drawerApps = it.apps
                            if (it.pageIds.isNotEmpty()) {
                                dockCapacity = it.dockCapacity
                                dockPageCount = it.dockPageCount
                                if (it.catalogueReady) {
                                    dockPreviewLayout = it.dock
                                    dockPreviewFolderContents = it.folderContents
                                }
                            }
                        }
                    }
                }
            }
            val drawerGroupState = if (navigation.page == SettingsPage.DRAWER_GROUPS) {
                val state by VesnaApplication.graph(this@SettingsActivity).controller.state.collectAsState()
                state
            } else null
            val dark = effectiveThemeMode.isDark(isSystemInDarkTheme())
            val settingsStyle = surfaceStyles[StyleSurface.SETTINGS] ?: SurfaceStyle()
            val resolved = checkNotNull(resolvedPalette)
            val colors = remember(dark, palette, settingsStyle, resolved, paletteRevision) {
                settingsBaseColors(dark, palette, resolved, this@SettingsActivity).withSettingsStyle(settingsStyle)
            }
            val pageColors = remember(colors, settingsStyle, navigation.page) {
                if (navigation.page == SettingsPage.APP_DRAWER) drawerSettingsColors(colors, settingsStyle) else colors
            }
            val lightSystemBars = settingsStyle.surface?.let {
                readableStyleColor(Color.Black.toArgb(), colors.surface.toArgb()) == Color.Black.toArgb()
            } ?: !dark
            val groupColors = remember(pageColors, settingsStyle, navigation.page) {
                if (navigation.page == SettingsPage.DRAWER_GROUPS) drawerGroupColors(pageColors, settingsStyle) else null
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = groupColors?.darkStatusIcons ?: lightSystemBars
                    isAppearanceLightNavigationBars = groupColors?.darkNavigationIcons ?: lightSystemBars
                }
            }
            val geometryRevision = LiveHomeIconGeometry.revision
            val configuration = LocalConfiguration.current
            val landscapeHome = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                homeOrientation != HomeOrientation.PORTRAIT
            val insets = ViewCompat.getRootWindowInsets(window.decorView)
                ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()) ?: Insets.NONE
            val geometryInput = if (navigation.page == SettingsPage.HOME_SCREEN || navigation.page == SettingsPage.DOCK) grid?.let {
                IconScaleGeometryInput(
                    width = scaleViewportWidth.takeIf { width -> width > 0 } ?: resources.displayMetrics.widthPixels,
                    height = scaleViewportHeight.takeIf { height -> height > 0 } ?: resources.displayMetrics.heightPixels,
                    insets = insets,
                    grid = it,
                    padding = homePadding,
                    landscape = landscapeHome,
                    dockCapacity = dockCapacity ?: DockPages.DEFAULT_CAPACITY,
                    dockVisible = showDock,
                    dockLabels = (showAppNames && !hideHomeAppNames && showDockLabels) ||
                        dockPreviewLayout == null ||
                        dockPreviewLayout?.entries?.any { it is DockEntry.Folder && it.folder.title.isNotBlank() } == true,
                    dockPercent = if (dockFollowsHome) homeIconPercent else dockIconPercent,
                    labelPercent = labelFontScalePercent,
                    labelFont = labelFont,
                    labelShadow = labelShadow,
                    labelSingleLine = labelSingleLine,
                    searchPlacement = searchBarPlacement,
                )
            } else null
            val liveHomeMaximum = remember(geometryRevision, geometryInput) {
                if (geometryInput == null) null else
                    LiveHomeIconGeometry.homeMaximum(grid, homePadding.first.dp, homePadding.second.dp)
            }
            val liveDockMaximum = remember(geometryRevision, geometryInput) {
                if (geometryInput == null) null else LiveHomeIconGeometry.dockMaximum(
                    dockCapacity, showAppNames && !hideHomeAppNames && showDockLabels,
                    grid, homePadding.first.dp, homePadding.second.dp,
                )
            }
            val projectedGeometry = if (geometryInput != null && (liveHomeMaximum == null || liveDockMaximum == null)) {
                val geometry = remember(configuration.fontScale, configuration.densityDpi, landscapeHome) {
                    val homeConfiguration = Configuration(resources.configuration).apply {
                        orientation = if (landscapeHome) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
                    }
                    IconScaleGeometry(ContextThemeWrapper(createConfigurationContext(homeConfiguration), theme))
                }
                remember(geometry, geometryInput) { geometry.measure(geometryInput) }
            } else null
            val homeScaleMaximum = liveHomeMaximum ?: projectedGeometry?.homeMaximum
            val dockScaleMaximum = liveDockMaximum ?: projectedGeometry?.dockMaximum
            VesnaTheme(dark = dark, palette = palette, colorScheme = pageColors) {
                key(navigation.entry) {
                    if (navigation.page == SettingsPage.DRAWER_GROUPS && intent.getStringExtra(EXTRA_DRAWER_FOLDER_ID) != null) {
                        DrawerGroupsScreen(
                            store = VesnaApplication.graph(this@SettingsActivity).drawerGroups,
                            apps = drawerGroupState?.apps ?: drawerApps,
                            hasWorkProfile = hasWorkProfile,
                            catalogueReady = drawerGroupState?.catalogueReady ?: false,
                            profilesAvailable = drawerProfilesAvailable,
                            onBack = ::finish,
                            initialFolderId = intent.getStringExtra(EXTRA_DRAWER_FOLDER_ID),
                        )
                    } else CompositionLocalProvider(LocalContentColor provides pageColors.onSurface) {
                        SettingsScreen(
                        page = navigation.page,
                        query = navigation.query,
                        onQueryChange = { navigation.query = it },
                        searchTarget = navigation.searchTarget,
                        homeSearchBackToHome = navigation.homeSearchStyleReturn,
                        onNavigate = { page, target ->
                            if (page == SettingsPage.ROOT && target == null && navigation.page == SettingsPage.FEED && navigation.feedOverflowOrigin) {
                                finish()
                            } else {
                                if (navigation.page == SettingsPage.FOLDERS) {
                                    folderHorizontalPaging = FolderPreferences(this@SettingsActivity).horizontalPaging
                                }
                                navigation.navigate(page, target)
                            }
                        },
                        onManageCards = {
                            startActivity(
                                Intent(this, HomeActivity::class.java)
                                    .setAction("dev.vladon.vesna.launcher.action.MANAGE_CARDS")
                                    .putExtra(EXTRA_CARDS_FROM_SETTINGS, navigation.query)
                            )
                        },
                        onResetInputFocus = ::parkWindowFocus,
                        versionName = version,
                        defaultHome = defaultHome,
                        onSetDefaultHome = ::requestDefaultHome,
                        themeMode = themeMode,
                        onThemeSelected = ::selectTheme,
                        effectiveThemeMode = effectiveThemeMode,
                        autoTheme = autoTheme,
                        locationEnhancement = locationEnhancement,
                        locationStatus = locationStatus,
                        onLocationEnhancementChanged = ::changeLocationEnhancement,
                        iconShape = iconShape,
                        onIconShapeSelected = ::selectIconShape,
                        iconPack = iconPack,
                        iconPackOptions = iconPackOptions,
                        onIconPackSelected = ::selectIconPack,
                        palette = palette,
                        onPaletteSelected = ::selectPalette,
                        surfaceStyles = surfaceStyles,
                        styleRole = navigation.styleRole,
                        onStyleRoleChange = { navigation.styleRole = it },
                        onStyleColorChange = ::changeStyleColor,
                        onPopupIconPaletteChange = ::changePopupIconPalette,
                        onStyleMinimumTextContrastChange = ::changeStyleMinimumTextContrast,
                        onStyleMinimumTextContrastReset = ::resetStyleMinimumTextContrast,
                        onStyleMinimumTextToneDifferenceChange = ::changeStyleMinimumTextToneDifference,
                        onStyleMinimumAccentContrastChange = ::changeStyleMinimumAccentContrast,
                        showAppNames = showAppNames,
                        onShowAppNamesChanged = ::changeAppNameVisibility,
                        showHomeDragTargets = showHomeDragTargets,
                        onShowHomeDragTargetsChanged = { enabled ->
                            appearance.showHomeDragTargets = enabled
                            showHomeDragTargets = enabled
                        },
                        layoutLocked = layoutLocked,
                        drawerOpening = drawerOpening,
                        onDrawerOpeningChanged = { workspace.drawerOpening = it },
                        onLayoutLockedChanged = { locked ->
                            workspace.layoutLocked = locked
                            layoutLocked = locked
                        },
                        autoRelock = autoRelock,
                        folderHorizontalPaging = folderHorizontalPaging,
                        onFolderHorizontalPagingChanged = { enabled ->
                            FolderPreferences(this@SettingsActivity).horizontalPaging = enabled
                            folderHorizontalPaging = enabled
                        },
                        homeButtonBinding = homeButtonBinding,
                        onHomeButtonBindingChanged = { action ->
                            homeButtonBinding = action
                        },
                        homeButtonMainPageOnly = homeButtonMainPageOnly,
                        onHomeButtonMainPageOnlyChanged = { enabled ->
                            workspace.homeButtonMainPageOnly = enabled
                            homeButtonMainPageOnly = enabled
                        },
                        onAutoRelockChanged = { enabled ->
                            workspace.autoRelock = enabled
                            autoRelock = enabled
                        },
                        searchBarPlacement = searchBarPlacement,
                        onSearchBarPlacementChanged = { placement ->
                            workspace.searchBarPlacement = placement
                            searchBarPlacement = placement
                        },
                        pageTransition = pageTransition,
                        onPageTransitionChanged = { transition ->
                            workspace.pageTransition = transition
                            pageTransition = transition
                        },
                        reduceMotion = reduceMotion,
                        onReduceMotionChanged = { enabled ->
                            appearance.reduceMotion = enabled
                            reduceMotion = enabled
                        },
                        appLaunchAnimation = appLaunchAnimation,
                        onAppLaunchAnimationChanged = { animation ->
                            appearance.appLaunchAnimation = animation
                            appLaunchAnimation = animation
                        },
                        pageLoop = pageLoop,
                        onPageLoopChanged = { loop ->
                            workspace.pageLoop = loop
                            pageLoop = loop
                        },
                        pageIndicator = pageIndicator,
                        onPageIndicatorChanged = { style ->
                            workspace.pageIndicator = style
                            pageIndicator = style
                        },
                        gestureBindings = gestureBindings,
                        onGestureBindingChanged = { gesture, action ->
                            gestureBindings = gestureBindings + (gesture to action)
                        },
                        wallpaperScroll = wallpaperScroll,
                        onWallpaperScrollChanged = { scroll ->
                            workspace.wallpaperScroll = scroll
                            wallpaperScroll = scroll
                        },
                        wallpaperTopShadow = wallpaperTopShadow,
                        onWallpaperTopShadowChanged = { enabled ->
                            appearance.homeTopShadow = enabled
                            wallpaperTopShadow = enabled
                        },
                        wallpaperBottomShadow = wallpaperBottomShadow,
                        onWallpaperBottomShadowChanged = { enabled ->
                            appearance.homeBottomShadow = enabled
                            wallpaperBottomShadow = enabled
                        },
                        labelFontScalePercent = labelFontScalePercent,
                        onLabelFontScaleChanged = { percent ->
                            workspace.labelFontScalePercent = percent
                            labelFontScalePercent = percent
                        },
                        labelFont = labelFont,
                        onLabelFontChanged = { font ->
                            workspace.labelFont = font
                            labelFont = font
                        },
                        labelShadow = labelShadow,
                        onLabelShadowChanged = { enabled ->
                            workspace.labelShadow = enabled
                            labelShadow = enabled
                        },
                        labelSingleLine = labelSingleLine,
                        onLabelSingleLineChanged = { enabled ->
                            workspace.labelSingleLine = enabled
                            labelSingleLine = enabled
                        },
                        homePadding = homePadding,
                        onHomePaddingChanged = { horizontal, vertical ->
                            workspace.homePadding = horizontal to vertical
                            homePadding = horizontal to vertical
                        },
                        widgetCornerRadiusDp = widgetCornerRadiusDp,
                        onWidgetCornerRadiusChanged = { radius ->
                            workspace.widgetCornerRadiusDp = radius
                            widgetCornerRadiusDp = radius
                        },
                        widgetOverlapOnPlacement = widgetOverlapOnPlacement,
                        onWidgetOverlapOnPlacementChanged = { enabled ->
                            workspace.widgetOverlapOnPlacement = enabled
                            widgetOverlapOnPlacement = enabled
                        },
                        widgetOverlapOnResize = widgetOverlapOnResize,
                        onWidgetOverlapOnResizeChanged = { enabled ->
                            workspace.widgetOverlapOnResize = enabled
                            widgetOverlapOnResize = enabled
                        },
                        grid = grid,
                        onApplyGridResize = { target -> workspaceRepository.resizeGrid(target, updateSubgrid = true) },
                        pinNewApps = pinNewApps,
                        onPinNewAppsChanged = { enabled ->
                            workspace.pinNewApps = enabled
                            pinNewApps = enabled
                        },
                        hideHomeAppNames = hideHomeAppNames,
                        onHideHomeAppNamesChanged = { hidden ->
                            workspace.hideHomeAppNames = hidden
                            hideHomeAppNames = hidden
                        },
                        showDock = showDock,
                        onShowDockChanged = { visible ->
                            dockPreferences.visible = visible
                            showDock = visible
                        },
                        showDockLabels = showDockLabels,
                        onShowDockLabelsChanged = { visible ->
                            dockPreferences.showLabels = visible
                            showDockLabels = visible
                        },
                        dockBackgroundStyle = dockBackgroundStyle,
                        onDockBackgroundStyleChange = { change ->
                            dockPreferences.backgroundStyle = change(dockPreferences.backgroundStyle)
                            dockBackgroundStyle = dockPreferences.backgroundStyle
                        },
                        dockPadding = dockPadding,
                        onDockPaddingChanged = { value ->
                            dockPreferences.padding = value
                            dockPadding = value
                        },
                        dockCapacity = dockCapacity,
                        onDockCapacityChanged = ::changeDockCapacity,
                        dockPageCount = dockPageCount,
                        dockPreviewLayout = dockPreviewLayout,
                        dockPreviewFolderContents = dockPreviewFolderContents,
                        onDockPageCountChanged = ::changeDockPageCount,
                        homeOrientation = homeOrientation,
                        onHomeOrientationSelected = ::selectHomeOrientation,
                        homeScaleMaximum = homeScaleMaximum,
                        dockScaleMaximum = dockScaleMaximum,
                        homeIconPercent = homeIconPercent,
                        onHomeIconPercentChanged = { percent ->
                            workspace.iconScalePercent = percent
                            homeIconPercent = percent
                        },
                        dockIconPercent = dockIconPercent,
                        onDockIconPercentChanged = { percent ->
                            dockPreferences.iconScalePercent = percent
                            dockIconPercent = percent
                        },
                        dockFollowsHome = dockFollowsHome,
                        onDockFollowsHomeChanged = { follow ->
                            dockPreferences.followsHomeIconScale = follow
                            dockFollowsHome = follow
                        },
                        onExportLayout = { uriText -> exportLayout(workspaceRepository, uriText) },
                        onShareLayout = ::shareLayout,
                        onSetupReplayFinished = ::readPreferences,
                        onRestoreLayout = { uriText -> openRestore(workspaceRepository, uriText) },
                        onNovaRestoreLayout = { uriText -> openNovaRestore(workspaceRepository, uriText) },
                        onConfirmRestore = { preview -> confirmLayoutRestore(preview) },
                        onResetSettings = ::resetSettings,
                        drawerLayoutMode = drawerLayoutMode,
                        onDrawerLayoutModeSelected = ::changeDrawerLayoutMode,
                        drawerTabBarPlacement = drawerTabBarPlacement,
                        onDrawerTabBarPlacementSelected = { placement ->
                            drawerPreferences.tabBarPlacement = placement
                            drawerTabBarPlacement = placement
                        },
                        closeDrawerOnLaunch = closeDrawerOnLaunch,
                        onCloseDrawerOnLaunchChanged = { enabled ->
                            drawerPreferences.closeOnLaunch = enabled
                            closeDrawerOnLaunch = enabled
                        },
                        rememberDrawerPosition = rememberDrawerPosition,
                        onRememberDrawerPositionChanged = { enabled ->
                            drawerPreferences.rememberPosition = enabled
                            rememberDrawerPosition = enabled
                        },
                        showKeyboardOnDrawerOpen = showKeyboardOnDrawerOpen,
                        onShowKeyboardOnDrawerOpenChanged = { enabled ->
                            drawerPreferences.keyboardOnOpen = enabled
                            showKeyboardOnDrawerOpen = enabled
                        },
                        drawerSearchActions = drawerSearchActions,
                        onDrawerSearchActionsChanged = { enabled ->
                            drawerPreferences.externalSearchActions = enabled
                            drawerSearchActions = enabled
                        },
                        drawerBackground = drawerBackground,
                        onDrawerBackgroundSelected = { mode ->
                            drawerPreferences.background = mode
                            drawerBackground = mode
                        },
                        drawerIconPercent = drawerIconPercent,
                        onDrawerIconPercentChanged = { percent ->
                            drawerPreferences.iconScalePercent = percent
                            drawerIconPercent = percent
                        },
                        drawerFollowsHome = drawerFollowsHome,
                        onDrawerFollowsHomeChanged = { follow ->
                            drawerPreferences.followsHomeIconScale = follow
                            drawerFollowsHome = follow
                        },
                        hasWorkProfile = hasWorkProfile,
                        notificationDots = notificationDots,
                        onNotificationDotsChanged = { enabled ->
                            // One pref writer: the badge store owns the key and
                            // bumps the update flow so tiles rebind immediately.
                            NotificationBadges.enabled = enabled
                            notificationDots = enabled
                            if (enabled && !notificationAccessGranted) NotificationBadges.clear()
                        },
                        onTestNotification = ::requestTestBadge,
                        notificationAccessGranted = notificationAccessGranted,
                        onNotificationAccessClicked = ::openNotificationAccessSettings,
                        drawerApps = drawerGroupState?.apps ?: drawerApps,
                        drawerCatalogueReady = drawerGroupState?.catalogueReady ?: false,
                        drawerProfilesAvailable = drawerProfilesAvailable,
                        hiddenDrawerApps = hiddenDrawerApps,
                        onDrawerAppHiddenChanged = ::changeDrawerVisibility,
                        )
                    }
                }
            }
        }
        parkWindowFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBundle(SETTINGS_NAVIGATION_STATE, navigation.saveState())
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
        navigation.open(intent)
        parkWindowFocus()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(this, profileReceiver, drawerProfileIntentFilter(), ContextCompat.RECEIVER_EXPORTED)
        themeTimeObserver.start()
        refreshTheme()
    }

    override fun onStop() {
        profileJob?.cancel()
        profileJob = null
        unregisterReceiver(profileReceiver)
        profileLifecycle.clear()
        themeTimeObserver.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        autoLocation.start(locationChanged, appearance.themeMode == ThemeMode.AUTO && appearance.locationEnhancement)
        readPreferences()
        refreshProfileState()
        refreshDefaultHome()
        // The grant flips in the system page this row deep-links to.
        refreshNotificationAccess()
    }

    override fun onPause() {
        autoLocation.stop(locationChanged)
        super.onPause()
    }

    override fun onDestroy() {
        workspace.unregisterListener(iconScalePreferenceListener)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            paletteWallpaperListener?.let { wallpaperManager.removeOnColorsChangedListener(it) }
        }
        window.decorView.removeOnLayoutChangeListener(scaleViewportListener)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::appearance.isInitialized) refreshTheme()
        if (::appearance.isInitialized) refreshPalette()
    }

    private fun parkWindowFocus() {
        // Keep initial keyboard focus off search, including on Android 8 and in non-touch mode.
        findViewById<ViewGroup>(android.R.id.content).apply {
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            isFocusableInTouchMode = true
            // This noninteractive focus parking container must not tint the whole screen.
            setDefaultFocusHighlightEnabled(false)
            requestFocus()
        }
    }

    private fun readPreferences() {
        refreshTheme()
        iconShape = appearance.iconShape
        iconPack = appearance.iconPack
        palette = appearance.palette
        refreshPalette()
        surfaceStyles = StyleSurface.entries.associateWith(stylePreferences::get)
        showAppNames = appearance.showAppNames
        showHomeDragTargets = appearance.showHomeDragTargets
        layoutLocked = workspace.layoutLocked
        autoRelock = workspace.autoRelock
        folderHorizontalPaging = FolderPreferences(this).horizontalPaging
        searchBarPlacement = workspace.searchBarPlacement
        pageTransition = workspace.pageTransition
        reduceMotion = appearance.reduceMotion
        appLaunchAnimation = appearance.appLaunchAnimation
        pageLoop = workspace.pageLoop
        pageIndicator = workspace.pageIndicator
        wallpaperScroll = workspace.wallpaperScroll
        wallpaperTopShadow = appearance.homeTopShadow
        wallpaperBottomShadow = appearance.homeBottomShadow
        gestureBindings = GestureId.ALL.associateWith { workspace.gestureBinding(it) }
        labelFontScalePercent = workspace.labelFontScalePercent
        labelFont = workspace.labelFont
        labelShadow = workspace.labelShadow
        labelSingleLine = workspace.labelSingleLine
        homePadding = workspace.homePadding
        widgetCornerRadiusDp = workspace.widgetCornerRadiusDp
        widgetOverlapOnPlacement = workspace.widgetOverlapOnPlacement
        widgetOverlapOnResize = workspace.widgetOverlapOnResize
        pinNewApps = workspace.pinNewApps
        hideHomeAppNames = workspace.hideHomeAppNames
        showDock = dockPreferences.visible
        showDockLabels = dockPreferences.showLabels
        dockBackgroundStyle = dockPreferences.backgroundStyle
        dockPadding = dockPreferences.padding
        homeOrientation = workspace.orientation
        drawerLayoutMode = drawerPreferences.layoutMode
        drawerTabBarPlacement = drawerPreferences.tabBarPlacement
        closeDrawerOnLaunch = drawerPreferences.closeOnLaunch
        rememberDrawerPosition = drawerPreferences.rememberPosition
        showKeyboardOnDrawerOpen = drawerPreferences.keyboardOnOpen
        drawerOpening = workspace.drawerOpening
        homeButtonBinding = workspace.homeButtonBinding
        homeButtonMainPageOnly = workspace.homeButtonMainPageOnly
        drawerSearchActions = drawerPreferences.externalSearchActions
        drawerBackground = drawerPreferences.background
        homeIconPercent = workspace.iconScalePercent
        dockIconPercent = dockPreferences.iconScalePercent
        dockFollowsHome = dockPreferences.followsHomeIconScale
        drawerIconPercent = drawerPreferences.iconScalePercent
        drawerFollowsHome = drawerPreferences.followsHomeIconScale
        notificationDots = NotificationBadges.enabled
        hiddenDrawerApps = drawerPreferences.hiddenApps
        lifecycleScope.launch {
            iconPackOptions = withContext(Dispatchers.IO) {
                IconPackResolver(applicationContext, appearance).installedPacks()
            }
        }
    }

    private fun refreshProfileState() {
        profileJob?.cancel()
        hasWorkProfile = false
        drawerProfilesAvailable = false
        val ticket = profileLifecycle.revision
        profileJob = lifecycleScope.launch {
            val access = withContext(Dispatchers.IO) {
                profileLifecycle.mask(drawerProfileAccess(applicationContext))
            }
            if (profileLifecycle.revision == ticket && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                hasWorkProfile = access.workSerial != null
                drawerProfilesAvailable = access.complete
            }
        }
    }

    private fun refreshNotificationAccess() {
        notificationAccessGranted = notificationListenerAccessCheck()
        if (notificationDots && !notificationAccessGranted) NotificationBadges.clear()
    }

    internal fun openNotificationAccessSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        ComponentName(this, VesnaNotificationListener::class.java).flattenToString(),
                    ),
                )
                return
            } catch (e: ActivityNotFoundException) {
                // Fall back to the general notification listener settings.
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_notification_access_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestTestBadge() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            badgeNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            postTestBadge()
        }
    }

    private fun postTestBadge() {
        val notifications = NotificationManagerCompat.from(this)
        if (!notifications.areNotificationsEnabled()) {
            Toast.makeText(this, R.string.settings_badge_test_permission_denied, Toast.LENGTH_SHORT).show()
            return
        }
        val channelId = "badge_test"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channelId, getString(R.string.settings_badge_test), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { setShowBadge(true) },
        )
        val destination = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/notification-badges"), this, SettingsActivity::class.java)
        val contentIntent = PendingIntent.getActivity(this, 0, destination, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_clear_search)
            .setContentTitle(getString(R.string.settings_badge_test_title))
            .setContentText(getString(R.string.settings_badge_test_text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        try {
            notifications.notify(200, notification)
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.settings_badge_test_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun resetSettings(): Boolean = withContext(kotlinx.coroutines.NonCancellable) {
        if (!VesnaApplication.graph(this@SettingsActivity).controller.resetSettings()) return@withContext false
        NotificationBadges.clear()
        Toast.makeText(applicationContext, R.string.settings_reset_success, Toast.LENGTH_SHORT).show()
        if (!themeRecreationRequested && !isFinishing && !isDestroyed) recreate()
        true
    }

    private fun selectTheme(mode: ThemeMode) {
        if (mode != appearance.themeMode) appearance.themeMode = mode
        refreshTheme()
    }

    private fun syncLocation() {
        autoLocation.update(appearance.themeMode == ThemeMode.AUTO && appearance.locationEnhancement)
    }

    private fun changeLocationEnhancement(enabled: Boolean) {
        appearance.locationEnhancement = enabled
        syncLocation()
        refreshTheme()
        if (enabled && !autoLocation.hasPermission()) {
            requestAutoLocationPermission()
        }
    }

    internal fun onThemeTimeChanged() {
        syncLocation()
        refreshTheme()
    }

    private fun refreshTheme() {
        val mode = appearance.themeMode
        locationEnhancement = appearance.locationEnhancement
        val location = if (mode == ThemeMode.AUTO) appearance.autoLocationState() else AutoLocationState(AutoLocationStatus.OFF)
        locationStatus = location.status
        val now = if (mode == ThemeMode.AUTO) ThemeTimeSource.nowZoned() else null
        val automatic = now?.let { AutoTheme.forTime(it, location.fix) }
        autoTheme = automatic
        val effective = if (automatic != null && now != null) {
            if (automatic.isDark(now.toInstant())) ThemeMode.DARK else ThemeMode.LIGHT
        } else appearance.resolveTheme(mode)
        themeMode = mode
        effectiveThemeMode = effective
        if (effective.nightOverride != appliedNightOverride &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            !themeRecreationRequested && !isFinishing && !isDestroyed
        ) {
            themeRecreationRequested = true
            recreate()
        }
    }

    private fun selectIconShape(shape: IconShapeMode) {
        if (shape == iconShape) return
        appearance.iconShape = shape
        iconShape = shape
    }

    /** Catalogue artwork rebuilds when Home resumes; this only records the choice. */
    private fun selectIconPack(packageName: String) {
        if (packageName == iconPack) return
        appearance.iconPack = packageName
        iconPack = packageName
    }

    private fun refreshPalette() {
        val resolved = loadPalette(this, palette)
        installPalette(resolved)
        resolvedPalette = resolved
        paletteRevision++
    }

    private fun selectPalette(chosen: LauncherPalette) {
        val oldOverlay = palette.overlayStyle
        if (chosen != palette) appearance.palette = chosen
        palette = chosen
        refreshPalette()
        if (chosen.overlayStyle != oldOverlay) recreate()
    }

    private fun changeStyleColor(surface: StyleSurface, role: StyleColorRole, argb: Int?) {
        stylePreferences.set(surface, role, argb)
        if (surface.isSearchBar && role == StyleColorRole.TEXT && argb == null) {
            stylePreferences.resetMinimumTextContrast(surface)
            stylePreferences.resetMinimumTextToneDifference(surface)
        }
        surfaceStyles = surfaceStyles + (surface to stylePreferences.get(surface))
    }

    private fun changePopupIconPalette(index: Int) {
        stylePreferences.setPopupIconPaletteIndex(index)
        surfaceStyles = surfaceStyles + (StyleSurface.POPUP to stylePreferences.get(StyleSurface.POPUP))
    }

    private fun changeStyleMinimumTextContrast(surface: StyleSurface, contrast: Int) {
        stylePreferences.setMinimumTextContrast(surface, contrast)
        surfaceStyles = surfaceStyles + StyleSurface.entries
            .filter { it == surface || it.legacyParent == surface }
            .associateWith(stylePreferences::get)
    }

    private fun resetStyleMinimumTextContrast(surface: StyleSurface) {
        stylePreferences.resetMinimumTextContrast(surface)
        surfaceStyles = surfaceStyles + StyleSurface.entries
            .filter { it == surface || it.legacyParent == surface }
            .associateWith(stylePreferences::get)
    }

    private fun changeStyleMinimumTextToneDifference(surface: StyleSurface, difference: Int) {
        if (surfaceStyles[surface]?.minimumTextToneDifference == difference) return
        stylePreferences.setMinimumTextToneDifference(surface, difference)
        surfaceStyles = surfaceStyles + StyleSurface.entries
            .filter { it == surface || it.legacyParent == surface }
            .associateWith(stylePreferences::get)
    }

    private fun changeStyleMinimumAccentContrast(surface: StyleSurface, contrast: Int) {
        if (surfaceStyles[surface]?.minimumAccentContrast == contrast) return
        stylePreferences.setMinimumAccentContrast(surface, contrast)
        surfaceStyles = surfaceStyles + (surface to stylePreferences.get(surface))
    }

    private fun changeAppNameVisibility(visible: Boolean) {
        appearance.showAppNames = visible
        showAppNames = visible
    }

    private fun changeDockCapacity(slots: Int) {
        if (slots == dockCapacity) return
        dockCapacity = slots
        lifecycleScope.launch {
            VesnaApplication.graph(this@SettingsActivity).workspaceRepository.setDockGeometry(capacity = slots)
        }
    }

    private fun changeDockPageCount(pages: Int) {
        if (pages == dockPageCount) return
        dockPageCount = pages
        lifecycleScope.launch {
            VesnaApplication.graph(this@SettingsActivity).workspaceRepository.setDockGeometry(pageCount = pages)
        }
    }

    /** Home applies the choice on its next resume; launched apps keep the device orientation. */
    private fun selectHomeOrientation(orientation: HomeOrientation) {
        if (orientation == homeOrientation) return
        workspace.orientation = orientation
        homeOrientation = orientation
    }

    private fun changeDrawerLayoutMode(mode: DrawerLayoutMode) {
        if (mode == drawerLayoutMode) return
        drawerPreferences.layoutMode = mode
        drawerLayoutMode = mode
    }

    private fun changeDrawerVisibility(app: AppKey, hidden: Boolean) {
        val current = drawerPreferences.hiddenApps
        val updated = if (hidden) current + app else current - app
        drawerPreferences.hiddenApps = updated
        hiddenDrawerApps = updated
    }

    private fun refreshDefaultHome() {
        val checker = VesnaApplication.graph(this).homeRoleChecker
        val active = checker.isDefaultHome()
        setupIntent = if (active) null else checker.defaultHomeRequestIntent()
        defaultHome = when {
            active -> DefaultHomeState.ACTIVE
            setupIntent != null -> DefaultHomeState.AVAILABLE
            else -> DefaultHomeState.UNAVAILABLE
        }
    }

    private fun requestDefaultHome() {
        setupIntent?.let { homeRequest.launch(it) }
    }

    private fun readVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
    } catch (e: PackageManager.NameNotFoundException) {
        ""
    }

    /**
     * Writes the exported snapshot to the SAF location the user picked
     * (ADR-BACKUP-1 part 1). The document is written in one pass from the
     * fully built snapshot, so a failed write never leaves a torn layout
     * behind — the restore side validates the file again anyway.
     */
    private suspend fun exportLayout(repository: WorkspaceRepository, uriText: String): Boolean = try {
        val json = repository.exportLayout().toJson()
        contentResolver.openOutputStream(Uri.parse(uriText))?.use { stream ->
            stream.write(json.toByteArray(Charsets.UTF_8))
            stream.flush()
        } != null
    } catch (e: Exception) {
        false
    }

    private fun shareLayout() {
        val repository = VesnaApplication.graph(this).workspaceRepository
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val directory = File(cacheDir, "layout_share")
                    if (!directory.exists() && !directory.mkdirs()) throw java.io.IOException("Cannot create temporary backup directory")
                    val expiresBefore = System.currentTimeMillis() - 24L * 60 * 60 * 1000
                    directory.listFiles()?.filter { it.isFile && it.lastModified() < expiresBefore }?.forEach { it.delete() }
                    val file = File(directory, "vesna-layout-${UUID.randomUUID()}.json")
                    file.writeText(repository.exportLayout().toJson(), Charsets.UTF_8)
                    FileProvider.getUriForFile(this@SettingsActivity, "${packageName}.backup-share", file)
                }
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(contentResolver, getString(R.string.settings_layout_share), uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, getString(R.string.settings_layout_share_chooser_title)))
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                Toast.makeText(this@SettingsActivity, R.string.settings_layout_share_failure, Toast.LENGTH_SHORT).show()
            }
        }
    }

}

internal suspend fun Context.openRestore(repository: WorkspaceRepository, uriText: String): LayoutRestoreAttempt =
    readLayoutRestore(repository, uriText, nova = false)

internal suspend fun Context.openNovaRestore(repository: WorkspaceRepository, uriText: String): LayoutRestoreAttempt =
    readLayoutRestore(repository, uriText, nova = true)

private suspend fun Context.readLayoutRestore(
    repository: WorkspaceRepository,
    uriText: String,
    nova: Boolean,
): LayoutRestoreAttempt = withContext(Dispatchers.IO) {
    try {
        val open = { contentResolver.openInputStream(Uri.parse(uriText)) }
        val snapshot = if (nova) {
            NovaBackupReader.read(cacheDir, open = open).withLauncherComponents { pkg ->
                packageManager.getLaunchIntentForPackage(pkg)?.component?.className
            }
        } else {
            LayoutBackupReader.readJson(open = open)
        }
        LayoutRestoreAttempt.Ready(
            repository.restorePreview(snapshot) { pkg ->
                packageManager.getLaunchIntentForPackage(pkg) != null
            }
        )
    } catch (e: LayoutSnapshotException) {
        LayoutRestoreAttempt.Rejected(e.message)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LayoutRestoreAttempt.Rejected()
    }
}

internal suspend fun Context.confirmLayoutRestore(
    preview: LayoutRestorePreview,
    firstRun: Boolean = false,
): Boolean {
    val graph = VesnaApplication.graph(this)
    val controller = graph.controller
    var prepared = false
    return try {
        controller.prepareForLayoutRestore()
        prepared = true
        withContext(kotlinx.coroutines.NonCancellable) {
            val firstPage = withContext(Dispatchers.IO) {
                graph.workspaceRepository.applyRestore(
                    preview.snapshot,
                    preview.drawerOverrideProfileSerial,
                    preview.drawerOverridesBefore,
                    firstRun = firstRun,
                )
            }
            controller.onLayoutRestored(firstPage)
        }
        true
    } catch (e: LayoutSnapshotException) {
        false
    } catch (e: SQLiteException) {
        false
    } finally {
        if (prepared) controller.finishLayoutRestore()
    }
}

internal fun LayoutSnapshot.withLauncherComponents(launcherClassFor: (String) -> String?): LayoutSnapshot {
    fun className(pkg: String, original: String) = launcherClassFor(pkg) ?: original
    return copy(
        dock = dock.map {
            if (it is DockPinSnapshot && it.shortcutId == null && it.legacyId == null) {
                it.copy(className = className(it.packageName, it.className))
            } else it
        },
        pins = pins.map {
            if (it.shortcutId == null && it.legacyId == null) {
                it.copy(className = className(it.packageName, it.className))
            } else it
        },
    )
}

private fun Bundle?.settingsPage(key: String, fallback: SettingsPage): SettingsPage {
    val name = this?.getString(key) ?: return fallback
    return SettingsPage.entries.find { it.name == name } ?: fallback
}

/** The current Settings session survives configuration changes and process restoration, not a new entry. */
private class SettingsNavigation(initialPage: SettingsPage, savedState: Bundle?, initialFeedOverflowOrigin: Boolean) : ViewModel() {
    var feedOverflowOrigin by mutableStateOf(savedState?.getBoolean("feedOverflowOrigin", initialPage == SettingsPage.FEED && initialFeedOverflowOrigin) ?: (initialPage == SettingsPage.FEED && initialFeedOverflowOrigin))
        private set
    var page by mutableStateOf(savedState.settingsPage("page", initialPage))
        private set
    var query by mutableStateOf(savedState?.getString("query") ?: "")
    var styleRole by mutableStateOf(savedState?.getString("styleRole")?.let { name -> StyleColorRole.entries.find { it.name == name } } ?: StyleColorRole.SURFACE)
    var searchTarget by mutableStateOf<Int?>(savedState?.let { if (it.containsKey("searchTarget")) it.getInt("searchTarget") else null })
        private set
    var entry by mutableIntStateOf(savedState?.getInt("entry") ?: 0)
        private set
    private var parentTab = savedState.settingsPage("parentTab", SettingsPage.ROOT)
    private var iconStyleReturn = savedState.settingsPage("iconStyleReturn", SettingsPage.APPEARANCE)
    private var folderStyleReturn = savedState?.getBoolean("folderStyleReturn") ?: false
    private var drawerStyleReturn = savedState?.getBoolean("drawerStyleReturn") ?: false
    var homeSearchStyleReturn = savedState?.getBoolean("homeSearchStyleReturn") ?: false
        private set
    private var homeSearchStyleTarget = savedState?.let { if (it.containsKey("homeSearchStyleTarget")) it.getInt("homeSearchStyleTarget") else null }
    private var searchBarReturn = savedState?.getBoolean("searchBarReturn") ?: false
    private var popupStyleReturn = savedState?.getBoolean("popupStyleReturn") ?: false
    private var feedStyleReturn = savedState?.getBoolean("feedStyleReturn") ?: (initialPage == SettingsPage.STYLE_FEED)

    fun saveState(): Bundle = Bundle().apply {
        putString("page", page.name)
        putBoolean("feedOverflowOrigin", feedOverflowOrigin)
        putString("query", query)
        putString("styleRole", styleRole.name)
        searchTarget?.let { putInt("searchTarget", it) }
        putInt("entry", entry)
        putString("parentTab", parentTab.name)
        putString("iconStyleReturn", iconStyleReturn.name)
        putBoolean("folderStyleReturn", folderStyleReturn)
        putBoolean("drawerStyleReturn", drawerStyleReturn)
        putBoolean("homeSearchStyleReturn", homeSearchStyleReturn)
        homeSearchStyleTarget?.let { putInt("homeSearchStyleTarget", it) }
        putBoolean("searchBarReturn", searchBarReturn)
        putBoolean("popupStyleReturn", popupStyleReturn)
        putBoolean("feedStyleReturn", feedStyleReturn)
    }

    fun navigate(destination: SettingsPage, target: Int?) {
        if (destination == SettingsPage.STYLE_HOME_SEARCH) {
            homeSearchStyleReturn = page == SettingsPage.HOME_SCREEN
            homeSearchStyleTarget = searchTarget.takeIf { homeSearchStyleReturn }
        }
        query = ""
        styleRole = if (target == R.string.settings_style_accent && destination.styleSurface != null && destination.styleSurface != StyleSurface.POPUP && destination.styleSurface?.isSearchBar == false) StyleColorRole.ACCENT else StyleColorRole.SURFACE
        searchTarget = target
        if (destination == SettingsPage.ICON_STYLE) {
            iconStyleReturn = if (page == SettingsPage.STYLE && target == null) SettingsPage.STYLE else SettingsPage.APPEARANCE
        }
        if (destination == SettingsPage.STYLE_FOLDERS) folderStyleReturn = page == SettingsPage.FOLDERS
        if (destination == SettingsPage.SEARCH) searchBarReturn = page == SettingsPage.STYLE_DRAWER_SEARCH
        if (destination == SettingsPage.STYLE_DRAWER || destination == SettingsPage.STYLE_DRAWER_SEARCH) {
            drawerStyleReturn = page == SettingsPage.APP_DRAWER
        }
        if (destination == SettingsPage.STYLE_POPUP) popupStyleReturn = page == SettingsPage.POPUP_MENU
        if (destination == SettingsPage.STYLE_FEED) feedStyleReturn = page == SettingsPage.FEED || target == R.string.settings_style_colors
        if (destination == SettingsPage.STYLE_FEED_SEARCH) feedStyleReturn = page == SettingsPage.FEED || target == R.string.feed_settings_search_style
        val nextPage = if (destination == SettingsPage.APPEARANCE && page == SettingsPage.ICON_STYLE) {
            iconStyleReturn
        } else if (destination == SettingsPage.ROOT && page == SettingsPage.STYLE_FOLDERS && folderStyleReturn) {
            folderStyleReturn = false
            SettingsPage.FOLDERS
        } else if (destination == SettingsPage.ROOT && page == SettingsPage.STYLE_HOME_SEARCH && homeSearchStyleReturn) {
            homeSearchStyleReturn = false
            searchTarget = homeSearchStyleTarget
            homeSearchStyleTarget = null
            SettingsPage.HOME_SCREEN
        } else if (destination == SettingsPage.ROOT && page == SettingsPage.SEARCH && searchBarReturn) {
            searchBarReturn = false
            searchTarget = R.string.settings_drawer_search_placement
            SettingsPage.STYLE_DRAWER_SEARCH
        } else if (destination == SettingsPage.ROOT && drawerStyleReturn &&
            (page == SettingsPage.STYLE_DRAWER || page == SettingsPage.STYLE_DRAWER_SEARCH)) {
            drawerStyleReturn = false
            SettingsPage.APP_DRAWER
        } else if (destination == SettingsPage.ROOT && page == SettingsPage.STYLE_POPUP && popupStyleReturn) {
            popupStyleReturn = false
            SettingsPage.POPUP_MENU
        } else if (destination == SettingsPage.ROOT && (page == SettingsPage.STYLE_FEED || page == SettingsPage.STYLE_FEED_SEARCH) && feedStyleReturn) {
            feedStyleReturn = false
            SettingsPage.FEED
        } else if (destination == SettingsPage.ROOT && page == SettingsPage.FEED) {
            SettingsPage.ROOT
        } else if (destination == SettingsPage.ROOT && !page.isPeerTab) {
            parentTab
        } else destination
        if (nextPage.isPeerTab) parentTab = nextPage
        page = nextPage
    }

    fun open(intent: Intent) {
        parentTab = SettingsPage.ROOT
        iconStyleReturn = SettingsPage.APPEARANCE
        val destination = SettingsPage.fromIntent(intent)
        feedOverflowOrigin = destination == SettingsPage.FEED && intent.getBooleanExtra(EXTRA_FEED_OVERFLOW_ORIGIN, false)
        feedStyleReturn = false
        homeSearchStyleReturn = false
        homeSearchStyleTarget = null
        searchBarReturn = false
        drawerStyleReturn = false
        // A new intent starts a navigation stack; it is not Back from the previous editor.
        page = SettingsPage.ROOT
        navigate(destination, target = null)
        if (destination == SettingsPage.STYLE_FEED) feedStyleReturn = true
        if (destination == SettingsPage.ICON_STYLE) iconStyleReturn = SettingsPage.APPEARANCE
        entry++
    }
}
