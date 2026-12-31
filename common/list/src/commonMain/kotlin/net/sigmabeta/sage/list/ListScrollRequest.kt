package net.sigmabeta.sage.list

import kotlin.uuid.Uuid

/**
 * Asks a list or grid screen to bring the row with [dataId] into view, optionally focusing it.
 *
 * Create a new request for each scroll: [id] distinguishes two requests with the same fields, so a
 * screen can tell a later request from one it already carried out. Pass it to a screen's
 * `scrollRequest` parameter and drop it from your state when the screen calls its handled callback.
 * A request whose row is not in the list yet waits; the screen reports it handled once it carries
 * the request out or drops it because the user took over scrolling.
 *
 * A request is a plain state value a ViewModel can hold alongside its list state.
 */
data class ListScrollRequest(
    val dataId: Long,
    val onlyIfHidden: Boolean = false,
    val focus: Boolean = false,
    val id: String = Uuid.random().toString(),
) {
    /**
     * True once a list screen has carried out or dropped this request. Screens never act on a
     * handled request again; callers should treat it as read-only.
     */
    var handled: Boolean = false
}
