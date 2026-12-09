package net.sigmabeta.sage.connectivity

import java.io.IOException

actual class HttpException actual constructor(
    actual val code: Int,
    message: String,
    actual val retryAfterMs: Long?,
) : IOException(message)
