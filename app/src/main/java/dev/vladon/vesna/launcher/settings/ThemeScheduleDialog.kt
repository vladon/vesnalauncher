package dev.vladon.vesna.launcher.settings

import android.text.format.DateFormat
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.widget.doAfterTextChanged
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import java.text.DateFormatSymbols
import java.text.NumberFormat
import java.util.Locale

private fun String.decimalValue(): Int? {
    if (isEmpty()) return null
    var result = 0
    for (character in this) {
        val digit = Character.digit(character, 10)
        if (digit < 0) return null
        result = result * 10 + digit
    }
    return result
}

private fun localizedNumber(number: Int, digits: Int, locale: Locale): String =
    NumberFormat.getIntegerInstance(locale).apply {
        isGroupingUsed = false
        minimumIntegerDigits = digits
    }.format(number)

internal class ScheduleTimeDraft(hour: String, minute: String, pm: Boolean, use24Hour: Boolean) {
    var hour by mutableStateOf(hour)
    var minute by mutableStateOf(minute)
    var pm by mutableStateOf(pm)
    var use24Hour by mutableStateOf(use24Hour)

    val hourValid: Boolean
        get() = hour.decimalValue()?.let { it in (if (use24Hour) 0..23 else 1..12) } == true
    val minuteValid: Boolean
        get() = minute.decimalValue()?.let { it in 0..59 } == true

    fun minutes(): Int? {
        if (!hourValid || !minuteValid) return null
        val value = requireNotNull(hour.decimalValue())
        val hour24 = if (use24Hour) value else value % 12 + (if (pm) 12 else 0)
        return hour24 * 60 + requireNotNull(minute.decimalValue())
    }

    fun setMinutes(value: Int, locale: Locale) {
        val hour24 = value / 60
        pm = hour24 >= 12
        val displayHour = if (use24Hour) hour24 else (hour24 % 12).let { if (it == 0) 12 else it }
        hour = localizedNumber(displayHour, if (use24Hour) 2 else 1, locale)
        minute = localizedNumber(value % 60, 2, locale)
    }

    fun changeFormat(newUse24Hour: Boolean, locale: Locale) {
        if (newUse24Hour == use24Hour) return
        val oldHour = hour.decimalValue()?.takeIf { it in (if (use24Hour) 0..23 else 1..12) }
        val hour24 = oldHour?.let { if (use24Hour) it else it % 12 + (if (pm) 12 else 0) }
        use24Hour = newUse24Hour
        if (hour24 != null) {
            pm = hour24 >= 12
            val displayHour = if (newUse24Hour) hour24 else (hour24 % 12).let { if (it == 0) 12 else it }
            hour = localizedNumber(displayHour, if (newUse24Hour) 2 else 1, locale)
        }
    }

    fun step(delta: Int, locale: Locale) {
        minutes()?.let { setMinutes(Math.floorMod(it + delta, 24 * 60), locale) }
    }
}

private val scheduleTimeSaver = listSaver<ScheduleTimeDraft, Any>(
    save = { listOf(it.hour, it.minute, it.pm, it.use24Hour) },
    restore = { ScheduleTimeDraft(it[0] as String, it[1] as String, it[2] as Boolean, it[3] as Boolean) },
)

@Composable
private fun rememberScheduleTime(initial: Int, use24Hour: Boolean, locale: Locale): ScheduleTimeDraft {
    val draft = rememberSaveable(saver = scheduleTimeSaver) {
        ScheduleTimeDraft("", "", false, use24Hour).apply { setMinutes(initial, locale) }
    }
    LaunchedEffect(use24Hour, locale) { draft.changeFormat(use24Hour, locale) }
    return draft
}

@Composable
internal fun ThemeScheduleDialog(initial: ThemeSchedule, onDismiss: () -> Unit, onConfirm: (ThemeSchedule) -> Unit) {
    DailyHoursDialog(
        initialStart = initial.dayMinutes,
        initialEnd = initial.nightMinutes,
        title = R.string.settings_theme_schedule,
        startLabel = R.string.settings_theme_schedule_sunrise,
        endLabel = R.string.settings_theme_schedule_sunset,
        equalError = null,
        onDismiss = onDismiss,
        onConfirm = { day, night -> onConfirm(ThemeSchedule(day, night)) },
    )
}

@Composable
internal fun DailyHoursDialog(
    initialStart: Int,
    initialEnd: Int,
    @StringRes title: Int,
    @StringRes startLabel: Int,
    @StringRes endLabel: Int,
    @StringRes equalError: Int?,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val use24Hour = DateFormat.is24HourFormat(context)
    val start = rememberScheduleTime(initialStart, use24Hour, locale)
    val end = rememberScheduleTime(initialEnd, use24Hour, locale)
    val startMinutes = start.minutes()
    val endMinutes = end.minutes()
    val rangeError = if (startMinutes != null && startMinutes == endMinutes) equalError else null
    val resources = LocalResources.current
    val scheduleTitle = stringResource(title)
    val cancelLabel = stringResource(R.string.drawer_groups_cancel)
    val okLabel = stringResource(R.string.drawer_groups_ok)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
        title = {
            val window = (LocalView.current.parent as DialogWindowProvider).window
            SideEffect { window.setDimAmount(0.32f) }
            Text(
                scheduleTitle,
                modifier = Modifier.fillMaxWidth().semantics { heading() },
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 24.sp),
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            // Dialog windows supply their own context; keep the caller's localized resources.
            CompositionLocalProvider(LocalResources provides resources) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ScheduleTimeControl(startLabel, start, use24Hour, locale)
                    ScheduleTimeControl(endLabel, end, use24Hour, locale)
                    if (rangeError != null) ScheduleError(stringResource(rangeError))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing()) { Text(cancelLabel) }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(),
                enabled = startMinutes != null && endMinutes != null && rangeError == null,
                onClick = {
                    if (startMinutes != null && endMinutes != null && rangeError == null) onConfirm(startMinutes, endMinutes)
                },
            ) { Text(okLabel) }
        },
    )
}

