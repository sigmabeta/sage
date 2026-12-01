package net.sigmabeta.sage.perfbench

import java.io.File

/**
 * `baseline --runs <a.json,b.json,...> --out <baseline.json>`.
 *
 * [recordings] are one device's result files, oldest first; the newest supplies the merged
 * document's fingerprint. [outFile] is the baseline file to write. [summaryFile], for scripts, receives
 * what the command prints (the summary, or the refusal) so a build's own stdout noise cannot get in
 * the way; stdout is unchanged.
 */
data class BaselineArgs(
    val recordings: List<File>,
    val outFile: File,
    val summaryFile: File? = null,
)

/** Parses `baseline`'s arguments, rejecting anything the command cannot honour. */
fun parseBaselineArgs(tokens: List<String>): BaselineArgs {
    val values = parseOptions(tokens, KNOWN_OPTIONS)
    val runs = requireNotNull(values["runs"]) { "baseline needs --runs <a.json,b.json,...> (oldest first)" }
    val out = requireNotNull(values["out"]) { "baseline needs --out <baseline.json>" }
    val recordings = runs.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map(::File)
    require(recordings.isNotEmpty()) { "baseline --runs names no files" }
    recordings.forEach { require(it.isFile) { "No recording at ${it.absolutePath}" } }
    return BaselineArgs(recordings = recordings, outFile = File(out), summaryFile = values["summary-out"]?.let(::File))
}

private val KNOWN_OPTIONS = setOf("runs", "out", "summary-out")
