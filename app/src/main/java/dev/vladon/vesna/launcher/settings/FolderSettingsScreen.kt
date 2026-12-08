package dev.vladon.vesna.launcher.settings

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.drawerProfileIntentFilter
import dev.vladon.vesna.launcher.ui.FolderPreviewDrawable
import dev.vladon.vesna.launcher.ui.paletteFolderSurface
import dev.vladon.vesna.launcher.ui.paletteFolderForeground
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import dev.vladon.vesna.launcher.ui.vesnaSliderSemantics
import dev.vladon.vesna.launcher.workspace.FolderPin
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun FolderSettingsScreen(onBack: () -> Unit, onColors: () -> Unit, searchTarget: Int? = null) {
    val context = LocalContext.current
    val preferences = remember(context) { SurfaceStylePreferences(context) }
    val stored = remember(context) { context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE) }
    var style by remember(context) { mutableStateOf(preferences.get(StyleSurface.SETTINGS)) }
    DisposableEffect(stored, preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("style_settings_")) style = preferences.get(StyleSurface.SETTINGS)
        }
        stored.registerOnSharedPreferenceChangeListener(listener)
        onDispose { stored.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val colors = MaterialTheme.colorScheme
    val pageColors = remember(colors, style) {
        if (style.text != null) colors else colors.copy(
            onSurface = gestureSettingsTextColor(colors, style, colors.surfaceContainerHighest),
        )
    }
    MaterialTheme(colorScheme = pageColors) {
        CompositionLocalProvider(LocalContentColor provides pageColors.onSurface) {
            FolderSettingsContent(onBack, onColors, searchTarget)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderSettingsContent(onBack: () -> Unit, onColors: () -> Unit, searchTarget: Int?) {
    val context = LocalContext.current
    val profileSource = LocalSettingsProfileSource.current
    val graph = remember(context) { VesnaApplication.graph(context) }
    val monitor = graph.packageChangeMonitor
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val profileLifecycle = remember(context, profileSource) { profileSource?.lifecycle ?: DrawerProfileLifecycle() }
    val preferences = remember(context) { FolderPreferences(context) }
    val workspacePreferences = remember(context) { WorkspacePreferences(context) }
    val drawerPreferences = remember(context) { DrawerPreferences(context) }
    val surfacePreferences = remember(context) { SurfaceStylePreferences(context) }
    val stored = remember(context) { context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE) }
    var desktopPercent by remember(workspacePreferences) { mutableIntStateOf(workspacePreferences.iconScalePercent) }
    var homeLabelsVisible by remember(workspacePreferences) { mutableStateOf(!workspacePreferences.hideHomeAppNames) }
    var hiddenApps by remember(drawerPreferences) { mutableStateOf(drawerPreferences.hiddenApps) }
    var folderSurface by remember(surfacePreferences) { mutableStateOf(surfacePreferences.get(StyleSurface.FOLDER)) }
    var appearance by remember { mutableStateOf(preferences.snapshot()) }
    var iconsPage by rememberSaveable { mutableStateOf(false) }
    var labelsExpanded by rememberSaveable { mutableStateOf(false) }
    var gridDialog by remember { mutableStateOf(false) }
    var moreShapes by remember { mutableStateOf(false) }
    var iconColorDialog by remember { mutableStateOf(false) }
    val scroll = key(iconsPage) { rememberScrollState() }
    var searchTargetHandled by remember(searchTarget) { mutableStateOf(false) }
    LaunchedEffect(searchTarget, iconsPage, scroll.maxValue) {
        if (!searchTargetHandled && !iconsPage && searchTarget == R.string.settings_folder_paging && scroll.maxValue in 1 until Int.MAX_VALUE) {
            scroll.scrollTo(scroll.maxValue)
            searchTargetHandled = true
        }
    }
    val state by graph.controller.state.collectAsState()
    val catalogue = profileSource?.apps ?: state.apps
    val packageRevision by monitor.revision.collectAsState()
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var screenAvailable by remember { mutableStateOf(true) }
    var accessEpoch by remember { mutableIntStateOf(0) }
    DisposableEffect(context, lifecycle, view, stored, profileLifecycle) {
        val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("folder_")) appearance = preferences.snapshot()
            if (key == null || key == "workspace_icon_scale_percent") desktopPercent = workspacePreferences.iconScalePercent
            if (key == null || key == "workspace_hide_app_names") homeLabelsVisible = !workspacePreferences.hideHomeAppNames
            if (key == null || key == "drawer_hidden_apps") hiddenApps = drawerPreferences.hiddenApps
            if (key == null || key.startsWith("style_folder_")) folderSurface = surfacePreferences.get(StyleSurface.FOLDER)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; screenAvailable = true; accessEpoch++ }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; accessEpoch++ }
                else -> Unit
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                profileLifecycle.onReceive(context ?: return, intent ?: return)
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> screenAvailable = false
                    Intent.ACTION_USER_PRESENT -> screenAvailable = true
                }
                accessEpoch++
            }
        }
        val filter = drawerProfileIntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused) accessEpoch++
        }
        stored.registerOnSharedPreferenceChangeListener(preferenceListener)
        lifecycle.addObserver(observer)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        onDispose {
            stored.unregisterOnSharedPreferenceChangeListener(preferenceListener)
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
            profileLifecycle.clear()
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
    var profileAccess by remember(resumed, screenAvailable, accessEpoch, packageRevision, profileSource) {
        mutableStateOf<Pair<DrawerProfileAccess, Boolean>?>(null)
    }
    LaunchedEffect(resumed, screenAvailable, accessEpoch, packageRevision, profileSource) {
        if (resumed && screenAvailable) {
            val ticket = accessEpoch
            val access = withContext(Dispatchers.IO) {
                val profiles = settingsProfileAccess(context, emptySet(), profileLifecycle, profileSource)
                val unlocked = try {
                    context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
                } catch (_: SecurityException) {
                    false
                } catch (_: IllegalStateException) {
                    false
                }
                profiles to unlocked
            }
            if (monitor.revision.value == packageRevision && accessEpoch == ticket && resumed && screenAvailable) profileAccess = access
        }
    }
    val samples = remember(catalogue, profileAccess, hiddenApps, resumed, screenAvailable) {
        profileAccess?.let { (profiles, unlocked) ->
            if (resumed && screenAvailable) {
                folderPreviewApps(catalogue, profiles.availableSerials, hiddenApps, profiles.personalSerial, unlocked, profiles.legacyOtherSerials)
            } else emptyList()
        }.orEmpty()
    }
    fun update(change: FolderPreferences.() -> Unit) {
        preferences.change()
        appearance = preferences.snapshot()
    }
    val back = { if (iconsPage) iconsPage = false else onBack() }
    val wallpaperActive = rememberFolderWallpaperPreview()
    val needsWallpaper = needsFolderWallpaperPreview(
        iconsPage,
        appearance.mode,
        appearance.cardBackground,
    )
    val screenTitle = stringResource(
        if (iconsPage) R.string.folder_icon_appearance else R.string.settings_directory_folders,
    )
    val unavailable = stringResource(R.string.folder_wallpaper_preview_unavailable)
    val chrome = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    val appBarColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 1f)
    val density = LocalDensity.current
    val topInset = WindowInsets.safeDrawing.getTop(density).toFloat()
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    var previewBounds by remember(iconsPage, needsWallpaper) { mutableStateOf<Rect?>(null) }
    LegacyProfilePolling(
        context, profileLifecycle, profileAccess?.first,
        resumed && screenAvailable && view.isShown && previewBounds?.isEmpty == false &&
            samples.any { it.key.userSerial in profileAccess?.first?.legacyOtherSerials.orEmpty() },
        resumed,
    ) { accessEpoch++ }
    BackHandler(onBack = back)
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { rootPosition = it.positionInRoot() }
            .drawBehind {
                val opening = wallpaperPreviewOpening(previewBounds, rootPosition, wallpaperActive && needsWallpaper)
                drawWallpaperPreviewMask(chrome, opening)
                drawRect(appBarColor, size = Size(size.width, topInset))
            },
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            screenTitle,
                            modifier = Modifier.semantics {
                                heading()
                                if (needsWallpaper && !wallpaperActive) contentDescription = "$screenTitle. $unavailable"
                            },
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        Box(Modifier.width(60.dp), contentAlignment = Alignment.Center) {
                            IconButton(onClick = back, modifier = Modifier.vesnaFocusRing()) {
                                Icon(painterResource(R.drawable.ic_settings_back), stringResource(if (iconsPage) R.string.folder_back else R.string.settings_back_to_root))
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = appBarColor),
                    expandedHeight = maxOf(64.dp, with(density) { MaterialTheme.typography.headlineSmall.lineHeight.toDp() + 16.dp }),
                )
            },
        ) { insets ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
                val previewHeight = minOf(if (iconsPage) 180.dp else 300.dp, maxHeight * .4f)
                Column(Modifier.widthIn(max = 560.dp).fillMaxSize().align(Alignment.TopCenter)) {
                    FolderSettingsPreview(
                        appearance,
                        samples,
                        desktopPercent,
                        iconsPage,
                        previewHeight,
                        wallpaperActive,
                        folderSurface,
                        appearance.showLabels && homeLabelsVisible,
                        Modifier.onGloballyPositioned { previewBounds = it.boundsInRoot() },
                    )
                    Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 8.dp)) {
                        if (!iconsPage) {
                            Text(stringResource(R.string.settings_section_layout), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            FolderSlider(R.string.folder_icon_size, if (appearance.matchDesktopSize) desktopPercent else appearance.iconPercent,
                                IconScale.FOLDER_MIN, IconScale.FOLDER_MAX, 1, appearance.matchDesktopSize.not(), false, linked = appearance.matchDesktopSize) { value -> update { iconPercent = value } }
                            FolderCheck(R.string.folder_match_desktop, appearance.matchDesktopSize) { value -> update { matchDesktopSize = value } }
                            FolderLabelSetting(appearance.showLabels, { value -> update { showLabels = value } }, labelsExpanded) { labelsExpanded = !labelsExpanded }
                            if (labelsExpanded) {
                                FolderSlider(R.string.settings_label_font_size, appearance.labelPercent, 70, 150, 5, appearance.showLabels, false) { value -> update { labelPercent = value } }
                                FolderSwitch(R.string.folder_label_shadow, appearance.labelShadow, appearance.showLabels) { value -> update { labelShadow = value } }
                            }
                            FolderLink(R.string.folder_colors, onClick = onColors)
                            FolderDropdown(R.string.folder_mode, if (appearance.mode == FolderMode.WINDOW) R.string.folder_mode_window else R.string.folder_mode_immersive,
                                listOf(R.string.folder_mode_window, R.string.folder_mode_immersive)) { option ->
                                update { mode = if (option == R.string.folder_mode_window) FolderMode.WINDOW else FolderMode.IMMERSIVE }
                            }
                            if (appearance.mode == FolderMode.WINDOW) {
                                FolderSwitch(R.string.folder_shadow, appearance.shadow) { value -> update { shadow = value } }
                            } else {
                                FolderSwitch(R.string.folder_card_background, appearance.cardBackground) { value -> update { cardBackground = value } }
                                FolderSwitch(R.string.folder_align_bottom, appearance.alignBottom) { value -> update { alignBottom = value } }
                            }
                            FolderSlider(R.string.folder_corner_radius, appearance.cornerRadius, 0, 48, 1,
                                appearance.mode == FolderMode.WINDOW || appearance.cardBackground, true) { value -> update { cornerRadius = value } }
                            FolderSwitch(R.string.folder_show_name, appearance.showName) { value -> update { showName = value } }
                            FolderGridSetting(appearance) { gridDialog = true }
                            FolderDropdown(R.string.folder_scroll_direction,
                                if (appearance.horizontalPaging) R.string.folder_scroll_horizontal else R.string.folder_scroll_vertical,
                                listOf(R.string.folder_scroll_horizontal, R.string.folder_scroll_vertical)) { option ->
                                update { horizontalPaging = option == R.string.folder_scroll_horizontal }
                            }
                            FolderLink(R.string.folder_icon_appearance, appearance = appearance, apps = samples) { iconsPage = true }
                        } else {
                            Box(Modifier.padding(horizontal = 8.dp)) { HomeSettingsSection(R.string.folder_icon_layout) }
                            val layouts = FolderIconLayout.entries
                            FolderChoiceGrid(layouts, appearance.iconLayout, samples, appearance, { it.label }) { layout -> update { iconLayout = layout } }
                            Box(Modifier.padding(horizontal = 8.dp)) { HomeSettingsSection(R.string.folder_background_shape) }
                            val shapes = FolderBackgroundShape.entries.take(6)
                            FolderChoiceGrid(shapes, appearance.backgroundShape, samples, appearance, { it.label },
                                more = { moreShapes = true }) { shape -> update { backgroundShape = shape } }
                            FolderCheck(R.string.folder_clip_to_background, appearance.clipToBackground) { value -> update { clipToBackground = value } }
                            FolderCheck(R.string.folder_outline, appearance.outline) { value -> update { outline = value } }
                            FolderCheck(R.string.folder_match_window_color, appearance.matchWindowColor) { value -> update { matchWindowColor = value } }
                            if (!appearance.matchWindowColor) {
                                FolderLink(R.string.folder_icon_background_color, String.format(Locale.ROOT, "#%08X", appearance.iconBackgroundColor)) {
                                    iconColorDialog = true
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
    if (iconColorDialog) {
        var draft by remember { mutableStateOf(String.format(Locale.ROOT, "#%08X", appearance.iconBackgroundColor)) }
        val valid = draft.matches(Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?"))
        AlertDialog(
            onDismissRequest = { iconColorDialog = false },
            title = { Text(stringResource(R.string.folder_icon_background_color)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(stringResource(R.string.folder_icon_color_hint)) },
                    singleLine = true,
                    isError = !valid,
                )
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    update { iconBackgroundColor = android.graphics.Color.parseColor(draft) }
                    iconColorDialog = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { iconColorDialog = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    if (gridDialog) {
        AlertDialog(
            onDismissRequest = { gridDialog = false },
            title = { Text(stringResource(R.string.folder_grid)) },
            text = {
                Column {
                    FolderStepper(R.string.folder_rows, appearance.rows, 1, 4) { value -> update { rows = value } }
                    FolderStepper(R.string.folder_columns, appearance.columns, 1, 6) { value -> update { columns = value } }
                }
            },
            confirmButton = { TextButton(onClick = { gridDialog = false }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
    if (moreShapes) {
        AlertDialog(
            onDismissRequest = { moreShapes = false },
            title = { Text(stringResource(R.string.folder_more_shapes)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FolderChoiceGrid(FolderBackgroundShape.entries.drop(6), appearance.backgroundShape, samples, appearance, { it.label }) { shape ->
                        update { backgroundShape = shape }
                        moreShapes = false
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moreShapes = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

internal fun folderPreviewApps(
    apps: List<LauncherApp>,
    availableSerials: Set<Long>,
    hiddenApps: Set<AppKey>,
    personalSerial: Long?,
    deviceUnlocked: Boolean,
    legacyOtherSerials: Set<Long> = emptySet(),
): List<LauncherApp> {
    // The public keyguard API cannot verify a secondary profile's separate challenge.
    if (!deviceUnlocked || personalSerial == null || personalSerial !in availableSerials) return emptyList()
    return apps.asSequence()
        .filter {
            (it.key.userSerial == personalSerial || it.key.userSerial in legacyOtherSerials) &&
                it.key.userSerial in availableSerials && it.key !in hiddenApps
        }
        .take(9)
        .toList()
}

@Composable
internal fun FolderSettingsPreview(
    appearance: FolderAppearance,
    apps: List<LauncherApp>,
    desktopPercent: Int,
    iconsPage: Boolean,
    height: Dp,
    wallpaperActive: Boolean,
    surface: SurfaceStyle,
    showLabels: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val background = Color(context.paletteFolderSurface(surface))
    val foreground = Color(context.paletteFolderForeground(surface, background.toArgb()))
    val solidFolder = !needsFolderWallpaperPreview(iconsPage, appearance.mode, appearance.cardBackground)
    val unavailable = !solidFolder && !wallpaperActive
    val previewBackground = if (solidFolder) background else if (wallpaperActive) Color.Transparent
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 1f)
    val window = appearance.mode == FolderMode.WINDOW
    val alignment = when {
        iconsPage -> Alignment.Center
        window -> Alignment.BottomEnd
        appearance.alignBottom -> Alignment.BottomCenter
        else -> Alignment.Center
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(height).clipToBounds().clearAndSetSemantics { }
            .background(previewBackground).padding(8.dp),
        contentAlignment = alignment,
    ) {
        if (iconsPage) {
            val iconSize = minOf(70.dp, maxWidth, (maxHeight - with(density) { 26.sp.toDp() }).coerceAtLeast(0.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FolderPreviewImage(apps, appearance, Modifier.size(iconSize))
                FolderWallpaperLabel()
            }
        } else {
            val titleHeight = if (!window && appearance.showName) with(density) { 26.sp.toDp() } else 0.dp
            val percent = if (appearance.matchDesktopSize) desktopPercent else appearance.iconPercent
            val scaledArtwork = with(density) { (context.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * (percent / 100f) + 0.5f).toInt().toDp() }
            val lineHeight = (16f * appearance.labelPercent / 100f).sp
            val labelSpace = if (showLabels) with(density) { lineHeight.toDp() } + 4.dp else 0.dp
            val cardWidth = if (window) minOf(24.dp + maxOf(86.dp, scaledArtwork + 4.dp) * 2, maxWidth) else minOf(300.dp, maxWidth)
            val cardHeight = minOf(if (window) maxOf(242.dp, (scaledArtwork + labelSpace) * 2 + 44.dp) else 190.dp, (maxHeight - titleHeight).coerceAtLeast(0.dp))
            val columns = if (window) 2 else appearance.columns
            val rows = if (window) 2 else appearance.rows
            val shadowOffset = with(density) { 1.dp.toPx() }
            Column(Modifier.width(cardWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!window && appearance.showName) {
                    if (appearance.cardBackground) FolderWallpaperLabel()
                    else Text(stringResource(R.string.folder_default_title), color = foreground)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().height(cardHeight),
                    color = if (!window && !appearance.cardBackground) Color.Transparent else background,
                    shape = RoundedCornerShape(appearance.cornerRadius.dp),
                    shadowElevation = if (appearance.shadow && window) 8.dp else 0.dp,
                ) {
                    Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            repeat(rows) { row ->
                                Row(Modifier.fillMaxWidth().weight(1f)) {
                                    repeat(columns) { column ->
                                        val app = apps.getOrNull(row * columns + column)
                                        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                            if (app != null) {
                                                val drawable = remember(app.icon) { app.icon?.constantState?.newDrawable(context.resources)?.mutate() ?: app.icon }
                                                val artwork = minOf(
                                                    scaledArtwork,
                                                    (maxWidth - 4.dp).coerceAtLeast(0.dp),
                                                    (maxHeight - labelSpace).coerceAtLeast(0.dp),
                                                )
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    AndroidView(
                                                        factory = { ImageView(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; isFocusable = false } },
                                                        modifier = Modifier.size(artwork),
                                                        update = { image -> if (image.drawable !== drawable) image.setImageDrawable(drawable) },
                                                    )
                                                    if (showLabels) {
                                                        Spacer(Modifier.height(4.dp))
                                                        Text(
                                                            app.label,
                                                            modifier = Modifier.fillMaxWidth(),
                                                            color = foreground,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontFamily = FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL)),
                                                                fontWeight = FontWeight.Normal,
                                                                letterSpacing = 0.sp,
                                                                fontSize = (13f * appearance.labelPercent / 100f).sp,
                                                                lineHeight = lineHeight,
                                                                shadow = if (appearance.labelShadow) Shadow(Color.Gray, Offset(0f, shadowOffset), shadowOffset) else null,
                                                            ),
                                                            textAlign = TextAlign.Center,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (window) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (appearance.showName) {
                                    Text(stringResource(R.string.folder_default_title), Modifier.weight(1f).padding(start = 8.dp), color = foreground,
                                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                if (appearance.horizontalPaging && apps.size > 4) {
                                    repeat((apps.size + 3) / 4) { page ->
                                        Canvas(Modifier.padding(horizontal = 2.dp).size(8.dp)) {
                                            drawCircle(foreground.copy(alpha = if (page == 0) 1f else .45f))
                                        }
                                    }
                                }
                                Icon(painterResource(R.drawable.ic_popup_more), null, Modifier.size(24.dp), tint = foreground)
                            }
                        }
                    }
                }
            }
        }
        if (unavailable) {
            Text(
                stringResource(R.string.folder_wallpaper_preview_unavailable),
                Modifier.align(Alignment.TopStart)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 1f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun FolderWallpaperLabel() {
    Text(
        stringResource(R.string.folder_default_title),
        Modifier.background(Color.Black.copy(alpha = .72f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
        color = Color.White,
    )
}

@Composable
private fun FolderPreviewImage(
    apps: List<LauncherApp>,
    appearance: FolderAppearance,
    modifier: Modifier,
    layout: FolderIconLayout? = null,
    shape: FolderBackgroundShape? = null,
    previewColor: Int? = null,
    muted: Boolean = false,
) {
    val pins = remember(apps) { apps.mapIndexed { index, app -> FolderPin(index.toLong(), app) } }
    val grayscale = if (muted) remember { ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) } else null
    AndroidView(factory = { ImageView(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; isFocusable = false } }, modifier = modifier, update = { view ->
        val drawable = FolderPreviewDrawable(view.resources, pins)
        drawable.applyPreferences(view.context, layout, shape, previewColor)
        view.setImageDrawable(drawable)
        view.colorFilter = grayscale
    })
}

@Composable
private fun <T : Any> FolderChoiceGrid(
    choices: List<T>,
    selected: T,
    apps: List<LauncherApp>,
    appearance: FolderAppearance,
    label: (T) -> Int,
    more: (() -> Unit)? = null,
    choose: (T) -> Unit,
) {
    val items: List<T?> = choices + if (more == null) emptyList() else listOf(null)
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        for (row in items.chunked(4)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                row.forEach { choice ->
                    val title = if (choice == null) stringResource(R.string.folder_more) else stringResource(label(choice))
                    val active = if (choice == null) selected !in choices else choice == selected
                    val action = if (choice == null) {
                        Modifier.clickable(role = Role.Button) { more?.invoke() }
                    } else {
                        Modifier.selectable(active, role = Role.RadioButton) { choose(choice) }
                    }
                    val shapeChoice = choice == null || choice is FolderBackgroundShape
                    val swatchColor = (if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = .55f)).toArgb()
                    Surface(
                        modifier = Modifier.weight(1f).padding(2.dp).vesnaFocusRing().then(action),
                        shape = RoundedCornerShape(12.dp),
                        border = if (active && choice is FolderIconLayout) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                        color = Color.Transparent,
                    ) {
                        Column(Modifier.heightIn(min = 90.dp).padding(4.dp).semantics { contentDescription = title }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Box(contentAlignment = Alignment.Center) {
                                FolderPreviewImage(
                                    if (shapeChoice) emptyList() else apps, appearance, Modifier.size(42.dp),
                                    choice as? FolderIconLayout,
                                    if (choice == null) FolderBackgroundShape.HEXAGON_FLAT else choice as? FolderBackgroundShape,
                                    previewColor = if (shapeChoice) swatchColor else null,
                                    muted = !shapeChoice && !active,
                                )
                                if (choice == null) Text("⋮", color = Color.White)
                            }
                            Text(title, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FolderLabelSetting(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    expanded: Boolean,
    onExpand: () -> Unit,
) {
    val label = stringResource(R.string.settings_section_label)
    val optionsLabel = stringResource(R.string.settings_label_options)
    val state = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    Row(Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = homePreferenceStyle())
        IconButton(onClick = onExpand, modifier = Modifier.vesnaFocusRing().semantics {
            contentDescription = optionsLabel
            stateDescription = state
        }) {
            FolderDropdownIndicator(Modifier.rotate(if (expanded) 180f else 0f))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.vesnaFocusRing().semantics { contentDescription = label },
            colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primaryContainer, checkedTrackColor = MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun FolderCheck(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    val title = stringResource(label)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = homePreferenceStyle())
        Checkbox(checked, onCheckedChange = onChange, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = title })
    }
}

@Composable
private fun FolderSwitch(@StringRes label: Int, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val title = stringResource(label)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = homePreferenceStyle())
        Switch(checked, onCheckedChange = onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primaryContainer, checkedTrackColor = MaterialTheme.colorScheme.primary), modifier = Modifier.vesnaFocusRing().semantics { contentDescription = title })
    }
}

@Composable
private fun FolderGridSetting(appearance: FolderAppearance, onClick: () -> Unit) {
    val enabled = appearance.mode == FolderMode.IMMERSIVE
    val colors = MaterialTheme.colorScheme
    val ink = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .38f)
    ListItem(
        headlineContent = { Text(stringResource(R.string.folder_grid), color = ink, style = homePreferenceStyle()) },
        supportingContent = if (enabled) {
            { Text(stringResource(R.string.folder_grid_value, appearance.rows, appearance.columns)) }
        } else null,
        trailingContent = {
            if (!enabled) {
                Text(stringResource(R.string.folder_grid_auto), color = ink)
            } else {
                Canvas(Modifier.size(width = 48.dp, height = 56.dp)) {
                    val strideX = size.width / appearance.columns
                    val strideY = size.height / appearance.rows
                    val side = minOf(strideX, strideY) * .82f
                    for (row in 0 until appearance.rows) for (column in 0 until appearance.columns) {
                        drawRoundRect(
                            colors.primary,
                            Offset(column * strideX + (strideX - side) / 2, row * strideY + (strideY - side) / 2),
                            Size(side, side),
                            CornerRadius(side / 4),
                        )
                    }
                }
            }
        },
        modifier = Modifier.heightIn(min = 72.dp).vesnaFocusRing().clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun FolderLink(@StringRes label: Int, summary: String? = null, enabled: Boolean = true, appearance: FolderAppearance? = null, apps: List<LauncherApp> = emptyList(), onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (label == R.string.folder_colors) 80.dp else 64.dp).vesnaFocusRing().clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(stringResource(label), style = homePreferenceStyle())
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            label == R.string.folder_colors -> FolderColorsGraphic()
            appearance != null -> FolderPreviewImage(apps, appearance, Modifier.size(40.dp))
            else -> Icon(painterResource(R.drawable.ic_settings_forward), null)
        }
    }
}

@Composable
private fun FolderDropdown(@StringRes label: Int, @StringRes current: Int, options: List<Int>, onChoice: (Int) -> Unit) {
    val title = stringResource(label)
    val selected = stringResource(current)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.4f) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(title, Modifier.clearAndSetSemantics { }, style = homePreferenceStyle())
                FolderDropdownButton(title, selected, options, onChoice)
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).clearAndSetSemantics { }, style = homePreferenceStyle())
                FolderDropdownButton(title, selected, options, onChoice)
            }
        }
    }
}

@Composable
private fun FolderDropdownButton(title: String, selected: String, options: List<Int>, onChoice: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(radius = 16.dp).clearAndSetSemantics {
                contentDescription = title
                stateDescription = selected
                role = Role.Button
                onClick { expanded = true; true }
            },
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(selected, style = homePreferenceStyle(), color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            FolderDropdownIndicator()
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option)) },
                    onClick = { expanded = false; onChoice(option) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun FolderDropdownIndicator(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.size(16.dp)) {
        val triangle = Path().apply {
            moveTo(size.width * .2f, size.height * .35f)
            lineTo(size.width * .8f, size.height * .35f)
            lineTo(size.width * .5f, size.height * .65f)
            close()
        }
        drawPath(triangle, color)
    }
}

@Composable
private fun FolderColorsGraphic() {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        FolderDropdownIndicator()
        Spacer(Modifier.width(16.dp))
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(colors.onSurface, radius = size.minDimension * .42f,
                    center = Offset(size.width * .43f, size.height * .43f), style = Stroke(width = 1.dp.toPx()))
                drawRoundRect(colors.primary, topLeft = Offset(size.width * .63f, size.height * .63f),
                    size = Size(size.width * .34f, size.height * .34f), cornerRadius = CornerRadius(3.dp.toPx()))
            }
            Text("Tt", Modifier.padding(end = 4.dp, bottom = 4.dp), color = colors.onSurface,
                fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderSlider(@StringRes label: Int, value: Int, min: Int, max: Int, step: Int, enabled: Boolean, radius: Boolean, linked: Boolean = false, onChange: (Int) -> Unit) {
    val title = stringResource(label)
    val state = stringResource(if (radius) R.string.folder_radius_value else R.string.settings_icon_size_value, value)
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false).semantics { heading() }, color = colors.onSurface, style = homePreferenceStyle())
                if (radius) {
                    Canvas(Modifier.padding(start = 8.dp).size(24.dp)) {
                        val left = size.width * .15f
                        val top = size.height * .15f
                        val bend = size.minDimension * .7f * value / 48f
                        val corner = Path().apply {
                            moveTo(left, size.height * .9f)
                            lineTo(left, top + bend)
                            quadraticTo(left, top, left + bend, top)
                            lineTo(size.width * .9f, top)
                        }
                        drawPath(corner, colors.primary, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
            }
            Text(state, Modifier.padding(start = 8.dp), color = colors.onSurface, style = homePreferenceStyle())
        }
        Spacer(Modifier.height(8.dp))
        @Composable
        fun SizeSlider(modifier: Modifier) {
            Slider(value.coerceIn(min, max).toFloat(), onValueChange = { onChange((min + ((it - min) / step).roundToInt() * step).coerceIn(min, max)) },
                valueRange = min.toFloat()..max.toFloat(), steps = (max - min) / step - 1, enabled = enabled,
                thumb = { Box(Modifier.size(20.dp).background(if (enabled || linked) colors.primary else colors.outline, CircleShape)) },
                track = { slider ->
                    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                        val amount = (slider.value - min) / (max - min)
                        val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                        val end = size.width - start
                        val centerY = size.height / 2
                        drawLine(if (linked) lerp(colors.primary, colors.surface, .85f) else colors.outlineVariant, Offset(start, centerY), Offset(end, centerY), size.height, StrokeCap.Round)
                        if (amount > 0f) drawLine(if (enabled) colors.primary else if (linked) lerp(colors.primary, colors.surface, .5f) else colors.outline, Offset(start, centerY), Offset(start + (end - start) * amount, centerY), size.height, StrokeCap.Round)
                    }
                },
                modifier = modifier.heightIn(min = 48.dp).vesnaFocusRing().vesnaSliderSemantics(enabled = enabled) {
                    contentDescription = title
                    stateDescription = state
                    val range = min.toFloat()..(if (linked) maxOf(max, value) else max).toFloat()
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        if (linked) value.toFloat() else value.toFloat().coerceIn(range.start, range.endInclusive),
                        range,
                        if (linked && value > max) 0 else (max - min) / step - 1,
                    )
                    if (!enabled) {
                        disabled()
                    } else {
                        setProgress { target ->
                            if (target.isNaN()) {
                                false
                            } else {
                                val next = (min + ((target.coerceIn(range.start, range.endInclusive) - min) / step).roundToInt() * step).coerceIn(min, max)
                                if (next == value) {
                                    false
                                } else {
                                    onChange(next)
                                    true
                                }
                            }
                        }
                    }
                })
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 144.dp) {
                Column(Modifier.fillMaxWidth()) {
                    SizeSlider(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        FolderStepButton(title, increase = false, enabled = enabled && value > min, linked = linked) { onChange((value - step).coerceAtLeast(min)) }
                        FolderStepButton(title, increase = true, enabled = enabled && value < max, linked = linked) { onChange((value + step).coerceAtMost(max)) }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FolderStepButton(title, increase = false, enabled = enabled && value > min, linked = linked) { onChange((value - step).coerceAtLeast(min)) }
                    SizeSlider(Modifier.weight(1f))
                    FolderStepButton(title, increase = true, enabled = enabled && value < max, linked = linked) { onChange((value + step).coerceAtMost(max)) }
                }
            }
        }
    }
}

@Composable
private fun FolderStepButton(title: String, increase: Boolean, enabled: Boolean, linked: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val circle = if (enabled) colors.primary else if (linked) lerp(colors.primary, colors.surface, .5f) else colors.outlineVariant
    val ink = if (enabled || linked) colors.onPrimary else colors.onSurfaceVariant
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.vesnaFocusRing().semantics {
        contentDescription = "$title ${if (increase) "+" else "−"}"
    }) {
        Canvas(Modifier.size(20.dp)) {
            drawCircle(circle)
            val half = 5.dp.toPx()
            val stroke = 2.dp.toPx()
            drawLine(ink, Offset(center.x - half, center.y), Offset(center.x + half, center.y), stroke, StrokeCap.Round)
            if (increase) drawLine(ink, Offset(center.x, center.y - half), Offset(center.x, center.y + half), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun FolderStepper(@StringRes label: Int, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    val title = stringResource(label)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = homePreferenceStyle())
        IconButton(onClick = { onChange(value - 1) }, enabled = value > min, modifier = Modifier.semantics { contentDescription = "$title −" }) { Text("−") }
        Text(value.toString())
        IconButton(onClick = { onChange(value + 1) }, enabled = value < max, modifier = Modifier.semantics { contentDescription = "$title +" }) { Text("+") }
    }
}

@get:StringRes
private val FolderIconLayout.label: Int get() = when (this) {
    FolderIconLayout.GRID_2 -> R.string.folder_icon_grid_2
    FolderIconLayout.GRID_3 -> R.string.folder_icon_grid_3
    FolderIconLayout.RADIAL_5 -> R.string.folder_icon_radial_5
    FolderIconLayout.RADIAL_9 -> R.string.folder_icon_radial_9
    FolderIconLayout.STACK -> R.string.folder_icon_stack
    FolderIconLayout.FAN -> R.string.folder_icon_fan
    FolderIconLayout.LINE -> R.string.folder_icon_line
}

@get:StringRes
private val FolderBackgroundShape.label: Int get() = when (this) {
    FolderBackgroundShape.ADAPTIVE -> R.string.folder_shape_adaptive
    FolderBackgroundShape.ROUND -> R.string.folder_shape_round
    FolderBackgroundShape.SQUIRCLE -> R.string.folder_shape_squircle
    FolderBackgroundShape.ROUNDED_SQUARE -> R.string.folder_shape_rounded_square
    FolderBackgroundShape.FLOWER -> R.string.folder_shape_flower
    FolderBackgroundShape.PLATFORM -> R.string.folder_shape_platform
    FolderBackgroundShape.SQUARE -> R.string.folder_shape_square
    FolderBackgroundShape.TEARDROP -> R.string.folder_shape_teardrop
    FolderBackgroundShape.PEBBLE -> R.string.folder_shape_pebble
    FolderBackgroundShape.VESSEL -> R.string.folder_shape_vessel
    FolderBackgroundShape.PENTAGON -> R.string.folder_shape_pentagon
    FolderBackgroundShape.HEXAGON_FLAT -> R.string.folder_shape_hexagon_flat
    FolderBackgroundShape.HEXAGON_POINT -> R.string.folder_shape_hexagon_point
    FolderBackgroundShape.HEPTAGON -> R.string.folder_shape_heptagon
    FolderBackgroundShape.OCTAGON -> R.string.folder_shape_octagon
    FolderBackgroundShape.CROP -> R.string.folder_shape_crop
}
