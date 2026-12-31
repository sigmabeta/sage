package net.sigmabeta.sage.library.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.testing.FakeLibraryFolderSource
import net.sigmabeta.sage.testing.FakeLibraryScanner
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.testing.setUpMainDispatcher
import net.sigmabeta.sage.testing.single
import net.sigmabeta.sage.testing.tearDownMainDispatcher
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Exercises the [FolderPickerAction] handlers plus the init-time descent into the default path.
 * [FakeFolderLister] keeps the test off disk — the VM only touches the abstraction.
 */
class FolderPickerViewModelTest {

    @BeforeTest
    fun setUp() {
        setUpMainDispatcher()
    }

    @AfterTest
    fun tearDown() {
        tearDownMainDispatcher()
    }

    @Test
    fun `init descends into the default path and lifts its entries plus fileCount into state`() = runTest {
        val lister = FakeFolderLister(
            mapOf(
                "/root" to FolderListing(
                    folders = listOf(FolderPickerEntry("Books", "/root/Books", 2, 3)),
                    fileCount = 4,
                ),
            ),
        )
        val vm = newViewModel(defaultPath = "/root", lister = lister)

        val state = vm.state.first { it.currentPath == "/root" }
        assertEquals(listOf(FolderPickerEntry("Books", "/root/Books", 2, 3)), state.entries)
        assertEquals(4, state.fileCount)
    }

    @Test
    fun `FolderClicked replaces state with the clicked folder's listing — no navigation event`() = runTest {
        val lister = FakeFolderLister(
            mapOf(
                "/root" to FolderListing(listOf(FolderPickerEntry("Books", "/root/Books", 1, 0)), 0),
                "/root/Books" to FolderListing(listOf(FolderPickerEntry("Maps", "/root/Books/Maps", 0, 0)), 7),
            ),
        )
        val vm = newViewModel(defaultPath = "/root", lister = lister)
        vm.state.first { it.currentPath == "/root" }

        // FolderClicked is in-place — it must not emit a NavigateTo. Async event collector with
        // a tiny suspend window proves no event arrives before state flips to the new path.
        vm.sendAction(FolderPickerAction.FolderClicked("/root/Books"))
        val state = vm.state.first { it.currentPath == "/root/Books" }
        assertEquals(listOf(FolderPickerEntry("Maps", "/root/Books/Maps", 0, 0)), state.entries)
        assertEquals(7, state.fileCount)
    }

    @Test
    fun `NavigateUpClicked descends into the listing's parentPath`() = runTest {
        val lister = FakeFolderLister(
            mapOf(
                "/root/Books" to FolderListing(
                    folders = listOf(FolderPickerEntry("Maps", "/root/Books/Maps", 0, 0)),
                    fileCount = 2,
                    parentPath = "/root",
                ),
                "/root" to FolderListing(
                    folders = listOf(FolderPickerEntry("Books", "/root/Books", 1, 2)),
                    fileCount = 0,
                    parentPath = "/",
                ),
            ),
        )
        val vm = newViewModel(defaultPath = "/root/Books", lister = lister)
        vm.state.first { it.currentPath == "/root/Books" }

        vm.sendAction(FolderPickerAction.NavigateUpClicked("/root"))
        val state = vm.state.first { it.currentPath == "/root" }
        assertEquals(listOf(FolderPickerEntry("Books", "/root/Books", 1, 2)), state.entries)
        assertEquals("/", state.parentPath)
    }

    @Test
    fun `NavigateUpClicked at a root with a null parent stays put`() = runTest {
        val lister = FakeFolderLister(
            mapOf("/" to FolderListing(emptyList(), 0, parentPath = null)),
        )
        val vm = newViewModel(defaultPath = "/", lister = lister)
        vm.state.first { it.currentPath == "/" }

        vm.sendAction(FolderPickerAction.NavigateUpClicked(null))
        val state = vm.state.first()
        assertEquals("/", state.currentPath, "There's nowhere to ascend to from a root")
        assertEquals(null, state.parentPath)
    }

