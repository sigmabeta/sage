package net.sigmabeta.sage.telemetry

private const val URL_VARIABLE = "SAGE_TELEMETRY_URL"
private const val TOKEN_VARIABLE = "SAGE_TELEMETRY_TOKEN"

/**
 * A server's endpoint, from `SAGE_TELEMETRY_URL` and `SAGE_TELEMETRY_TOKEN` in its running environment. [environment]
 * gives a variable's value or null: `System::getenv`, or a map in a test. Blank when the variables are unset.
 *
 * The names differ from the build-time ones on purpose, so a server's environment can't reach an app build. A server
 * that starts builds itself must not use this, but read its endpoint from its configuration file.
 */
fun serverTelemetryEndpoint(environment: (String) -> String?): TelemetryEndpoint =
    endpointOf(environment(URL_VARIABLE), environment(TOKEN_VARIABLE))
