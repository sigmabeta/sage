package net.sigmabeta.sage.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PreviewStringProviderTest {
    private enum class Id : SageStringId { TITLE, GREETING }

    private val loader = PreviewStringProviderTest::class.java.classLoader
    private val reachablePath = "net/sigmabeta/sage/ui/PreviewStringProviderTest.class"

    @Test
    fun readsTextThroughTheLookupWhenTheProbePathIsReachable() {
        val provider = previewStringProvider(reachablePath, Id.entries, loader) { id ->
            when (id) {
                Id.TITLE -> "Real title"
                else -> "Hi %1\$s"
            }
        }

        assertEquals("Real title", provider.getString(Id.TITLE))
        assertEquals("Hi Ann", provider.getStringOneArg(Id.GREETING, "Ann"))
    }

    @Test
    fun fallsBackToTheIdNamesWithoutCallingTheLookupWhenTheProbePathIsNotReachable() {
        var lookups = 0
        val provider = previewStringProvider("no/such/resource.cvr", Id.entries, loader) {
            lookups++
            "unused"
        }

        assertEquals("TITLE", provider.getString(Id.TITLE))
        assertEquals("GREETING", provider.getString(Id.GREETING))
        assertEquals(0, lookups)
    }

    @Test
    fun anIdOutsideTheGivenOnesIsAnErrorNamingIt() {
        val provider = previewStringProvider(reachablePath, listOf(Id.TITLE), loader) { "x" }

        val failure = assertFailsWith<IllegalStateException> { provider.getString(Id.GREETING) }
        assertTrue(failure.message.orEmpty().contains("GREETING"), failure.message)
    }

    @Test
    fun probeReportsWhetherAClasspathResourceIsReachable() {
        assertTrue(hasClasspathResource(reachablePath, loader))
        assertEquals(false, hasClasspathResource("no/such/resource.cvr", loader))
        assertEquals(false, hasClasspathResource(reachablePath, null))
    }
}
