package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.settings.drawerFolderTitle
import dev.vladon.vesna.launcher.settings.withFolderApp
import dev.vladon.vesna.launcher.settings.withTabApp
import java.util.UUID

internal class DrawerAppGroupEditor(
    val draft: DrawerGroupDraft,
    val groups: DrawerGroups,
    val customTabsVisible: Boolean,
    val mainAvailable: Boolean,
    val onApply: () -> Unit,
    val onReload: () -> Unit,
)

internal data class DrawerGroupChoice(
    val id: String,
    val title: String,
    val tab: Boolean,
    val created: Boolean = false,
    val keep: Boolean = false,
    val initial: Boolean = false,
    val included: Boolean = false,
    val excluded: Boolean = false,
    val ordered: Boolean = false,
    val automatic: Boolean = false,
    val selected: Boolean = initial,
) {
    fun toBundle() = Bundle().apply {
        putString("id", id); putString("title", title); putBoolean("tab", tab)
        putBoolean("created", created); putBoolean("keep", keep); putBoolean("initial", initial)
        putBoolean("included", included); putBoolean("excluded", excluded); putBoolean("ordered", ordered)
        putBoolean("automatic", automatic); putBoolean("selected", selected)
    }

    companion object {
        fun fromBundle(bundle: Bundle): DrawerGroupChoice? {
            return DrawerGroupChoice(
                id = bundle.getString("id") ?: return null,
                title = bundle.getString("title") ?: return null,
                tab = bundle.getBoolean("tab"), created = bundle.getBoolean("created"),
                keep = bundle.getBoolean("keep"), initial = bundle.getBoolean("initial"),
                included = bundle.getBoolean("included"), excluded = bundle.getBoolean("excluded"),
                ordered = bundle.getBoolean("ordered"), automatic = bundle.getBoolean("automatic"),
                selected = bundle.getBoolean("selected"),
            )
        }
    }
}

internal class DrawerGroupDraft(choices: List<DrawerGroupChoice>) {
    var choices by mutableStateOf(choices)
    var creating by mutableStateOf(false)
    var title by mutableStateOf("")
    var tab by mutableStateOf(false)
    var keep by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var saveFailed by mutableStateOf(false)
    var conflict by mutableStateOf(false)
    var mainInitialOverride: Boolean? = null
    var mainDesired: Boolean? by mutableStateOf(null)
    var mainTouched by mutableStateOf(false)

    fun toBundle() = Bundle().apply {
        putParcelableArrayList("choices", ArrayList(choices.map { it.toBundle() }))
        putBoolean("creating", creating); putString("title", title)
        putBoolean("tab", tab); putBoolean("keep", keep); putBoolean("saveFailed", saveFailed)
        putBoolean("conflict", conflict)
        putBoolean("mainInitialSet", mainInitialOverride != null)
        putBoolean("mainInitial", mainInitialOverride ?: false)
        putBoolean("mainTouched", mainTouched)
        putBoolean("mainDesired", mainDesired ?: false)
    }

    companion object {
        fun fromBundle(bundle: Bundle): DrawerGroupDraft? {
            @Suppress("DEPRECATION")
            val rows = bundle.getParcelableArrayList<Bundle>("choices") ?: return null
            val choices = rows.map { DrawerGroupChoice.fromBundle(it) ?: return null }
            if (choices.map { it.id }.toSet().size != choices.size) return null
            return DrawerGroupDraft(choices).apply {
                creating = bundle.getBoolean("creating"); title = bundle.getString("title").orEmpty()
                tab = bundle.getBoolean("tab"); keep = bundle.getBoolean("keep")
                mainInitialOverride = if (bundle.getBoolean("mainInitialSet")) bundle.getBoolean("mainInitial") else null
                mainTouched = bundle.getBoolean("mainTouched")
                mainDesired = if (mainTouched) bundle.getBoolean("mainDesired") else null
                saveFailed = bundle.getBoolean("saveFailed") || mainTouched || choices.any { it.created || it.selected != it.initial }
                conflict = bundle.getBoolean("conflict")
            }
        }
    }
}

