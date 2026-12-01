package net.sigmabeta.sage.notif

import kotlinx.serialization.Serializable

/** The set of active notifications, keyed by [Notif.id]. Stored as `{"notifs":{"<id>":{...}}}`. */
@Serializable
data class NotifState<T, C>(
    val notifs: Map<Long, Notif<T, C>> = emptyMap(),
)
