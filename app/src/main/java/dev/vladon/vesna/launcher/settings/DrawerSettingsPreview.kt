package dev.vladon.vesna.launcher.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DRAWER_WORK_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.drawerProfileIntentFilter
import dev.vladon.vesna.launcher.ui.AppIconView
import dev.vladon.vesna.launcher.ui.DrawerEntry
import dev.vladon.vesna.launcher.ui.folderArtwork
import dev.vladon.vesna.launcher.ui.drawerGridCellWidth
import dev.vladon.vesna.launcher.ui.drawerGridColumnCount
import dev.vladon.vesna.launcher.ui.drawerEntries
import dev.vladon.vesna.launcher.ui.drawerGridAccessibleRowHeight
import dev.vladon.vesna.launcher.ui.identity
import dev.vladon.vesna.launcher.ui.setDrawerLabelColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val PreviewSearchHeight = 44.dp
private val PreviewTop = 20.dp

@Composable
internal fun DrawerSearchLogo(
    logo: DrawerBarLogo,
    text: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    height: Dp = 24.dp,
) {
    if (logo != DrawerBarLogo.DEFAULT) {
        Icon(painterResource(logo.icon), null, modifier.size(height), tint = tint)
        return
    }
    AndroidView(
        modifier = modifier.size(width = height * (4f / 3f), height = height),
        factory = { context ->
            ImageView(context).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setImageResource(logo.icon)
            }
        },
        update = { image ->
            val graphic = image.drawable.mutate() as LayerDrawable
            graphic.findDrawableByLayerId(R.id.home_search_dots).setTint(text.toArgb())
            graphic.findDrawableByLayerId(R.id.home_search_magnifier).setTint(tint.toArgb())
        },
    )
}

@Composable
private fun drawerSettingsSampleHeight(
    layoutMode: DrawerLayoutMode,
    iconPercent: Int,
    labelStyle: DrawerLabelStyle,
    rows: Int? = null,
): Dp {
    val density = LocalDensity.current
    val context = LocalContext.current
    val artworkSize = with(density) { context.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size).toDp() }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val labelHeight = with(density) { (if (layoutMode == DrawerLayoutMode.LIST) 16.sp else 12.sp).toDp() * labelStyle.fontScalePercent / 100f * (if (labelStyle.singleLine) 1f else 2f) * 1.25f }
    return if (layoutMode == DrawerLayoutMode.LIST) {
        maxOf(64.dp, labelHeight + 16.dp, artworkSize * (iconPercent / 100f) + 12.dp)
    } else if (rows == null) {
        maxOf(88.dp, artworkSize * (iconPercent / 100f) + labelHeight + 16.dp)
    } else {
        maxOf(with(density) { drawerGridAccessibleRowHeight(context, labelStyle, iconPercent / 100f).toDp() }, ((screenHeight - 160.dp).coerceAtLeast(0.dp) / rows).coerceAtMost(160.dp))
    }
}

@Composable
internal fun drawerSettingsPreviewHeight(
    layoutMode: DrawerLayoutMode,
    placement: DrawerTabBarPlacement,
    iconPercent: Int,
    labelStyle: DrawerLabelStyle = DrawerLabelStyle(),
    grid: DrawerGrid? = null,
): Dp {
    val density = LocalDensity.current
    val tabs = maxOf(40.dp, with(density) { 14.sp.toDp() } + 16.dp)
    val sample = drawerSettingsSampleHeight(layoutMode, iconPercent, labelStyle, grid?.rows(LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE))
    return PreviewTop + PreviewSearchHeight + 8.dp + (if (placement == DrawerTabBarPlacement.NONE) 0.dp else tabs + 8.dp) + sample + 8.dp
}

