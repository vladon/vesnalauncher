package dev.vladon.vesna.launcher.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import kotlin.math.roundToInt

@Composable
internal fun DockCountSetting(
    count: Int,
    minimum: Int,
    maximum: Int,
    @StringRes titleRes: Int,
    @StringRes valueRes: Int,
    showIcons: Boolean,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableIntStateOf(count) }
    val title = stringResource(titleRes)
    val value = stringResource(valueRes, count)
    val range = minimum.toFloat()..maximum.toFloat()
    val steps = maximum - minimum - 1
    fun open() { draft = count; editing = true }
    Column(modifier.fillMaxWidth()) {
        if (highlighted) {
            Text(stringResource(R.string.settings_search_match), Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.labelMedium)
        }
        ListItem(
            headlineContent = { Text(title, style = homePreferenceStyle()) },
            supportingContent = if (showIcons) {{ Text(count.toString()) }} else null,
            trailingContent = {
                if (showIcons) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(count) { Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))) }
                    }
                } else Text(count.toString(), style = homePreferenceStyle())
            },
            modifier = Modifier.heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp)
                .clickable(role = Role.Button) { open() }
                .clearAndSetSemantics {
                    contentDescription = title
                    role = Role.Button
                    stateDescription = value
                    progressBarRangeInfo = ProgressBarRangeInfo(count.toFloat(), range, steps)
                    onClick { open(); true }
                    setProgress { target ->
                        if (target.isNaN()) false else {
                            val next = target.coerceIn(range.start, range.endInclusive).roundToInt()
                            if (next == count) false else { onChange(next); true }
                        }
                    }
                },
        )
    }
    if (editing) {
        Dialog(onDismissRequest = { editing = false }) {
            val window = (LocalView.current.parent as DialogWindowProvider).window
            SideEffect { window.setDimAmount(0.32f) }
            Surface(shape = RoundedCornerShape(28.dp), color = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer, 0.5f)) {
                Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    if (showIcons) {
                        Spacer(Modifier.height(24.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(draft) { Box(Modifier.weight(1f).height(40.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        val decrease = stringResource(R.string.settings_dock_count_decrease, title)
                        val increase = stringResource(R.string.settings_dock_count_increase, title)
                        IconButton(onClick = { draft-- }, enabled = draft > minimum, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = decrease }) {
                            val circleColor = if (draft > minimum) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            val markColor = if (draft > minimum) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            Canvas(Modifier.size(20.dp)) {
                                drawCircle(circleColor)
                                drawLine(markColor, Offset(size.width * 0.25f, center.y), Offset(size.width * 0.75f, center.y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                            }
                        }
                        Text(draft.toString(), style = MaterialTheme.typography.bodyLarge)
                        IconButton(onClick = { draft++ }, enabled = draft < maximum, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = increase }) {
                            val circleColor = if (draft < maximum) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            val markColor = if (draft < maximum) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            Canvas(Modifier.size(20.dp)) {
                                drawCircle(circleColor)
                                drawLine(markColor, Offset(size.width * 0.25f, center.y), Offset(size.width * 0.75f, center.y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                drawLine(markColor, Offset(center.x, size.height * 0.25f), Offset(center.x, size.height * 0.75f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { editing = false }, modifier = Modifier.vesnaFocusRing()) { Text(stringResource(R.string.settings_workspace_grid_cancel)) }
                        TextButton(onClick = { onChange(draft); editing = false }, modifier = Modifier.vesnaFocusRing()) { Text(stringResource(R.string.drawer_groups_ok)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DockPaddingSetting(padding: DockPadding, onApply: (DockPadding) -> Unit) {
    val choices = remember { listOf(WorkspacePadding.NONE, WorkspacePadding.SMALL, WorkspacePadding.MEDIUM, WorkspacePadding.LARGE) }
    fun closestChoice(value: WorkspacePadding): Int = choices.indices.minBy { kotlin.math.abs(choices[it].dp - value.dp) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var auto by rememberSaveable { mutableStateOf(padding.horizontalAuto) }
    var horizontal by rememberSaveable { mutableIntStateOf(closestChoice(padding.horizontal)) }
    var vertical by rememberSaveable { mutableIntStateOf(closestChoice(padding.vertical)) }
    val title = stringResource(R.string.settings_dock_padding)
    val autoLabel = stringResource(R.string.settings_dock_padding_auto)
    val horizontalLabel = stringResource(R.string.settings_padding_horizontal)
    val verticalLabel = stringResource(R.string.settings_padding_vertical)
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_home_padding), style = homePreferenceStyle()) },
        supportingContent = { Text(stringResource(R.string.settings_padding_summary, if (padding.horizontalAuto) autoLabel else stringResource(padding.horizontal.title), stringResource(padding.vertical.title))) },
        modifier = Modifier.heightIn(min = 72.dp).vesnaFocusRing(radius = 12.dp)
            .clickable(role = Role.Button) {
                auto = padding.horizontalAuto
                horizontal = closestChoice(padding.horizontal)
                vertical = closestChoice(padding.vertical)
                editing = true
            }.semantics(mergeDescendants = true) { contentDescription = title },
    )
    if (editing) {
        Dialog(onDismissRequest = { editing = false }) {
            val window = (LocalView.current.parent as DialogWindowProvider).window
            SideEffect { window.setDimAmount(0.32f) }
            Surface(shape = RoundedCornerShape(28.dp), color = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer, 0.5f)) {
                Column(Modifier.widthIn(max = 300.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.settings_home_padding), Modifier.padding(horizontal = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        val previewWidth = (maxWidth - 48.dp).coerceAtLeast(0.dp)
                        val previewHeight = (previewWidth * 0.4f).coerceAtLeast(64.dp)
                        Row(Modifier.align(Alignment.TopCenter), verticalAlignment = Alignment.Top) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                HomePaddingPreview(if (auto) 0 else choices[horizontal].dp, choices[vertical].dp, Modifier.width(previewWidth).height(previewHeight))
                                HomePaddingSlider(choices[horizontal], horizontalLabel, { horizontal = choices.indexOf(it) }, Modifier.width(previewWidth).height(48.dp), enabled = !auto, choices = choices, evenlySpaced = true)
                            }
                            Box(Modifier.width(48.dp).height(previewHeight), contentAlignment = Alignment.Center) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    HomePaddingSlider(choices[vertical], verticalLabel, { vertical = choices.indexOf(it) }, Modifier.requiredWidth(previewHeight).height(48.dp).rotate(-90f), choices = choices, evenlySpaced = true)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    ListItem(
                        headlineContent = { Text(autoLabel, style = homePreferenceStyle()) },
                        trailingContent = { Switch(checked = auto, onCheckedChange = null) },
                        modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(radius = 12.dp)
                            .toggleable(value = auto, role = Role.Switch) { auto = it }
                            .semantics(mergeDescendants = true) { contentDescription = autoLabel },
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { editing = false }, modifier = Modifier.vesnaFocusRing()) { Text(stringResource(R.string.settings_workspace_grid_cancel)) }
                        TextButton(onClick = { onApply(DockPadding(auto, choices[horizontal], choices[vertical])); editing = false }, modifier = Modifier.vesnaFocusRing()) { Text(stringResource(R.string.drawer_groups_ok)) }
                    }
                }
            }
        }
    }
}
