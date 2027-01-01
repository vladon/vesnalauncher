package dev.vladon.vesna.launcher.ui

import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vladon.vesna.launcher.R

internal enum class LocalShortcut(val titleRes: Int, val iconRes: Int) {
    ACTION(R.string.widget_local_action, R.drawable.ic_drawer_vesna),
    ACTIVITY(R.string.widget_local_activity, R.drawable.ic_gesture_recents),
    APPS(R.string.widget_local_apps, R.drawable.ic_open_drawer),
}

internal data class LocalShortcutEntry(val kind: LocalShortcut, val label: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalShortcutRow(
    entries: List<LocalShortcutEntry>,
    enabled: Boolean,
    modifier: Modifier,
    onLocalShortcut: (LocalShortcut, View?) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val tileWidth = with(LocalDensity.current) { maxOf(80.dp, 16.sp.toDp() * 6) }
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = (maxWidth / tileWidth).toInt().coerceIn(1, 3)) {
            entries.forEach { entry ->
                key(entry.kind) {
                    LocalShortcutTile(entry, enabled, Modifier.weight(1f), onLocalShortcut)
                }
            }
        }
    }
}

@Composable
private fun LocalShortcutTile(
    entry: LocalShortcutEntry,
    enabled: Boolean,
    modifier: Modifier,
    onLocalShortcut: (LocalShortcut, View?) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val setup = stringResource(R.string.widget_local_setup)
    val currentShortcut by rememberUpdatedState(onLocalShortcut)
    var icon by remember { mutableStateOf<ImageView?>(null) }
    var pressed by remember { mutableStateOf(false) }
    Column(
        modifier.padding(VesnaFocusRingOutset).vesnaFocusRing(radius = 8.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (enabled) onClick(setup) { onLocalShortcut(entry.kind, null); true } else disabled()
            }
            .onPreviewKeyEvent { event ->
                if (!enabled) return@onPreviewKeyEvent false
                val key = event.nativeKeyEvent
                when (key.keyCode) {
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                    KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_CENTER -> {
                        if (key.action == KeyEvent.ACTION_UP && !key.isCanceled) onLocalShortcut(entry.kind, null)
                        true
                    }
                    else -> false
                }
            }
            .focusable(enabled)
            .pointerInput(enabled, context, entry.kind) {
                if (!enabled) return@pointerInput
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
                        icon?.takeIf { it.isAttachedToWindow }?.let { currentShortcut(entry.kind, it) }
                    },
                )
            }
            .background(if (pressed) colors.onSurface.copy(alpha = 0.1f) else Color.Transparent, MaterialTheme.shapes.small)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Draw the entire preview in the View so its drag shadow matches the tile.
        val branded = entry.kind == LocalShortcut.ACTION
        val inset = with(LocalDensity.current) { (if (branded) 12.dp else 16.dp).roundToPx() }
        AndroidView(
            modifier = Modifier.size(72.dp),
            factory = { viewContext ->
                ImageView(viewContext).apply {
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
                    setImageResource(entry.kind.iconRes)
                    icon = this
                }
            },
            update = { view ->
                view.setPadding(inset, inset, inset, inset)
                (view.background as GradientDrawable).setColor(colors.primaryContainer.toArgb())
                if (!branded) view.setColorFilter(colors.onPrimaryContainer.toArgb())
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(entry.label, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Text(stringResource(R.string.widget_picker_shortcut), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}
