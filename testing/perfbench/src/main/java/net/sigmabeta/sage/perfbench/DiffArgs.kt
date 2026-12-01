package net.sigmabeta.sage.perfbench

import java.io.File
import java.io.IOException

/**
 * `diff --a <baseline> --b <current> [--threshold <ratio>] [--json]`.
 *
 * Each side is a `results-<axis>.json` file. [json] emits the machine-readable [DiffReport]
 * instead of the human table. [threshold] is the overall geometric-mean ratio below which the
 * verdict is "regressed".
 *
 * [outFile] and [refusalFile] are for scripts: a build that prints to stdout at configuration time
 * (even under `-q`) can put noise ahead of the CLI's own output, so a consumer should read files.
 * [outFile] receives the JSON [DiffReport] when the runs were compared; [refusalFile] receives the
 * one-line refusal reason when they were not. Neither is written otherwise, and stdout is unchanged.
 */
data class DiffArgs(
    val baseline: File,
    val current: File,
    val json: Boolean,
    val threshold: Double = DEFAULT_REGRESSION_THRESHOLD,
    val outFile: File? = null,
    val refusalFile: File? = null,
)

/** Parses `diff`'s arguments, rejecting anything the command cannot honour. */
fun parseDiffArgs(tokens: List<String>): DiffArgs {
    val values = parseOptions(tokens, KNOWN_OPTIONS, flags = setOf("json"))
    val threshold = values["threshold"]?.let { raw ->
        raw.toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }
            ?: throw IllegalArgumentException("--threshold needs a positive number, was '$raw'")
    }
    return DiffArgs(
        threshold = threshold ?: DEFAULT_REGRESSION_THRESHOLD,
        baseline = File(requireNotNull(values["a"]) { "diff needs --a <baseline>" }),
        current = File(requireNotNull(values["b"]) { "diff needs --b <current>" }),
        json = values["json"] == "true",
        outFile = values["out"]?.let(::File),
        refusalFile = values["refusal-out"]?.let(::File),
    )
}

/** The result of reading a run's file: the decoded document, or why it is not compatible. */
internal sealed interface ResultRead {
    data class Decoded(val result: PerfResult) : ResultRead
    data class Incompatible(val file: File, val reason: String) : ResultRead
}

/** Reads a run's file, turning an undecodable result into a refusal instead of an exception. */
internal fun readResult(file: File): ResultRead =
    try {
        ResultRead.Decoded(PerfbenchJson.decodeFromString(file.readText()))
    } catch (e: IllegalArgumentException) {
        // SerializationException is an IllegalArgumentException, as is an unparseable number.
        ResultRead.Incompatible(file, e.message ?: "unreadable perfbench result")
    } catch (e: IOException) {
        ResultRead.Incompatible(file, e.message ?: "unreadable perfbench result")
    }

private val KNOWN_OPTIONS = setOf("a", "b", "json", "threshold", "out", "refusal-out")
