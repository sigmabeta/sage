package net.sigmabeta.sage.appcomm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LceFlowTest {
    @Test
    fun `emits Loading first and then each value as Content`() = runTest {
        val states = flowOf(1, 2, 3).asLce(OPERATION).toList()

        assertEquals(
            listOf(LCE.Loading(OPERATION), LCE.Content(1), LCE.Content(2), LCE.Content(3)),
            states,
        )
    }

    @Test
    fun `a flow that completes empty emits only Loading`() = runTest {
        assertEquals(listOf<LCE<Int>>(LCE.Loading(OPERATION)), emptyFlow<Int>().asLce(OPERATION).toList())
    }

    @Test
    fun `Loading is emitted before upstream is touched`() = runTest {
        val order = mutableListOf<String>()
        val upstream = flow<Int> {
            order += "upstream"
            emit(1)
        }

        upstream.asLce(OPERATION).collect { order += it::class.simpleName.orEmpty() }

        assertEquals(listOf("Loading", "upstream", "Content"), order)
    }

    @Test
    fun `an upstream failure becomes Error with the operation and cause, after earlier values`() = runTest {
        val boom = IllegalStateException("boom")
        val upstream = flow {
            emit(1)
            throw boom
        }

        val states = upstream.asLce(OPERATION).toList()

        assertEquals(3, states.size)
        assertEquals(LCE.Loading(OPERATION), states[0])
        assertEquals(LCE.Content(1), states[1])
        val error = assertIs<LCE.Error>(states[2])
        assertEquals(OPERATION, error.operationName)
        assertSame(boom, error.error)
    }

    @Test
    fun `a failure while building the first value is an Error right after Loading`() = runTest {
        val boom = IllegalStateException("boom")

        val states = flow<Int> { throw boom }.asLce(OPERATION).toList()

        assertEquals(listOf(LCE.Loading(OPERATION), LCE.Error(OPERATION, boom)), states)
    }

    @Test
    fun `a failure of the collector is not caught`() = runTest {
        val boom = IllegalStateException("downstream")

        val thrown = assertFailsWith<IllegalStateException> {
            flowOf(1, 2).asLce(OPERATION).collect { state ->
                if (state is LCE.Content) throw boom
            }
        }

        assertSame(boom, thrown)
    }

    @Test
    fun `a CancellationException thrown by upstream is rethrown, not reported as Error`() = runTest {
        val cancellation = CancellationException("upstream gave up")
        val seen = mutableListOf<LCE<Int>>()

        val thrown = assertFailsWith<CancellationException> {
            flow<Int> { throw cancellation }.asLce(OPERATION).collect { seen += it }
        }

        assertSame(cancellation, thrown)
        assertEquals(listOf<LCE<Int>>(LCE.Loading(OPERATION)), seen)
    }

    @Test
    fun `cancelling the collector emits no Error`() = runTest {
        val seen = mutableListOf<LCE<Int>>()
        val job = launch {
            flow<Int> {
                emit(1)
                delay(NEVER)
            }.asLce(OPERATION).collect { seen += it }
        }
        runCurrent()

        job.cancel()
        runCurrent()

        assertEquals(listOf(LCE.Loading(OPERATION), LCE.Content(1)), seen)
        assertTrue(job.isCancelled)
    }

    @Test
    fun `a timeout inside upstream is an Error because the collector was not cancelled`() = runTest {
        val upstream = flow<Int> {
            withTimeout(TIMEOUT) { delay(NEVER) }
        }
        val seen = mutableListOf<LCE<Int>>()

        val job = launch { upstream.asLce(OPERATION).collect { seen += it } }
        advanceTimeBy(TIMEOUT + 1)
        runCurrent()

        assertTrue(job.isCompleted)
        assertEquals(2, seen.size)
        val error = assertIs<LCE.Error>(seen[1])
        assertEquals(OPERATION, error.operationName)
        assertIs<TimeoutCancellationException>(error.error)
    }

    @Test
    fun `a timeout around the collection cancels it and emits no Error`() = runTest {
        val seen = mutableListOf<LCE<Int>>()

        assertFailsWith<TimeoutCancellationException> {
            withTimeout(TIMEOUT) {
                flow<Int> { delay(NEVER) }.asLce(OPERATION).collect { seen += it }
            }
        }

        assertEquals(listOf<LCE<Int>>(LCE.Loading(OPERATION)), seen)
    }

    @Test
    fun `an Error such as AssertionError is reported like any failure, as a flow catch does`() = runTest {
        val failure = AssertionError("invariant")

        val states = flow<Int> { throw failure }.asLce(OPERATION).toList()

        assertEquals(listOf(LCE.Loading(OPERATION), LCE.Error(OPERATION, failure)), states)
    }

    private companion object {
        const val OPERATION = "loadThing"
        const val TIMEOUT = 100L
        const val NEVER = 1_000_000L
    }
}
