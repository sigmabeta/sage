package net.sigmabeta.sage.analytics.http

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import net.sigmabeta.sage.logging.Hatchet
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/**
 * A bounded, persistent FIFO of encoded log records: one JSON object per line in [path] on
 * [fileSystem]. The queue never holds more than [maxSize] records: an add that would pass it evicts the
 * oldest records down to 90 % of [maxSize] (evicting at least one) in a single rewrite, so a full
 * queue rewrites its file once per tenth of the bound rather than on every add.
 *
 * Nothing touches the file until the first operation, which loads it. A line that doesn't parse as a
 * JSON object that [accepts] takes (a torn last write, a hand edit, an older format) is skipped with
 * a warning, and the file is rewritten without it. An add appends one line; anything that removes a
 * record rewrites the whole file through a temp file and an atomic move.
 *
 * A file-system failure (a full or read-only disk, or anything else the file system throws) is logged
 * and never thrown: the in-memory queue is the truth and carries on. A failed append falls back to a
 * rewrite; after a failed rewrite or delete the file is stale, so the next write rewrites it from
 * memory instead of appending to it. A failed read on load is retried by the next operation, with
 * records added meanwhile held in memory only; after [MAX_LOAD_ATTEMPTS] failures the queue carries on
 * with what the last read got and marks the file stale.
 *
 * Delivery is at least once, so the two ways a record goes wrong are different:
 * - **Lost:** a record whose write failed lives only in memory until a later write succeeds, so the
 *   process ending first loses it; so do the unread records of a file that could not be loaded.
 * - **Duplicated:** a batch is removed only after it is sent, so a crash between the send and the
 *   removal, or a failed rewrite after it, sends that batch again on the next run.
 *
 * Not thread-safe: the batcher confines every call to one dispatcher.
 */
internal class TelemetryQueue(
    private val fileSystem: FileSystem,
    private val path: Path,
    private val maxSize: Int,
    private val hatchet: Hatchet,
    private val accepts: (JsonObject) -> Boolean = { true },
) {
    private val records = ArrayDeque<JsonObject>()
    private var loaded = false
    private var failedLoads = 0

    // True when the file no longer matches memory (a rewrite or delete failed); the next write rewrites.
    private var fileStale = false

    // Where an add past the bound evicts down to: 90 % of it, but at least one record kept.
    private val evictionTarget: Int = (maxSize.toLong() * EVICT_TO_PERCENT / PERCENT).toInt().coerceAtLeast(1)

    private val tempPath: Path = "$path.tmp".toPath()

    /** How many records the bound has dropped since construction; the batcher reads it around a send. */
    var droppedCount: Long = 0
        private set

    /**
     * True when the file no longer matches memory because a rewrite or delete failed. Records the file
     * still holds would come back on a restart, so a caller clearing for revoked consent must clear even
     * when the queue is empty.
     */
    val needsRepair: Boolean
        get() = fileStale

    val size: Int
        get() {
            ensureLoaded()
            return records.size
        }

    fun add(record: JsonObject) {
        ensureLoaded()
        records.addLast(record)
        if (records.size > maxSize) {
            dropOldest(records.size - evictionTarget)
            rewrite()
        } else {
            append(record)
        }
    }

    /**
     * Up to [count] records from the front, oldest first, without removing them. Empty while the file
     * is still unloaded: a later load puts the file's records in front, so a batch peeked from memory
     * alone would no longer be the front, and removing it would remove unsent records instead.
     */
    fun peek(count: Int): List<JsonObject> {
        ensureLoaded()
        return if (loaded) records.take(count) else emptyList()
    }

    /** Removes up to [count] records from the front. */
    fun remove(count: Int) {
        ensureLoaded()
        if (count <= 0 || records.isEmpty()) return
        repeat(minOf(count, records.size)) { records.removeFirst() }
        rewrite()
    }

    fun clear() {
        records.clear()
        loaded = true
        val deleted = ioSafely("clear") {
            fileSystem.delete(path, mustExist = false)
            fileSystem.delete(tempPath, mustExist = false)
        }
        fileStale = !deleted
    }

    private fun ensureLoaded() {
        if (loaded) return
        var corrupt = 0
        val fromFile = mutableListOf<JsonObject>()
        val read = ioSafely("read") {
            if (fileSystem.exists(path)) {
                fileSystem.read(path) {
                    while (true) {
                        val line = readUtf8Line() ?: break
                        val record = parse(line)
                        if (record == null) corrupt++ else fromFile.add(record)
                    }
                }
            }
        }
        // Leave the queue unloaded so the next operation tries again; it works from memory meanwhile.
        if (!read && ++failedLoads < MAX_LOAD_ATTEMPTS) return
        loaded = true
        // Records added while the file couldn't be read go after the ones in it.
        val addedMeanwhile = records.size
        records.addAll(0, fromFile)
        if (corrupt > 0) hatchet.w("Telemetry queue skipped $corrupt corrupt line(s).")
        val excess = records.size - maxSize
        if (excess > 0) dropOldest(excess)
        if (!read) {
            hatchet.w("Telemetry queue gave up reading its file; it will be rewritten from memory.")
            fileStale = true
        } else if (corrupt > 0 || excess > 0 || addedMeanwhile > 0) {
            rewrite()
        }
    }

    private fun parse(line: String): JsonObject? =
        (runCatching { Json.parseToJsonElement(line) }.getOrNull() as? JsonObject)?.takeIf(accepts)

    private fun dropOldest(count: Int) {
        repeat(count) { records.removeFirst() }
        droppedCount += count
    }

    private fun append(record: JsonObject) {
        if (!loaded) return // written with the file's records once a load succeeds
        if (fileStale) {
            rewrite()
            return
        }
        val appended = ioSafely("append") {
            path.parent?.let(fileSystem::createDirectories)
            fileSystem.appendingSink(path).buffer().use { it.writeUtf8(record.toString()).writeUtf8("\n") }
        }
        // A failed append may have left a torn line; rewriting from memory repairs the file.
        if (!appended) rewrite()
    }

    private fun rewrite() {
        if (!loaded) return // the file holds records memory hasn't read yet; don't overwrite them
        fileStale = !ioSafely("rewrite") {
            path.parent?.let(fileSystem::createDirectories)
            fileSystem.write(tempPath) {
                records.forEach { writeUtf8(it.toString()).writeUtf8("\n") }
            }
            fileSystem.atomicMove(tempPath, path)
        }
    }

    /**
     * Runs [block] on the injected file system, logging and returning false if it fails. Any failure
     * counts, not just an I/O error: the file system is the app's, and it must not crash the host.
     */
    private inline fun ioSafely(operation: String, block: () -> Unit): Boolean =
        contained(hatchet, "queue $operation", fallback = false) {
            block()
            true
        }

    private companion object {
        const val EVICT_TO_PERCENT = 90
        const val PERCENT = 100

        /** Reads of the file before the queue gives up on what it couldn't read. */
        const val MAX_LOAD_ATTEMPTS = 3
    }
}
