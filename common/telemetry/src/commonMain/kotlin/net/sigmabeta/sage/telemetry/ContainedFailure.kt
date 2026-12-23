package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.http.redact
import net.sigmabeta.sage.logging.Hatchet
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs the suspending [block]. A failure in it is logged through [hatchet], which must be an unforwarded
 * logger, and handed to [onFailure]: the app's storage or HTTP client failing must not take the app
 * down. Cancellation is rethrown.
 *
 * Public for the SAGE modules that feed Telemetry; an app has no need of it.
 */
@Suppress("TooGenericExceptionCaught") // telemetry must never take the host app down, on any target
suspend fun containFailure(
    hatchet: Hatchet,
    what: String,
    onFailure: () -> Unit = {},
    block: suspend () -> Unit,
) {
    try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Throwable) {
        logFailure(hatchet, what, failure)
        onFailure()
    }
}

/**
 * The non-suspending form of [containFailure]: whether [block] ran without failing. Such code can't
 * observe its caller's cancellation, so a `CancellationException` is a failure like any other. Public for
 * the same reason.
 */
@Suppress("TooGenericExceptionCaught") // telemetry must never take the host app down, on any target
fun containNonSuspending(hatchet: Hatchet, what: String, block: () -> Unit): Boolean = try {
    block()
    true
} catch (failure: Throwable) {
    logFailure(hatchet, what, failure)
    false
}

private fun logFailure(hatchet: Hatchet, what: String, failure: Throwable) {
    hatchet.w("Telemetry $what failed: ${failure::class.simpleName}: ${failure.message?.let { redact(it) }}")
}