@Composable
internal fun DrawerSettingsPreview(
    apps: List<LauncherApp>,
    hiddenApps: Set<AppKey>,
    layoutMode: DrawerLayoutMode,
    placement: DrawerTabBarPlacement,
    iconPercent: Int,
    labelStyle: DrawerLabelStyle,
    background: DrawerBackgroundMode,
    style: SurfaceStyle,
    palette: LauncherPalette,
    themeMode: ThemeMode,
    foldersFirst: Boolean,
    modifier: Modifier = Modifier,
    grid: DrawerGrid? = null,
    workAppsInOwnTab: Boolean = true,
    searchBarPlacement: DrawerTabBarPlacement = DrawerTabBarPlacement.TOP,
) {
    val context = LocalContext.current
    val profileSource = LocalSettingsProfileSource.current
    val view = LocalView.current
    val profileLifecycle = remember(context, profileSource) { profileSource?.lifecycle ?: DrawerProfileLifecycle() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val graph = remember(context.applicationContext) { VesnaApplication.graph(context) }
    val groups by graph.drawerGroups.state.collectAsState()
    val packageRevision by graph.packageChangeMonitor.revision.collectAsState()
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var revision by remember { mutableIntStateOf(0) }
    var access by remember(profileSource) { mutableStateOf<DrawerProfileAccess?>(null) }
    var previewVisible by remember { mutableStateOf(false) }
    fun invalidate() {
        access = null
        revision++
    }
    DisposableEffect(context, lifecycle, view, profileLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; invalidate() }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; invalidate() }
                else -> Unit
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                profileLifecycle.onReceive(context ?: return, intent ?: return)
                invalidate()
            }
        }
        val filter = drawerProfileIntentFilter()
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused && resumed) invalidate()
        }
        lifecycle.addObserver(observer)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        onDispose {
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
            profileLifecycle.clear()
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
    LaunchedEffect(resumed, revision, packageRevision, profileSource) {
        access = null
        if (resumed) {
            val ticket = revision
            val current = withContext(Dispatchers.IO) { settingsProfileAccess(context, emptySet(), profileLifecycle, profileSource) }
            if (resumed && revision == ticket) access = current
        }
    }
    LegacyProfilePolling(context, profileLifecycle, access, previewVisible && view.isShown, resumed) { invalidate() }
    DrawerSettingsPreviewContent(
        apps, hiddenApps, access, groups, layoutMode, placement, iconPercent, labelStyle,
        background, style, palette, themeMode, modifier.onGloballyPositioned { previewVisible = !it.boundsInWindow().isEmpty }, grid, foldersFirst, workAppsInOwnTab, searchBarPlacement,
    )
}

