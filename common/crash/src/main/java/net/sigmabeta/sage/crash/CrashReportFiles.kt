package net.sigmabeta.sage.crash

import java.io.File

/** What a report's file is called, shared by the writer and the reader. Installed apps have such files. */
internal object CrashReportFiles {
    private val NAME = Regex("""crash-(\d+)\.json""")

    fun fileName(timestampMs: Long): String = "crash-$timestampMs.json"

    /** The report files in [dir], newest first; empty if it is missing or unreadable. */
    fun reportsIn(dir: File): List<File> =
        dir.listFiles { file -> file.isFile && NAME.matches(file.name) }.orEmpty().sortedByDescending(::timestampOf)

    private fun timestampOf(file: File): Long =
        NAME.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
}
