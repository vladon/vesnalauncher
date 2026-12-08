package dev.vladon.vesna.launcher.ui

import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.FolderPin
import kotlinx.coroutines.flow.first

internal val FolderShortcutSurface: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh
internal val FolderShortcutText: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val FolderShortcutSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val FolderShortcutFieldLabel: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val FolderShortcutPreview: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerHighest
internal val FolderShortcutAccent: Color @Composable get() = MaterialTheme.colorScheme.primary
internal val FolderShortcutCaptionStyle: TextStyle @Composable get() = MaterialTheme.typography.bodySmall
internal val FolderShortcutValueStyle: TextStyle @Composable get() = MaterialTheme.typography.bodyLarge

@Composable
internal fun folderActionLabel(action: FolderAction, apps: List<LauncherApp>, pageChoices: List<PageTarget> = emptyList()): String = when (action) {
    FolderAction.None -> stringResource(R.string.icon_swipe_none)
    FolderAction.FirstItem -> stringResource(R.string.folder_first_item)
    is FolderAction.App -> apps.firstOrNull { it.key == action.key }?.accessibilityLabel
        ?: stringResource(R.string.folder_action_unavailable)
    is FolderAction.Global -> stringResource(gestureActionLabel(action.action))
    is FolderAction.JumpToPage -> {
        val index = pageChoices.indexOf(action.target)
        if (index >= 0) stringResource(R.string.jump_page_number, index + 1)
        else stringResource(R.string.settings_gesture_action_jump_page_unavailable)
    }
    is FolderAction.SnapshotPage -> stringResource(R.string.settings_gesture_action_jump_page_unavailable)
}

@Composable
private fun FolderShortcutField(title: String, onTitleChange: (String) -> Unit, swipeToOpen: Boolean, showError: Boolean, onSubmit: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.folder_shortcut_app_label)
    val errorMessage = stringResource(R.string.name_required)
    val accent = if (swipeToOpen) FolderShortcutAccent else FolderShortcutText
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = title,
        onValueChange = onTitleChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label; if (showError) error(errorMessage) },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = FolderShortcutText),
        cursorBrush = SolidColor(accent),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        decorationBox = { innerTextField ->
            Column {
                Text(label,
                    color = if (swipeToOpen) FolderShortcutAccent else FolderShortcutFieldLabel,
                    style = FolderShortcutCaptionStyle)
                Box(Modifier.fillMaxWidth().heightIn(min = 26.dp), contentAlignment = Alignment.CenterStart) {
                    innerTextField()
                }
                Box(Modifier.fillMaxWidth().height(3.dp), contentAlignment = Alignment.BottomStart) {
                    Spacer(Modifier.fillMaxWidth().height(if (focused) 3.dp else 2.dp).background(accent))
                }
            }
        },
    )
    if (showError) {
        Text(errorMessage, color = MaterialTheme.colorScheme.error, style = FolderShortcutCaptionStyle)
    }
}

