package net.sigmabeta.sage.server

import java.io.IOException
import java.net.JarURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Where a bundle's files come from. [read] gets a clean relative path (`/`-separated, no empty,
 * `.` or `..` segment, no backslash or NUL) and returns the file's bytes, or null when there is no
 * such regular file. A directory is not a file: it is never listed and never read.
 */
interface StaticSource {
    fun read(path: String): ByteArray?
}

/**
 * Files below [root] on disk. A file is served only when its real path, after symbolic links are
 * resolved, is still below the real root, so a link inside the bundle cannot lead out of it.
 */
class DirectorySource(root: Path) : StaticSource {
    private val realRoot: Path? = try {
        root.toRealPath()
    } catch (_: IOException) {
        null
    }

    override fun read(path: String): ByteArray? {
        val base = realRoot ?: return null
        return try {
            val real = base.resolve(path).toRealPath()
            if (real.startsWith(base) && Files.isRegularFile(real)) Files.readAllBytes(real) else null
        } catch (_: IOException) {
            null
        } catch (_: InvalidPathException) {
            null
        }
    }
}

/**
 * Resources below [prefix] on the class path of [classLoader], the way a bundle packed into a
 * server jar is served. A resource that is a directory is not a file.
 */
class ClasspathSource(
    private val classLoader: ClassLoader,
    prefix: String = "static",
) : StaticSource {
    private val prefix = prefix.trim('/')

    override fun read(path: String): ByteArray? {
        val url = classLoader.getResource("$prefix/$path") ?: return null
        return try {
            if (url.isDirectory()) null else url.openStream().use { it.readBytes() }
        } catch (_: IOException) {
            null
        }
    }

    private fun URL.isDirectory(): Boolean = when (protocol) {
        "file" -> Files.isDirectory(Path.of(toURI()))
        "jar" -> (openConnection() as JarURLConnection).jarEntry?.isDirectory ?: false
        else -> path.endsWith("/")
    }
}
