package net.sigmabeta.sage.crash

import net.sigmabeta.sage.telemetry.TelemetryCrash
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What is read from the trace Android keeps of a native crash (a tombstone) and of an ANR (text). */
class ExitTraceTest {
    @Test
    fun `a native crash has its signal, the crashing thread and that thread's frames`() {
        assertEquals(
            TelemetryCrash("SIGABRT", "RenderThread", TOMBSTONE_STACK, emptyList()),
            nativeCrash(tombstone(threadName = "RenderThread")),
        )
    }

    @Test
    fun `a tombstone is read as the protobuf wire format has it`() {
        // tid 7; signal 11, SIGSEGV; thread 7 is RenderThread, at abort+20, pc 0x1010 in /system/lib64/libc.so.
        val bytes = """
            30 07 52 0b 08 0b 12 07 53 49 47 53 45 47 56 82 01 39 08 07 12 35 08 07 12 0c 52 65 6e 64 65 72 54 68
            72 65 61 64 22 23 08 90 20 22 05 61 62 6f 72 74 28 14 32 15 2f 73 79 73 74 65 6d 2f 6c 69 62 36 34 2f 6c 69 62 63
            2e 73 6f
        """.trim().split(Regex("""\s+""")).map { it.toInt(16).toByte() }.toByteArray()

        assertEquals(
            TelemetryCrash("SIGSEGV", "RenderThread", "\t#00 pc 0000000000001010  libc.so (abort+20)", emptyList()),
            nativeCrash(bytes),
        )
    }

    @Test
    fun `an ANR has the main thread's frames, native and Java`() {
        assertEquals(TelemetryCrash("ANR", "main", ANR_STACK, emptyList()), anr(ANR_TRACE))
    }

    @Test
    fun `only the signals Android names are sent by name`() {
        val expected = mapOf(
            "SIGABRT" to "SIGABRT",
            "SIGBUS" to "SIGBUS",
            "SIGFPE" to "SIGFPE",
            "SIGILL" to "SIGILL",
            "SIGSEGV" to "SIGSEGV",
            "SIGSTKFLT" to "SIGSTKFLT",
            "SIGSTOP" to "SIGSTOP",
            "SIGSYS" to "SIGSYS",
            "SIGTRAP" to "SIGTRAP",
            "?" to "NativeCrash",
            "<debuggerd signal>" to "NativeCrash",
            "" to "NativeCrash",
            "Zelda" to "NativeCrash",
            "SIGZELDA" to "NativeCrash",
        )

        assertEquals(expected, expected.mapValues { nativeCrash(tombstone(signal = it.key)).exceptionClass })
    }

    @Test
    fun `a crashing thread's name is sent only if it is one every app has`() {
        val sent = listOf(
            "RenderThread", "HeapTaskDaemon", "FinalizerDaemon", "FinalizerWatchd", "ReferenceQueueD",
            "Jit thread pool", "DefaultDispatch", "DefaultExecutor", "AsyncTask #1", "AsyncTask #123",
            "pool-2-thread-1", "pool-12-thread-", "binder:4200_3", "binder:12345_1A",
        )
        val reduced = mapOf("OkHttp TaskRunn" to "OkHttp", "OkHttp musicbox" to "OkHttp")
        val unknown = listOf(
            // An app's own, whole or cut.
            "decoder", "worker-1", "Thread-12", "SampleDecoder-1", "My Decoder",
            // A host, an address or the end of a path.
            "musicbox", "musicbox:8096", "nas.example.org", "10.0.0.2", "alice@nas", "//musicbox", "a\\b", "fe80::1",
            "Secret Title 1", "SecretTitle13",
            // Not quite a known name.
            "My RenderThread", "RenderThread 2", "AsyncTask #One", "binder:musicbox", "pool-party", "Jit",
            "音楽サーバー", "", " ",
        )
        val expected = sent.associateWith { it } + reduced + unknown.associateWith { "unknown" }

        assertEquals(expected, expected.mapValues { threadOf(it.key) })
    }

