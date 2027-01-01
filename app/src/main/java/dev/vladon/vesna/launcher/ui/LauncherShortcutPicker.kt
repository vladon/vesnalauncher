package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserManager
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.platform.canPinScreen
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.workspace.FolderAction
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun LauncherShortcutPicker(
    kind: LocalShortcut,
    apps: List<LauncherApp>,
    packageRevision: Long,
    onAction: (GestureAction, PageTarget?) -> Unit,
    onActivity: (AppKey) -> Unit,
    onApps: (List<AppKey>, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var finished by remember(kind) { mutableStateOf(false) }
    if (finished) return
    fun finish(result: () -> Unit) {
        if (finished) return
        finished = true
        result()
    }
    val close = { finish(onDismiss) }
    val title = stringResource(if (kind == LocalShortcut.APPS) R.string.shortcut_picker_add_apps else kind.titleRes)
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, windowTitle = title),
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        val surface = MaterialTheme.colorScheme.surface
        val bottom = if (kind == LocalShortcut.APPS) MaterialTheme.colorScheme.surfaceContainer else surface
        SideEffect {
            WindowCompat.enableEdgeToEdge(window)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = surface.luminance() > .5f
                isAppearanceLightNavigationBars = bottom.luminance() > .5f
            }
        }
        val available = remember(kind, apps) {
            if (kind == LocalShortcut.APPS) apps.associateBy { it.key } else emptyMap()
        }
        var selected by remember(kind) { mutableStateOf(emptySet<AppKey>()) }
        // Forget revoked keys permanently, including when a profile is later unlocked again.
        if (!available.keys.containsAll(selected)) SideEffect { selected = selected.intersect(available.keys) }
        var query by remember(kind) { mutableStateOf("") }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(surface).statusBarsPadding().background(bottom).safeDrawingPadding(),
        ) {
            // Keep the editor in place when the IME pushes the toolbar and buttons into a side pane.
            val short = kind != LocalShortcut.ACTION && maxHeight < 320.dp * LocalDensity.current.fontScale
            val split = short && maxWidth >= 520.dp
            val scroll = if (split) maxHeight < 160.dp else short
            val listHeight = maxHeight.coerceAtLeast(128.dp)
            val toolbar: @Composable () -> Unit = {
                PickerToolbar(title, if (kind == LocalShortcut.APPS) selected.size else null, close)
            }
            val buttons: @Composable () -> Unit = {
                if (kind == LocalShortcut.APPS) {
                    AppChoiceButtons(selected.isNotEmpty()) { folder ->
                        if (selected.isNotEmpty() && available.keys.containsAll(selected)) {
                            finish { onApps(selected.toList(), folder) }
                        }
                    }
                }
            }
            Surface(Modifier.fillMaxSize()) {
                Row {
                    if (split) {
                        Column(Modifier.weight(.8f).verticalScroll(rememberScrollState())) {
                            toolbar()
                            buttons()
                        }
                    }
                    Column(Modifier.weight(1f).then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                        if (!split) toolbar()
                        if (kind != LocalShortcut.ACTION) {
                            val hint = stringResource(R.string.drawer_search_hint)
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                CatalogSearch(query, { query = it }, hint = hint, placeholder = hint, height = 56.dp)
                            }
                        }
                        val viewport = if (scroll) Modifier.height(listHeight) else Modifier.weight(1f)
                        Box(viewport.fillMaxWidth(), propagateMinConstraints = true) {
                            when (kind) {
                                LocalShortcut.ACTION -> ActionChoices { action, page -> finish { onAction(action, page) } }
                                LocalShortcut.ACTIVITY -> ScreenChoices(query.trim(), packageRevision) { key -> finish { onActivity(key) } }
                                LocalShortcut.APPS -> AppChoices(available, selected, query.trim()) { key ->
                                    if (key in available) selected = if (key in selected) selected - key else selected + key
                                }
                            }
                        }
                        if (!split) buttons()
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerToolbar(title: String, selected: Int?, close: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = close, modifier = Modifier.size(48.dp).vesnaFocusRing()) {
            Icon(painterResource(R.drawable.ic_settings_back), stringResource(R.string.shortcut_picker_close))
        }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (selected != null) Text(
                stringResource(R.string.shortcut_picker_selected, selected),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Modifier.choiceRow(height: Dp = 56.dp): Modifier =
    fillMaxWidth().heightIn(min = height).padding(horizontal = VesnaFocusRingOutset).vesnaFocusRing(radius = 4.dp)

@Composable
private fun ActionChoices(onSelect: (GestureAction, PageTarget?) -> Unit) {
    var choosingPage by remember { mutableStateOf(false) }
    val actions = remember {
        GestureAction.entries.filterNot { it == GestureAction.NONE }.map { FolderAction.Global(it) }.sortedBy(::gesturePickerActionOrder)
    }
    LazyColumn(contentPadding = PaddingValues(bottom = VesnaFocusRingOutset)) {
        items(actions, key = { it.action.name }) { entry ->
            Row(
                Modifier.choiceRow().clickable(role = Role.Button) {
                    if (entry.action == GestureAction.JUMP_TO_PAGE) choosingPage = true else onSelect(entry.action, null)
                }.padding(horizontal = 16.dp - VesnaFocusRingOutset, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                IconSwipeActionIcon(
                    entry,
                    Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(stringResource(gestureActionLabel(entry.action)), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    if (choosingPage) JumpPageChooser(onDismiss = { choosingPage = false }) { onSelect(GestureAction.JUMP_TO_PAGE, it) }
}

@Composable
private fun AppChoices(available: Map<AppKey, LauncherApp>, selected: Set<AppKey>, query: String, onToggle: (AppKey) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val sorted = remember(available, locale) {
        val labels = Collator.getInstance(locale)
        available.values.sortedWith { a, b -> labels.compare(a.label, b.label) }
    }
    val sections = remember(sorted, locale, query) {
        sorted.asSequence().filter { query.isEmpty() || it.label.contains(query, ignoreCase = true) }.groupBy { app ->
            val label = app.label.trimStart()
            val first = if (label.isEmpty()) 0 else label.codePointAt(0)
            if (Character.isLetter(first)) String(Character.toChars(first)).uppercase(locale) else "#"
        }
    }
    if (sections.isEmpty()) {
        EmptyChoices(query, R.string.shortcut_picker_no_apps)
        return
    }
    LazyColumn(state = remember(query) { LazyListState() }, contentPadding = PaddingValues(bottom = VesnaFocusRingOutset)) {
        for ((letter, apps) in sections) {
            item(key = "header:$letter") {
                Text(
                    letter,
                    Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                )
            }
            items(apps, key = { it.key.toString() }) { app ->
                val checked = app.key in selected
                val context = LocalContext.current
                val icon = remember(app.icon, context) {
                    app.icon?.constantState?.newDrawable(context.resources)?.mutate()
                        ?: context.packageManager.defaultActivityIcon
                }
                val colors = MaterialTheme.colorScheme
                Row(
                    (if (checked) Modifier.background(colors.secondaryContainer) else Modifier)
                        .choiceRow().toggleable(checked, role = Role.Checkbox) { onToggle(app.key) }
                        .padding(horizontal = 16.dp - VesnaFocusRingOutset, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ChoiceIcon(icon)
                    Text(
                        app.label, Modifier.weight(1f).clearAndSetSemantics { contentDescription = app.accessibilityLabel },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (checked) colors.onSecondaryContainer else colors.onSurface,
                    )
                    Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyChoices(query: String, emptyMessage: Int) {
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(
            if (query.isEmpty()) stringResource(emptyMessage) else stringResource(R.string.shortcut_picker_no_matches, query),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppChoiceButtons(enabled: Boolean, onAdd: (Boolean) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(onClick = { onAdd(true) }, enabled = enabled, modifier = Modifier.vesnaFocusRing()) {
                Text(stringResource(R.string.shortcut_picker_folder), textAlign = TextAlign.Center)
            }
            Button(onClick = { onAdd(false) }, enabled = enabled, modifier = Modifier.vesnaFocusRing()) {
                Text(stringResource(R.string.shortcut_picker_individual), textAlign = TextAlign.Center)
            }
        }
    }
}

private class Screen(val info: ActivityInfo, val label: String)

private data class ScreenGroup(val app: ApplicationInfo, val label: String, val serial: Long, val screens: List<Screen>) {
    fun matching(query: String): ScreenGroup? {
        if (label.contains(query, ignoreCase = true)) return this
        val matches = screens.filter { it.label.contains(query, ignoreCase = true) || it.info.name.contains(query, ignoreCase = true) }
        return when (matches.size) {
            0 -> null
            screens.size -> this
            else -> copy(screens = matches)
        }
    }
}

@Suppress("DEPRECATION")
private suspend fun Context.screenGroups(locale: Locale): List<ScreenGroup> {
    val users = getSystemService(UserManager::class.java) ?: return emptyList()
    val serial = users.getSerialNumberForUser(Process.myUserHandle())
    if (serial < 0) return emptyList()
    val pm = packageManager
    val groups = mutableListOf<ScreenGroup>()
    // The calling user's visible packages only. Omit MATCH_DISABLED_COMPONENTS so overrides are respected.
    for (pkg in pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)) {
        currentCoroutineContext().ensureActive()
        val app = pkg.applicationInfo ?: continue
        val activities = pkg.activities ?: continue
        val screens = mutableListOf<Screen>()
        val label by lazy(LazyThreadSafetyMode.NONE) { app.pickerLabel(pm, pkg.packageName) }
        for (info in activities) {
            if (!canPinScreen(info)) continue
            val screenLabel = if (info.nonLocalizedLabel == null && info.labelRes == 0) label else info.pickerLabel(pm, label)
            screens.add(Screen(info, screenLabel))
        }
        if (screens.isNotEmpty()) groups.add(ScreenGroup(app, label, serial, screens))
    }
    val labels = Collator.getInstance(locale)
    groups.sortWith { a, b -> labels.compare(a.label, b.label) }
    return groups
}

private fun PackageItemInfo.pickerLabel(pm: PackageManager, fallback: String): String = try {
    loadLabel(pm).toString().ifBlank { fallback }
} catch (_: Resources.NotFoundException) {
    fallback
} catch (_: SecurityException) {
    fallback
}

@Composable
private fun ScreenChoices(query: String, revision: Long, onSelect: (AppKey) -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val groups by key(context, locale, revision) {
        produceState<List<ScreenGroup>?>(null) {
            value = withContext(Dispatchers.IO) {
                try {
                    context.screenGroups(locale)
                } catch (_: SecurityException) {
                    emptyList()
                }
            }
        }
    }
    var expanded by remember { mutableStateOf<String?>(null) }
    var collapsed by remember(query) { mutableStateOf(emptySet<String>()) }
    val entries = remember(groups, query) {
        if (query.isEmpty()) groups else groups?.mapNotNull { it.matching(query) }
    }
    if (entries == null) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(Modifier.size(24.dp))
            Text(stringResource(R.string.shortcut_picker_loading))
        }
        return
    }
    if (entries.isEmpty()) {
        EmptyChoices(query, R.string.shortcut_picker_no_screens)
        return
    }
    LazyColumn(state = remember(query) { LazyListState() }, contentPadding = PaddingValues(bottom = VesnaFocusRingOutset)) {
        for (group in entries) {
            val pkg = group.app.packageName
            val open = if (query.isEmpty()) expanded == pkg else pkg !in collapsed
            item(key = pkg) {
                val count = group.screens.size
                val description = pluralStringResource(R.plurals.shortcut_picker_screens, count, count)
                ScreenRow(group.app, group.label, description, open) {
                    if (query.isEmpty()) expanded = if (open) null else pkg
                    else collapsed = if (open) collapsed + pkg else collapsed - pkg
                }
            }
            if (open) items(group.screens, key = { "$pkg/${it.info.name}" }) { screen ->
                ScreenRow(screen.info, screen.label, screen.info.name, null) {
                    onSelect(AppKey(pkg, screen.info.name, group.serial))
                }
            }
        }
    }
}

@Composable
private fun ScreenRow(info: PackageItemInfo, label: String, detail: String, expanded: Boolean?, onClick: () -> Unit) {
    val pm = LocalContext.current.packageManager
    val artwork by produceState<Drawable?>(null, info, pm) {
        value = withContext(Dispatchers.IO) {
            try {
                info.loadIcon(pm)
            } catch (_: Resources.NotFoundException) {
                pm.defaultActivityIcon
            } catch (_: SecurityException) {
                pm.defaultActivityIcon
            }
        }
    }
    val state = if (expanded != null) stringResource(
        if (expanded) R.string.shortcut_picker_expanded else R.string.shortcut_picker_collapsed,
    ) else null
    val child = expanded == null
    val colors = MaterialTheme.colorScheme
    Row(
        (if (child) Modifier.background(colors.surfaceContainerLow) else Modifier)
            .choiceRow(72.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics { if (state != null) stateDescription = state }
            .padding(
                start = (if (child) 40.dp else 16.dp) - VesnaFocusRingOutset,
                end = 16.dp - VesnaFocusRingOutset, top = 8.dp, bottom = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChoiceIcon(artwork, if (child) 32.dp else 40.dp)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail, style = if (child) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, maxLines = if (child) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
            )
        }
        if (expanded != null) Icon(
            painterResource(R.drawable.ic_close_drawer), contentDescription = null,
            modifier = Modifier.rotate(if (expanded) 180f else 0f), tint = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChoiceIcon(icon: Drawable?, size: Dp = 40.dp) {
    AndroidView(
        factory = { context -> ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            scaleType = ImageView.ScaleType.FIT_CENTER
        } },
        modifier = Modifier.size(size),
        update = { it.setImageDrawable(icon) },
    )
}
