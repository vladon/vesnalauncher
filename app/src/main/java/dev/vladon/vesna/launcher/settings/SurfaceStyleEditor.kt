package dev.vladon.vesna.launcher.settings

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserManager
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.IconPopupPalette
import dev.vladon.vesna.launcher.ui.popupArtworkAvailable
import dev.vladon.vesna.launcher.ui.snapshotPopupArtwork
import dev.vladon.vesna.launcher.ui.configureLandscapeHomeSearchBar
import dev.vladon.vesna.launcher.ui.applyHomeSearchSurfaceInset
import dev.vladon.vesna.launcher.ui.shapedIconDrawable
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import dev.vladon.vesna.launcher.ui.vesnaSliderSemantics
import dev.vladon.vesna.launcher.ui.applyHomeSearchBarStyle
import dev.vladon.vesna.launcher.ui.bindHomeBarActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

internal fun settingsBaseColors(
    dark: Boolean,
    palette: LauncherPalette,
    resolved: ResolvedPalette? = null,
    context: Context? = null,
    sdkInt: Int = Build.VERSION.SDK_INT,
): ColorScheme {
    val base = resolved?.scheme(dark) ?: if (dark) palette.darkScheme else palette.lightScheme
    if (palette != LauncherPalette.SYSTEM || context == null || sdkInt < Build.VERSION_CODES.S) return base
    fun frameworkColor(id: Int) = context.resources.getColor(id, context.theme)
    val page = frameworkColor(if (dark) android.R.color.system_accent2_900 else android.R.color.system_neutral1_10)
    val ink = readableStyleColor(frameworkColor(if (dark) android.R.color.system_neutral1_10 else android.R.color.system_accent1_800), page)
    val accent = readableStyleColor(frameworkColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600), page)
    val detail = readableStyleColor(
        readableStyleColor(ColorUtils.blendARGB(ink, page, 0.25f), base.surfaceContainerHigh.toArgb()),
        page,
    )
    return base.copy(
        surface = Color(page), background = Color(page),
        onSurface = Color(ink), onBackground = Color(ink), onSurfaceVariant = Color(detail),
        primary = Color(accent), surfaceTint = Color(accent),
        onPrimary = Color(readableStyleColor(base.onPrimary.toArgb(), accent)),
    )
}

internal fun ColorScheme.withSettingsStyle(style: SurfaceStyle): ColorScheme {
    val minimum = style.minimumTextContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST)
    if (style.surface == null && style.text == null && style.accent == null && minimum == MIN_STYLE_TEXT_CONTRAST &&
        style.minimumAccentContrast == MIN_STYLE_ACCENT_CONTRAST &&
        style.minimumTextToneDifference == MIN_STYLE_TEXT_TONE_DIFFERENCE &&
        accentToneDifference(primary.toArgb(), surface.toArgb()) >= MIN_STYLE_ACCENT_CONTRAST &&
        accentToneDifference(secondary.toArgb(), surface.toArgb()) >= MIN_STYLE_ACCENT_CONTRAST) return this
    val page = style.surface?.let(::Color) ?: surface
    val requestedText = style.text?.let(::Color)
    val pageInk = Color(style.readableText((requestedText ?: onSurface).toArgb(), page.toArgb()))
    val accent = style.accent?.let { Color(style.effectiveAccent(it, page.toArgb())) }
    val layerTarget = accent ?: Color(style.effectiveAccent(primary.toArgb(), page.toArgb()))
    val action = layerTarget.readableOn(page)
    val focus = (accent ?: Color(style.effectiveAccent(secondary.toArgb(), page.toArgb()))).readableOn(page)
    val customLayers = style.surface != null || accent != null
    val tintLimit = if (!customLayers) 0f else {
        val pageArgb = page.toArgb()
        val targetArgb = layerTarget.toArgb()
        val inkArgb = pageInk.toArgb()
        val actionArgb = action.toArgb()
        val focusArgb = focus.toArgb()
        fun fits(amount: Float): Boolean {
            val fill = ColorUtils.blendARGB(pageArgb, targetArgb, amount) or 0xFF000000.toInt()
            return ColorUtils.calculateContrast(inkArgb, fill) >= minimum / 10.0 &&
                ColorUtils.calculateContrast(actionArgb, fill) >= 4.5 &&
                ColorUtils.calculateContrast(focusArgb, fill) >= 4.5
        }
        when {
            fits(0.24f) -> 0.24f
            !fits(0f) -> 0f
            else -> {
                var low = 0f
                var high = 0.24f
                repeat(8) {
                    val mid = (low + high) / 2f
                    if (fits(mid)) low = mid else high = mid
                }
                low
            }
        }
    }
    fun layer(normal: Color, amount: Float) = if (!customLayers) normal else
        Color(ColorUtils.blendARGB(page.toArgb(), layerTarget.toArgb(), minOf(amount, tintLimit)) or 0xFF000000.toInt())
    val low = layer(surfaceContainerLow, 0.025f)
    val middle = layer(surfaceContainer, 0.05f)
    val high = layer(surfaceContainerHigh, 0.138f)
    val highest = layer(surfaceContainerHighest, 0.18f)
    val variant = layer(surfaceVariant, 0.138f)
    fun text(normal: Color, fill: Color) = Color(style.readableText((requestedText ?: normal).toArgb(), fill.toArgb()))
    val contentInk = if (!customLayers) Color(style.readableText(pageInk.toArgb(), highest.toArgb())) else pageInk
    val detailInk = if (customLayers || requestedText != null) {
        val pageArgb = page.toArgb()
        val inkArgb = contentInk.toArgb()
        val fills = intArrayOf(pageArgb, high.toArgb(), highest.toArgb(), variant.toArgb())
        val tone = style.minimumTextToneDifference.coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)
        val lab = DoubleArray(3)
        val fillTones = DoubleArray(fills.size) { index -> ColorUtils.colorToLAB(fills[index], lab); lab[0] }
        fun detail(amount: Float) = ColorUtils.blendARGB(inkArgb, pageArgb, amount) or 0xFF000000.toInt()
        fun fits(amount: Float): Boolean {
            val candidate = detail(amount)
            ColorUtils.colorToLAB(candidate, lab)
            val candidateTone = lab[0]
            return fills.indices.all { index -> ColorUtils.calculateContrast(candidate, fills[index]) >= minimum / 10.0 &&
                kotlin.math.abs(candidateTone - fillTones[index]) >= tone }
        }
        val amount = when {
            fits(0.25f) -> 0.25f
            !fits(0f) -> 0f
            else -> {
                var low = 0f
                var high = 0.25f
                repeat(12) {
                    val mid = (low + high) / 2f
                    if (fits(mid)) low = mid else high = mid
                }
                low
            }
        }
        Color(detail(amount))
    } else text(onSurfaceVariant, surfaceVariant)
    val selectedContainer = if (customLayers) Color(ColorUtils.blendARGB(page.toArgb(), layerTarget.toArgb(), 0.35f)) else null
    return copy(
        surface = page,
        background = if (style.surface == null) background else page,
        surfaceBright = layer(surfaceBright, 0f),
        surfaceDim = layer(surfaceDim, 0.025f),
        surfaceContainerLowest = layer(surfaceContainerLowest, 0f),
        surfaceContainerLow = low,
        surfaceContainer = middle,
        surfaceContainerHigh = high,
        surfaceContainerHighest = highest,
        surfaceVariant = variant,
        onSurface = contentInk,
        onSurfaceVariant = detailInk,
        onBackground = text(onBackground, if (style.surface == null) background else page),
        outline = if (style.surface == null) outline else outline.readableOn(page),
        outlineVariant = layer(outlineVariant, 0.24f),
        surfaceTint = action,
        primary = action,
        onPrimary = text(onPrimary, action),
        primaryContainer = selectedContainer ?: primaryContainer,
        onPrimaryContainer = text(onPrimaryContainer, selectedContainer ?: primaryContainer),
        secondary = focus,
        onSecondary = Color(style.readableText(onSecondary.toArgb(), focus.toArgb())),
        secondaryContainer = selectedContainer ?: secondaryContainer,
        onSecondaryContainer = text(onSecondaryContainer, selectedContainer ?: secondaryContainer),
        onTertiaryContainer = text(onTertiaryContainer, tertiaryContainer),
        error = if (style.surface == null) error else error.readableOn(page),
    )
}

@Composable
internal fun StyleEditorRows(
    styles: Map<StyleSurface, SurfaceStyle>,
    palette: LauncherPalette,
    mode: ThemeMode,
    drawerBackground: DrawerBackgroundMode,
    onOpenEditor: (SettingsPage) -> Unit,
) {
    for (page in SettingsPage.styleEditors) {
        val surface = checkNotNull(page.styleSurface)
        val style = styles[surface] ?: SurfaceStyle()
        val previewStyle = when {
            surface == StyleSurface.POPUP -> style.copy(surface = style.popupSurface(null))
            surface.isSearchBar -> style.withSearchBarFallback(surface, surface.legacyParent?.let { styles[it] })
            else -> style
        }
        val preview = stylePreviewColors(surface, previewStyle, palette, mode, drawerBackground, homeSearchStyle = styles[StyleSurface.HOME_SEARCH])
        ListItem(
            headlineContent = { Text(stringResource(page.title), style = homePreferenceStyle()) },
            trailingContent = { StyleSample(preview, surface != StyleSurface.POPUP && !surface.isSearchBar) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
                .clickable(role = Role.Button) { onOpenEditor(page) },
        )
    }
}

internal fun popupPalettePreviewCandidates(apps: List<LauncherApp>, hiddenApps: Set<AppKey>, personalSerial: Long): Sequence<AppKey> = apps.asSequence().map { it.key }.filter { it.userSerial == personalSerial && it.shortcutId == null && it.legacyId == null && it !in hiddenApps }

@Composable
internal fun rememberPopupIconPalette(apps: List<LauncherApp>, hiddenApps: Set<AppKey>): IntArray? {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val graph = remember(context) { VesnaApplication.graph(context) }
    val monitor = graph.packageChangeMonitor
    val packageRevision by monitor.revision.collectAsState()
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var screenAvailable by remember { mutableStateOf(true) }
    var accessEpoch by remember { mutableIntStateOf(0) }
    DisposableEffect(context, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; screenAvailable = true; accessEpoch++ }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; accessEpoch++ }
                else -> Unit
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> screenAvailable = false
                    Intent.ACTION_USER_PRESENT -> screenAvailable = true
                }
                accessEpoch++
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction("android.intent.action.PROFILE_INACCESSIBLE")
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_USER_UNLOCKED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == DrawerPreferences.HIDDEN_APPS || key == AppearancePreferences.ICON_SHAPE ||
                key == "icon_pack" || key.startsWith("icon_corner_")) {
                accessEpoch++
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        lifecycle.addObserver(observer)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose {
            preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }
    val result = remember(apps, hiddenApps, resumed, screenAvailable, accessEpoch, packageRevision) {
        mutableStateOf<IntArray?>(null)
    }
    LaunchedEffect(result) {
        if (!resumed || !screenAvailable) return@LaunchedEffect
        val personalSerial = try {
            context.getSystemService(UserManager::class.java)?.getSerialNumberForUser(Process.myUserHandle())
        } catch (_: SecurityException) {
            null
        } ?: return@LaunchedEffect
        if (personalSerial < 0) return@LaunchedEffect
        val appearance = AppearancePreferences(context)
        val pack = appearance.iconPack
        val shape = appearance.iconShape
        val customShape = appearance.customIconShape
        for (key in popupPalettePreviewCandidates(apps, hiddenApps + DrawerPreferences(context).hiddenApps, personalSerial)) {
            if (!popupArtworkAvailable(context, key)) return@LaunchedEffect
            val app = withContext(Dispatchers.IO) { graph.discovery.resolveSavedActivities(setOf(key))[key] }
            if (monitor.revision.value != packageRevision || appearance.iconPack != pack) return@LaunchedEffect
            val icon = app?.icon ?: continue
            val drawable = if (icon.constantState != null) {
                shapedIconDrawable(icon, shape, customShape)
            } else {
                icon
            }
            val bitmap = snapshotPopupArtwork(drawable) ?: continue
            val colors = try {
                withContext(Dispatchers.Default) {
                    IconPopupPalette.seedFromBitmap(bitmap)?.let(IconPopupPalette::fromSeed)
                }
            } finally {
                bitmap.recycle()
            } ?: continue
            if (monitor.revision.value == packageRevision && appearance.iconPack == pack &&
                appearance.iconShape == shape && appearance.customIconShape == customShape &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && screenAvailable &&
                key !in DrawerPreferences(context).hiddenApps && popupArtworkAvailable(context, key)) {
                result.value = colors
            }
            return@LaunchedEffect
        }
    }
    return result.value
}

