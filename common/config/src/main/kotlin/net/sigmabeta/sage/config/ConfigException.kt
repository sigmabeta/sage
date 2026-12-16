package net.sigmabeta.sage.config

/**
 * A configuration the program cannot run with: a file that cannot be read or parsed, a setting nothing reads,
 * a value of the wrong type or shape. The message is the user-facing diagnostic and names the file or setting;
 * the caller adds its own prefix (such as `my-app:`) and picks the exit code.
 */
class ConfigException(message: String, cause: Throwable? = null) : Exception(message, cause)
