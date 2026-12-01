# `:common:search`

> The query pipeline behind a search screen: debounce, a minimum length, superseded-search
> cancellation and a history gate that waits for results to settle. No UI, no storage.

Pure Kotlin Multiplatform. The screen that draws the field and the results is
[`:common:ui:search-screen`](../ui/search-screen/README.md); this module only decides *when* to search and
*when* a search is worth remembering.

## What it does

`SearchPipeline<R>` is fed the text in the search field with `setQuery(text)` and publishes the search
that is current as `submission: StateFlow<SearchSubmission<R>?>` (`query` plus the latest `results`,
`null` until the first one arrives; the whole submission is `null` when there is no search).

- The text is trimmed. A **blank** field clears the submission **at once**, cancelling the search in
  flight and the pending history record.
- Otherwise the trimmed text is submitted once it has been stable for `debounceMillis` and is at least
  `minQueryLength` characters. A shorter query is not submitted and does not blank the screen: the
  results of the last submitted query stay.
- The text that is already submitted is not searched again (typing `abcd` and deleting back to `abc`
  inside the debounce window, or adding trailing spaces). After a clear, the same text is searched again.
- A new submission cancels the previous search. A result that arrives for a query that is no longer
  current is dropped, even from a source that ignores cancellation.
- A search that throws, before or after returning its flow, becomes a failed result built by your
  `failure` function, and the pipeline keeps working. Cancellation is never turned into a failure, by
  the rule of `asLce` (`:common:appcomm`): a `withTimeout` inside the search is a failure, any other
  `CancellationException` ends that search without a result.

### History

A submitted query is handed to `record` only when **both** hold: `historyRecordDelayMillis` have passed
since it was submitted, **and** its results are settled (`isSettled`) and have something in them
(`hasContent`). A search that is still loading after the delay is recorded when it settles, which
distinguishes this from a one-shot check at the delay. It is never recorded when:

- another query settles first (including one too short to search), or the field is cleared;
- its results settle empty or as a failure.

A query that is only being edited, whose debounce has not fired, does not cancel the record, nor does
undoing the edit. Leaving the query for one too short to search (which keeps its results on screen)
cancels it, and returning starts the delay again. A submission is recorded at most once, and a record
that has started is not cut short by later typing.

`record` is yours to make idempotent (for example, skip a query already in the stored history).

## Using it

```kotlin
val pipeline = SearchPipeline<SearchResults>(
    scope = viewModelScope,                       // a single-threaded scope, e.g. Main
    search = { query -> repository.search(query) }, // Flow<SearchResults>, cancelled when superseded
    failure = { query, cause -> SearchResults.failed(query, cause) },
    isSettled = { allSettled(it.songs, it.games) },
    hasContent = { anyHasContent(it.songs, it.games) },
    record = { query -> history.record(query) },
    timings = SearchTimings(),                      // 3 characters, 300 ms, 3 s
)

pipeline.setQuery(textTheUserTyped)
val current = pipeline.submission  // StateFlow<SearchSubmission<SearchResults>?>
```

`allSettled` and `anyHasContent` (`SearchSections.kt`) are helpers for results made of several `LCE`
sections. `SearchTimings` carries the three numbers; each has a default and is a parameter.

The pipeline starts collecting when it is constructed and stops when `scope` is cancelled. It is not
thread-safe: call `setQuery` from the scope's own thread.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:appcomm` (`api`, for `LCE` and its coroutines)
- **Tests:** `SearchPipelineTest` runs in virtual time with `kotlinx-coroutines-test`.
