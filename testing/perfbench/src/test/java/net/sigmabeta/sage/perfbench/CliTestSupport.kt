package net.sigmabeta.sage.perfbench

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlinx.serialization.encodeToString

/** A result with one ui scenario, written to a temp file. */
internal fun tempResult(frameP50Ms: Double, scenario: String = "ui.home_scroll", fixtureHash: String? = null): File =
    Files.createTempFile("perfbench", ".json").toFile().apply {
        deleteOnExit()
        val result = PerfResult(
            generated = "2026-11-11T12:00:00+00:00",
            config = PerfConfig(scenarios = listOf(scenario)),
            machine = DeviceFingerprint("Google", "Pixel 8", "AP1A", "arm64-v8a", "none", "0.1.0"),
            axes = mapOf(
                "ui" to UiAxis(
                    config = UiAxisConfig(iterations = 5),
                    results = listOf(UiResult(scenario, 100, frameP50Ms, frameP50Ms, frameP50Ms, null, emptyList())),
                ),
            ),
            fixtureHash = fixtureHash,
        )
        writeText(PerfbenchJson.encodeToString(PerfResult.serializer(), result))
    }

/** What [block] printed to stdout, trimmed. */
internal fun captured(block: () -> Unit): String {
    val original = System.out
    val buffer = ByteArrayOutputStream()
    System.setOut(PrintStream(buffer))
    try {
        block()
    } finally {
        System.setOut(original)
    }
    return buffer.toString().trim()
}
