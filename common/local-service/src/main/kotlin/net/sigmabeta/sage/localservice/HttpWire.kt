package net.sigmabeta.sage.localservice

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.InvocationTargetException
import java.net.ProtocolFamily
import java.net.SocketAddress
import java.net.StandardProtocolFamily
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets

/** One LF-terminated line (a trailing CR dropped), or null at the end of the stream. Reads byte by byte. */
internal fun readLine(input: InputStream): String? {
    val bytes = ByteArrayOutputStream()
    var b = input.read()
    while (b >= 0 && b != '\n'.code) {
        bytes.write(b)
        b = input.read()
    }
    return if (b < 0 && bytes.size() == 0) null else String(bytes.toByteArray(), StandardCharsets.UTF_8).trimEnd('\r')
}

/** At most [length] bytes of [input], fewer when it ends first (`InputStream.readNBytes`, which Android lacks). */
internal fun readUpTo(input: InputStream, length: Int): ByteArray {
    val bytes = ByteArray(length)
    var read = 0
    var n = 0
    while (read < length && n >= 0) {
        n = input.read(bytes, read, length - read)
        if (n > 0) read += n
    }
    return bytes.copyOf(read)
}

/**
 * A channel connected to the Unix socket at [path].
 *
 * Unix-domain `SocketChannel`s are Java 16 API, which Android lacks. The types are looked up here rather than
 * linked, so this module's classes load and pass the Android API check; on a runtime without them the dial fails
 * as an [IOException] naming the reason.
 */
internal fun openUnixChannel(path: String): SocketChannel {
    val (channel, address) = try {
        unixChannelTo(path)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
    try {
        channel.connect(address)
    } catch (e: IOException) {
        channel.close()
        throw e
    }
    return channel
}

/** An unconnected Unix-domain channel and the address of [path], through reflection (see [openUnixChannel]). */
private fun unixChannelTo(path: String): Pair<SocketChannel, SocketAddress> {
    val lookedUp = runCatching {
        val unix = StandardProtocolFamily.valueOf("UNIX")
        val open = SocketChannel::class.java.getMethod("open", ProtocolFamily::class.java)
        val of = Class.forName("java.net.UnixDomainSocketAddress").getMethod("of", String::class.java)
        Triple(unix, open, of)
    }
    val (unix, open, of) = lookedUp.getOrElse { throw IOException("Unix sockets need Java 16 or later", it) }
    val address = of.invoke(null, path) as SocketAddress
    return (open.invoke(null, unix) as SocketChannel) to address
}
