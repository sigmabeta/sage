package net.sigmabeta.sage.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Results are a list of rows, or [Failed]; [Pending] stands for "still loading". */
private sealed interface Out {
    data object Pending : Out
    data class Rows(val rows: List<String>) : Out
    data class Failed(val cause: Throwable) : Out
}

@OptIn(ExperimentalCoroutinesApi::class)
class SearchPipelineTest {
    private val searched = mutableListOf<String>()
    private val recorded = mutableListOf<String>()
    private val cancelled = mutableListOf<String>()

    /** What each query's search does; the default answers at once with one row. */
    private var behavior: (String) -> Flow<Out> = { q -> flowOf(Out.Rows(listOf("row for $q"))) }

    private fun TestScope.pipeline(
        scope: CoroutineScope = backgroundScope,
        timings: SearchTimings = SearchTimings(),
    ) = SearchPipeline<Out>(
        scope = scope,
        search = { q ->
            searched += q
            flow {
                try {
                    emitAll(behavior(q))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    cancelled += q
                    throw e
                }
            }
        },
        failure = { _, cause -> Out.Failed(cause) },
        isSettled = { it !is Out.Pending },
        hasContent = { it is Out.Rows && it.rows.isNotEmpty() },
        record = { recorded += it },
        timings = timings,
    )

    private suspend fun kotlinx.coroutines.flow.FlowCollector<Out>.emitAll(flow: Flow<Out>) =
        flow.collect { emit(it) }

    private fun TestScope.type(pipeline: SearchPipeline<Out>, text: String, thenWait: Long = 0) {
        pipeline.setQuery(text)
        if (thenWait > 0) advanceTimeBy(thenWait)
        runCurrent()
    }

    // --- minimum length -------------------------------------------------------------------

    @Test
    fun `two characters are never searched`() = runTest {
        val p = pipeline()
        type(p, "ab", thenWait = 10_000)
        assertEquals(emptyList(), searched)
        assertNull(p.submission.value)
    }

