package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ScenarioSelectionTest {
    private val mine = listOf("ui.a", "ui.b")
    private val everything = listOf("ui.a", "ui.b", "startup.cold")

    private fun select(scenario: String?) = selectScenarios(BenchArgs(scenario = scenario), mine, { it }, everything)

    @Test
    fun noArgumentRunsEverything() {
        assertEquals(ScenarioSelection.Run(mine), select(null))
    }

    @Test
    fun namedScenarioOfThisClassRunsAlone() {
        assertEquals(ScenarioSelection.Run(listOf("ui.b")), select("ui.b"))
    }

    @Test
    fun scenarioOfAnotherClassSkipsThisOne() {
        assertEquals(ScenarioSelection.OtherClass, select("startup.cold"))
    }

    @Test
    fun unknownScenarioFailsLoudlyAndListsTheKnownOnes() {
        val unknown = assertIs<ScenarioSelection.Unknown>(select("ui.typo"))
        assertEquals("ui.typo", unknown.id)
        assertEquals(everything.sorted(), unknown.known)
    }

    @Test
    fun withoutASuiteWideListAnUnlistedIdIsUnknownEvenForSiblingClasses() {
        val selection = selectScenarios(BenchArgs(scenario = "startup.cold"), mine, { it }, emptyList())
        assertIs<ScenarioSelection.Unknown>(selection)
    }
}
