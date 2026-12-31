package net.sigmabeta.sage.library

/**
 * One file found in a library location. [identifier] is what the app keeps to open the file later: an absolute path
 * for a local file. [parentFolderId] is the [LibraryFolderInfo.folderId] of the folder that holds it.
 */
data class LibraryFileInfo(
    val identifier: String,
    val parentFolderId: String,
    val name: String,
    // The text after the last dot, in lower case; empty when the name has no dot.
    val extension: String,
    val mimeType: String?,
    val sizeBytes: Long,
    // Epoch milliseconds, 0 if the source can't report it. With [sizeBytes] it lets an app tell an unchanged file.
    val lastModifiedMs: Long,
)
