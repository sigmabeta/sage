package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FullscreenSessionTest {
    private val host = FakeFullscreenHost()
    private val session = FullscreenSession(host)
    private var left = 0

    private fun enter() {
        session.request()
        host.report(isFullscreen = true)
    }

    @Test
    fun `a request is active only once the browser says so`() {
        session.request()
        assertEquals(1, host.requests)
        assertFalse(session.isActive)

        host.report(isFullscreen = true)
        assertTrue(session.isActive)
    }

    @Test
    fun `only a touch asks the browser`() {
        listOf(InputKind.MOUSE, InputKind.KEY, InputKind.NONE).forEach {
            host.lastInput = it
            session.request()
        }
        assertEquals(0, host.requests)

        host.lastInput = InputKind.TOUCH
        session.request()
        assertEquals(1, host.requests)
    }

    @Test
    fun `a browser without fullscreen is never asked`() {
        val unsupported = FakeFullscreenHost(isSupported = false)
        FullscreenSession(unsupported).request()
        assertEquals(0, unsupported.requests)
    }

    @Test
    fun `a second request while one is under way or granted asks nothing`() {
        session.request()
        session.request()
        host.report(isFullscreen = true)
        session.request()
        assertEquals(1, host.requests)
    }

    @Test
    fun `a refusal leaves the page in its window, reports nothing and can be tried again`() {
        session.hold { left++ }
        session.request()
        host.refuse()
        assertFalse(session.isActive)
        assertEquals(0, left)

        enter()
        assertTrue(session.isActive)
    }

    @Test
    fun `leaving by the browser's own means is reported once`() {
        session.hold { left++ }
        enter()

        host.report(isFullscreen = false)
        assertFalse(session.isActive)
        assertEquals(1, left)
        host.report(isFullscreen = false)
        assertEquals(1, left)
    }

    @Test
    fun `leaving because the app asked is not reported`() {
        session.hold { left++ }
        enter()

        session.exit()
        assertEquals(1, host.exits)
        host.report(isFullscreen = false)
        assertFalse(session.isActive)
        assertEquals(0, left)
    }

    @Test
    fun `leaving because the page was hidden is not reported, and a later touch can return`() {
        session.hold { left++ }
        enter()

        host.isPageVisible = false
        host.report(isFullscreen = false)
        assertEquals(0, left)

        host.isPageVisible = true
        enter()
        assertTrue(session.isActive)
        assertEquals(2, host.requests)
    }

    @Test
    fun `fullscreen that ended while the page was hidden is not reported when the browser says so there`() {
        session.hold { left++ }
        enter()
        host.hidePage()
        host.report(isFullscreen = false)
        host.showPage()
        assertEquals(0, left)
    }

    @Test
    fun `fullscreen that ended while the page was hidden is not reported when the browser says so later`() {
        session.hold { left++ }
        enter()
        host.hidePage()
        host.showPage()
        host.report(isFullscreen = false)
        assertFalse(session.isActive)
        assertEquals(0, left)
    }

    @Test
    fun `after a return, leaving is reported once again`() {
        session.hold { left++ }
        enter()
        host.hidePage()
        host.showPage()
        host.settlePage()
        host.report(isFullscreen = false)
        assertEquals(1, left)
    }

    @Test
    fun `fullscreen asked for again after a return is left as any other`() {
        session.hold { left++ }
        enter()
        host.hidePage()
        host.showPage()
        host.report(isFullscreen = false)

        enter()
        host.report(isFullscreen = false)
        assertEquals(1, left)
    }

    @Test
    fun `a page hidden before it went fullscreen changes nothing`() {
        session.hold { left++ }
        host.hidePage()
        host.showPage()
        enter()
        host.report(isFullscreen = false)
        assertEquals(1, left)
    }

    @Test
    fun `an exit before the browser has answered takes effect when it does`() {
        session.hold { left++ }
        session.request()
        session.exit()

        host.report(isFullscreen = true)
        assertFalse(session.isActive)
        assertEquals(1, host.exits)
        host.report(isFullscreen = false)
        assertEquals(0, left)
    }

    @Test
    fun `a request during an exit outlives that exit`() {
        session.hold { left++ }
        enter()
        session.exit()
        session.request()

        host.report(isFullscreen = false)
        host.report(isFullscreen = true)
        assertTrue(session.isActive)
        assertEquals(0, left)
    }

    @Test
    fun `an exit in the window asks nothing`() {
        session.exit()
        assertEquals(0, host.exits)
    }

    @Test
    fun `fullscreen that something else on the page started is not the session's`() {
        session.hold { left++ }
        host.report(isFullscreen = true)
        assertFalse(session.isActive)
        host.report(isFullscreen = false)
        assertEquals(0, left)
    }

    @Test
    fun `fullscreen ends with the last screen that holds it`() {
        val releaseFirst = session.hold { left++ }
        enter()
        val releaseSecond = session.hold { left++ }

        releaseFirst()
        releaseFirst()
        assertEquals(0, host.exits, "the second screen still holds it")
        releaseSecond()
        assertEquals(1, host.exits)
        host.report(isFullscreen = false)
        assertEquals(0, left)
    }

    @Test
    fun `only the screen on top hears that fullscreen was left`() {
        val heard = mutableListOf<String>()
        session.hold { heard += "under" }
        session.hold { heard += "top" }
        enter()

        host.report(isFullscreen = false)
        assertEquals(listOf("top"), heard)
    }

    @Test
    fun `observers hear each change of isActive`() {
        val seen = mutableListOf<Boolean>()
        session.onActiveChanged { seen += it }
        enter()
        host.report(isFullscreen = false)
        assertEquals(listOf(true, false), seen)
    }
}
