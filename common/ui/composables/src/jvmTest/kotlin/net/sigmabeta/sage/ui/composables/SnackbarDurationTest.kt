package net.sigmabeta.sage.ui.composables

import androidx.compose.material3.SnackbarDuration
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class SnackbarDurationTest {
    @Test
    fun `a plain message is short`() {
        assertEquals(SnackbarDuration.Short, snackbarDurationFor(event(actionDetails = null)))
    }

    @Test
    fun `a message with an action stays until the user acts on it`() {
        val details = SageEvent.ShowSnackbar.SnackbarActionDetails(
            actionSink = ActionSink { },
            clickAction = SageAction.Resume,
            clickActionLabel = "Undo",
        )

        assertEquals(SnackbarDuration.Indefinite, snackbarDurationFor(event(actionDetails = details)))
    }

    private fun event(actionDetails: SageEvent.ShowSnackbar.SnackbarActionDetails?) =
        SageEvent.ShowSnackbar(
            message = "Saved",
            withDismissAction = false,
            actionDetails = actionDetails,
            source = "test",
        )
}
