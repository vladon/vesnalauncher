package dev.vladon.vesna.launcher.settings

import android.content.SharedPreferences
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.view.View
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.ui.resolveSearchProviders
import dev.vladon.vesna.launcher.ui.vesnaFocusRing
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchProvidersScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { SearchProviderPreferences(context) }
    val packageRevision by VesnaApplication.graph(context).packageChangeMonitor.revision.collectAsState()
    var providers by remember(preferences) { mutableStateOf(preferences.load()) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorName by rememberSaveable { mutableStateOf("") }
    var editorUrl by rememberSaveable { mutableStateOf("") }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current

    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "providers") providers = preferences.load()
        }
        preferences.registerListener(listener)
        onDispose {
            preferences.unregisterListener(listener)
        }
    }

    fun update(next: List<SearchProviderSetting>) {
        if (next == providers) return
        preferences.save(next)
        SearchProviderHistory(context).removeProviders(next.mapTo(mutableSetOf()) { it.id })
        providers = next
    }

    fun move(id: String, direction: Int): Boolean {
        val index = providers.indexOfFirst { it.id == id }
        val destination = index + direction
        if (index < 0 || destination !in providers.indices) return false
        val next = providers.toMutableList()
        next.add(destination, next.removeAt(index))
        update(next)
        return true
    }

    fun edit(provider: SearchProviderSetting?) {
        editingId = provider?.id
        editorName = provider?.name.orEmpty()
        editorUrl = provider?.template.orEmpty()
        editing = true
    }

    BackHandler(enabled = !editing && deletingId == null, onBack = onBack)
    Scaffold(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    val backLabel = stringResource(R.string.search_provider_back)
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.padding(start = 6.dp).vesnaFocusRing().clearAndSetSemantics {
                            contentDescription = backLabel
                            role = Role.Button
                            onClick { onBack(); true }
                        },
                    ) {
                        Icon(painterResource(R.drawable.ic_settings_back), contentDescription = null)
                    }
                },
                expandedHeight = 64.dp,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            val addLabel = stringResource(R.string.search_provider_add)
            FloatingActionButton(
                onClick = { edit(null) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.vesnaFocusRing().clearAndSetSemantics {
                    contentDescription = addLabel
                    role = Role.Button
                    onClick { edit(null); true }
                },
            ) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            LazyColumn(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                item(key = "heading") {
                    Text(
                        stringResource(R.string.search_provider_settings),
                        Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 28.dp, bottom = 16.dp).semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp),
                    )
                }
                items(providers, key = { it.id }) { provider ->
                    SearchProviderRow(
                        provider = provider,
                        packageRevision = packageRevision,
                        canMoveUp = providers.firstOrNull()?.id != provider.id,
                        canMoveDown = providers.lastOrNull()?.id != provider.id,
                        onToggle = { enabled -> update(providers.map { if (it.id == provider.id) it.copy(enabled = enabled) else it }) },
                        onMove = { move(provider.id, it) },
                        onEdit = { edit(provider) },
                        onDelete = { deletingId = provider.id },
                    )
                }
            }
        }
    }

    if (editing) {
        val resources = LocalResources.current
        val trimmedName = editorName.trim()
        val nameValid = validSearchProviderName(trimmedName)
        val urlValid = validSearchProviderTemplate(editorUrl)
        val duplicate = nameValid && urlValid && (
            searchProviderConflict(providers, editingId, trimmedName, editorUrl) ||
                (providers.firstOrNull { it.id == editingId && it.isCustom }?.name?.equals(trimmedName, ignoreCase = true) != true &&
                    providers.any { !it.isCustom && resources.getString(searchProviderLabel(it.id)).equals(trimmedName, ignoreCase = true) })
            )
        fun dismiss() { keyboard?.hide(); editing = false }
        val title = stringResource(if (editingId == null) R.string.search_provider_add else R.string.search_provider_edit)
        val urlHelp = stringResource(if (editorUrl.isNotEmpty() && !urlValid) R.string.search_provider_invalid_url else R.string.search_provider_url_help)
        val nameError = if (duplicate || (editorName.isNotEmpty() && !nameValid)) stringResource(if (duplicate) R.string.search_provider_duplicate else R.string.search_provider_invalid_name) else null
        val okLabel = stringResource(R.string.drawer_groups_ok)
        val cancelLabel = stringResource(R.string.drawer_groups_cancel)
        val urlLabel = stringResource(R.string.search_provider_url)
        val nameLabel = stringResource(R.string.search_provider_name)
        val fieldColors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.onSurface)
        AlertDialog(
            onDismissRequest = ::dismiss,
            modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 400.dp).fillMaxWidth(),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            title = {
                val window = (LocalView.current.parent as DialogWindowProvider).window
                SideEffect { window.setDimAmount(0.32f) }
                Text(
                    title,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 28.sp),
                )
            },
            text = {
                Column(Modifier.widthIn(max = 280.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editorUrl,
                        onValueChange = { editorUrl = it },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = urlLabel },
                        placeholder = { Row { Text("https://", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(" $urlLabel") } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        isError = editorUrl.isNotEmpty() && !urlValid,
                        colors = fieldColors,
                    )
                    Text(
                        urlHelp,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                        color = if (editorUrl.isNotEmpty() && !urlValid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editorName,
                        onValueChange = { editorName = it },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = nameLabel },
                        placeholder = { Text(nameLabel) },
                        leadingIcon = {
                            Box(Modifier.size(20.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                                Text("!", color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp)
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        isError = (editorName.isNotEmpty() && !nameValid) || duplicate,
                        colors = fieldColors,
                    )
                    if (nameError != null) {
                        Text(
                            nameError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.offset(x = 4.dp, y = 6.dp),
                    enabled = nameValid && urlValid && !duplicate,
                    onClick = {
                        val id = editingId
                        if (id == null) {
                            update(providers + SearchProviderSetting(SearchProviderPreferences.newId(), name = trimmedName, template = editorUrl))
                        } else if (providers.any { it.id == id && it.isCustom }) {
                            update(providers.map { if (it.id == id) it.copy(name = trimmedName, template = editorUrl) else it })
                        }
                        dismiss()
                    },
                ) { Text(okLabel) }
            },
            dismissButton = { TextButton(onClick = ::dismiss, modifier = Modifier.offset(x = (-8).dp, y = 6.dp)) { Text(cancelLabel) } },
        )
    }

    val deleting = providers.firstOrNull { it.id == deletingId && it.isCustom }
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text(stringResource(R.string.search_provider_delete_title, deleting.name.orEmpty())) },
            text = { Text(stringResource(R.string.search_provider_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    update(providers.filterNot { it.id == deleting.id })
                    deletingId = null
                }) { Text(stringResource(R.string.drawer_groups_delete)) }
            },
            dismissButton = { TextButton(onClick = { deletingId = null }) { Text(stringResource(R.string.drawer_groups_cancel)) } },
        )
    }
}

