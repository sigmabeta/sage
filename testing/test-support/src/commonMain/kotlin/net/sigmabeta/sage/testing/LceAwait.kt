package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import net.sigmabeta.sage.appcomm.LCE
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How long the await helpers wait. It is measured by the coroutine's own clock, so inside a
 * `runTest` block it is virtual time: a timeout costs no real time and a passing test never waits.
 */
val DEFAULT_LCE_TIMEOUT: Duration = 10.seconds

/**
 * Waits for [LCE.Content] and returns its data. Fails at once, with the operation and cause, if an
 * [LCE.Error] arrives first. Fails after [timeout] or if the flow completes first.
 */
suspend fun <T> Flow<LCE<T>>.awaitContent(timeout: Duration = DEFAULT_LCE_TIMEOUT): T {
    val state = awaitMatching("LCE.Content", timeout) { it is LCE.Content || it is LCE.Error }
    if (state is LCE.Error) {
        throw AssertionError(
            "Expected LCE.Content but got LCE.Error(${state.operationName}): ${state.error}",
            state.error,
        )
    }
    return (state as LCE.Content<T>).data
}

/** Waits for [LCE.Error] and returns it, skipping any other state. */
suspend fun <T> Flow<LCE<T>>.awaitError(timeout: Duration = DEFAULT_LCE_TIMEOUT): LCE.Error =
    awaitMatching("LCE.Error", timeout) { it is LCE.Error } as LCE.Error

/** Waits for [LCE.Loading] and returns it, skipping any other state. */
suspend fun <T> Flow<LCE<T>>.awaitLoading(timeout: Duration = DEFAULT_LCE_TIMEOUT): LCE.Loading =
    awaitMatching("LCE.Loading", timeout) { it is LCE.Loading } as LCE.Loading

private suspend fun <T> Flow<LCE<T>>.awaitMatching(
    expected: String,
    timeout: Duration,
    matches: (LCE<T>) -> Boolean,
): LCE<T> {
    var last: LCE<T>? = null
    var completed = false
    val found = withTimeoutOrNull(timeout) {
        // firstOrNull returns null only when the flow completes; an upstream exception propagates.
        firstOrNull { state ->
            last = state
            matches(state)
        }.also { if (it == null) completed = true }
    }
    if (found != null) return found
    val seen = last?.toString() ?: "nothing was emitted"
    val how = if (completed) "the flow completed" else "timed out after $timeout"
    throw AssertionError("Waiting for $expected, but $how. Last seen: $seen")
}
