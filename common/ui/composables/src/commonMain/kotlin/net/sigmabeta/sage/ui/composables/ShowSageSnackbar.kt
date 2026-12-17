package net.sigmabeta.sage.ui.composables

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent

/**
 * How long [event] stays up: Material's own `showSnackbar` default. A plain message is
 * [SnackbarDuration.Short]; one with an action button is [SnackbarDuration.Indefinite], so the user
 * has time to act on it.
 */
fun snackbarDurationFor(event: SageEvent.ShowSnackbar): SnackbarDuration =
    if (event.actionDetails == null) SnackbarDuration.Short else SnackbarDuration.Indefinite

/**
 * Shows [event] and reports the outcome to the event's own action sink, for the duration
 * [snackbarDurationFor] picks: short for a plain message, indefinite when it has an action button.
 *
 * Suspends until the snackbar is gone. A click sends `clickAction` itself; a dismissal (swipe,
 * dismiss button, timeout or a later snackbar replacing it) sends
 * [SageAction.SnackbarDismissed] wrapping `clickAction`, which a screen may ignore. An event
 * without `actionDetails` has no sink, so nothing is sent either way. Cancelling the caller while
 * the snackbar shows removes it and sends nothing. Events queue in the host's order.
 */
suspend fun SnackbarHostState.showSageSnackbar(event: SageEvent.ShowSnackbar) {
    showSageSnackbar(event, snackbarDurationFor(event))
}

/**
 * Shows [event] for [duration] instead of the policy default, reporting the outcome to the event's
 * own action sink.
 *
 * Suspends until the snackbar is gone. A click sends `clickAction` itself; a dismissal (swipe,
 * dismiss button, timeout or a later snackbar replacing it) sends
 * [SageAction.SnackbarDismissed] wrapping `clickAction`, which a screen may ignore. An event
 * without `actionDetails` has no sink, so nothing is sent either way. Cancelling the caller while
 * the snackbar shows removes it and sends nothing. Events queue in the host's order.
 */
suspend fun SnackbarHostState.showSageSnackbar(
    event: SageEvent.ShowSnackbar,
    duration: SnackbarDuration,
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
