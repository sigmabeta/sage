package net.sigmabeta.sage.crash

/** Reads back what a [CrashReporter] kept, in this run or an earlier one. Blocking; call it off the main thread. */
interface CrashReportStore {
    /** Every stored report, newest first. A corrupt or unreadable one is skipped. */
    fun list(): List<CrashReport>

    /** Deletes every stored report. */
    fun clear()
}
