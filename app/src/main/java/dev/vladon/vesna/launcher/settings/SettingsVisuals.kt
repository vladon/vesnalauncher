package dev.vladon.vesna.launcher.settings

import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.AppIconView
import dev.vladon.vesna.launcher.ui.DOCK_SIDE_INSET_DP
import dev.vladon.vesna.launcher.ui.DockBackgroundDrawable
import dev.vladon.vesna.launcher.ui.DockView
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import dev.vladon.vesna.launcher.ui.vesnaSliderSemantics
import dev.vladon.vesna.launcher.workspace.DockLayout
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class SettingsGlyph { HOME, DRAWER, FOLDERS, SEARCH, STYLE, PALETTE, FEED, BADGES, BACKUP, GESTURES, DEFAULT, INFO, SETTINGS }

@Composable
internal fun SettingsGraphic(glyph: SettingsGlyph, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(color, Offset(x1, y1), Offset(x2, y2), stroke.width, StrokeCap.Round)
            fun frame(x: Float, y: Float, w: Float, h: Float) =
                drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(2f), style = stroke)
            when (glyph) {
                SettingsGlyph.HOME -> {
                    frame(7f, 2.5f, 10f, 19f)
                    line(2f, 6f, 2f, 18f); line(2f, 6f, 4f, 6f); line(2f, 18f, 4f, 18f)
                    line(22f, 6f, 22f, 18f); line(20f, 6f, 22f, 6f); line(20f, 18f, 22f, 18f)
                }
                SettingsGlyph.DRAWER -> {
                    drawCircle(color, 9.5f, Offset(12f, 12f), style = stroke)
                    for (y in 0..1) for (x in 0..2) drawCircle(color, 1.5f, Offset(8f + x * 4f, 10f + y * 4f))
                }
                SettingsGlyph.FOLDERS -> {
                    drawCircle(color, 9.5f, Offset(12f, 12f), style = stroke)
                    frame(7.5f, 11f, 9f, 10.5f)
                    line(8f, 8f, 16f, 8f); line(10f, 5f, 14f, 5f)
                }
                SettingsGlyph.SEARCH -> {
                    frame(2f, 5f, 13f, 15f)
                    for (y in 0..1) for (x in 0..1) drawCircle(color, 1.15f, Offset(5.5f + x * 4f, 12f + y * 4f))
                    drawCircle(color, 4f, Offset(16.5f, 7f), style = stroke)
                    line(19.5f, 10f, 23f, 13.5f)
                }
                SettingsGlyph.STYLE -> {
                    drawLine(color, Offset(11f, 13f), Offset(21f, 3f), 4f, StrokeCap.Round)
                    frame(3f, 15f, 6f, 6f)
                }
                SettingsGlyph.PALETTE -> {
                    val palette = Path().apply {
                        moveTo(12f, 2.5f)
                        cubicTo(17.5f, 2.5f, 21.5f, 6.5f, 21.5f, 11.5f)
                        cubicTo(21.5f, 13.5f, 19.5f, 14.5f, 17.5f, 14.5f)
                        cubicTo(16.5f, 14.5f, 15.8f, 14.5f, 15f, 14.5f)
                        cubicTo(12.5f, 14.5f, 16.5f, 21.5f, 12f, 21.5f)
                        cubicTo(6.5f, 21.5f, 2.5f, 17.5f, 2.5f, 12f)
                        cubicTo(2.5f, 6.5f, 6.5f, 2.5f, 12f, 2.5f)
                        close()
                    }
                    drawPath(palette, color, style = stroke)
                    drawCircle(color, 1.15f, Offset(7f, 10f))
                    drawCircle(color, 1.15f, Offset(10f, 6.8f))
                    drawCircle(color, 1.15f, Offset(14f, 6.8f))
                    drawCircle(color, 1.15f, Offset(17.5f, 10f))
                }
                SettingsGlyph.FEED -> {
                    drawRoundRect(color, Offset(1.5f, 2.5f), Size(9.5f, 19f), CornerRadius(2f))
                    frame(14f, 2.5f, 8.5f, 19f)
                }
                SettingsGlyph.BADGES -> {
                    drawArc(color, 75f, 300f, false, Offset(2.5f, 2.5f), Size(19f, 19f), style = stroke)
                    drawCircle(color, 3.5f, Offset(17.5f, 17.5f))
                }
                SettingsGlyph.BACKUP -> {
                    frame(3f, 7f, 18f, 13f)
                    line(9f, 7f, 9f, 4f); line(9f, 4f, 15f, 4f); line(15f, 4f, 15f, 7f)
                    line(3f, 13f, 10f, 13f); line(14f, 13f, 21f, 13f)
                    frame(10f, 11.5f, 4f, 3.5f)
                }
                SettingsGlyph.GESTURES -> {
                    drawCircle(color, 3.5f, Offset(14f, 6f), style = stroke)
                    line(11f, 7.5f, 4f, 14.5f)
                    drawCircle(color, 3.5f, Offset(10f, 18f), style = stroke)
                    line(13f, 16.5f, 20f, 9.5f)
                }
                SettingsGlyph.DEFAULT -> {
                    line(3f, 10.5f, 12f, 3f); line(12f, 3f, 21f, 10.5f)
                    line(5f, 9f, 5f, 20f); line(5f, 20f, 19f, 20f); line(19f, 20f, 19f, 9f)
                    line(10f, 20f, 10f, 14f); line(10f, 14f, 14f, 14f); line(14f, 14f, 14f, 20f)
                    line(17.5f, 4.5f, 17.5f, 7.5f)
                }
                SettingsGlyph.INFO -> {
                    drawCircle(color, 9.5f, Offset(12f, 12f), style = stroke)
                    drawCircle(color, 1.15f, Offset(12f, 7f)); line(12f, 11f, 12f, 17f)
                }
                SettingsGlyph.SETTINGS -> {
                    drawCircle(color, 6.5f, Offset(12f, 12f), style = Stroke(width = 3.5f))
                    for (angle in 0..7) {
                        rotate(angle * 45f, Offset(12f, 12f)) {
                            drawRect(color, Offset(10.5f, 2f), Size(3f, 4f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsTabs(styleSelected: Boolean, rootDirectory: Boolean, chrome: SettingsSystemChrome? = null, onSelect: (SettingsPage) -> Unit) {
    val colors = MaterialTheme.colorScheme
    NavigationBar(containerColor = chrome?.bar ?: colors.surfaceContainer, tonalElevation = 0.dp) {
        NavigationBarItem(
            selected = !styleSelected,
            onClick = { if (styleSelected) onSelect(SettingsPage.ROOT) },
            icon = { SettingsGraphic(SettingsGlyph.SETTINGS, androidx.compose.material3.LocalContentColor.current) },
            label = {
                Text(
                    stringResource(R.string.settings_tab_settings),
                    fontFamily = if (rootDirectory) FontFamily.SansSerif else null,
                    fontWeight = if (rootDirectory) FontWeight.Bold else null,
                )
            },
            modifier = Modifier.vesnaFocusRing(),
            colors = NavigationBarItemDefaults.colors(
                indicatorColor = chrome?.indicator ?: colors.secondaryContainer,
                selectedIconColor = chrome?.indicatorInk ?: colors.onSecondaryContainer,
                unselectedIconColor = colors.onSurfaceVariant,
            ),
        )
        NavigationBarItem(
            selected = styleSelected,
            onClick = { if (!styleSelected) onSelect(SettingsPage.STYLE) },
            icon = { SettingsGraphic(SettingsGlyph.STYLE, androidx.compose.material3.LocalContentColor.current) },
            label = {
                Text(
                    stringResource(R.string.settings_tab_style),
                    fontFamily = if (rootDirectory) FontFamily.SansSerif else null,
                )
            },
            modifier = Modifier.vesnaFocusRing(),
            colors = NavigationBarItemDefaults.colors(
                indicatorColor = chrome?.indicator ?: colors.secondaryContainer,
                selectedIconColor = chrome?.indicatorInk ?: colors.onSecondaryContainer,
                unselectedIconColor = colors.onSurfaceVariant,
            ),
        )
    }
}

@Composable
internal fun HomeSettingsSection(label: Int, divider: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        if (divider) {
            Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(128.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
            }
        }
        Text(
            stringResource(label),
            Modifier.padding(horizontal = 8.dp, vertical = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
internal fun SettingsGridGraphic(grid: GridCanvas) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.padding(horizontal = 8.dp, vertical = 12.dp).size(width = 48.dp, height = 60.dp)) {
        val strideX = size.width / grid.columns
        val strideY = size.height / grid.rows
        val side = minOf(strideX, strideY) * .86f
        for (row in 0 until grid.rows) for (column in 0 until grid.columns) {
            drawRoundRect(
                color,
                topLeft = Offset(column * strideX + (strideX - side) / 2, row * strideY + (strideY - side) / 2),
                size = Size(side, side),
                cornerRadius = CornerRadius(side / 4),
            )
        }
    }
}

@Composable
internal fun HomeLabelSetting(checked: Boolean, onCheckedChange: (Boolean) -> Unit, expanded: Boolean, transparentBackground: Boolean = false, onExpand: () -> Unit) {
    val label = stringResource(R.string.settings_section_label)
    val optionsLabel = stringResource(R.string.settings_label_options)
    val state = stringResource(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
    ListItem(
        modifier = Modifier.heightIn(min = 72.dp),
        headlineContent = { Text(label, style = homePreferenceStyle()) },
        colors = if (transparentBackground) ListItemDefaults.colors(containerColor = Color.Transparent) else ListItemDefaults.colors(),
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onExpand, modifier = Modifier.vesnaFocusRing().semantics { contentDescription = optionsLabel; stateDescription = state }) {
                    Icon(
                        painterResource(R.drawable.ic_settings_forward),
                        contentDescription = null,
                        modifier = Modifier.rotate(if (expanded) -90f else 90f),
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier.vesnaFocusRing().semantics { contentDescription = label },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.primaryContainer,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        },
    )
}

@Composable
internal fun HomeDockSetting(onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.heightIn(min = 68.dp).vesnaFocusRing()
            .clickable(role = Role.Button, onClick = onClick),
        headlineContent = { Text(stringResource(R.string.settings_section_dock), style = homePreferenceStyle()) },
        supportingContent = { Text(stringResource(R.string.settings_section_dock_detail)) },
        trailingContent = { Icon(painterResource(R.drawable.ic_settings_forward), contentDescription = null) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeIconSizeSetting(percent: Int, maxPercent: Int = IconScale.MAX, onValueChange: (Int) -> Unit) {
    val label = stringResource(R.string.settings_home_icon_size)
    val value = stringResource(R.string.settings_icon_size_value, percent)
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val accessibleMax = maxOf(IconScale.MAX, maxPercent, percent)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f).semantics { heading() }, color = colors.onSurface, style = homePreferenceStyle())
            Text(value, color = colors.onSurface, style = homePreferenceStyle())
        }
        @Composable
        fun SizeSlider(modifier: Modifier) {
            Slider(
                value = percent.coerceIn(IconScale.MIN, IconScale.MAX).toFloat(),
                onValueChange = { onValueChange(it.roundToInt()) },
                valueRange = IconScale.MIN.toFloat()..IconScale.MAX.toFloat(),
                steps = IconScale.MAX - IconScale.MIN - 1,
                thumb = { Box(Modifier.size(20.dp).background(colors.primary, CircleShape)) },
                track = { state ->
                    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                        val amount = (state.value - IconScale.MIN) / (IconScale.MAX - IconScale.MIN)
                        val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                        val end = size.width - start
                        val y = size.height / 2
                        drawLine(colors.outlineVariant, Offset(start, y), Offset(end, y), size.height, StrokeCap.Round)
                        if (amount > 0f) {
                            drawLine(colors.primary, Offset(start, y), Offset(start + (end - start) * amount, y), size.height, StrokeCap.Round)
                        }
                    }
                },
                modifier = modifier.heightIn(min = 48.dp).vesnaFocusRing().onPreviewKeyEvent { event ->
                    val step = if (event.type != KeyEventType.KeyDown) 0 else when (event.key) {
                        Key.DirectionUp -> 1
                        Key.DirectionDown -> -1
                        Key.DirectionRight -> if (rtl) -1 else 1
                        Key.DirectionLeft -> if (rtl) 1 else -1
                        else -> 0
                    }
                    if (step == 0) false else {
                        val next = (percent + step).coerceIn(IconScale.MIN, maxOf(maxPercent, percent))
                        if (next != percent) onValueChange(next)
                        true
                    }
                }.vesnaSliderSemantics(enabled = true) {
                    contentDescription = label
                    stateDescription = value
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        percent.toFloat(),
                        IconScale.MIN.toFloat()..accessibleMax.toFloat(),
                        accessibleMax - IconScale.MIN - 1,
                    )
                    setProgress { target ->
                        if (target.isNaN()) return@setProgress false
                        val next = target.coerceIn(IconScale.MIN.toFloat(), accessibleMax.toFloat()).roundToInt()
                        if (next == percent) false else {
                            onValueChange(next)
                            true
                        }
                    }
                },
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 144.dp) {
                Column(Modifier.fillMaxWidth()) {
                    SizeSlider(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        HomeSettingStepButton(false, (percent - 1).takeIf { it >= IconScale.MIN }, onValueChange, R.string.settings_icon_size_decrease)
                        HomeSettingStepButton(true, (percent + 1).takeIf { percent < maxPercent }, onValueChange, R.string.settings_icon_size_increase)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    HomeSettingStepButton(false, (percent - 1).takeIf { it >= IconScale.MIN }, onValueChange, R.string.settings_icon_size_decrease)
                    SizeSlider(Modifier.weight(1f))
                    HomeSettingStepButton(true, (percent + 1).takeIf { percent < maxPercent }, onValueChange, R.string.settings_icon_size_increase)
                }
            }
        }
    }
}

@Composable
private fun HomeSettingStepButton(increase: Boolean, step: Int?, onValueChange: (Int) -> Unit, @StringRes descriptionRes: Int) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(descriptionRes)
    val ink = if (step != null) colors.onPrimary else colors.onSurfaceVariant
    IconButton(
        onClick = { step?.let(onValueChange) },
        enabled = step != null,
        modifier = Modifier.vesnaFocusRing().semantics { contentDescription = description },
    ) {
        Canvas(Modifier.size(20.dp)) {
            drawCircle(if (step != null) colors.primary else colors.outlineVariant)
            val halfLength = 5.dp.toPx()
            val strokeWidth = 2.dp.toPx()
            drawLine(ink, Offset(center.x - halfLength, center.y), Offset(center.x + halfLength, center.y), strokeWidth, StrokeCap.Round)
            if (increase) {
                drawLine(ink, Offset(center.x, center.y - halfLength), Offset(center.x, center.y + halfLength), strokeWidth, StrokeCap.Round)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WidgetCornerRadiusSetting(radiusDp: Int, onValueChange: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.settings_widget_corner_radius)
    val value = stringResource(R.string.settings_widget_corner_radius_value, radiusDp)
    val max = WorkspacePreferences.MAX_WIDGET_CORNER_RADIUS_DP
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        @Composable
        fun RadiusPreview() {
            Canvas(Modifier.size(28.dp).clearAndSetSemantics {}) {
                val inset = 2.dp.toPx()
                val radius = (radiusDp.dp.toPx()).coerceAtMost((size.minDimension - 2 * inset) / 2)
                val path = Path().apply {
                    moveTo(inset, size.height - inset)
                    lineTo(inset, inset + radius)
                    quadraticTo(inset, inset, inset + radius, inset)
                    lineTo(size.width - inset, inset)
                }
                drawPath(path, colors.primary, style = Stroke(width = 2.5.dp.toPx()))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 160.dp * LocalDensity.current.fontScale) {
                Column(Modifier.fillMaxWidth()) {
                    Text(label, color = colors.onSurface, style = homePreferenceStyle())
                    Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        RadiusPreview()
                        Spacer(Modifier.width(8.dp))
                        Text(value, color = colors.onSurface, style = homePreferenceStyle())
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f, fill = false), color = colors.onSurface, style = homePreferenceStyle())
                        Spacer(Modifier.width(8.dp))
                        RadiusPreview()
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(value, color = colors.onSurface, style = homePreferenceStyle())
                }
            }
        }
        @Composable
        fun RadiusSlider(modifier: Modifier) {
            Slider(
                value = radiusDp.toFloat(),
                onValueChange = { onValueChange(it.roundToInt().coerceIn(0, max)) },
                valueRange = 0f..max.toFloat(),
                steps = max - 1,
                thumb = { Box(Modifier.size(20.dp).background(colors.primary, CircleShape)) },
                track = { state ->
                    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                        val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                        val end = size.width - start
                        val y = size.height / 2
                        drawLine(colors.outlineVariant, Offset(start, y), Offset(end, y), size.height, StrokeCap.Round)
                        val amount = state.value / max
                        if (amount > 0f) {
                            drawLine(colors.primary, Offset(start, y), Offset(start + (end - start) * amount, y), size.height, StrokeCap.Round)
                        }
                    }
                },
                modifier = modifier.heightIn(min = 48.dp).vesnaFocusRing().onPreviewKeyEvent { event ->
                    val step = if (event.type != KeyEventType.KeyDown) 0 else when (event.key) {
                        Key.DirectionUp -> 1
                        Key.DirectionDown -> -1
                        Key.DirectionRight -> if (rtl) -1 else 1
                        Key.DirectionLeft -> if (rtl) 1 else -1
                        else -> 0
                    }
                    if (step == 0) false else {
                        onValueChange((radiusDp + step).coerceIn(0, max))
                        true
                    }
                }.vesnaSliderSemantics(enabled = true) {
                    contentDescription = label
                    stateDescription = value
                    progressBarRangeInfo = ProgressBarRangeInfo(radiusDp.toFloat(), 0f..max.toFloat(), max - 1)
                    setProgress { target ->
                        if (target.isNaN()) return@setProgress false
                        val next = target.roundToInt().coerceIn(0, max)
                        if (next == radiusDp) false else {
                            onValueChange(next)
                            true
                        }
                    }
                },
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 168.dp) {
                Column(Modifier.fillMaxWidth()) {
                    RadiusSlider(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        HomeSettingStepButton(false, (radiusDp - 1).takeIf { radiusDp > 0 }, onValueChange, R.string.settings_widget_corner_radius_decrease)
                        HomeSettingStepButton(true, (radiusDp + 1).takeIf { radiusDp < max }, onValueChange, R.string.settings_widget_corner_radius_increase)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    HomeSettingStepButton(false, (radiusDp - 1).takeIf { radiusDp > 0 }, onValueChange, R.string.settings_widget_corner_radius_decrease)
                    Spacer(Modifier.width(12.dp))
                    RadiusSlider(Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    HomeSettingStepButton(true, (radiusDp + 1).takeIf { radiusDp < max }, onValueChange, R.string.settings_widget_corner_radius_increase)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomePaddingSlider(
    value: WorkspacePadding,
    label: String,
    onValueChange: (WorkspacePadding) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    choices: List<WorkspacePadding> = WorkspacePadding.entries,
    evenlySpaced: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val description = if (evenlySpaced) stringResource(value.title) else stringResource(R.string.settings_padding_accessible_value, stringResource(value.title), value.dp)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun closest(target: Float) = choices.minBy { abs(it.dp - target) }
    Slider(
        value = if (evenlySpaced) choices.indexOf(value).coerceAtLeast(0).toFloat() else value.dp.toFloat(),
        onValueChange = {
            onValueChange(if (evenlySpaced) choices[it.roundToInt().coerceIn(0, choices.lastIndex)] else closest(it))
        },
        enabled = enabled,
        valueRange = 0f..(if (evenlySpaced) choices.lastIndex else WorkspacePadding.LARGE.dp).toFloat(),
        steps = if (evenlySpaced) choices.size - 2 else 0,
        thumb = { Box(Modifier.size(20.dp).background(colors.primary.copy(alpha = if (enabled) 1f else 0.38f), CircleShape)) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val amount = state.value / (if (evenlySpaced) choices.lastIndex else WorkspacePadding.LARGE.dp).toFloat()
                val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                val end = size.width - start
                drawLine(colors.onSurface.copy(alpha = if (enabled) 0.08f else 0.03f), Offset(start, size.height / 2), Offset(end, size.height / 2), size.height, StrokeCap.Round)
                if (amount > 0f) drawLine(colors.primary.copy(alpha = if (enabled) 1f else 0.38f), Offset(start, size.height / 2),
                    Offset(start + (end - start) * amount, size.height / 2), size.height, StrokeCap.Round)
            }
        },
        modifier = modifier.vesnaFocusRing().onPreviewKeyEvent { event ->
            val step = if (!enabled || event.type != KeyEventType.KeyDown) 0 else when (event.key) {
                Key.DirectionUp -> 1
                Key.DirectionDown -> -1
                Key.DirectionRight -> if (rtl) -1 else 1
                Key.DirectionLeft -> if (rtl) 1 else -1
                else -> 0
            }
            if (step == 0) false else {
                onValueChange(choices[(choices.indexOf(value) + step).coerceIn(0, choices.lastIndex)])
                true
            }
        }.clearAndSetSemantics {
            contentDescription = label
            stateDescription = description
            progressBarRangeInfo = if (evenlySpaced) {
                ProgressBarRangeInfo(choices.indexOf(value).toFloat(), 0f..choices.lastIndex.toFloat(), choices.size - 2)
            } else {
                ProgressBarRangeInfo(value.dp.toFloat(), 0f..WorkspacePadding.LARGE.dp.toFloat())
            }
            if (!enabled) disabled()
            setProgress { target ->
                if (!enabled || target.isNaN()) return@setProgress false
                val next = if (evenlySpaced) {
                    choices[target.coerceIn(0f, choices.lastIndex.toFloat()).roundToInt()]
                } else {
                    val nearest = closest(target)
                    if (nearest == value && target != value.dp.toFloat()) {
                        choices[(choices.indexOf(value) + if (target > value.dp) 1 else -1).coerceIn(0, choices.lastIndex)]
                    } else nearest
                }
                onValueChange(next)
                true
            }
        },
    )
}

@Composable
internal fun HomePaddingPreview(horizontalDp: Int, verticalDp: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.clearAndSetSemantics {}) {
        drawRect(Color(0xFF304147))
        val slope = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, size.height * 0.55f)
            lineTo(size.width, size.height * 0.18f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(slope, Color(0xFFA78E84))
        val lower = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, size.height * 0.645f)
            lineTo(size.width, size.height * 0.435f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(lower, Color(0xFF2DB9CA))
        val x = size.width * horizontalDp / 400f
        val y = size.height * verticalDp / 700f
        val shade = Color.Black.copy(alpha = 0.55f)
        drawRect(shade, size = Size(x, size.height))
        drawRect(shade, topLeft = Offset(size.width - x, 0f), size = Size(x, size.height))
        drawRect(shade, size = Size(size.width, y))
        drawRect(shade, topLeft = Offset(0f, size.height - y), size = Size(size.width, y))
    }
}

@Composable
internal fun HomeSettingsPreview(
    apps: List<LauncherApp>,
    percent: Int,
    columns: Int,
    showLabels: Boolean,
    labelPercent: Int,
    labelFont: LabelFont,
    labelShadow: Boolean,
    labelSingleLine: Boolean,
    style: SurfaceStyle,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val ownPackage = context.packageName
    val ownLabel = stringResource(R.string.app_name)
    val ownIcon = remember(context, resources, configuration) { resources.getDrawable(R.mipmap.ic_launcher_round, context.theme) }
    val ownContent = remember(ownLabel, ownIcon) { ownLabel to ownIcon }
    val sample = remember(apps, ownPackage) {
        val available = apps.filter { it.packageName != ownPackage && it.icon?.constantState != null }
        val preferred = listOf("calculator", "deskclock", "messaging").map { kind ->
            available.firstOrNull { it.packageName.substringAfterLast('.').contains(kind) }
        }
        val fallback = available.filterNot { it in preferred }.iterator()
        preferred.map { it ?: if (fallback.hasNext()) fallback.next() else null }.filterNotNull()
    }
    val lineHeight = with(LocalDensity.current) { (14.sp * (labelPercent / 100f)).toDp() }
    val artworkSize = with(LocalDensity.current) { resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size).toDp() }
    val tileHeight = maxOf(106.dp, artworkSize * (percent / 100f) + 4.dp + lineHeight * 3)
    Box(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
        val background = Brush.linearGradient(
            0f to Color(0xFF7F9AC6), .30f to Color(0xFF496A9F), .58f to Color(0xFF182033), 1f to Color(0xFF12131C),
        )
        Row(
            Modifier.fillMaxWidth().background(background).heightIn(min = 154.dp).padding(vertical = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (index in 0 until columns) {
                if (index > sample.size || index >= 4) {
                    Spacer(Modifier.weight(1f).height(tileHeight))
                    continue
                }
                val app = sample.getOrNull(index - 1)
                AndroidView(
                    factory = {
                        AppIconView(it).apply {
                            useWallpaperStyle()
                            gravity = android.view.Gravity.CENTER
                            setPadding(paddingLeft, 0, paddingRight, 0)
                            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        }
                    },
                    modifier = Modifier.weight(1f).height(tileHeight),
                    update = {
                        it.artworkScale = percent / 100f
                        it.setWorkspaceLabelOptions(labelShadow, labelSingleLine)
                        it.setWallpaperLabelColor(style.text, style.minimumTextContrast, style.minimumTextToneDifference, homeLabelReferenceBackground(style.surface))
                        it.setLabelTypography(labelPercent, labelFont)
                        val content = app ?: ownContent
                        if (it.tag != content) {
                            val label = app?.label ?: ownLabel
                            it.bindContent(app?.icon ?: ownIcon, label, label)
                            it.tag = content
                        }
                        it.setAppNameVisible(showLabels)
                    },
                )
            }
        }
    }
}

@Composable
internal fun DockSettingsPreview(
    layout: DockLayout?,
    folderContents: Map<Long, List<FolderPin>>,
    visible: Boolean,
    capacity: Int?,
    pageCount: Int?,
    percent: Int,
    showLabels: Boolean,
    labelPercent: Int,
    labelFont: LabelFont,
    style: SurfaceStyle,
    backgroundStyle: DockBackgroundStyle,
    defaultBackgroundColor: Int,
    modifier: Modifier = Modifier,
    padding: DockPadding = DockPadding(),
    wallpaperActive: Boolean = false,
    landscapeRail: Boolean = false,
    railOnLeft: Boolean = false,
) {
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    val sideInset = with(density) { DOCK_SIDE_INSET_DP.dp.roundToPx() }
    val navigationHeight = with(density) { 16.dp.roundToPx() }
    val drawable = remember { DockBackgroundDrawable(backgroundStyle, defaultBackgroundColor) }
    val backgroundInset = if (backgroundStyle.padding) sideInset else 0
    val bottomInset = if (backgroundStyle.drawBehindNavigationBar) 0 else navigationHeight
    val dockBackground = remember(drawable, backgroundInset, bottomInset) {
        InsetDrawable(drawable, backgroundInset, 0, backgroundInset, bottomInset)
    }
    val binding = remember(layout, folderContents, labelPercent, labelFont) {
        listOf(layout, folderContents, labelPercent, labelFont)
    }
    val previewModifier = if (wallpaperActive) {
        modifier
    } else {
        val background = remember {
            Brush.linearGradient(
                0f to Color(0xFF7F9AC6), .30f to Color(0xFF496A9F),
                .58f to Color(0xFF182033), 1f to Color(0xFF12131C),
            )
        }
        modifier.background(background)
    }
    BoxWithConstraints(previewModifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (visible && layout != null && capacity != null && pageCount != null) {
            AndroidView(
                factory = { context ->
                    FrameLayout(context).apply {
                        addView(DockView(context).apply {
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            isEnabled = false
                        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            setMargins(sideInset, 0, sideInset, 0)
                        })
                    }
                },
                modifier = if (landscapeRail) {
                    val rows = maxOf(1, ((maxHeight - with(density) { navigationHeight.toDp() }) / 48.dp).toInt())
                    val columns = (capacity + rows - 1) / rows
                    val resources = LocalContext.current.resources
                    val artworkSize = resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                    val tilePadding = resources.getDimension(R.dimen.app_icon_tile_padding).toInt()
                    val labelGap = resources.getDimensionPixelSize(R.dimen.app_icon_label_gap)
                    val columnWidth = with(density) {
                        maxOf(48.dp.roundToPx(), (artworkSize * percent / 100f + 0.5f).toInt() + 3 * tilePadding + labelGap).toDp()
                    }
                    val railWidth = minOf(maxWidth, columnWidth * columns)
                    val railAlignment = if (railOnLeft == (direction == LayoutDirection.Ltr)) Alignment.CenterStart else Alignment.CenterEnd
                    Modifier.fillMaxHeight().width(railWidth).align(railAlignment)
                } else Modifier.fillMaxWidth(),
                update = { frame ->
                    if (frame.background !== dockBackground) frame.background = dockBackground
                    if (frame.paddingLeft != 0 || frame.paddingTop != 0 || frame.paddingRight != 0 || frame.paddingBottom != navigationHeight) frame.setPadding(0, 0, 0, navigationHeight)
                    drawable.update(backgroundStyle, defaultBackgroundColor)
                    val dock = frame.getChildAt(0) as DockView
                    val desiredHeight = if (landscapeRail) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
                    val desiredMargin = if (landscapeRail) 0 else sideInset
                    val params = dock.layoutParams as FrameLayout.LayoutParams
                    if (params.width != ViewGroup.LayoutParams.MATCH_PARENT || params.height != desiredHeight ||
                        params.leftMargin != desiredMargin || params.topMargin != 0 ||
                        params.rightMargin != desiredMargin || params.bottomMargin != 0) {
                        dock.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, desiredHeight).apply {
                            setMargins(desiredMargin, 0, desiredMargin, 0)
                        }
                    }
                    dock.landscapeRail = landscapeRail
                    dock.railOnLeft = railOnLeft
                    dock.layoutDirection = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    dock.labelFontScalePercent = labelPercent
                    dock.labelFont = labelFont
                    dock.iconScale = percent / 100f
                    dock.dockPadding = padding
                    dock.showAppNames = showLabels
                    dock.capacity = capacity
                    dock.pageCount = pageCount
                    if (dock.tag !== binding) {
                        dock.bind(layout.entries, folderContents, layout.slots)
                        dock.tag = binding
                    }
                    dock.applyWallpaperLabelColor(style.text, style.minimumTextContrast, style.minimumTextToneDifference, homeLabelReferenceBackground(style.surface))
                    for (index in 0 until dock.childCount) {
                        dock.getChildAt(index).apply {
                            isClickable = false
                            isLongClickable = false
                            isFocusable = false
                        }
                    }
                },
            )
        }
    }
}
