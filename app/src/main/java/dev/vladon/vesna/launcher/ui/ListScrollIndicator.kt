package dev.vladon.vesna.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun ListScrollIndicator(
    state: LazyListState,
    thumb: Color,
    modifier: Modifier,
    track: Color = Color.Unspecified,
    thumbHeight: Dp? = null,
) {
    Canvas(modifier) {
        val indicator = state.scrollIndicatorState ?: return@Canvas
        val content = indicator.contentSize
        val viewport = indicator.viewportSize
        val offset = indicator.scrollOffset
        if (content == Int.MAX_VALUE || viewport == Int.MAX_VALUE || offset == Int.MAX_VALUE ||
            content <= viewport || size.height <= 0f
        ) return@Canvas
        val height = thumbHeight?.toPx()?.coerceAtMost(size.height)
            ?: (size.height * viewport / content).coerceIn(48.dp.toPx().coerceAtMost(size.height), size.height)
        val progress = (offset.toFloat() / (content - viewport)).coerceIn(0f, 1f)
        if (track != Color.Unspecified) drawRect(track)
        drawRoundRect(thumb, Offset(0f, (size.height - height) * progress), Size(size.width, height), CornerRadius(size.width / 2))
    }
}