@Composable
internal fun SurfaceStyleEditor(
    surface: StyleSurface,
    title: Int,
    style: SurfaceStyle,
    legacyStyle: SurfaceStyle?,
    role: StyleColorRole,
    onRoleChange: (StyleColorRole) -> Unit,
    palette: LauncherPalette,
    themeMode: ThemeMode,
    drawerBackground: DrawerBackgroundMode,
    apps: List<LauncherApp>,
    onColorChange: (StyleColorRole, Int?) -> Unit,
    onMinimumTextToneDifferenceChange: (Int) -> Unit,
    onMinimumTextContrastChange: (Int) -> Unit = {},
    onMinimumTextContrastReset: () -> Unit = {},
    onMinimumAccentContrastChange: (Int) -> Unit = {},
    homeSearchStyle: SurfaceStyle? = null,
    hiddenApps: Set<AppKey> = emptySet(),
    onPopupIconPaletteChange: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    openHomeAppearance: Boolean = false,
    openDrawerAppearance: Boolean = false,
    onOpenSearchSettings: (() -> Unit)? = null,
) {
    val iconPalette = if (surface == StyleSurface.POPUP && (role == StyleColorRole.SURFACE || style.popupIconPaletteIndex != null)) rememberPopupIconPalette(apps, hiddenApps) else null
    val iconColor = style.popupIconPaletteIndex?.let { iconPalette?.getOrNull(it) }
    val colors = MaterialTheme.colorScheme
    val compactPreview = surface == StyleSurface.SETTINGS || surface == StyleSurface.HOME || surface == StyleSurface.FEED
    val previewStyle = when {
        surface == StyleSurface.POPUP -> style.copy(surface = style.popupSurface(iconColor))
        surface.isSearchBar -> style.withSearchBarFallback(surface, legacyStyle)
        else -> style
    }
    val drawer = if (surface == StyleSurface.DRAWER_SEARCH) rememberDrawerSearchEditor() else null
    val home = if (surface == StyleSurface.HOME_SEARCH) rememberHomeSearchEditor() else null
    val preview = stylePreviewColors(
        surface, previewStyle, palette, themeMode, drawerBackground, homeSearchStyle = homeSearchStyle,
        drawerAppearance = drawer?.appearance, drawerSurface = legacyStyle?.surface,
        homeAppearance = home?.appearance,
    )
    val previewLabel = stringResource(R.string.settings_style_preview, stringResource(title))
    if (surface == StyleSurface.FEED_SEARCH) {
        FeedSearchStyleEditor(
            preview = preview, previewLabel = previewLabel, style = style, role = role,
            onRoleChange = onRoleChange, palette = palette, themeMode = themeMode,
            onColorChange = onColorChange,
            onMinimumTextToneDifferenceChange = onMinimumTextToneDifferenceChange,
            onMinimumTextContrastChange = onMinimumTextContrastChange,
            onMinimumTextContrastReset = onMinimumTextContrastReset,
            onMinimumAccentContrastChange = onMinimumAccentContrastChange,
            modifier = modifier,
        )
        return
    }
    var expanded by rememberSaveable { mutableStateOf(!(home != null && openHomeAppearance) && !(drawer != null && openDrawerAppearance)) }
    val showTabs = home == null || expanded
    val selected = when (role) {
        StyleColorRole.SURFACE -> style.surface.takeIf { surface != StyleSurface.POPUP || style.popupIconPaletteIndex == null }
        StyleColorRole.TEXT -> style.text
        StyleColorRole.ACCENT -> style.accent
    }
    @Composable
    fun Picker() {
        key(role) {
            StyleColorPicker(
                role, selected, if (role == StyleColorRole.ACCENT) preview.accentBackground else preview.textBackground, palette,
                style.minimumTextContrast, onMinimumTextToneDifferenceChange,
                selectionKey = "surface_${surface.name}",
                minimumTextToneDifference = style.minimumTextToneDifference,
                onMinimumTextContrastChange = onMinimumTextContrastChange,
                onMinimumTextContrastReset = onMinimumTextContrastReset,
                unbackedWallpaper = preview.unbackedWallpaper,
                iconPaletteEnabled = surface == StyleSurface.POPUP && role == StyleColorRole.SURFACE,
                iconPalette = iconPalette,
                iconPaletteIndex = style.popupIconPaletteIndex.takeIf { surface == StyleSurface.POPUP && role == StyleColorRole.SURFACE },
                onIconPaletteSelect = onPopupIconPaletteChange,
                minimumAccentContrast = style.minimumAccentContrast,
                onMinimumAccentContrastChange = onMinimumAccentContrastChange,
                dark = if (surface == StyleSurface.FEED) preview.accentBackground.luminance() < 0.5f else AppearancePreferences(LocalContext.current).resolveTheme(themeMode).isDark(isSystemInDarkTheme()),
            ) { onColorChange(role, it) }
        }
    }
    if (drawer != null) {
        val scroll = rememberLazyListState(initialFirstVisibleItemIndex = if (openDrawerAppearance) 0 else 1)
        val accent = if (style.text != null) preview.text else preview.accent.readableOn(preview.surface)
        BoxWithConstraints(modifier.fillMaxSize().background(colors.surface)) {
            val pinned = maxHeight >= 136.dp
            CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                Column(Modifier.fillMaxSize()) {
                    if (pinned) DrawerSearchPreview(preview, previewLabel, drawer.appearance, drawer.options, accent)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = scroll) {
                        item {
                            if (!pinned) DrawerSearchPreview(preview, previewLabel, drawer.appearance, drawer.options, accent)
                            Box(Modifier.padding(start = 16.dp, end = 8.dp)) {
                                DrawerSearchPlacementRow(drawer.placement, drawer.preferences)
                            }
                        }
                        item {
                            DrawerSearchColorsRow(preview, expanded) { expanded = !expanded }
                            if (expanded) {
                                Column(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh)) {
                                    StyleEditorTabs(surface, role, onRoleChange)
                                    Picker()
                                }
                            }
                        }
                        item { DrawerSearchAppearanceControls(drawer) }
                        item {
                            Box(Modifier.padding(horizontal = 8.dp)) {
                                SearchBarActions(drawer.options.actions, DrawerBarAction.entries) {
                                    drawer.preferences.barOptions = drawer.options.copy(actions = it)
                                }
                            }
                        }
                        if (onOpenSearchSettings != null) {
                            item { DrawerSearchSettingsRow(onOpenSearchSettings) }
                        }
                    }
                }
            }
        }
        return
    }
    val shape = RoundedCornerShape(16.dp)
    val pickerScroll = key(role, showTabs) { rememberScrollState() }
    BoxWithConstraints(modifier) {
        var headerHeight by remember { mutableIntStateOf(0) }
        var measuredTabsHeight by remember { mutableIntStateOf(0) }
        var previewHeight by remember { mutableIntStateOf(0) }
        val tabsHeight = if (showTabs) measuredTabsHeight else 0
        val measured = headerHeight > 0 && (!showTabs || tabsHeight > 0)
        val viewportMinimum = with(LocalDensity.current) { 48.dp.toPx() }
        val availableHeight = with(LocalDensity.current) { maxHeight.toPx() }
        val previewOutside = !compactPreview && measured && previewHeight > 0 &&
            availableHeight - headerHeight - tabsHeight - previewHeight - with(LocalDensity.current) { 8.dp.toPx() } >= viewportMinimum
        val cardHeight = availableHeight - if (previewOutside) previewHeight + with(LocalDensity.current) { 8.dp.toPx() } else 0f
        val pinned = measured && cardHeight - headerHeight - tabsHeight >= viewportMinimum
        @Composable
        fun Preview() {
            val size = Modifier.onSizeChanged { previewHeight = it.height }
            if (home != null) {
                HomeSearchPreview(preview, previewLabel, previewStyle, home.appearance, home.options, home.actions, size)
            } else {
                StylePreview(surface, preview, previewLabel, apps, style, palette, size, popupIconColor = iconColor)
            }
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (previewOutside) Preview()
            Column(
                Modifier.weight(1f).fillMaxWidth().clip(shape).background(colors.surfaceContainerHigh)
                    .then(if (pinned) Modifier else Modifier.verticalScroll(pickerScroll)),
            ) {
                if (home != null) {
                    HomeSearchTabs(expanded, Modifier.wrapContentHeight(unbounded = true).onSizeChanged { headerHeight = it.height }) { expanded = it }
                } else {
                    val expansion = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
                    ListItem(
                        headlineContent = {
                            Text(stringResource(if (compactPreview) R.string.settings_style_color_picker else R.string.settings_style_colors),
                                Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        },
                        trailingContent = {
                            Icon(painterResource(R.drawable.ic_settings_forward), null,
                                Modifier.size(20.dp).rotate(if (expanded) -90f else 90f))
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.wrapContentHeight(unbounded = true).onSizeChanged { headerHeight = it.height }
                            .vesnaFocusRing().clickable(role = Role.Button) { expanded = !expanded }
                            .semantics { stateDescription = expansion },
                    )
                }
                if (showTabs && !pinned) StyleEditorTabs(surface, role, {
                    onRoleChange(it)
                    expanded = true
                }, Modifier.wrapContentHeight(unbounded = true).onSizeChanged { measuredTabsHeight = it.height })
                Column(if (pinned) Modifier.weight(1f).verticalScroll(pickerScroll) else Modifier) {
                    if (!compactPreview && !previewOutside) Preview()
                    if (expanded) {
                        Picker()
                    } else if (home != null) {
                        HomeSearchControls(home)
                    }
                }
                if (showTabs && pinned) StyleEditorTabs(surface, role, {
                    onRoleChange(it)
                    expanded = true
                }, Modifier.wrapContentHeight(unbounded = true).onSizeChanged { measuredTabsHeight = it.height })
            }
        }
    }
}

@Composable
private fun HomeSearchPreview(
    colors: PreviewColors,
    label: String,
    style: SurfaceStyle,
    appearance: HomeSearchAppearance,
    options: HomeSearchOptions,
    actions: List<HomeBarAction>,
    modifier: Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val previewContext = LocalContext.current
    Box(
        modifier.fillMaxWidth().background(colors.backdrop, RoundedCornerShape(16.dp))
            .clearAndSetSemantics { contentDescription = label }.padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        key(previewContext, landscape) {
            AndroidView(
                modifier = if (landscape) Modifier.width(48.dp).height(120.dp) else Modifier.fillMaxWidth().height(48.dp),
                factory = { context ->
                    (LayoutInflater.from(context).cloneInContext(context).inflate(R.layout.view_home_search_bar, null, false) as LinearLayout).apply {
                        tag = "home-search-style-preview"
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        findViewById<View>(R.id.home_search_action).apply { isClickable = false; isFocusable = false }
                        findViewById<View>(R.id.home_assistant).apply { setOnClickListener(null); isClickable = false; isFocusable = false }
                        if (landscape) {
                            orientation = LinearLayout.VERTICAL
                            configureLandscapeHomeSearchBar(this)
                            applyHomeSearchSurfaceInset(this, true)
                        }
                    }
                },
                update = { bar ->
                    bar.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    bindHomeBarActions(bar, actions, onExternalLaunch = null, onOpenDrawer = null)
                    applyHomeSearchBarStyle(bar, style, appearance, colors.surface.toArgb(), options)
                },
            )
        }
    }
}

private class HomeSearchEditor(context: Context) : SharedPreferences.OnSharedPreferenceChangeListener {
    val preferences = SurfaceStylePreferences(context)
    val workspace = WorkspacePreferences(context)
    val values = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    var appearance by mutableStateOf(preferences.homeSearchAppearance)
        private set
    var options by mutableStateOf(preferences.homeSearchOptions)
        private set
    var actions by mutableStateOf(workspace.homeSearchBarActions)
        private set
    var googleInterface by mutableStateOf(workspace.homeSearchGoogleInterface)
        private set

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        if (key == null || key == SurfaceStylePreferences.HOME_SEARCH_APPEARANCE) {
            appearance = preferences.homeSearchAppearance
        }
        if (key == null || key == SurfaceStylePreferences.HOME_SEARCH_OPTIONS) options = preferences.homeSearchOptions
        if (key == null || key == WorkspacePreferences.HOME_SEARCH_BAR_ACTIONS ||
            key == WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED
        ) actions = workspace.homeSearchBarActions
        if (key == null || key == WorkspacePreferences.HOME_SEARCH_GOOGLE_INTERFACE) {
            googleInterface = workspace.homeSearchGoogleInterface
        }
    }
}

