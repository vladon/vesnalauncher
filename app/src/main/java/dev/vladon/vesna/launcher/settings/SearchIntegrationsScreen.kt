package dev.vladon.vesna.launcher.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.os.CancellationSignal
import android.provider.CalendarContract
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.CalendarConsentScope
import dev.vladon.vesna.launcher.ui.FeedCalendarConsent
import dev.vladon.vesna.launcher.ui.FeedCalendarEvent
import dev.vladon.vesna.launcher.ui.queryFeedCalendar
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchIntegrationsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val consent = remember(context) { FeedCalendarConsent(context, CalendarConsentScope.SEARCH) }
    var calendarConnected by remember(consent) {
        mutableStateOf(consent.isConnected() && context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED)
    }
    var refreshVersion by remember { mutableStateOf(0) }
    var events by remember { mutableStateOf<List<FeedCalendarEvent>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val connected = consent.onPermissionResult(granted)
        if (!connected) Toast.makeText(context, R.string.calendar_connection_failed, Toast.LENGTH_SHORT).show()
        calendarConnected = granted && connected
        unavailable = !calendarConnected
        refreshVersion++
    }
    DisposableEffect(lifecycleOwner, consent) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val hasCalendarPermission = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                calendarConnected = consent.isConnected() && hasCalendarPermission
                unavailable = consent.isConnected() && !hasCalendarPermission
                refreshVersion++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(calendarConnected, refreshVersion) {
        if (!calendarConnected) {
            events = emptyList()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        unavailable = false
        val cancellation = CancellationSignal()
        try {
            val result = withContext(Dispatchers.IO) {
                queryFeedCalendar(context.contentResolver, System.currentTimeMillis(), cancellation, resultLimit = 3)
            }
            events = result.orEmpty()
            unavailable = result == null
        } catch (_: SecurityException) {
            events = emptyList()
            unavailable = true
        } finally {
            cancellation.cancel()
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.search_integration_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.heightIn(min = 48.dp).vesnaFocusRing(),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings_back),
                            contentDescription = stringResource(R.string.settings_back_to_root),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        ) {
            Text(
                stringResource(R.string.search_integration_detail),
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ListItem(
                headlineContent = { Text(if (calendarConnected) stringResource(R.string.calendar_connected) else stringResource(R.string.calendar_connect)) },
                supportingContent = { Text(stringResource(R.string.calendar_disconnect_detail)) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            if (calendarConnected) {
                OutlinedButton(
                    onClick = { refreshVersion++ },
                    enabled = !loading,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp).heightIn(min = 48.dp).vesnaFocusRing(),
                ) { Text(stringResource(R.string.calendar_refresh)) }
                if (loading) {
                    Text(stringResource(R.string.feed_calendar_loading), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                } else if (unavailable) {
                    Text(stringResource(R.string.calendar_access_denied), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                } else if (events.isEmpty()) {
                    Text(stringResource(R.string.calendar_no_upcoming_events), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                } else {
                    events.forEach { event ->
                        ListItem(
                            headlineContent = { Text(event.title?.takeIf(String::isNotBlank) ?: stringResource(R.string.calendar_no_title)) },
                            supportingContent = { Text(DateFormat.getDateTimeInstance().format(Date(event.begin))) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).vesnaFocusRing()
                                .clickable(role = Role.Button) {
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id)))
                                    } catch (_: ActivityNotFoundException) {
                                        unavailable = true
                                    } catch (_: SecurityException) {
                                        unavailable = true
                                    }
                                },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        if (consent.disconnect()) {
                            calendarConnected = false
                            events = emptyList()
                            unavailable = false
                        } else {
                            Toast.makeText(context, R.string.calendar_connection_failed, Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp).heightIn(min = 48.dp).vesnaFocusRing(),
                ) { Text(stringResource(R.string.calendar_disconnect)) }
            } else {
                OutlinedButton(
                    onClick = {
                        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
                            val connected = consent.onPermissionResult(true)
                            if (!connected) Toast.makeText(context, R.string.calendar_connection_failed, Toast.LENGTH_SHORT).show()
                            calendarConnected = connected
                            unavailable = !calendarConnected
                            refreshVersion++
                        } else {
                            permissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                        }
                    },
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp).heightIn(min = 48.dp).vesnaFocusRing(),
                ) { Text(stringResource(R.string.calendar_connect)) }
                if (unavailable) Text(stringResource(R.string.calendar_access_denied), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            }
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                },
                modifier = Modifier.padding(start = 16.dp, top = 8.dp).heightIn(min = 48.dp).vesnaFocusRing(),
            ) { Text(stringResource(R.string.calendar_manage_permission)) }
            Text(stringResource(R.string.provider_unavailable_spotify), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.provider_unavailable_deezer), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.provider_unavailable_twitch), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.provider_unavailable_slack), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.provider_unavailable_discord), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
