package net.sigmabeta.sage.ui.tabshell

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.webshell.BrowserNavigation
import net.sigmabeta.sage.webshell.ShellNavigation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** [ShellNavigator.openInPlace] while the browser goes back to the page, over the real bridge. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellGoingBackTest {
    private fun ComposeUiTest.open(app: SideBySideTestApp, isWide: Boolean = false): SideBySideTestApp {
        app.hasRule = false
        app.widthClass = if (isWide) WidthClass.EXPANDED else WidthClass.COMPACT
        setContent { app.Content() }
        settle()
        return app
    }

    private fun ComposeUiTest.act(block: () -> Unit) {
        runOnIdle(block)
        settle()
    }

    /** The shell's Back, and the popstate it causes. */
    private fun ComposeUiTest.back(app: SideBySideTestApp) {
        act { app.shell.back() }
        act { app.history.settle() }
    }

    private fun ComposeUiTest.assertShown(app: SideBySideTestApp, text: String, url: String) {
        onNodeWithText(text).assertIsDisplayed()
        assertEquals("/$url", app.history.current.url)
    }

    /** The entries `list`, `page/x` and `page/y`, loaded again on the last one: only page y is on the stack. */
    private fun ComposeUiTest.reloadedOnY(isWide: Boolean = false) =
        reloaded(SidePage("x"), SidePage("y"), isWide = isWide)

    /** The entry `list` and one for each of [screens], loaded again on the last one. */
    private fun ComposeUiTest.reloaded(vararg screens: Screen, isWide: Boolean = false): SideBySideTestApp =
        open(SideBySideTestApp(historyOf(*screens)), isWide)

    private fun historyOf(vararg screens: Screen): FakeBrowserHistory {
        val history = FakeBrowserHistory("/list")
        sideBridge(history).apply {
            onShellReady(object : ShellNavigation<ShellTarget> {
                override fun navigateTo(route: ShellTarget) = Unit
            })
            screens.forEach { onRouteChanged(ShellTarget("list", it), push = true) }
        }
        return history
    }

    private fun titled(name: String, title: String = "new") = SidePage(name).also { it.title = title }

    private val threePages = listOf("list", "list/page/x", "list/page/y")

    @Test
    fun `a page gone back to that is not on the stack is the screen passed in`() {
        listOf(false, true).forEach { isWide ->
            runComposeUiTest {
                val app = reloadedOnY(isWide)
                val page = titled("x")
                act { app.shell.openInPlace(page) }
                act { app.history.settle() }

                assertShown(app, "Page x title=new", "list/page/x")
                runOnIdle {
                    assertSame(page, app.shell.route.screen)
                    assertEquals(ShellTarget("list", SidePage("x")), app.shell.address?.target)
                    assertEquals(ShellTarget("list", SidePage("y")), app.shell.address?.from)
                }
                assertEquals(threePages, app.urls)

                back(app)
                assertShown(app, "List chosen=null", "list")
                act { app.history.forward() }
                assertShown(app, "Page x", "list/page/x")
            }
        }
    }

    @Test
    fun `a page gone back to with another address rewrites its entry and keeps those ahead`() {
        listOf(false, true).forEach { isBackFirst ->
            runComposeUiTest {
                val app = reloaded(SideSheet("a", "9"), SidePage("y"))
                if (isBackFirst) act { app.shell.back() }
                act { app.shell.openInPlace(SideSheet("a")) }
                act { app.history.settle() }

                assertShown(app, "Sheet a size=null", "list/sheet/a")
                assertEquals(listOf("list", "list/sheet/a", "list/page/y"), app.urls)
                assertEquals(1, app.history.index)

                // The rewrite is done, so the next page gets an entry again.
                act { app.history.forward() }
                assertShown(app, "Page y", "list/page/y")
                act { app.shell.push(SidePage("z")) }
                assertEquals(listOf("list", "list/sheet/a", "list/page/y", "list/page/z"), app.urls)
            }
        }
    }

    @Test
    fun `another page opened while going back to one with another address takes its entry`() = runComposeUiTest {
        val app = reloaded(SideSheet("a", "9"), SidePage("y"))
        act {
            app.shell.openInPlace(SideSheet("a"))
            app.shell.openInPlace(SidePage("z"))
        }
        act { app.history.settle() }
        assertShown(app, "Page z", "list/page/z")
        assertEquals(listOf("list", "list/page/z", "list/page/y"), app.urls)
        assertEquals(1, app.history.backCalls)
    }

    @Test
    fun `going back twice to pages with other addresses rewrites both entries`() = runComposeUiTest {
        val app = reloaded(SideSheet("b", "8"), SideSheet("a", "9"), SidePage("y"))
        act {
            app.shell.openInPlace(SideSheet("a"))
            app.shell.openInPlace(SideSheet("b"))
        }
        repeat(2) { act { app.history.settle() } }
        assertShown(app, "Sheet b size=null", "list/sheet/b")
        assertEquals(listOf("list", "list/sheet/b", "list/sheet/a", "list/page/y"), app.urls)
        assertEquals(1, app.history.index)
        assertEquals(2, app.history.backCalls)
    }

    @Test
    fun `a page on the stack whose entry has another address is kept and rewrites it`() = runComposeUiTest {
        val app = open(SideBySideTestApp(FakeBrowserHistory("/list")))
        val sheet = SideSheet("a")
        act { app.shell.push(sheet) }
        act { app.shell.push(SidePage("y")) }
        // As after a load whose back stack names the page without the option.
        runOnIdle { app.history.entries[1] = app.history.entries[1].copy(url = "/list/sheet/a?x=9") }
        act { app.shell.openInPlace(SideSheet("a", "7")) }
        act { app.history.settle() }

        assertShown(app, "Sheet a size=null", "list/sheet/a")
        runOnIdle { assertSame(sheet, app.shell.route.screen) }
        assertEquals(listOf("list", "list/sheet/a", "list/page/y"), app.urls)
    }

    @Test
    fun `a Back that arrives within the call shows the screens passed in`() = runComposeUiTest {
        val app = reloaded(SidePage("x"), SidePage("w"), SidePage("y"))
        app.history.isImmediate = true
        listOf("w" to 2, "x" to 1).forEach { (name, index) ->
            act { app.shell.openInPlace(titled(name)) }
            assertShown(app, "Page $name title=new", "list/page/$name")
            assertEquals(index, app.history.index)
        }
        assertEquals(2, app.history.backCalls)

        act { app.shell.openInPlace(titled("z")) }
        assertShown(app, "Page z title=new", "list/page/z")
        assertEquals(listOf("list", "list/page/z", "list/page/w", "list/page/y"), app.urls)
    }

    @Test
    fun `a second opening after a Back that arrived within the call takes the entry reached`() = runComposeUiTest {
        val app = reloadedOnY()
        app.history.isImmediate = true
        act {
            app.shell.openInPlace(titled("x"))
            app.shell.openInPlace(titled("z"))
        }
        assertShown(app, "Page z title=new", "list/page/z")
        assertEquals(listOf("list", "list/page/z", "list/page/y"), app.urls)
        assertEquals(1, app.history.backCalls)
    }

    @Test
    fun `after the shell's Back arrived within the call the next opening goes back again`() = runComposeUiTest {
        val app = reloaded(SidePage("x"), SidePage("w"), SidePage("y"))
        app.history.isImmediate = true
        act { app.shell.back() }
        assertShown(app, "Page w", "list/page/w")
        act { app.shell.openInPlace(titled("x")) }
        assertEquals(2, app.history.backCalls)
        assertShown(app, "Page x title=new", "list/page/x")
    }

    /** A bridge that doesn't go back while it [refuses]. */
    private class RefusingBrowser(
        private val bridge: BrowserNavigation<ShellTarget>,
    ) : BrowserNavigation<ShellTarget> by bridge {
        var refuses = true

        override fun onBackRequested(): Boolean = !refuses && bridge.onBackRequested()
    }

    @Test
    fun `a refused Back leaves nothing behind`() {
        listOf<(ShellNavigator) -> Unit>({ it.openInPlace(SidePage("w")) }, { it.back() }).forEach { request ->
            runComposeUiTest {
                val history = historyOf(SidePage("x"), SidePage("w"), SidePage("y"))
                val browser = RefusingBrowser(sideBridge(history))
                val app = open(SideBySideTestApp(history, browser))
                act { request(app.shell) }
                // Opened at once, and not kept for an arrival that doesn't come.
                act { app.shell.openInPlace(titled("z")) }
                assertEquals("/list/page/z", history.current.url)

                browser.refuses = false
                act { app.shell.openInPlace(titled("w")) }
                assertEquals(1, history.backCalls)
                act { history.settle() }
                assertShown(app, "Page w title=new", "list/page/w")
            }
        }
    }

    @Test
    fun `the stack below a page gone back to is the one its address has`() = runComposeUiTest {
        val history = FakeBrowserHistory("/list/part/a/1")
        history.push(mapOf("test-app" to true, "depth" to 1, "behind" to "/list/part/a/1"), "/list/page/y")
        val app = open(SideBySideTestApp(history))
        val part = SidePart("a", "1")
        act { app.shell.openInPlace(part) }
        act { app.history.settle() }
        runOnIdle { assertSame(part, app.shell.route.screen) }
        act { app.shell.pop() }
        onNodeWithText("Item a").assertIsDisplayed()
    }

    @Test
    fun `a page gone back to that is on the stack keeps its instance`() = runComposeUiTest {
        val app = open(SideBySideTestApp(FakeBrowserHistory("/list")))
        val page = titled("x", "first")
        act { app.shell.push(page) }
        act { app.shell.push(SidePage("y")) }
        act {
            app.shell.openInPlace(titled("x"))
            app.shell.openInPlace(titled("x"))
        }
        act { app.history.settle() }
        assertShown(app, "Page x title=first", "list/page/x")
        runOnIdle { assertSame(page, app.shell.route.screen) }
        assertEquals(1, app.history.backCalls)
    }

    @Test
    fun `the screen passed in is forgotten when something else comes first`() {
        val others = listOf<ComposeUiTest.(SideBySideTestApp) -> Unit>(
            { act { it.history.traverseTo(0) } },
            { act { it.shell.push(SidePage("z")) } },
            { act { it.shell.pushOrReturnTo(SidePage("z")) } },
            { act { it.shell.navigateTo(ShellTarget("list", SidePage("z"))) } },
            { act { it.shell.pop() } },
            { act { it.shell.selectTab("other") } },
            {
                act { it.isShown = false }
                act { it.isShown = true }
            },
        )
        others.forEachIndexed { index, other ->
            runComposeUiTest {
                val app = reloadedOnY()
                act { app.shell.openInPlace(titled("x")) }
                other(app)
                act { app.history.traverseTo(1) }
                onNodeWithText("Page x").assertIsDisplayed()
                assertEquals("/list/page/x", app.history.current.url, "case $index")
            }
        }
    }

    @Test
    fun `a second opening of the page goes back once, and the last screen is shown`() = runComposeUiTest {
        val app = reloadedOnY()
        act { app.shell.openInPlace(titled("x", "first")) }
        act { app.shell.openInPlace(titled("x", "second")) }
        assertEquals(1, app.history.backCalls)
        act { app.history.settle() }
        assertShown(app, "Page x title=second", "list/page/x")
        assertEquals(1, app.history.index)
        assertEquals(threePages, app.urls)
    }

    @Test
    fun `another page opened while going back is opened in place on arrival`() = runComposeUiTest {
        val app = reloadedOnY()
        act {
            app.shell.openInPlace(titled("x"))
            app.shell.openInPlace(SidePage("w"))
            app.shell.openInPlace(titled("z"))
        }
        assertEquals(1, app.history.backCalls)
        assertShown(app, "Page y", "list/page/y")
        act { app.history.settle() }
        assertShown(app, "Page z title=new", "list/page/z")
        assertEquals(listOf("list", "list/page/z", "list/page/y"), app.urls)
        assertEquals(1, app.history.index)
        back(app)
        assertShown(app, "List chosen=null", "list")
    }

    @Test
    fun `the page on top opened while going back from it stays`() = runComposeUiTest {
        val app = reloadedOnY()
        act {
            app.shell.openInPlace(titled("x"))
            app.shell.openInPlace(SidePage("y"))
        }
        act { app.history.settle() }
        assertShown(app, "Page y", "list/page/y")
        assertEquals(1, app.history.backCalls)
    }

    @Test
    fun `the first page opened again while going back to it wins`() = runComposeUiTest {
        val app = reloadedOnY()
        act {
            app.shell.openInPlace(titled("x", "first"))
            app.shell.openInPlace(SidePage("z"))
            app.shell.openInPlace(titled("x", "last"))
        }
        act { app.history.settle() }
        assertShown(app, "Page x title=last", "list/page/x")
        assertEquals(threePages, app.urls)
    }

    @Test
    fun `a page opened while going back is dropped when the tab is left on arrival`() = runComposeUiTest {
        val app = reloadedOnY()
        act {
            app.shell.openInPlace(titled("x"))
            app.shell.openInPlace(SidePage("z"))
        }
        act {
            app.history.settle()
            app.shell.selectTab("other")
        }
        assertShown(app, "Page other-root", "other")
    }

    @Test
    fun `opening the page the shell's Back goes to asks for no second Back`() = runComposeUiTest {
        val app = reloadedOnY()
        act { app.shell.back() }
        act { app.shell.openInPlace(titled("x")) }
        assertEquals(1, app.history.backCalls)
        act { app.history.settle() }
        assertShown(app, "Page x title=new", "list/page/x")
        assertEquals(threePages, app.urls)

        // Once it has arrived, the next one goes back again.
        act { app.history.forward() }
        act { app.shell.openInPlace(titled("x")) }
        assertEquals(2, app.history.backCalls)
    }

    @Test
    fun `another page opened after the shell's Back is left when that arrives`() = runComposeUiTest {
        val app = reloadedOnY()
        act { app.shell.back() }
        act { app.shell.openInPlace(SidePage("z")) }
        assertShown(app, "Page z", "list/page/z")
        act { app.history.settle() }
        assertShown(app, "Page x", "list/page/x")
        assertEquals(listOf("list", "list/page/x", "list/page/z"), app.urls)
        assertEquals(1, app.history.backCalls)
    }

    @Test
    fun `a page pushed while going back does not lead to a second Back`() = runComposeUiTest {
        val app = reloadedOnY()
        act { app.shell.openInPlace(titled("x")) }
        act { app.shell.push(SidePage("z")) }
        act { app.shell.openInPlace(SidePage("y")) }
        assertEquals(1, app.history.backCalls)
        act { app.history.settle() }
        assertShown(app, "Page y", "list/page/y")
        assertEquals(threePages + "list/page/z", app.urls)
    }
}