@Composable
private fun rememberHomeSearchEditor(): HomeSearchEditor {
    val context = LocalContext.current
    val editor = remember(context) { HomeSearchEditor(context) }
    DisposableEffect(editor) {
        editor.values.registerOnSharedPreferenceChangeListener(editor)
        editor.onSharedPreferenceChanged(editor.values, null)
        onDispose { editor.values.unregisterOnSharedPreferenceChangeListener(editor) }
    }
    return editor
}

@Composable
private fun HomeSearchControls(editor: HomeSearchEditor) {
    val appearance = editor.appearance
    SearchBarSlider(
        appearance.transparency, 100, R.string.settings_drawer_search_transparency, R.string.feed_search_radius_value,
        R.string.settings_drawer_search_transparency_decrease, R.string.settings_drawer_search_transparency_increase,
    ) { editor.preferences.homeSearchAppearance = editor.appearance.copy(transparency = it) }
    SearchStyleSwitch(R.string.settings_drawer_search_wireframe, appearance.wireframe) {
        editor.preferences.homeSearchAppearance = editor.appearance.copy(wireframe = it)
    }
    SearchStyleSwitch(R.string.settings_label_shadow, appearance.shadow) {
        editor.preferences.homeSearchAppearance = editor.appearance.copy(shadow = it)
    }
    SearchBarSlider(
        appearance.radiusDp, 22, R.string.settings_popup_corner_radius, R.string.settings_popup_radius_value,
        R.string.feed_search_radius_decrease, R.string.feed_search_radius_increase,
    ) { editor.preferences.homeSearchAppearance = editor.appearance.copy(radiusDp = it) }
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface.readableOn(colors.surfaceContainerHigh)
    val inset = Modifier.padding(horizontal = 16.dp)
    ColorGroupTitle(R.string.drawer_bar_logo, ink, inset)
    BoxWithConstraints(inset.fillMaxWidth().selectableGroup()) {
        val columns = (maxWidth / 48.dp).toInt().coerceIn(1, HomeSearchIcon.entries.size)
        Column {
            for (row in HomeSearchIcon.entries.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for (icon in row) {
                        val selected = editor.options.icon == icon
                        val shape = RoundedCornerShape(12.dp)
                        val label = stringResource(icon.title)
                        val tint = if (selected) colors.onSecondaryContainer else ink
                        Box(
                            Modifier.size(48.dp)
                                .then(if (selected) Modifier.background(colors.secondaryContainer, shape)
                                    .border(2.dp, colors.onSecondaryContainer, shape) else Modifier)
                                .vesnaFocusRing(radius = 12.dp)
                                .selectable(selected, role = Role.RadioButton) {
                                    editor.preferences.homeSearchOptions = editor.options.copy(icon = icon)
                                }
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) {
                            AndroidView(
                                modifier = Modifier.size(width = if (icon == HomeSearchIcon.DEFAULT) 32.dp else 24.dp, height = 24.dp),
                                factory = { context ->
                                    ImageView(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                                },
                                update = { view ->
                                    view.setImageResource(icon.drawable)
                                    view.setColorFilter(tint.toArgb())
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    SearchStyleSwitch(R.string.drawer_bar_monochrome, editor.options.monochrome) {
        editor.preferences.homeSearchOptions = editor.options.copy(monochrome = it)
    }
    SearchStyleSwitch(R.string.home_search_google_interface, editor.googleInterface) {
        editor.workspace.homeSearchGoogleInterface = it
    }
    Text(
        stringResource(R.string.home_search_google_interface_detail),
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = colors.onSurfaceVariant.readableOn(colors.surfaceContainerHigh),
    )
    ColorGroupTitle(R.string.drawer_bar_actions, ink, inset)
    SearchBarActions(editor.actions, HomeBarAction.entries) { editor.workspace.homeSearchBarActions = it }
}

private class DrawerSearchEditor(context: Context) : SharedPreferences.OnSharedPreferenceChangeListener {
    val preferences = DrawerPreferences(context)
    var placement by mutableStateOf(preferences.searchBarPlacement)
        private set
    var appearance by mutableStateOf(preferences.searchAppearance)
        private set
    var options by mutableStateOf(preferences.barOptions)
        private set

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        if (key == null || key == DrawerPreferences.SEARCH_BAR_PLACEMENT) placement = preferences.searchBarPlacement
        if (key == null || key == DrawerPreferences.SEARCH_APPEARANCE) appearance = preferences.searchAppearance
        if (key == null || key == DrawerPreferences.BAR_OPTIONS) options = preferences.barOptions
    }
}

@Composable
private fun rememberDrawerSearchEditor(): DrawerSearchEditor {
    val context = LocalContext.current
    val editor = remember(context) { DrawerSearchEditor(context) }
    DisposableEffect(editor) {
        editor.preferences.registerListener(editor)
        onDispose { editor.preferences.unregisterListener(editor) }
    }
    return editor
}

@Composable
private fun HomeSearchTabs(colorsSelected: Boolean, modifier: Modifier, onSelect: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().selectableGroup().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun Tab(label: Int, isColors: Boolean) {
            val active = isColors == colorsSelected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .background(if (active) colors.secondaryContainer else Color.Transparent, RoundedCornerShape(12.dp))
                    .vesnaFocusRing(radius = 12.dp)
                    .selectable(active, role = Role.Tab, onClick = { onSelect(isColors) })
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(label), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    color = if (active) colors.onSecondaryContainer else colors.onSurface)
            }
        }
        Tab(R.string.feed_search_style_appearance, false)
        Tab(R.string.settings_style_colors, true)
    }
}

@Composable
private fun DrawerSearchColorsRow(preview: PreviewColors, expanded: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).vesnaFocusRing(radius = 12.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = state }
            .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.settings_style_colors), Modifier.weight(1f), style = homePreferenceStyle())
        Icon(painterResource(R.drawable.ic_settings_forward), null,
            Modifier.size(20.dp).rotate(if (expanded != rtl) -90f else 90f))
        StyleSample(preview, showAccent = true)
    }
}

@Composable
private fun DrawerSearchSettingsRow(onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.drawer_bar_search_settings), style = homePreferenceStyle()) },
        trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.padding(8.dp).heightIn(min = 68.dp)
            .vesnaFocusRing(radius = 12.dp).clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun DrawerSearchCheckbox(label: String, checked: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.heightIn(min = 56.dp).vesnaFocusRing(radius = 12.dp)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(start = 24.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f), style = homePreferenceStyle())
        Checkbox(checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrawerSearchAppearanceControls(editor: DrawerSearchEditor) {
    val preferences = editor.preferences
    val appearance = editor.appearance
    val options = editor.options
    val colors = MaterialTheme.colorScheme
    val wireframe = stringResource(R.string.settings_drawer_search_wireframe)
    val shadow = stringResource(R.string.settings_label_shadow)
    val mono = stringResource(R.string.drawer_bar_monochrome)
    val style = homePreferenceStyle()
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        fun checkboxWidth(label: String) = with(density) { measurer.measure(label, style).size.width.toDp() } + 76.dp
        val half = with(density) { (constraints.maxWidth / 2).toDp() }
        val pairWidth = if (maxOf(checkboxWidth(wireframe), checkboxWidth(shadow)) <= half) half else maxWidth
        val besideLogos = maxWidth - 16.dp - 48.dp * DrawerBarLogo.entries.size
        val monoWidth = if (checkboxWidth(mono) <= besideLogos) besideLogos else maxWidth
        Column {
            SearchBarSlider(
                appearance.transparency, 100, R.string.settings_drawer_search_transparency, R.string.feed_search_radius_value,
                R.string.settings_drawer_search_transparency_decrease, R.string.settings_drawer_search_transparency_increase,
                drawer = true,
            ) { preferences.searchAppearance = editor.appearance.copy(transparency = it) }
            FlowRow(Modifier.fillMaxWidth()) {
                DrawerSearchCheckbox(wireframe, appearance.wireframe, Modifier.width(pairWidth)) {
                    preferences.searchAppearance = editor.appearance.copy(wireframe = it)
                }
                DrawerSearchCheckbox(shadow, appearance.shadow, Modifier.width(pairWidth)) {
                    preferences.searchAppearance = editor.appearance.copy(shadow = it)
                }
            }
            SearchBarSlider(
                appearance.radiusDp, 22, R.string.settings_popup_corner_radius, R.string.settings_popup_radius_value,
                R.string.feed_search_radius_decrease, R.string.feed_search_radius_increase, drawer = true,
            ) { preferences.searchAppearance = editor.appearance.copy(radiusDp = it) }
            Text(stringResource(R.string.drawer_bar_logo), Modifier.padding(horizontal = 24.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall, color = colors.primary)
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                FlowRow(Modifier.padding(start = 16.dp).selectableGroup()) {
                    for (logo in DrawerBarLogo.entries) {
                        val selected = options.logo == logo
                        val label = stringResource(logo.title)
                        Box(
                            Modifier.size(48.dp).vesnaFocusRing(radius = 12.dp)
                                .selectable(selected, role = Role.RadioButton) {
                                    preferences.barOptions = editor.options.copy(logo = logo)
                                }
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) {
                            DrawerSearchLogo(logo, colors.onSurface, if (selected) colors.primary else colors.onSurfaceVariant)
                            if (selected) Spacer(Modifier.align(Alignment.BottomCenter).width(32.dp).height(4.dp)
                                .background(colors.primary, CircleShape))
                        }
                    }
                }
                DrawerSearchCheckbox(mono, options.monochrome, Modifier.width(monoWidth)) {
                    preferences.barOptions = editor.options.copy(monochrome = it)
                }
            }
            Text(stringResource(R.string.drawer_bar_actions),
                Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall, color = colors.primary)
        }
    }
}

