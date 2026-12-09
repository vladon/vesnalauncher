package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.data.pollLegacyProfileAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class SettingsProfileSource(
    val lifecycle: DrawerProfileLifecycle,
    val access: (Set<Long>) -> DrawerProfileAccess,
    val apps: List<LauncherApp>? = null,
)

internal val LocalSettingsProfileSource = staticCompositionLocalOf<SettingsProfileSource?> { null }

internal fun settingsProfileAccess(
    context: Context,
    required: Set<Long>,
    lifecycle: DrawerProfileLifecycle,
    source: SettingsProfileSource?,
): DrawerProfileAccess = lifecycle.mask(source?.access?.invoke(required) ?: drawerProfileAccess(context, required))

@Composable
internal fun LegacyProfilePolling(
    context: Context,
    lifecycle: DrawerProfileLifecycle,
    access: DrawerProfileAccess?,
    visible: Boolean,
    resumed: Boolean,
    required: Set<Long> = emptySet(),
    invalidate: () -> Unit,
) {
    val onInvalidated by rememberUpdatedState(invalidate)
    val source = LocalSettingsProfileSource.current
    val serials = access?.legacyOtherSerials.orEmpty()
    LaunchedEffect(context, lifecycle, visible, resumed, serials, required, source) {
        if (visible && resumed) {
            pollLegacyProfileAccess(
                sdk = Build.VERSION.SDK_INT,
                visibleSerials = serials,
                readAvailable = {
                    withContext(Dispatchers.IO) {
                        settingsProfileAccess(context, required, lifecycle, source).availableSerials
                    }
                },
                invalidate = { onInvalidated() },
            )
        }
    }
}
