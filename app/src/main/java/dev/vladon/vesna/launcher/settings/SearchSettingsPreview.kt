package dev.vladon.vesna.launcher.settings

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserManager
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import dev.vladon.vesna.launcher.apps.AppSearch
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.data.drawerProfileIntentFilter
import dev.vladon.vesna.launcher.platform.ShortcutHostAccess
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry
import dev.vladon.vesna.launcher.platform.ShortcutSearchSnapshot
import dev.vladon.vesna.launcher.platform.ShortcutSearchSource
import dev.vladon.vesna.launcher.ui.DrawerEntry
import dev.vladon.vesna.launcher.ui.FolderPreviewDrawable
import dev.vladon.vesna.launcher.ui.HomeActivity
import dev.vladon.vesna.launcher.ui.InlineSearchEditText
import dev.vladon.vesna.launcher.ui.SearchConversionView
import dev.vladon.vesna.launcher.ui.SearchProviderCache
import dev.vladon.vesna.launcher.ui.addOwnLauncherSearchResult
import dev.vladon.vesna.launcher.ui.drawerGridCellWidth
import dev.vladon.vesna.launcher.ui.drawerGridColumnCount
import dev.vladon.vesna.launcher.ui.applySearchKeyboardPrivacy
import dev.vladon.vesna.launcher.ui.calculateSearch
import dev.vladon.vesna.launcher.ui.directSearchUrl
import dev.vladon.vesna.launcher.ui.displayTitle
import dev.vladon.vesna.launcher.ui.drawerEntries
import dev.vladon.vesna.launcher.ui.folderArtwork
import dev.vladon.vesna.launcher.ui.isUpsParcelNumber
import dev.vladon.vesna.launcher.ui.populateSearchExtras
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PreviewAccess(
    val profiles: DrawerProfileAccess,
    val ownLauncher: LauncherApp?,
    val required: Set<Long>,
    val epoch: Int,
    val packageRevision: Long,
    val shortcutRevision: Long,
    val lifecycle: DrawerProfileLifecycle,
)

internal val SearchPreviewWallpaperCaptionMinHeight = 180.dp
internal val SearchPreviewWallpaperCaptionGap = 50.dp
internal val SearchPreviewCompactResultPadding = 4.dp
internal val SearchPreviewResultPadding = 12.dp

