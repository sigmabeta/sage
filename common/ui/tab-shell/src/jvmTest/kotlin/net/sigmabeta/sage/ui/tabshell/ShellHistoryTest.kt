package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.webshell.BrowserNavigation
import net.sigmabeta.sage.webshell.ShellNavigation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which entries the shell writes, over the real bridge and without a composition. */
class ShellHistoryTest {
    private val browser = FakeBrowserHistory("/list")
    private val bridge = sideBridge(browser)
    private var isWide = false
    private val history = ShellHistory(rootKeyOf = { "$it-root" }, isWide = { isWide })

    private val list = ShellTarget("list")
    private val a = ShellTarget("list", SideItem("a"))
    private val b = ShellTarget("list", SideItem("b"))
    private val part = ShellTarget("list", SidePart("a", "1"))
    private val page = ShellTarget("list", SidePage("x"))

    private val urls: List<String> get() = browser.entries.map { it.url.removePrefix("/") }

    init {
        load()
    }

    private fun load() {
        history.attach(bridge)
        bridge.onShellReady(
            object : ShellNavigation<ShellTarget> {
                override fun navigateTo(route: ShellTarget) = history.onAddress(route)
            },
        )
    }

    private fun wide(block: () -> Unit) {
        isWide = true
        history.onWide()
        block()
        isWide = false
    }

    private fun push(vararg routes: ShellTarget) = routes.forEach { history.report(it, push = true) }

    @Test
    fun `in a wide window a list and its items share an entry`() = wide {
        push(a, b, list, a)
        assertEquals(listOf("list/item/a"), urls)

        push(part)
        assertEquals(listOf("list/item/a", "list/part/a/1"), urls)
        push(b)
        assertEquals(listOf("list/item/a", "list/part/a/1", "list/item/b"), urls)
    }

    @Test
    fun `in a wide window pages that are no items get entries as ever`() = wide {
        push(page, ShellTarget("other"), list, page)
        assertEquals(listOf("list", "list/page/x", "other", "list", "list/page/x"), urls)
    }

    @Test
    fun `in a wide window a list named by its root screen is the root`() = wide {
        push(ShellTarget("other"), a)
        push(ShellTarget("list", SidePage("x")), ShellTarget("list", SideItem("a")))
        assertEquals(listOf("list", "other", "list/item/a", "list/page/x", "list/item/a"), urls)
    }

    @Test
    fun `in a wide window an item of an item shares the outermost list's entry`() = wide {
        val sub = ShellTarget("list", SideSubItem("s"))
        push(a, sub, a)
        assertEquals(listOf("list/item/a"), urls)
        push(sub, list, sub, b)
        assertEquals(listOf("list/item/b"), urls)
        push(part, sub)
        assertEquals(listOf("list/item/b", "list/part/a/1", "list/sub/s"), urls)
    }

    /** [id] `1` and `2` each name the other as their list. */
    private data class LoopItem(val id: String) : ShellItemScreen {
        override val key: String get() = "loop/$id"
        override val listScreen: Screen get() = LoopItem(if (id == "1") "2" else "1")

        @Composable
        override fun Content() = Unit
    }

    @Test
    fun `items that name each other as their list are one page`() = wide {
        val seen = mutableListOf<Boolean>()
        val browser = object : BrowserNavigation<ShellTarget> by bridge {
            override fun onRouteChanged(route: ShellTarget, push: Boolean) {
                seen += push
            }
        }
        history.attach(browser)
        push(ShellTarget("list", LoopItem("1")), ShellTarget("list", LoopItem("2")), ShellTarget("list", LoopItem("1")))
        assertEquals(listOf(true, false, false), seen)
    }

    @Test
    fun `in a narrow window every page gets an entry`() {
        push(a, part, b)
        assertEquals(listOf("list", "list/item/a", "list/part/a/1", "list/item/b"), urls)
    }

    @Test
    fun `an item that was beside its list gets the list's entry once`() {
        wide { push(a) }
        repeat(2) {
            history.showItemPage(a, list, wasBeside = true)
            assertEquals(listOf("list", "list/item/a"), urls)
        }
    }

    @Test
    fun `an item chosen but not reported yet gets an entry after its list's`() {
        history.showItemPage(a, list, wasBeside = true)
        assertEquals(listOf("list", "list/item/a"), urls)
        history.showItemPage(b, list, wasBeside = true)
        assertEquals(listOf("list", "list/item/b"), urls)
    }

    @Test
    fun `an item opened in a narrow window keeps its history`() {
        push(page, a)
        history.showItemPage(a, list, wasBeside = false)
        assertEquals(listOf("list", "list/page/x", "list/item/a"), urls)
    }

    @Test
    fun `an item whose entry was last shown wide gets its list's`() {
        push(page, a, ShellTarget("other"))
        wide { browser.traverseTo(2) }
        history.showItemPage(a, list, wasBeside = false)
        assertEquals(listOf("list", "list/page/x", "list", "list/item/a"), urls)
    }

    @Test
    fun `an entry current while the window is wide for a moment counts`() {
        push(page, a)
        wide { }
        history.showItemPage(a, list, wasBeside = false)
        assertEquals(listOf("list", "list/page/x", "list", "list/item/a"), urls)
    }

    @Test
    fun `a new entry does not inherit that an older one at its depth was shown wide`() {
        push(page)
        wide { push(a, ShellTarget("other"), b) }
        browser.traverseTo(1)

        push(b)
        history.showItemPage(b, list, wasBeside = false)
        assertEquals(listOf("list", "list/page/x", "list/item/b"), urls)

        push(page, a)
        history.showItemPage(a, list, wasBeside = false)
        assertEquals(listOf("list", "list/page/x", "list/item/b", "list/page/x", "list/item/a"), urls)
    }

    @Test
    fun `the item's entry after its list's is not one shown wide`() {
        push(page)
        wide { push(a) }
        history.showItemPage(a, list, wasBeside = true)
        // The list's entry becomes another page, so that the item has none behind it.
        browser.traverseTo(2)
        history.report(page, push = false)
        browser.traverseTo(3)
        history.showItemPage(a, list, wasBeside = false)
        assertEquals(listOf("list", "list/page/x", "list/page/x", "list/item/a"), urls)
    }

    @Test
    fun `a shell that attaches again forgets what was shown wide`() {
        push(page)
        wide { push(a) }
        load()
        history.showItemPage(a, list, wasBeside = false)
        assertEquals(listOf("list", "list/page/x", "list/item/a"), urls)
    }

    @Test
    fun `three steps get the middle one's entry`() {
        wide { push(part) }
        history.showItemPage(part, a, wasBeside = false)
        assertEquals(listOf("list", "list/item/a", "list/part/a/1"), urls)
    }

    @Test
    fun `a page is behind by its key, and a root by its tab`() {
        push(a, b)
        assertTrue(history.isBehind(a))
        assertFalse(history.isBehind(list))
        assertFalse(history.isBehind(ShellTarget("other", SideItem("a"))))
        browser.traverseTo(1)
        assertTrue(history.isBehind(list))
        browser.traverseTo(0)
        assertFalse(history.isBehind(list))
    }

    @Test
    fun `without a browser nothing happens`() {
        val none = ShellHistory(rootKeyOf = { null }, isWide = { true })
        none.onWide()
        none.report(a, push = true)
        none.showItemPage(a, list, wasBeside = true)
        assertFalse(none.isBehind(list))
    }
}
