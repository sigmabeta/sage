package net.sigmabeta.sage.crash

import net.sigmabeta.sage.telemetry.TelemetryCrashFields
import net.sigmabeta.sage.telemetry.TelemetryErrorForwarder

/**
 * What may be sent of the thread name in a tombstone. That is the kernel's, which has room for 15 bytes. Of
 * a longer name with a dot in it ART keeps the end (`SetThreadName` in `libartbase/base/utils.cc`), so
 * `OkHttp https://zelda-server/...` is `elda-server/...` there, and `Reader /mnt/a.b/My Secret Title 1` is
 * ` Secret Title 1`. Nothing marks either as a piece of an address or a path any more.
 *
 * So a name is sent only if it is whole, one word, and has no character an address or a path needs; or if it
 * is one of [COMMON_NAMES]. Any other is `unknown`, an app's own long name too. A thread named after a bare
 * one-word host or file can't be told from any other.
 */
internal fun nativeThreadName(name: String): String {
    val isWhole = name.encodeToByteArray().size <= LONGEST_WHOLE_NAME && ONE_WORD.matches(name)
    val isKnown = COMMON_NAMES.matches(name) || name.startsWith(OKHTTP)
    // This reduces a name that starts with OkHttp to that word.
    return if (isWhole || isKnown) TelemetryCrashFields.threadName(name) else TelemetryErrorForwarder.UNKNOWN_OPERATION
}

// A cut name has 15 bytes, but debuggerd trims it, so one cut at a space has 14: a path's last word, for one.
private const val LONGEST_WHOLE_NAME = 13
private const val OKHTTP = "OkHttp"

private val ONE_WORD = Regex("""[A-Za-z0-9_#()\[\]-]+""")

/** Threads of Android, Java and coroutines, as the kernel has them: most are cut. */
private val COMMON_NAMES = Regex(
    """DefaultDispatch|DefaultExecutor|FinalizerDaemon|FinalizerWatchd|ReferenceQueueD|HeapTaskDaemon|""" +
        """Jit thread pool|AsyncTask #\d+|pool-\d+-thread-\d*|binder:\d+_[0-9A-F]+""",
)
