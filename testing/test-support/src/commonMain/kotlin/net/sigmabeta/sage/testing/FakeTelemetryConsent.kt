package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import net.sigmabeta.sage.telemetry.TelemetryConsent

/**
 * An in-memory [TelemetryConsent], already loaded unless [loaded] is false. [stored] is what a real store would
 * hold, so a test can re-read it after driving the UI; [setEnabledCalls] records every write.
 *
 * Until it has loaded, [isEnabled] is false and [enabled] emits nothing, as the contract says. [finishLoading] or a
 * [setEnabled] ends that.
 */
class FakeTelemetryConsent(initial: Boolean = true, loaded: Boolean = true) : TelemetryConsent {
    private val known = MutableStateFlow(if (loaded) initial else null)

    /** The value as stored. */
    var stored: Boolean = initial
        private set

    val setEnabledCalls: MutableList<Boolean> = mutableListOf()

    override val enabled: Flow<Boolean> = known.filterNotNull()

    override fun isEnabled(): Boolean = known.value == true

    override fun setEnabled(enabled: Boolean) {
        setEnabledCalls += enabled
        stored = enabled
        known.value = enabled
    }

    /** The stored value has been read. */
    fun finishLoading() {
        known.value = stored
    }
}
