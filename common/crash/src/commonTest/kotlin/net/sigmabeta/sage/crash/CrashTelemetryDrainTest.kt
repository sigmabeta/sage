@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.crash

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.telemetry.AlwaysOnTelemetryConsent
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
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The clock reads 1000 unless a test moves it. */
class CrashTelemetryDrainTest {
    private val telemetry = FakeTelemetry()
    private val local = RecordingHatchet()
    private val forwarding = RecordingHatchet()
    private var now = 1_000L

    @Test
    fun `the first drain sends nothing and marks every crash so far`() = runTest {
        val storage = FakeStorage()

        launchApp(storage, 100L, 200L)

        assertTrue(telemetry.calls.isEmpty())
        assertEquals("1000", storage.raw("telemetry.crash.reported_through_ms"))
        now = 2_000L
        launchApp(storage, 100L, 200L, 1_500L)
        assertEquals(listOf(1_500L), sentTimes())
    }

    @Test
    fun `crashes after the marker are sent oldest first with their own time and the marker moves`() = runTest {
        val storage = markedAt(100L)

        launchApp(storage, 100L, 300L, 200L)

        assertEquals(listOf(200L, 300L), sentTimes())
        assertEquals("300", storage.raw("telemetry.crash.reported_through_ms"))
    }

    @Test
    fun `a crash is not sent again at the next launch`() = runTest {
        val storage = markedAt(100L)

        repeat(2) { launchApp(storage, 200L) }

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `while consent is off nothing is sent then or later`() = runTest {
        val storage = markedAt(100L)

        launchApp(storage, 200L, consent = FakeTelemetryConsent(initial = false))
        launchApp(storage, 200L)

        assertTrue(telemetry.calls.isEmpty())
        assertEquals("1000", storage.raw("telemetry.crash.reported_through_ms"))
    }

    @Test
    fun `a crash with consent off in a process that lives on is not sent once consent is on again`() = runTest {
        val storage = markedAt(100L)
        val consent = FakeTelemetryConsent()
        val reports = Reports()
        val app = launchApp(storage, reports, consent)

        consent.setEnabled(false)
        runCurrent()
        reports.add(1_100L)
        now = 1_200L
        consent.setEnabled(true)
        runCurrent()
        app.cancel()
        reports.add(1_300L)
        now = 2_000L
        launchApp(storage, reports, consent)

        assertEquals(listOf(1_300L), sentTimes())
    }

    @Test
    fun `a consent-off marker that fails to save is made up for when consent is turned on`() = runTest {
        val storage = markedAt(100L).apply { failWrites = true }
        val consent = FakeTelemetryConsent(initial = false)
        val reports = Reports(200L)
        val app = launchApp(storage, reports, consent)
        now = 1_200L
        consent.setEnabled(true)
        runCurrent()
        // Still failing; it is tried again with the time consent was turned on.
        reports.add(1_300L)
        now = 1_400L
        storage.failWrites = false
        advanceTimeBy(2.minutes)
        assertEquals("1200", storage.raw(MARKER))
        app.cancel()

        launchApp(storage, reports, consent)

        assertEquals(listOf(1_300L), sentTimes())
    }

    @Test
    fun `consent switched off and on while the first marker is being saved is not missed`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100"), saveVisibility = SaveVisibility.DEFERRED)
        val consent = FakeTelemetryConsent()
        launchApp(storage, Reports(200L), consent)
        consent.setEnabled(false)
        runCurrent()
        now = 1_200L
        consent.setEnabled(true)
        runCurrent()
        now = 1_300L

        repeat(2) {
            storage.flushSaves()
            runCurrent()
        }

        assertEquals("1200", storage.raw(MARKER))
        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a crash from before the consent has loaded is sent once it turns out to be on`() = runTest {
        val storage = markedAt(100L)
        val consent = LoadingConsent()
        launchApp(storage, Reports(200L), consent)
        advanceTimeBy(5.minutes)
        assertTrue(telemetry.calls.isEmpty())
        assertEquals("100", storage.raw(MARKER))

        consent.stored.value = true
        runCurrent()

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a consent that can't change lets the drain finish`() = runTest {
        val app = launchApp(markedAt(100L), Reports(200L), AlwaysOnTelemetryConsent)

        assertTrue(app.isCompleted)
        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `nothing is sent before the marker is stored`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100"), saveVisibility = SaveVisibility.DEFERRED)
        launchApp(storage, 200L)
        assertTrue(telemetry.calls.isEmpty())

        storage.flushSaves()
        runCurrent()

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a marker stored too late costs its crashes and never sends them twice`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100"), saveVisibility = SaveVisibility.DEFERRED)
        val app = launchApp(storage, 200L)
        advanceTimeBy(6.seconds)
        assertTrue("not saved in time" in local.entries.single().message, local.entries.toString())
        storage.flushSaves()
        runCurrent()
        app.cancel()

        launchApp(storage, 200L)
        storage.flushSaves()
        runCurrent()

        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `a marker that is never stored leaves its crashes to a later launch`() = runTest {
        val storage = markedAt(100L).apply { failWrites = true }
        launchApp(storage, 200L)
        assertTrue(telemetry.calls.isEmpty())

        storage.failWrites = false
        repeat(2) { launchApp(storage, 200L) }

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a crash stamped later than now is not sent, does not move the marker and stays unsent`() = runTest {
        val storage = markedAt(100L)

        launchApp(storage, 200L, 5_000L)
        assertEquals(listOf(200L), sentTimes())
        assertEquals("200", storage.raw(MARKER))
        assertEquals("5000", storage.raw("telemetry.crash.reported_through_ms.skipped"))
        now = 6_000L
        launchApp(storage, 200L, 5_000L, 5_500L)

        assertEquals(listOf(200L, 5_500L), sentTimes())
    }

    @Test
    fun `after the clock is moved back new crashes are sent again and no old one twice`() = runTest {
        val storage = markedAt(100L)
        now = 5_000L
        launchApp(storage, 4_000L)
        assertEquals(listOf(4_000L), sentTimes())

        now = 1_000L
        launchApp(storage, 4_000L, 900L)
        assertEquals("1000", storage.raw(MARKER))
        now = 2_000L
        launchApp(storage, 4_000L, 900L, 1_500L)
        now = 9_000L
        launchApp(storage, 4_000L, 900L, 1_500L, 8_000L)

        assertEquals(listOf(4_000L, 1_500L, 8_000L), sentTimes())
    }

    @Test
    fun `a marker is not reset while the crashes it covers can't be set aside`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "4000"), saveVisibility = SaveVisibility.DEFERRED)