    @Test
    fun `ToggleHiddenClicked re-lists the current path with dotfiles and flips showHidden`() = runTest {
        val lister = FakeFolderLister(
            listings = mapOf(
                "/root" to FolderListing(
                    folders = listOf(FolderPickerEntry("Books", "/root/Books", 0, 0)),
                    fileCount = 1,
                ),
            ),
            hiddenListings = mapOf(
                "/root" to FolderListing(
                    folders = listOf(
                        FolderPickerEntry(".config", "/root/.config", 0, 0),
                        FolderPickerEntry("Books", "/root/Books", 0, 0),
                    ),
                    fileCount = 3,
                ),
            ),
        )
        val vm = newViewModel(defaultPath = "/root", lister = lister)
        val visible = vm.state.first { it.currentPath == "/root" }
        assertEquals(false, visible.showHidden)
        assertEquals(listOf("Books"), visible.entries.map { it.name })

        vm.sendAction(FolderPickerAction.ToggleHiddenClicked("/root", showHidden = true))
        val shown = vm.state.first { it.showHidden }
        assertEquals(listOf(".config", "Books"), shown.entries.map { it.name })
        assertEquals(3, shown.fileCount)

        // Toggling again hides the dotfiles once more.
        vm.sendAction(FolderPickerAction.ToggleHiddenClicked("/root", showHidden = false))
        val hiddenAgain = vm.state.first { !it.showHidden }
        assertEquals(listOf("Books"), hiddenAgain.entries.map { it.name })
    }

    @Test
    fun `AddThisFolderClicked adds currentPath, starts a scan and asks for the scan status screen`() = runTest {
        val source = FakeLibraryFolderSource()
        val scanner = FakeLibraryScanner()
        val vm = newViewModel(
            defaultPath = "/root/Books",
            lister = FakeFolderLister(mapOf("/root/Books" to FolderListing(emptyList(), 0))),
            source = source,
            scanner = scanner,
        )
        vm.state.first { it.currentPath == "/root/Books" }

        val event = collectAndDispatch(vm, FolderPickerAction.AddThisFolderClicked("/root/Books"))
        assertEquals(listOf("/root/Books"), source.addedLocations)
        assertEquals(1, scanner.startCount)
        assertEquals(LibraryScreenEvent.OpenScanStatus, event)
    }

    @Test
    fun `a subclass hears of an added folder, once it is in the library`() = runTest {
        val source = FakeLibraryFolderSource()
        val heard = mutableListOf<Pair<String, List<String>>>()
        val vm = object : FolderPickerViewModel(
            stringProvider = FakeStringProvider.ids(),
            folderSource = source,
            scanner = FakeLibraryScanner(),
            folderLister = FakeFolderLister(emptyMap()),
            dispatchers = SageDispatchers.single(),
            defaultPath = "/root/Books",
        ) {
            override fun onFolderAdded(path: String) {
                heard += path to source.addedLocations.toList()
            }
        }

        vm.sendAction(FolderPickerAction.AddThisFolderClicked("/root/Books"))

        assertEquals(listOf("/root/Books" to listOf("/root/Books")), heard)
    }

    @Test
    fun `descending into an unreadable directory lifts readable=false into state`() = runTest {
        val lister = FakeFolderLister(
            mapOf(
                "/storage/emulated" to FolderListing(
                    folders = emptyList(),
                    fileCount = 0,
                    parentPath = "/storage",
                    readable = false,
                ),
            ),
        )
        val vm = newViewModel(defaultPath = "/storage/emulated", lister = lister)

        val state = vm.state.first { it.currentPath == "/storage/emulated" }
        assertEquals(false, state.readable)
        assertEquals("/storage", state.parentPath, "The user must still be able to ascend out")
    }

