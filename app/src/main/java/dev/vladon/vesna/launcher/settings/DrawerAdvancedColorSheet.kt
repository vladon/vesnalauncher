package dev.vladon.vesna.launcher.settings

import android.graphics.Color as AndroidColor
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.flow.first
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import dev.vladon.vesna.launcher.ui.vesnaSliderSemantics
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DrawerAdvancedColorSheet(initialColor: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val hsv = remember {
        FloatArray(3).also { AndroidColor.colorToHSV(initialColor or 0xFF000000.toInt(), it) }
    }
    var hue by rememberSaveable { mutableFloatStateOf(hsv[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(hsv[1]) }
    var brightness by rememberSaveable { mutableFloatStateOf(hsv[2]) }
    var color by rememberSaveable { mutableIntStateOf(initialColor or 0xFF000000.toInt()) }
    var showHexDialog by rememberSaveable { mutableStateOf(false) }
    var hexDraft by rememberSaveable { mutableStateOf("") }
    var hexInput by remember { mutableStateOf<EditText?>(null) }
    var restoreHexFocus by remember { mutableStateOf(false) }
    val hexFocus = remember { FocusRequester() }
    var hexFocused by remember { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    val hexLabel = stringResource(R.string.drawer_color_hex)
    val setLabel = stringResource(R.string.drawer_color_set)
    val saveLabel = stringResource(R.string.rename_save)
    val cancelLabel = stringResource(android.R.string.cancel)
    val colors = MaterialTheme.colorScheme
    val preview = Color(color)
    val previewInk = if (preview.luminance() > 0.179f) Color.Black else Color.White

    fun syncFromSliders() {
        hsv[0] = if (hue == 360f) 0f else hue
        hsv[1] = saturation
        hsv[2] = brightness
        color = AndroidColor.HSVToColor(255, hsv)
    }

    fun closeHexDialog() {
        hexInput?.let { ViewCompat.getWindowInsetsController(it)?.hide(WindowInsetsCompat.Type.ime()) }
        hexInput = null
        showHexDialog = false
        restoreHexFocus = true
    }

    fun openHexDialog() {
        hexDraft = advancedColorHex(color)
        showHexDialog = true
    }

    fun applyHexDialog() {
        if (!showHexDialog) return
        if (hexDraft.isNotEmpty()) {
            val parsed = hexDraft.takeLast(6).toInt(16) or 0xFF000000.toInt()
            if (parsed != color) {
                color = parsed
                AndroidColor.colorToHSV(parsed, hsv)
                if (hsv[2] > 0f) {
                    if (hsv[1] > 0f) hue = hsv[0]
                    saturation = hsv[1]
                }
                brightness = hsv[2]
            }
        }
        closeHexDialog()
    }

    fun confirm() {
        if (!finished) {
            finished = true
            onConfirm(color)
        }
    }

    fun dismiss() {
        if (!finished) {
            finished = true
            onDismiss()
        }
    }

    val rainbow = remember {
        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
    }
    fun hsvColor(h: Float, s: Float, v: Float): Color =
        Color(AndroidColor.HSVToColor(floatArrayOf(if (h == 360f) 0f else h, s, v)))
    val hueThumb = remember(hue) { hsvColor(hue, 1f, 1f) }
    val saturationGradient = remember(hue, brightness) { listOf(hsvColor(hue, 0f, brightness), hsvColor(hue, 1f, brightness)) }
    val brightnessGradient = remember(hue, saturation) { listOf(Color.Black, hsvColor(hue, saturation, 1f)) }

    val customColorLabel = stringResource(R.string.settings_style_custom_color)
    val hueLabel = stringResource(R.string.settings_style_hue)
    val hueValue = stringResource(R.string.settings_style_hue_value, hue.roundToInt())
    val saturationLabel = stringResource(R.string.settings_style_saturation)
    val saturationValue = stringResource(R.string.settings_icon_size_value, (saturation * 100f).roundToInt())
    val brightnessLabel = stringResource(R.string.settings_style_brightness)
    val brightnessValue = stringResource(R.string.settings_icon_size_value, (brightness * 100f).roundToInt())
    ModalBottomSheet(
        onDismissRequest = ::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerHigh,
        dragHandle = null,
    ) {
        val sheetWindowInfo = LocalWindowInfo.current
        LaunchedEffect(restoreHexFocus, showHexDialog) {
            if (restoreHexFocus && !showHexDialog) {
                snapshotFlow { sheetWindowInfo.isWindowFocused }.first { it }
                withFrameNanos { }
                hexFocus.requestFocus()
                restoreHexFocus = false
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = ::confirm,
                    enabled = !finished,
                    modifier = Modifier.vesnaFocusRing().semantics { contentDescription = saveLabel },
                ) {
                    val ink = if (!finished) colors.primary else colors.onSurface.copy(alpha = 0.38f)
                    Canvas(Modifier.size(24.dp)) {
                        val stroke = 2.dp.toPx()
                        drawLine(ink, Offset(size.width * .16f, size.height * .52f), Offset(size.width * .42f, size.height * .78f), stroke, StrokeCap.Round)
                        drawLine(ink, Offset(size.width * .42f, size.height * .78f), Offset(size.width * .84f, size.height * .24f), stroke, StrokeCap.Round)
                    }
                }
                IconButton(
                    onClick = ::dismiss,
                    enabled = !finished,
                    modifier = Modifier.vesnaFocusRing().semantics { contentDescription = cancelLabel },
                ) {
                    Canvas(Modifier.size(24.dp)) {
                        val stroke = 2.dp.toPx()
                        drawLine(colors.primary, Offset(size.width * .22f, size.height * .22f), Offset(size.width * .78f, size.height * .78f), stroke, StrokeCap.Round)
                        drawLine(colors.primary, Offset(size.width * .78f, size.height * .22f), Offset(size.width * .22f, size.height * .78f), stroke, StrokeCap.Round)
                    }
                }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().heightIn(min = 136.dp).background(preview)) {
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            customColorLabel,
                            Modifier.weight(1f).padding(end = 8.dp),
                            color = previewInk,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Column(
                            Modifier.widthIn(min = 96.dp, max = 200.dp).width(IntrinsicSize.Max).heightIn(min = 48.dp)
                                .focusRequester(hexFocus).onFocusChanged { hexFocused = it.isFocused }.vesnaFocusRing()
                                .clearAndSetSemantics {
                                    contentDescription = hexLabel
                                    stateDescription = "#${advancedColorHex(color)}"
                                    role = Role.Button
                                    focused = hexFocused
                                    requestFocus { hexFocus.requestFocus() }
                                    onClick { openHexDialog(); true }
                                }
                                .clickable(role = Role.Button, onClick = ::openHexDialog),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                "#${advancedColorHex(color)}",
                                Modifier.fillMaxWidth(),
                                color = previewInk,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.End,
                            )
                            HorizontalDivider(color = previewInk)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp)) {
                    AdvancedColorSlider(
                        label = hueLabel,
                        value = hue,
                        valueText = hueValue,
                        maximum = 360f,
                        gradient = rainbow,
                        thumb = hueThumb,
                        onValueChange = { hue = it; syncFromSliders() },
                    )
                    Spacer(Modifier.height(24.dp))
                    AdvancedColorSlider(
                        label = saturationLabel,
                        value = saturation * 100f,
                        valueText = saturationValue,
                        maximum = 100f,
                        gradient = saturationGradient,
                        thumb = preview,
                        onValueChange = { saturation = it / 100f; syncFromSliders() },
                    )
                    Spacer(Modifier.height(24.dp))
                    AdvancedColorSlider(
                        label = brightnessLabel,
                        value = brightness * 100f,
                        valueText = brightnessValue,
                        maximum = 100f,
                        gradient = brightnessGradient,
                        thumb = preview,
                        onValueChange = { brightness = it / 100f; syncFromSliders() },
                    )
                }
            }
        }
    }

    if (showHexDialog) {
        val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
        Dialog(onDismissRequest = ::closeHexDialog) {
            val windowInfo = LocalWindowInfo.current
            val dialogWindow = (LocalView.current.parent as DialogWindowProvider).window
            val onDraftChange = rememberUpdatedState<(String) -> Unit> { hexDraft = it }
            val onSubmit = rememberUpdatedState<() -> Unit> { applyHexDialog() }
            val textColor = colors.onSurface.toArgb()
            val textSize = with(LocalDensity.current) { MaterialTheme.typography.titleLarge.fontSize.toPx() }
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(4.dp), color = colors.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 8.dp)) {
                    Text(hexLabel, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("#", color = colors.onSurface, style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.width(4.dp))
                            Column(Modifier.widthIn(min = 96.dp, max = 136.dp)) {
                                AndroidView(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 47.dp).vesnaFocusRing(),
                                    factory = { context ->
                                        EditText(context).apply {
                                            background = null
                                            setPadding(0, 0, 0, 0)
                                            gravity = Gravity.CENTER
                                            setSingleLine(true)
                                            setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                                            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_FORCE_ASCII
                                            layoutDirection = View.LAYOUT_DIRECTION_LTR
                                            textDirection = View.TEXT_DIRECTION_LTR
                                            contentDescription = hexLabel
                                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                                            filters = arrayOf(InputFilter { source, start, end, _, _, _ ->
                                                val inserted = source.subSequence(start, end)
                                                val filtered = inserted.filter { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' }
                                                if (filtered.length == inserted.length) null else filtered
                                            })
                                            setText(hexDraft)
                                            setSelection(text.length)
                                            doAfterTextChanged { onDraftChange.value(it?.toString().orEmpty()) }
                                            setOnEditorActionListener { _, actionId, _ ->
                                                if (actionId == EditorInfo.IME_ACTION_DONE) {
                                                    onSubmit.value()
                                                    true
                                                } else false
                                            }
                                            hexInput = this
                                        }
                                    },
                                    update = { view ->
                                        view.contentDescription = hexLabel
                                        view.setTextColor(textColor)
                                        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
                                        if (view.text.toString() != hexDraft) {
                                            val selectionStart = view.selectionStart.coerceIn(0, hexDraft.length)
                                            val selectionEnd = view.selectionEnd.coerceIn(0, hexDraft.length)
                                            view.setText(hexDraft)
                                            view.setSelection(selectionStart, selectionEnd)
                                        }
                                    },
                                )
                                HorizontalDivider(thickness = 2.dp, color = colors.primary)
                            }
                        }
                    }
                    LaunchedEffect(hexInput) {
                        val input = hexInput ?: return@LaunchedEffect
                        snapshotFlow { windowInfo.isWindowFocused }.first { it }
                        input.requestFocus()
                        WindowCompat.getInsetsController(dialogWindow, input).show(WindowInsetsCompat.Type.ime())
                    }
                    Spacer(Modifier.height(32.dp))
                    val cancelFocus = remember { FocusRequester() }
                    var cancelFocused by remember { mutableStateOf(false) }
                    val setFocus = remember { FocusRequester() }
                    var setFocused by remember { mutableStateOf(false) }
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = ::closeHexDialog,
                            modifier = Modifier.vesnaFocusRing().focusRequester(cancelFocus)
                                .onFocusChanged { cancelFocused = it.isFocused }
                                .clearAndSetSemantics {
                                    contentDescription = cancelLabel
                                    role = Role.Button
                                    focused = cancelFocused
                                    requestFocus { cancelFocus.requestFocus() }
                                    onClick { closeHexDialog(); true }
                                },
                        ) { Text(cancelLabel.uppercase(locale)) }
                        TextButton(
                            onClick = ::applyHexDialog,
                            modifier = Modifier.vesnaFocusRing().focusRequester(setFocus)
                                .onFocusChanged { setFocused = it.isFocused }
                                .clearAndSetSemantics {
                                    contentDescription = setLabel
                                    role = Role.Button
                                    focused = setFocused
                                    requestFocus { setFocus.requestFocus() }
                                    onClick { applyHexDialog(); true }
                                },
                        ) { Text(setLabel.uppercase(locale)) }
                    }
                }
            }
        }
    }
}