    @Test
    fun `three characters are searched`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        assertEquals(listOf("abc"), searched)
    }

    @Test
    fun `the minimum is counted after trimming`() = runTest {
        val p = pipeline()
        type(p, "  ab  ", thenWait = 1_000)
        assertEquals(emptyList(), searched)
        type(p, "  abc  ", thenWait = 300)
        assertEquals(listOf("abc"), searched)
        assertEquals("abc", p.submission.value?.query)
    }

    @Test
    fun `a too-short query keeps the results already on screen`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        type(p, "ab", thenWait = 1_000)
        assertEquals("abc", p.submission.value?.query)
        assertEquals(Out.Rows(listOf("row for abc")), p.submission.value?.results)
    }

    // --- debounce -------------------------------------------------------------------------

    @Test
    fun `nothing is searched at 299 ms`() = runTest {
        val p = pipeline()
        p.setQuery("abc")
        advanceTimeBy(299)
        runCurrent()
        assertEquals(emptyList(), searched)
        assertNull(p.submission.value)
    }

    @Test
    fun `the search starts at 300 ms`() = runTest {
        val p = pipeline()
        p.setQuery("abc")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("abc"), searched)
        assertEquals("abc", p.submission.value?.query)
    }

    @Test
    fun `timings are parameters`() = runTest {
        val p = pipeline(timings = SearchTimings(minQueryLength = 1, debounceMillis = 50))
        p.setQuery("a")
        advanceTimeBy(49)
        runCurrent()
        assertEquals(emptyList(), searched)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("a"), searched)
    }

    @Test
    fun `rapid typing searches only the last text`() = runTest {
        val p = pipeline()
        "abcdef".indices.forEach { i ->
            p.setQuery("abcdef".substring(0, i + 1))
            advanceTimeBy(100)
            runCurrent()
        }
        assertEquals(emptyList(), searched)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf("abcdef"), searched)
    }

    @Test
    fun `typing and deleting back to the submitted text does not search it again`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        p.setQuery("abcd")
        advanceTimeBy(100)
        p.setQuery("abc")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("abc"), searched)
    }

    @Test
    fun `whitespace around the same query is not a new query`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        type(p, "abc  ", thenWait = 1_000)
        assertEquals(listOf("abc"), searched)
    }

    @Test
    fun `an old query typed again after another is searched again`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        type(p, "abd", thenWait = 300)
        type(p, "abc", thenWait = 300)
        assertEquals(listOf("abc", "abd", "abc"), searched)
    }

    // --- results --------------------------------------------------------------------------

    @Test
    fun `the submission has no results until the search emits`() = runTest {
        val gate = CompletableDeferred<Out>()
        behavior = { flow { emit(gate.await()) } }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        assertEquals(SearchSubmission<Out>("abc", null), p.submission.value)
        gate.complete(Out.Rows(listOf("x")))
        runCurrent()
        assertEquals(SearchSubmission<Out>("abc", Out.Rows(listOf("x"))), p.submission.value)
    }

    @Test
    fun `a superseded search is cancelled and its late result is dropped`() = runTest {
        val gates = mapOf("abc" to CompletableDeferred<Out>(), "abd" to CompletableDeferred())
        behavior = { q -> flow { emit(gates.getValue(q).await()) } }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        type(p, "abd", thenWait = 300)
        assertEquals(listOf("abc"), cancelled)
        gates.getValue("abc").complete(Out.Rows(listOf("late")))
        gates.getValue("abd").complete(Out.Rows(listOf("fresh")))
        runCurrent()
        assertEquals(SearchSubmission<Out>("abd", Out.Rows(listOf("fresh"))), p.submission.value)
    }

    @Test
    fun `a result that outlives its cancellation is still dropped`() = runTest {
        // A source that ignores cancellation and posts anyway: the pipeline still keys on the query.
        val stubborn = CompletableDeferred<Out>()
        behavior = { q ->
            if (q == "abc") {
                flow { emit(kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { stubborn.await() }) }
            } else {
                flowOf(Out.Rows(listOf("fresh")))
            }
        }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        type(p, "abd", thenWait = 300)
        stubborn.complete(Out.Rows(listOf("stale")))
        runCurrent()
        assertEquals(SearchSubmission<Out>("abd", Out.Rows(listOf("fresh"))), p.submission.value)
    }

    @Test
    fun `a search that fails becomes a failed result and the pipeline keeps working`() = runTest {
        val boom = IllegalStateException("boom")
        behavior = { q -> if (q == "abc") flow { throw boom } else flowOf(Out.Rows(listOf("ok"))) }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        assertEquals(SearchSubmission<Out>("abc", Out.Failed(boom)), p.submission.value)
        type(p, "abd", thenWait = 300)
        assertEquals(SearchSubmission<Out>("abd", Out.Rows(listOf("ok"))), p.submission.value)
    }

    @Test
    fun `a cancellation thrown by the search itself is not a failure`() = runTest {
        behavior = { q ->
            if (q == "abc") flow { throw CancellationException("gone") } else flowOf(Out.Rows(listOf("ok")))
        }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        assertEquals(SearchSubmission<Out>("abc", null), p.submission.value)
        type(p, "abd", thenWait = 300)
        assertEquals(SearchSubmission<Out>("abd", Out.Rows(listOf("ok"))), p.submission.value)
    }

    @Test
    fun `a timeout inside the search is a failure`() = runTest {
        behavior = {
            flow { emit(withTimeout(1_000) { CompletableDeferred<Out>().await() }) }
        }
        val p = pipeline()
        type(p, "abc", thenWait = 2_000)
        val failed = p.submission.value?.results as Out.Failed
        assertTrue(failed.cause is TimeoutCancellationException)
    }

    @Test
    fun `a search that throws before returning its flow becomes a failed result and the pipeline keeps working`() =
        runTest {
            val boom = IllegalStateException("boom")
            val scope = CoroutineScope(coroutineContext[kotlin.coroutines.ContinuationInterceptor]!! + Job())
            val p = SearchPipeline<Out>(
                scope = scope,
                search = { q -> if (q == "abc") throw boom else flowOf(Out.Rows(listOf("ok"))) },
                failure = { _, cause -> Out.Failed(cause) },
                isSettled = { true },
                hasContent = { true },
                record = {},
            )
            type(p, "abc", thenWait = 300)
            assertEquals(SearchSubmission<Out>("abc", Out.Failed(boom)), p.submission.value)
            type(p, "abd", thenWait = 300)
            assertEquals(SearchSubmission<Out>("abd", Out.Rows(listOf("ok"))), p.submission.value)
            scope.cancel()
        }

    // --- clearing -------------------------------------------------------------------------

    @Test
    fun `a blank field clears at once, without waiting for the debounce`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        p.setQuery("")
        assertNull(p.submission.value)
    }

    @Test
    fun `whitespace only counts as blank`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        p.setQuery("   ")
        assertNull(p.submission.value)
    }

    @Test
    fun `clearing cancels the search in flight`() = runTest {
        behavior = {
            flow {
            delay(10_000)
            emit(Out.Rows(listOf("x")))
        }
        }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        p.setQuery("")
        runCurrent()
        assertEquals(listOf("abc"), cancelled)
        advanceUntilIdle()
        assertNull(p.submission.value)
    }

    @Test
    fun `the same query typed after clearing is searched again`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        type(p, "", thenWait = 300)
        type(p, "abc", thenWait = 300)
        assertEquals(listOf("abc", "abc"), searched)
    }

    @Test
    fun `clearing cancels the pending history record`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(1_000)
        p.setQuery("")
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(emptyList(), recorded)
    }

    // --- history --------------------------------------------------------------------------

    @Test
    fun `a query that settled quickly is recorded 3 s after it was submitted, not before`() = runTest {
        val p = pipeline()
        p.setQuery("abc")
        advanceTimeBy(300) // submitted at 300 ms
        runCurrent()
        advanceTimeBy(2_999)
        runCurrent()
        assertEquals(emptyList(), recorded)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("abc"), recorded)
        assertEquals(3_300L, currentTime)
    }

    @Test
    fun `a slow search is recorded once its results settle after the 3 s`() = runTest {
        val gate = CompletableDeferred<Out>()
        behavior = {
            flow {
            emit(Out.Pending)
            emit(gate.await())
        }
        }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(emptyList(), recorded)
        gate.complete(Out.Rows(listOf("x")))
        runCurrent()
        assertEquals(listOf("abc"), recorded)
    }

    @Test
    fun `a search that settles with no rows is not recorded`() = runTest {
        behavior = { flowOf(Out.Rows(emptyList())) }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(emptyList(), recorded)
    }

    @Test
    fun `a search that fails is not recorded`() = runTest {
        behavior = { flow { throw IllegalStateException("boom") } }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(emptyList(), recorded)
    }

    @Test
    fun `a superseded query is not recorded, the new one is`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(1_000)
        type(p, "abd", thenWait = 300)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(listOf("abd"), recorded)
    }

    @Test
    fun `a query changed to a too-short one before 3 s is not recorded`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(1_000)
        type(p, "ab", thenWait = 300)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(emptyList(), recorded)
    }

    @Test
    fun `a query being edited but not yet settled does not stop the record`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(2_800)
        p.setQuery("abcd") // typed at 3.1 s, but the debounce has not fired by 3.3 s
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf("abc"), recorded)
    }

    @Test
    fun `a slow search superseded while it waits to be recorded is not recorded`() = runTest {
        val gate = CompletableDeferred<Out>()
        behavior = { q -> if (q == "abc") flow { emit(gate.await()) } else flow { delay(100_000) } }
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(4_000)
        type(p, "abd", thenWait = 300)
        gate.complete(Out.Rows(listOf("late")))
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(emptyList(), recorded)
    }

    @Test
    fun `each query is recorded once`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(10_000)
        type(p, "abc ", thenWait = 1_000)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(listOf("abc"), recorded)
    }

    @Test
    fun `an edit undone before its debounce fires does not lose the record`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        p.setQuery("abcd")
        advanceTimeBy(100)
        type(p, "abc", thenWait = 2_899) // 2,999 ms after the submission
        assertEquals(emptyList(), recorded)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("abc"), recorded)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(listOf("abc"), recorded)
    }

    @Test
    fun `a query returned to after a too-short one is recorded the delay after its return`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        type(p, "ab", thenWait = 1_000)
        type(p, "abc", thenWait = 300)
        advanceTimeBy(2_999)
        runCurrent()
        assertEquals(emptyList(), recorded)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("abc"), recorded)
        assertEquals(listOf("abc"), searched)
    }

    @Test
    fun `a recorded query returned to is not recorded again`() = runTest {
        val p = pipeline()
        type(p, "abc", thenWait = 300)
        advanceTimeBy(10_000)
        type(p, "ab", thenWait = 1_000)
        type(p, "abc", thenWait = 60_000)
        assertEquals(listOf("abc"), recorded)
    }

    @Test
    fun `a record under way is neither cut short nor repeated by leaving the query and returning`() = runTest {
        val written = mutableListOf<String>()
        val p = SearchPipeline<Out>(
            scope = backgroundScope,
            search = behavior,
            failure = { _, cause -> Out.Failed(cause) },
            isSettled = { true },
            hasContent = { true },
            record = {
                recorded += it
                delay(5_000)
                written += it
            },
        )
        type(p, "abc", thenWait = 300)
        advanceTimeBy(3_500) // the record has started
        type(p, "ab", thenWait = 1_000)
        type(p, "abc", thenWait = 60_000)
        assertEquals(listOf("abc"), recorded)
        assertEquals(listOf("abc"), written)
    }

    @Test
    fun `the record delay is a parameter`() = runTest {
        val p = pipeline(timings = SearchTimings(historyRecordDelayMillis = 1_000))
        type(p, "abc", thenWait = 300)
        advanceTimeBy(999)
        runCurrent()
        assertEquals(emptyList(), recorded)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("abc"), recorded)
    }

    // --- scope ----------------------------------------------------------------------------

    @Test
    fun `cancelling the scope stops the debounce, the search and the record`() = runTest {
        val scope = CoroutineScope(coroutineContext[kotlin.coroutines.ContinuationInterceptor]!! + Job())
        behavior = {
            flow {
            delay(1_000)
            emit(Out.Rows(listOf("x")))
        }
        }
        val p = pipeline(scope = scope)
        type(p, "abc", thenWait = 300)
        scope.cancel()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(listOf("abc"), cancelled)
        assertEquals(emptyList(), recorded)
        p.setQuery("abcd")
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(listOf("abc"), searched)
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun `cancelling the scope before the debounce fires searches nothing`() = runTest {
        val scope = CoroutineScope(coroutineContext[kotlin.coroutines.ContinuationInterceptor]!! + Job())
        val p = pipeline(scope = scope)
        p.setQuery("abc")
        advanceTimeBy(100)
        scope.cancel()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(emptyList(), searched)
    }
}
