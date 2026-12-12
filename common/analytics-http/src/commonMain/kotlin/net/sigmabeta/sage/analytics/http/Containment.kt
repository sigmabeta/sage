package net.sigmabeta.sage.analytics.http

import net.sigmabeta.sage.logging.Hatchet
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [block] and returns its result. Anything it throws, except cancellation, is logged as
 * `Telemetry <what> failed: <type>: <redacted message>` and [fallback] is returned instead.
 *
 * Used only where the failure comes from code the reporter doesn't control (the HTTP engine, the
 * app's consent lambda, clock or screen ids). Errors count too: Ktor's JS engine reports a failed
 * fetch as `kotlin.Error`.
 */
@Suppress("TooGenericExceptionCaught") // telemetry must never take the host app down, on any target
internal inline fun <T> contained(hatchet: Hatchet, what: String, fallback: T, block: () -> T): T = try {
    block()
} catch (failure: Throwable) {
    if (failure is CancellationException) throw failure
    hatchet.w("Telemetry $what failed: ${failure::class.simpleName}: ${failure.message?.let(::redact)}")
    fallback
}
