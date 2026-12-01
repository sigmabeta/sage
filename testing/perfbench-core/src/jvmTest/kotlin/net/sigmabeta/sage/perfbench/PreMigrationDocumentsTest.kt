package net.sigmabeta.sage.perfbench

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Documents written by sage-sample before this harness moved into SAGE (one Pixel 7: three UI
 * recording passes, the UI baseline merged from them, a startup baseline, and a startup diff).
 * They must stay readable, and writing them back must not change a byte.
 */
class PreMigrationDocumentsTest {
    @Test
    fun `reads the pre-migration ui and startup baselines`() {
        val ui = decode("baseline-ui.json")
        val startup = decode("baseline-startup.json")

        assertEquals("Pixel 7", ui.machine.model)
        assertEquals(4, (ui.axes.getValue("ui") as UiAxis).results.size)
        val startupScenarios = (startup.axes.getValue("startup") as StartupAxis).results.map { it.scenario }
        assertEquals(listOf("startup.cold", "startup.warm"), startupScenarios)
        assertEquals(null, ui.fixtureHash)
        assertEquals(null, ui.provenance)
    }

    @Test
    fun `writes every pre-migration result back byte for byte`() {
        val names = listOf(
            "baseline-ui.json",
            "baseline-startup.json",
            "record-01-ui.json",
            "record-02-ui.json",
            "record-03-ui.json",
        )
        names.forEach { name ->
            assertEquals(name, text(name).trimEnd(), PerfbenchJson.encodeToString(decode(name)))
        }
    }

    @Test
    fun `reads and writes back a pre-migration diff report`() {
        val raw = text("diff-startup.json").trimEnd()

        val report = PerfbenchJson.decodeFromString<DiffReport>(raw)

        assertEquals("startup", report.axes.single().axis)
        assertEquals(DEFAULT_REGRESSION_THRESHOLD, report.threshold, 0.0)
    }

    @Test
    fun `recomputes the pre-migration baseline from its three recordings`() {
        val recordings = listOf("record-01-ui.json", "record-02-ui.json", "record-03-ui.json").map(::decode)

        val merged = assertIs<BaselineOutcome.Merged>(medianBaseline(recordings))

        assertEquals(text("baseline-ui.json").trimEnd(), PerfbenchJson.encodeToString(merged.result))
    }

    @Test
    fun `compares a pre-migration recording against its baseline`() {
        val baseline = decode("baseline-ui.json")
        val current = decode("record-01-ui.json")

        val compared = assertIs<DiffOutcome.Compared>(compareRuns(baseline, current))

        assertEquals(listOf("ui"), compared.report.axes.map { it.axis })
        assertEquals(4, compared.report.axes.single().scenarios.size)
    }

    @Test
    fun `refuses a ui baseline against a startup baseline`() {
        val refused = compareRuns(decode("baseline-ui.json"), decode("baseline-startup.json"))

        assertIs<DiffOutcome.Refused>(refused)
    }

    private fun text(name: String): String =
        checkNotNull(javaClass.getResource("/premigration/$name")) { "missing test document $name" }.readText()

    private fun decode(name: String): PerfResult = PerfbenchJson.decodeFromString(text(name))
}
