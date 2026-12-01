package net.sigmabeta.sage.connectivity

/**
 * A non-2xx HTTP response, with its status [code] and a [message] describing it.
 *
 * Throwable from common code. On the JVM and Android it is a `java.io.IOException`, so existing
 * `catch (e: IOException)` handlers keep seeing it; elsewhere it is a plain exception.
 */
expect class HttpException(code: Int, message: String) : Exception {
    val code: Int
}
