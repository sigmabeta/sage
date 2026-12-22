package net.sigmabeta.sage.telemetry

/** The browser's `navigator.platform` as the OS. It reports no model or ABI, so those are `unknown`. */
fun browserTelemetryDevice(): TelemetryDevice = TelemetryDevice(
    platform = TelemetryPlatform.WEB,
    osVersion = navigatorPlatform().orEmpty(),
    modelIdentifier = "",
    abi = "",
)

// Null outside a browser, where there may be no navigator.
private fun navigatorPlatform(): String? =
    js("typeof navigator === 'undefined' ? null : navigator.platform").unsafeCast<String?>()
