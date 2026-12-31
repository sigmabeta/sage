package net.sigmabeta.sage.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanStatusAction
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.library.screens.ScanStatusDetail
import net.sigmabeta.sage.ui.composables.Content
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ScanStatusCardTest {
    private val sent = mutableListOf<SageAction>()

    @Test
    fun aRunningScanShowsItsFolderAndFileAndItsRowsCanBeTapped() = runComposeUiTest {
        show(
            card(ScanCardStatus.SCANNING, rows("Europe", ScanStatusAction.EntryClicked(9L)))
                .copy(currentFolder = "Atlases", currentFile = "europe.pdf"),
        )

        onNodeWithTag("ScanStatusCardListModel").assertIsDisplayed()
        onNodeWithText("Atlases").assertIsDisplayed()
        onNodeWithText("europe.pdf").assertIsDisplayed()
        onNodeWithText("Europe").performClick()

        assertEquals<List<SageAction>>(listOf(ScanStatusAction.EntryClicked(9L)), sent)
    }

    @Test
    fun aTapOnARunningScanOutsideItsRowsOpensIt() = runComposeUiTest {
        show(runningCard())

        // The heading, the empty top of the status column, and the space below the only row.
        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.1f, y = 0.9f)) }
        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.1f, y = 0.2f)) }
        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.9f, y = 0.8f)) }

        assertEquals<List<SageAction>>(List(3) { ScanStatusAction.CardOpened }, sent)
    }

    @Test
    fun aRowOfARunningScanKeepsItsOwnTap() = runComposeUiTest {
        show(runningCard())

        onNodeWithText("Europe").performClick()

        assertEquals<List<SageAction>>(listOf(ScanStatusAction.EntryClicked(9L)), sent)
    }

    @Test
    fun aRunningScanWithNowhereToGoCanNotBeTapped() = runComposeUiTest {
        show(runningCard().copy(openAction = null, clickLabel = null))

        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.1f, y = 0.9f)) }

        onAllNodes(hasClickAction() and hasText(TITLE)).assertCountEquals(0)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun aTapAnywhereOnAFinishedScanDismissesIt() = runComposeUiTest {
        show(completeCard())

        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.1f, y = 0.9f)) }
        onNodeWithText("Books found").performClick()
        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.9f, y = 0.8f)) }

        assertEquals<List<SageAction>>(List(3) { ScanStatusAction.CardDismissed }, sent)
    }

    @Test
    fun aFailedScanSaysWhyAndATapDismissesIt() = runComposeUiTest {
        show(failedCard())

        onNodeWithText(REASON, substring = true).assertIsDisplayed()
        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.75f, y = 0.12f)) }

        assertEquals<List<SageAction>>(listOf(ScanStatusAction.CardDismissed), sent)
    }

    @Test
    fun enterOnTheFocusedCardDoesWhatATapDoes() = runComposeUiTest {
        var card by mutableStateOf(runningCard())
        setContent { Card(card) }

        listOf(runningCard(), completeCard(), failedCard()).forEach { shown ->
            card = shown
            waitForIdle()
            onNode(hasClickAction() and hasText(TITLE)).requestFocus()
            onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
        }

        assertEquals<List<SageAction>>(
            listOf(ScanStatusAction.CardOpened, ScanStatusAction.CardDismissed, ScanStatusAction.CardDismissed),
            sent,
        )
    }

    @Test
    fun aScreenReaderHearsTheScanAndWhatATapDoes() = runComposeUiTest {
        var card by mutableStateOf(runningCard())
        setContent { Card(card) }

        val running = onNode(hasClickAction() and hasText(TITLE)).fetchSemanticsNode().config
        assertEquals(OPEN, running[SemanticsActions.OnClick].label)
        assertEquals(Role.Button, running[SemanticsProperties.Role])
        assertEquals(listOf(TITLE, "Atlases", "europe.pdf"), running[SemanticsProperties.Text].map { it.text })

        card = completeCard()
        waitForIdle()
        // The counts are stops of their own, and a tap on one dismisses the card too.
        listOf(TITLE, "Books found").forEach { text ->
            assertEquals(DISMISS, onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        }
        onNodeWithText("Books found").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals<List<SageAction>>(listOf(ScanStatusAction.CardDismissed), sent)

        card = failedCard()
        waitForIdle()
        val failed = onNode(hasClickAction()).fetchSemanticsNode().config
        assertEquals(DISMISS, failed[SemanticsActions.OnClick].label)
        assertEquals(listOf(TITLE, REASON), failed[SemanticsProperties.Text].map { it.text })
    }

    @Test
    fun entriesTakeMoreOfTheCardThanTheStatusBesideThem() = runComposeUiTest {
        var width by mutableStateOf(PHONE_WIDTH)
        setContent { Card(runningCard(), width) }

        // Half of the card inside its margins is 174 dp on the phone, and 284 dp at the card's widest.
        assertTrue(widthOf("Europe") >= 220.dp, "${widthOf("Europe")} on a phone")
        width = 600.dp
        waitForIdle()
        assertTrue(widthOf("Europe") >= 370.dp, "${widthOf("Europe")} on a tablet")
    }

    @Test
    fun theStatusKeepsHalfTheCardUntilThereIsAnEntry() = runComposeUiTest {
        val noEntries = ScanStatusDetail.Rows(persistentListOf())
        setContent { Card(runningCard().copy(currentFile = LONG_FILE, detail = noEntries, openAction = null)) }

        // Half of the card inside its margins, less the gap between the columns.
        assertEquals(158f, widthOf(LONG_FILE).value, 1f)
    }

    @Test
    fun theCountsOfAFinishedScanTakeHalfTheCard() = runComposeUiTest {
        show(completeCard())

        assertEquals(174f, widthOf("Books found").value, 1f)
    }

    private fun ComposeUiTest.widthOf(text: String): Dp = with(density) {
        onNodeWithText(text).fetchSemanticsNode().boundsInRoot.width.toDp()
    }

    private fun ComposeUiTest.show(card: ScanStatusCardListModel) = setContent { Card(card) }

    @Composable
    private fun Card(card: ScanStatusCardListModel, width: Dp = PHONE_WIDTH) = LibraryTheme {
        Box(Modifier.width(width)) {
            card.Content(sink = { sent += it }, debug = false, mod = Modifier, pad = PaddingValues())
        }
    }

    private fun runningCard() = card(ScanCardStatus.SCANNING, rows("Europe", ScanStatusAction.EntryClicked(9L)))
        .copy(
            currentFolder = "Atlases",
            currentFile = "europe.pdf",
            openAction = ScanStatusAction.CardOpened,
            clickLabel = OPEN,
        )

    private fun completeCard() = card(ScanCardStatus.COMPLETE, rows("Books found", SageAction.Noop))
        .copy(dismissAction = ScanStatusAction.CardDismissed, clickLabel = DISMISS)

    private fun failedCard() = card(ScanCardStatus.FAILED, ScanStatusDetail.Error(REASON))
        .copy(dismissAction = ScanStatusAction.CardDismissed, clickLabel = DISMISS)

    private fun card(status: ScanCardStatus, detail: ScanStatusDetail) =
        ScanStatusCardListModel(status = status, statusLabel = TITLE, currentFile = null, detail = detail)

    private fun rows(label: String, action: SageAction) =
        ScanStatusDetail.Rows(persistentListOf(LabelValueListModel(label, value = "1", clickAction = action)))

    private companion object {
        val PHONE_WIDTH = 380.dp
        const val CARD = "ScanStatusCardListModel"
        const val TITLE = "Library Scan"
        const val REASON = "The scan failed."
        const val LONG_FILE = "a-very-long-file-name-that-is-cut-off-whatever-the-width-of-the-card-it-is-on.pdf"
        const val OPEN = "Open Scan status"
        const val DISMISS = "Dismiss"
    }
}
