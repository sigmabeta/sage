package net.sigmabeta.sage.perfbench

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Result documents written before this harness moved into SAGE (one Pixel 7: four UI runs and one
 * startup run). They must stay readable, and writing them back must not change a byte.
 */
class PreMigrationDocumentsTest {
    @Test
    fun `reads the pre-migration ui and startup documents`() {
        val ui = decode("ui-median.json")
        val startup = decode("startup.json")

        assertEquals("Pixel 7", ui.machine.model)
        assertEquals(4, (ui.axes.getValue("ui") as UiAxis).results.size)
        val startupScenarios = (startup.axes.getValue("startup") as StartupAxis).results.map { it.scenario }
        assertEquals(listOf("startup.cold", "startup.warm"), startupScenarios)
        assertEquals(null, ui.fixtureHash)
        assertEquals(null, ui.provenance)
        assertEquals(null, ui.machine.androidRelease)
        assertEquals(null, ui.machine.rom)
    }

    @Test
    fun `writes every pre-migration result back byte for byte`() {
        val names = listOf(
            "ui-median.json",
            "startup.json",
            "ui-01.json",
            "ui-02.json",
            "ui-03.json",
        )
        names.forEach { name ->
            assertEquals(name, text(name).trimEnd(), PerfbenchJson.encodeToString(decode(name)))
        }
    }

    private fun text(name: String): String =
        checkNotNull(javaClass.getResource("/premigration/$name")) { "missing test document $name" }.readText()

    private fun decode(name: String): PerfResult = PerfbenchJson.decodeFromString(text(name))
}
