package net.sigmabeta.sage.library.screens

// `user.home` is set on every JVM; "/" keeps the picker usable if it ever isn't.
actual fun defaultLibraryFolder(): String = System.getProperty("user.home") ?: "/"
