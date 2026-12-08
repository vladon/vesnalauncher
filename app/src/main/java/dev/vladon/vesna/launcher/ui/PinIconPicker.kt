package dev.vladon.vesna.launcher.ui

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import dev.vladon.vesna.launcher.platform.personalIconApps
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.BUILT_IN_ICON_NAMES
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.platform.IconPackResolver
import dev.vladon.vesna.launcher.platform.builtInIcon
import dev.vladon.vesna.launcher.platform.packDrawable
import dev.vladon.vesna.launcher.platform.packIconNames
import dev.vladon.vesna.launcher.platform.personalActivityIcon
import dev.vladon.vesna.launcher.platform.pinIconCropRect
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun PinIconThemeDialog(
    preview: Drawable?,
    onBuiltIn: () -> Unit,
    onPack: (String) -> Unit,
    onGallery: () -> Unit,
    onMore: () -> Unit,
    onDefault: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val packs by produceState<List<dev.vladon.vesna.launcher.platform.IconPackInfo>?>(null) {
        value = withContext(Dispatchers.IO) { IconPackResolver(context, AppearancePreferences(context)).installedPacks() }
    }
    PinIconScreen(stringResource(R.string.pin_icon_theme_title), onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.pin_icon_common), Modifier.padding(vertical = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            val currentDescription = stringResource(R.string.pin_icon_current)
            Box(Modifier.padding(bottom = 8.dp).size(56.dp).semantics { contentDescription = currentDescription }) {
                preview?.let { source ->
                    AndroidView(factory = { viewContext -> ImageView(viewContext).apply {
                        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        setImageDrawable(source.constantState?.newDrawable(viewContext.resources)?.mutate() ?: source)
                    } }, update = { view ->
                        view.setImageDrawable(source.constantState?.newDrawable(view.resources)?.mutate() ?: source)
                    }, modifier = Modifier.fillMaxSize())
                }
            }
            ThemeRow(stringResource(R.string.pin_icon_builtin), "pin-icon-built-in", android.R.drawable.ic_menu_manage, onBuiltIn)
            ThemeRow(stringResource(R.string.pin_icon_gallery), "pin-icon-gallery", android.R.drawable.ic_menu_gallery, onGallery)
            Text(stringResource(R.string.pin_icon_gallery_scope), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            ThemeRow(stringResource(R.string.pin_icon_default), "pin-icon-default", onClick = onDefault)
            ThemeRow(stringResource(R.string.pin_icon_more), "pin-icon-more", onClick = onMore)
            if (packs == null) Text(stringResource(R.string.pin_icon_loading), Modifier.padding(16.dp))
            packs.orEmpty().forEach { pack -> ThemeRow(pack.label, "pin-icon-pack-${pack.packageName}") { onPack(pack.packageName) } }
        }
    }
}

@Composable
private fun ThemeRow(label: String, tag: String, icon: Int? = null, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag(tag).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center) {
                    val tint = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
                    AndroidView(factory = { context -> ImageView(context).apply {
                        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    } }, update = { view ->
                        view.setImageResource(icon)
                        view.imageTintList = ColorStateList.valueOf(tint)
                    }, modifier = Modifier.size(24.dp))
                }
            } else {
                Spacer(Modifier.size(40.dp))
            }
            Spacer(Modifier.width(16.dp))
            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun PinIconGridDialog(
    pack: String?,
    apps: List<LauncherApp>,
    onSelect: (String, Drawable) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val personalApps by produceState<List<LauncherApp>?>(null, pack, apps) {
        value = if (pack == null) withContext(Dispatchers.IO) { personalIconApps(context) } else emptyList()
    }
    val names by produceState<List<String>?>(if (pack == null) emptyList() else null, pack) {
        value = if (pack == null) emptyList() else withContext(Dispatchers.IO) { packIconNames(context, pack) }
    }
    PinIconScreen(if (pack == null) stringResource(R.string.pin_icon_builtin) else pack, onDismiss) {
        LazyVerticalGrid(columns = GridCells.Adaptive(72.dp), modifier = Modifier.fillMaxSize().testTag("pin-icon-grid"),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            if (pack == null) {
                item(span = { GridItemSpan(maxLineSpan) }) { GridHeading(stringResource(R.string.pin_icon_marshmallow)) }
                items(BUILT_IN_ICON_NAMES, key = { "builtin:$it" }) { name ->
                    val label = stringResource(builtInLabel(name))
                    IconChoice(label, "pin-icon-builtin-$name", { builtInIcon(context, name) }) { drawable ->
                        onSelect(PinIconOverride.BuiltIn(name).encode(), drawable)
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { GridHeading(stringResource(R.string.pin_icon_apps)) }
                if (personalApps == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.pin_icon_loading), Modifier.padding(24.dp)) }
                }
                items(personalApps.orEmpty(), key = { "app:${it.key.packageName}/${it.key.className}" }) { app ->
                    IconChoice(app.label, "pin-icon-app-${app.key.packageName}-${app.key.className}",
                        { personalActivityIcon(context, app.key.packageName, app.key.className) }) { drawable ->
                        onSelect(PinIconOverride.App(app.key.packageName, app.key.className).encode(), drawable)
                    }
                }
            } else if (names == null) {
                item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.pin_icon_loading), Modifier.padding(24.dp)) }
            } else if (names.isNullOrEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.pin_icon_empty), Modifier.padding(24.dp)) }
            } else {
                if (names!!.size == 25000) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(R.string.pin_icon_pack_limit), Modifier.padding(16.dp))
                }
                items(names.orEmpty(), key = { it }) { name ->
                    IconChoice(name, "pin-icon-pack-entry-$name", { packDrawable(context, pack, name) }) { drawable ->
                        onSelect(PinIconOverride.Pack(pack, name).encode(), drawable)
                    }
                }
            }
        }
    }
}

