@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.crash

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.telemetry.TelemetryCrash
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import net.sigmabeta.sage.testing.RecordingHatchet
import java.io.IOException
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * What becomes of the exits Android recorded, by `ApplicationExitInfo`'s own reason numbers. The clock reads 1000
 * unless a test moves it.
 */
class ExitInfoCrashesTest {
    private val telemetry = FakeTelemetry()
    private val silent = FakeTelemetry(isReporting = false)
    private val hatchet = RecordingHatchet()
    private var now = 1_000L

    @Test
    fun `only a native crash and an ANR are crashes`() {
        // ApplicationExitInfo's reasons: 0 to 16 as of API 36, and one that doesn't exist yet.
        val kept = (0..17).filter { reason -> source(exit(reason, 200L)).crashes().isNotEmpty() }

        assertEquals(listOf(NATIVE, ANR), kept)
    }

    @Test
    fun `without a trace the kind of crash is still sent`() {
        val crashes = source(exit(NATIVE, 200L), exit(ANR, 300L)).crashes()

        assertEquals(
            listOf(
                200L to TelemetryCrash("NativeCrash", "unknown", "", emptyList()),
                300L to TelemetryCrash("ANR", "main", "", emptyList()),
            ),
            crashes.map { it.timestampMs to it.read() },
        )
    }

    @Test
    fun `a trace that can't be opened or read costs only the stack`() {
        val unreadable = object : InputStream() {
            override fun read(): Int = throw IOException("gone")
        }
        val traces = listOf<() -> InputStream?>({ throw IOException("gone") }, { error("gone") }, { unreadable })

        traces.forEach { trace ->
            val exits = listOf(NATIVE, ANR).map { ProcessExit(it, 200L, PACKAGE, trace) }
            val crashes = source(*exits.toTypedArray()).crashes().map { it.read() }

            assertEquals(listOf("NativeCrash", "ANR"), crashes.map { it.exceptionClass })
            assertEquals(listOf("", ""), crashes.map { it.stack })
        }
    }

    @Test
    fun `listing the crashes opens no trace`() {
        var opened = 0
        val exits = listOf(NATIVE, ANR).map { reason ->
            ProcessExit(reason, 200L, PACKAGE) {
                opened++
                null
            }
        }

        val crashes = source(*exits.toTypedArray()).crashes()
        assertEquals(0, opened)

        assertEquals(listOf("NativeCrash", "ANR"), crashes.map { it.read().exceptionClass })
        assertEquals(2, opened)
    }

    @Test
    fun `below API 30 there is nothing and the system is not asked`() {
        (26..29).forEach { api ->
            assertEquals(emptyList(), ExitInfoCrashes(PACKAGE, api) { error("API $api has no exit info") }.crashes())
        }
        assertEquals(1, ExitInfoCrashes(PACKAGE, 30) { listOf(exit(ANR, 200L)) }.crashes().size)
    }

    @Test
    fun `every process of the app counts and nobody else's does`() {
        val names = listOf(
            PACKAGE,
            "$PACKAGE:playback",
            "$PACKAGE.other",
            "com.google.android.webview:sandboxed_process0:org.chromium.content.app.SandboxedProcessService0:0",
            "",
        )

        val kept = names.filter { source(ProcessExit(ANR, 200L, it) { null }).crashes().isNotEmpty() }

        assertEquals(listOf(PACKAGE, "$PACKAGE:playback"), kept)
    }

    @Test
    fun `the first drain sends nothing and sets its own marker`() = runTest {
        val storage = FakeStorage()

        repeat(2) { launchApp(storage, source(exit(NATIVE, 200L), exit(ANR, 300L))) }

        assertTrue(telemetry.calls.isEmpty())
        assertEquals("1000", storage.raw("telemetry.exit_info.reported_through_ms"))
        assertEquals(null, storage.raw("telemetry.crash.reported_through_ms"))
    }

    @Test
    fun `each native crash and ANR is sent once however many launches see it`() = runTest {
        val storage = markedAt100()

        val exits = source(exit(ANR, 300L), exit(CRASH, 250L), exit(NATIVE, 200L), exit(ANR, 100L))

        repeat(3) { launchApp(storage, exits) }

        assertEquals(listOf(200L to "NativeCrash", 300L to "ANR"), sent())
        assertEquals("300", storage.raw("telemetry.exit_info.reported_through_ms"))
    }

