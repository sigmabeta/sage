package net.sigmabeta.sage.crash

import net.sigmabeta.sage.telemetry.TelemetryCrashFields
import net.sigmabeta.sage.telemetry.TelemetryErrorForwarder

/**
 * What may be sent of the thread name in a tombstone. That is the kernel's, which has room for 15 bytes. Of
 * a longer name with a dot in it ART keeps the end (`SetThreadName` in `libartbase/base/utils.cc`), so
 * `OkHttp https://zelda-server/...` is `elda-server/...` there, and nothing marks it as an address any more.
 *
 * So a name is sent only if it fits, and thus is whole, and has no character an address or a path needs; or
 * if it is one of [COMMON_NAMES]. Any other is `unknown`, an app's own long name too.
 */
internal fun nativeThreadName(name: String): String {
    val isWhole = name.encodeToByteArray().size < KERNEL_LIMIT && PLAIN_NAME.matches(name)
    val isKnown = COMMON_NAMES.matches(name) || name.startsWith(OKHTTP)
    // This reduces a name that starts with OkHttp to that word.
    return if (isWhole || isKnown) TelemetryCrashFields.threadName(name) else TelemetryErrorForwarder.UNKNOWN_OPERATION
}

private const val KERNEL_LIMIT = 15
private const val OKHTTP = "OkHttp"

// debuggerd trims the name, so a cut one can be shorter than the limit. But it was then cut at a space, and
// any address in it still has its dot, slash or colon.
private val PLAIN_NAME = Regex("""[A-Za-z0-9_#()\[\]-]+(?: [A-Za-z0-9_#()\[\]-]+)*""")

/** Threads of Android, Java and coroutines, as the kernel has them: most are cut. */
private val COMMON_NAMES = Regex(
    """DefaultDispatch|DefaultExecutor|FinalizerDaemon|FinalizerWatchd|ReferenceQueueD|Jit thread pool|""" +
        """pool-\d+-thread-\d*|binder:\d+_[0-9A-F]+""",
)
