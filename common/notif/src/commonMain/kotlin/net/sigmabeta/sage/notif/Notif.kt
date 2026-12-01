package net.sigmabeta.sage.notif

import kotlinx.serialization.Serializable
import net.sigmabeta.sage.appcomm.GenericAction

/**
 * One in-app notification, shown until dismissed (or, for [isOneTime] notices, until the next
 * launch). The app supplies the [title] and [category] types; they are stored through the
 * serializers handed to [StorageNotifManager].
 *
 * The stored JSON object has the keys `id`, `title`, `description`, `category`, `isOneTime`,
 * `actionLabel` and `action`. On reading, `isOneTime`, `actionLabel` and `action` may be absent.
 */
@Serializable
data class Notif<T, C>(
    val id: Long,
    val title: T,
    val description: String,
    val category: C,
    val isOneTime: Boolean = false,
    val actionLabel: String = "",
    val action: GenericAction? = null,
)
