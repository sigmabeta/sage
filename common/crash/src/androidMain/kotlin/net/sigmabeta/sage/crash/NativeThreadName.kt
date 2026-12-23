package net.sigmabeta.sage.crash

import net.sigmabeta.sage.telemetry.TelemetryErrorForwarder

/**
 * What may be sent of the thread name in a tombstone: one of [COMMON_NAMES], or `OkHttp` for a name that starts with
 * it. Any other is `unknown`, an app's own names included.
 *
 * The tombstone has the kernel's name, which has room for 15 bytes. Of a longer name with a dot in it ART keeps the
 * end (`SetThreadName` in `libartbase/base/utils.cc`), and debuggerd trims that. So
 * `OkHttp https://zelda-server/...` is `elda-server/...` there, and a path's end can be a single short word.
 * Neither its characters nor its length tell such a piece of an address or a path from a name.
 */
internal fun nativeThreadName(name: String): String = when {
    COMMON_NAMES.matches(name) -> name
    name.startsWith(OKHTTP) -> OKHTTP
    else -> TelemetryErrorForwarder.UNKNOWN_OPERATION
}

private const val OKHTTP = "OkHttp"

/**
 * Threads of Android, Java and coroutines, as the kernel has them: most are cut. Each is a fixed text, with nothing
 * but a number in it that varies, and none could reasonably be the end of an address, a path or a title.
 */
private val COMMON_NAMES = Regex(
    """RenderThread|HeapTaskDaemon|FinalizerDaemon|FinalizerWatchd|ReferenceQueueD|Jit thread pool|""" +
        """DefaultDispatch|DefaultExecutor|AsyncTask #\d+|pool-\d+-thread-\d*|binder:\d+_[0-9A-F]+""",
)
