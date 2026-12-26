package net.sigmabeta.sage.perfbench.device

/**
 * A whole Perfetto config as a text proto: [dataSources] with the macrobenchmark library's own two
 * buffers, file cadence and stop timeout. It dumps to file before the ring buffer can wrap, and stops
 * quickly when a data source is slow to acknowledge the stop.
 */
internal fun perfettoTextConfig(dataSources: List<String>): String {
    val buffers = """
        buffers { size_kb: $MAIN_BUFFER_KB fill_policy: RING_BUFFER }
        buffers { size_kb: $PROCESS_BUFFER_KB fill_policy: RING_BUFFER }
    """.trimIndent()
    val file = """
        write_into_file: true
        file_write_period_ms: $FILE_WRITE_PERIOD_MS
        flush_period_ms: $FLUSH_PERIOD_MS
        data_source_stop_timeout_ms: $STOP_TIMEOUT_MS
    """.trimIndent()
    return (listOf(buffers) + dataSources + file).joinToString("\n", postfix = "\n")
}

/** [names] as the entries of a repeated string [field]. */
internal fun repeatedField(field: String, names: List<String>): String =
    names.joinToString(" ") { """$field: "$it"""" }

/** Refuses anything that is not a package name, so that a name can't break out of its quotes in a config. */
internal fun requirePackageName(name: String) =
    require(PACKAGE_NAME.matches(name)) { "Not an Android package name: '$name'" }

/** Process tracking, so slices on short-lived and freshly started threads keep their names. */
internal val PROCESS_TRACKING_EVENTS = listOf(
    "task/task_newtask",
    "task/task_rename",
    "sched/sched_process_exit",
    "sched/sched_process_free",
)

internal const val PROC_STATS_POLL_MS = 10_000

private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

private const val MAIN_BUFFER_KB = 32_768
private const val PROCESS_BUFFER_KB = 4_096
private const val FILE_WRITE_PERIOD_MS = 2_500
private const val FLUSH_PERIOD_MS = 5_000
private const val STOP_TIMEOUT_MS = 2_500
