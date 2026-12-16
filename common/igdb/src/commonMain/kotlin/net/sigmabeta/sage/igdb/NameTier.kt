package net.sigmabeta.sage.igdb

/**
 * How closely a candidate's name matches a searched name, best first. [NONE] candidates are dropped:
 * a miss is better than a wrong answer.
 */
internal enum class NameTier {
    /** Same words, ignoring case, accents and punctuation (`&` counts as "and"). */
    EXACT,

    /**
     * Same words once roman numerals read as digits ("Shining Force II" for "Shining Force 2"), or the
     * same letters with the words split differently ("OutRun" for "Out Run").
     */
    EQUIVALENT,

    /**
     * One name's words appear, in order, within the other's and cover at least half of them
     * ("Disney's DuckTales" for "DuckTales"), or the longer one is the shorter plus a subtitle
     * ("Snipperclips: Cut It Out, Together!" for "Snipperclips"). Roman numerals read as digits. An
     * extra number means another game, never a match: "Gradius II" isn't "Gradius", nor is "Fall
     * Guys - Season 2" "Fall Guys".
     */
    CONTAINS,
    NONE,
}

/** Scores [candidate] against the searched [query]. */
internal fun nameTier(query: String, candidate: String): NameTier {
    val queryWords = words(query)
    val candidateWords = words(candidate)
    val queryNumbered = queryWords.map(::romanToDigits)
    val candidateNumbered = candidateWords.map(::romanToDigits)
    val queryIsShorter = queryWords.size <= candidateWords.size
    return when {
        queryWords.isEmpty() || candidateWords.isEmpty() -> NameTier.NONE
        queryWords == candidateWords -> NameTier.EXACT
        queryNumbered == candidateNumbered -> NameTier.EQUIVALENT
        queryNumbered.joinToString("") == candidateNumbered.joinToString("") -> NameTier.EQUIVALENT
        queryIsShorter && contains(candidate, candidateNumbered, queryNumbered) -> NameTier.CONTAINS
        !queryIsShorter && contains(query, queryNumbered, candidateNumbered) -> NameTier.CONTAINS
        else -> NameTier.NONE
    }
}

/**
 * Whether [shorter]'s words appear in order within [longer]'s and cover at least half of them, or
 * are [longerName]'s main title before a subtitle — either way with no number among the extra words.
 */
private fun contains(longerName: String, longer: List<String>, shorter: List<String>): Boolean {
    val extra = extraWords(shorter, longer) ?: return false
    val isLoose = shorter.size * 2 >= longer.size || titleBeforeSubtitle(longerName) == shorter
    return isLoose && extra.none { word -> word.all(Char::isDigit) }
}

/** Lowercase, accent-free words; `&` reads as "and", apostrophes join ("Chip 'n Dale" → chip, n, dale). */
internal fun words(name: String): List<String> =
    compatibilityDecomposed(name)
        .filterNot { it.category in COMBINING_MARKS }
        .lowercase()
        .replace("&", " and ")
        .replace(APOSTROPHES_REGEX, "")
        .split(NON_ALNUM_REGEX)
        .filter { it.isNotEmpty() }

/**
 * [text] in Unicode compatibility decomposition (NFKD): accented letters split into a base letter
 * and combining marks, and compatibility forms (ligatures, full-width letters) into plain ones.
 */
internal expect fun compatibilityDecomposed(text: String): String

// II–XX; a lone "I" is too often a word. Exact matches still outrank these, so "Mega Man X" keeps
// beating "Mega Man 10" when both exist.
private fun romanToDigits(word: String): String = ROMAN_NUMERALS[word] ?: word

/** [haystack]'s words left over once [needle]'s are matched in order; null if they don't all match. */
private fun extraWords(needle: List<String>, haystack: List<String>): List<String>? {
    var index = 0
    val extra = haystack.filter { word ->
        val matches = index < needle.size && word == needle[index]
        if (matches) index++
        !matches
    }
    return extra.takeIf { index == needle.size }
}

/** The numbered words of [name]'s title before its first subtitle separator; null if it has none. */
private fun titleBeforeSubtitle(name: String): List<String>? =
    SUBTITLE_SEPARATORS.mapNotNull { separator -> name.indexOf(separator).takeIf { it > 0 } }
        .minOrNull()
        ?.let { end -> words(name.substring(0, end)).map(::romanToDigits) }

private val COMBINING_MARKS = setOf(
    CharCategory.NON_SPACING_MARK,
    CharCategory.COMBINING_SPACING_MARK,
    CharCategory.ENCLOSING_MARK,
)
private val APOSTROPHES_REGEX = Regex("['’]")
private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
private val SUBTITLE_SEPARATORS = listOf(":", " - ", " – ", " — ")
private val ROMAN_NUMERALS = listOf(
    "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x",
    "xi", "xii", "xiii", "xiv", "xv", "xvi", "xvii", "xviii", "xix", "xx",
).mapIndexed { index, numeral -> numeral to (index + 2).toString() }
    .toMap()
