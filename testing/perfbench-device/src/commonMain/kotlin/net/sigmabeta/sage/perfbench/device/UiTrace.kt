package net.sigmabeta.sage.perfbench.device

/**
 * The Perfetto config, as a text proto, that a `ui` Scenario records with: the macrobenchmark library's
 * own default **minus its `track_event` data source**, and nothing else changed.
 *
 * The default asks for `track_event` with no producer filter, so every process on the phone that embeds
 * the Perfetto SDK takes part in the session. Before v49, Perfetto also waits for one that Android has
 * frozen, which can't answer: each trace start then takes 30 s (`perfetto --background-wait` gives up with
 * exit code 2, and the library carries on) and each stop about 7 s. The frame metrics read the
 * SurfaceFlinger frame timeline and ftrace, and a trace section is an ftrace slice, so none of them needs it.
 *
 * A caller-supplied config costs two of the library's options, both off unless an instrumentation argument
 * turns them on: stack sampling (`androidx.benchmark.profiling.mode=StackSampling`) adds its data sources to
 * the default config only, and Perfetto SDK tracing (`androidx.benchmark.perfettoSdkTracing.enable`, which
 * is composition tracing) writes `track_event` packets, which this config does not record.
 *
 * **This copies `PerfettoConfig.Benchmark` of androidx.benchmark 1.5.0**, whose content no API gives out.
 * When that version changes, compare `perfetto/PerfettoConfig.kt` and `perfetto/AtraceTag.kt` in the new
 * `benchmark-common` sources with this file: the data sources and their target buffers, the ftrace events,
 * the atrace categories and their API levels, the atrace apps, the meminfo and battery counters, and the
 * buffers, periods and stop timeout, which [startupTraceConfig] shares.
 *
 * @param targetPackage the app being measured.
 * @param testPackage the benchmark's own package, whose slices the default records too.
 * @param apiLevel the phone's `Build.VERSION.SDK_INT`; the default depends on it.
 */
fun uiTraceConfig(targetPackage: String, testPackage: String, apiLevel: Int): String {
    val packages = listOf(targetPackage, testPackage)
    packages.forEach(::requirePackageName)
    val atraceApps = if (apiLevel >= ATRACE_ALL_APPS_API) listOf("*") else packages
    return perfettoTextConfig(
        listOf(
            ftraceSource(atraceApps, apiLevel),
            """
            data_sources {
              config {
                name: "linux.process_stats"
                target_buffer: 1
                process_stats_config {
                  scan_all_processes_on_start: true
                  proc_stats_poll_ms: $PROC_STATS_POLL_MS
                }
              }
            }
            data_sources { config { name: "android.packages_list" target_buffer: 1 } }
            data_sources {
              config {
                name: "linux.sys_stats"
                target_buffer: 1
                sys_stats_config {
                  meminfo_period_ms: $MEMINFO_PERIOD_MS
                  ${MEMINFO_COUNTERS.joinToString(" ") { "meminfo_counters: MEMINFO_$it" }}
                }
              }
            }
            data_sources {
              config {
                name: "android.power"
                android_power_config {
                  battery_poll_ms: $BATTERY_POLL_MS
                  ${BATTERY_COUNTERS.joinToString(" ") { "battery_counters: BATTERY_COUNTER_$it" }}
                  collect_power_rails: true
                }
              }
            }
            data_sources { config { name: "android.gpu.memory" } }
            data_sources { config { name: "android.surfaceflinger.frame" } }
            data_sources { config { name: "android.surfaceflinger.frametimeline" } }
            data_sources { config { name: "linux.system_info" target_buffer: 1 } }
            """.trimIndent(),
        ),
    )
}

private fun ftraceSource(atraceApps: List<String>, apiLevel: Int): String {
    val unavailable = if (apiLevel >= ATRACE_AIDL_SYNC_API) emptyList() else listOf("aidl", "sync")
    val categories = UI_ATRACE_CATEGORIES - unavailable
    return """
        data_sources {
          config {
            name: "linux.ftrace"
            target_buffer: 0
            ftrace_config {
              ${repeatedField("ftrace_events", PROCESS_TRACKING_EVENTS + UI_FTRACE_EVENTS)}
              ${repeatedField("atrace_categories", categories)}
              ${repeatedField("atrace_apps", atraceApps)}
              compact_sched { enabled: true }
            }
          }
        }
    """.trimIndent()
}

/** Memory, disk and low-memory-kill events. */
private val UI_FTRACE_EVENTS = listOf(
    "mm_event/mm_event_record",
    "kmem/rss_stat",
    "kmem/ion_heap_shrink",
    "kmem/ion_heap_grow",
    "ion/ion_stat",
    "oom/oom_score_adj_update",
    "disk",
    "ufs/ufshcd_clk_gating",
    "lowmemorykiller/lowmemory_kill",
)

private val UI_ATRACE_CATEGORIES = listOf(
    "am",
    "aidl",
    "audio",
    "binder_driver",
    "camera",
    "dalvik",
    "freq",
    "gfx",
    "hal",
    "idle",
    "input",
    "memreclaim",
    "power",
    "res",
    "sched",
    "sync",
    "view",
    "wm",
)

private val MEMINFO_COUNTERS = listOf(
    "MEM_TOTAL",
    "MEM_FREE",
    "MEM_AVAILABLE",
    "BUFFERS",
    "CACHED",
    "SWAP_CACHED",
    "ACTIVE",
    "INACTIVE",
    "ACTIVE_ANON",
    "INACTIVE_ANON",
    "ACTIVE_FILE",
    "INACTIVE_FILE",
    "UNEVICTABLE",
    "SWAP_TOTAL",
    "SWAP_FREE",
    "DIRTY",
    "WRITEBACK",
    "ANON_PAGES",
    "MAPPED",
    "SHMEM",
)

private val BATTERY_COUNTERS = listOf("CAPACITY_PERCENT", "CHARGE", "CURRENT")

/** Below this API level the default leaves out `aidl` and `sync`. Its other conditions are below SAGE's minimum. */
private const val ATRACE_AIDL_SYNC_API = 28

/** From this API level the default records the atrace slices of every app, not only the two named. */
private const val ATRACE_ALL_APPS_API = 29
private const val MEMINFO_PERIOD_MS = 1_000
private const val BATTERY_POLL_MS = 250
