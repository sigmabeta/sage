package net.sigmabeta.sage.notif

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage

/**
 * A [NotifManager] that keeps the active notifications as one JSON string in [storage] under
 * [storageKey].
 *
 * - **In-memory state is authoritative.** [addNotif] and [removeNotif] change [notifState] at once.
 *   The stored copy follows, and is never read again after the first load.
 * - **Load once.** The first emission of the stored value is the load. Notifications marked
 *   [Notif.isOneTime] in it are dropped. Anything added while the load was in flight is kept, and
 *   anything removed in that time stays removed.
 * - **Writes wait for the load**, so an early add cannot replace stored notifications that have
 *   not been read yet. After the load, the latest state is saved from a single coroutine, so
 *   quick successive changes need not each be saved, and a save that is not yet visible or lands
 *   late (see the storage contract) only ever carries the state of the moment it was made.
 *   Nothing is saved at startup unless the load changed something.
 * - **Failures never escape.** If the stored value cannot be read or decoded, it is logged and the
 *   manager starts empty, and the stored value is left alone until the next add or remove writes
 *   the in-memory state over it. A failed save is logged and the next change saves again.
 *
 * Apps supply the title and category types through [titleSerializer] and [categorySerializer],
 * normally the generated `serializer()` of a `@Serializable` enum. Reading ignores unknown keys;
 * writing includes defaults, so older readers that require `isOneTime` and `actionLabel` still work.
 *
 * Needs a [scope] that outlives the manager. Not for use from a scope that is already cancelled.
 */
class StorageNotifManager<T, C>(
    private val storage: Storage,
    scope: CoroutineScope,
    private val hatchet: Hatchet,
    private val storageKey: String,
    titleSerializer: KSerializer<T>,
    categorySerializer: KSerializer<C>,
) : NotifManager<T, C> {
    private val stateSerializer = NotifState.serializer(titleSerializer, categorySerializer)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Everything that changes together. [removedWhileLoading] holds the ids removed before the
     * load finished, and is null once it has. Changing both in one atomic step is what stops a
     * removal that finds nothing in memory yet from being undone by the merge.
     */
    private data class Held<T, C>(
        val state: NotifState<T, C>,
        val removedWhileLoading: Set<Long>?,
    )

    /**
     * [NotifState] as seen through the one atomic value, rather than a second flow copied from it:
     * a copy could publish out of order, and guarding one with a lock would hang a collector that
     * changes notifications from inside an update.
     */
    @OptIn(ExperimentalForInheritanceCoroutinesApi::class)
    private class HeldStateFlow<T, C>(private val held: StateFlow<Held<T, C>>) : StateFlow<NotifState<T, C>> {
        override val value: NotifState<T, C> get() = held.value.state

        override val replayCache: List<NotifState<T, C>> get() = listOf(value)

        override suspend fun collect(collector: FlowCollector<NotifState<T, C>>): Nothing {
            held.map { it.state }.distinctUntilChanged().collect(collector)
            error("A StateFlow never completes")
        }
    }

    private val held = MutableStateFlow(Held(NotifState<T, C>(), emptySet()))
    override val notifState: StateFlow<NotifState<T, C>> = HeldStateFlow(held)

    init {
        scope.launch {
            var persisted = load()
            notifState.collect { state ->
                if (state != persisted && save(state)) persisted = state
            }
        }
    }

    override fun addNotif(notif: Notif<T, C>) {
        held.update { it.copy(state = it.state.copy(notifs = it.state.notifs + (notif.id to notif))) }
    }

    override fun removeNotif(id: Long) {
        held.update {
            Held(
                state = it.state.copy(notifs = it.state.notifs - id),
                removedWhileLoading = it.removedWhileLoading?.plus(id),
            )
        }
    }

    /** Reads the stored state once, merges it in, and returns what storage is believed to hold. */
    private suspend fun load(): NotifState<T, C> {
        val stored = readStored()
        val kept = stored.notifs.filterNot { it.value.isOneTime }
        held.update { current ->
            val removed = current.removedWhileLoading.orEmpty()
            Held(
                state = NotifState(kept.filterKeys { it !in removed } + current.state.notifs),
                removedWhileLoading = null,
            )
        }
        return stored
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun readStored(): NotifState<T, C> {
        val raw = try {
            storage.savedStringFlow(storageKey).first()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            hatchet.e("Error reading notifs from storage: ${ex.message}")
            null
        }
        return if (raw == null) NotifState() else decode(raw)
    }

    private fun decode(raw: String): NotifState<T, C> = try {
        json.decodeFromString(stateSerializer, raw)
    } catch (ex: IllegalArgumentException) {
        hatchet.e("Error decoding notifs from storage: ${ex.message}")
        NotifState()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun save(state: NotifState<T, C>): Boolean = try {
        storage.saveString(storageKey, json.encodeToString(stateSerializer, state))
        true
    } catch (ex: CancellationException) {
        throw ex
    } catch (ex: Exception) {
        hatchet.e("Error saving notifs to storage: ${ex.message}")
        false
    }
}
