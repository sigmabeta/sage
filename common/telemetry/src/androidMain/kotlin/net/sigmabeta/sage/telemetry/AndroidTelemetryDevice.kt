package net.sigmabeta.sage.telemetry

import android.os.Build

/** This device's OS release, model name and primary ABI: coarse facts any app can read. */
fun androidTelemetryDevice(): TelemetryDevice = TelemetryDevice(
    platform = TelemetryPlatform.ANDROID,
    osVersion = Build.VERSION.RELEASE.orEmpty(),
    modelIdentifier = Build.MODEL.orEmpty(),
    abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty(),
)
