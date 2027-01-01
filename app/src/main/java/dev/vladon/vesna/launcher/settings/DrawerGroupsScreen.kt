package dev.vladon.vesna.launcher.settings

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Resources
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTonalElevationEnabled
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DRAWER_WORK_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerFolderHasParentsException
import dev.vladon.vesna.launcher.data.DrawerFolderReferenceException
import dev.vladon.vesna.launcher.data.DrawerGroupDiscovery
import dev.vladon.vesna.launcher.data.DrawerGroupIncompleteException
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.data.discoverDrawerGroups
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.data.drawerProfileIntentFilter
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
internal fun DrawerGroupsScreen(
    store: DrawerGroupsStore,
    apps: List<LauncherApp>,
    hasWorkProfile: Boolean,
    catalogueReady: Boolean,
    profilesAvailable: Boolean,
    onBack: () -> Unit,
    initialFolderId: String? = null,
) {
    val context = LocalContext.current
    val profileSource = LocalSettingsProfileSource.current
    val groups by store.state.collectAsState()
    val requiredProfiles = remember(groups) { groups.requiredProfileSerials() }
    var profileAccess by remember(context, profileSource) { mutableStateOf(DrawerProfileAccess(emptySet(), false)) }
    val screenView = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val profileLifecycle = remember(context, profileSource) { profileSource?.lifecycle ?: DrawerProfileLifecycle() }
    var discoveryRevision by remember { mutableIntStateOf(0) }
    var discoverySaveError by remember { mutableStateOf(false) }
    var discovery by remember(store) { mutableStateOf<Pair<List<LauncherApp>, DrawerGroupDiscovery>?>(null) }
    DisposableEffect(context, screenView, lifecycle, profileLifecycle) {
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; profileAccess = DrawerProfileAccess(emptySet(), false); discoveryRevision++ }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; profileAccess = DrawerProfileAccess(emptySet(), false); discoveryRevision++ }
                else -> Unit
            }
        }
        lifecycle.addObserver(lifecycleObserver)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                profileLifecycle.onReceive(context, intent)
                profileAccess = DrawerProfileAccess(emptySet(), false)
                discoveryRevision++
            }
        }
        val filter = drawerProfileIntentFilter()
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        val observer = screenView.viewTreeObserver
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) {
                profileAccess = DrawerProfileAccess(emptySet(), false)
                discoveryRevision++
            }
        }
        observer.addOnWindowFocusChangeListener(focusListener)
        onDispose {
            lifecycle.removeObserver(lifecycleObserver)
            context.unregisterReceiver(receiver)
            profileLifecycle.clear()
            if (observer.isAlive) observer.removeOnWindowFocusChangeListener(focusListener)
            else screenView.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
    LaunchedEffect(context, store, apps, catalogueReady, profilesAvailable, requiredProfiles, discoveryRevision, resumed, profileSource) {
        discovery = null
        discoverySaveError = false
        profileAccess = DrawerProfileAccess(emptySet(), false)
        if (!resumed) return@LaunchedEffect
        val ticket = profileLifecycle.revision
        try {
            val access = withContext(Dispatchers.IO) {
                store.withDiscoveryLock {
                    val access = settingsProfileAccess(context, requiredProfiles, profileLifecycle, profileSource)
                    store.rememberProfileSerials(access.reportedSerials, access.verifiedWorkProfileSerials())
                    access
                }
            }
            if (ticket != profileLifecycle.revision || store.state.value.requiredProfileSerials() != requiredProfiles) return@LaunchedEffect
            profileAccess = access
            // A fast access refresh can finish within one frame, without a recomposition between states.
            if (!catalogueReady || !access.complete) return@LaunchedEffect
            val result = withContext(Dispatchers.IO) {
                store.withDiscoveryLock {
                    val found = discoverDrawerGroups(context, apps, store.state.value.requiredProfileSerials())
                    if (found.complete) {
                        val recheck = drawerProfileAccess(context, store.state.value.requiredProfileSerials() + found.profileSerials)
                        synchronized(profileLifecycle) {
                            if (ticket == profileLifecycle.revision &&
                                profileLifecycle.mask(recheck).complete && recheck.availableSerials == found.profileSerials &&
                                found.profileSerials.containsAll(store.state.value.requiredProfileSerials())
                            ) {
                                val saved = store.recordAutoDiscovery(found)
                                if (found.profileSerials.containsAll(saved.requiredProfileSerials())) found else found.copy(complete = false)
                            } else {
                                found.copy(complete = false)
                            }
                        }
                    } else {
                        found
                    }
                }
            }
            discovery = apps to result
        } catch (_: IOException) {
            discoverySaveError = true
            Toast.makeText(context, R.string.drawer_groups_save_failed, Toast.LENGTH_LONG).show()
        }
    }
    LegacyProfilePolling(context, profileLifecycle, profileAccess, screenView.isShown, resumed, requiredProfiles) {
        profileAccess = DrawerProfileAccess(emptySet(), false)
        discoveryRevision++
    }
    val snapshot = discovery?.takeIf {
        catalogueReady && it.first == apps && profileAccess.complete &&
            it.second.profileSerials == profileAccess.availableSerials &&
            it.second.profileSerials.containsAll(requiredProfiles)
    }?.second
    val discovered = if (catalogueReady && profileAccess.complete && discovery == null && !discoverySaveError) null else groups.cachedAutoMembers()
    val serial = profileAccess.personalSerial
    DrawerGroupsContent(
        store = store,
        apps = apps,
        availableSerials = profileAccess.availableSerials,
        hasWorkProfile = profileAccess.workSerial?.let { it in profileAccess.availableSerials } == true,
        workProfilePresent = hasWorkProfile || profileAccess.workSerial != null || groups.knownWorkProfileSerials.isNotEmpty(),
        personalSerial = serial,
        legacyOtherSerials = profileAccess.legacyOtherSerials,
        profilesAvailable = profileAccess.complete,
        discovered = discovered,
        metadataComplete = snapshot?.complete == true && profileAccess.complete,
        onRetryDiscovery = { discoveryRevision++ },
        onBack = onBack,
        initialFolderId = initialFolderId,
        onConvert = { folder, title ->
            val ticket = profileLifecycle.revision
            store.withDiscoveryLock {
                val required = store.state.value.requiredProfileSerials()
                val before = profileLifecycle.mask(drawerProfileAccess(context, required))
                if (!before.complete) throw DrawerProfilesUnavailableException()
                val freshApps = VesnaApplication.graph(context).controller.catalogueForDrawerGroupConversion()
                val freshDiscovery = discoverDrawerGroups(context, freshApps, required + before.availableSerials)
                if (!freshDiscovery.complete) throw DrawerMetadataUnavailableException()
                val after = profileLifecycle.mask(drawerProfileAccess(context, store.state.value.requiredProfileSerials() + before.availableSerials))
                synchronized(profileLifecycle) {
                    if (ticket != profileLifecycle.revision || !profileLifecycle.mask(after).complete ||
                        after.availableSerials != before.availableSerials ||
                        freshDiscovery.profileSerials != before.availableSerials
                    ) throw DrawerProfilesUnavailableException()
                    store.convertWithDiscovery(folder.id, freshDiscovery, title)
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DrawerGroupsContent(
    store: DrawerGroupsStore,
    apps: List<LauncherApp>,
    availableSerials: Set<Long>,
    hasWorkProfile: Boolean,
    personalSerial: Long?,
    legacyOtherSerials: Set<Long> = emptySet(),
    profilesAvailable: Boolean,
    discovered: Map<DrawerSmartCategory, Collection<AppKey>>?,
    metadataComplete: Boolean,
    onRetryDiscovery: () -> Unit,
    onBack: () -> Unit,
    onConvert: suspend (DrawerFolder, String) -> Unit,
    workProfilePresent: Boolean = hasWorkProfile,
    initialFolderId: String? = null,
    profileSource: SettingsProfileSource? = LocalSettingsProfileSource.current,
) {
    val groups by store.state.collectAsState()
    val context = LocalContext.current
    val resources = LocalResources.current
    val drawerPreferences = remember(context) { DrawerPreferences(context) }
    var hiddenApps by remember(drawerPreferences) { mutableStateOf(drawerPreferences.hiddenApps) }
    DisposableEffect(drawerPreferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> hiddenApps = drawerPreferences.hiddenApps }
        drawerPreferences.registerListener(listener)
        onDispose { drawerPreferences.unregisterListener(listener) }
    }
    val safeApps = remember(apps, availableSerials, hiddenApps) {
        apps.filter {
            it.key.userSerial in availableSerials && it.key !in hiddenApps &&
                (it.key.shortcutId == null || it.key.copy(shortcutId = null) !in hiddenApps)
        }
    }
    val latestAvailableSerials by rememberUpdatedState(availableSerials)
    val latestHiddenApps by rememberUpdatedState(hiddenApps)
    val scope = remember(context.applicationContext) { VesnaApplication.graph(context).applicationScope }
    val saveMutex = remember { Mutex() }
    var selectedId by rememberSaveable { mutableStateOf(initialFolderId) }
    var editorKind by rememberSaveable { mutableStateOf("") }
    var editorId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorTitle by rememberSaveable { mutableStateOf("") }
    var editorUsesDefaultTitle by rememberSaveable { mutableStateOf(false) }
    var editorKeep by rememberSaveable { mutableStateOf(false) }
    var editorColor by rememberSaveable { mutableStateOf<Int?>(null) }
    var groupColorPickerOpen by rememberSaveable { mutableStateOf(false) }
    var editorSaving by remember { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteIsTab by rememberSaveable { mutableStateOf(false) }
    var deleteSaving by remember { mutableStateOf(false) }

    fun persist(action: suspend () -> Unit, onFailure: () -> Unit = {}, after: () -> Unit = {}) {
        scope.launch(Dispatchers.Main.immediate) {
            try {
                saveMutex.withLock { withContext(Dispatchers.IO) { action() } }
                after()
            } catch (error: DrawerGroupIncompleteException) {
                onFailure()
                Toast.makeText(context.applicationContext, R.string.drawer_groups_work_conversion_blocked, Toast.LENGTH_LONG).show()
            } catch (error: IOException) {
                onFailure()
                Toast.makeText(context.applicationContext, R.string.drawer_groups_save_failed, Toast.LENGTH_LONG).show()
            } catch (error: DrawerFolderHasParentsException) {
                onFailure()
                Toast.makeText(context.applicationContext, R.string.drawer_nested_conversion_blocked, Toast.LENGTH_LONG).show()
            } catch (error: DrawerFolderReferenceException) {
                onFailure()
                Toast.makeText(context.applicationContext, R.string.drawer_nested_reference_changed, Toast.LENGTH_LONG).show()
            } catch (error: DrawerProfilesUnavailableException) {
                onFailure()
                Toast.makeText(context.applicationContext, R.string.drawer_groups_work_conversion_blocked, Toast.LENGTH_LONG).show()
            } catch (error: DrawerMetadataUnavailableException) {
                onFailure()
                Toast.makeText(context.applicationContext, R.string.drawer_groups_metadata_unavailable, Toast.LENGTH_LONG).show()
            } catch (error: SecurityException) {
                onFailure()
                Toast.makeText(context.applicationContext, R.string.drawer_groups_refresh_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun edit(kind: String, id: String? = null, title: String = "", keep: Boolean = false) {
        editorKind = kind
        editorId = id
        editorTitle = title
        editorUsesDefaultTitle = kind == "apps" && groups.appsTabTitle == null
        editorKeep = keep
        editorColor = when (kind) {
            "apps" -> groups.appsTabColor
            "tab" -> groups.tabs.firstOrNull { it.id == id }?.color
            "folder" -> groups.folders.firstOrNull { it.id == id }?.color
            else -> null
        }
        groupColorPickerOpen = false
    }

    val visibleTabIds = remember(groups.orderedTabIds, workProfilePresent) {
        if (workProfilePresent) groups.orderedTabIds else groups.orderedTabIds.filterNot { it == DRAWER_WORK_TAB_ID }
    }

    fun moveTab(id: String, direction: Int) = persist({
        store.update { current ->
            val order = current.orderedTabIds
            val index = order.indexOf(id)
            val candidates = if (direction < 0) index - 1 downTo 0 else index + 1 until order.size
            val destination = candidates.firstOrNull { order[it] != DRAWER_WORK_TAB_ID || workProfilePresent }
            if (index < 0 || destination == null) current else {
                val reordered = order.toMutableList()
                reordered[index] = order[destination]
                reordered[destination] = id
                current.reorderingTabs(reordered)
            }
        }
    })

    val selectedTab = groups.tabs.firstOrNull { it.id == selectedId }
    val selectedFolder = groups.folders.firstOrNull { it.id == selectedId }
    val selectingHiddenApps = selectedId == DRAWER_APPS_TAB_ID
    LaunchedEffect(initialFolderId, selectedFolder) {
        if (initialFolderId != null && selectedFolder == null) onBack()
    }
    if (initialFolderId != null && selectedFolder == null) return
    val selecting = selectingHiddenApps || selectedTab != null || selectedFolder != null
    val back = {
        if (initialFolderId != null) onBack()
        else if (selecting) selectedId = null else onBack()
    }
    BackHandler(onBack = back)

    val scheme = MaterialTheme.colorScheme
    val customStyle = remember(context) { SurfaceStylePreferences(context).get(StyleSurface.SETTINGS) }
    val palette = remember(context) { AppearancePreferences(context) }.palette
    val menuScheme = remember(scheme, customStyle, palette) {
        if (palette == LauncherPalette.VESNA &&
            customStyle.surface == null && customStyle.text == null && customStyle.accent == null
        ) {
            val base = if (scheme.surface.luminance() < 0.5f) LauncherPalette.VESNA.darkScheme else LauncherPalette.VESNA.lightScheme
            val styled = base.withSettingsStyle(customStyle)
            scheme.copy(surfaceContainer = styled.surfaceContainer, onSurface = styled.onSurface)
        } else scheme
    }
    val groupColors = remember(scheme, customStyle) { drawerGroupColors(scheme, customStyle) }
    val dialogColors = remember(scheme, groupColors, customStyle) {
        drawerGroupDialogColors(scheme, groupColors, customStyle)
    }
    val density = LocalDensity.current
    val pageInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val topInset = pageInsets.getTop(density).toFloat()
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    val barController = remember(window, view) { window?.let { WindowCompat.getInsetsController(it, view) } }
    DisposableEffect(barController) {
        val previousStatus = barController?.isAppearanceLightStatusBars
        val previousNavigation = barController?.isAppearanceLightNavigationBars
        onDispose {
            barController?.apply {
                if (previousStatus != null) isAppearanceLightStatusBars = previousStatus
                if (previousNavigation != null) isAppearanceLightNavigationBars = previousNavigation
            }
        }
    }
    SideEffect {
        barController?.isAppearanceLightStatusBars = groupColors.darkStatusIcons
        barController?.isAppearanceLightNavigationBars = groupColors.darkNavigationIcons
    }

    Column(Modifier.fillMaxSize().background(groupColors.page).drawBehind { drawRect(groupColors.toolbar, size = Size(size.width, topInset)) }.windowInsetsPadding(pageInsets)) {
        TopAppBar(
            title = {
                val pageTitle = if (selectingHiddenApps) stringResource(R.string.settings_hide_drawer_apps) else
                    selectedTab?.title ?: selectedFolder?.let { drawerFolderTitle(resources, it) }
                    ?: stringResource(R.string.drawer_groups_title)
                val unnamedGroup = when {
                    pageTitle.isNotBlank() -> null
                    selectedTab != null -> stringResource(R.string.drawer_tab_unnamed)
                    selectedFolder != null -> stringResource(R.string.drawer_folder_unnamed)
                    else -> null
                }
                Text(
                    pageTitle,
                    Modifier.padding(start = 16.dp).semantics { heading(); if (unnamedGroup != null) contentDescription = unnamedGroup },
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(onClick = back, modifier = Modifier.vesnaFocusRing()) {
                    Icon(
                        painterResource(R.drawable.ic_settings_back),
                        contentDescription = stringResource(if (selecting) R.string.drawer_groups_back_list else R.string.drawer_groups_back_drawer),
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = groupColors.toolbar,
                titleContentColor = groupColors.toolbarText,
                navigationIconContentColor = groupColors.toolbarText,
            ),
        )
        if (selecting) {
            val selectedFolderIds = (selectedTab?.folderIds ?: selectedFolder?.folderIds.orEmpty()).toSet()
            val ancestorIds = remember(groups, selectedFolder?.id) { selectedFolder?.let { groups.folderAncestors(it.id) }.orEmpty() }
            val selectedApps = when {
                selectingHiddenApps -> hiddenApps
                selectedTab != null -> selectedTab.apps.toSet()
                selectedFolder != null && discovered != null -> groups.folderApps(selectedFolder.id, discovered).toSet()
                else -> emptySet()
            }
            val selectorApps = if (selectingHiddenApps) apps else safeApps
            val orderedApps = remember(selectorApps, availableSerials, selectingHiddenApps, personalSerial) {
                (if (selectingHiddenApps) selectorApps.filter { it.key.userSerial in availableSerials && it.key.shortcutId == null } else selectorApps)
                    .distinctBy { it.key }.sortedWith(
                        compareBy<LauncherApp> { it.label.lowercase(Locale.ROOT) }
                            .thenBy { if (it.key.userSerial == personalSerial) 0 else 1 }
                            .thenBy { it.key.userSerial }.thenBy { it.key.packageName }.thenBy { it.key.className },
                    )
            }
            val blockedApps = remember(groups.tabs, selectedTab) {
                if (selectedTab == null) emptySet() else groups.tabs
                    .asSequence()
                    .filter { it.id != selectedTab.id && !it.keepAppsInMain }
                    .flatMap { it.apps.asSequence() }
                    .toSet()
            }
            val visibleApps = remember(orderedApps, blockedApps, selectedApps) {
                if (blockedApps.isEmpty()) orderedApps
                else orderedApps.filter { it.key !in blockedApps || it.key in selectedApps }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (!selectingHiddenApps) {
                    items(groups.folders, key = { "folder:${it.id}" }) { folder ->
                        val blocked = selectedFolder != null && (folder.id == selectedFolder.id || folder.id in ancestorIds)
                        val profile = when {
                            selectedFolder != null && folder.id == selectedFolder.id -> stringResource(R.string.drawer_nested_self)
                            blocked -> stringResource(R.string.drawer_nested_cycle)
                            !folder.enabled || (folder.smartCategory != null && !groups.smartFoldersEnabled) -> stringResource(R.string.drawer_nested_disabled)
                            else -> null
                        }
                        SelectionRow(
                            colors = groupColors,
                            label = drawerFolderTitle(resources, folder),
                            profile = profile,
                            checked = folder.id in selectedFolderIds,
                            isFolder = true,
                            enabled = !blocked,
                            onChange = { checked ->
                                persist({ store.update { current ->
                                    if (selectedTab != null) current.withTabFolder(selectedTab.id, folder.id, checked)
                                    else current.withFolderReference(requireNotNull(selectedFolder).id, folder.id, checked)
                                } })
                            },
                        )
                    }
                }
                if (!selectingHiddenApps && discovered == null) {
                    item { Text(stringResource(R.string.drawer_groups_loading), Modifier.padding(24.dp)) }
                } else if (selectedFolder?.smartCategory != null && !metadataComplete) {
                    item { MetadataUnavailableNotice(onRetryDiscovery) }
                } else {
                    items(visibleApps, key = { "app:${it.key.packageName}:${it.key.className}:${it.key.userSerial}:${it.key.shortcutId}" }) { app ->
                        SelectionRow(
                            colors = groupColors,
                            label = app.label,
                            profile = stringResource(when {
                                personalSerial == null -> R.string.drawer_groups_profile_unknown
                                app.key.userSerial == personalSerial -> R.string.drawer_groups_personal_profile
                                app.key.userSerial in legacyOtherSerials -> R.string.drawer_groups_other_profile
                                else -> R.string.drawer_groups_work_profile
                            }),
                            app = app,
                            checked = app.key in selectedApps,
                            onChange = { checked ->
                                if (selectingHiddenApps) {
                                    persist({
                                        if (app.key.userSerial in latestAvailableSerials &&
                                            app.key.userSerial in (profileSource?.let {
                                                settingsProfileAccess(context, setOf(app.key.userSerial), it.lifecycle, it)
                                            } ?: drawerProfileAccess(context, setOf(app.key.userSerial))).availableSerials &&
                                            app.key.userSerial in latestAvailableSerials
                                        ) {
                                            val current = drawerPreferences.hiddenApps
                                            drawerPreferences.hiddenApps = if (checked) current + app.key else current - app.key
                                        }
                                    })
                                } else {
                                    val tabId = selectedTab?.id
                                    val folderId = selectedFolder?.id
                                    persist({ store.update { current ->
                                        if (app.key.userSerial !in latestAvailableSerials ||
                                            app.key.userSerial !in (profileSource?.let {
                                                settingsProfileAccess(context, setOf(app.key.userSerial), it.lifecycle, it)
                                            } ?: drawerProfileAccess(context, setOf(app.key.userSerial))).availableSerials || app.key in latestHiddenApps ||
                                            (app.key.shortcutId != null && app.key.copy(shortcutId = null) in latestHiddenApps)
                                        ) current
                                        else if (tabId != null) current.withTabApp(tabId, app.key, checked)
                                        else current.withFolderApp(requireNotNull(folderId), app.key, checked)
                                    } })
                                }
                            },
                        )
                    }
                }
            }
        } else {
            val appLabels = remember(safeApps) { safeApps.associate { it.key to it.label } }
            val foldersById = remember(groups.folders) { groups.folders.associateBy { it.id } }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(top = 4.dp)) {
                item(key = "tabs-heading") {
                    GroupsHeading(R.string.drawer_groups_tabs, R.string.drawer_groups_add_tab, colors = groupColors) { edit("newTab") }
                }
                items(visibleTabIds, key = { "tab:$it" }) { id ->
                    val tab = groups.tabs.firstOrNull { it.id == id }
                    val name = when (id) {
                        DRAWER_APPS_TAB_ID -> groups.appsTabTitle ?: stringResource(R.string.drawer_tab_apps)
                        DRAWER_WORK_TAB_ID -> stringResource(R.string.drawer_tab_work)
                        else -> tab?.title.orEmpty()
                    }
                    val summary = when (id) {
                        DRAWER_APPS_TAB_ID -> stringResource(R.string.drawer_groups_apps_summary)
                        DRAWER_WORK_TAB_ID -> stringResource(if (hasWorkProfile) R.string.drawer_groups_work_summary else R.string.drawer_groups_work_unavailable)
                        else -> groupSummary(tab?.apps.orEmpty(), appLabels, tab?.folderIds.orEmpty().mapNotNull { folderId ->
                            foldersById[folderId]?.let { drawerFolderTitle(resources, it) }
                        })
                    }
                    GroupRow(
                        title = name,
                        summary = summary,
                        unnamedTitle = R.string.drawer_tab_unnamed,
                        glyph = when (id) {
                            DRAWER_APPS_TAB_ID -> GroupGlyph.APPS
                            DRAWER_WORK_TAB_ID -> GroupGlyph.WORK
                            else -> GroupGlyph.FOLDER
                        },
                        actions = buildList {
                            if (id == DRAWER_APPS_TAB_ID) {
                                add(GroupAction(R.string.drawer_groups_edit) { edit("apps", DRAWER_APPS_TAB_ID, name) })
                                add(GroupAction(R.string.settings_hide_drawer_apps) { selectedId = DRAWER_APPS_TAB_ID })
                            } else if (tab != null) {
                                add(GroupAction(R.string.drawer_groups_edit) { edit("tab", tab.id, tab.title, tab.keepAppsInMain) })
                                add(GroupAction(R.string.drawer_groups_select_apps) { selectedId = tab.id })
                                add(GroupAction(R.string.drawer_groups_delete) { deleteId = tab.id; deleteIsTab = true })
                            }
                            val index = visibleTabIds.indexOf(id)
                            if (index > 0) add(GroupAction(R.string.drawer_groups_move_up) { moveTab(id, -1) })
                            if (index < visibleTabIds.lastIndex) add(GroupAction(R.string.drawer_groups_move_down) { moveTab(id, 1) })
                        },
                        onClick = if (tab == null) null else { { selectedId = tab.id } },
                        colors = groupColors,
                        menuScheme = menuScheme,
                        onMove = { moveTab(id, it) },
                    )
                }
                item(key = "folders-heading") {
                    GroupsHeading(R.string.drawer_groups_folders, R.string.drawer_groups_add_folder, colors = groupColors) { edit("newFolder") }
                }
                if (!profilesAvailable) {
                    item { Text(stringResource(if (workProfilePresent) R.string.drawer_groups_work_conversion_blocked else R.string.drawer_groups_profile_unknown), Modifier.padding(16.dp)) }
                }
                if (discovered != null && !metadataComplete) {
                    item { MetadataUnavailableNotice(onRetryDiscovery) }
                }
                items(groups.folders, key = { "folder:${it.id}" }) { folder ->
                    val title = drawerFolderTitle(resources, folder)
                    val members = if (discovered == null) null else groups.folderApps(folder.id, discovered)
                    val summary = when {
                        members == null -> stringResource(R.string.drawer_groups_loading)
                        folder.smartCategory != null && !metadataComplete -> stringResource(R.string.drawer_groups_metadata_unavailable)
                        else -> groupSummary(members, appLabels, folder.folderIds.mapNotNull { id -> foldersById[id]?.let { drawerFolderTitle(resources, it) } })
                    }
                    val disabledSmartFolder = folder.smartCategory != null && !folder.enabled
                    GroupRow(
                        title = title,
                        summary = summary,
                        unnamedTitle = R.string.drawer_folder_unnamed,
                        glyph = if (folder.smartCategory != null) GroupGlyph.SMART else GroupGlyph.FOLDER,
                        actions = buildList {
                            if (!disabledSmartFolder) {
                                add(GroupAction(R.string.drawer_groups_edit) { edit("folder", folder.id, title, folder.keepAppsInMain) })
                                add(GroupAction(R.string.drawer_groups_select_apps) { selectedId = folder.id })
                            }
                            add(GroupAction(if (folder.enabled) R.string.drawer_groups_disable else R.string.drawer_groups_enable) {
                                persist({ store.update { current -> current.copy(folders = current.folders.map {
                                    if (it.id == folder.id) it.copy(enabled = !it.enabled) else it
                                }) } })
                            })
                            if (!disabledSmartFolder) {
                                add(GroupAction(R.string.drawer_groups_convert, discovered != null && metadataComplete && profilesAvailable) {
                                    persist({ onConvert(folder, title) })
                                })
                            }
                            if (folder.smartCategory == null) {
                                add(GroupAction(R.string.drawer_groups_delete) { deleteId = folder.id; deleteIsTab = false })
                            }
                        },
                        onClick = if (disabledSmartFolder) null else { { selectedId = folder.id } },
                        colors = groupColors,
                        menuScheme = menuScheme,
                        folderEnabled = folder.enabled && (folder.smartCategory == null || groups.smartFoldersEnabled),
                    )
                }
            }
        }
    }

    if (editorKind.isNotEmpty()) {
        val creating = editorKind == "newTab" || editorKind == "newFolder"
        val editingApps = editorKind == "apps"
        val editingTab = editorKind == "tab" || editorKind == "newTab"
        val editingSmartFolder = editorKind == "folder" &&
            groups.folders.firstOrNull { it.id == editorId }?.smartCategory != null
        fun save(selectAfter: Boolean) {
            if (editorSaving) return
            val title = editorTitle.trim()
            if (editingSmartFolder && title.isEmpty()) return
            val id = editorId
            val keep = editorKeep
            val color = editorColor
            val useDefaultTitle = editorUsesDefaultTitle
            val kind = editorKind
            editorSaving = true
            persist({
                when (kind) {
                    "newTab" -> {
                        val saved = store.addTab(DrawerTab(title = title, keepAppsInMain = keep, color = color))
                        if (saved.tabs.size == 1) drawerPreferences.showTabBarForFirstCustomTab()
                    }
                    "newFolder" -> store.addFolder(DrawerFolder(title = title, keepAppsInMain = keep, color = color))
                    "apps" -> store.update { current -> current.copy(appsTabTitle = if (useDefaultTitle) null else title, appsTabColor = color) }
                    "tab" -> store.update { current -> current.copy(tabs = current.tabs.map {
                        if (it.id == id) it.copy(title = title, keepAppsInMain = keep, color = color) else it
                    }) }
                    "folder" -> store.update { current -> current.copy(folders = current.folders.map {
                        if (it.id == id) it.copy(title = if (it.title == null && title == drawerFolderTitle(resources, it)) null else title, keepAppsInMain = keep, color = color) else it
                    }) }
                }
            }, onFailure = { editorSaving = false }) {
                editorSaving = false
                editorKind = ""
                if (selectAfter) selectedId = id
            }
        }
        MaterialTheme(colorScheme = dialogColors) {
            Dialog(
                onDismissRequest = { if (!editorSaving) editorKind = "" },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
                DisposableEffect(dialogWindow) {
                    val previous = dialogWindow?.attributes?.softInputMode
                    if (previous != null) {
                        dialogWindow?.setSoftInputMode(
                            (previous and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE.inv()) or
                                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
                        )
                    }
                    onDispose { if (previous != null) dialogWindow?.setSoftInputMode(previous) }
                }
                val normalDim = remember(dialogWindow) { dialogWindow?.attributes?.dimAmount }
                DisposableEffect(dialogWindow, groupColorPickerOpen) {
                    if (normalDim != null) dialogWindow?.setDimAmount(if (groupColorPickerOpen) 0f else normalDim)
                    onDispose { if (normalDim != null) dialogWindow?.setDimAmount(normalDim) }
                }
                Surface(
                    modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 560.dp).fillMaxWidth().alpha(if (groupColorPickerOpen) 0f else 1f).then(if (groupColorPickerOpen) Modifier.clearAndSetSemantics {} else Modifier),
                    shape = RoundedCornerShape(2.dp),
                    color = groupColors.page,
                    tonalElevation = 0.dp,
                ) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp),
                    ) {
                        Text(
                            stringResource(if (!creating) R.string.drawer_groups_edit else if (editingTab) R.string.drawer_groups_add_tab else R.string.drawer_groups_add_folder),
                            color = groupColors.text,
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.SansSerif, fontSize = 20.sp, fontWeight = FontWeight.Medium),
                        )
                        Spacer(Modifier.height(16.dp))
                        val keyboard = LocalSoftwareKeyboardController.current
                        val focusManager = LocalFocusManager.current
                        val colorState = editorColor?.let {
                            stringResource(R.string.settings_style_color_value, String.format(Locale.ROOT, "#%06X", it and 0xFFFFFF))
                        } ?: stringResource(R.string.settings_style_theme_default)
                        val titleHint = stringResource(R.string.drawer_groups_title_hint)
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val endInset = if (maxWidth < 220.dp) 8.dp else 28.dp
                            Row(
                                Modifier.fillMaxWidth().padding(start = 8.dp, end = endInset),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicTextField(
                                    value = editorTitle,
                                    onValueChange = { editorTitle = it; if (editingApps) editorUsesDefaultTitle = false },
                                    modifier = Modifier.weight(1f).semantics { contentDescription = titleHint },
                                    singleLine = true,
                                    textStyle = TextStyle(color = groupColors.text, fontFamily = FontFamily.SansSerif, fontSize = 16.sp),
                                    cursorBrush = SolidColor(groupColors.accent),
                                    decorationBox = { inner ->
                                        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.CenterStart) {
                                            Column(Modifier.fillMaxWidth()) {
                                                Box(Modifier.fillMaxWidth()) {
                                                    if (editorTitle.isEmpty()) {
                                                        Text(titleHint, Modifier.clearAndSetSemantics {}, color = groupColors.detail, fontSize = 16.sp)
                                                    }
                                                    inner()
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Box(Modifier.fillMaxWidth().height(1.dp).background(groupColors.accent))
                                            }
                                        }
                                    },
                                )
                                Spacer(Modifier.width(12.dp))
                                val fill = editorColor?.let(::Color) ?: groupColors.page
                                val pickerLabel = stringResource(R.string.settings_style_color_picker)
                                val focusRequester = remember { FocusRequester() }
                                var pickerFocused by remember { mutableStateOf(false) }
                                val openPicker = {
                                    keyboard?.hide()
                                    focusManager.clearFocus()
                                    groupColorPickerOpen = true
                                }
                                IconButton(
                                    onClick = openPicker,
                                    enabled = !editorSaving,
                                    modifier = Modifier.size(48.dp).vesnaFocusRing()
                                        .focusRequester(focusRequester)
                                        .onFocusChanged { pickerFocused = it.isFocused }
                                        .clearAndSetSemantics {
                                            contentDescription = pickerLabel
                                            stateDescription = colorState
                                            role = Role.Button
                                            if (editorSaving) {
                                                disabled()
                                            } else {
                                                focused = pickerFocused
                                                requestFocus { focusRequester.requestFocus() }
                                                onClick { openPicker(); true }
                                            }
                                        },
                                ) {
                                    Box(
                                        Modifier.size(32.dp).border(1.dp, groupColors.detail, CircleShape).clip(CircleShape).background(fill),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (editorColor == null) {
                                            Canvas(Modifier.fillMaxSize()) {
                                                val shade = Path().apply {
                                                    moveTo(0f, 0f)
                                                    lineTo(size.width, size.height)
                                                    lineTo(0f, size.height)
                                                    close()
                                                }
                                                drawPath(shade, groupColors.detail.copy(alpha = .4f))
                                            }
                                        }
                                        Text("A", color = if (editorColor == null) groupColors.text else Color(readableStyleColor(android.graphics.Color.BLACK, fill.toArgb())))
                                    }
                                }
                            }
                        }
                        if (!editingApps) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .toggleable(editorKeep, role = Role.Checkbox) { editorKeep = it },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = editorKeep, onCheckedChange = null)
                                Text(stringResource(R.string.drawer_groups_keep_main), Modifier.padding(start = 8.dp))
                            }
                        }
                        if (editingApps) Spacer(Modifier.height(24.dp))
                        DrawerGroupEditorActions(
                            creating = creating,
                            editingApps = editingApps,
                            enabled = !editorSaving,
                            canSave = !editorSaving && (!editingSmartFolder || editorTitle.isNotBlank()),
                            onSelectApps = { keyboard?.hide(); focusManager.clearFocus(force = true); save(true) },
                            onCancel = { keyboard?.hide(); focusManager.clearFocus(force = true); editorKind = "" },
                            onSave = { keyboard?.hide(); focusManager.clearFocus(force = true); save(false) },
                        )
                    }
                }
            }
            if (groupColorPickerOpen) {
                DrawerColorPickerSheet(
                    initialColor = editorColor,
                    onConfirm = { editorColor = it; groupColorPickerOpen = false },
                    onDismiss = { groupColorPickerOpen = false },
                )
            }
        }
    }

    val deletingTab = groups.tabs.firstOrNull { it.id == deleteId }
    val deletingFolder = groups.folders.firstOrNull { it.id == deleteId }
    if (deleteId != null && (deletingTab != null || deletingFolder != null)) {
        val unnamedTab = stringResource(R.string.drawer_tab_unnamed)
        val unnamedFolder = stringResource(R.string.drawer_folder_unnamed)
        val title = deletingTab?.title?.ifBlank { unnamedTab }
            ?: drawerFolderTitle(resources, requireNotNull(deletingFolder)).ifBlank { unnamedFolder }
        val deleteTitle = stringResource(R.string.drawer_groups_delete_title, title)
        val deleteMessage = stringResource(R.string.drawer_groups_delete_message)
        val deleteLabel = stringResource(R.string.drawer_groups_delete)
        val cancelLabel = stringResource(R.string.drawer_groups_cancel)
        AlertDialog(
            onDismissRequest = { if (!deleteSaving) deleteId = null },
            title = { Text(deleteTitle) },
            text = { Text(deleteMessage) },
            confirmButton = {
                TextButton(onClick = {
                    val id = requireNotNull(deleteId)
                    val isTab = deleteIsTab
                    deleteSaving = true
                    persist({ if (isTab) store.removeTab(id) else store.removeFolder(id) }, onFailure = { deleteSaving = false }) {
                        deleteSaving = false
                        deleteId = null
                    }
                }, enabled = !deleteSaving) { Text(deleteLabel) }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }, enabled = !deleteSaving) { Text(cancelLabel) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DrawerGroupEditorActions(
    creating: Boolean,
    editingApps: Boolean,
    enabled: Boolean,
    canSave: Boolean,
    onSelectApps: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        if (!creating) {
            val defaultPadding = ButtonDefaults.TextButtonContentPadding
            val contentPadding = if (editingApps) remember(defaultPadding) {
                PaddingValues(
                    start = 0.dp,
                    top = defaultPadding.calculateTopPadding(),
                    end = defaultPadding.calculateRightPadding(LayoutDirection.Ltr),
                    bottom = defaultPadding.calculateBottomPadding(),
                )
            } else defaultPadding
            TextButton(
                onClick = onSelectApps,
                enabled = canSave,
                contentPadding = contentPadding,
            ) {
                Text(stringResource(if (editingApps) R.string.settings_hide_drawer_apps else R.string.drawer_groups_select_apps).uppercase(locale))
            }
        }
        if (editingApps) Spacer(Modifier.weight(1f))
        TextButton(onClick = onCancel, enabled = enabled) {
            Text(stringResource(R.string.drawer_groups_cancel).uppercase(locale))
        }
        TextButton(onClick = onSave, enabled = canSave) {
            Text(stringResource(if (creating) R.string.drawer_groups_add else R.string.drawer_groups_ok).uppercase(locale))
        }
    }
}

private enum class GroupGlyph { APPS, WORK, FOLDER, SMART }

private data class GroupAction(@StringRes val label: Int, val enabled: Boolean = true, val invoke: () -> Unit)
internal data class GroupColors(val page: Color, val text: Color, val detail: Color, val accent: Color, val toolbar: Color, val toolbarText: Color, val darkStatusIcons: Boolean, val darkNavigationIcons: Boolean)

internal fun drawerGroupColors(scheme: ColorScheme, customStyle: SurfaceStyle): GroupColors {
    val dark = scheme.surface.luminance() < 0.5f
    val page = customStyle.surface?.let(::Color) ?: if (dark) Color(0xFF121212) else Color.White
    val text = customStyle.text?.let { Color(customStyle.readableText(it, page.toArgb())) }
        ?: if (dark) Color.White else Color(0xFF212121)
    val detail = if (customStyle.text != null) text.copy(alpha = 0.7f)
        else if (dark) Color(0xFFBDBDBD) else Color(0xFF757575)
    val accent = customStyle.accent?.let { Color(customStyle.effectiveAccent(it, page.toArgb())) }
        ?: Color(0xFFD64526)
    val toolbar = when {
        customStyle.surface != null -> scheme.surfaceContainer
        dark -> Color(0xFF303030)
        else -> accent
    }
    val toolbarText = if (customStyle.surface != null || customStyle.text != null || customStyle.accent != null) {
        Color(readableStyleColor(customStyle.text ?: if (customStyle.surface == null) Color.White.toArgb() else scheme.onSurface.toArgb(), toolbar.toArgb(), customStyle.minimumTextContrast))
    } else Color.White
    val darkStatusIcons = if (customStyle.surface == null && customStyle.accent == null) false
        else readableStyleColor(Color.White.toArgb(), toolbar.toArgb()) == Color.Black.toArgb()
    val darkNavigationIcons = readableStyleColor(Color.White.toArgb(), page.toArgb()) == Color.Black.toArgb()
    return GroupColors(page, text, detail, accent, toolbar, toolbarText, darkStatusIcons, darkNavigationIcons)
}

internal fun drawerGroupDialogColors(scheme: ColorScheme, groupColors: GroupColors, customStyle: SurfaceStyle): ColorScheme {
    val action = gestureReadableColor(groupColors.accent, groupColors.text, groupColors.page, customStyle.minimumTextContrast)
    val actionInk = Color(readableStyleColor(groupColors.text.toArgb(), action.toArgb(), customStyle.minimumTextContrast))
    return scheme.copy(
        primary = action,
        onPrimary = actionInk,
        secondary = action,
        onSecondary = actionInk,
        surface = groupColors.page,
        onSurface = groupColors.text,
        surfaceContainer = groupColors.page,
        surfaceContainerHigh = groupColors.page,
        surfaceContainerHighest = groupColors.page,
        onSurfaceVariant = groupColors.detail,
        outline = groupColors.detail,
        surfaceTint = Color.Transparent,
    )
}

@Composable
private fun MetadataUnavailableNotice(onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.drawer_groups_metadata_unavailable), Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text(stringResource(R.string.drawer_groups_retry)) }
    }
}

@Composable
private fun GroupsHeading(title: Int, addLabel: Int, colors: GroupColors, onAdd: () -> Unit) {
    val addDescription = stringResource(addLabel)
    Row(
        Modifier.fillMaxWidth().padding(start = 72.dp, end = 12.dp).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(title), Modifier.weight(1f).semantics { heading() },
            color = colors.text, fontFamily = FontFamily.SansSerif, fontSize = 16.sp,
            lineHeight = 20.sp, fontWeight = FontWeight.Medium,
        )
        IconButton(onClick = onAdd, modifier = Modifier.size(48.dp).vesnaFocusRing().semantics { contentDescription = addDescription }) {
            Canvas(Modifier.size(16.dp)) {
                drawRoundRect(colors.text, cornerRadius = CornerRadius(1.5.dp.toPx()))
                val stroke = 1.8.dp.toPx()
                drawLine(colors.page, Offset(size.width * .25f, size.height * .5f), Offset(size.width * .75f, size.height * .5f), stroke)
                drawLine(colors.page, Offset(size.width * .5f, size.height * .25f), Offset(size.width * .5f, size.height * .75f), stroke)
            }
        }
    }
}

