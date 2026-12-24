package net.sigmabeta.sage.plugins.desktop

/** The options that keep something, which alone may follow `-if` and take [KEEP_MODIFIERS]. */
private val KEEP_OPTIONS = setOf(
    "-keep", "-keepclassmembers", "-keepclasseswithmembers",
    "-keepnames", "-keepclassmembernames", "-keepclasseswithmembernames", "-keepcode",
)

/**
 * What a library may say in its rules: options about the classes and members it names. Every other ProGuard option is
 * the app's to set, because it holds for the whole build: `-dontshrink` in one library would leave every app that uses
 * it unshrunk. The Android build leaves the same kind of option out of library rules (AGP's
 * `ConsumerRuleGlobalGuardian`). An option that only R8 knows is not here either; ProGuard stops at one it doesn't know.
 */
private val LIBRARY_OPTIONS = KEEP_OPTIONS + setOf(
    "-if",
    "-assumenosideeffects", "-assumenoexternalsideeffects", "-assumenoescapingparameters",
    "-assumenoexternalreturnvalues", "-assumevalues",
    "-keepattributes", "-keepparameternames", "-keeppackagenames", "-keepdirectories", "-keepkotlinmetadata",
    "-adaptclassstrings", "-adaptresourcefilenames", "-adaptresourcefilecontents",
    "-dontnote", "-dontwarn",
    // R8's, but ProGuard reads past these two.
    "-alwaysinline", "-identifiernamestring",
)

/** Options that take a filter, and hold for every class without one. */
private val FILTERED_OPTIONS = setOf("-dontnote", "-dontwarn")

/** What may follow `-keep` after a comma. R8 has more, and ProGuard stops at those. */
private val KEEP_MODIFIERS =
    setOf("includedescriptorclasses", "includecode", "allowshrinking", "allowoptimization", "allowobfuscation")

/** A word of a rules file and where it is, split as ProGuard's own `WordReader` does. */
private class Word(val text: String, val start: Int, val end: Int, val quoted: Boolean)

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
                add(Word(rules.substring(start, index), start, index, quoted = true))
            }

            first in DELIMITERS -> add(Word(first.toString(), start, ++index, quoted = false))

            else -> {
                while (index < rules.length && !rules[index].isWhitespace() && rules[index] !in "#{}(),;") index++
                add(Word(rules.substring(start, index), start, index, quoted = false))
            }
        }
    }
}

private fun String.lineEnd(from: Int): Int = indexOf('\n', from).let { if (it < 0) length else it }

/** An option with its arguments. */
private class Directive(val words: List<Word>) {
    val option: String get() = words.first().text
    val start: Int get() = words.first().start
    val end: Int get() = words.last().end

    val isAllowed: Boolean
        get() = option in LIBRARY_OPTIONS &&
            (option !in FILTERED_OPTIONS || words.size > 1 && words.none { it.text == "**" })

    /** The modifiers ProGuard doesn't know, each with the comma before it. */
    fun unknownModifiers(): List<Pair<Word, Word>> {
        if (option !in KEEP_OPTIONS) return emptyList()
        return words.drop(1).chunked(2).takeWhile { it.size == 2 && it[0].text == "," }
            .filter { it[1].text !in KEEP_MODIFIERS }
            .map { it[0] to it[1] }
    }
}

private fun directives(words: List<Word>): List<Directive> {
    val found = mutableListOf<MutableList<Word>>()
    var depth = 0
    words.forEach { word ->
        // Inside braces a dash is a negative value, as in `return -1;`.
        if (depth == 0 && !word.quoted && word.text.startsWith("-")) found += mutableListOf(word) else found.lastOrNull()?.add(word)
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
