package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.flow.first
import net.sigmabeta.sage.list.ListScrollRequest

/**
 * The slice of a lazy-scroll state that [ScrollToRowEffect] needs, so one effect drives
 * [LazyListState], [LazyGridState] and [LazyStaggeredGridState].
 */
internal interface ScrollToRowLazyState {
    /** True while a user or animated scroll is in progress. */
    val isScrollInProgress: Boolean

    /**
     * True when the row with [key] is laid out wholly inside the viewport's content area, leaving
     * out the before and after content padding (system bars and floating overlays).
     */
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
        val start = info.viewportStartOffset + info.beforeContentPadding
        val end = info.viewportEndOffset - info.afterContentPadding
        return item.offset >= start && item.offset + item.size <= end
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)
}

internal fun LazyGridState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override fun isWhollyVisible(key: Any): Boolean {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        val start = info.viewportStartOffset + info.beforeContentPadding
        val end = info.viewportEndOffset - info.afterContentPadding
        return item.offset.y >= start && item.offset.y + item.size.height <= end
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)
}

internal fun LazyStaggeredGridState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override fun isWhollyVisible(key: Any): Boolean {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        val start = info.viewportStartOffset + info.beforeContentPadding
        val end = info.viewportEndOffset - info.afterContentPadding
        return item.offset.y >= start && item.offset.y + item.size.height <= end
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)
}

/** Counts layouts of a lazy container with the rows its composition currently supplies. */
@Stable
internal class LayoutPassState {
    /** Plain generation for reading during composition; never read as snapshot state there. */
    var generation: Int = 0
        private set

    private val revision = mutableStateOf(0)

    /** The measured generation as snapshot state, for coroutine flows to observe. */
    fun snapshotGeneration(): Int = revision.value

    /** Records that the lazy container was measured with its current rows. */
    fun onMeasured() {
        generation += 1
        revision.value = generation
    }
}

/**
 * Counts times a scroll request moved a lazy screen, so `PaginationEffects` can disarm an anchor
 * that no longer describes where the reader is.
 */
@Stable
internal class ScrollRequestSignal {
    var moves: Int = 0
        private set

    fun onMoved() {
        moves += 1
    }
}

/** The handled request id, hoisted above [AdaptiveListScreen]'s list/grid switch when provided. */
internal val LocalScrollRequestHandledId = staticCompositionLocalOf<MutableState<String?>?> { null }

/**
 * Wraps a lazy container so [LayoutPassState.onMeasured] runs after its child measured with the
 * current rows. The measure block runs for every measure, even when the result is unchanged.
 */
internal fun Modifier.trackLayoutPasses(layoutPasses: LayoutPassState): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layoutPasses.onMeasured()
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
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
 * A request without `onlyIfHidden` runs in a [SideEffect] before the next measure, so it wins over
 * a restored scroll position on the first layout. A request with `onlyIfHidden` waits until the
 * lazy layout has been measured with the current rows, then leaves a wholly visible row alone or
 * scrolls a hidden one to the top. A request waits while its row is not in [keys] (for example
 * while rows load), and is dropped when the user starts scrolling while it waits. The caller should
 * drop the request from its state in [onHandled]; until it does, the saved handled id stops the
 * request running again on recomposition, when restored with kept state, and when
 * [AdaptiveListScreen] switches between list and grid. If the caller keeps the request and shows
 * the screen again without kept state, the request can run again. [keys] must be the keys of the
 * rows the lazy layout really lays out.
 */
