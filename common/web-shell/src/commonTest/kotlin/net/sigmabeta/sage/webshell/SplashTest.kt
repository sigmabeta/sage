package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SplashTest {
    private class Page {
        var splashPresent = true
        var removals = 0
        val lookups = mutableListOf<String>()

        fun lookup(id: String): Removable? {
            lookups += id
            return if (id == "splash" && splashPresent) {
                Removable {
                    removals++
                    splashPresent = false
                }
            } else {
                null
            }
        }
    }

    @Test
    fun `the splash is removed`() {
        val page = Page()

        assertTrue(removeSplash("splash", page::lookup))
        assertEquals(1, page.removals)
    }

    @Test
    fun `removing twice, or when there is none, does nothing`() {
        val page = Page()
        removeSplash("splash", page::lookup)

        assertFalse(removeSplash("splash", page::lookup))
        assertFalse(removeSplash("other", page::lookup))
        assertEquals(1, page.removals)
    }
}