@Composable
private fun <T : SearchBarAction> SearchBarActions(enabled: List<T>, available: List<T>, onChange: (List<T>) -> Unit) {
    val ordered = remember(enabled, available) { enabled + (available - enabled.toSet()) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    @Composable
    fun Moves(index: Int, modifier: Modifier = Modifier) {
        val title = stringResource(enabled[index].title)
        @Composable
        fun Move(up: Boolean) {
            val target = index + if (up) -1 else 1
            IconButton(
                onClick = {
                    val moved = enabled.toMutableList()
                    java.util.Collections.swap(moved, index, target)
                    onChange(moved)
                },
                enabled = target in enabled.indices,
                modifier = Modifier.size(48.dp).vesnaFocusRing(),
            ) {
                Icon(
                    painterResource(R.drawable.ic_settings_forward),
                    stringResource(if (up) R.string.drawer_bar_move_up else R.string.drawer_bar_move_down, title),
                    Modifier.size(24.dp).rotate(if (up != rtl) -90f else 90f),
                )
            }
        }
        Row(modifier.padding(end = 8.dp)) {
            Move(true)
            Move(false)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 200.dp + 144.dp * LocalDensity.current.fontScale
        Column {
            ordered.forEachIndexed { index, action ->
                key(action) {
                    val checked = index < enabled.size
                    val movable = checked && enabled.size > 1
                    val detail = when (action.title) {
                        R.string.drawer_bar_weather -> R.string.drawer_bar_weather_detail
                        R.string.drawer_bar_date -> R.string.drawer_bar_date_detail
                        else -> null
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            val toggle: (Boolean) -> Unit = { onChange(if (it) enabled + action else enabled - action) }
                            if (action is DrawerBarAction) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp)
                                        .toggleable(checked, role = Role.Checkbox, onValueChange = toggle)
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                                ) {
                                    Icon(painterResource(action.icon), null, Modifier.size(24.dp), tint = Color.Unspecified)
                                    Column(Modifier.weight(1f)) {
                                        Text(stringResource(action.title), style = homePreferenceStyle())
                                        if (detail != null) Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Checkbox(checked, onCheckedChange = null)
                                }
                            } else {
                                SearchStyleSwitch(action.title, checked, toggle)
                            }
                        }
                        if (movable && !stacked) Moves(index)
                    }
                    if (detail != null && action !is DrawerBarAction) {
                        val colors = MaterialTheme.colorScheme
                        Text(stringResource(detail), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant.readableOn(colors.surfaceContainerHigh))
                    }
                    if (movable && stacked) Moves(index, Modifier.align(Alignment.End))
                }
            }
        }
    }
}

@Composable
private fun DrawerSearchPreview(
    colors: PreviewColors,
    label: String,
    appearance: DrawerSearchAppearance,
    options: DrawerBarOptions,
    accent: Color,
) {
    val shape = RoundedCornerShape(appearance.radiusDp.dp)
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(colors.backdrop).clearAndSetSemantics { contentDescription = label }
            .padding(horizontal = 18.dp, vertical = 22.dp)
            .height(44.dp).shadow(if (appearance.shadow) 4.dp else 0.dp, shape, clip = false)
            .background(colors.surface, shape)
            .then(if (appearance.wireframe) Modifier.border(1.dp, accent, shape) else Modifier)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val tint = if (options.monochrome) colors.text else accent
        val slot = minOf(48.dp, maxWidth / (options.actions.size + 1))
        val iconSize = minOf(24.dp, slot * .75f)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DrawerSearchLogo(options.logo, colors.text, tint, height = iconSize)
            Spacer(Modifier.weight(1f))
            for (action in options.actions) {
                Box(Modifier.width(slot), contentAlignment = Alignment.Center) {
                    Icon(painterResource(action.icon), null, Modifier.size(iconSize), tint = tint)
                }
            }
        }
    }
}

@Composable
private fun FeedSearchStyleEditor(
    preview: PreviewColors,
    previewLabel: String,
    style: SurfaceStyle,
    role: StyleColorRole,
    onRoleChange: (StyleColorRole) -> Unit,
    palette: LauncherPalette,
    themeMode: ThemeMode,
    onColorChange: (StyleColorRole, Int?) -> Unit,
    onMinimumTextToneDifferenceChange: (Int) -> Unit,
    onMinimumTextContrastChange: (Int) -> Unit,
    onMinimumTextContrastReset: () -> Unit,
    onMinimumAccentContrastChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferences = remember(context) { SurfaceStylePreferences(context) }
    val values = remember(context) { context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE) }
    var enabled by remember(preferences) { mutableStateOf(preferences.feedSearchEnabled) }
    var shadow by remember(preferences) { mutableStateOf(preferences.feedSearchShadow) }
    var radius by remember(preferences) { mutableIntStateOf(preferences.feedSearchRadiusPercent) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val scroll = key(role) { rememberScrollState() }
    val colors = MaterialTheme.colorScheme
    DisposableEffect(preferences, values) {
        var active = true
        val handler = Handler(Looper.getMainLooper())
        fun reload() {
            if (active) {
                enabled = preferences.feedSearchEnabled
                shadow = preferences.feedSearchShadow
                radius = preferences.feedSearchRadiusPercent
            }
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(SurfaceStylePreferences.FEED_SEARCH_PREFIX)) {
                if (Looper.myLooper() == Looper.getMainLooper()) reload() else handler.post { reload() }
            }
        }
        values.registerOnSharedPreferenceChangeListener(listener)
        reload()
        onDispose { active = false; values.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val previewText = preview.textOn(preview.surface).toArgb()
    val hint = Color(style.feedSearchMutedColor(previewText, preview.surface.toArgb(), .5f))
    val icon = Color(style.feedSearchMutedColor(previewText, preview.surface.toArgb(), .7f))
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (expanded) 8.dp else 0.dp)) {
        val shape = RoundedCornerShape(percent = radius)
        Box(
            Modifier.fillMaxWidth().background(colors.surfaceContainer, RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                .clearAndSetSemantics { contentDescription = previewLabel }
                .padding(horizontal = 24.dp, vertical = 24.dp),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .shadow(if (shadow) 4.dp else 0.dp, shape, clip = false)
                    .background(preview.surface, shape)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_search), null, Modifier.size(24.dp), tint = icon)
                Text(stringResource(R.string.drawer_search_hint), Modifier.weight(1f), color = hint,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 20.sp))
            }
        }
        val expansion = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
        @Composable
        fun colorsHeader() {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_style_colors), style = homePreferenceStyle()) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(painterResource(R.drawable.ic_settings_forward), null,
                            Modifier.size(20.dp).rotate(if (expanded) -90f else 90f))
                        StyleSample(preview, showAccent = true)
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics { stateDescription = expansion },
            )
        }
        if (expanded) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerHigh)) {
                colorsHeader()
                Column(Modifier.weight(1f).verticalScroll(scroll)) {
                    val selected = when (role) {
                        StyleColorRole.SURFACE -> style.surface
                        StyleColorRole.TEXT -> style.text
                        StyleColorRole.ACCENT -> style.accent
                    }
                    StyleColorPicker(
                        role, selected, if (role == StyleColorRole.ACCENT) preview.accentBackground else preview.textBackground,
                        palette, style.minimumTextContrast, onMinimumTextToneDifferenceChange,
                        selectionKey = "surface_${StyleSurface.FEED_SEARCH.name}",
                        minimumTextToneDifference = style.minimumTextToneDifference,
                        onMinimumTextContrastChange = onMinimumTextContrastChange,
                        onMinimumTextContrastReset = onMinimumTextContrastReset,
                        minimumAccentContrast = style.minimumAccentContrast,
                        onMinimumAccentContrastChange = onMinimumAccentContrastChange,
                        dark = AppearancePreferences(context).resolveTheme(themeMode).isDark(isSystemInDarkTheme()),
                    ) { onColorChange(role, it) }
                }
                StyleEditorTabs(StyleSurface.FEED_SEARCH, role, onRoleChange)
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 8.dp)) {
                SearchStyleSwitch(R.string.settings_dock_enable, enabled) {
                    preferences.feedSearchEnabled = it
                    enabled = it
                }
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth(.35f).widthIn(max = 128.dp).height(4.dp).background(colors.outlineVariant, CircleShape))
                }
                Text(stringResource(R.string.feed_search_style_appearance),
                    Modifier.padding(start = 16.dp, top = 1.dp, bottom = 2.dp),
                    color = colors.primary, style = MaterialTheme.typography.titleSmall)
                SearchStyleSwitch(R.string.settings_label_shadow, shadow) {
                    preferences.feedSearchShadow = it
                    shadow = it
                }
                SearchBarSlider(
                    radius, 50, R.string.settings_popup_corner_radius, R.string.feed_search_radius_value,
                    R.string.feed_search_radius_decrease, R.string.feed_search_radius_increase,
                ) {
                    preferences.feedSearchRadiusPercent = it
                    radius = it
                }
                colorsHeader()
            }
        }
    }
}

@Composable
private fun SearchStyleSwitch(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label), style = homePreferenceStyle()) },
        trailingContent = { Switch(checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBarSlider(
    current: Int,
    maximum: Int,
    titleRes: Int,
    valueRes: Int,
    decreaseRes: Int,
    increaseRes: Int,
    drawer: Boolean = false,
    onChange: (Int) -> Unit,
) {
    val title = stringResource(titleRes)
    val value = stringResource(valueRes, current)
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    @Composable
    fun Step(plus: Boolean) {
        val label = stringResource(if (plus) increaseRes else decreaseRes)
        val enabled = if (plus) current < maximum else current > 0
        IconButton(
            onClick = { onChange(current + if (plus) 1 else -1) },
            enabled = enabled,
            modifier = Modifier.vesnaFocusRing().semantics { contentDescription = label },
        ) {
            Canvas(Modifier.size(20.dp)) {
                drawCircle(if (enabled) colors.primary else colors.outlineVariant)
                val ink = if (enabled) colors.onPrimary else colors.onSurfaceVariant
                drawLine(ink, Offset(size.width * .25f, center.y), Offset(size.width * .75f, center.y), 2.dp.toPx(), StrokeCap.Round)
                if (plus) drawLine(ink, Offset(center.x, size.height * .25f), Offset(center.x, size.height * .75f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = if (drawer) 8.dp else 16.dp, vertical = 6.dp)) {
        val labelPadding = if (drawer) Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp) else Modifier
        Row(Modifier.fillMaxWidth().then(labelPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val ink = if (drawer) colors.onSurface else colors.onSurface.readableOn(colors.surfaceContainerHigh)
            if (drawer && titleRes == R.string.settings_popup_corner_radius) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f, fill = false), color = ink, style = homePreferenceStyle())
                    Canvas(Modifier.padding(start = 12.dp).size(26.dp).clipToBounds()) {
                        val edge = 1.5.dp.toPx()
                        drawRoundRect(colors.primary, Offset(if (rtl) -size.width - edge else edge, edge),
                            Size(size.width * 2, size.height * 2), CornerRadius(current.dp.toPx()), style = Stroke(edge * 2))
                    }
                }
            } else {
                Text(title, Modifier.weight(1f), color = ink, style = homePreferenceStyle())
            }
            Text(value, color = ink, style = homePreferenceStyle())
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Step(false)
            Slider(
                value = current.toFloat(), onValueChange = { onChange(it.roundToInt().coerceIn(0, maximum)) },
                valueRange = 0f..maximum.toFloat(), steps = maximum - 1,
                thumb = { Box(Modifier.size(20.dp).background(colors.primary, CircleShape)) },
                track = { state ->
                    if (drawer && titleRes == R.string.settings_drawer_search_transparency) {
                        Canvas(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape)
                            .background(colors.surface).border(2.dp, colors.primary, CircleShape)) {
                            val cell = size.height / 2
                            for (i in 0..(size.width / cell).toInt()) {
                                drawRect(colors.outlineVariant, Offset(i * cell, (i % 2) * cell), Size(cell, cell))
                            }
                            val opaque = colors.onSurface
                            val clear = opaque.copy(alpha = 0f)
                            drawRect(Brush.horizontalGradient(if (rtl) listOf(clear, opaque) else listOf(opaque, clear)))
                        }
                    } else Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                        val start = if (rtl) size.width else 0f
                        val end = size.width - start
                        drawLine(colors.outlineVariant, Offset(start, center.y), Offset(end, center.y), size.height, StrokeCap.Round)
                        if (state.value > 0f) drawLine(colors.primary, Offset(start, center.y),
                            Offset(start + (end - start) * state.value / maximum, center.y), size.height, StrokeCap.Round)
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).vesnaFocusRing().clearAndSetSemantics {
                    contentDescription = title
                    stateDescription = value
                    progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..maximum.toFloat(), maximum - 1)
                    setProgress { target ->
                        if (target.isNaN()) false else {
                            val next = target.coerceIn(0f, maximum.toFloat()).roundToInt()
                            if (next == current) false else { onChange(next); true }
                        }
                    }
                },
            )
            Step(true)
        }
    }
}

