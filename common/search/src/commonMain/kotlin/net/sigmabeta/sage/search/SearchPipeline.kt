package net.sigmabeta.sage.search

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class SearchTimings(
    val minQueryLength: Int = 3,
    val debounceMillis: Long = 300L,
    val historyRecordDelayMillis: Long = 3_000L,
)

data class SearchSubmission<out R>(val query: String, val results: R?)

@OptIn(FlowPreview::class)
class SearchPipeline<R : Any>(
    private val scope: CoroutineScope,
    private val search: (query: String) -> Flow<R>,
    private val failure: (query: String, cause: Throwable) -> R,
    private val isSettled: (R) -> Boolean,
    private val hasContent: (R) -> Boolean,
    private val record: suspend (query: String) -> Unit,
    private val timings: SearchTimings = SearchTimings(),
) {
    private val queryFlow = MutableStateFlow("")
    private val submissionFlow = MutableStateFlow<SearchSubmission<R>?>(null)
    private var searchJob: Job? = null
    private var recordJob: Job? = null

    val query: StateFlow<String> = queryFlow
    val submission: StateFlow<SearchSubmission<R>?> = submissionFlow

    init {
        scope.launch {
            queryFlow
                .map { it.trim() }
                .distinctUntilChanged()
                .debounce(timings.debounceMillis)
                .collect { onSettled(it) }
        }
    }

    fun setQuery(text: String) {
        queryFlow.value = text
        if (text.isBlank()) clear()
    }

    private fun clear() {
        searchJob?.cancel()
        recordJob?.cancel()
        submissionFlow.value = null
    }

    private fun onSettled(query: String) {
        recordJob?.cancel()
        if (query.length < timings.minQueryLength) return
        if (query == submissionFlow.value?.query) return
        submit(query)
    }

    private fun submit(query: String) {
        searchJob?.cancel()
        submissionFlow.value = SearchSubmission(query, null)
        searchJob = scope.launch {
            search(query)
                .catch { emit(failure(query, it)) }
                .collect { result ->
                    if (submissionFlow.value?.query == query) {
                        submissionFlow.value = SearchSubmission(query, result)
                    }
                }
        }
        recordJob = scope.launch {
            delay(timings.historyRecordDelayMillis)
            // The query must still be the submitted one and its results must be final; a slow
            // search settles after the delay, so wait for it rather than checking once.
            val settled = submissionFlow
                .map { it?.takeIf { s -> s.query == query }?.results }
                .first { it != null && isSettled(it) }
            if (settled != null && hasContent(settled)) record(query)
        }
    }
}
