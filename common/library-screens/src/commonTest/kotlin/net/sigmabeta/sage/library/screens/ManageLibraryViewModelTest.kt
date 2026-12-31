package net.sigmabeta.sage.library.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.components.EmptyStateListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.testing.FakeLibraryFolderSource
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.testing.setUpMainDispatcher
import net.sigmabeta.sage.testing.tearDownMainDispatcher
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageLibraryStringId
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The folder list follows the library, and each action reaches the library or the app's shell. */
class ManageLibraryViewModelTest {

    @BeforeTest
    fun setUp() {
        setUpMainDispatcher()
    }

    @AfterTest
    fun tearDown() {
        tearDownMainDispatcher()
    }

    @Test
    fun `the screen lists the library's folders`() = runTest {
        val vm = newViewModel(FakeLibraryFolderSource(initial = listOf(atlases, novels)))

        val rows = vm.state.first { it.folders.size == 2 }
            .toListItems(FakeStringProvider.ids())
            .filterIsInstance<NameCaptionListModel>()

        assertEquals(listOf("Atlases", "/books/Unnamed"), rows.map { it.name }, "the path stands in for a missing name")
        assertEquals(listOf("/books/Atlases", "/books/Unnamed"), rows.map { it.caption })
    }

    @Test
    fun `a folder added elsewhere shows up`() = runTest {
        val source = FakeLibraryFolderSource()
        val vm = newViewModel(source)
        assertTrue(vm.state.value.folders.isEmpty())

        source.setLocations(listOf(atlases))

        assertEquals(listOf(atlases), vm.state.first { it.folders.isNotEmpty() }.folders)
    }

    @Test
    fun `a library without folders shows the app's icon over the empty text`() {
        val empty = ManageLibraryState(emptyIcon = Icon.MusicNote)
            .toListItems(FakeStringProvider.ids())
            .filterIsInstance<EmptyStateListModel>()
            .single()

        assertEquals(Icon.MusicNote, empty.icon)
        assertEquals(SageLibraryStringId.MANAGE_LIBRARY_EMPTY.toString(), empty.explanation)
    }

    @Test
    fun `AddFolderClicked asks for the folder picker`() = runTest {
        val event = collectAndDispatch(newViewModel(), ManageLibraryAction.AddFolderClicked)

        assertEquals(LibraryScreenEvent.OpenFolderPicker, event)
    }

    @Test
    fun `FolderClicked removes the folder and says so`() = runTest {
        val source = FakeLibraryFolderSource(initial = listOf(atlases))
        val removed = mutableListOf<String>()
        val vm = object : ManageLibraryViewModel(FakeStringProvider.ids(), source) {
            override fun onFolderRemoved(identifier: String) {
                removed += identifier
            }
        }

        val event = collectAndDispatch(vm, ManageLibraryAction.FolderClicked("/books/Atlases"))

        assertEquals(listOf("/books/Atlases"), source.removedLocations)
        assertEquals(listOf("/books/Atlases"), removed, "a subclass hears of it, to report it")
        assertTrue(event is SageEvent.ShowSnackbar)
        assertEquals(SageLibraryStringId.MANAGE_LIBRARY_SNACKBAR_FOLDER_REMOVED.toString(), event.message)
    }

    private val atlases = LibraryLocationInfo("/books/Atlases", "Atlases")
    private val novels = LibraryLocationInfo("/books/Unnamed", null)

    private fun newViewModel(source: FakeLibraryFolderSource = FakeLibraryFolderSource()) =
        ManageLibraryViewModel(FakeStringProvider.ids(), source)

    /** Subscribe to events first, dispatch the action, await the resulting event. */
    private suspend fun CoroutineScope.collectAndDispatch(
        vm: ManageLibraryViewModel,
        action: ManageLibraryAction,
    ): SageEvent = async(start = CoroutineStart.UNDISPATCHED) { vm.uiEvents.first() }
        .also { vm.sendAction(action) }
        .await()
}
