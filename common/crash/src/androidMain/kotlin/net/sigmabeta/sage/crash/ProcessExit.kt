package net.sigmabeta.sage.crash

import android.annotation.TargetApi
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.InputStream

/**
 * What [ExitInfoCrashes] reads of an `ApplicationExitInfo`, which only a device can make. Its description
 * and the rest are left out on purpose: they are free text or say nothing about the crash.
 */
internal class ProcessExit(
    /** One of `ApplicationExitInfo`'s `REASON_` constants. */
    val reason: Int,
    val timestampMs: Long,
    val processName: String,
    /** Opens what the system recorded about the exit; null if there is nothing (any more). */
    val openTrace: () -> InputStream?,
)

/**
 * The exits Android remembers of this app's package. Only call it from API 30 on: older versions have
 * neither the method nor the class, and don't load this file's class as long as nothing calls it.
 */
@TargetApi(Build.VERSION_CODES.R)
internal fun processExits(context: Context): List<ProcessExit> =
    // The package is named because another one can share the app's user id. 0 and 0: any process, no limit.
    context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(context.packageName, 0, 0)
        .map { exit -> ProcessExit(exit.reason, exit.timestamp, exit.processName) { exit.traceInputStream } }
