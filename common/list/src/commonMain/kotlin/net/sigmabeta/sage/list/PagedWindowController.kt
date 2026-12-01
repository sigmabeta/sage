package net.sigmabeta.sage.list

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.lceOf

/**
 * Owns the paging of one list or grid: opens a window at an offset and grows it in both directions,
 * one page at a time, as [PaginationType.Standard] describes.
 *
 * - **One request at a time.** A trigger that arrives while any page is in flight, in either
 *   direction, is dropped. [open] replaces the request in flight, whose result is then ignored.
 * - **Distinct rows.** A row whose id is already in the window is dropped: an append keeps the copy
 *   on screen, a prepend keeps the newly fetched one.
 * - **Failure keeps rows.** When a later page fails, throws, or is not a result, the rows stay, its
 *   loading flag clears, and the next trigger requests the same page again. A failed first page
 *   becomes the content. Cancelling [scope] is never reported as an error.
 * - **End of content.** A page shorter than requested, or empty, ends paging in that direction.
 *   An appended page with no new rows ends it too, so a source that ignores the offset cannot be
 *   paged forever. A prepended one does not, since paging up always ends at zero.
 *
 * Offsets follow the rows fetched rather than the rows kept, so duplicates never make a page repeat.
 * `offset + limit` never exceeds [Int.MAX_VALUE].
 *
 * **Threading.** Every member may be called from any thread, concurrently: each change is one atomic
 * swap of an immutable value. No dispatcher is assumed. Requests run in [scope]'s context, as does
 * the merging of their rows, so [fetch] moves its own blocking work off the main thread.
 *
 * @param scope owns the requests; normally the screen's ViewModel scope.
 * @param operationName names the loading state, and the error when [fetch] throws.
 * @param pageSize rows per page; match the state's [PaginationType.Paginating.pageSize].
 * @param idOf the row's stable domain id.
 * @param fetch loads up to `limit` rows from `offset`, as [LCE.Content] or [LCE.Error].
 */
