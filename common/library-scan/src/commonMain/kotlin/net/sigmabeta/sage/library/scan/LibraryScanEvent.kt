package net.sigmabeta.sage.library.scan

/** Something that happened during a scan. */
sealed interface LibraryScanEvent {
    /** Which scan it happened in: the `scanId` of its [LibraryScanStatus]. */
    val scanId: Long

    /** The scan has reached the folder with this display name. */
    data class FolderStarted(override val scanId: Long, val name: String) : LibraryScanEvent

    /** The scan is reading the file with this display name. Send one per file; what shows them limits how often. */
    data class FileStarted(override val scanId: Long, val name: String) : LibraryScanEvent

    /** The scan changed an entry of the library. */
    data class Changed(override val scanId: Long, val change: LibraryScanChange) : LibraryScanEvent
}

enum class LibraryScanChangeKind { ADDED, UPDATED, REMOVED }

/**
 * One entry of the library (a book, an album) that a scan added, updated or removed.
 *
 * @property entryId What the app opens the entry by, or null when there is nothing to open, as for a removed one.
 * @property itemCount How many items the entry holds, for an app that shows it.
 * @property imageUrl The entry's picture, or null when it has none.
 */
data class LibraryScanChange(
    val kind: LibraryScanChangeKind,
    val name: String,
    val entryId: Long? = null,
    val itemCount: Int = 0,
    val imageUrl: String? = null,
)
