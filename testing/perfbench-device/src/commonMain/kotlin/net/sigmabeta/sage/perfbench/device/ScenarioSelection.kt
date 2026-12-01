package net.sigmabeta.sage.perfbench.device

/** Which of a test class's Scenarios a run measures. */
sealed interface ScenarioSelection<out T> {
    /** Measure [items]: all of them, or the one the `scenario` argument named. */
    data class Run<T>(val items: List<T>) : ScenarioSelection<T>

    /** The argument named a Scenario that exists, but not in this class: skip the class, untouched. */
    data object OtherClass : ScenarioSelection<Nothing>

    /** The argument named a Scenario nothing knows. Never measure nothing silently: fail. */
    data class Unknown(val id: String, val known: List<String>) : ScenarioSelection<Nothing>
}

/**
 * Applies [BenchArgs.scenario] to a class's [items]. [allKnownIds] is every Scenario id of the whole
 * suite (every axis, every class): a class cannot see its siblings, so the app supplies the set that
 * tells "belongs to another class" (skip) apart from "a typo" (fail loudly).
 */
fun <T> selectScenarios(
    args: BenchArgs,
    items: List<T>,
    id: (T) -> String,
    allKnownIds: Collection<String>,
): ScenarioSelection<T> {
    val wanted = args.scenario ?: return ScenarioSelection.Run(items)
    val mine = items.filter { id(it) == wanted }
    return when {
        mine.isNotEmpty() -> ScenarioSelection.Run(mine)
        wanted in allKnownIds -> ScenarioSelection.OtherClass
        else -> ScenarioSelection.Unknown(wanted, (allKnownIds + items.map(id)).distinct().sorted())
    }
}
