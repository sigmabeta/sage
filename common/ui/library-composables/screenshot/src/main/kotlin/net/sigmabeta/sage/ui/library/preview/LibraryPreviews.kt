package net.sigmabeta.sage.ui.library.preview

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.library.screens.FolderPickerEntry
import net.sigmabeta.sage.library.screens.FolderPickerState
import net.sigmabeta.sage.library.screens.ManageLibraryState
import net.sigmabeta.sage.library.screens.StorageVolumeInfo
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.testing.screenshot.DevicePreviews
import net.sigmabeta.sage.testing.screenshot.ScreenPreview
import net.sigmabeta.sage.ui.library.StorageAccessPrompt

@DevicePreviews
@Composable
internal fun FolderPicker(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(
    state = FolderPickerState(
        currentPath = "/home/user/Books",
        entries = listOf(
            FolderPickerEntry("Atlases", "/home/user/Books/Atlases", childFolderCount = 4, childFileCount = 0),
            FolderPickerEntry("Cookbooks", "/home/user/Books/Cookbooks", childFolderCount = 0, childFileCount = 12),
            FolderPickerEntry("Novels", "/home/user/Books/Novels", childFolderCount = 3, childFileCount = 27),
            FolderPickerEntry("To sort", "/home/user/Books/To sort", childFolderCount = 0, childFileCount = 0),
        ),
        fileCount = 5,
        parentPath = "/home/user",
    ),
    darkTheme = darkTheme,
    widthClass = widthClass,
)

@DevicePreviews
@Composable
internal fun FolderPickerEmpty(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(FolderPickerState(currentPath = "/home/user/Books"), darkTheme, widthClass)

/** A parent of Android's shared storage, which no app may list. */
@DevicePreviews
@Composable
internal fun FolderPickerUnreadable(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(
    state = FolderPickerState(currentPath = "/storage/emulated", parentPath = "/storage", readable = false),
    darkTheme = darkTheme,
    widthClass = widthClass,
)

@DevicePreviews
@Composable
internal fun FolderPickerVolumes(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(
    state = FolderPickerState(
        atVolumeList = true,
        volumes = listOf(
            StorageVolumeInfo("Internal shared storage", "/storage/emulated/0"),
            StorageVolumeInfo("SD card", "/storage/1A2B-3C4D"),
        ),
    ),
    darkTheme = darkTheme,
    widthClass = widthClass,
)

@DevicePreviews
@Composable
internal fun ManageLibrary(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(
    state = ManageLibraryState(
        folders = listOf(
            LibraryLocationInfo("/home/user/Books/Atlases", "Atlases"),
            LibraryLocationInfo("/home/user/Books/Novels", "Novels"),
        ),
    ),
    darkTheme = darkTheme,
    widthClass = widthClass,
)

@DevicePreviews
@Composable
internal fun ManageLibraryEmpty(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(ManageLibraryState(), darkTheme, widthClass)

@DevicePreviews
@Composable
internal fun StorageAccess(darkTheme: Boolean = isSystemInDarkTheme()) = ScreenPreview(
    stringProvider = bookStrings,
    theme = { content -> BookTheme(darkTheme, content) },
) {
    StorageAccessPrompt(rationale = BookStringId.RATIONALE, onGrantClicked = { })
}
