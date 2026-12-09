package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.feedSuggestionColumns
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import dev.vladon.vesna.launcher.ui.vesnaSliderSemantics
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

private data class FeedSettingsState(
    val showBeforeFirstPage: Boolean,
    val edgeSwipe: Boolean,
    val showFrequentApps: Boolean,
    val frequentAppRows: Int,
    val showFrequentShortcuts: Boolean,
    val suggestedShortcutRows: Int,
    val showKeyboardOnOpen: Boolean,
)

private fun FeedPreferences.settingsState() = FeedSettingsState(
    showBeforeFirstPage = showBeforeFirstPage,
    edgeSwipe = edgeSwipe,
    showFrequentApps = showFrequentApps,
    frequentAppRows = frequentAppRows,
    showFrequentShortcuts = showFrequentShortcuts,
    suggestedShortcutRows = suggestedShortcutRows,
    showKeyboardOnOpen = showKeyboardOnOpen,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedSettingsScreen(
    preferences: FeedPreferences,
    onBack: () -> Unit,
    onOpenColors: () -> Unit,
    onOpenSearchStyle: () -> Unit,
    searchTarget: Int? = null,
) {
    var state by remember(preferences) { mutableStateOf(preferences.settingsState()) }
    var appRowsDialog by rememberSaveable(preferences) { mutableStateOf(false) }
    var draftAppRows by rememberSaveable(preferences) { mutableIntStateOf(state.frequentAppRows) }
    var appRowsTargetHandled by rememberSaveable(preferences, searchTarget) { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable(preferences) { mutableStateOf(searchTarget == R.string.feed_settings_edge_swipe) }
    LaunchedEffect(searchTarget) { if (searchTarget == R.string.feed_settings_edge_swipe) advancedExpanded = true }
    LaunchedEffect(preferences, searchTarget) {
        if (searchTarget == R.string.feed_settings_frequent_app_rows && !appRowsTargetHandled) {
            if (!appRowsDialog) {
                draftAppRows = preferences.frequentAppRows
                appRowsDialog = true
            }
            appRowsTargetHandled = true
        }
    }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            state = preferences.settingsState()
        }
        preferences.values.registerOnSharedPreferenceChangeListener(listener)
        state = preferences.settingsState()
        onDispose { preferences.values.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val context = LocalContext.current
    val surfacePreferences = remember(context) { SurfaceStylePreferences(context) }
    val surfaceValues = remember(context) { context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE) }
    var feedSearchEnabled by remember(surfacePreferences) { mutableStateOf(surfacePreferences.feedSearchEnabled) }
    DisposableEffect(surfacePreferences, surfaceValues) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == SurfaceStylePreferences.FEED_SEARCH_ENABLED) {
                feedSearchEnabled = surfacePreferences.feedSearchEnabled
            }
        }
        surfaceValues.registerOnSharedPreferenceChangeListener(listener)
        feedSearchEnabled = surfacePreferences.feedSearchEnabled
        onDispose { surfaceValues.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun change(update: FeedPreferences.() -> Unit) {
        preferences.update()
        state = preferences.settingsState()
    }

    BackHandler(enabled = !appRowsDialog, onBack = onBack)
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var feedViewportWidthPx by remember { mutableIntStateOf(0) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val feedScrollState = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
        val pageTitle = stringResource(R.string.feed_settings_page_title)
        val expandedTitleStyle = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 34.sp)
        val collapsedTitleStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium)
        val textMeasurer = rememberTextMeasurer()
        val expandedTitleHeight = with(density) {
            textMeasurer.measure(
                text = pageTitle,
                style = expandedTitleStyle,
                layoutDirection = layoutDirection,
                constraints = Constraints(maxWidth = (maxWidth - 40.dp).coerceAtLeast(1.dp).roundToPx()),
            ).size.height.toDp()
        }
        val collapsedTitleHeight = with(density) {
            textMeasurer.measure(
                text = pageTitle,
                style = collapsedTitleStyle,
                layoutDirection = layoutDirection,
                constraints = Constraints(maxWidth = (maxWidth - 96.dp).coerceAtLeast(1.dp).roundToPx()),
            ).size.height.toDp()
        }
        val collapsedHeight = maxOf(64.dp, collapsedTitleHeight + 16.dp)
        val expandedHeight = maxOf(152.dp, collapsedHeight + expandedTitleHeight + 32.dp)
        Scaffold(
            modifier = Modifier.fillMaxSize().onSizeChanged { feedViewportWidthPx = it.width }.nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                LargeTopAppBar(
                    title = {
                        Text(
                            pageTitle,
                            Modifier.padding(start = 8.dp).semantics { heading() },
                            style = if (scrollBehavior.state.collapsedFraction > .5f) collapsedTitleStyle else expandedTitleStyle,
                        )
                    },
                    navigationIcon = {
                        val backLabel = stringResource(R.string.feed_settings_back)
                        IconButton(onClick = onBack, modifier = Modifier.offset(x = 8.dp).vesnaFocusRing().clearAndSetSemantics { contentDescription = backLabel; role = Role.Button; onClick { onBack(); true } }) {
                            Icon(painterResource(R.drawable.ic_settings_back), contentDescription = null)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
                    expandedHeight = expandedHeight,
                    collapsedHeight = collapsedHeight,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxSize()
                        .verticalScroll(feedScrollState).padding(horizontal = 8.dp),
                ) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 28.dp)) {
                        Text(stringResource(R.string.feed_settings_intro_title), Modifier.semantics { heading() }, style = feedPreferenceStyle())
                        Text(
                            stringResource(R.string.feed_settings_intro_detail),
                            style = feedDetailStyle(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FeedSettingsSection(R.string.feed_settings_section_opening)
                    SearchTarget(searchTarget == R.string.feed_settings_before_first) {
                        FeedToggle(R.string.feed_settings_before_first, R.string.feed_settings_before_first_detail, state.showBeforeFirstPage) { value ->
                            change { showBeforeFirstPage = value }
                        }
                    }
                    val colorsTitle = stringResource(R.string.settings_style_colors)
                    ListItem(
                        headlineContent = { Text(colorsTitle, style = feedPreferenceStyle()) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing(radius = 12.dp)
                            .clearAndSetSemantics { contentDescription = colorsTitle; role = Role.Button; onClick { onOpenColors(); true } }
                            .clickable(role = Role.Button, onClick = onOpenColors),
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                    FeedSettingsSection(R.string.feed_settings_section_suggestions, divider = true)
                    SearchTarget(searchTarget == R.string.feed_settings_frequent_apps || searchTarget == R.string.feed_settings_frequent_app_rows) {
                        val appsTitle = stringResource(R.string.feed_settings_frequent_apps)
                        val appsDetail = stringResource(R.string.feed_settings_frequent_apps_detail)
                        val options = stringResource(R.string.feed_settings_frequent_apps_options)
                        val openOptions = { draftAppRows = state.frequentAppRows; appRowsDialog = true }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 16.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier.weight(1f).clearAndSetSemantics { }.focusProperties { canFocus = false }
                                    .clickable { change { showFrequentApps = !state.showFrequentApps } }
                                    .padding(vertical = 12.dp),
                            ) {
                                Text(appsTitle, style = feedPreferenceStyle())
                                Text(appsDetail, style = feedDetailStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(
                                onClick = openOptions,
                                modifier = Modifier.vesnaFocusRing().clearAndSetSemantics { contentDescription = options; role = Role.Button; onClick { openOptions(); true } },
                            ) {
                                SettingsGraphic(SettingsGlyph.SETTINGS, MaterialTheme.colorScheme.onSurface)
                            }
                            Box(
                                Modifier.width(52.dp).heightIn(min = 48.dp).vesnaFocusRing()
                                    .toggleable(value = state.showFrequentApps, role = Role.Switch) { value -> change { showFrequentApps = value } }
                                    .clearAndSetSemantics { contentDescription = "$appsTitle. $appsDetail" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Switch(
                                    checked = state.showFrequentApps,
                                    onCheckedChange = null,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.primaryContainer,
                                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            }
                        }
                    }
                    SearchTarget(searchTarget == R.string.feed_settings_frequent_shortcuts) {
                        FeedToggle(R.string.feed_settings_frequent_shortcuts, R.string.feed_settings_frequent_shortcuts_detail, state.showFrequentShortcuts) { value ->
                            change { showFrequentShortcuts = value }
                        }
                    }
                    FeedShortcutRowsSearchTarget(highlighted = searchTarget == R.string.feed_settings_suggested_rows, value = state.suggestedShortcutRows, currentValue = { state.suggestedShortcutRows }, scrollState = feedScrollState) { value -> change { suggestedShortcutRows = value } }
                    SearchTarget(searchTarget == R.string.feed_settings_keyboard) {
                        FeedToggle(R.string.feed_settings_keyboard, R.string.feed_settings_keyboard_detail, state.showKeyboardOnOpen, displayTitle = R.string.feed_settings_keyboard_label, enabled = feedSearchEnabled) { value ->
                            change { showKeyboardOnOpen = value }
                        }
                    }
                    SearchTarget(searchTarget == R.string.feed_settings_search_style) {
                        val styleTitle = stringResource(R.string.feed_settings_search_style)
                        val styleDetail = stringResource(R.string.feed_settings_search_style_detail)
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.feed_settings_search_bar_label), style = feedPreferenceStyle()) },
                            supportingContent = { Text(styleDetail, style = feedDetailStyle()) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp)
                                .clearAndSetSemantics { contentDescription = "$styleTitle. $styleDetail"; role = Role.Button; onClick { onOpenSearchStyle(); true } }
                                .clickable(role = Role.Button, onClick = onOpenSearchStyle),
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(128.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
                    }
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(if (advancedExpanded) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
                    ) {
                        val advancedTitle = stringResource(R.string.feed_settings_advanced)
                        val expandedState = stringResource(if (advancedExpanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
                        ListItem(
                            headlineContent = { Text(advancedTitle, style = feedPreferenceStyle()) },
                            trailingContent = {
                                Icon(painterResource(R.drawable.ic_settings_forward), contentDescription = null, modifier = Modifier.rotate(if (advancedExpanded) -90f else 90f))
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing(radius = 12.dp)
                                .clearAndSetSemantics { contentDescription = advancedTitle; stateDescription = expandedState; role = Role.Button; onClick { advancedExpanded = !advancedExpanded; true } }
                                .clickable(role = Role.Button) { advancedExpanded = !advancedExpanded },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                        if (advancedExpanded) {
                            SearchTarget(searchTarget == R.string.feed_settings_edge_swipe) {
                                FeedToggle(R.string.feed_settings_edge_swipe, R.string.feed_settings_edge_swipe_detail, state.edgeSwipe) { value ->
                                    change { edgeSwipe = value }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (appRowsDialog) {
        AlertDialog(
            onDismissRequest = { appRowsDialog = false },
            title = {
                CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides layoutDirection) {
                    Text(stringResource(R.string.feed_settings_frequent_apps_options))
                }
            },
            text = {
                CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides layoutDirection) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        SearchTarget(searchTarget == R.string.feed_settings_frequent_app_rows) {
                            FeedRowsStepper(
                                label = R.string.feed_settings_frequent_app_rows,
                                value = draftAppRows,
                                decreaseLabel = R.string.feed_settings_decrease_app_rows,
                                increaseLabel = R.string.feed_settings_increase_app_rows,
                            ) { draftAppRows = it }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.feed_settings_preview_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (feedViewportWidthPx > 0) FeedAppRowsPreview(draftAppRows, feedSuggestionColumns(feedViewportWidthPx, density.density, density.density * density.fontScale))
                    }
                }
            },
            confirmButton = {
                CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides layoutDirection) {
                    val label = stringResource(R.string.drawer_groups_ok)
                    val confirm = { change { frequentAppRows = draftAppRows }; appRowsDialog = false }
                    TextButton(onClick = confirm, modifier = Modifier.vesnaFocusRing().clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { confirm(); true } }) {
                        Text(label)
                    }
                }
            },
            dismissButton = {
                CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides layoutDirection) {
                    val label = stringResource(R.string.drawer_groups_cancel)
                    val dismiss = { appRowsDialog = false }
                    TextButton(onClick = dismiss, modifier = Modifier.vesnaFocusRing().clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { dismiss(); true } }) {
                        Text(label)
                    }
                }
            },
        )
    }
}

@Composable
private fun feedPreferenceStyle() = homePreferenceStyle().copy(
    fontFamily = FontFamily.SansSerif,
    letterSpacing = 0.sp,
)

@Composable
private fun feedDetailStyle() = MaterialTheme.typography.bodyMedium.copy(
    fontFamily = FontFamily.SansSerif,
    letterSpacing = 0.sp,
    lineHeight = 14.sp,
)

@Composable
private fun FeedSettingsSection(@StringRes label: Int, divider: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        if (divider) {
            Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(128.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
            }
        }
        Text(
            stringResource(label),
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.sp,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun FeedToggle(
    @StringRes title: Int,
    @StringRes detail: Int?,
    checked: Boolean,
    modifier: Modifier = Modifier,
    @StringRes displayTitle: Int? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val label = stringResource(title)
    val detailText = if (detail != null) stringResource(detail) else null
    val description = if (detailText != null) "$label. $detailText" else label
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .clearAndSetSemantics { contentDescription = description }
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(displayTitle ?: title), style = feedPreferenceStyle(), color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
            if (detailText != null) {
                Text(detailText, style = feedDetailStyle(), color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f))
            }
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primaryContainer,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedShortcutRowsSlider(value: Int, currentValue: () -> Int, initialRevealFinished: Boolean, scrollState: ScrollState, onChange: (Int) -> Unit) {
    val title = stringResource(R.string.feed_settings_suggested_rows)
    val rows = pluralStringResource(R.plurals.feed_settings_rows, value, value)
    val colors = MaterialTheme.colorScheme
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val trackRequester = remember { BringIntoViewRequester() }
    var trackFocused by remember { mutableStateOf(false) }
    var headerHeight by remember { mutableIntStateOf(0) }
    LaunchedEffect(trackFocused, headerHeight, initialRevealFinished, scrollState) {
        if (trackFocused && headerHeight > 0 && initialRevealFinished) {
            snapshotFlow { scrollState.isScrollInProgress }.first { !it }
            trackRequester.bringIntoView()
        }
    }

    @Composable
    fun Track(modifier: Modifier) {
        Slider(
            value = value.toFloat(),
            onValueChange = {
                val next = it.roundToInt().coerceIn(1, 3)
                if (next != currentValue()) onChange(next)
            },
            valueRange = 1f..3f,
            steps = 1,
            modifier = modifier.heightIn(min = 48.dp).vesnaFocusRing()
                .bringIntoViewRequester(trackRequester).onFocusChanged { trackFocused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false else {
                        val delta = when (event.key) {
                            Key.DirectionUp -> 1
                            Key.DirectionDown -> -1
                            Key.DirectionRight -> if (isRtl) -1 else 1
                            Key.DirectionLeft -> if (isRtl) 1 else -1
                            else -> 0
                        }
                        if (delta == 0) false else {
                            val current = currentValue()
                            val next = (current + delta).coerceIn(1, 3)
                            if (next != current) onChange(next)
                            true
                        }
                    }
                }.vesnaSliderSemantics(enabled = true) {
                    contentDescription = title
                    stateDescription = rows
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 1f..3f, 1)
                    setProgress { requested ->
                        if (requested.isNaN()) false else {
                            val next = requested.coerceIn(1f, 3f).roundToInt()
                            if (next == currentValue()) false else {
                                onChange(next)
                                true
                            }
                        }
                    }
                },
            thumb = { Box(Modifier.size(20.dp).background(colors.primary, CircleShape)) },
            track = {
                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                    val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                    val end = if (layoutDirection == LayoutDirection.Rtl) 0f else size.width
                    val y = size.height / 2f
                    drawLine(colors.outlineVariant, Offset(start, y), Offset(end, y), size.height, StrokeCap.Round)
                    val activeEnd = start + (end - start) * ((value - 1) / 2f).coerceIn(0f, 1f)
                    drawLine(colors.primary, Offset(start, y), Offset(activeEnd, y), size.height, StrokeCap.Round)
                }
            },
        )
    }

    @Composable
    fun Step(increase: Boolean) {
        val enabled = if (increase) value < 3 else value > 1
        val label = stringResource(if (increase) R.string.feed_settings_increase_shortcut_rows else R.string.feed_settings_decrease_shortcut_rows)
        val action = {
            val current = currentValue()
            val next = (current + if (increase) 1 else -1).coerceIn(1, 3)
            if (next != current) onChange(next)
        }
        IconButton(
            onClick = action,
            enabled = enabled,
            modifier = Modifier.vesnaFocusRing().clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (enabled) onClick { action(); true } else disabled()
            },
        ) {
            Canvas(Modifier.size(20.dp)) {
                drawCircle(if (enabled) colors.primary else colors.outlineVariant)
                val lineColor = if (enabled) colors.onPrimary else colors.onSurfaceVariant
                val stroke = 2.dp.toPx()
                drawLine(lineColor, Offset(size.width * .25f, center.y), Offset(size.width * .75f, center.y), stroke, StrokeCap.Round)
                if (increase) drawLine(lineColor, Offset(center.x, size.height * .25f), Offset(center.x, size.height * .75f), stroke, StrokeCap.Round)
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp).onSizeChanged { headerHeight = it.height }) {
            if (maxWidth < 240.dp || LocalDensity.current.fontScale >= 1.4f) {
                Column(Modifier.fillMaxWidth()) {
                    Text(title, Modifier.fillMaxWidth(), style = feedPreferenceStyle())
                    Text(rows, Modifier.align(Alignment.End), style = feedPreferenceStyle().copy(fontFamily = FontFamily.Monospace))
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = feedPreferenceStyle())
                    Text(rows, style = feedPreferenceStyle().copy(fontFamily = FontFamily.Monospace))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 144.dp) {
                Column(Modifier.fillMaxWidth()) {
                    Track(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Step(false)
                        Step(true)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Step(false)
                    Track(Modifier.weight(1f))
                    Step(true)
                }
            }
        }
    }
}

@Composable
private fun FeedShortcutRowsSearchTarget(
    highlighted: Boolean,
    value: Int,
    currentValue: () -> Int,
    scrollState: ScrollState,
    onChange: (Int) -> Unit,
) {
    if (!highlighted) {
        FeedShortcutRowsSlider(value, currentValue, true, scrollState, onChange)
        return
    }

    val requester = remember { BringIntoViewRequester() }
    var placed by remember { mutableStateOf(false) }
    var revealed by rememberSaveable { mutableStateOf(false) }
    var revealFinished by remember { mutableStateOf(revealed) }
    // Save only successful reveals; unblock the focused track when the request completes or is canceled.
    LaunchedEffect(Unit) {
        if (!revealed) {
            snapshotFlow { placed }.first { it }
            try {
                requester.bringIntoView()
                revealed = true
            } finally {
                revealFinished = true
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester).onPlaced { placed = true },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Column {
            Text(
                stringResource(R.string.settings_search_match),
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                style = MaterialTheme.typography.labelMedium,
            )
            FeedShortcutRowsSlider(value, currentValue, revealFinished, scrollState, onChange)
        }
    }
}

@Composable
private fun FeedRowsStepper(
    @StringRes label: Int,
    value: Int,
    @StringRes decreaseLabel: Int,
    @StringRes increaseLabel: Int,
    onChange: (Int) -> Unit,
) {
    val rows = pluralStringResource(R.plurals.feed_settings_rows, value, value)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(label), style = homePreferenceStyle())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val decrease = stringResource(decreaseLabel)
            IconButton(
                onClick = { onChange(value - 1) },
                enabled = value > 1,
                modifier = Modifier.vesnaFocusRing().clearAndSetSemantics { contentDescription = decrease; role = Role.Button; if (value > 1) onClick { onChange(value - 1); true } else disabled() },
            ) { Text("−", Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleLarge) }
            Text(rows, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            val increase = stringResource(increaseLabel)
            IconButton(
                onClick = { onChange(value + 1) },
                enabled = value < 3,
                modifier = Modifier.vesnaFocusRing().clearAndSetSemantics { contentDescription = increase; role = Role.Button; if (value < 3) onClick { onChange(value + 1); true } else disabled() },
            ) { Text("+", Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleLarge) }
        }
    }
}

@Composable
private fun FeedAppRowsPreview(rows: Int, columns: Int) {
    val rowText = pluralStringResource(R.plurals.feed_settings_rows, rows, rows)
    val columnText = pluralStringResource(R.plurals.feed_settings_columns, columns, columns)
    val description = stringResource(R.string.feed_settings_preview_description, rowText, columnText)
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(rows) {
            Row(Modifier.fillMaxWidth()) {
                repeat(columns) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape))
                    }
                }
            }
        }
    }
}
