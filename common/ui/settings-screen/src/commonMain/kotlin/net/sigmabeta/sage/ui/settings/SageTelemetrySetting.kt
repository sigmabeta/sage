package net.sigmabeta.sage.ui.settings

import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.ui.SageStringId

/**
 * Opts the shared settings screen into the Privacy section and its one Telemetry switch.
 *
 * @property consent The installation's **Telemetry consent** the row reads and writes.
 * @property captionId The app's caption under "Share usage and crash data", naming what the app
 *   never sends.
 */
class SageTelemetrySetting(
    val consent: TelemetryConsent,
    val captionId: SageStringId,
)
