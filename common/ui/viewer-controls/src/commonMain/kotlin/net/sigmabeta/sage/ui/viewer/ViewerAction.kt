package net.sigmabeta.sage.ui.viewer

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.pagestrip.TurnDirection

/** What the reader did in the viewer, as its composables send it. Pass each to [ViewerControls.handleAction]. */
sealed class ViewerAction : SageAction() {
    /** Tapped the document, or the page of a [ViewerError], away from any button. */
    data object ScreenTapped : ViewerAction()

    /** Tapped the Turn button for [direction]; the strip Turns by itself. */
    data class TurnButtonTapped(val direction: TurnDirection) : ViewerAction()

    /** Pressed a Turn key, as a page-turning pedal does; the strip Turns by itself. */
    data class TurnKeyPressed(val direction: TurnDirection) : ViewerAction()

    /** The strip zoomed in past its fitted size, or is back at it. Also sent once when a strip is first shown. */
    data class ZoomChanged(val isZoomed: Boolean) : ViewerAction()
}
