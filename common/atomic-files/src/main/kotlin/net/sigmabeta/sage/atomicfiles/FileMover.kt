package net.sigmabeta.sage.atomicfiles

import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.Path

/**
 * The one operation [AtomicFiles] needs from a filesystem. The default is [Files.move]; a test
 * supplies its own to simulate a filesystem that refuses atomic moves or fails a move.
 */
fun interface FileMover {
    fun move(source: Path, target: Path, options: Array<out CopyOption>)

    companion object {
        /** Delegates straight to [Files.move]. */
        @Suppress("SpreadOperator") // Files.move takes varargs; the array is two elements.
        val Default: FileMover = FileMover { source, target, options -> Files.move(source, target, *options) }
    }
}
