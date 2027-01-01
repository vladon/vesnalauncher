package dev.vladon.vesna.launcher.settings

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import java.text.NumberFormat

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DrawerGridSetting(grid: DrawerGrid?, onCommit: (DrawerGrid) -> Unit) {
    val parentDensity = LocalDensity.current
    var rowWidthPx by rememberSaveable { mutableIntStateOf(0) }
    val dialogMaxWidth = if (rowWidthPx > 0) minOf(440.dp, with(parentDensity) { rowWidthPx.toDp() }) else 440.dp
    val configuration = LocalConfiguration.current
    val currentLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var editing by rememberSaveable { mutableStateOf(false) }
    var landscape by rememberSaveable { mutableStateOf(currentLandscape) }
    var portraitRows by rememberSaveable { mutableIntStateOf(6) }
    var portraitColumns by rememberSaveable { mutableIntStateOf(5) }
    var landscapeRows by rememberSaveable { mutableIntStateOf(5) }
    var landscapeColumns by rememberSaveable { mutableIntStateOf(6) }
    val currentRows = if (landscape) landscapeRows else portraitRows
    val currentColumns = if (landscape) landscapeColumns else portraitColumns
    val rows = grid?.rows(currentLandscape)
    val columns = grid?.columns(currentLandscape)

    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp).onSizeChanged { rowWidthPx = it.width }.clickable(role = Role.Button) {
            val initial = grid ?: DrawerGrid(6, 4, 4, 4)
            portraitRows = initial.portraitRows
            portraitColumns = initial.portraitColumns
            landscapeRows = initial.landscapeRows
            landscapeColumns = initial.landscapeColumns
            landscape = currentLandscape
            editing = true
        }.padding(horizontal = 8.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_drawer_grid), style = homePreferenceStyle(), color = MaterialTheme.colorScheme.onSurface)
            val summaryStyle = MaterialTheme.typography.bodyMedium
            val summaryColor = MaterialTheme.colorScheme.onSurfaceVariant
            if (rows != null && columns != null) {
                val description = stringResource(R.string.settings_drawer_grid_description, rows, columns)
                val numbers = remember(configuration.locales[0]) { NumberFormat.getIntegerInstance(configuration.locales[0]) }
                Text(
                    stringResource(R.string.settings_workspace_grid_summary_fmt, numbers.format(rows), numbers.format(columns)),
                    modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(description) },
                    style = summaryStyle,
                    color = summaryColor,
                )
            } else {
                Text(stringResource(R.string.settings_drawer_grid_auto), style = summaryStyle, color = summaryColor)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (rows != null && columns != null) {
            DrawerGridDiagram(rows, columns, Modifier.size(width = 48.dp, height = 60.dp).clearAndSetSemantics { }, compact = true)
        } else {
            Box(Modifier.size(width = 48.dp, height = 60.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_open_drawer), contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (!editing) return

    Dialog(onDismissRequest = { editing = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalDensity provides parentDensity) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        SideEffect { window.setDimAmount(0.32f) }
        Surface(
            modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = dialogMaxWidth).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.settings_drawer_grid),
                    Modifier.fillMaxWidth().semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                DrawerGridOrientation(landscape) { landscape = it }
                Spacer(Modifier.height(16.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < 240.dp || LocalDensity.current.fontScale >= 1.3f) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            DrawerGridDiagram(currentRows, currentColumns, Modifier.fillMaxWidth().height(180.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(stringResource(R.string.settings_workspace_grid_rows))
                                GridStep(R.string.settings_drawer_grid_more_rows, true, currentRows < 12) {
                                    if (landscape) landscapeRows++ else portraitRows++
                                }
                                GridValue(currentRows)
                                GridStep(R.string.settings_drawer_grid_less_rows, false, currentRows > 1) {
                                    if (landscape) landscapeRows-- else portraitRows--
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(stringResource(R.string.settings_workspace_grid_columns))
                                GridStep(R.string.settings_drawer_grid_more_columns, true, currentColumns < 12) {
                                    if (landscape) landscapeColumns++ else portraitColumns++
                                }
                                GridValue(currentColumns)
                                GridStep(R.string.settings_drawer_grid_less_columns, false, currentColumns > 1) {
                                    if (landscape) landscapeColumns-- else portraitColumns--
                                }
                            }
                        }
                    } else {
                        val previewWidth = (maxWidth - 48.dp - 24.dp).coerceAtLeast(0.dp)
                        val widthSide = (previewWidth - 5.dp * (currentColumns - 1)).coerceAtLeast(0.dp) / currentColumns
                        val heightSide = (360.dp - 7.dp * (currentRows - 1)).coerceAtLeast(0.dp) / currentRows
                        val previewHeight = maxOf(280.dp, minOf(widthSide, heightSide) * currentRows + 7.dp * (currentRows - 1)).coerceAtMost(360.dp)
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                DrawerGridDiagram(currentRows, currentColumns, Modifier.weight(1f).height(previewHeight).padding(horizontal = 12.dp))
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    GridStep(R.string.settings_drawer_grid_more_rows, true, currentRows < 12) {
                                        if (landscape) landscapeRows++ else portraitRows++
                                    }
                                    GridValue(currentRows)
                                    GridStep(R.string.settings_drawer_grid_less_rows, false, currentRows > 1) {
                                        if (landscape) landscapeRows-- else portraitRows--
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth().padding(end = 48.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                GridStep(R.string.settings_drawer_grid_less_columns, false, currentColumns > 1) {
                                    if (landscape) landscapeColumns-- else portraitColumns--
                                }
                                GridValue(currentColumns)
                                GridStep(R.string.settings_drawer_grid_more_columns, true, currentColumns < 12) {
                                    if (landscape) landscapeColumns++ else portraitColumns++
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { editing = false }, modifier = Modifier.vesnaFocusRing()) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    TextButton(onClick = {
                        onCommit(DrawerGrid(portraitRows, portraitColumns, landscapeRows, landscapeColumns))
                        editing = false
                    }, modifier = Modifier.vesnaFocusRing()) {
                        Text(stringResource(android.R.string.ok))
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun DrawerGridDiagram(rows: Int, columns: Int, modifier: Modifier, compact: Boolean = false) {
    val description = stringResource(R.string.settings_drawer_grid_description, rows, columns)
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.semantics { contentDescription = description }) {
        val gapX = if (columns > 1) minOf((if (compact) 1.dp else 5.dp).toPx(), size.width / (columns - 1)).coerceAtLeast(0f) else 0f
        val minGapY = if (rows > 1) minOf((if (compact) 1.dp else 7.dp).toPx(), size.height / (rows - 1)).coerceAtLeast(0f) else 0f
        val side = minOf(
            (size.width - gapX * (columns - 1)) / columns,
            (size.height - minGapY * (rows - 1)) / rows,
        ).coerceAtLeast(0f)
        val startX = (size.width - (side * columns + gapX * (columns - 1))) / 2
        val startY = if (compact) (size.height - (side * rows + minGapY * (rows - 1))) / 2 else 0f
        val rowStep = if (compact) side + minGapY else if (rows > 1) (size.height - side) / (rows - 1) else 0f
        for (row in 0 until rows) for (column in 0 until columns) {
            val y = if (compact) startY + row * rowStep else if (rows == 1) (size.height - side) / 2 else row * rowStep
            drawRoundRect(
                color,
                Offset(startX + column * (side + gapX), y),
                Size(side, side), CornerRadius(side / 4),
            )
        }
    }
}

@Composable
private fun DrawerGridOrientation(landscape: Boolean, onSelect: (Boolean) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.settings_drawer_grid_orientation)
    val selected = stringResource(if (landscape) R.string.settings_drawer_grid_landscape else R.string.settings_drawer_grid_portrait)
    val button: @Composable () -> Unit = {
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing().semantics { contentDescription = "$title: $selected" },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(selected, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                Icon(painterResource(R.drawable.ic_settings_forward), null, Modifier.size(16.dp).rotate(90f))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (choice in listOf(false, true)) {
                    val choiceLabel = stringResource(if (choice) R.string.settings_drawer_grid_landscape else R.string.settings_drawer_grid_portrait)
                    DropdownMenuItem(
                        text = { Text(choiceLabel) },
                        onClick = { onSelect(choice); expanded = false },
                        modifier = Modifier.semantics { contentDescription = choiceLabel },
                    )
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.3f) {
            Column {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                button()
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                button()
            }
        }
    }
}

@Composable
private fun GridValue(value: Int) {
    val locale = LocalConfiguration.current.locales[0]
    Text(NumberFormat.getIntegerInstance(locale).format(value), modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun GridStep(@StringRes label: Int, plus: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val description = stringResource(label)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp).vesnaFocusRing().semantics { contentDescription = description }) {
        val circleColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        val lineColor = MaterialTheme.colorScheme.onPrimary
        Canvas(Modifier.size(22.dp)) {
            drawCircle(circleColor)
            val strokeWidth = 2.dp.toPx()
            drawLine(lineColor, Offset(size.width * .3f, center.y), Offset(size.width * .7f, center.y), strokeWidth)
            if (plus) {
                drawLine(lineColor, Offset(center.x, size.height * .3f), Offset(center.x, size.height * .7f), strokeWidth)
            }
        }
    }
}
