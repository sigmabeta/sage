package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.ui.composables.EmptyListIndicator
import net.sigmabeta.sage.ui.navscaffold.shellBarInsets
import net.sigmabeta.sage.ui.pagestrip.DecoderState

/**
 * A document that could not be opened: [message] over the whole page, with a Retry button below it
 * and, after that, the app's own [actions].
 *
 * The text and the buttons stay clear of the system's bars and the cutouts.
 *
 * The text comes from the app's string table. In a [ViewerDocumentStrip], put it in a
 * [ViewerPlaceholder].
 *
 * @param actionSink gets [ViewerAction.ScreenTapped] once for each tap on the page, which brings the app's
 *   bars back. The buttons don't send it.
 * @param showDebug shows the failure's details, as SAGE's error rows do.
 * @param retryOnPageTap also retries on a tap anywhere on the page. Turn it off when [actions] has a
 *   button: a tap aimed at it as the app's bars hide could land beside it.
 * @param controlsTakeFocus whether the controls can take the keyboard focus. Turn it off for a
 *   placeholder in a strip, which would lose the Turn keys to them.
 * @param actions more buttons after Retry. Each must use the [Modifier] it is given, which applies
 *   [controlsTakeFocus].
 */
@Composable
fun BoxScope.ViewerError(
    failed: DecoderState.Failed,
    message: String,
    retryLabel: String,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    showDebug: Boolean = false,
    retryOnPageTap: Boolean = true,
    controlsTakeFocus: Boolean = true,
    actions: @Composable RowScope.(Modifier) -> Unit = {},
) {
    val focus = Modifier.focusProperties { canFocus = controlsTakeFocus }
    // It consumes the tap, so a strip this is a placeholder in doesn't send it again.
    val pageTap = Modifier.clickable {
        actionSink.sendAction(ViewerAction.ScreenTapped)
        if (retryOnPageTap) failed.retry()
    }
    val system = WindowInsets.safeDrawing.exclude(shellBarInsets()).asPaddingValues()
    EmptyListIndicator(
        model = ErrorStateListModel(
            failedOperationName = OPERATION_OPEN_DOCUMENT,
            errorString = message,
            error = failed.cause,
        ),
        modifier = modifier.fillMaxSize().then(focus).then(pageTap).padding(system),
        showDebug = showDebug,
        onBlack = true,
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(system)
            .padding(bottom = 32.dp),
    ) {
        Button(onClick = failed.retry, modifier = focus) { Text(retryLabel) }
        actions(focus)
    }
}

private const val OPERATION_OPEN_DOCUMENT = "viewer.openDocument"
