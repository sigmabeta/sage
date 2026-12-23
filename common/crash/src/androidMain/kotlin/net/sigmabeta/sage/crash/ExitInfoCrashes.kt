package net.sigmabeta.sage.crash

import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import net.sigmabeta.sage.telemetry.TelemetryCrash
import net.sigmabeta.sage.telemetry.TelemetryCrashFields
import net.sigmabeta.sage.telemetry.TelemetryErrorForwarder
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * The native crashes and ANRs Android recorded for this app, as a [CrashSource]. It has nothing below
 * API 30, which keeps no such record.
 *
 * Only a crash's structure is read: the signal, the crashing thread's name and its frames (see [Tombstone] and
 * [AnrTrace]). The exit's description and an abort message are free text and are never read.
 *
 * An exception's crash is recorded too, but the crash files already have it. A process that isn't named after
 * the app, such as a WebView's renderer, is not the app's own code, so its exits are left out.
 */
class ExitInfoCrashes internal constructor(
    private val packageName: String,
    private val sdkInt: Int,
    private val exits: () -> List<ProcessExit>,
) : CrashSource {
    constructor(context: Context) : this(context.packageName, Build.VERSION.SDK_INT, { processExits(context) })

    override val markerKey: String = MARKER_KEY

    override fun crashes(): List<DatedCrash> {
        if (sdkInt < Build.VERSION_CODES.R) return emptyList()
        return exits().filter { isOwnProcess(it.processName) }
            .mapNotNull { exit -> crashOf(exit)?.let { DatedCrash(exit.timestampMs, it) } }
    }

    private fun isOwnProcess(name: String) = name == packageName || name.startsWith("$packageName:")

    // The constants are compiled in, so this doesn't load ApplicationExitInfo.
    private fun crashOf(exit: ProcessExit): TelemetryCrash? = when (exit.reason) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> nativeCrash(readTrace(exit, Tombstone::read))
        ApplicationExitInfo.REASON_ANR -> anr(readTrace(exit) { AnrTrace.mainThreadFrames(it.decodeToString()) })
        else -> null
    }

    private fun nativeCrash(tombstone: Tombstone?) = TelemetryCrash(
        exceptionClass = tombstone?.signal ?: UNKNOWN_SIGNAL,
        thread = tombstone?.threadName?.takeIf(String::isNotBlank)?.let(TelemetryCrashFields::threadName)
            ?: TelemetryErrorForwarder.UNKNOWN_OPERATION,
        stack = TelemetryCrashFields.stack(tombstone?.frames.orEmpty()),
        // Only the dead process knew them; the logger's are this launch's.
        recentErrors = emptyList(),
    )

    private fun anr(frames: List<String>?) = TelemetryCrash(
        exceptionClass = ANR,
        thread = MAIN_THREAD,
        stack = TelemetryCrashFields.stack(frames.orEmpty()),
        recentErrors = emptyList(),
    )

    /** What [read] makes of the exit's trace. Null without one, or if it fails: the crash is sent all the same. */
    private fun <T> readTrace(exit: ProcessExit, read: (ByteArray) -> T): T? =
        runCatching { exit.openTrace()?.use(::readUpToLimit)?.let(read) }.getOrNull()

    /** The first [MAX_TRACE_BYTES] of [stream], or what there is before it fails. */
    private fun readUpToLimit(stream: InputStream): ByteArray {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (bytes.size() < MAX_TRACE_BYTES) {
            val count = runCatching { stream.read(buffer) }.getOrDefault(-1)
            if (count < 0) break
            bytes.write(buffer, 0, count)
        }
        return bytes.toByteArray()
    }

    companion object {
        const val MARKER_KEY = "telemetry.exit_info.reported_through_ms"

        private const val ANR = "ANR"
        private const val MAIN_THREAD = "main"
        private const val UNKNOWN_SIGNAL = "NativeCrash"

        /** Enough for the threads of a large app; what follows them in a tombstone isn't used. */
        private const val MAX_TRACE_BYTES = 2 * 1024 * 1024
    }
}
