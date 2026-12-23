package net.sigmabeta.sage.crash

/**
 * What may be sent of the text Android writes for an ANR: the main thread's frames. Everything else in it
 * is left out: the reason (it can name a window), the command line, locks and the other threads.
 *
 * The text is printed by ART, as of android-16.0.0_r1: a thread by `Thread::DumpState` and its Java frames by
 * `StackDumpVisitor` (`runtime/thread.cc`), native frames by `DumpNativeStack` (`runtime/native_stack_dump.cc`).
 */
internal object AnrTrace {
    /** The main thread's frames in [trace], innermost first, each as a line of a stack. */
    fun mainThreadFrames(trace: String): List<String> {
        // A trace cut short ends inside a line, which could then read as a different one.
        val lines = trace.substringBeforeLast('\n', "").lines()
        // Android gives an app the trace of its own process only, so there is one main thread, in one list. But
        // the text before the list has a window's title, which could look like either. So a thread outside the
        // list doesn't count, and if there are two of anything, which one is real can't be told.
        val list = lines.indices.singleOrNull { THREAD_LIST.matches(lines[it]) }
        val start = lines.indices.singleOrNull { MAIN_THREAD.matches(lines[it]) }
        if (list == null || start == null || start < list) return emptyList()
        return lines.asSequence().drop(start + 1).takeWhile(String::isNotEmpty)
            .filter { it.length <= MAX_LINE }
            .mapNotNull { javaFrame(it) ?: nativeFrame(it) }
            .toList()
    }

    private fun javaFrame(line: String): String? = JAVA_FRAME.matchEntire(line)?.let { "\tat ${it.groupValues[1]}" }

    private fun nativeFrame(line: String): String? {
        val (index, pc, path, call) = NATIVE_FRAME.matchEntire(line)?.destructured ?: return null
        val offset = call.substringAfterLast('+', "").toLongOrNull()
        return NativeFrame.line(
            index = index.toInt(),
            pc = pc.toULong(HEX).toLong(),
            path = path,
            function = if (offset == null) call else call.substringBeforeLast('+'),
            functionOffset = offset ?: 0,
        )
    }

    private const val HEX = 16
    private const val MAX_LINE = 2_048

    // What `ThreadList::Dump` (`runtime/thread_list.cc`) prints before the first thread.
    private val THREAD_LIST = Regex("""DALVIK THREADS \(\d+\):""")

    // ART gives the main thread the id 1, whatever its name.
    private val MAIN_THREAD = Regex("""".*" prio=\d+ tid=1 .*""")

    private const val NAME = """[A-Za-z0-9_$-]+"""

    // `  at a.B.c(B.kt:42)`, `  at a.B.<init>(SourceFile:7)`, `  at a.B.c(Native method)`,
    // `  at a.B.c(unavailable:3)`: a class and a method, and a source file as compilers name it.
    private val JAVA_FRAME = Regex(
        """ +at ($NAME(?:\.$NAME)*\.(?:$NAME|<init>|<clinit>)\((?:Native method|""" +
            """(?:$NAME\.(?:kt|java)|SourceFile|Unknown Source|unavailable|D8\$\${'$'}SyntheticClass|""" +
            """r8-map-id-$NAME):-?\d+)\))""",
    )

    // `  native: #00 pc 000000000008a0dc  /path/libc.so (syscall+28) (BuildId: 0123abcd)`, with
    // `(offset 1c4000)` after the path for a library inside an APK.
    private val NATIVE_FRAME = Regex(
        """ +native: #(\d{1,4}) pc ([0-9a-f]{1,16})  (\S.*?)(?: \(offset [0-9a-f]+\))? \((.*?)\)""" +
            """(?: \(BuildId: [0-9a-f]+\))?""",
    )
}
