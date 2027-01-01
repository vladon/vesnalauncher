package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.ui.VesnaPopupMenu
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PopupMenuScreen(onBack: () -> Unit, onColors: () -> Unit, searchTarget: Int?, style: SurfaceStyle) {
    val context = LocalContext.current
    val graph = remember(context) { VesnaApplication.graph(context) }
    val iconPalette = if (style.popupIconPaletteIndex != null) {
        val state by graph.controller.state.collectAsState()
        rememberPopupIconPalette(state.apps, emptySet())
    } else null
    val iconColor = style.popupIconPaletteIndex?.let { iconPalette?.getOrNull(it) }
    val preferences = remember(context) { PopupMenuPreferences(context) }
    var appearance by remember(preferences) { mutableStateOf(preferences.get()) }
    var actions by remember(preferences) { mutableStateOf(preferences.actions()) }
    DisposableEffect(context, preferences) {
        val shared = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == PopupMenuPreferences.CARD_BACKGROUND ||
                key == PopupMenuPreferences.GROUP_SHORTCUTS || key == PopupMenuPreferences.CORNER_RADIUS
            ) appearance = preferences.get()
            if (key == null || key == PopupMenuPreferences.UNINSTALL_HOME ||
                key == PopupMenuPreferences.UNINSTALL_DRAWER || key == PopupMenuPreferences.STORE_HOME ||
                key == PopupMenuPreferences.STORE_DRAWER || key == PopupMenuPreferences.HIDE_DRAWER
            ) actions = preferences.actions()
        }
        shared.registerOnSharedPreferenceChangeListener(listener)
        appearance = preferences.get()
        actions = preferences.actions()
        onDispose { shared.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun change(value: PopupMenuAppearance) {
        preferences.set(value)
        appearance = preferences.get()
    }

    fun changeActions(value: PopupActionVisibility) {
        preferences.setActions(value)
        actions = preferences.actions()
    }

    val wallpaperActive = rememberFolderWallpaperPreview()
    val chrome = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    val appBarColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 1f)
    val density = LocalDensity.current
    val topInset = WindowInsets.safeDrawing.getTop(density).toFloat()
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    var previewBounds by remember { mutableStateOf<Rect?>(null) }
    val previewDescription = stringResource(R.string.settings_style_preview, stringResource(R.string.settings_style_popup))
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().onGloballyPositioned { rootPosition = it.positionInRoot() }.drawBehind {
        drawWallpaperPreviewMask(chrome, wallpaperPreviewOpening(previewBounds, rootPosition, wallpaperActive))
        drawRect(appBarColor, size = Size(size.width, topInset))
    }) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(stringResource(R.string.settings_style_popup), Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.vesnaFocusRing()) {
                            Icon(painterResource(R.drawable.ic_settings_back), stringResource(R.string.settings_style_back))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = appBarColor),
                )
            },
        ) { insets ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                val previewHeight = if (maxHeight < 140.dp) 0.dp else minOf(250.dp, maxOf(70.dp, maxHeight * .40f))
                Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                    Box(
                        Modifier.fillMaxWidth().height(previewHeight).clipToBounds()
                            .background(if (wallpaperActive) Color.Transparent else MaterialTheme.colorScheme.inverseSurface)
                            .onGloballyPositioned { previewBounds = it.boundsInRoot() }
                            .clearAndSetSemantics { contentDescription = previewDescription },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        PopupMenuPreview(appearance, style, Modifier.widthIn(max = 220.dp).fillMaxWidth().fillMaxHeight().padding(top = 14.dp), iconColor = iconColor)
                    }
                    Column(Modifier.fillMaxWidth().background(chrome).weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        SearchTarget(searchTarget == R.string.settings_style_popup) {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.settings_style_colors), style = homePreferenceStyle()) },
                                trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), null) },
                                modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing()
                                    .clickable(role = Role.Button, onClick = onColors),
                            )
                        }
                        SearchTarget(searchTarget == R.string.settings_popup_card_background) {
                            PopupAppearanceSwitch(R.string.settings_popup_card_background, appearance.cardBackground) {
                                change(appearance.copy(cardBackground = it))
                            }
                        }
                        SearchTarget(searchTarget == R.string.settings_popup_group_shortcuts) {
                            PopupAppearanceSwitch(R.string.settings_popup_group_shortcuts, appearance.groupShortcuts) {
                                change(appearance.copy(groupShortcuts = it))
                            }
                        }
                        SearchTarget(searchTarget == R.string.settings_popup_corner_radius) {
                            PopupRadiusControl(appearance.cornerRadiusDp) { change(appearance.copy(cornerRadiusDp = it)) }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.weight(1f))
                            Text(stringResource(R.string.settings_popup_home), Modifier.width(72.dp).semantics { heading() }, textAlign = TextAlign.Center)
                            Text(stringResource(R.string.settings_popup_drawer), Modifier.width(72.dp).semantics { heading() }, textAlign = TextAlign.Center)
                        }
                        SearchTarget(searchTarget == R.string.menu_uninstall) {
                            PopupActionRow(R.string.menu_uninstall, R.drawable.ic_folder_delete, actions.uninstallHome, actions.uninstallDrawer,
                                onHome = { changeActions(actions.copy(uninstallHome = it)) },
                                onDrawer = { changeActions(actions.copy(uninstallDrawer = it)) })
                        }
                        SearchTarget(searchTarget == R.string.menu_play_store) {
                            PopupActionRow(R.string.menu_play_store, R.drawable.ic_popup_store, actions.storeHome, actions.storeDrawer,
                                onHome = { changeActions(actions.copy(storeHome = it)) },
                                onDrawer = { changeActions(actions.copy(storeDrawer = it)) })
                        }
                        SearchTarget(searchTarget == R.string.menu_hide_drawer) {
                            PopupActionRow(R.string.menu_hide_drawer, R.drawable.ic_popup_hide, null, actions.hideDrawer,
                                onHome = null, onDrawer = { changeActions(actions.copy(hideDrawer = it)) })
                        }
                        Text(stringResource(R.string.settings_popup_work_limit), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PopupActionRow(
    @StringRes label: Int,
    @androidx.annotation.DrawableRes icon: Int,
    home: Boolean?,
    drawer: Boolean,
    onHome: ((Boolean) -> Unit)?,
    onDrawer: (Boolean) -> Unit,
) {
    val actionLabel = stringResource(label)
    val homeLabel = stringResource(R.string.settings_popup_home)
    val drawerLabel = stringResource(R.string.settings_popup_drawer)
    val homeDescription = stringResource(R.string.settings_popup_action_description, actionLabel, homeLabel)
    val drawerDescription = stringResource(R.string.settings_popup_action_description, actionLabel, drawerLabel)
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
        Text(actionLabel, Modifier.weight(1f).padding(horizontal = 16.dp), style = homePreferenceStyle())
        Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
            if (home != null && onHome != null) {
                Box(Modifier.size(48.dp).vesnaFocusRing()
                    .toggleable(value = home, role = Role.Checkbox, onValueChange = onHome)
                    .semantics { contentDescription = homeDescription },
                    contentAlignment = Alignment.Center) {
                    Checkbox(checked = home, onCheckedChange = null)
                }
            }
        }
        Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(48.dp).vesnaFocusRing()
                .toggleable(value = drawer, role = Role.Checkbox, onValueChange = onDrawer)
                .semantics { contentDescription = drawerDescription },
                contentAlignment = Alignment.Center) {
                Checkbox(checked = drawer, onCheckedChange = null)
            }
        }
    }
}