internal fun drawerGroupDraft(context: Context, groups: DrawerGroups, key: AppKey): DrawerGroupDraft {
    val choices = groups.tabs.map { tab ->
        DrawerGroupChoice(tab.id, tab.title.ifBlank { context.getString(R.string.drawer_tab_unnamed) },
            tab = true, keep = tab.keepAppsInMain, initial = key in tab.apps)
    } + groups.enabledFolders().map { folder ->
        val automatic = folder.smartCategory?.let { key in groups.autoMembers[it].orEmpty() } == true
        DrawerGroupChoice(folder.id, drawerFolderTitle(context, folder).ifBlank { context.getString(R.string.drawer_folder_unnamed) },
            tab = false, keep = folder.keepAppsInMain, initial = key in groups.folderApps(folder.id, groups.cachedAutoMembers()),
            included = key in folder.includedApps, excluded = key in folder.excludedApps,
            ordered = key in folder.memberOrder, automatic = automatic)
    }
    return DrawerGroupDraft(choices).apply { mainInitialOverride = groups.mainTabOverrides[key] }
}

/** Changes only this activity's direct membership; unrelated profiles and automatic rules survive. */
internal fun applyDrawerGroupDraft(
    groups: DrawerGroups, key: AppKey, choices: List<DrawerGroupChoice>,
    mainTouched: Boolean = false, mainInitialOverride: Boolean? = null, mainDesired: Boolean? = null,
): DrawerGroups? {
    if (key.shortcutId != null || key.legacyId != null) return null
    if (mainTouched && (groups.mainTabOverrides[key] != mainInitialOverride || mainDesired == null)) return null
    val changed = choices.filter { !it.created && it.selected != it.initial }
    for (choice in changed) {
        if (choice.tab) {
            val tab = groups.tabs.firstOrNull { it.id == choice.id } ?: return null
            if ((key in tab.apps) != choice.initial) return null
        } else {
            val folder = groups.enabledFolders().firstOrNull { it.id == choice.id } ?: return null
            val automatic = folder.smartCategory?.let { key in groups.autoMembers[it].orEmpty() } == true
            if ((key in folder.includedApps) != choice.included || (key in folder.excludedApps) != choice.excluded ||
                (key in folder.memberOrder) != choice.ordered || automatic != choice.automatic ||
                (key in groups.folderApps(folder.id, groups.cachedAutoMembers())) != choice.initial
            ) return null
        }
    }
    val added = choices.filter { it.created && it.selected }
    if (added.any { item -> groups.tabs.any { it.id == item.id } || groups.folders.any { it.id == item.id } }) return null
    var result = groups
    changed.filter { it.tab && !it.selected }.forEach { result = result.withTabApp(it.id, key, false) }
    changed.filter { !it.tab }.forEach { result = result.withFolderApp(it.id, key, it.selected) }
    changed.filter { it.tab && it.selected }.forEach {
        result = result.withTabApp(it.id, key, true)
        if (result.tabs.firstOrNull { tab -> tab.id == it.id }?.apps?.contains(key) != true) return null
    }
    for (choice in added) {
        if (choice.tab) {
            result = result.addingTab(DrawerTab(title = choice.title, id = choice.id, keepAppsInMain = choice.keep))
            result = result.withTabApp(choice.id, key, true)
            if (result.tabs.first { it.id == choice.id }.apps.contains(key).not()) return null
        } else {
            result = result.addingFolder(DrawerFolder(title = choice.title, id = choice.id,
                keepAppsInMain = choice.keep, includedApps = listOf(key)))
        }
    }
    if (mainTouched) result = result.withMainTabOverride(key, mainDesired)
    return result
}

internal fun DrawerGroups.canAddToAnotherTab(key: AppKey): Boolean =
    tabs.none { !it.keepAppsInMain && key in it.apps }

