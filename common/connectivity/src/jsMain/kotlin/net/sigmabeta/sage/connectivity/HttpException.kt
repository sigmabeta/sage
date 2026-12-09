package net.sigmabeta.sage.connectivity

actual class HttpException actual constructor(
    actual val code: Int,
    message: String,
    actual val retryAfterMs: Long?,
) : Exception(message)
