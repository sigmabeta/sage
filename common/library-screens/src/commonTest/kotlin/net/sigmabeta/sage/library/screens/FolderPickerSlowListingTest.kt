package net.sigmabeta.sage.library.screens

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.testing.FakeLibraryFolderSource
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.testing.setUpMainDispatcher
import net.sigmabeta.sage.testing.tearDownMainDispatcher
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A folder on a slow card takes a while to list. The disk dispatcher here runs only when a test lets it, and [during]
 * is what the user does in the middle of a listing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FolderPickerSlowListingTest {
    private val main = UnconfinedTestDispatcher()
    private val disk = StandardTestDispatcher(main.scheduler)
    private val source = FakeLibraryFolderSource()
    private val scanner = FakeLibraryScanner()
    private val listed = mutableListOf<String>()
    private val shown = mutableListOf<String?>()
    private var during: Pair<String, () -> Unit>? = null

    @BeforeTest
    fun setUp() {
        setUpMainDispatcher(main)
    }

    @AfterTest
    fun tearDown() {
        tearDownMainDispatcher()
    }

    @Test
    fun `the first folder is listed on the disk dispatcher and placeholders show until then`() = runTest(main) {
        val vm = picker()

        assertTrue(listed.isEmpty(), "nothing is listed on the main thread")
        val rows = vm.state.value.toListItems(FakeStringProvider.ids())
        assertTrue(rows.isNotEmpty() && rows.all { it is LoadingItemListModel })

        runCurrent()
        assertEquals("/books", vm.state.value.currentPath)
    }

    @Test
    fun `the open folder stays on screen until the next one is ready`() = openedTest { vm ->
        vm.sendAction(FolderPickerAction.FolderClicked("/books/Slow"))

        assertEquals("/books", vm.state.value.currentPath)
        runCurrent()
        assertEquals("/books/Slow", vm.state.value.currentPath)
    }

    @Test
    fun `a slow listing does not replace a newer one`() = openedTest { vm ->
        during = "/books/Slow" to { vm.sendAction(FolderPickerAction.FolderClicked("/books/Quick")) }

        vm.sendAction(FolderPickerAction.FolderClicked("/books/Slow"))
        runCurrent()

        assertEquals(listOf("/books", "/books/Slow", "/books/Quick"), listed)
        assertEquals(listOf(null, "/books", "/books/Quick"), shown.distinct(), "the slow one is never shown")
    }

    @Test
    fun `a tap on up while a folder is opening goes up from the folder on screen`() = openedTest { vm ->
        during = "/books/Slow" to { vm.sendAction(FolderPickerAction.NavigateUpClicked("/")) }

        vm.sendAction(FolderPickerAction.FolderClicked("/books/Slow"))
        runCurrent()

        assertEquals("/", vm.state.value.currentPath)
    }

    @Test
    fun `no folder is added while another is opening`() = openedTest { vm ->
        during = "/books/Slow" to { vm.sendAction(FolderPickerAction.AddThisFolderClicked("/books")) }

        vm.sendAction(FolderPickerAction.FolderClicked("/books/Slow"))
        runCurrent()

        assertEquals("/books/Slow", vm.state.value.currentPath)
        assertTrue(source.addedLocations.isEmpty())
        assertEquals(0, scanner.startCount)
    }

    /** The rows are drawn a moment after the state changes, so a tap can come from the folder before. */
    @Test
    fun `a tap meant for the previous folder does not add the one that has just opened`() = openedTest { vm ->
        vm.sendAction(FolderPickerAction.FolderClicked("/books/Quick"))
        runCurrent()

        vm.sendAction(FolderPickerAction.AddThisFolderClicked("/books"))

        assertTrue(source.addedLocations.isEmpty())
    }

    @Test
    fun `hidden folders stay on when the user moves on before they are listed`() = openedTest { vm ->
        during = "/books" to { vm.sendAction(FolderPickerAction.FolderClicked("/books/Quick")) }

        vm.sendAction(FolderPickerAction.ToggleHiddenClicked("/books", showHidden = true))
        runCurrent()

        assertEquals("/books/Quick", vm.state.value.currentPath)
        assertTrue(vm.state.value.showHidden)
    }

    @Test
    fun `going to the volumes leaves a slow listing behind`() = runTest(main) {
        val volumes = listOf(StorageVolumeInfo("Internal", "/books"), StorageVolumeInfo("SD card", "/card"))
        val vm = picker(volumes)
        vm.sendAction(FolderPickerAction.FolderClicked("/books"))
        runCurrent()
        during = "/books/Slow" to { vm.sendAction(FolderPickerAction.NavigateUpClicked(parentPath = null)) }

        vm.sendAction(FolderPickerAction.FolderClicked("/books/Slow"))
        runCurrent()

        assertTrue(vm.state.value.atVolumeList)
    }

    private fun openedTest(block: suspend TestScope.(FolderPickerViewModel) -> Unit) = runTest(main) {
        val vm = picker()
        backgroundScope.launch(main) { vm.state.collect { shown += it.currentPath } }
        runCurrent()
        block(vm)
    }

    private fun picker(volumes: List<StorageVolumeInfo> = emptyList()) = FolderPickerViewModel(
        stringProvider = FakeStringProvider.ids(),
        folderSource = source,
        scanner = scanner,
        folderLister = lister,
        dispatchers = SageDispatchers(computation = main, disk = disk, network = disk, main = main),
        storageVolumes = { volumes },
        defaultPath = "/books",
    )

    private val lister = object : FolderLister {
        override fun list(path: String, showHidden: Boolean): FolderListing {
            listed += path
            during?.takeIf { it.first == path }?.let {
                during = null
                it.second()
            }
            return FolderListing(emptyList(), 0, parentPath = "/")
        }
    }
}
