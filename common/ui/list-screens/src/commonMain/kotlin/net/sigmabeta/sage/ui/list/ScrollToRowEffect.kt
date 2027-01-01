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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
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
     * The viewport's height less the before and after content padding (system bars and floating
     * overlays): the part where a row counts as visible.
     */
    val contentHeight: Int

    /**
     * How far to scroll, positive towards the end, to show the whole row with [key] inside the content
     * area; see [shortestScroll]. Null when no part of the row is in the viewport.
     */
    fun distanceToShow(key: Any): Int?

    /** True when the row with [key] is laid out (composed and placed). */
    fun isLaidOut(key: Any): Boolean

    /** Puts the row at [index] at the top of the viewport on the next measure. */
    fun requestScrollToItem(index: Int)

    /** Scrolls by [distance] now, measuring if it has to: never call it while composing or measuring. */
    fun scrollBy(distance: Int)
}

/**
 * The shortest scroll that shows the whole row from [start] to [end] between [contentStart] and
 * [contentEnd]: zero when it is whole, else the distance to the edge that cuts it off. A row that is
 * taller than that space goes to its top.
 */
internal fun shortestScroll(start: Int, end: Int, contentStart: Int, contentEnd: Int): Int = when {
    start < contentStart || end - start > contentEnd - contentStart -> start - contentStart
    end > contentEnd -> end - contentEnd
    else -> 0
}

internal fun LazyListState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override val contentHeight
        get() = with(layoutInfo) {
            viewportEndOffset - afterContentPadding - viewportStartOffset - beforeContentPadding
        }

    override fun distanceToShow(key: Any): Int? {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return null
        val start = item.offset
        val end = start + item.size
        val contentStart = info.viewportStartOffset + info.beforeContentPadding
        return shortestScroll(start, end, contentStart, contentStart + contentHeight)
            .takeIf { end > info.viewportStartOffset && start < info.viewportEndOffset }
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)

    override fun scrollBy(distance: Int) {
        dispatchRawDelta(distance.toFloat())
    }
}

internal fun LazyGridState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override val contentHeight
        get() = with(layoutInfo) {
            viewportEndOffset - afterContentPadding - viewportStartOffset - beforeContentPadding
        }

    override fun distanceToShow(key: Any): Int? {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return null
        val start = item.offset.y
        val end = start + item.size.height
        val contentStart = info.viewportStartOffset + info.beforeContentPadding
        return shortestScroll(start, end, contentStart, contentStart + contentHeight)
            .takeIf { end > info.viewportStartOffset && start < info.viewportEndOffset }
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)

    override fun scrollBy(distance: Int) {
        dispatchRawDelta(distance.toFloat())
    }
}

internal fun LazyStaggeredGridState.asScrollToRowState(): ScrollToRowLazyState = object : ScrollToRowLazyState {
    override val isScrollInProgress get() = this@asScrollToRowState.isScrollInProgress

    override val contentHeight
        get() = with(layoutInfo) {
            viewportEndOffset - afterContentPadding - viewportStartOffset - beforeContentPadding
        }

    override fun distanceToShow(key: Any): Int? {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return null
        val start = item.offset.y
        val end = start + item.size.height
        val contentStart = info.viewportStartOffset + info.beforeContentPadding
        return shortestScroll(start, end, contentStart, contentStart + contentHeight)
            .takeIf { end > info.viewportStartOffset && start < info.viewportEndOffset }
    }

    override fun isLaidOut(key: Any): Boolean = layoutInfo.visibleItemsInfo.any { it.key == key }

    override fun requestScrollToItem(index: Int) = this@asScrollToRowState.requestScrollToItem(index, 0)

    override fun scrollBy(distance: Int) {
        dispatchRawDelta(distance.toFloat())
    }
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

    /**
     * Marks [dataId] for focus in its row's modifier. With a [contentHeight], taking the focus does not
     * scroll a row taller than that (see [keepTallRowInPlace]).
     */
    fun begin(dataId: Long, contentHeight: Int? = null) {
        target = RowFocusTarget(dataId, FocusRequester(), contentHeight)
    }

    /** The modifier for the row with [dataId]: a focus requester while it is the focus target. */
    fun modifierFor(dataId: Long): Modifier {
        val current = target?.takeIf { it.dataId == dataId } ?: return Modifier
        val placed = current.contentHeight?.let { Modifier.keepTallRowInPlace(it) } ?: Modifier
        return placed.focusRequester(current.requester)
    }

    /** Clears [target] once focus has been requested. */
    fun clear(target: RowFocusTarget) {
        if (this.target === target) this.target = null
    }
}

