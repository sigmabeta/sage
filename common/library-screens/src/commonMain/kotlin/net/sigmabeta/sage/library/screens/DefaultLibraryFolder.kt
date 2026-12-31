package net.sigmabeta.sage.library.screens

/**
 * The folder the picker opens on: shared storage on Android, the user's home folder on a desktop. A browser has no
 * folders to pick, so the value there is never shown.
 */
expect fun defaultLibraryFolder(): String
