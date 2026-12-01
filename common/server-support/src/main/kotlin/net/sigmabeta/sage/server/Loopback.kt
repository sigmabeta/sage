package net.sigmabeta.sage.server

private const val IPV4_PARTS = 4
private const val IPV4_MAX_OCTET = 255
private const val IPV4_MAX_DIGITS = 3
private const val IPV4_LOOPBACK_FIRST_OCTET = 127
private const val IPV6_LONG_LOOPBACK = "0:0:0:0:0:0:0:1"

/**
 * Whether [host] names the loopback interface, judged from its text alone: no DNS lookup is ever
 * made, so a name is never resolved and a host that cannot be resolved costs nothing.
 *
 * Accepted, case-insensitively and ignoring surrounding whitespace:
 * - `localhost`;
 * - a dotted-quad IPv4 address in `127.0.0.0/8` (four decimal parts, each 0 to 255);
 * - IPv6 `::1`, or its long form `0:0:0:0:0:0:0:1`, either one optionally in a matching pair of
 *   brackets.
 *
 * Everything else is not loopback, including host names that only start like an address
 * (`127.0.0.1.example.com`), short IPv4 forms (`127.1`), hex or integer forms (`0x7f.1`,
 * `2130706433`), IPv4-mapped IPv6 (`::ffff:127.0.0.1`), IPv6 with a zone id (`::1%lo0`) and
 * the wildcards. The answer decides whether a startup warning about an exposed server is
 * silenced, so an unknown spelling must stay "not loopback" until someone decides to accept it.
 */
fun isLoopbackHost(host: String): Boolean {
    val bare = unbracket(host.trim().lowercase()) ?: return false
    return bare == "localhost" ||
        bare == "::1" ||
        bare == IPV6_LONG_LOOPBACK ||
        isIpv4Loopback(bare)
}

/** Strips one matching pair of brackets; null when the brackets are unbalanced. */
private fun unbracket(host: String): String? {
    val opens = host.startsWith("[")
    val closes = host.endsWith("]")
    return when {
        opens && closes -> host.substring(1, host.length - 1)
        opens || closes -> null
        else -> host
    }
}

private fun isIpv4Loopback(host: String): Boolean {
    val parts = host.split('.')
    val octets = parts.mapNotNull { part -> part.takeIf { it.isDecimal() }?.toIntOrNull() }
    return parts.size == IPV4_PARTS &&
        octets.size == IPV4_PARTS &&
        octets.first() == IPV4_LOOPBACK_FIRST_OCTET &&
        octets.all { it <= IPV4_MAX_OCTET }
}

private fun String.isDecimal(): Boolean = isNotEmpty() && length <= IPV4_MAX_DIGITS && all { it in '0'..'9' }
