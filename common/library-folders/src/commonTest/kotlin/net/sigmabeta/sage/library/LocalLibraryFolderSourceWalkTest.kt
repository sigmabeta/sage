package net.sigmabeta.sage.library

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okio.FileMetadata
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What a walk over the configured locations reports, and in which order. */
class LocalLibraryFolderSourceWalkTest {

    private val disk = FakeFileSystem().apply { allowSymlinks = true }
    private val locationsFile = "/work/locations.txt".toPath()

    private fun file(path: String, text: String = "x") {
        disk.createDirectories(path.toPath().parent!!)
        disk.write(path.toPath()) { writeUtf8(text) }
    }

    private fun locations(vararg paths: String) = file(locationsFile.toString(), paths.joinToString("\n"))

    private fun source(fileSystem: FileSystem = disk) = LocalLibraryFolderSource(fileSystem, locationsFile)

    private suspend fun LibraryFolderSource.found(): List<Pair<String, List<String>>> =
        scanFolders().toList().map { folder -> folder.folderId to folder.files.map { it.name } }

    @Test
    fun `folders come whole and depth first in the order the locations were added`() = runTest {
        file("/second/a.txt")
        file("/first/b/deep/one.txt")
        file("/first/b/two.txt")
        file("/first/c/three.txt")
        file("/first/z.txt")
        file("/first/a.txt")
        locations("/second", "/first")

        assertEquals(
            listOf(
                "/second" to listOf("a.txt"),
                "/first" to listOf("a.txt", "z.txt"),
                "/first/b" to listOf("two.txt"),
                "/first/b/deep" to listOf("one.txt"),
                "/first/c" to listOf("three.txt"),
            ),
            source().found(),
        )
    }

    @Test
    fun `a file carries its path folder extension and size`() = runTest {
        file("/lib/Album/Song.One.TXT", "four")
        file("/lib/Album/noext")
        locations("/lib")

        val files = source().scanFolders().first().files

        val song = files.single { it.name == "Song.One.TXT" }
        assertEquals("/lib/Album/Song.One.TXT", song.identifier)
        assertEquals("/lib/Album", song.parentFolderId)
        assertEquals("txt", song.extension)
        assertEquals(4L, song.sizeBytes)
        assertEquals(disk.metadata(song.identifier.toPath()).lastModifiedAtMillis, song.lastModifiedMs)
        assertEquals("", files.single { it.name == "noext" }.extension)
    }

    @Test
    fun `a folder is emitted before the next one is listed`() = runTest {
        file("/lib/a/one.txt")
        file("/lib/b/two.txt")
        locations("/lib")
        val listed = mutableListOf<String>()
        val recording = object : ForwardingFileSystem(disk) {
            override fun listOrNull(dir: Path): List<Path>? = super.listOrNull(dir).also { listed += dir.toString() }
        }

        assertEquals("/lib/a", source(recording).scanFolders().first().folderId)

        assertFalse("/lib/b" in listed, "listed $listed")
    }

    @Test
    fun `a symlink to a file or a folder is not followed`() = runTest {
        file("/elsewhere/linked.txt")
        file("/lib/real.txt")
        disk.createSymlink("/lib/folder-link".toPath(), "/elsewhere".toPath())
        disk.createSymlink("/lib/file-link.txt".toPath(), "/elsewhere/linked.txt".toPath())
        locations("/lib")

        assertEquals(listOf("/lib" to listOf("real.txt")), source().found())
    }

    @Test
    fun `an unreadable folder and a missing location do not stop the walk`() = runTest {
        file("/lib/locked/a.txt")
        file("/lib/open/b.txt")
        locations("/gone", "/lib")

        assertEquals(listOf("/lib/open" to listOf("b.txt")), source(Unreadable("/lib/locked")).found())
    }

    @Test
    fun `by default hidden folders are not entered and hidden files are reported`() = runTest {
        file("/lib/.hidden/inside/a.txt")
        file("/lib/_kept/b.txt")
        file("/lib/.dotfile")
        locations("/lib")

        assertEquals(
            listOf("/lib" to listOf(".dotfile"), "/lib/_kept" to listOf("b.txt")),
            source().found(),
        )
    }

