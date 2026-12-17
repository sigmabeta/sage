package net.sigmabeta.sage.host

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InstanceLockTest {
    private val root: Path = Files.createTempDirectory("host-test")

    private fun mode(path: Path) = PosixFilePermissions.toString(Files.getPosixFilePermissions(path))

    @Test
    fun `acquire creates a private directory and an owner-only lock holding the pid`() {
        val socket = root.resolve("state/run/app.sock")

        InstanceLock.acquire(socket.toString(), "app.lock", "service").use { lock ->
            val lockFile = root.resolve("state/run/app.lock")
            assertEquals(lockFile, lock.lockFile)
            assertEquals(socket, lock.socket)
            assertEquals("rwx------", mode(lockFile.parent))
            assertEquals("rw-------", mode(lockFile))
            assertEquals("${ProcessHandle.current().pid()}\n", Files.readString(lockFile))
        }
    }

    @Test
    fun `a held lock refuses a second instance, naming the owner and the pid`() {
        val socket = root.resolve("app.sock").toString()

        InstanceLock.acquire(socket, "app.lock", "service").use {
            val error = assertFailsWith<LockedError> { InstanceLock.acquire(socket, "app.lock", "service") }
            val pid = ProcessHandle.current().pid().toInt()
            assertEquals(pid, error.pid)
            assertEquals("service", error.owner)
            assertEquals(socket, error.socket)
            assertEquals("another service is running at $socket (pid $pid)", error.message)
        }
    }

    @Test
    fun `the message leaves the pid out when the file holds none`() {
        assertEquals("another daemon is running at /s", LockedError("/s", 0, "daemon").message)
    }

    @Test
    fun `the lock is free again after close and the file stays`() {
        val socket = root.resolve("app.sock").toString()

        InstanceLock.acquire(socket, "app.lock", "service").close()
        assertTrue(Files.exists(root.resolve("app.lock")))
        InstanceLock.acquire(socket, "app.lock", "service").close()
    }

    @Test
    fun `different lock file names do not exclude each other`() {
        val socket = root.resolve("app.sock").toString()

        InstanceLock.acquire(socket, "one.lock", "service").use {
            InstanceLock.acquire(socket, "two.lock", "service").close()
        }
    }

    @Test
    fun `removeStaleSocket deletes a leftover socket file and tolerates none`() {
        val socket = root.resolve("app.sock")
        Files.writeString(socket, "")

        InstanceLock.acquire(socket.toString(), "app.lock", "service").use { lock ->
            lock.removeStaleSocket()
            assertFalse(Files.exists(socket))
            lock.removeStaleSocket()
        }
    }

    @Test
    fun `an existing directory keeps its mode`() {
        val dir = Files.createDirectory(root.resolve("shared"))
        setPermissions(dir, "rwxr-xr-x")

        InstanceLock.acquire(dir.resolve("app.sock").toString(), "app.lock", "service").close()
        assertEquals("rwxr-xr-x", mode(dir))
    }

    @Test
    fun `private file helpers set the documented modes`() {
        val dir = root.resolve("a/b")
        createPrivateDirectory(dir)
        val file = Files.writeString(dir.resolve("f"), "x")
        ownerOnly(file)

        assertEquals("rwx------", mode(dir))
        assertEquals("rwx------", mode(dir.parent))
        assertEquals("rw-------", mode(file))
    }
}
