package net.sigmabeta.sage.ui.library

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.scan.LibraryScanCount
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.screens.FolderPickerViewModel
import net.sigmabeta.sage.library.screens.ManageLibraryViewModel
import net.sigmabeta.sage.library.screens.OkioFolderLister
import net.sigmabeta.sage.library.screens.ScanStatusAction
import net.sigmabeta.sage.library.screens.ScanStatusState
import net.sigmabeta.sage.testing.FakeLibraryFolderSource
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.testing.setUpMainDispatcher
import net.sigmabeta.sage.testing.single
import net.sigmabeta.sage.testing.tearDownMainDispatcher
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The library screens as a user drives them, over a fake library, scan and file system. */
@OptIn(ExperimentalTestApi::class)
class LibraryScreensTest {
    @BeforeTest
    fun setUp() {
        setUpMainDispatcher()
    }

    @AfterTest
    fun tearDown() {
        tearDownMainDispatcher()
    }

    @Test
    fun opensAFolderAndAddsItToTheLibrary() = runComposeUiTest {
        val library = FakeLibraryFolderSource()
        val scanner = FakeLibraryScanner()
        val picker = picker(library, scanner)
        setContent { LibraryScreen(picker) }

        onNodeWithText("Cancel and exit").assertIsDisplayed()
        onNodeWithText("Atlases").performClick()
        onNodeWithText("Europe").assertIsDisplayed()
        onNodeWithText("Add this folder").performClick()

        assertEquals(listOf("/books/Atlases"), library.addedLocations)
        assertEquals(1, scanner.startCount)
    }

    @Test
    fun goesUpAFolderAndShowsHiddenOnes() = runComposeUiTest {
        val picker = picker(FakeLibraryFolderSource(), FakeLibraryScanner())
        setContent { LibraryScreen(picker) }

        onNodeWithText("Atlases").performClick()
        onNodeWithText("Go up a folder").performClick()
        onNodeWithText(".private").assertDoesNotExist()
        onNodeWithText("Show hidden folders").performClick()

        onNodeWithText(".private").assertIsDisplayed()
        onNodeWithText("Hide hidden folders").assertIsDisplayed()
    }

    @Test
    fun removesAFolderFromTheLibrary() = runComposeUiTest {
        val library = FakeLibraryFolderSource(initial = listOf(LibraryLocationInfo("/books/Atlases", "Atlases")))
        val manage = ManageLibraryViewModel(bookStrings, library)
        setContent { LibraryScreen(manage) }
        onNodeWithText("Add folder to library").assertIsDisplayed()

        onNodeWithText("Atlases").performClick()

        assertEquals(listOf("/books/Atlases"), library.removedLocations)
    }

    @Test
    fun invitesTheUserToAddAFirstFolder() = runComposeUiTest {
        val manage = ManageLibraryViewModel(bookStrings, FakeLibraryFolderSource())
        setContent { LibraryScreen(manage) }

        onNodeWithText("No folders in your library. Add one to get started.").assertIsDisplayed()
    }

    @Test
    fun saysThatNoScanIsRunning() = runComposeUiTest {
        setContent { LibraryScreen(ScanStatusState()) { } }

        onNodeWithText("No scan in progress.").assertIsDisplayed()
    }

    @Test
    fun showsAScanAndOpensWhatItAdded() = runComposeUiTest {
        val sent = mutableListOf<SageAction>()
        val progress = LibraryScanProgress(
            phase = LibraryScanPhase.SCANNING,
            counts = listOf(LibraryScanCount(BookStringId.BOOKS_FOUND, 3)),
            currentFile = "europe.pdf",
            changes = persistentListOf(LibraryScanChange(LibraryScanChangeKind.ADDED, "Europe", entryId = 9L)),
        )
        setContent { LibraryScreen(ScanStatusState(progress)) { sent += it } }

        onNodeWithText("Books found").assertIsDisplayed()
        onNodeWithText("europe.pdf").assertIsDisplayed()
        onNodeWithText("Europe").performClick()

        assertEquals<List<SageAction>>(
            listOf(ScanStatusAction.EntryClicked(9L)),
            sent.filterIsInstance<ScanStatusAction>(),
        )
    }

    private fun picker(library: FakeLibraryFolderSource, scanner: FakeLibraryScanner): FolderPickerViewModel {
        val files = FakeFileSystem()
        listOf("/books/Atlases/Europe", "/books/.private").forEach { files.createDirectories(it.toPath()) }
        return FolderPickerViewModel(
            stringProvider = bookStrings,
            folderSource = library,
            scanner = scanner,
            folderLister = OkioFolderLister(files),
            dispatchers = SageDispatchers.single(),
            defaultPath = "/books",
        )
    }
}
