package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import cafe.adriel.voyager.core.screen.Screen
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.EditTextListModel
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.EditTextListItem
import net.sigmabeta.sage.ui.list.ListScreen
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test

/** An open edit row on a tab the user leaves and returns to. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellEditTextTest {
    private class CardViewModel :
        ViewModel(),
        ActionSink {
        val state = ListStateActual(
            listItems = persistentListOf(EditTextListModel(id = 1, hint = "Hint", initialText = "Initial")),
        )

        override fun sendAction(action: SageAction) = Unit
    }

    private object CardScreen : Screen {
        override val key: String = "card"

        @Composable
        override fun Content() {
            val viewModel = viewModel { CardViewModel() }
            ListScreen(viewModel.state, viewModel, false, 0.dp, Modifier) { model, sink, _, modifier, padding ->
                EditTextListItem(model as EditTextListModel, sink, modifier, padding)
            }
        }
    }

    private object OtherScreen : Screen {
        override val key: String = "other"

        @Composable
        override fun Content() = Text("Other screen")
    }

    private class TestTab(label: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(key = label, label = label, icon = { Box(Modifier.size(24.dp)) }),
            root = root,
        )

    /**
     * Lets a field take focus and text, but never starts the platform's input session, so no keyboard opens.
     * On a device one would push the nav bar away from under a tap, in real time and not on the test clock.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun WithoutSoftKeyboard(content: @Composable () -> Unit) =
        InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }, content = content)

    @Test
    fun `typed text survives leaving the tab and coming back`() = runComposeUiTest {
        val tabs = listOf(TestTab("Card", CardScreen), TestTab("Other", OtherScreen))
        val topBar = ShellTopBarOptions(menuDescription = "Menu", backDescription = "Back", onMenu = null)
        setContent {
            WithoutSoftKeyboard {
                MaterialTheme { SageTabShell(tabs = tabs, widthClass = WidthClass.COMPACT, topBar = topBar) }
            }
        }
        settle()
        onNode(hasSetTextAction()).performTextReplacement("Typed text")
        settle()

        navItem("Other").performClick()
        settle()
        onNode(hasSetTextAction()).assertDoesNotExist()
        navItem("Card").performClick()
        settle()

        onNode(hasSetTextAction()).assertTextEquals("Typed text")
    }
}
