package net.sigmabeta.sage.telemetry

import kotlin.time.Instant

/**
 * A crash to send as a `crash` **Event**: the exception's type (a native crash has its signal there, an ANR
 * `ANR`), the thread it was thrown on, the structural lines of its stack, and the logger tags (the
 * `operation`s) of the recent errors.
 *
 * [timestamp] is when the crash happened; null means now, for a crash sent as it happens.
 *
 * There is deliberately no message: an exception's or a logged error's text can name the user's
 * content and files, which no redaction can reliably spot. Whoever builds one passes every field
 * through [TelemetryCrashFields] first.
 */
data class TelemetryCrash(
    val exceptionClass: String,
    val thread: String,
    val stack: String,
    val recentErrors: List<String>,
    val timestamp: Instant? = null,
)