    @Test
    fun `no cut of a thread name lets a part of an address through`() {
        val names = listOf(
            "OkHttp http://musicbox/...",
            "OkHttp https://zelda-server/...",
            "OkHttp https://zelda-server:8443/...",
            "OkHttp https://nas.zelda-server-in-the-attic/...",
            "OkHttp https://media.zelda.example.org/...",
            "OkHttp https://10.20.30.40:8096/...",
            "Fetch nas.zelda-server-in-the-attic",
            "Reader /home/alice/Secret/Title.txt",
            "Reader /mnt/a.b/My Secret Title 1",
            "Reader /mnt/a.b/My SecretTitle-14",
            "Reader /mnt/a.b/My  SecretTitle13",
        )

        // What ART keeps, and what is left of it once debuggerd has trimmed it.
        assertEquals("://musicbox/...", names.first().takeLast(15))
        assertEquals(HOST_TAIL, names[1].takeLast(15))
        names.forEach { assertEquals("unknown", threadOf(it.takeLast(15).trim()), it) }
        // An app that names its threads itself can cut them anywhere.
        names.flatMap { name -> name.windowed(15).map(String::trim) }.forEach { cut ->
            assertTrue(threadOf(cut) in setOf("OkHttp", "unknown"), "$cut is sent as ${threadOf(cut)}")
        }
    }

    @Test
    fun `the main thread is called main, not by the end of the app's name`() {
        assertEquals("main", nativeCrash(tombstone(threadName = "com.example.app", tid = 4200)).thread)
    }

    @Test
    fun `a function is sent by its qualified name, or not at all`() {
        val expected = mapOf(
            "abort" to "abort",
            "__start_thread" to "__start_thread",
            "Java_com_example_app_Codec_decode" to "Java_com_example_app_Codec_decode",
            "com.example.app.Codec.decode" to "com.example.app.Codec.decode",
            "com.example.app.Codec.<init>" to "com.example.app.Codec.<init>",
            "com.example.app.Codec\$load\$1.invoke-gIAlu-s" to "com.example.app.Codec\$load\$1.invoke-gIAlu-s",
            "art::Thread::Dump(std::ostream&, bool) const" to "art::Thread::Dump",
            "sample::Codec::~Codec()" to "sample::Codec::~Codec",
            "sample::(anonymous namespace)::Codec::run()" to "sample::Codec::run",
            "std::__1::vector<int, std::__1::allocator<int>>::push_back[abi:ne180000](int&&)" to
                "std::__1::vector::push_back[abi:ne180000]",
            "sample::run()::\$_0::operator()(int) const" to "sample::run::\$_0::operator",
            "_ZN6sample3runEv.__uniq.1234" to "_ZN6sample3runEv.__uniq.1234",
            // Not clearly a symbol.
            "Secret Title" to null,
            "Secret Title(int)" to null,
            "Secret (Title" to null,
            "Secret) (Title" to null,
            "Zelda: not found" to null,
            "/home/alice/Secret" to null,
            "https://nas.example.org/a" to null,
            "alice@example.org" to null,
            "10.0.0.2" to null,
            "a\nb" to null,
            "" to null,
            "s".repeat(300) to null,
        )

        assertEquals(expected, expected.mapValues { frame(it.key, "/system/lib64/libc.so").symbol() })
    }

    @Test
    fun `a library is sent by its file name, or not at all`() {
        val expected = mapOf(
            "/apex/com.android.runtime/lib64/bionic/libc.so" to "libc.so",
            "/vendor/lib64/hw/vulkan.adreno.so" to "vulkan.adreno.so",
            "/system/bin/app_process64" to "app_process64",
            "/data/app/~~a==/com.example.app-b==/lib/arm64/libsample-v2.so" to "libsample-v2.so",
            "/data/app/~~a==/com.example.app-b==/base.apk!libsample.so" to "libsample.so",
            "/data/app/~~a==/com.example.app-b==/base.apk" to "base.apk",
            "/data/app/~~a==/com.example.app-b==/oat/arm64/base.odex" to "base.odex",
            "/data/user/0/com.example.app/code_cache/libdownloaded.so" to "libdownloaded.so",
            "[vdso]" to "[vdso]",
            // Mapped, but not clearly a library.
            "/storage/emulated/0/Music/Secret.mp3" to null,
            "/data/user/0/com.example.app/files/Secret.so" to null,
            "/data/user/0/com.example.app/files/libSecret Title.so" to null,
            "/data/app/~~a==/com.example.app-b==/base.apk!Secret Title.so" to null,
            "/home/alice/system/bin/Secret" to null,
            "/memfd:Secret (deleted)" to null,
            "[anon:Secret]" to null,
            "<anonymous:7f00000000>" to null,
            "<unknown>" to null,
            "Secret" to null,
            "" to null,
        )

        assertEquals(expected, expected.mapValues { frame("abort", it.key).library() })
    }

