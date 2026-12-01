package net.sigmabeta.sage.ui.composables

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent

/**
 * Shows [event] and reports the outcome to the event's own action sink.
 *
 * Suspends until the snackbar is gone. A click sends `clickAction` itself; a dismissal (swipe,
 * dismiss button, timeout or a later snackbar replacing it) sends
 * [SageAction.SnackbarDismissed] wrapping `clickAction`, which a screen may ignore. An event
 * without `actionDetails` has no sink, so nothing is sent either way. Cancelling the caller while
 * the snackbar shows removes it and sends nothing. Events queue in the host's order.
 *
 * [duration] defaults to Material's own choice: short for a plain message, indefinite when there
 * is an action button.
 */
suspend fun SnackbarHostState.showSageSnackbar(
    event: SageEvent.ShowSnackbar,
    duration: SnackbarDuration = if (event.actionDetails == null) {
        SnackbarDuration.Short
    } else {
        SnackbarDuration.Indefinite
    },
) {
    val details = event.actionDetails
    val result = showSnackbar(
        message = event.message,
        actionLabel = details?.clickActionLabel,
        withDismissAction = event.withDismissAction,
        duration = duration,
    )

    if (details == null) return

    when (result) {
        SnackbarResult.ActionPerformed -> details.actionSink.sendAction(details.clickAction)
        SnackbarResult.Dismissed -> details.actionSink.sendAction(SageAction.SnackbarDismissed(details.clickAction))
    }
}
