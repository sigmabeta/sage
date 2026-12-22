package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.logging.HatchetError

/** The `exception_class` of a rejected promise whose reason is not an `Error`. */
internal const val UNHANDLED_REJECTION = "UnhandledRejection"

/** The `exception_class` of an `error` event that carries no error object (`Script error.`). */
internal const val UNNAMED_ERROR = "Error"

/** The browser has one thread the app's code runs on. */
internal const val BROWSER_THREAD = "main"

/**
 * A browser `error` or `unhandledrejection` as a [TelemetryCrash]: the error's [name]
 * (`UnhandledRejection` or `Error` without one), the main thread, the [stack]'s frames
 * ([TelemetryCrashFields.stack]) and the tags of the logger's [recentErrors]. The error's message and
 * the recent errors' text are never taken.
 */
fun browserCrash(
    name: String?,
    stack: String?,
    rejection: Boolean,
    recentErrors: List<HatchetError>,
): TelemetryCrash = TelemetryCrash(
    exceptionClass = name?.takeIf(String::isNotBlank)?.let(TelemetryCrashFields::exceptionClass)
        ?: if (rejection) UNHANDLED_REJECTION else UNNAMED_ERROR,
    thread = BROWSER_THREAD,
    stack = TelemetryCrashFields.stack(stack.orEmpty()),
    recentErrors = TelemetryCrashFields.recentErrors(recentErrors.map { it.tag }),
)
