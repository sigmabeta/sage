package net.sigmabeta.sage.crash

/**
 * What may be sent of the tombstone Android writes for a native crash. Only these fields are read; the
 * abort message, registers, memory, log lines, open files, command line and the other threads stay unread.
 *
 * The format is AOSP's `system/core/debuggerd/proto/tombstone.proto`, as of commit
 * a3b721a32242006b59cb12bd62c9133632af3a2d (the same as in android-16.0.0_r1). The fields used here have
 * had these numbers since the format's first release, android-12.0.0_r1.
 */
internal class Tombstone(
    /** The signal's name if it is one of [SIGNALS], else null. */
    val signal: String?,
    /** The crashing thread's name, reduced by [nativeThreadName]; `main` for the main thread. */
    val threadName: String?,
    /** The crashing thread's frames, innermost first, each as a line of a stack. */
    val frames: List<String>,
) {
    companion object {
        /** Reads as much of the tombstone in [bytes] as is there. */
        fun read(bytes: ByteArray): Tombstone {
            var pid = 0L
            var tid = 0L
            var signal: String? = null
            val threads = mutableMapOf<Long, ProtoReader>()
            for (field in ProtoReader(bytes).fields()) {
                when (field.number) {
                    TOMBSTONE_PID -> pid = field.value
                    TOMBSTONE_TID -> tid = field.value
                    TOMBSTONE_SIGNAL -> signal = field.message?.lastText(SIGNAL_NAME)
                    TOMBSTONE_THREADS -> field.message?.let { threads.addEntry(it) }
                }
            }
            val crashing = threads[tid]
            return Tombstone(
                signal = signal.takeIf(SIGNALS::contains),
                threadName = if (tid == pid && tid != 0L) {
                    MAIN_THREAD
                } else {
                    crashing?.lastText(THREAD_NAME)?.let(::nativeThreadName)
                },
                frames = crashing?.frames().orEmpty(),
            )
        }

        private fun MutableMap<Long, ProtoReader>.addEntry(entry: ProtoReader) {
            var tid = 0L
            var thread: ProtoReader? = null
            for (field in entry.fields()) {
                when (field.number) {
                    ENTRY_KEY -> tid = field.value
                    ENTRY_VALUE -> thread = field.message
                }
            }
            // No thread has the id 0; it stands for a missing one.
            if (tid != 0L && thread != null) put(tid, thread)
        }

        private fun ProtoReader.frames(): List<String> = fields()
            .filter { it.number == THREAD_BACKTRACE }
            // A frame cut short is numbered, so that the numbers stay right, but not used.
            .mapIndexedNotNull { index, field -> field.message?.takeIf { field.isWhole }?.frame(index) }
            .toList()

        private fun ProtoReader.frame(index: Int): String? {
            var pc = 0L
            var function = ""
            var offset = 0L
            var file = ""
            for (field in fields()) {
                when (field.number) {
                    FRAME_REL_PC -> pc = field.value
                    FRAME_FUNCTION -> function = field.text.orEmpty()
                    FRAME_FUNCTION_OFFSET -> offset = field.value
                    FRAME_FILE -> file = field.text.orEmpty()
                }
            }
            return NativeFrame.line(index, pc, file, function, offset)
        }

        private fun ProtoReader.lastText(number: Int): String? = fields().lastOrNull { it.number == number }?.text

        /** Linux names it after the process, so the tombstone has the end of the package name. */
        private const val MAIN_THREAD = "main"

        // message Tombstone
        private const val TOMBSTONE_PID = 5
        private const val TOMBSTONE_TID = 6
        private const val TOMBSTONE_SIGNAL = 10
        private const val TOMBSTONE_THREADS = 16

        // message Signal
        private const val SIGNAL_NAME = 2

        // An entry of map<uint32, Thread>
        private const val ENTRY_KEY = 1
        private const val ENTRY_VALUE = 2

        // message Thread
        private const val THREAD_NAME = 2
        private const val THREAD_BACKTRACE = 4

        // message BacktraceFrame
        private const val FRAME_REL_PC = 1
        private const val FRAME_FUNCTION = 4
        private const val FRAME_FUNCTION_OFFSET = 5
        private const val FRAME_FILE = 6

        /** The names debuggerd gives signals (`get_signame` in `debuggerd/libdebuggerd/utility.cpp`). */
        private val SIGNALS = setOf(
            "SIGABRT", "SIGBUS", "SIGFPE", "SIGILL", "SIGSEGV", "SIGSTKFLT", "SIGSTOP", "SIGSYS", "SIGTRAP",
        )
    }
}