private fun advancedColorHex(color: Int): String = String.format(Locale.ROOT, "%06x", color and 0xFFFFFF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdvancedColorSlider(
    label: String,
    value: Float,
    valueText: String,
    maximum: Float,
    gradient: List<Color>,
    thumb: Color,
    onValueChange: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val thumbOutline = if (thumb.luminance() > 0.179f) Color.Black else Color.White
    Column(Modifier.fillMaxWidth()) {
        Text(label, Modifier.clearAndSetSemantics {}, color = colors.onSurface, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = value.coerceIn(0f, maximum),
                onValueChange = onValueChange,
                valueRange = 0f..maximum,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).vesnaFocusRing()
                    .onPreviewKeyEvent { event ->
                        val step = if (event.type != KeyEventType.KeyDown) 0 else when (event.key) {
                            Key.DirectionUp -> 1
                            Key.DirectionDown -> -1
                            Key.DirectionRight -> if (rtl) -1 else 1
                            Key.DirectionLeft -> if (rtl) 1 else -1
                            else -> 0
                        }
                        if (step == 0) false else {
                            onValueChange((value + step).coerceIn(0f, maximum))
                            true
                        }
                    }
                    .vesnaSliderSemantics(enabled = true) {
                        contentDescription = label
                        stateDescription = valueText
                        progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, maximum), 0f..maximum, 0)
                        setProgress { target ->
                            if (!target.isFinite()) false else {
                                val next = target.coerceIn(0f, maximum)
                                if (next == value) false else {
                                    onValueChange(next)
                                    true
                                }
                            }
                        }
                    },
                thumb = {
                    Box(Modifier.size(20.dp).background(thumb, CircleShape).border(1.dp, thumbOutline, CircleShape))
                },
                track = {
                    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                        drawRect(
                            Brush.horizontalGradient(
                                colors = gradient,
                                startX = if (rtl) size.width else 0f,
                                endX = if (rtl) 0f else size.width,
                            ),
                        )
                    }
                },
            )
            Text(
                valueText,
                Modifier.widthIn(min = 48.dp).padding(start = 8.dp).clearAndSetSemantics {},
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End,
            )
        }
    }
}
