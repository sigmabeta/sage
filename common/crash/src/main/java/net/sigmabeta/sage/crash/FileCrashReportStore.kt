package net.sigmabeta.sage.crash

import kotlinx.serialization.json.Json
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.telemetry.withoutTelemetry
import java.io.File

/**
 * The [CrashReportStore] over the directory a [FileCrashReporter] writes to. A report from a newer build
 * with more fields still reads; a corrupt file is logged and skipped, so it can't hide the others.
 */
class FileCrashReportStore(
    private val crashDir: File,
    hatchet: Hatchet,
) : CrashReportStore {
    private val hatchet = hatchet.withoutTelemetry()
    private val json = Json { ignoreUnknownKeys = true }

    override fun list(): List<CrashReport> =
        CrashReportFiles.reportsIn(crashDir).mapNotNull(::read).sortedByDescending { it.timestampMs }

    override fun clear() {
        CrashReportFiles.reportsIn(crashDir).forEach { it.delete() }
    }

    private fun read(file: File): CrashReport? =
        runCatching { json.decodeFromString(CrashReport.serializer(), file.readText()) }
            .onFailure { hatchet.e("Could not read crash report ${file.name}: $it") }
            .getOrNull()
}
