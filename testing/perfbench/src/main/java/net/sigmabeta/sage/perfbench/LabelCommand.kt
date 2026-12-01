package net.sigmabeta.sage.perfbench

import java.io.File

/**
 * `label --result <results.json>` — prints the key that result's Baseline is kept under
 * (`<model>-<abi>`, see [baselineKey]), so a script and the harness never disagree about it.
 */
fun runLabel(tokens: List<String>) {
    require(tokens.size == 2 && tokens[0] == "--result") { "label needs --result <results.json>" }
    val file = File(tokens[1])
    when (val read = readResult(file)) {
        is ResultRead.Decoded -> println(read.result.machine.baselineKey())

        is ResultRead.Incompatible ->
            throw IllegalArgumentException("${file.absolutePath} is not a compatible perfbench result (${read.reason})")
    }
}
