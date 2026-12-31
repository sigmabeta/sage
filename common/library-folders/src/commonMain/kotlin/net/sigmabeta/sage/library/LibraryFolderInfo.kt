package net.sigmabeta.sage.library

/**
 * One folder found in a library location, with all of its direct files. A walk reports whole folders, not single files,
 * so an app that reads a folder as a unit can start on this one while later folders are still being found. [folderId]
 * is the [LibraryFileInfo.parentFolderId] every file here shares.
 */
data class LibraryFolderInfo(
    val folderId: String,
    val files: List<LibraryFileInfo>,
)
