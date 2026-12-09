package dev.vladon.vesna.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import dev.vladon.vesna.launcher.R
import kotlinx.coroutines.flow.first

internal class RenameEditorState(initialValue: String, selectAll: Boolean = true) {
    val draft = TextFieldState(initialValue, TextRange(if (selectAll) 0 else initialValue.length, initialValue.length))
    var showValueError by mutableStateOf(false)
    var keyboardRequested by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var saveFailed by mutableStateOf(false)
}

/**
 * The shared Material name editor for a saved action pin. The draft must not be blank.
 * [onReset], when provided, restores the default name — clearing a label
 * override — instead of saving the draft.
 */
@Composable
internal fun VesnaRenameDialog(
    editor: RenameEditorState,
    title: String,
    fieldLabel: String,
    errorMessage: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onReset: (() -> Unit)? = null,
) {
    val draft = editor.draft
    val showValueError = editor.showValueError
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(showValueError) {
        if (showValueError) {
            snapshotFlow { draft.text.isNotBlank() }.first { it }
            editor.showValueError = false
        }
    }

    val submit: () -> Unit = {
        if (!editor.saving) {
            val value = draft.text.toString().trim()
            if (value.isEmpty()) {
                editor.showValueError = true
                focusRequester.requestFocus()
            } else {
                onSave(value)
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!editor.saving) onDismiss() },
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            windowTitle = title,
        ),
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        val keyboard = LocalSoftwareKeyboardController.current
        val handleBack: () -> Unit = {
            if (ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
                WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
            } else {
                if (!editor.saving) onDismiss()
            }
        }
        BackHandler(onBack = handleBack)
        SideEffect { window.setDimAmount(0.32f) }
        // Intercept Back before the selected text field consumes it to clear selection.
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.key == Key.Back && event.type == KeyEventType.KeyUp) {
                if (!event.nativeKeyEvent.isCanceled) handleBack()
                true
            } else {
                false
            }
        }) {
            // The window covers the display to receive IME insets. Keep outside taps
            // dismissible without making the backdrop an accessibility focus stop.
            Box(Modifier.matchParentSize().pointerInput(onDismiss) {
                detectTapGestures { if (!editor.saving) onDismiss() }
            })
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().safeDrawingPadding(),
                contentAlignment = Alignment.Center,
            ) {
                val availableHeight = maxHeight
                val standardFieldHeight = with(LocalDensity.current) {
                    MaterialTheme.typography.bodyLarge.lineHeight.toDp() +
                        MaterialTheme.typography.bodySmall.lineHeight.toDp() + 32.dp
                }
                val compactField = availableHeight < standardFieldHeight
                val submitFromField: () -> Unit = {
                    submit()
                    // In this space the keyboard leaves room for the field, not its error.
                    if (compactField && draft.text.isBlank()) keyboard?.hide()
                }
                Surface(
                    modifier = Modifier.width((maxWidth - 48.dp).coerceIn(280.dp, 560.dp)),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    // The title and actions must scroll too: with the IME open they
                    // can be taller than the entire space available for the editor.
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                        Text(
                            text = title,
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(Modifier.height(16.dp))
                        OutlinedTextField(
                            state = draft,
                            enabled = !editor.saving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .then(if (compactField) Modifier.heightIn(max = availableHeight) else Modifier)
                                .semantics {
                                    if (compactField) contentDescription = fieldLabel
                                    if (showValueError) error(errorMessage)
                                },
                            label = if (compactField) null else ({ Text(fieldLabel) }),
                            isError = showValueError,
                            contentPadding = if (compactField) {
                                PaddingValues(horizontal = 16.dp)
                            } else {
                                OutlinedTextFieldDefaults.contentPadding()
                            },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Done,
                            ),
                            onKeyboardAction = { submitFromField() },
                        )
                        if (showValueError) {
                            Text(
                                text = errorMessage,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (editor.saveFailed) {
                            Text(
                                text = stringResource(R.string.rename_save_retry),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (onReset != null) {
                                TextButton(onClick = onReset, enabled = !editor.saving) {
                                    Text(stringResource(R.string.rename_reset))
                                }
                            }
                            TextButton(onClick = onDismiss, enabled = !editor.saving) {
                                Text(stringResource(android.R.string.cancel))
                            }
                            TextButton(onClick = submitFromField, enabled = !editor.saving) {
                                Text(stringResource(R.string.rename_save))
                            }
                        }
                    }
                }
            }
        }
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(focusRequester) {
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
}
