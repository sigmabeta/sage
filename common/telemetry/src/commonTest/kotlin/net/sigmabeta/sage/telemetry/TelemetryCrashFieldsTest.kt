package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TelemetryCrashFieldsTest {
    @Test
    fun `a printed JVM stack keeps its type and frames and drops every other line`() {
        val message = "cannot read /home/alice/notes.txt\nand a second line of the message"
        val printed = "java.lang.IllegalStateException: $message\n" + """
            	at com.example.app.reader.FileReader.read(FileReader.kt:42)
            	at com.example.app.reader.FileReader.<init>(FileReader.kt:7)
            	at java.base/java.lang.Thread.run(Thread.java:1583)
            	at com.example.app.R8.a(Unknown Source:3)
            	at a.b.c(SourceFile:9)
            	Suppressed: java.lang.RuntimeException: close failed for Secret Title
            		at java.io.FileInputStream.close(FileInputStream.java:10)
            Caused by: java.io.FileNotFoundException: /home/alice/notes.txt (No such file)
            	at java.io.FileInputStream.open0(Native Method)
            	... 3 more
        """.trimIndent()

        assertEquals(
            """
            java.lang.IllegalStateException
            	at com.example.app.reader.FileReader.read(FileReader.kt:42)
            	at com.example.app.reader.FileReader.<init>(FileReader.kt:7)
            	at java.base/java.lang.Thread.run(Thread.java:1583)
            	at com.example.app.R8.a(Unknown Source:3)
            	at a.b.c(SourceFile:9)
            		at java.io.FileInputStream.close(FileInputStream.java:10)
            	at java.io.FileInputStream.open0(Native Method)
            """.trimIndent(),
            TelemetryCrashFields.printedStack("java.lang.IllegalStateException", message, printed),
        )
    }

    @Test
    fun `message text shaped like a stack is not in a printed stack`() {
        val shaped = listOf(
            "Caused by: Zelda",
            "Suppressed: Zelda: not found",
            "at /home/alice/SecretTitle(draft)",
            "\tat /home/alice/SecretTitle(draft)",
            "\tat Secret.Title(draft)",
            "\tat Secret.Title (Zelda.kt:1)",
        )
        // As the known message, as a cause's message, and from a toString() that is not `type: message`.
        val printed = listOf(
            "java.io.IOException: boom\n" + shaped.joinToString("\n"),
            "java.io.IOException: boom\nCaused by: java.io.IOException: x\n" + shaped.joinToString("\n"),
            "Zelda: not found\n" + shaped.joinToString("\n"),
        )

        printed.forEach {
            assertEquals("java.io.IOException", TelemetryCrashFields.printedStack("java.io.IOException", "boom", it))
        }
    }

    @Test
    fun `even a perfect frame in the known message is not in a printed stack`() {
        val message = "x\n\tat com.example.Zelda.secret(Zelda.kt:1)"
        val printed = "java.lang.Error: $message\n\tat a.B.c(D.kt:1)"

        assertEquals(
            "java.lang.Error\n\tat a.B.c(D.kt:1)",
            TelemetryCrashFields.printedStack("java.lang.Error", message, printed),
        )
    }

    @Test
    fun `a V8 stack keeps the error's type and its frames, with each URL reduced`() {
        val stack = listOf(
            "TypeError: Secret Title is undefined",
            "    at open (https://app.example.org/app/app.js:12:345)",
            "    at new Viewer (https://app.example.org/app.js:1:2)",
            "    at async bar (https://app.example.org/app/app.js:3:4)",
            "    at Object.baz [as qux] (https://app.example.org/app/app.js:5:6)",
            "    at https://app.example.org/app.js?v=3:4:5",
        ).joinToString("\n")

        assertEquals(
            listOf(
                "TypeError",
                "    at open (https://…/app.js:12:345)",
                "    at new Viewer (https://…/app.js:1:2)",
                "    at async bar (https://…/app.js:3:4)",
                "    at Object.baz [as qux] (https://…/app.js:5:6)",
                "    at https://…/app.js:4:5",
            ).joinToString("\n"),
            browserStack("TypeError", "Secret Title is undefined", stack),
        )
    }

    @Test
    fun `a Firefox or Safari stack is frames only`() {
        val stack = listOf(
            "map@[native code]",
            "open@https://app.example.org/app/app.js:12:345",
            "@https://app.example.org/app.js:7:8",
            "global code@https://app.example.org/app.js:9:1",
        ).joinToString("\n")

        assertEquals(
            "open@https://…/app.js:12:345\n@https://…/app.js:7:8\nglobal code@https://…/app.js:9:1",
            browserStack("TypeError", "Secret Title", stack),
        )
    }

    @Test
    fun `a Safari stack can start with native or WASM code and have async frames`() {
        val frames = "@https://app.example.org/app.js:1:2\nasync play@https://app.example.org/app.js:3:4"
        val kept = "@https://…/app.js:1:2\nasync play@https://…/app.js:3:4"
        val first = listOf(
            "map@[native code]",
            "@[native code]",
            "<?>.wasm-function[12]@[wasm code]",
            "render@wasm-function[12]",
            "wasm-stub@skiko:wasm-function[12]",
        )

        assertEquals(kept, browserStack("RuntimeError", "x", frames))
        first.forEach { assertEquals(kept, browserStack("RuntimeError", "x", "$it\n$frames"), it) }
    }

    @Test
    fun `a first frame that can't be kept costs a Firefox or Safari stack only that line`() {
        val frame = "play@https://app.example.org/app.js:3:4"
        val first = listOf(
            "get size@https://app.example.org/app.js:1:2",
            "#load@https://app.example.org/app.js:1:2",
            "読む@https://app.example.org/app.js:1:2",
            "load@blob:https://app.example.org/1234:1:2",
            "std::sort(int*, int*)@wasm-function[12]",
            "load@",
            "@",
        )

        first.forEach {
            assertEquals("play@https://…/app.js:3:4", browserStack("TypeError", "x", "$it\n$frame"), it)
        }
    }

    @Test
    fun `a V8 header that has an address in its message is not a first frame`() {
        val stack = "TypeError: alice@https://nas.example.org:1\nZelda@https://nas.example.org/zelda.js:1:2"

        assertEquals("", browserStack("TypeError", "changed", stack))
    }

    @Test
    fun `a V8 stack made before the message was set keeps its frames`() {
        val frame = "    at open (https://app.example.org/app.js:1:2)"
        val kept = "    at open (https://…/app.js:1:2)"

        assertEquals("Error\n$kept", browserStack("Error", "Loading failed", "Error\n$frame"))
        assertEquals("LoadError\n$kept", browserStack("LoadError", "Loading failed", "LoadError\n$frame"))
        // The name was set later too.
        assertEquals("LoadError\n$kept", browserStack("LoadError", "Loading failed", "RangeError\n$frame"))
    }

    @Test
    fun `only the error's own type or a built-in one is a V8 header without a message`() {
        val frame = "    at open (https://app.example.org/app.js:1:2)"

        listOf("Zelda\n$frame", "Error\nZelda\n$frame", "Error \n$frame", "Errors\n$frame").forEach {
            assertEquals("", browserStack("TypeError", "changed", it), it)
        }
    }

    @Test
    fun `a message that starts like a V8 header is still taken off whole`() {
        val message = "Error\n    at Zelda (https://nas.example.org/zelda.js:1:2)"
        val frame = "    at open (https://app.example.org/app.js:1:2)"

        assertEquals(
            "Error\n    at open (https://…/app.js:1:2)",
            TelemetryCrashFields.browserStack("Error", "", message, "$message\n$frame"),
        )
    }

    @Test
    fun `a message shaped like frames is not in a browser stack`() {
        val message = "x\nalice@https://nas.example.org:1\n    at Secret (https://nas.example.org/zelda.js:1:2)"
        val frame = "    at open (https://app.example.org/app.js:1:2)"

        assertEquals(
            "TypeError\n    at open (https://…/app.js:1:2)",
            browserStack("TypeError", message, "TypeError: $message\n$frame"),
        )
        // The name was set after the stack was made.
        assertEquals(
            "TypeError\n    at open (https://…/app.js:1:2)",
            browserStack("TypeError", message, "Error: $message\n$frame"),
        )
        // An empty name: V8 prints the message alone.
        assertEquals(
            "Error\n    at open (https://…/app.js:1:2)",
            TelemetryCrashFields.browserStack("Error", "", message, "$message\n$frame"),
        )
        // The message was changed after the stack was made, so where it ends is unknown.
        assertEquals("", browserStack("TypeError", "changed", "TypeError: $message\n$frame"))
        assertEquals("", browserStack("TypeError", "", "Zelda: not found\n$frame"))
        assertEquals("", browserStack("TypeError", "changed", "alice@https://nas.example.org:1\n$frame"))
    }

    @Test
    fun `a browser stack without a message starts with its type`() {
        assertEquals(
            "TypeError\n    at open (https://…/app.js:1:2)",
            browserStack("TypeError", null, "TypeError\n    at open (https://app.example.org/app.js:1:2)"),
        )
    }

    @Test
    fun `a browser frame whose function part carries text is dropped`() {
        assertEquals(
            "TypeError",
            browserStack("TypeError", "x", "TypeError: x\n    at Secret Title (https://app.example.org/app.js:1:2)"),
        )
    }

    @Test
    fun `a frame in the page itself keeps no part of the page's address`() {
        assertEquals(
            "TypeError\n    at https://…:12:3",
            browserStack("TypeError", "x", "TypeError: x\n    at https://app.example.org/search/Secret%20Title:12:3"),
        )
        assertEquals("open@https://…:1:2", browserStack("TypeError", "x", "open@https://app.example.org/Secret:1:2"))
    }

    @Test
    fun `an exception class that is not a type becomes unknown`() {
        assertEquals("java.util.Map\$Entry", TelemetryCrashFields.exceptionClass("java.util.Map\$Entry"))
        listOf("Secret Title", "Zelda: not found", "/home/alice", "alice@example.org", "").forEach {
            assertEquals("unknown", TelemetryCrashFields.exceptionClass(it))
        }
    }

    @Test
    fun `a thread name keeps its text but no server address`() {
        val expected = mapOf(
            "main" to "main",
            "DefaultDispatcher-worker-1" to "DefaultDispatcher-worker-1",
            "pool-2-thread-1" to "pool-2-thread-1",
            "OkHttp nas" to "OkHttp",
            "OkHttp nas.example.org" to "OkHttp",
            "OkHttp https://nas.example.org/..." to "OkHttp",
            "Fetch nas.example.org" to "Fetch …",
            "Fetch nas:8080" to "Fetch …",
            "RMI TCP Connection(2)-192.168.1.5" to "RMI TCP Connection(2)…",
            "Fetch https://nas.example.org/a/b" to "Fetch https://…/b",
        )

        assertEquals(expected, expected.mapValues { TelemetryCrashFields.threadName(it.key) })
        assertEquals(256, TelemetryCrashFields.threadName("t".repeat(1_000)).length)
    }

    @Test
    fun `a long stack is cut at a line boundary within the limit`() {
        val frame = "\tat com.example.app.Deep.recurse(Deep.kt:10)"

        val capped = TelemetryCrashFields.stack(listOf("java.lang.StackOverflowError") + List(1_000) { frame })

        assertTrue(capped.length <= 8_192, "length ${capped.length}")
        val lines = capped.lines()
        assertEquals("java.lang.StackOverflowError", lines.first())
        assertEquals("…", lines.last())
        assertTrue(lines.drop(1).dropLast(1).all { it == frame })
    }

    @Test
    fun `recent errors are the newest 16 tags, a blank one unknown`() {
        val tags = (1..19).map { "Tag$it" } + ""

        assertEquals((5..19).map { "Tag$it" } + "unknown", TelemetryCrashFields.recentErrors(tags))
    }

    private fun browserStack(name: String, message: String?, stack: String) =
        TelemetryCrashFields.browserStack(type = name, name = name, message = message, stack = stack)
}