@Composable
internal fun DrawerSettingsPreviewContent(
    apps: List<LauncherApp>,
    hiddenApps: Set<AppKey>,
    access: DrawerProfileAccess?,
    groups: DrawerGroups,
    layoutMode: DrawerLayoutMode,
    placement: DrawerTabBarPlacement,
    iconPercent: Int,
    labelStyle: DrawerLabelStyle,
    background: DrawerBackgroundMode,
    style: SurfaceStyle,
    palette: LauncherPalette,
    themeMode: ThemeMode,
    modifier: Modifier = Modifier,
    grid: DrawerGrid? = null,
    foldersFirst: Boolean = false,
    workAppsInOwnTab: Boolean = true,
    searchBarPlacement: DrawerTabBarPlacement = DrawerTabBarPlacement.TOP,
    searchStyle: SurfaceStyle? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val dark = AppearancePreferences(context).resolveTheme(themeMode).isDark(isSystemInDarkTheme())
    val scheme = key(MaterialTheme.colorScheme) { context.paletteColors(palette) }.scheme(dark)
    val namedBackground = if (dark) background.darkArgb else background.lightArgb
    val surface = style.surface?.let(::Color) ?: if (namedBackground != 0) Color(namedBackground) else scheme.surface
    val requestedAccent = style.accent ?: scheme.secondary.toArgb()
    val accent = Color(style.effectiveAccent(requestedAccent, surface.toArgb()))
    val tabFill = scheme.surfaceContainer
    val requestedText = style.text ?: scheme.onSurface.toArgb()
    val text = Color(style.readableText(requestedText, surface.toArgb()))
    val labelColors = remember(text) { ColorStateList.valueOf(text.toArgb()) }
    val selectedTabFill = groups.appsTabColor?.let(::Color) ?: accent
    val selectedText = Color(
        groups.appsTabColor?.let { readableStyleColor(android.graphics.Color.BLACK, it) }
            ?: style.readableText(style.text ?: android.graphics.Color.BLACK, accent.toArgb()),
    )
    val otherTabText = Color(style.readableText(style.text ?: scheme.onSurfaceVariant.toArgb(), tabFill.toArgb()))
    val personal = access?.personalSerial
    val workSerial = access?.workSerial
    val entries = remember(apps, hiddenApps, access, groups, placement, foldersFirst, workAppsInOwnTab) {
        if (personal == null || access == null) emptyList() else {
            val visible = apps.filter { it.key !in hiddenApps && it.key.shortcutId == null }
            drawerEntries(
                groups, DRAWER_APPS_TAB_ID, visible, visible, "", groups.cachedAutoMembers(),
                workSerial, workSerial != null && (workSerial !in access.availableSerials || workSerial in access.quietSerials),
                if (placement == DrawerTabBarPlacement.NONE) access.availableSerials.filter { it == personal || it in access.legacyOtherSerials }.toSet() else access.availableSerials, true, foldersFirst,
                separateWorkApps = workAppsInOwnTab && placement != DrawerTabBarPlacement.NONE,
                customTabsVisible = placement != DrawerTabBarPlacement.NONE,
                folderTitle = { drawerFolderTitle(context, it) },
            )
        }
    }
    val tabHeight = maxOf(40.dp, with(density) { 14.sp.toDp() } + 16.dp)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val sampleHeight = drawerSettingsSampleHeight(layoutMode, iconPercent, labelStyle, grid?.rows(landscape))
    val tabIds = remember(groups, placement, workSerial, workAppsInOwnTab) {
        if (placement == DrawerTabBarPlacement.NONE) emptyList() else {
            groups.orderedTabIds.filter { it != DRAWER_WORK_TAB_ID || (workAppsInOwnTab && workSerial != null) }
        }
    }
    BoxWithConstraints(modifier.background(surface).clipToBounds().clearAndSetSemantics {}) {
        val previewWidth = maxWidth
        val columns = grid?.columns(landscape) ?: drawerGridColumnCount(with(density) { maxWidth.roundToPx() }, context, labelStyle, iconPercent / 100f)
        val maxTabs = (maxWidth / 72.dp).toInt().coerceAtLeast(1)
        val appsIndex = tabIds.indexOf(DRAWER_APPS_TAB_ID)
        val start = (appsIndex - maxTabs + 1).coerceAtLeast(0)
        val visibleTabIds = tabIds.drop(start).take(maxTabs)
        Column(
            Modifier.fillMaxSize().padding(top = PreviewTop, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val showSearch = searchBarPlacement != DrawerTabBarPlacement.NONE
            val showWorkSwitch = placement == DrawerTabBarPlacement.NONE && workSerial != null
            val searchRow: @Composable () -> Unit = {
                val preferences = remember(context) { DrawerPreferences(context) }
                val styles = remember(context) { SurfaceStylePreferences(context) }
                var appearance by remember(preferences) { mutableStateOf(preferences.searchAppearance) }
                var options by remember(preferences) { mutableStateOf(preferences.barOptions) }
                var storedStyle by remember(styles) { mutableStateOf(styles.get(StyleSurface.DRAWER_SEARCH)) }
                DisposableEffect(preferences, styles) {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                        if (key == null || key == DrawerPreferences.SEARCH_APPEARANCE) appearance = preferences.searchAppearance
                        if (key == null || key == DrawerPreferences.BAR_OPTIONS) options = preferences.barOptions
                        if (key == null || key.startsWith("style_drawer_")) storedStyle = styles.get(StyleSurface.DRAWER_SEARCH)
                    }
                    preferences.registerListener(listener)
                    options = preferences.barOptions
                    appearance = preferences.searchAppearance
                    storedStyle = styles.get(StyleSurface.DRAWER_SEARCH)
                    onDispose { preferences.unregisterListener(listener) }
                }
                val baseSearchStyle = searchStyle ?: storedStyle
                val resolvedSearchStyle = baseSearchStyle.withSearchBarFallback(StyleSurface.DRAWER_SEARCH, style)
                val requestedFill = resolvedSearchStyle.surface ?: scheme.surfaceContainerHigh.toArgb()
                val searchFill = appearance.fill(requestedFill, surface.toArgb())
                val searchText = Color(resolvedSearchStyle.readableText(resolvedSearchStyle.text ?: requestedText, searchFill))
                val searchAccent = if (baseSearchStyle.text != null) searchText else Color(
                    readableStyleColor(resolvedSearchStyle.effectiveAccent(resolvedSearchStyle.accent ?: requestedAccent, searchFill), searchFill),
                )
                val shape = RoundedCornerShape(appearance.radiusDp.dp)
                val bar = if (!showSearch) Modifier else Modifier
                    .shadow(if (appearance.shadow) 4.dp else 0.dp, shape, clip = false)
                    .then(if (appearance.wireframe) Modifier.border(1.dp, searchAccent, shape) else Modifier.background(Color(searchFill), shape))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = if (previewWidth >= 360.dp && !showWorkSwitch) 36.dp else 16.dp).height(PreviewSearchHeight)
                        .then(bar).padding(start = 16.dp, end = if (showWorkSwitch) 16.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showSearch) {
                        val tint = if (options.monochrome) searchText else searchAccent
                        DrawerSearchLogo(options.logo, searchText, tint, Modifier.testTag("drawer:preview-logo:${options.logo.name}"))
                        Box(Modifier.weight(1f).padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
                            if (options.actions.isNotEmpty()) key(options.actions) {
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    for (action in options.actions) {
                                        Icon(
                                            painterResource(action.icon), contentDescription = null, tint = tint,
                                            modifier = Modifier.size(width = 48.dp, height = 24.dp).padding(horizontal = 12.dp).testTag("drawer:preview-action:${action.name}"),
                                        )
                                    }
                                }
                            }
                        }
                    } else if (showWorkSwitch) {
                        Spacer(Modifier.weight(1f))
                    }
                    if (showWorkSwitch) {
                        Text(
                            stringResource(R.string.drawer_tab_work), color = if (showSearch) searchText else text, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp),
                        )
                    }
                }
            }
            val tabRow: @Composable () -> Unit = {
                if (visibleTabIds.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(tabHeight),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (id in visibleTabIds) key(id) {
                            val selected = id == DRAWER_APPS_TAB_ID
                            val label = when (id) {
                                DRAWER_APPS_TAB_ID -> groups.appsTabTitle ?: stringResource(R.string.drawer_tab_apps)
                                DRAWER_WORK_TAB_ID -> stringResource(R.string.drawer_tab_work)
                                else -> groups.tabs.firstOrNull { it.id == id }?.title.orEmpty()
                            }
                            val description = if (label.isBlank()) stringResource(R.string.drawer_tab_unnamed) else label
                            val color = if (selected) selectedText else otherTabText
                            AndroidView(
                                factory = { ctx ->
                                    TextView(ctx).apply {
                                        this.id = when (id) {
                                            DRAWER_APPS_TAB_ID -> R.id.drawer_tab_apps
                                            DRAWER_WORK_TAB_ID -> R.id.drawer_tab_work
                                            else -> View.NO_ID
                                        }
                                        gravity = android.view.Gravity.CENTER
                                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                                        maxLines = 1
                                        ellipsize = android.text.TextUtils.TruncateAt.END
                                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                                    }
                                },
                                update = {
                                    it.text = label
                                    it.contentDescription = description
                                    it.isSelected = selected
                                    it.setTextColor(color.toArgb())
                                },
                                modifier = Modifier.weight(1f).height(tabHeight)
                                    .background(if (selected) selectedTabFill else tabFill, RoundedCornerShape(12.dp)),
                            )
                        }
                    }
                }
            }
            if (searchBarPlacement == DrawerTabBarPlacement.TOP || (!showSearch && showWorkSwitch)) searchRow()
            if (placement == DrawerTabBarPlacement.TOP) tabRow()
            Box(Modifier.fillMaxWidth().weight(1f).horizontalScroll(rememberScrollState()), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.width(maxOf(previewWidth, (if (layoutMode == DrawerLayoutMode.LIST) 48.dp else with(density) { drawerGridCellWidth(context, labelStyle, iconPercent / 100f).toDp() } * columns))).height(sampleHeight)) {
                val count = if (layoutMode == DrawerLayoutMode.LIST) 1 else columns
                for (index in 0 until count) {
                    val entry = entries.getOrNull(index)
                    if (entry == null) {
                        Spacer(Modifier.weight(1f))
                    } else key(layoutMode == DrawerLayoutMode.LIST, entry.identity) {
                        AndroidView(
                            factory = { ctx ->
                                AppIconView(ctx).apply {
                                    useSurfaceLabel()
                                    if (layoutMode == DrawerLayoutMode.LIST) useDrawerListRow() else keepDefaultTileHeight()
                                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                                    isClickable = false
                                    isFocusable = false
                                }
                            },
                            modifier = Modifier.weight(1f).height(sampleHeight),
                            update = { tile ->
                                tile.layoutDirection = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                                tile.artworkScale = iconPercent / 100f
                                tile.setDrawerLabelColors(labelColors)
                                tile.setDrawerLabelStyle(labelStyle)
                                if (tile.tag != entry) {
                                    when (entry) {
                                        is DrawerEntry.App -> tile.bindContent(entry.app.icon, entry.label, entry.label)
                                        is DrawerEntry.Folder -> tile.bindContent(
                                            entry.folderArtwork(tile.context), entry.label, entry.label,
                                        )
                                        else -> Unit
                                    }
                                    tile.tag = entry
                                }
                            },
                        )
                    }
                }
                }
            }
            if (searchBarPlacement == DrawerTabBarPlacement.BOTTOM) searchRow()
            if (placement == DrawerTabBarPlacement.BOTTOM) tabRow()
        }
    }
}
