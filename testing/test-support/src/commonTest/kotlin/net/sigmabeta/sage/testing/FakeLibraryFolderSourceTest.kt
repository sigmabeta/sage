package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.library.LibraryFolderInfo
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.library.LibraryWalkEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FakeLibraryFolderSourceTest {

    @Test
    fun addingAndRemovingChangeTheListAndAreRecorded() {
        val source = FakeLibraryFolderSource(listOf(LibraryLocationInfo("/a", "a")))

        source.addLibraryLocation("/b")
        source.removeLibraryLocation("/a")

        assertEquals(listOf("/b"), source.locations.value.map { it.identifier })
        assertEquals(listOf("/b"), source.addedLocations)
        assertEquals(listOf("/a"), source.removedLocations)
    }

    @Test
    fun setLocationsIsNotRecorded() {
        val source = FakeLibraryFolderSource()

        source.setLocations(listOf(LibraryLocationInfo("/a", "a")))

        assertEquals(listOf("/a"), source.locations.value.map { it.identifier })
        assertEquals(emptyList(), source.addedLocations)
    }

    @Test
    fun overlapsAreFoundWithoutAFileSystem() {
        val source = FakeLibraryFolderSource(listOf(LibraryLocationInfo("/a", "a")))

        assertEquals("/a", source.findOverlappingLocation("/a/inside")?.identifier)
        assertNull(source.findOverlappingLocation("/b"))
    }

    @Test
    fun aWalkReplaysTheGivenEventsAndAScanOnlyTheFolders() = runTest {
        val folder = LibraryFolderInfo("/a", emptyList())
        val events = listOf(LibraryWalkEvent.Unavailable("/gone"), LibraryWalkEvent.Found(folder))
        val source = FakeLibraryFolderSource(walk = events)

        assertEquals(events, source.walkFolders().toList())
        assertEquals(listOf(folder), source.scanFolders().toList())
    }
}
