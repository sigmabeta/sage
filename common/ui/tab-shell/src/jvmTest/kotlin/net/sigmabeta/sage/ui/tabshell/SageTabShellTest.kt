package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.annotation.ExperimentalVoyagerApi
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigatorSaver
import cafe.adriel.voyager.navigator.NavigatorSaver
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.WidthClass
import kotlinx.coroutines.flow.MutableSharedFlow
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import net.sigmabeta.sage.ui.navscaffold.NAV_RAIL_TAG
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.navscaffold.ShellNavPlacement
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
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

private object HideTopBarScreen : Screen {
    override val key: String = "hide-top-bar"

    @Composable
    override fun Content() {
        RequestShellChrome(ShellChrome(showTopBar = false))
        Text("Hide top bar", Modifier.testTag("screen-hide-top-bar"))
    }
}

private object HideNavBarScreen : Screen {
    override val key: String = "hide-nav-bar"

    @Composable
    override fun Content() {
        RequestShellChrome(ShellChrome(showNavBar = false))
        Text("Hide nav bar", Modifier.testTag("screen-hide-nav-bar"))
    }
}

private object HideOverlayScreen : Screen {
    override val key: String = "hide-overlay"

    @Composable
    override fun Content() {
        RequestShellChrome(ShellChrome(showBottomOverlay = false))
        Text("Hide overlay", Modifier.testTag("screen-hide-overlay"))
    }
}

private class TitleScreen(
    override val key: String,
    private val model: TitleBarModel,
) : Screen {
    @Composable
    override fun Content() {
        ReportShellTitle(model)
        Text("Title screen", Modifier.testTag("screen-$key"))
    }
}

/** Declares its chrome and title as properties instead of requesting them from its content. */
private class DeclaredChromeScreen(
    override val key: String,
    title: String,
    hideTopBar: Boolean = false,
) : Screen,
    ShellChromeScreen {
    override val shellChrome: ShellChrome? =
        if (hideTopBar) ShellChrome(showTopBar = false) else null
    override val shellTitle: TitleBarModel = TitleBarModel(title = title)

    @Composable
    override fun Content() {
        Text("Declared $key", Modifier.testTag("screen-$key"))
    }
}

/** Hides the nav bar through a request, under a key another tab can use too. */
private class SharedKeyHideNavScreen(
    private val onRequestKey: (ShellRequestKey) -> Unit,
) : Screen {
    override val key: String = "shared"

    @Composable
    override fun Content() {
        RequestShellChrome(ShellChrome(showNavBar = false))
        val requestKey = LocalShellRequestKey.current
        SideEffect { onRequestKey(requestKey) }
        Text("Shared", Modifier.testTag("screen-shared"))
    }
}