    @Test
    fun `a Java frame that isn't clearly one is dropped`() {
        val kept = listOf(
            "com.example.app.Store.load(Store.kt:42)",
            "com.example.app.Store\$load\$1.invokeSuspend(Store.kt:-1)",
            "com.example.app.StoreKt.load-gIAlu-s(Unknown Source:3)",
            "com.example.app.Store\$\$ExternalSyntheticLambda0.run(D8\$\$SyntheticClass:0)",
            "a.b.c(r8-map-id-0123abcd:7)",
        )
        val dropped = listOf(
            "com.example.app.Store.load(Secret Title.kt:42)",
            "com.example.app.Store.load(Secret.mp3:42)",
            "com.example.app.Store.load(Store.kt:42) $CANARY",
            "Secret Title.load(Store.kt:42)",
            "/home/alice/Secret(Store.kt:42)",
            "https://nas.example.org/a.b(Store.kt:42)",
            "Secret(Store.kt:42)",
        )

        val stack = anr(mainThread((kept + dropped).map { "  at $it" })).stack

        assertEquals(kept.map { "\tat $it" }, stack.lines())
    }

    @Test
    fun `a trace with more than one main thread has no stack`() {
        // A window title is in the first line and is the app's to choose, so it could look like a trace.
        val thread = mainThread(listOf("  at com.example.Secret.title(Secret.kt:1)"))

        assertEquals("", anr("Subject: Input dispatching timed out ($thread)\n$ANR_TRACE").stack)
        assertEquals("", anr("Subject: Input dispatching timed out ($thread----- end 1 -----)\n$ANR_TRACE").stack)
        // Another process's, should Android ever put one here.
        assertEquals("", anr(ANR_TRACE + thread).stack)
    }

    @Test
    fun `a main thread faked by a window title is not taken for one that is missing`() {
        val frame = "  at com.example.Secret.title(Secret.kt:1)"
        val title = listOf("Subject: Input dispatching timed out (", MAIN_THREAD, frame, "", ")", "").joinToString("\n")
        val beforeMain = ANR_TRACE.substringBefore("\"main\" prio")

        // The trace was cut before the real one, has none, or isn't ART's at all.
        assertEquals("", anr(title + beforeMain).stack)
        assertEquals("", anr(title + beforeMain + ANR_TRACE.substringAfter("(Handler.java:110)\n")).stack)
        assertEquals("", anr(title).stack)
    }

    @Test
    fun `the main thread is found by its id whatever the app calls it`() {
        val renamed = mainThread(listOf("  at a.B.c(B.kt:1)")).replace(""""main" prio""", """"$CANARY" prio""")

        assertEquals(TelemetryCrash("ANR", "main", "\tat a.B.c(B.kt:1)", emptyList()), anr(renamed))
    }

    @Test
    fun `a trace of the wrong kind gives no stack`() {
        // A process that recovered from an ANR and then crashed can have the ANR's trace.
        val fromText = nativeCrash(ANR_TRACE.encodeToByteArray())

        assertEquals(TelemetryCrash("NativeCrash", "unknown", "", emptyList()), fromText)
        assertEquals("", crash(ANR, ByteArrayInputStream(tombstone())).stack)
    }

    @Test
    fun `a tombstone cut anywhere loses fields and gains none`() {
        val trace = tombstone(threadName = "RenderThread")
        val whole = TelemetryCrash("SIGABRT", "RenderThread", TOMBSTONE_STACK, emptyList())
        val crashes = trace.indices.map { nativeCrash(trace.copyOf(it)) }

        crashes.forEachIndexed { length, crash ->
            assertTrue(crash.exceptionClass in setOf("SIGABRT", "NativeCrash"), "$length: $crash")
            assertTrue(crash.thread in setOf("RenderThread", "unknown"), "$length: $crash")
            assertStartOf(TOMBSTONE_STACK, crash.stack)
        }
        assertStartsEmptyAndNeverShrinks(crashes.map { it.stack })
        val end = tombstoneThroughCrashingThread(threadName = "RenderThread").size
        assertEquals(setOf(whole), crashes.drop(end).toSet())
    }

    @Test
    fun `an ANR trace cut anywhere loses frames and gains none`() {
        val stacks = ANR_TRACE.indices.map { anr(ANR_TRACE.take(it)).stack }

        stacks.forEach { assertStartOf(ANR_STACK, it) }
        assertStartsEmptyAndNeverShrinks(stacks)
        val end = ANR_TRACE.indexOf("(Handler.java:110)\n") + "(Handler.java:110)\n".length
        assertEquals(setOf(ANR_STACK), stacks.drop(end).toSet())
    }

    @Test
    fun `a corrupt trace never fails`() {
        val random = Random(195)
        fun damaged(bytes: ByteArray) = bytes.copyOf().also { copy ->
            repeat(random.nextInt(1, 6)) { copy[random.nextInt(copy.size)] = random.nextInt().toByte() }
        }
        val tombstone = tombstone()
        val anrTrace = ANR_TRACE.encodeToByteArray()

        // The readers themselves: ExitInfoCrashes would hide that they fail.
        repeat(20_000) {
            Tombstone.read(damaged(tombstone))
            Tombstone.read(random.nextBytes(64))
            AnrTrace.mainThreadFrames(damaged(anrTrace).decodeToString())
        }
    }

