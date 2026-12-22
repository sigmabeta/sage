package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TelemetryCrashFieldsTest {
    @Test
    fun `a JVM stack keeps its frames and exception types and drops every message`() {
        val stack = """
            java.lang.IllegalStateException: cannot read /storage/emulated/0/Documents/alice/notes.txt
            and a second line of the message
            	at com.example.app.reader.FileReader.read(FileReader.kt:42)
            	at java.base/java.lang.Thread.run(Thread.java:1583)
            	at com.example.app.R8.a(Unknown Source:3)
            	Suppressed: java.lang.RuntimeException: close failed for Secret Title
            		at java.io.FileInputStream.close(FileInputStream.java:10)
            Caused by: java.io.FileNotFoundException: /storage/emulated/0/Documents/alice/notes.txt (No such file)
            	at java.io.FileInputStream.open0(Native Method)
            	... 3 more
        """.trimIndent()

        assertEquals(
            """
            java.lang.IllegalStateException
            	at com.example.app.reader.FileReader.read(FileReader.kt:42)
            	at java.base/java.lang.Thread.run(Thread.java:1583)
            	at com.example.app.R8.a(Unknown Source:3)
            	Suppressed: java.lang.RuntimeException
            		at java.io.FileInputStream.close(FileInputStream.java:10)
            Caused by: java.io.FileNotFoundException
            	at java.io.FileInputStream.open0(Native Method)
            	... 3 more
            """.trimIndent(),
            TelemetryCrashFields.stack(stack),
        )
    }

    @Test
    fun `a line shaped like a frame but carrying text is dropped`() {
        assertEquals(
            "java.lang.Error",
            TelemetryCrashFields.stack("java.lang.Error: x\n\tat a.B.c(Secret Title.txt)"),
        )
    }

    @Test
    fun `a browser frame whose function part carries text is dropped`() {
        assertEquals(
            "TypeError",
            TelemetryCrashFields.stack(
                "TypeError: x\n    at Secret Title (https://app.example.org/app/app.js:1:2)",
            ),
        )
    }

    @Test
    fun `a browser frame keeps its new, async and as-function prefixes`() {
        val stack = listOf(
            "TypeError",
            "    at new Foo (https://app.example.org/app/app.js:1:2)",
            "    at async bar (https://app.example.org/app/app.js:3:4)",
            "    at Object.baz [as qux] (https://app.example.org/app/app.js:5:6)",
        ).joinToString("\n")

        assertEquals(
            listOf(
                "TypeError",
                "    at new Foo (https://…/app.js:1:2)",
                "    at async bar (https://…/app.js:3:4)",
                "    at Object.baz [as qux] (https://…/app.js:5:6)",
            ).joinToString("\n"),
            TelemetryCrashFields.stack(stack),
        )
    }

    @Test
    fun `an exception class that is not a type becomes unknown`() {
        assertEquals("unknown", TelemetryCrashFields.exceptionClass("Secret Title"))
    }

    @Test
    fun `a browser stack keeps the error name and its frames, with each URL reduced`() {
        val stack = listOf(
            "TypeError: Secret Title is undefined",
            "and more of the message",
            "    at open (https://app.example.org/app/app.js:12:345)",
            "    at new Viewer (https://app.example.org/app.js:1:2)",
            "    at https://app.example.org/app.js?v=3:4:5",
            "open@https://app.example.org/app/app.js:12:345",
            "@https://app.example.org/app.js:7:8",
        ).joinToString("\n")

        assertEquals(
            listOf(
                "TypeError",
                "    at open (https://…/app.js:12:345)",
                "    at new Viewer (https://…/app.js:1:2)",
                "    at https://…/app.js:4:5",
                "open@https://…/app.js:12:345",
                "@https://…/app.js:7:8",
            ).joinToString("\n"),
            TelemetryCrashFields.stack(stack),
        )
    }

    @Test
    fun `a frame in the page itself keeps no part of the page's address`() {
        val stack = listOf(
            "TypeError: x",
            "    at https://app.example.org/search/Secret%20Title:12:3",
            "open@https://app.example.org/Secret:1:2",
        ).joinToString("\n")

        assertEquals("TypeError\n    at https://…:12:3\nopen@https://…:1:2", TelemetryCrashFields.stack(stack))
    }

    @Test
    fun `a thread name keeps its text but no server address`() {
        assertEquals("DefaultDispatcher-worker-1", TelemetryCrashFields.threadName("DefaultDispatcher-worker-1"))
        assertEquals("OkHttp https://…...", TelemetryCrashFields.threadName("OkHttp https://nas.example.org/..."))
        assertEquals(256, TelemetryCrashFields.threadName("t".repeat(1_000)).length)
    }

    @Test
    fun `a long stack is cut at a line boundary within the limit`() {
        val frame = "\tat com.example.app.Deep.recurse(Deep.kt:10)"
        val stack = (listOf("java.lang.StackOverflowError") + List(1_000) { frame }).joinToString("\n")

        val capped = TelemetryCrashFields.stack(stack)

        assertTrue(capped.length <= TelemetryCrashFields.MAX_STACK_LENGTH, "length ${capped.length}")
        val lines = capped.lines()
        assertEquals("java.lang.StackOverflowError", lines.first())
        assertEquals("…", lines.last())
        assertTrue(lines.drop(1).dropLast(1).all { it == frame })
    }

    @Test
    fun `recent errors are the newest 16 tags, a blank one unknown`() {
        val tags = (1..19).map { "Tag$it" } + ""

        val kept = TelemetryCrashFields.recentErrors(tags)

        assertEquals((5..19).map { "Tag$it" } + "unknown", kept)
    }
}