private class TestTab(
    key: String,
    label: String,
    root: Screen,
    placement: ShellNavPlacement = ShellNavPlacement.Both,
) : ShellTab(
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

/** Records the navigator saver provided where its content composes. */
@OptIn(ExperimentalVoyagerApi::class)
private class SaverProbeScreen(
    private val onSaver: (NavigatorSaver<*>) -> Unit,
) : Screen {
    override val key: String = "saver-probe"

    @Composable
    override fun Content() {
        val saver = LocalNavigatorSaver.current
        SideEffect { onSaver(saver) }
        Text("Saver probe", Modifier.testTag("screen-saver-probe"))
    }
}

/** A parameterised screen; its key includes its argument per the standards. */
private data class ParamScreen(val id: Int) : Screen {
    override val key: String get() = "param/$id"

    @Composable
    override fun Content() {
        Text("Param $id", Modifier.testTag("screen-param-$id"))
    }
}

private class ShellHarness {
    var navigator: ShellNavigator? = null
    var activeTabNavigator: ShellActiveTabNavigator? = null
    var lastRequestKey: ShellRequestKey? = null
    val routes = mutableListOf<ShellTarget>()
    val tick = mutableStateOf(0)
    var menuClicks = 0
    var outerBacks = 0
    val platformBack = RecordingPlatformBack()
}

private fun defaultTopBarOptions(harness: ShellHarness): ShellTopBarOptions = ShellTopBarOptions(
    menuDescription = "Menu",
    backDescription = "Back",
    onMenu = { harness.menuClicks++ },
)

@OptIn(ExperimentalTestApi::class, ExperimentalVoyagerApi::class)
class SageTabShellTest {
    private fun ComposeUiTest.setupHarness(
        widthClass: WidthClass = WidthClass.COMPACT,
        bottomOverlay: (@Composable () -> Unit)? = null,
        withMenu: Boolean = true,
        topBar: (ShellHarness) -> ShellTopBarOptions = { harness -> defaultTopBarOptions(harness) },
        platformBack: ShellPlatformBack? = null,
        freshTabsEachRecomposition: Boolean = false,
    ): ShellHarness {
        val harness = ShellHarness()
        setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalShellPlatformBack provides (platformBack ?: harness.platformBack),
                ) {
                    SageTabShell(
                        tabs = if (freshTabsEachRecomposition) testTabs.toList() else testTabs,
                        widthClass = widthClass,
                        topBar = run {
                            // Reading tick makes ordinary recompositions reachable from the tests.
                            check(harness.tick.value >= 0)
                            val base = topBar(harness)
                            ShellTopBarOptions(
                                menuDescription = base.menuDescription,
                                backDescription = base.backDescription,
                                onMenu = if (withMenu) base.onMenu else null,
                                centered = base.centered,
                                colors = base.colors,
                                actions = {
                                    val navigation = LocalShellNavigator.current
                                    val active = LocalShellActiveTabNavigator.current
                                    SideEffect {
                                        harness.navigator = navigation
                                        harness.activeTabNavigator = active
                                    }
                                    base.actions(this)
                                },
                                titleContent = base.titleContent,
                            )
                        },
                        bottomOverlay = bottomOverlay,
                        onRouteChanged = { harness.routes += it },
                        onOuterBack = { harness.outerBacks++ },
                    )
                }
            }
        }
        settle()
        return harness
    }

    private fun ComposeUiTest.platformBack(harness: ShellHarness) {
        val onBack = requireNotNull(harness.platformBack.lastOnBack) { "No platform Back handler yet" }
        runOnIdle { onBack() }
        settle()
    }

    private fun ComposeUiTest.assertTopBarTitle(title: String) {
        onNode(hasText(title) and hasAnyAncestor(hasTestTag(SHELL_TOP_BAR_TAG)))
            .assertIsDisplayed()
    }

    @Test
    fun `selecting a tab shows its root`() = runComposeUiTest {
        val harness = setupHarness()
        assertNotNull(harness.navigator)
        onNodeWithText("Home root").assertIsDisplayed()
        navItem("Browse").performClick()
        settle()
        onNodeWithText("Browse root").assertIsDisplayed()
        onNodeWithText("Home root").assertDoesNotExist()
    }

    @Test
    fun `a fresh equal tabs list does not rebuild the navigator`() = runComposeUiTest {
        val harness = setupHarness(freshTabsEachRecomposition = true)
        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        val before = harness.navigator
        runOnIdle { harness.tick.value++ }
        settle()
        assertSame(before, harness.navigator)
        onNodeWithText("Home detail").assertIsDisplayed()
    }

    @Test
    fun `a tab's key is its nav item's key and selecting by it works`() = runComposeUiTest {
        val harness = setupHarness()
        val browse = testTabs[1]
        assertEquals(browse.navItem.key, browse.key)

        runOnIdle { harness.navigator!!.selectTab(browse.navItem.key) }
        settle()
        onNodeWithText("Browse root").assertIsDisplayed()
        navItem("Browse").assertIsSelected()
        runOnIdle { assertEquals(ShellTarget(browse.navItem.key), harness.navigator!!.route) }
    }

    @Test
    fun `a tab left by a switch reopens at its root`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        onNodeWithText("Home detail").assertIsDisplayed()

        navItem("Browse").performClick()
        settle()
        onNodeWithText("Browse root").assertIsDisplayed()

        navItem("Home").performClick()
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

        navItem("Home").performClick()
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
        navItem("Browse").assertIsSelected()
        navItem("Home").assertIsNotSelected()
    }

    @Test
    fun `a tabless screen on top clears the selected nav item and gets Back`() = runComposeUiTest {
        val harness = setupHarness()
        navItem("Home").assertIsSelected()

        runOnIdle { harness.navigator!!.push(TablessDetail) }
        settle()
        onNodeWithText("Tabless detail").assertIsDisplayed()
        navItem("Home").assertIsNotSelected()
        navItem("Browse").assertIsNotSelected()
        onNodeWithContentDescription("Back").assertIsDisplayed()
        onNodeWithContentDescription("Menu").assertDoesNotExist()

        runOnIdle { assertTrue(harness.navigator!!.pop()) }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        navItem("Home").assertIsSelected()
    }

    @Test
    fun `onRouteChanged fires once per route change and not on recomposition`() = runComposeUiTest {
        val harness = setupHarness()
        assertEquals(listOf(ShellTarget("home")), harness.routes)

        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        assertEquals(
            listOf(ShellTarget("home"), ShellTarget("home", HomeDetail)),
            harness.routes,
        )

        runOnIdle { assertTrue(harness.navigator!!.pop()) }
        settle()
        assertEquals(
            listOf(
                ShellTarget("home"),
                ShellTarget("home", HomeDetail),
                ShellTarget("home"),
            ),
            harness.routes,
        )

        navItem("Browse").performClick()
        settle()
        assertEquals(
            listOf(
                ShellTarget("home"),
                ShellTarget("home", HomeDetail),
                ShellTarget("home"),
                ShellTarget("browse"),
            ),
            harness.routes,
        )

        runOnIdle { harness.tick.value++ }
        settle()
        assertEquals(4, harness.routes.size)
        runOnIdle { assertEquals(ShellTarget("browse"), harness.navigator!!.route) }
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
        navItem("Profile").performClick()
        settle()
        onNodeWithText("Profile root").assertIsDisplayed()
        navItem("Profile").assertIsSelected()
    }

    @Test
    fun `a screen request hides the top bar and pushing and popping follows the top screen`() =
        runComposeUiTest {
            val harness = setupHarness()
            onNodeWithTag(SHELL_TOP_BAR_TAG).assertIsDisplayed()

            runOnIdle { harness.navigator!!.push(HideTopBarScreen) }
            settle()
            onNodeWithTag(SHELL_TOP_BAR_TAG).assertDoesNotExist()

            runOnIdle { harness.navigator!!.push(HomeDetail) }
            settle()
            onNodeWithTag(SHELL_TOP_BAR_TAG).assertIsDisplayed()

            runOnIdle { assertTrue(harness.navigator!!.pop()) }
            settle()
            onNodeWithTag(SHELL_TOP_BAR_TAG).assertDoesNotExist()
        }

    @Test
    fun `the title follows the top screen report and falls back to the tab label`() =
        runComposeUiTest {
            val harness = setupHarness()
            assertTopBarTitle("Home")

            runOnIdle {
                harness.navigator!!.push(
                    TitleScreen("title-detail", TitleBarModel(title = "Detail title")),
                )
            }
            settle()
            assertTopBarTitle("Detail title")

            runOnIdle { assertTrue(harness.navigator!!.pop()) }
            settle()
            assertTopBarTitle("Home")

            navItem("Browse").performClick()
            settle()
            assertTopBarTitle("Browse")
        }

    @Test
    fun `the leading shows Menu at a root and Back after a push`() = runComposeUiTest {
        val harness = setupHarness()
        onNodeWithContentDescription("Menu").assertIsDisplayed()
        onNodeWithContentDescription("Back").assertDoesNotExist()
        onNodeWithContentDescription("Menu").performClick()
        runOnIdle { assertEquals(1, harness.menuClicks) }

        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        onNodeWithContentDescription("Back").assertIsDisplayed()
        onNodeWithContentDescription("Menu").assertDoesNotExist()
    }

    @Test
    fun `a root without onMenu shows no leading affordance`() = runComposeUiTest {
        setupHarness(withMenu = false)
        onNodeWithTag(SHELL_TOP_BAR_TAG).assertIsDisplayed()
        onNodeWithContentDescription("Back").assertDoesNotExist()
        onNodeWithContentDescription("Menu").assertDoesNotExist()
    }

    @Test
    fun `a pushed screen reporting shouldShowBack false shows Menu`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle {
            harness.navigator!!.push(
                TitleScreen("no-back", TitleBarModel(title = "No back", shouldShowBack = false)),
            )
        }
        settle()
        assertTopBarTitle("No back")
        onNodeWithContentDescription("Menu").assertIsDisplayed()
        onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    @Test
    fun `centered actions and titleContent style the top bar`() = runComposeUiTest {
        val harness = setupHarness(
            topBar = { harness ->
                ShellTopBarOptions(
                    menuDescription = "Menu",
                    backDescription = "Back",
                    onMenu = { harness.menuClicks++ },
                    centered = true,
                    actions = { Text("Action", Modifier.testTag("top-action")) },
                    titleContent = { model ->
                        Text(
                            "Custom ${model?.title ?: "none"}",
                            Modifier.testTag("custom-title"),
                        )
                    },
                )
            },
        )
        runOnIdle {
            harness.navigator!!.push(
                TitleScreen("styled", TitleBarModel(title = "Styled", subtitle = "Sub")),
            )
        }
        settle()
        onNodeWithTag("top-action").assertIsDisplayed()
        onNodeWithText("Custom Styled").assertIsDisplayed()
        val bar = onNodeWithTag(SHELL_TOP_BAR_TAG).fetchSemanticsNode().boundsInRoot
        val title = onNodeWithTag("custom-title").fetchSemanticsNode().boundsInRoot
        assertTrue(
            abs(title.center.x - bar.center.x) <= 2f,
            "centered title at ${title.center.x} should sit at bar centre ${bar.center.x}",
        )
    }

    @Test
    fun `a screen request hides the bottom bar and the bottom overlay`() = runComposeUiTest {
        val harness = setupHarness(
            bottomOverlay = { Box(Modifier.size(40.dp).testTag("bottom-overlay")) },
        )
        onNodeWithTag(NAV_BAR_TAG).assertIsDisplayed()
        onNodeWithTag("bottom-overlay").assertIsDisplayed()

        runOnIdle { harness.navigator!!.push(HideNavBarScreen) }
        settle()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        onNodeWithTag("bottom-overlay").assertIsDisplayed()

        runOnIdle { assertTrue(harness.navigator!!.pop()) }
        settle()
        runOnIdle { harness.navigator!!.push(HideOverlayScreen) }
        settle()
        onNodeWithTag("bottom-overlay").assertDoesNotExist()
    }

    @Test
    fun `a screen request hides the rail on a medium window`() = runComposeUiTest {
        val harness = setupHarness(widthClass = WidthClass.MEDIUM)
        onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()

        runOnIdle { harness.navigator!!.push(HideNavBarScreen) }
        settle()
        onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
    }

    @Test
    fun `top-bar Back pops the active tab and platform Back is enabled only at a non-home tab root`() =
        runComposeUiTest {
            val harness = setupHarness()
            // The home root leaves Back to the system (predictive back-to-home on Android).
            runOnIdle { assertEquals(false, harness.platformBack.lastEnabled) }

            runOnIdle { harness.navigator!!.push(HomeDetail) }
            settle()
            runOnIdle { assertEquals(false, harness.platformBack.lastEnabled) }

            onNodeWithContentDescription("Back").performClick()
            settle()
            onNodeWithText("Home root").assertIsDisplayed()
            onNodeWithText("Home detail").assertDoesNotExist()
            runOnIdle { assertEquals(false, harness.platformBack.lastEnabled) }

            navItem("Browse").performClick()
            settle()
            runOnIdle { assertEquals(true, harness.platformBack.lastEnabled) }
        }

    @Test
    fun `re-entering a tab during its exit animation keeps its navigator registered`() =
        runComposeUiTest {
            val harness = setupHarness()
            mainClock.autoAdvance = false
            runOnIdle { harness.navigator!!.selectTab("browse") }
            mainClock.advanceTimeBy(50)
            // Back at the browse root selects home while home's exit is still animating.
            runOnIdle { harness.navigator!!.back() }
            mainClock.autoAdvance = true
            settle()
            onNodeWithText("Home root").assertIsDisplayed()
            // Home was revived, not recomposed, so its reset-on-entry mark must not linger for a
            // later restore to apply.
            runOnIdle { assertFalse(harness.activeTabNavigator!!.rootResetPending("home")) }

            runOnIdle { harness.navigator!!.push(HomeDetail) }
            settle()
            onNodeWithText("Home detail").assertIsDisplayed()
            runOnIdle { assertTrue(harness.navigator!!.canPop) }
        }

    @Test
    fun `a push right after selecting a tab for the first time lands on that tab`() =
        runComposeUiTest {
            val harness = setupHarness()
            runOnIdle {
                harness.navigator!!.selectTab("browse")
                harness.navigator!!.push(BrowseDetail)
            }
            settle()
            onNodeWithText("Browse detail").assertIsDisplayed()
            runOnIdle { assertTrue(harness.navigator!!.canPop) }
        }

    @Test
    fun `a ShellChromeScreen's chrome applies from its first frame`() = runComposeUiTest {
        var barEntries = 0
        val harness = setupHarness(
            topBar = { harness ->
                ShellTopBarOptions(
                    menuDescription = "Menu",
                    backDescription = "Back",
                    onMenu = { harness.menuClicks++ },
                    titleContent = { model ->
                        DisposableEffect(Unit) {
                            barEntries++
                            onDispose {}
                        }
                        Text(model?.title ?: "none")
                    },
                )
            },
        )
        runOnIdle { harness.navigator!!.push(DeclaredChromeScreen("hidden-a", "A", hideTopBar = true)) }
        settle()
        onNodeWithTag(SHELL_TOP_BAR_TAG).assertDoesNotExist()
        val entriesBefore = barEntries

        // Hidden to hidden: a frame of default chrome would bring the bar back in between.
        runOnIdle { harness.navigator!!.push(DeclaredChromeScreen("hidden-b", "B", hideTopBar = true)) }
        settle()
        onNodeWithTag(SHELL_TOP_BAR_TAG).assertDoesNotExist()
        assertEquals(entriesBefore, barEntries)
    }

    @Test
    fun `a ShellChromeScreen's title applies from its first frame`() = runComposeUiTest {
        val titles = mutableListOf<String?>()
        val harness = setupHarness(
            topBar = { harness ->
                ShellTopBarOptions(
                    menuDescription = "Menu",
                    backDescription = "Back",
                    onMenu = { harness.menuClicks++ },
                    titleContent = { model ->
                        val title = model?.title
                        SideEffect { if (titles.lastOrNull() != title) titles += title }
                        Text(title ?: "none")
                    },
                )
            },
        )
        runOnIdle { harness.navigator!!.push(DeclaredChromeScreen("titled-a", "A")) }
        settle()
        onNodeWithText("A").assertIsDisplayed()

        runOnIdle { harness.navigator!!.push(DeclaredChromeScreen("titled-b", "B")) }
        settle()
        onNodeWithText("B").assertIsDisplayed()
        // The whole sequence from the first title on: A then B, with no fallback frame between.
        assertEquals(listOf<String?>("A", "B"), titles)
    }

    @Test
    fun `navigateTo an equal screen instance on the stack returns to it`() =
        runComposeUiTest {
            val harness = setupHarness()
            val first = ParamScreen(1)
            runOnIdle { harness.navigator!!.push(first) }
            settle()
            runOnIdle { harness.navigator!!.push(HomeDetail) }
            settle()
            runOnIdle { harness.navigator!!.push(ParamScreen(2)) }
            settle()
            onNodeWithText("Param 2").assertIsDisplayed()

            runOnIdle { harness.navigator!!.navigateTo(ShellTarget("home", ParamScreen(1))) }
            settle()
            onNodeWithText("Param 1").assertIsDisplayed()
            onNodeWithText("Param 2").assertDoesNotExist()
            runOnIdle {
                assertEquals(ShellTarget("home", ParamScreen(1)), harness.navigator!!.route)
                assertSame(first, harness.navigator!!.route.screen)
            }

            // The stack is [root, Param(1)].
            runOnIdle { assertTrue(harness.navigator!!.pop()) }
            settle()
            onNodeWithText("Home root").assertIsDisplayed()
        }

    @Test
    fun `chrome requests are filed under the tab and screen key`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { harness.navigator!!.push(SharedKeyHideNavScreen { harness.lastRequestKey = it }) }
        settle()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        runOnIdle { assertEquals(ShellRequestKey("home", "shared"), harness.lastRequestKey) }

        // The same screen key in another tab files its own request, so neither tab's screen can
        // clear the other's. (The nav bar is hidden, so switch through the navigator.)
        runOnIdle { harness.navigator!!.selectTab("browse") }
        settle()
        runOnIdle { harness.navigator!!.push(SharedKeyHideNavScreen { harness.lastRequestKey = it }) }
        settle()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        runOnIdle { assertEquals(ShellRequestKey("browse", "shared"), harness.lastRequestKey) }
    }

    @Test
    fun `Back at a non-home root selects home at its root`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        navItem("Browse").performClick()
        settle()
        onNodeWithText("Browse root").assertIsDisplayed()
        runOnIdle { assertTrue(harness.platformBack.lastEnabled == true) }

        platformBack(harness)
        onNodeWithText("Home root").assertIsDisplayed()
        onNodeWithText("Home detail").assertDoesNotExist()
        navItem("Home").assertIsSelected()
        runOnIdle { assertEquals(0, harness.outerBacks) }
    }

    @Test
    fun `Back at the home root calls onOuterBack exactly once`() = runComposeUiTest {
        val harness = setupHarness()
        // The platform handler is disabled here; desktop and explicit back() still reach it.
        runOnIdle { assertEquals(false, harness.platformBack.lastEnabled) }

        platformBack(harness)
        runOnIdle { assertEquals(1, harness.outerBacks) }
        settle()
        runOnIdle { assertEquals(1, harness.outerBacks) }
        onNodeWithText("Home root").assertIsDisplayed()
    }

    @Test
    fun `ShellNavigator back follows the same policy`() = runComposeUiTest {
        val harness = setupHarness()
        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        runOnIdle { harness.navigator!!.back() }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        runOnIdle { assertEquals(0, harness.outerBacks) }

        navItem("Browse").performClick()
        settle()
        runOnIdle { harness.navigator!!.back() }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        navItem("Home").assertIsSelected()

        runOnIdle { harness.navigator!!.back() }
        settle()
        runOnIdle { assertEquals(1, harness.outerBacks) }
    }

    @Test
    fun `desktop backKeys emission runs the back policy`() = runComposeUiTest {
        val backKeys = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val harness = setupHarness(platformBack = DesktopShellPlatformBack(backKeys))

        runOnIdle { assertTrue(backKeys.tryEmit(Unit)) }
        settle()
        runOnIdle { assertEquals(1, harness.outerBacks) }

        runOnIdle { harness.navigator!!.push(HomeDetail) }
        settle()
        runOnIdle { assertTrue(backKeys.tryEmit(Unit)) }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        onNodeWithText("Home detail").assertDoesNotExist()

        navItem("Browse").performClick()
        settle()
        runOnIdle { assertTrue(backKeys.tryEmit(Unit)) }
        settle()
        onNodeWithText("Home root").assertIsDisplayed()
        navItem("Home").assertIsSelected()
        runOnIdle { assertEquals(1, harness.outerBacks) }
    }

    @Test
    fun `screens, the top bar and the bottom overlay see Voyager's default navigator saver`() =
        runComposeUiTest {
            var screenSaver: NavigatorSaver<*>? = null
            var topBarSaver: NavigatorSaver<*>? = null
            var overlaySaver: NavigatorSaver<*>? = null
            val harness = setupHarness(
                topBar = { harness ->
                    ShellTopBarOptions(
                        menuDescription = "Menu",
                        backDescription = "Back",
                        onMenu = { harness.menuClicks++ },
                        actions = {
                            val saver = LocalNavigatorSaver.current
                            SideEffect { topBarSaver = saver }
                        },
                    )
                },
                bottomOverlay = {
                    val saver = LocalNavigatorSaver.current
                    SideEffect { overlaySaver = saver }
                    Box(Modifier.size(16.dp))
                },
            )
            val probe = SaverProbeScreen { screenSaver = it }
            runOnIdle { harness.navigator!!.push(probe) }
            settle()

            assertSame(DefaultNavigatorSaver, screenSaver)
            assertSame(DefaultNavigatorSaver, topBarSaver)
            assertSame(DefaultNavigatorSaver, overlaySaver)
        }
}
