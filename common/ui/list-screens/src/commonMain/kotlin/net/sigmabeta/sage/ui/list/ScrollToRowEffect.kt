package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.flow.first
import net.sigmabeta.sage.list.ListScrollRequest

/**
 * The slice of a lazy-scroll state that [ScrollToRowEffect] needs, so one effect drives
 * [LazyListState], [LazyGridState] and [LazyStaggeredGridState].
 */
internal interface ScrollToRowLazyState {
    /** True while a user or animated scroll is in progress. */
    val isScrollInProgress: Boolean

    /** True when the row with [key] is laid out wholly inside the viewport. */
    fun isWhollyVisible(key: Any): Boolean

    /** True when the row with [key] is laid out (composed and placed). */
    fun isLaidOut(key: Any): Boolean

    /** Puts the row at [index] at the top of the viewport on the next measure. */
    fun requestScrollToItem(index: Int)
}

internal fun LazyListState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override fun isWhollyVisible(key: Any): Boolean {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        return item.offset >= info.viewportStartOffset &&
            item.offset + item.size <= info.viewportEndOffset
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)
}

internal fun LazyGridState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override fun isWhollyVisible(key: Any): Boolean {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        return item.offset.y >= info.viewportStartOffset &&
            item.offset.y + item.size.height <= info.viewportEndOffset
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)
}

internal fun LazyStaggeredGridState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override fun isWhollyVisible(key: Any): Boolean {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        return item.offset.y >= info.viewportStartOffset &&
            item.offset.y + item.size.height <= info.viewportEndOffset
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)
}

/** A row waiting to take keyboard focus once its lazy layout has composed it. */
@Stable
internal class RowFocusState {
    private var target by mutableStateOf<RowFocusTarget?>(null)

    /** The row to focus next, or null when no focus request is waiting. */
    val pending: RowFocusTarget?
        get() = target

    /** Marks [dataId] for focus in its row's modifier. */
    fun begin(dataId: Long) {
        target = RowFocusTarget(dataId, FocusRequester())
    }

    /** The modifier for the row with [dataId]: a focus requester while it is the focus target. */
    fun modifierFor(dataId: Long): Modifier {
        val current = target ?: return Modifier
        return if (current.dataId == dataId) Modifier.focusRequester(current.requester) else Modifier
    }

    /** Clears [target] once focus has been requested. */
    fun clear(target: RowFocusTarget) {
        if (this.target === target) this.target = null
    }
}

internal class RowFocusTarget(val dataId: Long, val requester: FocusRequester)

/**
 * Carries out [request] over a lazy list or grid: scrolls its row to the top of the viewport (in a
 * grid, the row is the lazy item with that key), focuses the row's own focusable when [request]
 * asks, and reports the request handled through [onHandled] exactly once.
 *
 * A request waits while its row is not in [keys] (for example while rows load), and is dropped
 * when the user starts scrolling while it waits. It runs in a [SideEffect] before the next
 * measure, so a request arriving with a restored scroll position wins before that position is
 * drawn. [items][keys] must be the keys of the rows the lazy layout really lays out.
 */
@Composable
@NonRestartableComposable
internal fun ScrollToRowEffect(
    scrollState: ScrollToRowLazyState,
    keys: List<Any>,
    request: ListScrollRequest?,
    focusState: RowFocusState,
    onHandled: (ListScrollRequest) -> Unit,
) {
    var handledId by rememberSaveable(scrollState) { mutableStateOf<String?>(null) }
    val currentHandled by rememberUpdatedState(onHandled)
    val currentRequest by rememberUpdatedState(request)

    SideEffect {
        val pending = request ?: return@SideEffect
        if (pending.handled || pending.id == handledId) return@SideEffect
        if (scrollState.isScrollInProgress) {
            finish(pending, handledId = handledId, onHandled = currentHandled) { handledId = it }
            return@SideEffect
        }
        val index = keys.indexOf(pending.dataId)
        if (index < 0) return@SideEffect
        if (!pending.onlyIfHidden || !scrollState.isWhollyVisible(pending.dataId)) {
            scrollState.requestScrollToItem(index)
        }
        if (pending.focus) focusState.begin(pending.dataId)
        pending.handled = true
        handledId = pending.id
        currentHandled(pending)
    }

    LaunchedEffect(scrollState, request) {
        val pending = request ?: return@LaunchedEffect
        if (pending.handled || pending.id == handledId) return@LaunchedEffect
        val outcome = snapshotFlow {
            when {
                pending.handled || pending.id == handledId -> ScrollWaitOutcome.DONE
                scrollState.isScrollInProgress -> ScrollWaitOutcome.CANCELLED
                else -> ScrollWaitOutcome.WAITING
            }
        }.first { it != ScrollWaitOutcome.WAITING }
        if (outcome == ScrollWaitOutcome.CANCELLED && currentRequest === pending && !pending.handled) {
            finish(pending, handledId = handledId, onHandled = currentHandled) { handledId = it }
        }
    }

    val focusTarget = focusState.pending
    LaunchedEffect(focusTarget) {
        val target = focusTarget ?: return@LaunchedEffect
        snapshotFlow { scrollState.isLaidOut(target.dataId) }.first { it }
        target.requester.requestFocus()
        focusState.clear(target)
    }
}

private inline fun finish(
    request: ListScrollRequest,
    handledId: String?,
    onHandled: (ListScrollRequest) -> Unit,
    setHandledId: (String) -> Unit,
) {
    if (request.handled || request.id == handledId) return
    request.handled = true
    setHandledId(request.id)
    onHandled(request)
}

private enum class ScrollWaitOutcome {
    WAITING,
    DONE,
    CANCELLED,
}
