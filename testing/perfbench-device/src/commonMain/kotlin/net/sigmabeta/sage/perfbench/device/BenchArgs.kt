package net.sigmabeta.sage.perfbench.device

/** The instrumentation argument that sets the measured iterations per Scenario. */
const val ITERATIONS_ARG = "net.sigmabeta.sage.perfbench.iterations"

/** The instrumentation argument that restricts a run to one Scenario id. */
const val SCENARIO_ARG = "net.sigmabeta.sage.perfbench.scenario"

/**
 * The argument name sage-sample's benchmark already read, kept as an alias so documented commands
 * (`-Pandroid.testInstrumentationRunnerArguments.scenario=<id>`) keep working. [SCENARIO_ARG]
 * wins.
 */
const val LEGACY_SCENARIO_ARG = "scenario"

/** Measured iterations per Scenario when [ITERATIONS_ARG] is not given. */
const val DEFAULT_ITERATIONS = 5

/**
 * The run-wide options an instrumentation run was started with.
 *
 * [scenario] is a Scenario id: every other Scenario is skipped (by assumption, before any device
 * work, or for the whole class when it owns none of them), which is the fast way to tune one recipe
 * without paying for the whole suite.
 */
data class BenchArgs(
    val iterations: Int = DEFAULT_ITERATIONS,
    val scenario: String? = null,
) {
    init {
        require(iterations > 0) { "$ITERATIONS_ARG must be positive, was $iterations" }
    }

    /** Whether the Scenario with [id] is part of this run. */
    fun runs(id: String): Boolean = scenario == null || scenario == id

    companion object {
        /** Reads the options from instrumentation arguments; a blank value counts as absent. */
        fun parse(arguments: Map<String, String?>): BenchArgs {
            val iterations = arguments[ITERATIONS_ARG]?.takeIf { it.isNotBlank() }?.let { raw ->
                requireNotNull(raw.trim().toIntOrNull()) { "$ITERATIONS_ARG must be a whole number, was '$raw'" }
            }
            return BenchArgs(
                iterations = iterations ?: DEFAULT_ITERATIONS,
                scenario = listOf(SCENARIO_ARG, LEGACY_SCENARIO_ARG)
                    .mapNotNull { arguments[it]?.trim()?.takeIf { value -> value.isNotEmpty() } }
                    .firstOrNull(),
            )
        }
    }
}
