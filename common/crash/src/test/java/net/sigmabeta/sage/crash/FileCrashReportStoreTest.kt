package net.sigmabeta.sage.crash

import net.sigmabeta.sage.logging.BluntHatchet
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileCrashReportStoreTest {
    private lateinit var crashDir: File
    private val store get() = FileCrashReportStore(crashDir, BluntHatchet())

    @BeforeTest
    fun setUp() {
        crashDir = Files.createTempDirectory("crash-store-test").toFile()
    }

    @AfterTest
    fun tearDown() {
        crashDir.deleteRecursively()
    }

    @Test
    fun `a report stored by an installed app is read in full`() {
        write("crash-12345.json", CRASH_12345_JSON)

        assertEquals(
            listOf(
                CrashReport(
                    timestampMs = 12_345L,
                    threadName = "importer-1",
                    exceptionClass = "java.lang.IllegalStateException",
                    message = "kaboom",
                    stackTrace = listOf(
                        "java.lang.IllegalStateException: kaboom",
                        "\tat com.example.app.Importer.run(Importer.kt:42)",
                        "",
                    ).joinToString("\n"),
                    appVersionName = "1.2.3",
                    appVersionCode = 7,
                    appBuildBranch = "beta",
                    isDebugBuild = true,
                    recentErrors = listOf(CrashReport.RecentError(100L, "Loader", "io", "load failed")),
                ),
            ),
            store.list(),
        )
    }

    @Test
    fun `an empty or missing directory has no reports`() {
        assertTrue(store.list().isEmpty())
        crashDir.delete()
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `reports are listed newest first`() {
        listOf(100L, 300L, 200L).forEach(::writeReport)

        assertEquals(listOf(300L, 200L, 100L), store.list().map { it.timestampMs })
    }

    @Test
    fun `a corrupt report is skipped and the others are listed`() {
        writeReport(100L)
        write("crash-200.json", "{ not valid json")
        writeReport(300L)

        assertEquals(listOf(300L, 100L), store.list().map { it.timestampMs })
    }

    @Test
    fun `a report with a field this build doesn't know is read`() {
        write("crash-12345.json", CRASH_12345_JSON.replaceFirst("{", """{ "added": 1, """))

        assertEquals(listOf(12_345L), store.list().map { it.timestampMs })
    }

    @Test
    fun `other files are neither listed nor cleared`() {
        writeReport(100L)
        val others = setOf("notes.txt", "crash-200.json.tmp")
        others.forEach { write(it, "keep me") }
        assertEquals(listOf(100L), store.list().map { it.timestampMs })

        store.clear()

        assertEquals(others, crashDir.list().orEmpty().toSet())
    }

    private fun writeReport(timestampMs: Long) =
        write("crash-$timestampMs.json", CRASH_12345_JSON.replaceFirst("12345", timestampMs.toString()))

    private fun write(name: String, text: String) = File(crashDir, name).writeText(text)
}
