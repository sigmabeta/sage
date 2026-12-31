package net.sigmabeta.sage.library

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The cases where a real disk could differ from okio's in-memory one: symlinks, and a location that has gone. */
class LocalLibraryFolderSourceDiskTest {

    // Canonical, since the temp folder itself is behind a symlink on some hosts.
    private val root = Files.createTempDirectory("library-folders").toRealPath()

    @AfterTest
    fun deleteRoot() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun `symlinks are not followed and a location that has gone is unavailable`() = runTest {
        val outside = root.resolve("outside").createDirectories()
        outside.resolve("linked.txt").writeText("x")
        val library = root.resolve("library").createDirectories()
        library.resolve("real.txt").writeText("x")
        library.resolve("folder-link").createSymbolicLinkPointingTo(outside)
        library.resolve("file-link.txt").createSymbolicLinkPointingTo(outside.resolve("linked.txt"))
        val gone = root.resolve("gone").createDirectories()
        val source = LocalLibraryFolderSource(FileSystem.SYSTEM, root.resolve("locations.txt").toOkioPath())
        source.addLocation(gone.toOkioPath())
        source.addLocation(library.toOkioPath())
        Files.delete(gone)

        val events = source.walkFolders().toList()

        assertEquals(LibraryWalkEvent.Unavailable(gone.toString()), events.first())
        val found = events.drop(1).single() as LibraryWalkEvent.Found
        assertEquals(library.toString(), found.folder.folderId)
        assertEquals(listOf("real.txt"), found.folder.files.map { it.name })
    }
}
