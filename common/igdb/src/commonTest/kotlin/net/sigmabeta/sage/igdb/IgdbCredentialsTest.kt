package net.sigmabeta.sage.igdb

import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IgdbCredentialsTest {
    @Test
    fun `parses both keys from the igdb section`() {
        val credentials = parseIgdbCredentials(
            listOf("# comment", "", "[igdb]", "client_id = abc", "client_secret = def"),
        )
        assertEquals(IgdbCredentials("abc", "def"), credentials)
    }

    @Test
    fun `the section name is case-insensitive and values are trimmed`() {
        val credentials = parseIgdbCredentials(listOf("  [ IGDB ]  ", "  client_id=abc  ", "client_secret =  def"))
        assertEquals(IgdbCredentials("abc", "def"), credentials)
    }

    @Test
    fun `trailing comments are dropped`() {
        val credentials = parseIgdbCredentials(
            listOf("[igdb]", "client_id = abc # from the console", "client_secret = def"),
        )
        assertEquals(IgdbCredentials("abc", "def"), credentials)
    }

    @Test
    fun `keys outside the igdb section are ignored`() {
        assertNull(parseIgdbCredentials(listOf("[other]", "client_id = abc", "client_secret = def")))
        assertNull(parseIgdbCredentials(listOf("client_id = abc", "client_secret = def")))
        val credentials = parseIgdbCredentials(
            listOf("[igdb]", "client_id = abc", "[other]", "client_secret = nope", "[igdb]", "client_secret = def"),
        )
        assertEquals(IgdbCredentials("abc", "def"), credentials)
    }

    @Test
    fun `both keys are required and must not be blank`() {
        assertNull(parseIgdbCredentials(listOf("[igdb]", "client_id = abc")))
        assertNull(parseIgdbCredentials(listOf("[igdb]", "client_id = abc", "client_secret =")))
        assertNull(parseIgdbCredentials(listOf("[igdb]", "client_id =   ", "client_secret = def")))
    }

    @Test
    fun `a later value for a key wins`() {
        val credentials = parseIgdbCredentials(
            listOf("[igdb]", "client_id = old", "client_id = new", "client_secret = s"),
        )
        assertEquals("new", credentials?.clientId)
    }

    @Test
    fun `toString masks the secret`() {
        val text = IgdbCredentials("abc", "hunter2").toString()
        assertEquals("IgdbCredentials(clientId=abc, clientSecret=***)", text)
        assertFalse("hunter2" in text)
    }

    @Test
    fun `the blank template parses to no credentials until filled in`() {
        assertNull(parseIgdbCredentials(IGDB_CREDENTIALS_TEMPLATE.lines()))
        val filled = IGDB_CREDENTIALS_TEMPLATE
            .replace("client_id =", "client_id = abc")
            .replace("client_secret =", "client_secret = def")
        assertEquals(IgdbCredentials("abc", "def"), parseIgdbCredentials(filled.lines()))
    }

    @Test
    fun `loading a missing file or a directory gives no credentials`() {
        val fileSystem = FakeFileSystem()
        assertNull(IgdbCredentialsFile.load(fileSystem, "/config/igdb.cfg".toPath()))
        fileSystem.createDirectories("/config/igdb.cfg".toPath())
        assertNull(IgdbCredentialsFile.load(fileSystem, "/config/igdb.cfg".toPath()))
    }

    @Test
    fun `loads credentials from a file`() {
        val fileSystem = FakeFileSystem()
        val file = "/config/igdb.cfg".toPath()
        fileSystem.createDirectories(file.parent!!)
        fileSystem.write(file) { writeUtf8(FILLED_LINES.joinToString("\r\n")) }
        assertEquals(IgdbCredentials("abc", "def"), IgdbCredentialsFile.load(fileSystem, file))
    }

    @Test
    fun `writes the template, creating parent directories`() {
        val fileSystem = FakeFileSystem()
        val file = "/home/user/.config/my-app/igdb.cfg".toPath()
        assertTrue(IgdbCredentialsFile.writeTemplate(fileSystem, file))
        assertEquals(IGDB_CREDENTIALS_TEMPLATE, fileSystem.read(file) { readUtf8() })
        assertEquals(listOf(file), fileSystem.list(file.parent!!))
        assertNull(IgdbCredentialsFile.load(fileSystem, file))
    }

    @Test
    fun `never overwrites an existing file`() {
        val fileSystem = FakeFileSystem()
        val file = "/config/igdb.cfg".toPath()
        fileSystem.createDirectories(file.parent!!)
        fileSystem.write(file) { writeUtf8(FILLED_LINES.joinToString("\n")) }
        assertFalse(IgdbCredentialsFile.writeTemplate(fileSystem, file))
        assertEquals(IgdbCredentials("abc", "def"), IgdbCredentialsFile.load(fileSystem, file))
    }

    @Test
    fun `the template is the documented format`() {
        assertEquals(
            listOf(
                "# IGDB credentials.",
                "# Register an application at https://dev.twitch.tv to obtain these, then fill them in.",
                "[igdb]",
                "client_id =",
                "client_secret =",
                "",
            ),
            IGDB_CREDENTIALS_TEMPLATE.lines(),
        )
    }

    private companion object {
        val FILLED_LINES = listOf("[igdb]", "client_id = abc", "client_secret = def", "")
    }
}
