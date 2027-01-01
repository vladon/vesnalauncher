package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.LauncherActivityInfo
import android.graphics.drawable.Drawable
import android.icu.text.Collator
import android.view.View
import android.os.Process
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vladon.vesna.launcher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class WidgetCatalogProvider(
    val packageName: String,
    val userSerial: Long,
    val label: String,
    val icon: Lazy<Drawable?>,
    val widgets: List<WidgetPickerEntry>,
    val shortcuts: List<WidgetShortcutEntry> = emptyList(),
    val localShortcuts: List<LocalShortcutEntry> = emptyList(),
) {
    val shortcutCount: Int get() = shortcuts.size + localShortcuts.size
}

internal data class WidgetPickerEntry(
    val info: AppWidgetProviderInfo,
    val widgetLabel: String,
    val spans: Pair<Int, Int>,
    val description: String? = null,
) {
    val spanText: String get() = "${spans.first} × ${spans.second}"
    val previewWidthDp: Int get() = (spans.first.coerceIn(1, 4) * 80).coerceAtLeast(120)
}

internal data class WidgetShortcutEntry(val info: LauncherActivityInfo, val label: String, val icon: Lazy<Drawable?>)

private fun String.matchesCatalogQuery(query: String): Boolean {
    for (start in 0..length - query.length) {
        if ((start == 0 || !this[start - 1].isLetterOrDigit()) &&
            startsWith(query, startIndex = start, ignoreCase = true)
        ) return true
    }
    return false
}

internal fun <T> filterByLabels(
    items: List<T>,
    query: String,
    labels: (T) -> Pair<String, String>,
): List<T> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return items
    return items.filter {
        val (widgetLabel, providerLabel) = labels(it)
        widgetLabel.matchesCatalogQuery(trimmed) ||
            providerLabel.matchesCatalogQuery(trimmed)
    }
}

internal fun filterWidgetCatalog(
    providers: List<WidgetCatalogProvider>,
    query: String,
    localProvider: WidgetProviderKey?,
): List<WidgetCatalogProvider> {
    fun allowsLocal(provider: WidgetCatalogProvider) = localProvider != null &&
        provider.userSerial == localProvider.userSerial && provider.packageName == localProvider.packageName
    if (query.isBlank() && providers.none { it.localShortcuts.isNotEmpty() && !allowsLocal(it) }) return providers
    return providers.mapNotNull { provider ->
        val widgets = filterByLabels(provider.widgets, query) { it.widgetLabel to provider.label }
        val shortcuts = filterByLabels(provider.shortcuts, query) { it.label to provider.label }
        val local = if (allowsLocal(provider)) {
            filterByLabels(provider.localShortcuts, query) { it.label to provider.label }
        } else emptyList()
        if (widgets.isEmpty() && shortcuts.isEmpty() && local.isEmpty()) null
        else provider.copy(widgets = widgets, shortcuts = shortcuts, localShortcuts = local)
    }
}

private val CollapsedCatalogHeight = 94.dp

@Composable
internal fun WidgetCatalog(
    providers: List<WidgetCatalogProvider>?,
    expanded: Boolean,
    onExpand: () -> Unit,
    onPick: (AppWidgetProviderInfo) -> Unit,
    onShortcut: (Long, LauncherActivityInfo) -> Unit,
    selectionEnabled: Boolean = true,
    onLocalShortcut: ((LocalShortcut, View?) -> Unit)? = null,
    workRecovery: WidgetWorkRecovery? = null,
) {
    if (providers == null) {
        val colors = MaterialTheme.colorScheme
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                .then(if (expanded) Modifier.fillMaxHeight() else Modifier.height(CollapsedCatalogHeight)
                    .clickable(role = Role.Button, onClick = onExpand))
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.widget_picker_loading), color = colors.onSurface,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    val context = LocalContext.current
    val personalSerial = remember(context) {
        context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    }
    val hasWorkProfile = workRecovery != null || remember(context, providers) {
        accessibleWidgetProfiles(context).any { it != Process.myUserHandle() }
    }
    WidgetCatalogContent(
        providers, personalSerial, hasWorkProfile, expanded, onExpand, onPick, onShortcut,
        selectionEnabled, onLocalShortcut, workRecovery,
    )
}

