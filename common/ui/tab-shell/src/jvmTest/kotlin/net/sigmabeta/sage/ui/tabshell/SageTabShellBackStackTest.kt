package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

private object StackHomeRoot : Screen {
    override val key: String = "stack-home-root"

    @Composable
    override fun Content() {
        Text("Stack home root", Modifier.testTag("screen-stack-home-root"))
    }
}

private object StackHomeParent : Screen {
    override val key: String = "stack-home-parent"

    @Composable
    override fun Content() {
        Text("Stack home parent", Modifier.testTag("screen-stack-home-parent"))
    }
}

private object StackBrowseRoot : Screen {
    override val key: String = "stack-browse-root"

    @Composable
    override fun Content() {
        Text("Stack browse root", Modifier.testTag("screen-stack-browse-root"))
    }
}

private object StackBrowseParent : Screen {
    override val key: String = "stack-browse-parent"

    @Composable
    override fun Content() {
        Text("Stack browse parent", Modifier.testTag("screen-stack-browse-parent"))
    }
}

private data class StackParam(val id: Int) : Screen {
    override val key: String get() = "stack-param/$id"

    @Composable
    override fun Content() {
        Text("Stack param $id", Modifier.testTag("screen-stack-param-$id"))
    }
}

private class StackTab(key: String, label: String, root: Screen) :
    ShellTab(
        navItem = ShellNavItem(
            key = key,
            label = label,
            icon = { Box(Modifier.size(24.dp)) },
        ),
        root = root,
    )

private val stackTabs = listOf(
    StackTab("home", "Home", StackHomeRoot),
    StackTab("browse", "Browse", StackBrowseRoot),
)

private class StackHarness {
    var navigator: ShellNavigator? = null
    val routes = mutableListOf<ShellTarget>()
    val tick = mutableStateOf(0)
}

@OptIn(ExperimentalTestApi::class)
class SageTabShellBackStackTest {
    private fun ComposeUiTest.setupStackShell(): StackHarness {
        val harness = StackHarness()
        setContent {
            MaterialTheme {
                SageTabShell(
                    tabs = stackTabs,
                    widthClass = WidthClass.COMPACT,
                    topBar = run {
                        // Reading tick keeps ordinary recompositions reachable from the tests.
                        check(harness.tick.value >= 0)
                        ShellTopBarOptions(
                            menuDescription = "Menu",
                            backDescription = "Back",
                            onMenu = {},
                            actions = {
                                val navigation = LocalShellNavigator.current
                                SideEffect { harness.navigator = navigation }
                            },
                        )
                    },
                    onRouteChanged = { harness.routes += it },
                )
            }
        }
        settle()
        return harness
    }

    @Test
    fun `navigateTo with a back stack builds root parent child on the same tab`() =
        runComposeUiTest {
            val harness = setupStackShell()
            runOnIdle {
                harness.navigator!!.navigateTo(
                    ShellTarget(
                        tabKey = "home",
                        screen = StackParam(2),
                        backStack = listOf(StackHomeParent, StackParam(1)),
                    ),
                )
            }
            settle()
            onNodeWithText("Stack param 2").assertIsDisplayed()
            runOnIdle {
                assertEquals(ShellTarget("home", StackParam(2)), harness.navigator!!.route)
                assertTrue(harness.navigator!!.canPop)
            }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack param 1").assertIsDisplayed()
            runOnIdle { assertTrue(harness.navigator!!.canPop) }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack home parent").assertIsDisplayed()
            runOnIdle { assertTrue(harness.navigator!!.canPop) }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack home root").assertIsDisplayed()
            onNodeWithText("Stack home parent").assertDoesNotExist()
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
            assertTrue(harness.routes.all { it.backStack.isEmpty() })
        }

    @Test
    fun `navigateTo with a back stack on a non-active tab builds the same chain`() =
        runComposeUiTest {
            val harness = setupStackShell()
            runOnIdle {
                harness.navigator!!.navigateTo(
                    ShellTarget(
                        tabKey = "browse",
                        screen = StackParam(2),
                        backStack = listOf(StackBrowseParent, StackParam(1)),
                    ),
                )
            }
            settle()
            onNodeWithText("Stack param 2").assertIsDisplayed()
            navItem("Browse").assertIsSelected()
            runOnIdle {
                assertEquals(ShellTarget("browse", StackParam(2)), harness.navigator!!.route)
                assertTrue(harness.navigator!!.canPop)
            }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack param 1").assertIsDisplayed()
            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack browse parent").assertIsDisplayed()
            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack browse root").assertIsDisplayed()
            onNodeWithText("Stack browse parent").assertDoesNotExist()
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
            assertTrue(harness.routes.all { it.backStack.isEmpty() })
        }

    @Test
    fun `navigateTo with a back stack waits for its tab's navigator to register`() =
        runComposeUiTest {
            val harness = setupStackShell()
            runOnIdle {
                harness.navigator!!.selectTab("browse")
                harness.navigator!!.navigateTo(
                    ShellTarget(
                        tabKey = "browse",
                        screen = StackParam(2),
                        backStack = listOf(StackBrowseParent, StackParam(1)),
                    ),
                )
            }
            settle()
            onNodeWithText("Stack param 2").assertIsDisplayed()
            runOnIdle { assertTrue(harness.navigator!!.canPop) }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack param 1").assertIsDisplayed()
            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack browse parent").assertIsDisplayed()
            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack browse root").assertIsDisplayed()
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
        }