@Composable
internal fun DrawerAppGroupsContent(
    draft: DrawerGroupDraft,
    groups: DrawerGroups,
    key: AppKey,
    customTabsVisible: Boolean,
    mainAvailable: Boolean,
    editor: RenameEditorState,
    onApply: () -> Unit,
    onReload: () -> Unit,
) {
    val enabled = !draft.saving && !editor.saving
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val prospective = remember(groups, key, draft.choices, draft.mainTouched, draft.mainInitialOverride, draft.mainDesired) {
        applyDrawerGroupDraft(
            groups, key, draft.choices, draft.mainTouched, draft.mainInitialOverride, draft.mainDesired,
        ) ?: groups
    }
    val canAddTab = remember(prospective.tabs, key) { prospective.canAddToAnotherTab(key) }
    val inMain = mainAvailable && (if (draft.mainTouched) draft.mainDesired == true else
        key in prospective.mainTabApps(listOf(key), prospective.cachedAutoMembers(), customTabsVisible))
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(radius = 4.dp)
                .toggleable(inMain, enabled = enabled && mainAvailable, role = Role.Checkbox) { checked ->
                    if (draft.saving || editor.saving) return@toggleable
                    draft.mainTouched = true
                    draft.mainDesired = checked
                    onApply()
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = inMain, onCheckedChange = null, enabled = enabled && mainAvailable)
            Text(stringResource(R.string.drawer_tab_apps), Modifier.padding(start = 8.dp),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
        if (!mainAvailable) {
            Text(stringResource(R.string.drawer_edit_work_main_unavailable), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        draft.choices.forEach { choice ->
            val choiceEnabled = enabled && (!choice.tab || choice.selected || canAddTab)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(radius = 4.dp)
                    .toggleable(choice.selected, enabled = choiceEnabled, role = Role.Checkbox) { checked ->
                        if (draft.saving || editor.saving) return@toggleable
                        draft.choices = if (choice.created && !checked) draft.choices.filterNot { it.id == choice.id }
                        else draft.choices.map { if (it.id == choice.id) it.copy(selected = checked) else it }
                        onApply()
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = choice.selected, onCheckedChange = null, enabled = choiceEnabled)
                Column(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                    Text(
                        if (choice.title.isBlank()) stringResource(if (choice.tab) R.string.drawer_tab_unnamed else R.string.drawer_folder_unnamed) else choice.title,
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        stringResource(if (choice.tab) R.string.drawer_edit_tab_type else R.string.drawer_edit_folder_type),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        TextButton(
            onClick = {
                if (draft.saving || editor.saving) return@TextButton
                editor.keyboardRequested = false
                keyboard?.hide()
                focusManager.clearFocus()
                draft.title = ""
                draft.tab = false
                draft.keep = false
                draft.creating = true
            },
            enabled = enabled,
            modifier = Modifier.vesnaFocusRing(),
        ) { Text(stringResource(R.string.drawer_edit_new_group)) }
        if (draft.saveFailed) {
            Text(stringResource(if (draft.conflict) R.string.drawer_edit_groups_conflict else R.string.drawer_edit_groups_retry),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onApply, enabled = enabled, modifier = Modifier.vesnaFocusRing()) {
                Text(stringResource(R.string.drawer_groups_retry))
            }
            if (draft.conflict) {
                TextButton(onClick = onReload, enabled = enabled, modifier = Modifier.vesnaFocusRing()) {
                    Text(stringResource(R.string.drawer_edit_groups_use_current))
                }
            }
        }
    }
    if (draft.creating) {
        DrawerAppCreateGroupDialog(draft, editor, canAddTab, onApply)
    }
}

@Composable
private fun DrawerAppCreateGroupDialog(draft: DrawerGroupDraft, editor: RenameEditorState, canAddTab: Boolean, onAdd: () -> Unit) {
    val enabled = !draft.saving && !editor.saving
    AlertDialog(
        onDismissRequest = { if (enabled) draft.creating = false },
        title = { Text(stringResource(R.string.drawer_edit_new_group)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = draft.title, onValueChange = { draft.title = it },
                    label = { Text(stringResource(R.string.drawer_groups_title_hint)) }, singleLine = true, enabled = enabled)
                listOf(false to R.string.drawer_edit_folder_type, true to R.string.drawer_edit_tab_type).forEach { (tab, label) ->
                    val typeEnabled = enabled && (!tab || canAddTab)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(radius = 4.dp)
                        .toggleable(draft.tab == tab, enabled = typeEnabled, role = Role.RadioButton) {
                            if (it) draft.tab = tab
                        }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = draft.tab == tab, onClick = null, enabled = typeEnabled)
                        Text(stringResource(label), Modifier.padding(start = 8.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).vesnaFocusRing(radius = 4.dp)
                    .toggleable(draft.keep, enabled = enabled, role = Role.Checkbox) { draft.keep = it },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = draft.keep, onCheckedChange = null, enabled = enabled)
                    Text(stringResource(R.string.drawer_groups_keep_main), Modifier.padding(start = 8.dp))
                }
                Text(stringResource(R.string.drawer_edit_group_draft), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (draft.saving || editor.saving) return@TextButton
                draft.choices = draft.choices + DrawerGroupChoice(UUID.randomUUID().toString(), draft.title.trim(),
                    tab = draft.tab, created = true, keep = draft.keep, selected = true)
                draft.creating = false
                onAdd()
            }, enabled = enabled && (!draft.tab || canAddTab)) { Text(stringResource(R.string.drawer_groups_add)) }
        },
        dismissButton = {
            TextButton(onClick = { draft.creating = false }, enabled = enabled) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
