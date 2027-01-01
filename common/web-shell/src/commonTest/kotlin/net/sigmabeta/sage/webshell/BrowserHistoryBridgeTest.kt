package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserHistoryBridgeTest {
    private fun ready(
        url: String,
        state: Any? = null,
        pending: Boolean = false,
        decode: (String) -> String? = TestCodec::decode,
        encode: (String) -> String? = TestCodec::encode,
        decorate: (String) -> String = { it },
    ): Triple<FakeBrowserHistory, BrowserHistoryBridge<String>, RecordingShell> {
        val history = FakeBrowserHistory(url, state)
        val bridge = bridge(history, decode, encode, decorate)
        val shell = RecordingShell(pending)
        bridge.onShellReady(shell)
        return Triple(history, bridge, shell)
    }

    // region ready ------------------------------------------------------------------------------

    @Test
    fun `ready drives the shell to the loaded url and canonicalises the entry`() {
        val (history, _, shell) = ready("/a")

        assertEquals(listOf("a"), shell.visited)
        assertEquals(FakeBrowserHistory.Entry("/a", taggedState(0)), history.current)
        assertEquals(0, history.pushes)
    }

    @Test
    fun `ready on an unknown path falls back and rewrites the dead url`() {
        val (history, _, shell) = ready("/nope?x=1")

        assertEquals(listOf("home"), shell.visited)
        assertEquals("/", history.current.url)
    }

    @Test
    fun `ready does not echo the shell's own report back into history`() {
        val history = FakeBrowserHistory("/a")
        val bridge = bridge(history)
        val shell = RecordingShell().apply { echoInto = bridge }

        bridge.onShellReady(shell)

        assertEquals(0, history.pushes)
    }

    @Test
    fun `routes reported before ready are ignored`() {
        val history = FakeBrowserHistory("/a")
        val bridge = bridge(history)

        bridge.onRouteChanged("b", push = true)

        assertEquals(0, history.pushes)
        assertEquals(0, history.replaces)
        assertFalse(bridge.onBackRequested())
    }

    @Test
    fun `routes reported after disposal are ignored and ready can run again`() {
        val (history, bridge, _) = ready("/a")
        bridge.onShellDisposed()

        bridge.onRouteChanged("b", push = true)
        assertEquals(0, history.pushes)
        assertFalse(bridge.onBackRequested())

        val second = RecordingShell()
        bridge.onShellReady(second)
        assertEquals(listOf("a"), second.visited)
        bridge.onRouteChanged("b", push = true)
        assertEquals(1, history.pushes)
    }

    // endregion

    // region forward navigation and Back -----------------------------------------------------------

    @Test
    fun `a forward navigation pushes a tagged entry and counts depth`() {
        val (history, bridge, _) = ready("/a")

        bridge.onRouteChanged("b", push = true)

        assertEquals(FakeBrowserHistory.Entry("/b", taggedState(1, behind = "/a")), history.current)
        assertEquals(1, history.pushes)
    }

    @Test
    fun `pushing the url already shown is skipped`() {
        val (history, bridge, _) = ready("/a")

        bridge.onRouteChanged("a", push = true)

        assertEquals(0, history.pushes)
        bridge.onRouteChanged("b", push = true)
        assertEquals(taggedState(1, behind = "/a"), history.current.state)
    }

    @Test
    fun `an in-app pop rewrites the current entry and keeps the depth`() {
        val (history, bridge, _) = ready("/a")
        bridge.onRouteChanged("b", push = true)

        bridge.onRouteChanged("c", push = false)

        assertEquals(FakeBrowserHistory.Entry("/c", taggedState(1, behind = "/a")), history.current)
        assertEquals(1, history.pushes)
    }

    @Test
    fun `a route without a url is skipped for both push and replace`() {
        val (history, bridge, _) = ready("/a")

        bridge.onRouteChanged("hidden", push = true)
        bridge.onRouteChanged("hidden", push = false)

        assertEquals(0, history.pushes)
        assertEquals(1, history.replaces) // the canonicalising write from ready only
        assertEquals("/a", history.current.url)
    }

    @Test
    fun `back goes through history only when an app entry is behind`() {
        val (history, bridge, _) = ready("/a")

        assertFalse(bridge.onBackRequested())
        assertEquals(0, history.backCalls)

        bridge.onRouteChanged("b", push = true)
        assertTrue(bridge.onBackRequested())
        assertEquals(1, history.backCalls)
    }

    @Test
    fun `a pop back to the first entry applies the route without writing back`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        shell.echoInto = bridge
        bridge.onBackRequested()
        val writes = history.pushes + history.replaces

        history.settle()

        assertEquals(listOf("a", "a"), shell.visited)
        assertEquals(writes, history.pushes + history.replaces)
        assertFalse(bridge.onBackRequested())
    }

    @Test
    fun `forward navigation restores the depth of the entry it lands on`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        bridge.onRouteChanged("c", push = true)
        bridge.onBackRequested()
        bridge.onBackRequested()
        history.settle()
        assertFalse(bridge.onBackRequested())

        history.forward()
        assertEquals("b", shell.visited.last())
        assertTrue(bridge.onBackRequested())
        history.settle()
        assertEquals("a", shell.visited.last())

        history.forward()
        history.forward()
        assertEquals("c", shell.visited.last())
        assertEquals(taggedState(2, behind = "/b"), history.current.state)
    }

    // endregion

    // region reload, foreign and legacy state -------------------------------------------------------

    @Test
    fun `a reload in the middle of the stack keeps its depth`() {
        val (history, bridge, _) = ready("/b", state = taggedState(2))

        assertEquals(taggedState(2), history.current.state)
        assertTrue(bridge.onBackRequested())
        assertEquals(1, history.backCalls)
    }

    @Test
    fun `a foreign entry is not counted`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        history.foreignPush("/elsewhere", state = mapOf("other" to true, "depth" to 5))
        history.traverseTo(1)
        history.foreignPush("/c", state = "string state")
        history.traverseTo(1)
        assertEquals("b", shell.visited.last())

        history.traverseTo(2)

        assertEquals("c", shell.visited.last())
        assertFalse(bridge.onBackRequested())
    }

    @Test
    fun `a reload on a foreign entry starts at depth zero`() {
        val (history, bridge, _) = ready("/a", state = mapOf("other" to true, "depth" to 4))

        assertFalse(bridge.onBackRequested())
        assertEquals(taggedState(0), history.current.state)
    }

    @Test
    fun `an entry written as a bare number by an older page is foreign and rewritten as tagged`() {
        val (history, bridge, shell) = ready("/a", state = 3)

        assertEquals(listOf("a"), shell.visited)
        assertEquals(taggedState(0), history.current.state)
        assertFalse(bridge.onBackRequested())
        assertEquals(0, history.backCalls)
    }

    @Test
    fun `a tag whose depth is missing, negative or not a number counts as zero`() {
        listOf(
            mapOf("app" to true),
            mapOf("app" to true, "depth" to -2),
            mapOf("app" to true, "depth" to "3"),
            mapOf("app" to "yes", "depth" to 3),
        ).forEach { state ->
            val (_, bridge, _) = ready("/a", state = state)
            assertFalse(bridge.onBackRequested(), "state $state")
        }
    }

    @Test
    fun `a fractional depth from the browser is truncated`() {
        val (_, bridge, _) = ready("/a", state = mapOf("app" to true, "depth" to 2.0))

        assertTrue(bridge.onBackRequested())
    }

    // endregion

    // region depth for a wrapper -------------------------------------------------------------------

    /** Wraps a bridge as an app does, and records the depth it reads at each call. */
    private class DepthRecorder(private val inner: BrowserNavigation<String>) : BrowserNavigation<String> {
        val moves = mutableListOf<Pair<String, Int>>()
        var readyDepth = -1

        override val depth: Int get() = inner.depth

        override fun onShellReady(shell: ShellNavigation<String>) {
            readyDepth = inner.depth
            inner.onShellReady(
                object : ShellNavigation<String> {
                    override fun navigateTo(route: String) {
                        moves += route to inner.depth
                        shell.navigateTo(route)
                    }
                },
            )
        }

        override fun onRouteChanged(route: String, push: Boolean) = inner.onRouteChanged(route, push)

        override fun onBackRequested(): Boolean = inner.onBackRequested()
    }

    private fun recorder(history: FakeBrowserHistory, vararg pushed: String): DepthRecorder {
        val recorder = DepthRecorder(bridge(history))
        recorder.onShellReady(RecordingShell())
        pushed.forEach { recorder.onRouteChanged(it, push = true) }
        recorder.moves.clear()
        return recorder
    }

    @Test
    fun `the depth tells back from forward between entries of one address`() {
        val history = FakeBrowserHistory("/a")
        val recorder = recorder(history, "b", "a", "b")
        assertEquals(3, recorder.depth)

        recorder.onBackRequested()
        recorder.onBackRequested()
        history.settle()
        history.forward()

        assertEquals(listOf("a" to 2, "b" to 1, "a" to 2), recorder.moves)
    }

    @Test
    fun `a jump of several entries gives the depth it lands on`() {
        val history = FakeBrowserHistory("/a")
        val recorder = recorder(history, "b", "c", "a")

        history.traverseTo(0)
        history.traverseTo(3)
        history.traverseTo(1)

        assertEquals(listOf("a" to 0, "a" to 3, "b" to 1), recorder.moves)
    }

    @Test
    fun `a replace keeps the depth, and only a push that adds an entry raises it`() {
        val history = FakeBrowserHistory("/a")
        val recorder = recorder(history, "b")

        recorder.onRouteChanged("c", push = false)
        assertEquals(1, recorder.depth)
        recorder.onRouteChanged("c", push = true)
        assertEquals(1, recorder.depth, "the address is shown already")
        recorder.onRouteChanged("hidden", push = true)
        assertEquals(1, recorder.depth, "the route has no address")
        recorder.onRouteChanged("a", push = true)
        assertEquals(2, recorder.depth)
    }

    @Test
    fun `a push that drops the entries ahead counts from the current one`() {
        val history = FakeBrowserHistory("/a")
        val recorder = recorder(history, "b", "c", "b")
        history.traverseTo(1)

        recorder.onRouteChanged("c", push = true)

        assertEquals(2, recorder.depth)
        assertEquals(3, history.entries.size)
    }

    @Test
    fun `a reload reads the depth before and while the shell gets ready`() {
        val history = FakeBrowserHistory("/a")
        recorder(history, "b", "c")
        history.traverseTo(1)

        val reloaded = DepthRecorder(bridge(history))
        reloaded.onShellReady(RecordingShell())

        assertEquals(1, reloaded.readyDepth)
        assertEquals(listOf("b" to 1), reloaded.moves)
        assertEquals(1, reloaded.depth)
        history.traverseTo(2)
        assertEquals("c" to 2, reloaded.moves.last())
    }

    @Test
    fun `an entry of another script has depth zero`() {
        val history = FakeBrowserHistory("/a")
        val recorder = recorder(history, "b")

        history.foreignPush("/c", state = mapOf("other" to true, "depth" to 5))
        assertEquals(0, recorder.depth, "as soon as it is the current entry")
        history.traverseTo(1)
        history.traverseTo(2)
        assertEquals(listOf("b" to 1, "c" to 0), recorder.moves)

        val reloaded = DepthRecorder(bridge(history))
        reloaded.onShellReady(RecordingShell())
        assertEquals(0, reloaded.readyDepth)
    }

    @Test
    fun `a host without history entries has depth zero`() {
        val host = object : BrowserNavigation<String> {
            override fun onShellReady(shell: ShellNavigation<String>) = Unit

            override fun onRouteChanged(route: String, push: Boolean) = Unit

            override fun onBackRequested(): Boolean = false
        }

        assertEquals(0, host.depth)
    }

    // endregion

    // region popstate ---------------------------------------------------------------------------------

    @Test
    fun `popstate to an undecodable url falls back and rewrites it keeping the entry's depth`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        history.foreignPush("/gone", state = taggedState(7))
        history.traverseTo(2)

        assertEquals("home", shell.visited.last())
        assertEquals(FakeBrowserHistory.Entry("/", taggedState(7)), history.current)
    }

    @Test
    fun `popstate is ignored while no shell is attached`() {
        val history = FakeBrowserHistory("/a")
        bridge(history)
        history.foreignPush("/b")
        history.traverseTo(0)
        history.traverseTo(1)

        assertEquals(0, history.replaces)
    }

    @Test
    fun `popstate is ignored after disposal`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        bridge.onShellDisposed()

        history.traverseTo(0)

        assertEquals(listOf("a"), shell.visited)
    }

    @Test
    fun `reports raised while applying a popstate are suppressed`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        shell.echoInto = bridge
        val before = history.pushes + history.replaces

        history.traverseTo(0)

        assertEquals(before, history.pushes + history.replaces)
    }

    @Test
    fun `reports resume after a popstate has been applied`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        shell.echoInto = bridge
        history.traverseTo(0)

        bridge.onRouteChanged("c", push = true)

        assertEquals("/c", history.current.url)
    }

    @Test
    fun `a shell that throws while applying a popstate does not leave reports suppressed`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        shell.failOnce = true

        assertFailsWith<IllegalStateException> { history.traverseTo(0) }

        bridge.onRouteChanged("c", push = true)
        assertEquals("/c", history.current.url)
    }

    // endregion

    // region guards ----------------------------------------------------------------------------------

    @Test
    fun `reports are ignored while an external navigation is pending`() {
        val (history, bridge, shell) = ready("/a")
        shell.pending = true

        bridge.onRouteChanged("b", push = true)
        bridge.onRouteChanged("b", push = false)

        assertEquals(0, history.pushes)
        assertEquals(1, history.replaces)

        shell.pending = false
        bridge.onRouteChanged("b", push = true)
        assertEquals("/b", history.current.url)
    }

    @Test
    fun `two rapid navigations count both entries`() {
        val (history, bridge, _) = ready("/a")

        bridge.onRouteChanged("b", push = true)
        bridge.onRouteChanged("c", push = true)

        assertEquals(listOf("/a", "/b", "/c"), history.entries.map { it.url })
        assertEquals(taggedState(2, behind = "/b"), history.current.state)
    }

    @Test
    fun `two rapid backs walk both entries and end at depth zero`() {
        val (history, bridge, shell) = ready("/a")
        bridge.onRouteChanged("b", push = true)
        bridge.onRouteChanged("c", push = true)

        assertTrue(bridge.onBackRequested())
        assertTrue(bridge.onBackRequested())
        history.settle()

        assertEquals("a", shell.visited.last())
        assertFalse(bridge.onBackRequested())
        assertEquals(2, history.backCalls)
    }

    // endregion

    // region throwing codecs ---------------------------------------------------------------------

    @Test
    fun `a decode that throws on ready is treated as undecodable`() {
        val (history, _, shell) = ready("/a", decode = { error("bad url") })

        assertEquals(listOf("home"), shell.visited)
        assertEquals("/", history.current.url)
    }

    @Test
    fun `a decode that throws on popstate is treated as undecodable and the bridge keeps working`() {
        var broken = false
        val (history, bridge, shell) = ready(
            "/a",
            decode = { location -> if (broken) error("bad url") else TestCodec.decode(location) },
        )
        bridge.onRouteChanged("b", push = true)
        broken = true

        history.traverseTo(0)
        assertEquals("home", shell.visited.last())
        assertEquals("/", history.current.url)

        broken = false
        bridge.onRouteChanged("c", push = true)
        assertEquals("/c", history.current.url)
    }

    @Test
    fun `an encode that throws skips the history write`() {
        val (history, bridge, _) = ready("/a", encode = { error("cannot encode") })

        bridge.onRouteChanged("b", push = true)
        bridge.onRouteChanged("b", push = false)

        assertEquals(0, history.pushes)
        assertEquals("/a", history.current.url)
    }

    // endregion

    // region url decoration ------------------------------------------------------------------------

    @Test
    fun `an app-supplied decoration is applied to every url written`() {
        val decorate = preserveQueryParameter("api", "?api=http://h:1")
        val (history, bridge, _) = ready("/a?api=http://h:1", decorate = decorate)
        assertEquals("/a?api=http://h:1", history.current.url)

        bridge.onRouteChanged("b", push = true)
        assertEquals("/b?api=http://h:1", history.current.url)

        bridge.onRouteChanged("c", push = false)
        assertEquals("/c?api=http://h:1", history.current.url)
    }

    @Test
    fun `a push whose decorated url is already shown is skipped`() {
        val decorate = preserveQueryParameter("api", "?api=x")
        val (history, bridge, _) = ready("/a?api=x", decorate = decorate)

        bridge.onRouteChanged("a", push = true)

        assertEquals(0, history.pushes)
    }

    // endregion
}
