package net.sigmabeta.sage.webshell

/**
 * A URL decoration for [BrowserHistoryBridge] that keeps the query parameter [name] the page was
 * opened with on every URL the bridge writes, so a reload keeps the override (a development server's
 * API origin, say). The value is read from [search] (`BrowserHistory.initialSearch`) once and kept raw.
 *
 * The first `name=value` pair wins, a blank value is ignored, and a URL that already carries `name=`
 * is left alone. Without such a parameter the decoration changes nothing.
 */
fun preserveQueryParameter(name: String, search: String): (String) -> String {
    val prefix = "$name="
    val value = search
        .removePrefix("?")
        .split('&')
        .firstOrNull { it.startsWith(prefix) }
        ?.substringAfter('=')
        ?.takeIf { it.isNotBlank() }
        ?: return { url -> url }
    return { url ->
        if (prefix in url) url else url + (if ('?' in url) "&" else "?") + prefix + value
    }
}
