package net.sigmabeta.sage.telemetry

/**
 * The endpoint this build was given, from the `globalThis.sageTelemetry` that `telemetry-config.js` sets. `sage.js.app`
 * generates that script with `sageJsApp { telemetryEndpoint = true }`, and the global and its keys are a contract with
 * the plugin's `renderTelemetryScript`. Blank if the page didn't load the script or the global isn't what it sets.
 */
fun browserTelemetryEndpoint(): TelemetryEndpoint {
    val config = js("typeof globalThis === 'undefined' ? null : globalThis.sageTelemetry")
    return if (config == null) endpointOf(null, null) else endpointOf(config.url as? String, config.token as? String)
}
