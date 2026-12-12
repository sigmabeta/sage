package net.sigmabeta.sage.analytics.http

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import net.sigmabeta.sage.logging.Hatchet
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs non-suspending [block] and returns its result. Anything it throws is logged as
 * `Telemetry <what> failed: <type>: <redacted message>` and [fallback] is returned instead.
 *
 * Used only around code the reporter doesn't control: the file system, the app's consent lambda,
 * clock and screen ids. A `CancellationException` is caught too: non-suspending code can't observe
 * the caller's cancellation, so one thrown here comes from app code and must not reach the caller.
 * Errors are caught as well, `OutOfMemoryError` included; the reporter doesn't try to tell a fatal
 * error from an app bug. The logger ([hatchet]) is trusted and not contained.
 */
@Suppress("TooGenericExceptionCaught") // telemetry must never take the host app down, on any target
internal inline fun <T> contained(hatchet: Hatchet, what: String, fallback: T, block: () -> T): T = try {
    block()
} catch (failure: Throwable) {
    logFailure(hatchet, what, failure)
    fallback
}

/**
 * The suspending form of [contained], for the HTTP engine. A `CancellationException` propagates only
 * when the calling coroutine itself is cancelled; one the engine throws while the caller is still
 * active is a failure like any other, so it can't silently stop the reporter. Errors are caught too:
 * Ktor's JS engine reports a failed fetch as `kotlin.Error`.
 */
@Suppress("TooGenericExceptionCaught") // telemetry must never take the host app down, on any target
internal suspend inline fun <T> containedSuspending(hatchet: Hatchet, what: String, fallback: T, block: () -> T): T =
    try {
        block()
    } catch (failure: Throwable) {
        if (failure is CancellationException && !currentCoroutineContext().isActive) throw failure
        logFailure(hatchet, what, failure)
        fallback
    }

@PublishedApi
internal fun logFailure(hatchet: Hatchet, what: String, failure: Throwable) {
    hatchet.w("Telemetry $what failed: ${failure::class.simpleName}: ${failure.message?.let(::redact)}")
}
