package net.sigmabeta.sage.library.screens

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.library.scan.LibraryScanEvent
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.scan.LibraryScanStatus
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.testing.setUpMainDispatcher
import net.sigmabeta.sage.testing.tearDownMainDispatcher
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The screen follows a scan on two ticks: progress twice a second, the growing list of changes once a second, however
 * much the scan reports in between.
 *
 * The dispatcher is Main and runs the test body, so advancing the test's clock advances the ViewModel's. Each test
 * runs in [scanTest], which cancels the ViewModel: its ticker never ends, and `runTest` would wait for it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanStatusViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeTest
    fun setUp() {
        setUpMainDispatcher(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        tearDownMainDispatcher()
    }

    @Test
    fun `the screen starts idle and empty`() = scanTest { vm, _ ->
        assertEquals(LibraryScanProgress(), vm.state.value.progress)
    }

    @Test
    fun `a running scan shows its time and counts`() = scanTest { vm, scanner ->
        scanner.pushStatus(scanning(seconds = 12))
        passes(PROGRESS_MILLIS)

        val progress = vm.state.value.progress
        assertEquals(LibraryScanPhase.SCANNING, progress.phase)
        assertEquals(12, progress.elapsedSeconds)
        assertEquals(bookCounts(books = 3, pages = 25), progress.counts)
    }

    @Test
    fun `a failed scan shows why`() = scanTest { vm, scanner ->
        scanner.pushStatus(LibraryScanStatus.Failed(1L, LibraryScanFailure.AtPath("/books/bad")))
        passes(PROGRESS_MILLIS)

        assertEquals(LibraryScanPhase.FAILED, vm.state.value.progress.phase)
        assertEquals(LibraryScanFailure.AtPath("/books/bad"), vm.state.value.progress.failure)
    }

    @Test
    fun `a scan that is cleared leaves the screen idle`() = scanTest { vm, scanner ->
        scanner.pushStatus(complete())
        passes(PROGRESS_MILLIS)
        scanner.clearScan()
        passes(PROGRESS_MILLIS)

        assertEquals(LibraryScanPhase.IDLE, vm.state.value.progress.phase)
    }

    @Test
    fun `the current file shows on the fast tick and the changes on the slow one`() = scanTest { vm, scanner ->
        scanner.pushStatus(scanning())
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "cooking.pdf"))
        scanner.pushEvent(added("Cooking"))

        passes(PROGRESS_MILLIS)
        assertEquals("cooking.pdf", vm.state.value.progress.currentFile)
        assertTrue(vm.state.value.progress.changes.isEmpty())

        passes(PROGRESS_MILLIS)
        assertEquals(listOf("Cooking"), vm.state.value.progress.changes.map { it.name })
    }

    @Test
    fun `everything that changed within a tick arrives together and in order`() = scanTest { vm, scanner ->
        scanner.pushStatus(scanning())
        repeat(5) { scanner.pushEvent(added("Book $it")) }
        assertTrue(vm.state.value.progress.changes.isEmpty(), "nothing shows before the tick")

        passes(CHANGES_MILLIS)

        assertEquals(List(5) { "Book $it" }, vm.state.value.progress.changes.map { it.name })
    }

    @Test
    fun `a new scan drops the previous one's file and changes at once`() = scanTest { vm, scanner ->
        scanner.pushStatus(scanning())
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "old.pdf"))
        scanner.pushEvent(added("Old"))
        passes(CHANGES_MILLIS)
        scanner.pushStatus(complete())
        passes(CHANGES_MILLIS)
        assertEquals(1, vm.state.value.progress.changes.size, "a finished scan keeps its changes")

        scanner.pushStatus(scanning(seconds = 0, scanId = 2L))
        passes(PROGRESS_MILLIS)

        assertNull(vm.state.value.progress.currentFile)
        assertTrue(vm.state.value.progress.changes.isEmpty())
    }

    @Test
    fun `a new scan with as many changes replaces the previous one's`() = scanTest { vm, scanner ->
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Old"))
        passes(CHANGES_MILLIS)
        scanner.pushStatus(complete())
        passes(CHANGES_MILLIS)

        scanner.pushStatus(scanning(seconds = 0, scanId = 2L))
        scanner.pushEvent(added("New", scanId = 2L))
        passes(PROGRESS_MILLIS)
        assertTrue(vm.state.value.progress.changes.isEmpty(), "the old ones go at once")

        passes(PROGRESS_MILLIS)
        assertEquals(listOf("New"), vm.state.value.progress.changes.map { it.name })
    }

    @Test
    fun `a failure in mid-scan leaves the changes on screen`() = scanTest { vm, scanner ->
        scanner.pushStatus(scanning())
        scanner.pushEvent(added("Kept"))
        passes(CHANGES_MILLIS)

        scanner.pushStatus(LibraryScanStatus.Failed(1L, LibraryScanFailure.AtPath("bad.pdf")))
        passes(PROGRESS_MILLIS)
        scanner.pushStatus(scanning(seconds = 2))
        passes(PROGRESS_MILLIS)

        assertEquals(LibraryScanPhase.SCANNING, vm.state.value.progress.phase)
        assertEquals(listOf("Kept"), vm.state.value.progress.changes.map { it.name })
    }

    @Test
    fun `tapping a change asks for its entry`() = scanTest { vm, _ ->
        val event = async(start = CoroutineStart.UNDISPATCHED) { vm.uiEvents.first() }

        vm.sendAction(ScanStatusAction.EntryClicked(42L))

        assertEquals(LibraryScreenEvent.OpenEntry(42L), event.await())
    }

    private fun TestScope.passes(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    private fun scanTest(block: suspend TestScope.(ScanStatusViewModel, FakeLibraryScanner) -> Unit) =
        runTest(dispatcher) {
            val scanner = FakeLibraryScanner()
            val vm = ScanStatusViewModel(FakeStringProvider.ids(), scanner)
            try {
                block(vm, scanner)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    private companion object {
        const val PROGRESS_MILLIS = 500L
        const val CHANGES_MILLIS = 1_000L
    }
}
