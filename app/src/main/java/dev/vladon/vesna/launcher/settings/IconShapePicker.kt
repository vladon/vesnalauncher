package dev.vladon.vesna.launcher.settings

import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.iconShapePath
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import kotlin.math.roundToInt

internal fun iconShapeLabel(shape: IconShapeMode): Int = when (shape) {
    IconShapeMode.SYSTEM -> R.string.settings_icon_shape_system
    IconShapeMode.ROUND -> R.string.icon_shape_round
    IconShapeMode.SQUIRCLE -> R.string.icon_shape_squircle
    IconShapeMode.ROUNDED_SQUARE -> R.string.settings_icon_shape_rounded_square
    IconShapeMode.FLOWER -> R.string.icon_shape_flower
    IconShapeMode.SQUARE -> R.string.icon_shape_square
    IconShapeMode.TEARDROP -> R.string.icon_shape_teardrop
    IconShapeMode.PEBBLE -> R.string.icon_shape_pebble
    IconShapeMode.VESSEL -> R.string.icon_shape_vessel
    IconShapeMode.PENTAGON -> R.string.icon_shape_pentagon
    IconShapeMode.HEXAGON_FLAT -> R.string.icon_shape_hexagon_flat
    IconShapeMode.HEXAGON_POINT -> R.string.icon_shape_hexagon_point
    IconShapeMode.HEPTAGON -> R.string.icon_shape_heptagon
    IconShapeMode.OCTAGON -> R.string.icon_shape_octagon
    IconShapeMode.CROP -> R.string.icon_shape_crop
    IconShapeMode.CUSTOM -> R.string.icon_shape_custom
}

private val mainShapes = listOf(IconShapeMode.ROUND, IconShapeMode.SQUIRCLE, IconShapeMode.ROUNDED_SQUARE, IconShapeMode.FLOWER)

@Composable
internal fun IconShapePicker(
    shape: IconShapeMode,
    custom: CustomIconShape,
    onSelect: (IconShapeMode) -> Unit,
    onCustomChange: (CustomIconShape) -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    val extraSelected = shape !in mainShapes && shape != IconShapeMode.CUSTOM
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.4f) 2 else 4
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            mainShapes.chunked(columns).forEach { choices ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    choices.forEach { choice ->
                        ShapeChoice(choice, custom, choice == shape, Modifier.weight(1f)) { onSelect(choice) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                if (columns == 4) Spacer(Modifier.weight(1f))
                val selectedLabel = stringResource(iconShapeLabel(shape))
                Column(
                    Modifier.weight(1f).heightIn(min = 108.dp).vesnaFocusRing()
                        .clickable(role = Role.Button) { more = true }
                        .semantics { if (extraSelected) stateDescription = selectedLabel }
                        .padding(vertical = 8.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        ShapePreview(IconShapeMode.HEXAGON_FLAT, custom, if (extraSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f), Modifier.size(42.dp))
                        Text("⋮", modifier = Modifier.clearAndSetSemantics { }, color = MaterialTheme.colorScheme.surface, style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.icon_shape_more), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                }
                ShapeChoice(IconShapeMode.CUSTOM, custom, shape == IconShapeMode.CUSTOM, Modifier.weight(1f)) {
                    onSelect(IconShapeMode.CUSTOM)
                    editor = true
                }
                if (columns == 4) Spacer(Modifier.weight(1f))
            }
        }
    }
    if (more) {
        AlertDialog(
            onDismissRequest = { more = false },
            title = { Text(stringResource(R.string.settings_icon_shape)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    IconShapeMode.entries.filter { it !in mainShapes && it != IconShapeMode.CUSTOM }.forEach { choice ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing()
                                .selectable(choice == shape, role = Role.RadioButton) { onSelect(choice); more = false },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = choice == shape, onClick = null)
                            ShapePreview(choice, custom, MaterialTheme.colorScheme.primary, Modifier.padding(horizontal = 8.dp).size(32.dp))
                            Text(stringResource(iconShapeLabel(choice)))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { more = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    if (editor) {
        AlertDialog(
            onDismissRequest = { editor = false },
            title = { Text(stringResource(R.string.icon_shape_custom)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val labels = listOf(R.string.icon_corner_top_left, R.string.icon_corner_top_right, R.string.icon_corner_bottom_right, R.string.icon_corner_bottom_left)
                    labels.forEachIndexed { index, label ->
                        val corner = custom.corners[index]
                        fun update(value: IconCorner) {
                            onCustomChange(CustomIconShape(custom.corners.toMutableList().also { it[index] = value }))
                        }
                        Text(stringResource(label) + "  " + stringResource(R.string.icon_corner_percent, corner.percent), style = MaterialTheme.typography.titleSmall)
                        val sliderLabel = stringResource(label)
                        Slider(value = corner.percent.toFloat(), onValueChange = { update(corner.copy(percent = it.roundToInt())) }, valueRange = 0f..100f, modifier = Modifier.semantics { contentDescription = sliderLabel })
                        Column(Modifier.selectableGroup()) {
                            IconCornerType.entries.forEach { type ->
                                FilterChip(selected = corner.type == type, onClick = { update(corner.copy(type = type)) }, label = {
                                    Text(stringResource(when (type) {
                                        IconCornerType.ROUND -> R.string.icon_shape_round
                                        IconCornerType.SQUIRCLE -> R.string.icon_shape_squircle
                                        IconCornerType.CROP -> R.string.icon_shape_crop
                                    }))
                                })
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editor = false }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

@Composable
private fun ShapeChoice(shape: IconShapeMode, custom: CustomIconShape, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f)
    Column(
        modifier.heightIn(min = 108.dp).vesnaFocusRing().selectable(selected, role = if (shape == IconShapeMode.CUSTOM) Role.Button else Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            ShapePreview(shape, custom, color, Modifier.size(42.dp))
            if (shape == IconShapeMode.CUSTOM) {
                val sliderColor = MaterialTheme.colorScheme.surface
                Canvas(Modifier.size(24.dp)) {
                    val ys = listOf(.25f, .5f, .75f)
                    val knobs = listOf(.35f, .65f, .4f)
                    ys.forEachIndexed { index, y ->
                        drawLine(sliderColor, androidx.compose.ui.geometry.Offset(size.width * .2f, size.height * y), androidx.compose.ui.geometry.Offset(size.width * .8f, size.height * y), strokeWidth = 1.5.dp.toPx())
                        drawCircle(sliderColor, radius = 2.dp.toPx(), center = androidx.compose.ui.geometry.Offset(size.width * knobs[index], size.height * y))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(iconShapeLabel(shape)), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun ShapePreview(shape: IconShapeMode, custom: CustomIconShape, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val path = iconShapePath(shape, custom)
        path.transform(Matrix().apply { setScale(size.width, size.height) })
        drawPath(path.asComposePath(), color)
    }
}
