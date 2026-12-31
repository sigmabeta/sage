package net.sigmabeta.sage.ui.library.preview

import net.sigmabeta.sage.testing.screenshot.ScreenshotTest
import org.junit.Test

class LibraryScreenshots : ScreenshotTest() {
    @Test
    fun folderPicker() = snapshot { FolderPicker(widthClass = widthClass) }

    @Test
    fun folderPickerEmpty() = snapshot { FolderPickerEmpty(widthClass = widthClass) }

    @Test
    fun folderPickerUnreadable() = snapshot { FolderPickerUnreadable(widthClass = widthClass) }

    @Test
    fun folderPickerVolumes() = snapshot { FolderPickerVolumes(widthClass = widthClass) }

    @Test
    fun manageLibrary() = snapshot { ManageLibrary(widthClass = widthClass) }

    @Test
    fun manageLibraryEmpty() = snapshot { ManageLibraryEmpty(widthClass = widthClass) }

    @Test
    fun storageAccess() = snapshot { StorageAccess() }
}
