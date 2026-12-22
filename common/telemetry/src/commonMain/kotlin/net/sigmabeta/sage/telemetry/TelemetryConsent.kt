package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * **Telemetry consent**: whether this installation sends **Telemetry**. While it is off nothing is
 * recorded, and the reporter clears its queue on its next flush.
 */
interface TelemetryConsent {
    /** The stored choice, now and after each change. Emits once the stored value has been read. */
    val enabled: Flow<Boolean>

    /**
     * The latest known choice, without suspending: the reporter's consent check. False until the
     * stored value has been read, so nothing is recorded before the app knows the user's choice.
     */
    fun isEnabled(): Boolean

    /** Stores [enabled]; [isEnabled] reflects it at once. */
    fun setEnabled(enabled: Boolean)
}

/** A server's consent: always on, because a server has no user to ask. [setEnabled] does nothing. */
object AlwaysOnTelemetryConsent : TelemetryConsent {
    override val enabled: Flow<Boolean> = flowOf(true)

    override fun isEnabled(): Boolean = true

    override fun setEnabled(enabled: Boolean) = Unit
}
