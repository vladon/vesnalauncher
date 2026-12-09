package dev.vladon.vesna.launcher.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.vladon.vesna.launcher.R
import java.util.Locale

@Composable
internal fun CustomPaletteDialog(seed: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(seed) }
    val hues = remember {
        listOf(
            0xFFE7007B.toInt(), 0xFFEB0059.toInt(), 0xFFEC1335.toInt(), 0xFFE82400.toInt(), 0xFFD14A00.toInt(), 0xFFC05900.toInt(),
            0xFFB36200.toInt(), 0xFFA96900.toInt(), 0xFF9E6E01.toInt(), 0xFF947200.toInt(), 0xFF897600.toInt(), 0xFF7D7A01.toInt(),
            0xFF6B7F00.toInt(), 0xFF548400.toInt(), 0xFF1C8A00.toInt(), 0xFF008A35.toInt(), 0xFF008952.toInt(), 0xFF008865.toInt(),
            0xFF008772.toInt(), 0xFF00857D.toInt(), 0xFF018489.toInt(), 0xFF008392.toInt(), 0xFF00829C.toInt(), 0xFF0081A8.toInt(),
            0xFF017FB6.toInt(), 0xFF007CC7.toInt(), 0xFF0077DE.toInt(), 0xFF016EFF.toInt(), 0xFF4C66FF.toInt(), 0xFF715CFF.toInt(),
            0xFF8A50FF.toInt(), 0xFFA33DFF.toInt(), 0xFFBE0AFF.toInt(), 0xFFCB00E4.toInt(), 0xFFD700C1.toInt(), 0xFFE1009D.toInt(),
        ).chunked(6)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        SideEffect { window.setDimAmount(0.32f) }
        Surface(
            modifier = Modifier.padding(horizontal = 8.dp).widthIn(max = 350.dp).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.settings_style_custom_color),
                    Modifier.fillMaxWidth().semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    val diameter = minOf(38.dp, (maxWidth / 6 - 6.dp).coerceAtLeast(0.dp))
                    Column(Modifier.fillMaxWidth().selectableGroup()) {
                        hues.forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { argb ->
                                    val color = Color(argb)
                                    val description = stringResource(R.string.settings_style_color_value, String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF))
                                    Box(
                                        Modifier.weight(1f).height(48.dp)
                                            .clearAndSetSemantics {
                                                contentDescription = description
                                                role = Role.RadioButton
                                                toggleableState = if (selected == argb) ToggleableState.On else ToggleableState.Off
                                                onClick { selected = argb; true }
                                            }
                                            .selectable(selected = selected == argb, role = Role.RadioButton) { selected = argb },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            Modifier.size(diameter).background(color, CircleShape)
                                                .then(if (selected == argb) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (selected == argb) Text("✓", color = if (color.luminance() > .4f) Color.Black else Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth().padding(end = 24.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { onConfirm(selected) }) { Text(stringResource(android.R.string.ok)) }
                }
            }
        }
    }
}
