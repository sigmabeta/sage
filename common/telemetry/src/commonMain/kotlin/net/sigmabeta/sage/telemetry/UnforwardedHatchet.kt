package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.HatchetError
import net.sigmabeta.sage.logging.Severity

/**
 * A stack-tagged logger's own [write] step without the forwarding: the [TelemetryForwardingHatchet]
 * view the reporter logs through. It is a [Hatchet], so the tag still comes from the calling code.
 */
internal class UnforwardedHatchet(
    private val errors: () -> List<HatchetError>,
    private val write: (severity: Int, message: String) -> Unit,
) : Hatchet {
    override val recentErrors: List<HatchetError> get() = errors()

    override fun v(message: String) = write(Severity.VERBOSE, message)

    override fun d(message: String) = write(Severity.DEBUG, message)

    override fun i(message: String) = write(Severity.INFO, message)

    override fun w(message: String) = write(Severity.WARN, message)

    override fun e(message: String) = write(Severity.ERROR, message)

    override fun log(severity: Int, message: String) = write(severity, message)
}
