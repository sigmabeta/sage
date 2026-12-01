package net.sigmabeta.sage.ui.desktopwindow

import java.io.IOException
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A browser that records what it was asked to open; nothing here starts a real one. */
private class FakeBrowser(
    private val available: Boolean = true,
    private val failure: Exception? = null,
) : UrlBrowser {
    val opened = mutableListOf<URI>()

    override fun canBrowse(): Boolean = available

    override fun browse(uri: URI) {
        failure?.let { throw it }
        opened += uri
    }
}

class OpenUrlTest {
    @Test
    fun `a web link is opened`() {
        val browser = FakeBrowser()

        val result = openUrl("https://example.com/a?b=c", browser = browser)

        assertEquals(OpenUrlResult.Opened, result)
        assertEquals(listOf(URI("https://example.com/a?b=c")), browser.opened)
    }

    @Test
    fun `only the allowed schemes are opened`() {
        val table = mapOf(
            "https://example.com" to true,
            "http://example.com" to true,
            "HTTPS://example.com" to true,
            "mailto:someone@example.com" to false,
            "file:///etc/passwd" to false,
            "javascript:alert(1)" to false,
            "ftp://example.com" to false,
            "example.com/page" to false,
            "/relative/path" to false,
            "" to false,
        )

        for ((url, shouldOpen) in table) {
            val browser = FakeBrowser()

            val result = openUrl(url, browser = browser)

            assertEquals("opened: $url", shouldOpen, browser.opened.isNotEmpty())
            if (!shouldOpen) assertTrue("$url -> $result", result is OpenUrlResult.Rejected)
        }
    }

    @Test
    fun `the allowed schemes can be widened`() {
        val browser = FakeBrowser()

        val result = openUrl("mailto:someone@example.com", allowedSchemes = setOf("mailto"), browser = browser)

        assertEquals(OpenUrlResult.Opened, result)
    }

    @Test
    fun `text that is not a URI is rejected rather than thrown`() {
        val browser = FakeBrowser()

        val result = openUrl("https://exa mple.com/with space", browser = browser)

        assertTrue(result.toString(), result is OpenUrlResult.Rejected)
        assertEquals(emptyList<URI>(), browser.opened)
    }

    @Test
    fun `a machine with no browser support reports it and does nothing`() {
        val browser = FakeBrowser(available = false)

        val result = openUrl("https://example.com", browser = browser)

        assertEquals(OpenUrlResult.Unsupported, result)
        assertEquals(emptyList<URI>(), browser.opened)
    }

    @Test
    fun `a browser that fails is reported, not thrown`() {
        val failures = listOf(
            IOException("no handler"),
            SecurityException("denied"),
            UnsupportedOperationException("no browse"),
            IllegalArgumentException("bad uri"),
        )

        for (failure in failures) {
            val result = openUrl("https://example.com", browser = FakeBrowser(failure = failure))

            assertEquals(OpenUrlResult.Failed(failure), result)
        }
    }

    @Test
    fun `the default browser reports unsupported on a headless machine`() {
        assertEquals("java.awt.headless", "true", System.getProperty("java.awt.headless"))

        val result = openUrl("https://example.com")

        assertEquals(OpenUrlResult.Unsupported, result)
    }
}
