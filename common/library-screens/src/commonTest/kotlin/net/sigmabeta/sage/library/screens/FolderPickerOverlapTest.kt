package net.sigmabeta.sage.library.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.testing.FakeLibraryFolderSource
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.testing.setUpMainDispatcher
import net.sigmabeta.sage.testing.single
import net.sigmabeta.sage.testing.tearDownMainDispatcher
import net.sigmabeta.sage.ui.SageLibraryStringId
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Add this folder" refuses a location that overlaps the configured roots. Failing here (at the
 * point of the mistake) means the user sees why instead of discovering a failed scan later, and
 * nothing is committed or scanned.
 */
class FolderPickerOverlapTest {

    @BeforeTest
    fun setUp() {
        setUpMainDispatcher()
    }

    @AfterTest
    fun tearDown() {
        tearDownMainDispatcher()
    }

    @Test
    fun `adding a folder nested inside an existing root is refused with a message`() = runTest {
        val source = FakeLibraryFolderSource(
            initial = listOf(LibraryLocationInfo("/books", "Books")),
        )
        val scanner = FakeLibraryScanner()
        val vm = newViewModel(defaultPath = "/books/Atlases", source = source, scanner = scanner)
        vm.state.first { it.currentPath == "/books/Atlases" }

        val event = collectAndDispatch(vm, FolderPickerAction.AddThisFolderClicked("/books/Atlases"))

        assertTrue(event is SageEvent.ShowSnackbar, "the refusal must be visible: $event")
        // The message is a resource, not prose: the id plus the existing root's display name.
        assertEquals("${SageLibraryStringId.FOLDER_PICKER_SNACKBAR_OVERLAP}:Books", event.message)
        assertTrue(source.addedLocations.isEmpty(), "a refused location is never committed")
        assertEquals(0, scanner.startCount, "a refused location does not start a scan")
    }

    @Test
    fun `adding the same folder twice is refused with a message`() = runTest {
        val source = FakeLibraryFolderSource(
            initial = listOf(LibraryLocationInfo("/books", "Books")),
        )
        val scanner = FakeLibraryScanner()
        val vm = newViewModel(defaultPath = "/books", source = source, scanner = scanner)
        vm.state.first { it.currentPath == "/books" }

        val event = collectAndDispatch(vm, FolderPickerAction.AddThisFolderClicked("/books"))

        assertTrue(event is SageEvent.ShowSnackbar, "the duplicate must be visible: $event")
        assertTrue(source.addedLocations.isEmpty())
        assertEquals(0, scanner.startCount)
    }

    @Test
    fun `adding a folder that contains an existing root is refused`() = runTest {
        val source = FakeLibraryFolderSource(
            initial = listOf(LibraryLocationInfo("/books/Atlases", "Atlases")),
        )
        val scanner = FakeLibraryScanner()
        val vm = newViewModel(defaultPath = "/books", source = source, scanner = scanner)
        vm.state.first { it.currentPath == "/books" }

        val event = collectAndDispatch(vm, FolderPickerAction.AddThisFolderClicked("/books"))

        assertTrue(event is SageEvent.ShowSnackbar, "the refusal must be visible: $event")
        assertTrue(source.addedLocations.isEmpty())
        assertEquals(0, scanner.startCount)
    }

    // ---- helpers ----

    private fun newViewModel(
        defaultPath: String,
        source: FakeLibraryFolderSource,
        scanner: FakeLibraryScanner,
    ) = FolderPickerViewModel(
        defaultPath = defaultPath,
        folderLister = EmptyFolderLister,
        dispatchers = SageDispatchers.single(),
        storageVolumes = { emptyList() },
        folderSource = source,
        scanner = scanner,
        stringProvider = FakeStringProvider.prefixed(),
    )

    private suspend fun CoroutineScope.collectAndDispatch(
        vm: FolderPickerViewModel,
        action: FolderPickerAction,
    ): SageEvent = async(start = CoroutineStart.UNDISPATCHED) { vm.uiEvents.first() }
        .also { vm.sendAction(action) }
        .await()

    private object EmptyFolderLister : FolderLister {
        override fun list(path: String, showHidden: Boolean): FolderListing =
            FolderListing(emptyList(), 0)
    }
}
