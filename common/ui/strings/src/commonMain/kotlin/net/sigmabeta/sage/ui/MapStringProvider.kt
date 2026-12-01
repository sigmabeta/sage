package net.sigmabeta.sage.ui

/**
 * A [StringProvider] over a table of templates, formatted with [formatPlaceholders].
 *
 * An id with no entry is handed to [onMissing]; the text it returns is used as the template. The
 * default fails naming the id, so an unmapped id is one obvious failure point. A caller that wants
 * to keep rendering, such as a preview, passes a fallback instead.
 */
class MapStringProvider(
    private val strings: Map<SageStringId, String>,
    private val onMissing: (SageStringId) -> String = { id -> error("No string mapping for $id") },
) : StringProvider {
    override fun getString(string: SageStringId): String = strings[string] ?: onMissing(string)

    override fun getStringOneArg(string: SageStringId, arg: String): String =
        formatPlaceholders(getString(string), listOf(arg))

    override fun getStringOneInt(string: SageStringId, arg: Int): String =
        formatPlaceholders(getString(string), listOf(arg.toString()))

    override fun getStringTwoArgs(string: SageStringId, first: String, second: String): String =
        formatPlaceholders(getString(string), listOf(first, second))
}