@Composable
internal fun SearchSettingsPreview(
    mode: LauncherSearchMode,
    modeLabel: String,
    limitApps: Boolean,
    folders: Boolean,
    microresults: Boolean,
    shortcuts: Boolean,
    privateKeyboard: Boolean,
    externalActions: Boolean,
    hiddenApps: Set<AppKey>,
    height: Dp,
    wallpaperActive: Boolean,
    modifier: Modifier = Modifier,
    providerCache: SearchProviderCache? = null,
    groupsStore: DrawerGroupsStore? = null,
    catalogue: StateFlow<List<LauncherApp>>? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val profileLifecycle = remember(context) { DrawerProfileLifecycle() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val graph = remember(context.applicationContext) { VesnaApplication.graph(context) }
    val store = groupsStore ?: graph.drawerGroups
    val monitor = graph.packageChangeMonitor
    val appCatalogue = catalogue ?: graph.controller.drawerApps
    val apps by appCatalogue.collectAsState()
    val groups by store.state.collectAsState()
    val packageRevision by monitor.revision.collectAsState()
    val shortcutRevision by monitor.shortcutRevision.collectAsState()
    val required = groups.requiredProfileSerials()
    val source = remember(context.applicationContext) { ShortcutSearchSource(context) }
    val providers = remember(context.applicationContext, providerCache) { providerCache ?: SearchProviderCache(context) }
    val launcherPreferences = remember(context) { LauncherSearchPreferences(context) }
    val drawerPreferences = remember(context) { DrawerPreferences(context) }
    val workspacePreferences = remember(context) { WorkspacePreferences(context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)) }
    var drawerIconPercent by remember(drawerPreferences, workspacePreferences) { mutableIntStateOf(if (drawerPreferences.followsHomeIconScale) workspacePreferences.iconScalePercent else drawerPreferences.iconScalePercent) }
    var drawerGrid by remember(drawerPreferences) { mutableStateOf(drawerPreferences.grid) }
    var drawerLabelStyle by remember(drawerPreferences) { mutableStateOf(drawerPreferences.labelStyle) }
    var drawerPlacement by remember(drawerPreferences) { mutableStateOf(drawerPreferences.tabBarPlacement) }
    DisposableEffect(drawerPreferences, workspacePreferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            drawerPlacement = drawerPreferences.tabBarPlacement
            if (key == null || key == DrawerPreferences.GRID) drawerGrid = drawerPreferences.grid
            if (key == null || key.startsWith("drawer_label_")) drawerLabelStyle = drawerPreferences.labelStyle
            if (key == null || key == "workspace_icon_scale_percent" || key == DrawerPreferences.ICON_SCALE_PERCENT || key == DrawerPreferences.FOLLOWS_HOME_ICON_SCALE) {
                drawerIconPercent = if (drawerPreferences.followsHomeIconScale) workspacePreferences.iconScalePercent else drawerPreferences.iconScalePercent
            }
        }
        drawerPreferences.registerListener(listener)
        onDispose { drawerPreferences.unregisterListener(listener) }
    }
    val artworkSize = with(density) { (context.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * (drawerIconPercent / 100f) + 0.5f).toInt().toDp() }
    val jobScope = rememberCoroutineScope()
    val launcherName = remember(context, configuration.locales) {
        context.applicationInfo.loadLabel(context.packageManager).toString().ifBlank { context.packageName }
    }
    var query by rememberSaveable { mutableStateOf(launcherName) }
    var epoch by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var access by remember { mutableStateOf<PreviewAccess?>(null) }
    var previewVisible by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<ShortcutSearchSnapshot?>(null) }
    var selectedFolder by remember { mutableStateOf<DrawerEntry.Folder?>(null) }

    fun invalidate() {
        epoch++
        source.invalidate()
        providers.invalidate()
        snapshot = null
        access = null
        selectedFolder = null
    }

    DisposableEffect(context, lifecycle, view, source) {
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
        val filter = drawerProfileIntentFilter().apply { addAction(Intent.ACTION_LOCALE_CHANGED) }
        val windowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused && resumed) invalidate()
        }
        lifecycle.addObserver(observer)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        view.viewTreeObserver.addOnWindowFocusChangeListener(windowFocus)
        onDispose {
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
            profileLifecycle.clear()
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(windowFocus)
            source.invalidate()
            providers.invalidate()
        }
    }

    LaunchedEffect(resumed, epoch, packageRevision, shortcutRevision, required, shortcuts, configuration.locales, configuration.densityDpi) {
        source.invalidate()
        providers.invalidate()
        snapshot = null
        access = null
        selectedFolder = null
        if (!resumed) return@LaunchedEffect
        val ticket = epoch
        val (current, accessMatches) = withContext(Dispatchers.IO) {
            val profiles = profileLifecycle.mask(drawerProfileAccess(context, required))
            val current = PreviewAccess(profiles, previewOwnLauncher(context, profiles.availableSerials), required, ticket, packageRevision, shortcutRevision, profileLifecycle)
            current to previewAccessMatches(context, current)
        }
        if (!accessMatches || !resumed || epoch != ticket || monitor.revision.value != packageRevision ||
            monitor.shortcutRevision.value != shortcutRevision || store.state.value.requiredProfileSerials() != required
        ) return@LaunchedEffect
        access = current
        if (shortcuts) {
            val loaded = source.load(current.profiles.availableSerials)
            val stillEligible = withContext(Dispatchers.IO) { previewAccessMatches(context, current) }
            if (stillEligible && resumed && access === current && epoch == ticket &&
                monitor.revision.value == packageRevision && monitor.shortcutRevision.value == shortcutRevision &&
                store.state.value.requiredProfileSerials() == required &&
                (source.isCurrent(loaded) || (loaded.hostAccess == ShortcutHostAccess.UNAVAILABLE && loaded.entries.isEmpty()))
            ) snapshot = loaded
        }
    }

    LegacyProfilePolling(context, profileLifecycle, access?.profiles, previewVisible && view.isShown, resumed, required) { invalidate() }

    fun currentAccess(): PreviewAccess? = access?.takeIf {
        resumed && it.epoch == epoch && it.packageRevision == monitor.revision.value &&
            it.shortcutRevision == monitor.shortcutRevision.value &&
            it.required == store.state.value.requiredProfileSerials()
    }

    fun currentEntries(current: PreviewAccess): List<DrawerEntry> = previewEntries(
        context, AppSearch(appCatalogue.value, drawerPreferences.hiddenApps),
        store.state.value, current, query, launcherPreferences.foldersEnabled, drawerPreferences.tabBarPlacement,
    )

    fun launchApp(app: LauncherApp, folderId: String? = null) {
        val captured = currentAccess() ?: run {
            invalidate()
            Toast.makeText(context, R.string.app_launch_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val requested = query
        jobScope.launch {
            val valid = withContext(Dispatchers.IO) {
                previewAccessMatches(context, captured) && previewAppAvailable(context, app)
            }
            if (currentAccess() !== captured || query != requested) return@launch
            if (!valid) {
                invalidate()
                Toast.makeText(context, R.string.app_launch_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val entries = currentEntries(captured)
            val current = if (folderId == null) {
                entries.filterIsInstance<DrawerEntry.App>().firstOrNull { it.app.key == app.key }?.app
            } else {
                entries.filterIsInstance<DrawerEntry.Folder>().firstOrNull { it.id == folderId }
                    ?.members?.firstOrNull { it.key == app.key }
            } ?: run {
                invalidate()
                Toast.makeText(context, R.string.app_launch_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (!graph.appLauncher.launch(current)) {
                invalidate()
                Toast.makeText(context, R.string.app_launch_failed, Toast.LENGTH_SHORT).show()
            } else if (folderId != null) {
                selectedFolder = null
            }
        }
    }

    fun openFolder(folder: DrawerEntry.Folder) {
        val captured = currentAccess() ?: run {
            invalidate()
            Toast.makeText(context, R.string.feed_media_action_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val requested = query
        jobScope.launch {
            if (!withContext(Dispatchers.IO) { previewAccessMatches(context, captured) } ||
                currentAccess() !== captured || query != requested
            ) {
                if (currentAccess() === captured && query == requested) {
                    invalidate()
                    Toast.makeText(context, R.string.feed_media_action_unavailable, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val current = currentEntries(captured).filterIsInstance<DrawerEntry.Folder>()
                .firstOrNull { it.id == folder.id } ?: run {
                    invalidate()
                    Toast.makeText(context, R.string.feed_media_action_unavailable, Toast.LENGTH_SHORT).show()
                    return@launch
                }
            keyboard?.hide()
            selectedFolder = current
        }
    }

    fun launchShortcut(entry: ShortcutSearchEntry) {
        val captured = currentAccess() ?: run {
            invalidate()
            Toast.makeText(context, R.string.toast_shortcut_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val capturedSnapshot = snapshot ?: run {
            invalidate()
            Toast.makeText(context, R.string.toast_shortcut_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val requested = query
        jobScope.launch {
            if (!withContext(Dispatchers.IO) { previewAccessMatches(context, captured) } ||
                currentAccess() !== captured || query != requested || !launcherPreferences.shortcutsEnabled ||
                snapshot !== capturedSnapshot || !source.isCurrent(capturedSnapshot) ||
                capturedSnapshot.filter(query).none { it === entry }
            ) {
                if (currentAccess() === captured && query == requested) {
                    invalidate()
                    Toast.makeText(context, R.string.toast_shortcut_unavailable, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            if (!source.launch(entry)) {
                invalidate()
                Toast.makeText(context, R.string.toast_shortcut_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val current = currentAccess()
    val search = remember(apps, hiddenApps) { AppSearch(apps, hiddenApps) }
    val projected = remember(search, groups, current, query, folders, drawerPlacement) {
        if (current == null) emptyList() else previewEntries(context, search, groups, current, query, folders, drawerPlacement)
    }
    val currentSnapshot = snapshot?.takeIf {
        current != null && shortcuts &&
            (source.isCurrent(it) || (it.hostAccess == ShortcutHostAccess.UNAVAILABLE && it.entries.isEmpty()))
    }
    val shortcutEntries = remember(currentSnapshot, query) { currentSnapshot?.filter(query).orEmpty() }
    val calculation = remember(query, microresults) { if (microresults) calculateSearch(query) else null }
    val linkTitle = remember(query, microresults, calculation) {
        when {
            !microresults || calculation != null -> null
            isUpsParcelNumber(query) -> "UPS $query"
            else -> directSearchUrl(query)
        }
    }
    val hasLink = linkTitle != null
    val resultTitle = calculation?.displayTitle(context) ?: linkTitle
    val listState = rememberLazyListState()
    LaunchedEffect(query) { listState.scrollToItem(0) }
    LaunchedEffect(query, apps, groups, hiddenApps, folders, drawerPlacement) { selectedFolder = null }
    val colors = MaterialTheme.colorScheme
    val previewLabel = "${stringResource(R.string.settings_tab_search)}, $modeLabel"
    val window = mode == LauncherSearchMode.WINDOW
    Box(
        modifier.fillMaxWidth().height(height).onGloballyPositioned { previewVisible = !it.boundsInWindow().isEmpty }.clipToBounds()
            .background(if (wallpaperActive) Color.Transparent else colors.inverseSurface)
            .semantics { contentDescription = previewLabel },
        contentAlignment = Alignment.TopCenter,
    ) {
        val margin = if (window) 8.dp else 0.dp
        val bottomGap = if (height >= SearchPreviewWallpaperCaptionMinHeight) SearchPreviewWallpaperCaptionGap else 0.dp
        Column(
            Modifier.fillMaxWidth().padding(horizontal = margin, vertical = margin)
                .height((height - bottomGap - margin * 2).coerceAtLeast(0.dp))
                .clip(if (window) RoundedCornerShape(16.dp) else RoundedCornerShape(0.dp))
                .background(colors.surface),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                DrawerSearchLogo(DrawerBarLogo.DEFAULT, colors.onSurface, colors.primary)
                Spacer(Modifier.width(16.dp))
                val hint = stringResource(R.string.drawer_search_hint)
                val textColor = colors.onSurface.toArgb()
                val hintColor = colors.onSurfaceVariant.toArgb()
                AndroidView(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    factory = { ctx ->
                        InlineSearchEditText(ctx).apply {
                            background = null
                            setSingleLine(true)
                            textSize = 16f
                            imeOptions = EditorInfo.IME_ACTION_DONE
                            this.hint = hint
                            contentDescription = hint
                            setText(query)
                            setSelection(text.length)
                            addTextChangedListener(object : TextWatcher {
                                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s?.toString().orEmpty() }
                                override fun afterTextChanged(s: Editable?) = Unit
                            })
                            setOnEditorActionListener { _, action, _ ->
                                if (action == EditorInfo.IME_ACTION_DONE) { keyboard?.hide(); true } else false
                            }
                        }
                    },
                    update = { field ->
                        if (field.text.toString() != query) {
                            field.setText(query)
                            field.setSelection(field.text.length)
                        }
                        field.hint = hint
                        field.contentDescription = hint
                        field.setTextColor(textColor)
                        field.setHintTextColor(hintColor)
                        field.inlineResult = resultTitle?.takeIf { !window && it != query }
                        field.applySearchKeyboardPrivacy(privateKeyboard)
                    },
                )
                if (query.isNotEmpty()) {
                    val clearLabel = stringResource(R.string.drawer_clear_search)
                    IconButton(onClick = { query = "" }, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = clearLabel }) {
                        Icon(painterResource(R.drawable.ic_clear_search), null)
                    }
                } else Spacer(Modifier.width(48.dp))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val previewWidth = maxWidth
                val columns = drawerGrid?.columns(configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                    ?: drawerGridColumnCount(with(density) { maxWidth.roundToPx() }, context, drawerLabelStyle, drawerIconPercent / 100f)
                val shown = if (limitApps && (window || query.isNotBlank()) && projected.size > columns && projected.any { it is DrawerEntry.App }) {
                    projected.filterIsInstance<DrawerEntry.App>().take(columns) + projected.filterIsInstance<DrawerEntry.Folder>()
                } else projected
                val rows = shown.chunked(columns)
                Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                LazyColumn(state = listState, modifier = Modifier.width(maxOf(previewWidth, with(density) { drawerGridCellWidth(context, drawerLabelStyle, drawerIconPercent / 100f).toDp() } * columns)).fillMaxSize()) {
                    items(rows) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            row.forEach { entry ->
                                when (entry) {
                                    is DrawerEntry.App -> PreviewTile(entry.app.label, entry.app.accessibilityLabel, entry.app.icon, artworkSize, drawerLabelStyle, Modifier.weight(1f)) { launchApp(entry.app) }
                                    is DrawerEntry.Folder -> PreviewFolderTile(entry, artworkSize, drawerLabelStyle, Modifier.weight(1f)) { openFolder(entry) }
                                    else -> Unit
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    items(shortcutEntries) { entry ->
                        key(currentSnapshot, entry) {
                            PreviewShortcut(entry, source, currentSnapshot, { launcherPreferences.shortcutsEnabled && currentAccess() === current && query.isNotBlank() && currentSnapshot?.filter(query)?.any { it === entry } == true }) { launchShortcut(entry) }
                        }
                    }
                    if (calculation != null) {
                        item {
                            if (calculation.unit != null) {
                                AndroidView(
                                    factory = { SearchConversionView(it) },
                                    modifier = Modifier.fillMaxWidth(),
                                    update = { it.bind(calculation, colors.onSurface.toArgb()) },
                                )
                            } else {
                                Text(
                                    "= ${calculation.exact}",
                                    Modifier.padding(horizontal = 24.dp, vertical = if (height < SearchPreviewWallpaperCaptionMinHeight) SearchPreviewCompactResultPadding else SearchPreviewResultPadding),
                                    color = colors.onSurface,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                    if (hasLink || (externalActions && current != null && query.isNotBlank())) {
                        item {
                            val expectedQuery = query
                            AndroidView(
                                factory = { LinearLayout(it).apply { orientation = LinearLayout.VERTICAL } },
                                modifier = Modifier.fillMaxWidth(),
                                update = { container ->
                                    populateSearchExtras(
                                        container, expectedQuery, external = externalActions && current != null, microresultsEnabled = hasLink,
                                        textColor = colors.onSurface.toArgb(), providerCache = providers,
                                        eligibleSerials = { currentAccess()?.let { previewVisibleSerials(it.profiles, drawerPreferences.tabBarPlacement) }.orEmpty() },
                                        currentQuery = { query }, onProvidersInvalidated = {
                                            invalidate()
                                            Toast.makeText(context, R.string.feed_media_action_unavailable, Toast.LENGTH_SHORT).show()
                                        },
                                    ) { intent ->
                                        val allowed = if (intent.component == null) {
                                            microresults && launcherPreferences.microresultsEnabled
                                        } else {
                                            drawerPreferences.externalSearchActions && current != null &&
                                                currentAccess() === current && previewAccessMatches(context, current)
                                        }
                                        if (query == expectedQuery && allowed) {
                                            context.startActivity(intent)
                                        } else {
                                            invalidate()
                                            Toast.makeText(context, R.string.feed_media_action_unavailable, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            )
                        }
                    }
                    if (query.isNotBlank() && shortcuts && currentSnapshot != null && currentSnapshot.hostAccess != ShortcutHostAccess.AVAILABLE) {
                        item { Text(stringResource(R.string.search_shortcuts_unavailable), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (query.isNotBlank() && current != null && projected.isEmpty() && shortcutEntries.isEmpty() && calculation == null && !hasLink && (!shortcuts || currentSnapshot != null)) {
                        item { Text(stringResource(R.string.drawer_no_results), Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                }
            }
        }
        if (!wallpaperActive && height >= SearchPreviewWallpaperCaptionMinHeight) {
            Text(stringResource(R.string.folder_wallpaper_preview_unavailable), Modifier.align(Alignment.BottomStart).background(colors.surfaceVariant, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 2.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
    selectedFolder?.let { selected ->
        projected.filterIsInstance<DrawerEntry.Folder>().firstOrNull { it.id == selected.id }?.let { folder ->
            SearchSettingsPreviewFolder(folder, onDismiss = { selectedFolder = null }, onLaunch = { launchApp(it, folder.id) })
        }
    }
}

@Composable
private fun PreviewTile(label: String, accessibilityLabel: String, icon: Drawable?, artworkSize: Dp, labelStyle: DrawerLabelStyle, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 88.dp).vesnaFocusRing().clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = accessibilityLabel }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PreviewIcon(icon, Modifier.width(artworkSize).aspectRatio(1f))
        PreviewLabel(label, labelStyle)
    }
}

@Composable
private fun PreviewFolderTile(folder: DrawerEntry.Folder, artworkSize: Dp, labelStyle: DrawerLabelStyle, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val description = stringResource(R.string.drawer_folder_accessibility, folder.label)
    Column(
        modifier.heightIn(min = 88.dp).vesnaFocusRing().clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AndroidView(
            modifier = Modifier.width(artworkSize).aspectRatio(1f),
            factory = { ImageView(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
            update = { image ->
                val artwork = folder.folderArtwork(image.context)
                (artwork as? FolderPreviewDrawable)?.applyPreferences(image.context)
                image.setImageDrawable(artwork)
            },
        )
        PreviewLabel(folder.label, labelStyle)
    }
}

@Composable
private fun PreviewLabel(label: String, style: DrawerLabelStyle) {
    val density = LocalDensity.current
    val fontSize = with(density) { (12.sp.toPx() * style.fontScalePercent / 100f).toSp() }
    val lineHeight = with(density) { (16.sp.toPx() * style.fontScalePercent / 100f).toSp() }
    val lines = if (style.singleLine) 1 else 2
    Text(label, modifier = Modifier.fillMaxWidth().alpha(if (style.visible) 1f else 0f), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall.copy(fontSize = fontSize, lineHeight = lineHeight), textAlign = TextAlign.Center, minLines = lines, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PreviewShortcut(entry: ShortcutSearchEntry, source: ShortcutSearchSource, snapshot: ShortcutSearchSnapshot?, valid: () -> Boolean, onClick: () -> Unit) {
    var icon by remember(entry, snapshot) { mutableStateOf<Drawable?>(null) }
    val density = LocalContext.current.resources.displayMetrics.densityDpi
    LaunchedEffect(entry, snapshot, density) {
        if (entry !is ShortcutSearchEntry.LocalSettings) {
            val loaded = source.icon(entry, density)
            if (snapshot != null && source.isCurrent(snapshot) && valid()) icon = loaded
        }
    }
    val label = stringResource(R.string.search_shortcut_label, entry.publisherLabel, entry.label)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing().clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (entry is ShortcutSearchEntry.LocalSettings) {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { SettingsGraphic(SettingsGlyph.SETTINGS) }
        } else PreviewIcon(icon, Modifier.size(32.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PreviewIcon(icon: Drawable?, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ImageView(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
        update = { image -> image.setImageDrawable(icon?.constantState?.newDrawable(image.resources)?.mutate() ?: icon) },
    )
}

private fun previewVisibleSerials(profiles: DrawerProfileAccess, placement: DrawerTabBarPlacement): Set<Long> {
    if (placement != DrawerTabBarPlacement.NONE) return profiles.availableSerials
    return profiles.availableSerials.intersect(profiles.legacyOtherSerials + listOfNotNull(profiles.personalSerial))
}

private fun previewEntries(context: Context, search: AppSearch, groups: DrawerGroups, current: PreviewAccess, query: String, folders: Boolean, placement: DrawerTabBarPlacement): List<DrawerEntry> {
    val profiles = current.profiles
    val visibleSerials = previewVisibleSerials(profiles, placement)
    val work = profiles.workSerial
    val entries = drawerEntries(
        groups, DRAWER_APPS_TAB_ID, search.filter(null), search.filter(query), query,
        groups.cachedAutoMembers(), work, work != null && work !in profiles.availableSerials,
        visibleSerials, folders, false, customTabsVisible = placement != DrawerTabBarPlacement.NONE, folderTitle = { drawerFolderTitle(context, it) },
    )
    return addOwnLauncherSearchResult(entries, current.ownLauncher, query, DRAWER_APPS_TAB_ID, visibleSerials)
}

private fun previewOwnLauncher(context: Context, eligible: Set<Long>): LauncherApp? = try {
    val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    if (serial !in eligible) null else {
        val component = ComponentName(context, HomeActivity::class.java)
        val info = context.packageManager.getActivityInfo(component, 0)
        if (!info.enabled || !info.applicationInfo.enabled) null else LauncherApp(
            AppKey(component.packageName, component.className, serial),
            info.loadLabel(context.packageManager).toString(), info.loadIcon(context.packageManager), isSavedActivity = true,
        )
    }
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: SecurityException) {
    null
} catch (_: IllegalStateException) {
    null
}

private fun previewAccessMatches(context: Context, expected: PreviewAccess): Boolean {
    val actual = expected.lifecycle.mask(drawerProfileAccess(context, expected.required))
    return actual == expected.profiles
}

internal fun previewAppAvailable(context: Context, app: LauncherApp): Boolean {
    return try {
        val component = ComponentName(app.key.packageName, app.key.className)
        if (app.isSavedActivity) {
            val info = context.packageManager.getActivityInfo(component, 0)
            info.enabled && info.applicationInfo.enabled && info.exported &&
                (info.permission == null || context.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
        } else {
            val user = context.getSystemService(UserManager::class.java).getUserForSerialNumber(app.key.userSerial) ?: return false
            val launcher = context.getSystemService(LauncherApps::class.java) ?: return false
            launcher.isPackageEnabled(component.packageName, user) &&
                launcher.isActivityEnabled(component, user) &&
                launcher.getActivityList(app.key.packageName, user).any { it.componentName == component }
        }
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    }
}
