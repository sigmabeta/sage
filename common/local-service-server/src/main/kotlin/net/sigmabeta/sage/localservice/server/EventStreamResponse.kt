package net.sigmabeta.sage.localservice.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondBytesWriter
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeStringUtf8
import net.sigmabeta.sage.localservice.SseFrames

/**
 * Answers with a server-sent event stream (`text/event-stream`, not cached) that [write] fills until it returns.
 * Write frames with [writeSseFrame] and [writeKeepalive]; each is flushed so the client sees it at once. A write
 * to a client that has gone away throws, which is how a stream notices it.
 */
suspend fun ApplicationCall.respondEventStream(write: suspend ByteWriteChannel.() -> Unit) {
    response.headers.append(HttpHeaders.CacheControl, "no-cache")
    respondBytesWriter(ContentType.Text.EventStream) { write() }
}

/** Writes and flushes one frame; see [SseFrames.frame]. */
suspend fun ByteWriteChannel.writeSseFrame(name: String, payload: String) {
    writeStringUtf8(SseFrames.frame(name, payload))
    flush()
}

/** Writes and flushes [SseFrames.KEEPALIVE]. */
suspend fun ByteWriteChannel.writeKeepalive() {
    writeStringUtf8(SseFrames.KEEPALIVE)
    flush()
}