    @Test
    fun `an app chooses which files and folders are skipped`() = runTest {
        file("/lib/_old/inside/a.txt")
        file("/lib/.now-entered/b.txt")
        file("/lib/_draft.txt")
        file("/lib/c.txt")
        file("/lib/only-drafts/_d.txt")
        locations("/lib")
        val listed = mutableListOf<String>()
        val recording = object : ForwardingFileSystem(disk) {
            override fun listOrNull(dir: Path): List<Path>? = super.listOrNull(dir).also { listed += dir.toString() }
        }
        val underscored = LibrarySkipRule(
            skipsFolder = { it.startsWith("_") },
            skipsFile = { it.startsWith("_") },
        )

        assertEquals(
            listOf("/lib" to listOf("c.txt"), "/lib/.now-entered" to listOf("b.txt")),
            LocalLibraryFolderSource(recording, locationsFile, underscored).found(),
        )
        assertFalse("/lib/_old" in listed, "a skipped folder is not entered; listed $listed")
    }

    @Test
    fun `a location the user added is walked even if its own name would be skipped`() = runTest {
        file("/home/.library/a.txt")
        locations("/home/.library")

        assertEquals(listOf("/home/.library" to listOf("a.txt")), source().found())
    }

    @Test
    fun `an unavailable location is told apart from an empty one`() = runTest {
        disk.createDirectories("/empty".toPath())
        file("/lib/a.txt")
        locations("/empty", "/gone", "/lib")

        assertEquals(
            listOf("unavailable /gone", "found /lib"),
            source().walked(),
        )
    }

    @Test
    fun `an unavailable folder inside a location is reported in its place`() = runTest {
        file("/lib/a.txt")
        file("/lib/locked/b.txt")
        file("/lib/open/c.txt")
        locations("/lib")

        assertEquals(
            listOf("found /lib", "unavailable /lib/locked", "found /lib/open"),
            source(Unreadable("/lib/locked")).walked(),
        )
    }

    @Test
    fun `an entry whose kind can't be read is reported unless both rules skip its name`() = runTest {
        file("/lib/a.txt")
        file("/lib/stale-mount/b.txt")
        file("/lib/.stale-hidden/c.txt")
        locations("/lib")
        val skipsBoth = LibrarySkipRule(skipsFile = { it.startsWith(".") })

        assertEquals(
            listOf("found /lib", "unavailable /lib/.stale-hidden", "unavailable /lib/stale-mount"),
            source(Stale()).walked(),
        )
        assertEquals(
            listOf("found /lib", "unavailable /lib/stale-mount"),
            LocalLibraryFolderSource(Stale(), locationsFile, skipsBoth).walked(),
        )
        assertEquals(listOf("/lib" to listOf("a.txt")), source(Stale()).found())
    }

    @Test
    fun `a rule that allows only some files does not hide an unavailable folder`() = runTest {
        file("/lib/a.pdf")
        file("/lib/stale-scores/b.pdf")
        locations("/lib")
        val onlyPdfs = LibrarySkipRule(skipsFile = { !it.endsWith(".pdf") })

        assertEquals(
            listOf("found /lib", "unavailable /lib/stale-scores"),
            LocalLibraryFolderSource(Stale(), locationsFile, onlyPdfs).walked(),
        )
    }

    private suspend fun LibraryFolderSource.walked(): List<String> = walkFolders().toList().map { event ->
        when (event) {
            is LibraryWalkEvent.Found -> "found ${event.folder.folderId}"
            is LibraryWalkEvent.Unavailable -> "unavailable ${event.identifier}"
        }
    }

    /** [disk], except that an entry with "stale" in its name is listed but its metadata can't be read. */
    private inner class Stale : ForwardingFileSystem(disk) {
        override fun metadataOrNull(path: Path): FileMetadata? =
            if ("stale" in path.name) null else super.metadataOrNull(path)
    }

    /** [disk], except that the folder at [folder] can't be listed. */
    private inner class Unreadable(private val folder: String) : ForwardingFileSystem(disk) {
        override fun listOrNull(dir: Path): List<Path>? = if (dir == folder.toPath()) null else super.listOrNull(dir)
    }
}
