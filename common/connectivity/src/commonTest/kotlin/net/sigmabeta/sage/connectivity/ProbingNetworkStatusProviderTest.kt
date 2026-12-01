package net.sigmabeta.sage.connectivity

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.Hatchet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ProbingNetworkStatusProviderTest {
    private class RecordingHatchet : Hatchet {
        val verbose = mutableListOf<String>()
        val debug = mutableListOf<String>()

        override fun v(message: String) {
            verbose += message
        }

        override fun d(message: String) {
            debug += message
        }

        override fun i(message: String) = Unit

        override fun w(message: String) = Unit

        override fun e(message: String) = Unit

        override fun log(severity: Int, message: String) = Unit
    }

    private class ProbeError(message: String) : Exception(message)

    /** A signal source the test drives by hand. */
    private class TestProvider(
        initial: NetworkStatus,
        hatchet: Hatchet,
        scope: CoroutineScope,
        apiProbe: suspend () -> Boolean,
    ) : ProbingNetworkStatusProvider(initial, hatchet, scope, apiProbe, { it is ProbeError }) {
        fun signal(new: NetworkStatus) = setStatus(new)

        fun probeNow() = launchProbe()
    }

    private val hatchet = RecordingHatchet()

    private fun TestScope.provider(
        initial: NetworkStatus = NetworkStatus.OFFLINE,
        probe: suspend () -> Boolean = { true },
    ) = TestProvider(initial, hatchet, this, probe)

    @Test
    fun `starts in the status it is given and does not probe`() = runTest {
        NetworkStatus.entries.forEach { initial ->
            var probes = 0
            val provider = provider(initial) {
                probes++
                true
            }
            advanceUntilIdle()

            assertEquals(initial, provider.status.value)
            assertEquals(0, probes)
        }
    }

    @Test
    fun `going online runs a probe and stays online when it succeeds`() = runTest {
        var probes = 0
        val provider = provider {
            probes++
            true
        }

        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()

        assertEquals(1, probes)
        assertEquals(NetworkStatus.ONLINE, provider.status.value)
    }

    @Test
    fun `a failed probe demotes online to api unreachable`() = runTest {
        val provider = provider { false }

        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()

        assertEquals(NetworkStatus.ONLINE_API_UNREACHABLE, provider.status.value)
    }

    @Test
    fun `a probe that throws an accepted error counts as a failure and is logged`() = runTest {
        val provider = provider { throw ProbeError("no route") }

        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()

        assertEquals(NetworkStatus.ONLINE_API_UNREACHABLE, provider.status.value)
        assertEquals(listOf("API probe failed: no route"), hatchet.debug)
    }

    @Test
    fun `any other exception from a probe propagates and changes nothing`() = runTest {
        val provider = provider(NetworkStatus.ONLINE) { error("bug") }

        assertFailsWith<IllegalStateException> { provider.checkApiAvailability() }

        assertEquals(NetworkStatus.ONLINE, provider.status.value)
        assertEquals(emptyList(), hatchet.debug)
    }

    @Test
    fun `a successful re-probe promotes api unreachable back to online`() = runTest {
        var reachable = false
        val provider = provider { reachable }
        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()
        assertEquals(NetworkStatus.ONLINE_API_UNREACHABLE, provider.status.value)

        reachable = true
        provider.checkApiAvailability()

        assertEquals(NetworkStatus.ONLINE, provider.status.value)
    }

    @Test
    fun `a failed re-probe leaves api unreachable alone and does not launch another`() = runTest {
        var probes = 0
        val provider = provider {
            probes++
            false
        }
        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()

        provider.checkApiAvailability()

        assertEquals(2, probes)
        assertEquals(NetworkStatus.ONLINE_API_UNREACHABLE, provider.status.value)
    }

    @Test
    fun `checking availability does not probe while offline or without internet`() = runTest {
        var probes = 0
        val provider = provider {
            probes++
            true
        }

        provider.checkApiAvailability()
        provider.signal(NetworkStatus.ONLINE_NO_INTERNET)
        provider.checkApiAvailability()
        advanceUntilIdle()

        assertEquals(0, probes)
    }

    @Test
    fun `repeating the current status changes nothing and is not logged`() = runTest {
        var probes = 0
        val provider = provider {
            probes++
            true
        }
        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()

        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()

        assertEquals(1, probes)
        assertEquals(listOf("OFFLINE -> ONLINE"), hatchet.verbose)
    }

    @Test
    fun `every transition is logged`() = runTest {
        val provider = provider { false }

        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()
        provider.signal(NetworkStatus.OFFLINE)

        assertEquals(
            listOf(
                "OFFLINE -> ONLINE",
                "ONLINE -> ONLINE_API_UNREACHABLE",
                "ONLINE_API_UNREACHABLE -> OFFLINE",
            ),
            hatchet.verbose,
        )
    }

    @Test
    fun `losing the network abandons an in-flight probe without reporting failure`() = runTest {
        val provider = provider {
            delay(1_000)
            true
        }
        provider.signal(NetworkStatus.ONLINE)
        runCurrent()

        provider.signal(NetworkStatus.OFFLINE)
        advanceUntilIdle()

        assertEquals(NetworkStatus.OFFLINE, provider.status.value)
        assertEquals(emptyList(), hatchet.debug)
    }

    @Test
    fun `a new online signal supersedes the previous probe`() = runTest {
        var started = 0
        var finished = 0
        val provider = provider {
            started++
            delay(1_000)
            finished++
            true
        }
        provider.signal(NetworkStatus.ONLINE)
        runCurrent()
        provider.signal(NetworkStatus.ONLINE_NO_INTERNET)
        provider.signal(NetworkStatus.ONLINE)
        advanceUntilIdle()

        assertEquals(2, started)
        assertEquals(1, finished)
    }

    @Test
    fun `overlapping probes run one at a time`() = runTest {
        var running = 0
        var peak = 0
        var finished = 0
        val provider = provider {
            running++
            peak = maxOf(peak, running)
            try {
                delay(1_000)
                finished++
                true
            } finally {
                running--
            }
        }
        provider.signal(NetworkStatus.ONLINE)
        runCurrent()

        val manual = launch { provider.checkApiAvailability() }
        runCurrent()
        provider.probeNow()
        advanceUntilIdle()

        assertEquals(1, peak)
        assertTrue(manual.isCompleted)
        assertTrue(finished >= 2)
    }

    @Test
    fun `a probe that fails after the network went away leaves it offline`() = runTest {
        val release = CompletableDeferred<Boolean>()
        val provider = provider(NetworkStatus.ONLINE) { release.await() }
        val check = launch { provider.checkApiAvailability() }
        runCurrent()

        provider.signal(NetworkStatus.OFFLINE)
        release.complete(false)
        advanceUntilIdle()

        assertTrue(check.isCompleted)
        assertEquals(NetworkStatus.OFFLINE, provider.status.value)
    }

    @Test
    fun `a probe that succeeds after the network went away leaves it offline`() = runTest {
        val release = CompletableDeferred<Boolean>()
        val provider = provider(NetworkStatus.ONLINE_API_UNREACHABLE) { release.await() }
        val check = launch { provider.checkApiAvailability() }
        runCurrent()

        provider.signal(NetworkStatus.OFFLINE)
        release.complete(true)
        advanceUntilIdle()

        assertTrue(check.isCompleted)
        assertEquals(NetworkStatus.OFFLINE, provider.status.value)
    }

    @Test
    fun `cancelling a caller mid-probe is not reported as a failure`() = runTest {
        val provider = provider(NetworkStatus.ONLINE) {
            delay(1_000)
            true
        }
        val check = launch { provider.checkApiAvailability() }
        runCurrent()

        check.cancel()
        advanceUntilIdle()

        assertEquals(NetworkStatus.ONLINE, provider.status.value)
        assertEquals(emptyList(), hatchet.debug)
    }

    @Test
    fun `a probe that throws cancellation is not reported as a failure`() = runTest {
        val provider = provider(NetworkStatus.ONLINE) { throw CancellationException("stop") }
        val check = launch { runCatching { provider.checkApiAvailability() } }

        advanceUntilIdle()

        assertTrue(check.isCompleted)
        assertEquals(NetworkStatus.ONLINE, provider.status.value)
        assertEquals(emptyList(), hatchet.debug)
    }
}