@Composable
private fun StyleEditorTabs(
    surface: StyleSurface,
    role: StyleColorRole,
    onRoleChange: (StyleColorRole) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val candidates = remember(surface) {
        StyleColorRole.entries.filterNot {
            it == StyleColorRole.ACCENT && (surface == StyleSurface.POPUP || (surface.isSearchBar && surface != StyleSurface.FEED_SEARCH))
        }
    }
    Column(modifier.fillMaxWidth().selectableGroup()) {
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth / 48.dp).toInt().coerceIn(1, candidates.size)
            val rows = remember(candidates, columns) { candidates.chunked(columns) }
            Column {
                for (row in rows) {
                    Row(Modifier.fillMaxWidth()) {
                        for (candidate in row) {
                            val active = role == candidate
                            Column(
                                Modifier.weight(1f).heightIn(min = 72.dp).vesnaFocusRing()
                                    .selectable(selected = active, role = Role.Tab, onClick = { onRoleChange(candidate) })
                                    .padding(vertical = 6.dp, horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                val iconBackground = if (active) colors.secondaryContainer else Color.Transparent
                                val iconInk = (if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
                                    .readableOn(if (active) iconBackground else colors.surfaceContainerHigh)
                                val iconShape = when (candidate) {
                                    StyleColorRole.SURFACE -> CircleShape
                                    StyleColorRole.TEXT -> RoundedCornerShape(10.dp)
                                    StyleColorRole.ACCENT -> RoundedCornerShape(topStart = 0.dp, topEnd = 20.dp, bottomEnd = 0.dp, bottomStart = 20.dp)
                                }
                                Box(Modifier.size(40.dp).background(iconBackground, iconShape).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                                    StyleRoleGraphic(candidate, iconInk)
                                }
                                Text(stringResource(candidate.label), color = (if (active) colors.onSurface else colors.onSurfaceVariant).readableOn(colors.surfaceContainerHigh),
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StyleColorPicker(
    role: StyleColorRole,
    selected: Int?,
    previewSurface: Color,
    palette: LauncherPalette,
    minimumContrast: Int,
    onMinimumTextToneDifferenceChange: (Int) -> Unit,
    selectionKey: String,
    minimumTextToneDifference: Int = MIN_STYLE_TEXT_TONE_DIFFERENCE,
    onMinimumTextContrastChange: (Int) -> Unit = {},
    onMinimumTextContrastReset: () -> Unit = {},
    unbackedWallpaper: Boolean = false,
    minimumAccentContrast: Int = MIN_STYLE_ACCENT_CONTRAST,
    onMinimumAccentContrastChange: (Int) -> Unit = {},
    dark: Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f,
    iconPaletteEnabled: Boolean = false,
    iconPalette: IntArray? = null,
    iconPaletteIndex: Int? = null,
    onIconPaletteSelect: (Int) -> Unit = {},
    onSelect: (Int?) -> Unit,
) {
    var custom by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val store = remember(context, selectionKey, role) { StyleSwatchSelections(context, selectionKey, role) }
    var preferred by remember(store, selected) { mutableStateOf(store.get()) }
    fun selectSwatch(group: StyleSwatchGroup, index: Int, argb: Int) {
        val selection = StyleSwatchSelection(group, index, argb)
        preferred = selection
        store.set(selection)
        onSelect(argb)
    }
    fun selectCustom(argb: Int?) {
        val selection = argb?.let { StyleSwatchSelection(StyleSwatchGroup.CUSTOM, -1, it) }
        preferred = selection
        store.set(selection)
        onSelect(argb)
    }
    val colors = MaterialTheme.colorScheme
    val fill = colors.surfaceContainerHigh
    val ink = colors.onSurface.readableOn(fill)
    Column(Modifier.padding(horizontal = if (role == StyleColorRole.ACCENT) 4.dp else 8.dp, vertical = 4.dp)) {
        if (role == StyleColorRole.TEXT) {
            Column(Modifier.padding(horizontal = 8.dp)) {
                ColorGroupTitle(R.string.settings_style_text_color, ink)
                Text(stringResource(R.string.settings_style_text_contrast), Modifier.padding(bottom = 12.dp),
                    color = ink, style = MaterialTheme.typography.bodyMedium)
                if (unbackedWallpaper) {
                    Text(stringResource(R.string.settings_style_wallpaper_tone_note), Modifier.padding(bottom = 12.dp),
                        color = ink, style = MaterialTheme.typography.bodyMedium)
                }
                StyleContrastControl(minimumTextToneDifference, ink, onMinimumTextToneDifferenceChange)
                val suggestions = remember(previewSurface, minimumTextToneDifference, minimumContrast) {
                    textToneSuggestions(previewSurface, minimumTextToneDifference, minimumContrast)
                }
                val entries = remember(suggestions, preferred, selected) {
                    val saved = preferred?.takeIf { it.group == StyleSwatchGroup.SUGGESTED && it.color == selected }
                    if (saved != null && suggestions.none { it.toArgb() == saved.color }) suggestions + Color(saved.color) else suggestions
                }
                val checked = selectedStyleSwatch(selected, preferred, listOf(StyleSwatchGroup.SUGGESTED to entries))
                val display = remember(entries, previewSurface, minimumTextToneDifference, minimumContrast, unbackedWallpaper) {
                    entries.map { if (unbackedWallpaper) Color(effectiveAccentColor(it.toArgb(), previewSurface.toArgb(), minimumTextToneDifference)) else Color(effectiveTextColor(it.toArgb(), previewSurface.toArgb(), minimumTextToneDifference, minimumContrast)) }
                }
                StyleSwatches(display, checked?.index, { index, _ -> selectSwatch(StyleSwatchGroup.SUGGESTED, index, entries[index].toArgb()) },
                    contrastBackground = previewSurface, textTone = true, sourceChoices = entries)
                var advanced by rememberSaveable { mutableStateOf(false) }
                val expansion = stringResource(if (advanced) R.string.settings_group_expanded else R.string.settings_group_collapsed)
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_style_accessibility_contrast)) },
                    supportingContent = { Text(stringResource(R.string.settings_style_contrast_ratio, minimumContrast / 10f)) },
                    trailingContent = {
                        Icon(painterResource(R.drawable.ic_settings_forward), null,
                            Modifier.size(20.dp).rotate(if (advanced) -90f else 90f))
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.vesnaFocusRing().clickable(role = Role.Button) { advanced = !advanced }
                        .semantics { stateDescription = expansion },
                )
                if (advanced) {
                    StyleContrastControl(minimumContrast, ink, onMinimumTextContrastChange, accessibilityRatio = true)
                    TextButton(onClick = onMinimumTextContrastReset) {
                        Text(stringResource(R.string.settings_style_accessibility_reset))
                    }
                }
            }
        } else {
            if (role == StyleColorRole.ACCENT) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    StyleContrastControl(minimumAccentContrast, ink, onMinimumAccentContrastChange)
                }
            }
            val configuration = LocalConfiguration.current
            val resolved = context.paletteColors(palette)
            var wallpaperRevision by remember { mutableIntStateOf(0) }
            DisposableEffect(context) {
                val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) WallpaperManager.getInstance(context) else null
                val listener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    WallpaperManager.OnColorsChangedListener { _, which ->
                        if (which and WallpaperManager.FLAG_SYSTEM != 0) wallpaperRevision++
                    }.also { manager?.addOnColorsChangedListener(it, Handler(Looper.getMainLooper())) }
                } else null
                onDispose {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && listener != null) {
                        manager?.removeOnColorsChangedListener(listener)
                    }
                }
            }
            val system = remember(context, configuration, palette, resolved, wallpaperRevision) {
                loadSystemStyleSwatches(context, settingsBaseColors(false, palette, resolved))
            }
            if (role == StyleColorRole.ACCENT) {
                val sourceIndices = remember(dark, system.size) { (if (dark) 2..7 else 3..10).filter { it < system.size } }
                val fixedRows = remember(dark) {
                    (0 until 5).map { hue ->
                        if (dark) (8 + hue * 6 until 12 + hue * 6).toList() + (36 + hue * 6 until 38 + hue * 6).toList()
                        else listOf(11 + hue * 6) + (36 + hue * 6 until 41 + hue * 6).toList()
                    }
                }
                val previousSelection = preferred
                val checked = if (previousSelection != null && previousSelection.color == selected && previousSelection.group == StyleSwatchGroup.SYSTEM) previousSelection else
                    selectedStyleSwatch(selected, preferred, listOf(StyleSwatchGroup.SYSTEM to system, StyleSwatchGroup.FIXED to novaFixedStyleColors))
                val entries = remember(system, sourceIndices, checked) {
                    sourceIndices.map { it to system[it] }.let { choices ->
                        val saved = checked?.takeIf { it.group == StyleSwatchGroup.SYSTEM }
                        if (saved != null && choices.none { it.first == saved.index && it.second.toArgb() == saved.color })
                            choices + (saved.index to Color(saved.color))
                        else choices
                    }
                }
                // shortcut: dynamic accent variants approximate Nova until its palette algorithm is verified.
                val adjusted = remember(entries, previewSurface, minimumAccentContrast) {
                    entries.map { Color(effectiveAccentColor(it.second.toArgb(), previewSurface.toArgb(), minimumAccentContrast)) }
                }
                ColorGroupTitle(R.string.settings_style_palette, ink, Modifier.padding(start = 12.dp, top = 16.dp))
                StyleSwatches(adjusted, checked?.takeIf { it.group == StyleSwatchGroup.SYSTEM }?.let { saved ->
                    entries.indexOfFirst { it.first == saved.index && it.second.toArgb() == saved.color }.takeIf { it >= 0 }
                }, { index, _ -> val entry = entries[index]; selectSwatch(StyleSwatchGroup.SYSTEM, entry.first, entry.second.toArgb()) },
                    contrastBackground = previewSurface, systemPositions = true, systemIndexes = remember(entries) { entries.map { it.first } }, accent = true, maxAccentColumns = 8)
                ColorGroupTitle(R.string.settings_style_fixed_colors, ink, Modifier.padding(start = 12.dp, top = 8.dp))
                for (row in fixedRows) {
                    val indexes = row.filter {
                        accentToneDifference(novaFixedStyleColors[it].toArgb(), previewSurface.toArgb()) >= minimumAccentContrast
                    }
                    StyleSwatches(indexes.map { novaFixedStyleColors[it] }, checked?.takeIf { it.group == StyleSwatchGroup.FIXED }?.index?.let { indexes.indexOf(it).takeIf { index -> index >= 0 } },
                        { index, _ -> val sourceIndex = indexes[index]; selectSwatch(StyleSwatchGroup.FIXED, sourceIndex, novaFixedStyleColors[sourceIndex].toArgb()) },
                        contrastBackground = previewSurface, accent = true)
                }
            } else {
                val fixedColors = novaFixedStyleColors
                val checked = selectedStyleSwatch(selected.takeIf { iconPaletteIndex == null }, preferred, listOf(
                    StyleSwatchGroup.SYSTEM to system, StyleSwatchGroup.FIXED to fixedColors,
                ))
                if (iconPaletteEnabled) {
                    ColorGroupTitle(R.string.settings_style_icon_palette, ink, Modifier.padding(start = 16.dp, top = 8.dp))
                    if (iconPalette == null) {
                        Text(stringResource(R.string.settings_style_icon_palette_unavailable), Modifier.padding(horizontal = 16.dp), color = ink)
                    } else {
                        StyleSwatches(iconPalette.map { Color(it) }, iconPaletteIndex, { index, _ -> onIconPaletteSelect(index) }, iconPositions = true)
                    }
                }
                SystemPaletteHeading(system, ink)
                StyleSwatches(system, checked?.takeIf { it.group == StyleSwatchGroup.SYSTEM }?.index,
                    { index, color -> selectSwatch(StyleSwatchGroup.SYSTEM, index, color) },
                    systemPositions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                ColorGroupTitle(R.string.settings_style_fixed_colors, ink, Modifier.padding(start = 16.dp, top = 20.dp))
                StyleSwatches(fixedColors, checked?.takeIf { it.group == StyleSwatchGroup.FIXED }?.index,
                    { index, color -> selectSwatch(StyleSwatchGroup.FIXED, index, color) })
            }
        }
        val previewColor = selected?.let { Color(when (role) {
            StyleColorRole.TEXT -> if (unbackedWallpaper) effectiveAccentColor(it, previewSurface.toArgb(), minimumTextToneDifference) else effectiveTextColor(it, previewSurface.toArgb(), minimumTextToneDifference, minimumContrast)
            StyleColorRole.ACCENT -> effectiveAccentColor(it, previewSurface.toArgb(), minimumAccentContrast)
            StyleColorRole.SURFACE -> it
        }) }
        val currentAccent = if (role == StyleColorRole.ACCENT && selected != null && previewColor != null) stringResource(R.string.settings_style_current_accent, "#${selected.rgbHex()}", "#${previewColor.toArgb().rgbHex()}") else null
        val currentText = if (role == StyleColorRole.TEXT && selected != null && previewColor != null) stringResource(R.string.settings_style_text_color_effective, "#${selected.rgbHex()}", "#${previewColor.toArgb().rgbHex()}") else null
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing()
                .clickable(role = Role.Button) { custom = true }.semantics { (currentText ?: currentAccent)?.let { stateDescription = it } }.padding(horizontal = if (role == StyleColorRole.ACCENT) 12.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_style_custom_color), color = ink, style = MaterialTheme.typography.titleMedium)
                if (currentText != null) Text(currentText, color = ink, style = MaterialTheme.typography.bodyMedium)
            }
            val previewShape = RoundedCornerShape(8.dp)
            Box(Modifier.size(40.dp).background(previewColor ?: Color.Transparent, previewShape)
                .border(2.dp, previewColor?.let { contrastingInk(it).copy(alpha = 0.16f) } ?: colors.outline, previewShape)
                .clearAndSetSemantics {})
        }
        StyleThemeDefault(selected == null && iconPaletteIndex == null, ink) { selectCustom(null) }
    }
    if (custom) {
        CustomStyleColor(selected, { custom = false }) {
            selectCustom(it)
            custom = false
        }
    }
}