@Composable
private fun GroupRow(
    title: String,
    summary: String,
    unnamedTitle: Int,
    glyph: GroupGlyph,
    actions: List<GroupAction>,
    onClick: (() -> Unit)?,
    colors: GroupColors,
    menuScheme: ColorScheme,
    onMove: ((Int) -> Unit)? = null,
    folderEnabled: Boolean? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val state = folderEnabled?.let {
        stringResource(if (it) R.string.settings_wallpaper_scroll_on else R.string.settings_wallpaper_scroll_off)
    }
    val muted = folderEnabled == false
    val accessibleTitle = if (title.isBlank()) stringResource(unnamedTitle) else title
    val resources = LocalResources.current
    // Popup windows have their own composition locals.
    val configuration = LocalConfiguration.current
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.vesnaFocusRing().clickable(onClick = onClick))
            .semantics {
                if (state != null) stateDescription = state
                if (title.isBlank()) contentDescription = accessibleTitle
            }
            .heightIn(min = if (glyph == GroupGlyph.SMART) 64.dp else 72.dp).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DrawerGroupIcon(glyph, colors.accent, colors.page, muted)
        Spacer(Modifier.width(32.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            if (title.isEmpty()) {
                Spacer(Modifier.height(with(LocalDensity.current) { 20.sp.toDp() }))
            } else {
                Text(
                    title, color = colors.text.copy(alpha = if (muted) 0.54f else 1f),
                    fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 20.sp,
                )
            }
            Text(
                summary, color = colors.detail.copy(alpha = if (muted) 0.54f else 1f),
                fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 18.sp,
                fontStyle = if (summary == stringResource(R.string.drawer_groups_empty)) FontStyle.Italic else FontStyle.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp).vesnaFocusRing()) {
                Icon(painterResource(R.drawable.ic_popup_more), stringResource(R.string.drawer_groups_options, accessibleTitle), tint = colors.text)
            }
            // The container role must not receive a second tonal overlay when it equals the customized surface.
            MaterialTheme(colorScheme = menuScheme) {
                CompositionLocalProvider(LocalTonalElevationEnabled provides false) {
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.widthIn(min = 196.dp), offset = DpOffset(60.dp, 0.dp)) {
                        actions.forEach { action ->
                            val label = remember(resources, configuration, action.label) { resources.getString(action.label) }
                            DropdownMenuItem(text = { Text(label) }, enabled = action.enabled, onClick = { menu = false; action.invoke() })
                        }
                    }
                }
            }
        }
        if (onMove == null) {
            Spacer(Modifier.width(48.dp))
        } else {
            val latestMove by rememberUpdatedState(onMove)
            val threshold = with(LocalDensity.current) { 56.dp.toPx() }
            val moveUp = stringResource(R.string.drawer_groups_move_up)
            val moveDown = stringResource(R.string.drawer_groups_move_down)
            val moveHandle = stringResource(R.string.drawer_groups_move_handle, accessibleTitle)
            Box(
                Modifier.size(48.dp)
                    .semantics {
                        contentDescription = moveHandle
                        customActions = listOf(
                            CustomAccessibilityAction(moveUp) { latestMove(-1); true },
                            CustomAccessibilityAction(moveDown) { latestMove(1); true },
                        )
                    }
                    .pointerInput(title, threshold) {
                        var distance = 0f
                        detectVerticalDragGestures(
                            onDragEnd = { distance = 0f },
                            onDragCancel = { distance = 0f },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                distance += amount
                                while (kotlin.math.abs(distance) >= threshold) {
                                    val direction = if (distance > 0f) 1 else -1
                                    latestMove(direction)
                                    distance -= direction * threshold
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(16.dp)) {
                    val stroke = 1.4.dp.toPx()
                    drawLine(colors.text, Offset(size.width * .22f, size.height * .4f), Offset(size.width * .78f, size.height * .4f), stroke)
                    drawLine(colors.text, Offset(size.width * .22f, size.height * .6f), Offset(size.width * .78f, size.height * .6f), stroke)
                }
            }
        }
    }
}

