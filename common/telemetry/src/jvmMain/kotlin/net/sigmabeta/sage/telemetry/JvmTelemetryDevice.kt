package net.sigmabeta.sage.telemetry

/**
 * This machine's facts for a desktop app ([TelemetryPlatform.DESKTOP]) or a service
 * ([TelemetryPlatform.SERVER]): the OS name and version (`Linux 6.8.0`, `Mac OS X 15.1`) and the JVM's
 * `os.arch` as the ABI. A computer has no cheap, non-identifying model name, so it is sent as `unknown`.
 */
fun jvmTelemetryDevice(platform: TelemetryPlatform): TelemetryDevice = TelemetryDevice(
    platform = platform,
    osVersion = listOfNotNull(System.getProperty("os.name"), System.getProperty("os.version")).joinToString(" "),
    modelIdentifier = "",
    abi = System.getProperty("os.arch").orEmpty(),
)
