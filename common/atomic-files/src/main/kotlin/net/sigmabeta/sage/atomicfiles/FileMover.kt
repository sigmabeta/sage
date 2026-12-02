package net.sigmabeta.sage.atomicfiles

import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission

/**
 * What [AtomicFiles] needs from a filesystem beyond writing. The default is [Files]; a test
 * supplies its own to simulate a filesystem that refuses atomic moves or a permission change, or
 * fails a move.
 */
fun interface FileMover {
    fun move(source: Path, target: Path, options: Array<out CopyOption>)

    fun setPermissions(path: Path, permissions: Set<PosixFilePermission>) {
        Files.setPosixFilePermissions(path, permissions)
    }

    companion object {
        /** Delegates straight to [Files.move]. */
        @Suppress("SpreadOperator") // Files.move takes varargs; the array is two elements.
        val Default: FileMover = FileMover { source, target, options -> Files.move(source, target, *options) }
    }
}
