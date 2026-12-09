package dev.vladon.vesna.launcher.settings

import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.DrawerEntry
import dev.vladon.vesna.launcher.ui.vesnaFocusRing

@Composable
internal fun SearchSettingsPreviewFolder(
    folder: DrawerEntry.Folder,
    onDismiss: () -> Unit,
    onLaunch: (LauncherApp) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(folder.label) },
        text = {
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                if (folder.members.isEmpty()) {
                    item { Text(stringResource(R.string.drawer_groups_empty)) }
                }
                items(folder.members) { app ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing()
                            .clickable(role = Role.Button) { onLaunch(app) }
                            .semantics(mergeDescendants = true) { contentDescription = app.accessibilityLabel }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AndroidView(
                            modifier = Modifier.size(40.dp),
                            factory = { ImageView(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
                            update = { image -> image.setImageDrawable(app.icon?.constantState?.newDrawable(image.resources)?.mutate() ?: app.icon) },
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(app.label, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
