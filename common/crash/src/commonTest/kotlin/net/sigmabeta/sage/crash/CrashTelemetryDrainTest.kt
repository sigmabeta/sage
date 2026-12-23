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
import net.sigmabeta.sage.storage.common.Storage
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
    private val silent = FakeTelemetry(isReporting = false)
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
    fun `a save that failed is made again although storage already shows its value`() = runTest {
        val storage = MemoryFirstStorage(MARKER to "100").apply { failWrites = true }
        val reports = Reports(200L)
        val app = launchApp(storage, reports, FakeTelemetryConsent(initial = false))
        assertEquals("100", storage.written[MARKER])

        storage.failWrites = false
        advanceTimeBy(2.minutes)

        assertEquals("1000", storage.written[MARKER])
        app.cancel()
        launchApp(storage.afterRestart(), reports, FakeTelemetryConsent())
        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `crashes that could not be set aside are set aside again although storage already shows them`() = runTest {
        val storage = MemoryFirstStorage(MARKER to "4000").apply { failWrites = true }
        launchApp(storage, Reports(4_000L), FakeTelemetryConsent(initial = false))

        storage.failWrites = false
        advanceTimeBy(2.minutes)

        assertEquals(mapOf(MARKER to "1000", "$MARKER.skipped" to "4000"), storage.written)
    }

    @Test
    fun `a crash from after the consent was read waits for the next launch`() = runTest {
        val storage = FakeStorage(mapOf("slow" to "100"))
        val slow = source("slow") {
            now = 1_200L
            listOf(200L, 1_100L)
        }

        launchApp(storage, setOf(slow), FakeTelemetryConsent()).cancel()
        assertEquals(listOf(200L), sentTimes())
        launchApp(storage, setOf(slow), FakeTelemetryConsent())

        assertEquals(listOf(200L, 1_100L), sentTimes())
    }

    @Test
    fun `a crash with consent off is not sent by a first pass that is still running`() = runTest {
        val storage = FakeStorage(mapOf("slow" to "100"))
        val consent = FakeTelemetryConsent()
        val slow = source("slow") {
            now = 1_200L
            consent.setEnabled(false)
            listOf(200L, 1_100L)
        }
        val app = launchApp(storage, setOf(slow), consent)
        consent.setEnabled(true)
        runCurrent()
        app.cancel()

        launchApp(storage, setOf(source("slow") { listOf(200L, 1_100L) }), FakeTelemetryConsent())

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a slow source does not hold up the others`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "100", "slow" to "100"), saveVisibility = SaveVisibility.DEFERRED)
        launchApp(storage, setOf(source("slow") { listOf(200L) }, StoredCrashes(Reports(300L))), FakeTelemetryConsent())

        storage.flushSave(storage.pendingSaves.indexOfFirst { it.key == MARKER })
        runCurrent()

        assertEquals(listOf(300L), sentTimes())
    }

    @Test
    fun `turning consent on replaces a pending retry and does not wait for it`() = runTest {
        val storage = markedAt(100L).apply { failWrites = true }
        val consent = FakeTelemetryConsent(initial = false)
        launchApp(storage, Reports(200L), consent)

        storage.failWrites = false
        now = 1_200L
        consent.setEnabled(true)
        runCurrent()

        assertEquals("1200", storage.raw(MARKER))
    }

    @Test
    fun `however long storage has failed it is tried again within a minute`() = runTest {
        val storage = markedAt(100L).apply { failWrites = true }
        launchApp(storage, Reports(200L), FakeTelemetryConsent(initial = false))
        advanceTimeBy(300.minutes)

        storage.failWrites = false
        advanceTimeBy(1.minutes + 1.seconds)

        assertEquals("1000", storage.raw(MARKER))
    }

    @Test
    fun `a read cancelled by the storage is tried again`() = runTest {
        val storage = markedAt(100L).apply { readFailure = CancellationException("not ours") }
        launchApp(storage, Reports(200L), FakeTelemetryConsent(initial = false))

        storage.readFailure = null
        advanceTimeBy(2.minutes)

        assertEquals("1000", storage.raw(MARKER))
    }

    @Test
    fun `a second run of one drain sends nothing`() = runTest {
        val storage = markedAt(100L)
        val reports = Reports(200L)
        val drain = drain(storage, setOf(StoredCrashes(reports)), FakeTelemetryConsent())
        backgroundScope.launch { drain.run() }
        runCurrent()
        reports.add(900L)

        val second = backgroundScope.launch { drain.run() }
        runCurrent()

        assertTrue(second.isCompleted)
        assertEquals(listOf(200L), sentTimes())
        assertTrue("already called" in local.entries.single().message, local.entries.toString())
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
    fun `a crash the marker covered is not sent again when the marker goes back late`() = runTest {
        val storage = markedAt(5_000L).apply { failReads = true }
        val consent = FakeTelemetryConsent(initial = false)
        now = 3_000L
        val app = launchApp(storage, Reports(4_000L), consent)
        now = 3_500L
        consent.setEnabled(true)
        runCurrent()
        now = 4_500L
        // Only now are the crashes compared with the marker, and 4000 is no longer later than the clock.
        storage.failReads = false
        advanceTimeBy(2.minutes)
        assertEquals("3500", storage.raw(MARKER))
        app.cancel()

        now = 6_000L
        launchApp(storage, Reports(4_000L, 5_500L), consent)

        assertEquals(listOf(5_500L), sentTimes())
    }

    @Test
    fun `a crash once later than now is not sent though setting it aside only worked after its time`() = runTest {
        val storage = markedAt(100L).apply { failWrites = true }
        val reports = Reports(1_500L)
        val app = launchApp(storage, reports, FakeTelemetryConsent(initial = false))
        now = 2_000L
        storage.failWrites = false
        advanceTimeBy(2.minutes)
        app.cancel()

        launchApp(storage, reports, FakeTelemetryConsent())

        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `a crash once later than now is not sent though storage could only be read after its time`() = runTest {
        val storage = markedAt(100L).apply { failReads = true }
        val reports = Reports(1_500L)
        val app = launchApp(storage, reports, FakeTelemetryConsent(initial = false))
        now = 2_000L
        storage.failReads = false
        advanceTimeBy(2.minutes)
        app.cancel()

        launchApp(storage, reports, FakeTelemetryConsent())

        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `a marker is not reset while the crashes it covers can't be set aside`() = runTest {
        val storage = FakeStorage(mapOf(MARKER to "4000"), saveVisibility = SaveVisibility.DEFERRED)

        launchApp(storage, 4_000L)
        advanceTimeBy(6.seconds)

        assertEquals(listOf("$MARKER.skipped"), storage.pendingSaves.map { it.key })
    }

    @Test
    fun `a silent build's crash is not sent by a reporting build that shares its storage`() = runTest {
        val storage = FakeStorage()

        launchApp(storage, 200L, telemetry = silent).cancel()
        // The silent build crashes at 1100, after its drain.
        now = 2_000L
        launchApp(storage, 200L, 1_100L).cancel()
        assertEquals("2000", storage.raw(MARKER))
        now = 3_000L
        launchApp(storage, 200L, 1_100L, 2_500L)

        assertEquals(listOf(2_500L), sentTimes())
        assertTrue(silent.calls.isEmpty(), silent.calls.toString())
    }

    @Test
    fun `a silent launch between two reporting ones makes the second skip everything so far`() = runTest {
        val storage = markedAt(100L)
        launchApp(storage, 200L).cancel()

        // 300 is the reporting build's own, and lost; 400 is the silent build's.
        launchApp(storage, 200L, 300L, telemetry = silent).cancel()
        assertEquals("", storage.raw(MARKER))
        launchApp(storage, 200L, 300L, 400L).cancel()
        now = 2_000L
        launchApp(storage, 200L, 300L, 400L, 1_500L)

        assertEquals(listOf(200L, 1_500L), sentTimes())
        assertTrue(silent.calls.isEmpty(), silent.calls.toString())
    }

    @Test
    fun `a silent build lists no crashes and clears every source's marker whatever the consent`() = runTest {
        val sources = setOf(source("one") { error("listed") }, source("two") { error("listed") })

        listOf(true, false).forEach { consent ->
            val storage = FakeStorage(mapOf("one" to "100", "two" to "200", "one.skipped" to "5000"))
            val app = launchApp(storage, sources, FakeTelemetryConsent(initial = consent), silent)

            assertTrue(app.isCompleted)
            assertEquals(listOf("", "", "5000"), listOf("one", "two", "one.skipped").map(storage::raw))
        }
        assertTrue(local.entries.isEmpty(), local.entries.toString())
    }

    @Test
    fun `a silent build writes nothing where there is no marker`() = runTest {
        val storage = FakeStorage()

        launchApp(storage, 200L, telemetry = silent)

        assertEquals(null, storage.raw(MARKER))
    }

    @Test
    fun `a silent build tries again until the marker is cleared`() = runTest {
        val storage = MemoryFirstStorage(MARKER to "100").apply { failWrites = true }
        val app = launchApp(storage, setOf(StoredCrashes(Reports(200L))), FakeTelemetryConsent(), silent)
        assertEquals("100", storage.written[MARKER])

        storage.failWrites = false
        advanceTimeBy(2.minutes)

        assertEquals("", storage.written[MARKER])
        assertTrue(app.isCompleted)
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
    fun `only a crash about to be sent is read and only once`() = runTest {
        val storage = FakeStorage(mapOf("unread" to "100"))
        val read = mutableListOf<Long>()
        val source = unreadSource(100L, 300L, 200L, 5_000L) { time -> NATIVE_CRASH.also { read += time } }

        repeat(2) { launchApp(storage, setOf(source), FakeTelemetryConsent()).cancel() }

        assertEquals(listOf(200L, 300L), read)
        assertEquals(listOf(200L, 300L), sentTimes())
    }

    @Test
    fun `no crash is read at the first launch or with consent off however often it is retried`() = runTest {
        val source = unreadSource(200L) { error("read") }
        launchApp(FakeStorage(), setOf(source), FakeTelemetryConsent())
        val storage = FakeStorage(mapOf("unread" to "100")).apply { failWrites = true }
        launchApp(storage, setOf(source), FakeTelemetryConsent(initial = false))
        advanceTimeBy(5.minutes)

        assertTrue(local.entries.none { "crash read" in it.message }, local.entries.toString())
    }

    @Test
    fun `crashes are read before the marker is saved`() = runTest {
        val storage = FakeStorage(mapOf("unread" to "100"), saveVisibility = SaveVisibility.DEFERRED)
        val source = unreadSource(200L) {
            assertTrue(storage.pendingSaves.isEmpty())
            NATIVE_CRASH
        }
        launchApp(storage, setOf(source), FakeTelemetryConsent())
        assertEquals(listOf("unread"), storage.pendingSaves.map { it.key })

        storage.flushSaves()
        runCurrent()

        assertEquals(listOf(200L), sentTimes())
    }

    @Test
    fun `a crash that can't be read is given up and leaves the others alone`() = runTest {
        val storage = FakeStorage(mapOf("unread" to "100"))
        val source = unreadSource(200L, 300L, 400L) { time ->
            when (time) {
                300L -> error("unreadable")
                400L -> throw CancellationException("not ours")
                else -> NATIVE_CRASH
            }
        }

        repeat(2) { launchApp(storage, setOf(source), FakeTelemetryConsent()).cancel() }

        assertEquals(listOf(200L), sentTimes())
        assertEquals("400", storage.raw("unread"))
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

    @Test
    fun `a report whose stack could not be built is sent without one`() = runTest {
        val printed = "java.io.IOException: boom\n\tat com.example.app.Reader.read(Reader.kt:42)"
        val report = report(200L).copy(stackTrace = printed, structuralStack = "")

        launchApp(markedAt(100L), Reports(listOf(report)), FakeTelemetryConsent())

        assertEquals("", telemetry.crashes.single().stack)
    }

    /** A source whose crashes are only read by [read], given the crash's time. */
    private fun unreadSource(vararg times: Long, read: (Long) -> TelemetryCrash) = object : CrashSource {
        override val markerKey = "unread"

        override fun crashes() = times.map { DatedCrash(it) { read(it) } }
    }

    private fun source(key: String, times: () -> List<Long>) = object : CrashSource {
        override val markerKey = key

        override fun crashes() = times().map { DatedCrash(it) { NATIVE_CRASH } }
    }

    private fun TestScope.launchApp(
        storage: FakeStorage,
        vararg crashes: Long,
        consent: TelemetryConsent = FakeTelemetryConsent(),
        telemetry: FakeTelemetry = this@CrashTelemetryDrainTest.telemetry,
    ): Job = launchApp(storage, setOf(StoredCrashes(Reports(*crashes))), consent, telemetry)

    private fun TestScope.launchApp(storage: Storage, reports: Reports, consent: TelemetryConsent): Job =
        launchApp(storage, setOf(StoredCrashes(reports)), consent)

    /** One launch of the app, drained as far as it gets without time passing. Cancel it to end the app. */
    private fun TestScope.launchApp(
        storage: Storage,
        sources: Set<CrashSource>,
        consent: TelemetryConsent,
        telemetry: FakeTelemetry = this@CrashTelemetryDrainTest.telemetry,
    ): Job = backgroundScope.launch { drain(storage, sources, consent, telemetry).run() }.also { runCurrent() }

    private fun drain(
        storage: Storage,
        sources: Set<CrashSource>,
        consent: TelemetryConsent,
        telemetry: FakeTelemetry = this.telemetry,
    ) = CrashTelemetryDrain(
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

    /** Like the desktop's file storage: a save shows in memory before it is [written], which may then fail. */
    private class MemoryFirstStorage(
        vararg initial: Pair<String, String>,
        private val memory: FakeStorage = FakeStorage(mapOf(*initial)),
    ) : Storage by memory {
        val written = mutableMapOf(*initial)
        var failWrites = false

        override fun saveString(key: String, value: String) {
            memory.saveString(key, value)
            if (failWrites) error("disk full")
            written[key] = value
        }

        fun afterRestart() = FakeStorage(written)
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

        val NATIVE_CRASH = TelemetryCrash("Native", "main", "", emptyList())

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