@Composable
private fun SystemPaletteHeading(system: List<Color>, ink: Color) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(primary, RoundedCornerShape(8.dp)).clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(24.dp)) {
                for (index in 0..3) {
                    drawArc(system.getOrElse(index + 3) { ink }, index * 90f, 90f, useCenter = true)
                }
                val stroke = 1.dp.toPx()
                drawLine(primary, Offset(center.x, 0f), Offset(center.x, size.height), stroke)
                drawLine(primary, Offset(0f, center.y), Offset(size.width, center.y), stroke)
            }
        }
        Text(stringResource(R.string.settings_style_system_palette), Modifier.semantics { heading() },
            color = ink, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun StyleThemeDefault(selected: Boolean, ink: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing()
            .selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(stringResource(R.string.settings_style_theme_default), color = ink)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StyleContrastControl(contrast: Int, ink: Color, onChange: (Int) -> Unit, accessibilityRatio: Boolean = false) {
    val minimum = if (accessibilityRatio) MIN_STYLE_TEXT_CONTRAST else MIN_STYLE_TEXT_TONE_DIFFERENCE
    val maximum = if (accessibilityRatio) MAX_STYLE_TEXT_CONTRAST else MAX_STYLE_TEXT_TONE_DIFFERENCE
    val label = stringResource(if (accessibilityRatio) R.string.settings_style_accessibility_minimum else R.string.settings_style_minimum_contrast)
    val ratio = if (accessibilityRatio) stringResource(R.string.settings_style_contrast_ratio, contrast / 10f) else stringResource(R.string.settings_style_contrast_delta, contrast)
    val colors = MaterialTheme.colorScheme
    val gray = colors.outline.let { (it.red + it.green + it.blue) / 3f }
    val trackColor = Color(gray, gray, gray)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    @Composable
    fun ContrastSlider(modifier: Modifier) {
        Slider(
            value = contrast.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = minimum.toFloat()..maximum.toFloat(),
            steps = maximum - minimum - 1,
            thumb = { Box(Modifier.size(20.dp).background(colors.primary, CircleShape)) },
            track = {
                Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                    drawLine(trackColor, Offset(0f, center.y), Offset(size.width, center.y), size.height, StrokeCap.Round)
                }
            },
            modifier = modifier.heightIn(min = 48.dp).vesnaFocusRing().onPreviewKeyEvent { event ->
                val step = if (event.type != KeyEventType.KeyDown) 0 else when (event.key) {
                    Key.DirectionUp -> 1
                    Key.DirectionDown -> -1
                    Key.DirectionRight -> if (rtl) -1 else 1
                    Key.DirectionLeft -> if (rtl) 1 else -1
                    else -> 0
                }
                if (step == 0) false else {
                    val next = (contrast + step).coerceIn(minimum, maximum)
                    if (next != contrast) onChange(next)
                    true
                }
            }.vesnaSliderSemantics(enabled = true) {
                contentDescription = label
                stateDescription = ratio
                progressBarRangeInfo = ProgressBarRangeInfo(
                    contrast.toFloat(), minimum.toFloat()..maximum.toFloat(), maximum - minimum - 1,
                )
                setProgress { target ->
                    if (target.isNaN()) false else {
                        val next = target.coerceIn(minimum.toFloat(), maximum.toFloat()).roundToInt()
                        if (next == contrast) false else {
                            onChange(next)
                            true
                        }
                    }
                }
            },
        )
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 48.dp * 3
        val stackStepButtons = maxWidth < 48.dp * 2
        val ratioMaxWidth = (maxWidth - 8.dp) / 2
        Column(Modifier.fillMaxWidth()) {
            if (narrow) {
                Text(label, color = ink, style = MaterialTheme.typography.titleMedium)
                Text(ratio, color = ink, style = MaterialTheme.typography.titleMedium)
                ContrastSlider(Modifier.fillMaxWidth())
                if (stackStepButtons) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        StyleContrastStepButton(false, contrast > minimum, accessibilityRatio) { onChange(contrast - 1) }
                        StyleContrastStepButton(true, contrast < maximum, accessibilityRatio) { onChange(contrast + 1) }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StyleContrastStepButton(false, contrast > minimum, accessibilityRatio) { onChange(contrast - 1) }
                        StyleContrastStepButton(true, contrast < maximum, accessibilityRatio) { onChange(contrast + 1) }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.titleMedium)
                    Text(ratio, Modifier.widthIn(max = ratioMaxWidth), color = ink, style = MaterialTheme.typography.titleMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StyleContrastStepButton(false, contrast > minimum, accessibilityRatio) { onChange(contrast - 1) }
                    ContrastSlider(Modifier.weight(1f))
                    StyleContrastStepButton(true, contrast < maximum, accessibilityRatio) { onChange(contrast + 1) }
                }
            }
        }
    }
}

