package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import kotlin.test.Test
import kotlin.test.assertEquals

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
            content = content,
        )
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
}
