package net.sigmabeta.sage.crash

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.HatchetError
import net.sigmabeta.sage.logging.RecentErrors
import net.sigmabeta.sage.testing.RecordingHatchet
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Crashes are simulated by calling the installed handler; each test restores the one it found. */
class FileCrashReporterTest {
    private lateinit var parent: File
    private lateinit var crashDir: File
    private var originalHandler: Thread.UncaughtExceptionHandler? = null
    private val delegated = mutableListOf<Throwable>()

    @BeforeTest
    fun setUp() {
        parent = Files.createTempDirectory("crash-reporter-test").toFile()
        crashDir = File(parent, "crashes")
        originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, throwable -> delegated += throwable }
    }

    @AfterTest
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(originalHandler)
        parent.deleteRecursively()
    }

    @Test
    fun `a report has the file name and the fields installed apps already have`() {
        val errors = RecentErrors().apply {
            add(HatchetError(timestamp = 100L, tag = "Loader", thread = "io", message = "load failed"))
        }
        reporter(RecordingHatchet(errors), now = { 12_345L }).install()
        val crash = IllegalStateException("kaboom").apply {
            stackTrace = arrayOf(StackTraceElement("com.example.app.Importer", "run", "Importer.kt", 42))
        }

        handler().uncaughtException(Thread("importer-1"), crash)

        assertEquals(listOf("crash-12345.json"), crashDir.list().orEmpty().toList())
        val written = Json.parseToJsonElement(File(crashDir, "crash-12345.json").readText()).jsonObject
        val expected = Json.parseToJsonElement(CRASH_12345_JSON).jsonObject
        assertEquals(expected.keys.toList(), written.keys.toList())
        expected.forEach { (field, value) -> assertEquals(value, written[field], field) }
    }

    @Test
    fun `the report is on disk before the previous handler runs`() {
        var filesSeen: List<String>? = null
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> filesSeen = crashDir.list()?.toList() }
        reporter(now = { 5L }).install()

        crash()

        assertEquals(listOf("crash-5.json"), filesSeen)
    }

    @Test
    fun `the previous handler runs even when the report can't be written`() {
        crashDir.writeText("a file where the directory should be")
        val hatchet = RecordingHatchet()
        reporter(hatchet).install()

        val thrown = crash()

        assertSame(thrown, delegated.single())
        assertEquals(1, hatchet.errors.size)
    }

    @Test
    fun `the previous handler runs even when the logger throws`() {
        val throwing = object : Hatchet by RecordingHatchet() {
            override val recentErrors: List<HatchetError> get() = error("logger is broken")

            override fun e(message: String) = error("logger is broken")
        }
        reporter(throwing).install()

        val thrown = crash()

        assertSame(thrown, delegated.single())
    }

    @Test
    fun `without a previous handler the crash is still printed`() {
        Thread.setDefaultUncaughtExceptionHandler(null)
        reporter().install()
        val stderr = System.err
        val printed = ByteArrayOutputStream()

        System.setErr(PrintStream(printed, true))
        try {
            crash()
        } finally {
            System.setErr(stderr)
        }

        val start = "Exception in thread \"${Thread.currentThread().name}\" java.lang.RuntimeException: boom"
        assertTrue(printed.toString().startsWith(start), printed.toString())
    }

    @Test
    fun `installing twice adds one handler`() {
        val reporter = reporter()
        reporter.install()
        val installed = handler()

        reporter.install()

        assertSame(installed, handler())
        crash()
        assertEquals(1, delegated.size)
    }

    @Test
    fun `the newest 20 reports are kept`() {
        var clock = 0L
        reporter(now = { clock }).install()

        repeat(25) {
            clock = it.toLong()
            crash()
        }

        assertEquals((5..24).map { "crash-$it.json" }.toSet(), crashDir.list().orEmpty().toSet())
    }

    @Test
    fun `a failed write leaves no temporary file behind`() {
        // A non-empty directory with the report's name makes the final move fail.
        File(crashDir, "crash-5.json/occupied").mkdirs()
        reporter(now = { 5L }).install()

        crash()

        assertEquals(listOf("crash-5.json"), crashDir.list().orEmpty().toList())
    }

    private fun reporter(hatchet: Hatchet = RecordingHatchet(), now: () -> Long = { 0L }) = FileCrashReporter(
        crashDir = crashDir,
        appInfo = AppInfo(
            isDebug = true,
            versionName = "1.2.3",
            versionCode = 7,
            buildTimeMs = null,
            buildBranch = "beta",
        ),
        hatchet = hatchet,
        now = now,
    )

    private fun crash(): Throwable =
        RuntimeException("boom").also { handler().uncaughtException(Thread.currentThread(), it) }

    private fun handler(): Thread.UncaughtExceptionHandler = assertNotNull(Thread.getDefaultUncaughtExceptionHandler())
}
