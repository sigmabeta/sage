package net.sigmabeta.sage.telemetry

import android.content.Context
import java.io.IOException
import java.util.Properties

/** The asset `sage.android.app` writes. Its name and keys are a contract with that plugin's `renderTelemetryAsset`. */
internal const val TELEMETRY_ASSET = "telemetry.properties"

private const val URL = "url"
private const val TOKEN = "token"

/**
 * The endpoint this build was given, from the `telemetry.properties` asset that `sage.android.app` packages with
 * `sageAndroidApp { telemetryEndpoint = true }`. Blank without that asset, or with one it can't read. It reads the
 * disk, so call it once and provide the result through the app's graph.
 */
fun androidTelemetryEndpoint(context: Context): TelemetryEndpoint = telemetryEndpoint(context.readTelemetryAsset())

private fun Context.readTelemetryAsset(): String? = try {
    assets.open(TELEMETRY_ASSET).use { it.reader().readText() }
} catch (_: IOException) {
    null
}

/** The endpoint in the text of [TELEMETRY_ASSET], null when there is none. */
internal fun telemetryEndpoint(asset: String?): TelemetryEndpoint {
    val values = Properties()
    try {
        values.load(asset.orEmpty().reader())
    } catch (_: IllegalArgumentException) {
        // A malformed \u escape: treat the whole asset as unreadable, not as whatever came before it.
        values.clear()
    }
    return endpointOf(values.getProperty(URL), values.getProperty(TOKEN))
}
