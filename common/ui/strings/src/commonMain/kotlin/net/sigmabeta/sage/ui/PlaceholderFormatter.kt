package net.sigmabeta.sage.ui

/**
 * Multiplatform stand-in for `String.format` over the Android-style specifiers strings tables use:
 * positional `%1$s` / `%2$d` and plain `%s` / `%d`. Every argument is already text, so `s` and `d`
 * behave the same.
 *
 * - A positional specifier takes the argument it names, repeated or out of order.
 * - A plain specifier takes the next argument in order, counting from the first argument whatever
 *   positional specifiers appear.
 * - A specifier with no argument to fill it, any other conversion, and a lone or trailing `%` are
 *   left as written. `%%` is not collapsed.
 * - Arguments are inserted verbatim; a `%` or `$` inside one is never read as a specifier.
 */
fun formatPlaceholders(template: String, args: List<String>): String {
    val out = StringBuilder(template.length)
    var plainIndex = 0
    var i = 0
    while (i < template.length) {
        val specifier = if (template[i] == '%') parseSpecifier(template, i) else null
        val arg = specifier?.let { spec ->
            when {
                spec.position != null -> args.getOrNull(spec.position - 1)
                else -> args.getOrNull(plainIndex)?.also { plainIndex++ }
            }
        }
        if (specifier != null && arg != null) {
            out.append(arg)
            i += specifier.length
        } else {
            out.append(template[i])
            i++
        }
    }
    return out.toString()
}

private class Specifier(val position: Int?, val length: Int)

/** The `s`/`d` specifier starting at the `%` at [start], or null if there isn't one. */
private fun parseSpecifier(template: String, start: Int): Specifier? {
    var i = start + 1
    var position: Int? = null
    if (i < template.length && template[i] in '1'..'9') {
        var end = i
        while (end < template.length && template[end] in '0'..'9') end++
        if (end < template.length && template[end] == '$') {
            position = template.substring(i, end).toIntOrNull() ?: return null
            i = end + 1
        }
    }
    val isConversion = i < template.length && (template[i] == 's' || template[i] == 'd')
    return if (isConversion) Specifier(position, i + 1 - start) else null
}
