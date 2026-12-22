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
 * fails, consent is off unless the user chooses again in this launch. Storage failures are logged
 * through [hatchet] and never thrown.
 *
 * The last choice wins, in memory at once and in storage once saves have landed. A backend may land two
 * saves of one key in either order (DataStore), and another writer may change the key (a second browser
 * tab), so:
 *
 * - One save is in flight at a time. It has landed when storage changes to its value. A choice made
 *   meanwhile is saved then, or after [LANDING_TIMEOUT] if that never happens.
 * - Off is defended: until storage is known to have settled on it, a change to on is answered by saving
 *   off again. Once an on save has timed out it could land at any moment, so off is defended for the
 *   rest of the launch.
 * - On is never defended: with no save of ours in flight, a change to off is followed. So two writers
 *   can't answer each other forever.
 *
 * Where storage can't say who wrote a value, off wins. That costs a choice of on in two cases: an off
 * save that timed out lands after the user chose on, and another writer chooses on while off is
 * defended here. One case can't be told apart at all: another writer's off that arrives while an off
 * of ours is in flight counts as ours, so an on chosen here in that moment is saved over it.
 *
 * What this can't promise:
 *
 * - With two writers and saves landing out of order, an older on can land after the last off and win.
 * - After a failed read nothing is read back, so the order saves land in isn't checked. A choice of off
 *   is sure to hold for this launch only.
 * - An off whose save failed is retried only when storage next emits on.
 * - An on that storage is never seen to hold still holds for this launch, though storage says off: its
 *   save failed, or another writer's off landed over it before the on was seen.
 */
class StorageTelemetryConsent(
    private val storage: Storage,
    private val scope: CoroutineScope,
    hatchet: Hatchet,
) : TelemetryConsent {
    private val hatchet = hatchet.withoutTelemetry()

    /**
     * @property stored what storage last held; null until it has been read.
     * @property choice what the user chose, for as long as it overrides or defends [stored].
     * @property saving the save in flight, if any.
     * @property overtaken the off save during which storage emitted on. It may have landed unseen before that.
     * @property lateOn an on save timed out, so it may still land.
     * @property unreadable reading failed, so [stored] is only the off we assume and no save is read back.
     */
    private data class State(
        val stored: Boolean? = null,
        val choice: Boolean? = null,
        val saving: Save? = null,
        val overtaken: Save? = null,
        val lateOn: Boolean = false,
        val unreadable: Boolean = false,
    ) {
        val enabled: Boolean? get() = choice ?: stored

        /** Storage holds the choice, and no save of ours can change that. */
        private val isSettled: Boolean
            get() = choice == stored && !unreadable && (choice == true || !lateOn)

        /** With nothing in flight: lets go of a settled choice, and keeps any other without saving it. */
        fun settled(): State = if (isSettled) copy(choice = null) else this

        /** With nothing in flight: lets go of a settled choice, and saves any other. */
        fun next(): State = if (choice == null || isSettled) copy(choice = null) else copy(saving = Save(choice))

        /** After storage emits [value]. */
        fun read(value: Boolean): State = when {
            stored == null -> copy(stored = value).next()
            value == stored -> if (value) onAgain() else this
            else -> copy(stored = value).changed()
        }

        // Any write to a DataStore emits every key again, so this may say nothing about a save of ours.
        private fun onAgain(): State = when {
            // A chance to retry an opt-out that failed to save.
            saving == null && choice == false -> next()

            // Emissions can be conflated: that off may have landed unseen, with a late on over it.
            saving?.value == false -> copy(overtaken = saving)

            else -> this
        }

        // [stored] is new.
        private fun changed(): State = when {
            // On, over a choice of off: a late save or another writer.
            stored == true && choice == false -> copy(saving = Save(false))

            // On, while an earlier off is in flight: that off may still land.
            stored == true && saving?.value == false -> copy(overtaken = saving)

            // Off, and not ours: it wins over a choice of on, and is defended like one made here.
            stored == false && saving == null -> copy(choice = false).settled()

            // Our save landed.
            else -> copy(saving = null).next()
        }

        /** After [save] threw, or [timedOut] waiting for it to land. */
        fun ended(save: Save, timedOut: Boolean): State {
            if (saving !== save) return this
            val ended = copy(saving = null, lateOn = lateOn || (timedOut && save.value))
            // Trying the same value again at once would fail the same way; [read] retries an opt-out. An
            // overtaken save is not a failed one, and each retry takes another emission of on.
            return if (choice == save.value && overtaken !== save) ended else ended.next()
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

    private fun onStored(value: Boolean) = change { it.read(value) }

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
        // Not a suspending call, so a CancellationException from it is the storage's own failure.
        val accepted = containNonSuspending(hatchet, "consent save") { storage.saveBoolean(KEY, save.value) }
        if (!accepted) {
            change { it.ended(save, timedOut = false) }
            return
        }
        scope.launch {
            delay(LANDING_TIMEOUT)
            change { it.ended(save, timedOut = true) }
        }
    }

    companion object {
        const val KEY = "setting.telemetry.enabled"

        private val LANDING_TIMEOUT = 5.seconds
    }
}
