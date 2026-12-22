package net.sigmabeta.sage.android.logging

import android.util.Log
import net.sigmabeta.sage.logging.BuildConfig
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.StackTagHatchet

/**
 * A [Hatchet] that writes to logcat, deriving its tag from the calling stack frame.
 *
 * Emits nothing unless `enabled`, which defaults to this module's [BuildConfig.DEBUG] so the
 * app's release builds write nothing to logcat. Errors are recorded in [recentErrors] either way.
 * An error with no caller frame is recorded under `fallbackTag`. Open so an app can subclass it; tags
 * still resolve to the app's calling code.
 *
 * Pass `enabled = true` to force output from a consumer that
 * resolves this module to its **release** variant and so would inherit `BuildConfig.DEBUG = false`
 * — e.g. the `:benchmark` module, whose `benchmark` build type is debuggable but whose dependency
 * on `:android:logging` matches the release variant (its `matchingFallbacks`).
 */
open class AndroidHatchet internal constructor(
    enabled: Boolean,
    fallbackTag: String,
    private val output: LogOutput,
    stackOf: (Throwable) -> Array<StackTraceElement>,
) : StackTagHatchet(enabled, fallbackTag, stackOf) {
    constructor(enabled: Boolean = BuildConfig.DEBUG, fallbackTag: String = DEFAULT_FALLBACK_TAG) :
        this(enabled, fallbackTag, LogcatOutput, Throwable::getStackTrace)

    /** For a subclass whose tests need a stack of their own. */
    protected constructor(
        enabled: Boolean,
        fallbackTag: String,
        stackOf: (Throwable) -> Array<StackTraceElement>,
    ) : this(enabled, fallbackTag, LogcatOutput, stackOf)

    /** Sends [line] to [output], split at newlines and into chunks that fit logcat's limit. */
    override fun write(severity: Int, tag: String?, line: String) {
        if (line.length < MAX_LOG_LENGTH) {
            output.write(severity, tag, line)
            return
        }

        // Split by line, then ensure each line can fit into Log's maximum length.
        var index = 0
        val length = line.length

        while (index < length) {
            var newline = line.indexOf('\n', index)
            newline = if (newline != -1) newline else length

            do {
                val end = newline.coerceAtMost(index + MAX_LOG_LENGTH)
                output.write(severity, tag, line.substring(index, end))
                index = end
            } while (index < newline)

            index++
        }
    }

    private companion object {
        const val MAX_LOG_LENGTH = 4000
        const val DEFAULT_FALLBACK_TAG = "SAGE"
    }
}

/** Where [AndroidHatchet] sends finished lines. Internal so tests can observe output. */
internal fun interface LogOutput {
    fun write(severity: Int, tag: String?, line: String)
}

private object LogcatOutput : LogOutput {
    override fun write(severity: Int, tag: String?, line: String) {
        if (severity == Log.ASSERT) {
            Log.wtf(tag, line)
        } else {
            Log.println(severity, tag, line)
        }
    }
}
