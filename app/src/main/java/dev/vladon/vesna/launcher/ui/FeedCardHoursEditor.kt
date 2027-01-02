package dev.vladon.vesna.launcher.ui

import android.Manifest
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.DailyHoursDialog
import java.text.DateFormatSymbols
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.time.temporal.WeekFields

internal fun FeedCardHours.range(context: Context): String {
    // Format wall-clock minutes, not instants subject to a time-zone offset.
    val format = DateFormat.getTimeFormat(context).apply { timeZone = TimeZone.getTimeZone("UTC") }
    return context.getString(
        if (end < start) R.string.feed_hours_overnight else R.string.feed_hours_range,
        format.format(Date(start * 60_000L)), format.format(Date(end * 60_000L)),
    )
}

internal fun FeedCardHours.summary(context: Context): String {
    val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
    val weekdays = DateFormatSymbols.getInstance(locale).weekdays
    val selectedDays = when (days.size) {
        0 -> context.getString(R.string.feed_hours_no_days)
        7 -> context.getString(R.string.feed_hours_every_day)
        else -> days.sorted().joinToString(", ") { day ->
            weekdays[day.value % 7 + 1]
        }
    }
    return context.getString(R.string.feed_hours_summary, selectedDays, range(context))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedCardHoursEditor(hours: FeedCardHours?, onChange: (FeedCardHours?) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(8.dp)
                .toggleable(value = hours != null, role = Role.Switch) { enabled ->
                    onChange(if (enabled) FeedCardHours.startingNow(currentCardTime()) else null)
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.feed_hours_title), Modifier.weight(1f).padding(end = 12.dp),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            )
            Switch(checked = hours != null, onCheckedChange = null)
        }
        if (hours != null) {
            val context = LocalContext.current
            val range = hours.range(context)
            val edit = stringResource(R.string.feed_hours_edit, hours.summary(context))
            OutlinedButton(
                onClick = { picking = true },
                modifier = Modifier.fillMaxWidth().vesnaFocusRing().semantics { contentDescription = edit },
            ) { Text(range) }
            Text(
                stringResource(R.string.feed_hours_days), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
            )
            val locale = LocalConfiguration.current.locales[0]
            val firstDay = WeekFields.of(locale).firstDayOfWeek
            val orderedDays = List(7) { offset -> DayOfWeek.of((firstDay.value - 1 + offset) % 7 + 1) }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                orderedDays.forEach { day ->
                    val fullName = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                    val selected = day in hours.days
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val updatedDays = if (selected) hours.days - day else hours.days + day
                            onChange(hours.copy(days = updatedDays))
                        },
                        label = { Text(day.getDisplayName(TextStyle.SHORT_STANDALONE, locale)) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).vesnaFocusRing().semantics {
                            contentDescription = fullName
                        },
                    )
                }
            }
            Text(
                stringResource(R.string.feed_hours_detail), Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (picking) {
                DailyHoursDialog(
                    initialStart = hours.start, initialEnd = hours.end,
                    title = R.string.feed_hours_title, startLabel = R.string.feed_hours_start,
                    endLabel = R.string.feed_hours_end, equalError = R.string.feed_hours_equal,
                    onDismiss = { picking = false },
                    onConfirm = { start, end ->
                        onChange(hours.copy(start = start, end = end))
                        picking = false
                    },
                )
            }
        }
    }
}

@Composable
internal fun FeedCardConditionsEditor(
    conditions: FeedCardConditions,
    connectionState: FeedCardConnectionState,
    onChange: (FeedCardConditions) -> Unit,
) {
    var bluetoothDenied by rememberSaveable { mutableStateOf(false) }
    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            bluetoothDenied = false
            onChange(conditions.copy(bluetoothConnected = true))
        } else bluetoothDenied = true
    }
    Column(Modifier.padding(4.dp)) {
        Text(
            stringResource(R.string.feed_conditions_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            stringResource(R.string.feed_conditions_detail),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FeedConditionToggleRow(R.string.feed_condition_wifi, R.string.feed_condition_wifi_detail, conditions.wifiConnected) {
            onChange(conditions.copy(wifiConnected = it))
        }
        if (conditions.wifiConnected) Text(stringResource(connectionState.wifiConnected.conditionStatus()))
        FeedConditionToggleRow(R.string.feed_condition_bluetooth, R.string.feed_condition_bluetooth_detail, conditions.bluetoothConnected) {
            if (!it) {
                bluetoothDenied = false
                onChange(conditions.copy(bluetoothConnected = false))
            } else if (connectionState.bluetoothPermissionGranted) {
                bluetoothDenied = false
                onChange(conditions.copy(bluetoothConnected = true))
            } else {
                bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        if (conditions.bluetoothConnected) {
            Text(stringResource(connectionState.bluetoothConnected.conditionStatus()))
            if (!connectionState.bluetoothPermissionGranted) {
                Text(stringResource(R.string.feed_condition_bluetooth_revoked))
            }
        }
        if (bluetoothDenied) Text(stringResource(R.string.feed_condition_bluetooth_denied), color = MaterialTheme.colorScheme.error)
    }
}

private fun Boolean?.conditionStatus(): Int = when (this) {
    true -> R.string.feed_condition_connected
    false -> R.string.feed_condition_not_connected
    null -> R.string.feed_condition_unavailable
}

@Composable
private fun FeedConditionToggleRow(
    @StringRes label: Int,
    @StringRes detail: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(8.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(label), color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(detail), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
