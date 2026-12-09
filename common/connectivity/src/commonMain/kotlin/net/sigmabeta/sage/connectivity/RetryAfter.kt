package net.sigmabeta.sage.connectivity

private const val MILLIS_PER_SECOND = 1_000L
private const val MAX_RETRY_AFTER_SECONDS = Long.MAX_VALUE / MILLIS_PER_SECOND

/**
 * Parses an HTTP `Retry-After` header into a delay in milliseconds.
 *
 * The header has two legal forms: a non-negative integer number of seconds, and an HTTP-date.
 * Only the first is handled. HTTP-dates need a parser that common code doesn't carry, so they
 * return null like any other value that carries no usable hint.
 *
 * Returns null for a null, blank, negative, non-numeric or HTTP-date value, and for a number of
 * seconds whose millisecond conversion would overflow a [Long].
 */
fun parseRetryAfterMs(value: String?): Long? {
    val seconds = value?.trim()?.toLongOrNull()
    return seconds
        ?.takeIf { it in 0..MAX_RETRY_AFTER_SECONDS }
        ?.times(MILLIS_PER_SECOND)
}
