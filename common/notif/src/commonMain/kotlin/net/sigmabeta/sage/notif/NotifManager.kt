package net.sigmabeta.sage.notif

import kotlinx.coroutines.flow.StateFlow

/** Owns the active in-app notifications. [T] is the title type, [C] the category type. */
interface NotifManager<T, C> {
    val notifState: StateFlow<NotifState<T, C>>

    /** Add a notification, replacing any that has the same id. */
    fun addNotif(notif: Notif<T, C>)

    /** Remove the notification with this id. Safe when it doesn't exist. */
    fun removeNotif(id: Long)
}