@Composable
private fun DrawerGroupIcon(
    glyph: GroupGlyph,
    accent: Color = MaterialTheme.colorScheme.primary,
    onColor: Color = MaterialTheme.colorScheme.onPrimary,
    muted: Boolean = false,
) {
    val color = accent.copy(alpha = if (muted) 0.42f else 1f)
    val path = remember(glyph) {
        when (glyph) {
            GroupGlyph.SMART -> Path().apply {
                moveTo(12f, 5f); lineTo(13.5f, 9.5f); lineTo(18f, 11f)
                lineTo(13.5f, 12.5f); lineTo(12f, 17f); lineTo(10.5f, 12.5f)
                lineTo(6f, 11f); lineTo(10.5f, 9.5f); close()
            }
            GroupGlyph.FOLDER, GroupGlyph.APPS -> Path().apply {
                moveTo(2f, 6f); lineTo(10f, 6f); lineTo(12f, 8f)
                lineTo(22f, 8f); lineTo(22f, 19f); lineTo(2f, 19f); close()
            }
            GroupGlyph.WORK -> null
        }
    }
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            when (glyph) {
                GroupGlyph.SMART -> {
                    drawCircle(color, radius = 9f, center = Offset(12f, 12f), style = Stroke(width = 1.8f))
                    drawPath(requireNotNull(path), color)
                }
                GroupGlyph.WORK -> {
                    drawRoundRect(color, topLeft = Offset(3f, 8f), size = Size(18f, 13f), cornerRadius = CornerRadius(1.5f))
                    drawRoundRect(color, topLeft = Offset(8f, 4f), size = Size(8f, 6f), cornerRadius = CornerRadius(2f), style = Stroke(width = 2f))
                }
                GroupGlyph.FOLDER, GroupGlyph.APPS -> {
                    drawPath(requireNotNull(path), color)
                    if (glyph == GroupGlyph.APPS) drawCircle(onColor, radius = 2f, center = Offset(9f, 12f))
                }
            }
        }
    }
}

