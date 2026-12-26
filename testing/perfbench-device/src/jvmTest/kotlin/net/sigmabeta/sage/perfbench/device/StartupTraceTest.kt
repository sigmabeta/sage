@file:Suppress("MaxLineLength")

package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StartupTraceTest {
    private val config = startupTraceConfig("com.example.app.benchmark")

    @Test
    fun recordsExactlyTheExpectedConfig() {
        assertEquals(EXPECTED_CONFIG, config)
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
    fun refusesAnythingButAPackageName() {
        listOf("", "app", "com.example\" }", "com..example", "1com.example").forEach { name ->
            assertFailsWith<IllegalArgumentException>(name) { startupTraceConfig(name) }
        }
    }

    private companion object {
        /**
         * What the startup metric needs from it:
         * - `am` has the launching, activityResume and reportFullyDrawn slices; `view` and `gfx` have doFrame
         *   and DrawFrame.
         * - The task events name threads that start during the trace, as in a cold launch.
         * - The start scan with thread names covers a warm launch, whose RenderThread already exists.
         */
        val EXPECTED_CONFIG = """
            buffers { size_kb: 32768 fill_policy: RING_BUFFER }
            buffers { size_kb: 4096 fill_policy: RING_BUFFER }
            data_sources {
              config {
                name: "linux.ftrace"
                target_buffer: 0
                ftrace_config { ftrace_events: "task/task_newtask" ftrace_events: "task/task_rename" ftrace_events: "sched/sched_process_exit" ftrace_events: "sched/sched_process_free" atrace_categories: "am" atrace_categories: "dalvik" atrace_categories: "gfx" atrace_categories: "input" atrace_categories: "res" atrace_categories: "view" atrace_categories: "wm" atrace_apps: "com.example.app.benchmark" }
              }
            }
            data_sources {
              config {
                name: "linux.process_stats"
                target_buffer: 1
                process_stats_config {
                  scan_all_processes_on_start: true
                  record_thread_names: true
                  proc_stats_poll_ms: 10000
                }
              }
            }
            write_into_file: true
            file_write_period_ms: 2500
            flush_period_ms: 5000
            data_source_stop_timeout_ms: 2500
        """.trimIndent() + "\n"
    }
}
