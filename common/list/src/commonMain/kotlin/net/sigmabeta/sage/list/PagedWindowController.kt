package net.sigmabeta.sage.list

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.LCE

class PagedWindowController<T>(
    private val scope: CoroutineScope,
    private val operationName: String,
    private val pageSize: Int,
    private val idOf: (T) -> Any,
    private val fetch: suspend (offset: Int, limit: Int) -> LCE<List<T>>,
) {
    private val state = MutableStateFlow(PagedWindow<T>())
    private var job: Job? = null

    val window: PagedWindow<T> get() = state.value
    val windows: Flow<PagedWindow<T>> = state

    fun open(offset: Int = 0) {
        job?.cancel()
        state.value = PagedWindow(content = LCE.Loading(operationName), start = offset)
        job = scope.launch {
            val page = fetch(offset, pageSize)
            state.value = when (page) {
                is LCE.Content -> window.copy(
                    content = page,
                    end = offset + page.data.size,
                    hasMoreAfter = page.data.size >= pageSize,
                )

                else -> window.copy(content = page)
            }
        }
    }

    fun openPage(pageNumber: Long) = open((pageNumber * pageSize).toInt())

    fun loadMore() {
        val loaded = (window.content as? LCE.Content)?.data ?: return
        if (job?.isActive == true || !window.hasMoreAfter) return
        val offset = window.start + loaded.size
        state.value = window.copy(loadingMore = true)
        job = scope.launch {
            val page = fetch(offset, pageSize) as? LCE.Content ?: return@launch
            state.value = window.copy(
                content = LCE.Content(loaded + page.data),
                end = offset + page.data.size,
                hasMoreAfter = page.data.size >= pageSize,
                loadingMore = false,
            )
        }
    }

    fun loadPrevious() {
        val loaded = (window.content as? LCE.Content)?.data ?: return
        if (job?.isActive == true || !window.hasMoreBefore) return
        val newStart = (window.start - pageSize).coerceAtLeast(0)
        val limit = window.start - newStart
        state.value = window.copy(loadingPrevious = true)
        job = scope.launch {
            val page = fetch(newStart, limit) as? LCE.Content ?: return@launch
            state.value = window.copy(
                content = LCE.Content(page.data + loaded),
                start = newStart,
                hasMoreBefore = newStart > 0,
                loadingPrevious = false,
            )
        }
    }
}