@Composable
private fun SelectionRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    colors: GroupColors,
    profile: String? = null,
    app: LauncherApp? = null,
    isFolder: Boolean = false,
    enabled: Boolean = true,
) {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val icon = remember(app?.icon, resources, configuration) { app?.icon?.constantState?.newDrawable(resources)?.mutate() }
    val unnamedFolder = if (isFolder && label.isBlank()) stringResource(R.string.drawer_folder_unnamed) else null
    val focusRequester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val labelModifier = if (unnamedFolder == null) Modifier else Modifier.vesnaFocusRing()
        .focusRequester(focusRequester)
        .onFocusChanged { hasFocus = it.isFocused }
        .clearAndSetSemantics {
            contentDescription = unnamedFolder
            role = Role.Checkbox
            toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            if (profile != null) stateDescription = profile
            if (enabled) {
                focused = hasFocus
                requestFocus { focusRequester.requestFocus() }
                onClick { onChange(!checked); true }
            } else {
                disabled()
            }
        }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = colors.page, headlineColor = colors.text, supportingColor = colors.detail),
        headlineContent = { Text(label) },
        supportingContent = if (profile == null) null else { { Text(profile) } },
        leadingContent = {
            if (isFolder) {
                DrawerGroupIcon(GroupGlyph.FOLDER, colors.accent, colors.page)
            } else if (icon != null) {
                AndroidView(
                    factory = { context -> ImageView(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
                    modifier = Modifier.size(40.dp),
                    update = { it.setImageDrawable(icon) },
                )
            }
        },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = labelModifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
    )
}

