package net.sigmabeta.sage.appcomm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * Turns this flow into a stream of [LCE] states: [LCE.Loading] first, then each value as
 * [LCE.Content], then [LCE.Error] if upstream fails.
 *
 * - A flow that completes without a value emits only [LCE.Loading].
 * - Only upstream failures become [LCE.Error]. A failure thrown by the collector propagates
 *   untouched (flow exception transparency).
 * - Everything upstream throws is reported, `Error`s such as `AssertionError` included, as
 *   `Flow.catch` does. The one exception is cancellation: a [CancellationException] is rethrown,
 *   never reported, whether it cancels the collector or is thrown by upstream. A
 *   [TimeoutCancellationException] raised by a `withTimeout` inside upstream is the operation
 *   timing out, not the collector being cancelled, so it is reported as [LCE.Error]; a timeout
 *   around the collection cancels it and is rethrown.
 */
fun <T> Flow<T>.asLce(operation: String): Flow<LCE<T>> = flow {
    emit(LCE.Loading(operation))
    emitAll(
        this@asLce
            .map<T, LCE<T>> { LCE.Content(it) }
            .catch { error ->
                rethrowIfCancelled(error)
                emit(LCE.Error(operation, error))
            },
    )
}

/**
 * Runs [block] and reports its outcome: [LCE.Content] with the result, or [LCE.Error] with
 * [operation] and the cause when it throws.
 *
 * Every non-cancellation [Throwable] is reported, [Error]s included: a browser's failed connection
 * is an [Error], not an [Exception]. Cancellation is never reported: a [CancellationException] is
 * rethrown, except a [TimeoutCancellationException] from a `withTimeout` inside [block] while the
 * caller is still active, which is the operation timing out and is reported as [LCE.Error].
 */
@Suppress("TooGenericExceptionCaught")
suspend fun <T> lceOf(operation: String, block: suspend () -> T): LCE<T> =
    try {
        LCE.Content(block())
    } catch (error: Throwable) {
        rethrowIfCancelled(error)
        LCE.Error(operation, error)
    }

/** Whether this state is final: a result ([LCE.Content]) or a failure ([LCE.Error]) has arrived. */
fun LCE<*>.isTerminal(): Boolean = this is LCE.Content || this is LCE.Error

/** Whether this is [LCE.Content] holding at least one element. */
fun LCE<Collection<*>>.hasContent(): Boolean = this is LCE.Content && data.isNotEmpty()

/**
 * The rule [asLce] and [lceOf] apply to what they catch, for code that reports failures some other
 * way: rethrows [error] if it is a cancellation, and returns if it is a failure to report. A
 * [TimeoutCancellationException] is a failure while the caller is still active, as described at [asLce].
 */
suspend fun rethrowIfCancelled(error: Throwable) {
    if (error !is CancellationException) return
    // Throws the caller's own cancellation if it has been cancelled, including by a timeout
    // around it; otherwise a timeout from inside the block falls through to be reported.
    currentCoroutineContext().ensureActive()
    if (error !is TimeoutCancellationException) throw error
}
