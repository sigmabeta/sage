package net.sigmabeta.sage.plugins.desktop

/** The options that keep something, which alone may follow `-if` and take [KEEP_MODIFIERS]. */
private val KEEP_OPTIONS = listOf(
    "-keep", "-keepclassmembers", "-keepclasseswithmembers",
    "-keepnames", "-keepclassmembernames", "-keepclasseswithmembernames", "-keepcode",
)

/**
 * What a library may say in its rules: options about the classes and members it names. Every other ProGuard option is
 * the app's to set, because it holds for the whole build: `-dontshrink` in one library would leave every app that uses
 * it unshrunk. The Android build leaves the same kind of option out of library rules (AGP's
 * `ConsumerRuleGlobalGuardian`). An option that only R8 knows is not here either; ProGuard stops at one it doesn't know.
 *
 * They are in ProGuard's order, because it accepts a shortened name and takes the first option that begins with it.
 */
private val LIBRARY_OPTIONS = listOf("-if") + KEEP_OPTIONS + listOf(
    "-keepdirectories",
    "-assumenosideeffects", "-assumenoexternalsideeffects", "-assumenoescapingparameters",
    "-assumenoexternalreturnvalues", "-assumevalues",
    "-keeppackagenames", "-keepattributes", "-keepparameternames",
    "-adaptclassstrings", "-adaptresourcefilenames", "-adaptresourcefilecontents", "-keepkotlinmetadata",
    "-dontnote", "-dontwarn",
    // R8's, but ProGuard reads past these two.
    "-alwaysinline", "-identifiernamestring",
)

/** Shortened names that begin one of [LIBRARY_OPTIONS], but for ProGuard mean an option before it, such as `-include`. */
private val SHORT_FOR_OTHERS = setOf("-", "-i", "-al", "-d", "-do", "-don", "-dont")

/** Options that take a filter, and hold for every class without one. */
private val FILTERED_OPTIONS = setOf("-dontnote", "-dontwarn")

/** Options that take file names, which may begin with `@`. */
private val FILE_OPTIONS = setOf("-keepdirectories", "-adaptresourcefilenames", "-adaptresourcefilecontents")

/** Names no library has. A filter that accepts them all holds for every class, or every one it doesn't name. */
private val UNKNOWN_CLASSES = listOf("q1.Zx", "j2.v3.w4.K5")

/** What may follow `-keep` after a comma. R8 has more, and ProGuard stops at those. */
private val KEEP_MODIFIERS =
    setOf("includedescriptorclasses", "includecode", "allowshrinking", "allowoptimization", "allowobfuscation")

/** A word of a rules file and where it is, split as ProGuard's own `WordReader` does. */
private class Word(val text: String, val start: Int, val end: Int)

private const val DELIMITERS = "@{}(),;"

private fun words(rules: String): List<Word> = buildList {
    var index = 0
    while (index < rules.length) {
        val start = index
        val first = rules[index]
        when {
            first.isWhitespace() -> index++

            first == '#' -> index = rules.lineEnd(index)

            first == '\'' || first == '"' -> {
                val close = rules.indexOf(first, index + 1).takeIf { it in 0 until rules.lineEnd(index) }
                index = close?.plus(1) ?: rules.lineEnd(index)
                add(Word(rules.substring(start, index).trim(first), start, index))
            }

            first in DELIMITERS -> add(Word(first.toString(), start, ++index))

            else -> {
                while (index < rules.length && !rules[index].isWhitespace() && rules[index] !in "#{}(),;") index++
                add(Word(rules.substring(start, index), start, index))
            }
        }
    }
}

private fun String.lineEnd(from: Int): Int = indexOf('\n', from).let { if (it < 0) length else it }

/** An option with its arguments. */
private class Directive(val words: List<Word>) {
    /** The full name, or null for what a library may not say. */
    val option: String? = words.first().text.let { name ->
        LIBRARY_OPTIONS.firstOrNull { it.startsWith(name) && name !in SHORT_FOR_OTHERS }
    }
    val start: Int get() = words.first().start
    val end: Int get() = words.last().end

