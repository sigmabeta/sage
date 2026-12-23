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
 * (`UnhandledRejection` or `Error` without one), the main thread, the [stack]'s frames and the tags of the
 * logger's [recentErrors]. [message] is only used to find where it ends in the [stack]; neither it nor the
 * recent errors' text is sent. All three are null for a thrown value that is not an `Error`.
 */
fun browserCrash(
    name: String?,
    message: String?,
    stack: String?,
    rejection: Boolean,
    recentErrors: List<HatchetError>,
): TelemetryCrash {
    val type = name?.takeIf(String::isNotBlank)?.let(TelemetryCrashFields::exceptionClass)
        ?: if (rejection) UNHANDLED_REJECTION else UNNAMED_ERROR
    return TelemetryCrash(
        exceptionClass = type,
        thread = BROWSER_THREAD,
        stack = TelemetryCrashFields.browserStack(type, name, message, stack.orEmpty()),
        recentErrors = TelemetryCrashFields.recentErrors(recentErrors.map { it.tag }),
    )
}