    @Test
    fun `a length or a number that can't be ends the reading there`() {
        val signal = proto { message(10) { text(2, "SIGSEGV") } }
        val bad = mapOf(
            "a length past the end" to byteArrayOf(0x0a, 0x7f),
            "a negative length" to byteArrayOf(0x0a, -1, -1, -1, -1, -1, -1, -1, -1, -1, 1),
            "a number too long" to ByteArray(12) { if (it == 0) 0x08 else -1 },
            "field number zero" to byteArrayOf(0x00, 0x01),
            "a group" to byteArrayOf(0x0b),
        )

        bad.forEach { (what, bytes) ->
            assertEquals("SIGSEGV", nativeCrash(signal + bytes).exceptionClass, what)
            assertEquals("NativeCrash", nativeCrash(bytes + signal).exceptionClass, what)
        }
    }

    @Test
    fun `fields this reader doesn't know are skipped`() {
        val unknown = byteArrayOf(0xa1.toByte(), 0x06) + ByteArray(8) { -1 } + // field 100, 64 bits
            byteArrayOf(0xa5.toByte(), 0x06) + ByteArray(4) { -1 } // field 100, 32 bits

        assertEquals("SIGABRT", nativeCrash(unknown + tombstone()).exceptionClass)
    }

    @Test
    fun `what was read before a trace breaks off is used`() {
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("unexpected end of stream")
        }

        val trace = SequenceInputStream(ANR_TRACE.byteInputStream(), broken)

        assertEquals(ANR_STACK, crash(ANR, trace).stack)
    }

    @Test
    fun `an endless trace is read up to a limit and closed`() {
        var read = 0L
        var closed = false
        val endless = object : InputStream() {
            override fun read(): Int = 'x'.code.also { read++ }

            override fun close() {
                closed = true
            }
        }

        assertEquals("", crash(ANR, endless).stack)

        assertTrue(read in 1..3_000_000, "read $read")
        assertTrue(closed)
    }

    @Test
    fun `a deep stack is cut to the length any stack may have`() {
        val stack = anr(mainThread(List(2_000) { "  at com.example.app.Deep.recurse(Deep.kt:$it)" })).stack

        assertTrue(stack.length <= 8_192, "length ${stack.length}")
        assertEquals("\tat com.example.app.Deep.recurse(Deep.kt:0)", stack.lines().first())
        assertEquals("…", stack.lines().last())
    }

    private fun nativeCrash(trace: ByteArray) = crash(NATIVE, ByteArrayInputStream(trace))

    private fun threadOf(name: String) = nativeCrash(tombstone(threadName = name)).thread

    private fun anr(trace: String) = crash(ANR, trace.byteInputStream())

    private fun crash(reason: Int, trace: InputStream): TelemetryCrash =
        ExitInfoCrashes("com.example.app", 34) { listOf(ProcessExit(reason, 1L, "com.example.app") { trace }) }
            .crashes().single().read()

    /** The one frame's line of a crash at [function] in the library at [path]. */
    private fun frame(function: String, path: String): String = nativeCrash(
        proto {
            number(6, 7)
            message(16) {
                number(1, 7)
                message(2) { message(4) { frame(0x10, function, 0, path) } }
            }
        },
    ).stack

    private fun String.symbol(): String? = SYMBOL.find(this)?.groupValues?.get(1)

    private fun String.library(): String? = LIBRARY.find(this)?.groupValues?.get(1)

    private fun mainThread(frames: List<String>) =
        (listOf("", "DALVIK THREADS (1):", MAIN_THREAD) + frames + listOf("", "")).joinToString("\n")

    private fun assertStartsEmptyAndNeverShrinks(stacks: List<String>) {
        assertEquals("", stacks.first())
        stacks.zipWithNext().forEach { (shorter, longer) ->
            assertTrue(longer.startsWith(shorter), "$shorter\nthen\n$longer")
        }
    }

    private fun assertStartOf(whole: String, stack: String) {
        val lines = stack.lines().filter(String::isNotEmpty)
        assertEquals(whole.lines().take(lines.size), lines)
    }

    private companion object {
        const val NATIVE = 5
        const val ANR = 6
        const val MAIN_THREAD = """"main" prio=5 tid=1 Runnable"""
        val SYMBOL = Regex("""  (?:\S+ )?\((.*)\)$""")
        val LIBRARY = Regex("""pc \w{16}  ([^( ]+)""")
    }
}
