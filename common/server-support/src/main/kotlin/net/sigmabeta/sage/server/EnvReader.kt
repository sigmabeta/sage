package net.sigmabeta.sage.server

private val TRUTHY = setOf("true", "1", "yes", "on")

/**
 * Typed reads over environment variables, with the lenient rules a server's start-up wants: an
 * unset or unusable value gives the default and never throws. Variable names and defaults belong to
 * the caller; nothing here knows an app.
 *
 * [lookup] returns the value of a variable or null; tests pass a map ([of]), a server passes
 * [system].
 */
class EnvReader(private val lookup: (String) -> String?) {
    /**
     * The integer in [name], or [default] when the variable is unset or is not exactly an integer
     * (no surrounding whitespace is accepted). The value is not range-checked: whatever integer
     * the operator wrote reaches the engine, which fails at bind time on an impossible port.
     */
    fun port(name: String, default: Int): Int = lookup(name)?.toIntOrNull() ?: default

    /** The raw value of [name], or null when it is unset or blank. The value is not trimmed. */
    fun text(name: String): String? = lookup(name)?.takeIf { it.isNotBlank() }

    /** The raw value of [name], or [default] when it is unset or blank. */
    fun text(name: String, default: String): String = text(name) ?: default

    /**
     * True when [name] is one of `true`, `1`, `yes` or `on`, ignoring case and surrounding
     * whitespace. Anything else, and an unset variable, is false.
     */
    fun flag(name: String): Boolean = lookup(name)?.trim()?.lowercase() in TRUTHY

    /** The comma-separated entries of [name], trimmed, without blanks; empty when unset. */
    fun list(name: String): List<String> = lookup(name)
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()

    companion object {
        /** A reader over a fixed map, for tests and embedding. */
        fun of(values: Map<String, String>): EnvReader = EnvReader(values::get)

        /** A reader over the process environment. */
        fun system(): EnvReader = EnvReader(System::getenv)
    }
}