@Composable
internal fun PopupMenuPreview(
    appearance: PopupMenuAppearance,
    styleKey: Any,
    modifier: Modifier = Modifier,
    iconColor: Int? = null,
    previewStyle: SurfaceStyle? = null,
    palette: LauncherPalette? = null,
    dark: Boolean? = null,
) {
    val direction = LocalLayoutDirection.current
    key(appearance, styleKey, direction, MaterialTheme.colorScheme, iconColor, previewStyle, palette, dark) {
        AndroidView(
            factory = { viewContext ->
                FrameLayout(viewContext).apply {
                    tag = "popup-menu-preview"
                    layoutDirection = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    val card = VesnaPopupMenu(this, appMenu = true).preview(appearance, iconColor, previewStyle, palette, dark)
                    addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        (320 * resources.displayMetrics.density).roundToInt(), Gravity.TOP))
                }
            },
            modifier = modifier,
        )
    }
}

@Composable
private fun PopupAppearanceSwitch(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label), style = homePreferenceStyle()) },
        trailingContent = { Switch(checked, onCheckedChange = null) },
        modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing(radius = 12.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PopupRadiusControl(radius: Int, onChange: (Int) -> Unit) {
    val title = stringResource(R.string.settings_popup_corner_radius)
    val value = stringResource(R.string.settings_popup_radius_value, radius)
    val colors = MaterialTheme.colorScheme
    @Composable
    fun Step(plus: Boolean) {
        val label = stringResource(if (plus) R.string.settings_popup_radius_increase else R.string.settings_popup_radius_decrease)
        val enabled = if (plus) radius < 28 else radius > 0
        IconButton(onClick = { onChange(radius + if (plus) 1 else -1) }, enabled = enabled,
            modifier = Modifier.vesnaFocusRing().semantics { contentDescription = label }) {
            Canvas(Modifier.size(24.dp)) {
                drawCircle(if (enabled) colors.primary else colors.outlineVariant)
                val ink = if (enabled) colors.onPrimary else colors.onSurfaceVariant
                drawLine(ink, Offset(size.width * .25f, center.y), Offset(size.width * .75f, center.y), 2.dp.toPx(), StrokeCap.Round)
                if (plus) drawLine(ink, Offset(center.x, size.height * .25f), Offset(center.x, size.height * .75f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
    @Composable
    fun RadiusSlider(modifier: Modifier) {
        Slider(
            value = radius.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(0, 28)) },
            valueRange = 0f..28f,
            steps = 27,
            thumb = { Box(Modifier.size(20.dp).background(colors.primary, CircleShape)) },
            track = { state ->
                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                    val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                    val end = size.width - start
                    drawLine(colors.outlineVariant, Offset(start, center.y), Offset(end, center.y), size.height, StrokeCap.Round)
                    val amount = state.value / 28f
                    if (amount > 0f) drawLine(colors.primary, Offset(start, center.y),
                        Offset(start + (end - start) * amount, center.y), size.height, StrokeCap.Round)
                }
            },
            modifier = modifier.heightIn(min = 48.dp).vesnaFocusRing().clearAndSetSemantics {
                contentDescription = title
                stateDescription = value
                progressBarRangeInfo = ProgressBarRangeInfo(radius.toFloat(), 0f..28f, 27)
                setProgress { target ->
                    if (target.isNaN()) false else {
                        val next = target.coerceIn(0f, 28f).roundToInt()
                        if (next == radius) false else { onChange(next); true }
                    }
                }
            },
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = homePreferenceStyle())
            Text(value, style = homePreferenceStyle())
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 144.dp) {
                Column(Modifier.fillMaxWidth()) {
                    RadiusSlider(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Step(false); Step(true) }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Step(false)
                    RadiusSlider(Modifier.weight(1f))
                    Step(true)
                }
            }
        }
    }
}
