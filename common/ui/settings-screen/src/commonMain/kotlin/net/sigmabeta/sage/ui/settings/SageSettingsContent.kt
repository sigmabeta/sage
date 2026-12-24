package net.sigmabeta.sage.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.Content
import net.sigmabeta.sage.ui.list.AdaptiveListScreen
import net.sigmabeta.sage.ui.list.currentWindowWidthClass
import net.sigmabeta.sage.ui.navscaffold.SCREEN_SIDE_MARGIN

/**
 * The shared settings screen's content host: renders [state] as a single full-width column through
 * [AdaptiveListScreen], with each row capped at 640 dp and centred on wider windows.
 *
 * This host draws only. The app's screen wraps it with its shell title report, lifecycle and event
 * collection (snackbars and [SageSettingsEvent.OpenComponentLibrary]) and renderer setup.
 */
@Composable
fun SageSettingsContent(
    state: ListStateActual,
    actionSink: ActionSink,
    widthClass: WidthClass = currentWindowWidthClass(),
    modifier: Modifier = Modifier,
    sideMargin: Dp = SCREEN_SIDE_MARGIN,
) {
    AdaptiveListScreen(
        state = state,
        actionSink = actionSink,
        showDebug = false,
        widthClass = widthClass,
        sideMargin = sideMargin,
        modifier = modifier,
    ) { model, sink, debug, rowModifier, padding ->
        Box(
            modifier = rowModifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = MaxRowWidth)
                    .fillMaxWidth(),
            ) {
                model.Content(
                    sink = sink,
                    debug = debug,
                    mod = Modifier,
                    pad = padding,
                )
            }
        }
    }
}

private val MaxRowWidth = 640.dp
