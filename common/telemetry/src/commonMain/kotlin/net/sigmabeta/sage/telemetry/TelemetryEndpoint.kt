package net.sigmabeta.sage.telemetry

/**
 * Where **Telemetry** goes: the collector's OTLP/HTTP logs [url] and its write [token], both
 * supplied by the build (an app) or by the running configuration (a server). A blank [url] turns
 * reporting off entirely; a dev or malformed build sends nothing even when [url] is set.
 * [toString] never shows the token.
 */
class TelemetryEndpoint(val url: String, val token: String) {
    /** True when no endpoint was configured, which binds the no-op reporter. */
    val isBlank: Boolean get() = url.isBlank()

    override fun toString(): String =
        "TelemetryEndpoint(url=${url.ifBlank { "<blank>" }}, token=${if (token.isBlank()) "<blank>" else "***"})"
}

/** The endpoint a platform's reader found, blank where a value is missing. Surrounding whitespace is dropped. */
internal fun endpointOf(url: String?, token: String?) = TelemetryEndpoint(url.orEmpty().trim(), token.orEmpty().trim())
