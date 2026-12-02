package net.sigmabeta.sage.android.firstcontent

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Passes the first call on to [report] and swallows the rest, from any thread.
 *
 * Every image-bearing row asks its host to report first content as it composes, but Android records
 * only the first `reportFullyDrawn()`; a second one adds a log line and nothing else. The guard is
 * claimed before [report] runs, so a [report] that throws is not retried.
 */
internal class OnceReporter(private val report: () -> Unit) : () -> Unit {
    private val reported = AtomicBoolean(false)

    override fun invoke() {
        if (reported.compareAndSet(false, true)) report()
    }
}
