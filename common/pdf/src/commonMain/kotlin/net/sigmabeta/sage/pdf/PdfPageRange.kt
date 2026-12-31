package net.sigmabeta.sage.pdf

/**
 * A run of a file's Pages, [first] to [last] inclusive and 0-based, to open as if it were the whole
 * document: one tune in a book, say.
 *
 * Any two numbers make a range, because only the file knows how many Pages it has. A range that isn't
 * wholly in the file (negative, reversed or past the end) fails to open; it is never clamped.
 */
data class PdfPageRange(val first: Int, val last: Int)

/**
 * The Pages to open of a file of [filePageCount]: this range, or all of them without one. Throws
 * [IllegalArgumentException] if that is no Page, or a Page the file doesn't have.
 */
internal fun PdfPageRange?.pagesOf(filePageCount: Int): IntRange {
    require(filePageCount > 0) { NO_PAGES }
    val pages = if (this == null) 0..<filePageCount else first..last
    require(!pages.isEmpty() && pages.first >= 0 && pages.last < filePageCount) {
        "Pages ${pages.first} to ${pages.last} aren't in a file of $filePageCount Pages."
    }
    return pages
}