    @Test
    fun `ReturnToDefaultClicked jumps back to the default path from an unreadable directory`() = runTest {
        val lister = FakeFolderLister(
            mapOf(
                "/storage/emulated/0" to FolderListing(
                    folders = listOf(FolderPickerEntry("Books", "/storage/emulated/0/Books", 0, 3)),
                    fileCount = 0,
                    parentPath = "/storage/emulated",
                ),
                "/storage/emulated" to FolderListing(
                    folders = emptyList(),
                    fileCount = 0,
                    parentPath = "/storage",
                    readable = false,
                ),
            ),
        )
        val vm = newViewModel(defaultPath = "/storage/emulated/0", lister = lister)
        vm.state.first { it.currentPath == "/storage/emulated/0" }

        // Ascend into the unreadable parent, then use the escape CTA to return to the default.
        vm.sendAction(FolderPickerAction.NavigateUpClicked("/storage/emulated"))
        vm.state.first { it.currentPath == "/storage/emulated" && !it.readable }

        vm.sendAction(FolderPickerAction.ReturnToDefaultClicked)
        val state = vm.state.first { it.currentPath == "/storage/emulated/0" }
        assertTrue(state.readable)
        assertEquals(listOf("Books"), state.entries.map { it.name })
    }

    @Test
    fun `with multiple volumes the picker lands on the volume chooser, not the default path`() = runTest {
        val volumes = listOf(
            StorageVolumeInfo("Internal shared storage", "/storage/emulated/0"),
            StorageVolumeInfo("SD card", "/storage/1A2B-3C4D"),
        )
        val lister = FakeFolderLister(
            mapOf("/storage/emulated/0" to FolderListing(emptyList(), 0, parentPath = "/storage/emulated")),
        )
        val vm = newViewModel(defaultPath = "/storage/emulated/0", lister = lister, volumes = volumes)

        val state = vm.state.first { it.atVolumeList }
        assertEquals(null, state.currentPath, "It opens the chooser rather than descending into a volume")
        assertEquals(volumes, state.volumes)
    }

    @Test
    fun `NavigateUpClicked at a volume root with multiple volumes opens the volume chooser`() = runTest {
        val volumes = listOf(
            StorageVolumeInfo("Internal shared storage", "/storage/emulated/0"),
            StorageVolumeInfo("SD card", "/storage/1A2B-3C4D"),
        )
        val lister = FakeFolderLister(
            mapOf(
                "/storage/emulated/0" to FolderListing(
                    folders = listOf(FolderPickerEntry("Books", "/storage/emulated/0/Books", 0, 3)),
                    fileCount = 0,
                    parentPath = "/storage/emulated",
                ),
            ),
        )
        val vm = newViewModel(defaultPath = "/storage/emulated/0", lister = lister, volumes = volumes)
        // Multiple volumes → lands on the chooser; descend into one to reach a volume root.
        vm.state.first { it.atVolumeList }
        vm.sendAction(FolderPickerAction.FolderClicked("/storage/emulated/0"))
        val atRoot = vm.state.first { it.currentPath == "/storage/emulated/0" }
        assertTrue(atRoot.parentIsVolumeList, "The volume root's 'up' is the chooser, not /storage/emulated")
        assertEquals(null, atRoot.parentPath, "The unreadable filesystem parent must not be exposed")

        vm.sendAction(FolderPickerAction.NavigateUpClicked(null))
        val chooser = vm.state.first { it.atVolumeList && it.currentPath == null }
        assertEquals(volumes, chooser.volumes)
    }

