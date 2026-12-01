package net.sigmabeta.sage.images.coil

import coil3.util.Logger
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.Severity

/**
 * Bridges Coil's [Logger] into [Hatchet] and [Analytics].
 *
 * A call that carries a throwable, or whose message names an `Exception`, is logged at
 * [Severity.ERROR] and reported to [analytics] as a failed `ImageLoading` operation; every other
 * call is logged at the Hatchet severity that matches its Coil level.
 *
 * [minLevel] is the caller's choice. Coil logs each cache check, pipeline stage and request
 * lifecycle event at [Logger.Level.Verbose], which is noisy enough on some platforms to be visible
 * while scrolling, so an app that doesn't want that passes [Logger.Level.Warn]. Failures still reach
 * [Hatchet] and [Analytics] whenever Coil emits them.
 *
 * Plain commonMain code, so every target can use it; there is no dependency injection here, an
 * app's graph provides the instance.
 */
class HatchetCoilLogger(
    private val hatchet: Hatchet,
    private val analytics: Analytics,
    override var minLevel: Logger.Level,
) : Logger {
    override fun log(tag: String, level: Logger.Level, message: String?, throwable: Throwable?) {
        if (throwable != null || message?.contains("Exception") == true) {
            val errorString = message ?: throwable?.message ?: "Unknown error."
            hatchet.log(Severity.ERROR, errorString)
            analytics.logError(
                failedOperationName = "ImageLoading",
                errorString = errorString,
                error = throwable ?: RuntimeException(message?.substringAfter("java.")),
            )
        } else {
            hatchet.log(level.severity(), message ?: "Somehow a blank message")
        }
    }
}

private fun Logger.Level.severity(): Int = when (this) {
    Logger.Level.Verbose -> Severity.VERBOSE
    Logger.Level.Debug -> Severity.DEBUG
    Logger.Level.Info -> Severity.INFO
    Logger.Level.Warn -> Severity.WARN
    Logger.Level.Error -> Severity.ERROR
}
