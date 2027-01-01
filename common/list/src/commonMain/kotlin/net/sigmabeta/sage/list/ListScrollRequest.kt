package net.sigmabeta.sage.list

import kotlin.uuid.Uuid

/**
 * Asks a list or grid screen to bring the row with [dataId] into view, optionally focusing it.
 *
 * The row goes to the top of the viewport. With [onlyIfHidden] the list moves only as far as it must: a
 * wholly visible row stays where it is, a row that an edge cuts off moves just until it is whole at that
 * edge (one taller than the viewport goes to its top), and a row out of view goes to the top. What the
 * screen's content padding covers counts as hidden.
 *
 * Create a new request for each scroll: [id] distinguishes two requests with the same fields, so a
 * screen can tell a later request from one it already carried out. Pass it to a screen's
 * `scrollRequest` parameter and **drop it from your state** in the screen's
 * `onScrollRequestHandled` callback. Dropping it there is what completes the request. Until you
 * do, the screen remembers the handled [id] in its own state, so it is not carried out again on
 * recomposition or changed rows; that id is saved state, so it also holds across restoration when
 * the screen's state is kept (as a navigator's saveable state holder does) and across
 * `AdaptiveListScreen` switching between a list and a grid. A screen shown again without kept
 * state and with the request still in your state can carry a request you did not drop out again.
 *
 * A request whose row is not in the list yet waits; the screen reports it handled when it carries
 * the request out or drops it because the user took over scrolling. A request is a plain immutable
 * state value a ViewModel can hold alongside its list state.
 */
data class ListScrollRequest(
    val dataId: Long,
    val onlyIfHidden: Boolean = false,
    val focus: Boolean = false,
    val id: String = Uuid.random().toString(),
)
