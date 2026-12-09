package dev.vladon.vesna.launcher.ui

import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppShortcutEditDialog(
    app: LauncherApp,
    editor: RenameEditorState,
    apps: List<LauncherApp>,
    up: AppKey?,
    down: AppKey?,
    upUnavailable: Boolean,
    downUnavailable: Boolean,
    onClearUp: () -> Unit,
    onClearDown: () -> Unit,
    onPickIcon: () -> Unit,
    onPickUp: () -> Unit,
    onPickDown: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onReset: () -> Unit,
) {
    val title = stringResource(R.string.folder_shortcut_edit_title)
    val fieldLabel = stringResource(R.string.folder_shortcut_app_label)
    val errorMessage = stringResource(R.string.name_required)
    val done = stringResource(R.string.icon_swipe_done)
    val reset = stringResource(R.string.rename_reset)
    val cancel = stringResource(android.R.string.cancel)
    val options = stringResource(R.string.icon_swipe_edit_options)
    val changeIconLabel = stringResource(R.string.pin_icon_change)
    val locale = LocalConfiguration.current.locales[0]
    var dialogWindow by remember { mutableStateOf<Window?>(null) }
    val focusRequester = remember { FocusRequester() }
    val artwork = remember(app.icon) { shapedIconDrawable(app.icon, IconShape.mode, IconShape.custom) }
    var optionsOpen by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val submit: () -> Unit = {
        if (!editor.saving) {
            val value = editor.draft.text.toString().trim()
            if (value.isEmpty()) {
                editor.showValueError = true
                editor.keyboardRequested = true
                focusRequester.requestFocus()
                dialogWindow?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.ime()) }
            } else {
                onSave(value)
            }
        }
    }
    LaunchedEffect(editor.showValueError) {
        if (editor.showValueError) {
            snapshotFlow { editor.draft.text.isNotBlank() }.first { it }
            editor.showValueError = false
        }
    }
    val handleBack: () -> Unit = {
        val window = dialogWindow
        if (window != null && ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
            editor.keyboardRequested = false
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
        } else if (!editor.saving) onDismiss()
    }
    Dialog(
        onDismissRequest = handleBack,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false, windowTitle = title),
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val windowInfo = LocalWindowInfo.current
        val headingFocusRequester = remember { FocusRequester() }
        var initialized by remember { mutableStateOf(false) }
        BackHandler(onBack = handleBack)
        SideEffect {
            dialogWindow = window
            window.setDimAmount(.32f)
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK &&
                (event.type == KeyEventType.KeyDown || event.type == KeyEventType.KeyUp)) {
                if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) handleBack()
                true
            } else if (event.type != KeyEventType.KeyUp || event.nativeKeyEvent.isCanceled) false
            else when (event.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_ESCAPE -> if (!editor.saving) { onDismiss(); true } else false
                KeyEvent.KEYCODE_MENU -> if (!editor.saving) { optionsOpen = true; true } else false
                KeyEvent.KEYCODE_F10 -> if (!editor.saving && event.nativeKeyEvent.isShiftPressed) { optionsOpen = true; true } else false
                else -> false
            }
        }) {
            Box(Modifier.matchParentSize().pointerInput(onDismiss, editor.saving) { detectTapGestures { if (!editor.saving) onDismiss() } })
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier.padding(top = 44.dp.coerceAtMost(maxHeight / 4)).width((maxWidth - 32.dp).coerceAtLeast(1.dp).coerceAtMost(560.dp))
                        .heightIn(max = (maxHeight - 32.dp).coerceAtLeast(1.dp))
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                    shape = MaterialTheme.shapes.extraLarge, color = FolderShortcutSurface,
                    contentColor = FolderShortcutText, shadowElevation = 8.dp,
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 12.dp)) {
                        Box {
                            Text(title, Modifier.fillMaxWidth().heightIn(min = 48.dp).pointerInput(editor.saving) { detectTapGestures(onLongPress = { if (!editor.saving) optionsOpen = true }) }
                                .focusRequester(headingFocusRequester)
                                .focusable()
                                .semantics {
                                    heading()
                                    onLongClick(label = options) { if (editor.saving) false else { optionsOpen = true; true } }
                                    customActions = if (editor.saving) emptyList() else listOf(
                                        CustomAccessibilityAction(reset) { onReset(); true },
                                        CustomAccessibilityAction(cancel) { onDismiss(); true },
                                    )
                                }, style = MaterialTheme.typography.titleLarge)
                            DropdownMenu(expanded = optionsOpen, onDismissRequest = { optionsOpen = false }) {
                                DropdownMenuItem(text = { Text(reset) }, onClick = { optionsOpen = false; onReset() }, enabled = !editor.saving)
                                DropdownMenuItem(text = { Text(cancel) }, onClick = { optionsOpen = false; onDismiss() }, enabled = !editor.saving)
                            }
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val stacked = maxWidth < 200.dp || LocalDensity.current.fontScale >= 1.4f
                            val previewSize = if (maxWidth < 280.dp || stacked) 64.dp else 96.dp
                            val gap = if (previewSize == 64.dp) 16.dp else 24.dp
                            val preview = @Composable {
                                Box(Modifier.size(previewSize).background(FolderShortcutPreview, RoundedCornerShape(16.dp))
                                    .clickable(enabled = !editor.saving, role = Role.Button) { editor.keyboardRequested = false; keyboard?.hide(); focusManager.clearFocus(); onPickIcon() }
                                    .semantics { contentDescription = changeIconLabel },
                                    contentAlignment = Alignment.Center) {
                                    AndroidView(factory = { context -> ImageView(context).apply {
                                        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                        setImageDrawable(artwork)
                                    } }, update = { view -> if (view.drawable !== artwork) view.setImageDrawable(artwork) },
                                        modifier = Modifier.size(if (previewSize == 64.dp) 48.dp else 72.dp))
                                }
                            }
                            val form = @Composable {
                                Spacer(Modifier.height(2.dp))
                                BasicTextField(
                                    state = editor.draft,
                                    enabled = !editor.saving,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(focusRequester)
                                        .onFocusChanged { focused = it.isFocused; if (it.isFocused && initialized) editor.keyboardRequested = true }
                                        .semantics {
                                            if (editor.showValueError) error(errorMessage)
                                        },
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = FolderShortcutText),
                                    cursorBrush = SolidColor(FolderShortcutAccent),
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                                    onKeyboardAction = { submit() },
                                    decorator = { inner ->
                                        Column {
                                            Text(fieldLabel, modifier = Modifier.semantics(mergeDescendants = true) { }, color = FolderShortcutAccent,
                                                style = FolderShortcutCaptionStyle)
                                            Box(Modifier.fillMaxWidth().heightIn(min = 26.dp), contentAlignment = Alignment.CenterStart) { inner() }
                                            Box(Modifier.fillMaxWidth().height(3.dp), contentAlignment = Alignment.BottomStart) {
                                                Spacer(Modifier.fillMaxWidth().height(if (focused) 3.dp else 2.dp).background(FolderShortcutAccent))
                                            }
                                        }
                                    },
                                )
                                if (editor.showValueError) Text(errorMessage, color = MaterialTheme.colorScheme.error, style = FolderShortcutCaptionStyle)
                                if (editor.saveFailed) Text(stringResource(R.string.rename_save_retry), color = MaterialTheme.colorScheme.error, style = FolderShortcutCaptionStyle)
                                Spacer(Modifier.height(3.dp))
                                IconSwipeEditorRow(up, apps, R.string.icon_swipe_up, !editor.saving, unavailable = upUnavailable, onClear = onClearUp) { editor.keyboardRequested = false; focusManager.clearFocus(); onPickUp() }
                                IconSwipeEditorRow(down, apps, R.string.icon_swipe_down, !editor.saving, unavailable = downUnavailable, onClear = onClearDown) { editor.keyboardRequested = false; focusManager.clearFocus(); onPickDown() }
                            }
                            if (stacked) Column { preview(); Spacer(Modifier.height(16.dp)); form() }
                            else Row(horizontalArrangement = Arrangement.Start) {
                                preview()
                                Spacer(Modifier.width(gap))
                                Column(Modifier.weight(1f)) { form() }
                            }
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            TextButton(onClick = onDismiss, enabled = !editor.saving, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(cancel)
                            }
                            Box(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                                .vesnaFocusRing(radius = 4.dp).clickable(enabled = !editor.saving, role = Role.Button, onClick = submit)
                                .semantics { contentDescription = done }, contentAlignment = Alignment.CenterEnd) {
                                Text(done.uppercase(locale), color = FolderShortcutAccent, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
        val imeVisible = WindowInsets.isImeVisible
        var sawIme by remember { mutableStateOf(false) }
        LaunchedEffect(window) {
            val mode = window.attributes.softInputMode
            window.setSoftInputMode((mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE.inv()) or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            if (editor.keyboardRequested) {
                focusRequester.requestFocus()
                keyboard?.show()
            } else {
                headingFocusRequester.requestFocus()
                keyboard?.hide()
            }
            initialized = true
        }
        LaunchedEffect(imeVisible, focused, windowInfo.isWindowFocused, initialized) {
            if (initialized && windowInfo.isWindowFocused) {
                if (focused && imeVisible) {
                    sawIme = true
                    editor.keyboardRequested = true
                } else if (!imeVisible && sawIme) {
                    sawIme = false
                    editor.keyboardRequested = false
                }
            }
        }
    }
}