class PagedWindowController<T>(
    private val scope: CoroutineScope,
    private val operationName: String,
    private val pageSize: Int,
    private val idOf: (T) -> Any,
    private val fetch: suspend (offset: Int, limit: Int) -> LCE<List<T>>,
) {
    init {
        require(pageSize > 0) { "pageSize must be positive, was $pageSize" }
    }

    private val state = MutableStateFlow(State<T>(PagedWindow(), request = null))

    /** The current window. */
    val window: PagedWindow<T> get() = state.value.window

    /** The current window, then each change. Conflated; never completes. */
    val windows: Flow<PagedWindow<T>> = state.map { it.window }.distinctUntilChanged()

    /**
     * Opens the window at [offset], discarding everything loaded and any request in flight. Call it
     * again to refresh, or to retry a failed first page. [offset] is clamped to the valid range.
     */
    fun open(offset: Int = 0) {
        val start = offset.coerceIn(0, Int.MAX_VALUE - pageSize)
        submit {
            State(
                window = PagedWindow(content = LCE.Loading(operationName), start = start),
                request = newRequest(Direction.Initial, start, pageSize),
            )
        }
    }

    /** [open]s the window at a zero-based page, clamped to the first and last pages an [Int] can address. */
    fun openPage(pageNumber: Long) {
        val lastPage = Int.MAX_VALUE / pageSize - 1L
        open(pageNumber.coerceIn(0L, lastPage).toInt() * pageSize)
    }

    /** Requests the page below the window, if there may be one and nothing is in flight. */
    fun loadMore() = submit { current ->
        val window = current.window
        if (!current.canRequestPage() || !window.hasMoreAfter) return@submit null

        State(
            window = window.copy(loadingMore = true),
            request = newRequest(Direction.Append, window.end, pageSize),
        )
    }

    /** Requests the page above the window, if there may be one and nothing is in flight. */
    fun loadPrevious() = submit { current ->
        val window = current.window
        if (!current.canRequestPage() || !window.hasMoreBefore) return@submit null

        val newStart = (window.start - pageSize).coerceAtLeast(0)
        State(
            window = window.copy(loadingPrevious = true),
            request = newRequest(Direction.Prepend, newStart, window.start - newStart),
        )
    }

    /**
     * Handles the actions every paged screen shares, and returns whether [action] was one:
     * [SageAction.InitNoArgs], [SageAction.InitWithPageNumber], [SageAction.LoadMoreRequested] and
     * [SageAction.LoadPreviousRequested].
     */
    fun handleAction(action: SageAction): Boolean {
        when (action) {
            SageAction.InitNoArgs -> open()
            is SageAction.InitWithPageNumber -> openPage(action.pageNumber)
            SageAction.LoadMoreRequested -> loadMore()
            SageAction.LoadPreviousRequested -> loadPrevious()
            else -> return false
        }
        return true
    }

    /** Swaps in the state [next] returns and starts its request; null leaves everything alone. */
    private inline fun submit(next: (State<T>) -> State<T>?) {
        while (true) {
            val current = state.value
            val submitted = next(current) ?: return
            val request = checkNotNull(submitted.request)
            if (state.compareAndSet(current, submitted)) {
                current.request?.job?.cancel()
                // However the request ends, an Error or cancellation included, its loading flag clears.
                request.job.invokeOnCompletion { cause -> settle(request, failureOf(cause)) }
                request.job.start()
                return
            }
            request.job.cancel()
        }
    }

    private fun newRequest(direction: Direction, offset: Int, limit: Int): Request {
        val request = Request(direction, offset, limit)
        // Lazy, so that the request is in the state before it can finish.
        request.job = scope.launch(start = CoroutineStart.LAZY) { settle(request, load(request)) }
        return request
    }

    private suspend fun load(request: Request): LCE<List<T>> {
        val page = try {
            lceOf(operationName) { fetch(request.offset, request.limit) }
        } catch (error: CancellationException) {
            // Thrown by fetch while this request is still wanted: a failure, not our cancellation.
            currentCoroutineContext().ensureActive()
            LCE.Error(operationName, error)
        }
        return when (page) {
            is LCE.Content -> page.data
            is LCE.Error -> page
            is LCE.Loading, LCE.Uninitialized -> LCE.Uninitialized
        }
    }

    private fun failureOf(cause: Throwable?): LCE<List<T>> = when (cause) {
        null, is CancellationException -> LCE.Uninitialized
        else -> LCE.Error(operationName, cause)
    }

    /** Applies [page] to the window, unless [request] is already settled or was replaced. */
    private fun settle(request: Request, page: LCE<List<T>>) {
        state.update { current ->
            if (current.request !== request) return
            val idle = current.window.copy(loadingMore = false, loadingPrevious = false)
            State(
                window = when (page) {
                    is LCE.Content -> idle.plus(request, page.data)
                    is LCE.Error -> idle.failed(request, page)
                    is LCE.Loading, LCE.Uninitialized -> idle
                },
                request = null,
            )
        }
    }

    private fun PagedWindow<T>.plus(request: Request, page: List<T>): PagedWindow<T> {
        val existing = (content as? LCE.Content)?.data.orEmpty()
        val isFull = page.size >= request.limit
        return when (request.direction) {
            Direction.Initial -> grownDown(page.distinctBy(idOf), request.offset, page.size, isFull)

            Direction.Append -> {
                val rows = (existing + page).distinctBy(idOf)
                grownDown(rows, request.offset, page.size, isFull && rows.size > existing.size)
            }

            Direction.Prepend -> copy(
                content = LCE.Content((page + existing).distinctBy(idOf)),
                start = if (page.isEmpty()) start else request.offset,
                hasMoreBefore = isFull && request.offset > 0,
            )
        }
    }

    private fun PagedWindow<T>.grownDown(
        rows: List<T>,
        offset: Int,
        fetched: Int,
        mayHaveMore: Boolean,
    ): PagedWindow<T> {
        val newEnd = (offset.toLong() + fetched).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return copy(
            content = LCE.Content(rows),
            end = newEnd,
            hasMoreAfter = mayHaveMore && newEnd <= Int.MAX_VALUE - pageSize,
        )
    }

    private fun PagedWindow<T>.failed(request: Request, error: LCE.Error): PagedWindow<T> =
        when (request.direction) {
            Direction.Initial -> copy(content = error, hasMoreAfter = false)
            Direction.Append, Direction.Prepend -> this
        }

    private fun State<T>.canRequestPage() = request == null && window.content is LCE.Content

    private enum class Direction { Initial, Append, Prepend }

    private class Request(val direction: Direction, val offset: Int, val limit: Int) {
        lateinit var job: Job
    }

    /** Compared by identity, so that a compare-and-set never confuses two requests. */
    private class State<T>(val window: PagedWindow<T>, val request: Request?)
}
