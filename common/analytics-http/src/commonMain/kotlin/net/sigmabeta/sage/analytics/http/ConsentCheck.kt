package net.sigmabeta.sage.analytics.http

import net.sigmabeta.sage.logging.Hatchet

/**
 * Asks the app's consent lambda, which may throw (it often reads settings storage). A throw is logged
 * and treated as "unknown": nothing is recorded, and a flush neither sends nor clears the queue, so a
 * transient failure can't delete events the user agreed to send.
 */
internal class ConsentCheck(
    private val consent: () -> Boolean,
    private val hatchet: Hatchet,
) {
    /** The answer, or null when the lambda threw. */
    fun state(): Boolean? = contained<Boolean?>(hatchet, "consent check", fallback = null) { consent() }

    /** True only when consent was positively given. */
    fun granted(): Boolean = state() == true
}
