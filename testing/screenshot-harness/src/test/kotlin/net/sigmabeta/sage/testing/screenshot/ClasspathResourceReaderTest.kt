package net.sigmabeta.sage.testing.screenshot

import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.MissingResourceException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalResourceApi::class)
class ClasspathResourceReaderTest {
    private val path = "probe/ten-bytes.bin"

    @Test
    fun readsAWholeResourceFromTheClasspath() = runBlocking {
        assertEquals("abcdefghij", ClasspathResourceReader.read(path).decodeToString())
    }

    @Test
    fun readsAPartFromAnOffset() = runBlocking {
        assertEquals("defg", ClasspathResourceReader.readPart(path, offset = 3, size = 4).decodeToString())
    }

    @Test
    fun aPartPastTheEndIsPaddedWithZeroBytes() = runBlocking {
        val part = ClasspathResourceReader.readPart(path, offset = 8, size = 4)

        assertEquals(4, part.size)
        assertEquals("ij", part.decodeToString(endIndex = 2))
        assertEquals(listOf<Byte>(0, 0), part.drop(2))
    }

    @Test
    fun theUriOfAResourceIsItsClasspathLocation() {
        assertTrue(ClasspathResourceReader.getUri(path).endsWith("probe/ten-bytes.bin"))
    }

    @Test
    fun aMissingResourceIsAMissingResourceException() {
        assertFailsWith<MissingResourceException> { runBlocking { ClasspathResourceReader.read("probe/none.bin") } }
        assertFailsWith<MissingResourceException> { ClasspathResourceReader.getUri("probe/none.bin") }
    }
}
