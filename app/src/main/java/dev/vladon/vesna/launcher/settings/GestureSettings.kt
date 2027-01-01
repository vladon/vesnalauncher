package dev.vladon.vesna.launcher.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Process
import android.os.UserManager
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.IconSwipePickerDialog
import dev.vladon.vesna.launcher.ui.JumpPageChooser
import dev.vladon.vesna.launcher.ui.gestureActionLabel
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import dev.vladon.vesna.launcher.workspace.FolderAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun gestureSettingsTextColor(colors: ColorScheme, style: SurfaceStyle?, background: Color): Color {
    val preferred = if (style?.text != null) colors.onSurface else lerp(colors.primary, colors.onSurface, .25f)
    val readable = gestureReadableColor(preferred, colors.onSurface, background, style?.minimumTextContrast ?: MIN_STYLE_TEXT_CONTRAST)
    return style?.let { Color(it.readableText(readable.toArgb(), background.toArgb())) } ?: readable
}

internal fun gestureReadableColor(preferred: Color, fallback: Color, background: Color, minimumContrast: Int): Color {
    val backgroundArgb = background.toArgb() or 0xFF000000.toInt()
    val ratio = minimumContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST) / 10.0
    if (ColorUtils.calculateContrast(preferred.toArgb(), backgroundArgb) >= ratio) return preferred
    val readableFallback = Color(readableStyleColor(fallback.toArgb(), backgroundArgb, minimumContrast))
    var lower = 0f
    var upper = 1f
    repeat(12) {
        val middle = (lower + upper) / 2f
        val candidate = lerp(preferred, readableFallback, middle)
        if (ColorUtils.calculateContrast(candidate.toArgb(), backgroundArgb) >= ratio) upper = middle else lower = middle
    }
    return lerp(preferred, readableFallback, upper)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GestureSettingsContent(
    bindings: Map<GestureId, GestureAction>,
    onBind: (GestureId, GestureAction) -> Unit,
    homeButtonBinding: GestureAction,
    onHomeButtonBindingChanged: (GestureAction) -> Unit,
    homeButtonMainPageOnly: Boolean,
    onHomeButtonMainPageOnlyChanged: (Boolean) -> Unit,
    titleColor: Color,
    detailColor: Color,
    minimumTextContrast: Int,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val graph = remember(context) { VesnaApplication.graph(context) }
    val preferences = remember(context) { WorkspacePreferences(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val catalogue by graph.controller.drawerApps.collectAsState()
    val workspaceState by graph.controller.state.collectAsState()
    val currentSerial = remember(context) {
        context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    }
    var pageChoices by remember { mutableStateOf<List<PageTarget>>(emptyList()) }
    var visibleApps by remember { mutableStateOf<List<LauncherApp>>(emptyList()) }
    var resolvedShortcuts by remember { mutableStateOf<Map<AppKey, LauncherApp>>(emptyMap()) }
    var shortcutParents by remember { mutableStateOf<List<LauncherApp>>(emptyList()) }
    var shortcuts by remember { mutableStateOf<List<LauncherApp>>(emptyList()) }
    var shortcutLoading by remember { mutableStateOf(false) }
    var shortcutUnavailable by remember { mutableStateOf(false) }
    var bindingRevision by remember { mutableIntStateOf(0) }
    var profileRevision by remember { mutableIntStateOf(0) }
    var screenAvailable by remember { mutableStateOf(true) }
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var expectedSnapshot by rememberSaveable { mutableStateOf<String?>(null) }
    var pagePicker by rememberSaveable { mutableStateOf(false) }
    var showApps by rememberSaveable { mutableStateOf(false) }
    var showShortcuts by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var notificationsOptionsOpen by rememberSaveable { mutableStateOf(false) }
    var hapticDraft by rememberSaveable { mutableStateOf(false) }

    fun invalidateProfiles(available: Boolean) {
        screenAvailable = available
        visibleApps = emptyList()
        resolvedShortcuts = emptyMap()
        shortcutParents = emptyList()
        shortcuts = emptyList()
        profileRevision++
    }

    DisposableEffect(preferences, context, lifecycle, view) {
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused && screenAvailable) invalidateProfiles(true)
        }
        val viewTreeObserver = view.viewTreeObserver
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == WorkspacePreferences.HOME_BUTTON_ACTION || key == WorkspacePreferences.DRAWER_OPENS_BY_SWIPE || GestureId.ALL.any { it.preferenceKey == key }) {
                bindingRevision++
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> invalidateProfiles(true)
                Lifecycle.Event.ON_PAUSE -> invalidateProfiles(false)
                else -> Unit
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val available = when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> false
                    Intent.ACTION_USER_PRESENT -> true
                    else -> screenAvailable
                }
                invalidateProfiles(available)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_USER_UNLOCKED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
        }
        preferences.registerListener(listener)
        lifecycle.addObserver(observer)
        viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose {
            preferences.unregisterListener(listener)
            lifecycle.removeObserver(observer)
            if (viewTreeObserver.isAlive) {
                viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
            } else {
                view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
            }
            context.unregisterReceiver(receiver)
        }
    }

    val home = remember(bindingRevision, homeButtonBinding) { preferences.homeButtonBindingValue() }
    val gestureValues = remember(bindingRevision, bindings) {
        GestureId.ALL.associateWith { preferences.gestureBindingValue(it) }
    }
    LaunchedEffect(workspaceState.pageIds, workspaceState.layoutRestoreRevision) {
        pageChoices = graph.workspaceRepository.jumpPageChoices()
    }
    LaunchedEffect(catalogue, profileRevision, screenAvailable) {
        visibleApps = emptyList()
        if (screenAvailable) {
            visibleApps = withContext(Dispatchers.IO) {
                catalogue.filter { graph.controller.gestureAppAvailable(it.key) }.distinctBy { it.key }
            }
        }
    }
    LaunchedEffect(profileRevision, screenAvailable, bindingRevision, catalogue) {
        resolvedShortcuts = emptyMap()
        if (screenAvailable) {
            val keys = (gestureValues.values + home).mapNotNull { it.target?.takeIf { key -> key.shortcutId != null } }.toSet()
            resolvedShortcuts = graph.controller.resolveFolderActions(keys)
        }
    }
    LaunchedEffect(picker, showShortcuts, profileRevision, screenAvailable) {
        shortcuts = emptyList()
        shortcutParents = emptyList()
        shortcutUnavailable = false
        shortcutLoading = false
        if (picker != null && showShortcuts && screenAvailable) {
            shortcutLoading = true
            shortcutUnavailable = !graph.controller.canQueryAppActions()
            if (!shortcutUnavailable) {
                val actions = graph.controller.gestureAppActions()
                if (graph.controller.canQueryAppActions()) {
                    shortcutParents = actions.map { it.first }.distinctBy { it.key.packageName to it.key.userSerial }
                    shortcuts = actions.map { it.second }.distinctBy { it.key }
                } else shortcutUnavailable = true
            }
            shortcutLoading = false
        }
    }

    val gestures = listOf(
        GestureId.SWIPE_UP to R.string.settings_gesture_swipe_up,
        GestureId.SWIPE_DOWN to R.string.settings_gesture_swipe_down,
        GestureId.SWIPE_LEFT to R.string.settings_gesture_swipe_left,
        GestureId.SWIPE_RIGHT to R.string.settings_gesture_swipe_right,
        GestureId.DOUBLE_TAP to R.string.settings_gesture_double_tap,
        GestureId.DOUBLE_TAP_SWIPE_UP to R.string.settings_gesture_double_tap_swipe_up,
        GestureId.DOUBLE_TAP_SWIPE_DOWN to R.string.settings_gesture_double_tap_swipe_down,
        GestureId.TWO_FINGER_SWIPE_UP to R.string.settings_gesture_two_finger_up,
        GestureId.TWO_FINGER_SWIPE_DOWN to R.string.settings_gesture_two_finger_down,
        GestureId.PINCH_IN to R.string.settings_gesture_pinch_in,
        GestureId.PINCH_OUT to R.string.settings_gesture_pinch_out,
        GestureId.TWO_FINGER_ROTATE_COUNTERCLOCKWISE to R.string.settings_gesture_rotate_counterclockwise,
        GestureId.TWO_FINGER_ROTATE_CLOCKWISE to R.string.settings_gesture_rotate_clockwise,
    )

    fun open(gesture: GestureId?) {
        expectedSnapshot = preferences.bindingSnapshot(gesture)
        query = ""
        showApps = false
        showShortcuts = false
        pagePicker = false
        picker = gesture?.name ?: "home"
    }

    @Composable
    fun bindingLabel(binding: GestureBinding): String = when {
        binding.isTarget -> {
            val key = binding.target
            val app = if (key != null && key.shortcutId != null) resolvedShortcuts[key]
                else visibleApps.firstOrNull { it.key == key }
            app?.accessibilityLabel ?: stringResource(R.string.folder_action_unavailable)
        }
        binding.action == GestureAction.JUMP_TO_PAGE -> {
            val index = binding.pageTarget?.let { pageChoices.indexOf(it) } ?: -1
            if (index >= 0) stringResource(R.string.jump_page_number, index + 1)
            else stringResource(R.string.settings_gesture_action_jump_page_unavailable)
        }
        else -> stringResource(when (binding.action) {
            GestureAction.NONE -> R.string.icon_swipe_none
            GestureAction.OPEN_DRAWER -> R.string.icon_swipe_action_drawer
            GestureAction.OPEN_SEARCH -> R.string.icon_swipe_action_search
            GestureAction.OPEN_SETTINGS -> R.string.icon_swipe_action_settings
            else -> gestureActionLabel(binding.action)
        })
    }

    val headlineStyle = homePreferenceStyle().copy(fontFamily = FontFamily.Default, letterSpacing = 0.sp)
    val detailStyle = MaterialTheme.typography.bodyMedium.copy(
        fontFamily = FontFamily.Default, lineHeight = 16.sp, letterSpacing = 0.sp,
    )
    val colors = MaterialTheme.colorScheme
    val sectionColor = remember(colors, titleColor, minimumTextContrast) {
        gestureReadableColor(colors.primary, titleColor, colors.surface, minimumTextContrast)
    }

    @Composable
    fun Section(title: Int, divider: Boolean = false) {
        if (divider) {
            Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.width(128.dp).height(4.dp)
                        .background(detailColor.copy(alpha = .32f), CircleShape),
                )
            }
        }
        Text(
            stringResource(title),
            Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Default, letterSpacing = 0.sp),
            color = sectionColor,
        )
    }

    @Composable
    fun BindingRow(title: Int, binding: GestureBinding, gesture: GestureId?) {
        val hasNotificationOptions = gesture == GestureId.SWIPE_DOWN &&
            !binding.isTarget && binding.action == GestureAction.EXPAND_NOTIFICATIONS
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = if (gesture == null) 72.dp else 68.dp)
                    .vesnaFocusRing(radius = 12.dp)
                    .clickable(role = Role.Button) { open(gesture) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GestureSettingsIcon(gesture)
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(title), style = headlineStyle, color = titleColor)
                    Text(bindingLabel(binding), style = detailStyle, color = detailColor)
                }
            }
            if (hasNotificationOptions) {
                val optionsLabel = stringResource(
                    R.string.drawer_groups_options,
                    stringResource(R.string.settings_gesture_swipe_down),
                )
                IconButton(
                    onClick = {
                        hapticDraft = preferences.swipeDownNotificationsHapticEnabled
                        notificationsOptionsOpen = true
                    },
                    modifier = Modifier.size(48.dp).vesnaFocusRing()
                        .semantics { contentDescription = optionsLabel },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_home_edit_settings),
                        contentDescription = null,
                        modifier = Modifier.offset(x = 8.dp).size(28.dp),
                        tint = titleColor,
                    )
                }
            }
        }
    }

    Column {
        Section(R.string.settings_gesture_button_actions)
        BindingRow(R.string.settings_gesture_home_button, home, null)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp)
                .vesnaFocusRing(radius = 12.dp)
                .toggleable(value = homeButtonMainPageOnly, role = Role.Checkbox, onValueChange = onHomeButtonMainPageOnlyChanged)
                .padding(start = 52.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_gesture_home_main_page_only), style = headlineStyle, color = titleColor)
                Text(stringResource(R.string.settings_gesture_home_main_page_detail),
                    style = detailStyle, color = detailColor)
            }
            Spacer(Modifier.width(12.dp))
            Checkbox(checked = homeButtonMainPageOnly, onCheckedChange = null)
        }
        Section(R.string.settings_gesture_section, divider = true)
        for ((gesture, label) in gestures) {
            val binding = gestureValues.getValue(gesture)
            val displayed = if (gesture == GestureId.SWIPE_UP && !binding.isAssigned && preferences.drawerOpensBySwipe)
                GestureBinding(GestureAction.OPEN_DRAWER) else binding
            BindingRow(label, displayed, gesture)
        }
        Text(
            text = stringResource(R.string.settings_gesture_service_hint),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 20.dp),
            style = detailStyle,
            color = detailColor,
        )
    }

    if (notificationsOptionsOpen) {
        val dialogTitle = stringResource(R.string.settings_gesture_action_notifications)
        val dialogBackground = colors.surfaceContainerHigh
        val dialogTextColor = remember(colors, titleColor, minimumTextContrast) {
            gestureReadableColor(titleColor, colors.onSurface, dialogBackground, minimumTextContrast)
        }
        val buttonColor = remember(colors, dialogTextColor, minimumTextContrast) {
            gestureReadableColor(colors.primary, dialogTextColor, dialogBackground, minimumTextContrast)
        }
        Dialog(
            onDismissRequest = { notificationsOptionsOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            val window = (LocalView.current.parent as DialogWindowProvider).window
            SideEffect { window.setDimAmount(0.32f) }
            Surface(
                modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 560.dp).fillMaxWidth()
                    .semantics { paneTitle = dialogTitle },
                shape = RoundedCornerShape(28.dp),
                color = dialogBackground,
                contentColor = dialogTextColor,
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 28.dp, bottom = 12.dp)) {
                    Text(
                        dialogTitle,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
                            fontSize = 20.sp, lineHeight = 24.sp,
                        ),
                        color = dialogTextColor,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(32.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp).heightIn(min = 48.dp)
                            .vesnaFocusRing()
                            .toggleable(value = hapticDraft, role = Role.Checkbox, onValueChange = { hapticDraft = it }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.settings_gesture_haptic_feedback),
                            modifier = Modifier.weight(1f),
                            style = headlineStyle,
                            color = dialogTextColor,
                        )
                        Checkbox(checked = hapticDraft, onCheckedChange = null)
                    }
                    Spacer(Modifier.height(36.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(
                            onClick = { notificationsOptionsOpen = false },
                            modifier = Modifier.widthIn(min = 80.dp).vesnaFocusRing(),
                        ) {
                            Text(stringResource(R.string.drawer_groups_cancel), color = buttonColor)
                        }
                        TextButton(
                            onClick = {
                                preferences.swipeDownNotificationsHapticEnabled = hapticDraft
                                notificationsOptionsOpen = false
                            },
                            modifier = Modifier.widthIn(min = 80.dp).vesnaFocusRing(),
                        ) {
                            Text(stringResource(R.string.drawer_groups_ok), color = buttonColor)
                        }
                    }
                }
            }
        }
    }

    val pending = picker
    val snapshot = expectedSnapshot
    if (pending != null && snapshot != null) {
        val gesture = if (pending == "home") null else GestureId.valueOf(pending)
        val expected = remember(snapshot, profileRevision) { preferences.bindingFromPreference(snapshot) }
        fun closePicker() {
            picker = null
            expectedSnapshot = null
            pagePicker = false
        }
        LaunchedEffect(bindingRevision, pending, snapshot) {
            if (!preferences.binding(gesture).sameSelectionAs(expected)) closePicker()
        }
        fun save(action: GestureAction, target: AppKey?) {
            closePicker()
            graph.applicationScope.launch(Dispatchers.Main.immediate) {
                val saved = graph.controller.saveGestureBinding(gesture, action, target, expected)
                if (saved) {
                    val current = preferences.binding(gesture)
                    if (if (target != null) current.target == target else current.action == action && current.target == null) {
                        if (gesture == null) onHomeButtonBindingChanged(action) else onBind(gesture, action)
                    }
                } else {
                    Toast.makeText(context.applicationContext, R.string.toast_shortcut_unavailable, Toast.LENGTH_SHORT).show()
                }
            }
        }
        val choices: List<Pair<FolderAction, () -> Unit>> = GestureAction.entries.filter { it != GestureAction.NONE }.map { action ->
            FolderAction.Global(action) to {
                if (action == GestureAction.JUMP_TO_PAGE) pagePicker = true else save(action, null)
            }
        }
        IconSwipePickerDialog(
            apps = visibleApps,
            query = query,
            onQueryChange = { query = it },
            onSelect = { key -> save(GestureAction.NONE, key) },
            onDismiss = { closePicker() },
            showApps = showApps,
            onShowAppsChange = { showApps = it },
            titleRes = if (gesture == null) R.string.settings_gesture_home_button else gestures.first { it.first == gesture }.second,
            extraChoices = choices,
            shortcuts = shortcuts,
            showShortcuts = showShortcuts,
            onShowShortcutsChange = { showShortcuts = it },
            shortcutsLoading = shortcutLoading,
            shortcutsUnavailable = shortcutUnavailable,
            workShortcutsRestricted = catalogue.any { it.key.userSerial != currentSerial },
            shortcutParents = shortcutParents,
            gestureMode = true,
            workAppsRestricted = catalogue.any { it.key.userSerial != currentSerial },
        )
        if (pagePicker) {
            JumpPageChooser(
                onDismiss = { pagePicker = false },
                onSelect = { target ->
                    closePicker()
                    graph.applicationScope.launch(Dispatchers.Main.immediate) {
                        if (graph.controller.bindGesturePage(gesture, target, expected)) {
                            pageChoices = graph.workspaceRepository.jumpPageChoices()
                            if (preferences.binding(gesture).pageTarget == target) {
                                if (gesture == null) onHomeButtonBindingChanged(GestureAction.JUMP_TO_PAGE)
                                else onBind(gesture, GestureAction.JUMP_TO_PAGE)
                            }
                        } else {
                            Toast.makeText(context.applicationContext, R.string.settings_gesture_action_jump_page_unavailable, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun GestureSettingsIcon(gesture: GestureId?) {
    val color = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
            fun pointer(x: Float, y: Float, degrees: Float, factor: Float = 1f) {
                scale(factor, factor, Offset(x, y)) {
                    rotate(degrees, Offset(x, y)) {
                        val shape = Path().apply {
                            moveTo(x - 1.1f, y + 6.6f)
                            cubicTo(x - 2.2f, y + 3.5f, x - 4f, y + 1f, x - 4f, y - 2f)
                            cubicTo(x - 4f, y - 7f, x + 4f, y - 7f, x + 4f, y - 2f)
                            cubicTo(x + 4f, y + 1f, x + 2.2f, y + 3.5f, x + 1.1f, y + 6.6f)
                            cubicTo(x + .6f, y + 8.4f, x - .6f, y + 8.4f, x - 1.1f, y + 6.6f)
                            close()
                        }
                        drawPath(shape, color, style = stroke)
                        drawCircle(color, 1.4f, Offset(x, y - 2f))
                    }
                }
            }
            when (gesture) {
                null -> {
                    drawCircle(color, 11f, Offset(12f, 12f))
                    val house = Path().apply {
                        moveTo(5.5f, 11.5f)
                        lineTo(12f, 6f)
                        lineTo(18.5f, 11.5f)
                        lineTo(17f, 11.5f)
                        lineTo(17f, 17.5f)
                        lineTo(13.5f, 17.5f)
                        lineTo(13.5f, 13.5f)
                        lineTo(10.5f, 13.5f)
                        lineTo(10.5f, 17.5f)
                        lineTo(7f, 17.5f)
                        lineTo(7f, 11.5f)
                        close()
                    }
                    drawPath(house, onPrimary)
                }
                GestureId.SWIPE_UP -> pointer(12f, 12f, 0f)
                GestureId.SWIPE_DOWN -> pointer(12f, 12f, 180f)
                GestureId.SWIPE_LEFT -> pointer(12f, 12f, -90f)
                GestureId.SWIPE_RIGHT -> pointer(12f, 12f, 90f)
                GestureId.DOUBLE_TAP, GestureId.DOUBLE_TAP_SWIPE_UP, GestureId.DOUBLE_TAP_SWIPE_DOWN -> {
                    drawCircle(color, 3.5f, Offset(12f, 12f))
                    drawArc(color, 115f, 130f, false, Offset(5f, 5f), Size(14f, 14f), style = stroke)
                    drawArc(color, -65f, 130f, false, Offset(5f, 5f), Size(14f, 14f), style = stroke)
                    if (gesture != GestureId.DOUBLE_TAP) {
                        val y = if (gesture == GestureId.DOUBLE_TAP_SWIPE_UP) 4f else 20f
                        drawLine(color, Offset(9f, y), Offset(15f, y), 1.8f, StrokeCap.Round)
                    }
                }
                GestureId.TWO_FINGER_SWIPE_UP, GestureId.TWO_FINGER_SWIPE_DOWN -> {
                    val angle = if (gesture == GestureId.TWO_FINGER_SWIPE_UP) 0f else 180f
                    pointer(7f, 12f, angle)
                    pointer(17f, 12f, angle)
                }
                GestureId.PINCH_IN, GestureId.PINCH_OUT -> {
                    val angle = if (gesture == GestureId.PINCH_IN) -135f else 45f
                    val factor = if (gesture == GestureId.PINCH_IN) .8f else 1f
                    pointer(7f, 17f, angle, factor)
                    pointer(17f, 7f, angle + 180f, factor)
                }
                GestureId.TWO_FINGER_ROTATE_COUNTERCLOCKWISE, GestureId.TWO_FINGER_ROTATE_CLOCKWISE -> {
                    val angle = if (gesture == GestureId.TWO_FINGER_ROTATE_COUNTERCLOCKWISE) 45f else -45f
                    pointer(8f, 8f, angle)
                    pointer(16f, 16f, angle + 180f)
                }
            }
        }
    }
}
