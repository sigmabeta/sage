package net.sigmabeta.sage.igdb

/**
 * IGDB API credentials: a Twitch application's client id and secret. Register an application at
 * https://dev.twitch.tv to get them. [toString] masks the secret, so the credentials are safe to log.
 */
data class IgdbCredentials(
    val clientId: String,
    val clientSecret: String,
) {
    override fun toString(): String = "IgdbCredentials(clientId=$clientId, clientSecret=***)"
}

/**
 * The blank credentials file [IgdbCredentialsFile.writeTemplate] writes for the user to fill in. It
 * parses to no credentials until both values are filled in.
 */
const val IGDB_CREDENTIALS_TEMPLATE: String = """# IGDB credentials.
# Register an application at https://dev.twitch.tv to obtain these, then fill them in.
[igdb]
client_id =
client_secret =
"""

/**
 * Parses IGDB credentials from the lines of a small INI-style file:
 *
 * ```
 * [igdb]
 * client_id = ...
 * client_secret = ...
 * ```
 *
 * Returns the credentials only if both keys are present and non-blank under the `[igdb]` section
 * (matched case-insensitively), else null. Keys and values are trimmed; blank lines, `#` comments
 * (whole-line or trailing) and other sections are ignored, and a later value for a key wins.
 */
fun parseIgdbCredentials(lines: List<String>): IgdbCredentials? {
    val values = mutableMapOf<String, String>()
    var inIgdbSection = false
    for (raw in lines) {
        val line = raw.substringBefore('#').trim()
        when {
            line.isEmpty() -> Unit

            line.startsWith("[") && line.endsWith("]") ->
                inIgdbSection = line.substring(1, line.length - 1).trim().equals(SECTION, ignoreCase = true)

            inIgdbSection && '=' in line ->
                values[line.substringBefore('=').trim()] = line.substringAfter('=').trim()
        }
    }
    val clientId = values[CLIENT_ID_KEY]?.takeIf { it.isNotBlank() }
    val clientSecret = values[CLIENT_SECRET_KEY]?.takeIf { it.isNotBlank() }
    return if (clientId != null && clientSecret != null) IgdbCredentials(clientId, clientSecret) else null
}

private const val SECTION = "igdb"
private const val CLIENT_ID_KEY = "client_id"
private const val CLIENT_SECRET_KEY = "client_secret"
