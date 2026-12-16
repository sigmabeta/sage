package net.sigmabeta.sage.host

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Another instance already holds the lock beside [socket]. [owner] names what holds it in the message (for
 * example `service`); [pid] is the holder read from the lock file, or 0 when it could not be read. The lock, not
 * the file's contents, is authoritative.
 */
class LockedError(val socket: String, val pid: Int, val owner: String) : IOException(lockedMessage(socket, pid, owner))

private fun lockedMessage(socket: String, pid: Int, owner: String): String =
    if (pid > 0) "another $owner is running at $socket (pid $pid)" else "another $owner is running at $socket"

/**
 * A held single-instance lock: an exclusive, non-blocking lock on a file beside a service's Unix socket, holding
 * this process's pid. Only the holder may remove a stale socket and bind a new one, so two instances never fight
 * over one socket. The lock file stays after [close]; the lock does not, and the kernel also drops it when the
 * process dies, so a crashed instance never wedges the next one.
 *
 * It uses [FileChannel.tryLock] (POSIX `fcntl` record locks), which do not exclude `flock(2)` locks taken by
 * other programs on the same file.
 */
class InstanceLock private constructor(
    /** The socket this lock guards. */
    val socket: Path,
    /** The lock file beside [socket]. */
    val lockFile: Path,
    private val channel: FileChannel,
    private val lock: FileLock,
) : AutoCloseable {
    /** Removes a socket file left by an instance that did not stop cleanly. Safe only while holding the lock. */
    fun removeStaleSocket() {
        Files.deleteIfExists(socket)
    }

    override fun close() {
        lock.release()
        channel.close()
    }

    companion object {
        /**
         * Creates the socket's directory at mode 0700 and takes the lock on [lockFileName] beside [socket] without
         * blocking; the lock file is mode 0600 and holds this process's pid. A held lock, by another process or by
         * this one, throws [LockedError] naming [owner] and changes nothing.
         */
        fun acquire(socket: String, lockFileName: String, owner: String): InstanceLock {
            val socketPath = Path.of(socket)
            val dir = socketPath.toAbsolutePath().parent
            createPrivateDirectory(dir)
            val lockPath = dir.resolve(lockFileName)
            val channel = FileChannel.open(
                lockPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE,
            )
            val lock = try {
                ownerOnly(lockPath)
                tryLock(channel)
            } catch (e: IOException) {
                channel.close()
                throw e
            }
            if (lock == null) {
                val pid = readPid(channel)
                channel.close()
                throw LockedError(socket, pid, owner)
            }
            channel.truncate(0)
            channel.write(ByteBuffer.wrap("${ProcessHandle.current().pid()}\n".toByteArray(StandardCharsets.UTF_8)), 0)
            return InstanceLock(socketPath, lockPath, channel, lock)
        }

        /** Null when the lock is held, by another process or (an overlapping lock) by this one. */
        private fun tryLock(channel: FileChannel): FileLock? = try {
            channel.tryLock()
        } catch (expected: OverlappingFileLockException) {
            null
        }

        private fun readPid(channel: FileChannel): Int {
            val buffer = ByteBuffer.allocate(PID_BYTES)
            val text = runCatching {
                channel.read(buffer, 0)
                buffer.flip()
                StandardCharsets.UTF_8.decode(buffer).toString()
            }.getOrDefault("")
            return text.trim().toIntOrNull()?.takeIf { it > 0 } ?: 0
        }

        private const val PID_BYTES = 64
    }
}
