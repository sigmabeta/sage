package net.sigmabeta.sage.crash

import kotlinx.serialization.json.Json
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.atomicfiles.AtomicFiles
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.HatchetError
import net.sigmabeta.sage.telemetry.withoutTelemetry
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The [CrashReporter] for Android, desktop and server: each uncaught exception becomes a file
 * `crash-<epoch ms>.json` in [crashDir], and the newest [MAX_REPORTS] are kept.
 *
 * The process may be dying, so the handler writes on the crashing thread and is done before the handler
 * installed before it runs. `Storage` can't be used here: its saves may still be pending when the process
 * ends. Nothing that fails in the handler, the logger included, keeps the previous handler from running.
 */
class FileCrashReporter(
    private val crashDir: File,
    private val appInfo: AppInfo,
    hatchet: Hatchet,
    private val now: () -> Long = System::currentTimeMillis,
) : CrashReporter {
    private val hatchet = hatchet.withoutTelemetry()
    private val installed = AtomicBoolean(false)
    private val json = Json { prettyPrint = true }

    override fun install() {
        if (!installed.compareAndSet(false, true)) return

        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: PrintingHandler
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            keep(thread, throwable)
            previous.uncaughtException(thread, throwable)
        }
    }

    /** Never throws. */
    private fun keep(thread: Thread, throwable: Throwable) {
        val failure = runCatching { write(reportOf(thread, throwable)) }.exceptionOrNull() ?: return
        runCatching { hatchet.e("Could not write a crash report: $failure") }.getOrDefault(Unit)
    }

    private fun reportOf(thread: Thread, throwable: Throwable) = CrashReport(
        timestampMs = now(),
        threadName = thread.name,
        exceptionClass = throwable.javaClass.name,
        message = throwable.message,
        stackTrace = throwable.stackTraceToString(),
        appVersionName = appInfo.versionName,
        appVersionCode = appInfo.versionCode,
        appBuildBranch = appInfo.buildBranch,
        isDebugBuild = appInfo.isDebug,
        recentErrors = hatchet.recentErrors.map(::recentError),
    )

    private fun recentError(error: HatchetError) = CrashReport.RecentError(
        timestampMs = error.timestamp,
        tag = error.tag,
        thread = error.thread,
        message = error.message,
    )

    private fun write(report: CrashReport) {
        crashDir.mkdirs()
        val target = File(crashDir, CrashReportFiles.fileName(report.timestampMs))
        AtomicFiles.write(target.toPath(), json.encodeToString(CrashReport.serializer(), report).encodeToByteArray())
        CrashReportFiles.reportsIn(crashDir).drop(MAX_REPORTS).forEach { it.delete() }
    }

    /** What the JVM does with no default handler, which it stops doing once there is one. */
    private object PrintingHandler : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            System.err.println("Exception in thread \"${thread.name}\" ${throwable.stackTraceToString()}")
        }
    }

    private companion object {
        const val MAX_REPORTS = 20
    }
}
