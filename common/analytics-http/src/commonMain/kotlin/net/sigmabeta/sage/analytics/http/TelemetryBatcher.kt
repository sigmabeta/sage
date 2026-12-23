package net.sigmabeta.sage.analytics.http

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import net.sigmabeta.sage.connectivity.NetworkStatus
import net.sigmabeta.sage.connectivity.NetworkStatusProvider
import net.sigmabeta.sage.connectivity.allowsApiRequests
import net.sigmabeta.sage.logging.Hatchet
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Moves records from the [queue] to the [transport] in batches.
 *
 * Every queue access and all backoff state run on [dispatcher], which must run one coroutine at a
 * time (`limitedParallelism(1)`), so nothing here takes a lock. [start] flushes once, then every
 * [AnalyticsHttpConfig.flushInterval] and whenever [networkStatusProvider] turns
 * [NetworkStatus.ONLINE], and [flushSoon] asks for one. Flushes never overlap; a trigger during a flush is dropped.
 *
 * A flush sends batches of up to [AnalyticsHttpConfig.maxBatchSize] until the queue is empty or a send
 * fails. A [SendResult.Retry] backs off ([AnalyticsHttpConfig.initialBackoff], doubling up to
 * [AnalyticsHttpConfig.maxBackoff], or the server's `Retry-After` when that is longer, capped at four
 * times [AnalyticsHttpConfig.maxBackoff]) and no trigger sends until the wait is over; a
 * [SendResult.Sent] resets the backoff. A [SendResult.Unauthorized] batch is kept and backs off the
 * same way, so a revoked token can't wipe the queue. A [SendResult.Rejected] batch is dropped so it
 * can't block the queue. Consent is checked before every batch: once it is off, the flush clears the queue and stops;
 * if the check throws, the flush stops and keeps the queue.
 * The backoff is timed on [timeSource], a monotonic source, so a wall-clock change can't stretch or
 * skip it.
 */
internal class TelemetryBatcher(
    private val queue: TelemetryQueue,
    private val transport: TelemetryTransport,
    private val encoder: OtlpJsonEncoder,
    private val config: AnalyticsHttpConfig,
    private val consent: ConsentCheck,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val timeSource: TimeSource,
    private val networkStatusProvider: NetworkStatusProvider?,
    private val hatchet: Hatchet,
) {
    private var started = false
    private var flushing = false
    private var backoff: Duration? = null
    private var blockedUntil: TimeMark? = null

    /** Queues [record] on the batcher's dispatcher; returns at once. */
    fun enqueue(record: JsonObject) {
        scope.launch(dispatcher) { queue.add(record) }
    }

    /** Starts the triggers. A second call does nothing. */
    fun start() {
        scope.launch(dispatcher) {
            if (started) return@launch
            started = true
            // The triggers start first, so a slow first flush doesn't delay the interval.
            launch { flushEveryInterval() }
            networkStatusProvider?.let { provider -> launch { flushWhenOnline(provider) } }
            flush()
        }
    }

    /** One flush, after what was enqueued before this call; nothing before [start]. Returns at once. */
    fun flushSoon() {
        scope.launch(dispatcher) { if (started) flush() }
    }

    /** One flush, subject to consent, backoff, connectivity and overlap. Call on [dispatcher]. */
    suspend fun flush() {
        if (flushing) return
        when (consent.state()) {
            true -> if (maySend()) sendGuarded()

            false -> dropQueued()

            // The check threw and was logged: neither send nor clear, and ask again next trigger.
            null -> Unit
        }
    }

    private suspend fun sendGuarded() {
        flushing = true
        try {
            sendQueued()
        } finally {
            flushing = false
        }
    }

    private suspend fun flushEveryInterval() {
        while (currentCoroutineContext().isActive) {
            delay(config.flushInterval)
            flush()
        }
    }

    private suspend fun flushWhenOnline(provider: NetworkStatusProvider) {
        var previous = provider.status.value
        provider.status.collect { status ->
            val cameOnline = status == NetworkStatus.ONLINE && previous != NetworkStatus.ONLINE
            previous = status
            if (cameOnline) flush()
        }
    }

    private fun maySend(): Boolean {
        val waiting = blockedUntil?.hasNotPassedNow() ?: false
        val connected = networkStatusProvider?.status?.value?.allowsApiRequests ?: true
        return !waiting && connected
    }

    // Also clears an empty queue whose file is stale: a failed delete left records on disk.
    private fun dropQueued() {
        if (queue.size > 0 || queue.needsRepair) {
            hatchet.d("Telemetry consent is off; dropping ${queue.size} queued event(s).")
            queue.clear()
        }
    }

    private suspend fun sendQueued() {
        var keepSending = queue.size > 0
        while (keepSending) {
            val granted = consent.state()
            // Empty when consent isn't given, or while the queue file is still unloaded.
            val batch = if (granted == true) queue.peek(config.maxBatchSize) else emptyList()
            if (batch.isEmpty()) {
                if (granted == false) dropQueued()
                break
            }
            val droppedBefore = queue.droppedCount
            val result = transport.send(encoder.envelope(batch).toString())
            // Records added during the send may have pushed some of this batch out of the bounded queue.
            val stillQueued = (batch.size - (queue.droppedCount - droppedBefore)).coerceAtLeast(0L).toInt()
            when (result) {
                SendResult.Sent -> {
                    queue.remove(stillQueued)
                    backoff = null
                    blockedUntil = null
                }

                is SendResult.Unauthorized -> {
                    hatchet.w("Telemetry collector refused the token (${result.code}); keeping the batch.")
                    backOff(retryAfterMs = null)
                }

                is SendResult.Rejected -> {
                    hatchet.w("Telemetry collector rejected a batch of ${batch.size} with ${result.code}; dropped it.")
                    queue.remove(stillQueued)
                }

                is SendResult.Retry -> backOff(result.afterMs)
            }
            keepSending = (result is SendResult.Sent || result is SendResult.Rejected) && queue.size > 0
        }
    }

    private fun backOff(retryAfterMs: Long?) {
        val next = backoff?.let { (it * 2).coerceAtMost(config.maxBackoff) } ?: config.initialBackoff
        backoff = next
        val serverHint = (retryAfterMs?.milliseconds ?: Duration.ZERO).coerceAtMost(config.maxBackoff * RETRY_AFTER_CAP)
        val wait = maxOf(next, serverHint)
        blockedUntil = timeSource.markNow() + wait
        hatchet.d("Telemetry send failed; next attempt in $wait.")
    }

    private companion object {
        /** A server's `Retry-After` is honoured up to this many times the maximum backoff. */
        const val RETRY_AFTER_CAP = 4
    }
}
