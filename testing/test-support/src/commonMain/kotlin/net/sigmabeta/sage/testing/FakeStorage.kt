package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.yield
import net.sigmabeta.sage.storage.common.Storage

/** How a string key and an int key with the same name relate. Each value is a real backend's. */
enum class KeySharing {
    /** Two separate slots; neither save touches the other type (the file backend). */
    SEPARATE,

    /**
     * One slot of text. `saveInt` also moves the string flow, to the int's text; `saveString` does
     * not move the int flow (the browser backend).
     */
    SAVE_INT_MOVES_STRING_FLOW,

    /**
     * One typed slot. A save replaces the other type's value, and a flow of the replaced type
     * throws [ClassCastException] when collected (the DataStore backend).
     */
    ONE_TYPED_SLOT,
}

/** Whether a save is visible in a flow when the save call returns. */
enum class SaveVisibility {
    /** It is (the file and browser backends). */
    IMMEDIATE,

    /** It is not: saves queue until the test flushes them (the DataStore backend). */
    DEFERRED,
}

/** A save accepted by a [SaveVisibility.DEFERRED] storage and not yet landed. [value] is a String or an Int. */
data class PendingSave(val key: String, val value: Any)

/**
 * In-memory [Storage] with switchable failures. Flows are always live and never complete.
 *
 * @param initial raw text present before the first read. Under [KeySharing.SEPARATE] it seeds the
 * string slots only.
 * @param keySharing see [KeySharing]. The default is the browser's.
 * @param saveVisibility see [SaveVisibility].
 * @param interleaveReads when true, a string flow starts with the value as it was when the
 * collection began, yields once, then emits it and carries on live, so a second read-modify-write
 * can interleave between another caller's read and write (a lost-update race).
 */
