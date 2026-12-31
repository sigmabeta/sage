package net.sigmabeta.sage.library

/**
 * One library location: a folder the user added. [identifier] has the same shape as [LibraryFileInfo.identifier], so a
 * [LibraryFolderSource] uses the same strings for its locations and its files.
 */
data class LibraryLocationInfo(
    val identifier: String,
    val displayName: String?,
)
