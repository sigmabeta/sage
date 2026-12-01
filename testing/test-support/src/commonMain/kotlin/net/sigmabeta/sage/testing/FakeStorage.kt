package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.yield
import net.sigmabeta.sage.storage.common.Storage

/** Whether a save is seen by flows that are already being collected. */
enum class SaveVisibility {
    /** Flows are live: a save is emitted to current collectors as well as later ones. */
    LIVE,

    /** Each collection emits the value at the moment it starts, then completes. */
    SNAPSHOT,
}

/**
 * In-memory [Storage] with switchable failures.
 *
 * @param initial raw values present before the first read.
 * @param sharedKeys when true a key holds one value that reads as a string or, if it parses, an
 * int, and saving either type updates both flows. When false strings and ints are separate
 * namespaces and the same key can hold one of each. [raw] reads the string side.
 * @param saveVisibility see [SaveVisibility].
 * @param interleaveReads when true, a string flow snapshots the raw value at collection start and
 * yields once before emitting it, so a second read-modify-write can interleave between another
 * caller's read and write (a lost-update race).
 */
class FakeStorage(
    initial: Map<String, String> = emptyMap(),
    private val sharedKeys: Boolean = true,
    private val saveVisibility: SaveVisibility = SaveVisibility.LIVE,
    var interleaveReads: Boolean = false,
) : Storage {
    private val strings = initial.toMutableMap()
    private val ints = mutableMapOf<String, Int>()
    private val stringFlows = mutableMapOf<String, MutableStateFlow<String?>>()
    private val intFlows = mutableMapOf<String, MutableStateFlow<Int?>>()

    /** When true, every save throws, as a full quota does. */
    var failWrites = false

    /** When true, asking for a flow throws. */
    var failReads = false

    /**
     * When set, every flow fails on collection with this throwable. Used to model a read
     * cancelled mid-flight (a `CancellationException`) rather than a storage failure.
     */
    var readFailure: Throwable? = null

    override fun saveString(key: String, value: String) {
        if (failWrites) throw IllegalStateException("quota exceeded")
        setString(key, value)
    }

    override fun savedStringFlow(key: String): Flow<String?> {
        readFailure?.let { failure -> return flow { throw failure } }
        if (failReads) throw IllegalStateException("storage unavailable")
        if (interleaveReads) {
            return flow {
                val snapshot = readString(key)
                yield()
                emit(snapshot)
            }
        }
        return if (saveVisibility == SaveVisibility.LIVE) {
            stringFlow(key).asStateFlow()
        } else {
            flow { emit(readString(key)) }
        }
    }

    override fun saveInt(key: String, value: Int) {
        if (failWrites) throw IllegalStateException("quota exceeded")
        setInt(key, value)
    }

    override fun savedIntFlow(key: String): Flow<Int?> {
        readFailure?.let { failure -> return flow { throw failure } }
        if (failReads) throw IllegalStateException("storage unavailable")
        return if (saveVisibility == SaveVisibility.LIVE) {
            intFlow(key).asStateFlow()
        } else {
            flow { emit(readInt(key)) }
        }
    }

    /**
     * Simulates a writer outside the code under test, such as another browser tab: updates the raw
     * string value and wakes live collectors. Never fails, whatever [failWrites] says.
     */
    fun writeExternally(key: String, value: String) {
        setString(key, value)
    }

    /** The raw string stored under [key], or null. */
    fun raw(key: String): String? = strings[key]

    private fun readString(key: String): String? = strings[key]

    private fun readInt(key: String): Int? = if (sharedKeys) strings[key]?.toIntOrNull() else ints[key]

    private fun setString(key: String, value: String) {
        strings[key] = value
        stringFlows[key]?.value = value
        if (sharedKeys) intFlows[key]?.value = value.toIntOrNull()
    }

    private fun setInt(key: String, value: Int) {
        if (sharedKeys) {
            setString(key, value.toString())
        } else {
            ints[key] = value
            intFlows[key]?.value = value
        }
    }

    private fun stringFlow(key: String) = stringFlows.getOrPut(key) { MutableStateFlow(readString(key)) }

    private fun intFlow(key: String) = intFlows.getOrPut(key) { MutableStateFlow(readInt(key)) }
}
