package net.sigmabeta.sage.cli

/**
 * Why a command line cannot run. Each problem has a default [message]; an app that words its errors differently
 * matches on the type instead.
 */
sealed interface UsageProblem {
    /** The default user-facing wording. */
    val message: String

    /** [flag] (as written, without any `=value`) is not a flag this program takes. */
    data class UnknownFlag(val flag: String) : UsageProblem {
        override val message: String get() = "unknown flag: $flag"
    }

    /** [flag] needs a value and none followed it. */
    data class MissingValue(val flag: String) : UsageProblem {
        override val message: String get() = "flag $flag needs a value"
    }

    /** [flag] is a switch, and [value] is not a boolean it can take. */
    data class SwitchValue(val flag: String, val value: String) : UsageProblem {
        override val message: String get() = "flag $flag takes no value, got \"$value\""
    }

    /** [flag] used to exist; [hint] says where its setting went. */
    data class RemovedFlag(val flag: String, val hint: String) : UsageProblem {
        override val message: String get() = "$flag is not a flag: $hint"
    }

    /** A positional [argument] the command does not take; [kind] names what it would have been. */
    data class UnexpectedArgument(val argument: String, val kind: String = "argument") : UsageProblem {
        override val message: String get() = "unknown $kind: $argument"
    }

    /** Any other usage problem the app finds, already worded. */
    data class Other(override val message: String) : UsageProblem
}

/** A command line the program cannot run. Programs usually print [message] with their usage and exit 2. */
class UsageException(val problem: UsageProblem) : Exception(problem.message) {
    constructor(message: String) : this(UsageProblem.Other(message))
}

/** Usage text helpers. */
object Usage {
    private const val PREFIX = "usage: "

    /**
     * `usage: <header>`, then each of [synopses] aligned under the header, then (after a blank line) [notes], one
     * per line. No trailing newline.
     */
    fun render(header: String, synopses: List<String>, notes: List<String> = emptyList()): String = buildString {
        append(PREFIX).append(header)
        synopses.forEach { append('\n').append(" ".repeat(PREFIX.length)).append(it) }
        if (notes.isNotEmpty()) {
            append("\n")
            notes.forEach { append('\n').append(it) }
        }
    }

    /** The problem for an unexpected [arg]: a flag-shaped one is an unknown flag, anything else an unknown [kind]. */
    fun unknown(arg: String, kind: String = "argument"): UsageProblem = if (arg.startsWith("-") && arg != "-") {
        UsageProblem.UnknownFlag(arg.substringBefore('='))
    } else {
        UsageProblem.UnexpectedArgument(arg, kind)
    }
}
