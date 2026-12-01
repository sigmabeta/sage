package net.sigmabeta.sage.perfbench

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LabelCommandTest {
    @Test
    fun `prints the model and abi key of a result`() {
        val file = Files.createTempFile("perfbench", ".json").toFile().apply {
            deleteOnExit()
            writeText(
                """{"generated":"g","config":{"scenarios":[]},"machine":{"manufacturer":"Google","model":"Pixel 7",""" +
                    """"android_build":"b","abi":"arm64-v8a","thermal_status":"none","app_version":"1"},"axes":{}}""",
            )
        }

        assertEquals("Pixel_7-arm64-v8a", captured { runLabel(listOf("--result", file.path)) })
    }

    @Test
    fun `rejects bad arguments and unreadable results`() {
        assertThrows(IllegalArgumentException::class.java) { runLabel(emptyList()) }
        val bad = Files.createTempFile("perfbench", ".json").toFile().apply {
            deleteOnExit()
            writeText("nope")
        }
        assertThrows(IllegalArgumentException::class.java) { runLabel(listOf("--result", bad.path)) }
    }

    private fun captured(block: () -> Unit): String {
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
}