@Composable
@NonRestartableComposable
@Suppress("LongMethod", "ReturnCount")
internal fun ScrollToRowEffect(
    scrollState: ScrollToRowLazyState,
    keys: List<Any>,
    request: ListScrollRequest?,
    focusState: RowFocusState,
    layoutPasses: LayoutPassState,
    requestSignal: ScrollRequestSignal?,
    onHandled: (ListScrollRequest) -> Unit,
    onCarriedOut: () -> Unit = {},
) {
    val providedHandled = LocalScrollRequestHandledId.current
    val ownedHandled = rememberSaveable(scrollState) { mutableStateOf<String?>(null) }
    val handledIdState = providedHandled ?: ownedHandled
    val keysGeneration = remember(keys) { layoutPasses.generation }
    val currentKeys by rememberUpdatedState(keys)
    val currentKeysGeneration by rememberUpdatedState(keysGeneration)
    val currentHandled by rememberUpdatedState(onHandled)
    val currentRequest by rememberUpdatedState(request)

    fun markHandled(pending: ListScrollRequest) {
        if (pending.id == handledIdState.value) return
        handledIdState.value = pending.id
        currentHandled(pending)
    }

    fun carryOut(pending: ListScrollRequest, index: Int) {
        if (pending.id == handledIdState.value) return
        if (scrollState.isScrollInProgress) {
            markHandled(pending)
            return
        }
        if (!pending.onlyIfHidden || !scrollState.isWhollyVisible(pending.dataId)) {
            scrollState.requestScrollToItem(index)
            requestSignal?.onMoved()
        }
        if (pending.focus) focusState.begin(pending.dataId)
        onCarriedOut()
        markHandled(pending)
    }

    SideEffect {
        val pending = request ?: return@SideEffect
        if (pending.id == handledIdState.value) return@SideEffect
        val index = keys.indexOf(pending.dataId)
        if (index < 0) return@SideEffect
        if (pending.onlyIfHidden && layoutPasses.generation <= keysGeneration) return@SideEffect
        carryOut(pending, index)
    }

    LaunchedEffect(scrollState, request) {
        val pending = request ?: return@LaunchedEffect
        if (pending.id == handledIdState.value) return@LaunchedEffect
        val outcome = snapshotFlow {
            when {
                pending.id == handledIdState.value -> ScrollWaitOutcome.DONE

                scrollState.isScrollInProgress -> ScrollWaitOutcome.CANCELLED

                pending.onlyIfHidden &&
                    layoutPasses.snapshotGeneration() > currentKeysGeneration &&
                    currentKeys.contains(pending.dataId) -> ScrollWaitOutcome.READY

                else -> ScrollWaitOutcome.WAITING
            }
        }.first { it != ScrollWaitOutcome.WAITING }
        when (outcome) {
            ScrollWaitOutcome.CANCELLED -> markHandled(pending)

            ScrollWaitOutcome.READY -> {
                val index = currentKeys.indexOf(pending.dataId)
                if (currentRequest === pending && pending.id != handledIdState.value && index >= 0) {
                    carryOut(pending, index)
                }
            }

            ScrollWaitOutcome.DONE, ScrollWaitOutcome.WAITING -> Unit
        }
    }

    val focusTarget = focusState.pending
    LaunchedEffect(focusTarget) {
        val target = focusTarget ?: return@LaunchedEffect
        val outcome = snapshotFlow {
            when {
                !currentKeys.contains(target.dataId) -> FocusOutcome.GONE
                scrollState.isLaidOut(target.dataId) -> FocusOutcome.READY
                else -> FocusOutcome.WAITING
            }
        }.first { it != FocusOutcome.WAITING }
        if (outcome == FocusOutcome.READY) {
            repeat(FOCUS_ATTEMPTS) { attempt ->
                val stillWanted = focusState.pending === target &&
                    currentKeys.contains(target.dataId) &&
                    scrollState.isLaidOut(target.dataId) &&
                    !scrollState.isScrollInProgress
                if (!stillWanted || target.requester.requestFocus()) {
                    focusState.clear(target)
                    return@LaunchedEffect
                }
                if (attempt < FOCUS_ATTEMPTS - 1) withFrameNanos { }
            }
        }
        focusState.clear(target)
    }
}

/** Focus attempts for a row, one per frame, before giving up on a row with no focusable of its own. */
private const val FOCUS_ATTEMPTS = 3

private enum class ScrollWaitOutcome {
    WAITING,
    DONE,
    CANCELLED,
    READY,
}

private enum class FocusOutcome {
    WAITING,
    READY,
    GONE,
}