        launchApp(storage, 4_000L)
        advanceTimeBy(6.seconds)

        assertEquals(listOf("$MARKER.skipped"), storage.pendingSaves.map { it.key })
    }

    @Test
    fun `a storage failure is logged unforwarded and not thrown`() = runTest {
        val storage = markedAt(100L).apply { failReads = true }

        launchApp(storage, 200L)

        assertTrue(telemetry.calls.isEmpty())
        assertTrue("storage unavailable" in local.entries.single().message, local.entries.toString())
        assertTrue(forwarding.entries.isEmpty(), forwarding.entries.toString())
    }

    @Test
    fun `cancelling the drain cancels it`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100"), saveVisibility = SaveVisibility.DEFERRED)
        val app = launchApp(storage, 200L)

        app.cancel()
        storage.flushSaves()
        runCurrent()

        assertTrue(app.isCancelled)
        assertTrue(telemetry.calls.isEmpty())
        assertTrue(local.entries.isEmpty(), local.entries.toString())
    }

    @Test
    fun `each source has its own marker and a failing one leaves the others alone`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100", "other" to "500", "failing" to "1", "cancelled" to "1"))

        launchApp(
            storage,
            setOf(
                source("failing") { error("unavailable") },
                source("cancelled") { throw CancellationException("not ours") },
                StoredCrashes(Reports(200L)),
                source("other") { listOf(400L, 600L) },
            ),
            FakeTelemetryConsent(),
        )

        assertEquals(listOf(200L, 600L), sentTimes())
        assertEquals(listOf("200", "600", "1", "1"), listOf(MARKER, "other", "failing", "cancelled").map(storage::raw))
        assertEquals(2, local.entries.size, local.entries.toString())
    }

    @Test
    fun `a sent crash carries the type, the thread, the frames and the recent errors' tags only`() = runTest {
        val report = report(200L).copy(
            message = "cannot read /home/alice/notes.txt",
            stackTrace = "java.io.IOException: cannot read /home/alice/notes.txt\n\tat a.B.c(D.kt:1)",
            structuralStack = "java.io.IOException\n\tat com.example.app.Reader.read(Reader.kt:42)",
            recentErrors = listOf(CrashReport.RecentError(150L, "Scanner", "scan-1", "Skipped /home/alice/bad.txt")),
        )

        launchApp(markedAt(100L), Reports(listOf(report)), FakeTelemetryConsent())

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

    private fun source(key: String, times: () -> List<Long>) = object : CrashSource {
        override val markerKey = key

        override fun crashes() = times().map { DatedCrash(it, TelemetryCrash("Native", "main", "", emptyList())) }
    }

    private fun TestScope.launchApp(
        storage: FakeStorage,
        vararg crashes: Long,
        consent: TelemetryConsent = FakeTelemetryConsent(),
    ): Job = launchApp(storage, Reports(*crashes), consent)

    private fun TestScope.launchApp(storage: FakeStorage, reports: Reports, consent: TelemetryConsent): Job =
        launchApp(storage, setOf(StoredCrashes(reports)), consent)

    /** One launch of the app, drained as far as it gets without time passing. Cancel it to end the app. */
    private fun TestScope.launchApp(
        storage: FakeStorage,
        sources: Set<CrashSource>,
        consent: TelemetryConsent,
    ): Job {
        val drain = CrashTelemetryDrain(
            sources = sources,
            storage = storage,
            consent = consent,
            telemetry = telemetry,
            hatchet = object : TelemetryForwardingHatchet, Hatchet by forwarding {
                override val unforwarded: Hatchet = local
            },
            clock = object : Clock {
                override fun now(): Instant = Instant.fromEpochMilliseconds(now)
            },
        )
        return backgroundScope.launch { drain.run() }.also { runCurrent() }
    }

    private fun markedAt(ms: Long) = FakeStorage(mapOf(MARKER to ms.toString()))

    private fun sentTimes(): List<Long?> = telemetry.crashes.map { it.timestamp?.toEpochMilliseconds() }

    private class Reports(private var reports: List<CrashReport>) : CrashReportStore {
        constructor(vararg timestamps: Long) : this(timestamps.map(::report))

        fun add(timestampMs: Long) {
            reports += report(timestampMs)
        }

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