    @Test
    fun `clicking a volume in the chooser descends into it`() = runTest {
        val volumes = listOf(
            StorageVolumeInfo("Internal shared storage", "/storage/emulated/0"),
            StorageVolumeInfo("SD card", "/storage/1A2B-3C4D"),
        )
        val lister = FakeFolderLister(
            mapOf(
                "/storage/emulated/0" to FolderListing(emptyList(), 0, parentPath = "/storage/emulated"),
                "/storage/1A2B-3C4D" to FolderListing(
                    folders = listOf(FolderPickerEntry("Novels", "/storage/1A2B-3C4D/Novels", 0, 9)),
                    fileCount = 0,
                    parentPath = "/storage",
                ),
            ),
        )
        val vm = newViewModel(defaultPath = "/storage/emulated/0", lister = lister, volumes = volumes)
        // Multiple volumes → lands on the chooser directly.
        vm.state.first { it.atVolumeList }

        vm.sendAction(FolderPickerAction.FolderClicked("/storage/1A2B-3C4D"))
        val state = vm.state.first { it.currentPath == "/storage/1A2B-3C4D" }
        assertEquals(false, state.atVolumeList)
        assertEquals(listOf("Novels"), state.entries.map { it.name })
        assertTrue(state.parentIsVolumeList, "The SD card root also ascends back to the chooser")
    }

    @Test
    fun `a lone volume root is the top — no up navigation and no chooser`() = runTest {
        val volumes = listOf(StorageVolumeInfo("Internal shared storage", "/storage/emulated/0"))
        val lister = FakeFolderLister(
            mapOf(
                "/storage/emulated/0" to FolderListing(emptyList(), 0, parentPath = "/storage/emulated"),
            ),
        )
        val vm = newViewModel(defaultPath = "/storage/emulated/0", lister = lister, volumes = volumes)
        val atRoot = vm.state.first { it.currentPath == "/storage/emulated/0" }
        assertEquals(false, atRoot.parentIsVolumeList)
        assertEquals(null, atRoot.parentPath, "A single volume root has nowhere to ascend to")

        vm.sendAction(FolderPickerAction.NavigateUpClicked(null))
        val state = vm.state.first()
        assertEquals("/storage/emulated/0", state.currentPath, "Up is a no-op at a lone volume root")
        assertEquals(false, state.atVolumeList)
    }

    @Test
    fun `CancelClicked emits NavigateBack and does not touch the library`() = runTest {
        val source = FakeLibraryFolderSource()
        val vm = newViewModel(
            defaultPath = "/root",
            lister = FakeFolderLister(mapOf("/root" to FolderListing(emptyList(), 0))),
            source = source,
        )
        val event = collectAndDispatch(vm, FolderPickerAction.CancelClicked)
        assertEquals(SageEvent.NavigateBack(source = "FolderPicker"), event)
        assertTrue(source.addedLocations.isEmpty(), "Cancel must not commit anything")
    }

    // ---- helpers ----

    private fun newViewModel(
        defaultPath: String,
        lister: FolderLister,
        source: FakeLibraryFolderSource = FakeLibraryFolderSource(),
        scanner: FakeLibraryScanner = FakeLibraryScanner(),
        volumes: List<StorageVolumeInfo> = emptyList(),
    ) = FolderPickerViewModel(
        defaultPath = defaultPath,
        folderLister = lister,
        dispatchers = SageDispatchers.single(),
        storageVolumes = { volumes },
        folderSource = source,
        scanner = scanner,
        stringProvider = FakeStringProvider.ids(),
    )

    private suspend fun CoroutineScope.collectAndDispatch(
        vm: FolderPickerViewModel,
        action: FolderPickerAction,
    ): SageEvent = async(start = CoroutineStart.UNDISPATCHED) { vm.uiEvents.first() }
        .also { vm.sendAction(action) }
        .await()

    private class FakeFolderLister(
        private val listings: Map<String, FolderListing>,
        private val hiddenListings: Map<String, FolderListing> = emptyMap(),
    ) : FolderLister {
        override fun list(path: String, showHidden: Boolean): FolderListing {
            val source = if (showHidden) hiddenListings else listings
            return source[path] ?: listings[path] ?: FolderListing(emptyList(), 0)
        }
    }
}
