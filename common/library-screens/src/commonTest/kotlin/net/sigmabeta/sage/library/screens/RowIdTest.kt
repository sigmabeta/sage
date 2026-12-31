package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.testing.FakeStringProvider
import kotlin.test.Test
import kotlin.test.assertEquals

/** `Aa` and `BB` have the same `hashCode`. Two rows with one id would replace the whole screen with an error. */
class RowIdTest {
    @Test
    fun `sibling folders with the same hash code are separate rows in the picker`() {
        val state = FolderPickerState(currentPath = "/books", entries = listOf(entry("/books/Aa"), entry("/books/BB")))

        assertRowsShown(state, "/books/Aa", "/books/BB")
    }

    @Test
    fun `volumes with the same hash code are separate rows in the picker`() {
        val volumes = listOf(StorageVolumeInfo("One", "/storage/Aa"), StorageVolumeInfo("Two", "/storage/BB"))

        assertRowsShown(FolderPickerState(atVolumeList = true, volumes = volumes), "/storage/Aa", "/storage/BB")
    }

    @Test
    fun `folders with the same hash code are separate rows in Manage Library`() {
        val state = ManageLibraryState(folders = listOf(location("/books/Aa"), location("/books/BB")))

        assertRowsShown(state, "/books/Aa", "/books/BB")
    }

    /** The file that keeps the list can be edited by hand. */
    @Test
    fun `a folder listed twice is one row in Manage Library`() {
        val state = ManageLibraryState(folders = listOf(location("/books/Aa"), location("/books/Aa")))

        assertRowsShown(state, "/books/Aa")
    }

    @Test
    fun `a folder keeps its row id when others come and go`() {
        val before = FolderPickerState(currentPath = "/books", entries = listOf(entry("/books/BB")))
        val after = before.copy(entries = listOf(entry("/books/.hidden"), entry("/books/Aa"), entry("/books/BB")))

        assertEquals(before.shown().getValue("/books/BB"), after.shown().getValue("/books/BB"))
    }

    private fun assertRowsShown(state: ListState, vararg paths: String) =
        assertEquals(paths.toSet(), state.shown().keys)

    /** The id of each folder's row on the screen, after the check for duplicate ids. */
    private fun ListState.shown(): Map<String, Long> = toActual(FakeStringProvider.ids()).listItems
        .mapNotNull { row -> row.folder()?.let { it to row.dataId } }
        .toMap()

    private fun ListModel.folder(): String? = when (this) {
        is LabelValueListModel -> (clickAction as? FolderPickerAction.FolderClicked)?.path
        is NameCaptionListModel -> (clickAction as? ManageLibraryAction.FolderClicked)?.identifier
        else -> null
    }

    private fun entry(path: String) = FolderPickerEntry(path.substringAfterLast('/'), path, 0, 0)

    private fun location(path: String) = LibraryLocationInfo(path, path.substringAfterLast('/'))
}
