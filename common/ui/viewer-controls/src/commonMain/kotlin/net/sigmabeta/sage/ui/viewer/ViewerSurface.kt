package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.navscaffold.clearOfSystemBars
import net.sigmabeta.sage.ui.pagestrip.TurnDirection

/**
 * The viewer's black, full-size background, with its keys. Put a [ViewerPageStrip], a
 * [ViewerDocumentStrip] or a [ViewerError] in it, and anything the app draws over them.
 *
 * [content] has what the bars leave free, the shell's and the system's. Its edges follow them as they slide in and
 * out, and with no bars it has the whole window. The strips resize their Pages along with it.
 *
 * A strip's decoder must supply its own paper. SAGE's PDF decoders leave the paper of a typeset Page
 * transparent, so without it black ink is drawn on this black: wrap them with `PagePaperDecoder` or
 * `PagePaperSource` from `:common:ui:page-paper`.
 *
 * The Turn keys (Left/Right and PageUp/PageDown, which page-turning pedals send) reach [actionSink] as
 * [ViewerAction.TurnKeyPressed] and go on to the strip, which Turns. Back and Escape are sent as
 * [SageAction.DeviceBack].
 */
@Composable
fun ViewerSurface(
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .viewerKeys(actionSink)
            .background(Color.Black)
            .clearOfSystemBars(),
        content = content,
    )
}

private fun Modifier.viewerKeys(actionSink: ActionSink) = this
    .onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.DirectionLeft, Key.PageUp -> TurnDirection.BACKWARD
            Key.DirectionRight, Key.PageDown -> TurnDirection.FORWARD
            else -> null
        }
        if (direction != null && event.type == KeyEventType.KeyDown) {
            actionSink.sendAction(ViewerAction.TurnKeyPressed(direction))
        }
        false
    }
    .onKeyEvent { event ->
        val isBack = event.key == Key.Back || event.key == Key.Escape
        if (isBack && event.type == KeyEventType.KeyDown) actionSink.sendAction(SageAction.DeviceBack)
        isBack
    }
