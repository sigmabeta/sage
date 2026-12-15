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
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.navscaffold.ShellNavPlacement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private object HomeRoot : Screen {
    override val key: String = "home-root"

    @Composable
    override fun Content() {
        Text("Home root", Modifier.testTag("screen-home-root"))
    }
}

private object HomeDetail : Screen {
    override val key: String = "home-detail"

    @Composable
    override fun Content() {
        Text("Home detail", Modifier.testTag("screen-home-detail"))
    }
}

private object BrowseRoot : Screen {
    override val key: String = "browse-root"

    @Composable
    override fun Content() {
        Text("Browse root", Modifier.testTag("screen-browse-root"))
    }
}

private object BrowseDetail : Screen {
    override val key: String = "browse-detail"

    @Composable
    override fun Content() {
        Text("Browse detail", Modifier.testTag("screen-browse-detail"))
    }
}

private object ProfileRoot : Screen {
    override val key: String = "profile-root"

    @Composable
    override fun Content() {
        Text("Profile root", Modifier.testTag("screen-profile-root"))
    }
}

private object TablessDetail : Screen, TablessScreen {
    override val key: String = "tabless-detail"

    @Composable
    override fun Content() {
        Text("Tabless detail", Modifier.testTag("screen-tabless-detail"))
    }
}

private class TestTab(
    key: String,
    label: String,
    root: Screen,
    placement: ShellNavPlacement = ShellNavPlacement.Both,
) : ShellTab(
    key = key,
    navItem = ShellNavItem(
        key = key,
        label = label,
        icon = { Box(Modifier.size(24.dp)) },
        placement = placement,
    ),
    root = root,
)

private val testTabs = listOf(
    TestTab("home", "Home", HomeRoot),
    TestTab("browse", "Browse", BrowseRoot),
    TestTab("profile", "Profile", ProfileRoot, ShellNavPlacement.RailOnly),
)

private class ShellHarness {
    var navigator: ShellNavigator? = null
    var scroll: TopBarScroll? = null
    val routes = mutableListOf<ShellRoute>()
    val tick = mutableStateOf(0)
}

@OptIn(ExperimentalTestApi::class)
class SageTabShellTest {
    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
    }

    private fun ComposeUiTest.setupHarness(
        widthClass: WidthClass = WidthClass.COMPACT,
    ): ShellHarness {
        val harness = ShellHarness()
        setContent {
            MaterialTheme {
                SageTabShell(
                    tabs = testTabs,
                    widthClass = widthClass,
                    topBar = {
                        val navigator = LocalShellNavigator.current
                        val scroll = LocalShellTopBarScroll.current
                        SideEffect {
                            harness.navigator = navigator
                            harness.scroll = scroll
                        }
                        Text("Top bar ${harness.tick.value}", Modifier.testTag("top-bar"))
                    },
                    onRouteChanged = { harness.routes += it },
                    onOuterBack = {},
                )
            }
        }
        settle()
        return harness
    }

    @Test
    fun `selecting a tab shows its root`() = runComposeUiTest {
        val harness = setupHarness()
        assertNotNull(harness.scroll)
        onNodeWithText("Home root").assertIsDisplayed()
        onNodeWithText("Browse").performClick()
        settle()
        onNodeWithText("Browse root").assertIsDisplayed()
        onNodeWithText("Home root").assertDoesNotExist()
    }

    @Test
    fun `a tab left by a switch reopens at its root`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        onNodeWithText("Home detail").assertIsDisplayed()

        onNodeWithText("Browse").performClick()
        settle()
        onNodeWithText("Browse root").assertIsDisplayed()

        onNodeWithText("Home").performClick()
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        onNodeWithText("Home detail").assertDoesNotExist()
    }

    @Test
    fun `re-tapping the selected tab pops it to its root`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        onNodeWithText("Home detail").assertIsDisplayed()

        onNodeWithText("Home").performClick()
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        onNodeWithText("Home detail").assertDoesNotExist()
    }

    @Test
    fun `navigateTo lands on the target tab showing the deep screen`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { harness.navigator!!.navigateTo(ShellTarget("browse", BrowseDetail)) }
        settle()
        onNodeWithText("Browse detail").assertIsDisplayed()
        onNodeWithText("Browse").assertIsSelected()
        onNodeWithText("Home").assertIsNotSelected()
    }

    @Test
    fun `a tabless screen on top clears the selected nav item`() = runComposeUiTest {
        val harness = setupHarness()
        onNodeWithText("Home").assertIsSelected()

        runOnIdle { harness.navigator!!.push(TablessDetail) }
        settle()
        onNodeWithText("Tabless detail").assertIsDisplayed()
        onNodeWithText("Home").assertIsNotSelected()
        onNodeWithText("Browse").assertIsNotSelected()

        runOnIdle { assertTrue(harness.navigator!!.pop()) }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        onNodeWithText("Home").assertIsSelected()
    }

    @Test
    fun `onRouteChanged fires once per route change and not on recomposition`() = runComposeUiTest {
        val harness = setupHarness()
        assertEquals(listOf(ShellRoute("home", null)), harness.routes)

        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        assertEquals(
            listOf(ShellRoute("home", null), ShellRoute("home", HomeDetail)),
            harness.routes,
        )

        runOnIdle { assertTrue(harness.navigator!!.pop()) }
        settle()
        assertEquals(
            listOf(
                ShellRoute("home", null),
                ShellRoute("home", HomeDetail),
                ShellRoute("home", null),
            ),
            harness.routes,
        )

        onNodeWithText("Browse").performClick()
        settle()
        assertEquals(
            listOf(
                ShellRoute("home", null),
                ShellRoute("home", HomeDetail),
                ShellRoute("home", null),
                ShellRoute("browse", null),
            ),
            harness.routes,
        )

        runOnIdle { harness.tick.value++ }
        settle()
        assertEquals(4, harness.routes.size)
        runOnIdle { assertEquals(ShellRoute("browse", null), harness.navigator!!.route) }
    }

    @Test
    fun `pop returns false at a tab root`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { assertFalse(harness.navigator!!.pop()) }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        runOnIdle { assertFalse(harness.navigator!!.canPop) }
    }

    @Test
    fun `a rail-only tab is reachable on a medium window`() = runComposeUiTest {
        setupHarness(widthClass = WidthClass.MEDIUM)
        onNodeWithText("Profile").performClick()
        settle()
        onNodeWithText("Profile root").assertIsDisplayed()
        onNodeWithText("Profile").assertIsSelected()
    }
}
