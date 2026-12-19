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
}
