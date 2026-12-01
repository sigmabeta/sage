package net.sigmabeta.sage.perfbench

import org.junit.Assert.assertEquals
import org.junit.Test

class FixtureHashTest {
    @Test
    fun `compares runs whose fixture hashes match`() {
        val outcome = compareRuns(run("abc", 10.0), run("abc", 8.0))

        assertIs<DiffOutcome.Compared>(outcome)
    }

    @Test
    fun `compares runs that both have no fixture hash`() {
        assertIs<DiffOutcome.Compared>(compareRuns(run(null, 10.0), run(null, 8.0)))
    }

    @Test
    fun `refuses when the fixture hashes differ`() {
        val refused = assertIs<DiffOutcome.Refused>(compareRuns(run("abc", 10.0), run("def", 8.0)))

        assertEquals(DiffRefusal.FixtureHashMismatch("abc", "def"), refused.reason)
    }

    @Test
    fun `refuses when only the baseline has a fixture hash`() {
        val refused = assertIs<DiffOutcome.Refused>(compareRuns(run("abc", 10.0), run(null, 8.0)))

        assertEquals(DiffRefusal.FixtureHashMismatch("abc", null), refused.reason)
        assertEquals(
            "fixture hash differs (baseline abc, current has none) — the runs were not measured over the same fixture",
            refused.reason.message,
        )
    }

    @Test
    fun `refuses when only the current run has a fixture hash`() {
        val refused = assertIs<DiffOutcome.Refused>(compareRuns(run(null, 10.0), run("abc", 8.0)))

        assertEquals(DiffRefusal.FixtureHashMismatch(null, "abc"), refused.reason)
    }

    @Test
    fun `refuses to merge recordings of different fixtures into a baseline`() {
        val refused = assertIs<BaselineOutcome.Refused>(medianBaseline(listOf(run("abc", 10.0), run("def", 9.0))))

        assertIs<DiffRefusal.FixtureHashMismatch>(refused.reason)
    }

    private fun run(fixtureHash: String?, p50: Double) = PerfResult(
        generated = "2026-11-11T12:00:00+00:00",
        config = PerfConfig(scenarios = listOf("a")),
        machine = DeviceFingerprint("Google", "Pixel 8", "AP1A", "arm64-v8a", "none", "0.1.0"),
        axes = mapOf("ui" to UiAxis(UiAxisConfig(5), listOf(UiResult("a", 10, p50, p50, p50)))),
        fixtureHash = fixtureHash,
    )
}
