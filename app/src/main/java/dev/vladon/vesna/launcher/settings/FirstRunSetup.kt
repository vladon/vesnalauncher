package dev.vladon.vesna.launcher.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.ui.vesnaFocusRing

private val setupShapes = IconShapeMode.entries.filterNot { it == IconShapeMode.CUSTOM }

@Composable
internal fun FirstRunSetup(
    workspace: WorkspacePreferences,
    drawer: DrawerPreferences,
    appearance: AppearancePreferences,
    replay: Boolean = false,
    onFinish: () -> Unit,
) {
    val context = LocalContext.current
    val repository = VesnaApplication.graph(context).workspaceRepository
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(repository, replay) {
        if (replay || repository.canOfferSetup()) ready = true else onFinish()
    }
    var search by rememberSaveable { mutableStateOf(workspace.searchBarPlacement) }
    var layout by rememberSaveable { mutableStateOf(drawer.layoutMode) }
    var shape by rememberSaveable { mutableStateOf(appearance.iconShape) }
    fun applyChoices() {
        workspace.searchBarPlacement = search
        drawer.layoutMode = layout
        appearance.iconShape = shape
        onFinish()
    }

    Dialog(onDismissRequest = onFinish, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            if (!ready) return@Surface
            Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.ic_drawer_vesna), null, Modifier.size(48.dp))
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onFinish, modifier = Modifier.vesnaFocusRing()) {
                            Text(stringResource(R.string.setup_skip))
                        }
                    }
                    Text(stringResource(if (replay) R.string.setup_replay_title else R.string.setup_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                    Text(stringResource(if (replay) R.string.setup_replay_detail else R.string.setup_detail), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DrawerChoiceRow(
                        stringResource(R.string.settings_search_bar), search, HomeSearchBarPlacement.entries,
                        { search = it }, { stringResource(searchBarPlacementLabel(it)) }, wholeRow = true,
                    )
                    DrawerChoiceRow(
                        stringResource(R.string.settings_drawer_layout), layout, DrawerLayoutMode.entries,
                        { layout = it }, { stringResource(it.title) }, wholeRow = true,
                    )
                    DrawerChoiceRow(
                        stringResource(R.string.settings_icon_shape), shape, setupShapes,
                        { shape = it }, { stringResource(iconShapeLabel(it)) }, wholeRow = true,
                    )
                    val action = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    Button(onClick = ::applyChoices, modifier = action.vesnaFocusRing()) {
                        Text(stringResource(if (replay) R.string.setup_replay_save else R.string.setup_start), textAlign = TextAlign.Center)
                    }
                    if (!replay) {
                        HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        Text(stringResource(R.string.setup_backup), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.setup_backup_detail), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LayoutRestoreActions(
                            onRestoreLayout = { context.openRestore(repository, it) },
                            onNovaRestoreLayout = { context.openNovaRestore(repository, it) },
                            onConfirmRestore = { preview ->
                                val restored = context.confirmLayoutRestore(preview, firstRun = true)
                                if (restored) applyChoices()
                                restored
                            },
                        ) { restore, importNova ->
                            val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            val colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                            OutlinedButton(onClick = restore, modifier = action.vesnaFocusRing(), border = border, colors = colors) {
                                Text(stringResource(R.string.settings_layout_restore), textAlign = TextAlign.Center)
                            }
                            OutlinedButton(onClick = importNova, modifier = action.vesnaFocusRing(), border = border, colors = colors) {
                                Text(stringResource(R.string.settings_layout_nova), textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}
