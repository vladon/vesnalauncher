package dev.vladon.vesna.launcher.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.settings.PageTarget

@Composable
internal fun JumpPageChooser(onDismiss: () -> Unit, onSelect: (PageTarget) -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { VesnaApplication.graph(context).workspaceRepository }
    var pages by remember { mutableStateOf<List<PageTarget>?>(null) }
    LaunchedEffect(repository) { pages = repository.jumpPageChoices() }
    JumpPageList(pages, onDismiss, onSelect)
}

@Composable
internal fun JumpPageList(pages: List<PageTarget>?, onDismiss: () -> Unit, onSelect: (PageTarget) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(0.87f), shape = RoundedCornerShape(2.dp), color = Color.White, shadowElevation = 8.dp) {
            val choices = pages
            if (choices == null) {
                CircularProgressIndicator(Modifier.padding(24.dp))
            } else {
                Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    choices.forEachIndexed { index, target ->
                        Text(
                            text = stringResource(R.string.jump_page_number, index + 1),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
                                .clickable(role = Role.Button) { onSelect(target) }
                                .padding(horizontal = 24.dp, vertical = 20.dp),
                            color = Color(0xFF616161), fontSize = 16.sp,
                        )
                    }
                }
            }
        }
    }
}
