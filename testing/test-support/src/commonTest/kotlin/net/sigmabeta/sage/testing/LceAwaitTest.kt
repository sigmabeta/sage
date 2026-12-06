package net.sigmabeta.sage.testing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.LCE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class LceAwaitTest {
    @Test
    fun awaitContentReturnsTheDataOnceItArrivesAfterLoading() = runTest {
        val flow: Flow<LCE<String>> = flowOf(LCE.Uninitialized, LCE.Loading("load"), LCE.Content("ready"))

        assertEquals("ready", flow.awaitContent())
    }

    @Test
    fun awaitContentWaitsForALaterEmission() = runTest(UnconfinedTestDispatcher()) {
        val state = MutableStateFlow<LCE<Int>>(LCE.Loading("load"))
        var result = 0
        val job = launch { result = state.awaitContent() }

        state.value = LCE.Content(5)
        job.join()

        assertEquals(5, result)
    }

    @Test
    fun awaitContentTimesOutInVirtualTimeNamingWhatItLastSaw() = runTest {
        val state = MutableStateFlow<LCE<Int>>(LCE.Loading("load"))

        val failure = assertFailsWith<AssertionError> { state.awaitContent(timeout = 3.seconds) }

        assertEquals(3_000, currentTime)
        val message = failure.message.orEmpty()
        assertTrue("3s" in message, message)
        assertTrue("LCE.Content" in message, message)
        assertTrue("Loading(operationName=load)" in message, message)
    }

    @Test
    fun timeoutMessageSaysNothingWasEmitted() = runTest {
        val silent = flow<LCE<Int>> { kotlinx.coroutines.awaitCancellation() }

        val failure = assertFailsWith<AssertionError> { silent.awaitContent(timeout = 1.seconds) }

        assertTrue("nothing was emitted" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun awaitContentFailsFastOnErrorWithOperationAndCause() = runTest {
        val cause = IllegalStateException("disk gone")
        val flow: Flow<LCE<Int>> = flowOf(LCE.Loading("load"), LCE.Error("fetch", cause))

        val failure = assertFailsWith<AssertionError> { flow.awaitContent() }

        assertEquals(0, currentTime)
        val message = failure.message.orEmpty()
        assertTrue("LCE.Content" in message, message)
        assertTrue("fetch" in message, message)
        assertTrue("disk gone" in message, message)
        assertSame(cause, failure.cause)
    }

    @Test
    fun completingWithoutContentFailsAndSaysSo() = runTest {
        val flow: Flow<LCE<Int>> = flowOf(LCE.Loading("load"))

        val failure = assertFailsWith<AssertionError> { flow.awaitContent() }

        assertTrue("completed" in failure.message.orEmpty(), failure.message)
        assertTrue("Loading(operationName=load)" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun awaitErrorSkipsEarlierStatesAndReturnsTheError() = runTest {
        val cause = RuntimeException("x")
        val flow: Flow<LCE<Int>> = flowOf(LCE.Loading("a"), LCE.Content(1), LCE.Error("op", cause))

        val error = flow.awaitError()

        assertEquals("op", error.operationName)
        assertSame(cause, error.error)
    }

    @Test
    fun awaitErrorTimeoutNamesTheExpectedState() = runTest {
        val state = MutableStateFlow<LCE<Int>>(LCE.Content(1))

        val failure = assertFailsWith<AssertionError> { state.awaitError(timeout = 2.seconds) }

        assertTrue("LCE.Error" in failure.message.orEmpty(), failure.message)
        assertTrue("Content(data=1)" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun awaitLoadingReturnsTheLoadingState() = runTest {
        val flow: Flow<LCE<Int>> = flowOf(LCE.Uninitialized, LCE.Loading("work"), LCE.Content(1))

        assertEquals(LCE.Loading("work"), flow.awaitLoading())
    }

    @Test
    fun awaitLoadingTimesOutWhenOnlyContentArrives() = runTest {
        val state = MutableStateFlow<LCE<Int>>(LCE.Content(1))

        val failure = assertFailsWith<AssertionError> { state.awaitLoading(timeout = 1.seconds) }

        assertTrue("LCE.Loading" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun anExceptionFromUpstreamPropagatesInsteadOfReadingAsCompletion() = runTest {
        val broken = flow<LCE<Int>> {
            emit(LCE.Loading("load"))
            throw NoSuchElementException("from upstream")
        }

        val failure = assertFailsWith<NoSuchElementException> { broken.awaitContent() }

        assertEquals("from upstream", failure.message)
    }
}
