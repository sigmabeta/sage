package net.sigmabeta.sage.perfbench.device

/**
 * The data sources a startup trace records. Both are served by `traced_probes`, the platform's own
 * probe daemon, and together they hold every slice `StartupTimingMetric` reads: the `launching:` and
 * `MetricsLogger:launchObserverNotifyIntentStarted` slices in system_server, the app's
 * `activityResume`, `Choreographer#doFrame` and `reportFullyDrawn() for …` slices, the RenderThread's
 * `DrawFrame` slices, and the process and thread names that tie them to the app.
 */
val STARTUP_TRACE_DATA_SOURCES = listOf("linux.ftrace", "linux.process_stats")

/**
 * The Perfetto config, as a text proto, that a startup Scenario records with instead of the
 * macrobenchmark library's default.
 *
 * The default also asks for SDK-served data sources (`track_event`, with no producer filter, plus
 * SurfaceFlinger, GPU-memory, power and package-list sources). Every process on the phone that embeds
 * the Perfetto SDK is offered `track_event`, and one that never acknowledges the start stalls the
 * session: `perfetto --background-wait` gives up after 30 s with exit code 2, the library carries on,
 * and the recording dies around the measured launch, so the trace is cut off mid-startup. The metric
 * then reports `No RT frame slice … ends after reportFullyDrawn`, or, when the cut lands before the
 * launch, every iteration is empty and the run fails with `Unable to read any metrics`. Asking only
 * for what the metric reads keeps unrelated processes out of the session.
 *
 * Thread names come from two places. Threads started during the trace (a cold launch) are named by
 * the `task_newtask` and `task_rename` ftrace events. Threads that already existed (a warm launch
 * reuses the running process and its RenderThread) are named only by the start-up process scan, and
 * only with `record_thread_names`. The library's default gets those names from `sched_switch`
 * instead. Without either, a warm trace has no thread called `RenderThread` and the metric reports
 * nothing.
 */
fun startupTraceConfig(targetPackage: String): String {
    requirePackageName(targetPackage)
    val (ftrace, processStats) = STARTUP_TRACE_DATA_SOURCES
    val ftraceEvents = repeatedField("ftrace_events", PROCESS_TRACKING_EVENTS)
    val categories = repeatedField("atrace_categories", STARTUP_ATRACE_CATEGORIES)
    val dataSources = """
        data_sources {
          config {
            name: "$ftrace"
            target_buffer: 0
            ftrace_config { $ftraceEvents $categories atrace_apps: "$targetPackage" }
          }
        }
        data_sources {
          config {
            name: "$processStats"
            target_buffer: 1
            process_stats_config {
              scan_all_processes_on_start: true
              record_thread_names: true
              proc_stats_poll_ms: $PROC_STATS_POLL_MS
            }
          }
        }
    """.trimIndent()
    return perfettoTextConfig(listOf(dataSources))
}

/**
 * `am`: the launch, activityResume and reportFullyDrawn slices; `view` and `gfx`: the UI-thread and
 * RenderThread frame slices. The rest make the trace readable by hand. All are available without root
 * on every API level the macrobenchmark library supports.
 */
private val STARTUP_ATRACE_CATEGORIES = listOf("am", "dalvik", "gfx", "input", "res", "view", "wm")
