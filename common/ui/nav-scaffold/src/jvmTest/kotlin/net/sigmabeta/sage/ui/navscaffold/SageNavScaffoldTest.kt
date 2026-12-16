package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import net.sigmabeta.sage.ui.list.LocalListBottomInset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val OVERLAY_TAG = "bottom-overlay"

@OptIn(ExperimentalTestApi::class)
class SageNavScaffoldTest {
    private val items = listOf(
        ShellNavItem(key = "home", label = "Home", icon = { NavIconBox() }),
        ShellNavItem(key = "search", label = "Search", icon = { NavIconBox() }),
        ShellNavItem(
            key = "profile",
            label = "Profile",
            icon = { NavIconBox() },
            placement = ShellNavPlacement.RailOnly,
        ),
    )

    @Composable
    private fun NavIconBox() {
        Box(Modifier.size(24.dp))
    }

    @Composable
    private fun TestScaffold(
        widthClass: WidthClass,
        chrome: ShellChrome = ShellChrome.Default,
        selectedKey: String? = "home",
        onSelect: (String) -> Unit = {},
        bottomOverlay: (@Composable () -> Unit)? = null,
        content: @Composable () -> Unit = { Text("Content", Modifier.testTag("content")) },
    ) {
        val topBarScroll = rememberTopBarScroll()
        SageNavScaffold(
            navItems = items,
            selectedKey = selectedKey,
            onSelect = onSelect,
            widthClass = widthClass,
            chrome = chrome,
            topBarScroll = topBarScroll,
            topBar = { Text("Top bar", Modifier.testTag("top-bar")) },
            bottomOverlay = bottomOverlay,
            content = content,
        )
    }

    @Composable
    private fun InsetProbe(onInset: (Dp) -> Unit) {
        val inset = LocalListBottomInset.current
        SideEffect { onInset(inset) }
    }

