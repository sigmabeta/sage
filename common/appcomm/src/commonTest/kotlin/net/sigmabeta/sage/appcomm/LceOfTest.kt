package net.sigmabeta.sage.appcomm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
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
class LceOfTest {
    @Test
    fun `a returned value is Content`() = runTest {
        assertEquals(LCE.Content(42), lceOf(OPERATION) { 42 })
    }

    @Test
    fun `a null result is still Content`() = runTest {
        assertEquals(LCE.Content(null), lceOf<String?>(OPERATION) { null })
    }

    @Test
    fun `a thrown exception becomes Error with the operation and cause`() = runTest {
        val boom = IllegalStateException("boom")

        val result = lceOf<Int>(OPERATION) { throw boom }

        assertEquals(LCE.Error(OPERATION, boom), result)
    }

    @Test
    fun `a CancellationException thrown by the block is rethrown`() = runTest {
        val cancellation = CancellationException("stop")

        val thrown = assertFailsWith<CancellationException> {
            lceOf<Int>(OPERATION) { throw cancellation }
        }

        assertSame(cancellation, thrown)
    }

    @Test
    fun `cancelling the caller during the block yields no Error`() = runTest {
        var result: LCE<Int>? = null
        val job = launch { result = lceOf(OPERATION) { delay(NEVER).let { 1 } } }
        runCurrent()

        job.cancel()
        runCurrent()

        assertTrue(job.isCancelled)
        assertEquals(null, result)
    }

    @Test
    fun `a timeout inside the block is an Error because the caller was not cancelled`() = runTest {
        var result: LCE<Int>? = null
        val job = launch {
            result = lceOf(OPERATION) { withTimeout(TIMEOUT) { delay(NEVER).let { 1 } } }
        }

        advanceTimeBy(TIMEOUT + 1)
        runCurrent()

        assertTrue(job.isCompleted && !job.isCancelled)
        val error = assertIs<LCE.Error>(result)
        assertEquals(OPERATION, error.operationName)
        assertIs<TimeoutCancellationException>(error.error)
    }

    @Test
    fun `a timeout around the call cancels it and yields no Error`() = runTest {
        var result: LCE<Int>? = null

        assertFailsWith<TimeoutCancellationException> {
            withTimeout(TIMEOUT) {
                result = lceOf(OPERATION) { delay(NEVER).let { 1 } }
            }
        }

        assertEquals(null, result)
    }

    @Test
    fun `an Error such as AssertionError becomes Error with the operation and cause`() = runTest {
        val failure = AssertionError("invariant")

        val result = lceOf<Int>(OPERATION) { throw failure }

        val error = assertIs<LCE.Error>(result)
        assertEquals(OPERATION, error.operationName)
        assertSame(failure, error.error)
    }

    private companion object {
        const val OPERATION = "loadThing"
        const val TIMEOUT = 100L
        const val NEVER = 1_000_000L
    }
}
