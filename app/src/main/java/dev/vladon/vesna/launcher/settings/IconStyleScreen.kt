package dev.vladon.vesna.launcher.settings

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.drawerProfileIntentFilter
import dev.vladon.vesna.launcher.platform.IconPackInfo
import dev.vladon.vesna.launcher.ui.shapedIconDrawable
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IconStyleScreen(
    onBack: () -> Unit,
    shape: IconShapeMode,
    onShapeSelected: (IconShapeMode) -> Unit,
    iconPack: String,
    iconPacks: List<IconPackInfo>,
    onIconPackSelected: (String) -> Unit,
    searchTarget: Int?,
) {
    val context = LocalContext.current
    val appearance = remember(context) { AppearancePreferences(context) }
    var custom by remember(appearance) { mutableStateOf(appearance.customIconShape) }
    var themeDialog by remember { mutableStateOf(false) }
    val samples = iconStylePreviewApps(iconPack)
    val wallpaperActive = rememberFolderWallpaperPreview()
    val chrome = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    val appBarColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 1f)
    val density = LocalDensity.current
    val topInset = WindowInsets.safeDrawing.getTop(density).toFloat()
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    var previewBounds by remember { mutableStateOf<Rect?>(null) }
    BackHandler(onBack = onBack)
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { rootPosition = it.positionInRoot() }.drawBehind {
            drawWallpaperPreviewMask(chrome, wallpaperPreviewOpening(previewBounds, rootPosition, wallpaperActive))
            drawRect(appBarColor, size = Size(size.width, topInset))
        },
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(stringResource(R.string.settings_icon_style), Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                val previewHeight = minOf(150.dp, maxHeight * .35f)
                Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                    IconStylePreview(samples, shape, custom, wallpaperActive,
                        Modifier.fillMaxWidth().height(previewHeight).onGloballyPositioned { previewBounds = it.boundsInRoot() })
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        SearchTarget(searchTarget == R.string.settings_icon_pack || searchTarget == R.string.settings_icon_style) {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.settings_icon_theme), style = MaterialTheme.typography.titleMedium) },
                                supportingContent = { Text(stringResource(R.string.settings_icon_theme_detail)) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).vesnaFocusRing()
                                    .clickable(role = Role.Button) { themeDialog = true },
                            )
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
                        SearchTarget(searchTarget == R.string.settings_icon_shape) {
                            Column {
                                Text(stringResource(R.string.settings_icon_shape),
                                    Modifier.padding(start = 16.dp, top = 12.dp, bottom = 16.dp).semantics { heading() },
                                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                IconShapePicker(shape, custom, onShapeSelected) {
                                    custom = it
                                    appearance.customIconShape = it
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
    if (themeDialog) {
        AlertDialog(
            onDismissRequest = { themeDialog = false },
            title = { Text(stringResource(R.string.settings_icon_theme)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    val systemSelected = iconPacks.none { it.packageName == iconPack }
                    ThemeChoice(stringResource(R.string.settings_icon_pack_system), systemSelected) {
                        onIconPackSelected(AppearancePreferences.SYSTEM_ICON_PACK)
                        themeDialog = false
                    }
                    iconPacks.forEach { pack ->
                        ThemeChoice(pack.label, pack.packageName == iconPack) {
                            onIconPackSelected(pack.packageName)
                            themeDialog = false
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { themeDialog = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun ThemeChoice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing()
        .selectable(selected, role = Role.RadioButton, onClick = onSelect), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
internal fun IconStylePreview(apps: List<LauncherApp>, shape: IconShapeMode, custom: CustomIconShape, wallpaper: Boolean, modifier: Modifier) {
    BoxWithConstraints(modifier.background(if (wallpaper) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val artworkSize = minOf(52.dp, (maxHeight - 36.dp).coerceAtLeast(0.dp))
        if (apps.isEmpty()) {
            Text(stringResource(R.string.icon_style_no_apps),
                Modifier.background(if (wallpaper) Color.Black.copy(alpha = .72f) else Color.Transparent, RoundedCornerShape(4.dp)).padding(16.dp),
                textAlign = TextAlign.Center,
                color = if (wallpaper) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val density = LocalDensity.current
            val labelShadow = with(density) { Shadow(Color.Black, Offset(0f, 1.dp.toPx()), 2.dp.toPx()) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                apps.forEach { app ->
                    Column(Modifier.weight(1f).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        AndroidView(
                            factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
                            update = { it.setImageDrawable(shapedIconDrawable(app.icon, shape, custom)) },
                            modifier = Modifier.size(artworkSize),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(app.label, Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            color = Color.White, style = MaterialTheme.typography.labelMedium.copy(shadow = labelShadow), textAlign = TextAlign.Center,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun iconStylePreviewApps(iconPack: String): List<LauncherApp> {
    val context = LocalContext.current
    val profileSource = LocalSettingsProfileSource.current
    val graph = remember(context) { VesnaApplication.graph(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val profileLifecycle = remember(context, profileSource) { profileSource?.lifecycle ?: DrawerProfileLifecycle() }
    val stored = remember(context) { context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE) }
    val drawerPreferences = remember(context) { DrawerPreferences(context) }
    val state by graph.controller.state.collectAsState()
    val catalogue = profileSource?.apps ?: state.apps
    val packageRevision by graph.packageChangeMonitor.revision.collectAsState()
    var hidden by remember(drawerPreferences) { mutableStateOf(drawerPreferences.hiddenApps) }
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var screenAvailable by remember { mutableStateOf(true) }
    var accessEpoch by remember { mutableIntStateOf(0) }
    DisposableEffect(context, lifecycle, view, stored, profileLifecycle) {
        val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "drawer_hidden_apps") hidden = drawerPreferences.hiddenApps
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; screenAvailable = true; accessEpoch++ }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; accessEpoch++ }
                else -> Unit
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                profileLifecycle.onReceive(context ?: return, intent ?: return)
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> screenAvailable = false
                    Intent.ACTION_USER_PRESENT -> screenAvailable = true
                }
                accessEpoch++
            }
        }
        val filter = drawerProfileIntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused -> if (focused) accessEpoch++ }
        stored.registerOnSharedPreferenceChangeListener(preferenceListener)
        lifecycle.addObserver(observer)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        onDispose {
            stored.unregisterOnSharedPreferenceChangeListener(preferenceListener)
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
            profileLifecycle.clear()
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
    var samples by remember(iconPack, catalogue, hidden, resumed, screenAvailable, accessEpoch, packageRevision, profileSource) {
        mutableStateOf<List<LauncherApp>>(emptyList())
    }
    var sampleAccess by remember(iconPack, catalogue, hidden, resumed, screenAvailable, accessEpoch, packageRevision, profileSource) {
        mutableStateOf<DrawerProfileAccess?>(null)
    }
    LaunchedEffect(iconPack, catalogue, hidden, resumed, screenAvailable, accessEpoch, packageRevision, profileSource) {
        if (resumed && screenAvailable) {
            val ticket = accessEpoch
            val (apps, access) = withContext(Dispatchers.IO) {
                val access = settingsProfileAccess(context, emptySet(), profileLifecycle, profileSource)
                val unlocked = try {
                    context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
                } catch (_: SecurityException) {
                    false
                } catch (_: IllegalStateException) {
                    false
                }
                val candidates = folderPreviewApps(catalogue, access.availableSerials, hidden, access.personalSerial, unlocked, access.legacyOtherSerials).take(4)
                val resolved = graph.discovery.resolveSavedActivities(candidates.mapTo(mutableSetOf()) { it.key })
                candidates.mapNotNull { app ->
                    if (app.key.userSerial in access.legacyOtherSerials) app.takeIf { it.icon != null } else resolved[app.key]
                } to access
            }
            if (graph.packageChangeMonitor.revision.value == packageRevision && accessEpoch == ticket && resumed && screenAvailable) {
                sampleAccess = access
                samples = apps
            }
        }
    }
    LegacyProfilePolling(
        context, profileLifecycle, sampleAccess,
        resumed && screenAvailable && view.isShown && samples.any { it.key.userSerial in sampleAccess?.legacyOtherSerials.orEmpty() },
        resumed,
    ) { accessEpoch++ }
    return if (resumed && screenAvailable) samples else emptyList()
}
