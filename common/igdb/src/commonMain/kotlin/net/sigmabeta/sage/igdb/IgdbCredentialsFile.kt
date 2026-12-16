package net.sigmabeta.sage.igdb

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * Reads and writes an IGDB credentials file in the format [parseIgdbCredentials] reads. The file's
 * name and location are the app's; this only supplies the bytes and the blank template.
 */
object IgdbCredentialsFile {
    /**
     * The credentials in [file], or null if it isn't a regular file or doesn't hold both non-blank
     * values. A file that exists but can't be read throws okio's `IOException`.
     */
    fun load(fileSystem: FileSystem, file: Path): IgdbCredentials? {
        if (fileSystem.metadataOrNull(file)?.isRegularFile != true) return null
        return parseIgdbCredentials(fileSystem.read(file) { readUtf8() }.lines())
    }

    /**
     * Writes [IGDB_CREDENTIALS_TEMPLATE] to [file] for the user to fill in, unless something already
     * exists there. Creates the parent directories, and writes a sibling temporary file then moves it
     * into place, so a crash never leaves a half-written file. Returns whether it wrote the file.
     */
    fun writeTemplate(fileSystem: FileSystem, file: Path): Boolean {
        if (fileSystem.exists(file)) return false
        file.parent?.let { fileSystem.createDirectories(it) }
        val temporaryName = "${file.name}$TEMPORARY_SUFFIX"
        val temporary = file.parent?.let { it / temporaryName } ?: temporaryName.toPath()
        fileSystem.write(temporary) { writeUtf8(IGDB_CREDENTIALS_TEMPLATE) }
        fileSystem.atomicMove(temporary, file)
        return true
    }

    private const val TEMPORARY_SUFFIX = ".tmp"
}
