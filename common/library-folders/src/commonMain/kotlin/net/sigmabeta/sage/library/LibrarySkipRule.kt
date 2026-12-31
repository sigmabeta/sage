package net.sigmabeta.sage.library

/**
 * Which files and folders a walk leaves out, by name. A skipped folder is not entered, so nothing below it is reported
 * either. The locations themselves are never skipped, since the user chose them.
 *
 * By default a folder whose name starts with a dot is skipped, and every file is reported, dot files included.
 */
class LibrarySkipRule(
    val skipsFolder: (name: String) -> Boolean = { it.startsWith(".") },
    val skipsFile: (name: String) -> Boolean = { false },
)