@Composable
private fun GridHeading(label: String) {
    Text(label, Modifier.fillMaxWidth().padding(start = 20.dp, top = 22.dp, bottom = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun IconChoice(label: String, tag: String, load: () -> Drawable?, onSelect: (Drawable) -> Unit) {
    val result by produceState<Pair<Boolean, Drawable?>>(false to null, tag) { value = true to withContext(Dispatchers.IO) { load() } }
    val drawable = result.second
    val unavailable = stringResource(R.string.pin_icon_unavailable)
    Box(Modifier.size(72.dp).testTag(tag).semantics { contentDescription = if (result.first && drawable == null) "$label, $unavailable" else label }
        .clickable(enabled = drawable != null, role = Role.Button) { drawable?.let(onSelect) }, contentAlignment = Alignment.Center) {
        if (result.first && drawable == null) {
            Text(unavailable, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
        drawable?.let { source ->
            AndroidView(factory = { context -> ImageView(context).apply {
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setImageDrawable(source.constantState?.newDrawable(context.resources) ?: source)
            } }, update = { view -> view.setImageDrawable(source.constantState?.newDrawable(view.resources) ?: source) },
                modifier = Modifier.size(56.dp))
        }
    }
}

@Composable
private fun PinIconScreen(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.settings_style_back)) }
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }
}

@Composable
internal fun PinIconCropDialog(
    bitmap: Bitmap?, zoom: Float, x: Float, y: Float,
    onZoom: (Float) -> Unit, onX: (Float) -> Unit, onY: (Float) -> Unit,
    onSave: () -> Unit, onCancel: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pin_icon_crop), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (bitmap == null) {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    Text(stringResource(R.string.pin_icon_loading))
                } else {
                    val description = stringResource(R.string.pin_icon_crop_preview)
                    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = description }.testTag("pin-icon-crop-preview")) {
                        val rect = pinIconCropRect(bitmap, zoom, x, y)
                        drawImage(bitmap.asImageBitmap(), srcOffset = IntOffset(rect.left, rect.top),
                            srcSize = IntSize(rect.width(), rect.height()), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    }
                    CropSlider(stringResource(R.string.pin_icon_crop_zoom), zoom, 1f..4f, onZoom)
                    CropSlider(stringResource(R.string.pin_icon_crop_horizontal), x, 0f..1f, onX)
                    CropSlider(stringResource(R.string.pin_icon_crop_vertical), y, 0f..1f, onY)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
                    Button(onClick = onSave, enabled = bitmap != null, modifier = Modifier.testTag("pin-icon-crop-save")) {
                        Text(stringResource(R.string.pin_icon_crop_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun CropSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(label)
    Slider(value = value, onValueChange = onChange, valueRange = range,
        modifier = Modifier.semantics { contentDescription = label })
}

private fun builtInLabel(name: String): Int = when (name) {
    "mail" -> R.string.pin_icon_mail
    "calculator" -> R.string.pin_icon_calculator
    "clock" -> R.string.pin_icon_clock
    "contacts" -> R.string.pin_icon_contacts
    "downloads" -> R.string.pin_icon_downloads
    "email" -> R.string.pin_icon_email
    "phone" -> R.string.pin_icon_phone
    "settings" -> R.string.pin_icon_settings
    "messages" -> R.string.pin_icon_messages
    else -> R.string.pin_icon_chat
}
