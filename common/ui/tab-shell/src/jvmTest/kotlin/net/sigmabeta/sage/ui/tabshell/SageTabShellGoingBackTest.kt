package net.sigmabeta.sage.ui.tabshell

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.list.WidthClass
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
    private fun ComposeUiTest.reloadedOnY(isWide: Boolean = false): SideBySideTestApp {
        val history = FakeBrowserHistory("/list")
        sideBridge(history).apply {
            onShellReady(object : ShellNavigation<ShellTarget> {
                override fun navigateTo(route: ShellTarget) = Unit
            })
            listOf("x", "y").forEach { onRouteChanged(ShellTarget("list", SidePage(it)), push = true) }
        }
        return open(SideBySideTestApp(history), isWide)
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
