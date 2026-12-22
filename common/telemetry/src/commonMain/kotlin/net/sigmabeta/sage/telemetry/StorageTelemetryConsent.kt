package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.storage.common.booleanFlow
import net.sigmabeta.sage.storage.common.saveBoolean
import kotlin.time.Duration.Companion.seconds

/**
 * [TelemetryConsent] kept in [storage] under [KEY] as `true` or `false`. Nothing stored (or
 * anything else stored) reads as on: Telemetry is on by default.
 *
 * The stored value is read on [scope], so [isEnabled] is false until that first read lands. If the read
 * fails, consent is off unless the user chooses again in this launch.
 *
 * The last choice wins, in memory at once and in storage once saves have landed. A backend may land
 * two saves of one key in either order (DataStore), so only one save is in flight at a time: a choice
 * made meanwhile is saved when the first has been read back, or after [LANDING_TIMEOUT] if it never is.
 * Storage failures are logged through [hatchet] and never thrown.
 */
class StorageTelemetryConsent(
    private val storage: Storage,
    private val scope: CoroutineScope,
    hatchet: Hatchet,
) : TelemetryConsent {
    private val hatchet = hatchet.withoutTelemetry()

    /**
     * @property stored what storage last held; null until it has been read.
     * @property choice what the user chose here, until storage is known to hold it.
     * @property saving the save in flight, if any.
     * @property unreadable reading failed, so [stored] is only the off we assume and no save is read back.
     */
    private data class State(
        val stored: Boolean? = null,
        val choice: Boolean? = null,
        val saving: Save? = null,
        val unreadable: Boolean = false,
    ) {
        val enabled: Boolean? get() = choice ?: stored

        /** This state once nothing is in flight: with the save it still needs, or settled. */
        fun next(): State = when {
            choice == null -> this
            choice == stored && !unreadable -> copy(choice = null)
            else -> copy(saving = Save(choice))
        }
    }

    /** Compared by identity, so a late timeout can't end a newer save of the same value. */
    private class Save(val value: Boolean)

    private val state = MutableStateFlow(State())

    init {
        scope.launch {
            containFailure(this@StorageTelemetryConsent.hatchet, "consent read", onFailure = ::onUnreadable) {
                storage.booleanFlow(KEY, default = true).collect(::onStored)
            }
        }
    }

    override val enabled: Flow<Boolean> = state.mapNotNull { it.enabled }.distinctUntilChanged()

    override fun isEnabled(): Boolean = state.value.enabled == true

    override fun setEnabled(enabled: Boolean) = change { state ->
        val chosen = state.copy(choice = enabled)
        // Before the first read, the value it brings can't be told from this save landing, so it waits.
        if (state.stored == null || state.saving != null) chosen else chosen.next()
    }

    private fun onStored(value: Boolean) = change { state ->
        val read = state.copy(stored = value)
        // While another value is being saved, this is an older one. The choice stands.
        if (state.saving == null || state.saving.value == value) read.copy(saving = null).next() else read
    }

    private fun onUnreadable() = change { it.copy(stored = false, saving = null, unreadable = true).next() }

    /** Moves to the state [transform] gives, and starts its save if that is a new one. */
    private fun change(transform: (State) -> State) {
        while (true) {
            val before = state.value
            val after = transform(before)
            if (state.compareAndSet(before, after)) {
                after.saving?.takeIf { it !== before.saving }?.let(::save)
                return
            }
        }
    }

    private fun save(save: Save) {
        containFailure(hatchet, "consent save", onFailure = { abandon(save) }) {
            storage.saveBoolean(KEY, save.value)
            scope.launch {
                delay(LANDING_TIMEOUT)
                abandon(save)
            }
        }
    }

    /**
     * Stops waiting for [save], which may still land. A newer choice is saved even if storage seems to hold
     * it already; the same one is not tried again.
     */
    private fun abandon(save: Save) = change { state ->
        when {
            state.saving !== save -> state
            state.choice == save.value -> state.copy(saving = null)
            else -> state.copy(saving = state.choice?.let(::Save))
        }
    }

    companion object {
        const val KEY = "setting.telemetry.enabled"

        private val LANDING_TIMEOUT = 5.seconds
    }
}