    @Test
    fun `navigateTo with a back stack skips adjacent duplicate screen keys`() =
        runComposeUiTest {
            val harness = setupStackShell()
            runOnIdle {
                harness.navigator!!.navigateTo(
                    ShellTarget(
                        tabKey = "home",
                        screen = StackParam(2),
                        backStack = listOf(
                            StackHomeParent,
                            StackHomeParent,
                            StackParam(2),
                        ),
                    ),
                )
            }
            settle()
            onNodeWithText("Stack param 2").assertIsDisplayed()

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack home parent").assertIsDisplayed()
            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("Stack home root").assertIsDisplayed()
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
        }

    /** Opens each of [ids] in turn, as links between pages would. */
    private fun ComposeUiTest.open(harness: StackHarness, vararg ids: Int) = ids.forEach { id ->
        runOnIdle { harness.navigator!!.pushOrReturnTo(StackParam(id)) }
        settle()
        onNodeWithText("Stack param $id").assertIsDisplayed()
    }

    /** Backs out of the active tab, expecting [ids] and then [rootText], with nothing else on the stack. */
    private fun ComposeUiTest.assertBackShows(harness: StackHarness, vararg ids: Int, rootText: String) {
        (ids.map { "Stack param $it" } + rootText).forEach { text ->
            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText(text).assertIsDisplayed()
        }
        runOnIdle { assertFalse(harness.navigator!!.canPop) }
    }

    @Test
    fun `pushOrReturnTo a page below returns to it and Back leaves it for what was below`() = runComposeUiTest {
        val harness = setupStackShell()
        open(harness, 7, 1)
        val page = runOnIdle { harness.navigator!!.route.screen }

        open(harness, 2, 1)

        runOnIdle { assertSame(page, harness.navigator!!.route.screen) }
        assertBackShows(harness, 7, rootText = "Stack home root")
    }

    @Test
    fun `pushOrReturnTo drops only what was above the page`() = runComposeUiTest {
        val harness = setupStackShell()
        open(harness, 5, 3, 4, 3)
        assertBackShows(harness, 5, rootText = "Stack home root")
    }

    @Test
    fun `pushOrReturnTo a page that is not open keeps the stack below it`() = runComposeUiTest {
        val harness = setupStackShell()
        open(harness, 1, 2, 3)
        assertBackShows(harness, 2, 1, rootText = "Stack home root")
    }

    @Test
    fun `pushOrReturnTo the page on top does nothing`() = runComposeUiTest {
        val harness = setupStackShell()
        open(harness, 1, 2)
        val page = runOnIdle { harness.navigator!!.route.screen }
        val routes = harness.routes.toList()

        open(harness, 2)

        runOnIdle { assertSame(page, harness.navigator!!.route.screen) }
        assertEquals(routes, harness.routes)
        assertBackShows(harness, 1, rootText = "Stack home root")
    }

    @Test
    fun `pushOrReturnTo the topmost of two copies`() = runComposeUiTest {
        val harness = setupStackShell()
        listOf(1, 2, 1, 3).forEach { id ->
            runOnIdle { harness.navigator!!.push(StackParam(id)) }
            settle()
        }
        open(harness, 1)
        assertBackShows(harness, 2, 1, rootText = "Stack home root")
    }

    @Test
    fun `pushOrReturnTo the tab's root returns to it`() = runComposeUiTest {
        val harness = setupStackShell()
        open(harness, 1, 2)

        runOnIdle { harness.navigator!!.pushOrReturnTo(StackHomeRoot) }
        settle()

        onNodeWithText("Stack home root").assertIsDisplayed()
        runOnIdle {
            assertFalse(harness.navigator!!.canPop)
            assertEquals(ShellTarget("home"), harness.navigator!!.route)
        }
    }

    @Test
    fun `pushOrReturnTo waits for its tab's navigator and then looks at the stack`() = runComposeUiTest {
        val harness = setupStackShell()
        runOnIdle {
            with(harness.navigator!!) {
                selectTab("browse")
                pushOrReturnTo(StackBrowseRoot)
                push(StackParam(5))
                pushOrReturnTo(StackParam(3))
                push(StackParam(4))
                pushOrReturnTo(StackParam(3))
            }
        }
        settle()

        onNodeWithText("Stack param 3").assertIsDisplayed()
        navItem("Browse").assertIsSelected()
        assertBackShows(harness, 5, rootText = "Stack browse root")
    }

    @Test
    fun `another implementation of the navigator pushes`() {
        val pushed = mutableListOf<Screen>()
        val navigator = object : ShellNavigator {
            override fun push(screen: Screen) {
                pushed += screen
            }

            override fun pop() = false

            override fun back() = Unit

            override fun selectTab(key: String) = Unit

            override fun navigateTo(target: ShellTarget) = Unit

            override val route = ShellTarget("home")
            override val canPop = false
        }

        navigator.pushOrReturnTo(StackParam(1))

        assertEquals(listOf<Screen>(StackParam(1)), pushed)
    }
}
