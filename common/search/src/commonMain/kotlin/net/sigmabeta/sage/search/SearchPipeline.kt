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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.rethrowIfCancelled

/** When a search runs and when it counts as worth remembering. Lengths are counted after trimming. */
data class SearchTimings(
    val minQueryLength: Int = 3,
    val debounceMillis: Long = 300L,
    val historyRecordDelayMillis: Long = 3_000L,
)

/** The query whose results are on screen, or being fetched; [results] is null until the first one arrives. */
data class SearchSubmission<out R>(val query: String, val results: R?)

/**
 * Turns typed text into searches, and settled searches into history.
 *
 * - Text is trimmed and debounced. A query shorter than the minimum is not searched and leaves the
 *   results on screen alone; blank text clears at once.
 * - A new query cancels the search before it, and a late result of that search is dropped.
 * - A query is recorded once it has stayed submitted for the record delay **and** its results are
 *   settled, so a slow search is recorded when it finishes. One that is superseded, cleared, failed
 *   or empty is not. Leaving the query for one too short to search stops the delay, and returning to
 *   it starts the delay again; an edit undone before its debounce fires does not touch it. A
 *   submission is recorded at most once. Skipping a query already in the history is up to [record].
 *
 * **Threading.** Not thread-safe. Call [setQuery] on the thread that [scope]'s dispatcher runs on,
 * normally main.
 *
 * @param scope owns the debounce, the searches and the pending record; normally the ViewModel scope.
 * @param search the results of a query, as they change.
 * @param failure the result to show when [search], or the flow it returns, throws. Not called for a
 *   cancellation, by the rule of `asLce`: a `withTimeout` inside the search is a failure, any other
 *   `CancellationException` ends that search without a result.
 * @param isSettled whether a result is final. See [allSettled].
 * @param hasContent whether a final result found anything. See [anyHasContent].
 * @param record remembers a query.
 */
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

    /** Whether the current submission has been handed to [record]. */
    private var recorded = false

    /** The text as typed. */
    val query: StateFlow<String> = queryFlow

    /** What is being shown, or null when nothing is submitted. */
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

    /** Takes the field's new text; blank text clears the submission at once. */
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
        if (query == submissionFlow.value?.query) {
            // Back at the submitted query: keep its pending record, or start it again if leaving stopped it.
            if (!recorded && recordJob?.isActive != true) recordLater(query)
            return
        }
        recordJob?.cancel()
        if (query.length < timings.minQueryLength) return
        submit(query)
    }

    private fun submit(query: String) {
        searchJob?.cancel()
        submissionFlow.value = SearchSubmission(query, null)
        searchJob = scope.launch {
            flow { emitAll(search(query)) }
                .catch { cause ->
                    rethrowIfCancelled(cause)
                    emit(failure(query, cause))
                }
                .collect { result ->
                    if (submissionFlow.value?.query == query) {
                        submissionFlow.value = SearchSubmission(query, result)
                    }
                }
        }
        recorded = false
        recordLater(query)
    }

    private fun recordLater(query: String) {
        recordJob = scope.launch {
            delay(timings.historyRecordDelayMillis)
            // The query must still be the submitted one and its results must be final; a slow
            // search settles after the delay, so wait for it rather than checking once.
            val settled = submissionFlow
                .map { it?.takeIf { s -> s.query == query }?.results }
                .first { it != null && isSettled(it) }
            if (settled != null && hasContent(settled)) {
                recorded = true
                // Its own job: leaving the query now must not cut the write short.
                scope.launch { record(query) }
            }
        }
    }
}
