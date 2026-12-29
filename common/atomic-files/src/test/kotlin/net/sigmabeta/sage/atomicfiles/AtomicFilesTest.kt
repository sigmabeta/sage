package net.sigmabeta.sage.atomicfiles

import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class AtomicFilesTest {
    private lateinit var dir: Path

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("atomic-files-test")
    }

    @After
    fun tearDown() {
        dir.toFile().deleteRecursively()
    }

    @Test
    fun `write creates the target with the bytes`() {
        val target = dir.resolve("out.bin")

        AtomicFiles.write(target, byteArrayOf(1, 2, 3))

        assertContentEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(target))
        assertEquals(listOf("out.bin"), names())
    }

    @Test
    fun `write of text stores it as UTF-8`() {
        val target = dir.resolve("out.txt")

        AtomicFiles.write(target, "héllo\n")

        assertEquals("héllo\n", Files.readString(target))
    }

    @Test
    fun `write replaces an existing file`() {
        val target = dir.resolve("out.txt")
        Files.writeString(target, "old")

        AtomicFiles.write(target, "new")

        assertEquals("new", Files.readString(target))
        assertEquals(listOf("out.txt"), names())
    }

    @Test
    fun `permissions are on the file before it is visible at the target`() {
        val target = dir.resolve("out.txt")
        val wanted = PosixFilePermissions.fromString("rw-r-----")
        var seenAtMove: Set<PosixFilePermission>? = null
        val mover = FileMover { source, destination, options ->
            seenAtMove = Files.getPosixFilePermissions(source)
            Files.move(source, destination, *options)
        }

        AtomicFiles.write(target, "x", permissions = wanted, mover = mover)

        assertEquals(wanted, seenAtMove)
        assertEquals(wanted, Files.getPosixFilePermissions(target))
    }

    @Test
    fun `a permission change the filesystem rejects does not abort the write or leave the file open to others`() {
        val target = dir.resolve("out.txt")
        Files.writeString(target, "old")
        val mover = object : FileMover {
            override fun move(source: Path, target: Path, options: Array<out CopyOption>) {
                FileMover.Default.move(source, target, options)
            }

            override fun setPermissions(path: Path, permissions: Set<PosixFilePermission>) =
                throw FileSystemException(path.toString(), null, "Operation not permitted")
        }

        AtomicFiles.write(target, "new", PosixFilePermissions.fromString("rw-r--r--"), mover)

        assertEquals("new", Files.readString(target))
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(target))
        assertEquals(listOf("out.txt"), names())
    }

    @Test
    fun `an atomic move that is not supported falls back to a plain replace`() {
        val target = dir.resolve("out.txt")
        Files.writeString(target, "old")
        val seen = mutableListOf<List<CopyOption>>()
        val mover = FileMover { source, destination, options ->
            seen += options.toList()
            if (StandardCopyOption.ATOMIC_MOVE in options) throw AtomicMoveNotSupportedException("a", "b", "no")
            Files.move(source, destination, *options)
        }

        AtomicFiles.write(target, "new", mover = mover)

        assertEquals("new", Files.readString(target))
        assertEquals(2, seen.size)
        assertTrue(StandardCopyOption.REPLACE_EXISTING in seen[1] && StandardCopyOption.ATOMIC_MOVE !in seen[1])
        assertEquals(listOf("out.txt"), names())
    }

    @Test
    fun `a failed move leaves the old target and no temp file`() {
        val target = dir.resolve("out.txt")
        Files.writeString(target, "old")
        val mover = FileMover { _, _, _ -> throw IOException("disk on fire") }

        assertFailsWith<IOException> { AtomicFiles.write(target, "new", mover = mover) }

        assertEquals("old", Files.readString(target))
        assertEquals(listOf("out.txt"), names())
    }

    @Test
    fun `a failed fallback leaves the old target and no temp file`() {
        val target = dir.resolve("out.txt")
        Files.writeString(target, "old")
        val mover = FileMover { _, _, options ->
            if (StandardCopyOption.ATOMIC_MOVE in options) {
                throw AtomicMoveNotSupportedException("a", "b", "no")
            }
            throw IOException("locked")
        }

        assertFailsWith<IOException> { AtomicFiles.write(target, "new", mover = mover) }

        assertEquals("old", Files.readString(target))
        assertEquals(listOf("out.txt"), names())
    }

    @Test
    fun `a real failure on the default mover leaves no temp file`() {
        val target = dir.resolve("occupied")
        Files.createDirectory(target)
        Files.writeString(target.resolve("child"), "keep")

        assertFailsWith<IOException> { AtomicFiles.write(target, "new") }

        assertEquals("keep", Files.readString(target.resolve("child")))
        assertEquals(listOf("occupied"), names())
    }

    @Test
    fun `replace moves an existing temp file over the target and leaves no temp file`() {
        val tmp = dir.resolve("staged")
        val target = dir.resolve("out.txt")
        Files.writeString(tmp, "new")
        Files.writeString(target, "old")

        AtomicFiles.replace(tmp, target)

        assertEquals("new", Files.readString(target))
        assertEquals(listOf("out.txt"), names())
    }

    @Test
    fun `replace removes the temp file when the move fails`() {
        val tmp = dir.resolve("staged")
        val target = dir.resolve("out.txt")
        Files.writeString(tmp, "new")
        Files.writeString(target, "old")
        val mover = FileMover { _, _, _ -> throw IOException("nope") }

        assertFailsWith<IOException> { AtomicFiles.replace(tmp, target, mover) }

        assertEquals("old", Files.readString(target))
        assertEquals(listOf("out.txt"), names())
    }

    @Test
    fun `replace ignores a cleanup failure after the move commits`() {
        val tmp = dir.resolve("staged")
        val target = dir.resolve("out.txt")
        Files.writeString(tmp, "new")
        Files.writeString(target, "old")
        val mover = moverLeavingUndeletableSource()

        AtomicFiles.replace(tmp, target, mover)

        assertEquals("new", Files.readString(target))
        assertTrue(Files.isDirectory(tmp), "the leftover at the source path should remain")
    }

    @Test
    fun `write ignores a cleanup failure after the move commits`() {
        val target = dir.resolve("out.txt")
        Files.writeString(target, "old")
        val mover = moverLeavingUndeletableSource()

        AtomicFiles.write(target, "new", mover = mover)

        assertEquals("new", Files.readString(target))
        assertTrue(Files.isDirectory(mover.source), "the leftover at the temp path should remain")
    }

    @Test
    fun `replace throws the move failure and suppresses a cleanup failure`() {
        val tmp = dir.resolve("staged")
        val target = dir.resolve("out.txt")
        Files.writeString(tmp, "new")
        Files.writeString(target, "old")
        val failure = IOException("move failed")
        val mover = failingMover(failure)

        val thrown = assertFailsWith<IOException> { AtomicFiles.replace(tmp, target, mover) }

        assertSame(failure, thrown)
        assertTrue(thrown.suppressed.single() is IOException)
        assertEquals("old", Files.readString(target))
        assertTrue(Files.isDirectory(tmp), "the undeletable source should remain")
    }

    @Test
    fun `write throws the move failure and suppresses a cleanup failure`() {
        val target = dir.resolve("out.txt")
        Files.writeString(target, "old")
        val failure = IOException("move failed")
        val mover = failingMover(failure)

        val thrown = assertFailsWith<IOException> { AtomicFiles.write(target, "new", mover = mover) }

        assertSame(failure, thrown)
        assertTrue(thrown.suppressed.single() is IOException)
        assertEquals("old", Files.readString(target))
        assertTrue(Files.isDirectory(mover.source), "the undeletable source should remain")
    }

    @Test
    fun `write throws the fill failure and suppresses a cleanup failure`() {
        val target = dir.resolve("out.txt")
        val failure = IOException("disk full")

        val thrown = assertFailsWith<IOException> {
            AtomicFiles.writeVia(target, null, FileMover.Default) { tmp ->
                makeUndeletable(tmp)
                throw failure
            }
        }

        assertSame(failure, thrown)
        assertTrue(thrown.suppressed.single() is IOException)
        assertTrue(Files.notExists(target))
    }

    @Test
    fun `a non-IOException from the move keeps propagating with cleanup suppressed`() {
        val tmp = dir.resolve("staged")
        val target = dir.resolve("out.txt")
        Files.writeString(tmp, "new")
        Files.writeString(target, "old")
        val failure = IllegalStateException("bug")
        val mover = failingMover(failure)

        val thrown = assertFailsWith<IllegalStateException> { AtomicFiles.replace(tmp, target, mover) }

        assertSame(failure, thrown)
        assertTrue(thrown.suppressed.single() is IOException)
        assertEquals("old", Files.readString(target))
    }

    @Test
    fun `a non-IOException from filling keeps propagating with cleanup suppressed`() {
        val target = dir.resolve("out.txt")
        val failure = IllegalStateException("bug")

        val thrown = assertFailsWith<IllegalStateException> {
            AtomicFiles.writeVia(target, null, FileMover.Default) { tmp ->
                makeUndeletable(tmp)
                throw failure
            }
        }

        assertSame(failure, thrown)
        assertTrue(thrown.suppressed.single() is IOException)
        assertTrue(Files.notExists(target))
    }

    @Test
    fun `without permissions the file gets the mode a normally created file gets`() {
        val sibling = Files.createFile(dir.resolve("sibling"))
        val target = dir.resolve("out.txt")

        AtomicFiles.write(target, "x")

        assertEquals(Files.getPosixFilePermissions(sibling), Files.getPosixFilePermissions(target))
    }

    @Test
    fun `a target in a missing directory fails and leaves nothing behind`() {
        val target = dir.resolve("missing").resolve("out.txt")

        assertFailsWith<IOException> { AtomicFiles.write(target, "new") }

        assertEquals(emptyList(), names())
    }

    @Test
    fun `a target in an unwritable directory fails and leaves the old target intact`() {
        val locked = Files.createDirectory(dir.resolve("locked"))
        val target = locked.resolve("out.txt")
        Files.writeString(target, "old")
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("r-x------"))
        try {
            assumeTrue("directory permissions are not enforced for this user", !Files.isWritable(locked))

            assertFailsWith<IOException> { AtomicFiles.write(target, "new") }

            assertEquals("old", Files.readString(target))
            assertEquals(listOf("out.txt"), Files.list(locked).use { s -> s.map { it.fileName.toString() }.toList() })
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"))
        }
    }

    private class LeavingUndeletableSource : FileMover {
        lateinit var source: Path
            private set

        override fun move(source: Path, target: Path, options: Array<out CopyOption>) {
            FileMover.Default.move(source, target, options)
            this.source = source
            makeUndeletable(source)
        }
    }

    private fun moverLeavingUndeletableSource(): LeavingUndeletableSource = LeavingUndeletableSource()

    private class FailingMover(private val failure: Throwable) : FileMover {
        lateinit var source: Path
            private set

        override fun move(source: Path, target: Path, options: Array<out CopyOption>) {
            this.source = source
            makeUndeletable(source)
            throw failure
        }
    }

    private fun failingMover(failure: Throwable): FailingMover = FailingMover(failure)

    private fun names(): List<String> = Files.list(dir).use { s -> s.map { it.fileName.toString() }.sorted().toList() }
}

private fun makeUndeletable(path: Path) {
    Files.deleteIfExists(path)
    Files.createDirectory(path)
    Files.writeString(path.resolve("child"), "keep")
}