@Composable
private fun FolderShortcutSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .vesnaFocusRing(radius = 4.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.folder_swipe_to_open), Modifier.weight(1f), color = FolderShortcutText,
            style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FolderEditDialog(
    title: String,
    originalTitle: String,
    onTitleChange: (String) -> Unit,
    showTitleError: Boolean,
    onTitleErrorChange: (Boolean) -> Unit,
    keyboardRequested: Boolean,
    onKeyboardRequestedChange: (Boolean) -> Unit,
    swipeToOpen: Boolean,
    onSwipeToOpenChange: (Boolean) -> Unit,
    up: FolderAction,
    down: FolderAction,
    tap: FolderAction,
    upUnavailable: Boolean,
    downUnavailable: Boolean,
    tapUnavailable: Boolean,
    onClear: (Int) -> Unit,
    apps: List<LauncherApp>,
    members: List<FolderPin>,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    pageChoices: List<PageTarget> = emptyList(),
) {
    val context = LocalContext.current
    val thumbnail = remember(context, members) { FolderPreviewDrawable(context.resources, members).apply { applyPreferences(context) } }
    val dialogTitle = stringResource(R.string.folder_shortcut_edit_title)
    val doneLabel = stringResource(R.string.icon_swipe_done)
    val locale = LocalConfiguration.current.locales[0]
    val accent = if (swipeToOpen) FolderShortcutAccent else FolderShortcutText
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, windowTitle = dialogTitle),
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        val keyboard = LocalSoftwareKeyboardController.current
        val headingFocusRequester = remember { FocusRequester() }
        val fieldFocusRequester = remember { FocusRequester() }
        val windowInfo = LocalWindowInfo.current
        val latestKeyboardRequested by rememberUpdatedState(keyboardRequested)
        var fieldFocused by remember { mutableStateOf(false) }
        var initialized by remember { mutableStateOf(false) }
        var sawIme by remember { mutableStateOf(false) }
        val imeVisible = WindowInsets.isImeVisible
        val submit: () -> Unit = {
            val value = if (title == originalTitle) originalTitle else title.trim()
            if (title != originalTitle && value.isEmpty()) {
                onTitleErrorChange(true)
                onKeyboardRequestedChange(true)
                fieldFocusRequester.requestFocus()
                keyboard?.show()
            } else {
                onTitleChange(value)
                onSave()
            }
        }
        LaunchedEffect(window) {
            val mode = window.attributes.softInputMode
            window.setSoftInputMode(
                (mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE.inv()) or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
            )
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            if (latestKeyboardRequested) {
                fieldFocusRequester.requestFocus()
                keyboard?.show()
            } else {
                headingFocusRequester.requestFocus()
                keyboard?.hide()
            }
            initialized = true
        }
        LaunchedEffect(imeVisible, fieldFocused, windowInfo.isWindowFocused, initialized) {
            if (initialized && windowInfo.isWindowFocused) {
                if (fieldFocused && imeVisible) {
                    sawIme = true
                    onKeyboardRequestedChange(true)
                } else if (!imeVisible && sawIme) {
                    sawIme = false
                    onKeyboardRequestedChange(false)
                }
            }
        }
        SideEffect {
            window.setDimAmount(.32f)
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.matchParentSize().pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier.padding(top = 44.dp.coerceAtMost(maxHeight / 4))
                        .width((maxWidth - 32.dp).coerceAtLeast(1.dp).coerceAtMost(560.dp))
                        .heightIn(max = (maxHeight - 32.dp).coerceAtLeast(1.dp))
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                    shape = MaterialTheme.shapes.extraLarge,
                    color = FolderShortcutSurface,
                    contentColor = FolderShortcutText,
                    shadowElevation = 8.dp,
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 12.dp)) {
                        Text(dialogTitle, Modifier.focusRequester(headingFocusRequester).focusable().semantics { heading() },
                            style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(19.dp))
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val stacked = maxWidth < 200.dp || LocalDensity.current.fontScale >= 1.4f
                            val previewSize = if (maxWidth < 280.dp || stacked) 64.dp else 96.dp
                            val gap = if (previewSize == 64.dp) 16.dp else 24.dp
                            val preview = @Composable {
                                Box(Modifier.size(previewSize).background(FolderShortcutPreview, RoundedCornerShape(16.dp)),
                                    contentAlignment = Alignment.Center) {
                                    if (members.isNotEmpty()) {
                                        AndroidView(
                                            factory = { viewContext -> ImageView(viewContext).apply {
                                                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                                setImageDrawable(thumbnail)
                                            } },
                                            update = { view -> if (view.drawable !== thumbnail) view.setImageDrawable(thumbnail) },
                                            modifier = Modifier.size(if (previewSize == 64.dp) 48.dp else 64.dp),
                                        )
                                    }
                                }
                            }
                            val form = @Composable {
                                Spacer(Modifier.height(2.dp))
                                FolderShortcutField(title, { value ->
                                    onTitleChange(value)
                                    if (showTitleError && value.isNotBlank()) onTitleErrorChange(false)
                                }, swipeToOpen, showTitleError, submit, Modifier.focusRequester(fieldFocusRequester)
                                    .onFocusChanged { fieldFocused = it.isFocused; if (initialized && it.isFocused) onKeyboardRequestedChange(true) })
                                FolderShortcutSwitch(swipeToOpen, onSwipeToOpenChange)
                                Spacer(Modifier.height(4.dp))
                                FolderActionRow(
                                    if (swipeToOpen) R.string.folder_tap_action else R.string.icon_swipe_up,
                                    if (swipeToOpen) tap else up, apps, swipeToOpen, pageChoices,
                                    if (swipeToOpen) tapUnavailable else upUnavailable,
                                    { onClear(if (swipeToOpen) 2 else 0) },
                                ) {
                                    onKeyboardRequestedChange(false)
                                    sawIme = false
                                    keyboard?.hide()
                                    headingFocusRequester.requestFocus()
                                    onPick(if (swipeToOpen) 2 else 0)
                                }
                                FolderActionRow(R.string.icon_swipe_down, down, apps, swipeToOpen, pageChoices, downUnavailable, { onClear(1) }) {
                                    onKeyboardRequestedChange(false)
                                    sawIme = false
                                    keyboard?.hide()
                                    headingFocusRequester.requestFocus()
                                    onPick(1)
                                }
                                if (swipeToOpen && upUnavailable) {
                                    FolderActionRow(R.string.icon_swipe_up, up, apps, swipeToOpen, pageChoices, true, { onClear(0) }) {
                                        onKeyboardRequestedChange(false)
                                        sawIme = false
                                        keyboard?.hide()
                                        headingFocusRequester.requestFocus()
                                        onPick(0)
                                    }
                                }
                                if (!swipeToOpen && tapUnavailable) {
                                    FolderActionRow(R.string.folder_tap_action, tap, apps, swipeToOpen, pageChoices, true, { onClear(2) }) {
                                        onKeyboardRequestedChange(false)
                                        sawIme = false
                                        keyboard?.hide()
                                        headingFocusRequester.requestFocus()
                                        onPick(2)
                                    }
                                }
                            }
                            if (stacked) {
                                Column {
                                    preview()
                                    Spacer(Modifier.height(16.dp))
                                    form()
                                }
                            } else {
                                Row {
                                    preview()
                                    Spacer(Modifier.width(gap))
                                    Column(Modifier.weight(1f)) { form() }
                                }
                            }
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(android.R.string.cancel))
                            }
                            Box(
                                Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                                    .vesnaFocusRing(radius = 4.dp)
                                    .clickable(role = Role.Button, onClick = submit)
                                    .semantics { contentDescription = doneLabel },
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Text(doneLabel.uppercase(locale), color = accent, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderActionRow(
    label: Int,
    action: FolderAction,
    apps: List<LauncherApp>,
    swipeToOpen: Boolean,
    pageChoices: List<PageTarget>,
    unavailable: Boolean,
    onClear: () -> Unit,
    onClick: () -> Unit,
) {
    val actionLabel = stringResource(label)
    val clearDescription = stringResource(R.string.gesture_legacy_clear_label, actionLabel)
    val accentColor = FolderShortcutAccent
    Column(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .vesnaFocusRing(radius = 4.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Text(actionLabel, color = if (swipeToOpen) FolderShortcutAccent else FolderShortcutSecondary,
            style = FolderShortcutCaptionStyle)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (unavailable) stringResource(R.string.gesture_legacy_unavailable) else folderActionLabel(action, apps, pageChoices), Modifier.weight(1f), color = FolderShortcutText, style = FolderShortcutValueStyle)
            if (unavailable) {
                TextButton(onClick = onClear, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = clearDescription }) {
                    Text(stringResource(R.string.gesture_legacy_clear))
                }
            } else if (swipeToOpen) {
                Canvas(Modifier.padding(start = 8.dp).size(12.dp)) {
                    val triangle = Path().apply {
                        moveTo(0f, size.height * .25f)
                        lineTo(size.width, size.height * .25f)
                        lineTo(size.width / 2, size.height * .75f)
                        close()
                    }
                    drawPath(triangle, accentColor)
                }
            }
        }
        if (!unavailable && action is FolderAction.App) {
            Text(stringResource(R.string.icon_swipe_work_backup_notice), color = FolderShortcutSecondary,
                style = FolderShortcutCaptionStyle)
        }
    }
}
