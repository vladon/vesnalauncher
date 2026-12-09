package dev.vladon.vesna.launcher.ui

import android.os.Build
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.systemGestureIcon
import dev.vladon.vesna.launcher.workspace.FolderAction

@Composable
internal fun IconSwipeEditorRow(target: AppKey?, apps: List<LauncherApp>, labelRes: Int, enabled: Boolean, unavailable: Boolean, onClear: () -> Unit, onClick: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val actionLabel = stringResource(labelRes)
    val clearDescription = stringResource(R.string.gesture_legacy_clear_label, actionLabel)
    val label = when {
        unavailable -> stringResource(R.string.gesture_legacy_unavailable)
        target == null -> stringResource(R.string.icon_swipe_none)
        else -> apps.firstOrNull { it.key == target }?.accessibilityLabel
            ?: stringResource(R.string.folder_action_unavailable)
    }
    val accentColor = FolderShortcutAccent
    Column(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).vesnaFocusRing(radius = 4.dp)
            .clickable(enabled = enabled, role = Role.Button) {
                keyboard?.hide()
                onClick()
            }.padding(vertical = 8.dp),
    ) {
        Text(actionLabel, color = FolderShortcutAccent, style = FolderShortcutCaptionStyle)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), color = FolderShortcutText, style = FolderShortcutValueStyle)
            if (unavailable) {
                TextButton(
                    onClick = onClear,
                    enabled = enabled,
                    modifier = Modifier.vesnaFocusRing().semantics { contentDescription = clearDescription },
                ) {
                    Text(stringResource(R.string.gesture_legacy_clear))
                }
            }
            Canvas(Modifier.size(12.dp)) {
                val path = Path().apply {
                    moveTo(0f, size.height * 0.25f)
                    lineTo(size.width, size.height * 0.25f)
                    lineTo(size.width / 2f, size.height * 0.75f)
                    close()
                }
                drawPath(path, color = accentColor)
            }
        }
        if (!unavailable && target != null) {
            Text(
                stringResource(R.string.icon_swipe_work_backup_notice),
                color = FolderShortcutSecondary,
                style = FolderShortcutCaptionStyle,
            )
        }
    }
}

private val PickerAccent: Color @Composable get() = MaterialTheme.colorScheme.primary
private val PickerText: Color @Composable get() = MaterialTheme.colorScheme.onSurface
private val PickerIconBackground: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer

