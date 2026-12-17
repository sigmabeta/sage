package net.sigmabeta.sage.cli

/** What a flag takes. */
enum class FlagKind {
    /** No value: present or not (`--json`). */
    Switch,

    /** One value; a repeat replaces it (`--config path`). */
    Value,

    /** One value per occurrence, all kept in order (`--output a --output b`). */
    Repeatable,
}

/**
 * One flag a program takes. [name] is the canonical name, without dashes, under which a parse reports it;
 * [aliases] are other names (also without dashes) that mean the same flag.
 */
data class FlagSpec(val name: String, val kind: FlagKind, val aliases: Set<String> = emptySet()) {
    companion object {
        /** A [FlagKind.Switch]. */
        fun switch(name: String, vararg aliases: String): FlagSpec = FlagSpec(name, FlagKind.Switch, aliases.toSet())

        /** A [FlagKind.Value]. */
        fun value(name: String, vararg aliases: String): FlagSpec = FlagSpec(name, FlagKind.Value, aliases.toSet())

        /** A [FlagKind.Repeatable]. */
        fun repeatable(name: String, vararg aliases: String): FlagSpec =
            FlagSpec(name, FlagKind.Repeatable, aliases.toSet())
    }
}

/**
 * The flags a program takes and how it spells them.
 *
 * @param flags every flag of every command; which command takes which is checked after parsing, with
 *        [CommandLine.allowOnly].
 * @param singleDash whether `-name` is a flag as well as `--name`. When false, a word with one leading dash is a
 *        positional word (a negative number, say).
 * @param removed flags that no longer exist, by name without dashes, each with a hint saying where its setting
 *        went. Using one is a [UsageProblem.RemovedFlag] rather than an unknown flag.
 */
class CliSyntax(
    val flags: List<FlagSpec>,
    val singleDash: Boolean = false,
    val removed: Map<String, String> = emptyMap(),
) {
    private val byName: Map<String, FlagSpec> = buildMap {
        flags.forEach { spec -> (spec.aliases + spec.name).forEach { put(it, spec) } }
    }

    init {
        val names = flags.flatMap { it.aliases + it.name }
        require(names.size == names.toSet().size) { "a flag name or alias is declared twice" }
    }

    /** The flag [name] (canonical or alias, without dashes) means, or null. */
    fun spec(name: String): FlagSpec? = byName[name]

    /** Parses [args]; see [CommandLine.parse]. */
    fun parse(args: List<String>): CommandLine = CommandLine.parse(args, this)
}

/**
 * One parsed command line. Flags may come before, between or after the positional [words], as `--flag value` or
 * `--flag=value`; a switch may also be written `--flag=true` or `--flag=false`. Everything after the first bare
 * `--` is [passthrough], taken verbatim (null when there is no `--`).
 *
 * Flags are reported by canonical name: [values] holds the last value of each [FlagKind.Value] flag, [repeated]
 * every value of each [FlagKind.Repeatable] flag, [switches] the switches that are on.
 */
class CommandLine internal constructor(
    val words: List<String>,
    val values: Map<String, String>,
    val repeated: Map<String, List<String>>,
    val switches: Set<String>,
    val passthrough: List<String>?,
    /** Every flag given, switches turned off by `=false` included, by canonical name. */
    val given: Set<String>,
) {
    /** The value of [name], or null when it was not given. */
    fun value(name: String): String? = values[name]

    /** Whether switch [name] is on. */
    fun has(name: String): Boolean = name in switches

    /** Every value of repeatable [name], in order. */
    fun all(name: String): List<String> = repeated[name].orEmpty()

    /** Refuses any flag given that is not in [allowed] (canonical names). */
    fun allowOnly(vararg allowed: String) {
        given.firstOrNull { it !in allowed }?.let { throw UsageException(UsageProblem.UnknownFlag("--$it")) }
    }

    /** Refuses positional words beyond the first [count], and a `--` passthrough unless [takesPassthrough]. */
    fun allowWords(count: Int, takesPassthrough: Boolean = false) {
        if (passthrough != null && !takesPassthrough) throw UsageException(UsageProblem.UnexpectedArgument("--"))
        words.getOrNull(count)?.let { throw UsageException(Usage.unknown(it)) }
    }

    companion object {
        /** Parses [args] against [syntax]. A malformed line throws [UsageException]. */
        fun parse(args: List<String>, syntax: CliSyntax): CommandLine = Parser(syntax).run(args)
    }
}

private class Parser(private val syntax: CliSyntax) {
    private val words = mutableListOf<String>()
    private val values = linkedMapOf<String, String>()
    private val repeated = linkedMapOf<String, MutableList<String>>()
    private val switches = linkedSetOf<String>()
    private val given = linkedSetOf<String>()

    fun run(args: List<String>): CommandLine {
        val split = args.indexOf("--")
        val head = if (split < 0) args else args.subList(0, split)
        var index = 0
        while (index < head.size) {
            val arg = head[index++]
            if (isFlag(arg)) {
                index = flag(arg, head, index)
            } else {
                words += arg
            }
        }
        val passthrough = if (split < 0) null else args.subList(split + 1, args.size).toList()
        return CommandLine(
            words = words.toList(),
            values = values.toMap(),
            repeated = repeated.mapValues { it.value.toList() },
            switches = switches.toSet(),
            passthrough = passthrough,
            given = given.toSet(),
        )
    }

    private fun isFlag(arg: String): Boolean = when {
        arg.startsWith("--") -> arg.length > 2
        syntax.singleDash -> arg.startsWith("-") && arg.length > 1
        else -> false
    }

    /** Takes the flag [arg]; [next] indexes the argument after it. Returns the index after anything consumed. */
    private fun flag(arg: String, args: List<String>, next: Int): Int {
        val written = arg.substringBefore('=')
        val inline = if ('=' in arg) arg.substringAfter('=') else null
        val spec = resolve(written)
        given += spec.name
        return when (spec.kind) {
            FlagKind.Switch -> {
                switch(spec.name, written, inline)
                next
            }

            FlagKind.Value -> {
                values[spec.name] = valueOf(written, inline, args, next)
                if (inline == null) next + 1 else next
            }

            FlagKind.Repeatable -> {
                repeated.getOrPut(spec.name) { mutableListOf() } += valueOf(written, inline, args, next)
                if (inline == null) next + 1 else next
            }
        }
    }

    private fun resolve(written: String): FlagSpec {
        val name = written.trimStart('-')
        syntax.removed[name]?.let { throw UsageException(UsageProblem.RemovedFlag("--$name", it)) }
        return syntax.spec(name) ?: throw UsageException(UsageProblem.UnknownFlag(written))
    }

    private fun valueOf(written: String, inline: String?, args: List<String>, next: Int): String =
        inline ?: args.getOrNull(next) ?: throw UsageException(UsageProblem.MissingValue(written))

    private fun switch(name: String, written: String, inline: String?) {
        val on = inline?.let { BOOLEANS[it] ?: throw UsageException(UsageProblem.SwitchValue(written, it)) } ?: true
        if (on) switches += name else switches -= name
    }

    private companion object {
        val BOOLEANS = mapOf(
            "1" to true, "t" to true, "T" to true, "true" to true, "TRUE" to true, "True" to true,
            "0" to false, "f" to false, "F" to false, "false" to false, "FALSE" to false, "False" to false,
        )
    }
}
