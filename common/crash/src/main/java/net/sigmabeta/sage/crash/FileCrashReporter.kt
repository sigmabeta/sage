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
 * `crash-<epoch ms>.json` in [crashDir], and the newest [MAX_REPORTS] are kept, those
 * dated in the future going first.
 *
 * The process may be dying, so the handler writes on the crashing thread and is done before the handler
 * installed before it runs. `Storage` can't be used here: its saves may still be pending when the process
 * ends. Nothing that fails in the handler, the logger or running out of memory included, keeps the previous
 * handler from running.
 */
class FileCrashReporter internal constructor(
    private val crashDir: File,
    private val appInfo: AppInfo,
    hatchet: Hatchet,
    private val now: () -> Long,
    private val buildStack: (Throwable) -> String,
) : CrashReporter {
    constructor(
        crashDir: File,
        appInfo: AppInfo,
        hatchet: Hatchet,
        now: () -> Long = System::currentTimeMillis,
    ) : this(crashDir, appInfo, hatchet, now, ::structuralStack)

    private val hatchet = hatchet.withoutTelemetry()
    private val installed = AtomicBoolean(false)
    private val json = Json { prettyPrint = true }

    override fun install() {
        if (!installed.compareAndSet(false, true)) return

        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: PrintingHandler
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                keep(thread, throwable)
            } finally {
                previous.uncaughtException(thread, throwable)
            }
        }
    }

    // Throws only if even handling a failure fails, as when memory has run out.
    private fun keep(thread: Thread, throwable: Throwable) {
        val failure = runCatching { write(reportOf(thread, throwable)) }.exceptionOrNull() ?: return
        hatchet.e("Could not write a crash report: $failure")
    }

    private fun reportOf(thread: Thread, throwable: Throwable): CrashReport {
        // Empty, not null, if it can't be built: null means an older file, whose printed stack is sent.
        val structuralStack = runCatching { buildStack(throwable) }.getOrDefault("")
        return CrashReport(
            timestampMs = now(),
            threadName = thread.name,
            exceptionClass = throwable.javaClass.name,
            // An exception's own code, and the app's logger: if one fails, the rest is still worth keeping.
            message = runCatching { throwable.message }.getOrNull(),
            stackTrace = runCatching { throwable.stackTraceToString() }.getOrDefault(structuralStack),
            appVersionName = appInfo.versionName,
            appVersionCode = appInfo.versionCode,
            appBuildBranch = appInfo.buildBranch,
            isDebugBuild = appInfo.isDebug,
            recentErrors = runCatching { hatchet.recentErrors }.getOrDefault(emptyList()).map(::recentError),
            structuralStack = structuralStack,
        )
    }

    private fun recentError(error: HatchetError) = CrashReport.RecentError(
        timestampMs = error.timestamp,
        tag = error.tag,
        thread = error.thread,
        message = error.message,
    )

    // One at a time, so two threads crashing together can't pick the same name.
    @Synchronized
    private fun write(report: CrashReport) {
        crashDir.mkdirs()
        // The time names the file, so a second crash in one millisecond is stamped with the next free one.
        val timestampMs = generateSequence(report.timestampMs) { it + 1 }.first { !fileFor(it).isFile }
        val stamped = json.encodeToString(CrashReport.serializer(), report.copy(timestampMs = timestampMs))
        val written = fileFor(timestampMs)
        AtomicFiles.write(written.toPath(), stamped.encodeToByteArray())
        prune(keep = written)
    }

    // A file dated in the future is from before the clock was moved back, so it is no newer than the others.
    private fun prune(keep: File) {
        val now = now()
        val (future, past) = CrashReportFiles.reportsIn(crashDir).filter { it != keep }
            .partition { CrashReportFiles.timestampOf(it) > now }
        (past + future).drop(MAX_REPORTS - 1).forEach { it.delete() }
    }

    private fun fileFor(timestampMs: Long) = File(crashDir, CrashReportFiles.fileName(timestampMs))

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
