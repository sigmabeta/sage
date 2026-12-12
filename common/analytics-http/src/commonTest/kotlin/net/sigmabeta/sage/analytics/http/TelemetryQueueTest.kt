package net.sigmabeta.sage.analytics.http

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.sigmabeta.sage.testing.RecordingHatchet
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TelemetryQueueTest {
    private val fileSystem = FakeFileSystem()
    private val path = "/app/telemetry/queue.jsonl".toPath()
    private val hatchet = RecordingHatchet()

    private fun queue(maxSize: Int = 500) = TelemetryQueue(fileSystem, path, maxSize, hatchet)

    /** Fails the next [failures] file reads with an I/O error. */
    private class ReadFailing(delegate: FileSystem, var failures: Int) : ForwardingFileSystem(delegate) {
        override fun onPathParameter(path: Path, functionName: String, parameterName: String): Path {
            if (functionName == "source" && failures > 0) {
                failures--
                throw IOException("injected read failure")
            }
            return path
        }
    }

    private fun record(n: Int): JsonObject = buildJsonObject { put("n", n) }

    @AfterTest
    fun noLeakedHandles() {
        fileSystem.checkNoOpenFiles()
    }

    @Test
    fun `construction touches no file`() {
        queue()

        assertFalse(fileSystem.exists(path))
        assertEquals(emptyList(), fileSystem.allPaths.filter { fileSystem.metadata(it).isRegularFile })
    }

    @Test
    fun `keeps records in the order they were added`() {
        val queue = queue()
        (1..5).forEach { queue.add(record(it)) }

        assertEquals(5, queue.size)
        assertEquals((1..3).map(::record), queue.peek(3))
        assertEquals((1..5).map(::record), queue.peek(10))
    }

    @Test
    fun `adding past the bound evicts the oldest down to 90 percent of it`() {
        val queue = queue()
        var largest = 0

        (1..501).forEach {
            queue.add(record(it))
            largest = maxOf(largest, queue.size)
        }

        assertEquals(500, largest)
        assertEquals(450, queue.size)
        assertEquals(record(52), queue.peek(1).single())
        assertEquals(record(501), queue.peek(450).last())
        assertEquals(51L, queue.droppedCount)
        assertEquals((52..501).map(::record), queue().peek(500))
    }

    @Test
    fun `a small bound still evicts at least one and keeps the newest`() {
        val three = queue(maxSize = 3)
        (1..4).forEach { three.add(record(it)) }
        assertEquals(listOf(record(3), record(4)), three.peek(10))

        fileSystem.delete(path)
        val one = queue(maxSize = 1)
        (1..2).forEach { one.add(record(it)) }
        assertEquals(listOf(record(2)), one.peek(10))
    }

    @Test
    fun `remove takes records off the front`() {
        val queue = queue()
        (1..5).forEach { queue.add(record(it)) }

        queue.remove(2)

        assertEquals((3..5).map(::record), queue.peek(10))
        queue.remove(10)
        assertEquals(0, queue.size)
    }

    @Test
    fun `reloads the same records after a restart`() {
        val before = queue()
        (1..4).forEach { before.add(record(it)) }
        before.remove(1)
        before.add(record(5))

        val after = queue()

        assertEquals((2..5).map(::record), after.peek(10))
    }

    @Test
    fun `reload keeps the bound after a restart past it`() {
        val before = queue(maxSize = 3)
        (1..5).forEach { before.add(record(it)) }

        assertEquals((3..5).map(::record), queue(maxSize = 3).peek(10))
    }

    @Test
    fun `skips a corrupt line on reload and keeps the rest`() {
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) {
            writeUtf8("""{"n":1}""" + "\n")
            writeUtf8("not json\n")
            writeUtf8("[1,2]\n")
            writeUtf8("\n")
            writeUtf8("""{"n":2}""" + "\n")
            writeUtf8("""{"n":3,"cut":""")
        }

        val queue = queue()

        assertEquals(listOf(record(1), record(2)), queue.peek(10))
        assertTrue(hatchet.formatted.any { it.contains("corrupt") }, hatchet.formatted.toString())

        // The rewrite dropped the torn tail, so a further add parses after another restart.
        queue.add(record(4))
        assertEquals(listOf(record(1), record(2), record(4)), queue().peek(10))
    }

    @Test
    fun `skips a line the validator rejects`() {
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) {
            writeUtf8("""{"n":1}""" + "\n")
            writeUtf8("""{"old":true}""" + "\n")
            writeUtf8("""{"n":2}""" + "\n")
        }

        val queue = TelemetryQueue(fileSystem, path, 500, hatchet) { "n" in it }

        assertEquals(listOf(record(1), record(2)), queue.peek(10))
    }

    @Test
    fun `clear empties the queue and removes the file`() {
        val queue = queue()
        (1..3).forEach { queue.add(record(it)) }

        queue.clear()

        assertEquals(0, queue.size)
        assertFalse(fileSystem.exists(path))
        assertEquals(0, queue().size)
    }

    @Test
    fun `rewrites through a temp file that does not outlive the write`() {
        val queue = queue(maxSize = 2)
        (1..3).forEach { queue.add(record(it)) }
        queue.remove(1)

        assertEquals(listOf(path), fileSystem.allPaths.filter { fileSystem.metadata(it).isRegularFile })
    }

    @Test
    fun `stores one record per line`() {
        val queue = queue()
        queue.add(buildJsonObject { put("text", JsonPrimitive("two\nlines")) })
        queue.add(record(2))

        val lines = fileSystem.read(path) { readUtf8() }.trimEnd('\n').split('\n')
        assertEquals(2, lines.size)
    }

    @Test
    fun `a failed read on load is retried by the next operation, keeping records added meanwhile`() {
        val first = queue()
        (1..2).forEach { first.add(record(it)) }
        val restarted = TelemetryQueue(ReadFailing(fileSystem, failures = 1), path, 500, hatchet)

        restarted.add(record(3)) // the load fails; the record is held in memory

        assertEquals((1..3).map(::record), restarted.peek(10))
        assertEquals((1..3).map(::record), queue().peek(10))
    }

    @Test
    fun `after three failed reads the queue carries on and the next write rewrites the file`() {
        val first = queue()
        (1..2).forEach { first.add(record(it)) }
        val restarted = TelemetryQueue(ReadFailing(fileSystem, failures = 3), path, 500, hatchet)

        restarted.add(record(3))
        restarted.size
        restarted.size // the third failure: give up on the file
        restarted.add(record(4))

        assertEquals(listOf(record(3), record(4)), restarted.peek(10))
        assertEquals(listOf(record(3), record(4)), queue().peek(10))
    }

    @Test
    fun `peek returns nothing until the file is loaded, so older records can't jump a peeked batch`() {
        val first = queue()
        (1..2).forEach { first.add(record(it)) }
        val restarted = TelemetryQueue(ReadFailing(fileSystem, failures = 2), path, 500, hatchet)
        restarted.add(record(3)) // the first load fails

        val whileUnloaded = restarted.peek(10) // the second load fails

        assertEquals(emptyList(), whileUnloaded)
        assertEquals((1..3).map(::record), restarted.peek(10)) // the third load succeeds
    }
}
