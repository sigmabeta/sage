package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the bridge knows of the entry behind the current one, and what it does on entries it did not write. */
class BrowserHistoryBehindTest {
    /** A page load on [history]'s current entry, which then visits [pushed]. */
    private fun load(history: FakeBrowserHistory, vararg pushed: String): BrowserHistoryBridge<String> {
        val bridge = bridge(history)
        bridge.onShellReady(RecordingShell())
        pushed.forEach { bridge.onRouteChanged(it, push = true) }
        return bridge
    }

    private val FakeBrowserHistory.writes: Int get() = pushes + replaces

    // region in one page load ------------------------------------------------------------------------

    @Test
    fun `nothing is behind the first entry`() {
        assertNull(load(FakeBrowserHistory("/a")).behind)
    }

    @Test
    fun `behind follows pushes, rewrites, Back, Forward and jumps`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "c", "a")
        assertEquals("c", bridge.behind)

        bridge.onRouteChanged("b", push = false)
        assertEquals("c", bridge.behind, "a rewrite changes the current entry only")
        bridge.onBackRequested()
        history.settle()
        assertEquals("b", bridge.behind)
        history.traverseTo(0)
        assertNull(bridge.behind)
        history.traverseTo(3)
        assertEquals("c", bridge.behind)
    }

    @Test
    fun `equal addresses on both sides do not confuse Forward and Back`() {
        val history = FakeBrowserHistory("/c")
        val bridge = load(history, "a", "b", "a")
        history.traverseTo(2)

        history.forward()
        assertEquals("b", bridge.behind)
        history.traverseTo(2)
        history.traverseTo(1)
        assertEquals("c", bridge.behind)
    }

    @Test
    fun `an entry rewritten behind is known by its new address from the next step and from a jump`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "c")
        history.traverseTo(0)
        bridge.onRouteChanged("c", push = false)

        history.traverseTo(2)
        assertEquals("b", bridge.behind)
        history.traverseTo(1)
        assertEquals("c", bridge.behind)
    }

    @Test
    fun `a push forgets the entries it drops`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "c", "a")
        history.traverseTo(0)
        bridge.onRouteChanged("c", push = true)
        bridge.onRouteChanged("b", push = true)

        assertEquals("c", bridge.behind)
        assertEquals(taggedState(2, behind = "/c"), history.current.state)
    }

    // endregion

    // region after a reload --------------------------------------------------------------------------

    @Test
    fun `a reload knows what is behind each entry`() {
        val history = FakeBrowserHistory("/a")
        load(history, "b", "c")

        val reloaded = load(history)
        assertEquals("b", reloaded.behind)
        history.traverseTo(1)
        assertEquals("a", reloaded.behind)
        assertEquals(taggedState(1, behind = "/a"), history.current.state)
    }

    @Test
    fun `an out of date address behind is corrected by the step onto its entry`() {
        val history = FakeBrowserHistory("/a")
        load(history, "b").also { history.traverseTo(0) }.onRouteChanged("c", push = false)

        val reloaded = load(history)
        history.forward()
        assertEquals("c", reloaded.behind)
        assertEquals(FakeBrowserHistory.Entry("/b", taggedState(1, behind = "/c")), history.current)
        assertEquals("c", load(history).behind, "the correction is stored")
    }

    @Test
    fun `moving between entries that are up to date writes nothing`() {
        val history = FakeBrowserHistory("/a")
        load(history, "b", "c")
        load(history)
        val writes = history.writes

        listOf(1, 0, 1, 2, 0).forEach(history::traverseTo)

        assertEquals(writes, history.writes)
    }

    @Test
    fun `an entry without the address behind it is unknown, not first`() {
        val history = FakeBrowserHistory("/b", taggedState(2))
        val bridge = load(history)

        assertNull(bridge.behind)
        assertEquals(2, bridge.depth)
        assertTrue(bridge.onBackRequested())
    }

    @Test
    fun `a stored address that makes no sense is unknown and never throws`() {
        listOf(7, true, "", "/nope", "http://[", listOf("/a"), mapOf("app" to true), null).forEach { stored ->
            val state = taggedState(1) + ("behind" to stored)
            val bridge = load(FakeBrowserHistory("/b", state))
            assertNull(bridge.behind, "stored $stored")
            bridge.onRouteChanged("c", push = true)
            assertEquals("b", bridge.behind)
        }
    }

    @Test
    fun `a stored address the codec throws on is unknown`() {
        val history = FakeBrowserHistory("/b", taggedState(1, behind = "/boom"))
        val bridge = bridge(history, decode = { if (it == "/boom") error("bad url") else TestCodec.decode(it) })
        bridge.onShellReady(RecordingShell())

        assertNull(bridge.behind)
    }

    @Test
    fun `an address behind stored on a first entry or by another script is not used`() {
        assertNull(load(FakeBrowserHistory("/b", taggedState(0, behind = "/a"))).behind)
        val foreign = mapOf("other" to true, "depth" to 1, "behind" to "/a")
        assertNull(load(FakeBrowserHistory("/b", foreign)).behind)
    }

    @Test
    fun `a shell that gets ready again reads the entry it is on`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "c")
        bridge.onShellDisposed()
        history.traverseTo(1)

        bridge.onShellReady(RecordingShell())

        assertEquals("a", bridge.behind)
    }

    @Test
    fun `a decorated address behind is decoded like a loaded one`() {
        val history = FakeBrowserHistory("/a?api=x")
        val bridge = bridge(history, decorate = preserveQueryParameter("api", "?api=x"))
        bridge.onShellReady(RecordingShell())
        bridge.onRouteChanged("b", push = true)

        assertEquals("a", bridge.behind)
        assertEquals(taggedState(1, behind = "/a?api=x"), history.current.state)
    }

    @Test
    fun `a navigation that does not say what is behind gives null`() {
        val host = object : BrowserNavigation<String> {
            override fun onShellReady(shell: ShellNavigation<String>) = Unit

            override fun onRouteChanged(route: String, push: Boolean) = Unit

            override fun onBackRequested(): Boolean = false
        }
        assertNull(host.behind)
    }

    // endregion

    // region entries of another script ---------------------------------------------------------------

    @Test
    fun `a rewrite of another script's entry does not grow its depth`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "c")
        history.foreignPush("/a")

        bridge.onRouteChanged("b", push = false)

        assertEquals(FakeBrowserHistory.Entry("/b", taggedState(0)), history.current)
        assertNull(bridge.behind)
        assertFalse(bridge.onBackRequested())
    }

    @Test
    fun `a push from another script's entry counts from it`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "c")
        history.foreignPush("/a")

        bridge.onRouteChanged("b", push = true)

        assertEquals(FakeBrowserHistory.Entry("/b", taggedState(1, behind = "/a")), history.current)
        assertEquals("a", bridge.behind)
    }

    @Test
    fun `nothing is remembered across another script's entry`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b")
        history.foreignPush("/c")
        bridge.onRouteChanged("a", push = true)

        history.traverseTo(1)

        assertEquals("a", bridge.behind)
        assertEquals(taggedState(1, behind = "/a"), history.current.state)
    }

    @Test
    fun `Back on another script's entry is the shell's own`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b")
        history.foreignPush("/c")

        assertFalse(bridge.onBackRequested())
        assertEquals(0, history.backCalls)
    }

    // endregion

    // region routes without an address ---------------------------------------------------------------

    @Test
    fun `Back from a route without an address is the shell's own`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "hidden", "hidden")
        assertFalse(bridge.onBackRequested())

        bridge.onRouteChanged("hidden", push = false)
        assertFalse(bridge.onBackRequested(), "another one was below it")

        bridge.onRouteChanged("b", push = false)
        assertEquals(0, history.backCalls)
        assertEquals(listOf("/a", "/b"), history.entries.map { it.url })
        assertTrue(bridge.onBackRequested())
    }

    @Test
    fun `Back is the browser's again once the browser moves or a route with an address is shown`() {
        val history = FakeBrowserHistory("/a")
        val bridge = load(history, "b", "c", "hidden")
        history.traverseTo(1)
        assertTrue(bridge.onBackRequested())
        history.settle()
        history.forward()

        bridge.onRouteChanged("hidden", push = true)
        bridge.onRouteChanged("b", push = true)
        assertTrue(bridge.onBackRequested(), "the address is shown already")
    }

    @Test
    fun `a route whose encoding throws has no address`() {
        val history = FakeBrowserHistory("/a")
        val bridge = bridge(history, encode = { if (it == "c") error("cannot encode") else TestCodec.encode(it) })
        bridge.onShellReady(RecordingShell())
        bridge.onRouteChanged("b", push = true)
        bridge.onRouteChanged("c", push = true)

        assertFalse(bridge.onBackRequested())
    }

    // endregion
}
