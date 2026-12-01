package net.sigmabeta.sage.atomicfiles

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * Writes files so a reader sees either the old content or the new content, never a partial file.
 *
 * Content goes to a temporary file in the target's own directory (so the final move never crosses
 * a filesystem), then moves over the target. A reader that already has the old file open keeps its
 * handle and its bytes. The temporary file never outlives a call, whether it succeeds or fails.
 */
object AtomicFiles {
    private const val TEMP_PREFIX = ".tmp-"

    /** Writes [bytes] to [target], replacing it if it exists. See [replace] for the move rules. */
    fun write(
        target: Path,
        bytes: ByteArray,
        permissions: Set<PosixFilePermission>? = null,
        mover: FileMover = FileMover.Default,
    ) {
        writeVia(target, permissions, mover) { Files.write(it, bytes) }
    }

    /** Writes [text] as UTF-8 to [target], replacing it if it exists. */
    fun write(
        target: Path,
        text: String,
        permissions: Set<PosixFilePermission>? = null,
        mover: FileMover = FileMover.Default,
    ) {
        writeVia(target, permissions, mover) { Files.writeString(it, text) }
    }

    /**
     * Moves [tmp] over [target], atomically where the filesystem supports it and by a plain
     * replace where it does not. [tmp] is deleted afterwards if it still exists, so a failed move
     * leaves no stray file and leaves [target] as it was.
     */
    fun replace(tmp: Path, target: Path, mover: FileMover = FileMover.Default) {
        try {
            try {
                mover.move(tmp, target, arrayOf(StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE))
            } catch (@Suppress("SwallowedException") e: AtomicMoveNotSupportedException) {
                mover.move(tmp, target, arrayOf(StandardCopyOption.REPLACE_EXISTING))
            }
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun writeVia(
        target: Path,
        permissions: Set<PosixFilePermission>?,
        mover: FileMover,
        fill: (Path) -> Unit,
    ) {
        val directory = target.toAbsolutePath().parent
        val tmp = Files.createTempFile(directory, TEMP_PREFIX, null)
        var staged = false
        try {
            fill(tmp)
            // Before the move, so the target is never visible with the wrong access.
            if (permissions != null) applyPermissions(tmp, permissions)
            staged = true
        } finally {
            if (!staged) Files.deleteIfExists(tmp)
        }
        replace(tmp, target, mover)
    }

    /** Filesystems without POSIX attributes (Windows) have nothing to apply; that is not an error. */
    private fun applyPermissions(path: Path, permissions: Set<PosixFilePermission>) {
        try {
            Files.setPosixFilePermissions(path, permissions)
        } catch (@Suppress("SwallowedException") e: UnsupportedOperationException) {
            // Intentionally ignored: see above.
        }
    }
}
