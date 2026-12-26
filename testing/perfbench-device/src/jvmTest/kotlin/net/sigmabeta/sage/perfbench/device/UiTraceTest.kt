@file:Suppress("MaxLineLength")

package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** The expected values are the macrobenchmark library's default config, version 1.5.0. */
class UiTraceTest {
    private val config = config(apiLevel = 34)

    private fun config(apiLevel: Int) =
        uiTraceConfig("com.example.app.benchmark", "com.example.app.macro", apiLevel)

    private fun values(field: String, config: String = this.config): List<String> =
        Regex("""\b$field: "?([^"\s]*)"?""").findAll(config).map { it.groupValues[1] }.toList()

    @Test
    fun matchesTheLibraryDefaultExactlyOnApi34() {
        assertEquals(
            expectedConfig(
                atraceCategories = """atrace_categories: "am" atrace_categories: "aidl" atrace_categories: "audio" atrace_categories: "binder_driver" atrace_categories: "camera" atrace_categories: "dalvik" atrace_categories: "freq" atrace_categories: "gfx" atrace_categories: "hal" atrace_categories: "idle" atrace_categories: "input" atrace_categories: "memreclaim" atrace_categories: "power" atrace_categories: "res" atrace_categories: "sched" atrace_categories: "sync" atrace_categories: "view" atrace_categories: "wm"""",
                atraceApps = """atrace_apps: "*"""",
            ),
            config(apiLevel = 34),
        )
    }

    @Test
    fun matchesTheLibraryDefaultExactlyOnApi28() {
        assertEquals(
            expectedConfig(
                atraceCategories = """atrace_categories: "am" atrace_categories: "aidl" atrace_categories: "audio" atrace_categories: "binder_driver" atrace_categories: "camera" atrace_categories: "dalvik" atrace_categories: "freq" atrace_categories: "gfx" atrace_categories: "hal" atrace_categories: "idle" atrace_categories: "input" atrace_categories: "memreclaim" atrace_categories: "power" atrace_categories: "res" atrace_categories: "sched" atrace_categories: "sync" atrace_categories: "view" atrace_categories: "wm"""",
                atraceApps = """atrace_apps: "com.example.app.benchmark" atrace_apps: "com.example.app.macro"""",
            ),
            config(apiLevel = 28),
        )
    }

    @Test
    fun matchesTheLibraryDefaultExactlyOnApi27() {
        assertEquals(
            expectedConfig(
                atraceCategories = """atrace_categories: "am" atrace_categories: "audio" atrace_categories: "binder_driver" atrace_categories: "camera" atrace_categories: "dalvik" atrace_categories: "freq" atrace_categories: "gfx" atrace_categories: "hal" atrace_categories: "idle" atrace_categories: "input" atrace_categories: "memreclaim" atrace_categories: "power" atrace_categories: "res" atrace_categories: "sched" atrace_categories: "view" atrace_categories: "wm"""",
                atraceApps = """atrace_apps: "com.example.app.benchmark" atrace_apps: "com.example.app.macro"""",
            ),
            config(apiLevel = 27),
        )
    }

    @Test
    fun doesNotAskForTrackEvent() {
        assertFalse("track_event" in config)
    }

    @Test
    fun leavesOutCategoriesAnOlderPhoneDoesNotOffer() {
        val left = values("atrace_categories") - values("atrace_categories", config(apiLevel = 27)).toSet()
        assertEquals(listOf("aidl", "sync"), left)
        assertEquals(values("atrace_categories"), values("atrace_categories", config(apiLevel = 28)))
    }

    @Test
    fun recordsEveryAppsSlicesOnlyWhereTheDefaultDoes() {
        assertEquals(listOf("*"), values("atrace_apps"))
        assertEquals(listOf("*"), values("atrace_apps", config(apiLevel = 29)))
        assertEquals(
            listOf("com.example.app.benchmark", "com.example.app.macro"),
            values("atrace_apps", config(apiLevel = 28)),
        )
    }

