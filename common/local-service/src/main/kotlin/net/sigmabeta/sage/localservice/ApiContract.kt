package net.sigmabeta.sage.localservice

/**
 * The API version a service and its clients agree on, and the response header that carries it. The service sends
 * [versionHeader] on every response; a client refuses any response whose header is not [version] before reading
 * anything else from it, so an incompatible service is reported rather than misread.
 *
 * @param versionHeader the header name, such as `My-App-Api-Version`.
 * @param peer what to call the service in [ApiVersionError] messages.
 */
data class ApiContract(
    val versionHeader: String,
    val version: String = "1",
    val peer: String = "the service",
) {
    /** Throws [ApiVersionError] unless [received] (the header's value, null when absent) is [version]. */
    fun check(received: String?) {
        if (received != version) throw ApiVersionError(version, received.orEmpty(), peer)
    }
}

/** The service speaks API version [serviceVersion] (empty when it sent none); this client speaks [clientVersion]. */
class ApiVersionError(val clientVersion: String, val serviceVersion: String, peer: String = "the service") :
    Exception(
        "$peer speaks API version ${serviceVersion.ifEmpty { "unknown" }}; " +
            "this program speaks version $clientVersion",
    )
