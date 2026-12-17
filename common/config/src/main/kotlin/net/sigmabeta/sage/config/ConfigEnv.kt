package net.sigmabeta.sage.config

/**
 * Reads settings from the environment for a config loader. [lookup] is the environment (`System::getenv` by
 * default); tests pass a map lookup. Each read takes one or more names and uses the first one that is set, so a
 * new name can sit in front of a deprecated one.
 */
class ConfigEnv(private val lookup: (String) -> String? = System::getenv) {
    /** The first of [names] that is set, even to an empty string; null when none is. */
    fun raw(vararg names: String): String? = firstSet(names.asList())

    /** The first of [names] that is set to a non-empty value; an empty value reads as unset. */
    fun string(vararg names: String): String? = firstSet(names.asList())?.takeIf { it.isNotEmpty() }

    /**
     * The first of [names] that is set, as a boolean (see [parseBoolean]). An unset, empty or unrecognised value
     * is null, so the caller keeps its current value.
     */
    fun boolean(vararg names: String): Boolean? = firstSet(names.asList())?.let(::parseBoolean)

    /** The first of [names] that is set, as a whole number; an unset or unparsable value is null. */
    fun long(vararg names: String): Long? = firstSet(names.asList())?.toLongOrNull()

    private fun firstSet(names: List<String>): String? = names.firstNotNullOfOrNull(lookup)

    companion object {
        private val TRUE = setOf("1", "t", "T", "true", "TRUE", "True")
        private val FALSE = setOf("0", "f", "F", "false", "FALSE", "False")

        /**
         * `1`, `t`, `T`, `true`, `TRUE` and `True` are true; `0`, `f`, `F`, `false`, `FALSE` and `False` are
         * false; anything else is null.
         */
        fun parseBoolean(value: String): Boolean? = when (value) {
            in TRUE -> true
            in FALSE -> false
            else -> null
        }
    }
}
