package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The expected values are the macrobenchmark library's default config, version 1.5.0. */
class UiTraceTest {
    private val config = config(apiLevel = 34)

    private fun config(apiLevel: Int) =
        uiTraceConfig("com.example.app.benchmark", "com.example.app.macro", apiLevel)

    private fun values(field: String, config: String = this.config): List<String> =
        Regex("""\b$field: "?([^"\s]*)"?""").findAll(config).map { it.groupValues[1] }.toList()

    @Test
    fun hasEveryDataSourceOfTheLibraryDefaultButTrackEvent() {
        assertEquals(
            listOf(
                "linux.ftrace",
                "linux.process_stats",
                "android.packages_list",
                "linux.sys_stats",
                "android.power",
                "android.gpu.memory",
                "android.surfaceflinger.frame",
                "android.surfaceflinger.frametimeline",
                "linux.system_info",
            ),
            values("name"),
        )
        assertFalse("track_event" in config)
    }

    @Test
    fun sendsEachSourceToTheSameBufferAsTheDefault() {
        // ftrace, then process stats, package list, system stats and system info; the rest name none.
        assertEquals(listOf("0", "1", "1", "1", "1"), values("target_buffer"))
        assertEquals(listOf("32768", "4096"), values("size_kb"))
        assertEquals(listOf("RING_BUFFER", "RING_BUFFER"), values("fill_policy"))
    }

    @Test
    fun keepsTheDefaultsFileCadenceAndStopTimeout() {
        assertEquals(listOf("true"), values("write_into_file"))
        assertEquals(listOf("2500"), values("file_write_period_ms"))
        assertEquals(listOf("5000"), values("flush_period_ms"))
        assertEquals(listOf("2500"), values("data_source_stop_timeout_ms"))
    }

    @Test
    fun recordsTheDefaultsEvents() {
        assertEquals(
            "task/task_newtask task/task_rename sched/sched_process_exit sched/sched_process_free " +
                "mm_event/mm_event_record kmem/rss_stat kmem/ion_heap_shrink kmem/ion_heap_grow ion/ion_stat " +
                "oom/oom_score_adj_update disk ufs/ufshcd_clk_gating lowmemorykiller/lowmemory_kill",
            values("ftrace_events").joinToString(" "),
        )
        assertEquals(
            "am aidl audio binder_driver camera dalvik freq gfx hal idle input memreclaim power res sched " +
                "sync view wm",
            values("atrace_categories").joinToString(" "),
        )
        assertTrue("compact_sched { enabled: true }" in config)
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
    fun pollsWhatTheDefaultPolls() {
        assertEquals(listOf("10000"), values("proc_stats_poll_ms"))
        assertEquals(listOf("1000"), values("meminfo_period_ms"))
        assertEquals(listOf("250"), values("battery_poll_ms"))
        assertEquals(20, values("meminfo_counters").toSet().size)
        assertEquals(
            listOf("BATTERY_COUNTER_CAPACITY_PERCENT", "BATTERY_COUNTER_CHARGE", "BATTERY_COUNTER_CURRENT"),
            values("battery_counters"),
        )
        assertEquals(listOf("true"), values("collect_power_rails"))
    }

    @Test
    fun bracesBalance() {
        assertEquals(config.count { it == '{' }, config.count { it == '}' })
    }

    @Test
    fun refusesAnythingButPackageNames() {
        assertFailsWith<IllegalArgumentException> { uiTraceConfig("com.example\" }", "com.example.macro", 34) }
        assertFailsWith<IllegalArgumentException> { uiTraceConfig("com.example.app", "*", 34) }
    }
}
