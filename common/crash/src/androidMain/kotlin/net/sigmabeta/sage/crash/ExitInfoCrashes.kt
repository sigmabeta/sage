package net.sigmabeta.sage.crash

import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import net.sigmabeta.sage.telemetry.TelemetryCrash

/**
 * The native crashes and ANRs Android recorded for this app, as a [CrashSource]. It has nothing below
 * API 30, which keeps no such record.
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
        ApplicationExitInfo.REASON_CRASH_NATIVE -> TelemetryCrash("NativeCrash", "unknown", "", emptyList())
        ApplicationExitInfo.REASON_ANR -> TelemetryCrash("ANR", "main", "", emptyList())
        else -> null
    }

    companion object {
        const val MARKER_KEY = "telemetry.exit_info.reported_through_ms"
    }
}
