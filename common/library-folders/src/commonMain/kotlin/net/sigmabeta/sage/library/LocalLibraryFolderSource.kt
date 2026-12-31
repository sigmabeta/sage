package net.sigmabeta.sage.library

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import okio.FileMetadata
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath

/**
 * A [LibraryFolderSource] over an okio [FileSystem]: it identifies files and locations by absolute path. On Android the
 * app needs access to the raw paths (`MANAGE_EXTERNAL_STORAGE` for shared storage).
 *
 * The locations are kept in [locationsFile] as UTF-8 text, one absolute path per line. Installed apps have such files,
 * so the format must not change.
 *
 * [skipRule] is the app's choice of files and folders to leave out of a walk.
 *
 * Calls and walks do blocking I/O on the caller's thread.
 */
class LocalLibraryFolderSource(
    private val fileSystem: FileSystem,
    private val locationsFile: Path,
    private val skipRule: LibrarySkipRule = LibrarySkipRule(),
) : LibraryFolderSource {
    private val _locations = MutableStateFlow(readPersistedLocations())
    override val locations: StateFlow<List<LibraryLocationInfo>> = _locations.asStateFlow()

    /** [addLibraryLocation] for a [Path]. */
    fun addLocation(dir: Path) = addLibraryLocation(dir.toString())

    /**
     * Adds the folder at the absolute path [identifier]. Adding a location that is already configured, however it is
     * spelled, does nothing. Throws [IllegalArgumentException] if [identifier] isn't a folder, or if it sits inside a
     * configured location or contains one.
     */
    override fun addLibraryLocation(identifier: String) {
        val path = identifier.toPath()
        require(fileSystem.metadataOrNull(path)?.isDirectory == true) { "Not a directory: $identifier" }
        val candidate = canonicalize(identifier)
        if (_locations.value.any { canonicalize(it.identifier) == candidate }) return
        val overlap = findOverlappingLocation(identifier)
        require(overlap == null) {
            "Library location $identifier overlaps the already-configured ${overlap?.identifier}. " +
                "Library locations must be disjoint."
        }
        val info = LibraryLocationInfo(path.toString(), path.name)
        _locations.update { current ->
            if (current.any { it.identifier == info.identifier }) current else current + info
        }
        persistLocations()
    }

    // Canonicalized for comparison only. A stored identifier keeps the form the user picked, so the folder and file
    // identifiers derived from it don't change under a rescan.
    override fun findOverlappingLocations(): LibraryLocationOverlap? =
        LibraryLocations.firstOverlap(_locations.value.map { it.identifier }, ::canonicalize)

    override fun findOverlappingLocation(identifier: String): LibraryLocationInfo? {
        val candidate = canonicalize(identifier)
        return _locations.value.firstOrNull {
            LibraryLocations.overlaps(canonicalize(it.identifier), candidate)
        }
    }

    // Resolution can fail, as for a location that has gone. The identifier as given still catches a textual duplicate
    // or nesting.
    private fun canonicalize(identifier: String): String =
        runCatching { fileSystem.canonicalize(identifier.toPath()) }.getOrNull()?.toString() ?: identifier

    override fun removeLibraryLocation(identifier: String) {
        _locations.update { current -> current.filterNot { it.identifier == identifier } }
        persistLocations()
    }

    private fun readPersistedLocations(): List<LibraryLocationInfo> =
        if (fileSystem.metadataOrNull(locationsFile)?.isRegularFile == true) {
            fileSystem.read(locationsFile) { readUtf8() }
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { path -> LibraryLocationInfo(path, path.toPath().name) }
        } else {
            emptyList()
        }

    private fun persistLocations() {
        // Best effort: the list in memory has already changed, so a failed write (a read-only volume, a full disk)
        // must not take the caller down. The next change writes the whole list again.
        try {
            locationsFile.parent?.let { fileSystem.createDirectories(it) }
            fileSystem.write(locationsFile) {
                writeUtf8(_locations.value.joinToString("\n") { it.identifier })
            }
        } catch (_: IOException) {
        }
    }

    override fun scanFolders(): Flow<LibraryFolderInfo> =
        walkFolders().mapNotNull { (it as? LibraryWalkEvent.Found)?.folder }

    override fun walkFolders(): Flow<LibraryWalkEvent> = flow {
        for (location in _locations.value) {
            walk(location.identifier.toPath())
        }
    }

    // Depth first: a folder's own files, then its subfolders. A symlink is neither a regular file nor a directory
    // here, so links are not followed.
    private suspend fun FlowCollector<LibraryWalkEvent>.walk(dir: Path) {
        val entries = fileSystem.listOrNull(dir)
        if (entries == null) {
            emit(LibraryWalkEvent.Unavailable(dir.toString()))
            return
        }
        val withMetadata = entries.map { it to fileSystem.metadataOrNull(it) }
        val files = withMetadata.mapNotNull { (entry, metadata) ->
            if (metadata?.isRegularFile == true && !skipRule.skipsFile(entry.name)) {
                entry.toLibraryFileInfo(dir, metadata)
            } else {
                null
            }
        }
        if (files.isNotEmpty()) {
            emit(LibraryWalkEvent.Found(LibraryFolderInfo(folderId = dir.toString(), files = files)))
        }
        for ((entry, metadata) in withMetadata) {
            val skippedAsFolder = skipRule.skipsFolder(entry.name)
            if (metadata?.isDirectory == true && !skippedAsFolder) {
                walk(entry)
            } else if (metadata == null && !(skippedAsFolder && skipRule.skipsFile(entry.name))) {
                // A folder on a stale mount is listed by its parent but can't be looked at. It may be a file or a
                // folder, so only a name that both rules skip is left out.
                emit(LibraryWalkEvent.Unavailable(entry.toString()))
            }
        }
    }

    private fun Path.toLibraryFileInfo(parent: Path, metadata: FileMetadata) = LibraryFileInfo(
        identifier = toString(),
        parentFolderId = parent.toString(),
        name = name,
        extension = name.substringAfterLast('.', "").lowercase(),
        mimeType = null,
        sizeBytes = metadata.size ?: 0L,
        lastModifiedMs = metadata.lastModifiedAtMillis ?: 0L,
    )
}
