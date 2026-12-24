package net.sigmabeta.sage.config

/**
 * The longest Unix socket path a config should accept. Java on macOS refuses a socket path of 103 bytes or more,
 * and Linux allows longer, so 102 bytes is the longest path Java can bind on both and a path that fits here fits
 * everywhere.
 */
const val SOCKET_PATH_LIMIT: Int = 102

/** Refuses a socket path longer than [SOCKET_PATH_LIMIT] bytes (UTF-8), naming it and its length. */
fun checkSocketPath(path: String) {
    val bytes = path.toByteArray(Charsets.UTF_8).size
    if (bytes > SOCKET_PATH_LIMIT) {
        throw ConfigException("socket path $path is $bytes bytes, over the $SOCKET_PATH_LIMIT-byte limit")
    }
}

/**
 * The default socket for a service: `$XDG_RUNTIME_DIR/<fileName>` when that variable is set and non-empty, else
 * `<fallbackDir>/<fileName>`. [lookupEnv] is the environment.
 */
fun runtimeSocketPath(fileName: String, fallbackDir: String, lookupEnv: (String) -> String? = System::getenv): String {
    val runtimeDir = lookupEnv("XDG_RUNTIME_DIR")
    return if (runtimeDir.isNullOrEmpty()) "$fallbackDir/$fileName" else "$runtimeDir/$fileName"
}
