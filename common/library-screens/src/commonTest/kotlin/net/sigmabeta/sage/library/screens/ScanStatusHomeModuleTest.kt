package net.sigmabeta.sage.library.screens

import kotlinx.collections.immutable.persistentListOf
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
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.home.HomeModuleSection
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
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
    fun `scanning shows its title, the folder and file, and the changes so far, newest first`() = moduleTest {
        scanner.pushStatus(scanning(seconds = 2))
        scanner.pushEvent(LibraryScanEvent.FolderStarted(1L, "Atlases"))
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        scanner.pushEvent(added("Europe", id = 9L))
        scanner.pushEvent(removed("Asia"))
        tick()

        assertEquals(ScanCardStatus.SCANNING, card().status)
        assertEquals(SageLibraryStringId.SCAN_CARD_SCANNING.toString(), card().title)
        assertEquals(ScanCardLine.Reading("Atlases", "europe.pdf"), card().line)
        assertNull(card().dismissAction, "a running scan can't be dismissed")
        val entries = card().entries
        assertEquals(listOf("Asia", "Europe"), entries.map { it.name })
        assertEquals(listOf(LibraryScanChangeKind.REMOVED, LibraryScanChangeKind.ADDED), entries.map { it.kind })
        assertEquals(
            listOf(SageLibraryStringId.SCAN_CHANGE_REMOVED, SageLibraryStringId.SCAN_CHANGE_ADDED).map { "$it" },
            entries.map { it.kindLabel },
        )
        assertEquals(listOf(SageAction.Noop, ScanStatusAction.EntryClicked(9L)), entries.map { it.clickAction })
        assertEquals(listOf(true, false), entries.map { it.newest })
    }

    @Test
    fun `a scan that has reached nothing yet has an empty line`() = moduleTest {
        scanner.pushStatus(scanning())
        tick()

        assertEquals(ScanCardLine.Reading(folder = null, file = null), card().line)
    }

    @Test
    fun `complete shows the app's counts and keeps the entries, none of them raised`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        scanner.pushEvent(added("Europe", id = 9L))
        tick()
        scanner.pushStatus(complete(seconds = 60))
        tick()

        assertEquals(ScanCardStatus.COMPLETE, card().status)
        assertEquals(SageLibraryStringId.SCAN_CARD_COMPLETE.toString(), card().title)
        assertEquals(ScanStatusAction.CardDismissed, card().dismissAction)
        assertEquals(
            ScanCardLine.Counts(
                persistentListOf(
                    ScanCardCount("10", BookStringId.BOOKS_FOUND.toString()),
                    ScanCardCount("200", BookStringId.PAGES_FOUND.toString()),
                ),
            ),
            card().line,
        )
        val entry = card().entries.single()
        assertEquals(ScanStatusAction.EntryClicked(9L), entry.clickAction)
        assertEquals(false, entry.newest)
    }

    @Test
    fun `a scan that changed nothing says so`() = moduleTest {
        scanner.pushStatus(scanning())
        tick()
        scanner.pushStatus(complete())
        tick()

        assertEquals(SageLibraryStringId.SCAN_CARD_NOTHING_NEW.toString(), card().title)
        assertEquals(ScanCardStatus.COMPLETE, card().status)
        assertTrue(card().entries.isEmpty())
    }

    @Test
    fun `a Home screen that opens after the scan knows what it changed`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Europe"))
        scanner.pushStatus(complete())

        val late = openedLate()

        assertEquals(SageLibraryStringId.SCAN_CARD_COMPLETE.toString(), late.title)
        assertEquals(listOf("Europe"), late.entries.map { it.name })
    }

    @Test
    fun `a failure at a path names it`() = moduleTest {
        scanner.pushStatus(LibraryScanStatus.Failed(1L, LibraryScanFailure.AtPath("/books/bad.pdf")))
        tick()

        assertEquals(ScanCardStatus.FAILED, card().status)
        assertEquals(SageLibraryStringId.SCAN_CARD_FAILED.toString(), card().title)
        assertEquals(ScanStatusAction.CardDismissed, card().dismissAction)
        assertEquals(ScanCardLine.Message("${SageLibraryStringId.SCAN_CARD_ERROR}:/books/bad.pdf"), card().line)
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

        assertEquals(ScanCardLine.Message(BookStringId.PROBLEM_MESSAGE.toString()), card().line)
    }

    @Test
    fun `a failure without a reason only says so`() = moduleTest {
        scanner.pushStatus(LibraryScanStatus.Failed(1L, failure = null))
        tick()

        assertEquals(ScanCardLine.Message(SageLibraryStringId.SCAN_CARD_ERROR_GENERIC.toString()), card().line)
    }

    @Test
    fun `a failed scan has no shelf, and gets it back when it goes on`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Europe"))
        scanner.pushStatus(LibraryScanStatus.Failed(1L, failure = null))
        tick()
        assertTrue(card().entries.isEmpty())

        scanner.pushStatus(scanning(seconds = 2))
        scanner.pushEvent(added("Asia"))
        tick()

        assertEquals(ScanCardStatus.SCANNING, card().status)
        assertNull(card().dismissAction)
        assertEquals(listOf("Asia", "Europe"), card().entries.map { it.name })
    }

    @Test
    fun `a new scan clears the previous one's changes`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Old"))
        tick()
        assertEquals(1, card().entries.size)
        scanner.pushStatus(complete())
        tick()

        scanner.pushStatus(scanning(seconds = 0, scanId = 2L))
        tick()

        assertEquals(ScanCardStatus.SCANNING, card().status, "a card that is there follows the next scan at once")
        assertTrue(card().entries.isEmpty())
    }

    /** Entry ids start again with each scan, and no empty card need come in between. */
    @Test
    fun `a card says which scan its entries are of`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Old"))
        tick()
        assertEquals(1L, card().scanId)
        val id = card().entries.single().dataId

        scanner.pushStatus(scanning(seconds = 0, scanId = 2L))
        scanner.pushEvent(added("New", scanId = 2L))
        tick()

        assertEquals(2L, card().scanId)
        assertEquals(listOf("New"), card().entries.map { it.name })
        assertEquals(id, card().entries.single().dataId)
    }

    @Test
    fun `a first scan's thousand changes make one card per refresh, with the newest fifty`() = moduleTest {
        scanner.pushStatus(scanning())
        tick()
        val before = reports.size

        repeat(1_200) { scanner.pushEvent(added("Book $it")) }
        tick()

        assertEquals(before + 1, reports.size)
        assertEquals((1_199 downTo 1_150).map { it.toLong() }, card().entries.map { it.dataId })
        assertEquals("Book 1199", card().entries.first().name)
    }

    @Test
    fun `an entry keeps its id while newer ones arrive`() = moduleTest {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Europe"))
        tick()
        val id = card().entries.single().dataId

        scanner.pushEvent(added("Europe"))
        scanner.pushEvent(added("Asia"))
        tick()

        assertEquals(id, card().entries.last().dataId)
        assertEquals(3, card().entries.map { it.dataId }.toSet().size)
    }

    @Test
    fun `a card comes once a scan is a second old`() = moduleTest {
        scanner.pushStatus(scanning(seconds = 0))

        pass(millis = 999)
        assertHidden()
        pass(millis = 1)
        assertEquals(ScanCardStatus.SCANNING, card().status)
    }

    @Test
    fun `a scan that is over in its first second without finding anything has no card`() = moduleTest {
        scanner.pushStatus(scanning(seconds = 0))
        pass(millis = 900)
        scanner.pushStatus(complete(seconds = 0))
        pass(millis = 5_000)

        assertHidden()
    }

    @Test
    fun `a short scan that found something comes as complete`() = moduleTest {
        scanner.pushStatus(scanning(seconds = 0))
        scanner.pushEvent(added("Europe"))
        scanner.pushStatus(complete(seconds = 0))
        tick()

        assertEquals(ScanCardStatus.COMPLETE, card().status)
        assertEquals(listOf("Europe"), card().entries.map { it.name })
    }

    @Test
    fun `a change brings the card before the second is over`() = moduleTest {
        scanner.pushStatus(scanning(seconds = 0))
        scanner.pushEvent(added("Europe"))
        tick()

        assertEquals(ScanCardStatus.SCANNING, card().status)
    }

    @Test
    fun `a scan that fails at once has its card`() = moduleTest {
        scanner.pushStatus(LibraryScanStatus.Failed(1L, failure = null))
        tick()

        assertEquals(ScanCardStatus.FAILED, card().status)
    }

    @Test
    fun `a card goes when the app drops a scan that found nothing`() = moduleTest {
        scanner.pushStatus(scanning())
        tick()
        scanner.pushStatus(LibraryScanStatus.Idle)
        tick()

        assertHidden()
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

        assertEquals(OpenBook(9L), card().entries.single().clickAction)
    }

    @Test
    fun `an app that shows its entries as pages has pages on the card too`() = moduleTest(
        presentation = LibraryScanPresentation(entryImageShape = RowImageShape.PAGE),
    ) {
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Europe", id = 9L))
        tick()

        assertEquals(RowImageShape.PAGE, card().entries.single().imageShape)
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
        fun tick() = pass(REFRESH_MILLIS)

        fun pass(millis: Long) {
            scope.advanceTimeBy(millis)
            scope.runCurrent()
        }

        fun card() = reports.last().card()

        fun assertHidden() = assertEquals(LCE.Uninitialized, reports.lastOrNull() ?: LCE.Uninitialized)

        /** The card of a second Home screen, which opens now. */
        fun openedLate(): ScanStatusCardListModel {
            val seen = mutableListOf<LCE<HomeModuleSection>>()
            scope.backgroundScope.launch(UnconfinedTestDispatcher(scope.testScheduler)) { module.state().toList(seen) }
            tick()
            return seen.last().card()
        }

        private fun LCE<HomeModuleSection>.card() =
            (this as LCE.Content).data.items.single() as ScanStatusCardListModel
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

    private companion object {
        const val REFRESH_MILLIS = 500L
    }
}