    @Test
    fun refusesAnythingButPackageNames() {
        assertFailsWith<IllegalArgumentException> { uiTraceConfig("com.example\" }", "com.example.macro", 34) }
        assertFailsWith<IllegalArgumentException> { uiTraceConfig("com.example.app", "*", 34) }
    }

    private fun expectedConfig(atraceCategories: String, atraceApps: String): String =
        EXPECTED_TEMPLATE
            .replace("%CATEGORIES%", atraceCategories)
            .replace("%APPS%", atraceApps)

    private companion object {
        val EXPECTED_TEMPLATE = """
            buffers { size_kb: 32768 fill_policy: RING_BUFFER }
            buffers { size_kb: 4096 fill_policy: RING_BUFFER }
            data_sources {
              config {
                name: "linux.ftrace"
                target_buffer: 0
                ftrace_config {
                  ftrace_events: "task/task_newtask" ftrace_events: "task/task_rename" ftrace_events: "sched/sched_process_exit" ftrace_events: "sched/sched_process_free" ftrace_events: "mm_event/mm_event_record" ftrace_events: "kmem/rss_stat" ftrace_events: "kmem/ion_heap_shrink" ftrace_events: "kmem/ion_heap_grow" ftrace_events: "ion/ion_stat" ftrace_events: "oom/oom_score_adj_update" ftrace_events: "disk" ftrace_events: "ufs/ufshcd_clk_gating" ftrace_events: "lowmemorykiller/lowmemory_kill"
                  %CATEGORIES%
                  %APPS%
                  compact_sched { enabled: true }
                }
              }
            }
            data_sources {
              config {
                name: "linux.process_stats"
                target_buffer: 1
                process_stats_config {
                  scan_all_processes_on_start: true
                  proc_stats_poll_ms: 10000
                }
              }
            }
            data_sources { config { name: "android.packages_list" target_buffer: 1 } }
            data_sources {
              config {
                name: "linux.sys_stats"
                target_buffer: 1
                sys_stats_config {
                  meminfo_period_ms: 1000
                  meminfo_counters: MEMINFO_MEM_TOTAL meminfo_counters: MEMINFO_MEM_FREE meminfo_counters: MEMINFO_MEM_AVAILABLE meminfo_counters: MEMINFO_BUFFERS meminfo_counters: MEMINFO_CACHED meminfo_counters: MEMINFO_SWAP_CACHED meminfo_counters: MEMINFO_ACTIVE meminfo_counters: MEMINFO_INACTIVE meminfo_counters: MEMINFO_ACTIVE_ANON meminfo_counters: MEMINFO_INACTIVE_ANON meminfo_counters: MEMINFO_ACTIVE_FILE meminfo_counters: MEMINFO_INACTIVE_FILE meminfo_counters: MEMINFO_UNEVICTABLE meminfo_counters: MEMINFO_SWAP_TOTAL meminfo_counters: MEMINFO_SWAP_FREE meminfo_counters: MEMINFO_DIRTY meminfo_counters: MEMINFO_WRITEBACK meminfo_counters: MEMINFO_ANON_PAGES meminfo_counters: MEMINFO_MAPPED meminfo_counters: MEMINFO_SHMEM
                }
              }
            }
            data_sources {
              config {
                name: "android.power"
                android_power_config {
                  battery_poll_ms: 250
                  battery_counters: BATTERY_COUNTER_CAPACITY_PERCENT battery_counters: BATTERY_COUNTER_CHARGE battery_counters: BATTERY_COUNTER_CURRENT
                  collect_power_rails: true
                }
              }
            }
            data_sources { config { name: "android.gpu.memory" } }
            data_sources { config { name: "android.surfaceflinger.frame" } }
            data_sources { config { name: "android.surfaceflinger.frametimeline" } }
            data_sources { config { name: "linux.system_info" target_buffer: 1 } }
            write_into_file: true
            file_write_period_ms: 2500
            flush_period_ms: 5000
            data_source_stop_timeout_ms: 2500
        """.trimIndent() + "\n"
    }
}