@Composable
internal fun IconSwipePickerDialog(
    apps: List<LauncherApp>,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (AppKey?) -> Unit,
    onDismiss: () -> Unit,
    showApps: Boolean,
    onShowAppsChange: (Boolean) -> Unit,
    titleRes: Int = R.string.icon_swipe_up,
    extraChoices: List<Pair<FolderAction, () -> Unit>> = emptyList(),
    shortcuts: List<LauncherApp>? = null,
    showShortcuts: Boolean = false,
    onShowShortcutsChange: (Boolean) -> Unit = {},
    shortcutsLoading: Boolean = false,
    shortcutsUnavailable: Boolean = false,
    workShortcutsRestricted: Boolean = false,
    shortcutParents: List<LauncherApp>? = null,
    gestureMode: Boolean = false,
    workAppsRestricted: Boolean = false,
) {
    val filtered = if (showApps) {
        remember(apps, query) {
            val needle = query.trim()
            apps.filter {
                it.key.shortcutId == null && it.key.legacyId == null && it.key.userSerial >= 0L &&
                    (needle.isEmpty() || it.label.contains(needle, ignoreCase = true) ||
                        it.accessibilityLabel.contains(needle, ignoreCase = true))
            }.distinctBy { it.key }
        }
    } else emptyList()
    val shortcutGroups = remember(apps, shortcuts, shortcutParents) {
        shortcuts.orEmpty().filter {
            !it.key.shortcutId.isNullOrBlank() && it.key.legacyId == null && it.key.userSerial >= 0L
        }.groupBy { it.key.packageName to it.key.userSerial }.mapNotNull { (key, entries) ->
            val parent = (shortcutParents ?: apps).firstOrNull {
                it.key.packageName == key.first && it.key.userSerial == key.second &&
                    it.key.shortcutId == null && it.key.legacyId == null
            }
            parent?.let { key to (it to entries.distinctBy { entry -> entry.key.shortcutId }) }
        }
    }
    val expandedGroups = remember { mutableStateMapOf<Pair<String, Long>, Boolean>() }
    var gestureExpandedGroups by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val orderedChoices = remember(extraChoices, gestureMode) {
        extraChoices.sortedBy { if (gestureMode) gesturePickerActionOrder(it.first) else iconSwipeActionOrder(it.first) }
    }
    val focusRequester = remember { FocusRequester() }
    val actionListState = rememberLazyListState()
    val appListState = rememberLazyListState()
    val clearLabel = stringResource(R.string.drawer_clear_search)
    val pickerTitle = stringResource(titleRes)
    val locale = LocalConfiguration.current.locales[0]
    val horizontalInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val headerColor = PickerAccent
    val headerForeground = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, windowTitle = pickerTitle),
    ) {
        val keyboard = LocalSoftwareKeyboardController.current
        val window = (LocalView.current.parent as DialogWindowProvider).window
        LaunchedEffect(window) {
            window.setSoftInputMode(
                (window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE.inv()) or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
            )
        }
        SideEffect {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = headerColor.luminance() > .5f
                isAppearanceLightNavigationBars = surfaceColor.luminance() > .5f
            }
            if (Build.VERSION.SDK_INT >= 29) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
        }
        Column(Modifier.fillMaxSize().background(surfaceColor).imePadding()) {
            Row(
                Modifier.fillMaxWidth().background(PickerAccent).statusBarsPadding()
                    .windowInsetsPadding(horizontalInsets).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val closeLabel = stringResource(R.string.icon_swipe_close)
                IconButton(
                    onClick = { keyboard?.hide(); onDismiss() },
                    modifier = Modifier.padding(start = 4.dp).vesnaFocusRing()
                        .semantics { contentDescription = closeLabel },
                ) {
                    Canvas(Modifier.size(24.dp)) {
                        val inset = size.width * .22f
                        val stroke = 2.dp.toPx()
                        drawLine(headerForeground, Offset(inset, inset), Offset(size.width - inset, size.height - inset), stroke)
                        drawLine(headerForeground, Offset(size.width - inset, inset), Offset(inset, size.height - inset), stroke)
                    }
                }
                Text(
                    if (gestureMode) pickerTitle else stringResource(R.string.icon_swipe_choose_action),
                    modifier = Modifier.weight(1f).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                        .semantics { heading() },
                    color = headerForeground,
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            val selectedTab = if (showShortcuts) 2 else if (showApps) 1 else 0
            TabRow(
                selectedTabIndex = selectedTab,
                modifier = Modifier.fillMaxWidth().background(PickerAccent).windowInsetsPadding(horizontalInsets),
                containerColor = PickerAccent,
                contentColor = headerForeground,
                indicator = { positions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[selectedTab]),
                        height = 2.dp,
                        color = headerForeground,
                    )
                },
                divider = {},
            ) {
                Tab(
                    selected = !showApps && !showShortcuts,
                    onClick = { keyboard?.hide(); onShowShortcutsChange(false); onShowAppsChange(false) },
                    selectedContentColor = headerForeground,
                    unselectedContentColor = headerForeground,
                    modifier = Modifier.vesnaFocusRing(),
                ) {
                    Text(
                        stringResource(R.string.icon_swipe_tab_actions).uppercase(locale),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
                Tab(
                    selected = showApps && !showShortcuts,
                    onClick = { onShowShortcutsChange(false); onShowAppsChange(true) },
                    selectedContentColor = headerForeground,
                    unselectedContentColor = headerForeground,
                    modifier = Modifier.vesnaFocusRing(),
                ) {
                    Text(
                        stringResource(R.string.drawer_tab_apps).uppercase(locale),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
                if (shortcuts != null) {
                    Tab(
                        selected = showShortcuts,
                        onClick = { onShowAppsChange(false); onShowShortcutsChange(true) },
                        selectedContentColor = headerForeground,
                        unselectedContentColor = headerForeground,
                        modifier = Modifier.vesnaFocusRing(),
                    ) {
                        Text(
                            stringResource(R.string.icon_swipe_tab_shortcuts).uppercase(locale),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            if (showApps && !showShortcuts && !gestureMode) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth().windowInsetsPadding(horizontalInsets)
                        .padding(horizontal = 16.dp).focusRequester(focusRequester),
                    label = { Text(stringResource(R.string.search_bar_hint)) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            var clearFocused by remember { mutableStateOf(false) }
                            val clearAction = {
                                if (clearFocused) focusRequester.requestFocus()
                                onQueryChange("")
                            }
                            IconButton(
                                onClick = clearAction,
                                modifier = Modifier.vesnaFocusRing()
                                    .onFocusChanged { clearFocused = it.isFocused }
                                    .clearAndSetSemantics {
                                        contentDescription = clearLabel
                                        role = Role.Button
                                        onClick { clearAction(); true }
                                    },
                            ) {
                                Icon(painterResource(R.drawable.ic_clear_search), contentDescription = null)
                            }
                        }
                    } else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = PickerText,
                        unfocusedTextColor = PickerText,
                        focusedBorderColor = PickerAccent,
                        unfocusedBorderColor = PickerText,
                        focusedLabelColor = PickerAccent,
                        unfocusedLabelColor = PickerText,
                        focusedTrailingIconColor = PickerText,
                        unfocusedTrailingIconColor = PickerText,
                        cursorColor = PickerAccent,
                    ),
                    singleLine = true,
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .windowInsetsPadding(horizontalInsets).navigationBarsPadding(),
                state = if (showApps || showShortcuts) appListState else actionListState,
            ) {
                if (!showApps && !showShortcuts) {
                    item {
                        IconSwipeActionRow(stringResource(R.string.icon_swipe_none), null) {
                            keyboard?.hide()
                            onSelect(null)
                        }
                    }
                    items(orderedChoices, key = { it.first.toString() }) { (action, callback) ->
                        val label = when (action) {
                            is FolderAction.Global -> when (action.action) {
                                GestureAction.OPEN_DRAWER -> stringResource(R.string.icon_swipe_action_drawer)
                                GestureAction.OPEN_SEARCH -> stringResource(R.string.icon_swipe_action_search)
                                GestureAction.OPEN_SETTINGS -> stringResource(R.string.icon_swipe_action_settings)
                                else -> folderActionLabel(action, apps)
                            }
                            else -> folderActionLabel(action, apps)
                        }
                        IconSwipeActionRow(label, action) { keyboard?.hide(); callback() }
                    }
                } else if (showShortcuts) {
                    if (workShortcutsRestricted) {
                        item {
                            Text(
                                stringResource(R.string.icon_swipe_work_shortcuts_restricted),
                                Modifier.padding(20.dp),
                                color = PickerText,
                            )
                        }
                    }
                    if (shortcutGroups.isEmpty()) {
                        item {
                            Text(
                                stringResource(
                                    when {
                                        shortcutsLoading -> R.string.icon_swipe_loading_shortcuts
                                        shortcutsUnavailable -> R.string.icon_swipe_host_unavailable
                                        else -> R.string.icon_swipe_no_shortcuts
                                    },
                                ),
                                Modifier.padding(20.dp),
                                color = PickerText,
                            )
                        }
                    } else {
                        shortcutGroups.forEach { (groupKey, group) ->
                            val (parent, entries) = group
                            val savedGroup = "${groupKey.second}:${groupKey.first}"
                            val expanded = if (gestureMode) savedGroup in gestureExpandedGroups else expandedGroups[groupKey] == true
                            item(key = "group:${groupKey.second}:${groupKey.first}") {
                                IconSwipeShortcutGroupRow(parent, entries.size, expanded) {
                                    if (gestureMode) {
                                        gestureExpandedGroups = ArrayList(gestureExpandedGroups).apply {
                                            if (expanded) remove(savedGroup) else add(savedGroup)
                                        }
                                    } else {
                                        expandedGroups[groupKey] = !expanded
                                    }
                                }
                            }
                            if (expanded) {
                                items(entries, key = { "shortcut:${it.key.userSerial}:${it.key.packageName}:${it.key.shortcutId}" }) { app ->
                                    IconSwipeAppRow(app, modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).padding(start = 28.dp)) {
                                        keyboard?.hide(); onSelect(app.key)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (workAppsRestricted) {
                        item {
                            Text(
                                stringResource(R.string.gesture_picker_work_apps_restricted),
                                Modifier.padding(20.dp),
                                color = PickerText,
                            )
                        }
                    }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.drawer_no_results),
                                Modifier.padding(20.dp),
                                color = PickerText,
                            )
                        }
                    } else {
                        items(filtered, key = { "${it.key.userSerial}:${it.key.packageName}/${it.key.className}:${it.key.shortcutId}" }) { app ->
                            IconSwipeAppRow(app) { keyboard?.hide(); onSelect(app.key) }
                        }
                    }
                }
            }
        }
    }
}

private fun gesturePickerActionOrder(action: FolderAction): Int = when (action) {
    is FolderAction.Global -> when (action.action) {
        GestureAction.OPEN_DRAWER -> 0
        GestureAction.EXPAND_NOTIFICATIONS -> 1
        GestureAction.EXPAND_QUICK_SETTINGS -> 2
        GestureAction.RECENT_APPS -> 3
        GestureAction.SCREEN_LOCK -> 4
        GestureAction.OPEN_SEARCH -> 5
        GestureAction.OPEN_FEED -> 6
        GestureAction.OPEN_ASSISTANT -> 7
        GestureAction.TOGGLE_NOTIFICATION_BAR -> 8
        GestureAction.TOGGLE_DOCK -> 9
        GestureAction.DEFAULT_PAGE -> 10
        GestureAction.JUMP_TO_PAGE -> 11
        GestureAction.DESKTOP_PREVIEWS -> 12
        GestureAction.OPEN_SETTINGS -> 13
        GestureAction.NONE -> 14
    }
    else -> 15
}

private fun iconSwipeActionOrder(action: FolderAction): Int = when (action) {
    FolderAction.FirstItem -> 0
    is FolderAction.Global -> when (action.action) {
        GestureAction.OPEN_DRAWER -> 1
        GestureAction.EXPAND_NOTIFICATIONS -> 2
        GestureAction.EXPAND_QUICK_SETTINGS -> 3
        GestureAction.RECENT_APPS -> 4
        GestureAction.SCREEN_LOCK -> 5
        GestureAction.TOGGLE_NOTIFICATION_BAR -> 6
        GestureAction.OPEN_SEARCH -> 7
        GestureAction.OPEN_FEED -> 8
        GestureAction.OPEN_ASSISTANT -> 9
        GestureAction.DESKTOP_PREVIEWS -> 10
        GestureAction.DEFAULT_PAGE -> 11
        GestureAction.JUMP_TO_PAGE -> 12
        GestureAction.TOGGLE_DOCK -> 13
        GestureAction.OPEN_SETTINGS -> 14
        GestureAction.NONE -> 15
    }
    else -> 15
}

@Composable
private fun IconSwipeActionRow(label: String, action: FolderAction?, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 61.dp).vesnaFocusRing(radius = 4.dp)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (action == null) Spacer(Modifier.size(38.dp)) else IconSwipeActionIcon(action)
        Spacer(Modifier.width(20.dp))
        Text(label, color = PickerText, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun IconSwipeActionIcon(action: FolderAction) {
    val global = (action as? FolderAction.Global)?.action
    val foreground = MaterialTheme.colorScheme.onPrimaryContainer
    Box(Modifier.size(38.dp).background(PickerIconBackground, CircleShape), contentAlignment = Alignment.Center) {
        val icon = if (global == GestureAction.OPEN_SETTINGS) R.drawable.ic_home_edit_settings else global?.systemGestureIcon()
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = foreground, modifier = Modifier.size(24.dp))
        } else {
            Canvas(Modifier.size(24.dp)) {
                scale(size.width / 24f, pivot = Offset.Zero) {
                    fun dot(x: Float, y: Float, radius: Float = 1.8f) {
                        drawCircle(foreground, radius, Offset(x, y))
                    }
                    when {
                        action == FolderAction.FirstItem -> {
                            drawRoundRect(foreground, Offset(6f, 8f), Size(12f, 13f), CornerRadius(1.5f), style = Stroke(2f))
                            drawLine(foreground, Offset(7f, 5f), Offset(17f, 5f), 1.7f, cap = StrokeCap.Round)
                            drawLine(foreground, Offset(9f, 2.5f), Offset(15f, 2.5f), 1.7f, cap = StrokeCap.Round)
                        }
                        global == GestureAction.OPEN_DRAWER -> {
                            for (index in 0..2) {
                                val x = 5f + index * 7f
                                dot(x, 8f)
                                dot(x, 16f)
                            }
                        }
                        global == GestureAction.EXPAND_NOTIFICATIONS -> {
                            val bell = Path().apply {
                                moveTo(12f, 3f)
                                cubicTo(7f, 3f, 6f, 7f, 6f, 12f)
                                lineTo(6f, 16f)
                                lineTo(4f, 18f)
                                lineTo(20f, 18f)
                                lineTo(18f, 16f)
                                lineTo(18f, 12f)
                                cubicTo(18f, 7f, 17f, 3f, 12f, 3f)
                                close()
                            }
                            drawPath(bell, foreground)
                            dot(12f, 20f, 1.5f)
                        }
                        global == GestureAction.OPEN_SEARCH -> {
                            dot(4f, 7f)
                            dot(10f, 7f)
                            dot(4f, 14f)
                            dot(10f, 14f)
                            dot(16f, 15f)
                            drawCircle(foreground, 3.3f, Offset(17f, 6f), style = Stroke(1.8f))
                            drawLine(foreground, Offset(19.5f, 8.5f), Offset(22f, 11f), 1.8f, cap = StrokeCap.Round)
                        }
                        global == GestureAction.OPEN_ASSISTANT -> {
                            dot(7f, 9f, 4.5f)
                            dot(16f, 17f, 2.7f)
                            dot(17f, 10f, 1.8f)
                            dot(20f, 6f, 1.3f)
                        }
                        global == GestureAction.DEFAULT_PAGE -> {
                            drawRect(foreground, Offset(7f, 3f), Size(10f, 18f))
                            drawRect(foreground, Offset(3f, 6f), Size(2f, 12f))
                            drawRect(foreground, Offset(19f, 6f), Size(2f, 12f))
                        }
                        global == GestureAction.JUMP_TO_PAGE -> {
                            drawRect(foreground, Offset(3f, 7f), Size(2f, 10f))
                            drawRect(foreground, Offset(6f, 5f), Size(3f, 14f))
                            drawRect(foreground, Offset(11f, 3f), Size(10f, 18f))
                        }
                        else -> drawRoundRect(foreground, Offset(5f, 5f), Size(14f, 14f), CornerRadius(2f), style = Stroke(2f))
                    }
                }
            }
        }
    }
}

@Composable
private fun IconSwipeShortcutGroupRow(app: LauncherApp, count: Int, expanded: Boolean, onClick: () -> Unit) {
    val resources = LocalContext.current.resources
    val icon = remember(app.icon, resources) { app.icon?.constantState?.newDrawable(resources)?.mutate() ?: app.icon }
    val state = stringResource(if (expanded) R.string.icon_swipe_group_expanded else R.string.icon_swipe_group_collapsed)
    val countDescription = pluralStringResource(R.plurals.icon_swipe_group_shortcut_count, count, count)
    val groupState = stringResource(R.string.icon_swipe_group_state, state, countDescription)
    val accentColor = PickerAccent
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).vesnaFocusRing(radius = 4.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = app.accessibilityLabel; stateDescription = groupState }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(12.dp)) {
            val path = Path().apply {
                if (expanded) {
                    moveTo(0f, size.height * .75f)
                    lineTo(size.width, size.height * .75f)
                    lineTo(size.width / 2f, size.height * .25f)
                } else {
                    moveTo(0f, size.height * .25f)
                    lineTo(size.width, size.height * .25f)
                    lineTo(size.width / 2f, size.height * .75f)
                }
                close()
            }
            drawPath(path, accentColor)
        }
        if (icon == null) {
            Spacer(Modifier.size(42.dp))
        } else {
            AndroidView(
                factory = { context -> ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                } },
                modifier = Modifier.size(42.dp),
                update = { it.setImageDrawable(icon) },
            )
        }
        Text(app.label, modifier = Modifier.weight(1f), color = PickerText, style = MaterialTheme.typography.bodyLarge)
        Text(count.toString(), color = PickerText, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun IconSwipeAppRow(app: LauncherApp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val resources = LocalContext.current.resources
    val icon = remember(app.icon, resources) { app.icon?.constantState?.newDrawable(resources)?.mutate() ?: app.icon }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 61.dp)
            .vesnaFocusRing(radius = 4.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = app.accessibilityLabel }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon == null) {
            Spacer(Modifier.size(42.dp))
        } else {
            AndroidView(
                factory = { context -> ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                } },
                modifier = Modifier.size(42.dp),
                update = { it.setImageDrawable(icon) },
            )
        }
        Text(app.label, color = PickerText, style = MaterialTheme.typography.bodyLarge)
    }
}
