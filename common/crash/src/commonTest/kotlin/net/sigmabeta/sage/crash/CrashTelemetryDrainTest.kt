@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.crash

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.telemetry.TelemetryCrash
import net.sigmabeta.sage.telemetry.TelemetryForwardingHatchet
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import net.sigmabeta.sage.testing.RecordingHatchet
import net.sigmabeta.sage.testing.SaveVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class CrashTelemetryDrainTest {
    private val telemetry = FakeTelemetry()
    private val local = RecordingHatchet()
    private val forwarding = RecordingHatchet()

    @Test
    fun `the first drain sends nothing and sets the marker to the newest crash`() = runTest {
        val storage = FakeStorage()

        drain(storage, StoredCrashes(Reports(100L, 200L))).drain()

        assertTrue(telemetry.calls.isEmpty())
        assertEquals("200", storage.raw("telemetry.crash.reported_through_ms"))
    }

    @Test
    fun `the first drain without a crash sets the marker so the next crash is sent`() = runTest {
        val storage = FakeStorage()
        drain(storage, StoredCrashes(Reports())).drain()
        assertEquals("0", storage.raw("telemetry.crash.reported_through_ms"))

        drain(storage, StoredCrashes(Reports(100L))).drain()

        assertEquals(listOf(100L), sentTimes())
    }

    @Test
    fun `crashes after the marker are sent oldest first with their own time and the marker moves`() = runTest {
        val storage = markedAt(100L)

        drain(storage, StoredCrashes(Reports(100L, 300L, 200L))).drain()

        assertEquals(listOf(200L, 300L), sentTimes())
        assertEquals("300", storage.raw("telemetry.crash.reported_through_ms"))
    }

    @Test
    fun `a crash is not sent again by a later drain`() = runTest {
        val storage = markedAt(100L)

        repeat(2) { drain(storage, StoredCrashes(Reports(200L))).drain() }

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `two drains at once send a crash once`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100"), interleaveReads = true)
        val drain = drain(storage, StoredCrashes(Reports(200L)))

        repeat(2) { launch { drain.drain() } }
        advanceUntilIdle()

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `while consent is off nothing is sent and the marker moves`() = runTest {
        val storage = markedAt(100L)
        val source = StoredCrashes(Reports(200L))

        drain(storage, source, consent = FakeTelemetryConsent(initial = false)).drain()
        drain(storage, source).drain()

        assertTrue(telemetry.calls.isEmpty())
        assertEquals("200", storage.raw("telemetry.crash.reported_through_ms"))
    }

    @Test
    fun `the drain waits for the stored consent`() = runTest {
        val storage = markedAt(100L)
        val consent = LoadingConsent()
        backgroundScope.launch { drain(storage, StoredCrashes(Reports(200L)), consent = consent).drain() }
        advanceTimeBy(5.minutes)
        assertTrue(telemetry.calls.isEmpty())
        assertEquals("100", storage.raw(MARKER))

        consent.stored.value = true
        runCurrent()

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `nothing is sent before the marker is stored`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100"), saveVisibility = SaveVisibility.DEFERRED)
        backgroundScope.launch { drain(storage, StoredCrashes(Reports(200L))).drain() }
        runCurrent()
        assertTrue(telemetry.calls.isEmpty())

        storage.flushSaves()
        runCurrent()

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a marker that is never stored sends nothing until a launch that can store it`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100"), saveVisibility = SaveVisibility.DEFERRED)

        drain(storage, StoredCrashes(Reports(200L))).drain()

        assertTrue(telemetry.calls.isEmpty())
        assertTrue("was not saved" in local.entries.single().message, local.entries.toString())
        drain(markedAt(100L), StoredCrashes(Reports(200L))).drain()
        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a marker that fails to save sends nothing now and the crash once later`() = runTest {
        val storage = markedAt(100L).apply { failWrites = true }
        val source = StoredCrashes(Reports(200L))
        drain(storage, source).drain()
        assertTrue(telemetry.calls.isEmpty())

        storage.failWrites = false
        repeat(2) { drain(storage, source).drain() }

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a storage failure is logged unforwarded and not thrown`() = runTest {
        val storage = markedAt(100L).apply { failReads = true }

        drain(storage, StoredCrashes(Reports(200L))).drain()

        assertTrue(telemetry.calls.isEmpty())
        assertTrue("storage unavailable" in local.entries.single().message, local.entries.toString())
        assertTrue(forwarding.entries.isEmpty(), forwarding.entries.toString())
    }

    @Test
    fun `cancellation is rethrown`() = runTest {
        val storage = markedAt(100L).apply { readFailure = CancellationException("cancelled") }

        assertFailsWith<CancellationException> { drain(storage, StoredCrashes(Reports(200L))).drain() }

        assertTrue(local.entries.isEmpty(), local.entries.toString())
    }

    @Test
    fun `each source has its own marker and a failing one leaves the others alone`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100", "other" to "500", "failing" to "1"))
        val failing = object : CrashSource {
            override val markerKey = "failing"

            override fun crashes(): List<DatedCrash> = error("unavailable")
        }
        val other = object : CrashSource {
            override val markerKey = "other"

            override fun crashes() = listOf(400L, 600L).map {
                DatedCrash(it, TelemetryCrash("Native", "main", "", emptyList()))
            }
        }

        drain(storage, failing, StoredCrashes(Reports(200L)), other).drain()

        assertEquals(listOf(200L, 600L), sentTimes())
        assertEquals(listOf("200", "600", "1"), listOf(MARKER, "other", "failing").map(storage::raw))
    }

    @Test
    fun `a sent crash carries the type, the thread, the frames and the recent errors' tags only`() = runTest {
        val report = report(200L).copy(
            message = "cannot read /home/alice/notes.txt",
            stackTrace = "java.io.IOException: cannot read /home/alice/notes.txt\n" +
                "\tat com.example.app.Reader.read(Reader.kt:42)",
            recentErrors = listOf(CrashReport.RecentError(150L, "Scanner", "scan-1", "Skipped /home/alice/bad.txt")),
        )

        drain(markedAt(100L), StoredCrashes(Reports(listOf(report)))).drain()

        assertEquals(
            listOf(
                TelemetryCrash(
                    exceptionClass = "java.io.IOException",
                    thread = "main",
                    stack = "java.io.IOException\n\tat com.example.app.Reader.read(Reader.kt:42)",
                    recentErrors = listOf("Scanner"),
                    timestamp = Instant.fromEpochMilliseconds(200L),
                ),
            ),
            telemetry.crashes,
        )
    }

    private fun drain(
        storage: FakeStorage,
        vararg sources: CrashSource,
        consent: TelemetryConsent = FakeTelemetryConsent(),
    ) = CrashTelemetryDrain(
        sources = sources.toSet(),
        storage = storage,
        consent = consent,
        telemetry = telemetry,
        hatchet = object : TelemetryForwardingHatchet, Hatchet by forwarding {
            override val unforwarded: Hatchet = local
        },
    )

    private fun markedAt(ms: Long) = FakeStorage(mapOf(MARKER to ms.toString()))

    private fun sentTimes(): List<Long?> = telemetry.crashes.map { it.timestamp?.toEpochMilliseconds() }

    private class Reports(private val reports: List<CrashReport>) : CrashReportStore {
        constructor(vararg timestamps: Long) : this(timestamps.map(::report))

        override fun list(): List<CrashReport> = reports

        override fun clear() = error("the drain must not delete a crash")
    }

    /** Reads as off, and emits nothing, until [stored] is set. */
    private class LoadingConsent : TelemetryConsent {
        val stored = MutableStateFlow<Boolean?>(null)
        override val enabled: Flow<Boolean> = stored.filterNotNull()

        override fun isEnabled(): Boolean = stored.value == true

        override fun setEnabled(enabled: Boolean) = error("unused")
    }

    private companion object {
        const val MARKER = "telemetry.crash.reported_through_ms"

        fun report(timestampMs: Long) = CrashReport(
            timestampMs = timestampMs,
            threadName = "main",
            exceptionClass = "java.io.IOException",
            message = "boom",
            stackTrace = "java.io.IOException: boom",
            appVersionName = "1.0",
            appVersionCode = 1,
            appBuildBranch = "main",
            isDebugBuild = false,
            recentErrors = emptyList(),
        )
    }
}
