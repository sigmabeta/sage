package net.sigmabeta.sage.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.screens.ScanCardLine
import net.sigmabeta.sage.library.screens.ScanStatusAction
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a tap and a screen reader get from the scan card. */
@OptIn(ExperimentalTestApi::class)
class ScanStatusCardTest {
    private val sent = mutableListOf<SageAction>()
    private var card by mutableStateOf(runningCard())

    @Test
    fun aTapOnARunningCardOpensTheScan() = runComposeUiTest {
        show(runningCard(europe, asia))

        tapTitle(SCANNING)
        tapBesideTheEntries()

        assertSent(ScanStatusAction.CardOpened, ScanStatusAction.CardOpened)
    }

    @Test
    fun aTapOnAnEndedCardPutsItAway() = runComposeUiTest {
        listOf(completeCard(europe, asia) to COMPLETE, failedCard() to FAILED).forEach { (ended, title) ->
            show(ended)
            tapTitle(title)
            tapBesideTheEntries()
        }

        assertEquals(List<SageAction>(4) { ScanStatusAction.CardDismissed }, sent)
    }

    @Test
    fun anEntryOpensWhileTheScanRunsAndAfterIt() = runComposeUiTest {
        show(runningCard(europe, asia))
        onNodeWithText("Europe").performClick()
        show(completeCard(europe, asia))
        onNodeWithText("Asia").performClick()
        show(completeCard(europe))
        onNodeWithText("Europe").performClick()

        assertSent(
            ScanStatusAction.EntryClicked(9L),
            ScanStatusAction.EntryClicked(8L),
            ScanStatusAction.EntryClicked(9L),
        )
    }

    @Test
    fun aTapOnARemovedEntryIsATapOnTheCard() = runComposeUiTest {
        show(runningCard(europe, africa))
        onNodeWithText("Africa").performTouchInput { click() }
        show(completeCard(europe, africa))
        onNodeWithText("Africa").performTouchInput { click() }

        assertSent(ScanStatusAction.CardOpened, ScanStatusAction.CardDismissed)
    }

    @Test
    fun draggingTheShelfIsNotATap() = runComposeUiTest {
        show(completeCard(*books(count = 20)))

        onNode(hasScrollAction()).performTouchInput { swipeLeft() }
        waitForIdle()

        onNodeWithText("Book 20").assertDoesNotExist()
        assertSent()
    }

    @Test
    fun aRunningCardWithNowhereToGoTakesNoTap() = runComposeUiTest {
        show(runningCard(europe).copy(openAction = null, clickLabel = null))

        tapTitle(SCANNING)
        tapBesideTheEntries()

        onAllNodes(hasClickAction() and hasText(SCANNING)).assertCountEquals(0)
        assertSent()
    }

    @Test
    fun aScreenReaderHearsTheCardAsOneButton() = runComposeUiTest {
        show(runningCard(europe))
        assertButton(OPEN, SCANNING, "Atlases", "europe.pdf")

        show(completeCard(europe))
        assertButton(DISMISS, COMPLETE, "12 Books", "240 Pages")

        show(failedCard())
        assertButton(DISMISS, FAILED, REASON)
    }

    @Test
    fun aScreenReaderHearsWhatHappenedToAnEntry() = runComposeUiTest {
        show(runningCard(europe, africa))

        val added = onNodeWithText("Europe").fetchSemanticsNode().config
        assertEquals("Added", added[SemanticsProperties.StateDescription])
        assertEquals("Open Europe", added[SemanticsActions.OnClick].label)
        assertEquals(Role.Button, added[SemanticsProperties.Role])
        assertNull(added.getOrNull(SemanticsProperties.ContentDescription), "the picture is silent")

        val removed = onNodeWithText("Africa").fetchSemanticsNode().config
        assertEquals("Removed", removed[SemanticsProperties.StateDescription])
        assertNull(removed.getOrNull(SemanticsActions.OnClick))
    }

    @Test
    fun theOnlyEntryOfAFinishedScanSaysWhatHappenedOnce() = runComposeUiTest {
        show(completeCard(europe))
        assertEquals(listOf("Europe"), onNodeWithText("Europe").fetchSemanticsNode().config.texts())

        show(completeCard(europe.copy(caption = "Added with 12 maps")))
        assertEquals(
            listOf("Europe", "Added with 12 maps"),
            onNodeWithText("Europe").fetchSemanticsNode().config.texts(),
        )
    }

    /** A screen reader speaks a live region whenever it changes, and files change twice a second. */
    @Test
    fun onlyTheTitleIsSpokenWhenItChanges() = runComposeUiTest {
        listOf(runningCard(europe) to SCANNING, completeCard(europe) to COMPLETE, failedCard() to FAILED)
            .forEach { (shown, title) ->
                show(shown)
                val live = onNode(isLiveRegion, useUnmergedTree = true).fetchSemanticsNode().config
                assertEquals(LiveRegionMode.Polite, live[SemanticsProperties.LiveRegion])
                assertEquals(listOf(title), live.texts())
            }
    }

    @Test
    fun theTitleIsTheSameNodeWhenTheScanEnds() = runComposeUiTest {
        show(runningCard(europe))
        val running = onNode(isLiveRegion, useUnmergedTree = true).fetchSemanticsNode().id

        show(completeCard(europe))

        assertEquals(running, onNode(isLiveRegion, useUnmergedTree = true).fetchSemanticsNode().id)
    }

    @Test
    fun aCardThatHasReachedNothingYetSaysOnlyItsTitle() = runComposeUiTest {
        show(runningCard().copy(line = ScanCardLine.Reading(null, null)))

        assertButton(OPEN, SCANNING)
    }

    private fun ComposeUiTest.show(next: ScanStatusCardListModel) {
        card = next
        if (!isHosted) setContent { ScanCard(card, actionSink = { sent += it }) }
        isHosted = true
        waitForIdle()
        onNodeWithTag(CARD).assertIsDisplayed()
    }

    private var isHosted = false

    private fun ComposeUiTest.tapTitle(title: String) =
        onAllNodes(hasText(title)).onFirst().performTouchInput { click() }

    /** In the card's lower end corner, where a shelf of two leaves room. */
    private fun ComposeUiTest.tapBesideTheEntries() =
        onNodeWithTag(CARD).performTouchInput { click(percentOffset(x = 0.95f, y = 0.85f)) }

    private fun ComposeUiTest.assertButton(label: String, vararg texts: String) {
        val config = onNode(hasClickAction() and hasText(texts.first())).fetchSemanticsNode().config
        assertEquals(label, config[SemanticsActions.OnClick].label)
        assertEquals(Role.Button, config[SemanticsProperties.Role])
        assertEquals(texts.toList(), config.texts())
        assertTrue(SemanticsActions.ScrollBy !in config, "the shelf is not part of the button")
    }

    private fun assertSent(vararg actions: SageAction) = assertEquals(actions.toList(), sent)

    private fun SemanticsConfiguration.texts() = this[SemanticsProperties.Text].map { it.text }

    private companion object {
        val isLiveRegion = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        val europe = entry(9L, "Europe", newest = true)
        val asia = entry(8L, "Asia", LibraryScanChangeKind.UPDATED)
        val africa = entry(7L, "Africa", LibraryScanChangeKind.REMOVED)
    }
}
