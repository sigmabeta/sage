package net.sigmabeta.sage.library

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

/**
 * The library locations a user added, and a walk over the files in them. What a file means, and how its bytes are read,
 * stays with the app: [LibraryFileInfo.identifier] is what it opens the file by.
 */
interface LibraryFolderSource {
    val locations: StateFlow<List<LibraryLocationInfo>>

    /**
     * The first pair of configured locations that overlap (the same folder, or one containing the other), or null when
     * the list is disjoint. Adding refuses an overlap, but a list edited by hand can still hold one, so an app checks
     * this before a walk.
     *
     * The default compares the identifiers as they are, which is enough for an in-memory source. A source backed by a
     * file system canonicalizes them first.
     */
    fun findOverlappingLocations(): LibraryLocationOverlap? =
        LibraryLocations.firstOverlap(locations.value.map { it.identifier })

    /**
     * The configured location that [identifier] equals, sits inside or contains, or null when adding it keeps the
     * locations disjoint. A screen asks this before [addLibraryLocation], to tell the user about the overlap.
     */
    fun findOverlappingLocation(identifier: String): LibraryLocationInfo? =
        locations.value.firstOrNull { LibraryLocations.overlaps(it.identifier, identifier) }

    /**
     * Walks the [locations] in order and emits every folder that directly holds files, each as soon as it has been
     * listed, so an app can read it while later folders are still being found. A folder that can't be listed is left
     * out without a word; [walkFolders] reports it.
     */
    fun scanFolders(): Flow<LibraryFolderInfo>

    /**
     * The same walk as [scanFolders], which also says what it could not look into. A location that is empty gives no
     * event at all; one that is unavailable gives [LibraryWalkEvent.Unavailable]. An app that drops what a walk no
     * longer finds uses this, so that an unplugged disk doesn't empty its library.
     *
     * Remove entries only after the walk has completed, and honour every [LibraryWalkEvent.Unavailable] in it. A
     * [LibraryWalkEvent.Found] can leave out a file that couldn't be read, whose Unavailable follows later.
     *
     * The default suits a source whose folders are always available: it reports every folder as found.
     */
    fun walkFolders(): Flow<LibraryWalkEvent> = scanFolders().map { LibraryWalkEvent.Found(it) }

    /**
     * Adds the location [identifier] and keeps it across restarts. Throws [IllegalArgumentException] if it can't be a
     * location: it isn't a folder, or no longer is, or it overlaps one ([findOverlappingLocation]).
     */
    fun addLibraryLocation(identifier: String)

    /**
     * Removes the location [identifier] from [locations]; does nothing if it isn't one. The files stay where they are,
     * and what the app imported from them is the app's to clean up.
     */
    fun removeLibraryLocation(identifier: String)
}
