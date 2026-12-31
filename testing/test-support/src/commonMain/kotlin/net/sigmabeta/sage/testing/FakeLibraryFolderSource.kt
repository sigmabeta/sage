package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import net.sigmabeta.sage.library.LibraryFolderInfo
import net.sigmabeta.sage.library.LibraryFolderSource
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.library.LibraryWalkEvent

/**
 * An in-memory [LibraryFolderSource]. Adding and removing change [locations] and are recorded in [addedLocations] and
 * [removedLocations]; [setLocations] replaces the list without recording. An add is never refused, but the overlap
 * queries work on the identifiers as they are.
 *
 * A walk replays [walk], whatever the locations are.
 */
class FakeLibraryFolderSource(
    initial: List<LibraryLocationInfo> = emptyList(),
    var walk: List<LibraryWalkEvent> = emptyList(),
) : LibraryFolderSource {
    private val _locations = MutableStateFlow(initial)
    override val locations: StateFlow<List<LibraryLocationInfo>> = _locations.asStateFlow()

    val addedLocations: MutableList<String> = mutableListOf()
    val removedLocations: MutableList<String> = mutableListOf()

    fun setLocations(locations: List<LibraryLocationInfo>) {
        _locations.value = locations
    }

    override fun scanFolders(): Flow<LibraryFolderInfo> =
        walkFolders().mapNotNull { (it as? LibraryWalkEvent.Found)?.folder }

    override fun walkFolders(): Flow<LibraryWalkEvent> = walk.asFlow()

    override fun addLibraryLocation(identifier: String) {
        addedLocations += identifier
        _locations.update { it + LibraryLocationInfo(identifier, null) }
    }

    override fun removeLibraryLocation(identifier: String) {
        removedLocations += identifier
        _locations.update { current -> current.filterNot { it.identifier == identifier } }
    }
}
