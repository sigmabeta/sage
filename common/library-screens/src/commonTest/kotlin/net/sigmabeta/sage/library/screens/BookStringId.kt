package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.scan.LibraryScanCount
import net.sigmabeta.sage.library.scan.LibraryScanEvent
import net.sigmabeta.sage.library.scan.LibraryScanStatus
import net.sigmabeta.sage.ui.SageStringId

/** Words of an app that keeps books. */
internal enum class BookStringId : SageStringId {
    BOOKS_FOUND,
    PAGES_FOUND,
    PROBLEM_LABEL,
    PROBLEM_MESSAGE,
}

internal fun bookCounts(books: Int, pages: Int) = listOf(
    LibraryScanCount(BookStringId.BOOKS_FOUND, books),
    LibraryScanCount(BookStringId.PAGES_FOUND, pages),
)

internal fun scanning(seconds: Int = 1, scanId: Long = 1L) =
    LibraryScanStatus.Scanning(scanId, seconds, bookCounts(books = 3, pages = 25))

internal fun complete(seconds: Int = 60, scanId: Long = 1L) =
    LibraryScanStatus.Complete(scanId, seconds, bookCounts(books = 10, pages = 200))

internal fun added(name: String, id: Long = 1L, scanId: Long = 1L) =
    LibraryScanEvent.Changed(scanId, LibraryScanChange(LibraryScanChangeKind.ADDED, name, entryId = id))

internal fun removed(name: String) =
    LibraryScanEvent.Changed(scanId = 1L, LibraryScanChange(LibraryScanChangeKind.REMOVED, name))
