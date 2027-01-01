package net.sigmabeta.sage.ui.tabshell

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.webshell.BrowserNavigation
import net.sigmabeta.sage.webshell.ShellNavigation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A list beside its open item in the real shell, over the real bridge, across widths. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellSideBySideTest {
    private fun ComposeUiTest.open(
        url: String = "/list",
        isWide: Boolean = false,
        app: SideBySideTestApp = SideBySideTestApp(FakeBrowserHistory(url)),
    ): SideBySideTestApp {
        app.widthClass = if (isWide) WidthClass.EXPANDED else WidthClass.COMPACT
        setContent { app.Content() }
        settle()
        return app
    }

    private fun ComposeUiTest.act(block: () -> Unit) {
        runOnIdle(block)
        settle()
    }

    private fun ComposeUiTest.resize(app: SideBySideTestApp, isWide: Boolean) =
        act { app.widthClass = if (isWide) WidthClass.EXPANDED else WidthClass.COMPACT }

    private fun ComposeUiTest.choose(app: SideBySideTestApp, id: String) = act { app.choose(id) }

    /** The shell's Back, and the popstate it may cause. */
    private fun ComposeUiTest.back(app: SideBySideTestApp) {
        act { app.shell.back() }
        act { app.history.settle() }
    }

    private fun ComposeUiTest.assertShown(app: SideBySideTestApp, text: String, url: String) {
        onNodeWithText(text).assertIsDisplayed()
        assertEquals("/$url", app.history.current.url)
    }

    private fun SideBySideTestApp.item(id: String) = navigators.getValue(SideItem(id).key)

    // region rearrange: resizing --------------------------------------------------------------------

    @Test
    fun `an item chosen wide gets its list's entry once, and Back shows the list`() = runComposeUiTest {
        val app = open(isWide = true)
        choose(app, "a")
        choose(app, "b")
        assertEquals(listOf("list/item/b"), app.urls)
        repeat(2) {
            resize(app, isWide = false)
            assertShown(app, "Item b", "list/item/b")
            assertEquals(listOf("list", "list/item/b"), app.urls)
            resize(app, isWide = true)
            assertShown(app, "List chosen=b", "list/item/b")
            assertEquals(listOf("list", "list/item/b"), app.urls)
        }
        resize(app, isWide = false)
        back(app)
        assertShown(app, "List chosen=null", "list")
        act { app.history.forward() }
        assertShown(app, "Item b", "list/item/b")
        assertEquals(listOf("list", "list/item/b"), app.urls)
    }

    @Test
    fun `an item opened narrow keeps its history across resizes`() = runComposeUiTest {
        val app = open()
        choose(app, "a")
        repeat(2) {
            resize(app, isWide = true)
            assertShown(app, "List chosen=a", "list/item/a")
            resize(app, isWide = false)
            assertShown(app, "Item a", "list/item/a")
            assertEquals(listOf("list", "list/item/a"), app.urls)
        }
        resize(app, isWide = true)
        back(app)
        assertShown(app, "List chosen=null", "list")
        act { app.history.forward() }
        assertShown(app, "List chosen=a", "list/item/a")
        assertEquals(listOf("list", "list/item/a"), app.urls)
    }

    @Test
    fun `a link opened narrow keeps its one entry, and Back shows the list`() = runComposeUiTest {
        val app = open("/list/item/a")
        assertShown(app, "Item a", "list/item/a")
        back(app)
        assertShown(app, "List chosen=null", "list")
        assertEquals(listOf("list"), app.urls)
    }

    @Test
    fun `after a reload narrowing adds no second list entry`() = runComposeUiTest {
        val history = FakeBrowserHistory("/list")
        sideBridge(history).apply {
            onShellReady(object : ShellNavigation<ShellTarget> {
                override fun navigateTo(route: ShellTarget) = Unit
            })
            onRouteChanged(ShellTarget("list", SideItem("a")), push = true)
        }
        val app = open(isWide = true, app = SideBySideTestApp(history))
        assertShown(app, "List chosen=a", "list/item/a")

        resize(app, isWide = false)
        assertShown(app, "Item a", "list/item/a")
        assertEquals(listOf("list", "list/item/a"), app.urls)
    }

    @Test
    fun `an item reached by Back gets the list entry that was rewritten wide`() = runComposeUiTest {
        val app = open("/other")
        navItem("Tab list").performClick()
        settle()
        choose(app, "a")
        back(app)
        resize(app, isWide = true)
        choose(app, "b")
        assertEquals(listOf("other", "list/item/b", "list/item/a"), app.urls)
        act { app.history.forward() }
        resize(app, isWide = false)
        assertEquals(listOf("other", "list/item/b", "list", "list/item/a"), app.urls)

        back(app)
        back(app)
        assertShown(app, "Item b", "list/item/b")
        assertEquals(listOf("other", "list", "list/item/b"), app.urls)
        back(app)
        assertShown(app, "List chosen=null", "list")
    }

    @Test
    fun `an item in two entries gets its list's entry in each`() = runComposeUiTest {
        val app = open("/other")
        navItem("Tab list").performClick()
        settle()
        choose(app, "a")
        back(app)
        resize(app, isWide = true)
        choose(app, "a")
        act { app.history.forward() }
        resize(app, isWide = false)
        assertEquals(listOf("other", "list/item/a", "list", "list/item/a"), app.urls)
        back(app)
        back(app)
        repeat(2) {
            resize(app, isWide = true)
            resize(app, isWide = false)
            assertShown(app, "Item a", "list/item/a")
            assertEquals(listOf("other", "list", "list/item/a"), app.urls)
        }
    }

    @Test
    fun `a page when wide keeps its own entry and gets its list's between`() = runComposeUiTest {
        val app = open("/other", isWide = true)
        navItem("Tab list").performClick()
        settle()
        act { app.shell.push(SidePart("a", "1")) }
        assertEquals(listOf("other", "list", "list/part/a/1"), app.urls)
        repeat(2) {
            resize(app, isWide = false)
            assertShown(app, "Part 1 of a", "list/part/a/1")
            assertEquals(listOf("other", "list", "list/item/a", "list/part/a/1"), app.urls)
            resize(app, isWide = true)
            assertEquals(listOf("other", "list", "list/item/a", "list/part/a/1"), app.urls)
        }
        resize(app, isWide = false)
        back(app)
        assertShown(app, "Item a", "list/item/a")
        back(app)
        assertShown(app, "List chosen=null", "list")
        assertEquals(listOf("other", "list", "list/item/a", "list/part/a/1"), app.urls)
    }

    @Test
    fun `narrowing under a page with an address opens the item on return`() = narrowUnder(SidePage("x"))

    @Test
    fun `narrowing under a page without an address opens the item on return`() = narrowUnder(SidePage(HIDDEN))

    private fun narrowUnder(cover: SidePage) = runComposeUiTest {
        val app = open(isWide = true)
        choose(app, "a")
        act { app.shell.push(cover) }
        resize(app, isWide = false)
        onNodeWithText("Page ${cover.name}").assertIsDisplayed()
        back(app)
        assertShown(app, "Item a", "list/item/a")
        assertEquals(listOf("list", "list/item/a"), app.urls)
        back(app)
        assertShown(app, "List chosen=null", "list")
    }

    @Test
    fun `a tab left with an item open returns to it over its list`() = runComposeUiTest {
        val app = open()
        choose(app, "a")
        navItem("Tab other").performClick()
        settle()
        navItem("Tab list").performClick()
        settle()
        assertShown(app, "Item a", "list/item/a")
        assertEquals(listOf("list", "list/item/a", "other", "list", "list/item/a"), app.urls)
        back(app)
        assertShown(app, "List chosen=null", "list")
    }

    private fun ComposeUiTest.filter(app: SideBySideTestApp, value: String?) = act { app.filter = value }

    @Test
    fun `a filtered list's entry is the list's, so a resize adds none`() = runComposeUiTest {
        val app = open()
        filter(app, "1")
        choose(app, "a")
        repeat(2) {
            resize(app, isWide = true)
            resize(app, isWide = false)
            assertShown(app, "Item a", "list/item/a")
            assertEquals(listOf("list?x=1", "list/item/a"), app.urls)
        }
        back(app)
        assertShown(app, "List chosen=null filter=1", "list?x=1")
        runOnIdle { assertFalse(app.shell.canPop, "it is the list, not a copy of it") }
        act { app.history.forward() }
        assertShown(app, "Item a", "list/item/a")
        assertEquals(listOf("list?x=1", "list/item/a"), app.urls)
    }

    @Test
    fun `an item chosen wide in a filtered list gets the filtered list's entry`() = runComposeUiTest {
        val app = open(isWide = true)
        filter(app, "1")
        choose(app, "a")
        assertEquals(listOf("list/item/a"), app.urls)
        resize(app, isWide = false)
        assertEquals(listOf("list?x=1", "list/item/a"), app.urls)
        back(app)
        assertShown(app, "List chosen=null filter=1", "list?x=1")
    }

    @Test
    fun `an item pushed wide from a filtered list rewrites its entry`() = runComposeUiTest {
        val app = open(isWide = true)
        filter(app, "1")
        act { app.shell.push(SideItem("a")) }
        assertShown(app, "List chosen=a filter=1", "list/item/a")
        assertEquals(listOf("list/item/a"), app.urls)
    }

    @Test
    fun `an item pushed wide after Back to a filtered list rewrites its entry`() = runComposeUiTest {
        val app = open(isWide = true)
        filter(app, "1")
        navItem("Tab other").performClick()
        settle()
        act { app.history.traverseTo(0) }
        // The first visit opens the address anew; the second finds the list as it was.
        act { app.shell.pop() }
        act { app.shell.push(SidePage("x")) }
        back(app)
        act { app.shell.push(SideItem("a")) }
        assertEquals("/list/item/a", app.history.current.url)
        assertEquals(0, app.history.index)
    }

    @Test
    fun `a filter changed beside an open item is in the list's address after Back`() {
        listOf("2", null).forEach { later ->
            runComposeUiTest {
                val app = open()
                filter(app, "1")
                choose(app, "a")
                resize(app, isWide = true)
                filter(app, later)
                resize(app, isWide = false)
                assertEquals(listOf("list?x=1", "list/item/a"), app.urls)
                back(app)
                if (later == null) {
                    assertShown(app, "List chosen=null", "list")
                } else {
                    assertShown(app, "List chosen=null filter=$later", "list?x=$later")
                }
            }
        }
    }

    @Test
    fun `without a browser a filtered list keeps its route across widths`() = runComposeUiTest {
        val app = open(app = SideBySideTestApp(FakeBrowserHistory("/list"), bridge = null))
        filter(app, "1")
        choose(app, "a")
        resize(app, isWide = true)
        resize(app, isWide = false)
        back(app)
        runOnIdle { assertEquals(ShellTarget("list", SideFilteredList("1")), app.shell.route) }
    }

    @Test
    fun `without a browser the stack follows the width`() = runComposeUiTest {
        val history = FakeBrowserHistory("/list")
        val app = open(app = SideBySideTestApp(history, bridge = null))
        choose(app, "a")
        resize(app, isWide = true)
        onNodeWithText("List chosen=a").assertIsDisplayed()
        runOnIdle {
            assertFalse(app.shell.canPop)
            assertEquals(ShellTarget("list", SideItem("a")), app.shell.route)
            assertNull(app.shell.address)
        }
        resize(app, isWide = false)
        onNodeWithText("Item a").assertIsDisplayed()
        back(app)
        onNodeWithText("List chosen=null").assertIsDisplayed()
        assertEquals(0, history.pushes + history.replaces)
    }

    // endregion

    // region rearrange: single calls ------------------------------------------------------------------

    /** The app at [url] with its own rule off. */
    private fun ComposeUiTest.openManual(url: String = "/list", isWide: Boolean = false) =
        open(url, isWide, SideBySideTestApp(FakeBrowserHistory(url)).apply { hasRule = false })

    @Test
    fun `a stack without the item's list adds no entry`() = runComposeUiTest {
        val app = openManual()
        act { app.shell.rearrange(listOf(SidePage("x"), SideItem("a"))) }
        assertShown(app, "Item a", "list/item/a")
        assertEquals(listOf("list/item/a"), app.urls)
        act { app.shell.pop() }
        onNodeWithText("Page x").assertIsDisplayed()
    }

    @Test
    fun `a screen that stays on the stack keeps its instance, and an equal stack changes nothing`() = runComposeUiTest {
        val app = openManual()
        val page = SidePage("x")
        act { app.shell.push(page) }
        val writes = app.history.pushes + app.history.replaces
        act { app.shell.rearrange(listOf(SidePage("x"))) }
        runOnIdle { assertSame(page, app.shell.route.screen) }
        assertEquals(writes, app.history.pushes + app.history.replaces)
    }

    @Test
    fun `a push and a rearrange in one moment keep both entries`() = runComposeUiTest {
        val app = openManual()
        act {
            app.shell.push(SidePage("x"))
            app.shell.rearrange(listOf(SidePage("y")))
            app.shell.push(SidePage("z"))
        }
        assertEquals(listOf("list", "list/page/y", "list/page/z"), app.urls)
    }

    @Test
    fun `a call for a tab chosen for the first time waits for it`() = runComposeUiTest {
        val app = openManual("/other")
        act {
            app.shell.selectTab("list")
            app.shell.rearrange(listOf(SideItem("a")))
        }
        assertShown(app, "Item a", "list/item/a")
        assertEquals(listOf("other", "list", "list/item/a"), app.urls)
    }

    @Test
    fun `a call that waits is dropped when its tab is left first`() {
        listOf<(ShellNavigator) -> Unit>(
            { it.rearrange(listOf(SideItem("a"))) },
            { it.openInPlace(SideItem("a")) },
        ).forEach { call ->
            val app = SideBySideTestApp(FakeBrowserHistory("/other")).apply { hasRule = false }
            runComposeUiTest {
                open(app = app)
                act {
                    app.shell.selectTab("list")
                    call(app.shell)
                    app.shell.selectTab("third")
                }
                assertShown(app, "Page third-root", "third")
                assertEquals(listOf("other", "third"), app.urls)
                navItem("Tab list").performClick()
                settle()
                assertShown(app, "List chosen=null", "list")
                assertEquals(listOf("other", "third", "list"), app.urls)
            }
        }
    }

    @Test
    fun `a screen's call while the browser opens another tab writes nothing`() {
        listOf<(ShellNavigator) -> Unit>(
            { it.rearrange(listOf(SideItem("b"))) },
            { it.openInPlace(SideItem("b")) },
        ).forEach { call ->
            val app = SideBySideTestApp(FakeBrowserHistory("/other/page/x")).apply { hasRule = false }
            runComposeUiTest {
                open(app = app)
                navItem("Tab list").performClick()
                settle()
                act { app.shell.push(SideItem("a")) }
                act {
                    app.history.traverseTo(0)
                    call(app.item("a"))
                }
                assertShown(app, "Page x", "other/page/x")
                assertEquals(listOf("other/page/x", "list", "list/item/a"), app.urls)
                act { app.shell.pop() }
                onNodeWithText("Page other-root").assertIsDisplayed()
            }
        }
    }

    @Test
    fun `a call from a covered screen does nothing`() = runComposeUiTest {
        val app = openManual()
        act { app.shell.push(SideItem("a")) }
        act { app.shell.push(SidePage("x")) }
        val urls = app.urls
        act {
            app.item("a").rearrange(emptyList(), open = SideItem("a"))
            app.item("a").openInPlace(SideItem("b"))
        }
        assertShown(app, "Page x", "list/page/x")
        assertEquals(urls, app.urls)
    }

    // endregion

    // region address ----------------------------------------------------------------------------------

    @Test
    fun `each address the browser applies is a new one, with what was shown before`() = runComposeUiTest {
        val app = open("/list/item/a", isWide = true)
        val loaded = app.shell.address!!
        assertEquals(ShellTarget("list", SideItem("a")), loaded.target)
        assertNull(loaded.from)
        assertFalse(loaded.isPending, "the app followed it")

        navItem("Tab other").performClick()
        settle()
        assertSame(loaded, app.shell.address)
        act { app.history.traverseTo(0) }
        val back = app.shell.address!!
        assertNotSame(loaded, back)
        assertEquals(loaded.target, back.target)
        assertEquals(ShellTarget("other"), back.from)

        act { app.history.forward() }
        assertEquals(ShellTarget("other"), app.shell.address!!.target)
        assertTrue(app.shell.address!!.isPending, "no screen there follows addresses")
        assertEquals(listOf(loaded, back), app.followed)
    }

    @Test
    fun `an address that names what is on top already is followed too`() = runComposeUiTest {
        val app = open(isWide = true)
        choose(app, "a")
        act { app.shell.push(SidePart("a", "1")) }
        back(app)
        choose(app, "b")
        assertShown(app, "List chosen=b", "list/item/b")
        act { app.history.traverseTo(0) }
        assertEquals(ShellTarget("list", SideItem("b")), app.followed.last().target)
        assertEquals(3, app.followed.size)
    }

    @Test
    fun `an address is taken once`() {
        val address = ShellAddress(ShellTarget("list"), from = null)
        assertTrue(address.isPending)
        assertTrue(address.take())
        assertFalse(address.isPending)
        assertFalse(address.take())
    }

    @Test
    fun `an address says what it names without its back stack`() = runComposeUiTest {
        val app = open("/list/part/a/1")
        assertEquals(ShellTarget("list", SidePart("a", "1")), app.followed.single().target)
        onNodeWithText("Part 1 of a").assertIsDisplayed()
        back(app)
        assertShown(app, "Item a", "list/item/a")
    }

    @Test
    fun `a wide address leaves out the pages that are beside their list`() = runComposeUiTest {
        val app = openManual("/list/part/a/1", isWide = true)
        act { app.shell.pop() }
        onNodeWithText("List chosen=null").assertIsDisplayed()
    }

    // endregion

    // region openInPlace ------------------------------------------------------------------------------

    @Test
    fun `another page opens in place, in the same entry`() = openInPlaceAtBothWidths { app ->
        act { app.shell.push(SidePage("x")) }
        act { app.shell.openInPlace(SidePage("y")) }
        assertShown(app, "Page y", "list/page/y")
        assertEquals(listOf("list", "list/page/y"), app.urls)
        back(app)
        onNodeWithText("List chosen=null").assertIsDisplayed()
    }

    @Test
    fun `the page right behind is gone back to`() = openInPlaceAtBothWidths { app ->
        act { app.shell.push(SidePage("x")) }
        act { app.shell.push(SidePage("y")) }
        act { app.shell.openInPlace(SidePage("x")) }
        act { app.history.settle() }
        assertShown(app, "Page x", "list/page/x")
        assertEquals(1, app.history.index)
        assertEquals(listOf("list", "list/page/x", "list/page/y"), app.urls)
    }

    @Test
    fun `a page further down is returned to, in the same entry`() = openInPlaceAtBothWidths { app ->
        val below = SidePage("x")
        listOf(below, SidePage("y"), SidePage("z")).forEach { page -> act { app.shell.push(page) } }
        act { app.shell.openInPlace(SidePage("x")) }
        assertShown(app, "Page x", "list/page/x")
        runOnIdle { assertSame(below, app.shell.route.screen) }
        assertEquals(listOf("list", "list/page/x", "list/page/y", "list/page/x"), app.urls)
    }

    @Test
    fun `the page on top stays as it is`() = openInPlaceAtBothWidths { app ->
        act { app.shell.push(SidePage("x")) }
        val writes = app.history.pushes + app.history.replaces
        act { app.shell.openInPlace(SidePage("x")) }
        assertEquals(writes, app.history.pushes + app.history.replaces)
    }

    private fun openInPlaceAtBothWidths(block: ComposeUiTest.(SideBySideTestApp) -> Unit) =
        listOf(false, true).forEach { isWide ->
            runComposeUiTest { block(openManual(isWide = isWide)) }
        }

    @Test
    fun `after a reload the page right behind is still gone back to`() = runComposeUiTest {
        val history = FakeBrowserHistory("/list/page/x")
        sideBridge(history).apply {
            onShellReady(object : ShellNavigation<ShellTarget> {
                override fun navigateTo(route: ShellTarget) = Unit
            })
            onRouteChanged(ShellTarget("list", SidePage("y")), push = true)
        }
        val app = open(app = SideBySideTestApp(history).apply { hasRule = false })
        act { app.shell.openInPlace(SidePage("x")) }
        act { app.history.settle() }
        assertShown(app, "Page x", "list/page/x")
        assertEquals(0, history.index)
    }

    @Test
    fun `a push and an opening in place in one moment keep the entry of the page before`() = runComposeUiTest {
        val app = openManual()
        act {
            app.shell.push(SidePage("x"))
            app.shell.openInPlace(SidePage("y"))
            app.shell.push(SidePage("z"))
        }
        assertEquals(listOf("list", "list/page/y", "list/page/z"), app.urls)
    }

    @Test
    fun `without a browser a page opens in place, and one below is returned to`() = runComposeUiTest {
        val app = open(app = SideBySideTestApp(FakeBrowserHistory("/list"), bridge = null).apply { hasRule = false })
        act { app.shell.push(SidePage("x")) }
        act { app.shell.openInPlace(SidePage("y")) }
        onNodeWithText("Page y").assertIsDisplayed()
        act { app.shell.push(SidePage("z")) }
        act { app.shell.openInPlace(SidePage("y")) }
        onNodeWithText("Page y").assertIsDisplayed()
        act { app.shell.pop() }
        onNodeWithText("List chosen=null").assertIsDisplayed()
    }

    // endregion

    // region pages without an address, and older implementations --------------------------------------

    @Test
    fun `Back closes a page without an address and stays on the entry below`() = runComposeUiTest {
        val app = openManual()
        act { app.shell.push(SidePage("x")) }
        act { app.shell.push(SidePage(HIDDEN)) }
        act { app.shell.push(SidePage("$HIDDEN-2")) }
        back(app)
        onNodeWithText("Page $HIDDEN").assertIsDisplayed()
        back(app)
        assertShown(app, "Page x", "list/page/x")
        assertEquals(0, app.history.backCalls)
        back(app)
        assertShown(app, "List chosen=null", "list")
        assertEquals(listOf("list", "list/page/x"), app.urls)
    }

    /** Implements what the interface asks for and nothing added since. */
    private class OldBrowser : BrowserNavigation<ShellTarget> {
        val reports = mutableListOf<Pair<ShellTarget, Boolean>>()

        override fun onShellReady(shell: ShellNavigation<ShellTarget>) = shell.navigateTo(ShellTarget("list"))

        override fun onRouteChanged(route: ShellTarget, push: Boolean) {
            reports += route to push
        }

        override fun onBackRequested(): Boolean = false
    }

    @Test
    fun `a navigation that says neither depth nor what is behind works`() = runComposeUiTest {
        val browser = OldBrowser()
        val app = open(app = SideBySideTestApp(FakeBrowserHistory("/list"), browser))
        act { app.shell.push(SidePage("x")) }
        act { app.shell.openInPlace(SidePage("y")) }
        act { app.shell.back() }
        onNodeWithText("List chosen=null").assertIsDisplayed()
        assertEquals(
            listOf(
                ShellTarget("list") to true,
                ShellTarget("list", SidePage("x")) to true,
                ShellTarget("list", SidePage("y")) to false,
                ShellTarget("list") to false,
            ),
            browser.reports,
        )
    }

    // endregion
}
