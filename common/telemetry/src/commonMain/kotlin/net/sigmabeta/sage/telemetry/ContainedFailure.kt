package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.http.redact
import net.sigmabeta.sage.logging.Hatchet
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [block]. A failure in it is logged through [hatchet], which must be an unforwarded logger, and
 * handed to [onFailure]: the app's storage or HTTP client failing must not take the app down.
 * Cancellation is rethrown.
 */
@Suppress("TooGenericExceptionCaught") // telemetry must never take the host app down, on any target
internal inline fun containFailure(
    hatchet: Hatchet,
    what: String,
    onFailure: () -> Unit = {},
    block: () -> Unit,
) {
    try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Throwable) {
        hatchet.w("Telemetry $what failed: ${failure::class.simpleName}: ${failure.message?.let { redact(it) }}")
        onFailure()
    }
}
