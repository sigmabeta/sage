package net.sigmabeta.sage.library

import okio.ByteString.Companion.decodeHex
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Installed apps already have a locations file, so these pin its format: UTF-8, one absolute path per line, separated
 * by a line feed, with none after the last.
 */
class LocalLibraryFolderSourceFileFormatTest {

    private val fileSystem = FakeFileSystem()
    private val locationsFile = "/work/library-locations.txt".toPath()

    // "/storage/emulated/0/My Files", a line feed, then "/srv/Pokémon", byte for byte.
    private val installedFile =
        "2f73746f726167652f656d756c617465642f302f4d792046696c65730a2f7372762f506f6bc3a96d6f6e".decodeHex()

    private fun source() = LocalLibraryFolderSource(fileSystem, locationsFile)

    @Test
    fun `an installed app's locations are read in order and named after their folders`() {
        fileSystem.createDirectories("/work".toPath())
        fileSystem.write(locationsFile) { write(installedFile) }

        assertEquals(
            listOf(
                LibraryLocationInfo("/storage/emulated/0/My Files", "My Files"),
                LibraryLocationInfo("/srv/Pokémon", "Pokémon"),
            ),
            source().locations.value,
        )
    }

    @Test
    fun `added locations are written in the installed format`() {
        val source = source()
        for (path in listOf("/storage/emulated/0/My Files", "/srv/Pokémon")) {
            fileSystem.createDirectories(path.toPath())
            source.addLibraryLocation(path)
        }

        assertEquals(installedFile, fileSystem.read(locationsFile) { readByteString() })
    }

    @Test
    fun `blank lines and surrounding space in a hand-edited file are ignored`() {
        fileSystem.createDirectories("/work".toPath())
        fileSystem.write(locationsFile) { writeUtf8(listOf("", "  /a \r", "", "/b", "").joinToString("\n")) }

        assertEquals(listOf("/a", "/b"), source().locations.value.map { it.identifier })
    }

    @Test
    fun `a removed location stays removed after a restart`() {
        fileSystem.createDirectories("/work".toPath())
        fileSystem.write(locationsFile) { write(installedFile) }

        source().removeLibraryLocation("/srv/Pokémon")

        assertEquals(listOf("/storage/emulated/0/My Files"), source().locations.value.map { it.identifier })
    }

    @Test
    fun `no file means no locations`() {
        assertEquals(emptyList(), source().locations.value)
    }
}