    @Test
    fun `with consent off nothing is sent and the marker moves on`() = runTest {
        val storage = markedAt100()

        launchApp(storage, source(exit(NATIVE, 200L)), consent = false)
        assertEquals("1000", storage.raw("telemetry.exit_info.reported_through_ms"))
        launchApp(storage, source(exit(NATIVE, 200L)), consent = true)

        assertTrue(telemetry.calls.isEmpty())
    }

    @Test
    fun `a silent build's exits are not sent by a reporting build that shares its storage`() = runTest {
        val storage = FakeStorage()

        launchApp(storage, source(exit(NATIVE, 200L)), telemetry = silent)
        // The silent build's ANR at 1100 comes after its drain.
        now = 2_000L
        repeat(2) { launchApp(storage, source(exit(NATIVE, 200L), exit(ANR, 1_100L))) }

        assertTrue(telemetry.calls.isEmpty() && silent.calls.isEmpty())
    }

    @Test
    fun `a silent launch between two reporting ones makes the second skip every exit so far`() = runTest {
        val storage = markedAt100()
        val exits = source(exit(NATIVE, 200L), exit(ANR, 300L))
        launchApp(storage, source(exit(NATIVE, 200L)))

        launchApp(storage, exits, telemetry = silent)
        assertEquals("", storage.raw("telemetry.exit_info.reported_through_ms"))
        launchApp(storage, exits)

        assertEquals(listOf(200L to "NativeCrash"), sent())
        assertTrue(silent.calls.isEmpty())
    }

    @Test
    fun `the crash files and the exit records don't depend on each other`() = runTest {
        val broken = ExitInfoCrashes(PACKAGE, 34) { throw SecurityException("no records today") }

        launchApp(markedAt100(), broken, Files { listOf(REPORT) })
        assertEquals(listOf(150L to "java.io.IOException"), sent())
        assertTrue("no records today" in hatchet.entries.single().message, hatchet.entries.toString())

        launchApp(markedAt100(), source(exit(ANR, 300L)), Files { error("no files today") })
        assertEquals(listOf(150L to "java.io.IOException", 300L to "ANR"), sent())
    }

    private fun source(vararg exits: ProcessExit) = ExitInfoCrashes(PACKAGE, 34) { exits.toList() }

    private fun exit(reason: Int, timestampMs: Long) = ProcessExit(reason, timestampMs, PACKAGE) { null }

    private fun markedAt100() = FakeStorage(
        mapOf("telemetry.exit_info.reported_through_ms" to "100", "telemetry.crash.reported_through_ms" to "100"),
    )

    private fun sent() = telemetry.crashes.map { it.timestamp?.toEpochMilliseconds() to it.exceptionClass }

    private fun TestScope.launchApp(
        storage: FakeStorage,
        exits: CrashSource,
        files: CrashReportStore? = null,
        consent: Boolean = true,
        telemetry: FakeTelemetry = this@ExitInfoCrashesTest.telemetry,
    ) {
        val drain = CrashTelemetryDrain(
            sources = setOfNotNull(exits, files?.let(::StoredCrashes)),
            storage = storage,
            consent = FakeTelemetryConsent(initial = consent),
            telemetry = telemetry,
            hatchet = hatchet,
            clock = object : Clock {
                override fun now(): Instant = Instant.fromEpochMilliseconds(now)
            },
        )
        val app = backgroundScope.launch { drain.run() }
        runCurrent()
        app.cancel()
    }

    private class Files(private val reports: () -> List<CrashReport>) : CrashReportStore {
        override fun list() = reports()

        override fun clear() = error("the drain must not delete a crash")
    }

    private companion object {
        const val PACKAGE = "com.example.app"
        const val CRASH = 4
        const val NATIVE = 5
        const val ANR = 6

        val REPORT = CrashReport(
            timestampMs = 150L,
            threadName = "main",
            exceptionClass = "java.io.IOException",
            message = null,
            stackTrace = "",
            appVersionName = "1.0",
            appVersionCode = 1,
            appBuildBranch = "main",
            isDebugBuild = false,
            recentErrors = emptyList(),
        )
    }
}
