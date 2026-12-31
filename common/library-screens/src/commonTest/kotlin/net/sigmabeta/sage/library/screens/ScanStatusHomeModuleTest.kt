package net.sigmabeta.sage.library.screens

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.home.HomeModuleSection
import net.sigmabeta.sage.library.scan.LibraryScanEvent
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanStatus
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.ui.SageComponentStringId
import net.sigmabeta.sage.ui.SageLibraryStringId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScanStatusHomeModuleTest {
    @Test
    fun `hidden while there is no scan`() = moduleTest {
        tick()

        assertTrue(reports.isNotEmpty() && reports.all { it is LCE.Uninitialized })
    }

    @Test
    fun `scanning shows the status, the folder and file, and the changes so far, newest first`() = moduleTest {
        scanner.pushStatus(scanning(seconds = 2))
        scanner.pushEvent(LibraryScanEvent.FolderStarted(1L, "Atlases"))
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        scanner.pushEvent(added("Europe", id = 9L))
        scanner.pushEvent(removed("Asia"))
        tick()

        assertEquals(ScanCardStatus.SCANNING, card().status)
        assertEquals(titled(SageLibraryStringId.SCAN_CARD_SCANNING), card().statusLabel)
        assertEquals("Atlases", card().currentFolder)
        assertEquals("europe.pdf", card().currentFile)
        assertNull(card().dismissAction, "a running scan can't be dismissed")
        val changes = card().rows().map { it as ImageNameCaptionListModel }
        assertEquals(listOf("Asia", "Europe"), changes.map { it.name })
        assertEquals(listOf(SageAction.Noop, ScanStatusAction.EntryClicked(9L)), changes.map { it.clickAction })
    }

    @Test
    fun `complete shows the time and the app's counts, without folder or file`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(LibraryScanEvent.FolderStarted(1L, "Atlases"))
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        tick()
        scanner.pushStatus(complete(seconds = 60))
        tick()

        assertEquals(ScanCardStatus.COMPLETE, card().status)
        assertNull(card().currentFolder)
        assertNull(card().currentFile)
        assertEquals(ScanStatusAction.CardDismissed, card().dismissAction)
        assertEquals(
            listOf(
                SageLibraryStringId.SCAN_STATUS_LABEL_ELAPSED.toString() to "60",
                BookStringId.BOOKS_FOUND.toString() to "10",
                BookStringId.PAGES_FOUND.toString() to "200",
            ),
            card().rows().map { it as LabelValueListModel }.map { it.label to it.value },
        )
    }

    @Test
    fun `a failure at a path names it`() = moduleTest {
        scanner.pushStatus(LibraryScanStatus.Failed(1L, LibraryScanFailure.AtPath("/books/bad.pdf")))
        tick()

        assertEquals(ScanCardStatus.FAILED, card().status)
        assertEquals(ScanStatusAction.CardDismissed, card().dismissAction)
        assertEquals("${SageLibraryStringId.SCAN_CARD_ERROR}:/books/bad.pdf", card().error())
    }

    @Test
    fun `an explained failure uses the app's message`() = moduleTest {
        scanner.pushStatus(
            LibraryScanStatus.Failed(
                1L,
                LibraryScanFailure.Explained(BookStringId.PROBLEM_LABEL, BookStringId.PROBLEM_MESSAGE),
            ),
        )
        tick()

        assertEquals(BookStringId.PROBLEM_MESSAGE.toString(), card().error())
    }

    @Test
    fun `a failure without a reason only says so`() = moduleTest {
        scanner.pushStatus(LibraryScanStatus.Failed(1L, failure = null))
        tick()

        assertEquals(SageLibraryStringId.SCAN_CARD_ERROR_GENERIC.toString(), card().error())
    }

    @Test
    fun `a new scan clears the previous one's changes`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Old"))
        tick()
        assertEquals(1, card().rows().size)
        scanner.pushStatus(complete())
        tick()

        scanner.pushStatus(scanning(seconds = 0, scanId = 2L))
        tick()

        assertTrue(card().rows().isEmpty())
    }

    @Test
    fun `dismissing the card clears the scan and hides it`() = moduleTest {
        scanner.pushStatus(complete())
        tick()

        module.onAction(checkNotNull(card().dismissAction))
        tick()

        assertEquals(1, scanner.clearCount)
        assertEquals(LCE.Uninitialized, reports.last())
    }

    @Test
    fun `a running scan's card opens what the app chose, and says so`() =
        moduleTest(openAction = ScanStatusAction.CardOpened) {
            scanner.pushStatus(scanning())
            tick()

            assertEquals(ScanStatusAction.CardOpened, card().openAction)
            assertEquals(
                "${SageComponentStringId.ACCY_OCL_SINGLE_LINE}:${SageLibraryStringId.SCAN_STATUS_TITLE}",
                card().clickLabel,
            )
            module.onAction(ScanStatusAction.CardOpened)
            assertEquals(0, scanner.clearCount)
        }

    @Test
    fun `a running scan's card does nothing when the app has nowhere to go`() = moduleTest {
        scanner.pushStatus(scanning())
        tick()

        assertNull(card().openAction)
        assertNull(card().clickLabel)
    }

    @Test
    fun `a card that has ended is put away rather than opened, and says so`() =
        moduleTest(openAction = ScanStatusAction.CardOpened) {
            listOf(complete(), LibraryScanStatus.Failed(1L, failure = null)).forEach { ended ->
                scanner.pushStatus(ended)
                tick()

                assertNull(card().openAction)
                assertEquals(ScanStatusAction.CardDismissed, card().dismissAction)
                assertEquals(SageLibraryStringId.SCAN_CARD_DISMISS.toString(), card().clickLabel)
            }
        }

    @Test
    fun `other actions leave the scan alone`() = moduleTest {
        module.onAction(SageAction.Noop)
        module.onAction(ScanStatusAction.EntryClicked(1L))

        assertEquals(0, scanner.clearCount)
    }

    @Test
    fun `an app can send its own action for a tapped change`() = moduleTest(entryAction = { OpenBook(it) }) {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Europe", id = 9L))
        tick()

        assertEquals(OpenBook(9L), (card().rows().single() as ImageNameCaptionListModel).clickAction)
    }

    @Test
    fun `an app that shows its entries as pages has pages on the card too`() = moduleTest(
        presentation = LibraryScanPresentation(entryImageShape = RowImageShape.PAGE),
    ) {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Europe", id = 9L))
        tick()

        assertEquals(RowImageShape.PAGE, (card().rows().single() as ImageNameCaptionListModel).imageShape)
    }

    @Test
    fun `without a refresh interval every step shows at once`() = moduleTest(refreshMillis = 0L) {
        scanner.pushStatus(scanning())

        assertEquals(ScanCardStatus.SCANNING, card().status)
    }

    private data class OpenBook(val id: Long) : SageAction()

    private class Harness(
        private val scope: TestScope,
        val scanner: FakeLibraryScanner,
        val module: ScanStatusHomeModule,
        val reports: List<LCE<HomeModuleSection>>,
    ) {
        fun tick() {
            scope.advanceTimeBy(REFRESH_MILLIS)
            scope.runCurrent()
        }

        fun card() = (reports.last() as LCE.Content).data.items.single() as ScanStatusCardListModel
    }

    private fun moduleTest(
        refreshMillis: Long = REFRESH_MILLIS,
        entryAction: (Long) -> SageAction = ScanStatusAction::EntryClicked,
        presentation: LibraryScanPresentation = LibraryScanPresentation(),
        openAction: SageAction? = null,
        block: Harness.() -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val scanner = FakeLibraryScanner()
        val module = ScanStatusHomeModule(
            stringProvider = FakeStringProvider.prefixed(),
            scanner = scanner,
            presentation = presentation,
            refreshMillis = refreshMillis,
            entryAction = entryAction,
            openAction = openAction,
        )
        val reports = mutableListOf<LCE<HomeModuleSection>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { module.state().toList(reports) }
        Harness(this, scanner, module, reports).block()
    }

    private fun titled(status: SageLibraryStringId) = "${SageLibraryStringId.SCAN_CARD_TITLE}:$status"

    private fun ScanStatusCardListModel.rows() = (detail as ScanStatusDetail.Rows).items

    private fun ScanStatusCardListModel.error() = (detail as ScanStatusDetail.Error).message

    private companion object {
        const val REFRESH_MILLIS = 500L
    }
}
