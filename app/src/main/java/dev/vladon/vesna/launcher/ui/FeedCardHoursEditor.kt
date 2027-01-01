package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.DailyHoursDialog
import java.util.Date
import java.util.TimeZone

internal fun FeedCardHours.summary(context: Context): String {
    // Format wall-clock minutes, not instants subject to a time-zone offset.
    val format = DateFormat.getTimeFormat(context).apply { timeZone = TimeZone.getTimeZone("UTC") }
    return context.getString(
        if (end < start) R.string.feed_hours_overnight else R.string.feed_hours_range,
        format.format(Date(start * 60_000L)), format.format(Date(end * 60_000L)),
    )
}

@Composable
internal fun FeedCardHoursEditor(hours: FeedCardHours?, onChange: (FeedCardHours?) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(8.dp)
                .toggleable(value = hours != null, role = Role.Switch) { enabled ->
                    onChange(if (enabled) FeedCardHours(9 * 60, 17 * 60) else null)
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
            val range = hours.summary(LocalContext.current)
            val edit = stringResource(R.string.feed_hours_edit, range)
            OutlinedButton(
                onClick = { picking = true },
                modifier = Modifier.fillMaxWidth().vesnaFocusRing().semantics { contentDescription = edit },
            ) { Text(range) }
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
                        onChange(FeedCardHours(start, end))
                        picking = false
                    },
                )
            }
        }
    }
}