@Composable
private fun groupSummary(keys: List<AppKey>, labels: Map<AppKey, String>, folders: List<String>): String {
    val names = folders + keys.mapNotNull { labels[it] }
    return names.take(3).joinToString().ifEmpty { stringResource(R.string.drawer_groups_empty) }
}

internal fun drawerFolderTitle(context: Context, folder: DrawerFolder): String = drawerFolderTitle(context.resources, folder)

private fun drawerFolderTitle(resources: Resources, folder: DrawerFolder): String = folder.title ?: resources.getString(
    when (requireNotNull(folder.smartCategory)) {
        DrawerSmartCategory.ENTERTAINMENT -> R.string.drawer_group_entertainment
        DrawerSmartCategory.FINANCE -> R.string.drawer_group_finance
        DrawerSmartCategory.FOOD -> R.string.drawer_group_food
        DrawerSmartCategory.GAMES -> R.string.drawer_group_games
        DrawerSmartCategory.SHOPPING -> R.string.drawer_group_shopping
        DrawerSmartCategory.SOCIAL -> R.string.drawer_group_social
        DrawerSmartCategory.TRAVEL -> R.string.drawer_group_travel
    },
)

private fun <T> List<T>.withSelection(item: T, selected: Boolean): List<T> =
    if (selected) if (item in this) this else this + item else filterNot { it == item }