@Composable
private fun StyleContrastStepButton(increase: Boolean, enabled: Boolean, accessibilityRatio: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(if (accessibilityRatio) {
        if (increase) R.string.settings_style_accessibility_increase else R.string.settings_style_accessibility_decrease
    } else {
        if (increase) R.string.settings_style_contrast_increase else R.string.settings_style_contrast_decrease
    })
    val fill = if (enabled) colors.primary else lerp(colors.primary, colors.surfaceContainerHigh, 0.5f)
    val ink = if (enabled) colors.onPrimary.readableOn(fill) else colors.onPrimary.copy(alpha = 0.7f)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = description }) {
        Canvas(Modifier.size(20.dp)) {
            drawCircle(fill)
            val half = 5.dp.toPx()
            val stroke = 2.dp.toPx()
            drawLine(ink, Offset(center.x - half, center.y), Offset(center.x + half, center.y), stroke, StrokeCap.Round)
            if (increase) drawLine(ink, Offset(center.x, center.y - half), Offset(center.x, center.y + half), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun ColorGroupTitle(label: Int, ink: Color, modifier: Modifier = Modifier) {
    Text(stringResource(label), modifier.padding(top = 12.dp, bottom = 8.dp).semantics { heading() },
        color = ink, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun StyleSwatches(
    choices: List<Color>,
    selectedIndex: Int?,
    onSelect: (Int, Int) -> Unit,
    contrastBackground: Color? = null,
    systemPositions: Boolean = false,
    iconPositions: Boolean = false,
    systemIndexes: List<Int>? = null,
    accent: Boolean = false,
    maxAccentColumns: Int = 6,
    textTone: Boolean = false,
    sourceChoices: List<Color>? = null,
) {
    val colors = MaterialTheme.colorScheme
    val swatchShape = when {
        accent -> RoundedCornerShape(topStart = 0.dp, topEnd = 20.dp, bottomEnd = 0.dp, bottomStart = 20.dp)
        contrastBackground != null -> RoundedCornerShape(8.dp)
        else -> CircleShape
    }
    val ratioInk = colors.onSurface.readableOn(colors.surfaceContainerHigh)
    val maxColumns = if (accent) maxAccentColumns else if (contrastBackground == null) 6 else 5
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val sampleRatio = if (contrastBackground == null) null else if (accent || textTone) {
        stringResource(R.string.settings_style_contrast_delta, 100)
    } else {
        stringResource(R.string.settings_style_contrast_ratio, 88.8)
    }
    val alternateRatio = if ((accent || textTone) && contrastBackground != null) stringResource(R.string.settings_style_contrast_delta, 88) else null
    val cellWidth = if (sampleRatio == null) 50.dp else {
        val style = MaterialTheme.typography.labelSmall
        val sampleWidth = textMeasurer.measure(sampleRatio, style = style, maxLines = 1).size.width
        val alternateWidth = alternateRatio?.let { textMeasurer.measure(it, style = style, maxLines = 1).size.width } ?: 0
        maxOf(48.dp, with(density) { maxOf(sampleWidth, alternateWidth).toDp() + 8.dp })
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val columns = (maxWidth / cellWidth).toInt().coerceIn(1, maxColumns)
        val grid = remember(choices, columns) { choices.chunked(columns) }
        Column {
            for ((rowIndex, row) in grid.withIndex()) {
                Row(Modifier.fillMaxWidth()) {
                    for ((columnIndex, color) in row.withIndex()) {
                        val index = rowIndex * columns + columnIndex
                        val argb = color.toArgb()
                        val swatchInk = remember(color) { contrastingInk(color) }
                        val checked = selectedIndex == index
                        val source = sourceChoices?.getOrNull(index)?.toArgb()
                        val label = if (textTone && source != null && source != argb) stringResource(R.string.settings_style_text_color_effective, "#${source.rgbHex()}", "#${argb.rgbHex()}") else stringResource(R.string.settings_style_color_value, "#${argb.rgbHex()}")
                        val ratio = if (contrastBackground == null) null else if (textTone) stringResource(R.string.settings_style_contrast_delta, accentToneDifference(argb, contrastBackground.toArgb()).roundToInt()) else if (accent) stringResource(R.string.settings_style_contrast_delta, accentToneDifference(argb, contrastBackground.toArgb()).toInt()) else stringResource(R.string.settings_style_contrast_ratio, ColorUtils.calculateContrast(argb, contrastBackground.toArgb()))
                        val systemIndex = systemIndexes?.get(index) ?: index
                        val position = when {
                            iconPositions -> stringResource(if (checked) R.string.settings_style_icon_swatch_position_selected else R.string.settings_style_icon_swatch_position, systemIndex / 12 + 1, systemIndex % 12 + 1)
                            systemPositions -> stringResource(if (checked) R.string.settings_style_swatch_position_selected else R.string.settings_style_swatch_position, systemIndex / 12 + 1, systemIndex % 12 + 1)
                            else -> null
                        }
                        Column(
                            Modifier.weight(1f).heightIn(min = 50.dp).vesnaFocusRing()
                                .selectable(selected = checked, role = Role.RadioButton, onClick = { onSelect(index, argb) })
                                .semantics {
                                    contentDescription = label
                                    if (position != null && ratio != null) stateDescription = "$ratio, $position" else if (position != null) stateDescription = position else if (ratio != null) stateDescription = ratio
                                }
                                .padding(vertical = if (ratio == null) 0.dp else 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        ) {
                            Box(
                                Modifier.size(40.dp).background(color, swatchShape)
                                    .border(2.dp, swatchInk.copy(alpha = 0.16f), swatchShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (checked) {
                                    Canvas(Modifier.size(24.dp)) {
                                        val stroke = 2.dp.toPx()
                                        val start = Offset(size.width * 0.18f, size.height * 0.52f)
                                        val middle = Offset(size.width * 0.42f, size.height * 0.75f)
                                        val end = Offset(size.width * 0.82f, size.height * 0.28f)
                                        drawLine(swatchInk, start, middle, stroke, StrokeCap.Round)
                                        drawLine(swatchInk, middle, end, stroke, StrokeCap.Round)
                                    }
                                }
                            }
                            if (ratio != null) Text(
                                ratio, Modifier.clearAndSetSemantics {},
                                color = ratioInk, style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private fun ramp(seed: Color, count: Int) = List(count) { index ->
    val amount = 0.08f + 0.86f * index / (count - 1)
    if (amount < 0.5f) lerp(Color.White, seed, amount * 2) else lerp(seed, Color.Black, (amount - 0.5f) * 2)
}

private val systemAccentResources = arrayOf(
    intArrayOf(android.R.color.system_accent1_10, android.R.color.system_accent1_50, android.R.color.system_accent1_100, android.R.color.system_accent1_200, android.R.color.system_accent1_300, android.R.color.system_accent1_400, android.R.color.system_accent1_500, android.R.color.system_accent1_600, android.R.color.system_accent1_700, android.R.color.system_accent1_800, android.R.color.system_accent1_900),
    intArrayOf(android.R.color.system_accent2_10, android.R.color.system_accent2_50, android.R.color.system_accent2_100, android.R.color.system_accent2_200, android.R.color.system_accent2_300, android.R.color.system_accent2_400, android.R.color.system_accent2_500, android.R.color.system_accent2_600, android.R.color.system_accent2_700, android.R.color.system_accent2_800, android.R.color.system_accent2_900),
    intArrayOf(android.R.color.system_accent3_10, android.R.color.system_accent3_50, android.R.color.system_accent3_100, android.R.color.system_accent3_200, android.R.color.system_accent3_300, android.R.color.system_accent3_400, android.R.color.system_accent3_500, android.R.color.system_accent3_600, android.R.color.system_accent3_700, android.R.color.system_accent3_800, android.R.color.system_accent3_900),
)

internal fun loadSystemStyleSwatches(context: Context, fallback: ColorScheme, sdkInt: Int = Build.VERSION.SDK_INT): List<Color> {
    if (sdkInt < Build.VERSION_CODES.S) {
        return listOf(fallback.primary, fallback.onSurfaceVariant, fallback.tertiary).flatMap { ramp(it, 12) }.distinct()
    }
    return systemAccentResources.flatMap { family ->
        val tones = family.map { Color(context.getColor(it)) }
        val hct = FloatArray(3)
        ColorUtils.colorToM3HCT(tones[6].toArgb(), hct)
        // The missing 950 shade is estimated from tone 500, not a verified Nova algorithm.
        tones + Color(ColorUtils.M3HCTToColor(hct[0], hct[1], 5f))
    }
}

internal enum class StyleSwatchGroup { SYSTEM, FIXED, SUGGESTED, CUSTOM }

internal data class StyleSwatchSelection(val group: StyleSwatchGroup, val index: Int, val color: Int)

internal class StyleSwatchSelections(context: Context, scope: String, role: StyleColorRole) {
    private val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val key = "style_swatch_${scope}_${role.name}"

    fun get(): StyleSwatchSelection? {
        val parts = preferences.getString(key, null)?.split(':') ?: return null
        if (parts.size != 3) return null
        val group = StyleSwatchGroup.entries.firstOrNull { it.name == parts[0] } ?: return null
        return StyleSwatchSelection(group, parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
    }

    fun set(selection: StyleSwatchSelection?) {
        preferences.edit().apply {
            if (selection == null) remove(key)
            else putString(key, "${selection.group.name}:${selection.index}:${selection.color}")
        }.apply()
    }
}

internal fun textToneSuggestions(background: Color, minimumToneDifference: Int, minimumContrast: Int = MIN_STYLE_TEXT_CONTRAST): List<Color> {
    val backgroundArgb = background.toArgb() or 0xFF000000.toInt()
    val black = Color.Black.toArgb()
    val white = Color.White.toArgb()
    val fromBlack = ColorUtils.calculateContrast(black, backgroundArgb) >= ColorUtils.calculateContrast(white, backgroundArgb)
    val minimum = minimumToneDifference.coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)
    val hct = FloatArray(3)
    ColorUtils.colorToM3HCT(backgroundArgb, hct)
    // The surface-tinted HCT ramp and one-step headroom approximate the reference behavior.
    val candidates = (0..4).map { step ->
        Color(ColorUtils.M3HCTToColor(hct[0], hct[1], if (fromBlack) step * 10f else 100f - step * 10f))
    }
    val withHeadroom = candidates.filter { accentToneDifference(it.toArgb(), backgroundArgb) >= minimum + 10 }
    if (withHeadroom.isNotEmpty()) return withHeadroom
    val eligible = candidates.filter { accentToneDifference(it.toArgb(), backgroundArgb) >= minimum }
    val ratio = minimumContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST) / 10.0
    val readable = eligible.filter { ColorUtils.calculateContrast(it.toArgb(), backgroundArgb) >= ratio }
    return if (readable.isNotEmpty()) readable else eligible.maxByOrNull {
        ColorUtils.calculateContrast(it.toArgb(), backgroundArgb)
    }?.let { listOf(it) }.orEmpty()
}

internal fun selectedStyleSwatch(
    selected: Int?,
    preferred: StyleSwatchSelection?,
    groups: List<Pair<StyleSwatchGroup, List<Color>>>,
): StyleSwatchSelection? {
    if (selected == null) return null
    if (preferred?.color == selected) {
        if (preferred.group == StyleSwatchGroup.CUSTOM) return null
        val choices = groups.firstOrNull { it.first == preferred.group }?.second
        if (choices?.getOrNull(preferred.index)?.toArgb() == selected) return preferred
        val newIndex = choices?.indexOfFirst { it.toArgb() == selected } ?: -1
        if (newIndex >= 0) return StyleSwatchSelection(preferred.group, newIndex, selected)
    }
    for ((group, choices) in groups) {
        val index = choices.indexOfFirst { it.toArgb() == selected }
        if (index >= 0) return StyleSwatchSelection(group, index, selected)
    }
    return null
}

@Composable
internal fun CustomStyleColor(selected: Int?, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    var input by rememberSaveable { mutableStateOf(selected?.rgbHex().orEmpty()) }
    val digits = input.trim().removePrefix("#")
    val argb = digits.takeIf { it.length == 6 && it.all { c -> c in '0'..'9' || c.lowercaseChar() in 'a'..'f' } }
        ?.toInt(16)?.or(0xFF000000.toInt())
    val submit = { argb?.let(onSelect); Unit }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_style_custom_color)) },
        text = {
            OutlinedTextField(input, { input = it }, singleLine = true,
                label = { Text(stringResource(R.string.settings_style_hex_color)) },
                isError = input.isNotBlank() && argb == null,
                supportingText = if (input.isNotBlank() && argb == null) {
                    { Text(stringResource(R.string.settings_style_hex_error)) }
                } else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }))
        },
        confirmButton = { TextButton(onClick = submit, enabled = argb != null) { Text(stringResource(R.string.rename_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private data class PreviewColors(
    val surface: Color,
    val accentBackground: Color,
    val requestedText: Color,
    val accent: Color,
    val backdrop: Color,
    val textBackground: Color,
    val minimumContrast: Int,
    val hasCustomAccent: Boolean,
    val popupStrip: Color,
    val dark: Boolean,
    val minimumTextToneDifference: Int,
    val unbackedWallpaper: Boolean,
) {
    val text = if (unbackedWallpaper) Color(effectiveAccentColor(requestedText.toArgb(), textBackground.toArgb(), minimumTextToneDifference)) else textOn(textBackground)
    fun textOn(fill: Color) = Color(effectiveTextColor(requestedText.toArgb(), fill.toArgb(), minimumTextToneDifference, minimumContrast))
    fun controlInk(fill: Color) = accent.readableOn(fill, if (hasCustomAccent) MIN_STYLE_TEXT_CONTRAST else minimumContrast)
}

@Composable
private fun stylePreviewColors(
    surface: StyleSurface,
    style: SurfaceStyle,
    palette: LauncherPalette,
    mode: ThemeMode,
    drawerBackground: DrawerBackgroundMode,
    homeSearchStyle: SurfaceStyle? = null,
    homeAppearance: HomeSearchAppearance? = null,
    drawerAppearance: DrawerSearchAppearance? = null,
    drawerSurface: Int? = null,
): PreviewColors {
    val context = LocalContext.current
    val dark = AppearancePreferences(context).resolveTheme(mode).isDark(isSystemInDarkTheme())
    val searchPaletteRevision = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && palette == LauncherPalette.SYSTEM &&
        (surface == StyleSurface.HOME || surface == StyleSurface.HOME_SEARCH)) {
        var revision by remember(context) { mutableIntStateOf(0) }
        DisposableEffect(context) {
            val manager = WallpaperManager.getInstance(context)
            val listener = WallpaperManager.OnColorsChangedListener { _, which ->
                if (which and WallpaperManager.FLAG_SYSTEM != 0) revision++
            }
            manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
            onDispose { manager.removeOnColorsChangedListener(listener) }
        }
        revision
    } else 0
    val resolved = key(searchPaletteRevision, MaterialTheme.colorScheme) { context.paletteColors(palette) }
    val launcher = resolved.scheme(dark)
    val base = if (surface == StyleSurface.SETTINGS) settingsBaseColors(dark, palette, resolved, context) else launcher
    val drawerArgb = if (dark) drawerBackground.darkArgb else drawerBackground.lightArgb
    val drawerFill = if (drawerArgb != 0) Color(drawerArgb) else launcher.surface
    val baseFill = style.surface?.let(::Color) ?: when (surface) {
        StyleSurface.SETTINGS -> base.surface
        StyleSurface.HOME -> launcher.surfaceContainerHigh
        StyleSurface.FEED -> Color(defaultFeedSurface(context, true))
        StyleSurface.DRAWER -> drawerFill
        StyleSurface.HOME_SEARCH, StyleSurface.DRAWER_SEARCH -> launcher.surfaceContainerHigh
        StyleSurface.FEED_SEARCH -> if (palette.isLegacy) Color(0xFF242B3C) else launcher.surfaceContainerHigh
        StyleSurface.POPUP -> {
            val fallback = if (palette.isLegacy) colorResource(R.color.vesna_popup_surface) else launcher.surfaceContainerHigh
            Color(popupSurfaceColor(context, style, dark, palette) { fallback.toArgb() })
        }
        StyleSurface.FOLDER -> launcher.surfaceContainerHigh
    }
    val backdrop = when {
        drawerAppearance != null -> drawerSurface?.let(::Color) ?: drawerFill
        surface == StyleSurface.HOME -> Color(homeLabelReferenceBackground(style.surface))
        else -> launcher.inverseSurface
    }
    val fill = if (drawerAppearance == null) baseFill else Color(drawerAppearance.fill(baseFill.toArgb(), backdrop.toArgb()))
    val minimum = style.minimumTextContrast
    val requested = when (surface) {
        StyleSurface.SETTINGS -> style.text?.let(::Color) ?: base.onSurface
        else -> style.text?.let(::Color) ?: when (surface) {
            StyleSurface.POPUP -> if (!palette.isLegacy) launcher.onSurface else colorResource(R.color.vesna_popup_foreground)
            StyleSurface.FOLDER -> launcher.onSurface
            StyleSurface.HOME -> Color.White
            StyleSurface.FEED -> Color(defaultFeedText(fill.toArgb()))
            StyleSurface.FEED_SEARCH -> if (palette.isLegacy) Color.White else launcher.onSurface
            else -> launcher.onSurface
        }
    }
    val accentBackground = if (surface == StyleSurface.HOME) {
        val search = (homeSearchStyle ?: SurfaceStyle()).withSearchBarFallback(StyleSurface.HOME_SEARCH, style)
        search.surface?.let(::Color) ?: launcher.surfaceContainerHigh
    } else if (surface == StyleSurface.HOME_SEARCH && homeAppearance != null && (homeAppearance.wireframe || homeAppearance.transparency > 0)) Color(HOME_SEARCH_WALLPAPER_BACKING) else fill
    val defaultAccent = when (surface) {
        StyleSurface.HOME -> style.text?.let(::Color) ?: launcher.onSurface
        StyleSurface.FEED -> Color(defaultFeedAccent(context, true))
        StyleSurface.FOLDER, StyleSurface.HOME_SEARCH, StyleSurface.FEED_SEARCH -> requested
        StyleSurface.SETTINGS -> base.primary
        StyleSurface.DRAWER, StyleSurface.DRAWER_SEARCH -> launcher.secondary
        StyleSurface.POPUP -> launcher.primary
    }
    val textBackground = if (surface == StyleSurface.HOME) {
        wallpaperStyleLabelBacking(requested.toArgb(), minimum)?.let(::Color) ?: backdrop
    } else if (surface == StyleSurface.HOME_SEARCH && homeAppearance != null && (homeAppearance.wireframe || homeAppearance.transparency > 0)) Color(HOME_SEARCH_WALLPAPER_BACKING) else fill
    val popupStrip = when {
        surface != StyleSurface.POPUP -> fill
        style.surface == null -> if (!palette.isLegacy) launcher.surfaceContainerHighest else colorResource(R.color.vesna_popup_action_strip)
        else -> Color(ColorUtils.blendARGB(fill.toArgb(), style.readableText(requested.toArgb(), fill.toArgb()), 0.09f))
    }
    return PreviewColors(fill, accentBackground, requested, Color(style.effectiveAccent((style.accent?.let(::Color) ?: defaultAccent).toArgb(), accentBackground.toArgb())), backdrop, textBackground,
        minimum, style.accent != null, popupStrip, dark, style.minimumTextToneDifference,
        surface == StyleSurface.HOME && wallpaperStyleLabelBacking(requested.toArgb(), minimum) == null)
}

@Composable
internal fun DrawerColorsGraphic(
    style: SurfaceStyle,
    palette: LauncherPalette,
    mode: ThemeMode,
    background: DrawerBackgroundMode,
) {
    val preview = stylePreviewColors(StyleSurface.DRAWER, style, palette, mode, background)
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier.clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val triangle = Path().apply {
                moveTo(size.width * .2f, size.height * .35f)
                lineTo(size.width * .8f, size.height * .35f)
                lineTo(size.width * .5f, size.height * .65f)
                close()
            }
            drawPath(triangle, ink)
        }
        StyleSample(preview, showAccent = true)
    }
}

@Composable
private fun StyleSample(colors: PreviewColors, showAccent: Boolean) {
    val ink = colors.textOn(colors.surface)
    Box(Modifier.size(42.dp).clearAndSetSemantics {}) {
        Box(Modifier.size(36.dp).background(colors.surface, CircleShape).border(1.dp, ink, CircleShape),
            contentAlignment = Alignment.Center) {
            StyleRoleGraphic(StyleColorRole.TEXT, ink)
        }
        if (showAccent) Box(Modifier.align(Alignment.BottomEnd).size(16.dp)
            .background(colors.accent, RoundedCornerShape(4.dp)).border(1.dp, ink, RoundedCornerShape(4.dp)))
    }
}

@Composable
private fun StylePreview(surface: StyleSurface, colors: PreviewColors, label: String, apps: List<LauncherApp>, popupStyle: SurfaceStyle, palette: LauncherPalette, modifier: Modifier = Modifier, popupIconColor: Int? = null) {
    if (surface == StyleSurface.POPUP) {
        val context = LocalContext.current
        val appearance = remember(context) { PopupMenuPreferences(context).get() }
        Box(modifier.fillMaxWidth().height(220.dp).background(colors.backdrop, RoundedCornerShape(16.dp))
            .clipToBounds().clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.TopCenter) {
            PopupMenuPreview(appearance, colors, Modifier.widthIn(max = 220.dp).fillMaxWidth().fillMaxHeight().padding(top = 14.dp), iconColor = popupIconColor, previewStyle = popupStyle, palette = palette, dark = colors.dark)
        }
        return
    }
    val framed = surface == StyleSurface.FOLDER || surface == StyleSurface.POPUP || surface.isSearchBar
    val home = surface == StyleSurface.HOME
    val backdrop = if (framed || home) colors.backdrop else colors.surface
    val shape = RoundedCornerShape(16.dp)
    Box(modifier.fillMaxWidth().background(backdrop, shape).clearAndSetSemantics { contentDescription = label }
        .padding(if (framed) 10.dp else 0.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = if (framed) 264.dp else 560.dp).fillMaxWidth()
            .background(if (home) backdrop else colors.surface, shape).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (surface) {
                StyleSurface.SETTINGS -> {
                    Text(stringResource(R.string.menu_launcher_settings), color = colors.text, style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        SettingsGraphic(SettingsGlyph.HOME, colors.accent.readableOn(colors.surface))
                        Text(stringResource(R.string.settings_home_screen), color = colors.text)
                    }
                }
                StyleSurface.HOME -> {
                    PreviewApp(colors.text, colors.textBackground.takeUnless { it == backdrop })
                    Row(
                        Modifier.fillMaxWidth().background(colors.accentBackground, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_search), null, tint = colors.controlInk(colors.accentBackground))
                        Text(stringResource(R.string.settings_tab_search), color = colors.textOn(colors.accentBackground))
                    }
                }
                StyleSurface.DRAWER -> {
                    val searchFill = lerp(colors.surface, colors.accent, 0.24f)
                    Box(Modifier.fillMaxWidth().background(searchFill, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(stringResource(R.string.drawer_search_hint), color = colors.textOn(searchFill))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f).background(colors.accent, RoundedCornerShape(8.dp)).padding(5.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.drawer_tab_apps), color = colors.textOn(colors.accent))
                        }
                        Box(Modifier.weight(1f).padding(5.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.drawer_tab_work), color = colors.text)
                        }
                    }
                    PreviewApp(colors.text)
                }
                StyleSurface.FOLDER -> {
                    PreviewFolderApps(apps, colors.text)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.folder_default_title), Modifier.weight(1f), color = colors.text)
                        Box(Modifier.size(8.dp).background(colors.controlInk(colors.surface), CircleShape))
                        Box(Modifier.size(8.dp).background(colors.text.copy(alpha = 0.38f), CircleShape))
                        Icon(painterResource(R.drawable.ic_popup_more), null, Modifier.size(20.dp), tint = colors.controlInk(colors.surface))
                    }
                }
                StyleSurface.HOME_SEARCH, StyleSurface.FEED_SEARCH -> {
                    Row(
                        Modifier.fillMaxWidth().background(colors.surface, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val ink = colors.textOn(colors.surface)
                        Icon(painterResource(R.drawable.ic_search), null, tint = ink)
                        Text(stringResource(R.string.drawer_search_hint), color = ink)
                    }
                }
                StyleSurface.POPUP, StyleSurface.FEED, StyleSurface.DRAWER_SEARCH -> Unit
            }
        }
    }
}

@Composable
private fun PreviewFolderApps(apps: List<LauncherApp>, ink: Color) {
    val ownPackage = LocalContext.current.packageName
    val samples = remember(apps, ownPackage) {
        apps.asSequence().filter { it.packageName != ownPackage && it.icon?.constantState != null }.take(3).toList()
    }
    for (row in 0..samples.size / 2) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (column in 0..1) {
                val index = row * 2 + column
                val app = samples.getOrNull(index - 1)
                if (index != 0 && app == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        PreviewAppIcon(app)
                        Text(app?.label ?: stringResource(R.string.app_name), color = ink,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewApp(ink: Color, backing: Color? = null) {
    val labelModifier = if (backing == null) Modifier else Modifier.background(backing, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PreviewAppIcon(null)
        Text(stringResource(R.string.app_name), labelModifier, color = ink)
    }
}

@Composable
private fun PreviewAppIcon(app: LauncherApp?) {
    val icon = remember(app?.icon) { app?.icon?.constantState?.newDrawable()?.mutate() }
    AndroidView(
        factory = { ImageView(it).apply {
            importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
        } },
        modifier = Modifier.size(32.dp),
        update = { if (app == null) it.setImageResource(R.mipmap.ic_launcher_round) else it.setImageDrawable(icon) },
    )
}

@Composable
internal fun StyleRoleGraphic(role: StyleColorRole, ink: Color) {
    when (role) {
        StyleColorRole.TEXT -> Text("Tt", color = ink, fontWeight = FontWeight.Bold)
        StyleColorRole.ACCENT -> SettingsGraphic(SettingsGlyph.STYLE, ink)
        StyleColorRole.SURFACE -> Canvas(Modifier.size(22.dp)) {
            val w = size.width
            val stroke = 2.dp.toPx()
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(ink, Offset(w * x1, w * y1), Offset(w * x2, w * y2), stroke, StrokeCap.Round)
            line(.22f, .12f, .82f, .12f)
            line(.82f, .12f, .82f, .34f)
            line(.82f, .34f, .22f, .34f)
            line(.22f, .34f, .22f, .12f)
            line(.22f, .23f, .12f, .23f)
            line(.12f, .23f, .12f, .48f)
            line(.12f, .48f, .52f, .48f)
            line(.52f, .48f, .52f, .62f)
            line(.44f, .62f, .60f, .62f)
            line(.60f, .62f, .60f, .90f)
            line(.60f, .90f, .44f, .90f)
            line(.44f, .90f, .44f, .62f)
        }
    }
}

internal val StyleColorRole.label: Int get() = when (this) {
    StyleColorRole.SURFACE -> R.string.settings_style_surface
    StyleColorRole.TEXT -> R.string.settings_style_text
    StyleColorRole.ACCENT -> R.string.settings_style_accent
}

private fun Color.readableOn(background: Color, minimum: Int = MIN_STYLE_TEXT_CONTRAST) =
    Color(readableStyleColor(toArgb(), background.toArgb(), minimum))
private fun contrastingInk(background: Color) = Color.Black.readableOn(background)
private fun Int.rgbHex() = String.format(Locale.ROOT, "%06X", this and 0xFFFFFF)