@Composable
internal fun WidgetCatalogContent(
    providers: List<WidgetCatalogProvider>,
    personalSerial: Long,
    hasWorkProfile: Boolean,
    expanded: Boolean,
    onExpand: () -> Unit,
    onPick: (AppWidgetProviderInfo) -> Unit,
    onShortcut: (Long, LauncherActivityInfo) -> Unit,
    selectionEnabled: Boolean = true,
    onLocalShortcut: ((LocalShortcut, View?) -> Unit)? = null,
    workRecovery: WidgetWorkRecovery? = null,
) {
    var workTab by remember(hasWorkProfile, expanded || workRecovery == null) { mutableStateOf(false) }
    val recovery = if (workTab) workRecovery else null
    var personalQuery by remember(expanded) { mutableStateOf("") }
    var workQuery by remember(expanded) { mutableStateOf("") }
    val query = if (workTab) workQuery else personalQuery
    var openPackage by remember(query, workTab) { mutableStateOf<String?>(null) }
    val packageName = LocalContext.current.packageName
    val visible = if (recovery != null) emptyList() else remember(providers, query, workTab, personalSerial, packageName, onLocalShortcut != null) {
        val localProvider = if (!workTab && personalSerial >= 0 && onLocalShortcut != null) {
            WidgetProviderKey(personalSerial, packageName)
        } else null
        filterWidgetCatalog(filterWidgetProfile(providers, personalSerial, workTab) { it.userSerial }, query, localProvider)
    }
    val colors = MaterialTheme.colorScheme
    val searching = query.isNotBlank()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun updateQuery(text: String) {
        if (workTab) workQuery = text else personalQuery = text
    }
    BackHandler(enabled = expanded && query.isNotEmpty()) {
        focus.clearFocus()
        updateQuery("")
    }

    Column(Modifier.fillMaxWidth().then(if (expanded) Modifier.fillMaxHeight() else Modifier)) {
        if (expanded) {
            if (recovery == null) Box(Modifier.padding(horizontal = 16.dp)) {
                CatalogSearch(query, ::updateQuery)
            }
            if (hasWorkProfile && (!searching || recovery != null)) {
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 32.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        stringResource(R.string.widget_picker_tab_personal),
                        stringResource(R.string.drawer_tab_work),
                    ).forEachIndexed { index, label ->
                        val selected = workTab == (index == 1)
                        Box(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .vesnaFocusRing(radius = 12.dp)
                                .selectable(selected = selected, role = Role.Tab) { workTab = index == 1 }
                                .padding(vertical = 6.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) colors.primaryContainer else colors.surfaceContainerHighest)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        if (expanded && workTab && recovery == null) {
            Text(
                text = stringResource(R.string.widget_picker_work_shortcuts_unavailable),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHighest).padding(12.dp),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val listBounds = if (expanded) Modifier.weight(1f) else {
            // Keep both lines visible above navigation when Android scales text.
            val rowHeight = with(LocalDensity.current) { maxOf(CollapsedCatalogHeight, 24.dp + 24.sp.toDp() + 20.sp.toDp()) }
            Modifier.height(rowHeight)
        }
        if (recovery == null && visible.isEmpty()) {
            Box(Modifier.fillMaxWidth().then(listBounds).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (searching) R.string.widget_picker_no_matches else R.string.widget_picker_empty),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
            return@Column
        }
        CatalogList(
            state = remember(query, workTab, expanded) { LazyListState() },
            searchGap = expanded && (!hasWorkProfile || searching),
            modifier = Modifier.fillMaxWidth().then(listBounds),
        ) {
            if (recovery != null) {
                item(key = "work-recovery") {
                    Column(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
                            .background(colors.surfaceContainerHigh).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(
                            stringResource(if (recovery.paused) R.string.widget_picker_work_paused else R.string.widget_picker_work_locked),
                            color = colors.onSurface,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                        Button(onClick = recovery.recover, modifier = Modifier.vesnaFocusRing()) {
                            Text(
                                stringResource(if (recovery.paused) R.string.drawer_work_resume else R.string.drawer_work_open_security_settings),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            visible.forEachIndexed { index, provider ->
                val providerKey = "provider:${provider.userSerial}:${provider.packageName}:${provider.widgets.isNotEmpty()}"
                val open = expanded && openPackage == providerKey
                val outerTop = if (index == 0) 26.dp else 2.dp
                val outerBottom = if (open) 0.dp else if (index == visible.lastIndex) 26.dp else 2.dp
                item(key = providerKey) {
                    ProviderHeader(
                        provider = provider,
                        searching = searching,
                        open = open,
                        expanded = expanded,
                        modifier = Modifier
                            .padding(top = if (index == 0) 0.dp else 2.dp)
                            .vesnaFocusRing(radius = outerTop)
                            .clip(RoundedCornerShape(
                                topStart = outerTop, topEnd = outerTop,
                                bottomStart = outerBottom, bottomEnd = outerBottom,
                            ))
                            .background(colors.surfaceContainerHighest),
                        toggle = {
                            if (searching) keyboard?.hide()
                            if (!expanded) onExpand()
                            openPackage = if (open) null else providerKey
                        },
                    )
                }
                if (open) {
                    val childBottom = if (index == visible.lastIndex) 26.dp else 2.dp
                    provider.widgets.forEachIndexed { widgetIndex, entry ->
                        val lastChild = widgetIndex == provider.widgets.lastIndex && provider.shortcutCount == 0
                        item(key = "widget:${provider.userSerial}:${entry.info.provider.flattenToString()}") {
                            WidgetRow(
                                entry,
                                provider.icon,
                                enabled = selectionEnabled,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(
                                        bottomStart = if (lastChild) childBottom else 0.dp,
                                        bottomEnd = if (lastChild) childBottom else 0.dp,
                                    ))
                                    .background(colors.surfaceContainerHighest),
                            ) { onPick(entry.info) }
                        }
                    }
                    if (provider.localShortcuts.isNotEmpty() && onLocalShortcut != null) {
                        val bottom = if (provider.shortcuts.isEmpty()) childBottom else 0.dp
                        item(key = "local:$providerKey") {
                            LocalShortcutRow(
                                entries = provider.localShortcuts,
                                enabled = selectionEnabled,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(bottomStart = bottom, bottomEnd = bottom))
                                    .background(colors.surfaceContainerHighest),
                                onLocalShortcut = onLocalShortcut,
                            )
                        }
                    }
                    val shortcutRows = provider.shortcuts.chunked(2)
                    shortcutRows.forEachIndexed { rowIndex, entries ->
                        item(key = "shortcut:${provider.userSerial}:${entries.first().info.componentName.flattenToString()}") {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(
                                        bottomStart = if (rowIndex == shortcutRows.lastIndex) childBottom else 0.dp,
                                        bottomEnd = if (rowIndex == shortcutRows.lastIndex) childBottom else 0.dp,
                                    ))
                                    .background(colors.surfaceContainerHighest),
                            ) {
                                if (entries.size == 1) Spacer(Modifier.weight(.5f))
                                entries.forEach { entry ->
                                    ShortcutRow(entry, provider.icon, enabled = selectionEnabled, modifier = Modifier.weight(1f)) {
                                        onShortcut(provider.userSerial, entry.info)
                                    }
                                }
                                if (entries.size == 1) Spacer(Modifier.weight(.5f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogList(
    modifier: Modifier,
    state: LazyListState,
    searchGap: Boolean,
    content: LazyListScope.() -> Unit,
) {
    Box(modifier) {
        LazyColumn(
            modifier = Modifier.matchParentSize(),
            state = state,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (searchGap) 12.dp else 0.dp),
            content = content,
        )
        ListScrollIndicator(
            state = state,
            thumb = MaterialTheme.colorScheme.primary,
            track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            thumbHeight = 52.dp,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(8.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String = stringResource(R.string.widget_picker_search_hint),
    placeholder: String = stringResource(R.string.widget_picker_search_placeholder),
    height: Dp = 48.dp,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val editorFocus = remember { FocusRequester() }
    var editorFocused by remember { mutableStateOf(false) }
    val keyboardNavigation = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val showEditorFocus = editorFocused && keyboardNavigation && !WindowInsets.isImeVisible
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = height)
            .focusRequester(editorFocus)
            .onFocusChanged { editorFocused = it.isFocused }
            .clip(CircleShape)
            .background(colors.surfaceVariant)
            .then(if (showEditorFocus) Modifier.border(2.dp, colors.onSurfaceVariant, CircleShape) else Modifier)
            .semantics { contentDescription = hint },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        decorationBox = { innerTextField ->
            Row(Modifier.heightIn(min = height), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 16.dp).size(24.dp),
                    tint = colors.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(placeholder, color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    innerTextField()
                }
                if (query.isNotEmpty()) {
                    var clearFocused by remember { mutableStateOf(false) }
                    IconButton(
                        onClick = {
                            if (clearFocused) editorFocus.requestFocus()
                            onQueryChange("")
                        },
                        modifier = Modifier.size(48.dp).onFocusChanged { clearFocused = it.isFocused }
                            .then(if (clearFocused && keyboardNavigation) Modifier.border(2.dp, colors.onSurfaceVariant, CircleShape) else Modifier),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_clear_search),
                            contentDescription = stringResource(R.string.drawer_clear_search),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                } else {
                    Spacer(Modifier.width(16.dp))
                }
            }
        },
    )
}

@Composable
private fun ProviderHeader(
    provider: WidgetCatalogProvider,
    searching: Boolean,
    open: Boolean,
    expanded: Boolean,
    modifier: Modifier,
    toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val icon by produceState<Drawable?>(null, provider.icon) {
        value = withContext(Dispatchers.IO) { provider.icon.value }
    }
    Row(
        modifier = modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = toggle)
            .semantics { if (open) collapse { toggle(); true } else expand { toggle(); true } }
            .heightIn(min = 88.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CatalogImage(icon, Modifier.size(44.dp))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(
                provider.label, color = colors.onSurface, style = MaterialTheme.typography.bodyLarge,
                maxLines = if (expanded && LocalConfiguration.current.fontScale > 1f) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
            val subtitle = if (searching) {
                val locale = LocalConfiguration.current.locales[0]
                remember(provider.widgets, provider.shortcuts, provider.localShortcuts, locale) {
                    val names = ArrayList<String>(provider.widgets.size + provider.shortcutCount)
                    provider.widgets.mapTo(names) { it.widgetLabel }
                    provider.shortcuts.mapTo(names) { it.label }
                    provider.localShortcuts.mapTo(names) { it.label }
                    if (names.size > 1) names.sortWith(Collator.getInstance(locale))
                    names.joinToString(", ")
                }
            } else {
                val widgetCount = provider.widgets.size
                val shortcutCount = provider.shortcutCount
                val widgets = if (widgetCount > 0) pluralStringResource(R.plurals.widget_picker_count, widgetCount, widgetCount) else null
                val shortcuts = if (shortcutCount > 0) pluralStringResource(R.plurals.widget_picker_shortcut_count, shortcutCount, shortcutCount) else null
                if (widgets != null && shortcuts != null) stringResource(R.string.widget_picker_counts, widgets, shortcuts)
                else widgets ?: shortcuts.orEmpty()
            }
            Text(subtitle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Canvas(Modifier.size(16.dp)) {
            val edge = size.height * (if (open) 0.65f else 0.35f)
            val tip = size.height - edge
            val stroke = 2.dp.toPx()
            drawLine(colors.onSurfaceVariant, Offset(0f, edge), Offset(size.width / 2, tip), stroke, StrokeCap.Round)
            drawLine(colors.onSurfaceVariant, Offset(size.width / 2, tip), Offset(size.width, edge), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun WidgetRow(entry: WidgetPickerEntry, providerIcon: Lazy<Drawable?>, enabled: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val context = LocalContext.current
    val previewResult by produceState<Pair<Drawable?, Boolean>?>(null, entry, context, providerIcon) {
        value = catalogWidgetPreview(context, entry, providerIcon)
    }
    val preview = previewResult?.first
    val isPreview = previewResult?.second == true
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth()
            .vesnaFocusRing(radius = 8.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, role = Role.Button, onClick = { if (enabled) onPick() })
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val maxPreviewWidth = maxWidth.coerceAtMost(entry.previewWidthDp.dp).coerceAtLeast(1.dp)
            val imageWidth = preview?.intrinsicWidth ?: 0
            val imageHeight = preview?.intrinsicHeight ?: 0
            val hasSize = isPreview && imageWidth > 0 && imageHeight > 0
            val width = if (hasSize) {
                minOf(maxPreviewWidth, 424.dp * imageWidth.toFloat() / imageHeight.toFloat())
            } else if (isPreview) maxPreviewWidth else minOf(maxPreviewWidth, 56.dp)
            val height = if (hasSize) {
                width * imageHeight.toFloat() / imageWidth.toFloat()
            } else if (isPreview) 200.dp else width
            if (previewResult == null) {
                Box(Modifier.width(width).height(height), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            } else {
                CatalogImage(preview, Modifier.width(width).height(height))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(entry.widgetLabel, Modifier.fillMaxWidth(), color = colors.onSurface,
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Text(entry.spanText, Modifier.fillMaxWidth(), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        entry.description?.let {
            Text(
                it,
                Modifier.fillMaxWidth(),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ShortcutRow(entry: WidgetShortcutEntry, providerIcon: Lazy<Drawable?>, enabled: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val icon by produceState<Drawable?>(null, entry.icon, providerIcon) {
        value = withContext(Dispatchers.IO) { entry.icon.value ?: providerIcon.value }
    }
    Column(
        modifier = modifier
            .vesnaFocusRing(radius = 8.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, role = Role.Button, onClick = { if (enabled) onPick() })
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CatalogImage(icon, Modifier.size(56.dp))
        Text(entry.label, modifier = Modifier.fillMaxWidth(), color = colors.onSurface,
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Text(stringResource(R.string.widget_picker_shortcut), modifier = Modifier.fillMaxWidth(), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CatalogImage(drawable: Drawable?, modifier: Modifier) {
    AndroidView(
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
        update = { view ->
            view.setImageDrawable(drawable?.constantState?.newDrawable(view.resources) ?: drawable)
        },
        modifier = modifier,
    )
}
