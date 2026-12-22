package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.android.logging.AndroidHatchet
import net.sigmabeta.sage.logging.Hatchet

/**
 * An Android app's logger: SAGE's [AndroidHatchet] (same output, same caller-derived tags, same error
 * ring) whose errors also go to [forwarder]. A subclass rather than a [TelemetryHatchet] wrapper, so
 * its errors keep one ring and its lines keep the calling code's tag.
 */
class TelemetryAndroidHatchet(
    enabled: Boolean,
    fallbackTag: String,
    private val forwarder: TelemetryErrorForwarder,
) : AndroidHatchet(enabled, fallbackTag),
    TelemetryForwardingHatchet {
    override val unforwarded: Hatchet = UnforwardedHatchet({ recentErrors }, ::logUnforwarded)

    override fun log(severity: Int, message: String) {
        super.log(severity, message)
        forwarder.forward(severity, message) { recentErrors }
    }

    private fun logUnforwarded(severity: Int, message: String) = super.log(severity, message)
}
