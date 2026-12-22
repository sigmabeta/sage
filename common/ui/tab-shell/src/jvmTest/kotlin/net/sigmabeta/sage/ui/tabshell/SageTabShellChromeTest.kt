package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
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
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** The shell's chrome with no shell, navigator or view model around it, as a preview draws it. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellChromeTest {
    private val navItems = listOf("home" to "Home", "browse" to "Browse").map { (key, label) ->
        ShellNavItem(key = key, label = label, icon = { Box(Modifier.size(24.dp)) })
    }

    private val menuAction: (ShellNavigator) -> Unit = { error("the chrome has no navigator to run this with") }

    private fun options(withMenu: Boolean = true) = ShellTopBarOptions(
        menuDescription = "Menu",
        backDescription = "Back",
        onMenu = menuAction.takeIf { withMenu },
    )

    private fun ComposeUiTest.assertTopBarTitle(title: String) {
        onNode(hasText(title) and hasAnyAncestor(hasTestTag(SHELL_TOP_BAR_TAG))).assertIsDisplayed()
    }

    @Test
    fun `it fits the screenshot harness's preview chrome`() = runComposeUiTest {
        // The shape of the harness's PreviewChrome, which this multiplatform module cannot depend on.
        val previewChrome: @Composable (
            title: TitleBarModel,
            widthClass: WidthClass,
            content: @Composable (padding: PaddingValues, widthClass: WidthClass) -> Unit,
        ) -> Unit = { title, widthClass, content ->
            SageTabShellChrome(
                navItems = navItems,
                selectedKey = "browse",
                widthClass = widthClass,
                topBar = options(),
                title = title,
                fallbackTitle = "Browse",
            ) {
                content(PaddingValues(), widthClass)
            }
        }
        setContent {
            MaterialTheme {
                previewChrome(TitleBarModel(title = "Detail"), WidthClass.COMPACT) { _, widthClass ->
                    Text("Content at $widthClass")
                }
            }
        }

        assertTopBarTitle("Detail")
        onNodeWithContentDescription("Back").assertIsDisplayed()
        navItem("Browse").assertIsSelected()
        onNodeWithText("Content at COMPACT").assertIsDisplayed()
    }

    @Test
    fun `without a reported title the bar shows the fallback and Menu, and taps reach the caller`() =
        runComposeUiTest {
            val taps = mutableListOf<String>()
            setContent {
                MaterialTheme {
                    SageTabShellChrome(
                        navItems = navItems,
                        selectedKey = "home",
                        widthClass = WidthClass.COMPACT,
                        topBar = options(),
                        title = null,
                        fallbackTitle = "Home",
                        onSelect = { taps += it },
                        onMenu = { taps += "menu" },
                    ) {}
                }
            }

            assertTopBarTitle("Home")
            onNodeWithContentDescription("Menu").performClick()
            navItem("Browse").performClick()
            runOnIdle { assertEquals(listOf("menu", "browse"), taps) }
        }

    @Test
    fun `a stack that can pop shows Back`() = runComposeUiTest {
        var backs = 0
        setContent {
            MaterialTheme {
                SageTabShellChrome(
                    navItems = navItems,
                    selectedKey = "home",
                    widthClass = WidthClass.COMPACT,
                    topBar = options(),
                    title = null,
                    canPop = true,
                    onBack = { backs++ },
                ) {}
            }
        }
        onNodeWithContentDescription("Back").performClick()
        runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun `no menu action shows no leading control, and hidden chrome is not drawn`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                SageTabShellChrome(
                    navItems = navItems,
                    selectedKey = null,
                    widthClass = WidthClass.COMPACT,
                    topBar = options(withMenu = false),
                    title = TitleBarModel(title = "Sign in", shouldShowBack = false),
                    chrome = ShellChrome(showNavBar = false),
                ) {}
            }
        }
        assertTopBarTitle("Sign in")
        onNodeWithContentDescription("Menu").assertDoesNotExist()
        onNodeWithContentDescription("Back").assertDoesNotExist()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
    }
}
