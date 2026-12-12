package net.sigmabeta.sage.pdf

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * Runs [open] on [context] and returns what it opened. If the caller is cancelled after [open] has
 * finished but before the caller resumes, `withContext` throws and the result would be lost: it is
 * closed instead, and the cancellation rethrown.
 */
internal suspend fun <T : AutoCloseable> openOn(context: CoroutineContext, open: suspend CoroutineScope.() -> T): T {
    var opened: T? = null
    return try {
        withContext(context) { open().also { opened = it } }
    } catch (cancelled: CancellationException) {
        opened?.close()
        throw cancelled
    }
}
