package net.sigmabeta.sage.library

/** One step of [LibraryFolderSource.walkFolders]. */
sealed interface LibraryWalkEvent {
    /** A folder that directly holds files. */
    data class Found(val folder: LibraryFolderInfo) : LibraryWalkEvent

    /**
     * A location or a folder below one that is missing, unmounted or unreadable, or an entry whose kind can't be read.
     * What it holds is unknown, so an app keeps what it imported from [identifier] and everything below it.
     */
    data class Unavailable(val identifier: String) : LibraryWalkEvent
}