internal fun DrawerGroups.withTabApp(tabId: String, key: AppKey, selected: Boolean): DrawerGroups {
    val destination = tabs.firstOrNull { it.id == tabId }
    if (selected && destination != null && key !in destination.apps &&
        tabs.any { it.id != tabId && !it.keepAppsInMain && key in it.apps }
    ) return this
    return copy(
        tabs = tabs.map { if (it.id == tabId) it.copy(apps = it.apps.withSelection(key, selected)) else it },
    )
}

internal fun DrawerGroups.withTabFolder(tabId: String, folderId: String, selected: Boolean): DrawerGroups =
    if (selected && folders.none { it.id == folderId }) this else copy(
        tabs = tabs.map { if (it.id == tabId) it.copy(folderIds = it.folderIds.withSelection(folderId, selected)) else it },
    )

internal fun DrawerGroups.withFolderApp(folderId: String, key: AppKey, selected: Boolean): DrawerGroups = copy(
    folders = folders.map { folder ->
        if (folder.id != folderId) folder else if (folder.smartCategory == null) {
            folder.copy(
                includedApps = folder.includedApps.withSelection(key, selected),
                memberOrder = if (selected) folder.memberOrder else folder.memberOrder.filterNot { it == key },
            )
        } else {
            folder.copy(
                includedApps = folder.includedApps.withSelection(key, selected),
                excludedApps = folder.excludedApps.withSelection(key, !selected),
                memberOrder = if (selected) folder.memberOrder else folder.memberOrder.filterNot { it == key },
            )
        }
    },
)

private class DrawerProfilesUnavailableException : Exception()
private class DrawerMetadataUnavailableException : Exception()
