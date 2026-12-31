package net.sigmabeta.sage.library.screens

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.library.LocalLibraryFolderSource
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.testing.setUpMainDispatcher
import net.sigmabeta.sage.testing.single
import net.sigmabeta.sage.testing.tearDownMainDispatcher
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The open folder can go, as when its card is pulled out, before the user adds it. */
@OptIn(ExperimentalCoroutinesApi::class)
class FolderPickerVanishedFolderTest {
    private val files = FakeFileSystem().apply { createDirectories("/books/Atlases".toPath()) }
    private val source = LocalLibraryFolderSource(files, "/data/locations.txt".toPath())
    private val scanner = FakeLibraryScanner()

    @BeforeTest
    fun setUp() {
        setUpMainDispatcher()
    }

    @AfterTest
    fun tearDown() {
        tearDownMainDispatcher()
    }

    @Test
    fun `adding a folder that has gone shows it as unreadable and adds nothing`() = runTest {
        val vm = openPicker()
        val events = mutableListOf<SageEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiEvents.collect(events::add) }
        files.delete("/books/Atlases".toPath())

        vm.sendAction(FolderPickerAction.AddThisFolderClicked("/books/Atlases"))

        val state = vm.state.first { !it.readable }
        assertEquals("/books/Atlases", state.currentPath)
        assertEquals("/books", state.parentPath, "the user can still go up")
        assertTrue(source.locations.value.isEmpty())
        assertFalse(files.exists("/data/locations.txt".toPath()))
        assertEquals(0, scanner.startCount)
        assertTrue(events.isEmpty(), "it stays on the picker")
    }

    @Test
    fun `adding a folder that a file has replaced does the same`() = runTest {
        val vm = openPicker()
        files.delete("/books/Atlases".toPath())
        files.write("/books/Atlases".toPath()) { writeUtf8("not a folder") }

        vm.sendAction(FolderPickerAction.AddThisFolderClicked("/books/Atlases"))

        assertFalse(vm.state.first { !it.readable }.readable)
        assertTrue(source.locations.value.isEmpty())
        assertEquals(0, scanner.startCount)
    }

    private suspend fun openPicker(): FolderPickerViewModel {
        val vm = FolderPickerViewModel(
            stringProvider = FakeStringProvider.ids(),
            folderSource = source,
            scanner = scanner,
            folderLister = OkioFolderLister(files),
            dispatchers = SageDispatchers.single(),
            defaultPath = "/books/Atlases",
        )
        vm.state.first { it.currentPath == "/books/Atlases" }
        return vm
    }
}
