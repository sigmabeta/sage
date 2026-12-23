package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.time.Duration.Companion.milliseconds

/**
 * Records one `screen_view` for each screen the user gets to see, for an app with a navigation shell.
 *
 * A deep link, a browser URL or a restored route opens a shell on its first tab, then on the target's tab, then on
 * the target, within a few frames. Those steps are routes too, so a screen counts only once it has stayed for
 * [SETTLE_TIME]. The first screen waits for the stored consent as well: [Telemetry] would drop it before that.
 *
 * Building the target can also block the main thread for longer than that. The wait is then over before the shell has
 * had its turn to show the target, so the recorder gives the work queued behind it a moment more and looks again.
 */
class ScreenViewRecorder(
    private val telemetry: Telemetry,
    private val consent: TelemetryConsent,
) {
    /**
     * Follows [shown] until cancelled: the screen on display, as [Telemetry.recordScreenView] takes it, or null
     * while there is none. Follow one flow for the whole shell, sign-in screens included.
     */
    suspend fun follow(shown: StateFlow<Any?>) {
        shown.collectLatest { screen ->
            if (screen == null) return@collectLatest
            delay(SETTLE_TIME)
            consent.enabled.first()
            delay(CATCH_UP_TIME)
            // The next screen may be set already without this collector having heard of it.
            if (shown.value == screen) telemetry.recordScreenView(screen)
        }
    }

    companion object {
        /** How long a screen must stay on display to count. */
        val SETTLE_TIME = 500.milliseconds

        /** Short, but behind everything a blocked main thread has left to run. */
        private val CATCH_UP_TIME = 100.milliseconds
    }
}
