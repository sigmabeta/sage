package net.sigmabeta.sage.storage.common

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PropertiesFileStorageContractTest : StorageContractTest() {
    private val dir: File = Files.createTempDirectory("storage-contract").toFile()
    private val file = File(dir, "nested/settings.properties")

    override val saveVisibleImmediately = true
    override val keySharing = KeySharing.SEPARATE

    override fun open(): Storage = PropertiesFileStorage(file, header = "Test settings")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }
}

class PropertiesFileStorageTest {
    private val dir: File = Files.createTempDirectory("storage-file").toFile()
    private val file = File(dir, "settings.properties")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    // The text the three desktop copies wrote: a header, a date comment, escaped separators,
    // \uXXXX escapes for non-ASCII, and the string. / int. namespaces.
    private val written = """
        #Desktop settings
        #Mon Jan 01 00:00:00 UTC 2024
        int.a\:b\=c=-7
        int.count=42
        int.garbage=abc
        string.café\:key\=x=value with \: colon and \= equals\nsecond line ü
        string.theme=dark
        other.ignored=1
    """.trimIndent() + "\n"

    @Test
    fun readsAFileWrittenByTheAppCopies() = runBlocking {
        file.writeText(written, Charsets.ISO_8859_1)
        val storage = PropertiesFileStorage(file, header = "Desktop settings")
        assertEquals("dark", storage.savedStringFlow("theme").first())
        assertEquals(42, storage.savedIntFlow("count").first())
        assertEquals(-7, storage.savedIntFlow("a:b=c").first())
        assertEquals(
            "value with : colon and = equals\nsecond line ü",
            storage.savedStringFlow("café:key=x").first(),
        )
        assertNull(storage.savedIntFlow("garbage").first())
        assertNull(storage.savedStringFlow("count").first())
    }

    @Test
    fun theFileItWritesIsReadableByTheOldCode() = runBlocking {
        val storage = PropertiesFileStorage(file, header = "Desktop settings")
        storage.saveString("theme", "dark")
        storage.saveString("café:key=x", "multi\nline ü")
        storage.saveInt("a:b=c", -7)

        // What the old load() did, verbatim.
        val props = Properties()
        file.inputStream().buffered().use(props::load)
        val strings = props.stringPropertyNames().filter { it.startsWith("string.") }
            .associate { it.removePrefix("string.") to props.getProperty(it) }
        val ints = props.stringPropertyNames().filter { it.startsWith("int.") }
            .associate { it.removePrefix("int.") to props.getProperty(it).toInt() }
        assertEquals(mapOf("theme" to "dark", "café:key=x" to "multi\nline ü"), strings)
        assertEquals(mapOf("a:b=c" to -7), ints)
    }

    @Test
    fun theHeaderIsTheFirstLineAndTheEncodingIsLatin1() {
        PropertiesFileStorage(file, header = "My desktop settings").saveString("k", "ü")
        val lines = file.readLines(Charsets.ISO_8859_1)
        assertEquals("#My desktop settings", lines.first())
        assertTrue(lines.contains("string.k=\\u00FC"), lines.toString())
    }

    @Test
    fun unrelatedLinesAreDroppedOnTheNextSaveAsTheOldCodeDidIt() = runBlocking {
        file.writeText(written, Charsets.ISO_8859_1)
        val storage = PropertiesFileStorage(file, header = "Desktop settings")
        storage.saveInt("count", 43)
        val reread = PropertiesFileStorage(file, header = "Desktop settings")
        assertEquals(43, reread.savedIntFlow("count").first())
        assertEquals("dark", reread.savedStringFlow("theme").first())
        assertEquals(-7, reread.savedIntFlow("a:b=c").first())
        val props = Properties()
        file.inputStream().use(props::load)
        assertNull(props.getProperty("other.ignored"))
        assertNull(props.getProperty("int.garbage"))
        assertEquals("43", props.getProperty("int.count"))
    }

    @Test
    fun theFileModeIsTheOneFileCreateTempFileGives() {
        PropertiesFileStorage(file, header = "h").saveString("k", "v")
        val sibling = File.createTempFile("settings", ".tmp", dir)
        val expected = Files.getPosixFilePermissions(sibling.toPath())
        assertEquals(expected, Files.getPosixFilePermissions(file.toPath()))
    }

    @Test
    fun twoQuickSavesOfDifferentKeysFromTwoThreadsBothSurvive() {
        repeat(20) { round ->
            file.delete()
            val storage = PropertiesFileStorage(file, header = "h")
            val threads = listOf("a", "b").map { key -> thread { repeat(10) { storage.saveInt(key, round + it) } } }
            threads.forEach { it.join() }
            val reread = PropertiesFileStorage(file, header = "h")
            runBlocking {
                assertEquals(round + 9, reread.savedIntFlow("a").first())
                assertEquals(round + 9, reread.savedIntFlow("b").first())
            }
        }
    }

    @Test
    fun noTemporaryFileIsLeftBehind() {
        val storage = PropertiesFileStorage(file, header = "h")
        storage.saveString("k", "v")
        assertEquals(listOf("settings.properties"), dir.list()!!.toList())
    }
}
