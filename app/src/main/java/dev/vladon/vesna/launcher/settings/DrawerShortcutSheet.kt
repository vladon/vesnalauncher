package dev.vladon.vesna.launcher.settings

import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.addDrawerShortcut
import dev.vladon.vesna.launcher.ui.startDrawerShortcutDrag
import dev.vladon.vesna.launcher.ui.vesnaFocusRing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DrawerShortcutSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.app_name),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.drawer_shortcut_instruction),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            DrawerShortcutTile(onDismiss)
            Spacer(Modifier.height(32.dp))
            Button(onClick = onDismiss, modifier = Modifier.align(Alignment.End).vesnaFocusRing()) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    }
}

@Composable
private fun DrawerShortcutTile(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val addLabel = stringResource(R.string.menu_add_to_home)
    var icon by remember { mutableStateOf<ImageView?>(null) }
    var pressed by remember { mutableStateOf(false) }

    // Non-pointer activation places the shortcut without requiring a drag.
    fun place() {
        addDrawerShortcut(context)
        onDismiss()
    }

    Column(
        Modifier.vesnaFocusRing(radius = 12.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(addLabel) { place(); true }
            }
            .onPreviewKeyEvent { event ->
                val key = event.nativeKeyEvent
                when (key.keyCode) {
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                    KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_CENTER -> {
                        if (key.action == KeyEvent.ACTION_UP && !key.isCanceled) place()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .pointerInput(context, onDismiss) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                        }
                    },
                    onTap = { Toast.makeText(context, R.string.drawer_shortcut_drag_hint, Toast.LENGTH_SHORT).show() },
                    onLongPress = {
                        if (icon?.let { startDrawerShortcutDrag(it) } == true) onDismiss()
                    },
                )
            }
            .background(
                if (pressed) MaterialTheme.colorScheme.onSurface.copy(alpha = .1f) else Color.Transparent,
                MaterialTheme.shapes.medium,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AndroidView(
            modifier = Modifier.size(54.dp),
            factory = { viewContext ->
                ImageView(viewContext).apply {
                    setImageResource(R.drawable.ic_drawer_shortcut)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    isFocusable = false
                    icon = this
                }
            },
        )
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.drawer_title), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.widget_picker_shortcut),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
    }
}