internal class RowFocusTarget(val dataId: Long, val requester: FocusRequester, val contentHeight: Int?)

/**
 * Keeps the list still when something inside that is taller than [contentHeight] asks to be brought into
 * view, as Compose does for whatever takes the focus. It would scroll such a row on, out of the content
 * padding. Anything smaller is brought into view as usual.
 */
private fun Modifier.keepTallRowInPlace(contentHeight: Int): Modifier = this then TallRowElement(contentHeight)

private data class TallRowElement(private val contentHeight: Int) : ModifierNodeElement<TallRowNode>() {
    override fun create() = TallRowNode(contentHeight)

    override fun update(node: TallRowNode) {
        node.contentHeight = contentHeight
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "keepTallRowInPlace"
    }
}

private class TallRowNode(var contentHeight: Int) :
    Modifier.Node(),
    BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val isTall = boundsProvider()?.let { it.height > contentHeight } ?: false
        if (isTall) return
        bringIntoView {
            boundsProvider()?.takeIf { isAttached && childCoordinates.isAttached }?.let { bounds ->
                bounds.translate(requireLayoutCoordinates().localPositionOf(childCoordinates, Offset.Zero))
            }
        }
    }
}

/**
 * Carries out [request] over a lazy list or grid: scrolls its row to the top of the viewport (in a
 * grid, the row is the lazy item with that key), focuses the row's own focusable when [request]
 * asks, and reports the request handled through [onHandled] exactly once.
 *
 * A request without `onlyIfHidden` runs in a [SideEffect] before the next measure, so it wins over
 * a restored scroll position on the first layout. A request with `onlyIfHidden` waits until the
 * lazy layout has been measured with the current rows, and for the frame after that, so that it
 * never scrolls inside a measure. Then it moves the list only as far as needed:
 * not at all for a wholly visible row, by the shortest distance for one the viewport or its content
 * padding cuts off (see [shortestScroll]), and to the top for one out of view. It scrolls before it
 * asks for the focus, so Compose finds the focused row in view and does not scroll again. A request
 * waits while its row is not in [keys] (for example while rows load), and is dropped when the user
 * starts scrolling while it waits. The caller should drop the request from its state in
 * [onHandled]; until it does, the saved handled id stops the request running again on
 * recomposition, when restored with kept state, and when [AdaptiveListScreen] switches between list
 * and grid. If the caller keeps the request and shows the screen again without kept state, the
 * request can run again. [keys] must be the keys of the rows the lazy layout really lays out.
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
        val distance = if (pending.onlyIfHidden) scrollState.distanceToShow(pending.dataId) else null
        when (distance) {
            null -> scrollState.requestScrollToItem(index)
            0 -> Unit
            else -> scrollState.scrollBy(distance)
        }
        if (distance != 0) requestSignal?.onMoved()
        if (pending.focus) {
            focusState.begin(pending.dataId, scrollState.contentHeight.takeIf { pending.onlyIfHidden })
        }
        onCarriedOut()
        markHandled(pending)
    }

    SideEffect {
        val pending = request ?: return@SideEffect
        // `onlyIfHidden` needs a finished layout, and may scroll at once: the effect below waits for one.
        if (pending.onlyIfHidden || pending.id == handledIdState.value) return@SideEffect
        val index = keys.indexOf(pending.dataId)
        if (index < 0) return@SideEffect
        carryOut(pending, index)
    }

    fun outcomeOf(pending: ListScrollRequest): ScrollWaitOutcome = when {
        pending.id == handledIdState.value -> ScrollWaitOutcome.DONE

        scrollState.isScrollInProgress -> ScrollWaitOutcome.CANCELLED

        pending.onlyIfHidden &&
            layoutPasses.snapshotGeneration() > currentKeysGeneration &&
            currentKeys.contains(pending.dataId) -> ScrollWaitOutcome.READY

        else -> ScrollWaitOutcome.WAITING
    }

    LaunchedEffect(scrollState, request) {
        val pending = request ?: return@LaunchedEffect
        if (pending.id == handledIdState.value) return@LaunchedEffect
        var outcome: ScrollWaitOutcome
        do {
            outcome = snapshotFlow { outcomeOf(pending) }.first { it != ScrollWaitOutcome.WAITING }
            if (outcome == ScrollWaitOutcome.READY) {
                // The measure that made it ready may still be running, when the dispatcher resumes this in
                // place. A frame starts outside any measure, with that layout finished; look again there.
                withFrameNanos { }
                outcome = outcomeOf(pending)
            }
        } while (outcome == ScrollWaitOutcome.WAITING)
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
                    // The focused row asks to be brought into view after this; its modifier answers.
                    if (target.contentHeight != null) withFrameNanos { }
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
