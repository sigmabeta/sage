package net.sigmabeta.sage.testing

import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * A [StringProvider] for tests that never loads real strings. Pick the behaviour with a factory:
 * [ids], [prefixed] or [throwing].
 */
class FakeStringProvider private constructor(
    private val render: (id: SageStringId, args: List<String>) -> String,
) : StringProvider {
    override fun getString(string: SageStringId): String = render(string, emptyList())

    override fun getStringOneArg(string: SageStringId, arg: String): String = render(string, listOf(arg))

    override fun getStringOneInt(string: SageStringId, arg: Int): String = render(string, listOf(arg.toString()))

    override fun getStringTwoArgs(string: SageStringId, first: String, second: String): String =
        render(string, listOf(first, second))

    companion object {
        /** Every call returns the id's `toString()`; arguments are ignored. */
        fun ids(): FakeStringProvider = FakeStringProvider { id, _ -> id.toString() }

        /**
         * Returns [prefix] + the id's `toString()`, then [separator] and the arguments joined by
         * [joiner], so a test can assert on the arguments that were passed.
         */
        fun prefixed(prefix: String = "", separator: String = ":", joiner: String = ":"): FakeStringProvider =
            FakeStringProvider { id, args ->
                val base = "$prefix$id"
                if (args.isEmpty()) base else base + separator + args.joinToString(joiner)
            }

        /** Every call fails, for code that must not ask for a string in the scenario under test. */
        fun throwing(): FakeStringProvider = FakeStringProvider { id, args ->
            error("Unexpected string request: $id${if (args.isEmpty()) "" else " with $args"}")
        }
    }
}
