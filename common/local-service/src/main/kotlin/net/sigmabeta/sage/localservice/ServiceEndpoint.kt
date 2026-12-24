package net.sigmabeta.sage.localservice

import java.net.URI

/** Where a client reaches a service. */
sealed class ServiceEndpoint {
    /** Something to name in an error: the socket path or the URL, never a token. */
    abstract val where: String

    /** The full URL of [path] (which starts with `/`); a local socket uses `localhost` as the host. */
    abstract fun urlOf(path: String): String

    /** The service's Unix socket on this machine; no credentials. */
    data class Local(val socket: String) : ServiceEndpoint() {
        override val where: String get() = socket

        override fun urlOf(path: String): String = "http://localhost$path"
    }

    /** The service's network listener at [url] (`http://host:port`), presenting [token] as a bearer token. */
    class Remote(val url: String, val token: String) : ServiceEndpoint() {
        override val where: String get() = url

        override fun urlOf(path: String): String = url.trimEnd('/') + path

        /** Leaves the token out, so an endpoint can be logged. */
        override fun toString(): String = "Remote(url=$url)"

        override fun equals(other: Any?): Boolean = other is Remote && other.url == url && other.token == token

        override fun hashCode(): Int = 31 * url.hashCode() + token.hashCode()

        companion object {
            /**
             * The host of [url] when a raw-socket client can dial it, else null: `http://host[:port]`, optionally
             * with a trailing `/`, and when a port is written it must be from 1 to 65535. Such a client dials only
             * the host and port, so another scheme, or a path, query or fragment it would silently drop, has no
             * dialable host.
             */
            fun dialableHost(url: String): String? {
                val uri = runCatching { URI(url) }.getOrNull()
                val bare = uri != null && (uri.path.isNullOrEmpty() || uri.path == "/") &&
                    uri.rawQuery == null && uri.rawFragment == null
                val port = uri?.port?.let { it == -1 || it in 1..MAX_PORT } == true
                return uri?.host?.takeIf { bare && port && uri.scheme == "http" && it.isNotEmpty() }
            }

            private const val MAX_PORT = 65535
        }
    }
}
