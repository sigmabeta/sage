package net.sigmabeta.sage.perfbench

/**
 * Splits `--name value` tokens into a map, rejecting a token that is not an option, an option
 * without a value, and an option not in [known]. Names in [flags] take no value and map to `"true"`.
 */
internal fun parseOptions(
    tokens: List<String>,
    known: Set<String>,
    flags: Set<String> = emptySet(),
): Map<String, String> {
    val values = LinkedHashMap<String, String>()
    var i = 0
    while (i < tokens.size) {
        val token = tokens[i]
        require(token.startsWith("--")) { "Unexpected argument '$token' (options must start with --)" }
        val key = token.removePrefix("--")
        if (key in flags) {
            values[key] = "true"
            i += 1
        } else {
            val value = tokens.getOrNull(i + 1)
            require(value != null && !value.startsWith("--")) { "--$key needs a value" }
            values[key] = value
            i += 2
        }
    }
    require(values.keys.all { it in known }) {
        "Unknown option(s): ${values.keys.filterNot { it in known }.joinToString(", ")}"
    }
    return values
}
