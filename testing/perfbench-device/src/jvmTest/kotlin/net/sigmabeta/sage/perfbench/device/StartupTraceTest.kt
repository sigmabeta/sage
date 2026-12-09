package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StartupTraceTest {
    private val config = startupTraceConfig("com.example.app.benchmark")

    private fun values(field: String): List<String> =
        Regex("""\b$field: "([^"]*)"""").findAll(config).map { it.groupValues[1] }.toList()

    @Test
    fun asksOnlyForTheProbeDaemonsDataSources() {
        assertEquals(listOf("linux.ftrace", "linux.process_stats"), values("name"))
        assertEquals(STARTUP_TRACE_DATA_SOURCES, values("name"))
    }

    @Test
    fun leavesOutEverySdkServedSourceOfTheLibraryDefault() {
        val sdkServed = listOf(
            "track_event",
            "android.surfaceflinger.frame",
            "android.surfaceflinger.frametimeline",
            "android.gpu.memory",
            "android.power",
            "android.packages_list",
            "android.heapprofd",
            "linux.perf",
        )
        sdkServed.forEach { source -> assertTrue(source !in config, "$source is in the startup config") }
    }

    @Test
    fun recordsTheCategoriesTheStartupMetricReads() {
        // am: launching / activityResume / reportFullyDrawn; view and gfx: doFrame and DrawFrame.
        assertTrue(values("atrace_categories").containsAll(listOf("am", "view", "gfx")))
        assertEquals(listOf("com.example.app.benchmark"), values("atrace_apps"))
    }

    @Test
    fun namesThreadsStartedDuringTheTrace() {
        // A cold launch: the app's threads are created while recording.
        assertTrue(values("ftrace_events").containsAll(listOf("task/task_newtask", "task/task_rename")))
    }

    @Test
    fun namesThreadsThatAlreadyExisted() {
        // A warm launch reuses the running process: its RenderThread is named only by the start scan.
        assertTrue("scan_all_processes_on_start: true" in config)
        assertTrue("record_thread_names: true" in config)
    }

    @Test
    fun writesToFileWhileRecording() {
        assertTrue("write_into_file: true" in config)
        assertTrue("data_source_stop_timeout_ms: 2500" in config)
    }

    @Test
    fun bracesBalance() {
        assertEquals(config.count { it == '{' }, config.count { it == '}' })
    }

    @Test
    fun refusesAnythingButAPackageName() {
        listOf("", "app", "com.example\" }", "com..example", "1com.example").forEach { name ->
            assertFailsWith<IllegalArgumentException>(name) { startupTraceConfig(name) }
        }
    }
}
