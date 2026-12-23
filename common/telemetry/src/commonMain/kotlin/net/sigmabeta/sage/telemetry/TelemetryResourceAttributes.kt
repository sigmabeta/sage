package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.http.TelemetryValue

/** Which app sends the **Events**: the `app.platform` resource attribute. */
enum class TelemetryPlatform(val wireName: String) {
    ANDROID("android"),
    DESKTOP("desktop"),
    WEB("web"),

    /** A long-running service. It has no user, so it sends no `app_open`. */
    SERVER("server"),
}

/**
 * The facts about the running device that each platform can read cheaply: its OS version, its
 * model identifier and its primary ABI. Coarse on purpose, never personal; a blank fact is sent
 * as `unknown`.
 */
data class TelemetryDevice(
    val platform: TelemetryPlatform,
    val osVersion: String,
    val modelIdentifier: String,
    val abi: String,
)

/** The version of the shared Event vocabulary, sent as `telemetry.schema_version`. */
internal const val TELEMETRY_SCHEMA_VERSION = 1L

/**
 * The OTLP resource attributes Telemetry adds to the reporter's built-in ones (service, version,
 * Install id, build): exactly `session.id`, `app.platform`, `os.version`,
 * `device.model.identifier`, `device.abi` and `telemetry.schema_version`. Nothing else is added.
 */
internal fun telemetryResourceAttributes(
    session: TelemetrySession,
    device: TelemetryDevice,
): Map<String, TelemetryValue> =
    linkedMapOf(
        "session.id" to TelemetryValue.Text(session.id),
        "app.platform" to TelemetryValue.Text(device.platform.wireName),
        "os.version" to TelemetryValue.Text(device.osVersion.orUnknown()),
        "device.model.identifier" to TelemetryValue.Text(device.modelIdentifier.orUnknown()),
        "device.abi" to TelemetryValue.Text(device.abi.orUnknown()),
        "telemetry.schema_version" to TelemetryValue.Integer(TELEMETRY_SCHEMA_VERSION),
    )

/** What a device fact the platform can't tell is sent as. */
internal const val UNKNOWN_DEVICE_FACT = "unknown"

private fun String.orUnknown(): String = trim().ifEmpty { UNKNOWN_DEVICE_FACT }
