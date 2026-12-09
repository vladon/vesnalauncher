package dev.vladon.vesna.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Outline
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp

@Composable
internal fun FolderEditAppsDialog(
    apps: List<LauncherApp>,
    initial: Set<AppKey>,
    selected: Set<AppKey>,
    profileAvailable: (Long) -> Boolean,
    onToggle: (AppKey) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var profileRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { profileRevision++ }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            addAction(Intent.ACTION_USER_UNLOCKED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val visibleApps = remember(apps, profileRevision) {
        val profiles = HashMap<Long, Boolean>()
        apps.filter { profiles.getOrPut(it.key.userSerial) { profileAvailable(it.key.userSerial) } }
    }
    val added = (selected - initial).size
    val removed = (initial - selected).size
    val resources = context.resources
    val addedText = if (added > 0) resources.getQuantityString(R.plurals.folder_edit_added, added, added) else null
    val removedText = if (removed > 0) resources.getQuantityString(R.plurals.folder_edit_removed, removed, removed) else null
    val changes = when {
        addedText != null && removedText != null -> stringResource(R.string.folder_edit_changes, addedText, removedText)
        else -> addedText ?: removedText
    }
    val title = stringResource(R.string.folder_edit_title)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, windowTitle = title),
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        val lightStatusBars = colors.surface.luminance() > .5f
        val lightNavigationBars = colors.surfaceContainerHigh.luminance() > .5f
        SideEffect {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = lightStatusBars
                isAppearanceLightNavigationBars = lightNavigationBars
            }
            if (Build.VERSION.SDK_INT >= 29) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
        }
        Column(Modifier.fillMaxSize().background(colors.surface)) {
            Row(
                modifier = Modifier.fillMaxWidth().zIndex(1f).shadow(3.dp, clip = false).background(colors.surface)
                    .statusBarsPadding().heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val closeDescription = stringResource(R.string.folder_edit_close)
                val closeColor = colors.onSurface
                IconButton(onClick = onDismiss, modifier = Modifier.size(56.dp).vesnaFocusRing()) {
                    Canvas(Modifier.size(24.dp).semantics { contentDescription = closeDescription }) {
                        val inset = size.width * .22f
                        val stroke = 2.dp.toPx()
                        drawLine(closeColor, Offset(inset, inset), Offset(size.width - inset, size.height - inset), stroke)
                        drawLine(closeColor, Offset(size.width - inset, inset), Offset(inset, size.height - inset), stroke)
                    }
                }
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) {
                    Text(title, color = colors.onSurface,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                    if (changes != null) Text(changes, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                var footerHeight by remember { mutableIntStateOf(0) }
                val footerPadding = with(LocalDensity.current) { footerHeight.toDp() }
                if (visibleApps.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(bottom = footerPadding).padding(24.dp)) {
                        Text(stringResource(R.string.folder_add_apps_empty), color = colors.onSurfaceVariant)
                    }
                } else {
                    val listState = rememberLazyListState()
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(bottom = footerPadding),
                    ) {
                        items(visibleApps, key = { it.key.toString() }) { app ->
                            FolderAppChoiceRow(app, app.key in selected, listState, footerHeight) { onToggle(app.key) }
                        }
                    }
                    Canvas(
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                            .padding(bottom = footerPadding).width(6.dp),
                    ) {
                        val indicator = listState.scrollIndicatorState
                        if (indicator != null) {
                            val content = indicator.contentSize
                            val viewport = indicator.viewportSize
                            val offset = indicator.scrollOffset
                            if (content != Int.MAX_VALUE && viewport != Int.MAX_VALUE &&
                                offset != Int.MAX_VALUE && content > viewport && size.height > 0f
                            ) {
                                val thumbHeight = (size.height * viewport / content)
                                    .coerceIn(48.dp.toPx().coerceAtMost(size.height), size.height)
                                val progress = (offset.toFloat() / (content - viewport)).coerceIn(0f, 1f)
                                drawRect(colors.onSurfaceVariant.copy(alpha = 0.22f))
                                drawRoundRect(
                                    color = colors.primary,
                                    topLeft = Offset(0f, (size.height - thumbHeight) * progress),
                                    size = Size(size.width, thumbHeight),
                                    cornerRadius = CornerRadius(size.width / 2),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .onSizeChanged { footerHeight = it.height }
                        .background(colors.surfaceContainerHigh)
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                        .navigationBarsPadding().heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        TextButton(onClick = onSave, modifier = Modifier.vesnaFocusRing()) {
                            Text(stringResource(R.string.rename_save))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderAppChoiceRow(app: LauncherApp, checked: Boolean, listState: LazyListState, footerHeight: Int, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val resources = LocalContext.current.resources
    val icon = remember(app.icon, resources) { app.icon?.constantState?.newDrawable(resources)?.mutate() ?: app.icon }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var rowSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    if (focused) {
        LaunchedEffect(listState, bringIntoViewRequester, footerHeight, rowSize) {
            // A temporary focus during touch-mode exit can leave an older row's scroll running.
            listState.stopScroll()
            withFrameNanos { }
            bringIntoViewRequester.bringIntoView(Rect(0f, 0f, rowSize.width.toFloat(), (rowSize.height + footerHeight).toFloat()))
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .onSizeChanged { rowSize = it }
            .bringIntoViewRequester(bringIntoViewRequester)
            .vesnaFocusRing(radius = 12.dp)
            .onFocusChanged { focused = it.isFocused }
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics(mergeDescendants = true) { contentDescription = app.accessibilityLabel }
            .padding(start = 12.dp, end = 28.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AndroidView(
            factory = { context -> ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                outlineProvider = object : ViewOutlineProvider() {
                    private val path = Path()

                    @Suppress("DEPRECATION")
                    override fun getOutline(view: View, outline: Outline) {
                        val imageView = view as ImageView
                        val drawable = imageView.drawable as? AdaptiveIconDrawable ?: return
                        path.set(drawable.iconMask)
                        path.transform(imageView.imageMatrix)
                        path.offset(imageView.paddingLeft.toFloat(), imageView.paddingTop.toFloat())
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            outline.setPath(path)
                        } else {
                            outline.setConvexPath(path)
                        }
                        outline.alpha = drawable.alpha / 255f
                    }
                }
                addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    if ((view as ImageView).drawable is AdaptiveIconDrawable) view.invalidateOutline()
                }
            } },
            modifier = Modifier.size(48.dp).padding(2.dp),
            update = {
                it.setImageDrawable(icon)
                it.elevation = if (icon is AdaptiveIconDrawable) it.resources.displayMetrics.density else 0f
                it.invalidateOutline()
            },
        )
        Text(app.label, modifier = Modifier.weight(1f),
            color = colors.onSurface, style = MaterialTheme.typography.bodyLarge)
        Checkbox(
            checked = checked, onCheckedChange = null,
        )
    }
}
