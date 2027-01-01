package net.sigmabeta.sage.ui.tabshell

import net.sigmabeta.sage.webshell.BrowserNavigation
import net.sigmabeta.sage.webshell.ShellNavigation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which route reports reach the browser when a stack is changed before its composition has reported. */
class ShellEntryOwnerTest {
    private val reports = mutableListOf<Pair<String, Boolean>>()
    private val browser = object : BrowserNavigation<ShellTarget> {
        override fun onShellReady(shell: ShellNavigation<ShellTarget>) = Unit

        override fun onRouteChanged(route: ShellTarget, push: Boolean) {
            reports += route.tabKey to push
        }

        override fun onBackRequested(): Boolean = false
    }
    private val owner = ShellEntryOwner(
        ShellHistory(rootKeyOf = { it }, isWide = { false }).apply { attach(browser) },
    )

    private fun key(name: String) = ShellRequestKey(name, name)

    private fun composed(name: String) = owner.report(key(name), ShellTarget(name))

    private fun catchUp(name: String) = owner.catchUp(key(name), ShellTarget(name))

    @Test
    fun `each composition reports once, and a marked one rewrites`() {
        assertTrue(composed("a"))
        owner.replaceNext()
        assertTrue(composed("b"))
        assertTrue(composed("c"))
        assertEquals(listOf("a" to true, "b" to false, "c" to true), reports)
        assertTrue(owner.isOwner(key("c")))
    }

    @Test
    fun `a screen that has reported needs no catching up`() {
        composed("a")
        catchUp("a")
        assertEquals(listOf("a" to true), reports)
    }

    @Test
    fun `a report made early is not made again, in whichever order the compositions come`() {
        composed("a")
        catchUp("b")
        owner.handOver(key("c"))

        assertFalse(composed("b"), "its effect was launched already")
        assertFalse(composed("c"))
        assertEquals(listOf("a" to true, "b" to true), reports)
        assertTrue(owner.isOwner(key("c")))
    }

    @Test
    fun `early reports are forgotten with the next composition`() {
        composed("a")
        catchUp("b")
        owner.handOver(key("c"))
        composed("c")

        assertTrue(composed("b"))
        assertTrue(composed("c"))
    }

    @Test
    fun `a rewrite that is due is caught up with, and one asked for later is still made`() {
        composed("a")
        owner.replaceNext()
        catchUp("a")
        assertEquals(listOf("a" to true, "a" to false), reports)
        assertFalse(composed("a"))

        owner.handOver(key("b"))
        owner.replaceNext()
        assertTrue(composed("b"))
        assertEquals("b" to false, reports.last())
    }
}
