package net.sigmabeta.sage.crash

/** Keeps a [CrashReport] of every uncaught exception, for [CrashReportStore] to read back. */
interface CrashReporter {
    /**
     * Installs the process-wide uncaught-exception handler. The handler that was installed before it still
     * runs, so the platform's own crash behaviour is unchanged. A second call does nothing.
     */
    fun install()
}
