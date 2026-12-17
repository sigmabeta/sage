package net.sigmabeta.sage.host

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/** Mode 0700: the owner may list, enter and change the directory; nobody else may. */
const val PRIVATE_DIRECTORY_PERMISSIONS: String = "rwx------"

/** Mode 0600: the owner may read and write the file; nobody else may. */
const val OWNER_ONLY_PERMISSIONS: String = "rw-------"

/**
 * Creates [dir] and any missing parents at mode 0700. A directory that already exists keeps its mode, as
 * [Files.createDirectories] leaves it; so does a parent that already exists.
 */
fun createPrivateDirectory(dir: Path) {
    val mode = PosixFilePermissions.fromString(PRIVATE_DIRECTORY_PERMISSIONS)
    Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(mode))
}

/** Restricts [path] to its owner (mode 0600). */
fun ownerOnly(path: Path) {
    setPermissions(path, OWNER_ONLY_PERMISSIONS)
}

/** Sets [path]'s POSIX permissions from their `ls` spelling, such as `rw-------`. */
fun setPermissions(path: Path, permissions: String) {
    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions))
}
