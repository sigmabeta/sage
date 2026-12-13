package net.sigmabeta.sage.atomicfiles

import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

/**
 * Writes files so a reader sees either the old content or the new content, never a partial file.
 *
 * Content goes to a temporary file in the target's own directory (so the final move never crosses
 * a filesystem), then moves over the target. A reader that already has the old file open keeps its
 * handle and its bytes. The temporary file never outlives a call, whether it succeeds or fails.
 *
 * File mode: with no `permissions`, the temporary file is created like any ordinary new file, so
 * the result has the mode the process umask gives (typically 0644), the same as `File.createTempFile`
 * or `Files.createFile` would. With `permissions`, the temporary file is created owner-only (0600)
 * and the requested permissions are applied before the move, so no other user can read it first.
 * A filesystem that rejects the change (some network and FUSE mounts) does not fail the write: the
 * file stays owner-only, so nobody else gets access that was not asked for.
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

    /**
     * Writes [text] as UTF-8 to [target], replacing it if it exists. Encodes and writes the bytes rather than
     * calling `Files.writeString`, which Android does not have, so a lone surrogate is written as `?` where
     * `Files.writeString` would throw.
     */
    fun write(
        target: Path,
        text: String,
        permissions: Set<PosixFilePermission>? = null,
        mover: FileMover = FileMover.Default,
    ) {
        write(target, text.toByteArray(Charsets.UTF_8), permissions, mover)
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
        val tmp = createTemp(directory, permissions != null)
        var staged = false
        try {
            fill(tmp)
            // Before the move, so the target is never visible with the wrong access.
            if (permissions != null) applyPermissions(tmp, permissions, mover)
            staged = true
        } finally {
            if (!staged) Files.deleteIfExists(tmp)
        }
        replace(tmp, target, mover)
    }

    /** Creates a uniquely named empty file in [directory], retrying on a name clash. */
    private fun createTemp(directory: Path, ownerOnly: Boolean): Path {
        while (true) {
            val candidate = directory.resolve(TEMP_PREFIX + UUID.randomUUID())
            try {
                return if (ownerOnly) createOwnerOnly(candidate) else Files.createFile(candidate)
            } catch (@Suppress("SwallowedException") e: FileAlreadyExistsException) {
                // A clash with an existing name: pick another.
            }
        }
    }

    private fun createOwnerOnly(path: Path): Path = try {
        Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    } catch (@Suppress("SwallowedException") e: UnsupportedOperationException) {
        Files.createFile(path)
    }

    /**
     * Filesystems without POSIX attributes (Windows) have nothing to apply, and some reject the change;
     * neither is worth losing the content for. The file is owner-only until this succeeds.
     */
    private fun applyPermissions(path: Path, permissions: Set<PosixFilePermission>, mover: FileMover) {
        try {
            mover.setPermissions(path, permissions)
        } catch (@Suppress("SwallowedException") e: UnsupportedOperationException) {
            // Intentionally ignored: see above.
        } catch (@Suppress("SwallowedException") e: IOException) {
            // Likewise.
        }
    }
}
