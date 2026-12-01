package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.sigmabeta.sage.perfbench.DeviceFingerprint
import net.sigmabeta.sage.perfbench.PerfbenchJson
import net.sigmabeta.sage.perfbench.UiAxis
import net.sigmabeta.sage.perfbench.UiResult

class AxisAccumulatorTest {
    private val machine = DeviceFingerprint("M", "Model", "build", "arm64-v8a", "none", "1.0")

    private fun result(id: String, p50: Double = 1.0) = UiResult(id, 10, p50, p50, p50)

    @Test
    fun severalScenariosLandInOneDocument() {
        val acc = AxisAccumulator.ui(iterations = 5)
        acc.add(result("ui.a"))
        acc.add(result("ui.b"))
        val doc = acc.toPerfResult("now", machine)
        assertEquals(listOf("ui.a", "ui.b"), doc.config.scenarios)
        val axis = assertIs<UiAxis>(doc.axes.getValue("ui"))
        assertEquals(5, axis.config.iterations)
        assertEquals(listOf("ui.a", "ui.b"), axis.results.map { it.scenario })
        assertNull(doc.fixtureHash)
    }

    @Test
    fun rerunningAScenarioReplacesItWithoutReordering() {
        val acc = AxisAccumulator.ui(3)
        acc.add(result("ui.a", 1.0))
        acc.add(result("ui.b"))
        acc.add(result("ui.a", 9.0))
        val axis = assertIs<UiAxis>(acc.toPerfResult("now", machine).axes.getValue("ui"))
        assertEquals(listOf("ui.a", "ui.b"), axis.results.map { it.scenario })
        assertEquals(9.0, axis.results.first().frameP50Ms)
    }

    @Test
    fun fixtureHashAndProvenanceReachTheDocument() {
        val acc = AxisAccumulator.ui(3)
        acc.add(result("ui.a"))
        val provenance = buildJsonObject { put("commit", "abc") }
        val json = PerfbenchJson.encodeToString(acc.toPerfResult("now", machine, "hash1", provenance))
        assertEquals(true, "\"fixture_hash\": \"hash1\"" in json || "\"fixture_hash\":\"hash1\"" in json)
        assertEquals(true, "provenance" in json)
    }

    @Test
    fun emptyAccumulatorWritesNothing() {
        assertFailsWith<IllegalStateException> { AxisAccumulator.startup(3).toPerfResult("now", machine) }
    }

    @Test
    fun oneFailingScenarioDoesNotStopTheOthersButNothingIsReturnedForWriting() {
        val ran = mutableListOf<String>()
        val outcome = runScenarios(listOf("a", "b", "c"), { it }) { id ->
            ran += id
            check(id != "b") { "did not return" }
            id
        }
        assertEquals(listOf("a", "b", "c"), ran)
        assertEquals(listOf("a", "c"), outcome.results)
        val failure = assertFailsWith<AssertionError> { outcome.completedOrThrow() }
        assertEquals(true, "b: did not return" in failure.message.orEmpty())
    }

    @Test
    fun everyScenarioCompletingReleasesTheResults() {
        val outcome = runScenarios(listOf("a", "b"), { it }) { it.uppercase() }
        assertEquals(listOf("A", "B"), outcome.completedOrThrow())
    }
}
