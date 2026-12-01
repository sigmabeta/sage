package net.sigmabeta.sage.perfbench

/**
 * `perfbench` — the host-side companion to an app's device benchmarks. The device measures; this
 * CLI compares two runs so a local baseline can gate a regression, and merges several recordings
 * of one device into that baseline. Nothing here names an app: scenario ids, trace sections and
 * app-defined axes all come from the result documents.
 */
fun main(rawArgs: Array<String>) {
    when (val command = rawArgs.firstOrNull()) {
        null, "-h", "--help", "help" -> printUsage()

        "diff" -> runDiff(parseDiffArgs(rawArgs.drop(1)))

        "baseline" -> runBaseline(parseBaselineArgs(rawArgs.drop(1)))

        "label" -> runLabel(rawArgs.drop(1))

        else -> {
            println("Unknown command: $command\n")
            printUsage()
        }
    }
}

private fun printUsage() {
    println(
        """
        perfbench — performance benchmark results: compare runs, record baselines.

        Usage:
          perfbench diff --a <baseline> --b <current> [--threshold <ratio>] [--json]
                         [--out <report.json>] [--refusal-out <reason.txt>]
          perfbench baseline --runs <a.json,b.json,...> --out <baseline.json> [--summary-out <summary.txt>]
          perfbench label --result <results.json>

        diff compares every axis of two runs. A run argument is a results-<axis>.json file. It
        refuses (printing why, and no JSON) to print a ratio that would be meaningless: when the
        scenario sets differ, or when the fixture hashes differ or only one run has one.

        Scripts should read files instead of stdout, which a build can pollute with its own output
        (Gradle prints configuration-time lines even under -q): --out writes the JSON report there
        when the runs were compared, --refusal-out writes the refusal line there when they were not
        (never both), and baseline's --summary-out writes the summary or refusal. Stdout is unchanged.

        The ratio is baseline ÷ current over each axis's primary cost, so above 1 means the
        current run is better. The verdict is "regressed" when the overall geometric mean falls
        below --threshold (default $DEFAULT_REGRESSION_THRESHOLD). --json emits the machine-readable
        report, including `geometric_mean`, `threshold` and `regressed`.

        baseline merges several recordings of one device into a baseline (a record pass keeps
        $DEFAULT_RECORD_PASSES by default). Per scenario it keeps the whole entry of the recording whose
        diff metric is the median, so one lucky or unlucky run does not become the reference every
        later run is gated against. It prints each scenario's spread across the recordings, and
        refuses recordings diff would not compare. --runs lists the result files oldest first; the
        newest supplies the fingerprint.

        label prints the key a device's baseline is kept under: <model>-<abi>.

        Run it from an app that includes SAGE:
          ./gradlew :sage:testing:perfbench:run --args="diff --a <baseline> --b <current> --json"
        """.trimIndent(),
    )
}