    val isAllowed: Boolean
        get() = option != null &&
            (option !in FILTERED_OPTIONS || !holdsForEveryClass(words.drop(1).map { it.text }.filter { it != "," }))

    /** The modifiers ProGuard doesn't know, each with the comma before it. */
    fun unknownModifiers(): List<Pair<Word, Word>> {
        if (option !in KEEP_OPTIONS) return emptyList()
        return words.drop(1).chunked(2).takeWhile { it.size == 2 && it[0].text == "," }
            .filter { (_, modifier) -> KEEP_MODIFIERS.none { it.startsWith(modifier.text) } }
            .map { it[0] to it[1] }
    }
}

/**
 * As ProGuard reads a filter: the first name that fits decides, `!` makes it a refusal, and what fits none is accepted
 * only after a last name with `!`.
 */
private fun holdsForEveryClass(filter: List<String>): Boolean = UNKNOWN_CLASSES.all { name ->
    val deciding = filter.firstOrNull { wildcards(it.removePrefix("!")).matches(name) }
    if (deciding != null) !deciding.startsWith("!") else filter.lastOrNull()?.startsWith("!") ?: true
}

private fun wildcards(name: String): Regex = Regex(
    Regex("[*]{2,3}|[*?]|[^*?]+").findAll(name).joinToString("") {
        when (it.value) {
            "**", "***" -> ".*"
            "*" -> "[^.]*"
            "?" -> "[^.]"
            else -> Regex.escape(it.value)
        }
    },
)

/**
 * Whether the `@` at [index] names a file to include, and not an annotation: that comes before the class it is on, or
 * after `extends` or `implements`.
 */
private fun isInclude(words: List<Word>, index: Int, directive: List<Word>?): Boolean {
    if (directive == null) return true
    val before = directive.last()
    if (before.text in setOf("extends", "implements")) return false
    if (before.text == "," || before === directive.first()) {
        if (Directive(directive).option in FILE_OPTIONS) return false
    }
    fun List<Word>.nameClass() = any { it.text in setOf("class", "interface", "enum") }
    return directive.nameClass() || !words.drop(index + 1).takeWhile { !it.text.startsWith("-") && it.text != "{" }.nameClass()
}

private fun directives(words: List<Word>): List<Directive> {
    val found = mutableListOf<MutableList<Word>>()
    var depth = 0
    words.forEachIndexed { index, word ->
        // Inside braces a dash is a negative value, as in `return -1;`.
        val starts = depth == 0 && (word.text.startsWith("-") || word.text == "@" && isInclude(words, index, found.lastOrNull()))
        if (starts) found += mutableListOf(word) else found.lastOrNull()?.add(word)
        if (word.text == "{") depth++
        if (word.text == "}") depth--
    }
    return found.map(::Directive)
}

/**
 * A library's [rules] without what a library may not say ([LIBRARY_OPTIONS]), which a comment replaces and [leftOut] is
 * told about. Rules without any of that come back unchanged.
 */
internal fun withoutGlobalOptions(rules: String, leftOut: (String) -> Unit): String {
    val edits = mutableListOf<Triple<Int, Int, String>>()
    fun leaveOut(directive: Directive) {
        val text = rules.substring(directive.start, directive.end).replace(Regex("\\s+"), " ")
        leftOut(text)
        val more = rules.substring(directive.end, rules.lineEnd(directive.end)).isNotBlank()
        edits += Triple(directive.start, directive.end, "# Left out by SAGE: $text" + if (more) "\n" else "")
    }

    val directives = directives(words(rules))
    directives.forEachIndexed { index, directive ->
        val next = directives.getOrNull(index + 1)
        when {
            // A condition alone would attach itself to whichever rule comes after.
            !directive.isAllowed || directive.option == "-if" && next?.option !in KEEP_OPTIONS -> leaveOut(directive)

            else -> directive.unknownModifiers().forEach { (comma, modifier) ->
                leftOut("the ${modifier.text} of ${directive.option}")
                edits += Triple(comma.start, modifier.end, "")
            }
        }
    }
    return edits.asReversed().fold(rules) { text, (start, end, replacement) -> text.replaceRange(start, end, replacement) }
}