@Composable
private fun SearchProviderRow(
    provider: SearchProviderSetting,
    packageRevision: Long,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMove: (Int) -> Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val label = provider.name ?: stringResource(searchProviderLabel(provider.id))
    val icon = remember(context, configuration, resources, provider.id, provider.template, packageRevision) {
        val resource = searchProviderIcon(provider.id)
        if (resource != 0) resources.getDrawable(resource, context.theme) else resolveSearchProviders(context, listOf(provider), includeDisabled = true).firstOrNull()?.icon
    }
    val grayscale = remember { ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
    var infoOpen by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val latestMove by rememberUpdatedState(onMove)
    val threshold = with(LocalDensity.current) { 68.dp.toPx() }
    val moveUp = stringResource(R.string.drawer_groups_move_up)
    val moveDown = stringResource(R.string.drawer_groups_move_down)
    val moveHandle = stringResource(R.string.search_provider_move_handle, label)
    val optionsLabel = stringResource(R.string.search_provider_options, label)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
                update = {
                    it.setImageDrawable(icon.constantState?.newDrawable(resources)?.mutate() ?: icon)
                    it.colorFilter = if (provider.enabled) null else grayscale
                },
                modifier = Modifier.size(36.dp).padding(6.dp),
            )
        } else {
            Icon(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(36.dp).padding(6.dp))
        }
        val titleModifier = Modifier.weight(1f).padding(start = 16.dp, end = 4.dp).heightIn(min = 48.dp)
        Box(
            modifier = if (provider.isCustom) titleModifier.vesnaFocusRing().clickable(role = Role.Button, onClick = onEdit) else titleModifier,
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (provider.id == "duckduckgo") {
            val infoLabel = stringResource(R.string.search_provider_info, label)
            IconButton(onClick = { infoOpen = true }, modifier = Modifier.size(48.dp).vesnaFocusRing().clearAndSetSemantics {
                contentDescription = infoLabel
                role = Role.Button
                onClick { infoOpen = true; true }
            }) {
                Icon(
                    painterResource(R.drawable.ic_popup_info),
                    contentDescription = null,
                    modifier = Modifier.offset(x = 12.dp),
                )
            }
        }
        Checkbox(
            checked = provider.enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics { contentDescription = label }.drawWithContent {
                val shift = 12.dp.toPx() * if (layoutDirection == LayoutDirection.Ltr) 1 else -1
                translate(left = shift) { this@drawWithContent.drawContent() }
            },
            colors = CheckboxDefaults.colors(uncheckedColor = MaterialTheme.colorScheme.onSurface),
        )
        Box {
            Box(
                Modifier.size(48.dp).vesnaFocusRing()
                    .clickable(role = Role.Button) { menu = true }
                    .semantics {
                        contentDescription = moveHandle
                        onClick(label = optionsLabel) { menu = true; true }
                        customActions = listOfNotNull(
                            if (canMoveUp) CustomAccessibilityAction(moveUp) { latestMove(-1) } else null,
                            if (canMoveDown) CustomAccessibilityAction(moveDown) { latestMove(1) } else null,
                        )
                    }
                    .pointerInput(provider.id, threshold) {
                        var distance = 0f
                        detectVerticalDragGestures(
                            onDragEnd = { distance = 0f },
                            onDragCancel = { distance = 0f },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                distance += amount
                                while (abs(distance) >= threshold) {
                                    val direction = if (distance > 0f) 1 else -1
                                    latestMove(direction)
                                    distance -= direction * threshold
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_search_provider_reorder), contentDescription = null) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (provider.isCustom) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.drawer_groups_edit)) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.drawer_groups_delete)) }, onClick = { menu = false; onDelete() })
                }
                DropdownMenuItem(text = { Text(moveUp) }, enabled = canMoveUp, onClick = { menu = false; onMove(-1) })
                DropdownMenuItem(text = { Text(moveDown) }, enabled = canMoveDown, onClick = { menu = false; onMove(1) })
            }
        }
    }
    if (provider.id == "duckduckgo" && infoOpen) {
        AlertDialog(
            onDismissRequest = { infoOpen = false },
            title = { Text(label) },
            text = { Text(stringResource(R.string.search_provider_duckduckgo_info)) },
            confirmButton = {
                TextButton(onClick = { infoOpen = false }) { Text(stringResource(R.string.drawer_groups_ok)) }
            },
        )
    }
}
