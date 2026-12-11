package dev.vladon.vesna.launcher.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.view.View
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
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
    val search = 48.dp
    val tabs = maxOf(40.dp, with(density) { 14.sp.toDp() } + 16.dp)
    val sample = drawerSettingsSampleHeight(layoutMode, iconPercent, labelStyle, grid?.rows(LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE))
    return 12.dp + search + 8.dp + (if (placement == DrawerTabBarPlacement.NONE) 0.dp else tabs + 8.dp) + sample + 8.dp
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
) {
    val context = LocalContext.current
    val stylePreferences = remember(context) { SurfaceStylePreferences(context) }
    var searchStyle by remember(stylePreferences) { mutableStateOf(stylePreferences.get(StyleSurface.DRAWER_SEARCH)) }
    DisposableEffect(context, stylePreferences) {
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("style_drawer_")) {
                searchStyle = stylePreferences.get(StyleSurface.DRAWER_SEARCH)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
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
        background, style, palette, themeMode, modifier.onGloballyPositioned { previewVisible = !it.boundsInWindow().isEmpty }, grid, foldersFirst, workAppsInOwnTab,
        searchStyle = searchStyle,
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
    searchStyle: SurfaceStyle = SurfaceStyle(),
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
    val resolvedSearchStyle = searchStyle.withSearchBarFallback(StyleSurface.DRAWER_SEARCH, style)
    val searchFill = resolvedSearchStyle.surface?.let(::Color) ?: scheme.surfaceContainerHigh
    val tabFill = scheme.surfaceContainer
    val requestedText = style.text ?: scheme.onSurface.toArgb()
    val text = Color(style.readableText(requestedText, surface.toArgb()))
    val labelColors = remember(text) { ColorStateList.valueOf(text.toArgb()) }
    val searchText = Color(resolvedSearchStyle.readableText(resolvedSearchStyle.text ?: scheme.onSurface.toArgb(), searchFill.toArgb()))
    val searchAccent = if (searchStyle.text != null) searchText else Color(
        readableStyleColor(resolvedSearchStyle.effectiveAccent(resolvedSearchStyle.accent ?: requestedAccent, searchFill.toArgb()), searchFill.toArgb())
    )
    val selectedText = Color(style.readableText(style.text ?: android.graphics.Color.BLACK, accent.toArgb()))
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
    val searchHeight = 48.dp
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
        Column(Modifier.fillMaxSize().padding(top = 12.dp, bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(searchHeight)
                    .background(searchFill, CircleShape).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Canvas(Modifier.size(32.dp)) {
                    val unit = size.minDimension / 32f
                    for (row in 0..1) for (column in 0..(if (row == 0) 1 else 2)) {
                        drawCircle(searchText, 2.5f * unit, Offset((5f + column * 8f) * unit, (11f + row * 8f) * unit))
                    }
                    drawCircle(searchAccent, 4.5f * unit, Offset(23f * unit, 10f * unit), style = Stroke(2.5f * unit))
                    drawLine(searchAccent, Offset(26f * unit, 13f * unit), Offset(30f * unit, 17f * unit), 2.5f * unit, StrokeCap.Round)
                }
                if (placement == DrawerTabBarPlacement.NONE && workSerial != null) {
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.drawer_tab_work), color = searchText, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            val tabRow: @Composable () -> Unit = {
                if (visibleTabIds.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(tabHeight),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (id in visibleTabIds) key(id) {
                            val selected = id == DRAWER_APPS_TAB_ID
                            val label = when (id) {
                                DRAWER_APPS_TAB_ID -> stringResource(R.string.drawer_tab_apps)
                                DRAWER_WORK_TAB_ID -> stringResource(R.string.drawer_tab_work)
                                else -> groups.tabs.firstOrNull { it.id == id }?.title.orEmpty()
                            }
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
                                    it.isSelected = selected
                                    it.setTextColor(color.toArgb())
                                },
                                modifier = Modifier.weight(1f).height(tabHeight)
                                    .background(if (selected) accent else tabFill, RoundedCornerShape(12.dp)),
                            )
                        }
                    }
                }
            }
            if (placement == DrawerTabBarPlacement.TOP) {
                tabRow()
                Spacer(Modifier.height(8.dp))
            }
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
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
            if (placement == DrawerTabBarPlacement.BOTTOM) {
                Spacer(Modifier.height(8.dp))
                tabRow()
            }
        }
    }
}
