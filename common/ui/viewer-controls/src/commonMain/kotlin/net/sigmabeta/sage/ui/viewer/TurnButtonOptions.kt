package net.sigmabeta.sage.ui.viewer

/** The default test tag of the Turn button that goes back. */
const val TURN_PREVIOUS_TAG = "sage.viewer.turn.previous"

/** The default test tag of the Turn button that goes on. */
const val TURN_NEXT_TAG = "sage.viewer.turn.next"

/**
 * What an app says about its Turn buttons.
 *
 * @property previousDescription what accessibility services announce for the button that goes back,
 *   from the app's string table; null announces an unnamed button.
 * @property nextDescription the same for the button that goes on.
 */
data class TurnButtonOptions(
    val previousTag: String = TURN_PREVIOUS_TAG,
    val nextTag: String = TURN_NEXT_TAG,
    val previousDescription: String? = null,
    val nextDescription: String? = null,
)
