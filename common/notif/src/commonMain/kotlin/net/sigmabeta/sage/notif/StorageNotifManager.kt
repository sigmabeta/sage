package net.sigmabeta.sage.notif

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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

    private val mutableNotifState = MutableStateFlow(NotifState<T, C>())
    override val notifState: StateFlow<NotifState<T, C>> = mutableNotifState.asStateFlow()

    // Ids removed before the load finished; null once it has. Written before the state change it
    // belongs to, and read again on every retry of the merge, so a removal cannot be lost.
    private val removedWhileLoading = MutableStateFlow<Set<Long>?>(emptySet())

    init {
        scope.launch {
            var persisted = load()
            mutableNotifState.collect { state ->
                if (state != persisted && save(state)) persisted = state
            }
        }
    }

    override fun addNotif(notif: Notif<T, C>) {
        mutableNotifState.update { it.copy(notifs = it.notifs + (notif.id to notif)) }
    }

    override fun removeNotif(id: Long) {
        removedWhileLoading.update { it?.plus(id) }
        mutableNotifState.update { it.copy(notifs = it.notifs - id) }
    }

    /** Reads the stored state once, merges it in, and returns what storage is believed to hold. */
    private suspend fun load(): NotifState<T, C> {
        val stored = readStored()
        val kept = stored.notifs.filterNot { it.value.isOneTime }
        mutableNotifState.update { current ->
            val removed = removedWhileLoading.value.orEmpty()
            NotifState(kept.filterKeys { it !in removed } + current.notifs)
        }
        removedWhileLoading.value = null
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
            return NotifState()
        }

        if (raw == null) return NotifState()

        return try {
            json.decodeFromString(stateSerializer, raw)
        } catch (ex: IllegalArgumentException) {
            hatchet.e("Error decoding notifs from storage: ${ex.message}")
            NotifState()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun save(state: NotifState<T, C>): Boolean {
        return try {
            storage.saveString(storageKey, json.encodeToString(stateSerializer, state))
            true
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            hatchet.e("Error saving notifs to storage: ${ex.message}")
            false
        }
    }
}
