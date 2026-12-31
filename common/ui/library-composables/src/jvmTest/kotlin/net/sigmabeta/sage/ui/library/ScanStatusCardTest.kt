package net.sigmabeta.sage.ui.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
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
    fun aTapAnywhereOnAFinishedScanDismissesIt() = runComposeUiTest {
        show(
            card(ScanCardStatus.COMPLETE, rows("Books found", SageAction.Noop))
                .copy(dismissAction = ScanStatusAction.CardDismissed),
        )

        onNodeWithTag("ScanStatusCardListModel").performClick()

        assertEquals<List<SageAction>>(listOf(ScanStatusAction.CardDismissed), sent)
    }

    @Test
    fun aFailedScanSaysWhy() = runComposeUiTest {
        show(card(ScanCardStatus.FAILED, ScanStatusDetail.Error("The scan failed.")))

        onNodeWithText("The scan failed.").assertIsDisplayed()
    }

    private fun ComposeUiTest.show(card: ScanStatusCardListModel) = setContent {
        LibraryTheme {
            card.Content(sink = { sent += it }, debug = false, mod = Modifier, pad = PaddingValues())
        }
    }

    private fun card(status: ScanCardStatus, detail: ScanStatusDetail) =
        ScanStatusCardListModel(status = status, statusLabel = "Library Scan", currentFile = null, detail = detail)

    private fun rows(label: String, action: SageAction) =
        ScanStatusDetail.Rows(persistentListOf(LabelValueListModel(label, value = "1", clickAction = action)))
}