@Composable
private fun ScheduleTimeControl(@StringRes title: Int, draft: ScheduleTimeDraft, use24Hour: Boolean, locale: Locale) {
    val name = stringResource(title)
    val hour = stringResource(R.string.settings_theme_schedule_field, name, stringResource(R.string.settings_theme_schedule_hour))
    val minute = stringResource(R.string.settings_theme_schedule_field, name, stringResource(R.string.settings_theme_schedule_minute))
    val hourError = stringResource(R.string.settings_theme_schedule_invalid_hour, if (draft.use24Hour) 0 else 1, if (draft.use24Hour) 23 else 12)
    val minuteError = stringResource(R.string.settings_theme_schedule_invalid_minute)
    val valid = draft.minutes() != null
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ScheduleValueColumn(
                label = hour, value = draft.hour, onValueChange = { draft.hour = it }, valid = draft.hourValid,
                errorMessage = hourError,
                stepEnabled = valid, increase = { draft.step(60, locale) }, decrease = { draft.step(-60, locale) },
            )
            Text(":", style = MaterialTheme.typography.titleLarge)
            ScheduleValueColumn(
                label = minute, value = draft.minute, onValueChange = { draft.minute = it }, valid = draft.minuteValid,
                errorMessage = minuteError,
                stepEnabled = valid, increase = { draft.step(1, locale) }, decrease = { draft.step(-1, locale) },
            )
            if (!use24Hour) {
                val periods = DateFormatSymbols.getInstance(locale).amPmStrings
                Column(
                    Modifier.widthIn(min = 48.dp).width(IntrinsicSize.Max).clip(RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)).selectableGroup(),
                ) {
                    periods.forEachIndexed { index, period ->
                        val selected = draft.pm == (index == 1)
                        val description = stringResource(R.string.settings_theme_schedule_period, name, period)
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(radius = 6.dp)
                                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clearAndSetSemantics {
                                    contentDescription = description
                                    role = Role.RadioButton
                                    toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
                                    onClick { draft.pm = index == 1; true }
                                }
                                .selectable(selected = selected, role = Role.RadioButton, onClick = { draft.pm = index == 1 }),
                            contentAlignment = Alignment.Center,
                        ) { Text(period, style = MaterialTheme.typography.bodyLarge) }
                        if (index == 0) HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        if (!draft.hourValid || !draft.minuteValid) {
            ScheduleError(
                if (!draft.hourValid) {
                    stringResource(R.string.settings_theme_schedule_field_error, hour, hourError)
                } else {
                    stringResource(R.string.settings_theme_schedule_field_error, minute, minuteError)
                },
            )
        }
    }
}

@Composable
private fun ScheduleError(message: String) {
    Text(
        message,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun ScheduleValueColumn(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    valid: Boolean,
    errorMessage: String,
    stepEnabled: Boolean,
    increase: () -> Unit,
    decrease: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val latestOnValueChange = rememberUpdatedState(onValueChange)
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val textSize = MaterialTheme.typography.titleMedium.fontSize.value
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ScheduleStep(stringResource(R.string.settings_dock_count_increase, label), plus = true, enabled = stepEnabled, onClick = increase)
        Box(
            Modifier.size(64.dp).border(1.dp, if (valid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                modifier = Modifier.size(64.dp).vesnaFocusRing(radius = 4.dp),
                factory = { context ->
                    EditText(context).apply {
                        background = null
                        setPadding(0, 0, 0, 0)
                        gravity = Gravity.CENTER
                        setSingleLine(true)
                        setRawInputType(InputType.TYPE_CLASS_NUMBER)
                        imeOptions = EditorInfo.IME_ACTION_DONE
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                        filters = arrayOf(
                            InputFilter.LengthFilter(2),
                            InputFilter { source, start, end, _, _, _ ->
                                if ((start until end).all { Character.digit(source[it], 10) >= 0 }) null else ""
                            },
                        )
                        doAfterTextChanged { latestOnValueChange.value(it?.toString().orEmpty()) }
                        setOnEditorActionListener { _, actionId, _ ->
                            if (actionId == EditorInfo.IME_ACTION_DONE) {
                                keyboard?.hide()
                                true
                            } else {
                                false
                            }
                        }
                    }
                },
                update = { field ->
                    field.contentDescription = label
                    field.setTextColor(textColor)
                    field.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize)
                    if (field.text.toString() != value) {
                        val selection = field.selectionStart
                        field.setText(value)
                        field.setSelection(if (selection < 0) value.length else selection.coerceAtMost(value.length))
                    }
                    val desiredError = if (valid) null else errorMessage
                    if (field.error?.toString() != desiredError) {
                        field.error = desiredError
                    }
                },
            )
        }
        ScheduleStep(stringResource(R.string.settings_dock_count_decrease, label), plus = false, enabled = stepEnabled, onClick = decrease)
    }
}

@Composable
private fun ScheduleStep(description: String, plus: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp).vesnaFocusRing().semantics { contentDescription = description },
    ) {
        val fill = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        val ink = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
        Canvas(Modifier.size(20.dp)) {
            drawCircle(fill)
            drawLine(ink, Offset(size.width * .25f, center.y), Offset(size.width * .75f, center.y), 2.dp.toPx(), cap = StrokeCap.Round)
            if (plus) drawLine(ink, Offset(center.x, size.height * .25f), Offset(center.x, size.height * .75f), 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