    @Composable
    private fun FixedOverlay() {
        Box(Modifier.width(200.dp).height(64.dp).testTag(OVERLAY_TAG))
    }

    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
    }

    @Test
    fun `a compact window shows a bottom bar without rail-only items`() = runComposeUiTest {
        setContent { MaterialTheme { TestScaffold(widthClass = WidthClass.COMPACT) } }
        onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
        onNodeWithTag(NAV_BAR_TAG).assertExists()
        onNodeWithText("Home").assertIsDisplayed()
        onNodeWithText("Search").assertIsDisplayed()
        onNodeWithText("Profile").assertDoesNotExist()
    }

    @Test
    fun `a medium window shows a rail with every item`() = runComposeUiTest {
        setContent { MaterialTheme { TestScaffold(widthClass = WidthClass.MEDIUM) } }
        onNodeWithTag(NAV_RAIL_TAG).assertExists()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        onNodeWithText("Home").assertIsDisplayed()
        onNodeWithText("Search").assertIsDisplayed()
        onNodeWithText("Profile").assertIsDisplayed()
    }

    @Test
    fun `hiding the nav bar hides both the rail and the bottom bar`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showNavBar = false),
                )
            }
        }
        onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        onNodeWithText("Home").assertDoesNotExist()
    }

    @Test
    fun `hiding the nav bar hides the rail on a wide window too`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.MEDIUM,
                    chrome = ShellChrome(showNavBar = false),
                )
            }
        }
        onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun `the top bar shows by default and hides when chrome requests it`() = runComposeUiTest {
        setContent {
            MaterialTheme { TestScaffold(widthClass = WidthClass.COMPACT) }
        }
        onNodeWithTag("top-bar").assertIsDisplayed()
        onNodeWithTag("content").assertIsDisplayed()
    }

    @Test
    fun `showTopBar false hides the top bar`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showTopBar = false),
                )
            }
        }
        onNodeWithTag("top-bar").assertDoesNotExist()
        onNodeWithTag("content").assertIsDisplayed()
    }

    @Test
    fun `hiding the top bar animates it out instead of dropping it`() = runComposeUiTest {
        val chrome = mutableStateOf(ShellChrome.Default)
        setContent {
            MaterialTheme { TestScaffold(widthClass = WidthClass.COMPACT, chrome = chrome.value) }
        }
        onNodeWithTag("top-bar").assertIsDisplayed()

        mainClock.autoAdvance = false
        runOnIdle { chrome.value = ShellChrome(showTopBar = false) }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        // Mid-animation the bar is still there, shrinking.
        onNodeWithTag("top-bar").assertExists()

        mainClock.autoAdvance = true
        settle()
        onNodeWithTag("top-bar").assertDoesNotExist()
    }

    @Test
    fun `clicking a bottom bar item reports its key`() = runComposeUiTest {
        var selected: String? = null
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.COMPACT, onSelect = { selected = it })
            }
        }
        onNodeWithText("Search").performClick()
        waitForIdle()
        assertEquals("search", selected)
    }

    @Test
    fun `clicking a rail item reports its key`() = runComposeUiTest {
        var selected: String? = null
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.MEDIUM, onSelect = { selected = it })
            }
        }
        onNodeWithText("Profile").performClick()
        waitForIdle()
        assertEquals("profile", selected)
    }

    @Test
    fun `a selected bottom bar item is selected`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.COMPACT, selectedKey = "search")
            }
        }
        onNodeWithText("Search").assertIsSelected()
        onNodeWithText("Home").assertIsNotSelected()
    }

    @Test
    fun `a rail-only selected key leaves every bottom bar item unselected`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.COMPACT, selectedKey = "profile")
            }
        }
        onNodeWithText("Home").assertIsNotSelected()
        onNodeWithText("Search").assertIsNotSelected()
        onNodeWithText("Profile").assertDoesNotExist()
    }

    @Test
    fun `a bottom overlay is displayed and content reserves its height`() = runComposeUiTest {
        var inset: Dp = 0.dp
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    bottomOverlay = { FixedOverlay() },
                    content = {
                        Text("Content", Modifier.testTag("content"))
                        InsetProbe { inset = it }
                    },
                )
            }
        }
        settle()
        onNodeWithTag(OVERLAY_TAG).assertIsDisplayed()
        assertEquals(64f, inset.value, 0.5f)
    }

    @Test
    fun `chrome hiding the bottom overlay removes it and reserves nothing`() = runComposeUiTest {
        var inset: Dp = 99.dp
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showBottomOverlay = false),
                    bottomOverlay = { FixedOverlay() },
                    content = { InsetProbe { inset = it } },
                )
            }
        }
        settle()
        onNodeWithTag(OVERLAY_TAG).assertDoesNotExist()
        assertEquals(0f, inset.value, 0.5f)
    }

    @Test
    fun `an overlay that draws nothing reserves no height`() = runComposeUiTest {
        var inset: Dp = 99.dp
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    bottomOverlay = {},
                    content = { InsetProbe { inset = it } },
                )
            }
        }
        settle()
        assertEquals(0f, inset.value, 0.5f)
    }

    @Test
    fun `the bottom overlay sits above the bottom bar`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    bottomOverlay = { FixedOverlay() },
                )
            }
        }
        settle()
        val overlay = onNodeWithTag(OVERLAY_TAG).fetchSemanticsNode().boundsInRoot
        val bar = onNodeWithTag(NAV_BAR_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue(
            overlay.bottom <= bar.top + 0.5f,
            "overlay bottom ${overlay.bottom} should be at or above bar top ${bar.top}",
        )
    }

    @Test
    fun `without a nav bar the bottom overlay reaches the window bottom`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showNavBar = false),
                    bottomOverlay = { FixedOverlay() },
                )
            }
        }
        settle()
        val overlay = onNodeWithTag(OVERLAY_TAG).fetchSemanticsNode().boundsInRoot
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            kotlin.math.abs(overlay.bottom - root.bottom) <= 0.5f,
            "overlay bottom ${overlay.bottom} should sit at window bottom ${root.bottom}",
        )
    }
}
