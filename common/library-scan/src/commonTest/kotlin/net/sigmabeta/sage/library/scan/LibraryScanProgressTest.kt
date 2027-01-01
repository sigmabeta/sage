package net.sigmabeta.sage.library.scan

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.ui.SageStringId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a surface sees of a scan, through [progress]: the only way the shared card learns about one. */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryScanProgressTest {
    private enum class CountId : SageStringId { BOOKS, PAGES }

    private val counts = listOf(LibraryScanCount(CountId.BOOKS, 3), LibraryScanCount(CountId.PAGES, 240))

    @Test
    fun an_idle_scanner_gives_idle_progress() = progressTest { _, seen ->
        assertEquals(listOf(LibraryScanProgress()), seen)
        assertEquals(LibraryScanPhase.IDLE, seen.last().phase)
    }

    @Test
    fun scanning_carries_the_folder_the_file_the_changes_and_the_apps_own_counts() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Scanning(1L, elapsedSeconds = 7, counts = counts))
        scanner.pushEvent(LibraryScanEvent.FolderStarted(1L, "Atlases"))
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Asia")))

        val progress = seen.last()
        assertEquals(LibraryScanPhase.SCANNING, progress.phase)
        assertEquals(7, progress.elapsedSeconds)
        assertEquals(counts, progress.counts)
        assertEquals("Atlases", progress.currentFolder)
        assertEquals("europe.pdf", progress.currentFile)
        assertEquals(listOf("Europe", "Asia"), progress.changes.map { it.name }, "oldest first")
    }

    @Test
    fun a_finished_scan_keeps_its_changes_and_takes_the_final_counts() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Scanning(scanId = 1L))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Complete(1L, elapsedSeconds = 60, counts = counts))

        val progress = seen.last()
        assertEquals(LibraryScanPhase.COMPLETE, progress.phase)
        assertEquals(60, progress.elapsedSeconds)
        assertEquals(counts, progress.counts)
        assertEquals(listOf("Europe"), progress.changes.map { it.name })
    }

    @Test
    fun a_failed_scan_says_why_and_the_next_one_forgets_it() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Failed(1L, LibraryScanFailure.AtPath("Atlases/broken.pdf")))
        assertEquals(LibraryScanPhase.FAILED, seen.last().phase)
        assertEquals(LibraryScanFailure.AtPath("Atlases/broken.pdf"), seen.last().failure)

        scanner.pushStatus(LibraryScanStatus.Scanning(scanId = 2L))
        assertNull(seen.last().failure)
    }

    @Test
    fun a_new_scan_drops_the_previous_ones_folder_file_and_changes() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Scanning(scanId = 1L))
        scanner.pushEvent(LibraryScanEvent.FolderStarted(1L, "Atlases"))
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Complete(1L, elapsedSeconds = 1))

        scanner.pushStatus(LibraryScanStatus.Scanning(scanId = 2L))

        val progress = seen.last()
        assertNull(progress.currentFolder)
        assertNull(progress.currentFile)
        assertTrue(progress.changes.isEmpty())
    }

    @Test
    fun an_update_of_a_running_scan_keeps_what_it_found_so_far() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Scanning(1L, elapsedSeconds = 1))
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Scanning(1L, elapsedSeconds = 2))

        assertEquals("europe.pdf", seen.last().currentFile)
        assertEquals(1, seen.last().changes.size)
    }

    @Test
    fun a_failure_in_mid_scan_keeps_what_the_scan_found() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Scanning(1L, elapsedSeconds = 1))
        scanner.pushEvent(LibraryScanEvent.FileStarted(1L, "europe.pdf"))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Failed(1L, LibraryScanFailure.AtPath("broken.pdf")))
        scanner.pushStatus(LibraryScanStatus.Scanning(1L, elapsedSeconds = 2))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Asia")))

        val progress = seen.last()
        assertEquals(LibraryScanPhase.SCANNING, progress.phase)
        assertEquals("europe.pdf", progress.currentFile)
        assertEquals(listOf("Europe", "Asia"), progress.changes.map { it.name })
        assertNull(progress.failure)
    }

    @Test
    fun a_second_scan_nobody_saw_running_has_its_own_changes_only() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Scanning(scanId = 1L))
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Complete(1L, elapsedSeconds = 9))

        scanner.pushEvent(LibraryScanEvent.Changed(2L, added("Asia")))
        scanner.pushStatus(LibraryScanStatus.Complete(2L, elapsedSeconds = 1))

        assertEquals(LibraryScanPhase.COMPLETE, seen.last().phase)
        assertEquals(1, seen.last().elapsedSeconds)
        assertEquals(listOf("Asia"), seen.last().changes.map { it.name })
    }

    @Test
    fun a_second_scan_that_changed_nothing_shows_nothing_of_the_first() = progressTest { scanner, seen ->
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Complete(1L, elapsedSeconds = 9))

        scanner.pushStatus(LibraryScanStatus.Complete(2L, elapsedSeconds = 1))

        assertTrue(seen.last().changes.isEmpty())
    }

    @Test
    fun what_an_earlier_scan_reports_late_is_ignored() = progressTest { scanner, seen ->
        scanner.pushStatus(LibraryScanStatus.Scanning(scanId = 2L))
        scanner.pushEvent(LibraryScanEvent.Changed(2L, added("Asia")))

        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Complete(1L, elapsedSeconds = 9))

        assertEquals(LibraryScanPhase.SCANNING, seen.last().phase)
        assertEquals(listOf("Asia"), seen.last().changes.map { it.name })
    }

    @Test
    fun a_refresh_interval_limits_the_emissions_but_loses_no_change() = runTest(UnconfinedTestDispatcher()) {
        val scanner = FakeLibraryScanner(LibraryScanStatus.Scanning(scanId = 1L))
        val seen = mutableListOf<LibraryScanProgress>()
        backgroundScope.launch { scanner.progress(refreshMillis = 500).collect(seen::add) }

        repeat(20) { scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Book $it"))) }
        assertTrue(seen.isEmpty(), "nothing before the interval has passed")

        advanceTimeBy(500)
        runCurrent()
        assertEquals(20, seen.single().changes.size)

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, seen.size, "a quiet scan emits nothing new")
    }

    @Test
    fun a_collector_that_comes_late_hears_what_the_scan_changed_so_far() = progressTest { scanner, _ ->
        scanner.pushEvent(LibraryScanEvent.Changed(1L, added("Europe")))
        scanner.pushStatus(LibraryScanStatus.Complete(1L, elapsedSeconds = 9))
        scanner.pushStatus(LibraryScanStatus.Scanning(scanId = 2L))
        scanner.pushEvent(LibraryScanEvent.Changed(2L, added("Asia")))
        scanner.pushEvent(LibraryScanEvent.Changed(2L, added("Africa")))

        val late = mutableListOf<LibraryScanProgress>()
        backgroundScope.launch { scanner.progress(refreshMillis = 0).toList(late) }

        assertEquals(listOf("Asia", "Africa"), late.last().changes.map { it.name })
    }

    private fun added(name: String) = LibraryScanChange(LibraryScanChangeKind.ADDED, name)

    private fun progressTest(block: suspend TestScope.(FakeLibraryScanner, List<LibraryScanProgress>) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val scanner = FakeLibraryScanner()
            val seen = mutableListOf<LibraryScanProgress>()
            backgroundScope.launch { scanner.progress(refreshMillis = 0).toList(seen) }
            block(scanner, seen)
        }
}
