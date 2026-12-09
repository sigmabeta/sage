package net.sigmabeta.sage.connectivity

/**
 * A non-2xx HTTP response, with its status [code] and a [message] describing it.
 *
 * [retryAfterMs] is the response's `Retry-After` delay in milliseconds when the server sent one,
 * else null. Parse it with [parseRetryAfterMs].
 *
 * Throwable from common code. On the JVM and Android it is a `java.io.IOException`, so existing
 * `catch (e: IOException)` handlers keep seeing it; elsewhere it is a plain exception.
 */
expect class HttpException(code: Int, message: String, retryAfterMs: Long? = null) : Exception {
    val code: Int
    val retryAfterMs: Long?
}
