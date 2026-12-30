package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.HorizontalScrollerListModel

@Composable
@Suppress("MagicNumber")
fun HorizontalScroller(
    model: HorizontalScrollerListModel,
    actionSink: ActionSink,
    showDebug: Boolean,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val items = model.scrollingItems
    val keys = remember(items) { items.map { it.dataId } }
    val listState = rememberLazyListState()
    val prependState = remember(listState) { listState.asPrependState() }
    KeepStartOnPrepend(prependState, keys)

    LazyRow(
        state = listState,
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .listItemDebugOverlay("HorizontalScroller")
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        items(
            items = items,
            key = { it.dataId },
            contentType = { it::class.simpleName },
        ) {
            it.Content(
                sink = actionSink,
                debug = showDebug,
                mod = animatedRowModifier(listState, it.dataId),
                pad = PaddingValues()
            )
        }
    }
}
