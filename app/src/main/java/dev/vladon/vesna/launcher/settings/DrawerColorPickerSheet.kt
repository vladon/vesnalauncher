package dev.vladon.vesna.launcher.settings

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import java.util.Locale

private val commonDrawerColors = listOf(
    AndroidColor.BLACK,
    0xFF009688.toInt(),
    0xFFFFEB3B.toInt(),
    0xFFD32F2F.toInt(),
    0xFF673AB7.toInt(),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DrawerColorPickerSheet(initialColor: Int?, onConfirm: (Int?) -> Unit, onDismiss: () -> Unit) {
    var automatic by rememberSaveable { mutableStateOf(initialColor == null) }
    var manualColor by rememberSaveable { mutableStateOf((initialColor ?: AndroidColor.WHITE) or 0xFF000000.toInt()) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }

    fun confirm(color: Int?) {
        if (!finished) {
            finished = true
            onConfirm(color?.or(0xFF000000.toInt()))
        }
    }

    fun dismiss() {
        if (!finished) {
            finished = true
            onDismiss()
        }
    }

    if (finished) return
    val colors = MaterialTheme.colorScheme
    val saveLabel = stringResource(R.string.rename_save)
    val cancelLabel = stringResource(android.R.string.cancel)
    val automaticLabel = stringResource(R.string.drawer_color_automatic)
    val infoLabel = stringResource(R.string.drawer_color_automatic_info)
    ModalBottomSheet(
        onDismissRequest = ::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (advanced) Color.Transparent else colors.surfaceContainerHigh,
        scrimColor = if (advanced) Color.Transparent else BottomSheetDefaults.ScrimColor,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.7f).alpha(if (advanced) 0f else 1f).then(if (advanced) Modifier.clearAndSetSemantics {} else Modifier)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { confirm(if (automatic) null else manualColor) },
                    modifier = Modifier.vesnaFocusRing().semantics { contentDescription = saveLabel },
                ) {
                    Canvas(Modifier.size(24.dp)) {
                        val stroke = 2.dp.toPx()
                        drawLine(colors.primary, Offset(size.width * .16f, size.height * .52f), Offset(size.width * .42f, size.height * .78f), stroke, StrokeCap.Round)
                        drawLine(colors.primary, Offset(size.width * .42f, size.height * .78f), Offset(size.width * .84f, size.height * .24f), stroke, StrokeCap.Round)
                    }
                }
                IconButton(
                    onClick = ::dismiss,
                    modifier = Modifier.vesnaFocusRing().semantics { contentDescription = cancelLabel },
                ) {
                    Canvas(Modifier.size(24.dp)) {
                        val stroke = 2.dp.toPx()
                        drawLine(colors.primary, Offset(size.width * .22f, size.height * .22f), Offset(size.width * .78f, size.height * .78f), stroke, StrokeCap.Round)
                        drawLine(colors.primary, Offset(size.width * .78f, size.height * .22f), Offset(size.width * .22f, size.height * .78f), stroke, StrokeCap.Round)
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(24.dp))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 24.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        automaticLabel,
                        Modifier.weight(1f).clearAndSetSemantics {},
                        color = colors.onSurface,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    IconButton(
                        onClick = { showInfo = true },
                        modifier = Modifier.size(48.dp).vesnaFocusRing().semantics { contentDescription = infoLabel },
                    ) {
                        Canvas(Modifier.size(24.dp)) {
                            val ink = colors.onSurfaceVariant
                            drawCircle(ink, radius = size.minDimension * .36f, style = Stroke(2.dp.toPx()))
                            drawCircle(ink, radius = 1.dp.toPx(), center = Offset(center.x, size.height * .34f))
                            drawLine(ink, Offset(center.x, size.height * .47f), Offset(center.x, size.height * .68f), 2.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    val switchFocus = remember { FocusRequester() }
                    var switchFocused by remember { mutableStateOf(false) }
                    Box(
                        Modifier.size(48.dp).vesnaFocusRing()
                            .focusRequester(switchFocus)
                            .onFocusChanged { switchFocused = it.isFocused }
                            .clearAndSetSemantics {
                                contentDescription = automaticLabel
                                role = Role.Switch
                                toggleableState = if (automatic) ToggleableState.On else ToggleableState.Off
                                focused = switchFocused
                                requestFocus { switchFocus.requestFocus() }
                                onClick { automatic = !automatic; true }
                            }
                            .toggleable(value = automatic, role = Role.Switch) { automatic = it },
                        contentAlignment = Alignment.Center,
                    ) {
                        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                        Canvas(Modifier.size(width = 36.dp, height = 24.dp)) {
                            val trackHeight = 14.dp.toPx()
                            drawRoundRect(
                                color = if (automatic) colors.primary.copy(alpha = .28f) else colors.onSurface.copy(alpha = .3f),
                                topLeft = Offset(0f, center.y - trackHeight / 2f),
                                size = Size(size.width, trackHeight),
                                cornerRadius = CornerRadius(trackHeight / 2f),
                            )
                            val radius = 10.dp.toPx()
                            val thumbX = if (automatic != rtl) size.width - radius else radius
                            drawCircle(
                                color = if (automatic) colors.primary else colors.outline,
                                radius = radius,
                                center = Offset(thumbX, center.y),
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.drawer_color_common).uppercase(),
                    Modifier.padding(start = 24.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
                    color = colors.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup()) {
                    commonDrawerColors.forEach { argb ->
                        val hex = remember(argb) { String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF) }
                        val description = stringResource(R.string.settings_style_color_value, hex)
                        val isSelected = !automatic && manualColor == argb
                        val swatchFocus = remember { FocusRequester() }
                        var swatchFocused by remember { mutableStateOf(false) }
                        Box(
                            Modifier.size(48.dp).vesnaFocusRing()
                                .focusRequester(swatchFocus)
                                .onFocusChanged { swatchFocused = it.isFocused }
                                .clearAndSetSemantics {
                                    contentDescription = description
                                    role = Role.RadioButton
                                    toggleableState = if (isSelected) ToggleableState.On else ToggleableState.Off
                                    if (automatic) {
                                        disabled()
                                    } else {
                                        focused = swatchFocused
                                        requestFocus { swatchFocus.requestFocus() }
                                        onClick { manualColor = argb; true }
                                    }
                                }
                                .selectable(selected = isSelected, enabled = !automatic, role = Role.RadioButton) { manualColor = argb },
                            contentAlignment = Alignment.Center,
                        ) {
                            val swatch = Color(argb)
                            Canvas(Modifier.size(32.dp)) {
                                val alpha = if (automatic) .38f else 1f
                                drawCircle(colors.outline.copy(alpha = alpha), style = Stroke(1.dp.toPx()))
                                drawCircle(swatch.copy(alpha = alpha), radius = size.minDimension * .43f)
                                if (isSelected) {
                                    val ink = if (swatch.luminance() > .4f) Color.Black else Color.White
                                    val stroke = 2.dp.toPx()
                                    drawLine(ink, Offset(size.width * .25f, size.height * .52f), Offset(size.width * .43f, size.height * .68f), stroke, StrokeCap.Round)
                                    drawLine(ink, Offset(size.width * .43f, size.height * .68f), Offset(size.width * .76f, size.height * .32f), stroke, StrokeCap.Round)
                                }
                            }
                        }
                    }
                }
            }
            val advancedInk = if (automatic) colors.onSurface.copy(alpha = .38f) else colors.onSurface
            val advancedIcon = if (automatic) colors.primary.copy(alpha = .38f) else colors.primary
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing()
                    .clickable(enabled = !automatic, role = Role.Button) { advanced = true }
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.drawer_color_advanced), Modifier.weight(1f), color = advancedInk, style = MaterialTheme.typography.bodyLarge)
                Canvas(Modifier.size(24.dp)) {
                    val stroke = 2.dp.toPx()
                    for (index in 0..2) {
                        val y = size.height * (.25f + .25f * index)
                        val x = size.width * (if (index == 1) .65f else .35f)
                        drawLine(advancedIcon, Offset(size.width * .12f, y), Offset(size.width * .88f, y), stroke, StrokeCap.Round)
                        drawLine(advancedIcon, Offset(x, y - size.height * .12f), Offset(x, y + size.height * .12f), stroke, StrokeCap.Round)
                    }
                }
            }
        }
    }
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(infoLabel) },
            text = { Text(stringResource(R.string.drawer_color_automatic_explanation)) },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
    if (advanced) {
        DrawerAdvancedColorSheet(
            initialColor = manualColor,
            onConfirm = { confirm(it) },
            onDismiss = { advanced = false },
        )
    }
}
