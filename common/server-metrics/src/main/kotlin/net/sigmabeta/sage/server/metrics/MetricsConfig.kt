package net.sigmabeta.sage.server.metrics

import net.sigmabeta.sage.server.EnvReader

/**
 * Where a [SageMetrics] exposition listener binds, and whether it runs at all.
 *
 * The variable names and defaults are shared by every SAGE app on purpose, so a deployment's
 * scrape configuration and its documentation copy across unchanged: [PORT_VARIABLE] (default
 * [DEFAULT_PORT], `off` in any case disables the listener so nothing binds) and [BIND_HOST_VARIABLE]
 * (default [DEFAULT_BIND_HOST], loopback; anything else exposes the endpoint to the network).
 *
 * A [port] of `0` asks the operating system for a free port, which a test or an embedded case can
 * read back from [SageMetrics.listeningPort].
 */
data class MetricsConfig(
    /** The port to bind, or null when the listener is disabled. */
    val port: Int? = DEFAULT_PORT,
    /** The host or address to bind. */
    val bindHost: String = DEFAULT_BIND_HOST,
) {
    /** Whether the exposition listener runs. */
    val enabled: Boolean get() = port != null

    /** Reads the shared variables from [env]; unset or unusable values give the defaults. */
    companion object {
        /** The variable holding the port, or `off`. */
        const val PORT_VARIABLE: String = "SAGE_METRICS_PORT"

        /** The variable holding the bind host. */
        const val BIND_HOST_VARIABLE: String = "SAGE_METRICS_BIND_HOST"

        /** The port used when [PORT_VARIABLE] is unset. */
        const val DEFAULT_PORT: Int = 9464

        /** The bind host used when [BIND_HOST_VARIABLE] is unset: loopback only. */
        const val DEFAULT_BIND_HOST: String = "127.0.0.1"

        private const val OFF = "off"

        fun fromEnv(env: EnvReader): MetricsConfig {
            val rawPort = env.text(PORT_VARIABLE)?.trim()
            return MetricsConfig(
                port = if (rawPort.equals(OFF, ignoreCase = true)) null else env.port(PORT_VARIABLE, DEFAULT_PORT),
                bindHost = env.text(BIND_HOST_VARIABLE, DEFAULT_BIND_HOST),
            )
        }
    }
}