class FakeStorage(
    initial: Map<String, String> = emptyMap(),
    private val keySharing: KeySharing = KeySharing.SAVE_INT_MOVES_STRING_FLOW,
    private val saveVisibility: SaveVisibility = SaveVisibility.IMMEDIATE,
    var interleaveReads: Boolean = false,
) : Storage {
    // SEPARATE: texts and ints. SAVE_INT_MOVES_STRING_FLOW: texts only (ints are parsed from it).
    // ONE_TYPED_SLOT: typed only, holding a String or an Int.
    private val texts = mutableMapOf<String, String>()
    private val ints = mutableMapOf<String, Int>()
    private val typed = mutableMapOf<String, Any>()
    private val stringFlows = mutableMapOf<String, MutableStateFlow<String?>>()
    private val intFlows = mutableMapOf<String, MutableStateFlow<Int?>>()
    private val slotFlows = mutableMapOf<String, MutableStateFlow<Any?>>()
    private val pending = mutableListOf<PendingSave>()

    init {
        if (keySharing == KeySharing.ONE_TYPED_SLOT) typed.putAll(initial) else texts.putAll(initial)
    }

    /** When true, a save throws at the call, as a full quota does. A save that throws is never queued. */
    var failWrites = false

    /** When true, asking for a string flow throws. Int flows are unaffected, see [failIntReads]. */
    var failReads = false

    /** When true, asking for an int flow throws. */
    var failIntReads = false

    /**
     * When set, every string flow fails on collection with this throwable. Used to model a read
     * cancelled mid-flight (a `CancellationException`) rather than a storage failure. Int flows are
     * unaffected, see [intReadFailure].
     */
    var readFailure: Throwable? = null

    /** The int-flow counterpart of [readFailure]. */
    var intReadFailure: Throwable? = null

    /** Saves accepted but not landed, oldest first. Always empty when saves are [SaveVisibility.IMMEDIATE]. */
    val pendingSaves: List<PendingSave> get() = pending.toList()

    override fun saveString(key: String, value: String) {
        if (failWrites) throw IllegalStateException("quota exceeded")
        accept(PendingSave(key, value))
    }

    override fun saveInt(key: String, value: Int) {
        if (failWrites) throw IllegalStateException("quota exceeded")
        accept(PendingSave(key, value))
    }

    override fun savedStringFlow(key: String): Flow<String?> {
        readFailure?.let { failure -> return flow { throw failure } }
        if (failReads) throw IllegalStateException("storage unavailable")
        val live = liveString(key)
        return if (interleaveReads) interleaved(key, live) else live
    }

    private fun interleaved(key: String, live: Flow<String?>): Flow<String?> = flow {
        val snapshot = currentString(key)
        yield()
        emit(snapshot)
        // The live flow replays its current value first; skip it if it is what we just emitted.
        var last = snapshot
        live.collect { value ->
            if (value != last) {
                emit(value)
                last = value
            }
        }
    }

    override fun savedIntFlow(key: String): Flow<Int?> {
        intReadFailure?.let { failure -> return flow { throw failure } }
        if (failIntReads) throw IllegalStateException("storage unavailable")
        return liveInt(key)
    }

    /** Lands every pending save in the order it was made. */
    fun flushSaves() {
        flushSaves(pending.indices.toList())
    }

    /** Lands the pending save at [index] (see [pendingSaves]); the rest stay pending. */
    fun flushSave(index: Int) {
        flushSaves(listOf(index))
    }

    /**
     * Lands the pending saves at the indices in [order], in that order, so a test can make an
     * earlier save of one key land after a later one. Saves not listed stay pending, in order.
     * Indices refer to [pendingSaves] as it is now; a bad or repeated index fails and lands nothing.
     */
    fun flushSaves(order: List<Int>) {
        require(order.all { it in pending.indices }) {
            "Pending save index out of range in $order (size ${pending.size})"
        }
        require(order.toSet().size == order.size) { "Repeated pending save index in $order" }
        val chosen = order.map { pending[it] }
        val kept = pending.filterIndexed { index, _ -> index !in order }
        pending.clear()
        pending.addAll(kept)
        chosen.forEach(::land)
    }

    /**
     * Simulates a writer outside the code under test, such as another browser tab: sets the raw
     * text and wakes live collectors, like the browser backend's external-change hook. Lands at once
     * and never fails, whatever [failWrites] and the save visibility say.
     */
    fun writeExternally(key: String, value: String) {
        when (keySharing) {
            KeySharing.SEPARATE -> landString(key, value)

            KeySharing.SAVE_INT_MOVES_STRING_FLOW -> {
                texts[key] = value
                stringFlows[key]?.value = value
                intFlows[key]?.value = value.toIntOrNull()
            }

            KeySharing.ONE_TYPED_SLOT -> landString(key, value)
        }
    }

    /** The raw text stored under [key], or null. Saves still pending are not included. */
    fun raw(key: String): String? =
        if (keySharing == KeySharing.ONE_TYPED_SLOT) typed[key]?.toString() else texts[key]

    private fun accept(save: PendingSave) {
        if (saveVisibility == SaveVisibility.DEFERRED) pending += save else land(save)
    }

    private fun land(save: PendingSave) {
        when (val value = save.value) {
            is String -> landString(save.key, value)
            is Int -> landInt(save.key, value)
        }
    }

    private fun landString(key: String, value: String) {
        when (keySharing) {
            KeySharing.SEPARATE, KeySharing.SAVE_INT_MOVES_STRING_FLOW -> {
                texts[key] = value
                stringFlows[key]?.value = value
            }

            KeySharing.ONE_TYPED_SLOT -> {
                typed[key] = value
                slotFlows[key]?.value = value
            }
        }
    }

    private fun landInt(key: String, value: Int) {
        when (keySharing) {
            KeySharing.SEPARATE -> {
                ints[key] = value
                intFlows[key]?.value = value
            }

            KeySharing.SAVE_INT_MOVES_STRING_FLOW -> {
                texts[key] = value.toString()
                intFlows[key]?.value = value
                stringFlows[key]?.value = value.toString()
            }

            KeySharing.ONE_TYPED_SLOT -> {
                typed[key] = value
                slotFlows[key]?.value = value
            }
        }
    }

    private fun currentString(key: String): String? =
        if (keySharing == KeySharing.ONE_TYPED_SLOT) typed[key].asStringFor(key) else texts[key]

    private fun currentInt(key: String): Int? = when (keySharing) {
        KeySharing.SEPARATE -> ints[key]
        KeySharing.SAVE_INT_MOVES_STRING_FLOW -> texts[key]?.toIntOrNull()
        KeySharing.ONE_TYPED_SLOT -> typed[key].asIntFor(key)
    }

    private fun liveString(key: String): Flow<String?> =
        if (keySharing == KeySharing.ONE_TYPED_SLOT) {
            slotFlow(key).map { it.asStringFor(key) }
        } else {
            stringFlows.getOrPut(key) { MutableStateFlow(texts[key]) }.asStateFlow()
        }

    private fun liveInt(key: String): Flow<Int?> =
        if (keySharing == KeySharing.ONE_TYPED_SLOT) {
            slotFlow(key).map { it.asIntFor(key) }
        } else {
            intFlows.getOrPut(key) { MutableStateFlow(currentInt(key)) }.asStateFlow()
        }

    private fun slotFlow(key: String) = slotFlows.getOrPut(key) { MutableStateFlow(typed[key]) }

    private fun Any?.asStringFor(key: String): String? = when (this) {
        null -> null
        is String -> this
        else -> throw ClassCastException("Key $key holds an Int, not a String")
    }

    private fun Any?.asIntFor(key: String): Int? = when (this) {
        null -> null
        is Int -> this
        else -> throw ClassCastException("Key $key holds a String, not an Int")
    }
}
