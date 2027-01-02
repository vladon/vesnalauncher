package dev.vladon.vesna.launcher.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.vesnaFocusRing

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SearchSettingsScreen(onBack: () -> Unit, searchTarget: Int? = null) {
    var showingProviders by rememberSaveable { mutableStateOf(false) }
    var showingIntegrations by rememberSaveable { mutableStateOf(false) }
    if (showingIntegrations) {
        SearchIntegrationsScreen(onBack = { showingIntegrations = false })
        return
    }
    if (showingProviders) {
        SearchProvidersScreen(onBack = { showingProviders = false })
        return
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val preferences = remember(context) { LauncherSearchPreferences(context) }
    val drawerPreferences = remember(context) { DrawerPreferences(context) }
    var mode by remember(preferences) { mutableStateOf(preferences.mode) }
    var limitApps by remember(preferences) { mutableStateOf(preferences.limitAppsToOneRow) }
    var folders by remember(preferences) { mutableStateOf(preferences.foldersEnabled) }
    var microresults by remember(preferences) { mutableStateOf(preferences.microresultsEnabled) }
    var showExamples by rememberSaveable { mutableStateOf(false) }
    if (showExamples) {
        AlertDialog(
            onDismissRequest = { showExamples = false },
            title = { Text(stringResource(R.string.search_microresults_examples)) },
            text = {
                Text(stringResource(R.string.search_microresults_help), Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = { showExamples = false }, modifier = Modifier.vesnaFocusRing()) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
    var shortcuts by remember(preferences) { mutableStateOf(preferences.shortcutsEnabled) }
    var privateKeyboard by remember(preferences) { mutableStateOf(preferences.privateKeyboard) }
    var externalActions by remember(drawerPreferences) { mutableStateOf(drawerPreferences.externalSearchActions) }
    var contactsSearchEnabled by remember(preferences) { mutableStateOf(preferences.contactsSearchEnabled) }
    var contactCardContentEnabled by remember(preferences) { mutableStateOf(preferences.contactCardContentEnabled) }
    var providerHistoryEnabled by remember(preferences) { mutableStateOf(preferences.providerHistoryEnabled) }
    var showContactConsent by remember { mutableStateOf(false) }
    var contactPermissionDenied by remember { mutableStateOf(false) }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        preferences.contactsSearchEnabled = granted
        contactsSearchEnabled = granted
        contactPermissionDenied = !granted
    }
    if (showContactConsent) {
        AlertDialog(
            onDismissRequest = { showContactConsent = false },
            title = { Text(stringResource(R.string.settings_local_contacts_enable)) },
            text = { Text(stringResource(R.string.settings_local_contacts_detail)) },
            dismissButton = {
                TextButton(onClick = { showContactConsent = false }, modifier = Modifier.vesnaFocusRing()) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showContactConsent = false
                        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                            preferences.contactsSearchEnabled = true
                            contactsSearchEnabled = true
                            contactPermissionDenied = false
                        } else {
                            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                        }
                    },
                    modifier = Modifier.vesnaFocusRing(),
                ) {
                    Text(stringResource(R.string.search_contacts_allow))
                }
            },
        )
    }
    var hiddenApps by remember(drawerPreferences) { mutableStateOf(drawerPreferences.hiddenApps) }
    DisposableEffect(lifecycleOwner, preferences, drawerPreferences) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mode = preferences.mode
                limitApps = preferences.limitAppsToOneRow
                folders = preferences.foldersEnabled
                microresults = preferences.microresultsEnabled
                shortcuts = preferences.shortcutsEnabled
                privateKeyboard = preferences.privateKeyboard
                externalActions = drawerPreferences.externalSearchActions
                contactsSearchEnabled = preferences.contactsSearchEnabled
                contactCardContentEnabled = preferences.contactCardContentEnabled
                providerHistoryEnabled = preferences.providerHistoryEnabled
                if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    preferences.contactsSearchEnabled = false
                    contactsSearchEnabled = false
                }
                hiddenApps = drawerPreferences.hiddenApps
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val wallpaperActive = rememberFolderWallpaperPreview()
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    var previewBounds by remember { mutableStateOf<Rect?>(null) }
    val chrome = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    val appBarColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 1f)
    val density = LocalDensity.current
    val topInset = WindowInsets.safeDrawing.getTop(density).toFloat()
    val keyboard = LocalSoftwareKeyboardController.current
    val back = { keyboard?.hide(); onBack() }
    BackHandler(enabled = !WindowInsets.isImeVisible, onBack = back)
    Box(Modifier.fillMaxSize().onGloballyPositioned { rootPosition = it.positionInRoot() }.drawBehind {
        val opening = wallpaperPreviewOpening(previewBounds, rootPosition, wallpaperActive)
        drawWallpaperPreviewMask(chrome, opening)
        drawRect(appBarColor, size = Size(size.width, topInset))
    }) {
        Scaffold(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.settings_tab_search),
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        val backLabel = stringResource(R.string.settings_back_to_root)
                        Box(Modifier.width(60.dp), contentAlignment = Alignment.Center) {
                            IconButton(onClick = back, modifier = Modifier.size(48.dp).vesnaFocusRing().clearAndSetSemantics { contentDescription = backLabel; role = Role.Button; onClick { back(); true } }) {
                                Icon(painterResource(R.drawable.ic_settings_back), null)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = appBarColor),
                    expandedHeight = maxOf(64.dp, with(density) { MaterialTheme.typography.headlineSmall.lineHeight.toDp() + 16.dp }),
                )
            },
        ) { insets ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
                val resultLineHeight = with(density) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() }
                val searchRowHeight = maxOf(48.dp, resultLineHeight + 16.dp)
                val windowMargins = if (mode == LauncherSearchMode.WINDOW) 16.dp else 0.dp
                val minimumContentHeight = searchRowHeight + resultLineHeight + windowMargins
                val availablePreviewHeight = (maxHeight - 56.dp).coerceAtLeast(0.dp)
                val preferredPreviewHeight = maxOf(maxHeight * .45f,
                    minOf(minimumContentHeight + SearchPreviewCompactResultPadding * 2, availablePreviewHeight))
                val minimumPreviewHeight = if (preferredPreviewHeight >= SearchPreviewWallpaperCaptionMinHeight) {
                    minimumContentHeight + SearchPreviewWallpaperCaptionGap + SearchPreviewResultPadding * 2
                } else {
                    minimumContentHeight + SearchPreviewCompactResultPadding * 2
                }
                val previewHeight = minOf(340.dp, maxOf(preferredPreviewHeight,
                    minOf(minimumPreviewHeight, availablePreviewHeight)))
                Column(Modifier.widthIn(max = 560.dp).fillMaxSize().align(Alignment.TopCenter)) {
                    SearchSettingsPreview(mode = mode, modeLabel = stringResource(mode.label), limitApps = limitApps, folders = folders, microresults = microresults, shortcuts = shortcuts, privateKeyboard = privateKeyboard, externalActions = externalActions, hiddenApps = hiddenApps, height = previewHeight, wallpaperActive = wallpaperActive, modifier = Modifier.onGloballyPositioned { previewBounds = it.boundsInRoot() })
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        if (!wallpaperActive && previewHeight < SearchPreviewWallpaperCaptionMinHeight) {
                            Text(
                                stringResource(R.string.folder_wallpaper_preview_unavailable),
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Text(
                            stringResource(R.string.settings_section_layout),
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 4.dp).semantics { heading() },
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Default),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        SearchSettingsTarget(searchTarget == R.string.search_settings_mode, R.string.search_settings_mode) {
                            SearchModeSetting(mode) { value ->
                                preferences.mode = value
                                mode = value
                            }
                        }
                        SearchSettingsDivider()
                        SearchSettingsTarget(searchTarget == R.string.search_settings_limit_apps, R.string.search_settings_limit_apps) {
                            SearchToggle(R.string.search_settings_limit_apps, R.string.search_settings_limit_apps_detail, limitApps) { value ->
                                preferences.limitAppsToOneRow = value
                                limitApps = value
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.search_settings_microresults, R.string.search_settings_microresults) {
                            SearchToggle(R.string.search_settings_microresults, R.string.search_settings_microresults_detail, microresults, onInfo = { keyboard?.hide(); showExamples = true }) { value ->
                                preferences.microresultsEnabled = value
                                microresults = value
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.search_settings_folders, R.string.search_settings_folders) {
                            SearchToggle(R.string.search_settings_folders, R.string.search_settings_folders_detail, folders) { value ->
                                preferences.foldersEnabled = value
                                folders = value
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.search_settings_shortcuts, R.string.search_settings_shortcuts) {
                            SearchToggle(R.string.search_settings_shortcuts, R.string.search_settings_shortcuts_detail, shortcuts, asSwitch = true) { value ->
                                preferences.shortcutsEnabled = value
                                shortcuts = value
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.search_provider_settings, R.string.search_provider_settings) {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.search_provider_settings), style = searchPreferenceStyle()) },
                                supportingContent = { Text(stringResource(R.string.search_provider_settings_detail)) },
                                trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), contentDescription = null) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing()
                                    .clickable(role = Role.Button) { showingProviders = true },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                        }
                        Text(
                            stringResource(R.string.search_settings_privacy),
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 4.dp).semantics { heading() },
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Default),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        SearchSettingsTarget(searchTarget == R.string.settings_search_actions, R.string.settings_search_actions) {
                            SearchToggle(R.string.settings_search_actions, R.string.settings_search_actions_detail, externalActions, asSwitch = true) { value ->
                                drawerPreferences.externalSearchActions = value
                                externalActions = value
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.settings_local_contacts_enable, R.string.settings_local_contacts_enable) {
                            Column {
                                SearchToggle(R.string.settings_local_contacts_enable, R.string.settings_local_contacts_detail, contactsSearchEnabled, asSwitch = true) { value ->
                                    if (value) {
                                        showContactConsent = true
                                    } else {
                                        preferences.contactsSearchEnabled = false
                                        contactsSearchEnabled = false
                                        contactPermissionDenied = false
                                    }
                                }
                                if (contactPermissionDenied) {
                                    Text(stringResource(R.string.search_contacts_denied), Modifier.padding(start = 16.dp, bottom = 8.dp), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.contact_card_content_title, R.string.contact_card_content_title) {
                            SearchToggle(R.string.contact_card_content_title, R.string.contact_card_content_detail, contactCardContentEnabled, asSwitch = true) { value ->
                                preferences.contactCardContentEnabled = value
                                contactCardContentEnabled = value
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.provider_history_title, R.string.provider_history_title) {
                            Column {
                                SearchToggle(R.string.provider_history_title, R.string.provider_history_detail, providerHistoryEnabled, asSwitch = true) { value ->
                                    preferences.providerHistoryEnabled = value
                                    providerHistoryEnabled = value
                                }
                                OutlinedButton(onClick = { SearchProviderHistory(context).clear() }, modifier = Modifier.padding(start = 16.dp).vesnaFocusRing()) {
                                    Text(stringResource(R.string.provider_history_clear))
                                }
                            }
                        }
                        SearchSettingsTarget(searchTarget == R.string.search_integration_title, R.string.search_integration_title) {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.search_integration_title), style = searchPreferenceStyle()) },
                                supportingContent = { Text(stringResource(R.string.search_integration_detail)) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing()
                                    .clickable(role = Role.Button) { showingIntegrations = true },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                        }
                        SearchSettingsDivider()
                        SearchSettingsTarget(searchTarget == R.string.search_settings_private_keyboard, R.string.search_settings_private_keyboard) {
                            SearchToggle(R.string.search_settings_private_keyboard, R.string.search_settings_private_keyboard_detail, privateKeyboard) { value ->
                                preferences.privateKeyboard = value
                                privateKeyboard = value
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@get:StringRes
private val LauncherSearchMode.label: Int
    get() = when (this) {
        LauncherSearchMode.IMMERSIVE -> R.string.search_settings_mode_immersive
        LauncherSearchMode.WINDOW -> R.string.search_settings_mode_window
    }

@Composable
private fun SearchModeSetting(mode: LauncherSearchMode, onChange: (LauncherSearchMode) -> Unit) {
    val title = stringResource(R.string.search_settings_mode)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.4f) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(title, Modifier.clearAndSetSemantics { }, style = searchPreferenceStyle())
                SearchModeDropdown(title, mode, onChange)
            }
        } else {
            ListItem(
                headlineContent = { Text(title, Modifier.clearAndSetSemantics { }, style = searchPreferenceStyle()) },
                trailingContent = { SearchModeDropdown(title, mode, onChange) },
                modifier = Modifier.heightIn(min = 64.dp),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
    }
}

@Composable
private fun SearchModeDropdown(title: String, mode: LauncherSearchMode, onChange: (LauncherSearchMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = stringResource(mode.label)
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(radius = 16.dp).clearAndSetSemantics { contentDescription = title; stateDescription = current; role = Role.Button; onClick { expanded = true; true } },
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(current, style = searchPreferenceStyle(), color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            val triangleColor = MaterialTheme.colorScheme.onSurface
            Canvas(Modifier.size(16.dp)) {
                val triangle = Path().apply {
                    moveTo(size.width * .2f, size.height * .35f)
                    lineTo(size.width * .8f, size.height * .35f)
                    lineTo(size.width * .5f, size.height * .65f)
                    close()
                }
                drawPath(triangle, triangleColor)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            LauncherSearchMode.entries.forEach { option ->
                val optionLabel = stringResource(option.label)
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = { expanded = false; onChange(option) },
                    modifier = Modifier.heightIn(min = 49.dp).clearAndSetSemantics {
                        contentDescription = optionLabel
                        role = Role.RadioButton
                        // Compose suppresses clicks on selected radios, but this choice must also dismiss the menu.
                        toggleableState = if (option == mode) ToggleableState.On else ToggleableState.Off
                        onClick { expanded = false; onChange(option); true }
                    },
                )
            }
        }
    }
}

@Composable
private fun searchPreferenceStyle() = homePreferenceStyle().copy(fontFamily = FontFamily.Default, letterSpacing = 0.sp)

@Composable
private fun SearchToggle(@StringRes title: Int, @StringRes summary: Int, checked: Boolean, asSwitch: Boolean = false, onInfo: (() -> Unit)? = null, onChange: (Boolean) -> Unit) {
    val label = stringResource(title)
    val detail = stringResource(summary)
    val rowModifier = if (asSwitch) {
        Modifier.vesnaFocusRing(radius = 16.dp).clip(RoundedCornerShape(16.dp))
    } else {
        Modifier.vesnaFocusRing()
    }
    ListItem(
        headlineContent = { Text(label, modifier = Modifier.clearAndSetSemantics {}, style = searchPreferenceStyle()) },
        supportingContent = { Text(detail, modifier = Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Default, lineHeight = 16.sp, letterSpacing = 0.sp)) },
        trailingContent = {
            if (asSwitch) {
                Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primaryContainer, checkedTrackColor = MaterialTheme.colorScheme.primary))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onInfo != null) {
                        IconButton(onClick = onInfo, modifier = Modifier.vesnaFocusRing()) {
                            Icon(painterResource(R.drawable.ic_popup_info),
                                contentDescription = stringResource(R.string.search_microresults_examples),
                                tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Checkbox(checked = checked, onCheckedChange = null)
                }
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).then(rowModifier)
            .toggleable(value = checked, role = if (asSwitch) Role.Switch else Role.Checkbox, onValueChange = onChange)
            .semantics { contentDescription = "$label. $detail" },
        colors = ListItemDefaults.colors(containerColor = if (asSwitch) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
    )
}

@Composable
private fun SearchSettingsDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(128.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
    }
}

@Composable
private fun SearchSettingsTarget(highlighted: Boolean, target: Int, content: @Composable () -> Unit) {
    if (!highlighted) {
        content()
        return
    }
    val requester = remember(target) { BringIntoViewRequester() }
    var placed by remember(target) { mutableStateOf(false) }
    var revealed by rememberSaveable(target) { mutableStateOf(false) }
    LaunchedEffect(placed, target) {
        if (placed && !revealed) {
            requester.bringIntoView()
            revealed = true
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester).onPlaced { placed = true },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Column {
            Text(stringResource(R.string.settings_search_match), Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.labelMedium)
            content()
        }
    }
}
