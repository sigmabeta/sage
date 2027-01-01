package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.AdaptiveLayout
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.list.adaptiveLayoutFor

/**
 * Renders [state] as a [ListScreen] or a [GridScreen], whichever [adaptiveLayoutFor] picks for the
 * state's column type at [widthClass]. Zero or one column is a list.
 *
 * The chosen screen gets exactly the arguments passed here. Lifecycle effects, window measurement
 * and insets stay with the caller: pass the class from whatever width the app measures (see
 * [currentWindowWidthClass]).
 */
@Composable
fun AdaptiveListScreen(
    state: ListStateActual,
    actionSink: ActionSink,
    showDebug: Boolean,
    widthClass: WidthClass,
    sideMargin: Dp,
    modifier: Modifier,
    scrollRequest: ListScrollRequest? = null,
    onScrollRequestHandled: (ListScrollRequest) -> Unit = {},
    scrollPosition: ListScrollPosition? = null,
    itemContent: @Composable (
        model: ListModel,
        sink: ActionSink,
        debug: Boolean,
        modifier: Modifier,
        padding: PaddingValues,
    ) -> Unit,
) {
    val handledId = rememberSaveable { mutableStateOf<String?>(null) }
    CompositionLocalProvider(LocalScrollRequestHandledId provides handledId) {
        when (val layout = adaptiveLayoutFor(state.columnType, widthClass)) {
            AdaptiveLayout.List -> ListScreen(
                state = state,
                actionSink = actionSink,
                showDebug = showDebug,
                sideMargin = sideMargin,
                modifier = modifier,
                scrollRequest = scrollRequest,
                onScrollRequestHandled = onScrollRequestHandled,
                scrollPosition = scrollPosition,
                itemContent = itemContent,
            )

            is AdaptiveLayout.Grid -> GridScreen(
                state = state,
                actionSink = actionSink,
                showDebug = showDebug,
                numberOfColumns = layout.columns,
                staggered = layout.staggered,
                allowHorizScroller = layout.allowHorizScroller,
                sideMargin = sideMargin,
                modifier = modifier,
                scrollRequest = scrollRequest,
                onScrollRequestHandled = onScrollRequestHandled,
                scrollPosition = scrollPosition,
                itemContent = itemContent,
            )
        }
    }
}
