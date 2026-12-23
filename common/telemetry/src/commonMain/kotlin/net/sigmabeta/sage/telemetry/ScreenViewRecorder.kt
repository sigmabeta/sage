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
            // After a slow frame the delay can end before the collector hears of the next screen.
            if (shown.value == screen) telemetry.recordScreenView(screen)
        }
    }

    companion object {
        /** How long a screen must stay on display to count. */
        val SETTLE_TIME = 500.milliseconds
    }
}
