package net.sigmabeta.sage.connectivity

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.sigmabeta.sage.logging.Hatchet

/**
 * The state machine behind a [NetworkStatusProvider]; a subclass supplies only the signal source.
 *
 * A subclass reports what the platform says with [setStatus]. Moving to [NetworkStatus.ONLINE] runs
 * [apiProbe] on [scope]; a failed probe demotes to [NetworkStatus.ONLINE_API_UNREACHABLE], and a
 * successful one promotes back. Losing the network cancels a probe in flight, and probes never overlap.
 *
 * [initial] is what [status] reads before the first signal. Constructing the provider does not probe,
 * so a subclass that starts [NetworkStatus.ONLINE] calls [launchProbe] when it wants a first probe.
 *
 * An exception from [apiProbe] counts as a failed probe only if [isProbeFailure] accepts it (an I/O
 * error, on platforms that have one); any other exception, and cancellation always, propagates.
 */
abstract class ProbingNetworkStatusProvider(
    initial: NetworkStatus,
    private val hatchet: Hatchet,
    private val scope: CoroutineScope,
    private val apiProbe: suspend () -> Boolean,
    private val isProbeFailure: (Exception) -> Boolean,
) : NetworkStatusProvider {
    private val _status = MutableStateFlow(initial)
    override val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    private val probeMutex = Mutex()
    private var probeJob: Job? = null

    override suspend fun checkApiAvailability() {
        val current = _status.value
        if (current == NetworkStatus.OFFLINE || current == NetworkStatus.ONLINE_NO_INTERNET) return
        probeMutex.withLock { runProbe() }
    }

    protected fun setStatus(new: NetworkStatus) {
        val old = _status.value
        if (old == new) return

        hatchet.v("$old -> $new")
        _status.value = new

        when (new) {
            NetworkStatus.ONLINE -> launchProbe()

            NetworkStatus.ONLINE_API_UNREACHABLE -> Unit

            NetworkStatus.OFFLINE,
            NetworkStatus.ONLINE_NO_INTERNET -> {
                probeJob?.cancel()
                probeJob = null
            }
        }
    }

    /** Probes the API in the background, replacing any probe already queued or running. */
    protected fun launchProbe() {
        probeJob?.cancel()
        probeJob = scope.launch {
            probeMutex.withLock { runProbe() }
        }
    }

    private suspend fun runProbe() {
        val success = try {
            apiProbe()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isProbeFailure(e)) throw e
            hatchet.d("API probe failed: ${e.message}")
            false
        }
        val current = _status.value
        if (success) {
            if (current == NetworkStatus.ONLINE_API_UNREACHABLE) setStatus(NetworkStatus.ONLINE)
        } else {
            if (current == NetworkStatus.ONLINE) setStatus(NetworkStatus.ONLINE_API_UNREACHABLE)
        }
    }
}
