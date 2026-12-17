package net.sigmabeta.sage.config

import java.io.File

/** Expands a leading `~` (alone, or followed by `/`) to [home]; only the leading token is expanded. */
fun expandPath(path: String, home: String): String = when {
    path == "~" -> home
    path.startsWith("~/") -> "$home/${path.substring(2)}"
    else -> path
}

/** Applies [expandPath] to every entry of a path list joined by [separator] (the host's by default). */
fun expandPathList(list: String, home: String, separator: String = File.pathSeparator): String {
    if (list.isEmpty()) return ""
    return list.split(separator).joinToString(separator) { expandPath(it, home) }
}
