package net.sigmabeta.sage.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.screens.ScanStatusAction
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import kotlin.test.Test
import kotlin.test.assertEquals

/** The scan card from the keyboard. On the desktop only, as a device in touch mode gives a button no focus. */
@OptIn(ExperimentalTestApi::class)
class ScanCardKeyboardTest {
    private val sent = mutableListOf<SageAction>()
    private var card by mutableStateOf(runningCard())

    @Test
    fun enterDoesWhatATapDoes() = runComposeUiTest {
        setContent { ScanCard(card, actionSink = { sent += it }) }
        show(runningCard(europe, asia))
        enterOn(SCANNING)
        enterOn("Europe")
        show(completeCard(europe, asia))
        enterOn(COMPLETE)
        enterOn("Asia")
        show(failedCard())
        enterOn(FAILED)

        assertSent(
            ScanStatusAction.CardOpened,
            ScanStatusAction.EntryClicked(9L),
            ScanStatusAction.CardDismissed,
            ScanStatusAction.EntryClicked(8L),
            ScanStatusAction.CardDismissed,
        )
    }

    @Test
    fun tabGoesFromTheCardToItsEntriesAndSkipsARemovedOne() = runComposeUiTest {
        setContent { ScanCard(card, actionSink = { sent += it }) }
        show(runningCard(europe, africa, asia))
        onNode(hasClickAction() and hasText(SCANNING)).requestFocus()

        listOf("Europe", "Asia").forEach { name ->
            onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            onNode(isFocused() and hasText(name)).assertExists()
        }
    }

    private fun ComposeUiTest.show(next: ScanStatusCardListModel) {
        card = next
        waitForIdle()
    }

    private fun ComposeUiTest.enterOn(text: String) {
        onNode(hasClickAction() and hasText(text)).requestFocus()
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
    }

    private fun assertSent(vararg actions: SageAction) = assertEquals(actions.toList(), sent)

    private companion object {
        val europe = entry(9L, "Europe", newest = true)
        val asia = entry(8L, "Asia", LibraryScanChangeKind.UPDATED)
        val africa = entry(7L, "Africa", LibraryScanChangeKind.REMOVED)
    }
}
